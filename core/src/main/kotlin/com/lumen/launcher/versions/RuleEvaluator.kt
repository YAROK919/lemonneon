package com.lumen.launcher.versions

import com.lumen.launcher.util.Platform

/**
 * Evaluates Mojang's `rules` predicate lists against the current machine.
 *
 * This is the highest-risk part of the whole launcher per the spec: getting it wrong produces
 * a wrong classpath (natives for the wrong OS, missing LWJGL jars) or missing JVM flags.
 *
 * The rules are: a list of `{action: allow|disallow, os?: {...}, features?: {...}}`. A list
 * matches when its LAST matching entry is `allow`. Absent `os`/`features` means "matches
 * everything"; a present key must match the machine, otherwise the entry does not match.
 */
object RuleEvaluator {

    /** Machine context; overridable so tests can simulate Linux/ARM without a VM. */
    data class Environment(
        val osName: String,
        val osArch: String,
        val osVersion: String?,
        val features: Map<String, Boolean> = emptyMap(),
    ) {
        companion object {
            fun current(features: Map<String, Boolean> = emptyMap()): Environment = Environment(
                osName = Platform.mojangOsName,
                osArch = Platform.mojangArch,
                osVersion = System.getProperty("os.version"),
                features = features,
            )
        }
    }

    private val CURRENT = Environment.current()

    /**
     * Does this list of rules permit inclusion?
     *
     * An empty list permits by default (a library that carries no rules is loaded everywhere).
     * A non-empty list denies by default: a library gated with only `allow` rules must not
     * appear on a machine none of them describe — that default is what keeps OS-specific
     * natives off the wrong platform. The LAST matching entry decides when several match.
     */
    fun evaluate(rules: List<Rule>?, env: Environment = CURRENT): Boolean {
        if (rules.isNullOrEmpty()) return true
        var allowed = false
        for (rule in rules) {
            if (!matches(rule, env)) continue
            allowed = rule.isAllow
        }
        return allowed
    }

    fun matches(rule: Rule, env: Environment = CURRENT): Boolean {
        rule.os?.let { os ->
            if (os.name != null && os.name != env.osName) return false
            if (os.arch != null && os.arch != env.osArch) return false
            if (os.version != null) {
                val actual = env.osVersion ?: return false
                if (!matchesVersion(os.version, actual)) return false
            }
        }
        rule.features?.let { features ->
            for ((key, required) in features) {
                if (env.features[key] != required) return false
            }
        }
        return true
    }

    /**
     * `os.version` in manifests is a pattern such as `10\.` or `10\\.0|6\\.1`. It is evaluated
     * as a regex searched inside the machine's version; a pattern that does not compile never
     * matches. Plain dotted numbers behave as a prefix because that is how Mojang writes them.
     */
    fun matchesVersion(pattern: String, version: String): Boolean {
        if (pattern.isEmpty()) return true
        if (pattern.any { it in "()[]{}|\\^$.?*+" }) {
            return runCatching { Regex(pattern).containsMatchIn(version) }.getOrDefault(false)
        }
        return version.startsWith(pattern)
    }

    /** Filter a list of [Library] to those allowed on this machine. */
    fun allowedLibraries(libraries: List<Library>, env: Environment = CURRENT): List<Library> =
        libraries.filter { evaluate(it.rules, env) }

    /** Flatten a rule-gated argument list into the literal argv entries to pass to the JVM. */
    fun resolveArguments(arguments: List<ArgumentValue>, env: Environment = CURRENT): List<String> =
        buildList {
            for (arg in arguments) {
                if (arg.isLiteral) {
                    add(arg.value!!)
                } else {
                    if (evaluate(arg.rules, env)) addAll(arg.values)
                }
            }
        }

    /** Parse the legacy `minecraftArguments` space-separated string into a list. */
    fun parseLegacyArguments(raw: String?): List<String> =
        raw?.split(' ')?.filter { it.isNotBlank() } ?: emptyList()
}