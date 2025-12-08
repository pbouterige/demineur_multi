package com.example.demineur_multi

import android.util.Log
import com.example.demineur_multi.model.Cell
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.Player
import com.example.demineur_multi.Registration
import com.google.gson.Gson
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object WebSocketService {
    private const val TAG = "WebSocketService"
    // Default server URL — can be overridden via setServerUrl() for phones on different networks
    private var serverUrl: String = "ws://192.168.1.155:8080"

    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private var ws: WebSocket? = null
    @Volatile
    private var isOpen: Boolean = false

    /**
     * Set the WebSocket server URL for phones on different networks.
     * Call this before connecting (e.g., from MainActivity or a settings screen).
     * Example: setServerUrl("ws://192.168.1.42:8080") or setServerUrl("ws://192.168.1.155:8080")
     */
    fun setServerUrl(url: String) {
        serverUrl = url
        Log.d(TAG, "Server URL set to: $url")
    }

    private val pending = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val listeners = ConcurrentHashMap<String, MutableList<(Game?) -> Unit>>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun ensureConnected() {
        if (ws != null && isOpen) {
            Log.d(TAG, "ensureConnected: already connected")
            return
        }
        if (ws != null && !isOpen) {
            Log.w(TAG, "ensureConnected: socket exists but not open - closing and reconnecting")
            try {
                ws?.close(1000, "reconnect")
            } catch (e: Exception) {
                Log.w(TAG, "error while closing stale socket", e)
            }
            ws = null
        }
        Log.d(TAG, "ensureConnected: connecting to $serverUrl")
        val req = Request.Builder().url(serverUrl).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                isOpen = true
                Log.d(TAG, "connected to server, response=${response.code}")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // avoid logging the full payload to reduce log flood; log a short summary instead
                val preview = if (text.length > 200) "len=${text.length}" else text
                Log.d(TAG, "onMessage raw: $preview")
                try {
                    val mapRaw: Map<String, Any> = gson.fromJson(text, Map::class.java) as Map<String, Any>
                    val type = mapRaw["type"] as? String
                    val reqId = mapRaw["reqId"] as? String
                    Log.d(TAG, "onMessage parsed type=$type reqId=$reqId")
                    when (type) {
                        "response" -> {
                            val raw = mapRaw["payload"]
                            val payload: String? = when (raw) {
                                null -> null
                                is String -> raw
                                else -> gson.toJson(raw)
                            }
                            reqId?.let { pending.remove(it)?.complete(payload) }
                        }
                        "update" -> {
                            val gameRaw = mapRaw["game"]
                            val gameJson = gameRaw?.let { gson.toJson(it) }
                            // quick heuristic: if gameRaw is a map and has 'cells', count changed cells
                            var cellCount: Int? = null
                            try {
                                if (gameRaw is Map<*, *>) {
                                    val cellsObj = gameRaw["cells"]
                                    if (cellsObj is Map<*, *>) {
                                        cellCount = cellsObj.size
                                    } else if (cellsObj is List<*>) {
                                        cellCount = cellsObj.size
                                    }
                                }
                            } catch (_: Exception) { }
                            Log.d(TAG, "onMessage update: gameId=${mapRaw["gameId"]} cellCount=${cellCount ?: "?"}")
                            val game = gameJson?.let { parseGameJson(it) }
                            val id = mapRaw["gameId"] as? String
                            id?.let { key ->
                                // Ensure UI callbacks run on the main thread
                                mainHandler.post {
                                    listeners[key]?.forEach { cb -> cb(game) }
                                }
                            }
                        }
                        else -> {
                            Log.d(TAG, "onMessage unknown type: $type")
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "onMessage parse", e)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                isOpen = false
                ws = null
                Log.e(TAG, "ws failure: response=${response?.code}", t)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isOpen = false
                Log.d(TAG, "ws closed: code=$code, reason=$reason")
                ws = null
            }
        })
    }

    private suspend fun sendRequestAwait(obj: Map<String, Any?>): String? {
        ensureConnected()
        val reqId = UUID.randomUUID().toString()
        val envelope = obj.toMutableMap().apply { put("reqId", reqId) }
        val json = gson.toJson(envelope)
        val deferred = CompletableDeferred<String?>()
        pending[reqId] = deferred
        val shortType = obj["type"]?.toString() ?: "unknown"
        try {
            val sent = ws?.send(json) ?: false
            Log.d(TAG, "sendRequestAwait type=$shortType reqId=$reqId sent=$sent payloadLen=${json.length}")
            if (!sent) {
                Log.w(TAG, "initial send failed (type=$shortType reqId=$reqId), attempting reconnect and resend")
                // try to reconnect and resend once
                try {
                    ws = null
                    isOpen = false
                    ensureConnected()
                    val resent = ws?.send(json) ?: false
                    Log.d(TAG, "sendRequestAwait resent=$resent type=$shortType reqId=$reqId payloadLen=${json.length}")
                    if (!resent) {
                        throw Exception("ws send failed after reconnect")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "sendRequestAwait failed to send request type=$shortType reqId=$reqId", e)
                    throw e
                }
            }
            // wait for response with timeout (20s)
            return withTimeout(20000L) { deferred.await() }
        } finally {
            pending.remove(reqId)
        }
    }

    private fun parseGameJson(json: String): Game? {
        return try {
            val map: Map<String, Any> = gson.fromJson(json, Map::class.java) as Map<String, Any>
            Game.fromMap(map)
        } catch (e: Exception) {
            null
        }
    }

    suspend fun createGame(name: String, rows: Int, cols: Int, totalMines: Int, creator: Player): String {
        return withContext(Dispatchers.IO) {
            val resp = sendRequestAwait(mapOf("type" to "create", "name" to name, "rows" to rows, "cols" to cols, "totalMines" to totalMines, "creator" to creator.toMap()))
            resp ?: throw Exception("no response")
        }
    }

    suspend fun joinGame(gameId: String, player: Player): Boolean {
        return withContext(Dispatchers.IO) {
            val resp = sendRequestAwait(mapOf("type" to "join", "gameId" to gameId, "player" to player.toMap()))
            resp == "true"
        }
    }

    suspend fun getGame(gameId: String): Game? {
        return withContext(Dispatchers.IO) {
            val resp = sendRequestAwait(mapOf("type" to "get", "gameId" to gameId))
            resp?.let { parseGameJson(it) }
        }
    }

    fun listenToGame(gameId: String, onUpdate: (Game?) -> Unit): Registration {
        ensureConnected()
        listeners.computeIfAbsent(gameId) { mutableListOf() }.add(onUpdate)
        // send subscribe message
        ws?.send(gson.toJson(mapOf("type" to "subscribe", "gameId" to gameId)))
        return object : Registration {
            override fun remove() {
                listeners[gameId]?.remove(onUpdate)
                ws?.send(gson.toJson(mapOf("type" to "unsubscribe", "gameId" to gameId)))
            }
        }
    }

    suspend fun updateGame(game: Game) {
        withContext(Dispatchers.IO) {
            sendRequestAwait(mapOf("type" to "updateGame", "game" to game.toMap()))
        }
    }

    suspend fun updateCell(gameId: String, cell: Cell) {
        withContext(Dispatchers.IO) {
            sendRequestAwait(mapOf("type" to "updateCell", "gameId" to gameId, "cell" to cell.toMap()))
        }
    }

    suspend fun updateCells(gameId: String, cells: List<Cell>) {
        withContext(Dispatchers.IO) {
            // construct keyed map "r_c" -> cellMap
            val cellsMap = cells.associate { "${it.row}_${it.col}" to it.toMap() }
            sendRequestAwait(mapOf("type" to "updateCells", "gameId" to gameId, "cells" to cellsMap))
        }
    }

    suspend fun getAvailableGames(): List<Game> {
        return withContext(Dispatchers.IO) {
            val resp = sendRequestAwait(mapOf("type" to "list"))
            resp?.let {
                val arr: List<Map<String, Any>> = gson.fromJson(it, List::class.java) as List<Map<String, Any>>
                arr.mapNotNull { Game.fromMap(it) }
            } ?: emptyList()
        }
    }

    suspend fun cleanupOldGames() {
        withContext(Dispatchers.IO) {
            sendRequestAwait(mapOf("type" to "cleanup"))
        }
    }
}
