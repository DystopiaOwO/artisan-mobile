package uk.dystopiaowo.artisanmobile.profile

interface ActiveProfileIdStore {
    fun read(): String?

    fun write(profileId: String)
}

data class ActiveProfileResolution(
    val activeProfile: DeviceProfile,
    val fallbackFromProfileId: String?,
)

class ActiveProfileManager(
    private val registry: DeviceProfileRegistry,
    private val store: ActiveProfileIdStore,
) {
    fun activeProfile(): DeviceProfile = resolveActiveProfile().activeProfile

    fun resolveActiveProfile(): ActiveProfileResolution {
        val persistedProfileId = store.read()
        val persistedProfile = registry.find(persistedProfileId)
        if (persistedProfile != null) {
            return ActiveProfileResolution(
                activeProfile = persistedProfile,
                fallbackFromProfileId = null,
            )
        }

        val fallback = registry.factoryDefault()
        store.write(fallback.id)
        return ActiveProfileResolution(
            activeProfile = fallback,
            fallbackFromProfileId = persistedProfileId?.takeIf(String::isNotBlank),
        )
    }

    fun selectProfile(profileId: String): DeviceProfile {
        val profile = registry.find(profileId) ?: throw UnknownDeviceProfileException(profileId)
        store.write(profile.id)
        return profile
    }

    fun registerAndActivate(profile: DeviceProfile): DeviceProfile {
        registry.register(profile)
        return selectProfile(profile.id)
    }
}

class UnknownDeviceProfileException(profileId: String) :
    IllegalArgumentException("Unknown device profile: $profileId")
