package com.kuronime

import android.net.Uri
import android.util.Base64
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.math.BigInteger
import java.net.URI
import java.net.URLEncoder
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class KuronimeProvider : MainAPI() {
    override var mainUrl = "https://kuronime.sbs"
    override var name = "Kuronime"
    override val hasQuickSearch = true
    override val hasMainPage = true
    override var lang = "id"
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    companion object {
        private const val TAG = "Kuronime"
        private const val KEY_NAMESPACE = "kuro"

        fun getType(t: String?): TvType {
            val type = t.orEmpty()
            return when {
                type.contains("Movie", true) -> TvType.AnimeMovie
                type.contains("OVA", true) || type.contains("Special", true) -> TvType.OVA
                else -> TvType.Anime
            }
        }

        fun getStatus(t: String?): ShowStatus {
            return when (t.orEmpty().trim().lowercase()) {
                "ongoing", "upcoming", "hiatus" -> ShowStatus.Ongoing
                else -> ShowStatus.Completed
            }
        }
    }

    // Data format: "<base path>|<query string>"
    override val mainPage = mainPageOf(
        "$mainUrl/anime|status=ongoing" to "Ongoing Anime",
        "$mainUrl/anime|status=completed" to "Complete Anime",
        "$mainUrl/anime|type=movie" to "Movie",
        "$mainUrl/popular-anime|" to "Most Popular",
        "$mainUrl/anime|" to "Latest Anime"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = buildPageUrl(request.data, page)
        val res = app.get(url, referer = "$mainUrl/")
        val props = extractPageProps(res.text)
            ?: throw ErrorLoadingException("Gagal membaca data halaman Kuronime")

        val list = props.optJSONArray("anime")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.toSearchResponse()
            }
        } ?: emptyList()

        val pagination = props.optJSONObject("pagination")
        val hasNext = if (pagination != null) {
            val current = pagination.intOrNull("page") ?: page
            val last = pagination.intOrNull("lastPage") ?: current
            current < last && list.isNotEmpty()
        } else {
            list.isNotEmpty()
        }

        return newHomePageResponse(request.name, list, hasNext)
    }

    private fun buildPageUrl(data: String, page: Int): String {
        val separator = data.indexOf('|')
        val path = if (separator >= 0) data.substring(0, separator) else data
        val query = if (separator >= 0) data.substring(separator + 1) else ""
        val base = if (page <= 1) path else "$path/page/$page"
        return if (query.isNotBlank()) "$base?$query" else base
    }

    override suspend fun quickSearch(query: String): List<SearchResponse>? = search(query)

    override suspend fun search(query: String): List<SearchResponse>? {
        if (query.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val res = app.get(
            "$mainUrl/api/rs/search?q=$encoded",
            headers = mapOf(
                "Accept" to "application/json",
                "X-Requested-With" to "XMLHttpRequest"
            ),
            referer = "$mainUrl/"
        )
        val json = runCatching { JSONObject(res.text) }.getOrNull() ?: return emptyList()
        val arr = json.optJSONArray("anime") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.toSearchResponse()
        }
    }

    private fun JSONObject.toSearchResponse(): AnimeSearchResponse? {
        val title = stringOrNull("title") ?: return null
        val href = stringOrNull("href") ?: return null
        val type = getType(stringOrNull("type"))
        val poster = stringOrNull("poster")
        val released = optJSONObject("episodes")?.intOrNull("released")

        return newAnimeSearchResponse(title, fixUrl(href), type, fix = false) {
            this.posterUrl = poster
            if (released != null && released > 0) addSub(released)
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val res = app.get(url)
        val props = extractPageProps(res.text)
            ?: throw ErrorLoadingException("Gagal membaca data anime Kuronime")
        val anime = props.optJSONObject("anime")
            ?: throw ErrorLoadingException("Data anime tidak ditemukan")

        val title = anime.stringOrNull("title")
            ?: anime.stringOrNull("english")
            ?: throw ErrorLoadingException("Judul anime tidak ditemukan")
        val type = getType(anime.stringOrNull("type"))
        val animeHref = anime.stringOrNull("href")?.let { fixUrl(it) } ?: url

        val episodes = mutableListOf<Episode>()
        val epsArray = props.optJSONArray("episodes")
        if (epsArray != null) {
            for (i in 0 until epsArray.length()) {
                val ep = epsArray.optJSONObject(i) ?: continue
                val epHref = ep.stringOrNull("href")?.let { fixUrl(it) } ?: continue
                val epTitle = ep.stringOrNull("title")
                val epNumber = ep.intOrNull("number")?.takeIf { it > 0 }
                    ?: Regex("(\\d+)").find(epTitle ?: epHref)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: if (type == TvType.AnimeMovie) 1 else null

                episodes.add(newEpisode(epHref) {
                    this.name = epTitle
                    this.episode = epNumber
                })
            }
        }

        val tags = mutableListOf<String>()
        val genres = anime.optJSONArray("genres")
        if (genres != null) {
            for (i in 0 until genres.length()) {
                val genre = genres.optJSONObject(i) ?: continue
                genre.stringOrNull("label")?.let { tags.add(it) }
            }
        }

        val recommendations = mutableListOf<SearchResponse>()
        val recArray = props.optJSONArray("recommended")
        if (recArray != null) {
            for (i in 0 until recArray.length()) {
                val rec = recArray.optJSONObject(i) ?: continue
                val recTitle = rec.stringOrNull("title") ?: continue
                val recHref = rec.stringOrNull("href") ?: continue
                recommendations.add(
                    newAnimeSearchResponse(recTitle, fixUrl(recHref), getType(rec.stringOrNull("type")), fix = false) {
                        this.posterUrl = rec.stringOrNull("poster")
                    }
                )
            }
        }

        val poster = anime.stringOrNull("poster")
        val banner = anime.stringOrNull("banner")
        val description = anime.stringOrNull("description") ?: anime.stringOrNull("descriptionHtml")
        val year = anime.intOrNull("year")?.takeIf { it > 0 }
        val status = getStatus(anime.stringOrNull("status"))
        val score = anime.doubleOrNull("score")?.takeIf { it > 0 }
        val duration = anime.stringOrNull("duration")
            ?.let { Regex("(\\d+)").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        val trailer = anime.stringOrNull("trailer")
        val rating = anime.stringOrNull("rating")

        return newAnimeLoadResponse(title, animeHref, type) {
            this.posterUrl = poster
            this.backgroundPosterUrl = banner
            this.year = year
            this.plot = description
            this.showStatus = status
            if (tags.isNotEmpty()) this.tags = tags
            if (recommendations.isNotEmpty()) this.recommendations = recommendations
            if (duration != null && duration > 0) this.duration = duration
            if (rating != null) this.contentRating = rating
            if (score != null) this.score = Score.from10(score)
            addEpisodes(DubStatus.Subbed, episodes)
            if (!trailer.isNullOrBlank()) {
                when {
                    trailer.startsWith("http") -> addTrailer(trailer)
                    trailer.contains("/") -> addTrailer("https://www.youtube.com/watch?v=$trailer")
                    else -> addTrailer("https://www.youtube.com/watch?v=$trailer")
                }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val uri = runCatching { URI(data) }.getOrNull()
        val slug = uri?.path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: throw ErrorLoadingException("URL episode Kuronime tidak valid")
        val baseUrl = uri?.let { "${it.scheme}://${it.host}" }?.takeIf { it.startsWith("http") } ?: mainUrl

        var session = fetchCsrfSession(baseUrl, data)
        if (session == null) {
            Log.e(TAG, "csrf token gagal diambil untuk $data")
            return false
        }

        var result = securePost(
            baseUrl = baseUrl,
            episodeUrl = data,
            slug = slug,
            endpoint = "stream",
            context = "stream",
            cookies = session.first,
            xsrf = session.second
        )

        if (result == null) {
            // Coba sekali lagi dengan token CSRF baru (mis. sesi kedaluwarsa / 419).
            session = fetchCsrfSession(baseUrl, data)
            if (session != null) {
                result = securePost(
                    baseUrl = baseUrl,
                    episodeUrl = data,
                    slug = slug,
                    endpoint = "stream",
                    context = "stream",
                    cookies = session.first,
                    xsrf = session.second
                )
            }
        }

        val streamUrl = result?.stringOrNull("url")
        if (streamUrl.isNullOrBlank() || !streamUrl.startsWith("http")) {
            Log.e(TAG, "stream URL tidak ditemukan: ${result?.toString()?.take(300)}")
            return false
        }

        val headers = mapOf(
            "Referer" to "$baseUrl/",
            "Origin" to baseUrl,
            "Accept" to "*/*"
        )
        callback(
            newExtractorLink(
                this.name,
                "Kuronime",
                streamUrl,
                ExtractorLinkType.M3U8
            ) {
                this.referer = "$baseUrl/"
                this.headers = headers
                this.quality = Qualities.Unknown.value
            }
        )
        return true
    }

    private suspend fun fetchCsrfSession(
        baseUrl: String,
        episodeUrl: String
    ): Pair<Map<String, String>, String>? {
        val res = runCatching {
            app.get(
                "$baseUrl/api/v1/csrf-token",
                headers = mapOf(
                    "Accept" to "application/json",
                    "X-Requested-With" to "XMLHttpRequest",
                    "Referer" to episodeUrl,
                    "Origin" to baseUrl
                )
            )
        }.getOrNull() ?: return null

        val cookies = res.cookies
        val xsrfRaw = cookies.entries.firstOrNull {
            it.key.equals("__Host-kucinghitam-xsrf", ignoreCase = true)
        }?.value ?: cookies.entries.firstOrNull {
            it.key.contains("xsrf", ignoreCase = true)
        }?.value ?: return null

        val xsrf = runCatching { Uri.decode(xsrfRaw) }.getOrDefault(xsrfRaw)
        if (xsrf.isBlank()) return null
        return cookies to xsrf
    }

    private suspend fun securePost(
        baseUrl: String,
        episodeUrl: String,
        slug: String,
        endpoint: String,
        context: String,
        cookies: Map<String, String>,
        xsrf: String,
        extra: JSONObject? = null
    ): JSONObject? {
        val keyPair = generateEcKeyPair()
        val clientPublicRaw = rawEcPublicKey(keyPair.public as ECPublicKey)
        val body = JSONObject()
        if (extra != null) {
            val keys = extra.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                body.put(key, extra.get(key))
            }
        }
        body.put("k", base64UrlEncode(clientPublicRaw))

        val res = runCatching {
            app.post(
                "$baseUrl/api/v1/episodes/$slug/$endpoint",
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "Origin" to baseUrl,
                    "Referer" to episodeUrl,
                    "X-Requested-With" to "XMLHttpRequest",
                    "X-XSRF-TOKEN" to xsrf
                ),
                cookies = cookies,
                requestBody = body.toString().toRequestBody("application/json".toMediaType())
            )
        }.getOrNull() ?: return null

        val text = res.text.trim()
        Log.d(TAG, "$endpoint HTTP ${res.code}, ${text.length} bytes")
        if (text.isEmpty()) return null
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (json == null) {
            Log.e(TAG, "$endpoint bukan JSON: ${text.take(200)}")
            return null
        }

        if (json.optInt("v", 0) == 1 && json.has("k") && json.has("n") && json.has("c")) {
            return runCatching {
                val plain = decryptResponse(json, keyPair.private as ECPrivateKey, clientPublicRaw, context)
                JSONObject(plain)
            }.onFailure {
                Log.e(TAG, "gagal dekripsi response $endpoint: ${it.message}")
            }.getOrNull()
        }

        if (res.code in 200..299) return json
        Log.e(TAG, "$endpoint error ${res.code}: ${text.take(200)}")
        return null
    }

    private fun extractPageProps(html: String): JSONObject? {
        val doc = Jsoup.parse(html)
        val raw = doc.select("script").firstOrNull { it.attr("data-page") == "app" }?.data()
            ?: Regex(
                """<script[^>]*data-page=["']app["'][^>]*>(.*?)</script>""",
                RegexOption.DOT_MATCHES_ALL
            ).find(html)?.groupValues?.getOrNull(1)
            ?: return null
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return root.optJSONObject("props")
    }

    private fun generateEcKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        return generator.generateKeyPair()
    }

    private fun ecParameterSpec(): ECParameterSpec {
        val parameters = AlgorithmParameters.getInstance("EC")
        parameters.init(ECGenParameterSpec("secp256r1"))
        return parameters.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun rawEcPublicKey(publicKey: ECPublicKey): ByteArray {
        val x = publicKey.w.affineX.toFixed32()
        val y = publicKey.w.affineY.toFixed32()
        return byteArrayOf(0x04) + x + y
    }

    private fun parseEcPublicKey(raw: ByteArray): ECPublicKey {
        val spec = ecParameterSpec()
        val x: BigInteger
        val y: BigInteger
        when {
            raw.size == 65 && raw[0].toInt() == 0x04 -> {
                x = BigInteger(1, raw.copyOfRange(1, 33))
                y = BigInteger(1, raw.copyOfRange(33, 65))
            }
            raw.size == 64 -> {
                x = BigInteger(1, raw.copyOfRange(0, 32))
                y = BigInteger(1, raw.copyOfRange(32, 64))
            }
            raw.size == 33 && (raw[0].toInt() == 0x02 || raw[0].toInt() == 0x03) -> {
                x = BigInteger(1, raw.copyOfRange(1, 33))
                val curve = spec.curve
                val p = (curve.field as ECFieldFp).p
                val rhs = (x.modPow(BigInteger.valueOf(3), p) + curve.a.multiply(x) + curve.b).mod(p)
                var yCandidate = rhs.modPow(p.add(BigInteger.ONE).shiftRight(2), p)
                val wantOdd = raw[0].toInt() == 0x03
                if (yCandidate.testBit(0) != wantOdd) {
                    yCandidate = p.subtract(yCandidate).mod(p)
                }
                y = yCandidate
            }
            else -> throw IllegalArgumentException("Panjang public key EC tidak didukung: ${raw.size}")
        }

        val point = ECPoint(x, y)
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, spec)) as ECPublicKey
    }

    private fun decryptResponse(
        envelope: JSONObject,
        privateKey: ECPrivateKey,
        clientPublicRaw: ByteArray,
        context: String
    ): String {
        val serverPublicRaw = base64UrlDecode(envelope.getString("k"))
        val serverPublicKey = parseEcPublicKey(serverPublicRaw)

        val keyAgreement = KeyAgreement.getInstance("ECDH")
        keyAgreement.init(privateKey)
        keyAgreement.doPhase(serverPublicKey, true)
        val sharedSecret = keyAgreement.generateSecret()

        val info = "$KEY_NAMESPACE-response-v1:$context".toByteArray(Charsets.UTF_8)
        val key = hkdfSha256(sharedSecret, clientPublicRaw, info, 32)

        val iv = base64UrlDecode(envelope.getString("n"))
        val ciphertext = base64UrlDecode(envelope.getString("c"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, iv)
        )
        cipher.updateAAD("v1:$context".toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        length: Int
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        mac.init(SecretKeySpec(actualSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))

        val output = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val copySize = minOf(previous.size, length - offset)
            System.arraycopy(previous, 0, output, offset, copySize)
            offset += copySize
            counter++
        }
        return output
    }

    private fun base64UrlEncode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    private fun base64UrlDecode(value: String): ByteArray {
        val padded = value + "=".repeat((4 - value.length % 4) % 4)
        return Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
    }

    private fun BigInteger.toFixed32(): ByteArray {
        val bytes = toByteArray()
        return when {
            bytes.size == 32 -> bytes
            bytes.size > 32 -> bytes.copyOfRange(bytes.size - 32, bytes.size)
            else -> ByteArray(32 - bytes.size) + bytes
        }
    }

    private fun JSONObject.stringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.intOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return optInt(key)
    }

    private fun JSONObject.doubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return optDouble(key)
    }
}
