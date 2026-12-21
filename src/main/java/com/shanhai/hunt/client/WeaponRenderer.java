package com.shanhai.hunt.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatWeaponSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.RenderPlayerEvent;

/**
 * 非战斗态把武器渲染在角色背上。
 *
 * <p>用 {@link RenderPlayerEvent.Post} 拿到「实体脚底为原点」的 PoseStack，
 * 自己算朝向与倾斜，再用 {@link ItemDisplayContext#NONE}（无 display 变换）
 * 渲染同一个大剑模型——这样手持、背挂、HUD 三个尺度可以各自调。</p>
 */
public final class WeaponRenderer {

    /** 背挂整体缩放：模型 38 单位 × 0.9 ≈ 2.14 格，与第三人称手持一致 */
    private static final float BACK_SCALE = 0.90F;
    /** 模型中心在模型空间的 y（模型从 -6 到 32 单位） */
    private static final float MODEL_CENTER_Y = 13.0F / 16.0F;
    /** 距背部多远 */
    private static final double BACK_OFFSET = 0.17D;
    /** 斜挂角度（度） */
    private static final float TILT_Z = 38.0F;
    private static final float TILT_X = 8.0F;

    private WeaponRenderer() {
    }

    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        Player player = event.getEntity();
        if (player.isInvisible()) {
            return;
        }
        ItemStack stack = ClientWeaponSlot.weaponOf(player);
        if (stack.isEmpty()) {
            return;
        }
        if (isCombat(player)) {
            return; // 战斗态拿在手上，不重复渲染
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        ItemRenderer itemRenderer = mc.getItemRenderer();
        float partial = event.getPartialTick();
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        double rad = Math.toRadians(bodyYaw);

        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        // 背部中心：面朝方向的背面偏移（前进方向是 (-sin, 0, cos)）
        pose.translate(Math.sin(rad) * BACK_OFFSET, 0.98D, -Math.cos(rad) * BACK_OFFSET);
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        pose.mulPose(Axis.YP.rotationDegrees(180.0F));
        pose.mulPose(Axis.ZP.rotationDegrees(TILT_Z));
        pose.mulPose(Axis.XP.rotationDegrees(TILT_X));
        pose.translate(0.0D, -MODEL_CENTER_Y, 0.0D);
        pose.scale(BACK_SCALE, BACK_SCALE, BACK_SCALE);
        // ItemRenderer 在 renderStatic 内部会再 translate(-0.5) 把 0..1 的模型居中，这里先抵消
        pose.translate(0.5D, 0.5D, 0.5D);
        itemRenderer.renderStatic(stack, ItemDisplayContext.NONE, event.getPackedLight(),
                OverlayTexture.NO_OVERLAY, pose, event.getMultiBufferSource(), player.level(),
                player.getId());
        pose.popPose();
    }

    private static boolean isCombat(Player player) {
        ClientCombatState.PoseState state = ClientCombatState.poseState(player);
        return state != null && state.mode().isCombat() && state.action() != ActionType.STOW;
    }

    /** 供 HUD 复用：槽里的武器是否正在背挂 */
    public static boolean isSheathed(Player player) {
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        return slot != null && !slot.isEmpty() && !isCombat(player);
    }
}
