package uk.dystopiaowo.artisanmobile.profile

import java.io.File
import java.nio.charset.StandardCharsets

data class ImportedDeviceProfile(
    val profile: DeviceProfile,
    val file: File,
)

class DeviceProfileImportException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

/**
 * Validates and stores a user-provided JSON profile without depending on Android UI APIs.
 */
class LocalDeviceProfileImporter {
    fun importJson(
        json: String,
        directory: File,
        existingProfileIds: Set<String>,
    ): ImportedDeviceProfile {
        val profile = DeviceProfileJsonCodec.parse(json)
        if (profile.id in existingProfileIds) {
            throw DeviceProfileImportException("設定檔 ID「${profile.id}」已存在，無法重複匯入")
        }

        if (!directory.exists() && !directory.mkdirs()) {
            throw DeviceProfileImportException("無法建立本機 Profile 資料夾")
        }
        if (!directory.isDirectory) {
            throw DeviceProfileImportException("Profile 儲存位置不是資料夾")
        }

        val destination = nextDestination(directory, profile.id)
        try {
            destination.writeText(json, StandardCharsets.UTF_8)
        } catch (error: Exception) {
            throw DeviceProfileImportException("無法保存 Profile 檔案：${error.message}", error)
        }
        return ImportedDeviceProfile(profile, destination)
    }

    private fun nextDestination(directory: File, profileId: String): File {
        val safeId = profileId
            .replace(UNSAFE_FILENAME_CHARS, "_")
            .trim()
            .ifBlank { "profile" }
        var candidate = File(directory, "$safeId.json")
        var suffix = 2
        while (candidate.exists()) {
            candidate = File(directory, "$safeId-$suffix.json")
            suffix++
        }
        return candidate
    }

    private companion object {
        val UNSAFE_FILENAME_CHARS = Regex("[^A-Za-z0-9._-]")
    }
}
