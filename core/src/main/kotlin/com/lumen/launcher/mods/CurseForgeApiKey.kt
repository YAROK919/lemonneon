package com.lumen.launcher.mods

/**
 * CurseForge key resolution in the contract's priority order.
 *
 * The environment wins over a user-entered key so an operator can always revoke a stored key
 * without touching the launcher's database. The user key wins over the bundled one so a revoked
 * bundled key can be overridden from Settings. Blank values never shadow the next source.
 *
 * All three inputs are parameters so the priority can be tested without touching the real process
 * environment, the credential store, or the generated build object.
 */
fun curseForgeApiKey(
    environment: Map<String, String> = System.getenv(),
    userKey: String? = null,
    bundledKey: String = BundledCurseForgeKey.key,
): String? = environment["LUMEN_CF_API_KEY"]?.trim()?.takeIf { it.isNotEmpty() }
    ?: environment["CURSEFORGE_API_KEY"]?.trim()?.takeIf { it.isNotEmpty() }
    ?: userKey?.trim()?.takeIf { it.isNotEmpty() }
    ?: bundledKey.trim().takeIf { it.isNotEmpty() }

/** Which source supplied the key currently in force; shown as a pill in Settings → Сеть. */
enum class CurseForgeKeySource {
    ENVIRONMENT, USER, BUNDLED, NONE;

    val label: String
        get() = when (this) {
            ENVIRONMENT -> "Ключ из окружения"
            USER -> "Свой ключ (зашифрован)"
            BUNDLED -> "Ключ встроен"
            NONE -> "Ключ не задан"
        }
}

/**
 * Key plus its source. The key is never printed: [toString] is overridden so an accidental log
 * or crash bundle can only reveal which source was used.
 */
data class ResolvedCurseForgeKey(
    val key: String?,
    val source: CurseForgeKeySource,
) {
    val present: Boolean get() = !key.isNullOrBlank()
    override fun toString(): String = "ResolvedCurseForgeKey(source=$source, present=$present)"
}

fun curseForgeKeySource(
    environment: Map<String, String> = System.getenv(),
    userKey: String? = null,
    bundledKey: String = BundledCurseForgeKey.key,
): CurseForgeKeySource = when {
    environment["LUMEN_CF_API_KEY"]?.trim().isNullOrEmpty() == false -> CurseForgeKeySource.ENVIRONMENT
    environment["CURSEFORGE_API_KEY"]?.trim().isNullOrEmpty() == false -> CurseForgeKeySource.ENVIRONMENT
    userKey?.trim().isNullOrEmpty() == false -> CurseForgeKeySource.USER
    bundledKey.trim().isNotEmpty() -> CurseForgeKeySource.BUNDLED
    else -> CurseForgeKeySource.NONE
}

fun resolveCurseForgeKey(
    environment: Map<String, String> = System.getenv(),
    userKey: String? = null,
    bundledKey: String = BundledCurseForgeKey.key,
): ResolvedCurseForgeKey {
    val source = curseForgeKeySource(environment, userKey, bundledKey)
    return ResolvedCurseForgeKey(
        key = curseForgeApiKey(environment, userKey, bundledKey),
        source = source,
    )
}