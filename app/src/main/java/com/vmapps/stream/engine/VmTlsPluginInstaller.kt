package com.vmapps.stream.engine

import android.content.Context
import java.io.File

object VmTlsPluginInstaller {
    private const val ASSET_FILE = "yt-dlp-plugins/vmstream/yt_dlp_plugins/extractor/vm_tls_compat.py"
    private const val TARGET_DIR_NAME = "vm_ytdlp_plugins"
    private const val TARGET_REL_PATH = "vmstream/yt_dlp_plugins/extractor/vm_tls_compat.py"

    @Volatile
    private var cachedRoot: File? = null

    fun ensurePluginDir(context: Context): File? {
        cachedRoot?.takeIf { it.isDirectory }?.let { return it }
        return synchronized(this) {
            cachedRoot?.takeIf { it.isDirectory }?.let { return@synchronized it }
            runCatching {
                val root = File(context.filesDir, TARGET_DIR_NAME)
                val dest = File(root, TARGET_REL_PATH)
                dest.parentFile?.mkdirs()
                context.assets.open(ASSET_FILE).use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                cachedRoot = root
                root
            }.getOrNull()
        }
    }
}
