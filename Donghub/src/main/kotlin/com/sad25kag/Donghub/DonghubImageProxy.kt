package com.sad25kag.Donghub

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
 * Proxy gambar lokal untuk Donghub.
 *
 * Server gambar (donghive.vip) berada di belakang Cloudflare dan menolak request
 * tanpa Referer dari domain gambarnya (HTTP 403). Coil di CloudStream tidak
 * mengirim Referer, dan thumbnail episode juga tidak mendukung posterHeaders.
 * Proxy ini menambahkan Referer/User-Agent browser lalu meneruskan byte gambar.
 */
object DonghubImageProxy {
    private const val TAG = "DonghubImg"
    private const val PREFERRED_PORT = 47851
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

    private val served = AtomicInteger(0)

    @Synchronized
    fun start(): Boolean {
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
        Thread({ acceptLoop(bound) }, "DonghubImg-accept").apply {
            isDaemon = true
            start()
        }
        Log.d(TAG, "started port=$port")
        return true
    }

    fun proxyUrl(upstream: String): String? {
        if (!start()) return null
        val p = port
        if (p <= 0) return null
        return "http://127.0.0.1:$p/img?u=" + URLEncoder.encode(upstream, "UTF-8")
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: Throwable) {
                if (ss.isClosed) return
                continue
            }
            Thread({ handle(client) }, "DonghubImg-conn").apply {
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

    private fun refererFor(url: String): String = try {
        val parsed = URL(url)
        val host = parsed.host.lowercase().removePrefix("www.")
        if (host.endsWith("donghive.vip") || host.endsWith("donghub.vip")) {
            "https://donghive.vip/"
        } else {
            "${parsed.protocol}://${parsed.host}/"
        }
    } catch (_: Throwable) {
        "https://donghive.vip/"
    }

    private fun openUpstream(start: String, head: Boolean): Upstream {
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
                    setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Referer", refererFor(current))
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
                    URL(URL(current), loc).toString()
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
                writeHead(out, 200, "text/plain; charset=utf-8", body.size.toLong())
                if (req.method != "HEAD") out.write(body)
                out.flush()
                return
            }
            if (route != "/img") {
                writeSimple(out, 404, "not found\n")
                return
            }
            if (req.method != "GET" && req.method != "HEAD") {
                writeSimple(out, 405, "method not allowed\n")
                return
            }

            val upstream = param(query, "u")
            if (upstream.isNullOrBlank() ||
                !(upstream.startsWith("http://", true) || upstream.startsWith("https://", true))
            ) {
                writeSimple(out, 400, "missing u\n")
                return
            }

            val up = openUpstream(upstream, req.method == "HEAD")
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
                val buffered = BufferedInputStream(safeStream(conn), BUF_SIZE)
                val count = served.incrementAndGet()
                if (count <= 12 || code !in 200..299) {
                    Log.d(
                        TAG,
                        "img #$count status=$code type=$ctype len=$clen url=${short(up.finalUrl)}"
                    )
                }
                writeHead(out, code, ctype, clen)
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

    private fun writeHead(out: OutputStream, code: Int, ctype: String, len: Long) {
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
        sb.append("Cache-Control: public, max-age=86400\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun writeSimple(out: OutputStream, code: Int, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        writeHead(out, code, "text/plain; charset=utf-8", body.size.toLong())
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
