package app.rakurs.editor

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.rakurs.core.LookId
import app.rakurs.data.Settings
import app.rakurs.data.Shot
import app.rakurs.data.ShotLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class EditorUi(
    val preview: Bitmap? = null,
    val original: Bitmap? = null,
    val edit: Edit = Edit(),
    val thumbs: Map<LookId, Bitmap> = emptyMap(),
    val suggested: LookId? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val saving: Boolean = false,
    /** Правят уже сохранённый снимок. */
    val reopened: Boolean = false,
    val error: String? = null,
)

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = PhotoEngine(app)
    private val labels = SceneLabels()
    private val gallery = GallerySaver(app)
    private val state = MutableStateFlow(EditorUi())
    val ui = state.asStateFlow()

    private var history = History(Edit())
    private val library = ShotLibrary.of(app)
    private val settings = Settings.of(app)
    private var file: File? = null

    /** Уже сохранённый снимок, если правят его, а не только что снятый. */
    private var shot: Shot? = null
    private var opened = Edit()
    private var loading: Job? = null
    private val redraw = Channel<Unit>(Channel.CONFLATED)

    // Картинка на экране не должна меняться под рукой у системы, поэтому чередуем три.
    private val pool = arrayOfNulls<Bitmap>(3)
    private var turn = 0

    init {
        viewModelScope.launch {
            for (x in redraw) {
                turn = (turn + 1) % pool.size
                val drawn = runCatching { engine.render(state.value.edit, PREVIEW_SIDE, pool[turn]) }
                drawn.onSuccess { b ->
                    pool[turn] = b
                    state.update { it.copy(preview = b, error = null) }
                }.onFailure { fail("Не удалось обработать снимок") }
            }
        }
    }

    /** Есть ли что терять при выходе. */
    val changed get() = shot == null || state.value.edit != opened

    fun open(photo: File) = open(photo, null)
    fun open(saved: Shot) = open(saved.original, saved)

    private fun open(photo: File, saved: Shot?) {
        if (file == photo) return
        file = photo
        shot = saved
        opened = saved?.edit ?: Edit()
        history = History(opened)
        state.value = EditorUi(edit = opened, reopened = saved != null)
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                val small = engine.load(photo)
                val original = engine.render(Edit(), PREVIEW_SIDE)
                state.update { it.copy(original = original, preview = if (saved == null) original else null) }
                if (saved != null) redraw.trySend(Unit)
                launch {
                    for (l in Looks) {
                        val t = engine.render(Edit(look = l.id), THUMB_SIDE)
                        state.update { it.copy(thumbs = it.thumbs + (l.id to t)) }
                    }
                }
                // Образ по сюжету применяется сразу, если пользователь ещё ничего не выбрал сам.
                // Отмена возвращает исходный снимок.
                val look = labels.suggest(small)
                state.update { it.copy(suggested = look) }
                val untouched = saved == null && state.value.edit == Edit() && !history.canRedo
                if (untouched && settings.prefs.value.autoLook) commit(Edit(look = look))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail("Снимок не открылся")
            }
        }
    }

    /** Правка на лету, пока палец на ползунке. */
    fun change(e: Edit) {
        state.update { it.copy(edit = e) }
        redraw.trySend(Unit)
    }

    /** Законченная правка: попадает в историю отмены. */
    fun commit(e: Edit = state.value.edit) {
        history.commit(e)
        show(e)
    }

    fun undo() = show(history.undo())
    fun redo() = show(history.redo())

    private fun show(e: Edit) {
        state.update { it.copy(edit = e, canUndo = history.canUndo, canRedo = history.canRedo) }
        redraw.trySend(Unit)
    }

    private fun fail(text: String) = state.update { it.copy(error = text, saving = false) }

    fun save(onSaved: () -> Unit) {
        val photo = file ?: return
        val edit = state.value.edit
        if (state.value.saving) return
        state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val full = if (edit.isOriginal) null else engine.render(edit, Int.MAX_VALUE)
                val ref = gallery.save(photo, full, shot?.gallery, shot == null && settings.prefs.value.keepOriginal)
                full?.recycle()
                // Снимок уже в галерее. Сбой рабочей копии не должен предлагать сохранить его второй раз.
                runCatching { library.put(shot, photo, edit, ref, engine.render(edit, PREVIEW_SIDE), engine.render(edit, SMALL_SIDE)) }
            }.onSuccess {
                state.update { it.copy(saving = false) }
                close()
                onSaved()
            }.onFailure { fail("Не сохранилось. Проверьте свободное место и доступ к памяти") }
        }
    }

    /** Закрывает снимок. Черновик стирается, сохранённый снимок остаётся как был. */
    fun close() {
        loading?.cancel()
        if (shot == null) file?.delete()
        file = null
        shot = null
    }

    override fun onCleared() {
        engine.close()
        labels.close()
    }

    private companion object {
        const val PREVIEW_SIDE = 1600
        const val THUMB_SIDE = 260
        const val SMALL_SIDE = 480
    }
}
