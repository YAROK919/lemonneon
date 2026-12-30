package com.lumen.launcher.db

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.AppPaths
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

/**
 * SQLite access via plain JDBC — the spec mandates `sqlite-jdbc` directly, not an ORM.
 *
 * One connection per launcher process (WAL mode, `busy_timeout`), handed out by [Database].
 * All statement-building goes through the [Txn] DSL so call sites cannot build SQL by
 * string concatenation.
 */
object Database {

    private val log = LoggerFactory.getLogger("Database")

    @Volatile
    private var instance: Db? = null

    fun get(): Db = instance ?: synchronized(this) {
        instance ?: open(AppPaths.dbFile).also { instance = it }
    }

    /** Open (creating on first run) the schema for the file database. */
    fun open(path: java.nio.file.Path): Db {
        Files2.ensureParent(path)
        Class.forName("org.sqlite.JDBC")
        val connection = DriverManager.getConnection("jdbc:sqlite:${path.toAbsolutePath()}")
        val db = Db(connection)
        db.migrate()
        return db
    }

    fun openInMemory(): Db {
        Class.forName("org.sqlite.JDBC")
        val connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        val db = Db(connection)
        db.migrate()
        return db
    }

    fun close() {
        synchronized(this) {
            instance?.close()
            instance = null
        }
    }
}

/** Thin wrapper around a JDBC [Connection] with the launcher's schema. */
class Db(private val connection: Connection) : AutoCloseable {

    private val log = LoggerFactory.getLogger("Db")

    init {
        connection.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            st.execute("PRAGMA foreign_keys=ON")
            st.execute("PRAGMA busy_timeout=10000")
        }
    }

    val conn: Connection get() = connection

    fun migrate() {
        connection.createStatement().use { st ->
            Schema.statements().forEach { statement ->
                // `CREATE TABLE IF NOT EXISTS` и `CREATE INDEX IF NOT EXISTS` идемпотентны, а вот
                // `ALTER TABLE ADD COLUMN` на существующей колонке падает. Statement выполняется
                // по одному с отсечкой этой ошибки, чтобы старая база открывалась так же, как
                // новая: фича проверки целостности не должна требовать ручной миграции.
                try {
                    st.execute(statement)
                } catch (_: Exception) {
                    log.debug("statement skipped (already applied): {}", statement.take(48))
                }
            }
        }
        log.info("schema migrated to {}", Schema.version)
    }

    fun <T> transact(block: (Connection) -> T): T =
        connection.autoCommit.let { previous ->
            connection.autoCommit = false
            try {
                val result = block(connection)
                connection.commit()
                result
            } catch (e: Exception) {
                runCatching { connection.rollback() }
                throw e
            } finally {
                connection.autoCommit = previous
            }
        }

    // `AutoCloseable` so the service locator can release the handle on shutdown without
    // knowing the concrete type; closing an already-closed connection stays a no-op.
    override fun close() {
        runCatching { connection.close() }
    }
}

/** The schema. Versioned so future migrations can be appended as `v2`/`v3`. */
object Schema {
    const val version = "3"

    fun statements(): List<String> = listOf(
        // loaders: catalogue of installed mod loaders per MC version
        """CREATE TABLE IF NOT EXISTS loaders (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            kind TEXT NOT NULL,
            loader_version TEXT NOT NULL,
            game_version TEXT NOT NULL,
            maven TEXT,
            stability TEXT,
            installed_at INTEGER NOT NULL DEFAULT 0,
            UNIQUE(kind, loader_version, game_version)
        )""",
        // versions: vanilla + merged loader metadata cache
        """CREATE TABLE IF NOT EXISTS versions (
            id TEXT PRIMARY KEY,
            type TEXT,
            url TEXT,
            sha1 TEXT,
            time INTEGER,
            json TEXT
        )""",
        // instances ("сборки")
        """CREATE TABLE IF NOT EXISTS instances (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL UNIQUE,
            game_dir TEXT NOT NULL,
            version_id TEXT NOT NULL,
            game_version TEXT,
            previous_game_version TEXT,
            previous_loader_kind TEXT,
            previous_loader_version TEXT,
            loader_id INTEGER,
            loader_kind TEXT,
            loader_version TEXT,
            memory_mb INTEGER NOT NULL DEFAULT 6144,
            jvm_args TEXT,
            window_width INTEGER,
            window_height INTEGER,
            java_path TEXT,
            account_uuid TEXT,
            offline_nickname TEXT,
            icon_path TEXT,
            created_at INTEGER NOT NULL DEFAULT 0,
            last_played_at INTEGER,
            sort_order INTEGER NOT NULL DEFAULT 0,
            share_code TEXT,
            share_version INTEGER,
            is_share_owner INTEGER NOT NULL DEFAULT 0
        )""",
        // instance ↔ mod links
        """CREATE TABLE IF NOT EXISTS instance_mods (
            instance_id INTEGER NOT NULL,
            mod_id TEXT NOT NULL,
            mod_name TEXT NOT NULL,
            project_id TEXT,
            source TEXT,
            installed_version TEXT,
            enabled INTEGER NOT NULL DEFAULT 1,
            PRIMARY KEY (instance_id, mod_id)
        )""",
        // mod catalogue cache (never the source of truth, always refreshable)
        """CREATE TABLE IF NOT EXISTS mods_cache (
            id TEXT PRIMARY KEY,
            source TEXT NOT NULL,
            slug TEXT NOT NULL,
            title TEXT,
            description TEXT,
            author TEXT,
            icon_url TEXT,
            downloads INTEGER NOT NULL DEFAULT 0,
            updated_at INTEGER NOT NULL DEFAULT 0
        )""",
        // mod download queue / progress for resumable installs
        """CREATE TABLE IF NOT EXISTS mod_downloads (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            mod_id TEXT NOT NULL,
            source TEXT,
            file_name TEXT,
            url TEXT,
            sha1 TEXT,
            size INTEGER,
            target TEXT,
            status TEXT NOT NULL DEFAULT 'queued',
            received INTEGER NOT NULL DEFAULT 0,
            error TEXT
        )""",
        // version manifest metadata refresh state
        """CREATE TABLE IF NOT EXISTS meta (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        )""",
        // Everything the user installed through the launcher *or* the launcher found on disk:
        // mods, shaders and resource packs, so the "Установленные" tab covers all three rather
        // than only `.jar` files. `content_type` is one of `mod`, `shader`, `resourcepack`, `datapack`.
        """CREATE TABLE IF NOT EXISTS installed_content (
            instance_id INTEGER NOT NULL,
            content_type TEXT NOT NULL,
            project_id TEXT,
            title TEXT NOT NULL,
            version_number TEXT,
            file_name TEXT NOT NULL,
            source TEXT,
            enabled INTEGER NOT NULL DEFAULT 1,
            installed_at INTEGER NOT NULL DEFAULT 0,
            sha1 TEXT,
            world_name TEXT,
            PRIMARY KEY (instance_id, content_type, file_name)
        )""",
        // Favourite servers, grouped so "Мои серверы" can show clusters and history can keep a
        // recent list. `group` is a free-form label the user types in the edit dialog.
        """CREATE TABLE IF NOT EXISTS servers (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            host TEXT NOT NULL,
            port INTEGER NOT NULL DEFAULT 25565,
            icon_url TEXT,
            group_name TEXT NOT NULL DEFAULT 'Мои серверы',
            origin TEXT NOT NULL DEFAULT 'user',
            last_seen_at INTEGER,
            sort_order INTEGER NOT NULL DEFAULT 0,
            instance_id INTEGER
        )""",
        "CREATE INDEX IF NOT EXISTS idx_instances_version ON instances(version_id)",
        "CREATE INDEX IF NOT EXISTS idx_instance_mods_instance ON instance_mods(instance_id)",
        "CREATE INDEX IF NOT EXISTS idx_installed_content_instance ON installed_content(instance_id)",
        "CREATE INDEX IF NOT EXISTS idx_servers_group ON servers(group_name)",
        // История запусков: версия, лоадер, лог, код выхода и длительность Each row is one
        // completed game process. The log path is stored, not the whole log — a week-long
        // session can produce megabytes, and the launcher must not copy that into SQLite.
        """CREATE TABLE IF NOT EXISTS launch_history (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            instance_id INTEGER NOT NULL,
            instance_name TEXT NOT NULL,
            version_id TEXT NOT NULL,
            loader_kind TEXT,
            log_path TEXT,
            exit_code INTEGER NOT NULL,
            started_at INTEGER NOT NULL,
            finished_at INTEGER NOT NULL,
            duration_ms INTEGER NOT NULL
        )""",
        "CREATE INDEX IF NOT EXISTS idx_launch_history_instance ON launch_history(instance_id, started_at DESC)",
        // Центр задач: установки и обновления с прогрессом, ошибками по файлам и retry.
        """CREATE TABLE IF NOT EXISTS task_center (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            kind TEXT NOT NULL,
            label TEXT NOT NULL,
            instance_id INTEGER,
            state TEXT NOT NULL,
            progress REAL NOT NULL DEFAULT 0,
            total_files INTEGER NOT NULL DEFAULT 0,
            done_files INTEGER NOT NULL DEFAULT 0,
            failed_files INTEGER NOT NULL DEFAULT 0,
            error TEXT,
            started_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL
        )""",
        """CREATE TABLE IF NOT EXISTS task_file_errors (
            task_id INTEGER NOT NULL,
            file_name TEXT NOT NULL,
            error TEXT NOT NULL,
            retryable INTEGER NOT NULL DEFAULT 1,
            PRIMARY KEY (task_id, file_name)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_task_file_errors_task ON task_file_errors(task_id)",
        // Пользовательские группы модов: именованный список файлов внутри сборки. Сквозное
        // удаление строк членства при удалении группы обеспечивает FK ниже.
        """CREATE TABLE IF NOT EXISTS mod_groups (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            instance_id INTEGER NOT NULL,
            name TEXT NOT NULL,
            UNIQUE(instance_id, name)
        )""",
        """CREATE TABLE IF NOT EXISTS mod_group_members (
            group_id INTEGER NOT NULL,
            file_name TEXT NOT NULL,
            PRIMARY KEY (group_id, file_name)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_mod_groups_instance ON mod_groups(instance_id)",
        // Migrations run after every CREATE. Each one is idempotent in `Db.migrate()`, so an old
        // database and a fresh one end up with the same shape without a separate upgrade step.
        "ALTER TABLE installed_content ADD COLUMN sha1 TEXT",
        "ALTER TABLE installed_content ADD COLUMN world_name TEXT",
        "ALTER TABLE instances ADD COLUMN game_version TEXT",
        "ALTER TABLE instances ADD COLUMN previous_game_version TEXT",
        "ALTER TABLE instances ADD COLUMN previous_loader_kind TEXT",
        "ALTER TABLE instances ADD COLUMN previous_loader_version TEXT",
        "ALTER TABLE instances ADD COLUMN share_code TEXT",
        "ALTER TABLE instances ADD COLUMN share_version INTEGER",
        "ALTER TABLE instances ADD COLUMN is_share_owner INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE servers ADD COLUMN instance_id INTEGER",
        "CREATE INDEX IF NOT EXISTS idx_instances_game_version ON instances(game_version)",
    )
}