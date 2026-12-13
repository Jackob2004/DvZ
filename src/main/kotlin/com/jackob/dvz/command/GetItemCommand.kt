package com.jackob.dvz.command

import com.jackob.dvz.core.equipment.CustomItemType
import com.jackob.dvz.core.equipment.EquipmentRegister
import io.papermc.paper.command.brigadier.BasicCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.entity.Player
import kotlin.text.startsWith

class GetItemCommand : BasicCommand {

    override fun execute(source: CommandSourceStack, args: Array<out String>) {
        val player = source.sender as? Player ?: return

        if (args.size != 1) return
        val itemType = runCatching { CustomItemType.valueOf(args[0].uppercase()) }.getOrNull() ?: return

        EquipmentRegister.getItem(itemType)?.let {
            EquipmentRegister.runOnReceive(itemType, player)
            player.inventory.addItem(it)
        }
    }

    override fun permission(): String? {
        return "dvz.item-get"
    }

    override fun suggest(source: CommandSourceStack, args: Array<out String>): Collection<String> {
        if (args.isEmpty()) {
            return EquipmentRegister.genericItems().map { it.name.lowercase() }
        }

        return EquipmentRegister.genericItems().map { it.name.lowercase() }
            .filter { it.startsWith(args[args.size - 1]) }
    }
}