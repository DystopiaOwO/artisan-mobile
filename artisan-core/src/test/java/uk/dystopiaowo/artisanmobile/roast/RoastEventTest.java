package uk.dystopiaowo.artisanmobile.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class RoastEventTest {
    private static final RoastProfileMetadata PROFILE = new RoastProfileMetadata("sample", "1");

    @Test
    public void addsBuiltInEventWithSessionTimebaseAndTemperatureSnapshot() {
        RoastSessionSnapshot session = runningSession();
        RoastEventStore store = new RoastEventStore();
        RoastEventTemperatureSnapshot temperatures = new RoastEventTemperatureSnapshot(
                Collections.singletonMap("et", 198.5)
        );

        RoastEvent event = store.addEvent(
                session,
                RoastEventTypes.CHARGE,
                5_000L,
                temperatures,
                "投豆完成"
        );

        assertEquals("event-1", event.getId());
        assertEquals(RoastEventTypes.CHARGE, event.getType());
        assertEquals(5_000L, event.getTimestampMillis());
        assertEquals(4_000L, event.getElapsedMillis());
        assertEquals(temperatures, event.getTemperatureSnapshot());
        assertEquals("投豆完成", event.getNote());
        assertEquals(Collections.singletonList(event), store.snapshot());
    }

    @Test
    public void includesAllBuiltInTypesAndAllowsRepeatedCustomEvents() {
        assertEquals(8, RoastEventTypes.BUILT_IN.size());
        RoastSessionSnapshot session = runningSession();
        RoastEventStore store = new RoastEventStore();
        RoastEventType custom = RoastEventTypes.custom("fan-change", "風門調整");

        for (int index = 0; index < RoastEventTypes.BUILT_IN.size(); index++) {
            store.addEvent(session, RoastEventTypes.BUILT_IN.get(index), 2_000L + index);
        }
        store.addEvent(session, custom, 20_000L, null, "第一次調整");
        store.addEvent(session, custom, 21_000L, null, "第二次調整");

        assertEquals(10, store.snapshot().size());
        assertEquals("custom:fan-change", custom.getId());
        assertEquals("風門調整", custom.getDisplayName());
    }

    @Test
    public void preventsDuplicateBuiltInTypesAndSupportsUpdateAndDelete() {
        RoastSessionSnapshot session = runningSession();
        RoastEventStore store = new RoastEventStore();
        RoastEventType counterfeitCharge = new RoastEventType("charge", "投豆", true);
        assertThrowsIllegalArgument(() -> store.addEvent(session, counterfeitCharge, 1_500L));

        RoastEvent charge = store.addEvent(session, RoastEventTypes.CHARGE, 2_000L);
        assertThrowsIllegalArgument(() -> store.addEvent(session, RoastEventTypes.CHARGE, 3_000L));

        RoastEvent updated = store.updateEvent(
                session,
                charge.getId(),
                RoastEventTypes.TURNING_POINT,
                6_000L,
                null,
                "更新事件"
        );
        assertEquals(charge.getId(), updated.getId());
        assertEquals(RoastEventTypes.TURNING_POINT, updated.getType());
        assertEquals(5_000L, updated.getElapsedMillis());
        assertTrue(store.deleteEvent(session, charge.getId()));
        assertFalse(store.deleteEvent(session, charge.getId()));
        assertTrue(store.snapshot().isEmpty());
    }

    @Test
    public void rejectsMutationsOutsideRunningSession() {
        RoastSessionSnapshot idle = new RoastSessionSnapshot(
                RoastSessionStatus.IDLE,
                null,
                null,
                null,
                0L,
                Collections.emptyList()
        );
        RoastSession stoppedSession = new RoastSession();
        stoppedSession.start(PROFILE, 1_000L);
        RoastSessionSnapshot stopped = stoppedSession.stop(2_000L);
        RoastEventStore store = new RoastEventStore();

        assertThrowsIllegalState(() -> store.addEvent(idle, RoastEventTypes.CHARGE, 1_000L));
        assertThrowsIllegalState(() -> store.addEvent(stopped, RoastEventTypes.CHARGE, 1_000L));
        assertThrowsIllegalState(() -> store.deleteEvent(stopped, "event-1"));
    }

    @Test
    public void observersReceiveInitialAndChangedEventLists() {
        RoastEventStore store = new RoastEventStore();
        List<Integer> sizes = new ArrayList<>();
        AutoCloseable subscription = store.observe(events -> sizes.add(events.size()));
        RoastSessionSnapshot session = runningSession();
        store.addEvent(session, RoastEventTypes.CHARGE, 2_000L);
        store.deleteEvent(session, "event-1");
        try {
            subscription.close();
        } catch (Exception error) {
            throw new AssertionError(error);
        }

        assertEquals(Arrays.asList(0, 1, 0), sizes);
    }

    private static RoastSessionSnapshot runningSession() {
        RoastSession session = new RoastSession();
        return session.start(PROFILE, 1_000L);
    }

    private static void assertThrowsIllegalState(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalStateException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalStateException");
    }

    private static void assertThrowsIllegalArgument(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException");
    }
}
