package com.vmapps.stream.engine

import com.vmapps.stream.data.ChannelProfile
import com.vmapps.stream.data.DownloadOption
import com.vmapps.stream.data.PlaylistItem
import com.vmapps.stream.data.AudioTrackOption
import com.vmapps.stream.data.SubtitleOption
import com.vmapps.stream.data.SearchPlatform
import com.vmapps.stream.data.ResolvedStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import com.vmapps.stream.data.StreamQuality
import com.vmapps.stream.data.StreamSearchResult
import com.vmapps.stream.data.UrlHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream

data class NewPipeDownloadTarget(
    val title: String,
    val videoUrl: String?,
    val audioUrl: String,
    val audioExt: String,
    val needsMux: Boolean,
    val qualityTag: String,
    val fallbackProgressiveUrl: String? = null
)

object NewPipeEngine {

    @Volatile
    private var initialized = false

    private val channelVideosHandler = mutableMapOf<String, ListLinkHandler>()
    private val channelNextPage = mutableMapOf<String, Page?>()
    private val playlistNextPage = mutableMapOf<String, Page?>()

    @Volatile private var lastSearchService: StreamingService? = null
    @Volatile private var lastSearchHandler: SearchQueryHandler? = null
    @Volatile private var lastSearchNextPage: Page? = null

    fun hasMoreSearchResults(): Boolean = lastSearchNextPage != null && lastSearchHandler != null

    @Volatile private var relatedSearchHandler: SearchQueryHandler? = null
    @Volatile private var relatedSearchNextPage: Page? = null
    @Volatile private var relatedSearchQuery: String = ""

    suspend fun fetchMoreRelated(
        query: String,
        reset: Boolean
    ): Result<Pair<List<StreamSearchResult>, Boolean>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext Result.success(emptyList<StreamSearchResult>() to false)
        runCatching {
            ensureInitialized()
            val yt = ServiceList.YouTube
            val items: List<StreamInfoItem>
            val hasMore: Boolean
            if (reset || relatedSearchQuery != cleanQuery || relatedSearchHandler == null || relatedSearchNextPage == null) {
                val qh = yt.searchQHFactory.fromQuery(cleanQuery)
                val info = SearchInfo.getInfo(yt, qh)
                relatedSearchQuery = cleanQuery
                relatedSearchHandler = qh
                hasMore = info.hasNextPage()
                relatedSearchNextPage = if (hasMore) info.nextPage else null
                items = info.relatedItems.filterIsInstance<StreamInfoItem>()
            } else {
                val qh = relatedSearchHandler ?: return@runCatching emptyList<StreamSearchResult>() to false
                val page = relatedSearchNextPage ?: return@runCatching emptyList<StreamSearchResult>() to false
                val more = SearchInfo.getMoreItems(yt, qh, page)
                hasMore = more.hasNextPage()
                relatedSearchNextPage = if (hasMore) more.nextPage else null
                items = more.items.filterIsInstance<StreamInfoItem>()
            }
            val mapped = items.map { item ->
                val thumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                StreamSearchResult(
                    id = item.url.substringAfter("v=", item.url).substringBefore("&"),
                    title = item.name.orEmpty(),
                    uploader = item.uploaderName.orEmpty().ifBlank { "YouTube" },
                    durationSec = item.duration.coerceAtLeast(0L),
                    url = item.url,
                    sourceHost = "YouTube",
                    thumbnailUrl = thumb,
                    viewCount = item.viewCount
                )
            }
            mapped to hasMore
        }
    }

    private const val STREAM_CACHE_TTL_MS = 20L * 60L * 1000L // 20 min TTL to avoid expired 403 URLs

    private val streamCache = object : LinkedHashMap<String, Pair<StreamInfo, Long>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<StreamInfo, Long>>?): Boolean =
            size > 8
    }

    private fun getFreshCached(url: String): StreamInfo? = synchronized(streamCache) {
        val entry = streamCache[url] ?: return@synchronized null
        if (System.currentTimeMillis() - entry.second > STREAM_CACHE_TTL_MS) {
            streamCache.remove(url)
            null
        } else {
            entry.first
        }
    }

    private fun putCached(url: String, info: StreamInfo) = synchronized(streamCache) {
        streamCache[url] = info to System.currentTimeMillis()
    }

    fun hasValidCachedStream(url: String): Boolean = getFreshCached(url.trim()) != null

    fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            NewPipe.init(NewPipeDownloader, Localization("en", "IN"), ContentCountry("IN"))
            initialized = true
        }
    }

    fun isSoundCloudUrl(url: String): Boolean = SearchPlatform.fromUrl(url) == SearchPlatform.SOUNDCLOUD

    fun serviceForPlatform(platform: SearchPlatform): StreamingService = when (platform) {
        SearchPlatform.YOUTUBE -> ServiceList.YouTube
        SearchPlatform.SOUNDCLOUD -> ServiceList.SoundCloud
        SearchPlatform.PEERTUBE -> ServiceList.PeerTube
        SearchPlatform.BANDCAMP -> ServiceList.Bandcamp
        SearchPlatform.MEDIACCC -> ServiceList.MediaCCC
    }

    fun serviceForUrl(url: String): StreamingService {
        val platform = SearchPlatform.fromUrl(url)
        return if (platform != null) serviceForPlatform(platform) else ServiceList.YouTube
    }

    fun hostLabelForService(svc: StreamingService): String = when (svc.serviceId) {
        ServiceList.SoundCloud.serviceId -> SearchPlatform.SOUNDCLOUD.label
        ServiceList.PeerTube.serviceId -> SearchPlatform.PEERTUBE.label
        ServiceList.Bandcamp.serviceId -> SearchPlatform.BANDCAMP.label
        ServiceList.MediaCCC.serviceId -> SearchPlatform.MEDIACCC.label
        else -> SearchPlatform.YOUTUBE.label
    }

    suspend fun searchPlatform(
        platform: SearchPlatform,
        query: String,
        limit: Int = 20
    ): Result<List<StreamSearchResult>> {
        return searchWithService(serviceForPlatform(platform), query, limit)
    }

    fun clearCachedStream(url: String) {
        synchronized(streamCache) {
            streamCache.remove(url.trim())
        }
    }

    fun clearAllCachedStreams() {
        synchronized(streamCache) {
            streamCache.clear()
        }
    }

    suspend fun searchYouTube(
        query: String,
        limit: Int = 20
    ): Result<List<StreamSearchResult>> = searchWithService(ServiceList.YouTube, query, limit)


    suspend fun searchWithService(
        svc: StreamingService,
        query: String,
        limit: Int = 20
    ): Result<List<StreamSearchResult>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext Result.success(emptyList())
        val hostLabel = hostLabelForService(svc)
        runCatching {
            ensureInitialized()
            val qh = svc.searchQHFactory.fromQuery(cleanQuery)
            val info = SearchInfo.getInfo(svc, qh)
            lastSearchService = svc
            lastSearchHandler = qh
            lastSearchNextPage = if (info.hasNextPage()) info.nextPage else null
            info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .take(limit)
                .map { item ->
                    val thumb = item.thumbnails
                        .maxByOrNull { it.width * it.height }
                        ?.url
                        .orEmpty()
                    StreamSearchResult(
                        id = if (hostLabel == SearchPlatform.YOUTUBE.label) {
                            item.url.substringAfter("v=", item.url).substringBefore("&")
                        } else item.url,
                        title = item.name.orEmpty(),
                        uploader = item.uploaderName.orEmpty().ifBlank { hostLabel },
                        durationSec = item.duration.coerceAtLeast(0L),
                        url = item.url,
                        sourceHost = hostLabel,
                        thumbnailUrl = thumb,
                        viewCount = item.viewCount
                    )
                }
        }
    }

    suspend fun searchSoundCloud(
        query: String,
        limit: Int = 20
    ): Result<List<StreamSearchResult>> = searchWithService(ServiceList.SoundCloud, query, limit)

    suspend fun searchMore(): Result<Pair<List<StreamSearchResult>, Boolean>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val svc = lastSearchService ?: return@runCatching emptyList<StreamSearchResult>() to false
            val qh = lastSearchHandler ?: return@runCatching emptyList<StreamSearchResult>() to false
            val page = lastSearchNextPage ?: return@runCatching emptyList<StreamSearchResult>() to false
            val more = SearchInfo.getMoreItems(svc, qh, page)
            lastSearchNextPage = if (more.hasNextPage()) more.nextPage else null
            val host = hostLabelForService(svc)
            val items = more.items
                .filterIsInstance<StreamInfoItem>()
                .map { item ->
                    val thumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                    StreamSearchResult(
                        id = if (host != SearchPlatform.YOUTUBE.label) item.url else item.url.substringAfter("v=", item.url).substringBefore("&"),
                        title = item.name.orEmpty(),
                        uploader = item.uploaderName.orEmpty().ifBlank { host },
                        durationSec = item.duration.coerceAtLeast(0L),
                        url = item.url,
                        sourceHost = host,
                        thumbnailUrl = thumb,
                        viewCount = item.viewCount
                    )
                }
            items to (lastSearchNextPage != null)
        }
    }

    suspend fun resolveStream(
        url: String,
        quality: StreamQuality,
        audioOnly: Boolean,
        useCache: Boolean = true
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        runCatching {
            ensureInitialized()
            val info = (if (useCache) getFreshCached(cleanUrl) else null) ?: run {
                val svc = serviceForUrl(cleanUrl)
                StreamInfo.getInfo(svc, cleanUrl)
            }.also { fetched ->
                putCached(cleanUrl, fetched)
            }
            buildResolvedStream(cleanUrl, info, quality, audioOnly)
        }
    }

    private fun buildResolvedStream(
        sourceUrl: String,
        info: StreamInfo,
        quality: StreamQuality,
        audioOnly: Boolean
    ): ResolvedStream {
        val title = info.name.orEmpty().ifBlank { UrlHelper.hostLabel(sourceUrl) }
        val host = UrlHelper.hostLabel(sourceUrl)
        val uploader = info.uploaderName.orEmpty().ifBlank { host }
        val duration = info.duration.coerceAtLeast(0L)
        val description = runCatching { info.description?.content.orEmpty() }.getOrDefault("")
        val uploadDate = info.textualUploadDate.orEmpty()
        val thumb = info.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
        val related = info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .map { item ->
                val rThumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                StreamSearchResult(
                    id = item.url.substringAfter("v=", item.url).substringBefore("&"),
                    title = item.name.orEmpty(),
                    uploader = item.uploaderName.orEmpty().ifBlank { "YouTube" },
                    durationSec = item.duration.coerceAtLeast(0L),
                    url = item.url,
                    sourceHost = host,
                    thumbnailUrl = rThumb,
                    viewCount = item.viewCount
                )
            }

        val audioTracks = buildAudioTracks(info.audioStreams)
        val subtitles = buildSubtitles(info.subtitles)
        val bestAudio = pickBestAudio(info.audioStreams)
        val selectedTrackId = bestAudio?.let { audioTrackKey(it) }

        if (audioOnly) {
            val aUrl = bestAudio?.content?.takeIf { it.startsWith("http") }
                ?: info.videoStreams.firstOrNull { it.content?.startsWith("http") == true }?.content
                ?: error("No audio stream found")
            return ResolvedStream(
                sourceUrl = sourceUrl,
                title = title,
                uploader = uploader,
                durationSec = duration,
                videoUrl = null,
                audioUrl = aUrl,
                isMerged = false,
                isAudioOnly = true,
                qualityLabel = if (bestAudio != null && bestAudio.averageBitrate > 0) "${bestAudio.averageBitrate} kbps" else "Audio",
                sourceHost = host,
                description = description,
                viewCount = info.viewCount,
                uploadDate = uploadDate,
                thumbnailUrl = thumb,
                relatedItems = related,
                engineName = "NewPipe",
                uploaderUrl = info.uploaderUrl.orEmpty(),
                audioTracks = audioTracks,
                selectedAudioTrackId = selectedTrackId,
                subtitles = subtitles
            )
        }

        val maxH = quality.maxHeight
        val progressive = pickBestProgressive(info.videoStreams, maxH)
        val videoOnly = pickBestVideoOnly(info.videoOnlyStreams, maxH)
        val progHeight = parseHeight(progressive?.resolution)
        val sepHeight = parseHeight(videoOnly?.resolution)
        val useSeparate = videoOnly != null && bestAudio != null &&
            (progressive == null || sepHeight > progHeight)

        if (useSeparate && videoOnly != null && bestAudio != null) {
            val vUrl = videoOnly.content
            val aUrl = bestAudio.content
            val fbUrl = progressive?.content?.takeIf { it.startsWith("http") }
            val qLabel = if (sepHeight > 0) "${sepHeight}p" else quality.key
            return ResolvedStream(
                sourceUrl = sourceUrl,
                title = title,
                uploader = uploader,
                durationSec = duration,
                videoUrl = vUrl,
                audioUrl = aUrl,
                fallbackProgressiveUrl = fbUrl,
                isMerged = true,
                isAudioOnly = false,
                qualityLabel = qLabel,
                sourceHost = host,
                description = description,
                viewCount = info.viewCount,
                uploadDate = uploadDate,
                thumbnailUrl = thumb,
                relatedItems = related,
                engineName = "NewPipe",
                uploaderUrl = info.uploaderUrl.orEmpty(),
                audioTracks = audioTracks,
                selectedAudioTrackId = selectedTrackId,
                subtitles = subtitles
            )
        }

        if (progressive != null) {
            val qLabel = if (progHeight > 0) "${progHeight}p" else "Auto"
            return ResolvedStream(
                sourceUrl = sourceUrl,
                title = title,
                uploader = uploader,
                durationSec = duration,
                videoUrl = progressive.content,
                audioUrl = null,
                isMerged = false,
                isAudioOnly = false,
                qualityLabel = qLabel,
                sourceHost = host,
                description = description,
                viewCount = info.viewCount,
                uploadDate = uploadDate,
                thumbnailUrl = thumb,
                relatedItems = related,
                engineName = "NewPipe",
                uploaderUrl = info.uploaderUrl.orEmpty()
            )
        }

        error("No playable YouTube stream found")
    }


    suspend fun loadChannel(
        channelUrl: String
    ): Result<ChannelProfile> = withContext(Dispatchers.IO) {
        val cleanUrl = channelUrl.trim()
        runCatching {
            ensureInitialized()
            val svc = serviceForUrl(cleanUrl)
            val hostLabel = hostLabelForService(svc)
            val info = ChannelInfo.getInfo(svc, cleanUrl)
            val channelName = info.name.orEmpty().ifBlank { hostLabel }
            val avatar = info.avatars.maxByOrNull { it.width * it.height }?.url.orEmpty()

            val videosTab = info.tabs.firstOrNull { tab ->
                tab.contentFilters.any { it.equals("videos", ignoreCase = true) }
            } ?: info.tabs.firstOrNull()

            var hasMore = false
            val videos = if (videosTab != null) {
                runCatching {
                    val tabInfo = ChannelTabInfo.getInfo(svc, videosTab)
                    synchronized(channelVideosHandler) {
                        channelVideosHandler[cleanUrl] = videosTab
                        channelNextPage[cleanUrl] = tabInfo.nextPage
                    }
                    hasMore = tabInfo.hasNextPage()
                    tabInfo.relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .map { item ->
                            val rThumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                            StreamSearchResult(
                                id = item.url.substringAfter("v=", item.url).substringBefore("&"),
                                title = item.name.orEmpty(),
                                uploader = channelName,
                                durationSec = item.duration.coerceAtLeast(0L),
                                url = item.url,
                                sourceHost = "YouTube",
                                thumbnailUrl = rThumb,
                                viewCount = item.viewCount
                            )
                        }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val playlistsTab = info.tabs.firstOrNull { tab ->
                tab.contentFilters.any { it.equals("playlists", ignoreCase = true) }
            }
            val playlists = if (playlistsTab != null) {
                runCatching {
                    val plTabInfo = ChannelTabInfo.getInfo(svc, playlistsTab)
                    plTabInfo.relatedItems
                        .filterIsInstance<PlaylistInfoItem>()
                        .map { item ->
                            val pThumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                            PlaylistItem(
                                id = item.url,
                                name = item.name.orEmpty(),
                                url = item.url,
                                thumbnailUrl = pThumb,
                                streamCount = item.streamCount
                            )
                        }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            ChannelProfile(
                url = cleanUrl,
                name = channelName,
                description = info.description.orEmpty(),
                subscriberCount = info.subscriberCount,
                avatarUrl = avatar,
                videos = videos,
                playlists = playlists,
                hasMoreVideos = hasMore
            )
        }
    }

    suspend fun loadMoreChannelVideos(
        channelUrl: String,
        fallbackUploader: String
    ): Result<Pair<List<StreamSearchResult>, Boolean>> = withContext(Dispatchers.IO) {
        val cleanUrl = channelUrl.trim()
        runCatching {
            ensureInitialized()
            val (handler, page) = synchronized(channelVideosHandler) {
                channelVideosHandler[cleanUrl] to channelNextPage[cleanUrl]
            }
            if (handler == null || page == null) return@runCatching emptyList<StreamSearchResult>() to false
            val svc = serviceForUrl(cleanUrl)
            val hostLabel = hostLabelForService(svc)
            val more = ChannelTabInfo.getMoreItems(svc, handler, page)
            synchronized(channelVideosHandler) {
                channelNextPage[cleanUrl] = more.nextPage
            }
            val items = more.items
                .filterIsInstance<StreamInfoItem>()
                .map { item ->
                    val rThumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                    StreamSearchResult(
                        id = if (hostLabel == SearchPlatform.YOUTUBE.label) item.url.substringAfter("v=", item.url).substringBefore("&") else item.url,
                        title = item.name.orEmpty(),
                        uploader = item.uploaderName.orEmpty().ifBlank { fallbackUploader },
                        durationSec = item.duration.coerceAtLeast(0L),
                        url = item.url,
                        sourceHost = hostLabel,
                        thumbnailUrl = rThumb,
                        viewCount = item.viewCount
                    )
                }
            items to more.hasNextPage()
        }
    }

    suspend fun loadPlaylistVideos(
        playlistUrl: String
    ): Result<Pair<List<StreamSearchResult>, Boolean>> = withContext(Dispatchers.IO) {
        val cleanUrl = playlistUrl.trim()
        runCatching {
            ensureInitialized()
            val svc = serviceForUrl(cleanUrl)
            val hostLabel = hostLabelForService(svc)
            val info = PlaylistInfo.getInfo(svc, cleanUrl)
            val hasMore = info.hasNextPage()
            synchronized(playlistNextPage) {
                playlistNextPage[cleanUrl] = if (hasMore) info.nextPage else null
            }
            val items = info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { item ->
                    val rThumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                    StreamSearchResult(
                        id = if (hostLabel == SearchPlatform.YOUTUBE.label) item.url.substringAfter("v=", item.url).substringBefore("&") else item.url,
                        title = item.name.orEmpty(),
                        uploader = item.uploaderName.orEmpty().ifBlank { info.uploaderName.orEmpty().ifBlank { hostLabel } },
                        durationSec = item.duration.coerceAtLeast(0L),
                        url = item.url,
                        sourceHost = hostLabel,
                        thumbnailUrl = rThumb,
                        viewCount = item.viewCount
                    )
                }
            items to hasMore
        }
    }

    suspend fun loadMorePlaylistVideos(
        playlistUrl: String
    ): Result<Pair<List<StreamSearchResult>, Boolean>> = withContext(Dispatchers.IO) {
        val cleanUrl = playlistUrl.trim()
        runCatching {
            ensureInitialized()
            val page = synchronized(playlistNextPage) { playlistNextPage[cleanUrl] }
                ?: return@runCatching emptyList<StreamSearchResult>() to false
            val svc = serviceForUrl(cleanUrl)
            val hostLabel = hostLabelForService(svc)
            val more = PlaylistInfo.getMoreItems(svc, cleanUrl, page)
            val hasMore = more.hasNextPage()
            synchronized(playlistNextPage) {
                playlistNextPage[cleanUrl] = if (hasMore) more.nextPage else null
            }
            val items = more.items
                .filterIsInstance<StreamInfoItem>()
                .map { item ->
                    val rThumb = item.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()
                    StreamSearchResult(
                        id = if (hostLabel == SearchPlatform.YOUTUBE.label) item.url.substringAfter("v=", item.url).substringBefore("&") else item.url,
                        title = item.name.orEmpty(),
                        uploader = item.uploaderName.orEmpty().ifBlank { hostLabel },
                        durationSec = item.duration.coerceAtLeast(0L),
                        url = item.url,
                        sourceHost = hostLabel,
                        thumbnailUrl = rThumb,
                        viewCount = item.viewCount
                    )
                }
            items to hasMore
        }
    }


    suspend fun resolveDownloadTarget(
        url: String,
        option: DownloadOption
    ): Result<NewPipeDownloadTarget> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        runCatching {
            ensureInitialized()
            val info = getFreshCached(cleanUrl) ?: run {
                val svc = serviceForUrl(cleanUrl)
                StreamInfo.getInfo(svc, cleanUrl)
            }.also { fetched ->
                putCached(cleanUrl, fetched)
            }

            val title = info.name.orEmpty().ifBlank { UrlHelper.hostLabel(cleanUrl) }
            val bestAudio = pickBestAudio(info.audioStreams)
                ?: error("No downloadable audio stream found")
            val audioExt = bestAudio.format?.suffix?.takeIf { it.isNotBlank() } ?: "m4a"
            val audioUrl = bestAudio.content ?: error("Empty audio stream URL")

            if (option.isAudio) {
                val bitrate = if (bestAudio.averageBitrate > 0) "${bestAudio.averageBitrate}k" else ""
                val tag = if (bitrate.isNotBlank()) "${audioExt.uppercase()} · $bitrate" else audioExt.uppercase()
                return@runCatching NewPipeDownloadTarget(
                    title = title,
                    videoUrl = null,
                    audioUrl = audioUrl,
                    audioExt = audioExt,
                    needsMux = false,
                    qualityTag = tag
                )
            }

            val maxH = option.maxHeight
            val progressive = pickBestProgressive(info.videoStreams, maxH)
            val videoOnly = pickBestVideoOnly(info.videoOnlyStreams, maxH)
            val progH = parseHeight(progressive?.resolution)
            val sepH = parseHeight(videoOnly?.resolution)
            val preferMux = videoOnly != null &&
                (progressive == null || sepH > progH) &&
                (videoOnly.format?.suffix == "mp4" || videoOnly.codec.orEmpty().lowercase().startsWith("avc1"))

            if (preferMux && videoOnly != null) {
                val qTag = if (sepH > 0) "${sepH}p MP4" else "MP4"
                NewPipeDownloadTarget(
                    title = title,
                    videoUrl = videoOnly.content,
                    audioUrl = audioUrl,
                    audioExt = audioExt,
                    needsMux = true,
                    qualityTag = qTag,
                    fallbackProgressiveUrl = progressive?.content?.takeIf { it.startsWith("http") }
                )
            } else if (progressive != null) {
                val qTag = if (progH > 0) "${progH}p MP4" else "MP4"
                NewPipeDownloadTarget(
                    title = title,
                    videoUrl = progressive.content,
                    audioUrl = audioUrl,
                    audioExt = audioExt,
                    needsMux = false,
                    qualityTag = qTag
                )
            } else if (videoOnly != null) {
                val qTag = if (sepH > 0) "${sepH}p MP4" else "MP4"
                NewPipeDownloadTarget(
                    title = title,
                    videoUrl = videoOnly.content,
                    audioUrl = audioUrl,
                    audioExt = audioExt,
                    needsMux = true,
                    qualityTag = qTag
                )
            } else {
                error("No downloadable video stream found")
            }
        }
    }

    private fun parseHeight(resolution: String?): Int {
        if (resolution.isNullOrBlank()) return 0
        return Regex("""(\d+)""").find(resolution)?.value?.toIntOrNull() ?: 0
    }

    private fun audioTrackKey(s: AudioStream): String {
        val id = s.audioTrackId?.takeIf { it.isNotBlank() }
        val lang = s.audioLocale?.toLanguageTag()?.takeIf { it.isNotBlank() }
        val name = s.audioTrackName?.takeIf { it.isNotBlank() }
        return id ?: lang ?: name ?: "default"
    }

    private fun audioTrackDisplayLabel(s: AudioStream): String {
        val rawName = s.audioTrackName?.trim().orEmpty()
        val langLabel = s.audioLocale?.displayLanguage?.trim().orEmpty()
        val base = when {
            rawName.isNotBlank() -> rawName
            langLabel.isNotBlank() -> langLabel
            else -> "Default"
        }
        return if (s.audioTrackType == AudioTrackType.ORIGINAL && !base.contains("original", ignoreCase = true)) {
            "$base · Original"
        } else {
            base
        }
    }

    private fun audioStreamScore(s: AudioStream): Int {
        val trackBonus = when (s.audioTrackType) {
            AudioTrackType.ORIGINAL -> 100_000
            AudioTrackType.DUBBED -> 0
            AudioTrackType.DESCRIPTIVE -> -50_000
            else -> 40_000
        }
        val lang = s.audioLocale?.language?.lowercase().orEmpty()
        val localeBonus = when {
            s.audioTrackType == AudioTrackType.ORIGINAL -> 0
            lang == "hi" -> 10_000
            else -> 0
        }
        val fmtBonus = if (s.format?.suffix in listOf("m4a", "mp4", "aac")) 500 else 0
        return trackBonus + localeBonus + fmtBonus + s.averageBitrate
    }

    private fun pickBestAudio(streams: List<AudioStream>): AudioStream? {
        val valid = streams.filter { !it.content.isNullOrBlank() && it.content.startsWith("http") }
        return valid.maxByOrNull { audioStreamScore(it) }
    }

        private fun buildSubtitles(
        subs: List<org.schabi.newpipe.extractor.stream.SubtitlesStream>?
    ): List<SubtitleOption> {
        if (subs.isNullOrEmpty()) return emptyList()
        return subs
            .filter { !it.content.isNullOrBlank() && it.content.startsWith("http") }
            .distinctBy { "${it.languageTag}_${it.isAutoGenerated}" }
            .map { s ->
                val lang = s.languageTag.orEmpty().ifBlank { "und" }
                val baseName = s.displayLanguageName.orEmpty().ifBlank { lang.uppercase() }
                val label = if (s.isAutoGenerated) "$baseName (Auto)" else baseName
                val mime = when (s.format?.suffix?.lowercase()) {
                    "srt" -> "application/x-subrip"
                    "ttml", "srv3", "srv2", "srv1" -> "application/ttml+xml"
                    else -> "text/vtt"
                }
                SubtitleOption(
                    id = "${lang}_${if (s.isAutoGenerated) "auto" else "manual"}",
                    label = label,
                    languageTag = lang,
                    url = s.content,
                    mimeType = mime,
                    isAutoGenerated = s.isAutoGenerated
                )
            }
            .sortedWith(compareBy<SubtitleOption> { it.isAutoGenerated }.thenBy { it.label })
    }

    private fun buildAudioTracks(streams: List<AudioStream>): List<AudioTrackOption> {
        val valid = streams.filter { !it.content.isNullOrBlank() && it.content.startsWith("http") }
        if (valid.isEmpty()) return emptyList()
        val grouped = valid.groupBy { audioTrackKey(it) }
        if (grouped.size < 2) return emptyList()
        return grouped.entries.mapNotNull { (key, list) ->
            val best = list.maxByOrNull { audioStreamScore(it) } ?: return@mapNotNull null
            AudioTrackOption(
                id = key,
                label = audioTrackDisplayLabel(best),
                languageTag = best.audioLocale?.toLanguageTag().orEmpty(),
                isOriginal = best.audioTrackType == AudioTrackType.ORIGINAL,
                url = best.content,
                bitrate = best.averageBitrate
            )
        }.sortedWith(compareByDescending<AudioTrackOption> { it.isOriginal }.thenBy { it.label })
    }

    private fun pickBestProgressive(streams: List<VideoStream>, maxHeight: Int): VideoStream? {
        val valid = streams.filter {
            !it.isVideoOnly && !it.content.isNullOrBlank() && it.content.startsWith("http")
        }
        val within = valid.filter {
            val h = parseHeight(it.resolution)
            h == 0 || h <= maxHeight
        }
        val pool = if (within.isNotEmpty()) within else valid
        return pool.maxByOrNull { s ->
            val mp4Bonus = if (s.format?.suffix == "mp4") 100_000 else 0
            mp4Bonus + parseHeight(s.resolution) * 100
        }
    }

    suspend fun getSearchSuggestions(
        query: String,
        platform: SearchPlatform = SearchPlatform.YOUTUBE
    ): List<String> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        runCatching {
            ensureInitialized()
            val svc = serviceForPlatform(platform)
            svc.suggestionExtractor.suggestionList(clean)
                .filter { it.isNotBlank() }
                .distinct()
                .take(8)
        }.getOrDefault(emptyList())
    }

    private fun pickBestVideoOnly(streams: List<VideoStream>, maxHeight: Int): VideoStream? {
        val valid = streams.filter {
            it.isVideoOnly && !it.content.isNullOrBlank() && it.content.startsWith("http")
        }
        val nonAv1 = valid.filter { s ->
            val codec = s.codec.orEmpty().lowercase()
            !codec.startsWith("av01")
        }.ifEmpty { valid }
        val within = nonAv1.filter {
            val h = parseHeight(it.resolution)
            h == 0 || h <= maxHeight
        }
        val pool = if (within.isNotEmpty()) within else nonAv1
        return pool.maxByOrNull { s ->
            val codec = s.codec.orEmpty().lowercase()
            val h264Bonus = if (codec.startsWith("avc1")) 500_000 else 0
            val mp4Bonus = if (s.format?.suffix == "mp4") 100_000 else 0
            h264Bonus + mp4Bonus + parseHeight(s.resolution) * 100
        }
    }
}
