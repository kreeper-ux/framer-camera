package app.rakurs.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.rakurs.R

val Accent = Color(0xFFFFC91F)
val Ready = Color(0xFF4ADE80)
val Ink = Color(0xFF000000)
val Raised = Color(0xFF1A1A1C)
val Soft = Color(0xFFA6A6AB)

@OptIn(ExperimentalTextApi::class)
private fun onest(weight: Int) = Font(
    R.font.onest, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Широкая гравировка, как на объективе. Только для имени приложения и заголовков экранов. */
@OptIn(ExperimentalTextApi::class)
val Display = FontFamily(
    Font(R.font.unbounded, FontWeight(400), variationSettings = FontVariation.Settings(FontVariation.weight(400))),
)

private val Onest = FontFamily(onest(400), onest(500), onest(600))

@Composable
fun RakursTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Ink, background = Ink, surface = Ink, onSurface = Color.White,
        ),
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides TextStyle(
                fontFamily = Onest, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Color.White,
            ),
            content = content,
        )
    }
}
