package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.AppStrings
import com.example.vpn.LocalPortChecker
import com.example.vpn.PortConflictPrompt

@Composable
fun PortConflictDialog(
    prompt: PortConflictPrompt,
    strings: AppStrings,
    onConfirmChange: (newSocksPort: Int, newHttpPort: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var socksInput by remember(prompt) { mutableStateOf(prompt.suggestedSocksPort.toString()) }
    var httpInput by remember(prompt) { mutableStateOf(prompt.suggestedHttpPort.toString()) }

    val parsedSocks = socksInput.toIntOrNull()
    val parsedHttp = httpInput.toIntOrNull()
    val isValid = parsedSocks != null &&
        parsedHttp != null &&
        LocalPortChecker.isValidPort(parsedSocks) &&
        LocalPortChecker.isValidPort(parsedHttp) &&
        parsedSocks != parsedHttp

    val conflictMessage = when {
        prompt.busySocksPort != null && prompt.busyHttpPort != null ->
            String.format(strings.portConflictBodyBoth, prompt.busySocksPort, prompt.busyHttpPort)
        prompt.busySocksPort != null ->
            String.format(strings.portConflictBodySocks, prompt.busySocksPort)
        prompt.busyHttpPort != null ->
            String.format(strings.portConflictBodyHttp, prompt.busyHttpPort)
        else -> ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("port_conflict_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = strings.portConflictTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = conflictMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.portConflictSuggestedHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = socksInput,
                            onValueChange = { socksInput = it.filter(Char::isDigit).take(5) },
                            label = { Text(strings.settingsSocksPortLabel) },
                            singleLine = true,
                            isError = parsedSocks == null || !LocalPortChecker.isValidPort(parsedSocks),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("port_conflict_socks_input")
                        )
                        OutlinedTextField(
                            value = httpInput,
                            onValueChange = { httpInput = it.filter(Char::isDigit).take(5) },
                            label = { Text(strings.settingsHttpPortLabel) },
                            singleLine = true,
                            isError = parsedHttp == null || !LocalPortChecker.isValidPort(parsedHttp) || parsedHttp == parsedSocks,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("port_conflict_http_input")
                        )
                    }
                }
                if (!isValid) {
                    Text(
                        text = strings.settingsPortsInvalidToast,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    if (parsedSocks != null && parsedHttp != null) {
                        onConfirmChange(parsedSocks, parsedHttp)
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("port_conflict_confirm_button")
            ) {
                Text(
                    text = if (prompt.connectAfterSave) strings.portConflictConfirmConnect else strings.portConflictConfirmSave,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("port_conflict_cancel_button")
            ) {
                Text(strings.cancelAction)
            }
        }
    )
}
