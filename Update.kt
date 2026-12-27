package com.example.mira

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// Your GitHub repo, for example "yourname/Mira". Upload the new APK and version.json to its update/ folder.
const val UPDATE_REPO = "mdirfantamim510-cpu/Mira-personal-Agent"

// True if remote version (like v0.3) is newer than local (like 0.2)
private fun newer(remote: String, local: String): Boolean {
    fun parts(v: String) = v.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(remote)
    val b = parts(local)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

fun MainActivity.checkUpdate() {
    say(t("अपडेट जाँच रही हूँ", "अपडेट जाँच रही हूँ", "Checking for update"))
    Thread {
        // version.json in the repo: {"version": "0.4", "apk": "update/app-debug.apk"}
        val info = runCatching {
            val c = URL("https://raw.githubusercontent.com/$UPDATE_REPO/main/update/version.json").openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 15000
            JSONObject(c.inputStream.bufferedReader().readText())
        }.getOrNull()
        runOnUiThread {
            if (info == null) return@runOnUiThread say(t("इंटरनेट या रिपो की समस्या", "इंटरनेट या रिपो की समस्या", "Could not check. Internet or repo problem."))
            val remote = info.optString("version")
            val local = packageManager.getPackageInfo(packageName, 0).versionName ?: "0"
            if (!newer(remote, local)) return@runOnUiThread say(t("ऐप नया है", "ऐप नया है", "App is up to date"))
            val url = "https://raw.githubusercontent.com/$UPDATE_REPO/main/" + info.optString("apk")
            AlertDialog.Builder(this)
                .setTitle("v$remote")
                .setMessage(t("नया अपडेट है। अभी लगाएँ?", "नया अपडेट है। अभी लगाएँ?", "New update. Install now?"))
                .setPositiveButton("OK") { _, _ -> downloadAndInstall(url) }
                .setNegativeButton("✗", null).show()
        }
    }.start()
}

fun MainActivity.downloadAndInstall(url: String) {
    say(t("डाउनलोड हो रहा है", "डाउनलोड हो रहा है", "Downloading"))
    Thread {
        val file = File(cacheDir, "update.apk")
        val ok = runCatching {
            URL(url).openStream().use { i -> file.outputStream().use { i.copyTo(it) } }
        }.isSuccess
        runOnUiThread {
            if (!ok) return@runOnUiThread say(t("डाउनलोड नहीं हुआ", "डाउनलोड नहीं हुआ", "Download failed"))
            if (!packageManager.canRequestPackageInstalls()) {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                return@runOnUiThread say(t("इंस्टॉल की अनुमति दें, फिर दोबारा अपडेट करें", "इंस्टॉल की अनुमति दें, फिर दोबारा अपडेट करें", "Allow installs, then update again"))
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.start()
}
