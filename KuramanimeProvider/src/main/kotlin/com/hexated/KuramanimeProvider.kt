package com.hexated

import com.lagradost.api.Log
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

class KuramanimeProvider : MainAPI() {
    override var mainUrl = "https://v10.kuramanime.blog"
    override var name = "Kuramanime"
    override val hasQuickSearch = true
    override val hasMainPage = true
    override var lang = "id"
    override var sequentialMainPage = true
    override val hasDownloadSupport = true
    private var authorization = "kJuHHkaqcBFXiGMHQf6bJw8YAyDcwGD8Ur"
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    companion object {
        private const val TAG = "Kuramanime"

        fun getType(t: String, s: Int): TvType {
            return if (t.contains("OVA", true) || t.contains("Special")) TvType.OVA
            else if (t.contains("Movie", true) && s == 1) TvType.AnimeMovie
            else TvType.Anime
        }

        fun getStatus(t: String): ShowStatus {
            return when (t) {
                "Selesai Tayang" -> ShowStatus.Completed
                "Sedang Tayang" -> ShowStatus.Ongoing
                else -> ShowStatus.Completed
            }
        }
    }

    override val mainPage = mainPageOf(
        "$mainUrl/anime/ongoing?order_by=updated&page=" to "Sedang Tayang",
        "$mainUrl/anime/finished?order_by=updated&page=" to "Selesai Tayang",
        "$mainUrl/properties/season/summer-2022?order_by=most_viewed&page=" to "Dilihat Terbanyak Musim Ini",
        "$mainUrl/anime/movie?order_by=updated&page=" to "Film Layar Lebar",
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val document = app.get(request.data + page).document
        val home = document.select("div#animeList div.product__item").mapNotNull {
            it.toSearchResult()
        }

        return newHomePageResponse(request.name, home)
    }

    private fun getProperAnimeLink(uri: String): String {
        return if (uri.contains("/episode")) {
            Regex("(.*)/episode/.+").find(uri)?.groupValues?.get(1).toString() + "/"
        } else {
            uri
        }
    }

    private fun Element.toSearchResult(): AnimeSearchResponse? {
        val href = getProperAnimeLink(fixUrl(this.selectFirst("a")!!.attr("href")))
        val title = this.selectFirst("h5 a")?.text() ?: return null
        val posterUrl = fixUrl(this.select("div.product__item__pic.set-bg").attr("data-setbg"))
        val episode = this.select("div.ep span").text().let {
            Regex("Ep\\s(\\d+)\\s/").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        return newAnimeSearchResponse(title, href, TvType.Anime) {
            this.posterUrl = posterUrl
            addSub(episode)
        }

    }

    override suspend fun search(query: String): List<SearchResponse> {
        return app.get(
            "$mainUrl/anime?search=$query&order_by=latest"
        ).document.select("div#animeList div.product__item").mapNotNull {
            it.toSearchResult()
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url).document

        val title = document.selectFirst(".anime__details__title > h3")!!.text().trim()
        val poster = document.selectFirst(".anime__details__pic")?.attr("data-setbg")
        val tags =
            document.select("div.anime__details__widget > div > div:nth-child(2) > ul > li:nth-child(1)")
                .text().trim().replace("Genre: ", "").split(", ")

        val year = Regex("\\D").replace(
            document.select("div.anime__details__widget > div > div:nth-child(1) > ul > li:nth-child(5)")
                .text().trim().replace("Musim: ", ""), ""
        ).toIntOrNull()
        val status = getStatus(
            document.select("div.anime__details__widget > div > div:nth-child(1) > ul > li:nth-child(3)")
                .text().trim().replace("Status: ", "")
        )
        val description = document.select(".anime__details__text > p").text().trim()

        val episodes = mutableListOf<Episode>()

        for (i in 1..30) {
            val doc = app.get("$url?page=$i").document
            val eps = Jsoup.parse(doc.select("#episodeLists").attr("data-content"))
                .select("a.btn.btn-sm.btn-danger")
                .mapNotNull {
                    val name = it.text().trim()
                    val episode = Regex("(\\d+[.,]?\\d*)").find(name)?.groupValues?.getOrNull(0)
                        ?.toIntOrNull()
                    val link = it.attr("href")
                    newEpisode(link) { this.episode = episode }
                }
            if (eps.isEmpty()) break else episodes.addAll(eps)
        }

        val type = getType(
            document.selectFirst("div.col-lg-6.col-md-6 ul li:contains(Tipe:) a")?.text()
                ?.lowercase() ?: "tv", episodes.size
        )
        val recommendations = document.select("div#randomList > a").mapNotNull {
            val epHref = it.attr("href")
            val epTitle = it.select("h5.sidebar-title-h5.px-2.py-2").text()
            val epPoster = it.select(".product__sidebar__view__item.set-bg").attr("data-setbg")
            newAnimeSearchResponse(epTitle, epHref, TvType.Anime) {
                this.posterUrl = epPoster
                addDubStatus(dubExist = false, subExist = true)
            }
        }

        val tracker = APIHolder.getTracker(listOf(title), TrackerType.getTypes(type), year, true)

        return newAnimeLoadResponse(title, url, type) {
            engName = title
            posterUrl = tracker?.image ?: poster
            backgroundPosterUrl = tracker?.cover
            this.year = year
            addEpisodes(DubStatus.Subbed, episodes)
            showStatus = status
            plot = description
            this.tags = tags
            this.recommendations = recommendations
            addMalId(tracker?.malId)
            addAniListId(tracker?.aniId?.toIntOrNull())
        }

    }

    private data class Session(
        val data: String,
        val baseUrl: String,
        val csrf: String,
        val pageToken: String,
        val assets: Assets,
        val authJsUrl: String,
        val cookies: Map<String, String>,
    )

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val found = AtomicBoolean(false)
        val onLink: (ExtractorLink) -> Unit = {
            found.set(true)
            callback(it)
        }

        try {
            loadWithToken(data, subtitleCallback, onLink)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "jalur token gagal: ${e.message}")
        }

        if (!found.get()) loadWithWebView(data, subtitleCallback, onLink)

        return found.get()
    }

    private suspend fun loadWithToken(
        data: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val res = app.get(data)
        val document = res.document
        val session = createSession(data, document, res.cookies) ?: return

        val servers = document.select("select#changeServer option")
            .map { it.attr("value").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf("kuramadrive") }
        Log.d(TAG, "server: $servers")

        servers.amap { server ->
            // satu server yang gagal tidak boleh menggagalkan server lain
            try {
                loadServer(session, server, subtitleCallback, callback)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "server $server gagal: ${e.message}")
            }
        }
    }

    // Cadangan: biarkan JavaScript situs mengurus token sendiri di WebView,
    // lalu baca sumber video dari pemutar di halaman (hanya server bawaan)
    private suspend fun loadWithWebView(
        data: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        Log.d(TAG, "mencoba lewat WebView")
        // url -> (jenis, ukuran)
        val players = ConcurrentHashMap<String, Pair<String, String>>()
        val script = """
            (function() {
                var out = [];
                document.querySelectorAll('video#player source[src], video#player[src]').forEach(function(e) {
                    out.push(['video', e.src, e.getAttribute('size') || '']);
                });
                document.querySelectorAll('div.iframe-container iframe[src]').forEach(function(e) {
                    out.push(['iframe', e.src, '']);
                });
                return out;
            })()
        """.trimIndent()

        WebViewResolver(
            interceptUrl = Regex("(?!)"),
            additionalUrls = listOf(Regex(".")),
            userAgent = null,
            useOkhttp = false,
            script = script,
            scriptCallback = { result ->
                tryParseJson<List<List<String>>>(result)?.forEach {
                    if (it.size == 3 && it[1].startsWith("http")) players[it[1]] = it[0] to it[2]
                }
            },
            timeout = 45_000L
        ).resolveUsingWebView(url = data, requestCallBack = { players.isNotEmpty() })

        if (players.isEmpty()) Log.e(TAG, "WebView: pemutar tidak muncul sampai batas waktu")

        val referer = URI(data).let { "${it.scheme}://${it.host}/" }
        players.forEach { (url, info) ->
            val (type, size) = info
            if (type == "iframe") {
                loadExtractor(url, referer, subtitleCallback, callback)
            } else {
                callback.invoke(
                    newExtractorLink("Kuramadrive", "Kuramadrive", url, INFER_TYPE) {
                        this.referer = referer
                        this.quality = size.toIntOrNull() ?: Qualities.Unknown.value
                        WebViewResolver.webViewUserAgent?.let {
                            this.headers = mapOf("User-Agent" to it)
                        }
                    }
                )
            }
        }
    }

    private suspend fun createSession(
        data: String,
        document: Document,
        pageCookies: Map<String, String>
    ): Session? {
        // ikuti domain halaman episode, supaya token dan cookie tidak beda domain
        val baseUrl = URI(data).let { "${it.scheme}://${it.host}" }

        val csrf = document.selectFirst("meta[name=csrf-token]")?.attr("content")
        val dataKk = document.selectFirst("[data-kk]")?.attr("data-kk")
        if (csrf.isNullOrBlank() || dataKk.isNullOrBlank()) {
            Log.e(TAG, "csrf-token/data-kk tidak ada di halaman (domain berubah atau Cloudflare?)")
            return null
        }

        val assets = getAssets(baseUrl, dataKk)
        if (assets.authRouteParam.isBlank() || assets.pageTokenKey.isBlank() || assets.streamServerKey.isBlank()) {
            Log.e(TAG, "konfigurasi assets/js/$dataKk.js tidak terbaca")
            return null
        }

        val headers = mapOf(
            "X-CSRF-TOKEN" to csrf,
            "X-Fuck-ID" to "${assets.authKey}:${assets.authToken}",
            "X-Request-ID" to randomId(),
            "X-Request-Index" to "0",
            "X-Requested-With" to "XMLHttpRequest",
        )

        val routes = listOf(
            "assets/${assets.authRouteParam}",
            "${assets.prefixAuthRoute}${assets.authRouteParam}",
        ).distinct()

        for (route in routes) {
            val res = app.get("$baseUrl/$route", headers = headers, referer = data, cookies = pageCookies)
            val token = res.text.trim()
            // tolak halaman error HTML/JSON
            if (res.isSuccessful && token.isNotEmpty() && !token.startsWith("<") && !token.startsWith("{")) {
                val authJsUrl = document.selectFirst("input#tokenAuthJs")?.attr("value")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { URI(data).resolve(it).toString() }
                    ?: "$baseUrl/storage/leviathan.js?v=${System.currentTimeMillis()}"
                // cookie digabung: cookie sesi dari halaman episode jangan sampai hilang
                return Session(data, baseUrl, csrf, token, assets, authJsUrl, pageCookies + res.cookies)
            }
            Log.e(
                TAG,
                "token gagal di /$route (HTTP ${res.code}, ${res.headers["Content-Type"]}, " +
                        "panjang ${token.length}): ${token.take(300)}"
            )
        }
        return null
    }

    private suspend fun requestPlayer(session: Session, server: String, auth: String): Document {
        val assets = session.assets
        val res = app.post(
            "${session.data}?${assets.pageTokenKey}=${session.pageToken}&${assets.streamServerKey}=$server&page=1",
            data = mapOf("authorization" to auth),
            headers = mapOf(
                "X-CSRF-TOKEN" to session.csrf,
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to session.baseUrl,
            ),
            referer = session.data,
            cookies = session.cookies
        )
        Log.d(TAG, "player $server: HTTP ${res.code}")
        return res.document
    }

    private fun Document.hasPlayer(): Boolean {
        return selectFirst("video#player source[src], div.iframe-container iframe[src], #animeDownloadLink a[href]") != null
    }

    private suspend fun loadServer(
        session: Session,
        server: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        var document = requestPlayer(session, server, authorization)

        // kunci bawaan mungkin sudah diganti situs, coba ambil yang baru
        if (!document.hasPlayer()) {
            val fresh = fetchAuth(session)
            if (fresh != null && fresh != authorization) {
                document = requestPlayer(session, server, fresh)
                if (document.hasPlayer()) authorization = fresh
            }
        }
        if (!document.hasPlayer()) {
            Log.e(TAG, "server $server: tidak ada video di respons")
            return
        }

        val referer = "${session.baseUrl}/"

        document.select("video#player source[src]").forEach { source ->
            val quality = source.attr("size").toIntOrNull()
            callback.invoke(
                newExtractorLink(
                    fixTitle(server),
                    fixTitle(server),
                    URI(session.data).resolve(source.attr("src")).toString(),
                    INFER_TYPE
                ) {
                    this.referer = referer
                    this.quality = quality ?: Qualities.Unknown.value
                }
            )
        }

        document.select("div.iframe-container iframe[src]").forEach { iframe ->
            val src = URI(session.data).resolve(iframe.attr("src")).toString()
            loadExtractor(src, referer, subtitleCallback, callback)
        }

        if (server.contains("kuramadrive", true)) {
            document.select("#animeDownloadLink a[href]")
                .map { it.attr("href") }
                .distinct()
                .amap { href ->
                    try {
                        loadDownloadLink(href, referer, subtitleCallback, callback)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "tautan unduh gagal: $href (${e.message})")
                    }
                }
        }
    }

    private suspend fun loadDownloadLink(
        href: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val pixeldrainId = Regex("""pixeldrain\.\w+/[du]/(\w+)""").find(href)?.groupValues?.get(1)
        if (pixeldrainId != null) {
            callback.invoke(
                newExtractorLink(
                    "PixelDrain",
                    "PixelDrain",
                    "https://pixeldrain.com/api/file/$pixeldrainId",
                    INFER_TYPE
                ) {
                    this.referer = referer
                }
            )
        } else {
            loadExtractor(href, referer, subtitleCallback, callback)
        }
    }

    private suspend fun getAssets(baseUrl: String, name: String): Assets {
        val env = app.get("$baseUrl/assets/js/$name.js").text

        fun value(key: String): String =
            Regex("""\b$key\s*:\s*['"]([^'"]*)['"]""").find(env)?.groupValues?.get(1).orEmpty()

        return Assets(
            prefixAuthRoute = value("MIX_PREFIX_AUTH_ROUTE_PARAM"),
            authRouteParam = value("MIX_AUTH_ROUTE_PARAM"),
            authKey = value("MIX_AUTH_KEY"),
            authToken = value("MIX_AUTH_TOKEN"),
            pageTokenKey = value("MIX_PAGE_TOKEN_KEY"),
            streamServerKey = value("MIX_STREAM_SERVER_KEY"),
        )
    }

    private suspend fun fetchAuth(session: Session): String? {
        val js = app.get(session.authJsUrl, referer = session.data, cookies = session.cookies).text
        val auth = Regex("""=\s*\[(.*?)]""").find(js)?.groupValues?.get(1)
            ?.split(",")
            ?.map { it.trim().removeSurrounding("'").removeSurrounding("\"") }

        if (auth == null || auth.size < 10) {
            Log.e(TAG, "format skrip authorization sudah berubah: ${session.authJsUrl}")
            return null
        }
        return "${auth.last()}${auth[9]}${auth[1]}${auth.first()}i"
    }

    private fun randomId(length: Int = 6): String {
        val allowedChars = ('a'..'z') + ('A'..'Z') + ('0'..'9')
        return (1..length)
            .map { allowedChars.random() }
            .joinToString("")
    }

    data class Assets(
        val prefixAuthRoute: String,
        val authRouteParam: String,
        val authKey: String,
        val authToken: String,
        val pageTokenKey: String,
        val streamServerKey: String,
    )

}
