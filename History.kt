package com.example.mira

import android.app.AlertDialog
import org.json.JSONObject
import java.io.File
import java.util.UUID

// One id per chat. "New chat" makes a new id, so old and new chats are kept apart.
object Hist {
    var session: String = UUID.randomUUID().toString()
}

private fun MainActivity.historyFile() = File(filesDir, "history.jsonl")

fun MainActivity.saveTurn(user: String, mira: String) {
    if (user.isBlank() && mira.isBlank()) return
    val line = JSONObject()
        .put("t", System.currentTimeMillis())
        .put("s", Hist.session)
        .put("u", user)
        .put("m", mira)
    historyFile().appendText(line.toString() + "\n")
}

fun MainActivity.newChat() {
    Hist.session = UUID.randomUUID().toString()
    say(t("নতুন বাতচিত শুরু", "नई बातचीत शुरू", "New chat started"))
}

fun MainActivity.showHistory() {
    val items = historyFile().takeIf { it.exists() }?.readLines().orEmpty()
        .takeLast(40).mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
    if (items.isEmpty()) return say(t("ইতিহাস খালি", "इतिहास खाली है", "History is empty"))
    val text = items.joinToString("\n\n") { "आप: ${it.optString("u")}\nमीरा: ${it.optString("m")}" }
    AlertDialog.Builder(this)
        .setTitle(t("ইতিহাস", "इतिहास", "History"))
        .setMessage(text)
        .setPositiveButton("OK", null)
        .setNeutralButton(t("মুছুন", "मिटाएँ", "Clear")) { _, _ -> historyFile().delete() }
        .show()
}
