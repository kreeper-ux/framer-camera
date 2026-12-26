package app.rakurs.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rakurs.core.LookId
import app.rakurs.editor.Edit
import app.rakurs.editor.EditorUi
import app.rakurs.editor.EditorViewModel
import app.rakurs.editor.Effect
import app.rakurs.editor.FrameStyle
import app.rakurs.editor.Looks
import app.rakurs.editor.Tone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

private enum class Tab(val title: String) { LOOKS("Образы"), ADJUST("Коррекция"), EFFECTS("Эффекты"), FRAMES("Рамки") }

@Composable
fun EditorScreen(vm: EditorViewModel, onSaved: () -> Unit, onClose: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.LOOKS) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val save = rememberSave { vm.save(onSaved) }
    val leave = {
        if (vm.changed) confirmDelete = true else {
            vm.close()
            onClose()
        }
    }
    BackHandler(enabled = !ui.saving) { leave() }

    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Photo(ui, Modifier.weight(1f).fillMaxWidth().padding(16.dp))

        AnimatedContent(
            tab, Modifier.fillMaxWidth().height(168.dp),
            transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "panel",
        ) {
            when (it) {
                Tab.LOOKS -> LooksPanel(ui, vm)
                Tab.ADJUST -> AdjustPanel(ui.edit, vm)
                Tab.EFFECTS -> EffectsPanel(ui.edit, vm)
                Tab.FRAMES -> FramesPanel(ui, vm)
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            for (t in Tab.entries) {
                val on = t == tab
                val color by animateColorAsState(if (on) Color.White else Soft, label = "tab")
                val line by animateDpAsState(if (on) 18.dp else 0.dp, label = "line")
                Column(
                    Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { tab = t }
                        .padding(horizontal = 6.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(t.title, color = color, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.size(line, 2.5.dp).clip(CircleShape).background(Accent))
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ui.reopened) IconAction(Icons.Close, "Закрыть", { leave() }, enabled = !ui.saving)
            else IconAction(Icons.Trash, "Удалить", { confirmDelete = true }, enabled = !ui.saving)
            Spacer(Modifier.weight(1f))
            IconAction(Icons.Undo, "Отменить", vm::undo, enabled = ui.canUndo)
            IconAction(Icons.Redo, "Повторить", vm::redo, enabled = ui.canRedo)
            Spacer(Modifier.weight(1f))
            SaveButton(busy = ui.saving, enabled = ui.preview != null && !ui.saving, onClick = save)
        }
    }

    if (confirmDelete) ConfirmDialog(
        if (ui.reopened) "Закрыть без сохранения? Новые правки пропадут, снимок останется прежним" else "Удалить снимок? Он ещё не сохранён в галерею",
        if (ui.reopened) "Закрыть" else "Удалить", { confirmDelete = false },
    ) {
        confirmDelete = false
        vm.close()
        onClose()
    }
}

/** До Android 10 для записи в галерею нужно разрешение, дальше нет. */
@Composable
private fun rememberSave(save: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val latest by rememberUpdatedState(save)
    // При отказе запись не удастся, и редактор покажет понятную ошибку.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { latest() }
    return {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        val need = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        if (need) ask.launch(permission) else latest()
    }
}

@Composable
private fun Photo(ui: EditorUi, modifier: Modifier) {
    var compare by remember { mutableStateOf(false) }
    Box(
        modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                // Удержание показывает снимок без правок.
                withTimeoutOrNull(160) { tryAwaitRelease() } ?: run {
                    compare = true
                    tryAwaitRelease()
                    compare = false
                }
            })
        },
        contentAlignment = Alignment.Center,
    ) {
        val shown = if (compare) ui.original else ui.preview
        if (shown != null) {
            Image(shown.asImageBitmap(), "Снимок", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else if (ui.error == null) {
            CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp)
        }
        if (ui.error != null) Pill(ui.error)
        else if (compare) Pill("Без правок", Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, textAlign = TextAlign.Center,
    )
}

@Composable
private fun LooksPanel(ui: EditorUi, vm: EditorViewModel) {
    val list = rememberLazyListState()
    LaunchedEffect(ui.suggested) {
        val i = Looks.indexOfFirst { it.id == ui.suggested }
        if (i > 1) list.animateScrollToItem(i - 1)
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            Modifier.fillMaxWidth(), list,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Looks, key = { it.id }) { look ->
                Choice(look.title, ui.edit.look == look.id, badge = look.id == ui.suggested, onClick = {
                    vm.commit(ui.edit.copy(look = look.id, lookAmount = 1f))
                }) {
                    Thumb(ui.thumbs[look.id])
                }
            }
        }
        if (ui.edit.look != LookId.NONE) {
            Spacer(Modifier.height(6.dp))
            ValueDial(
                "Сила образа", ui.edit.lookAmount, 0f, default = 1f,
                onChange = { vm.change(ui.edit.copy(lookAmount = it)) }, onDone = { vm.commit() },
            )
        }
    }
}

@Composable
private fun Thumb(b: Bitmap?) {
    if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

/** Плитка с подписью: образ или рамка. */
@Composable
private fun Choice(title: String, on: Boolean, badge: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val ring by animateColorAsState(if (on) Accent else Color.Transparent, label = "ring")
    val text by animateColorAsState(if (on) Accent else Soft, label = "text")
    Column(
        Modifier.width(68.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(68.dp, 78.dp).border(2.dp, ring, RoundedCornerShape(16.dp)).padding(4.dp)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Raised)) { content() }
            if (badge) Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(18.dp).clip(CircleShape).background(Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Sparkles, "Подобран автоматически", Modifier.size(12.dp), Ink)
            }
        }
        Text(
            title, Modifier.padding(top = 4.dp), color = text, fontSize = 11.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AdjustPanel(edit: Edit, vm: EditorViewModel) {
    var tone by rememberSaveable { mutableStateOf(Tone.EXPOSURE) }
    Params(Tone.entries.map { it.title }, tone.ordinal, { edit.tone(Tone.entries[it]) }, { tone = Tone.entries[it] }) {
        ValueDial(
            tone.title, edit.tone(tone), -1f, 0f,
            onChange = { vm.change(edit.with(tone, it)) }, onDone = { vm.commit() },
        )
    }
}

@Composable
private fun EffectsPanel(edit: Edit, vm: EditorViewModel) {
    var effect by rememberSaveable { mutableStateOf(Effect.GRAIN) }
    Params(Effect.entries.map { it.title }, effect.ordinal, { edit.effect(Effect.entries[it]) }, { effect = Effect.entries[it] }) {
        ValueDial(
            effect.title, edit.effect(effect), 0f, 0f,
            onChange = { vm.change(edit.with(effect, it)) }, onDone = { vm.commit() },
        )
    }
}

/** Ряд параметров и ползунок для выбранного. Точка отмечает изменённые. */
@Composable
private fun Params(titles: List<String>, selected: Int, value: (Int) -> Float, onSelect: (Int) -> Unit, slider: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            titles.forEachIndexed { i, title ->
                val on = i == selected
                val bg by animateColorAsState(if (on) Accent else Raised, label = "bg")
                val fg by animateColorAsState(if (on) Ink else Color.White, label = "fg")
                Row(
                    Modifier.height(40.dp).clip(CircleShape).background(bg)
                        .clickable(role = Role.RadioButton) { onSelect(i) }.padding(horizontal = 14.dp).animateContentSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(title, color = fg, fontSize = 13.sp)
                    if (value(i) != 0f) Box(Modifier.size(5.dp).clip(CircleShape).background(if (on) Ink else Accent))
                }
            }
        }
        Box(Modifier.padding(top = 16.dp)) { slider() }
    }
}

@Composable
private fun FramesPanel(ui: EditorUi, vm: EditorViewModel) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (f in FrameStyle.entries) {
            Choice(f.title, ui.edit.frame == f, onClick = { vm.commit(ui.edit.copy(frame = f)) }) { FrameIcon(f) }
        }
    }
}

@Composable
private fun FrameIcon(f: FrameStyle) = Canvas(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp)) {
    val photo = Color(0xFF6B6B70)
    val w = size.width * 0.8f
    val x = (size.width - w) / 2
    when (f) {
        FrameStyle.NONE -> drawRect(photo, Offset(x, 0f), Size(w, size.height))
        FrameStyle.WHITE -> {
            drawRect(Color.White, Offset(x, 0f), Size(w, size.height))
            drawRect(photo, Offset(x + w * .1f, w * .1f), Size(w * .8f, size.height - w * .2f))
        }
        FrameStyle.POLAROID -> {
            drawRect(Color(0xFFF7F4EE), Offset(x, 0f), Size(w, size.height))
            drawRect(photo, Offset(x + w * .1f, w * .1f), Size(w * .8f, size.height * .68f))
        }
        FrameStyle.FILM -> {
            drawRect(Ink, Offset(x, 0f), Size(w, size.height))
            drawRect(photo, Offset(x + w * .22f, size.height * .06f), Size(w * .56f, size.height * .88f))
            val s = w * .1f
            for (i in 0..4) for (side in listOf(x + w * .06f, x + w * .84f)) {
                drawRoundRect(
                    Color(0xFFEDEBE4), Offset(side, size.height * (.06f + i * .19f)), Size(s, s * 1.1f), CornerRadius(s * .25f),
                )
            }
        }
    }
}

/**
 * Шкала, как кольцо на объективе: двигается под неподвижной меткой.
 * Двойное касание возвращает исходное значение, проход через него чувствуется пальцем.
 */
@Composable
private fun ValueDial(
    title: String, value: Float, min: Float, default: Float,
    onChange: (Float) -> Unit, onDone: () -> Unit,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "${(value * 100).roundToInt()}", color = if (value == default) Soft else Accent,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        )
        Canvas(
            Modifier.fillMaxWidth().height(40.dp)
                .semantics {
                    contentDescription = title
                    progressBarRangeInfo = ProgressBarRangeInfo(value, min..1f)
                    setProgress { change(it.coerceIn(min, 1f)); done(); true }
                }
                .pointerInput(title, min) {
                    var raw = 0f
                    var atDefault = false
                    val unit = STEP.toPx() * 20
                    detectHorizontalDragGestures(
                        onDragStart = {
                            raw = current
                            atDefault = raw == default
                        },
                        onDragEnd = { done() }, onDragCancel = { done() },
                    ) { c, dx ->
                        c.consume()
                        raw = (raw - dx / unit).coerceIn(min, 1f)
                        val near = abs(raw - default) < 0.025f
                        if (near && !atDefault) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        atDefault = near
                        change(if (near) default else raw)
                    }
                }
                .pointerInput(title, min) { detectTapGestures(onDoubleTap = { change(default); done() }) },
        ) {
            val unit = STEP.toPx() * 20
            val mid = size.width / 2
            val top = 8.dp.toPx()
            val first = (min * 20).roundToInt()
            val zero = 0f
            for (i in first..20) {
                val v = i / 20f
                val x = mid + (v - value) * unit
                if (x < 0 || x > size.width) continue
                val major = i % 5 == 0
                val filled = (v - zero) * (v - value) <= 0f && value != zero
                val edge = 1f - abs(x - mid) / mid
                drawLine(
                    if (filled) Accent else Color.White, Offset(x, top), Offset(x, top + (if (major) 16.dp else 10.dp).toPx()),
                    1.5.dp.toPx(), StrokeCap.Round, alpha = (edge * 1.6f).coerceIn(0f, 1f) * if (filled || major) 1f else 0.45f,
                )
            }
            drawLine(Accent, Offset(mid, 2.dp.toPx()), Offset(mid, 32.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        }
    }
}

private val STEP = 9.dp

@Composable
private fun SaveButton(busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(48.dp).clip(CircleShape).background(if (enabled) Accent else Raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
        else Icon(Icons.Save, null, Modifier.size(20.dp), if (enabled) Ink else Soft)
        Text("Сохранить", color = if (enabled) Ink else Soft, fontWeight = FontWeight.SemiBold)
    }
}
