package app.rakurs

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import app.rakurs.camera.FrameAnalyzer
import java.io.DataOutputStream
import java.io.File

/** Пишет кадры и показания датчика в файл, чтобы повторить полёт рамки на компьютере (RecordedSwingTest). */
class Recorder(context: Context, private val analyzer: FrameAnalyzer, file: File) : SensorEventListener, AutoCloseable {
    private val out = DataOutputStream(file.outputStream().buffered(1 shl 20))
    private val thread = HandlerThread("rec").apply { start() }
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val q = FloatArray(4)

    init {
        sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR), 5_000, Handler(thread.looper))
        analyzer.onFrame = { t, raw, img ->
            synchronized(out) {
                out.writeByte(1)
                out.writeLong(t)
                out.writeLong(raw)
                out.writeLong(SystemClock.elapsedRealtimeNanos())
                out.write(img.data)
            }
        }
    }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getQuaternionFromVector(q, e.values)
        synchronized(out) {
            out.writeByte(2)
            out.writeLong(e.timestamp)
            out.writeLong(SystemClock.elapsedRealtimeNanos())
            q.forEach(out::writeFloat)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun close() {
        analyzer.onFrame = null
        sensors.unregisterListener(this)
        thread.quitSafely()
        thread.join()
        synchronized(out) { out.close() }
    }
}
