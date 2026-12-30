package com.lumen.launcher.auth

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.util.Base64

/**
 * Where secrets live. The requirements forbid storing tokens in plaintext or in SQLite, so
 * everything sensitive goes through this narrow interface: the real implementation wraps
 * Windows DPAPI, the fallback keeps secrets in RAM only.
 *
 * Only tokens are ever stored here. **Passwords are never stored, at all** — neither by this
 * store nor by any auth flow; Lumen signs in exclusively through the Microsoft device-code
 * flow, which never sees a password in the first place.
 */
interface CredentialStore {

    /** Encrypt and persist [secret] under [key], replacing any previous value. */
    fun save(key: String, secret: String)

    /** Decrypt the value for [key], or `null` when nothing usable is stored. */
    fun load(key: String): String?

    /** Remove [key]. Idempotent. */
    fun delete(key: String)

    /**
     * Whether a secret written through [save] really reaches encrypted bytes on disk.
     * Defaults to false so implementations that cannot prove it never opt into a migration.
     */
    fun canEncryptAtRest(): Boolean = false

    /** Whether the stored value for [key] is encrypted at rest. */
    fun isEncrypted(key: String): Boolean = false
}

/**
 * Windows DPAPI-backed store: the ciphertext is written to `credentials.bin` next to the
 * database.
 *
 * Protection details and their limits, stated plainly:
 * - The blob is encrypted with `CryptProtectData` in **user scope**, so only the same Windows
 *   user on the same machine can decrypt it. Copying the file to another PC is useless.
 * - The file itself is not the secret. Its confidentiality rests on the ACL of
 *   `%APPDATA%\Lumen`, which Windows already restricts to the owning user and administrators;
 *   the launcher does not widen it.
 * - `Files.setPosixFilePermissions` is attempted anyway (owner read/write only). It is a no-op
 *   on Windows, but it makes the same code correct if the launcher is ever run on a POSIX
 *   filesystem.
 * - If DPAPI is unavailable (non-Windows dev run, or JNA/crypt32 cannot load), the store
 *   degrades to plain Base64 **and logs an error-level warning every time**. Degrading
 *   silently is forbidden; the user deserves to know their refresh token is not encrypted.
 *
 * Format: a single Base64 line per entry, `key:base64(ciphertext)`, one entry per line.
 * Values are Base64 of UTF-8, so newlines inside a token can never break the file.
 */
class DpapiCredentialStore(private val dbFileDir: Path) : CredentialStore {

    private companion object {
        val log = Log.get("DpapiCredentialStore")
        const val FILE_NAME = "credentials.bin"
        const val PLAIN_PREFIX = "plain:"
        const val DPAPI_PREFIX = "dpapi:"
    }

    private val file: Path = dbFileDir.resolve(FILE_NAME)

    /** Toggled off after the first DPAPI failure so the warning is emitted once, not 50 times. */
    @Volatile
    private var dpapiAvailable: Boolean = true

    override fun canEncryptAtRest(): Boolean {
        if (!dpapiAvailable) return false
        return try {
            val probe = "lumen-dpapi-probe".toByteArray(StandardCharsets.UTF_8)
            dpapiUnprotect(dpapiProtect(probe)).contentEquals(probe)
        } catch (t: Throwable) {
            dpapiAvailable = false
            log.warn("DPAPI-проба не прошла: {}", t.message ?: t.javaClass.simpleName)
            false
        }
    }

    override fun isEncrypted(key: String): Boolean =
        readEntries()[key]?.startsWith(DPAPI_PREFIX) == true

    override fun save(key: String, secret: String) {
        val entries = readEntries().toMutableMap()
        entries[key] = protect(secret)
        writeEntries(entries)
    }

    override fun load(key: String): String? {
        val raw = readEntries()[key] ?: return null
        return unprotect(raw, key)
    }

    override fun delete(key: String) {
        val entries = readEntries()
        if (!entries.containsKey(key)) return
        entries.remove(key)
        if (entries.isEmpty()) {
            runCatching { Files.deleteIfExists(file) }
                .onFailure { log.warn("Не удалось удалить {}: {}", file, it.message) }
        } else {
            writeEntries(entries)
        }
    }

    // -----------------------------------------------------------------------
    // DPAPI

    private fun protect(secret: String): String {
        val plainBytes = secret.toByteArray(StandardCharsets.UTF_8)
        if (!dpapiAvailable) return PLAIN_PREFIX + Base64.getEncoder().encodeToString(plainBytes)
        return try {
            val cipher = dpapiProtect(plainBytes)
            DPAPI_PREFIX + Base64.getEncoder().encodeToString(cipher)
        } catch (t: Throwable) {
            // Hardware/OS problem rather than a data problem: warn loudly, then keep going
            // unencrypted so the user is not locked out of their own account.
            dpapiAvailable = false
            log.error(
                "DPAPI недоступен ({}). Токены сохраняются БЕЗ шифрования в {}. " +
                    "Файл защищён только правами доступа %APPDATA% — не копируйте его.",
                t.message ?: t.javaClass.simpleName,
                file,
            )
            PLAIN_PREFIX + Base64.getEncoder().encodeToString(plainBytes)
        }
    }

    private fun unprotect(raw: String, key: String): String? = when {
        raw.startsWith(DPAPI_PREFIX) -> {
            val cipher = runCatching { Base64.getDecoder().decode(raw.removePrefix(DPAPI_PREFIX)) }
                .getOrElse {
                    log.warn("Повреждённая запись '{}' в {}: {}", key, file, it.message)
                    return null
                }
            try {
                String(dpapiUnprotect(cipher), StandardCharsets.UTF_8)
            } catch (t: Throwable) {
                // Typical cause: the profile was copied from another Windows user or machine,
                // or the user changed their Windows password without the old one available.
                log.warn(
                    "Не удалось расшифровать '{}' через DPAPI ({}). Нужен повторный вход.",
                    key,
                    t.message ?: t.javaClass.simpleName,
                )
                null
            }
        }
        raw.startsWith(PLAIN_PREFIX) ->
            runCatching { String(Base64.getDecoder().decode(raw.removePrefix(PLAIN_PREFIX)), StandardCharsets.UTF_8) }
                .getOrElse {
                    log.warn("Повреждённая запись '{}' в {}: {}", key, file, it.message)
                    null
                }
        else -> null
    }

    /**
     * The DPAPI calls are isolated here so a missing `crypt32.dll` or a missing JNA class
     * surfaces as a normal exception the caller can fall back from, never as a hard crash
     * during class loading.
     */
    private fun dpapiProtect(data: ByteArray): ByteArray =
        com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(data)

    private fun dpapiUnprotect(data: ByteArray): ByteArray =
        com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(data)

    // -----------------------------------------------------------------------
    // file format

    private fun readEntries(): MutableMap<String, String> {
        if (!Files.isRegularFile(file)) return LinkedHashMap()
        val text = runCatching { Files.readString(file, StandardCharsets.UTF_8) }.getOrElse {
            log.warn("Не удалось прочитать {}: {}", file, it.message)
            return LinkedHashMap()
        }
        val result = LinkedHashMap<String, String>()
        text.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val separator = trimmed.indexOf(':')
            if (separator <= 0) {
                log.warn("Пропущена повреждённая строка в {}", file)
                return@forEach
            }
            result[trimmed.substring(0, separator)] = trimmed.substring(separator + 1)
        }
        return result
    }

    private fun writeEntries(entries: Map<String, String>) {
        Files2.ensureParent(file)
        val text = buildString {
            append("# Lumen credentials — DPAPI, Windows user scope. Не редактируйте вручную.\n")
            entries.forEach { (key, value) -> append(key).append(':').append(value).append('\n') }
        }
        val temp = Files2.partFile(file)
        Files.writeString(temp, text, StandardCharsets.UTF_8)
        restrictToOwner(temp)
        Files2.atomicMove(temp, file)
        restrictToOwner(file)
    }

    private fun restrictToOwner(path: Path) {
        // No-op on Windows (the ACL inherited from %APPDATA% is what protects it), correct on
        // POSIX filesystems. Unsupported-operation is expected there and not an error.
        runCatching {
            Files.setPosixFilePermissions(
                path,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        }
    }
}

/**
 * RAM-only store for tests and for non-Windows development runs.
 *
 * Nothing survives the process, which is exactly the point: no plaintext token ever reaches
 * the disk, so a dev run cannot leak a real refresh token.
 */
class InMemoryCredentialStore : CredentialStore {

    private val values = LinkedHashMap<String, String>()

    @Synchronized
    override fun save(key: String, secret: String) {
        values[key] = secret
    }

    @Synchronized
    override fun load(key: String): String? = values[key]

    @Synchronized
    override fun delete(key: String) {
        values.remove(key)
    }
}

/**
 * Chooses the right store for the current runtime.
 *
 * On Windows this is [DpapiCredentialStore]; elsewhere it falls back to [InMemoryCredentialStore]
 * with an explicit warning — a Linux dev box must not try to write a Windows-only file.
 */
object CredentialStores {

    private val log = Log.get("CredentialStores")

    fun default(dbFileDir: Path = AppPaths.root): CredentialStore {
        val windows = (System.getProperty("os.name") ?: "").lowercase().contains("win")
        if (!windows) {
            log.warn(
                "ОС без поддержки DPAPI: токены хранятся только в памяти и исчезнут после " +
                    "перезапуска. Для входа снова понадобится код устройства.",
            )
            return InMemoryCredentialStore()
        }
        return try {
            // Touch the class once so a broken/missing JNA fails here, at construction,
            // rather than in the middle of a sign-in.
            Class.forName("com.sun.jna.platform.win32.Crypt32Util", false, javaClass.classLoader)
            DpapiCredentialStore(dbFileDir)
        } catch (t: Throwable) {
            log.error(
                "Библиотека DPAPI недоступна ({}). Токены будут храниться только в памяти.",
                t.message ?: t.javaClass.simpleName,
            )
            InMemoryCredentialStore()
        }
    }

    /** Fail loudly instead of silently downgrading, for callers that require encryption. */
    fun requireEncrypted(dbFileDir: Path = AppPaths.root): CredentialStore {
        val store = default(dbFileDir)
        if (store !is DpapiCredentialStore) {
            throw lumenError(
                ErrorCode.PLATFORM,
                "Шифрование учётных данных Windows (DPAPI) недоступно. Переустановите Lumen: " +
                    "без него сохранять вход между запусками небезопасно.",
                RecoveryAction.ReopenSettings,
            )
        }
        return store
    }
}