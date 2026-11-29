package uk.dystopiaowo.artisanmobile.ui.theme

import android.content.Context

enum class ThemeMode(private val persistedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun persistedValue(): String = persistedValue

    companion object {
        @JvmStatic
        fun fromPersistedValue(value: String?): ThemeMode =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

interface ThemeModeStore {
    fun read(): ThemeMode

    fun write(mode: ThemeMode)
}

class SharedPreferencesThemeModeStore(context: Context) : ThemeModeStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override fun read(): ThemeMode = ThemeMode.fromPersistedValue(
        preferences.getString(KEY_THEME_MODE, null),
    )

    override fun write(mode: ThemeMode) {
        preferences.edit().putString(KEY_THEME_MODE, mode.persistedValue()).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "artisan-theme-preferences"
        const val KEY_THEME_MODE = "themeMode"
    }
}

class ThemeModeController(private val store: ThemeModeStore) {
    private var selectedMode = store.read()

    fun currentMode(): ThemeMode = selectedMode

    fun setMode(mode: ThemeMode) {
        store.write(mode)
        selectedMode = mode
    }
}
