package com.example.mira

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.os.Vibrator
import android.os.VibrationEffect
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable as GD
import android.widget.*
import java.util.Locale

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mira", MODE_PRIVATE) }
    private lateinit var tts: TextToSpeech
    private var ready = false
    private var recognizer: SpeechRecognizer? = null
    private lateinit var status: TextView
    var pending: (() -> Boolean)? = null
    private var fromWake = false
    private var afterSpeech: (() -> Unit)? = null
    private val langs = arrayOf("bn-BD", "hi-IN", "en-US")

    private val lang get() = prefs.getString("lang", "bn-BD")!!
    private val agent get() = prefs.getString("name", "Mira")!!
    fun t(bn: String, hi: String, en: String) =
        when (lang.take(2)) { "bn" -> bn; "hi" -> hi; else -> en }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
        shared(intent)
        tts = TextToSpeech(this) {
            ready = it == TextToSpeech.SUCCESS
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { Logo.set(Logo.Mode.IDLE)
                    runOnUiThread {
                        val next = afterSpeech
                        afterSpeech = null
                        if (next != null) next()
                        else if (id == "ask") listen()
                        else if (fromWake) { fromWake = false; moveTaskToBack(true) }
                    }
                }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { Logo.set(Logo.Mode.IDLE) }
            })
            handle(intent)
        }
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.POST_NOTIFICATIONS"), 1)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }

    // Text shared from another app is saved as a note
    private fun shared(i: Intent) {
        if (i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true) {
            val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (text.isNotBlank()) noteAdd(text)
        } else if (i.action == Intent.ACTION_SEND && i.hasExtra(Intent.EXTRA_STREAM)) {
            receiveShared(i)
        }
    }

    private fun handle(i: Intent) {
        // Voice check to open a locked app
        i.getStringExtra("unlock_pkg")?.let { pkg ->
            i.removeExtra("unlock_pkg")
            return verifyVoice { markUnlocked(this, pkg); finish() }
        }
        if (i.getBooleanExtra("scan", false)) { i.removeExtra("scan"); window.decorView.postDelayed({ startScan() }, 300); return }
        if (i.getBooleanExtra("listen", false)) { i.removeExtra("listen"); fromWake = true; Wake.paused = true; pending = null; window.decorView.postDelayed({ listen() }, 500); return }
        val caller = i.getStringExtra("caller") ?: return
        i.removeExtra("caller")
        pending = null
        say(t("$caller কল করছে। ধরুন বা কাটুন বলুন।", "$caller का कॉल है। उठाओ या काटो बोलिए।",
            "$caller is calling. Say answer or reject."), true)
    }

    private var lastSpoken = ""

    fun say(text: String, thenListen: Boolean = false) {
        status.text = text
        if (!text.startsWith("…")) lastSpoken = text
        afterSpeech = null
        if (!ready || !prefs.getBoolean("speak", true)) {
            status.postDelayed({
                val next = afterSpeech
                afterSpeech = null
                if (next != null) next() else if (thenListen) listen()
            }, 200)
            return
        }
        recognizer?.destroy()
        recognizer = null
        tts.language = Locale.forLanguageTag(lang)
        tts.setSpeechRate(prefs.getFloat("rate", 1f))
        tts.setPitch(if (prefs.getBoolean("male", false)) 0.75f else 1.15f)
        Logo.set(Logo.Mode.SPEAK)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, if (thenListen) "ask" else "say")
    }

    fun speakThen(text: String, action: () -> Unit) {
        Wake.paused = true
        say(text)
        afterSpeech = action
    }

    // Every phone command, and every yes, passes the voice check first
    private fun listen() {
        if (Live.running.get()) return say(t("লাইভ চলছে, আগে বন্ধ করুন", "लाइव चल रही है, पहले बंद कीजिए", "Live is on, stop it first"))
        if (!prefs.getBoolean("on", true)) return say(t("আগে Mira চালু করুন", "पहले Mira चालू कीजिए", "Turn Mira on first"))
        if (voiceLocked()) verifyVoice { startListen() } else startListen()
    }

    private fun startListen(offline: Boolean = true) {
        Logo.set(Logo.Mode.LISTEN)
        touchIdle()
        tts.stop()
        recognizer?.destroy()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status.text = "Speech recognition not available"; return }
        status.text = t("শুনছি…", "सुन रही हूँ…", "Listening…")
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(b: Bundle?) {
                    command(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                }
                override fun onError(error: Int) {
                    // No offline pack for this language: try once more with the online recognizer
                    if (offline && error in listOf(1, 2, 4, 5, 12, 13)) {
                        status.post { startListen(false) }
                        return
                    }
                    pending = null
                    val why = when (error) {
                        9 -> t("মাইকের অনুমতি নেই (অ্যাপ ও Google দুটোতেই দিন)", "माइक की अनुमति नहीं है (ऐप और Google दोनों को दें)", "Microphone permission missing (app and Google)")
                        1, 2, 4 -> t("ইন্টারনেট সমস্যা", "इंटरनेट की समस्या", "Network problem")
                        12, 13 -> t("এই ভাষার ভয়েস প্যাক নেই", "इस भाषा का voice pack नहीं है", "Language pack missing")
                        3, 8 -> t("মাইক ব্যস্ত", "माइक व्यस्त है", "Microphone is busy")
                        else -> t("শুনতে পাইনি", "सुन नहीं पाई", "I did not catch that")
                    }
                    say("$why ($error)")
                }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) { Logo.level = (v / 12f).coerceIn(0f, 1f) }
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { Logo.set(Logo.Mode.IDLE) }
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(type: Int, b: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline))
        }
    }

    private fun vibrate() {
        runCatching { getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    fun done(ok: Boolean) {
        if (ok) vibrate()
        say(if (ok) t("হয়ে গেছে", "हो गया", "Done") else t("করা গেল না", "नहीं हो सका", "It did not work"))
    }

    private fun command(heard: String) {
        touchIdle()
        val s = heard.lowercase().trim()
        // Turn a setting on or off by voice. Accessibility and the voice check are kept out of voice control.
        val wantOn = Regex("(चालू|ऑन|\\bon\\b)").containsMatchIn(s)
        val wantOff = Regex("(बंद|ऑफ|\\boff\\b)").containsMatchIn(s)
        if (wantOn != wantOff && (s.contains("सेटिंग") || s.contains("setting") || wantOn || wantOff)) {
            if (s.contains("एक्सेसिबिलिटी") || s.contains("accessibility")) {
                return say(t("एक्सेसिबिलिटी फ़ोन की Settings से ही बदलेगी", "एक्सेसिबिलिटी फ़ोन की Settings से ही बदलेगी", "Accessibility can only be changed in phone settings"))
            }
            if (s.contains("आवाज़ की जाँच") || s.contains("कण्ठ") || s.contains("voice check")) {
                return say(t("आवाज़ की जाँच PIN से ही बदलेगी", "आवाज़ की जाँच PIN से ही बदलेगी", "Voice check changes only with the PIN"))
            }
            val allowed = listOf(
                Triple(listOf("बोलना", "आवाज़ में जवाब", "speech", "speak"), "speak", "बोलना"),
                Triple(listOf("फ़्लोटिंग लोगो", "फ्लोटिंग लोगो", "floating logo", "लोगो"), "bubble", "फ़्लोटिंग लोगो")
            )
            val hit = allowed.firstOrNull { (words, _, _) -> words.any { s.contains(it) } }
            if (hit != null) {
                val (_, key, label) = hit
                prefs.edit().putBoolean(key, wantOn).apply()
                if (key == "bubble") Screen.me?.showBubble()
                return say(if (wantOn) t("$label चालू", "$label चालू", "$label on") else t("$label बंद", "$label बंद", "$label off"))
            }
        }
        // Share a video from the phone: "[नाम] वीडियो शेयर करो"
        if ((s.contains("शेयर") || s.contains("share")) && (s.contains("वीडियो") || s.contains("video"))) {
            val name = heard.replace(Regex("(?i)शेयर करो|शेयर|वीडियो|share|video"), "").trim()
            return shareVideo(name)
        }
        // Do Not Disturb and calendar entry
        if (s.contains("डू नॉट डिस्टर्ब चालू") || s.contains("do not disturb on")) return setDnd(true)
        if (s.contains("डू नॉट डिस्टर्ब बंद") || s.contains("do not disturb off")) return setDnd(false)
        if (s.contains("कैलेंडर में जोड़ो") || s.contains("add to calendar")) return calendarDraft(heard.trim().replace(Regex("(?i)कैलेंडर में जोड़ो|add to calendar"), "").trim())
        // Scan a page with the camera
        if (s.contains("स्कैन") || s.contains("scan")) return startScan()
        // Flashcards (offline)
        when {
            s.startsWith("कार्ड जोड़ो") -> return cardAdd(heard.trim().removePrefix("कार्ड जोड़ो").trim())
            s.contains("कार्ड पूछो") -> return cardAsk()
            s.contains("जवाब बताओ") -> return cardAnswer()
        }
        // To-do, notes, expenses and the briefing (offline)
        when {
            s.startsWith("काम जोड़ो") || s.startsWith("to do add") -> return todoAdd(heard.trim().substringAfter(" ", "").trim())
            s.contains("काम पूरा") || s.contains("काम हो गया") -> return todoDone(heard.trim().substringAfter("पूरा", "").substringAfter("गया", "").trim())
            s.contains("काम बताओ") || s.contains("मेरे काम") || s.contains("my tasks") -> return say(todoRead())
            s.startsWith("नोट करो") -> return noteAdd(heard.trim().removePrefix("नोट करो").trim())
            s.contains("मेरे नोट") || s.contains("नोट पढ़ो") || s.contains("my notes") -> return say(noteRead())
            s.startsWith("खर्च लिखो") -> return expenseAdd(heard.trim().removePrefix("खर्च लिखो").trim())
            s.contains("आज का खर्च") || s.contains("today spending") -> return say(expenseToday())
            s.contains("सुबह की जानकारी") || s.contains("ब्रीफ़िंग") || s.contains("ब्रीफिंग") || s.contains("briefing") -> return say(briefing())
        }
        // Self check: "सेल्फ़ चेक" or "कोई दिक्कत"
        if (s.contains("सेल्फ़ चेक") || s.contains("सेल्फ चेक") || s.contains("self check") || s.contains("कोई दिक्कत") || s.contains("समस्या बताओ")) {
            return selfCheck()
        }
        // Find a setting by name and open it: "सेटिंग खोजो बोलना"
        if (s.startsWith("सेटिंग खोजो") || s.startsWith("सेटिंग ") || s.startsWith("setting ")) {
            val q = heard.trim().replace(Regex("(?i)^(सेटिंग खोजो|सेटिंग|setting)\\s*"), "").trim()
            val hit = settingItems().firstOrNull { it.second.contains(q, ignoreCase = true) }
            if (hit == null) return say(t("ऐसी सेटिंग नहीं मिली", "ऐसी सेटिंग नहीं मिली", "No such setting"))
            hit.third()
            return say(t("${hit.second} खुली", "${hit.second} खुली", "Opened ${hit.second}"))
        }
        // Cancel whatever is waiting
        if (s.contains("रद्द") || s.contains("cancel") || s.contains("বাতিল")) {
            pending = null
            return say(t("ठीक है, रद्द किया", "ठीक है, रद्द किया", "Cancelled"))
        }
        // Speech speed, saved on the phone
        when {
            s.contains("धीरे बोलो") || s.contains("slow down") -> { prefs.edit().putFloat("rate", 0.8f).apply(); return say(t("धीरे बोलूँगी", "धीरे बोलूँगी", "I will speak slower")) }
            s.contains("तेज़ बोलो") || s.contains("speed up") -> { prefs.edit().putFloat("rate", 1.25f).apply(); return say(t("तेज़ बोलूँगी", "तेज़ बोलूँगी", "I will speak faster")) }
            s.contains("सामान्य") && s.contains("बोल") -> { prefs.edit().putFloat("rate", 1f).apply(); return say(t("सामान्य गति", "सामान्य गति", "Normal speed")) }
        }
        // Chat history and a new chat
        if (s.contains("इतिहास") || s.contains("history")) return showHistory()
        if (s.contains("नई बातचीत") || s.contains("new chat")) return newChat()
        // Repeat the last thing Mira said, or list what she can do
        if (s.contains("फिर से") || s.contains("दोबारा") || s.contains("आबार") || s.contains("আবার") || s.contains("repeat")) {
            return say(lastSpoken.ifBlank { t("কিছু বলিনি", "कुछ नहीं बोला", "Nothing to repeat") })
        }
        if (s.contains("क्या बोल") || s.contains("क्या कर सकती") || s.contains("কী বলতে") || s.contains("কী করতে") || s.contains("commands") || s.contains("what can you")) {
            return say(helpText())
        }
        fun has(vararg w: String) = w.any { s.contains(it) }
        val waiting = pending
        if (waiting != null) {
            pending = null
            status.text = ""
            // Only a whole-word yes sends; anything else cancels
            val yes = s in setOf("হ্যাঁ", "হ্যা", "পাঠাও", "हाँ", "हां", "भेजो", "yes", "send")
            if (yes) { if (!waiting()) done(false) else if (status.text.isEmpty()) done(true) } else say(t("বাতিল", "रद्द किया", "Cancelled"))
            return
        }
        if (extra(s, heard)) return
        val phone = getSystemService(TelecomManager::class.java)
        val prefix = listOf("জবাব ", "উত্তর ", "जवाब ", "reply ").firstOrNull { s.startsWith(it) }
        val msg = Listener.last
        when {
            prefix != null -> if (msg == null) say(t("কোনো মেসেজ নেই", "कोई मैसेज नहीं है", "No message")) else {
                val body = heard.trim().substring(prefix.length)
                pending = { Listener.reply(this, msg, body) }
                say(t("${msg.from} কে পাঠাব: $body?", "${msg.from} को भेजूँ: $body?", "Send to ${msg.from}: $body?"), true)
            }
            has("পড়", "पढ़", "read") -> say(msg?.let { "${it.from}: ${it.text}" }
                ?: t("কোনো মেসেজ নেই", "कोई मैसेज नहीं है", "No message"))
            has("কাটো", "কেটে", "काटो", "reject") -> done(runCatching { @Suppress("DEPRECATION") phone.endCall() }.getOrDefault(false))
            has("ধরো", "ধরুন", "রিসিভ", "उठाओ", "answer", "receive") ->
                done(runCatching { @Suppress("DEPRECATION") phone.acceptRingingCall() }.isSuccess)
            else -> findAnswer(heard)?.let { offerAnswer(it) } ?: if (prefs.getString("mood", "companion") == "agent") {
                // Agent mode: online, ask Gemini for a solution (text only, nothing is executed).
                // Offline, or with no key, an unclear instruction is never acted on.
                if (isOnline() && prefs.getString("key", "").orEmpty().isNotBlank()) {
                    status.text = "…"
                    askGemini(heard)
                } else {
                    say(t("বুঝতে পারিনি, আবার বলুন", "समझ नहीं आया, दोबारा बोलिए", "Did not understand, please say it again"))
                }
            } else run {
                pending = { status.text = "…"; askGemini(heard); true }
                say(t("বুঝিনি। Gemini কে জিজ্ঞেস করব?", "समझ नहीं आया। Gemini से पूछूँ?", "Not understood. Ask Gemini?"), true)
            }
        }
    }

    // Self check: finds the usual problems and says how to fix each one
    private fun selfCheck() {
        val issues = mutableListOf<Pair<String, String>>()
        fun need(ok: Boolean, problem: String, fix: String) { if (!ok) issues.add(problem to fix) }
        need(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED,
            t("माइक की अनुमति नहीं", "माइक की अनुमति नहीं", "Microphone permission missing"),
            t("Settings > Apps > Mira Agent > Permissions > Microphone चालू करें", "Settings > Apps > Mira Agent > Permissions > Microphone चालू करें", "Settings > Apps > Mira Agent > Permissions > Microphone: On"))
        need(Screen.me != null,
            t("Accessibility चालू नहीं", "Accessibility चालू नहीं", "Accessibility is off"),
            t("Settings > Accessibility > Mira Agent चालू करें", "Settings > Accessibility > Mira Agent चालू करें", "Settings > Accessibility > Mira Agent: On"))
        val listeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        need(listeners.contains(packageName),
            t("मैसेज पढ़ने की अनुमति नहीं", "मैसेज पढ़ने की अनुमति नहीं", "Message (notification) access is off"),
            t("Settings > Notifications > Notification access > Mira Agent चालू करें", "Settings > Notifications > Notification access > Mira Agent चालू करें", "Settings > Notifications > Notification access > Mira Agent: On"))
        need(isOnline(),
            t("इंटरनेट नहीं है, online फ़ीचर बंद हैं", "इंटरनेट नहीं है, online फ़ीचर बंद हैं", "No internet, online features are off"),
            t("Wi-Fi या mobile data चालू करें", "Wi-Fi या mobile data चालू करें", "Turn on Wi-Fi or mobile data"))
        need(!getSharedPreferences("mira", 0).getString("key", "").isNullOrBlank(),
            t("Gemini key नहीं डली", "Gemini key नहीं डली", "Gemini key is missing"),
            t("सेटिंग्स > Gemini से key डालें", "सेटिंग्स > Gemini से key डालें", "Settings > Gemini: paste the key"))
        need(android.speech.SpeechRecognizer.isRecognitionAvailable(this),
            t("फ़ोन में speech सेवा नहीं मिली", "फ़ोन में speech सेवा नहीं मिली", "No speech service on this phone"),
            t("Google app अपडेट करें, और Voice में offline speech pack लगाएँ", "Google app अपडेट करें, और Voice में offline speech pack लगाएँ", "Update the Google app, then add the offline speech pack in Voice"))
        need(ready,
            t("आवाज़ (TTS) तैयार नहीं", "आवाज़ (TTS) तैयार नहीं", "Text-to-speech is not ready"),
            t("फ़ोन की Text-to-speech सेटिंग्स में Google engine चुनें", "फ़ोन की Text-to-speech सेटिंग्स में Google engine चुनें", "Phone settings > Text-to-speech: choose the Google engine"))
        if (ready) {
            val avail = tts.isLanguageAvailable(Locale.forLanguageTag(lang)) >= TextToSpeech.LANG_AVAILABLE
            need(avail,
                t("चुनी भाषा की आवाज़ नहीं मिली", "चुनी भाषा की आवाज़ नहीं मिली", "No voice for the chosen language"),
                t("फ़ोन में वह भाषा की text-to-speech आवाज़ डाउनलोड करें", "फ़ोन में वह भाषा की text-to-speech आवाज़ डाउनलोड करें", "Download that language's text-to-speech voice on the phone"))
        }
        need(filesDir.canWrite(),
            t("ऐप फ़ाइल सेव नहीं कर पा रहा", "ऐप फ़ाइल सेव नहीं कर पा रहा", "The app cannot save files"),
            t("फ़ोन की storage जाँचें", "फ़ोन की storage जाँचें", "Check phone storage"))
        if (issues.isEmpty()) {
            say(t("सब ठीक है", "सब ठीक है", "Everything looks fine"))
            return
        }
        say(t("${issues.size} समस्या मिली। पूरी सूची स्क्रीन पर है।", "${issues.size} समस्या मिली। पूरी सूची स्क्रीन पर है।", "Found ${issues.size} problem(s). The list is on screen."))
        val report = issues.joinToString("\n\n") { "• ${it.first}\n  ${t("ठीक करें", "ठीक करें", "Fix")}: ${it.second}" }
        AlertDialog.Builder(this).setTitle(t("जाँच का नतीजा", "जाँच का नतीजा", "Check result"))
            .setMessage(report).setPositiveButton("OK", null).show()
    }

    private fun helpText() = t(
        "আপনি বলতে পারেন: টর্চ জ্বালাও, ভলিউম বাড়াও, অ্যাপ খোলো, রহিমকে কল করো, মেসেজ পড়ো, স্ক্রিন পড়ো, বোতাম দাবাও, ভিডিও চালাও, সবাইকে জিজ্ঞেস করো, আবার বলো",
        "आप बोल सकती हैं: टॉर्च जलाओ, वॉल्यूम बढ़ाओ, ऐप खोलो, रहीम को कॉल करो, मैसेज पढ़ो, स्क्रीन पढ़ो, बटन दबाओ, वीडियो चलाओ, सब से पूछो, फिर से बोलो",
        "You can say: torch on, volume up, open app, call Rahim, read messages, read screen, tap button, play video, ask all, repeat")

    private fun box(color: String, radius: Float) =
        GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = radius }

    private fun draw() { setContentView(home()) }

    // The user's own background photo, scaled down so it fits in memory. Null means use the default.
    private fun background(): Bitmap? {
        val uri = prefs.getString("bg", null) ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val big = maxOf(bounds.outWidth, bounds.outHeight)
            val opts = BitmapFactory.Options().apply { inSampleSize = maxOf(1, big / 1600) }
            contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

    // Home screen = the design image as the background (or the user's photo). Touch zones sit on top.
    private fun home(): View {
        val metrics = resources.displayMetrics
        val W = metrics.widthPixels
        val H = metrics.heightPixels
        val root = FrameLayout(this)
        val bgView = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val custom = background()
        if (custom != null) bgView.setImageBitmap(custom) else bgView.setImageResource(R.drawable.home_bg)
        root.addView(bgView, FrameLayout.LayoutParams(W, H))
        fun place(x: Float, y: Float, w: Float, h: Float, v: View) {
            root.addView(v, FrameLayout.LayoutParams((w * W).toInt(), (h * H).toInt()).apply {
                leftMargin = (x * W).toInt()
                topMargin = (y * H).toInt()
            })
        }
        fun zone(x: Float, y: Float, w: Float, h: Float, onTap: () -> Unit) =
            place(x, y, w, h, View(this).apply { setOnClickListener { onTap() } })

        // status line for speech and answers
        status = TextView(this).apply {
            textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#5EEAD4"))
        }
        place(0.06f, 0.625f, 0.88f, 0.05f, status)

        // logo: tap to speak; the mouth loop sits on the lips and opens with the voice
        zone(0.22f, 0.20f, 0.56f, 0.36f) { pending = null; listen() }
        val mouth = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#5A0F1E")) }
            alpha = 0f
        }
        place(0.595f, 0.384f, 0.05f, 0.024f, mouth)
        val mouthAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val p = it.animatedFraction * 2f * Math.PI.toFloat()
                val open = when (Logo.mode) {
                    Logo.Mode.SPEAK -> 0.5f + 0.5f * Math.abs(Math.sin((p * 3).toDouble())).toFloat()
                    Logo.Mode.LIVE, Logo.Mode.LISTEN -> (0.15f + Logo.level * 1.2f).coerceIn(0f, 1f)
                    Logo.Mode.IDLE -> 0f
                }
                mouth.alpha = if (open > 0.05f) 1f else 0f
                mouth.scaleY = 0.2f + 0.8f * open
            }
        }
        mouth.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { mouthAnim.start() }
            override fun onViewDetachedFromWindow(v: View) { mouthAnim.cancel() }
        })

        // top: offline pill and settings gear
        zone(0.03f, 0.052f, 0.31f, 0.04f) { toggleAgent() }
        zone(0.86f, 0.05f, 0.11f, 0.06f) { setContentView(settings()) }

        // input bar: mic, text box, send
        val input = EditText(this).apply {
            background = null; setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#9AA8E8"))
            textSize = 16f; setSingleLine()
        }
        place(0.20f, 0.685f, 0.60f, 0.07f, input)
        zone(0.03f, 0.685f, 0.14f, 0.07f) { listen() }
        zone(0.83f, 0.685f, 0.14f, 0.07f) {
            val q = input.text.toString().trim()
            if (q.isNotEmpty()) { input.setText(""); command(q) }
        }

        // The image says "Translate" in this tile. The whole tile is covered and shows "Connectors" instead.
        val tileBg = GD().apply { setColor(Color.parseColor("#101A4A")); cornerRadius = 18 * dp; setStroke(px(2), Color.parseColor("#2F5BD0")) }
        place(0.29f, 0.765f, 0.20f, 0.09f, View(this).apply { background = tileBg })
        place(0.29f, 0.790f, 0.20f, 0.035f, TextView(this).apply {
            text = "Connectors"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
        })
        place(0.29f, 0.822f, 0.20f, 0.03f, TextView(this).apply {
            text = t("API जोड़ें", "API जोड़ें", "Add APIs"); textSize = 10f
            setTextColor(Color.parseColor("#9AA8E8")); gravity = Gravity.CENTER
        })
        // four tiles: Chat, Translate, Summarize, Tools
        zone(0.05f, 0.765f, 0.20f, 0.09f) { input.requestFocus() }
        zone(0.29f, 0.765f, 0.20f, 0.09f) { connectorsMenu() }
        zone(0.52f, 0.765f, 0.20f, 0.09f) { projects() }
        zone(0.76f, 0.765f, 0.20f, 0.09f) { setContentView(settings()) }

        // bottom menu: Home (here), History and Favorites (soon), More (settings)
        val soon = { Toast.makeText(this, t("শীঘ্রই আসছে", "जल्द आ रहा है", "Coming soon"), Toast.LENGTH_SHORT).show() }
        val history = { showHistory() }
        zone(0.05f, 0.89f, 0.20f, 0.07f) {}
        zone(0.25f, 0.89f, 0.25f, 0.07f, history)
        zone(0.50f, 0.89f, 0.25f, 0.07f, soon)
        zone(0.75f, 0.89f, 0.20f, 0.07f) { setContentView(settings()) }
        return root
    }

    // Settings: every item is registered once. The screen shows groups, a search box and voice search.
    private val settingGroups: List<String>
        get() = listOf(
            t("আওয়াজ ও ভাষা", "आवाज़ और भाषा", "Voice and language"),
            t("বাতচিত", "बातचीत", "Conversation"),
            t("হোম স্ক্রিন", "होम स्क्रीन", "Home screen"),
            t("নিরাপত্তা ও অনুমতি", "सुरक्षा और अनुमति", "Security and permissions"),
            t("Connectors ও AI", "Connectors और AI", "Connectors and AI"),
            t("আমার ফাইল", "मेरी फ़ाइलें", "My files"),
            t("সহায়তা", "सहायता", "Help")
        )

    private fun groupOf(label: String): String {
        val l = label.lowercase()
        return when {
            listOf("अनुमति", "access", "ऐप लॉक", "app lock", "accessibility", "मैसेज", "message").any { l.contains(it) } -> settingGroups[3]
            listOf("connector", "ai keys", "gemini", "metricool", "कनेक्टर").any { l.contains(it) } -> settingGroups[4]
            listOf("फ़्लोटिंग", "फ्लोटिंग", "floating", "बैकग्राउंड", "background").any { l.contains(it) } -> settingGroups[2]
            listOf("फ़ाइल", "file").any { l.contains(it) } -> settingGroups[5]
            listOf("अपडेट", "update").any { l.contains(it) } -> settingGroups[6]
            listOf("आवाज़", "भाषा", "language", "voice", "बोलना", "speech", "टेक्स्ट", "text", "কণ্ঠ", "কথা", "ভাষা").any { l.contains(it) } -> settingGroups[0]
            else -> settingGroups[1]
        }
    }

    private fun settingItems(): MutableList<Triple<String, String, () -> Unit>> {
        val items = mutableListOf<Triple<String, String, () -> Unit>>()
        fun row(label: String, click: () -> Unit) { items.add(Triple(groupOf(label), label, click)) }
        row(t("ভাষা", "भाषा", "Language")) {
            pick(arrayOf("বাংলা", "हिन्दी", "English")) { prefs.edit().putString("lang", langs[it]).apply(); draw() }
        }
        row(t("কণ্ঠ", "आवाज़", "Voice")) {
            pick(arrayOf(t("মেয়ে", "लड़की", "Female"), t("ছেলে", "लड़का", "Male"))) {
                prefs.edit().putBoolean("male", it == 1).apply()
            }
        }
        row(t("নাম", "नाम", "Name")) {
            val input = EditText(this).apply { setText(agent) }
            AlertDialog.Builder(this).setView(input).setPositiveButton("OK") { _, _ ->
                prefs.edit().putString("name", input.text.toString().ifBlank { "Mira" }).apply(); draw()
            }.show()
        }
        row(t("মেসেজের অনুমতি", "मैसेज की अनुमति", "Message access")) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        row(t("স্ক্রিন ও ভাসমান লোগোর অনুমতি", "स्क्रीन और floating logo की अनुमति", "Screen and floating logo access")) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        row(t("ফ্লোটিং লোগো দেখান/লুকান", "फ़्लोटिंग लोगो दिखाएँ/छिपाएँ", "Show/hide floating logo")) {
            val show = !prefs.getBoolean("bubble", true)
            prefs.edit().putBoolean("bubble", show).apply()
            Screen.me?.showBubble()
            say(if (show) t("লোগো দেখানো হচ্ছে", "लोगो दिख रहा है", "Logo is shown")
                else t("লোগো লুকানো হয়েছে", "लोगो छिपा दिया गया", "Logo is hidden"))
        }
        row("Gemini") { askKey() }
        row(t("নাম ডেকে জাগানো চালু/বন্ধ", "नाम से जगाना चालू/बंद", "Wake word on/off")) { toggleWake() }
        row(t("কণ্ঠ সেভ / মুছুন", "आवाज़ सेव / हटाएँ", "Save / remove voice")) { voiceSetup() }
        row(t("কণ্ঠ যাচাই চালু/বন্ধ", "आवाज़ की जाँच चालू/बंद", "Voice check on/off")) { voiceSwitch() }
        row(t("আমার ফাইল", "मेरी फ़ाइलें", "My files")) { projects() }
        row(t("Mira চালু/বন্ধ", "Mira चालू/बंद", "Mira on/off")) { toggleAgent() }
        row(t("কথা বলা চালু/বন্ধ", "बोलना चालू/बंद", "Speech on/off")) {
            prefs.edit().putBoolean("speak", !prefs.getBoolean("speak", true)).apply()
            say(if (prefs.getBoolean("speak", true)) t("চালু", "चालू", "On") else t("বন্ধ", "बंद", "Off"))
        }
        row(t("AI keys (मुफ़्त)", "AI keys (मुफ़्त)", "AI keys (free)")) { aiKeys() }
        row(t("अपडेट जाँचें", "अपडेट जाँचें", "Check for update")) { checkUpdate() }
        row(t("ऐप लॉक", "ऐप लॉक", "App lock")) { appLockSettings() }
        row(t("Connectors", "Connectors", "Connectors")) { connectorsMenu() }
        row(t("Metricool सेटअप", "Metricool सेटअप", "Metricool setup")) { metricoolSetup() }
        row(t("Metricool गाइड", "Metricool गाइड", "Metricool guide")) { showMetricoolGuide() }
        row(t("भविष्य के कनेक्टर", "भविष्य के कनेक्टर", "Future connectors")) { futureMenu() }
        row(t("নতুন বাতচিত (নতুন টেব)", "नई बातचीत (नया टैब)", "New chat (new tab)")) { newChat() }
        row(t("ইতিহাস দেখুন", "इतिहास देखें", "View history")) { showHistory() }
        row(t("লাইভ মুড", "लाइव मूड", "Live mood")) {
            pick(arrayOf(t("এজেন্ট", "एजेंट", "Agent"), t("চ্যাট", "चैट", "Chat"), t("মাই গার্লফ্রেন্ড", "माई गर्लफ्रेंड", "My girlfriend"))) {
                prefs.edit().putString("mood", arrayOf("agent", "chat", "companion")[it]).apply()
            }
        }
        row(t("टेक्स्ट से आवाज़", "टेक्स्ट से आवाज़", "Text to voice")) { textToVoiceDialog() }
        row(t("লাইভ বাতচিত", "लाइव बातचीत", "Live conversation")) { toggleLive() }
        row(t("ব্যাকগ্রাউন্ড ছবি বদলান", "बैकग्राउंड फ़ोटो बदलें", "Change background photo")) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 4)
        }
        row(t("ডিফল্ট বাকগ্রাউন্ড", "डिफ़ॉल्ट बैकग्राउंड", "Default background")) {
            prefs.edit().remove("bg").apply()
            say(t("ডিফল্ট ছবি লাগানো হলো", "डिफ़ॉल्ट फ़ोटो लगाई गई", "Default photo restored"))
        }
        return items
    }

    private fun settings(): View {
        val dp = resources.displayMetrics.density
        val items = settingItems()
        var openGroup: String? = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (40 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt())
            setBackgroundColor(Color.parseColor("#0E1440"))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun addRow(text: String, onTap: () -> Unit) {
            list.addView(Button(this).apply {
                this.text = text; isAllCaps = false; textSize = 17f; setTextColor(Color.WHITE)
                background = box("#2C2266", 16 * dp); setOnClickListener { onTap() }
            }, LinearLayout.LayoutParams(-1, (56 * dp).toInt()).apply { topMargin = (10 * dp).toInt() })
        }
        val search = EditText(this).apply {
            hint = t("सेटिंग खोजें…", "सेटिंग खोजें…", "Search settings…")
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#9AA8E8"))
            background = box("#1A2456", 16 * dp); setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            setSingleLine()
        }
        fun show() {
            list.removeAllViews()
            val q = search.text.toString().trim()
            if (q.isNotEmpty()) {
                items.filter { it.second.contains(q, ignoreCase = true) }.forEach { addRow(it.second) { it.third() } }
                return
            }
            val group = openGroup
            if (group == null) {
                settingGroups.forEach { g ->
                    val n = items.count { it.first == g }
                    if (n > 0) addRow("$g  ($n)") { openGroup = g; show() }
                }
            } else {
                addRow("← " + t("सब सेटिंग", "सभी सेटिंग", "All settings")) { openGroup = null; show() }
                items.filter { it.first == group }.forEach { addRow(it.second) { it.third() } }
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { show() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        root.addView(TextView(this).apply { text = "← " + t("वापस", "वापस", "Back"); textSize = 18f; setTextColor(Color.WHITE); setOnClickListener { draw() } })
        root.addView(TextView(this).apply { text = t("सेटिंग्स", "सेटिंग्स", "Settings"); textSize = 28f; setTextColor(Color.WHITE) })
        root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (16 * dp).toInt() })
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, -1))
        show()
        return root
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == 5) return scanDone()
        val uri = data?.data ?: return
        if (request == 4) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.edit().putString("bg", uri.toString()).apply()
            return draw()
        }
        if (request == 3) return importNote(uri)
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs.edit().putString("song", uri.toString()).apply()
    }

    // After 30 seconds with no instruction, Mira goes to sleep. Say the name again to wake her.
    private val idle = Handler(Looper.getMainLooper())
    private val sleepNow = Runnable {
        pending = null
        recognizer?.destroy()
        recognizer = null
        if (!isFinishing) moveTaskToBack(true)
    }
    private fun touchIdle() {
        idle.removeCallbacks(sleepNow)
        idle.postDelayed(sleepNow, 30_000L)
    }

    private fun toggleAgent() {
        val on = !prefs.getBoolean("on", true)
        prefs.edit().putBoolean("on", on).apply()
        if (!on) {
            prefs.edit().putBoolean("wake_was", Wake.running).apply()
            Wake.running = false
            stopService(Intent(this, Wake::class.java))
            idle.removeCallbacks(sleepNow)
            recognizer?.destroy()
            recognizer = null
            pending = null
        } else if (prefs.getBoolean("wake_was", false)) {
            startForegroundService(Intent(this, Wake::class.java))
        }
        Screen.me?.showBubble()
        say(if (on) t("চালু", "चालू", "On") else t("বন্ধ", "बंद", "Off"))
    }

    private fun toggleWake() {
        if (!prefs.getBoolean("on", true)) return say(t("আগে Mira চালু করুন", "पहले Mira चालू कीजिए", "Turn Mira on first"))
        if (Wake.running) {
            Wake.running = false
            stopService(Intent(this, Wake::class.java))
            say(t("বন্ধ", "बंद", "Off"))
        } else if (Screen.me == null || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0) {
            say(t("আগে মাইক ও অ্যাক্সেসিবিলিটি অনুমতি দিন", "पहले माइक और एक्सेसिबिलिटी की अनुमति दें", "Allow microphone and accessibility first"))
        } else {
            startForegroundService(Intent(this, Wake::class.java))
            say(t("চালু। আমার নাম বলুন।", "चालू। मेरा नाम बोलिए।", "On. Say my name."))
        }
    }

    override fun onResume() { super.onResume(); Wake.paused = true }

    private fun pick(items: Array<String>, chosen: (Int) -> Unit) {
        AlertDialog.Builder(this).setItems(items) { _, i -> chosen(i) }.show()
    }

    override fun onStop() { lastAnswer = null; afterSpeech = null; Wake.paused = false; fromWake = false; recognizer?.destroy(); recognizer = null; pending = null; super.onStop() }
    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
