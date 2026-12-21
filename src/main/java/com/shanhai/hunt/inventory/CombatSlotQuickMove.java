package com.shanhai.hunt.inventory;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Shift 点击的战斗武器槽逻辑（dev 与 SRG 两个 Mixin 共用，避免复制两份）。
 *
 * <p>只处理两类情况，其余一律返回 {@code null} 交还原版：
 * <ol>
 *     <li>从武器槽 Shift 点击 → 放回背包</li>
 *     <li>从背包/快捷栏 Shift 点击战斗武器 → 优先放进武器槽</li>
 * </ol>
 */
public final class CombatSlotQuickMove {

    /** 由 Mixin 传入 {@code moveItemStackTo}（protected，不能直接在工具类里调） */
    public interface MoveFn {
        boolean move(ItemStack stack, int startIndex, int endIndex, boolean reverse);
    }

    private CombatSlotQuickMove() {
    }

    /** @return null 表示交给原版处理 */
    public static ItemStack handle(AbstractContainerMenu menu, Player player, int index, MoveFn mover) {
        int combatIndex = CombatSlotLayout.SLOT_INDEX;
        if (combatIndex >= menu.slots.size()) {
            return null;
        }
        if (index == combatIndex) {
            Slot slot = menu.slots.get(combatIndex);
            if (!slot.hasItem()) {
                return ItemStack.EMPTY;
            }
            ItemStack stack = slot.getItem();
            ItemStack copy = stack.copy();
            if (!mover.move(stack, 9, 45, false)) {
                return ItemStack.EMPTY;
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if (stack.getCount() == copy.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.onTake(player, stack);
            return copy;
        }

        if (index >= 9 && index < 45) {
            Slot source = menu.slots.get(index);
            ItemStack stack = source.getItem();
            if (!stack.isEmpty() && stack.getItem() instanceof com.shanhai.hunt.combat.ICombatWeapon
                    && !menu.slots.get(combatIndex).hasItem()) {
                ItemStack copy = stack.copy();
                if (!mover.move(stack, combatIndex, combatIndex + 1, false)) {
                    return ItemStack.EMPTY;
                }
                if (stack.isEmpty()) {
                    source.setByPlayer(ItemStack.EMPTY);
                } else {
                    source.setChanged();
                }
                if (stack.getCount() == copy.getCount()) {
                    return ItemStack.EMPTY;
                }
                source.onTake(player, stack);
                return copy;
            }
        }
        return null;
    }
}
