package com.shanhai.hunt.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatMove;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.combat.GreatswordWeapon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;

/**
 * 第三人称 / 第一人称姿势。
 *
 * <p>Forge 的 {@link RenderPlayerEvent.Pre} 发生在实体模型 setupAnim 之前，
 * 直接改 ModelPart 会被原版覆盖；因此这里做两件事：</p>
 * <ol>
 *     <li>Pre 里设置手臂 ArmPose（Forge 事件层面的姿势提示）</li>
 *     <li>真正的 ModelPart 摆姿势由客户端 Mixin 在 HumanoidModel.setupAnim 末尾调用
 *     {@link #applyThirdPerson}</li>
 * </ol>
 *
 * <p>第二版补充：所有时间轴都走 {@link CombatFeel#animationTime(int)}，
 * 命中 hitstop 时姿势也会停住；其他玩家用同步下来的 facingYaw 做朝向补偿。</p>
 */
public final class PlayerPoseHandler {

    /** 拔刀/收刀动画长度，与招式表保持一致 */
    private static final float DRAW_TICKS = 8.0F;

    private PlayerPoseHandler() {
    }

    // ------------------------------------------------------------------
    // 第三人称
    // ------------------------------------------------------------------

    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        Player player = event.getEntity();
        ClientCombatState.PoseState state = ClientCombatState.poseState(player);
        if (state == null) {
            return;
        }
        HumanoidModel<?> model = event.getRenderer().getModel();
        if (state.action() == ActionType.BLOCK) {
            model.rightArmPose = HumanoidModel.ArmPose.BLOCK;
        } else if (state.mode().isCombat()) {
            model.rightArmPose = HumanoidModel.ArmPose.ITEM;
        }
    }

    /** 由 Mixin 在 HumanoidModel.setupAnim 末尾调用 */
    public static void applyThirdPerson(HumanoidModel<?> model, Player player) {
        ClientCombatState.PoseState state = ClientCombatState.poseState(player);
        if (state == null) {
            return;
        }
        if (!state.mode().isCombat() && state.action() != ActionType.STOW) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float phase = (CombatFeel.animationTime((int) mc.level.getGameTime()) - state.actionStart())
                + mc.getFrameTime();
        applyPose(model, state.action(), phase, state.chargeLevel());
        applyRemoteFacing(model, player, state);
    }

    /**
     * 其他玩家的身体朝向：服务端只同步了 facingYaw，没有同步 yBodyRot，
     * 这里把差值补到 body 的 yRot 上（head/arm 都是 body 的子节点，会一起转）。
     */
    private static void applyRemoteFacing(HumanoidModel<?> model, Player player,
                                          ClientCombatState.PoseState state) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && player.getUUID().equals(mc.player.getUUID())) {
            return;
        }
        ActionType action = state.action();
        if (!(action == ActionType.CHARGE || action == ActionType.IRON_BODY
                || action == ActionType.DODGE || action.isAttack())) {
            return;
        }
        float partial = mc.getFrameTime();
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        float delta = Mth.wrapDegrees(state.facingYaw() - bodyYaw);
        model.body.yRot += (float) Math.toRadians(delta);
    }

    private static void applyPose(HumanoidModel<?> model, ActionType action, float phase, int chargeLevel) {
        switch (action) {
            case CHARGE -> {
                // 双臂抬起、剑举过头顶，身体轻微后仰（不搞自定义骨骼/IK）
                model.rightArm.xRot = -2.10F - 0.12F * chargeLevel;
                model.rightArm.yRot = 0.30F;
                model.rightArm.zRot = -0.25F;
                model.leftArm.xRot = -2.25F;
                model.leftArm.yRot = -0.35F;
                model.leftArm.zRot = 0.20F;
                model.body.xRot = -0.12F;
                model.body.yRot = 0.0F;
                model.head.xRot = -0.20F;
            }
            case SPIN_SLASH -> {
                // 横扫：从右扫到左一次（前方约 180°），身体只轻微跟随，不整圈转身
                CombatMove move = GreatswordWeapon.INSTANCE.move(ActionType.SPIN_SLASH);
                float total = Math.max(1, move == null ? 30 : move.total());
                float k = Mth.clamp(phase / total, 0.0F, 1.0F);
                float sweep = -1.30F + 2.60F * ease(k);
                model.body.yRot = sweep * 0.16F;
                model.head.yRot = sweep * 0.08F;
                model.rightArm.xRot = -1.45F;
                model.rightArm.yRot = sweep * 0.65F;
                model.rightArm.zRot = -0.25F;
                model.leftArm.xRot = -1.30F;
                model.leftArm.yRot = sweep * 0.45F;
                model.leftArm.zRot = 0.25F;
            }
            case CHARGED_SLASH -> swing(model, ActionType.CHARGED_SLASH, phase, 1.0F);
            case IRON_BODY -> {
                // 肩撞：压缩身体、双臂回收、整体前倾，读起来像「整个人撞出去」
                float progress = Mth.clamp(phase / 10.0F, 0.0F, 1.0F);
                model.body.xRot = 0.35F + 0.25F * progress;
                model.head.xRot = -0.25F - 0.15F * progress;
                model.rightArm.xRot = -0.15F;
                model.rightArm.yRot = -0.35F;
                model.rightArm.zRot = -0.45F;
                model.leftArm.xRot = -0.15F;
                model.leftArm.yRot = 0.35F;
                model.leftArm.zRot = 0.45F;
            }
            case DODGE -> {
                // 闪避姿势在前半段最明显，结束前按缓动回 0，避免「腰一直歪着」
                float total = Math.max(1, CombatTuning.DODGE_TOTAL_TICKS);
                float k = Mth.clamp(phase / total, 0.0F, 1.0F);
                float amp = 1.0F - ease(k);
                model.body.xRot = 0.65F * amp;
                model.body.zRot = 0.20F * amp;
                model.body.yRot = 0.0F;
                model.head.xRot = 0.35F * amp;
                model.head.yRot = 0.0F;
                model.rightArm.xRot = -0.95F * amp;
                model.rightArm.zRot = -0.35F * amp;
                model.leftArm.xRot = -1.05F * amp;
                model.leftArm.zRot = 0.35F * amp;
            }
            case BLOCK -> {
                model.rightArm.xRot = -1.45F;
                model.rightArm.yRot = 0.35F;
                model.rightArm.zRot = -0.85F;
                model.leftArm.xRot = -1.35F;
                model.leftArm.yRot = -0.35F;
                model.leftArm.zRot = 0.95F;
                model.body.yRot = 0.10F;
            }
            case DRAW -> {
                float progress = Mth.clamp(phase / DRAW_TICKS, 0.0F, 1.0F);
                model.rightArm.xRot = Mth.lerp(progress, 0.95F, -0.45F);
                model.rightArm.yRot = Mth.lerp(progress, -0.65F, 0.12F);
                model.leftArm.xRot = Mth.lerp(progress, 0.75F, -0.55F);
                model.body.yRot = Mth.lerp(progress, 0.45F, 0.0F);
                model.head.yRot = Mth.lerp(progress, 0.30F, 0.0F);
            }
            case STOW -> {
                float progress = Mth.clamp(phase / DRAW_TICKS, 0.0F, 1.0F);
                model.rightArm.xRot = Mth.lerp(progress, -0.45F, 0.95F);
                model.rightArm.yRot = Mth.lerp(progress, 0.12F, -0.65F);
                model.leftArm.xRot = Mth.lerp(progress, -0.55F, 0.75F);
                model.body.yRot = Mth.lerp(progress, 0.0F, 0.45F);
                model.head.yRot = Mth.lerp(progress, 0.0F, 0.30F);
            }
            default -> {
                // 战斗待机：双手靠前握剑
                model.rightArm.xRot = -0.50F;
                model.rightArm.yRot = 0.14F;
                model.leftArm.xRot = -0.62F;
                model.leftArm.yRot = -0.10F;
            }
        }
    }

    private static void swing(HumanoidModel<?> model, ActionType action, float phase, float sign) {
        CombatMove move = GreatswordWeapon.INSTANCE.move(action);
        if (move == null) {
            return;
        }
        float windup = Math.max(1, move.windup());
        float active = Math.max(1, move.active());
        float recovery = Math.max(1, move.recovery());
        float hand;
        float body;
        if (phase < windup) {
            float k = ease(phase / windup);
            hand = Mth.lerp(k, -0.45F, -2.40F);
            body = Mth.lerp(k, 0.0F, -0.55F);
        } else if (phase < windup + active) {
            float k = (phase - windup) / active;
            hand = Mth.lerp(k, -2.40F, 0.85F);
            body = Mth.lerp(k, -0.55F, 0.55F);
        } else {
            float k = Mth.clamp((phase - windup - active) / recovery, 0.0F, 1.0F);
            hand = Mth.lerp(k, 0.85F, -0.45F);
            body = Mth.lerp(k, 0.55F, 0.0F);
        }
        model.rightArm.xRot = hand;
        model.rightArm.yRot = 0.15F * sign;
        model.rightArm.zRot = -0.10F * sign;
        model.leftArm.xRot = hand * 0.55F - 0.35F;
        model.leftArm.yRot = -0.20F * sign;
        model.body.yRot = body * sign;
        model.head.yRot = -body * sign * 0.45F;
    }

    private static float timeline(CombatMove move, float phase) {
        if (move == null) {
            return 0.0F;
        }
        int total = move.total();
        return Mth.clamp(phase / Math.max(1, total), 0.0F, 1.0F);
    }

    private static float ease(float value) {
        float clamped = Mth.clamp(value, 0.0F, 1.0F);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }

    // ------------------------------------------------------------------
    // 第一人称：只做武器姿态
    // ------------------------------------------------------------------

    public static void onRenderHand(RenderHandEvent event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        ClientCombatState.PoseState state = ClientCombatState.poseState(player);
        if (state == null) {
            return;
        }
        if (!state.mode().isCombat() && state.action() != ActionType.STOW) {
            return;
        }
        float phase = (CombatFeel.animationTime((int) mc.level.getGameTime()) - state.actionStart())
                + mc.getFrameTime();
        PoseStack poseStack = event.getPoseStack();
        switch (state.action()) {
            case CHARGE -> {
                float k = Mth.clamp(phase / 20.0F, 0.0F, 1.0F);
                poseStack.translate(0.04F, -0.10F * k, 0.05F);
                poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-18.0F * k));
                poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(12.0F * k));
            }
            case SPIN_SLASH, CHARGED_SLASH, IRON_BODY -> {
                CombatMove move = GreatswordWeapon.INSTANCE.move(state.action());
                if (move != null) {
                    float k = timeline(move, phase);
                    poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-35.0F * (float) Math.sin(k * Math.PI)));
                    poseStack.translate(0.0F, 0.0F, -0.08F * (float) Math.sin(k * Math.PI));
                }
            }
            case BLOCK -> {
                poseStack.translate(0.0F, 0.02F, -0.12F);
                poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-22.0F));
                poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-8.0F));
            }
            case DODGE -> {
                poseStack.translate(0.0F, -0.12F, 0.06F);
                poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(14.0F));
            }
            default -> {
            }
        }
    }
}
