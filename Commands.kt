package com.example.mira

import android.accessibilityservice.AccessibilityService as A
import android.app.AlertDialog
import android.content.ClipData
import android.graphics.Bitmap
import android.util.Base64
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Intent
import android.provider.MediaStore
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.widget.EditText
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private var player: MediaPlayer? = null

fun MainActivity.extra(s: String, heard: String): Boolean {
    fun has(vararg w: String) = w.any { s.contains(it) }
    fun after(vararg p: String) = p.firstOrNull { s.startsWith(it) }?.let { heard.trim().substring(it.length) }
    // Leave Mira first, so the command acts on the app underneath
    fun onScreen(action: (Screen) -> Unit) {
        val screen = Screen.me ?: return say(t("অ্যাক্সেসিবিলিটি চালু করুন", "एक्सेसिबिलिटी चालू कीजिए", "Turn on accessibility"))
        moveTaskToBack(true)
        Handler(Looper.getMainLooper()).postDelayed({ action(screen) }, 350)
    }
    val tapWord = after("চাপো ", "दबाओ ", "tap ")
    val videoName = after("ভিডিও চালাও ", "वीडियो चलाओ ", "play video ") ?: listOf(" ভিডিও চালাও", " वीडियो चलाओ").firstOrNull { s.endsWith(it) }?.let { heard.trim().dropLast(it.length) }
    val typed = after("লিখো ", "लिखो ", "type ")
    val contact = after("call ") ?: listOf(" কে কল করো", " को कॉल करो").firstOrNull { s.endsWith(it) }
        ?.let { heard.trim().dropLast(it.length) }
    val app = after("open ") ?: listOf(" খোলো", " खोलो").firstOrNull { s.endsWith(it) }?.let { heard.trim().dropLast(it.length) }
    // "Groq से [काम]" sends the task to that connector and brings back its answer
    (providers + customProviders()).firstOrNull { p -> s.contains(p.name.lowercase()) && (s.contains("से") || s.contains("with")) }
        ?.let { askConnector(it, heard.trim()); return true }
    // Metricool: guide, setup, or schedule a post with a public video link
    if (s.contains("metricool") || s.contains("मेट्रिकल") || s.contains("मेट्रीकल")) {
        return when {
            s.contains("गाइड") || s.contains("कैसे") || s.contains("guide") || s.contains("how") -> { showMetricoolGuide(); true }
            s.contains("शेड्यूल") || s.contains("schedule") -> { metricoolFromVoice(heard); true }
            else -> { metricoolSetup(); true }
        }
    }
    after("আওয়াজ বানাও ", "आवाज़ बनाओ ", "make voice ")?.let { makeSpeech(it.trim()); return true }
    after("সবাইকে জিজ্ঞেস ", "सब से पूछो ", "सबसे पूछो ", "ask all ")?.let { askAll(it.trim()); return true }
    after("প্রশ্ন ", "सवाल ", "question ")?.let { q ->
        findAnswer(q)?.let { offerAnswer(it) } ?: say(t("সেভ করা ফাইলে পাইনি", "सेव की हुई फ़ाइलों में नहीं मिला", "Not in your saved files"))
        return true
    }
    when {
        has("পেস্ট", "पेस्ट", "paste") -> pasteAnswer()
        has("স্ক্রিন পড়", "स्क्रीन पढ़", "read screen") -> onScreen { say(it.read().ifBlank { "—" }) }
        tapWord != null -> onScreen { if (it.tap(tapWord)) done(true) else tapByPicture(tapWord) }
        typed != null -> onScreen { done(it.write(typed)) }
        has("পিছনে", "पीछे", "go back") -> onScreen { it.performGlobalAction(A.GLOBAL_ACTION_BACK) }
        has("হোম", "होम", "go home") -> onScreen { it.performGlobalAction(A.GLOBAL_ACTION_HOME) }
        has("নিচে", "नीचे", "scroll down") -> onScreen { done(it.scroll(true)) }
        has("উপরে", "ऊपर", "scroll up") -> onScreen { done(it.scroll(false)) }
        has("লক", "लॉक", "lock") -> onScreen { it.performGlobalAction(A.GLOBAL_ACTION_LOCK_SCREEN) }
        has("টর্চ", "टॉर्च", "torch") -> done(runCatching {
            val camera = getSystemService(CameraManager::class.java)
            val id = camera.cameraIdList.first { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            camera.setTorchMode(id, !has("বন্ধ", "बंद", "off"))
        }.isSuccess)
        has("ভলিউম", "वॉल्यूम", "आवाज़ कम", "आवाज़ बढ़", "volume") -> {
            val up = has("বাড়া", "बढ़", "up")
            getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            done(true)
        }
        videoName != null -> playVideo(videoName.trim())
        contact != null -> callContact(contact.trim())
        app != null -> {
            val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            val found = apps.firstOrNull { it.loadLabel(packageManager).toString().contains(app.trim(), true) }
            val launch = found?.let { packageManager.getLaunchIntentForPackage(it.activityInfo.packageName) }
            if (launch != null) startActivity(launch) else done(false)
        }
        else -> return false
    }
    return true
}

private fun MainActivity.callContact(name: String) {
    val found = linkedMapOf<String, String>()
    runCatching {
        contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"), null)?.use {
            while (it.moveToNext()) found[it.getString(1).filter { c -> c.isDigit() || c == '+' }] = it.getString(0)
        }
    }
    if (found.size != 1) {
        say(if (found.isEmpty()) t("নাম পাইনি", "नाम नहीं मिला", "Name not found")
            else t("একাধিক নম্বর আছে, পুরো নাম বলুন", "एक से ज़्यादा नंबर हैं, पूरा नाम बोलिए", "More than one number, say the full name"))
        return
    }
    val (number, person) = found.entries.first()
    pending = { runCatching { startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))) }.isSuccess }
    say(t("$person এর নম্বর পেয়েছি। কল করব?", "$person का नंबर मिल गया। कॉल करूँ?", "Found $person. Shall I call?"), true)
}

// Only called after the user says yes
fun MainActivity.askGemini(question: String) {
    val key = getSharedPreferences("mira", 0).getString("key", "").orEmpty()
    if (key.isBlank()) return say("Gemini API key?")
    Thread {
        val answer = runCatching {
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
                .openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.doOutput = true
            c.setRequestProperty("x-goog-api-key", key)
            c.setRequestProperty("Content-Type", "application/json")
            val prompt = if (isWritingTask(question))
                "Write a YouTube video description (3-5 short natural lines) and 10 relevant hashtags for this video: $question. Output only the text to paste, with no preamble, in the same language the user used."
            else "Answer briefly in the language of the question: $question"
            val body = """{"contents":[{"parts":[{"text":${JSONObject.quote(prompt)}}]}]}"""
            c.outputStream.use { it.write(body.toByteArray()) }
            JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        }.getOrNull()
        val (who, finalAnswer) = if (answer != null) "Gemini" to answer
            else askWithFailover(question) ?: ("" to t("Gemini এর সাথে যোগাযোগ হলো না", "Gemini से जुड़ नहीं पाई", "Could not reach Gemini"))
        val answerText = if (who.isNotBlank() && who != "Gemini") "$who: $finalAnswer" else finalAnswer
        runOnUiThread {
            lastAnswer = answerText
            if (isWritingTask(question)) {
                // Long text: show it on screen, and only say a short line
                status.text = answerText
                say(t("বিবরণ তৈরি। পেস্ট করব?", "विवरण तैयार है। पेस्ट करूँ?", "Description ready. Paste it?"))
            } else say(answerText)
        }
    }.start()
}

fun MainActivity.askKey() {
    val input = EditText(this)
    AlertDialog.Builder(this).setTitle("Gemini API key").setView(input).setPositiveButton("OK") { _, _ ->
        getSharedPreferences("mira", 0).edit().putString("key", input.text.toString().trim()).apply()
    }.show()
}

// Last answer from Gemini, kept so Mira can paste it into an app
var lastAnswer: String? = null

private const val MX_FREE = "com.mxtech.videoplayer.ad"
private const val MX_PRO = "com.mxtech.videoplayer.pro"

// Finds a video on the phone by its name and opens it in MX Player (works offline)
fun MainActivity.playVideo(name: String) {
    val found = mutableListOf<Uri>()
    runCatching {
        contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Video.Media._ID), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"), null)?.use {
            while (it.moveToNext()) found.add(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, it.getLong(0)))
        }
    }
    if (found.isEmpty()) return say(t("এই নামের ভিডিও পাইনি", "इस नाम का वीडियो नहीं मिला", "No video with that name"))
    val open = {
        val mx = listOf(MX_FREE, MX_PRO).firstOrNull { packageManager.getLaunchIntentForPackage(it) != null }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(found.first(), "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (mx != null) intent.setPackage(mx)
        val ok = runCatching { startActivity(intent) }.isSuccess
        if (!ok) say(t("MX Player খুলতে পারলাম না", "MX Player नहीं खुल पाया", "Could not open MX Player"))
        ok
    }
    if (found.size == 1) open()
    else {
        pending = open
        say(t("একাধিক ভিডিও আছে, প্রথমটা চালাব?", "एक से ज़्यादा वीडियो हैं, पहला चलाऊँ?", "Several videos match, play the first?"), true)
    }
}

// Gemini wrote the text earlier; now Mira fills it into the open app (only after a yes)
fun MainActivity.pasteAnswer() {
    val text = lastAnswer ?: return say(t("আগে Gemini থেকে লিখিয়ে নিন", "पहले Gemini से लिखवाइए", "Ask Gemini to write it first"))
    pending = {
        val screen = Screen.me
        if (screen == null) {
            say(t("অ্যাক্সেসিবিলিটি চালু করুন", "एक्सेसिबिलिटी चालू कीजिए", "Turn on accessibility"))
        } else {
            moveTaskToBack(true)
            Handler(Looper.getMainLooper()).postDelayed({
                if (screen.fill(text)) {
                    lastAnswer = null
                    say(t("ভরে দিয়েছি। প্রকাশ আপনি নিজে করবেন।", "भर दिया। पब्लिश आप खुद करिए।", "Filled in. You press publish."))
                }
                else {
                    (getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText("mira", text))
                    say(t("ফিল্ড পাইনি, লেখা ক্লিপবোর্ডে রাখলাম", "फ़ील्ड नहीं मिला, लिखा क्लिपबोर्ड में रखा", "No box found, copied to clipboard"))
                }
            }, 900)
        }
        true
    }
    say(t("ভরব? ${text.take(80)}", "भरूँ? ${text.take(80)}", "Fill in? ${text.take(80)}"), true)
}

// True when the phone has a working internet connection
fun MainActivity.isOnline(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

// Requests for a description, caption or hashtags are long text, not a short answer
fun isWritingTask(q: String): Boolean {
    val s = q.lowercase()
    return listOf("डिस्क्रिप्शन", "विवरण", "हैशटैग", "कैप्शन", "description", "hashtag", "caption",
        "ডিসক্রিপশন", "হ্যাশট্যাগ", "বিবরণ").any { s.contains(it) }
}

// Finds a control that has no text label by looking at a screenshot (Gemini), then asks before tapping
fun MainActivity.tapByPicture(target: String) {
    val screen = Screen.me ?: return say(t("অ্যাক্সেসিবিলিটি চালু করুন", "एक्सेसिबिलिटी चालू कीजिए", "Turn on accessibility"))
    if (android.os.Build.VERSION.SDK_INT < 31) return say(t("এটা Android 12 বা নতুন ফোনে চলে", "यह Android 12 या नए फ़ोन पर चलता है", "This needs Android 12 or newer"))
    if (!isOnline() || getSharedPreferences("mira", 0).getString("key", "").isNullOrBlank())
        return say(t("ইন্টারনেট ও Gemini key লাগবে", "इंटरनेट और Gemini key चाहिए", "Needs internet and Gemini key"))
    moveTaskToBack(true)
    Handler(Looper.getMainLooper()).postDelayed({
        screen.snapshot { bmp ->
            if (bmp == null) {
                bringBack()
                return@snapshot say(t("স্ক্রিন পড়তে পারলাম না", "स्क्रीन नहीं पढ़ पाई", "Could not read the screen"))
            }
            Thread {
                val spot = runCatching { askWhere(bmp, target) }.getOrNull()
                runOnUiThread {
                    bringBack()
                    if (spot == null) return@runOnUiThread say(t("ওই বোতাম পাইনি", "वह बटन नहीं मिला", "Could not find that button"))
                    val m = resources.displayMetrics
                    pending = {
                        moveTaskToBack(true)
                        Handler(Looper.getMainLooper()).postDelayed({
                            screen.tapAt(spot.first * m.widthPixels, spot.second * m.heightPixels)
                        }, 400)
                        true
                    }
                    say(t("ওখানে দাবাব?", "यहाँ दबाऊँ?", "Tap there?"), true)
                }
            }.start()
        }
    }, 350)
}

private fun MainActivity.bringBack() {
    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
}

// Sends the screenshot to Gemini and gets the centre of the control as fractions (0..1)
private fun MainActivity.askWhere(bmp: Bitmap, target: String): Pair<Float, Float>? {
    val key = getSharedPreferences("mira", 0).getString("key", "").orEmpty()
    val small = Bitmap.createScaledBitmap(bmp, 720, (bmp.height * 720f / bmp.width).toInt(), true)
    val out = java.io.ByteArrayOutputStream()
    small.compress(Bitmap.CompressFormat.PNG, 90, out)
    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    val prompt = "Find the on-screen control that matches: \"$target\". Return ONLY JSON: " +
        "{\"found\": true or false, \"x\": number, \"y\": number}. x and y are the centre of the control as fractions " +
        "of the image width and height (0 to 1). If you are not sure, return found false."
    val body = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/png").put("data", b64)))
            .put(JSONObject().put("text", prompt)))))
        .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
    val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
        .openConnection() as HttpURLConnection
    conn.connectTimeout = 15000
    conn.readTimeout = 30000
    conn.doOutput = true
    conn.setRequestProperty("x-goog-api-key", key)
    conn.setRequestProperty("Content-Type", "application/json")
    conn.outputStream.use { it.write(body.toString().toByteArray()) }
    val text = JSONObject(conn.inputStream.bufferedReader().readText())
        .getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    val j = JSONObject(text)
    if (!j.optBoolean("found")) return null
    return Pair(j.getDouble("x").toFloat().coerceIn(0f, 1f), j.getDouble("y").toFloat().coerceIn(0f, 1f))
}

// Plain text answer from Gemini (no history kept)
fun MainActivity.geminiPlain(key: String, prompt: String): String? = runCatching {
    val body = """{"contents":[{"parts":[{"text":${JSONObject.quote(prompt)}}]}]}"""
    val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
        .openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 30000
    c.doOutput = true
    c.setRequestProperty("x-goog-api-key", key)
    c.setRequestProperty("Content-Type", "application/json")
    c.outputStream.use { it.write(body.toByteArray()) }
    JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0)
        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
}.getOrNull()

// Do Not Disturb on or off. Needs the notification-policy access, which the phone asks for once.
fun MainActivity.setDnd(on: Boolean) {
    val nm = getSystemService(android.app.NotificationManager::class.java)
    if (!nm.isNotificationPolicyAccessGranted) {
        startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        return say(t("पहले Mira को Do Not Disturb की अनुमति दीजिए", "पहले Mira को Do Not Disturb की अनुमति दीजिए", "Allow Do Not Disturb access for Mira first"))
    }
    nm.setInterruptionFilter(if (on) android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
        else android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
    say(if (on) t("डू नॉट डिस्टर्ब चालू", "डू नॉट डिस्टर्ब चालू", "Do not disturb on")
        else t("डू नॉट डिस्टर्ब बंद", "डू नॉट डिस्टर्ब बंद", "Do not disturb off"))
}

// Opens the calendar with the event filled in. The user saves it, so nothing is added without a check.
fun MainActivity.calendarDraft(title: String) {
    if (title.isBlank()) return say(t("इवेंट का नाम बताइए", "इवेंट का नाम बताइए", "Say the event name"))
    val start = System.currentTimeMillis() + 60 * 60 * 1000L
    val i = Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
        .putExtra(android.provider.CalendarContract.Events.TITLE, title)
        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, start + 60 * 60 * 1000L)
    runCatching { startActivity(i) }.onFailure { say(t("कैलेंडर नहीं खुला", "कैलेंडर नहीं खुला", "Could not open the calendar")) }
}
