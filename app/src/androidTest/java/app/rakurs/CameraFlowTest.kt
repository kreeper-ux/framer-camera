package app.rakurs

import android.Manifest
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.rakurs.core.Phase
import app.rakurs.core.ScreenBox
import app.rakurs.core.Vec2
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Прогон на эмуляторе с виртуальной комнатой. Телефон поворачивает скрипт tools/steer.py. */
@RunWith(AndroidJUnit4::class)
class CameraFlowTest {
    @get:Rule
    val camera: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val dir = File(inst.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }

    private fun shot(name: String) {
        device.takeScreenshot(File(dir, "$name.png"))
    }

    private fun tap(label: String) {
        val o = device.wait(Until.findObject(By.desc(label)), 5_000)
        assertNotNull("Нет кнопки «$label»", o)
        o.click()
    }

    private fun report(a: MainActivity): Phase {
        val o = a.camera.engine.lastOverlay
        val b = o.box
        Log.i("RAKURS", "BOX ${o.phase} ${b?.center?.x ?: 0f} ${b?.center?.y ?: 0f} ${b?.width ?: 0f} ${b?.roll ?: 0f} ${o.aligned} zoom=${a.camera.ui.value.zoom}")
        return o.phase
    }

    @Test
    fun findAimZoom() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }
            Thread.sleep(6_000)
            shot("01_camera")
            Log.i("RAKURS", "ZOOMS ${activity.camera.ui.value.zoomSteps} focal=${activity.camera.engine.focal1x} gyro=${activity.camera.engine.hasRotation}")
            tap("Найти лучший кадр")
            Thread.sleep(500)
            shot("02_scan")
            waitFor(20_000) { report(activity) == Phase.GUIDING || report(activity) == Phase.READY }
            shot("03_frame")
            // Сдвигаем рамку в сторону, как пальцем, и крутим телефон: рамка обязана остаться на месте.
            val engine = activity.camera.engine
            waitFor(3_000) { engine.beginAdjust() != null }
            engine.adjust(ScreenBox(Vec2(0.2f, 0.12f), 0.92f, 0f))
            Thread.sleep(400)
            shot("03_adjust")
            Recorder(inst.targetContext, activity.camera.analyzer, File(dir, "swing.bin")).use {
                engine.endAdjust()
                Log.i("RAKURS", "SWING")
                waitFor(2_500) { report(activity); false }
                shot("03_swing_a")
                waitFor(2_500) { report(activity); false }
                shot("03_swing_b")
                waitFor(4_500) { report(activity); false }
            }
            Log.i("RAKURS", "clock=${engine.clock.offsetNs / 1_000_000} ms")
            val steps = ArrayList<Phase>()
            var n = 0
            val done = waitFor(60_000) {
                val p = report(activity)
                if (steps.lastOrNull() != p) steps += p
                if (n++ % 60 == 0) shot("04_aim_%02d".format(n / 60))
                p == Phase.READY
            }
            Log.i("RAKURS", "PHASES $steps done=$done")
            Thread.sleep(800)
            shot("05_ready")
            assertTrue("Кадр не выбран: $steps", steps.isNotEmpty())
        }
    }

    private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (ok()) return true
            Thread.sleep(60)
        }
        return false
    }
}
