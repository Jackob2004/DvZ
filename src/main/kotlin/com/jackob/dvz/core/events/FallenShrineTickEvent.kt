package com.jackob.dvz.core.events

import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.HandlerList

/**
 * Called on every tick of the Fallen shrine
 * @property zombiesInside zombie players that are inside outer shine region
 * @property dwarvesInside dwarf players that are inside outer shine region
 */
class FallenShrineTickEvent(val zombiesInside: Collection<Player>, val dwarvesInside: Collection<Player>) : Event() {
    companion object {
        val HANDLERS = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList {
            return HANDLERS
        }
    }

    override fun getHandlers(): HandlerList {
        return HANDLERS
    }
}
