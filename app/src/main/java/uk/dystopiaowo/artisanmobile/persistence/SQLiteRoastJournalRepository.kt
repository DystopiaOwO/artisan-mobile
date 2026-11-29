package uk.dystopiaowo.artisanmobile.persistence

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastDeviceSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastJournalRepository
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSaveResult
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/**
 * SQLite v2 implementation of ART-20's live journal contract.
 *
 * Room was evaluated, but this repository deliberately uses Android's platform
 * SQLiteOpenHelper for v1 so ART-20 does not add a KSP/compiler toolchain only
 * for persistence. The domain boundary is DAO-shaped and can be replaced by
 * Room later without changing UI/session code.
 */
class SQLiteRoastJournalRepository(context: Context) : RoastJournalRepository {
    private val helper = RoastDatabaseHelper(context.applicationContext)

    @Synchronized
    override fun begin(session: RoastPersistedSession): RoastSessionSaveResult = result(session.sessionId) {
        require(session.snapshot.status == RoastSessionStatus.RUNNING) { "begin requires RUNNING session" }
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val alreadyRunning = db.rawQuery(
                "SELECT session_id FROM roast_sessions WHERE status = ? LIMIT 1",
                arrayOf(RoastSessionStatus.RUNNING.name),
            ).use { it.moveToFirst() }
            check(!alreadyRunning) { "a RUNNING session already exists" }

            val now = System.currentTimeMillis()
            db.insertOrThrow("roast_sessions", null, ContentValues().apply {
                put("session_id", session.sessionId)
                put("status", RoastSessionStatus.RUNNING.name)
                put("bean_name", session.beanName)
                put("start_time_ms", requireNotNull(session.snapshot.startTimeMillis))
                putNull("end_time_ms")
                put("elapsed_ms", session.snapshot.elapsedMillis)
                put("profile_id", requireNotNull(session.snapshot.profile).profileId)
                put("profile_version", requireNotNull(session.snapshot.profile).profileVersion)
                putNullable("device_name", session.device.name)
                putNullable("device_address", session.device.address)
                put("created_at_ms", now)
                put("updated_at_ms", now)
            })
            db.insertOrThrow("profile_snapshots", null, ContentValues().apply {
                put("session_id", session.sessionId)
                put("profile_json", session.profileSnapshotJson)
            })
            session.channels.sortedBy { it.ordinal }.forEach { channel ->
                db.insertOrThrow("channel_metadata", null, ContentValues().apply {
                    put("session_id", session.sessionId)
                    put("channel_id", channel.channelId)
                    putNullable("unit", channel.unit)
                    put("semantic_role", channel.semanticRole.name)
                    put("is_primary", if (channel.primary) 1 else 0)
                    put("ordinal", channel.ordinal)
                })
            }
            session.snapshot.samples.forEachIndexed { index, sample ->
                insertSample(db, session.sessionId, index, sample, session.sampleDebug[index])
            }
            session.events.forEach { insertEvent(db, session.sessionId, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun appendSample(
        sessionId: String,
        sample: RoastSessionSample,
        debug: RoastSampleDebugSnapshot?,
    ): RoastSessionSaveResult = result(sessionId) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            requireRunning(db, sessionId)
            val ordinal = db.rawQuery(
                "SELECT COALESCE(MAX(ordinal), -1) + 1 FROM roast_samples WHERE session_id = ?",
                arrayOf(sessionId),
            ).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getInt(0)
            }
            insertSample(db, sessionId, ordinal, sample, debug)
            db.execSQL(
                "UPDATE roast_sessions SET elapsed_ms = MAX(elapsed_ms, ?), updated_at_ms = ? WHERE session_id = ?",
                arrayOf(sample.elapsedMillis, System.currentTimeMillis(), sessionId),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun upsertEvent(sessionId: String, event: RoastEvent): RoastSessionSaveResult = result(sessionId) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            requireRunning(db, sessionId)
            db.delete(
                "event_temperature_snapshots",
                "session_id = ? AND event_id = ?",
                arrayOf(sessionId, event.id),
            )
            db.delete("roast_events", "session_id = ? AND event_id = ?", arrayOf(sessionId, event.id))
            insertEvent(db, sessionId, event)
            db.update(
                "roast_sessions",
                ContentValues().apply { put("updated_at_ms", System.currentTimeMillis()) },
                "session_id = ?",
                arrayOf(sessionId),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun finish(
        sessionId: String,
        stoppedSnapshot: RoastSessionSnapshot,
        expectedEvents: List<RoastEvent>,
    ): RoastSessionSaveResult = result(sessionId) {
        require(stoppedSnapshot.status == RoastSessionStatus.STOPPED) { "finish requires STOPPED snapshot" }
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            requireRunning(db, sessionId)
            val persistedSampleCount = db.rawQuery(
                "SELECT COUNT(*) FROM roast_samples WHERE session_id = ?",
                arrayOf(sessionId),
            ).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getInt(0)
            }
            check(persistedSampleCount == stoppedSnapshot.samples.size) {
                "sample persistence incomplete: expected ${stoppedSnapshot.samples.size}, found $persistedSampleCount"
            }
            // The live event write is intentionally best-effort so it cannot
            // interrupt sampling. Reconcile the in-memory event timeline in
            // the same transaction before archiving the session, so a failed
            // event upsert can never disappear from the completed .alog.
            expectedEvents.forEach { event ->
                db.delete(
                    "event_temperature_snapshots",
                    "session_id = ? AND event_id = ?",
                    arrayOf(sessionId, event.id),
                )
                db.delete("roast_events", "session_id = ? AND event_id = ?", arrayOf(sessionId, event.id))
                insertEvent(db, sessionId, event)
            }
            val persistedEventIds = db.rawQuery(
                "SELECT event_id FROM roast_events WHERE session_id = ? ORDER BY event_id",
                arrayOf(sessionId),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }
            check(persistedEventIds.toSet() == expectedEvents.map { it.id }.toSet()) {
                "event persistence incomplete: expected ${expectedEvents.size}, found ${persistedEventIds.size}"
            }
            val count = db.update(
                "roast_sessions",
                ContentValues().apply {
                    put("status", RoastSessionStatus.STOPPED.name)
                    put("end_time_ms", requireNotNull(stoppedSnapshot.endTimeMillis))
                    put("elapsed_ms", stoppedSnapshot.elapsedMillis)
                    put("updated_at_ms", System.currentTimeMillis())
                },
                "session_id = ?",
                arrayOf(sessionId),
            )
            check(count == 1) { "session not found: $sessionId" }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun load(sessionId: String): RoastPersistedSession? = loadInternal(helper.readableDatabase, sessionId)

    @Synchronized
    override fun loadRunning(): RoastPersistedSession? {
        val db = helper.readableDatabase
        val id = db.rawQuery(
            "SELECT session_id FROM roast_sessions WHERE status = ? ORDER BY updated_at_ms DESC LIMIT 1",
            arrayOf(RoastSessionStatus.RUNNING.name),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        return id?.let { loadInternal(db, it) }
    }

    @Synchronized
    override fun listCompleted(): List<RoastPersistedSession> {
        val db = helper.readableDatabase
        val ids = db.rawQuery(
            "SELECT session_id FROM roast_sessions WHERE status = ? ORDER BY start_time_ms DESC",
            arrayOf(RoastSessionStatus.STOPPED.name),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
        return ids.mapNotNull { loadInternal(db, it) }
    }

    private fun insertSample(
        db: SQLiteDatabase,
        sessionId: String,
        ordinal: Int,
        sample: RoastSessionSample,
        debug: RoastSampleDebugSnapshot?,
    ) {
        val sampleId = db.insertOrThrow("roast_samples", null, ContentValues().apply {
            put("session_id", sessionId)
            put("ordinal", ordinal)
            put("timestamp_ms", sample.timestampMillis)
            put("elapsed_ms", sample.elapsedMillis)
            putNullable("tx_hex", debug?.txHex)
            putNullable("rx_hex", debug?.rxHex)
            putNullable("response_time_ms", debug?.responseTimeMs)
            val crcValid = debug?.crcValid
            if (crcValid == null) putNull("crc_valid") else put("crc_valid", if (crcValid) 1 else 0)
            putNullable("debug_error", debug?.error)
        })
        sample.readings.forEach { reading ->
            db.insertOrThrow("roast_readings", null, ContentValues().apply {
                put("sample_id", sampleId)
                put("channel_id", reading.channelId)
                if (reading.value == null) putNull("value") else put("value", reading.value)
                if (reading.rawValue == null) putNull("raw_value") else put("raw_value", reading.rawValue)
                putNullable("unit", reading.unit)
                putNullable("error", reading.error)
            })
        }
    }

    private fun insertEvent(db: SQLiteDatabase, sessionId: String, event: RoastEvent) {
        db.insertOrThrow("roast_events", null, ContentValues().apply {
            put("session_id", sessionId)
            put("event_id", event.id)
            put("type_id", event.type.id)
            put("display_name", event.type.displayName)
            put("allows_multiple", if (event.type.allowsMultiple) 1 else 0)
            put("timestamp_ms", event.timestampMillis)
            put("elapsed_ms", event.elapsedMillis)
            putNullable("note", event.note)
        })
        event.temperatureSnapshot?.values?.forEach { (channelId, value) ->
            db.insertOrThrow("event_temperature_snapshots", null, ContentValues().apply {
                put("session_id", sessionId)
                put("event_id", event.id)
                put("channel_id", channelId)
                put("value", value)
            })
        }
    }

    private fun loadInternal(db: SQLiteDatabase, sessionId: String): RoastPersistedSession? {
        val header = db.rawQuery(
            "SELECT status, bean_name, start_time_ms, end_time_ms, elapsed_ms, profile_id, profile_version, device_name, device_address FROM roast_sessions WHERE session_id = ?",
            arrayOf(sessionId),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            Header(
                status = RoastSessionStatus.valueOf(cursor.getString(0)),
                beanName = cursor.getString(1),
                startTimeMillis = cursor.getLong(2),
                endTimeMillis = cursor.nullableLong(3),
                elapsedMillis = cursor.getLong(4),
                profileId = cursor.getString(5),
                profileVersion = cursor.getString(6),
                deviceName = cursor.nullableString(7),
                deviceAddress = cursor.nullableString(8),
            )
        }
        val profileJson = db.rawQuery(
            "SELECT profile_json FROM profile_snapshots WHERE session_id = ?",
            arrayOf(sessionId),
        ).use { cursor ->
            check(cursor.moveToFirst()) { "missing profile snapshot for $sessionId" }
            cursor.getString(0)
        }
        val channels = db.rawQuery(
            "SELECT channel_id, unit, semantic_role, is_primary, ordinal FROM channel_metadata WHERE session_id = ? ORDER BY ordinal",
            arrayOf(sessionId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        RoastSessionChannelSnapshot(
                            channelId = cursor.getString(0),
                            unit = cursor.nullableString(1),
                            semanticRole = RoastChannelSemanticRole.valueOf(cursor.getString(2)),
                            primary = cursor.getInt(3) != 0,
                            ordinal = cursor.getInt(4),
                        )
                    )
                }
            }
        }
        val sampleRows = db.rawQuery(
            "SELECT id, ordinal, timestamp_ms, elapsed_ms, tx_hex, rx_hex, response_time_ms, crc_valid, debug_error FROM roast_samples WHERE session_id = ? ORDER BY ordinal",
            arrayOf(sessionId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        SampleRow(
                            id = cursor.getLong(0),
                            ordinal = cursor.getInt(1),
                            timestampMillis = cursor.getLong(2),
                            elapsedMillis = cursor.getLong(3),
                            debug = RoastSampleDebugSnapshot(
                                txHex = cursor.nullableString(4),
                                rxHex = cursor.nullableString(5),
                                responseTimeMs = cursor.nullableLong(6),
                                crcValid = cursor.nullableBoolean(7),
                                error = cursor.nullableString(8),
                            ),
                        )
                    )
                }
            }
        }
        val samples = sampleRows.map { row ->
            val readings = db.rawQuery(
                "SELECT channel_id, value, raw_value, unit, error FROM roast_readings WHERE sample_id = ? ORDER BY rowid",
                arrayOf(row.id.toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            RoastChannelReading(
                                channelId = cursor.getString(0),
                                value = cursor.nullableDouble(1),
                                rawValue = cursor.nullableInt(2),
                                unit = cursor.nullableString(3),
                                error = cursor.nullableString(4),
                            )
                        )
                    }
                }
            }
            RoastSessionSample(row.timestampMillis, row.elapsedMillis, readings)
        }
        val debug = sampleRows.associate { it.ordinal to it.debug }
        val events = db.rawQuery(
            "SELECT event_id, type_id, display_name, allows_multiple, timestamp_ms, elapsed_ms, note FROM roast_events WHERE session_id = ? ORDER BY elapsed_ms, event_id",
            arrayOf(sessionId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val eventId = cursor.getString(0)
                    val typeId = cursor.getString(1)
                    val displayName = cursor.getString(2)
                    val storedAllowsMultiple = cursor.getInt(3) != 0
                    val type = RoastEventTypes.BUILT_IN.firstOrNull { it.id == typeId }
                        ?: RoastEventTypes.custom(typeId.removePrefix("custom:"), displayName)
                    require(type.allowsMultiple == storedAllowsMultiple) {
                        "stored event multiplicity does not match canonical event: $typeId"
                    }
                    val temperatures = db.rawQuery(
                        "SELECT channel_id, value FROM event_temperature_snapshots WHERE session_id = ? AND event_id = ? ORDER BY channel_id",
                        arrayOf(sessionId, eventId),
                    ).use { temperatureCursor ->
                        buildMap {
                            while (temperatureCursor.moveToNext()) {
                                put(temperatureCursor.getString(0), temperatureCursor.getDouble(1))
                            }
                        }
                    }
                    add(
                        RoastEvent(
                            id = eventId,
                            type = type,
                            timestampMillis = cursor.getLong(4),
                            elapsedMillis = cursor.getLong(5),
                            temperatureSnapshot = temperatures.takeIf { it.isNotEmpty() }
                                ?.let(::RoastEventTemperatureSnapshot),
                            note = cursor.nullableString(6),
                        )
                    )
                }
            }
        }
        val snapshot = RoastSessionSnapshot(
            status = header.status,
            profile = RoastProfileMetadata(header.profileId, header.profileVersion),
            startTimeMillis = header.startTimeMillis,
            endTimeMillis = header.endTimeMillis,
            elapsedMillis = header.elapsedMillis,
            samples = samples,
            sessionId = sessionId,
            beanName = header.beanName,
        )
        return RoastPersistedSession(
            sessionId = sessionId,
            beanName = header.beanName,
            snapshot = snapshot,
            device = RoastDeviceSnapshot(header.deviceName, header.deviceAddress),
            profileSnapshotJson = profileJson,
            channels = channels,
            events = events,
            sampleDebug = debug,
        )
    }

    private fun requireRunning(db: SQLiteDatabase, sessionId: String) {
        val status = db.rawQuery(
            "SELECT status FROM roast_sessions WHERE session_id = ?",
            arrayOf(sessionId),
        ).use { cursor ->
            check(cursor.moveToFirst()) { "session not found: $sessionId" }
            cursor.getString(0)
        }
        check(status == RoastSessionStatus.RUNNING.name) { "session is not RUNNING: $sessionId" }
    }

    private inline fun result(sessionId: String, block: () -> Unit): RoastSessionSaveResult = try {
        block()
        RoastSessionSaveResult(sessionId, saved = true)
    } catch (error: Exception) {
        RoastSessionSaveResult(
            sessionId = sessionId,
            saved = false,
            errorMessage = error.message ?: error.javaClass.simpleName,
        )
    }

    private data class Header(
        val status: RoastSessionStatus,
        val beanName: String,
        val startTimeMillis: Long,
        val endTimeMillis: Long?,
        val elapsedMillis: Long,
        val profileId: String,
        val profileVersion: String,
        val deviceName: String?,
        val deviceAddress: String?,
    )

    private data class SampleRow(
        val id: Long,
        val ordinal: Int,
        val timestampMillis: Long,
        val elapsedMillis: Long,
        val debug: RoastSampleDebugSnapshot,
    )
}

private class RoastDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    null,
    DATABASE_VERSION,
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createSchemaV2(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        var version = oldVersion
        if (version < 1) {
            createSchemaV2(db)
            version = 2
        }
        if (version < 2) {
            db.execSQL("ALTER TABLE roast_readings ADD COLUMN raw_value INTEGER")
            version = 2
        }
        check(version == newVersion) {
            "No SQLite migration from version $oldVersion to $newVersion"
        }
    }

    private fun createSchemaV2(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS roast_sessions (
                session_id TEXT PRIMARY KEY NOT NULL,
                status TEXT NOT NULL,
                bean_name TEXT NOT NULL,
                start_time_ms INTEGER NOT NULL,
                end_time_ms INTEGER,
                elapsed_ms INTEGER NOT NULL,
                profile_id TEXT NOT NULL,
                profile_version TEXT NOT NULL,
                device_name TEXT,
                device_address TEXT,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profile_snapshots (
                session_id TEXT PRIMARY KEY NOT NULL REFERENCES roast_sessions(session_id) ON DELETE CASCADE,
                profile_json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS channel_metadata (
                session_id TEXT NOT NULL REFERENCES roast_sessions(session_id) ON DELETE CASCADE,
                channel_id TEXT NOT NULL,
                unit TEXT,
                semantic_role TEXT NOT NULL,
                is_primary INTEGER NOT NULL,
                ordinal INTEGER NOT NULL,
                PRIMARY KEY(session_id, channel_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS roast_samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id TEXT NOT NULL REFERENCES roast_sessions(session_id) ON DELETE CASCADE,
                ordinal INTEGER NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                elapsed_ms INTEGER NOT NULL,
                tx_hex TEXT,
                rx_hex TEXT,
                response_time_ms INTEGER,
                crc_valid INTEGER,
                debug_error TEXT,
                UNIQUE(session_id, ordinal)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS roast_readings (
                sample_id INTEGER NOT NULL REFERENCES roast_samples(id) ON DELETE CASCADE,
                channel_id TEXT NOT NULL,
                value REAL,
                raw_value INTEGER,
                unit TEXT,
                error TEXT,
                PRIMARY KEY(sample_id, channel_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS roast_events (
                session_id TEXT NOT NULL REFERENCES roast_sessions(session_id) ON DELETE CASCADE,
                event_id TEXT NOT NULL,
                type_id TEXT NOT NULL,
                display_name TEXT NOT NULL,
                allows_multiple INTEGER NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                elapsed_ms INTEGER NOT NULL,
                note TEXT,
                PRIMARY KEY(session_id, event_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS event_temperature_snapshots (
                session_id TEXT NOT NULL,
                event_id TEXT NOT NULL,
                channel_id TEXT NOT NULL,
                value REAL NOT NULL,
                PRIMARY KEY(session_id, event_id, channel_id),
                FOREIGN KEY(session_id, event_id) REFERENCES roast_events(session_id, event_id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_roast_sessions_status ON roast_sessions(status, updated_at_ms)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_roast_samples_session ON roast_samples(session_id, ordinal)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_roast_events_session ON roast_events(session_id, elapsed_ms)")
    }

    private companion object {
        const val DATABASE_NAME = "artisan-mobile.db"
        const val DATABASE_VERSION = 2
    }
}

private fun ContentValues.putNullable(key: String, value: String?) {
    if (value == null) putNull(key) else put(key, value)
}

private fun ContentValues.putNullable(key: String, value: Long?) {
    if (value == null) putNull(key) else put(key, value)
}

private fun Cursor.nullableString(index: Int): String? = if (isNull(index)) null else getString(index)
private fun Cursor.nullableLong(index: Int): Long? = if (isNull(index)) null else getLong(index)
private fun Cursor.nullableDouble(index: Int): Double? = if (isNull(index)) null else getDouble(index)
private fun Cursor.nullableInt(index: Int): Int? = if (isNull(index)) null else getInt(index)
private fun Cursor.nullableBoolean(index: Int): Boolean? = if (isNull(index)) null else getInt(index) != 0
