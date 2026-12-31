package io.github.nindzyago.torrentodrive.trackers

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONTokener
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * All RuTracker traffic goes through a real browser engine (WebView), so the site sees an ordinary browser,
 * and if Cloudflare asks to prove you're not a robot, the WebView is shown on screen and a human does it.
 */
@SuppressLint("SetJavaScriptEnabled")
class RutrackerWeb(context: Context) {

    /** true while Cloudflare is waiting for a human: the WebView must be shown over the UI. */
    val challenge = mutableStateOf(false)

    /** true while the rutracker.org sign-in page is on screen. */
    val manualLogin = mutableStateOf(false)

    /** The signed-in username (null if not signed in). */
    val user = mutableStateOf<String?>(null)

    private val prefs = context.getSharedPreferences("rutracker", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var pageLoaded: CompletableDeferred<Unit>? = null

    /**
     * Until when the site counts as silent: after a page that didn't load in time, everything else fails at once
     * instead of waiting its own full timeout in the queue behind the lock (shelves, posters, a search, opening a release).
     */
    @Volatile
    private var silentUntil = 0L
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

    val webView: WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                pageLoaded?.complete(Unit)
                if (manualLogin.value && url.startsWith(BASE)) checkManualLogin(view)
            }
        }
        addJavascriptInterface(Bridge(), "TvBridge")
    }

    /** Top-level forums that can fill shelves, learned from the forum list of the site's search page. */
    val sections = mutableStateOf<List<TrackerSection>>(emptyList())

    /** Forum ids (the forum and its subforums) of each section. */
    private var sectionForums: Map<String, List<String>> = emptyMap()

    init {
        CookieManager.getInstance().setAcceptCookie(true)
        user.value = prefs.getString(KEY_USER, null)
        if (user.value != null) restoreCookies()
        restoreSections(prefs.getString(KEY_SECTIONS, null))
    }

    /** Reads the forum tree from tracker.php's forum list: each top-level forum becomes a section. */
    suspend fun refreshSections() {
        val json = mutex.withLock {
            load("$BASE/forum/tracker.php", interactive = false)
            requireSession(interactive = false)
            jsString(FORUMS_JS) ?: "[]"
        }
        if (restoreSections(json) > 0) prefs.edit().putString(KEY_SECTIONS, json).apply()
    }

    private fun restoreSections(json: String?): Int {
        val arr = runCatching { JSONArray(json ?: return 0) }.getOrNull() ?: return 0
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val forums = o.optJSONArray("forums") ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val title = o.optString("title").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Triple(TrackerSection(id, title, isVideo(o.optString("group"), title)), id, (0 until forums.length()).map { forums.optString(it) }.filter { it.all(Char::isDigit) && it.isNotEmpty() })
        }
        if (list.isEmpty()) return 0
        sectionForums = list.associate { it.second to it.third }
        sections.value = list.map { it.first }
        return list.size
    }

    /**
     * Newest or most popular releases of each section, one tracker.php page per section. The lock is taken
     * per page, so a search started meanwhile waits for at most one page. A Cloudflare check stops the run
     * instead of popping up the WebView: nobody asked for these pages.
     */
    suspend fun browse(kind: Browse, sections: List<TrackerSection>): Map<String, List<TorrentItem>> {
        val out = linkedMapOf<String, List<TorrentItem>>()
        for (s in sections) {
            val forums = sectionForums[s.id]?.takeIf { it.isNotEmpty() } ?: continue
            // o=1: by registration date, o=10: by seeders; s=2: descending; tm=7: registered in the last 7 days
            val order = if (kind == Browse.New) "o=1&s=2" else "o=10&s=2&tm=7"
            out[s.id] = mutex.withLock {
                load("$BASE/forum/tracker.php?f=${forums.joinToString(",")}&$order", interactive = false)
                requireSession(interactive = false)
                parseResults(jsString(SEARCH_JS) ?: "[]")
            }
        }
        return out
    }

    suspend fun search(query: String): List<TorrentItem> = mutex.withLock {
        val q = URLEncoder.encode(query, "windows-1251")
        // o=10: sort by seeders, s=2: descending
        load("$BASE/forum/tracker.php?nm=$q&o=10&s=2")
        requireSession(interactive = true)
        parseResults(jsString(SEARCH_JS) ?: "[]")
    }

    private fun parseResults(json: String): List<TorrentItem> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TorrentItem(
                trackerId = ID,
                tracker = NAME,
                title = o.getString("title"),
                size = o.getString("size").replace(Regex("\\s+"), " "),
                seeds = o.getInt("seeds"),
                peers = o.getInt("peers"),
                link = o.getString("id"),
                forum = o.optString("forum"),
            )
        }
    }

    /**
     * Torrent page details: the first post's first image, its text with line breaks (spoilers, quotes and
     * MediaInfo left out, at most 20 KB) and the registration date. The page is fetched from the RuTracker
     * context and parsed with DOMParser, so its images aren't loaded and the WebView doesn't waste memory.
     */
    suspend fun details(topicId: String): TorrentDetails? = mutex.withLock {
        if (!onRutracker()) load("$BASE/forum/index.php")
        val json = jsAsync(
            "fetch('/forum/viewtopic.php?t=$topicId',{credentials:'include'})" +
                ".then(function(r){return r.arrayBuffer();})" +
                ".then(function(b){var html=new TextDecoder('windows-1251').decode(b);" +
                "var d=new DOMParser().parseFromString(html,'text/html');" +
                "var post=d.querySelector('.post_body');if(!post)return '';" +
                "var e=post.querySelector('var.postImg, img.postImg, img');" +
                "var img=e?(e.getAttribute('title')||e.getAttribute('src')||''):'';" +
                "function tx(n){var o='';n.childNodes.forEach(function(c){" +
                "if(c.nodeType==3){o+=c.nodeValue.replace(/\\n/g,' ');return;}if(c.nodeType!=1)return;" +
                "var t=c.tagName,cl=(c.className||'')+'';if(t=='BR'){o+='\\n';return;}" +
                "if(t=='SCRIPT'||t=='STYLE'||/sp-wrap|sp-body|sp-head|q-wrap|c-wrap/.test(cl))return;" +
                "var b=/^(DIV|P|LI|UL|OL|HR|H[1-6]|TABLE|TR|PRE|BLOCKQUOTE)$/.test(t);if(b)o+='\\n';o+=tx(c);if(b)o+='\\n';});return o;}" +
                "var m=/Зарегистрирован[^\\[]*\\[\\s*([^\\]]+?)\\s*\\]/.exec(d.body?d.body.textContent:'');" +
                "return img+'\\u0001'+(m?m[1]:'')+'\\u0001'+tx(post).slice(0,20000);})"
        )
        detailsOf(json)
    }

    /** Downloads the .torrent from the RuTracker page context, with cookies, like an ordinary browser. */
    suspend fun torrentFile(topicId: String): ByteArray = mutex.withLock {
        if (!onRutracker()) load("$BASE/forum/index.php")
        val b64 = jsAsync(
            "fetch('/forum/dl.php?t=$topicId',{credentials:'include'})" +
                ".then(function(r){if(!r.ok)throw new Error('HTTP '+r.status);return r.arrayBuffer();})" +
                ".then(function(b){var u=new Uint8Array(b),s='';for(var i=0;i<u.length;i+=32768)" +
                "{s+=String.fromCharCode.apply(null,u.subarray(i,i+32768));}return btoa(s);})"
        )
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        // a .torrent is a bencoded dictionary starting with 'd'; otherwise the site returned HTML (not signed in, rate limit, etc.)
        if (bytes.isEmpty() || bytes[0] != 'd'.code.toByte()) error("RuTracker did not return a .torrent — try signing in again")
        bytes
    }

    /**
     * Opens the real rutracker.org sign-in page full screen. The user signs in directly on the site
     * (with the remote-driven cursor and the system keyboard); the app never sees the username or password,
     * it only notices from the page that sign-in succeeded and keeps the session.
     */
    fun startLogin() {
        manualLogin.value = true
        webView.loadUrl("$BASE/forum/login.php")
    }

    fun cancelLogin() {
        manualLogin.value = false
        webView.loadUrl("about:blank")
    }

    suspend fun logout() = withContext(Dispatchers.Main) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        prefs.edit().remove(KEY_COOKIES).apply()
        webView.loadUrl("about:blank")
        setUser(null)
    }

    /** During sign-in, checks after every page load whether the user has signed in yet. */
    private fun checkManualLogin(view: WebView) {
        view.evaluateJavascript("(function(){var a=document.querySelector('#logged-in-username');return a?a.textContent.trim():null;})()") { raw ->
            val name = JSONTokener(raw ?: "null").nextValue() as? String ?: return@evaluateJavascript
            backupCookies()
            setUser(name)
            manualLogin.value = false
            view.loadUrl("about:blank")
        }
    }

    private fun setUser(name: String?) {
        user.value = name
        prefs.edit().apply { if (name == null) remove(KEY_USER) else putString(KEY_USER, name) }.apply()
    }

    private suspend fun load(url: String, interactive: Boolean = true) {
        if (System.currentTimeMillis() < silentUntil) error(NOT_ANSWERING)
        val done = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            pageLoaded = done
            webView.loadUrl(url)
        }
        if (withTimeoutOrNull(PAGE_TIMEOUT) { done.await() } == null) {
            silentUntil = System.currentTimeMillis() + SILENT_PAUSE
            withContext(Dispatchers.Main) { webView.stopLoading() }
            error(NOT_ANSWERING)
        }
        silentUntil = 0
        if (!interactive) {
            if (isChallenge()) error("$NAME: Cloudflare check, open a search to pass it")
            return
        }
        passChallenge()
    }

    /** If the page shows a Cloudflare check, shows the WebView and waits until it passes (on its own or with human help). */
    private suspend fun passChallenge() {
        if (!isChallenge()) return
        withContext(Dispatchers.Main) {
            challenge.value = true
            // the UI shows it on the next frame, but an invisible view can't take focus now
            webView.visibility = View.VISIBLE
            webView.requestFocus()
        }
        try {
            withTimeout(CHALLENGE_TIMEOUT) {
                while (isChallenge()) {
                    val next = CompletableDeferred<Unit>()
                    withContext(Dispatchers.Main) { pageLoaded = next }
                    withTimeoutOrNull(2_000) { next.await() }
                }
            }
            delay(500)
        } finally {
            withContext(Dispatchers.Main) { challenge.value = false }
        }
    }

    private suspend fun isChallenge(): Boolean = js(
        "return document.title.indexOf('Just a moment')>=0 || !!document.querySelector('#challenge-form,.cf-turnstile,#cf-challenge-running,[id^=\"cf-chl\"],script[src*=\"challenges.cloudflare.com\"]');"
    ) == "true"

    /**
     * What the page says about the session: signed in (our name in the header), signed out (the site shows
     * its sign-in form) or neither (an error page, a page that hasn't finished, a redirect).
     */
    private suspend fun session(): Session = when (js(SESSION_JS).trim('"')) {
        "in" -> Session.In
        "out" -> Session.Out
        else -> Session.Unknown
    }

    /**
     * After a page load: carries on when signed in (and keeps a copy of the session); signs out only when the
     * site itself shows the sign-in form, twice, the second time on the home page. Anything else is an error
     * that leaves the sign-in alone: the next page will most likely be fine.
     */
    private suspend fun requireSession(interactive: Boolean) {
        when (session()) {
            Session.In -> { backupCookies(); return }
            Session.Unknown -> error("$NAME: the page did not load, try again")
            Session.Out -> {
                load("$BASE/forum/index.php", interactive)
                when (session()) {
                    Session.In -> { backupCookies(); error("$NAME: the page did not load, try again") }
                    Session.Out -> { setUser(null); throw LoginRequired(NAME) }
                    Session.Unknown -> error("$NAME: the page did not load, try again")
                }
            }
        }
    }

    private enum class Session { In, Out, Unknown }

    /**
     * Keeps a copy of the RuTracker cookies in the app's settings and writes the cookie store to disk at once,
     * so an update (the process is killed right away) or a WebView reset doesn't lose the session.
     */
    private fun backupCookies() {
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookies = cm.getCookie(BASE) ?: return
        if (hasSession(cookies) && cookies != prefs.getString(KEY_COOKIES, null)) prefs.edit().putString(KEY_COOKIES, cookies).apply()
    }

    /** At start: if the WebView has lost the session cookie but we kept a copy, put the copy back. */
    private fun restoreCookies() {
        val cm = CookieManager.getInstance()
        val restore = cookiesToRestore(cm.getCookie(BASE), prefs.getString(KEY_COOKIES, null))
        if (restore.isEmpty()) return
        restore.forEach { pair -> cm.setCookie(BASE, "$pair; Domain=.rutracker.org; Path=/; Max-Age=31536000; Secure") }
        cm.flush()
    }

    private suspend fun onRutracker(): Boolean = withContext(Dispatchers.Main) {
        webView.url?.startsWith(BASE) == true
    }

    /** Runs a JS function body and returns the result as JSON, the way evaluateJavascript returns it. */
    private suspend fun js(body: String): String =
        // a WebView whose page hangs never calls back: without a timeout this would hold the lock for good
        withTimeoutOrNull(JS_TIMEOUT) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    webView.evaluateJavascript("(function(){$body})()") { cont.resume(it ?: "null") }
                }
            }
        } ?: error("$NAME: the page did not answer")

    private suspend fun jsString(body: String): String? = JSONTokener(js(body)).nextValue() as? String

    /** Runs a JS promise and waits for the result via the TvBridge bridge. */
    private suspend fun jsAsync(promise: String): String {
        val id = UUID.randomUUID().toString()
        val result = CompletableDeferred<String>()
        pending[id] = result
        js("($promise).then(function(r){TvBridge.done('$id',String(r));}).catch(function(e){TvBridge.fail('$id',String(e));});return true;")
        return try {
            withTimeoutOrNull(FETCH_TIMEOUT) { result.await() } ?: error(NOT_ANSWERING)
        } finally {
            pending.remove(id)
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun done(id: String, data: String) {
            pending[id]?.complete(data)
        }

        @JavascriptInterface
        fun fail(id: String, error: String) {
            pending[id]?.completeExceptionally(Exception(error))
        }
    }

    companion object {
        private val MONTHS = listOf("янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

        /** Separates the page script's answer: image, registration date, post text. */
        internal const val SEP = '\u0001'

        /** The page script's answer "img␁added␁text"; null when the page had no post (signed out, check, error). */
        internal fun detailsOf(answer: String): TorrentDetails? {
            val parts = answer.split(SEP, limit = 3)
            if (parts.size != 3) return null
            val parsed = DescriptionText.parse(parts[2])
            val poster = parts[0].takeIf { it.startsWith("http") }
            if (poster == null && parsed.description.isEmpty() && parsed.facts.isEmpty()) return null
            return TorrentDetails(poster, parsed.description, parsed.facts, parsed.ratings, addedOf(parts[1]))
        }

        /** "11-Ноя-24 15:30" → "11.11.2024". */
        internal fun addedOf(s: String): String {
            val m = Regex("(\\d{1,2})-(\\p{L}{3})-(\\d{2})").find(s) ?: return ""
            val month = MONTHS.indexOf(m.groupValues[2].lowercase()) + 1
            if (month == 0) return ""
            return "%02d.%02d.20%s".format(m.groupValues[1].toInt(), month, m.groupValues[3])
        }

        /** Our username in the header: signed in. The sign-in form (password field) or the sign-in page: signed out. */
        private const val SESSION_JS =
            "if(document.querySelector('#logged-in-username, a[href*=\"logout\"]'))return 'in';" +
                "if(location.pathname.indexOf('login.php')>=0||document.querySelector('input[name=\"login_password\"]'))return 'out';" +
                "return 'unknown';"

        /** The session cookie RuTracker sets on sign-in. */
        private fun hasSession(cookies: String?) = cookies?.split(';')?.any { it.trim().startsWith("bb_session=") } == true

        /** "a=1; b=2" pairs of [backup] to put back when [current] has no session cookie; none otherwise. */
        internal fun cookiesToRestore(current: String?, backup: String?): List<String> {
            if (hasSession(current) || !hasSession(backup)) return emptyList()
            val have = current.orEmpty().split(';').map { it.trim().substringBefore('=') }.toSet()
            return backup!!.split(';').map { it.trim() }.filter { it.contains('=') && it.substringBefore('=') !in have }
        }

        const val ID = "rutracker"
        const val NAME = "RuTracker"
        private const val BASE = "https://rutracker.org"
        const val SITE = "$BASE/forum/index.php"
        private const val KEY_USER = "user"
        private const val KEY_COOKIES = "cookies"
        private const val KEY_SECTIONS = "sections"

        /** Sections shown by default: films, series, cartoons, anime and documentaries, not format or 3D copies. */
        internal fun isVideo(group: String, title: String): Boolean {
            val t = title.lowercase()
            val g = group.lowercase()
            val videoGroup = Regex("кино|сериал|документал|мульт|аниме").containsMatchIn(g)
            val videoForum = Regex("кино|фильм|сериал|мульт|аниме|документальн").containsMatchIn(t)
            val copies = Regex("3d|стерео|dvd|hd video|театр|трейлер|обуч|видеоурок|курс").containsMatchIn(t)
            return videoGroup && videoForum && !copies
        }

        /** The forum tree from tracker.php's forum list: top-level forums with their subforums ("|- …" options). */
        private val FORUMS_JS = """
            var out = [], cur = null;
            var sel = document.querySelector('#fs-main') || document.querySelector('select[name="f[]"]');
            if (!sel) return '[]';
            sel.querySelectorAll('optgroup').forEach(function (g) {
              var group = (g.getAttribute('label') || '').replace(/\u00a0/g, ' ').trim();
              cur = null;
              g.querySelectorAll('option').forEach(function (o) {
                var v = o.value;
                if (!/^\d+$/.test(v)) return;
                var text = o.textContent.replace(/\u00a0/g, ' ');
                var sub = /^\s*\|-/.test(text);
                var title = text.replace(/^\s*\|-\s*/, '').trim();
                if (!sub) { cur = {id: v, title: title, group: group, forums: [v]}; out.push(cur); }
                else if (cur) cur.forums.push(v);
              });
            });
            return JSON.stringify(out);
        """.trimIndent()
        private const val PAGE_TIMEOUT = 25_000L
        private const val FETCH_TIMEOUT = 30_000L
        private const val JS_TIMEOUT = 15_000L

        /** How long to fail at once after a page timed out, before trying the site again. */
        private const val SILENT_PAUSE = 60_000L
        private const val NOT_ANSWERING = "$NAME is not answering: in Settings → Connection try Automatic"
        private const val CHALLENGE_TIMEOUT = 180_000L

        private val SEARCH_JS = """
            var out = [];
            document.querySelectorAll('tr.hl-tr, tr[id^="trs-tr-"]').forEach(function (tr) {
              var a = tr.querySelector('a.tLink, a[href*="viewtopic.php?t="]');
              if (!a) return;
              var m = (a.getAttribute('href') || '').match(/t=(\d+)/);
              var id = a.getAttribute('data-topic_id') || (m && m[1]);
              if (!id) return;
              var size = tr.querySelector('td.tor-size a, td.tor-size');
              var seeds = tr.querySelector('.seedmed');
              var peers = tr.querySelector('.leechmed');
              var forum = tr.querySelector('td.f-name-col a, .f-name a, a.gen.f');
              out.push({
                id: id,
                title: a.textContent.trim(),
                size: size ? size.textContent.replace(/[^\d.,A-Za-zА-Яа-я ]/g, ' ').trim() : '',
                seeds: seeds ? (parseInt(seeds.textContent, 10) || 0) : 0,
                peers: peers ? (parseInt(peers.textContent, 10) || 0) : 0,
                forum: forum ? forum.textContent.trim() : ''
              });
            });
            return JSON.stringify(out);
        """.trimIndent()
    }
}

class RutrackerProvider(private val web: RutrackerWeb) : TrackerProvider {
    override val id = RutrackerWeb.ID
    override val name = RutrackerWeb.NAME
    override val site = RutrackerWeb.SITE

    override suspend fun search(query: String) = web.search(query)

    override suspend fun source(item: TorrentItem) = TorrentSource.File(web.torrentFile(item.link))

    private val pages = DetailsCache()

    override suspend fun poster(item: TorrentItem) = details(item)?.poster

    override suspend fun details(item: TorrentItem) = pages.get(item.link) { web.details(item.link) }

    override val requiresSignIn = true
    override val isSignedIn: Boolean get() = web.user.value != null
    override fun startSignIn() = web.startLogin()
    override suspend fun signOut() = web.logout()

    override val sections: List<TrackerSection> get() = web.sections.value

    override suspend fun refreshSections() = web.refreshSections()

    override suspend fun browse(kind: Browse, sections: List<TrackerSection>) = web.browse(kind, sections)
}
