package com.example.mira

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

// Scan: take a photo, read its text offline (Bengali, Hindi, English), keep it as a note
private fun MainActivity.scanFile() = File(cacheDir, "scan.jpg")

fun MainActivity.startScan() {
    val f = scanFile()
    val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
    val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    if (i.resolveActivity(packageManager) == null) return say(t("कैमरा नहीं मिला", "कैमरा नहीं मिला", "No camera app found"))
    startActivityForResult(i, 5)
}

fun MainActivity.scanDone() {
    val f = scanFile()
    if (!f.exists() || f.length() == 0L) return say(t("फ़ोटो नहीं मिली", "फ़ोटो नहीं मिली", "No photo taken"))
    status.text = t("पढ़ रही हूँ…", "पढ़ रही हूँ…", "Reading…")
    Thread {
        val text = runCatching { extract(f) }.getOrDefault("").trim()
        runOnUiThread {
            if (text.isBlank()) say(t("लिखा हुआ नहीं मिला", "लिखा हुआ नहीं मिला", "No text found"))
            else { noteAdd(text); status.text = text.take(300) }
        }
    }.start()
}
