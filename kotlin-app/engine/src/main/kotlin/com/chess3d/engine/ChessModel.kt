package com.chess3d.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Triangles ready for the GPU: position(3), normal(3), uv(2) per vertex. */
class Mesh(val vertices: FloatArray, val indices: IntArray, val material: Int)

/** Base colour texture index (or -1) with a flat colour fallback. */
class Material(val texture: Int, val color: FloatArray)

/**
 * Reads assets/chess_board.glb and splits it into the board plus one template per piece type.
 * Coordinates are rescaled so a square is about 1 unit, the board top is y = 0 and its centre is the origin.
 * White sits at -X; the a-file is at -Z.
 */
class ChessModel private constructor(
    val board: List<Mesh>,
    /** Keyed by signed piece (+White, -Black); each stands on y = 0, centred. */
    val pieces: Map<Int, Mesh>,
    val materials: List<Material>,
    val images: List<ByteArray>,
) {
    companion object {
        const val PITCH_X = 70.73f / 71.35f
        const val PITCH_Z = 71.97f / 71.35f
        private const val ROOT_SCALE = 0.002925048815f
        private const val UNIT = 71.35f
        private val KINDS = mapOf("Pawn" to PAWN, "Knight" to KNIGHT, "Bishop" to BISHOP, "Rook" to ROOK, "Queen" to QUEEN, "King" to KING)

        fun squareX(sq: Int) = (3.5f - sq / 8) * PITCH_X
        fun squareZ(sq: Int) = (sq % 8 - 3.5f) * PITCH_Z

        fun parse(glb: ByteArray): ChessModel {
            val buf = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
            require(buf.getInt(0) == 0x46546C67) { "Not a GLB file" }
            val jsonLength = buf.getInt(12)
            val json = Json(String(glb, 20, jsonLength, Charsets.UTF_8)).read().obj()
            val bin = 28 + jsonLength
            val accessors = json.list("accessors")
            val views = json.list("bufferViews")
            val nodes = json.list("nodes")
            val meshes = json.list("meshes")

            fun offset(accessor: Map<String, Any?>, view: Map<String, Any?>) = bin + view.int("byteOffset", 0) + accessor.int("byteOffset", 0)
            fun floats(index: Int, size: Int): FloatArray {
                val a = accessors[index]; val v = views[a.int("bufferView")]
                val start = offset(a, v); val stride = v.int("byteStride", size * 4)
                return FloatArray(a.int("count") * size) { buf.getFloat(start + it / size * stride + it % size * 4) }
            }
            fun ints(index: Int): IntArray {
                val a = accessors[index]; val start = offset(a, views[a.int("bufferView")])
                return IntArray(a.int("count")) {
                    if (a.int("componentType") == 5125) buf.getInt(start + it * 4) else buf.getShort(start + it * 2).toInt() and 0xffff
                }
            }

            val board = ArrayList<Mesh>()
            val pieces = HashMap<Int, Mesh>()

            fun visit(index: Int, parent: FloatArray, inheritedPiece: Int) {
                val node = nodes[index]
                val world = Mat4.multiply(parent, (node["matrix"] as? List<*>)?.let { m -> FloatArray(16) { (m[it] as Double).toFloat() } } ?: Mat4.identity())
                val name = (node["name"] as? String).orEmpty().split('_')
                val kind = if (name.size >= 2) KINDS[name[1]] else null
                val piece = if (kind != null && name[0] in setOf("W", "B")) (if (name[0] == "W") kind else -kind) else inheritedPiece
                if (node.containsKey("mesh") && (piece == 0 || piece !in pieces)) {
                    for (prim in meshes[node.int("mesh")].list("primitives")) {
                        val attributes = prim["attributes"].obj()
                        val mesh = bake(
                            floats(attributes.int("POSITION"), 3), floats(attributes.int("NORMAL"), 3), floats(attributes.int("TEXCOORD_0"), 2),
                            ints(prim.int("indices")), prim.int("material"), world, centre = piece != 0,
                        )
                        if (piece == 0) board.add(mesh) else pieces[piece] = mesh
                    }
                }
                (node["children"] as? List<*>)?.forEach { visit((it as Double).toInt(), world, piece) }
            }
            for (root in json.list("scenes")[json.int("scene", 0)]["nodes"] as List<*>) visit((root as Double).toInt(), Mat4.identity(), 0)

            val textures = json.list("textures")
            val materials = json.list("materials").map { m ->
                val pbr = m["pbrMetallicRoughness"].obj()
                val texture = (pbr["baseColorTexture"] as? Map<*, *>)?.let { textures[(it["index"] as Double).toInt()].int("source") } ?: -1
                val color = (pbr["baseColorFactor"] as? List<*>)?.let { c -> FloatArray(3) { (c[it] as Double).toFloat() } } ?: floatArrayOf(1f, 1f, 1f)
                Material(texture, color)
            }
            val images = json.list("images").map {
                val v = views[it.int("bufferView")]
                val start = bin + v.int("byteOffset", 0)
                glb.copyOfRange(start, start + v.int("byteLength"))
            }
            return ChessModel(board, pieces, materials, images)
        }

        private fun bake(pos: FloatArray, nor: FloatArray, uv: FloatArray, indices: IntArray, material: Int, m: FloatArray, centre: Boolean): Mesh {
            val n = pos.size / 3
            val out = FloatArray(n * 8)
            val low = FloatArray(3) { Float.MAX_VALUE }
            val high = FloatArray(3) { -Float.MAX_VALUE }
            val origin = floatArrayOf(1.4f, 57.5f, 11f)
            for (i in 0 until n) {
                var length = 0f
                for (a in 0..2) {
                    val w = m[a] * pos[i * 3] + m[4 + a] * pos[i * 3 + 1] + m[8 + a] * pos[i * 3 + 2] + m[12 + a]
                    val p = (w / ROOT_SCALE - origin[a]) / UNIT
                    out[i * 8 + a] = p
                    low[a] = min(low[a], p); high[a] = max(high[a], p)
                    val q = m[a] * nor[i * 3] + m[4 + a] * nor[i * 3 + 1] + m[8 + a] * nor[i * 3 + 2]
                    out[i * 8 + 3 + a] = q
                    length += q * q
                }
                val scale = if (length > 0f) 1f / kotlin.math.sqrt(length) else 0f
                for (a in 3..5) out[i * 8 + a] *= scale
                out[i * 8 + 6] = uv[i * 2]
                out[i * 8 + 7] = uv[i * 2 + 1]
            }
            if (centre) {
                val shift = floatArrayOf((low[0] + high[0]) / 2, low[1], (low[2] + high[2]) / 2)
                for (i in 0 until n) for (a in 0..2) out[i * 8 + a] -= shift[a]
            }
            return Mesh(out, indices, material)
        }

        @Suppress("UNCHECKED_CAST")
        private fun Any?.obj() = this as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        private fun Map<String, Any?>.list(key: String) = this[key] as List<Map<String, Any?>>
        private fun Map<String, Any?>.int(key: String) = (this[key] as Double).toInt()
        private fun Map<String, Any?>.int(key: String, default: Int) = (this[key] as? Double)?.toInt() ?: default
    }
}

/** Minimal JSON reader for the GLB header, so the module needs no dependencies. */
private class Json(private val s: String) {
    private var i = 0

    fun read(): Any? {
        space()
        return when (val c = s[i]) {
            '{' -> { i++; val map = LinkedHashMap<String, Any?>(); items('}') { val k = string(); space(); i++; map[k] = read() }; map }
            '[' -> { i++; val list = ArrayList<Any?>(); items(']') { list.add(read()) }; list }
            '"' -> string()
            't' -> { i += 4; true }
            'f' -> { i += 5; false }
            'n' -> { i += 4; null }
            else -> { val start = i; while (i < s.length && s[i] in "+-.0123456789eE") i++; require(i > start) { "Bad JSON at $i: $c" }; s.substring(start, i).toDouble() }
        }
    }

    private fun items(end: Char, item: () -> Unit) {
        space()
        while (s[i] != end) { item(); space(); if (s[i] == ',') { i++; space() } }
        i++
    }

    private fun string(): String {
        i++
        val out = StringBuilder()
        while (s[i] != '"') {
            if (s[i] == '\\') {
                i++
                when (s[i]) {
                    'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r'); 'b' -> out.append('\b'); 'f' -> out.append('\u000c')
                    'u' -> { out.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                    else -> out.append(s[i])
                }
            } else out.append(s[i])
            i++
        }
        i++
        return out.toString()
    }

    private fun space() { while (i < s.length && s[i].isWhitespace()) i++ }
}

/** Column-major 4x4 matrices, as OpenGL expects. */
object Mat4 {
    fun identity() = FloatArray(16) { if (it % 5 == 0) 1f else 0f }

    fun multiply(a: FloatArray, b: FloatArray) = FloatArray(16) { i ->
        var sum = 0f
        for (k in 0..3) sum += a[k * 4 + i % 4] * b[i / 4 * 4 + k]
        sum
    }
}

/** Orbit camera around the board centre. Yaw 0 looks from White's side. */
data class OrbitCamera(val yaw: Float = 0f, val pitch: Float = 0.95f, val zoom: Float = 1f, val aspect: Float = 1f) {
    /** Far enough that the whole board fits, also on narrow screens and when seen corner-on. */
    private val distance: Float get() {
        val halfWidth = 5.4f * (abs(kotlin.math.cos(yaw)) + abs(kotlin.math.sin(yaw)))
        return max(12.5f, halfWidth / (TAN * aspect) + 2.5f) / zoom
    }

    val eye: FloatArray get() {
        val flat = distance * kotlin.math.cos(pitch)
        return floatArrayOf(-flat * kotlin.math.cos(yaw), distance * kotlin.math.sin(pitch), flat * kotlin.math.sin(yaw))
    }

    fun drag(dx: Float, dy: Float) = copy(yaw = yaw - dx, pitch = (pitch + dy).coerceIn(0.25f, 1.5f))
    fun pinch(factor: Float) = copy(zoom = (zoom * factor).coerceIn(0.7f, 2.5f))

    /** Right, up and forward unit vectors. */
    private fun basis(): Array<FloatArray> {
        val e = eye
        val f = normalize(floatArrayOf(-e[0], -e[1], -e[2]))
        val r = normalize(floatArrayOf(-f[2], 0f, f[0]))
        val u = floatArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
        return arrayOf(r, u, f)
    }

    fun viewProjection(): FloatArray {
        val e = eye
        val (r, u, f) = basis()
        fun dot(v: FloatArray) = v[0] * e[0] + v[1] * e[1] + v[2] * e[2]
        val view = floatArrayOf(r[0], u[0], -f[0], 0f, r[1], u[1], -f[1], 0f, r[2], u[2], -f[2], 0f, -dot(r), -dot(u), dot(f), 1f)
        val near = 1f; val far = 100f
        val projection = floatArrayOf(
            1 / (TAN * aspect), 0f, 0f, 0f, 0f, 1 / TAN, 0f, 0f,
            0f, 0f, (far + near) / (near - far), -1f, 0f, 0f, 2 * far * near / (near - far), 0f,
        )
        return Mat4.multiply(projection, view)
    }

    /**
     * Squares under a tap, best guess first: the piece that was touched, then the square behind it.
     * [x] and [y] run from -1 to 1, with y pointing up.
     */
    fun pick(x: Float, y: Float, position: Position): List<Int> {
        val e = eye
        val (r, u, f) = basis()
        val d = FloatArray(3) { f[it] + r[it] * x * TAN * aspect + u[it] * y * TAN }
        val result = ArrayList<Int>()
        var nearest = Float.MAX_VALUE
        var hit = -1
        for (sq in 0..63) {
            val kind = abs(position[sq])
            if (kind == 0) continue
            // Walk up the piece's axis and test the ray's distance from it at a few heights.
            for (step in 0..6) {
                val centre = floatArrayOf(ChessModel.squareX(sq), HEIGHT[kind] * step / 6f, ChessModel.squareZ(sq))
                val to = FloatArray(3) { centre[it] - e[it] }
                val t = (to[0] * d[0] + to[1] * d[1] + to[2] * d[2]) / (d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
                var miss = 0f
                for (a in 0..2) { val k = to[a] - d[a] * t; miss += k * k }
                val radius = if (step == 0) 0.32f else 0.22f
                if (miss < radius * radius && t < nearest) { nearest = t; hit = sq }
            }
        }
        if (hit >= 0) result.add(hit)
        if (d[1] < 0) {
            val t = -e[1] / d[1]
            val row = 3.5f - (e[0] + d[0] * t) / ChessModel.PITCH_X
            val col = 3.5f + (e[2] + d[2] * t) / ChessModel.PITCH_Z
            if (row > -0.5f && row < 7.5f && col > -0.5f && col < 7.5f) {
                val sq = (row + 0.5f).toInt() * 8 + (col + 0.5f).toInt()
                if (sq != hit) result.add(sq)
            }
        }
        return result
    }

    companion object {
        private const val TAN = 0.36397f // tan(40 degrees / 2)
        /** Piece heights in board units, indexed by kind. */
        private val HEIGHT = floatArrayOf(0f, 1.11f, 1.39f, 1.57f, 1.28f, 1.8f, 2.09f)

        private fun normalize(v: FloatArray): FloatArray {
            val l = kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
    }
}
