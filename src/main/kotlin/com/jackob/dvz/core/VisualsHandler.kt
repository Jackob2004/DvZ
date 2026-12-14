package com.jackob.dvz.core

import com.jackob.dvz.DvZ
import com.jackob.dvz.core.events.ShrineFallEvent
import com.jackob.dvz.util.TimeUnit
import com.jackob.dvz.util.sync
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.entity.BlockDisplay
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.joml.Matrix4f
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * General handler responsible for only applying visual/sound effects on key game events
 */
class VisualsHandler() : Listener {

    fun register() {
        DvZ.INSTANCE.server.pluginManager.registerEvents(this, DvZ.INSTANCE)
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
    }


    @EventHandler
    fun onShrineFall(e: ShrineFallEvent) {
        shrineExplosionEffect(e.shrineLocation)
    }

    fun shrineExplosionEffect(location: Location) {
        val loc = location.clone().add(0.0, 8.0, 0.0)
        val world = loc.world
        val fragmentsCount = 30
        val offset = Math.PI * 2 / fragmentsCount
        val particle = Particle.WITCH.builder().extra(0.0).count(1)

        val animations = Array(2) {
            Array(fragmentsCount) {
                spawnExplosionFragment(loc, world)
            }
        }

        val explosionLightLoc = loc.clone()
        explosionLightLoc.pitch = 0f
        val explosionLight = spawnExplosionLight(explosionLightLoc, world)

        world.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 1)
        world.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, 4.0F, 1.0F);

        sync(delay = TimeUnit.SECONDS(1)) {
            explosionLight.setTransformationMatrix(Matrix4f().translation(0f, -10f, 0f).scale(2f, 50f, 2f))
        }

        var radius = 0.5
        sync(period = TimeUnit.TICKS(1)) {
            var time = 0.0
            for ((i, fragments) in animations.withIndex()) {
                for (f in fragments) {
                    val x = sin(time) * radius
                    val z = cos(time) * radius

                    when (i) {
                        0 -> loc.add(x, 0.0, z)
                        1 -> loc.add(x, z, 0.0)
                    }
                    f.teleport(loc)
                    particle.location(loc).spawn()
                    when (i) {
                        0 -> loc.subtract(x, 0.0, z)
                        1 -> loc.subtract(x, z, 0.0)
                    }

                    time += offset
                }
            }
            radius += 0.4

            if (radius >= 30) {
                cancel()
                animations.forEach { it.forEach { f -> f.remove() } }
                explosionLight.remove()
            }
        }
    }

    private fun spawnExplosionFragment(location: Location, world: World): BlockDisplay {
        return world.spawn(location, BlockDisplay::class.java) {
            val size = 0.8f
            val randomOffset = Random.nextDouble(90.0).toFloat()

            it.block = Material.CRYING_OBSIDIAN.createBlockData()
            it.setTransformationMatrix(
                Matrix4f().scale(size, size, size).rotateXYZ(randomOffset, randomOffset, randomOffset)
            )
            it.teleportDuration = 2
        }
    }

    private fun spawnExplosionLight(location: Location, world: World): BlockDisplay {
        return world.spawn(location, BlockDisplay::class.java) {
            it.block = Material.PURPLE_STAINED_GLASS.createBlockData()
            it.interpolationDelay = 0
            it.interpolationDuration = 50
        }
    }
}