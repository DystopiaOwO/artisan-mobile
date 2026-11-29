package uk.dystopiaowo.artisanmobile.transport

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile
import uk.dystopiaowo.artisanmobile.profile.TransportKind

class AndroidBluetoothDeviceRepository(
    context: Context,
    private val permissionController: BluetoothPermissionController = BluetoothPermissionController(context),
) : BluetoothDeviceRepository {
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    override fun listPairedDevices(profile: DeviceProfile): List<BluetoothDeviceInfo> = try {
        if (profile.transport.kind != TransportKind.BLUETOOTH_CLASSIC_SPP) {
            throw BluetoothAccessException(BluetoothAccessException.Reason.UNSUPPORTED_TRANSPORT)
        }
        if (adapter == null) {
            throw BluetoothAccessException(BluetoothAccessException.Reason.BLUETOOTH_UNAVAILABLE)
        }
        if (!permissionController.hasConnectPermission()) {
            throw BluetoothAccessException(BluetoothAccessException.Reason.CONNECT_PERMISSION_MISSING)
        }
        BluetoothDeviceFilter.filter(
            adapter.bondedDevices.map { device ->
                BluetoothDeviceInfo(
                    name = device.name.orEmpty(),
                    address = device.address,
                )
            },
            profile.discovery,
        )
    } catch (error: BluetoothAccessException) {
        throw error
    } catch (error: SecurityException) {
        throw BluetoothAccessException(BluetoothAccessException.Reason.ACCESS_DENIED, error)
    }
}
