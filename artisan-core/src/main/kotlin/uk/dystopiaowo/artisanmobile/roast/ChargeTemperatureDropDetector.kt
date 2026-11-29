package uk.dystopiaowo.artisanmobile.roast

/**
 * Detects a Charge event from a sustained drop in the mapped bean-temperature
 * channel. The returned sample is the first sample that crossed the threshold,
 * even though a later sample is required to confirm the drop.
 */
class ChargeTemperatureDropDetector @JvmOverloads constructor(
    private val beanTemperatureChannelId: String,
    private val dropThresholdCelsius: Double = DEFAULT_DROP_THRESHOLD_CELSIUS,
    private val requiredConsecutiveSamples: Int = DEFAULT_REQUIRED_CONSECUTIVE_SAMPLES,
) {
    private var highWatermarkCelsius: Double? = null
    private var firstCrossingSample: RoastSessionSample? = null
    private var consecutiveCrossingSamples = 0
    private var detected = false

    init {
        require(beanTemperatureChannelId.isNotBlank()) { "beanTemperatureChannelId must not be blank" }
        require(dropThresholdCelsius.isFinite() && dropThresholdCelsius > 0.0) {
            "dropThresholdCelsius must be finite and greater than zero"
        }
        require(requiredConsecutiveSamples >= 2) { "requiredConsecutiveSamples must be at least two" }
    }

    /** Returns the first threshold-crossing sample once the drop is confirmed. */
    fun observe(sample: RoastSessionSample): RoastSessionSample? {
        if (detected) return null

        val temperature = sample.readings.firstOrNull { it.channelId == beanTemperatureChannelId }
            ?.takeIf { it.error == null }
            ?.value

        if (temperature == null) {
            resetCandidate()
            return null
        }

        val highWatermark = highWatermarkCelsius
        if (highWatermark == null || temperature > highWatermark) {
            highWatermarkCelsius = temperature
            resetCandidate()
            return null
        }

        if (highWatermark - temperature < dropThresholdCelsius) {
            resetCandidate()
            return null
        }

        if (firstCrossingSample == null) firstCrossingSample = sample
        consecutiveCrossingSamples += 1
        if (consecutiveCrossingSamples < requiredConsecutiveSamples) return null

        detected = true
        return firstCrossingSample
    }

    fun highWatermark(): Double? = highWatermarkCelsius

    fun hasDetectedCharge(): Boolean = detected

    private fun resetCandidate() {
        firstCrossingSample = null
        consecutiveCrossingSamples = 0
    }

    companion object {
        const val DEFAULT_DROP_THRESHOLD_CELSIUS = 5.0
        const val DEFAULT_REQUIRED_CONSECUTIVE_SAMPLES = 2
    }
}
