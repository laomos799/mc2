package com.shanhai.hunt.inventory;

import com.shanhai.hunt.combat.ICombatWeapon;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 战斗武器槽：只接受 {@link ICombatWeapon}（第一版只有大剑），单格。
 */
public class CombatWeaponItemSlot extends Slot {

    public CombatWeaponItemSlot(Container container, int index, int x, int y) {
        super(container, index, x, y);
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        return stack.isEmpty() || stack.getItem() instanceof ICombatWeapon;
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public boolean mayPickup(Player player) {
        return true;
    }
}
