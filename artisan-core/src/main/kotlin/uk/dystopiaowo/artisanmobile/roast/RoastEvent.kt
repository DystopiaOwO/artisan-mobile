package uk.dystopiaowo.artisanmobile.roast

/**
 * Stable event identity plus a UI-facing default label. Built-in event types
 * are singletons; custom types use a namespaced id and may occur repeatedly.
 */
data class RoastEventType(
    val id: String,
    val displayName: String,
    val allowsMultiple: Boolean,
) {
    init {
        require(id.isNotBlank()) { "event type id must not be blank" }
        require(displayName.isNotBlank()) { "event type displayName must not be blank" }
    }
}

object RoastEventTypes {
    @JvmField
    val CHARGE = RoastEventType("charge", "投豆", allowsMultiple = false)

    @JvmField
    val TURNING_POINT = RoastEventType("turning_point", "轉折點", allowsMultiple = false)

    @JvmField
    val DRY_END = RoastEventType("dry_end", "乾燥結束", allowsMultiple = false)

    @JvmField
    val FIRST_CRACK_START = RoastEventType("first_crack_start", "一爆開始", allowsMultiple = false)

    @JvmField
    val FIRST_CRACK_END = RoastEventType("first_crack_end", "一爆結束", allowsMultiple = false)

    @JvmField
    val SECOND_CRACK_START = RoastEventType("second_crack_start", "二爆開始", allowsMultiple = false)

    @JvmField
    val SECOND_CRACK_END = RoastEventType("second_crack_end", "二爆結束", allowsMultiple = false)

    @JvmField
    val DROP = RoastEventType("drop", "出豆", allowsMultiple = false)

    @JvmField
    val BUILT_IN = listOf(
        CHARGE,
        TURNING_POINT,
        DRY_END,
        FIRST_CRACK_START,
        FIRST_CRACK_END,
        SECOND_CRACK_START,
        SECOND_CRACK_END,
        DROP,
    )

    @JvmStatic
    fun custom(id: String, displayName: String): RoastEventType {
        require(id.isNotBlank()) { "custom event type id must not be blank" }
        return RoastEventType("custom:$id", displayName, allowsMultiple = true)
    }
}

data class RoastEventTemperatureSnapshot(
    val values: Map<String, Double>,
) {
    init {
        values.forEach { (channelId, value) ->
            require(channelId.isNotBlank()) { "temperature channel id must not be blank" }
            require(value.isFinite()) { "temperature snapshot values must be finite" }
        }
    }
}

data class RoastEvent(
    val id: String,
    val type: RoastEventType,
    val timestampMillis: Long,
    val elapsedMillis: Long,
    val temperatureSnapshot: RoastEventTemperatureSnapshot? = null,
    val note: String? = null,
) {
    init {
        require(id.isNotBlank()) { "event id must not be blank" }
        require(elapsedMillis >= 0) { "event elapsedMillis must not be negative" }
        require(note == null || note.isNotBlank()) { "event note must not be blank" }
    }
}

fun interface RoastEventObserver {
    fun onEventsChanged(events: List<RoastEvent>)
}

/**
 * In-memory event timeline for one active session. Persistence remains outside
 * this class; ART-20 adds explicit recovery so persisted RUNNING sessions can
 * reconstruct the event timeline without bypassing event invariants.
 */
class RoastEventStore {
    private val lock = Any()
    private var current: List<RoastEvent> = emptyList()
    private val observers = linkedSetOf<RoastEventObserver>()
    private var nextEventNumber = 1L
    private val canonicalBuiltInTypes = RoastEventTypes.BUILT_IN.associateBy { it.id }

    fun snapshot(): List<RoastEvent> = synchronized(lock) { current }

    /** Restore an already-validated persisted event timeline before interaction resumes. */
    fun restore(events: List<RoastEvent>) {
        val callbacks: List<RoastEventObserver>
        val changed: List<RoastEvent>
        synchronized(lock) {
            check(current.isEmpty()) { "events can only restore into an empty store" }
            require(events.map { it.id }.distinct().size == events.size) {
                "restored event ids must be unique"
            }
            events.forEach { event ->
                val canonical = canonicalBuiltInTypes[event.type.id]
                require(
                    canonical == null ||
                        (event.type.id == canonical.id && event.type.allowsMultiple == canonical.allowsMultiple)
                ) { "restored built-in event type is invalid: ${event.type.id}" }
                require(canonical != null || event.type.id.startsWith("custom:")) {
                    "restored event type is unsupported: ${event.type.id}"
                }
            }
            current = sortEvents(events.toList())
            nextEventNumber = (events.mapNotNull { event ->
                event.id.removePrefix("event-").toLongOrNull()
            }.maxOrNull() ?: 0L) + 1L
            changed = current
            callbacks = observers.toList()
        }
        callbacks.forEach { it.onEventsChanged(changed) }
    }

    @JvmOverloads
    fun addEvent(
        session: RoastSessionSnapshot,
        type: RoastEventType,
        timestampMillis: Long,
        temperatureSnapshot: RoastEventTemperatureSnapshot? = null,
        note: String? = null,
    ): RoastEvent {
        val elapsedMillis = requireRunningAndCalculateElapsed(session, timestampMillis)
        val callbacks: List<RoastEventObserver>
        val changed: List<RoastEvent>
        val event: RoastEvent
        synchronized(lock) {
            requireCanAdd(type)
            event = RoastEvent(
                id = "event-${nextEventNumber++}",
                type = type,
                timestampMillis = timestampMillis,
                elapsedMillis = elapsedMillis,
                temperatureSnapshot = temperatureSnapshot,
                note = note,
            )
            current = sortEvents(current + event)
            changed = current
            callbacks = observers.toList()
        }
        callbacks.forEach { it.onEventsChanged(changed) }
        return event
    }

    @JvmOverloads
    fun updateEvent(
        session: RoastSessionSnapshot,
        eventId: String,
        type: RoastEventType,
        timestampMillis: Long,
        temperatureSnapshot: RoastEventTemperatureSnapshot? = null,
        note: String? = null,
    ): RoastEvent {
        val elapsedMillis = requireRunningAndCalculateElapsed(session, timestampMillis)
        val callbacks: List<RoastEventObserver>
        val changed: List<RoastEvent>
        val updated: RoastEvent
        synchronized(lock) {
            val existing = current.firstOrNull { it.id == eventId }
                ?: throw NoSuchElementException("event not found: $eventId")
            requireCanAdd(type, excludingEventId = eventId)
            updated = existing.copy(
                type = type,
                timestampMillis = timestampMillis,
                elapsedMillis = elapsedMillis,
                temperatureSnapshot = temperatureSnapshot,
                note = note,
            )
            current = sortEvents(current.map { if (it.id == eventId) updated else it })
            changed = current
            callbacks = observers.toList()
        }
        callbacks.forEach { it.onEventsChanged(changed) }
        return updated
    }

    fun deleteEvent(session: RoastSessionSnapshot, eventId: String): Boolean {
        requireRunning(session)
        val callbacks: List<RoastEventObserver>
        val changed: List<RoastEvent>
        val deleted: Boolean
        synchronized(lock) {
            deleted = current.any { it.id == eventId }
            if (!deleted) return false
            current = current.filterNot { it.id == eventId }
            changed = current
            callbacks = observers.toList()
        }
        callbacks.forEach { it.onEventsChanged(changed) }
        return true
    }

    fun observe(observer: RoastEventObserver): AutoCloseable {
        val initial: List<RoastEvent>
        synchronized(lock) {
            observers += observer
            initial = current
        }
        observer.onEventsChanged(initial)
        return AutoCloseable {
            synchronized(lock) { observers -= observer }
        }
    }

    private fun requireCanAdd(type: RoastEventType, excludingEventId: String? = null) {
        val canonicalBuiltInType = canonicalBuiltInTypes[type.id]
        if (canonicalBuiltInType != null) {
            require(type === canonicalBuiltInType) {
                "built-in event type must use its canonical instance: ${type.id}"
            }
        } else {
            require(type.id.startsWith("custom:") && type.allowsMultiple) {
                "event type must be a built-in type or a custom type"
            }
        }

        val allowsMultiple = canonicalBuiltInType?.allowsMultiple ?: true
        require(allowsMultiple || current.none {
            it.type.id == type.id && it.id != excludingEventId
        }) {
            "event type already exists: ${type.id}"
        }
    }

    private fun requireRunningAndCalculateElapsed(
        session: RoastSessionSnapshot,
        timestampMillis: Long,
    ): Long {
        requireRunning(session)
        val startTimeMillis = requireNotNull(session.startTimeMillis)
        require(timestampMillis >= startTimeMillis) {
            "event timestamp must not precede session start"
        }
        return timestampMillis - startTimeMillis
    }

    private fun requireRunning(session: RoastSessionSnapshot) {
        check(session.status == RoastSessionStatus.RUNNING) {
            "roast events can only change while the session is RUNNING"
        }
    }

    private fun sortEvents(events: List<RoastEvent>): List<RoastEvent> = events.sortedWith(
        compareBy<RoastEvent> { it.elapsedMillis }.thenBy { it.id }
    )
}
