package com.jackob.dvz.command

import com.jackob.dvz.core.GameManager
import com.jackob.dvz.util.mm
import com.jackob.dvz.util.withPrefix
import io.papermc.paper.command.brigadier.BasicCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.entity.Player

class PhaseSkipCommand : BasicCommand {

    override fun execute(source: CommandSourceStack, args: Array<out String>) {
        val player = source.sender as? Player ?: return

        if (GameManager.startNextPhase()) {
            player.sendMessage("<green> phase skipped successfully".withPrefix().mm())
        } else {
            player.sendMessage("<red> could not proceeded with the next phase!".withPrefix().mm())
        }
    }

    override fun permission(): String {
        return "dvz.skip-phase"
    }
}