package com.example.demineur_multi.model

data class Cell(
    val row: Int,
    val col: Int,
    var isMine: Boolean = false,
    var isRevealed: Boolean = false,
    var isFlagged: Boolean = false,
    var adjacentMines: Int = 0
) {
    fun toMap(): Map<String, Any> {
        return mapOf(
            "row" to row,
            "col" to col,
            "isMine" to isMine,
            "isRevealed" to isRevealed,
            "isFlagged" to isFlagged,
            "adjacentMines" to adjacentMines
        )
    }

    companion object {
        fun fromMap(map: Map<String, Any>): Cell {
            return Cell(
                row = (map["row"] as? Long)?.toInt() ?: 0,
                col = (map["col"] as? Long)?.toInt() ?: 0,
                isMine = map["isMine"] as? Boolean ?: false,
                isRevealed = map["isRevealed"] as? Boolean ?: false,
                isFlagged = map["isFlagged"] as? Boolean ?: false,
                adjacentMines = (map["adjacentMines"] as? Long)?.toInt() ?: 0
            )
        }
    }
}

