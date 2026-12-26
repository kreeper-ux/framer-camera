package app.rakurs.editor

import app.rakurs.core.LookId

/** Правки одной строкой, чтобы вернуться к ним позже: "look=SEA;amount=0.8;WARMTH=0.2;frame=WHITE". */
object EditCodec {
    fun encode(e: Edit): String = buildList {
        add("look=${e.look}")
        add("amount=${e.lookAmount}")
        e.tones.forEach { (k, v) -> add("$k=$v") }
        e.effects.forEach { (k, v) -> add("$k=$v") }
        add("frame=${e.frame}")
    }.joinToString(";")

    /** Незнакомые поля пропускаются: снимок из другой версии приложения всё равно откроется. */
    fun decode(s: String): Edit {
        val map = s.split(';').mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        fun number(k: String) = map[k]?.toFloatOrNull()
        return Edit(
            look = LookId.entries.firstOrNull { it.name == map["look"] } ?: LookId.NONE,
            lookAmount = number("amount") ?: 1f,
            tones = Tone.entries.mapNotNull { t -> number(t.name)?.let { t to it } }.toMap(),
            effects = Effect.entries.mapNotNull { t -> number(t.name)?.let { t to it } }.toMap(),
            frame = FrameStyle.entries.firstOrNull { it.name == map["frame"] } ?: FrameStyle.NONE,
        )
    }
}
