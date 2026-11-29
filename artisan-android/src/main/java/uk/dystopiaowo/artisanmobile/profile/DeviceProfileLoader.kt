package uk.dystopiaowo.artisanmobile.profile

import java.io.File

data class LoadedDeviceProfile(
    val source: String,
    val profile: DeviceProfile,
)

data class ProfileLoadFailure(
    val source: String,
    val error: String,
)

data class ProfileLoadBatch(
    val profiles: List<LoadedDeviceProfile>,
    val failures: List<ProfileLoadFailure>,
)

class LocalDeviceProfileLoader {
    fun load(file: File): DeviceProfile =
        DeviceProfileJsonCodec.parse(file.readText(Charsets.UTF_8))

    fun loadDirectory(directory: File): ProfileLoadBatch {
        if (!directory.isDirectory) return ProfileLoadBatch(emptyList(), emptyList())
        val profiles = mutableListOf<LoadedDeviceProfile>()
        val failures = mutableListOf<ProfileLoadFailure>()
        directory.listFiles()
            ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
            ?.sortedBy(File::getName)
            ?.forEach { file ->
                try {
                    profiles += LoadedDeviceProfile(file.name, load(file))
                } catch (error: Exception) {
                    failures += ProfileLoadFailure(
                        source = file.name,
                        error = error.message ?: error::class.simpleName.orEmpty(),
                    )
                }
            }
        return ProfileLoadBatch(profiles, failures)
    }
}

data class ProfileHydrationResult(
    val loadedProfiles: List<DeviceProfile>,
    val failures: List<ProfileLoadFailure>,
    val activeProfile: DeviceProfile,
    val fallbackFromProfileId: String?,
)

class DeviceProfileHydrator @JvmOverloads constructor(
    private val registry: DeviceProfileRegistry,
    private val activeProfileManager: ActiveProfileManager,
    private val loader: LocalDeviceProfileLoader = LocalDeviceProfileLoader(),
) {
    fun hydrateDirectory(directory: File): ProfileHydrationResult {
        val batch = loader.loadDirectory(directory)
        val failures = batch.failures.toMutableList()
        val loadedProfiles = mutableListOf<DeviceProfile>()
        batch.profiles.forEach { loaded ->
            try {
                registry.register(loaded.profile)
                loadedProfiles += loaded.profile
            } catch (error: Exception) {
                failures += ProfileLoadFailure(
                    source = loaded.source,
                    error = error.message ?: error::class.simpleName.orEmpty(),
                )
            }
        }
        val resolution = activeProfileManager.resolveActiveProfile()
        return ProfileHydrationResult(
            loadedProfiles = loadedProfiles,
            failures = failures,
            activeProfile = resolution.activeProfile,
            fallbackFromProfileId = resolution.fallbackFromProfileId,
        )
    }

    fun loadAndActivate(file: File): DeviceProfile =
        activeProfileManager.registerAndActivate(loader.load(file))

    fun loadAndActivateJson(json: String): DeviceProfile =
        activeProfileManager.registerAndActivate(DeviceProfileJsonCodec.parse(json))
}
