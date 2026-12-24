package com.chess3d.engine

import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EngineTest {
    private fun perft(p: Position, depth: Int): Long =
        if (depth == 1) p.legalMoves.size.toLong() else p.legalMoves.sumOf { perft(p.play(it), depth - 1) }

    private fun game(vararg uci: String) = Game().apply {
        for (u in uci) assertTrue(play(position.legalMoves.first { it.uci() == u }), u)
    }

    // Published move counts: they cover castling, en passant, promotion, pins and checks.
    @Test fun perftStart() = assertEquals(197281, perft(Position.START, 4))
    @Test fun perftKiwipete() = assertEquals(97862, perft(Position.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"), 3))
    @Test fun perftEndgame() = assertEquals(43238, perft(Position.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 4))
    @Test fun perftPromotions() = assertEquals(9467, perft(Position.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"), 3))
    @Test fun perftMixed() = assertEquals(62379, perft(Position.fromFen("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"), 3))

    @Test fun foolsMate() {
        val g = game("f2f3", "e7e5", "g2g4", "d8h4")
        assertEquals(Status.CHECKMATE, g.status)
        assertEquals(listOf("f3", "e5", "g4", "Qh4#"), g.sanMoves)
        assertTrue(g.position.legalMoves.isEmpty())
    }

    @Test fun draws() {
        val shuffle = arrayOf("g1f3", "g8f6", "f3g1", "f6g8")
        assertEquals(Status.PLAYING, game(*shuffle).status)
        assertEquals(Status.REPETITION, game(*shuffle, *shuffle).status)
        assertTrue(Position.fromFen("8/8/4k3/8/8/3KB3/8/8 w - - 0 1").insufficientMaterial)
        assertFalse(Position.fromFen("8/8/4k3/8/8/3KP3/8/8 w - - 0 1").insufficientMaterial)
        val stalemate = Position.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")
        assertTrue(stalemate.legalMoves.isEmpty() && !stalemate.inCheck)
    }

    @Test fun undoSaveAndCaptures() {
        val g = game("e2e4", "d7d5", "e4d5", "d8d5")
        assertEquals(listOf(PAWN), g.capturedBy(true))
        assertEquals(g.position.fen(), Game.load(g.save()).position.fen())
        g.undo(); g.undo(); g.undo(); g.undo()
        assertEquals(Position.START.fen(), g.position.fen())
        assertFalse(g.undo())
    }

    @Test fun san() {
        val p = Position.fromFen("4k3/8/8/8/8/8/4K3/R6R w - - 0 1")
        assertEquals("Rad1", Game.san(p, p.legalMoves.first { it.uci() == "a1d1" }))
        val c = Position.fromFen("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        assertEquals("O-O", Game.san(c, c.legalMoves.first { it.kind == MoveKind.CASTLE }))
    }

    @Test fun aiFindsMateAndMaterial() {
        val mate = Position.fromFen("6k1/5ppp/8/8/8/8/8/R3K3 w Q - 0 1")
        assertEquals("a1a8", Ai(Level.HARD, Random(1)).choose(mate)?.uci())
        val hanging = Position.fromFen("4k3/8/8/3q4/8/2N5/8/4K3 w - - 0 1")
        assertEquals("c3d5", Ai(Level.MEDIUM, Random(1)).choose(hanging)?.uci())
    }

    @Test fun aiPlaysLegalGames() {
        for (seed in 1..3) {
            val g = Game()
            val ai = Ai(Level.EASY, Random(seed))
            while (g.status == Status.PLAYING && g.moves.size < 200) assertTrue(g.play(ai.choose(g.position, g.pastKeys)!!))
        }
    }

    @Test fun aiRespectsTime() {
        val start = System.nanoTime()
        Ai(Level.HARD).choose(Position.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3500)
    }

    @Test fun modelLoads() {
        val m = ChessModel.parse(File("../../assets/chess_board.glb").readBytes())
        assertEquals(12, m.pieces.size)
        assertEquals(4, m.board.size)
        assertEquals(4, m.images.size)
        for (mesh in m.pieces.values) {
            val y = mesh.vertices.indices.filter { it % 8 == 1 }.map { mesh.vertices[it] }
            val x = mesh.vertices.indices.filter { it % 8 == 0 }.map { mesh.vertices[it] }
            assertTrue(abs(y.min()) < 0.001f && y.max() in 1f..2.2f)
            assertTrue(abs(x.min() + x.max()) < 0.001f && x.max() < 0.5f)
        }
        val top = m.board.maxOf { b -> b.vertices.indices.filter { it % 8 == 1 }.maxOf { b.vertices[it] } }
        assertTrue(abs(top) < 0.01f, "board top $top")
    }

    @Test fun pickingFindsEverySquare() {
        val empty = Position.fromFen("8/8/8/8/8/8/8/8 w - - 0 1")
        for (yaw in listOf(0f, 0.7f, 3.14159f)) for (aspect in listOf(0.5f, 0.8f, 1.6f)) {
            val cam = OrbitCamera(yaw = yaw, aspect = aspect)
            val m = cam.viewProjection()
            fun project(sq: Int, y: Float): Pair<Float, Float> {
                val x = ChessModel.squareX(sq); val z = ChessModel.squareZ(sq)
                fun row(i: Int) = m[i] * x + m[4 + i] * y + m[8 + i] * z + m[12 + i]
                return row(0) / row(3) to row(1) / row(3)
            }
            for (sq in 0..63) {
                val (nx, ny) = project(sq, 0f)
                assertTrue(abs(nx) < 1 && abs(ny) < 1, "square off screen")
                assertEquals(listOf(sq), cam.pick(nx, ny, empty))
                val kind = abs(Position.START[sq])
                if (kind == 0) { assertEquals(sq, cam.pick(nx, ny, Position.START).last()); continue }
                // Aim at the top of the piece: its base can be hidden behind the one in front.
                val (tx, ty) = project(sq, floatArrayOf(0f, 1.11f, 1.39f, 1.57f, 1.28f, 1.8f, 2.09f)[kind] * 0.92f)
                assertTrue(abs(tx) < 1 && abs(ty) < 1, "piece off screen")
                assertEquals(sq, cam.pick(tx, ty, Position.START).first())
            }
        }
        // White's view: a1 is bottom left.
        val m = OrbitCamera().viewProjection()
        assertTrue(m[8] * ChessModel.squareZ(56) < 0 && m[1] * ChessModel.squareX(56) + m[9] * ChessModel.squareZ(56) < 0)
    }
}
