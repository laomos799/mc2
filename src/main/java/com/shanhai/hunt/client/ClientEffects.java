package com.shanhai.hunt.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhai.hunt.network.S2CHitFeedbackPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端命中反馈：世界空间漂浮伤害数字。
 *
 * <p>颜色按蓄力等级分层：白（普通）→ 蓝（1 阶）→ 金（2 阶）→ 橙（3 阶），
 * 重击是红金；完美格挡显示「弹反」。字号也随蓄力等级变大。</p>
 */
public final class ClientEffects {

    private static final int LIFETIME = 30;
    private static final List<FloatingNumber> NUMBERS = new ArrayList<>();

    private ClientEffects() {
    }

    private record FloatingNumber(double x, double y, double z, float damage, boolean heavy, boolean parried,
                                  int chargeLevel, int startTick) {
    }

    public static void onHitFeedback(S2CHitFeedbackPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        // 只有攻击者本人吃 hitstop / 镜头震动，其他人只看到伤害数字
        if (mc.player != null && packet.attackerId() == mc.player.getId()) {
            CombatFeel.onHit(packet);
        }
        NUMBERS.add(new FloatingNumber(packet.x(), packet.y(), packet.z(), packet.damage(), packet.heavy(),
                packet.parried(), packet.chargeLevel(), (int) mc.level.getGameTime()));
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            NUMBERS.clear();
            return;
        }
        int now = (int) mc.level.getGameTime();
        NUMBERS.removeIf(number -> now - number.startTick() > LIFETIME);
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || NUMBERS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        Font font = mc.font;
        Vec3 cameraPos = event.getCamera().getPosition();
        Quaternionf cameraRotation = event.getCamera().rotation();
        int now = (int) mc.level.getGameTime();
        float partial = event.getPartialTick();
        PoseStack poseStack = event.getPoseStack();

        for (FloatingNumber number : NUMBERS) {
            float age = now - number.startTick() + partial;
            if (age < 0.0F || age > LIFETIME) {
                continue;
            }
            int alpha = (int) (255.0F * Math.max(0.0F, 1.0F - age / LIFETIME));
            int rgb = colorOf(number);
            int color = (alpha << 24) | rgb;

            Component text = Component.literal(number.parried() ? "弹反" : formatDamage(number.damage()));
            poseStack.pushPose();
            poseStack.translate(number.x() - cameraPos.x,
                    number.y() - cameraPos.y + age * 0.02F,
                    number.z() - cameraPos.z);
            poseStack.mulPose(cameraRotation);
            float scale = number.parried() ? 0.030F : scaleOf(number);
            poseStack.scale(-scale, -scale, scale);
            Matrix4f matrix = poseStack.last().pose();
            font.drawInBatch(text, -font.width(text) / 2.0F, 0.0F, color, true, matrix, buffer,
                    Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
            poseStack.popPose();
        }
        buffer.endBatch();
    }

    private static int colorOf(FloatingNumber number) {
        if (number.parried()) {
            return 0x9BE8FF;
        }
        return switch (number.chargeLevel()) {
            case 3 -> 0xFF8A2E;
            case 2 -> 0xFFD24A;
            case 1 -> 0x9BD7FF;
            default -> number.heavy() ? 0xFFC93C : 0xF4F4F4;
        };
    }

    private static float scaleOf(FloatingNumber number) {
        float base = number.heavy() ? 0.028F : 0.024F;
        return base * (1.0F + 0.22F * number.chargeLevel());
    }

    private static String formatDamage(float damage) {
        if (Math.abs(damage - Math.round(damage)) < 0.05F) {
            return Integer.toString(Math.round(damage));
        }
        return String.format("%.1f", damage);
    }
}
