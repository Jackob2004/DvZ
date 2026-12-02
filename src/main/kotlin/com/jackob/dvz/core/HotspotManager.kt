package com.jackob.dvz.core

import com.jackob.dvz.DvZ
import org.bukkit.Chunk
import org.bukkit.Location
import java.util.concurrent.CompletableFuture

object HotspotManager {

    private val activeHotspots: MutableSet<Chunk> = HashSet()

    private fun getChunksInRadius(centerLoc: Location, radius: Int): CompletableFuture<List<Chunk>> {
        require(radius >= 0) { "Radius must be zero or greater." }

        val chunks: MutableList<CompletableFuture<Chunk>> = ArrayList()
        val world = centerLoc.world
        val centerZ = centerLoc.blockZ shr 4
        val centerX = centerLoc.blockX shr 4
        for (z in (centerZ - radius)..(centerZ + radius)) {
            for (x in (centerX - radius)..(centerX + radius)) {
                chunks.add(world.getChunkAtAsync(x, z))
            }
        }

        return CompletableFuture.allOf(*chunks.toTypedArray()).thenApply { chunks.map { it.join() } }
    }

    fun addHotspot(vararg locations: Location, radius: Int = 1) {
        locations.forEach { location ->
            getChunksInRadius(location, radius).thenAccept { chunks ->
                chunks.forEach { chunk ->
                    chunk.addPluginChunkTicket(DvZ.INSTANCE)
                    activeHotspots.add(chunk)
                }
            }
        }
    }

    fun removeHotspot(vararg locations: Location) {
        locations.forEach {
            it.chunk.removePluginChunkTicket(DvZ.INSTANCE)
            activeHotspots.remove(it.chunk)
        }
        DvZ.INSTANCE.logger.info("Hotspots: ${activeHotspots.size}")
    }

    fun clearAllHotspots() {
        activeHotspots.forEach { it.removePluginChunkTicket(DvZ.INSTANCE) }
        activeHotspots.clear()
    }
}