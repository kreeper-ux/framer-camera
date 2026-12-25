package app.rakurs.editor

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
     * edited == null: правок нет, в галерею уходит сам снимок без пережатия.
     * Иначе сохраняются оба: результат в альбом Rakurs, нетронутый оригинал в Rakurs/Originals.
     */
    suspend fun save(original: File, edited: Bitmap?) = withContext(Dispatchers.IO) {
        val name = "Rakurs_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        if (edited == null) {
            put(original, "$name.jpg", ALBUM)
            return@withContext
        }
        val temp = File.createTempFile("save", ".jpg", context.cacheDir)
        try {
            temp.outputStream().use {
                if (!edited.compress(Bitmap.CompressFormat.JPEG, 95, it)) throw IOException("JPEG не записан")
            }
            copyExif(original, temp)
            put(temp, "$name.jpg", ALBUM)
            put(original, "${name}_original.jpg", "$ALBUM/Originals")
        } finally {
            temp.delete()
        }
    }

    private fun put(file: File, name: String, folder: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) putModern(file, name, folder) else putLegacy(file, name, folder)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun putModern(file: File, name: String, folder: String) {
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
        } catch (e: Exception) {
            // Недописанный файл в галерее не оставляем.
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun putLegacy(file: File, name: String, folder: String) {
        val dir = File(Environment.getExternalStorageDirectory(), folder)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Папка не создана")
        val out = File(dir, name)
        file.copyTo(out, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(out.path), arrayOf("image/jpeg"), null)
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
