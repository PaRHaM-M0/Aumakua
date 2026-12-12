package com.aumakua.app

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.data.session.SessionStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SessionPrivacyTest {
    @Test fun encryptedSessionRoundtripAndLegacyPlaintextRemoval() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val synthetic = "TEST_ONLY_SYNTHETIC_SESSION_NOT_A_CREDENTIAL"
        val legacy = context.getSharedPreferences("aumakua_session_fallback", Context.MODE_PRIVATE)
        assertTrue(legacy.edit().putString("cookies", synthetic).commit())
        val store = SessionStore(context)
        try {
            assertFalse(File(context.applicationInfo.dataDir, "shared_prefs/aumakua_session_fallback.xml").exists())
            store.save(SessionStore.Session("offline", "123", mapOf("sessionid" to synthetic)))
            assertEquals(synthetic, store.get()?.cookies?.get("sessionid"))
            store.recordRefusal(com.aumakua.app.core.AppError.Challenge)
            try { SessionStore(context).assertRequestsAllowed(); fail("Must pause across store instances") }
            catch (_: com.aumakua.app.core.AppError.Challenge) { }
            store.save(SessionStore.Session("offline", "123", mapOf("sessionid" to synthetic)))
            store.assertRequestsAllowed()
            val file = File(context.applicationInfo.dataDir, "shared_prefs/aumakua_session.xml")
            assertTrue(file.exists())
            assertFalse(file.readText().contains(synthetic))
        } finally { store.clear() }
        assertNull(store.get())
    }
}
