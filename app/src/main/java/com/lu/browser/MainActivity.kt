package com.lu.browser

import android.Manifest
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.URLUtil
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.addTextChangedListener
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.ProgressDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebResponse

class MainActivity : AppCompatActivity() {

    // ---------- views ----------
    private lateinit var gecko: GeckoView
    private lateinit var urlBar: EditText
    private lateinit var urlBox: View
    private lateinit var siteInfo: TextView
    private lateinit var btnReload: TextView
    private lateinit var btnBack: TextView
    private lateinit var btnForward: TextView
    private lateinit var btnHome: TextView
    private lateinit var btnTabs: TextView
    private lateinit var btnMenu: TextView
    private lateinit var progress: ProgressBar
    private lateinit var toolbar: View
    private lateinit var bottomBar: View
    private lateinit var findBar: View
    private lateinit var findInput: EditText
    private lateinit var findPrev: TextView
    private lateinit var findNext: TextView
    private lateinit var findClose: TextView

    // ---------- estado ----------
    private lateinit var store: Store
    private lateinit var prefs: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private val tabs = mutableListOf<Tab>()
    private var current: Tab? = null
    private var fullscreen = false
    private val builtinExtensions = mutableMapOf<String, WebExtension>()
    private val extEnabled = mutableMapOf<String, Boolean>()
    private val essentialExtensions = setOf("ublock-origin", "istilldontcareaboutcookies")
    private var pendingAndroidPerm: PermissionDelegate.Callback? = null
    private var pendingFile: Pair<PromptDelegate.FilePrompt, GeckoResult<PromptDelegate.PromptResponse>>? = null

    private val rt: GeckoRuntime get() = Gecko.runtime(this)

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val pending = pendingFile ?: return@registerForActivityResult
        pendingFile = null
        val prompt = pending.first
        val res = pending.second
        val data = r.data
        if (r.resultCode != RESULT_OK || data == null) {
            res.complete(prompt.dismiss())
            return@registerForActivityResult
        }
        val uris = mutableListOf<Uri>()
        data.data?.let { uris.add(it) }
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        val list = uris.distinct()
        when {
            list.isEmpty() -> res.complete(prompt.dismiss())
            prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE ->
                res.complete(prompt.confirm(this, list.toTypedArray()))
            else -> res.complete(prompt.confirm(this, list[0]))
        }
    }

    // ============================================================
    // ciclo de vida
    // ============================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        store = Store(this)

        gecko = findViewById(R.id.gecko)
        urlBar = findViewById(R.id.urlBar)
        urlBox = findViewById(R.id.urlBox)
        siteInfo = findViewById(R.id.siteInfo)
        btnReload = findViewById(R.id.btnReload)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        btnHome = findViewById(R.id.btnHome)
        btnTabs = findViewById(R.id.btnTabs)
        btnMenu = findViewById(R.id.btnMenu)
        progress = findViewById(R.id.progress)
        toolbar = findViewById(R.id.toolbar)
        bottomBar = findViewById(R.id.bottomBar)
        findBar = findViewById(R.id.findBar)
        findInput = findViewById(R.id.findInput)
        findPrev = findViewById(R.id.findPrev)
        findNext = findViewById(R.id.findNext)
        findClose = findViewById(R.id.findClose)

        applyChromeColors()
        setupListeners()
        applyPrefs()
        installExtensions()
        restoreOrOpen()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val t = current
                when {
                    findBar.visibility == View.VISIBLE -> hideFind()
                    fullscreen -> t?.session?.exitFullScreen()
                    t != null && t.canBack -> t.session.goBack()
                    t != null && t.parent != null && tabs.contains(t.parent) -> closeTab(t)
                    else -> moveTaskToBack(true)
                }
            }
        })

        handler.postDelayed(discardRunnable, 60_000)

        val last = prefs.getLong("last_update_check", 0L)
        if (System.currentTimeMillis() - last > 12 * 3600 * 1000L) {
            prefs.edit().putLong("last_update_check", System.currentTimeMillis()).apply()
            Updater.check(this, manual = false)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        applyPrefs()
    }

    override fun onPause() {
        super.onPause()
        saveSession()
    }

    override fun onDestroy() {
        handler.removeCallbacks(discardRunnable)
        tabs.toList().forEach {
            try { it.session.close() } catch (_: Exception) {}
        }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyChromeColors()
    }

    // ============================================================
    // descarrega abas paradas para liberar memória
    // ============================================================
    private val discardRunnable = object : Runnable {
        override fun run() {
            discardIdleTabs()
            handler.postDelayed(this, 60_000)
        }
    }

    private fun discardIdleTabs() {
        if (!prefs.getBoolean("discard_tabs", true)) return
        val minutes = prefs.getString("discard_after", "10")?.toLongOrNull() ?: 10L
        val limit = System.currentTimeMillis() - minutes * 60_000L
        for (t in tabs) {
            if (t === current || t.geckoOpens || t.playing) continue
            if (!t.session.isOpen || t.lastActive > limit) continue
            if (t.url.isBlank()) continue
            try {
                t.pendingUrl = t.url
                t.loading = false
                t.session.setActive(false)
                t.session.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { createTab(it.toString()) }
        }
    }

    private fun restoreOrOpen() {
        try {
            val arr = JSONArray(prefs.getString("session", "[]"))
            val sel = prefs.getInt("session_sel", 0)
            if (arr.length() > 0) {
                for (i in 0 until minOf(arr.length(), 30)) {
                    createTab(arr.getString(i), lazy = true, select = false)
                }
                selectTab(tabs[sel.coerceIn(0, tabs.size - 1)])
            }
        } catch (_: Exception) {
        }
        if (tabs.isEmpty()) createTab(home())
        handleIntent(intent)
    }

    private fun saveSession() {
        val saved = tabs.filter { !it.isPrivate && it.url.isNotBlank() }
        val arr = JSONArray()
        saved.forEach { arr.put(it.url) }
        val sel = saved.indexOf(current).coerceAtLeast(0)
        prefs.edit().putString("session", arr.toString()).putInt("session_sel", sel).apply()
    }

    // ============================================================
    // aparência e listeners
    // ============================================================
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun applyChromeColors() {
        val bar = ContextCompat.getColor(this, R.color.bar)
        val field = ContextCompat.getColor(this, R.color.field)
        val text = ContextCompat.getColor(this, R.color.text)
        val hint = ContextCompat.getColor(this, R.color.hint)
        val accent = ContextCompat.getColor(this, R.color.accent)
        findViewById<View>(R.id.root).setBackgroundColor(bar)
        toolbar.setBackgroundColor(bar)
        bottomBar.setBackgroundColor(bar)
        findBar.setBackgroundColor(bar)
        urlBox.background = GradientDrawable().apply {
            setColor(field)
            cornerRadius = dp(20).toFloat()
        }
        urlBar.setTextColor(text)
        urlBar.setHintTextColor(hint)
        findInput.setTextColor(text)
        findInput.setHintTextColor(hint)
        listOf(siteInfo, btnReload, btnBack, btnForward, btnHome, btnTabs, btnMenu, findPrev, findNext, findClose)
            .forEach { it.setTextColor(text) }
        progress.progressTintList = ColorStateList.valueOf(accent)
        window.statusBarColor = bar
        window.navigationBarColor = bar
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    private fun setupListeners() {
        urlBar.setOnEditorActionListener { _, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                loadInCurrent(resolve(urlBar.text.toString()))
                hideKeyboard()
                urlBar.clearFocus()
                gecko.requestFocus()
                true
            } else false
        }
        urlBar.setOnFocusChangeListener { _, has ->
            if (has) {
                urlBar.setText(current?.url ?: "")
                urlBar.post { urlBar.selectAll() }
            } else refreshUi()
        }
        btnReload.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (t.loading) t.session.stop() else t.session.reload()
        }
        btnBack.setOnClickListener { current?.takeIf { it.canBack }?.session?.goBack() }
        btnForward.setOnClickListener { current?.takeIf { it.canForward }?.session?.goForward() }
        btnHome.setOnClickListener { loadInCurrent(home()) }
        btnTabs.setOnClickListener { showTabs() }
        btnTabs.setOnLongClickListener { createTab(home()); true }
        btnMenu.setOnClickListener { showMenu() }

        findInput.addTextChangedListener { doFind(true) }
        findInput.setOnEditorActionListener { _, _, _ -> doFind(true); true }
        findNext.setOnClickListener { doFind(true) }
        findPrev.setOnClickListener { doFind(false) }
        findClose.setOnClickListener { hideFind() }
    }

    private fun refreshUi() {
        val t = current ?: return
        if (!urlBar.hasFocus()) {
            urlBar.setText(t.url.removePrefix("https://").removePrefix("http://").removeSuffix("/").let {
                if (it == "about:blank") "" else it
            })
        }
        siteInfo.text = when {
            t.isPrivate -> "🕶"
            t.url.startsWith("https://") -> "🔒"
            t.url.startsWith("http://") -> "⚠"
            else -> "ⓘ"
        }
        btnReload.text = if (t.loading) "✕" else "⟳"
        btnBack.alpha = if (t.canBack) 1f else 0.35f
        btnForward.alpha = if (t.canForward) 1f else 0.35f
        progress.visibility = if (t.loading) View.VISIBLE else View.INVISIBLE
        progress.progress = t.progress
        btnTabs.text = tabs.size.toString()
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun showKeyboard(v: View) {
        v.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    // ============================================================
    // preferências -> Gecko
    // ============================================================
    private fun applyPrefs() {
        val s = rt.settings
        s.setPreferredColorScheme(
            when (prefs.getString("page_theme", "system")) {
                "dark" -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
                "light" -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                else -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
            }
        )
        s.setAllowInsecureConnections(
            if (prefs.getBoolean("https_only", true)) GeckoRuntimeSettings.HTTPS_ONLY
            else GeckoRuntimeSettings.ALLOW_ALL
        )
        s.contentBlocking.setEnhancedTrackingProtectionLevel(
            if (prefs.getBoolean("strict_tp", false)) ContentBlocking.EtpLevel.STRICT
            else ContentBlocking.EtpLevel.DEFAULT
        )
        val ts = prefs.getString("text_size", "0")?.toFloatOrNull() ?: 0f
        if (ts <= 0f) {
            s.setAutomaticFontSizeAdjustment(true)
        } else {
            s.setAutomaticFontSizeAdjustment(false)
            s.setFontSizeFactor(ts)
        }
        val allowPrivate = prefs.getBoolean("ext_private", true)
        builtinExtensions.values.forEach {
            try { rt.webExtensionController.setAllowedInPrivateBrowsing(it, allowPrivate) } catch (_: Exception) {}
        }
        applyLightMode()
    }

    /** Modo leve: só uBlock Origin e "I still don't care about cookies" ficam ligados. */
    private fun applyLightMode() {
        val light = prefs.getBoolean("light_mode", false)
        for ((dir, ext) in builtinExtensions) {
            val want = !light || dir in essentialExtensions
            if (extEnabled[dir] == want) continue
            try {
                if (want) rt.webExtensionController.enable(ext, WebExtensionController.EnableSource.USER)
                else rt.webExtensionController.disable(ext, WebExtensionController.EnableSource.USER)
                extEnabled[dir] = want
            } catch (_: Exception) {
            }
        }
    }

    // ============================================================
    // extensões embutidas (uBlock Origin etc.)
    // ============================================================
    private fun installExtensions() {
        val dirs = assets.list("extensions") ?: return
        for (d in dirs) {
            try {
                val manifest = JSONObject(assets.open("extensions/$d/manifest.json").bufferedReader().readText())
                val gecko1 = manifest.optJSONObject("browser_specific_settings")?.optJSONObject("gecko")
                val gecko2 = manifest.optJSONObject("applications")?.optJSONObject("gecko")
                val id = (gecko1 ?: gecko2)?.optString("id").orEmpty()
                if (id.isBlank()) continue
                rt.webExtensionController
                    .ensureBuiltIn("resource://android/assets/extensions/$d/", id)
                    .accept { ext ->
                        if (ext != null) {
                            builtinExtensions[d] = ext
                            try {
                                rt.webExtensionController.setAllowedInPrivateBrowsing(
                                    ext, prefs.getBoolean("ext_private", true)
                                )
                            } catch (_: Exception) {}
                            applyLightMode()
                        }
                    }
            } catch (_: Exception) {
            }
        }
    }

    private fun showExtensions() {
        rt.webExtensionController.list().accept { list ->
            val exts = list ?: emptyList<WebExtension>()
            if (exts.isEmpty()) {
                toast("Nenhuma extensão instalada")
                return@accept
            }
            val names = exts.map { (it.metaData?.name ?: it.id) + "  v" + (it.metaData?.version ?: "") }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Extensões (toque para abrir as opções)")
                .setItems(names) { _, i ->
                    val url = exts[i].metaData?.optionsPageUrl
                    if (url != null) createTab(url) else toast("Esta extensão não tem página de opções")
                }
                .setPositiveButton("Fechar", null)
                .show()
        }
    }

    // ============================================================
    // abas
    // ============================================================
    private fun home(): String = prefs.getString("homepage", "https://duckduckgo.com") ?: "https://duckduckgo.com"

    private fun createTab(
        uri: String?,
        private: Boolean = false,
        select: Boolean = true,
        lazy: Boolean = false,
        parent: Tab? = null,
        geckoOpens: Boolean = false
    ): Tab {
        val desktop = prefs.getBoolean("desktop_default", false)
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(private)
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .build()
        val session = GeckoSession(settings)
        val tab = Tab(session, private)
        tab.desktop = desktop
        tab.parent = parent
        tab.geckoOpens = geckoOpens
        tab.url = uri ?: ""
        wire(tab)
        tabs.add(tab)
        if (!geckoOpens) {
            if (lazy) {
                tab.pendingUrl = uri
            } else {
                session.open(rt)
                if (uri != null) session.loadUri(uri)
            }
        }
        if (select) selectTab(tab)
        refreshUi()
        return tab
    }

    private fun ensureOpen(tab: Tab) {
        if (!tab.session.isOpen && !tab.geckoOpens) {
            tab.session.open(rt)
            tab.pendingUrl?.let {
                tab.session.loadUri(it)
                tab.pendingUrl = null
            }
            tab.lastActive = System.currentTimeMillis()
        }
    }

    private fun selectTab(tab: Tab) {
        val old = current
        if (old != null && old !== tab) {
            old.lastActive = System.currentTimeMillis()
            try {
                old.session.setActive(false)
                rt.webExtensionController.setTabActive(old.session, false)
            } catch (_: Exception) {}
        }
        current = tab
        ensureOpen(tab)
        try {
            gecko.setSession(tab.session)
        } catch (e: Exception) {
            // sessão criada por window.open ainda não foi aberta pelo Gecko: tenta de novo
            if (tab.retries++ < 20) {
                handler.postDelayed({ if (current === tab) selectTab(tab) }, 60)
            } else {
                tab.geckoOpens = false
                ensureOpen(tab)
                gecko.setSession(tab.session)
            }
            return
        }
        try {
            tab.session.setActive(true)
            rt.webExtensionController.setTabActive(tab.session, true)
        } catch (_: Exception) {}
        if (tab.isPrivate) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        urlBar.clearFocus()
        refreshUi()
    }

    private fun closeTab(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        tabs.removeAt(idx)
        if (tab === current) {
            val next = tab.parent?.takeIf { tabs.contains(it) } ?: tabs.getOrNull(minOf(idx, tabs.size - 1))
            if (next != null) {
                selectTab(next)
            } else {
                gecko.releaseSession()
                current = null
                createTab(home())
            }
        }
        try { tab.session.setActive(false) } catch (_: Exception) {}
        try { tab.session.close() } catch (_: Exception) {}
        refreshUi()
    }

    private fun recover(tab: Tab) {
        val u = tab.url
        try {
            tab.session.close()
            tab.session.open(rt)
            if (u.isNotBlank()) tab.session.loadUri(u)
            if (tab === current) gecko.setSession(tab.session)
        } catch (_: Exception) {}
    }

    private fun loadInCurrent(url: String) {
        val t = current ?: return createTabAndIgnore(url)
        t.pendingUrl = null
        ensureOpen(t)
        t.session.loadUri(url)
    }

    private fun createTabAndIgnore(url: String) {
        createTab(url)
    }

    private fun resolve(input: String): String {
        val t = input.trim()
        if (t.isEmpty()) return home()
        val known = listOf("http://", "https://", "about:", "file://", "data:", "moz-extension://", "view-source:", "blob:")
        if (known.any { t.startsWith(it, ignoreCase = true) }) return t
        val looksLikeHost = !t.contains(' ') && (t.contains('.') || t.startsWith("localhost")) && !t.endsWith(".")
        if (looksLikeHost) {
            val local = t.startsWith("localhost") || Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$").matches(t)
            return (if (local) "http://" else "https://") + t
        }
        return Store.searchUrl(prefs.getString("search_engine", "duckduckgo") ?: "duckduckgo", t)
    }

    // ============================================================
    // delegates do Gecko
    // ============================================================
    private fun wire(tab: Tab) {
        val s = tab.session

        s.setNavigationDelegate(object : NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                tab.url = url ?: ""
                if (tab === current) refreshUi()
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tab.canBack = canGoBack
                if (tab === current) refreshUi()
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tab.canForward = canGoForward
                if (tab === current) refreshUi()
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                val scheme = request.uri.substringBefore(':', "").lowercase()
                val internal = setOf(
                    "http", "https", "about", "file", "data", "blob", "moz-extension",
                    "resource", "view-source", "javascript", "ws", "wss", "ftp"
                )
                if (scheme in internal) return null
                openExternal(request.uri)
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val t = createTab(null, tab.isPrivate, select = false, parent = tab, geckoOpens = true)
                handler.post { selectTab(t) }
                return GeckoResult.fromValue(t.session)
            }
        })

        s.setProgressDelegate(object : ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true
                tab.progress = 5
                tab.url = url
                if (tab === current) refreshUi()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 100
                if (success && !tab.isPrivate && tab.url.startsWith("http")) {
                    store.addHistory(tab.url, tab.title)
                }
                if (tab === current) refreshUi()
            }

            override fun onProgressChange(session: GeckoSession, p: Int) {
                tab.progress = p
                if (tab === current) refreshUi()
            }

            override fun onSecurityChange(session: GeckoSession, securityInfo: ProgressDelegate.SecurityInformation) {
                tab.secure = securityInfo.isSecure
                if (tab === current) refreshUi()
            }
        })

        s.setContentDelegate(object : ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                tab.title = title ?: ""
                if (!tab.isPrivate && !tab.loading && tab.url.startsWith("http")) {
                    store.addHistory(tab.url, tab.title)
                }
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                if (tab === current) setFullscreen(fullScreen)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val cd = response.headers.entries.firstOrNull { it.key.equals("content-disposition", true) }?.value
                val mime = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value
                download(response.uri, cd, mime)
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: ContentDelegate.ContextElement
            ) {
                showContextMenu(tab, element)
            }

            override fun onCloseRequest(session: GeckoSession) {
                closeTab(tab)
            }

            override fun onCrash(session: GeckoSession) {
                recover(tab)
            }

            override fun onKill(session: GeckoSession) {
                recover(tab)
            }
        })

        s.setMediaSessionDelegate(object : MediaSession.Delegate {
            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) { tab.playing = true }
            override fun onPause(session: GeckoSession, mediaSession: MediaSession) { tab.playing = false }
            override fun onStop(session: GeckoSession, mediaSession: MediaSession) { tab.playing = false }
        })

        s.setPromptDelegate(promptDelegate)
        s.setPermissionDelegate(permissionDelegate)
    }

    private fun hostOf(url: String): String = Uri.parse(url).host ?: url

    private fun openExternal(uri: String) {
        try {
            val intent = if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            startActivity(intent)
        } catch (e: Exception) {
            val fb = Regex("S\\.browser_fallback_url=([^;]+)").find(uri)?.groupValues?.get(1)
            if (fb != null) current?.session?.loadUri(Uri.decode(fb)) else toast("Nenhum app para abrir este link")
        }
    }

    // ---------- menu de contexto (segurar link/imagem) ----------
    private fun showContextMenu(tab: Tab, element: ContentDelegate.ContextElement) {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        fun add(label: String, action: () -> Unit) {
            labels.add(label)
            actions.add(action)
        }
        val link = element.linkUri
        val src = element.srcUri
        if (link != null) {
            add("Abrir em nova aba") { createTab(link, tab.isPrivate, parent = tab) }
            add("Abrir em aba privada") { createTab(link, true) }
            add("Copiar link") { copy(link) }
            add("Compartilhar link") { share(link) }
        }
        if (src != null) {
            when (element.type) {
                ContentDelegate.ContextElement.TYPE_IMAGE -> {
                    add("Baixar imagem") { download(src, null, null) }
                    add("Abrir imagem em nova aba") { createTab(src, tab.isPrivate, parent = tab) }
                    add("Copiar endereço da imagem") { copy(src) }
                }
                ContentDelegate.ContextElement.TYPE_VIDEO, ContentDelegate.ContextElement.TYPE_AUDIO -> {
                    add("Baixar mídia") { download(src, null, null) }
                    add("Copiar endereço da mídia") { copy(src) }
                }
            }
        }
        if (labels.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(link ?: src)
            .setItems(labels.toTypedArray()) { _, i -> actions[i]() }
            .show()
    }

    private fun copy(text: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("url", text))
        toast("Copiado")
    }

    private fun share(text: String) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(i, "Compartilhar"))
    }

    // ---------- downloads ----------
    private fun download(url: String, contentDisposition: String?, mime: String?) {
        if (Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 78)
            toast("Permita o acesso ao armazenamento e tente de novo")
            return
        }
        try {
            val name = URLUtil.guessFileName(url, contentDisposition, mime)
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            if (!mime.isNullOrBlank()) req.setMimeType(mime.substringBefore(';'))
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("Baixando $name")
        } catch (e: Exception) {
            toast("Não foi possível baixar este arquivo")
        }
    }

    // ---------- tela cheia ----------
    private fun setFullscreen(fs: Boolean) {
        fullscreen = fs
        val vis = if (fs) View.GONE else View.VISIBLE
        toolbar.visibility = vis
        bottomBar.visibility = vis
        val c = WindowInsetsControllerCompat(window, window.decorView)
        if (fs) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // ============================================================
    // prompts (alert, confirm, select, upload...)
    // ============================================================
    private val promptDelegate = object : PromptDelegate {
        override fun onAlertPrompt(
            session: GeckoSession,
            prompt: PromptDelegate.AlertPrompt
        ): GeckoResult<PromptDelegate.PromptResponse>? {
            val res = GeckoResult<PromptDelegate.PromptResponse>()
            AlertDialog.Builder(this@MainActivity)
                .setTitle(prompt.title ?: hostOf(current?.url ?: ""))
                .setMessage(prompt.message)
                .setPositiveButton("OK") { _, _ -> res.complete(prompt.dismiss()) }
                .setOnCancelListener { res.complete(prompt.dismiss()) }
                .show()
            return res
        }

        override fun onButtonPrompt(
            session: GeckoSession,
            prompt: PromptDelegate.ButtonPrompt
        ): GeckoResult<PromptDelegate.PromptResponse>? {
            val res = GeckoResult<PromptDelegate.PromptResponse>()
            AlertDialog.Builder(this@MainActivity)
                .setTitle(prompt.title ?: hostOf(current?.url ?: ""))
                .setMessage(prompt.message)
                .setPositiveButton("OK") { _, _ ->
                    res.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE))
                }
                .setNegativeButton("Cancelar") { _, _ ->
                    res.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE))
                }
                .setOnCancelListener { res.complete(prompt.dismiss()) }
                .show()
            return res
        }

        override fun onTextPrompt(
            session: GeckoSession,
            prompt: PromptDelegate.TextPrompt
        ): GeckoResult<PromptDelegate.PromptResponse>? {
            val res = GeckoResult<PromptDelegate.PromptResponse>()
            val input = EditText(this@MainActivity).apply {
                setText(prompt.defaultValue ?: "")
                setSingleLine()
            }
            val box = LinearLayout(this@MainActivity).apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle(prompt.title ?: hostOf(current?.url ?: ""))
                .setMessage(prompt.message)
                .setView(box)
                .setPositiveButton("OK") { _, _ -> res.complete(prompt.confirm(input.text.toString())) }
                .setNegativeButton("Cancelar") { _, _ -> res.complete(prompt.dismiss()) }
                .setOnCancelListener { res.complete(prompt.dismiss()) }
                .show()
            return res
        }

        override fun onChoicePrompt(
            session: GeckoSession,
            prompt: PromptDelegate.ChoicePrompt
        ): GeckoResult<PromptDelegate.PromptResponse>? {
            val res = GeckoResult<PromptDelegate.PromptResponse>()
            val flat = mutableListOf<PromptDelegate.ChoicePrompt.Choice>()
            fun collect(cs: Array<PromptDelegate.ChoicePrompt.Choice>?) {
                if (cs == null) return
                for (c in cs) {
                    val sub = c.items
                    if (sub != null && sub.isNotEmpty()) collect(sub)
                    else if (!c.separator) flat.add(c)
                }
            }
            collect(prompt.choices)
            val labels = flat.map { it.label ?: "" }.toTypedArray()
            val b = AlertDialog.Builder(this@MainActivity).setTitle(prompt.title ?: "")
            if (prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                val checked = BooleanArray(flat.size) { flat[it].selected }
                b.setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
                    .setPositiveButton("OK") { _, _ ->
                        val ids = flat.filterIndexed { i, _ -> checked[i] }.map { it.id }.toTypedArray()
                        res.complete(prompt.confirm(ids))
                    }
            } else {
                b.setItems(labels) { _, i -> res.complete(prompt.confirm(flat[i].id)) }
            }
            b.setOnCancelListener { res.complete(prompt.dismiss()) }.show()
            return res
        }

        override fun onFilePrompt(
            session: GeckoSession,
            prompt: PromptDelegate.FilePrompt
        ): GeckoResult<PromptDelegate.PromptResponse>? {
            val res = GeckoResult<PromptDelegate.PromptResponse>()
            pendingFile = Pair(prompt, res)
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                val mimes = prompt.mimeTypes?.filter { it.contains('/') }?.toTypedArray()
                if (mimes != null && mimes.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, mimes)
                if (prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            try {
                filePicker.launch(i)
            } catch (e: Exception) {
                pendingFile = null
                res.complete(prompt.dismiss())
            }
            return res
        }

        override fun onRepostConfirmPrompt(
            session: GeckoSession,
            prompt: PromptDelegate.RepostConfirmPrompt
        ): GeckoResult<PromptDelegate.PromptResponse>? {
            val res = GeckoResult<PromptDelegate.PromptResponse>()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Reenviar formulário?")
                .setMessage("Atualizar esta página vai reenviar os dados do formulário.")
                .setPositiveButton("Reenviar") { _, _ -> res.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
                .setNegativeButton("Cancelar") { _, _ -> res.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .setOnCancelListener { res.complete(prompt.dismiss()) }
                .show()
            return res
        }
    }

    // ============================================================
    // permissões (localização, câmera, microfone...)
    // ============================================================
    private val permissionDelegate = object : PermissionDelegate {
        override fun onAndroidPermissionsRequest(
            session: GeckoSession,
            permissions: Array<out String>?,
            callback: PermissionDelegate.Callback
        ) {
            val needed = permissions?.filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
            } ?: emptyList()
            if (needed.isEmpty()) {
                callback.grant()
                return
            }
            pendingAndroidPerm = callback
            ActivityCompat.requestPermissions(this@MainActivity, needed.toTypedArray(), 77)
        }

        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: PermissionDelegate.ContentPermission
        ): GeckoResult<Int>? {
            return when (perm.permission) {
                PermissionDelegate.PERMISSION_GEOLOCATION -> ask(perm, "saber sua localização")
                PermissionDelegate.PERMISSION_STORAGE_ACCESS -> ask(perm, "usar cookies de outro site")
                PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION,
                PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                PermissionDelegate.PERMISSION_TRACKING ->
                    GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_DENY)
                else -> GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_ALLOW)
            }
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<out PermissionDelegate.MediaSource>?,
            audio: Array<out PermissionDelegate.MediaSource>?,
            callback: PermissionDelegate.MediaCallback
        ) {
            val what = when {
                video != null && audio != null -> "usar a câmera e o microfone"
                video != null -> "usar a câmera"
                else -> "usar o microfone"
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle(hostOf(uri))
                .setMessage("Este site quer $what.")
                .setPositiveButton("Permitir") { _, _ -> callback.grant(video?.firstOrNull(), audio?.firstOrNull()) }
                .setNegativeButton("Bloquear") { _, _ -> callback.reject() }
                .setOnCancelListener { callback.reject() }
                .show()
        }

        private fun ask(perm: PermissionDelegate.ContentPermission, what: String): GeckoResult<Int> {
            val res = GeckoResult<Int>()
            AlertDialog.Builder(this@MainActivity)
                .setTitle(hostOf(perm.uri))
                .setMessage("Este site quer $what.")
                .setPositiveButton("Permitir") { _, _ -> res.complete(PermissionDelegate.ContentPermission.VALUE_ALLOW) }
                .setNegativeButton("Bloquear") { _, _ -> res.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }
                .setOnCancelListener { res.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }
                .show()
            return res
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 77) {
            val cb = pendingAndroidPerm
            pendingAndroidPerm = null
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) cb?.grant()
            else cb?.reject()
        }
    }

    // ============================================================
    // menu, abas, favoritos, histórico, localizar
    // ============================================================
    private fun showMenu() {
        val t = current ?: return
        val popup = PopupMenu(this, btnMenu)
        val m = popup.menu
        m.add(Menu.NONE, 1, Menu.NONE, "Nova aba")
        m.add(Menu.NONE, 2, Menu.NONE, "Nova aba privada")
        m.add(Menu.NONE, 3, Menu.NONE, if (store.isBookmarked(t.url)) "★ Remover dos favoritos" else "☆ Adicionar aos favoritos")
        m.add(Menu.NONE, 4, Menu.NONE, "Favoritos")
        m.add(Menu.NONE, 5, Menu.NONE, "Histórico")
        m.add(Menu.NONE, 6, Menu.NONE, "Downloads")
        m.add(Menu.NONE, 7, Menu.NONE, "Extensões (uBlock etc.)")
        m.add(Menu.NONE, 8, Menu.NONE, "Compartilhar")
        m.add(Menu.NONE, 9, Menu.NONE, "Copiar link")
        m.add(Menu.NONE, 10, Menu.NONE, "Localizar na página")
        m.add(Menu.NONE, 11, Menu.NONE, "Modo desktop").apply {
            isCheckable = true
            isChecked = t.desktop
        }
        m.add(Menu.NONE, 12, Menu.NONE, "Ver código-fonte")
        m.add(Menu.NONE, 13, Menu.NONE, "Fechar abas privadas")
        m.add(Menu.NONE, 14, Menu.NONE, "Configurações")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> createTab(home())
                2 -> createTab(home(), private = true)
                3 -> {
                    if (t.url.startsWith("http")) {
                        val added = store.toggleBookmark(t.url, t.title)
                        toast(if (added) "Adicionado aos favoritos" else "Removido dos favoritos")
                    } else toast("Não dá para favoritar esta página")
                }
                4 -> showEntries("Favoritos", store.bookmarks, { store.removeBookmark(it) }, null)
                5 -> showEntries("Histórico", store.history, { store.removeHistory(it) }, { store.clearHistory() })
                6 -> try {
                    startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                } catch (_: Exception) {
                    toast("Abra o app Arquivos / Downloads")
                }
                7 -> showExtensions()
                8 -> share(t.url)
                9 -> copy(t.url)
                10 -> showFind()
                11 -> toggleDesktop(t)
                12 -> if (t.url.startsWith("http")) createTab("view-source:" + t.url, t.isPrivate, parent = t)
                13 -> tabs.filter { it.isPrivate }.forEach { closeTab(it) }
                14 -> startActivity(Intent(this, SettingsActivity::class.java))
            }
            true
        }
        popup.show()
    }

    private fun toggleDesktop(t: Tab) {
        t.desktop = !t.desktop
        t.session.settings.setUserAgentMode(
            if (t.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        )
        t.session.settings.setViewportMode(
            if (t.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        )
        t.session.reload()
    }

    private fun label(text: String, size: Float, bold: Boolean = false, alpha: Float = 1f): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            this.alpha = alpha
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    private fun showTabs() {
        val lv = ListView(this)
        lateinit var dialog: AlertDialog
        val adapter = object : BaseAdapter() {
            override fun getCount() = tabs.size
            override fun getItem(position: Int) = tabs[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tab = tabs[position]
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(8), dp(4), dp(8))
                }
                val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                val title = (if (tab.isPrivate) "🕶 " else "") + tab.title.ifBlank { tab.url.ifBlank { "Nova aba" } }
                col.addView(label(title, 16f, bold = tab === current))
                col.addView(label(tab.url, 12f, alpha = 0.6f))
                row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val close = label("✕", 18f).apply {
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    setOnClickListener {
                        closeTab(tab)
                        notifyDataSetChanged()
                    }
                }
                row.addView(close)
                return row
            }
        }
        lv.adapter = adapter
        dialog = AlertDialog.Builder(this)
            .setTitle("Abas")
            .setView(lv)
            .setPositiveButton("Nova aba") { _, _ -> createTab(home()) }
            .setNeutralButton("Privada") { _, _ -> createTab(home(), private = true) }
            .setNegativeButton("Fechar", null)
            .create()
        lv.setOnItemClickListener { _, _, i, _ ->
            selectTab(tabs[i])
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showEntries(
        title: String,
        list: MutableList<Entry>,
        remove: (Entry) -> Unit,
        clear: (() -> Unit)?
    ) {
        if (list.isEmpty()) {
            toast("$title: vazio")
            return
        }
        val lv = ListView(this)
        val adapter = object : BaseAdapter() {
            override fun getCount() = list.size
            override fun getItem(position: Int) = list[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val e = list[position]
                val col = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                }
                col.addView(label(e.title.ifBlank { e.url }, 16f))
                col.addView(label(e.url, 12f, alpha = 0.6f))
                return col
            }
        }
        lv.adapter = adapter
        val b = AlertDialog.Builder(this).setTitle(title).setView(lv).setNegativeButton("Fechar", null)
        if (clear != null) {
            b.setNeutralButton("Limpar") { _, _ ->
                clear()
                toast("$title limpo")
            }
        }
        val d = b.create()
        lv.setOnItemClickListener { _, _, i, _ ->
            loadInCurrent(list[i].url)
            d.dismiss()
        }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            val e = list[i]
            AlertDialog.Builder(this)
                .setMessage("Remover \"${e.title.ifBlank { e.url }}\"?")
                .setPositiveButton("Remover") { _, _ ->
                    remove(e)
                    adapter.notifyDataSetChanged()
                }
                .setNegativeButton("Cancelar", null)
                .show()
            true
        }
        d.show()
    }

    private fun showFind() {
        findBar.visibility = View.VISIBLE
        showKeyboard(findInput)
    }

    private fun hideFind() {
        findBar.visibility = View.GONE
        findInput.setText("")
        hideKeyboard()
        try { current?.session?.finder?.clear() } catch (_: Exception) {}
    }

    private fun doFind(forward: Boolean) {
        val t = current ?: return
        val q = findInput.text.toString()
        if (q.isEmpty()) {
            try { t.session.finder.clear() } catch (_: Exception) {}
            return
        }
        // flag 1 = FINDER_FIND_BACKWARDS
        t.session.finder.find(q, if (forward) 0 else 1)
    }
}
