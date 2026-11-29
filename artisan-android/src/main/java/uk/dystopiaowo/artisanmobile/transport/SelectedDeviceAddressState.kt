package uk.dystopiaowo.artisanmobile.transport

object SelectedDeviceAddressState {
    fun restore(savedAddress: String?): String? = savedAddress?.takeIf { it.isNotBlank() }
}
