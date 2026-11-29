package uk.dystopiaowo.artisanmobile.profile;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ActiveProfileManagerTest {
    private static final String SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB";

    @Test
    public void firstLaunchUsesAndPersistsHostFactoryDefault() {
        FakeStore store = new FakeStore(null);
        ActiveProfileManager manager = new ActiveProfileManager(new DeviceProfileRegistry(factoryProfile()), store);

        assertEquals("factory", manager.activeProfile().getId());
        assertEquals("factory", store.value);
    }

    @Test
    public void validPersistedProfileIsRestored() {
        DeviceProfile custom = customProfile();
        DeviceProfileRegistry registry = new DeviceProfileRegistry(factoryProfile());
        registry.register(custom);
        ActiveProfileManager manager = new ActiveProfileManager(registry, new FakeStore(custom.getId()));

        assertEquals(custom.getId(), manager.activeProfile().getId());
    }

    @Test
    public void invalidPersistedProfileFallsBackToHostDefault() {
        FakeStore store = new FakeStore("removed-profile");
        ActiveProfileManager manager = new ActiveProfileManager(new DeviceProfileRegistry(factoryProfile()), store);

        ActiveProfileResolution resolution = manager.resolveActiveProfile();

        assertEquals("factory", resolution.getActiveProfile().getId());
        assertEquals("removed-profile", resolution.getFallbackFromProfileId());
        assertEquals("factory", store.value);
    }

    @Test
    public void registeringAndActivatingProfilePersistsItAsTheNewDefault() {
        FakeStore store = new FakeStore(null);
        ActiveProfileManager manager = new ActiveProfileManager(new DeviceProfileRegistry(factoryProfile()), store);

        DeviceProfile active = manager.registerAndActivate(customProfile());

        assertEquals("sample", active.getId());
        assertEquals("sample", store.value);
    }

    @Test
    public void selectingProfilePersistsManualSwitch() {
        DeviceProfile custom = customProfile();
        DeviceProfileRegistry registry = new DeviceProfileRegistry(factoryProfile());
        registry.register(custom);
        FakeStore store = new FakeStore("factory");
        ActiveProfileManager manager = new ActiveProfileManager(registry, store);

        assertEquals(custom.getId(), manager.selectProfile(custom.getId()).getId());
        assertEquals(custom.getId(), store.value);
    }

    private static DeviceProfile factoryProfile() {
        return new DeviceProfile(
                "factory",
                "Host factory profile",
                new TransportProfile(TransportKind.BLUETOOTH_CLASSIC_SPP, SPP_UUID),
                new DiscoveryProfile(null)
        );
    }

    private static DeviceProfile customProfile() {
        return new DeviceProfile(
                "sample",
                "Sample device",
                new TransportProfile(TransportKind.BLUETOOTH_CLASSIC_SPP, SPP_UUID),
                new DiscoveryProfile("SAMPLE_")
        );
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
