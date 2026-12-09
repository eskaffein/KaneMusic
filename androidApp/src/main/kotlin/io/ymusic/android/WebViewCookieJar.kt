package io.ymusic.android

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

    private val manager: CookieManager? = runCatching {
        CookieManager.getInstance().apply { setAcceptCookie(true) }
    }.getOrNull()

    private val fallbackStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val cm = manager
        if (cm == null) {
            val now = System.currentTimeMillis()
            for (cookie in cookies) {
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
        val cm = manager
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
            else Cookie.Builder().name(name).value(value).domain(url.host).build()
        }
    }

    fun exportSessionCookies(): List<SessionCookie> {
        val cm = manager ?: return emptyList()
        val seen = LinkedHashMap<Pair<String, String>, SessionCookie>()
        fun take(url: String, domain: String) {
            val header = runCatching { cm.getCookie(url) }.getOrNull() ?: return
            for (pair in header.split(';')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name.isEmpty()) continue
                seen[name to domain] = SessionCookie(
                    name = name,
                    value = value,
                    domain = domain,
                    secure = true,
                    httpOnly = true,
                )
            }
        }
        take("https://www.youtube.com/", "youtube.com")
        take("https://m.youtube.com/", "youtube.com")
        take("https://youtube.com/", "youtube.com")
        take("https://accounts.youtube.com/", "youtube.com")
        take("https://www.google.com/", "google.com")
        take("https://accounts.google.com/", "google.com")
        return seen.values.toList()
    }
}