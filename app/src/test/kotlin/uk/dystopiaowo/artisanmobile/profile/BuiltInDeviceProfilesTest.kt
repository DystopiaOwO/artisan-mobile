package uk.dystopiaowo.artisanmobile.profile

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.transport.BluetoothDeviceFilter

class BuiltInDeviceProfilesTest {
    @Test
    fun bondedOlomoNamesWithHyphensOrUnderscoresAreVisible() {
        val alog = alogFixtureText()
        // Identifiers are synthetic; the brand prefix remains valid for discovery.
        val recordedDeviceName = pythonStringField(alog, "device_name")
        assertEquals("00000000-0000-4000-8000-000000000001", pythonStringField(alog, "roastUUID"))
        assertEquals("00000000-0000-4000-8000-000000000001", pythonStringField(alog, "session_id"))
        assertEquals("OLOMO-TEST-DEVICE", recordedDeviceName)
        assertEquals("OLOMO-TEST-DEVICE", pythonStringField(alog, "roastertype"))

        listOf(recordedDeviceName, "OLOMO-0000002", "OLOMO_0000001").forEach { name ->
            assertTrue("Expected $name to match", BuiltInDeviceProfiles.OLOMO.discovery.matches(name))
        }
    }

    @Test
    fun unrelatedBondedDevicesAreExcluded() {
        listOf("Bluetooth Headphones", "OTHER", "OTHER-OLOMO-0000002", "").forEach { name ->
            assertFalse("Expected $name to be excluded", BuiltInDeviceProfiles.OLOMO.discovery.matches(name))
        }
    }

    @Test
    fun syntheticBondedDeviceListUsesTheActiveProfileMatcher() {
        val devices = listOf(
            BluetoothDeviceInfo("OTHER", "01"),
            BluetoothDeviceInfo("OLOMO-TEST-DEVICE", "02"),
            BluetoothDeviceInfo("OLOMO_0000001", "03"),
        )
        assertEquals(
            listOf("OLOMO-TEST-DEVICE", "OLOMO_0000001"),
            BluetoothDeviceFilter.filter(devices, BuiltInDeviceProfiles.OLOMO.discovery).map { it.name },
        )
        assertEquals(
            listOf("OTHER"),
            BluetoothDeviceFilter.filter(devices, DiscoveryProfile("OTHER")).map { it.name },
        )
    }

    @Test
    fun realAlogFixturePreservesTheRoastGapEventsAndDrop() {
        val alog = alogFixtureText()
        val timeValues = pythonFloatList(alog, "timex")
        val channelOne = pythonFloatList(alog, "temp1")
        val channelTwo = pythonFloatList(alog, "temp2")
        assertEquals(timeValues.size, channelOne.size)
        assertEquals(timeValues.size, channelTwo.size)
        assertTrue(timeValues.zipWithNext().any { (before, after) ->
            before in 182.0..183.0 && after in 310.0..311.0
        })
        assertTrue(channelOne.last() < channelOne[channelOne.lastIndex - 1] - 10.0)
        assertTrue(channelTwo.last() < channelTwo[channelTwo.lastIndex - 1] - 10.0)

        listOf("charge", "dry_end", "first_crack_start", "drop").forEach { eventType ->
            assertTrue("Expected $eventType in the real .alog", alog.contains("'type_id': '$eventType'"))
        }
        val dropElapsedMs = checkNotNull(
            Regex("'type_id': 'drop'[^}]*?'elapsed_ms': (\\d+)").find(alog),
        ).groupValues[1].toLong()
        assertTrue(dropElapsedMs in 535_000L..537_000L)
    }

    @Test
    fun redactedAlogFixtureMatchesExpectedFile() {
        val bytes = checkNotNull(
            javaClass.getResourceAsStream("/fixtures/olomo-recording-redacted.alog"),
        ).use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("776424969a79158ee7087f9e7dfe288065e55fb11c35088cd37432af47be3c79", digest)
    }

    private fun alogFixtureText(): String = checkNotNull(
        javaClass.getResourceAsStream("/fixtures/olomo-recording-redacted.alog"),
    ).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun pythonStringField(content: String, key: String): String = checkNotNull(
        Regex("'${Regex.escape(key)}'\\s*:\\s*'([^']*)'").find(content),
    ) { "Missing .alog string field '$key'" }.groupValues[1]

    private fun pythonFloatList(content: String, key: String): List<Double> {
        val field = checkNotNull(
            Regex("'${Regex.escape(key)}'\\s*:\\s*\\[([^]]*)]").find(content),
        ) { "Missing .alog list field '$key'" }.groupValues[1]
        return field.split(',').map(String::trim).filter(String::isNotEmpty).map(String::toDouble)
    }
}
