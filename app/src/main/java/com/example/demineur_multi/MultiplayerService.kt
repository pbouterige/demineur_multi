package com.example.demineur_multi

import com.example.demineur_multi.model.Cell
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.Registration

object MultiplayerService {
    // Toggle this to true to use the local websocket server instead of Firebase
    var useWebsocket: Boolean = true

    private val ws by lazy { WebSocketService }

    suspend fun createGame(name: String, rows: Int, cols: Int, totalMines: Int, creator: com.example.demineur_multi.model.Player): String {
        return ws.createGame(name, rows, cols, totalMines, creator)
    }

    suspend fun joinGame(gameId: String, player: com.example.demineur_multi.model.Player): Boolean {
        return ws.joinGame(gameId, player)
    }

    suspend fun getGame(gameId: String): Game? {
        return ws.getGame(gameId)
    }

    fun listenToGame(gameId: String, onUpdate: (Game?) -> Unit): Registration {
        return ws.listenToGame(gameId, onUpdate)
    }

    suspend fun updateGame(game: Game) {
        ws.updateGame(game)
    }

    suspend fun updateCell(gameId: String, cell: Cell) {
        ws.updateCell(gameId, cell)
    }

    suspend fun updateCells(gameId: String, cells: List<Cell>) {
        ws.updateCells(gameId, cells)
    }

    suspend fun getAvailableGames(): List<Game> {
        return ws.getAvailableGames()
    }

    suspend fun cleanupOldGames() {
        ws.cleanupOldGames()
    }
}
