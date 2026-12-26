package app.rakurs.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rakurs.R

/** Первый экран. Рамка на картинке делает ровно то, что потом делает камера: ищет и находит кадр. */
@Composable
fun WelcomeScreen(onPickAccount: () -> Unit, onSkip: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
        Box(Modifier.fillMaxWidth().height(maxHeight * 0.74f)) {
            Image(painterResource(R.drawable.welcome), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            FrameDemo()
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Color(0x66000000), 0.16f to Color.Transparent, 0.72f to Color.Transparent, 1f to Ink),
                ),
            )
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Text("Ракурс", fontFamily = Display, fontSize = 38.sp)
            Text(
                "Находит лучший кадр и показывает, куда повернуть телефон",
                Modifier.padding(top = 10.dp, bottom = 28.dp), color = Color(0xFFD6D6DA), fontSize = 17.sp, lineHeight = 24.sp,
            )
            WideButton("Выбрать аккаунт", onPickAccount)
            Spacer(Modifier.height(10.dp))
            WideButton("Продолжить без аккаунта", onSkip, primary = false)
            Text(
                "Снимки и профиль хранятся только на телефоне",
                Modifier.fillMaxWidth().padding(vertical = 16.dp), color = Soft, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }
    }
}

/** Прямоугольники в долях картинки 2:3: весь вид, промежуточная примерка, найденный кадр с лодкой на пересечении третей. */
private val WIDE = Rect(0.06f, 0.12f, 0.94f, 0.88f)
private val TRY = Rect(0.02f, 0.34f, 0.50f, 0.77f)
private val FOUND = Rect(0.483f, 0.298f, 0.933f, 0.698f)

@Composable
private fun FrameDemo() {
    val animated = remember { ValueAnimator.areAnimatorsEnabled() }
    val t by if (animated) {
        rememberInfiniteTransition(label = "demo").animateFloat(
            0f, 7.5f, infiniteRepeatable(tween(7_500, easing = LinearEasing), RepeatMode.Restart), label = "t",
        )
    } else {
        remember { mutableFloatStateOf(5f) }
    }
    Canvas(Modifier.fillMaxSize()) {
        // Те же поля, что у картинки с ContentScale.Crop.
        val scale = maxOf(size.width / 2f, size.height / 3f)
        val pic = Size(scale * 2, scale * 3)
        val origin = Offset((size.width - pic.width) / 2, (size.height - pic.height) / 2)

        val appear = ease(t, 0.2f, 0.7f) * (1 - ease(t, 6.7f, 7.3f))
        val a = ease(t, 1.0f, 2.1f)
        val b = ease(t, 2.5f, 3.7f)
        val locked = ease(t, 3.8f, 4.1f)
        val r = mix(mix(WIDE, TRY, a), FOUND, b)
        val box = Rect(origin.x + r.left * pic.width, origin.y + r.top * pic.height, origin.x + r.right * pic.width, origin.y + r.bottom * pic.height)
        frame(box, appear, locked)
    }
}

private fun DrawScope.frame(box: Rect, appear: Float, locked: Float) {
    if (appear <= 0f) return
    val radius = CornerRadius(14.dp.toPx())
    val outside = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addRoundRect(RoundRect(box, radius))
    }
    drawPath(outside, Color.Black, alpha = appear * (0.28f + 0.27f * locked))
    val color = lerp(Accent, Ready, locked)
    drawRoundRect(color, box.topLeft, box.size, radius, Stroke(1.5.dp.toPx()), alpha = appear)

    // Уголки
    val arm = 20.dp.toPx()
    val w = 3.5.dp.toPx()
    val g = radius.x
    for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) {
        val x = if (sx < 0) box.left else box.right
        val y = if (sy < 0) box.top else box.bottom
        val p = Path().apply {
            moveTo(x, y - sy * (g + arm))
            lineTo(x, y - sy * g)
            quadraticTo(x, y, x - sx * g, y)
            lineTo(x - sx * (g + arm), y)
        }
        drawPath(p, color, appear, Stroke(w, cap = StrokeCap.Round))
    }
    // Линии третей внутри найденного кадра
    if (locked > 0f) for (i in 1..2) {
        val x = box.left + box.width * i / 3
        val y = box.top + box.height * i / 3
        drawLine(Color.White, Offset(x, box.top), Offset(x, box.bottom), 1.dp.toPx() * 0.7f, alpha = 0.35f * locked * appear)
        drawLine(Color.White, Offset(box.left, y), Offset(box.right, y), 1.dp.toPx() * 0.7f, alpha = 0.35f * locked * appear)
    }
}

private fun ease(t: Float, from: Float, to: Float): Float {
    val x = ((t - from) / (to - from)).coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

private fun mix(a: Rect, b: Rect, t: Float) = Rect(
    a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t,
    a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t,
)
