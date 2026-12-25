package app.rakurs.core

import kotlin.math.max
import kotlin.math.min

enum class LookId { NONE, CLEAN, SEA, SUNSET, NEWSPAPER, ALBUM, PORTRAIT, FOREST, FOOD, NIGHT, FILM, NOIR }

/** Какие цвета преобладают на снимке. Все значения 0..1. */
class ColorStats(
    val luma: Float,
    val saturation: Float,
    val warm: Float,
    val blue: Float,
    val green: Float,
    /** Доля тёплых ярких пикселей в верхней половине: закатное небо. */
    val warmSky: Float,
) {
    companion object {
        fun of(argb: IntArray, width: Int): ColorStats {
            var luma = 0f
            var sat = 0f
            var warm = 0
            var blue = 0
            var green = 0
            var sky = 0
            for ((i, c) in argb.withIndex()) {
                val r = (c shr 16 and 0xFF) / 255f
                val g = (c shr 8 and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val hi = max(r, max(g, b))
                val lo = min(r, min(g, b))
                val s = if (hi <= 0f) 0f else (hi - lo) / hi
                luma += 0.299f * r + 0.587f * g + 0.114f * b
                sat += s * min(1f, hi * 2)
                if (s < 0.2f || hi < 0.15f) continue
                val d = hi - lo
                val h = 60 * when (hi) {
                    r -> ((g - b) / d + 6) % 6
                    g -> (b - r) / d + 2
                    else -> (r - g) / d + 4
                }
                when (h) {
                    in 0f..50f, in 335f..360f -> {
                        warm++
                        if (i < argb.size / 2 && hi > 0.55f && s > 0.35f) sky++
                    }
                    in 70f..165f -> green++
                    in 175f..255f -> blue++
                }
            }
            val n = argb.size.toFloat()
            return ColorStats(luma / n, sat / n, warm / n, blue / n, green / n, sky / (n / 2))
        }
    }
}

/** Подбирает образ по сюжету: сначала смысл снимка, потом цвета. */
object LookAdvisor {
    private val food = setOf(
        "Food", "Cuisine", "Fast food", "Pizza", "Cake", "Fruit", "Vegetable", "Bento", "Cheeseburger",
        "Lunch", "Supper", "Juice", "Bread", "Cookie", "Pie", "Coffee", "Couscous", "Gelato", "Sushi",
    )
    private val sea = setOf("Beach", "Lake", "River", "Boat", "Sailboat", "Surfboard", "Waterfall", "Swimming", "Ocean", "Sea", "Iceberg")
    private val nature = setOf("Forest", "Jungle", "Plant", "Garden", "Flower", "Park", "Field", "Mountain", "Leaf")

    fun pick(labels: Map<String, Float>, stats: ColorStats, hasFace: Boolean): LookId {
        fun score(set: Set<String>) = labels.filterKeys { it in set }.values.maxOrNull() ?: 0f
        val outdoorsSunset = labels["Sunset"] ?: 0f
        return when {
            outdoorsSunset > 0.6f || (stats.warmSky > 0.5f && !hasFace && score(food) < 0.5f && (labels["Sky"] ?: 0f) > 0.5f) -> LookId.SUNSET
            stats.luma < 0.2f -> LookId.NIGHT
            hasFace -> LookId.PORTRAIT
            score(food) > 0.6f -> LookId.FOOD
            stats.saturation < 0.05f -> LookId.NOIR
            score(sea) > 0.6f || (stats.blue > 0.4f && (labels["Sky"] ?: 0f) > 0.5f) -> LookId.SEA
            score(nature) > 0.65f && stats.green > 0.12f || stats.green > 0.4f -> LookId.FOREST
            else -> LookId.CLEAN
        }
    }
}
