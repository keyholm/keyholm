package app.keyholm.ui.main

import android.security.keystore.KeyProperties
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keyholm.R
import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.RelyingParty
import app.keyholm.keystore.KeySecurityLevel
import app.keyholm.store.PasskeyRecord
import app.keyholm.ui.common.BackButton
import app.keyholm.ui.common.Section
import app.keyholm.ui.common.requesterText
import app.keyholm.ui.common.truncated
import app.keyholm.util.sha256
import com.google.protobuf.ByteString
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun DetailRow(
    label: String,
    value: String,
    shape: Shape,
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    val context = LocalContext.current
    ListItem(
        selected = false,
        onClick = { copyToClipboard(context, label, value) },
        supportingContent = { Text(value, style = MaterialTheme.typography.bodySmall) },
        leadingContent = leadingContent,
        trailingContent = trailingContent,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(label)
    }
}

@Composable
private fun NonDiscoverableNotice() {
    ListItem(
        leadingContent = { Icon(painterResource(R.drawable.ic_info_24dp), contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) {
        Text("Non-discoverable passkey")
    }
}

@Composable
private fun LikelyInvalidWarning() {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        ListItem(
            leadingContent = { Icon(painterResource(R.drawable.ic_warning_24dp), contentDescription = null) },
            colors =
                ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    headlineColor = MaterialTheme.colorScheme.onErrorContainer,
                    leadingIconColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
        ) {
            Text(
                "Permanently invalidated! Did you change your biometrics enrollment or disable the lock screen? " +
                    "This key needs to be recreated!",
            )
        }
    }
}

@Composable
private fun AttestationRow(
    onViewAttestation: () -> Unit,
    shape: Shape,
) {
    ListItem(
        selected = false,
        onClick = onViewAttestation,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text("Attestation")
    }
}

private fun credentialKeyFingerprint(spki: ByteString): String =
    sha256(spki.toByteArray()).joinToString(":") {
        "%02X".format(Locale.ROOT, it)
    }

private class PasskeyDetailsRows(
    val relyingParty: @Composable (Shape) -> Unit,
    val user: @Composable (Shape) -> Unit,
)

@Composable
private fun DetailsSection(
    record: PasskeyRecord,
    authenticators: Loadable<KeyAuthenticators>,
    rows: PasskeyDetailsRows,
    onViewAttestation: () -> Unit,
) {
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val algorithmName = record.keystore.coseAlgorithm.displayName
    val locationLabel = record.keystore.securityLevel.label
    Section(title = "Details") {
        item { shape -> rows.relyingParty(shape) }
        item { shape -> rows.user(shape) }
        item { shape -> DetailRow("Algorithm", algorithmName, shape) }
        item { shape -> DetailRow("Location", locationLabel, shape) }
        when (authenticators) {
            is Loadable.Loaded -> {
                item { shape -> DetailRow("Authenticators", authenticators.value.mainKey.label, shape) }
            }

            Loadable.Failed -> {
                item { shape -> DetailRow("Authenticators", LOAD_ERROR, shape) }
            }

            Loadable.Loading -> {}
        }
        item { shape -> DetailRow("Last used", df.format(Date.from(record.lastUsedAt)), shape) }
        item { shape -> DetailRow("Created", df.format(Date.from(record.createdAt)), shape) }
        item { shape -> DetailRow("Sign count", record.signCount.toString(), shape) }
        item { shape -> DetailRow("Requesting app", requesterText(record.requester), shape) }
        item { shape -> DetailRow("Credential ID", record.credentialId.b64, shape) }
        item { shape ->
            DetailRow("Public key fingerprint", credentialKeyFingerprint(record.keystore.publicKeySpki), shape)
        }
        item { shape -> DetailRow("User handle", record.user.handle.b64, shape) }
        item { shape -> AttestationRow(onViewAttestation, shape) }
    }
}

@Composable
private fun PrfSection(
    securityLevel: KeySecurityLevel,
    authenticators: Loadable<KeyAuthenticators>,
) {
    Section(title = "PRF") {
        item { shape -> DetailRow("Location", securityLevel.label, shape) }
        item { shape -> DetailRow("Algorithm", KeyProperties.KEY_ALGORITHM_HMAC_SHA256, shape) }
        when (authenticators) {
            is Loadable.Loaded -> {
                val loaded = authenticators.value
                if (loaded is KeyAuthenticators.WithPrf) {
                    item { shape -> DetailRow("Authenticators", loaded.prfKey.label, shape) }
                }
            }

            Loadable.Failed -> {
                item { shape -> DetailRow("Authenticators", LOAD_ERROR, shape) }
            }

            Loadable.Loading -> {}
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasskeyDetailsTopBar(
    rp: RelyingParty,
    preferRpName: Boolean,
    onBack: () -> Unit,
    onOpen: () -> Unit,
    onDelete: (reset: () -> Unit) -> Unit,
) {
    val title = if (preferRpName && rp.name.isNotEmpty()) rp.name.truncated() else rp.id.value
    var deleteRequested by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            BackButton(onBack)
        },
        actions = {
            IconButton(onClick = onOpen) {
                Icon(painterResource(R.drawable.ic_open_in_new_24dp), contentDescription = "Open RP or app")
            }
            IconButton(
                onClick = {
                    if (!deleteRequested) {
                        deleteRequested = true
                        onDelete { deleteRequested = false }
                    }
                },
            ) {
                Icon(painterResource(R.drawable.ic_delete_24dp), contentDescription = "Delete")
            }
        },
    )
}

@Composable
private fun PasskeyDetailsContent(
    record: PasskeyRecord,
    authenticators: Loadable<KeyAuthenticators>,
    innerPadding: PaddingValues,
    rows: PasskeyDetailsRows,
    onViewAttestation: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding),
    ) {
        if (!record.discoverable) {
            NonDiscoverableNotice()
        }
        if (record.likelyInvalid) {
            LikelyInvalidWarning()
        }
        DetailsSection(
            record,
            authenticators = authenticators,
            rows = rows,
            onViewAttestation = onViewAttestation,
        )
        record.keystore.prfSecurityLevel?.let { PrfSection(it, authenticators) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasskeyRecordDetails(
    record: PasskeyRecord,
    uiState: MainUiState.Ready,
    viewModel: MainViewModel,
    confirmationQueue: Channel<DeleteConfirmationRequest>,
    onBack: () -> Unit,
) {
    val details = uiState.details
    val open = if (details is PasskeyDetails.Open && details.credentialId == record.credentialId) details else null
    val authenticators = open?.authenticators ?: Loadable.Loading
    var showAttestationDialog by remember { mutableStateOf(false) }

    LaunchedEffect(record.credentialId) {
        viewModel.details.load(record)
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.details.clear() }
    }

    val preferRpName = uiState.settings.preferRpName
    val iconPack by viewModel.iconPacks.pack.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onOpen: () -> Unit = { scope.launch { context.startActivity(viewModel.details.openPasskeyCallerIntent(record)) } }
    val requestDeleteConfirmation = passkeyDeleteRequester(confirmationQueue, preferRpName, viewModel.pendingDeletes::planFor)
    val onDelete: (reset: () -> Unit) -> Unit = { reset ->
        requestDeleteConfirmation(
            record,
            {
                viewModel.pendingDeletes.start(record)
                onBack()
            },
            reset,
        )
    }
    Scaffold(topBar = { PasskeyDetailsTopBar(record.rp, preferRpName, onBack, onOpen, onDelete) }) { innerPadding ->
        PasskeyDetailsContent(
            record,
            authenticators = authenticators,
            innerPadding = innerPadding,
            rows =
                PasskeyDetailsRows(
                    relyingParty = { shape ->
                        RelyingPartyRow(record, preferRpName, iconPack, shape) { viewModel.renameRp(record, it) }
                    },
                    user = { shape -> UserRow(record, shape) { viewModel.renameUser(record, it) } },
                ),
            onViewAttestation = { showAttestationDialog = true },
        )
    }

    if (showAttestationDialog) {
        AttestationDialog(
            attestation = open?.attestation ?: Loadable.Loading,
            securityLevel = record.keystore.securityLevel,
            fileName = "keyholm-attestation-${record.rp.id.value}.pem",
            onError = viewModel.reportError,
            onDismiss = { showAttestationDialog = false },
        )
    }
}

@Composable
internal fun PasskeyDetailsScreen(
    credentialId: CredentialId,
    viewModel: MainViewModel,
    confirmationQueue: Channel<DeleteConfirmationRequest>,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiState = state as? MainUiState.Ready ?: return
    val passkeys = uiState.passkeys
    val record =
        if (passkeys is Stored.Available) {
            passkeys.value.find { it.credentialId == credentialId }
        } else {
            null
        }
    if (record == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    RenameUndoSnackbars(viewModel, snackbarHostState)
    PasskeyRecordDetails(record, uiState, viewModel, confirmationQueue, onBack)
}
