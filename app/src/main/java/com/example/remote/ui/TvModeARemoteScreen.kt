package com.example.remote.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
    onSelectVideo: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val songPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let(onEnqueueLocalSong) }
    )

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
                            text = stringResource(R.string.tv_audio_mode_tv_plays),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Switch to Mode B shortcut
            OutlinedButton(
                onClick = onSwitchToPhonePlays,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_remote_switch_mode_b_button")
            ) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tv_audio_mode_phone_plays))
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

                    // Seek Bar
                    if (durationMs > 0L) {
                        Column {
                            Slider(
                                value = state.remotePositionMs.coerceIn(0L, durationMs).toFloat(),
                                onValueChange = { pos ->
                                    onSendCommand(RemoteCommandAction.SEEK, pos.toLong().toString())
                                },
                                valueRange = 0f..durationMs.toFloat(),
                                modifier = Modifier.testTag("tv_remote_seek_slider")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatMs(state.remotePositionMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily
                                )
                                Text(
                                    text = formatMs(durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily
                                )
                            }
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
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(32.dp))
                        }
                        FilledIconButton(
                            onClick = { onSendCommand(RemoteCommandAction.TOGGLE, null) },
                            modifier = Modifier
                                .size(64.dp)
                                .testTag("tv_remote_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (state.remoteIsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (state.remoteIsPlaying) "Pause" else "Play",
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(
                            onClick = { onSendCommand(RemoteCommandAction.NEXT, null) },
                            modifier = Modifier.testTag("tv_remote_next_button")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(32.dp))
                        }
                    }

                    // TV Volume
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Volume")
                        Slider(
                            value = localVolume,
                            onValueChange = { v ->
                                localVolume = v
                                onSendCommand(RemoteCommandAction.VOLUME_SET, v.roundToInt().toString())
                            },
                            valueRange = 0f..100f,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tv_remote_volume_slider")
                        )
                        Text(
                            text = "${localVolume.roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFontFamily
                        )
                    }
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
                                val next = (config.styleIndex - 1 + VisualizerStyle.entries.size) % VisualizerStyle.entries.size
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
                                val next = (config.styleIndex + 1) % VisualizerStyle.entries.size
                                onUpdateConfig { it.copy(styleIndex = next) }
                            },
                            modifier = Modifier.testTag("tv_remote_style_next_button")
                        ) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next style")
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(VisualizerColorScheme.entries) { scheme ->
                            FilterChip(
                                selected = config.colorScheme == scheme,
                                onClick = { onUpdateConfig { it.copy(colorScheme = scheme) } },
                                label = { Text(scheme.label, maxLines = 1) }
                            )
                        }
                    }
                }
            }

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
                        Switch(
                            checked = config.showLyricsOverlay,
                            onCheckedChange = { enabled -> onUpdateConfig { it.copy(showLyricsOverlay = enabled) } },
                            modifier = Modifier.testTag("tv_remote_lyrics_switch")
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LyricEngineStyle.entries) { eng ->
                            FilterChip(
                                selected = config.lyricEngineStyle == eng,
                                onClick = { onUpdateConfig { it.copy(lyricEngineStyle = eng) } },
                                label = { Text(eng.label, maxLines = 1) }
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
                            FilterChip(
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
