package app.keyholm.webauthn

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher

enum class TrustMode {
    Community,
}

internal fun NativeAppTrust.mode(): TrustMode =
    when (this) {
        is NativeAppTrust.Community -> TrustMode.Community
    }

internal suspend fun TrustMode.toTrust(
    context: Context,
    dispatcher: CoroutineDispatcher,
): NativeAppTrust =
    when (this) {
        TrustMode.Community -> NativeAppTrust.Community(CommunityAssetLinks.load(context, dispatcher))
    }
