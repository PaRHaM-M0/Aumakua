package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NotesParserTest {
    @Test fun `only target authorized note is selected`() {
        val root = JSONObject("""{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[
            {"inbox_tray_item_id":"1","note_dict":{"author_id":"123","text":"hello"}},
            {"inbox_tray_item_id":"2","note_dict":{"author":{"pk":"456"},"text":"other"}}
        ]}}}""")
        assertEquals("1:hello", NotesParser.snapshot(root, "123"))
        assertEquals("", NotesParser.snapshot(root, "789"))
    }
    @Test(expected = AppError.Unknown::class)
    fun `missing tray is an error not a successful empty baseline`() {
        NotesParser.snapshot(JSONObject("""{"data":{}}"""), "123")
    }
    @Test fun `new note notifies but expired note does not`() {
        assertEquals(listOf("notes"), WatchOptions.changes("""{"notes":""}""", """{"notes":"1:hello"}""", "notes"))
        assertTrue(WatchOptions.changes("""{"notes":"1:hello"}""", """{"notes":""}""", "notes").isEmpty())
    }
}
