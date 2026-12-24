package com.chess3d.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.chess3d.engine.Level
import com.chess3d.engine.Status
import com.chess3d.engine.squareName
import kotlin.math.abs

private val Background = Color(0xFF101A19)
private val Panel = Color(0xFF1B2926)
private val Cream = Color(0xFFF6F1E8)
private val Muted = Color(0xFF9DA99F)
private val Gold = Color(0xFFD5B77B)

// U+FE0E asks for the text glyph; some phones otherwise draw the pawn as an emoji.
private fun glyph(piece: Int) = " ♟♞♝♜♛♚"[abs(piece)] + "\uFE0E"
private val pieceNames = listOf("empty", "pawn", "knight", "bishop", "rook", "queen", "king")

class MainActivity : ComponentActivity() {
    private val model: GameViewModel by viewModels()
    private var boardView: Board3DView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            MaterialTheme(darkColorScheme(primary = Gold, background = Background, surface = Panel, onSurface = Cream)) {
                Surface(Modifier.fillMaxSize(), color = Background) {
                    ChessScreen(model) { boardView = it }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        boardView?.onResume()
    }

    override fun onPause() {
        boardView?.onPause()
        super.onPause()
    }
}

private fun statusText(ui: UiState): String {
    val side = if (ui.position.whiteToMove) "White" else "Black"
    val other = if (ui.position.whiteToMove) "Black" else "White"
    return when (ui.status) {
        Status.CHECKMATE -> "Checkmate · $other wins"
        Status.STALEMATE -> "Draw · stalemate"
        Status.FIFTY_MOVES -> "Draw · fifty-move rule"
        Status.REPETITION -> "Draw · threefold repetition"
        Status.INSUFFICIENT_MATERIAL -> "Draw · insufficient material"
        Status.PLAYING -> when {
            ui.thinking -> "Computer is thinking…"
            ui.position.inCheck -> "$side to move · check!"
            else -> "$side to move"
        }
    }
}

@Composable
private fun ChessScreen(model: GameViewModel, onBoardView: (Board3DView?) -> Unit) {
    val ui = model.ui
    var show3d by rememberSaveable { mutableStateOf(true) }
    var choosing by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(statusText(ui), color = if (ui.status == Status.PLAYING) Cream else Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Captures(ui, white = ui.flipped)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (show3d) AndroidView(
                factory = { context -> Board3DView(context, model::tap).also(onBoardView) },
                modifier = Modifier.fillMaxSize().semantics { contentDescription = "3D chess board. Use the 2D view for a screen reader." },
                onRelease = { onBoardView(null) },
                update = { it.show(ui) },
            ) else Board2D(ui) { model.tap(listOf(it)) }
        }
        Captures(ui, white = !ui.flipped)
        MoveList(ui.moves)
        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { choosing = true }) { Text("New") }
            TextButton(onClick = model::undo, enabled = ui.moves.isNotEmpty()) { Text("Undo") }
            TextButton(onClick = model::flip) { Text("Flip") }
            TextButton(onClick = { show3d = !show3d }) { Text(if (show3d) "2D" else "3D") }
        }
    }

    if (choosing) NewGameDialog(ui.setup, onDismiss = { choosing = false }) { choosing = false; model.newGame(it) }
    if (ui.promotion.isNotEmpty()) AlertDialog(
        onDismissRequest = { model.promote(null) },
        confirmButton = {},
        title = { Text("Promote pawn to") },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (move in ui.promotion) Text(
                    glyph(move.promotion), fontSize = 44.sp, color = Cream,
                    modifier = Modifier.clickable { model.promote(move) }.padding(6.dp).semantics { contentDescription = pieceNames[move.promotion] },
                )
            }
        },
    )
}

@Composable
private fun Captures(ui: UiState, white: Boolean) {
    val values = intArrayOf(0, 1, 3, 3, 5, 9, 0)
    val mine = if (white) ui.whiteCaptures else ui.blackCaptures
    val lead = mine.sumOf { values[it] } - (if (white) ui.blackCaptures else ui.whiteCaptures).sumOf { values[it] }
    val player = when (ui.setup.human) { null -> ""; white -> " · You"; else -> " · Computer (${ui.setup.level.name.lowercase()})" }
    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((if (white) "White" else "Black") + player, color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(mine.joinToString("") { glyph(it) }, color = Cream, fontSize = 15.sp)
        if (lead > 0) Text(" +$lead", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MoveList(moves: List<String>) {
    val list = rememberLazyListState()
    LaunchedEffect(moves.size) { if (moves.isNotEmpty()) list.animateScrollToItem(moves.size - 1) }
    LazyRow(Modifier.fillMaxWidth().heightIn(min = 22.dp), state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(moves) { i, san ->
            Text(if (i % 2 == 0) "${i / 2 + 1}. $san" else san, color = if (i == moves.lastIndex) Gold else Muted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun NewGameDialog(current: Setup, onDismiss: () -> Unit, onStart: (Setup) -> Unit) {
    var setup by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New game") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, human) in listOf("White" to true, "Black" to false, "2 players" to null))
                        FilterChip(setup.human == human, { setup = setup.copy(human = human) }, { Text(label) })
                }
                if (setup.human != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (level in Level.entries)
                        FilterChip(setup.level == level, { setup = setup.copy(level = level) }, { Text(level.name.lowercase().replaceFirstChar { it.uppercase() }) })
                }
                Text(
                    "3D model: “Chess Board” by Anthony Yanez (sketchfab.com/paulyanez), CC BY 4.0, adapted",
                    color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onStart(setup) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Board2D(ui: UiState, onTap: (Int) -> Unit) {
    Column(Modifier.aspectRatio(1f)) {
        for (r in 0..7) Row(Modifier.weight(1f)) {
            for (c in 0..7) {
                val sq = if (ui.flipped) 63 - (r * 8 + c) else r * 8 + c
                val piece = ui.position[sq]
                val target = ui.targets.any { it.to == sq }
                val inCheck = ui.position.inCheck && sq == ui.position.kingSquare(ui.position.whiteToMove)
                val color = when {
                    inCheck -> Color(0xFFBD6558)
                    sq == ui.selected -> Color(0xFFB6A64E)
                    sq == ui.lastMove?.from || sq == ui.lastMove?.to -> Color(0xFFC4B66C)
                    (sq / 8 + sq % 8) % 2 == 0 -> Color(0xFFE7DDC8)
                    else -> Color(0xFF789071)
                }
                val name = if (piece == 0) "empty" else (if (piece > 0) "white " else "black ") + pieceNames[abs(piece)]
                Box(
                    Modifier.weight(1f).aspectRatio(1f).background(color).clickable { onTap(sq) }
                        .semantics { contentDescription = "${squareName(sq)}, $name" + if (target) ", legal move" else "" },
                    contentAlignment = Alignment.Center,
                ) {
                    if (piece != 0) Text(glyph(piece), fontSize = 32.sp, color = if (piece > 0) Color(0xFFFFFAF0) else Color(0xFF1D2622))
                    if (target && piece == 0) Box(Modifier.size(12.dp).background(Color(0x661E2F24), CircleShape))
                    if (target && piece != 0) Box(Modifier.fillMaxSize().border(3.dp, Color(0x99233126), CircleShape))
                }
            }
        }
    }
}
