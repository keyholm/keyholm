package app.keyholm.ui.main.settings

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import app.keyholm.R
import app.keyholm.ui.common.Section
import app.keyholm.ui.main.MainUiState
import app.keyholm.ui.main.MainViewModel

private const val LABEL_REQUIRE_UNLOCK = "Unlock to open Keyholm"
private const val LABEL_REQUIRE_UNLOCK_SEE = "Unlock to see passkeys"
private const val DESCRIPTION_REQUIRE_UNLOCK = "Protects settings and the list of accounts."
private const val DESCRIPTION_REQUIRE_UNLOCK_SEE = "Protects the list of accounts when authenticating."
private const val LABEL_ADVANCED = "Advanced"
private const val LABEL_SHOW_ADVANCED = "Show advanced security settings"
private const val LABEL_HIDE_ADVANCED = "Hide advanced security settings"
private const val LABEL_ROTATE_DEK = "Rotate store encryption key"
private const val DESCRIPTION_ROTATE_DEK =
    "Unlikely to be necessary. A compromised key is useless on data written after rotation."

@Composable
private fun LockRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
) {
    ListItem(
        selected = false,
        onClick = {},
        supportingContent = {
            Text(description, style = MaterialTheme.typography.bodySmall)
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(label)
    }
}

@Composable
internal fun SecuritySection(
    uiState: MainUiState.Ready,
    viewModel: MainViewModel,
) {
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    Section(title = SECTION_TITLE_SECURITY) {
        item { shape ->
            LockRow(
                LABEL_REQUIRE_UNLOCK,
                DESCRIPTION_REQUIRE_UNLOCK,
                uiState.settings.appLock,
                viewModel.settings::setAppLock,
                shape,
            )
        }
        item { shape ->
            LockRow(
                LABEL_REQUIRE_UNLOCK_SEE,
                DESCRIPTION_REQUIRE_UNLOCK_SEE,
                uiState.settings.requireUnlock,
                viewModel.settings::setRequireUnlock,
                shape,
            )
        }
        item { shape -> AdvancedRow(advancedExpanded, { advancedExpanded = !advancedExpanded }, shape) }
        if (advancedExpanded) {
            attachedItem { shape -> RotateDekRow(viewModel, shape) }
        }
    }
}

@Composable
private fun AdvancedRow(
    expanded: Boolean,
    onToggle: () -> Unit,
    shape: Shape,
) {
    ListItem(
        selected = false,
        onClick = {},
        trailingContent = {
            IconButton(onClick = onToggle) {
                Icon(
                    painterResource(
                        if (expanded) R.drawable.ic_expand_less_24dp else R.drawable.ic_expand_more_24dp,
                    ),
                    contentDescription = if (expanded) LABEL_HIDE_ADVANCED else LABEL_SHOW_ADVANCED,
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(LABEL_ADVANCED)
    }
}

@Composable
private fun RotateDekRow(
    viewModel: MainViewModel,
    shape: Shape,
) {
    ListItem(
        selected = false,
        onClick = viewModel::rotateDek,
        leadingContent = { Icon(painterResource(R.drawable.ic_refresh_24dp), contentDescription = null) },
        supportingContent = {
            Text(DESCRIPTION_ROTATE_DEK, style = MaterialTheme.typography.bodySmall)
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(LABEL_ROTATE_DEK, style = MaterialTheme.typography.bodyMedium)
    }
}
