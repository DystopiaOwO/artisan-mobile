package uk.dystopiaowo.artisanmobile.profile

data class DeviceProfile @JvmOverloads constructor(
    val id: String,
    val displayName: String,
    val transport: TransportProfile,
    val discovery: DiscoveryProfile,
    val protocol: ProtocolProfile = ProtocolProfile(),
    val channels: List<ChannelProfile> = emptyList(),
    val pollingIntervalMs: Long = 3000,
)

data class TransportProfile(
    val kind: TransportKind,
    val serviceUuid: String,
)

enum class TransportKind {
    BLUETOOTH_CLASSIC_SPP,
}

data class ProtocolProfile(
    val kind: ProtocolKind = ProtocolKind.MODBUS_RTU,
    val responseTimeoutMs: Long = 400,
)

enum class ProtocolKind {
    MODBUS_RTU,
}

data class ChannelProfile(
    val id: String,
    val slaveId: Int,
    val registerAddress: Int,
    val quantity: Int = 1,
    val scale: Double = 1.0,
    val unit: String? = null,
)

data class DiscoveryProfile(
    val namePrefix: String? = null,
) {
    fun matches(deviceName: String): Boolean = namePrefix?.let(deviceName::startsWith) ?: true
}
