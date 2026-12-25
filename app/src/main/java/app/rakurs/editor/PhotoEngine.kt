package app.rakurs.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import androidx.exifinterface.media.ExifInterface
import app.rakurs.camera.FullScreenQuad
import app.rakurs.camera.GlProgram
import app.rakurs.camera.shader
import app.rakurs.core.LookId
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Применяет правки на видеокарте. Превью, миниатюры и файл в полном размере считает один и тот же шейдер. */
class PhotoEngine(private val context: Context) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "photo-gl") }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private lateinit var program: GlProgram
    private lateinit var blur: GlProgram
    private lateinit var quad: FullScreenQuad
    private var maxTexture = 4096

    private var source = 0
    private var glow = 0
    private var photoW = 0
    private var photoH = 0
    private var pixels: ByteBuffer? = null

    /** Загружает снимок и возвращает уменьшенную копию для анализа цветов и сюжета. */
    suspend fun load(file: File): Bitmap = withContext(dispatcher) {
        start()
        val full = decodeUpright(file, min(maxTexture, MAX_SIDE))
        photoW = full.width
        photoH = full.height
        GLES30.glDeleteTextures(2, intArrayOf(source, glow), 0)
        source = texture()
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, full, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        glow = makeGlow()
        val k = 480f / max(photoW, photoH)
        val small = Bitmap.createScaledBitmap(full, (photoW * k).roundToInt(), (photoH * k).roundToInt(), true)
        if (small !== full) full.recycle()
        small
    }

    /** maxSide ограничивает длинную сторону результата вместе с рамкой; Int.MAX_VALUE даёт полный размер. */
    suspend fun render(edit: Edit, maxSide: Int, reuse: Bitmap? = null): Bitmap = withContext(dispatcher) {
        val m = FrameLayout.of(edit.frame, photoH >= photoW)
        val short = min(photoW, photoH).toFloat()
        val fullW = photoW + (m.left + m.right) * short
        val fullH = photoH + (m.top + m.bottom) * short
        val k = min(1f, min(maxSide, maxTexture) / max(fullW, fullH))
        val w = (fullW * k).roundToInt()
        val h = (fullH * k).roundToInt()

        val target = texture()
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        val fbo = attach(target)
        GLES30.glViewport(0, 0, w, h)
        program.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glow)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source)
        program.set("uSrc", 0)
        program.set("uGlowTex", 1)
        program.set("uOut", w.toFloat(), h.toFloat())
        program.set("uRect", m.left * short / fullW, m.top * short / fullH, photoW / fullW, photoH / fullH)
        program.set("uAspect", photoW.toFloat() / photoH)
        program.set("uFrame", edit.frame.ordinal)
        setLook(edit)
        quad.draw()

        val out = reuse?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val size = w * h * 4
        val buf = pixels?.takeIf { it.capacity() >= size } ?: ByteBuffer.allocateDirect(size).also { pixels = it }
        buf.clear()
        buf.limit(size)
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        val error = GLES30.glGetError()
        GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        GLES30.glDeleteTextures(1, intArrayOf(target), 0)
        if (error != GLES30.GL_NO_ERROR) throw IOException("Видеокарта не справилась: $error")
        out.copyPixelsFromBuffer(buf)
        // Буфер полного размера занимает десятки мегабайт, держать его незачем.
        if (size > KEEP_BUFFER) pixels = null
        out
    }

    private fun setLook(e: Edit) {
        val look = lookOf(e.look)
        val a = e.lookAmount
        program.set("uExposure", e.tone(Tone.EXPOSURE))
        program.set("uContrast", e.tone(Tone.CONTRAST))
        program.set("uWarmth", e.tone(Tone.WARMTH))
        program.set("uSaturation", e.tone(Tone.SATURATION))
        program.set("uShadows", e.tone(Tone.SHADOWS))
        program.set("uHighlights", e.tone(Tone.HIGHLIGHTS))
        program.set("uGrain", min(1f, e.effect(Effect.GRAIN) + look.grain * a))
        program.set("uVignette", min(1f, e.effect(Effect.VIGNETTE) + look.vignette * a))
        program.set("uGlow", min(1f, e.effect(Effect.GLOW) + look.glow * a))
        program.set("uLook", if (look.id == LookId.NONE) 0f else a)
        program.set("uLift", look.lift)
        program.set("uGamma", look.gamma)
        program.set("uGain", look.gain)
        program.set("uLookSat", look.saturation)
        program.set("uLookCon", look.contrast)
        program.set("uFade", look.fade)
        program.set("uMono", look.mono)
        program.set("uShTint", look.shadowTint)
        program.set("uHiTint", look.lightTint)
        program.set("uHalftone", look.halftone)
        program.set("uPaper", look.paper)
    }

    /** Размытые света для свечения: 1/8 размера, два прохода. */
    private fun makeGlow(): Int {
        val k = 256f / min(photoW, photoH)
        val w = (photoW * k).roundToInt().coerceAtLeast(1)
        val h = (photoH * k).roundToInt().coerceAtLeast(1)
        var from = source
        for (pass in 0..1) {
            val t = texture()
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            val fbo = attach(t)
            GLES30.glViewport(0, 0, w, h)
            blur.use()
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, from)
            blur.set("uSrc", 0)
            blur.set("uStep", if (pass == 0) 1.6f / w else 0f, if (pass == 0) 0f else 1.6f / h)
            blur.set("uBright", if (pass == 0) 1f else 0f)
            quad.draw()
            GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            if (from != source) GLES30.glDeleteTextures(1, intArrayOf(from), 0)
            from = t
        }
        return from
    }

    private fun texture(): Int {
        val id = IntArray(1)
        GLES30.glGenTextures(1, id, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return id[0]
    }

    private fun attach(texture: Int): Int {
        val id = IntArray(1)
        GLES30.glGenFramebuffers(1, id, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, id[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
        return id[0]
    }

    private fun start() {
        if (eglContext != EGL14.EGL_NO_CONTEXT) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL недоступен" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(
            display,
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40 /* ES3 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE,
            ),
            0, configs, 0, 1, count, 0,
        )
        val config = checkNotNull(configs[0]) { "Нет подходящей конфигурации EGL" }
        val ctx = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        check(ctx != null && ctx != EGL14.EGL_NO_CONTEXT) { "Контекст OpenGL ES 3 не создан" }
        surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, surface, surface, ctx)) { "Контекст OpenGL не активирован" }
        eglContext = ctx
        val vertex = context.shader("photo.vert")
        program = GlProgram(vertex, context.shader("photo.frag"))
        blur = GlProgram(vertex, context.shader("blur.frag"))
        quad = FullScreenQuad()
        val size = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, size, 0)
        maxTexture = size[0]
    }

    override fun close() {
        executor.execute {
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
        }
        executor.shutdown()
    }

    companion object {
        /** Снимки на 50 Мп и больше уменьшаются, иначе памяти не хватит на половине телефонов. */
        private const val MAX_SIDE = 5000
        private const val KEEP_BUFFER = 12_000_000

        fun decodeUpright(file: File, maxSide: Int): Bitmap {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw IOException("Снимок не читается")
            val degrees = ExifInterface(file).rotationDegrees
            if (degrees == 0) return raw
            val turned = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(degrees.toFloat()) }, false)
            if (turned !== raw) raw.recycle()
            return turned
        }
    }
}
