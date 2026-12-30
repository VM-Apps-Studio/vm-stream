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

enum class DownloadOption(
    val label: String,
    val isAudio: Boolean,
    val maxHeight: Int = 0,
    val audioBitrateK: Int = 0
) {
    VIDEO_4K("4K · 2160p", false, maxHeight = 2160),
    VIDEO_2K("2K · 1440p", false, maxHeight = 1440),
    VIDEO_1080("1080p HD", false, maxHeight = 1080),
    VIDEO_720("720p HD", false, maxHeight = 720),
    VIDEO_480("480p", false, maxHeight = 480),
    VIDEO_360("360p", false, maxHeight = 360),
    AUDIO_320("320 kbps", true, audioBitrateK = 320),
    AUDIO_192("192 kbps", true, audioBitrateK = 192),
    AUDIO_128("128 kbps", true, audioBitrateK = 128)
}

enum class DownloadStage {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    MUXING,
    DONE,
    FAILED,
    CANCELLED
}

data class DownloadTask(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val thumbnailUrl: String = "",
    val option: DownloadOption,
    val qualityTag: String = option.label,
    val stage: DownloadStage = DownloadStage.QUEUED,
    val progressPct: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val savedUri: String? = null,
    val savedFileName: String? = null,
    val mimeType: String = if (option.isAudio) "audio/mp4" else "video/mp4",
    val errorMessage: String? = null,
    val notificationId: Int = 0,
    val preferMp3: Boolean = false
)

enum class SearchPlatform(
    val label: String,
    val isAudioOnly: Boolean,
    val hostKeywords: List<String>
) {
    YOUTUBE("YouTube", false, listOf("youtube.com", "youtu.be")),
    SOUNDCLOUD("SoundCloud", true, listOf("soundcloud.com")),
    PEERTUBE("PeerTube", false, listOf("peertube", "tilvids.com", "framatube.org", "tube.")),
    BANDCAMP("Bandcamp", true, listOf("bandcamp.com")),
    MEDIACCC("MediaCCC", false, listOf("media.ccc.de"));

    companion object {
        fun fromUrl(url: String): SearchPlatform? {
            val lower = url.lowercase()
            return entries.firstOrNull { p -> p.hostKeywords.any { it in lower } }
        }

        fun fromHost(host: String): SearchPlatform? {
            val lower = host.trim().lowercase()
            return entries.firstOrNull { p ->
                p.label.equals(lower, ignoreCase = true) ||
                    p.name.equals(lower, ignoreCase = true)
            }
        }

        fun isAudioOnlyUrlOrHost(url: String, host: String): Boolean {
            return fromHost(host)?.isAudioOnly == true || fromUrl(url)?.isAudioOnly == true
        }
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
    val thumbnailUrl: String = "",
    val viewCount: Long = -1L
)

data class AudioTrackOption(
    val id: String,
    val label: String,
    val languageTag: String = "",
    val isOriginal: Boolean = false,
    val url: String,
    val bitrate: Int = 0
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
    val clientIndex: Int = 0,
    val description: String = "",
    val viewCount: Long = -1L,
    val uploadDate: String = "",
    val thumbnailUrl: String = "",
    val relatedItems: List<StreamSearchResult> = emptyList(),
    val engineName: String = "yt-dlp",
    val uploaderUrl: String = "",
    val isOffline: Boolean = false,
    val audioTracks: List<AudioTrackOption> = emptyList(),
    val selectedAudioTrackId: String? = null
)

data class PlaylistItem(
    val id: String,
    val name: String,
    val url: String,
    val thumbnailUrl: String = "",
    val streamCount: Long = -1L
)

data class ChannelProfile(
    val url: String,
    val name: String,
    val description: String = "",
    val subscriberCount: Long = -1L,
    val avatarUrl: String = "",
    val videos: List<StreamSearchResult> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
    val hasMoreVideos: Boolean = false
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

    private val SUPPORTED_MEDIA_HOSTS = listOf(
        "youtube.com", "youtu.be", "youtube-nocookie.com",
        "soundcloud.com", "instagram.com", "facebook.com", "fb.watch",
        "x.com", "twitter.com", "reddit.com", "redd.it",
        "vimeo.com", "jiosaavn.com", "saavn.com",
        "dailymotion.com", "dai.ly", "twitch.tv", "tiktok.com"
    )
    private val MEDIA_EXTENSIONS = listOf(".mp4", ".m3u8", ".webm", ".mkv", ".mov", ".mp3", ".m4a", ".aac", ".opus")
    private val BLOCKED_EXTENSIONS = listOf(".json", ".apk", ".zip", ".pdf", ".txt", ".xml", ".yml", ".yaml", ".kt", ".js", ".py", ".sh")

    fun isSupportedMediaUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!isLikelyUrl(trimmed)) return false
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
        val path = (uri.path ?: "").lowercase()
        if (BLOCKED_EXTENSIONS.any { path.endsWith(it) }) return false
        val host = (uri.host ?: "").lowercase().removePrefix("www.").removePrefix("m.")
        if (host.isBlank() || host.contains("githubusercontent.com") || host == "github.com") return false
        if (MEDIA_EXTENSIONS.any { path.endsWith(it) }) return true
        return SUPPORTED_MEDIA_HOSTS.any { host == it || host.endsWith(".$it") }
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

    fun formatUploadDate(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return ""
        return if (clean.length >= 10 && clean[4] == '-' && clean[7] == '-') {
            clean.substring(0, 10)
        } else {
            clean
        }
    }

    fun formatViews(views: Long): String {
        if (views < 0L) return ""
        return when {
            views >= 1_000_000_000L -> String.format("%.1f", views / 1_000_000_000.0).removeSuffix(".0") + "B"
            views >= 1_000_000L -> String.format("%.1f", views / 1_000_000.0).removeSuffix(".0") + "M"
            views >= 1_000L -> String.format("%.1f", views / 1_000.0).removeSuffix(".0") + "K"
            else -> views.toString()
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return ""
        return when {
            bytes >= 1_073_741_824L -> String.format("%.2f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format("%.1f MB", bytes / 1_048_576.0)
            bytes >= 1_024L -> String.format("%.0f KB", bytes / 1_024.0)
            else -> "$bytes B"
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
