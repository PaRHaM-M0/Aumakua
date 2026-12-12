package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InstagramPaginationTest {
    @Test fun `more than twelve pages can be traversed without a cap`() {
        val seen = mutableSetOf<String>()
        for (number in 1..100) assertEquals(number.toString(), InstagramPagination.next(
            JSONObject().put("next_max_id", number.toString()), seen))
        assertEquals(100, seen.size)
    }
    @Test fun `collection max_id fallback is accepted`() {
        assertEquals("next", InstagramPagination.next(JSONObject().put("max_id", "next"), mutableSetOf()))
    }
    @Test(expected = AppError.Unknown::class) fun `repeated continuation fails instead of looping`() {
        InstagramPagination.next(JSONObject().put("next_max_id", "same"), mutableSetOf("same"))
    }
    @Test(expected = AppError.Unknown::class) fun `missing continuation fails instead of truncating`() {
        InstagramPagination.next(JSONObject(), mutableSetOf())
    }
}
