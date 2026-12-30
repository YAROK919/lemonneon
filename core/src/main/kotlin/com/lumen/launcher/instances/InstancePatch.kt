package com.lumen.launcher.instances

import com.lumen.launcher.mods.LoaderKind
import java.nio.file.Path

/** Three-state field: leave untouched, set a value, or clear it. */
sealed interface Edit<out T> {
    data object Keep : Edit<Nothing>
    data class Set<T>(val value: T) : Edit<T>
    data object Clear : Edit<Nothing>
}

data class TargetEdit(
    val gameVersion: Edit<String> = Edit.Keep,
    val loaderKind: Edit<LoaderKind?> = Edit.Keep,
    val loaderVersion: Edit<String?> = Edit.Keep,
) {
    val isEmpty: Boolean get() =
        gameVersion is Edit.Keep && loaderKind is Edit.Keep && loaderVersion is Edit.Keep
}

data class WindowSize(val width: Int, val height: Int) {
    companion object {
        const val MIN = 320
        const val MAX = 3840
    }
}

/** A partial instance edit. Clear means "return to the launcher default", not "keep". */
data class InstancePatch(
    val name: Edit<String> = Edit.Keep,
    val target: TargetEdit? = null,
    val memoryMb: Edit<Int> = Edit.Keep,
    val javaPath: Edit<String?> = Edit.Keep,
    val jvmArgs: Edit<String?> = Edit.Keep,
    val windowSize: Edit<WindowSize?> = Edit.Keep,
    val icon: Edit<Path?> = Edit.Keep,
) {
    val isEmpty: Boolean get() =
        name is Edit.Keep && (target == null || target.isEmpty) && memoryMb is Edit.Keep &&
            javaPath is Edit.Keep && jvmArgs is Edit.Keep && windowSize is Edit.Keep &&
            icon is Edit.Keep
}

data class InstallPlan(
    val target: InstanceTarget,
    val profileId: String,
    val steps: List<InstallStep>,
)

sealed interface InstallStep {
    data class InstallLoader(
        val kind: LoaderKind,
        val gameVersion: String,
        val loaderVersion: String,
    ) : InstallStep

    data class PrepareVanilla(val gameVersion: String) : InstallStep
}

data class ReconfigureResult(
    val instance: Instance,
    val changed: Set<Change>,
    val install: InstallPlan?,
) {
    enum class Change {
        NAME, TARGET, MEMORY, JAVA, JVM_ARGS, WINDOW, ICON, TARGET_INCOMPLETE
    }
}

sealed interface InstanceStatus {
    data object Ready : InstanceStatus
    data object InvalidTarget : InstanceStatus
    data class NotInstalled(val profileId: String) : InstanceStatus
}
