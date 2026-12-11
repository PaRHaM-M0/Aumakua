package com.aumakua.app

import android.app.Application
import com.aumakua.app.di.AppContainer
import com.aumakua.app.work.NotificationHelper

class AumakuaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)
    }
}
