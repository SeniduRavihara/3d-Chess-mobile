package com.chess3d.engine

import kotlin.math.abs

enum class Status { PLAYING, CHECKMATE, STALEMATE, FIFTY_MOVES, REPETITION, INSUFFICIENT_MATERIAL }

/** A game in progress, with full history for undo, repetition and saving. */
class Game {
    private val positions = mutableListOf(Position.START)
    private val played = mutableListOf<Move>()
    private val labels = mutableListOf<String>()

    val position: Position get() = positions.last()
    val moves: List<Move> get() = played
    val sanMoves: List<String> get() = labels
    val lastMove: Move? get() = played.lastOrNull()
    val pastKeys: List<String> get() = positions.map { it.key }

    val status: Status get() = when {
        position.legalMoves.isEmpty() -> if (position.inCheck) Status.CHECKMATE else Status.STALEMATE
        position.insufficientMaterial -> Status.INSUFFICIENT_MATERIAL
        position.halfmove >= 100 -> Status.FIFTY_MOVES
        positions.count { it.key == position.key } >= 3 -> Status.REPETITION
        else -> Status.PLAYING
    }

    fun play(move: Move): Boolean {
        if (status != Status.PLAYING || move !in position.legalMoves) return false
        labels.add(san(position, move))
        played.add(move)
        positions.add(position.play(move))
        return true
    }

    fun undo(): Boolean {
        if (played.isEmpty()) return false
        played.removeAt(played.size - 1)
        labels.removeAt(labels.size - 1)
        positions.removeAt(positions.size - 1)
        return true
    }

    /** Kinds of the pieces captured by the given side, strongest first. */
    fun capturedBy(white: Boolean): List<Int> = played.indices.mapNotNull { i ->
        val before = positions[i]
        if (before.whiteToMove != white) null
        else if (played[i].kind == MoveKind.EN_PASSANT) PAWN
        else abs(before[played[i].to]).takeIf { it != 0 }
    }.sortedDescending()

    fun save(): String = played.joinToString(" ") { it.uci() }

    companion object {
        /** Replays a saved game, stopping at the first move that is not legal. */
        fun load(saved: String): Game = Game().apply {
            for (token in saved.split(' ').filter { it.isNotBlank() }) {
                val move = position.legalMoves.firstOrNull { it.uci() == token } ?: break
                play(move)
            }
        }

        fun san(p: Position, m: Move): String {
            val after = p.play(m)
            val suffix = if (!after.inCheck) "" else if (after.legalMoves.isEmpty()) "#" else "+"
            if (m.kind == MoveKind.CASTLE) return (if (m.to > m.from) "O-O" else "O-O-O") + suffix
            val kind = abs(p[m.from])
            val capture = if (p[m.to] != 0 || m.kind == MoveKind.EN_PASSANT) "x" else ""
            if (kind == PAWN) {
                val file = if (capture.isNotEmpty()) squareName(m.from).take(1) else ""
                val promo = if (m.promotion != 0) "=" + " PNBRQK"[m.promotion] else ""
                return file + capture + squareName(m.to) + promo + suffix
            }
            val rivals = p.legalMoves.filter { it.to == m.to && it.from != m.from && p[it.from] == p[m.from] }
            val name = squareName(m.from)
            val hint = when {
                rivals.isEmpty() -> ""
                rivals.none { it.from % 8 == m.from % 8 } -> name.take(1)
                rivals.none { it.from / 8 == m.from / 8 } -> name.drop(1)
                else -> name
            }
            return " PNBRQK"[kind] + hint + capture + squareName(m.to) + suffix
        }
    }
}
