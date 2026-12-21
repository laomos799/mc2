package com.shanhai.hunt.inventory;

import com.shanhai.hunt.combat.CombatWeaponSlot;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 战斗武器槽的容器视图：真正存储放在玩家实体的 {@link CombatWeaponSlot} 能力里，
 * 这里只是给原版 {@link net.minecraft.world.inventory.Slot} 用的适配层。
 *
 * <p>这样点击、Shift 点击、拖拽、容器同步全部复用原版逻辑，不需要自己写网络点击处理。</p>
 */
public class CombatWeaponContainer implements Container {

    private final Player player;

    public CombatWeaponContainer(Player player) {
        this.player = player;
    }

    private CombatWeaponSlot slot() {
        return CombatWeaponSlot.get(player);
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        CombatWeaponSlot slot = slot();
        return slot == null || slot.isEmpty();
    }

    @Override
    public ItemStack getItem(int index) {
        CombatWeaponSlot slot = slot();
        return slot == null ? ItemStack.EMPTY : slot.get();
    }

    @Override
    public ItemStack removeItem(int index, int count) {
        CombatWeaponSlot slot = slot();
        if (slot == null || slot.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack current = slot.get();
        ItemStack taken = current.split(count);
        slot.set(current);
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int index) {
        CombatWeaponSlot slot = slot();
        if (slot == null || slot.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack current = slot.get();
        slot.set(ItemStack.EMPTY);
        return current;
    }

    @Override
    public void setItem(int index, ItemStack stack) {
        CombatWeaponSlot slot = slot();
        if (slot != null) {
            slot.set(stack);
        }
    }

    @Override
    public void setChanged() {
        CombatWeaponSlot slot = slot();
        if (slot != null) {
            slot.setChanged();
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        CombatWeaponSlot slot = slot();
        if (slot != null) {
            slot.set(ItemStack.EMPTY);
        }
    }
}
