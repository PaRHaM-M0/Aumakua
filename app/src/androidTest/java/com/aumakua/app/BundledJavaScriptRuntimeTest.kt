package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/** Executes the exact APK-installed runtime, not a host-side substitute. */
@RunWith(AndroidJUnit4::class)
class BundledJavaScriptRuntimeTest {
    @Test fun installedQuickJsExecutesModernJavaScript() = kotlinx.coroutines.runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Match production initialization and the wrapper's native library environment.
        // Running the binary before package extraction can fail for reasons unrelated to JS.
        com.aumakua.app.engine.ExternalEngine.runtimeVersion(context)
        val runtime = File(context.applicationInfo.nativeLibraryDir, "libqjs.so")
        assertTrue("QuickJS must be APK-installed and executable", runtime.canExecute())
        val versionProcess = ProcessBuilder(runtime.absolutePath, "--version").redirectErrorStream(true).start()
        assertTrue("Runtime version probe timed out", versionProcess.waitFor(15, TimeUnit.SECONDS))
        val version = versionProcess.inputStream.bufferedReader().use { it.readText() }
        assertEquals("Replacement runtime version failed", 0, versionProcess.exitValue())
        assertTrue("Must execute the fixed pinned runtime, not wrapper's April 2025 binary", version.contains("0.18.0"))
        val script = File.createTempFile("runtime-", ".js", context.cacheDir)
        try {
            script.writeText("const f = async () => { const x = {a: [3, 7]}; console.log(JSON.stringify({sum: x?.a.reduce((a,b) => a+b, 0), bigint: String(12345678901234567890n)})); }; f();")
            val process = ProcessBuilder(runtime.absolutePath, "--script", script.absolutePath).redirectErrorStream(true).apply {
                environment()["LD_LIBRARY_PATH"] = listOf("python", "ffmpeg").joinToString(":") {
                    File(context.noBackupFilesDir, "youtubedl-android/packages/$it/usr/lib").absolutePath
                }
            }.start()
            assertTrue("JavaScript process timed out", process.waitFor(15, TimeUnit.SECONDS))
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            assertEquals("Fixed offline JavaScript process failed: ${output.take(500)}", 0, process.exitValue())
            assertEquals("{\"sum\":10,\"bigint\":\"12345678901234567890\"}", output)
        } finally { script.delete() }
    }
}
