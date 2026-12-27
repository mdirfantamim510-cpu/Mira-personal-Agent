package com.example.mira

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Automatic switching: if one key is out of quota (or fails), the next one answers.
// A provider that ran out is skipped for one hour, then tried again.
private const val COOL_MS = 60 * 60 * 1000L

private fun MainActivity.cool() = getSharedPreferences("cool", 0)
private fun MainActivity.isCooling(id: String) = System.currentTimeMillis() < cool().getLong(id, 0L)
private fun MainActivity.markCooling(id: String) = cool().edit().putLong(id, System.currentTimeMillis() + COOL_MS).apply()

// One OpenAI-style call. Returns the HTTP code and the text (or the error).
private fun callChat(p: Provider, key: String, model: String, question: String): Pair<Int, String> = runCatching {
    val c = URL(p.url).openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 45000
    c.doOutput = true
    c.setRequestProperty("Authorization", "Bearer $key")
    c.setRequestProperty("Content-Type", "application/json")
    val body = JSONObject().put("model", model)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", question)))
    c.outputStream.use { it.write(body.toString().toByteArray()) }
    val code = c.responseCode
    val stream = if (code in 200..299) c.inputStream else c.errorStream
    val text = stream?.bufferedReader()?.readText().orEmpty()
    if (code in 200..299) code to JSONObject(text).getJSONArray("choices").getJSONObject(0)
        .getJSONObject("message").getString("content").trim()
    else code to text
}.getOrElse { -1 to (it.message ?: "error") }

// Returns (provider name, answer), or null if every provider failed or is cooling down
fun MainActivity.askWithFailover(question: String): Pair<String, String>? {
    // Gemini first, if its key is set
    val gkey = getSharedPreferences("mira", 0).getString("key", "").orEmpty()
    if (gkey.isNotBlank() && !isCooling("gemini")) {
        val g = geminiPlain(gkey, "Answer briefly in the language of the question: $question")
        if (g != null) return "Gemini" to g
        markCooling("gemini")
    }
    for (p in providers + customProviders()) {
        if (isCooling(p.id)) continue
        val key = getSharedPreferences("ai", 0).getString("${p.id}_key", "").orEmpty()
        if (key.isBlank()) continue
        val model = getSharedPreferences("ai", 0).getString("${p.id}_model", "").orEmpty().ifBlank { p.defaultModel }
        val (code, text) = callChat(p, key, model, question)
        if (code in 200..299) return p.name to text
        // Out of quota, rate-limited, or an auth error: switch to the next one
        if (code == 429 || code == 402 || code == 403 || code == 401 || code == -1) markCooling(p.id)
    }
    return null
}
