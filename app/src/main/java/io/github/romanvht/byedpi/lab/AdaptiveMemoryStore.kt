package io.github.romanvht.byedpi.lab

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.annotation.Keep
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Keep
internal data class MemorySummary(val observations: Int, val strategies: Int, val contexts: Int, val imported: Int, val bytes: Long)
internal data class MemoryContextSummary(val context: String, val observations: Int, val imported: Int)
internal enum class KnowledgeImportMode { MERGE, REPLACE }
internal class KnowledgeIdentityConflict : IllegalArgumentException("KNOWLEDGE_IDENTITY_CONFLICT")

internal class AdaptiveMemoryStore private constructor(context: Context, private val file: File) {
    constructor(context: Context) : this(context, File(context.noBackupFilesDir, "adaptive-memory-v1.db"))
    private val database = MemoryDatabase(context.applicationContext, file.path)
    private val gson = Gson()

    fun usesBenchmarkPath(context: Context): Boolean {
        val root = File(context.noBackupFilesDir, "benchmark-v1/runs").canonicalFile
        val expected = file.canonicalFile
        val scratch = expected.parentFile ?: return false
        val run = scratch.parentFile ?: return false
        return run.parentFile == root && runCatching { UUID.fromString(run.name).toString() == run.name }.getOrDefault(false) &&
            scratch.name == "scratch" && expected.name == "test-adaptive-memory.db"
    }

    suspend fun epoch(): String = useDatabase(::source)

    suspend fun record(row: ResearchMeasurement, report: ResearchReport, sequence: Int, epoch: String) = useDatabase { db ->
        if (source(db) != epoch) return@useDatabase
        val record = strategyKnowledge(row, report, epoch, sequence, System.currentTimeMillis())
            ?: return@useDatabase
        db.insertWithOnConflict("observations", null, values(record, imported = false), SQLiteDatabase.CONFLICT_IGNORE)
        Unit
    }

    private fun source(db: SQLiteDatabase): String =
        db.rawQuery("SELECT source FROM memory_identity LIMIT 1", null).use {
            if (it.moveToFirst()) it.getString(0) else error("Missing memory source")
        }

    suspend fun summary(): MemorySummary = useDatabase(::summarize)

    fun readExistingSummary(): MemorySummary? = synchronized(lock) {
        if (!file.isFile) return@synchronized null
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use(::summarize)
    }

    suspend fun contextSummary(): List<MemoryContextSummary> = useDatabase { db ->
        db.rawQuery("SELECT context, count(*), coalesce(sum(imported), 0) FROM observations GROUP BY context ORDER BY count(*) DESC LIMIT 50",
            null).use { rows ->
            buildList {
                while (rows.moveToNext()) add(MemoryContextSummary(rows.getString(0), rows.getInt(1), rows.getInt(2)))
            }
        }
    }

    private fun summarize(db: SQLiteDatabase): MemorySummary =
        db.rawQuery(
            "SELECT count(*), count(DISTINCT strategy), count(DISTINCT context), coalesce(sum(imported), 0) FROM observations",
            null,
        ).use {
            check(it.moveToFirst())
            val bytes = listOf(file, File(file.path + "-wal"), File(file.path + "-shm")).sumOf(File::length)
            MemorySummary(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3), bytes)
        }

    suspend fun export(): ByteArray = useDatabase { db ->
        val rows = db.rawQuery(
            "SELECT data FROM observations ORDER BY source, id LIMIT ${KnowledgePackageCodec.MAX_RECORDS + 1}", null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(gson.fromJson(cursor.getString(0), StrategyKnowledge::class.java))
            }
        }
        KnowledgePackageCodec.encode(rows)
    }

    /** External observations are always tagged as imported and are excluded from live search inputs. */
    suspend fun importPackage(
        pack: KnowledgePackage,
        mode: KnowledgeImportMode,
        catalogs: Set<String>? = null,
    ): Int = useDatabase { db ->
        db.transaction {
            val observations = pack.observations.filter { catalogs == null || it.catalog in catalogs }
            val additions = observations.filter { row ->
                db.rawQuery("SELECT data FROM observations WHERE id = ? AND source = ?",
                    arrayOf(row.id, row.source)).use {
                    if (!it.moveToFirst()) true else {
                        if (gson.fromJson(it.getString(0), StrategyKnowledge::class.java) != row) throw KnowledgeIdentityConflict()
                        false
                    }
                }
            }
            val replacing = mode == KnowledgeImportMode.REPLACE
            if (replacing || additions.isNotEmpty()) snapshot(db)
            if (replacing) db.delete("observations", null, null)
            var added = 0
            for (record in if (replacing) observations else additions) {
                val row = db.insertWithOnConflict("observations", null, values(record, imported = true), SQLiteDatabase.CONFLICT_IGNORE)
                if (row >= 0) added++
            }
            db.insertOrThrow("import_log", null, ContentValues().apply {
                put("package_id", pack.id)
                put("time", System.currentTimeMillis())
                put("added", added)
            })
            added
        }
    }

    suspend fun rollback(): Boolean = useDatabase { db ->
        db.transaction {
            val exists = db.rawQuery("SELECT 1 FROM memory_snapshot LIMIT 1", null).use { it.moveToFirst() }
            if (exists) {
                // Keep new local evidence recorded after the snapshot.
                db.execSQL("INSERT OR REPLACE INTO snapshot_observations SELECT * FROM observations WHERE imported = 0")
                db.execSQL("DELETE FROM observations")
                db.execSQL("INSERT INTO observations SELECT * FROM snapshot_observations")
                db.execSQL("DELETE FROM snapshot_observations")
                db.execSQL("DELETE FROM memory_snapshot")
            }
            exists
        }
    }

    suspend fun importHistory(): List<Triple<String, Long, Int>> = useDatabase { db ->
        db.rawQuery("SELECT package_id, time, added FROM import_log ORDER BY rowid DESC LIMIT 50", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(Triple(cursor.getString(0), cursor.getLong(1), cursor.getInt(2)))
            }
        }
    }

    suspend fun clear() = useDatabase { db ->
        db.transaction {
            db.delete("observations", null, null)
            db.delete("snapshot_observations", null, null)
            db.delete("memory_snapshot", null, null)
            db.delete("import_log", null, null)
            db.delete("memory_identity", null, null)
            db.insertOrThrow("memory_identity", null, ContentValues().apply { put("source", UUID.randomUUID().toString()) })
        }
    }

    private fun values(observation: StrategyKnowledge, imported: Boolean) = ContentValues().apply {
        put("id", observation.id)
        put("source", observation.source)
        put("strategy", observation.strategy)
        put("context", "${observation.transport}/${observation.catalog}")
        put("imported", if (imported) 1 else 0)
        put("data", gson.toJson(observation))
    }

    private fun snapshot(db: SQLiteDatabase) {
        db.execSQL("DELETE FROM snapshot_observations")
        db.execSQL("INSERT INTO snapshot_observations SELECT * FROM observations")
        db.execSQL("DELETE FROM memory_snapshot")
        db.execSQL("INSERT INTO memory_snapshot VALUES (1)")
    }

    internal companion object {
        private val lock = Any()

        fun benchmark(context: Context, file: File): AdaptiveMemoryStore {
            val store = AdaptiveMemoryStore(context, file)
            require(store.usesBenchmarkPath(context))
            return store
        }
    }

    private suspend fun <T> useDatabase(action: (SQLiteDatabase) -> T): T = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try {
                action(database.writableDatabase)
            } finally {
                database.close()
            }
        }
    }

    private fun <T> SQLiteDatabase.transaction(action: () -> T): T {
        beginTransaction()
        try {
            val result = action()
            setTransactionSuccessful()
            return result
        } finally {
            endTransaction()
        }
    }

    private class MemoryDatabase(context: Context, path: String) : SQLiteOpenHelper(context, path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            val fields = """id TEXT NOT NULL, source TEXT NOT NULL, strategy TEXT NOT NULL, context TEXT NOT NULL,
                imported INTEGER NOT NULL, data TEXT NOT NULL, PRIMARY KEY (id, source)"""
            db.execSQL("CREATE TABLE observations ($fields)")
            db.execSQL("CREATE TABLE snapshot_observations ($fields)")
            db.execSQL("CREATE TABLE memory_identity (source TEXT NOT NULL)")
            db.execSQL("CREATE TABLE memory_snapshot (exists_flag INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE import_log (package_id TEXT NOT NULL, time INTEGER NOT NULL, added INTEGER NOT NULL)")
            db.insertOrThrow("memory_identity", null, ContentValues().apply { put("source", UUID.randomUUID().toString()) })
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("Unsupported adaptive-memory migration")
        }
    }

}
