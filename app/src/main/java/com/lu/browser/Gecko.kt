package com.lu.browser

import android.content.Context
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession

/** Runtime do GeckoView: criado uma única vez, só no processo principal. */
object Gecko {
    private var rt: GeckoRuntime? = null

    fun runtime(ctx: Context): GeckoRuntime {
        rt?.let { return it }
        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .aboutConfigEnabled(true)
            .consoleOutput(false)
            .remoteDebuggingEnabled(false)
            .build()
        val created = GeckoRuntime.create(ctx.applicationContext, settings)
        rt = created
        return created
    }
}

class Tab(val session: GeckoSession, val isPrivate: Boolean) {
    var url: String = ""
    var title: String = ""
    var progress: Int = 0
    var loading: Boolean = false
    var canBack: Boolean = false
    var canForward: Boolean = false
    var secure: Boolean = false
    var desktop: Boolean = false
    var pendingUrl: String? = null   // aba restaurada que ainda não foi aberta
    var geckoOpens: Boolean = false  // sessão criada por window.open: o próprio Gecko abre
    var parent: Tab? = null
    var retries: Int = 0
    var lastActive: Long = System.currentTimeMillis()
    var playing: Boolean = false
}
