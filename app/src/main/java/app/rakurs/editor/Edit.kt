package app.rakurs.editor

import app.rakurs.core.LookId

/** Параметры цвета одного образа. Всё считает один шейдер. */
class Look(
    val id: LookId,
    val title: String,
    val lift: FloatArray = floatArrayOf(0f, 0f, 0f),
    val gamma: FloatArray = floatArrayOf(1f, 1f, 1f),
    val gain: FloatArray = floatArrayOf(1f, 1f, 1f),
    val saturation: Float = 1f,
    val contrast: Float = 0f,
    val fade: Float = 0f,
    val mono: Float = 0f,
    val shadowTint: FloatArray = floatArrayOf(0.5f, 0.5f, 0.5f, 0f),
    val lightTint: FloatArray = floatArrayOf(0.5f, 0.5f, 0.5f, 0f),
    val halftone: Float = 0f,
    val paper: Float = 0f,
    val grain: Float = 0f,
    val vignette: Float = 0f,
    val glow: Float = 0f,
)

val Looks: List<Look> = listOf(
    Look(LookId.NONE, "Без фильтра"),
    Look(
        LookId.CLEAN, "Чистый",
        gamma = floatArrayOf(1.04f, 1.04f, 1.05f), gain = floatArrayOf(1.02f, 1.02f, 1.03f),
        contrast = 0.22f, saturation = 1.08f,
    ),
    Look(
        LookId.SEA, "Морской",
        gain = floatArrayOf(0.95f, 1.03f, 1.07f), contrast = 0.2f, saturation = 1.1f,
        shadowTint = floatArrayOf(0.1f, 0.52f, 0.72f, 0.3f), lightTint = floatArrayOf(0.45f, 0.56f, 0.6f, 0.18f),
    ),
    Look(
        LookId.SUNSET, "Закатный",
        gain = floatArrayOf(1.09f, 1f, 0.88f), contrast = 0.15f, saturation = 1.16f,
        shadowTint = floatArrayOf(0.62f, 0.32f, 0.6f, 0.24f), lightTint = floatArrayOf(0.9f, 0.56f, 0.22f, 0.24f),
        glow = 0.18f,
    ),
    Look(LookId.NEWSPAPER, "Газетный", halftone = 1f),
    Look(
        LookId.ALBUM, "Альбомный",
        lift = floatArrayOf(0.06f, 0.05f, 0.03f), gain = floatArrayOf(1.02f, 0.97f, 0.86f),
        saturation = 0.66f, contrast = -0.12f, fade = 0.17f, paper = 1f, vignette = 0.28f, grain = 0.12f,
        shadowTint = floatArrayOf(0.62f, 0.48f, 0.38f, 0.18f),
    ),
    Look(
        LookId.PORTRAIT, "Портретный",
        gamma = floatArrayOf(1.12f, 1.08f, 1.05f), gain = floatArrayOf(1.03f, 1f, 0.97f),
        contrast = 0.06f, saturation = 0.97f, glow = 0.2f,
        lightTint = floatArrayOf(0.62f, 0.52f, 0.46f, 0.14f),
    ),
    Look(
        LookId.FOREST, "Лесной",
        gain = floatArrayOf(0.98f, 1.03f, 0.92f), contrast = 0.25f, saturation = 0.9f,
        shadowTint = floatArrayOf(0.3f, 0.52f, 0.42f, 0.28f), lightTint = floatArrayOf(0.6f, 0.58f, 0.36f, 0.16f),
        vignette = 0.15f,
    ),
    Look(
        LookId.FOOD, "Вкусный",
        gamma = floatArrayOf(1.12f, 1.08f, 1.02f), gain = floatArrayOf(1.06f, 1.02f, 0.94f),
        contrast = 0.2f, saturation = 1.24f,
    ),
    Look(
        LookId.NIGHT, "Ночной",
        gamma = floatArrayOf(1.08f, 1.1f, 1.18f), contrast = 0.28f, saturation = 1.12f, glow = 0.45f,
        shadowTint = floatArrayOf(0.3f, 0.36f, 0.76f, 0.26f), lightTint = floatArrayOf(0.66f, 0.46f, 0.62f, 0.16f),
    ),
    Look(
        LookId.FILM, "Плёночный",
        lift = floatArrayOf(0.035f, 0.04f, 0.045f), gain = floatArrayOf(1.03f, 1f, 0.94f),
        contrast = 0.14f, saturation = 0.86f, grain = 0.3f,
        shadowTint = floatArrayOf(0.36f, 0.56f, 0.52f, 0.2f), lightTint = floatArrayOf(0.7f, 0.54f, 0.34f, 0.16f),
    ),
    Look(LookId.NOIR, "Нуар", mono = 1f, contrast = 0.7f, grain = 0.28f, vignette = 0.4f),
)

fun lookOf(id: LookId) = Looks.first { it.id == id }

enum class Tone(val title: String) {
    EXPOSURE("Экспозиция"), CONTRAST("Контраст"), WARMTH("Тепло"),
    SATURATION("Насыщенность"), SHADOWS("Тени"), HIGHLIGHTS("Света")
}

enum class Effect(val title: String) { GRAIN("Зерно"), VIGNETTE("Виньетка"), GLOW("Свечение") }

enum class FrameStyle(val title: String) { NONE("Без рамки"), WHITE("Белая"), POLAROID("Полароид"), FILM("Плёнка") }

/** Все правки снимка. Сам снимок не меняется, поэтому любую можно отменить. */
data class Edit(
    val look: LookId = LookId.NONE,
    val lookAmount: Float = 1f,
    /** -1..1 */
    val tones: Map<Tone, Float> = emptyMap(),
    /** 0..1 */
    val effects: Map<Effect, Float> = emptyMap(),
    val frame: FrameStyle = FrameStyle.NONE,
) {
    fun tone(t: Tone) = tones[t] ?: 0f
    fun effect(e: Effect) = effects[e] ?: 0f
    fun with(t: Tone, v: Float) = copy(tones = tones + (t to v))
    fun with(e: Effect, v: Float) = copy(effects = effects + (e to v))

    val isOriginal: Boolean
        get() = (look == LookId.NONE || lookAmount == 0f) && tones.values.all { it == 0f } &&
            effects.values.all { it == 0f } && frame == FrameStyle.NONE
}

/** Поля вокруг фото в долях его короткой стороны. */
class FrameLayout(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        fun of(style: FrameStyle, portrait: Boolean) = when (style) {
            FrameStyle.NONE -> FrameLayout(0f, 0f, 0f, 0f)
            FrameStyle.WHITE -> FrameLayout(0.05f, 0.05f, 0.05f, 0.05f)
            FrameStyle.POLAROID -> FrameLayout(0.06f, 0.06f, 0.06f, 0.24f)
            FrameStyle.FILM -> if (portrait) FrameLayout(0.13f, 0.035f, 0.13f, 0.035f)
            else FrameLayout(0.035f, 0.13f, 0.035f, 0.13f)
        }
    }
}
