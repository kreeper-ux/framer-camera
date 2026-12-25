package app.rakurs.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import app.rakurs.core.FramingEngine
import app.rakurs.core.Quat

/** Передаёт движку повороты телефона: гироскоп с акселерометром, без компаса. */
class RotationSource(context: Context, private val engine: FramingEngine) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private var thread: HandlerThread? = null
    private val q = FloatArray(4)

    fun start() {
        val s = sensor ?: return
        if (thread != null) return
        val t = HandlerThread("rotation").apply { start() }
        thread = t
        engine.hasRotation = manager.registerListener(this, s, 5_000, Handler(t.looper))
    }

    fun stop() {
        manager.unregisterListener(this)
        thread?.quitSafely()
        thread = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getQuaternionFromVector(q, e.values)
        engine.rotations.add(FrameClock.normalize(e.timestamp), Quat(q[0], q[1], q[2], q[3]))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
