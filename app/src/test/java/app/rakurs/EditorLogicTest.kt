package app.rakurs

import app.rakurs.core.ColorStats
import app.rakurs.core.LookAdvisor
import app.rakurs.core.LookId
import app.rakurs.editor.Edit
import app.rakurs.editor.Effect
import app.rakurs.editor.FrameStyle
import app.rakurs.editor.History
import app.rakurs.editor.Looks
import app.rakurs.editor.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLogicTest {
    @Test
    fun undoAndRedo() {
        val a = Edit()
        val b = a.copy(look = LookId.SEA)
        val c = b.with(Tone.EXPOSURE, 0.3f)
        val h = History(a)
        h.commit(b)
        h.commit(c)
        h.commit(c)
        assertEquals(b, h.undo())
        assertEquals(a, h.undo())
        assertFalse(h.canUndo)
        assertEquals(b, h.redo())
        val d = b.copy(frame = FrameStyle.FILM)
        h.commit(d)
        assertFalse("новая правка стирает повтор", h.canRedo)
        assertEquals(b, h.undo())
    }

    @Test
    fun originalIsDetected() {
        assertTrue(Edit().isOriginal)
        assertTrue(Edit(look = LookId.SEA, lookAmount = 0f).with(Tone.WARMTH, 0f).isOriginal)
        assertFalse(Edit().with(Effect.GRAIN, 0.1f).isOriginal)
    }

    @Test
    fun atLeastEightLooks() {
        assertTrue(Looks.size - 1 >= 8)
        assertEquals("каждый образ описан один раз", LookId.entries.toSet(), Looks.map { it.id }.toSet())
    }

    private fun stats(color: Long, n: Int = 100) = ColorStats.of(IntArray(n) { color.toInt() }, 10)

    @Test
    fun looksFollowScene() {
        val gray = stats(0xFF808080)
        val warmGray = stats(0xFFA08870)
        assertEquals(LookId.PORTRAIT, LookAdvisor.pick(emptyMap(), warmGray, true))
        assertEquals(LookId.FOOD, LookAdvisor.pick(mapOf("Food" to 0.9f), warmGray, false))
        assertEquals(LookId.SEA, LookAdvisor.pick(mapOf("Beach" to 0.8f), stats(0xFF5090D0), false))
        assertEquals(LookId.SUNSET, LookAdvisor.pick(mapOf("Sky" to 0.8f), stats(0xFFF09040), false))
        assertEquals(LookId.NIGHT, LookAdvisor.pick(emptyMap(), stats(0xFF101018), false))
        assertEquals(LookId.FOREST, LookAdvisor.pick(mapOf("Plant" to 0.8f), stats(0xFF4C8040), false))
        assertEquals(LookId.NOIR, LookAdvisor.pick(emptyMap(), gray, false))
        assertEquals(LookId.CLEAN, LookAdvisor.pick(emptyMap(), warmGray, false))
    }
}

class EditCodecTest {
    @Test
    fun editSurvivesStorage() {
        val e = Edit(LookId.SEA, 0.7f, frame = FrameStyle.POLAROID).with(Tone.WARMTH, -0.25f).with(Effect.GRAIN, 0.4f)
        assertEquals(e, app.rakurs.editor.EditCodec.decode(app.rakurs.editor.EditCodec.encode(e)))
        assertEquals(Edit(), app.rakurs.editor.EditCodec.decode(app.rakurs.editor.EditCodec.encode(Edit())))
    }

    @Test
    fun unknownFieldsAreSkipped() {
        assertEquals(Edit(look = LookId.SEA), app.rakurs.editor.EditCodec.decode("look=SEA;future=5;frame=NEW;bad"))
    }
}
