package uk.dystopiaowo.artisanmobile.transport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class SelectedDeviceAddressStateTest {
    @Test
    public void restoresNonBlankAddressForTransportRebinding() {
        assertEquals("AA:BB:CC:DD:EE:FF", SelectedDeviceAddressState.INSTANCE.restore("AA:BB:CC:DD:EE:FF"));
    }

    @Test
    public void ignoresMissingOrBlankSavedAddress() {
        assertNull(SelectedDeviceAddressState.INSTANCE.restore(null));
        assertNull(SelectedDeviceAddressState.INSTANCE.restore("  "));
    }
}
