package app.rakurs.camera

import android.os.SystemClock

/**
 * Приводит метки времени камеры и датчиков к одним часам (elapsedRealtimeNanos).
 * Часть телефонов отдаёт время камеры без учёта сна, и разница может составлять часы.
 */
object FrameClock {
    fun normalize(stampNs: Long): Long {
        val now = SystemClock.elapsedRealtimeNanos()
        if (now - stampNs in FRESH) return stampNs
        val shifted = stampNs + (now - System.nanoTime())
        if (now - shifted in FRESH) return shifted
        return now - 60_000_000L
    }

    private val FRESH = -50_000_000L..2_000_000_000L
}
