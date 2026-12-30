package com.lumen.launcher.db

import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

/**
 * Built-in transactions and queries used by the instance, version, and mod subsystems.
 *
 * Everything is prepared-statement-bound — no SQL is ever assembled from user input.
 */
object Queries {

    // -- meta ---------------------------------------------------------------

    fun getMeta(db: Db, key: String): String? =
        db.conn.prepareStatement("SELECT value FROM meta WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString("value") else null }
        }

    fun setMeta(db: Db, key: String, value: String) =
        db.conn.prepareStatement(
            "INSERT INTO meta(key, value) VALUES(?, ?) " +
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        ).use { ps ->
            ps.setString(1, key)
            ps.setString(2, value)
            ps.executeUpdate()
        }

    fun deleteMeta(db: Db, key: String) =
        db.conn.prepareStatement("DELETE FROM meta WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeUpdate()
        }

    // -- versions ------------------------------------------------------------

    fun upsertVersion(
        db: Db,
        id: String,
        type: String?,
        url: String,
        sha1: String?,
        time: Long?,
        json: String,
    ) = db.conn.prepareStatement(
        """INSERT INTO versions(id, type, url, sha1, time, json) VALUES(?, ?, ?, ?, ?, ?)
           ON CONFLICT(id) DO UPDATE SET type = excluded.type, url = excluded.url,
             sha1 = excluded.sha1, time = excluded.time, json = excluded.json""",
    ).use { ps ->
        ps.setString(1, id)
        ps.setString(2, type)
        ps.setString(3, url)
        ps.setString(4, sha1)
        setLongOrNull(ps, 5, time)
        ps.setString(6, json)
        ps.executeUpdate()
    }

    fun loadVersionJson(db: Db, id: String): String? =
        db.conn.prepareStatement("SELECT json FROM versions WHERE id = ?").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString("json") else null }
        }

    fun loadVersionRows(db: Db): List<VersionRow> =
        db.conn.prepareStatement("SELECT id, type, url, sha1, time, json FROM versions").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            VersionRow(
                                id = rs.getString("id"),
                                type = rs.getString("type"),
                                url = rs.getString("url"),
                                sha1 = rs.getString("sha1"),
                                time = rs.getLongOrNull("time"),
                                json = rs.getString("json"),
                            ),
                        )
                    }
                }
            }
        }

    // -- instances -----------------------------------------------------------

    fun insertInstance(
        db: Db,
        name: String,
        gameDir: String,
        versionId: String,
        loaderId: Long?,
        loaderKind: String?,
        loaderVersion: String?,
        memoryMb: Int,
        jvmArgs: String?,
        javaPath: String?,
        accountUuid: String?,
        offlineNickname: String?,
    ): Long = db.conn.prepareStatement(
        """INSERT INTO instances(name, game_dir, version_id, loader_id, loader_kind, loader_version,
             memory_mb, jvm_args, java_path, account_uuid, offline_nickname, created_at)
           VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        PreparedStatement.RETURN_GENERATED_KEYS,
    ).use { ps ->
        val now = System.currentTimeMillis()
        ps.setString(1, name)
        ps.setString(2, gameDir)
        ps.setString(3, versionId)
        setLongOrNull(ps, 4, loaderId)
        ps.setString(5, loaderKind)
        ps.setString(6, loaderVersion)
        ps.setInt(7, memoryMb)
        ps.setString(8, jvmArgs)
        ps.setString(9, javaPath)
        ps.setString(10, accountUuid)
        ps.setString(11, offlineNickname)
        ps.setLong(12, now)
        ps.executeUpdate()
        ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else error("no generated key") }
    }

    fun instanceNameTaken(db: Db, name: String, exceptId: Long? = null): Boolean =
        db.conn.prepareStatement(
            if (exceptId == null) "SELECT COUNT(*) AS c FROM instances WHERE name = ?"
            else "SELECT COUNT(*) AS c FROM instances WHERE name = ? AND id <> ?",
        ).use { ps ->
            ps.setString(1, name)
            if (exceptId != null) ps.setLong(2, exceptId)
            ps.executeQuery().use { rs -> rs.next() && rs.getLong("c") > 0 }
        }

    /**
     * Editable configuration of one instance.
     *
     * [versionId] is the resolved profile id (vanilla id or loader profile), while [gameVersion]
     * stays the plain Minecraft version used for mod compatibility. Blank optional fields mean
     * "unchanged", which lets a partial editor patch avoid overwriting unrelated settings.
     */
    fun updateInstanceConfig(
        db: Db,
        id: Long,
        name: String? = null,
        versionId: String? = null,
        gameVersion: String? = null,
        loaderKind: String? = null,
        loaderVersion: String? = null,
        previousGameVersion: String? = null,
        previousLoaderKind: String? = null,
        previousLoaderVersion: String? = null,
        clearPrevious: Boolean = false,
        memoryMb: Int? = null,
        jvmArgs: String? = null,
        windowWidth: Int? = null,
        windowHeight: Int? = null,
        javaPath: String? = null,
        iconPath: String? = null,
        clearWindow: Boolean = false,
        clearJavaPath: Boolean = false,
        clearIconPath: Boolean = false,
        clearLoader: Boolean = false,
    ) {
        val assignments = buildList {
            if (name != null) add("name = ?")
            if (versionId != null) add("version_id = ?")
            if (gameVersion != null) add("game_version = ?")
            if (loaderKind != null) add("loader_kind = ?")
            if (loaderVersion != null) add("loader_version = ?")
            if (clearLoader) {
                add("loader_kind = NULL")
                add("loader_version = NULL")
            }
            if (previousGameVersion != null) add("previous_game_version = ?")
            if (previousLoaderKind != null) add("previous_loader_kind = ?")
            if (previousLoaderVersion != null) add("previous_loader_version = ?")
            if (clearPrevious) {
                add("previous_game_version = NULL")
                add("previous_loader_kind = NULL")
                add("previous_loader_version = NULL")
            }
            if (memoryMb != null) add("memory_mb = ?")
            if (jvmArgs != null) add("jvm_args = ?")
            if (windowWidth != null) add("window_width = ?")
            if (windowHeight != null) add("window_height = ?")
            if (clearWindow) {
                add("window_width = NULL")
                add("window_height = NULL")
            }
            if (javaPath != null) add("java_path = ?")
            if (clearJavaPath) add("java_path = NULL")
            if (iconPath != null) add("icon_path = ?")
            if (clearIconPath) add("icon_path = NULL")
        }
        if (assignments.isEmpty()) return
        val sql = buildString {
            append("UPDATE instances SET ")
            append(assignments.joinToString(", "))
            append(" WHERE id = ?")
        }
        db.conn.prepareStatement(sql).use { ps ->
            var index = 1
            fun bind(value: String?) { ps.setString(index++, value) }
            if (name != null) bind(name)
            if (versionId != null) bind(versionId)
            if (gameVersion != null) bind(gameVersion)
            if (loaderKind != null) bind(loaderKind)
            if (loaderVersion != null) bind(loaderVersion)
            if (previousGameVersion != null) bind(previousGameVersion)
            if (previousLoaderKind != null) bind(previousLoaderKind)
            if (previousLoaderVersion != null) bind(previousLoaderVersion)
            if (memoryMb != null) ps.setInt(index++, memoryMb)
            if (jvmArgs != null) bind(jvmArgs)
            if (windowWidth != null) setIntOrNull(ps, index++, windowWidth)
            if (windowHeight != null) setIntOrNull(ps, index++, windowHeight)
            if (javaPath != null) bind(javaPath)
            if (iconPath != null) bind(iconPath)
            ps.setLong(index, id)
            ps.executeUpdate()
        }
    }

    fun updateInstance(
        db: Db,
        id: Long,
        name: String,
        memoryMb: Int,
        jvmArgs: String?,
        windowWidth: Int?,
        windowHeight: Int?,
        javaPath: String?,
        accountUuid: String?,
        offlineNickname: String?,
        versionId: String,
        loaderKind: String?,
        loaderVersion: String?,
        iconPath: String?,
    ) {
        updateInstanceConfig(
            db = db,
            id = id,
            name = name,
            versionId = versionId,
            loaderKind = loaderKind,
            loaderVersion = loaderVersion,
            memoryMb = memoryMb,
            jvmArgs = jvmArgs,
            windowWidth = windowWidth,
            windowHeight = windowHeight,
            javaPath = javaPath,
            iconPath = iconPath,
            clearWindow = windowWidth == null && windowHeight == null,
            clearJavaPath = javaPath == null,
            clearIconPath = iconPath == null,
            clearLoader = loaderKind == null && loaderVersion == null,
        )
        // Account fields are not part of an instance edit; they are written explicitly here so
        // the legacy call site keeps its exact behaviour.
        db.conn.prepareStatement(
            "UPDATE instances SET account_uuid = ?, offline_nickname = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, accountUuid)
            ps.setString(2, offlineNickname)
            ps.setLong(3, id)
            ps.executeUpdate()
        }
    }

    fun touchInstance(db: Db, id: Long) =
        db.conn.prepareStatement("UPDATE instances SET last_played_at = ? WHERE id = ?").use { ps ->
            ps.setLong(1, System.currentTimeMillis())
            ps.setLong(2, id)
            ps.executeUpdate()
        }

    fun updateInstanceShareMetadata(
        db: Db,
        id: Long,
        shareCode: String?,
        shareVersion: Int?,
        isShareOwner: Boolean,
    ) = db.conn.prepareStatement(
        "UPDATE instances SET share_code = ?, share_version = ?, is_share_owner = ? WHERE id = ?",
    ).use { ps ->
        ps.setString(1, shareCode)
        setIntOrNull(ps, 2, shareVersion)
        ps.setInt(3, if (isShareOwner) 1 else 0)
        ps.setLong(4, id)
        ps.executeUpdate()
    }

    fun deleteInstance(db: Db, id: Long) = db.transact { conn ->
        conn.prepareStatement("DELETE FROM instance_mods WHERE instance_id = ?").use { ps ->
            ps.setLong(1, id); ps.executeUpdate()
        }
        conn.prepareStatement("DELETE FROM installed_content WHERE instance_id = ?").use { ps ->
            ps.setLong(1, id); ps.executeUpdate()
        }
        conn.prepareStatement("DELETE FROM instances WHERE id = ?").use { ps ->
            ps.setLong(1, id); ps.executeUpdate()
        }
    }

    fun loadInstance(db: Db, id: Long): InstanceRow? =
        db.conn.prepareStatement("SELECT * FROM instances WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) toInstanceRow(rs) else null }
        }

    fun loadAllInstances(db: Db): List<InstanceRow> =
        db.conn.prepareStatement("SELECT * FROM instances ORDER BY sort_order, name").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(toInstanceRow(rs))
                }
            }
        }

    fun countInstances(db: Db): Long =
        db.conn.prepareStatement("SELECT COUNT(*) AS c FROM instances").use { ps ->
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong("c") else 0L }
        }

    // -- instance mods -------------------------------------------------------

    fun linkInstanceMod(
        db: Db,
        instanceId: Long,
        modId: String,
        modName: String,
        projectId: String?,
        source: String?,
        installedVersion: String?,
    ) = db.conn.prepareStatement(
        """INSERT OR IGNORE INTO instance_mods(instance_id, mod_id, mod_name, project_id, source, installed_version)
           VALUES(?, ?, ?, ?, ?, ?)""",
    ).use { ps ->
        ps.setLong(1, instanceId)
        ps.setString(2, modId)
        ps.setString(3, modName)
        ps.setString(4, projectId)
        ps.setString(5, source)
        ps.setString(6, installedVersion)
        ps.executeUpdate()
    }

    fun unlinkInstanceMod(db: Db, instanceId: Long, modId: String) =
        db.conn.prepareStatement("DELETE FROM instance_mods WHERE instance_id = ? AND mod_id = ?").use { ps ->
            ps.setLong(1, instanceId)
            ps.setString(2, modId)
            ps.executeUpdate()
        }

    fun setModEnabled(db: Db, instanceId: Long, modId: String, enabled: Boolean) =
        db.conn.prepareStatement("UPDATE instance_mods SET enabled = ? WHERE instance_id = ? AND mod_id = ?").use { ps ->
            ps.setInt(1, if (enabled) 1 else 0)
            ps.setLong(2, instanceId)
            ps.setString(3, modId)
            ps.executeUpdate()
        }

    fun loadInstanceMods(db: Db, instanceId: Long): List<InstanceModRow> =
        db.conn.prepareStatement("SELECT * FROM instance_mods WHERE instance_id = ?").use { ps ->
            ps.setLong(1, instanceId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            InstanceModRow(
                                modId = rs.getString("mod_id"),
                                modName = rs.getString("mod_name"),
                                projectId = rs.getString("project_id"),
                                source = rs.getString("source"),
                                installedVersion = rs.getString("installed_version"),
                                enabled = rs.getInt("enabled") == 1,
                            ),
                        )
                    }
                }
            }
        }

    fun upsertModCache(db: Db, row: ModCacheRow) =
        db.conn.prepareStatement(
            """INSERT INTO mods_cache(id, source, slug, title, description, author, icon_url, downloads, updated_at)
               VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)
               ON CONFLICT(id) DO UPDATE SET source = excluded.source, slug = excluded.slug,
                 title = excluded.title, description = excluded.description, author = excluded.author,
                 icon_url = excluded.icon_url, downloads = excluded.downloads, updated_at = excluded.updated_at""",
        ).use { ps ->
            ps.setString(1, row.id)
            ps.setString(2, row.source)
            ps.setString(3, row.slug)
            ps.setString(4, row.title)
            ps.setString(5, row.description)
            ps.setString(6, row.author)
            ps.setString(7, row.iconUrl)
            ps.setLong(8, row.downloads)
            ps.setLong(9, System.currentTimeMillis())
            ps.executeUpdate()
        }

    fun searchModsCache(db: Db, query: String): List<ModCacheRow> =
        db.conn.prepareStatement(
            "SELECT * FROM mods_cache WHERE title LIKE ? OR slug LIKE ? ORDER BY downloads DESC",
        ).use { ps ->
            val pattern = "%$query%"
            ps.setString(1, pattern)
            ps.setString(2, pattern)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            ModCacheRow(
                                id = rs.getString("id"),
                                source = rs.getString("source"),
                                slug = rs.getString("slug"),
                                title = rs.getString("title"),
                                description = rs.getString("description"),
                                author = rs.getString("author"),
                                iconUrl = rs.getString("icon_url"),
                                downloads = rs.getLong("downloads"),
                            ),
                        )
                    }
                }
            }
        }

    // -- installed_content ---------------------------------------------------

    /**
     * Record one installed file. Called by the installer after a successful download *and* by the
     * folder scan, so the "Установленные" tab shows the same thing whether the user installed
     * through the launcher or dropped the file in by hand.
     */
    fun upsertInstalledContent(db: Db, row: InstalledContentRow) =
        db.conn.prepareStatement(
            """INSERT INTO installed_content(instance_id, content_type, project_id, title,
                 version_number, file_name, source, enabled, installed_at, sha1, world_name)
               VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
               ON CONFLICT(instance_id, content_type, file_name) DO UPDATE SET
                 project_id = excluded.project_id, title = excluded.title,
                 version_number = excluded.version_number, source = excluded.source,
                 enabled = excluded.enabled, installed_at = excluded.installed_at,
                 sha1 = COALESCE(excluded.sha1, installed_content.sha1),
                 world_name = COALESCE(excluded.world_name, installed_content.world_name)""",
        ).use { ps ->
            ps.setLong(1, row.instanceId)
            ps.setString(2, row.contentType)
            ps.setString(3, row.projectId)
            ps.setString(4, row.title)
            ps.setString(5, row.versionNumber)
            ps.setString(6, row.fileName)
            ps.setString(7, row.source)
            ps.setInt(8, if (row.enabled) 1 else 0)
            ps.setLong(9, row.installedAt)
            ps.setString(10, row.sha1)
            ps.setString(11, row.worldName)
            ps.executeUpdate()
        }

    /** Drop a row whose file disappeared, so a deleted file never lingers in the tab. */
    fun deleteInstalledContent(db: Db, instanceId: Long, contentType: String, fileName: String) =
        db.conn.prepareStatement(
            "DELETE FROM installed_content WHERE instance_id = ? AND content_type = ? AND file_name = ?",
        ).use { ps ->
            ps.setLong(1, instanceId)
            ps.setString(2, contentType)
            ps.setString(3, fileName)
            ps.executeUpdate()
        }

    fun setInstalledContentEnabled(db: Db, instanceId: Long, contentType: String, fileName: String, enabled: Boolean) =
        db.conn.prepareStatement(
            "UPDATE installed_content SET enabled = ? WHERE instance_id = ? AND content_type = ? AND file_name = ?",
        ).use { ps ->
            ps.setInt(1, if (enabled) 1 else 0)
            ps.setLong(2, instanceId)
            ps.setString(3, contentType)
            ps.setString(4, fileName)
            ps.executeUpdate()
        }

    /** All installed content for one instance, optionally filtered by type, ordered by title. */
    fun loadInstalledContent(db: Db, instanceId: Long, contentType: String? = null): List<InstalledContentRow> =
        db.conn.prepareStatement(
            if (contentType == null) {
                "SELECT * FROM installed_content WHERE instance_id = ? ORDER BY title COLLATE NOCASE"
            } else {
                "SELECT * FROM installed_content WHERE instance_id = ? AND content_type = ? " +
                    "ORDER BY title COLLATE NOCASE"
            },
        ).use { ps ->
            ps.setLong(1, instanceId)
            if (contentType != null) ps.setString(2, contentType)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(toInstalledContentRow(rs))
                }
            }
        }

    // -- launch history ------------------------------------------------------

    fun insertLaunchRun(db: Db, run: LaunchRun): Long =
        db.conn.prepareStatement(
            """INSERT INTO launch_history(instance_id, instance_name, version_id, loader_kind,
                 log_path, exit_code, started_at, finished_at, duration_ms)
               VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            PreparedStatement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, run.instanceId)
            ps.setString(2, run.instanceName)
            ps.setString(3, run.versionId)
            ps.setString(4, run.loaderKind)
            ps.setString(5, run.logPath)
            ps.setInt(6, run.exitCode)
            ps.setLong(7, run.startedAt)
            ps.setLong(8, run.finishedAt)
            ps.setLong(9, run.durationMs)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }

    fun loadLaunchRuns(db: Db, instanceId: Long? = null, limit: Int = 50): List<LaunchRun> =
        db.conn.prepareStatement(
            if (instanceId == null) {
                "SELECT * FROM launch_history ORDER BY started_at DESC LIMIT ?"
            } else {
                "SELECT * FROM launch_history WHERE instance_id = ? ORDER BY started_at DESC LIMIT ?"
            },
        ).use { ps ->
            if (instanceId != null) ps.setLong(1, instanceId)
            ps.setInt(if (instanceId == null) 1 else 2, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            LaunchRun(
                                id = rs.getLong("id"),
                                instanceId = rs.getLong("instance_id"),
                                instanceName = rs.getString("instance_name"),
                                versionId = rs.getString("version_id"),
                                loaderKind = rs.getString("loader_kind"),
                                logPath = rs.getString("log_path"),
                                exitCode = rs.getInt("exit_code"),
                                startedAt = rs.getLong("started_at"),
                                finishedAt = rs.getLong("finished_at"),
                                durationMs = rs.getLong("duration_ms"),
                            ),
                        )
                    }
                }
            }
        }

    /** Sum recorded session durations across all launches or a single instance. */
    fun totalPlaytimeMs(db: Db, instanceId: Long? = null): Long =
        db.conn.prepareStatement(
            if (instanceId == null) {
                "SELECT COALESCE(SUM(CASE WHEN duration_ms > 0 THEN duration_ms ELSE 0 END), 0) AS total FROM launch_history"
            } else {
                "SELECT COALESCE(SUM(CASE WHEN duration_ms > 0 THEN duration_ms ELSE 0 END), 0) AS total " +
                    "FROM launch_history WHERE instance_id = ?"
            },
        ).use { ps ->
            if (instanceId != null) ps.setLong(1, instanceId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong("total") else 0L }
        }

    // -- task center ---------------------------------------------------------

    fun insertTask(db: Db, task: TaskRecord): Long =
        db.transact { conn ->
            conn.prepareStatement(
                """INSERT INTO task_center(kind, label, instance_id, state, progress,
                     total_files, done_files, failed_files, error, started_at, updated_at)
                   VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                PreparedStatement.RETURN_GENERATED_KEYS,
            ).use { ps ->
                ps.setString(1, task.kind)
                ps.setString(2, task.label)
                setLongOrNull(ps, 3, task.instanceId)
                ps.setString(4, task.state)
                ps.setDouble(5, task.progress.toDouble())
                ps.setInt(6, task.totalFiles)
                ps.setInt(7, task.doneFiles)
                ps.setInt(8, task.failedFiles)
                ps.setString(9, task.error)
                ps.setLong(10, task.startedAt)
                ps.setLong(11, task.updatedAt)
                ps.executeUpdate()
                val id = ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
                conn.prepareStatement(
                    "INSERT INTO task_file_errors(task_id, file_name, error, retryable) VALUES(?, ?, ?, ?)",
                ).use { ep ->
                    task.fileErrors.forEach { (file, info) ->
                        ep.setLong(1, id)
                        ep.setString(2, file)
                        ep.setString(3, info.error)
                        ep.setInt(4, if (info.retryable) 1 else 0)
                        ep.addBatch()
                    }
                    if (task.fileErrors.isNotEmpty()) ep.executeBatch()
                }
                id
            }
        }

    fun updateTask(db: Db, task: TaskRecord) =
        db.conn.prepareStatement(
            """UPDATE task_center SET state = ?, progress = ?, total_files = ?, done_files = ?,
                 failed_files = ?, error = ?, updated_at = ? WHERE id = ?""",
        ).use { ps ->
            ps.setString(1, task.state)
            ps.setDouble(2, task.progress.toDouble())
            ps.setInt(3, task.totalFiles)
            ps.setInt(4, task.doneFiles)
            ps.setInt(5, task.failedFiles)
            ps.setString(6, task.error)
            ps.setLong(7, task.updatedAt)
            ps.setLong(8, task.id)
            ps.executeUpdate()
        }

    fun recordTaskFileError(db: Db, taskId: Long, file: String, error: String, retryable: Boolean) =
        db.conn.prepareStatement(
            """INSERT INTO task_file_errors(task_id, file_name, error, retryable) VALUES(?, ?, ?, ?)
               ON CONFLICT(task_id, file_name) DO UPDATE SET error = excluded.error,
                 retryable = excluded.retryable""",
        ).use { ps ->
            ps.setLong(1, taskId)
            ps.setString(2, file)
            ps.setString(3, error)
            ps.setInt(4, if (retryable) 1 else 0)
            ps.executeUpdate()
        }

    fun clearTaskFileError(db: Db, taskId: Long, file: String) =
        db.conn.prepareStatement("DELETE FROM task_file_errors WHERE task_id = ? AND file_name = ?").use { ps ->
            ps.setLong(1, taskId)
            ps.setString(2, file)
            ps.executeUpdate()
        }

    fun loadTasks(db: Db, limit: Int = 40): List<TaskRecord> =
        db.conn.prepareStatement("SELECT * FROM task_center ORDER BY updated_at DESC LIMIT ?").use { ps ->
            ps.setInt(1, limit.coerceIn(1, 200))
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        val id = rs.getLong("id")
                        val errors = db.conn.prepareStatement(
                            "SELECT file_name, error, retryable FROM task_file_errors WHERE task_id = ?",
                        ).use { ep ->
                            ep.setLong(1, id)
                            ep.executeQuery().use { er ->
                                buildMap {
                                    while (er.next()) {
                                        put(
                                            er.getString("file_name"),
                                            FileError(er.getString("error"), er.getInt("retryable") == 1),
                                        )
                                    }
                                }
                            }
                        }
                        add(
                            TaskRecord(
                                id = id,
                                kind = rs.getString("kind"),
                                label = rs.getString("label"),
                                instanceId = rs.getLongOrNull("instance_id"),
                                state = rs.getString("state"),
                                progress = rs.getDouble("progress").toFloat(),
                                totalFiles = rs.getInt("total_files"),
                                doneFiles = rs.getInt("done_files"),
                                failedFiles = rs.getInt("failed_files"),
                                error = rs.getString("error"),
                                fileErrors = errors,
                                startedAt = rs.getLong("started_at"),
                                updatedAt = rs.getLong("updated_at"),
                            ),
                        )
                    }
                }
            }
        }

    // -- mod groups ----------------------------------------------------------

    fun insertGroup(db: Db, instanceId: Long, name: String): Long =
        db.conn.prepareStatement(
            "INSERT INTO mod_groups(instance_id, name) VALUES(?, ?)",
            PreparedStatement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, instanceId)
            ps.setString(2, name.trim())
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }

    fun setGroupMember(db: Db, groupId: Long, fileName: String, member: Boolean) {
        if (member) {
            db.conn.prepareStatement(
                "INSERT OR IGNORE INTO mod_group_members(group_id, file_name) VALUES(?, ?)",
            ).use { ps ->
                ps.setLong(1, groupId)
                ps.setString(2, fileName)
                ps.executeUpdate()
            }
        } else {
            db.conn.prepareStatement(
                "DELETE FROM mod_group_members WHERE group_id = ? AND file_name = ?",
            ).use { ps ->
                ps.setLong(1, groupId)
                ps.setString(2, fileName)
                ps.executeUpdate()
            }
        }
    }

    fun loadGroups(db: Db, instanceId: Long): List<ModGroup> {
        val groups = db.conn.prepareStatement(
            "SELECT id, name FROM mod_groups WHERE instance_id = ? ORDER BY name COLLATE NOCASE",
        ).use { ps ->
            ps.setLong(1, instanceId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(ModGroup(rs.getLong("id"), instanceId, rs.getString("name")))
                }
            }
        }
        return groups.map { group ->
            val files = db.conn.prepareStatement(
                "SELECT file_name FROM mod_group_members WHERE group_id = ?",
            ).use { ps ->
                ps.setLong(1, group.id)
                ps.executeQuery().use { rs ->
                    buildSet { while (rs.next()) add(rs.getString("file_name")) }
                }
            }
            group.copy(files = files)
        }
    }

    fun deleteGroup(db: Db, groupId: Long) = db.transact { conn ->
        conn.prepareStatement("DELETE FROM mod_group_members WHERE group_id = ?").use { ps ->
            ps.setLong(1, groupId); ps.executeUpdate()
        }
        conn.prepareStatement("DELETE FROM mod_groups WHERE id = ?").use { ps ->
            ps.setLong(1, groupId); ps.executeUpdate()
        }
    }
    fun insertServer(db: Db, row: ServerRow): Long =
        db.conn.prepareStatement(
            """INSERT INTO servers(name, host, port, icon_url, group_name, origin, last_seen_at, sort_order, instance_id)
               VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            PreparedStatement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setString(1, row.name.trim())
            ps.setString(2, row.host.trim())
            ps.setInt(3, row.port)
            ps.setString(4, row.iconUrl)
            ps.setString(5, row.groupName)
            ps.setString(6, row.origin)
            setLongOrNull(ps, 7, row.lastSeenAt)
            ps.setInt(8, row.sortOrder)
            setLongOrNull(ps, 9, row.instanceId)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else error("no generated key") }
        }

    /**
     * Add or update a server by its address.
     *
     * The unique key is `host:port`, not the name — the user may rename an entry without creating
     * a duplicate that pings twice, and the LAN scanner must upsert rather than append each sweep.
     */
    fun upsertServer(db: Db, row: ServerRow): Long {
        val existing = findServerByAddress(db, row.host, row.port)
        if (existing != null) {
            db.conn.prepareStatement(
                "UPDATE servers SET name = ?, icon_url = COALESCE(?, icon_url), group_name = ?, " +
                    "last_seen_at = COALESCE(?, last_seen_at), instance_id = COALESCE(?, instance_id) WHERE id = ?",
            ).use { ps ->
                ps.setString(1, row.name.trim())
                ps.setString(2, row.iconUrl)
                ps.setString(3, row.groupName)
                setLongOrNull(ps, 4, row.lastSeenAt)
                setLongOrNull(ps, 5, row.instanceId)
                ps.setLong(6, existing.id)
                ps.executeUpdate()
            }
            return existing.id
        }
        return insertServer(db, row)
    }

    fun findServerByAddress(db: Db, host: String, port: Int): ServerRow? =
        db.conn.prepareStatement("SELECT * FROM servers WHERE host = ? AND port = ? LIMIT 1").use { ps ->
            ps.setString(1, host.trim())
            ps.setInt(2, port)
            ps.executeQuery().use { rs -> if (rs.next()) toServerRow(rs) else null }
        }

    fun updateServer(
        db: Db,
        id: Long,
        name: String,
        host: String,
        port: Int,
        groupName: String,
        iconUrl: String?,
        instanceId: Long? = null,
        updateInstanceId: Boolean = false,
    ) {
        if (updateInstanceId) {
            db.conn.prepareStatement(
                "UPDATE servers SET name = ?, host = ?, port = ?, group_name = ?, icon_url = ?, instance_id = ? WHERE id = ?",
            ).use { ps ->
                ps.setString(1, name.trim())
                ps.setString(2, host.trim())
                ps.setInt(3, port)
                ps.setString(4, groupName.trim().ifEmpty { "Мои серверы" })
                ps.setString(5, iconUrl)
                setLongOrNull(ps, 6, instanceId)
                ps.setLong(7, id)
                ps.executeUpdate()
            }
        } else {
            db.conn.prepareStatement(
                "UPDATE servers SET name = ?, host = ?, port = ?, group_name = ?, icon_url = ? WHERE id = ?",
            ).use { ps ->
                ps.setString(1, name.trim())
                ps.setString(2, host.trim())
                ps.setInt(3, port)
                ps.setString(4, groupName.trim().ifEmpty { "Мои серверы" })
                ps.setString(5, iconUrl)
                ps.setLong(6, id)
                ps.executeUpdate()
            }
        }
    }

    fun setServerInstance(db: Db, id: Long, instanceId: Long?) =
        db.conn.prepareStatement("UPDATE servers SET instance_id = ? WHERE id = ?").use { ps ->
            setLongOrNull(ps, 1, instanceId)
            ps.setLong(2, id)
            ps.executeUpdate()
        }

    fun clearServerBindingsForInstance(db: Db, instanceId: Long) =
        db.conn.prepareStatement("UPDATE servers SET instance_id = NULL WHERE instance_id = ?").use { ps ->
            ps.setLong(1, instanceId)
            ps.executeUpdate()
        }

    fun deleteServer(db: Db, id: Long) =
        db.conn.prepareStatement("DELETE FROM servers WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeUpdate()
        }

    fun touchServer(db: Db, id: Long, seenAt: Long) =
        db.conn.prepareStatement("UPDATE servers SET last_seen_at = ? WHERE id = ?").use { ps ->
            ps.setLong(1, seenAt)
            ps.setLong(2, id)
            ps.executeUpdate()
        }

    fun loadServers(db: Db): List<ServerRow> =
        db.conn.prepareStatement("SELECT * FROM servers ORDER BY sort_order, name COLLATE NOCASE").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(toServerRow(rs))
                }
            }
        }

    fun countServers(db: Db): Long =
        db.conn.prepareStatement("SELECT COUNT(*) AS c FROM servers").use { ps ->
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong("c") else 0L }
        }

    /** Mappers live inside the object because they use the `getLongOrNull` helpers below. */
    private fun toInstalledContentRow(rs: ResultSet): InstalledContentRow =
        InstalledContentRow(
            instanceId = rs.getLong("instance_id"),
            contentType = rs.getString("content_type"),
            projectId = rs.getString("project_id"),
            title = rs.getString("title"),
            versionNumber = rs.getString("version_number"),
            fileName = rs.getString("file_name"),
            source = rs.getString("source"),
            enabled = rs.getInt("enabled") == 1,
            installedAt = rs.getLong("installed_at"),
            // `sha1` и `world_name` могут отсутствовать в старой базе до миграции.
            sha1 = runCatching { rs.getString("sha1") }.getOrNull(),
            worldName = runCatching { rs.getString("world_name") }.getOrNull(),
        )

    private fun toServerRow(rs: ResultSet): ServerRow =
        ServerRow(
            id = rs.getLong("id"),
            name = rs.getString("name"),
            host = rs.getString("host"),
            port = rs.getInt("port"),
            iconUrl = rs.getString("icon_url"),
            groupName = rs.getString("group_name"),
            origin = rs.getString("origin"),
            lastSeenAt = rs.getLongOrNull("last_seen_at"),
            sortOrder = rs.getInt("sort_order"),
            instanceId = runCatching { rs.getLongOrNull("instance_id") }.getOrNull(),
        )

    // -- loaders -------------------------------------------------------------

    fun recordLoaderInstall(
        db: Db,
        kind: String,
        loaderVersion: String,
        gameVersion: String,
        maven: String?,
        stability: String?,
    ) = db.conn.prepareStatement(
        """INSERT INTO loaders(kind, loader_version, game_version, maven, stability, installed_at)
           VALUES(?, ?, ?, ?, ?, ?)
           ON CONFLICT(kind, loader_version, game_version) DO UPDATE SET
             maven = excluded.maven, stability = excluded.stability, installed_at = excluded.installed_at""",
    ).use { ps ->
        ps.setString(1, kind)
        ps.setString(2, loaderVersion)
        ps.setString(3, gameVersion)
        ps.setString(4, maven)
        ps.setString(5, stability)
        ps.setLong(6, System.currentTimeMillis())
        ps.executeUpdate()
    }

    private fun toInstanceRow(rs: ResultSet): InstanceRow =
        InstanceRow(
            id = rs.getLong("id"),
            name = rs.getString("name"),
            gameDir = rs.getString("game_dir"),
            versionId = rs.getString("version_id"),
            gameVersion = rs.getString("game_version"),
            previousGameVersion = rs.getString("previous_game_version"),
            previousLoaderKind = rs.getString("previous_loader_kind"),
            previousLoaderVersion = rs.getString("previous_loader_version"),
            loaderId = rs.getLongOrNull("loader_id"),
            loaderKind = rs.getString("loader_kind"),
            loaderVersion = rs.getString("loader_version"),
            memoryMb = rs.getInt("memory_mb"),
            jvmArgs = rs.getString("jvm_args"),
            windowWidth = rs.getIntOrNull("window_width"),
            windowHeight = rs.getIntOrNull("window_height"),
            javaPath = rs.getString("java_path"),
            accountUuid = rs.getString("account_uuid"),
            offlineNickname = rs.getString("offline_nickname"),
            iconPath = rs.getString("icon_path"),
            createdAt = rs.getLong("created_at"),
            lastPlayedAt = rs.getLongOrNull("last_played_at"),
            sortOrder = rs.getInt("sort_order"),
            shareCode = runCatching { rs.getString("share_code") }.getOrNull(),
            shareVersion = runCatching { rs.getIntOrNull("share_version") }.getOrNull(),
            isShareOwner = runCatching { rs.getInt("is_share_owner") == 1 }.getOrDefault(false),
        )

    private fun setLongOrNull(ps: PreparedStatement, index: Int, value: Long?) {
        if (value == null) ps.setNull(index, Types.INTEGER) else ps.setLong(index, value)
    }

    private fun setIntOrNull(ps: PreparedStatement, index: Int, value: Int?) {
        if (value == null) ps.setNull(index, Types.INTEGER) else ps.setInt(index, value)
    }

    private fun ResultSet.getLongOrNull(column: String): Long? {
        val value = getLong(column)
        return if (wasNull()) null else value
    }

    private fun ResultSet.getIntOrNull(column: String): Int? {
        val value = getInt(column)
        return if (wasNull()) null else value
    }
}

data class VersionRow(
    val id: String,
    val type: String?,
    val url: String,
    val sha1: String?,
    val time: Long?,
    val json: String?,
)

data class InstanceRow(
    val id: Long,
    val name: String,
    val gameDir: String,
    val versionId: String,
    val gameVersion: String? = null,
    val previousGameVersion: String? = null,
    val previousLoaderKind: String? = null,
    val previousLoaderVersion: String? = null,
    val loaderId: Long? = null,
    val loaderKind: String?,
    val loaderVersion: String? = null,
    val memoryMb: Int = 6144,
    val jvmArgs: String? = null,
    val windowWidth: Int? = null,
    val windowHeight: Int? = null,
    val javaPath: String? = null,
    val accountUuid: String? = null,
    val offlineNickname: String? = null,
    val iconPath: String? = null,
    val createdAt: Long = 0,
    val lastPlayedAt: Long? = null,
    val sortOrder: Int = 0,
    val shareCode: String? = null,
    val shareVersion: Int? = null,
    val isShareOwner: Boolean = false,
)

data class InstanceModRow(
    val modId: String,
    val modName: String,
    val projectId: String?,
    val source: String?,
    val installedVersion: String?,
    val enabled: Boolean,
)

data class InstalledContentRow(
    val instanceId: Long,
    val contentType: String,
    val projectId: String?,
    val title: String,
    val versionNumber: String?,
    val fileName: String,
    val source: String?,
    val enabled: Boolean,
    val installedAt: Long,
    val sha1: String? = null,
    val worldName: String? = null,
)

data class ModGroup(
    val id: Long = 0,
    val instanceId: Long,
    val name: String,
    val files: Set<String> = emptySet(),
)

data class ServerRow(
    val id: Long = 0,
    val name: String,
    val host: String,
    val port: Int,
    val iconUrl: String? = null,
    val groupName: String = "Мои серверы",
    /** `user`, `seeded` or `lan`: where the entry came from, for grouping and for cleanup. */
    val origin: String = "user",
    val lastSeenAt: Long? = null,
    val sortOrder: Int = 0,
    /** Optional bound instance ID launched automatically when connecting to this server. */
    val instanceId: Long? = null,
)

data class ModCacheRow(
    val id: String,
    val source: String,
    val slug: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
)

/** Один завершённый запуск игры в истории. */
data class LaunchRun(
    val id: Long = 0,
    val instanceId: Long,
    val instanceName: String,
    val versionId: String,
    val loaderKind: String?,
    val logPath: String?,
    val exitCode: Int,
    val startedAt: Long,
    val finishedAt: Long,
    val durationMs: Long,
)

/** Ошибка по одному файлу в центре задач. */
data class FileError(
    val error: String,
    val retryable: Boolean = true,
)

/** Задача установки или обновления в центре задач. */
data class TaskRecord(
    val id: Long = 0,
    val kind: String,
    val label: String,
    val instanceId: Long? = null,
    val state: String = "running",
    val progress: Float = 0f,
    val totalFiles: Int = 0,
    val doneFiles: Int = 0,
    val failedFiles: Int = 0,
    val error: String? = null,
    val fileErrors: Map<String, FileError> = emptyMap(),
    val startedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
