package app.rakurs

import android.Manifest
import android.provider.MediaStore
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.rakurs.core.LookId
import app.rakurs.core.Phase
import app.rakurs.core.ScreenBox
import app.rakurs.core.Vec2
import app.rakurs.data.Settings
import app.rakurs.editor.Looks
import org.junit.Assert.assertEquals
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

    /** Рабочий стол медленного эмулятора иногда зависает и показывает своё окно поверх приложения. */
    private fun closeSystemDialog() {
        device.findObject(By.text("Wait"))?.click()
        device.waitForIdle(1_000)
    }

    private fun tap(label: String) {
        closeSystemDialog()
        val o = device.wait(Until.findObject(By.desc(label)), 5_000)
        assertNotNull("Нет кнопки «$label»", o)
        o.click()
    }

    private fun photos(): Set<String> {
        val c = inst.targetContext.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT),
            null, null, null,
        )!!
        return c.use { generateSequence { if (it.moveToNext()) "${it.getString(0)}${it.getString(1)} ${it.getInt(2)}x${it.getInt(3)}" else null }.toSet() }
    }

    private fun tapText(text: String) {
        closeSystemDialog()
        val o = device.wait(Until.findObject(By.text(text)), 3_000) ?: run {
            // Плитка за краем ряда: прокручиваем.
            device.swipe(device.displayWidth * 3 / 4, device.displayHeight * 72 / 100, device.displayWidth / 5, device.displayHeight * 72 / 100, 30)
            device.wait(Until.findObject(By.text(text)), 3_000)
        }
        assertNotNull("Нет «$text»", o)
        o!!.click()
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
            Thread.sleep(4_200)
            shot("00_welcome")
            tapText("Продолжить без аккаунта")
            Thread.sleep(4_000)
            shot("01_camera")
            assertPreviewVisible(File(dir, "01_camera.png")) { shot("01_camera") }
            Log.i("RAKURS", "ZOOMS ${activity.camera.ui.value.zoomSteps} focal=${activity.camera.engine.camera.focal1x} gyro=${activity.camera.engine.hasRotation}")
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
            Log.i("RAKURS", "clock=${engine.camera.calibration.offsetNs / 1_000_000} ms, focal x${engine.camera.calibration.focalScale}")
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
            assertTrue("Рамка не наведена: $steps", done)
            assertPreviewVisible(File(dir, "05_ready.png")) { shot("05_ready") }

            tap("Снять")
            waitFor(20_000) { activity.editor.ui.value.thumbs.size == Looks.size }
            Log.i("RAKURS", "EDITOR ${activity.editor.ui.value.suggested} ${activity.editor.ui.value.error}")
            Thread.sleep(800)
            shot("06_looks")
            tapText("Газетный")
            Thread.sleep(900)
            shot("07_news")
            tapText("Коррекция")
            Thread.sleep(600)
            shot("08_adjust")
            tapText("Эффекты")
            Thread.sleep(600)
            shot("09_effects")
            tapText("Рамки")
            Thread.sleep(600)
            tapText("Полароид")
            Thread.sleep(900)
            shot("10_polaroid")
            tapText("Плёнка")
            Thread.sleep(900)
            shot("11_film")
            tap("Отменить")
            tap("Отменить")
            tap("Отменить")
            Thread.sleep(900)
            shot("12_undo")

            tap("Повторить")
            tap("Повторить")
            val before = photos()
            tapText("Сохранить")
            assertTrue("Не вернулись в камеру", waitFor(20_000) { activity.camera.ui.value.hint.startsWith("Сохранено") })
            Thread.sleep(3_000)
            shot("13_saved")
            // Камера снова работает после редактора.
            assertPreviewVisible(File(dir, "13_saved.png")) { shot("13_saved") }
            val after = photos()
            Log.i("RAKURS", "GALLERY ${after - before}")
            assertEquals("В галерее один файл, уже с образом", 1, (after - before).size)

            // Повторная правка обновляет тот же файл, а не добавляет второй.
            tap("Снимки")
            Thread.sleep(1_500)
            shot("14_library")
            val tile = device.wait(Until.findObject(By.descStartsWith("Снимок")), 5_000)
            assertNotNull("Снимка нет в списке", tile)
            tile.click()
            Thread.sleep(1_500)
            shot("15_viewer")
            tapText("Изменить")
            assertTrue("Правки не открылись", waitFor(20_000) { activity.editor.ui.value.thumbs.size == Looks.size && activity.editor.ui.value.preview != null })
            assertEquals("Прежние правки на месте", LookId.NEWSPAPER, activity.editor.ui.value.edit.look)
            Thread.sleep(700)
            shot("16_reopen")
            tapText("Рамки")
            Thread.sleep(500)
            tapText("Белая")
            Thread.sleep(700)
            tapText("Сохранить")
            assertNotNull("Не вернулись к снимку", device.wait(Until.findObject(By.text("Поделиться")), 20_000))
            Thread.sleep(1_000)
            shot("17_updated")
            val again = photos()
            Log.i("RAKURS", "GALLERY2 ${again - before}")
            assertEquals("Файл обновлён, а не продублирован", 1, (again - before).size)
            tap("Назад")
            Thread.sleep(500)
            tap("Назад")
            Thread.sleep(500)
            tap("Профиль и настройки")
            Thread.sleep(900)
            shot("18_settings")
            activity.runOnUiThread { Settings.of(activity).signIn("ivan.petrov92@gmail.com") }
            Thread.sleep(700)
            shot("19_profile")
            tapText("Конфиденциальность")
            Thread.sleep(900)
            shot("20_privacy")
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
