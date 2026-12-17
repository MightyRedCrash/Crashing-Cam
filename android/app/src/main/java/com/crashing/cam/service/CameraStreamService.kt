package com.crashing.cam.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.crashing.cam.R
import com.crashing.cam.auth.AndroidAuthStore
import com.crashing.cam.auth.AuthManager
import com.crashing.cam.camera.CameraEngine
import com.crashing.cam.camera.FrameBuffer
import com.crashing.cam.server.CameraHttpServer
import com.crashing.cam.server.ScreenMode
import com.crashing.cam.telemetry.DeviceStatusSnapshot
import com.crashing.cam.telemetry.DeviceTelemetry
import com.crashing.cam.ui.MainActivity

/**
 * Foreground service keeping the camera capture, night filter, HTTP/MJPEG server,
 * CPU partial wake lock, and high-perf Wi-Fi lock alive 24/7 even with the screen off.
 */
class CameraStreamService : LifecycleService() {

    inner class LocalBinder : Binder() {
        fun getService(): CameraStreamService = this@CameraStreamService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())

    lateinit var authManager: AuthManager
        private set
    lateinit var telemetry: DeviceTelemetry
        private set
    lateinit var frameBuffer: FrameBuffer
        private set
    lateinit var cameraEngine: CameraEngine
        private set
    private lateinit var httpServer: CameraHttpServer

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile
    var screenMode: ScreenMode = ScreenMode.DIM
        private set

    @Volatile
    var onScreenModeRequested: ((ScreenMode) -> Unit)? = null

    private val statusTicker = object : Runnable {
        override fun run() {
            updateNotification()
            mainHandler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        authManager = AuthManager(AndroidAuthStore(this))
        telemetry = DeviceTelemetry(this)
        frameBuffer = FrameBuffer()
        cameraEngine = CameraEngine(this, this, frameBuffer)

        httpServer = CameraHttpServer(
            context = this,
            port = CameraHttpServer.DEFAULT_PORT,
            authManager = authManager,
            cameraEngine = cameraEngine,
            telemetry = telemetry,
            getScreenMode = { screenMode },
            onScreenModeChange = { mode ->
                screenMode = mode
                mainHandler.post { onScreenModeRequested?.invoke(mode) }
            }
        )

        val notification = buildNotification(telemetry.collect())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireLocks()
        cameraEngine.start()
        httpServer.start()
        mainHandler.postDelayed(statusTicker, 15_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(statusTicker)
        httpServer.stop()
        cameraEngine.stop()
        releaseLocks()
        super.onDestroy()
    }

    fun getStatusSnapshot(): DeviceStatusSnapshot = telemetry.collect()

    fun getActiveViewerCount(): Int = cameraEngine.getActiveViewerCount()

    fun setLocalScreenMode(mode: ScreenMode) {
        screenMode = mode
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CrashingCam::StreamWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }

        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "CrashingCam::WifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Crashing-Cam Servicio 24/7",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene la camara y el visor web activos."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(telemetry.collect()))
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(snap: DeviceStatusSnapshot): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pending = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val ipText = snap.localIp?.let { "http://$it:${CameraHttpServer.DEFAULT_PORT}" } ?: "Sin Wi-Fi"
        val powerText = if (snap.isPlugged) "Enchufado (${snap.batteryPercent}%)" else "BATERIA ${snap.batteryPercent}%"
        val text = "$ipText • $powerText"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Crashing-Cam en linea")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "crashing_cam_stream"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_STOP_KIOSK = "com.crashing.cam.INTERNAL_STOP_KIOSK"
    }
}
