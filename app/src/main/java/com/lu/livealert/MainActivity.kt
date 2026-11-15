package com.lu.livealert

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.*

class MainActivity : Activity() {
    private lateinit var p: SharedPreferences
    private val et = HashMap<String, EditText>()
    private val cb = HashMap<String, CheckBox>()
    private lateinit var soundTv: TextView
    private lateinit var plat: Spinner
    private val plats = arrayOf("twitch", "kick")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = Cfg.p(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        fun label(t: String) = root.addView(TextView(this).apply { text = t; setPadding(0, 24, 0, 0) })
        fun field(k: String, l: String, d: String, num: Boolean = false) {
            label(l)
            val e = EditText(this).apply { setText(p.getString(k, d)); if (num) inputType = InputType.TYPE_CLASS_NUMBER }
            et[k] = e; root.addView(e)
        }
        fun check(k: String, l: String, d: Boolean) {
            val c = CheckBox(this).apply { text = l; isChecked = p.getBoolean(k, d) }
            cb[k] = c; root.addView(c)
        }
        fun btn(t: String, a: () -> Unit) = root.addView(Button(this).apply { text = t; setOnClickListener { a() } })

        label("Plataforma")
        plat = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, plats)
            setSelection(plats.indexOf(p.getString("platform", "twitch")).coerceAtLeast(0))
        }
        root.addView(plat)
        field("channels", "Canais (separados por vírgula)", "")
        field("tw_id", "Twitch Client ID", "")
        field("tw_secret", "Twitch Client Secret", "")
        field("interval", "Checar a cada (segundos, mín. 15)", "30", true)
        label("Som do alerta")
        soundTv = TextView(this); root.addView(soundTv); showSound()
        btn("Escolher música (arquivo de áudio)") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"
                addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, 1)
        }
        btn("Escolher toque do sistema") {
            startActivityForResult(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL), 2)
        }
        btn("Usar som padrão") { p.edit().remove("sound").apply(); showSound() }
        field("volume", "Volume (0-100)", "100", true)
        field("duration", "Duração do som em segundos (0 = até parar)", "20", true)
        check("loop", "Repetir som em loop", true)
        check("alarm", "Tocar no volume de alarme", true)
        check("vib_on", "Vibrar", true)
        field("pattern", "Padrão de vibração em ms (espera,vibra,espera,vibra...)", "0,500,200,500,200,500")
        check("vib_rep", "Repetir vibração até o som acabar / apertar Parar", false)
        btn("Testar alerta") { save(); Alerter.fire(this, "Teste de live", "https://twitch.tv") }
        btn("Ignorar otimização de bateria") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        btn("SALVAR E INICIAR monitoramento") {
            save(); p.edit().putBoolean("enabled", true).apply()
            stopService(Intent(this, MonitorService::class.java))
            Cfg.start(this)
            Toast.makeText(this, "Monitorando", Toast.LENGTH_SHORT).show()
        }
        btn("PARAR monitoramento") {
            p.edit().putBoolean("enabled", false).apply()
            stopService(Intent(this, MonitorService::class.java))
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun save() {
        val e = p.edit()
        et.forEach { (k, v) -> e.putString(k, v.text.toString().trim()) }
        cb.forEach { (k, v) -> e.putBoolean(k, v.isChecked) }
        e.putString("platform", plats[plat.selectedItemPosition])
        e.apply()
    }

    private fun showSound() {
        soundTv.text = p.getString("sound", null)?.let { Uri.parse(it).lastPathSegment } ?: "Padrão do sistema"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, res: Int, d: Intent?) {
        if (res != RESULT_OK || d == null) return
        val u: Uri? = if (r == 1) d.data?.also {
            try { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        } else @Suppress("DEPRECATION") d.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (u != null) { p.edit().putString("sound", u.toString()).apply(); showSound() }
    }
}
