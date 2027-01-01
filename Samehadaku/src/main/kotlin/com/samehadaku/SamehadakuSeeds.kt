package com.samehadaku

object SamehadakuSeeds {
    const val MAIN_URL = "https://samehadaku.casa/"
    const val MAIN_ROOT = "https://samehadaku.casa"
    const val LANDING_URL = "https://samehadaku.care"
    const val CATEGORY_DATA_SEPARATOR = "||"

    val mirrors = listOf(
        MAIN_URL
    )

    val websiteGenres = listOf(
        "Fantasy" to "fantasy",
        "Action" to "action",
        "Adventure" to "adventure",
        "Comedy" to "comedy",
        "Shounen" to "shounen",
        "School" to "school",
        "Romance" to "romance",
        "Drama" to "drama",
        "Supernatural" to "supernatural",
        "Isekai" to "isekai",
        "Sci-Fi" to "sci-fi",
        "Seinen" to "seinen",
        "Reincarnation" to "reincarnation",
        "Historical" to "historical",
        "Mystery" to "mystery",
        "Super Power" to "super-power",
        "Harem" to "harem",
        "Slice of Life" to "slice-of-life",
        "Ecchi" to "ecchi",
        "Sports" to "sports"
    )

    private fun listingUrl(query: String): String =
        "$MAIN_ROOT/daftar-anime-2/%page%?$query&order=latest"

    private fun genreCategory(name: String, slug: String): SamehadakuCategory =
        SamehadakuCategory(name, listingUrl("genre%5B%5D=$slug"))

    val mainPage = listOf(
        SamehadakuCategory("Anime Terbaru", "$MAIN_ROOT/anime-terbaru/%page%", true, SamehadakuCategoryMode.HomeLatest),
        SamehadakuCategory("Top 10", "$MAIN_ROOT/top10", false, SamehadakuCategoryMode.HomeTop),
        SamehadakuCategory("Movie", listingUrl("type=Movie"), true, SamehadakuCategoryMode.Listing),
        SamehadakuCategory("Jadwal Rilis", "$MAIN_ROOT/jadwal-rilis/", false, SamehadakuCategoryMode.Schedule),
        genreCategory("Fantasy", "fantasy"),
        SamehadakuCategory(
            "Action/Adventure",
            listingUrl("genre%5B%5D=action") + CATEGORY_DATA_SEPARATOR + listingUrl("genre%5B%5D=adventure")
        ),
        genreCategory("Comedy", "comedy"),
        genreCategory("Romance", "romance"),
        genreCategory("Supernatural", "supernatural"),
        genreCategory("Isekai", "isekai"),
        genreCategory("Sci-Fi", "sci-fi"),
        genreCategory("Seinen", "seinen"),
        genreCategory("Reincarnation", "reincarnation"),
        genreCategory("Super Power", "super-power"),
        genreCategory("Historical", "historical"),
        genreCategory("Mystery", "mystery"),
        genreCategory("Harem", "harem"),
        genreCategory("Slice of Life", "slice-of-life"),
        genreCategory("Ecchi", "ecchi")
    )

    val fallbackLatest = listOf(
        SamehadakuSeedItem("Odebu Akujo ni Tensei shitara, Nazeka Last Boss Oujisama ni Shuuchaku sareteimasu", "$MAIN_ROOT/anime/odebu-akujo-ni-tensei-shitara-nazeka-last-boss-oujisama-ni-shuuchaku-sareteimasu/"),
        SamehadakuSeedItem("Zombie no Afureta Sekai de Ore dake ga Osowarenai", "$MAIN_ROOT/anime/zombie-no-afureta-sekai-de-ore-dake-ga-osowarenai/"),
        SamehadakuSeedItem("Sudachi no Maoujou", "$MAIN_ROOT/anime/sudachi-no-maoujou/"),
        SamehadakuSeedItem("Majutsu wo Kiwamete Tabi ni Deta Tensei Elf", "$MAIN_ROOT/anime/majutsu-wo-kiwamete-tabi-ni-deta-tensei-elf/"),
        SamehadakuSeedItem("Tantei wa Mou, Shindeiru S2", "$MAIN_ROOT/anime/tantei-wa-mou-shindeiru-s2/"),
        SamehadakuSeedItem("Monster Strike: Mera×Death", "$MAIN_ROOT/anime/monster-strike-meraxdeath/"),
        SamehadakuSeedItem("Psyren", "$MAIN_ROOT/anime/psyren/"),
        SamehadakuSeedItem("Diamond no Ace Act II Season 2 Cour 2", "$MAIN_ROOT/anime/diamond-no-ace-act-ii-season-2-cour-2/"),
        SamehadakuSeedItem("Dragon Ball Super: Beerus", "$MAIN_ROOT/anime/dragon-ball-super-beerus/"),
        SamehadakuSeedItem("Shinja Zero no Megami-sama to Hajimeru Isekai Kouryaku", "$MAIN_ROOT/anime/shinja-zero-no-megami-sama-to-hajimeru-isekai-kouryaku/")
    )

    val fallbackTop = listOf(
        SamehadakuSeedItem("Black Clover Season 2", "$MAIN_ROOT/anime/black-clover-season-2/"),
        SamehadakuSeedItem("Tokyo Revengers S4", "$MAIN_ROOT/anime/tokyo-revengers-s4/"),
        SamehadakuSeedItem("Hotaru no Yomeiri", "$MAIN_ROOT/anime/hotaru-no-yomeiri/"),
        SamehadakuSeedItem("Shuiro no Kamen", "$MAIN_ROOT/anime/shuiro-no-kamen/"),
        SamehadakuSeedItem("Spirit Circle", "$MAIN_ROOT/anime/spirit-circle/"),
        SamehadakuSeedItem("Shinja Zero no Megami-sama to Hajimeru Isekai Kouryaku", "$MAIN_ROOT/anime/shinja-zero-no-megami-sama-to-hajimeru-isekai-kouryaku/"),
        SamehadakuSeedItem("Dragon Ball Super: Beerus", "$MAIN_ROOT/anime/dragon-ball-super-beerus/"),
        SamehadakuSeedItem("#Zombie Sagashitemasu", "$MAIN_ROOT/anime/zombie-sagashitemasu/"),
        SamehadakuSeedItem("Mission: Yozakura Family Season 2 Part 2", "$MAIN_ROOT/anime/mission-yozakura-family-season-2-part-2/"),
        SamehadakuSeedItem("Ao no Hako Season 2", "$MAIN_ROOT/anime/ao-no-hako-season-2/")
    )

    val fallbackMovies = listOf(
        SamehadakuSeedItem("Assassination Classroom the Movie: Our Time", "$MAIN_ROOT/anime/assassination-classroom-the-movie-our-time/", true),
        SamehadakuSeedItem("Black Clover: Mahou Tei no Ken", "$MAIN_ROOT/anime/black-clover-mahou-tei-no-ken/", true),
        SamehadakuSeedItem("Blue Lock: Episode Nagi", "$MAIN_ROOT/anime/blue-lock-episode-nagi/", true),
        SamehadakuSeedItem("Boku no Hero Academia the Movie 1: Futari no Hero", "$MAIN_ROOT/anime/movie-boku-no-hero-academia-the-movie-1-futari-no-hero/", true),
        SamehadakuSeedItem("Boku no Hero Academia the Movie 4", "$MAIN_ROOT/anime/boku-no-hero-academia-the-movie-4/", true),
        SamehadakuSeedItem("Chainsaw Man Reze-hen", "$MAIN_ROOT/anime/chainsaw-man-reze-hen-index/", true),
        SamehadakuSeedItem("Digimon Adventure 02: The Beginning", "$MAIN_ROOT/anime/digimon-adventure-02-the-beginning/", true)
    )

}
