package app.keyholm.ui.main

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import androidx.credentials.provider.CallingAppInfo
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.Requester
import app.keyholm.webauthn.AssetLinkStatement
import app.keyholm.webauthn.PrivilegedAllowlist
import app.keyholm.webauthn.toPrivilegedAllowlist
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher

internal suspend fun openPasskeyCallerIntent(
    context: Context,
    record: PasskeyRecord,
    userPrivileged: List<AssetLinkStatement>,
    dispatcher: CoroutineDispatcher,
    log: Logger,
): Intent {
    val origin = "https://${record.rp.id.value}"
    val web = Intent(Intent.ACTION_VIEW, origin.toUri())
    val pkg =
        when (val requester = record.requester) {
            is Requester.App -> requester.packageName.value
            is Requester.Hybrid -> return web
        }
    val signingInfo =
        try {
            context.packageManager
                .getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                .signingInfo
        } catch (e: PackageManager.NameNotFoundException) {
            log.i(e) { "creating app $pkg not installed" }
            null
        } ?: return web
    val allowlists =
        listOfNotNull(
            PrivilegedAllowlist.load(context, dispatcher),
            userPrivileged.firstOrNull { it.packageName.value == pkg }?.toPrivilegedAllowlist(),
        )

    // We're only using this essentially to test whether the calling app is a
    // browser or not so we can call the right app
    @SuppressLint("VisibleForTests")
    val callingAppInfo = CallingAppInfo(pkg, signingInfo, origin)

    val privileged =
        allowlists.any { allowlist ->
            try {
                callingAppInfo.getOrigin(allowlist) != null
            } catch (e: IllegalStateException) {
                log.d(e) { "$pkg not on privileged allowlist" }
                false
            }
        }
    return if (privileged) web else context.packageManager.getLaunchIntentForPackage(pkg) ?: web
}
