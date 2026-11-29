package uk.dystopiaowo.artisanmobile.profile

import java.util.UUID

class DeviceProfileFormatException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

object DeviceProfileJsonCodec {
    private const val SUPPORTED_SCHEMA_VERSION = 1

    @JvmStatic
    fun currentSchemaVersion(): Int = SUPPORTED_SCHEMA_VERSION

    @JvmStatic
    fun parse(json: String): DeviceProfile {
        try {
            val root = JsonParser(json).parse().requireObject("root")
            val schemaVersion = root.requiredInt("schemaVersion")
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                invalid("schemaVersion $schemaVersion is not supported")
            }

            val transport = root.requiredObject("transport")
            val transportKind = parseEnum<TransportKind>(transport.requiredString("kind"), "transport.kind")
            val serviceUuid = transport.requiredString("serviceUuid")
            validateUuid(serviceUuid)

            val protocol = root.requiredObject("protocol")
            val protocolKind = parseEnum<ProtocolKind>(protocol.requiredString("kind"), "protocol.kind")
            val responseTimeoutMs = protocol.requiredLong("responseTimeoutMs")
            if (responseTimeoutMs <= 0) invalid("protocol.responseTimeoutMs must be greater than zero")

            val channels = root.requiredArray("channels").values.mapIndexed { index, value ->
                val channel = value.requireObject("channels[$index]")
                ChannelProfile(
                    id = channel.requiredString("id"),
                    slaveId = channel.requiredInt("slaveId").also {
                        if (it !in 1..247) invalid("channels[$index].slaveId must be between 1 and 247")
                    },
                    registerAddress = channel.requiredInt("registerAddress").also {
                        if (it !in 0..0xFFFF) invalid("channels[$index].registerAddress must be between 0 and 65535")
                    },
                    quantity = channel.requiredInt("quantity").also {
                        if (it !in 1..125) invalid("channels[$index].quantity must be between 1 and 125")
                    },
                    scale = channel.requiredDouble("scale"),
                    unit = channel.optionalString("unit"),
                )
            }
            if (channels.isEmpty()) invalid("channels must contain at least one channel")
            if (channels.map(ChannelProfile::id).toSet().size != channels.size) {
                invalid("channels.id values must be unique")
            }

            val discovery = root.fields["discovery"]?.requireObject("discovery")
            val pollingIntervalMs = root.requiredLong("pollingIntervalMs")
            if (pollingIntervalMs <= 0) invalid("pollingIntervalMs must be greater than zero")

            return DeviceProfile(
                id = root.requiredString("id"),
                displayName = root.requiredString("displayName"),
                transport = TransportProfile(transportKind, serviceUuid),
                discovery = DiscoveryProfile(discovery?.optionalString("namePrefix")),
                protocol = ProtocolProfile(protocolKind, responseTimeoutMs),
                channels = channels,
                pollingIntervalMs = pollingIntervalMs,
            )
        } catch (error: DeviceProfileFormatException) {
            throw error
        } catch (error: Exception) {
            throw DeviceProfileFormatException("Invalid device profile JSON: ${error.message}", error)
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(value: String, field: String): T =
        try {
            enumValueOf<T>(value)
        } catch (error: IllegalArgumentException) {
            invalid("$field has unsupported value '$value'")
        }

    private fun validateUuid(value: String) {
        try {
            if (UUID.fromString(value).toString().equals(value, ignoreCase = true).not()) {
                invalid("transport.serviceUuid must be a canonical UUID")
            }
        } catch (error: IllegalArgumentException) {
            invalid("transport.serviceUuid must be a canonical UUID")
        }
    }
}

private sealed class JsonValue {
    data class JsonObject(val fields: Map<String, JsonValue>) : JsonValue()
    data class JsonArray(val values: List<JsonValue>) : JsonValue()
    data class JsonString(val value: String) : JsonValue()
    data class JsonNumber(val raw: String) : JsonValue()
    data class JsonBoolean(val value: Boolean) : JsonValue()
    data object JsonNull : JsonValue()
}

private class JsonParser(private val input: String) {
    private var position = 0

    fun parse(): JsonValue {
        skipWhitespace()
        val value = parseValue()
        skipWhitespace()
        if (position != input.length) fail("unexpected content at position $position")
        return value
    }

    private fun parseValue(): JsonValue {
        skipWhitespace()
        if (position >= input.length) fail("unexpected end of JSON")
        return when (input[position]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> JsonValue.JsonString(parseString())
            't' -> parseLiteral("true", JsonValue.JsonBoolean(true))
            'f' -> parseLiteral("false", JsonValue.JsonBoolean(false))
            'n' -> parseLiteral("null", JsonValue.JsonNull)
            '-', in '0'..'9' -> parseNumber()
            else -> fail("unexpected character '${input[position]}' at position $position")
        }
    }

    private fun parseObject(): JsonValue.JsonObject {
        expect('{')
        skipWhitespace()
        val fields = linkedMapOf<String, JsonValue>()
        if (consume('}')) return JsonValue.JsonObject(fields)
        while (true) {
            skipWhitespace()
            if (position >= input.length || input[position] != '"') fail("object key must be a string")
            val key = parseString()
            if (fields.containsKey(key)) fail("duplicate object key '$key'")
            skipWhitespace()
            expect(':')
            fields[key] = parseValue()
            skipWhitespace()
            if (consume('}')) return JsonValue.JsonObject(fields)
            expect(',')
        }
    }

    private fun parseArray(): JsonValue.JsonArray {
        expect('[')
        skipWhitespace()
        val values = mutableListOf<JsonValue>()
        if (consume(']')) return JsonValue.JsonArray(values)
        while (true) {
            values += parseValue()
            skipWhitespace()
            if (consume(']')) return JsonValue.JsonArray(values)
            expect(',')
        }
    }

    private fun parseString(): String {
        expect('"')
        val result = StringBuilder()
        while (position < input.length) {
            when (val character = input[position++]) {
                '"' -> return result.toString()
                '\\' -> {
                    if (position >= input.length) fail("unterminated escape sequence")
                    when (val escaped = input[position++]) {
                        '"', '\\', '/' -> result.append(escaped)
                        'b' -> result.append('\b')
                        'f' -> result.append('\u000C')
                        'n' -> result.append('\n')
                        'r' -> result.append('\r')
                        't' -> result.append('\t')
                        'u' -> result.append(parseUnicodeEscape())
                        else -> fail("unsupported escape sequence \\$escaped")
                    }
                }
                in '\u0000'..'\u001F' -> fail("control character in string")
                else -> result.append(character)
            }
        }
        fail("unterminated string")
    }

    private fun parseUnicodeEscape(): Char {
        if (position + 4 > input.length) fail("incomplete unicode escape")
        val hex = input.substring(position, position + 4)
        position += 4
        return hex.toIntOrNull(16)?.toChar() ?: fail("invalid unicode escape")
    }

    private fun parseNumber(): JsonValue.JsonNumber {
        val start = position
        if (consume('-')) Unit
        if (consume('0')) {
            if (position < input.length && input[position].isDigit()) fail("leading zero in number")
        } else {
            requireDigits("number")
        }
        if (consume('.')) requireDigits("fraction")
        if (position < input.length && (input[position] == 'e' || input[position] == 'E')) {
            position++
            if (position < input.length && (input[position] == '+' || input[position] == '-')) position++
            requireDigits("exponent")
        }
        return JsonValue.JsonNumber(input.substring(start, position))
    }

    private fun requireDigits(part: String) {
        val start = position
        while (position < input.length && input[position].isDigit()) position++
        if (start == position) fail("$part requires at least one digit")
    }

    private fun parseLiteral(expected: String, value: JsonValue): JsonValue {
        if (!input.startsWith(expected, position)) fail("expected $expected")
        position += expected.length
        return value
    }

    private fun expect(expected: Char) {
        if (position >= input.length || input[position] != expected) {
            fail("expected '$expected' at position $position")
        }
        position++
    }

    private fun consume(value: Char): Boolean {
        if (position < input.length && input[position] == value) {
            position++
            return true
        }
        return false
    }

    private fun skipWhitespace() {
        while (position < input.length && input[position].isWhitespace()) position++
    }

    private fun fail(message: String): Nothing = throw DeviceProfileFormatException(message)
}

private fun JsonValue.requireObject(path: String): JsonValue.JsonObject =
    this as? JsonValue.JsonObject ?: invalid("$path must be an object")

private fun JsonValue.JsonObject.requiredObject(key: String): JsonValue.JsonObject =
    required(key).requireObject(key)

private fun JsonValue.JsonObject.requiredArray(key: String): JsonValue.JsonArray =
    required(key) as? JsonValue.JsonArray ?: invalid("$key must be an array")

private fun JsonValue.JsonObject.requiredString(key: String): String =
    (required(key) as? JsonValue.JsonString)?.value?.takeIf(String::isNotBlank)
        ?: invalid("$key must be a non-blank string")

private fun JsonValue.JsonObject.optionalString(key: String): String? = when (val value = fields[key]) {
    null, JsonValue.JsonNull -> null
    is JsonValue.JsonString -> value.value
    else -> invalid("$key must be a string or null")
}

private fun JsonValue.JsonObject.requiredInt(key: String): Int {
    val value = required(key) as? JsonValue.JsonNumber ?: invalid("$key must be an integer")
    val parsed = value.raw.toLongOrNull() ?: invalid("$key must be an integer")
    return parsed.toInt().also {
        if (parsed != it.toLong()) invalid("$key is outside the supported integer range")
    }
}

private fun JsonValue.JsonObject.requiredLong(key: String): Long {
    val value = required(key) as? JsonValue.JsonNumber ?: invalid("$key must be an integer")
    return value.raw.toLongOrNull() ?: invalid("$key must be an integer")
}

private fun JsonValue.JsonObject.requiredDouble(key: String): Double {
    val value = required(key) as? JsonValue.JsonNumber ?: invalid("$key must be a number")
    return value.raw.toDoubleOrNull()?.takeIf(Double::isFinite)
        ?: invalid("$key must be a finite number")
}

private fun JsonValue.JsonObject.required(key: String): JsonValue =
    fields[key] ?: invalid("$key is required")

private fun invalid(message: String): Nothing = throw DeviceProfileFormatException(message)
