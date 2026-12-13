package com.jackob.dvz.core.equipment

/**
 * @property isGeneric if true it doesn't belong to specific kit/kits
 */
enum class CustomItemType(val isGeneric: Boolean) {
    RADIANCE_SHROOM(true),
    RADIANCE_TORCH(true),
    WIGGLY_WRENCH(true),
    DWARVEN_COMPASS(false),
    MORTAR(true),
    SUPER_MORTAR(true),
    HEALING_ALE(true),
    PURIFYING_LEAF(true),
    EXPLOSIVE_CHARGE(false),
    DEATH_SCROLL(true),
    PORTAL_SCROLL(true),
}