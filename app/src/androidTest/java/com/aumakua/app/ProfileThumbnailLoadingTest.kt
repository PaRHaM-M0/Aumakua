package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import com.aumakua.app.ui.components.PostGridTile
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class ProfileThumbnailLoadingTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun gridDecodesServedFallbackImageAfterForbiddenFirstRendition() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        val bytes = java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        val requests = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertNull(chain.request().header("Cookie"))
            requests += chain.request().url.toString()
            val good = chain.request().url.encodedPath == "/fallback.png"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (good) 200 else 403).message("Fixture")
                .body((if (good) bytes else byteArrayOf()).toResponseBody("image/png".toMediaType())).build()
        }.build()
        val loader = coil.ImageLoader.Builder(context).okHttpClient(client).diskCache(null).memoryCache(null).build()
        val post = ThumbnailMedia.from(ExternalMedia("55", "Fixture", "fixture", "https://cdn.invalid/first.png?signature=fixture", emptyList(), false),
            "https://www.instagram.com/p/fixture/")!!.copy(items = emptyList(), previewUrls = listOf("https://cdn.invalid/fallback.png?signature=fixture"))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.setContent { MaterialTheme { Box(Modifier.size(100.dp)) { PostGridTile(post, false, {}, {}, loader) } } } }
                try {
                    compose.waitUntil(15000) {
                        runCatching { compose.onNodeWithTag("profile-post-image", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "loaded" && requests.size == 2 }.getOrDefault(false)
                    }
                } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {
                    val state = runCatching { compose.onNodeWithTag("profile-post-image", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.StateDescription] }.getOrDefault("no-node")
                    throw AssertionError("code=fixture-grid-$state-requests-${requests.size}")
                }
                assertEquals(listOf("https://cdn.invalid/first.png?signature=fixture", "https://cdn.invalid/fallback.png?signature=fixture"), requests.toList())
            }
        } finally { loader.shutdown() }
    }
}
