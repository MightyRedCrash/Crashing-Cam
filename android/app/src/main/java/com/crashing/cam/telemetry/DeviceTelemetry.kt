package com.crashing.cam.telemetry

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.math.roundToInt

data class DeviceStatusSnapshot(
    val batteryPercent: Int,
    val isPlugged: Boolean,
    val plugType: String,
    val isCharging: Boolean,
    val batteryTempC: Double,
    val powerAlert: Boolean,
    val wifiBars: Int,
    val wifiRssi: Int,
    val localIp: String?,
    val tailscaleIp: String?,
    val uptimeSeconds: Long
)

/**
 * Reads live battery, power source, temperature, Wi-Fi signal, and LAN/Tailscale IP addresses.
 */
class DeviceTelemetry(context: Context) {

    private val appContext = context.applicationContext
    private val startedAtMs = System.currentTimeMillis()

    fun collect(): DeviceStatusSnapshot {
        val batteryIntent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPercent = if (level >= 0 && scale > 0) {
            ((level * 100.0) / scale).roundToInt().coerceIn(0, 100)
        } else {
            -1
        }

        val pluggedRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isPlugged = pluggedRaw != 0
        val plugType = when (pluggedRaw) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "WIRELESS"
            else -> "NONE"
        }

        val statusRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = statusRaw == BatteryManager.BATTERY_STATUS_CHARGING ||
            statusRaw == BatteryManager.BATTERY_STATUS_FULL

        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val batteryTempC = (tempTenths / 10.0)

        val powerAlert = (!isPlugged) ||
            (batteryPercent in 0..20) ||
            (batteryTempC >= 42.0)

        val (wifiBars, wifiRssi) = readWifiSignal()
        val (localIp, tailscaleIp) = readIpAddresses()
        val uptimeSeconds = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0L)

        return DeviceStatusSnapshot(
            batteryPercent = batteryPercent,
            isPlugged = isPlugged,
            plugType = plugType,
            isCharging = isCharging,
            batteryTempC = batteryTempC,
            powerAlert = powerAlert,
            wifiBars = wifiBars,
            wifiRssi = wifiRssi,
            localIp = localIp,
            tailscaleIp = tailscaleIp,
            uptimeSeconds = uptimeSeconds
        )
    }

    @Suppress("DEPRECATION")
    private fun readWifiSignal(): Pair<Int, Int> {
        return try {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return 0 to -127
            val info = wifiManager.connectionInfo ?: return 0 to -127
            val rssi = info.rssi
            val bars = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                wifiManager.calculateSignalLevel(rssi).coerceIn(0, 4)
            } else {
                WifiManager.calculateSignalLevel(rssi, 5).coerceIn(0, 4)
            }
            bars to rssi
        } catch (_: Exception) {
            0 to -127
        }
    }

    private fun readIpAddresses(): Pair<String?, String?> {
        var localIp: String? = null
        var tailscaleIp: String? = null
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null to null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (isTailscaleIp(host)) {
                            tailscaleIp = host
                        } else if (localIp == null && !host.startsWith("169.254.")) {
                            localIp = host
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return localIp to tailscaleIp
    }

    companion object {
        /**
         * Tailscale uses CGNAT range 100.64.0.0/10 (100.64.0.0 - 100.127.255.255).
         */
        fun isTailscaleIp(ip: String): Boolean {
            val parts = ip.split('.')
            if (parts.size != 4) return false
            val first = parts[0].toIntOrNull() ?: return false
            val second = parts[1].toIntOrNull() ?: return false
            return first == 100 && second in 64..127
        }
    }
}
