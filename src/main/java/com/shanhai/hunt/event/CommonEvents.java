package com.shanhai.hunt.event;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatManager;
import com.shanhai.hunt.combat.CombatStateMachine;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.combat.CombatWeaponSlot;
import com.shanhai.hunt.combat.ServerCombatData;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.AttachCapabilitiesEvent;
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
 * 服务端通用事件：tick 推进、战斗态禁止交互、闪避无敌、格挡减伤、完美格挡、武器槽能力。
 */
@Mod.EventBusSubscriber(modid = ShanhaiHunt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CommonEvents {

    private static final ResourceLocation WEAPON_SLOT_ID =
            new ResourceLocation(ShanhaiHunt.MODID, "combat_weapon");

    private CommonEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.getServer() != null) {
            CombatManager.tickServer(event.getServer());
        }
    }

    // ------------------------------------------------------------------
    // 战斗武器槽：能力挂载 / 死亡保留 / 重生复制 / 同步
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onAttachCapabilities(AttachCapabilitiesEvent<Entity> event) {
        if (event.getObject() instanceof Player player) {
            event.addCapability(WEAPON_SLOT_ID, new CombatWeaponSlot.Provider(player));
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            CombatWeaponSlot.syncTo(target, viewer);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CombatWeaponSlot.sync(player);
            CombatManager.onLogin(player);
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
    // 闪避无敌 / 肩撞霸体 / 格挡 / 完美格挡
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

        // 肩撞霸体：减伤但照常吃伤害（不打断动作）
        if (machine.isHyperArmor(now)) {
            event.setAmount(event.getAmount() * (1.0F - CombatTuning.IRON_BODY_DAMAGE_REDUCTION));
            CombatManager.sync(player, data, now, true);
            return;
        }

        if (machine.action != ActionType.BLOCK) {
            return;
        }

        // 完美格挡：举盾 6 tick 内命中 → 完全免疫 + 反震 + hitstop
        if (machine.isParryWindow(now)) {
            event.setCanceled(true);
            machine.spend(now, CombatTuning.PARRY_STAMINA_COST);
            LivingEntity attacker = event.getSource().getDirectEntity() instanceof LivingEntity living
                    ? living : null;
            CombatManager.parryFeedback(player, attacker);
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
            player.level().playSound(null, player.blockPosition(), SoundEvents.SHIELD_BREAK,
                    SoundSource.PLAYERS, 1.0F, 0.9F);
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
            // 实测自检：服务端背包菜单里真的多了战斗武器槽（原版 46 个 + 本模组 1 个）。
            int expected = com.shanhai.hunt.inventory.CombatSlotLayout.SLOT_INDEX + 1;
            int actual = player.inventoryMenu.slots.size();
            if (actual == expected
                    && player.inventoryMenu.slots.get(com.shanhai.hunt.inventory.CombatSlotLayout.SLOT_INDEX)
                    instanceof com.shanhai.hunt.inventory.CombatWeaponItemSlot) {
                ShanhaiHunt.LOGGER.info("[山海猎录] 背包菜单槽位自检通过：{} 个（战斗武器槽下标 {}）",
                        actual, com.shanhai.hunt.inventory.CombatSlotLayout.SLOT_INDEX);
            } else {
                ShanhaiHunt.LOGGER.error("[山海猎录] 背包菜单槽位自检失败：{} 个（期望 {}）",
                        actual, expected);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CombatManager.ensureStowed(player);
            CombatManager.forget(player);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // 先收刀，武器落回槽里，死亡不掉落
            CombatManager.ensureStowed(player);
            ServerCombatData data = CombatManager.dataIfPresent(player);
            if (data != null) {
                data.machine.reset((int) player.serverLevel().getGameTime());
                data.machine.action = ActionType.NONE;
            }
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 死亡/跨维度：把武器槽内容复制到新实体，死亡不掉落
        CombatWeaponSlot oldSlot = CombatWeaponSlot.get(event.getOriginal());
        CombatWeaponSlot newSlot = CombatWeaponSlot.get(player);
        if (oldSlot != null && newSlot != null) {
            newSlot.set(oldSlot.get());
        }
        ServerCombatData data = CombatManager.dataIfPresent(player);
        if (data != null) {
            data.savedMainHand = net.minecraft.world.item.ItemStack.EMPTY;
            data.machine.reset((int) player.serverLevel().getGameTime());
        }
    }

    @SubscribeEvent
    public static void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        // 启动自检：背包菜单是否被 Mixin 织入、槽位数量是否是 46 + 1。
        // 放在服务器启动后（类加载与 mixin 应用都已完成），避免在 commonSetup 阶段提前加载类。
        boolean woven = com.shanhai.hunt.inventory.CombatSlotMarker.class
                .isAssignableFrom(net.minecraft.world.inventory.InventoryMenu.class);
        if (woven) {
            ShanhaiHunt.LOGGER.info("[山海猎录] 战斗武器槽 Mixin 已生效，槽位下标 {}",
                    com.shanhai.hunt.inventory.CombatSlotLayout.SLOT_INDEX);
        } else {
            ShanhaiHunt.LOGGER.error("[山海猎录] 战斗武器槽 Mixin 未生效：检查 jar manifest 的 MixinConfigs / shanhai.mixins.json");
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        CombatManager.clearAll();
    }
}
