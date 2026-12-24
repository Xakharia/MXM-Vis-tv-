package com.example.ui.power

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.POWER_SAVING_FPS_OPTIONS
import com.example.model.POWER_SAVING_RESOLUTION_OPTIONS
import com.example.model.PowerSavingConfig
import com.example.model.PowerSavingPreset
import com.example.model.PowerSavingRuntimeState
import com.example.model.ThermalTriggerLevel
import com.example.ui.components.CompactSliderRow
import com.example.ui.components.SquashFilterChip
import com.example.ui.components.SquashSwitch
import com.example.ui.components.glassBorderStroke
import com.example.ui.components.glassContainerColor
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PowerSavingScreen(
    config: PowerSavingConfig,
    runtimeState: PowerSavingRuntimeState,
    onUpdateConfig: ((PowerSavingConfig) -> PowerSavingConfig) -> Unit,
    onApplyPreset: (PowerSavingPreset) -> Unit,
    onResetDefaults: () -> Unit,
    onRefreshThermal: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        onRefreshThermal()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("power_saving_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Header + Master Switch + Live Telemetry
            item {
                MasterStatusCard(
                    config = config,
                    runtimeState = runtimeState,
                    onToggleMaster = { enabled -> onUpdateConfig { it.copy(enabled = enabled) } },
                    onRefreshThermal = onRefreshThermal
                )
            }

            // 2. Quick Presets
            item {
                PowerSectionCard(
                    title = "Quick Presets",
                    icon = Icons.Default.Tune
                ) {
                    Text(
                        text = "Choose a starting profile, or customize every option below. Your normal visual settings are never overwritten.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PowerSavingPreset.entries.forEach { preset ->
                            SquashFilterChip(
                                selected = false,
                                onClick = { onApplyPreset(preset) },
                                label = { Text(preset.label, maxLines = 1) },
                                modifier = Modifier.testTag("power_preset_${preset.name.lowercase()}")
                            )
                        }
                        OutlinedButton(
                            onClick = onResetDefaults,
                            modifier = Modifier.testTag("power_preset_reset")
                        ) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = "Reset power saving options",
                                modifier = Modifier.size(18.dp)
                            )
                            Text(" Reset", maxLines = 1)
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PowerSavingPreset.entries.forEach { preset ->
                            Text(
                                text = "${preset.label}: ${preset.subtitle}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 3. Auto-Protection & Notifications
            item {
                PowerSectionCard(
                    title = "Overheat & Battery Triggers",
                    icon = Icons.Default.NotificationsActive
                ) {
                    PowerToggleRow(
                        title = "Auto-Enable on Device Heat",
                        subtitle = "Turns on Power Saving Mode automatically when the phone warms up",
                        checked = config.autoThermalEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(autoThermalEnabled = v) } },
                        testTag = "power_auto_thermal_switch"
                    )
                    if (config.autoThermalEnabled) {
                        Text(
                            text = "Thermal trigger level",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ThermalTriggerLevel.entries.forEach { level ->
                                SquashFilterChip(
                                    selected = config.thermalTriggerLevel == level,
                                    onClick = { onUpdateConfig { it.copy(thermalTriggerLevel = level) } },
                                    label = { Text(level.label, maxLines = 1) },
                                    modifier = Modifier.testTag("power_thermal_level_${level.name.lowercase()}")
                                )
                            }
                        }
                        PowerToggleRow(
                            title = "Battery Temperature Cutoff",
                            subtitle = "Also trigger if battery reaches the limit below",
                            checked = config.batteryTempCutoffEnabled,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(batteryTempCutoffEnabled = v) } },
                            testTag = "power_temp_cutoff_switch"
                        )
                        if (config.batteryTempCutoffEnabled) {
                            CompactSliderRow(
                                label = "Temp Limit",
                                value = config.batteryTempCutoffC,
                                valueText = "${config.batteryTempCutoffC.roundToInt()}°C",
                                valueRange = 36f..46f,
                                onValueChange = { v ->
                                    onUpdateConfig { it.copy(batteryTempCutoffC = v.roundToInt().toFloat()) }
                                },
                                modifier = Modifier.testTag("power_temp_cutoff_slider")
                            )
                        }
                    }
                    PowerToggleRow(
                        title = "Send Notification on Auto-Enable",
                        subtitle = "Alerts you when Power Saving turns on from heat or low battery",
                        checked = config.notifyOnOverheat,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(notifyOnOverheat = v) } },
                        testTag = "power_notify_switch"
                    )
                    PowerToggleRow(
                        title = "Auto-Enable on Low Battery",
                        subtitle = "Turns on when battery drops below threshold while unplugged",
                        checked = config.autoLowBatteryEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(autoLowBatteryEnabled = v) } },
                        testTag = "power_auto_battery_switch"
                    )
                    if (config.autoLowBatteryEnabled) {
                        CompactSliderRow(
                            label = "Battery Level",
                            value = config.lowBatteryThresholdPercent.toFloat(),
                            valueText = "${config.lowBatteryThresholdPercent}%",
                            valueRange = 10f..40f,
                            onValueChange = { v ->
                                onUpdateConfig { it.copy(lowBatteryThresholdPercent = v.roundToInt()) }
                            },
                            modifier = Modifier.testTag("power_battery_threshold_slider")
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Cooldown behavior info",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "When your phone cools down, a small popup will ask if you want to turn Power Saving Mode off or keep it on.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 4. App Workload & Performance Caps
            item {
                PowerSectionCard(
                    title = "App Workload & Quality",
                    icon = Icons.Default.Speed
                ) {
                    PowerToggleRow(
                        title = "Cap Frame Rate (Max FPS)",
                        subtitle = "Limits visualizer rendering speed to reduce GPU/CPU work",
                        checked = config.capFpsEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(capFpsEnabled = v) } },
                        testTag = "power_cap_fps_switch"
                    )
                    if (config.capFpsEnabled) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            POWER_SAVING_FPS_OPTIONS.forEach { fps ->
                                SquashFilterChip(
                                    selected = config.maxFps == fps,
                                    onClick = { onUpdateConfig { it.copy(maxFps = fps) } },
                                    label = { Text("$fps FPS", maxLines = 1) },
                                    modifier = Modifier.testTag("power_fps_$fps")
                                )
                            }
                        }
                    }

                    PowerToggleRow(
                        title = "Lower Render Resolution",
                        subtitle = "Scales OpenGL internal buffer size to draw fewer pixels",
                        checked = config.reduceResolutionEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(reduceResolutionEnabled = v) } },
                        testTag = "power_res_switch"
                    )
                    if (config.reduceResolutionEnabled) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            POWER_SAVING_RESOLUTION_OPTIONS.forEach { scale ->
                                val pct = (scale * 100).roundToInt()
                                SquashFilterChip(
                                    selected = kotlin.math.abs(config.resolutionScale - scale) < 0.03f,
                                    onClick = { onUpdateConfig { it.copy(resolutionScale = scale) } },
                                    label = { Text("$pct%", maxLines = 1) },
                                    modifier = Modifier.testTag("power_res_$pct")
                                )
                            }
                        }
                    }

                    PowerToggleRow(
                        title = "Reduce Shader & Particle Quality",
                        subtitle = "Lowers smoke, depth strength, splat density & 3D tilt processing",
                        checked = config.reduceShaderQualityEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(reduceShaderQualityEnabled = v) } },
                        testTag = "power_shader_quality_switch"
                    )
                    PowerToggleRow(
                        title = "Switch to Low-Power Canvas Engine",
                        subtitle = "Temporarily replaces OpenGL ES shaders with lightweight 2D Canvas",
                        checked = config.forceCanvasEngineEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(forceCanvasEngineEnabled = v) } },
                        testTag = "power_canvas_engine_switch"
                    )
                    PowerToggleRow(
                        title = "Reduce Lyric & Visual Motion",
                        subtitle = "Pauses modern lyric animations & caps visualizer motion speed",
                        checked = config.disableLyricMotionEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(disableLyricMotionEnabled = v) } },
                        testTag = "power_lyric_motion_switch"
                    )
                    PowerToggleRow(
                        title = "Slow Background Position Polling",
                        subtitle = "Polls external player progress every 750ms instead of 250ms",
                        checked = config.reduceBackgroundPollingEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(reduceBackgroundPollingEnabled = v) } },
                        testTag = "power_bg_poll_switch"
                    )
                }
            }

            // 5. Display, Brightness & Effects
            item {
                PowerSectionCard(
                    title = "Display & Visual Effects",
                    icon = Icons.Default.BrightnessLow
                ) {
                    PowerToggleRow(
                        title = "Lower In-App Screen Brightness",
                        subtitle = "Dims this app window only and restores system brightness when off",
                        checked = config.dimBrightnessEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(dimBrightnessEnabled = v) } },
                        testTag = "power_brightness_switch"
                    )
                    if (config.dimBrightnessEnabled) {
                        CompactSliderRow(
                            label = "Brightness",
                            value = config.appBrightnessPercent.toFloat(),
                            valueText = "${config.appBrightnessPercent}%",
                            valueRange = 5f..100f,
                            onValueChange = { v ->
                                onUpdateConfig { it.copy(appBrightnessPercent = v.roundToInt()) }
                            },
                            modifier = Modifier.testTag("power_brightness_slider")
                        )
                    }
                    PowerToggleRow(
                        title = "Disable Glow / Bloom Passes",
                        subtitle = "Skips multi-pass GPU bloom blur for major power savings",
                        checked = config.disableBloomEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(disableBloomEnabled = v) } },
                        testTag = "power_bloom_switch"
                    )
                    PowerToggleRow(
                        title = "Disable Glass & Blur Effects",
                        subtitle = "Turns off unfocused menu blur and translucent glass layers",
                        checked = config.disableGlassAndBlurEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(disableGlassAndBlurEnabled = v) } },
                        testTag = "power_glass_blur_switch"
                    )
                    PowerToggleRow(
                        title = "Disable Menu & Stage Animations",
                        subtitle = "Turns off spring pop-ins and fade/blur transitions",
                        checked = config.disableMenuAnimationsEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(disableMenuAnimationsEnabled = v) } },
                        testTag = "power_menu_anim_switch"
                    )
                    PowerToggleRow(
                        title = "Use OLED Black Background",
                        subtitle = "Turns off album art backdrop to save power on OLED screens",
                        checked = config.oledBlackBgEnabled,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(oledBlackBgEnabled = v) } },
                        testTag = "power_oled_black_switch"
                    )
                }
            }

            // 6. Platform transparency notice
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = glassContainerColor(),
                    border = glassBorderStroke(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Phone only — never synced to TV. Note: Android prevents apps from capping hardware CPU speed directly or isolating app-only heat. These options lower this app's own workload and monitor device-wide thermal status.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MasterStatusCard(
    config: PowerSavingConfig,
    runtimeState: PowerSavingRuntimeState,
    onToggleMaster: (Boolean) -> Unit,
    onRefreshThermal: () -> Unit
) {
    val thermal = runtimeState.thermal
    val isHot = thermal.thermalStatusCode >= 2 ||
        (thermal.batteryTempC != null && config.batteryTempCutoffEnabled && thermal.batteryTempC >= config.batteryTempCutoffC)
    val accentColor = when {
        config.enabled -> MaterialTheme.colorScheme.primary
        isHot -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = glassContainerColor(alphaBoost = if (config.enabled) 0.12f else 0.04f),
        border = BorderStroke(if (config.enabled) 1.5.dp else 1.dp, accentColor.copy(alpha = if (config.enabled) 0.8f else 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("power_saving_status_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.BatterySaver,
                        contentDescription = "Power Saving Mode",
                        tint = if (config.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Column {
                        Text(
                            text = "Power Saving Mode",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                config.enabled && runtimeState.autoActivatedByHeat -> "Active (auto-enabled by heat)"
                                config.enabled -> "Active on this phone"
                                else -> "Off — full quality running"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (config.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                SquashSwitch(
                    checked = config.enabled,
                    onCheckedChange = onToggleMaster,
                    modifier = Modifier.testTag("power_saving_master_switch")
                )
            }

            // Live device telemetry chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryTile(
                    icon = Icons.Default.DeviceThermostat,
                    label = "Thermal",
                    value = thermal.thermalStatusLabel,
                    highlight = if (thermal.thermalStatusCode >= 2) MaterialTheme.colorScheme.error else null,
                    modifier = Modifier.weight(1f)
                )
                TelemetryTile(
                    icon = Icons.Default.DeviceThermostat,
                    label = "Battery Temp",
                    value = thermal.batteryTempC?.let { "%.1f°C".format(it) } ?: "N/A",
                    highlight = if (thermal.batteryTempC != null && thermal.batteryTempC >= config.batteryTempCutoffC) {
                        MaterialTheme.colorScheme.error
                    } else null,
                    modifier = Modifier.weight(1f)
                )
                TelemetryTile(
                    icon = if (thermal.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                    label = if (thermal.isCharging) "Charging" else "Battery",
                    value = thermal.batteryPercent?.let { "$it%" } ?: "N/A",
                    highlight = null,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefreshThermal,
                    modifier = Modifier.testTag("power_refresh_thermal_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh thermal and battery readings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val tags = config.activeSummaryTags()
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tags.forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (config.enabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            }
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = if (config.enabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryTile(
    icon: ImageVector,
    label: String,
    value: String,
    highlight: Color?,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = highlight ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = highlight ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PowerSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = glassContainerColor(),
        border = glassBorderStroke(),
        modifier = Modifier.fillMaxWidth()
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
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            content()
        }
    }
}

@Composable
private fun PowerToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SquashSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
