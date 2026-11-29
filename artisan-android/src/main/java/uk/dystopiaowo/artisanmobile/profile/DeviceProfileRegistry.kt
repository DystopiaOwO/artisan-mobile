package uk.dystopiaowo.artisanmobile.profile

/**
 * Owns the profiles supplied by the host App. It deliberately contains no factory profile so
 * reusable device APIs never expose or select a vendor-specific implementation by default.
 */
class DeviceProfileRegistry @JvmOverloads constructor(
    factoryDefaultProfile: DeviceProfile,
    additionalProfiles: Iterable<DeviceProfile> = emptyList(),
) {
    private val factoryDefaultProfileId = factoryDefaultProfile.id
    private val profilesById = linkedMapOf<String, DeviceProfile>()

    init {
        register(factoryDefaultProfile)
        additionalProfiles.forEach(::register)
    }

    fun register(profile: DeviceProfile) {
        require(profile.id.isNotBlank()) { "Device profile id must not be blank" }
        require(profile.id !in profilesById) {
            "Device profile id already exists: ${profile.id}"
        }
        profilesById[profile.id] = profile
    }

    fun find(profileId: String?): DeviceProfile? = profileId?.let(profilesById::get)

    fun all(): List<DeviceProfile> = profilesById.values.toList()

    fun factoryDefault(): DeviceProfile = profilesById.getValue(factoryDefaultProfileId)
}
