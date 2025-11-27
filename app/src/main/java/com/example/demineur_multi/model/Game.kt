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
    val lastActivity: Long = System.currentTimeMillis()
) {
    fun toMap(): Map<String, Any> {
        return mapOf(
            "id" to id,
            "name" to name,
            "rows" to rows,
            "cols" to cols,
            "totalMines" to totalMines,
            "cells" to cells.flatten().map { it.toMap() },
            "players" to players.map { it.toMap() },
            "status" to status.name,
            "startTime" to (startTime ?: 0L),
            "endTime" to (endTime ?: 0L),
            "createdAt" to createdAt,
            "lastActivity" to lastActivity
        )
    }

    companion object {
        fun fromMap(map: Map<String, Any>): Game {
            val cellsList = (map["cells"] as? List<Map<String, Any>>)?.map { Cell.fromMap(it) } ?: emptyList()
            val rows = (map["rows"] as? Long)?.toInt() ?: 9
            val cols = (map["cols"] as? Long)?.toInt() ?: 9
            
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
                totalMines = (map["totalMines"] as? Long)?.toInt() ?: 10,
                cells = cells,
                players = (map["players"] as? List<Map<String, Any>>)?.map { Player.fromMap(it) } ?: emptyList(),
                status = GameStatus.valueOf(map["status"] as? String ?: "WAITING"),
                startTime = (map["startTime"] as? Long)?.takeIf { it > 0 },
                endTime = (map["endTime"] as? Long)?.takeIf { it > 0 },
                createdAt = (map["createdAt"] as? Long) ?: System.currentTimeMillis(),
                lastActivity = (map["lastActivity"] as? Long) ?: System.currentTimeMillis()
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

