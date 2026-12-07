package app.keyholm.ui.pxp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keyholm.R
import app.keyholm.ctap.CtapNotice
import app.keyholm.pxp.PxpFailure
import app.keyholm.pxp.PxpStage
import app.keyholm.pxp.PxpStatus
import app.keyholm.pxp.ble.AdvertisingFailure
import app.keyholm.pxp.ble.L2capFailure
import app.keyholm.pxp.ble.OversizedMessage
import app.keyholm.ui.common.CryptoPrompt
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.ui.common.RelayedPrompts
import app.keyholm.ui.common.Sheet
import app.keyholm.ui.common.SheetHeader
import app.keyholm.ui.common.message
import app.keyholm.ui.common.rememberAppIcon
import app.keyholm.ui.theme.titleColor

private val PxpStage.label: String
    get() =
        when (this) {
            PxpStage.EstablishingProximity -> "Establishing proximity…"
            PxpStage.ClientConnected -> "Opening channel…"
            PxpStage.ChannelOpen -> "Handling requests…"
            PxpStage.ChannelClosed, PxpStage.ClientShutdown -> "Channel closed"
        }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PxpStatusSheet(
    status: PxpStatus,
    cryptoPrompt: CryptoPrompt,
    ctapUi: CtapUi,
    onClose: () -> Unit,
) {
    val (stage, failure) = status
    val ctapNotice by ctapUi.notice.collectAsStateWithLifecycle()
    val message =
        failure?.let { StatusMessage(it.text(), Severity.Error) }
            ?: ctapNotice?.let { StatusMessage(it.text(), it.severity) }
    val icon = rememberAppIcon()
    Sheet(onDismiss = onClose) {
        RelayedPrompts(cryptoPrompt, ctapUi.prompts)
        SheetHeader(icon, stage.label)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (message == null) {
                LoadingIndicator(Modifier.size(INDICATOR_SIZE), color = titleColor)
            } else {
                SeverityIcon(message.severity)
                Text(
                    message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = message.severity.color(),
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (message != null) {
            Box(
                Modifier.fillMaxWidth().padding(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 4.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Button(onClick = onClose) { Text("Close") }
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}

@Composable
private fun SeverityIcon(severity: Severity) {
    Icon(
        painterResource(severity.icon),
        contentDescription = null,
        tint = severity.color(),
        modifier = Modifier.size(INDICATOR_SIZE),
    )
}

private val INDICATOR_SIZE = 96.dp

private class StatusMessage(
    val text: String,
    val severity: Severity,
)

private enum class Severity {
    Info,
    Error,
}

private val Severity.icon: Int
    get() =
        when (this) {
            Severity.Info -> R.drawable.ic_info_24dp
            Severity.Error -> R.drawable.ic_error_24dp
        }

@Composable
private fun Severity.color(): Color =
    when (this) {
        Severity.Info -> MaterialTheme.colorScheme.onSurfaceVariant
        Severity.Error -> MaterialTheme.colorScheme.error
    }

private val CtapNotice.severity: Severity
    get() =
        when (this) {
            CtapNotice.NoCredentials -> Severity.Info
            CtapNotice.Read, CtapNotice.Write, is CtapNotice.Creating, is CtapNotice.Signing -> Severity.Error
        }

private fun CtapNotice.text(): String =
    when (this) {
        CtapNotice.Read -> "Failed to load data."
        CtapNotice.Write -> "Failed to write data."
        CtapNotice.NoCredentials -> "No matching passkeys."
        is CtapNotice.Creating -> failure.message(ErrorMessages.SECURITY_ERROR_CREATE)
        is CtapNotice.Signing -> failure.message(ErrorMessages.SECURITY_ERROR_GET)
    }

private fun PxpFailure.text(): String =
    when (this) {
        is PxpFailure.PermissionsDenied -> "Permission not granted: ${permissions.joinToString { it.substringAfterLast('.') }}"
        PxpFailure.BluetoothNotEnabled -> "Bluetooth is off."
        is PxpFailure.InvalidQrCode -> "Unable to parse QR code."
        PxpFailure.NoBleChannel -> "That client doesn't support BLE transport."
        is PxpFailure.Listening -> failure.reason()
        is PxpFailure.Advertising -> failure.reason()
        is PxpFailure.Accepting -> "Failed to accept a connection."
        is PxpFailure.Timeout -> "Timed out."
        is PxpFailure.Sending -> "Failed to send frame."
        is PxpFailure.Receiving -> (cause as? OversizedMessage)?.let { "Incoming message exceeds limits." } ?: "Channel failed."
        PxpFailure.EmptyTunnelMessage, PxpFailure.EmptyCtapMessage -> "Invalid empty message."
    }

private fun L2capFailure.reason(): String =
    when (this) {
        L2capFailure.BluetoothUnavailable -> "Bluetooth is unavailable."
        is L2capFailure.ChannelNotOpened -> "Could not open an L2CAP channel."
    }

private fun AdvertisingFailure.reason(): String =
    when (this) {
        AdvertisingFailure.NoAdapter -> "No bluetooth adapter."
        AdvertisingFailure.BluetoothOff -> "Bluetooth is off."
        AdvertisingFailure.NoExtendedAdvertising -> "No extended advertising support."
        AdvertisingFailure.NoAdvertiser -> "No BLE advertiser."
        is AdvertisingFailure.Failed -> "Advertising failed with status $status."
    }
