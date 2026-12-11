package com.jackob.dvz.core.states

import com.jackob.dvz.DvZ
import com.jackob.dvz.core.statistics.StatisticsProducer
import com.jackob.dvz.kits.TeamType
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener

sealed interface GameState : Listener, StatisticsProducer {
    fun onEnter() {
        DvZ.INSTANCE.server.pluginManager.registerEvents(this, DvZ.INSTANCE)
    }
    fun onLeave() {
        HandlerList.unregisterAll(this)
    }

    fun getPlayerTeam(player: Player) : TeamType?

    fun startNextPhase(): Boolean

    /**
     * Opens kit selection containing all available kits for the curr game phase menu without any restrictions
     * @return false when there is no menu to open during given game phase
     */
    fun fullKitSelectionMenu(player: Player): Boolean

}