package com.aumakua.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import com.aumakua.app.AumakuaApp
import java.util.Calendar
import java.util.TimeZone

/** Fires a user schedule: runs the monitor for its target, then reschedules. */
class ScheduleWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    private val container get() = (applicationContext as AumakuaApp).container

    override suspend fun doWork(): Result {
        val scheduleId = inputData.getLong(KEY_SCHEDULE_ID, -1L)
        val schedule = container.schedulesRepo.getById(scheduleId) ?: return Result.success()
        if (!schedule.enabled) {
            Scheduler.cancel(applicationContext, schedule.id)
            return Result.success()
        }

        // Doze may deliver the job late — only run if the day matches.
        val tz = TimeZone.getDefault()
        val now = Calendar.getInstance(tz)
        val todayMatches = SchedulePlanner.isEnabledOn(
            schedule.daysMask,
            now.get(Calendar.DAY_OF_WEEK),
        )
        if (todayMatches) {
            val pageId = schedule.targetPageId ?: -1L
            val req = OneTimeWorkRequestBuilder<MonitorWorker>()
                .setInputData(
                    Data.Builder()
                        .putLong(MonitorWorker.KEY_PAGE_ID, pageId)
                        .putString(MonitorWorker.KEY_BEHAVIOR, schedule.behavior)
                        .putString(MonitorWorker.KEY_TRIGGER, MonitorWorker.TRIGGER_SCHEDULE)
                        .build(),
                )
                .addTag(MonitorWorker.uniqueName(pageId))
                .build()
            androidx.work.WorkManager.getInstance(applicationContext)
                .enqueueUniqueWork(
                    MonitorWorker.uniqueName(pageId),
                    androidx.work.ExistingWorkPolicy.KEEP,
                    req,
                )
            container.schedulesRepo.markRun(schedule.id, System.currentTimeMillis())
        }

        // Reschedule for the next occurrence.
        Scheduler.schedule(applicationContext, schedule)
        return Result.success()
    }

    companion object {
        const val KEY_SCHEDULE_ID = "schedule_id"
    }
}
