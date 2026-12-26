package app.rakurs.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.view.Surface
import android.view.View
import android.widget.FrameLayout
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import app.rakurs.core.FramingEngine
import app.rakurs.core.Overlay
import app.rakurs.core.Phase
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp

/**
 * На старых Android система вырезает под превью часть окна и теряет кнопки рядом с ним.
 * Обёртка отключает эту оптимизацию.
 */
class PreviewHost(context: Context, val preview: CameraPreviewView) : FrameLayout(context) {
    init {
        addView(preview)
    }

    override fun requestTransparentRegion(child: View?) = Unit
}

/**
 * Превью камеры с рамкой в одном проходе видеокарты.
 *
 * Обычное превью и слой интерфейса живут на разных частотах, и рамка поверх него всегда
 * опережает картинку. Здесь рамка рисуется вместе с кадром и по времени именно этого кадра.
 */
@SuppressLint("ViewConstructor")
class CameraPreviewView(
    context: Context,
    private val engine: FramingEngine,
) : GLSurfaceView(context), Preview.SurfaceProvider, GLSurfaceView.Renderer {

    private lateinit var program: GlProgram
    private lateinit var quad: FullScreenQuad
    private var texture = 0
    @Volatile var showGrid = true
    @Volatile private var surfaceTexture: SurfaceTexture? = null
    private var request: SurfaceRequest? = null
    private var contextReady = false
    private val matrix = FloatArray(16)
    private var width = 1
    private var height = 1
    private var frameTime = 0L

    // Плавность появления элементов
    private var lastDraw = 0L
    private var boxOn = 0f
    private var guide = 0f
    private var green = 0f
    private var scan = 0f
    private var lastOverlay: Overlay? = null

    init {
        setEGLContextClientVersion(3)
        setPreserveEGLContextOnPause(true)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onSurfaceRequested(newRequest: SurfaceRequest) {
        queueEvent {
            request?.willNotProvideSurface()
            request = newRequest
            if (contextReady) serve()
        }
    }

    /** Выдаёт камере поверхность. Только в потоке GL. */
    private fun serve() {
        val r = request ?: return
        request = null
        val st = SurfaceTexture(texture)
        st.setDefaultBufferSize(r.resolution.width, r.resolution.height)
        st.setOnFrameAvailableListener { requestRender() }
        val surface = Surface(st)
        surfaceTexture = st
        // Поток GL к этому моменту мог уже завершиться, поэтому освобождаем сразу здесь.
        r.provideSurface(surface, { it.run() }) {
            if (surfaceTexture === st) surfaceTexture = null
            surface.release()
            st.release()
        }
        lastRequest = r
    }

    private var lastRequest: SurfaceRequest? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = GlProgram(context.shader("camera.vert"), context.shader("camera.frag"))
        quad = FullScreenQuad()
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        // Контекст пересоздан: старая поверхность больше не рисуется, просим камеру взять новую.
        if (contextReady) {
            surfaceTexture = null
            lastRequest?.invalidate()
        }
        contextReady = true
        serve()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w
        height = h
        GLES30.glViewport(0, 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture
        if (st == null) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        try {
            st.updateTexImage()
        } catch (_: RuntimeException) {
            return
        }
        st.getTransformMatrix(matrix)
        val stamp = st.timestamp
        if (stamp != 0L && stamp != frameTime) frameTime = stamp
        val overlay = engine.render(FrameClock.normalize(frameTime))
        animate(overlay)

        val density = resources.displayMetrics.density
        program.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        program.set("uCam", 0)
        GLES30.glUniformMatrix4fv(program.at("uTex"), 1, false, matrix, 0)
        program.set("uAspect", height.toFloat() / width)
        program.set("uPx", 1f / width)
        program.set("uDp", density / width)
        program.set("uGrid", if (showGrid) 1f - 0.6f * boxOn else 0f)
        program.set("uTime", (SystemClock.uptimeMillis() % 100_000) / 1000f)
        program.set("uScan", scan)
        val box = (overlay.box ?: lastOverlay?.box)
        if (box != null) program.set("uBox", box.center.x, box.center.y, box.width, box.roll)
        program.set("uBoxOn", if (box == null) 0f else boxOn)
        program.set("uGuide", if (box == null) 0f else guide)
        program.set("uHandles", 1f - green)
        program.set("uAligned", green)
        quad.draw()
        if (overlay.box != null) lastOverlay = overlay
    }

    private fun animate(o: Overlay) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastDraw) / 1000f).coerceIn(0f, 0.1f)
        lastDraw = now
        val k = 1f - exp(-dt / 0.09f)
        fun ease(v: Float, to: Float) = v + (to - v) * k
        boxOn = ease(boxOn, if (o.box != null) 1f else 0f)
        guide = ease(guide, if (o.box != null && o.phase != Phase.ADJUSTING) 1f else 0f)
        green = ease(green, if (o.aligned) 1f else 0f)
        scan = ease(scan, if (o.phase == Phase.SCANNING) 1f else 0f)
    }
}
