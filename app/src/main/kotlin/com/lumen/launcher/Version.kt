package com.lumen.launcher

import com.lumen.launcher.version.BuildInfo

/**
 * The one place the launcher's own release number lives.
 *
 * Before 1.0.1 the version was written out in four places — `Services.kt`,
 * `CommandLineBuilder`, `CrashReport`, `LaunchService` — so a bump could land in three of them
 * and the fourth would keep advertising the old build to the game, to the crash bundle and to
 * the update feed. Every one of those call sites now reads this constant, and the MSI metadata
 * reads the same number through `build.gradle.kts`.
 *
 * As of 1.0.4 the number comes from `gradle/libs.versions.toml` alone: both modules generate a
 * stamp from it (`BuildStamp` here, `BuildInfo` in `:core`), so `FILE_VERSION` no longer has a
 * literal that could disagree with the installer.
 *
 * [Version.buildDate] and [Version.commit] are filled in at build time when the Git metadata is
 * available (see `app/build.gradle.kts`); they fall back to a readable placeholder rather than a
 * blank line in the About dialog.
 */
object Version {

    /** Semantic version of this build: what the UI shows and what the update feed compares. */
    const val APP_VERSION = BuildStamp.APP_VERSION

    /** Windows file-version four-tuple (`jpackage --app-version` uses the same string). */
    const val FILE_VERSION = BuildInfo.FILE_VERSION

    /** Product name baked into the installer and shown in the caption. */
    const val PRODUCT_NAME = "Lumen Launcher"

    /**
     * Commit the build was made from, or a placeholder.
     *
     * Injected by the `-Plumen.commit=<sha>` Gradle property when the checkout knows it; the
     * placeholder keeps the About dialog legible from a source archive.
     */
    val commit: String = buildCommit

    /**
     * Build timestamp in ISO form (`YYYY-MM-DD`), or a placeholder.
     *
     * Injected by `-Plumen.buildDate=<date>`. Fixed at compile time on purpose: a timestamp read
     * at runtime would change while the launcher runs, which would make the About dialog disagree
     * with the installer that produced the process.
     */
    val buildDate: String = buildBuildDate

    /** `Lumen Launcher 1.0.8` — the exact string the settings footer and About dialog show. */
    val displayName: String get() = "$PRODUCT_NAME $APP_VERSION"
}

/**
 * The stamp the `generateLumenVersion` task writes into `BuildStamp.kt` at build time.
 *
 * A system property was tried first and is wrong: `-D` reaches only a JVM the launch task starts,
 * so the packaged MSI would print the placeholder no matter what the build knew. Nothing outside
 * this module can mistake the generated object for a hand-written value, and the launcher cannot
 * edit a stamp it is reporting to the user.
 */
private val buildCommit: String = BuildStamp.COMMIT

private val buildBuildDate: String = BuildStamp.BUILD_DATE
