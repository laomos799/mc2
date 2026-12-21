package com.shanhai.hunt.client;

import com.shanhai.hunt.combat.CombatWeaponSlot;
import com.shanhai.hunt.network.S2CWeaponSlotPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * 客户端武器槽视图：服务端发来的槽内容直接写回玩家实体的能力里，
 * 这样背挂渲染、Tab 判定、HUD 都读同一份数据。
 */
public final class ClientWeaponSlot {

    private ClientWeaponSlot() {
    }

    public static void onPacket(S2CWeaponSlotPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Entity entity = mc.level.getEntity(packet.entityId());
        if (!(entity instanceof Player player)) {
            return;
        }
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        if (slot != null) {
            slot.set(packet.stack());
        }
    }

    /** 本机玩家槽里的武器（HUD / Tab 判定用） */
    public static ItemStack localWeapon() {
        Minecraft mc = Minecraft.getInstance();
        return weaponOf(mc.player);
    }

    public static ItemStack weaponOf(@Nullable Player player) {
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        return slot == null ? ItemStack.EMPTY : slot.get();
    }

    public static boolean hasLocalWeapon() {
        CombatWeaponSlot slot = CombatWeaponSlot.get(Minecraft.getInstance().player);
        return slot != null && slot.holdsWeapon();
    }
}
