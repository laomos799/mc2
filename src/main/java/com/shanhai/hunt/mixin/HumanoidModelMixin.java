package com.shanhai.hunt.mixin;

import com.shanhai.hunt.client.PlayerPoseHandler;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 全工程唯一一处 Mixin（仅客户端、仅动画）：
 * Forge 的 RenderPlayerEvent.Pre 触发于 setupAnim 之前，改 ModelPart 会被原版覆盖，
 * 所以在 setupAnim 末尾补上战斗姿势。不涉及按键、玩家列表或任何服务端逻辑。
 */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {

    @Inject(method = "setupAnim", at = @At("TAIL"), require = 0)
    private void shanhai$applyCombatPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                                         float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (entity instanceof Player player) {
            PlayerPoseHandler.applyThirdPerson((HumanoidModel<?>) (Object) this, player);
        }
    }
}
