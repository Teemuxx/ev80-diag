package io.github.ev80diag.update

import android.content.Context
import io.github.ev80diag.DebugLog
import io.github.ev80diag.settings.AppSettings
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * The app's only use of the internet: one GET to GitHub's "latest release" for this project, at most once a day, only when
 * the owner switched it on in Settings. Nothing about the phone or the van is sent.
 */
object UpdateChecker {
    private const val URL_LATEST = "https://api.github.com/repos/Teemuxx/ev80-diag/releases/latest"

    private val _available = MutableStateFlow<Release?>(null)
    /** A newer release to tell the owner about, or null. */
    val available: StateFlow<Release?> = _available

    private fun currentVersion(ctx: Context) =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** Re-reads the stored result (no network): after a dismiss, or when the setting is switched off. */
    fun evaluate(ctx: Context) {
        val s = AppSettings(ctx)
        _available.value = if (!s.updateCheck) null else UpdateCheck.hint(currentVersion(ctx), s.updateLatestVersion, s.updateLatestUrl, s.dismissedVersion)
    }

    /** Asks GitHub if a check is due (or [force]d, e.g. right after switching it on), stores the answer and updates [available]. */
    suspend fun refresh(ctx: Context, force: Boolean = false) {
        val s = AppSettings(ctx)
        val store = object : UpdateCheck.Store {
            override var lastCheckMs by s::lastUpdateCheckMs
            override var latestVersion by s::updateLatestVersion
            override var latestUrl by s::updateLatestUrl
        }
        var asked = false
        val release = UpdateCheck.refresh(s.updateCheck, store, System.currentTimeMillis(), force) { asked = true; withContext(Dispatchers.IO) { fetch() } }
        if (asked) DebugLog.log(if (release != null) "update check: latest release ${release.version}" else "update check: no release found")
        evaluate(ctx)
    }

    private fun fetch(): Release? = try {
        val c = URL(URL_LATEST).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 10_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "EV80-diag")
            if (c.responseCode == 200) UpdateCheck.parse(c.inputStream.bufferedReader().readText()) else null
        } finally { c.disconnect() }
    } catch (e: Exception) {
        DebugLog.log("update check failed: $e"); null
    }
}
