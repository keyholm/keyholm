package app.keyholm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

// Closes the stores when the app leaves the screen or the screen turns off.
// After a unlocking for sign in, keep the stores open so the user can pick a
// passkey.
internal class BackgroundLock(
    private val app: Application,
) : BroadcastReceiver(),
    DefaultLifecycleObserver {
    private var keepingUnlocked = false
    private var appStarted = false

    @Synchronized
    fun keepUnlocked() {
        keepingUnlocked = true
        app.startForegroundService(Intent(app, KeepUnlockedService::class.java))
    }

    @Synchronized
    override fun onStart(owner: LifecycleOwner) {
        appStarted = true
        stopKeepingUnlocked()
    }

    @Synchronized
    override fun onStop(owner: LifecycleOwner) {
        appStarted = false
        closeStoresUnlessKeepingUnlocked()
    }

    @Synchronized
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_SCREEN_OFF) return
        stopKeepingUnlocked()
        app.stores.close()
    }

    @Synchronized
    fun closeStoresUnlessKeepingUnlocked() {
        if (!keepingUnlocked) app.stores.close()
    }

    @Synchronized
    fun expireUnlock() {
        stopKeepingUnlocked()
        if (!appStarted) app.stores.close()
    }

    private fun stopKeepingUnlocked() {
        keepingUnlocked = false
        app.stopService(Intent(app, KeepUnlockedService::class.java))
    }
}
