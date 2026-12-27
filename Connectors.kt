package com.example.mira

import android.app.AlertDialog
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

// A connector is any OpenAI-style chat API the user adds. Its key is kept in the "ai" store, as with the built-in ones.
data class Conn(val id: String, val name: String, val url: String, val model: String, val on: Boolean)

fun MainActivity.loadConns(): MutableList<Conn> {
    val a = JSONArray(getSharedPreferences("conn", 0).getString("list", "[]") ?: "[]")
    return (0 until a.length()).map {
        val o = a.getJSONObject(it)
        Conn(o.getString("id"), o.getString("name"), o.getString("url"), o.optString("model"), o.optBoolean("on", true))
    }.toMutableList()
}

fun MainActivity.saveConns(list: List<Conn>) {
    val a = JSONArray()
    list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("model", it.model).put("on", it.on)) }
    getSharedPreferences("conn", 0).edit().putString("list", a.toString()).apply()
}

// Turned-on connectors, in the same form the AI question uses
fun MainActivity.customProviders(): List<Provider> =
    loadConns().filter { it.on && it.url.isNotBlank() }.map { Provider(it.id, it.name, it.url, it.model) }

// Connectors screen: built-in keys, the Gemini key, and the user's own connectors
fun MainActivity.connectorsMenu() {
    val list = loadConns()
    val items = mutableListOf(
        t("+ নতুন connector", "+ नया connector", "+ New connector"),
        t("AI keys (Groq, OpenRouter, NVIDIA)", "AI keys (Groq, OpenRouter, NVIDIA)", "AI keys (Groq, OpenRouter, NVIDIA)"),
        t("Gemini key", "Gemini key", "Gemini key")
    )
    list.forEach { items.add((if (it.on) "● " else "○ ") + it.name) }
    AlertDialog.Builder(this)
        .setTitle("Connectors")
        .setItems(items.toTypedArray()) { _, i ->
            when (i) {
                0 -> editConn(null)
                1 -> aiKeys()
                2 -> askKey()
                else -> {
                    val c = list[i - 3]
                    AlertDialog.Builder(this)
                        .setItems(arrayOf(if (c.on) t("बंद करें", "बंद करें", "Turn off") else t("चालू करें", "चालू करें", "Turn on"),
                            t("बदलें / हटाएँ", "बदलें / हटाएँ", "Edit / remove"))) { _, k ->
                            if (k == 0) {
                                saveConns(loadConns().map { if (it.id == c.id) it.copy(on = !c.on) else it })
                                connectorsMenu()
                            } else editConn(c)
                        }.show()
                }
            }
        }.show()
}

fun MainActivity.editConn(c: Conn?) {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 0) }
    val name = EditText(this).apply { hint = t("नाम", "नाम", "Name"); setText(c?.name.orEmpty()) }
    val url = EditText(this).apply { hint = "https://.../chat/completions"; setText(c?.url.orEmpty()) }
    val model = EditText(this).apply { hint = "model"; setText(c?.model.orEmpty()) }
    val key = EditText(this).apply {
        hint = "API key"
        setText(if (c != null) getSharedPreferences("ai", 0).getString("${c.id}_key", "") else "")
    }
    listOf(name, url, model, key).forEach { box.addView(it) }
    val dialog = AlertDialog.Builder(this)
        .setTitle(c?.name ?: t("नया connector", "नया connector", "New connector"))
        .setView(box)
        .setPositiveButton(t("सेव", "सेव", "Save")) { _, _ ->
            val id = c?.id ?: ("c" + System.currentTimeMillis())
            val rest = loadConns().filter { it.id != id }.toMutableList()
            rest.add(Conn(id, name.text.toString().trim().ifBlank { "Connector" }, url.text.toString().trim(),
                model.text.toString().trim(), c?.on ?: true))
            saveConns(rest)
            getSharedPreferences("ai", 0).edit().putString("${id}_key", key.text.toString().trim()).apply()
            connectorsMenu()
        }
        .setNegativeButton("✗", null)
    if (c != null) dialog.setNeutralButton(t("हटाएँ", "हटाएँ", "Remove")) { _, _ ->
        saveConns(loadConns().filter { it.id != c.id })
        connectorsMenu()
    }
    dialog.show()
}

// Apps that will be connected later (Pixalera and others). Switching one on only marks it for now.
val futureConnectors = listOf("Pixalera", "YouTube", "Facebook", "Instagram", "TikTok", "Gmail", "Google Calendar", "GitHub")

fun MainActivity.futureMenu() {
    val flags = getSharedPreferences("future", 0)
    AlertDialog.Builder(this)
        .setTitle(t("भविष्य के कनेक्टर", "भविष्य के कनेक्टर", "Future connectors"))
        .setItems(futureConnectors.map { n -> (if (flags.getBoolean(n, false)) "● " else "○ ") + n }.toTypedArray()) { _, i ->
            val n = futureConnectors[i]
            val on = flags.getBoolean(n, false)
            AlertDialog.Builder(this)
                .setTitle(n)
                .setMessage(t("यह अभी तैयार नहीं है। इसके लिए API या login की जानकारी चाहिए।",
                    "यह अभी तैयार नहीं है। इसके लिए API या login की जानकारी चाहिए।",
                    "This is not ready yet. It needs its API or login details."))
                .setPositiveButton(if (on) t("बंद", "बंद", "Off") else t("चालू", "चालू", "On")) { _, _ ->
                    flags.edit().putBoolean(n, !on).apply()
                    futureMenu()
                }
                .setNegativeButton("✗", null).show()
        }.show()
}
