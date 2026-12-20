package com.shanhai.hunt.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * S2C：命中反馈（伤害数字 + 音效提示），由服务端在结算那一 tick 发出。
 */
public record S2CHitFeedbackPacket(double x, double y, double z, float damage, boolean heavy, boolean parried) {

    public static void encode(S2CHitFeedbackPacket msg, FriendlyByteBuf buf) {
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeFloat(msg.damage);
        buf.writeBoolean(msg.heavy);
        buf.writeBoolean(msg.parried);
    }

    public static S2CHitFeedbackPacket decode(FriendlyByteBuf buf) {
        return new S2CHitFeedbackPacket(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readBoolean(), buf.readBoolean());
    }
}
