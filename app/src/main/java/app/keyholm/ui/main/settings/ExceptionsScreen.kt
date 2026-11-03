package app.keyholm.ui.main.settings

import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.keyholm.R
import app.keyholm.store.DeniedNativeAppInfo
import app.keyholm.store.DeniedNativeAppKey
import app.keyholm.store.exceptionKeys
import app.keyholm.store.toExceptionKeys
import app.keyholm.ui.common.BackButton
import app.keyholm.ui.common.appLabel
import app.keyholm.ui.main.LoadErrorCard
import app.keyholm.ui.main.MainUiState
import app.keyholm.ui.main.MainViewModel
import app.keyholm.ui.main.NativeAppExceptionAction
import app.keyholm.ui.main.Stored
import app.keyholm.ui.main.SwipeActionBackground
import app.keyholm.ui.main.loadErrorMessage
import app.keyholm.webauthn.NativeAppTrust
import app.keyholm.webauthn.PackageName
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val SECTION_TITLE_DENIED = "Denied"
private const val SECTION_TITLE_INSTALLED_OR_APPROVED = "Installed or approved"
private const val SECTION_TITLE_NOT_INSTALLED = "Not installed"
private const val DESCRIPTION_DENIED =
    "Allow specific app/RP combos that were denied. Only enable apps you recognise."
private const val BUILT_IN_EXCEPTION_MESSAGE = "In community mode, built-in exceptions can't be removed."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExceptionsTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text(TITLE_EXCEPTIONS) },
        navigationIcon = {
            BackButton(onBack)
        },
    )
}

@Composable
fun ExceptionsScreen(
    onBack: () -> Unit,
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiState = state as? MainUiState.Ready ?: return
    Scaffold(topBar = { ExceptionsTopBar(onBack) }) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding),
        ) {
            val nativeApps = uiState.nativeApps
            if (nativeApps !is Stored.Available) {
                if (nativeApps !is Stored.Locked) LoadErrorCard(loadErrorMessage(nativeApps), Modifier.fillMaxSize())
                return@Column
            }
            DeniedSection(nativeApps.value.denied, viewModel::applyNativeAppException)
            ExceptionSections(
                exceptions = nativeApps.value.exceptionKeys(),
                nativeAppTrust = uiState.settings.nativeAppTrust,
                onMessage = viewModel.reportError,
                onRevoke = { viewModel.applyNativeAppException(it, NativeAppExceptionAction.REVOKE) },
            )
        }
    }
}

@Composable
private fun DeniedSection(
    deniedApps: Map<DeniedNativeAppKey, DeniedNativeAppInfo>,
    onAction: (DeniedNativeAppKey, NativeAppExceptionAction) -> Unit,
) {
    val denied = deniedApps.entries.sortedByDescending { it.value.lastDeniedAt }
    if (denied.isNotEmpty()) {
        SwipeSection(SECTION_TITLE_DENIED, DESCRIPTION_DENIED) {
            denied.forEach { (appKey, info) ->
                key(appKey) {
                    DeniedAppRow(
                        appKey = appKey,
                        info = info,
                        onApprove = { onAction(it, NativeAppExceptionAction.APPROVE) },
                        onForget = { onAction(it, NativeAppExceptionAction.DISMISS) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExceptionSections(
    exceptions: List<DeniedNativeAppKey>,
    nativeAppTrust: NativeAppTrust,
    onMessage: (String) -> Unit,
    onRevoke: (DeniedNativeAppKey) -> Unit,
) {
    val userKeys = exceptions.toSet()
    val builtInKeys =
        (nativeAppTrust as? NativeAppTrust.Community)
            ?.assetLinksByDomain
            ?.toExceptionKeys()
            .orEmpty()
            .filterNot { it in userKeys }
    val packageManager = LocalContext.current.packageManager
    val (builtIn, notInstalled) =
        remember(builtInKeys) {
            builtInKeys.partition { builtInKey ->
                runCatching {
                    packageManager.getApplicationInfo(
                        builtInKey.packageName.value,
                        PackageManager.ApplicationInfoFlags.of(0L),
                    )
                }.isSuccess
            }
        }
    if (exceptions.isNotEmpty() || builtIn.isNotEmpty()) {
        SwipeSection(SECTION_TITLE_INSTALLED_OR_APPROVED) {
            exceptions.forEach { exceptionKey ->
                key(exceptionKey) {
                    ExceptionRow(exceptionKey, builtIn = false, onMessage = onMessage, onRevoke = onRevoke)
                }
            }
            builtIn.forEach { builtInKey ->
                key(builtInKey) { ExceptionRow(builtInKey, builtIn = true, onMessage = onMessage) {} }
            }
        }
    }
    if (notInstalled.isNotEmpty()) {
        SwipeSection(SECTION_TITLE_NOT_INSTALLED, collapsible = true) {
            notInstalled.forEach { builtInKey ->
                key(builtInKey) { ExceptionRow(builtInKey, builtIn = true, onMessage = onMessage) {} }
            }
        }
    }
}

@Composable
private fun SwipeSection(
    title: String,
    description: String? = null,
    collapsible: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val titlePadding = if (collapsible) 0.dp else 8.dp
    Column(modifier = Modifier.padding(start = 16.dp, top = titlePadding, end = 16.dp, bottom = 8.dp)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (collapsible) {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        painterResource(
                            if (expanded) R.drawable.ic_expand_less_24dp else R.drawable.ic_expand_more_24dp,
                        ),
                        contentDescription = if (expanded) "Hide $title" else "Show $title",
                    )
                }
            }
        }
        if (description != null) {
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
            )
        }
        if (!collapsible || expanded) {
            Column(
                modifier = Modifier.padding(top = titlePadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun appIcon(packageName: PackageName): ImageBitmap? {
    val context = LocalContext.current
    return remember(packageName) {
        runCatching {
            context.packageManager
                .getApplicationIcon(packageName.value)
                .toBitmap()
                .asImageBitmap()
        }.getOrNull()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeniedAppRow(
    appKey: DeniedNativeAppKey,
    info: DeniedNativeAppInfo,
    onApprove: (DeniedNativeAppKey) -> Unit,
    onForget: (DeniedNativeAppKey) -> Unit,
) {
    val formatted =
        remember(info.lastDeniedAt) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date.from(info.lastDeniedAt))
        }
    val times = if (info.denialCount == 1) "time" else "times"
    val dismissState = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = dismissState,
        onDismiss = { direction ->
            when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> onApprove(appKey)
                SwipeToDismissBoxValue.EndToStart -> onForget(appKey)
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
        backgroundContent = { SwipeBackground(dismissState) },
    ) {
        ExceptionCard(
            packageName = appKey.packageName,
            supporting = "${appKey.rpId.value}: denied ${info.denialCount} $times, last $formatted",
            details = appKey.certFingerprints.map { it.colonHex }.sorted(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExceptionRow(
    exceptionKey: DeniedNativeAppKey,
    builtIn: Boolean,
    onMessage: (String) -> Unit,
    onRevoke: (DeniedNativeAppKey) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dismissState = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        onDismiss = { direction ->
            when {
                direction != SwipeToDismissBoxValue.EndToStart -> {}

                builtIn -> {
                    onMessage(BUILT_IN_EXCEPTION_MESSAGE)
                    scope.launch { dismissState.reset() }
                }

                else -> {
                    onRevoke(exceptionKey)
                }
            }
        },
        backgroundContent = { SwipeBackground(dismissState) },
    ) {
        ExceptionCard(
            packageName = exceptionKey.packageName,
            supporting = exceptionKey.rpId.value,
            details = exceptionKey.certFingerprints.map { it.colonHex }.sorted(),
        )
    }
}

private val APP_ICON_SIZE = 40.dp

@Composable
private fun ExceptionCard(
    packageName: PackageName,
    supporting: String,
    details: List<String> = emptyList(),
) {
    val icon = appIcon(packageName)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        ListItem(
            leadingContent =
                icon?.let { bitmap ->
                    { Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(APP_ICON_SIZE)) }
                },
            supportingContent = {
                Column {
                    Text(supporting, style = MaterialTheme.typography.bodySmall)
                    details.forEach { detail ->
                        Text(detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        ) {
            val context = LocalContext.current
            val label = remember(packageName) { context.appLabel(packageName) }
            Text(if (label == packageName.value) label else "$label (${packageName.value})")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeBackground(dismissState: SwipeToDismissBoxState) {
    when (dismissState.dismissDirection) {
        SwipeToDismissBoxValue.EndToStart -> {
            SwipeActionBackground(
                dismissState = dismissState,
                arrangement = Arrangement.End,
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                icon = painterResource(R.drawable.ic_delete_24dp),
            )
        }

        SwipeToDismissBoxValue.StartToEnd -> {
            SwipeActionBackground(
                dismissState = dismissState,
                arrangement = Arrangement.Start,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = painterResource(R.drawable.ic_add_24dp),
            )
        }

        SwipeToDismissBoxValue.Settled -> {}
    }
}
