package com.sad25kag.idlix

import android.webkit.CookieManager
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
    companion object {
        const val PRIMARY_ORIGIN = "https://z4.idlixku.com"
    }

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
    private val primaryOrigin = PRIMARY_ORIGIN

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

    private fun parseCookieHeader(header: String): Map<String, String> {
        if (header.isBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        header.split(';').forEach { part ->
            val item = part.trim()
            val sep = item.indexOf('=')
            if (sep > 0) {
                val key = item.substring(0, sep).trim()
                val value = item.substring(sep + 1).trim()
                if (key.isNotEmpty()) result[key] = value
            }
        }
        return result
    }

    private fun savedLoginCookies(origin: String): Map<String, String> =
        runCatching {
            val cookie = CookieManager.getInstance().getCookie(origin).orEmpty()
            parseCookieHeader(cookie)
        }.getOrDefault(emptyMap())

    private fun hasSavedLogin(origin: String): Boolean {
        val cookies = savedLoginCookies(origin)
        return !cookies["has_session"].isNullOrBlank() || !cookies["has_access"].isNullOrBlank()
    }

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
        val loginCookies = savedLoginCookies(origin)
        val playResp = app.get(
            "$origin/api/watch/play-info/${parsed.type}/${parsed.id}",
            headers = headers,
            referer = "$origin/",
            cookies = loginCookies
        )
        Log.d(
            tag,
            "[$origin] play-info ${playResp.code} login=${loginCookies["has_session"].isNullOrBlank().not()}"
        )
        logLong("play-info", playResp.text, 1)
        var cookies = loginCookies + playResp.cookies
        val playInfo = playResp.parsedSafe<Res>()
        Log.d(
            tag,
            "play-info kind=${playInfo?.kind} tier=${playInfo?.viewerTier} maxHeight=${playInfo?.maxHeight}"
        )

        // Guest playback selalu meminta verifikasi Turnstile; langsung pakai WebView.
        if (playInfo?.verification != null ||
            playResp.text.contains("VERIFICATION_REQUIRED", true)
        ) return flowVerify

        var claim: RedeemRes? = null
        var direct: Iframe? = playInfo?.let {
            if (it.code == "ok" && !it.url.isNullOrBlank()) {
                Iframe(url = it.url, expiresAt = it.expiresAt, subtitles = it.subtitles)
            } else null
        }

        if (claim == null && direct == null) {
            if (!playInfo?.claim.isNullOrBlank() && !playInfo?.redeemUrl.isNullOrBlank()) {
                claim = RedeemRes(
                    kind = "pentos",
                    claim = playInfo?.claim,
                    redeemUrl = playInfo?.redeemUrl,
                    videoId = playInfo?.videoId,
                )
            } else {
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
            }
        }

        if (direct != null) {
            return if (emitStream(origin, origin, direct, subtitleCallback, callback)) flowOk else flowFail
        }

        val claimToken = claim?.claim?.takeIf { it.isNotBlank() } ?: return flowFail
        val redeemUrl = resolveRedeemUrl(origin, claim?.redeemUrl) ?: return flowFail
        val redeemOrigin = redeemUrl.originOf()

        // 4) redeem
        val rr = postJson(
            redeemUrl,
            mapOf("claim" to claimToken, "mode" to "browser"),
            headers,
            cookies
        )
        Log.d(tag, "redeem ${rr.code}: ${rr.text.take(800)}")
        val redeemed = rr.parsedSafe<Iframe>()
        val masterUrl = redeemed?.url?.takeIf { it.isNotBlank() } ?: return flowFail
        return if (emitMasterStream(
                origin,
                masterUrl,
                redeemed?.subtitles,
                subtitleCallback,
                callback
            )
        ) flowOk else flowFail
    }

    private fun resolveRedeemUrl(origin: String, redeemUrl: String?): String? {
        val value = redeemUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            value == "/watch/session/redeem" || value == "/api/watch/session/redeem" ->
                "$origin/api/watch/session/redeem"
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("/") -> origin.trimEnd('/') + value
            else -> "$origin/$value"
        }
    }

    private fun decodeUrlBase64(input: String): String? = runCatching {
        val padded = input + "=".repeat((4 - input.length % 4) % 4)
        val bytes = android.util.Base64.decode(
            padded,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
        )
        String(bytes, Charsets.UTF_8)
    }.getOrNull()

    private suspend fun emitMasterStream(
        origin: String,
        masterUrl: String,
        subtitles: List<Subtitle>?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        subtitles?.forEach { sub ->
            val path = sub.path?.takeIf { it.isNotBlank() } ?: return@forEach
            val full = when {
                path.startsWith("http://") || path.startsWith("https://") -> path
                path.startsWith("/") -> origin.trimEnd('/') + path
                else -> "$origin/$path"
            }
            subtitleCallback(newSubtitleFile(sub.label ?: sub.lang ?: "Subtitle", full))
        }
        Log.d(tag, "master stream: $masterUrl")

        val headers = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin.trimEnd('/'),
            "Accept" to "*/*"
        )
        var manifest: String? = null
        runCatching {
            manifest = app.get(masterUrl, referer = "$origin/", headers = headers).text
        }.onFailure { Log.e(tag, "manifest master gagal: ${it.message}") }

        val resolutions = Regex("""RESOLUTION=\d+x\d+""")
            .findAll(manifest.orEmpty())
            .map { it.value }
            .distinct()
            .toList()
        if (resolutions.isNotEmpty()) {
            Log.d(tag, "master resolutions: ${resolutions.joinToString(", ")}")
        }

        val isDash = masterUrl.contains(".mpd", true) ||
            manifest?.contains("<MPD", true) == true

        if (!isDash && IdlixLocalProxy.start(origin)) {
            val proxied = IdlixLocalProxy.proxyUrl(masterUrl)
            if (!proxied.isNullOrBlank()) {
                Log.d(tag, "proxy stream: $proxied")
                callback(
                    newExtractorLink(name, name, proxied, ExtractorLinkType.M3U8) {
                        this.referer = "$origin/"
                        this.headers = headers
                    }
                )
                return true
            }
        } else if (!isDash) {
            Log.e(tag, "proxy lokal gagal start")
        }

        if (isDash) {
            callback(
                newExtractorLink(name, name, masterUrl, ExtractorLinkType.DASH) {
                    this.referer = "$origin/"
                    this.headers = headers
                }
            )
            return true
        }

        var found = false
        val cb: (ExtractorLink) -> Unit = { found = true; callback(it) }
        runCatching {
            generateM3u8(name, masterUrl, "$origin/", headers = headers).forEach(cb)
        }.onFailure { Log.e(tag, "m3u8 master gagal: ${it.message}") }

        if (!found) {
            val linkType = when {
                manifest?.trimStart()?.startsWith("#EXTM3U") == true ||
                    masterUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                else -> ExtractorLinkType.M3U8
            }
            callback(
                newExtractorLink(name, name, masterUrl, linkType) {
                    this.referer = "$origin/"
                    this.headers = headers
                }
            )
            found = true
        }
        return found
    }

    private fun String.toJsStringLiteral(): String = buildString {
        append('"')
        for (c in this@toJsStringLiteral) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append(String.format("\\u%04x", c.code)) else append(c)
            }
        }
        append('"')
    }

    private fun buildWebFlowScript(parsed: LoadData): String = """
        (function () {
            try {
                if (window.__idlixFlowStarted) return;
                window.__idlixFlowStarted = true;
            } catch (e) { return; }
            try {
                Object.defineProperty(document, "visibilityState", { get: function () { return "visible"; } });
                Object.defineProperty(document, "hidden", { get: function () { return false; } });
            } catch (e) {}

            var TYPE = ${parsed.type.toJsStringLiteral()};
            var ID = ${parsed.id.toJsStringLiteral()};
            console.log("[IdlixFlow] start " + TYPE + " " + ID);

            function sleep(ms) {
                return new Promise(function (r) { setTimeout(r, ms); });
            }

            function report(kind, payload) {
                try {
                    var text = JSON.stringify(payload || {});
                    var bytes = new TextEncoder().encode(text);
                    var bin = "";
                    for (var i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
                    var b64 = btoa(bin).split("+").join("-").split("/").join("_");
                    while (b64.charAt(b64.length - 1) === "=") b64 = b64.slice(0, -1);
                    fetch("/__idlix_" + kind + "__/" + b64, { credentials: "omit", cache: "no-store" }).catch(function () {});
                } catch (e) {}
            }

            function fail(msg) {
                console.log("[IdlixFlow] error " + String(msg).slice(0, 300));
                report("error", { error: String(msg).slice(0, 600) });
            }

            async function waitBody() {
                for (var i = 0; i < 240; i++) {
                    if (document.body && document.head) return;
                    await sleep(50);
                }
                throw new Error("dom not ready");
            }

            var tsLoaded = null;
            function loadTurnstile() {
                if (window.turnstile) return Promise.resolve(window.turnstile);
                if (tsLoaded) return tsLoaded;
                tsLoaded = new Promise(function (resolve, reject) {
                    var s = document.createElement("script");
                    s.src = "https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit";
                    s.async = true;
                    var finished = false;
                    function finish(ok) {
                        if (finished) return;
                        finished = true;
                        if (ok && window.turnstile) resolve(window.turnstile);
                        else reject(new Error("turnstile load failed"));
                    }
                    s.onload = function () { finish(true); };
                    s.onerror = function () { finish(false); };
                    setTimeout(function () { finish(!!window.turnstile); }, 20000);
                    (document.head || document.documentElement).appendChild(s);
                });
                return tsLoaded;
            }

            var widgetId = null;
            var box = null;
            var token = null;
            var tokenAt = 0;

            function clearWidget() {
                try {
                    if (window.turnstile && widgetId !== null) window.turnstile.remove(widgetId);
                } catch (e) {}
                widgetId = null;
                if (box) {
                    try { box.remove(); } catch (e) {}
                }
                box = null;
                token = null;
                tokenAt = 0;
            }

            async function getToken(siteKey, action, forceNew) {
                if (!forceNew && token && Date.now() - tokenAt < 240000) return token;
                clearWidget();
                var ts = await loadTurnstile();
                await waitBody();
                box = document.createElement("div");
                box.id = "__idlix_turnstile";
                box.style.cssText = "position:fixed;left:0;top:0;width:300px;min-height:70px;z-index:2147483647;opacity:0.01;";
                document.body.appendChild(box);
                var currentBox = box;
                return new Promise(function (resolve, reject) {
                    var settled = false;
                    var timer = setTimeout(function () {
                        if (settled) return;
                        settled = true;
                        reject(new Error("turnstile timeout"));
                    }, 28000);
                    try {
                        widgetId = ts.render(currentBox, {
                            sitekey: siteKey,
                            action: action || "play",
                            appearance: "interaction-only",
                            theme: "dark",
                            callback: function (t) {
                                if (!t) return;
                                token = t;
                                tokenAt = Date.now();
                                if (settled) return;
                                settled = true;
                                clearTimeout(timer);
                                resolve(t);
                            },
                            "expired-callback": function () { token = null; tokenAt = 0; },
                            "timeout-callback": function () { token = null; tokenAt = 0; },
                            "error-callback": function () {
                                if (settled) return true;
                                settled = true;
                                clearTimeout(timer);
                                reject(new Error("turnstile error"));
                                return true;
                            }
                        });
                    } catch (e) {
                        if (settled) return;
                        settled = true;
                        clearTimeout(timer);
                        reject(e);
                    }
                });
            }

            async function fetchJson(url, opts) {
                var o = Object.assign({
                    credentials: "include",
                    cache: "no-store",
                    headers: { "Accept": "application/json, text/plain, */*" }
                }, opts || {});
                var h = Object.assign({}, o.headers || {});
                o.headers = h;
                var resp = await fetch(url, o);
                var text = await resp.text();
                var data = null;
                try { data = text ? JSON.parse(text) : null; } catch (e) {}
                return { status: resp.status, ok: resp.ok, data: data, text: text };
            }

            function resolveRedeemUrl(redeemUrl) {
                if (redeemUrl === "/watch/session/redeem" || redeemUrl === "/api/watch/session/redeem") {
                    return location.origin + "/api/watch/session/redeem";
                }
                return new URL(redeemUrl, location.origin).href;
            }

            async function ensureSession() {
                try {
                    var hasSession = document.cookie.split(/;\s*/).some(function (c) {
                        return c.indexOf("has_session=") === 0 || c.indexOf("has_access=") === 0;
                    });
                    if (!hasSession) return;
                    for (var i = 0; i < 6; i++) {
                        var me = await fetchJson("/api/auth/me", {});
                        if (me.ok) {
                            console.log("[IdlixFlow] session ok");
                            return;
                        }
                        if (me.status !== 401) return;
                        var rf = await fetchJson("/api/auth/refresh?bootstrap=0", {
                            method: "POST",
                            headers: {
                                "X-Client-Version": "1.10.0"
                            }
                        });
                        if (rf.ok) {
                            console.log("[IdlixFlow] session refreshed");
                            return;
                        }
                        if (rf.status === 409) {
                            await sleep(250 + i * 150);
                            continue;
                        }
                        console.log("[IdlixFlow] session refresh failed " + rf.status);
                        return;
                    }
                } catch (e) {}
            }

            async function run() {
                await waitBody();
                await ensureSession();
                var pi = await fetchJson("/api/watch/play-info/" + encodeURIComponent(TYPE) + "/" + encodeURIComponent(ID), {});
                if (!pi.ok || !pi.data) {
                    throw new Error("play-info " + pi.status + " " + String(pi.text || "").slice(0, 140));
                }
                var info = pi.data;
                console.log("[IdlixFlow] play-info " + pi.status + " " + info.kind + " tier=" + (info.viewerTier || "") + " max=" + (info.maxHeight || ""));
                if (info.kind === "gate") {
                    var gate = info;
                    var verification = gate.verification || {};
                    var siteKey = verification.siteKey || "";
                    var action = verification.action || "play";
                    var offset = (Number(gate.serverNow) || Date.now()) - Date.now();
                    var unlockAt = Number(gate.unlockAt) || (Date.now() + offset);
                    var gateToken = gate.gateToken || "";
                    if (!gateToken) throw new Error("missing gateToken");

                    var forceNew = false;
                    var tokenFailures = 0;
                    var claimData = null;
                    for (var attempt = 0; attempt < 10; attempt++) {
                        var t = null;
                        if (siteKey) {
                            try {
                                t = await getToken(siteKey, action, forceNew);
                            } catch (te) {
                                tokenFailures++;
                                forceNew = true;
                                if (tokenFailures >= 3) throw te;
                                await sleep(600);
                                continue;
                            }
                        }
                        forceNew = false;

                        for (var guard = 0; guard < 50; guard++) {
                            var waitMs = unlockAt - (Date.now() + offset);
                            if (waitMs <= 5) break;
                            await sleep(Math.min(waitMs + 40, 4000));
                        }

                        var body = { gateToken: gateToken };
                        if (t) body.verificationToken = t;
                        var cl = await fetchJson("/api/watch/session/claim", {
                            method: "POST",
                            headers: {
                                "Accept": "application/json, text/plain, */*",
                                "Content-Type": "application/json"
                            },
                            body: JSON.stringify(body)
                        });
                        if (cl.ok && cl.data) {
                            if (cl.data.kind === "pentos" || (cl.data.claim && cl.data.redeemUrl)) {
                                claimData = cl.data;
                                break;
                            }
                            if (cl.data.kind === "gate" || cl.data.gateToken) {
                                if (cl.data.gateToken) gateToken = cl.data.gateToken;
                                if (cl.data.unlockAt != null) unlockAt = Number(cl.data.unlockAt);
                                if (cl.data.serverNow != null) offset = Number(cl.data.serverNow) - Date.now();
                                if (cl.data.verification && cl.data.verification.siteKey) {
                                    siteKey = cl.data.verification.siteKey;
                                    action = cl.data.verification.action || action;
                                }
                                if (cl.data.remainingMs != null) {
                                    var rem = Math.max(0, Number(cl.data.remainingMs));
                                    if (rem > 0) await sleep(Math.min(rem + 150, 12000));
                                }
                                continue;
                            }
                        }
                        var code = cl.data && cl.data.code ? String(cl.data.code) : "";
                        if (cl.status === 403 || code === "VERIFICATION_REQUIRED" || code === "VERIFICATION_UNAVAILABLE" || cl.status === 400 || cl.status === 429) {
                            forceNew = true;
                            if (attempt >= 8) throw new Error("claim " + cl.status + " " + String(cl.text || "").slice(0, 140));
                            await sleep(800);
                            continue;
                        }
                        throw new Error("claim " + cl.status + " " + String(cl.text || "").slice(0, 140));
                    }
                    if (!claimData) throw new Error("claim not ready");
                    console.log("[IdlixFlow] claim ok");
                    info = claimData;
                } else if (!info.claim || !info.redeemUrl) {
                    throw new Error("unexpected play-info " + String(info.kind));
                }

                var redeemUrl = resolveRedeemUrl(info.redeemUrl);
                var isLocal = redeemUrl.indexOf(location.origin + "/") === 0;
                var rr = await fetch(redeemUrl, {
                    method: "POST",
                    headers: {
                        "Accept": "application/json, text/plain, */*",
                        "Content-Type": "application/json"
                    },
                    body: JSON.stringify({ claim: info.claim, mode: "browser" }),
                    credentials: isLocal ? "include" : "omit",
                    cache: "no-store",
                    redirect: "error"
                });
                var rt = await rr.text();
                var rd = null;
                try { rd = rt ? JSON.parse(rt) : null; } catch (e) {}
                if (!rr.ok || !rd || rd.code !== "ok" || !rd.url) {
                    throw new Error("redeem " + rr.status + " " + String(rt || "").slice(0, 140));
                }
                console.log("[IdlixFlow] redeem ok");
                var subs = [];
                if (Array.isArray(rd.subtitles)) {
                    for (var i = 0; i < rd.subtitles.length && i < 32; i++) {
                        var s = rd.subtitles[i];
                        if (!s || typeof s.path !== "string" || !s.path) continue;
                        var path = s.path;
                        try { path = new URL(s.path, redeemUrl).href; } catch (e) {}
                        subs.push({ lang: s.lang || "", label: s.label || s.lang || "Subtitle", path: path });
                    }
                }
                report("done", { url: rd.url, expiresAt: rd.expiresAt || null, subtitles: subs });
            }

            run().catch(function (e) {
                fail((e && (e.message || e.stack)) || e);
            });
        })();
    """.trimIndent()

    /**
     * Verifikasi Turnstile + claim + redeem dijalankan langsung di WebView nyata
     * (useOkhttp=false) supaya cookie, POST body, dan tantangan Cloudflare berjalan seperti browser.
     */
    private suspend fun webViewFallback(
        origin: String,
        parsed: LoadData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val pageUrl = parsed.page?.takeIf { it.isNotBlank() }?.replace(mainUrl, origin)
            ?: "$origin/"
        Log.d(tag, "WebView fallback: $pageUrl")
        val resolver = WebViewResolver(
            interceptUrl = Regex("""__idlix_(?:done|error)__"""),
            script = buildWebFlowScript(parsed),
            timeout = 75_000L,
            userAgent = null,
            useOkhttp = false,
        )
        val result = runCatching { resolver.resolveUsingWebView(pageUrl) }
            .onFailure { Log.e(tag, "resolve webview gagal: ${it.message}") }
            .getOrNull()
        val rawUrl = result?.first?.url?.toString()
        Log.d(tag, "web result: ${rawUrl?.take(300)}")
        if (rawUrl.isNullOrBlank()) return false

        val marker = when {
            rawUrl.contains("__idlix_done__/") -> "done"
            rawUrl.contains("__idlix_error__/") -> "error"
            else -> return false
        }
        val encoded = rawUrl.substringAfter("__idlix_${marker}__/", "")
            .substringBefore("?")
            .substringBefore("#")
        val payloadJson = decodeUrlBase64(encoded)
        val payload = payloadJson?.let { tryParseJson<WebResult>(it) }
        val masterUrl = payload?.url?.takeIf { it.isNotBlank() }
        if (marker == "error" || masterUrl == null) {
            Log.e(tag, "web flow gagal: ${payload?.error ?: payloadJson?.take(300) ?: rawUrl.take(300)}")
            return false
        }
        return emitMasterStream(
            origin,
            masterUrl,
            payload?.subtitles,
            subtitleCallback,
            callback
        )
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
        val hadLogin = hasSavedLogin(primaryOrigin)
        Log.d(tag, "login session tersimpan=$hadLogin")
        // Akun login butuh access token yang di-refresh oleh frontend di WebView.
        // Langsung pakai WebView agar tidak melakukan request 401 yang tidak perlu.
        if (hadLogin) {
            return runCatching { webViewFallback(primaryOrigin, parsed, subtitleCallback, callback) }
                .onFailure { Log.e(tag, "webview gagal: ${it.message}") }
                .getOrDefault(false)
        }
        var needVerification = false
        for (origin in origins) {
            val res = runCatching { tryFlow(origin, parsed, subtitleCallback, callback) }
                .onFailure { Log.e(tag, "flow $origin gagal: ${it.message}") }
                .getOrDefault(flowFail)
            if (res == flowOk) return true
            if (res == flowVerify) {
                needVerification = true
                break
            }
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
    val kind: String? = null,
    val gateToken: String? = null,
    val serverNow: Any? = null,
    val unlockAt: Any? = null,
    val verification: Verification? = null,
    val claim: String? = null,
    val redeemUrl: String? = null,
    val renewalToken: String? = null,
    val claimExpiresAt: Any? = null,
    val progressToken: String? = null,
    val playbackSessionId: String? = null,
    val videoId: String? = null,
    val durationSec: Any? = null,
    val viewerTier: String? = null,
    val maxHeight: Any? = null,
    val code: String? = null,
    val url: String? = null,
    val expiresAt: Any? = null,
    val subtitles: List<Subtitle>? = null,
)

data class Verification(
    val siteKey: String? = null,
    val action: String? = null,
)

data class WebResult(
    val url: String? = null,
    val expiresAt: Any? = null,
    val subtitles: List<Subtitle>? = null,
    val error: String? = null,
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
