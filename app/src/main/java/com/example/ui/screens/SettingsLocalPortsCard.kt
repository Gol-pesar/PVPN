package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.VpnProfile
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.vpn.LocalPortChecker

@Composable
internal fun LocalPortsSettingsCard(
    isDark: Boolean,
    strings: AppStrings,
    localSocksPort: Int,
    localHttpPort: Int,
    onSavePorts: (socksPort: Int, httpPort: Int) -> Unit,
    onInvalidPorts: () -> Unit
) {
    var socksText by remember { mutableStateOf(localSocksPort.toString()) }
    var httpText by remember { mutableStateOf(localHttpPort.toString()) }

    LaunchedEffect(localSocksPort, localHttpPort) {
        socksText = localSocksPort.toString()
        httpText = localHttpPort.toString()
    }

    val isDefault = localSocksPort == VpnProfile.DEFAULT_SOCKS_PORT &&
        localHttpPort == VpnProfile.DEFAULT_HTTP_PORT &&
        socksText == VpnProfile.DEFAULT_SOCKS_PORT.toString() &&
        httpText == VpnProfile.DEFAULT_HTTP_PORT.toString()

    PalangPanel(
        isDark = isDark,
        modifier = Modifier.testTag("settings_local_ports_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PalangIconBadge(
                    icon = Icons.Filled.SettingsEthernet,
                    tint = MaterialTheme.colorScheme.secondary,
                    isDark = isDark,
                    contentDescription = strings.settingsLocalPortsTitle
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = strings.settingsLocalPortsTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.settingsLocalPortsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = socksText,
                        onValueChange = { socksText = it.filter(Char::isDigit).take(5) },
                        label = { Text(strings.settingsSocksPortLabel) },
                        placeholder = { Text(VpnProfile.DEFAULT_SOCKS_PORT.toString()) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_socks_port_input")
                    )
                    OutlinedTextField(
                        value = httpText,
                        onValueChange = { httpText = it.filter(Char::isDigit).take(5) },
                        label = { Text(strings.settingsHttpPortLabel) },
                        placeholder = { Text(VpnProfile.DEFAULT_HTTP_PORT.toString()) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_http_port_input")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val s = socksText.toIntOrNull()
                        val h = httpText.toIntOrNull()
                        if (s != null && h != null &&
                            LocalPortChecker.isValidPort(s) &&
                            LocalPortChecker.isValidPort(h) &&
                            s != h
                        ) {
                            onSavePorts(s, h)
                        } else {
                            onInvalidPorts()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_save_ports_button")
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.settingsPortsSaveAction,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    enabled = !isDefault,
                    onClick = {
                        socksText = VpnProfile.DEFAULT_SOCKS_PORT.toString()
                        httpText = VpnProfile.DEFAULT_HTTP_PORT.toString()
                        onSavePorts(VpnProfile.DEFAULT_SOCKS_PORT, VpnProfile.DEFAULT_HTTP_PORT)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_reset_ports_button")
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = strings.settingsPortsResetAction,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
