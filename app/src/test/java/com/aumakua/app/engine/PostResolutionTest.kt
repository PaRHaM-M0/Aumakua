package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class PostResolutionTest {
    private val post = PostInfo("123", "ABC", "https://www.instagram.com/p/ABC/", PostType.POST,
        null, null, 1, "owner", "", null, null, null, null, emptyList(), emptyList(), emptyList(), null)
    @Test fun `working public resolution is unchanged by a saved login`() {
        assertEquals(post, PostResolution.resolve({ post }, { error("Must not skip working public path") }))
    }
    @Test fun `rate limit and challenge never trigger another account attempt`() {
        for (refusal in listOf(AppError.RateLimited, AppError.Challenge)) {
            try { PostResolution.resolve({ throw refusal }, { error("Must stop after refusal") }); fail() }
            catch (error: AppError) { assertSame(refusal, error) }
        }
    }
    @Test fun `account fallback is used only when explicitly supplied`() {
        assertEquals(post, PostResolution.resolve({ throw AppError.LoginRequired }, { post }))
        try { PostResolution.resolve({ throw AppError.LoginRequired }, null); fail() }
        catch (error: AppError) { assertEquals(AppError.LoginRequired, error) }
    }
}
