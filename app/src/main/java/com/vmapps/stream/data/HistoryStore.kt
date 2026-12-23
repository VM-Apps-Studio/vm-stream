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
    val watchedAtMs: Long = 0L
)

class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _history = MutableStateFlow(loadList(KEY_HISTORY))
    val history: StateFlow<List<SavedStreamItem>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow(loadList(KEY_FAVORITES))
    val favorites: StateFlow<List<SavedStreamItem>> = _favorites.asStateFlow()

    fun addToHistory(item: SavedStreamItem) {
        val updated = listOf(item) + _history.value.filterNot { it.url == item.url }
        _history.value = updated
        saveList(KEY_HISTORY, updated)
    }

    fun removeFromHistory(url: String) {
        val updated = _history.value.filterNot { it.url == url }
        _history.value = updated
        saveList(KEY_HISTORY, updated)
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    fun toggleFavorite(item: SavedStreamItem) {
        val exists = _favorites.value.any { it.url == item.url }
        val updated = if (exists) {
            _favorites.value.filterNot { it.url == item.url }
        } else {
            listOf(item) + _favorites.value.filterNot { it.url == item.url }
        }
        _favorites.value = updated
        saveList(KEY_FAVORITES, updated)
    }

    fun isFavorite(url: String): Boolean = _favorites.value.any { it.url == url }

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
                            watchedAtMs = o.optLong("watchedAtMs", 0L)
                        )
                    )
                }
            }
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
                }
            )
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "vm_stream_library"
        private const val KEY_HISTORY = "recent_history"
        private const val KEY_FAVORITES = "favorites"

    }
}
