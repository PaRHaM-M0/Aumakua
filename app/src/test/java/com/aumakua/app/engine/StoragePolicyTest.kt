package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class StoragePolicyTest {
    @Test fun `cleaning never evicts a resumable paused queued or running task`() {
        for (state in listOf("PAUSED", "QUEUED", "RUNNING")) for (manual in listOf(false, true))
            assertFalse(StoragePolicy.mayRemove(state, 1, 1, Long.MAX_VALUE, manual))
    }
    @Test fun `completed copies are immediately disposable and failures expire after a day`() {
        for (state in listOf("DONE", "CANCELED")) assertTrue(StoragePolicy.mayRemove(state, null, 100, 100, false))
        assertFalse(StoragePolicy.mayRemove("FAILED", 100, 1, 1000, false))
        assertTrue(StoragePolicy.mayRemove("FAILED", 100, 1, 100 + StoragePolicy.RETENTION_MS, false))
        assertTrue(StoragePolicy.mayRemove("FAILED", 100, 1, 1000, true))
        assertFalse(StoragePolicy.mayRemove(null, null, 100, 101, true))
        assertTrue(StoragePolicy.mayRemove(null, null, 100, 100 + StoragePolicy.RETENTION_MS, false))
    }
}
