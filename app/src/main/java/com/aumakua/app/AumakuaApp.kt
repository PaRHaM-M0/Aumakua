package com.aumakua.app

import android.app.Application
import kotlinx.coroutines.launch
import com.aumakua.app.di.AppContainer
import com.aumakua.app.work.NotificationHelper

class AumakuaApp : Application(), coil.ImageLoaderFactory {
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .okHttpClient { com.aumakua.app.engine.Http.client.newBuilder()
            .readTimeout(0, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build() }
        .diskCache { coil.disk.DiskCache.Builder().directory(java.io.File(cacheDir, "image_cache"))
            .maxSizeBytes(24L * 1024 * 1024).build() }
        .build()

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)
        val cleanup = androidx.work.PeriodicWorkRequestBuilder<com.aumakua.app.work.StorageCleanupWorker>(
            24, java.util.concurrent.TimeUnit.HOURS).build()
        androidx.work.WorkManager.getInstance(this).enqueueUniquePeriodicWork("storage-maintenance",
            androidx.work.ExistingPeriodicWorkPolicy.KEEP, cleanup)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { com.aumakua.app.work.DownloadLauncher.recoverUnscheduled(container) }
            runCatching { com.aumakua.app.work.StorageMaintenance.sweep(container) }
        }
    }
}
