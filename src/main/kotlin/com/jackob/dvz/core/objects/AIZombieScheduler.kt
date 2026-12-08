package com.jackob.dvz.core.objects

import com.jackob.dvz.DvZ
import com.jackob.dvz.core.GameManager
import com.jackob.dvz.core.events.AIZombieSpawnEvent
import com.jackob.dvz.kits.KitsManager
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.storage.ConfigStorage
import com.jackob.dvz.util.CooldownUtil
import com.jackob.dvz.util.TimeUnit
import com.jackob.dvz.util.isInRegion
import com.jackob.dvz.util.sync
import com.sk89q.worldguard.protection.managers.RegionManager
import com.sk89q.worldguard.protection.regions.ProtectedRegion
import me.libraryaddict.disguise.DisguiseAPI
import me.libraryaddict.disguise.disguisetypes.DisguiseType
import me.libraryaddict.disguise.disguisetypes.MobDisguise
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.attribute.Attribute
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Vindicator
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityTargetEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask
import java.util.ArrayDeque
import java.util.Queue
import kotlin.math.sqrt

class AIZombieScheduler(private val onlinePlayers: Collection<Player>, regions: RegionManager) : Listener {

    private val zombieQueue: Queue<LivingEntity> = ArrayDeque(40 * spawningOperationsCap())

    private val spawnCooldowns = CooldownUtil(18_000)

    private var task: BukkitTask? = null

    private val zombieArea: ProtectedRegion = regions.getRegion("zombie-area")!!

    companion object {
        val MOB_TYPE = EntityType.VINDICATOR

        private val SPAWN_CORD_MODIFIERS: Array<DoubleArray> = arrayOf(
            doubleArrayOf(-3.0, 3.0),
            doubleArrayOf(-3.0, -3.0),
            doubleArrayOf(3.0, 3.0),
            doubleArrayOf(3.0, -3.0),
        )

        private const val BASE_OPERATIONS = 2
        private val MULTIPLIER = ConfigStorage.AI_ZOMBIE_MULTIPLIER
        private val potionEffect = PotionEffect(PotionEffectType.WEAKNESS, Int.MAX_VALUE, 1, false, false)
    }

    private fun spawningOperationsCap(): Int =
        BASE_OPERATIONS + (MULTIPLIER * sqrt(onlinePlayers.size.toDouble())).toInt()

    private fun spawnZombie(loc: Location): LivingEntity {
        val zombieDisguise = MobDisguise(DisguiseType.ZOMBIE)
        val watcher = zombieDisguise.watcher
        watcher.itemInMainHand = ItemStack(Material.WOODEN_SWORD)

        DisguiseAPI.disguiseNextEntity(zombieDisguise)

        val zombie = loc.world.spawn(loc, Vindicator::class.java) {
            it.apply {
                val healthVal = 40.0

                getAttribute(Attribute.MOVEMENT_SPEED)?.baseValue = 0.40
                getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = 0.35
                getAttribute(Attribute.MAX_HEALTH)?.baseValue = healthVal
                getAttribute(Attribute.FOLLOW_RANGE)?.baseValue = 25.0

                health = healthVal
                isPatrolLeader = false
                equipment.helmet = null
                canPickupItems = false
                addPotionEffect(potionEffect)
            }
        }

        return zombie
    }

    private fun spawnZombies(player: Player) {
        val loc = player.location
        val zombies = ArrayList<LivingEntity>(4)
        for (i in 0..3) {
            val updatedLoc = loc.clone().add(SPAWN_CORD_MODIFIERS[i][0], 0.0, SPAWN_CORD_MODIFIERS[i][1])
            zombies.add(spawnZombie(updatedLoc))
        }

        zombieQueue.addAll(zombies)
        Bukkit.getPluginManager().callEvent(AIZombieSpawnEvent(zombies, player))
    }

    private fun removeOldZombies() {
        val oldestZombie = zombieQueue.peek() ?: return
        if (oldestZombie.isValid && oldestZombie.ticksLived < TimeUnit.SECONDS(10)) return

        val zombiesToRemove = (30.0 * zombieQueue.size / 100).toInt()

        if (zombiesToRemove < 1) return

        for (i in 1..zombiesToRemove) {
            if (zombieQueue.isEmpty()) break

            val zombie = zombieQueue.remove()
            if (zombie.isValid) {
                zombie.remove()
            }
        }
    }

    fun startScheduling() {
        check(task == null) { "Scheduler cannot be started twice!" }

        DvZ.INSTANCE.server.pluginManager.registerEvents(this, DvZ.INSTANCE)

        val spawningRange = 10.0
        val cleanupInterval = 12
        val spawningInterval = 4
        val operationsCap = spawningOperationsCap()

        var cleanupTimer = 0
        var spawningTimer = 0
        var operations = 0

        task = sync(period = TimeUnit.SECONDS(1)) {
            for (player in onlinePlayers) {
                if (operations >= operationsCap) break

                val kit = KitsManager.getKit(player) ?: continue
                if (kit.aiZombieEnabled != true) continue
                if (spawnCooldowns.isOnCooldownSafe(player)) continue
                if (player.isInRegion(zombieArea)) continue

                val anyDwarfNearby = player.getNearbyEntities(spawningRange, spawningRange, spawningRange)
                    .any { it is Player && GameManager.getPlayerTeam(it) == TeamType.DWARF }

                if (anyDwarfNearby) {
                    spawnZombies(player)
                    spawnCooldowns.putOnCooldown(player)
                    operations++
                }
            }
            cleanupTimer++
            spawningTimer++

            if (cleanupTimer >= cleanupInterval) {
                cleanupTimer = 0
                removeOldZombies()
            }

            if (spawningTimer >= spawningInterval) {
                spawningTimer = 0
                operations = 0
            }
        }
    }

    fun stopScheduling() {
        task?.cancel()
        task = null
        HandlerList.unregisterAll(this)
    }

    fun getZombieCollection(): Collection<LivingEntity> = zombieQueue

    @EventHandler
    fun onZombieTarget(event: EntityTargetEvent) {
        if (event.entity.type != MOB_TYPE) return

        val target = event.target as? Player ?: return
        if (GameManager.getPlayerTeam(target) == TeamType.DWARF && !target.hasPotionEffect(PotionEffectType.INVISIBILITY)) return

        event.isCancelled = true
    }

    @EventHandler
    fun onZombieDamage(e: EntityDamageByEntityEvent) {
        if (e.entity.type != MOB_TYPE) return

        val attacker = e.damageSource.causingEntity as? Player ?: return

        if (GameManager.getPlayerTeam(attacker) != TeamType.DWARF) {
            e.isCancelled = true
        }
    }

}