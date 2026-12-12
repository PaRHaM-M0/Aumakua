package com.aumakua.app.work

import org.junit.Assert.*
import org.junit.Test

class UpdateAbiTest {
    private val names = listOf("Aumakua-v1.1.0-arm64-v8a.apk", "Aumakua-v1.1.0-x86_64.apk")
    @Test fun `selects matching phone and Intel assets regardless of list order`() {
        assertEquals(names[0], UpdateChecker.selectApkName(names.reversed(), "1.1.0", listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(names[1], UpdateChecker.selectApkName(names, "1.1.0", listOf("x86_64", "x86")))
        assertNull(UpdateChecker.selectApkName(names, "1.1.0", listOf("armeabi-v7a")))
    }
    @Test fun `old universal remains supported but does not override matching ABI`() {
        val universal = "Aumakua-v1.1.0.apk"
        assertEquals(names[1], UpdateChecker.selectApkName(names + universal, "1.1.0", listOf("x86_64")))
        assertEquals(universal, UpdateChecker.selectApkName(listOf(universal), "1.1.0", listOf("arm64-v8a")))
        assertNull(UpdateChecker.selectApkName(names, "9.0.0", listOf("arm64-v8a")))
    }
}
