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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.window.Dialog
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Tab(val title: String) { LOOKS("Образы"), ADJUST("Коррекция"), EFFECTS("Эффекты"), FRAMES("Рамки") }

@Composable
fun EditorScreen(vm: EditorViewModel, onSaved: () -> Unit, onClose: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.LOOKS) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val save = rememberSave { vm.save(onSaved) }
    BackHandler(enabled = !ui.saving) { confirmDelete = true }

    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Photo(ui, Modifier.weight(1f).fillMaxWidth().padding(16.dp))

        AnimatedContent(
            tab, Modifier.fillMaxWidth().height(148.dp),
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
            IconAction(Icons.Trash, "Удалить", { confirmDelete = true }, enabled = !ui.saving)
            Spacer(Modifier.weight(1f))
            IconAction(Icons.Undo, "Отменить", vm::undo, enabled = ui.canUndo)
            IconAction(Icons.Redo, "Повторить", vm::redo, enabled = ui.canRedo)
            Spacer(Modifier.weight(1f))
            SaveButton(busy = ui.saving, enabled = ui.preview != null && !ui.saving, onClick = save)
        }
    }

    if (confirmDelete) DeleteDialog(
        onKeep = { confirmDelete = false },
        onDelete = {
            confirmDelete = false
            vm.delete()
            onClose()
        },
    )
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
            ValueSlider(
                "Сила образа", ui.edit.lookAmount, 0f, default = 1f,
                Modifier.padding(horizontal = 24.dp),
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
        Modifier.width(66.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(66.dp).border(2.dp, ring, RoundedCornerShape(12.dp)).padding(4.dp)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Raised)) { content() }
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
        ValueSlider(
            tone.title, edit.tone(tone), -1f, 0f, Modifier,
            onChange = { vm.change(edit.with(tone, it)) }, onDone = { vm.commit() },
        )
    }
}

@Composable
private fun EffectsPanel(edit: Edit, vm: EditorViewModel) {
    var effect by rememberSaveable { mutableStateOf(Effect.GRAIN) }
    Params(Effect.entries.map { it.title }, effect.ordinal, { edit.effect(Effect.entries[it]) }, { effect = Effect.entries[it] }) {
        ValueSlider(
            effect.title, edit.effect(effect), 0f, 0f, Modifier,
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
        Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp)) { slider() }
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
private fun FrameIcon(f: FrameStyle) = Canvas(Modifier.fillMaxSize().padding(9.dp)) {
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

/** Ползунок от нуля: заливка идёт от исходного значения. Двойное касание возвращает его. */
@Composable
private fun ValueSlider(
    title: String, value: Float, min: Float, default: Float, modifier: Modifier,
    onChange: (Float) -> Unit, onDone: () -> Unit,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Row(modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(
            Modifier.weight(1f).height(48.dp)
                .semantics {
                    contentDescription = title
                    progressBarRangeInfo = ProgressBarRangeInfo(value, min..1f)
                    setProgress { change(it.coerceIn(min, 1f)); done(); true }
                }
                .pointerInput(title, min) {
                    var raw = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { raw = current }, onDragEnd = { done() }, onDragCancel = { done() },
                    ) { c, dx ->
                        c.consume()
                        raw = (raw + dx / size.width * (1f - min)).coerceIn(min, 1f)
                        // Лёгкое прилипание к исходному значению.
                        change(if (abs(raw - default) < 0.03f * (1f - min)) default else raw)
                    }
                }
                .pointerInput(title, min) {
                    detectTapGestures(onDoubleTap = { change(default); done() })
                },
        ) {
            val y = size.height / 2
            val r = 9.dp.toPx()
            val span = size.width - 2 * r
            fun x(v: Float) = r + (v - min) / (1f - min) * span
            val t = 3.dp.toPx()
            val zero = if (min < 0) 0f else min
            drawRoundRect(Color(0xFF3A3A3E), Offset(r, y - t / 2), Size(span, t), CornerRadius(t))
            val a = minOf(x(zero), x(value))
            drawRoundRect(Accent, Offset(a, y - t / 2), Size(abs(x(value) - x(zero)), t), CornerRadius(t))
            if (min < 0) drawCircle(Color(0xFF8A8A90), 2.5.dp.toPx(), Offset(x(0f), y))
            drawCircle(Color.White, r, Offset(x(value), y))
        }
        Text(
            "${(value * 100).roundToInt()}", Modifier.width(44.dp), textAlign = TextAlign.End,
            color = if (value == default) Soft else Accent, fontSize = 13.sp,
        )
    }
}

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

@Composable
private fun DeleteDialog(onKeep: () -> Unit, onDelete: () -> Unit) {
    Dialog(onKeep) {
        Column(
            Modifier.clip(RoundedCornerShape(20.dp)).background(Raised).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Удалить снимок? Он ещё не сохранён в галерею", fontSize = 17.sp, lineHeight = 23.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Text("Оставить", Modifier.clip(CircleShape).clickable(onClick = onKeep).padding(horizontal = 16.dp, vertical = 12.dp))
                Text(
                    "Удалить",
                    Modifier.clip(CircleShape).background(Accent).clickable(onClick = onDelete).padding(horizontal = 18.dp, vertical = 12.dp),
                    color = Ink, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
