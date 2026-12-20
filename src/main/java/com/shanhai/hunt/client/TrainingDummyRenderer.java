package com.shanhai.hunt.client;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.entity.TrainingDummy;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * 训练假人渲染：复用玩家的人形模型 + 一张自绘草人贴图（不替换玩家实体）。
 */
public class TrainingDummyRenderer extends MobRenderer<TrainingDummy, HumanoidModel<TrainingDummy>> {

    private static final ResourceLocation TEXTURE =
            new ResourceLocation(ShanhaiHunt.MODID, "textures/entity/training_dummy.png");

    public TrainingDummyRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(TrainingDummy entity) {
        return TEXTURE;
    }
}
