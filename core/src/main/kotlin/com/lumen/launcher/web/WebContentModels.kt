package com.lumen.launcher.web

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.mods.ModProjectType
import com.lumen.launcher.mods.ModSource
import java.nio.file.Path

/** What kind of remote link the installer was given. */
sealed interface WebContentUrl {
    /** A Modrinth project page with a slug or id in the path. */
    data class ModrinthProject(
        val slugOrId: String,
        val type: ModProjectType,
        val sourceUrl: String,
    ) : WebContentUrl

    /** A CurseForge project page with a numeric id or slug in the path. */
    data class CurseForgeProject(
        val slugOrId: String,
        val type: ModProjectType,
        val sourceUrl: String,
    ) : WebContentUrl

    /** A direct file URL or a URL that redirects to one. */
    data class DirectFile(val url: String, val fileName: String?) : WebContentUrl
}

/** Structured failure codes for the UI banner; messages are added at the presentation layer. */
enum class WebInstallErrorCode {
    BAD_URL,
    UNSUPPORTED_FILE,
    INCOMPATIBLE_VERSION,
    INCOMPATIBLE_LOADER,
    NOT_FOUND,
    DISTRIBUTION_FORBIDDEN,
    SIZE_LIMIT,
    NETWORK,
    IO,
}

class WebInstallException(
    val errorCode: WebInstallErrorCode,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** What a local or downloaded file actually is, decided from its contents rather than its name. */
enum class WebContentKind(val ext: String) {
    MOD_JAR(".jar"),
    SHADER_ZIP(".zip"),
    RESOURCEPACK_ZIP(".zip"),
    DATAPACK_ZIP(".zip"),
    MRPACK(".mrpack"),
    ;

    val contentType: ContentType? get() = when (this) {
        MOD_JAR -> ContentType.MOD
        SHADER_ZIP -> ContentType.SHADER
        RESOURCEPACK_ZIP -> ContentType.RESOURCEPACK
        DATAPACK_ZIP -> ContentType.DATAPACK
        MRPACK -> null
    }

    val projectType: ModProjectType? get() = when (this) {
        MOD_JAR -> ModProjectType.MOD
        SHADER_ZIP -> ModProjectType.SHADER
        RESOURCEPACK_ZIP -> ModProjectType.RESOURCEPACK
        DATAPACK_ZIP -> ModProjectType.DATAPACK
        MRPACK -> null
    }

    /** Directory inside an instance where this kind belongs. */
    val directoryName: String? get() = contentType?.let { when (it) {
        ContentType.MOD -> "mods"
        ContentType.SHADER -> "shaderpacks"
        ContentType.RESOURCEPACK -> "resourcepacks"
        ContentType.DATAPACK -> "datapacks"
    } }
}

/** Result of installing one link or one local file. */
data class WebInstallResult(
    val fileName: String,
    val kind: WebContentKind,
    val target: Path,
    val instanceId: Long? = null,
    val source: ModSource? = null,
    val projectTitle: String? = null,
    val dependenciesInstalled: List<String> = emptyList(),
    /** Set for `.mrpack` links: the caller can import the downloaded archive as a new instance. */
    val importedInstanceName: String? = null,
)

/** A candidate file discovered in the user's Downloads directory. */
data class PendingDownloadedContent(
    val fileName: String,
    val path: Path,
    val kind: WebContentKind,
    val detectedAt: Long = System.currentTimeMillis(),
)

/** Target context of the active instance, used for version/loader matching. */
data class WebInstallTarget(
    val instanceId: Long,
    val instanceName: String,
    val gameDir: Path,
    val gameVersion: String?,
    val loader: LoaderKind?,
)
