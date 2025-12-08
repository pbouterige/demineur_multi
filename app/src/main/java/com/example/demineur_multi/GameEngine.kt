package com.example.demineur_multi

import com.example.demineur_multi.model.Cell
import kotlin.random.Random

object GameEngine {
    fun generateMines(rows: Int, cols: Int, totalMines: Int, firstClickRow: Int, firstClickCol: Int): List<Pair<Int, Int>> {
        val mines = mutableSetOf<Pair<Int, Int>>()
        
        // S'assurer que la première case cliquée n'est pas une mine
        val excludedCells = mutableSetOf<Pair<Int, Int>>()
        excludedCells.add(Pair(firstClickRow, firstClickCol))
        
        // Exclure les cases adjacentes à la première case
        for (i in -1..1) {
            for (j in -1..1) {
                val r = firstClickRow + i
                val c = firstClickCol + j
                if (r in 0 until rows && c in 0 until cols) {
                    excludedCells.add(Pair(r, c))
                }
            }
        }
        
        while (mines.size < totalMines) {
            val row = Random.nextInt(rows)
            val col = Random.nextInt(cols)
            val cell = Pair(row, col)
            
            if (!excludedCells.contains(cell) && !mines.contains(cell)) {
                mines.add(cell)
            }
        }
        
        return mines.toList()
    }
    
    fun calculateAdjacentMines(cells: List<List<Cell>>, row: Int, col: Int): Int {
        var count = 0
        for (i in -1..1) {
            for (j in -1..1) {
                if (i == 0 && j == 0) continue
                val r = row + i
                val c = col + j
                if (r in cells.indices && c in cells[0].indices) {
                    if (cells[r][c].isMine) {
                        count++
                    }
                }
            }
        }
        return count
    }
    
    fun revealCell(cells: MutableList<MutableList<Cell>>, row: Int, col: Int): List<Pair<Int, Int>> {
        val revealed = mutableListOf<Pair<Int, Int>>()

        if (row !in cells.indices || col !in cells[0].indices) return revealed
        if (cells[row][col].isRevealed || cells[row][col].isFlagged) return revealed

        // If clicked on a mine, reveal only that cell
        if (cells[row][col].isMine) {
            cells[row][col] = cells[row][col].copy(isRevealed = true)
            revealed.add(Pair(row, col))
            return revealed
        }

        // Use iterative BFS to avoid deep recursion and StackOverflowError
        val queue = ArrayDeque<Pair<Int, Int>>()
        // Mark as revealed immediately when enqueued to prevent re-enqueueing
        cells[row][col] = cells[row][col].copy(isRevealed = true)
        queue.add(Pair(row, col))
        revealed.add(Pair(row, col))

        while (queue.isNotEmpty()) {
            val (r0, c0) = queue.removeFirst()

            // If this cell has no adjacent mines, reveal neighbors
            if (cells[r0][c0].adjacentMines == 0) {
                for (i in -1..1) {
                    for (j in -1..1) {
                        if (i == 0 && j == 0) continue
                        val r = r0 + i
                        val c = c0 + j
                        if (r in cells.indices && c in cells[0].indices) {
                            val neigh = cells[r][c]
                            if (!neigh.isRevealed && !neigh.isFlagged && !neigh.isMine) {
                                // reveal and enqueue
                                cells[r][c] = neigh.copy(isRevealed = true)
                                revealed.add(Pair(r, c))
                                // Only expand neighbors further if this neighbor has no adjacent mines
                                if (cells[r][c].adjacentMines == 0) {
                                    queue.add(Pair(r, c))
                                }
                            }
                        }
                    }
                }
            }
        }

        return revealed
    }
    
    fun checkWin(cells: List<List<Cell>>, totalMines: Int): Boolean {
        var revealedCount = 0
        val totalCells = cells.size * cells[0].size
        
        for (row in cells) {
            for (cell in row) {
                if (cell.isRevealed && !cell.isMine) {
                    revealedCount++
                }
            }
        }
        
        return revealedCount == (totalCells - totalMines)
    }
    
    fun countFlags(cells: List<List<Cell>>): Int {
        var count = 0
        for (row in cells) {
            for (cell in row) {
                if (cell.isFlagged) count++
            }
        }
        return count
    }
}

