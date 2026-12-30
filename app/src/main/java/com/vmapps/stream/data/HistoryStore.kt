package com.vmapps.stream.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class SavedStreamItem(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val sourceHost: String,
    val isAudioOnly: Boolean = false,
    val thumbnailUrl: String = "",
    val watchedAtMs: Long = 0L,
    val lastPositionMs: Long = 0L
)

class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _history = MutableStateFlow(loadList(KEY_HISTORY))
    val history: StateFlow<List<SavedStreamItem>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow(loadList(KEY_FAVORITES))
    val favorites: StateFlow<List<SavedStreamItem>> = _favorites.asStateFlow()

    private fun canonicalMediaKey(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return trimmed.lowercase()
        val host = (uri.host ?: "").lowercase().removePrefix("www.").removePrefix("m.")
        val path = (uri.path ?: "").trimEnd('/')
        if (host.endsWith("youtu.be")) {
            val id = path.removePrefix("/").substringBefore("/")
            if (id.isNotBlank()) return "yt:$id"
        }
        if (host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")) {
            val query = uri.rawQuery.orEmpty()
            val vParam = query.split('&')
                .firstOrNull { it.startsWith("v=") }
                ?.substringAfter("v=")
                ?.takeIf { it.isNotBlank() }
            if (vParam != null) return "yt:$vParam"
            val seg = path.split('/').filter { it.isNotBlank() }
            if (seg.size >= 2 && (seg[0] == "shorts" || seg[0] == "embed" || seg[0] == "live")) {
                return "yt:${seg[1]}"
            }
        }
        return "$host$path".lowercase()
    }

    fun addToHistory(item: SavedStreamItem) {
        val key = canonicalMediaKey(item.url)
        val existingPos = _history.value.firstOrNull { canonicalMediaKey(it.url) == key }?.lastPositionMs ?: 0L
        val merged = if (item.lastPositionMs > 0L) item else item.copy(lastPositionMs = existingPos)
        val updated = listOf(merged) + _history.value.filterNot { canonicalMediaKey(it.url) == key }
        _history.value = updated
        saveList(KEY_HISTORY, updated)
    }

    fun getSavedPosition(url: String): Long {
        val key = canonicalMediaKey(url)
        return _history.value.firstOrNull { canonicalMediaKey(it.url) == key }?.lastPositionMs ?: 0L
    }

    fun updateProgress(url: String, positionMs: Long, durationSec: Long) {
        val key = canonicalMediaKey(url)
        val idx = _history.value.indexOfFirst { canonicalMediaKey(it.url) == key }
        if (idx < 0) return
        val durMs = durationSec * 1000L
        val finished = durMs > 0L && (positionMs >= durMs - 10_000L || positionMs.toFloat() / durMs.toFloat() >= 0.95f)
        val storedPos = if (finished) 0L else positionMs.coerceAtLeast(0L)
        val cur = _history.value[idx]
        if (cur.lastPositionMs == storedPos) return
        val updated = _history.value.toMutableList()
        updated[idx] = cur.copy(lastPositionMs = storedPos, watchedAtMs = System.currentTimeMillis())
        _history.value = updated
        saveList(KEY_HISTORY, updated)
    }

    fun removeFromHistory(url: String) {
        val key = canonicalMediaKey(url)
        val updated = _history.value.filterNot { canonicalMediaKey(it.url) == key }
        _history.value = updated
        saveList(KEY_HISTORY, updated)
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    fun toggleFavorite(item: SavedStreamItem) {
        val key = canonicalMediaKey(item.url)
        val exists = _favorites.value.any { canonicalMediaKey(it.url) == key }
        val updated = if (exists) {
            _favorites.value.filterNot { canonicalMediaKey(it.url) == key }
        } else {
            listOf(item) + _favorites.value.filterNot { canonicalMediaKey(it.url) == key }
        }
        _favorites.value = updated
        saveList(KEY_FAVORITES, updated)
    }

    fun isFavorite(url: String): Boolean {
        val key = canonicalMediaKey(url)
        return _favorites.value.any { canonicalMediaKey(it.url) == key }
    }

    private fun loadList(key: String): List<SavedStreamItem> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url")
                    if (url.isBlank()) continue
                    add(
                        SavedStreamItem(
                            url = url,
                            title = o.optString("title", url),
                            uploader = o.optString("uploader", ""),
                            durationSec = o.optLong("durationSec", 0L),
                            sourceHost = o.optString("sourceHost", "Web"),
                            isAudioOnly = o.optBoolean("isAudioOnly", false),
                            thumbnailUrl = o.optString("thumbnailUrl", ""),
                            watchedAtMs = o.optLong("watchedAtMs", 0L),
                            lastPositionMs = o.optLong("lastPositionMs", 0L)
                        )
                    )
                }
            }.distinctBy { canonicalMediaKey(it.url) }
        }.getOrDefault(emptyList())
    }

    private fun saveList(key: String, list: List<SavedStreamItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("url", item.url)
                    put("title", item.title)
                    put("uploader", item.uploader)
                    put("durationSec", item.durationSec)
                    put("sourceHost", item.sourceHost)
                    put("isAudioOnly", item.isAudioOnly)
                    put("thumbnailUrl", item.thumbnailUrl)
                    put("watchedAtMs", item.watchedAtMs)
                    put("lastPositionMs", item.lastPositionMs)
                }
            )
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    fun loadDownloads(): List<DownloadTask> {
        val raw = prefs.getString(KEY_DOWNLOADS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                    val optName = o.optString("option", DownloadOption.VIDEO_720.name)
                    val option = runCatching { DownloadOption.valueOf(optName) }
                        .getOrDefault(DownloadOption.VIDEO_720)
                    val stageName = o.optString("stage", DownloadStage.DONE.name)
                    val rawStage = runCatching { DownloadStage.valueOf(stageName) }
                        .getOrDefault(DownloadStage.PAUSED)
                    val safeStage = when (rawStage) {
                        DownloadStage.QUEUED, DownloadStage.DOWNLOADING, DownloadStage.MUXING -> DownloadStage.PAUSED
                        else -> rawStage
                    }
                    add(
                        DownloadTask(
                            id = id,
                            title = o.optString("title", ""),
                            sourceUrl = o.optString("sourceUrl", ""),
                            thumbnailUrl = o.optString("thumbnailUrl", ""),
                            option = option,
                            qualityTag = o.optString("qualityTag", option.label),
                            stage = safeStage,
                            progressPct = o.optInt("progressPct", 0),
                            downloadedBytes = o.optLong("downloadedBytes", 0L),
                            totalBytes = o.optLong("totalBytes", -1L),
                            savedUri = o.optString("savedUri", "").takeIf { it.isNotBlank() },
                            savedFileName = o.optString("savedFileName", "").takeIf { it.isNotBlank() },
                            mimeType = o.optString("mimeType", if (option.isAudio) "audio/mp4" else "video/mp4"),
                            errorMessage = o.optString("errorMessage", "").takeIf { it.isNotBlank() },
                            notificationId = o.optInt("notificationId", 0),
                            preferMp3 = o.optBoolean("preferMp3", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDownloads(list: List<DownloadTask>) {
        val arr = JSONArray()
        list.take(200).forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("sourceUrl", t.sourceUrl)
                    put("thumbnailUrl", t.thumbnailUrl)
                    put("option", t.option.name)
                    put("qualityTag", t.qualityTag)
                    put("stage", t.stage.name)
                    put("progressPct", t.progressPct)
                    put("downloadedBytes", t.downloadedBytes)
                    put("totalBytes", t.totalBytes)
                    put("savedUri", t.savedUri.orEmpty())
                    put("savedFileName", t.savedFileName.orEmpty())
                    put("mimeType", t.mimeType)
                    put("errorMessage", t.errorMessage.orEmpty())
                    put("notificationId", t.notificationId)
                    put("preferMp3", t.preferMp3)
                }
            )
        }
        prefs.edit().putString(KEY_DOWNLOADS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "vm_stream_library"
        private const val KEY_HISTORY = "recent_history"
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_DOWNLOADS = "downloads_history"
    }
}
