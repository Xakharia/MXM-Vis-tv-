package com.example.tv

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
 * Compact bottom player bar for Android TV (rounded corners, 65% black scrim).
 * Left-to-right: artwork, title/artist/style, Settings button (on the left of media controls),
 * prev/play-pause/next, visualizer prev/next, volume indicator, connection chip + transfer progress.
 *
 * Fades out smoothly to 70% transparent (30% opacity) when there is no remote movement.
 */
@Composable
fun TvCompactPlayerBar(
    visible: Boolean,
    isIdleFaded: Boolean,
    playback: PlaybackMetadata,
    albumBitmap: Bitmap?,
    volumePercent: Int,
    isVolumeMuted: Boolean = false,
    tvUi: TvHostUiState,
    activeStyleTitle: String,
    playPauseFocusRequester: FocusRequester,
    settingsFocusRequester: FocusRequester,
    onPrev: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevVisualizer: () -> Unit,
    onNextVisualizer: () -> Unit,
    onOpenSettings: () -> Unit,
    onReturnToStage: () -> Unit,
    onAnyKey: () -> Unit,
    fastFlatMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val idleAlpha = if (fastFlatMode) {
        if (isIdleFaded) 0f else 1.0f
    } else {
        val animated by animateFloatAsState(
            targetValue = if (isIdleFaded) 0f else 1.0f,
            animationSpec = tween(durationMillis = if (isIdleFaded) 550 else 180),
            label = "tv_player_bar_idle_alpha"
        )
        animated
    }

    AnimatedVisibility(
        visible = visible,
        enter = if (fastFlatMode) androidx.compose.animation.EnterTransition.None else fadeIn(animationSpec = tween(260)),
        exit = if (fastFlatMode) androidx.compose.animation.ExitTransition.None else fadeOut(animationSpec = tween(260)),
        modifier = modifier.graphicsLayer { alpha = idleAlpha }
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (fastFlatMode) Color(0xFF0B101B) else Color(0xA6080B12),
            border = BorderStroke(1.dp, if (fastFlatMode) Color(0xFF28344B) else Color.White.copy(alpha = 0.14f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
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
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 30 dp compact Artwork
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.animation.Crossfade(
                        targetState = albumBitmap?.takeUnless { it.isRecycled },
                        animationSpec = tween(durationMillis = if (fastFlatMode) 0 else 500),
                        label = "tv_bar_artwork_fade"
                    ) { bmp ->
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Album artwork",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(30.dp)
                            )
                        } else {
                            Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Title / Artist / active visualizer compact row
                val displayTitle = if (playback.title.isBlank() || playback.title == "No Track Playing") {
                    stringResource(R.string.tv_nothing_playing)
                } else {
                    playback.title
                }
                val displayArtist = playback.artist.ifBlank { tvUi.connectedPhoneName ?: stringResource(R.string.tv_waiting_title) }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = displayTitle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "• $displayArtist",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Text(
                        text = activeStyleTitle,
                        fontSize = 10.sp,
                        lineHeight = 11.sp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Settings button placed on the LEFT side of media control buttons
                TvFocusableSurface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(50),
                    containerColor = Color.White.copy(alpha = 0.10f),
                    focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    modifier = Modifier
                        .size(32.dp)
                        .focusRequester(settingsFocusRequester)
                        .testTag("tv_settings_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Prev / Play-Pause / Next track
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvFocusableSurface(
                        onClick = onPrev,
                        shape = RoundedCornerShape(50),
                        containerColor = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("tv_prev_track_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.SkipPrevious,
                                contentDescription = "Previous track",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    TvFocusableSurface(
                        onClick = onTogglePlayPause,
                        shape = RoundedCornerShape(50),
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                        modifier = Modifier
                            .size(34.dp)
                            .focusRequester(playPauseFocusRequester)
                            .testTag("tv_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    TvFocusableSurface(
                        onClick = onNext,
                        shape = RoundedCornerShape(50),
                        containerColor = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("tv_next_track_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "Next track",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Dedicated Prev / Next Visualizer buttons (avoids D-pad Left/Right conflict!)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvFocusableSurface(
                        onClick = onPrevVisualizer,
                        shape = RoundedCornerShape(10.dp),
                        containerColor = Color.White.copy(alpha = 0.10f),
                        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("tv_prev_visualizer_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.ChevronLeft,
                                contentDescription = "Previous visualizer",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    TvFocusableSurface(
                        onClick = onNextVisualizer,
                        shape = RoundedCornerShape(10.dp),
                        containerColor = Color.White.copy(alpha = 0.10f),
                        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("tv_next_visualizer_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = "Next visualizer",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Volume indicator
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val volIcon = when {
                        isVolumeMuted || volumePercent == 0 -> Icons.AutoMirrored.Filled.VolumeOff
                        volumePercent < 50 -> Icons.AutoMirrored.Filled.VolumeDown
                        else -> Icons.AutoMirrored.Filled.VolumeUp
                    }
                    Icon(
                        imageVector = volIcon,
                        contentDescription = "Volume",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isVolumeMuted || volumePercent == 0) "Muted" else "$volumePercent%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = Color.White
                    )
                }

                // Connection chip + transfer progress
                val chipText = when {
                    tvUi.transferProgress != null -> "${(tvUi.transferProgress.fraction * 100f).toInt()}%"
                    tvUi.isPhoneConnected -> tvUi.connectedPhoneName ?: "Connected"
                    else -> stringResource(R.string.tv_waiting_title)
                }
                val dotColor = if (tvUi.isPhoneConnected) Color(0xFF00E676) else Color(0xFFFFB74D)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(dotColor, CircleShape)
                            )
                            Text(
                                text = chipText,
                                fontSize = 10.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(82.dp)
                            )
                        }
                        tvUi.transferProgress?.let { tp ->
                            LinearProgressIndicator(
                                progress = { tp.fraction },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = Color.White.copy(alpha = 0.18f),
                                modifier = Modifier
                                    .width(84.dp)
                                    .padding(top = 2.dp)
                                    .height(2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Ultra-thin music progress bar pinned to the very bottom edge of the TV screen:
 * very small elapsed time on the left, thin progress line with a small breathing dot
 * indicating playback position, and very small total duration on the right.
 * Fades smoothly to 70% transparent (30% opacity) when idle.
 */
@Composable
fun TvBottomProgressStrip(
    visible: Boolean,
    isIdleFaded: Boolean,
    playback: PlaybackMetadata,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onAnyKey: () -> Unit,
    fastFlatMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val idleAlpha = if (fastFlatMode) {
        if (isIdleFaded) 0.30f else 1.0f
    } else {
        val animated by animateFloatAsState(
            targetValue = if (isIdleFaded) 0.30f else 1.0f,
            animationSpec = tween(durationMillis = if (isIdleFaded) 550 else 180),
            label = "tv_bottom_progress_idle_alpha"
        )
        animated
    }
    val breath = if (fastFlatMode) {
        0.25f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "tv_progress_ball_breath")
        val animatedBreath by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "tv_progress_ball_scale"
        )
        animatedBreath
    }
    val accentColor = MaterialTheme.colorScheme.primary
    val dur = playback.durationMs.coerceAtLeast(1L)
    val progress = (playback.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    AnimatedVisibility(
        visible = visible,
        enter = if (fastFlatMode) androidx.compose.animation.EnterTransition.None else fadeIn(animationSpec = tween(220)),
        exit = if (fastFlatMode) androidx.compose.animation.ExitTransition.None else fadeOut(animationSpec = tween(220)),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = idleAlpha }
            .testTag("tv_bottom_progress_strip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = formatTimeMs(playback.positionMs),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1
            )

            TvFocusableSurface(
                onClick = {
                    onAnyKey()
                    onTogglePlayPause()
                },
                onLeftKey = {
                    onAnyKey()
                    onSeekTo((playback.positionMs - 5_000L).coerceAtLeast(0L))
                    true
                },
                onRightKey = {
                    onAnyKey()
                    onSeekTo((playback.positionMs + 5_000L).coerceAtMost(playback.durationMs.coerceAtLeast(0L)))
                    true
                },
                shape = RoundedCornerShape(50),
                containerColor = Color.Transparent,
                focusedContainerColor = Color.White.copy(alpha = 0.08f),
                modifier = Modifier
                    .weight(1f)
                    .height(20.dp)
                    .testTag("tv_bottom_seek_bar")
            ) { focused ->
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .padding(horizontal = 4.dp)
                ) {
                    val cy = size.height * 0.5f
                    val trackH = if (focused) 3.dp.toPx() else 2.dp.toPx()
                    val radius = trackH * 0.5f
                    val fillW = size.width * progress

                    // Background track
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (focused) 0.34f else 0.22f),
                        topLeft = Offset(0f, cy - radius),
                        size = Size(size.width, trackH),
                        cornerRadius = CornerRadius(radius, radius)
                    )

                    // Played segment
                    if (fillW > 0.5f) {
                        drawRoundRect(
                            color = accentColor.copy(alpha = if (focused) 1f else 0.9f),
                            topLeft = Offset(0f, cy - radius),
                            size = Size(fillW, trackH),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                    }

                    // Small breathing ball showing current playback position
                    val ballX = fillW.coerceIn(0f, size.width)
                    val activeBreath = if (playback.isPlaying) breath else 0.25f
                    val coreR = (if (focused) 3.8.dp.toPx() else 3.0.dp.toPx()) + activeBreath * 1.1.dp.toPx()
                    val haloR = coreR + (2.5.dp.toPx() + activeBreath * 3.0.dp.toPx())

                    drawCircle(
                        color = accentColor.copy(alpha = 0.16f + activeBreath * 0.22f),
                        radius = haloR,
                        center = Offset(ballX, cy)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.92f),
                        radius = coreR,
                        center = Offset(ballX, cy)
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.55f),
                        radius = coreR * 0.55f,
                        center = Offset(ballX, cy)
                    )
                }
            }

            Text(
                text = formatTimeMs(playback.durationMs),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1
            )
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}
