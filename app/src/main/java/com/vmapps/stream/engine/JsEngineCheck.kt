package com.vmapps.stream.engine

import android.content.Context
import java.io.File

object JsEngineCheck {
    private const val LIB_NAME = "libqjs.so"
    private const val PROBE_TIMEOUT_MS = 3000L
    private val FIRST_WITH_JS_RUNTIMES = listOf(2025, 11, 12)
    private val VERSION_REGEX = Regex("(?m)^QuickJS(?:-ng)?\\s+version\\s+\\S+")

    enum class Status { READY, MISSING, BLOCKED }

    @Volatile
    private var cachedStatus: Status? = null

    fun quickJsFile(context: Context): File? = runCatching {
        val dir = context.applicationInfo.nativeLibraryDir ?: return null
        File(dir, LIB_NAME).takeIf { it.isFile && it.canExecute() }
    }.getOrNull()

    fun status(context: Context): Status {
        cachedStatus?.let { return it }
        synchronized(this) {
            cachedStatus?.let { return it }
            val file = quickJsFile(context)
            val result = when {
                file == null -> Status.MISSING
                runProbe(file) -> Status.READY
                else -> Status.BLOCKED
            }
            cachedStatus = result
            return result
        }
    }

    fun isWorking(context: Context): Boolean = status(context) == Status.READY

    fun knowsJsRuntimesOption(ytDlpVersion: String?): Boolean {
        val parts = ytDlpVersion?.trim()?.split('.') ?: return false
        if (parts.size < 3) return false
        val nums = parts.take(3).map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: return false }
        for (i in 0 until 3) {
            if (nums[i] != FIRST_WITH_JS_RUNTIMES[i]) return nums[i] > FIRST_WITH_JS_RUNTIMES[i]
        }
        return true
    }

    fun isUsed(context: Context, ytDlpVersion: String?): Boolean =
        knowsJsRuntimesOption(ytDlpVersion) && isWorking(context)

    private fun runProbe(file: File): Boolean = runCatching {
        val p = ProcessBuilder(file.absolutePath, "--help").redirectErrorStream(true).start()
        p.outputStream.close()
        val sb = StringBuilder()
        val reader = Thread {
            runCatching {
                p.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(1024)
                    while (true) {
                        val n = r.read(buf)
                        if (n < 0) break
                        synchronized(sb) {
                            if (sb.length < 4096) sb.append(buf, 0, minOf(n, 4096 - sb.length))
                        }
                    }
                }
            }
        }
        reader.isDaemon = true
        reader.start()
        reader.join(PROBE_TIMEOUT_MS)
        if (reader.isAlive) {
            p.destroy()
            false
        } else {
            VERSION_REGEX.containsMatchIn(synchronized(sb) { sb.toString() })
        }
    }.getOrDefault(false)
}
