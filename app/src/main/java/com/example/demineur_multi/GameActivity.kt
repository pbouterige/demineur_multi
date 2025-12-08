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
import com.google.firebase.firestore.ListenerRegistration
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
    private var listenerRegistration: ListenerRegistration? = null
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
            val loadedGame = FirebaseService.getGame(gameId)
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
        listenerRegistration = FirebaseService.listenToGame(gameId) { updatedGame ->
            if (updatedGame != null) {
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


    private fun ensureSafeFirstClick(
        cells: MutableList<MutableList<Cell>>,
        row: Int,
        col: Int
    ) {
        if (cells.isEmpty() || cells[0].isEmpty()) return

        val rows = cells.size
        val cols = cells[0].size
        val protected = mutableSetOf<Pair<Int, Int>>()

        for (dr in -1..1) {
            for (dc in -1..1) {
                val r = row + dr
                val c = col + dc
                if (r in 0 until rows && c in 0 until cols) {
                    protected.add(Pair(r, c))
                }
            }
        }

        var removedMines = 0
        protected.forEach { (r, c) ->
            val current = cells[r][c]
            if (current.isMine) {
                cells[r][c] = current.copy(isMine = false)
                removedMines++
            } else if (r == row && c == col && current.isMine.not()) {
                cells[r][c] = current.copy(isMine = false)
            }
            if (current.isFlagged) {
                cells[r][c] = cells[r][c].copy(isFlagged = false)
            }
        }

        val candidates = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (!protected.contains(Pair(r, c)) && !cells[r][c].isMine) {
                    candidates.add(Pair(r, c))
                }
            }
        }

        if (removedMines > candidates.size) {
            removedMines = candidates.size
        }

        candidates.shuffle(Random(System.nanoTime()))
        for (i in 0 until removedMines) {
            val (r, c) = candidates[i]
            cells[r][c] = cells[r][c].copy(isMine = true)
        }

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
                        for (i in -1..1) {
                            for (j in -1..1) {
                                if (i == 0 && j == 0) continue
                                val r = row + i
                                val c = col + j
                                if (r in updatedCells.indices && c in updatedCells[0].indices) {
                                    if (!updatedCells[r][c].isRevealed && !updatedCells[r][c].isFlagged) {
                                        GameEngine.revealCell(updatedCells, r, c)
                                        if (updatedCells[r][c].isMine) {
                                            // Perdu
                                            val updatedGame = currentGame.copy(
                                                cells = updatedCells,
                                                status = GameStatus.LOST,
                                                endTime = System.currentTimeMillis()
                                            )
                                            // Optimistic local update: update UI first, then persist
                                            game = updatedGame
                                            withContext(Dispatchers.Main) { updateUI() }
                                            try {
                                                Log.d(TAG, "Updating game to Firestore (lost) id=${updatedGame.id}")
                                                FirebaseService.updateGame(updatedGame)
                                                Log.d(TAG, "Firestore update success (lost) id=${updatedGame.id}")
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
                                    Log.d(TAG, "Updating game to Firestore (won) id=${updatedGame.id}")
                                    FirebaseService.updateGame(updatedGame)
                                    Log.d(TAG, "Firestore update success (won) id=${updatedGame.id}")
                                } catch (e: Exception) {
                                    Log.e(TAG, "Firestore update failed (won)", e)
                                }
                                return@launch
                            }

                            val updatedGame = currentGame.copy(cells = updatedCells)
                            game = updatedGame
                            withContext(Dispatchers.Main) { updateUI() }
                            try {
                                Log.d(TAG, "Updating game to Firestore (cells) id=${updatedGame.id}")
                                FirebaseService.updateGame(updatedGame)
                                Log.d(TAG, "Firestore update success (cells) id=${updatedGame.id}")
                            } catch (e: Exception) {
                                Log.e(TAG, "Firestore update failed (cells)", e)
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

                    GameEngine.revealCell(updatedCells, row, col)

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
                            Log.d(TAG, "Updating game to Firestore (mine hit) id=${updatedGame.id}")
                            FirebaseService.updateGame(updatedGame)
                            Log.d(TAG, "Firestore update success (mine hit) id=${updatedGame.id}")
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
                            Log.d(TAG, "Updating game to Firestore (won after reveal) id=${updatedGame.id}")
                            FirebaseService.updateGame(updatedGame)
                            Log.d(TAG, "Firestore update success (won after reveal) id=${updatedGame.id}")
                        } catch (e: Exception) {
                            Log.e(TAG, "Firestore update failed (won after reveal)", e)
                        }
                        return@launch
                    }
                } else {
                    // Mode drapeau : toggle flag
                    if (updatedCells[row][col].isRevealed) return@launch
                    updatedCells[row][col] = updatedCells[row][col].copy(isFlagged = !updatedCells[row][col].isFlagged)
                    // For flag toggles, persist only the single cell to reduce conflicts and latency
                    val toggledCell = updatedCells[row][col]
                    val updatedGamePartial = currentGame.copy(
                        cells = updatedCells,
                        firstSafeClickDone = currentGame.firstSafeClickDone || performedFirstSafety
                    )
                    // Optimistic local update
                    game = updatedGamePartial
                    withContext(Dispatchers.Main) { updateUI() }
                    try {
                        Log.d(TAG, "Updating single cell to Firestore (flag toggle) id=${currentGame.id} row=${toggledCell.row} col=${toggledCell.col} isFlagged=${toggledCell.isFlagged}")
                        FirebaseService.updateCell(currentGame.id, toggledCell)
                        Log.d(TAG, "Firestore update success (cell) id=${currentGame.id} row=${toggledCell.row} col=${toggledCell.col}")
                    } catch (e: Exception) {
                        Log.e(TAG, "Firestore update failed (cell)", e)
                    }
                    return@launch
                }

                val updatedGame = currentGame.copy(
                    cells = updatedCells,
                    firstSafeClickDone = currentGame.firstSafeClickDone || performedFirstSafety
                )
                // Optimistic local update for immediate responsiveness
                game = updatedGame
                withContext(Dispatchers.Main) { updateUI() }
                try {
                    Log.d(TAG, "Updating game to Firestore (final) id=${updatedGame.id}")
                    FirebaseService.updateGame(updatedGame)
                    Log.d(TAG, "Firestore update success (final) id=${updatedGame.id}")
                } catch (e: Exception) {
                    Log.e(TAG, "Firestore update failed (final)", e)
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

                FirebaseService.updateGame(updatedGame)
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
                    FirebaseService.updateGame(resetGame)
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
