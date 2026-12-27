package com.sad25kag.idlix

import com.lagradost.api.Log
import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTMDbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchQuality
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDate
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.base64Decode
import com.lagradost.cloudstream3.getQualityFromString
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.toNewSearchResponseList
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.M3u8Helper.Companion.generateM3u8
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.Normalizer

class IdlixProvider : MainAPI() {
    override var mainUrl = base64Decode("aHR0cHM6Ly96Mi5pZGxpeGt1LmNvbQ==")
    override var name = "Idlix [Backup]"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama
    )

    override val mainPage = mainPageOf(
        "$mainUrl/api/movies?page=%d&limit=36&sort=createdAt" to "Film Terbaru",
        "$mainUrl/api/series?page=%d&limit=36&sort=createdAt" to "Serial TV Terbaru",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest" to "Update Terbaru",
        "$mainUrl/api/browse?page=%d&limit=36&sort=popular" to "Populer",
        "$mainUrl/api/browse?page=%d&limit=36&sort=rating" to "Papan Peringkat",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=action" to "Action",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=adventure" to "Adventure",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=animation" to "Animation",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=comedy" to "Comedy",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=crime" to "Crime",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=documentary" to "Documentary",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=drama" to "Drama",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=family" to "Family",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=fantasy" to "Fantasy",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=history" to "History",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=horror" to "Horror",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=kids" to "Kids",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=music" to "Music",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=mystery" to "Mystery",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=reality" to "Reality",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=romance" to "Romance",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=science-fiction" to "Science Fiction",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=soap" to "Soap",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=talk" to "Talk",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=thriller" to "Thriller",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=tv-movie" to "TV Movie",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=war" to "War",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&genre=western" to "Western",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2026" to "2026",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2025" to "2025",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2024" to "2024",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2023" to "2023",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2022" to "2022",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2021" to "2021",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&year=2020" to "2020",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&network=netflix" to "Netflix",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&network=hbo" to "HBO",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&network=prime-video" to "Prime Video",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&network=disney-plus" to "Disney+",
        "$mainUrl/api/browse?page=%d&limit=36&sort=latest&network=apple-tv-plus" to "Apple TV+",
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = if (request.data.contains("%d")) request.data.format(page) else request.data
        val res = app.get(url, timeout = 10000L).parsedSafe<ApiResponse>() ?: return newHomePageResponse(request.name, emptyList())
        val home = res.data.map { item ->
            val title = item.title ?: "UnKnown"
            val poster = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
            if (item.contentType == "movie") {
                val movieurl = "$mainUrl/api/movies/${item.slug}"
                newMovieSearchResponse(title, movieurl, TvType.Movie) {
                    this.posterUrl = poster
                    this.year = item.releaseDate?.substringBefore("-")?.toIntOrNull()
                    this.quality = getSearchQuality(item.quality)
                    this.score = Score.from10(item.voteAverage)
                }
            } else {
                val seriesurl = "$mainUrl/api/series/${item.slug}"
                newTvSeriesSearchResponse(title, seriesurl, TvType.TvSeries) {
                    this.posterUrl = poster
                    this.year = item.releaseDate?.substringBefore("-")?.toIntOrNull()
                    this.score = Score.from10(item.voteAverage)
                    this.quality = getSearchQuality(item.quality)
                }
            }
        }

        return newHomePageResponse(request.name, home)
    }

    override suspend fun quickSearch(query: String): List<SearchResponse>? = search(query,1)?.items

    override suspend fun search(query: String, page: Int): SearchResponseList? {
        val url = "$mainUrl/api/search?q=$query&page=$page&limit=8"
        val res = app.get(url).parsedSafe<SearchApiResponse>() ?: return null
        val items = res.results
        val results = items.mapNotNull { item ->
            val title = item.title
            val poster = item.posterPath.let { "https://image.tmdb.org/t/p/w342$it" }
            val year = (item.releaseDate ?: item.firstAirDate)?.substringBefore("-")?.toIntOrNull()

            val link = when (item.contentType) {
                "movie" -> "$mainUrl/api/movies/${item.slug}"
                "tv_series", "series" -> "$mainUrl/api/series/${item.slug}"
                else -> return@mapNotNull null
            }

            val rating = item.voteAverage

            if (item.contentType == "movie") {
                newMovieSearchResponse(title, link, TvType.Movie) {
                    this.posterUrl = poster
                    this.year = year
                    this.quality = getQualityFromString(item.quality)
                    this.score = rating.let { Score.from10(it) }
                }
            } else {
                newTvSeriesSearchResponse(title, link, TvType.TvSeries) {
                    this.posterUrl = poster
                    this.year = year
                    this.score = rating.let { Score.from10(it) }
                }
            }
        }

        return results.toNewSearchResponseList()
    }

    override suspend fun load(url: String): LoadResponse {
        val detailApiUrl = url.toIdlixDetailApiUrl()
        val response = app.get(detailApiUrl, timeout = 10000L, referer = mainUrl)

        val data = response.parsedSafe<DetailResponse>()
            ?: throw ErrorLoadingException("Invalid JSON")

        val title = data.title ?: "Unknown"
        val poster = data.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }
        val backdrop = data.backdropPath?.let { "https://image.tmdb.org/t/p/original$it" }

        val year = (data.releaseDate ?: data.firstAirDate)
            ?.substringBefore("-")
            ?.toIntOrNull()

        val tags = data.genres?.mapNotNull { it.name } ?: emptyList()
        val logourl = data.logoPath?.let { "https://image.tmdb.org/t/p/original$it" }
        val actors = data.cast?.map {
            Actor(it.name ?: "", it.profilePath?.let { p -> "https://image.tmdb.org/t/p/w185$p" })
        } ?: emptyList()

        val trailer = data.trailerUrl
        val rating = data.voteAverage

        val relatedUrl = if (data.seasons != null) {
            "$mainUrl/api/series/${data.slug}/related"
        } else {
            "$mainUrl/api/movies/${data.slug}/related"
        }

        val weburl =if (data.seasons != null) {
            "$mainUrl/series/${data.slug}"
        } else {
            "$mainUrl/movie/${data.slug}"
        }

        val recommendations = try {
            app.get(relatedUrl, referer = mainUrl)
                .parsedSafe<ApiResponse>()?.data?.mapNotNull { item ->

                    val title = item.title ?: return@mapNotNull null
                    val poster = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }

                    val link = if (item.contentType == "movie") {
                        "$mainUrl/api/movies/${item.slug}"
                    } else {
                        "$mainUrl/api/series/${item.slug}"
                    }

                    if (item.contentType == "movie") {
                        newMovieSearchResponse(title, link, TvType.Movie) {
                            this.posterUrl = poster
                            this.year = (item.releaseDate ?: item.firstAirDate)
                                ?.substringBefore("-")
                                ?.toIntOrNull()
                        }
                    } else {
                        newTvSeriesSearchResponse(title, link, TvType.TvSeries) {
                            this.posterUrl = poster
                            this.year = (item.releaseDate ?: item.firstAirDate)
                                ?.substringBefore("-")
                                ?.toIntOrNull()
                        }
                    }

                } ?: emptyList()

        } catch (_: Exception) {
            emptyList()
        }

        return if (data.seasons != null) {
            val episodes = mutableListOf<Episode>()

            data.firstSeason?.episodes?.forEach { ep ->
                episodes.add(
                    newEpisode( LoadData(
                        id = ep.id ?: return@forEach,
                        type = "episode",
                        page = "$mainUrl/series/${data.slug}/season/${data.firstSeason.seasonNumber}/episode/${ep.episodeNumber}"
                    ).toJson()) {
                        this.name = ep.name
                        this.season = data.firstSeason.seasonNumber
                        this.episode = ep.episodeNumber
                        this.description = ep.overview
                        this.runTime = ep.runtime
                        this.score = Score.from10(ep.voteAverage?.toString())
                        addDate(ep.airDate)
                        this.posterUrl = ep.stillPath?.let { "https://image.tmdb.org/t/p/w300$it" }
                    }
                )
            }

            data.seasons.forEach { season ->
                val seasonNum = season.seasonNumber ?: return@forEach
                if (seasonNum == data.firstSeason?.seasonNumber) return@forEach
                val seasonUrl = "$mainUrl/api/series/${data.slug}/season/$seasonNum"

                val seasonData = try {
                    val res = app.get(seasonUrl, referer = mainUrl)
                    res.parsedSafe<SeasonWrapper>()?.season
                } catch (_: Exception) {
                    null
                }

                seasonData?.episodes?.forEach { ep ->
                    episodes.add(
                        newEpisode( LoadData(
                            id = ep.id ?: return@forEach,
                            type = "episode",
                            page = "$mainUrl/series/${data.slug}/season/$seasonNum/episode/${ep.episodeNumber}"
                        ).toJson()) {
                            this.name = ep.name
                            this.season = seasonNum
                            this.episode = ep.episodeNumber
                            this.description = ep.overview
                            this.runTime = ep.runtime
                            this.score = Score.from10(ep.voteAverage?.toString())
                            addDate(ep.airDate)
                            this.posterUrl = ep.stillPath?.let { "https://image.tmdb.org/t/p/w300$it" }
                        }
                    )
                }
            }

            newTvSeriesLoadResponse(title, weburl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.logoUrl = logourl
                this.year = year
                this.plot = data.overview
                this.tags = tags
                this.score = Score.from10(rating?.toString())
                addActors(actors)
                addTrailer(trailer)
                addTMDbId(data.tmdbId)
                addImdbId(data.imdbId)
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, weburl, TvType.Movie,  LoadData(
                id = data.id ?: "",
                type = "movie",
                page = weburl
            ).toJson()) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.logoUrl = logourl
                this.year = year
                this.plot = data.overview
                this.tags = tags
                this.score = Score.from10(rating?.toString())
                addActors(actors)
                addTrailer(trailer)
                addTMDbId(data.tmdbId)
                addImdbId(data.imdbId)
                this.recommendations = recommendations
            }
        }
    }


    private fun String.toIdlixDetailApiUrl(): String {
        val value = trim()
        if (value.isBlank()) return value
        if (value.contains("/api/movies/", true) || value.contains("/api/series/", true)) return value

        fun slugAfter(marker: String): String? = value
            .substringAfter(marker, "")
            .substringBefore("?")
            .substringBefore("#")
            .substringBefore("/")
            .takeIf { it.isNotBlank() }

        slugAfter("/movie/")?.let { return "$mainUrl/api/movies/$it" }
        slugAfter("/series/")?.let { return "$mainUrl/api/series/$it" }

        return value
    }

    private val tag = "IdlixBackup"
    private val primaryOrigin = "https://z4.idlixku.com"

    private fun String.originOf(): String =
        runCatching { java.net.URI(this).let { "${it.scheme}://${it.host}" } }
            .getOrDefault(mainUrl)

    /** Terima detik, milidetik, atau ISO-8601 -> milidetik */
    private fun Any?.toTimeMs(): Long? = when (this) {
        is Number -> toLong().let { if (it < 100_000_000_000L) it * 1000 else it }
        is String -> toLongOrNull()?.let { if (it < 100_000_000_000L) it * 1000 else it }
            ?: runCatching { java.time.Instant.parse(this).toEpochMilli() }.getOrNull()
        else -> null
    }

    private suspend fun postJson(
        url: String,
        body: Map<String, String>,
        headers: Map<String, String>,
        cookies: Map<String, String>,
    ) = app.post(
        url,
        headers = headers,
        cookies = cookies,
        requestBody = body.toJson().toRequestBody("application/json".toMediaType())
    )

    private fun logLong(label: String, text: String, maxParts: Int = 3) {
        text.chunked(3000).take(maxParts).forEachIndexed { i, part -> Log.d(tag, "$label[$i]: $part") }
    }

    private suspend fun emitStream(
        origin: String,
        redeemOrigin: String,
        iframe: Iframe,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        iframe.subtitles?.forEach { sub ->
            val path = sub.path?.takeIf { it.isNotBlank() } ?: return@forEach
            val full = if (path.startsWith("http")) path else redeemOrigin + path
            subtitleCallback(newSubtitleFile(sub.label ?: sub.lang ?: "Subtitle", full))
        }

        val streamUrl = iframe.url?.takeIf { it.isNotBlank() } ?: return false
        Log.d(tag, "streamUrl: $streamUrl")

        var found = false
        val cb: (ExtractorLink) -> Unit = { found = true; callback(it) }
        val host = streamUrl.originOf()
        val looksLikeHls = streamUrl.contains(".m3u8", true) || streamUrl.contains(".txt", true)

        // Halaman embed -> extractor
        if (!looksLikeHls) {
            runCatching {
                when {
                    host.contains("majorplay", true) ->
                        Majorplay().getUrl(streamUrl, "$origin/", subtitleCallback, cb)
                    host.contains("jeniusplay", true) ->
                        Jeniusplay().getUrl(streamUrl, "$origin/", subtitleCallback, cb)
                    else -> loadExtractor(streamUrl, "$origin/", subtitleCallback, cb)
                }
            }.onFailure { Log.e(tag, "extractor gagal: ${it.message}") }
        }

        // Playlist langsung -> coba beberapa referer
        if (!found) {
            for (ref in listOf("$redeemOrigin/", "$host/", "$origin/").distinct()) {
                val h = mapOf("Referer" to ref, "Origin" to ref.trimEnd('/'))
                runCatching {
                    generateM3u8(name, streamUrl, ref, headers = h).forEach(cb)
                }.onFailure { Log.e(tag, "m3u8 ($ref) gagal: ${it.message}") }
                if (found) break
            }
        }

        // Fallback terakhir
        if (!found) {
            callback(
                newExtractorLink(name, name, streamUrl, ExtractorLinkType.M3U8) {
                    this.referer = "$host/"
                    this.headers = mapOf("Referer" to "$host/", "Origin" to host)
                }
            )
            found = true
        }
        return found
    }

    private val flowOk = 1
    private val flowFail = 0
    private val flowVerify = 2

    private val playScript = """
        (function () {
            try {
                setInterval(function () {
                    try {
                        var sels = ['button[aria-label*="play" i]', '.vjs-big-play-button', '.play-button', 'button[class*="play"]'];
                        sels.forEach(function (q) { var e = document.querySelector(q); if (e) { e.click(); } });
                        var v = document.querySelector('video');
                        if (v && v.paused) { var pr = v.play(); if (pr && pr.catch) { pr.catch(function () {}); } }
                        var btns = document.querySelectorAll('button, a, div[role="button"]');
                        for (var i = 0; i < btns.length; i++) {
                            var t = (btns[i].textContent || '').trim();
                            if (/^(skip|lewati|tutup|close)/i.test(t)) { btns[i].click(); }
                        }
                    } catch (e) {}
                }, 1500);
            } catch (e) {}
        })();
    """.trimIndent()

    private suspend fun tryFlow(
        origin: String,
        parsed: LoadData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Int {
        val headers = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin,
            "Accept" to "application/json, text/plain, */*",
            "Content-Type" to "application/json"
        )

        // 1) play-info
        val t0 = System.currentTimeMillis()
        val playResp = app.get(
            "$origin/api/watch/play-info/${parsed.type}/${parsed.id}",
            headers = headers, referer = "$origin/"
        )
        Log.d(tag, "[$origin] play-info ${playResp.code}")
        logLong("play-info", playResp.text, 1)
        var cookies = playResp.cookies
        val playInfo = playResp.parsedSafe<Res>()
        val gateToken = playInfo?.gateToken?.takeIf { it.isNotBlank() } ?: return flowFail

        val claimHint = (tryParseJson<Map<String, Any?>>(playResp.text) ?: emptyMap())
            .entries.firstOrNull { it.key.contains("claim", true) && it.value is String }
            ?.value as? String
        val candidates = (listOfNotNull(claimHint) +
                listOf("/api/watch/session/claim", "/api/watch/claim"))
            .map { it.trimEnd('/') }
            .distinct()

        // 2) tunggu sampai unlock
        val now = playInfo?.serverNow.toTimeMs()
        val unlock = playInfo?.unlockAt.toTimeMs()
        val waitMs = if (now != null && unlock != null) (unlock - now).coerceIn(0, 60_000) else 0L
        val remaining = (waitMs + 500 - (System.currentTimeMillis() - t0)).coerceAtLeast(0)
        Log.d(tag, "wait ${remaining}ms")
        delay(remaining)

        // 3) claim
        var claim: RedeemRes? = null
        var direct: Iframe? = null
        var verification = false
        outer@ for (path in candidates) {
            val url = if (path.startsWith("http")) path else origin + path
            val r = postJson(url, mapOf("gateToken" to gateToken), headers, cookies)
            Log.d(tag, "claim $path ${r.code}: ${r.text.take(500)}")
            cookies = cookies + r.cookies
            if (r.code == 404) continue
            if (r.code == 403 && r.text.contains("VERIFICATION_REQUIRED", true)) {
                verification = true
                break@outer
            }
            val c = r.parsedSafe<RedeemRes>()
            if (!c?.claim.isNullOrBlank() && !c?.redeemUrl.isNullOrBlank()) {
                claim = c; break@outer
            }
            val d = r.parsedSafe<Iframe>()
            if (!d?.url.isNullOrBlank()) {
                direct = d; break@outer
            }
        }

        if (verification) return flowVerify

        if (direct != null) {
            return if (emitStream(origin, origin, direct, subtitleCallback, callback)) flowOk else flowFail
        }

        val claimToken = claim?.claim?.takeIf { it.isNotBlank() } ?: return flowFail
        val redeemUrl = claim?.redeemUrl?.takeIf { it.isNotBlank() }
            ?.let { if (it.startsWith("http")) it else origin + it } ?: return flowFail
        val redeemOrigin = redeemUrl.originOf()

        // 4) redeem
        val rr = postJson(redeemUrl, mapOf("claim" to claimToken), headers, cookies)
        Log.d(tag, "redeem ${rr.code}: ${rr.text.take(800)}")
        val iframe = rr.parsedSafe<Iframe>() ?: return flowFail
        return if (emitStream(origin, redeemOrigin, iframe, subtitleCallback, callback)) flowOk else flowFail
    }

    /**
     * Server meminta verifikasi (Turnstile) yang hanya bisa dijalankan browser.
     * Muat halaman tonton di WebView tersembunyi dan tangkap request m3u8 dari player situs.
     */
    private suspend fun webViewFallback(
        origin: String,
        parsed: LoadData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val pageUrl = parsed.page?.replace(mainUrl, origin) ?: return false
        Log.d(tag, "WebView fallback: $pageUrl")
        val resolver = WebViewResolver(
            Regex("""\.m3u8"""),
            listOf(Regex("""/api/watch/""")),
            script = playScript,
            timeout = 60_000L
        )
        val result = resolver.resolveUsingWebView(pageUrl)
        result.second.forEach { Log.d(tag, "web request: ${it.url}") }
        val req = result.first
        val streamUrl = req?.url?.toString()
        Log.d(tag, "web stream: $streamUrl")
        if (streamUrl.isNullOrBlank()) return false
        val ref = req?.header("Referer") ?: "$origin/"
        return emitStream(origin, ref.originOf(), Iframe(url = streamUrl), subtitleCallback, callback)
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parsed = tryParseJson<LoadData>(data) ?: run {
            Log.e(tag, "LoadData tidak valid: $data"); return false
        }
        val origins = listOf(primaryOrigin, mainUrl.trimEnd('/')).distinct()
        var needVerification = false
        for (origin in origins) {
            val res = runCatching { tryFlow(origin, parsed, subtitleCallback, callback) }
                .onFailure { Log.e(tag, "flow $origin gagal: ${it.message}") }
                .getOrDefault(flowFail)
            if (res == flowOk) return true
            if (res == flowVerify) { needVerification = true; break }
        }
        if (needVerification) {
            return runCatching { webViewFallback(primaryOrigin, parsed, subtitleCallback, callback) }
                .onFailure { Log.e(tag, "webview gagal: ${it.message}") }
                .getOrDefault(false)
        }
        return false
    }
}

fun getSearchQuality(check: String?): SearchQuality? {
    val s = check ?: return null
    val u = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
    val patterns = listOf(
        Regex("\\b(4k|ds4k|uhd|2160p)\\b", RegexOption.IGNORE_CASE) to SearchQuality.FourK,

        // CAM / THEATRE SOURCES FIRST
        Regex("\\b(hdts|hdcam|hdtc)\\b", RegexOption.IGNORE_CASE) to SearchQuality.HdCam,
        Regex("\\b(camrip|cam[- ]?rip)\\b", RegexOption.IGNORE_CASE) to SearchQuality.CamRip,
        Regex("\\b(cam)\\b", RegexOption.IGNORE_CASE) to SearchQuality.Cam,

        // WEB / RIP
        Regex("\\b(web[- ]?dl|webrip|webdl)\\b", RegexOption.IGNORE_CASE) to SearchQuality.WebRip,

        // BLURAY
        Regex("\\b(bluray|bdrip|blu[- ]?ray)\\b", RegexOption.IGNORE_CASE) to SearchQuality.BlueRay,

        // RESOLUTIONS
        Regex("\\b(1440p|qhd)\\b", RegexOption.IGNORE_CASE) to SearchQuality.BlueRay,
        Regex("\\b(1080p|fullhd)\\b", RegexOption.IGNORE_CASE) to SearchQuality.HD,
        Regex("\\b(720p)\\b", RegexOption.IGNORE_CASE) to SearchQuality.SD,

        // GENERIC HD LAST
        Regex("\\b(hdrip|hdtv)\\b", RegexOption.IGNORE_CASE) to SearchQuality.HD,

        Regex("\\b(dvd)\\b", RegexOption.IGNORE_CASE) to SearchQuality.DVD,
        Regex("\\b(hq)\\b", RegexOption.IGNORE_CASE) to SearchQuality.HQ,
        Regex("\\b(rip)\\b", RegexOption.IGNORE_CASE) to SearchQuality.CamRip
    )


    for ((regex, quality) in patterns) if (regex.containsMatchIn(u)) return quality
    return null
}


data class Res(
    val gateToken: String? = null,
    val serverNow: Any? = null,
    val unlockAt: Any? = null,
)

data class RedeemRes(
    val kind: String? = null,
    val claim: String? = null,
    val redeemUrl: String? = null,
    val videoId: String? = null,
    val title: String? = null,
    val durationSec: Any? = null,
    val viewerTier: String? = null,
    val maxHeight: Any? = null,
)

data class Iframe(
    val code: String? = null,
    val url: String? = null,
    val expiresAt: Any? = null,
    val subtitles: List<Subtitle>? = null,
    val videoId: String? = null,
)

data class Subtitle(
    val lang: String? = null,
    val label: String? = null,
    val path: String? = null,
)
