package com.shanhai.hunt.inventory;

/**
 * 标记接口：由 {@code InventoryMenuMixin} 织入 {@link net.minecraft.world.inventory.InventoryMenu}。
 * 启动时用 {@code CombatSlotMarker.class.isAssignableFrom(InventoryMenu.class)} 自检
 * 战斗武器槽的 Mixin 是否真的生效（mixin 配置没注册时会是 false）。
 */
public interface CombatSlotMarker {
}
