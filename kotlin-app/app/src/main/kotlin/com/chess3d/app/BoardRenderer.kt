package com.chess3d.app

import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import com.chess3d.engine.ChessModel
import com.chess3d.engine.Mesh
import com.chess3d.engine.Move
import com.chess3d.engine.MoveKind
import com.chess3d.engine.OrbitCamera
import com.chess3d.engine.Position
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.sin

/** Everything the renderer needs for one frame; replaced as a whole from the UI thread. */
class Scene(val position: Position, val lastMove: Move?, val selected: Int, val targets: List<Move>, val animate: Move?)

class BoardRenderer(private val loadModel: () -> ChessModel, private val requestFrame: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var scene: Scene? = null
    @Volatile var camera = OrbitCamera()

    private class GpuMesh(val vao: Int, val count: Int, val material: Int)

    private lateinit var model: ChessModel
    private var board = emptyList<GpuMesh>()
    private var pieces = emptyMap<Int, GpuMesh>()
    private var textures = IntArray(0)
    private var quad = GpuMesh(0, 0, 0)
    private var litProgram = 0
    private var overlayProgram = 0
    private val uniforms = HashMap<String, Int>()

    private var animating: Move? = null
    private var animationStart = 0L

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (!::model.isInitialized) model = loadModel()
        uniforms.clear()
        litProgram = program(LIT_VERTEX, LIT_FRAGMENT)
        overlayProgram = program(OVERLAY_VERTEX, OVERLAY_FRAGMENT)
        board = model.board.map(::upload)
        pieces = model.pieces.mapValues { upload(it.value) }
        val h = 0.5f
        quad = upload(Mesh(
            floatArrayOf(-h, 0f, -h, 0f, 1f, 0f, -1f, -1f, h, 0f, -h, 0f, 1f, 0f, 1f, -1f, h, 0f, h, 0f, 1f, 0f, 1f, 1f, -h, 0f, h, 0f, 1f, 0f, -1f, 1f),
            intArrayOf(0, 1, 2, 0, 2, 3), 0,
        ))
        textures = IntArray(model.images.size).also { glGenTextures(it.size, it, 0) }
        model.images.forEachIndexed { i, jpeg ->
            val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            glBindTexture(GL_TEXTURE_2D, textures[i])
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
            glGenerateMipmap(GL_TEXTURE_2D)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            bitmap.recycle()
        }
        glClearColor(0.063f, 0.102f, 0.098f, 1f)
        glEnable(GL_DEPTH_TEST)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = glViewport(0, 0, width, height)

    override fun onDrawFrame(gl: GL10?) {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val scene = scene ?: return
        val camera = camera
        val viewProjection = camera.viewProjection()
        val eye = camera.eye

        // Identity comparison: every played move is a new object, so each one animates once.
        if (scene.animate !== animating) {
            animating = scene.animate
            animationStart = SystemClock.uptimeMillis()
        }
        val raw = if (animating == null) 1f else ((SystemClock.uptimeMillis() - animationStart) / 300f).coerceIn(0f, 1f)
        val progress = raw * raw * (3 - 2 * raw)

        glUseProgram(litProgram)
        glUniformMatrix4fv(at(litProgram, "uViewProjection"), 1, false, viewProjection, 0)
        glUniform3fv(at(litProgram, "uEye"), 1, eye, 0)
        glUniform1i(at(litProgram, "uTexture"), 0)
        for (mesh in board) lit(mesh, 0f, 0f, 0f, 0f)

        glUseProgram(overlayProgram)
        glUniformMatrix4fv(at(overlayProgram, "uViewProjection"), 1, false, viewProjection, 0)
        glEnable(GL_BLEND)
        glDepthMask(false)
        scene.lastMove?.let { overlay(it.from, FILL, GOLD, 0.5f); overlay(it.to, FILL, GOLD, 0.65f) }
        if (scene.selected >= 0) overlay(scene.selected, FILL, GREEN, 0.8f)
        if (scene.position.inCheck) overlay(scene.position.kingSquare(scene.position.whiteToMove), GLOW, RED, 0.9f)
        for (to in scene.targets.map { it.to }.distinct()) overlay(to, if (scene.position[to] != 0) RING else DOT, GREEN, 0.95f)
        forEachPiece(scene, progress) { _, x, _, z -> overlay(x, z, GLOW, BLACK, 0.55f) }
        glDepthMask(true)
        glDisable(GL_BLEND)

        glUseProgram(litProgram)
        forEachPiece(scene, progress) { piece, x, y, z -> pieces[piece]?.let { lit(it, x, y, z, 1f) } }
        glBindVertexArray(0)
        if (raw < 1f) requestFrame()
    }

    private inline fun forEachPiece(scene: Scene, progress: Float, draw: (piece: Int, x: Float, y: Float, z: Float) -> Unit) {
        val move = animating
        for (sq in 0..63) {
            val piece = scene.position[sq]
            if (piece == 0) continue
            val from = when {
                move == null -> sq
                sq == move.to -> move.from
                move.kind == MoveKind.CASTLE && sq == (move.from + move.to) / 2 -> if (move.to > move.from) move.from + 3 else move.from - 4
                else -> sq
            }
            val x = ChessModel.squareX(from) + (ChessModel.squareX(sq) - ChessModel.squareX(from)) * progress
            val z = ChessModel.squareZ(from) + (ChessModel.squareZ(sq) - ChessModel.squareZ(from)) * progress
            draw(piece, x, if (from == sq) 0f else sin(progress * PI.toFloat()) * 0.6f, z)
        }
    }

    private fun lit(mesh: GpuMesh, x: Float, y: Float, z: Float, shine: Float) {
        val material = model.materials[mesh.material]
        glUniform3f(at(litProgram, "uOffset"), x, y, z)
        glUniform1f(at(litProgram, "uShine"), shine)
        glUniform3fv(at(litProgram, "uColor"), 1, material.color, 0)
        glUniform1f(at(litProgram, "uTextured"), if (material.texture >= 0) 1f else 0f)
        if (material.texture >= 0) glBindTexture(GL_TEXTURE_2D, textures[material.texture])
        draw(mesh)
    }

    private fun overlay(sq: Int, shape: Int, color: FloatArray, alpha: Float) = overlay(ChessModel.squareX(sq), ChessModel.squareZ(sq), shape, color, alpha)

    private fun overlay(x: Float, z: Float, shape: Int, color: FloatArray, alpha: Float) {
        glUniform3f(at(overlayProgram, "uOffset"), x, 0.012f, z)
        glUniform4f(at(overlayProgram, "uColor"), color[0], color[1], color[2], alpha)
        glUniform1i(at(overlayProgram, "uShape"), shape)
        draw(quad)
    }

    private fun draw(mesh: GpuMesh) {
        glBindVertexArray(mesh.vao)
        glDrawElements(GL_TRIANGLES, mesh.count, GL_UNSIGNED_INT, 0)
    }

    private fun at(program: Int, name: String) = uniforms.getOrPut("$program$name") { glGetUniformLocation(program, name) }

    private fun upload(mesh: Mesh): GpuMesh {
        val vao = IntArray(1).also { glGenVertexArrays(1, it, 0) }[0]
        val buffers = IntArray(2).also { glGenBuffers(2, it, 0) }
        val vertices = direct(mesh.vertices.size).apply { asFloatBuffer().put(mesh.vertices) }
        val indices = direct(mesh.indices.size).apply { asIntBuffer().put(mesh.indices) }
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0])
        glBufferData(GL_ARRAY_BUFFER, vertices.capacity(), vertices, GL_STATIC_DRAW)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1])
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.capacity(), indices, GL_STATIC_DRAW)
        for ((location, size, offset) in listOf(Triple(0, 3, 0), Triple(1, 3, 12), Triple(2, 2, 24))) {
            glEnableVertexAttribArray(location)
            glVertexAttribPointer(location, size, GL_FLOAT, false, 32, offset)
        }
        glBindVertexArray(0)
        return GpuMesh(vao, mesh.indices.size, mesh.material)
    }

    private fun direct(words: Int): ByteBuffer = ByteBuffer.allocateDirect(words * 4).order(ByteOrder.nativeOrder())

    private fun program(vertex: String, fragment: String): Int {
        val program = glCreateProgram()
        for ((type, source) in listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment)) {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            val ok = IntArray(1).also { glGetShaderiv(shader, GL_COMPILE_STATUS, it, 0) }[0]
            check(ok != 0) { "Shader error: ${glGetShaderInfoLog(shader)}" }
            glAttachShader(program, shader)
        }
        glLinkProgram(program)
        val ok = IntArray(1).also { glGetProgramiv(program, GL_LINK_STATUS, it, 0) }[0]
        check(ok != 0) { "Link error: ${glGetProgramInfoLog(program)}" }
        return program
    }

    private companion object {
        const val FILL = 0
        const val DOT = 1
        const val RING = 2
        const val GLOW = 3
        val GOLD = floatArrayOf(0.90f, 0.75f, 0.30f)
        val GREEN = floatArrayOf(0.35f, 0.80f, 0.40f)
        val RED = floatArrayOf(0.95f, 0.20f, 0.15f)
        val BLACK = floatArrayOf(0f, 0f, 0f)

        const val LIT_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
uniform mat4 uViewProjection;
uniform vec3 uOffset;
out vec3 vWorld;
out vec3 vNormal;
out vec2 vUv;
void main() {
    vWorld = aPosition + uOffset;
    vNormal = aNormal;
    vUv = aUv;
    gl_Position = uViewProjection * vec4(vWorld, 1.0);
}
"""
        const val LIT_FRAGMENT = """#version 300 es
precision highp float;
in vec3 vWorld;
in vec3 vNormal;
in vec2 vUv;
uniform sampler2D uTexture;
uniform vec3 uColor;
uniform vec3 uEye;
uniform float uTextured;
uniform float uShine;
out vec4 outColor;
void main() {
    vec3 base = uColor * mix(vec3(1.0), texture(uTexture, vUv).rgb, uTextured);
    base = pow(base, vec3(2.2));
    vec3 n = normalize(vNormal);
    vec3 v = normalize(uEye - vWorld);
    vec3 key = normalize(vec3(-0.45, 1.0, 0.55));
    vec3 fill = normalize(vec3(0.6, 0.5, -0.7));
    float diffuse = max(dot(n, key), 0.0) * 0.62 + max(dot(n, fill), 0.0) * 0.16;
    float ambient = mix(0.07, 0.24, n.y * 0.5 + 0.5);
    float spec = pow(max(dot(n, normalize(key + v)), 0.0), 48.0) * 0.22;
    float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.05;
    vec3 color = base * (ambient + diffuse) + vec3(spec + rim) * uShine;
    outColor = vec4(pow(color, vec3(1.0 / 2.2)), 1.0);
}
"""
        const val OVERLAY_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPosition;
layout(location = 2) in vec2 aUv;
uniform mat4 uViewProjection;
uniform vec3 uOffset;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = uViewProjection * vec4(aPosition + uOffset, 1.0);
}
"""
        const val OVERLAY_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform vec4 uColor;
uniform int uShape;
out vec4 outColor;
void main() {
    float d = length(vUv);
    float a = 1.0;
    if (uShape == 1) a = 1.0 - smoothstep(0.26, 0.32, d);
    if (uShape == 2) a = smoothstep(0.74, 0.80, d) * (1.0 - smoothstep(0.92, 0.98, d));
    if (uShape == 3) a = 1.0 - smoothstep(0.45, 1.0, d);
    outColor = vec4(uColor.rgb, uColor.a * a);
}
"""
    }
}

/** Prefers 4x antialiasing and falls back to a plain configuration. */
class AntialiasedConfig : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        for (samples in intArrayOf(4, 0)) {
            val wanted = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT
                EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE,
            )
            val found = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (egl.eglChooseConfig(display, wanted, found, 1, count) && count[0] > 0) return found[0]!!
        }
        error("No OpenGL ES 3 configuration available")
    }
}
