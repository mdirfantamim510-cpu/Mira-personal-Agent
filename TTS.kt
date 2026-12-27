package com.example.mira

import android.app.AlertDialog
import android.media.MediaPlayer
import android.net.Uri
import android.util.Base64
import android.widget.EditText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Gemini 3.8 text-to-speech. Change this line if Google renames the model.
const val TTS_MODEL = "gemini-3.8-flash-lite-tts"

private fun prebuilt(name: String) = JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", name))

// Gemini returns raw 16-bit mono PCM at 24 kHz. We add a WAV header so any player can open it.
private fun wav(pcm: ByteArray, rate: Int = 24000): ByteArray {
    val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
    b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(pcm.size).put(pcm)
    return b.array()
}

// Lines like "Ram: text" with two different names become a two-voice dialogue
private fun speakerNames(text: String): List<String> =
    Regex("(?m)^\\s*([^:\\n]{1,20}):").findAll(text).map { it.groupValues[1].trim() }.distinct().toList()

fun MainActivity.textToVoiceDialog() {
    val input = EditText(this).apply {
        minLines = 4
        hint = "राम: नमस्ते\nसीता: नमस्ते, कैसे हो?"
    }
    AlertDialog.Builder(this).setTitle(t("टेक्स्ट से आवाज़", "टेक्स्ट से आवाज़", "Text to voice"))
        .setView(input)
        .setPositiveButton("OK") { _, _ -> makeSpeech(input.text.toString().trim()) }
        .setNegativeButton("✗", null).show()
}

// Voices for up to five speakers. Each speaker gets a different voice, so two women never share one.
private val dialogVoices = listOf("Kore", "Charon", "Aoede", "Puck", "Leda")

// One Gemini TTS call for a single voice. Returns raw 24 kHz PCM, or null.
private fun ttsOne(key: String, text: String, voice: String): ByteArray? = runCatching {
    val body = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))))
        .put("generationConfig", JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", prebuilt(voice))))
    val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$TTS_MODEL:generateContent")
        .openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 120000
    c.doOutput = true
    c.setRequestProperty("x-goog-api-key", key)
    c.setRequestProperty("Content-Type", "application/json")
    c.outputStream.use { it.write(body.toString().toByteArray()) }
    val json = JSONObject(c.inputStream.bufferedReader().readText())
    val parts = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
    val inline = (0 until parts.length()).map { parts.getJSONObject(it) }.first { it.has("inlineData") }.getJSONObject("inlineData")
    Base64.decode(inline.getString("data"), Base64.DEFAULT)
}.getOrNull()

fun MainActivity.makeSpeech(text: String) {
    if (text.isBlank()) return
    val prefs = getSharedPreferences("mira", 0)
    val key = prefs.getString("key", "").orEmpty()
    if (key.isBlank()) return say(t("पहले Gemini key डालिए", "पहले Gemini key डालिए", "Add the Gemini key first"))
    val male = prefs.getBoolean("male", false)
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    // "नाम: बात" lines make a dialogue. Each name gets its own voice, up to five people.
    val speakerRegex = Regex("^([^:]{1,20}):\\s*(.+)$")
    val parsed = lines.map { speakerRegex.find(it)?.destructured?.let { (n, t) -> n.trim() to t.trim() } }
    val isDialogue = parsed.count { it != null } >= 2
    status.text = t("आवाज़ बना रही हूँ…", "आवाज़ बना रही हूँ…", "Making the voice…")
    Thread {
        val pcm: ByteArray? = runCatching {
            if (!isDialogue) return@runCatching ttsOne(key, text, voiceFor(male, "chat"))
            val names = parsed.filterNotNull().map { it.first }.distinct().take(5)
            val voiceOf = names.mapIndexed { idx, n -> n to dialogVoices[idx % dialogVoices.size] }.toMap()
            val out = java.io.ByteArrayOutputStream()
            val gap = ByteArray(24000 * 2 * 3 / 10) // 0.3 s silence between lines
            var first = true
            for (line in lines) {
                val m = speakerRegex.find(line) ?: continue
                val who = m.groupValues[1].trim()
                val said = m.groupValues[2].trim()
                val voice = voiceOf[who] ?: continue
                val part = ttsOne(key, said, voice) ?: return@runCatching null
                if (!first) out.write(gap)
                out.write(part)
                first = false
            }
            out.toByteArray()
        }.getOrNull()
        runOnUiThread {
            if (pcm == null || pcm.isEmpty()) {
                status.text = t("आवाज़ नहीं बनी। Key, internet या model जाँचें।", "आवाज़ नहीं बनी। Key, internet या model जाँचें।", "Could not make the voice. Check key, internet or model.")
                return@runOnUiThread
            }
            val file = File(File(filesDir, "voices").apply { mkdirs() }, "voice-${System.currentTimeMillis()}.wav")
            file.writeBytes(wav(pcm))
            Logo.set(Logo.Mode.SPEAK)
            MediaPlayer.create(this, Uri.fromFile(file))?.apply {
                setOnCompletionListener { Logo.set(Logo.Mode.IDLE); release() }
                start()
            }
            status.text = t("आवाज़ सेव हुई: ${file.name}", "आवाज़ सेव हुई: ${file.name}", "Saved: ${file.name}")
        }
    }.start()
}
