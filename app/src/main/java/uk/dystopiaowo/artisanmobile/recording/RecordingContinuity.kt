package uk.dystopiaowo.artisanmobile.recording

import uk.dystopiaowo.artisanmobile.roast.ChargeTemperatureDropDetector
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastSample
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** Records missing intervals as null readings as well as a diagnostic reason. */
internal class RecordingContinuity(
    private val session: RoastSession,
    private val channels: List<RoastSessionChannelSnapshot>,
    private val pollingIntervalMs: Long,
    private val append: (RoastSessionSample, RoastSampleDebugSnapshot) -> Unit,
    private val log: (String) -> Unit,
    private val hasCharge: () -> Boolean = { false },
    private val hasDrop: () -> Boolean = { false },
    private val onCharge: ((RoastSessionSample) -> Unit)? = null,
    private val onAcceptedSample: ((RoastSessionSample) -> Unit)? = null,
) {
    private var interruptionStart: Long? = null
    private var interruptionReason: String? = null
    private val chargeDetector = if (onCharge == null) null else {
        channels.firstOrNull { it.semanticRole == RoastChannelSemanticRole.BT }
            ?.channelId?.let(::ChargeTemperatureDropDetector)
    }

    val hasBeanTemperatureChannel: Boolean get() = chargeDetector != null
    fun chargeHighWatermark(): Double? = chargeDetector?.highWatermark()

    init {
        if (chargeDetector != null && !hasCharge() && !hasDrop()) {
            session.snapshot().samples.firstNotNullOfOrNull { chargeDetector.observe(it) }
                ?.let { onCharge?.invoke(it) }
        }
    }

    fun interrupt(timestampMillis: Long, reason: String) {
        val snapshot = session.snapshot()
        if (snapshot.status != RoastSessionStatus.RUNNING) return
        if (interruptionStart != null) {
            if (reason != interruptionReason) {
                interruptionReason = reason
                val message = "取樣仍中斷：$reason"
                log(message)
                val markerTime = maxOf(timestampMillis, (snapshot.latestSample?.timestampMillis ?: timestampMillis) + 1)
                acceptAndAppend(
                    RoastSample(markerTime, channels.map { RoastChannelReading(it.channelId, null, it.unit, message) }),
                    RoastSampleDebugSnapshot(error = message),
                )
            }
            return
        }
        val last = snapshot.latestSample?.timestampMillis ?: requireNotNull(snapshot.startTimeMillis)
        interruptionStart = last
        interruptionReason = reason
        val markerTime = maxOf(timestampMillis, last + 1)
        val message = "取樣中斷：$reason"
        log("$message；最後樣本時間=$last")
        acceptAndAppend(
            RoastSample(markerTime, channels.map { RoastChannelReading(it.channelId, null, it.unit, message) }),
            RoastSampleDebugSnapshot(error = message),
        )
    }

    fun record(sample: RoastSample, debug: RoastSampleDebugSnapshot) {
        val snapshot = session.snapshot()
        if (snapshot.status != RoastSessionStatus.RUNNING) return
        val last = snapshot.latestSample
        if (last != null && sample.timestampMillis <= last.timestampMillis) {
            log("略過時間未遞增的樣本：${sample.timestampMillis} <= ${last.timestampMillis}")
            return
        }
        if (last != null && interruptionStart == null &&
            sample.timestampMillis - last.timestampMillis > pollingIntervalMs * 3
        ) {
            val reason = "取樣間隔過長，原因未知"
            interrupt(last.timestampMillis + pollingIntervalMs, reason)
        }
        val errors = sample.readings.filter { it.error != null }
        if (errors.isNotEmpty()) {
            log("讀取失敗：" + errors.joinToString { "${it.channelId}: ${it.error}" })
        }
        if (sample.readings.any { it.error == null && it.value != null }) {
            interruptionStart?.let { start ->
                log("取樣恢復：缺口 ${sample.timestampMillis - start} ms；原因：$interruptionReason")
            }
            interruptionStart = null
            interruptionReason = null
        }
        acceptAndAppend(sample, debug)
    }

    private fun acceptAndAppend(sample: RoastSample, debug: RoastSampleDebugSnapshot) {
        val next = session.accept(sample)
        next.latestSample?.let { accepted ->
            append(accepted, debug)
            if (!hasCharge() && !hasDrop()) chargeDetector?.observe(accepted)?.let { onCharge?.invoke(it) }
            onAcceptedSample?.invoke(accepted)
        }
    }
}
