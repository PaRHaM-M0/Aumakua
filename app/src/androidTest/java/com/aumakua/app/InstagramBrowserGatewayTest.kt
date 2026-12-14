package com.aumakua.app

import android.webkit.WebResourceResponse
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.ui.browser.InstagramBrowserGateway
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Actual Android Chromium/JS/runtime operation handling, every request intercepted offline.
 * These tests do NOT assert that Instagram accepts any real account or operation today.
 */
@RunWith(AndroidJUnit4::class)
class InstagramBrowserGatewayTest {
    private fun fixture(identity: String = "123", status: Int = 200, optionalTokens: Boolean = true, bootstrap: String = "module", action: (InstagramBrowserGateway, SessionStore, AtomicInteger) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        val previous = store.get()
        val requests = AtomicInteger()
        try {
            store.save(SessionStore.Session("sample", "123", mapOf("sessionid" to "SYNTHETIC_ONLY")))
            val gateway = InstagramBrowserGateway(context, store, intercept = { request ->
                val path = request.url.path
                assertEquals("www.instagram.com", request.url.host)
                assertFalse("Never navigate a story viewer", path.orEmpty().startsWith("/stories"))
                if (path == "/sample/" || path == "/api/v1/accounts/edit/web_form_data/") requests.incrementAndGet()
                val inline = if (bootstrap == "html" || bootstrap == "home" && path == "/")
                    """<script type="application/json">["DTSGInitialData",[],{"token":"FAKE_DTSG"}]</script>""" else ""
                val html = """<html><body>$inline<script>
                    window.require=function(name) {
                        if(name.endsWith('.graphql')) return {params:{id:'999999999999999',providedVariables:{
                            __relay_internal__pv__NewFlag:{get:()=>true},__relay_internal__pv__KeptFlag:{get:()=>false}}}};
                        if(name==='DTSGInitialData' && ${bootstrap == "module"}) return {token:'FAKE_DTSG'};
                        if(name==='LSD' && $optionalTokens) return {token:'FAKE_LSD'};
                        if(name==='CurrentUserInitialData' && $optionalTokens) return {IG_USER_EIMU:'456789'};
                        throw new Error('module missing');
                    };
                    const nativeFetch=window.fetch;
                    window.fetch=async function(url,options){
                        if(url==='/api/graphql') {
                            const form=new URLSearchParams(options.body);
                            return new Response(JSON.stringify(${if (status == 429) "{errors:[{code:1675004}]}" else "{data:{doc:form.get('doc_id'),actor:form.get('av'),variables:JSON.parse(form.get('variables')),credentialKeys:Object.keys(options.headers)}}"}),{status:$status});
                        }
                        return nativeFetch(url,options);
                    };
                    </script></body></html>"""
                val body = if (path == "/api/v1/accounts/edit/web_form_data/") """{"user":{"pk":"$identity","username":"sample"}}""" else html
                WebResourceResponse(if (path == "/api/v1/accounts/edit/web_form_data/") "application/json" else "text/html", "UTF-8", 200,
                    "Fixture", emptyMap(), body.byteInputStream())
            })
            action(gateway, store, requests)
        } finally { if (previous != null) store.save(previous) else store.clear() }
    }

    @Test fun browserUsesRuntimeOperationAndProvidersWithoutExportingTokens() = fixture { gateway, _, requests ->
        val vars = JSONObject().put("reel_ids_arr", org.json.JSONArray(listOf("highlight:42"))).put("is_highlight", true)
            .put("__relay_internal__pv__ObsoleteFlag", true).put("__relay_internal__pv__KeptFlag", true)
        val data = gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", vars,
            "https://www.instagram.com/sample/").getJSONObject("data")
        assertEquals("999999999999999", data.getString("doc"))
        assertEquals("456789", data.getString("actor"))
        val actual = data.getJSONObject("variables")
        assertTrue(actual.getBoolean("is_highlight"))
        assertFalse(actual.has("__relay_internal__pv__ObsoleteFlag"))
        assertTrue(actual.getBoolean("__relay_internal__pv__NewFlag"))
        assertFalse("Runtime provider wins over a stale pinned flag", actual.getBoolean("__relay_internal__pv__KeptFlag"))
        assertFalse(data.toString().contains("FAKE_DTSG"))
        assertEquals(2, requests.get())
    }

    @Test fun verifiedMobileSessionDoesNotRequireDesktopLsdOrActorFields() = fixture(optionalTokens = false) { gateway, _, _ ->
        val data = gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", JSONObject(),
            "https://www.instagram.com/sample/").getJSONObject("data")
        assertEquals("999999999999999", data.getString("doc"))
        assertTrue(data.isNull("actor"))
    }

    @Test fun pageEmbeddedDtsgWorksWithoutRuntimeTokenModule() = fixture(bootstrap = "html") { gateway, _, _ ->
        val data = gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", JSONObject(),
            "https://www.instagram.com/sample/").getJSONObject("data")
        assertEquals("999999999999999", data.getString("doc"))
    }

    @Test fun officialHomeProvidesMissingMobileBootstrapWithoutOpeningStoryViewer() = fixture(bootstrap = "home") { gateway, _, _ ->
        val data = gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", JSONObject(),
            "https://www.instagram.com/sample/").getJSONObject("data")
        assertEquals("999999999999999", data.getString("doc"))
    }

    @Test fun mismatchedBrowserViewerStopsBeforeMediaAndDoesNotReturnEmptyContent() = fixture(identity = "456") { gateway, _, requests ->
        try { gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", JSONObject(), "https://www.instagram.com/sample/"); fail() }
        catch (_: AppError.LoginRequired) { }
        assertEquals(2, requests.get())
    }

    @Test fun browserRateLimitPausesRequestsWithoutSwitchingTransportOrRepeating() = fixture(status = 429) { gateway, store, requests ->
        try { gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", JSONObject(), "https://www.instagram.com/sample/"); fail() }
        catch (_: AppError.RateLimited) { }
        val before = requests.get()
        try { gateway.graph("29341065465524437", "PolarisStoriesV3ReelPageStandaloneQuery", JSONObject(), "https://www.instagram.com/sample/"); fail() }
        catch (_: AppError.RateLimited) { }
        assertEquals(before, requests.get())
        assertNotNull(store.get())
    }
}
