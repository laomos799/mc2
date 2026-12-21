package com.shanhai.hunt.network;

import com.shanhai.hunt.combat.InputAction;
import net.minecraft.network.FriendlyByteBuf;

/**
 * C2S：战斗输入意图。
 *
 * @param seq         客户端单调递增序号，服务端用它做回执与预测校正
 * @param targetIndex 1–9 选择锁定目标时的下标（-1 表示不指定）
 * @param hasMove     本次输入是否带位移方向（闪避 / 肩撞）
 * @param moveYaw     位移方向（Minecraft 世界 yaw，0 = +Z，顺时针为负）
 */
public record C2SCombatInputPacket(InputAction action, int seq, int targetIndex,
                                   boolean hasMove, float moveYaw) {

    public static C2SCombatInputPacket of(InputAction action, int seq, int targetIndex) {
        return new C2SCombatInputPacket(action, seq, targetIndex, false, 0.0F);
    }

    public static void encode(C2SCombatInputPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.action);
        buf.writeVarInt(msg.seq);
        buf.writeByte(msg.targetIndex);
        buf.writeBoolean(msg.hasMove);
        buf.writeFloat(msg.moveYaw);
    }

    public static C2SCombatInputPacket decode(FriendlyByteBuf buf) {
        return new C2SCombatInputPacket(buf.readEnum(InputAction.class), buf.readVarInt(), buf.readByte(),
                buf.readBoolean(), buf.readFloat());
    }
}
