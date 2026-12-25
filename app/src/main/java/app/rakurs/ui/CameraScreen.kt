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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rakurs.camera.CameraPreviewView
import app.rakurs.camera.CameraViewModel
import app.rakurs.camera.Flash
import java.io.File
import java.util.Locale
import kotlin.math.abs

@Composable
fun CameraScreen(vm: CameraViewModel, onPhoto: (File) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current

    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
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

        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            AndroidView(
                factory = { ctx -> CameraPreviewView(ctx, vm.engine).also { vm.bind(owner, it) } },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.onPause() },
            )
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) vm.pinch(zoom) }
                },
            )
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
            Spacer(Modifier.size(52.dp))
            Shutter(ready = false, busy = ui.countdown > 0) { vm.shutter(onPhoto) }
            Spacer(Modifier.size(52.dp))
        }
    }

    LifecycleResumeEffect(vm) {
        vm.resume()
        onPauseOrDispose { vm.pause() }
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
        text, Modifier.fillMaxWidth().height(40.dp),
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
            .clickable(source, null, onClickLabel = "Снять", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(inner).scale(core).clip(CircleShape).background(Color.White))
    }
}
