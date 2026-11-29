package uk.dystopiaowo.artisanmobile.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Collections;

import org.junit.Test;

public class RoastSessionRecoveryTest {
    @Test
    public void startCapturesStableSessionIdAndBeanName() {
        RoastSession session = new RoastSession(() -> 1_000L);

        RoastSessionSnapshot snapshot = session.start(
                new RoastProfileMetadata("olomo", "revision"),
                1_000L,
                "session-1",
                "Kenya AA"
        );

        assertEquals(RoastSessionStatus.RUNNING, snapshot.getStatus());
        assertEquals("session-1", snapshot.getSessionId());
        assertEquals("Kenya AA", snapshot.getBeanName());
    }

    @Test
    public void restoresRunningSnapshotWithoutResettingTimeline() {
        RoastSessionSnapshot persisted = new RoastSessionSnapshot(
                RoastSessionStatus.RUNNING,
                new RoastProfileMetadata("olomo", "revision"),
                1_000L,
                null,
                2_000L,
                Collections.singletonList(
                        new RoastSessionSample(
                                3_000L,
                                2_000L,
                                Collections.singletonList(new RoastChannelReading("channel-1", 180.0, "°C", null))
                        )
                ),
                "session-1",
                "Kenya AA"
        );
        RoastSession restored = new RoastSession(() -> 4_000L);

        RoastSessionSnapshot snapshot = restored.restore(persisted);

        assertEquals(persisted, snapshot);
        assertEquals(1, snapshot.getSamples().size());
        assertEquals(2_000L, snapshot.getElapsedMillis());
    }

    @Test
    public void refusesToRestoreStoppedSnapshot() {
        RoastSessionSnapshot stopped = new RoastSessionSnapshot(
                RoastSessionStatus.STOPPED,
                new RoastProfileMetadata("olomo", "revision"),
                1_000L,
                2_000L,
                1_000L,
                Collections.emptyList(),
                "session-1",
                "Kenya AA"
        );

        assertThrows(IllegalArgumentException.class, () -> new RoastSession().restore(stopped));
    }
}
