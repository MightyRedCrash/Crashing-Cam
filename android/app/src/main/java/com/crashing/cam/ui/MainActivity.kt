package com.crashing.cam.ui

import android.Manifest
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.crashing.cam.BuildConfig
import com.crashing.cam.admin.CrashingDeviceAdminReceiver
import com.crashing.cam.auth.AndroidAuthStore
import com.crashing.cam.auth.AuthManager
import com.crashing.cam.server.CameraHttpServer
import com.crashing.cam.server.ScreenMode
import com.crashing.cam.service.CameraStreamService

/**
 * Minimalist OLED-friendly Kiosk status screen for the dedicated Samsung Galaxy A03 camera.
 * Automatically dims/blacks out the screen after 20s to prevent heat; tap anywhere to wake briefly,
 * or tap the version label 5 times for local admin actions (key change / exit kiosk).
 */
class MainActivity : AppCompatActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var service: CameraStreamService? = null
    private var isBound = false

    private lateinit var rootContainer: FrameLayout
    private lateinit var statusCard: LinearLayout
    private lateinit var blackOverlay: View

    private lateinit var badgeStatus: TextView
    private lateinit var txtLocalUrl: TextView
    private lateinit var txtTailscaleUrl: TextView
    private lateinit var txtPowerStatus: TextView
    private lateinit var txtCameraStats: TextView
    private lateinit var txtKeyHint: TextView
    private lateinit var txtVersion: TextView

    private var versionTapCount = 0
    private var lastVersionTapMs = 0L

    private val uiRefreshRunnable = object : Runnable {
        override fun run() {
            refreshStatusUi()
            mainHandler.postDelayed(this, 3_000L)
        }
    }

    private val autoBlackoutRunnable = Runnable {
        applyScreenMode(ScreenMode.BLACK)
    }

    private val kioskCommandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == CameraStreamService.ACTION_STOP_KIOSK) {
                exitKioskMode()
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val local = (binder as? CameraStreamService.LocalBinder)?.getService() ?: return
            service = local
            isBound = true
            local.onScreenModeRequested = { mode ->
                applyScreenMode(mode)
            }
            refreshStatusUi()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            isBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindowFlags()
        buildMinimalUi()
        registerKioskReceiver()
        ensurePermissionsAndStartService()
        configureDeviceOwnerKioskIfAvailable()
        scheduleAutoBlackout(20_000L)
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, CameraStreamService::class.java)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        mainHandler.post(uiRefreshRunnable)
    }

    override fun onStop() {
        mainHandler.removeCallbacks(uiRefreshRunnable)
        if (isBound) {
            service?.onScreenModeRequested = null
            unbindService(serviceConnection)
            isBound = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(kioskCommandReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Ignore back button in dedicated camera mode to prevent accidental exit.
    }

    private fun configureWindowFlags() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    private fun buildMinimalUi() {
        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnClickListener {
                wakeScreenTemporarily()
            }
        }

        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 72, 48, 48)
        }

        val title = TextView(this).apply {
            text = "CRASHING-CAM"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#E6EDF3"))
            gravity = Gravity.CENTER
        }

        badgeStatus = TextView(this).apply {
            text = "● EN LÍNEA"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#3FB950"))
            setPadding(0, 12, 0, 28)
            gravity = Gravity.CENTER
        }

        txtLocalUrl = TextView(this).apply {
            text = "Red Local: detectando IP..."
            textSize = 16f
            setTextColor(Color.parseColor("#58A6FF"))
            setPadding(0, 8, 0, 8)
            gravity = Gravity.CENTER
        }

        txtTailscaleUrl = TextView(this).apply {
            text = "Remoto (Tailscale): no conectado"
            textSize = 14f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 4, 0, 24)
            gravity = Gravity.CENTER
        }

        txtPowerStatus = TextView(this).apply {
            text = "Energía: leyendo batería..."
            textSize = 16f
            setTextColor(Color.parseColor("#E6EDF3"))
            setPadding(0, 8, 0, 8)
            gravity = Gravity.CENTER
        }

        txtCameraStats = TextView(this).apply {
            text = "Visores conectados: 0"
            textSize = 14f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 4, 0, 24)
            gravity = Gravity.CENTER
        }

        txtKeyHint = TextView(this).apply {
            text = "Toca la pantalla para despertar • Se oscurece en 20s para ahorrar calor"
            textSize = 12f
            setTextColor(Color.parseColor("#6E7681"))
            setPadding(0, 16, 0, 32)
            gravity = Gravity.CENTER
        }

        txtVersion = TextView(this).apply {
            text = "v${BuildConfig.VERSION_NAME} • Modo Cámara Dedicada (5 toques = Admin)"
            textSize = 12f
            setTextColor(Color.parseColor("#484F58"))
            setPadding(24, 24, 24, 24)
            gravity = Gravity.CENTER
            setOnClickListener { handleAdminTap() }
        }

        statusCard.addView(title)
        statusCard.addView(badgeStatus)
        statusCard.addView(txtLocalUrl)
        statusCard.addView(txtTailscaleUrl)
        statusCard.addView(txtPowerStatus)
        statusCard.addView(txtCameraStats)
        statusCard.addView(txtKeyHint)
        statusCard.addView(txtVersion)

        blackOverlay = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            setOnClickListener {
                wakeScreenTemporarily()
            }
        }

        rootContainer.addView(
            statusCard,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        rootContainer.addView(
            blackOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(rootContainer)
    }

    private fun refreshStatusUi() {
        val svc = service ?: return
        val snap = svc.getStatusSnapshot()
        val viewers = svc.getActiveViewerCount()
        val port = CameraHttpServer.DEFAULT_PORT

        txtLocalUrl.text = snap.localIp?.let { "Red Local: http://$it:$port" }
            ?: "Red Local: sin Wi-Fi"

        txtTailscaleUrl.text = snap.tailscaleIp?.let { "Remoto (Tailscale): http://$it:$port" }
            ?: "Remoto (Tailscale): inactivo"
        txtTailscaleUrl.setTextColor(
            if (snap.tailscaleIp != null) Color.parseColor("#58A6FF") else Color.parseColor("#8B949E")
        )

        val plugStr = if (snap.isPlugged) "Enchufado (${snap.plugType})" else "DESCONECTADO"
        txtPowerStatus.text = "Batería: ${snap.batteryPercent}% • $plugStr • ${"%.1f".format(snap.batteryTempC)}°C"
        txtPowerStatus.setTextColor(
            if (snap.powerAlert) Color.parseColor("#FF5555") else Color.parseColor("#E6EDF3")
        )

        val camName = if (svc.cameraEngine.facing.apiName == "front") "Frontal" else "Trasera"
        txtCameraStats.text = "Cámara: $camName • Visores: $viewers"

        if (svc.authManager.isDefaultKey()) {
            txtKeyHint.text = "AVISO: Clave predeterminada activa (crashing123). Toca 5 veces abajo para cambiar."
            txtKeyHint.setTextColor(Color.parseColor("#D29922"))
        } else {
            txtKeyHint.text = "Toca la pantalla para despertar • Se oscurece en 20s para evitar calor"
            txtKeyHint.setTextColor(Color.parseColor("#6E7681"))
        }
    }

    private fun wakeScreenTemporarily() {
        applyScreenMode(ScreenMode.DIM)
        scheduleAutoBlackout(15_000L)
    }

    private fun scheduleAutoBlackout(delayMs: Long) {
        mainHandler.removeCallbacks(autoBlackoutRunnable)
        mainHandler.postDelayed(autoBlackoutRunnable, delayMs)
    }

    private fun applyScreenMode(mode: ScreenMode) {
        service?.setLocalScreenMode(mode)
        val lp = window.attributes
        when (mode) {
            ScreenMode.BLACK -> {
                lp.screenBrightness = 0.01f
                blackOverlay.visibility = View.VISIBLE
                mainHandler.removeCallbacks(autoBlackoutRunnable)
            }
            ScreenMode.DIM -> {
                lp.screenBrightness = 0.08f
                blackOverlay.visibility = View.GONE
                scheduleAutoBlackout(20_000L)
            }
            ScreenMode.NORMAL -> {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                blackOverlay.visibility = View.GONE
                mainHandler.removeCallbacks(autoBlackoutRunnable)
            }
        }
        window.attributes = lp
    }

    private fun ensurePermissionsAndStartService() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), REQ_PERMISSIONS)
        } else {
            startCameraService()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                startCameraService()
            } else {
                Toast.makeText(this, "Se requiere permiso de camara para funcionar.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startCameraService() {
        val intent = Intent(this, CameraStreamService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun configureDeviceOwnerKioskIfAvailable() {
        try {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = ComponentName(this, CrashingDeviceAdminReceiver::class.java)
            if (dpm.isDeviceOwnerApp(packageName)) {
                dpm.setLockTaskPackages(admin, arrayOf(packageName, "com.tailscale.ipn"))
                val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                if (am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
                    startLockTask()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun exitKioskMode() {
        try {
            stopLockTask()
        } catch (_: Exception) {
        }
        applyScreenMode(ScreenMode.NORMAL)
        Toast.makeText(this, "Modo Kiosco desactivado.", Toast.LENGTH_SHORT).show()
    }

    private fun registerKioskReceiver() {
        val filter = IntentFilter(CameraStreamService.ACTION_STOP_KIOSK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(kioskCommandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(kioskCommandReceiver, filter)
        }
    }

    private fun handleAdminTap() {
        val now = System.currentTimeMillis()
        if (now - lastVersionTapMs > 1800L) {
            versionTapCount = 0
        }
        lastVersionTapMs = now
        versionTapCount++
        if (versionTapCount >= 5) {
            versionTapCount = 0
            showAdminAuthDialog()
        }
    }

    private fun showAdminAuthDialog() {
        mainHandler.removeCallbacks(autoBlackoutRunnable)
        val input = EditText(this).apply {
            hint = "Clave actual de la camara"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Panel Admin Crashing-Cam")
            .setMessage("Ingresa la clave actual de la camara para administrar:")
            .setView(input)
            .setPositiveButton("Ingresar") { _, _ ->
                val auth = service?.authManager ?: AuthManager(AndroidAuthStore(this))
                val token = auth.authenticate(input.text?.toString())
                if (token != null) {
                    auth.revokeToken(token)
                    showAdminActionsDialog(auth)
                } else {
                    Toast.makeText(this, "Clave incorrecta", Toast.LENGTH_SHORT).show()
                    scheduleAutoBlackout(15_000L)
                }
            }
            .setNegativeButton("Cancelar") { _, _ ->
                scheduleAutoBlackout(15_000L)
            }
            .show()
    }

    private fun showAdminActionsDialog(auth: AuthManager) {
        val actions = arrayOf(
            "Cambiar clave de acceso",
            "Salir del Modo Kiosco (desbloquear telefono)",
            "Mantener pantalla encendida (Normal)"
        )
        AlertDialog.Builder(this)
            .setTitle("Opciones de Administrador")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> showChangeKeyDialog(auth)
                    1 -> exitKioskMode()
                    2 -> applyScreenMode(ScreenMode.NORMAL)
                }
            }
            .setNegativeButton("Cerrar") { _, _ -> scheduleAutoBlackout(15_000L) }
            .show()
    }

    private fun showChangeKeyDialog(auth: AuthManager) {
        val input = EditText(this).apply {
            hint = "Nueva clave (minimo 4 caracteres)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Nueva clave de camara")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val raw = input.text?.toString()?.trim() ?: ""
                if (raw.length < 4) {
                    Toast.makeText(this, "Debe tener al menos 4 caracteres.", Toast.LENGTH_SHORT).show()
                } else {
                    auth.setAccessKey(raw)
                    refreshStatusUi()
                    Toast.makeText(this, "Clave actualizada. Los visores deberan reingresarla.", Toast.LENGTH_LONG).show()
                }
                scheduleAutoBlackout(15_000L)
            }
            .setNegativeButton("Cancelar") { _, _ -> scheduleAutoBlackout(15_000L) }
            .show()
    }

    companion object {
        private const val REQ_PERMISSIONS = 2001
    }
}
