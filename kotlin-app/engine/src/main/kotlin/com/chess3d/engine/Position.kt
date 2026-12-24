package com.chess3d.engine

import kotlin.math.abs

const val PAWN = 1
const val KNIGHT = 2
const val BISHOP = 3
const val ROOK = 4
const val QUEEN = 5
const val KING = 6

enum class MoveKind { NORMAL, DOUBLE_PAWN, EN_PASSANT, CASTLE }

data class Move(val from: Int, val to: Int, val promotion: Int = 0, val kind: MoveKind = MoveKind.NORMAL) {
    fun uci() = squareName(from) + squareName(to) + if (promotion != 0) "nbrq"[promotion - KNIGHT] else ""
}

/** Squares run 0..63 from a8 to h1. */
fun squareName(sq: Int) = "${"abcdefgh"[sq % 8]}${8 - sq / 8}"
fun parseSquare(s: String) = (8 - (s[1] - '0')) * 8 + (s[0] - 'a')

private const val WK = 1
private const val WQ = 2
private const val BK = 4
private const val BQ = 8

/** Immutable position. Pieces are positive for White and negative for Black. */
class Position private constructor(
    private val board: ByteArray,
    val whiteToMove: Boolean,
    private val castling: Int,
    private val epSquare: Int,
    val halfmove: Int,
    val fullmove: Int,
    private val whiteKing: Int,
    private val blackKing: Int,
) {
    operator fun get(sq: Int): Int = board[sq].toInt()
    fun isWhite(sq: Int) = board[sq] > 0
    fun kingSquare(white: Boolean) = if (white) whiteKing else blackKing
    val inCheck: Boolean get() = attacked(kingSquare(whiteToMove), !whiteToMove)

    fun attacked(sq: Int, byWhite: Boolean): Boolean {
        val row = sq shr 3
        val col = sq and 7
        val sign = if (byWhite) 1 else -1
        val pawnRow = row + sign
        if (pawnRow in 0..7) {
            if (col > 0 && this[pawnRow * 8 + col - 1] == sign * PAWN) return true
            if (col < 7 && this[pawnRow * 8 + col + 1] == sign * PAWN) return true
        }
        for (d in KNIGHT_STEPS) {
            val r = row + d[0]; val c = col + d[1]
            if (r in 0..7 && c in 0..7 && this[r * 8 + c] == sign * KNIGHT) return true
        }
        for (i in 0..7) {
            val d = RAYS[i]
            var r = row + d[0]; var c = col + d[1]; var distance = 1
            while (r in 0..7 && c in 0..7) {
                val p = this[r * 8 + c] * sign
                if (p != 0) {
                    if (p == QUEEN || (p == KING && distance == 1) || p == (if (i < 4) ROOK else BISHOP)) return true
                    break
                }
                r += d[0]; c += d[1]; distance++
            }
        }
        return false
    }

    /** Moves that obey piece movement but may leave the mover's king in check. */
    fun pseudoMoves(capturesOnly: Boolean = false): List<Move> {
        val out = ArrayList<Move>(48)
        val sign = if (whiteToMove) 1 else -1
        for (from in 0..63) {
            val p = this[from] * sign
            if (p <= 0) continue
            val row = from shr 3; val col = from and 7
            when (p) {
                PAWN -> pawnMoves(out, from, row, col, sign, capturesOnly)
                KNIGHT -> for (d in KNIGHT_STEPS) step(out, from, row + d[0], col + d[1], sign, capturesOnly)
                KING -> {
                    for (d in RAYS) step(out, from, row + d[0], col + d[1], sign, capturesOnly)
                    if (!capturesOnly) castles(out, from)
                }
                else -> for (i in (if (p == BISHOP) 4 else 0)..(if (p == ROOK) 3 else 7)) {
                    var r = row + RAYS[i][0]; var c = col + RAYS[i][1]
                    while (step(out, from, r, c, sign, capturesOnly)) { r += RAYS[i][0]; c += RAYS[i][1] }
                }
            }
        }
        return out
    }

    /** Adds the move if allowed; returns true when a sliding piece may continue. */
    private fun step(out: MutableList<Move>, from: Int, r: Int, c: Int, sign: Int, capturesOnly: Boolean): Boolean {
        if (r !in 0..7 || c !in 0..7) return false
        val target = this[r * 8 + c] * sign
        if (target < 0 || (target == 0 && !capturesOnly)) out.add(Move(from, r * 8 + c))
        return target == 0
    }

    private fun pawnMoves(out: MutableList<Move>, from: Int, row: Int, col: Int, sign: Int, capturesOnly: Boolean) {
        val next = row - sign
        if (next !in 0..7) return
        fun add(to: Int, kind: MoveKind = MoveKind.NORMAL) {
            if (next == 0 || next == 7) for (k in QUEEN downTo KNIGHT) out.add(Move(from, to, k)) else out.add(Move(from, to, 0, kind))
        }
        val ahead = next * 8 + col
        if (this[ahead] == 0 && (!capturesOnly || next == 0 || next == 7)) {
            add(ahead)
            val home = if (sign > 0) 6 else 1
            if (row == home && !capturesOnly && this[ahead - sign * 8] == 0) out.add(Move(from, ahead - sign * 8, 0, MoveKind.DOUBLE_PAWN))
        }
        for (dc in -1..1 step 2) {
            if (col + dc !in 0..7) continue
            val to = next * 8 + col + dc
            if (this[to] * sign < 0) add(to) else if (to == epSquare) add(to, MoveKind.EN_PASSANT)
        }
    }

    private fun castles(out: MutableList<Move>, from: Int) {
        val home = if (whiteToMove) 60 else 4
        val rights = if (whiteToMove) castling else castling shr 2
        if (from != home || rights and 3 == 0 || attacked(home, !whiteToMove)) return
        if (rights and WK != 0 && this[home + 1] == 0 && this[home + 2] == 0 && !attacked(home + 1, !whiteToMove))
            out.add(Move(home, home + 2, 0, MoveKind.CASTLE))
        if (rights and WQ != 0 && this[home - 1] == 0 && this[home - 2] == 0 && this[home - 3] == 0 && !attacked(home - 1, !whiteToMove))
            out.add(Move(home, home - 2, 0, MoveKind.CASTLE))
    }

    val legalMoves: List<Move> by lazy(LazyThreadSafetyMode.NONE) {
        pseudoMoves().filter { !play(it).leftKingInCheck() }
    }

    /** True if the side that just moved left its own king attacked. */
    fun leftKingInCheck() = attacked(kingSquare(!whiteToMove), whiteToMove)

    fun play(m: Move): Position {
        val b = board.copyOf()
        val piece = this[m.from]
        val sign = if (whiteToMove) 1 else -1
        val capture = b[m.to].toInt() != 0
        b[m.from] = 0
        b[m.to] = (if (m.promotion != 0) m.promotion * sign else piece).toByte()
        var ep = -1
        when (m.kind) {
            MoveKind.EN_PASSANT -> b[m.to + sign * 8] = 0
            MoveKind.CASTLE -> {
                val rookFrom = if (m.to > m.from) m.from + 3 else m.from - 4
                b[(m.from + m.to) / 2] = b[rookFrom]
                b[rookFrom] = 0
            }
            MoveKind.DOUBLE_PAWN -> {
                // Only record it when an enemy pawn stands beside, so repetition checks stay exact.
                val c = m.to and 7
                if ((c > 0 && b[m.to - 1].toInt() == -piece) || (c < 7 && b[m.to + 1].toInt() == -piece)) ep = (m.from + m.to) / 2
            }
            MoveKind.NORMAL -> {}
        }
        val pawn = abs(piece) == PAWN
        return Position(
            b, !whiteToMove, castling and castleMask(m.from) and castleMask(m.to), ep,
            if (pawn || capture) 0 else halfmove + 1, if (whiteToMove) fullmove else fullmove + 1,
            if (piece == KING) m.to else whiteKing, if (piece == -KING) m.to else blackKing,
        )
    }

    /** Neither side has enough material to mate: bare kings, one minor, or same-coloured bishops. */
    val insufficientMaterial: Boolean get() {
        var minors = 0; var knights = 0; var bishopColours = 0
        for (sq in 0..63) when (abs(this[sq])) {
            0, KING -> {}
            KNIGHT -> { minors++; knights++ }
            BISHOP -> { minors++; bishopColours = bishopColours or (1 shl ((sq / 8 + sq % 8) % 2)) }
            else -> return false
        }
        return minors <= 1 || (knights == 0 && bishopColours != 3)
    }

    /** Placement, side, castling and en passant: what counts for threefold repetition. */
    val key: String by lazy(LazyThreadSafetyMode.NONE) {
        buildString {
            for (r in 0..7) {
                var gap = 0
                for (c in 0..7) {
                    val p = this@Position[r * 8 + c]
                    if (p == 0) { gap++; continue }
                    if (gap > 0) { append(gap); gap = 0 }
                    append(if (p > 0) " PNBRQK"[p] else " pnbrqk"[-p])
                }
                if (gap > 0) append(gap)
                if (r < 7) append('/')
            }
            append(if (whiteToMove) " w " else " b ")
            if (castling == 0) append('-') else for (i in 0..3) if (castling and (1 shl i) != 0) append("KQkq"[i])
            append(' ').append(if (epSquare < 0) "-" else squareName(epSquare))
        }
    }

    fun fen() = "$key $halfmove $fullmove"

    companion object {
        private val KNIGHT_STEPS = arrayOf(
            intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, -2), intArrayOf(-1, 2),
            intArrayOf(1, -2), intArrayOf(1, 2), intArrayOf(2, -1), intArrayOf(2, 1),
        )
        /** Four straight directions, then four diagonals. */
        private val RAYS = arrayOf(
            intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(0, 1),
            intArrayOf(-1, -1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(1, 1),
        )

        private fun castleMask(sq: Int) = when (sq) {
            60 -> (WK or WQ).inv(); 63 -> WK.inv(); 56 -> WQ.inv()
            4 -> (BK or BQ).inv(); 7 -> BK.inv(); 0 -> BQ.inv()
            else -> -1
        }

        val START = fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")

        fun fromFen(fen: String): Position {
            val f = fen.trim().split(' ')
            val b = ByteArray(64)
            var sq = 0
            for (ch in f[0]) when {
                ch == '/' -> {}
                ch.isDigit() -> sq += ch - '0'
                else -> { val k = "pnbrqk".indexOf(ch.lowercaseChar()) + 1; b[sq++] = (if (ch.isUpperCase()) k else -k).toByte() }
            }
            var rights = 0
            for (ch in f[2]) if (ch != '-') rights = rights or (1 shl "KQkq".indexOf(ch))
            return Position(
                b, f[1] == "w", rights, if (f[3] == "-") -1 else parseSquare(f[3]),
                f.getOrNull(4)?.toInt() ?: 0, f.getOrNull(5)?.toInt() ?: 1,
                b.indexOf(KING.toByte()), b.indexOf((-KING).toByte()),
            )
        }
    }
}
