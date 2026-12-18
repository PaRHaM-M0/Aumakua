package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.engine.PinterestRss
import com.aumakua.app.engine.ServiceLinks
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinterestRssTest {
    @Test fun preservesFeedLimitsAndDoesNotInventOriginals() {
        val feed = PinterestRss.parse("""<rss><channel><title>Crafts</title>
          <item><link>https://www.pinterest.com/pin/123/</link><description><![CDATA[&lt;img src=&quot;https://i.pinimg.com/236x/a.jpg?x=1&amp;amp;y=2&quot;&gt;]]></description></item>
          <item><link>https://www.pinterest.com/pin/124/</link><description>video without image</description></item>
          <item><link>https://www.pinterest.com/pin/125/</link><description><![CDATA[<img src="https://i.pinimg.com.evil.example/a.jpg">]]></description></item>
        </channel></rss>""")
        assertEquals(3, feed.listed)
        assertEquals(2, feed.missing)
        assertEquals("https://i.pinimg.com/236x/a.jpg?x=1&y=2", feed.entries.single().image)
        assertEquals("https://www.pinterest.com/Parhamofficial/cool-crafts.rss",
            PinterestRss.rssUrl(ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!))
    }
    @Test fun opaqueGuestRssPinsUseServedImagesWithoutNumericPinResource() {
        val url = "https://www.pinterest.com/pin/e1_ABCDEFGHIJKLMNOPQRSTUV/"
        val feed = PinterestRss.parse("""<rss><channel><title>Crafts</title><item>
            <link>$url</link><description><![CDATA[<img src="https://i.pinimg.com/236x/a.jpg">]]></description>
            </item></channel></rss>""")
        assertEquals(1, feed.entries.size)
        assertEquals(url, feed.entries.single().pin)
        assertEquals(0, feed.missing)
        assertNull(PinterestRss.pinUrl("https://www.pinterest.com.evil.example/pin/e1_ABCDEFGHIJKLMNOPQRSTUV/"))
        assertNull(PinterestRss.pinUrl("https://user@www.pinterest.com/pin/e1_ABCDEFGHIJKLMNOPQRSTUV/"))
        assertNull(PinterestRss.pinUrl("https://www.pinterest.com/pin/e1_short/"))
    }
    @Test fun rejectsExternalEntitiesAndNonFeeds() {
        for (xml in listOf("<!DOCTYPE rss [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><rss/>", "<html/>")) {
            assertTrue(runCatching { PinterestRss.parse(xml) }.isFailure)
        }
        assertFalse(PinterestRss.imageUrl("https://user@i.pinimg.com/a.jpg"))
        assertFalse(PinterestRss.imageUrl("http://i.pinimg.com/a.jpg"))
    }
}
