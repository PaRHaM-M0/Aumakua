package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class InstagramOperationsTest {
    @Test fun `operation id is read from its exact module without executing code`() {
        val script = """__d("Unrelated_instagramRelayOperation",[],(function(a,b,c,d,e,f){e.exports="99999"}),null);
            __d("PolarisStoriesV3ReelPageStandaloneQuery_instagramRelayOperation",[],(function(a,b,c,d,e,f){e.exports="123456789012345"}),null);"""
        assertEquals(mapOf("PolarisStoriesV3ReelPageStandaloneQuery" to "123456789012345"), InstagramOperations.ids(script))
        assertTrue(InstagramOperations.ids("""__d("PolarisStoriesV3ReelPageStandaloneQuery_instagramRelayOperation",[],function(){f.exports=evil()});""").isEmpty())
    }
    @Test fun `bundle discovery is origin bounded deduplicated and capped`() {
        val good = "https://static.cdninstagram.com/rsrc.php/v4/a.js"
        val html = listOf(good, good, "https://evil.example/rsrc.php/v4/b.js", "https://static.cdninstagram.com.evil.example/rsrc.php/c.js",
            "https://user@static.cdninstagram.com/rsrc.php/c.js", "http://static.cdninstagram.com/rsrc.php/c.js",
            "https://static.cdninstagram.com:8443/rsrc.php/c.js", "https://static.cdninstagram.com/account.js")
            .joinToString { "<script src='$it'></script>" }
        assertEquals(listOf(good), InstagramOperations.bundles(html))
        assertEquals(4, InstagramOperations.bundles((1..10).joinToString { "<script src='https://static.cdninstagram.com/rsrc.php/$it.js'></script>" }).size)
    }
}
