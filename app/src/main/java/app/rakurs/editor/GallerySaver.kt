package app.rakurs.editor

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Кладёт готовый снимок в галерею. Сеть и доступ ко всем фото не нужны. */
class GallerySaver(private val context: Context) {

    /**
     * Кладёт в галерею один готовый файл и возвращает ссылку на него.
     * edited == null: правок нет, уходит сам снимок без пережатия.
     * replace: ссылка на прежнюю версию этого же снимка, она обновляется, а не дублируется.
     * keepOriginal: ещё и копия без правок в Rakurs/Originals, только если это включили в настройках.
     */
    suspend fun save(original: File, edited: Bitmap?, replace: String?, keepOriginal: Boolean): String = withContext(Dispatchers.IO) {
        val name = "Rakurs_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        if (edited == null) return@withContext put(original, "$name.jpg", ALBUM, replace)
        val temp = File.createTempFile("save", ".jpg", context.cacheDir)
        try {
            temp.outputStream().use {
                if (!edited.compress(Bitmap.CompressFormat.JPEG, 95, it)) throw IOException("JPEG не записан")
            }
            copyExif(original, temp)
            val saved = put(temp, "$name.jpg", ALBUM, replace)
            // Копия вспомогательная: если она не записалась, готовый снимок всё равно сохранён.
            if (keepOriginal) runCatching { put(original, "${name}_original.jpg", "$ALBUM/Originals", null) }
            saved
        } finally {
            temp.delete()
        }
    }

    /** Ссылка для «Поделиться» или null, если файл уже удалили из галереи. */
    suspend fun shareable(ref: String): Uri? = withContext(Dispatchers.IO) {
        if (ref.isEmpty()) return@withContext null
        if (!ref.startsWith("/")) {
            val uri = Uri.parse(ref)
            return@withContext uri.takeIf { runCatching { context.contentResolver.openInputStream(it)?.close() }.isSuccess }
        }
        if (!File(ref).exists()) return@withContext null
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        @Suppress("DEPRECATION")
        context.contentResolver.query(images, arrayOf(MediaStore.Images.Media._ID), "${MediaStore.Images.Media.DATA}=?", arrayOf(ref), null)
            ?.use { if (it.moveToFirst()) ContentUris.withAppendedId(images, it.getLong(0)) else null }
    }

    suspend fun delete(ref: String) = withContext(Dispatchers.IO) {
        if (ref.startsWith("/")) {
            File(ref).delete()
            MediaScannerConnection.scanFile(context, arrayOf(ref), null, null)
        } else if (ref.isNotEmpty()) {
            runCatching { context.contentResolver.delete(Uri.parse(ref), null, null) }
        }
    }

    private fun put(file: File, name: String, folder: String, replace: String?): String {
        if (!replace.isNullOrEmpty() && overwrite(file, replace)) return replace
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) putModern(file, name, folder) else putLegacy(file, name, folder)
    }

    /** false, если прежний файл удалили из галереи: тогда создаётся новый. */
    private fun overwrite(file: File, ref: String): Boolean {
        if (ref.startsWith("/")) {
            val old = File(ref)
            if (!old.exists()) return false
            file.copyTo(old, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(ref), arrayOf("image/jpeg"), null)
            return true
        }
        val out = runCatching { context.contentResolver.openOutputStream(Uri.parse(ref), "rwt") }.getOrNull() ?: return false
        out.use { o -> file.inputStream().use { it.copyTo(o) } }
        return true
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun putModern(file: File, name: String, folder: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val target = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri: Uri = resolver.insert(target, values) ?: throw IOException("Галерея не принимает снимок")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Галерея не принимает снимок")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return uri.toString()
        } catch (e: Exception) {
            // Недописанный файл в галерее не оставляем.
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun putLegacy(file: File, name: String, folder: String): String {
        val dir = File(Environment.getExternalStorageDirectory(), folder)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Папка не создана")
        val out = File(dir, name)
        file.copyTo(out, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(out.path), arrayOf("image/jpeg"), null)
        return out.path
    }

    /** Дата, камера и параметры съёмки остаются в файле. Поворот уже применён к пикселям. */
    private fun copyExif(from: File, to: File) {
        val src = ExifInterface(from)
        val dst = ExifInterface(to)
        for (tag in TAGS) src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
        dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        dst.setAttribute(ExifInterface.TAG_SOFTWARE, "Rakurs")
        dst.saveAttributes()
    }

    private companion object {
        val ALBUM = "${Environment.DIRECTORY_PICTURES}/Rakurs"
        val TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE,
        )
    }
}
