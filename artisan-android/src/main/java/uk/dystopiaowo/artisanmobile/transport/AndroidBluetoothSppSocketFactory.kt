package uk.dystopiaowo.artisanmobile.transport

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import java.util.UUID
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile
import uk.dystopiaowo.artisanmobile.profile.TransportKind

class AndroidBluetoothSppSocketFactory(
    context: Context,
    private val profile: DeviceProfile,
    private val device: BluetoothDeviceInfo,
) : SppSocketFactory {
    private val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    override fun create(): SppSocket {
        require(profile.transport.kind == TransportKind.BLUETOOTH_CLASSIC_SPP) {
            "SPP transport requires a Bluetooth Classic SPP profile"
        }
        val bluetoothAdapter = checkNotNull(adapter) { "Bluetooth is unavailable" }
        val bluetoothDevice = bluetoothAdapter.getRemoteDevice(device.address)
        val bluetoothSocket = bluetoothDevice.createRfcommSocketToServiceRecord(
            UUID.fromString(profile.transport.serviceUuid)
        )
        return AndroidBluetoothSppSocket(bluetoothSocket)
    }
}

private class AndroidBluetoothSppSocket(
    private val socket: BluetoothSocket,
) : SppSocket {
    override fun connect() = socket.connect()

    override fun close() = socket.close()

    override fun inputStream() = socket.inputStream

    override fun outputStream() = socket.outputStream
}
