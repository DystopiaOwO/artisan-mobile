package uk.dystopiaowo.artisanmobile.profile

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole

/**
 * Lightweight profile-scoped ET/BT mapping. This is presentation/session
 * metadata, not a Modbus or transport concern.
 *
 * An explicitly stored key wins over [defaultChannelSemanticRole]. Reading a
 * profile does not write preferences, so a later default change cannot
 * overwrite a mapping the user already saved.
 *
 * OLOMO channel 1 and channel 2 are a complementary pair. When only one of
 * those keys is stored as BT or ET, the missing key keeps the previous
 * implicit partner (the opposite role) instead of the current default. That
 * stops a saved `channel-1=ET` or `channel-2=BT` from being completed into
 * ET/ET or BT/BT after the default flipped. If both keys are stored as the
 * same temperature role, the earlier profile channel keeps it and the later
 * one is read as the complement. The two channels are never both BT or both ET.
 */
class ChannelSemanticStore internal constructor(
    private val preferences: ChannelSemanticPreferences,
) {
    constructor(context: Context) : this(
        AndroidChannelSemanticPreferences(
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
        ),
    )

    fun role(profile: DeviceProfile, channelId: String): RoastChannelSemanticRole {
        val partnerId = olomoTemperaturePartner(profile, channelId)
        val stored = explicitRole(profile.id, channelId)
        if (partnerId == null) {
            return stored ?: defaultChannelSemanticRole(profile.id, channelId)
        }
        val partnerStored = explicitRole(profile.id, partnerId)
        val resolved = stored ?: impliedPartnerRole(profile, channelId, partnerStored)
        if (resolved != RoastChannelSemanticRole.BT && resolved != RoastChannelSemanticRole.ET) {
            return resolved
        }
        val partnerResolved = partnerStored ?: impliedPartnerRole(profile, partnerId, stored)
        if (partnerResolved == resolved && isLaterChannel(profile, channelId, partnerId)) {
            return complement(resolved)
        }
        return resolved
    }

    /**
     * Saves [role] for [channelId]. Assigning ET or BT on an OLOMO temperature
     * channel keeps the other temperature channel as the complement and writes
     * that partner when it is currently BT or ET, including a re-save of the
     * same role. Assigning OTHER leaves the partner untouched. Other profiles
     * still exchange the channel that already holds the assigned role.
     */
    fun setRole(profile: DeviceProfile, channelId: String, role: RoastChannelSemanticRole) {
        require(profile.channels.any { it.id == channelId }) { "unknown profile channel: $channelId" }
        val updates = linkedMapOf(key(profile.id, channelId) to role.name)
        if (role == RoastChannelSemanticRole.ET || role == RoastChannelSemanticRole.BT) {
            val partnerId = olomoTemperaturePartner(profile, channelId)
            if (partnerId != null) {
                val partnerRole = role(profile, partnerId)
                if (partnerRole == RoastChannelSemanticRole.BT || partnerRole == RoastChannelSemanticRole.ET) {
                    updates[key(profile.id, partnerId)] = complement(role).name
                }
            } else {
                val current = role(profile, channelId)
                if (current != role) {
                    val holder = profile.channels.firstOrNull { channel ->
                        channel.id != channelId && role(profile, channel.id) == role
                    }
                    if (holder != null) {
                        updates[key(profile.id, holder.id)] = current.name
                    }
                }
            }
        }
        preferences.putStrings(updates)
    }

    fun clear(profile: DeviceProfile, channelId: String) {
        preferences.remove(key(profile.id, channelId))
    }

    fun snapshot(profile: DeviceProfile): Map<String, RoastChannelSemanticRole> =
        profile.channels.associate { channel -> channel.id to role(profile, channel.id) }

    private fun key(profileId: String, channelId: String): String = "$profileId::$channelId"

    private fun explicitRole(profileId: String, channelId: String): RoastChannelSemanticRole? {
        val explicit = preferences.getString(key(profileId, channelId)) ?: return null
        return runCatching { RoastChannelSemanticRole.valueOf(explicit) }
            .getOrDefault(RoastChannelSemanticRole.OTHER)
    }

    private fun impliedPartnerRole(
        profile: DeviceProfile,
        channelId: String,
        partnerStored: RoastChannelSemanticRole?,
    ): RoastChannelSemanticRole = when (partnerStored) {
        RoastChannelSemanticRole.BT, RoastChannelSemanticRole.ET -> complement(partnerStored)
        else -> defaultChannelSemanticRole(profile.id, channelId)
    }

    private companion object {
        const val PREFERENCES_NAME = "channel-semantic-mapping"

        fun complement(role: RoastChannelSemanticRole): RoastChannelSemanticRole = when (role) {
            RoastChannelSemanticRole.BT -> RoastChannelSemanticRole.ET
            RoastChannelSemanticRole.ET -> RoastChannelSemanticRole.BT
            RoastChannelSemanticRole.OTHER -> RoastChannelSemanticRole.OTHER
        }

        fun olomoTemperaturePartner(profile: DeviceProfile, channelId: String): String? {
            if (profile.id != BuiltInDeviceProfiles.OLOMO_PROFILE_ID) return null
            val normalized = channelId.trim().lowercase(Locale.US)
            val partnerNames = when (normalized) {
                "channel-1", "channel1" -> setOf("channel-2", "channel2")
                "channel-2", "channel2" -> setOf("channel-1", "channel1")
                else -> return null
            }
            return profile.channels.firstOrNull { channel ->
                channel.id != channelId && channel.id.trim().lowercase(Locale.US) in partnerNames
            }?.id
        }

        fun isLaterChannel(profile: DeviceProfile, channelId: String, partnerId: String): Boolean {
            val channelIndex = profile.channels.indexOfFirst { it.id == channelId }
            val partnerIndex = profile.channels.indexOfFirst { it.id == partnerId }
            return channelIndex > partnerIndex
        }
    }
}

/** Profile-scoped string store used by [ChannelSemanticStore]. */
internal interface ChannelSemanticPreferences {
    fun getString(key: String): String?
    fun putStrings(entries: Map<String, String>)
    fun remove(key: String)
}

private class AndroidChannelSemanticPreferences(
    private val preferences: SharedPreferences,
) : ChannelSemanticPreferences {
    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putStrings(entries: Map<String, String>) {
        val editor = preferences.edit()
        entries.forEach { (key, value) -> editor.putString(key, value) }
        editor.apply()
    }

    override fun remove(key: String) {
        preferences.edit().remove(key).apply()
    }
}

/**
 * OLOMO defaults follow the 2026-11-19 hardware conclusion: channel 1 is BT
 * (bean) and channel 2 is ET (environment). The vendor's Artisan
 * settings file recorded the opposite input numbers; saved user mappings still override this.
 * Other profiles require an explicit semantic name or a saved mapping.
 */
fun defaultChannelSemanticRole(profileId: String?, channelId: String): RoastChannelSemanticRole {
    val normalizedChannelId = channelId.trim().lowercase(Locale.US)
    if (profileId == BuiltInDeviceProfiles.OLOMO_PROFILE_ID) {
        when (normalizedChannelId) {
            "channel-1", "channel1" -> return RoastChannelSemanticRole.BT
            "channel-2", "channel2" -> return RoastChannelSemanticRole.ET
        }
    }
    return when (normalizedChannelId) {
        "et", "environment", "environment-temperature", "environment_temperature" -> RoastChannelSemanticRole.ET
        "bt", "bean", "bean-temperature", "bean_temperature" -> RoastChannelSemanticRole.BT
        else -> RoastChannelSemanticRole.OTHER
    }
}
