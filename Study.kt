package com.example.mira

import org.json.JSONArray
import org.json.JSONObject

// Flashcards kept on the phone. "कार्ड जोड़ो सवाल = जवाब", "कार्ड पूछो", "जवाब बताओ"
private fun MainActivity.cards() = getSharedPreferences("study", 0)
private fun MainActivity.cardList(): JSONArray = JSONArray(cards().getString("cards", "[]") ?: "[]")
private fun MainActivity.saveCards(a: JSONArray) { cards().edit().putString("cards", a.toString()).apply() }

fun MainActivity.cardAdd(text: String) {
    val parts = text.split("=", limit = 2).map { it.trim() }
    if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank())
        return say(t("ऐसे बोलिए: सवाल = जवाब", "ऐसे बोलिए: सवाल = जवाब", "Say it as: question = answer"))
    val a = cardList()
    a.put(JSONObject().put("q", parts[0]).put("a", parts[1]))
    saveCards(a)
    say(t("कार्ड जोड़ दिया", "कार्ड जोड़ दिया", "Card added"))
}

fun MainActivity.cardAsk() {
    val a = cardList()
    if (a.length() == 0) return say(t("कोई कार्ड नहीं", "कोई कार्ड नहीं", "No cards yet"))
    val i = cards().getInt("pos", 0) % a.length()
    cards().edit().putInt("pos", i + 1).apply()
    say(a.getJSONObject(i).getString("q"))
}

fun MainActivity.cardAnswer() {
    val a = cardList()
    if (a.length() == 0) return say(t("कोई कार्ड नहीं", "कोई कार्ड नहीं", "No cards yet"))
    val i = (cards().getInt("pos", 1) - 1).coerceIn(0, a.length() - 1)
    say(a.getJSONObject(i).getString("a"))
}
