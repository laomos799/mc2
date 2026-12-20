package com.shanhai.hunt.event;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatManager;
import com.shanhai.hunt.combat.CombatStateMachine;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.combat.ServerCombatData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 服务端通用事件：tick 推进、战斗态禁止交互、闪避无敌、格挡减伤、完美格挡。
 */
@Mod.EventBusSubscriber(modid = ShanhaiHunt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CommonEvents {

    private CommonEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.getServer() != null) {
            CombatManager.tickServer(event.getServer());
        }
    }

    // ------------------------------------------------------------------
    // 战斗态禁止一切交互
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        if (CombatManager.inCombat(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onUseItemStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player player && CombatManager.inCombat(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        if (CombatManager.inCombat(event.getEntity())) {
            event.setNewSpeed(0.0F);
        }
    }

    // ------------------------------------------------------------------
    // 闪避无敌 / 格挡 / 完美格挡
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 只有「有攻击者」的伤害才被闪避无敌帧吃掉，摔落/溺水等环境伤害照常结算
        if (event.getSource().getEntity() == null && event.getSource().getDirectEntity() == null) {
            return;
        }
        ServerCombatData data = CombatManager.dataIfPresent(player);
        if (data == null) {
            return;
        }
        int now = (int) player.serverLevel().getGameTime();
        if (data.machine.isInvulnerable(now)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerCombatData data = CombatManager.dataIfPresent(player);
        if (data == null || !data.machine.mode.isCombat()) {
            return;
        }
        CombatStateMachine machine = data.machine;
        int now = (int) player.serverLevel().getGameTime();

        if (machine.action != ActionType.BLOCK) {
            return;
        }

        // 完美格挡：举盾 6 tick 内命中
        if (machine.isParryWindow(now)) {
            event.setCanceled(true);
            machine.spend(now, CombatTuning.PARRY_STAMINA_COST);
            player.level().playSound(null, player.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS,
                    1.0F, 1.6F);
            if (event.getSource().getDirectEntity() instanceof LivingEntity attacker) {
                attacker.knockback(0.6D, player.getX() - attacker.getX(), player.getZ() - attacker.getZ());
            }
            CombatManager.sync(player, data, now, true);
            return;
        }

        float amount = event.getAmount();
        float cost = amount * CombatTuning.BLOCK_STAMINA_PER_DAMAGE;
        if (machine.stamina >= cost) {
            machine.spend(now, cost);
            event.setAmount(amount * (1.0F - CombatTuning.BLOCK_DAMAGE_REDUCTION));
        } else {
            machine.guardBreak(now);
            event.setAmount(amount * CombatTuning.GUARD_BREAK_DAMAGE_MULTIPLIER);
            player.displayClientMessage(Component.translatable("message.shanhai.combat.guard_break"), true);
        }
        CombatManager.sync(player, data, now, true);
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CombatManager.onLogin(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CombatManager.forget(player);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerCombatData data = CombatManager.dataIfPresent(player);
            if (data != null) {
                data.machine.reset((int) player.serverLevel().getGameTime());
                data.machine.action = ActionType.NONE;
            }
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerCombatData data = CombatManager.dataIfPresent(player);
            if (data != null) {
                data.machine.reset((int) player.serverLevel().getGameTime());
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        CombatManager.clearAll();
    }
}
