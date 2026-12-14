package com.jackob.dvz.core.objects

import com.jackob.dvz.core.GameManager
import com.jackob.dvz.kits.TeamType
import com.jackob.dvz.util.TimeUnit
import com.jackob.dvz.util.isInRegion
import com.jackob.dvz.util.mm
import com.jackob.dvz.util.sync
import com.sk89q.worldguard.protection.managers.RegionManager
import com.sk89q.worldguard.protection.regions.ProtectedRegion
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask

/**
 * Class responsible for managing effects in zombie-area region
 * @param regionManager region manager of the current game map
 */
class ZombieArea(regionManager: RegionManager) {

    private val zombieAreaRegion: ProtectedRegion = regionManager.getRegion("zombie-area")!!

    private var areaTask: BukkitTask? = null

    fun register(players: Collection<Player>) {
        require(areaTask == null) { "Area task already registered!" }

        areaTask = sync(period = TimeUnit.SECONDS(1)) {
            for (player in players) {
                if (GameManager.getPlayerTeam(player) != TeamType.DWARF) continue
                if (!player.isInRegion(zombieAreaRegion)) continue

                player.addPotionEffect(potionEffect)
                player.sendMessage("<dark_green>You entered infected area!".mm())
                player.playSound(player.location, Sound.EVENT_MOB_EFFECT_TRIAL_OMEN, 1f, 1f)
                particleEffect.location(player.location.add(0.0, 1.0, 0.0)).spawn()
            }
        }
    }

    fun unregister() {
        if (areaTask != null) {
            areaTask!!.cancel()
            areaTask = null
        }
    }

    companion object {
        private val potionEffect = PotionEffect(PotionEffectType.POISON, 15 * 20, 2, false, false)
        val particleEffect = Particle.TRIAL_OMEN.builder().extra(0.0).count(15).offset(1.0, 0.0, 1.0)
    }
}