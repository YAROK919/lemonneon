package com.lumen.launcher.instances

import com.lumen.launcher.versions.VersionRepository

/** Local-only classification; it never touches the network. */
class InstanceStatusResolver(private val versions: VersionRepository) {
    fun statusOf(instance: Instance): InstanceStatus {
        val profileId = instance.target().profileId()
            ?: return InstanceStatus.InvalidTarget
        return if (versions.isAvailableOffline(profileId)) {
            InstanceStatus.Ready
        } else {
            InstanceStatus.NotInstalled(profileId)
        }
    }

    /** Plan what must be installed for [target] before it can be launched. */
    fun installPlan(target: InstanceTarget): InstallPlan? {
        val profileId = target.profileId() ?: return null
        if (versions.isAvailableOffline(profileId)) return null
        val steps = if (target.loaderKind == null) {
            listOf(InstallStep.PrepareVanilla(target.gameVersion))
        } else {
            listOf(
                InstallStep.InstallLoader(
                    kind = target.loaderKind,
                    gameVersion = target.gameVersion,
                    loaderVersion = requireNotNull(target.loaderVersion),
                ),
            )
        }
        return InstallPlan(target, profileId, steps)
    }
}
