package com.chess3d.engine

import kotlin.math.abs
import kotlin.random.Random

enum class Level(val maxDepth: Int, val millis: Long, val noise: Int) {
    EASY(1, 300, 120), MEDIUM(3, 1200, 15), HARD(12, 3000, 0)
}

/** Alpha-beta search with iterative deepening and a capture search at the leaves. */
class Ai(private val level: Level, private val random: Random = Random.Default, private val stop: () -> Boolean = { false }) {
    private class Timeout : RuntimeException(null, null, false, false)

    private var deadline = 0L
    private var nodes = 0

    fun choose(root: Position, pastKeys: List<String> = emptyList()): Move? {
        var moves = root.legalMoves.shuffled(random)
        if (moves.size <= 1) return moves.firstOrNull()
        deadline = System.nanoTime() + level.millis * 1_000_000
        nodes = 0
        val noise = moves.associateWith { if (level.noise > 0) random.nextInt(level.noise) else 0 }
        val repeats = moves.filter { m -> root.play(m).key.let { k -> pastKeys.count { it == k } >= 2 } }.toSet()
        moves = moves.sortedByDescending { order(root, it) }
        var best = moves.first()
        try {
            for (depth in 1..level.maxDepth) {
                val scored = ArrayList<Pair<Move, Int>>()
                var alpha = -INF
                for (m in moves) {
                    val bonus = noise.getValue(m)
                    // Noise shifts each move's score, so widen the window by it to keep the bounds valid.
                    val score = (if (m in repeats) 0 else -search(root.play(m), depth - 1, -INF, -(alpha - bonus), 1)) + bonus
                    scored.add(m to score)
                    if (score > alpha) alpha = score
                }
                moves = scored.sortedByDescending { it.second }.map { it.first }
                best = moves.first()
                if (alpha > MATE - 100) break
            }
        } catch (_: Timeout) {
            // Keep the best move from the last fully searched depth.
        }
        return best
    }

    private fun search(p: Position, depth: Int, alphaIn: Int, beta: Int, ply: Int): Int {
        tick()
        if (p.halfmove >= 100 || p.insufficientMaterial) return 0
        val check = p.inCheck
        if (depth <= 0 && !check) return quiesce(p, alphaIn, beta)
        if (ply > 40) return evaluate(p)
        var alpha = alphaIn
        var best = -INF
        for (m in p.pseudoMoves().sortedByDescending { order(p, it) }) {
            val next = p.play(m)
            if (next.leftKingInCheck()) continue
            val score = -search(next, depth - 1, -beta, -alpha, ply + 1)
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) break
        }
        return if (best == -INF) (if (check) ply - MATE else 0) else best
    }

    private fun quiesce(p: Position, alphaIn: Int, beta: Int): Int {
        tick()
        var best = evaluate(p)
        var alpha = maxOf(alphaIn, best)
        if (alpha >= beta) return best
        for (m in p.pseudoMoves(capturesOnly = true).sortedByDescending { order(p, it) }) {
            val next = p.play(m)
            if (next.leftKingInCheck()) continue
            val score = -quiesce(next, -beta, -alpha)
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) break
        }
        return best
    }

    private fun tick() {
        if (++nodes and 1023 == 0 && (System.nanoTime() > deadline || stop())) throw Timeout()
    }

    private fun order(p: Position, m: Move): Int {
        val victim = abs(p[m.to])
        return VALUE[m.promotion] + if (victim == 0) 0 else 10 * VALUE[victim] - VALUE[abs(p[m.from])] / 10
    }

    companion object {
        private const val MATE = 100_000
        private const val INF = 1_000_000
        private val VALUE = intArrayOf(0, 100, 320, 330, 500, 900, 0)

        /** Score in centipawns from the point of view of the side to move. */
        fun evaluate(p: Position): Int {
            var score = 0
            var heavy = 0
            for (sq in 0..63) { val k = abs(p[sq]); if (k in KNIGHT..QUEEN) heavy += VALUE[k] }
            for (sq in 0..63) {
                val piece = p[sq]
                if (piece == 0) continue
                val kind = abs(piece)
                val at = if (piece > 0) sq else sq xor 56
                val table = if (kind == KING && heavy < 2600) KING_ENDGAME else TABLES[kind]
                val v = VALUE[kind] + table[at]
                score += if (piece > 0) v else -v
            }
            return if (p.whiteToMove) score else -score
        }

        private fun table(s: String) = s.trim().split(Regex("\\s+")).map { it.toInt() }.toIntArray()
        private val PAWNS = table("""0 0 0 0 0 0 0 0  50 50 50 50 50 50 50 50  10 10 20 30 30 20 10 10  5 5 10 25 25 10 5 5
            0 0 0 20 20 0 0 0  5 -5 -10 0 0 -10 -5 5  5 10 10 -20 -20 10 10 5  0 0 0 0 0 0 0 0""")
        private val KNIGHTS = table("""-50 -40 -30 -30 -30 -30 -40 -50  -40 -20 0 0 0 0 -20 -40  -30 0 10 15 15 10 0 -30  -30 5 15 20 20 15 5 -30
            -30 0 15 20 20 15 0 -30  -30 5 10 15 15 10 5 -30  -40 -20 0 5 5 0 -20 -40  -50 -40 -30 -30 -30 -30 -40 -50""")
        private val BISHOPS = table("""-20 -10 -10 -10 -10 -10 -10 -20  -10 0 0 0 0 0 0 -10  -10 0 5 10 10 5 0 -10  -10 5 5 10 10 5 5 -10
            -10 0 10 10 10 10 0 -10  -10 10 10 10 10 10 10 -10  -10 5 0 0 0 0 5 -10  -20 -10 -10 -10 -10 -10 -10 -20""")
        private val ROOKS = table("""0 0 0 0 0 0 0 0  5 10 10 10 10 10 10 5  -5 0 0 0 0 0 0 -5  -5 0 0 0 0 0 0 -5
            -5 0 0 0 0 0 0 -5  -5 0 0 0 0 0 0 -5  -5 0 0 0 0 0 0 -5  0 0 0 5 5 0 0 0""")
        private val QUEENS = table("""-20 -10 -10 -5 -5 -10 -10 -20  -10 0 0 0 0 0 0 -10  -10 0 5 5 5 5 0 -10  -5 0 5 5 5 5 0 -5
            0 0 5 5 5 5 0 -5  -10 5 5 5 5 5 0 -10  -10 0 5 0 0 0 0 -10  -20 -10 -10 -5 -5 -10 -10 -20""")
        private val KINGS = table("""-30 -40 -40 -50 -50 -40 -40 -30  -30 -40 -40 -50 -50 -40 -40 -30  -30 -40 -40 -50 -50 -40 -40 -30  -30 -40 -40 -50 -50 -40 -40 -30
            -20 -30 -30 -40 -40 -30 -30 -20  -10 -20 -20 -20 -20 -20 -20 -10  20 20 0 0 0 0 20 20  20 30 10 0 0 10 30 20""")
        private val KING_ENDGAME = table("""-50 -40 -30 -20 -20 -30 -40 -50  -30 -20 -10 0 0 -10 -20 -30  -30 -10 20 30 30 20 -10 -30  -30 -10 30 40 40 30 -10 -30
            -30 -10 30 40 40 30 -10 -30  -30 -10 20 30 30 20 -10 -30  -30 -30 0 0 0 0 -30 -30  -50 -30 -30 -30 -30 -30 -30 -50""")
        private val TABLES = arrayOf(IntArray(64), PAWNS, KNIGHTS, BISHOPS, ROOKS, QUEENS, KINGS)
    }
}
