package com.vmapps.stream.engine

import android.content.Context
import com.vmapps.stream.BuildConfig
import com.vmapps.stream.ui.components.ThumbnailCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object CacheCleaner {

    private const val MAX_CACHE_BYTES = 20L * 1024L * 1024L     // 20 MB strict rolling ceiling
    private const val TARGET_CACHE_BYTES = 10L * 1024L * 1024L  // Trim back down to 10 MB
    private const val TEMP_MAX_AGE_MS = 15L * 60L * 1000L       // 15 min for abandoned download scratch dirs
    private val APK_BUILD_REGEX = Regex("""-b(\d+)\.apk(\.part)?$""")

    private fun isNewerPendingApk(file: File): Boolean {
        if (!file.name.endsWith(".apk") && !file.name.endsWith(".apk.part")) return false
        val buildCode = APK_BUILD_REGEX.find(file.name)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return buildCode != null && buildCode > BuildConfig.VERSION_CODE
    }

    suspend fun trimIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = context.applicationContext.cacheDir ?: return@runCatching
            val now = System.currentTimeMillis()

            // 1. Remove abandoned download temp directories older than 15 minutes
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory && (child.name.startsWith("vm_dl_") || child.name == "vm_dl_temp")) {
                    if (now - child.lastModified() > TEMP_MAX_AGE_MS) {
                        runCatching { child.deleteRecursively() }
                    }
                }
            }

            // 2. Always remove already-installed or older update APKs (keep only a newer pending APK)
            val updatesDir = File(cacheDir, "updates")
            if (updatesDir.exists()) {
                updatesDir.listFiles()?.forEach { file ->
                    if (file.isFile && !isNewerPendingApk(file)) {
                        runCatching { file.delete() }
                    }
                }
            }

            // 3. Enforce 20 MB rolling cap (LRU delete oldest files down to 10 MB)
            val allFiles = mutableListOf<File>()
            collectFiles(cacheDir, allFiles)
            var totalBytes = allFiles.sumOf { it.length() }
            if (totalBytes <= MAX_CACHE_BYTES) return@runCatching

            val candidates = allFiles
                .filterNot { isNewerPendingApk(it) }
                .sortedBy { it.lastModified() }

            for (file in candidates) {
                if (totalBytes <= TARGET_CACHE_BYTES) break
                val sz = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    totalBytes -= sz
                }
            }
        }
    }

    suspend fun getCacheSizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = context.applicationContext.cacheDir ?: return@runCatching 0L
            val allFiles = mutableListOf<File>()
            collectFiles(cacheDir, allFiles)
            allFiles.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    suspend fun clearAllCache(context: Context): Long = withContext(Dispatchers.IO) {
        runCatching {
            NewPipeEngine.clearAllCachedStreams()
            StreamExtractor.clearAllCachedMetadata()
            ThumbnailCache.clear()
            val cacheDir = context.applicationContext.cacheDir ?: return@runCatching 0L
            val allFiles = mutableListOf<File>()
            collectFiles(cacheDir, allFiles)
            for (file in allFiles) {
                if (!isNewerPendingApk(file)) {
                    runCatching { file.delete() }
                }
            }
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory && child.listFiles().isNullOrEmpty()) {
                    runCatching { child.delete() }
                }
            }
            val remaining = mutableListOf<File>()
            collectFiles(cacheDir, remaining)
            remaining.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    private fun collectFiles(dir: File, out: MutableList<File>) {
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) {
                collectFiles(f, out)
            } else if (f.isFile) {
                out.add(f)
            }
        }
    }
}
