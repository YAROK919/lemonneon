package com.lumen.launcher.mods

import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.util.Log

/** `meta` key that held a manual key before DPAPI storage. */
const val LEGACY_CURSEFORGE_META_KEY: String = "integrations.curseforge.key"

/** `meta` flag set once a manual key has been safely moved. */
const val CURSEFORGE_MIGRATED_FLAG: String = "integrations.curseforge.migrated"

/** Credential-store key for the current manual key. */
const val CURSEFORGE_CREDENTIAL_KEY: String = "curseforge.api_key"

/**
 * One-time move of a manually entered CurseForge key from SQLite `meta` into [CredentialStore].
 *
 * The plaintext row is deleted only after the encrypted write has been read back and confirmed
 * encrypted. If the store can only degrade to Base64, the key stays in `meta`: writing it to the
 * credential file would look like encryption while providing none.
 */
class CurseForgeKeyMigration(
    private val db: Db,
    private val credentials: CredentialStore,
) {
    enum class Outcome {
        NOTHING_TO_DO,
        MIGRATED,
        ALREADY_MIGRATED,
        SKIPPED_STORE_UNAVAILABLE,
        FAILED,
    }

    data class Result(val outcome: Outcome, val message: String? = null)

    private val log = Log.get("CurseForgeKeyMigration")

    fun run(): Result {
        if (runCatching { Queries.getMeta(db, CURSEFORGE_MIGRATED_FLAG) }.getOrNull() == "1") {
            return Result(Outcome.ALREADY_MIGRATED)
        }
        val legacy = runCatching {
            Queries.getMeta(db, LEGACY_CURSEFORGE_META_KEY)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrElse {
            log.warn("Не удалось прочитать старый ключ CurseForge из meta: {}", it.message)
            return Result(Outcome.FAILED, "Не удалось прочитать сохранённый ключ CurseForge.")
        }
        if (legacy == null) {
            runCatching { Queries.setMeta(db, CURSEFORGE_MIGRATED_FLAG, "1") }
            return Result(Outcome.NOTHING_TO_DO)
        }
        if (!runCatching { credentials.canEncryptAtRest() }.getOrDefault(false)) {
            log.warn("DPAPI недоступен: ключ CurseForge остаётся в meta до восстановления шифрования.")
            return Result(
                Outcome.SKIPPED_STORE_UNAVAILABLE,
                "Шифрование учётных данных недоступно: ключ CurseForge пока хранится в базе.",
            )
        }
        return try {
            credentials.save(CURSEFORGE_CREDENTIAL_KEY, legacy)
            val verified = credentials.load(CURSEFORGE_CREDENTIAL_KEY) == legacy &&
                credentials.isEncrypted(CURSEFORGE_CREDENTIAL_KEY)
            if (!verified) {
                runCatching { credentials.delete(CURSEFORGE_CREDENTIAL_KEY) }
                log.warn("Проверка шифрования ключа CurseForge не прошла; старая запись сохранена.")
                return Result(
                    Outcome.SKIPPED_STORE_UNAVAILABLE,
                    "Не удалось подтвердить шифрование ключа CurseForge; старое хранилище сохранено.",
                )
            }
            Queries.setMeta(db, CURSEFORGE_MIGRATED_FLAG, "1")
            Queries.deleteMeta(db, LEGACY_CURSEFORGE_META_KEY)
            // The plaintext may still live in WAL frames; compacting removes the residual copy.
            // A failed VACUUM does not undo a completed migration and is not worth failing startup.
            runCatching {
                db.conn.createStatement().use { st ->
                    st.execute("PRAGMA wal_checkpoint(TRUNCATE)")
                    st.execute("VACUUM")
                }
            }.onFailure { log.warn("Не удалось уплотнить базу после миграции ключа: {}", it.message) }
            log.info("Ключ CurseForge перенесён из meta в защищённое хранилище.")
            Result(Outcome.MIGRATED)
        } catch (t: Throwable) {
            runCatching { credentials.delete(CURSEFORGE_CREDENTIAL_KEY) }
            log.warn("Миграция ключа CurseForge не удалась: {}", t.message)
            Result(Outcome.FAILED, "Не удалось перенести ключ CurseForge в защищённое хранилище.")
        }
    }
}
