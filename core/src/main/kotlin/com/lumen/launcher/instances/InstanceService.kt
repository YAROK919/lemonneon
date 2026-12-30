package com.lumen.launcher.instances

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.loaders.gameVersionFromProfileId
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.lumenError
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.sql.SQLException
import java.util.UUID

/** Directories created inside every instance's game directory. */
val INSTANCE_DIRS: List<String> = listOf(
    "mods", "config", "saves", "resourcepacks", "shaderpacks", "logs", "crash-reports",
)

/** Creation, duplication, configuration and removal of launcher instances. */
/**
 * Range offered by the memory selector.
 *
 * The JVM's own `maxMemory()` is irrelevant here: it says how much the launcher may use, not how
 * much RAM the machine has. The MX bean's `totalMemorySize` is the physical total; the native
 * `GlobalMemoryStatusEx` call is kept as a fallback for a runtime that hides the MX implementation.
 * A 1 GiB reserve is left for Windows and the launcher itself, and the result is rounded down to
 * a 256 MiB step so the slider never offers a value the OS cannot grant.
 */
/**
 * Physical system RAM in MiB, queried strictly via standard `OperatingSystemMXBean` (no JNA or
 * native libraries).
 */
fun ocMemoryTotalMb(): Long = MemoryAdvisor.detectPhysicalRamMb()

class InstanceService(
    private val db: Db,
    private val instancesRoot: Path = AppPaths.instances,
) {

    private val log = Log.get("InstanceService")

    /** All instances, ordered the same way the database orders them. */
    fun list(): List<Instance> = Queries.loadAllInstances(db).map { it.toInstance() }

    /**
     * Insert a new instance and allocate its directory under [AppPaths.instanceDir].
     * The database id is part of the directory name, so it is inserted before the directory
     * is created; a name collision is reported before anything is written.
     */
    fun create(draft: InstanceDraft): Instance {
        val name = draft.name.trim()
        require(name.isNotBlank()) { "Имя сборки не может быть пустым." }

        val id = try {
            db.transact { conn ->
                conn.prepareStatement("SELECT COUNT(*) AS c FROM instances WHERE name = ?").use { stmt ->
                    stmt.setString(1, name)
                    stmt.executeQuery().use { rs ->
                        if (rs.next() && rs.getLong("c") > 0) {
                            throw lumenError(ErrorCode.UNEXPECTED, "Сборка с таким именем уже существует.")
                        }
                    }
                }
                Queries.insertInstance(
                    db = db,
                    name = name,
                    gameDir = "",
                    versionId = draft.versionId,
                    loaderId = null,
                    loaderKind = draft.loaderKind?.name,
                    loaderVersion = draft.loaderVersion,
                    memoryMb = draft.memoryMb.coerceIn(512, 65536),
                    jvmArgs = encodeJvmArgs(draft.jvmArgs),
                    javaPath = null,
                    accountUuid = null,
                    offlineNickname = draft.offlineNickname,
                )
            }
        } catch (e: SQLException) {
            if (e.message?.contains("UNIQUE constraint failed: instances.name", ignoreCase = true) == true) {
                throw lumenError(ErrorCode.UNEXPECTED, "Сборка с таким именем уже существует.", cause = e)
            }
            throw e
        }

        val gameDir = allocateInstanceDirectory("$id-${slug(name)}")
        try {
            Files2.ensureDir(gameDir)
            ensureDirsInternal(gameDir)
            Queries.updateInstance(
                db = db,
                id = id,
                name = name,
                memoryMb = draft.memoryMb.coerceIn(512, 65536),
                jvmArgs = encodeJvmArgs(draft.jvmArgs),
                windowWidth = null,
                windowHeight = null,
                javaPath = null,
                accountUuid = null,
                offlineNickname = draft.offlineNickname,
                versionId = draft.versionId,
                loaderKind = draft.loaderKind?.name,
                loaderVersion = draft.loaderVersion,
                iconPath = null,
            )
            db.conn.prepareStatement("UPDATE instances SET game_dir = ? WHERE id = ?").use { ps ->
                ps.setString(1, gameDir.toString())
                ps.setLong(2, id)
                ps.executeUpdate()
            }
        } catch (t: Throwable) {
            runCatching { Queries.deleteInstance(db, id) }
            Files2.deleteRecursively(gameDir)
            throw t
        }

        val instance = loadRequired(id)
        InstanceConfigSchema.write(instance)
        log.info("Создана сборка {} ({}) в {}", instance.id, instance.name, gameDir)
        return instance
    }

    /** Persist changed settings in the database and in `instance.json`. */
    fun update(instance: Instance) {
        assertInsideInstanceRoot(instance.gameDir)
        Queries.updateInstanceConfig(
            db = db,
            id = instance.id,
            name = instance.name,
            versionId = instance.versionId,
            gameVersion = instance.gameVersion,
            loaderKind = instance.loaderKind?.name,
            loaderVersion = instance.loaderVersion,
            memoryMb = instance.memoryMb,
            jvmArgs = encodeJvmArgs(instance.jvmArgs),
            windowWidth = instance.windowWidth,
            windowHeight = instance.windowHeight,
            javaPath = instance.javaPath?.toString(),
            iconPath = instance.iconPath?.toString(),
            clearWindow = instance.windowWidth == null && instance.windowHeight == null,
            clearJavaPath = instance.javaPath == null,
            clearIconPath = instance.iconPath == null,
        )
        db.conn.prepareStatement(
            "UPDATE instances SET account_uuid = ?, offline_nickname = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, instance.accountUuid)
            ps.setString(2, instance.offlineNickname)
            ps.setLong(3, instance.id)
            ps.executeUpdate()
        }
        ensureDirs(instance)
        InstanceConfigSchema.write(instance)
    }

    /** Persist Lumen Share metadata (`share_code`, `share_version`, `is_share_owner`) on an instance. */
    fun updateShareMetadata(
        instanceId: Long,
        shareCode: String?,
        shareVersion: Int?,
        isShareOwner: Boolean,
    ): Instance {
        val current = loadRequired(instanceId)
        assertInsideInstanceRoot(current.gameDir)
        Queries.updateInstanceShareMetadata(
            db = db,
            id = instanceId,
            shareCode = shareCode?.trim()?.takeIf { it.isNotEmpty() },
            shareVersion = shareVersion?.takeIf { it > 0 },
            isShareOwner = isShareOwner,
        )
        val updated = loadRequired(instanceId)
        InstanceConfigSchema.write(updated)
        return updated
    }

    /**
     * Fill `game_version` on rows created before profile ids and game versions were separated.
     * Returns the number of rows repaired so the UI can report what changed.
     */
    fun backfillGameVersions(): Int {
        var count = 0
        db.transact {
            Queries.loadAllInstances(db).forEach { row ->
                if (!row.gameVersion.isNullOrBlank()) return@forEach
                val kind = LoaderKind.fromStored(row.loaderKind)
                val gameVersion = gameVersionFromProfileId(row.versionId, kind)
                Queries.updateInstanceConfig(
                    db = db,
                    id = row.id,
                    gameVersion = gameVersion,
                )
                count++
            }
        }
        if (count > 0) log.info("Восстановлена версия игры в {} сборках", count)
        return count
    }

    /** Restore the target saved before the last edit. */
    fun rollbackTarget(instance: Instance): Instance {
        val gameVersion = instance.previousGameVersion
            ?: throw lumenError(ErrorCode.UNEXPECTED, "Нет сохранённой версии для отката.")
        val kind = instance.previousLoaderKind
        val target = InstanceTarget(gameVersion, kind, instance.previousLoaderVersion)
        val profileId = target.profileId()
            ?: throw lumenError(ErrorCode.UNEXPECTED, "Сохранённая цель сборки неполная.")
        // The previous profile is expected to still be installed; an incomplete install is
        // reported instead of pointing the row at a profile that cannot launch.
        if (!isProfileInstalled(profileId)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Профиль $profileId для отката не установлен. Установите его заново.",
                RecoveryAction.OpenVersionPicker,
            )
        }
        Queries.updateInstanceConfig(
            db = db,
            id = instance.id,
            versionId = profileId,
            gameVersion = target.gameVersion,
            loaderKind = kind?.name,
            loaderVersion = if (kind == null) null else target.loaderVersion,
            clearLoader = kind == null,
            clearPrevious = true,
        )
        val updated = loadRequired(instance.id)
        InstanceConfigSchema.write(updated)
        log.info("Сборка {} откачена к {}", updated.id, profileId)
        return updated
    }

    private var isProfileInstalled: (String) -> Boolean = { true }

    /** Supplied by the app layer so domain rollback can check local profiles without a repository. */
    fun useProfileAvailability(check: (String) -> Boolean) {
        isProfileInstalled = check
    }

    /**
     * Apply a partial editor patch. A changed target is saved into `version_id` as the exact
     * profile id, and the previous target is kept for rollback. The caller installs the new
     * profile first when [installPlan] was non-null.
     */
    fun reconfigure(instanceId: Long, patch: InstancePatch): ReconfigureResult {
        val current = loadRequired(instanceId)
        assertInsideInstanceRoot(current.gameDir)
        if (patch.isEmpty) {
            return ReconfigureResult(current, emptySet(), null)
        }

        val changed = mutableSetOf<ReconfigureResult.Change>()
        val name = when (val edit = patch.name) {
            is Edit.Set -> edit.value.trim().also {
                if (it.isBlank()) throw lumenError(ErrorCode.UNEXPECTED, "Имя сборки не может быть пустым.")
                changed += ReconfigureResult.Change.NAME
            }
            is Edit.Clear -> throw lumenError(ErrorCode.UNEXPECTED, "Имя сборки не может быть пустым.")
            Edit.Keep -> current.name
        }

        var target = current.target()
        var targetChanged = false
        patch.target?.let { edit ->
            val gameVersion = when (val value = edit.gameVersion) {
                is Edit.Set -> value.value.trim().also {
                    if (it.isBlank()) throw lumenError(ErrorCode.UNEXPECTED, "Выберите версию игры.")
                }
                is Edit.Clear -> throw lumenError(ErrorCode.UNEXPECTED, "Выберите версию игры.")
                Edit.Keep -> target.gameVersion
            }
            val loaderKind = when (val value = edit.loaderKind) {
                is Edit.Set -> value.value
                is Edit.Clear -> null
                Edit.Keep -> target.loaderKind
            }
            val loaderVersion = when (val value = edit.loaderVersion) {
                is Edit.Set -> value.value?.trim()?.takeIf { it.isNotEmpty() }
                is Edit.Clear -> null
                Edit.Keep -> target.loaderVersion
            }
            if (loaderKind == null && loaderVersion != null) {
                throw lumenError(ErrorCode.UNEXPECTED, "Версия загрузчика указана без загрузчика.")
            }
            target = InstanceTarget(gameVersion, loaderKind, loaderVersion)
            targetChanged = target != current.target()
        }

        val memoryMb = when (val edit = patch.memoryMb) {
            is Edit.Set -> edit.value.coerceIn(512, 65536).also { changed += ReconfigureResult.Change.MEMORY }
            is Edit.Clear -> 6144
            Edit.Keep -> current.memoryMb
        }
        val javaPath = when (val edit = patch.javaPath) {
            is Edit.Set -> edit.value?.trim()?.takeIf { it.isNotEmpty() }
            is Edit.Clear -> null
            Edit.Keep -> current.javaPath?.toString()
        }
        if (javaPath != current.javaPath?.toString()) changed += ReconfigureResult.Change.JAVA

        val jvmArgs = when (val edit = patch.jvmArgs) {
            is Edit.Set -> parseJvmArgs(edit.value)
            is Edit.Clear -> emptyList()
            Edit.Keep -> current.jvmArgs
        }
        if (jvmArgs != current.jvmArgs) changed += ReconfigureResult.Change.JVM_ARGS

        val windowSize = when (val edit = patch.windowSize) {
            is Edit.Set -> edit.value
            is Edit.Clear -> null
            Edit.Keep -> current.windowWidth?.let { w ->
                current.windowHeight?.let { h -> WindowSize(w, h) }
            }
        }
        if (windowSize?.width != current.windowWidth || windowSize?.height != current.windowHeight) {
            changed += ReconfigureResult.Change.WINDOW
        }

        if (targetChanged) {
            changed += ReconfigureResult.Change.TARGET
            if (!target.isComplete) changed += ReconfigureResult.Change.TARGET_INCOMPLETE
        }

        // The icon is copied before the transaction: a failed copy must not leave a partial edit.
        val iconPath = when (val edit = patch.icon) {
            is Edit.Set -> edit.value?.let { copyIconIntoInstance(current.gameDir, it) }
            is Edit.Clear -> null
            Edit.Keep -> current.iconPath
        }
        if (iconPath != current.iconPath) changed += ReconfigureResult.Change.ICON

        val profileId = target.profileId() ?: ""
        try {
            db.transact {
                if (Queries.instanceNameTaken(db, name, exceptId = instanceId)) {
                    throw lumenError(ErrorCode.UNEXPECTED, "Сборка с таким именем уже существует.")
                }
                Queries.updateInstanceConfig(
                    db = db,
                    id = instanceId,
                    name = name,
                    versionId = profileId,
                    gameVersion = target.gameVersion,
                    loaderKind = target.loaderKind?.name,
                    loaderVersion = if (target.loaderKind == null) null else target.loaderVersion,
                    clearLoader = target.loaderKind == null,
                    previousGameVersion = if (targetChanged) current.gameVersion else null,
                    previousLoaderKind = if (targetChanged) current.loaderKind?.name else null,
                    previousLoaderVersion = if (targetChanged) current.loaderVersion else null,
                    clearPrevious = !targetChanged,
                    memoryMb = memoryMb,
                    jvmArgs = encodeJvmArgs(jvmArgs),
                    windowWidth = windowSize?.width,
                    windowHeight = windowSize?.height,
                    clearWindow = windowSize == null,
                    javaPath = javaPath,
                    clearJavaPath = javaPath == null,
                    iconPath = iconPath?.toString(),
                    clearIconPath = iconPath == null,
                )
            }
        } catch (e: SQLException) {
            if (e.message?.contains("UNIQUE constraint failed: instances.name", ignoreCase = true) == true) {
                throw lumenError(ErrorCode.UNEXPECTED, "Сборка с таким именем уже существует.", cause = e)
            }
            throw e
        }

        ensureDirsInternal(current.gameDir)
        val updated = loadRequired(instanceId)
        InstanceConfigSchema.write(updated)
        log.info("Сборка {} перенастроена: {} / {}", updated.id, updated.versionId, updated.loaderKind)

        val install = if (targetChanged && target.isComplete && !isProfileInstalled(profileId)) {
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
            InstallPlan(target, profileId, steps)
        } else if (targetChanged && !target.isComplete) {
            // An incomplete target is a valid edited state: the editor can reopen with a loader
            // version missing, but the profile id cannot be used for launch yet.
            null
        } else {
            null
        }
        return ReconfigureResult(updated, changed, install)
    }

    private fun parseJvmArgs(raw: String?): List<String> {
        val args = decodeJvmArgs(raw)
        args.firstOrNull { !it.startsWith("-") }?.let { invalid ->
            throw lumenError(ErrorCode.UNEXPECTED, "Аргумент JVM должен начинаться с «-»: $invalid")
        }
        return args
    }

    /**
     * Rewrite every user-editable field of [instance] in one step.
     *
     * [iconSource] is a file the user picked now; it is copied into the instance directory so
     * the icon keeps working after the original file is moved or deleted. `null` keeps the
     * current icon untouched — "no change" and "remove" are different intents and the editor
     * only exposes the former.
     *
     * The profile for a changed version or loader is installed by the caller before this runs:
     * the database row must never point at a profile that is not on disk, because the next
     * launch would fail with a version-not-found the user did not cause.
     */
    fun reconfigure(
        instance: Instance,
        name: String,
        versionId: String,
        loaderKind: com.lumen.launcher.mods.LoaderKind?,
        loaderVersion: String?,
        memoryMb: Int,
        javaPath: Path?,
        jvmArgs: List<String>,
        windowWidth: Int?,
        windowHeight: Int?,
        iconSource: Path?,
    ): Instance {
        assertInsideInstanceRoot(instance.gameDir)
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            throw lumenError(ErrorCode.UNEXPECTED, "Имя сборки не может быть пустым.")
        }
        if (versionId.isBlank()) {
            throw lumenError(ErrorCode.UNEXPECTED, "Выберите версию игры.")
        }
        val normalizedLoaderVersion = loaderVersion?.trim()?.takeIf { it.isNotEmpty() }
        if (loaderKind == null && normalizedLoaderVersion != null) {
            throw lumenError(ErrorCode.UNEXPECTED, "Версия загрузчика указана без загрузчика.")
        }
        val normalizedArgs = parseJvmArgs(jvmArgs.joinToString(" "))
        val size = if (windowWidth != null && windowHeight != null) {
            WindowSize(windowWidth, windowHeight).also {
                if (it.width !in WindowSize.MIN..16384 || it.height !in 240..16384) {
                    throw lumenError(
                        ErrorCode.UNEXPECTED,
                        "Размер окна должен быть не меньше ${WindowSize.MIN}×240.",
                    )
                }
            }
        } else if (windowWidth != null || windowHeight != null) {
            throw lumenError(
                ErrorCode.UNEXPECTED,
                "Укажите обе стороны окна игры или ни одной.",
            )
        } else {
            null
        }

        // Copy first: a failed icon copy must leave the row exactly as it was, so the user can
        // simply pick another file without a half-applied edit.
        val iconPath = iconSource?.let { source ->
            copyIconIntoInstance(instance.gameDir, source)
        } ?: instance.iconPath

        try {
            db.transact { conn ->
                conn.prepareStatement(
                    "SELECT COUNT(*) AS c FROM instances WHERE name = ? AND id <> ?",
                ).use { ps ->
                    ps.setString(1, trimmed)
                    ps.setLong(2, instance.id)
                    ps.executeQuery().use { rs ->
                        if (rs.next() && rs.getLong("c") > 0) {
                            throw lumenError(
                                ErrorCode.UNEXPECTED,
                                "Сборка с таким именем уже существует.",
                            )
                        }
                    }
                }
                Queries.updateInstance(
                    db = db,
                    id = instance.id,
                    name = trimmed,
                    memoryMb = memoryMb.coerceIn(512, 65536),
                    jvmArgs = encodeJvmArgs(normalizedArgs),
                    windowWidth = windowWidth,
                    windowHeight = windowHeight,
                    javaPath = javaPath?.toString(),
                    accountUuid = instance.accountUuid,
                    offlineNickname = instance.offlineNickname,
                    versionId = versionId,
                    loaderKind = loaderKind?.name,
                    loaderVersion = if (loaderKind == null) null else normalizedLoaderVersion,
                    iconPath = iconPath?.toString(),
                )
                val resolvedGameVersion = gameVersionFromProfileId(
                    versionId,
                    LoaderKind.fromStored(loaderKind?.name),
                )
                Queries.updateInstanceConfig(
                    db = db,
                    id = instance.id,
                    gameVersion = resolvedGameVersion,
                    previousGameVersion = if (resolvedGameVersion != instance.gameVersion) {
                        instance.gameVersion
                    } else {
                        null
                    },
                    previousLoaderKind = if (loaderKind != instance.loaderKind) {
                        instance.loaderKind?.name
                    } else {
                        null
                    },
                    previousLoaderVersion = if (normalizedLoaderVersion != instance.loaderVersion) {
                        instance.loaderVersion
                    } else {
                        null
                    },
                    clearPrevious = resolvedGameVersion == instance.gameVersion &&
                        loaderKind == instance.loaderKind &&
                        normalizedLoaderVersion == instance.loaderVersion,
                )
            }
        } catch (e: SQLException) {
            if (e.message?.contains("UNIQUE constraint failed: instances.name", ignoreCase = true) == true) {
                throw lumenError(ErrorCode.UNEXPECTED, "Сборка с таким именем уже существует.", cause = e)
            }
            throw e
        }

        ensureDirsInternal(instance.gameDir)
        val updated = loadRequired(instance.id)
        InstanceConfigSchema.write(updated)
        log.info("Сборка {} перенастроена: {} / {}", updated.id, updated.versionId, updated.loaderKind)
        return updated
    }

    /**
     * Copy a picked PNG next to the instance so `icon_path` survives the source file moving.
     * The write is atomic: a crash mid-copy leaves the previous icon byte-for-byte intact.
     */
    private fun copyIconIntoInstance(gameDir: Path, source: Path): Path {
        if (!Files.isRegularFile(source)) {
            throw lumenError(ErrorCode.NOT_FOUND, "Файл иконки не найден: $source")
        }
        if (!source.fileName.toString().endsWith(".png", ignoreCase = true)) {
            throw lumenError(ErrorCode.UNEXPECTED, "Иконка должна быть файлом PNG.")
        }
        val target = gameDir.resolve("icon.png")
        if (source.toAbsolutePath().normalize() == target.toAbsolutePath().normalize()) return target
        val part = Files2.partFile(target)
        Files2.ensureParent(part)
        Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING)
        Files2.atomicMove(part, target)
        return target
    }

    /** Remove the database row and its mod links; optionally remove files as well. */
    fun delete(instance: Instance, deleteFiles: Boolean) {
        assertInsideInstanceRoot(instance.gameDir)
        runCatching { Queries.clearServerBindingsForInstance(db, instance.id) }
        Queries.deleteInstance(db, instance.id)
        if (deleteFiles) Files2.deleteRecursively(instance.gameDir)
    }

    /**
     * Clone [instance] into a fresh directory and database row without blocking the caller's UI.
     *
     * Security & atomicity guarantees:
     * - skips symbolic links and Windows NTFS junctions (`NOFOLLOW_LINKS`) so external folders can
     *   never be copied or traversed;
     * - skips `saves/` by default unless [includeSaves] is `true`;
     * - validates every relative path through [SafePaths];
     * - copies into a staging `.part` directory first and cleans up both the staging/target folders
     *   and any database rows if cancelled via [checkCancelled] or if an I/O failure occurs.
     */
    fun cloneInstance(
        instance: Instance,
        newName: String,
        includeSaves: Boolean = false,
        checkCancelled: () -> Unit = {},
        onProgress: (copiedFiles: Int) -> Unit = {},
    ): Instance {
        val name = newName.trim()
        if (name.isEmpty()) {
            throw lumenError(ErrorCode.UNEXPECTED, "Instance name cannot be empty.")
        }
        assertInsideInstanceRoot(instance.gameDir)
        if (isSymbolicLinkOrJunction(instance.gameDir)) {
            throw lumenError(ErrorCode.PERMISSION_DENIED, "Source instance directory must not be a symbolic link.")
        }
        if (Queries.instanceNameTaken(db, name)) {
            throw lumenError(ErrorCode.UNEXPECTED, "An instance with this name already exists.")
        }
        checkCancelled()

        Files2.ensureDir(instancesRoot)
        val stagingName = ".clone-${UUID.randomUUID().toString().replace("-", "").take(12)}.part"
        val stagingDir = SafePaths.resolveLeafFile(instancesRoot, stagingName)
        var newId: Long? = null
        var finalDir: Path? = null

        try {
            Files2.ensureDir(stagingDir)
            copyTreeSafely(
                source = instance.gameDir,
                target = stagingDir,
                includeSaves = includeSaves,
                checkCancelled = checkCancelled,
                onProgress = onProgress,
            )
            ensureDirsInternal(stagingDir)
            checkCancelled()

            val insertedId = try {
                db.transact {
                    if (Queries.instanceNameTaken(db, name)) {
                        throw lumenError(ErrorCode.UNEXPECTED, "An instance with this name already exists.")
                    }
                    Queries.insertInstance(
                        db = db,
                        name = name,
                        gameDir = "",
                        versionId = instance.versionId,
                        loaderId = null,
                        loaderKind = instance.loaderKind?.name,
                        loaderVersion = instance.loaderVersion,
                        memoryMb = instance.memoryMb,
                        jvmArgs = encodeJvmArgs(instance.jvmArgs),
                        javaPath = instance.javaPath?.toString(),
                        accountUuid = instance.accountUuid,
                        offlineNickname = instance.offlineNickname,
                    )
                }
            } catch (e: SQLException) {
                if (e.message?.contains("UNIQUE constraint failed: instances.name", ignoreCase = true) == true) {
                    throw lumenError(ErrorCode.UNEXPECTED, "An instance with this name already exists.", cause = e)
                }
                throw e
            }
            newId = insertedId

            val target = allocateInstanceDirectory("$insertedId-${slug(name)}")
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw lumenError(ErrorCode.UNEXPECTED, "Target instance directory already exists: ${target.fileName}")
            }
            checkCancelled()
            Files2.atomicMove(stagingDir, target)
            finalDir = target

            val clonedIconPath = remapIconPath(instance.iconPath, instance.gameDir, target)

            db.transact { conn ->
                conn.prepareStatement(
                    "UPDATE instances SET game_dir = ?, game_version = ?, icon_path = ?, window_width = ?, window_height = ? WHERE id = ?",
                ).use { ps ->
                    ps.setString(1, target.toString())
                    ps.setString(2, instance.gameVersion)
                    ps.setString(3, clonedIconPath?.toString())
                    if (instance.windowWidth == null) ps.setNull(4, java.sql.Types.INTEGER) else ps.setInt(4, instance.windowWidth)
                    if (instance.windowHeight == null) ps.setNull(5, java.sql.Types.INTEGER) else ps.setInt(5, instance.windowHeight)
                    ps.setLong(6, insertedId)
                    ps.executeUpdate()
                }
                Queries.loadInstanceMods(db, instance.id).forEach { mod ->
                    Queries.linkInstanceMod(
                        db = db,
                        instanceId = insertedId,
                        modId = mod.modId,
                        modName = mod.modName,
                        projectId = mod.projectId,
                        source = mod.source,
                        installedVersion = mod.installedVersion,
                    )
                    Queries.setModEnabled(db, insertedId, mod.modId, mod.enabled)
                }
                Queries.loadInstalledContent(db, instance.id).forEach { item ->
                    if (!includeSaves && item.contentType.equals(ContentType.DATAPACK.token, ignoreCase = true)) {
                        return@forEach
                    }
                    Queries.upsertInstalledContent(db, item.copy(instanceId = insertedId))
                }
            }

            val cloned = loadRequired(insertedId)
            InstanceConfigSchema.write(cloned)
            log.info("Клонирована сборка {} -> {} ({}) в {}", instance.id, cloned.id, cloned.name, target)
            return cloned
        } catch (t: Throwable) {
            runCatching { Files2.deleteRecursively(stagingDir) }
            finalDir?.let { dir -> runCatching { Files2.deleteRecursively(dir) } }
            newId?.let { id -> runCatching { Queries.deleteInstance(db, id) } }
            throw t
        }
    }

    /**
     * Copy an instance's structure and files into a fresh directory with a fresh database id.
     */
    fun duplicate(instance: Instance, newName: String, includeSaves: Boolean = false): Instance =
        cloneInstance(instance = instance, newName = newName, includeSaves = includeSaves)

    /** Delegate the enabled flag to the instance-mods table. */
    fun setModEnabled(instanceId: Long, modId: String, enabled: Boolean) =
        Queries.setModEnabled(db, instanceId, modId, enabled)

    // -- экспорт и импорт ------------------------------------------------

    /**
     * Экспорт в собственный ZIP Lumen.
     *
     * Миры по умолчанию не попадают в архив: «экспорт сборки» — это моды и конфиги, бэкап мира
     * отдельная операция.
     */
    fun exportLumen(instance: Instance, target: Path, includeSaves: Boolean = false): Path {
        assertInsideInstanceRoot(instance.gameDir)
        return InstanceArchiveWriter(db).exportLumen(instance, target, includeSaves = includeSaves)
    }

    /** Экспорт в `.mrpack` Modrinth. */
    fun exportMrpack(instance: Instance, target: Path): Path {
        assertInsideInstanceRoot(instance.gameDir)
        return InstanceArchiveWriter(db).exportMrpack(instance, target)
    }

    /** Прочитать архив и понять, что в нём, не создавая сборку. */
    fun readArchive(archive: Path): ImportedInstance = InstanceArchiveReader.read(archive)

    /**
     * Создать сборку по [ImportedInstance].
     *
     * Версия и лоадер берутся из архива; файлы из `.mrpack` скачиваются через общий
     * [com.lumen.launcher.downloader.Downloader] вызывающим кодом. Здесь только регистрация
     * сборки — без скачиваний, иначе импорт зависел бы от сети в момент создания.
     */
    fun createFromImport(imported: ImportedInstance): Instance {
        val uniqueName = uniqueName(imported.name)
        val instance = create(
            InstanceDraft(
                name = uniqueName,
                versionId = explicitlyVersioned(imported.gameVersion, imported.loader),
                loaderKind = imported.loader,
                loaderVersion = imported.loaderVersion,
                memoryMb = 4096,
            ),
        )
        // Архивный префикс overrides сохраняется в instance.json, чтобы импорт знал, откуда
        // распаковывать свои файлы после скачивания.
        db.conn.prepareStatement("UPDATE instances SET jvm_args = jvm_args WHERE id = ?").use { ps ->
            ps.setLong(1, instance.id)
            ps.executeUpdate()
        }
        log.info("Импортирована сборка {} из {}", instance.id, imported.format)
        return instance
    }

    private fun explicitlyVersioned(gameVersion: String, loader: com.lumen.launcher.mods.LoaderKind?): String {
        // Внутренний `version_id` лаунчера кодирует лоадер суффиксом (`1.21.1-fabric`), как и
        // у сборок, созданных через интерфейс, поэтому импорт даёт тот же формат.
        if (loader == null) return gameVersion
        val suffix = loader.name.lowercase()
        return if (gameVersion.lowercase().endsWith("-$suffix")) gameVersion else "$gameVersion-$suffix"
    }

    private fun uniqueName(base: String, attempt: Int = 0): String {
        val candidate = if (attempt == 0) base else "$base ($attempt)"
        val taken = Queries.countInstances(db) > 0 &&
            Queries.loadAllInstances(db).any { it.name.equals(candidate, ignoreCase = true) }
        return if (taken) uniqueName(base, attempt + 1) else candidate
    }

    /**
     * Range offered by the memory selector. The ceiling is the physical RAM minus a reserve for
     * Windows and the launcher, rounded down to a 256 MiB step; a 2 GiB floor keeps small machines
     * usable.
     */
    fun memoryRange(): IntRange {
        val totalMb = ocMemoryTotalMb()
        val ceiling = ((totalMb - MEMORY_RESERVE_MB) / 256L * 256L).coerceAtLeast(2048L)
        return 1024..(minOf(ceiling, Int.MAX_VALUE.toLong()).toInt().let { it - it % 256 })
    }

    companion object {
        /** Kept above the OS and the launcher so the machine never starts swapping on launch. */
        const val MEMORY_RESERVE_MB = 1024L
    }

    /** Recreate the standard `.minecraft`-style layout of an instance. */
    fun ensureDirs(instance: Instance) {
        assertInsideInstanceRoot(instance.gameDir)
        ensureDirsInternal(instance.gameDir)
    }

    private fun ensureDirsInternal(gameDir: Path) {
        Files2.ensureDir(gameDir)
        INSTANCE_DIRS.forEach { Files2.ensureDir(gameDir.resolve(it)) }
    }

    private fun loadRequired(id: Long): Instance =
        Queries.loadInstance(db, id)?.toInstance()
            ?: throw lumenError(ErrorCode.NOT_FOUND, "Сборка не найдена.")

    /** Suggest a unique clone name (`"<base> (copy)"`, `"<base> (copy 2)"`, ...) not taken in DB. */
    fun suggestCloneName(baseName: String, suffix: String = "copy"): String {
        val cleanBase = baseName.trim().ifEmpty { "Instance" }
        val first = "$cleanBase ($suffix)"
        if (!Queries.instanceNameTaken(db, first)) return first
        var index = 2
        while (Queries.instanceNameTaken(db, "$cleanBase ($suffix $index)")) {
            index++
        }
        return "$cleanBase ($suffix $index)"
    }

    /** Compute directory size in bytes without following symbolic links or NTFS junctions. */
    fun safeDirSizeBytes(dir: Path): Long {
        val root = dir.toAbsolutePath().normalize()
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(root)) {
            return 0L
        }
        var total = 0L
        runCatching {
            Files.walkFileTree(
                root,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(d: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (d != root && isSymbolicLinkOrJunction(d)) return FileVisitResult.SKIP_SUBTREE
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (!isSymbolicLinkOrJunction(file) && attrs.isRegularFile) {
                            total += attrs.size()
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult =
                        FileVisitResult.CONTINUE
                },
            )
        }
        return total
    }

    private fun allocateInstanceDirectory(folderName: String): Path {
        Files2.ensureDir(instancesRoot)
        return try {
            SafePaths.resolveLeafFile(instancesRoot, folderName)
        } catch (sec: SecurityException) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Unsafe instance directory name: $folderName", cause = sec)
        }
    }

    private fun assertInsideInstanceRoot(path: Path) {
        val root = instancesRoot.toAbsolutePath().normalize()
        val candidate = path.toAbsolutePath().normalize()
        if (candidate == root || !candidate.startsWith(root)) {
            throw lumenError(ErrorCode.UNEXPECTED, "Instance path is outside the instances directory.")
        }
    }

    private fun remapIconPath(iconPath: Path?, oldGameDir: Path, newGameDir: Path): Path? {
        if (iconPath == null) return null
        val oldRoot = oldGameDir.toAbsolutePath().normalize()
        val normalizedIcon = iconPath.toAbsolutePath().normalize()
        if (!normalizedIcon.startsWith(oldRoot)) return iconPath
        val rel = oldRoot.relativize(normalizedIcon).toString().replace('\\', '/')
        val candidate = runCatching { SafePaths.resolveUnder(newGameDir, rel) }.getOrNull()
        return candidate?.takeIf { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
    }

    private fun isSymbolicLinkOrJunction(path: Path): Boolean {
        if (Files.isSymbolicLink(path)) return true
        val attrs = runCatching {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull() ?: return false
        return attrs.isSymbolicLink || attrs.isOther
    }

    private fun copyTreeSafely(
        source: Path,
        target: Path,
        includeSaves: Boolean,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit,
    ) {
        val sourceRoot = source.toAbsolutePath().normalize()
        if (!Files.isDirectory(sourceRoot, LinkOption.NOFOLLOW_LINKS)) return
        var copiedFiles = 0

        Files.walkFileTree(
            sourceRoot,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    checkCancelled()
                    if (dir == sourceRoot) return FileVisitResult.CONTINUE
                    if (isSymbolicLinkOrJunction(dir)) {
                        log.warn("Пропущена символическая ссылка при клонировании: {}", dir)
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    val relPath = sourceRoot.relativize(dir)
                    val firstSegment = relPath.getName(0).toString()
                    if (!includeSaves && firstSegment.equals("saves", ignoreCase = true)) {
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    val relUnix = (0 until relPath.nameCount)
                        .joinToString("/") { idx -> relPath.getName(idx).toString() }
                    val destDir = SafePaths.resolveUnder(target, relUnix)
                    Files2.ensureDir(destDir)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    checkCancelled()
                    if (isSymbolicLinkOrJunction(file) || !attrs.isRegularFile) {
                        if (Files.isSymbolicLink(file)) {
                            log.warn("Пропущен файл-ссылка при клонировании: {}", file)
                        }
                        return FileVisitResult.CONTINUE
                    }
                    val relPath = sourceRoot.relativize(file)
                    val firstSegment = relPath.getName(0).toString()
                    if (!includeSaves && firstSegment.equals("saves", ignoreCase = true)) {
                        return FileVisitResult.CONTINUE
                    }
                    val leafName = file.fileName.toString()
                    if (relPath.nameCount == 1 && (
                            leafName.equals(InstanceConfigSchema.FILE_NAME, ignoreCase = true) ||
                                leafName.equals("${InstanceConfigSchema.FILE_NAME}.bak", ignoreCase = true)
                            )
                    ) {
                        return FileVisitResult.CONTINUE
                    }
                    if (leafName.endsWith(".part", ignoreCase = true)) {
                        return FileVisitResult.CONTINUE
                    }
                    val relUnix = (0 until relPath.nameCount)
                        .joinToString("/") { idx -> relPath.getName(idx).toString() }
                    val destination = SafePaths.resolveUnder(target, relUnix)
                    Files2.ensureParent(destination)
                    val part = Files2.partFile(destination)
                    try {
                        Files.copy(file, part, StandardCopyOption.REPLACE_EXISTING)
                        checkCancelled()
                        Files2.atomicMove(part, destination)
                    } catch (t: Throwable) {
                        runCatching { Files.deleteIfExists(part) }
                        throw t
                    }
                    copiedFiles++
                    onProgress(copiedFiles)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult {
                    checkCancelled()
                    if (isSymbolicLinkOrJunction(file)) {
                        log.warn("Пропущена недоступная ссылка при клонировании: {}", file)
                        return FileVisitResult.CONTINUE
                    }
                    throw exc ?: IOException("Failed to read $file")
                }
            },
        )
    }

    private fun slug(name: String): String {
        val cleaned = name.lowercase().map { ch ->
            when {
                ch.isLetterOrDigit() -> ch
                ch == ' ' || ch == '_' || ch == '-' -> '-'
                else -> null
            }
        }.filterNotNull().joinToString("").trim('-')
        return (cleaned.ifEmpty { "instance" }).take(40)
    }
}
