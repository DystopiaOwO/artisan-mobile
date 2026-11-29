package uk.dystopiaowo.artisanmobile.roast

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64

/** Channel identity and display-unit snapshot captured with a completed roast. */
data class RoastSessionChannelMetadata(
    val channelId: String,
    val unit: String? = null,
) {
    init {
        require(channelId.isNotBlank()) { "channelId must not be blank" }
    }
}

/** The complete, device-independent record persisted for one completed roast. */
data class RoastSessionRecord(
    val sessionId: String,
    val snapshot: RoastSessionSnapshot,
    val channelMetadata: List<RoastSessionChannelMetadata>,
    val events: List<RoastEvent> = emptyList(),
) {
    init {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        require(snapshot.status == RoastSessionStatus.STOPPED) {
            "only completed (STOPPED) sessions can be persisted"
        }
        require(snapshot.profile != null) { "completed session must contain profile metadata" }
        val start = requireNotNull(snapshot.startTimeMillis)
        val end = requireNotNull(snapshot.endTimeMillis)
        require(end >= start) { "session end must not precede session start" }
        require(snapshot.elapsedMillis >= 0) { "session elapsedMillis must not be negative" }
        snapshot.samples.forEach { sample ->
            require(sample.elapsedMillis >= 0) { "sample elapsedMillis must not be negative" }
        }
        require(channelMetadata.map { it.channelId }.distinct().size == channelMetadata.size) {
            "channel metadata channel ids must be unique"
        }
        val channelIds = channelMetadata.map { it.channelId }.toSet()
        require(snapshot.samples.flatMap { sample -> sample.readings }.all { it.channelId in channelIds }) {
            "channel metadata must cover every sample channel"
        }
        require(events.map { it.id }.distinct().size == events.size) {
            "event ids must be unique"
        }
        events.forEach { event ->
            require(event.elapsedMillis <= snapshot.elapsedMillis) {
                "event must be inside the completed session timeline"
            }
        }
    }
}

data class RoastSessionSaveResult(
    val sessionId: String,
    val saved: Boolean,
    val errorMessage: String? = null,
) {
    init {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        require(saved || !errorMessage.isNullOrBlank()) {
            "a failed save must include an error message"
        }
    }
}

/** Persistence boundary used by Roast Session Core and future history UI. */
interface RoastSessionRepository {
    /** Returns a result instead of throwing so a failed write cannot stop live roasting. */
    fun save(record: RoastSessionRecord): RoastSessionSaveResult

    fun load(sessionId: String): RoastSessionRecord?

    fun list(): List<RoastSessionRecord>
}

/**
 * Versioned, dependency-free wire format for a RoastSessionRecord.
 *
 * Values are UTF-8 URL-safe Base64 where text is needed, so newlines and
 * non-ASCII event notes do not change the line-oriented format. Unknown keys
 * are ignored to allow additive migrations.
 */
object RoastSessionSerializer {
    const val CURRENT_SCHEMA_VERSION = 2

    private const val FORMAT = "artisan-roast-session"
    private const val NULL = "null"
    private const val PRESENT = "present"
    private const val ABSENT = "absent"
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun serialize(record: RoastSessionRecord): String {
        val fields = linkedMapOf<String, String>()
        fields["format"] = FORMAT
        fields["schemaVersion"] = CURRENT_SCHEMA_VERSION.toString()
        fields["sessionId"] = encode(record.sessionId)
        fields["status"] = record.snapshot.status.name
        fields["startTimeMillis"] = requireNotNull(record.snapshot.startTimeMillis).toString()
        fields["endTimeMillis"] = requireNotNull(record.snapshot.endTimeMillis).toString()
        fields["elapsedMillis"] = record.snapshot.elapsedMillis.toString()
        fields["profileId"] = encode(requireNotNull(record.snapshot.profile).profileId)
        fields["profileVersion"] = encode(requireNotNull(record.snapshot.profile).profileVersion)

        fields["channelMetadataCount"] = record.channelMetadata.size.toString()
        record.channelMetadata.forEachIndexed { index, metadata ->
            fields["channelMetadata.$index.channelId"] = encode(metadata.channelId)
            putNullable(fields, "channelMetadata.$index.unit", metadata.unit)
        }

        fields["sampleCount"] = record.snapshot.samples.size.toString()
        record.snapshot.samples.forEachIndexed { sampleIndex, sample ->
            val prefix = "sample.$sampleIndex"
            fields["$prefix.timestampMillis"] = sample.timestampMillis.toString()
            fields["$prefix.elapsedMillis"] = sample.elapsedMillis.toString()
            fields["$prefix.readingCount"] = sample.readings.size.toString()
            sample.readings.forEachIndexed { readingIndex, reading ->
                val readingPrefix = "$prefix.reading.$readingIndex"
                fields["$readingPrefix.channelId"] = encode(reading.channelId)
                putNullable(fields, "$readingPrefix.value", reading.value?.toString())
                putNullable(fields, "$readingPrefix.unit", reading.unit)
                putNullable(fields, "$readingPrefix.error", reading.error)
                putNullable(fields, "$readingPrefix.rawValue", reading.rawValue?.toString())
            }
        }

        fields["eventCount"] = record.events.size.toString()
        record.events.forEachIndexed { index, event ->
            val prefix = "event.$index"
            fields["$prefix.id"] = encode(event.id)
            fields["$prefix.typeId"] = encode(event.type.id)
            fields["$prefix.typeDisplayName"] = encode(event.type.displayName)
            fields["$prefix.typeAllowsMultiple"] = event.type.allowsMultiple.toString()
            fields["$prefix.timestampMillis"] = event.timestampMillis.toString()
            fields["$prefix.elapsedMillis"] = event.elapsedMillis.toString()
            putNullable(fields, "$prefix.note", event.note)
            val temperatures = event.temperatureSnapshot?.values
            if (temperatures == null) {
                fields["$prefix.temperaturePresent"] = ABSENT
            } else {
                fields["$prefix.temperaturePresent"] = PRESENT
                fields["$prefix.temperatureCount"] = temperatures.size.toString()
                temperatures.entries.toList().sortedBy { it.key }.forEachIndexed { temperatureIndex, entry ->
                    fields["$prefix.temperature.$temperatureIndex.channelId"] = encode(entry.key)
                    fields["$prefix.temperature.$temperatureIndex.value"] = entry.value.toString()
                }
            }
        }

        return fields.entries.joinToString(separator = "\n", postfix = "\n") { (key, value) ->
            "$key=$value"
        }
    }

    fun deserialize(content: String): RoastSessionRecord {
        val fields = parseFields(content)
        require(fields["format"] == FORMAT) { "unsupported roast session format" }
        val schemaVersion = fields.requiredInt("schemaVersion")
        require(schemaVersion in 1..CURRENT_SCHEMA_VERSION) {
            "unsupported roast session schema version: $schemaVersion"
        }

        val sessionId = fields.requiredText("sessionId")
        val status = fields.requiredEnum<RoastSessionStatus>("status")
        val startTime = fields.requiredLong("startTimeMillis")
        val endTime = fields.requiredLong("endTimeMillis")
        val elapsed = fields.requiredLong("elapsedMillis")
        val profile = RoastProfileMetadata(
            profileId = fields.requiredText("profileId"),
            profileVersion = fields.requiredText("profileVersion"),
        )

        val samples = readSamples(fields)
        val channelMetadata = if (schemaVersion == 1 && "channelMetadataCount" !in fields) {
            deriveChannelMetadata(samples)
        } else {
            readChannelMetadata(fields)
        }
        val events = readEvents(fields, schemaVersion)

        return RoastSessionRecord(
            sessionId = sessionId,
            snapshot = RoastSessionSnapshot(
                status = status,
                profile = profile,
                startTimeMillis = startTime,
                endTimeMillis = endTime,
                elapsedMillis = elapsed,
                samples = samples,
            ),
            channelMetadata = channelMetadata,
            events = events,
        )
    }

    private fun readChannelMetadata(fields: Map<String, String>): List<RoastSessionChannelMetadata> {
        val count = fields.requiredInt("channelMetadataCount")
        require(count >= 0) { "channel metadata count must not be negative" }
        return (0 until count).map { index ->
            RoastSessionChannelMetadata(
                channelId = fields.requiredText("channelMetadata.$index.channelId"),
                unit = fields.nullableText("channelMetadata.$index.unit"),
            )
        }
    }

    private fun deriveChannelMetadata(
        samples: List<RoastSessionSample>,
    ): List<RoastSessionChannelMetadata> {
        val metadata = linkedMapOf<String, String?>()
        samples.asSequence().flatMap { it.readings.asSequence() }.forEach { reading ->
            metadata.putIfAbsent(reading.channelId, reading.unit)
        }
        return metadata.map { (channelId, unit) -> RoastSessionChannelMetadata(channelId, unit) }
    }

    private fun readSamples(fields: Map<String, String>): List<RoastSessionSample> {
        val count = fields.requiredInt("sampleCount")
        require(count >= 0) { "sample count must not be negative" }
        return (0 until count).map { sampleIndex ->
            val prefix = "sample.$sampleIndex"
            val readingCount = fields.requiredInt("$prefix.readingCount")
            require(readingCount >= 0) { "reading count must not be negative" }
            RoastSessionSample(
                timestampMillis = fields.requiredLong("$prefix.timestampMillis"),
                elapsedMillis = fields.requiredLong("$prefix.elapsedMillis"),
                readings = (0 until readingCount).map { readingIndex ->
                    val readingPrefix = "$prefix.reading.$readingIndex"
                    RoastChannelReading(
                        channelId = fields.requiredText("$readingPrefix.channelId"),
                        value = fields.nullableDouble("$readingPrefix.value"),
                        unit = fields.nullableText("$readingPrefix.unit"),
                        error = fields.nullableText("$readingPrefix.error"),
                        rawValue = fields.nullableInt("$readingPrefix.rawValue"),
                    )
                },
            )
        }
    }

    private fun readEvents(fields: Map<String, String>, schemaVersion: Int): List<RoastEvent> {
        val count = fields.requiredInt("eventCount")
        require(count >= 0) { "event count must not be negative" }
        return (0 until count).map { index ->
            val prefix = "event.$index"
            val typeId = fields.requiredText("$prefix.typeId")
            val displayName = fields.requiredText("$prefix.typeDisplayName")
            val type = RoastEventTypes.BUILT_IN.firstOrNull { it.id == typeId }
                ?: if (typeId.startsWith("custom:")) {
                    RoastEventTypes.custom(typeId.removePrefix("custom:"), displayName)
                } else {
                    throw IllegalArgumentException("unknown roast event type: $typeId")
                }
            if (schemaVersion >= 2) {
                val storedAllowsMultiple = fields["$prefix.typeAllowsMultiple"]?.toBooleanStrictOrNull()
                    ?: throw IllegalArgumentException("missing event type multiplicity")
                require(storedAllowsMultiple == type.allowsMultiple) {
                    "event type multiplicity does not match canonical type"
                }
            }
            val temperatureSnapshot = if (fields["$prefix.temperaturePresent"] == PRESENT) {
                val temperatureCount = fields.requiredInt("$prefix.temperatureCount")
                require(temperatureCount >= 0) { "temperature count must not be negative" }
                RoastEventTemperatureSnapshot(
                    (0 until temperatureCount).associate { temperatureIndex ->
                        fields.requiredText("$prefix.temperature.$temperatureIndex.channelId") to
                            fields.requiredDouble("$prefix.temperature.$temperatureIndex.value")
                    },
                )
            } else {
                null
            }
            RoastEvent(
                id = fields.requiredText("$prefix.id"),
                type = type,
                timestampMillis = fields.requiredLong("$prefix.timestampMillis"),
                elapsedMillis = fields.requiredLong("$prefix.elapsedMillis"),
                temperatureSnapshot = temperatureSnapshot,
                note = fields.nullableText("$prefix.note"),
            )
        }
    }

    private fun putNullable(fields: MutableMap<String, String>, key: String, value: String?) {
        fields[key] = value?.let(::encode) ?: NULL
    }

    private fun encode(value: String): String = encoder.encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun parseFields(content: String): Map<String, String> {
        val fields = linkedMapOf<String, String>()
        content.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val separator = line.indexOf('=')
            require(separator > 0) { "invalid roast session field" }
            val key = line.substring(0, separator)
            require(key !in fields) { "duplicate roast session field: $key" }
            fields[key] = line.substring(separator + 1)
        }
        return fields
    }

    private fun Map<String, String>.requiredText(key: String): String =
        decode(getValue(key)).also { require(it.isNotBlank()) { "$key must not be blank" } }

    private fun Map<String, String>.nullableText(key: String): String? = when (val value = get(key)) {
        null -> null
        NULL -> null
        else -> decode(value)
    }

    private fun Map<String, String>.nullableDouble(key: String): Double? {
        val text = nullableText(key) ?: return null
        return text.toDoubleOrNull()
            ?.also { require(it.isFinite()) { "$key must be finite" } }
            ?: throw IllegalArgumentException("$key must be a double")
    }

    private fun Map<String, String>.nullableInt(key: String): Int? {
        val text = nullableText(key) ?: return null
        return text.toIntOrNull() ?: throw IllegalArgumentException("$key must be an int")
    }

    private fun Map<String, String>.requiredLong(key: String): Long = getValue(key).toLongOrNull()
        ?: throw IllegalArgumentException("$key must be a long")

    private fun Map<String, String>.requiredInt(key: String): Int = getValue(key).toIntOrNull()
        ?: throw IllegalArgumentException("$key must be an int")

    private fun Map<String, String>.requiredDouble(key: String): Double = getValue(key).toDoubleOrNull()
        ?.also { require(it.isFinite()) { "$key must be finite" } }
        ?: throw IllegalArgumentException("$key must be a double")

    private inline fun <reified T : Enum<T>> Map<String, String>.requiredEnum(key: String): T =
        enumValueOf(getValue(key))

    private fun decode(value: String): String = try {
        String(decoder.decode(value), StandardCharsets.UTF_8)
    } catch (error: IllegalArgumentException) {
        throw IllegalArgumentException("invalid encoded roast session value", error)
    }
}

/**
 * Local file implementation. Each record is an independently replaceable file;
 * a broken or partially written record is ignored on read and never prevents
 * other saved sessions from being listed.
 */
class RoastSessionFileRepository @JvmOverloads constructor(
    private val directory: File,
    private val serializer: RoastSessionSerializer = RoastSessionSerializer,
) : RoastSessionRepository {
    private val fileSuffix = ".roast-session"

    override fun save(record: RoastSessionRecord): RoastSessionSaveResult {
        return try {
            val serialized = serializer.serialize(record)
            if (!directory.exists() && !directory.mkdirs()) {
                throw IOException("unable to create persistence directory")
            }
            if (!directory.isDirectory) throw IOException("persistence path is not a directory")
            val target = fileFor(record.sessionId)
            val temporary = File(directory, ".${target.name}.tmp")
            temporary.writeText(serialized, Charsets.UTF_8)
            moveIntoPlace(temporary, target)
            RoastSessionSaveResult(record.sessionId, saved = true)
        } catch (error: Exception) {
            RoastSessionSaveResult(
                sessionId = record.sessionId,
                saved = false,
                errorMessage = error.message ?: error.javaClass.simpleName,
            )
        }
    }

    override fun load(sessionId: String): RoastSessionRecord? {
        if (sessionId.isBlank()) return null
        val file = fileFor(sessionId)
        if (!file.isFile) return null
        return runCatching { serializer.deserialize(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    override fun list(): List<RoastSessionRecord> {
        if (!directory.isDirectory) return emptyList()
        return directory.listFiles { file -> file.isFile && file.name.endsWith(fileSuffix) }
            ?.asSequence()
            ?.mapNotNull { file -> runCatching { serializer.deserialize(file.readText(Charsets.UTF_8)) }.getOrNull() }
            ?.sortedBy { it.snapshot.startTimeMillis }
            ?.toList()
            ?: emptyList()
    }

    private fun fileFor(sessionId: String): File = File(directory, "${encodeFileName(sessionId)}$fileSuffix")

    private fun moveIntoPlace(temporary: File, target: File) {
        try {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun encodeFileName(sessionId: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(sessionId.toByteArray(StandardCharsets.UTF_8))
}
