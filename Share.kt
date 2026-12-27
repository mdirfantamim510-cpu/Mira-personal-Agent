package com.example.mira

import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import java.io.File

// Send a phone video to any app that accepts shared video (the Android share sheet)
fun MainActivity.shareVideo(name: String) {
    val found = mutableListOf<Uri>()
    runCatching {
        contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Video.Media._ID), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"), null)?.use {
            while (it.moveToNext()) found.add(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, it.getLong(0)))
        }
    }
    if (found.isEmpty()) return say(t("इस नाम का वीडियो नहीं मिला", "इस नाम का वीडियो नहीं मिला", "No video with that name"))
    val send = Intent(Intent.ACTION_SEND).setType("video/*")
        .putExtra(Intent.EXTRA_STREAM, found.first())
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { startActivity(Intent.createChooser(send, t("शेयर करें", "शेयर करें", "Share"))) }
        .onFailure { say(t("शेयर नहीं खुल पाया", "शेयर नहीं खुल पाया", "Could not open share")) }
}

// Media shared INTO Mira from another app is copied into the "शेयर किया" folder and read like a file
fun MainActivity.receiveShared(i: Intent) {
    val uri = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
    noteProject = "शेयर किया"
    File(filesDir, "projects/शेयर किया").mkdirs()
    importNote(uri)
}
