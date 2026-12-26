package app.rakurs.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Свой набор иконок: линия 1.8, скруглённые концы, сетка 24. */
object Icons {
    private fun icon(name: String, line: String = "", fill: String = ""): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (fill.isNotEmpty()) addPath(addPathNodes(fill), fill = SolidColor(Color.White))
            if (line.isNotEmpty()) addPath(
                addPathNodes(line), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    val Sparkles = icon(
        "sparkles",
        fill = "M10,4 C10.8,9 12,10.2 17,11 C12,11.8 10.8,13 10,18 C9.2,13 8,11.8 3,11 C8,10.2 9.2,9 10,4 Z " +
            "M18,14 C18.4,16.4 19,17 21.4,17.4 C19,17.8 18.4,18.4 18,20.8 C17.6,18.4 17,17.8 14.6,17.4 C17,17 17.6,16.4 18,14 Z " +
            "M18.2,2.6 C18.5,4.4 19,4.9 20.8,5.2 C19,5.5 18.5,6 18.2,7.8 C17.9,6 17.4,5.5 15.6,5.2 C17.4,4.9 17.9,4.4 18.2,2.6 Z",
    )
    val Restart = icon("restart", line = "M19.5,12 A7.5,7.5 0 1 1 17.2,6.6 L19.5,8.8 M19.5,4.5 V8.8 H15.2")
    val FlashOn = icon("flash", line = "M13,3 L5.5,13.5 H11.5 L11,21 L18.5,10.5 H12.5 Z")
    val FlashOff = icon("flashOff", line = "M10.6,6.4 L13,3 L12.6,9 M15.6,10.5 H18.5 L16,14 M13.6,17.3 L11,21 L11.5,13.5 H5.5 L8,10 M4,4 L20,20")
    val Timer = icon("timer", line = "M12,21 A8,8 0 1 0 12,5 A8,8 0 0 0 12,21 Z M12,9 V13 L14.6,14.8 M9.5,2.5 H14.5")
    val Trash = icon("trash", line = "M4.5,6.5 H19.5 M9,6.5 V4 H15 V6.5 M6.5,6.5 L7.4,20 H16.6 L17.5,6.5 M10.3,10.5 V16 M13.7,10.5 V16")
    val Undo = icon("undo", line = "M8.5,5 L4,9.5 L8.5,14 M4,9.5 H14 A5,5 0 0 1 14,19.5 H9")
    val Redo = icon("redo", line = "M15.5,5 L20,9.5 L15.5,14 M20,9.5 H10 A5,5 0 0 0 10,19.5 H15")
    val Save = icon("save", line = "M12,3.5 V14.5 M7.5,10.5 L12,15 L16.5,10.5 M4.5,16.5 V20.5 H19.5 V16.5")
    val Person = icon("person", line = "M12,12 A4,4 0 1 0 12,4 A4,4 0 0 0 12,12 Z M4.5,20 C5.5,16.6 8.4,15 12,15 C15.6,15 18.5,16.6 19.5,20")
    val Back = icon("back", line = "M14.5,5 L7.5,12 L14.5,19")
    val Close = icon("close", line = "M6,6 L18,18 M18,6 L6,18")
    val Share = icon("share", line = "M12,15 V4 M8,7.5 L12,3.5 L16,7.5 M7,11 H5 V20.5 H19 V11 H17")
    val Tune = icon("tune", line = "M4,7.5 H13 M18,7.5 H20 M4,16.5 H6 M11,16.5 H20 M15.5,10 A2.5,2.5 0 1 0 15.5,5 A2.5,2.5 0 0 0 15.5,10 Z M8.5,19 A2.5,2.5 0 1 0 8.5,14 A2.5,2.5 0 0 0 8.5,19 Z")
    val Photos = icon("photos", line = "M6.5,4 H17.5 A2.5,2.5 0 0 1 20,6.5 V17.5 A2.5,2.5 0 0 1 17.5,20 H6.5 A2.5,2.5 0 0 1 4,17.5 V6.5 A2.5,2.5 0 0 1 6.5,4 Z M4.5,16.5 L9.5,11.5 L16.5,19.5 M13.5,16 L16.5,13 L19.5,16")
}
