package app.rakurs

import app.rakurs.core.Composer
import app.rakurs.core.Composition
import app.rakurs.core.DetailMap
import app.rakurs.core.FRAME_ASPECT
import app.rakurs.core.GrayImage
import app.rakurs.core.Leveling
import app.rakurs.core.Scene
import app.rakurs.core.SceneAnalysis
import app.rakurs.core.ScreenRect
import app.rakurs.core.Subject
import app.rakurs.core.SubjectKind
import app.rakurs.core.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class ComposerTest {
    private val view = ScreenRect.around(Vec2.Zero, 1f, FRAME_ASPECT)
    private val plain = GrayImage(150, 200).also { it.data.fill(120) }

    private fun compose(vararg s: Subject, horizon: Float? = null, img: GrayImage = plain, v: ScreenRect = view): Pair<Composition, ScreenRect> {
        val c = Composer.best(Scene(v, s.toList(), horizon, DetailMap(img)))
        val land = v.width > v.height
        val box = ScreenRect.around(c.center, if (land) c.width * FRAME_ASPECT else c.width, if (land) c.width else c.width * FRAME_ASPECT)
        return c to box
    }

    private fun thirds(v: Float) = min(abs(v - 1f / 3), abs(v - 2f / 3))

    @Test
    fun smallObjectGoesToThirdsWithMargins() {
        val o = ScreenRect.around(Vec2(0.1f, 0.12f), 0.24f, 0.24f)
        val (c, b) = compose(Subject(o, SubjectKind.OBJECT))
        val fx = (o.center.x - b.left) / b.width
        val fy = (o.center.y - b.top) / b.height
        println("Предмет: ширина рамки %.2f, точка %.2f / %.2f, штраф %.2f".format(c.width, fx, fy, c.penalty))
        assertTrue(thirds(fx) < 0.08f && thirds(fy) < 0.08f)
        assertTrue(o.outsideOf(b) == 0f)
        assertTrue(c.width < 0.9f)
    }

    @Test
    fun portraitEyesOnUpperThirdHeadNotCut() {
        val face = ScreenRect.around(Vec2(-0.12f, -0.1f), 0.16f, 0.2f)
        val body = ScreenRect(-0.38f, -0.26f, 0.16f, FRAME_ASPECT / 2)
        val (c, b) = compose(Subject(face, SubjectKind.FACE), Subject(body, SubjectKind.PERSON))
        val eyes = (face.top + face.height * 0.38f - b.top) / b.height
        println("Портрет: ширина рамки %.2f, глаза на %.2f, штраф %.2f".format(c.width, eyes, c.penalty))
        assertTrue(eyes in 0.24f..0.43f)
        assertTrue(b.top < face.top - face.height * 0.35f)
        assertTrue(b.left < face.left && b.right > face.right)
    }

    @Test
    fun leavesSpaceInLookDirection() {
        val face = ScreenRect.around(Vec2(0f, -0.1f), 0.14f, 0.18f)
        val (_, right) = compose(Subject(face, SubjectKind.FACE, yaw = 30f))
        val (_, left) = compose(Subject(face, SubjectKind.FACE, yaw = -30f))
        assertTrue("смотрит вправо: место справа", (0f - right.left) / right.width < 0.45f)
        assertTrue("смотрит влево: место слева", (0f - left.left) / left.width > 0.55f)
    }

    @Test
    fun horizonGoesToThird() {
        val (c, b) = compose(horizon = 0.02f)
        val h = (0.02f - b.top) / b.height
        println("Пейзаж: ширина рамки %.2f, горизонт на %.2f".format(c.width, h))
        assertTrue(thirds(h) < 0.06f)
        assertTrue(c.width > 0.7f)
    }

    @Test
    fun objectAtEdgeAsksToTurnPhone() {
        val o = ScreenRect(0.2f, -0.15f, 0.49f, 0.2f)
        val (c, b) = compose(Subject(o, SubjectKind.OBJECT))
        assertTrue(o.outsideOf(b) == 0f)
        assertTrue("рамка сдвинута к объекту", c.center.x > 0.05f)
    }

    @Test
    fun neighbourIsNotCut() {
        val a = ScreenRect.around(Vec2(-0.15f, 0f), 0.26f, 0.3f)
        val n = ScreenRect.around(Vec2(0.3f, 0.05f), 0.14f, 0.2f)
        val (_, b) = compose(Subject(a, SubjectKind.OBJECT), Subject(n, SubjectKind.OBJECT))
        val out = n.outsideOf(b)
        assertTrue("$out", out < 0.06f || out > 0.94f)
    }

    @Test
    fun landscapeHold() {
        val v = ScreenRect.around(Vec2.Zero, FRAME_ASPECT, 1f)
        val img = GrayImage(200, 150, span = FRAME_ASPECT).also { it.data.fill(100) }
        val o = ScreenRect.around(Vec2(0.2f, 0f), 0.3f, 0.3f)
        val (_, b) = compose(Subject(o, SubjectKind.OBJECT), img = img, v = v)
        assertTrue(b.width > b.height)
        assertTrue(o.outsideOf(b) == 0f)
    }

    @Test
    fun gravityGivesLevelAndHorizon() {
        val q = CameraSimulator.quat(CameraSimulator.Pose(0f, -10f, 5f))
        val l = Leveling.of(q, 0.85f)
        assertEquals(0, l.quarter)
        // Телефон наклонён на 5 градусов по часовой, значит верх мира на экране ушёл против часовой.
        assertEquals(-5f, Math.toDegrees(l.tilt.toDouble()).toFloat(), 0.3f)
        // Камера смотрит ниже горизонта, значит горизонт выше центра.
        assertTrue(l.horizonY!! < -0.1f)
        assertEquals(1, Leveling.of(CameraSimulator.quat(CameraSimulator.Pose(0f, 0f, -90f)), 0.85f).quarter)
    }

    @Test
    fun findsHorizonOnlyWhenItExists() {
        val sea = GrayImage(150, 200)
        for (y in 0 until 200) for (x in 0 until 150) sea.data[y * 150 + x] = (if (y < 80) 200 else 90).toByte()
        val y = SceneAnalysis.findHorizon(sea, -0.12f)
        assertNotNull(y)
        assertEquals((80 - 100) / 150f, y!!, 0.03f)
        assertNull(SceneAnalysis.findHorizon(plain, 0f))
        // Предмет в середине кадра горизонтом не считается.
        val box = GrayImage(150, 200).also { it.data.fill(100) }
        for (yy in 80 until 130) for (x in 50 until 100) box.data[yy * 150 + x] = 220.toByte()
        assertNull(SceneAnalysis.findHorizon(box, 0f))
    }

    @Test
    fun randomDetectionsAreDropped() {
        val real = Subject(ScreenRect.around(Vec2.Zero, 0.3f, 0.3f), SubjectKind.OBJECT)
        val ghost = Subject(ScreenRect.around(Vec2(0.3f, 0.4f), 0.1f, 0.1f), SubjectKind.OBJECT)
        val out = SceneAnalysis.fuse(listOf(listOf(real), listOf(real, ghost), listOf(real), listOf(real)))
        assertEquals(1, out.size)
    }
}

class BoxResizeTest {
    @Test
    fun oppositeCornerStays() {
        val b = app.rakurs.core.ScreenBox(Vec2(0.1f, -0.05f), 0.5f, 0.2f)
        val corner = Vec2(1f, 1f)
        val fixed = b.fromLocal(Vec2(-b.width / 2, -b.height / 2))
        val p = b.fromLocal(Vec2(0.15f, 0.15f * FRAME_ASPECT))
        val r = b.resize(corner, p, 0.1f, 1f)
        val after = r.fromLocal(Vec2(-r.width / 2, -r.height / 2))
        assertTrue((after - fixed).length() < 1e-4f)
        assertEquals(0.4f, r.width, 1e-3f)
        assertEquals(corner, b.cornerAt(b.fromLocal(Vec2(b.width / 2 - 0.02f, b.height / 2)), 0.08f))
        assertNull(b.cornerAt(b.center, 0.08f))
    }
}
