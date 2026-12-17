package com.crashing.cam.server

import android.content.Context
import android.util.Log
import com.crashing.cam.BuildConfig
import com.crashing.cam.auth.AuthManager
import com.crashing.cam.camera.CameraEngine
import com.crashing.cam.camera.CameraFacing
import com.crashing.cam.camera.NightMode
import com.crashing.cam.camera.QualityPreset
import com.crashing.cam.telemetry.DeviceTelemetry
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

enum class ScreenMode(val apiName: String) {
    BLACK("BLACK"),
    DIM("DIM"),
    NORMAL("NORMAL");

    companion object {
        fun fromString(value: String?): ScreenMode? = when (value?.trim()?.uppercase()) {
            "BLACK", "APAGADA" -> BLACK
            "DIM", "TENUE" -> DIM
            "NORMAL", "VISIBLE" -> NORMAL
            else -> null
        }
    }
}

/**
 * Lightweight embedded HTTP/1.1 + MJPEG server for local and Tailscale monitoring.
 */
class CameraHttpServer(
    private val context: Context,
    private val port: Int,
    private val authManager: AuthManager,
    private val cameraEngine: CameraEngine,
    private val telemetry: DeviceTelemetry,
    private val getScreenMode: () -> ScreenMode,
    private val onScreenModeChange: (ScreenMode) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val clientPool: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "CrashingCam-HTTP").apply { isDaemon = true }
    }

    private val cachedIndexHtml: ByteArray by lazy {
        context.assets.open("web/index.html").use { it.readBytes() }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptThread = Thread({
            try {
                val socket = ServerSocket(port)
                socket.reuseAddress = true
                serverSocket = socket
                Log.i(TAG, "HTTP server listening on port $port")
                while (running.get()) {
                    try {
                        val client = socket.accept()
                        clientPool.submit { handleClient(client) }
                    } catch (e: SocketException) {
                        if (running.get()) Log.w(TAG, "Accept error", e)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start HTTP server on port $port", e)
            }
        }, "CrashingCam-Accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        clientPool.shutdownNow()
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 15_000
            sock.tcpNoDelay = true
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())
            val request = try {
                HttpProtocol.readRequest(input)
            } catch (e: Exception) {
                null
            } ?: return

            try {
                route(request, output)
            } catch (e: Exception) {
                Log.w(TAG, "Error handling ${request.method} ${request.path}", e)
            }
        }
    }

    private fun route(req: HttpRequest, out: OutputStream) {
        if (req.method == "OPTIONS") {
            writeResponse(out, 204, "No Content", "text/plain", ByteArray(0))
            return
        }

        when {
            req.method == "GET" && (req.path == "/" || req.path == "/index.html") -> {
                writeResponse(
                    out,
                    200,
                    "OK",
                    "text/html; charset=utf-8",
                    cachedIndexHtml,
                    extraHeaders = listOf("Cache-Control: no-store")
                )
            }

            req.method == "GET" && req.path == "/api/session" -> {
                val valid = authManager.isValidToken(req.extractAuthToken())
                val json = """{"authenticated":$valid,"isDefaultKey":${authManager.isDefaultKey()},"version":"${BuildConfig.VERSION_NAME}"}"""
                writeJson(out, 200, json)
            }

            req.method == "POST" && req.path == "/api/auth" -> {
                val body = req.bodyString()
                val key = HttpProtocol.extractJsonValue(body, "key")
                val token = authManager.authenticate(key)
                if (token != null) {
                    val cookie = "${HttpRequest.TOKEN_COOKIE_NAME}=$token; Path=/; Max-Age=31536000; SameSite=Lax"
                    val json = """{"ok":true,"token":"${HttpProtocol.escapeJson(token)}"}"""
                    writeJson(out, 200, json, extraHeaders = listOf("Set-Cookie: $cookie"))
                } else {
                    writeJson(out, 401, """{"ok":false,"error":"Clave incorrecta"}""")
                }
            }

            req.method == "POST" && req.path == "/api/logout" -> {
                authManager.revokeToken(req.extractAuthToken())
                val clearCookie = "${HttpRequest.TOKEN_COOKIE_NAME}=; Path=/; Max-Age=0; SameSite=Lax"
                writeJson(out, 200, """{"ok":true}""", extraHeaders = listOf("Set-Cookie: $clearCookie"))
            }

            req.method == "GET" && req.path == "/api/status" -> {
                if (!requireAuth(req, out)) return
                writeJson(out, 200, buildStatusJson())
            }

            req.method == "POST" && req.path == "/api/control" -> {
                if (!requireAuth(req, out)) return
                val result = handleControl(req.bodyString())
                if (result.first) {
                    writeJson(out, 200, buildStatusJson())
                } else {
                    writeJson(out, 400, """{"ok":false,"error":"${HttpProtocol.escapeJson(result.second)}"}""")
                }
            }

            req.method == "GET" && req.path == "/snapshot" -> {
                if (!requireAuth(req, out)) return
                val frame = cameraEngine.frameBuffer.getLatest()
                if (frame != null) {
                    writeResponse(
                        out,
                        200,
                        "OK",
                        "image/jpeg",
                        frame,
                        extraHeaders = listOf("Cache-Control: no-store")
                    )
                } else {
                    writeJson(out, 503, """{"ok":false,"error":"Camara iniciando..."}""")
                }
            }

            req.method == "GET" && req.path == "/stream" -> {
                if (!requireAuth(req, out)) return
                streamMjpeg(out)
            }

            else -> {
                writeJson(out, 404, """{"ok":false,"error":"Ruta no encontrada"}""")
            }
        }
    }

    private fun requireAuth(req: HttpRequest, out: OutputStream): Boolean {
        val token = req.extractAuthToken()
        if (authManager.isValidToken(token)) return true
        writeJson(out, 401, """{"ok":false,"error":"No autorizado"}""")
        return false
    }

    private fun handleControl(body: String): Pair<Boolean, String> {
        val action = HttpProtocol.extractJsonValue(body, "action")?.lowercase()
            ?: return false to "Falta action"
        val value = HttpProtocol.extractJsonValue(body, "value")

        return when (action) {
            "switch_camera" -> {
                cameraEngine.switchCamera()
                true to ""
            }
            "set_camera" -> {
                val facing = CameraFacing.fromString(value)
                    ?: return false to "Camara invalida"
                cameraEngine.setCamera(facing)
                true to ""
            }
            "set_night_mode" -> {
                val mode = NightMode.fromString(value)
                    ?: return false to "Modo noche invalido"
                cameraEngine.setNightMode(mode)
                true to ""
            }
            "set_torch" -> {
                val enabled = value?.equals("true", ignoreCase = true) ?: false
                cameraEngine.setTorch(enabled)
                true to ""
            }
            "set_quality" -> {
                val preset = QualityPreset.fromString(value)
                    ?: return false to "Calidad invalida"
                cameraEngine.setQuality(preset)
                true to ""
            }
            "set_rotation" -> {
                val deg = value?.toIntOrNull() ?: return false to "Rotacion invalida"
                cameraEngine.setRotation(deg)
                true to ""
            }
            "set_screen" -> {
                val mode = ScreenMode.fromString(value)
                    ?: return false to "Modo de pantalla invalido"
                onScreenModeChange(mode)
                true to ""
            }
            else -> false to "Accion desconocida: $action"
        }
    }

    private fun streamMjpeg(out: OutputStream) {
        val boundary = "frame"
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: multipart/x-mixed-replace; boundary=$boundary\r\n")
            append("Cache-Control: no-store, no-cache, must-revalidate, max-age=0\r\n")
            append("Pragma: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        out.flush()

        cameraEngine.viewerConnected()
        try {
            var lastSeq = -1L
            val initial = cameraEngine.frameBuffer.getLatest()
            if (initial != null) {
                lastSeq = cameraEngine.frameBuffer.currentSequence()
                writeMjpegFrame(out, boundary, initial)
            }

            while (running.get()) {
                val next = cameraEngine.frameBuffer.waitForNextFrame(lastSeq, 2500L)
                if (next != null) {
                    lastSeq = next.first
                    writeMjpegFrame(out, boundary, next.second)
                } else {
                    // Re-send latest frame as keepalive if camera is idle or starting
                    val latest = cameraEngine.frameBuffer.getLatest()
                    if (latest != null) {
                        writeMjpegFrame(out, boundary, latest)
                    }
                }
            }
        } catch (_: Exception) {
            // Client disconnected
        } finally {
            cameraEngine.viewerDisconnected()
        }
    }

    private fun writeMjpegFrame(out: OutputStream, boundary: String, jpeg: ByteArray) {
        val partHeader = "--$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.size}\r\n\r\n"
        out.write(partHeader.toByteArray(Charsets.ISO_8859_1))
        out.write(jpeg)
        out.write("\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun buildStatusJson(): String {
        val snap = telemetry.collect()
        val tempStr = String.format(Locale.US, "%.1f", snap.batteryTempC)
        val localIpJson = snap.localIp?.let { "\"${HttpProtocol.escapeJson(it)}\"" } ?: "null"
        val tsIpJson = snap.tailscaleIp?.let { "\"${HttpProtocol.escapeJson(it)}\"" } ?: "null"
        val camErrJson = cameraEngine.lastError?.let { "\"${HttpProtocol.escapeJson(it)}\"" } ?: "null"

        return buildString {
            append('{')
            append("\"ok\":true,")
            append("\"version\":\"${BuildConfig.VERSION_NAME}\",")
            append("\"batteryPercent\":${snap.batteryPercent},")
            append("\"isPlugged\":${snap.isPlugged},")
            append("\"plugType\":\"${snap.plugType}\",")
            append("\"isCharging\":${snap.isCharging},")
            append("\"batteryTempC\":$tempStr,")
            append("\"powerAlert\":${snap.powerAlert},")
            append("\"wifiBars\":${snap.wifiBars},")
            append("\"wifiRssi\":${snap.wifiRssi},")
            append("\"localIp\":$localIpJson,")
            append("\"tailscaleIp\":$tsIpJson,")
            append("\"uptimeSeconds\":${snap.uptimeSeconds},")
            append("\"camera\":\"${cameraEngine.facing.apiName}\",")
            append("\"nightMode\":\"${cameraEngine.nightMode.name}\",")
            append("\"torch\":${cameraEngine.torchEnabled},")
            append("\"quality\":\"${cameraEngine.quality.apiName}\",")
            append("\"rotation\":${cameraEngine.manualRotationDegrees},")
            append("\"screenMode\":\"${getScreenMode().apiName}\",")
            append("\"activeViewers\":${cameraEngine.getActiveViewerCount()},")
            append("\"isDefaultKey\":${authManager.isDefaultKey()},")
            append("\"cameraError\":$camErrJson")
            append('}')
        }
    }

    private fun writeJson(
        out: OutputStream,
        status: Int,
        json: String,
        extraHeaders: List<String> = emptyList()
    ) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            503 -> "Service Unavailable"
            else -> "Error"
        }
        writeResponse(
            out = out,
            status = status,
            reason = reason,
            contentType = "application/json; charset=utf-8",
            body = json.toByteArray(Charsets.UTF_8),
            extraHeaders = extraHeaders + "Cache-Control: no-store"
        )
    }

    private fun writeResponse(
        out: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        extraHeaders: List<String> = emptyList()
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $status $reason\r\n")
        sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Length: ${body.size}\r\n")
        sb.append("Connection: close\r\n")
        for (h in extraHeaders) {
            sb.append(h).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) {
            out.write(body)
        }
        out.flush()
    }

    companion object {
        private const val TAG = "CameraHttpServer"
        const val DEFAULT_PORT = 8080
    }
}
