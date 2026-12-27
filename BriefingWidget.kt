package com.example.mira

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Home-screen widget: date, open tasks and the last note. Reads the same offline store as the lists.
class BriefingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val lists = context.getSharedPreferences("lists", 0)
        val todo = JSONArray(lists.getString("todo", "[]") ?: "[]")
        val notes = JSONArray(lists.getString("notes", "[]") ?: "[]")
        var open = 0
        for (i in 0 until todo.length()) if (!todo.getJSONObject(i).getBoolean("done")) open++
        val last = if (notes.length() > 0) notes.getJSONObject(notes.length() - 1).getString("t") else "—"
        val date = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date())
        val text = "$date\nबाकी काम: $open\nआख़िरी नोट: ${last.take(80)}"
        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_briefing)
            views.setTextViewText(R.id.widget_text, text)
            manager.updateAppWidget(id, views)
        }
    }
}
