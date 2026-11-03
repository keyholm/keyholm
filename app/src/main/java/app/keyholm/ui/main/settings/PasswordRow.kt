package app.keyholm.ui.main.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.keyholm.R
import app.keyholm.store.encrypted.NewPassword
import app.keyholm.store.encrypted.StoreProtection
import app.keyholm.ui.main.MainUiState
import app.keyholm.ui.main.MainViewModel

private const val LABEL_PASSWORD = "Password lock"
private const val DESCRIPTION_PASSWORD_SET = "Password is set."
private const val DESCRIPTION_PASSWORD_NOT_SET = "No password is set."
private const val DIALOG_TITLE_SET_PASSWORD = "Set password"
private const val DIALOG_TITLE_CHANGE_PASSWORD = "Change password"
private const val DIALOG_TITLE_REMOVE_PASSWORD = "Remove password"
private const val DESCRIPTION_REMOVE_PASSWORD = "Remove"
private const val FIELD_PASSWORD = "Password"
private const val FIELD_CONFIRM_PASSWORD = "Confirm password"
private const val BUTTON_SET_PASSWORD = "Set"
private const val BUTTON_CHANGE_PASSWORD = "Change"
private const val BUTTON_CANCEL_PASSWORD = "Cancel"
private const val BUTTON_REMOVE_PASSWORD = "Remove"

private enum class PasswordDialogKind(
    val title: String,
    val confirmLabel: String,
) {
    Add(DIALOG_TITLE_SET_PASSWORD, BUTTON_SET_PASSWORD),
    Change(DIALOG_TITLE_CHANGE_PASSWORD, BUTTON_CHANGE_PASSWORD),
}

@Composable
internal fun PasswordRow(
    uiState: MainUiState.Ready,
    viewModel: MainViewModel,
    shape: Shape,
) {
    var showDialog by remember { mutableStateOf(false) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    val protection = uiState.storeProtection

    ListItem(
        selected = false,
        onClick = {
            when (protection) {
                StoreProtection.Device -> {}

                StoreProtection.Password -> {
                    showDialog = true
                }
            }
        },
        supportingContent = {
            Text(
                when (protection) {
                    StoreProtection.Device -> DESCRIPTION_PASSWORD_NOT_SET
                    StoreProtection.Password -> DESCRIPTION_PASSWORD_SET
                },
                style = MaterialTheme.typography.bodySmall,
            )
        },
        trailingContent = {
            Switch(
                checked = protection == StoreProtection.Password,
                onCheckedChange = { on -> if (on) showDialog = true else showRemoveDialog = true },
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.shapes(shape = shape),
    ) {
        Text(LABEL_PASSWORD)
    }

    if (showDialog) ProtectionDialog(protection, viewModel, onClose = { showDialog = false })
    if (showRemoveDialog) {
        RemovePasswordDialog(
            onConfirm = {
                showRemoveDialog = false
                viewModel.password.removePassword()
            },
            onDismiss = { showRemoveDialog = false },
        )
    }
}

@Composable
private fun ProtectionDialog(
    protection: StoreProtection,
    viewModel: MainViewModel,
    onClose: () -> Unit,
) {
    when (protection) {
        StoreProtection.Password -> {
            PasswordDialog(
                kind = PasswordDialogKind.Change,
                onConfirm = { password ->
                    onClose()
                    viewModel.password.setPassword(password)
                },
                onDismiss = onClose,
                onRemove = {
                    onClose()
                    viewModel.password.removePassword()
                },
            )
        }

        StoreProtection.Device -> {
            PasswordDialog(
                kind = PasswordDialogKind.Add,
                onConfirm = { password ->
                    onClose()
                    viewModel.password.setPassword(password)
                },
                onDismiss = onClose,
            )
        }
    }
}

@Composable
private fun PasswordDialog(
    kind: PasswordDialogKind,
    onConfirm: (NewPassword) -> Unit,
    onDismiss: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val password = remember { TextFieldState() }
    val confirmation = remember { TextFieldState() }
    var confirmingRemoval by remember { mutableStateOf(false) }

    if (confirmingRemoval && onRemove != null) {
        RemovePasswordDialog(onConfirm = onRemove, onDismiss = { confirmingRemoval = false })
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(kind.title, Modifier.weight(1f))
                onRemove?.let {
                    IconButton(onClick = { confirmingRemoval = true }) {
                        Icon(
                            painterResource(R.drawable.ic_delete_24dp),
                            contentDescription = DESCRIPTION_REMOVE_PASSWORD,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        text = {
            val passwordFocus = remember { FocusRequester() }
            Column {
                PasswordField(password, FIELD_PASSWORD, ImeAction.Next, Modifier.focusRequester(passwordFocus))
                PasswordField(confirmation, FIELD_CONFIRM_PASSWORD, ImeAction.Done, Modifier.padding(top = 8.dp))
            }
            LaunchedEffect(Unit) { passwordFocus.requestFocus() }
        },
        confirmButton = {
            Button(
                onClick = {
                    val text = password.text
                    onConfirm(NewPassword(CharArray(text.length) { text[it] }))
                },
                enabled = password.text.isNotEmpty() && password.text.contentEquals(confirmation.text),
            ) { Text(kind.confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(BUTTON_CANCEL_PASSWORD) }
        },
    )
}

@Composable
private fun RemovePasswordDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(DIALOG_TITLE_REMOVE_PASSWORD) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) { Text(BUTTON_REMOVE_PASSWORD) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(BUTTON_CANCEL_PASSWORD) }
        },
    )
}

@Composable
private fun PasswordField(
    state: TextFieldState,
    label: String,
    imeAction: ImeAction,
    modifier: Modifier = Modifier,
) {
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = imeAction),
        modifier = modifier,
    )
}
