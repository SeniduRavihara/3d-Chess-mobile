package com.chess3d.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chess3d.engine.Ai
import com.chess3d.engine.Game
import com.chess3d.engine.Level
import com.chess3d.engine.Move
import com.chess3d.engine.Position
import com.chess3d.engine.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [human] is the side played by the person, or null when two people share the phone. */
data class Setup(val human: Boolean? = true, val level: Level = Level.MEDIUM)

data class UiState(
    val position: Position,
    val status: Status,
    val lastMove: Move?,
    val moves: List<String>,
    val whiteCaptures: List<Int>,
    val blackCaptures: List<Int>,
    val setup: Setup,
    val flipped: Boolean,
    val selected: Int = -1,
    val targets: List<Move> = emptyList(),
    val promotion: List<Move> = emptyList(),
    val thinking: Boolean = false,
    /** Set only when a move was just played, so undo and new game do not animate. */
    val animate: Move? = null,
) {
    val humanTurn get() = status == Status.PLAYING && (setup.human == null || setup.human == position.whiteToMove)
}

class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("game", Context.MODE_PRIVATE)
    private var game = Game.load(prefs.getString("moves", "").orEmpty())
    private var aiJob: Job? = null

    var ui by mutableStateOf(snapshot(loadSetup(), prefs.getBoolean("flipped", false), null))
        private set

    init { askComputer() }

    private fun loadSetup() = Setup(
        when (prefs.getString("human", "white")) { "white" -> true; "black" -> false; else -> null },
        Level.entries.firstOrNull { it.name == prefs.getString("level", null) } ?: Level.MEDIUM,
    )

    private fun snapshot(setup: Setup, flipped: Boolean, animate: Move?) = UiState(
        game.position, game.status, game.lastMove, game.sanMoves.toList(), game.capturedBy(true), game.capturedBy(false), setup, flipped, animate = animate,
    )

    private fun refresh(animate: Move? = null, setup: Setup = ui.setup, flipped: Boolean = ui.flipped) {
        ui = snapshot(setup, flipped, animate)
        prefs.edit()
            .putString("moves", game.save())
            .putString("human", when (setup.human) { true -> "white"; false -> "black"; null -> "both" })
            .putString("level", setup.level.name)
            .putBoolean("flipped", flipped)
            .apply()
    }

    /** [squares] are the possible meanings of a tap, best guess first. */
    fun tap(squares: List<Int>) {
        if (!ui.humanTurn || ui.promotion.isNotEmpty()) return
        val hit = squares.firstOrNull { sq -> ui.targets.any { it.to == sq } }
        if (hit != null) {
            val options = ui.targets.filter { it.to == hit }
            if (options.size > 1) ui = ui.copy(promotion = options) else play(options.first())
            return
        }
        val own = squares.firstOrNull { ui.position[it] != 0 && ui.position.isWhite(it) == ui.position.whiteToMove }
        ui = if (own == null || own == ui.selected) ui.copy(selected = -1, targets = emptyList())
        else ui.copy(selected = own, targets = ui.position.legalMoves.filter { it.from == own })
    }

    fun promote(move: Move?) {
        if (move == null) ui = ui.copy(promotion = emptyList()) else play(move)
    }

    private fun play(move: Move) {
        if (!game.play(move)) return
        refresh(animate = move)
        askComputer()
    }

    fun undo() {
        aiJob?.cancel()
        game.undo()
        // Against the computer, go back to the person's own turn.
        val human = ui.setup.human
        if (human != null && game.position.whiteToMove != human) game.undo()
        refresh()
        askComputer()
    }

    fun newGame(setup: Setup) {
        aiJob?.cancel()
        game = Game()
        refresh(setup = setup, flipped = setup.human == false)
        askComputer()
    }

    fun flip() = refreshView(!ui.flipped)

    private fun refreshView(flipped: Boolean) {
        ui = ui.copy(flipped = flipped, animate = null)
        prefs.edit().putBoolean("flipped", flipped).apply()
    }

    private fun askComputer() {
        if (ui.status != Status.PLAYING || ui.humanTurn) return
        ui = ui.copy(thinking = true)
        val position = game.position
        val keys = game.pastKeys
        val level = ui.setup.level
        aiJob = viewModelScope.launch {
            delay(350) // let the previous move finish sliding
            val move = withContext(Dispatchers.Default) { Ai(level, stop = { !isActive }).choose(position, keys) }
            if (move != null) play(move)
        }
    }
}
