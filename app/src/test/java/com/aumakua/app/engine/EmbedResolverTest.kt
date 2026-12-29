package com.aumakua.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixture-based tests for the two extraction layers:
 * 1. public embed GraphQL (web shape)
 * 2. authenticated web JSON (private-API shape)
 */
class EmbedResolverTest {

    @Test
    fun `embed carousel json becomes post with items`() {
        val mediaJson = """
        {"data":{"shortcode_media":{
          "id":"3100000000000000000_1111111111",
          "shortcode":"CarouselCode1",
          "__typename":"GraphSidecar",
          "is_video":false,
          "caption":{"text":"سلام دنیا #تست"},
          "display_url":"https://cdn.example/cover.jpg",
          "owner":{"id":"1111111111","username":"fixture.user","is_verified":false},
          "edge_media_to_like":{"count":42},
          "edge_media_to_comment":{"count":7},
          "taken_at_timestamp":1700000000,
          "edge_sidecar_to_children":{"edges":[
            {"node":{"id":"1","is_video":false,"display_url":"https://cdn.example/1.jpg"}},
            {"node":{"id":"2","is_video":false,"display_url":"https://cdn.example/2.jpg"}},
            {"node":{"id":"3","is_video":true,"display_url":"https://cdn.example/3.jpg",
                     "video_url":"https://cdn.example/3.mp4","dimensions":{"width":1080,"height":1920}}}
          ]}
        }}}
        """.trimIndent()
        val node = org.json.JSONObject(mediaJson)
            .getJSONObject("data")
            .getJSONObject("shortcode_media")
        val post = EmbedResolver.nodeToPost(
            n = node,
            permalink = "https://www.instagram.com/p/CarouselCode1/",
            code = "CarouselCode1",
            kind = LinkParser.Parsed.Post.Kind.P,
        )
        assertEquals("https://www.instagram.com/p/CarouselCode1/", post.permalink)
        assertEquals("CarouselCode1", post.shortcode)
        assertEquals(3, post.items.size)
        assertEquals("fixture.user", post.ownerUsername)
        assertEquals(42L, post.likeCount)
        assertEquals(7L, post.commentCount)
        assertEquals("سلام دنیا #تست", post.caption)
        assertEquals(PostType.POST, post.type)
        assertTrue(post.items[2].isVideo)
        assertEquals("https://cdn.example/1.jpg", post.items[0].imageUrl)
        assertEquals("https://cdn.example/3.mp4", post.items[2].playableUrl())
        assertEquals(listOf("#تست"), post.hashtags)
        assertEquals(1700000000L, post.takenAt)
    }

    @Test
    fun `private api node with carousel json becomes post`() {
        val json = """
        {"pk":"3200000000000000000","code":"PrivateCode9",
         "media_type":8,
         "caption":{"text":"کپشن خصوصی","created_at":1700000001},
         "user":{"pk":"22222222","username":"private.user","full_name":"Private"},
         "like_count":10,"comment_count":2,"taken_at":1700000000,
         "image_versions2":{"candidates":[{"url":"https://cdn/p.jpg","width":1080,"height":1350}]},
         "carousel_media":[
           {"pk":"1","media_type":1,"image_versions2":{"candidates":[{"url":"https://cdn/c1.jpg","width":100,"height":100}]}},
           {"pk":"2","media_type":2,"image_versions2":{"candidates":[{"url":"https://cdn/c2.jpg","width":100,"height":100}]},
            "video_versions":[{"url":"https://cdn/c2.mp4","width":720,"height":1280}]}
         ]}
        """.trimIndent()
        val post = EmbedResolver.nodeToPost(
            n = org.json.JSONObject(json),
            permalink = "https://www.instagram.com/p/PrivateCode9/",
            code = "PrivateCode9",
            kind = LinkParser.Parsed.Post.Kind.P,
        )
        assertEquals("PrivateCode9", post.shortcode)
        assertEquals(2, post.items.size)
        assertEquals("private.user", post.ownerUsername)
        assertEquals("کپشن خصوصی", post.caption)
        assertEquals(10L, post.likeCount)
        assertTrue(post.items[1].isVideo)
        assertEquals("https://cdn/c2.mp4", post.items[1].playableUrl())
        // Poster frame for the photo item comes from image_versions2.
        assertEquals("https://cdn/c1.jpg", post.items[0].imageUrl)
    }

    @Test
    fun `post node retains coauthors and validates either owner identity`() {
        val node = org.json.JSONObject("""{
            "id":"4400000000000000000","code":"SharedPost1","media_type":1,
            "user":{"pk":"owner-id","username":"original.owner"},
            "coauthor_producers":[{"user":{"username":"collab.account"}}],
            "image_versions2":{"candidates":[{"url":"https://cdn.example/shared.jpg","width":640,"height":640}]}
        }""")
        val post = EmbedResolver.nodeToPost(node, "https://www.instagram.com/p/SharedPost1/",
            "SharedPost1", LinkParser.Parsed.Post.Kind.P)

        assertEquals(listOf("collab.account"), post.collaborators)
        assertTrue(post.isOwnedOrCollaboratedBy("original.owner"))
        assertTrue(post.isOwnedOrCollaboratedBy("COLLAB.ACCOUNT"))
        assertFalse(post.isOwnedOrCollaboratedBy("unrelated.account"))
        assertEquals(post, PostInfo.fromJson(post.toJson()))
    }

    @Test
    fun `single photo private node has one item`() {
        val json = """
        {"pk":"3300000000000000000","code":"SingleCode11","media_type":1,
         "user":{"pk":"1","username":"solo"},
         "image_versions2":{"candidates":[{"url":"https://cdn/s.jpg","width":720,"height":900}]},
         "like_count":5,"comment_count":0,"taken_at":1700000000}
        """.trimIndent()
        val post = EmbedResolver.nodeToPost(
            n = org.json.JSONObject(json),
            permalink = "https://www.instagram.com/p/SingleCode11/",
            code = "SingleCode11",
            kind = LinkParser.Parsed.Post.Kind.P,
        )
        assertEquals(1, post.items.size)
        assertEquals("https://cdn/s.jpg", post.thumbUrl)
        assertEquals(5L, post.likeCount)
        assertEquals("solo", post.ownerUsername)
    }

    @Test
    fun `caption from graphql edge shape`() {
        val json = """
        {"id":"1_1","shortcode":"Cap1",
         "edge_media_to_caption":{"edges":[{"node":{"text":"from edges #one"}}]},
         "owner":{"id":"1","username":"cap.user"},
         "display_url":"https://cdn/x.jpg"}
        """.trimIndent()
        val post = EmbedResolver.nodeToPost(
            n = org.json.JSONObject(json),
            permalink = "https://www.instagram.com/p/Cap1/",
            code = "Cap1",
            kind = LinkParser.Parsed.Post.Kind.P,
        )
        assertEquals("from edges #one", post.caption)
        assertEquals(listOf("#one"), post.hashtags)
    }
}
