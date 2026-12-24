package com.example.power

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.DeviceThermalSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executor

/**
 * Monitors real device-wide thermal status (PowerManager API 29+) and battery
 * temperature/level/charging via ACTION_BATTERY_CHANGED. Strictly phone-only.
 */
class DeviceThermalMonitor(private val context: Context) {

    private val _snapshot = MutableStateFlow(DeviceThermalSnapshot(
        thermalApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    ))
    val snapshot: StateFlow<DeviceThermalSnapshot> = _snapshot.asStateFlow()

    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var started = false
    private var thermalListener: Any? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent != null) applyBatteryIntent(intent)
        }
    }

    fun start() {
        if (started) return
        started = true

        // Immediate sticky read of battery state
        runCatching {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(batteryReceiver, filter)
            }
            if (sticky != null) applyBatteryIntent(sticky)
        }

        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            runCatching {
                val initial = pm.currentThermalStatus
                updateThermalStatus(initial)
                val listener = PowerManager.OnThermalStatusChangedListener { status ->
                    updateThermalStatus(status)
                }
                thermalListener = listener
                pm.addThermalStatusListener(Executor { it.run() }, listener)
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { context.unregisterReceiver(batteryReceiver) }
        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener
            if (listener != null) {
                runCatching { pm.removeThermalStatusListener(listener) }
            }
            thermalListener = null
        }
    }

    fun refreshNow() {
        runCatching {
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (sticky != null) applyBatteryIntent(sticky)
        }
        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            runCatching { updateThermalStatus(pm.currentThermalStatus) }
        }
    }

    private fun updateThermalStatus(code: Int) {
        val label = thermalLabel(code)
        _snapshot.update {
            it.copy(
                thermalStatusCode = code,
                thermalStatusLabel = label,
                thermalApiSupported = true
            )
        }
    }

    private fun applyBatteryIntent(intent: Intent) {
        val rawTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (rawTemp > 0) rawTemp / 10f else null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        _snapshot.update {
            it.copy(
                batteryTempC = tempC,
                batteryPercent = pct,
                isCharging = charging
            )
        }
    }

    fun postPowerSavingNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_START_TAB, MainActivity.ROUTE_POWER_EXTRA)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        runCatching {
            val mgr = context.getSystemService(NotificationManager::class.java)
            mgr?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Power Saving & Heat Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when Power Saving Mode turns on automatically due to device heat or low battery."
            }
            mgr.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "mxm_power_saving_thermal"
        const val NOTIFICATION_ID = 4207

        fun thermalLabel(code: Int): String = when (code) {
            0 -> "Normal"
            1 -> "Light"
            2 -> "Warm (Moderate)"
            3 -> "Hot (Severe)"
            4 -> "Critical"
            5 -> "Emergency"
            6 -> "Shutdown"
            else -> "Normal"
        }
    }
}
