package uk.dystopiaowo.artisanmobile.profile

object BuiltInDeviceProfiles {
    const val OLOMO_PROFILE_ID = "olomo"
    const val STANDARD_SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB"

    val OLOMO = DeviceProfile(
        id = OLOMO_PROFILE_ID,
        displayName = "OLOMO Artisan",
        transport = TransportProfile(
            kind = TransportKind.BLUETOOTH_CLASSIC_SPP,
            serviceUuid = STANDARD_SPP_UUID,
        ),
        discovery = DiscoveryProfile(namePrefix = "OLOMO"),
        protocol = ProtocolProfile(
            kind = ProtocolKind.MODBUS_RTU,
            responseTimeoutMs = 400,
        ),
        channels = listOf(
            ChannelProfile(
                id = "channel-1",
                slaveId = 1,
                registerAddress = 0x1000,
                quantity = 1,
                scale = 0.1,
                unit = "°C",
            ),
            ChannelProfile(
                id = "channel-2",
                slaveId = 2,
                registerAddress = 0x1000,
                quantity = 1,
                scale = 0.1,
                unit = "°C",
            ),
        ),
        pollingIntervalMs = 3000,
    )
}
