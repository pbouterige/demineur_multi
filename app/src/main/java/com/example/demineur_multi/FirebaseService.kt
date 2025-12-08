package com.example.demineur_multi

// FirebaseService removed — keep a lightweight shim that forwards to MultiplayerService
// to avoid compilation breakage if any reference remained. All logic now uses WebSocket.
import com.example.demineur_multi.model.Cell
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.Player

object FirebaseService {
    suspend fun createGame(name: String, rows: Int, cols: Int, totalMines: Int, creator: Player): String {
        return MultiplayerService.createGame(name, rows, cols, totalMines, creator)
    }

    suspend fun joinGame(gameId: String, player: Player): Boolean {
        return MultiplayerService.joinGame(gameId, player)
    }

    suspend fun getGame(gameId: String): Game? {
        return MultiplayerService.getGame(gameId)
    }

    fun listenToGame(gameId: String, onUpdate: (Game?) -> Unit): Registration {
        return MultiplayerService.listenToGame(gameId, onUpdate)
    }

    suspend fun updateGame(game: Game) {
        MultiplayerService.updateGame(game)
    }

    suspend fun updateCell(gameId: String, cell: Cell) {
        MultiplayerService.updateCell(gameId, cell)
    }

    suspend fun getAvailableGames(): List<Game> {
        return MultiplayerService.getAvailableGames()
    }

    suspend fun cleanupOldGames() {
        MultiplayerService.cleanupOldGames()
    }
}
