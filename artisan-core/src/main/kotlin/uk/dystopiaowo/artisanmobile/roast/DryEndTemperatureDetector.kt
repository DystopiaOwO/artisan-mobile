package uk.dystopiaowo.artisanmobile.roast

/**
 * Shared detector for the yellowing / dry-end milestone (`DRY_END`) once a roast has charged
 * and before first crack or drop occurs.
 */
class DryEndTemperatureDetector @JvmOverloads constructor(
    private val beanTemperatureChannelId: String,
    private val thresholdCelsius: Double = DEFAULT_THRESHOLD_CELSIUS,
) {
    init {
        require(beanTemperatureChannelId.isNotBlank()) { "beanTemperatureChannelId must not be blank" }
        require(thresholdCelsius.isFinite() && thresholdCelsius > 0.0) {
            "thresholdCelsius must be finite and greater than zero"
        }
    }

    /**
     * Returns true when [sample] reaches [thresholdCelsius] on [beanTemperatureChannelId] and
     * [events] is eligible for recording [RoastEventTypes.DRY_END].
     */
    fun shouldRecordDryEnd(
        sample: RoastSessionSample,
        events: List<RoastEvent>,
    ): Boolean {
        val hasCharge = events.any { it.type.id == RoastEventTypes.CHARGE.id }
        if (!hasCharge) return false
        val alreadyEndedOrBlocked = events.any { event ->
            event.type.id == RoastEventTypes.DRY_END.id ||
                event.type.id == RoastEventTypes.FIRST_CRACK_START.id ||
                event.type.id == RoastEventTypes.DROP.id
        }
        if (alreadyEndedOrBlocked) return false

        val temperature = sample.readings
            .firstOrNull { it.channelId == beanTemperatureChannelId && it.error == null }
            ?.value
            ?.takeIf { it.isFinite() }
            ?: return false

        return temperature >= thresholdCelsius
    }

    companion object {
        const val DEFAULT_THRESHOLD_CELSIUS = 150.0
    }
}
