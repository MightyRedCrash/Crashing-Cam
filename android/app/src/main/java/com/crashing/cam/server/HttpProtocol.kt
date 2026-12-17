package com.crashing.cam.server

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLDecoder

data class HttpRequest(
    val method: String,
    val path: String,
    val queryParams: Map<String, String>,
    val headers: Map<String, String>,
    val cookies: Map<String, String>,
    val body: ByteArray
) {
    fun header(name: String): String? = headers[name.lowercase()]

    fun bodyString(): String = body.toString(Charsets.UTF_8)

    fun extractAuthToken(): String? {
        val bearer = header("authorization")
        if (bearer != null && bearer.startsWith("Bearer ", ignoreCase = true)) {
            val token = bearer.substring(7).trim()
            if (token.isNotEmpty()) return token
        }
        val cookieToken = cookies[TOKEN_COOKIE_NAME]
        if (!cookieToken.isNullOrBlank()) return cookieToken.trim()
        val queryToken = queryParams["token"]
        if (!queryToken.isNullOrBlank()) return queryToken.trim()
        return null
    }

    companion object {
        const val TOKEN_COOKIE_NAME = "cc_token"
    }
}

/**
 * Pure-Kotlin HTTP/1.1 request parser and lightweight JSON helpers for the embedded server.
 */
object HttpProtocol {

    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val MAX_BODY_BYTES = 64 * 1024

    fun readRequest(input: InputStream): HttpRequest? {
        val headerBytes = readUntilDoubleCrlf(input) ?: return null
        val headerText = headerBytes.toString(Charsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        if (lines.isEmpty()) return null

        val requestLine = lines[0].trim()
        if (requestLine.isEmpty()) return null
        val parts = requestLine.split(" ")
        if (parts.size < 2) return null

        val method = parts[0].uppercase()
        val rawTarget = parts[1]
        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val queryStr = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
        val queryParams = parseQueryString(queryStr)

        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                val k = line.substring(0, colonIdx).trim().lowercase()
                val v = line.substring(colonIdx + 1).trim()
                headers[k] = v
            }
        }

        val cookies = parseCookies(headers["cookie"])
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
        val body = if (contentLength > 0) readExactBytes(input, contentLength) else ByteArray(0)

        return HttpRequest(
            method = method,
            path = path,
            queryParams = queryParams,
            headers = headers,
            cookies = cookies,
            body = body
        )
    }

    fun parseQueryString(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val key = if (eqIdx >= 0) urlDecode(pair.substring(0, eqIdx)) else urlDecode(pair)
            val value = if (eqIdx >= 0) urlDecode(pair.substring(eqIdx + 1)) else ""
            if (key.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    fun parseCookies(cookieHeader: String?): Map<String, String> {
        if (cookieHeader.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (part in cookieHeader.split(';')) {
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val k = trimmed.substring(0, eqIdx).trim()
                val v = trimmed.substring(eqIdx + 1).trim()
                if (k.isNotEmpty()) {
                    result[k] = v
                }
            }
        }
        return result
    }

    /**
     * Extracts a flat string/number/boolean field from a simple JSON object string without external JSON deps.
     */
    fun extractJsonValue(json: String, field: String): String? {
        val pattern = Regex(""""${Regex.escape(field)}"\s*:\s*(?:"((?:\\.|[^"\\])*)"|(true|false|-?\d+(?:\.\d+)?))""")
        val match = pattern.find(json) ?: return null
        val strGroup = match.groups[1]?.value
        if (strGroup != null) {
            return strGroup
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\t", "\t")
        }
        return match.groups[2]?.value
    }

    fun escapeJson(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun urlDecode(s: String): String {
        return try {
            URLDecoder.decode(s, "UTF-8")
        } catch (_: Exception) {
            s
        }
    }

    private fun readUntilDoubleCrlf(input: InputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var matched = 0
        while (baos.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toByteArray()
            }
            baos.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> return baos.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return null
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buf, offset, count - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == count) buf else buf.copyOf(offset)
    }
}
