package com.example.demineur_multi

import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.Player
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.google.firebase.firestore.SetOptions
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

object FirebaseService {
    private val db = FirebaseFirestore.getInstance()
    private const val GAMES_COLLECTION = "games"
    // Per-game mutexes to serialize writes from this client
    private val writeMutexes: ConcurrentHashMap<String, Mutex> = ConcurrentHashMap()
    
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

    /**
     * Update a single cell inside the game's cells array using a transaction to avoid
     * races when multiple clients modify different cells concurrently.
     */
    suspend fun updateCell(gameId: String, cell: com.example.demineur_multi.model.Cell) {
        val docRef = db.collection(GAMES_COLLECTION).document(gameId)

        // Serialize writes per-game to avoid multiple concurrent writers from this client
        // colliding and overwhelming Firestore. Use a per-game Mutex.
        val mutex = writeMutexes.computeIfAbsent(gameId) { Mutex() }

        mutex.withLock {
            // Read current document to determine storage format (legacy list vs keyed map)
            val snapshot = docRef.get().await()
            val data = snapshot.data as? MutableMap<String, Any>
            val now = System.currentTimeMillis()

            // If cells are stored as a keyed map, perform a lightweight update to the
            // nested field cells.<r>_<c> which avoids rewriting the whole collection.
            if (data != null && data["cells"] is Map<*, *>) {
                val key = "${cell.row}_${cell.col}"
                var attempt = 0
                val maxAttempts = 5
                var backoff = 100L
                while (true) {
                    try {
                        // Update the single map entry and lastActivity
                        docRef.update(mapOf("cells.$key" to cell.toMap(), "lastActivity" to now)).await()
                        return@withLock
                    } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                        val code = e.code
                        if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.FAILED_PRECONDITION ||
                            code == com.google.firebase.firestore.FirebaseFirestoreException.Code.ABORTED ||
                            code == com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED) {
                            attempt++
                            if (attempt >= maxAttempts) throw e
                            val jitter = (Math.random() * backoff).toLong()
                            delay(backoff + jitter)
                            backoff = (backoff * 2).coerceAtMost(2000L)
                            continue
                        }
                        throw e
                    }
                }
            }

            // If we are here, either data==null or cells is a List (legacy). Migrate
            // to keyed map inside a transaction and apply the cell update atomically.
            var attempt = 0
            val maxAttempts = 5
            var backoff = 100L
            while (true) {
                try {
                    db.runTransaction { transaction ->
                        val snap = transaction.get(docRef)
                        val d = snap.data as? MutableMap<String, Any> ?: mutableMapOf()
                        val list = (d["cells"] as? List<Map<String, Any>>)?.toMutableList() ?: mutableListOf()
                        val mapCells = mutableMapOf<String, Map<String, Any>>()
                        list.forEach { m ->
                            val r = (m["row"] as? Long)?.toInt() ?: (m["row"] as? Int) ?: 0
                            val c = (m["col"] as? Long)?.toInt() ?: (m["col"] as? Int) ?: 0
                            mapCells["${r}_${c}"] = m
                        }
                        // apply our cell change
                        mapCells["${cell.row}_${cell.col}"] = cell.toMap()

                        // replace cells with map and update lastActivity
                        val updated = d.toMutableMap().apply {
                            put("cells", mapCells)
                            put("lastActivity", now)
                        }
                        transaction.set(docRef, updated)
                    }.await()
                    return@withLock
                } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                    val code = e.code
                    if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.FAILED_PRECONDITION ||
                        code == com.google.firebase.firestore.FirebaseFirestoreException.Code.ABORTED ||
                        code == com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED) {
                        attempt++
                        if (attempt >= maxAttempts) throw e
                        val jitter = (Math.random() * backoff).toLong()
                        delay(backoff + jitter)
                        backoff = (backoff * 2).coerceAtMost(2000L)
                        continue
                    }
                    throw e
                }
            }
        }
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
