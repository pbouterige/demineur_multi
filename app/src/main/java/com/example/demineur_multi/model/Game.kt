package com.example.demineur_multi.model

data class Game(
    val id: String,
    val name: String = "",
    val rows: Int,
    val cols: Int,
    val totalMines: Int,
    val cells: List<List<Cell>>,
    val players: List<Player>,
    val status: GameStatus = GameStatus.WAITING,
    val startTime: Long? = null,
    val endTime: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastActivity: Long = System.currentTimeMillis(),
    val firstSafeClickDone: Boolean = false
) {
    fun toMap(): Map<String, Any> {
        return mapOf(
            "id" to id,
            "name" to name,
            "rows" to rows,
            "cols" to cols,
            "totalMines" to totalMines,
            // Store cells as a keyed map "row_col" -> cellMap to allow atomic
            // single-cell updates without requiring array index-based transactions.
            "cells" to cells.flatten().associate { "${it.row}_${it.col}" to it.toMap() },
            "players" to players.map { it.toMap() },
            "status" to status.name,
            "startTime" to (startTime ?: 0L),
            "endTime" to (endTime ?: 0L),
            "createdAt" to createdAt,
            "lastActivity" to lastActivity,
            "firstSafeClickDone" to firstSafeClickDone
        )
    }

    companion object {
        fun fromMap(map: Map<String, Any>): Game {
            fun anyToInt(v: Any?, default: Int): Int {
                return when (v) {
                    is Number -> v.toInt()
                    is String -> v.toIntOrNull() ?: default
                    else -> default
                }
            }

            val rows = anyToInt(map["rows"], 9)
            val cols = anyToInt(map["cols"], 9)

            // Support both legacy list storage and new keyed-map storage for cells.
            val cellsList: List<Cell> = when (val raw = map["cells"]) {
                is List<*> -> {
                    (raw as? List<Map<String, Any>>)?.map { Cell.fromMap(it) } ?: emptyList()
                }
                is Map<*, *> -> {
                    (raw as? Map<String, Map<String, Any>>)?.values?.map { Cell.fromMap(it) }
                        ?: (raw as? Map<String, Any>)?.mapNotNull { (_, v) -> (v as? Map<String, Any>)?.let { Cell.fromMap(it) } } ?: emptyList()
                }
                else -> emptyList()
            }

            // Reconstruire la grille 2D
            val cells = List(rows) { row ->
                List(cols) { col ->
                    cellsList.find { it.row == row && it.col == col } ?: Cell(row, col)
                }
            }
            
                return Game(
                id = map["id"] as? String ?: "",
                name = map["name"] as? String ?: "",
                rows = rows,
                cols = cols,
                totalMines = anyToInt(map["totalMines"], 10),
                cells = cells,
                players = (map["players"] as? List<Map<String, Any>>)?.map { Player.fromMap(it) } ?: emptyList(),
                status = GameStatus.valueOf(map["status"] as? String ?: "WAITING"),
                startTime = (map["startTime"] as? Long)?.takeIf { it > 0 },
                endTime = (map["endTime"] as? Long)?.takeIf { it > 0 },
                createdAt = (map["createdAt"] as? Long) ?: System.currentTimeMillis(),
                lastActivity = (map["lastActivity"] as? Long) ?: System.currentTimeMillis(),
                firstSafeClickDone = map["firstSafeClickDone"] as? Boolean ?: false
            )
        }
    }
}

enum class GameStatus {
    WAITING,
    PLAYING,
    WON,
    LOST
}

