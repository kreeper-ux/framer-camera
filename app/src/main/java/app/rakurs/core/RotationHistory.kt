package app.rakurs.core

/** Повороты телефона за последние секунды: позволяет узнать положение ровно в момент съёмки кадра. */
class RotationHistory(private val capacity: Int = 1024) {
    private val times = LongArray(capacity)
    private val quats = arrayOfNulls<Quat>(capacity)
    private var next = 0
    private var size = 0

    val isEmpty get() = size == 0

    @Synchronized
    fun add(timeNs: Long, q: Quat) {
        if (size > 0 && timeNs <= times[(next - 1 + capacity) % capacity]) return
        times[next] = timeNs
        quats[next] = q
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    /** Поворот в момент timeNs с интерполяцией; вне диапазона берётся ближайший замер. */
    @Synchronized
    fun at(timeNs: Long): Quat {
        if (size == 0) return Quat.Identity
        var newer = (next - 1 + capacity) % capacity
        if (timeNs >= times[newer]) return quats[newer]!!
        for (k in 1 until size) {
            val i = (next - 1 - k + 2 * capacity) % capacity
            if (times[i] <= timeNs) {
                val t = (timeNs - times[i]).toFloat() / (times[newer] - times[i])
                return Quat.slerp(quats[i]!!, quats[newer]!!, t)
            }
            newer = i
        }
        return quats[newer]!!
    }
}

/** Фактический зум по кадрам: камера применяет новый зум с задержкой в несколько кадров. */
class ZoomHistory(private val capacity: Int = 64) {
    private val times = LongArray(capacity)
    private val values = FloatArray(capacity)
    private var next = 0
    private var size = 0

    @Synchronized
    fun add(timeNs: Long, zoom: Float) {
        times[next] = timeNs
        values[next] = zoom
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    /** Зум кадра timeNs: последний известный не позже него. */
    @Synchronized
    fun at(timeNs: Long): Float {
        var best = -1
        for (i in 0 until size) {
            if (times[i] <= timeNs + 1_000_000 && (best < 0 || times[i] > times[best])) best = i
        }
        if (best >= 0) return values[best]
        return if (size > 0) values[(next - 1 + capacity) % capacity] else 1f
    }
}
