package com.jackob.dvz.core.states

import com.destroystokyo.paper.MaterialTags
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent
import com.jackob.dvz.DvZ
import com.jackob.dvz.core.GameManager
import com.jackob.dvz.core.PlayerSettingsManager
import com.jackob.dvz.core.equipment.Compass
import com.jackob.dvz.core.events.DwarfDeathEvent
import com.jackob.dvz.core.events.FallenShrineTickEvent
import com.jackob.dvz.core.events.GameOverEvent
import com.jackob.dvz.core.events.ShrineFallEvent
import com.jackob.dvz.core.events.ShrineTrespassEvent
import com.jackob.dvz.core.events.ZombieDeathEvent
import com.jackob.dvz.core.handlers.GameplayMechanicsHandler
import com.jackob.dvz.core.handlers.LobbyRulesHandler
import com.jackob.dvz.core.handlers.LobbyStateHandler
import com.jackob.dvz.core.objects.AIZombieScheduler
import com.jackob.dvz.core.objects.DarknessManager
import com.jackob.dvz.core.objects.GoldVault
import com.jackob.dvz.core.objects.ManaManger
import com.jackob.dvz.core.objects.Plague
import com.jackob.dvz.core.objects.RampageManager
import com.jackob.dvz.core.objects.ShrineManager
import com.jackob.dvz.core.objects.Team
import com.jackob.dvz.core.objects.TemporalShiftTask
import com.jackob.dvz.core.objects.WavesScheduler
import com.jackob.dvz.core.objects.ZombieArea
import com.jackob.dvz.core.statistics.GameInfo
import com.jackob.dvz.kits.Disguisable
import com.jackob.dvz.kits.KitType
import com.jackob.dvz.kits.KitsManager
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.kits.UpgradesManager
import com.jackob.dvz.kits.zombie.base.Creeper
import com.jackob.dvz.kits.zombie.base.Skeleton
import com.jackob.dvz.kits.zombie.base.Zombie
import com.jackob.dvz.storage.ConfigStorage
import com.jackob.dvz.storage.GameMap
import com.jackob.dvz.ui.PagerMenu
import com.jackob.dvz.ui.Sidebar
import com.jackob.dvz.ui.UpdatableMenu
import com.jackob.dvz.util.TimeUnit
import com.jackob.dvz.util.async
import com.jackob.dvz.util.createItem
import com.jackob.dvz.util.description
import com.jackob.dvz.util.formatSeconds
import com.jackob.dvz.util.leftClickItem
import com.jackob.dvz.util.mm
import com.jackob.dvz.util.name
import com.jackob.dvz.util.repair
import com.jackob.dvz.util.resetAll
import com.jackob.dvz.util.sync
import com.jackob.dvz.util.updateItem
import com.jackob.dvz.util.withPrefix
import com.sk89q.worldguard.protection.managers.RegionManager
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.block.Action
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.CopyOnWriteArraySet

class AttackState(
    private val gameMap: GameMap,
    private val lobbyStateHandler: LobbyStateHandler,
    private val lobbyRulesHandler: LobbyRulesHandler,
    private val gameplayHandler: GameplayMechanicsHandler,
    private val goldVault: GoldVault,
    private val darknessManager: DarknessManager,
    private val dwarvenCompass: Compass,
    private val dwarfTeam: Team,
    private val zombieArea: ZombieArea,
    regionManager: RegionManager,
) : GameState {

    private val zombieTeam = Team(TeamType.ZOMBIE)

    private val onlinePlayers = CopyOnWriteArraySet<Player>()

    @Volatile
    private var killedMonsters: Int = 0

    private val gameStatusSidebar =
        Sidebar.create("<shadow:#000000:0.5><b><gradient:#260002:#5c0005:#9e0006>DWARVES VS ZOMBIES</gradient></b>") {
            line(6)
            line(5, " <#f59e0b><b>⛁</b> <#fde047>Gold:", " <white>0")
            line(4, " <#10b981><b>🪓</b> <#6ee7b7>Dwarves:", " <white>0")
            line(3, " <#84cc16><b>☣</b> <#bef264>Zombies:", " <white>0")
            line(2, " <#dc2626><b>⚔</b> <#f87171>Killed monsters:", " <white>0")
            line(1, " <#9333ea><b>⌚</b> <#d8b4fe>Time:", " <white>0")
            line(0, "<gray>  ────────────────")
        }

    private val spectators = mutableSetOf<Player>()

    @Volatile
    private var timeElapsed: Int = 0

    private var counterTask: BukkitTask? = null

    private val zombieScheduler = AIZombieScheduler(onlinePlayers, regionManager)

    private val shrineManager =
        ShrineManager(
            gameMap.shrines.size,
            onlinePlayers,
            zombieScheduler.getZombieCollection(),
            gameMap.shrines,
            regionManager
        )

    private var currentZombieSpawn = gameMap.zombieSpawn

    private val temporalShiftTask = TemporalShiftTask(gameMap.zombieSpawn.world)

    private val rampageManager = RampageManager()

    private val manaManager = ManaManger()

    private val wavesScheduler = WavesScheduler(dwarfTeam)

    private var gameStopTask: BukkitTask? = null

    companion object {
        private val fallenShrineProtectionBuff = PotionEffect(PotionEffectType.RESISTANCE, 5 * 20, 10)
        private val fallenShrineStrengthBuff = PotionEffect(PotionEffectType.STRENGTH, 5 * 20, 10)
        private val fallenShrineDebuff = PotionEffect(PotionEffectType.POISON, 5 * 20, 1)
    }

    private fun runGameStopTask() {
        var timer = 60
        gameStopTask = sync(delay = TimeUnit.SECONDS(1), period = TimeUnit.SECONDS(1)) {
            timer--
            if (dwarfTeam.getOnlineCount() > 0) {
                cancel()
                gameStopTask = null
            } else if (timer <= 0) {
                handleLastDwarfDeath(0)
            }
        }
    }

    private fun startCounter(): BukkitTask {
        return async(period = TimeUnit.SECONDS(1)) {
            timeElapsed++
            with(gameStatusSidebar) {
                updateLine(5, " <white>${goldVault.getGoldAmount()}")
                updateLine(4, " <white>${dwarfTeam.getOnlineCount()}")
                updateLine(3, " <white>${zombieTeam.getOnlineCount()}")
                updateLine(2, " <white>${killedMonsters}")
                updateLine(1, " <white>${timeElapsed.formatSeconds()}")
                sendSideBarUpdate(onlinePlayers)
            }
        }
    }

    override fun onEnter() {
        lobbyStateHandler.onKitSelectorOpen = { player ->
            createKitSelectionMenu().open(player)
        }
        lobbyStateHandler.registerHandler(DvZ.INSTANCE)
        lobbyRulesHandler.registerHandler(DvZ.INSTANCE)
        gameplayHandler.registerHandler(DvZ.INSTANCE)
        dwarvenCompass.registerCompass()

        dwarfTeam.recalculateOnlineCount()
        onlinePlayers.addAll(Bukkit.getOnlinePlayers())
        gameStatusSidebar.sendSidebar(onlinePlayers)
        darknessManager.register(onlinePlayers)
        temporalShiftTask.startTask()
        zombieScheduler.startScheduling()
        rampageManager.register()
        manaManager.register()
        wavesScheduler.startScheduler()
        zombieArea.register(onlinePlayers)

        // start plague
        Bukkit.broadcast("<gray>Attack phase has started, <dark_red>zombies have been released!!!".withPrefix().mm())
        counterTask = startCounter()
        Plague(
            onlinePlayers.filter { dwarfTeam.hasMember(it) }.map { it.uniqueId },
            PlayerSettingsManager.getPlagueVolunteers(),
            ::convertDwarf
        )
        shrineManager.startShrineTicking()
        goldVault.canDirectlyDeposit = false
        dwarfTeam.onMemberQuit = ::handleLastDwarfDeath
        if (dwarfTeam.getOnlineCount() == 0) {
            runGameStopTask()
        }

        super.onEnter()
    }

    override fun onLeave() {
        lobbyStateHandler.unregisterHandler()
        lobbyRulesHandler.unregisterHandler()
        gameplayHandler.unregisterHandler()
        goldVault.unregisterVault()
        dwarvenCompass.unregisterCompass()
        rampageManager.unregister()
        manaManager.unregister()
        wavesScheduler.stopScheduler()
        zombieArea.unregister()

        darknessManager.unregister(true)
        temporalShiftTask.stopTask()
        zombieScheduler.stopScheduling()
        shrineManager.stopShrineTicking()
        counterTask?.cancel()
        counterTask = null
        onlinePlayers.clear()
        spectators.clear()
        gameStopTask?.cancel()

        super.onLeave()
    }

    override fun getPlayerTeam(player: Player): TeamType? {
        var type: TeamType? = null
        if (dwarfTeam.hasMember(player)) {
            type = TeamType.DWARF
        } else if (zombieTeam.hasMember(player)) {
            type = TeamType.ZOMBIE
        }

        return type
    }

    private fun convertDwarf(player: Player) {
        player.resetAll()
        dwarfTeam.removeMember(player)
        zombieTeam.addMember(player)
        KitsManager.unsetKit(player)
        KitsManager.setKit(player, KitType.ZOMBIE)
        manaManager.addPlayer(player, 1)
    }

    private fun refreshToAttackState(player: Player) {
        player.resetAll()

        player.gameMode = GameMode.ADVENTURE
        player.allowFlight = true
        player.isFlying = true
        player.isCollidable = false
        player.isInvisible = true
        onlinePlayers.forEach { if (it != player) it.hidePlayer(DvZ.INSTANCE, player) }
        spectators.add(player)
    }

    private fun selectKit(player: Player, kitType: KitType) {
        player.resetAll()
        onlinePlayers.forEach { if (it != player) it.showPlayer(DvZ.INSTANCE, player) }
        spectators.remove(player)
        player.teleport(currentZombieSpawn)
        KitsManager.setKit(player, kitType)
        manaManager.addPlayer(player)

        if (isNewPlayer(player)) {
            zombieTeam.addMember(player)
        }
    }

    private fun getUpgradesMenu(itemType: Material): Pair<UpgradesManager, String>? {
        var upgrades: UpgradesManager
        var upgradeMenuTitle: String

        when (itemType) {
            Material.ZOMBIE_SPAWN_EGG -> {
                upgrades = Zombie.ZombieListener.upgrades
                upgradeMenuTitle = "<dark_green>Zombie upgrades"
            }

            Material.SKELETON_SPAWN_EGG -> {
                upgrades = Skeleton.SkeletonListener.upgrades
                upgradeMenuTitle = "<dark_aqua>Skeleton upgrades"
            }

            Material.CREEPER_SPAWN_EGG -> {
                upgrades = Creeper.CreeperListener.upgrades
                upgradeMenuTitle = "<green>Creeper upgrades"
            }

            else -> return null
        }

        return Pair(upgrades, upgradeMenuTitle)
    }

    private fun createKitSelectionMenu(
        ignoreWavesScheduler: Boolean = false,
        predicate: (KitType) -> Boolean = { !it.isHero && it.team == TeamType.ZOMBIE }
    ): PagerMenu {
        val basicZombieKits = KitType.entries
            .filter { predicate(it) }
            .map { it.toItem() }.toMutableList()

        val zombieUpgrades = createItem(Material.ZOMBIE_SPAWN_EGG) {
            name = "<dark_green>Open zombie upgrades menu"
        }

        val skeletonUpgrades = createItem(Material.SKELETON_SPAWN_EGG) {
            name = "<dark_aqua>Open skeleton upgrades menu"
        }

        val creeperUpgrades = createItem(Material.CREEPER_SPAWN_EGG) {
            name = "<green>Open creeper upgrades menu"
        }

        if (!ignoreWavesScheduler) wavesScheduler.currentKit?.let {
            basicZombieKits.add(it)
        }

        return object : PagerMenu(basicZombieKits, canDeactivate = true, title = "<gray><b>Select kit") {
            init {
                menu.setItem(36, zombieUpgrades)
                menu.setItem(37, skeletonUpgrades)
                menu.setItem(38, creeperUpgrades)
            }

            override fun handleClick(slot: Int, player: Player) {
                super.handleClick(slot, player)

                menu.getItem(slot)?.let { item ->
                    val upgradesMenu = getUpgradesMenu(item.type)
                    if (upgradesMenu != null) {
                        upgradesMenu.first.addPlayer(player)
                        openUpgradesMenu(player, upgradesMenu.first, upgradesMenu.second)
                        return@handleClick
                    }

                    val keys = item.persistentDataContainer.keys
                    if (keys.isEmpty()) return@handleClick

                    KitType.getByKey(keys.first())?.let { type ->
                        if (!ignoreWavesScheduler && type.isHero && !wavesScheduler.anyPlaysAvailable()) {
                            player.sendMessage("<gray>This kit is no longer available")
                            return@handleClick
                        }
                        selectKit(player, type)
                        player.closeInventory()
                    }
                }

            }
        }
    }

    private fun getUpgrades(player: Player, upgrades: UpgradesManager): Pair<List<ItemStack>, Int>? {
        val applicableUpgradesData = upgrades.getApplicableUpgradesData(player) ?: return null
        val upgradeIcons = applicableUpgradesData.map {
            it.icon.updateItem {
                val info = """
                    
                    <i><gold> Upgrade level: <reset><gray>${it.upgradeLevel}
                    <i> Mana: <reset><gray>${it.manaCost}
                """.trimIndent()
                description += info
            }
            it.icon
        }

        val playerCurrMana = manaManager.getMana(player)!!

        return Pair(upgradeIcons, playerCurrMana)
    }

    private fun openUpgradesMenu(player: Player, upgrades: UpgradesManager, title: String) {
        val data = getUpgrades(player, upgrades) ?: return

        object : UpdatableMenu(2, data.first, title, "<dark_purple>Mana: ${data.second}") {
            override fun exitButtonAction(player: Player) {
                createKitSelectionMenu().open(player)
            }

            override fun handleClick(slot: Int, player: Player) {
                super.handleClick(slot, player)

                menu.getItem(slot)?.let { item ->
                    val container = item.persistentDataContainer
                    val cost = container.get(UpgradesManager.UPGRADE_COST_KEY, PersistentDataType.INTEGER)
                        ?: return@handleClick

                    if (!manaManager.consumeMana(player, cost)) {
                        player.playSound(player.location, Sound.ENTITY_WANDERING_TRADER_NO, 1f, 1f)
                        return@handleClick
                    }

                    val upgradeIdx = container.get(UpgradesManager.UPGRADE_KEY, PersistentDataType.INTEGER)!!
                    val upgradeLevel = container.get(UpgradesManager.UPGRADE_LEVEL_KEY, PersistentDataType.INTEGER)!!

                    upgrades.unlockUpgrade(player, upgradeIdx + upgradeLevel - 1)
                    val updatedData = getUpgrades(player, upgrades)

                    if (updatedData != null) {
                        this.updateMenu(updatedData.first, "<dark_purple>Mana: ${updatedData.second}")
                    } else {
                        player.closeInventory()
                        player.sendMessage("<green>All $title <green>has been unlocked".mm())
                    }
                    player.playSound(player.location, Sound.ENTITY_WANDERING_TRADER_YES, 1f, 1f)
                }
            }

        }.open(player)

    }

    private fun isActiveZombie(player: Player): Boolean = zombieTeam.hasMember(player) && KitsManager.hasKit(player)

    private fun isInactiveZombie(player: Player): Boolean = zombieTeam.hasMember(player)

    private fun isActiveDwarf(player: Player): Boolean = dwarfTeam.hasMember(player) && KitsManager.hasKit(player)

    private fun isNewPlayer(player: Player): Boolean = getPlayerTeam(player) == null

    private fun updatePlayerDisguise(player: Player) {
        val kit = KitsManager.getKit(player) as? Disguisable<*> ?: return

        kit.startDisguise(player)
    }

    private fun handleLastDwarfDeath(count: Int) {
        if (count != 0) return

        GameOverEvent(timeElapsed).callEvent()
        Bukkit.broadcast("<red>All dwarfs died!".mm())
        GameManager.setGameState(RestartState(lobbyStateHandler, lobbyRulesHandler))
    }

    override fun startNextPhase(): Boolean {
        GameOverEvent(timeElapsed).callEvent()
        GameManager.setGameState(RestartState(lobbyStateHandler, lobbyRulesHandler))
        return true
    }

    override fun fullKitSelectionMenu(player: Player): Boolean {
        createKitSelectionMenu(true) { it.team == TeamType.ZOMBIE }.open(player)
        return true
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val player = event.player

        onlinePlayers.add(player)
        Team.refreshTeamVisibility(player)
        gameStatusSidebar.sendSidebar(listOf(player))
        spectators.forEach { spectator -> player.hidePlayer(DvZ.INSTANCE, spectator) }
        updatePlayerDisguise(player)
        shrineManager.addViewer(player)

        if (isNewPlayer(player)) {
            lobbyStateHandler.refreshToLobbyState(player)
        } else if (isActiveDwarf(player)) {
            dwarfTeam.increaseOnlineCount()
        } else if (isActiveZombie(player)) {
            zombieTeam.increaseOnlineCount()
        } else {
            player.teleport(currentZombieSpawn)
            refreshToAttackState(player)
            zombieTeam.increaseOnlineCount()
        }
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        val player = event.player

        onlinePlayers.remove(player)
        spectators.remove(player)
        shrineManager.removeViewer(player)
        if (isActiveDwarf(player)) {
            dwarfTeam.decreaseOnlineCount()
        } else if (isActiveZombie(player) || isInactiveZombie(player)) {
            zombieTeam.decreaseOnlineCount()
        }

        val kit = KitsManager.getKit(player) as? Disguisable<*> ?: return
        kit.stopDisguise(player)
    }

    @EventHandler
    fun onPlayerDeath(event: PlayerDeathEvent) {
        val player = event.player
        val causingPlayer = event.damageSource.causingEntity as? Player

        if (isActiveDwarf(player)) {
            val killer = if (causingPlayer != null && isActiveZombie(causingPlayer)) causingPlayer else null
            Bukkit.getPluginManager().callEvent(DwarfDeathEvent(killer, player, timeElapsed))

            dwarfTeam.removeMember(player)
            zombieTeam.addMember(player)
        } else if (isActiveZombie(player)) {
            killedMonsters++

            causingPlayer?.takeIf { isActiveDwarf(it) }?.let {
                Bukkit.getPluginManager().callEvent(ZombieDeathEvent(it, player))
            }
        }

        KitsManager.unsetKit(player)
        event.drops.clear()
        event.droppedExp = 0
    }

    @EventHandler
    fun onPlayerRespawn(event: PlayerRespawnEvent) {
        event.respawnLocation = currentZombieSpawn
    }

    @EventHandler
    fun onPlayerPostRespawn(event: PlayerPostRespawnEvent) {
        refreshToAttackState(event.player)
    }

    @EventHandler
    fun onShrineFall(event: ShrineFallEvent) {
        Bukkit.broadcast("<red><b> Shrine ${event.shrineNumber.plus(1)} has fallen!!!".mm())
        // play global sound
        if (shrineManager.activateNextShrine()) {
            currentZombieSpawn = gameMap.shrines[event.shrineNumber]
        } else {
            GameOverEvent(timeElapsed).callEvent()
            Bukkit.broadcast("<dark_red><b> Zombies destroyed all shines the age of dwarves is over!!!!".mm())
            GameManager.setGameState(RestartState(lobbyStateHandler, lobbyRulesHandler))
        }
    }

    @EventHandler
    fun onShrineTrespass(event: ShrineTrespassEvent) {
        event.zombie.apply {
            sendMessage("<red><i>You entered shrine protected by dwarves gods!!!".mm())
            world.strikeLightningEffect(location)
            health = 0.0
        }
    }

    @EventHandler
    fun onFallenShrineTick(e: FallenShrineTickEvent) {
        e.dwarvesInside.forEach { it.addPotionEffect(fallenShrineDebuff) }
        e.zombiesInside.forEach {
            it.addPotionEffect(fallenShrineProtectionBuff)
            it.addPotionEffect(fallenShrineStrengthBuff)
        }
    }

    @EventHandler
    fun onSpectatorInteract(event: PlayerInteractEvent) {
        val player = event.player
        if (player.gameMode != GameMode.ADVENTURE) return

        if (event.action == Action.LEFT_CLICK_AIR) {
            createKitSelectionMenu().open(player)
        }

        event.isCancelled = true
    }

    @EventHandler
    fun onArmorRepair(e: PlayerInteractEvent) {
        val player = e.player
        if (!isActiveDwarf(player)) return
        val item = e.leftClickItem ?: return
        if (!MaterialTags.ARMOR.isTagged(item)) return
        val meta = item.itemMeta as? Damageable ?: return

        if (meta.damage <= 0) return
        if (!goldVault.makeWithdrawal(ConfigStorage.ARMOR_REPAIR_COST)) return

        if (item.repair(10)) {
            player.playSound(player.location, Sound.BLOCK_ANVIL_USE, 1f, 1f)
        }
    }

    @EventHandler
    fun onEntityDeath(e: EntityDeathEvent) {
        val attacker = e.damageSource.causingEntity as? Player

        if (e.entity.type == AIZombieScheduler.MOB_TYPE && attacker != null && isActiveDwarf(attacker)) {
            killedMonsters++
            Bukkit.getPluginManager().callEvent(ZombieDeathEvent(attacker, e.entity))
        }

        e.droppedExp = 0
        e.drops.clear()
    }

    @EventHandler
    fun onSpectatorAttack(event: EntityDamageByEntityEvent) {
        val damager = event.damager as? Player ?: return
        if (damager.gameMode != GameMode.ADVENTURE) return

        event.isCancelled = true
    }

    @EventHandler
    fun onSpectatorDamage(event: EntityDamageEvent) {
        val player = event.entity as? Player ?: return
        if (player.gameMode != GameMode.ADVENTURE) return

        event.isCancelled = true
    }

    @EventHandler
    fun onItemPickUp(event: EntityPickupItemEvent) {
        val player = event.entity as? Player ?: return
        if (GameManager.getPlayerTeam(player) != TeamType.ZOMBIE) return

        event.isCancelled = true
    }

    @EventHandler
    fun onItemDrop(e: PlayerDropItemEvent) {
        val player = e.player
        if (GameManager.getPlayerTeam(player) != TeamType.ZOMBIE) return

        e.isCancelled = true
    }

    @EventHandler
    fun onInventoryOpen(event: InventoryOpenEvent) {
        if (event.inventory.type == InventoryType.PLAYER) return

        val player = event.player as? Player ?: return
        if (!isActiveZombie(player)) return

        event.isCancelled = true
    }

    @EventHandler
    fun onFoodLevelChange(event: FoodLevelChangeEvent) {
        event.foodLevel = 20
    }

    override fun produceGameInfo(): GameInfo {
        val shrinesData = shrineManager.getShrinesData()
        return GameInfo(
            "Attack",
            timeElapsed,
            dwarves = dwarfTeam.getOnlineCount(),
            zombies = zombieTeam.getOnlineCount(),
            shrines = shrinesData.shrines,
            currShrine = shrinesData.currShrine,
            shrineHealth = shrinesData.health,
            shrineMaxHealth = shrinesData.maxHealth,
            shrineShielded = shrinesData.shielded,
        )
    }

}