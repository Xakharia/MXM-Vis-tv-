package com.example.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.ui.components.CompactSliderRow
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashFilterChip
import com.example.ui.components.SquashSwitch
import com.example.ui.components.bouncyPopOnEnter
import com.example.ui.components.glassBorderStroke
import com.example.ui.components.glassContainerColor
import com.example.ui.components.unfocusedMenuBlur
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.AppThemeStyle
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.DepthMaterial
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.remote.AudioMode
import com.example.remote.ConnectionPhase
import com.example.remote.RemoteUiState
import com.example.ui.theme.AccentPaletteOptions
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.visualizer.DepthStageSettingsSection
import com.example.ui.visualizer.DrumIndicatorStrip
import com.example.ui.visualizer.EngineInfoButton
import com.example.ui.visualizer.StageLivePreviewBox
import com.example.ui.visualizer.VisualizerColorPaletteSelector
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAndToolsScreen(
    activeSource: AudioInputSource,
    engineStatus: String,
    config: VisualizerConfig,
    frame: AudioAnalysisFrame = AudioAnalysisFrame(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?> = null to null,
    remoteUiState: RemoteUiState = RemoteUiState(),
    onOpenTvPairing: () -> Unit = {},
    onOpenTvRemote: () -> Unit = {},
    onDisconnectTv: () -> Unit = {},
    onForgetTv: () -> Unit = {},
    onSetAudioMode: (AudioMode) -> Unit = {},
    onSetPhoneLatencyMs: (Int) -> Unit = {},
    onToggleForceTvMode: (Boolean) -> Unit = {},
    onSelectInputSource: (AudioInputSource) -> Unit,
    onPickLocalFile: (Uri) -> Unit,
    onMediaProjectionResult: (Int, Intent) -> Unit,
    onSetTargetFps: (Int) -> Unit,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var infoDialogContent by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showGlassBlurDialog by remember { mutableStateOf(false) }

    if (showGlassBlurDialog) {
        val glassOpacity = config.glassOpacity.coerceIn(0.25f, 0.95f)
        val blurDp = config.unfocusedMenuBlurDp.coerceIn(0f, 20f)
        AlertDialog(
            onDismissRequest = { showGlassBlurDialog = false },
            containerColor = glassContainerColor(alphaBoost = 0.14f),
            title = { Text("Glass & Menu Blur") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                "Glass Effect",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            EngineInfoButton(
                                title = "Glass Effect",
                                description = "Translucent liquid-glass player controls that fade to 20% opacity after 5 seconds idle.",
                                testTag = "settings_info_player_glass"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                        SquashSwitch(
                            checked = config.playerMenuGlassEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateConfig { it.copy(playerMenuGlassEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("settings_player_glass_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                "Menus, Tabs & Inputs Glass",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            EngineInfoButton(
                                title = "Menus, Tabs & Inputs Glass",
                                description = "Applies frosted translucent glass with specular highlight borders to all menus, sheets, dialogs, dropdowns, text boxes, and tabs across every theme.",
                                testTag = "settings_info_global_glass"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                        SquashSwitch(
                            checked = config.glassEffectEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateConfig { it.copy(glassEffectEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("settings_global_glass_switch")
                        )
                    }

                    CompactSliderRow(
                        label = "Glass Opacity",
                        value = glassOpacity,
                        valueRange = 0.25f..0.95f,
                        valueText = "${(glassOpacity * 100f).roundToInt()}%",
                        enabled = config.glassEffectEnabled,
                        onValueChange = { v ->
                            onUpdateConfig { it.copy(glassOpacity = v.coerceIn(0.25f, 0.95f)) }
                        },
                        sliderModifier = Modifier.testTag("settings_glass_opacity_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                "Blur Unfocused Menus",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            EngineInfoButton(
                                title = "Blur Unfocused Menus",
                                description = "Adds a subtle blur to background menus and screens whenever a sheet, dialog, or settings panel is open. Uses a soft dim scrim on Android 11 and older and skips blur on the TV Slow profile.",
                                testTag = "settings_info_unfocused_blur"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                        SquashSwitch(
                            checked = config.unfocusedMenuBlurEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateConfig { it.copy(unfocusedMenuBlurEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("settings_unfocused_blur_switch")
                        )
                    }

                    CompactSliderRow(
                        label = "Blur Strength",
                        value = blurDp,
                        valueRange = 0f..20f,
                        valueText = "${blurDp.toInt()} dp",
                        enabled = config.unfocusedMenuBlurEnabled,
                        onValueChange = { v ->
                            onUpdateConfig { it.copy(unfocusedMenuBlurDp = v.coerceIn(0f, 20f)) }
                        },
                        sliderModifier = Modifier.testTag("settings_unfocused_blur_slider")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showGlassBlurDialog = false },
                    modifier = Modifier.testTag("settings_glass_blur_done_button")
                ) {
                    Text("Done")
                }
            },
            modifier = Modifier
                .bouncyPopOnEnter(triggerKey = "glass_blur_dialog")
                .testTag("settings_glass_blur_dialog")
        )
    }

    infoDialogContent?.let { (infoTitle, infoDescription) ->
        AlertDialog(
            onDismissRequest = { infoDialogContent = null },
            containerColor = glassContainerColor(alphaBoost = 0.14f),
            title = { Text(infoTitle) },
            text = { Text(infoDescription) },
            confirmButton = {
                TextButton(onClick = { infoDialogContent = null }) {
                    Text("OK")
                }
            },
            modifier = Modifier
                .bouncyPopOnEnter(triggerKey = infoTitle)
                .testTag("settings_info_dialog")
        )
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                onMediaProjectionResult(result.resultCode, data)
            }
        }
    )

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) {
                if (activeSource == AudioInputSource.PLAYBACK_CAPTURE) {
                    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(mpm.createScreenCaptureIntent())
                } else {
                    onSelectInputSource(activeSource)
                }
            }
        }
    )

    val localAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let(onPickLocalFile) }
    )

    val style = config.activeStyle
    Column(
        modifier = modifier
            .fillMaxSize()
            .unfocusedMenuBlur(
                active = infoDialogContent != null || showGlassBlurDialog,
                enabled = config.unfocusedMenuBlurEnabled,
                blurDp = config.unfocusedMenuBlurDp
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StageLivePreviewBox(
            previewKey = "settings_screen",
            frameProvider = { frame },
            config = config,
            playback = playback,
            lyricsState = lyricsState,
            albumBitmap = albumBitmap,
            albumColors = albumColors,
            height = 176.dp,
            testTag = "settings_live_preview"
        )

        // Control a TV (Wi-Fi Host / Remote)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = glassContainerColor(),
            border = glassBorderStroke(
                width = 1.dp,
                accent = if (remoteUiState.phase == ConnectionPhase.CONNECTED) MaterialTheme.colorScheme.primary else null,
                selected = remoteUiState.phase == ConnectionPhase.CONNECTED
            ),
            modifier = Modifier.testTag("settings_control_tv_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = stringResource(R.string.tv_card_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.tv_card_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        val tvStatus = when (remoteUiState.phase) {
                            ConnectionPhase.CONNECTED -> stringResource(
                                R.string.tv_card_connected,
                                remoteUiState.connectedTvName ?: "TV"
                            )
                            ConnectionPhase.RECONNECTING,
                            ConnectionPhase.CONNECTING,
                            ConnectionPhase.AWAITING_APPROVAL -> stringResource(
                                R.string.tv_card_reconnecting,
                                remoteUiState.connectedTvName ?: remoteUiState.rememberedTv?.name ?: "TV"
                            )
                            ConnectionPhase.OFFLINE -> stringResource(R.string.tv_card_offline)
                            else -> stringResource(R.string.tv_card_subtitle_idle)
                        }
                        Text(
                            text = tvStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (remoteUiState.phase == ConnectionPhase.CONNECTED) {
                    val tvPlaysLabel = stringResource(R.string.tv_audio_mode_tv_plays)
                    GlidingPillTabBar(
                        items = AudioMode.entries,
                        selected = remoteUiState.audioMode,
                        onSelect = onSetAudioMode,
                        label = { mode ->
                            when (mode) {
                                AudioMode.TV_PLAYS -> tvPlaysLabel
                                AudioMode.PHONE_PLAYS -> "Phone Only"
                                AudioMode.STREAM_PCM -> "Phone → TV"
                            }
                        }
                    )
                    if (remoteUiState.audioMode == AudioMode.PHONE_PLAYS) {
                        CompactSliderRow(
                            label = stringResource(R.string.tv_latency_label),
                            value = remoteUiState.latencyMs.toFloat(),
                            valueRange = -500f..500f,
                            steps = 39,
                            valueText = "${remoteUiState.latencyMs} ms",
                            onValueChange = { v ->
                                val snapped = (v / 25f).roundToInt() * 25
                                onSetPhoneLatencyMs(snapped.coerceIn(-500, 500))
                            },
                            valueWidth = 58.dp
                        )
                    } else if (remoteUiState.audioMode == AudioMode.STREAM_PCM) {
                        Text(
                            text = if (remoteUiState.isPcmStreaming) {
                                "Streaming phone audio live to TV over Wi-Fi."
                            } else {
                                "Open Remote or start capture to stream phone audio to TV."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenTvPairing,
                        modifier = Modifier.testTag("settings_control_tv_button")
                    ) {
                        Text(stringResource(R.string.tv_button_control))
                    }
                    if (remoteUiState.phase == ConnectionPhase.CONNECTED &&
                        (remoteUiState.audioMode == AudioMode.TV_PLAYS || remoteUiState.audioMode == AudioMode.STREAM_PCM)
                    ) {
                        OutlinedButton(
                            onClick = onOpenTvRemote,
                            modifier = Modifier.testTag("settings_open_tv_remote_button")
                        ) {
                            Text(stringResource(R.string.tv_button_open_remote))
                        }
                    }
                    if (remoteUiState.phase != ConnectionPhase.DISCONNECTED) {
                        OutlinedButton(
                            onClick = onDisconnectTv,
                            modifier = Modifier.testTag("settings_disconnect_tv_button")
                        ) {
                            Text(stringResource(R.string.tv_button_disconnect))
                        }
                    }
                    if (remoteUiState.rememberedTv != null) {
                        TextButton(
                            onClick = onForgetTv,
                            modifier = Modifier.testTag("settings_forget_tv_button")
                        ) {
                            Text(stringResource(R.string.tv_button_forget), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        // Display Frame Rate
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Display Frame Rate", style = MaterialTheme.typography.titleMedium)
                        EngineInfoButton(
                            title = "Display Frame Rate",
                            description = "Lower frame rates reduce battery and GPU usage while higher rates provide smoother motion.",
                            testTag = "settings_info_fps"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    Text(
                        text = "${config.targetFps} FPS",
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ALLOWED_FPS_OPTIONS.forEach { fps ->
                        SquashFilterChip(
                            selected = config.targetFps == fps,
                            onClick = { onSetTargetFps(fps) },
                            label = { Text("$fps FPS", maxLines = 1) },
                            modifier = Modifier.testTag("fps_option_$fps")
                        )
                    }
                }
            }
        }

        // Drum Onset Detection (hidden for video background and Depth/Gaussian non-Sand materials)
        if (!style.isVideoBackground &&
            (!style.isDepthFamily || config.depthMaterial == DepthMaterial.SAND)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("drum_detection_settings_card")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Drum Onset Detection", style = MaterialTheme.typography.titleMedium)
                            EngineInfoButton(
                                title = "Drum Onset Detection",
                                description = "Live spectral flux onset indicators for Kick (35–130 Hz), Snare (180–400 & 1200–4000 Hz), and Hi-Hat (8–15 kHz).",
                                testTag = "settings_info_drum_detection"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                        DrumIndicatorStrip(frame = frame, compact = false)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Auto Sensitivity", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Automatically normalizes music & drum sensitivity for quiet or loud songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        SquashSwitch(
                            checked = config.autoSensitivityEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateConfig { it.copy(autoSensitivityEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("settings_auto_sensitivity_switch")
                        )
                    }
                    CompactSliderRow(
                        label = "Drum Sensitivity",
                        value = config.drumSensitivity,
                        valueRange = 0.3f..2.5f,
                        valueText = if (config.autoSensitivityEnabled) "Auto" else "%.2fx".format(Locale.US, config.drumSensitivity),
                        enabled = !config.autoSensitivityEnabled,
                        onValueChange = { v ->
                            onUpdateConfig { it.copy(drumSensitivity = v.coerceIn(0.3f, 2.5f)) }
                        },
                        sliderModifier = Modifier.testTag("settings_drum_sensitivity_slider"),
                        infoAction = {
                            EngineInfoButton(
                                title = "Drum Sensitivity",
                                description = "Adjusts onset detection gain for kick, snare, and hi-hat triggers.",
                                testTag = "settings_info_drum_sensitivity"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                    )
                }
            }
        }

        // Global 3D Tilt & Parallax toggle (OFF by default across the entire app)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.testTag("global_tilt_settings_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("3D Tilt & Parallax", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Enable motion-sensor tilting for bars, lyrics, stereo meters, and depth stage",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SquashSwitch(
                    checked = config.tiltEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateConfig {
                            it.copy(
                                tiltEnabled = enabled,
                                stereo3dDepthEnabled = if (enabled) it.stereo3dDepthEnabled else false
                            )
                        }
                    },
                    modifier = Modifier.testTag("settings_global_tilt_switch")
                )
            }
        }

        // Stereo 3D Depth & Tilting Needle Shadows (only shown while a stereo meter is active)
        if (style.isStereoMeter) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("stereo_settings_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "3D Depth & Tilting Needle Shadows",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        EngineInfoButton(
                            title = "3D Depth & Tilting Needle Shadows",
                            description = "Adds 3D housing bevel parallax and soft shadows beneath meter hands that shift with phone tilt.",
                            testTag = "settings_info_stereo_3d"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    SquashSwitch(
                        checked = config.stereo3dDepthEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(stereo3dDepthEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("settings_stereo_3d_depth_switch")
                    )
                }
            }
        }

        // Depth Stage / Gaussian 3D Splat Settings (hidden when unrelated visualizers are active)
        if (style.isDepthFamily) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("depth_stage_settings_card")
            ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Depth Stage",
                            style = MaterialTheme.typography.titleMedium
                        )
                        DepthStageSettingsSection(
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            sliderTagPrefix = "settings_",
                            materialTagPrefix = "settings_",
                            compactEngineStyle = true,
                            onShowInfo = { t, d -> infoDialogContent = t to d }
                        )
                    }
                }
            }

        // Personalization & Theme Styles
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Personalization & Visual Style", style = MaterialTheme.typography.titleMedium)

                val matchSongArt = config.colorScheme == VisualizerColorScheme.ALBUM_ART
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "Match Colors to Song Artwork",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        EngineInfoButton(
                            title = "Match Colors to Song Artwork",
                            description = "Automatically adapts visualizer palettes from the active external player cover image.",
                            testTag = "settings_info_match_artwork"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    SquashSwitch(
                        checked = matchSongArt,
                        onCheckedChange = { enabled ->
                            onUpdateConfig {
                                it.copy(
                                    colorScheme = if (enabled) VisualizerColorScheme.ALBUM_ART
                                    else VisualizerColorScheme.CYBER_CYAN
                                )
                            }
                        },
                        modifier = Modifier.testTag("match_artwork_palette_switch")
                    )
                }

                if (matchSongArt && (albumColors.first != null || albumColors.second != null)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Active Song Colors:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        albumColors.first?.let { c ->
                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(c))
                        }
                        albumColors.second?.let { c ->
                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(c))
                        }
                    }
                }

                Text("Visualizer Color Palette", style = MaterialTheme.typography.labelLarge)
                VisualizerColorPaletteSelector(
                    selectedScheme = config.colorScheme,
                    customAccentHex = config.customAccentHex,
                    albumColors = albumColors,
                    onSelectScheme = { scheme -> onUpdateConfig { it.copy(colorScheme = scheme) } }
                )

                val artVisibility = config.effectiveAlbumArtVisibility
                CompactSliderRow(
                    label = "Artwork Visibility",
                    value = artVisibility,
                    valueRange = 0f..1f,
                    valueText = "${(artVisibility * 100f).toInt()}%",
                    onValueChange = { v ->
                        onUpdateConfig {
                            it.copy(
                                albumArtVisibility = v.coerceIn(0f, 1f),
                                showAlbumArtBg = v > 0.005f
                            )
                        }
                    },
                    sliderModifier = Modifier.testTag("settings_artwork_visibility_slider")
                )

                val glassSummary = buildList {
                    add(if (config.playerMenuGlassEnabled) "Glass Effect On" else "Glass Effect Off")
                    if (config.glassEffectEnabled) {
                        add("Menus ${(config.glassOpacity.coerceIn(0.25f, 0.95f) * 100f).roundToInt()}%")
                    } else {
                        add("Menus Off")
                    }
                    if (config.unfocusedMenuBlurEnabled) {
                        add("Blur ${config.unfocusedMenuBlurDp.coerceIn(0f, 20f).toInt()} dp")
                    } else {
                        add("Blur Off")
                    }
                }.joinToString(" • ")

                Surface(
                    onClick = { showGlassBlurDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    color = glassContainerColor(alphaBoost = 0.04f),
                    border = glassBorderStroke(width = 1.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("settings_glass_blur_popup_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    "Glass & Menu Blur",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    glassSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open Glass and Menu Blur settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "Menu & Stage Animations",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        EngineInfoButton(
                            title = "Menu & Stage Animations",
                            description = "Enables bouncy spring animations for menus and dialogs, smooth fading tab switches, visualizer fade transitions, and fade-and-blur lyric transitions.",
                            testTag = "settings_info_menu_animations"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    SquashSwitch(
                        checked = config.menuAnimationsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(menuAnimationsEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("settings_menu_animations_switch")
                    )
                }


                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AppThemeStyle.entries) { style ->
                        SquashFilterChip(
                            selected = config.themeStyle == style,
                            onClick = { onUpdateConfig { it.copy(themeStyle = style) } },
                            label = { Text(style.label) }
                        )
                    }
                }
                Text("Custom Accent Color", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccentPaletteOptions.forEach { (name, hex) ->
                        val selected = config.customAccentHex == hex
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onUpdateConfig { it.copy(customAccentHex = hex) } }
                                .semantics { contentDescription = name },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (selected) 36.dp else 30.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                            )
                        }
                    }
                }
            }
        }

        // Audio Input Source Selection (bottom of Engine page)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = glassContainerColor(),
            border = glassBorderStroke(width = 1.dp),
            modifier = Modifier.testTag("input_section_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Input", style = MaterialTheme.typography.titleMedium)
                Text(
                    engineStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                AudioInputSource.entries
                    .filter { it != AudioInputSource.REMOTE_STREAM }
                    .forEach { src ->
                    val selected = src == activeSource
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when (src) {
                                    AudioInputSource.LOCAL_FILE -> {
                                        onSelectInputSource(src)
                                        localAudioPicker.launch(arrayOf("audio/*"))
                                    }
                                    AudioInputSource.EXTERNAL_SESSION,
                                    AudioInputSource.MICROPHONE -> {
                                        onSelectInputSource(src)
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                    AudioInputSource.PLAYBACK_CAPTURE -> {
                                        onSelectInputSource(src)
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                            projectionLauncher.launch(mpm.createScreenCaptureIntent())
                                        } else {
                                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                    AudioInputSource.REMOTE_STREAM -> Unit
                                }
                            }
                            .testTag("input_source_${src.name}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = src.label,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            EngineInfoButton(
                                title = src.label,
                                description = src.description,
                                testTag = "settings_info_input_${src.name}"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                    }
                }
            }
        }

        // Hidden/Debug Force TV mode toggle
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.testTag("settings_force_tv_mode_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.tv_force_mode_label),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.tv_force_mode_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SquashSwitch(
                    checked = remoteUiState.forceTvMode,
                    onCheckedChange = onToggleForceTvMode,
                    modifier = Modifier.testTag("settings_force_tv_mode_switch")
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
