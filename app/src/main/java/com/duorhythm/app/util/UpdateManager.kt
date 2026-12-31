package com.duorhythm.app.util

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.duorhythm.app.BuildConfig
import com.duorhythm.app.R
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.text.HtmlCompat
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object UpdateManager {

    private const val GITHUB_RELEASES_ATOM = "https://github.com/MI-Musanna/DuoRhythm/releases.atom"
    private const val GITHUB_RELEASES_LATEST_URL = "https://github.com/MI-Musanna/DuoRhythm/releases/latest"
    private const val GITHUB_RELEASES_WEB_BASE = "https://github.com/MI-Musanna/DuoRhythm/releases"
    private const val GITHUB_DOWNLOAD_BASE = "https://github.com/MI-Musanna/DuoRhythm/releases/download"
    private const val PREFS_VERSION_META = "app_version_meta"
    private const val KEY_UPDATE_CHANNEL = "pref_update_channel"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    const val CHANNEL_STABLE = "STABLE"
    const val CHANNEL_BETA = "BETA"
    private var downloadJob: Job? = null

    @Volatile
    var isChecking: Boolean = false
        internal set

    internal var releasesAtomUrl: String = GITHUB_RELEASES_ATOM
    internal var releasesLatestUrl: String = GITHUB_RELEASES_LATEST_URL
    internal var ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    internal var mainDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Main

    data class ReleaseInfo(
        val tagName: String,
        val isPrerelease: Boolean,
        val downloadUrl: String,
        val bodyText: String
    )

    // Helper: Normalize version string by stripping 'v', 'V' and whitespace
    fun cleanVersion(ver: String): String {
        return ver.trim().removePrefix("v").removePrefix("V").lowercase()
    }

    fun isBetaTag(tag: String): Boolean {
        val cleaned = cleanVersion(tag)
        return cleaned.contains("-beta") || cleaned.contains("-alpha") || cleaned.contains("-rc")
    }

    fun getUpdateChannel(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_VERSION_META, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_UPDATE_CHANNEL, CHANNEL_STABLE)
        return if (raw.equals(CHANNEL_BETA, ignoreCase = true)) CHANNEL_BETA else CHANNEL_STABLE
    }

    fun setUpdateChannel(context: Context, channel: String) {
        val normalized = if (channel.equals(CHANNEL_BETA, ignoreCase = true)) CHANNEL_BETA else CHANNEL_STABLE
        context.getSharedPreferences(PREFS_VERSION_META, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UPDATE_CHANNEL, normalized)
            .apply()
    }

    fun getLastUpdateCheckMs(context: Context): Long {
        return context.getSharedPreferences(PREFS_VERSION_META, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
    }

    // Helper: Semantic version comparison (returns > 0 if v1 > v2, 0 if equal, < 0 if v1 < v2)
    fun compareVersions(v1: String, v2: String): Int {
        val clean1 = cleanVersion(v1)
        val clean2 = cleanVersion(v2)
        if (clean1 == clean2) return 0

        val numPart1 = clean1.substringBefore("-")
        val numPart2 = clean2.substringBefore("-")
        val parts1 = numPart1.split(".").map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
        val parts2 = numPart2.split(".").map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }

        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 != p2) return p1.compareTo(p2)
        }

        val suffix1 = if (clean1.contains("-")) clean1.substringAfter("-") else ""
        val suffix2 = if (clean2.contains("-")) clean2.substringAfter("-") else ""
        if (suffix1 == suffix2) return 0
        if (suffix1.isEmpty()) return 1 // Stable > Beta
        if (suffix2.isEmpty()) return -1 // Beta < Stable

        val tokens1 = suffix1.split(Regex("[.\\-_]"))
        val tokens2 = suffix2.split(Regex("[.\\-_]"))
        val tokMax = maxOf(tokens1.size, tokens2.size)
        for (i in 0 until tokMax) {
            val t1 = tokens1.getOrNull(i) ?: return -1
            val t2 = tokens2.getOrNull(i) ?: return 1
            val n1 = t1.toIntOrNull()
            val n2 = t2.toIntOrNull()
            val cmp = if (n1 != null && n2 != null) n1.compareTo(n2) else t1.compareTo(t2, ignoreCase = true)
            if (cmp != 0) return cmp
        }
        return 0
    }

    // 1. AUTOMATIC CLEANUP: Purges leftover .apk files from downloads directory
    fun cleanupDownloadedApks(context: Context) {
        try {
            val downloadDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
            val apkFiles = downloadDir.listFiles { file -> file.name.endsWith(".apk") }
            apkFiles?.forEach { file -> if (file.exists()) file.delete() }
        } catch (_: Exception) {}
    }

    // 2. CHECK UPDATES: Zero-Rate-Limit GitHub CDN (releases.atom + /releases/latest redirect)
    fun buildCdnApkUrl(tag: String): String {
        val normalizedTag = if (tag.startsWith("v", ignoreCase = true)) tag else "v$tag"
        return "$GITHUB_DOWNLOAD_BASE/$normalizedTag/DuoRhythm-$normalizedTag.apk"
    }

    fun parseReleasesAtom(
        xml: String,
        prefs: android.content.SharedPreferences? = null
    ): Pair<ReleaseInfo?, ReleaseInfo?> {
        var latestStable: ReleaseInfo? = null
        var latestBeta: ReleaseInfo? = null

        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var eventType = parser.eventType
        var inEntry = false
        var currentTag = ""
        var entryTitle = ""
        var entryTag = ""
        var entryContentHtml = ""
        var entryIsPrerelease = false

        val editor = prefs?.edit()

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.orEmpty().lowercase(Locale.US)
                    if (currentTag == "entry") {
                        inEntry = true
                        entryTitle = ""
                        entryTag = ""
                        entryContentHtml = ""
                        entryIsPrerelease = false
                    } else if (inEntry && currentTag == "link") {
                        val href = parser.getAttributeValue(null, "href").orEmpty()
                        if (href.contains("/releases/tag/")) {
                            entryTag = href.substringAfter("/releases/tag/").substringBefore("?").substringBefore("#").trim()
                        }
                    } else if (inEntry && currentTag == "category") {
                        val term = parser.getAttributeValue(null, "term").orEmpty()
                        if (term.equals("prerelease", ignoreCase = true)) {
                            entryIsPrerelease = true
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inEntry) {
                        val text = parser.text.orEmpty()
                        when (currentTag) {
                            "title" -> entryTitle += text
                            "content" -> entryContentHtml += text
                            "id" -> if (entryTag.isEmpty() && text.contains("/")) {
                                val candidate = text.substringAfterLast("/").trim()
                                if (candidate.startsWith("v", ignoreCase = true) || candidate.firstOrNull()?.isDigit() == true) {
                                    entryTag = candidate
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val endName = parser.name.orEmpty().lowercase(Locale.US)
                    if (endName == "entry" && inEntry) {
                        inEntry = false
                        val resolvedTag = entryTag.ifBlank {
                            entryTitle.trim().split(Regex("\\s+")).lastOrNull {
                                it.startsWith("v", ignoreCase = true) || it.firstOrNull()?.isDigit() == true
                            }.orEmpty()
                        }.trim()

                        if (resolvedTag.isNotEmpty()) {
                            val rawText = if (entryContentHtml.isNotBlank()) {
                                HtmlCompat.fromHtml(entryContentHtml, HtmlCompat.FROM_HTML_MODE_LEGACY)
                                    .toString()
                                    .replace('\u00A0', ' ')
                                    .lines()
                                    .map { it.trimEnd() }
                                    .joinToString("\n")
                                    .replace(Regex("\n{3,}"), "\n\n")
                                    .trim()
                            } else {
                                entryTitle.trim().ifBlank { "Bug fixes and performance improvements." }
                            }

                            val effectiveIsPrerelease = entryIsPrerelease || isBetaTag(resolvedTag)
                            val cleanedRawText = condenseUserChangelog(rawText)
                            val release = ReleaseInfo(
                                tagName = resolvedTag,
                                isPrerelease = effectiveIsPrerelease,
                                downloadUrl = buildCdnApkUrl(resolvedTag),
                                bodyText = cleanedRawText
                            )

                            editor?.putString("online_body_${cleanVersion(resolvedTag)}", cleanedRawText)
                            editor?.putString("online_body_$resolvedTag", cleanedRawText)

                            if (!effectiveIsPrerelease && (latestStable == null || compareVersions(release.tagName, latestStable.tagName) > 0)) {
                                latestStable = release
                            }
                            if (effectiveIsPrerelease && (latestBeta == null || compareVersions(release.tagName, latestBeta.tagName) > 0)) {
                                latestBeta = release
                            }
                        }
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        editor?.apply()
        return Pair(latestStable, latestBeta)
    }

    fun resolveLatestTagRedirect(
        latestUrl: String = releasesLatestUrl,
        prefs: android.content.SharedPreferences? = null
    ): ReleaseInfo? {
        val conn = URL(latestUrl).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", "DuoRhythm-Android")
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        return try {
            val code = conn.responseCode
            val location = conn.getHeaderField("Location").orEmpty()
            if (code in 300..399 && location.contains("/releases/tag/")) {
                val tag = location.substringAfter("/releases/tag/").substringBefore("?").substringBefore("#").trim()
                if (tag.isNotEmpty()) {
                    if (isBetaTag(tag)) {
                        return null
                    }
                    val cachedBody = prefs?.getString("online_body_${cleanVersion(tag)}", null)
                        ?: prefs?.getString("online_body_$tag", null)
                        ?: "Latest release $tag available on GitHub."
                    ReleaseInfo(tag, isPrerelease = false, downloadUrl = buildCdnApkUrl(tag), bodyText = cachedBody)
                } else null
            } else {
                null
            }
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    fun checkForUpdates(
        context: Context,
        isManualCheck: Boolean,
        onResult: ((ReleaseInfo?, ReleaseInfo?) -> Unit)? = null
    ) {
        if (isChecking) {
            if (isManualCheck) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.info(context, "Checking for updates...")
            }
            return
        }
        isChecking = true
        CoroutineScope(ioDispatcher).launch {
            try {
                val prefs = context.getSharedPreferences("app_version_meta", Context.MODE_PRIVATE)
                var latestStable: ReleaseInfo? = null
                var latestBeta: ReleaseInfo? = null
                var primaryError: Exception? = null

                // Primary: GitHub CDN releases.atom (zero rate limit + full release notes)
                try {
                    val conn = URL(releasesAtomUrl).openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "DuoRhythm-Android")
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    val code = conn.responseCode
                    if (code == 200) {
                        val rawXml = conn.inputStream.bufferedReader().use { it.readText() }
                        val parsed = parseReleasesAtom(rawXml, prefs)
                        latestStable = parsed.first
                        latestBeta = parsed.second
                    } else {
                        primaryError = java.io.IOException("CDN feed returned HTTP $code")
                    }
                    conn.disconnect()
                } catch (e: Exception) {
                    primaryError = e
                }

                // Fallback: /releases/latest redirect resolution
                if (latestStable == null) {
                    val fallbackStable = try {
                        resolveLatestTagRedirect(releasesLatestUrl, prefs)
                    } catch (e: Exception) {
                        if (primaryError == null) primaryError = e
                        null
                    }
                    if (fallbackStable != null) {
                        latestStable = fallbackStable
                    }
                }

                if (latestStable == null && latestBeta == null && primaryError != null) {
                    throw primaryError!!
                }

                prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, System.currentTimeMillis()).apply()

                withContext(mainDispatcher) {
                    if (onResult != null) {
                        onResult(latestStable, latestBeta)
                    } else if (isManualCheck) {
                        showModernDualChannelDialog(context, latestStable, latestBeta)
                    } else {
                        val channel = getUpdateChannel(context)
                        val autoCandidate = if (channel == CHANNEL_BETA) {
                            listOfNotNull(latestBeta, latestStable)
                                .maxWithOrNull { a, b -> compareVersions(a.tagName, b.tagName) }
                        } else {
                            latestStable?.takeIf { !isBetaTag(it.tagName) }
                        }
                        handleAutoStablePrompt(context, autoCandidate)
                    }
                }
            } catch (e: Exception) {
                withContext(mainDispatcher) {
                    if (isManualCheck) {
                        com.duorhythm.app.ui.custom.DuoAlertBanner.error(
                            context,
                            "Update check failed: ${e.localizedMessage ?: "Unable to reach GitHub"}"
                        )
                    }
                    onResult?.invoke(null, null)
                }
            } finally {
                isChecking = false
            }
        }
    }

    private fun handleAutoStablePrompt(context: Context, candidate: ReleaseInfo?) {
        if (candidate == null) return
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val currentVer = BuildConfig.VERSION_NAME
        val prefs = context.getSharedPreferences(PREFS_VERSION_META, Context.MODE_PRIVATE)
        val cleanTarget = cleanVersion(candidate.tagName)
        if (prefs.getBoolean("suppress_update_$cleanTarget", false)) return

        if (compareVersions(currentVer, candidate.tagName) < 0 && !currentVer.contains("dev", ignoreCase = true)) {
            val (dialog, view, _) = createCenteredGlowDialog(context, R.layout.dialog_auto_stable_update, cancelable = true)

            val isBeta = candidate.isPrerelease || isBetaTag(candidate.tagName)
            val displayFrom = if (currentVer.startsWith("v", ignoreCase = true)) currentVer else "v$currentVer"
            val displayTo = if (candidate.tagName.startsWith("v", ignoreCase = true)) candidate.tagName else "v${candidate.tagName}"
            view.findViewById<TextView>(R.id.tvAutoUpdateTitle)?.text = if (isBeta) "New Beta Preview" else "New Stable Update"
            val tvPill = view.findViewById<TextView>(R.id.tvAutoUpdateVersionPill)
            tvPill?.text = "$displayFrom → $displayTo"
            if (isBeta) {
                tvPill?.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.accent_amber_exam))
                tvPill?.setBackgroundResource(R.drawable.bg_status_pill_amber)
            } else {
                tvPill?.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.accent_cyan_primary))
                tvPill?.setBackgroundResource(R.drawable.bg_version_pill_outline)
            }
            view.findViewById<TextView>(R.id.tvAutoUpdateBody)?.text = condenseUserChangelog(candidate.bodyText)
            clampScrollViewMaxHeight(view.findViewById(R.id.svAutoUpdateNotes), 220)

            val cbDontShow = view.findViewById<CheckBox>(R.id.cbDontShowAutoUpdate)
            val saveSuppressionIfChecked = {
                if (cbDontShow?.isChecked == true) {
                    prefs.edit().putBoolean("suppress_update_$cleanTarget", true).apply()
                }
            }

            view.findViewById<View>(R.id.tvAutoUpdateGitHub)?.setOnClickListener {
                openReleasePage(context, candidate.tagName)
            }
            view.findViewById<View>(R.id.btnCloseAutoUpdateIcon)?.setOnClickListener {
                saveSuppressionIfChecked()
                dialog.dismiss()
            }
            val btnNow = view.findViewById<MaterialButton>(R.id.btnUpdateNow)
            btnNow?.setOnClickListener {
                btnNow.isEnabled = false
                try {
                    dialog.dismiss()
                    showInAppDownloadDialog(context, candidate.downloadUrl, "${candidate.tagName}.apk")
                } catch (e: Exception) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.error(context, "Unable to start download: ${e.localizedMessage ?: "Error"}")
                } finally {
                    btnNow.isEnabled = true
                }
            }
            view.findViewById<MaterialButton>(R.id.btnUpdateLater)?.setOnClickListener {
                saveSuppressionIfChecked()
                dialog.dismiss()
            }
            dialog.show()
        }
    }

    private val TRUSTED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    internal fun isTrustedHttpsDownloadUrl(rawUrl: String): Boolean {
        return try {
            val url = URL(rawUrl.trim())
            url.protocol.equals("https", ignoreCase = true) &&
                TRUSTED_DOWNLOAD_HOSTS.contains(url.host.lowercase(Locale.US))
        } catch (_: Exception) {
            false
        }
    }

    internal fun resolveAndValidateRedirectUrl(currentUrl: String, location: String): String? {
        return try {
            val resolved = URL(URL(currentUrl), location.trim())
            if (!resolved.protocol.equals("https", ignoreCase = true)) return null
            if (!TRUSTED_DOWNLOAD_HOSTS.contains(resolved.host.lowercase(Locale.US))) return null
            resolved.toString()
        } catch (_: Exception) {
            null
        }
    }

    // 3. FLOATING CENTERED IN-APP STREAMING DOWNLOAD PROGRESS MODAL
    fun showInAppDownloadDialog(context: Context, apkUrl: String, fileName: String) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val (dialog, view, _) = createCenteredGlowDialog(context, R.layout.dialog_inapp_download, cancelable = false)

        val tvTitle = view.findViewById<TextView>(R.id.tvDownloadTitle)
        val tvProgress = view.findViewById<TextView>(R.id.tvDownloadProgressDetails)
        val progressBar = view.findViewById<ProgressBar>(R.id.pbDownloadHorizontal)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnCancelDownload)
        val btnInstall = view.findViewById<MaterialButton>(R.id.btnInstallDownloadedApk)

        val downloadDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val safeFileName = File(fileName).name
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trimStart('.')
            .ifBlank { "DuoRhythm-update.apk" }
        if (downloadDir == null || !isTrustedHttpsDownloadUrl(apkUrl)) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.error(context, "Blocked unsafe update download link.")
            return
        }
        downloadDir.mkdirs()
        val destinationFile = File(downloadDir, safeFileName)
        if (!destinationFile.canonicalPath.startsWith(downloadDir.canonicalPath + File.separator)) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.error(context, "Blocked unsafe update file destination.")
            return
        }
        if (destinationFile.exists()) destinationFile.delete()

        btnCancel.setOnClickListener {
            downloadJob?.cancel()
            if (destinationFile.exists()) destinationFile.delete()
            dialog.dismiss()
        }

        downloadJob = CoroutineScope(Dispatchers.IO).launch {
            // Check if installed version already matches or exceeds the release tag
            val versionTag = safeFileName.removeSuffix(".apk")
            if (compareVersions(BuildConfig.VERSION_NAME, versionTag) >= 0) {
                withContext(Dispatchers.Main) {
                    tvTitle?.text = "Already Up to Date 🎉"
                    tvProgress?.text = "You are already running version ${BuildConfig.VERSION_NAME}."
                    progressBar?.progress = 100
                    btnCancel?.text = "Close"
                }
                return@launch
            }

            var inputStream: InputStream? = null
            var outputStream: FileOutputStream? = null
            var connection: HttpURLConnection? = null

            try {
                var currentUrl = apkUrl
                var redirects = 0
                while (redirects < 5) {
                    if (!isTrustedHttpsDownloadUrl(currentUrl)) {
                        throw SecurityException("Untrusted update download host")
                    }
                    val url = URL(currentUrl)
                    connection = url.openConnection() as HttpURLConnection
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("User-Agent", "DuoRhythm-Android")
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.connect()

                    val responseCode = connection.responseCode
                    if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                        responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                        responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                        responseCode == 307 || responseCode == 308) {
                        val newUrl = connection.getHeaderField("Location") ?: break
                        connection.disconnect()
                        currentUrl = resolveAndValidateRedirectUrl(currentUrl, newUrl)
                            ?: throw SecurityException("Blocked unsafe redirect during update download")
                        redirects++
                    } else {
                        break
                    }
                }

                val totalLength = connection?.contentLengthLong ?: -1L
                inputStream = connection?.inputStream
                outputStream = FileOutputStream(destinationFile)

                val buffer = ByteArray(8192)
                var bytesRead: Int
                var totalBytesRead = 0L
                val totalMB = if (totalLength > 0) totalLength.toDouble() / (1024 * 1024) else 0.0

                while (inputStream?.read(buffer).also { bytesRead = it ?: -1 } != -1) {
                    if (!isActive) {
                        outputStream.close()
                        inputStream?.close()
                        destinationFile.delete()
                        return@launch
                    }

                    outputStream.write(buffer, 0, bytesRead)
                    totalBytesRead += bytesRead

                    val downloadedMB = totalBytesRead.toDouble() / (1024 * 1024)
                    val progressPercent = if (totalLength > 0) ((totalBytesRead * 100) / totalLength).toInt() else 0

                    withContext(Dispatchers.Main) {
                        progressBar?.progress = progressPercent
                        if (totalLength > 0) {
                            tvProgress?.text = String.format(
                                Locale.US,
                                "%d%% (%.2f MB / %.2f MB)",
                                progressPercent,
                                downloadedMB,
                                totalMB
                            )
                        } else {
                            tvProgress?.text = String.format(
                                Locale.US,
                                "%.2f MB downloaded",
                                downloadedMB
                            )
                        }
                    }
                }

                outputStream.flush()

                withContext(Dispatchers.Main) {
                    progressBar?.progress = 100
                    tvTitle?.text = "Update Downloaded 🎉"
                    tvProgress?.text = "Ready to install • Tap Install to restart"
                    btnCancel?.visibility = View.GONE
                    btnInstall?.visibility = View.VISIBLE
                    btnInstall?.setOnClickListener {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                            launchPackageInstaller(context, destinationFile)
                        } else {
                            dialog.dismiss()
                            launchPackageInstaller(context, destinationFile)
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvTitle?.text = "Download Failed"
                    tvProgress?.text = e.localizedMessage ?: "Network interrupted"
                    btnCancel?.text = "Close"
                    if (destinationFile.exists()) destinationFile.delete()
                }
            } finally {
                try { outputStream?.close() } catch (_: Exception) {}
                try { inputStream?.close() } catch (_: Exception) {}
                connection?.disconnect()
            }
        }

        dialog.show()
    }

    fun launchPackageInstaller(context: Context, file: File) {
        if (!file.exists()) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Installation file not found.")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Please allow DuoRhythm to install updates, then tap Install again.")
                return
            }
        }

        try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            } else {
                Uri.fromFile(file)
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Failed to start installer: ${e.message}")
        }
    }

    // 4. WHAT'S NEW MODAL: Floating Centered Glow Card + Normalized Release Highlights
    fun showWhatsNewDialog(context: Context, forceManual: Boolean = false) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val prefs = context.getSharedPreferences("app_version_meta", Context.MODE_PRIVATE)
        val currentVer = BuildConfig.VERSION_NAME
        val cleanVer = cleanVersion(currentVer)
        val prefKey = "suppress_whats_new_$cleanVer"

        if (!forceManual && prefs.getBoolean(prefKey, false)) {
            return
        }

        val (dialog, view, _) = createCenteredGlowDialog(context, R.layout.dialog_whats_new, cancelable = true)

        view.findViewById<TextView>(R.id.tvWhatsNewTitle)?.text = "What's New"
        view.findViewById<TextView>(R.id.tvWhatsNewVersionPill)?.text = "v$cleanVer"
        val tvBody = view.findViewById<TextView>(R.id.tvWhatsNewBody)
        val progressBar = view.findViewById<ProgressBar>(R.id.pbLoadingReleaseNotes)
        val cbDontShow = view.findViewById<CheckBox>(R.id.cbDontShowAgain)
        clampScrollViewMaxHeight(view.findViewById(R.id.svWhatsNewNotes), 230)

        // 1. Check local assets for exact version release notes
        val localChangelog = try {
            val jsonStr = context.assets.open("changelog.json").bufferedReader().use { it.readText() }
            val obj = org.json.JSONObject(jsonStr)
            val note = obj.optString(currentVer, obj.optString(cleanVer, ""))
            if (note.isNotBlank()) note else null
        } catch (_: Exception) { null }

        // 2. Instant Cache Hit
        val targetTag = if (currentVer.startsWith("v", ignoreCase = true)) currentVer else "v$currentVer"
        val cachedBody = prefs.getString("online_body_$targetTag", null)
            ?: prefs.getString("online_body_$cleanVer", null)
            ?: prefs.getString("online_body_$currentVer", null)
        if (!cachedBody.isNullOrBlank()) {
            progressBar?.visibility = View.GONE
            tvBody?.visibility = View.VISIBLE
            tvBody?.text = condenseUserChangelog(cachedBody)
        } else if (!localChangelog.isNullOrBlank()) {
            progressBar?.visibility = View.GONE
            tvBody?.visibility = View.VISIBLE
            tvBody?.text = condenseUserChangelog(localChangelog)
        } else {
            // 3. Query GitHub CDN releases.atom using properly normalized tag (with 'v')
            CoroutineScope(ioDispatcher).launch {
                var fetchedBody: String? = null

                try {
                    val url = URL(releasesAtomUrl)
                    val conn = url.openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "DuoRhythm-Android")
                    conn.connectTimeout = 6000
                    conn.readTimeout = 6000

                    if (conn.responseCode == 200) {
                        val xml = conn.inputStream.bufferedReader().use { it.readText() }
                        parseReleasesAtom(xml, prefs)
                        fetchedBody = prefs.getString("online_body_$targetTag", null)
                            ?: prefs.getString("online_body_$cleanVer", null)
                            ?: prefs.getString("online_body_$currentVer", null)
                    }
                    conn.disconnect()
                } catch (_: Exception) {}

                withContext(mainDispatcher) {
                    progressBar?.visibility = View.GONE
                    tvBody?.visibility = View.VISIBLE
                    if (!fetchedBody.isNullOrBlank()) {
                        tvBody?.text = condenseUserChangelog(fetchedBody)
                    } else if (!localChangelog.isNullOrBlank()) {
                        tvBody?.text = condenseUserChangelog(localChangelog)
                    } else {
                        tvBody?.text = "• Latest DuoRhythm update v${cleanVersion(currentVer)} installed.\n• Improved schedule, widget, and daily briefing synchronization.\n• General bug fixes and stability improvements."
                    }
                }
            }
        }

        val dismissWithPref = {
            if (cbDontShow?.isChecked == true) {
                prefs.edit().putBoolean(prefKey, true).apply()
            }
            dialog.dismiss()
        }
        view.findViewById<View>(R.id.tvViewOnGitHub)?.setOnClickListener {
            openReleasePage(context, targetTag)
        }
        view.findViewById<View>(R.id.btnCloseWhatsNewIcon)?.setOnClickListener { dismissWithPref() }
        view.findViewById<View>(R.id.btnCloseWhatsNew)?.setOnClickListener { dismissWithPref() }
        view.findViewById<MaterialButton>(R.id.btnDismissWhatsNew)?.setOnClickListener { dismissWithPref() }
        dialog.show()
    }

    private fun createCenteredGlowDialog(
        context: Context,
        layoutResId: Int,
        cancelable: Boolean = true
    ): Triple<Dialog, View, ValueAnimator?> {
        val dialog = Dialog(context, R.style.CustomDialogTheme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(context).inflate(layoutResId, null)
        dialog.setContentView(view)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            setDimAmount(0.72f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        val animator = attachGlowBorderAnimator(dialog, view.findViewById(R.id.cardDialogGlowRoot))
        return Triple(dialog, view, animator)
    }

    private fun attachGlowBorderAnimator(dialog: Dialog, cardRoot: View?): ValueAnimator? {
        cardRoot ?: return null
        val density = cardRoot.resources.displayMetrics.density
        val strokePx = (1.75f * density).toInt().coerceAtLeast(2)
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(androidx.core.content.ContextCompat.getColor(cardRoot.context, R.color.surface_card_slate))
            cornerRadius = 22f * density
            setStroke(strokePx, androidx.core.content.ContextCompat.getColor(cardRoot.context, R.color.accent_cyan_primary))
        }
        cardRoot.background = drawable
        cardRoot.elevation = 16f * density

        val palette = intArrayOf(
            Color.parseColor("#38BDF8"),
            Color.parseColor("#818CF8"),
            Color.parseColor("#A78BFA"),
            Color.parseColor("#2DD4BF"),
            Color.parseColor("#38BDF8")
        )
        val evaluator = ArgbEvaluator()
        val animator = ValueAnimator.ofFloat(0f, (palette.size - 1).toFloat()).apply {
            duration = 6000L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                val idx = v.toInt().coerceIn(0, palette.size - 2)
                val frac = v - idx
                val color = evaluator.evaluate(frac, palette[idx], palette[idx + 1]) as Int
                drawable.setStroke(strokePx, color)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    cardRoot.outlineSpotShadowColor = color
                    cardRoot.outlineAmbientShadowColor = color
                }
            }
        }
        dialog.setOnShowListener { animator.start() }
        dialog.setOnDismissListener { animator.cancel() }
        return animator
    }

    private fun openReleasePage(context: Context, tagName: String? = null) {
        try {
            val cleanTag = tagName?.trim()?.takeIf { it.isNotBlank() }?.let {
                if (it.startsWith("v", ignoreCase = true)) it else "v$it"
            }
            val targetUrl = if (cleanTag != null) {
                "$GITHUB_RELEASES_WEB_BASE/tag/$cleanTag"
            } else {
                GITHUB_RELEASES_WEB_BASE
            }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    private fun clampScrollViewMaxHeight(scrollView: View?, maxDp: Int) {
        scrollView ?: return
        scrollView.post {
            val maxPx = (maxDp * scrollView.resources.displayMetrics.density).toInt()
            if (scrollView.height > maxPx) {
                scrollView.layoutParams = scrollView.layoutParams.apply {
                    height = maxPx
                }
            }
        }
    }

    fun condenseUserChangelog(rawText: String, maxBullets: Int = 5): String {
        val normalized = rawText
            .replace("\r\n", "\n")
            .replace("`", "")
            .replace("**", "")
            .replace("__", "")
            .trim()
        if (normalized.isBlank()) {
            return "• Improved widget sync & notification reliability\n• General bug fixes & stability improvements"
        }

        val headerSkipRegex = Regex("^(duorhythm\\s+v?[0-9]|highlights|what's new|release notes|overview|unified schedule.*ssot).*$", RegexOption.IGNORE_CASE)
        val verificationHeaderRegex = Regex("^(verification|build verification|testing|tests|qa).*$", RegexOption.IGNORE_CASE)
        val technicalNoiseRegex = Regex(
            "(versionCode|versionName|assembleRelease|apksigner|testDebugUnitTest|Robolectric|JUnit|" +
                "DuoRhythmFullAppAuditTest|audit\\d+|bytes\\)|SHA-256|EffectiveScheduleResolver|" +
                "AcademicHubWidget|TimetableGlanceWidget|ScheduleWidgetProvider|ExamCountdownWidget|" +
                "SmartAutomationManager|AlarmSyncManager|ClassAlarmReceiver|NotificationHelper|" +
                "HomeFragment|ScheduleFragment|DatabaseHelper|SettingsActivity|WidgetSyncHelper|" +
                "ClassesAdapter|HomeViewModel|UpdateManager|BottomSheetDialog|NestedScrollView|" +
                "SharedPreferences|MediaStore|SQLite|TEST-.*\\.xml)",
            RegexOption.IGNORE_CASE
        )

        var inVerification = false
        var hadTechnicalTrim = false
        var pendingCategory: String? = null
        val collected = mutableListOf<String>()
        val seenLower = mutableSetOf<String>()

        fun addCleanBullet(text: String) {
            val trimmed = text.trim()
                .removePrefix("•").removePrefix("-").removePrefix("*").trim()
                .replace(Regex("\\s+"), " ")
            if (trimmed.isBlank()) return
            val condensed = if (trimmed.length > 165) {
                val sentenceCut = trimmed.indexOf(". ").takeIf { it in 40..165 }
                val semiCut = trimmed.indexOf("; ").takeIf { it in 40..165 }
                val commaCut = trimmed.lastIndexOf(", ", 160).takeIf { it in 60..160 }
                when {
                    sentenceCut != null -> trimmed.substring(0, sentenceCut + 1)
                    semiCut != null -> trimmed.substring(0, semiCut)
                    commaCut != null -> trimmed.substring(0, commaCut)
                    else -> trimmed
                }
            } else {
                trimmed
            }
            val key = condensed.lowercase(Locale.US)
            if (seenLower.add(key)) {
                collected.add("• $condensed")
            }
        }

        for (rawLine in normalized.lines()) {
            val line = rawLine.trim()
                .replace(Regex("^#+\\s*"), "")
                .trim()
            if (line.isBlank() || line == "---") continue

            if (verificationHeaderRegex.matches(line.removeSuffix(":"))) {
                inVerification = true
                hadTechnicalTrim = true
                pendingCategory = null
                continue
            }
            if (inVerification) {
                hadTechnicalTrim = true
                continue
            }
            if (headerSkipRegex.matches(line.removeSuffix(":"))) {
                continue
            }

            val stripped = line.removePrefix("•").removePrefix("-").removePrefix("*").trim()
            if (stripped.isBlank()) continue

            if (technicalNoiseRegex.containsMatchIn(stripped)) {
                hadTechnicalTrim = true
                // If an entire section had a clean heading before technical bullets, preserve heading cleanly
                val cat = pendingCategory
                if (cat != null && !technicalNoiseRegex.containsMatchIn(cat)) {
                    addCleanBullet(cat)
                }
                pendingCategory = null
                continue
            }

            if (stripped.endsWith(":") && stripped.length <= 72) {
                pendingCategory = stripped.removeSuffix(":").trim()
                continue
            }

            val combined = if (pendingCategory != null) {
                val cat = pendingCategory!!.trim()
                pendingCategory = null
                "$cat — $stripped"
            } else {
                stripped
            }
            addCleanBullet(combined)
        }

        if (pendingCategory != null && !technicalNoiseRegex.containsMatchIn(pendingCategory!!)) {
            addCleanBullet(pendingCategory!!)
        }

        val cap = maxBullets.coerceAtLeast(2)
        val polishLines = listOf(
            "Improved widget sync & notification reliability",
            "General bug fixes & stability improvements"
        )
        val result = collected.take(if (hadTechnicalTrim) (cap - 1).coerceAtLeast(2) else cap).toMutableList()
        if (hadTechnicalTrim || result.size <= 2) {
            for (polish in polishLines) {
                if (result.size >= cap) break
                val key = polish.lowercase(Locale.US)
                if (seenLower.add(key)) {
                    result.add("• $polish")
                }
            }
        }
        return if (result.isNotEmpty()) {
            result.joinToString("\n")
        } else {
            polishLines.joinToString("\n") { "• $it" }
        }
    }

    private fun formatReleaseNotes(rawMarkdown: String): String = condenseUserChangelog(rawMarkdown)

    // 5. MANUAL RELEASE CHANNEL DIALOG (Settings Hub) - Dual-Channel Centered Floating Glow Card
    fun showModernDualChannelDialog(context: Context, stable: ReleaseInfo?, beta: ReleaseInfo?) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) {
            return
        }
        val (dialog, view, _) = createCenteredGlowDialog(context, R.layout.dialog_modern_updater, cancelable = true)

        val currentVersion = BuildConfig.VERSION_NAME

        view.findViewById<View>(R.id.btnCloseUpdateDialog)?.setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.btnCloseReleases)?.setOnClickListener { dialog.dismiss() }
        clampScrollViewMaxHeight(view.findViewById(R.id.svReleaseNotesPreview), 210)

        val tvStatusPill = view.findViewById<TextView>(R.id.tvUpdateStatusPill)
        val tvInstalledVersion = view.findViewById<TextView>(R.id.tvCurrentInstalledVersion)
        tvInstalledVersion?.text = "Installed: v$currentVersion"

        val tvReleaseNotes = view.findViewById<TextView>(R.id.tvReleaseNotesPreview)
        val cardStable = view.findViewById<View>(R.id.cardStableTrack)
        val tvNoStable = view.findViewById<View>(R.id.tvNoStableBanner)
        val badgeReleaseStatus = view.findViewById<TextView>(R.id.badgeBetaInstalled)
        cardStable?.visibility = View.GONE
        tvNoStable?.visibility = View.GONE
        badgeReleaseStatus?.visibility = View.GONE

        val cardRelease = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardBetaTrack)
        val tvReleaseLabel = view.findViewById<TextView>(R.id.tvBetaLabel)
        val tvReleaseVersion = view.findViewById<TextView>(R.id.tvBetaVersion)
        val btnActionRelease = view.findViewById<MaterialButton>(R.id.btnActionBeta)
        val btnTabStable = view.findViewById<TextView>(R.id.btnChannelStable)
        val btnTabBeta = view.findViewById<TextView>(R.id.btnChannelBeta)
        cardRelease?.visibility = View.VISIBLE

        fun bindChannel(channel: String) {
            val isBetaChannel = channel == CHANNEL_BETA

            val secondaryText = androidx.core.content.ContextCompat.getColor(context, R.color.text_secondary_slate)
            val accentAmber = androidx.core.content.ContextCompat.getColor(context, R.color.accent_amber_exam)
            val accentCyan = androidx.core.content.ContextCompat.getColor(context, R.color.accent_cyan_primary)
            val accentEmerald = androidx.core.content.ContextCompat.getColor(context, R.color.accent_emerald_work)
            val onPrimary = androidx.core.content.ContextCompat.getColor(context, R.color.on_primary)
            val elevatedBg = androidx.core.content.ContextCompat.getColor(context, R.color.surface_card_elevated)
            val primaryText = androidx.core.content.ContextCompat.getColor(context, R.color.text_primary_white)

            // Update segmented toggle pill states
            if (isBetaChannel) {
                btnTabStable?.setBackgroundColor(Color.TRANSPARENT)
                btnTabStable?.setTextColor(secondaryText)
                btnTabBeta?.setBackgroundResource(R.drawable.bg_status_pill_amber)
                btnTabBeta?.setTextColor(accentAmber)
            } else {
                btnTabStable?.setBackgroundResource(R.drawable.bg_version_pill_outline)
                btnTabStable?.setTextColor(accentCyan)
                btnTabBeta?.setBackgroundColor(Color.TRANSPARENT)
                btnTabBeta?.setTextColor(secondaryText)
            }

            tvReleaseLabel?.text = if (isBetaChannel) "Beta Preview" else "Official Stable"
            val targetRelease = if (isBetaChannel) beta else stable

            fun configureCheckAgain() {
                btnActionRelease?.text = "Check Again"
                btnActionRelease?.isEnabled = true
                btnActionRelease?.backgroundTintList = android.content.res.ColorStateList.valueOf(elevatedBg)
                btnActionRelease?.setTextColor(primaryText)
                btnActionRelease?.setOnClickListener {
                    btnActionRelease.isEnabled = false
                    try {
                        dialog.dismiss()
                        checkForUpdates(context, isManualCheck = true)
                    } finally {
                        btnActionRelease.isEnabled = true
                    }
                }
            }

            if (targetRelease == null) {
                tvStatusPill?.text = "PENDING"
                tvStatusPill?.setTextColor(secondaryText)
                tvStatusPill?.setBackgroundResource(R.drawable.bg_pill_dark)

                tvReleaseVersion?.text = if (isBetaChannel) "No beta preview available" else "No stable release found"
                tvReleaseVersion?.setTextColor(secondaryText)

                tvReleaseNotes?.text = if (isBetaChannel) {
                    "• No newer Beta Preview builds are currently published.\n• You will be notified automatically when a new preview ships."
                } else {
                    "• No Official Stable release is currently listed on GitHub.\n• Tap Check Again later or switch to Beta Preview."
                }
                configureCheckAgain()
                return
            }

            val cmp = compareVersions(currentVersion, targetRelease.tagName)
            when {
                cmp < 0 -> {
                    tvStatusPill?.text = "UPDATE READY"
                    tvStatusPill?.setTextColor(accentCyan)
                    tvStatusPill?.setBackgroundResource(R.drawable.bg_version_pill_outline)

                    tvReleaseVersion?.text = "${targetRelease.tagName} • Ready to install"
                    tvReleaseVersion?.setTextColor(accentCyan)

                    tvReleaseNotes?.text = condenseUserChangelog(
                        targetRelease.bodyText.ifBlank { "New ${if (isBetaChannel) "Beta Preview" else "Stable"} update available." }
                    )

                    btnActionRelease?.text = "Update Now"
                    btnActionRelease?.isEnabled = true
                    btnActionRelease?.backgroundTintList = android.content.res.ColorStateList.valueOf(accentCyan)
                    btnActionRelease?.setTextColor(onPrimary)
                    btnActionRelease?.setOnClickListener {
                        btnActionRelease.isEnabled = false
                        try {
                            dialog.dismiss()
                            showInAppDownloadDialog(context, targetRelease.downloadUrl, "${targetRelease.tagName}.apk")
                        } catch (e: Exception) {
                            com.duorhythm.app.ui.custom.DuoAlertBanner.error(context, "Unable to start download: ${e.localizedMessage ?: "Error"}")
                        } finally {
                            btnActionRelease.isEnabled = true
                        }
                    }
                }
                cmp == 0 -> {
                    tvStatusPill?.text = "UP TO DATE"
                    tvStatusPill?.setTextColor(accentEmerald)
                    tvStatusPill?.setBackgroundResource(R.drawable.bg_status_pill_emerald)

                    tvReleaseVersion?.text = "${targetRelease.tagName} • Installed"
                    tvReleaseVersion?.setTextColor(secondaryText)

                    tvReleaseNotes?.text = condenseUserChangelog(
                        targetRelease.bodyText.ifBlank { "You are running the latest DuoRhythm release." }
                    )
                    configureCheckAgain()
                }
                else -> {
                    tvStatusPill?.text = if (isBetaChannel) "ON STABLE" else "AHEAD OF STABLE"
                    tvStatusPill?.setTextColor(accentAmber)
                    tvStatusPill?.setBackgroundResource(R.drawable.bg_status_pill_amber)

                    tvReleaseVersion?.text = if (isBetaChannel) {
                        "Beta: ${targetRelease.tagName}"
                    } else {
                        "Stable: ${targetRelease.tagName}"
                    }
                    tvReleaseVersion?.setTextColor(secondaryText)

                    tvReleaseNotes?.text = if (isBetaChannel) {
                        "• You're on a newer Stable release (v$currentVersion).\n• No uninstall needed — future Beta Preview builds will appear here automatically."
                    } else {
                        "• You're currently on a newer Beta build. No uninstall needed — your next Stable release will install automatically when it arrives."
                    }
                    configureCheckAgain()
                }
            }
        }

        val initialChannel = getUpdateChannel(context)
        bindChannel(initialChannel)

        btnTabStable?.setOnClickListener {
            setUpdateChannel(context, CHANNEL_STABLE)
            bindChannel(CHANNEL_STABLE)
        }
        btnTabBeta?.setOnClickListener {
            setUpdateChannel(context, CHANNEL_BETA)
            bindChannel(CHANNEL_BETA)
        }

        dialog.show()
    }
}
