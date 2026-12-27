package com.sad25kag.drakorid
import android.util.Base64
import android.webkit.CookieManager
import kotlinx.coroutines.delay
import com.lagradost.api.Log
import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.extractors.ByseSX
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.getAndUnpack
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
class DrakoridProvider : MainAPI() {
    companion object {
        // harus sama antara halaman login dan permintaan video
        const val LOGIN_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }

    // cookie hasil login lewat tombol pengaturan plugin
    private fun loginHeaders(): Map<String, String> {
        val cookie = runCatching { CookieManager.getInstance().getCookie(watchBaseUrl) }.getOrNull()
        val headers = baseHeaders + ("User-Agent" to LOGIN_USER_AGENT)
        return if (cookie.isNullOrBlank()) headers else headers + ("Cookie" to cookie)
    }

    override var mainUrl = "https://drakorid.bar"
    override var name = "Drakor.id"
    override var lang = "id"
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.AsianDrama, TvType.TvSeries, TvType.Movie)
    private val watchBaseUrl = "https://drakorid.to"
    private val baseHeaders = mapOf(
        "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
    )
    private var domainChecked = false
    private val siteHost = Regex("""^(www\.)?drakorid\.[a-z]{2,8}$""", RegexOption.IGNORE_CASE)

    // Situs ini sering ganti domain; ikuti pengalihan dari domain lama
    private suspend fun resolveDomain() {
        if (domainChecked) return
        try {
            val uri = URI(app.get(mainUrl, headers = baseHeaders).url)
            val host = uri.host
            if (host != null && siteHost.matches(host) && !isWatchHost(host)) {
                mainUrl = "${uri.scheme}://$host"
                domainChecked = true
            }
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException) throw e
            Log.e("Drakorid", "cek domain gagal: ${e.message}")
        }
    }

    private fun isWatchHost(host: String) = host.equals(URI(watchBaseUrl).host, true)

    // Tautan lama (mis. bookmark drakorid.cam) dipindah ke domain aktif
    private fun toCurrentDomain(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = uri.host ?: return url
        if (!siteHost.matches(host) || isWatchHost(host)) return url
        return url.replaceFirst("${uri.scheme}://$host", mainUrl)
    }

    override val mainPage = mainPageOf(
        "" to "Latest Release",
        "series/?order=update&status=&type=" to "Series Update",
        "series/?order=popular&status=&type=" to "Popular",
        "genres/romance" to "Romance",
        "genres/comedy" to "Comedy",
        "genres/action" to "Action",
        "genres/fantasy" to "Fantasy",
        "genres/historical" to "Historical",
        "genres/thriller" to "Thriller",
        "genres/mystery" to "Mystery",
        "genres/horror" to "Horror"
    )
    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        resolveDomain()
        val document = app.get(
            buildPageUrl(request.data, page),
            headers = baseHeaders,
            referer = mainUrl
        ).document
        val allowEpisodeCards = request.data.isBlank() || request.data.contains("order=update", true)
        val items = document.extractSearchResults(allowEpisodeCards = allowEpisodeCards)
            .distinctBy { it.url }
            
        return newHomePageResponse(
            HomePageList(request.name, items),
            hasNext = items.isNotEmpty() && document.select("a.next, .pagination a, a[href*='/page/']").isNotEmpty()
        )
    }
    override suspend fun search(query: String): List<SearchResponse> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        resolveDomain()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val document = app.get(
            "$mainUrl/?s=$encoded",
            headers = baseHeaders,
            referer = mainUrl
        ).document
        return document.extractSearchResults(allowEpisodeCards = true)
            .filter { it.name.contains(clean, ignoreCase = true) || clean.split(" ").any { part -> it.name.contains(part, ignoreCase = true) } }
            .distinctBy { it.url }
    }
    override suspend fun load(url: String): LoadResponse {
        resolveDomain()
        val pageUrl = toCurrentDomain(url)
        val sourceDocument = app.get(
            pageUrl,
            headers = baseHeaders,
            referer = mainUrl
        ).document
        val sourceTitle = sourceDocument.extractDetailTitle()
            ?: throw ErrorLoadingException("Judul Drakor.id tidak ditemukan")
        val sourceSeriesUrl = sourceDocument.findSeriesUrl()
        val detailDocument = if (url.contains("episode", true) && sourceSeriesUrl != null) {
            runCatching {
                app.get(sourceSeriesUrl, headers = baseHeaders, referer = pageUrl).document
            }.getOrDefault(sourceDocument)
        } else {
            sourceDocument
        }
        val title = detailDocument.extractDetailTitle() ?: sourceTitle
        val seriesUrl = detailDocument.findSeriesUrl() ?: sourceSeriesUrl
        val seriesSlug = seriesUrl?.substringAfter("/series/")?.substringBefore("/")?.takeIf { it.isNotBlank() }
        val seriesTitle = detailDocument.select("a[href*='/series/']")
            .firstOrNull { it.attr("abs:href") == seriesUrl }
            ?.text()
            ?.cleanTitle()
            ?.takeIf { it.isNotBlank() }
            ?: title.substringBefore(" Episode ").trim()
        val poster = detailDocument.extractPosterUrl() ?: sourceDocument.extractPosterUrl()
        val tags = detailDocument.extractDetailTags()
        val castNames = detailDocument.extractCastNames()
        val actors = castNames.map { ActorData(Actor(it)) }
        val year = Regex("""\((\d{4})\)""").find(seriesTitle.ifBlank { title })?.groupValues?.getOrNull(1)?.toIntOrNull()
        val plot = detailDocument.extractDetailPlot()
        // daftar episode resmi di halaman series
        val listed = detailDocument.select(".eplister a[href], .episodelist a[href]")
            .mapNotNull { element ->
                val href = fixUrl(element.attr("abs:href").ifBlank { element.attr("href") })
                if (!href.startsWith(mainUrl) || href.contains("/series/")) return@mapNotNull null
                val label = element.selectFirst(".epl-title, .playinfo h3")?.text() ?: element.text()
                val epNo = element.selectFirst(".epl-num")?.text()
                    ?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() }
                    ?: extractEpisodeNumber(href, label)
                Triple(epNo, href, label.cleanTitle())
            }
        // cadangan: slug episode memakai "s2", slug series memakai "season-2"
        val slugs = listOfNotNull(seriesSlug, seriesSlug?.replace(Regex("""-season-(\d+)"""), "-s$1"))
        val scanned = detailDocument.select("a[href]")
            .mapNotNull { element ->
                val href = element.attr("abs:href").ifBlank { fixUrl(element.attr("href")) }
                if (!href.startsWith(mainUrl) || !href.contains("episode", ignoreCase = true)) return@mapNotNull null
                if (slugs.isNotEmpty() && slugs.none { href.contains(it, ignoreCase = true) }) return@mapNotNull null
                val epNo: Int? = extractEpisodeNumber(href, element.text()) ?: return@mapNotNull null
                Triple(epNo, href, element.text().cleanTitle())
            }
        val episodes = listed.ifEmpty { scanned }
            .distinctBy { it.second }
            .sortedBy { it.first ?: 0 }
            .map { (epNo, epUrl, epName) ->
                newEpisode(epUrl) {
                    name = epName.ifBlank { "Episode ${epNo ?: 1}" }
                    episode = epNo
                }
            }
        val isMovie = pageUrl.contains("/movie/", true) ||
            detailDocument.text().contains("Type: Movie", true) ||
            (episodes.isEmpty() && !title.contains("Episode", true))
        if (isMovie || episodes.isEmpty()) {
            // putar dari halaman film itu sendiri, bukan menebak URL watch-lite
            val movieData = episodes.firstOrNull()?.data
                ?: seriesSlug?.let { detailDocument.findSeriesPost(it) ?: searchSeriesPost(it, title) }
                ?: pageUrl
            Log.d("Drakorid", "film/tanpa episode: $pageUrl -> $movieData")
            return newMovieLoadResponse(seriesTitle.ifBlank { title }, url, if (isMovie) TvType.Movie else TvType.AsianDrama, movieData) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                if (actors.isNotEmpty()) this.actors = actors
            }
        }
        return newTvSeriesLoadResponse(seriesTitle.ifBlank { title }, url, TvType.AsianDrama, episodes) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.tags = tags
            if (actors.isNotEmpty()) this.actors = actors
        }
    }
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        resolveDomain()
        val pageUrl = resolveEpisodeData(data)?.let { toCurrentDomain(it) } ?: return false
        // server lite lebih dulu; server lain hanya cadangan
        if (loadLite(pageUrl, callback)) return true
        var loaded = false
        // pemutar pihak ketiga yang ditemukan -> halaman asalnya
        val players = linkedMapOf<String, String>()
        val guardedCallback: (ExtractorLink) -> Unit = { link ->
            loaded = true
            callback.invoke(link)
        }
        val pages = linkedSetOf(pageUrl)
        if (!pageUrl.contains("episode", true) && !pageUrl.contains("/watch-lite/", true) && !pageUrl.contains("/player/bunny.php", true)) {
            buildWatchLiteUrl(pageUrl)?.let { pages.add(it) }
        }
        pages.forEach { currentUrl ->
            // watch-lite hanya cadangan bila halaman utama tidak memberi video
            if (loaded) return@forEach
            if (currentUrl.contains("/player/bunny.php", true)) {
                if (extractBunnyPlayer(currentUrl, watchBaseUrl, guardedCallback)) return@forEach
            }
            val referer = when {
                currentUrl.startsWith(watchBaseUrl, true) -> watchBaseUrl
                else -> mainUrl
            }
            val document = runCatching {
                app.get(currentUrl, headers = baseHeaders, referer = referer).document
            }.getOrNull() ?: return@forEach
            val candidates = linkedSetOf<String>()
            val embeds = document.playerEmbeds(currentUrl)
            candidates += embeds
            embeds.forEach { players[it] = currentUrl }
            if (!currentUrl.contains("/watch-lite/", true)) {
                document.findWatchLiteUrl(currentUrl)?.let { candidates.add(it) }
            }
            candidates += document.select("iframe[src], video source[src], video[src]")
                .mapNotNull { it.attr("abs:src").ifBlank { it.attr("abs:href") }.takeIf { url -> url.startsWith("http") } }
            document.select("option[value], [data-video], [data-src], [data-url], [data-embed], a[href]").forEach { element ->
                listOf("value", "data-video", "data-src", "data-url", "data-embed", "href").forEach attrs@{ attr ->
                    val raw = element.attr(attr).trim()
                    if (raw.isBlank() || raw == "#" || raw.equals("javascript:;", true)) return@attrs
                    val decoded = decodeServerPayload(raw)
                    candidates += extractUrls(decoded, currentUrl)
                    if (decoded.startsWith("http")) candidates += decoded
                }
            }
            candidates += extractUrls(document.html(), currentUrl)
            candidates
                .map { it.trim().replace("\\/", "/") }
                .filter { it.startsWith("http") && (it in embeds || it.isPlayableCandidate()) }
                .filterNot { it.contains("javascript:", true) || it.endsWith("#") }
                .filterNot { it.contains("gstatic.com") || it.contains("&dl=1") || it.contains("&amp;") }
                .distinct()
                .also { Log.d("Drakorid", "$currentUrl -> embed ${embeds.size}, kandidat $it") }
                .forEach candidateLoop@{ url ->
                    when {
                        url.contains("/watch-lite/", true) -> {
                            val watchDocument = runCatching {
                                app.get(url, headers = baseHeaders, referer = watchBaseUrl).document
                            }.getOrNull() ?: return@candidateLoop
                            watchDocument.select("iframe[src*='bunny.php'], a[href*='bunny.php'], iframe[src], a[href]")
                                .mapNotNull { it.attr("abs:src").ifBlank { it.attr("abs:href") }.takeIf { link -> link.startsWith("http") } }
                                .filter { it.contains("/player/bunny.php", true) || it.isPlayableCandidate() }
                                .distinct()
                                .forEach { playerUrl ->
                                    if (playerUrl.contains("/player/bunny.php", true)) {
                                        extractBunnyPlayer(playerUrl, watchBaseUrl, guardedCallback)
                                    } else if (playerUrl.contains(".m3u8", true) || playerUrl.contains(".mp4", true)) {
                                        emitDirect(playerUrl, url, guardedCallback)
                                    } else {
                                        loadExtractor(playerUrl, url, subtitleCallback, guardedCallback)
                                    }
                                }
                        }
                        url.contains("/player/bunny.php", true) -> {
                            extractBunnyPlayer(url, watchBaseUrl, guardedCallback)
                        }
                        url.contains("seekplayer.vip", true) -> {
                            if (!extractSeekPlayer(url, currentUrl, guardedCallback)) {
                                loadExtractor(url, currentUrl, subtitleCallback, guardedCallback)
                            }
                        }
                        url.contains(".m3u8", true) || url.contains(".mp4", true) -> {
                            emitDirect(url, currentUrl, guardedCallback)
                        }
                        else -> {
                            loadExtractor(url, currentUrl, subtitleCallback, guardedCallback)
                            if (url in embeds) {
                                try {
                                    // pemutar yang tidak didukung jangan dicoba lagi di WebView
                                    if (!extractPlayerPage(url, currentUrl, subtitleCallback, guardedCallback, 0)) {
                                        players.remove(url)
                                    }
                                } catch (e: Exception) {
                                    if (e is java.util.concurrent.CancellationException) throw e
                                    Log.e("Drakorid", "pemutar $url gagal: ${e.message}")
                                }
                            }
                        }
                    }
                }
        }
        if (!loaded) loadPlayersWithWebView(players, guardedCallback)
        if (!loaded) Log.e("Drakorid", "tidak ada video: $pageUrl")
        return loaded
    }

    // /slug-episode-3/ -> watch-lite/slug/3, /series/slug/ (film) -> watch-lite/slug/1
    private fun liteUrls(pageUrl: String): List<String> {
        if (pageUrl.contains("/watch-lite/", true)) return listOf(pageUrl)
        val last = pageUrl.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
        val match = Regex("""^(.+?)-episode-(\d+)""", RegexOption.IGNORE_CASE).find(last)
        val slug = match?.groupValues?.get(1) ?: last
        val episode = match?.groupValues?.get(2)?.toIntOrNull() ?: 1
        // cadangan: halaman episode memakai "s2", halaman series memakai "season-2"
        return listOf(
            slug,
            slug.replace(Regex("""-season-(\d+)(?=-|$)"""), "-s$1"),
            slug.replace(Regex("""-(\d)(?=-\d{4}$)"""), "-s$1"),
            slug.replace(Regex("""-s(\d+)(?=-|$)"""), "-season-$1")
        )
            .distinct()
            .map { "$watchBaseUrl/watch-lite/$it/$episode" }
    }

    // tautan bunny.php: parameter v berisi URL m3u8 dalam base64
    private val bunnyRegex = Regex("""bunny\.php\?(?:[^"'<>\s\\]*?(?:&|&amp;|\\u0026))?v=([A-Za-z0-9+/=_%-]+)""")

    private fun liteMedia(html: String): List<String> = bunnyRegex.findAll(html.replace("\\/", "/"))
        .map { decodeServerPayload(it.groupValues[1]).trim() }
        .filter { it.startsWith("http") && it.contains(".m3u8", true) }
        // token bisa beda untuk video yang sama
        .distinctBy { it.substringBefore('?') }
        .toList()

    // simpan cookie baru dari server, agar sesi tidak basi setelah permintaan pertama
    private fun saveCookies(cookies: List<String>) {
        if (cookies.isEmpty()) return
        runCatching {
            val manager = CookieManager.getInstance()
            cookies.forEach { manager.setCookie(watchBaseUrl, it) }
            manager.flush()
        }
    }

    private fun jsVar(html: String, name: String) =
        Regex("""var\s+$name\s*=\s*["']([^"']*)["']""").find(html)?.groupValues?.get(1).orEmpty()

    // Sama seperti muatEpisode() di situs: episode didaftarkan dulu, baru halamannya berisi video
    private suspend fun openEpisode(liteUrl: String, html: String): Boolean {
        val token = jsVar(html, "token")
        val id = jsVar(html, "mId")
        if (token.isBlank() || id.isBlank()) return false
        val episode = liteUrl.trimEnd('/').substringAfterLast('/')
        val res = app.post(
            "$watchBaseUrl/myapi/episode_detail.php",
            headers = loginHeaders() + mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to watchBaseUrl
            ),
            referer = liteUrl,
            data = mapOf("token" to token, "id" to id, "episode" to episode)
        )
        saveCookies(res.headers.values("Set-Cookie"))
        val json = runCatching { JSONObject(res.text.trim()) }.getOrNull()
        Log.d(
            "Drakorid",
            "episode_detail id $id ep $episode: HTTP ${res.code}, status ${json?.optString("status")}, " +
                    "pesan '${json?.optString("error_msg")}'"
        )
        return json?.optInt("status") == 1
    }

    // catat alasan halaman tidak berisi video (tanpa token dan cookie)
    private suspend fun diagnoseLite(liteUrl: String, html: String) {
        try {
            val res = app.get("$watchBaseUrl/me.php", headers = loginHeaders(), referer = liteUrl)
            val me = runCatching { JSONObject(res.text.trim()) }.getOrNull()
            Log.d("Drakorid", "diag me.php: status ${me?.optString("status")}, pesan '${me?.optString("error_msg")}'")

            val document = Jsoup.parse(html)
            val frames = document.select("iframe[src]").map { it.attr("src").substringBefore('?') }.distinct()
            Log.d(
                "Drakorid",
                "diag halaman: panjang ${html.length}, judul '${document.title()}', " +
                        "kotak video ${document.select("[id^=vidio]").size}, iframe $frames"
            )
            document.select("script, style, nav, aside, header, .appHeader").remove()
            val text = (document.selectFirst("#appCapsule") ?: document.body()).text()
            // logcat memotong baris panjang
            text.take(1800).chunked(600).forEach { Log.d("Drakorid", "diag teks: $it") }
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException) throw e
            Log.e("Drakorid", "diag gagal: ${e.message}")
        }
    }

    private suspend fun loadLite(pageUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
        // hanya halaman yang judulnya ada di server lite
        val existing = mutableListOf<String>()
        for (liteUrl in liteUrls(pageUrl)) {
            try {
                var res = app.get(liteUrl, headers = loginHeaders(), referer = "$watchBaseUrl/")
                saveCookies(res.headers.values("Set-Cookie"))
                if (jsVar(res.text, "mId").isBlank() && liteMedia(res.text).isEmpty()) {
                    Log.d("Drakorid", "lite $liteUrl: judul tidak ada di server lite")
                    continue
                }
                existing.add(liteUrl)
                var media = liteMedia(res.text)
                if (media.isEmpty() && openEpisode(liteUrl, res.text)) {
                    // situs menunggu sebentar sebelum pindah halaman
                    delay(1_000L)
                    res = app.get(liteUrl, headers = loginHeaders(), referer = liteUrl)
                    saveCookies(res.headers.values("Set-Cookie"))
                    media = liteMedia(res.text)
                }
                Log.d(
                    "Drakorid",
                    "lite $liteUrl: HTTP ${res.code}, cookie ${loginHeaders().containsKey("Cookie")}, video ${media.size}"
                )
                if (media.isNotEmpty()) {
                    media.forEach { emitLite(it, callback) }
                    return true
                }
                diagnoseLite(liteUrl, res.text)
            } catch (e: Exception) {
                if (e is java.util.concurrent.CancellationException) throw e
                Log.e("Drakorid", "lite $liteUrl gagal: ${e.message}")
            }
        }
        // cadangan: buka di WebView agar JavaScript dan cookie situs berjalan
        return existing.any { loadLiteWebView(it, callback) }
    }

    private suspend fun loadLiteWebView(liteUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
        var found = emptyList<String>()
        // skrip hanya dijalankan saat ada permintaan baru, jadi timer memancing permintaan tiap detik
        val script = """
            (function() {
                if (!document.documentElement) return '';
                if (!window.csLite) {
                    var ready = 0;
                    window.csLite = setInterval(function() {
                        if (document.documentElement && document.documentElement.innerHTML.indexOf('bunny.php?') >= 0) ready++;
                        new Image().src = (ready > 2 ? '/cs-selesai?' : '/cs-tunggu?') + Date.now();
                    }, 1000);
                }
                return document.documentElement.outerHTML;
            })()
        """.trimIndent()
        return try {
            val request = WebViewResolver(
                interceptUrl = Regex("""/cs-selesai\?|\.m3u8"""),
                userAgent = LOGIN_USER_AGENT,
                useOkhttp = false,
                script = script,
                scriptCallback = { result ->
                    val media = liteMedia(result)
                    if (media.size > found.size) found = media
                },
                timeout = 25_000L
            ).resolveUsingWebView(url = liteUrl, referer = "$watchBaseUrl/").first

            // bila daftar tidak terbaca, pakai video yang diminta pemutar
            val media = found.ifEmpty {
                listOfNotNull(request?.url?.toString()?.takeIf { it.contains(".m3u8", true) })
            }
            Log.d("Drakorid", "lite WebView $liteUrl: video ${media.size}")
            media.forEach { emitLite(it, callback) }
            media.isNotEmpty()
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException) throw e
            Log.e("Drakorid", "lite WebView $liteUrl gagal: ${e.message}")
            false
        }
    }

    private suspend fun emitLite(mediaUrl: String, callback: (ExtractorLink) -> Unit) {
        // 360p dan 480p punya folder sendiri, "files" adalah 720p
        val quality = Regex("""/(\d{3,4})p/""").find(mediaUrl)?.groupValues?.get(1)?.toIntOrNull()
            ?: if (mediaUrl.contains("/files/")) 720 else Qualities.Unknown.value
        val label = if (quality == Qualities.Unknown.value) "Lite" else "Lite ${quality}p"
        callback.invoke(
            newExtractorLink(name, "$name $label", mediaUrl, ExtractorLinkType.M3U8) {
                this.quality = quality
                this.referer = "$watchBaseUrl/"
                this.headers = mapOf(
                    "Referer" to "$watchBaseUrl/",
                    "Origin" to watchBaseUrl,
                    "User-Agent" to LOGIN_USER_AGENT
                )
            }
        )
    }

    private val mediaRegex = Regex("""\.(m3u8|mp4)(\?[^#]*)?$""", RegexOption.IGNORE_CASE)

    private fun originOf(url: String) = originFromUrl(url) ?: mainUrl

    private suspend fun emitPlayer(
        mediaUrl: String,
        headers: Map<String, String>,
        callback: (ExtractorLink) -> Unit
    ) {
        val host = runCatching { URI(headers["Referer"].orEmpty()).host }.getOrNull() ?: name
        val type = if (mediaUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
        val quality = getQualityFromName(mediaUrl)
        callback.invoke(
            newExtractorLink(name, "$name $host", mediaUrl, type) {
                this.quality = quality
                this.referer = headers["Referer"].orEmpty()
                this.headers = headers
            }
        )
    }

    // Cara cepat: baca HTML/JavaScript pemutar (termasuk yang di-pack dan iframe bersarang)
    private suspend fun extractPlayerPage(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        depth: Int
    ): Boolean {
        val res = app.get(url, headers = baseHeaders, referer = referer)
        val document = res.document
        val html = res.text
        // Abyss: video terenkripsi, dan bila dibuka langsung dialihkan ke video umpan
        if (html.contains("abyssplayer", true)) {
            Log.d("Drakorid", "lewati pemutar Abyss: $url")
            return false
        }
        if (document.title().contains("Byse", true)) {
            extractByse(res.url, referer, subtitleCallback, callback)
            return true
        }
        val unpacked = runCatching { getAndUnpack(html) }.getOrDefault("")
        val media = Regex("""(?:file|src|source|hls\d?)["']?\s*[:=]\s*["']([^"']+?\.(?:m3u8|mp4)[^"']*)["']""")
            .findAll((html + "\n" + unpacked).replace("\\/", "/"))
            .map { fixUrl(it.groupValues[1], res.url) }
            .filter { it.startsWith("http") }
            .distinct()
            .toList()
        val frames = document.select("iframe[src]")
            .map { fixUrl(it.attr("src"), res.url) }
            .filter { it.startsWith("http") }

        // catatan diagnosis bila format pemutar belum dikenal
        Log.d(
            "Drakorid",
            "pemutar $url: HTTP ${res.code}, ${html.length} huruf, judul '${document.title()}', " +
                    "video ${media.size}, iframe $frames, skrip ${document.select("script[src]").map { it.attr("src") }}"
        )

        val headers = mapOf(
            "Referer" to "${originOf(res.url)}/",
            "Origin" to originOf(res.url),
            "User-Agent" to baseHeaders.getValue("User-Agent")
        )
        media.forEach { emitPlayer(it, headers, callback) }
        if (media.isEmpty() && depth < 2) {
            frames.take(3).forEach { frame ->
                loadExtractor(frame, res.url, subtitleCallback, callback)
                extractPlayerPage(frame, res.url, subtitleCallback, callback, depth + 1)
            }
        }
        return true
    }

    // Domain Byse sering berganti, jadi extractor bawaan dipakai dengan domain halaman ini
    private suspend fun extractByse(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val origin = originOf(url)
        val code = Regex("""/(?:e|d|f)/([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1) ?: return
        try {
            val byse = object : ByseSX() {
                override val mainUrl = origin
            }
            byse.getUrl("$origin/e/$code", referer, subtitleCallback, callback)
        } catch (e: Throwable) {
            // Throwable: extractor ini bisa tidak ada di aplikasi versi lama/fork
            if (e is java.util.concurrent.CancellationException) throw e
            Log.e("Drakorid", "Byse gagal: $e")
        }
    }

    // Cadangan: jalankan pemutar di WebView dan tangkap permintaan videonya
    private suspend fun loadPlayersWithWebView(
        players: Map<String, String>,
        callback: (ExtractorLink) -> Unit
    ) {
        // timer dipasang di halaman, karena skrip ini hanya dipanggil saat ada permintaan baru
        val pressPlay = """
            (function() {
                if (window.csTimer) return;
                var tries = 0;
                window.csTimer = setInterval(function() {
                    var v = document.querySelector('video');
                    if (v) { v.muted = true; if (v.paused) { var p = v.play(); if (p) p.catch(function(){}); } }
                    if (tries < 6 && (!v || v.readyState == 0)) {
                        tries++;
                        var b = document.querySelector('.jw-icon-display, .vjs-big-play-button, .plyr__control--overlaid, [aria-label*="lay"], [class*="play"], #vplayer')
                            || document.elementFromPoint(window.innerWidth / 2, window.innerHeight / 2);
                        if (b) b.dispatchEvent(new MouseEvent('click', {bubbles: true}));
                    }
                }, 1500);
            })()
        """.trimIndent()

        for ((player, page) in players) {
            try {
                Log.d("Drakorid", "WebView: $player")
                val request = WebViewResolver(
                    interceptUrl = mediaRegex,
                    userAgent = null,
                    useOkhttp = false,
                    script = pressPlay,
                    timeout = 25_000L
                ).resolveUsingWebView(url = player, referer = "${originOf(page)}/").first

                if (request == null) {
                    Log.e("Drakorid", "WebView: tidak ada video dari $player")
                    continue
                }
                val headers = mutableMapOf(
                    "Referer" to (request.header("Referer") ?: "${originOf(player)}/"),
                    "User-Agent" to (request.header("User-Agent")
                        ?: WebViewResolver.webViewUserAgent
                        ?: baseHeaders.getValue("User-Agent"))
                )
                request.header("Origin")?.let { headers["Origin"] = it }
                Log.d("Drakorid", "WebView: video ${request.url}")
                emitPlayer(request.url.toString(), headers, callback)
            } catch (e: Exception) {
                if (e is java.util.concurrent.CancellationException) throw e
                Log.e("Drakorid", "WebView $player gagal: ${e.message}")
            }
        }
    }

    private suspend fun searchSeriesPost(seriesSlug: String, title: String): String? {
        val query = URLEncoder.encode(title.replace(Regex("""\s*\(\d{4}\).*$"""), "").replace(Regex("""\s+\d+$"""), ""), "UTF-8")
        return app.get("$mainUrl/?s=$query", headers = baseHeaders, referer = mainUrl)
            .document
            .findSeriesPost(seriesSlug)
    }

    // Judul film di daftar series ("...-2-2026") beda tulisan dengan halamannya ("...-s2-2026")
    private fun Document.findSeriesPost(seriesSlug: String): String? {
        fun norm(slug: String) = slug.lowercase()
            .replace(Regex("""-episode-.*$"""), "")
            .replace(Regex("""-(season-|s)(?=\d)"""), "-")
        val wanted = norm(seriesSlug)
        return select("a[href]")
            .map { fixUrl(it.attr("abs:href").ifBlank { it.attr("href") }) }
            .firstOrNull {
                it.startsWith(mainUrl) && !it.contains("/series/") &&
                        norm(it.trimEnd('/').substringAfterLast('/')) == wanted
            }
    }

    // Pemutar dan pilihan server (option berisi iframe base64), host apa pun
    private fun Document.playerEmbeds(pageUrl: String): Set<String> {
        val sources = select("#pembed iframe, .player-embed iframe, .video-content iframe")
            .map { it.attr("src").ifBlank { it.attr("data-src") } }
            .toMutableList()
        select("select.mirror option[value], ul.mirror [data-em]").forEach { option ->
            val raw = option.attr("value").ifBlank { option.attr("data-em") }
            if (raw.isBlank()) return@forEach
            val decoded = decodeServerPayload(raw)
            if (decoded.startsWith("http")) {
                sources.add(decoded)
            } else {
                Jsoup.parse(decoded).select("iframe[src], source[src]").forEach { sources.add(it.attr("src")) }
            }
        }
        return sources.filter { it.isNotBlank() }
            .map { fixUrl(it, pageUrl) }
            .filter { it.startsWith("http") }
            .toSet()
    }
    private fun Document.extractSearchResults(allowEpisodeCards: Boolean = true): List<SearchResponse> {
        return collectSearchResults(allowEpisodeCards = allowEpisodeCards)
    }
    private fun Document.collectSearchResults(allowEpisodeCards: Boolean): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        val seen = linkedSetOf<String>()
        val selector = if (allowEpisodeCards) {
            "article, div.bs, div.listupd .bs, div.item, div.card, .swiper-slide, .listupd a[href], .excstf a[href], a[href*='/series/'], a[href*='/movie/'], a[href*='episode']"
        } else {
            "article, div.bs, div.listupd .bs, div.item, div.card, .swiper-slide, .listupd a[href], .excstf a[href], a[href*='/series/'], a[href*='/movie/']"
        }
        val cards = select(".listupd article, .listupd .bs")
        (if (cards.isNotEmpty()) cards else select(selector)).forEach { element ->
            val response = element.toSearchResult(allowEpisodeCards) ?: return@forEach
            if (seen.add(response.url)) results.add(response)
        }
        return results
    }
    private fun Element.toSearchResult(allowEpisodeCards: Boolean): SearchResponse? {
        val linkEl = when {
            tagName().equals("a", true) -> this
            allowEpisodeCards -> selectFirst("a[href*='/series/'], a[href*='/movie/'], a[href*='episode'], a[href]")
            else -> selectFirst("a[href*='/series/'], a[href*='/movie/'], a[href]")
        } ?: return null
        val href = fixUrl(linkEl.attr("abs:href").ifBlank { linkEl.attr("href") })
        if (!href.startsWith(mainUrl)) return null
        if (href == mainUrl || href.contains("/genres/", true) || href.contains("/tag/", true) || href.contains("/category/", true)) return null
        if (!allowEpisodeCards && href.contains("episode", true)) return null
        val rawTitle = selectFirst("h2, h3, h4, h5, .tt, .name, .entry-title, .post-title")?.text() ?: linkEl.attr("title").ifBlank { linkEl.text() }
        val title = rawTitle.cleanTitle().takeIf { it.isNotBlank() } ?: return null
        if (title.length < 3 || title.equals("Search", true) || title.equals("Home", true)) return null
        val poster = extractImageUrl()
        val isMovie = href.contains("/movie/", true) || text().contains("Movie", true)
        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) { this.posterUrl = poster }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.AsianDrama) { this.posterUrl = poster }
        }
    }
    private fun buildPageUrl(path: String, page: Int): String {
        val clean = path.trim().trim('/')
        val base = when {
            clean.isBlank() -> mainUrl
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
            else -> "$mainUrl/$clean"
        }
        if (page <= 1) return base
        return if (base.contains("?")) {
            base.replaceBefore("?", base.substringBefore("?").trimEnd('/') + "/page/$page")
        } else {
            "${base.trimEnd('/')}/page/$page/"
        }
    }
    private fun resolveEpisodeData(data: String): String? {
        val clean = data.trim()
        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) return clean
        return runCatching {
            val json = JSONObject(clean)
            val url = json.optString("url").takeIf { it.isNotBlank() }
            if (url != null) return@runCatching fixUrl(url)
            val slug = json.optString("slug")
            val episode = json.optInt("episode", 0)
            when {
                slug.startsWith("http", true) -> slug
                slug.isNotBlank() && episode > 0 -> "$mainUrl/${slug.trim('/')}-episode-$episode/"
                slug.isNotBlank() -> "$mainUrl/${slug.trim('/')}/"
                else -> null
            }
        }.getOrNull()
    }
    private suspend fun extractSeekPlayer(
        iframeSrc: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val id = iframeSrc.substringAfter("#", "").substringBefore("?").trim()
        if (id.isBlank()) return false
        val host = runCatching { URI(iframeSrc).host }.getOrNull() ?: return false
        if (resolveSeekPlayer(host, id.substringBefore("&"), iframeSrc, callback)) return true
        val endpoints = listOf(
            "https://$host/api/v1/video?id=$id&w=421&h=935&r=${URI(mainUrl).host}",
            "https://$host/api/v1/video?id=$id&w=1920&h=1080&r=${URI(mainUrl).host}",
            "https://$host/api/v1/info?id=$id"
        )
        endpoints.forEach { apiUrl ->
            val decrypted = runCatching {
                val hexResponse = app.get(apiUrl, referer = iframeSrc, headers = baseHeaders).text.trim()
                if (!hexResponse.matches(Regex("^[0-9a-fA-F]+$"))) return@runCatching null
                decryptSeekPlayerHex(hexResponse)
            }.getOrNull() ?: return@forEach
            val normalized = decrypted.replace("\\/", "/")
            val mediaUrl = runCatching {
                val json = JSONObject(normalized)
                listOf(
                    json.optString("source"),
                    json.optString("cf")
                ).firstOrNull { it.contains(".m3u8", true) || it.contains(".mp4", true) }
            }.getOrNull()
                ?: Regex("""https?://[^\"'\s<>]+?(?:\.m3u8|\.mp4)[^\"'\s<>]*""")
                    .find(normalized)
                    ?.value
            if (!mediaUrl.isNullOrBlank()) {
                emitDirect(mediaUrl, iframeSrc, callback)
                return true
            }
        }
        return false
    }
    private suspend fun resolveSeekPlayer(
        host: String,
        id: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val res = app.get(
                "https://$host/api/public/resolve?file1=$id&host=$host",
                headers = baseHeaders,
                referer = referer
            )
            val text = res.text.replace("\\/", "/").replace("\\u0026", "&")
            Log.d("Drakorid", "seekplayer $id: HTTP ${res.code}, ${text.take(900)}")
            val media = Regex("""https?://[^"'\s<>]+?\.(?:m3u8|mp4)[^"'\s<>]*""")
                .findAll(text).map { it.value }.distinct().toList()
            media.forEach {
                emitPlayer(it, mapOf("Referer" to "https://$host/", "User-Agent" to baseHeaders.getValue("User-Agent")), callback)
            }
            media.isNotEmpty()
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException) throw e
            Log.e("Drakorid", "seekplayer gagal: ${e.message}")
            false
        }
    }

    private suspend fun extractBunnyPlayer(
        playerUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rawVideo = playerUrl.substringAfter("v=", "").substringBefore("&").takeIf { it.isNotBlank() } ?: return false
        val decoded = decodeServerPayload(rawVideo).replace("\\/", "/")
        val mediaUrl = decoded.takeIf { it.startsWith("http") && (it.contains(".m3u8", true) || it.contains(".mp4", true)) }
            ?: extractUrls(decoded, playerUrl).firstOrNull { it.contains(".m3u8", true) || it.contains(".mp4", true) }
            ?: return false
        emitDirect(mediaUrl, "$referer/", callback)
        return true
    }
    private fun decryptSeekPlayerHex(hex: String): String {
        val secretKey = "kiemtienmua911ca".toByteArray(Charsets.UTF_8)
        val ivBytes = "1234567890oiuytr".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secretKey, "AES"), IvParameterSpec(ivBytes))
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return String(cipher.doFinal(bytes), Charsets.UTF_8)
    }
    private suspend fun emitDirect(
        mediaUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val fixedUrl = mediaUrl.replace("\\/", "/")
        val type = if (fixedUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
        val quality = getQualityFromName(fixedUrl).let {
            if (it == Qualities.Unknown.value) inferQuality(fixedUrl) else it
        }
        val cleanReferer = referer.trimEnd('/') + "/"
        val origin = if (fixedUrl.contains("hls.drakor.cc", true)) {
            watchBaseUrl
        } else {
            mainUrl
        }
        callback.invoke(
            newExtractorLink(
                source = name,
                name = "$name ${qualityLabel(quality)}",
                url = fixedUrl,
                type = type
            ) {
                this.quality = quality
                this.referer = cleanReferer
                this.headers = mapOf(
                    "Referer" to cleanReferer,
                    "Origin" to origin,
                    "User-Agent" to (baseHeaders["User-Agent"] ?: "Mozilla/5.0")
                )
            }
        )
    }
    private fun decodeServerPayload(raw: String): String {
        val decodedUrl = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        val candidates = listOf(raw, decodedUrl, decodedUrl.substringAfter("base64,", decodedUrl))
        candidates.forEach { candidate ->
            val clean = candidate.trim().trim('\'', '"')
            if (clean.length < 8 || !clean.matches(Regex("^[A-Za-z0-9+/=_-]+$"))) return@forEach
            listOf(Base64.DEFAULT, Base64.URL_SAFE or Base64.NO_WRAP).forEach { flag ->
                val decoded = runCatching { String(Base64.decode(clean, flag), Charsets.UTF_8) }.getOrNull()
                if (!decoded.isNullOrBlank() && (decoded.contains("http") || decoded.contains("<iframe", true))) {
                    return decoded
                }
            }
        }
        return decodedUrl
    }
    private fun String.isPlayableCandidate(): Boolean {
        return contains("/watch-lite/", true) ||
            contains("/player/bunny.php", true) ||
            contains("seekplayer.vip", true) ||
            contains("abyssplayer.com", true) ||
            contains("vidmoly", true) ||
            contains("dailymotion.com", true) ||
            contains("streamtape", true) ||
            contains("filemoon", true) ||
            contains("mp4upload", true) ||
            contains("hls.drakor.cc", true) ||
            contains(".m3u8", true) ||
            contains(".mp4", true)
    }
    private fun extractUrls(text: String, pageUrl: String): Set<String> {
        val normalized = text.replace("\\/", "/")
        val urls = linkedSetOf<String>()
        Regex("""https?://[^\"'\s<>]+""")
            .findAll(normalized)
            .forEach { urls.add(it.value.trim().trim('"', '\'', ',', ';', ')', ']')) }
        Regex("""(?:src|href)=[\"']([^\"']+)[\"']""", RegexOption.IGNORE_CASE)
            .findAll(normalized)
            .mapNotNull { it.groupValues.getOrNull(1) }
            .map { fixUrl(it, pageUrl) }
            .filter { it.startsWith("http") }
            .forEach { urls.add(it) }
        return urls
    }
    private fun Document.findWatchLiteUrl(pageUrl: String): String? {
        return select("a[href*='/watch-lite/'], iframe[src*='/watch-lite/'], a[href*='/nonton/']")
            .mapNotNull { element ->
                element.attr("abs:href")
                    .ifBlank { element.attr("abs:src") }
                    .ifBlank { element.attr("href") }
                    .ifBlank { element.attr("src") }
                    .takeIf { it.isNotBlank() }
                    ?.let { fixUrl(it, pageUrl).replace(mainUrl, watchBaseUrl) }
            }
            .firstOrNull { it.contains("/watch-lite/", true) }
            ?: buildWatchLiteUrl(pageUrl)
    }
    private fun buildWatchLiteUrl(url: String): String? {
        val slug = url.trimEnd('/')
            .substringAfterLast('/')
            .substringBefore('?')
            .takeIf { it.isNotBlank() && !it.contains("episode", true) && it != "series" && it != "movie" }
            ?: return null
        return "$watchBaseUrl/watch-lite/$slug/1"
    }
    private fun Document.extractDetailTitle(): String? {
        return selectFirst("h1, .entry-title, .post-title, meta[property=og:title]")
            ?.let { it.attr("content").ifBlank { it.text() } }
            ?.cleanTitle()
            ?.takeIf { it.isNotBlank() }
    }
    private fun Document.findSeriesUrl(): String? {
        return select("a[href*='/series/']")
            .mapNotNull { it.attr("abs:href").ifBlank { it.attr("href") }.takeIf { href -> href.isNotBlank() } }
            .map { fixUrl(it) }
            .firstOrNull { it.startsWith(mainUrl) && Regex("""/series/[^/?#]+/?$""").containsMatchIn(it) }
    }
    private fun Document.extractDetailTags(): List<String> {
        val selectors = listOf(
            ".genxed a[href*='/genres/']",
            ".mgen a[href*='/genres/']",
            ".genre a[href*='/genres/']",
            ".seriestucon a[href*='/genres/']",
            ".spe a[href*='/genres/']",
            "article .genxed a",
            "article .mgen a"
        )
        selectors.forEach { selector ->
            val tags = select(selector)
                .map { it.text().trim() }
                .filter { it.isNotBlank() }
                .distinct()
            if (tags.isNotEmpty()) return tags
        }
        return emptyList()
    }
    private fun Document.extractDetailPlot(): String? {
        select("h2, h3, h4").firstOrNull { it.text().contains("Synopsis", true) }?.let { heading ->
            val parts = mutableListOf<String>()
            var cursor = heading.nextElementSibling()
            while (cursor != null) {
                val tag = cursor.tagName().lowercase()
                val text = cursor.text().trim()
                if (tag.matches(Regex("h[1-6]")) || text.equals("History", true) || text.startsWith("Watch ", true)) break
                val texts = cursor.select("p")
                    .map { it.text().trim() }
                    .ifEmpty { listOf(text) }
                texts.filter { it.isUsefulPlotText() }.forEach { parts.add(it) }
                if (parts.joinToString(" ").length > 900) break
                cursor = cursor.nextElementSibling()
            }
            parts.joinToString("\n")
                .trim()
                .takeIf { it.isUsefulPlotText() }
                ?.let { return it }
        }
        return select(".synopsis p, [itemprop=description], .desc p")
            .map { it.text().trim() }
            .firstOrNull { it.isUsefulPlotText() }
    }
    private fun Document.extractCastNames(): List<String> {
        val detailText = select(".spe, .seriestucon, .info, .entry-content, article")
            .joinToString(" ") { it.text() }
            .replace(Regex("""\s+"""), " ")
        val castText = Regex(
            """(?i)\bCasts?\s*:\s*(.+?)(?:\s+Posted by:|\s+Released on:|\s+Updated on:|\s+Genres?:|\s+Synopsis\b|$)"""
        ).find(detailText)?.groupValues?.getOrNull(1)
        return castText
            ?.split(",")
            ?.map { it.cleanTitle().trim() }
            ?.map { it.replace(Regex("""\s+"""), " ") }
            ?.filter { it.isNotBlank() && !it.contains(":") && it.length <= 60 }
            ?.distinct()
            .orEmpty()
    }
    private fun String.isUsefulPlotText(): Boolean {
        val clean = trim()
        if (clean.length < 20) return false
        val lower = clean.lowercase()
        return !lower.startsWith("watch streaming ") &&
            !lower.startsWith("watch full episodes ") &&
            !lower.startsWith("download ") &&
            !lower.contains("don't forget to watch") &&
            !lower.contains("don't forget to click") &&
            !lower.contains("save internet quota") &&
            !lower.contains("hardsub softsub")
    }
    private fun Document.extractPosterUrl(): String? {
        val selectors = listOf(
            "meta[property=og:image]",
            "meta[name=twitter:image]",
            ".thumb img",
            ".poster img",
            ".entry-content img",
            "article img",
            "img[src*='wp-content']",
            "img[data-src*='wp-content']",
            "img[data-lazy-src*='wp-content']"
        )
        selectors.forEach { selector ->
            selectFirst(selector)?.extractImageUrl()?.let { return it }
        }
        return null
    }
    private fun Element.extractImageUrl(): String? {
        extractOwnImageUrl()?.let { return it }
        select("img, meta[property=og:image], meta[name=twitter:image]")
            .asSequence()
            .mapNotNull { it.extractOwnImageUrl() }
            .firstOrNull()
            ?.let { return it }
        return null
    }
    private fun Element.extractOwnImageUrl(): String? {
        val attrs = listOf(
            "content",
            "abs:src",
            "src",
            "abs:data-src",
            "data-src",
            "abs:data-lazy-src",
            "data-lazy-src",
            "abs:data-original",
            "data-original"
        )
        attrs.forEach { attrName ->
            val value = attr(attrName).trim()
            if (value.isNotBlank()) normalizeImageUrl(value)?.let { return it }
        }
        listOf(attr("srcset"), attr("data-srcset")).forEach { srcset ->
            srcset.split(",")
                .map { it.trim().substringBefore(" ").trim() }
                .firstOrNull { it.isNotBlank() }
                ?.let { normalizeImageUrl(it) }
                ?.let { return it }
        }
        return null
    }
    private fun normalizeImageUrl(url: String): String? {
        val clean = url.trim().trim('"', '\'', ' ')
        if (clean.isBlank() || clean.startsWith("data:", true) || clean.contains("placeholder", true)) return null
        val fixed = fixUrl(clean).replace("\\/", "/")
        val wpProxy = Regex("""https?://i\d+\.wp\.com/(drakorid\.(?:cam|co)/.+)""", RegexOption.IGNORE_CASE)
            .find(fixed)
            ?.groupValues
            ?.getOrNull(1)
            ?.substringBefore("?")
        return if (!wpProxy.isNullOrBlank()) "https://$wpProxy" else fixed
    }
    private fun fixUrl(url: String, referer: String = mainUrl): String {
        val clean = url.trim()
        return when {
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
            clean.startsWith("/") -> "${originFromUrl(referer) ?: mainUrl}$clean"
            clean.isBlank() -> clean
            else -> referer.substringBeforeLast("/") + "/" + clean
        }
    }
    private fun originFromUrl(url: String): String? {
        return runCatching {
            val uri = URI(url)
            "${uri.scheme}://${uri.host}"
        }.getOrNull()
    }
    private fun extractEpisodeNumber(href: String, text: String): Int? {
        return Regex("episode[-\\s]*(\\d+)", RegexOption.IGNORE_CASE).find(href)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("(?:Eps|Episode|Ep)\\s*(\\d+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
    private fun inferQuality(url: String): Int {
        return when {
            url.contains("1080", true) -> Qualities.P1080.value
            url.contains("720", true) -> Qualities.P720.value
            url.contains("480", true) -> Qualities.P480.value
            url.contains("360", true) -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }
    private fun qualityLabel(quality: Int): String {
        return if (quality == Qualities.Unknown.value) "Auto" else "${quality}p"
    }
    private fun String.cleanTitle(): String {
        return replace(Regex("""\s+"""), " ")
            .replace(Regex("""(?i)\s+[-–]\s+drakor\.id.*$"""), "")
            .replace(Regex("""(?i)^Nonton\s+"""), "")
            .trim()
    }
}
