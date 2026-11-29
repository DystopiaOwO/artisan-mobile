package uk.dystopiaowo.artisanmobile.profile

/** Canonical JSON snapshot stored with every roast Session. */
object DeviceProfileSnapshotJson {
    fun encode(profile: DeviceProfile): String = buildString {
        append('{')
        append("\"schemaVersion\":").append(DeviceProfileJsonCodec.currentSchemaVersion()).append(',')
        append("\"id\":").appendJsonString(profile.id).append(',')
        append("\"displayName\":").appendJsonString(profile.displayName).append(',')
        append("\"transport\":{")
        append("\"kind\":").appendJsonString(profile.transport.kind.name).append(',')
        append("\"serviceUuid\":").appendJsonString(profile.transport.serviceUuid)
        append("},")
        append("\"discovery\":{")
        append("\"namePrefix\":")
        if (profile.discovery.namePrefix == null) append("null") else appendJsonString(profile.discovery.namePrefix)
        append("},")
        append("\"protocol\":{")
        append("\"kind\":").appendJsonString(profile.protocol.kind.name).append(',')
        append("\"responseTimeoutMs\":").append(profile.protocol.responseTimeoutMs)
        append("},")
        append("\"channels\":[")
        profile.channels.forEachIndexed { index, channel ->
            if (index > 0) append(',')
            append('{')
            append("\"id\":").appendJsonString(channel.id).append(',')
            append("\"slaveId\":").append(channel.slaveId).append(',')
            append("\"registerAddress\":").append(channel.registerAddress).append(',')
            append("\"quantity\":").append(channel.quantity).append(',')
            append("\"scale\":").append(channel.scale).append(',')
            append("\"unit\":")
            if (channel.unit == null) append("null") else appendJsonString(channel.unit)
            append('}')
        }
        append("],")
        append("\"pollingIntervalMs\":").append(profile.pollingIntervalMs)
        append('}')
    }

    private fun StringBuilder.appendJsonString(value: String): StringBuilder {
        append('"')
        value.forEach { character ->
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character.code < 0x20) {
                    append("\\u").append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
        append('"')
        return this
    }
}
