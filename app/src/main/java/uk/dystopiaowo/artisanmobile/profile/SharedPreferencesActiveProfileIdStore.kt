package uk.dystopiaowo.artisanmobile.profile

import android.content.Context

class SharedPreferencesActiveProfileIdStore(context: Context) : ActiveProfileIdStore {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun read(): String? = preferences.getString(ACTIVE_PROFILE_ID_KEY, null)

    override fun write(profileId: String) {
        preferences.edit().putString(ACTIVE_PROFILE_ID_KEY, profileId).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "artisan_device_profiles"
        const val ACTIVE_PROFILE_ID_KEY = "activeProfileId"
    }
}
