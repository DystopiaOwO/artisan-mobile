package uk.dystopiaowo.artisanmobile.transport

import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.profile.DiscoveryProfile

object BluetoothDeviceFilter {
    fun filter(devices: Iterable<BluetoothDeviceInfo>, discovery: DiscoveryProfile): List<BluetoothDeviceInfo> = devices
        .filter { discovery.matches(it.name) }
        .distinctBy { it.address }
        .sortedWith(compareBy<BluetoothDeviceInfo> { it.name }.thenBy { it.address })
}
