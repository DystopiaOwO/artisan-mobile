package uk.dystopiaowo.artisanmobile.roast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;

public class RoastSessionPersistenceTest {
    private File temporaryRoot;

    @After
    public void removeTemporaryFiles() throws IOException {
        if (temporaryRoot == null) return;
        Files.walk(temporaryRoot.toPath())
                .sorted((left, right) -> right.compareTo(left))
                .forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException error) {
                        throw new RuntimeException(error);
                    }
                });
    }

    @Test
    public void serializerRoundTripPreservesCompletedSessionProfileSamplesChannelsAndEvents() {
        RoastSessionRecord original = sampleRecord();

        String serialized = RoastSessionSerializer.INSTANCE.serialize(original);
        RoastSessionRecord restored = RoastSessionSerializer.INSTANCE.deserialize(serialized);

        assertEquals(original, restored);
        assertEquals("豆名：藝伎", restored.getSnapshot().getProfile().getProfileId());
        assertEquals("°C", restored.getChannelMetadata().get(0).getUnit());
        assertEquals("一爆開始備註", restored.getEvents().get(0).getNote());
        assertEquals(Integer.valueOf(1985), restored.getSnapshot().getSamples().get(0).getReadings().get(0).getRawValue());
    }

    @Test
    public void fileRepositoryListsRecordsAfterARepositoryRestart() throws IOException {
        temporaryRoot = Files.createTempDirectory("artisan-art13").toFile();
        RoastSessionRecord original = sampleRecord();
        RoastSessionFileRepository first = new RoastSessionFileRepository(temporaryRoot);

        RoastSessionSaveResult result = first.save(original);

        assertTrue(result.getSaved());
        RoastSessionFileRepository afterRestart = new RoastSessionFileRepository(temporaryRoot);
        assertEquals(original, afterRestart.load("session-中文-1"));
        assertEquals(Collections.singletonList(original), afterRestart.list());
    }

    @Test
    public void schemaV1WithoutExplicitChannelMetadataMigratesFromSamples() {
        RoastSessionRecord original = sampleRecord();
        String schemaV1 = RoastSessionSerializer.INSTANCE.serialize(original)
                .replace("schemaVersion=2", "schemaVersion=1")
                .replaceAll("(?m)^channelMetadataCount=.*\\n", "")
                .replaceAll("(?m)^channelMetadata\\.[^\\n]*\\n", "")
                .replaceAll("(?m)^event\\.0\\.typeAllowsMultiple=.*\\n", "");

        RoastSessionRecord migrated = RoastSessionSerializer.INSTANCE.deserialize(schemaV1);

        assertEquals(original.getChannelMetadata(), migrated.getChannelMetadata());
        assertEquals(original.getEvents(), migrated.getEvents());
    }

    @Test
    public void failedWriteReturnsResultAndDoesNotThrowIntoLiveFlow() throws IOException {
        temporaryRoot = Files.createTempFile("artisan-art13-not-a-directory", ".tmp").toFile();
        RoastSessionFileRepository repository = new RoastSessionFileRepository(temporaryRoot);

        RoastSessionSaveResult result = repository.save(sampleRecord());

        assertFalse(result.getSaved());
        assertNotNull(result.getErrorMessage());
    }

    @Test
    public void corruptRecordsAreSkippedWithoutHidingHealthyRecords() throws IOException {
        temporaryRoot = Files.createTempDirectory("artisan-art13-corrupt").toFile();
        RoastSessionFileRepository repository = new RoastSessionFileRepository(temporaryRoot);
        assertTrue(repository.save(sampleRecord()).getSaved());
        Files.write(
                new File(temporaryRoot, "corrupt.roast-session").toPath(),
                "not-a-session".getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );

        List<RoastSessionRecord> records = repository.list();

        assertEquals(1, records.size());
        assertEquals("session-中文-1", records.get(0).getSessionId());
    }

    private RoastSessionRecord sampleRecord() {
        RoastSessionSnapshot snapshot = new RoastSessionSnapshot(
                RoastSessionStatus.STOPPED,
                new RoastProfileMetadata("豆名：藝伎", "profile-v3"),
                1_000L,
                11_000L,
                10_000L,
                Arrays.asList(
                        new RoastSessionSample(
                                2_000L,
                                1_000L,
                                Arrays.asList(
                                        new RoastChannelReading("et", 198.5, "°C", null, 1985),
                                        new RoastChannelReading("bt", null, "°C", "timeout")
                                )
                        ),
                        new RoastSessionSample(
                                11_000L,
                                10_000L,
                                Collections.singletonList(
                                        new RoastChannelReading("et", 205.0, "°C", null)
                                )
                        )
                )
        );
        RoastEvent firstCrack = new RoastEvent(
                "event-1",
                RoastEventTypes.FIRST_CRACK_START,
                9_000L,
                8_000L,
                new RoastEventTemperatureSnapshot(Map.of("et", 198.5, "bt", 188.2)),
                "一爆開始備註"
        );
        RoastEvent custom = new RoastEvent(
                "event-2",
                RoastEventTypes.custom("fan-change", "風門調整"),
                10_000L,
                9_000L,
                null,
                null
        );
        return new RoastSessionRecord(
                "session-中文-1",
                snapshot,
                Arrays.asList(
                        new RoastSessionChannelMetadata("et", "°C"),
                        new RoastSessionChannelMetadata("bt", "°C")
                ),
                Arrays.asList(firstCrack, custom)
        );
    }
}
