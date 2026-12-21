package com.shanhai.hunt.network;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.combat.CombatManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * 战斗网络通道：输入（C2S）、状态同步（S2C）、命中反馈（S2C）、武器槽（S2C）。
 */
public final class CombatNetwork {

    private static final String PROTOCOL = "2";

    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation(ShanhaiHunt.MODID, "combat"))
            .networkProtocolVersion(() -> PROTOCOL)
            .clientAcceptedVersions(PROTOCOL::equals)
            .serverAcceptedVersions(PROTOCOL::equals)
            .simpleChannel();

    private CombatNetwork() {
    }

    public static void register() {
        int id = 0;

        CHANNEL.messageBuilder(C2SCombatInputPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SCombatInputPacket::encode)
                .decoder(C2SCombatInputPacket::decode)
                .consumerMainThread((msg, ctx) -> {
                    if (ctx.get().getSender() != null) {
                        CombatManager.handleInput(ctx.get().getSender(), msg);
                    }
                    ctx.get().setPacketHandled(true);
                })
                .add();

        CHANNEL.messageBuilder(S2CCombatSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CCombatSyncPacket::encode)
                .decoder(S2CCombatSyncPacket::decode)
                .consumerMainThread((msg, ctx) -> {
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> com.shanhai.hunt.client.ClientCombatState.onSync(msg));
                    ctx.get().setPacketHandled(true);
                })
                .add();

        CHANNEL.messageBuilder(S2CHitFeedbackPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CHitFeedbackPacket::encode)
                .decoder(S2CHitFeedbackPacket::decode)
                .consumerMainThread((msg, ctx) -> {
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> com.shanhai.hunt.client.ClientEffects.onHitFeedback(msg));
                    ctx.get().setPacketHandled(true);
                })
                .add();

        CHANNEL.messageBuilder(S2CWeaponSlotPacket.class, id, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CWeaponSlotPacket::encode)
                .decoder(S2CWeaponSlotPacket::decode)
                .consumerMainThread((msg, ctx) -> {
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> com.shanhai.hunt.client.ClientWeaponSlot.onPacket(msg));
                    ctx.get().setPacketHandled(true);
                })
                .add();
    }
}
