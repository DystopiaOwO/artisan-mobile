package uk.dystopiaowo.artisanmobile.roast

data class RoastProfileMetadata(
    val profileId: String,
    val profileVersion: String,
) {
    init {
        require(profileId.isNotBlank()) { "profileId must not be blank" }
        require(profileVersion.isNotBlank()) { "profileVersion must not be blank" }
    }
}

data class RoastChannelReading @JvmOverloads constructor(
    val channelId: String,
    val value: Double?,
    val unit: String?,
    val error: String? = null,
    /** Raw register value received from the device before profile scaling. */
    val rawValue: Int? = null,
) {
    init {
        require(channelId.isNotBlank()) { "channelId must not be blank" }
        require(value == null || value.isFinite()) { "value must be finite when present" }
    }
}

data class RoastSample(
    val timestampMillis: Long,
    val readings: List<RoastChannelReading>,
)

data class RoastSessionSample(
    val timestampMillis: Long,
    val elapsedMillis: Long,
    val readings: List<RoastChannelReading>,
)

enum class RoastSessionStatus {
    IDLE,
    RUNNING,
    STOPPED,
}

data class RoastSessionSnapshot @JvmOverloads constructor(
    val status: RoastSessionStatus,
    val profile: RoastProfileMetadata? = null,
    val startTimeMillis: Long? = null,
    val endTimeMillis: Long? = null,
    val elapsedMillis: Long = 0,
    val samples: List<RoastSessionSample> = emptyList(),
    val sessionId: String? = null,
    val beanName: String? = null,
) {
    init {
        require(sessionId == null || sessionId.isNotBlank()) { "sessionId must not be blank" }
        require(beanName == null || beanName.isNotBlank()) { "beanName must not be blank" }
    }

    val latestSample: RoastSessionSample?
        get() = samples.lastOrNull()
}

fun interface RoastSessionObserver {
    fun onStateChanged(snapshot: RoastSessionSnapshot)
}

fun interface RoastTimeSource {
    fun now(): Long
}

/**
 * In-memory, one-shot roast session state machine.
 *
 * ART-20 adds stable session identity / bean metadata and an explicit restore
 * operation for a RUNNING snapshot persisted by the live journal repository.
 * The one-shot lifecycle remains unchanged: one RoastSession instance still
 * transitions IDLE -> RUNNING -> STOPPED only once.
 */
class RoastSession @JvmOverloads constructor(
    private val timeSource: RoastTimeSource = RoastTimeSource { System.currentTimeMillis() },
) {
    private val lock = Any()
    private var current = RoastSessionSnapshot(status = RoastSessionStatus.IDLE)
    private val observers = linkedSetOf<RoastSessionObserver>()

    fun snapshot(): RoastSessionSnapshot = synchronized(lock) { current }

    @JvmOverloads
    fun start(
        profile: RoastProfileMetadata,
        startTimeMillis: Long = timeSource.now(),
        sessionId: String? = null,
        beanName: String? = null,
    ): RoastSessionSnapshot {
        return transition { previous ->
            check(previous.status == RoastSessionStatus.IDLE) {
                "A roast session can only start from IDLE"
            }
            RoastSessionSnapshot(
                status = RoastSessionStatus.RUNNING,
                profile = profile,
                startTimeMillis = startTimeMillis,
                sessionId = sessionId,
                beanName = beanName,
            )
        }
    }

    /**
     * Restore one persisted RUNNING session after process death.
     *
     * Recovery is a domain operation rather than storage/UI mutating internal
     * fields. A restored session must contain the same invariants as a live one.
     */
    fun restore(snapshot: RoastSessionSnapshot): RoastSessionSnapshot {
        require(snapshot.status == RoastSessionStatus.RUNNING) {
            "only a RUNNING session can be restored"
        }
        require(snapshot.profile != null) { "restored session must contain profile metadata" }
        require(snapshot.startTimeMillis != null) { "restored session must contain start time" }
        require(!snapshot.sessionId.isNullOrBlank()) { "restored session must contain sessionId" }
        require(!snapshot.beanName.isNullOrBlank()) { "restored session must contain beanName" }
        return transition { previous ->
            check(previous.status == RoastSessionStatus.IDLE) {
                "A persisted session can only restore into IDLE"
            }
            snapshot.copy(
                endTimeMillis = null,
                samples = snapshot.samples.toList(),
            )
        }
    }

    /** Ignore samples outside RUNNING while preserving the current state. */
    fun accept(sample: RoastSample): RoastSessionSnapshot {
        var next: RoastSessionSnapshot? = null
        var callbacks: List<RoastSessionObserver> = emptyList()
        synchronized(lock) {
            if (current.status != RoastSessionStatus.RUNNING) return current
            val startTime = requireNotNull(current.startTimeMillis)
            val elapsedMillis = (sample.timestampMillis - startTime).coerceAtLeast(0)
            val sessionSample = RoastSessionSample(
                timestampMillis = sample.timestampMillis,
                elapsedMillis = elapsedMillis,
                readings = sample.readings.toList(),
            )
            next = current.copy(
                elapsedMillis = maxOf(current.elapsedMillis, elapsedMillis),
                samples = current.samples + sessionSample,
            )
            current = requireNotNull(next)
            callbacks = observers.toList()
        }
        val result = requireNotNull(next)
        callbacks.forEach { it.onStateChanged(result) }
        return result
    }

    fun stop(endTimeMillis: Long = timeSource.now()): RoastSessionSnapshot {
        return transition { previous ->
            if (previous.status != RoastSessionStatus.RUNNING) return@transition previous
            val startTime = requireNotNull(previous.startTimeMillis)
            previous.copy(
                status = RoastSessionStatus.STOPPED,
                endTimeMillis = endTimeMillis,
                elapsedMillis = maxOf(
                    previous.elapsedMillis,
                    (endTimeMillis - startTime).coerceAtLeast(0),
                ),
            )
        }
    }

    fun observe(observer: RoastSessionObserver): AutoCloseable {
        val initial: RoastSessionSnapshot
        synchronized(lock) {
            observers += observer
            initial = current
        }
        observer.onStateChanged(initial)
        return AutoCloseable {
            synchronized(lock) { observers -= observer }
        }
    }

    private fun transition(
        reducer: (RoastSessionSnapshot) -> RoastSessionSnapshot,
    ): RoastSessionSnapshot {
        val next: RoastSessionSnapshot
        val callbacks: List<RoastSessionObserver>
        synchronized(lock) {
            next = reducer(current)
            current = next
            callbacks = observers.toList()
        }
        callbacks.forEach { it.onStateChanged(next) }
        return next
    }
}
