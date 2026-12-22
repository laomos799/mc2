package com.shanhai.hunt.client;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.registry.ModEntities;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端注册：键位、实体渲染器、启动改键。
 */
@Mod.EventBusSubscriber(modid = ShanhaiHunt.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {

    private ClientSetup() {
    }

    @SubscribeEvent
    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        CombatKeybinds.register(event);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.TRAINING_DUMMY.get(), TrainingDummyRenderer::new);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ClientInputHandler.bootstrap();
            // 蓄力发光：0/1/2/3 阶切四套模型（predicate 由客户端 charge level 直接驱动）
            net.minecraft.client.renderer.item.ItemProperties.register(
                    com.shanhai.hunt.registry.ModItems.GREATSWORD.get(),
                    new net.minecraft.resources.ResourceLocation(ShanhaiHunt.MODID, "charge"),
                    (stack, level, entity, seed) -> ClientCombatState.chargeRatio(entity));
        });
    }
}
