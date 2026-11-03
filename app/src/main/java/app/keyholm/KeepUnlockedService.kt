package app.keyholm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import app.keyholm.store.encrypted.StoreStatus
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val KEEP_UNLOCKED_MS = 15_000L
private const val CHANNEL_ID = "unlocked"
private const val CHANNEL_NAME = "Unlocked"
private const val NOTIFICATION_ID = 1
private const val NOTIFICATION_TITLE = "Keyholm is unlocked"

class KeepUnlockedService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable { (application as Application).backgroundLock.expireUnlock() }
    private val scope = MainScope()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            (application as Application)
                .stores.storeKeys.status
                .first { it == StoreStatus.Locked }
            expire.run()
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW))
        val notification =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_lock_open_24dp)
                .setContentTitle(NOTIFICATION_TITLE)
                .build()
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, KEEP_UNLOCKED_MS)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = expire.run()

    override fun onDestroy() {
        handler.removeCallbacks(expire)
        scope.cancel()
        super.onDestroy()
    }
}
