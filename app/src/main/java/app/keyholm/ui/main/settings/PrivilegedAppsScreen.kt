package app.keyholm.ui.main.settings

import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.keyholm.store.DeniedNativeAppInfo
import app.keyholm.ui.common.BackButton
import app.keyholm.ui.main.LoadErrorCard
import app.keyholm.ui.main.MainUiState
import app.keyholm.ui.main.MainViewModel
import app.keyholm.ui.main.NativeAppExceptionAction
import app.keyholm.ui.main.Stored
import app.keyholm.ui.main.loadErrorMessage
import app.keyholm.webauthn.AssetLinkStatement
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val BUILT_IN_PRIVILEGED_APP_MESSAGE = "Built-in privileged apps can't be removed."

@Composable
private fun PrivilegedAppsTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text(TITLE_PRIVILEGED_APPS) },
        navigationIcon = {
            BackButton(onBack)
        },
    )
}

@Composable
fun PrivilegedAppsScreen(
    onBack: () -> Unit,
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiState = state as? MainUiState.Ready ?: return
    val builtIn by viewModel.builtInPrivilegedApps.collectAsStateWithLifecycle()
    Scaffold(topBar = { PrivilegedAppsTopBar(onBack) }) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding),
        ) {
            val privilegedApps = uiState.privilegedApps
            if (privilegedApps !is Stored.Available) {
                if (privilegedApps !is Stored.Locked) {
                    LoadErrorCard(loadErrorMessage(privilegedApps), Modifier.fillMaxSize())
                }
                return@Column
            }
            DeniedPrivilegedSection(privilegedApps.value.denied, viewModel::applyPrivilegedApp)
            PrivilegedAppSections(
                approved = privilegedApps.value.accepted,
                builtInApps = builtIn,
                onMessage = viewModel.reportError,
                onRevoke = { viewModel.applyPrivilegedApp(it, NativeAppExceptionAction.REVOKE) },
            )
        }
    }
}

@Composable
private fun DeniedPrivilegedSection(
    deniedApps: Map<AssetLinkStatement, DeniedNativeAppInfo>,
    onAction: (AssetLinkStatement, NativeAppExceptionAction) -> Unit,
) {
    val denied = deniedApps.entries.sortedByDescending { it.value.lastDeniedAt }
    if (denied.isNotEmpty()) {
        SwipeSection(SECTION_TITLE_DENIED) {
            denied.forEach { (app, info) ->
                key(app) {
                    DeniedPrivilegedAppRow(
                        app = app,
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
private fun PrivilegedAppSections(
    approved: List<AssetLinkStatement>,
    builtInApps: List<AssetLinkStatement>,
    onMessage: (String) -> Unit,
    onRevoke: (AssetLinkStatement) -> Unit,
) {
    val userApps = approved.sortedBy { it.packageName.value }
    val packageManager = LocalContext.current.packageManager
    val (builtIn, notInstalled) =
        remember(builtInApps, approved) {
            builtInApps
                .filterNot { it in approved }
                .sortedBy { it.packageName.value }
                .partition { app ->
                    runCatching {
                        packageManager.getApplicationInfo(
                            app.packageName.value,
                            PackageManager.ApplicationInfoFlags.of(0L),
                        )
                    }.isSuccess
                }
        }
    if (userApps.isNotEmpty() || builtIn.isNotEmpty()) {
        SwipeSection(SECTION_TITLE_INSTALLED_OR_APPROVED) {
            userApps.forEach { app ->
                key(app) {
                    PrivilegedAppRow(app, builtIn = false, onMessage = onMessage, onRevoke = onRevoke)
                }
            }
            builtIn.forEach { app ->
                key(app) { PrivilegedAppRow(app, builtIn = true, onMessage = onMessage) {} }
            }
        }
    }
    if (notInstalled.isNotEmpty()) {
        SwipeSection(SECTION_TITLE_NOT_INSTALLED, collapsible = true) {
            notInstalled.forEach { app ->
                key(app) { PrivilegedAppRow(app, builtIn = true, onMessage = onMessage) {} }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeniedPrivilegedAppRow(
    app: AssetLinkStatement,
    info: DeniedNativeAppInfo,
    onApprove: (AssetLinkStatement) -> Unit,
    onForget: (AssetLinkStatement) -> Unit,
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
                SwipeToDismissBoxValue.StartToEnd -> onApprove(app)
                SwipeToDismissBoxValue.EndToStart -> onForget(app)
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
        backgroundContent = { SwipeBackground(dismissState) },
    ) {
        ExceptionCard(
            packageName = app.packageName,
            supporting = "Denied ${info.denialCount} $times, last $formatted",
            details = app.fingerprints.map { it.colonHex }.sorted(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivilegedAppRow(
    app: AssetLinkStatement,
    builtIn: Boolean,
    onMessage: (String) -> Unit,
    onRevoke: (AssetLinkStatement) -> Unit,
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
                    onMessage(BUILT_IN_PRIVILEGED_APP_MESSAGE)
                    scope.launch { dismissState.reset() }
                }

                else -> {
                    onRevoke(app)
                }
            }
        },
        backgroundContent = { SwipeBackground(dismissState) },
    ) {
        ExceptionCard(
            packageName = app.packageName,
            supporting = null,
            details = app.fingerprints.map { it.colonHex }.sorted(),
        )
    }
}
