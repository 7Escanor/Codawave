package com.samehadaku

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper.Companion.generateM3u8
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.samehadaku.SamehadakuUtils.cleanEscaped
import com.samehadaku.SamehadakuUtils.fixQuality
import com.samehadaku.SamehadakuUtils.isSubtitleUrl
import com.samehadaku.SamehadakuUtils.isVideoUrl
import com.samehadaku.SamehadakuUtils.normalizeUrl
import com.samehadaku.SamehadakuUtils.originOf
import com.samehadaku.SamehadakuUtils.shouldSkipUrl
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.util.Base64

object SamehadakuExtractor {
    private data class SametvSource(
        val kind: String,
        val label: String,
        val url: String,
        val resolution: String
    )

    suspend fun loadLinks(
        data: String,
        mainUrl: String,
        headers: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val response = runCatching {
            app.get(data, referer = "$mainUrl/", headers = headers, timeout = 30L)
        }.getOrNull() ?: return false
        val document = response.document
        val pageText = response.text
        var found = false

        collectSubtitles(pageText, data, mainUrl, subtitleCallback)

        val samehadaData = extractSamehadaData(pageText)
        val ajaxUrl = samehadaData?.first?.takeIf { it.isNotBlank() }
            ?: (mainUrl.trimEnd('/') + "/wp-admin/admin-ajax.php")
        val nonce = samehadaData?.second
        val attemptedEmbeds = mutableSetOf<String>()

        collectAjaxPlayers(document, data, mainUrl).forEach { player ->
            if (resolveAjaxPlayer(player, data, mainUrl, headers, ajaxUrl, nonce, attemptedEmbeds, subtitleCallback, callback)) {
                found = true
            }
        }

        collectIframeUrls(document, data, mainUrl, pageText).forEach { embed ->
            if (!attemptedEmbeds.add(embed)) return@forEach
            if (resolveExtractorOrNested(embed, data, mainUrl, headers, subtitleCallback, callback, null)) {
                found = true
            }
        }

        val downloads = collectDownloadSources(document, data, mainUrl)
            .groupBy { hostKey(it.url) }
            .values
            .mapNotNull { group ->
                group.maxByOrNull { source ->
                    source.qualityName.fixQuality().takeIf { quality -> quality > 0 } ?: 0
                }
            }
            .take(6)
        downloads.forEach { source ->
            if (resolveExtractorOrNested(source.url, data, mainUrl, headers, subtitleCallback, callback, source.qualityName)) {
                found = true
            }
        }

        collectDirectUrls(pageText, data, mainUrl).forEach { direct ->
            if (emitDirect(direct, data, callback)) found = true
        }

        return found
    }

    private fun extractSamehadaData(pageText: String): Pair<String, String>? {
        val match = Regex("""var\s+SamehadaData\s*=\s*(\{.*?\});""", RegexOption.DOT_MATCHES_ALL)
            .find(pageText) ?: return null
        val json = runCatching { JSONObject(match.groupValues[1]) }.getOrNull() ?: return null
        val ajaxUrl = json.optString("ajaxUrl").takeIf { it.startsWith("http", true) }.orEmpty()
        val nonce = json.optString("nonce").takeIf { it.isNotBlank() }.orEmpty()
        if (ajaxUrl.isBlank() && nonce.isBlank()) return null
        return ajaxUrl to nonce
    }

    private suspend fun resolveAjaxPlayer(
        player: SamehadakuAjaxPlayer,
        pageUrl: String,
        mainUrl: String,
        headers: Map<String, String>,
        ajaxUrl: String,
        nonce: String?,
        attemptedEmbeds: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (player.embedUrl.isNotBlank()) {
            if (!attemptedEmbeds.add(player.embedUrl)) return false
            return resolveExtractorOrNested(player.embedUrl, pageUrl, mainUrl, headers, subtitleCallback, callback, player.label)
        }

        val ajaxUrls = linkedSetOf<String>()
        if (ajaxUrl.isNotBlank()) ajaxUrls.add(ajaxUrl)
        ajaxUrls.add(mainUrl.trimEnd('/') + "/wp-admin/admin-ajax.php")
        SamehadakuSeeds.mirrors.forEach { mirror ->
            ajaxUrls.add(mirror.trimEnd('/') + "/wp-admin/admin-ajax.php")
        }

        val ajaxHeaders = headers + mapOf("X-Requested-With" to "XMLHttpRequest")
        ajaxUrls.forEach { url ->
            val fields = mutableMapOf(
                "action" to "player_ajax",
                "post" to player.post,
                "nume" to player.nume,
                "type" to player.type
            )
            if (!nonce.isNullOrBlank()) fields["nonce"] = nonce

            val ajaxResponse = runCatching {
                app.post(
                    url,
                    data = fields,
                    referer = pageUrl,
                    headers = ajaxHeaders,
                    timeout = 25L
                )
            }.getOrNull() ?: return@forEach

            val ajaxText = ajaxResponse.text.cleanEscaped()
            if (ajaxText.isBlank() || ajaxText.trim() == "-1") return@forEach
            val ajaxDocument = runCatching { ajaxResponse.document }.getOrNull() ?: Jsoup.parse(ajaxText)
            var found = false
            collectSubtitles(ajaxText, pageUrl, mainUrl, subtitleCallback)

            val embeds = linkedSetOf<String>()
            collectIframeUrls(ajaxDocument, pageUrl, mainUrl, ajaxText).forEach { embeds.add(it) }
            extractEmbedUrl(ajaxText, pageUrl, mainUrl).takeIf { it.isNotBlank() }?.let { embeds.add(it) }
            embeds.forEach embedLoop@{ embed ->
                if (!attemptedEmbeds.add(embed)) return@embedLoop
                if (resolveExtractorOrNested(embed, pageUrl, mainUrl, headers, subtitleCallback, callback, player.label)) {
                    found = true
                }
            }
            collectDirectUrls(ajaxText, pageUrl, mainUrl).forEach { direct ->
                if (emitDirect(direct, pageUrl, callback, player.label)) found = true
            }
            if (found) return true
        }
        return false
    }

    private suspend fun resolveExtractorOrNested(
        url: String,
        referer: String,
        mainUrl: String,
        headers: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        qualityName: String?
    ): Boolean {
        val clean = url.cleanEscaped().trim()
        if (clean.isBlank() || shouldSkipUrl(clean)) return false
        if (isSametvEmbed(clean)) {
            if (resolveSametv(clean, referer, mainUrl, headers, subtitleCallback, callback, qualityName)) return true
        }
        if (emitDirect(clean, referer, callback, qualityName ?: "Samehadaku")) return true

        var found = false
        runCatching {
            loadExtractor(clean, referer, subtitleCallback) { link ->
                found = true
                callback.invoke(link)
            }
        }
        if (found) return true

        if (!looksLikeEmbeddable(clean)) return false
        val response = runCatching { app.get(clean, referer = referer, headers = headers, timeout = 20L) }.getOrNull() ?: return false
        val text = response.text
        val doc = response.document
        collectSubtitles(text, clean, mainUrl, subtitleCallback)
        collectDirectUrls(text, clean, mainUrl).forEach { direct ->
            if (emitDirect(direct, clean, callback, qualityName ?: "Samehadaku")) found = true
        }
        collectIframeUrls(doc, clean, mainUrl, text).forEach { nested ->
            runCatching {
                loadExtractor(nested, clean, subtitleCallback) { link ->
                    found = true
                    callback.invoke(link)
                }
            }
            if (!found) {
                collectDirectUrls(runCatching { app.get(nested, referer = clean, headers = headers, timeout = 15L).text }.getOrDefault(""), nested, mainUrl).forEach { direct ->
                    if (emitDirect(direct, nested, callback, qualityName ?: "Samehadaku")) found = true
                }
            }
        }
        return found
    }

    private suspend fun resolveSametv(
        embedUrl: String,
        referer: String,
        mainUrl: String,
        headers: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        qualityName: String?
    ): Boolean {
        val response = runCatching {
            app.get(embedUrl, referer = referer, headers = headers, timeout = 25L)
        }.getOrNull() ?: return false
        val text = response.text
        collectSubtitles(text, embedUrl, mainUrl, subtitleCallback)

        val configJson = extractSametvConfigJson(text) ?: return false
        val root = runCatching { JSONObject(configJson) }.getOrNull() ?: return false
        val sourcesArray = root.optJSONArray("sources") ?: return false
        val sources = mutableListOf<SametvSource>()
        for (index in 0 until sourcesArray.length()) {
            val source = sourcesArray.optJSONObject(index) ?: continue
            val url = normalizeUrl(source.optString("url"), embedUrl, mainUrl)
            if (url.isBlank()) continue
            sources.add(
                SametvSource(
                    kind = source.optString("kind").lowercase(),
                    label = source.optString("label"),
                    url = url,
                    resolution = source.optString("res")
                )
            )
        }

        val master = sources.firstOrNull { source ->
            source.kind == "hls" && (source.label.contains("Auto", true) || source.url.contains("master.m3u8", true))
        } ?: sources.firstOrNull { it.kind == "hls" }
        if (master == null) return false

        val embedOrigin = originOf(embedUrl)
        val streamHeaders = headers + mapOf(
            "Accept" to "*/*",
            "Referer" to embedUrl,
            "Origin" to embedOrigin
        )
        val labelParts = listOfNotNull(
            qualityName?.takeIf { it.isNotBlank() },
            master.label.takeIf { it.isNotBlank() }
        ).distinct()
        val displayName = if (labelParts.isEmpty()) "Samehadaku HLS" else "Samehadaku ${labelParts.joinToString(" ")}"

        callback.invoke(
            newExtractorLink(
                "Samehadaku",
                displayName,
                master.url,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = embedUrl
                this.headers = streamHeaders
                this.quality = master.resolution.fixQuality().takeIf { it > 0 } ?: Qualities.Unknown.value
            }
        )
        return true
    }

    private fun extractSametvConfigJson(text: String): String? {
        val marker = Regex("""var\s+C\s*=\s*""").find(text) ?: return null
        val start = text.indexOf('{', marker.range.last + 1)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (char == '\\') {
                    escaped = true
                } else if (char == '"') {
                    inString = false
                }
            } else {
                when (char) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(start, index + 1)
                    }
                }
            }
        }
        return null
    }

    private fun collectAjaxPlayers(document: Document, baseUrl: String, mainUrl: String): List<SamehadakuAjaxPlayer> {
        val players = linkedMapOf<String, SamehadakuAjaxPlayer>()
        document.select("[data-post][data-nume], [data-post][data-type], [data-id][data-nume], li[data-post], li[data-nume], button[data-post], a[data-post]").forEach { element ->
            val post = element.attr("data-post").ifBlank { element.attr("data-id") }.ifBlank { element.attr("data-video") }
            val nume = element.attr("data-nume").ifBlank { element.attr("data-server") }.ifBlank { element.attr("data-index") }.ifBlank { "1" }
            val type = element.attr("data-type").ifBlank { "tv" }
            val label = element.text().cleanEscaped().ifBlank { element.attr("title") }.ifBlank { "Samehadaku" }
            val rawEmbed = element.attr("data-embed")
                .ifBlank { element.attr("data-iframe") }
                .ifBlank { element.attr("data-src") }
            val embedUrl = extractEmbedUrl(rawEmbed, baseUrl, mainUrl)
            if (post.isNotBlank()) {
                players["$post-$nume-$type"] = SamehadakuAjaxPlayer(post, nume, type, label, embedUrl)
            }
        }
        return players.values.toList()
    }

    private fun extractEmbedUrl(raw: String, baseUrl: String, mainUrl: String): String {
        val clean = raw.cleanEscaped().trim()
        if (clean.isBlank()) return ""
        val src = if (clean.contains("<iframe", true)) {
            runCatching { Jsoup.parse(clean).selectFirst("iframe[src]")?.attr("src") }.getOrNull()
                ?: Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(clean)?.groupValues?.getOrNull(1)
        } else {
            clean
        }
        return normalizeUrl(src, baseUrl, mainUrl).takeIf { it.isNotBlank() && !shouldSkipUrl(it) }.orEmpty()
    }

    private fun collectIframeUrls(document: Document, baseUrl: String, mainUrl: String, rawText: String = document.html()): List<String> {
        val urls = linkedSetOf<String>()
        document.select(
            "div.player-embed iframe, div#pembed iframe, div.iframe-server iframe, " +
                "div.responsive-embed-container iframe, main iframe[src], iframe[src], iframe[data-src], " +
                "[data-embed], [data-iframe], [data-player], [data-video], [data-url], option[value]"
        ).forEach { element ->
            val raw = element.attr("src")
                .ifBlank { element.attr("data-src") }
                .ifBlank { element.attr("data-litespeed-src") }
                .ifBlank { element.attr("data-embed") }
                .ifBlank { element.attr("data-iframe") }
                .ifBlank { element.attr("data-player") }
                .ifBlank { element.attr("data-video") }
                .ifBlank { element.attr("data-url") }
                .ifBlank { element.attr("value") }
            val url = if (raw.contains("<iframe", true)) {
                extractEmbedUrl(raw, baseUrl, mainUrl)
            } else {
                normalizeUrl(raw, baseUrl, mainUrl)
            }
            if (url.isNotBlank() && !shouldSkipUrl(url)) urls.add(url)
        }

        val clean = rawText.cleanEscaped()
        listOf(
            Regex("""<iframe[^>]+(?:src|data-src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""(?:src|file|url|link|embed|iframe)["']?\s*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""https?://[^"'\s<>]+/(?:embed|e|v|d)/[^"'\s<>]+""", RegexOption.IGNORE_CASE)
        ).forEach { regex ->
            regex.findAll(clean).forEach { match ->
                val raw = match.groupValues.getOrNull(1).takeIf { !it.isNullOrBlank() } ?: match.value
                if (raw.startsWith("<")) return@forEach
                normalizeUrl(raw, baseUrl, mainUrl).takeIf { it.isNotBlank() && !shouldSkipUrl(it) }?.let { urls.add(it) }
            }
        }

        Regex("""atob\(["']([^"']+)["']\)""", RegexOption.IGNORE_CASE).findAll(rawText).forEach { match ->
            val decoded = decodeBase64(match.groupValues.getOrNull(1).orEmpty())
            collectDirectUrls(decoded, baseUrl, mainUrl).forEach { urls.add(it) }
            Regex("""https?://[^"'\s<>]+""", RegexOption.IGNORE_CASE).findAll(decoded).forEach { urlMatch ->
                normalizeUrl(urlMatch.value, baseUrl, mainUrl).takeIf { it.isNotBlank() && !shouldSkipUrl(it) }?.let { urls.add(it) }
            }
        }
        return urls.toList()
    }

    private fun collectDownloadSources(document: Document, baseUrl: String, mainUrl: String): List<SamehadakuEpisodeSource> {
        val sources = mutableListOf<SamehadakuEpisodeSource>()
        document.select(
            "div#downloadb li, div.download-eps li, div.download li, .download-eps li, " +
                ".download-server li, .mirror li, .link-download li, .download-link li"
        ).forEach { row ->
            val quality = row.select("strong, b, .quality, .res").text().ifBlank { row.ownText() }.ifBlank { row.text() }
            row.select("a[href]").forEach { anchor ->
                val link = normalizeUrl(anchor.attr("href"), baseUrl, mainUrl)
                if (link.isNotBlank() && !shouldSkipUrl(link)) {
                    val label = listOf(quality, anchor.text()).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Samehadaku" }
                    sources.add(SamehadakuEpisodeSource(link, label))
                }
            }
        }
        if (sources.isEmpty()) {
            document.select("a[href]").forEach { anchor ->
                val href = normalizeUrl(anchor.attr("href"), baseUrl, mainUrl)
                val label = anchor.text().ifBlank { anchor.attr("title") }.ifBlank { "Samehadaku" }
                if (href.isNotBlank() && !shouldSkipUrl(href) && looksLikeHoster(href)) {
                    sources.add(SamehadakuEpisodeSource(href, label))
                }
            }
        }
        return sources.distinctBy { it.url }
    }

    private fun collectDirectUrls(text: String, baseUrl: String, mainUrl: String): List<String> {
        val direct = linkedSetOf<String>()
        val clean = text.cleanEscaped()
        Regex("""https?:\\?/\\?/[^\"'\\\s<>]+""", RegexOption.IGNORE_CASE).findAll(clean).forEach { match ->
            val url = match.value.replace("\\/", "/")
            normalizeUrl(url, baseUrl, mainUrl).takeIf { isVideoUrl(it) }?.let { direct.add(it) }
        }
        Regex("""[\"'](?:file|url|src|source|video|link|hls|m3u8|mp4)[\"']\s*[:=]\s*[\"']([^\"']+)[\"']""", RegexOption.IGNORE_CASE)
            .findAll(clean)
            .forEach { match ->
                val url = normalizeUrl(match.groupValues.getOrNull(1), baseUrl, mainUrl)
                if (isVideoUrl(url)) direct.add(url)
            }
        Regex("""https?://[^\"'\s<>]+\.(?:m3u8|mp4|mkv|webm)(?:\?[^\"'\s<>]*)?""", RegexOption.IGNORE_CASE)
            .findAll(clean)
            .forEach { match -> direct.add(match.value.cleanEscaped()) }
        return direct.toList()
    }

    private suspend fun collectSubtitles(
        text: String,
        baseUrl: String,
        mainUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        Regex("""https?://[^\"'\s<>]+\.(?:srt|vtt|ass)(?:\?[^\"'\s<>]*)?""", RegexOption.IGNORE_CASE)
            .findAll(text.cleanEscaped())
            .map { normalizeUrl(it.value, baseUrl, mainUrl) }
            .filter { isSubtitleUrl(it) }
            .distinct()
            .forEach { subtitleCallback.invoke(newSubtitleFile("Indonesia", it)) }
    }

    private suspend fun emitDirect(
        url: String,
        referer: String,
        callback: (ExtractorLink) -> Unit,
        qualityName: String = "Samehadaku"
    ): Boolean {
        val clean = url.cleanEscaped().trim()
        if (clean.isBlank() || !isVideoUrl(clean)) return false
        val quality = qualityName.fixQuality().takeIf { it > 0 } ?: Qualities.Unknown.value
        val directHeaders = mapOf("Referer" to referer, "Origin" to originOf(referer))

        return if (clean.contains(".m3u8", true)) {
            generateM3u8(
                source = "Samehadaku",
                streamUrl = clean,
                referer = referer,
                quality = quality,
                headers = directHeaders
            ).forEach(callback)
            true
        } else {
            callback.invoke(
                newExtractorLink(
                    "Samehadaku",
                    "Samehadaku ${if (quality > 0) "${quality}p" else "Direct"}",
                    clean
                ) {
                    this.referer = referer
                    this.quality = quality
                    this.headers = directHeaders
                }
            )
            true
        }
    }

    private fun isSametvEmbed(url: String): Boolean {
        val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
        return host.contains("sametv", true) && url.contains("/embed/", true)
    }

    private fun looksLikeEmbeddable(url: String): Boolean {
        val clean = url.lowercase()
        return clean.contains("/embed") || clean.contains("/e/") || clean.contains("/v/") || looksLikeHoster(clean)
    }

    private fun looksLikeHoster(url: String): Boolean {
        val clean = url.lowercase()
        return listOf(
            "blogspot", "blogger", "wibufile", "pucuk", "dailymotion", "rumble", "streamtape",
            "filemoon", "vidhide", "vidguard", "mp4upload", "mega.nz", "pixeldrain", "krakenfiles",
            "mediafire", "gofile", "gdrive", "drive.google", "acefile", "racaty", "desustream",
            "yourupload", "sendcm", "solidfiles", "filedon", "sametv", "go.php", "download"
        ).any { clean.contains(it) }
    }

    private fun hostKey(url: String): String {
        return runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("").ifBlank { url }
    }

    private fun decodeBase64(value: String): String {
        return runCatching { String(Base64.getDecoder().decode(value)) }.getOrDefault("")
    }
}
