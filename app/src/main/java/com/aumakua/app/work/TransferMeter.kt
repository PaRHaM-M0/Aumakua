package com.aumakua.app.work

import android.os.SystemClock
import com.aumakua.app.data.db.DownloadDao
import kotlinx.coroutines.runBlocking

/** Measurements are sampled at most twice a second. ETA is an estimate from actual
 * progress while active; restored bytes never count as newly transferred bytes. */
class TransferMeter(private val dao: DownloadDao, private val taskId: Long,
                    private val now: () -> Long = { SystemClock.elapsedRealtime() }) {
    private var lastTime = -1L
    private var lastBytes = 0L
    private var lastFraction = 0.0
    private var speed = 0.0
    private var rate = 0.0
    fun sample(bytes: Long, total: Long, overall: Double) {
        val time = now()
        if (lastTime < 0 || bytes < lastBytes || overall < lastFraction) {
            lastTime = time; lastBytes = bytes; lastFraction = overall
            speed = 0.0; rate = 0.0
            runBlocking { dao.telemetry(taskId, 0, -1, bytes, total) }
            return
        }
        val elapsed = time - lastTime
        if (elapsed < 500) return
        val seconds = elapsed / 1000.0
        val instant = (bytes - lastBytes).coerceAtLeast(0) / seconds
        speed = if (speed == 0.0) instant else speed * 0.65 + instant * 0.35
        val fractionRate = (overall - lastFraction).coerceAtLeast(0.0) / seconds
        rate = if (rate == 0.0) fractionRate else rate * 0.65 + fractionRate * 0.35
        val eta = if (rate > 0.0 && speed > 0.0 && overall in 0.0..0.999999)
            ((1.0 - overall) / rate).toLong().coerceAtLeast(0) else -1L
        runBlocking { dao.telemetry(taskId, speed.toLong(), eta, bytes, total) }
        lastTime = time; lastBytes = bytes; lastFraction = overall
    }
}
