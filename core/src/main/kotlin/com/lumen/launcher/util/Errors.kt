package com.lumen.launcher.util

import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Error type carried up to the UI. The requirements are explicit: never silent. Every
 * user-visible failure has a machine code, a recovered-free Russian message, and a recovery
 * [action] the UI turns into a button.
 */
class LumenException(
    val code: ErrorCode,
    val userMessage: String,
    val action: RecoveryAction = RecoveryAction.None,
    cause: Throwable? = null,
    /** Raw technical detail for the log, never shown verbatim in the primary UI surface. */
    val technicalDetail: String? = cause?.message,
) : RuntimeException("$code: $userMessage", cause)

enum class ErrorCode {
    NETWORK, INTEGRITY, NOT_FOUND, INCOMPATIBLE, AUTH, JAVA_MISSING, DISK_FULL,
    PERMISSION_DENIED, CORRUPT_MANIFEST, PROCESS_FAILED, CANCELED, PLATFORM, UNEXPECTED,
}

sealed interface RecoveryAction {
    data object None : RecoveryAction
    data object Retry : RecoveryAction
    data object ReopenSettings : RecoveryAction
    data object Reauthenticate : RecoveryAction
    data object InstallJava : RecoveryAction
    data class OpenPath(val path: String) : RecoveryAction
    data object OpenLogs : RecoveryAction
    data object OpenVersionPicker : RecoveryAction
    data object VerifyIntegrity : RecoveryAction
    data object StartBisect : RecoveryAction
    data class DisableMod(val fileName: String) : RecoveryAction
    data class RaiseMemory(val mb: Int) : RecoveryAction
    data object OpenUpdateDialog : RecoveryAction
}

/** Convenience constructors so call sites stay terse. */
fun lumenError(
    code: ErrorCode,
    message: String,
    action: RecoveryAction = RecoveryAction.None,
    cause: Throwable? = null,
) = LumenException(code, message, action, cause)

/** Attach context without losing the typed code. */
fun <T> LumenException.withContext(prefix: String): LumenException =
    LumenException(code, "$prefix: $userMessage", action, this, technicalDetail)

/** Result wrapper used by repositories and services that fail in expected ways. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val error: LumenException) : Outcome<Nothing>

    fun getOrNull(): T? = (this as? Ok)?.value

    fun errorOrNull(): LumenException? = (this as? Err)?.error
}

inline fun <T> runOutcome(block: () -> T): Outcome<T> =
    try {
        Outcome.Ok(block())
    } catch (t: Throwable) {
        if (t is LumenException) Outcome.Err(t) else Outcome.Err(
            lumenError(ErrorCode.UNEXPECTED, "Непредвиденная ошибка. Подробности — в логах.", cause = t),
        )
    }

fun <T> Outcome<T>.fold(onOk: (T) -> Unit, onErr: (LumenException) -> Unit) {
    when (this) {
        is Outcome.Ok -> onOk(value)
        is Outcome.Err -> onErr(error)
    }
}

object Log {
    fun get(name: String): Logger = LoggerFactory.getLogger(name)
}