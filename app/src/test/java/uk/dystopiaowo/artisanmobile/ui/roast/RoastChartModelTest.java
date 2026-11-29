package uk.dystopiaowo.artisanmobile.ui.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading;
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata;
import uk.dystopiaowo.artisanmobile.roast.RoastSample;
import uk.dystopiaowo.artisanmobile.roast.RoastSession;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus;

public class RoastChartModelTest {
    private static final RoastProfileMetadata PROFILE = new RoastProfileMetadata("sample", "1");
    private static final List<RoastChartChannelDefinition> CHANNELS = Arrays.asList(
            new RoastChartChannelDefinition("et", "爐溫（ET）", "°C"),
            new RoastChartChannelDefinition("bt", "豆溫（BT）", "°C")
    );

    @Test
    public void mapsSemanticChannelsAndPreservesMissingTimelinePoints() {
        RoastSession session = runningSession();
        session.accept(new RoastSample(
                2_000L,
                Collections.singletonList(new RoastChannelReading("et", 25.0, "°C", null))
        ));
        session.accept(new RoastSample(
                5_000L,
                Arrays.asList(
                        new RoastChannelReading("et", 30.0, "°C", null),
                        new RoastChannelReading("bt", null, "°C", "timeout")
                )
        ));

        RoastChartModel model = RoastChartModelFactory.INSTANCE.create(
                session.snapshot(), CHANNELS, 600
        );

        assertEquals(2, model.getSeries().size());
        assertEquals("爐溫（ET）", model.getSeries().get(0).getLabel());
        assertEquals(4_000L, model.getElapsedMillis());
        assertEquals(2, model.getSeries().get(1).getPoints().size());
        assertEquals(Double.valueOf(30.0), model.getSeries().get(0).getPoints().get(1).getValue());
        assertNull(model.getSeries().get(1).getPoints().get(0).getValue());
        assertNull(model.getSeries().get(1).getPoints().get(1).getValue());
    }

    @Test
    public void downsamplesLargeSampleSetAndKeepsFullElapsedRange() {
        List<RoastSessionSample> samples = new ArrayList<>();
        for (int index = 0; index < 10_000; index++) {
            samples.add(new RoastSessionSample(
                    1_000L + index * 1_000L,
                    index * 1_000L,
                    Collections.singletonList(new RoastChannelReading("et", 100.0 + index, "°C", null))
            ));
        }

        RoastChartModel model = RoastChartModelFactory.INSTANCE.create(
                new RoastSessionSnapshot(
                        RoastSessionStatus.RUNNING,
                        PROFILE,
                        1_000L,
                        null,
                        9_999_000L,
                        samples
                ),
                CHANNELS,
                500
        );

        assertEquals(10_000, model.getSampleCount());
        assertEquals(500, model.getSeries().get(0).getPoints().size());
        assertEquals(9_999_000L, model.getElapsedMillis());
        assertEquals(0L, model.getSeries().get(0).getPoints().get(0).getElapsedMillis());
        assertEquals(9_999_000L, model.getSeries().get(0).getPoints().get(499).getElapsedMillis());
        assertEquals(1, model.getSeries().get(1).getPoints().size());
        assertNull(model.getSeries().get(1).getPoints().get(0).getValue());
    }

    @Test
    public void downsamplesWithoutErasingAValueGap() {
        List<RoastSessionSample> samples = new ArrayList<>();
        for (int index = 0; index < 1_000; index++) {
            Double value = index == 17 ? null : 100.0 + index;
            String error = index == 17 ? "timeout" : null;
            samples.add(new RoastSessionSample(
                    1_000L + index * 1_000L,
                    index * 1_000L,
                    Collections.singletonList(new RoastChannelReading("et", value, "°C", error))
            ));
        }

        RoastChartModel model = RoastChartModelFactory.INSTANCE.create(
                new RoastSessionSnapshot(
                        RoastSessionStatus.RUNNING,
                        PROFILE,
                        1_000L,
                        null,
                        999_000L,
                        samples
                ),
                Collections.singletonList(CHANNELS.get(0)),
                50
        );

        List<RoastChartPoint> points = model.getSeries().get(0).getPoints();
        int gapIndex = -1;
        for (int index = 0; index < points.size(); index++) {
            if (points.get(index).getValue() == null) {
                gapIndex = index;
                break;
            }
        }

        assertEquals(50, points.size());
        assertEquals(17_000L, points.get(gapIndex).getElapsedMillis());
        assertEquals(Double.valueOf(116.0), points.get(gapIndex - 1).getValue());
        assertEquals(Double.valueOf(118.0), points.get(gapIndex + 1).getValue());
    }

    @Test
    public void manyAlternatingGapsRetainValuesAndFullTimeline() {
        List<RoastSessionSample> samples = new ArrayList<>();
        for (int index = 0; index < 1_200; index++) {
            boolean timedOut = index % 2 == 1;
            samples.add(new RoastSessionSample(
                    1_000L + index * 1_000L,
                    index * 1_000L,
                    Collections.singletonList(new RoastChannelReading(
                            "et",
                            timedOut ? null : 100.0 + index,
                            "°C",
                            timedOut ? "timeout" : null
                    ))
            ));
        }

        RoastChartModel model = RoastChartModelFactory.INSTANCE.create(
                new RoastSessionSnapshot(
                        RoastSessionStatus.RUNNING,
                        PROFILE,
                        1_000L,
                        null,
                        1_199_000L,
                        samples
                ),
                Collections.singletonList(CHANNELS.get(0)),
                500
        );

        List<RoastChartPoint> points = model.getSeries().get(0).getPoints();
        assertEquals(500, points.size());
        assertEquals(0L, points.get(0).getElapsedMillis());
        assertEquals(1_199_000L, points.get(points.size() - 1).getElapsedMillis());
        assertTrue(points.stream().anyMatch(point -> point.getValue() == null));
        assertTrue(points.stream().anyMatch(point -> point.getValue() != null));
    }

    @Test
    public void limitedValidBudgetStillRepresentsLaterSegments() {
        List<RoastSessionSample> samples = new ArrayList<>();
        for (int index = 0; index < 13; index++) {
            boolean timedOut = index % 2 == 1;
            samples.add(new RoastSessionSample(
                    1_000L + index * 1_000L,
                    index * 1_000L,
                    Collections.singletonList(new RoastChannelReading(
                            "et",
                            timedOut ? null : 100.0 + index,
                            "°C",
                            timedOut ? "timeout" : null
                    ))
            ));
        }

        RoastChartModel model = RoastChartModelFactory.INSTANCE.create(
                new RoastSessionSnapshot(
                        RoastSessionStatus.RUNNING,
                        PROFILE,
                        1_000L,
                        null,
                        12_000L,
                        samples
                ),
                Collections.singletonList(CHANNELS.get(0)),
                10
        );

        List<RoastChartPoint> points = model.getSeries().get(0).getPoints();
        assertEquals(10, points.size());
        assertEquals(0L, points.get(0).getElapsedMillis());
        assertEquals(12_000L, points.get(points.size() - 1).getElapsedMillis());
        assertEquals(Double.valueOf(112.0), points.get(points.size() - 1).getValue());
    }

    @Test
    public void emptySnapshotDoesNotInventValues() {
        RoastChartModel model = RoastChartModelFactory.INSTANCE.create(
                new RoastSessionSnapshot(
                        uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus.IDLE,
                        null,
                        null,
                        null,
                        0L,
                        Collections.emptyList()
                ),
                CHANNELS,
                600
        );

        assertEquals(2, model.getSeries().size());
        assertEquals(0, model.getSampleCount());
        assertEquals(false, model.getHasValues());
        assertEquals(0, model.getSeries().get(0).getPoints().size());
    }

    private static RoastSession runningSession() {
        RoastSession session = new RoastSession();
        session.start(PROFILE, 1_000L);
        return session;
    }
}
