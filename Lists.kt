package com.example.mira

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Offline lists kept on the phone only: to-do, notes and expenses.
private fun MainActivity.lists() = getSharedPreferences("lists", 0)
private fun MainActivity.readArr(k: String) = JSONArray(lists().getString(k, "[]") ?: "[]")
private fun MainActivity.writeArr(k: String, a: JSONArray) { lists().edit().putString(k, a.toString()).apply() }
private fun JSONArray.items(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun nowText() = SimpleDateFormat("HH:mm", Locale.US).format(Date())

fun MainActivity.todoAdd(text: String) {
    if (text.isBlank()) return say(t("क्या जोड़ना है?", "क्या जोड़ना है?", "What should I add?"))
    val a = readArr("todo")
    a.put(JSONObject().put("t", text).put("done", false))
    writeArr("todo", a)
    say(t("काम जोड़ दिया", "काम जोड़ दिया", "Added to your list"))
}

fun MainActivity.todoRead(): String {
    val open = readArr("todo").items().filter { !it.getBoolean("done") }
    return if (open.isEmpty()) t("कोई काम बाकी नहीं", "कोई काम बाकी नहीं", "No open tasks")
    else open.mapIndexed { i, o -> "${i + 1}. ${o.getString("t")}" }.joinToString(". ")
}

fun MainActivity.todoDone(text: String) {
    val a = readArr("todo")
    val items = a.items()
    val hit = items.firstOrNull { !it.getBoolean("done") && it.getString("t").contains(text.trim(), ignoreCase = true) }
    if (hit == null) return say(t("ऐसा काम नहीं मिला", "ऐसा काम नहीं मिला", "No such task"))
    hit.put("done", true)
    writeArr("todo", a)
    say(t("पूरा हुआ", "पूरा हुआ", "Marked done"))
}

fun MainActivity.noteAdd(text: String) {
    if (text.isBlank()) return say(t("क्या नोट करूँ?", "क्या नोट करूँ?", "What should I note?"))
    val a = readArr("notes")
    a.put(JSONObject().put("t", text).put("at", "${today()} ${nowText()}"))
    writeArr("notes", a)
    say(t("नोट कर लिया", "नोट कर लिया", "Noted"))
}

fun MainActivity.noteRead(): String {
    val last = readArr("notes").items().takeLast(3)
    return if (last.isEmpty()) t("कोई नोट नहीं", "कोई नोट नहीं", "No notes")
    else last.joinToString(". ") { it.getString("t") }
}

fun MainActivity.expenseAdd(rest: String) {
    val amount = Regex("\\d+(\\.\\d+)?").find(rest)?.value?.toDoubleOrNull()
        ?: return say(t("रकम बताइए", "रकम बताइए", "Say the amount"))
    val what = rest.replace(Regex("\\d+(\\.\\d+)?"), "").trim()
    val a = readArr("expenses")
    a.put(JSONObject().put("amt", amount).put("what", what).put("day", today()))
    writeArr("expenses", a)
    say(t("$amount खर्च लिख लिया", "$amount खर्च लिख लिया", "Recorded $amount"))
}

fun MainActivity.expenseToday(): String {
    val todays = readArr("expenses").items().filter { it.getString("day") == today() }
    val total = todays.sumOf { it.getDouble("amt") }
    return t("आज का खर्च $total", "आज का खर्च $total", "Today's spending is $total")
}

// Morning-style summary: date, time, open tasks, today's spending, last note
fun MainActivity.briefing(): String {
    val date = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())
    val openCount = readArr("todo").items().count { !it.getBoolean("done") }
    return "$date, ${nowText()}. " +
        t("बाकी काम $openCount", "बाकी काम $openCount", "$openCount open tasks") + ". " +
        expenseToday() + ". " +
        t("आख़िरी नोट: ${noteRead().substringBefore('.')}", "आख़िरी नोट: ${noteRead().substringBefore('.')}", "Last note: ${noteRead().substringBefore('.')}")
}
