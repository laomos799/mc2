package com.shanhai.hunt.client;

import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatStateMachine;
import com.shanhai.hunt.combat.CombatTuning;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RenderGuiEvent;

/**
 * 战斗 HUD：耐力条、连招段数、蓄力等级、锁定状态。
 */
public final class CombatHud {

    private CombatHud() {
    }

    public static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.options.hideGui) {
            return;
        }
        CombatStateMachine machine = ClientCombatState.MACHINE;
        if (!machine.mode.isCombat()) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = mc.font;
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        int now = (int) mc.level.getGameTime();

        // ---------- 耐力 ----------
        int barWidth = 182;
        int barHeight = 5;
        int barX = width / 2 - barWidth / 2;
        int barY = height - 34;
        graphics.fill(barX - 1, barY - 1, barX + barWidth + 1, barY + barHeight + 1, 0x90101010);
        float ratio = Mth.clamp(machine.stamina / CombatTuning.MAX_STAMINA, 0.0F, 1.0F);
        int staminaColor = ratio > 0.5F ? 0xFF6FD66F : ratio > 0.2F ? 0xFFE0C040 : 0xFFE05050;
        graphics.fill(barX, barY, barX + (int) (barWidth * ratio), barY + barHeight, staminaColor);

        // ---------- 连招 ----------
        if (machine.comboHits > 0 || machine.comboStage > 0) {
            Component combo = Component.translatable("hud.shanhai.combo", machine.comboStage, machine.comboHits);
            graphics.drawString(font, combo, width / 2 + 12, height / 2 + 8, 0xFFFFFFFF, true);
        }

        // ---------- 蓄力 ----------
        if (machine.action == ActionType.CHARGE) {
            int level = machine.computeChargeLevel(now);
            int chargeBarWidth = 80;
            int chargeBarX = width / 2 - chargeBarWidth / 2;
            int chargeBarY = height / 2 + 14;
            graphics.fill(chargeBarX - 1, chargeBarY - 1, chargeBarX + chargeBarWidth + 1, chargeBarY + 7, 0x90101010);
            float progress;
            if (level <= 0) {
                progress = machine.chargeTicks(now) / (float) CombatTuning.CHARGE_LEVEL_1;
            } else if (level == 1) {
                progress = machine.chargeTicks(now) / (float) CombatTuning.CHARGE_LEVEL_2;
            } else if (level == 2) {
                progress = machine.chargeTicks(now) / (float) CombatTuning.CHARGE_LEVEL_3;
            } else {
                progress = 1.0F;
            }
            progress = Mth.clamp(progress, 0.0F, 1.0F);
            int chargeColor = switch (level) {
                case 3 -> 0xFFFF9A2E;
                case 2 -> 0xFFFFD24A;
                case 1 -> 0xFF9BD7FF;
                default -> 0xFF7A7A7A;
            };
            graphics.fill(chargeBarX, chargeBarY, chargeBarX + (int) (chargeBarWidth * progress), chargeBarY + 6,
                    chargeColor);
            Component levelText = level > 0
                    ? Component.translatable("hud.shanhai.charge.level", level)
                    : Component.translatable("hud.shanhai.charge.none");
            graphics.drawString(font, levelText, chargeBarX, chargeBarY - 11, 0xFFFFFFFF, true);
        }

        // ---------- 锁定 ----------
        if (machine.lockTarget >= 0) {
            graphics.drawString(font, Component.translatable("hud.shanhai.locked"),
                    width / 2 + 12, height / 2 - 16, 0xFFFF8080, true);
        }

        // ---------- 状态角标 ----------
        String actionKey = "hud.shanhai.action." + machine.action.name().toLowerCase(java.util.Locale.ROOT);
        Component actionName = Component.translatable(actionKey);
        graphics.drawString(font, actionName, 6, 6, 0xFFE8E8E8, true);
        graphics.drawString(font, Component.translatable("hud.shanhai.stamina", (int) machine.stamina),
                6, 17, 0xFFB0B0B0, true);

        if (machine.isInvulnerable(now)) {
            graphics.drawString(font, Component.translatable("hud.shanhai.invulnerable"),
                    width / 2 - 28, height / 2 + 26, 0xFF9BD7FF, true);
        }
    }
}
