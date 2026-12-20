package com.example.remote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.model.TouchEffectConfig
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashSwitch
import com.example.ui.touch.TouchImpactHost
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.remote.AudioMode
import com.example.remote.ConnectionPhase
import com.example.remote.DiscoveredTv
import com.example.remote.RemoteConstants
import com.example.remote.RemoteErrorCode
import com.example.remote.RemoteUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvConnectionSheet(
    state: RemoteUiState,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onConnectTv: (host: String, port: Int, tvId: String, tvName: String, code: String?, token: String?) -> Unit,
    onDisconnect: () -> Unit,
    onForgetTv: () -> Unit,
    onSetAutoConnect: (Boolean) -> Unit,
    onSetAudioMode: (AudioMode) -> Unit,
    onSetLatencyMs: (Int) -> Unit,
    onOpenRemote: () -> Unit,
    onClearError: () -> Unit,
    touchEffectConfig: TouchEffectConfig = TouchEffectConfig()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTv by remember { mutableStateOf<DiscoveredTv?>(null) }
    var showManual by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf(state.rememberedTv?.host ?: "") }
    var manualPort by remember { mutableStateOf((state.rememberedTv?.port ?: RemoteConstants.DEFAULT_PORT).toString()) }
    var pairingCodeInput by remember { mutableStateOf("") }

    val awaitingCode = state.phase == ConnectionPhase.PAIRING_REQUIRED ||
        selectedTv != null

    if (showQrScanner) {
        TvQrScannerDialog(
            onPayloadScanned = { payload ->
                showQrScanner = false
                selectedTv = null
                pairingCodeInput = ""
                onClearError()
                onConnectTv(
                    payload.host,
                    payload.port,
                    payload.tvId,
                    payload.tvName,
                    payload.pairingCode,
                    null
                )
            },
            onDismiss = { showQrScanner = false }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("tv_connection_sheet")
    ) {
        TouchImpactHost(config = touchEffectConfig) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = stringResource(R.string.tv_card_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.tv_card_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = onRescan,
                    modifier = Modifier.testTag("tv_rescan_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.tv_discovery_scanning)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("tv_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.tv_button_cancel)
                    )
                }
            }

            // Friendly error banner
            if (state.lastError != null || state.lastErrorCode != null) {
                val friendlyMessage = when (state.lastErrorCode) {
                    RemoteErrorCode.WRONG_CODE -> stringResource(R.string.tv_err_wrong_code)
                    RemoteErrorCode.TV_UNREACHABLE -> stringResource(R.string.tv_err_unreachable)
                    RemoteErrorCode.UNSUPPORTED_CODEC -> stringResource(R.string.tv_err_unsupported_video)
                    RemoteErrorCode.STORAGE_FULL -> stringResource(R.string.tv_err_storage_full)
                    RemoteErrorCode.NETWORK_CHANGED -> stringResource(R.string.tv_err_network_changed)
                    RemoteErrorCode.VERSION_MISMATCH -> stringResource(R.string.tv_err_version_mismatch)
                    else -> state.lastError ?: stringResource(R.string.tv_err_unreachable)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_error_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = friendlyMessage,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = friendlyMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onClearError,
                            modifier = Modifier.testTag("tv_error_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.tv_button_cancel),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Connected controls & Audio Mode selector
            if (state.phase == ConnectionPhase.CONNECTED) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_connected_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        R.string.tv_card_connected,
                                        state.connectedTvName ?: "MXM Vis TV"
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${state.connectedHost ?: ""}:${state.connectedPort} • RTT ${state.roundTripMs} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.tv_audio_mode_title),
                            style = MaterialTheme.typography.labelLarge
                        )
                        val tvPlaysLabel = stringResource(R.string.tv_audio_mode_tv_plays)
                        GlidingPillTabBar(
                            items = listOf(AudioMode.TV_PLAYS, AudioMode.PHONE_PLAYS),
                            selected = state.audioMode,
                            onSelect = onSetAudioMode,
                            label = { mode ->
                                if (mode == AudioMode.TV_PLAYS) tvPlaysLabel else "Phone plays"
                            },
                            itemTestTag = { mode ->
                                if (mode == AudioMode.TV_PLAYS) "tv_audio_mode_tv_plays_chip"
                                else "tv_audio_mode_phone_plays_chip"
                            }
                        )
                        Text(
                            text = if (state.audioMode == AudioMode.TV_PLAYS) {
                                stringResource(R.string.tv_audio_mode_tv_plays_desc)
                            } else {
                                stringResource(R.string.tv_audio_mode_phone_plays_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (state.audioMode == AudioMode.PHONE_PLAYS) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.tv_latency_label),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "${state.latencyMs} ms",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = state.latencyMs.toFloat(),
                                    onValueChange = { v ->
                                        val snapped = (v / 25f).roundToInt() * 25
                                        onSetLatencyMs(snapped.coerceIn(-500, 500))
                                    },
                                    valueRange = -500f..500f,
                                    steps = 39,
                                    modifier = Modifier.testTag("tv_phone_latency_slider")
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.audioMode == AudioMode.TV_PLAYS) {
                                Button(
                                    onClick = {
                                        onOpenRemote()
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tv_open_remote_button")
                                ) {
                                    Text(stringResource(R.string.tv_button_open_remote))
                                }
                            }
                            OutlinedButton(
                                onClick = onDisconnect,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tv_disconnect_button")
                            ) {
                                Text(stringResource(R.string.tv_button_disconnect))
                            }
                        }
                    }
                }
            }

            // Remembered TV card for instant one-tap reconnect
            state.rememberedTv?.let { rem ->
                if (state.phase != ConnectionPhase.CONNECTED) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_remembered_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tv,
                                    contentDescription = rem.name,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rem.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${rem.host}:${rem.port}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = {
                                        onConnectTv(rem.host, rem.port, rem.id, rem.name, null, rem.token)
                                    },
                                    modifier = Modifier.testTag("tv_reconnect_button")
                                ) {
                                    Text(stringResource(R.string.tv_button_reconnect))
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(R.string.tv_auto_connect_label),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                SquashSwitch(
                                    checked = rem.autoConnect,
                                    onCheckedChange = onSetAutoConnect,
                                    modifier = Modifier.testTag("tv_auto_connect_switch")
                                )
                            }
                            TextButton(
                                onClick = onForgetTv,
                                modifier = Modifier.testTag("tv_forget_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.tv_button_forget),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Inline 6-digit pairing code step when pairing a new TV
            AnimatedVisibility(visible = awaitingCode) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_pairing_code_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val targetName = selectedTv?.name ?: state.connectedTvName ?: "MXM Vis TV"
                        Text(
                            text = targetName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = pairingCodeInput,
                            onValueChange = { raw ->
                                pairingCodeInput = raw.filter { it.isDigit() }.take(6)
                            },
                            label = { Text(stringResource(R.string.tv_pairing_code_label)) },
                            supportingText = { Text(stringResource(R.string.tv_pairing_code_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tv_pairing_code_input")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    selectedTv = null
                                    pairingCodeInput = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tv_pairing_cancel_button")
                            ) {
                                Text(stringResource(R.string.tv_button_cancel))
                            }
                            Button(
                                enabled = pairingCodeInput.length == 6,
                                onClick = {
                                    val host = selectedTv?.host ?: state.connectedHost ?: manualIp
                                    val port = selectedTv?.port ?: state.connectedPort
                                    val id = selectedTv?.id ?: "$host:$port"
                                    val name = selectedTv?.name ?: state.connectedTvName ?: "MXM Vis TV"
                                    onConnectTv(host, port, id, name, pairingCodeInput, null)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tv_pairing_submit_button")
                            ) {
                                Text(stringResource(R.string.tv_button_connect))
                            }
                        }
                    }
                }
            }

            // QR code quick-pair button
            if (state.phase != ConnectionPhase.CONNECTED) {
                Button(
                    onClick = { showQrScanner = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_scan_qr_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.tv_qr_scan_button))
                }
            }

            // Wi-Fi Auto-Discovery List
            HorizontalDivider()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (state.isScanning) {
                        stringResource(R.string.tv_discovery_scanning)
                    } else {
                        "TVs on Wi-Fi (${state.discoveredTvs.size})"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (state.isScanning) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (state.discoveredTvs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.tv_discovery_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                state.discoveredTvs.forEach { tv ->
                    val matchesRemembered = state.rememberedTv?.id == tv.id ||
                        (state.rememberedTv?.host == tv.host && state.rememberedTv?.port == tv.port)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (matchesRemembered && state.rememberedTv != null) {
                                    onConnectTv(tv.host, tv.port, tv.id, tv.name, null, state.rememberedTv.token)
                                } else {
                                    selectedTv = tv
                                    pairingCodeInput = ""
                                    onClearError()
                                }
                            }
                            .testTag("tv_discovered_${tv.endpointKey}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tv,
                                contentDescription = tv.name,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tv.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${tv.host}:${tv.port} • ${tv.source}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = {
                                    if (matchesRemembered && state.rememberedTv != null) {
                                        onConnectTv(tv.host, tv.port, tv.id, tv.name, null, state.rememberedTv.token)
                                    } else {
                                        selectedTv = tv
                                        pairingCodeInput = ""
                                        onClearError()
                                    }
                                },
                                modifier = Modifier.testTag("tv_connect_button_${tv.endpointKey}")
                            ) {
                                Text(stringResource(R.string.tv_button_connect))
                            }
                        }
                    }
                }
            }

            // Manual IP Fallback
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showManual = !showManual }
                    .testTag("tv_manual_ip_toggle")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tv_manual_ip_toggle),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = if (showManual) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.tv_manual_ip_toggle)
                    )
                }
            }

            AnimatedVisibility(visible = showManual) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it.trim() },
                            label = { Text(stringResource(R.string.tv_manual_ip_label)) },
                            singleLine = true,
                            placeholder = { Text("192.168.1.42") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .weight(0.7f)
                                .testTag("tv_manual_ip_input")
                        )
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = { manualPort = it.filter { ch -> ch.isDigit() }.take(5) },
                            label = { Text(stringResource(R.string.tv_manual_port_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.3f)
                                .testTag("tv_manual_port_input")
                        )
                    }
                    Button(
                        enabled = manualIp.isNotBlank(),
                        onClick = {
                            val port = manualPort.toIntOrNull()?.coerceIn(1, 65535)
                                ?: RemoteConstants.DEFAULT_PORT
                            selectedTv = DiscoveredTv(
                                id = "$manualIp:$port",
                                name = "TV ($manualIp)",
                                host = manualIp,
                                port = port,
                                source = "Manual"
                            )
                            pairingCodeInput = ""
                            onClearError()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_manual_connect_button")
                    ) {
                        Text(stringResource(R.string.tv_button_connect))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        }
    }
}
