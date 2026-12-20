package com.shanhai.hunt.client;

import com.shanhai.hunt.ShanhaiHunt;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端 Forge 事件：输入拦截、HUD、伤害数字、姿势。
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
    public static void onRenderHand(RenderHandEvent event) {
        PlayerPoseHandler.onRenderHand(event);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientInputHandler.reset();
    }

    @SubscribeEvent
    public static void onClone(ClientPlayerNetworkEvent.Clone event) {
        ClientInputHandler.reset();
    }
}
