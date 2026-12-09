package dev.opencover.desk

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Base64
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Opt-in local HTTP viewer. Only the active Desk receives the supported browser events. */
internal class DeskLan(ctx: Context, private val frame: () -> ByteArray?, private val acceptsInput: () -> Boolean,
    private val input: (String) -> Unit) : AutoCloseable {
    private val random = SecureRandom()
    val pin = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000))
    private val wifi = requireNotNull(wifiAddress(ctx)) { "Kết nối điện thoại vào Wi-Fi trước." }
    private val page = ctx.assets.open("desk-viewer.html").use { it.readBytes() }
    private val listener = ServerSocket().also { server ->
        try { server.bind(InetSocketAddress(wifi.address, 0), 6) }
        catch (e: Exception) { server.close(); throw e }
    }
    private val host = "${wifi.address.hostAddress}:${listener.localPort}"
    val address = "http://$host"
    private val workers = ThreadPoolExecutor(3, 3, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8))
    @Volatile private var token: String? = null
    private var attempts = 0
    private var windowStart = 0L
    private val sockets = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()

    init {
        thread(name = "desk-wifi", isDaemon = true) {
            while (!listener.isClosed) {
                val socket = runCatching { listener.accept() }.getOrNull() ?: break
                if (!sameSubnet(socket)) { socket.close(); continue }
                sockets.add(socket)
                runCatching { workers.execute {
                    try { socket.use { runCatching { handle(it) } } } finally { sockets.remove(socket) }
                } }.onFailure { sockets.remove(socket); socket.close() }
            }
        }
    }

    private fun sameSubnet(socket: Socket): Boolean {
        val peer = socket.inetAddress as? Inet4Address ?: return false
        if (wifi.prefixLength !in 1..32) return false
        val bits = -1 shl (32 - wifi.prefixLength)
        val local = java.nio.ByteBuffer.wrap(wifi.address.address).int
        val remote = java.nio.ByteBuffer.wrap(peer.address).int
        return (local and bits) == (remote and bits)
    }

    private fun InputStream.line(): String? {
        val line = StringBuilder()
        while (line.length < 2048) {
            when (val n = read()) {
                -1 -> return null
                10 -> return line.toString().removeSuffix("\r")
                else -> line.append(n.toChar())
            }
        }
        return null
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 1800
        val stream = socket.getInputStream().buffered()
        val request = stream.line()?.split(' ') ?: return
        if (request.size != 3 || request[2] !in setOf("HTTP/1.0", "HTTP/1.1")) return
        val headers = mutableMapOf<String, String>()
        var end = false
        repeat(30) {
            if (!end) {
                val line = stream.line() ?: return
                if (line.isEmpty()) end = true
                else {
                    val colon = line.indexOf(':')
                    if (colon < 1 || headers.put(line.substring(0, colon).lowercase(Locale.ROOT), line.substring(colon + 1).trim()) != null) return
                }
            }
        }
        if (!end || headers["host"] != host || headers.containsKey("transfer-encoding")) return
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 0..100) return
        val body = stream.readNBytes(length).toString(Charsets.UTF_8)
        val authenticated = token?.let { expected -> headers["cookie"]?.split(';')?.any { it.trim() == "desk=$expected" } } == true
        val post = request[0] == "POST" && headers["origin"] == address
        fun send(code: String, type: String = "text/plain; charset=utf-8", bytes: ByteArray = byteArrayOf(), extra: String = "") {
            val output = socket.getOutputStream()
            output.write(("HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n" +
                "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; connect-src 'self'\r\n" +
                "Connection: close\r\n$extra\r\n").toByteArray(Charsets.US_ASCII))
            output.write(bytes)
        }
        when {
            request[0] == "GET" && request[1] == "/" -> send("200 OK", "text/html; charset=utf-8", page)
            post && request[1] == "/pair" -> {
                val session = pair(body)
                if (session == null) send("403 Forbidden")
                else send("204 No Content", extra = "Set-Cookie: desk=$session; HttpOnly; SameSite=Strict; Path=/\r\n")
            }
            request[0] == "GET" && request[1] == "/frame" && authenticated -> {
                val bytes = frame()
                if (bytes == null) send("204 No Content") else send("200 OK", "image/jpeg", bytes)
            }
            post && request[1] == "/input" && authenticated -> {
                if (acceptsInput()) input(body)
                send("204 No Content")
            }
            else -> send("401 Unauthorized")
        }
    }

    @Synchronized private fun pair(code: String): String? {
        val now = SystemClock.elapsedRealtime()
        if (now - windowStart >= 60_000 || windowStart == 0L) { windowStart = now; attempts = 0 }
        if (attempts >= 6) return null
        attempts++
        if (code != pin) return null
        return Base64.encodeToString(ByteArray(24).also(random::nextBytes), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .also { token = it }
    }

    override fun close() {
        token = null
        listener.close()
        sockets.forEach { runCatching { it.close() } }
        workers.shutdownNow()
    }

    private companion object {
        fun wifiAddress(ctx: Context): LinkAddress? {
            val manager = ctx.getSystemService(ConnectivityManager::class.java)
            return manager.allNetworks.firstNotNullOfOrNull { network ->
                val caps = manager.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null
                else manager.getLinkProperties(network)?.linkAddresses?.firstOrNull { it.address is Inet4Address }
            }
        }
    }
}
