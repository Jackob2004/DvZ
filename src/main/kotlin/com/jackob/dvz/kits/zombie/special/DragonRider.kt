package com.jackob.dvz.kits.zombie.special

import com.jackob.dvz.DvZ
import com.jackob.dvz.core.GameManager
import com.jackob.dvz.core.equipment.CustomItemType
import com.jackob.dvz.core.equipment.EquipmentRegister
import com.jackob.dvz.core.handlers.GameplayMechanicsHandler.Companion.UNPLACEABLE_KEY
import com.jackob.dvz.kits.BaseKit
import com.jackob.dvz.kits.Disguisable
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.util.CooldownUtil
import com.jackob.dvz.util.TimeUnit
import com.jackob.dvz.util.bezier
import com.jackob.dvz.util.createItem
import com.jackob.dvz.util.description
import com.jackob.dvz.util.enchant
import com.jackob.dvz.util.name
import com.jackob.dvz.util.rightClickItem
import com.jackob.dvz.util.sync
import com.jackob.dvz.util.toPlayer
import com.jackob.dvz.util.withCooldown
import me.libraryaddict.disguise.DisguiseAPI
import me.libraryaddict.disguise.disguisetypes.Disguise
import me.libraryaddict.disguise.disguisetypes.DisguiseType
import me.libraryaddict.disguise.disguisetypes.MobDisguise
import me.libraryaddict.disguise.disguisetypes.watchers.EnderDragonWatcher
import me.libraryaddict.disguise.disguisetypes.watchers.LivingWatcher
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.EnderCrystal
import org.bukkit.entity.EnderDragon
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDismountEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemHeldEvent
import org.bukkit.event.player.PlayerPickupArrowEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.Vector
import org.joml.Matrix4f
import java.util.UUID
import kotlin.math.max
import kotlin.random.Random

class DragonRider(internalName: String, owner: UUID, isHero: Boolean) : BaseKit(internalName, owner, isHero),
    Disguisable<LivingWatcher>, Listener {

    override val disguiseTemplate: Disguise = createPlayerDisguise("dragon", "Dragon Rider") {}

    override val aiZombieEnabled: Boolean = false

    private var dragonFlightTask: BukkitTask? = null

    private var flightTimer = MAX_FLIGHT_TIME

    private var dragonCtx: DragonContext? = null

    private var currAction = 0

    private val dragonActions: Array<DragonAction> = arrayOf(
        DragonAction.FlyAction(),
        DragonAction.WindBlowAction(),
        DragonAction.FireAction(),
        DragonAction.WingsAction(),
        DragonAction.MissileAction(),
    )

    companion object {
        private val dragonSummonItem = createItem(Material.DRAGON_HEAD) {
            name = "<b><dark_red>Summon Dragon"
            description = """
               Puts you on a Dragon and enables casting dragon spells.
               Changing slot activates given spell.
               
               Spells:
                <gray>* <white>Wind Blow<gray> - gives dragon speed boost.
                <gray>* <white>Fire<gray> - starts dragon fire breath, fire fragments linger for some time
                  <gray>setting enemies on fire.
                <gray>* <white>Wings<gray> - pushes you to the opposite direction you are looking
                  <gray>while dragon wings create massive air blows launching enemies to the sky.
                <gray>* <white>Missile<gray> - launches magic missile which explodes on block impact.
            """

            persistentDataContainer.set(UNPLACEABLE_KEY, PersistentDataType.BOOLEAN, true)
        }

        private val swordItem = createItem(Material.DIAMOND_SWORD) {
            name = "<b><red>Flamey Blade"
            enchant(Enchantment.UNBREAKING, 10)
            enchant(Enchantment.FIRE_ASPECT, 1)
        }

        private const val BASE_DRAGON_SPEED = 0.5
        private const val MAX_FLIGHT_TIME = 50 * 20
        private const val DAMAGE_RATE = 2 * 20
        private const val DEFAULT_ACTION_IDX = 0
        private const val DRAGON_SUMMON_COOLDOWN = 4

        private val dragonCooldown = CooldownUtil(DRAGON_SUMMON_COOLDOWN * 1000L)
    }

    override fun onActivate() {
        super.onActivate()

        val player = ownerId.toPlayer()!!
        startDisguise(player)

        player.inventory.addItem(swordItem, dragonSummonItem)
        DvZ.INSTANCE.server.pluginManager.registerEvents(this, DvZ.INSTANCE)
    }

    override fun onDeactivate() {
        super.onDeactivate()

        val player = ownerId.toPlayer()!!
        cancelFlightTask(false)
        dragonActions.forEach { it.clearUp() }
        stopDisguise(player)
        HandlerList.unregisterAll(this)
    }

    private fun cancelFlightTask(giveItems: Boolean = true) {
        if (dragonCtx == null) return

        dragonFlightTask?.cancel()
        dragonFlightTask = null

        with(dragonCtx!!) {
            seatVesel.remove()
            dragonVesel.remove()
            player.exp = 0f
        }

        if (giveItems) with(dragonCtx!!.player.inventory) {
            clear()
            addItem(swordItem, dragonSummonItem)
            setItem(17, EquipmentRegister.getItem(CustomItemType.DEATH_SCROLL)!!)
            setItem(8, EquipmentRegister.getItem(CustomItemType.PORTAL_SCROLL)!!)
        }

        dragonCtx = null
    }

    private fun summonDragon(player: Player) {
        val loc = player.location.add(0.0, 4.0, 0.0)

        val dragonDisguise = MobDisguise(DisguiseType.ENDER_DRAGON)

        DisguiseAPI.disguiseNextEntity(dragonDisguise)

        val dragonVesel = loc.world.spawn(loc, ArmorStand::class.java) {
            it.isInvulnerable = true
        }

        val seatVesel = loc.world.spawn(loc, ArmorStand::class.java) {
            it.isInvulnerable = true
            it.isCollidable = false
            it.isInvisible = true
            it.isMarker = true
        }
        dragonVesel.addPassenger(seatVesel)
        seatVesel.addPassenger(player)

        currAction = DEFAULT_ACTION_IDX
        dragonCtx = DragonContext(seatVesel, dragonVesel, dragonDisguise, 0.0, player)
        dragonFlightTask = startDragonTask()
        dragonActions[currAction].onActivate(dragonCtx!!)
        giveDragonActionIcons(player)
    }

    private fun giveDragonActionIcons(player: Player) {
        player.inventory.clear()
        player.inventory.heldItemSlot = 8

        for (i in 1..<dragonActions.size) {
            val action = dragonActions[i]
            player.inventory.setItem(i - 1, createItem(action.iconMaterial) {
                persistentDataContainer.set(UNPLACEABLE_KEY, PersistentDataType.BOOLEAN, true)
            })
        }
    }

    private fun startDragonTask(): BukkitTask {
        flightTimer = MAX_FLIGHT_TIME
        return sync(delay = TimeUnit.TICKS(5), period = TimeUnit.TICKS(1)) {
            val timeLeft = (flightTimer * 100 / MAX_FLIGHT_TIME / 100.0).toFloat()
            dragonCtx!!.player.exp = timeLeft

            flightTimer--

            if (!dragonActions[currAction].onTick(dragonCtx!!)) {
                currAction = DEFAULT_ACTION_IDX
                dragonActions[currAction].onActivate(dragonCtx!!)
            }

            if (flightTimer <= 0) {
                cancelFlightTask()
            }

        }
    }

    @EventHandler
    fun onItemClick(e: PlayerInteractEvent) {
        val player = e.player
        if (player.uniqueId != ownerId) return

        val item = e.rightClickItem
        if (item != dragonSummonItem) return

        player.withCooldown(dragonCooldown) {
            summonDragon(player)
        }
    }

    @EventHandler
    fun onInvUse(e: InventoryClickEvent) {
        val player = e.whoClicked as? Player ?: return
        if (player.uniqueId != ownerId) return
        if (dragonCtx == null) return

        e.isCancelled = true
    }

    @EventHandler
    fun onPlayerQuit(e: PlayerQuitEvent) {
        val player = e.player
        if (player.uniqueId != ownerId) return
        cancelFlightTask()
    }

    @EventHandler
    fun onItemPickUp(e: PlayerPickupArrowEvent) {
        val player = e.player
        if (player.uniqueId != ownerId) return
        if (dragonCtx == null) return
        e.isCancelled = true
    }

    @EventHandler
    fun onMeleeDamage(e: EntityDamageEvent) {
        if (dragonCtx == null) return
        val player = e.entity as? Player ?: return
        if (player != dragonCtx!!.player) return

        flightTimer = max(0, flightTimer - DAMAGE_RATE)
        e.damage = 0.0
    }

    @EventHandler
    fun onDismount(e: EntityDismountEvent) {
        val player = e.entity as? Player ?: return
        if (player.uniqueId != ownerId) return
        if (dragonCtx == null) return

        e.isCancelled = true
    }

    @EventHandler
    fun onSlotChange(e: PlayerItemHeldEvent) {
        val player = e.player
        if (player.uniqueId != ownerId) return
        if (dragonCtx == null) return

        val slot = e.newSlot + 1
        e.player.inventory.heldItemSlot = 8

        if (slot == currAction || slot !in 0..<dragonActions.size) return

        val material = dragonActions[slot].iconMaterial
        if (!player.hasCooldown(material)) {
            currAction = slot

            val action = dragonActions[currAction]
            action.onActivate(dragonCtx!!)
            player.setCooldown(material, action.cooldown)
        }
    }

    private data class DragonContext(
        val seatVesel: ArmorStand,
        val dragonVesel: ArmorStand,
        val dragonDisguise: MobDisguise,
        var speed: Double,
        val player: Player
    )

    private interface DragonAction {
        fun onActivate(dragonCtx: DragonContext)
        fun onTick(dragonCtx: DragonContext): Boolean

        fun clearUp() {}

        val iconMaterial: Material
        val cooldown: Int

        fun baseFlightTick(dragonCtx: DragonContext): Unit = with(dragonCtx) {
            val dir = player.eyeLocation.direction.normalize().multiply(speed)

            seatVesel.velocity = dir
            dragonVesel.velocity = dir
            dragonDisguise.watcher.apply {
                yawLock = player.yaw
                pitchLock = player.pitch
            }
        }

        class FlyAction : DragonAction {
            override fun onActivate(dragonCtx: DragonContext) {
                dragonCtx.speed = BASE_DRAGON_SPEED
                (dragonCtx.dragonDisguise.watcher as EnderDragonWatcher).phase = EnderDragon.Phase.CIRCLING.ordinal
            }

            override fun onTick(dragonCtx: DragonContext): Boolean {
                baseFlightTick(dragonCtx)

                return true
            }

            override val iconMaterial: Material = Material.AIR
            override val cooldown: Int = 0
        }

        class WindBlowAction : DragonAction {
            private var speedModifier: Double = 0.0
            private var lifeTime: Int = 0

            private var particles = Particle.CLOUD.builder().count(2).extra(0.0)
            private val up = Vector(0.0, 1.0, 0.0)

            override fun onActivate(dragonCtx: DragonContext): Unit = with(dragonCtx) {
                (dragonDisguise.watcher as EnderDragonWatcher).phase = EnderDragon.Phase.CHARGE_PLAYER.ordinal
                speedModifier = 1.0
                lifeTime = 5 * 20

                player.playSound(player.location, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1f)
            }

            override fun onTick(dragonCtx: DragonContext): Boolean = with(dragonCtx) {
                speed = BASE_DRAGON_SPEED + speedModifier
                baseFlightTick(this)

                val dir = player.eyeLocation.direction
                val crossProduct = dir.getCrossProduct(up).normalize().multiply(5)
                val loc1 = player.location.subtract(crossProduct)
                val loc2 = player.location.add(crossProduct)

                particles.location(loc1).spawn()
                particles.location(loc2).spawn()

                lifeTime--

                if (lifeTime % 20 == 0) {
                    speedModifier -= 0.2
                }

                return lifeTime > 0
            }

            override val iconMaterial: Material = Material.WIND_CHARGE
            override val cooldown: Int = 15 * 20
        }

        class FireAction : DragonAction {
            private var speedModifier: Double = 0.0
            private var lifeTime = 0

            private val fragments: ArrayDeque<FireFragment> = ArrayDeque()

            private val fragmentsTask: BukkitTask = sync(period = TimeUnit.TICKS(1)) {
                for (f in fragments) {
                    f.onTick()
                }

                while (fragments.isNotEmpty() && fragments.first().isDead()) {
                    fragments.removeFirst().remove()
                }
            }

            override fun clearUp() {
                fragmentsTask.cancel()
                fragments.forEach { it.remove() }
                fragments.clear()
            }

            override fun onActivate(dragonCtx: DragonContext) {
                (dragonCtx.dragonDisguise.watcher as EnderDragonWatcher).phase = EnderDragon.Phase.BREATH_ATTACK.ordinal
                speedModifier = -0.3
                lifeTime = 8 * 20
            }

            override fun onTick(dragonCtx: DragonContext): Boolean = with(dragonCtx) {
                speed = BASE_DRAGON_SPEED + speedModifier
                baseFlightTick(this)

                if (lifeTime % 10 == 0) {
                    player.playSound(player.location, Sound.ENTITY_ENDER_DRAGON_SHOOT, 1f, 1f)

                    val dir = player.eyeLocation.direction.normalize()
                    val location = player.location.add(dir.clone().multiply(6.5)).subtract(0.0, 1.5, 0.0)
                    fragments.add(FireFragment(location.world, location, dir.multiply(2.0)))
                }

                lifeTime--

                return lifeTime > 0
            }

            override val iconMaterial: Material = Material.FLINT_AND_STEEL
            override val cooldown: Int = 10 * 20

            private class FireFragment(world: World, spawnLoc: Location, dir: Vector) {
                private val fireParticle = Particle.FLAME.builder().count(1).extra(0.1)
                private val smokeParticle = Particle.SMOKE.builder().count(8).extra(0.0).offset(0.5, 0.0, 0.5)

                private val durationInTicks = 15 * 20
                private val peakParticles = 12
                private val k = 9.0
                private var elapsed = 0.0

                private var lightBlock: Location? = null
                private val visual: BlockDisplay = world.spawn(spawnLoc, BlockDisplay::class.java) {
                    it.block = Material.FIRE.createBlockData()
                    it.setTransformationMatrix(Matrix4f().translate(-0.5f, -1f, 0f))
                }

                private val body: ArmorStand = world.spawn(spawnLoc, ArmorStand::class.java) {
                    it.isInvisible = true
                    it.isInvulnerable = true
                    it.isSmall = true
                    it.setGravity(true)
                    it.velocity = dir
                    it.addPassenger(visual)
                }

                fun onTick() {
                    elapsed++

                    val t = elapsed / durationInTicks
                    val intensity = 1.0 / (1.0 + k * t)
                    val rawCount = (peakParticles * intensity).toInt()
                    val loc = body.location.add(0.0, 0.5, 0.0)
                    fireParticle.count(rawCount).location(loc).spawn()

                    if (elapsed >= durationInTicks) {
                        smokeParticle.location(loc).spawn()
                    }

                    if (elapsed.toInt() % 20 == 0) {
                        setEnemiesOnFire(loc)
                    }

                    if (lightBlock == null && body.isOnGround) {
                        val loc = body.location.add(0.0, 0.5, 0.0)
                        if (loc.block.type == Material.AIR) {
                            lightBlock = loc
                            lightBlock!!.block.type = Material.LIGHT
                        }
                    }
                }

                fun isDead() = elapsed >= durationInTicks

                fun remove() {
                    body.remove()
                    visual.remove()
                    lightBlock?.block?.type = Material.AIR
                }

                private fun setEnemiesOnFire(loc: Location) {
                    for (p in loc.getNearbyPlayers(3.0)) {
                        if (GameManager.getPlayerTeam(p) != TeamType.DWARF) continue
                        p.fireTicks = 10 * 20
                    }
                }
            }
        }

        class WingsAction : DragonAction {
            val particle = Particle.SWEEP_ATTACK.builder().count(5).extra(0.0).offset(1.5, 1.0, 1.5)
            val particle2 = Particle.CLOUD.builder().count(10).extra(0.0).offset(1.0, 1.0, 1.0)

            private var lifetime = 0

            private var speedModifier = 0.0

            private val up = Vector(0.0, 1.0, 0.0)
            override fun onActivate(dragonCtx: DragonContext) {
                (dragonCtx.dragonDisguise.watcher as EnderDragonWatcher).phase = EnderDragon.Phase.ROAR_BEFORE_ATTACK.ordinal
                lifetime = 3 * 20
                speedModifier = -0.6
            }

            private fun wingsEffect(player: Player) {
                var counter = 0
                val dir = player.eyeLocation.direction
                val crossProduct = dir.getCrossProduct(up).normalize().multiply(5)
                val loc1 = player.location.subtract(crossProduct)
                val loc2 = player.location.add(crossProduct)

                sync(period = TimeUnit.TICKS(1)) {
                    particle.location(loc1).spawn()
                    particle.location(loc2).spawn()
                    particle2.location(loc1).spawn()
                    particle2.location(loc2).spawn()

                    loc1.add(dir)
                    loc2.add(dir)

                    counter++
                    if (counter >= 25) {
                        cancel()
                        pushEnemies(loc1, loc2)
                    }
                }
            }

            private fun pushEnemies(loc1: Location, loc2: Location) {
                val vel = Vector(0.0, 1.5, 0.0)
                val enemies = loc1.getNearbyPlayers(10.0).toMutableSet()
                enemies.addAll(loc2.getNearbyPlayers(10.0))

                for (p in enemies) {
                    if (GameManager.getPlayerTeam(p) != TeamType.DWARF) continue
                    p.velocity = vel
                }
            }

            override fun onTick(dragonCtx: DragonContext): Boolean = with(dragonCtx) {
                speed = -0.2
                baseFlightTick(this)

                if (lifetime % 20 == 0) {
                    wingsEffect(player)
                }
                lifetime--

                return lifetime > 0
            }

            override val iconMaterial: Material = Material.ELYTRA

            override val cooldown: Int = 18 * 20
        }

        class MissileAction : DragonAction {

            private val flightParticle1 = Particle.DRIPPING_LAVA.builder().count(1).extra(0.0)
            private val flightParticle2 = Particle.SOUL_FIRE_FLAME.builder().count(5).extra(0.0).offset(0.1, 0.0, 0.1)
            private val explosionParticle1 =
                Particle.CAMPFIRE_COSY_SMOKE.builder().count(15).extra(0.1).offset(0.5, 0.5, 0.6)
            private val explosionParticle2 = Particle.LAVA.builder().count(15).extra(0.1).offset(0.5, 0.5, 0.6)

            override fun onActivate(dragonCtx: DragonContext) {}

            override fun onTick(dragonCtx: DragonContext): Boolean = with(dragonCtx) {
                val dir = player.eyeLocation.direction.normalize()
                val p0 = player.location

                val result = p0.world.rayTraceBlocks(p0, dir, 80.0, FluidCollisionMode.NEVER, true)
                val p2 = result?.hitBlock?.location ?: return false

                val mid = p0.toVector().getMidpoint(p2.toVector())
                val lift = (p0.distance(p2) * 0.3).coerceIn(2.0, 10.0)
                val p1 = mid.add(Vector(0.0, lift, 0.0)).toLocation(p0.world)
                val location = Location(p0.world, 0.0, 0.0, 0.0)
                var t = 0.0

                val headVisual = location.world.spawn(p0, EnderCrystal::class.java) {
                    it.isInvulnerable = true
                    it.isShowingBottom = false
                    it.beamTarget = p2
                }

                sync(period = TimeUnit.TICKS(1)) {
                    location.bezier(t, p0, p1, p2)

                    flightParticle1.location(location).spawn()
                    flightParticle2.location(location).spawn()
                    headVisual.teleport(location.subtract(0.0, 1.0, 0.0))

                    t += 0.01
                    if (t >= 1.0) {
                        cancel()
                        headVisual.remove()
                        explosionEffect(p2, player)
                    }
                }

                return false
            }

            private fun explosionEffect(loc: Location, source: Player) {
                loc.world.createExplosion(loc, 5f, true, true, source)
                val random = Random.nextDouble(-4.0, 4.0)
                val upVector = Vector(random, 1.3, random)
                for (p in loc.getNearbyPlayers(5.0)) {
                    if (GameManager.getPlayerTeam(p) != TeamType.DWARF) continue
                    p.fireTicks = 5 * 20
                    p.velocity = upVector
                    explosionParticle2.location(p.location).spawn()
                }

                var counter = 3
                loc.add(Vector(0.0, 1.0, 0.0))
                sync(delay = TimeUnit.TICKS(10), period = TimeUnit.SECONDS(1)) {

                    explosionParticle1.location(loc).spawn()
                    counter--
                    if (counter <= 0) {
                        cancel()
                    }
                }
            }

            override val iconMaterial: Material = Material.FIREWORK_ROCKET

            override val cooldown: Int = 20 * 20
        }

    }

}
