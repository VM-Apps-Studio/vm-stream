package com.vmapps.stream.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.vmapps.stream.data.DownloadOption
import com.vmapps.stream.data.DownloadStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.UUID

data class DownloadProgressUpdate(
    val percent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val stage: DownloadStage = DownloadStage.DOWNLOADING
)

data class SavedDownload(
    val uriString: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val qualityTag: String
)

object DirectDownloader {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val CHUNK_SIZE = 2L * 1024L * 1024L // 2 MB Range chunks to avoid YouTube throttling
    private const val BUFFER_SIZE = 32 * 1024

    suspend fun downloadViaNewPipe(
        context: Context,
        sourceUrl: String,
        titleHint: String,
        option: DownloadOption,
        customTreeUri: String = "",
        convertToMp3: Boolean = false,
        taskId: String = "",
        onProgress: (DownloadProgressUpdate) -> Unit
    ): Result<SavedDownload> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val dirKey = taskId.ifBlank { UUID.randomUUID().toString() }
        val tempDir = File(appCtx.cacheDir, "vm_dl_$dirKey").apply { mkdirs() }
        var shouldDeleteTemp = true
        try {
            val target = NewPipeEngine.resolveDownloadTarget(sourceUrl, option)
                .getOrElse { return@withContext Result.failure(it) }

            val safeTitle = sanitizeFileName(target.title.ifBlank { titleHint.ifBlank { "VM_Stream" } })

            if (option.isAudio) {
                val ext = target.audioExt.ifBlank { "m4a" }
                val rawFile = File(tempDir, "${safeTitle}_${option.audioBitrateK}k.$ext")
                downloadFile(target.audioUrl, rawFile) { done, total, speed ->
                    val pct = if (total > 0) ((done * 100L) / total).toInt().coerceIn(0, 95) else 0
                    onProgress(DownloadProgressUpdate(pct, done, total, speed, DownloadStage.DOWNLOADING))
                }
                if (!rawFile.exists() || rawFile.length() == 0L) {
                    error("Audio download produced empty file")
                }
                var finalFile = rawFile
                var finalMime = if (ext == "mp3") "audio/mpeg" else "audio/mp4"
                var finalTag = "${option.label} · ${ext.uppercase()}"
                if (convertToMp3 && ext != "mp3") {
                    onProgress(
                        DownloadProgressUpdate(96, rawFile.length(), rawFile.length(), 0L, DownloadStage.MUXING)
                    )
                    val mp3Out = File(tempDir, "${safeTitle}_${option.audioBitrateK}k.mp3")
                    val converted = convertAudioToMp3Local(appCtx, rawFile, mp3Out, option.audioBitrateK)
                    if (converted && mp3Out.exists() && mp3Out.length() > 1_000L) {
                        finalFile = mp3Out
                        finalMime = "audio/mpeg"
                        finalTag = "${option.label} · MP3"
                    }
                }
                val saved = saveToPublicDownloads(appCtx, finalFile, finalMime, finalTag, customTreeUri)
                onProgress(
                    DownloadProgressUpdate(100, saved.sizeBytes, saved.sizeBytes, 0L, DownloadStage.DONE)
                )
                return@withContext Result.success(saved)
            }

            // Video download: either direct progressive MP4 or videoOnly + audioOnly muxed with MediaMuxer
            if (!target.needsMux && !target.videoUrl.isNullOrBlank()) {
                val outFile = File(tempDir, "${safeTitle}_${target.qualityTag.replace(" ", "_")}.mp4")
                downloadFile(target.videoUrl, outFile) { done, total, speed ->
                    val pct = if (total > 0) ((done * 100L) / total).toInt().coerceIn(0, 99) else 0
                    onProgress(DownloadProgressUpdate(pct, done, total, speed, DownloadStage.DOWNLOADING))
                }
                if (!outFile.exists() || outFile.length() == 0L) {
                    error("Video download produced empty file")
                }
                val saved = saveToPublicDownloads(appCtx, outFile, "video/mp4", target.qualityTag, customTreeUri)
                onProgress(
                    DownloadProgressUpdate(100, saved.sizeBytes, saved.sizeBytes, 0L, DownloadStage.DONE)
                )
                return@withContext Result.success(saved)
            }

            // Separate video + audio: download both then mux locally via MediaMuxer (zero FFmpeg needed)
            val vUrl = target.videoUrl ?: error("No video stream URL available")
            val aUrl = target.audioUrl
            val vFile = File(tempDir, "video_part.mp4")
            val aFile = File(tempDir, "audio_part.m4a")
            val mergedFile = File(tempDir, "${safeTitle}_${target.qualityTag.replace(" ", "_")}.mp4")

            val estVideoTotal = fetchContentLength(vUrl)
            val estAudioTotal = fetchContentLength(aUrl)
            val combinedTotal = if (estVideoTotal > 0 && estAudioTotal > 0) estVideoTotal + estAudioTotal else -1L

            var videoDownloaded = 0L
            downloadFile(vUrl, vFile) { done, total, speed ->
                videoDownloaded = done
                val denom = if (combinedTotal > 0) combinedTotal else if (total > 0) (total * 5) / 4 else -1L
                val pct = if (denom > 0) ((done * 95L) / denom).toInt().coerceIn(0, 78) else 0
                onProgress(DownloadProgressUpdate(pct, done, denom, speed, DownloadStage.DOWNLOADING))
            }

            downloadFile(aUrl, aFile) { done, _, speed ->
                val cur = videoDownloaded + done
                val pct = if (combinedTotal > 0) {
                    ((cur * 95L) / combinedTotal).toInt().coerceIn(78, 95)
                } else {
                    88
                }
                onProgress(DownloadProgressUpdate(pct, cur, combinedTotal, speed, DownloadStage.DOWNLOADING))
            }

            onProgress(
                DownloadProgressUpdate(
                    percent = 96,
                    downloadedBytes = vFile.length() + aFile.length(),
                    totalBytes = vFile.length() + aFile.length(),
                    speedBytesPerSec = 0L,
                    stage = DownloadStage.MUXING
                )
            )

            val muxResult = runCatching { muxMp4(vFile, aFile, mergedFile) }
            if (muxResult.isFailure || !mergedFile.exists() || mergedFile.length() == 0L) {
                // Fallback to progressive URL if available
                val fb = target.fallbackProgressiveUrl
                if (!fb.isNullOrBlank()) {
                    val fbFile = File(tempDir, "${safeTitle}_fallback.mp4")
                    downloadFile(fb, fbFile) { done, total, speed ->
                        val pct = if (total > 0) ((done * 100L) / total).toInt().coerceIn(0, 99) else 50
                        onProgress(DownloadProgressUpdate(pct, done, total, speed, DownloadStage.DOWNLOADING))
                    }
                    val saved = saveToPublicDownloads(appCtx, fbFile, "video/mp4", "MP4", customTreeUri)
                    onProgress(DownloadProgressUpdate(100, saved.sizeBytes, saved.sizeBytes, 0L, DownloadStage.DONE))
                    return@withContext Result.success(saved)
                }
                error(muxResult.exceptionOrNull()?.message ?: "Failed to merge video and audio")
            }

            val saved = saveToPublicDownloads(appCtx, mergedFile, "video/mp4", target.qualityTag, customTreeUri)
            onProgress(
                DownloadProgressUpdate(100, saved.sizeBytes, saved.sizeBytes, 0L, DownloadStage.DONE)
            )
            Result.success(saved)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            // Keep partial downloaded bytes so Resume continues from where it stopped
            shouldDeleteTemp = false
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            if (shouldDeleteTemp) {
                runCatching { tempDir.deleteRecursively() }
            }
        }
    }

    private suspend fun fetchContentLength(urlStr: String): Long {
        return runCatching {
            val conn = openConnection(urlStr, method = "HEAD")
            try {
                val len = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) conn.contentLengthLong else conn.contentLength.toLong()
                if (len > 0) len else -1L
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(-1L)
    }

    private suspend fun downloadFile(
        urlStr: String,
        dest: File,
        onBytes: (downloaded: Long, total: Long, speedBps: Long) -> Unit
    ) {
        val ctx = currentCoroutineContext()
        val totalLength = fetchContentLength(urlStr)
        val useChunked = totalLength > CHUNK_SIZE && "googlevideo.com" in urlStr.lowercase()

        val existingBytes = if (dest.exists() && dest.length() > 0L) dest.length() else 0L
        if (totalLength > 0L && existingBytes >= totalLength) {
            onBytes(totalLength, totalLength, 0L)
            return
        }
        val canResume = existingBytes > 0L && totalLength > existingBytes
        var downloaded = if (canResume) existingBytes else 0L
        var lastReportTime = System.currentTimeMillis()
        var lastReportBytes = downloaded
        var currentSpeed = 0L

        FileOutputStream(dest, canResume).use { out ->
            if (useChunked) {
                var start = if (canResume) existingBytes else 0L
                while (start < totalLength) {
                    ctx.ensureActive()
                    val end = (start + CHUNK_SIZE - 1L).coerceAtMost(totalLength - 1L)
                    val conn = openConnection(urlStr, range = "bytes=$start-$end")
                    try {
                        val code = conn.responseCode
                        if (code !in listOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL)) {
                            error("HTTP $code while downloading stream")
                        }
                        conn.inputStream.use { input ->
                            val buf = ByteArray(BUFFER_SIZE)
                            while (true) {
                                ctx.ensureActive()
                                val n = input.read(buf)
                                if (n == -1) break
                                out.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                val dt = now - lastReportTime
                                if (dt >= 250L) {
                                    currentSpeed = ((downloaded - lastReportBytes) * 1000L) / dt.coerceAtLeast(1L)
                                    lastReportTime = now
                                    lastReportBytes = downloaded
                                    onBytes(downloaded, totalLength, currentSpeed)
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                    start = end + 1L
                }
            } else {
                val conn = openConnection(
                    urlStr,
                    range = if (canResume) "bytes=$existingBytes-" else null
                )
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        error("HTTP $code while downloading stream")
                    }
                    val reportedTotal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        conn.contentLengthLong
                    } else {
                        conn.contentLength.toLong()
                    }.takeIf { it > 0 } ?: totalLength

                    conn.inputStream.use { input ->
                        val buf = ByteArray(BUFFER_SIZE)
                        while (true) {
                            ctx.ensureActive()
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            val dt = now - lastReportTime
                            if (dt >= 250L) {
                                currentSpeed = ((downloaded - lastReportBytes) * 1000L) / dt.coerceAtLeast(1L)
                                lastReportTime = now
                                lastReportBytes = downloaded
                                onBytes(downloaded, reportedTotal, currentSpeed)
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
        onBytes(downloaded, if (totalLength > 0) totalLength else downloaded, currentSpeed)
    }

    private fun openConnection(
        urlStr: String,
        method: String = "GET",
        range: String? = null
    ): HttpURLConnection {
        var current = urlStr
        repeat(5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
                if (range != null) setRequestProperty("Range", range)
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (!loc.isNullOrBlank()) {
                    current = loc
                } else {
                    error("Redirect without Location header")
                }
            } else {
                return conn
            }
        }
        error("Too many redirects while downloading")
    }

    private fun muxMp4(videoFile: File, audioFile: File, outputFile: File) {
        val vExtractor = MediaExtractor()
        val aExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            vExtractor.setDataSource(videoFile.absolutePath)
            aExtractor.setDataSource(audioFile.absolutePath)

            val vTrackIndex = findTrack(vExtractor, "video/")
            val aTrackIndex = findTrack(aExtractor, "audio/")
            if (vTrackIndex < 0) error("No video track found to merge")

            vExtractor.selectTrack(vTrackIndex)
            val vFormat = vExtractor.getTrackFormat(vTrackIndex)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxVideoTrack = muxer.addTrack(vFormat)

            var muxAudioTrack = -1
            if (aTrackIndex >= 0) {
                aExtractor.selectTrack(aTrackIndex)
                val aFormat = aExtractor.getTrackFormat(aTrackIndex)
                muxAudioTrack = muxer.addTrack(aFormat)
            }

            muxer.start()

            val buffer = ByteBuffer.allocate(1 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()

            copySamples(vExtractor, muxer, muxVideoTrack, buffer, info)
            if (muxAudioTrack >= 0) {
                copySamples(aExtractor, muxer, muxAudioTrack, buffer, info)
            }
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { vExtractor.release() }
            runCatching { aExtractor.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outTrack: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo
    ) {
        while (true) {
            info.offset = 0
            info.size = extractor.readSampleData(buffer, 0)
            if (info.size < 0) break
            info.presentationTimeUs = extractor.sampleTime
            info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(outTrack, buffer, info)
            extractor.advance()
        }
    }

    fun saveToPublicDownloads(
        context: Context,
        source: File,
        mimeType: String,
        qualityTag: String = "",
        customTreeUri: String = ""
    ): SavedDownload {
        val sizeBytes = source.length()
        if (customTreeUri.isNotBlank()) {
            val savedCustom = runCatching {
                val treeUri = Uri.parse(customTreeUri)
                val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
                val createdUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    mimeType,
                    source.name
                ) ?: error("Unable to create file in selected folder")
                context.contentResolver.openOutputStream(createdUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Unable to write to selected folder")
                SavedDownload(
                    uriString = createdUri.toString(),
                    fileName = source.name,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    qualityTag = qualityTag
                )
            }.getOrNull()
            if (savedCustom != null) return savedCustom
        }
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
            return SavedDownload(
                uriString = uri.toString(),
                fileName = source.name,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                qualityTag = qualityTag
            )
        } else {
            @Suppress("DEPRECATION")
            val destDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "VM Stream"
            ).apply { mkdirs() }
            val dest = File(destDir, source.name)
            source.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            val uri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            }.getOrElse { Uri.fromFile(dest) }
            return SavedDownload(
                uriString = uri.toString(),
                fileName = dest.name,
                mimeType = mimeType,
                sizeBytes = dest.length(),
                qualityTag = qualityTag
            )
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("""[\\/:*?"<>|\r\n\t]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(70)
        return cleaned.ifBlank { "VM_Stream_${System.currentTimeMillis()}" }
    }

    private fun convertAudioToMp3Local(
        context: Context,
        inputFile: File,
        outputFile: File,
        bitrateK: Int
    ): Boolean {
        return runCatching {
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val pkgRoot = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg")
            val candidates = listOf(
                File(pkgRoot, "usr/bin/ffmpeg"),
                File(nativeDir, "libffmpeg.so")
            )
            val bin = candidates.firstOrNull { it.exists() && it.canExecute() }
                ?: candidates.firstOrNull { it.exists() }
                ?: return false
            val pb = ProcessBuilder(
                bin.absolutePath,
                "-y",
                "-i", inputFile.absolutePath,
                "-vn",
                "-codec:a", "libmp3lame",
                "-b:a", "${bitrateK}k",
                outputFile.absolutePath
            )
            val libPaths = listOf(
                File(pkgRoot, "usr/lib").absolutePath,
                nativeDir.absolutePath
            ).joinToString(":")
            pb.environment()["LD_LIBRARY_PATH"] = libPaths
            pb.redirectErrorStream(true)
            val proc = pb.start()
            proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor() == 0 && outputFile.exists() && outputFile.length() > 1_000L
        }.getOrDefault(false)
    }
}
