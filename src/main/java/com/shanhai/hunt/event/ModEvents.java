package com.shanhai.hunt.event;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.entity.TrainingDummy;
import com.shanhai.hunt.registry.ModEntities;
import com.shanhai.hunt.registry.ModItems;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 模组总线事件：实体属性注册、创造模式物品栏。
 */
@Mod.EventBusSubscriber(modid = ShanhaiHunt.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ModEvents {

    private ModEvents() {
    }

    @SubscribeEvent
    public static void onEntityAttributes(EntityAttributeCreationEvent event) {
        AttributeSupplier.Builder builder = TrainingDummy.createAttributes();
        event.put(ModEntities.TRAINING_DUMMY.get(), builder.build());
    }

    @SubscribeEvent
    public static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            event.accept(ModItems.GREATSWORD.get());
        }
    }
}
