package com.lu.browser

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Verifica a última Release do GitHub e baixa o APK novo. */
object Updater {
    fun check(activity: Activity, manual: Boolean) {
        val repo = BuildConfig.GITHUB_REPO
        if (repo.isBlank()) {
            if (manual) toast(activity, "Esta versão foi compilada fora do GitHub Actions")
            return
        }
        thread {
            try {
                val conn = URL("https://api.github.com/repos/$repo/releases/latest")
                    .openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val tag = json.getString("tag_name")
                val remote = tag.substringAfterLast('.').toIntOrNull() ?: 0
                var apkUrl: String? = null
                val assets = json.getJSONArray("assets")
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.getString("name").endsWith(".apk")) {
                        apkUrl = a.getString("browser_download_url")
                    }
                }
                activity.runOnUiThread {
                    if (remote > BuildConfig.VERSION_CODE && apkUrl != null) {
                        AlertDialog.Builder(activity)
                            .setTitle("Atualização disponível")
                            .setMessage("Nova versão: $tag")
                            .setPositiveButton("Baixar") { _, _ -> download(activity, apkUrl, tag) }
                            .setNegativeButton("Depois", null)
                            .show()
                    } else if (manual) {
                        toast(activity, "Você já está na versão mais recente")
                    }
                }
            } catch (e: Exception) {
                if (manual) activity.runOnUiThread { toast(activity, "Não foi possível verificar (repositório público?)") }
            }
        }
    }

    private fun download(ctx: Context, url: String, tag: String) {
        try {
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle("LuBrowser $tag")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "LuBrowser-$tag.apk")
            (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast(ctx, "Baixando… toque na notificação para instalar")
        } catch (e: Exception) {
            toast(ctx, "Falha ao baixar a atualização")
        }
    }

    private fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}
