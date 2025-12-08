package com.example.demineur_multi

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.demineur_multi.databinding.ActivityGameBinding
import com.example.demineur_multi.model.Cell
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.GameStatus
import com.example.demineur_multi.Registration
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

class GameActivity : AppCompatActivity() {
    private lateinit var binding: ActivityGameBinding
    private var gameId: String = ""
    private var playerId: String = ""
    private var playerName: String = ""
    private var game: Game? = null
    private var listenerRegistration: Registration? = null
    private var timerHandler: Handler? = null
    private var timerRunnable: Runnable? = null
    private var startTime: Long = 0
    private var isFlagMode = false // false = mode bombe, true = mode drapeau

    companion object {
        private const val TAG = "GameActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        gameId = intent.getStringExtra("GAME_ID") ?: ""
        playerId = intent.getStringExtra("PLAYER_ID") ?: ""
        playerName = intent.getStringExtra("PLAYER_NAME") ?: ""

        if (gameId.isEmpty()) {
            Toast.makeText(this, "Erreur: ID de partie manquant", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.btnFace.setOnClickListener {
            resetGame()
        }

        binding.btnMode.setOnClickListener {
            isFlagMode = !isFlagMode
            updateModeButton()
        }

        binding.minesweeperView.onCellInteraction = { row, col, isLongPress ->
            onCellClick(row, col, isLongPress)
        }
        
        // Mode bombe par défaut
        isFlagMode = false
        updateModeButton()

        binding.btnStart.setOnClickListener {
            startGameWithButton()
        }

        loadGame()
        startGameListener()
    }

    private fun updateModeButton() {
        // isFlagMode = false = mode bombe, true = mode drapeau
        binding.btnMode.text = if (isFlagMode) "🚩" else "💣"
    }

    private fun loadGame() {
        CoroutineScope(Dispatchers.IO).launch {
            val loadedGame = MultiplayerService.getGame(gameId)
            withContext(Dispatchers.Main) {
                if (loadedGame != null) {
                    game = loadedGame
                    updateUI()
                    if (loadedGame.status == GameStatus.PLAYING && loadedGame.startTime != null) {
                        startTimer(loadedGame.startTime!!)
                    }
                } else {
                    Toast.makeText(this@GameActivity, "Partie introuvable", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }
    }

    private fun startGameListener() {
        listenerRegistration = MultiplayerService.listenToGame(gameId) { updatedGame ->
            if (updatedGame != null) {
                val previous = game
                // Quick diagnostics: compare previous and incoming to count differing cells
                val diffCount = try {
                    if (previous == null) {
                        -1
                    } else {
                        var diffs = 0
                        val rows = maxOf(previous.rows, updatedGame.rows)
                        val cols = maxOf(previous.cols, updatedGame.cols)
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                val prevCell = previous.cells.getOrNull(r)?.getOrNull(c)
                                val newCell = updatedGame.cells.getOrNull(r)?.getOrNull(c)
                                if (prevCell == null || newCell == null) {
                                    if (prevCell != newCell) diffs++
                                } else if (prevCell.isRevealed != newCell.isRevealed || prevCell.isFlagged != newCell.isFlagged || prevCell.adjacentMines != newCell.adjacentMines || prevCell.isMine != newCell.isMine) {
                                    diffs++
                                }
                            }
                        }
                        diffs
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error computing diff", e)
                    -2
                }

                Log.d(TAG, "Incoming server update: gameId=${updatedGame.id} status=${updatedGame.status} players=${updatedGame.players.size} diffCount=${diffCount}")

                // Only apply the update if something meaningful changed.
                // If diffCount is 0 (or close to it for small floating-point variations), skip redundant update.
                if (diffCount == 0) {
                    Log.d(TAG, "Skipping redundant update: no cell changes detected")
                    return@listenToGame
                }

                val wasPlaying = game?.status == GameStatus.PLAYING
                game = updatedGame
                updateUI()

                if (updatedGame.status == GameStatus.PLAYING && updatedGame.startTime != null) {
                    if (!wasPlaying) {
                        startTimer(updatedGame.startTime!!)
                    }
                } else {
                    stopTimer()
                }

                if (updatedGame.status == GameStatus.WON || updatedGame.status == GameStatus.LOST) {
                    showGameOverDialog(updatedGame.status == GameStatus.WON)
                }
            }
        }
    }

    private fun updateUI() {
        val currentGame = game ?: return

        // Mettre à jour les joueurs
        val playersText = "Joueurs: ${currentGame.players.joinToString(", ") { it.name }}"
        binding.tvPlayers.text = playersText

        // Mettre à jour le compteur de bombes
        val flagsCount = GameEngine.countFlags(currentGame.cells)
        val remainingMines = currentGame.totalMines - flagsCount
        binding.tvMineCount.text = String.format("%03d", remainingMines.coerceAtLeast(0))

        // Mettre à jour le visage
        when (currentGame.status) {
            GameStatus.WON -> binding.btnFace.text = "😎"
            GameStatus.LOST -> binding.btnFace.text = "😵"
            else -> binding.btnFace.text = "😊"
        }

        // Mettre à jour le statut et le bouton commencer
        when (currentGame.status) {
            GameStatus.WAITING -> {
                binding.tvStatus.text = "En attente de joueurs..."
                binding.tvStatus.visibility = View.VISIBLE
                binding.btnStart.visibility = if (currentGame.players.isNotEmpty()) View.VISIBLE else View.GONE
            }
            GameStatus.PLAYING -> {
                binding.tvStatus.visibility = View.GONE
                binding.btnStart.visibility = View.GONE
            }
            GameStatus.WON -> {
                binding.tvStatus.text = "Vous avez gagné !"
                binding.tvStatus.visibility = View.VISIBLE
                binding.btnStart.visibility = View.GONE
            }
            GameStatus.LOST -> {
                binding.tvStatus.text = "Vous avez perdu !"
                binding.tvStatus.visibility = View.VISIBLE
                binding.btnStart.visibility = View.GONE
            }
        }

        // Mettre à jour la grille custom
        binding.minesweeperView.setGameState(currentGame)
    }


    private fun ensureSafeFirstClick(cells: MutableList<MutableList<Cell>>, row: Int, col: Int) {
        val rows = cells.size
        if (rows == 0) return
        val cols = cells[0].size

        // Collect protected coordinates (3x3 around the first click)
        val protected = mutableSetOf<Pair<Int, Int>>()
        val rStart = (row - 1).coerceAtLeast(0)
        val rEnd = (row + 1).coerceAtMost(rows - 1)
        val cStart = (col - 1).coerceAtLeast(0)
        val cEnd = (col + 1).coerceAtMost(cols - 1)
        for (r in rStart..rEnd) {
            for (c in cStart..cEnd) {
                protected.add(Pair(r, c))
            }
        }

        // Remove mines from protected area and remember how many we removed
        var removedMines = 0
        for ((r, c) in protected) {
            val cur = cells[r][c]
            if (cur.isMine) {
                cells[r][c] = cur.copy(isMine = false, isFlagged = false)
                removedMines++
            }
        }
        if (removedMines == 0) return

        // Find candidate cells to place the removed mines (not protected and not already a mine)
        val candidates = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val p = Pair(r, c)
                if (!protected.contains(p) && !cells[r][c].isMine) candidates.add(p)
            }
        }
        if (candidates.isEmpty()) return

        candidates.shuffle(Random(System.nanoTime()))
        val toPlace = removedMines.coerceAtMost(candidates.size)
        for (i in 0 until toPlace) {
            val (r, c) = candidates[i]
            cells[r][c] = cells[r][c].copy(isMine = true)
        }

        // Recompute adjacent mine counts
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val adjacent = GameEngine.calculateAdjacentMines(cells, r, c)
                cells[r][c] = cells[r][c].copy(adjacentMines = adjacent)
            }
        }
    }

    private fun onCellClick(row: Int, col: Int, isLongClick: Boolean) {
        val currentGame = game ?: return

        Log.d(TAG, "onCellClick: row=$row col=$col isLongClick=$isLongClick isFlagMode=$isFlagMode")

        if (currentGame.status != GameStatus.PLAYING) return

        CoroutineScope(Dispatchers.IO).launch {
                try {
                    Log.d(TAG, "Processing click on background thread: row=$row col=$col")
                val updatedCells = currentGame.cells.map { row ->
                    row.map { it.copy() }.toMutableList()
                }.toMutableList()
                
                // Si on clique sur une case révélée avec le bon nombre de drapeaux, révéler les autres (dans tous les modes)
                if (updatedCells[row][col].isRevealed && updatedCells[row][col].adjacentMines > 0) {
                    val flagsAround = countFlagsAround(updatedCells, row, col)
                    if (flagsAround == updatedCells[row][col].adjacentMines) {
                        // Révéler toutes les cases non révélées et non flaggées autour
                        val revealedPositions = mutableListOf<Pair<Int, Int>>()
                        for (i in -1..1) {
                            for (j in -1..1) {
                                if (i == 0 && j == 0) continue
                                val r = row + i
                                val c = col + j
                                if (r in updatedCells.indices && c in updatedCells[0].indices) {
                                    if (!updatedCells[r][c].isRevealed && !updatedCells[r][c].isFlagged) {
                                        val newly = GameEngine.revealCell(updatedCells, r, c)
                                        revealedPositions.addAll(newly)
                                        if (updatedCells[r][c].isMine) {
                                            // Perdu -> send full game
                                            val updatedGame = currentGame.copy(
                                                cells = updatedCells,
                                                status = GameStatus.LOST,
                                                endTime = System.currentTimeMillis()
                                            )
                                            // Optimistic local update: update UI first, then persist
                                            game = updatedGame
                                            withContext(Dispatchers.Main) { updateUI() }
                                            try {
                                                Log.d(TAG, "Updating game to server (lost) id=${updatedGame.id}")
                                                MultiplayerService.updateGame(updatedGame)
                                                Log.d(TAG, "Server update success (lost) id=${updatedGame.id}")
                                            } catch (e: Exception) {
                                                Log.e(TAG, "Firestore update failed (lost)", e)
                                            }
                                            return@launch
                                        }
                                    }
                                }
                            }
                        }

                        // Vérifier la victoire après révélation
                        if (GameEngine.checkWin(updatedCells.map { it.toList() }, currentGame.totalMines)) {
                            val updatedGame = currentGame.copy(
                                cells = updatedCells,
                                status = GameStatus.WON,
                                endTime = System.currentTimeMillis()
                            )
                            // Optimistic local update
                            game = updatedGame
                            withContext(Dispatchers.Main) { updateUI() }
                            try {
                                Log.d(TAG, "Updating game to server (won) id=${updatedGame.id}")
                                MultiplayerService.updateGame(updatedGame)
                                Log.d(TAG, "Server update success (won) id=${updatedGame.id}")
                            } catch (e: Exception) {
                                Log.e(TAG, "Firestore update failed (won)", e)
                            }
                            return@launch
                        }

                        // Send only changed cells to server to avoid clobbering other clients' changes
                        if (revealedPositions.isNotEmpty()) {
                            val distinct = revealedPositions.distinct()
                            val updatedGamePartial = currentGame.copy(cells = updatedCells)
                            game = updatedGamePartial
                            withContext(Dispatchers.Main) { updateUI() }
                                    try {
                                        Log.d(TAG, "Updating ${distinct.size} revealed cells to server id=${currentGame.id}")
                                        val cellList = distinct.map { (rr, rc) -> updatedCells[rr][rc] }
                                        MultiplayerService.updateCells(currentGame.id, cellList)
                                        Log.d(TAG, "Server update success (cells) id=${currentGame.id}")
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Cell updates failed (auto-reveal)", e)
                                    }
                        }
                        return@launch
                    } else {
                        // Pas le bon nombre de drapeaux, ne rien faire
                        return@launch
                    }
                }
                
                var performedFirstSafety = false
                val isRevealAction = isLongClick || !isFlagMode

                if (isRevealAction) {
                    if (!currentGame.firstSafeClickDone) {
                        ensureSafeFirstClick(updatedCells, row, col)
                        performedFirstSafety = true
                    }
                    if (updatedCells[row][col].isFlagged || updatedCells[row][col].isRevealed) return@launch

                    val revealedPositions = GameEngine.revealCell(updatedCells, row, col)

                    if (updatedCells[row][col].isMine) {
                        // Perdu
                        val updatedGame = currentGame.copy(
                            cells = updatedCells,
                            status = GameStatus.LOST,
                            endTime = System.currentTimeMillis(),
                            firstSafeClickDone = currentGame.firstSafeClickDone || performedFirstSafety
                        )
                        // Optimistic local update
                        game = updatedGame
                        withContext(Dispatchers.Main) { updateUI() }
                        try {
                            Log.d(TAG, "Updating game to server (mine hit) id=${updatedGame.id}")
                                MultiplayerService.updateGame(updatedGame)
                                Log.d(TAG, "Server update success (mine hit) id=${updatedGame.id}")
                        } catch (e: Exception) {
                            Log.e(TAG, "Firestore update failed (mine hit)", e)
                        }
                        return@launch
                    }
                    // Vérifier la victoire
                    if (GameEngine.checkWin(updatedCells.map { it.toList() }, currentGame.totalMines)) {
                        val updatedGame = currentGame.copy(
                            cells = updatedCells,
                            status = GameStatus.WON,
                            endTime = System.currentTimeMillis(),
                            firstSafeClickDone = currentGame.firstSafeClickDone || performedFirstSafety
                        )
                        // Optimistic local update
                        game = updatedGame
                        withContext(Dispatchers.Main) { updateUI() }
                        try {
                            Log.d(TAG, "Updating game to server (won after reveal) id=${updatedGame.id}")
                            MultiplayerService.updateGame(updatedGame)
                            Log.d(TAG, "Server update success (won after reveal) id=${updatedGame.id}")
                        } catch (e: Exception) {
                            Log.e(TAG, "Firestore update failed (won after reveal)", e)
                        }
                        return@launch
                    }

                    // Send only revealed cells to server to avoid overwriting other clients
                    if (revealedPositions.isNotEmpty()) {
                        val distinct = revealedPositions.distinct()
                        // Filter to only cells that actually differ from the original game state
                        val changedCells = distinct.filter { (rr, rc) ->
                            val prevCell = currentGame.cells.getOrNull(rr)?.getOrNull(rc)
                            val newCell = updatedCells[rr][rc]
                            prevCell == null || prevCell.isRevealed != newCell.isRevealed || prevCell.isFlagged != newCell.isFlagged || prevCell.adjacentMines != newCell.adjacentMines || prevCell.isMine != newCell.isMine
                        }
                        Log.d(TAG, "Updating ${changedCells.size} actually-changed cells (of ${distinct.size} distinct positions) to server id=${currentGame.id}")
                        if (changedCells.isNotEmpty()) {
                            val updatedGamePartial = currentGame.copy(cells = updatedCells, firstSafeClickDone = currentGame.firstSafeClickDone || performedFirstSafety)
                            game = updatedGamePartial
                            withContext(Dispatchers.Main) { updateUI() }
                            try {
                                val cellList = changedCells.map { (rr, rc) -> updatedCells[rr][rc] }
                                MultiplayerService.updateCells(currentGame.id, cellList)
                                Log.d(TAG, "Server update success (cells) id=${currentGame.id}")
                            } catch (e: Exception) {
                                Log.e(TAG, "Cell updates failed (reveal)", e)
                            }
                        }
                        return@launch
                    }
                    // Mode drapeau : toggle flag
                    if (updatedCells[row][col].isRevealed) return@launch
                    updatedCells[row][col] = updatedCells[row][col].copy(isFlagged = !updatedCells[row][col].isFlagged)
                    // For flag toggles, persist only the single cell to reduce conflicts and latency
                    val toggledCell = updatedCells[row][col]
                        Log.d(TAG, "Toggling flag row=${toggledCell.row} col=${toggledCell.col} -> isFlagged=${toggledCell.isFlagged}")
                    val updatedGamePartial = currentGame.copy(
                        cells = updatedCells,
                        firstSafeClickDone = currentGame.firstSafeClickDone || performedFirstSafety
                    )
                    // Optimistic local update
                    game = updatedGamePartial
                    withContext(Dispatchers.Main) { updateUI() }
                    try {
                        Log.d(TAG, "Updating single cell to server (flag toggle) id=${currentGame.id} row=${toggledCell.row} col=${toggledCell.col} isFlagged=${toggledCell.isFlagged}")
                        MultiplayerService.updateCell(currentGame.id, toggledCell)
                        Log.d(TAG, "Server update success (cell) id=${currentGame.id} row=${toggledCell.row} col=${toggledCell.col}")
                    } catch (e: Exception) {
                        Log.e(TAG, "Firestore update failed (cell)", e)
                    }
                }
                } catch (e: Exception) {
                    Log.e(TAG, "Error in onCellClick processing", e)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@GameActivity, "Erreur: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
        }
    }

    private fun countFlagsAround(cells: MutableList<MutableList<Cell>>, row: Int, col: Int): Int {
        var count = 0
        for (i in -1..1) {
            for (j in -1..1) {
                if (i == 0 && j == 0) continue
                val r = row + i
                val c = col + j
                if (r in cells.indices && c in cells[0].indices) {
                    if (cells[r][c].isFlagged) count++
                }
            }
        }
        return count
    }

    private fun startGameWithButton() {
        val currentGame = game ?: return
        
        // Générer les mines au hasard (première case sera toujours sûre)
        val firstRow = currentGame.rows / 2
        val firstCol = currentGame.cols / 2

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val mines = GameEngine.generateMines(
                    currentGame.rows,
                    currentGame.cols,
                    currentGame.totalMines,
                    firstRow,
                    firstCol
                )

                val cells = List(currentGame.rows) { row ->
                    List(currentGame.cols) { col ->
                        Cell(row, col, isMine = mines.contains(Pair(row, col)))
                    }
                }

                // Calculer les mines adjacentes
                for (row in 0 until currentGame.rows) {
                    for (col in 0 until currentGame.cols) {
                        cells[row][col].adjacentMines = GameEngine.calculateAdjacentMines(cells, row, col)
                    }
                }

                val startTime = System.currentTimeMillis()
                GameEngine.revealCell(cells.map { it.toMutableList() }.toMutableList(), firstRow, firstCol)

                val updatedGame = currentGame.copy(
                    cells = cells,
                    status = GameStatus.PLAYING,
                    startTime = startTime,
                    firstSafeClickDone = false
                )

                                MultiplayerService.updateGame(updatedGame)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@GameActivity, "Erreur: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun resetGame() {
        val currentGame = game ?: return
        
        AlertDialog.Builder(this)
            .setTitle("Nouvelle partie")
            .setMessage("Voulez-vous recommencer cette partie ?")
            .setPositiveButton("Oui") { _, _ ->
                // Garder les mêmes joueurs et réinitialiser complètement
                val resetGame = currentGame.copy(
                    cells = emptyList(),
                    status = GameStatus.WAITING,
                    startTime = null,
                    endTime = null,
                    lastActivity = System.currentTimeMillis(),
                    firstSafeClickDone = false
                )
                stopTimer()
                binding.minesweeperView.setGameState(resetGame)
                CoroutineScope(Dispatchers.IO).launch {
                        MultiplayerService.updateGame(resetGame)
                }
            }
            .setNegativeButton("Non", null)
            .show()
    }

    private fun startTimer(startTimeMs: Long) {
        stopTimer()
        startTime = startTimeMs
        timerHandler = Handler(Looper.getMainLooper())
        timerRunnable = object : Runnable {
            override fun run() {
                val elapsed = (System.currentTimeMillis() - startTime) / 1000
                binding.tvTimer.text = String.format("%03d", elapsed.coerceAtMost(999))
                timerHandler?.postDelayed(this, 1000)
            }
        }
        timerHandler?.post(timerRunnable!!)
    }

    private fun stopTimer() {
        timerRunnable?.let { runnable ->
            timerHandler?.removeCallbacks(runnable)
        }
        timerRunnable = null
        timerHandler = null
    }

    private fun showGameOverDialog(won: Boolean) {
        // Only show a dialog on victory. For a loss, we update the UI but avoid popping
        // a blocking dialog as requested.
        if (won) {
            val message = "Félicitations ! Vous avez gagné !"
            AlertDialog.Builder(this)
                .setTitle("Victoire !")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show()
        } else {
            // For loss, keep the UI updated (handled elsewhere) but do not show a dialog.
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        listenerRegistration?.remove()
        stopTimer()
    }
}
