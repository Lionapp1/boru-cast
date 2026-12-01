package app.borucast.sender

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object CastClient {
    data class PairResult(val token: String)
    data class UploadResult(val id: String, val name: String, val mime: String)

    fun pair(receiverBaseUrl: String, pin: String): PairResult {
        val url = URL("${receiverBaseUrl.trimEnd('/')}/pair?pin=${URLEncoder.encode(pin, "UTF-8")}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 8000
        }
        conn.useResponse { code, body ->
            if (code !in 200..299) error(parseError(body))
            val json = JSONObject(body)
            return PairResult(json.getString("token"))
        }
    }

    fun upload(receiverBaseUrl: String, token: String, resolver: ContentResolver, uri: Uri): UploadResult {
        val name = queryName(resolver, uri) ?: "dosya"
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val boundary = "----BoruCast${System.currentTimeMillis()}"
        val url = URL(
            "${receiverBaseUrl.trimEnd('/')}/upload?token=${URLEncoder.encode(token, "UTF-8")}" +
                "&name=${URLEncoder.encode(name, "UTF-8")}" +
                "&mime=${URLEncoder.encode(mime, "UTF-8")}"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 30000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        BufferedOutputStream(conn.outputStream).use { out ->
            fun write(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
            write("--$boundary\r\n")
            write("Content-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n")
            write("Content-Type: $mime\r\n\r\n")
            resolver.openInputStream(uri)?.use { input -> input.copyTo(out) } ?: error("Dosya açılamadı")
            write("\r\n--$boundary--\r\n")
            out.flush()
        }
        conn.useResponse { code, body ->
            if (code !in 200..299) error(parseError(body))
            val json = JSONObject(body)
            return UploadResult(json.getString("id"), json.optString("name", name), json.optString("mime", mime))
        }
    }

    fun command(receiverBaseUrl: String, token: String, command: String): Boolean {
        val url = URL("${receiverBaseUrl.trimEnd('/')}/command?token=${URLEncoder.encode(token, "UTF-8")}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 5000
            readTimeout = 8000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        conn.outputStream.use { it.write(JSONObject().put("command", command).toString().toByteArray(Charsets.UTF_8)) }
        conn.useResponse { code, body -> return code in 200..299 && !body.contains("error") }
    }

    private fun queryName(resolver: ContentResolver, uri: Uri): String? {
        return resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    private fun parseError(body: String): String = runCatching { JSONObject(body).optString("error") }.getOrNull().takeUnless { it.isNullOrBlank() } ?: body.ifBlank { "İstek başarısız" }

    private inline fun <T> HttpURLConnection.useResponse(block: (Int, String) -> T): T {
        return try {
            val code = responseCode
            val stream = if (code in 200..299) inputStream else errorStream
            val body = stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            block(code, body)
        } finally {
            disconnect()
        }
    }
}
