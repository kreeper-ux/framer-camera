package app.rakurs.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

enum class Phase { IDLE, SCANNING, GUIDING, ADJUSTING, ZOOMING, READY }

/** Что рисовать поверх кадра камеры. */
class Overlay(
    val phase: Phase,
    val box: ScreenBox?,
    /** Крестик совпал с центром рамки. */
    val aligned: Boolean,
)

/** Один кадр сканирования: находки детекторов в координатах экрана. */
class ScanFrame(val timeNs: Long, val image: GrayImage, val subjects: List<Subject>)

/**
 * Логика кадрирования без привязки к Android: поиск рамки, удержание её на объекте, наведение.
 *
 * Рамка не плавает по трём причинам:
 * 1) она хранится как направление в мире, а не как точка экрана;
 * 2) её положение считается на момент съёмки того кадра, который сейчас на экране;
 * 3) сдвиги, которых гироскоп не видит (шаг в сторону, движение объекта), исправляет трекер по картинке.
 */
class FramingEngine {

    interface Listener {
        fun onPhase(phase: Phase)

        /** Рамка наведена: пора плавно приблизить до targetZoom. */
        fun onAligned(targetZoom: Float)
    }

    var listener: Listener? = null

    val rotations = RotationHistory()
    val zooms = ZoomHistory()
    val clock = ClockSync()

    /** Фокусное расстояние при зуме 1x в долях ширины кадра. */
    @Volatile var focal1x = 0.85f
    @Volatile var maxZoom = 8f

    /** Есть ли датчик поворота. Без него рамку держит только трекер. */
    @Volatile var hasRotation = false

    // Поток анализа считает долго, поэтому работает вне блокировки: иначе он тормозил бы превью.
    // Трекер и находки принадлежат только ему, а смену рамки он замечает по номеру привязки.
    private val tracker = VisualTracker()
    private var trackerBinding = -1
    private val scan = ArrayList<ScanFrame>()
    private var scanBinding = -1
    @Volatile private var binding = 0

    private var phase = Phase.IDLE
    private var target: WorldBox? = null
    private var shownDir: Vec3? = null
    private var shownAt = 0L
    private var adjusting: ScreenBox? = null
    private var alignedSince = 0L
    private var aligned = false
    private var frameTime = 0L

    /** Последнее, что показано на экране: по нему интерфейс выбирает подсказку. */
    @Volatile var lastOverlay = Overlay(Phase.IDLE, null, false)
        private set

    @Synchronized fun currentPhase() = phase

    /** Как телефон расположен относительно горизонта в момент t. */
    fun levelAt(t: Long): Leveling = if (hasRotation) Leveling.of(rotationAt(t), focalAt(t)) else Leveling.Flat

    private fun focalAt(t: Long) = focal1x * zooms.at(t)
    private fun rotationAt(t: Long) = rotations.at(t + clock.offsetNs)

    private fun go(p: Phase) {
        if (phase == p) return
        phase = p
        listener?.onPhase(p)
    }

    // region Поиск кадра

    @Synchronized
    fun startScan() {
        clear()
        go(Phase.SCANNING)
    }

    @Synchronized
    fun reset() {
        clear()
        go(Phase.IDLE)
    }

    private fun clear() {
        target = null
        shownDir = null
        adjusting = null
        aligned = false
        alignedSince = 0
        binding++
    }

    /** Кадр сканирования. Возвращает true, когда рамка выбрана. Только поток анализа. */
    fun onScanFrame(f: ScanFrame): Boolean {
        val mine = binding
        if (scanBinding != mine) {
            scan.clear()
            scanBinding = mine
        }
        scan += f
        if (scan.size < SCAN_FRAMES) return false
        val q = rotationAt(f.timeNs)
        val focal = focalAt(f.timeNs)
        val level = levelAt(f.timeNs)

        // Телефон мог сдвинуться за время сканирования: переносим все находки в последний кадр.
        val moved = scan.map { s ->
            val sq = rotationAt(s.timeNs)
            val sf = focalAt(s.timeNs)
            s.subjects.map { o ->
                val now = rayToScreen(q.toDevice(sq.toWorld(screenToRay(o.rect.center, sf))), focal)
                val k = focal / sf
                Subject(level.toLevel(ScreenRect.around(now, o.rect.width * k, o.rect.height * k)), o.kind, o.yaw)
            }
        }
        scan.clear()
        val image = SceneAnalysis.levelImage(f.image, level)
        val scene = Scene(
            view = if (level.landscape) ScreenRect.around(Vec2.Zero, FRAME_ASPECT, 1f)
            else ScreenRect.around(Vec2.Zero, 1f, FRAME_ASPECT),
            subjects = SceneAnalysis.fuse(moved),
            horizonY = SceneAnalysis.findHorizon(image, level.horizonY),
            detail = DetailMap(image),
            minWidth = (zooms.at(f.timeNs) / maxZoom).coerceIn(0.18f, 1f),
        )
        val best = Composer.best(scene)
        val box = ScreenBox(level.toScreen(best.center), best.width, if (level === Leveling.Flat) 0f else level.tilt)
        val world = synchronized(this) {
            if (phase != Phase.SCANNING || binding != mine) return true
            attach(box, f.timeNs)
            // Опорный кадр берём тот же, на котором выбрана рамка: привязка точная с первого мгновения.
            trackerBinding = binding
            go(Phase.GUIDING)
            target!!
        }
        keyframe(f.image, f.timeNs, world, level.toScreen(best.focus))
        return true
    }

    // endregion

    // region Привязка и трекинг

    private fun attach(box: ScreenBox, t: Long) {
        val b = WorldBox.lock(box, rotationAt(t), focalAt(t), level = hasRotation)
        target = b
        shownDir = b.dir
        aligned = false
        alignedSince = 0
        binding++
    }

    private fun keyframe(img: GrayImage, t: Long, b: WorldBox, focus: ScreenRect?) {
        val q = rotationAt(t)
        val f = focalAt(t)
        val s = b.project(q, f)
        val view = ScreenRect.around(Vec2.Zero, 1f, FRAME_ASPECT)
        val region = focus?.takeIf { it.outsideOf(view) < 0.5f }
            ?: ScreenRect.around(s.center, s.width, s.height).scaled(0.85f)
        clock.restart()
        tracker.setKey(img, q, f, b.dir, region)
    }

    /** Кадр анализа во время наведения: уточняет направление на объект. Только поток анализа. */
    fun onTrackFrame(t: Long, img: GrayImage) {
        val mine: Int
        val b: WorldBox
        synchronized(this) {
            if (phase == Phase.ADJUSTING) return
            b = target ?: return
            mine = binding
        }
        if (trackerBinding != mine) {
            trackerBinding = mine
            keyframe(img, t, b, null)
            return
        }
        val q = rotationAt(t)
        val f = focalAt(t)
        val m = tracker.measure(img, q, f) ?: return
        val anchor = tracker.anchor ?: return
        val predicted = rayToScreen(q.toDevice(anchor), f)
        if (predicted.length() > 3f) return
        if (hasRotation) {
            val dt = 10_000_000L
            val before = rayToScreen(rotationAt(t - dt).toDevice(anchor), f)
            val after = rayToScreen(rotationAt(t + dt).toDevice(anchor), f)
            clock.learn(m.shift, (after - before) * 50f)
        }
        val measured = q.toWorld(screenToRay(predicted + m.shift, f))
        val gain = if (hasRotation) 0.4f else 1f
        val dir = (b.dir * (1 - gain) + measured * gain).normalized()
        val fixed = b.copy(dir = dir, up = (b.up - dir * (b.up dot dir)).normalized())
        synchronized(this) {
            if (binding != mine) return
            target = fixed
        }
        // Большая часть точек ушла за край: берём новый опорный кадр, пока привязка ещё надёжна.
        if (m.tried < tracker.featureCount * 0.45f && m.inliers > m.tried * 0.6f && predicted.length() < 0.6f) {
            keyframe(img, t, fixed, null)
        }
    }

    // endregion

    /** Состояние для кадра камеры, снятого в момент t. Вызывается перед отрисовкой каждого кадра. */
    fun render(t: Long): Overlay = compute(t).also { lastOverlay = it }

    @Synchronized
    private fun compute(t: Long): Overlay {
        frameTime = t
        adjusting?.let { return Overlay(phase, it, false) }
        val b = target ?: return Overlay(phase, null, false)

        // Поправки трекера приходят рывками, показываем их плавно.
        val dtSec = ((t - shownAt) / 1e9f).coerceIn(0f, 0.2f)
        shownAt = t
        val prev = shownDir ?: b.dir
        val gap = (b.dir - prev).length()
        val tau = if (gap > 0.05f) 0.04f else 0.07f
        val k = 1f - exp(-dtSec / tau)
        val dir = (prev * (1 - k) + b.dir * k).normalized()
        shownDir = dir

        val box = b.copy(dir = dir).project(rotationAt(t), focalAt(t))
        val dist = box.center.length()
        when (phase) {
            Phase.GUIDING -> {
                if (dist < ALIGN_DISTANCE && abs(box.roll) < ALIGN_ROLL) {
                    if (alignedSince == 0L) alignedSince = t
                    if (t - alignedSince > ALIGN_HOLD_NS) {
                        aligned = true
                        val now = zooms.at(t)
                        val wanted = min(now / box.width, maxZoom)
                        if (wanted / now > 1.03f) go(Phase.ZOOMING) else go(Phase.READY)
                        listener?.onAligned(max(wanted, now))
                    }
                } else {
                    alignedSince = 0
                }
            }

            Phase.READY -> aligned = if (aligned) dist < 0.09f && abs(box.roll) < 0.12f
            else dist < 0.05f && abs(box.roll) < 0.08f

            else -> Unit
        }
        return Overlay(phase, box, aligned)
    }

    @Synchronized
    fun onZoomFinished() {
        if (phase != Phase.ZOOMING) return
        // После приближения деталей больше: новый опорный кадр точнее старого.
        binding++
        go(Phase.READY)
    }

    // region Ручная правка рамки

    /** Рамка, которую сейчас видно, или null, если править нечего. */
    @Synchronized
    fun beginAdjust(): ScreenBox? {
        if (phase != Phase.GUIDING && phase != Phase.READY) return null
        val b = target ?: return null
        val box = b.copy(dir = shownDir ?: b.dir).project(rotationAt(frameTime), focalAt(frameTime))
        adjusting = box
        go(Phase.ADJUSTING)
        return box
    }

    @Synchronized
    fun adjust(box: ScreenBox) {
        if (phase == Phase.ADJUSTING) adjusting = clampBox(box)
    }

    /** Палец отпущен: рамка фиксируется на том, что под ней на экране. */
    @Synchronized
    fun endAdjust() {
        val box = adjusting ?: return
        adjusting = null
        attach(box, frameTime)
        go(Phase.GUIDING)
    }

    /** Меньше сделать нельзя: дальше камера не приблизит. */
    fun minBoxWidth(): Float = max(0.16f, zooms.at(frameTime) / maxZoom).coerceAtMost(0.9f)

    private fun clampBox(b: ScreenBox) = b.copy(
        center = Vec2(b.center.x.coerceIn(-0.5f, 0.5f), b.center.y.coerceIn(-0.66f, 0.66f)),
        width = b.width.coerceIn(minBoxWidth(), 1f),
    )

    // endregion

    private companion object {
        const val SCAN_FRAMES = 5
        const val ALIGN_DISTANCE = 0.03f
        const val ALIGN_ROLL = 0.06f
        const val ALIGN_HOLD_NS = 130_000_000L
    }
}

/**
 * Часы камеры и гироскопа расходятся на 5-30 мс (выдержка, построчное считывание матрицы).
 * При быстром повороте это уводит рамку на несколько процентов ширины экрана.
 * Класс находит задержку сам: ошибка трекера пропорциональна скорости поворота.
 */
class ClockSync {
    @Volatile var offsetNs = 0L
        private set

    private var n = 0f
    private var mr = Vec2.Zero
    private var mv = Vec2.Zero
    private var cov = 0f
    private var varV = 0f

    /** Новый опорный кадр: статистика заново, найденная задержка остаётся. */
    @Synchronized
    fun restart() {
        n = 0f
        mr = Vec2.Zero
        mv = Vec2.Zero
        cov = 0f
        varV = 0f
    }

    /** residual: ошибка предсказания, velocity: скорость точки на экране в ширинах кадра за секунду. */
    @Synchronized
    fun learn(residual: Vec2, velocity: Vec2) {
        n = n * DECAY + 1
        val a = 1f / n
        val dr = residual - mr
        val dv = velocity - mv
        mr += dr * a
        mv += dv * a
        val dv2 = velocity - mv
        cov = cov * DECAY + dr.x * dv2.x + dr.y * dv2.y
        varV = varV * DECAY + dv.x * dv2.x + dv.y * dv2.y
        if (n < 8 || varV / n < 0.01f) return
        val slope = (cov / varV).coerceIn(-0.04f, 0.04f)
        val step = slope * 0.15f
        offsetNs = (offsetNs + (step * 1e9f).toLong()).coerceIn(-60_000_000L, 60_000_000L)
        // Уже учтённая часть задержки больше не должна влиять на статистику.
        mr -= mv * step
        cov -= varV * step
    }

    private companion object {
        const val DECAY = 0.96f
    }
}
