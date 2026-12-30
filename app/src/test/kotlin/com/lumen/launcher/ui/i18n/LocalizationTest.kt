package com.lumen.launcher.ui.i18n

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalizationTest {

    @Test
    fun `stage 2 keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "nav.home",
            "nav.library",
            "nav.servers",
            "nav.monitoring",
            "nav.settings",
            "catalog.prevPage",
            "catalog.nextPage",
            "catalog.pageOf",
            "catalog.pageNumber",
            "catalog.resultsCount",
            "catalog.loadingPage",
            "webInstall.title",
            "webInstall.urlPlaceholder",
            "webInstall.install",
            "webInstall.installing",
            "webInstall.openBrowser",
            "webInstall.autoWatch",
            "webInstall.autoWatchHint",
            "webInstall.pendingTitle",
            "webInstall.installInto",
            "webInstall.hide",
            "webInstall.kindMod",
            "webInstall.kindShader",
            "webInstall.kindResourcepack",
            "webInstall.kindDatapack",
            "webInstall.kindModpack",
            "webInstall.dropTitle",
            "webInstall.dropHint",
            "webInstall.selectInstanceFirst",
            "webInstall.depsSuffix",
            "webInstall.installedBanner",
            "webInstall.modpackReady",
            "webInstall.badUrl",
            "webInstall.unsupportedFile",
            "webInstall.incompatibleVersion",
            "webInstall.incompatibleLoader",
            "webInstall.notFound",
            "webInstall.distributionForbidden",
            "webInstall.sizeLimit",
            "webInstall.networkError",
            "webInstall.ioError",
            "theme.snowCaps",
            "theme.snowCapsHint",
            "theme.santaHat",
            "theme.santaHatHint",
            "theme.backgroundChristmasTree",
            "theme.christmasTreeHint",
            "theme.chooseImage",
            "theme.replaceImage",
            "theme.resetBackground",
            "theme.backgroundResetDone",
            "theme.scale",
            "theme.scaleFill",
            "theme.scaleFit",
            "theme.imageFilterLabel",
            "theme.allFilesFilterLabel",
            "theme.chooseImageDialogTitle",
            "theme.imageDecodeError",
            "theme.imageMissingBanner",
            "ui.0008",
            "settings.trayOnClose",
            "settings.trayOnCloseHint",
            "skin.loadProfileError",
            "skin.invalidPngError",
            "skin.readFileError",
            "skin.uploadError",
            "skin.capeError",
            "skin.resetError",
            "skin.choosePngDialog",
            "cfKey.env",
            "cfKey.user",
            "cfKey.bundled",
            "cfKey.none",
            "contentType.mod",
            "contentType.shader",
            "contentType.resourcepack",
            "contentType.datapack",
            "contentType.modsPlural",
            "contentType.shadersPlural",
            "contentType.resourcepacksPlural",
            "contentType.datapacksPlural",
            "settings.updates",
            "update.cardTitle",
            "update.cardSubtitle",
            "update.currentVersion",
            "update.channelBeta",
            "update.channelStable",
            "update.includePrereleases",
            "update.includePrereleasesHint",
            "update.checkButton",
            "update.checking",
            "update.upToDate",
            "update.availableTitle",
            "update.availableBanner",
            "update.openDetails",
            "update.whatsNew",
            "update.noNotes",
            "update.updateNow",
            "update.remindLater",
            "update.downloadBrowser",
            "update.downloading",
            "update.downloadingUnknown",
            "update.verifying",
            "update.installing",
            "update.cancelled",
            "update.errorOffline",
            "update.errorRateLimited",
            "update.errorNotFound",
            "update.errorParse",
            "update.errorTooOld",
            "update.errorGeneric",
            "update.errorIntegrity",
            "update.errorLaunch",
            "support.title",
            "support.subtitle",
            "support.exportBundle",
            "support.exporting",
            "support.exportSuccess",
            "support.exportFailed",
            "support.reportIssue",
            "support.saveDialogTitle",
        )

        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            assertEquals("ru", Localization.currentCode())
            val ruValues = keys.associateWith { Localization.tr(it) }
            ruValues.forEach { (key, value) ->
                assertTrue(value.isNotBlank(), "Empty RU value for $key")
            }

            Localization.select("en")
            assertEquals("en", Localization.currentCode())
            val enValues = keys.associateWith { Localization.tr(it) }
            enValues.forEach { (key, value) ->
                assertTrue(value.isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    value.any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key: $value",
                )
                assertNotEquals(ruValues[key], value, "RU and EN values should differ for $key")
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `entire RU and EN dictionaries match 1-to-1 with valid placeholders and no blanks`() {
        val ru = Localization.ruCatalogForTest()
        val en = Localization.enCatalogForTest()
        assertEquals(ru.keys, en.keys, "RU and EN keys must match 1-to-1")

        val placeholderRegex = Regex("""%\d+\$[sdfox]|%[sdfox]""")
        for (key in ru.keys) {
            val ruValue = ru.getValue(key)
            val enValue = en.getValue(key)
            assertTrue(ruValue.isNotBlank(), "Blank RU value for $key")
            assertTrue(enValue.isNotBlank(), "Blank EN value for $key")
            assertFalse(
                enValue.any { it in '\u0400'..'\u04FF' },
                "Cyrillic leaked into EN dictionary for $key: $enValue",
            )
            val ruPlaceholders = placeholderRegex.findAll(ruValue).map { it.value }.sorted().toList()
            val enPlaceholders = placeholderRegex.findAll(enValue).map { it.value }.sorted().toList()
            assertEquals(ruPlaceholders, enPlaceholders, "Placeholder mismatch for $key")
        }
    }

    @Test
    fun `stage 1 release 1_0_6 keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "update.titleBarPill",
            "playtime.hoursMinutes",
            "playtime.minutesOnly",
            "modUpdate.checkButton",
            "modUpdate.checking",
            "modUpdate.noLoader",
            "modUpdate.noneFound",
            "modUpdate.foundCount",
            "modUpdate.checkError",
            "modUpdate.updateAllCount",
            "modUpdate.autoBackupWorlds",
            "modUpdate.backingUpWorlds",
            "modUpdate.backingUp",
            "modUpdate.downloading",
            "modUpdate.doneAll",
            "modUpdate.donePartial",
            "modUpdate.batchError",
            "modUpdate.rollback",
            "modUpdate.rollingBack",
            "modUpdate.rollbackDone",
            "modUpdate.rollbackError",
            "modUpdate.openBackupFolder",
            "preset.sectionTitle",
            "preset.lowEnd.title",
            "preset.lowEnd.desc",
            "preset.graphics.title",
            "preset.graphics.desc",
            "preset.pvp.title",
            "preset.pvp.desc",
            "preset.starting",
            "preset.resolving",
            "preset.installing",
            "preset.noLoader",
            "preset.done",
            "preset.doneWithSkipped",
            "preset.error",
            "screenshots.title",
            "screenshots.refresh",
            "screenshots.openFolder",
            "screenshots.empty",
            "screenshots.loadingThumb",
            "screenshots.open",
            "screenshots.copyShort",
            "screenshots.copied",
            "screenshots.copyError",
            "worlds.backupSingle",
            "worlds.backingUp",
            "worlds.backupSingleSuccess",
            "worlds.notFound",
            "worlds.autoBackupBeforeModUpdate",
        )
        val allowIdentical = setOf("preset.pvp.title")
        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            val ruValues = keys.associateWith { Localization.tr(it) }
            Localization.select("en")
            val enValues = keys.associateWith { Localization.tr(it) }
            for (key in keys) {
                assertTrue(ruValues.getValue(key).isNotBlank(), "Empty RU value for $key")
                assertTrue(enValues.getValue(key).isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    enValues.getValue(key).any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key",
                )
                if (key !in allowIdentical) {
                    assertNotEquals(ruValues.getValue(key), enValues.getValue(key), "RU and EN match for $key")
                }
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `stage 3 lumen cloud keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "nav.help",
            "cloud.presence",
            "cloud.screenTitle",
            "cloud.statusOnline",
            "cloud.statusOffline",
            "cloud.statusNotConfigured",
            "cloud.notConfigured",
            "cloud.tab.ai",
            "cloud.tab.tickets",
            "cloud.tab.ticketsUnread",
            "cloud.tab.staff",
            "cloud.tab.team",
            "cloud.role.user",
            "cloud.role.helper",
            "cloud.role.owner",
            "cloud.ticketStatus.open",
            "cloud.ticketStatus.in_progress",
            "cloud.ticketStatus.closed",
            "cloud.ai.quickCrash",
            "cloud.ai.quickFps",
            "cloud.ai.quickMods",
            "cloud.ai.analyzeCrash",
            "cloud.tickets.create",
            "cloud.tickets.attachBundle",
            "cloud.staff.claim",
            "cloud.team.promoteHelper",
            "cloud.team.revokeHelper",
            "cloud.ownerBootstrapTitle",
            "cloud.settings.title",
            "cloud.errorRateLimited",
        )
        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            val ruValues = keys.associateWith { Localization.tr(it) }
            Localization.select("en")
            val enValues = keys.associateWith { Localization.tr(it) }
            for (key in keys) {
                assertTrue(ruValues.getValue(key).isNotBlank(), "Empty RU value for $key")
                assertTrue(enValues.getValue(key).isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    enValues.getValue(key).any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key",
                )
                assertNotEquals(ruValues.getValue(key), enValues.getValue(key), "RU and EN match for $key")
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `stage 4 share rpc and skin keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "share.shareButton",
            "share.importButton",
            "share.dialogTitle",
            "share.dialogSubtitle",
            "share.generate",
            "share.copyCode",
            "share.importTitle",
            "share.importAction",
            "share.invalidCode",
            "rpc.menuDetails",
            "rpc.playingDetails",
            "skin.uploadCustomPng",
            "skin.localSaved",
            "skin.previewFlipHint",
            "skin.offlineLocalHint",
        )
        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            val ruValues = keys.associateWith { Localization.tr(it) }
            Localization.select("en")
            val enValues = keys.associateWith { Localization.tr(it) }
            for (key in keys) {
                assertTrue(ruValues.getValue(key).isNotBlank(), "Empty RU value for $key")
                assertTrue(enValues.getValue(key).isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    enValues.getValue(key).any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key",
                )
                assertNotEquals(ruValues.getValue(key), enValues.getValue(key), "RU and EN match for $key")
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `no string contains unescaped percent before backslash and all catalog entries format cleanly`() {
        val unescapedPercentBackslash = Regex("""%\\""")
        val placeholderRegex = Regex("""%(?:(\d+)\$)?(?:\.\d+)?([sdfoxX])""")
        val ru = Localization.ruCatalogForTest()
        val en = Localization.enCatalogForTest()

        fun checkCatalog(lang: String, catalog: Map<String, String>) {
            for ((key, value) in catalog) {
                val withoutEscaped = value.replace("%%", "")
                assertFalse(
                    unescapedPercentBackslash.containsMatchIn(withoutEscaped),
                    "Unescaped %\\ found in $lang[$key]: $value",
                )

                val matches = placeholderRegex.findAll(withoutEscaped).toList()
                val argCount = matches.mapIndexed { idx, m ->
                    m.groupValues[1].toIntOrNull() ?: (idx + 1)
                }.maxOrNull() ?: 0

                val args = Array<Any?>(argCount) { "x" }
                for ((idx, m) in matches.withIndex()) {
                    val slot = (m.groupValues[1].toIntOrNull() ?: (idx + 1)) - 1
                    args[slot] = when (m.groupValues[2]) {
                        "d", "o", "x", "X" -> 42
                        "f" -> 1.5
                        else -> "val"
                    }
                }
                // Call String.format directly so any IllegalFormatException fails the test.
                val formatted = String.format(java.util.Locale.ROOT, value, *args)
                assertTrue(formatted.isNotBlank(), "Formatted string blank for $lang[$key]")
            }
        }

        checkCatalog("ru", ru)
        checkCatalog("en", en)

        val previous = Localization.currentCode()
        try {
            for (lang in listOf("ru", "en")) {
                Localization.select(lang)
                val aboutText = Localization.format("ui.0336")
                assertTrue(aboutText.contains("%APPDATA%\\Lumen"), "Unexpected ui.0336 in $lang: $aboutText")
                assertFalse(aboutText.contains("%%"), "Double percent leaked in ui.0336 ($lang): $aboutText")

                val skinHint = Localization.format("skin.offlineLocalHint")
                assertTrue(skinHint.contains("%APPDATA%\\Lumen\\skins\\"), "Unexpected skin.offlineLocalHint in $lang: $skinHint")
                assertFalse(skinHint.contains("%%"), "Double percent leaked in skin.offlineLocalHint ($lang): $skinHint")

                // Missing format args must fall back safely instead of crashing UI.
                val fallback = Localization.format("ui.0002")
                assertEquals(Localization.tr("ui.0002"), fallback)

                // Invalid format specifier (%\) must fall back safely without throwing UnknownFormatConversionException.
                val badTemplate = "Stored in %APPDATA%\\Lumen\\skins"
                assertEquals(badTemplate, Localization.formatTemplate(badTemplate, "arg"))
                assertTrue(Localization.formatTemplate(Localization.strings.lastPlayedColon, "today").contains("today"))
                assertTrue(Localization.formatTemplate(Localization.strings.memoryLine, 4).contains("4"))
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `stage 1 release 1_0_8 keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "catalog.sourceAll",
            "catalog.versionFilterInstance",
            "catalog.versionFilterAll",
            "shaderPrompt.title",
            "shaderPrompt.bodyWithLoader",
            "shaderPrompt.bodyNoLoader",
            "shaderPrompt.installAuto",
            "shaderPrompt.shaderOnly",
            "shaderPrompt.installingLoader",
            "shaderPrompt.loaderUnavailable",
            "shaderPrompt.installedBoth",
            "instanceContent.cardTitle",
            "instanceContent.shadersTab",
            "instanceContent.resourcepacksTab",
            "instanceContent.emptyShaders",
            "instanceContent.emptyResourcepacks",
            "instanceContent.openShadersFolder",
            "instanceContent.openResourcepacksFolder",
            "instanceContent.openModsFolder",
            "installed.filterAll",
            "installed.filterMods",
            "installed.filterShaders",
            "installed.filterResourcepacks",
            "installed.filterDatapacks",
            "modToggle.on",
            "modToggle.off",
            "modToggle.conflictError",
            "deps.checkButton",
            "deps.checking",
            "deps.allSatisfied",
            "deps.missingBanner",
            "deps.missingSummaryTitle",
            "deps.installAllButton",
            "deps.installing",
            "deps.installedDone",
            "deps.missingForMod",
            "deps.error",
            "clone.button",
            "clone.shortButton",
            "clone.dialogTitle",
            "clone.dialogSubtitle",
            "clone.newNameLabel",
            "clone.newNamePlaceholder",
            "clone.copySuffix",
            "clone.includeSaves",
            "clone.includeSavesHint",
            "clone.includeSavesSize",
            "clone.action",
            "clone.cloningProgress",
            "clone.doneBanner",
            "clone.cancelledBanner",
            "clone.error",
            "memory.recommendedZone",
            "memory.systemInfo",
            "memory.pickOptimal",
            "memory.optimalApplied",
            "jvmPreset.label",
            "jvmPreset.standard",
            "jvmPreset.aikar",
            "jvmPreset.zgc",
            "jvmPreset.zgcFallbackWarning",
        )
        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            val ruValues = keys.associateWith { Localization.tr(it) }
            Localization.select("en")
            val enValues = keys.associateWith { Localization.tr(it) }
            for (key in keys) {
                assertTrue(ruValues.getValue(key).isNotBlank(), "Empty RU value for $key")
                assertTrue(enValues.getValue(key).isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    enValues.getValue(key).any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key",
                )
                assertNotEquals(ruValues.getValue(key), enValues.getValue(key), "RU and EN match for $key")
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `no Cyrillic literals or comments exist in app sources outside Strings and logs`() {
        val srcRoot = java.nio.file.Paths.get("src", "main", "kotlin")
        if (!java.nio.file.Files.isDirectory(srcRoot)) return
        val violations = mutableListOf<String>()
        java.nio.file.Files.walk(srcRoot).use { stream ->
            stream.filter {
                java.nio.file.Files.isRegularFile(it) &&
                    it.toString().endsWith(".kt") &&
                    it.fileName.toString() != "Strings.kt"
            }.forEach { file ->
                val lines = java.nio.file.Files.readAllLines(file)
                lines.forEachIndexed { idx, line ->
                    if (line.any { it in '\u0400'..'\u04FF' }) {
                        val trimmed = line.trim()
                        val isLog = Regex("""\b(log|Log\.get\([^)]*\))\.(trace|debug|info|warn|error)\b""").containsMatchIn(trimmed)
                        if (!isLog) {
                            violations += "${file.fileName}:${idx + 1}: $trimmed"
                        }
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Cyrillic found outside Strings.kt / logs:\n" + violations.joinToString("\n"))
    }

    @Test
    fun `stage 2 release 1_0_8 keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "extImport.button",
            "extImport.dialogTitle",
            "extImport.dialogSubtitle",
            "extImport.scanning",
            "extImport.refresh",
            "extImport.pickFolder",
            "extImport.pickArchive",
            "extImport.pickFolderTitle",
            "extImport.emptyDetected",
            "extImport.sourceOfficial",
            "extImport.sourcePrism",
            "extImport.sourceModrinth",
            "extImport.sourceTLauncher",
            "extImport.sourceCustomFolder",
            "extImport.sourceMrpack",
            "extImport.sourceZip",
            "extImport.profileMeta",
            "extImport.vanilla",
            "extImport.nameLabel",
            "extImport.namePlaceholder",
            "extImport.optionMods",
            "extImport.optionConfig",
            "extImport.optionSaves",
            "extImport.optionSavesSize",
            "extImport.action",
            "extImport.progressScanning",
            "extImport.progressCopying",
            "extImport.progressDownloading",
            "extImport.doneBanner",
            "extImport.doneWithSkippedSecrets",
            "extImport.cancelled",
            "extImport.error",
            "extImport.noOptionsSelected",
            "servers.refreshStatuses",
            "servers.refreshingStatuses",
            "servers.playOnServer",
            "servers.boundInstanceLabel",
            "servers.boundInstanceActive",
            "servers.boundInstanceTag",
            "servers.pingQualityGood",
            "servers.pingQualityMedium",
            "servers.pingQualityPoor",
            "servers.invalidAddress",
        )
        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            val ruValues = keys.associateWith { Localization.tr(it) }
            Localization.select("en")
            val enValues = keys.associateWith { Localization.tr(it) }
            for (key in keys) {
                assertTrue(ruValues.getValue(key).isNotBlank(), "Empty RU value for $key")
                assertTrue(enValues.getValue(key).isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    enValues.getValue(key).any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key",
                )
                assertNotEquals(ruValues.getValue(key), enValues.getValue(key), "RU and EN match for $key")
            }
        } finally {
            Localization.select(previous)
        }
    }

    @Test
    fun `stage 3 release 1_0_8 keys resolve cleanly in both RU and EN`() {
        val keys = listOf(
            "announcement.badge",
            "announcement.openLink",
            "announcement.dismiss",
            "announcement.cardTitle",
            "announcement.cardSubtitle",
            "announcement.activeLabel",
            "announcement.noneActive",
            "announcement.titlePlaceholder",
            "announcement.bodyPlaceholder",
            "announcement.ctaLabelPlaceholder",
            "announcement.ctaUrlPlaceholder",
            "announcement.publish",
            "announcement.publishing",
            "announcement.clearActive",
            "announcement.publishedBanner",
            "announcement.clearedBanner",
            "announcement.invalidUrl",
            "announcement.invalidFields",
            "share.codeBadge",
            "share.updateCodeButton",
            "share.updatingCode",
            "share.updatedBanner",
            "share.updateError",
            "share.checkSyncButton",
            "share.syncDialogTitle",
            "share.syncChecking",
            "share.syncVersionCompare",
            "share.syncUpToDate",
            "share.syncAddedHeader",
            "share.syncUpdatedHeader",
            "share.syncRemovedHeader",
            "share.syncBackupHint",
            "share.syncConfirmButton",
            "share.syncing",
            "share.syncStageBackup",
            "share.syncStageRemoving",
            "share.syncStageInstalling",
            "share.syncDoneTitle",
            "share.syncDoneStats",
            "share.syncDoneBanner",
            "share.syncSkipped",
        )
        val previous = Localization.currentCode()
        try {
            Localization.select("ru")
            val ruValues = keys.associateWith { Localization.tr(it) }
            Localization.select("en")
            val enValues = keys.associateWith { Localization.tr(it) }
            for (key in keys) {
                assertTrue(ruValues.getValue(key).isNotBlank(), "Empty RU value for $key")
                assertTrue(enValues.getValue(key).isNotBlank(), "Empty EN value for $key")
                assertFalse(
                    enValues.getValue(key).any { it in '\u0400'..'\u04FF' },
                    "Cyrillic leaked into EN value for $key",
                )
                assertNotEquals(ruValues.getValue(key), enValues.getValue(key), "RU and EN match for $key")
            }
        } finally {
            Localization.select(previous)
        }
    }
}
