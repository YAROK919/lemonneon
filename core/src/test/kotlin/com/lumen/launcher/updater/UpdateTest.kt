package com.lumen.launcher.updater

import com.lumen.launcher.rpc.DiscordPresence
import com.lumen.launcher.rpc.DiscordRpc
import com.lumen.launcher.util.Hashes
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

/**
 * Unit tests for the self-updater (SemVer, GitHub Releases selection, SHA-256 checksums,
 * API resilience, Ed25519 signature verification) and the Discord frame codec.
 */
class UpdateTest {

    // ------------------------------------------------------------------
    // semanticNewer & SemVer 2.0.0
    // ------------------------------------------------------------------

    @Nested
    inner class SemanticVersions {

        @Test
        fun `patch bump is newer`() {
            assertTrue(semanticNewer("1.0.2", "1.0.1"))
        }

        @Test
        fun `minor segments compare numerically not lexicographically`() {
            assertTrue(semanticNewer("1.10.0", "1.9.9"))
            assertTrue(semanticNewer("1.2.0", "1.10.0").not())
            assertFalse(semanticNewer("1.9.9", "1.10.0"))
        }

        @Test
        fun `identical versions are not newer`() {
            assertFalse(semanticNewer("1.0.0", "1.0.0"))
            assertFalse(semanticNewer("2.4.11", "2.4.11"))
        }

        @Test
        fun `pre-release sorts before the release of the same numbers`() {
            assertFalse(semanticNewer("1.0.0-beta1", "1.0.0"))
            assertTrue(semanticNewer("1.0.0", "1.0.0-beta1"))
        }

        @Test
        fun `strict SemVer beta chain orders dot-separated numeric identifiers correctly`() {
            val ordered = listOf(
                "1.0.4-alpha.1",
                "1.0.4-beta.1",
                "1.0.4-beta.2",
                "1.0.4-beta.10",
                "1.0.4-rc.1",
                "1.0.4",
                "1.0.5-beta.1",
                "1.0.5",
            )
            for (i in ordered.indices) {
                for (j in ordered.indices) {
                    val expected = i.compareTo(j)
                    val actual = VersionOrder.compare(ordered[i], ordered[j]).coerceIn(-1, 1)
                    assertEquals(expected, actual, "Expected ${ordered[i]} vs ${ordered[j]} to be $expected")
                }
            }
            assertTrue(semanticNewer("1.0.4-beta.2", "1.0.4-beta.1"))
            assertTrue(semanticNewer("1.0.4-beta.10", "1.0.4-beta.2"))
            assertTrue(semanticNewer("1.0.4", "1.0.4-beta.2"))
            assertTrue(semanticNewer("1.0.5", "1.0.4"))
        }

        @Test
        fun `leading v prefix and build metadata are normalized`() {
            assertEquals(0, VersionOrder.compare("v1.0.4", "1.0.4"))
            assertEquals(0, VersionOrder.compare("V1.0.4+build.42", "1.0.4"))
            assertTrue(semanticNewer("v1.0.5-beta.1", "1.0.4"))
            assertTrue(VersionOrder.sameRelease("v1.0.4", "1.0.4.0"))
            assertTrue(VersionOrder.isPreRelease("v1.0.4-beta.1"))
            assertFalse(VersionOrder.isPreRelease("v1.0.4"))
        }

        @Test
        fun `pre-release still beats an older plain release`() {
            assertTrue(semanticNewer("2.0.0-beta1", "1.9.9"))
        }

        @Test
        fun `pre-release suffixes order among themselves`() {
            assertTrue(semanticNewer("1.0.0-beta2", "1.0.0-beta1"))
            assertTrue(semanticNewer("1.0.0-rc1", "1.0.0-beta3"))
            assertFalse(semanticNewer("1.0.0-alpha", "1.0.0-beta"))
        }

        @Test
        fun `missing segments are treated as zero`() {
            assertTrue(semanticNewer("1.0.1", "1.0"))
            assertFalse(semanticNewer("1.0", "1.0.0"))
        }

        @Test
        fun `junk input never throws and never wins`() {
            val junk = listOf("", "   ", ".", "..", "-", "abc", "x.y.z", "1..2", "1.0.0.0.0-")
            for (candidate in junk) {
                semanticNewer(candidate, "1.0.0")
                semanticNewer("1.0.0", candidate)
            }
            assertFalse(semanticNewer("abc", "1.0.0"))
            assertTrue(semanticNewer("1.0.0", "abc"))
        }

        @Test
        fun `surrounding whitespace is tolerated`() {
            assertTrue(semanticNewer(" 1.2.3 ", "1.2.2"))
        }

        @Test
        fun `same release ignores the fourth segment of the installer tuple`() {
            assertTrue(VersionOrder.sameRelease("1.0.2", "1.0.2.0"))
            assertTrue(VersionOrder.sameRelease("1.0.2.0", "1.0.2"))
            assertTrue(VersionOrder.sameRelease("1.0.2", "1.0.2"))
            assertTrue(VersionOrder.sameRelease("1.0.2.0", "1.0.2.0"))
        }

        @Test
        fun `same release still separates a real patch bump`() {
            assertFalse(VersionOrder.sameRelease("1.0.2", "1.0.1"))
            assertFalse(VersionOrder.sameRelease("1.0.1", "1.0.2"))
            assertFalse(VersionOrder.sameRelease("1.1.0", "1.0.1"))
            assertFalse(VersionOrder.sameRelease("2.0.0", "1.9.9"))
        }

        @Test
        fun `same release keeps a pre-release distinct from its release`() {
            assertFalse(VersionOrder.sameRelease("1.0.1-rc1", "1.0.1"))
            assertTrue(VersionOrder.sameRelease("1.0.1-rc1", "1.0.1-rc1"))
        }

        @Test
        fun `running the same build never offers an update to itself`() {
            val manifestVersion = "1.0.2"
            val runningVersion = "1.0.2"
            assertTrue(VersionOrder.sameRelease(manifestVersion, runningVersion))
            assertFalse(semanticNewer(manifestVersion, runningVersion))
        }
    }

    // ------------------------------------------------------------------
    // GitHub release & asset selection
    // ------------------------------------------------------------------

    @Nested
    inner class GitHubSelection {

        @Test
        fun `selectInstallerAsset prefers msi over exe and ignores other files`() {
            val assets = listOf(
                GitHubAsset("checksums.sha256", "https://example.invalid/checksums.sha256", 120),
                GitHubAsset("Lumen Launcher-1.0.5.exe", "https://example.invalid/Lumen.exe", 120_000_000),
                GitHubAsset("Lumen Launcher-1.0.5.msi", "https://example.invalid/Lumen.msi", 118_000_000),
                GitHubAsset("Lumen-1.0.5.dmg", "https://example.invalid/Lumen.dmg", 110_000_000),
            )
            val chosen = GitHubReleaseSelector.selectInstallerAsset(assets)
            assertEquals("Lumen Launcher-1.0.5.msi", chosen?.name)
        }

        @Test
        fun `selectInstallerAsset falls back to exe when no msi exists`() {
            val assets = listOf(
                GitHubAsset("checksums.sha256", "https://example.invalid/checksums.sha256", 120),
                GitHubAsset("Lumen Launcher-1.0.5.exe", "https://example.invalid/Lumen.exe", 120_000_000),
            )
            val chosen = GitHubReleaseSelector.selectInstallerAsset(assets)
            assertEquals("Lumen Launcher-1.0.5.exe", chosen?.name)
        }

        @Test
        fun `selectInstallerAsset returns null when no windows installer is attached`() {
            val assets = listOf(
                GitHubAsset("checksums.sha256", "https://example.invalid/checksums.sha256", 120),
                GitHubAsset("notes.txt", "https://example.invalid/notes.txt", 400),
            )
            assertNull(GitHubReleaseSelector.selectInstallerAsset(assets))
        }

        @Test
        fun `selectLatestRelease respects draft and includePrereleases flags`() {
            val installer = listOf(
                GitHubAsset("Lumen Launcher.msi", "https://example.invalid/Lumen.msi", 100),
            )
            val releases = listOf(
                GitHubRelease(tagName = "v1.0.6", draft = true, prerelease = false, assets = installer),
                GitHubRelease(tagName = "v1.0.5-beta.2", draft = false, prerelease = true, assets = installer),
                GitHubRelease(tagName = "v1.0.5-beta.1", draft = false, prerelease = true, assets = installer),
                GitHubRelease(tagName = "v1.0.4", draft = false, prerelease = false, assets = installer),
            )

            val betaPick = GitHubReleaseSelector.selectLatestRelease(releases, "1.0.4", includePrereleases = true)
            assertEquals("v1.0.5-beta.2", betaPick?.tagName)

            val stablePick = GitHubReleaseSelector.selectLatestRelease(releases, "1.0.4", includePrereleases = false)
            assertNull(stablePick)
        }
    }

    // ------------------------------------------------------------------
    // checksums.sha256 parsing
    // ------------------------------------------------------------------

    @Nested
    inner class Checksums {

        @Test
        fun `parses standard GNU and binary sha256sum lines including spaces in filename`() {
            val msiHash = "a".repeat(64)
            val exeHash = "B".repeat(64)
            val text = """
                # Release checksums
                $msiHash  Lumen Launcher-1.0.4.msi
                $exeHash *./dist/Lumen Launcher-1.0.4.exe
                not-a-valid-hash  broken.msi
                1234  too-short.exe
            """.trimIndent()

            val map = ChecksumsParser.parse(text)
            assertEquals(2, map.size)
            assertEquals(msiHash, ChecksumsParser.findHash(text, "Lumen Launcher-1.0.4.msi"))
            assertEquals(exeHash.lowercase(), ChecksumsParser.findHash(text, "lumen launcher-1.0.4.exe"))
            assertNull(ChecksumsParser.findHash(text, "missing.msi"))
        }

        @Test
        fun `matches space-dot-underscore variations and prefers exact match`() {
            val spaceHash = "1".repeat(64)
            val dotHash = "2".repeat(64)
            val exactHash = "3".repeat(64)
            val spaceOnlyFile = "$spaceHash  Lumen Launcher-1.0.6.msi\n"
            val dotOnlyFile = "$dotHash  Lumen.Launcher-1.0.6.msi\n"
            val underscoreFile = "$dotHash  lumen_launcher-1.0.6.MSI\n"
            val mixedFile = """
                $spaceHash  Lumen Launcher-1.0.6.msi
                $exactHash  Lumen.Launcher-1.0.6.msi
            """.trimIndent()

            // Space in checksums file, dot in GitHub asset name.
            assertEquals(spaceHash, ChecksumsParser.findHash(spaceOnlyFile, "Lumen.Launcher-1.0.6.msi"))
            // Dot in checksums file, space in queried asset name.
            assertEquals(dotHash, ChecksumsParser.findHash(dotOnlyFile, "Lumen Launcher-1.0.6.msi"))
            // Underscore, mixed case, and percent-encoded spaces normalize to the same key.
            assertEquals(dotHash, ChecksumsParser.findHash(underscoreFile, "Lumen%20Launcher-1.0.6.msi"))
            assertEquals(dotHash, ChecksumsParser.findHash(underscoreFile, "Lumen.Launcher-1.0.6.msi"))
            // Exact match wins over normalized fallback when both exist.
            assertEquals(exactHash, ChecksumsParser.findHash(mixedFile, "Lumen.Launcher-1.0.6.msi"))
            assertEquals(spaceHash, ChecksumsParser.findHash(mixedFile, "Lumen Launcher-1.0.6.msi"))
            assertEquals("Lumen.Launcher-1.0.6.msi", ChecksumsParser.toGitHubAssetName("Lumen Launcher-1.0.6.msi"))

            val exeHash = "4".repeat(64)
            val exeFile = "$exeHash  Lumen.Launcher-1.0.6.exe\n"
            assertEquals(exeHash, ChecksumsParser.findHash(exeFile, "Lumen.Launcher-1.0.6.exe"))
            assertEquals(exeHash, ChecksumsParser.findHash(exeFile, "Lumen Launcher-1.0.6.exe"))
        }

        @Test
        fun `release config normalizes repository slugs and URLs`() {
            assertEquals("owner/repo", ReleaseConfig.normalizeRepoSlug("owner/repo"))
            assertEquals("owner/repo", ReleaseConfig.normalizeRepoSlug("https://github.com/owner/repo.git"))
            assertEquals("owner/repo", ReleaseConfig.normalizeRepoSlug("https://github.com/owner/repo/"))
            assertNull(ReleaseConfig.normalizeRepoSlug("invalid"))
        }
    }

    // ------------------------------------------------------------------
    // GitHub API & download integration (loopback HttpServer)
    // ------------------------------------------------------------------

    @Nested
    inner class GitHubApiAndDownload {

        private fun withServer(
            handler: (HttpServer) -> Unit,
            block: suspend (baseUrl: String, client: HttpClient) -> Unit,
        ) {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            handler(server)
            server.start()
            val client = HttpClient(OkHttp) { expectSuccess = false }
            try {
                runBlocking { block("http://127.0.0.1:${server.address.port}", client) }
            } finally {
                client.close()
                server.stop(0)
            }
        }

        @Test
        fun `github check finds beta update, parses checksums, downloads and verifies sha256`(@TempDir dir: Path) {
            val installerBytes = "fake-msi-installer-payload-1.0.5-beta.2".toByteArray(StandardCharsets.UTF_8)
            val expectedHash = Hashes.sha256(installerBytes)

            withServer(
                handler = { server ->
                    val port = server.address.port
                    server.createContext("/releases") { ex ->
                        val body = """
                            [
                              {
                                "tag_name": "v1.0.5-beta.2",
                                "name": "1.0.5 Beta 2",
                                "body": "Fixes and improvements",
                                "draft": false,
                                "prerelease": true,
                                "html_url": "https://github.com/example/lumen/releases/tag/v1.0.5-beta.2",
                                "published_at": "2026-12-26T12:00:00Z",
                                "assets": [
                                  {
                                    "name": "Lumen Launcher-1.0.5-beta.2.msi",
                                    "browser_download_url": "http://127.0.0.1:$port/download/Lumen.msi",
                                    "size": ${installerBytes.size}
                                  },
                                  {
                                    "name": "checksums.sha256",
                                    "browser_download_url": "http://127.0.0.1:$port/download/checksums.sha256",
                                    "size": 120
                                  }
                                ]
                              }
                            ]
                        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/download/checksums.sha256") { ex ->
                        val body = "$expectedHash  Lumen Launcher-1.0.5-beta.2.msi\n".toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/download/Lumen.msi") { ex ->
                        ex.sendResponseHeaders(200, installerBytes.size.toLong())
                        ex.responseBody.use { it.write(installerBytes) }
                    }
                },
            ) { baseUrl, client ->
                val updater = LauncherUpdater(
                    client = client,
                    currentVersion = "1.0.4",
                    downloadDir = dir,
                    releasesApiUrlOverride = "$baseUrl/releases",
                    allowInsecureHttpForTests = true,
                )

                // Stable channel skips prerelease.
                val stableCheck = updater.check(includePrereleases = false)
                assertFalse(stableCheck.available)
                assertEquals(UpdateCheckStatus.UP_TO_DATE, stableCheck.status)

                // Beta channel finds prerelease and reads SHA-256.
                val betaCheck = updater.check(includePrereleases = true)
                assertTrue(betaCheck.available)
                val manifest = requireNotNull(betaCheck.manifest)
                assertEquals("1.0.5-beta.2", manifest.version)
                assertEquals(expectedHash, manifest.sha256)
                assertTrue(manifest.prerelease)
                assertEquals("Lumen-1.0.5-beta.2.msi", updater.installerPath(manifest).fileName.toString())

                // Download verifies SHA-256 and atomically stages the .msi file.
                val events = updater.download(manifest).toList()
                assertEquals(UpdateStage.READY, events.last().stage)
                val staged = updater.installerPath(manifest)
                assertTrue(Files.isRegularFile(staged))
                assertFalse(Files.exists(dir.resolve("${staged.fileName}.part")))
                assertEquals("msiexec.exe", updater.buildCommand(staged).first())
            }
        }

        @Test
        fun `github check resolves sha256 when release asset uses dots and checksums uses spaces`(@TempDir dir: Path) {
            val installerBytes = "fake-msi-installer-payload-1.0.6".toByteArray(StandardCharsets.UTF_8)
            val expectedHash = Hashes.sha256(installerBytes)

            withServer(
                handler = { server ->
                    val port = server.address.port
                    server.createContext("/releases") { ex ->
                        val body = """
                            [
                              {
                                "tag_name": "v1.0.6",
                                "name": "1.0.6",
                                "body": "Checksum normalization fix",
                                "draft": false,
                                "prerelease": false,
                                "html_url": "https://github.com/example/lumen/releases/tag/v1.0.6",
                                "published_at": "2026-12-28T12:00:00Z",
                                "assets": [
                                  {
                                    "name": "Lumen.Launcher-1.0.6.msi",
                                    "browser_download_url": "http://127.0.0.1:$port/download/Lumen.Launcher-1.0.6.msi",
                                    "size": ${installerBytes.size}
                                  },
                                  {
                                    "name": "checksums.sha256",
                                    "browser_download_url": "http://127.0.0.1:$port/download/checksums.sha256",
                                    "size": 120
                                  }
                                ]
                              }
                            ]
                        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/download/checksums.sha256") { ex ->
                        val body = "$expectedHash  Lumen Launcher-1.0.6.msi\n".toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/download/Lumen.Launcher-1.0.6.msi") { ex ->
                        ex.sendResponseHeaders(200, installerBytes.size.toLong())
                        ex.responseBody.use { it.write(installerBytes) }
                    }
                },
            ) { baseUrl, client ->
                val updater = LauncherUpdater(
                    client = client,
                    currentVersion = "1.0.5",
                    downloadDir = dir,
                    releasesApiUrlOverride = "$baseUrl/releases",
                    allowInsecureHttpForTests = true,
                )

                val check = updater.check(includePrereleases = false)
                assertTrue(check.available)
                val manifest = requireNotNull(check.manifest)
                assertEquals(expectedHash, manifest.sha256)

                val events = updater.download(manifest).toList()
                assertEquals(UpdateStage.READY, events.last().stage)
            }
        }

        @Test
        fun `sha256 mismatch deletes downloaded file and fails cleanly`(@TempDir dir: Path) {
            val badBytes = "tampered-installer-payload".toByteArray(StandardCharsets.UTF_8)

            withServer(
                handler = { server ->
                    server.createContext("/download/Lumen.msi") { ex ->
                        ex.sendResponseHeaders(200, badBytes.size.toLong())
                        ex.responseBody.use { it.write(badBytes) }
                    }
                },
            ) { baseUrl, client ->
                val updater = LauncherUpdater(
                    client = client,
                    currentVersion = "1.0.4",
                    downloadDir = dir,
                    allowInsecureHttpForTests = true,
                )
                val manifest = ReleaseManifest(
                    version = "1.0.5",
                    url = "$baseUrl/download/Lumen.msi",
                    sha256 = "f".repeat(64),
                    size = badBytes.size.toLong(),
                    assetName = "Lumen Launcher-1.0.5.msi",
                    checksumRequired = true,
                )

                val events = updater.download(manifest).toList()
                assertEquals(UpdateStage.FAILED, events.last().stage)
                val staged = updater.installerPath(manifest)
                assertFalse(Files.exists(staged), "Tampered installer must not be staged")
                assertFalse(Files.exists(dir.resolve("${staged.fileName}.part")), "Tampered .part must be deleted")
            }
        }

        @Test
        fun `api errors 403, 429, 404, corrupt json, and offline never throw`(@TempDir dir: Path) {
            withServer(
                handler = { server ->
                    server.createContext("/403") { ex ->
                        ex.responseHeaders.add("X-RateLimit-Remaining", "0")
                        ex.sendResponseHeaders(403, -1)
                        ex.close()
                    }
                    server.createContext("/429") { ex ->
                        ex.sendResponseHeaders(429, -1)
                        ex.close()
                    }
                    server.createContext("/404") { ex ->
                        ex.sendResponseHeaders(404, -1)
                        ex.close()
                    }
                    server.createContext("/corrupt") { ex ->
                        val body = "{not-json".toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                },
            ) { baseUrl, client ->
                suspend fun checkAt(path: String): UpdateAvailability = LauncherUpdater(
                    client = client,
                    currentVersion = "1.0.4",
                    downloadDir = dir,
                    releasesApiUrlOverride = "$baseUrl$path",
                    allowInsecureHttpForTests = true,
                ).check(includePrereleases = true)

                val r403 = checkAt("/403")
                assertFalse(r403.available)
                assertEquals(UpdateCheckStatus.RATE_LIMITED, r403.status)

                val r429 = checkAt("/429")
                assertFalse(r429.available)
                assertEquals(UpdateCheckStatus.RATE_LIMITED, r429.status)

                val r404 = checkAt("/404")
                assertFalse(r404.available)
                assertEquals(UpdateCheckStatus.NOT_FOUND, r404.status)

                val rCorrupt = checkAt("/corrupt")
                assertFalse(rCorrupt.available)
                assertEquals(UpdateCheckStatus.PARSE_ERROR, rCorrupt.status)

                // Dead port simulates offline / refused connection.
                val offline = LauncherUpdater(
                    client = client,
                    currentVersion = "1.0.4",
                    downloadDir = dir,
                    releasesApiUrlOverride = "http://127.0.0.1:1/releases",
                    allowInsecureHttpForTests = true,
                ).check(includePrereleases = true)
                assertFalse(offline.available)
                assertEquals(UpdateCheckStatus.OFFLINE, offline.status)
            }
        }
    }

    // ------------------------------------------------------------------
    // Signature verification
    // ------------------------------------------------------------------

    @Nested
    inner class Ed25519 {

        private fun keyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        private fun sign(private_: java.security.PrivateKey, payload: ByteArray): String {
            val signer = Signature.getInstance("Ed25519")
            signer.initSign(private_)
            signer.update(payload)
            return Base64.getEncoder().encodeToString(signer.sign())
        }

        private fun publicKeyBase64(pair: KeyPair): String =
            Base64.getEncoder().encodeToString(pair.public.encoded)

        @Test
        fun `genuine signature over the payload verifies`() {
            val payload = "hello".toByteArray(StandardCharsets.UTF_8)
            val pair = keyPair()
            val signature = sign(pair.private, payload)

            assertTrue(SignatureVerifier.verify(payload, signature, publicKeyBase64(pair)))
        }

        @Test
        fun `tampered payload is rejected`() {
            val payload = "hello".toByteArray(StandardCharsets.UTF_8)
            val pair = keyPair()
            val signature = sign(pair.private, payload)

            val tampered = payload.copyOf()
            tampered[0] = (tampered[0].toInt() xor 0x01).toByte()

            assertFalse(SignatureVerifier.verify(tampered, signature, publicKeyBase64(pair)))
        }

        @Test
        fun `garbage signature is rejected without throwing`() {
            val payload = "hello".toByteArray(StandardCharsets.UTF_8)
            val pair = keyPair()
            val key = publicKeyBase64(pair)

            assertFalse(SignatureVerifier.verify(payload, "not-base64!!!", key))
            assertFalse(SignatureVerifier.verify(payload, "", key))
            assertFalse(SignatureVerifier.verify(payload, "%", key))
            assertFalse(SignatureVerifier.verify(payload, Base64.getEncoder().encodeToString(ByteArray(64)), key))
            val otherKey = publicKeyBase64(keyPair())
            assertFalse(SignatureVerifier.verify(payload, sign(pair.private, payload), otherKey))
        }

        @Test
        fun `garbage public key is rejected without throwing`() {
            val payload = "hello".toByteArray(StandardCharsets.UTF_8)
            assertFalse(SignatureVerifier.verify(payload, "AAAA", "not-a-key"))
            assertFalse(SignatureVerifier.verify(payload, "AAAA", ""))
        }

        @Test
        fun `empty payload is refused`() {
            val pair = keyPair()
            assertFalse(SignatureVerifier.verify(ByteArray(0), "AAAA", publicKeyBase64(pair)))
        }

        @Test
        fun `embedded placeholder is a parseable Ed25519 key`() {
            val key = SignatureVerifier.publicKey(SignatureVerifier.EMBEDDED_PUBLIC_KEY)
            assertNotNull(key)
            assertEquals("EdDSA", key.algorithm)
        }

        @Test
        fun `signed file verification checks digest and signature together`(@TempDir dir: Path) {
            val file = dir.resolve("Lumen-9.9.9.exe")
            Files.write(file, "installer-bytes".toByteArray(StandardCharsets.UTF_8))
            val digest = Hashes.sha256(file)
            val pair = keyPair()
            val signature = sign(pair.private, Files.readAllBytes(file))
            val key = publicKeyBase64(pair)

            assertTrue(SignatureVerifier.verifySignedFile(file, digest, signature, key))
            assertTrue(SignatureVerifier.verifyFile(file, digest))

            assertFalse(SignatureVerifier.verifySignedFile(file, "0".repeat(64), signature, key))
            assertFalse(SignatureVerifier.verifyFile(file, "0".repeat(64)))

            val otherSignature = sign(pair.private, "other".toByteArray(StandardCharsets.UTF_8))
            assertFalse(SignatureVerifier.verifySignedFile(file, digest, otherSignature, key))

            assertFalse(SignatureVerifier.verifyFile(dir.resolve("absent.exe"), digest))
            assertFalse(SignatureVerifier.verifySignedFile(dir.resolve("absent.exe"), digest, signature, key))
        }
    }

    // ------------------------------------------------------------------
    // Discord frame format
    // ------------------------------------------------------------------

    @Nested
    inner class DiscordFrames {

        @Test
        fun `opcode and length are little-endian int32`() {
            val payload = """{"v":1,"client_id":"123"}"""
            val frame = DiscordRpc.encodeFrame(DiscordRpc.opHandshake, payload)

            val utf8 = payload.toByteArray(StandardCharsets.UTF_8)
            assertEquals(8, DiscordRpc.HEADER_SIZE)
            assertEquals(8 + utf8.size, frame.size)

            val header = ByteBuffer.wrap(frame, 0, 8).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0, header.int)
            assertEquals(utf8.size, header.int)

            assertEquals(DiscordRpc.opHandshake, DiscordRpc.decodeOp(frame))
            assertEquals(utf8.size, DiscordRpc.decodeLength(frame))
            assertEquals(payload, String(frame, 8, utf8.size, StandardCharsets.UTF_8))
        }

        @Test
        fun `length bytes are in little-endian order on the wire`() {
            val frame = DiscordRpc.encodeFrame(DiscordRpc.opFrame, "x")
            assertEquals(1, frame[4].toInt())
            assertEquals(0, frame[5].toInt())
            assertEquals(0, frame[6].toInt())
            assertEquals(0, frame[7].toInt())
            assertEquals(1, frame[0].toInt())
            assertEquals(0, frame[1].toInt())
        }

        @Test
        fun `ping and pong opcodes match the discord protocol`() {
            assertEquals(0, DiscordRpc.opHandshake)
            assertEquals(1, DiscordRpc.opFrame)
            assertEquals(2, DiscordRpc.opClose)
            assertEquals(3, DiscordRpc.opPing)
            assertEquals(4, DiscordRpc.opPong)
        }

        @Test
        fun `multi-byte payload length survives the round trip`() {
            val payload = "Привет".repeat(100)
            val frame = DiscordRpc.encodeFrame(DiscordRpc.opFrame, payload)
            val expected = payload.toByteArray(StandardCharsets.UTF_8).size
            assertEquals(expected, DiscordRpc.decodeLength(frame))
            assertEquals(DiscordRpc.opFrame, DiscordRpc.decodeOp(frame))
        }
    }

    // ------------------------------------------------------------------
    // Discord presence text
    // ------------------------------------------------------------------

    @Nested
    inner class Presence {

        @Test
        fun `null instance falls back to the generic line`() {
            val (details, state) = DiscordPresence.describe(null, null, null)
            assertEquals("Играет в Minecraft", details)
            assertEquals("В лаунчере", state)
        }

        @Test
        fun `instance name and version compose`() {
            val (details, state) = DiscordPresence.describe("Выживание", "1.21.4", "Fabric 0.16.9")
            assertEquals("Играет в Minecraft", details)
            assertEquals("Сборка: Выживание · 1.21.4 · Fabric 0.16.9", state)
        }

        @Test
        fun `blank instance is treated as absent`() {
            val (_, state) = DiscordPresence.describe("   ", "1.21.4", null)
            assertEquals("В лаунчере · 1.21.4", state)
        }
    }

    // ------------------------------------------------------------------
    // Update progress
    // ------------------------------------------------------------------

    @Nested
    inner class Progress {

        @Test
        fun `fraction is clamped and zero when total is unknown`() {
            assertEquals(0f, UpdateProgress(UpdateStage.DOWNLOADING, 10, 0).fraction)
            assertEquals(0.5f, UpdateProgress(UpdateStage.DOWNLOADING, 50, 100).fraction)
            assertEquals(1f, UpdateProgress(UpdateStage.DOWNLOADING, 200, 100).fraction)
        }

        @Test
        fun `availability helpers set the expected shape`() {
            val none = UpdateAvailability.none("нет сети")
            assertFalse(none.available)
            assertNull(none.manifest)

            val manifest = ReleaseManifest(
                version = "1.1.0",
                url = "https://example.invalid/Lumen.exe",
                sha256 = "0".repeat(64),
                signature = "AAAA",
            )
            val update = UpdateAvailability.update(manifest)
            assertTrue(update.available)
            assertEquals("1.1.0", update.manifest?.version)
            assertNull(update.reason)
        }
    }
}
