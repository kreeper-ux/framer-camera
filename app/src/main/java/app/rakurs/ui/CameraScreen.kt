package app.rakurs.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import app.rakurs.data.Prefs
import app.rakurs.data.Settings
import app.rakurs.data.Shot
import app.rakurs.data.ShotLibrary
import java.io.File
import java.util.Locale
import kotlin.math.abs

@Composable
fun CameraScreen(
    vm: CameraViewModel, settings: Settings, library: ShotLibrary,
    onPhoto: (File) -> Unit, onLibrary: () -> Unit, onSettings: () -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val prefs by settings.prefs.collectAsStateWithLifecycle()
    val shots by library.shots.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current

    BoxWithConstraints(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        // На коротком экране превью чуть уже, чтобы спуск оставался полного размера.
        val previewWidth = min(maxWidth, (maxHeight - TOP_BAR - HINT_LINE - CONTROLS) * 0.75f)
        CameraLayout(vm, ui, prefs, shots?.firstOrNull(), owner, previewWidth, onPhoto, onLibrary, onSettings)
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
private fun CameraLayout(
    vm: CameraViewModel, ui: CameraUi, prefs: Prefs, last: Shot?, owner: LifecycleOwner, previewWidth: Dp,
    onPhoto: (File) -> Unit, onLibrary: () -> Unit, onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(TOP_BAR).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.align(Alignment.CenterStart)) {
                val flash = when (ui.flash) {
                    Flash.OFF -> "Вспышка выключена"
                    Flash.AUTO -> "Вспышка авто"
                    Flash.ON -> "Вспышка включена"
                }
                Box {
                    IconAction(
                        if (ui.flash == Flash.OFF) Icons.FlashOff else Icons.FlashOn, flash, vm::nextFlash,
                        enabled = ui.hasFlash, active = ui.flash != Flash.OFF,
                    )
                    if (ui.flash == Flash.AUTO) Badge("A", Modifier.align(Alignment.BottomEnd))
                }
                Box {
                    IconAction(
                        Icons.Timer, if (ui.timer == 0) "Таймер выключен" else "Таймер ${ui.timer} с", vm::nextTimer,
                        active = ui.timer > 0,
                    )
                    if (ui.timer > 0) Badge("${ui.timer}", Modifier.align(Alignment.BottomEnd))
                }
            }
            Text("3:4", color = Soft, fontWeight = FontWeight.SemiBold)
            Box(
                Modifier.align(Alignment.CenterEnd).size(52.dp).semantics { contentDescription = "Профиль и настройки" }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onSettings),
                contentAlignment = Alignment.Center,
            ) { Avatar(prefs, 32) }
        }

        Box(Modifier.width(previewWidth).aspectRatio(3f / 4f)) {
            var focus by remember { mutableStateOf<Offset?>(null) }
            AndroidView(
                factory = { ctx -> PreviewHost(ctx, CameraPreviewView(ctx, vm.engine).also { vm.bind(owner, it) }) },
                modifier = Modifier.fillMaxSize(),
                update = { it.preview.showGrid = prefs.grid },
                onRelease = {
                    vm.unbind()
                    it.preview.onPause()
                },
            )
            Box(Modifier.fillMaxSize().frameGestures(vm) { focus = it })
            FocusMark(focus) { focus = null }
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
            LastShot(last, turn, onLibrary)
            Shutter(ready = ui.phase == Phase.READY && ui.aligned, busy = ui.countdown > 0) { vm.shutter(onPhoto) }
            MagicButton(ui.phase, turn, vm::scan) { vm.restart() }
        }
    }
}

/** Последний снимок, вход во все снимки. */
@Composable
private fun LastShot(shot: Shot?, turn: Float, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.size(60.dp).clip(shape).background(Raised).border(1.dp, Color(0x33FFFFFF), shape)
            .semantics { contentDescription = "Снимки" }.clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (shot != null) FileImage(shot.thumb, shot.version, null, Modifier.fillMaxSize().rotate(turn))
        else Icon(Icons.Photos, null, Modifier.size(26.dp).rotate(turn), Soft)
    }
}

/** Главная кнопка приложения. Пока рамка на экране, она же начинает поиск заново. */
@Composable
private fun MagicButton(phase: Phase, turn: Float, onScan: () -> Unit, onRestart: () -> Unit) {
    val idle = phase == Phase.IDLE
    val scanning = phase == Phase.SCANNING
    val bg by animateColorAsState(if (idle) Accent else Raised, label = "bg")
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "press")
    Box(
        Modifier.size(60.dp).scale(scale).clip(CircleShape).background(bg)
            .semantics { contentDescription = if (idle) "Найти лучший кадр" else "Начать заново" }
            .clickable(source, null, role = Role.Button, onClick = if (idle) onScan else onRestart),
        contentAlignment = Alignment.Center,
    ) {
        if (scanning) CircularProgressIndicator(Modifier.size(56.dp), color = Accent, strokeWidth = 2.5.dp)
        Crossfade(idle, label = "icon") {
            Icon(if (it) Icons.Sparkles else Icons.Restart, null, Modifier.size(28.dp).rotate(turn), if (it) Ink else Color.White)
        }
    }
}

/** Куда наведён фокус: рамка появляется под пальцем и гаснет. */
@Composable
private fun FocusMark(at: Offset?, onGone: () -> Unit) {
    if (at == null) return
    val t = remember(at) { Animatable(0f) }
    LaunchedEffect(at) {
        t.animateTo(1f, tween(1_300, easing = LinearEasing))
        onGone()
    }
    Canvas(Modifier.fillMaxSize()) {
        val grow = 1f + 0.35f * (1 - (t.value / 0.18f).coerceAtMost(1f))
        val r = 34.dp.toPx() * grow
        drawRoundRect(
            Accent, Offset(at.x - r, at.y - r), Size(r * 2, r * 2), CornerRadius(12.dp.toPx()), Stroke(1.5.dp.toPx()),
            alpha = ((1 - t.value) / 0.25f).coerceIn(0f, 1f),
        )
    }
}

/** Углы и середина рамки: правка. Мимо рамки: касание наводит фокус, два пальца меняют зум. */
private fun Modifier.frameGestures(vm: CameraViewModel, onFocus: (Offset) -> Unit) = pointerInput(vm) {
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
            var tap = seen == null
            while (true) {
                val e = awaitPointerEvent()
                val finger = e.changes.first()
                if (e.changes.size > 1 || (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) tap = false
                if (e.changes.none { it.pressed }) {
                    if (tap && finger.uptimeMillis - down.uptimeMillis < 500) {
                        vm.focus(down.position.x / size.width, down.position.y / size.height)
                        onFocus(down.position)
                    }
                    break
                }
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
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (s in steps) {
            val on = s == current
            val size by animateDpAsState(if (on) 40.dp else 32.dp, label = "size")
            val fg by animateColorAsState(if (on) Accent else Color.White, label = "fg")
            Box(
                Modifier.size(44.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { onPick(s) },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(size).clip(CircleShape).background(Color(0x8C000000)), contentAlignment = Alignment.Center) {
                    Text(
                        if (on) zoomLabel(zoom) + "x" else zoomLabel(s), color = fg,
                        fontSize = if (on) 13.sp else 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                    )
                }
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
    val ring by animateColorAsState(if (ready) Ready else Color.White, label = "ring")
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
