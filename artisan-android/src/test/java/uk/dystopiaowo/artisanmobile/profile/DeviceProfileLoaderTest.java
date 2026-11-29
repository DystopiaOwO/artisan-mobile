package uk.dystopiaowo.artisanmobile.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.Test;

public class DeviceProfileLoaderTest {
    private static final String SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB";

    @Test
    public void parsesVersionedProfileAndValidatesAllCoreFields() {
        DeviceProfile profile = DeviceProfileJsonCodec.parse(profileJson("sample", "SAMPLE_"));

        assertEquals("sample", profile.getId());
        assertEquals("Sample Roaster", profile.getDisplayName());
        assertEquals(TransportKind.BLUETOOTH_CLASSIC_SPP, profile.getTransport().getKind());
        assertEquals(ProtocolKind.MODBUS_RTU, profile.getProtocol().getKind());
        assertEquals(400L, profile.getProtocol().getResponseTimeoutMs());
        assertEquals(3000L, profile.getPollingIntervalMs());
        assertEquals("SAMPLE_", profile.getDiscovery().getNamePrefix());
        assertEquals(2, profile.getChannels().size());
        assertEquals(1, profile.getChannels().get(0).getSlaveId());
        assertEquals(0x1000, profile.getChannels().get(0).getRegisterAddress());
        assertEquals(0.1, profile.getChannels().get(0).getScale(), 0.00001);
    }

    @Test
    public void rejectsUnsupportedVersionAndInvalidFields() {
        expectFormatError(() -> DeviceProfileJsonCodec.parse(profileJson("sample", "SAMPLE_")
                .replace("\"schemaVersion\":1", "\"schemaVersion\":2")));
        expectFormatError(() -> DeviceProfileJsonCodec.parse(profileJson("sample", "SAMPLE_")
                .replace(SPP_UUID, "not-a-uuid")));
        expectFormatError(() -> DeviceProfileJsonCodec.parse(profileJson("sample", "SAMPLE_")
                .replace("\"slaveId\":1", "\"slaveId\":0")));
        expectFormatError(() -> DeviceProfileJsonCodec.parse(profileJson("sample", "SAMPLE_")
                .replace("\"id\":\"channel-2\"", "\"id\":\"channel-1\"")));
    }

    @Test
    public void hydratesAvailableProfilesAndRestoresPersistedActiveProfile() throws IOException {
        File directory = Files.createTempDirectory("artisan-profiles").toFile();
        try {
            Files.write(new File(directory, "sample.json").toPath(), profileJson("sample", "SAMPLE_")
                    .getBytes(StandardCharsets.UTF_8));
            Files.write(new File(directory, "broken.json").toPath(), "{\"schemaVersion\":1}"
                    .getBytes(StandardCharsets.UTF_8));

            FakeStore store = new FakeStore("sample");
            DeviceProfileRegistry registry = new DeviceProfileRegistry(factoryProfile());
            ActiveProfileManager manager = new ActiveProfileManager(registry, store);
            ProfileHydrationResult result = new DeviceProfileHydrator(registry, manager)
                    .hydrateDirectory(directory);

            assertEquals(1, result.getLoadedProfiles().size());
            assertEquals(1, result.getFailures().size());
            assertEquals("sample", result.getActiveProfile().getId());
            assertEquals("sample", store.value);
            assertEquals("sample", registry.find("sample").getId());
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    public void invalidPersistedProfileFallsBackToHostDefaultDuringHydration() throws IOException {
        File directory = Files.createTempDirectory("artisan-profiles").toFile();
        try {
            Files.write(new File(directory, "sample.json").toPath(), profileJson("sample", "SAMPLE_")
                    .getBytes(StandardCharsets.UTF_8));
            FakeStore store = new FakeStore("missing-profile");
            DeviceProfileRegistry registry = new DeviceProfileRegistry(factoryProfile());
            ActiveProfileManager manager = new ActiveProfileManager(registry, store);

            ProfileHydrationResult result = new DeviceProfileHydrator(registry, manager)
                    .hydrateDirectory(directory);

            assertEquals("factory", result.getActiveProfile().getId());
            assertEquals("factory", store.value);
            assertEquals(0, result.getFailures().size());
            assertEquals("missing-profile", result.getFallbackFromProfileId());
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    public void invalidPersistedProfileFileFallsBackToHostDefaultAndReportsRequestedId() throws IOException {
        File directory = Files.createTempDirectory("artisan-profiles").toFile();
        try {
            Files.write(new File(directory, "sample.json").toPath(), "{\"schemaVersion\":1}"
                    .getBytes(StandardCharsets.UTF_8));
            FakeStore store = new FakeStore("sample");
            DeviceProfileRegistry registry = new DeviceProfileRegistry(factoryProfile());
            ActiveProfileManager manager = new ActiveProfileManager(registry, store);

            ProfileHydrationResult result = new DeviceProfileHydrator(registry, manager)
                    .hydrateDirectory(directory);

            assertEquals("factory", result.getActiveProfile().getId());
            assertEquals("factory", store.value);
            assertEquals("sample", result.getFallbackFromProfileId());
            assertEquals(1, result.getFailures().size());
            assertEquals("sample.json", result.getFailures().get(0).getSource());
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    public void loadAndActivateImmediatelyPersistsNewProfile() {
        FakeStore store = new FakeStore(null);
        DeviceProfileRegistry registry = new DeviceProfileRegistry(factoryProfile());
        ActiveProfileManager manager = new ActiveProfileManager(registry, store);
        DeviceProfileHydrator hydrator = new DeviceProfileHydrator(registry, manager);

        DeviceProfile active = hydrator.loadAndActivateJson(profileJson("sample", "SAMPLE_"));

        assertEquals("sample", active.getId());
        assertEquals("sample", manager.activeProfile().getId());
        assertEquals("sample", store.value);
    }

    private static DeviceProfile factoryProfile() {
        return new DeviceProfile(
                "factory",
                "Host factory profile",
                new TransportProfile(TransportKind.BLUETOOTH_CLASSIC_SPP, SPP_UUID),
                new DiscoveryProfile(null)
        );
    }

    private static String profileJson(String id, String namePrefix) {
        return "{"
                + "\"schemaVersion\":1,"
                + "\"id\":\"" + id + "\","
                + "\"displayName\":\"Sample Roaster\","
                + "\"transport\":{\"kind\":\"BLUETOOTH_CLASSIC_SPP\",\"serviceUuid\":\"" + SPP_UUID + "\"},"
                + "\"discovery\":{\"namePrefix\":\"" + namePrefix + "\"},"
                + "\"protocol\":{\"kind\":\"MODBUS_RTU\",\"responseTimeoutMs\":400},"
                + "\"channels\":["
                + "{\"id\":\"channel-1\",\"slaveId\":1,\"registerAddress\":4096,\"quantity\":1,\"scale\":0.1,\"unit\":\"°C\"},"
                + "{\"id\":\"channel-2\",\"slaveId\":2,\"registerAddress\":4096,\"quantity\":1,\"scale\":0.1,\"unit\":\"°C\"}"
                + "],"
                + "\"pollingIntervalMs\":3000"
                + "}";
    }

    private static void expectFormatError(ThrowingRunnable action) {
        try {
            action.run();
        } catch (DeviceProfileFormatException expected) {
            return;
        } catch (Exception error) {
            throw new AssertionError(error);
        }
        throw new AssertionError("Expected DeviceProfileFormatException");
    }

    private static void deleteTree(File directory) {
        File[] files = directory.listFiles();
        if (files != null) {
            Arrays.stream(files).forEach(file -> {
                if (file.isDirectory()) deleteTree(file);
                else assertTrue(file.delete());
            });
        }
        assertTrue(directory.delete());
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class FakeStore implements ActiveProfileIdStore {
        private String value;

        private FakeStore(String value) {
            this.value = value;
        }

        @Override
        public String read() {
            return value;
        }

        @Override
        public void write(String profileId) {
            value = profileId;
        }
    }
}
