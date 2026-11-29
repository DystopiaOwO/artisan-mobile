package uk.dystopiaowo.artisanmobile.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class RoastSessionTest {
    private static final RoastProfileMetadata PROFILE = new RoastProfileMetadata("sample", "1");

    @Test
    public void startsWithProfileSnapshotAndStopsWithElapsedTime() {
        RoastSession session = new RoastSession(() -> 9_999L);

        RoastSessionSnapshot running = session.start(PROFILE, 1_000L);
        RoastSessionSnapshot stopped = session.stop(4_500L);

        assertEquals(RoastSessionStatus.RUNNING, running.getStatus());
        assertEquals(PROFILE, running.getProfile());
        assertEquals(Long.valueOf(1_000L), running.getStartTimeMillis());
        assertEquals(RoastSessionStatus.STOPPED, stopped.getStatus());
        assertEquals(Long.valueOf(4_500L), stopped.getEndTimeMillis());
        assertEquals(3_500L, stopped.getElapsedMillis());
    }

    @Test
    public void acceptsSamplesWithElapsedTimeAndPreservesChannelErrors() {
        RoastSession session = new RoastSession();
        session.start(PROFILE, 10_000L);
        RoastSample sample = new RoastSample(
                13_000L,
                Arrays.asList(
                        new RoastChannelReading("et", 25.3, "°C", null),
                        new RoastChannelReading("bt", null, "°C", "timeout")
                )
        );

        RoastSessionSnapshot state = session.accept(sample);

        assertEquals(1, state.getSamples().size());
        assertEquals(3_000L, state.getSamples().get(0).getElapsedMillis());
        assertEquals(Double.valueOf(25.3), state.getLatestSample().getReadings().get(0).getValue());
        assertNull(state.getLatestSample().getReadings().get(1).getValue());
        assertEquals("timeout", state.getLatestSample().getReadings().get(1).getError());
        assertEquals(RoastSessionStatus.RUNNING, state.getStatus());
    }

    @Test
    public void missingChannelDoesNotStopSessionAndSamplesOutsideRunningAreIgnored() {
        RoastSession session = new RoastSession();
        RoastSample sample = new RoastSample(2_000L, Collections.emptyList());

        assertEquals(0, session.accept(sample).getSamples().size());
        session.start(PROFILE, 1_000L);
        assertEquals(1, session.accept(sample).getSamples().size());
        session.stop(3_000L);
        assertEquals(1, session.accept(new RoastSample(4_000L, Collections.emptyList())).getSamples().size());
        assertEquals(RoastSessionStatus.STOPPED, session.snapshot().getStatus());
    }

    @Test
    public void observersReceiveInitialAndUpdatedSnapshots() {
        RoastSession session = new RoastSession();
        List<RoastSessionStatus> statuses = new java.util.ArrayList<>();
        AutoCloseable subscription = session.observe(snapshot -> statuses.add(snapshot.getStatus()));

        session.start(PROFILE, 1_000L);
        session.stop(2_000L);
        try {
            subscription.close();
        } catch (Exception error) {
            throw new AssertionError(error);
        }

        assertEquals(Arrays.asList(
                RoastSessionStatus.IDLE,
                RoastSessionStatus.RUNNING,
                RoastSessionStatus.STOPPED
        ), statuses);
        assertTrue(session.snapshot().getSamples().isEmpty());
    }

    @Test(expected = IllegalStateException.class)
    public void cannotRestartStoppedSession() {
        RoastSession session = new RoastSession();
        session.start(PROFILE, 1_000L);
        session.stop(2_000L);
        session.start(PROFILE, 3_000L);
    }
}
