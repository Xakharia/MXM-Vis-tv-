package com.example.tv

import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.example.ui.components.SquashSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily

/**
 * Shared D-pad focus helper enforcing the TV spec:
 * 3 dp accent border + 1.05x scale on focus (never relying solely on Material ripple).
 */
@Composable
fun TvFocusableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLeftKey: (() -> Boolean)? = null,
    onRightKey: (() -> Boolean)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(14.dp),
    containerColor: Color = Color(0xCC141B29),
    focusedContainerColor: Color = Color(0xE61B263B),
    unfocusedBorderColor: Color = Color.White.copy(alpha = 0.14f),
    borderWidthDp: Int = 3,
    content: @Composable (isFocused: Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val animationsEnabled = com.example.ui.components.LocalGlassStyleConfig.current.animationsEnabled
    val scale = if (animationsEnabled) {
        val animatedScale by animateFloatAsState(
            targetValue = if (focused) 1.05f else 1.0f,
            animationSpec = spring(stiffness = 500f, dampingRatio = 0.78f),
            label = "tv_focus_scale"
        )
        animatedScale
    } else {
        1.0f
    }
    val bg = if (animationsEnabled) {
        val animatedBg by animateColorAsState(
            targetValue = if (focused) focusedContainerColor else containerColor,
            label = "tv_focus_bg"
        )
        animatedBg
    } else {
        if (focused) focusedContainerColor else containerColor
    }
    val border = if (focused) {
        BorderStroke(borderWidthDp.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, unfocusedBorderColor)
    }

    Surface(
        shape = shape,
        color = bg,
        border = border,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> {
                        if (event.type == KeyEventType.KeyDown && native.isLongPress && onLongClick != null) {
                            onLongClick()
                            return@onPreviewKeyEvent true
                        }
                        if (event.type == KeyEventType.KeyDown && native.repeatCount == 1 && onLongClick != null) {
                            onLongClick()
                            return@onPreviewKeyEvent true
                        }
                        if (event.type == KeyEventType.KeyUp && native.repeatCount == 0) {
                            onClick()
                            return@onPreviewKeyEvent true
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (event.type == KeyEventType.KeyDown && onLeftKey != null) onLeftKey()
                        else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (event.type == KeyEventType.KeyDown && onRightKey != null) onRightKey()
                        else false
                    }
                    else -> false
                }
            }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        content(focused)
    }
}

@Composable
fun TvNavRow(
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TvFocusableSurface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun TvToggleRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    TvFocusableSurface(
        onClick = onToggle,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            SquashSwitch(checked = checked, onCheckedChange = { onToggle() })
        }
    }
}

@Composable
fun TvOptionCycleRow(
    title: String,
    valueLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    TvFocusableSurface(
        onClick = onNext,
        onLeftKey = { onPrev(); true },
        onRightKey = { onNext(); true },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = null,
                    tint = if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = valueLabel,
                    fontSize = 15.sp,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun TvSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    valueText: String,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
    val frac = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    TvFocusableSurface(
        onClick = { },
        onLeftKey = {
            onChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive))
            true
        },
        onRightKey = {
            onChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive))
            true
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.38f)
            )
            Box(
                modifier = Modifier
                    .weight(0.46f)
                    .height(8.dp)
                    .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .height(8.dp)
                        .background(
                            if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f),
                            RoundedCornerShape(50)
                        )
                )
            }
            Text(
                text = valueText,
                fontSize = 14.sp,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 48.dp)
            )
        }
    }
}

/**
 * Detects whether a lyric line contains primarily Arabic/Persian/Hebrew right-to-left characters.
 */
fun isRtlLyricText(text: String): Boolean {
    for (ch in text) {
        val dir = Character.getDirectionality(ch)
        if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE
        ) {
            return true
        }
        if (dir == Character.DIRECTIONALITY_LEFT_TO_RIGHT) {
            return false
        }
    }
    return false
}
