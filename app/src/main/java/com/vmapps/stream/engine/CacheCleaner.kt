package com.vmapps.stream.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object CacheCleaner {

    private const val MAX_CACHE_BYTES = 50L * 1024L * 1024L     // 50 MB hard ceiling
    private const val TARGET_CACHE_BYTES = 35L * 1024L * 1024L  // Trim back down to 35 MB
    private const val TEMP_MAX_AGE_MS = 60L * 60L * 1000L       // 1 hour for abandoned download scratch dirs

    suspend fun trimIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = context.applicationContext.cacheDir ?: return@runCatching
            val now = System.currentTimeMillis()

            // 1. Remove abandoned download temp directories older than 1 hour
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory && (child.name.startsWith("vm_dl_") || child.name == "vm_dl_temp")) {
                    if (now - child.lastModified() > TEMP_MAX_AGE_MS) {
                        runCatching { child.deleteRecursively() }
                    }
                }
            }

            // 2. Enforce 50 MB hard cap (LRU delete oldest non-update files down to 35 MB)
            val allFiles = mutableListOf<File>()
            collectFiles(cacheDir, allFiles)
            var totalBytes = allFiles.sumOf { it.length() }
            if (totalBytes <= MAX_CACHE_BYTES) return@runCatching

            val candidates = allFiles
                .filterNot { it.name.endsWith(".apk") }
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
