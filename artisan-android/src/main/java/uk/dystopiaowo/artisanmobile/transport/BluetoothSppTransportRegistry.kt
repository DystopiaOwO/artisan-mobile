package uk.dystopiaowo.artisanmobile.transport

import android.content.Context
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile

object BluetoothSppTransportRegistry {
    private val lock = Any()
    private val transports = mutableMapOf<String, BluetoothClassicSppTransport>()

    fun getOrCreate(
        context: Context,
        profile: DeviceProfile,
        device: BluetoothDeviceInfo,
    ): BluetoothClassicSppTransport = synchronized(lock) {
        val key = "${profile.id}:${device.address}"
        transports.getOrPut(key) {
            BluetoothClassicSppTransport(
                socketFactory = AndroidBluetoothSppSocketFactory(
                    context = context.applicationContext,
                    profile = profile,
                    device = device,
                ),
                errorReporter = AndroidSppErrorReporter(),
            )
        }
    }
}
