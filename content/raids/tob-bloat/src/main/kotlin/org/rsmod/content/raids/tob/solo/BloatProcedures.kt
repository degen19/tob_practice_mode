package org.rsmod.content.raids.tob.solo

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import java.io.File

/**
 * Bloat procedures players make from their own runs (the owner's plan): a named procedure for a team size holds one
 * recorded role per seat. A role is one player's part of one recorded room, kept in the bot library's shape
 * ([BloatLibrary.Room] with just that player) so the bots follow it the way they follow Blert's rooms. Stored under
 * `.data/bloat/procedures/<size>/<name>.json`.
 */
object BloatProcedures {
    private const val DIR = ".data/bloat/procedures"
    private const val BASE_X = 3280
    private const val BASE_Y = 4432
    private const val BLOAT_STAGE = 11
    private const val MIN_STALLS = 2
    private val NAME = Regex("[a-z0-9_-]{1,24}")
    private val MAPPER = ObjectMapper()

    class Saved(val name: String, val size: Int, val roles: Map<String, BloatLibrary.Room>)

    fun validName(name: String): Boolean = NAME.matches(name)

    /**
     * Saves [username]'s part of [recording] (a Bloat room in the server's recording shape) as [role] of [procedure].
     * Returns what to tell the player.
     */
    fun save(username: String, recording: String, procedure: String, role: String): String {
        val room = role(username, recording) ?: return "That room has no recording of you fighting Bloat."
        val size = teamSize(recording)
        val file = file(size, procedure)
        val root = if (file.exists()) MAPPER.readTree(file) as ObjectNode else MAPPER.createObjectNode().put("name", procedure).put("size", size)
        val roles = (root.get("roles") as? ObjectNode) ?: root.putObject("roles")
        val replaced = roles.has(role)
        roles.putObject(role).put("by", username).put("saved", java.time.LocalDateTime.now().toString()).set<JsonNode>("room", room)
        file.parentFile.mkdirs()
        file.writeText(MAPPER.writeValueAsString(root))
        val swings = room.path("players")[0].path("acts").size()
        val stalls = room.path("players")[0].path("casts").size()
        return "${if (replaced) "Replaced" else "Saved"} role '$role' in the ${size}s procedure '$procedure' ($swings swings, $stalls stalls); it has ${roles.size()} of $size roles."
    }

    fun load(size: Int, procedure: String): Saved? {
        val file = file(size, procedure)
        if (!file.exists()) return null
        val root = MAPPER.readTree(file)
        val roles = root.path("roles").fields().asSequence().associate { (role, node) ->
            role to BloatLibrary.parse("{\"rooms\":[${MAPPER.writeValueAsString(node.path("room"))}]}").rooms.single()
        }
        return Saved(procedure, size, roles)
    }

    fun list(): List<String> =
        File(DIR).listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.flatMap { dir ->
            dir.listFiles()?.filter { it.extension == "json" }?.sortedBy { it.name }?.map { f ->
                val roles = MAPPER.readTree(f).path("roles").fieldNames().asSequence().toList()
                "${dir.name}s ${f.nameWithoutExtension}: ${roles.joinToString(", ").ifEmpty { "no roles" }}"
            }.orEmpty()
        }.orEmpty()

    /** The newest Bloat recording on disk with [username] in it (after the room has closed or restarted). */
    fun latestRecording(username: String): String? =
        File(".data/recordings").listFiles { f -> f.name.startsWith("bloat-") && f.extension == "jsonl" }
            ?.sortedByDescending { it.lastModified() }
            ?.asSequence()
            ?.map { it.readText() }
            ?.firstOrNull { "\"name\":\"$username\"" in it }

    private fun file(size: Int, procedure: String): File = File("$DIR/$size/$procedure.json")

    private fun events(recording: String): List<JsonNode> =
        recording.lineSequence().filter { it.isNotBlank() }.map { MAPPER.readTree(it) }.filter { it.path("stage").asInt() == BLOAT_STAGE }.toList()

    /** Everyone who stood in the room. */
    fun teamSize(recording: String): Int =
        events(recording).filter { it.path("type").asInt() == 4 }.map { it.path("player").path("name").asText() }.toSet().size.coerceIn(1, 5)

    /**
     * [username]'s part of the room as a library room. The server notes a tick's tiles at the start of the next one
     * and its actions on the tick they go off a tick on from where the library has them (Blert's ticks): a bot
     * following a Blert room records every tile, swing and cast one tick after the room it follows. So everything
     * moves a tick back here, and the bots following it land on the ticks the player did.
     */
    fun role(username: String, recording: String): ObjectNode? {
        val events = events(recording)
        val mine = events.filter { it.path("player").path("name").asText() == username }
        if (mine.none { it.path("type").asInt() == 4 }) return null
        val room = MAPPER.createObjectNode().put("source", "player:$username")
        val bloat = room.putObject("bloat")
        for (e in events.filter { it.path("type").asInt() == 8 }) tile(bloat, e)
        val downs = room.putArray("downs")
        for (e in events.filter { it.path("type").asInt() == 110 }) downs.add(e.path("tick").asInt() - 1)
        val player = room.putArray("players").addObject().put("name", username)
        val track = player.putObject("track")
        val acts = player.putObject("acts")
        val casts = player.putArray("casts")
        for (e in mine) {
            val t = e.path("tick").asInt() - 1
            when (e.path("type").asInt()) {
                4 -> tile(track, e)
                5 -> acts.put("$t", e.path("attack").path("type").asText())
                11 -> casts.add(t)
            }
        }
        player.put("stall", casts.size() >= MIN_STALLS)
        return room
    }

    private fun tile(into: ObjectNode, e: JsonNode) {
        val t = e.path("tick").asInt() - 1
        if (t < 0) return
        into.putArray("$t").add(e.path("xCoord").asInt() - BASE_X).add(e.path("yCoord").asInt() - BASE_Y)
    }
}
