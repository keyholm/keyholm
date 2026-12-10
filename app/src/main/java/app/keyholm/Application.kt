package app.keyholm

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import co.touchlab.kermit.Logger

class Application : android.app.Application() {
    val stores by lazy { Stores(this) }

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate() {
        super.onCreate()
        ComposeFoundationFlags.isTextFieldWaitWindowFocusForInputSessionEnabled = false
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) Logger.setLogWriters(emptyList())
    }
}
