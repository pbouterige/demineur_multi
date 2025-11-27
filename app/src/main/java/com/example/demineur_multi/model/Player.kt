package com.example.demineur_multi.model

data class Player(
    val id: String,
    val name: String,
    val joinedAt: Long = System.currentTimeMillis()
) {
    fun toMap(): Map<String, Any> {
        return mapOf(
            "id" to id,
            "name" to name,
            "joinedAt" to joinedAt
        )
    }

    companion object {
        fun fromMap(map: Map<String, Any>): Player {
            return Player(
                id = map["id"] as? String ?: "",
                name = map["name"] as? String ?: "",
                joinedAt = (map["joinedAt"] as? Long) ?: System.currentTimeMillis()
            )
        }
    }
}

