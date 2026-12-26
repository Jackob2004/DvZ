package com.jackob.dvz.kits.dwarf.hero

import com.destroystokyo.paper.ParticleBuilder
import com.jackob.dvz.DvZ
import com.jackob.dvz.core.GameManager
import com.jackob.dvz.core.handlers.GameplayMechanicsHandler.Companion.UNPLACEABLE_KEY
import com.jackob.dvz.core.objects.AIZombieScheduler
import com.jackob.dvz.kits.BaseKit
import com.jackob.dvz.kits.Disguisable
import com.jackob.dvz.kits.KitsManager
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.util.*
import me.libraryaddict.disguise.disguisetypes.Disguise
import me.libraryaddict.disguise.disguisetypes.watchers.LivingWatcher
import org.bukkit.*
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.Vector
import java.util.*
import kotlin.random.Random

class Scout(internalName: String, owner: UUID, isHero: Boolean) : BaseKit(internalName, owner, isHero),
    Disguisable<LivingWatcher>, Listener {
    override val disguiseTemplate: Disguise = createPlayerDisguise("scout", "Scout") {}

    private val manaBank = ManaUtil(ownerId, 35, SCOUT_CHAIN_KEY)

    private var chainTask: BukkitTask? = null

    companion object {
        private val SCOUT_CHAIN_KEY = NamespacedKey(DvZ.INSTANCE, "dvz-scout-chain")

        private const val LAUNCH_CHAIN_COST = 200
        private const val CHAIN_FURY_COST = 800

        private const val CHAIN_RANGE = 30.0

        private val chain = createItem(Material.IRON_CHAIN) {
            name = "<b><gray>Scout's Chain"
            description = """
                Let's you launch chain that will pull you towards hit block
                or pull hit enemy towards you.
                It damages hit enemy on first collision.
               
                <gray><u>Abilities:
                <green>[L] <gray>-<white> Launch Chain <light_purple>[$LAUNCH_CHAIN_COST]
                <green>[R] <gray>-<white> Cancel Chain launch<light_purple>[0]
                <green>[SHIFT+R] <gray>-<white> Chain Fury <light_purple>[$CHAIN_FURY_COST]
            """

            persistentDataContainer.set(SCOUT_CHAIN_KEY, PersistentDataType.BOOLEAN, true)
            persistentDataContainer.set(ManaUtil.MANA_ITEM, PersistentDataType.BOOLEAN, true)
            persistentDataContainer.set(UNPLACEABLE_KEY, PersistentDataType.BOOLEAN, true)
        }

        private val chainParticles = Particle.DUST.builder()
            .data(Particle.DustOptions(Color.fromRGB(210, 216, 224), 0.9f))
            .count(1)
            .extra(0.0)


        private val bloodParticles = Particle.BLOCK.builder()
            .data(Material.REDSTONE_BLOCK.createBlockData())
            .offset(0.5, 0.5, 0.5)
            .count(10)
            .extra(0.0)
    }

    override fun onActivate() {
        super.onActivate()
        DvZ.INSTANCE.server.pluginManager.registerEvents(this, DvZ.INSTANCE)
        val player = ownerId.toPlayer()!!

        startDisguise(player)
        player.inventory.addItem(chain)
    }

    override fun onDeactivate() {
        super.onDeactivate()
        val player = ownerId.toPlayer()!!
        HandlerList.unregisterAll(this)

        cancelChainLaunch(player)
        stopDisguise(player)
        manaBank.unregisterManaBank()
    }

    private fun launchChain(player: Player) {
        if (chainTask != null) return

        val dir = player.eyeLocation.direction.normalize()
        val location = player.eyeLocation.subtract(0.0, 0.5, 0.0)
        val world = player.world

        val entityResult = world.rayTraceEntities(location, dir, CHAIN_RANGE, 0.5) {
            it.type == AIZombieScheduler.MOB_TYPE ||
                    (it is Player && GameManager.getPlayerTeam(it) == TeamType.ZOMBIE && KitsManager.hasKit(it))
        }

        val hitEnemy = entityResult?.hitEntity as? LivingEntity
        if (hitEnemy != null) {
            launchAtEnemy(location, hitEnemy, player)
            return
        }

        val result = world.rayTraceBlocks(location, dir, CHAIN_RANGE, FluidCollisionMode.NEVER, true)
        val hitLoc = result?.hitBlock?.location ?: return

        launchAtBlock(location, dir, hitLoc, player)
    }

    private fun hasClearPath(startLoc: Location, direction: Vector, distance: Double): Boolean {
        val world = startLoc.world

        return world.rayTraceBlocks(startLoc, direction, distance, FluidCollisionMode.NEVER, true)?.hitBlock == null
    }

    private fun cancelChainLaunch(player: Player) {
        if (chainTask == null) return

        chainTask!!.cancel()
        chainTask = null
        player.removePotionEffect(PotionEffectType.SLOWNESS)
        player.removePotionEffect(PotionEffectType.SLOW_FALLING)
    }

    private fun launchAtBlock(startLoc: Location, dir: Vector, hitLoc: Location, player: Player) =
        player.withMana(manaBank, LAUNCH_CHAIN_COST) {
            val travelSpeed = 0.7
            var pullVector: Vector? = null
            var maxTime = hitLoc.distance(startLoc)
            var currLoc = startLoc
            var currDir = dir

            var time = 0.0
            var hitTarget = false

            playSound(startLoc, Sound.ITEM_CROSSBOW_SHOOT, 1.0f, 1.0f)
            addPotionEffect(PotionEffect(PotionEffectType.SLOWNESS, Int.MAX_VALUE, Int.MAX_VALUE))
            addPotionEffect(PotionEffect(PotionEffectType.SLOW_FALLING, Int.MAX_VALUE, Int.MAX_VALUE))

            chainTask = sync(period = TimeUnit.TICKS(1)) {

                if (!hitTarget) {
                    time += travelSpeed
                    hitTarget = time >= maxTime
                    drawLine(currLoc, currDir, time, chainParticles)

                    currLoc = eyeLocation.subtract(0.0, 0.5, 0.0)
                    currDir = hitLoc.toVector().subtract(currLoc.toVector()).normalize()
                    maxTime = hitLoc.distance(currLoc)

                    if (hitTarget && !hasClearPath(currLoc, currDir, maxTime - maxTime / 3)) {
                        playSound(startLoc, Sound.BLOCK_ANVIL_LAND, 1.0f, 1.0f)
                        cancelChainLaunch(this@withMana)

                        return@sync
                    } else if (hitTarget) {
                        pullVector = currDir.clone().multiply(travelSpeed)
                        removePotionEffect(PotionEffectType.SLOWNESS)
                    }
                    playSound(currLoc, Sound.BLOCK_CHAIN_FALL, 1.0f, 1.0f)
                } else {
                    time -= travelSpeed
                    velocity = pullVector!!
                    drawLine(currLoc.add(pullVector), currDir, time, chainParticles)
                    playSound(currLoc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 1.0f)
                }

                if (hitTarget && time <= 1.0) {
                    cancelChainLaunch(this@withMana)
                    velocity = Vector(0.0, 1.1, 0.0)
                }
            }
        }

    private fun launchAtEnemy(playerLoc: Location, enemy: LivingEntity, player: Player) =
        player.withMana(manaBank, LAUNCH_CHAIN_COST) {

            val travelSpeed = 0.7
            val playerLocVector = playerLoc.toVector()

            var enemyLoc = enemy.eyeLocation
            var maxTime = enemyLoc.distance(playerLoc)
            var dir = enemyLoc.toVector().subtract(playerLocVector).normalize()
            var time = 0.0
            var hitTarget = false
            var pullVector: Vector? = null

            val playerEnemy = enemy as? Player

            player.playSound(playerLoc, Sound.ITEM_CROSSBOW_SHOOT, 1.0f, 1.0f)
            player.addPotionEffect(PotionEffect(PotionEffectType.SLOWNESS, Int.MAX_VALUE, Int.MAX_VALUE))
            chainTask = sync(period = TimeUnit.TICKS(1)) {
                if (playerEnemy != null && !playerEnemy.isOnline) {
                    cancelChainLaunch(this@withMana)
                    return@sync
                }

                if (!hitTarget) {
                    time += travelSpeed
                    hitTarget = time >= maxTime
                    drawLine(playerLoc, dir, time, chainParticles)

                    enemyLoc = enemy.eyeLocation
                    maxTime = enemyLoc.distance(playerLoc)
                    dir = enemyLoc.toVector().subtract(playerLocVector).normalize()

                    if (hitTarget) {
                        removePotionEffect(PotionEffectType.SLOWNESS)
                        pullVector = dir.clone().multiply(travelSpeed).multiply(-1)
                        hitEnemyEffect(player, enemy)
                    }
                    playSound(playerLoc, Sound.BLOCK_CHAIN_FALL, 1.0f, 1.0f)
                } else {
                    enemy.velocity = pullVector!!
                    playSound(playerLoc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 1.0f)
                    time -= travelSpeed
                    drawLine(playerLoc, dir, time, chainParticles)
                }

                if (hitTarget && time <= 1.0) {
                    cancelChainLaunch(this@withMana)
                }
            }
        }


    private fun chainFuryEffect(player: Player) {
        if (chainTask != null) return

        player.withMana(manaBank, CHAIN_FURY_COST) {
            velocity = Vector(0.0, 1.0, 0.0)
            addPotionEffect(PotionEffect(PotionEffectType.SLOW_FALLING, 3 * 20, 1, false, false))

            sync(delay = TimeUnit.TICKS(10)) {
                val startLoc = location.add(0.0, 0.5, 0.0)
                val particle = Particle.FIREWORK.builder()
                    .count(1)
                    .extra(0.0)

                val maxTargets = 10
                val targets = ArrayList<LivingEntity>(maxTargets)
                for (e in getNearbyEntities(10.0, 10.0, 10.0)) {
                    if (e is Player && (GameManager.getPlayerTeam(e) == TeamType.DWARF || !KitsManager.hasKit(e))) continue
                    if (e !is Player && e.type != AIZombieScheduler.MOB_TYPE) continue

                    targets.add(e as LivingEntity)
                    if (targets.size >= maxTargets) break
                }

                sync(period = TimeUnit.TICKS(3)) {
                    if (targets.isEmpty()) {
                        cancel()
                        return@sync
                    }

                    val enemy = targets.removeLast()
                    val randomX = Random.nextDouble(-4.0, 4.0)
                    val randomZ = Random.nextDouble(-2.0, 6.0)
                    val randomY = Random.nextDouble(-4.0, 4.0)

                    val middle = startLoc.clone().add(randomX, randomZ, randomY)
                    playSound(startLoc, Sound.ITEM_CROSSBOW_SHOOT, 1.0f, 1.0f)
                    drawBezier(startLoc, middle, enemy.eyeLocation, particle)
                    hitEnemyEffect(player, enemy)
                }
            }
        }

    }

    private fun hitEnemyEffect(attacker: Player, enemy: LivingEntity) {
        enemy.damage(10.0, attacker)
        bloodParticles.location(enemy.location.add(0.0, 0.6, 0.0)).spawn()
    }

    private fun drawLine(location: Location, dir: Vector, maxTime: Double, particle: ParticleBuilder) {
        var time = 0.0

        while (time < maxTime) {
            time += 0.3
            val x = dir.x * time
            val y = dir.y * time
            val z = dir.z * time

            location.add(x, y, z)
            particle.location(location).spawn()
            location.subtract(x, y, z)
        }
    }

    private fun drawBezier(p0: Location, p1: Location, p2: Location, particle: ParticleBuilder) {
        var t = 0.0

        val location = Location(p0.world, 0.0, 0.0, 0.0)

        while (t <= 1.0) {
            val u = 1.0 - t
            val x = (u * u * p0.x) + (2 * u * t * p1.x) + (t * t * p2.x)
            val y = (u * u * p0.y) + (2 * u * t * p1.y) + (t * t * p2.y)
            val z = (u * u * p0.z) + (2 * u * t * p1.z) + (t * t * p2.z)

            location.x = x
            location.y = y
            location.z = z
            particle.location(location).spawn()

            t += 0.05
        }
    }

    @EventHandler
    fun onInteract(e: PlayerInteractEvent) {
        val player = e.player
        if (player.uniqueId != ownerId) return

        val leftItem = e.leftClickItem
        val rightItem = e.rightClickItem

        if (leftItem == chain) {
            launchChain(player)
        } else if (player.isSneaking && rightItem == chain) {
            chainFuryEffect(player)
        } else if (rightItem == chain) {
            cancelChainLaunch(player)
        }
    }

    @EventHandler
    fun onPlayerLeave(e: PlayerQuitEvent) {
        val player = e.player
        if (player.uniqueId != ownerId) return

        cancelChainLaunch(player)
    }


}
