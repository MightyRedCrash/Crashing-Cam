package com.crashing.cam.receiver

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.crashing.cam.auth.AndroidAuthStore
import com.crashing.cam.auth.AuthManager
import com.crashing.cam.service.CameraStreamService

/**
 * Protected ADB-only receiver (android.permission.DUMP) used by the Windows Plug & Play installer
 * to configure the initial access key or cleanly exit Kiosk mode.
 */
class ProvisionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_SET_KEY -> {
                val key = intent.getStringExtra("key")
                if (!key.isNullOrBlank() && key.trim().length >= 4) {
                    val auth = AuthManager(AndroidAuthStore(context))
                    auth.setAccessKey(key)
                    Log.i(TAG, "Camera access key updated via ADB provisioning.")
                } else {
                    Log.w(TAG, "Ignored invalid key in ACTION_SET_KEY.")
                }
            }

            ACTION_EXIT_KIOSK -> {
                Log.i(TAG, "Exit Kiosk requested via ADB.")
                context.sendBroadcast(Intent(CameraStreamService.ACTION_STOP_KIOSK).apply {
                    setPackage(context.packageName)
                })
                if (intent.getBooleanExtra("clearOwner", false)) {
                    try {
                        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                        if (dpm.isDeviceOwnerApp(context.packageName)) {
                            @Suppress("DEPRECATION")
                            dpm.clearDeviceOwnerApp(context.packageName)
                            Log.i(TAG, "Device Owner cleared cleanly.")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not clear Device Owner", e)
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "ProvisionReceiver"
        const val ACTION_SET_KEY = "com.crashing.cam.ACTION_SET_KEY"
        const val ACTION_EXIT_KIOSK = "com.crashing.cam.ACTION_EXIT_KIOSK"
    }
}
