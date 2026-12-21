package com.shanhai.hunt.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

/**
 * S2C：战斗武器槽内容（用于背挂渲染、Tab 判定与 HUD）。
 *
 * <p>打开背包时的点击存取走原版容器同步；这个包负责「背包没打开」时的状态广播。</p>
 */
public record S2CWeaponSlotPacket(int entityId, ItemStack stack) {

    public static void encode(S2CWeaponSlotPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entityId);
        buf.writeItem(msg.stack);
    }

    public static S2CWeaponSlotPacket decode(FriendlyByteBuf buf) {
        return new S2CWeaponSlotPacket(buf.readVarInt(), buf.readItem());
    }
}
