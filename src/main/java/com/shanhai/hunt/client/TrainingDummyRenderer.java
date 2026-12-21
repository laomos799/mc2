package com.shanhai.hunt.client;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.entity.TrainingDummy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * 训练假人渲染：复用玩家的人形模型 + 一张自绘草人贴图（不替换玩家实体）。
 *
 * <p>额外加一层「受击白闪」：命中后用纯白贴图 + 半透明混合再渲染一遍模型，
 * 白闪强度按 hurtTime 衰减（{@link CombatTuning#HIT_FLASH_TICKS}）。</p>
 */
public class TrainingDummyRenderer extends MobRenderer<TrainingDummy, HumanoidModel<TrainingDummy>> {

    private static final ResourceLocation TEXTURE =
            new ResourceLocation(ShanhaiHunt.MODID, "textures/entity/training_dummy.png");
    private static final ResourceLocation WHITE =
            new ResourceLocation(ShanhaiHunt.MODID, "textures/entity/white.png");

    public TrainingDummyRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        this.addLayer(new HitFlashLayer(this));
    }

    @Override
    public ResourceLocation getTextureLocation(TrainingDummy entity) {
        return TEXTURE;
    }

    /** 受击白闪层 */
    private static final class HitFlashLayer extends RenderLayer<TrainingDummy, HumanoidModel<TrainingDummy>> {

        private HitFlashLayer(net.minecraft.client.renderer.entity.RenderLayerParent<TrainingDummy,
                HumanoidModel<TrainingDummy>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffer, int light, TrainingDummy entity,
                           float limbSwing, float limbSwingAmount, float partialTicks, float ageInTicks,
                           float netHeadYaw, float headPitch) {
            if (entity.hurtTime <= 0) {
                return;
            }
            float ratio = Math.min(1.0F, entity.hurtTime / (float) Math.max(1, CombatTuning.HIT_FLASH_TICKS));
            this.getParentModel().renderToBuffer(pose, buffer.getBuffer(RenderType.entityTranslucent(WHITE)),
                    light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, ratio * 0.75F);
        }
    }
}
