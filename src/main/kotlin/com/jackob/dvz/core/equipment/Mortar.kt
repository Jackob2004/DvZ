package com.jackob.dvz.core.equipment

import com.jackob.dvz.core.GameManager
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.util.*
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.BlockType
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack

class Mortar : CustomItem(), Listener {

    override val item: ItemStack = createItem(Material.PINK_DYE) {
        name = "<b><gray>Mortar"
        description = """
           <b><white>[R] <reset>click on a block to strengthen walls around you.
           Breaking stronger block results in removing its first layer.
           Can be fully destroyed by explosion.
        """
        enchant(Enchantment.UNBREAKING, 10)
    }

    override val type: CustomItemType = CustomItemType.MORTAR

    private fun isWallBlock(blockType: Material): Boolean {
        return Tag.STONE_BRICKS.isTagged(blockType) || blockType == Material.COBBLESTONE || blockType == Material.STONE
    }

    @Suppress("UnstableApiUsage")
    private fun strengthenWalls(player: Player, clickedBlockLocation: Location) {
        val blocksAround = clickedBlockLocation.getSphere(3, false)
            .map { it.block }
            .filter { block ->
                isWallBlock(block.type)
            }
        val pluginManager = Bukkit.getPluginManager()

        for (block in blocksAround) {
            val blockBreakSimulate = BlockBreakEvent(block, player)
            pluginManager.callEvent(blockBreakSimulate)

            if (!blockBreakSimulate.isCancelled) {
                block.type = Material.PURPUR_BLOCK
            }
        }

        player.playSound(player.location, Sound.BLOCK_RESIN_BRICKS_HIT, 1f, 1f)
    }

    @EventHandler
    fun onItemClick(event: PlayerInteractEvent) {
        val block = event.clickedBlock ?: return
        val item = event.rightClickItem ?: return
        if (!isCustomItem(item)) return
        if (!isWallBlock(block.type)) return

        val player = event.player
        player.removeItem(item, 1)
        strengthenWalls(player, block.location)
    }

    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        if (GameManager.getPlayerTeam(event.player) != TeamType.ZOMBIE) return
        val block = event.block
        if (block.type != Material.PURPUR_BLOCK) return

        event.isCancelled = true
        block.type = Material.STONE_BRICKS
    }
}