package com.example.mira

import android.app.AlertDialog
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Metricool: schedule a post with a public video link, after the user says yes.
// NOTE: the request shape here follows Metricool's public guides. Check it against the official API docs before real use.

private fun MainActivity.mc() = getSharedPreferences("metricool", 0)

fun MainActivity.metricoolSetup() {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 0) }
    val token = EditText(this).apply { hint = "API token"; setText(mc().getString("token", "")) }
    val user = EditText(this).apply { hint = "userId"; setText(mc().getString("user", "")) }
    val blog = EditText(this).apply { hint = "blogId (brand)"; setText(mc().getString("blog", "")) }
    listOf(token, user, blog).forEach { box.addView(it) }
    AlertDialog.Builder(this).setTitle("Metricool")
        .setView(box)
        .setPositiveButton(t("सेव", "सेव", "Save")) { _, _ ->
            mc().edit().putString("token", token.text.toString().trim())
                .putString("user", user.text.toString().trim())
                .putString("blog", blog.text.toString().trim()).apply()
        }
        .setNegativeButton("✗", null).show()
}

fun MainActivity.showMetricoolGuide() {
    AlertDialog.Builder(this).setTitle("Metricool")
        .setMessage(
            "1. Metricool में Advanced या Custom plan लें।\n" +
            "2. Account Settings > API में token बनाएँ।\n" +
            "3. Brand का blogId और अपना userId लें।\n" +
            "4. ऐप में Metricool सेटअप में ये तीनों डालें।\n" +
            "5. वीडियो को किसी सार्वजनिक link पर रखें।\n" +
            "6. बोलें: \"Metricool पर शेड्यूल करो [caption] [link]\"।\n" +
            "7. Mira पूरा विवरण सुनाकर \"हाँ\" पूछेगी।")
        .setPositiveButton("OK", null).show()
}

// Parses "Metricool पर शेड्यूल करो <caption> <link>" and asks before sending
fun MainActivity.metricoolFromVoice(heard: String) {
    val token = mc().getString("token", "").orEmpty()
    if (token.isBlank()) return say(t("पहले Metricool सेटअप कीजिए", "पहले Metricool सेटअप कीजिए", "Set up Metricool first"))
    val link = Regex("https?://\\S+").find(heard)?.value
        ?: return say(t("वीडियो का link बताइए", "वीडियो का link बताइए", "Say the video link"))
    val s = heard.lowercase()
    val networks = listOf("tiktok", "facebook", "youtube", "instagram").filter { s.contains(it) }
        .ifEmpty { listOf("tiktok", "facebook", "youtube") }
    val caption = heard.replace(link, "")
        .replace(Regex("(?i)metricool|मेट्रिकल|मेट्रीकल|पर|शेड्यूल करो|शेड्यूल|schedule", ), "")
        .trim()
    val whenIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Kolkata") }
        .format(Date(System.currentTimeMillis() + 60 * 60 * 1000L))
    pending = {
        AlertDialog.Builder(this).setTitle(t("पक्का करें", "पक्का करें", "Confirm"))
            .setMessage("${networks.joinToString(", ")}\n\n$caption\n$link")
            .setPositiveButton(t("भेजो", "भेजो", "Send")) { _, _ ->
                Thread {
                    val ok = runCatching { sendMetricool(token, caption, link, networks, whenIso) }.getOrDefault(false)
                    runOnUiThread { done(ok) }
                }.start()
            }
            .setNegativeButton(t("रद्द", "रद्द", "Cancel"), null).show()
        true
    }
    pending = {
        Thread {
            val ok = runCatching { sendMetricool(token, caption, link, networks, whenIso) }.getOrDefault(false)
            runOnUiThread { done(ok) }
        }.start()
        true
    }
    say(t("${networks.joinToString(", ")} पर शेड्यूल करूँ? (एक घंटे बाद)", "${networks.joinToString(", ")} पर शेड्यूल करूँ? (एक घंटे बाद)", "Schedule to ${networks.joinToString(", ")} in one hour?"), true)
}

private fun MainActivity.sendMetricool(token: String, caption: String, link: String, networks: List<String>, whenIso: String): Boolean {
    val user = mc().getString("user", "").orEmpty()
    val blog = mc().getString("blog", "").orEmpty()
    val body = JSONObject()
        .put("text", caption)
        .put("providers", JSONArray().apply { networks.forEach { put(JSONObject().put("network", it)) } })
        .put("publicationDate", JSONObject().put("dateTime", whenIso).put("timezone", "Asia/Kolkata"))
        .put("media", JSONArray().put(link))
        .put("autoPublish", true)
    val url = URL("https://app.metricool.com/api/v2/scheduler/posts?userId=$user&blogId=$blog")
    val c = url.openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 30000
    c.doOutput = true
    c.requestMethod = "POST"
    c.setRequestProperty("X-Mc-Auth", token)
    c.setRequestProperty("Content-Type", "application/json")
    c.outputStream.use { it.write(body.toString().toByteArray()) }
    return c.responseCode in 200..299
}
