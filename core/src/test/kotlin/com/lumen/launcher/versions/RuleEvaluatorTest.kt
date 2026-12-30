package com.lumen.launcher.versions

import com.lumen.launcher.versions.RuleEvaluator.Environment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Rule evaluation is the single highest-risk pure function in the launcher: a wrong verdict
 * produces a classpath with the wrong natives, a missing LWJGL jar, or missing module flags —
 * none of which are obvious at runtime. These tests therefore pin the documented semantics
 * against fixed environments rather than the test machine's own OS.
 */
class RuleEvaluatorTest {

    private val windows = Environment(osName = "windows", osArch = "x86_64", osVersion = "10.0")
    private val osx = Environment(osName = "osx", osArch = "aarch64", osVersion = "14.0")
    private val linuxArm = Environment(osName = "linux", osArch = "arm64", osVersion = "6.0")

    private fun allow(os: OsRule? = null, features: Map<String, Boolean>? = null) =
        Rule(action = "allow", os = os, features = features)

    private fun disallow(os: OsRule? = null, features: Map<String, Boolean>? = null) =
        Rule(action = "disallow", os = os, features = features)

    // ------------------------------------------------------------------
    // Empty / absent rules
    // ------------------------------------------------------------------

    @Test
    fun `no rules permits everything`() {
        assertTrue(RuleEvaluator.evaluate(null, windows))
        assertTrue(RuleEvaluator.evaluate(emptyList(), osx))
    }

    @Test
    fun `a rule with neither os nor features matches every machine`() {
        assertTrue(RuleEvaluator.evaluate(listOf(allow()), windows))
        assertTrue(RuleEvaluator.matches(allow(), linuxArm))
    }

    // ------------------------------------------------------------------
    // OS matching
    // ------------------------------------------------------------------

    @Test
    fun `os name must match exactly`() {
        assertTrue(RuleEvaluator.evaluate(listOf(allow(OsRule(name = "windows"))), windows))
        assertFalse(RuleEvaluator.evaluate(listOf(allow(OsRule(name = "windows"))), osx))
    }

    @Test
    fun `os arch is matched independently`() {
        val armOnly = listOf(allow(OsRule(name = "windows", arch = "arm64")))
        assertFalse(RuleEvaluator.evaluate(armOnly, windows))
        assertTrue(RuleEvaluator.evaluate(armOnly, windows.copy(osArch = "arm64")))
    }

    @Test
    fun `machine with no os version fails an os-version rule`() {
        val versioned = listOf(allow(OsRule(version = "10.0")))
        assertTrue(RuleEvaluator.evaluate(versioned, windows))
        assertFalse(RuleEvaluator.evaluate(versioned, windows.copy(osVersion = null)))
    }

    @Test
    fun `a missing os version on the rule matches anything`() {
        val rule = allow(OsRule(name = "windows"))
        assertTrue(RuleEvaluator.matches(rule, windows.copy(osVersion = null)))
    }

    // ------------------------------------------------------------------
    // Last match wins
    // ------------------------------------------------------------------

    @Test
    fun `the last matching entry decides`() {
        val rules = listOf(
            allow(),                         // matches everything
            disallow(OsRule(name = "osx")),  // does not match windows
        )
        // Nothing matches on Windows, so the default (allow) stands.
        assertTrue(RuleEvaluator.evaluate(rules, windows))
        // On macOS the disallow is the last match.
        assertFalse(RuleEvaluator.evaluate(rules, osx))
    }

    @Test
    fun `allow then disallow for the same machine disallows`() {
        val rules = listOf(allow(), disallow(OsRule(name = "windows")))
        assertFalse(RuleEvaluator.evaluate(rules, windows))
    }

    @Test
    fun `disallow then allow for the same machine allows`() {
        val rules = listOf(disallow(OsRule(name = "windows")), allow(OsRule(name = "windows")))
        assertTrue(RuleEvaluator.evaluate(rules, windows))
    }

    @Test
    fun `an unrelated os-specific disallow does not change the verdict`() {
        val rules = listOf(disallow(OsRule(name = "linux")), allow())
        assertTrue(RuleEvaluator.evaluate(rules, windows))
    }

    // ------------------------------------------------------------------
    // Features
    // ------------------------------------------------------------------

    @Test
    fun `a feature flag must match the requested value`() {
        val withMc = Environment(osName = "windows", osArch = "x86_64", osVersion = "10.0", features = mapOf("is_demo_user" to false))
        assertTrue(RuleEvaluator.evaluate(listOf(allow(features = mapOf("is_demo_user" to false))), withMc))
        assertFalse(RuleEvaluator.evaluate(listOf(allow(features = mapOf("is_demo_user" to true))), withMc))
    }

    @Test
    fun `a feature absent from the machine never matches`() {
        val rules = listOf(allow(features = mapOf("has_custom_resolution" to true)))
        assertFalse(RuleEvaluator.evaluate(rules, windows))
        assertTrue(RuleEvaluator.evaluate(rules, windows.copy(features = mapOf("has_custom_resolution" to true))))
    }

    @Test
    fun `every requested feature must agree`() {
        val env = Environment("windows", "x86_64", "10.0", features = mapOf("a" to true, "b" to false))
        assertTrue(RuleEvaluator.matches(allow(features = mapOf("a" to true)), env))
        assertFalse(RuleEvaluator.matches(allow(features = mapOf("a" to true, "b" to true)), env))
    }

    // ------------------------------------------------------------------
    // os.version patterns
    // ------------------------------------------------------------------

    @Test
    fun `plain version patterns are prefix matched`() {
        assertTrue(RuleEvaluator.matchesVersion("10.0", "10.0.26100"))
        assertFalse(RuleEvaluator.matchesVersion("10.0", "6.1.7601"))
        assertTrue(RuleEvaluator.matchesVersion("", "anything"))
    }

    @Test
    fun `an obviously regex version pattern is matched as a regex`() {
        assertTrue(RuleEvaluator.matchesVersion("10\\.0|6\\.1", "6.1.7601"))
        assertFalse(RuleEvaluator.matchesVersion("10\\.0|6\\.1", "11.0"))
    }

    @Test
    fun `a malformed regex pattern fails closed`() {
        assertFalse(RuleEvaluator.matchesVersion("[unclosed", "1.0"))
    }

    // ------------------------------------------------------------------
    // Libraries and arguments
    // ------------------------------------------------------------------

    @Test
    fun `allowed libraries drop the ones gated to another os`() {
        val keep = Library(name = "com.example:keep:1.0")
        val drop = Library(name = "com.example:drop:1.0", rules = listOf(disallow(OsRule(name = "windows"))))
        val kept = RuleEvaluator.allowedLibraries(listOf(keep, drop), windows)
        assertEquals(listOf(keep), kept)
    }

    @Test
    fun `arguments keep literals and gated values in order`() {
        val args = listOf(
            ArgumentValue(value = "-Dfirst=1"),
            ArgumentValue(values = listOf("-Dwin=1"), rules = listOf(allow(OsRule(name = "windows")))),
            ArgumentValue(values = listOf("-Dlinux=1"), rules = listOf(allow(OsRule(name = "linux")))),
            ArgumentValue(value = "-Dlast=1"),
        )
        assertEquals(listOf("-Dfirst=1", "-Dwin=1", "-Dlast=1"), RuleEvaluator.resolveArguments(args, windows))
        assertEquals(listOf("-Dfirst=1", "-Dlinux=1", "-Dlast=1"), RuleEvaluator.resolveArguments(args, linuxArm))
    }

    @Test
    fun `a rule gated argument list with several values keeps all of them`() {
        val args = listOf(
            ArgumentValue(values = listOf("-Da=1", "-Db=2"), rules = listOf(allow(OsRule(name = "linux")))),
        )
        assertEquals(listOf("-Da=1", "-Db=2"), RuleEvaluator.resolveArguments(args, linuxArm))
        assertEquals(emptyList<String>(), RuleEvaluator.resolveArguments(args, windows))
    }

    @Test
    fun `legacy minecraftArguments split drops duplicate separators`() {
        assertEquals(
            listOf("--username", "${'$'}{auth_player_name}", "--uuid", "x"),
            RuleEvaluator.parseLegacyArguments("--username \${auth_player_name}  --uuid   x"),
        )
        assertEquals(emptyList<String>(), RuleEvaluator.parseLegacyArguments(null))
        assertEquals(emptyList<String>(), RuleEvaluator.parseLegacyArguments("   "))
    }
}