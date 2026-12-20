package com.shanhai.hunt.registry;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.entity.TrainingDummy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ShanhaiHunt.MODID);

    public static final RegistryObject<EntityType<TrainingDummy>> TRAINING_DUMMY = ENTITIES.register("training_dummy",
            () -> EntityType.Builder.<TrainingDummy>of(TrainingDummy::new, MobCategory.MISC)
                    .sized(0.7F, 1.95F)
                    .clientTrackingRange(10)
                    .build(new ResourceLocation(ShanhaiHunt.MODID, "training_dummy").toString()));

    private ModEntities() {
    }
}
