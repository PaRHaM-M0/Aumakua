package com.aumakua.app.engine

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GuestSearchContractTest {
    @Test fun `apple uses modern web search contract without native account cookies`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<html></html>"))
            server.enqueue(MockResponse().setBody("""{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"apple"}}]}}}"""))
            server.start()
            val client = PublicInstagramClient(web = server.url("/").toString().trimEnd('/'))
            assertEquals("apple", client.searchUsers("apple").single().username)
            assertEquals("/explore/", server.takeRequest().path)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/graphql", request.path)
            assertNull(request.getHeader("Cookie"))
            val form = request.body.readUtf8().split('&').associate {
                java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }
            assertEquals("27706427925724183", form["doc_id"])
            val vars = JSONObject(form.getValue("variables"))
            assertEquals("apple", vars.getJSONObject("data").getString("query"))
            assertEquals("web_top_search", vars.getJSONObject("data").getString("search_surface"))
            assertEquals(server.url("/explore/").toString(), request.getHeader("Referer"))
        }
    }
}
