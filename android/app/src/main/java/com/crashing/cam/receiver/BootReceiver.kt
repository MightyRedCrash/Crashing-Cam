package com.crashing.cam.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.crashing.cam.service.CameraStreamService
import com.crashing.cam.ui.MainActivity

/**
 * Auto-starts CameraStreamService and MainActivity when the Samsung A03 boots or updates.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            Log.i("BootReceiver", "Starting Crashing-Cam on $action")
            try {
                val serviceIntent = Intent(context, CameraStreamService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            } catch (e: Exception) {
                Log.w("BootReceiver", "Could not start foreground service on boot", e)
            }

            try {
                val activityIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(activityIntent)
            } catch (e: Exception) {
                Log.w("BootReceiver", "Could not launch MainActivity on boot", e)
            }
        }
    }
}
