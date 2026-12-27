package com.example.mira

import android.app.AlertDialog
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Free providers with an OpenAI-compatible chat API. The user adds their own free key.
data class Provider(val id: String, val name: String, val url: String, val defaultModel: String)

val providers = listOf(
    Provider("groq", "Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
    Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "meta-llama/llama-3.3-70b-instruct:free"),
    Provider("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1/chat/completions", "meta/llama-3.1-70b-instruct")
)

private fun MainActivity.stored(p: Provider, what: String) =
    getSharedPreferences("ai", 0).getString("${p.id}_$what", "").orEmpty()

private fun ask(p: Provider, key: String, model: String, question: String): String = runCatching {
    val c = URL(p.url).openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 60000
    c.doOutput = true
    c.setRequestProperty("Authorization", "Bearer $key")
    c.setRequestProperty("Content-Type", "application/json")
    val body = JSONObject()
        .put("model", model)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", question)))
    c.outputStream.use { it.write(body.toString().toByteArray()) }
    JSONObject(c.inputStream.bufferedReader().readText())
        .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
}.getOrElse { "— जवाब नहीं आया (${it.javaClass.simpleName})" }

// Asks every provider that has a key, then shows all answers together
fun MainActivity.askAll(question: String) {
    val active = (providers + customProviders()).mapNotNull { p ->
        val key = stored(p, "key")
        if (key.isBlank()) null else Triple(p, key, stored(p, "model").ifBlank { p.defaultModel })
    }
    if (active.isEmpty()) return say(t("पहले AI keys डालिए", "पहले AI keys डालिए", "Add an AI key first"))
    say(t("सब से पूछ रही हूँ", "सबसे पूछ रही हूँ", "Asking all of them"))
    Thread {
        val parts = active.map { (p, k, m) -> p.name + ":\n" + ask(p, k, m, question) }
        val text = parts.joinToString("\n\n")
        val best = if (parts.size >= 2) runCatching { judgeBest(question, parts) }.getOrNull() else null
        runOnUiThread {
            lastAnswer = text
            val shown = if (best != null) t("सबसे अच्छा:", "सबसे अच्छा:", "Best answer:") + "\n" + best + "\n\n" + text else text
            AlertDialog.Builder(this).setTitle("AI").setMessage(shown).setPositiveButton("OK", null).show()
            say(if (best != null) t("सबसे अच्छा जवाब बताती हूँ", "सबसे अच्छा जवाब बताती हूँ", "Telling you the best one")
                else t("सबके जवाब स्क्रीन पर हैं", "सबके जवाब स्क्रीन पर हैं", "All answers are on screen"))
        }
    }.start()
}

// Keys are saved on this phone only (not encrypted yet)
fun MainActivity.aiKeys() {
    AlertDialog.Builder(this).setItems(providers.map { it.name }.toTypedArray()) { _, i ->
        val p = providers[i]
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 0) }
        val key = EditText(this).apply { hint = "API key"; setText(stored(p, "key")) }
        val model = EditText(this).apply { hint = p.defaultModel; setText(stored(p, "model")) }
        box.addView(key)
        box.addView(model)
        AlertDialog.Builder(this).setTitle(p.name).setView(box).setPositiveButton("OK") { _, _ ->
            getSharedPreferences("ai", 0).edit()
                .putString("${p.id}_key", key.text.toString().trim())
                .putString("${p.id}_model", model.text.toString().trim())
                .apply()
        }.show()
    }.show()
}

// Gemini reads all the answers and says which one is best, and why
private fun MainActivity.judgeBest(question: String, parts: List<String>): String? {
    val key = getSharedPreferences("mira", 0).getString("key", "").orEmpty()
    if (key.isBlank()) return null
    val prompt = "The user asked: $question\nThese are answers from different AIs:\n\n" + parts.joinToString("\n\n") +
        "\n\nSay which answer is best and why, in at most two short sentences, in the language the user used. Name the AI."
    return geminiPlain(key, prompt)
}

// A single text task sent to one connector, the result shown and spoken
fun MainActivity.askConnector(p: Provider, task: String) {
    val key = stored(p, "key")
    if (key.isBlank()) return say(t("${p.name} की key नहीं है", "${p.name} की key नहीं है", "No key for ${p.name}"))
    say(t("${p.name} से पूछ रही हूँ", "${p.name} से पूछ रही हूँ", "Asking ${p.name}"))
    Thread {
        val answer = ask(p, key, stored(p, "model").ifBlank { p.defaultModel }, task)
        runOnUiThread {
            lastAnswer = answer
            AlertDialog.Builder(this).setTitle(p.name).setMessage(answer).setPositiveButton("OK", null).show()
            say(t("${p.name} का जवाब स्क्रीन पर है", "${p.name} का जवाब स्क्रीन पर है", "${p.name}'s answer is on screen"))
        }
    }.start()
}
