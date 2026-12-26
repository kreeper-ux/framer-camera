package app.rakurs

import android.Manifest
import android.os.Environment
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
import app.rakurs.data.Settings
import app.rakurs.editor.Looks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Старый Android и камера с зумом: автозум до размера рамки и запись в галерею через файлы. */
@RunWith(AndroidJUnit4::class)
class AutoZoomTest {
    @get:Rule
    val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val dir = File(inst.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }

    private fun shot(name: String) = device.takeScreenshot(File(dir, "z_$name.png"))

    private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (ok()) return true
            Thread.sleep(50)
        }
        return false
    }

    @Test
    fun zoomsToFrame() {
        // Первый экран проверяет CameraFlowTest, здесь он не нужен.
        Settings.of(inst.targetContext).update { it.copy(welcomed = true) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var a: MainActivity
            scenario.onActivity { a = it }
            val vm = a.camera
            assertTrue("Камера не открылась", waitFor(20_000) { vm.ui.value.zoomSteps.isNotEmpty() })
            Thread.sleep(3_000)
            shot("1_camera")
            assertPreviewVisible(File(dir, "z_1_camera.png")) { shot("1_camera") }
            Log.i("RAKURS", "ZOOMS ${vm.ui.value.zoomSteps} gyro=${vm.engine.hasRotation}")

            device.wait(Until.findObject(By.desc("Найти лучший кадр")), 5_000).click()
            assertTrue(waitFor(30_000) { vm.engine.currentPhase() !in setOf(Phase.IDLE, Phase.SCANNING) })
            shot("2_frame")
            if (vm.engine.maxZoom >= 2f) {
                assertTrue(waitFor(5_000) { vm.engine.beginAdjust() != null })
                vm.engine.adjust(ScreenBox(Vec2.Zero, 0.5f / vm.engine.zooms.at(Long.MAX_VALUE), 0f))
                Thread.sleep(500)
                shot("3_box")
                vm.engine.endAdjust()
            }
            val widths = ArrayList<String>()
            assertTrue("Рамка не наведена", waitFor(20_000) {
                val o = vm.engine.lastOverlay
                widths += "%.2f/%.2f".format(vm.ui.value.zoom, o.box?.width ?: 0f)
                vm.engine.currentPhase() == Phase.READY
            })
            Thread.sleep(700)
            shot("4_ready")
            val end = vm.engine.lastOverlay
            Log.i("RAKURS", "AUTOZOOM $widths итог ${vm.ui.value.zoom} рамка ${end.box?.width}")
            if (vm.engine.maxZoom >= 2f) assertEquals("Рамка стала во весь кадр", 1f, end.box!!.width, 0.04f)

            device.findObject(By.desc("Снять")).click()
            assertTrue("Редактор не открылся", waitFor(25_000) { a.editor.ui.value.thumbs.size == Looks.size })
            shot("5_editor")
            device.findObject(By.text("Рамки")).click()
            device.wait(Until.findObject(By.text("Белая")), 3_000).click()
            Thread.sleep(800)
            shot("6_white")
            device.findObject(By.text("Сохранить")).click()
            assertTrue("Не сохранилось", waitFor(25_000) { vm.ui.value.hint.startsWith("Сохранено") })
            val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Rakurs")
            assertEquals("В галерее один файл", 1, album.walk().count { it.isFile })
            Log.i("RAKURS", "ALBUM ${album.walk().filter { it.isFile }.map { "${it.name} ${it.length()}" }.toList()}")
        }
    }
}
