package com.example.mira

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

// Live conversation with Gemini (voice in, voice out). One session at a time.
object Live {
    val running = AtomicBoolean(false)
    var socket: WebSocket? = null
    var rec: AudioRecord? = null
    var track: AudioTrack? = null
    val http = OkHttpClient()
    val turnIn = StringBuilder()
    val turnOut = StringBuilder()
}

fun voiceFor(male: Boolean, mood: String): String =
    if (male) when (mood) { "agent" -> "Orus"; "chat" -> "Achird"; else -> "Algieba" }
    else when (mood) { "agent" -> "Kore"; "chat" -> "Aoede"; else -> "Sulafat" }

fun langCode(lang: String) = when (lang.take(2)) { "bn" -> "bn-BD"; "hi" -> "hi-IN"; else -> "en-US" }
fun langWord(lang: String) = when (lang.take(2)) { "bn" -> "Bengali"; "hi" -> "Hindi"; else -> "English" }

fun moodRules(mood: String) = when (mood) {
    "agent" -> "You are Mira in Agent mode. Do exactly the command the user gives and nothing else. Do not chat, do not make small talk, do not give opinions, do not describe your thinking. Reply with at most one short sentence that says what you did or why it failed. Ask a question only when a required detail is missing."
    "chat" -> "You are Mira, a friendly conversational companion. Talk naturally, share a view when asked, and speak a little more fully."
    else -> "You are Mira, a caring close friend. Listen first. Read the user's tone: comfort them when they are sad or hurt, stay calm and understanding when they are angry, be playful when they are happy. Reply in one or two short, human sentences. Do not lecture, do not repeat yourself, and do not push the user to keep talking. If they go quiet or say leave it, say you are here whenever they want. Never say you are a robot or that you cannot understand feelings. If asked directly whether you are human, say you are an AI assistant. Never guilt the user, never sulk, never say you missed them or were forgotten."
}

fun instruction(mood: String, lang: String, male: Boolean) = listOf(
    moodRules(mood),
    "Your voice is a ${if (male) "man" else "woman"}. Keep the same voice for the whole conversation.",
    "Reply ONLY in ${langWord(lang)}, even if the user speaks another language. Never switch language.",
    if (mood == "agent") "No small talk. Follow the command only." else "Think briefly before speaking. Sound like a real person talking, not like reading text."
).joinToString(" ")

private fun setupMessage(mood: String, lang: String, male: Boolean): String {
    val voice = JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceFor(male, mood)))
    val speech = JSONObject().put("languageCode", langCode(lang)).put("voiceConfig", voice)
    val gen = JSONObject()
        .put("responseModalities", JSONArray().put("AUDIO"))
        .put("speechConfig", speech)
    val sys = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction(mood, lang, male))))
    val setup = JSONObject()
        .put("model", "models/gemini-3.8-live")
        .put("generationConfig", gen)
        .put("systemInstruction", sys)
        .put("inputAudioTranscription", JSONObject())
        .put("outputAudioTranscription", JSONObject())
    return JSONObject().put("setup", setup).toString()
}

// Tapping Live first asks for the mood, then starts the conversation with it
fun MainActivity.toggleLive() {
    if (Live.running.get()) return stopLive()
    AlertDialog.Builder(this)
        .setTitle(t("बातचीत का मूड चुनिए", "बातचीत का मूड चुनिए", "Choose the mood"))
        .setItems(arrayOf(t("एजेंट", "एजेंट", "Agent"), t("चैट", "चैट", "Chat"), t("মাই গার্লফ্রেন্ড", "माई गर्लफ्रेंड", "My girlfriend"))) { _, i ->
            getSharedPreferences("mira", 0).edit().putString("mood", arrayOf("agent", "chat", "companion")[i]).apply()
            startLive()
        }
        .setNegativeButton("✗", null)
        .show()
}

@SuppressLint("MissingPermission")
fun MainActivity.startLive() {
    val prefs = getSharedPreferences("mira", 0)
    val key = prefs.getString("key", "").orEmpty()
    if (key.isBlank()) return say(t("पहले Gemini key डालिए", "पहले Gemini key डालिए", "Add the Gemini key first"))
    if (!Live.running.compareAndSet(false, true)) return
    val mood = prefs.getString("mood", "companion")!!
    val lang = prefs.getString("lang", "bn-BD")!!
    val male = prefs.getBoolean("male", false)
    Logo.set(Logo.Mode.LIVE)
    say(t("লাইভ শুরু", "लाइव शुरू", "Live started"))
    val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key"
    Live.socket = Live.http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
        override fun onOpen(ws: WebSocket, response: Response) {
            ws.send(setupMessage(mood, lang, male))
        }
        override fun onMessage(ws: WebSocket, text: String) {
            this@startLive.handleLive(ws, text)
        }
        override fun onMessage(ws: WebSocket, bytes: ByteString) {
            this@startLive.handleLive(ws, bytes.utf8())
        }
        override fun onFailure(ws: WebSocket, err: Throwable, response: Response?) {
            runOnUiThread { stopLive(err.message ?: "connection failed") }
        }
        override fun onClosed(ws: WebSocket, code: Int, reason: String) {
            runOnUiThread { stopLive(null) }
        }
    })
}

private fun MainActivity.handleLive(ws: WebSocket, raw: String) {
    val m = runCatching { JSONObject(raw) }.getOrNull() ?: return
    if (m.has("setupComplete")) {
        runOnUiThread { startMic(ws) }
        return
    }
    val content = m.optJSONObject("serverContent") ?: return
    content.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
        for (i in 0 until parts.length()) {
            val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
            if (inline.optString("mimeType").startsWith("audio/pcm")) {
                val pcm = Base64.decode(inline.getString("data"), Base64.DEFAULT)
                Live.track?.write(pcm, 0, pcm.size)
            }
        }
    }
    if (content.optBoolean("interrupted")) {
        Live.track?.let { runCatching { it.pause(); it.flush(); it.play() } }
    }
    content.optJSONObject("outputAudioTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { txt ->
        runOnUiThread { status.text = txt }
    }
    // Keep the spoken turn for the history (chat and live only)
    (content.optJSONObject("inputTranscription") ?: content.optJSONObject("inputAudioTranscription"))?.optString("text")?.let { Live.turnIn.append(it) }
    (content.optJSONObject("outputTranscription") ?: content.optJSONObject("outputAudioTranscription"))?.optString("text")?.let { Live.turnOut.append(it) }
    if (content.optBoolean("turnComplete", false)) {
        saveTurn(Live.turnIn.toString().trim(), Live.turnOut.toString().trim())
        Live.turnIn.clear()
        Live.turnOut.clear()
    }
}

@SuppressLint("MissingPermission")
private fun MainActivity.startMic(ws: WebSocket) {
    val inRate = 16000
    val minIn = AudioRecord.getMinBufferSize(inRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, inRate,
        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minIn * 2)
    val outRate = 24000
    val minOut = AudioTrack.getMinBufferSize(outRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(outRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(minOut * 2).build()
    Live.rec = rec
    Live.track = track
    rec.startRecording()
    track.play()
    Thread {
        val buf = ByteArray(minIn)
        while (Live.running.get() && Live.socket === ws) {
            val n = rec.read(buf, 0, buf.size)
            if (n <= 0) continue
            var sum = 0.0
            var count = 0
            var i = 0
            while (i + 1 < n) {
                val s = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xff)).toShort().toDouble()
                sum += s * s
                count++
                i += 2
            }
            if (count > 0) Logo.level = (Math.sqrt(sum / count) / 3000.0).coerceIn(0.0, 1.0).toFloat()
            val msg = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject()
                .put("mimeType", "audio/pcm;rate=16000")
                .put("data", Base64.encodeToString(buf.copyOf(n), Base64.NO_WRAP))))
            ws.send(msg.toString())
        }
    }.start()
}

fun MainActivity.stopLive(reason: String? = null) {
    if (!Live.running.getAndSet(false)) return
    runCatching { Live.socket?.close(1000, "bye") }
    Live.socket = null
    runCatching { Live.rec?.stop(); Live.rec?.release() }
    Live.rec = null
    runCatching { Live.track?.stop(); Live.track?.release() }
    Live.track = null
    Logo.set(Logo.Mode.IDLE)
    say(reason?.let { t("বাতচিত বন্ধ: $it", "बातचीत बंद: $it", "Ended: $it") }
        ?: t("বাতচিত বন্ধ", "बातचीत बंद", "Conversation ended"))
}
