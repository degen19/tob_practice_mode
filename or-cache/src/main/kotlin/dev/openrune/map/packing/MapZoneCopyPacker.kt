package dev.openrune.map.packing

import dev.openrune.cache.MAPS
import dev.openrune.cache.tools.TaskPriority
import dev.openrune.cache.tools.tasks.CacheTask
import dev.openrune.filesystem.Cache
import dev.openrune.map.loc.MapLocDefinition
import dev.openrune.map.loc.MapLocListDecoder
import dev.openrune.map.util.InlineByteBuf
import dev.openrune.toml.decode
import dev.openrune.toml.tomlMapper
import io.netty.buffer.Unpooled
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

/**
 * Builds new map squares out of zones copied from existing ones, so instances can use a floor that
 * looks like an existing area while every zone keeps its own source chunk (client tile markers are
 * keyed by source chunk). Each `[[copy]]` fills a [to_zones] x [to_zones] block of an otherwise
 * empty square by repeating a [from_zones] x [from_zones] block of level-0 terrain and locs.
 * With `keepRadius`, only tiles lying wholly within that many tiles of `keepCentre` (block tile coordinates, tile
 * centres at x + 0.5; the block's middle by default) are copied: the rest stay empty, drawn as nothing at all.
 */
public class MapZoneCopyPacker : CacheTask() {
    override val priority: TaskPriority
        get() = TaskPriority.MAPS

    override fun init(cache: Cache) {
        encodeCacheMapCopies(cache)
    }


    private data class CopyFile(val copy: List<Copy> = emptyList())

    private data class Copy(
        val from: String,
        val fromZones: Int,
        val to: String,
        val toZones: Int,
        val keepRadius: Double? = null,
        val keepCentre: Double? = null,
    ) {
        /** Whether the block's tile ([x], [z]) lies wholly within [keepRadius] (always, without one). */
        fun keeps(x: Int, z: Int): Boolean {
            val radius = keepRadius ?: return true
            val centre = keepCentre ?: (toZones * ZONE / 2.0)
            val dx = kotlin.math.abs(x + 0.5 - centre) + 0.5
            val dz = kotlin.math.abs(z + 0.5 - centre) + 0.5
            return kotlin.math.hypot(dx, dz) <= radius
        }
    }

    private class Origin(val squareX: Int, val squareZ: Int, val zoneX: Int, val zoneZ: Int) {
        val group: Int
            get() = (squareX shl 8) or squareZ
    }

    private fun encodeCacheMapCopies(cache: Cache) {
        if (!RESOURCE_DIR.exists()) return
        val mapper = tomlMapper {}
        val files =
            Files.list(RESOURCE_DIR).use { paths ->
                paths.filter { it.isRegularFile() && it.extension == "toml" }.sorted().toList()
            }
        for (file in files) {
            for (copy in mapper.decode<CopyFile>(file).copy) pack(cache, copy)
        }
    }

    private fun pack(cache: Cache, copy: Copy) {
        val from = parse(copy.from)
        val to = parse(copy.to)
        require(to.zoneX + copy.toZones <= ZONE && to.zoneZ + copy.toZones <= ZONE) {
            "copy to ${copy.to} runs past its map square"
        }
        val srcTiles = splitTiles(cache.data(MAPS, from.group, 0) ?: throw IOException("no terrain in ${copy.from}"))
        val srcLocs = cache.data(MAPS, from.group, 1)?.let { MapLocListDecoder.decode(InlineByteBuf(it)) }

        val tiles = Array(LEVELS * LENGTH * LENGTH) { EMPTY_TILE }
        val locs = ArrayList<MapLocDefinition>()
        for (zx in 0 until copy.toZones) {
            for (zz in 0 until copy.toZones) {
                val srcZoneX = from.zoneX + zx % copy.fromZones
                val srcZoneZ = from.zoneZ + zz % copy.fromZones
                val dstZoneX = to.zoneX + zx
                val dstZoneZ = to.zoneZ + zz
                for (dx in 0 until ZONE) {
                    for (dz in 0 until ZONE) {
                        val src = srcTiles[index(0, srcZoneX * ZONE + dx, srcZoneZ * ZONE + dz)]
                        // a dropped tile keeps its height, only its floor goes: an empty tile takes the client's noise
                        // height, and the corners it shares with the kept tiles pull their edges up and down
                        tiles[index(0, dstZoneX * ZONE + dx, dstZoneZ * ZONE + dz)] =
                            if (copy.keeps(zx * ZONE + dx, zz * ZONE + dz)) src else heightOnly(src)
                    }
                }
                val it = srcLocs?.spawns?.iterator() ?: continue
                while (it.hasNext()) {
                    val loc = MapLocDefinition(it.nextLong())
                    if (loc.level != 0 || loc.localX / ZONE != srcZoneX || loc.localZ / ZONE != srcZoneZ) continue
                    if (!copy.keeps(zx * ZONE + loc.localX % ZONE, zz * ZONE + loc.localZ % ZONE)) continue
                    locs +=
                        MapLocDefinition(
                            loc.id,
                            (dstZoneX * ZONE + loc.localX % ZONE) shl 6 or (dstZoneZ * ZONE + loc.localZ % ZONE),
                            loc.packedAttributes(),
                        )
                }
            }
        }
        val terrain = ByteArrayOutputStream()
        for (tile in tiles) terrain.write(tile)
        cache.write(MAPS, to.group, 0, terrain.toByteArray())
        cache.write(MAPS, to.group, 1, encodeLocs(locs))
    }

    /** [tile]'s height setting alone (its explicit height, or the noise height when it has none), no floor. */
    private fun heightOnly(tile: ByteArray): ByteArray {
        val buf = Unpooled.wrappedBuffer(tile)
        while (buf.isReadable(2)) {
            val opcode = buf.readUnsignedShort()
            when {
                opcode == 0 -> break
                opcode == 1 -> return byteArrayOf(0, 1, buf.readByte())
                opcode <= 49 -> buf.skipBytes(2)
            }
        }
        return EMPTY_TILE
    }

    private fun splitTiles(data: ByteArray): Array<ByteArray> {
        val buf = Unpooled.wrappedBuffer(data)
        return Array(LEVELS * LENGTH * LENGTH) {
            val start = buf.readerIndex()
            while (true) {
                val opcode = buf.readUnsignedShort()
                when {
                    opcode == 0 -> break
                    opcode == 1 -> { buf.skipBytes(1); break }
                    opcode <= 49 -> buf.skipBytes(2)
                }
            }
            ByteArray(buf.readerIndex() - start).also { buf.getBytes(start, it) }
        }
    }

    private fun encodeLocs(locs: List<MapLocDefinition>): ByteArray {
        val out = ByteArrayOutputStream()
        var lastId = -1
        for ((id, group) in locs.groupBy { it.id }.toSortedMap()) {
            var delta = id - lastId
            while (delta >= 0x7FFF) {
                writeSmart(out, 0x7FFF)
                delta -= 0x7FFF
            }
            writeSmart(out, delta)
            lastId = id
            var lastCoord = 0
            for (loc in group.sortedBy { it.packedCoord() }) {
                writeSmart(out, loc.packedCoord() - lastCoord + 1)
                lastCoord = loc.packedCoord()
                out.write(loc.packedAttributes())
            }
            writeSmart(out, 0)
        }
        writeSmart(out, 0)
        return out.toByteArray()
    }

    private fun writeSmart(out: ByteArrayOutputStream, value: Int) {
        if (value < 0x80) {
            out.write(value)
        } else {
            out.write((value + 0x8000) shr 8)
            out.write(value and 0xFF)
        }
    }

    private fun parse(value: String): Origin {
        val split = value.split('_').map(String::toInt)
        if (split.size != 4) throw IOException("zone must be square_x_square_z_zone_x_zone_z, got $value")
        return Origin(split[0], split[1], split[2], split[3])
    }

    private fun index(level: Int, x: Int, z: Int): Int = (level * LENGTH + x) * LENGTH + z

    private companion object {
        private val RESOURCE_DIR: Path = Path.of("../.data/raw-cache/map/copies")
        private const val LENGTH = 64
        private const val LEVELS = 4
        private const val ZONE = 8
        private val EMPTY_TILE = byteArrayOf(0, 0)
    }
}
