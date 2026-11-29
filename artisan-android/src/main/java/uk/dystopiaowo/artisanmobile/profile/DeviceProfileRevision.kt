package uk.dystopiaowo.artisanmobile.profile

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Stable revision identity for the active DeviceProfile content.
 *
 * This is deliberately different from DeviceProfileJsonCodec's schema version:
 * changing profile values produces a new revision even while the JSON schema
 * remains unchanged.
 */
object DeviceProfileRevision {
    @JvmStatic
    fun fingerprint(profile: DeviceProfile): String {
        val canonical = buildString {
            appendPart(profile.id)
            appendPart(profile.displayName)
            appendPart(profile.transport.kind.name)
            appendPart(profile.transport.serviceUuid.lowercase())
            appendPart(profile.discovery.namePrefix)
            appendPart(profile.protocol.kind.name)
            appendPart(profile.protocol.responseTimeoutMs)
            appendPart(profile.pollingIntervalMs)
            appendPart(profile.channels.size)
            profile.channels.forEach { channel ->
                appendPart(channel.id)
                appendPart(channel.slaveId)
                appendPart(channel.registerAddress)
                appendPart(channel.quantity)
                appendPart(channel.scale)
                appendPart(channel.unit)
            }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
            .joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    private fun StringBuilder.appendPart(value: Any?) {
        val text = value?.toString() ?: "<null>"
        append(text.length).append(':').append(text).append('|')
    }
}
