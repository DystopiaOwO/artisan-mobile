package uk.dystopiaowo.artisanmobile.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class DeviceProfileRevisionTest {
    @Test
    public void sameProfileContentHasStableRevisionFingerprint() {
        DeviceProfile first = profile("OLOMO", 0.1);
        DeviceProfile sameContent = profile("OLOMO", 0.1);

        assertEquals(DeviceProfileRevision.fingerprint(first), DeviceProfileRevision.fingerprint(sameContent));
        assertEquals(64, DeviceProfileRevision.fingerprint(first).length());
    }

    @Test
    public void differentProfileContentGetsDifferentRevisionEvenWithSameJsonSchema() {
        DeviceProfile first = profile("OLOMO", 0.1);
        DeviceProfile changedScale = profile("OLOMO", 0.2);

        assertNotEquals(DeviceProfileJsonCodec.currentSchemaVersion(), 0);
        assertNotEquals(
                DeviceProfileRevision.fingerprint(first),
                DeviceProfileRevision.fingerprint(changedScale)
        );
    }

    private DeviceProfile profile(String id, double scale) {
        return new DeviceProfile(
                id,
                "OLOMO 公板",
                new TransportProfile(
                        TransportKind.BLUETOOTH_CLASSIC_SPP,
                        "00001101-0000-1000-8000-00805f9b34fb"
                ),
                new DiscoveryProfile("OLOMO_"),
                new ProtocolProfile(ProtocolKind.MODBUS_RTU, 400L),
                java.util.Collections.singletonList(
                        new ChannelProfile("bt", 1, 4096, 1, scale, "°C")
                ),
                3_000L
        );
    }
}
