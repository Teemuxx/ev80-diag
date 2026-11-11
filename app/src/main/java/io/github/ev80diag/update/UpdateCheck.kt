package io.github.ev80diag.update

import org.json.JSONException
import org.json.JSONObject

data class Release(val version: String, val url: String)

/** The rules of the update hint (spec §11); no network here. */
object UpdateCheck {
    const val DAY_MS = 24 * 3_600_000L
    private const val LINK_PREFIX = "https://github.com/"

    /** GitHub's "latest release" JSON: tag without a leading v, and the release page. Null for anything else. */
    fun parse(json: String): Release? = try {
        val o = JSONObject(json)
        val tag = o.optString("tag_name").removePrefix("v").removePrefix("V")
        val url = o.optString("html_url")
        if (tag.isBlank() || !url.startsWith(LINK_PREFIX)) null else Release(tag, url)
    } catch (_: JSONException) { null }

    private fun numbers(v: String): List<Int>? =
        v.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.isNotEmpty() }

    /** [latest] is a higher version than [current]; "0.5.0-dev" is below "0.5.0". Unreadable versions are never newer. */
    fun isNewer(current: String, latest: String): Boolean {
        val c = numbers(current) ?: return false
        val l = numbers(latest) ?: return false
        for (i in 0 until maxOf(c.size, l.size)) {
            val a = c.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return b > a
        }
        return current.contains('-') && !latest.contains('-')
    }

    fun due(enabled: Boolean, lastMs: Long, nowMs: Long): Boolean = enabled && nowMs - lastMs >= DAY_MS

    /** What to show on the Connect screen: the stored latest release if it is newer than this app and not dismissed. */
    fun hint(current: String, latestVersion: String?, latestUrl: String?, dismissed: String?): Release? {
        if (latestVersion == null || latestUrl == null || latestVersion == dismissed) return null
        return if (isNewer(current, latestVersion)) Release(latestVersion, latestUrl) else null
    }

    /** Where the last check's time and answer are kept (AppSettings in the app). */
    interface Store { var lastCheckMs: Long; var latestVersion: String?; var latestUrl: String? }

    /**
     * Asks [fetch] when [enabled] and a day has passed (or [force]d, right after switching it on). Every attempt counts,
     * also one with no answer: GitHub is asked at most once a day.
     */
    suspend fun refresh(enabled: Boolean, store: Store, nowMs: Long, force: Boolean, fetch: suspend () -> Release?): Release? {
        if (!enabled || !(force || due(true, store.lastCheckMs, nowMs))) return null
        store.lastCheckMs = nowMs
        val r = fetch() ?: return null
        store.latestVersion = r.version; store.latestUrl = r.url
        return r
    }
}
