package uk.dystopiaowo.artisanmobile.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class RoastRateOfRiseTest {
    private static final RoastProfileMetadata PROFILE = new RoastProfileMetadata("sample", "1");

    @Test
    public void calculatesEtAndBtUsingActualIrregularTimestampIntervals() {
        SnapshotInput input = new SnapshotInput(Arrays.asList(
                sample(1_000L, 0L, 100.0, 200.0),
                sample(4_000L, 3_000L, 105.0, 199.0),
                sample(9_000L, 8_000L, 113.33333333333333, 197.0)
        ));

        List<RoastRateOfRiseSeries> result = RoastRateOfRiseCalculator.INSTANCE.calculate(
                input.snapshot,
                Arrays.asList("et", "bt"),
                new RoastRateOfRiseConfig(3, 20_000L)
        );

        assertEquals(2, result.size());
        assertEquals(RoastRateOfRiseStatus.WARM_UP, result.get(0).getPoints().get(0).getStatus());
        assertEquals(100.0, result.get(0).getPoints().get(1).getRateCelsiusPerMinute(), 0.0001);
        assertEquals(-20.0, result.get(1).getPoints().get(1).getRateCelsiusPerMinute(), 0.0001);
        assertEquals(100.0, result.get(0).getPoints().get(2).getRateCelsiusPerMinute(), 0.0001);
    }

    @Test
    public void flatTemperatureProducesZeroRateOfRise() {
        SnapshotInput input = new SnapshotInput(Arrays.asList(
                sample(1_000L, 0L, 150.0, null),
                sample(4_000L, 3_000L, 150.0, null),
                sample(9_000L, 8_000L, 150.0, null)
        ));

        RoastRateOfRiseSeries result = RoastRateOfRiseCalculator.INSTANCE.calculate(
                input.snapshot,
                Collections.singletonList("et"),
                new RoastRateOfRiseConfig(3, 20_000L)
        ).get(0);

        assertEquals(0.0, result.getPoints().get(2).getRateCelsiusPerMinute(), 0.0001);
    }

    @Test
    public void appliesWindowAndSpanConfiguration() {
        SnapshotInput input = new SnapshotInput(Arrays.asList(
                sample(1_000L, 0L, 100.0, null),
                sample(2_000L, 1_000L, 101.0, null),
                sample(3_000L, 2_000L, 103.0, null),
                sample(6_000L, 5_000L, 106.0, null)
        ));

        RoastRateOfRiseSeries result = RoastRateOfRiseCalculator.INSTANCE.calculate(
                input.snapshot,
                Collections.singletonList("et"),
                new RoastRateOfRiseConfig(3, 2_500L)
        ).get(0);

        assertEquals(RoastRateOfRiseStatus.AVAILABLE, result.getPoints().get(2).getStatus());
        assertEquals(90.0, result.getPoints().get(2).getRateCelsiusPerMinute(), 0.0001);
        assertEquals(RoastRateOfRiseStatus.WARM_UP, result.getPoints().get(3).getStatus());
        assertNull(result.getPoints().get(3).getRateCelsiusPerMinute());
    }

    @Test
    public void missingAndErrorReadingsResetTheWindow() {
        SnapshotInput input = new SnapshotInput(Arrays.asList(
                sample(1_000L, 0L, 100.0, null),
                sampleWithMissingValue(2_000L, 1_000L),
                sampleWithError(3_000L, 2_000L, "timeout"),
                sample(4_000L, 3_000L, 101.0, null),
                sample(5_000L, 4_000L, 102.0, null)
        ));

        RoastRateOfRiseSeries result = RoastRateOfRiseCalculator.INSTANCE.calculate(
                input.snapshot,
                Collections.singletonList("et"),
                new RoastRateOfRiseConfig(3, 10_000L)
        ).get(0);

        assertEquals(RoastRateOfRiseStatus.WARM_UP, result.getPoints().get(0).getStatus());
        assertUnavailable(result.getPoints().get(1), RoastRateOfRiseUnavailableReason.MISSING_VALUE);
        assertUnavailable(result.getPoints().get(2), RoastRateOfRiseUnavailableReason.READING_ERROR);
        assertEquals(RoastRateOfRiseStatus.WARM_UP, result.getPoints().get(3).getStatus());
        assertEquals(RoastRateOfRiseStatus.AVAILABLE, result.getPoints().get(4).getStatus());
    }

    @Test
    public void duplicateAndOutOfOrderTimestampsAreUnavailableAndReset() {
        SnapshotInput input = new SnapshotInput(Arrays.asList(
                sample(1_000L, 0L, 100.0, null),
                sample(2_000L, 1_000L, 101.0, null),
                sample(2_000L, 1_000L, 102.0, null),
                sample(3_000L, 2_000L, 103.0, null),
                sample(2_500L, 1_500L, 104.0, null),
                sample(4_000L, 3_000L, 105.0, null)
        ));

        RoastRateOfRiseSeries result = RoastRateOfRiseCalculator.INSTANCE.calculate(
                input.snapshot,
                Collections.singletonList("et"),
                new RoastRateOfRiseConfig(3, 10_000L)
        ).get(0);

        assertEquals(RoastRateOfRiseStatus.AVAILABLE, result.getPoints().get(1).getStatus());
        assertUnavailable(result.getPoints().get(2), RoastRateOfRiseUnavailableReason.DUPLICATE_TIMESTAMP);
        assertEquals(RoastRateOfRiseStatus.WARM_UP, result.getPoints().get(3).getStatus());
        assertUnavailable(result.getPoints().get(4), RoastRateOfRiseUnavailableReason.OUT_OF_ORDER_TIMESTAMP);
        assertEquals(RoastRateOfRiseStatus.WARM_UP, result.getPoints().get(5).getStatus());
    }

    private static void assertUnavailable(
            RoastRateOfRisePoint point,
            RoastRateOfRiseUnavailableReason reason
    ) {
        assertEquals(RoastRateOfRiseStatus.UNAVAILABLE, point.getStatus());
        assertEquals(reason, point.getUnavailableReason());
        assertNull(point.getRateCelsiusPerMinute());
    }

    private static RoastSessionSample sample(
            long timestamp,
            long elapsed,
            Double et,
            Double bt
    ) {
        java.util.ArrayList<RoastChannelReading> readings = new java.util.ArrayList<>();
        if (et != null) {
            readings.add(new RoastChannelReading("et", et, "°C", null));
        }
        if (bt != null) {
            readings.add(new RoastChannelReading("bt", bt, "°C", null));
        }
        return new RoastSessionSample(timestamp, elapsed, readings);
    }

    private static RoastSessionSample sampleWithError(
            long timestamp,
            long elapsed,
            String error
    ) {
        return new RoastSessionSample(
                timestamp,
                elapsed,
                Collections.singletonList(new RoastChannelReading("et", null, "°C", error))
        );
    }

    private static RoastSessionSample sampleWithMissingValue(
            long timestamp,
            long elapsed
    ) {
        return new RoastSessionSample(
                timestamp,
                elapsed,
                Collections.singletonList(new RoastChannelReading("et", null, "°C", null))
        );
    }

    private static final class SnapshotInput {
        private final RoastSessionSnapshot snapshot;

        private SnapshotInput(List<RoastSessionSample> samples) {
            snapshot = new RoastSessionSnapshot(
                    RoastSessionStatus.RUNNING,
                    PROFILE,
                    1_000L,
                    null,
                    samples.isEmpty() ? 0L : samples.get(samples.size() - 1).getElapsedMillis(),
                    samples
            );
        }
    }
}
