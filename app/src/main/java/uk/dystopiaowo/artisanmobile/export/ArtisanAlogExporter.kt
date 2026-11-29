package uk.dystopiaowo.artisanmobile.export

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** A user-triggered export payload. Generation alone never saves or shares it. */
data class ArtisanAlogDocument(
    val fileName: String,
    val mimeType: String = MIME_TYPE,
    val content: String,
) {
    companion object {
        const val MIME_TYPE = "application/x-artisan-alog"
    }
}

class ArtisanAlogExportException(message: String) : IllegalStateException(message)

/**
 * Exports a completed local roast to the real Artisan `.alog` wire format.
 *
 * Validation baseline:
 * - official artisan-roaster-scope/artisan test profiles at commit
 *   58be9351f258240575b50948a18ffde0d8b2cab7 (`profile2/3/4.alog`)
 * - profile2 identifies itself as Artisan 3.2.1
 * - official writer uses Python `repr(dict)` and loader uses
 *   `ast.literal_eval(...)`
 * - official source maps `temp1 = ET`, `temp2 = BT`
 *
 * Standard Artisan fields are emitted first. `artisan_mobile` is an additive
 * extension dictionary carrying data that does not have a verified one-to-one
 * standard Artisan 3.2.1 field, so mobile data is never silently discarded.
 */
object ArtisanAlogExporter {
    const val TARGET_ARTISAN_VERSION = "3.2.1"
    const val VALIDATION_COMMIT = "58be9351f258240575b50948a18ffde0d8b2cab7"

    fun export(session: RoastPersistedSession, zoneId: ZoneId = ZoneId.systemDefault()): ArtisanAlogDocument {
        requireStopped(session)
        val samples = session.snapshot.samples
        if (samples.isEmpty()) throw ArtisanAlogExportException("沒有 sample，無法建立 Artisan .alog")

        val etChannel = semanticChannel(session, RoastChannelSemanticRole.ET)
        val btChannel = semanticChannel(session, RoastChannelSemanticRole.BT)
        validateCelsius(etChannel.unit, "ET")
        validateCelsius(btChannel.unit, "BT")

        val startMillis = requireNotNull(session.snapshot.startTimeMillis)
        val endMillis = requireNotNull(session.snapshot.endTimeMillis)
        val startInstant = Instant.ofEpochMilli(startMillis)
        val localStart = startInstant.atZone(zoneId)
        val timeIndex = buildTimeIndex(samples, session.events)

        val standard = linkedMapOf<String, PyValue>(
            "recording_version" to PyValue.Str(TARGET_ARTISAN_VERSION),
            "recording_revision" to PyValue.Str("artisan-mobile"),
            "recording_build" to PyValue.Str("ART-20"),
            "version" to PyValue.Str(TARGET_ARTISAN_VERSION),
            "revision" to PyValue.Str("artisan-mobile-${VALIDATION_COMMIT.take(8)}"),
            "build" to PyValue.Str("0"),
            "artisan_os" to PyValue.Str("Android"),
            "mode" to PyValue.Str("C"),
            "viewerMode" to PyValue.Bool(false),
            "timeindex" to PyValue.ListValue(timeIndex.map { PyValue.IntValue(it.toLong()) }),
            "title" to PyValue.Str(session.beanName),
            "locale" to PyValue.Str("zh_TW"),
            "beans" to PyValue.Str(session.beanName),
            "weight" to PyValue.ListValue(
                listOf(PyValue.FloatValue(0.0), PyValue.FloatValue(0.0), PyValue.Str("g"))
            ),
            "roastertype" to PyValue.Str(session.device.name.orEmpty()),
            "roastdate" to PyValue.Str(localStart.format(DateTimeFormatter.ofPattern("EEE MMM dd yyyy", Locale.US))),
            "roastisodate" to PyValue.Str(localStart.format(DateTimeFormatter.ISO_LOCAL_DATE)),
            "roasttime" to PyValue.Str(localStart.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US))),
            "roastepoch" to PyValue.IntValue(startInstant.epochSecond),
            "roasttzoffset" to PyValue.IntValue((-localStart.offset.totalSeconds).toLong()),
            "roastUUID" to PyValue.Str(session.sessionId),
            "timex" to PyValue.ListValue(samples.map { PyValue.FloatValue(it.elapsedMillis / 1000.0) }),
            "temp1" to PyValue.ListValue(samples.map { sample -> PyValue.FloatValue(temperature(sample, etChannel.channelId)) }),
            "temp2" to PyValue.ListValue(samples.map { sample -> PyValue.FloatValue(temperature(sample, btChannel.channelId)) }),
            "specialevents" to PyValue.ListValue(specialEventIndexes(samples, session.events).map { PyValue.IntValue(it.toLong()) }),
            "specialeventstype" to PyValue.ListValue(specialEventIndexes(samples, session.events).map { PyValue.IntValue(4L) }),
            "specialeventsvalue" to PyValue.ListValue(specialEventIndexes(samples, session.events).map { PyValue.IntValue(0L) }),
            "specialeventsStrings" to PyValue.ListValue(specialEvents(session.events).map { PyValue.Str(it.type.displayName) }),
            "default_etypes" to PyValue.ListValue(
                listOf(false, false, true, false, true).map(PyValue::Bool)
            ),
            "default_etypes_set" to PyValue.ListValue(List(5) { PyValue.IntValue(0) }),
            "etypes" to PyValue.ListValue(
                listOf("Speed", "Power", "Damper", "Air", "--").map(PyValue::Str)
            ),
            "roastingnotes" to PyValue.Str(""),
            "cuppingnotes" to PyValue.Str(""),
            "phases" to PyValue.ListValue(
                listOf(150L, 151L, 189L, 230L).map(PyValue::IntValue)
            ),
            "zmax" to PyValue.IntValue(25),
            "zmin" to PyValue.IntValue(0),
            "ymax" to PyValue.IntValue(275),
            "ymin" to PyValue.IntValue(0),
        )
        standard["artisan_mobile"] = extension(session, startMillis, endMillis)

        val fileBase = session.beanName
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]+"), "-")
            .replace(Regex("\\s+"), " ")
            .take(64)
            .ifBlank { "roast" }
        val date = localStart.format(DateTimeFormatter.ISO_LOCAL_DATE)
        return ArtisanAlogDocument(
            fileName = "$date-$fileBase.alog",
            content = PyValue.DictValue(standard).render(),
        )
    }

    private fun requireStopped(session: RoastPersistedSession) {
        if (session.snapshot.status != RoastSessionStatus.STOPPED) {
            throw ArtisanAlogExportException("只有 STOPPED 烘焙可以匯出 .alog")
        }
    }

    private fun semanticChannel(
        session: RoastPersistedSession,
        role: RoastChannelSemanticRole,
    ) = session.channels.singleOrNull { it.semanticRole == role }
        ?: throw ArtisanAlogExportException(
            "缺少唯一的 ${role.name} 通道對應；請先在設備監控頁設定 BT / ET"
        )

    private fun validateCelsius(unit: String?, label: String) {
        if (unit?.trim()?.lowercase(Locale.US) !in setOf("°c", "c", "celsius")) {
            throw ArtisanAlogExportException("$label channel 單位必須是 °C；目前為 ${unit ?: "未設定"}")
        }
    }

    private fun temperature(sample: RoastSessionSample, channelId: String): Double {
        val reading = sample.readings.firstOrNull { it.channelId == channelId }
        return reading?.takeIf { it.error == null }?.value ?: -1.0
    }

    /** Artisan 3.2.1 timeindex: CHARGE, DRYe, FCs, FCe, SCs, SCe, DROP, COOL. */
    private fun buildTimeIndex(samples: List<RoastSessionSample>, events: List<RoastEvent>): List<Int> {
        val byType = events.associateBy { it.type.id }
        fun index(typeId: String, missing: Int = 0): Int {
            val event = byType[typeId] ?: return missing
            return samples.indices.minByOrNull { index ->
                kotlin.math.abs(samples[index].elapsedMillis - event.elapsedMillis)
            } ?: 0
        }
        return listOf(
            index(RoastEventTypes.CHARGE.id, missing = -1),
            index(RoastEventTypes.DRY_END.id),
            index(RoastEventTypes.FIRST_CRACK_START.id),
            index(RoastEventTypes.FIRST_CRACK_END.id),
            index(RoastEventTypes.SECOND_CRACK_START.id),
            index(RoastEventTypes.SECOND_CRACK_END.id),
            index(RoastEventTypes.DROP.id),
            0,
        )
    }

    private fun specialEvents(events: List<RoastEvent>): List<RoastEvent> = events
        .filterNot { event -> RoastEventTypes.BUILT_IN.any { it.id == event.type.id } }
        .sortedWith(compareBy<RoastEvent> { it.elapsedMillis }.thenBy { it.id })

    private fun specialEventIndexes(
        samples: List<RoastSessionSample>,
        events: List<RoastEvent>,
    ): List<Int> = specialEvents(events).map { event ->
        samples.indices.minByOrNull { index ->
            kotlin.math.abs(samples[index].elapsedMillis - event.elapsedMillis)
        } ?: 0
    }

    private fun extension(session: RoastPersistedSession, startMillis: Long, endMillis: Long): PyValue {
        val channelValues = session.channels.sortedBy { it.ordinal }.map { channel ->
            PyValue.DictValue(
                linkedMapOf(
                    "id" to PyValue.Str(channel.channelId),
                    "unit" to channel.unit.pyNullable(),
                    "semantic_role" to PyValue.Str(channel.semanticRole.name),
                    "primary" to PyValue.Bool(channel.primary),
                    "ordinal" to PyValue.IntValue(channel.ordinal.toLong()),
                )
            )
        }
        val sampleValues = session.snapshot.samples.mapIndexed { index, sample ->
            val debug = session.sampleDebug[index]
            PyValue.DictValue(
                linkedMapOf(
                    "timestamp_ms" to PyValue.IntValue(sample.timestampMillis),
                    "elapsed_ms" to PyValue.IntValue(sample.elapsedMillis),
                    "readings" to PyValue.ListValue(sample.readings.map { reading ->
                        PyValue.DictValue(
                            linkedMapOf(
                                "channel_id" to PyValue.Str(reading.channelId),
                                "value" to reading.value.pyNullable(),
                                "raw_value" to reading.rawValue.pyNullable(),
                                "unit" to reading.unit.pyNullable(),
                                "error" to reading.error.pyNullable(),
                            )
                        )
                    }),
                    "debug" to if (debug == null) PyValue.NoneValue else PyValue.DictValue(
                        linkedMapOf(
                            "tx_hex" to debug.txHex.pyNullable(),
                            "rx_hex" to debug.rxHex.pyNullable(),
                            "response_time_ms" to debug.responseTimeMs.pyNullable(),
                            "crc_valid" to debug.crcValid.pyNullable(),
                            "error" to debug.error.pyNullable(),
                        )
                    ),
                )
            )
        }
        val eventValues = session.events.map { event ->
            PyValue.DictValue(
                linkedMapOf(
                    "id" to PyValue.Str(event.id),
                    "type_id" to PyValue.Str(event.type.id),
                    "display_name" to PyValue.Str(event.type.displayName),
                    "timestamp_ms" to PyValue.IntValue(event.timestampMillis),
                    "elapsed_ms" to PyValue.IntValue(event.elapsedMillis),
                    "note" to event.note.pyNullable(),
                    "temperature_snapshot" to (event.temperatureSnapshot?.values?.let { values ->
                        PyValue.DictValue(
                            linkedMapOf<String, PyValue>().apply {
                                values.toSortedMap().forEach { (channel, value) ->
                                    put(channel, PyValue.FloatValue(value))
                                }
                            }
                        )
                    } ?: PyValue.NoneValue),
                )
            )
        }
        return PyValue.DictValue(
            linkedMapOf(
                "schema_version" to PyValue.IntValue(1),
                "session_id" to PyValue.Str(session.sessionId),
                "bean_name" to PyValue.Str(session.beanName),
                "start_time_ms" to PyValue.IntValue(startMillis),
                "end_time_ms" to PyValue.IntValue(endMillis),
                "elapsed_ms" to PyValue.IntValue(session.snapshot.elapsedMillis),
                "profile_id" to PyValue.Str(requireNotNull(session.snapshot.profile).profileId),
                "profile_version" to PyValue.Str(requireNotNull(session.snapshot.profile).profileVersion),
                "profile_json" to PyValue.Str(session.profileSnapshotJson),
                "device_name" to session.device.name.pyNullable(),
                "device_address" to session.device.address.pyNullable(),
                "channels" to PyValue.ListValue(channelValues),
                "samples" to PyValue.ListValue(sampleValues),
                "events" to PyValue.ListValue(eventValues),
                "format_validation" to PyValue.DictValue(
                    linkedMapOf(
                        "target_artisan_version" to PyValue.Str(TARGET_ARTISAN_VERSION),
                        "official_source_commit" to PyValue.Str(VALIDATION_COMMIT),
                        "mime_type" to PyValue.Str(ArtisanAlogDocument.MIME_TYPE),
                    )
                ),
            )
        )
    }
}

private sealed interface PyValue {
    fun render(): String

    data class Str(val value: String) : PyValue {
        override fun render(): String = buildString {
            append('\'')
            value.forEach { character ->
                when (character) {
                    '\\' -> append("\\\\")
                    '\'' -> append("\\\'")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    else -> if (character.code < 0x20) {
                        append("\\u").append(character.code.toString(16).padStart(4, '0'))
                    } else {
                        append(character)
                    }
                }
            }
            append('\'')
        }
    }

    data class IntValue(val value: Long) : PyValue {
        override fun render(): String = value.toString()
    }

    data class FloatValue(val value: Double) : PyValue {
        override fun render(): String {
            require(value.isFinite()) { "Python literal export requires finite doubles" }
            return if (value == -0.0) "0.0" else value.toString()
        }
    }

    data class Bool(val value: Boolean) : PyValue {
        override fun render(): String = if (value) "True" else "False"
    }

    data object NoneValue : PyValue {
        override fun render(): String = "None"
    }

    data class ListValue(val values: List<PyValue>) : PyValue {
        override fun render(): String = values.joinToString(prefix = "[", postfix = "]") { it.render() }
    }

    data class DictValue(val values: LinkedHashMap<String, PyValue>) : PyValue {
        override fun render(): String = values.entries.joinToString(prefix = "{", postfix = "}") { (key, value) ->
            "${Str(key).render()}: ${value.render()}"
        }
    }
}

private fun String?.pyNullable(): PyValue = if (this == null) PyValue.NoneValue else PyValue.Str(this)
private fun Int?.pyNullable(): PyValue = if (this == null) PyValue.NoneValue else PyValue.IntValue(this.toLong())
private fun Double?.pyNullable(): PyValue = if (this == null) PyValue.NoneValue else PyValue.FloatValue(this)
private fun Long?.pyNullable(): PyValue = if (this == null) PyValue.NoneValue else PyValue.IntValue(this)
private fun Boolean?.pyNullable(): PyValue = if (this == null) PyValue.NoneValue else PyValue.Bool(this)
