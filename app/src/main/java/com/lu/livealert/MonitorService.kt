package com.lu.livealert

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MonitorService : Service() {
    companion object { @Volatile var running = false }
    private var th: Thread? = null
    private var wl: PowerManager.WakeLock? = null
    private var token: String? = null
    private var tokenExp = 0L
    private val live = HashMap<String, Boolean>()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "SILENCE") {
            Alerter.stop()
            if (!running) { stopSelf(); return START_NOT_STICKY }
            return START_STICKY
        }
        if (running) return START_STICKY
        running = true
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("monitor", "Monitoramento", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "monitor")
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("Monitorando lives").setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "livealert:poll").apply { acquire() }
        th = Thread { poll() }.also { it.start() }
        return START_STICKY
    }

    private fun poll() {
        while (running) {
            val p = Cfg.p(this)
            val plat = p.getString("platform", "twitch")
            val base = if (plat == "kick") "https://kick.com/" else "https://twitch.tv/"
            for (ch in p.getString("channels", "")!!.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }) {
                try {
                    val on = if (plat == "kick") kick(ch) else twitch(p, ch)
                    if (on && live[ch] == false) Alerter.fire(this, "$ch está ao vivo!", base + ch)
                    live[ch] = on
                } catch (e: Exception) { token = null }
            }
            val s = (p.getString("interval", "30")?.toIntOrNull() ?: 30).coerceAtLeast(15)
            try { Thread.sleep(s * 1000L) } catch (_: InterruptedException) { return }
        }
    }

    private fun twitch(p: SharedPreferences, ch: String): Boolean {
        val id = p.getString("tw_id", "")!!
        val sec = p.getString("tw_secret", "")!!
        if (token == null || System.currentTimeMillis() > tokenExp) {
            val j = JSONObject(http("POST", "https://id.twitch.tv/oauth2/token",
                "client_id=$id&client_secret=$sec&grant_type=client_credentials"))
            token = j.getString("access_token")
            tokenExp = System.currentTimeMillis() + (j.getLong("expires_in") - 300) * 1000
        }
        val r = JSONObject(http("GET", "https://api.twitch.tv/helix/streams?user_login=$ch", null,
            mapOf("Client-Id" to id, "Authorization" to "Bearer $token")))
        return r.getJSONArray("data").length() > 0
    }

    private fun kick(ch: String): Boolean =
        !JSONObject(http("GET", "https://kick.com/api/v2/channels/$ch", null,
            mapOf("User-Agent" to "Mozilla/5.0", "Accept" to "application/json"))).isNull("livestream")

    private fun http(m: String, url: String, body: String?, hdr: Map<String, String> = emptyMap()): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = m; c.connectTimeout = 10000; c.readTimeout = 10000
        hdr.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val t = (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
        if (code >= 400) throw Exception("HTTP $code")
        return t
    }

    override fun onDestroy() {
        running = false; th?.interrupt(); wl?.release(); Alerter.stop()
        super.onDestroy()
    }
}
