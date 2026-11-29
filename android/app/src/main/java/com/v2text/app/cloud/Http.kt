package com.v2text.app.cloud

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class CloudException(val code: Int, message: String) : Exception(message)

/** Minimal HTTP helpers (HttpURLConnection, no extra libraries). Errors carry the server's own message. */
object Http {
    var connectTimeoutMs = 15_000
    var readTimeoutMs = 120_000

    class Part(val name: String, val value: String? = null, val fileName: String? = null,
               val bytes: ByteArray? = null, val mime: String? = null)

    fun multipart(url: String, headers: Map<String, String>, parts: List<Part>): JSONObject {
        val boundary = "v2text-" + UUID.randomUUID()
        val body = ByteArrayOutputStream()
        fun w(s: String) = body.write(s.toByteArray(Charsets.UTF_8))
        for (p in parts) {
            w("--$boundary\r\n")
            if (p.bytes != null) {
                w("Content-Disposition: form-data; name=\"${p.name}\"; filename=\"${p.fileName}\"\r\n")
                w("Content-Type: ${p.mime ?: "application/octet-stream"}\r\n\r\n")
                body.write(p.bytes); w("\r\n")
            } else {
                w("Content-Disposition: form-data; name=\"${p.name}\"\r\n\r\n${p.value}\r\n")
            }
        }
        w("--$boundary--\r\n")
        return send("POST", url, headers + ("Content-Type" to "multipart/form-data; boundary=$boundary"), body.toByteArray())
    }

    fun postJson(url: String, headers: Map<String, String>, json: JSONObject): JSONObject =
        send("POST", url, headers + ("Content-Type" to "application/json"), json.toString().toByteArray(Charsets.UTF_8))

    fun getJson(url: String, headers: Map<String, String>): JSONObject = send("GET", url, headers, null)

    private fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = connectTimeoutMs; c.readTimeout = readTimeoutMs
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true
                // Stream only big uploads: in streaming mode some implementations drop 401 error bodies.
                if (body.size > 8 * 1024 * 1024) c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val text = if (code in 200..299) c.inputStream.bufferedReader().use { it.readText() } else readError(c)
            if (code !in 200..299) throw CloudException(code, "HTTP $code: ${errorMessage(text)}")
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally { c.disconnect() }
    }

    /** Some HttpURLConnection implementations return no errorStream for 401 in streaming mode; try harder. */
    private fun readError(c: HttpURLConnection): String =
        try { c.errorStream?.bufferedReader()?.use { it.readText() } } catch (_: Exception) { null }
            ?: try { c.inputStream.bufferedReader().use { it.readText() } } catch (_: Exception) { null }
            ?: ""

    /** Pull a readable message out of common error shapes: {"error":{"message"}}, {"error":"..."}, {"detail"...}, {"message"}. */
    fun errorMessage(body: String): String = try {
        val o = JSONObject(body)
        o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: o.optString("error").takeIf { it.isNotBlank() }
            ?: o.optString("message").takeIf { it.isNotBlank() }
            ?: o.opt("detail")?.toString()?.takeIf { it.isNotBlank() }
            ?: body.take(300)
    } catch (_: Exception) { body.take(300) }
}
