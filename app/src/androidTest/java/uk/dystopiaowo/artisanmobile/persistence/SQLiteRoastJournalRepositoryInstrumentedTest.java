package uk.dystopiaowo.artisanmobile.persistence;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading;
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole;
import uk.dystopiaowo.artisanmobile.roast.RoastDeviceSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastEvent;
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes;
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession;
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata;
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus;

@RunWith(AndroidJUnit4.class)
public class SQLiteRoastJournalRepositoryInstrumentedTest {
    private android.content.Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase("artisan-mobile.db");
    }

    @After
    public void tearDown() {
        context.deleteDatabase("artisan-mobile.db");
    }

    @Test
    public void testRunningSamplesEventsRecoveryAndFinish() {
        SQLiteRoastJournalRepository repository = new SQLiteRoastJournalRepository(context);
        RoastSessionSnapshot running = new RoastSessionSnapshot(
                RoastSessionStatus.RUNNING,
                new RoastProfileMetadata("olomo", "revision-1"),
                1_000L,
                null,
                0L,
                Collections.emptyList(),
                "session-1",
                "Kenya AA"
        );
        RoastPersistedSession record = new RoastPersistedSession(
                "session-1",
                "Kenya AA",
                running,
                new RoastDeviceSnapshot("OLOMO_0000001", "AA:BB:CC:DD:EE:FF"),
                "{\"schemaVersion\":1,\"id\":\"olomo\"}",
                Arrays.asList(
                        new RoastSessionChannelSnapshot("et", "°C", RoastChannelSemanticRole.ET, true, 0),
                        new RoastSessionChannelSnapshot("bt", "°C", RoastChannelSemanticRole.BT, true, 1)
                ),
                Collections.emptyList(),
                Collections.emptyMap()
        );

        assertTrue(repository.begin(record).getSaved());

        RoastSessionSample sample = new RoastSessionSample(
                4_000L,
                3_000L,
                Arrays.asList(
                        new RoastChannelReading("et", 180.0, "°C", null, 1800),
                        new RoastChannelReading("bt", 120.0, "°C", null, 1200)
                )
        );
        assertTrue(repository.appendSample(
                "session-1",
                sample,
                new RoastSampleDebugSnapshot("01 03", "01 03 02", 12L, true, null)
        ).getSaved());
        RoastEvent charge = new RoastEvent("event-1", RoastEventTypes.CHARGE, 4_000L, 3_000L, null, "投豆");
        assertTrue(repository.upsertEvent("session-1", charge).getSaved());

        RoastPersistedSession recovered = repository.loadRunning();
        assertNotNull(recovered);
        assertEquals("Kenya AA", recovered.getBeanName());
        assertEquals(1, recovered.getSnapshot().getSamples().size());
        assertEquals(1, recovered.getEvents().size());
        assertEquals(Integer.valueOf(1800), recovered.getSnapshot().getSamples().get(0).getReadings().get(0).getRawValue());
        assertEquals("01 03", recovered.getSampleDebug().get(0).getTxHex());
        assertEquals("{\"schemaVersion\":1,\"id\":\"olomo\"}", recovered.getProfileSnapshotJson());

        RoastSessionSnapshot stopped = new RoastSessionSnapshot(
                RoastSessionStatus.STOPPED,
                running.getProfile(),
                1_000L,
                11_000L,
                10_000L,
                Collections.singletonList(sample),
                "session-1",
                "Kenya AA"
        );
        assertTrue(repository.finish("session-1", stopped, Collections.singletonList(charge)).getSaved());
        assertNull(repository.loadRunning());
        assertEquals(1, repository.listCompleted().size());
        assertEquals(RoastSessionStatus.STOPPED, repository.load("session-1").getSnapshot().getStatus());
    }
}
