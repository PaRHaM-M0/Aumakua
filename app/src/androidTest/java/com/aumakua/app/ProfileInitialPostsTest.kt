package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import com.aumakua.app.ui.browser.BrowserScreen
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Regression, NOT live upstream proof: opening a fresh profile must request posts
 * and decode its three grid covers without tapping the Posts tab or seeding UI state. */
@RunWith(AndroidJUnit4::class)
class ProfileInitialPostsTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun freshProfileAutomaticallyLoadsPostGridAndDecodesEveryCover() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val container = (context.applicationContext as AumakuaApp).container
        val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        val bytes = java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        val pages = AtomicInteger()
        val covers = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertNull("No account cookies on guest test", request.header("Cookie"))
            val image = request.url.host == "cdn.invalid"
            val body = if (image) { covers.incrementAndGet(); bytes } else {
                assertEquals("/fixture/", request.url.encodedPath)
                pages.incrementAndGet()
                """<script type="application/json">{"xig_user_by_username":{"pk":"123","id":"opaque-page","username":"fixture","is_private":false,
                "polaris_ordered_timeline_connection":{"edges":[
                {"node":{"id":"101","code":"ABC","display_url":"https://cdn.invalid/one.png"}},
                {"node":{"id":"102","code":"ABD","display_url":"https://cdn.invalid/two.png"}},
                {"node":{"id":"103","code":"ABE","display_url":"https://cdn.invalid/three.png"}}
                ],"page_info":{"has_next_page":false}}}}</script>""".toByteArray()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body(body.toResponseBody((if (image) "image/png" else "text/html").toMediaType())).build()
        }.build()
        val loader = coil.ImageLoader.Builder(context).okHttpClient(client).diskCache(null).memoryCache(null).build()
        val api = SessionApi(container.session, PublicInstagramClient(client))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                    BrowserScreen(container, "fixture", {}, {}, {}, {}, {}, api, loader)
                } } }
                compose.waitUntil(15000) { pages.get() == 1 && compose.onAllNodesWithTag("profile-post-grid").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("profile-post-grid").performScrollToNode(hasTestTag("profile-post-tile"))
                compose.waitUntil(15000) {
                    val images = compose.onAllNodesWithTag("profile-post-image", useUnmergedTree = true).fetchSemanticsNodes()
                    images.size == 3 && images.all { it.config[SemanticsProperties.StateDescription] == "loaded" }
                }
                assertEquals("Only the served first page is needed", 1, pages.get())
                assertEquals(3, covers.get())
            }
        } finally { loader.shutdown(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
    }
}
