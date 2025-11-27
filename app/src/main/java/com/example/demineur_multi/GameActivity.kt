package com.example.demineur_multi

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.demineur_multi.databinding.ActivityGameBinding
import com.example.demineur_multi.model.Cell
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.GameStatus
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private var scaleFactor = 1.0f
    private var scaleGestureDetector: ScaleGestureDetector? = null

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
        
        // Mode bombe par défaut
        isFlagMode = false
        updateModeButton()

        binding.btnStart.setOnClickListener {
            startGameWithButton()
        }

        // Configuration du zoom et du scroll
        var lastTouchX = 0f
        var lastTouchY = 0f
        var isScrolling = false
        
        scaleGestureDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                isScrolling = false
                return true
            }
            
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                isScrolling = false
                scaleFactor *= detector.scaleFactor
                scaleFactor = scaleFactor.coerceIn(0.5f, 3.0f)
                binding.llGameGrid.scaleX = scaleFactor
                binding.llGameGrid.scaleY = scaleFactor
                return true
            }
        })

        val touchListener = View.OnTouchListener { _, event ->
            scaleGestureDetector?.onTouchEvent(event)
            
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                    isScrolling = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (scaleGestureDetector?.isInProgress != true) {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) {
                            isScrolling = true
                            binding.hsvGameGrid.scrollBy((-dx).toInt(), 0)
                            binding.svGameGrid.scrollBy(0, (-dy).toInt())
                            lastTouchX = event.x
                            lastTouchY = event.y
                            true
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        binding.llGameGrid.setOnTouchListener(touchListener)
        binding.svGameGrid.setOnTouchListener(touchListener)
        binding.hsvGameGrid.setOnTouchListener(touchListener)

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

        // Mettre à jour la grille
        updateGrid()
    }

    private fun updateGrid() {
        val currentGame = game ?: return
        
        try {
            binding.llGameGrid.removeAllViews()

            // Si la grille n'est pas encore initialisée, créer une grille vide
            if (currentGame.cells.isEmpty() || currentGame.cells[0].isEmpty()) {
                val cellSize = calculateCellSize(currentGame.cols)
                for (row in 0 until currentGame.rows) {
                    val rowLayout = LinearLayout(this)
                    rowLayout.orientation = LinearLayout.HORIZONTAL
                    rowLayout.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )

                    for (col in 0 until currentGame.cols) {
                        val cell = Cell(row, col)
                        val cellView = createCellView(cell, cellSize)
                        rowLayout.addView(cellView)
                    }

                    binding.llGameGrid.addView(rowLayout)
                }
                return
            }

            val cellSize = calculateCellSize(currentGame.cols)

            for (row in 0 until currentGame.rows) {
                val rowLayout = LinearLayout(this)
                rowLayout.orientation = LinearLayout.HORIZONTAL
                rowLayout.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )

                for (col in 0 until currentGame.cols) {
                    val cell = currentGame.cells[row][col]
                    val cellView = createCellView(cell, cellSize)
                    rowLayout.addView(cellView)
                }

                binding.llGameGrid.addView(rowLayout)
            }
        } catch (e: OutOfMemoryError) {
            Toast.makeText(this, "Grille trop grande pour la mémoire disponible", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Erreur lors de la création de la grille: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun calculateCellSize(cols: Int): Int {
        val screenWidth = resources.displayMetrics.widthPixels
        val padding = 32
        val availableWidth = screenWidth - padding
        // Pour les grandes grilles, réduire la taille des cellules
        val baseSize = if (cols > 30) {
            (availableWidth / cols).coerceAtMost(32)
        } else {
            (availableWidth / cols).coerceAtMost(48)
        }
        return baseSize.coerceAtLeast(20)
    }

    private fun createCellView(cell: Cell, size: Int): TextView {
        val cellView = TextView(this)
        val params = LinearLayout.LayoutParams(size, size)
        params.setMargins(1, 1, 1, 1)
        cellView.layoutParams = params
        cellView.gravity = android.view.Gravity.CENTER
        val textSize = if (size < 30) {
            (size * 0.35f).coerceAtMost(10f)
        } else {
            (size * 0.4f).coerceAtMost(14f)
        }
        // Toujours définir la même taille de texte de base
        cellView.textSize = textSize
        cellView.setTypeface(null, android.graphics.Typeface.BOLD)
        // Empêcher le changement de taille
        cellView.minHeight = size
        cellView.minWidth = size
        cellView.maxHeight = size
        cellView.maxWidth = size

        if (cell.isRevealed) {
            cellView.background = getDrawable(com.example.demineur_multi.R.drawable.cell_revealed)
            if (cell.isMine) {
                cellView.text = "💣"
            } else if (cell.adjacentMines > 0) {
                cellView.text = cell.adjacentMines.toString()
                cellView.setTextColor(getNumberColor(cell.adjacentMines))
            } else {
                cellView.text = ""
            }
        } else {
            cellView.background = getDrawable(com.example.demineur_multi.R.drawable.cell_background)
            if (cell.isFlagged) {
                // Utiliser un texte plus petit pour le drapeau mais garder la même taille de case
                val flagTextSize = (size * 0.5f).coerceAtMost(16f)
                cellView.textSize = flagTextSize
                cellView.text = "🚩"
            } else {
                cellView.text = ""
            }
        }

        cellView.setOnClickListener {
            onCellClick(cell.row, cell.col, false)
        }

        cellView.setOnLongClickListener {
            onCellClick(cell.row, cell.col, true)
            true
        }

        return cellView
    }

    private fun getNumberColor(number: Int): Int {
        return when (number) {
            1 -> resources.getColor(com.example.demineur_multi.R.color.text_blue, null)
            2 -> resources.getColor(com.example.demineur_multi.R.color.text_green, null)
            3 -> resources.getColor(com.example.demineur_multi.R.color.text_red, null)
            4 -> resources.getColor(com.example.demineur_multi.R.color.text_dark_blue, null)
            5 -> resources.getColor(com.example.demineur_multi.R.color.text_brown, null)
            6 -> resources.getColor(com.example.demineur_multi.R.color.text_cyan, null)
            7 -> resources.getColor(com.example.demineur_multi.R.color.text_black, null)
            8 -> resources.getColor(com.example.demineur_multi.R.color.text_purple, null)
            else -> resources.getColor(com.example.demineur_multi.R.color.text_black, null)
        }
    }

    private fun onCellClick(row: Int, col: Int, isLongClick: Boolean) {
        val currentGame = game ?: return

        if (currentGame.status != GameStatus.PLAYING) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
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
                                            FirebaseService.updateGame(updatedGame)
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
                            FirebaseService.updateGame(updatedGame)
                            return@launch
                        }
                        
                        val updatedGame = currentGame.copy(cells = updatedCells)
                        FirebaseService.updateGame(updatedGame)
                        return@launch
                    } else {
                        // Pas le bon nombre de drapeaux, ne rien faire
                        return@launch
                    }
                }
                
                // Si ce n'est pas une case révélée avec le bon compte, gérer selon le mode
                val shouldToggleFlag = isLongClick || isFlagMode
                
                if (shouldToggleFlag) {
                    // Mode drapeau ou long click : toggle flag
                    if (updatedCells[row][col].isRevealed) return@launch
                    updatedCells[row][col] = updatedCells[row][col].copy(isFlagged = !updatedCells[row][col].isFlagged)
                } else {
                    // Mode bombe : révéler la case
                    if (updatedCells[row][col].isFlagged || updatedCells[row][col].isRevealed) return@launch
                    
                    GameEngine.revealCell(updatedCells, row, col)
                    
                    if (updatedCells[row][col].isMine) {
                        // Perdu
                        val updatedGame = currentGame.copy(
                            cells = updatedCells,
                            status = GameStatus.LOST,
                            endTime = System.currentTimeMillis()
                        )
                        FirebaseService.updateGame(updatedGame)
                        return@launch
                    }
                    
                    // Vérifier la victoire
                    if (GameEngine.checkWin(updatedCells.map { it.toList() }, currentGame.totalMines)) {
                        val updatedGame = currentGame.copy(
                            cells = updatedCells,
                            status = GameStatus.WON,
                            endTime = System.currentTimeMillis()
                        )
                        FirebaseService.updateGame(updatedGame)
                        return@launch
                    }
                }

                val updatedGame = currentGame.copy(cells = updatedCells)
                FirebaseService.updateGame(updatedGame)
            } catch (e: Exception) {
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
                    startTime = startTime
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
                    lastActivity = System.currentTimeMillis()
                )
                stopTimer()
                scaleFactor = 1.0f
                binding.llGameGrid.scaleX = 1.0f
                binding.llGameGrid.scaleY = 1.0f
                CoroutineScope(Dispatchers.IO).launch {
                    FirebaseService.updateGame(resetGame)
                }
            }
            .setNegativeButton("Non", null)
            .show()
    }

    private fun startTimer(startTimeMs: Long) {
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
        timerHandler?.removeCallbacks(timerRunnable!!)
        timerRunnable = null
    }

    private fun showGameOverDialog(won: Boolean) {
        val message = if (won) "Félicitations ! Vous avez gagné !" else "Dommage ! Vous avez perdu !"
        AlertDialog.Builder(this)
            .setTitle(if (won) "Victoire !" else "Défaite")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        listenerRegistration?.remove()
        stopTimer()
    }
}
