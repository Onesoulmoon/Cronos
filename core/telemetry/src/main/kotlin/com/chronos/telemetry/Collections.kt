package com.chronos.telemetry

import java.io.File

/** A user-made group of games, such as "Games that won't destroy my battery". */
data class GameCollection(val id: String, val name: String, val gameIds: List<String>) {
    fun contains(gameId: String) = gameId in gameIds
    fun toggled(gameId: String): GameCollection = copy(gameIds = if (contains(gameId)) gameIds - gameId else gameIds + gameId)
}

class CollectionStore(private val file: File) {
    @Suppress("UNCHECKED_CAST")
    fun load(): List<GameCollection> = readList(file).mapNotNull { m ->
        GameCollection(m.str("id") ?: return@mapNotNull null, m.str("name") ?: return@mapNotNull null, (m["games"] as? List<String>) ?: emptyList())
    }

    fun save(all: List<GameCollection>) = writeAtomically(file, MiniJson.write(all.map { mapOf("id" to it.id, "name" to it.name, "games" to it.gameIds) }))
}

object CollectionOps {
    /** Removes a deleted game from every collection. */
    fun withoutGame(all: List<GameCollection>, gameId: String) = all.map { it.copy(gameIds = it.gameIds - gameId) }
}
