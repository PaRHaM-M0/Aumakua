package com.aumakua.app.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InstagramProfileFeedTest {
    private val connection = "xdt_api__v1__feed__user_timeline_graphql_connection"
    private fun payload(): JSONObject = JSONObject("""{
        "data":{"$connection":{"edges":[{"node":{"pk":"123","code":"ABC",
        "image_versions2":{"candidates":[{"url":"https://cdn.example/cover.jpg"}]}}}],"page_info":{"has_next_page":false}}},
        "errors":[{"message":"Optional field failed","path":["$connection","edges",0,"node","location","profile_pic_url"]}]
    }""")
    @Test fun optionalPlaceAvatarFailureDoesNotDiscardActualPostsAndCovers() {
        assertTrue(InstagramProfileFeed.onlyOptionalLocationErrors(payload()))
    }
    @Test fun authRateErrorsAndMissingNodesAreNeverTreatedAsOptional() {
        val samples = listOf(payload().put("status", "fail"),
            payload().apply { getJSONArray("errors").getJSONObject(0).put("code", 1675004) },
            payload().apply { getJSONArray("errors").getJSONObject(0).put("message", "login_required") },
            payload().apply { getJSONArray("errors").getJSONObject(0).getJSONArray("path").put(2, 9) },
            payload().apply { getJSONArray("errors").getJSONObject(0).getJSONArray("path").put(4, "user") },
            payload().apply { getJSONObject("data").getJSONObject(connection).getJSONArray("edges").getJSONObject(0).put("node", JSONObject.NULL) })
        samples.forEach { assertFalse(InstagramProfileFeed.onlyOptionalLocationErrors(it)) }
    }
}
