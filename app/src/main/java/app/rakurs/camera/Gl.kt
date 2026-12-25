package app.rakurs.camera

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Шейдерная программа с кешем адресов uniform. */
class GlProgram(vertex: String, fragment: String) {
    private val id: Int
    private val uniforms = HashMap<String, Int>()

    init {
        val v = compile(GLES30.GL_VERTEX_SHADER, vertex)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
        id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, v)
        GLES30.glAttachShader(id, f)
        GLES30.glBindAttribLocation(id, 0, "aPos")
        GLES30.glLinkProgram(id)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Шейдер не собрался: " + GLES30.glGetProgramInfoLog(id) }
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
    }

    fun use() = GLES30.glUseProgram(id)

    fun at(name: String) = uniforms.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun set(name: String, v: Float) = GLES30.glUniform1f(at(name), v)
    fun set(name: String, v: Int) = GLES30.glUniform1i(at(name), v)
    fun set(name: String, a: Float, b: Float) = GLES30.glUniform2f(at(name), a, b)
    fun set(name: String, a: Float, b: Float, c: Float) = GLES30.glUniform3f(at(name), a, b, c)
    fun set(name: String, a: Float, b: Float, c: Float, d: Float) = GLES30.glUniform4f(at(name), a, b, c, d)
    fun set(name: String, v: FloatArray) = when (v.size) {
        3 -> GLES30.glUniform3fv(at(name), 1, v, 0)
        4 -> GLES30.glUniform4fv(at(name), 1, v, 0)
        else -> error("Неподдерживаемый размер ${v.size}")
    }

    private fun compile(type: Int, source: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, source)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "Ошибка в шейдере: " + GLES30.glGetShaderInfoLog(s) }
        return s
    }
}

/** Прямоугольник во весь экран. */
class FullScreenQuad {
    private val data: FloatBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    fun draw() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, data)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }
}

fun Context.shader(name: String): String = assets.open("shaders/$name").bufferedReader().use { it.readText() }
