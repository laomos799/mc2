package com.shanhai.hunt.network;

import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatMode;
import net.minecraft.network.FriendlyByteBuf;

/**
 * S2C：玩家战斗状态全量同步（服务端权威）。
 * 同一个包既回给自己（校正预测），也发给附近玩家（驱动他人姿势动画）。
 */
public record S2CCombatSyncPacket(int entityId,
                                  CombatMode mode,
                                  ActionType action,
                                  int actionStart,
                                  int chargeStart,
                                  int chargeLevel,
                                  float stamina,
                                  int comboStage,
                                  int comboHits,
                                  int lockTarget,
                                  int seq,
                                  boolean invulnerable,
                                  boolean parrying,
                                  float facingYaw,
                                  float moveYaw,
                                  boolean hyperArmor) {

    public static void encode(S2CCombatSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entityId);
        buf.writeEnum(msg.mode);
        buf.writeEnum(msg.action);
        buf.writeVarInt(msg.actionStart);
        buf.writeVarInt(msg.chargeStart);
        buf.writeByte(msg.chargeLevel);
        buf.writeFloat(msg.stamina);
        buf.writeByte(msg.comboStage);
        buf.writeVarInt(msg.comboHits);
        buf.writeVarInt(msg.lockTarget);
        buf.writeVarInt(msg.seq);
        buf.writeBoolean(msg.invulnerable);
        buf.writeBoolean(msg.parrying);
        buf.writeFloat(msg.facingYaw);
        buf.writeFloat(msg.moveYaw);
        buf.writeBoolean(msg.hyperArmor);
    }

    public static S2CCombatSyncPacket decode(FriendlyByteBuf buf) {
        return new S2CCombatSyncPacket(buf.readVarInt(),
                buf.readEnum(CombatMode.class),
                buf.readEnum(ActionType.class),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readByte(),
                buf.readFloat(),
                buf.readByte(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readBoolean());
    }
}
