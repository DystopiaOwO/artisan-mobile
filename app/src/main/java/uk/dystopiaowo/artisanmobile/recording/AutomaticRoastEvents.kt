package uk.dystopiaowo.artisanmobile.recording

import uk.dystopiaowo.artisanmobile.roast.DryEndTemperatureDetector
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventType
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** Main-thread admission point for sample-driven events; manual events use their existing path. */
internal class AutomaticRoastEvents(
    private val sessionStatus: () -> RoastSessionStatus,
    private val events: () -> List<RoastEvent>,
    private val beanTemperatureChannelId: () -> String?,
    private val dryEndTemperature: () -> Double?,
    private val addEvent: (RoastEventType, RoastSessionSample) -> Unit,
) {
    fun chargeDetected(sample: RoastSessionSample) {
        addIfAllowed(RoastEventTypes.CHARGE, sample) { true }
    }

    fun sampleAccepted(sample: RoastSessionSample) {
        val threshold = dryEndTemperature()?.takeIf { it.isFinite() && it > 0.0 } ?: return
        val btChannel = beanTemperatureChannelId()?.takeIf { it.isNotBlank() } ?: return
        addIfAllowed(RoastEventTypes.DRY_END, sample) { current ->
            DryEndTemperatureDetector(btChannel, threshold).shouldRecordDryEnd(sample, current)
        }
    }

    private inline fun addIfAllowed(
        type: RoastEventType,
        sample: RoastSessionSample,
        eligible: (List<RoastEvent>) -> Boolean,
    ) {
        if (sessionStatus() != RoastSessionStatus.RUNNING) return
        val current = events()
        if (current.any { it.type.id == RoastEventTypes.DROP.id || it.type.id == type.id }) return
        if (eligible(current)) addEvent(type, sample)
    }
}
