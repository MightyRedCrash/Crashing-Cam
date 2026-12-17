package com.crashing.cam.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Device Admin / Device Owner receiver enabling dedicated Kiosk (Lock Task) mode.
 */
class CrashingDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Log.i("CrashingDeviceAdmin", "Device admin enabled")
    }
}
