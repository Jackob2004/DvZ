package com.jackob.dvz.storage

import com.jackob.dvz.DvZ
import org.bukkit.Bukkit
import org.bukkit.plugin.Plugin

object ConfigStorage {
    val REQUIRED_PLAYERS = DvZ.INSTANCE.config.getInt("required-players")
    val RECRUITING_COUNTDOWN = DvZ.INSTANCE.config.getInt("recruiting-countdown")
    val PREPARATION_COUNTDOWN = DvZ.INSTANCE.config.getInt("preparation-countdown")
    val MAP_CHANGE_TIME_LIMIT = DvZ.INSTANCE.config.getInt("map-change-time-limit")
    val PLAYERS_PER_HERO = DvZ.INSTANCE.config.getInt("players-per-hero")
    val HERO_SELECT_TIME = DvZ.INSTANCE.config.getInt("hero-select-time")
    val RESTART_COUNTDOWN = DvZ.INSTANCE.config.getInt("restart-countdown")
    val GOLD_COLLECT_BASELINE = DvZ.INSTANCE.config.getInt("gold-collect-baseline")
    val ARMOR_REPAIR_COST = DvZ.INSTANCE.config.getInt("armor-repair-cost")
    val AI_ZOMBIE_MULTIPLIER = DvZ.INSTANCE.config.getDouble("ai-zombie-multiplier")
    val AI_ZOMBIE_HEALTH = DvZ.INSTANCE.config.getDouble("ai-zombie-health")
    val AI_ZOMBIE_DAMAGE = DvZ.INSTANCE.config.getDouble("ai-zombie-damage")
    val AI_ZOMBIE_SPEED = DvZ.INSTANCE.config.getDouble("ai-zombie-speed")
    val ZOMBIE_WAVE_INTERVAL = DvZ.INSTANCE.config.getInt("zombie-wave-interval")
    val SHRINE_BASE_HEALTH = DvZ.INSTANCE.config.getInt("shrine-base-health")

    fun registerSkinIfNeeded(plugin: Plugin, saveName: String, fileName: String) {
        val configPath = "disguise-skins-saved.$saveName"

        if (!plugin.config.getBoolean(configPath)) {
            plugin.logger.info("Registering custom skin '$fileName' as '$saveName'...")

            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "saveskin $saveName $fileName")

            plugin.config.set(configPath, true)
            plugin.saveConfig()

            plugin.logger.info("Skin generation sent to MineSkin.")
        }
    }
}