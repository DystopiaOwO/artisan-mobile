package uk.dystopiaowo.artisanmobile.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class LocalDeviceProfileImporterTest {
    private static final String SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB";

    @Test
    public void validatesAndStoresAProfileUsingAUniqueLocalFile() throws IOException {
        File directory = Files.createTempDirectory("artisan-import").toFile();
        String json = profileJson("sample");
        try {
            ImportedDeviceProfile imported = new LocalDeviceProfileImporter().importJson(
                    json,
                    directory,
                    Collections.emptySet());

            assertEquals("sample", imported.getProfile().getId());
            assertTrue(imported.getFile().isFile());
            assertEquals(json, new String(
                    Files.readAllBytes(imported.getFile().toPath()),
                    StandardCharsets.UTF_8));
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    public void rejectsDuplicateProfileIdBeforeWritingAFile() throws IOException {
        File directory = Files.createTempDirectory("artisan-import").toFile();
        try {
            expectImportError(() -> new LocalDeviceProfileImporter().importJson(
                    profileJson("sample"),
                    directory,
                    Collections.singleton("sample")));
            assertEquals(0, directory.listFiles().length);
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    public void reportsMalformedProfileWithoutCreatingAFile() throws IOException {
        File directory = Files.createTempDirectory("artisan-import").toFile();
        try {
            expectFormatError(() -> new LocalDeviceProfileImporter().importJson(
                    "{\"schemaVersion\":1}",
                    directory,
                    Collections.emptySet()));
            assertEquals(0, directory.listFiles().length);
        } finally {
            deleteTree(directory);
        }
    }

    private static String profileJson(String id) {
        return "{"
                + "\"schemaVersion\":1,"
                + "\"id\":\"" + id + "\"," 
                + "\"displayName\":\"Sample Roaster\","
                + "\"transport\":{\"kind\":\"BLUETOOTH_CLASSIC_SPP\",\"serviceUuid\":\"" + SPP_UUID + "\"},"
                + "\"protocol\":{\"kind\":\"MODBUS_RTU\",\"responseTimeoutMs\":400},"
                + "\"channels\":["
                + "{\"id\":\"channel-1\",\"slaveId\":1,\"registerAddress\":4096,\"quantity\":1,\"scale\":0.1,\"unit\":\"°C\"}"
                + "],"
                + "\"pollingIntervalMs\":3000"
                + "}";
    }

    private static void expectImportError(ThrowingRunnable action) {
        try {
            action.run();
        } catch (DeviceProfileImportException expected) {
            return;
        } catch (Exception error) {
            throw new AssertionError(error);
        }
        throw new AssertionError("Expected DeviceProfileImportException");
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
}
