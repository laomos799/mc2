package com.shanhai.hunt.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * S2C：命中反馈（伤害数字 + hitstop + 镜头震动 + 音效提示），由服务端在结算那一 tick 发出。
 *
 * @param attackerId   攻击者实体 id；只有攻击者本人吃 hitstop / 镜头震动，别人只看到数字
 * @param chargeLevel  蓄力等级（0 表示普通招式），用于伤害数字配色与音效分层
 * @param hitstop      客户端要冻结的 tick 数
 * @param parried      是否为完美格挡
 */
public record S2CHitFeedbackPacket(int attackerId, double x, double y, double z, float damage,
                                   boolean heavy, boolean parried, int chargeLevel, int hitstop) {

    public static void encode(S2CHitFeedbackPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.attackerId);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeFloat(msg.damage);
        buf.writeBoolean(msg.heavy);
        buf.writeBoolean(msg.parried);
        buf.writeByte(msg.chargeLevel);
        buf.writeByte(msg.hitstop);
    }

    public static S2CHitFeedbackPacket decode(FriendlyByteBuf buf) {
        return new S2CHitFeedbackPacket(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readBoolean(), buf.readBoolean(), buf.readByte(), buf.readByte());
    }
}
