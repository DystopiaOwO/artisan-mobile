package uk.dystopiaowo.artisanmobile.transport

import android.util.Log

class AndroidSppErrorReporter : SppErrorReporter {
    override fun record(error: Exception) {
        Log.e(TAG, "SPP connection failed", error)
    }

    private companion object {
        const val TAG = "ArtisanMobile.Spp"
    }
}
