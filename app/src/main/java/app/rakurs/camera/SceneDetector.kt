package app.rakurs.camera

import android.graphics.Rect
import android.media.Image
import androidx.camera.core.ImageProxy
import app.rakurs.core.FRAME_ASPECT
import app.rakurs.core.GrayImage
import app.rakurs.core.Leveling
import app.rakurs.core.ScreenRect
import app.rakurs.core.Subject
import app.rakurs.core.SubjectKind
import app.rakurs.core.Vec2
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.TimeUnit
import kotlin.math.PI

/** Лица, люди и предметы. Все модели внутри APK, сеть не нужна. */
class SceneDetector : AutoCloseable {
    private val faces = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.08f)
            .build(),
    )
    private val poses = PoseDetection.getClient(
        PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build(),
    )
    private val objects = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
            .enableMultipleObjects()
            .build(),
    )

    /** Блокирует поток анализа до ответа всех детекторов. quarter: как держат телефон. */
    fun detect(image: Image, rotationDegrees: Int, quarter: Int): List<Subject> {
        val degrees = Math.floorMod(rotationDegrees - quarter * 90, 360)
        val input = InputImage.fromMediaImage(image, degrees)
        val swap = degrees % 180 != 0
        val map = Mapping(
            w = (if (swap) image.height else image.width).toFloat(),
            h = (if (swap) image.width else image.height).toFloat(),
            quarter = quarter,
        )
        val f = faces.process(input)
        val p = poses.process(input)
        val o = objects.process(input)
        runCatching { Tasks.await(Tasks.whenAllComplete(f, p, o), 3, TimeUnit.SECONDS) }

        val out = ArrayList<Subject>()
        f.valueOrNull().orEmpty().mapTo(out) { face(it, map) }
        p.valueOrNull()?.let { person(it, map, out.isNotEmpty()) }?.let(out::add)
        for (d in o.valueOrNull().orEmpty()) {
            val r = map.rect(d.boundingBox)
            val covers = r.area / FRAME_ASPECT
            val human = out.any { it.kind != SubjectKind.OBJECT && (it.rect.iou(r) > 0.4f || it.rect.outsideOf(r) < 0.2f) }
            if (covers in 0.006f..0.85f && !human) out += Subject(r, SubjectKind.OBJECT)
        }
        return out
    }

    private fun face(f: Face, m: Mapping) = Subject(m.rect(f.boundingBox), SubjectKind.FACE, f.headEulerAngleY)

    private fun person(p: Pose, m: Mapping, hasFace: Boolean): Subject? {
        val sure = p.allPoseLandmarks.filter { it.inFrameLikelihood > 0.6f }
        fun likely(type: Int) = (p.getPoseLandmark(type)?.inFrameLikelihood ?: 0f) > 0.75f
        val shoulders = likely(PoseLandmark.LEFT_SHOULDER) && likely(PoseLandmark.RIGHT_SHOULDER)
        // Без лица модель позы иногда видит человека в мебели, поэтому требуем больше точек.
        if (!shoulders || sure.size < (if (hasFace) 8 else 14)) return null
        val nose = p.getPoseLandmark(PoseLandmark.NOSE)?.position ?: return null
        val a = p.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)!!.position
        val b = p.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)!!.position
        val neck = (a.y + b.y) / 2 - nose.y
        val pad = kotlin.math.abs(a.x - b.x) * 0.18f
        // Точки стоят на суставах, поэтому добавляем макушку и толщину тела.
        val left = sure.minOf { it.position.x } - pad
        val right = sure.maxOf { it.position.x } + pad
        val top = minOf(sure.minOf { it.position.y }, nose.y - neck * 0.95f)
        val bottom = sure.maxOf { it.position.y } + pad * 0.6f
        val r = m.rect(left.coerceAtLeast(0f), top.coerceAtLeast(0f), right.coerceAtMost(m.w), bottom.coerceAtMost(m.h))
        return Subject(r, SubjectKind.PERSON)
    }

    override fun close() {
        faces.close()
        poses.close()
        objects.close()
    }

    private fun <T> Task<T>.valueOrNull(): T? = if (isSuccessful) result else null

    /** Из пикселей повёрнутого для детектора кадра в координаты экрана. */
    private class Mapping(val w: Float, val h: Float, val quarter: Int) {
        private val unit = 1f / minOf(w, h)
        private val angle = quarter * (PI / 2).toFloat()

        private fun point(x: Float, y: Float) = Leveling.rotate(Vec2((x - w / 2) * unit, (y - h / 2) * unit), angle)

        fun rect(l: Float, t: Float, r: Float, b: Float) = ScreenRect.bounding(listOf(point(l, t), point(r, b)))
        fun rect(r: Rect) = rect(
            r.left.toFloat().coerceIn(0f, w), r.top.toFloat().coerceIn(0f, h),
            r.right.toFloat().coerceIn(0f, w), r.bottom.toFloat().coerceIn(0f, h),
        )
    }
}

/** Уменьшенная яркость кадра в портретной ориентации, 240x320. */
fun ImageProxy.toGray(): GrayImage {
    val out = GrayImage(240, 320)
    val plane = planes[0]
    val buf = plane.buffer
    val stride = plane.rowStride
    val ps = plane.pixelStride
    val sw = width
    val sh = height
    val rot = imageInfo.rotationDegrees
    val ws = if (rot % 180 == 0) sw.toFloat() else sh.toFloat()
    val sub = ws / out.w / 4f
    val limit = buf.limit()
    fun luma(u: Float, v: Float): Int {
        val fx: Float
        val fy: Float
        when (rot) {
            90 -> { fx = v; fy = 1 - u }
            180 -> { fx = 1 - u; fy = 1 - v }
            270 -> { fx = 1 - v; fy = u }
            else -> { fx = u; fy = v }
        }
        val x = (fx * sw).toInt().coerceIn(0, sw - 1)
        val y = (fy * sh).toInt().coerceIn(0, sh - 1)
        val i = y * stride + x * ps
        return if (i < limit) buf.get(i).toInt() and 0xFF else 0
    }
    val du = sub / ws
    val dv = sub / (ws * 4f / 3f)
    for (y in 0 until out.h) {
        val v = (y + 0.5f) / out.h
        for (x in 0 until out.w) {
            val u = (x + 0.5f) / out.w
            val s = luma(u - du, v - dv) + luma(u + du, v - dv) + luma(u - du, v + dv) + luma(u + du, v + dv)
            out.data[y * out.w + x] = (s shr 2).toByte()
        }
    }
    return out
}
