package uk.dystopiaowo.artisanmobile

import uk.dystopiaowo.artisanmobile.roast.RoastCompletionRetryState
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventStore
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastJournalRepository
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSaveResult
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

internal sealed interface RoastFinishState {
    data object Saving : RoastFinishState
    data class Failed(val message: String) : RoastFinishState
    data class Completed(val session: RoastPersistedSession) : RoastFinishState
}

/** Runs event creation and session transitions on the UI thread, and journal I/O in the background. */
internal class RoastFinishCoordinator(
    private val session: RoastSession,
    private val events: RoastEventStore,
    private val repository: RoastJournalRepository,
    private val retryState: RoastCompletionRetryState,
    private val executeInBackground: (() -> Unit) -> Unit,
    private val executeOnMain: (() -> Unit) -> Unit,
    private val writeDrop: (String, RoastEvent) -> RoastSessionSaveResult = repository::upsertEvent,
    private val finishJournal: (String, RoastSessionSnapshot, List<RoastEvent>) -> RoastSessionSaveResult = repository::finish,
    private val onSessionStopped: () -> Unit = {},
) {
    fun finish(
        timestampMillis: Long,
        temperatureSnapshot: RoastEventTemperatureSnapshot?,
        onEventsChanged: (List<RoastEvent>) -> Unit,
        onStateChanged: (RoastFinishState) -> Unit,
    ) {
        val current = retryState.snapshotForAttempt(session.snapshot()) ?: return
        val sessionId = current.sessionId ?: return

        if (current.status == RoastSessionStatus.STOPPED) {
            onStateChanged(RoastFinishState.Saving)
            saveCompletion(sessionId, current, events.snapshot(), retryState.isPending, onStateChanged)
            return
        }

        val drop = try {
            events.snapshot().firstOrNull { it.type.id == RoastEventTypes.DROP.id }
                ?: events.addEvent(current, RoastEventTypes.DROP, timestampMillis, temperatureSnapshot)
        } catch (error: Exception) {
            onStateChanged(RoastFinishState.Failed("無法記錄出豆：${error.message ?: "未知錯誤"}；請重試"))
            return
        }
        onEventsChanged(events.snapshot())
        onStateChanged(RoastFinishState.Saving)

        executeInBackground {
            val error = try {
                val result = writeDrop(sessionId, drop)
                if (result.saved) null else result.errorMessage
            } catch (exception: Exception) {
                exception.message ?: "未知錯誤"
            }
            executeOnMain {
                if (error != null) {
                    onStateChanged(RoastFinishState.Failed("出豆事件保存失敗：$error；請重試"))
                } else {
                    val stopped = session.stop()
                    onSessionStopped()
                    saveCompletion(sessionId, stopped, events.snapshot(), false, onStateChanged)
                }
            }
        }
    }

    private fun saveCompletion(
        sessionId: String,
        stopped: RoastSessionSnapshot,
        expectedEvents: List<RoastEvent>,
        retrying: Boolean,
        onStateChanged: (RoastFinishState) -> Unit,
    ) {
        executeInBackground {
            var failure: String? = null
            val reloaded = try {
                // A previous finish may have committed even when its subsequent load failed.
                val existing = if (retrying) {
                    requireNotNull(repository.load(sessionId)) { "無法重新讀取" }
                } else {
                    null
                }
                require(existing == null || existing.sessionId == sessionId) { "讀取到不同的烘焙紀錄" }
                if (existing?.snapshot?.status == RoastSessionStatus.STOPPED) {
                    verifyCompleted(existing, stopped, expectedEvents)
                } else {
                    val result = finishJournal(sessionId, stopped, expectedEvents)
                    if (!result.saved) {
                        failure = result.errorMessage
                        null
                    } else {
                        val saved = requireNotNull(repository.load(sessionId)) { "無法重新讀取" }
                        verifyCompleted(saved, stopped, expectedEvents)
                    }
                }
            } catch (error: Exception) {
                failure = error.message ?: "未知錯誤"
                null
            }
            executeOnMain {
                if (reloaded == null) {
                    retryState.markFailed(stopped)
                    onStateChanged(RoastFinishState.Failed("完成保存失敗：${failure ?: "無法重新讀取"}；請重試保存"))
                } else {
                    retryState.markCompleted()
                    onStateChanged(RoastFinishState.Completed(reloaded))
                }
            }
        }
    }

    private fun verifyCompleted(
        saved: RoastPersistedSession,
        stopped: RoastSessionSnapshot,
        expectedEvents: List<RoastEvent>,
    ): RoastPersistedSession {
        require(saved.sessionId == stopped.sessionId && saved.snapshot == stopped && saved.events == expectedEvents) {
            "已保存紀錄與本次烘焙內容不一致"
        }
        return saved
    }
}
