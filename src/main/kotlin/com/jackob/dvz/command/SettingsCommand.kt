package com.jackob.dvz.command

import com.jackob.dvz.core.PlayerSettingsManager
import io.papermc.paper.command.brigadier.BasicCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.entity.Player

class SettingsCommand : BasicCommand {
    override fun execute(source: CommandSourceStack, args: Array<out String>) {
        val player = source.sender as? Player ?: return
        PlayerSettingsManager.openSettingsMenu(player)
    }

}
