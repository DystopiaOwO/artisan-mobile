package uk.dystopiaowo.artisanmobile.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RoastCompletionRetryStateTest {
    @Test
    public void failedCompletionKeepsStoppedSnapshotForRetryThenClearsOnSuccess() {
        RoastCompletionRetryState state = new RoastCompletionRetryState();
        RoastSessionSnapshot running = new RoastSessionSnapshot(
                RoastSessionStatus.RUNNING,
                new RoastProfileMetadata("olomo", "revision-1"),
                1_000L,
                null,
                1_000L,
                java.util.Collections.emptyList(),
                "session-1",
                "Kenya AA"
        );
        RoastSessionSnapshot stopped = running.copy(
                RoastSessionStatus.STOPPED,
                running.getProfile(),
                running.getStartTimeMillis(),
                2_000L,
                running.getElapsedMillis(),
                running.getSamples(),
                running.getSessionId(),
                running.getBeanName()
        );

        assertEquals(running, state.snapshotForAttempt(running));
        state.markFailed(stopped);
        assertTrue(state.isPending());
        assertEquals(stopped, state.snapshotForAttempt(running));

        state.markCompleted();
        assertFalse(state.isPending());
        assertEquals(running, state.snapshotForAttempt(running));
    }
}
