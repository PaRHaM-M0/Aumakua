package com.aumakua.app.work

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Data
import androidx.work.WorkManager
import com.aumakua.app.data.db.ScheduleEntity
import java.util.TimeZone

/**
 * Persists one-shot WorkManager jobs that fire at each schedule's next
 * occurrence; after every run the job reschedules itself (survives reboots
 * because WorkManager persists pending work).
 */
object Scheduler {

    private fun uniqueName(id: Long) = "schedule_$id"

    fun schedule(context: Context, schedule: ScheduleEntity) {
        if (!schedule.enabled) {
            cancel(context, schedule.id)
            return
        }
        val tz = TimeZone.getDefault()
        val delay = SchedulePlanner.delayFor(
            schedule.hour, schedule.minute, schedule.daysMask,
            System.currentTimeMillis(), tz,
        )
        if (delay <= 0L && delay != Long.MAX_VALUE / 4) {
            // fall through: delayFor is never negative
        }
        val req = OneTimeWorkRequestBuilder<ScheduleWorker>()
            .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putLong(ScheduleWorker.KEY_SCHEDULE_ID, schedule.id).build())
            .addTag(uniqueName(schedule.id))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(uniqueName(schedule.id), ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(context: Context, id: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(id))
    }
}
