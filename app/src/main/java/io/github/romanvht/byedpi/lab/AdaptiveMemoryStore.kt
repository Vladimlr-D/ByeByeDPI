package io.github.romanvht.byedpi.lab

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.CancellationSignal
import androidx.annotation.Keep
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Keep
internal data class MemorySummary(val observations: Int, val strategies: Int, val contexts: Int, val imported: Int, val bytes: Long)
internal data class MemoryContextSummary(val context: String, val observations: Int, val imported: Int)
internal data class MemoryEvidenceGroup(val buildCode: Int, val commit: String, val contextId: String, val observations: Int)
@Keep
internal data class MemoryEvidenceSummary(
    val totals: MemorySummary, val routeVerified: Int, val localWithoutProvenance: Int,
    val attributed: List<MemoryEvidenceGroup>, val omittedAttributedObservations: Int,
    val databaseSchema: Int? = null,
    // Separate from externally verified observations; absent on pre-v4 databases.
    val localHypotheses: LocalMemorySummary? = null,
)
internal enum class KnowledgeImportMode { MERGE, REPLACE }
internal enum class MemoryWriteResult { ROUTE_UNVERIFIED, SERIES_INELIGIBLE, STALE_EPOCH, DUPLICATE, RECORDED }
internal class KnowledgeIdentityConflict : IllegalArgumentException("KNOWLEDGE_IDENTITY_CONFLICT")

internal class AdaptiveMemoryStore private constructor(
    context: Context, private val file: File, private val benchmarkOnly: Boolean = false,
) {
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

    suspend fun record(row: ResearchMeasurement, report: ResearchReport, sequence: Int, epoch: String): MemoryWriteResult {
        if (report.plan.contentSearchRevision != null) return MemoryWriteResult.SERIES_INELIGIBLE
        val proof = row.attestedExternalRoute(report) ?: return MemoryWriteResult.ROUTE_UNVERIFIED
        // Paired observations stay in the research journal until Memory can store and score both sides together.
        if (row.pair != null) return MemoryWriteResult.SERIES_INELIGIBLE
        if (report.measurements.getOrNull(sequence) != row) return MemoryWriteResult.SERIES_INELIGIBLE
        return insertObservation(row, report, sequence, epoch, proof)
    }

    suspend fun recordComparison(report: ResearchReport, design: ResearchPairDesign, epoch: String): MemoryWriteResult {
        if (report.plan.contentSearchRevision != null) return MemoryWriteResult.SERIES_INELIGIBLE
        val evidence = report.pairedKnowledge(design) ?: return MemoryWriteResult.SERIES_INELIGIBLE
        val row = evidence.value
        return useDatabase { db ->
            if (source(db) != epoch) return@useDatabase MemoryWriteResult.STALE_EPOCH
            try {
                db.transaction {
                    if (db.insertWithOnConflict("paired_knowledge", null, ContentValues().apply {
                            put("id", row.id)
                            put("run_id", row.runId)
                            put("scope", row.scope)
                            put("candidate_key", row.candidateKey)
                            put("captured_at", row.capturedAtMs)
                            put("verdict", row.verdict.name)
                            put("data", gson.toJson(row))
                        }, SQLiteDatabase.CONFLICT_IGNORE) < 0) throw ReusedEvidence()
                    for (claim in evidence.claims) {
                        if (db.insertWithOnConflict("paired_claims", null, ContentValues().apply {
                                put("id", claim)
                            }, SQLiteDatabase.CONFLICT_IGNORE) < 0) throw ReusedEvidence()
                    }
                    MemoryWriteResult.RECORDED
                }
            } catch (_: ReusedEvidence) {
                MemoryWriteResult.DUPLICATE
            }
        }
    }

    /**
     * A durable journal is the source of truth. Cursor and rows advance in the same bounded
     * transaction, so cancellation/replay cannot duplicate observations or resurrect a cleared epoch.
     */
    suspend fun ingestLocal(report: ResearchReport, epoch: String): Boolean {
        if (report.plan.contentSearchRevision != null) return false
        val start = report.adaptiveFromSequence ?: return false
        if (report.controlMode != ResearchControlMode.ADAPTIVE || report.memoryEpoch != epoch ||
            !isResearchUuid(report.id) || start !in 0..report.measurements.size) return false
        var next = useDatabase { db -> if (source(db) == epoch) localCursor(db, report.id, start) else null } ?: return false
        while (next < report.measurements.size) {
            currentCoroutineContext().ensureActive()
            if (next < start) return false
            val end = minOf(next.toLong() + 32, report.measurements.size.toLong()).toInt()
            val records = (next until end).flatMap(report::localHypothesesAt)
            val committed = useDatabase { db ->
                if (source(db) != epoch) return@useDatabase null
                db.transaction {
                    val actual = localCursor(db, report.id, start)
                    if (actual != next) return@transaction actual
                    for (record in records) {
                        val inserted = db.insertWithOnConflict("local_hypotheses", null, ContentValues().apply {
                            put("id", record.id)
                            put("run_id", record.runId)
                            put("scope", record.scope)
                            put("candidate_key", record.candidateKey)
                            put("level", record.level)
                            put("positive", if (record.positive) 1 else 0)
                            put("verdict", record.pairedDecision?.verdict?.name.orEmpty())
                            put("captured_at", record.capturedAt)
                            put("data", gson.toJson(record))
                        }, SQLiteDatabase.CONFLICT_IGNORE)
                        if (inserted < 0) check(db.rawQuery("SELECT 1 FROM local_hypotheses WHERE id=?",
                            arrayOf(record.id)).use { it.moveToFirst() })
                    }
                    check(db.insertWithOnConflict("local_ingestion", null, ContentValues().apply {
                        put("run_id", report.id)
                        put("next_sequence", end)
                    }, SQLiteDatabase.CONFLICT_REPLACE) >= 0)
                    end
                }
            } ?: return false
            if (committed <= next) return false
            next = committed
        }
        return true
    }

    private fun localCursor(db: SQLiteDatabase, runId: String, start: Int): Int =
        db.rawQuery("SELECT next_sequence FROM local_ingestion WHERE run_id=?", arrayOf(runId)).use {
            if (it.moveToFirst()) it.getInt(0) else start
        }

    suspend fun localSummary(): LocalMemorySummary = useDatabase(::summarizeLocal)

    private fun summarizeLocal(db: SQLiteDatabase): LocalMemorySummary =
        db.rawQuery("SELECT count(CASE WHEN level=1 THEN 1 END), count(CASE WHEN level=2 THEN 1 END) FROM local_hypotheses",
            null).use {
            check(it.moveToFirst())
            LocalMemorySummary(it.getInt(0), it.getInt(1))
        }

    suspend fun pairedSummary(): PairedKnowledgeSummary = useDatabase { db ->
        db.rawQuery("""SELECT count(*), coalesce(sum(verdict='IMPROVED'), 0),
            coalesce(sum(verdict='DEGRADED'), 0) FROM paired_knowledge""", null).use {
            check(it.moveToFirst())
            PairedKnowledgeSummary(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(0) - it.getInt(1) - it.getInt(2))
        }
    }

    suspend fun recentComparisons(): List<PairedKnowledge> = useDatabase { db ->
        db.rawQuery("SELECT data FROM paired_knowledge ORDER BY captured_at DESC, id LIMIT 20", null).use { rows ->
            buildList {
                while (rows.moveToNext()) add(gson.fromJson(rows.getString(0), PairedKnowledge::class.java))
            }
        }
    }

    suspend fun shadow(report: ResearchReport, control: ResearchMeasurement, profile: ResearchProfile, now: Long): MemoryShadow {
        val scope = report.knowledgeScope(control, profile)
            ?: return MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_CONFIRMED_ROUTE)
        return useDatabase { db -> shadowQuery(db, report, control, profile, now, scope, null) }
    }

    /**
     * Optional research advice must not hold the monitor used by observation writes.
     * Never create, migrate or write the database from this path.
     */
    suspend fun shadowForResearch(report: ResearchReport, control: ResearchMeasurement, profile: ResearchProfile,
                                  now: Long): MemoryShadow? {
        if (report.plan.contentSearchRevision != null) return null
        val local = report.controlMode == ResearchControlMode.ADAPTIVE
        val scope = (if (local) report.localKnowledgeScope(control) else report.knowledgeScope(control, profile))
            ?: return MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_CONFIRMED_ROUTE)
        val epoch = report.memoryEpoch ?: return null
        return withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    signal.throwIfCanceled()
                    val advice = if (!file.isFile) null else
                        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                            signal.throwIfCanceled()
                            if (db.version != SCHEMA || source(db, signal) != epoch) null
                            else (if (local) localShadowQuery(db, report, now, scope, signal)
                                else shadowQuery(db, report, control, profile, now, scope, signal))
                                .takeIf { source(db, signal) == epoch }
                        }
                    continuation.resume(advice)
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
        }
    }

    private fun localShadowQuery(db: SQLiteDatabase, report: ResearchReport, now: Long,
                                 scope: String, signal: CancellationSignal?): MemoryShadow =
        db.rawQuery("""SELECT candidate_key,
            max(CASE WHEN positive=1 THEN level ELSE 0 END) AS strongest,
            count(DISTINCT CASE WHEN positive=1 THEN run_id END) AS independent_runs
            FROM local_hypotheses WHERE scope=? AND run_id<>? AND captured_at BETWEEN ? AND ?
            GROUP BY candidate_key
            HAVING strongest>0 AND sum(CASE WHEN verdict='DEGRADED' THEN 1 ELSE 0 END)=0
            ORDER BY strongest DESC, independent_runs DESC, candidate_key LIMIT 1""",
            arrayOf(scope, report.id, (now - SHADOW_MAX_AGE_MS).toString(), now.toString()), signal).use { rows ->
            if (!rows.moveToFirst()) MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_MATCHED_EVIDENCE)
            else MemoryShadow(if (rows.getInt(1) == 2) KnowledgeLevel.L2 else KnowledgeLevel.L1,
                ShadowReason.REVALIDATE, rows.getString(0), rows.getInt(2))
        }

    private fun shadowQuery(db: SQLiteDatabase, report: ResearchReport, control: ResearchMeasurement,
                            profile: ResearchProfile, now: Long, scope: String, signal: CancellationSignal?): MemoryShadow {
        val selected = db.rawQuery("""SELECT candidate_key, min(verdict), count(DISTINCT run_id)
            FROM paired_knowledge
            WHERE scope=? AND run_id<>? AND captured_at BETWEEN ? AND ?
            AND verdict IN ('IMPROVED', 'DEGRADED')
            GROUP BY candidate_key HAVING count(DISTINCT verdict)=1
            ORDER BY count(DISTINCT run_id) DESC, candidate_key LIMIT 1""",
            arrayOf(scope, report.id, (now - SHADOW_MAX_AGE_MS).toString(), now.toString()), signal).use { rows ->
            if (rows.moveToFirst()) Triple(rows.getString(0), PairedVerdict.valueOf(rows.getString(1)), rows.getInt(2)) else null
        }
        return if (selected != null) {
            val (candidate, verdict, runs) = selected
            val reason = if (verdict == PairedVerdict.IMPROVED) ShadowReason.RECHECK_GAIN else ShadowReason.RECHECK_REGRESSION
            MemoryShadow(if (runs >= 2) KnowledgeLevel.L3 else KnowledgeLevel.L2, reason, candidate, runs)
        } else {
            val known = db.rawQuery(
                "SELECT 1 FROM paired_knowledge WHERE scope=? AND run_id<>? LIMIT 1", arrayOf(scope, report.id), signal,
            ).use { it.moveToFirst() }
            if (known) MemoryShadow(KnowledgeLevel.L1, ShadowReason.REVALIDATE)
            else {
                val hypothesis = report.hypothesisContext(control, profile)?.let { context ->
                    db.rawQuery("""SELECT data FROM paired_knowledge
                        WHERE run_id<>? AND captured_at BETWEEN ? AND ? AND verdict='IMPROVED'
                        ORDER BY captured_at DESC, id LIMIT 20""",
                        arrayOf(report.id, (now - SHADOW_MAX_AGE_MS).toString(), now.toString()), signal).use { rows ->
                        var found: String? = null
                        while (found == null && rows.moveToNext()) {
                            val record = gson.fromJson(rows.getString(0), PairedKnowledge::class.java)
                            if (record.hypothesisScope == context.scope && record.networkIdentity != null &&
                                record.networkIdentity != context.network && record.assessedLook == ConfirmationLook.FINAL) {
                                found = record.candidateKey
                            }
                        }
                        found
                    }
                }
                if (hypothesis != null) MemoryShadow(KnowledgeLevel.L1, ShadowReason.CROSS_NETWORK_HYPOTHESIS, hypothesis)
                else MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_MATCHED_EVIDENCE)
            }
        }
    }

    private class ReusedEvidence : RuntimeException()

    suspend fun recordBenchmarkFixture(row: ResearchMeasurement, report: ResearchReport, sequence: Int, epoch: String): MemoryWriteResult {
        check(benchmarkOnly) { "Fixture evidence requires the benchmark database" }
        return insertObservation(row, report, sequence, epoch)
    }

    private suspend fun insertObservation(row: ResearchMeasurement, report: ResearchReport, sequence: Int, epoch: String,
                                          proof: ResearchRouteReceipt? = null) = useDatabase { db ->
        if (source(db) != epoch) return@useDatabase MemoryWriteResult.STALE_EPOCH
        val record = strategyKnowledge(row, report, epoch, sequence, System.currentTimeMillis())
            ?: return@useDatabase MemoryWriteResult.SERIES_INELIGIBLE
        val values = values(record, imported = false).apply {
            proof?.let {
                put("build_code", it.origin.buildCode)
                put("build_commit", it.origin.commit)
                put("route_context", it.origin.contextId)
                put("route_evidence", it.evidenceId)
            }
        }
        if (db.insertWithOnConflict("observations", null, values, SQLiteDatabase.CONFLICT_IGNORE) >= 0)
            MemoryWriteResult.RECORDED else MemoryWriteResult.DUPLICATE
    }

    private fun source(db: SQLiteDatabase): String = source(db, null)

    private fun source(db: SQLiteDatabase, signal: CancellationSignal?): String =
        db.rawQuery("SELECT source FROM memory_identity LIMIT 1", null, signal).use {
            if (it.moveToFirst()) it.getString(0) else error("Missing memory source")
        }

    suspend fun summary(): MemorySummary = useDatabase(::summarize)

    fun readExistingEvidenceSummary(): MemoryEvidenceSummary? = synchronized(lock) {
        if (!file.isFile) return@synchronized null
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val summary = summarizeEvidence(db)
            // Read only: never create or migrate a database just to export diagnostics.
            summary.copy(databaseSchema = db.version,
                localHypotheses = if (db.version in 4..SCHEMA) summarizeLocal(db) else null)
        }
    }

    suspend fun evidenceSummary(): MemoryEvidenceSummary = useDatabase(::summarizeEvidence)

    private fun summarizeEvidence(db: SQLiteDatabase): MemoryEvidenceSummary {
        val totals = summarize(db)
        val verified = if (db.version < 2) 0 else db.rawQuery(
            "SELECT count(*) FROM observations WHERE imported = 0 AND route_evidence IS NOT NULL", null,
        ).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getInt(0)
        }
        val attributed = if (verified == 0) emptyList() else db.rawQuery(
            """SELECT build_code, build_commit, route_context, count(*) FROM observations
                WHERE imported = 0 AND route_evidence IS NOT NULL GROUP BY build_code, build_commit, route_context
                ORDER BY count(*) DESC, build_code DESC, build_commit, route_context LIMIT 50""", null,
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) add(MemoryEvidenceGroup(rows.getInt(0), rows.getString(1), rows.getString(2), rows.getInt(3)))
            }
        }
        return MemoryEvidenceSummary(totals, verified, totals.observations - totals.imported - verified, attributed,
            verified - attributed.sumOf(MemoryEvidenceGroup::observations))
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
            db.delete("paired_claims", null, null)
            db.delete("paired_knowledge", null, null)
            db.delete("local_hypotheses", null, null)
            db.delete("local_ingestion", null, null)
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
        private const val SCHEMA = 4
        private const val SHADOW_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        private val lock = Any()

        fun benchmark(context: Context, file: File): AdaptiveMemoryStore {
            val store = AdaptiveMemoryStore(context, file, benchmarkOnly = true)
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

    private class MemoryDatabase(context: Context, path: String) : SQLiteOpenHelper(context, path, null, SCHEMA) {
        override fun onCreate(db: SQLiteDatabase) {
            val fields = """id TEXT NOT NULL, source TEXT NOT NULL, strategy TEXT NOT NULL, context TEXT NOT NULL,
                imported INTEGER NOT NULL, data TEXT NOT NULL, build_code INTEGER, build_commit TEXT,
                route_context TEXT, route_evidence TEXT, PRIMARY KEY (id, source)"""
            db.execSQL("CREATE TABLE observations ($fields)")
            db.execSQL("CREATE TABLE snapshot_observations ($fields)")
            db.execSQL("CREATE TABLE memory_identity (source TEXT NOT NULL)")
            db.execSQL("CREATE TABLE memory_snapshot (exists_flag INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE import_log (package_id TEXT NOT NULL, time INTEGER NOT NULL, added INTEGER NOT NULL)")
            db.insertOrThrow("memory_identity", null, ContentValues().apply { put("source", UUID.randomUUID().toString()) })
            createPairedTables(db)
            createLocalTables(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            check(oldVersion in 1 until SCHEMA && newVersion == SCHEMA)
            if (oldVersion < 2) {
                for (table in listOf("observations", "snapshot_observations")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN build_code INTEGER")
                    db.execSQL("ALTER TABLE $table ADD COLUMN build_commit TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN route_context TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN route_evidence TEXT")
                }
            }
            if (oldVersion < 3) createPairedTables(db)
            if (oldVersion < 4) createLocalTables(db)
        }

        private fun createLocalTables(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE local_hypotheses (id TEXT PRIMARY KEY NOT NULL, run_id TEXT NOT NULL,
                scope TEXT NOT NULL, candidate_key TEXT NOT NULL, level INTEGER NOT NULL CHECK(level IN (1,2)),
                positive INTEGER NOT NULL, verdict TEXT NOT NULL, captured_at INTEGER NOT NULL, data TEXT NOT NULL)""")
            db.execSQL("CREATE INDEX local_hypotheses_scope ON local_hypotheses(scope, captured_at)")
            db.execSQL("CREATE TABLE local_ingestion (run_id TEXT PRIMARY KEY NOT NULL, next_sequence INTEGER NOT NULL)")
        }

        private fun createPairedTables(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE paired_knowledge (id TEXT PRIMARY KEY NOT NULL, run_id TEXT NOT NULL, scope TEXT NOT NULL,
                candidate_key TEXT NOT NULL, captured_at INTEGER NOT NULL, verdict TEXT NOT NULL, data TEXT NOT NULL)""")
            db.execSQL("CREATE INDEX paired_knowledge_scope ON paired_knowledge (scope, captured_at)")
            db.execSQL("CREATE TABLE paired_claims (id TEXT PRIMARY KEY NOT NULL)")
        }
    }

}
