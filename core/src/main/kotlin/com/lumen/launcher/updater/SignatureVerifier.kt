package com.lumen.launcher.updater

import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Ed25519 verification of self-update artifacts, layered on top of HTTPS.
 *
 * Why this exists even though the feed is HTTPS: TLS authenticates the *origin*, not the *file*.
 * A release mirror, a compromised CDN, or a stale cache in front of the feed can all serve
 * different bytes than the maintainer signed. The manifest's [ReleaseManifest.signature] closes
 * that gap — a payload only passes if the maintainer's private key produced the signature.
 *
 * Nothing here ever throws. A caller cannot tell the difference between "bad signature" and
 * "could not even build the key", and that is intentional: both are a refusal to install, and
 * the UI gets a plain boolean back. Every failure path logs at warn so operators can diagnose a
 * misconfigured key from the log.
 *
 * Algorithm note: Java's `Signature.getInstance("Ed25519")` is EdDSA with the SHA-512 internal
 * hash, which is what the signer (Go's `ed25519`, OpenSSL `pkeyutl`, Python's `cryptography`)
 * also produces — the signatures are wire-compatible.
 */
object SignatureVerifier {

    private val log = Log.get("SignatureVerifier")

    private const val ALGORITHM = "Ed25519"

    private const val CHUNK = 64 * 1024

    private val decoder: Base64.Decoder = Base64.getDecoder()

    /**
     * PLACEHOLDER — replace before shipping.
     *
     * This is a syntactically valid Ed25519 X.509 SubjectPublicKeyInfo (44 bytes: the fixed
     * `302a300506032b6570032100` prefix followed by a 32-byte key), so it parses, the verifier
     * compiles, and the whole path runs end-to-end. It is **not** the maintainer's key: the seed
     * bytes are the obvious ascending sequence `00 01 02 … 1f`, which anybody can reproduce, so
     * a signature made with the matching placeholder private key must never be accepted in
     * production.
     *
     * Publishing procedure: generate a keypair with
     * `openssl genpkey -algorithm ed25519 -outform DER -out release-public.der`,
     * Base64-encode the DER, and paste it here. The private key stays on the signing workstation
     * and never enters this repository.
     *
     * Tests build their own keypair and pass the public key explicitly; nothing in the test suite
     * depends on this value.
     */
    const val EMBEDDED_PUBLIC_KEY: String =
        "MCowBQYDK2VwAyEAR3wqORqICuzQuC+vw7/ZjrBZ8eyDuWParoWTLyowMVs="

    // ------------------------------------------------------------------
    // Byte-level verification
    // ------------------------------------------------------------------

    /**
     * Verify [payload] against a Base64 Ed25519 [signatureBase64] made by the private key that
     * matches [publicKeyBase64] (X.509 SubjectPublicKeyInfo, Base64).
     *
     * @return `true` only on a genuine signature over exactly these bytes.
     */
    fun verify(payload: ByteArray, signatureBase64: String, publicKeyBase64: String): Boolean {
        if (payload.isEmpty()) {
            log.warn("Отказ в проверке подписи: пустые данные.")
            return false
        }
        if (signatureBase64.isBlank()) {
            log.warn("Отказ в проверке подписи: подпись не передана.")
            return false
        }
        val verifier = newVerifier(publicKeyBase64) ?: return false
        val signature = decodeSignature(signatureBase64) ?: return false

        return try {
            verifier.update(payload)
            val ok = verifier.verify(signature)
            if (!ok) log.warn("Подпись не совпала: файл не соответствует ключу релиза.")
            ok
        } catch (t: Throwable) {
            log.warn("Проверка подписи прервана ({}).", t.describe())
            false
        }
    }

    /**
     * Verify that the file at [path] matches the advertised [sha256] (hex, case-insensitive).
     *
     * This is the cheap gate: it catches truncated transfers and disk corruption, but it does
     * not establish authenticity, because whoever rewrote the artifact could rewrite the digest
     * in the feed as well. Pair it with [verifySignedFile] for anything that gets executed.
     */
    fun verifyFile(path: Path, sha256: String): Boolean {
        if (sha256.isBlank()) {
            log.warn("Отказ в проверке файла: не указан ожидаемый SHA-256.")
            return false
        }
        return try {
            if (!Files.isRegularFile(path)) {
                log.warn("Отказ в проверке файла: {} не является обычным файлом.", path)
                return false
            }
            val actual = Hashes.sha256(path)
            val ok = Hashes.constantTimeEquals(actual, sha256.trim().lowercase())
            if (!ok) {
                log.warn(
                    "SHA-256 не совпал для {} (ожидался {}, получен {}).",
                    path.fileName,
                    sha256.take(12),
                    actual.take(12),
                )
            }
            ok
        } catch (t: Throwable) {
            log.warn("Не удалось прочитать {} для проверки ({}).", path, t.describe())
            false
        }
    }

    /**
     * Verify [path] in a single pass: digest the bytes, and feed the same bytes to an Ed25519
     * verifier, so a 200 MB installer is read once rather than twice.
     *
     * Both gates must agree: the digest catches corruption, the signature catches substitution.
     * [publicKeyBase64] defaults to the embedded release key; tests pass their own.
     */
    fun verifySignedFile(
        path: Path,
        sha256: String,
        signatureBase64: String,
        publicKeyBase64: String = EMBEDDED_PUBLIC_KEY,
    ): Boolean {
        if (sha256.isBlank()) {
            log.warn("Отказ в проверке файла: не указан ожидаемый SHA-256.")
            return false
        }
        val verifier = newVerifier(publicKeyBase64) ?: return false
        val signature = decodeSignature(signatureBase64) ?: return false

        return try {
            if (!Files.isRegularFile(path)) {
                log.warn("Отказ в проверке файла: {} не является обычным файлом.", path)
                return false
            }
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path).use { input -> pump(input, digest, verifier) }

            val actual = with(com.lumen.launcher.util.Hashes) { digest.digest().toHex() }
            if (!Hashes.constantTimeEquals(actual, sha256.trim().lowercase())) {
                log.warn(
                    "SHA-256 не совпал для {} (ожидался {}, получен {}).",
                    path.fileName,
                    sha256.take(12),
                    actual.take(12),
                )
                return false
            }

            val ok = verifier.verify(signature)
            if (!ok) log.warn("Подпись не совпала: {} не соответствует ключу релиза.", path.fileName)
            ok
        } catch (t: Throwable) {
            log.warn("Проверка {} прервана ({}).", path.fileName, t.describe())
            false
        }
    }

    // ------------------------------------------------------------------
    // Key material
    // ------------------------------------------------------------------

    /** Build an Ed25519 [PublicKey] from a Base64 X.509 SubjectPublicKeyInfo. Throws on bad input. */
    fun publicKey(publicKeyBase64: String): PublicKey {
        val der = decoder.decode(publicKeyBase64.trim())
        require(der.isNotEmpty()) { "Ed25519 public key is empty" }
        return KeyFactory.getInstance(ALGORITHM).generatePublic(X509EncodedKeySpec(der))
    }

    /** A verifier primed with [publicKeyBase64], or `null` after logging a refusal. */
    private fun newVerifier(publicKeyBase64: String): Signature? {
        if (publicKeyBase64.isBlank()) {
            log.warn("Отказ в проверке подписи: открытый ключ не задан.")
            return null
        }
        return try {
            val key = publicKey(publicKeyBase64)
            Signature.getInstance(ALGORITHM).apply { initVerify(key) }
        } catch (t: Throwable) {
            log.warn("Отказ в проверке подписи: непригодный открытый ключ ({}).", t.describe())
            null
        }
    }

    private fun decodeSignature(signatureBase64: String): ByteArray? {
        if (signatureBase64.isBlank()) {
            log.warn("Отказ в проверке подписи: подпись не передана.")
            return null
        }
        val signature = try {
            decoder.decode(signatureBase64.trim())
        } catch (t: Throwable) {
            log.warn("Отказ в проверке подписи: подпись не является корректным Base64 ({}).", t.describe())
            return null
        }
        if (signature.isEmpty()) {
            log.warn("Отказ в проверке подписи: пустая подпись.")
            return null
        }
        return signature
    }

    private fun pump(input: InputStream, digest: MessageDigest, verifier: Signature) {
        val buffer = ByteArray(CHUNK)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            digest.update(buffer, 0, read)
            verifier.update(buffer, 0, read)
        }
    }

    private fun Throwable.describe(): String = message?.takeIf { it.isNotBlank() } ?: this::class.java.simpleName
}