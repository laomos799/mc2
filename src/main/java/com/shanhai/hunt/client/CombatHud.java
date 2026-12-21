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
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.RenderGuiEvent;

/**
 * 战斗 HUD：耐力、连段路线、可接招式、输入缓冲、蓄力等级、锁定、武器槽。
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

        renderWeaponSlot(graphics, player, width, height);

        // ---------- 耐力 ----------
        int barWidth = 182;
        int barHeight = 5;
        int barX = width / 2 - barWidth / 2;
        int barY = height - 34;
        graphics.fill(barX - 1, barY - 1, barX + barWidth + 1, barY + barHeight + 1, 0x90101010);
        float ratio = Mth.clamp(machine.stamina / CombatTuning.MAX_STAMINA, 0.0F, 1.0F);
        int staminaColor = ratio > 0.5F ? 0xFF6FD66F : ratio > 0.2F ? 0xFFE0C040 : 0xFFE05050;
        graphics.fill(barX, barY, barX + (int) (barWidth * ratio), barY + barHeight, staminaColor);

        // ---------- 连段路线 + 可接招式 ----------
        Component route = Component.translatable("hud.shanhai.route", machine.routeText());
        graphics.drawString(font, route, width / 2 - 120, height - 58, 0xFFE8E8E8, true);
        Component next = Component.translatable("hud.shanhai.next", machine.nextOptions(now));
        graphics.drawString(font, next, width / 2 - 120, height - 47, 0xFFAFAFAF, true);

        // ---------- 输入缓冲 ----------
        if (machine.hasBuffered(now)) {
            String buffered = machine.buffered() == null ? "" : machine.buffered().name();
            graphics.drawString(font, Component.translatable("hud.shanhai.buffered", buffered),
                    width / 2 + 12, height - 58, 0xFF9BD7FF, true);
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
            graphics.drawString(font, Component.translatable("hud.shanhai.charge.rooted"),
                    chargeBarX, chargeBarY + 9, 0xFFC0C0C0, true);
        }

        // ---------- 锁定 ----------
        if (machine.lockTarget >= 0) {
            graphics.drawString(font, Component.translatable("hud.shanhai.locked"),
                    width / 2 + 12, height / 2 - 16, 0xFFFF8080, true);
        }

        // ---------- 状态角标 ----------
        String actionKey = "hud.shanhai.action." + machine.action.name().toLowerCase(java.util.Locale.ROOT);
        graphics.drawString(font, Component.translatable(actionKey), 6, 6, 0xFFE8E8E8, true);
        graphics.drawString(font, Component.translatable("hud.shanhai.stamina", (int) machine.stamina),
                6, 17, 0xFFB0B0B0, true);
        graphics.drawString(font, Component.translatable("hud.shanhai.combo.chain", machine.routeText()),
                6, 28, 0xFF9BD7FF, true);

        if (machine.isHyperArmor(now)) {
            graphics.drawString(font, Component.translatable("hud.shanhai.hyper_armor"),
                    width / 2 - 24, height / 2 + 26, 0xFFFFC93C, true);
        }
        if (machine.isInvulnerable(now)) {
            graphics.drawString(font, Component.translatable("hud.shanhai.invulnerable"),
                    width / 2 - 28, height / 2 + 38, 0xFF9BD7FF, true);
        }
    }

    /**
     * 快捷栏左侧的专用武器槽：战斗中武器在主手，这里显示同一把武器，
     * 并把快捷栏里那一格盖住，视觉上「武器只在专用槽里」。
     */
    private static void renderWeaponSlot(GuiGraphics graphics, LocalPlayer player, int width, int height) {
        ItemStack stack = player.getMainHandItem();
        int hotbarX = width / 2 - 91;
        int hotbarY = height - 22;

        // 盖住当前选中的快捷栏物品（武器已经"移"到专用槽）
        int selected = player.getInventory().selected;
        graphics.fill(hotbarX + 3 + selected * 20, hotbarY + 3,
                hotbarX + 19 + selected * 20, hotbarY + 19, 0xFF2B2B2B);

        int slotX = hotbarX - 51;
        int slotY = hotbarY + 3;
        graphics.fill(slotX - 2, slotY - 2, slotX + 18, slotY + 18, 0xC0101010);
        graphics.fill(slotX - 2, slotY - 2, slotX + 18, slotY - 1, 0xFF8A7448);
        graphics.fill(slotX - 2, slotY + 17, slotX + 18, slotY + 18, 0xFF8A7448);
        graphics.fill(slotX - 2, slotY - 2, slotX - 1, slotY + 18, 0xFF8A7448);
        graphics.fill(slotX + 17, slotY - 2, slotX + 18, slotY + 18, 0xFF8A7448);
        graphics.renderItem(stack, slotX, slotY);
    }
}
