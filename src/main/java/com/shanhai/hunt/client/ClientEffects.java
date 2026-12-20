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
 */
public final class ClientEffects {

    private static final int LIFETIME = 30;
    private static final List<FloatingNumber> NUMBERS = new ArrayList<>();

    private ClientEffects() {
    }

    private record FloatingNumber(double x, double y, double z, float damage, boolean heavy, int startTick) {
    }

    public static void onHitFeedback(S2CHitFeedbackPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        NUMBERS.add(new FloatingNumber(packet.x(), packet.y(), packet.z(), packet.damage(), packet.heavy(),
                (int) mc.level.getGameTime()));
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
            int rgb = number.heavy() ? 0xFFC93C : 0xF4F4F4;
            int color = (alpha << 24) | rgb;

            Component text = Component.literal(formatDamage(number.damage()));
            poseStack.pushPose();
            poseStack.translate(number.x() - cameraPos.x,
                    number.y() - cameraPos.y + age * 0.02F,
                    number.z() - cameraPos.z);
            poseStack.mulPose(cameraRotation);
            float scale = number.heavy() ? 0.032F : 0.024F;
            poseStack.scale(-scale, -scale, scale);
            Matrix4f matrix = poseStack.last().pose();
            font.drawInBatch(text, -font.width(text) / 2.0F, 0.0F, color, true, matrix, buffer,
                    Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
            poseStack.popPose();
        }
        buffer.endBatch();
    }

    private static String formatDamage(float damage) {
        if (Math.abs(damage - Math.round(damage)) < 0.05F) {
            return Integer.toString(Math.round(damage));
        }
        return String.format("%.1f", damage);
    }
}
