package com.example.remote.ui

import androidx.compose.animation.AnimatedVisibility
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.example.ui.components.CompactSliderRow
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashSwitch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.example.remote.TvAnalysisMode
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
    onMediaProjectionResult: (Int, Intent) -> Unit = { _, _ -> },
    onUseMicFallback: () -> Unit = {},
    onSetMutePhoneLocal: (Boolean) -> Unit = {},
    onSetTvAnalysisMode: (TvAnalysisMode) -> Unit = {}
) {
    val context = LocalContext.current
    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            onMediaProjectionResult(result.resultCode, data)
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTv by remember { mutableStateOf<DiscoveredTv?>(null) }
    var showManual by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf(state.rememberedTv?.host ?: "") }
    var manualPort by remember { mutableStateOf((state.rememberedTv?.port ?: RemoteConstants.DEFAULT_PORT).toString()) }
    var pairingCodeInput by remember { mutableStateOf("") }

    LaunchedEffect(state.phase) {
        if (state.phase == ConnectionPhase.CONNECTED) {
            selectedTv = null
            pairingCodeInput = ""
        }
    }

    val awaitingCode = state.phase == ConnectionPhase.PAIRING_REQUIRED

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
        containerColor = com.example.ui.components.glassContainerColor(alphaBoost = 0.14f),
        scrimColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f),
        modifier = Modifier.testTag("tv_connection_sheet")
    ) {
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
                val friendlyMessage = state.lastError?.takeIf { it.isNotBlank() } ?: when (state.lastErrorCode) {
                    RemoteErrorCode.WRONG_CODE -> stringResource(R.string.tv_err_wrong_code)
                    RemoteErrorCode.TV_UNREACHABLE -> stringResource(R.string.tv_err_unreachable)
                    RemoteErrorCode.UNSUPPORTED_CODEC -> stringResource(R.string.tv_err_unsupported_video)
                    RemoteErrorCode.STORAGE_FULL -> stringResource(R.string.tv_err_storage_full)
                    RemoteErrorCode.NETWORK_CHANGED -> stringResource(R.string.tv_err_network_changed)
                    RemoteErrorCode.VERSION_MISMATCH -> stringResource(R.string.tv_err_version_mismatch)
                    else -> stringResource(R.string.tv_err_unreachable)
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

            // Active connecting / reconnecting status banner
            if (state.phase == ConnectionPhase.CONNECTING || state.phase == ConnectionPhase.RECONNECTING) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_connecting_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.tv_card_reconnecting,
                                    state.connectedTvName ?: state.rememberedTv?.name ?: "MXM Vis TV"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            state.connectedHost?.takeIf { it.isNotBlank() }?.let { host ->
                                Text(
                                    text = "$host:${state.connectedPort}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                selectedTv = null
                                onDisconnect()
                            },
                            modifier = Modifier.testTag("tv_connecting_cancel_button")
                        ) {
                            Text(stringResource(R.string.tv_button_cancel))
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
                        GlidingPillTabBar(
                            items = AudioMode.entries,
                            selected = state.audioMode,
                            onSelect = onSetAudioMode,
                            label = { mode ->
                                when (mode) {
                                    AudioMode.TV_PLAYS -> "TV Plays"
                                    AudioMode.PHONE_PLAYS -> "Phone Only"
                                    AudioMode.STREAM_PCM -> "Phone → TV"
                                }
                            },
                            itemTestTag = { mode ->
                                when (mode) {
                                    AudioMode.TV_PLAYS -> "tv_audio_mode_tv_plays_chip"
                                    AudioMode.PHONE_PLAYS -> "tv_audio_mode_phone_plays_chip"
                                    AudioMode.STREAM_PCM -> "tv_audio_mode_stream_pcm_chip"
                                }
                            }
                        )
                        Text(
                            text = when (state.audioMode) {
                                AudioMode.TV_PLAYS -> "1. TV plays uploaded/queued music directly."
                                AudioMode.PHONE_PLAYS -> "2. Phone plays music; TV displays synced visuals & lyrics."
                                AudioMode.STREAM_PCM -> if (state.isPcmStreaming) {
                                    "3. Live audio tunnel active (${state.pcmSourceLabel.ifBlank { "Phone" }} → TV speakers)."
                                } else {
                                    "3. Plays phone audio on TV speakers. Android blocks DRM apps (Spotify, Apple Music, Netflix) from direct capture."
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.audioMode == AudioMode.STREAM_PCM && state.isPcmStreaming) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        if (state.audioMode == AudioMode.STREAM_PCM) {
                            state.pcmStreamError?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (state.needsPlaybackCaptureConsent || !state.isPcmStreaming) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Button(
                                        onClick = {
                                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                            projectionLauncher.launch(mpm.createScreenCaptureIntent())
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tv_sheet_enable_capture_button")
                                    ) {
                                        Text("Enable Capture", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = onUseMicFallback,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tv_sheet_mic_fallback_button")
                                    ) {
                                        Text("Mic Fallback", maxLines = 1)
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Mute phone speaker (local files only)",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                SquashSwitch(
                                    checked = state.mutePhoneWhenTunnelingLocal,
                                    onCheckedChange = onSetMutePhoneLocal
                                )
                            }
                        }

                        if (state.audioMode == AudioMode.PHONE_PLAYS || state.audioMode == AudioMode.STREAM_PCM) {
                            Text(
                                text = "Music Analysis Source",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            GlidingPillTabBar(
                                items = TvAnalysisMode.entries,
                                selected = state.tvAnalysisMode,
                                onSelect = onSetTvAnalysisMode,
                                label = { mode ->
                                    when (mode) {
                                        TvAnalysisMode.PHONE_FFT -> "Phone FFT"
                                        TvAnalysisMode.TV_PCM -> "Analyze on TV"
                                    }
                                },
                                itemTestTag = { mode ->
                                    "tv_sheet_analysis_${mode.name.lowercase()}"
                                }
                            )
                            Text(
                                text = state.tvAnalysisMode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (state.audioMode == AudioMode.PHONE_PLAYS && state.tvAnalysisMode == TvAnalysisMode.TV_PCM) {
                            state.pcmStreamError?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (state.needsPlaybackCaptureConsent || !state.isPcmStreaming) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Button(
                                        onClick = {
                                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                            projectionLauncher.launch(mpm.createScreenCaptureIntent())
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Enable Capture", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = onUseMicFallback,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Mic Fallback", maxLines = 1)
                                    }
                                }
                            }
                        }

                        if (state.audioMode == AudioMode.PHONE_PLAYS) {
                            CompactSliderRow(
                                label = stringResource(R.string.tv_latency_label),
                                value = state.latencyMs.toFloat(),
                                valueRange = -500f..500f,
                                steps = 39,
                                valueText = "${state.latencyMs} ms",
                                onValueChange = { v ->
                                    val snapped = (v / 25f).roundToInt() * 25
                                    onSetLatencyMs(snapped.coerceIn(-500, 500))
                                },
                                sliderModifier = Modifier.testTag("tv_phone_latency_slider"),
                                valueWidth = 58.dp
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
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
                            colors = com.example.ui.components.glassTextFieldColors(),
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
                                enabled = pairingCodeInput.length == 6 &&
                                    (selectedTv?.host ?: state.connectedHost ?: state.rememberedTv?.host ?: manualIp)
                                        .let { it.isNotBlank() && it != "0.0.0.0" },
                                onClick = {
                                    val host = (selectedTv?.host ?: state.connectedHost ?: state.rememberedTv?.host ?: manualIp).trim()
                                    if (host.isBlank() || host == "0.0.0.0") return@Button
                                    val port = selectedTv?.port ?: state.connectedPort.takeIf { it > 0 } ?: state.rememberedTv?.port ?: RemoteConstants.DEFAULT_PORT
                                    val id = selectedTv?.id ?: state.rememberedTv?.id ?: "$host:$port"
                                    val name = selectedTv?.name ?: state.connectedTvName ?: state.rememberedTv?.name ?: "MXM Vis TV"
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
                val remembered = state.rememberedTv
                state.discoveredTvs.forEach { tv ->
                    val matchesRemembered = remembered != null && (
                        remembered.id == tv.id ||
                            (remembered.host == tv.host && remembered.port == tv.port)
                        )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedTv = null
                                pairingCodeInput = ""
                                onClearError()
                                onConnectTv(
                                    tv.host,
                                    tv.port,
                                    tv.id,
                                    tv.name,
                                    null,
                                    if (matchesRemembered) remembered.token else null
                                )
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
                                    selectedTv = null
                                    pairingCodeInput = ""
                                    onClearError()
                                    onConnectTv(
                                        tv.host,
                                        tv.port,
                                        tv.id,
                                        tv.name,
                                        null,
                                        if (matchesRemembered) remembered.token else null
                                    )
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
                            colors = com.example.ui.components.glassTextFieldColors(),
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
                            colors = com.example.ui.components.glassTextFieldColors(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.3f)
                                .testTag("tv_manual_port_input")
                        )
                    }
                    Button(
                        enabled = manualIp.isNotBlank() && manualIp != "0.0.0.0",
                        onClick = {
                            val cleanIp = manualIp.trim()
                            if (cleanIp.isBlank() || cleanIp == "0.0.0.0") return@Button
                            val port = manualPort.toIntOrNull()?.coerceIn(1, 65535)
                                ?: RemoteConstants.DEFAULT_PORT
                            val remembered = state.rememberedTv
                            val matchedToken = remembered
                                ?.takeIf { it.host == cleanIp && it.port == port }
                                ?.token
                            selectedTv = null
                            pairingCodeInput = ""
                            onClearError()
                            onConnectTv(cleanIp, port, "$cleanIp:$port", "TV ($cleanIp)", null, matchedToken)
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
