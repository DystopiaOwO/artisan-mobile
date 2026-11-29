package uk.dystopiaowo.artisanmobile.roast

enum class RoastRateOfRiseStatus {
    WARM_UP,
    AVAILABLE,
    UNAVAILABLE,
}

enum class RoastRateOfRiseUnavailableReason {
    MISSING_CHANNEL,
    MISSING_VALUE,
    READING_ERROR,
    DUPLICATE_TIMESTAMP,
    OUT_OF_ORDER_TIMESTAMP,
}

data class RoastRateOfRiseConfig @JvmOverloads constructor(
    val windowSize: Int = 5,
    val spanMillis: Long = 30_000L,
) {
    init {
        require(windowSize >= 2) { "windowSize must be at least 2" }
        require(spanMillis > 0) { "spanMillis must be positive" }
    }
}

data class RoastRateOfRisePoint(
    val timestampMillis: Long,
    val elapsedMillis: Long,
    val rateCelsiusPerMinute: Double?,
    val status: RoastRateOfRiseStatus,
    val unavailableReason: RoastRateOfRiseUnavailableReason? = null,
) {
    init {
        when (status) {
            RoastRateOfRiseStatus.AVAILABLE -> {
                require(rateCelsiusPerMinute != null && rateCelsiusPerMinute.isFinite()) {
                    "available RoR must contain a finite value"
                }
                require(unavailableReason == null) {
                    "available RoR must not contain an unavailable reason"
                }
            }

            RoastRateOfRiseStatus.WARM_UP -> {
                require(rateCelsiusPerMinute == null) { "warm-up RoR must not contain a value" }
                require(unavailableReason == null) {
                    "warm-up RoR must not contain an unavailable reason"
                }
            }

            RoastRateOfRiseStatus.UNAVAILABLE -> {
                require(rateCelsiusPerMinute == null) {
                    "unavailable RoR must not contain a value"
                }
                require(unavailableReason != null) {
                    "unavailable RoR must contain a reason"
                }
            }
        }
    }
}

data class RoastRateOfRiseSeries(
    val channelId: String,
    val points: List<RoastRateOfRisePoint>,
) {
    init {
        require(channelId.isNotBlank()) { "channelId must not be blank" }
    }

    val latest: RoastRateOfRisePoint?
        get() = points.lastOrNull()
}

private data class RateObservation(
    val timestampMillis: Long,
    val value: Double,
)

/**
 * Calculates °C/min from a standardized RoastSession snapshot.
 *
 * The calculator uses a trailing linear-regression window. `windowSize` is the
 * maximum number of valid observations and `spanMillis` is the maximum age of
 * the oldest observation relative to the newest one. Both rules apply after a
 * missing/error sample, which resets the window and starts a new warm-up.
 *
 * Samples are processed in arrival order, but the source timestamp is used for
 * the slope. A duplicate or out-of-order timestamp is unavailable and resets
 * the window; the timestamp high-water mark is retained so a later sample must
 * be newer than the last accepted timestamp before calculation resumes.
 */
object RoastRateOfRiseCalculator {
    const val RATE_UNIT = "°C/min"

    @JvmOverloads
    fun calculate(
        snapshot: RoastSessionSnapshot,
        channelIds: List<String>,
        config: RoastRateOfRiseConfig = RoastRateOfRiseConfig(),
    ): List<RoastRateOfRiseSeries> {
        require(channelIds.distinct().size == channelIds.size) {
            "channelIds must not contain duplicates"
        }
        return channelIds.map { channelId ->
            require(channelId.isNotBlank()) { "channelId must not be blank" }
            calculateSeries(snapshot, channelId, config)
        }
    }

    private fun calculateSeries(
        snapshot: RoastSessionSnapshot,
        channelId: String,
        config: RoastRateOfRiseConfig,
    ): RoastRateOfRiseSeries {
        val observations = ArrayDeque<RateObservation>()
        val points = mutableListOf<RoastRateOfRisePoint>()
        var lastTimestampMillis: Long? = null

        snapshot.samples.forEach { sample ->
            val previousTimestampMillis = lastTimestampMillis
            val timestampReason = when {
                previousTimestampMillis == null -> null
                sample.timestampMillis == previousTimestampMillis ->
                    RoastRateOfRiseUnavailableReason.DUPLICATE_TIMESTAMP
                sample.timestampMillis < previousTimestampMillis ->
                    RoastRateOfRiseUnavailableReason.OUT_OF_ORDER_TIMESTAMP
                else -> null
            }

            if (timestampReason != null) {
                observations.clear()
                points += unavailablePoint(sample, timestampReason)
                return@forEach
            }

            lastTimestampMillis = sample.timestampMillis
            val reading = sample.readings.firstOrNull { it.channelId == channelId }
            val readingReason = when {
                reading == null -> RoastRateOfRiseUnavailableReason.MISSING_CHANNEL
                reading.error != null -> RoastRateOfRiseUnavailableReason.READING_ERROR
                reading.value == null -> RoastRateOfRiseUnavailableReason.MISSING_VALUE
                else -> null
            }

            if (readingReason != null) {
                observations.clear()
                points += unavailablePoint(sample, readingReason)
                return@forEach
            }

            val value = requireNotNull(reading).value ?: error("validated reading value is missing")
            observations += RateObservation(
                timestampMillis = sample.timestampMillis,
                value = value,
            )
            while (observations.size > config.windowSize) {
                observations.removeFirst()
            }
            while (
                observations.size > 1 &&
                exceedsSpan(observations.first(), observations.last(), config.spanMillis)
            ) {
                observations.removeFirst()
            }

            if (observations.size < 2) {
                points += RoastRateOfRisePoint(
                    timestampMillis = sample.timestampMillis,
                    elapsedMillis = sample.elapsedMillis,
                    rateCelsiusPerMinute = null,
                    status = RoastRateOfRiseStatus.WARM_UP,
                )
            } else {
                points += RoastRateOfRisePoint(
                    timestampMillis = sample.timestampMillis,
                    elapsedMillis = sample.elapsedMillis,
                    rateCelsiusPerMinute = calculateSlope(observations),
                    status = RoastRateOfRiseStatus.AVAILABLE,
                )
            }
        }

        return RoastRateOfRiseSeries(channelId = channelId, points = points)
    }

    private fun unavailablePoint(
        sample: RoastSessionSample,
        reason: RoastRateOfRiseUnavailableReason,
    ): RoastRateOfRisePoint = RoastRateOfRisePoint(
        timestampMillis = sample.timestampMillis,
        elapsedMillis = sample.elapsedMillis,
        rateCelsiusPerMinute = null,
        status = RoastRateOfRiseStatus.UNAVAILABLE,
        unavailableReason = reason,
    )

    private fun exceedsSpan(
        oldest: RateObservation,
        newest: RateObservation,
        spanMillis: Long,
    ): Boolean = newest.timestampMillis.toDouble() - oldest.timestampMillis.toDouble() > spanMillis

    private fun calculateSlope(observations: Collection<RateObservation>): Double {
        val firstTimestamp = observations.first().timestampMillis.toDouble()
        val xValues = observations.map { it.timestampMillis.toDouble() - firstTimestamp }
        val yValues = observations.map { it.value }
        val meanX = xValues.average()
        val meanY = yValues.average()
        val numerator = xValues.indices.sumOf { index ->
            (xValues[index] - meanX) * (yValues[index] - meanY)
        }
        val denominator = xValues.sumOf { value ->
            (value - meanX) * (value - meanX)
        }
        require(denominator > 0.0) { "RoR requires distinct timestamps" }

        val rate = numerator / denominator * 60_000.0
        return if (rate == -0.0) 0.0 else rate
    }
}
