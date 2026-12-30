package com.vmapps.stream.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.vmapps.stream.BuildConfig
import com.vmapps.stream.MainActivity
import com.vmapps.stream.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val userNotes: String
)

data class UpdateDownloadState(
    val activeInfo: AppUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val progress: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val readyFile: File? = null,
    val failedMessage: String? = null
)

object AppUpdateChecker {

    const val APP_KEY = "vm-stream"
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/VM-Apps-Studio/vm-app-releases/main/versions.json"

    const val EXTRA_INSTALL_READY_UPDATE = "com.vmapps.stream.EXTRA_INSTALL_READY_UPDATE"
    const val EXTRA_READY_APK_PATH = "com.vmapps.stream.EXTRA_READY_APK_PATH"
    const val EXTRA_READY_VERSION_CODE = "com.vmapps.stream.EXTRA_READY_VERSION_CODE"

    private const val CHANNEL_PROGRESS_ID = "vm_stream_updates_progress"
    private const val CHANNEL_READY_ID = "vm_stream_updates_ready"
    private const val NOTIFICATION_ID = 4701

    private val KNOWN_KEYS = listOf(
        "vm-stream",
        "vm_stream",
        "vmstream",
        "VM Stream",
        "VM-Stream"
    )

    private const val PREFS_NAME = "vm_stream_update_prefs"
    private const val KEY_PENDING_APK_PATH = "pending_apk_path"
    private const val KEY_PENDING_VERSION_CODE = "pending_version_code"
    private const val KEY_READY_APK_PATH = "ready_apk_path"
    private const val KEY_READY_VERSION_CODE = "ready_version_code"

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeDownloadJob: Job? = null

    private val _downloadState = MutableStateFlow(UpdateDownloadState())
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

    private val RAW_FILE_REGEX = Regex(
        """\b[\w\-/]+\.(kt|kts|java|gradle|js|ts|tsx|xml|json|yml|yaml|py|sh|rs|toml|md)\b""",
        RegexOption.IGNORE_CASE
    )
    private val RAW_COMMIT_REGEX = Regex(
        """^(feat|fix|chore|refactor|docs|style|test|perf|ci|build)(\([^)]*\))?:\s*""",
        RegexOption.IGNORE_CASE
    )

    fun isHindi(context: Context): Boolean {
        val locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.resources.configuration.locales[0]
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale
        }
        return locale?.language?.startsWith("hi", ignoreCase = true) == true
    }

    fun formatUserFacingNotes(rawNotes: String?, hindi: Boolean): String {
        val fallback = if (hindi) {
            "प्रदर्शन सुधार और स्थिरता अपडेट शामिल हैं।"
        } else {
            "Performance improvements and stability updates included."
        }
        if (rawNotes.isNullOrBlank()) return fallback
        val cleaned = rawNotes
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .filterNot { RAW_FILE_REGEX.containsMatchIn(it) }
            .filterNot { it.startsWith("Merge ", ignoreCase = true) }
            .filterNot { RAW_COMMIT_REGEX.containsMatchIn(it) }
            .map { line -> line.replace(Regex("""^[\-*•]+\s*"""), "• ") }
            .toList()
        return if (cleaned.isEmpty()) fallback else cleaned.take(5).joinToString("\n")
    }

    private fun getUpdatesDir(context: Context): File =
        File(context.applicationContext.filesDir, "updates").apply { mkdirs() }

    private fun getLegacyCacheUpdatesDir(context: Context): File =
        File(context.applicationContext.cacheDir, "updates")

    fun cleanupObsoleteApks(context: Context) {
        val appCtx = context.applicationContext
        val currentCode = BuildConfig.VERSION_CODE.toLong()
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val readyCode = prefs.getLong(KEY_READY_VERSION_CODE, -1L)
        if (readyCode in 1L..currentCode) {
            clearReadyApkPref(appCtx)
        }
        val buildRegex = Regex("""-b(\d+)\.apk(\.part)?$""")
        listOf(getUpdatesDir(appCtx), getLegacyCacheUpdatesDir(appCtx)).forEach { dir ->
            if (dir.exists()) {
                dir.listFiles()?.forEach { f ->
                    val code = buildRegex.find(f.name)?.groupValues?.getOrNull(1)?.toLongOrNull()
                    if (f.isFile && code != null && code <= currentCode) {
                        runCatching { f.delete() }
                    }
                }
            }
        }
    }

    suspend fun checkForUpdate(context: Context): Result<AppUpdateInfo?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(MANIFEST_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val body = conn.useBodyText()
                val root = JSONObject(body)
                val hindi = isHindi(context)
                val best = selectHighestCandidate(root, hindi) ?: return@runCatching null
                if (best.versionCode > BuildConfig.VERSION_CODE.toLong() && best.apkUrl.isNotBlank()) best else null
            }
        }

    private fun selectHighestCandidate(root: JSONObject, hindi: Boolean): AppUpdateInfo? {
        val candidates = mutableListOf<AppUpdateInfo>()
        for (key in KNOWN_KEYS) {
            root.optJSONObject(key)?.let { parseEntry(it, hindi)?.let(candidates::add) }
        }
        root.optJSONObject("apps")?.let { appsObj ->
            for (key in KNOWN_KEYS) {
                appsObj.optJSONObject(key)?.let { parseEntry(it, hindi)?.let(candidates::add) }
            }
        }
        return candidates.maxByOrNull { it.versionCode }
    }

    private fun parseEntry(obj: JSONObject, hindi: Boolean): AppUpdateInfo? {
        val versionCode = obj.optLong("versionCode", obj.optLong("code", -1L))
        if (versionCode <= 0L) return null
        val versionName = obj.optString("versionName", obj.optString("version", versionCode.toString()))
        val apkUrl = obj.optString("apkUrl", "").ifBlank { obj.optString("downloadUrl", "") }
        if (apkUrl.isBlank()) return null
        val rawNotes = listOf("releaseNotes", "notes", "changelog", "body", "description")
            .firstNotNullOfOrNull { k -> obj.optString(k, "").takeIf { it.isNotBlank() } }
            .orEmpty()
        return AppUpdateInfo(versionCode, versionName, apkUrl, formatUserFacingNotes(rawNotes, hindi))
    }

    fun getCachedApkIfValid(context: Context, info: AppUpdateInfo): File? {
        val appCtx = context.applicationContext
        val fileName = "${APP_KEY}-v${info.versionName}-b${info.versionCode}.apk"
        val primary = File(getUpdatesDir(appCtx), fileName)
        if (primary.exists() && isValidApk(appCtx, primary, info.versionCode)) {
            persistReadyApk(appCtx, primary, info.versionCode)
            return primary
        }
        val legacy = File(getLegacyCacheUpdatesDir(appCtx), fileName)
        if (legacy.exists() && isValidApk(appCtx, legacy, info.versionCode)) {
            persistReadyApk(appCtx, legacy, info.versionCode)
            return legacy
        }
        // Fallback: check persisted ready APK matching versionCode
        val persisted = getPersistedReadyApk(appCtx, info.versionCode)
        if (persisted != null) return persisted
        return null
    }

    private fun getPersistedReadyApk(context: Context, minVersionCode: Long): File? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_READY_APK_PATH, null) ?: return null
        val code = prefs.getLong(KEY_READY_VERSION_CODE, -1L)
        if (code < minVersionCode || code <= BuildConfig.VERSION_CODE.toLong()) return null
        val f = File(path)
        return f.takeIf { it.exists() && isValidApk(context, it, code) }
    }

    private fun persistReadyApk(context: Context, apkFile: File, versionCode: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_READY_APK_PATH, apkFile.absolutePath)
            .putLong(KEY_READY_VERSION_CODE, versionCode)
            .apply()
    }

    private fun clearReadyApkPref(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_READY_APK_PATH)
            .remove(KEY_READY_VERSION_CODE)
            .apply()
    }

    fun startBackgroundDownload(context: Context, info: AppUpdateInfo) {
        val appCtx = context.applicationContext
        val current = _downloadState.value
        if (current.isDownloading && current.activeInfo?.versionCode == info.versionCode && activeDownloadJob?.isActive == true) {
            return
        }

        val cached = getCachedApkIfValid(appCtx, info)
        if (cached != null) {
            _downloadState.value = UpdateDownloadState(
                activeInfo = info,
                isDownloading = false,
                progress = 100,
                downloadedBytes = cached.length(),
                totalBytes = cached.length(),
                readyFile = cached
            )
            postReadyNotification(appCtx, info, cached)
            return
        }

        activeDownloadJob?.cancel()
        ensureNotificationChannels(appCtx)

        _downloadState.value = UpdateDownloadState(
            activeInfo = info,
            isDownloading = true,
            progress = 0,
            downloadedBytes = 0L,
            totalBytes = -1L,
            readyFile = null,
            failedMessage = null
        )
        postProgressNotification(appCtx, info, 0, indeterminate = true)

        activeDownloadJob = downloadScope.launch {
            var lastNotifTimeMs = 0L
            var lastNotifPct = -1

            val result = downloadAndPrepareApk(appCtx, info) { pct, downloaded, total ->
                _downloadState.value = _downloadState.value.copy(
                    activeInfo = info,
                    isDownloading = true,
                    progress = pct,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    readyFile = null,
                    failedMessage = null
                )
                val now = System.currentTimeMillis()
                val indeterminate = total <= 0L
                if (now - lastNotifTimeMs >= 500L || (pct - lastNotifPct >= 2) || pct == 100) {
                    lastNotifTimeMs = now
                    lastNotifPct = pct
                    postProgressNotification(appCtx, info, pct, indeterminate = indeterminate)
                }
            }

            result.onSuccess { file ->
                persistReadyApk(appCtx, file, info.versionCode)
                _downloadState.value = UpdateDownloadState(
                    activeInfo = info,
                    isDownloading = false,
                    progress = 100,
                    downloadedBytes = file.length(),
                    totalBytes = file.length(),
                    readyFile = file,
                    failedMessage = null
                )
                postReadyNotification(appCtx, info, file)
            }.onFailure { err ->
                _downloadState.value = UpdateDownloadState(
                    activeInfo = info,
                    isDownloading = false,
                    progress = 0,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    readyFile = null,
                    failedMessage = err.message ?: "FAILED"
                )
                postFailedNotification(appCtx)
            }
        }
    }

    fun clearReadyState() {
        _downloadState.value = UpdateDownloadState()
    }

    fun cancelUpdateNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID)
        }
    }

    fun handleInstallIntent(context: Context, intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(EXTRA_INSTALL_READY_UPDATE, false) != true) return false
        intent.removeExtra(EXTRA_INSTALL_READY_UPDATE)
        val path = intent.getStringExtra(EXTRA_READY_APK_PATH)
        val versionCode = intent.getLongExtra(EXTRA_READY_VERSION_CODE, -1L)
        cancelUpdateNotification(context)
        val apkFile = when {
            !path.isNullOrBlank() && File(path).exists() && isValidApk(context, File(path), versionCode.coerceAtLeast(1L)) -> File(path)
            else -> getPersistedReadyApk(context, BuildConfig.VERSION_CODE.toLong() + 1L)
        } ?: return false
        val targetCode = if (versionCode > 0L) versionCode else {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_READY_VERSION_CODE, -1L)
        }
        installOrRequestPermission(context, apkFile, targetCode)
        return true
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
    }

    private fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS_ID,
            context.getString(R.string.update_notif_channel_progress),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        val readyChannel = NotificationChannel(
            CHANNEL_READY_ID,
            context.getString(R.string.update_notif_channel_ready),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            setShowBadge(true)
        }
        nm.createNotificationChannel(progressChannel)
        nm.createNotificationChannel(readyChannel)
    }

    private fun buildOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, NOTIFICATION_ID, intent, flags)
    }

    private fun buildInstallPendingIntent(
        context: Context,
        info: AppUpdateInfo,
        apkFile: File
    ): PendingIntent {
        val canInstallDirectly = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
        val intent = if (canInstallDirectly) {
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }.getOrElse {
                buildMainActivityInstallIntent(context, info.versionCode, apkFile)
            }
        } else {
            buildMainActivityInstallIntent(context, info.versionCode, apkFile)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, NOTIFICATION_ID + 1, intent, flags)
    }

    private fun buildMainActivityInstallIntent(
        context: Context,
        versionCode: Long,
        apkFile: File
    ): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_INSTALL_READY_UPDATE, true)
        putExtra(EXTRA_READY_APK_PATH, apkFile.absolutePath)
        putExtra(EXTRA_READY_VERSION_CODE, versionCode)
    }

    private fun postProgressNotification(
        context: Context,
        info: AppUpdateInfo,
        progress: Int,
        indeterminate: Boolean
    ) {
        if (!canPostNotifications(context)) return
        ensureNotificationChannels(context)
        val versionLabel = "v${info.versionName} (${info.versionCode})"
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.update_notif_downloading_title, versionLabel))
            .setContentText(
                if (indeterminate) context.getString(R.string.update_checking)
                else context.getString(R.string.update_downloading_pct, progress.coerceIn(0, 100))
            )
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(buildOpenAppPendingIntent(context))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun postReadyNotification(context: Context, info: AppUpdateInfo, apkFile: File) {
        if (!canPostNotifications(context)) return
        ensureNotificationChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_READY_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.update_notif_ready_title))
            .setContentText(
                context.getString(
                    R.string.update_notif_ready_body,
                    info.versionName,
                    info.versionCode.toInt()
                )
            )
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(buildInstallPendingIntent(context, info, apkFile))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun postFailedNotification(context: Context) {
        if (!canPostNotifications(context)) return
        ensureNotificationChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_READY_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(context.getString(R.string.update_notif_failed_title))
            .setContentText(context.getString(R.string.update_notif_failed_body))
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(buildOpenAppPendingIntent(context))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    suspend fun downloadAndPrepareApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (Int, Long, Long) -> Unit = { _, _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = getUpdatesDir(context)
            val finalFile = File(updatesDir, "${APP_KEY}-v${info.versionName}-b${info.versionCode}.apk")
            val partFile = File(updatesDir, "${APP_KEY}-v${info.versionName}-b${info.versionCode}.apk.part")

            if (finalFile.exists() && isValidApk(context, finalFile, info.versionCode)) {
                persistReadyApk(context, finalFile, info.versionCode)
                onProgress(100, finalFile.length(), finalFile.length())
                return@runCatching finalFile
            }
            if (partFile.exists()) partFile.delete()

            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
            }
            conn.inputStream.use { input ->
                val total = conn.contentLengthLong.coerceAtLeast(-1L)
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)
                partFile.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                        onProgress(pct, downloaded, total)
                    }
                    output.flush()
                }
            }
            conn.disconnect()

            if (!isValidApk(context, partFile, info.versionCode)) {
                partFile.delete()
                error("Downloaded update package is invalid")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            persistReadyApk(context, finalFile, info.versionCode)
            onProgress(100, finalFile.length(), finalFile.length())
            finalFile
        }
    }

    @Suppress("DEPRECATION")
    fun isValidApk(context: Context, apkFile: File, expectedVersionCode: Long): Boolean {
        if (!apkFile.exists() || apkFile.length() < 10_000L) return false
        val pm = context.packageManager
        val info: PackageInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        }
        info ?: return false
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        return archiveCode >= expectedVersionCode
    }

    fun installOrRequestPermission(context: Context, apkFile: File, versionCode: Long) {
        val hindi = isHindi(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PENDING_APK_PATH, apkFile.absolutePath)
                .putLong(KEY_PENDING_VERSION_CODE, versionCode)
                .apply()
            val msg = if (hindi) {
                "कृपया 'अज्ञात ऐप्स इंस्टॉल करने' की अनुमति चालू करें — वापस आने पर अपडेट अपने-आप शुरू होगा।"
            } else {
                "Please allow 'Install unknown apps' — installation will resume automatically when you return."
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        clearPendingApk(context)
        launchInstaller(context, apkFile)
    }

    fun resumePendingInstallIfReady(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING_APK_PATH, null) ?: return
        val expectedCode = prefs.getLong(KEY_PENDING_VERSION_CODE, -1L)
        val apkFile = File(path)
        if (expectedCode <= BuildConfig.VERSION_CODE.toLong()) {
            clearPendingApk(context)
            runCatching { apkFile.delete() }
            return
        }
        if (!apkFile.exists() || !isValidApk(context, apkFile, expectedCode)) {
            clearPendingApk(context)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return
        }
        clearPendingApk(context)
        launchInstaller(context, apkFile)
    }

    private fun launchInstaller(context: Context, apkFile: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "Unable to open installer", Toast.LENGTH_LONG).show()
        }
    }

    private fun clearPendingApk(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_APK_PATH)
            .remove(KEY_PENDING_VERSION_CODE)
            .apply()
    }

    private fun HttpURLConnection.useBodyText(): String {
        return try {
            val code = responseCode
            if (code !in 200..299) error("Manifest HTTP error: $code")
            inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            disconnect()
        }
    }
}
