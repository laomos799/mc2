package com.shanhai.hunt.client;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.inventory.CombatSlotLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.ContainerScreenEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端 Forge 事件：输入拦截、HUD、伤害数字、姿势、背挂武器、相机与背包槽背景。
 */
@Mod.EventBusSubscriber(modid = ShanhaiHunt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientEvents {

    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ClientCombatState.tick();
        ClientEffects.tick();
    }

    /** 战斗态禁止原版攻击/使用/拾取方块，右键左键都交给状态机 */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!ClientCombatState.MACHINE.mode.isCombat()) {
            return;
        }
        if (event.isPickBlock()) {
            event.setCanceled(true);
            ClientCombatState.toggleLock();
            return;
        }
        if (event.isAttack() || event.isUseItem()) {
            event.setCanceled(true);
        }
    }

    /** 1–9：战斗中用于切换锁定目标 */
    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        if (!ClientCombatState.MACHINE.mode.isCombat() || Minecraft.getInstance().screen != null) {
            return;
        }
        int key = event.getKey();
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) {
            ClientCombatState.onHotbarKey(key - GLFW.GLFW_KEY_1);
        }
    }

    /** 滚轮：锁定轮换 */
    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!ClientCombatState.MACHINE.mode.isCombat() || Minecraft.getInstance().screen != null) {
            return;
        }
        ClientCombatState.cycleLock(event.getScrollDelta() > 0.0D ? -1 : 1);
        event.setCanceled(true);
    }

    /** 战斗态不能挖方块 */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getSide().isClient() && ClientCombatState.MACHINE.mode.isCombat()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        CombatHud.render(event);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        ClientEffects.render(event);
    }

    @SubscribeEvent
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        PlayerPoseHandler.onRenderPlayerPre(event);
    }

    @SubscribeEvent
    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        WeaponRenderer.onRenderPlayerPost(event);
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        PlayerPoseHandler.onRenderHand(event);
    }

    /** 命中冻结的镜头震动 */
    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        CombatFeel.onCameraAngles(event);
    }

    /** 蓄力/释放的 FOV 冲击 */
    @SubscribeEvent
    public static void onComputeFov(ComputeFovModifierEvent event) {
        CombatFeel.onComputeFov(event);
    }

    /** 背包界面里给战斗武器槽画一个底框（槽位本身由 Mixin 加进 InventoryMenu） */
    @SubscribeEvent
    public static void onContainerBackground(ContainerScreenEvent.Render.Background event) {
        if (!(event.getContainerScreen() instanceof InventoryScreen screen)) {
            return;
        }
        AbstractContainerMenu menu = screen.getMenu();
        if (menu.slots.size() <= CombatSlotLayout.SLOT_INDEX) {
            return;
        }
        Slot slot = menu.slots.get(CombatSlotLayout.SLOT_INDEX);
        GuiGraphics graphics = event.getGuiGraphics();
        int x = screen.getGuiLeft() + slot.x;
        int y = screen.getGuiTop() + slot.y;
        graphics.fill(x - 1, y - 1, x + 17, y + 17, 0xFF8B8B8B);
        graphics.fill(x, y, x + 16, y + 16, 0xFF373737);
        // 左上角一个剑形标记，提示这是战斗武器槽
        graphics.fill(x + 1, y + 1, x + 4, y + 4, 0xFFC9A227);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientInputHandler.reset();
        CombatFeel.reset();
    }

    @SubscribeEvent
    public static void onClone(ClientPlayerNetworkEvent.Clone event) {
        ClientInputHandler.reset();
        CombatFeel.reset();
    }
}
