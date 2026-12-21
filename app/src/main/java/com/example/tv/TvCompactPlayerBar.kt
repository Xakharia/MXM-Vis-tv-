package com.example.tv

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.PlaybackMetadata
import com.example.remote.TvHostUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

/**
 * Compact bottom player bar for Android TV (104 dp high, rounded corners, 65% black scrim).
 * Left-to-right: artwork (64 dp), title & artist (2 lines), prev/play-pause/next,
 * seek bar + elapsed/total, volume indicator, settings button, connection chip + transfer progress.
 */
@Composable
fun TvCompactPlayerBar(
    visible: Boolean,
    playback: PlaybackMetadata,
    albumBitmap: Bitmap?,
    volumePercent: Int,
    tvUi: TvHostUiState,
    activeStyleTitle: String,
    playPauseFocusRequester: FocusRequester,
    settingsFocusRequester: FocusRequester,
    onPrev: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevVisualizer: () -> Unit,
    onNextVisualizer: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onReturnToStage: () -> Unit,
    onAnyKey: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(300)),
        exit = fadeOut(animationSpec = tween(300)),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xA6080B12), // ~65% black scrim
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        onAnyKey()
                        if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                            event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                        ) {
                            onReturnToStage()
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
                .testTag("tv_compact_player_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 52 dp Artwork
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (albumBitmap != null) {
                        Image(
                            bitmap = albumBitmap.asImageBitmap(),
                            contentDescription = "Album artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(52.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Title & Artist + active visualizer subtitle
                val displayTitle = if (playback.title.isBlank() || playback.title == "No Track Playing") {
                    stringResource(R.string.tv_nothing_playing)
                } else {
                    playback.title
                }
                Column(
                    modifier = Modifier.width(148.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = displayTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = playback.artist.ifBlank { tvUi.connectedPhoneName ?: stringResource(R.string.tv_waiting_title) },
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeStyleTitle,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Prev / Play-Pause / Next track
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvFocusableSurface(
                        onClick = onPrev,
                        shape = RoundedCornerShape(50),
                        containerColor = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("tv_prev_track_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous track", tint = Color.White)
                        }
                    }
                    TvFocusableSurface(
                        onClick = onTogglePlayPause,
                        shape = RoundedCornerShape(50),
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                        modifier = Modifier
                            .size(48.dp)
                            .focusRequester(playPauseFocusRequester)
                            .testTag("tv_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    TvFocusableSurface(
                        onClick = onNext,
                        shape = RoundedCornerShape(50),
                        containerColor = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("tv_next_track_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next track", tint = Color.White)
                        }
                    }
                }

                // Dedicated Prev / Next Visualizer buttons (avoids D-pad Left/Right conflict!)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvFocusableSurface(
                        onClick = onPrevVisualizer,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = Color.White.copy(alpha = 0.10f),
                        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("tv_prev_visualizer_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.ChevronLeft,
                                contentDescription = "Previous visualizer",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    TvFocusableSurface(
                        onClick = onNextVisualizer,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = Color.White.copy(alpha = 0.10f),
                        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("tv_next_visualizer_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = "Next visualizer",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Seekable progress bar + elapsed/total
                val dur = playback.durationMs.coerceAtLeast(1L)
                val progress = (playback.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                TvFocusableSurface(
                    onClick = onTogglePlayPause,
                    onLeftKey = {
                        onSeekTo((playback.positionMs - 5_000L).coerceAtLeast(0L))
                        true
                    },
                    onRightKey = {
                        onSeekTo((playback.positionMs + 5_000L).coerceAtMost(playback.durationMs.coerceAtLeast(0L)))
                        true
                    },
                    shape = RoundedCornerShape(12.dp),
                    containerColor = Color.Transparent,
                    modifier = Modifier.weight(1f)
                ) { focused ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = if (focused) MaterialTheme.colorScheme.primary else Color.White,
                            trackColor = Color.White.copy(alpha = 0.22f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatTimeMs(playback.positionMs),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 14.sp,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                            Text(
                                text = formatTimeMs(playback.durationMs),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 14.sp,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                        }
                    }
                }

                // Volume indicator
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Volume",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "$volumePercent%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }

                // Settings button
                TvFocusableSurface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(50),
                    containerColor = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier
                        .size(48.dp)
                        .focusRequester(settingsFocusRequester)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                    }
                }

                // Connection chip + transfer progress
                val chipText = when {
                    tvUi.transferProgress != null -> "${(tvUi.transferProgress.fraction * 100f).toInt()}%"
                    tvUi.isPhoneConnected -> "Phone: ${tvUi.connectedPhoneName ?: "Connected"}"
                    else -> stringResource(R.string.tv_waiting_title)
                }
                val dotColor = if (tvUi.isPhoneConnected) Color(0xFF00E676) else Color(0xFFFFB74D)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(dotColor, CircleShape)
                            )
                            Text(
                                text = chipText,
                                fontSize = 13.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(96.dp)
                            )
                        }
                        tvUi.transferProgress?.let { tp ->
                            LinearProgressIndicator(
                                progress = { tp.fraction },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = Color.White.copy(alpha = 0.18f),
                                modifier = Modifier
                                    .width(106.dp)
                                    .padding(top = 3.dp)
                                    .height(3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}
