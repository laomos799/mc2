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
 * 生产环境（SRG 成员名）下的同一处动画注入。
 *
 * <p>本工程没有引入 Mixin 注解处理器生成 refmap（Gradle 8 + FG6 下注解处理器拿不到 official→srg 映射），
 * 因此用两个仅客户端、且互斥生效的 Mixin 覆盖两种环境：</p>
 * <ul>
 *     <li>{@link HumanoidModelMixin}：开发环境（official 名称）生效</li>
 *     <li>本类：生产 jar（SRG 名称 {@code m_6973_}）生效</li>
 * </ul>
 * <p>两边的注入都用 {@code require = 0}，互不匹配时只记一条日志，不会影响游戏启动；
 * 注入的是同一个 {@link PlayerPoseHandler#applyThirdPerson} 方法。</p>
 */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelSrgMixin {

    @Inject(method = "m_6973_(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At("TAIL"), remap = false, require = 0)
    private void shanhai$applyCombatPoseSrg(LivingEntity entity, float limbSwing, float limbSwingAmount,
                                            float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (entity instanceof Player player) {
            PlayerPoseHandler.applyThirdPerson((HumanoidModel<?>) (Object) this, player);
        }
    }
}
