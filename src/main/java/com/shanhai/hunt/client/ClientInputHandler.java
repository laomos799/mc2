package com.shanhai.hunt.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;

/**
 * 原版键位上下文的保存/归还，以及启动时的玩家列表改键。
 */
public final class ClientInputHandler {

    private static InputConstants.Key savedSprint;
    private static InputConstants.Key savedJump;
    private static InputConstants.Key savedShift;
    private static InputConstants.Key savedDrop;
    private static InputConstants.Key savedSwapOffhand;
    private static final InputConstants.Key[] SAVED_HOTBAR = new InputConstants.Key[9];
    private static boolean contextSwapped;

    private ClientInputHandler() {
    }

    /** 启动时把玩家列表迁到 P（Tab 让给战斗切换），无需 Mixin */
    public static void bootstrap() {
        Minecraft mc = Minecraft.getInstance();
        mc.options.keyPlayerList.setKey(CombatKeybinds.PLAYER_LIST_KEY);
        KeyMapping.resetMapping();
    }

    /** 进入战斗：解绑会被占用的原版键，避免同一按键触发原版行为 */
    public static void enterCombatContext() {
        Minecraft mc = Minecraft.getInstance();
        if (contextSwapped) {
            return;
        }
        contextSwapped = true;
        savedSprint = mc.options.keySprint.getKey();
        savedJump = mc.options.keyJump.getKey();
        savedShift = mc.options.keyShift.getKey();
        savedDrop = mc.options.keyDrop.getKey();
        savedSwapOffhand = mc.options.keySwapOffhand.getKey();

        mc.options.keySprint.setKey(InputConstants.UNKNOWN);
        mc.options.keyJump.setKey(InputConstants.UNKNOWN);
        mc.options.keyShift.setKey(InputConstants.UNKNOWN);
        mc.options.keyDrop.setKey(InputConstants.UNKNOWN);
        mc.options.keySwapOffhand.setKey(InputConstants.UNKNOWN);

        for (int i = 0; i < 9; i++) {
            SAVED_HOTBAR[i] = mc.options.keyHotbarSlots[i].getKey();
            mc.options.keyHotbarSlots[i].setKey(InputConstants.UNKNOWN);
        }
        KeyMapping.resetMapping();
    }

    /** 退出战斗：所有原版键位归还 */
    public static void exitCombatContext() {
        Minecraft mc = Minecraft.getInstance();
        if (!contextSwapped) {
            return;
        }
        contextSwapped = false;
        mc.options.keySprint.setKey(savedSprint);
        mc.options.keyJump.setKey(savedJump);
        mc.options.keyShift.setKey(savedShift);
        mc.options.keyDrop.setKey(savedDrop);
        mc.options.keySwapOffhand.setKey(savedSwapOffhand);
        for (int i = 0; i < 9; i++) {
            if (SAVED_HOTBAR[i] != null) {
                mc.options.keyHotbarSlots[i].setKey(SAVED_HOTBAR[i]);
            }
        }
        KeyMapping.resetMapping();
    }

    public static void reset() {
        exitCombatContext();
        ClientCombatState.resetAll();
    }

    /** 当前是否处于「战斗态原版键位被临时占用」状态 */
    public static boolean isContextSwapped() {
        return contextSwapped;
    }

    /** 战斗态固定快捷栏：进入战斗时锁住拔刀那一格 */
    public static void lockHotbar(LocalPlayer player) {
        ClientCombatState.setLockedSlot(player.getInventory().selected);
    }

    public static void forceSelectedSlot(LocalPlayer player) {
        int slot = ClientCombatState.getLockedSlot();
        if (slot < 0) {
            return;
        }
        Inventory inventory = player.getInventory();
        if (inventory.selected != slot) {
            inventory.selected = slot;
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(slot));
            }
        }
    }
}
