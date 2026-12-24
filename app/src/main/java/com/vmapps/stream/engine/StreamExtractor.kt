package com.vmapps.stream.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.vmapps.stream.data.DownloadOption
import com.yausername.ffmpeg.FFmpeg
import java.io.File
import java.util.UUID
import com.vmapps.stream.data.ResolvedStream
import com.vmapps.stream.data.SearchPlatform
import com.vmapps.stream.data.StreamQuality
import com.vmapps.stream.data.StreamSearchResult
import com.vmapps.stream.data.UrlHelper
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

object StreamExtractor {

    @Volatile
    private var initialized = false

    @Volatile
    private var ffmpegReady = false

    @Volatile
    private var ffmpegInitError: String? = null

    private val metadataCache = object : LinkedHashMap<String, Pair<String, Int>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Int>>?): Boolean =
            size > 8
    }

    fun clearCachedMetadata(url: String) {
        NewPipeEngine.clearCachedStream(url)
        synchronized(metadataCache) {
            metadataCache.remove(url.trim())
        }
    }

    fun playerClientLadder(context: Context): List<String?> {
        val ver = runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull()
        val jsUsed = JsEngineCheck.isUsed(context, ver)
        return listOf(
            if (jsUsed) "youtube:player_client=default,-tv_samsung" else null,
            "youtube:player_client=web_safari",
            "youtube:player_client=default,-web_embedded,-android_sdkless"
        )
    }

    fun isYouTubeUrl(url: String): Boolean {
        val u = url.lowercase()
        return "youtube.com" in u || "youtu.be" in u
    }

    fun ensureInitialized(context: Context): Result<Unit> {
        if (initialized) return Result.success(Unit)
        return synchronized(this) {
            if (initialized) return@synchronized Result.success(Unit)
            runCatching {
                YoutubeDL.getInstance().init(context.applicationContext)
                runCatching { FFmpeg.getInstance().init(context.applicationContext) }
                    .onSuccess {
                        ffmpegReady = true
                        ffmpegInitError = null
                    }
                    .onFailure { err ->
                        ffmpegReady = false
                        ffmpegInitError = err.message ?: err::class.java.simpleName
                    }
                initialized = true
            }
        }
    }

    suspend fun getYtDlpVersion(context: Context): String? = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val appCtx = context.applicationContext
        val direct = runCatching { YoutubeDL.getInstance().version(appCtx)?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (direct != null) return@withContext direct
        runCatching {
            val res = YoutubeDL.getInstance().execute(YoutubeDLRequest("--version"))
            res.out.trim().lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun updateYtDlp(context: Context): Result<YoutubeDL.UpdateStatus?> =
        withContext(Dispatchers.IO) {
            ensureInitialized(context).getOrElse { return@withContext Result.failure(it) }
            runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(
                    context.applicationContext,
                    YoutubeDL.UpdateChannel.STABLE
                )
            }
        }

    suspend fun searchByPlatform(
        context: Context,
        query: String,
        platform: SearchPlatform,
        limit: Int = 20
    ): Result<List<StreamSearchResult>> {
        return when (platform) {
            SearchPlatform.SOUNDCLOUD -> NewPipeEngine.searchSoundCloud(query, limit)
            SearchPlatform.YOUTUBE -> searchYouTube(context, query, limit)
        }
    }

    suspend fun searchYouTube(
        context: Context,
        query: String,
        limit: Int = 20
    ): Result<List<StreamSearchResult>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext Result.success(emptyList())

        // Fast pure-Java NewPipe search (~1s, no Python startup!)
        val npResult = NewPipeEngine.searchYouTube(cleanQuery, limit)
        if (npResult.isSuccess && !npResult.getOrNull().isNullOrEmpty()) {
            return@withContext npResult
        }

        // Fallback to yt-dlp only if NewPipe fails
        ensureInitialized(context).getOrElse { return@withContext npResult }

        runCatching {
            val request = YoutubeDLRequest("ytsearch$limit:$cleanQuery").apply {
                addOption("--dump-json")
                addOption("--flat-playlist")
                addOption("--no-warnings")
                addOption("--no-check-certificates")
                applyRuntimeOptions(context, playerClientArg = null, clearCache = false)
            }
            val response = YoutubeDL.getInstance().execute(request)
            val results = mutableListOf<StreamSearchResult>()
            response.out.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("{") }
                .forEach { line ->
                    val obj = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                    val id = obj.optString("id").ifBlank { return@forEach }
                    val rawUrl = obj.optString("url")
                    val watchUrl = when {
                        rawUrl.startsWith("http") -> rawUrl
                        else -> "https://www.youtube.com/watch?v=$id"
                    }
                    val title = obj.optString("title", id)
                    val uploader = obj.optString("uploader", obj.optString("channel", "YouTube"))
                    val duration = obj.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
                    val thumb = obj.optString("thumbnail").ifBlank { "https://i.ytimg.com/vi/$id/mqdefault.jpg" }
                    results.add(
                        StreamSearchResult(
                            id = id,
                            title = title,
                            uploader = uploader,
                            durationSec = duration,
                            url = watchUrl,
                            sourceHost = "YouTube",
                            thumbnailUrl = thumb
                        )
                    )
                }
            results
        }
    }

    suspend fun resolveStream(
        context: Context,
        url: String,
        quality: StreamQuality,
        audioOnly: Boolean,
        clientIndex: Int = 0,
        useCache: Boolean = true
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()

        // Fast pure-Java NewPipe extraction for YouTube & SoundCloud links
        val isSc = NewPipeEngine.isSoundCloudUrl(cleanUrl)
        if ((isYouTubeUrl(cleanUrl) || isSc) && clientIndex == 0) {
            val hadValidCache = useCache && NewPipeEngine.hasValidCachedStream(cleanUrl)
            val firstTry = withTimeoutOrNull(8_000L) {
                NewPipeEngine.resolveStream(cleanUrl, quality, audioOnly || isSc, useCache)
            }
            if (firstTry != null && firstTry.isSuccess) return@withContext firstTry
            // Retry fresh ONLY if we actually tried a cached entry (avoids double slow wait on new videos)
            if (hadValidCache) {
                NewPipeEngine.clearCachedStream(cleanUrl)
                val retryTry = withTimeoutOrNull(8_000L) {
                    NewPipeEngine.resolveStream(cleanUrl, quality, audioOnly || isSc, useCache = false)
                }
                if (retryTry != null && retryTry.isSuccess) return@withContext retryTry
            }
        }

        if (useCache) {
            val cached = synchronized(metadataCache) { metadataCache[cleanUrl] }
            if (cached != null) {
                val parsed = runCatching {
                    parseResolvedStream(cleanUrl, cached.first, quality, audioOnly, cached.second)
                }
                if (parsed.isSuccess) return@withContext parsed
            }
        }
        ensureInitialized(context).getOrElse { return@withContext Result.failure(it) }
        val isYt = isYouTubeUrl(cleanUrl)
        val ladder = if (isYt) playerClientLadder(context) else listOf(null)
        val safeStart = clientIndex.coerceIn(0, (ladder.size - 1).coerceAtLeast(0))

        var lastError: Throwable? = null
        for (idx in safeStart until ladder.size) {
            val clientArg = ladder[idx]
            val result = runCatching {
                val request = YoutubeDLRequest(url.trim()).apply {
                    addOption("--dump-single-json")
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--no-check-certificates")
                    applyRuntimeOptions(context, playerClientArg = clientArg, clearCache = idx > 0)
                }
                val response = withTimeoutOrNull(14_000L) {
                    YoutubeDL.getInstance().execute(request)
                } ?: error("Stream lookup timed out")
                val jsonLine = response.out.lineSequence()
                    .map { it.trim() }
                    .lastOrNull { it.startsWith("{") }
                    ?: error("No playable stream metadata returned")
                synchronized(metadataCache) {
                    metadataCache[cleanUrl] = jsonLine to idx
                }
                parseResolvedStream(cleanUrl, jsonLine, quality, audioOnly, idx)
            }
            if (result.isSuccess) return@withContext result
            lastError = result.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("Unable to resolve stream"))
    }

    suspend fun downloadSmart(
        context: Context,
        url: String,
        titleHint: String,
        option: DownloadOption,
        customTreeUri: String = "",
        preferMp3: Boolean = false,
        taskId: String = "",
        onProgress: (DownloadProgressUpdate) -> Unit
    ): Result<SavedDownload> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        val canUseNewPipe = isYouTubeUrl(cleanUrl) || NewPipeEngine.isSoundCloudUrl(cleanUrl)
        if (canUseNewPipe) {
            val npRes = DirectDownloader.downloadViaNewPipe(
                context = context,
                sourceUrl = cleanUrl,
                titleHint = titleHint,
                option = option,
                customTreeUri = customTreeUri,
                convertToMp3 = option.isAudio && preferMp3,
                taskId = taskId,
                onProgress = onProgress
            )
            if (npRes.isSuccess) return@withContext npRes
            // If cancelled by user, do not fall back to yt-dlp
            if (npRes.exceptionOrNull() is kotlinx.coroutines.CancellationException) {
                return@withContext npRes
            }
        }

        // Fallback to yt-dlp for Instagram / Facebook / X / Reddit / other direct links
        val ytRes = downloadMedia(context, cleanUrl, option, customTreeUri) { pct ->
            onProgress(
                DownloadProgressUpdate(
                    percent = pct,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    speedBytesPerSec = 0L
                )
            )
        }
        ytRes
    }

    suspend fun downloadMedia(
        context: Context,
        url: String,
        option: DownloadOption,
        customTreeUri: String = "",
        onProgress: (Int) -> Unit
    ): Result<SavedDownload> = withContext(Dispatchers.IO) {
        ensureInitialized(context).getOrElse { return@withContext Result.failure(it) }
        val appCtx = context.applicationContext
        val tempDir = File(appCtx.cacheDir, "vm_dl_temp").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        if (!ffmpegReady && option.isAudio) {
            val reason = ffmpegInitError ?: "FFmpeg not initialized"
            return@withContext Result.failure(IllegalStateException("FFmpeg unavailable: $reason"))
        }
        val isYt = isYouTubeUrl(url)
        val ladder = if (isYt) playerClientLadder(appCtx) else listOf(null)
        var lastError: Throwable? = null

        for (idx in ladder.indices) {
            val clientArg = ladder[idx]
            val attempt = runCatching {
                val request = YoutubeDLRequest(url.trim()).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--no-check-certificates")
                    addOption("--restrict-filenames")
                    addOption("-o", "${tempDir.absolutePath}/%(title).80s_${if (option.isAudio) "${option.audioBitrateK}k" else "${option.maxHeight}p"}.%(ext)s")
                    if (option.isAudio) {
                        addOption("-x")
                        addOption("--audio-format", "mp3")
                        addOption("--audio-quality", "${option.audioBitrateK}K")
                    } else {
                        val h = option.maxHeight
                        if (ffmpegReady) {
                            addOption("-f", "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best")
                            addOption("--merge-output-format", "mp4")
                        } else {
                            addOption("-f", "best[height<=$h]/best")
                        }
                    }
                    applyRuntimeOptions(appCtx, playerClientArg = clientArg, clearCache = idx > 0)
                }
                val processId = "vm-dl-${UUID.randomUUID()}"
                YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
                    onProgress(progress.toInt().coerceIn(0, 100))
                }
                val outputFile = tempDir.listFiles()
                    ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                    ?.maxByOrNull { it.lastModified() }
                    ?: error("Downloaded file not found")
                DirectDownloader.saveToPublicDownloads(appCtx, outputFile, if (option.isAudio) "audio/mpeg" else "video/mp4", option.label, customTreeUri)
            }
            if (attempt.isSuccess) {
                runCatching { tempDir.deleteRecursively() }
                onProgress(100)
                return@withContext attempt
            }
            lastError = attempt.exceptionOrNull()
        }
        runCatching { tempDir.deleteRecursively() }
        val rawMsg = lastError?.message?.trim().orEmpty()
        val detail = if (rawMsg.isNotBlank()) rawMsg.take(260) else "Download failed (unknown error)"
        Result.failure(IllegalStateException(detail))
    }

    private fun saveToPublicDownloads(context: Context, source: File, mimeType: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, source.name)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VM Stream")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Unable to create file in Downloads")
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Unable to write downloaded file")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val destDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "VM Stream"
            ).apply { mkdirs() }
            val dest = File(destDir, source.name)
            source.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
        }
    }

    private fun parseResolvedStream(
        url: String,
        jsonLine: String,
        quality: StreamQuality,
        audioOnly: Boolean,
        clientIndex: Int
    ): ResolvedStream {
        val root = JSONObject(jsonLine)
        val title = root.optString("title", UrlHelper.hostLabel(url))
        val uploader = root.optString("uploader", root.optString("channel", UrlHelper.hostLabel(url)))
        val duration = root.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
        val description = root.optString("description", "")
        val viewCount = root.optLong("view_count", -1L)
        val rawDate = root.optString("upload_date", "")
        val uploadDate = if (rawDate.length == 8 && rawDate.all { it.isDigit() }) {
            "${rawDate.substring(0, 4)}-${rawDate.substring(4, 6)}-${rawDate.substring(6, 8)}"
        } else {
            rawDate
        }
        val thumbnailUrl = root.optString("thumbnail", "")
        val uploaderUrl = root.optString("uploader_url", root.optString("channel_url", ""))
        val baseHeaders = parseHeaders(root.optJSONObject("http_headers"))
        val formats = root.optJSONArray("formats") ?: JSONArray()

        if (audioOnly) {
            val bestAudio = pickBestAudio(formats)
            val fallbackDirect = root.optString("url").takeIf { it.startsWith("http") }
            val streamUrl = bestAudio?.optString("url")?.takeIf { it.startsWith("http") }
                ?: fallbackDirect
                ?: error("No audio stream found")
            val aHeaders = baseHeaders + parseHeaders(bestAudio?.optJSONObject("http_headers"))
            return ResolvedStream(
                sourceUrl = url,
                title = title,
                uploader = uploader,
                durationSec = duration,
                videoUrl = null,
                audioUrl = streamUrl,
                isMerged = false,
                isAudioOnly = true,
                qualityLabel = "Audio",
                audioHeaders = aHeaders,
                sourceHost = UrlHelper.hostLabel(url),
                clientIndex = clientIndex,
                description = description,
                viewCount = viewCount,
                uploadDate = uploadDate,
                thumbnailUrl = thumbnailUrl,
                uploaderUrl = uploaderUrl
            )
        }

        val maxH = quality.maxHeight
        val progressive = pickBestProgressive(formats, maxH)
        val videoOnly = pickBestVideoOnly(formats, maxH)
        val audioOnlyFmt = pickBestAudio(formats)
        val fallbackProgUrl = progressive?.optString("url")?.takeIf { it.startsWith("http") }

        val progHeight = progressive?.optInt("height", 0) ?: 0
        val sepHeight = videoOnly?.optInt("height", 0) ?: 0
        val useSeparate = videoOnly != null && audioOnlyFmt != null &&
            (progressive == null || sepHeight > progHeight)

        if (useSeparate && videoOnly != null && audioOnlyFmt != null) {
            val vUrl = videoOnly.optString("url")
            val aUrl = audioOnlyFmt.optString("url")
            val vHeaders = baseHeaders + parseHeaders(videoOnly.optJSONObject("http_headers"))
            val aHeaders = baseHeaders + parseHeaders(audioOnlyFmt.optJSONObject("http_headers"))
            val qLabel = if (sepHeight > 0) "${sepHeight}p" else quality.key
            return ResolvedStream(
                sourceUrl = url,
                title = title,
                uploader = uploader,
                durationSec = duration,
                videoUrl = vUrl,
                audioUrl = aUrl,
                fallbackProgressiveUrl = fallbackProgUrl,
                isMerged = true,
                isAudioOnly = false,
                qualityLabel = qLabel,
                videoHeaders = vHeaders,
                audioHeaders = aHeaders,
                sourceHost = UrlHelper.hostLabel(url),
                clientIndex = clientIndex,
                description = description,
                viewCount = viewCount,
                uploadDate = uploadDate,
                thumbnailUrl = thumbnailUrl,
                uploaderUrl = uploaderUrl
            )
        }

        if (progressive != null) {
            val pUrl = progressive.optString("url")
            val pHeaders = baseHeaders + parseHeaders(progressive.optJSONObject("http_headers"))
            val qLabel = if (progHeight > 0) "${progHeight}p" else "Auto"
            return ResolvedStream(
                sourceUrl = url,
                title = title,
                uploader = uploader,
                durationSec = duration,
                videoUrl = pUrl,
                audioUrl = null,
                isMerged = false,
                isAudioOnly = false,
                qualityLabel = qLabel,
                videoHeaders = pHeaders,
                sourceHost = UrlHelper.hostLabel(url),
                clientIndex = clientIndex,
                description = description,
                viewCount = viewCount,
                uploadDate = uploadDate,
                thumbnailUrl = thumbnailUrl,
                uploaderUrl = uploaderUrl
            )
        }

        val directUrl = root.optString("url").takeIf { it.startsWith("http") }
            ?: error("No playable format found")
        return ResolvedStream(
            sourceUrl = url,
            title = title,
            uploader = uploader,
            durationSec = duration,
            videoUrl = directUrl,
            audioUrl = null,
            isMerged = false,
            isAudioOnly = false,
            qualityLabel = "Auto",
            videoHeaders = baseHeaders,
            sourceHost = UrlHelper.hostLabel(url),
            clientIndex = clientIndex,
            description = description,
            viewCount = viewCount,
            uploadDate = uploadDate,
            thumbnailUrl = thumbnailUrl,
            uploaderUrl = uploaderUrl
        )
    }

    private fun YoutubeDLRequest.applyRuntimeOptions(
        context: Context,
        playerClientArg: String?,
        clearCache: Boolean
    ) {
        if (clearCache) addOption("--rm-cache-dir")
        if (playerClientArg != null) addOption("--extractor-args", playerClientArg)
        VmTlsPluginInstaller.ensurePluginDir(context)?.let { dir ->
            addOption("--plugin-dirs", dir.absolutePath)
        }
        val ver = runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull()
        if (JsEngineCheck.isUsed(context, ver)) {
            JsEngineCheck.quickJsFile(context)?.let { qjs ->
                addOption("--js-runtimes", "quickjs:${qjs.absolutePath}")
            }
        }
    }

    private fun parseHeaders(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val map = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k)
            if (v.isNotBlank()) map[k] = v
        }
        return map
    }

    private fun isHttpPlayable(fmt: JSONObject): Boolean {
        val url = fmt.optString("url")
        if (!url.startsWith("http")) return false
        val proto = fmt.optString("protocol").lowercase()
        return proto.isEmpty() || proto == "https" || proto == "http"
    }

    private fun pickBestAudio(formats: JSONArray): JSONObject? {
        val candidates = mutableListOf<JSONObject>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            if (!isHttpPlayable(f)) continue
            val acodec = f.optString("acodec", "none")
            val vcodec = f.optString("vcodec", "none")
            if (acodec != "none" && vcodec == "none") {
                candidates.add(f)
            }
        }
        return candidates.maxByOrNull { f ->
            val extBonus = if (f.optString("ext") in listOf("m4a", "mp4", "mp3", "aac")) 500 else 0
            extBonus + f.optDouble("abr", 0.0).toInt() + f.optDouble("tbr", 0.0).toInt()
        }
    }

    private fun pickBestVideoOnly(formats: JSONArray, maxHeight: Int): JSONObject? {
        val candidates = mutableListOf<JSONObject>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            if (!isHttpPlayable(f)) continue
            val vcodec = f.optString("vcodec", "none").lowercase()
            val acodec = f.optString("acodec", "none")
            val height = f.optInt("height", 0)
            if (vcodec != "none" && acodec == "none" && height > 0 && !vcodec.startsWith("av01")) {
                candidates.add(f)
            }
        }
        val withinCap = candidates.filter { it.optInt("height", 0) <= maxHeight }
        val pool = if (withinCap.isNotEmpty()) withinCap else candidates
        return pool.maxByOrNull { f ->
            val vcodec = f.optString("vcodec", "").lowercase()
            val h264Bonus = if (vcodec.startsWith("avc1")) 500_000 else 0
            val mp4Bonus = if (f.optString("ext") == "mp4") 100_000 else 0
            h264Bonus + mp4Bonus + (f.optInt("height", 0) * 100) + f.optDouble("tbr", 0.0).toInt()
        }
    }

    private fun pickBestProgressive(formats: JSONArray, maxHeight: Int): JSONObject? {
        val candidates = mutableListOf<JSONObject>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            if (!isHttpPlayable(f)) continue
            val vcodec = f.optString("vcodec", "none")
            val acodec = f.optString("acodec", "none")
            if (vcodec != "none" && acodec != "none") {
                candidates.add(f)
            }
        }
        val withinCap = candidates.filter {
            val h = it.optInt("height", 0)
            h == 0 || h <= maxHeight
        }
        val pool = if (withinCap.isNotEmpty()) withinCap else candidates
        return pool.maxByOrNull { f ->
            val mp4Bonus = if (f.optString("ext") == "mp4") 100_000 else 0
            mp4Bonus + (f.optInt("height", 0) * 100) + f.optDouble("tbr", 0.0).toInt()
        }
    }
}
