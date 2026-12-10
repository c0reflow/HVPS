package bd.hvps.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.io.ByteArrayOutputStream
import java.util.concurrent.CancellationException

class ScanCancellation {
    @Volatile private var cancelled = false
    @Volatile private var connection: HttpURLConnection? = null

    @Synchronized fun attach(value: HttpURLConnection) {
        check()
        connection = value
    }

    @Synchronized fun cancel() {
        cancelled = true
        connection?.disconnect()
        connection = null
    }

    fun check() {
        if (cancelled) throw CancellationException("Scan cancelled")
    }
}

class ServiceException(val statusCode: Int, val serverStatus: String, val reason: String = "") :
    IllegalArgumentException(when (statusCode) {
        503 -> "Localization service busy. Retry shortly."
        504 -> "Recognition timed out. Retry the scan."
        400 -> if (reason.isNotBlank()) "Rejected: $reason" else "Service rejected the image or location data."
        else -> "Service unavailable (HTTP $statusCode)"
    })

class PilotApi(input: String) {
    val base = input.trim().trimEnd('/')

    init {
        val uri = URI(base)
        val parts = uri.host.orEmpty().split('.').map { it.toIntOrNull() }
        val local = parts.size == 4 && parts.all { it != null && it in 0..255 } &&
            (parts[0] == 10 || parts[0] == 127 || parts[0] == 192 && parts[1] == 168 ||
                parts[0] == 172 && parts[1] in 16..31)
        require(uri.host != null && uri.userInfo == null && uri.query == null &&
            uri.fragment == null && uri.path.isNullOrEmpty() &&
            (uri.scheme == "https" || uri.scheme == "http" && local)) {
            "Enter an HTTPS origin or a private LAN IPv4 address"
        }
    }

    @JvmOverloads
    fun request(
        path: String,
        method: String = "GET",
        body: ByteArray? = null,
        type: String = "application/json",
        token: String? = null,
        cancellation: ScanCancellation? = null
    ): JSONObject {
        cancellation?.check()
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            cancellation?.attach(conn)
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 5000
            conn.readTimeout = if (cancellation == null) 12000 else 45000
            conn.requestMethod = method
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer " + token)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", type)
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            cancellation?.check()
            val code = conn.responseCode
            if (code == 204) return JSONObject()
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val out = ByteArrayOutputStream()
            stream?.use { input ->
                val buf = ByteArray(4096)
                while (true) {
                    cancellation?.check()
                    val n = input.read(buf)
                    if (n < 0) break
                    require(out.size() + n <= 262144) { "Service response too large" }
                    out.write(buf, 0, n)
                }
            }
            cancellation?.check()
            val raw = out.toString("UTF-8")
            val result = runCatching { JSONObject(raw) }.getOrNull()
            DebugLog.add("HTTP", "$method $base$path -> HTTP $code\n  Response: ${raw.take(1200)}")
            if (code !in 200..299) throw ServiceException(code, result?.optString("status").orEmpty(), result?.optString("reason").orEmpty())
            return result ?: throw IllegalArgumentException("Invalid service response")
        } finally {
            conn.disconnect()
        }
    }

    @JvmOverloads
    fun localize(
        image: ByteArray,
        fix: Point?,
        accuracy: Double?,
        gpsAssisted: Boolean = true,
        cancellation: ScanCancellation = ScanCancellation(),
        minRadiusM: Double = 100.0,
        adaptiveRadius: Boolean = true
    ): JSONObject {
        require(image.isNotEmpty() && image.size <= 2_000_000) { "Image exceeds capture limit" }
        val id = UUID.randomUUID().toString()
        val boundary = "hvps-" + id
        val out = ByteArrayOutputStream(image.size + 1024)
        fun text(s: String) { out.write(s.toByteArray(Charsets.UTF_8)) }
        fun field(name: String, value: String) {
            text("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
        }
        field("requestId", id)
        field("gpsFilter", gpsAssisted.toString())
        field("minRadiusM", minRadiusM.toInt().coerceAtLeast(10).toString())
        field("adaptiveRadius", adaptiveRadius.toString())
        field("mode", "hybrid")
        if (gpsAssisted && fix != null) {
            field("lat", fix.lat.toString())
            field("lon", fix.lon.toString())
            if (accuracy != null && accuracy.isFinite() && accuracy >= 0) field("accuracyM", accuracy.toString())
        }
        text("--$boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"scan.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n")
        out.write(image)
        text("\r\n--$boundary--\r\n")
        val t0 = System.currentTimeMillis()
        DebugLog.add("LOCALIZE_REQ", "requestId=$id endpoint=$base/v1/localize gpsFilter=$gpsAssisted lat=${fix?.lat} lon=${fix?.lon} acc=$accuracy imageBytes=${image.size}")
        val result = request("/v1/localize", "POST", out.toByteArray(),
            "multipart/form-data; boundary=$boundary", cancellation = cancellation)
        val dt = System.currentTimeMillis() - t0
        DebugLog.add("LOCALIZE_RES", "requestId=$id latencyMs=$dt decision=${result.optString("decisionState")} algos=${result.optJSONArray("algorithmsExecuted")} models=${result.optJSONObject("modelAvailability")}")
        require(result.getString("requestId") == id) { "Mismatched scan response" }
        return result
    }
}
