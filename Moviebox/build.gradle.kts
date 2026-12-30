import java.util.Base64
import java.util.Properties

version = 32

cloudstream {
    language = "id"
    authors = listOf("7Escanor")

    status = 1
    tvTypes = listOf("AsianDrama", "TvSeries", "Movie")

    iconUrl = "https://t0.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=https://movieboxhd.net&size=256"
}

val localOrEnv: (String) -> String = { key ->
    val props = rootProject.file("local.properties")
    val fromProps = if (props.exists()) {
        Properties().also { p -> props.inputStream().use { p.load(it) } }
            .getProperty(key)
            .orEmpty()
    } else ""
    fromProps.ifBlank { System.getenv(key).orEmpty() }
}

val encodeSecret: (String) -> String = { value ->
    Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
}

val tmdbToken = localOrEnv("TMDB_TOKEN")
val tmdbApi = localOrEnv("TMDB_API")

android {
    namespace = "com.Moviebox"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        // Disimpan hanya di local.properties / GitHub Secrets, lalu di-encode agar
        // nilai mentahnya tidak muncul di source maupun mudah terbaca di artifact.
        buildConfigField("String", "TMDB_TOKEN_B64", "\"${encodeSecret(tmdbToken)}\"")
        buildConfigField("String", "TMDB_API_B64", "\"${encodeSecret(tmdbApi)}\"")
    }
}
