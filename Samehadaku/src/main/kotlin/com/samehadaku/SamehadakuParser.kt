package com.samehadaku

import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addSub
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.samehadaku.SamehadakuUtils.cleanEscaped
import com.samehadaku.SamehadakuUtils.normalizeUrl
import com.samehadaku.SamehadakuUtils.parseEpisodeNumber
import com.samehadaku.SamehadakuUtils.parseYear
import com.samehadaku.SamehadakuUtils.titleBloatClean
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

object SamehadakuParser {
    fun parseByMode(
        api: MainAPI,
        document: Document,
        baseUrl: String,
        mainUrl: String,
        mode: SamehadakuCategoryMode
    ): List<SearchResponse> {
        return when (mode) {
            SamehadakuCategoryMode.HomeLatest -> parseLatest(api, document, baseUrl, mainUrl)
            SamehadakuCategoryMode.HomeTop -> parseHomeTop(api, document, baseUrl, mainUrl)
            SamehadakuCategoryMode.HomeMovie -> parseProjectMovie(api, document, baseUrl, mainUrl)
            SamehadakuCategoryMode.Schedule -> parseSchedule(api, document, baseUrl, mainUrl).ifEmpty { parseListing(api, document, baseUrl, mainUrl) }
            SamehadakuCategoryMode.Listing -> parseListing(api, document, baseUrl, mainUrl)
        }
    }

    fun parseLatest(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()
        document.select("div.post-show ul li, .post-show ul li").forEach { li ->
            val animeAnchor = li.selectFirst("div.dtla h2 a[href], .dtla h2 a[href], h2.entry-title a[href]")
            val thumbAnchor = li.selectFirst("div.thumb a[href], .thumb a[href]")
            val anchor = animeAnchor ?: thumbAnchor ?: li.selectFirst("a[href]") ?: return@forEach
            val href = normalizeUrl(anchor.attr("href"), baseUrl, mainUrl)
            if (href.isBlank() || SamehadakuUtils.shouldSkipUrl(href)) return@forEach

            val rawTitle = li.selectFirst("div.dtla h2, .dtla h2, h2.entry-title")?.text()
                ?.ifBlank { anchor.attr("title") }
                ?: anchor.attr("title").takeIf { it.isNotBlank() }
                ?: anchor.text()
            val title = titleBloatClean(rawTitle).takeIf { it.isNotBlank() } ?: return@forEach
            if (title.length < 2) return@forEach

            val poster = normalizeUrl(
                li.selectFirst("div.thumb img, .thumb img, img")?.let { imageAttr(it) },
                baseUrl,
                mainUrl
            ).takeIf { it.isNotBlank() }
            val episode = parseEpisodeNumber(
                li.selectFirst("div.dtla span, .dtla span, .dtla")?.text()
                    ?: li.selectFirst(".content-thumb .type")?.text()
            )
            results[href] = api.newAnimeSearchResponse(title, href, TvType.Anime, initializer = {
                posterUrl = poster
                addSub(episode)
            })
        }
        return results.values.toList().ifEmpty { parseListing(api, document, baseUrl, mainUrl) }
    }

    fun parseHomeTop(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()
        document.select("div.top10-section a.series[href], .top10-section a.series[href], .topten a.series[href]").forEach { anchor ->
            anchor.toSearchResult(api, baseUrl, mainUrl)?.let { results[it.url] = it }
        }
        if (results.isEmpty()) {
            document.select("section:contains(Top 10) li, div:contains(Top 10 minggu ini) li, aside li, .topten li, .top-list li").forEach { element ->
                element.toSearchResult(api, baseUrl, mainUrl)?.let { results[it.url] = it }
            }
        }
        return results.values.take(20)
    }

    fun parseProjectMovie(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()
        document.select("div.widget_senction a.series[href], section a.series[href], div:contains(Project Movie Samehadaku) a.series[href]").forEach { anchor ->
            anchor.toSearchResult(api, baseUrl, mainUrl)?.let { results[it.url] = it }
        }
        if (results.isEmpty()) {
            document.select("div.animepost, article.animepost").forEach { element ->
                element.toSearchResult(api, baseUrl, mainUrl)?.let { results[it.url] = it }
            }
        }
        return results.values.take(24)
    }

    fun parseSchedule(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()
        document.select("div.animepost, article.animepost, .schedule-list li, .listupd article").forEach { element ->
            element.toSearchResult(api, baseUrl, mainUrl)?.let { results[it.url] = it }
        }
        return results.values.toList()
    }

    fun parseListing(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()
        document.select("article.animepost, div.animepost").forEach { element ->
            element.toSearchResult(api, baseUrl, mainUrl)?.let { results[it.url] = it }
        }
        if (results.isEmpty()) {
            val fallbackSelectors = listOf(
                "div.post-show ul li",
                "div.widget_senction div.animepost",
                "article.post",
                "div.bsx",
                "div.listupd article",
                "div.list-anime a[href]",
                "div.listupd a[href]"
            )
            fallbackSelectors.forEach { selector ->
                document.select(selector).mapNotNull { it.toSearchResult(api, baseUrl, mainUrl) }.forEach { item ->
                    results[item.url] = item
                }
            }
        }
        if (results.isEmpty()) {
            document.select("a[href*=/anime/], a[href*=-episode-]").mapNotNull { it.toSearchResult(api, baseUrl, mainUrl) }.forEach { item ->
                results[item.url] = item
            }
        }
        return results.values.toList()
    }

    fun parseMeta(document: Document, pageUrl: String, mainUrl: String): SamehadakuMeta? {
        val rawTitle = document.selectFirst("h1.entry-title, h1, .entry-title")?.text()
            ?: document.selectFirst("meta[property=og:title], meta[name=twitter:title]")?.attr("content")
            ?: return null
        val title = titleBloatClean(rawTitle).takeIf { it.isNotBlank() } ?: rawTitle.cleanEscaped()

        val cards = document.select("div.card")
        val posterCard = cards.firstOrNull { card ->
            card.selectFirst("div.entry-content-single") != null || card.selectFirst("div.w-48 img") != null
        }

        val poster = normalizeUrl(
            posterCard?.selectFirst("div.w-48 img, img[src*=/wp-content/uploads/], img")?.let { imageAttr(it) }
                ?: document.selectFirst("div.w-48 img, img.anmsa")?.let { imageAttr(it) }
                ?: document.selectFirst("meta[property=og:image], meta[name=twitter:image]")?.attr("content"),
            pageUrl,
            mainUrl
        ).takeIf { it.isNotBlank() }
        val background = normalizeUrl(
            document.selectFirst("meta[property=og:image], meta[name=twitter:image]")?.attr("content"),
            pageUrl,
            mainUrl
        ).takeIf { it.isNotBlank() }

        val info = linkedMapOf<String, String>()
        cards.forEach { card ->
            val heading = card.selectFirst("h2, h3")?.text().orEmpty()
            if (heading.contains("Detail Anime", true)) {
                card.select("div.flex.justify-between").forEach { row ->
                    val spans = row.select("span")
                    if (spans.size >= 2) {
                        val key = spans[0].text().cleanEscaped().lowercase()
                        val value = spans[1].text().cleanEscaped()
                        if (key.isNotBlank() && value.isNotBlank()) info[key] = value
                    }
                }
            }
        }

        val type = info["type"]?.let { SamehadakuUtils.getType(it) }
            ?: SamehadakuUtils.getType(posterCard?.selectFirst(".type, .content-thumb .type")?.text())
            ?: TvType.Anime
        val status = SamehadakuUtils.getStatus(info["status"] ?: info["status penayangan"] ?: "")
        val year = parseYear(info["released"] ?: info["rilis"] ?: info["season"] ?: pageUrl)

        val description = posterCard?.let { card ->
            val paragraphs = card.select("div.entry-content-single p")
            val text = if (paragraphs.isNotEmpty()) {
                paragraphs.joinToString("\n") { it.text().cleanEscaped() }
            } else {
                card.selectFirst("div.entry-content-single")?.text()?.cleanEscaped().orEmpty()
            }
            text.takeIf { it.isNotBlank() }
        } ?: document.selectFirst("meta[property=og:description], meta[name=description]")
            ?.attr("content")?.cleanEscaped()?.takeIf { it.isNotBlank() }

        val score = posterCard?.selectFirst(".score, .skor, .rating, .rtg, [itemprop=ratingValue]")
            ?.text()
            ?.replace("★", "")
            ?.cleanEscaped()
            ?.takeIf { it.isNotBlank() }

        val trailer = normalizeUrl(
            posterCard?.selectFirst("iframe[src*=youtube], iframe[src*=youtu], iframe[src]")?.attr("src"),
            pageUrl,
            mainUrl
        ).takeIf { it.isNotBlank() }

        val tags = (posterCard?.select("a[href*=/genre/]") ?: document.select("a[href*=/genre/]"))
            .map { it.text().cleanEscaped() }
            .filter { it.isNotBlank() && it.length <= 40 }
            .distinct()

        return SamehadakuMeta(
            title = title,
            poster = poster,
            background = background,
            type = type,
            status = status,
            year = year,
            score = score,
            description = description,
            trailer = trailer,
            tags = tags
        )
    }

    fun parseEpisodes(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<Episode> {
        val episodes = linkedMapOf<String, Episode>()

        val listCard = document.select("div.card").firstOrNull { card ->
            card.selectFirst("h2, h3")?.text()?.contains("List Episode", true) == true
        }
        if (listCard != null) {
            listCard.select("a[href]").forEach { anchor ->
                val link = normalizeUrl(anchor.attr("href"), baseUrl, mainUrl)
                if (!isValidEpisodeUrl(link)) return@forEach
                val row = anchor.parents().firstOrNull { it.hasClass("items-center") && it.hasClass("flex") }
                    ?: anchor.parent()?.parent()
                val titleAnchor = row?.selectFirst("h4 a[href], h4") ?: anchor
                val rawTitle = titleAnchor.text().cleanEscaped().ifBlank { anchor.text().cleanEscaped() }
                val badgeText = row?.selectFirst("div.shrink-0 a, div.shrink-0")?.text()
                val episode = parseEpisodeNumber(rawTitle)
                    ?: parseEpisodeNumber(badgeText)
                    ?: parseEpisodeNumberFromEpisodeUrl(link)
                val title = rawTitle.takeIf { it.isNotBlank() && it != link }
                    ?: "Episode ${episode ?: episodes.size + 1}"
                episodes[link] = api.newEpisode(link, initializer = {
                    this.name = title
                    this.episode = episode
                })
            }
        }

        if (episodes.isEmpty()) {
            val selectors = listOf(
                "div.lstepsiode.listeps ul li",
                "div.listeps ul li",
                "ul.listeps li",
                "div.episodelist ul li",
                ".episodelist li"
            )
            selectors.forEach { selector ->
                document.select(selector).forEach { element ->
                    val anchor = element.selectFirst("span.lchx a[href], a[href*=-episode-], a[href]") ?: return@forEach
                    val link = normalizeUrl(anchor.attr("href"), baseUrl, mainUrl)
                    if (!isValidEpisodeUrl(link)) return@forEach
                    val title = anchor.text()
                        .ifBlank { element.selectFirst(".lchx, h2, h3")?.text().orEmpty() }
                        .ifBlank { element.text() }
                        .cleanEscaped()
                        .takeIf { it.isNotBlank() }
                        ?: return@forEach
                    val episode = parseEpisodeNumber(title) ?: parseEpisodeNumberFromEpisodeUrl(link)
                    val poster = normalizeUrl(
                        element.selectFirst("img")?.let { imageAttr(it) },
                        baseUrl,
                        mainUrl
                    ).takeIf { it.isNotBlank() }
                    episodes[link] = api.newEpisode(link, initializer = {
                        this.name = title
                        this.episode = episode
                        this.posterUrl = poster
                    })
                }
            }
        }

        return episodes.values.sortedWith(compareBy<Episode> { it.episode ?: Int.MAX_VALUE }.thenBy { it.name ?: "" })
    }

    private fun isValidEpisodeUrl(url: String): Boolean {
        if (url.isBlank() || SamehadakuUtils.shouldSkipUrl(url)) return false
        val lower = url.lowercase()
        if (lower.contains("/anime/") || lower.contains("/genre/") || lower.contains("/daftar-") || lower.contains("/wp-")) return false
        return lower.contains("samehadaku") || lower.contains("-episode-")
    }

    private fun parseEpisodeNumberFromEpisodeUrl(url: String): Int? {
        val path = runCatching { URI(url).path }.getOrDefault(url)
        return listOf(
            Regex("""(?i)(?:^|[-_/])episode[-_/]?(\d{1,4})(?:[-_/]|$)"""),
            Regex("""(?i)(?:^|[-_/])eps?[-_/]?(\d{1,4})(?:[-_/]|$)""")
        ).firstNotNullOfOrNull { regex ->
            regex.find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }

    fun parseRecommendations(api: MainAPI, document: Document, baseUrl: String, mainUrl: String): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()
        document.select("div.recom-section article.animepost, .recom-section article.animepost, .recom-section a.series[href]")
            .mapNotNull { it.toSearchResult(api, baseUrl, mainUrl) }
            .forEach { results[it.url] = it }
        if (results.isEmpty()) {
            document.select("aside#sidebar ul li, aside#sidebar li, .recommended li, .related li, .rekomendasi li, .animepost")
                .mapNotNull { it.toSearchResult(api, baseUrl, mainUrl) }
                .forEach { results[it.url] = it }
        }
        return results.values.take(20)
    }

    fun parseAnimeUrlFromEpisode(document: Document, baseUrl: String, mainUrl: String): String? {
        val selectors = listOf(
            "div.naveps a[href*=/anime/]",
            "div.lstepsiode a[href*=/anime/]",
            "nav a[href*=/anime/]",
            ".breadcrumb a[href*=/anime/]",
            "a[href*=/anime/]"
        )
        selectors.forEach { selector ->
            document.selectFirst(selector)?.attr("href")?.let { raw ->
                val url = normalizeUrl(raw, baseUrl, mainUrl)
                if (url.isNotBlank()) return url
            }
        }
        return null
    }

    fun Element.toSearchResult(api: MainAPI, baseUrl: String, mainUrl: String): AnimeSearchResponse? {
        val anchor = when {
            tagName() == "a" && attr("href").isNotBlank() -> this
            else -> selectFirst("div.animposx a[href], .animposx a[href], div.dtla h2 a[href], div.thumb a[href*=/anime/], h2.entry-title a[href], a[href*=/anime/], a[href*=-episode-], h2 a[href], h3 a[href], a[href]") ?: return null
        }
        val href = normalizeUrl(anchor.attr("href"), baseUrl, mainUrl)
        if (href.isBlank() || SamehadakuUtils.shouldSkipUrl(href)) return null
        if (!href.contains("samehadaku", true) && !href.contains("/anime/", true) && !href.contains("-episode-", true)) return null

        val rawTitle = selectFirst(".title h2, .title h2 a, div.title, h2.entry-title a, h2.entry-title, h2 a, h3 a, .lftinfo h2, .judul, .tt, .entry-title, span.lchx a")?.text()
            ?: anchor.attr("title").takeIf { it.isNotBlank() }
            ?: anchor.text()
        val title = titleBloatClean(rawTitle).takeIf { it.isNotBlank() } ?: return null
        if (title.length < 2 || title.equals("Image", true) || title.equals("Home", true)) return null

        val poster = normalizeUrl(
            selectFirst("img.anmsa, .content-thumb img, img")?.let { imageAttr(it) },
            baseUrl,
            mainUrl
        ).takeIf { it.isNotBlank() }
        val typeText = selectFirst(".content-thumb .type, .type-badge, div.type")?.text().orEmpty()
        val type = SamehadakuUtils.getType(typeText)
        val episodeText = selectFirst("div.dtla span, .dtla span, .content-thumb .type")?.text()
        val episode = parseEpisodeNumber(episodeText)
        return api.newAnimeSearchResponse(title, href, type, initializer = {
            posterUrl = poster
            addSub(episode)
        })
    }

    private fun imageAttr(element: Element): String {
        return element.attr("data-src")
            .ifBlank { element.attr("data-litespeed-src") }
            .ifBlank { element.attr("data-lazy-src") }
            .ifBlank { element.attr("src") }
    }
}
