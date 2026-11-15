package com.lu.livealert

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.*

object Cfg {
    fun p(c: Context): SharedPreferences = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    fun start(c: Context) { c.startForegroundService(Intent(c, MonitorService::class.java)) }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (Cfg.p(c).getBoolean("enabled", false)) Cfg.start(c) }
}

object Alerter {
    private var mp: MediaPlayer? = null
    private var vb: Vibrator? = null
    private val h = Handler(Looper.getMainLooper())
    private val stopper = Runnable { stop() }

    fun fire(c: Context, title: String, url: String) = h.post {
        val ctx = c.applicationContext
        val p = Cfg.p(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("alert", "Alertas de live", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false)
        })
        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val silence = PendingIntent.getService(ctx, 1, Intent(ctx, MonitorService::class.java).setAction("SILENCE"), fl)
        val open = PendingIntent.getActivity(ctx, 2, Intent(Intent.ACTION_VIEW, Uri.parse(url)), fl)
        @Suppress("DEPRECATION")
        val n = Notification.Builder(ctx, "alert")
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title).setContentText("Toque para abrir")
            .setContentIntent(open).setDeleteIntent(silence).setAutoCancel(true)
            .addAction(0, "Parar", silence).build()
        nm.notify(url.hashCode(), n)

        stop()
        val s = p.getString("sound", "").orEmpty()
        val uri = if (s.isEmpty()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) else Uri.parse(s)
        try {
            val v = (p.getString("volume", "100")?.toIntOrNull() ?: 100).coerceIn(0, 100) / 100f
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(if (p.getBoolean("alarm", true)) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(ctx, uri)
                isLooping = p.getBoolean("loop", true)
                setVolume(v, v)
                setOnCompletionListener { stop() }
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
        } catch (_: Exception) {}
        if (p.getBoolean("vib_on", true)) {
            val pat = p.getString("pattern", "").orEmpty().split(",").mapNotNull { it.trim().toLongOrNull() }.toLongArray()
            if (pat.isNotEmpty()) {
                val vm = ctx.getSystemService(VibratorManager::class.java)
                vb = if (vm != null) vm.defaultVibrator else null
                vb?.vibrate(VibrationEffect.createWaveform(pat, if (p.getBoolean("vib_rep", false)) 0 else -1))
            }
        }
        val d = p.getString("duration", "20")?.toIntOrNull() ?: 20
        if (d > 0) h.postDelayed(stopper, d * 1000L)
    }

    fun stop() {
        h.removeCallbacks(stopper)
        try { mp?.stop() } catch (_: Exception) {}
        mp?.release(); mp = null
        vb?.cancel(); vb = null
    }
}
