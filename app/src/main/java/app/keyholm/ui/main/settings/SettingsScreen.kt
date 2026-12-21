package app.keyholm.ui.main.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.keyholm.R
import app.keyholm.ui.common.BackButton
import app.keyholm.ui.common.Section
import app.keyholm.ui.common.WorkingIndicator
import app.keyholm.ui.main.DeviceStatusRows
import app.keyholm.ui.main.InfoRow
import app.keyholm.ui.main.MainUiState
import app.keyholm.ui.main.MainViewModel
import app.keyholm.ui.main.Stored

private const val TITLE_SETTINGS = "Settings"
private const val CONTENT_DESCRIPTION_HELP = "Help"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsTopBar(
    onBack: () -> Unit,
    onOpenHelp: () -> Unit,
) {
    TopAppBar(
        title = { Text(TITLE_SETTINGS) },
        navigationIcon = {
            BackButton(onBack)
        },
        actions = {
            IconButton(onClick = onOpenHelp) {
                Icon(painterResource(R.drawable.ic_help_24dp), contentDescription = CONTENT_DESCRIPTION_HELP)
            }
        },
    )
}

private const val STATUS_NO_BIOMETRICS =
    "No biometrics enrolled on this device. Device credential authentication is required."

@Composable
private fun StatusSection(uiState: MainUiState.Ready) {
    Section(title = SECTION_TITLE_STATUS) {
        item { shape ->
            Column(
                Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
            ) {
                DeviceStatusRows(uiState.device)
                if (!uiState.device.biometricsEnrolled) {
                    Spacer(Modifier.height(8.dp))
                    InfoRow(STATUS_NO_BIOMETRICS)
                }
            }
        }
    }
}

private const val DESCRIPTION_TRUST_BEHAVIOR = "Additional apps can be added to the embedded lists."

@Composable
private fun NativeAppTrustSection(
    uiState: MainUiState.Ready,
    onOpenExceptions: () -> Unit,
    onOpenPrivilegedApps: () -> Unit,
) {
    Section(title = SECTION_TITLE_TRUST_BEHAVIOR, description = DESCRIPTION_TRUST_BEHAVIOR) {
        item { shape -> NativeAppTrustRow(uiState, onOpenExceptions, shape) }
        item { shape -> PrivilegedAppsRow(uiState, shape, onOpenPrivilegedApps) }
    }
}

private const val DESCRIPTION_PRIVILEGED_APPS = "Privileged apps can be clients for any RP."

@Composable
private fun PrivilegedAppsRow(
    uiState: MainUiState.Ready,
    shape: Shape,
    onOpenPrivilegedApps: () -> Unit,
) {
    val privilegedApps = uiState.privilegedApps
    val undecided = if (privilegedApps is Stored.Available) privilegedApps.value.denied.size else 0
    ListItem(
        selected = false,
        onClick = onOpenPrivilegedApps,
        supportingContent = { Text(DESCRIPTION_PRIVILEGED_APPS, style = MaterialTheme.typography.bodySmall) },
        trailingContent = { if (undecided > 0) Badge { Text(undecided.toString()) } },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(TITLE_PRIVILEGED_APPS)
    }
}

private const val LABEL_NATIVE_APPS = "Apps"
private const val DESCRIPTION_NATIVE_APPS = "Listed in Digital Asset Links for some RPs."

@Composable
private fun NativeAppTrustRow(
    uiState: MainUiState.Ready,
    onOpenExceptions: () -> Unit,
    shape: Shape,
) {
    val nativeApps = uiState.nativeApps
    val undecided = if (nativeApps is Stored.Available) nativeApps.value.denied.size else 0
    ListItem(
        selected = false,
        onClick = onOpenExceptions,
        supportingContent = { Text(DESCRIPTION_NATIVE_APPS, style = MaterialTheme.typography.bodySmall) },
        trailingContent = { if (undecided > 0) Badge { Text(undecided.toString()) } },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(LABEL_NATIVE_APPS)
    }
}

private const val LABEL_RESET_SETTINGS = "Settings"

@Composable
private fun ResetSection(viewModel: MainViewModel) {
    Section(title = SECTION_TITLE_RESET) {
        item { shape ->
            ListItem(
                selected = false,
                onClick = { viewModel.settings.resetSettings() },
                leadingContent = { Icon(painterResource(R.drawable.ic_replay_24dp), contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                verticalAlignment = Alignment.CenterVertically,
                shapes = ListItemDefaults.shapes(shape = shape),
            ) {
                Text(LABEL_RESET_SETTINGS)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenExceptions: () -> Unit,
    onOpenPrivilegedApps: () -> Unit,
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiState = state as? MainUiState.Ready ?: return
    val rotatingDek by viewModel.rotatingDek.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        topBar = { SettingsTopBar(onBack, onOpenHelp) },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding),
        ) {
            StatusSection(uiState)
            SecuritySection(uiState, viewModel)
            InterfaceSection(uiState, viewModel)
            NativeAppTrustSection(uiState, onOpenExceptions, onOpenPrivilegedApps)
            KeyCreationSection(uiState, viewModel)
            AlgorithmSection(uiState, viewModel)
            AccountMigrationSection(uiState, viewModel, context)
            ExperimentalSection(uiState, viewModel)
            ResetSection(viewModel)
        }
        WorkingIndicator(rotatingDek)
    }
}
