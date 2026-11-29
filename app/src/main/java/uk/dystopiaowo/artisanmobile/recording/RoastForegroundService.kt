package uk.dystopiaowo.artisanmobile.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import uk.dystopiaowo.artisanmobile.ArtisanAppActivity

/** Keeps an active recording and its Bluetooth polling alive without an Activity. */
class RoastForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        val runtime = RoastRuntime.get(applicationContext)
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "烘焙紀錄", NotificationManager.IMPORTANCE_LOW),
            )
            val intent = Intent(this, ArtisanAppActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("烘焙紀錄處理中")
                .setContentText("正在記錄或保存烘焙資料")
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build()
            startForeground(NOTIFICATION_ID, notification)
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "artisanmobile:roast-recording")
                .also { it.acquire() }
            runtime.foregroundStarted(null)
        } catch (error: RuntimeException) {
            Log.e(TAG, "無法啟動烘焙前景服務", error)
            runtime.foregroundStarted(error.message ?: error.javaClass.simpleName)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        RoastRuntime.get(applicationContext).foregroundStopped()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL_ID = "roast-recording"
        const val NOTIFICATION_ID = 101
        const val TAG = "RoastForegroundService"
    }
}
