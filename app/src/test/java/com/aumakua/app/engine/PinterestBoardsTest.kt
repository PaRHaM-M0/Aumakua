package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PinterestBoardsTest {
    @Test fun `section enumeration uses independent pagination and annotates without duplicate pins`() = runBlocking {
        val calls = mutableListOf<String>()
        val result = PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
            resource = { name, options ->
                calls += name
                when (name) {
                    "Board" -> JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 2).put("section_count", 1))
                    "BoardSections" -> JSONObject().put("data", JSONArray().put(JSONObject().put("id", "456").put("title", "Pictures").put("pin_count", 1)))
                    "BoardFeed" -> {
                        assertEquals(50, options.getInt("page_size"))
                        assertTrue(options.getBoolean("filter_section_pins"))
                        assertEquals("default", options.getString("sort"))
                        assertEquals("default", options.getString("layout"))
                        assertEquals(0, options.getJSONArray("bookmarks").length())
                        JSONObject().put("data", JSONArray().put(pin(1)).put(pin(2)))
                    }
                    "BoardSectionPins" -> {
                        assertEquals("456", options.getString("section_id"))
                        assertEquals(50, options.getInt("page_size"))
                        assertEquals(0, options.getJSONArray("bookmarks").length())
                        JSONObject().put("data", JSONArray().put(pin(2)))
                    }
                    else -> error("Unexpected resource")
                }
            }, video = { error("Images already served") })
        assertEquals(2, result.size)
        assertTrue(result.all { it.collectionExpected == 2L })
        assertEquals(1, result.count { it.collectionSection == "Pictures" })
        assertTrue(result.all { it.collectionSectionCount == 1 && it.collectionSectionPages == 1 })
        assertTrue(result.all { it.collectionSectionCursors == 0 && it.collectionFeedPages == 2 && it.collectionFeedCursors == 0 })
        assertTrue("BoardSectionPins" in calls)
    }

    @Test fun `section feed fills a missing board feed item to match the board-wide count`() = runBlocking {
        val result = PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
            resource = { name, _ -> when (name) {
                "Board" -> JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 2).put("section_count", 1))
                "BoardSections" -> JSONObject().put("data", JSONArray().put(JSONObject()
                    .put("id", "456").put("title", "Pictures").put("pin_count", 1)))
                "BoardFeed" -> JSONObject().put("data", JSONArray().put(pin(1)))
                "BoardSectionPins" -> JSONObject().put("data", JSONArray().put(pin(2)))
                else -> error("Unexpected resource")
            } }, video = { error("Images already served") })
        assertEquals(2, result.size)
        assertTrue(result.all { it.collectionExpected == 2L })
        assertEquals(1, result.count { it.collectionSection == "Pictures" })
    }

    @Test fun `duplicate identity across individually complete feeds cannot hide a missing archive item`() = runBlocking {
        try {
            PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
                resource = { name, _ -> when (name) {
                    "Board" -> JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 2).put("section_count", 1))
                    "BoardSections" -> JSONObject().put("data", JSONArray().put(JSONObject()
                        .put("id", "456").put("title", "Pictures").put("pin_count", 1)))
                    "BoardFeed", "BoardSectionPins" -> JSONObject().put("data", JSONArray().put(pin(1)))
                    else -> error("Unexpected resource")
                } }, video = { error("Images already served") })
            fail("Per-feed counts must not conceal a duplicate identity across feeds")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-incomplete:expected=2:"))
            assertTrue(e.stage.contains("seen=1"))
        }
    }

    @Test fun `small unsectioned board counter change is accepted only after widget identity confirmation`() = runBlocking {
        var boardReads = 0
        var widgetChecks = 0
        val result = PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
            resource = { name, _ -> when (name) {
                "Board" -> {
                    boardReads++
                    JSONObject().put("data", JSONObject().put("id", "123")
                        .put("pin_count", if (boardReads == 1) 2 else 1).put("section_count", 0))
                }
                "BoardFeed" -> JSONObject().put("data", JSONArray().put(pin(1))).put("bookmark", "-end-")
                else -> error("Unexpected resource $name")
            } },
            video = { error("Served image should not need extractor") },
            supplement = { boardId, expected, feed ->
                widgetChecks++
                assertEquals("123", boardId)
                assertEquals(1L, expected)
                assertEquals(1, feed.map { it.id.substringBefore(':') }.distinct().size)
                listOf(PinterestPublic.parseFeedMedia(pin(1), "1")!!.single()
                    .copy(sourceUrl = "https://www.pinterest.com/pin/1/"))
            })
        assertEquals(2, boardReads)
        assertEquals(1, widgetChecks)
        assertEquals(1, result.size)
        assertEquals(1L, result.single().collectionExpected)
    }

    @Test fun `refreshed board count without matching widget identities still fails closed`() = runBlocking {
        try {
            var boardReads = 0
            PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
                resource = { name, _ -> when (name) {
                    "Board" -> {
                        boardReads++
                        JSONObject().put("data", JSONObject().put("id", "123")
                            .put("pin_count", if (boardReads == 1) 2 else 1).put("section_count", 0))
                    }
                    "BoardFeed" -> JSONObject().put("data", JSONArray().put(pin(1))).put("bookmark", "-end-")
                    else -> error("Unexpected resource $name")
                } },
                video = { error("Served image should not need extractor") },
                supplement = { _, _, _ ->
                    listOf(PinterestPublic.parseFeedMedia(pin(9), "9")!!.single()
                        .copy(sourceUrl = "https://www.pinterest.com/pin/9/"))
                })
            fail("A widget listing with different pin identities must not confirm the changed count")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-incomplete:expected=1:seen=1"))
        }
    }

    @Test fun `section cursors paginate independently and incomplete sections fail closed`() = runBlocking {
        val cursors = mutableListOf<String>()
        val result = PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
            resource = { name, options -> when (name) {
                "Board" -> JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 2).put("section_count", 1))
                "BoardSections" -> JSONObject().put("data", JSONArray().put(JSONObject().put("id", "456").put("title", "Art").put("pin_count", 2)))
                "BoardFeed" -> JSONObject().put("data", JSONArray())
                "BoardSectionPins" -> {
                    val bookmarks = options.optJSONArray("bookmarks")
                    val cursor = bookmarks?.takeIf { it.length() > 0 }?.getString(0).orEmpty()
                    cursors += cursor
                    if (cursor.isEmpty()) JSONObject().put("data", JSONArray().put(pin(1))).put("bookmark", "section-page-two")
                    else JSONObject().put("data", JSONArray().put(pin(2))).put("bookmark", "-end-")
                }
                else -> error("Unexpected resource")
            } }, video = { error("Not video") })
        assertEquals(listOf("", "section-page-two"), cursors)
        assertEquals(2, result.size)
        assertTrue(result.all { it.collectionSection == "Art" })
        assertTrue(result.all { it.collectionSectionPages == 1 && it.collectionSectionCursors == 0 })
        assertTrue(result.all { it.collectionFeedPages == 5 && it.collectionFeedCursors == 1 })
        try {
            PinterestBoards.resolve(ServiceLinks.parse("https://www.pinterest.com/user/board/")!!,
                resource = { name, _ -> if (name == "Board") JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 1).put("section_count", 1))
                    else JSONObject().put("data", JSONArray()) }, video = { error("No video") })
            fail("A missing advertised section must not be accepted")
        } catch (e: AppError.ExternalAccessBlocked) { assertEquals("pinterest-sections-incomplete", e.stage) }
    }

    private val full = "https://www.pinterest.com/Parhamofficial/cool-crafts/"
    private fun pin(id: Int) = JSONObject().put("type", "pin").put("id", "$id").put("images",
        JSONObject().put("orig", JSONObject().put("url", "https://i.pinimg.com/originals/$id.jpg").put("width", 1500).put("height", 1000)))

    private fun widget(count: Int, pins: JSONArray, path: String = "/Parhamofficial/cool-crafts/") =
        JSONObject().put("data", JSONObject().put("board", JSONObject().put("id", "123")
            .put("url", path).put("name", "Crafts").put("pin_count", count).put("section_count", 0)).put("pins", pins))

    @Test fun `public embed independently resolves exact small board without resource API`() = runBlocking {
        val result = PinterestBoards.fromPublicEmbed(ServiceLinks.parse(full)!!,
            widget(2, JSONArray().put(pin(1)).put(pin(2)))) { error("No resource request for served images") }!!
        assertEquals(2, result.size)
        assertTrue(result.all { it.collectionId == "123" && it.collectionName == "Crafts" && !it.rssPhoto })
    }

    @Test fun `public embed rejects stale count instead of claiming completeness`() = runBlocking {
        assertNull(PinterestBoards.fromPublicEmbed(ServiceLinks.parse(full)!!,
            widget(1, JSONArray().put(pin(1)).put(pin(2)))) { error("No lookup") })
    }

    @Test fun `public embed never claims truncated large or mismatched boards complete`() = runBlocking {
        val link = ServiceLinks.parse(full)!!
        assertNull(PinterestBoards.fromPublicEmbed(link, widget(51, JSONArray().put(pin(1)))) { error("No lookup") })
        assertNull(PinterestBoards.fromPublicEmbed(link, widget(2, JSONArray().put(pin(1)))) { error("No lookup") })
        try {
            PinterestBoards.fromPublicEmbed(link, widget(1, JSONArray().put(pin(1)), "/someone/else/")) { error("No lookup") }
            fail("Wrong board accepted")
        } catch (_: AppError.ExternalAccessBlocked) { }
    }

    @Test fun `public embed is not a substitute for section-based board enumeration`() = runBlocking {
        val root = widget(2, JSONArray().put(pin(1)).put(pin(2)))
        root.getJSONObject("data").getJSONObject("board").put("section_count", 2)
        assertNull(PinterestBoards.fromPublicEmbed(ServiceLinks.parse(full)!!, root) { error("Sectioned boards require full cursor enumeration") })
    }

    @Test fun `public embed cannot mark an unavailable pin as a complete collection`() = runBlocking {
        val missing = JSONObject().put("id", "3").put("images", JSONObject())
        try {
            PinterestBoards.fromPublicEmbed(ServiceLinks.parse(full)!!,
                widget(3, JSONArray().put(pin(1)).put(pin(2)).put(missing))) { throw AppError.NotFound }
            fail("Unavailable pin must fail closed")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-item-unavailable"))
        }
    }

    @Test fun `encoded terminal bookmark does not request another page`() = runBlocking {
        var feeds = 0
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 1).put("section_count", 0))
            else { feeds++; JSONObject().put("data", JSONArray().put(pin(1))).put("bookmark", "Y2JOb25lOterminal") }
        }, { error("Image must not use video extractor") })
        assertEquals(1, result.size)
        assertEquals(1, feeds)
    }

    @Test fun `pinterest-dl empty-page retry recovers a transient empty board feed`() = runBlocking {
        var calls = 0
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "123")
                .put("pin_count", 1).put("section_count", 0))
            else {
                calls++
                if (calls == 1) JSONObject().put("data", JSONArray())
                else JSONObject().put("data", JSONArray().put(pin(1)))
            }
        }, { error("Images already served") })
        assertEquals(2, calls)
        assertEquals(1, result.size)
    }

    @Test fun `pinterest-dl bookmark window carries recent three cursors through pagination`() = runBlocking {
        val windows = mutableListOf<List<String>>()
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, options ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "123")
                .put("pin_count", 4).put("section_count", 0))
            else {
                val bookmarks = options.optJSONArray("bookmarks")!!
                windows += (0 until bookmarks.length()).map { bookmarks.getString(it) }
                when (windows.size) {
                    1 -> JSONObject().put("data", JSONArray().put(pin(1))).put("bookmarks", JSONArray().put("a"))
                    2 -> JSONObject().put("data", JSONArray().put(pin(2))).put("bookmarks", JSONArray().put("a").put("b"))
                    3 -> JSONObject().put("data", JSONArray().put(pin(3))).put("bookmarks", JSONArray().put("a").put("b").put("c"))
                    4 -> JSONObject().put("data", JSONArray().put(pin(4))).put("bookmarks", JSONArray().put("b").put("c").put("d"))
                    else -> JSONObject().put("data", JSONArray()).put("bookmarks", JSONArray().put("-end-"))
                }
            }
        }, { error("Images already served") })
        assertEquals(4, result.size)
        assertEquals(listOf(emptyList(), listOf("a"), listOf("a", "b"), listOf("a", "b", "c"), listOf("b", "c", "d")), windows)
    }

    @Test fun `layout only page with advancing cursor does not truncate board`() = runBlocking {
        var feeds = 0
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 1).put("section_count", 0))
            else {
                feeds++
                JSONObject().put("data", if (feeds == 1) JSONArray().put(JSONObject().put("type", "layout")) else JSONArray().put(pin(1)))
                    .put("bookmark", if (feeds == 1) "advance" else "-end-")
            }
        }, { error("Image must not use video extractor") })
        assertEquals(1, result.size)
        assertEquals(2, feeds)
    }

    @Test fun `BoardFeed results envelope is accepted`() = runBlocking {
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, resource = { name, _ ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "123").put("pin_count", 1).put("section_count", 0))
            else JSONObject().put("data", JSONObject().put("results", JSONArray().put(pin(1)))).put("bookmark", "-end-")
        }, video = { error("Photo must not go through video extractor") })
        assertEquals(1, result.size)
        assertFalse(result.single().isVideo)
    }

    @Test fun `progressive rendition wins equal resolution independent of JSON order`() {
        val variants = listOf(VideoVariant("https://v.pinimg.com/a.m3u8", 1080, 1920, null),
            VideoVariant("https://v.pinimg.com/a.mp4", 1080, 1920, null))
        val item = ExternalMedia("1", "clip", "", null, emptyList(), false, directVariants = variants)
        assertEquals("https://v.pinimg.com/a.mp4", PinterestPublic.servedVideo(item, null))
        assertEquals("https://v.pinimg.com/a.mp4", PinterestPublic.servedVideo(item.copy(directVariants = variants.reversed()), 1080))
    }

    @Test fun `story children keep parent pin identity for full feed coverage`() = runBlocking {
        val raw = pin(1).put("id", "opaque")
            .put("story_pin_data", JSONObject("""{"pages":[{"video":{"video_list":{"V_720P":{"url":"https://v.pinimg.com/a.mp4","width":720,"height":1280}}}}]}"""))
        val media = PinterestPublic.parseFeedMedia(raw, "opaque")!!.map { it.copy(sourceUrl = "board#opaque") }
        assertEquals("1", media.first().pinImageKey)
        val missing = pin(3).put("is_video", true)
        assertTrue(media.single().isVideo)
        try {
            PinterestBoards.recoverWidget(listOf(pin(1), missing), media, expected = 1) { throw AppError.NotFound }
            fail("Unavailable story reference must not be reported as a complete board")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-item-unavailable"))
        }
    }

    @Test fun `unavailable alternate reference requires exact board count and complete feed coverage`() = runBlocking {
        val served = PinterestPublic.parseFeedMedia(pin(1), "1")!!.single().copy(sourceUrl = "board#opaque")
        val missing = pin(3).put("is_video", true)
        try {
            PinterestBoards.recoverWidget(listOf(pin(1), pin(2), missing), listOf(served), expected = 2) {
                throw AppError.NotFound
            }
            fail("Alternate listing must not drop an unavailable board pin")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-item-unavailable:expected=2:available=2"))
        }
        for (expected in listOf<Long?>(null, 3L)) {
            try {
                PinterestBoards.recoverWidget(listOf(pin(1), missing), listOf(served), expected = expected) { throw AppError.NotFound }
                fail("Unavailable current-board pin must not be silently dropped")
            } catch (_: AppError.ExternalAccessBlocked) { }
        }
        try {
            PinterestBoards.recoverWidget(listOf(pin(2), missing), listOf(served), expected = 1) { throw AppError.NotFound }
            fail("Exact count cannot replace identity coverage")
        } catch (_: AppError.ExternalAccessBlocked) { }
        try {
            PinterestBoards.recoverWidget(listOf(pin(1), missing), listOf(served), expected = 1) { throw AppError.RateLimited }
            fail("Only explicit not-found can be excluded")
        } catch (_: AppError.RateLimited) { }
    }

    @Test fun `story video on page itself is preserved without requiring blocks`() {
        val pin = JSONObject("""{"id":"1","story_pin_data":{"pages":[{"video":{"video_list":{"V_720P":{"url":"https://v.pinimg.com/videos/a.mp4","width":720,"height":1280}}}}]}}""")
        val media = PinterestPublic.parseFeedMedia(pin, "1")!!.single()
        assertTrue(media.isVideo)
        assertEquals("https://v.pinimg.com/videos/a.mp4", media.directVariants.single().url)
    }
    @Test fun `resource errors are typed before data parsing`() {
        for (code in listOf(404, 429)) {
            val root = JSONObject().put("resource_response", JSONObject().put("error", JSONObject().put("http_status", code)))
            try { PinterestPublic.parseResourceEnvelope(root); fail() }
            catch (e: AppError) { assertEquals(if (code == 404) AppError.NotFound else AppError.RateLimited, e) }
        }
    }
    @Test fun `widget null placeholders must not classify ordinary image as unavailable story`() {
        val ordinary = pin(1).put("is_video", false)
            .put("story_pin_data", JSONObject().put("id", JSONObject.NULL))
            .put("embed", JSONObject().put("src", JSONObject.NULL))
        assertFalse(PinterestPublic.parseFeedMedia(ordinary, "1")!!.single().isVideo)
        assertNull(PinterestPublic.parseFeedMedia(ordinary.put("is_video", true), "1"))
    }
    @Test fun `embedded media resolves supported destination while retaining saved pin identity`() = runBlocking {
        val pin = pin(1).put("embed", JSONObject().put("src", "https://www.youtube.com/embed/8vpN5ILAK0Q"))
        val result = PinterestBoards.recoverWidget(listOf(pin), emptyList()) { url ->
            assertEquals("https://www.youtube.com/embed/8vpN5ILAK0Q", url)
            listOf(ExternalMedia("8vpN5ILAK0Q", "Clip", "Owner", null, emptyList(), true))
        }.single()
        assertEquals("1:8vpN5ILAK0Q", result.id)
        assertEquals("https://www.pinterest.com/pin/1/", result.sourceUrl)
        assertEquals("8vpN5ILAK0Q", result.embeddedId)
        assertEquals("https://www.youtube.com/embed/8vpN5ILAK0Q", result.embeddedUrl)
        assertNull(PinterestPublic.embeddedLink(pin(2).put("embed", JSONObject().put("src", "http://127.0.0.1/private"))))
    }
    @Test fun `empty story metadata is not a video but real story metadata remains guarded`() {
        assertFalse(PinterestPublic.parseFeedMedia(pin(1).put("story_pin_data", JSONObject()), "1")!!.single().isVideo)
        assertNull(PinterestPublic.parseFeedMedia(pin(1).put("story_pin_data", JSONObject().put("id", "story")), "1"))
        assertNull(PinterestPublic.parseFeedMedia(pin(1).put("story_pin_data", JSONObject()).put("is_video", true), "1"))
    }
    @Test fun `full board recognized and short link remains unresolved until destination is known`() {
        assertTrue(ServiceLinks.isPinterestBoard(ServiceLinks.parse(full)!!))
        assertFalse(ServiceLinks.isPinterestBoard(ServiceLinks.parse("https://pin.it/3SS11K4sJ")!!))
        assertFalse(ServiceLinks.isPinterestBoard(ServiceLinks.parse("https://pinterest.com/pin/123/")!!))
        assertNull(ServiceLinks.parse("https://pinterest.com/search/pins/"))
        assertEquals(full, ServiceLinks.redirectUrl(ServiceLinks.Service.PINTEREST, full))
    }
    @Test fun `board collects over200 mixed media with pagination and board identity`() = runBlocking {
        var calls = 0
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { resource, options ->
            if (resource == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("name", "Cool Crafts").put("pin_count", 201).put("section_count", 0))
            else {
                val page = calls++
                if (page == 1) assertEquals("next", options.getJSONArray("bookmarks").getString(0))
                val pins = if (page == 0) listOf(JSONObject().put("grid_item", "placeholder")) + (1..200).map(::pin) else listOf(pin(201).put("videos", JSONObject()))
                JSONObject().put("data", JSONArray(pins)).put("bookmark", if (page == 0) "next" else "-end-")
            }
        }, { url -> listOf(ExternalMedia("201", "video", "creator", null, listOf(ExternalFormat("mp4", 1280, 720, 30, "h264", "aac")), true)) })
        assertEquals(201, result.size); assertEquals(2, calls)
        assertFalse(result.first().isVideo); assertTrue(result.last().isVideo)
        assertEquals("Cool Crafts", result.last().collectionName)
        assertEquals("Parhamofficial", result.first().collectionOwner)
        assertEquals("https://www.pinterest.com/pin/201/", result.last().sourceUrl)
        assertEquals("Parhamofficial_Cool_Crafts", DownloadNames.boardRoot("Parhamofficial", "Cool Crafts", "42", 0))
    }
    @Test fun `opaque feed identity consumes images and videos without refetching pin page`() = runBlocking {
        val opaque = "e1_" + "A".repeat(52)
        val image = pin(1).put("id", opaque)
        val video = pin(2).put("id", opaque + "B").put("videos", JSONObject().put("video_list",
            JSONObject().put("V_720P", JSONObject().put("url", "https://v1.pinimg.com/videos/test.mp4")
                .put("width", 1280).put("height", 720))))
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 0))
            else JSONObject().put("data", JSONArray(listOf(image, video))).put("bookmark", "-end-")
        }, { error("Opaque IDs must never be refetched as numeric pin pages") })
        assertEquals(2, result.size)
        assertFalse(result[0].isVideo)
        assertTrue(result[1].isVideo)
        assertEquals(listOf(720), result[1].resolutions(1))
        assertEquals("https://v1.pinimg.com/videos/test.mp4", result[1].directVariants.single().url)
        assertTrue(result[0].sourceUrl!!.startsWith(full + "#pin="))
    }
    @Test fun `story HLS is kept as served video and foreign origins are rejected`() {
        val hls = JSONObject().put("video_list", JSONObject().put("HLS", JSONObject()
            .put("url", "https://v1.pinimg.com/videos/story.m3u8").put("width", 1080).put("height", 1920)))
        val pin = JSONObject().put("id", "e1_" + "A".repeat(52)).put("story_pin_data", JSONObject()
            .put("pages", JSONArray(listOf(JSONObject().put("blocks", JSONArray(listOf(JSONObject().put("video", hls))))))))
        val item = PinterestPublic.parseFeedMedia(pin, pin.getString("id"))!!.single()
        assertTrue(item.isVideo)
        assertEquals(listOf(1080), item.resolutions(1))
        assertEquals("https://v1.pinimg.com/videos/story.m3u8", PinterestPublic.servedVideo(item, 1080))
        assertNull(PinterestPublic.servedVideo(item, 720))
        assertNull(PinterestPublic.servedVideo(item.copy(directVariants = listOf(
            VideoVariant("https://evil.example/video.m3u8", 1080, 1920, null))), null))
    }
    @Test fun `opaque unavailable video fails rather than exporting thumbnail or partial board`() = runBlocking {
        try {
            PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
                if (name == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 1).put("section_count", 0))
                else JSONObject().put("data", JSONArray(listOf(pin(1).put("id", "e1_" + "A".repeat(52))
                    .put("videos", JSONObject())))).put("bookmark", "-end-")
            }, { error("Do not refetch opaque pin") })
            fail("Unavailable video must not become a thumbnail")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-opaque-media-unavailable"))
        }
    }
    @Test fun `opaque media refusal comes only after all advertised feed cursors are consumed`() = runBlocking {
        val opaque = pin(1).put("id", "e1_" + "A".repeat(52)).put("images", JSONObject())
        var pages = 0
        try {
            PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
                if (name == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 0))
                else {
                    pages++
                    if (pages == 1) JSONObject().put("data", JSONArray().put(opaque)).put("bookmark", "page-two")
                    else JSONObject().put("data", JSONArray().put(pin(2))).put("bookmark", "-end-")
                }
            }, { error("No opaque refetch expected") })
            fail("Opaque media must not be presented as a complete board")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertEquals(2, pages)
            assertEquals("pinterest-board-opaque-media-unavailable:expected=2:seen=2:pages=2:sections=0:opaque=1:section_mismatches=0:section_pages=0:section_cursors=0:feed_pages=2:feed_cursors=1", e.stage)
        }
    }
    @Test fun `unavailable numeric pin does not abort the remaining board cursor traversal`() = runBlocking {
        var pages = 0
        try {
            PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
                if (name == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 0))
                else {
                    pages++
                    val first = pin(1).put("images", JSONObject())
                    val rows = if (pages == 1) JSONArray().put(first) else JSONArray().put(pin(2))
                    JSONObject().put("data", rows).put("bookmark", if (pages == 1) "page-two" else "-end-")
                }
            }, { throw AppError.NotFound })
            fail("A board with an unavailable pin must not be exported as complete")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertEquals(2, pages)
            assertEquals("pinterest-board-item-unavailable:expected=2:seen=2:pages=2:sections=0:opaque=0:section_mismatches=0:unavailable=1:section_pages=0:section_cursors=0:feed_pages=2:feed_cursors=1", e.stage)
        }
    }
    @Test fun `opaque pin in one section does not prevent other section feeds being enumerated`() = runBlocking {
        val opaque = pin(1).put("id", "e1_" + "A".repeat(52)).put("images", JSONObject())
        var feedPages = 0
        try {
            PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, options ->
                when (name) {
                    "Board" -> JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 2))
                    "BoardSections" -> JSONObject().put("data", JSONArray().put(JSONObject().put("id", "10").put("title", "A").put("pin_count", 1))
                        .put(JSONObject().put("id", "11").put("title", "B").put("pin_count", 1)))
                    "BoardFeed" -> { feedPages++; JSONObject().put("data", JSONArray()).put("bookmark", "-end-") }
                    "BoardSectionPins" -> {
                        feedPages++
                        val section = options.getString("section_id")
                        val row = if (section == "10") opaque else pin(2)
                        JSONObject().put("data", JSONArray().put(row)).put("bookmark", "-end-")
                    }
                    else -> error("Unexpected Pinterest resource $name")
                }
            }, { error("No pin-page refetch expected") })
            fail("Opaque media must block complete-board export")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertEquals(5, feedPages)
            assertEquals("pinterest-board-opaque-media-unavailable:expected=2:seen=2:pages=5:sections=2:opaque=1:section_mismatches=0:section_pages=1:section_cursors=0:feed_pages=5:feed_cursors=0", e.stage)
        }
    }
    @Test fun `section count mismatches are reported only after every section feed is consumed`() = runBlocking {
        var feedPages = 0
        try {
            PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, options ->
                when (name) {
                    "Board" -> JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 2))
                    "BoardSections" -> JSONObject().put("data", JSONArray()
                        .put(JSONObject().put("id", "10").put("title", "A").put("pin_count", 2))
                        .put(JSONObject().put("id", "11").put("title", "B").put("pin_count", 2)))
                    "BoardFeed" -> { feedPages++; JSONObject().put("data", JSONArray()).put("bookmark", "-end-") }
                    "BoardSectionPins" -> {
                        feedPages++
                        JSONObject().put("data", JSONArray().put(pin(options.getString("section_id").toInt())))
                            .put("bookmark", "-end-")
                    }
                    else -> error("Unexpected Pinterest resource $name")
                }
            }, { error("Images are already served") })
            fail("Section count mismatch must prevent full-board export")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertEquals(5, feedPages)
            assertEquals("pinterest-board-incomplete:expected=2:seen=2:pages=5:sections=2:opaque=0:section_mismatches=2:section_pages=1:section_cursors=0:feed_pages=5:feed_cursors=0", e.stage)
        }
    }
    @Test fun `pagination cursor survives full resource envelope and array variants`() {
        val wrapped = JSONObject("""{"resource_response":{"data":[]},"resource":{"options":{"bookmarks":["next-page"]}}}""")
        assertEquals("next-page", PinterestPublic.parseResourceEnvelope(wrapped).getString("bookmark"))
        assertEquals("-end-", PinterestPublic.parseResourceEnvelope(JSONObject("""{"resource_response":{"data":[],"bookmarks":["-end-"]}}""")).getString("bookmark"))
        val multi = PinterestPublic.parseResourceEnvelope(JSONObject("""{"resource_response":{"data":[]},"resource":{"options":{"bookmarks":["one","two","three"]}}}"""))
        assertEquals(listOf("one", "two", "three"), (0 until multi.getJSONArray("bookmarks").length())
            .map { multi.getJSONArray("bookmarks").getString(it) })
    }
    @Test fun `independent complete listing can recover a small board but never relax count guard`() = runBlocking {
        val result = PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
            if (name == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 0))
            else JSONObject().put("data", JSONArray(listOf(pin(1)))).put("bookmark", "-end-")
        }, { error("Primary image") }, supplement = { boardId, expected, _ ->
            assertEquals("42", boardId); assertEquals(2L, expected)
            (1..2).map { PinterestPublic.parseImages(pin(it), "$it")!!.single()
                .copy(sourceUrl = "https://www.pinterest.com/pin/$it/") }
        })
        assertEquals(2, result.size)
        assertEquals("42", result.last().collectionId)
        val root = JSONObject("""{"data":{"board":{"id":"42"},"pins":[{"id":"1"},{"id":"2"}]}}""")
        assertEquals(listOf("1", "2"), PinterestPublic.parseWidgetIds(root, "42"))
        try { PinterestPublic.parseWidgetIds(root, "99"); fail("Wrong board must fail") }
        catch (_: AppError.ExternalAccessBlocked) { }
    }
    @Test fun `gallery-dl carousel extraction keeps each served carousel rendition`() {
        val carousel = pin(10).put("images", JSONObject().put("orig", JSONObject()
            .put("url", "https://i.pinimg.com/originals/cover.jpg").put("width", 1000).put("height", 800)))
            .put("carousel_data", JSONObject().put("carousel_slots", JSONArray()
                .put(JSONObject().put("id", "slot-a").put("images", JSONObject().put("orig", JSONObject()
                    .put("url", "https://i.pinimg.com/originals/one.jpg").put("width", 1200).put("height", 900))))
                .put(JSONObject().put("id", "slot-b").put("images", JSONObject().put("orig", JSONObject()
                    .put("url", "https://i.pinimg.com/originals/two.jpg").put("width", 800).put("height", 1000))))))
        val result = PinterestPublic.parseFeedMedia(carousel, "10")!!
        assertEquals(listOf("10:carousel:slot-a", "10:carousel:slot-b"), result.map { it.id })
        assertEquals(listOf("https://i.pinimg.com/originals/one.jpg", "https://i.pinimg.com/originals/two.jpg"),
            result.map { it.directUrl })
    }

    @Test fun `widget recovery retains larger feed renditions and duplicate saved pins one to one`() = runBlocking {
        val richer = PinterestPublic.parseImages(pin(1), "1")!!.single().copy(id = "e1_AAAAA", sourceUrl = full + "#1")
        val first = pin(101).put("images", JSONObject().put("237x", JSONObject()
            .put("url", "https://i.pinimg.com/237x/1.jpg").put("width", 237).put("height", 158)))
        val second = JSONObject(first.toString()).put("id", "102") // a distinct saved pin with the same photo
        val recovered = PinterestBoards.recoverWidget(listOf(first, second), listOf(richer)) { error("No pin-page refetch for served images") }
        assertEquals(2, recovered.size)
        assertEquals("https://i.pinimg.com/originals/1.jpg", recovered[0].directUrl)
        assertEquals("https://i.pinimg.com/237x/1.jpg", recovered[1].directUrl)
        assertEquals(listOf("101", "102"), recovered.map { it.id })
        val videoWithoutStream = pin(3).put("is_video", true)
        assertNull(PinterestPublic.parseFeedMedia(videoWithoutStream, "3"))
    }
    @Test fun `partial board is not reported as complete`() = runBlocking {
        try {
            PinterestBoards.resolve(ServiceLinks.parse(full)!!, { name, _ ->
                if (name == "Board") JSONObject().put("data", JSONObject().put("id", "42").put("pin_count", 2).put("section_count", 0))
                else JSONObject().put("data", JSONArray(listOf(pin(1)))).put("bookmark", "-end-")
            }, { error("Not a video") })
            fail("Incomplete board must fail")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("pinterest-board-incomplete:expected=2:seen=1"))
        }
    }
}
