package com.sad25kag.idlix

import com.lagradost.api.Log
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local HLS proxy untuk stream Pentos/Majorplay.
 *
 * URL master yang di-redeem membawa query token (mis. `?t=...&pm=browser`),
 * tetapi URL varian dan segmen di dalam playlist tidak membawa query tersebut.
 * ExoPlayer tidak mewariskan query dari playlist induk, sehingga request varian
 * dan segmen ditolak 401. Proxy ini menulis ulang semua URI playlist agar
 * mewarisi query induk dan melewati proxy lokal.
 */
object IdlixLocalProxy {
    private const val TAG = "IdlixProxy"
    private const val PREFERRED_PORT = 47831
    private const val PORT_TRIES = 16
    private const val BUF_SIZE = 64 * 1024
    private const val MAX_REDIRECTS = 5
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    @Volatile
    private var server: ServerSocket? = null

    @Volatile
    var port: Int = -1
        private set

    @Volatile
    private var siteOrigin: String = "https://z4.idlixku.com"

    private val served = AtomicInteger(0)

    @Synchronized
    fun start(origin: String): Boolean {
        siteOrigin = origin.trimEnd('/')
        val current = server
        if (current != null && !current.isClosed && port > 0) return true

        val loopback = InetAddress.getByName("127.0.0.1")
        var bound: ServerSocket? = null
        var lastError: Throwable? = null
        for (i in 0 until PORT_TRIES) {
            try {
                bound = ServerSocket(PREFERRED_PORT + i, 64, loopback)
                break
            } catch (e: Throwable) {
                lastError = e
            }
        }
        if (bound == null) {
            try {
                bound = ServerSocket(0, 64, loopback)
            } catch (e: Throwable) {
                lastError = e
            }
        }
        if (bound == null) {
            Log.e(TAG, "start gagal: ${lastError?.javaClass?.simpleName}: ${lastError?.message}")
            port = -1
            return false
        }

        server = bound
        port = bound.localPort
        served.set(0)
        Thread({ acceptLoop(bound) }, "IdlixProxy-accept").apply {
            isDaemon = true
            start()
        }
        Log.d(TAG, "started port=$port origin=$siteOrigin")
        return true
    }

    fun proxyUrl(upstream: String): String? {
        val p = port
        if (p <= 0) return null
        return "http://127.0.0.1:$p/p?u=" + URLEncoder.encode(upstream, "UTF-8")
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: Throwable) {
                if (ss.isClosed) return
                continue
            }
            Thread({ handle(client) }, "IdlixProxy-conn").apply {
                isDaemon = true
                start()
            }
        }
    }

    private class Request(
        val method: String,
        val target: String,
        val headers: Map<String, String>
    )

    private fun readRequest(input: InputStream): Request? {
        val line = StringBuilder()
        var first: String? = null
        val headers = HashMap<String, String>()
        while (true) {
            val b = input.read()
            if (b < 0) break
            if (b == '\n'.code) {
                val text = line.toString().trimEnd('\r')
                line.setLength(0)
                if (first == null) {
                    if (text.isEmpty()) return null
                    first = text
                } else if (text.isEmpty()) {
                    break
                } else {
                    val idx = text.indexOf(':')
                    if (idx > 0) {
                        headers[text.substring(0, idx).trim().lowercase()] =
                            text.substring(idx + 1).trim()
                    }
                }
            } else {
                line.append(b.toChar())
            }
        }
        val requestLine = first ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        return Request(parts[0].uppercase(), parts[1], headers)
    }

    private class Upstream(val conn: HttpURLConnection?, val finalUrl: String)

    private fun openUpstream(start: String, range: String?, head: Boolean): Upstream {
        var current = start
        var hops = 0
        while (true) {
            val conn = try {
                (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    requestMethod = if (head) "HEAD" else "GET"
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Referer", "$siteOrigin/")
                    setRequestProperty("Origin", siteOrigin)
                    range?.let { setRequestProperty("Range", it) }
                }
            } catch (_: Throwable) {
                return Upstream(null, current)
            }

            val code = try {
                conn.responseCode
            } catch (_: Throwable) {
                try {
                    conn.disconnect()
                } catch (_: Throwable) {
                }
                return Upstream(null, current)
            }

            if (code in 301..308 && code != 304) {
                val loc = conn.getHeaderField("Location")
                try {
                    conn.disconnect()
                } catch (_: Throwable) {
                }
                if (loc.isNullOrBlank() || ++hops > MAX_REDIRECTS) {
                    return Upstream(null, current)
                }
                val next = try {
                    inheritQuery(URL(URL(current), loc).toString(), current)
                } catch (_: Throwable) {
                    return Upstream(null, current)
                }
                current = next
                continue
            }
            return Upstream(conn, current)
        }
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 30_000
            client.tcpNoDelay = true
            val req = readRequest(client.getInputStream()) ?: return
            val out = client.getOutputStream()

            val q = req.target.indexOf('?')
            val route = if (q >= 0) req.target.substring(0, q) else req.target
            val query = if (q >= 0) req.target.substring(q + 1) else ""

            if (route == "/ping") {
                val body = "ok port=$port served=${served.get()}\n".toByteArray()
                writeHead(out, 200, "text/plain; charset=utf-8", body.size.toLong(), null)
                if (req.method != "HEAD") out.write(body)
                out.flush()
                return
            }
            if (route != "/p") {
                writeSimple(out, 404, "not found\n")
                return
            }
            if (req.method != "GET" && req.method != "HEAD") {
                writeSimple(out, 405, "method not allowed\n")
                return
            }

            val upstream = param(query, "u")
            if (upstream.isNullOrBlank()) {
                writeSimple(out, 400, "missing u\n")
                return
            }

            val range = req.headers["range"]
            val up = openUpstream(upstream, range, req.method == "HEAD")
            val conn = up.conn
            if (conn == null) {
                Log.e(TAG, "upstream gagal: ${short(upstream)}")
                writeSimple(out, 502, "upstream refused\n")
                return
            }

            try {
                val code = conn.responseCode
                val ctype = conn.contentType ?: "application/octet-stream"
                val clen = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                val crange = conn.getHeaderField("Content-Range")
                val finalUrl = conn.url?.toString() ?: upstream
                val buffered = BufferedInputStream(safeStream(conn), BUF_SIZE)

                val playlistByMeta = ctype.contains("mpegurl", true) ||
                    ctype.contains("m3u", true) ||
                    finalUrl.substringBefore('?').lowercase().let {
                        it.endsWith(".m3u8") || it.endsWith(".m3u")
                    }

                var isPlaylist = playlistByMeta
                if (!isPlaylist) {
                    buffered.mark(64)
                    val head = ByteArray(32)
                    val n = readSome(buffered, head)
                    buffered.reset()
                    val text = if (n > 0) {
                        String(head.copyOf(n), Charsets.ISO_8859_1).trimStart()
                    } else ""
                    isPlaylist = text.startsWith("#EXTM3U")
                }

                if (isPlaylist && req.method != "HEAD") {
                    val bodyText = String(buffered.readBytes(), Charsets.UTF_8)
                    val rewritten = rewritePlaylist(bodyText, finalUrl)
                    val body = rewritten.toByteArray(Charsets.UTF_8)
                    val count = served.incrementAndGet()
                    if (count <= 12) {
                        Log.d(
                            TAG,
                            "playlist #$count url=${short(finalUrl)} " +
                                "lines=${bodyText.count { it == '\n' } + 1} size=${body.size}"
                        )
                    }
                    writeHead(out, 200, "application/vnd.apple.mpegurl", body.size.toLong(), null)
                    out.write(body)
                    out.flush()
                    return
                }

                val count = served.incrementAndGet()
                if (count <= 12) {
                    Log.d(
                        TAG,
                        "stream #$count status=$code type=$ctype len=$clen url=${short(finalUrl)}"
                    )
                }
                writeHead(out, code, ctype, clen, crange)
                if (req.method != "HEAD") pump(buffered, out)
                out.flush()
            } finally {
                try {
                    conn.disconnect()
                } catch (_: Throwable) {
                }
            }
        } catch (_: SocketException) {
        } catch (e: Throwable) {
            Log.e(TAG, "handle error: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            try {
                client.close()
            } catch (_: Throwable) {
            }
        }
    }

    private val uriAttrRe = Regex("""URI="([^"]*)"""")

    private fun rewritePlaylist(body: String, baseUrl: String): String {
        val out = StringBuilder(body.length + 2048)
        for (rawLine in body.split('\n')) {
            val line = rawLine.trimEnd('\r')
            when {
                line.isEmpty() -> out.append('\n')
                line.startsWith("#") -> {
                    if (line.contains("URI=\"")) {
                        val replaced = uriAttrRe.replace(line) { m ->
                            val original = m.groupValues[1]
                            val rewritten = rewriteEntry(original, baseUrl)
                            "URI=\"$rewritten\""
                        }
                        out.append(replaced).append('\n')
                    } else {
                        out.append(line).append('\n')
                    }
                }
                else -> out.append(rewriteEntry(line.trim(), baseUrl)).append('\n')
            }
        }
        return out.toString()
    }

    private fun rewriteEntry(entry: String, baseUrl: String): String {
        val value = entry.trim()
        if (value.isEmpty() || value.startsWith("data:", true) || value.startsWith("skd:", true)) {
            return entry
        }
        val resolved = try {
            URL(URL(baseUrl), value).toString()
        } catch (_: Throwable) {
            value
        }
        val withQuery = inheritQuery(resolved, baseUrl)
        return proxyUrl(withQuery) ?: withQuery
    }

    /** Tambahkan query parameter induk (mis. token `t` dan `pm`) yang belum ada. */
    private fun inheritQuery(childAbs: String, parentUrl: String): String {
        val parentQuery = parentUrl.substringAfter('?', "").substringBefore('#')
        if (parentQuery.isEmpty()) return childAbs

        val hashIdx = childAbs.indexOf('#')
        val base = if (hashIdx >= 0) childAbs.substring(0, hashIdx) else childAbs
        val fragment = if (hashIdx >= 0) childAbs.substring(hashIdx) else ""

        val qIdx = base.indexOf('?')
        val existing = if (qIdx >= 0) base.substring(qIdx + 1) else ""
        val existingKeys = existing.split('&')
            .map { it.substringBefore('=') }
            .filter { it.isNotBlank() }
            .toSet()

        val add = parentQuery.split('&').filter { pair ->
            pair.isNotBlank() && pair.substringBefore('=') !in existingKeys
        }
        if (add.isEmpty()) return childAbs

        val sep = if (qIdx >= 0) "&" else "?"
        return base + sep + add.joinToString("&") + fragment
    }

    private fun readSome(ins: InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) {
            val r = ins.read(buf, n, buf.size - n)
            if (r <= 0) break
            n += r
        }
        return n
    }

    private fun safeStream(conn: HttpURLConnection): InputStream = try {
        conn.inputStream
    } catch (_: Throwable) {
        conn.errorStream ?: ByteArrayInputStream(ByteArray(0))
    }

    private fun pump(ins: InputStream, out: OutputStream) {
        val buf = ByteArray(BUF_SIZE)
        while (true) {
            val n = ins.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
    }

    private fun writeHead(
        out: OutputStream,
        code: Int,
        ctype: String,
        len: Long,
        contentRange: String?
    ) {
        val reason = when (code) {
            200 -> "OK"
            206 -> "Partial Content"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            502 -> "Bad Gateway"
            else -> "Status"
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(ctype).append("\r\n")
        if (len >= 0) sb.append("Content-Length: ").append(len).append("\r\n")
        if (!contentRange.isNullOrBlank()) {
            sb.append("Content-Range: ").append(contentRange).append("\r\n")
        }
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun writeSimple(out: OutputStream, code: Int, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        writeHead(out, code, "text/plain; charset=utf-8", body.size.toLong(), null)
        out.write(body)
        out.flush()
    }

    private fun param(query: String, key: String): String? {
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0 && pair.substring(0, idx) == key) {
                return try {
                    URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                } catch (_: Throwable) {
                    null
                }
            }
        }
        return null
    }

    private fun short(u: String): String {
        val host = try {
            URL(u).host ?: "?"
        } catch (_: Throwable) {
            "?"
        }
        return "$host..${u.takeLast(32)}"
    }
}
