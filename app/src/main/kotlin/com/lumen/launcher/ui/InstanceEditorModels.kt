package com.lumen.launcher.ui

import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.InstanceStatus
import com.lumen.launcher.instances.WindowSize
import com.lumen.launcher.mods.LoaderKind
import java.nio.file.Path

/** How the Java executable is selected in the instance editor. */
sealed interface JavaMode {
    data object Auto : JavaMode
    data class Custom(val path: String) : JavaMode
}

/** Everything the edit dialog shows. Lives in `AppState`, not in a dialog's `remember`. */
data class InstanceEditorDraft(
    val name: String,
    val gameVersion: String,
    val loaderKind: LoaderKind?,
    val loaderVersion: String?,
    val memoryMb: Int,
    val javaMode: JavaMode,
    val jvmArgs: String,
    val windowSize: WindowSize?,
    /** Icon picked by the user; null means keep the current one. */
    val iconSource: Path?,
    val iconCleared: Boolean,
)

data class InstanceEditorState(
    val instanceId: Long,
    val original: Instance,
    val draft: InstanceEditorDraft,
    val status: InstanceStatus,
    val installing: Boolean,
    val errors: List<String>,
    val targetChanged: Boolean,
    val loaderVersions: List<com.lumen.launcher.loaders.LoaderVersion>,
    val loaderVersionsLoading: Boolean,
) {
    val complete: Boolean get() = loaderKind == null || !loaderVersion.isNullOrBlank()

    private val loaderKind: LoaderKind? get() = draft.loaderKind
    private val loaderVersion: String? get() = draft.loaderVersion
}
