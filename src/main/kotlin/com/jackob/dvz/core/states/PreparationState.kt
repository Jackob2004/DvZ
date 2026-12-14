package com.jackob.dvz.core.states

import com.jackob.dvz.DvZ
import com.jackob.dvz.core.GameManager
import com.jackob.dvz.core.equipment.Compass
import com.jackob.dvz.core.handlers.GameplayMechanicsHandler
import com.jackob.dvz.core.handlers.LobbyRulesHandler
import com.jackob.dvz.core.handlers.LobbyStateHandler
import com.jackob.dvz.core.objects.DarknessManager
import com.jackob.dvz.core.objects.GoldVault
import com.jackob.dvz.core.objects.Team
import com.jackob.dvz.core.objects.ZombieArea
import com.jackob.dvz.core.statistics.GameInfo
import com.jackob.dvz.kits.Disguisable
import com.jackob.dvz.kits.KitType
import com.jackob.dvz.kits.KitsManager
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.storage.ConfigStorage
import com.jackob.dvz.storage.GameMap
import com.jackob.dvz.ui.PagerMenu
import com.jackob.dvz.ui.Sidebar
import com.jackob.dvz.util.TimeUnit
import com.jackob.dvz.util.async
import com.jackob.dvz.util.formatSeconds
import com.jackob.dvz.util.mm
import com.jackob.dvz.util.resetAll
import com.jackob.dvz.util.sync
import com.jackob.dvz.util.toPlayer
import com.jackob.dvz.util.withPrefix
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldguard.WorldGuard
import com.sk89q.worldguard.protection.managers.RegionManager
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet

class PreparationState(
    private val gameMap: GameMap,
    private val selectedKits: Map<UUID, KitType>,
    private val lobbyStateHandler: LobbyStateHandler,
    private val lobbyRulesHandler: LobbyRulesHandler,
    private val gameplayHandler: GameplayMechanicsHandler,
    private val goldVault: GoldVault,
    private val darknessManager: DarknessManager
) : GameState {

    private val dwarfTeam = Team(TeamType.DWARF)

    private val onlinePlayers = CopyOnWriteArraySet<Player>()

    private val dwarvenCompass = Compass(generateCompassLocations())

    private val gameStatusSidebar =
        Sidebar.create("<shadow:#000000:0.5><b><gradient:#1b4332:#2d6a4f:#74c69d>DWARVES VS ZOMBIES</gradient></b>") {
            line(4)
            line(3, " <#f59e0b><b>⛁</b> <#fde047>Gold:", " <white>0")
            line(2, " <#10b981><b>🪓</b> <#6ee7b7>Dwarves:", " <white>0")
            line(1, " <#9333ea><b>⌚</b> <#d8b4fe>Time:", " <white>0")
            line(0, "<gray>  ────────────────")
        }

    private val kitSelectionMenu = createKitSelectionMenu()

    private var countdownTask: BukkitTask? = null

    @Volatile
    private var countdownTimer: Int = ConfigStorage.PREPARATION_COUNTDOWN

    private val regionManager: RegionManager =
        WorldGuard.getInstance().platform.regionContainer.get(BukkitAdapter.adapt(gameMap.zombieSpawn.world))!!

    private val zombieArea = ZombieArea(regionManager)

    private fun startCountdown(): BukkitTask {
        return async(period = TimeUnit.SECONDS(1)) {
            with(gameStatusSidebar) {
                updateLine(3, " <white>${goldVault.getGoldAmount()}")
                updateLine(2, " <white>${dwarfTeam.getOnlineCount()}")
                updateLine(1, " <white>${countdownTimer.formatSeconds()}")
                sendSideBarUpdate(onlinePlayers)
            }

            countdownTimer--
            if (countdownTimer < 0) {
                sync {
                    startNextPhase()
                }
            }
        }
    }

    private fun generateCompassLocations(): List<Compass.NamedLocation> {
        val list = mutableListOf<Compass.NamedLocation>()
        list.add(Compass.NamedLocation("Goldmine", Material.GOLD_BLOCK, gameMap.goldmine))
        list.add(Compass.NamedLocation("Sawmill", Material.IRON_BARS, gameMap.sawmill))
        list.add(Compass.NamedLocation("Oil", Material.SPONGE, gameMap.oil))

        for ((idx, shrine) in gameMap.shrines.withIndex()) {
            list.add(Compass.NamedLocation("Shrine #${idx + 1}", Material.ENCHANTING_TABLE, shrine))
        }

        return list
    }

    override fun onEnter() {
        lobbyStateHandler.onKitSelectorOpen = kitSelectionMenu::open
        lobbyStateHandler.registerHandler(DvZ.INSTANCE)
        lobbyRulesHandler.registerHandler(DvZ.INSTANCE)
        gameplayHandler.registerHandler(DvZ.INSTANCE)
        dwarvenCompass.registerCompass()
        zombieArea.register(onlinePlayers)

        for ((uuid, kitType) in selectedKits) {
            uuid.toPlayer()?.let { player ->
                if (player.isOnline) {
                    addDwarf(player, kitType)
                }
            }
        }
        onlinePlayers.addAll(Bukkit.getOnlinePlayers())
        gameStatusSidebar.sendSidebar(onlinePlayers)

        Bukkit.broadcast(
            "<gray>Preparation phase has started, <dark_green>dwarfs prepare for battle!!!".withPrefix().mm()
        )
        gameMap.dwarfSpawn.world.playSound(gameMap.dwarfSpawn, Sound.ITEM_GOAT_HORN_SOUND_0, 1f, 1f)
        darknessManager.register(onlinePlayers)
        countdownTask = startCountdown()

        super.onEnter()
    }

    override fun onLeave() {
        onlinePlayers.forEach { player -> PagerMenu.safeDeactivate(player) }
        lobbyStateHandler.unregisterHandler()
        lobbyRulesHandler.unregisterHandler()
        gameplayHandler.unregisterHandler()
        darknessManager.unregister()
        onlinePlayers.clear()
        dwarvenCompass.unregisterCompass()
        zombieArea.unregister()

        super.onLeave()
    }

    override fun getPlayerTeam(player: Player): TeamType? {
        return if (isActiveDwarf(player)) TeamType.DWARF else null
    }

    private fun isActiveDwarf(player: Player): Boolean {
        return dwarfTeam.hasMember(player) && KitsManager.hasKit(player)
    }

    private fun lastActiveInRecruiting(player: Player): Boolean {
        return !dwarfTeam.hasMember(player) && selectedKits.containsKey(player.uniqueId)
    }

    private fun addDwarf(player: Player, kitType: KitType) {
        player.resetAll()
        dwarfTeam.addMember(player)
        player.teleport(gameMap.dwarfSpawn)
        KitsManager.setKit(player, kitType)
        player.inventory.addItem(dwarvenCompass.receiveItem())
    }

    private fun createKitSelectionMenu(
        predicate: (KitType) -> Boolean = { !it.isHero && it.team == TeamType.DWARF }
    ): PagerMenu {
        val basicDwarfKits = KitType.entries
            .filter { predicate(it) }
            .map { it.toItem() }

        return object : PagerMenu(basicDwarfKits, canDeactivate = true, title = "<gray><b>Select kit") {
            override fun handleClick(slot: Int, player: Player) {
                super.handleClick(slot, player)

                menu.getItem(slot)?.let { item ->
                    val keys = item.persistentDataContainer.keys
                    if (keys.isEmpty()) return@handleClick

                    KitType.getByKey(keys.first())?.let { type ->
                        addDwarf(player, type)
                    }
                }

            }
        }
    }

    private fun onDwarfDeath(player: Player) {
        player.addPotionEffect(PotionEffect(PotionEffectType.REGENERATION, 20 * 3, 3, false))
        player.playSound(player.location, Sound.ITEM_BOTTLE_FILL, 1f, 1f)

        val message = """
            <rainbow>Dwarf gods saved you from certain death
            <gray> Want to play as a <dark_red>zombie<reset> ?
            <gray> Type <u><white>/settings<reset><gray> to opt in to die in the coming plague
        """.trimIndent().mm()
        player.sendMessage(message)
    }

    private fun updatePlayerDisguise(player: Player) {
        val kit = KitsManager.getKit(player) as? Disguisable<*> ?: return

        kit.startDisguise(player)
    }

    override fun startNextPhase(): Boolean {
        if (countdownTask == null) return false
        if (countdownTask!!.isCancelled) return false

        countdownTask!!.cancel()
        GameManager.setGameState(
            AttackState(
                gameMap,
                lobbyStateHandler,
                lobbyRulesHandler,
                gameplayHandler,
                goldVault,
                darknessManager,
                dwarvenCompass,
                dwarfTeam,
                zombieArea,
                regionManager
            )
        )

        return true
    }

    override fun fullKitSelectionMenu(player: Player): Boolean {
        createKitSelectionMenu { it.team == TeamType.DWARF }.open(player)
        return true
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val player = event.player

        onlinePlayers.add(player)
        Team.refreshTeamVisibility(player)
        gameStatusSidebar.sendSidebar(listOf(player))
        updatePlayerDisguise(player)

        if (!isActiveDwarf(player)) {
            lobbyStateHandler.refreshToLobbyState(player)
        } else if (lastActiveInRecruiting(player)) {
            addDwarf(player, selectedKits[player.uniqueId]!!)
        } else {
            dwarfTeam.increaseOnlineCount()
        }
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        val player = event.player

        onlinePlayers.remove(player)
        if (isActiveDwarf(player)) {
            dwarfTeam.decreaseOnlineCount()
        }

        val kit = KitsManager.getKit(player) as? Disguisable<*> ?: return
        kit.stopDisguise(player)
    }

    @EventHandler(ignoreCancelled = true)
    fun onDamage(event: EntityDamageEvent) {
        val player = event.entity as? Player ?: return
        val wouldDied = player.health - event.finalDamage <= 0
        if (wouldDied) {
            event.isCancelled = true
            onDwarfDeath(player)
        }
    }

    @EventHandler
    fun onFoodLevelChange(event: FoodLevelChangeEvent) {
        event.foodLevel = 20
    }

    override fun produceGameInfo(): GameInfo {
        return GameInfo("Preparation", countdownTimer, null, dwarfTeam.getOnlineCount())
    }

}