package app.rakurs.data

import android.content.Context
import android.graphics.Bitmap
import app.rakurs.editor.Edit
import app.rakurs.editor.EditCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties

/** Снимок внутри приложения: оригинал, правки и ссылка на готовый файл в галерее. */
data class Shot(val id: String, val dir: File, val time: Long, val edit: Edit, val gallery: String, val version: Int) {
    val original get() = File(dir, "original.jpg")
    val preview get() = File(dir, "preview.jpg")
    val thumb get() = File(dir, "thumb.jpg")
}

/**
 * Все снятые кадры. Оригинал лежит в памяти приложения и никогда не меняется,
 * поэтому в галерее достаточно одного готового файла, а правки можно продолжить в любой момент.
 */
class ShotLibrary private constructor(private val root: File) {
    private val state = MutableStateFlow<List<Shot>?>(null)

    /** null, пока список читается с диска. Сначала новые. */
    val shots = state.asStateFlow()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val found = root.listFiles().orEmpty().mapNotNull(::read)
            state.update { now -> (now.orEmpty() + found).distinctBy(Shot::id).sortedByDescending(Shot::time) }
        }
    }

    fun find(id: String) = state.value?.firstOrNull { it.id == id }

    suspend fun put(old: Shot?, photo: File, edit: Edit, gallery: String, preview: Bitmap, thumb: Bitmap) = withContext(Dispatchers.IO) {
        val time = old?.time ?: System.currentTimeMillis()
        val dir = old?.dir ?: File(root, "$time").apply { mkdirs() }
        val shot = Shot(dir.name, dir, time, edit, gallery, (old?.version ?: 0) + 1)
        if (old == null) photo.copyTo(shot.original, overwrite = true)
        write(preview, shot.preview)
        write(thumb, shot.thumb)
        val p = Properties()
        p["time"] = "$time"
        p["edit"] = EditCodec.encode(edit)
        p["gallery"] = gallery
        p["version"] = "${shot.version}"
        File(dir, META).outputStream().use { p.store(it, null) }
        state.update { now -> (listOf(shot) + now.orEmpty().filter { it.id != shot.id }).sortedByDescending(Shot::time) }
    }

    suspend fun remove(shot: Shot) = withContext(Dispatchers.IO) {
        state.update { now -> now.orEmpty().filter { it.id != shot.id } }
        shot.dir.deleteRecursively()
    }

    /** Стирает рабочие копии. Файлы в галерее остаются. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        state.value = emptyList()
        root.listFiles()?.forEach(File::deleteRecursively)
    }

    private fun write(b: Bitmap, to: File) {
        to.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }

    private fun read(dir: File): Shot? = runCatching {
        val p = Properties().apply { File(dir, META).inputStream().use(::load) }
        Shot(
            dir.name, dir, p.getProperty("time").toLong(), EditCodec.decode(p.getProperty("edit")),
            p.getProperty("gallery").orEmpty(), p.getProperty("version").toInt(),
        ).takeIf { it.original.exists() }
    }.getOrNull()

    companion object {
        private const val META = "shot.properties"
        @Volatile private var instance: ShotLibrary? = null

        fun of(context: Context): ShotLibrary = instance ?: synchronized(this) {
            instance ?: ShotLibrary(File(context.applicationContext.filesDir, "library").apply { mkdirs() }).also { instance = it }
        }
    }
}
