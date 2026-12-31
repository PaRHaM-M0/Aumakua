package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.engine.PinterestPublic
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on Android's actual org.json, not the JVM replacement. No network. */
@RunWith(AndroidJUnit4::class)
class PinterestPayloadTest {
    @Test fun appVersionComesFromServedPageNotGuessedConstant() {
        assertEquals("abc-123", PinterestPublic.parseAppVersion("""<script id="__PWS_DATA__" type="application/json">{"appVersion":"abc-123"}</script>"""))
        assertNull(PinterestPublic.parseAppVersion("<html/>"))
    }

    @Test fun explicitNullWidgetMetadataDoesNotHideOrdinaryImage() {
        val pin = JSONObject("""{"id":"1","is_video":false,"story_pin_data":{"id":null},"embed":{"src":null},
            "images":{"564x":{"url":"https://i.pinimg.com/564x/a.jpg","width":564,"height":564}}}""")
        val media = PinterestPublic.parseFeedMedia(pin, "1")!!.single()
        assertFalse(media.isVideo)
        assertEquals("https://i.pinimg.com/564x/a.jpg", media.directUrl)
        assertNull(PinterestPublic.parseFeedMedia(pin.put("is_video", true), "1"))
        pin.put("is_video", false).put("story_pin_data", JSONObject().put("id", "real-story"))
        assertNull(PinterestPublic.parseFeedMedia(pin, "1"))
    }
}
