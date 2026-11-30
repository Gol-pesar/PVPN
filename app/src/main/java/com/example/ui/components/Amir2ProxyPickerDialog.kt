package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.Amir2CountryGroup
import com.example.model.Amir2ProxyProbe
import com.example.model.AppLang
import com.example.model.VpnProfile
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight
import com.example.vpn.Amir2ProxyScanner
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun Amir2ProxyPickerDialog(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    initialDomain: String,
    currentProxyIp: String,
    onSelectProxy: (proxyIp: String, domain: String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var domain by remember { mutableStateOf(initialDomain.ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN }) }
    var isScanning by remember { mutableStateOf(false) }
    var isTestingSpeed by remember { mutableStateOf(false) }
    var countries by remember { mutableStateOf<List<Amir2CountryGroup>>(emptyList()) }
    var selectedCountry by remember { mutableStateOf<Amir2CountryGroup?>(null) }
    var rankedIps by remember { mutableStateOf<List<Amir2ProxyProbe>>(emptyList()) }
    var hasScannedOnce by remember { mutableStateOf(false) }

    val goodColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val midColor = if (isDark) StatusConnectingDark else StatusConnectingLight
    val badColor = if (isDark) StatusErrorDark else StatusErrorLight

    fun runScan() {
        val target = domain.trim().ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN }
        scope.launch {
            isScanning = true
            selectedCountry = null
            rankedIps = emptyList()
            try {
                countries = Amir2ProxyScanner.discoverCountryGroups(target)
            } catch (_: Exception) {
                countries = emptyList()
            } finally {
                hasScannedOnce = true
                isScanning = false
            }
        }
    }

    LaunchedEffect(Unit) {
        runScan()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.amir2ProxyPickerTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text(strings.proxyDomainHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { runScan() },
                        enabled = !isScanning && !isTestingSpeed,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("amir2_scan_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.amir2ScanDomainAction)
                    }
                }

                OutlinedButton(
                    onClick = { onSelectProxy("", domain.trim().ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN }) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("amir2_direct_worker_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(strings.amir2NoProxyDirect)
                }

                when {
                    isScanning -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = strings.amir2ScanningIps,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    selectedCountry != null -> {
                        val grp = selectedCountry!!
                        TextButton(
                            onClick = {
                                selectedCountry = null
                                rankedIps = emptyList()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = strings.amir2BackToCountries,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(strings.amir2BackToCountries)
                        }

                        Text(
                            text = "${grp.flagEmoji} ${grp.displayCountry(lang)} (${grp.countryCode}) — ${strings.amir2SelectIpHint}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        if (isTestingSpeed) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator()
                                    Text(
                                        text = strings.amir2TestingLatency,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(rankedIps, key = { it.ip }) { item ->
                                    val isCurrent = item.ip == currentProxyIp.trim()
                                    val ms = item.latencyMs
                                    val latencyColor = when {
                                        ms == null -> badColor
                                        ms < 220.0 -> goodColor
                                        ms < 600.0 -> midColor
                                        else -> badColor
                                    }
                                    Surface(
                                        onClick = {
                                            onSelectProxy(
                                                item.ip,
                                                domain.trim().ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN }
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        },
                                        border = BorderStroke(
                                            width = if (isCurrent) 1.5.dp else 1.dp,
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                            }
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                Text(
                                                    text = item.ip,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontFamily = MonoFont,
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Speed,
                                                    contentDescription = null,
                                                    tint = latencyColor,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = if (ms != null) {
                                                        String.format(Locale.US, "%.1f ms", ms)
                                                    } else {
                                                        strings.amir2TimeoutLabel
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontFamily = MonoFont,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = latencyColor
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    countries.isEmpty() && hasScannedOnce -> {
                        Text(
                            text = strings.amir2NoIpsFound,
                            style = MaterialTheme.typography.bodyMedium,
                            color = badColor
                        )
                    }

                    else -> {
                        Text(
                            text = strings.amir2SelectCountryHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(countries, key = { it.countryCode }) { grp ->
                                Surface(
                                    onClick = {
                                        selectedCountry = grp
                                        scope.launch {
                                            isTestingSpeed = true
                                            try {
                                                rankedIps = Amir2ProxyScanner.rankIpsByTcpSpeed(grp.ips)
                                            } catch (_: Exception) {
                                                rankedIps = grp.ips.map { Amir2ProxyProbe(it, null) }
                                            } finally {
                                                isTestingSpeed = false
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(text = grp.flagEmoji, fontSize = 22.sp)
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "${grp.displayCountry(lang)} (${grp.countryCode})",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "${grp.ips.size} ${strings.amir2IpsCountLabel}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                Text(
                                                    text = grp.ips.joinToString(", "),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.Filled.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(strings.closeAction)
            }
        }
    )
}
