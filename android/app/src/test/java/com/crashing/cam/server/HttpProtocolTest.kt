package com.crashing.cam.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class HttpProtocolTest {

    @Test
    fun parsesPostRequestWithCookieQueryAndJsonBody() {
        val body = """{"action":"set_night_mode","value":"ENHANCED"}"""
        val raw = buildString {
            append("POST /api/control?token=qtok123 HTTP/1.1\r\n")
            append("Host: 192.168.1.50:8080\r\n")
            append("Cookie: other=1; cc_token=cookietok999\r\n")
            append("Content-Length: ${body.toByteArray().size}\r\n")
            append("\r\n")
            append(body)
        }

        val req = HttpProtocol.readRequest(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)))
        assertNotNull(req)
        req!!
        assertEquals("POST", req.method)
        assertEquals("/api/control", req.path)
        assertEquals("qtok123", req.queryParams["token"])
        assertEquals("cookietok999", req.cookies["cc_token"])
        assertEquals("cookietok999", req.extractAuthToken())
        assertEquals("ENHANCED", HttpProtocol.extractJsonValue(req.bodyString(), "value"))
    }

    @Test
    fun bearerHeaderTakesPrecedenceOverCookie() {
        val raw = "GET /api/status HTTP/1.1\r\nAuthorization: Bearer my-bearer-token\r\nCookie: cc_token=old-cookie\r\n\r\n"
        val req = HttpProtocol.readRequest(ByteArrayInputStream(raw.toByteArray()))
        assertNotNull(req)
        assertEquals("my-bearer-token", req!!.extractAuthToken())
    }

    @Test
    fun extractsBooleanAndNumericJsonValues() {
        val json = """{"action":"set_torch","value":true,"rotation":90}"""
        assertEquals("set_torch", HttpProtocol.extractJsonValue(json, "action"))
        assertEquals("true", HttpProtocol.extractJsonValue(json, "value"))
        assertEquals("90", HttpProtocol.extractJsonValue(json, "rotation"))
        assertNull(HttpProtocol.extractJsonValue(json, "missing"))
    }
}
