package com.aumakua.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.webkit.WebResourceResponse
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.engine.*
import com.aumakua.app.ui.browser.InstagramBrowserGateway
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Offline integration, not a real Instagram account: real Chromium -> SessionApi ->
 * image/video selection -> resumable file transfer -> media validation -> MediaStore.
 * All remote responses are fixtures; no account credentials leave this device.
 */
@RunWith(AndroidJUnit4::class)
class StoryHighlightPipelineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val user = """{"pk":"1428711664","username":"realrudyreyes","is_private":false}"""
    private val image = """{"pk":"4051383904723512573","id":"4051383904723512573_1428711664","media_type":1,"user":$user,"image_versions2":{"candidates":[{"url":"https://cdn.invalid/story.png?sig=unchanged","width":64,"height":64}]}}"""
    private val video = """{"pk":"3990429674982398820","media_type":2,"user":$user,"image_versions2":{"candidates":[{"url":"https://cdn.invalid/poster.png","width":64,"height":64}]},"video_versions":[{"url":"https://cdn.invalid/story.mp4?sig=unchanged","width":64,"height":64}]}"""

    private fun fixture(action: (SessionApi, List<String>) -> Unit) {
        val store = SessionStore(context)
        val before = store.get()
        val names = CopyOnWriteArrayList<String>()
        try {
            store.save(SessionStore.Session("fixture", "999", mapOf("sessionid" to "SYNTHETIC_ONLY")))
            val responses = JSONObject()
                // Deliberately omit privacy in the search hit: the profile query must establish it.
                .put("PolarisSearchBoxRefetchableQuery", JSONObject("""{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"1428711664","username":"realrudyreyes"}}]}}}"""))
                .put("PolarisProfilePageContentQuery", JSONObject("""{"data":{"user":$user}}"""))
                .put("PolarisProfileStoryHighlightsTrayContentQuery", JSONObject("""{"data":{"highlights":{"edges":[{"node":{"id":"highlight:18149629162594703","title":"Fixture","cover_media":{"cropped_image_version":{"url":"https://cdn.invalid/poster.png"}}}}]}}}"""))
            val html = """<html><body><script>
                const fixtures=$responses;
                window.require=function(name){if(name==='DTSGInitialData')return {token:'FAKE_DTSG'};throw new Error('absent');};
                window.fetch=async function(url,options){
                    if(url==='/api/v1/accounts/edit/web_form_data/')return new Response('{"user":{"pk":"999","username":"fixture"}}',{status:200});
                    if(url!=='/api/graphql')throw new Error('Unexpected fixture request');
                    const form=new URLSearchParams(options.body), name=form.get('fb_api_req_friendly_name');
                    const vars=JSON.parse(form.get('variables'));
                    if(name==='PolarisStoriesV3ReelPageStandaloneQuery') {
                        const id=vars.reel_ids_arr[0];
                        return new Response(JSON.stringify({data:{xdt_api__v1__feed__reels_media:{reels_media:[{id:id,user:$user,items:[$image,$video]}]}}}),{status:200});
                    }
                    if(!fixtures[name])throw new Error('Unexpected operation');
                    return new Response(JSON.stringify(fixtures[name]),{status:200});
                };
                </script></body></html>"""
            val gateway = InstagramBrowserGateway(context, store, intercept = { request ->
                assertEquals("www.instagram.com", request.url.host)
                assertFalse(request.url.path.orEmpty().startsWith("/stories/"))
                WebResourceResponse("text/html", "UTF-8", 200, "Fixture", emptyMap(), html.byteInputStream())
            })
            val api = SessionApi(store, publicAccountEnabled = { true },
                accountWebRequest = { throw AssertionError("No native account cookie replay") },
                accountGet = { _, _ -> throw AssertionError("No legacy native identity/media API") },
                accountGraph = { id, name, vars, referer ->
                    names += name.orEmpty()
                    gateway.graph(id, name, vars, referer)
                })
            action(api, names)
        } finally { if (before == null) store.clear() else store.save(before) }
    }

    @Test fun usernameDiscoversBothCollectionsAndDownloadsImagesAndVideos() = fixture { api, names ->
        val profile = api.profileByUsername("realrudyreyes")
        assertEquals(profile.id, api.enrichProfile(profile).id)
        val stories = api.activeStories("realrudyreyes")
        assertEquals(2, stories.size)
        assertEquals("18149629162594703", api.highlights("realrudyreyes").single().id)
        val highlights = api.highlightMedia("18149629162594703")
        assertEquals(2, highlights.size)
        val storyPosts = stories.map { api.storyAsPost("realrudyreyes", it) }
        assertTrue(storyPosts.all { LinkParser.parse(it.permalink) is LinkParser.Parsed.Story })
        assertTrue(highlights.all { LinkParser.parse(it.permalink) is LinkParser.Parsed.Highlight })
        assertEquals(listOf("PolarisSearchBoxRefetchableQuery", "PolarisProfilePageContentQuery"), names.take(2))
        assertTrue(LinkParser.sameMediaId(stories.first().mediaId, "4051383904723512573_1428711664"))
        transferAndVerify(stories.map { api.storyAsPost("realrudyreyes", it) } + highlights)
    }

    @Test fun canonicalHighlightWithoutOwnerSuffixResolvesOwnerAndDownloadsWholeCollection() = fixture { api, names ->
        val parsed = LinkParser.parse("https://www.instagram.com/stories/highlights/18149629162594703/") as LinkParser.Parsed.Highlight
        assertNull(parsed.ownerId)
        val posts = api.highlightMedia(parsed.highlightId)
        assertEquals(2, posts.size)
        assertEquals("PolarisStoriesV3ReelPageStandaloneQuery", names.first())
        assertEquals("PolarisProfilePageContentQuery", names[1])
        assertTrue(posts.all { it.ownerUsername == "realrudyreyes" })
        transferAndVerify(posts)
    }

    @Test fun exactSharedHighlightUsesOwnerHintButDoesNotFilterOutOtherItems() = fixture { api, _ ->
        val parsed = LinkParser.parse("https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MTQ5NjI5MTYyNTk0NzAz?story_media_id=3990429674982398820_1428711664&bqrl=dW1rMjQzMWp0YTkz") as LinkParser.Parsed.Highlight
        val posts = api.highlightMedia(parsed.highlightId, parsed.ownerId)
        assertEquals(2, posts.size)
        assertTrue(posts.any { LinkParser.sameMediaId(it.mediaId, parsed.mediaId) })
        transferAndVerify(posts)
    }

    private fun transferAndVerify(posts: List<PostInfo>) {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val png = java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        val mp4 = InstrumentationRegistry.getInstrumentation().context.assets.open("story-fixture.mp4").use { it.readBytes() }
        val requested = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            assertEquals("cdn.invalid", req.url.host)
            assertNull("Never send account cookies to a media host", req.header("Cookie"))
            assertEquals("unchanged", req.url.queryParameter("sig"))
            requested += req.url.toString()
            val video = req.url.encodedPath.endsWith(".mp4")
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body((if (video) mp4 else png).toResponseBody((if (video) "video/mp4" else "image/png").toMediaType())).build()
        }.build()
        val directory = File(context.cacheDir, "story-pipeline-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val downloader = MediaDownloader(context)
        try {
            posts.forEachIndexed { index, post ->
                val item = post.items.single()
                val url = if (item.isVideo) item.videoVariants.single().url else item.imageUrl!!
                val target = File(directory, "$index.${if (item.isVideo) "mp4" else "png"}")
                ResumableFile.download(client, url, target)
                assertArrayEquals(if (item.isVideo) mp4 else png, target.readBytes())
                if (item.isVideo) {
                    val extractor = MediaExtractor()
                    try { extractor.setDataSource(target.path); assertTrue(extractor.trackCount > 0)
                        assertTrue(extractor.getTrackFormat(0).getString("mime")!!.startsWith("video/"))
                    } finally { extractor.release() }
                } else {
                    val decoded = BitmapFactory.decodeFile(target.path)
                    assertNotNull(decoded); assertEquals(64, decoded.width); decoded.recycle()
                }
                val (uri, output) = downloader.openOutput("pipeline-${java.util.UUID.randomUUID()}.${target.extension}", if (item.isVideo) "video/mp4" else "image/png", post.ownerUsername)
                try {
                    output.use { out -> target.inputStream().use { it.copyTo(out) } }
                    downloader.commit(uri)
                    assertArrayEquals(target.readBytes(), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
                } finally { downloader.discard(uri) }
            }
            assertEquals(posts.size, requested.size)
        } finally { directory.deleteRecursively(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
    }
}
