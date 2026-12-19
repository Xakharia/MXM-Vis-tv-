package com.example.remote

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

enum class DeviceRole {
    TV_HOST,
    PHONE
}

object DeviceRoleResolver {
    fun resolve(context: Context, forceTvMode: Boolean = false): DeviceRole {
        if (forceTvMode) return DeviceRole.TV_HOST
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
            return DeviceRole.TV_HOST
        }
        val pm = context.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            return DeviceRole.TV_HOST
        }
        return DeviceRole.PHONE
    }
}
