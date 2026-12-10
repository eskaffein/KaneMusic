package io.ymusic.android

import android.os.SystemClock
import android.webkit.CookieManager
import io.ymusic.ui.SessionCookie
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * A [CookieJar] backed by the Android WebView [CookieManager] — the single cookie store shared by
 * the scraping engine's HTTP, the MSE YouTube player, and the login WebView. Falls back to an
 * in-memory store if Android System WebView is updating or disabled so startup never crashes.
 */
class WebViewCookieJar : CookieJar {

    @Volatile
    private var cachedManager: CookieManager? = null

    @Volatile
    private var lastRetryElapsedMs: Long = 0L

    private val fallbackStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private fun cookieManager(): CookieManager? {
        cachedManager?.let { return it }
        val now = SystemClock.elapsedRealtime()
        if (lastRetryElapsedMs != 0L && now - lastRetryElapsedMs < MANAGER_RETRY_COOLDOWN_MS) {
            return null
        }
        synchronized(this) {
            cachedManager?.let { return it }
            val current = SystemClock.elapsedRealtime()
            if (lastRetryElapsedMs != 0L && current - lastRetryElapsedMs < MANAGER_RETRY_COOLDOWN_MS) {
                return null
            }
            lastRetryElapsedMs = current
            val resolved = runCatching {
                CookieManager.getInstance().apply { setAcceptCookie(true) }
            }.getOrNull()
            if (resolved != null) {
                cachedManager = resolved
                migrateFallbackCookies(resolved)
            }
            return resolved
        }
    }

    private fun migrateFallbackCookies(cm: CookieManager) {
        if (fallbackStore.isEmpty()) return
        val now = System.currentTimeMillis()
        runCatching {
            for ((_, list) in fallbackStore) {
                synchronized(list) {
                    for (cookie in list) {
                        if (cookie.expiresAt > now) {
                            cm.setCookie("https://${cookie.domain}${cookie.path}", cookie.toString())
                        }
                    }
                    list.clear()
                }
            }
            fallbackStore.clear()
        }
    }

    fun flush() {
        runCatching { cookieManager()?.flush() }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val cm = cookieManager()
        if (cm == null) {
            val now = System.currentTimeMillis()
            for (cookie in cookies) {
                if (!cookie.matches(url)) continue
                val list = fallbackStore.computeIfAbsent(cookie.domain) { mutableListOf() }
                synchronized(list) {
                    list.removeAll { it.name == cookie.name && it.path == cookie.path }
                    if (cookie.expiresAt > now) list.add(cookie)
                }
            }
            return
        }
        val u = url.toString()
        runCatching {
            for (cookie in cookies) {
                val host = url.host
                val ownDomain = host == cookie.domain || host.endsWith(".${cookie.domain}")
                cm.setCookie(if (ownDomain) u else "https://${cookie.domain}${cookie.path}", cookie.toString())
            }
            cm.flush()
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val cm = cookieManager()
        if (cm == null) {
            val now = System.currentTimeMillis()
            val result = mutableListOf<Cookie>()
            for ((domain, list) in fallbackStore) {
                if (url.host == domain || url.host.endsWith(".$domain")) {
                    synchronized(list) {
                        list.removeAll { it.expiresAt <= now }
                        result.addAll(list.filter { it.matches(url) })
                    }
                }
            }
            return result
        }
        val header = runCatching { cm.getCookie(url.toString()) }.getOrNull() ?: return emptyList()
        return header.split(';').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val name = pair.substring(0, eq).trim()
            val value = pair.substring(eq + 1).trim()
            if (name.isEmpty()) null
            else runCatching {
                Cookie.Builder().name(name).value(value).domain(url.host).build()
            }.getOrNull()
        }
    }

    fun exportSessionCookies(): List<SessionCookie> {
        val cm = cookieManager() ?: return emptyList()
        val seen = LinkedHashMap<Pair<String, String>, SessionCookie>()
        fun take(url: String, host: String, parentDomain: String) {
            val header = runCatching { cm.getCookie(url) }.getOrNull() ?: return
            for (pair in header.split(';')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name.isEmpty()) continue
                val cookieDomain = if (name.startsWith("__Host-", ignoreCase = true)) host else parentDomain
                seen[name to cookieDomain] = SessionCookie(
                    name = name,
                    value = value,
                    domain = cookieDomain,
                    secure = true,
                    httpOnly = isSensitiveHttpOnly(name),
                )
            }
        }
        take("https://www.youtube.com/", "www.youtube.com", "youtube.com")
        take("https://m.youtube.com/", "m.youtube.com", "youtube.com")
        take("https://youtube.com/", "youtube.com", "youtube.com")
        take("https://accounts.youtube.com/", "accounts.youtube.com", "youtube.com")
        take("https://www.google.com/", "www.google.com", "google.com")
        take("https://accounts.google.com/", "accounts.google.com", "google.com")
        return seen.values.toList()
    }

    private fun isSensitiveHttpOnly(name: String): Boolean =
        name in SENSITIVE_HTTP_ONLY_COOKIES ||
            name.startsWith("__Secure-", ignoreCase = true) ||
            name.startsWith("__Host-", ignoreCase = true)

    private companion object {
        const val MANAGER_RETRY_COOLDOWN_MS = 5_000L
        val SENSITIVE_HTTP_ONLY_COOKIES = setOf("SID", "HSID", "SSID", "APISID", "SAPISID")
    }
}