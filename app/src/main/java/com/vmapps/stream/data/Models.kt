package com.vmapps.stream.data

enum class StreamQuality(val key: String, val maxHeight: Int) {
    AUTO("auto", 1080),
    Q1080("1080", 1080),
    Q720("720", 720),
    Q480("480", 480),
    Q360("360", 360);

    companion object {
        fun fromKey(key: String?): StreamQuality =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AUTO
    }
}

enum class StreamMode {
    VIDEO,
    AUDIO
}

data class StreamSearchResult(
    val id: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val url: String,
    val sourceHost: String,
    val clientIndex: Int = 0
)

data class ResolvedStream(
    val sourceUrl: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val videoUrl: String?,
    val audioUrl: String?,
    val fallbackProgressiveUrl: String? = null,
    val isMerged: Boolean,
    val isAudioOnly: Boolean,
    val qualityLabel: String,
    val videoHeaders: Map<String, String> = emptyMap(),
    val audioHeaders: Map<String, String> = emptyMap(),
    val sourceHost: String,
    val clientIndex: Int = 0
)

object UrlHelper {
    private val URL_REGEX = Regex("""https?://[^\s<>"'()]+""", RegexOption.IGNORE_CASE)

    fun extractFirstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', '!', '?')
    }

    fun isLikelyUrl(input: String): Boolean {
        val trimmed = input.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    fun hostLabel(url: String): String {
        val host = runCatching { java.net.URI(url).host.orEmpty() }
            .getOrDefault("")
            .removePrefix("www.")
            .removePrefix("m.")
            .lowercase()
        return when {
            "youtube" in host || "youtu.be" in host -> "YouTube"
            "instagram" in host -> "Instagram"
            "facebook" in host || "fb.watch" in host -> "Facebook"
            "twitter" in host || host == "x.com" -> "X"
            "reddit" in host || "redd.it" in host -> "Reddit"
            "vimeo" in host -> "Vimeo"
            "soundcloud" in host -> "SoundCloud"
            "jiosaavn" in host || "saavn" in host -> "JioSaavn"
            host.isNotBlank() -> host.substringBefore('.').replaceFirstChar { it.uppercase() }
            else -> "Web"
        }
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }
}
