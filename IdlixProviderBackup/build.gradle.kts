version = 59

cloudstream {
    language = "id"
    authors = listOf("7Escanor")
    description = "Idlix provider with active-domain API routing, Turnstile WebView claim/redeem flow, HLS/DASH extraction with local token proxy, and optional account login for up to 1080p."

    /**
     * Status int as the following:
     * 0: Down
     * 1: Ok
     * 2: Slow
     * 3: Beta only
     */
    status = 1

    tvTypes = listOf(
        "Movie",
        "TvSeries",
        "Anime",
        "AsianDrama"
    )

    isCrossPlatform = false
    iconUrl = "https://www.google.com/s2/favicons?domain=z2.idlixku.com&sz=%size%"
}
