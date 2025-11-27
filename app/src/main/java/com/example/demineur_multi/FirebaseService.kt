package com.example.demineur_multi

import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.Player
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await
import java.util.UUID

object FirebaseService {
    private val db = FirebaseFirestore.getInstance()
    private const val GAMES_COLLECTION = "games"
    
    suspend fun createGame(name: String, rows: Int, cols: Int, totalMines: Int, creator: Player): String {
        val gameId = UUID.randomUUID().toString()
        val game = Game(
            id = gameId,
            name = name,
            rows = rows,
            cols = cols,
            totalMines = totalMines,
            cells = emptyList(),
            players = listOf(creator),
            status = com.example.demineur_multi.model.GameStatus.WAITING
        )
        
        db.collection(GAMES_COLLECTION).document(gameId).set(game.toMap()).await()
        return gameId
    }
    
    suspend fun joinGame(gameId: String, player: Player): Boolean {
        return try {
            val doc = db.collection(GAMES_COLLECTION).document(gameId).get().await()
            if (doc.exists()) {
                @Suppress("UNCHECKED_CAST")
                val data = doc.data as? Map<String, Any>
                if (data != null) {
                    val game = Game.fromMap(data)
                    val updatedPlayers = game.players.toMutableList()
                    if (!updatedPlayers.any { it.id == player.id }) {
                        updatedPlayers.add(player)
                        val updatedGame = game.copy(players = updatedPlayers, lastActivity = System.currentTimeMillis())
                        db.collection(GAMES_COLLECTION).document(gameId).set(updatedGame.toMap()).await()
                    }
                    true
                } else {
                    false
                }
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }
    
    suspend fun getGame(gameId: String): Game? {
        return try {
            val doc = db.collection(GAMES_COLLECTION).document(gameId).get().await()
            if (doc.exists()) {
                @Suppress("UNCHECKED_CAST")
                val data = doc.data as? Map<String, Any>
                if (data != null) {
                    Game.fromMap(data)
                } else {
                    null
                }
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }
    
    fun listenToGame(gameId: String, onUpdate: (Game?) -> Unit): ListenerRegistration {
        return db.collection(GAMES_COLLECTION).document(gameId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onUpdate(null)
                    return@addSnapshotListener
                }
                
                if (snapshot != null && snapshot.exists()) {
                    @Suppress("UNCHECKED_CAST")
                    val data = snapshot.data as? Map<String, Any>
                    if (data != null) {
                        val game = Game.fromMap(data)
                        onUpdate(game)
                    } else {
                        onUpdate(null)
                    }
                } else {
                    onUpdate(null)
                }
            }
    }
    
    suspend fun updateGame(game: Game) {
        db.collection(GAMES_COLLECTION).document(game.id)
            .set(game.toMap().toMutableMap().apply {
                put("lastActivity", System.currentTimeMillis())
            })
            .await()
    }
    
    suspend fun getAvailableGames(): List<Game> {
        return try {
            val snapshot = db.collection(GAMES_COLLECTION)
                .whereEqualTo("status", com.example.demineur_multi.model.GameStatus.WAITING.name as String)
                .get()
                .await()
            
            snapshot.documents.mapNotNull { doc ->
                try {
                    @Suppress("UNCHECKED_CAST")
                    val data = doc.data as? Map<String, Any>
                    if (data != null) {
                        Game.fromMap(data)
                    } else {
                        null
                    }
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
    
    suspend fun cleanupOldGames() {
        val oneMonthAgo = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000)
        try {
            val snapshot = db.collection(GAMES_COLLECTION)
                .whereLessThan("lastActivity", oneMonthAgo as Long)
                .get()
                .await()
            
            val batch = db.batch()
            snapshot.documents.forEach { doc ->
                batch.delete(doc.reference)
            }
            batch.commit().await()
        } catch (e: Exception) {
            // Ignore errors in cleanup
        }
    }
}
