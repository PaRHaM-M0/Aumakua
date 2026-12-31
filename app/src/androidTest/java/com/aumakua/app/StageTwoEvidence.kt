package com.aumakua.app

import android.os.Bundle
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry

/** Emits a short, URL-free live acceptance outcome to both test status and logcat. */
internal object StageTwoEvidence {
    private val safe = Regex("[A-Za-z0-9 _=;,:./_-]+")

    fun report(message: String) {
        require(message.length in 1..1200 && "://" !in message && '?' !in message && '@' !in message && safe.matches(message)) {
            "Unsafe stage-two evidence message"
        }
        Log.i("AumakuaStage2", message)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", message)
        })
    }
}
