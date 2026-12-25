package app.rakurs.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rakurs.camera.CameraPreviewView
import app.rakurs.camera.CameraUi
import app.rakurs.camera.CameraViewModel
import app.rakurs.camera.Flash
import app.rakurs.camera.PreviewHost
import app.rakurs.core.Phase
import app.rakurs.core.ScreenBox
import app.rakurs.core.Vec2
import java.io.File
import java.util.Locale
import kotlin.math.abs

@Composable
fun CameraScreen(vm: CameraViewModel, onPhoto: (File) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current

    BoxWithConstraints(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        // На коротком экране превью чуть уже, чтобы спуск оставался полного размера.
        val previewWidth = min(maxWidth, (maxHeight - TOP_BAR - HINT_LINE - CONTROLS) * 0.75f)
        CameraLayout(vm, ui, owner, previewWidth, onPhoto)
    }

    LifecycleResumeEffect(vm) {
        vm.resume()
        onPauseOrDispose { vm.pause() }
    }
}

private val TOP_BAR = 52.dp
private val HINT_LINE = 40.dp
private val CONTROLS = 96.dp

@Composable
private fun CameraLayout(vm: CameraViewModel, ui: CameraUi, owner: LifecycleOwner, previewWidth: Dp, onPhoto: (File) -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().height(TOP_BAR).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val flash = when (ui.flash) {
                Flash.OFF -> "Вспышка выключена"
                Flash.AUTO -> "Вспышка авто"
                Flash.ON -> "Вспышка включена"
            }
            Box(contentAlignment = Alignment.Center) {
                IconAction(
                    if (ui.flash == Flash.OFF) Icons.FlashOff else Icons.FlashOn, flash, vm::nextFlash,
                    enabled = ui.hasFlash, active = ui.flash != Flash.OFF,
                )
                if (ui.flash == Flash.AUTO) Badge("A", Modifier.align(Alignment.BottomEnd))
            }
            Text("3:4", color = Soft, fontWeight = FontWeight.SemiBold)
            Box(contentAlignment = Alignment.Center) {
                IconAction(
                    Icons.Timer, if (ui.timer == 0) "Таймер выключен" else "Таймер ${ui.timer} с", vm::nextTimer,
                    active = ui.timer > 0,
                )
                if (ui.timer > 0) Badge("${ui.timer}", Modifier.align(Alignment.BottomEnd))
            }
        }

        Box(Modifier.width(previewWidth).aspectRatio(3f / 4f)) {
            AndroidView(
                factory = { ctx -> PreviewHost(ctx, CameraPreviewView(ctx, vm.engine).also { vm.bind(owner, it) }) },
                modifier = Modifier.fillMaxSize(),
                onRelease = {
                    vm.unbind()
                    it.preview.onPause()
                },
            )
            Box(Modifier.fillMaxSize().frameGestures(vm))
            Countdown(ui.countdown)
            val flashAlpha by animateFloatAsState(if (ui.capturing) 0.55f else 0f, label = "shot")
            if (flashAlpha > 0f) Box(Modifier.fillMaxSize().alpha(flashAlpha).background(Ink))
            ZoomBar(ui.zoomSteps, ui.zoom, vm::zoomTo, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
        }

        Hint(ui.error ?: ui.hint)

        Row(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val turn by animateFloatAsState(-90f * ui.quarter, label = "turn")
            IconAction(
                Icons.Sparkles, "Найти лучший кадр", vm::scan, Modifier.rotate(turn),
                enabled = ui.phase != Phase.SCANNING, active = true, iconSize = 34.dp,
            )
            Shutter(ready = ui.phase == Phase.READY && ui.aligned, busy = ui.countdown > 0) { vm.shutter(onPhoto) }
            IconAction(
                Icons.Restart, "Начать заново", { vm.restart() }, Modifier.rotate(turn),
                enabled = ui.phase != Phase.IDLE, iconSize = 28.dp,
            )
        }
    }
}

/** Углы и середина рамки: правка. Мимо рамки двумя пальцами: зум камеры. */
private fun Modifier.frameGestures(vm: CameraViewModel) = pointerInput(vm) {
    val reach = 34.dp.toPx() / size.width
    fun at(o: Offset) = Vec2(o.x / size.width - 0.5f, (o.y - size.height / 2f) / size.width)

    awaitEachGesture {
        val down = awaitFirstDown()
        val seen = vm.engine.lastOverlay.box
        val start = at(down.position)
        val corner = seen?.cornerAt(start, reach)
        val inside = seen?.contains(start) == true
        var box: ScreenBox? = null
        var grab = Vec2.Zero

        if (corner == null && inside) {
            // Касание без движения рамку не трогает.
            awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
        }
        if (corner != null || inside) box = vm.engine.beginAdjust()
        if (box != null && corner != null) {
            grab = box.fromLocal(Vec2(corner.x * box.width / 2, corner.y * box.height / 2)) - start
        }
        try {
            while (true) {
                val e = awaitPointerEvent()
                if (e.changes.none { it.pressed }) break
                val zoom = e.calculateZoom()
                val b = box
                if (b == null) {
                    if (zoom != 1f) vm.pinch(zoom)
                } else {
                    val next = when {
                        e.changes.count { it.pressed } > 1 -> b.copy(width = (b.width * zoom).coerceIn(vm.engine.minBoxWidth(), 1f))
                        corner != null -> b.resize(corner, at(e.changes.first().position) + grab, vm.engine.minBoxWidth(), 1f)
                        else -> e.calculatePan().let { b.copy(center = b.center + Vec2(it.x / size.width, it.y / size.width)) }
                    }
                    box = next
                    vm.engine.adjust(next)
                }
                e.changes.forEach { it.consume() }
            }
        } finally {
            if (box != null) vm.engine.endAdjust()
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Text(text, modifier.padding(end = 9.dp, bottom = 7.dp), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
}

/** Одна строка подсказки, меняется мягко. */
@Composable
fun Hint(text: String) {
    AnimatedContent(
        text, Modifier.fillMaxWidth().height(HINT_LINE),
        transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hint", contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                it, Modifier.padding(horizontal = 20.dp), color = Color(0xFFE4E4E7), textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Countdown(value: Int) {
    AnimatedContent(
        value, Modifier.fillMaxSize(), transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "countdown", contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (it > 0) Text("$it", fontSize = 120.sp, fontWeight = FontWeight.SemiBold, color = Accent)
        }
    }
}

@Composable
private fun ZoomBar(steps: List<Float>, zoom: Float, onPick: (Float) -> Unit, modifier: Modifier) {
    if (steps.isEmpty()) return
    val current = steps.lastOrNull { zoom >= it - 0.02f } ?: steps.first()
    Row(
        modifier.clip(CircleShape).background(Color(0x80000000)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (s in steps) {
            val on = s == current
            val bg by animateColorAsState(if (on) Color(0xD91A1A1C) else Color.Transparent, label = "bg")
            val fg by animateColorAsState(if (on) Accent else Color.White, label = "fg")
            Box(
                Modifier.height(40.dp).widthIn(min = 44.dp).clip(CircleShape).background(bg)
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { onPick(s) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (on) zoomLabel(zoom) + "x" else zoomLabel(s), color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** 0.5 → .5, 1 → 1, 2.37 → 2.4 */
fun zoomLabel(z: Float): String {
    val r = Math.round(z * 10) / 10f
    if (abs(r - Math.round(r)) < 0.01f) return "${Math.round(r)}"
    val s = String.format(Locale.US, "%.1f", r)
    return if (r < 1f) s.drop(1) else s
}

@Composable
private fun Shutter(ready: Boolean, busy: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ring by animateColorAsState(if (ready) Ready else Accent, label = "ring")
    val core by animateFloatAsState(if (pressed) 0.86f else 1f, label = "core")
    val inner by animateDpAsState(if (busy) 28.dp else 60.dp, label = "inner")
    Box(
        Modifier.size(78.dp).border(3.dp, ring, CircleShape)
            .semantics { contentDescription = "Снять" }
            .clickable(source, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(inner).scale(core).clip(CircleShape).background(Color.White))
    }
}
