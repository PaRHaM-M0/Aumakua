package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

object NotesParser {
    fun snapshot(root: JSONObject, userId: String): String {
        if (root.has("errors")) throw AppError.Unknown("Instagram Notes query failed")
        val data = root.optJSONObject("data") ?: throw AppError.Unknown("Missing Notes data")
        val tray = data.keys().asSequence().mapNotNull { data.optJSONObject(it) }
            .firstOrNull { it.has("inbox_tray_items") } ?: throw AppError.Unknown("Missing Notes tray")
        val items = tray.optJSONArray("inbox_tray_items") ?: throw AppError.Unknown("Missing Notes items")
        val visible = mutableListOf<String>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val note = item.optJSONObject("note_dict") ?: continue
            val author = note.optJSONObject("author")
            val id = note.optString("author_id").ifBlank { author?.optString("pk").orEmpty() }
                .ifBlank { author?.optString("id").orEmpty() }
            if (id != userId) continue
            visible.add(note.optString("note_id").ifBlank { item.optString("inbox_tray_item_id") }
                .ifBlank { item.optString("id") } + ":" + note.optString("text"))
        }
        return visible.sorted().joinToString("\n")
    }
}
