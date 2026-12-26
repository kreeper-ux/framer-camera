package app.rakurs.camera

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Surface
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import app.rakurs.core.Calibration
import app.rakurs.core.FramingEngine
import app.rakurs.core.Leveling
import app.rakurs.core.Overlay
import app.rakurs.core.Phase
import app.rakurs.data.Settings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.pow

enum class Flash(val mode: Int) {
    OFF(ImageCapture.FLASH_MODE_OFF), AUTO(ImageCapture.FLASH_MODE_AUTO), ON(ImageCapture.FLASH_MODE_ON)
}

data class CameraUi(
    val phase: Phase = Phase.IDLE,
    val aligned: Boolean = false,
    /** Как держат телефон: 0 портрет, 1 и -1 альбомная. */
    val quarter: Int = 0,
    val zoom: Float = 1f,
    val zoomSteps: List<Float> = emptyList(),
    val flash: Flash = Flash.OFF,
    val hasFlash: Boolean = false,
    /** Задержка спуска в секундах. */
    val timer: Int = 0,
    val countdown: Int = 0,
    val capturing: Boolean = false,
    val hint: String = HINT_IDLE,
    val error: String? = null,
)

const val HINT_IDLE = "Жёлтая кнопка найдёт лучший кадр"

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    val engine = FramingEngine()
    internal val analyzer = FrameAnalyzer(engine)
    private val session = CameraSession(app, engine)
    private val rotation = RotationSource(app, engine)
    private val state = MutableStateFlow(CameraUi())
    val ui = state.asStateFlow()

    private val settings = Settings.of(app)
    private var minZoom = 1f
    private var maxZoom = 1f
    private var zoomJob: Job? = null
    private var shotJob: Job? = null
    private var watchJob: Job? = null

    // Найденные поправки к углу обзора и часам камеры относятся к самому телефону, поэтому храним их.
    private val prefs = app.getSharedPreferences("camera", Context.MODE_PRIVATE)

    init {
        engine.camera.calibration = Calibration(prefs.getFloat("offset", 0f), prefs.getFloat("focal", 0f))
        engine.listener = object : FramingEngine.Listener {
            // Вызывается из потоков камеры и видеокарты.
            override fun onPhase(phase: Phase) {
                viewModelScope.launch { refresh() }
            }

            override fun onAligned(targetZoom: Float) {
                viewModelScope.launch {
                    vibrate()
                    autoZoom(targetZoom)
                }
            }
        }
    }

    fun bind(owner: LifecycleOwner, surface: Preview.SurfaceProvider) {
        session.bind(
            owner, surface, analyzer,
            onReady = { min, max, flash ->
                minZoom = min
                maxZoom = max
                state.update { it.copy(zoomSteps = zoomSteps(min, max), hasFlash = flash, zoom = session.zoom, error = null) }
            },
            onError = { state.update { s -> s.copy(error = "Камера недоступна. Закройте другие приложения с камерой") } },
        )
    }

    fun unbind() = session.unbind()

    fun resume() {
        rotation.start()
        watchJob = viewModelScope.launch {
            while (true) {
                refresh()
                delay(120)
            }
        }
    }

    fun pause() {
        watchJob?.cancel()
        rotation.stop()
        // После паузы датчик может начать отсчёт поворота заново, старая рамка потеряет место.
        engine.reset()
        val c = engine.camera.calibration
        prefs.edit { putFloat("offset", c.offsetSec).putFloat("focal", c.logFocal) }
        cancelCountdown()
    }

    // region Кадрирование

    fun scan() {
        stopZoom()
        engine.startScan()
    }

    /** Начать заново: рамка исчезает, зум возвращается к исходному. */
    fun restart(message: String? = null) {
        note = message
        noteUntil = SystemClock.uptimeMillis() + 3_000
        engine.reset()
        zoomTo(1f)
    }

    private fun vibrate() {
        if (!settings.prefs.value.haptics) return
        val v = getApplication<Application>().getSystemService(Vibrator::class.java) ?: return
        if (v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    /** Короткое сообщение вместо подсказки, например «Сохранено». */
    private var note: String? = null
    private var noteUntil = 0L

    private fun refresh() {
        if (SystemClock.uptimeMillis() > noteUntil) note = null
        val o = engine.lastOverlay
        val phase = engine.currentPhase()
        val level = engine.levelAt(SystemClock.elapsedRealtimeNanos())
        state.update {
            it.copy(
                phase = phase, aligned = o.aligned, hint = note?.takeIf { phase == Phase.IDLE } ?: hint(phase, o),
                quarter = if (level === Leveling.Flat) it.quarter else level.quarter,
            )
        }
    }

    private fun hint(phase: Phase, o: Overlay): String = when (phase) {
        Phase.IDLE -> HINT_IDLE
        Phase.SCANNING -> "Ищу лучший кадр, держите телефон ровно"
        Phase.ADJUSTING -> "Отпустите, и рамка закрепится на объекте"
        Phase.ZOOMING -> "Приближаю"
        Phase.READY -> if (o.aligned) "Готово, снимайте" else "Верните крестик в центр рамки"
        Phase.GUIDING -> {
            val b = o.box
            if (b != null && b.center.length() < 0.12f && abs(b.roll) > 0.06f) "Выровняйте наклон телефона"
            else "Поверните телефон: крестик на жёлтую точку"
        }
    }

    // endregion

    // region Зум

    fun zoomTo(target: Float) {
        stopZoom()
        animateZoom(target, 320) {}
    }

    private fun autoZoom(target: Float) {
        zoomJob?.cancel()
        animateZoom(target, 750) {
            engine.onZoomFinished()
            focus(0.5f, 0.5f)
        }
    }

    fun focus(x: Float, y: Float) = session.focus(x, y)

    /** Плавно ведёт зум; в логарифме скорость на глаз одинаковая. */
    private fun animateZoom(target: Float, millis: Int, onDone: () -> Unit) {
        val to = target.coerceIn(minZoom, maxZoom)
        zoomJob = viewModelScope.launch {
            val from = state.value.zoom
            val start = System.nanoTime()
            while (true) {
                val t = ((System.nanoTime() - start) / 1e6f / millis).coerceAtMost(1f)
                val e = t * t * (3 - 2 * t)
                applyZoom(from * (to / from).pow(e))
                if (t >= 1f) break
                delay(16)
            }
            onDone()
        }
    }

    fun pinch(factor: Float) {
        stopZoom()
        applyZoom((state.value.zoom * factor).coerceIn(minZoom, maxZoom))
    }

    /** Пользователь перехватил зум: автозум прерывается, рамка остаётся на объекте. */
    private fun stopZoom() {
        zoomJob?.cancel()
        engine.onZoomFinished()
    }

    private fun applyZoom(z: Float) {
        session.setZoom(z)
        state.update { it.copy(zoom = z) }
    }

    // endregion

    fun nextFlash() {
        val next = Flash.entries[(state.value.flash.ordinal + 1) % Flash.entries.size]
        session.flashMode = next.mode
        state.update { it.copy(flash = next) }
    }

    fun nextTimer() = state.update { it.copy(timer = when (it.timer) { 0 -> 3; 3 -> 10; else -> 0 }) }

    fun shutter(onPhoto: (File) -> Unit) {
        if (state.value.countdown > 0) return cancelCountdown()
        if (state.value.capturing) return
        shotJob = viewModelScope.launch {
            for (s in state.value.timer downTo 1) {
                state.update { it.copy(countdown = s) }
                delay(1000)
            }
            state.update { it.copy(countdown = 0, capturing = true) }
            val dir = File(getApplication<Application>().filesDir, "shots").apply { mkdirs() }
            // Прошлый снимок уже сохранён или удалён.
            dir.listFiles()?.forEach(File::delete)
            val file = File(dir, "shot_${System.currentTimeMillis()}.jpg")
            session.takePhoto(
                file, photoRotation(state.value.quarter),
                onSaved = {
                    state.update { it.copy(capturing = false) }
                    onPhoto(file)
                },
                onError = { state.update { it.copy(capturing = false, error = "Снимок не получился, попробуйте ещё раз") } },
            )
        }
    }

    private fun cancelCountdown() {
        if (state.value.countdown == 0) return
        shotJob?.cancel()
        state.update { it.copy(countdown = 0) }
    }

    override fun onCleared() {
        rotation.stop()
        session.close()
        analyzer.close()
    }

    companion object {
        private fun photoRotation(quarter: Int) = when (quarter) {
            1 -> Surface.ROTATION_90
            -1 -> Surface.ROTATION_270
            2 -> Surface.ROTATION_180
            else -> Surface.ROTATION_0
        }

        /** Только те значения, которые телефон действительно умеет. */
        fun zoomSteps(min: Float, max: Float): List<Float> {
            val wide = if (min < 0.95f) listOf(if (abs(min - 0.5f) < 0.06f) 0.5f.coerceAtLeast(min) else min) else emptyList()
            return wide + listOf(1f, 2f, 4f, 8f).filter { it <= max + 0.01f }
        }
    }
}
