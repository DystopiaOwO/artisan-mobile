package uk.dystopiaowo.artisanmobile.transport

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

class BluetoothPermissionController(private val context: Context) {
    fun requiredRuntimePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            emptyArray()
        }

    fun missingRuntimePermissions(): Array<String> = requiredRuntimePermissions()
        .filterNot { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        .toTypedArray()

    fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}
