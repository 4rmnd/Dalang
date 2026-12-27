package app.remotetv

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Tiny HTTP server that lets a phone on the same Wi-Fi act as a remote control.
 *
 * GET  /            -> the remote page (assets/remote.html), no PIN needed to load it
 * POST /key/<name>  -> press a key (up, down, left, right, ok, back, playpause, home)
 * POST /text        -> type text, JSON body {"text": "..."}
 * POST /pair       -> trade the on-screen pairing PIN (X-Pin) for a token; only while the TV screen is open
 * Every other POST needs the phone's token in the X-Token header. Wrong PINs and tokens are rate limited.
 */
class RemoteServer(
    private val context: Context,
    private val onKey: (String) -> Boolean,
    private val onText: (String) -> Unit,
) {
    companion object {
        private const val TAG = "RemoteTV"
        private val PORTS = 8080..8090
        private const val MAX_BODY = 4096
        private const val MAX_FAILS = 5
        private const val LOCK_MS = 60_000L
        private const val REQUEST_DEADLINE_MS = 5_000L // a whole request must arrive within this, however slowly it is sent
        private const val MAX_HEADERS = 40
        private const val MAX_TRACKED_IPS = 256

        /** First private IPv4 address of this device, or null when offline. */
        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it.address.size == 4 && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (e: Exception) {
            null
        }
    }

    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null
    // 8 workers and a short queue; when full, extra connections are dropped instead of piling up
    private val pool: ExecutorService = ThreadPoolExecutor(8, 8, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(16))

    // Failed attempts are counted per phone address, so one device guessing wrong cannot lock the others out
    private class Attempts { var fails = 0; var lockedUntil = 0L }
    private val attempts = HashMap<String, Attempts>()

    var port: Int = 0
        private set

    fun start(): Boolean {
        for (p in PORTS) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(p))
                serverSocket = s
                port = p
                break
            } catch (e: Exception) {
                Log.w(TAG, "Port $p unavailable: ${e.message}")
            }
        }
        val s = serverSocket ?: return false
        running = true
        Thread({
            while (running) {
                try {
                    val client = s.accept()
                    try {
                        pool.execute { handle(client) }
                    } catch (e: RejectedExecutionException) {
                        try { client.close() } catch (_: Exception) {}
                    }
                } catch (e: Exception) {
                    if (running) Log.w(TAG, "accept failed: ${e.message}")
                }
            }
        }, "remote-accept").start()
        Log.i(TAG, "Remote server listening on port $port")
        return true
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        pool.shutdownNow()
    }

    private fun handle(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 5000
                val input = BufferedInputStream(sock.getInputStream())
                val out = sock.getOutputStream()

                val ip = sock.inetAddress?.hostAddress ?: "?"
                val deadline = System.currentTimeMillis() + REQUEST_DEADLINE_MS
                val requestLine = readLine(input, deadline) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1].substringBefore('?')

                var contentLength = 0
                var sentPin = ""
                var sentToken = ""
                var headers = 0
                while (true) {
                    val line = readLine(input, deadline) ?: break
                    if (line.isEmpty()) break
                    if (++headers > MAX_HEADERS) return
                    val idx = line.indexOf(':')
                    if (idx <= 0) continue
                    val name = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    if (name == "content-length") contentLength = value.toIntOrNull() ?: 0
                    if (name == "x-pin") sentPin = value
                    if (name == "x-token") sentToken = value
                }

                if (method == "GET" && (path == "/" || path == "/index.html")) {
                    val html = context.assets.open("remote.html").use { it.readBytes() }
                    respond(out, 200, "text/html; charset=utf-8", html)
                    return
                }
                if (method != "POST") {
                    respond(out, 404, "text/plain", "not found".toByteArray())
                    return
                }

                if (contentLength > MAX_BODY) {
                    respond(out, 413, "text/plain", "too large".toByteArray())
                    return
                }
                val body = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    if (System.currentTimeMillis() > deadline) return
                    val n = input.read(body, read, contentLength - read)
                    if (n < 0) break
                    read += n
                }

                if (path == "/pair") {
                    if (!Pairing.open) {
                        respond(out, 403, "text/plain", "open the app on the TV".toByteArray())
                        return
                    }
                    when (authCheck(ip, sentPin) { Pairing.same(it, Pairing.code) }) {
                        Auth.LOCKED -> { respond(out, 429, "text/plain", "locked".toByteArray()); return }
                        Auth.BAD -> { respond(out, 401, "text/plain", "bad pin".toByteArray()); return }
                        Auth.OK -> {}
                    }
                    val token = Pairing.addToken(context)
                    Pairing.rotate() // the PIN just used must not work again
                    respond(out, 200, "text/plain", token.toByteArray())
                    return
                }

                when (authCheck(ip, sentToken) { Pairing.isToken(context, it) }) {
                    Auth.LOCKED -> { respond(out, 429, "text/plain", "locked".toByteArray()); return }
                    Auth.BAD -> { respond(out, 401, "text/plain", "not paired".toByteArray()); return }
                    Auth.OK -> {}
                }

                when {
                    path.startsWith("/key/") -> {
                        val ok = onKey(path.removePrefix("/key/"))
                        respond(out, if (ok) 200 else 400, "text/plain", (if (ok) "ok" else "unknown key").toByteArray())
                    }
                    path == "/text" -> {
                        val text = JSONObject(String(body, Charsets.UTF_8)).optString("text", "")
                        if (text.isNotEmpty() && text.length <= 200) onText(text)
                        respond(out, 200, "text/plain", "ok".toByteArray())
                    }
                    path == "/ping" -> respond(out, 200, "text/plain", "ok".toByteArray())
                    else -> respond(out, 404, "text/plain", "not found".toByteArray())
                }
            } catch (e: Exception) {
                Log.w(TAG, "request failed: ${e.message}")
            }
        }
    }

    private enum class Auth { OK, BAD, LOCKED }

    @Synchronized
    private fun authCheck(ip: String, sent: String, valid: (String) -> Boolean): Auth {
        val now = System.currentTimeMillis()
        if (attempts.size > MAX_TRACKED_IPS) attempts.entries.removeAll { it.value.lockedUntil < now }
        val a = attempts.getOrPut(ip) { Attempts() }
        if (now < a.lockedUntil) return Auth.LOCKED
        if (sent.isNotEmpty() && valid(sent)) {
            a.fails = 0
            return Auth.OK
        }
        a.fails++
        if (a.fails >= MAX_FAILS) {
            a.lockedUntil = now + LOCK_MS
            a.fails = 0
        }
        return Auth.BAD
    }

    private fun readLine(input: BufferedInputStream, deadline: Long): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            if (System.currentTimeMillis() > deadline) return null
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 8192) return null
        }
        return buf.toString("UTF-8")
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) {
            200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"
            413 -> "Payload Too Large"; 429 -> "Too Many Requests"; else -> "Error"
        }
        val head = "HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray())
        out.write(body)
        out.flush()
    }
}
