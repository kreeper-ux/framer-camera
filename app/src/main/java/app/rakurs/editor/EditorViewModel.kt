package app.rakurs.editor

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.rakurs.core.LookId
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
    val error: String? = null,
)

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = PhotoEngine(app)
    private val labels = SceneLabels()
    private val gallery = GallerySaver(app)
    private val state = MutableStateFlow(EditorUi())
    val ui = state.asStateFlow()

    private var history = History(Edit())
    private var file: File? = null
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

    fun open(photo: File) {
        if (file == photo) return
        file = photo
        history = History(Edit())
        state.value = EditorUi()
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                val small = engine.load(photo)
                val original = engine.render(Edit(), PREVIEW_SIDE)
                state.update { it.copy(original = original, preview = original) }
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
                if (state.value.edit == Edit() && !history.canRedo) commit(Edit(look = look))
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
                if (edit.isOriginal) {
                    gallery.save(photo, null)
                } else {
                    val full = engine.render(edit, Int.MAX_VALUE)
                    gallery.save(photo, full)
                    full.recycle()
                }
            }.onSuccess {
                state.update { it.copy(saving = false) }
                delete()
                onSaved()
            }.onFailure { fail("Не сохранилось. Проверьте свободное место и доступ к памяти") }
        }
    }

    /** Убирает рабочую копию снимка. */
    fun delete() {
        loading?.cancel()
        file?.delete()
        file = null
    }

    override fun onCleared() {
        engine.close()
        labels.close()
    }

    private companion object {
        const val PREVIEW_SIDE = 1600
        const val THUMB_SIDE = 260
    }
}
