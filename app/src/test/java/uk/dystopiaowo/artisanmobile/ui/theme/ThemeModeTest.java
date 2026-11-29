package uk.dystopiaowo.artisanmobile.ui.theme;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ThemeModeTest {
    @Test
    public void unknownOrMissingPreferenceDefaultsToSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.Companion.fromPersistedValue(null));
        assertEquals(ThemeMode.SYSTEM, ThemeMode.Companion.fromPersistedValue("future"));
    }

    @Test
    public void persistedValuesRoundTrip() {
        for (ThemeMode mode : ThemeMode.values()) {
            assertEquals(mode, ThemeMode.Companion.fromPersistedValue(mode.persistedValue()));
        }
    }

    @Test
    public void controllerRestoresAndPersistsSelectedMode() {
        FakeThemeModeStore store = new FakeThemeModeStore(ThemeMode.DARK);
        ThemeModeController controller = new ThemeModeController(store);

        assertEquals(ThemeMode.DARK, controller.currentMode());

        controller.setMode(ThemeMode.SYSTEM);

        assertEquals(ThemeMode.SYSTEM, controller.currentMode());
        assertEquals(ThemeMode.SYSTEM, store.value);
    }

    private static final class FakeThemeModeStore implements ThemeModeStore {
        private ThemeMode value;

        private FakeThemeModeStore(ThemeMode value) {
            this.value = value;
        }

        @Override
        public ThemeMode read() {
            return value;
        }

        @Override
        public void write(ThemeMode mode) {
            value = mode;
        }
    }
}
