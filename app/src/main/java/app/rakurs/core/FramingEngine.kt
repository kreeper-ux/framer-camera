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
 * Рамка не плавает по четырём причинам:
 * 1) она привязана к миру, а не к точке экрана;
 * 2) её положение считается на момент съёмки того кадра, который сейчас на экране;
 * 3) сдвиги, которых гироскоп не видит (шаг в сторону, движение объекта), исправляет трекер по картинке;
 * 4) угол обзора и задержка камеры уточняются на ходу: паспортным данным телефона верить нельзя.
 */
class FramingEngine {

    interface Listener {
        fun onPhase(phase: Phase)

        /** Рамка наведена: пора плавно приблизить до targetZoom. */
        fun onAligned(targetZoom: Float)
    }

    var listener: Listener? = null

    val rotations = RotationHistory(4096)
    val zooms = ZoomHistory()
    val camera = CameraModel(rotations, zooms)

    @Volatile var maxZoom = 8f

    /** Есть ли датчик поворота. Без него рамку держит только трекер. */
    @Volatile var hasRotation = false

    /** Рамка, привязанная к миру. width1x: ширина на экране при зуме 1x. */
    private class Target(val anchor: Anchor, val up: Vec3, val width1x: Float)

    // Поток анализа считает долго, поэтому работает вне блокировки: иначе он тормозил бы превью.
    // Трекер, фильтр и находки принадлежат только ему, а смену рамки он замечает по номеру привязки.
    private val tracker = VisualTracker()
    private val filter = AnchorFilter(camera)
    private var trackerBinding = -1
    private val scan = ArrayList<ScanFrame>()
    private var scanBinding = -1
    @Volatile private var binding = 0

    private var phase = Phase.IDLE
    private var target: Target? = null
    private var shown = Vec2.Zero
    private var shownKey: Quat? = null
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
    fun levelAt(t: Long): Leveling =
        if (hasRotation) Leveling.of(camera.rotation(t), camera.focal(t)) else Leveling.Flat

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
        val level = levelAt(f.timeNs)

        // Телефон мог сдвинуться за время сканирования: переносим все находки в последний кадр.
        val moved = scan.map { s ->
            val k = camera.focal(f.timeNs) / camera.focal(s.timeNs)
            s.subjects.map { o ->
                val now = camera.project(camera.anchorAt(s.timeNs, o.rect.center), f.timeNs)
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
        val chosen = synchronized(this) {
            if (phase != Phase.SCANNING || binding != mine) return true
            attach(box, f.timeNs)
            trackerBinding = binding
            go(Phase.GUIDING)
            target!!
        }
        // Опорный кадр берём тот же, на котором выбрана рамка: привязка точная с первого мгновения.
        keyframe(f.image, f.timeNs, chosen, level.toScreen(best.focus))
        return true
    }

    // endregion

    // region Привязка и трекинг

    private fun attach(box: ScreenBox, t: Long) {
        val a = camera.anchorAt(t, box.center)
        val up = Upright.of(box, a.q, camera.direction(a), level = hasRotation)
        target = Target(a, up, box.width / zooms.at(t))
        shownKey = null
        aligned = false
        alignedSince = 0
        binding++
    }

    private fun keyframe(img: GrayImage, t: Long, b: Target, focus: ScreenRect?): Target {
        val a = camera.anchorAt(t, camera.project(b.anchor, t))
        val view = ScreenRect.around(Vec2.Zero, 1f, FRAME_ASPECT)
        val w = b.width1x * a.zoom
        val region = focus?.takeIf { it.outsideOf(view) < 0.5f }
            ?: ScreenRect.around(a.p, w, w * FRAME_ASPECT).scaled(0.85f)
        filter.start(t, a)
        tracker.setKey(img, a, region)
        return Target(a, b.up, b.width1x)
    }

    /** Кадр анализа во время наведения: уточняет, где объект. Только поток анализа. */
    fun onTrackFrame(t: Long, img: GrayImage) {
        val mine: Int
        val b: Target
        synchronized(this) {
            if (phase == Phase.ADJUSTING) return
            b = target ?: return
            mine = binding
        }
        if (trackerBinding != mine) {
            trackerBinding = mine
            publish(keyframe(img, t, b, null), mine)
            return
        }
        val drift = filter.anchor.p - tracker.keyPoint
        val m = tracker.measure(img, camera, t, drift, filter.uncertainty(t)) ?: return
        val next = filter.update(t, m.at, m.residual)
        if (hasRotation) camera.calibration = next
        val fixed = Target(filter.anchor, b.up, b.width1x)

        // Большая часть точек ушла за край: берём новый опорный кадр, пока привязка ещё надёжна.
        val fewLeft = m.tried < tracker.featureCount * 0.45f && m.inliers > m.tried * 0.6f
        publish(if (fewLeft && camera.project(fixed.anchor, t).length() < 0.6f) keyframe(img, t, fixed, null) else fixed, mine)
    }

    @Synchronized
    private fun publish(t: Target, forBinding: Int) {
        if (binding == forBinding) target = t
    }

    // endregion

    /** Состояние для кадра камеры, снятого в момент t. Вызывается перед отрисовкой каждого кадра. */
    fun render(t: Long): Overlay = compute(t).also { lastOverlay = it }

    @Synchronized
    private fun compute(t: Long): Overlay {
        frameTime = t
        adjusting?.let { return Overlay(phase, it, false) }
        val b = target ?: return Overlay(phase, null, false)
        val box = place(b, smooth(b, t), t)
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

    /** Поправки трекера приходят рывками, показываем их плавно. */
    private fun smooth(b: Target, t: Long): Vec2 {
        val dt = ((t - shownAt) / 1e9f).coerceIn(0f, 0.2f)
        shownAt = t
        if (shownKey !== b.anchor.q) {
            // Сменился опорный кадр: переносим показанную точку в него.
            shown = b.anchor.p
            shownKey = b.anchor.q
        }
        val gap = b.anchor.p - shown
        val tau = if (gap.length() > 0.04f) 0.03f else 0.06f
        shown += gap * (1f - exp(-dt / tau))
        return shown
    }

    private fun place(b: Target, p: Vec2, t: Long): ScreenBox {
        val dir = camera.direction(b.anchor.copy(p = p))
        return Upright.project(dir, b.up, camera.rotation(t), camera.focal(t), b.width1x * zooms.at(t))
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
        val box = place(b, if (shownKey === b.anchor.q) shown else b.anchor.p, frameTime)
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
        const val ALIGN_ROLL = 0.07f
        const val ALIGN_HOLD_NS = 130_000_000L
    }
}
