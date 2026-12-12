package com.jackob.dvz.core

import com.jackob.dvz.DvZ
import com.jackob.dvz.ui.Menu
import com.jackob.dvz.util.createItem
import com.jackob.dvz.util.description
import com.jackob.dvz.util.enchant
import com.jackob.dvz.util.name
import kotlinx.serialization.Serializable
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import java.util.UUID

object PlayerSettingsManager : Listener {

    private val players: HashMap<UUID, PlayerSettings> = HashMap()

    init {
        DvZ.INSTANCE.server.pluginManager.registerEvents(this, DvZ.INSTANCE)
    }

    fun getPlagueVolunteers(): List<UUID> {
        return players.filter { it.value.isPlagueVolunteer }.map { it.key }
    }

    fun openSettingsMenu(player: Player) {
        val settings = players[player.uniqueId]!!
        val menu = Menu.create("Settings") {
            pattern(
                "EP_______",
                "_________",
            )

            button('P') {
                val isVolunteer = settings.isPlagueVolunteer
                val color = if (isVolunteer) "green" else "red"
                icon = createItem(Material.WOODEN_SWORD) {
                    name = "<${color}>Plague Volunteer"
                    description = """
                          Keep this setting on to be automatically chosen during plague to join the zombie team.
                    """
                    if (isVolunteer) enchant(Enchantment.UNBREAKING, 10)
                }
                onClick = {
                    player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1f, 1f)
                    players[player.uniqueId] = settings.copy(isPlagueVolunteer = !isVolunteer)
                    openSettingsMenu(player)
                }
            }

            button('E') {
                icon = createItem(Material.RED_STAINED_GLASS_PANE) {
                    name = "<red>Exit"
                }
                onClick = {
                    it.closeInventory()
                }
            }

            button('_') {}
        }

        player.openInventory(menu.inventory)
    }

    @EventHandler
    fun onPlayerJoin(e: PlayerJoinEvent) {
        // todo: fetch player settings from db
        val player = e.player
        if (!players.containsKey(player.uniqueId)) {
            players[player.uniqueId] = PlayerSettings()
        }
    }

    @Serializable
    data class PlayerSettings(
        val isPlagueVolunteer: Boolean = false
    )
}