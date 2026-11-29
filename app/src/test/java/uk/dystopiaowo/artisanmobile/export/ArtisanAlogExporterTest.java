package uk.dystopiaowo.artisanmobile.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading;
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole;
import uk.dystopiaowo.artisanmobile.roast.RoastDeviceSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastEvent;
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes;
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession;
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata;
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot;
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus;

public class ArtisanAlogExporterTest {
    @Test
    public void exportsOfficialPythonLiteralShapeWithEtBtAndMobileExtension() {
        RoastPersistedSession session = completedSession(true);

        ArtisanAlogDocument document = ArtisanAlogExporter.INSTANCE.export(session, ZoneId.of("Asia/Taipei"));
        String text = document.getContent();

        assertEquals("application/x-artisan-alog", document.getMimeType());
        assertTrue(document.getFileName().endsWith("-Ethiopia Guji.alog"));
        assertTrue(text.startsWith("{"));
        assertTrue(text.endsWith("}"));
        assertTrue(text.contains("'version': '3.2.1'"));
        assertTrue(text.contains("'beans': 'Ethiopia Guji'"));
        assertTrue(text.contains("'roastUUID': 'session-1'"));
        assertTrue(text.contains("'timex': [0.0, 10.0, 20.0]"));
        assertTrue(text.contains("'temp1': [180.0, 190.0, 200.0]"));
        assertTrue(text.contains("'temp2': [100.0, -1.0, 120.0]"));
        assertTrue(text.contains("'timeindex': [0, 0, 1, 0, 0, 0, 2, 0]"));
        assertTrue(text.contains("'specialevents': [1]"));
        assertTrue(text.contains("'specialeventstype': [4]"));
        assertTrue(text.contains("'specialeventsvalue': [0]"));
        assertTrue(text.contains("'specialeventsStrings': ['補水']"));
        assertTrue(text.contains("'artisan_mobile':"));
        assertTrue(text.contains("'profile_json': '{\"schemaVersion\":1}'"));
        assertTrue(text.contains("'device_address': 'AA:BB:CC:DD:EE:FF'"));
        assertTrue(text.contains("'error': 'timeout'"));
        assertTrue(text.contains("'tx_hex': '01 03 10 00'"));
        assertTrue(text.contains("'note': '一爆'"));
        assertTrue(text.contains("'raw_value': 1800"));
        assertTrue(text.contains("True"));
        assertTrue(text.contains("None"));
    }

    @Test
    public void refusesExportWithoutExplicitUniqueEtBtMapping() {
        RoastPersistedSession session = completedSession(false);

        assertThrows(
                ArtisanAlogExportException.class,
                () -> ArtisanAlogExporter.INSTANCE.export(session, ZoneId.of("UTC"))
        );
    }

    @Test
    public void refusesRunningSession() {
        RoastPersistedSession stopped = completedSession(true);
        RoastSessionSnapshot running = stopped.getSnapshot().copy(
                RoastSessionStatus.RUNNING,
                stopped.getSnapshot().getProfile(),
                stopped.getSnapshot().getStartTimeMillis(),
                null,
                stopped.getSnapshot().getElapsedMillis(),
                stopped.getSnapshot().getSamples(),
                stopped.getSnapshot().getSessionId(),
                stopped.getSnapshot().getBeanName()
        );
        RoastPersistedSession session = stopped.copy(
                stopped.getSessionId(),
                stopped.getBeanName(),
                running,
                stopped.getDevice(),
                stopped.getProfileSnapshotJson(),
                stopped.getChannels(),
                stopped.getEvents(),
                stopped.getSampleDebug()
        );

        assertThrows(
                ArtisanAlogExportException.class,
                () -> ArtisanAlogExporter.INSTANCE.export(session, ZoneId.of("UTC"))
        );
    }

    @Test
    public void exportsMissingChargeAsOfficialSentinel() {
        RoastPersistedSession completed = completedSession(true);
        RoastPersistedSession withoutCharge = completed.copy(
                completed.getSessionId(),
                completed.getBeanName(),
                completed.getSnapshot(),
                completed.getDevice(),
                completed.getProfileSnapshotJson(),
                completed.getChannels(),
                completed.getEvents().subList(1, completed.getEvents().size()),
                completed.getSampleDebug()
        );

        String text = ArtisanAlogExporter.INSTANCE
                .export(withoutCharge, ZoneId.of("UTC"))
                .getContent();

        assertTrue(text.contains("'timeindex': [-1, 0, 1, 0, 0, 0, 2, 0]"));
    }

    private RoastPersistedSession completedSession(boolean mapped) {
        List<RoastSessionSample> samples = Arrays.asList(
                sample(1_000L, 0L, 180.0, 100.0, null),
                sample(11_000L, 10_000L, 190.0, null, "timeout"),
                sample(21_000L, 20_000L, 200.0, 120.0, null)
        );
        RoastSessionSnapshot snapshot = new RoastSessionSnapshot(
                RoastSessionStatus.STOPPED,
                new RoastProfileMetadata("olomo", "revision-1"),
                1_000L,
                21_000L,
                20_000L,
                samples,
                "session-1",
                "Ethiopia Guji"
        );
        List<RoastSessionChannelSnapshot> channels = Arrays.asList(
                new RoastSessionChannelSnapshot(
                        "channel-1", "°C",
                        mapped ? RoastChannelSemanticRole.ET : RoastChannelSemanticRole.OTHER,
                        true, 0
                ),
                new RoastSessionChannelSnapshot(
                        "channel-2", "°C",
                        mapped ? RoastChannelSemanticRole.BT : RoastChannelSemanticRole.OTHER,
                        true, 1
                )
        );
        RoastEvent charge = new RoastEvent(
                "event-1", RoastEventTypes.CHARGE, 1_000L, 0L,
                new RoastEventTemperatureSnapshot(Map.of("channel-1", 180.0, "channel-2", 100.0)),
                null
        );
        RoastEvent firstCrack = new RoastEvent(
                "event-2", RoastEventTypes.FIRST_CRACK_START, 11_000L, 10_000L,
                null, "一爆"
        );
        RoastEvent drop = new RoastEvent(
                "event-3", RoastEventTypes.DROP, 21_000L, 20_000L,
                null, null
        );
        RoastEvent custom = new RoastEvent(
                "event-4", RoastEventTypes.custom("water", "補水"), 16_000L, 15_000L,
                null, "補水"
        );
        Map<Integer, RoastSampleDebugSnapshot> debug = new LinkedHashMap<>();
        debug.put(0, new RoastSampleDebugSnapshot("01 03 10 00", "01 03 02", 12L, true, null));

        return new RoastPersistedSession(
                "session-1",
                "Ethiopia Guji",
                snapshot,
                new RoastDeviceSnapshot("OLOMO_0000001", "AA:BB:CC:DD:EE:FF"),
                "{\"schemaVersion\":1}",
                channels,
                Arrays.asList(charge, firstCrack, drop, custom),
                debug
        );
    }

    private RoastSessionSample sample(
            long timestamp,
            long elapsed,
            double et,
            Double bt,
            String btError
    ) {
        return new RoastSessionSample(
                timestamp,
                elapsed,
                Arrays.asList(
                        new RoastChannelReading("channel-1", et, "°C", null, 1800),
                        new RoastChannelReading("channel-2", bt, "°C", btError, 1000)
                )
        );
    }
}
