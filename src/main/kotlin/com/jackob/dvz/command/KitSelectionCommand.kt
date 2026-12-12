package com.jackob.dvz.command

import com.jackob.dvz.core.GameManager
import com.jackob.dvz.kits.KitsManager
import com.jackob.dvz.util.mm
import com.jackob.dvz.util.withPrefix
import io.papermc.paper.command.brigadier.BasicCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.entity.Player

class KitSelectionCommand : BasicCommand {

    override fun execute(source: CommandSourceStack, args: Array<out String>) {
        val player = source.sender as? Player ?: return

        if (KitsManager.hasKit(player)) {
            player.sendMessage("<red> You already have a kit!".withPrefix().mm())
            return
        }
        if(!GameManager.openKitSelection(player)) {
            player.sendMessage("<red> There is no menu to open during this phase!".withPrefix().mm())
        }
    }

    override fun permission(): String {
        return "dvz.kit-select"
    }
}