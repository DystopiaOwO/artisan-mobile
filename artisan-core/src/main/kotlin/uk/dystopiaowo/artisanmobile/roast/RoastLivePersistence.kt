package uk.dystopiaowo.artisanmobile.roast

/** Semantic role captured at Session start; null/OTHER never guesses BT/ET. */
enum class RoastChannelSemanticRole {
    ET,
    BT,
    OTHER,
}

data class RoastSessionChannelSnapshot(
    val channelId: String,
    val unit: String? = null,
    val semanticRole: RoastChannelSemanticRole = RoastChannelSemanticRole.OTHER,
    val primary: Boolean = false,
    val ordinal: Int = 0,
) {
    init {
        require(channelId.isNotBlank()) { "channelId must not be blank" }
        require(ordinal >= 0) { "channel ordinal must not be negative" }
    }
}

data class RoastDeviceSnapshot(
    val name: String?,
    val address: String?,
)

data class RoastSampleDebugSnapshot(
    val txHex: String? = null,
    val rxHex: String? = null,
    val responseTimeMs: Long? = null,
    val crcValid: Boolean? = null,
    val error: String? = null,
)

/**
 * ART-20 live/archive persistence model.
 *
 * This deliberately does not weaken ART-13 RoastSessionRecord's STOPPED-only
 * invariant. RUNNING persistence uses this journal model through the repository
 * boundary, then STOPPED sessions remain immutable archive data.
 */
data class RoastPersistedSession(
    val sessionId: String,
    val beanName: String,
    val snapshot: RoastSessionSnapshot,
    val device: RoastDeviceSnapshot,
    val profileSnapshotJson: String,
    val channels: List<RoastSessionChannelSnapshot>,
    val events: List<RoastEvent> = emptyList(),
    val sampleDebug: Map<Int, RoastSampleDebugSnapshot> = emptyMap(),
) {
    init {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        require(beanName.isNotBlank()) { "beanName must not be blank" }
        require(snapshot.status != RoastSessionStatus.IDLE) {
            "persisted session must be RUNNING or STOPPED"
        }
        require(snapshot.sessionId == null || snapshot.sessionId == sessionId) {
            "snapshot sessionId must match persisted sessionId"
        }
        require(snapshot.beanName == null || snapshot.beanName == beanName) {
            "snapshot beanName must match persisted beanName"
        }
        require(snapshot.profile != null) { "persisted session requires profile metadata" }
        require(snapshot.startTimeMillis != null) { "persisted session requires start time" }
        require(profileSnapshotJson.isNotBlank()) { "profile snapshot JSON must not be blank" }
        require(channels.map { it.channelId }.distinct().size == channels.size) {
            "persisted channel ids must be unique"
        }
        require(events.map { it.id }.distinct().size == events.size) {
            "persisted event ids must be unique"
        }
        if (snapshot.status == RoastSessionStatus.STOPPED) {
            require(snapshot.endTimeMillis != null) { "STOPPED session requires end time" }
        }
    }
}

/**
 * Repository contract for the durable RUNNING journal introduced by ART-20.
 * Android SQLite/Room implementations stay behind this interface; UI never
 * sees a database, cursor, DAO, table name, or SQL statement.
 */
interface RoastJournalRepository {
    fun begin(session: RoastPersistedSession): RoastSessionSaveResult

    fun appendSample(
        sessionId: String,
        sample: RoastSessionSample,
        debug: RoastSampleDebugSnapshot? = null,
    ): RoastSessionSaveResult

    fun upsertEvent(sessionId: String, event: RoastEvent): RoastSessionSaveResult

    fun finish(
        sessionId: String,
        stoppedSnapshot: RoastSessionSnapshot,
        expectedEvents: List<RoastEvent> = emptyList(),
    ): RoastSessionSaveResult

    fun load(sessionId: String): RoastPersistedSession?

    fun loadRunning(): RoastPersistedSession?

    fun listCompleted(): List<RoastPersistedSession>
}

/** Keeps a failed STOPPED snapshot available until SQLite completion succeeds. */
class RoastCompletionRetryState {
    private var pending: RoastSessionSnapshot? = null

    val isPending: Boolean
        get() = pending != null

    fun snapshotForAttempt(current: RoastSessionSnapshot): RoastSessionSnapshot? =
        pending ?: current.takeIf { it.status == RoastSessionStatus.STOPPED || it.status == RoastSessionStatus.RUNNING }

    fun markFailed(stopped: RoastSessionSnapshot) {
        require(stopped.status == RoastSessionStatus.STOPPED) { "failed completion must retain STOPPED snapshot" }
        require(!stopped.sessionId.isNullOrBlank()) { "failed completion must retain session id" }
        pending = stopped
    }

    fun markCompleted() {
        pending = null
    }
}
