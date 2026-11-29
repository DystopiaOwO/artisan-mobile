package uk.dystopiaowo.artisanmobile.recording

import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastJournalRepository
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSaveResult
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** Accessed only on the runtime's serial journal executor. */
internal class PendingJournalWrites(
    private val journal: RoastJournalRepository,
    val sessionId: String,
    initialSampleCount: Int,
) {
    private sealed interface Write {
        data class Sample(
            val ordinal: Int,
            val sample: RoastSessionSample,
            val debug: RoastSampleDebugSnapshot,
            var uncertain: Boolean = false,
        ) : Write

        data class Event(val event: RoastEvent) : Write
    }

    private val pending = ArrayDeque<Write>()
    private var nextOrdinal = initialSampleCount
    private var finishAttempted = false
    private var finishConfirmed = false
    private var finishSnapshot: RoastSessionSnapshot? = null
    private var finishEvents: List<RoastEvent>? = null
    val hasPending: Boolean get() = pending.isNotEmpty()

    fun append(sample: RoastSessionSample, debug: RoastSampleDebugSnapshot): RoastSessionSaveResult {
        pending.addLast(Write.Sample(nextOrdinal++, sample, debug))
        return flush()
    }

    fun upsert(event: RoastEvent): RoastSessionSaveResult {
        pending.addLast(Write.Event(event))
        return flush()
    }

    /** Drop must succeed before stopping; keep it outside automatic retries on failure. */
    fun writeDrop(event: RoastEvent): RoastSessionSaveResult {
        val flushed = flush()
        if (!flushed.saved) return flushed
        return attempt { journal.upsertEvent(sessionId, event) }
    }

    fun flush(): RoastSessionSaveResult {
        while (pending.isNotEmpty()) {
            val write = pending.first()
            val result = when (write) {
                is Write.Sample -> appendSample(write)
                is Write.Event -> attempt { journal.upsertEvent(sessionId, write.event) }
            }
            if (!result.saved) return result
            pending.removeFirst()
        }
        return success()
    }

    fun finish(snapshot: RoastSessionSnapshot, events: List<RoastEvent>): RoastSessionSaveResult {
        val flushed = flush()
        if (!flushed.saved) return flushed
        if (finishAttempted && (finishSnapshot != snapshot || finishEvents != events)) {
            return failure("完成保存重試的烘焙資料與前次不一致")
        }
        if (finishConfirmed) return success()
        if (finishAttempted) {
            val saved = try {
                journal.load(sessionId) ?: return failure("無法讀取待完成的烘焙紀錄")
            } catch (error: Exception) {
                return failure(error.message ?: error.javaClass.simpleName)
            }
            if (saved.snapshot.status == RoastSessionStatus.STOPPED) {
                if (saved.snapshot != snapshot || saved.events.sortedBy { it.id } != events.sortedBy { it.id }) {
                    return failure("已完成的烘焙紀錄與待保存資料不一致")
                }
                finishConfirmed = true
                return success()
            }
        }
        finishAttempted = true
        finishSnapshot = snapshot
        finishEvents = events.toList()
        val result = attempt { journal.finish(sessionId, snapshot, events) }
        finishConfirmed = result.saved
        return result
    }

    private fun appendSample(write: Write.Sample): RoastSessionSaveResult {
        if (write.uncertain) {
            // A failure may be reported after a transaction committed. Check the exact
            // ordinal and contents before retrying so that sample cannot be duplicated.
            val saved = try {
                journal.load(sessionId) ?: return failure("無法讀取待重試的烘焙紀錄")
            } catch (error: Exception) {
                return failure(error.message ?: error.javaClass.simpleName)
            }
            val samples = saved.snapshot.samples
            if (samples.size == write.ordinal + 1 && samples[write.ordinal] == write.sample &&
                saved.sampleDebug[write.ordinal] == write.debug
            ) return success()
            if (samples.size != write.ordinal) {
                return failure("待補寫樣本與本機紀錄不一致：序號 ${write.ordinal}，已有 ${samples.size} 筆")
            }
        }
        val result = attempt { journal.appendSample(sessionId, write.sample, write.debug) }
        if (!result.saved) write.uncertain = true
        return result
    }

    private fun attempt(operation: () -> RoastSessionSaveResult): RoastSessionSaveResult = try {
        operation()
    } catch (error: Exception) {
        failure(error.message ?: error.javaClass.simpleName)
    }

    private fun success() = RoastSessionSaveResult(sessionId, saved = true)
    private fun failure(message: String) = RoastSessionSaveResult(sessionId, saved = false, errorMessage = message)
}
