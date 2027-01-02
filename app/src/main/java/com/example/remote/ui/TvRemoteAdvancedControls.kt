package com.example.remote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DepthMaterial
import com.example.model.FireOrigin
import com.example.model.MaterialPhysicsConfig
import com.example.model.ReactiveVisualizerColorMode
import com.example.model.RefillAudioDriver
import com.example.model.SandBassPulseMode
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.ui.components.CompactSliderRow
import com.example.ui.components.SquashFilterChip
import com.example.ui.components.SquashSwitch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Rich live-synced TV controls rendered on the phone TV remote screen:
 * - Smoke controls (expanded by default)
 * - Depth & Material physics (Sand / Fire / Smoke / None)
 * - Audio, Stage & Reactive Stem tuning
 * - Quick Visualizer Style picker
 */
@Composable
fun TvRemoteAdvancedControls(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvRemoteSmokeCard(config = config, onUpdateConfig = onUpdateConfig)
        TvRemoteDepthMaterialCard(config = config, onUpdateConfig = onUpdateConfig)
        TvRemoteAudioStageCard(config = config, onUpdateConfig = onUpdateConfig)
        TvRemoteStylePickerCard(config = config, onUpdateConfig = onUpdateConfig)
    }
}

@Composable
private fun TvRemoteSmokeCard(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    var expanded by remember { mutableStateOf(true) }
    val smoke = config.smokePhysics

    CollapsibleRemoteCard(
        title = "Smoke Controls",
        icon = Icons.Default.Cloud,
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
        testTag = "tv_remote_smoke_card"
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Global Smoke Overlay",
                style = MaterialTheme.typography.bodyMedium
            )
            SquashSwitch(
                checked = config.isSmokeActive,
                onCheckedChange = { enabled ->
                    onUpdateConfig {
                        it.withAtmosphereMode(
                            if (enabled) com.example.model.StageAtmosphereMode.SMOKE
                            else com.example.model.StageAtmosphereMode.OFF
                        )
                    }
                },
                modifier = Modifier.testTag("tv_remote_smoke_switch")
            )
        }
        Text(
            text = "Smoke shows on TV Normal and High-End profiles.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        CompactSliderRow(
            label = "Density",
            value = config.smokeDensity,
            valueText = "${(config.smokeDensity * 100).roundToInt()}%",
            valueRange = 0f..1.5f,
            onValueChange = { v -> onUpdateConfig { it.copy(smokeDensity = v) } },
            sliderModifier = Modifier.testTag("tv_remote_smoke_density_slider")
        )
        MaterialPhysicsSliders(
            prefix = "smoke",
            physics = smoke,
            onChange = { next -> onUpdateConfig { it.copy(smokePhysics = next) } }
        )
    }
}

@Composable
private fun TvRemoteDepthMaterialCard(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    CollapsibleRemoteCard(
        title = "Depth & Materials",
        icon = Icons.Default.Layers,
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
        testTag = "tv_remote_depth_card"
    ) {
        Text("Material", style = MaterialTheme.typography.labelLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DepthMaterial.entries) { mat ->
                SquashFilterChip(
                    selected = config.depthMaterial == mat,
                    onClick = { onUpdateConfig { it.copy(depthMaterial = mat) } },
                    label = { Text(mat.label, maxLines = 1) }
                )
            }
        }
        CompactSliderRow(
            label = "Depth",
            value = config.depthStrength,
            valueText = "${(config.depthStrength * 100).roundToInt()}%",
            valueRange = 0f..2.0f,
            onValueChange = { v -> onUpdateConfig { it.copy(depthStrength = v) } }
        )
        CompactSliderRow(
            label = "Mat Opacity",
            value = config.depthMaterialOpacity,
            valueText = "${(config.depthMaterialOpacity * 100).roundToInt()}%",
            valueRange = 0f..1f,
            onValueChange = { v -> onUpdateConfig { it.copy(depthMaterialOpacity = v) } }
        )
        CompactSliderRow(
            label = "Move Amt",
            value = config.depthMovementAmount,
            valueText = String.format(Locale.US, "%.2fx", config.depthMovementAmount),
            valueRange = 0f..2.0f,
            onValueChange = { v -> onUpdateConfig { it.copy(depthMovementAmount = v) } }
        )
        CompactSliderRow(
            label = "Move Spd",
            value = config.depthMovementSpeed,
            valueText = String.format(Locale.US, "%.2fx", config.depthMovementSpeed),
            valueRange = 0.2f..2.5f,
            onValueChange = { v -> onUpdateConfig { it.copy(depthMovementSpeed = v) } }
        )

        when (config.depthMaterial) {
            DepthMaterial.SAND -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Match Artwork Color", style = MaterialTheme.typography.bodySmall)
                    SquashSwitch(
                        checked = config.sandMatchArtworkColor,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(sandMatchArtworkColor = on) } }
                    )
                }
                CompactSliderRow(
                    label = "Sand Spd",
                    value = config.sandSpeed,
                    valueText = String.format(Locale.US, "%.2fx", config.sandSpeed),
                    valueRange = 0f..2f,
                    onValueChange = { v -> onUpdateConfig { it.copy(sandSpeed = v) } }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Bass Pulse", style = MaterialTheme.typography.bodySmall)
                    SquashSwitch(
                        checked = config.sandBassPulseEnabled,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(sandBassPulseEnabled = on) } }
                    )
                }
                if (config.sandBassPulseEnabled) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SandBassPulseMode.entries) { mode ->
                            SquashFilterChip(
                                selected = config.sandBassPulseMode == mode,
                                onClick = { onUpdateConfig { it.copy(sandBassPulseMode = mode) } },
                                label = { Text(mode.label, maxLines = 1) }
                            )
                        }
                    }
                    CompactSliderRow(
                        label = "Pulse Str",
                        value = config.sandBassPulseStrength,
                        valueText = String.format(Locale.US, "%.2fx", config.sandBassPulseStrength),
                        valueRange = 0.2f..2f,
                        onValueChange = { v -> onUpdateConfig { it.copy(sandBassPulseStrength = v) } }
                    )
                }
                MaterialPhysicsSliders(
                    prefix = "sand",
                    physics = config.sandPhysics,
                    onChange = { next -> onUpdateConfig { it.copy(sandPhysics = next) } }
                )
            }
            DepthMaterial.FIRE -> {
                Text("Fire Origin", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FireOrigin.entries) { origin ->
                        SquashFilterChip(
                            selected = config.fireOrigin == origin,
                            onClick = { onUpdateConfig { it.copy(fireOrigin = origin) } },
                            label = { Text(origin.label, maxLines = 1) }
                        )
                    }
                }
                MaterialPhysicsSliders(
                    prefix = "fire",
                    physics = config.firePhysics,
                    onChange = { next -> onUpdateConfig { it.copy(firePhysics = next) } }
                )
            }
            else -> Unit
        }
    }
}

@Composable
private fun TvRemoteAudioStageCard(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    CollapsibleRemoteCard(
        title = "Audio, Stage & Video",
        icon = Icons.Default.Tune,
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
        testTag = "tv_remote_audio_stage_card"
    ) {
        CompactSliderRow(
            label = "Drum Sens",
            value = config.drumSensitivity,
            valueText = String.format(Locale.US, "%.2fx", config.drumSensitivity),
            valueRange = 0.3f..2.5f,
            onValueChange = { v -> onUpdateConfig { it.copy(drumSensitivity = v) } }
        )
        CompactSliderRow(
            label = "Freq Tilt",
            value = config.frequencyTilt,
            valueText = String.format(Locale.US, "%+.2f", config.frequencyTilt),
            valueRange = -1f..1f,
            onValueChange = { v -> onUpdateConfig { it.copy(frequencyTilt = v) } }
        )
        CompactSliderRow(
            label = "Opacity",
            value = config.transparency,
            valueText = "${(config.transparency * 100).roundToInt()}%",
            valueRange = 0.1f..1f,
            onValueChange = { v -> onUpdateConfig { it.copy(transparency = v) } }
        )
        CompactSliderRow(
            label = "Vid Bright",
            value = config.videoBrightness,
            valueText = "${(config.videoBrightness * 100).roundToInt()}%",
            valueRange = 0.2f..1f,
            onValueChange = { v -> onUpdateConfig { it.copy(videoBrightness = v) } }
        )
        CompactSliderRow(
            label = "Vid Bass",
            value = config.videoBassBoostIntensity,
            valueText = "${(config.videoBassBoostIntensity * 100).roundToInt()}%",
            valueRange = 0f..1f,
            onValueChange = { v -> onUpdateConfig { it.copy(videoBassBoostIntensity = v) } }
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                SquashFilterChip(
                    selected = config.useOledBlackBg,
                    onClick = { onUpdateConfig { it.copy(useOledBlackBg = !it.useOledBlackBg) } },
                    label = { Text("OLED Black") }
                )
            }
            item {
                SquashFilterChip(
                    selected = config.showAlbumArtBg,
                    onClick = { onUpdateConfig { it.copy(showAlbumArtBg = !it.showAlbumArtBg) } },
                    label = { Text("Art Backdrop") }
                )
            }
            item {
                SquashFilterChip(
                    selected = config.videoBassBoostEnabled,
                    onClick = { onUpdateConfig { it.copy(videoBassBoostEnabled = !it.videoBassBoostEnabled) } },
                    label = { Text("Video Bass") }
                )
            }
        }
        Text("Reactive Stems", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                SquashFilterChip(
                    selected = config.reactiveBassEnabled,
                    onClick = { onUpdateConfig { it.copy(reactiveBassEnabled = !it.reactiveBassEnabled) } },
                    label = { Text("Bass") }
                )
            }
            item {
                SquashFilterChip(
                    selected = config.reactiveSnareEnabled,
                    onClick = { onUpdateConfig { it.copy(reactiveSnareEnabled = !it.reactiveSnareEnabled) } },
                    label = { Text("Snare") }
                )
            }
            item {
                SquashFilterChip(
                    selected = config.reactiveHiHatEnabled,
                    onClick = { onUpdateConfig { it.copy(reactiveHiHatEnabled = !it.reactiveHiHatEnabled) } },
                    label = { Text("Hi-Hat") }
                )
            }
            item {
                SquashFilterChip(
                    selected = config.reactiveVocalsEnabled,
                    onClick = { onUpdateConfig { it.copy(reactiveVocalsEnabled = !it.reactiveVocalsEnabled) } },
                    label = { Text("Vocals") }
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ReactiveVisualizerColorMode.entries) { mode ->
                SquashFilterChip(
                    selected = config.reactiveColorMode == mode,
                    onClick = { onUpdateConfig { it.copy(reactiveColorMode = mode) } },
                    label = { Text(mode.label, maxLines = 1) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvRemoteStylePickerCard(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    CollapsibleRemoteCard(
        title = "All Visualizer Styles",
        icon = Icons.Default.Palette,
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
        testTag = "tv_remote_style_picker_card"
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            VisualizerStyle.entries.forEach { style ->
                SquashFilterChip(
                    selected = config.styleIndex == style.index,
                    onClick = { onUpdateConfig { it.copy(styleIndex = style.index) } },
                    label = { Text(style.title, maxLines = 1) }
                )
            }
        }
    }
}

@Composable
private fun MaterialPhysicsSliders(
    prefix: String,
    physics: MaterialPhysicsConfig,
    onChange: (MaterialPhysicsConfig) -> Unit
) {
    CompactSliderRow(
        label = "Amount",
        value = physics.amount,
        valueText = "${(physics.amount * 100).roundToInt()}%",
        valueRange = 0.1f..1.5f,
        onValueChange = { v -> onChange(physics.copy(amount = v)) },
        sliderModifier = Modifier.testTag("tv_remote_${prefix}_amount_slider")
    )
    CompactSliderRow(
        label = "Opacity",
        value = physics.opacity,
        valueText = "${(physics.opacity * 100).roundToInt()}%",
        valueRange = 0f..1f,
        onValueChange = { v -> onChange(physics.copy(opacity = v)) },
        sliderModifier = Modifier.testTag("tv_remote_${prefix}_opacity_slider")
    )
    CompactSliderRow(
        label = "Weight",
        value = physics.weight,
        valueText = String.format(Locale.US, "%.2fx", physics.weight),
        valueRange = 0.2f..2.5f,
        onValueChange = { v -> onChange(physics.copy(weight = v)) },
        sliderModifier = Modifier.testTag("tv_remote_${prefix}_weight_slider")
    )
    CompactSliderRow(
        label = "Thickness",
        value = physics.thickness,
        valueText = String.format(Locale.US, "%.2fx", physics.thickness),
        valueRange = 0.2f..2.0f,
        onValueChange = { v -> onChange(physics.copy(thickness = v)) },
        sliderModifier = Modifier.testTag("tv_remote_${prefix}_thickness_slider")
    )
    CompactSliderRow(
        label = "Refill Spd",
        value = physics.refillSpeed,
        valueText = String.format(Locale.US, "%.2fx", physics.refillSpeed),
        valueRange = 0f..2.5f,
        onValueChange = { v -> onChange(physics.copy(refillSpeed = v)) },
        sliderModifier = Modifier.testTag("tv_remote_${prefix}_refill_slider")
    )
    Text("Audio Driver", style = MaterialTheme.typography.labelMedium)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(RefillAudioDriver.entries) { driver ->
            SquashFilterChip(
                selected = physics.refillAudioDriver == driver,
                onClick = { onChange(physics.copy(refillAudioDriver = driver)) },
                label = { Text(driver.label, maxLines = 1) }
            )
        }
    }
}

@Composable
private fun CollapsibleRemoteCard(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    content()
                }
            }
        }
    }
}
