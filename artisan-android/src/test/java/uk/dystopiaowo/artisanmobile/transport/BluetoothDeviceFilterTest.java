package uk.dystopiaowo.artisanmobile.transport;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo;
import uk.dystopiaowo.artisanmobile.profile.DiscoveryProfile;

public class BluetoothDeviceFilterTest {
    @Test
    public void appliesTheActiveProfileMatcherAndPreservesDistinctAddresses() {
        List<BluetoothDeviceInfo> result = BluetoothDeviceFilter.INSTANCE.filter(
                Arrays.asList(
                        new BluetoothDeviceInfo("OTHER", "00:00:00:00:00:01"),
                        new BluetoothDeviceInfo("OLOMO_Z", "00:00:00:00:00:02"),
                        new BluetoothDeviceInfo("OLOMO_A", "00:00:00:00:00:03"),
                        new BluetoothDeviceInfo("OLOMO_A", "00:00:00:00:00:04"),
                        new BluetoothDeviceInfo("OLOMO_Z", "00:00:00:00:00:02")
                ),
                new DiscoveryProfile("OLOMO_")
        );

        assertEquals(
                Arrays.asList("OLOMO_A", "OLOMO_A", "OLOMO_Z"),
                result.stream().map(BluetoothDeviceInfo::getName).toList()
        );
        assertEquals(
                Arrays.asList("00:00:00:00:00:03", "00:00:00:00:00:04", "00:00:00:00:00:02"),
                result.stream().map(BluetoothDeviceInfo::getAddress).toList()
        );
    }

    @Test
    public void aProfileWithoutNamePrefixMatchesEveryDevice() {
        List<BluetoothDeviceInfo> result = BluetoothDeviceFilter.INSTANCE.filter(
                Arrays.asList(
                        new BluetoothDeviceInfo("OTHER", "00:00:00:00:00:01"),
                        new BluetoothDeviceInfo("OLOMO_A", "00:00:00:00:00:02")
                ),
                new DiscoveryProfile(null)
        );

        assertEquals(2, result.size());
    }
}
