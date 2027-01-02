package com.example.remote.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashFilterChip
import com.example.ui.components.SquashSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.LyricEngineStyle
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.remote.AudioMode
import com.example.remote.RemoteCommandAction
import com.example.remote.RemoteConstants
import com.example.remote.RemoteUiState
import com.example.remote.TvAnalysisMode
import com.example.remote.TvPerformanceProfile
import com.example.ui.components.CompactSliderRow
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Battery-saving Mode A remote control screen.
 * Intentionally renders NO visualizer canvas and runs NO audio analysis on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvModeARemoteScreen(
    state: RemoteUiState,
    config: VisualizerConfig,
    lyricsOffsetMs: Long,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchToPhonePlays: () -> Unit,
    onSendCommand: (RemoteCommandAction, String?) -> Unit,
    onEnqueueLocalSong: (Uri) -> Unit,
    onPlayQueueItem: (Int) -> Unit,
    onCancelTransfer: () -> Unit,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onSelectVideo: (String) -> Unit,
    onSetAudioMode: (AudioMode) -> Unit = { if (it == AudioMode.PHONE_PLAYS) onSwitchToPhonePlays() },
    onSetTvProfile: (TvPerformanceProfile) -> Unit = {},
    onRunDiagnostics: () -> Unit = {},
    onSetLatencyMs: (Int) -> Unit = {},
    onMediaProjectionResult: (Int, Intent) -> Unit = { _, _ -> },
    onUseMicFallback: () -> Unit = {},
    onSetMutePhoneLocal: (Boolean) -> Unit = {},
    onSetTvAnalysisMode: (TvAnalysisMode) -> Unit = {}
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    val songPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let(onEnqueueLocalSong) }
    )
    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            onMediaProjectionResult(result.resultCode, data)
        }
    }

    val tvName = state.connectedTvName ?: "MXM Vis TV"
    val track = state.remoteTrack
    val durationMs = track?.durationMs ?: 0L
    var localVolume by remember(state.remoteVolumePercent) { mutableFloatStateOf(state.remoteVolumePercent.toFloat()) }

    val selectedUserVideoLarge = remember(config.selectedVideoId, config.userVideos) {
        val v = config.userVideos.firstOrNull { it.id == config.selectedVideoId }
        val path = v?.filePath
        if (path != null) File(path).length() > RemoteConstants.LARGE_VIDEO_WARNING_BYTES else false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("tv_remote_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.remote_controlling_title, tvName),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.tvProfile.label} • ${state.audioMode.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onDisconnect,
                        modifier = Modifier.testTag("tv_remote_disconnect_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.tv_button_disconnect)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // TV Performance Profile & Diagnostics Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_remote_profile_card")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "TV Performance Profile",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedButton(
                            onClick = onRunDiagnostics,
                            modifier = Modifier.testTag("tv_remote_run_diagnostics_button")
                        ) {
                            Text("Re-check", maxLines = 1)
                        }
                    }
                    GlidingPillTabBar(
                        items = TvPerformanceProfile.entries,
                        selected = state.tvProfile,
                        onSelect = onSetTvProfile,
                        label = { it.shortLabel }
                    )
                    Text(
                        text = state.tvProfile.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (state.tvDiagnosticsSummary.isNotBlank()) {
                        Text(
                            text = state.tvDiagnosticsSummary,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Audio Mode Card (TV Plays / Phone Visuals / Direct PCM Stream)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_remote_audio_mode_card")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tv_audio_mode_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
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
                        }
                    )
                    if (state.audioMode == AudioMode.PHONE_PLAYS || state.audioMode == AudioMode.STREAM_PCM) {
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
                                "tv_remote_analysis_${mode.name.lowercase()}"
                            }
                        )
                    }
                    when (state.audioMode) {
                        AudioMode.STREAM_PCM -> {
                            Text(
                                text = if (state.isPcmStreaming) {
                                    "Streaming live audio (${state.pcmSourceLabel.ifBlank { "Phone" }}) to TV speaker & visualizer."
                                } else {
                                    "Note: Android blocks DRM apps (Spotify, Apple Music, Netflix) from direct capture. Use Phone Only, Mic Fallback, or local files."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isPcmStreaming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                                            .testTag("tv_remote_enable_capture_button")
                                    ) {
                                        Text("Enable Capture", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = onUseMicFallback,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tv_remote_mic_fallback_button")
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
                        AudioMode.PHONE_PLAYS -> {
                            Text(
                                text = if (state.tvAnalysisMode == TvAnalysisMode.TV_PCM && state.isPcmStreaming) {
                                    "2. Phone plays music; sending silent raw audio (${state.pcmSourceLabel.ifBlank { "Phone" }}) for TV local analysis."
                                } else {
                                    "2. Phone plays music; TV shows synced visuals & lyrics."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.tvAnalysisMode == TvAnalysisMode.TV_PCM) {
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
                        }
                        AudioMode.TV_PLAYS -> {
                            Text(
                                text = "1. TV plays music from queue. Playing on phone also lights up TV visuals when queue is idle.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Active Transfer Progress Card
            state.transferProgress?.let { progress ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_remote_transfer_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = progress.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(progress.fraction * 100f).toInt()}%",
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = onCancelTransfer,
                                modifier = Modifier.testTag("tv_remote_cancel_transfer_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.tv_button_cancel))
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress.fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Now Playing & Transport Controls
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_remote_now_playing_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tv,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track?.title ?: stringResource(R.string.tv_nothing_playing),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track?.artist?.ifBlank { "—" } ?: tvName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Seek Bar (single line with timestamps)
                    if (durationMs > 0L) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = formatMs(state.remotePositionMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily
                            )
                            Slider(
                                value = state.remotePositionMs.coerceIn(0L, durationMs).toFloat(),
                                onValueChange = { pos ->
                                    onSendCommand(RemoteCommandAction.SEEK, pos.toLong().toString())
                                },
                                valueRange = 0f..durationMs.toFloat(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tv_remote_seek_slider")
                            )
                            Text(
                                text = formatMs(durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily
                            )
                        }
                    }

                    // Prev / Play-Pause / Next
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(
                            onClick = { onSendCommand(RemoteCommandAction.PREV, null) },
                            modifier = Modifier.testTag("tv_remote_prev_button")
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp))
                        }
                        FilledIconButton(
                            onClick = { onSendCommand(RemoteCommandAction.TOGGLE, null) },
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("tv_remote_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (state.remoteIsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (state.remoteIsPlaying) "Pause" else "Play",
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(
                            onClick = { onSendCommand(RemoteCommandAction.NEXT, null) },
                            modifier = Modifier.testTag("tv_remote_next_button")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp))
                        }
                    }

                    // TV Volume (single line)
                    CompactSliderRow(
                        label = "Volume",
                        value = localVolume,
                        valueText = "${localVolume.roundToInt()}%",
                        valueRange = 0f..100f,
                        onValueChange = { v ->
                            localVolume = v
                            onSendCommand(RemoteCommandAction.VOLUME_SET, v.roundToInt().toString())
                        },
                        sliderModifier = Modifier.testTag("tv_remote_volume_slider")
                    )
                }
            }

            // Local Song Queue
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_remote_queue_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "TV Queue (${state.queue.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Button(
                            onClick = { songPicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.testTag("tv_remote_add_song_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.tv_remote_add_song))
                        }
                    }

                    if (state.queue.isEmpty()) {
                        Text(
                            text = stringResource(R.string.tv_remote_no_queue),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.queue.forEachIndexed { idx, item ->
                            val isCached = item.sha256 in state.queueCachedHashes
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlayQueueItem(idx) }
                                    .testTag("tv_remote_queue_item_$idx")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.artist} • ${formatMs(item.durationMs)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isCached) Icons.Default.CheckCircle else Icons.Default.CloudUpload,
                                        contentDescription = if (isCached) "Cached on TV" else "Pending upload",
                                        tint = if (isCached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live Synced Style & Color Controls
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Visualizer Style & Colors",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(
                            onClick = {
                                val list = VisualizerStyle.entries
                                val cur = list.indexOfFirst { it.index == config.styleIndex }.coerceAtLeast(0)
                                val next = list[(cur - 1 + list.size) % list.size].index
                                onUpdateConfig { it.copy(styleIndex = next) }
                            },
                            modifier = Modifier.testTag("tv_remote_style_prev_button")
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous style")
                        }
                        Text(
                            text = config.activeStyle.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val list = VisualizerStyle.entries
                                val cur = list.indexOfFirst { it.index == config.styleIndex }.coerceAtLeast(0)
                                val next = list[(cur + 1) % list.size].index
                                onUpdateConfig { it.copy(styleIndex = next) }
                            },
                            modifier = Modifier.testTag("tv_remote_style_next_button")
                        ) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next style")
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(VisualizerColorScheme.entries) { scheme ->
                            SquashFilterChip(
                                selected = config.colorScheme == scheme,
                                onClick = { onUpdateConfig { it.copy(colorScheme = scheme) } },
                                label = { Text(scheme.label, maxLines = 1) }
                            )
                        }
                    }
                    // Quick TV feature toggles
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            SquashFilterChip(
                                selected = config.isSmokeActive,
                                onClick = {
                                    onUpdateConfig {
                                        it.withAtmosphereMode(
                                            if (it.isSmokeActive) com.example.model.StageAtmosphereMode.OFF
                                            else com.example.model.StageAtmosphereMode.SMOKE
                                        )
                                    }
                                },
                                label = { Text("Smoke") }
                            )
                        }
                        item {
                            SquashFilterChip(
                                selected = config.isGlitterActive,
                                onClick = {
                                    onUpdateConfig {
                                        it.withAtmosphereMode(
                                            if (it.isGlitterActive) com.example.model.StageAtmosphereMode.OFF
                                            else com.example.model.StageAtmosphereMode.GLITTER
                                        )
                                    }
                                },
                                label = { Text("Glitter") }
                            )
                        }
                        item {
                            SquashFilterChip(
                                selected = config.stereo3dDepthEnabled,
                                onClick = { onUpdateConfig { it.copy(stereo3dDepthEnabled = !it.stereo3dDepthEnabled) } },
                                label = { Text("Stereo 3D") }
                            )
                        }
                        item {
                            SquashFilterChip(
                                selected = config.autoSensitivityEnabled,
                                onClick = { onUpdateConfig { it.copy(autoSensitivityEnabled = !it.autoSensitivityEnabled) } },
                                label = { Text("Auto Sens") }
                            )
                        }
                        item {
                            SquashFilterChip(
                                selected = config.showTrackOverlay,
                                onClick = { onUpdateConfig { it.copy(showTrackOverlay = !it.showTrackOverlay) } },
                                label = { Text("Track") }
                            )
                        }
                        item {
                            SquashFilterChip(
                                selected = config.tiltEnabled,
                                onClick = {
                                    onUpdateConfig {
                                        val next = !it.tiltEnabled
                                        it.copy(
                                            tiltEnabled = next,
                                            stereo3dDepthEnabled = if (next) it.stereo3dDepthEnabled else false
                                        )
                                    }
                                },
                                label = { Text("3D Tilt") }
                            )
                        }
                    }
                    // Compact single-line tuning sliders controlling the TV live
                    CompactSliderRow(
                        label = "Brightness",
                        value = config.brightness,
                        valueText = "${(config.brightness * 100).roundToInt()}%",
                        valueRange = 0.2f..1.0f,
                        onValueChange = { v -> onUpdateConfig { it.copy(brightness = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_brightness_slider")
                    )
                    CompactSliderRow(
                        label = "Glow",
                        value = config.glowBlur,
                        valueText = "${(config.glowBlur * 100).roundToInt()}%",
                        valueRange = 0f..1f,
                        onValueChange = { v -> onUpdateConfig { it.copy(glowBlur = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_glow_slider")
                    )
                    CompactSliderRow(
                        label = "Intensity",
                        value = config.intensity,
                        valueText = String.format(Locale.US, "%.2fx", config.intensity),
                        valueRange = 0.3f..2.0f,
                        onValueChange = { v -> onUpdateConfig { it.copy(intensity = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_intensity_slider")
                    )
                    CompactSliderRow(
                        label = "Sensitivity",
                        value = config.sensitivity,
                        valueText = String.format(Locale.US, "%.2fx", config.sensitivity),
                        valueRange = 0.3f..3.0f,
                        onValueChange = { v -> onUpdateConfig { it.copy(sensitivity = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_sensitivity_slider")
                    )
                    CompactSliderRow(
                        label = "Album Art",
                        value = config.albumArtVisibility,
                        valueText = "${(config.albumArtVisibility * 100).roundToInt()}%",
                        valueRange = 0f..1f,
                        onValueChange = { v -> onUpdateConfig { it.copy(albumArtVisibility = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_album_art_slider")
                    )
                    CompactSliderRow(
                        label = "Speed",
                        value = config.animationSpeed,
                        valueText = String.format(Locale.US, "%.2fx", config.animationSpeed),
                        valueRange = 0.3f..2.5f,
                        onValueChange = { v -> onUpdateConfig { it.copy(animationSpeed = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_speed_slider")
                    )
                    CompactSliderRow(
                        label = "3D Tilt",
                        value = config.depthTiltSensitivity,
                        valueText = String.format(Locale.US, "%.2fx", config.depthTiltSensitivity),
                        valueRange = 0.2f..2.5f,
                        onValueChange = { v -> onUpdateConfig { it.copy(depthTiltSensitivity = v) } },
                        sliderModifier = Modifier.testTag("tv_remote_tilt_slider")
                    )
                    CompactSliderRow(
                        label = "Latency",
                        value = state.latencyMs.toFloat(),
                        valueText = "${state.latencyMs}ms",
                        valueRange = -500f..500f,
                        onValueChange = { v -> onSetLatencyMs((v / 10f).roundToInt() * 10) },
                        sliderModifier = Modifier.testTag("tv_remote_latency_slider")
                    )
                }
            }

            // Rich Live-Synced Smoke, Depth/Materials, Audio/Stage, and Style Picker controls
            TvRemoteAdvancedControls(
                config = config,
                onUpdateConfig = onUpdateConfig
            )

            // Live Synced Lyrics Controls
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Lyrics, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Lyrics Overlay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        SquashSwitch(
                            checked = config.showLyricsOverlay,
                            onCheckedChange = { enabled -> onUpdateConfig { it.copy(showLyricsOverlay = enabled) } },
                            modifier = Modifier.testTag("tv_remote_lyrics_switch")
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LyricEngineStyle.entries, key = { it.name }) { eng ->
                            SquashFilterChip(
                                selected = config.lyricEngineStyle == eng,
                                onClick = { onUpdateConfig { it.copy(lyricEngineStyle = eng) } },
                                label = { Text(eng.shortLabel, maxLines = 1) },
                                modifier = Modifier.testTag("tv_remote_lyric_chip_${eng.name}")
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sync offset: ${lyricsOffsetMs} ms", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onAdjustLyricsOffset(-250L) }) { Text("-250ms") }
                            OutlinedButton(onClick = { onAdjustLyricsOffset(250L) }) { Text("+250ms") }
                        }
                    }
                }
            }

            // Video Background Selector
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Background Videos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    val allVideos = BUNDLED_VISUALIZER_VIDEOS + config.userVideos
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allVideos) { video ->
                            SquashFilterChip(
                                selected = config.selectedVideoId == video.id,
                                onClick = { onSelectVideo(video.id) },
                                label = { Text(video.title, maxLines = 1) }
                            )
                        }
                    }
                    if (selectedUserVideoLarge) {
                        Text(
                            text = stringResource(R.string.tv_large_video_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val m = totalSec / 60
    val s = totalSec % 60
    return String.format(Locale.US, "%d:%02d", m, s)
}
