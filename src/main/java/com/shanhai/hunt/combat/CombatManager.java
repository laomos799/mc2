package com.shanhai.hunt.combat;

import com.shanhai.hunt.network.C2SCombatInputPacket;
import com.shanhai.hunt.network.CombatNetwork;
import com.shanhai.hunt.network.S2CCombatSyncPacket;
import com.shanhai.hunt.network.S2CHitFeedbackPacket;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端战斗调度：推进状态机、在固定 tick 结算命中、下发同步与反馈。
 *
 * <p>判定真值全部在服务端：客户端只发输入意图并做本地预测，命中与伤害以本类为准。
 * 第二版判定方向改用状态机里的 {@link CombatStateMachine#facingYaw}，
 * 这样「蓄力定身」「肩撞改朝向」「闪避横向位移但身体不动」在双端都一致。</p>
 */
public final class CombatManager {

    private static final Map<UUID, ServerCombatData> DATA = new HashMap<>();
    /** 拔剑减速的 modifier，收刀时移除，保证恢复原版速度 */
    private static final UUID COMBAT_SLOW_ID = UUID.fromString("5d1f0d2a-7c1e-4f4a-9a3b-2f9c1c0b6e11");

    private CombatManager() {
    }

    public static ServerCombatData data(Player player) {
        return DATA.computeIfAbsent(player.getUUID(), id -> new ServerCombatData());
    }

    @Nullable
    public static ServerCombatData dataIfPresent(Entity entity) {
        return entity instanceof Player player ? DATA.get(player.getUUID()) : null;
    }

    public static boolean inCombat(Entity entity) {
        ServerCombatData data = dataIfPresent(entity);
        return data != null && data.machine.mode.isCombat();
    }

    public static void forget(Player player) {
        DATA.remove(player.getUUID());
    }

    public static void clearAll() {
        DATA.clear();
    }

    // ------------------------------------------------------------------
    // 服务端 tick
    // ------------------------------------------------------------------

    public static void tickServer(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerCombatData data = data(player);
            tickPlayer(player, data);
        }
    }

    private static void tickPlayer(ServerPlayer player, ServerCombatData data) {
        CombatStateMachine machine = data.machine;
        int now = (int) player.serverLevel().getGameTime();

        ICombatWeapon weapon = WeaponRegistry.get(player.getMainHandItem());
        if (machine.mode.isCombat() && weapon == null) {
            // 主手武器没了（被替换/掉落/异常）：强制收刀，避免停留在无法交互的状态
            stow(player, data, now);
        }
        if (weapon != null) {
            machine.weapon = weapon;
        }

        if (machine.action == ActionType.CHARGE && !machine.chargeHeld) {
            // 兜底：客户端丢了松手包（关窗口/断线）时不至于永久卡在蓄力
            machine.cancelCharge(now, "held=false");
        }
        resolveHit(player, data, now);
        machine.update(now);
        applyBodyFacing(player, data, now);

        if (--data.lockCheckCooldown <= 0) {
            data.lockCheckCooldown = CombatTuning.LOCK_CHECK_INTERVAL;
            validateLock(player, machine);
        }

        sync(player, data, now, false);
    }

    // ------------------------------------------------------------------
    // 输入处理
    // ------------------------------------------------------------------

    public static void handleInput(ServerPlayer player, C2SCombatInputPacket packet) {
        ServerCombatData data = data(player);
        CombatStateMachine machine = data.machine;
        int now = (int) player.serverLevel().getGameTime();

        if (packet.seq() <= machine.seq) {
            return; // 过期输入
        }
        machine.seq = packet.seq();

        ICombatWeapon weapon = WeaponRegistry.get(player.getMainHandItem());
        if (weapon != null) {
            machine.weapon = weapon;
        }

        updateFacing(player, machine, packet);

        switch (packet.action()) {
            case TOGGLE_MODE -> toggleMode(player, data);
            case SPIN -> machine.requestSpin(now);
            case CHARGE -> machine.startCharge(now);
            case CHARGE_RELEASE -> machine.releaseCharge(now);
            case CHARGE_CANCEL -> machine.cancelCharge(now, "client");
            case IRON_BODY -> {
                if (!machine.requestIronBody(now) && "tackle:stamina".equals(machine.lastReject)) {
                    hintNoStamina(player, data, now);
                }
            }
            case DODGE -> machine.requestDodge(now);
            case BLOCK -> machine.requestBlock(now);
            case BLOCK_RELEASE -> machine.releaseBlock(now);
            case LOCK_TOGGLE -> toggleLock(player, machine, -1);
            case LOCK_INDEX -> toggleLock(player, machine, packet.targetIndex());
            case CANCEL -> {
                machine.cancelCharge(now, "cancel");
                machine.action = ActionType.NONE;
                machine.hitDone = true;
            }
            default -> {
            }
        }

        sync(player, data, now, true);
    }

    /**
     * 结算本次输入对应的「权威朝向」：
     * <ul>
     *     <li>有锁定：朝目标</li>
     *     <li>无锁定：朝玩家视角前方</li>
     *     <li>肩撞带方向输入：朝向 = 输入方向（这就是「肩撞能调整朝向」）</li>
     *     <li>闪避只改位移方向，朝向仍看锁定/相机</li>
     * </ul>
     */
    private static void updateFacing(ServerPlayer player, CombatStateMachine machine, C2SCombatInputPacket packet) {
        LivingEntity locked = getLockedTarget(player, machine);

        // 肩撞：方向取输入方向；没有输入就取当前朝向（蓄力中取蓄力朝向）
        if (packet.action() == InputAction.IRON_BODY) {
            float base;
            if (machine.action == ActionType.CHARGE) {
                base = machine.chargeYaw;
            } else if (machine.action == ActionType.IRON_BODY) {
                base = machine.facingYaw;
            } else {
                base = locked != null ? yawTo(player, locked) : player.getYRot();
            }
            machine.facingYaw = packet.hasMove() ? packet.moveYaw() : base;
            machine.moveYaw = machine.facingYaw;
            return;
        }

        // 肩撞进行中：方向已经定死，接续的蓄力斩/轻击沿用这个方向
        if (machine.action == ActionType.IRON_BODY) {
            return;
        }

        // 蓄力中：朝向锁死在蓄力开始的方向，只有肩撞能改
        if (machine.action == ActionType.CHARGE) {
            machine.facingYaw = machine.chargeYaw;
            if (packet.action() == InputAction.DODGE) {
                machine.moveYaw = packet.hasMove() ? packet.moveYaw() : machine.chargeYaw + 180.0F;
            }
            return;
        }

        machine.facingYaw = locked != null ? yawTo(player, locked) : player.getYRot();
        if (packet.action() == InputAction.DODGE) {
            machine.moveYaw = packet.hasMove() ? packet.moveYaw() : machine.facingYaw + 180.0F;
        }
    }

    /**
     * 服务端身体/头朝向：与客户端表现保持一致。
     *
     * <p>0.2.2 修「闪避腰错位」：闪避期间身体锁在 facingYaw，闪避结束的那一 tick
     * 再把 body/head 复位到 facingYaw，避免原版 aiStep 按移动方向把腰拧过去。</p>
     */
    private static void applyBodyFacing(ServerPlayer player, ServerCombatData data, int now) {
        CombatStateMachine machine = data.machine;
        ActionType action = machine.action;
        boolean wasDodge = data.previousAction == ActionType.DODGE;
        data.previousAction = action;

        float yaw;
        if (action == ActionType.CHARGE) {
            yaw = machine.chargeYaw;
        } else if (action == ActionType.IRON_BODY || action == ActionType.DODGE || action.isAttack()) {
            yaw = machine.facingYaw;
        } else if (wasDodge) {
            yaw = machine.facingYaw;
        } else {
            return;
        }
        player.setYBodyRot(yaw);
        player.yBodyRotO = yaw;
        player.setYHeadRot(yaw);
        player.yHeadRotO = yaw;
    }

    public static void toggleMode(ServerPlayer player, ServerCombatData data) {
        CombatStateMachine machine = data.machine;
        int now = (int) player.serverLevel().getGameTime();
        if (machine.mode.isCombat()) {
            stow(player, data, now);
            player.displayClientMessage(Component.translatable("message.shanhai.combat.stowed"), true);
        } else {
            if (!draw(player, data, now)) {
                player.displayClientMessage(Component.translatable("message.shanhai.combat.need_weapon"), true);
                return;
            }
            player.displayClientMessage(Component.translatable("message.shanhai.combat.drawn"), true);
        }
        sync(player, data, now, true);
    }

    public static void toggleMode(ServerPlayer player) {
        toggleMode(player, data(player));
    }

    /**
     * 拔刀：把战斗武器槽里的武器换到主手，原主手物品暂存。
     * 槽里没有武器就不允许进战斗——这是第二版「只有放进槽里才能 Tab」的服务端校验。
     */
    public static boolean draw(ServerPlayer player, ServerCombatData data, int now) {
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        if (slot == null || !slot.holdsWeapon()) {
            return false;
        }
        CombatStateMachine machine = data.machine;
        ItemStack weapon = slot.get().copy();
        int selected = player.getInventory().selected;
        data.savedMainHand = player.getInventory().getItem(selected).copy();
        player.getInventory().setItem(selected, weapon);
        slot.set(ItemStack.EMPTY);

        machine.weapon = WeaponRegistry.get(player.getMainHandItem());
        machine.facingYaw = player.getYRot();
        machine.moveYaw = player.getYRot();
        machine.enterCombat(now);
        applyCombatSlow(player);
        player.setSprinting(false);
        return true;
    }

    /** 收刀：主手武器回槽，原主手物品还原 */
    public static void stow(ServerPlayer player, ServerCombatData data, int now) {
        CombatStateMachine machine = data.machine;
        int selected = player.getInventory().selected;
        ItemStack main = player.getInventory().getItem(selected);
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        if (slot != null && WeaponRegistry.get(main) != null) {
            slot.set(main.copy());
            player.getInventory().setItem(selected, data.savedMainHand.copy());
            data.savedMainHand = ItemStack.EMPTY;
        } else if (!data.savedMainHand.isEmpty()) {
            // 主手已经不是武器（玩家可能在背包界面里把它挪走了）：暂存物品还给玩家，不要覆盖
            player.getInventory().placeItemBackInInventory(data.savedMainHand.copy());
            data.savedMainHand = ItemStack.EMPTY;
        }
        machine.exitCombat(now);
        clearCombatSlow(player);
    }

    /** 拔剑减速：持剑时明显变慢（数值见 CombatTuning.COMBAT_MOVE_SLOW） */
    private static void applyCombatSlow(ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null || speed.getModifier(COMBAT_SLOW_ID) != null) {
            return;
        }
        speed.addTransientModifier(new AttributeModifier(COMBAT_SLOW_ID, "shanhai_combat_slow",
                -CombatTuning.COMBAT_MOVE_SLOW, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    private static void clearCombatSlow(ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(COMBAT_SLOW_ID);
        }
    }

    /** 体力不足：短提示（20 tick 内只提示一次，避免刷屏） */
    private static void hintNoStamina(ServerPlayer player, ServerCombatData data, int now) {
        if (now - data.staminaHintAt < CombatTuning.STAMINA_HINT_COOLDOWN) {
            return;
        }
        data.staminaHintAt = now;
        player.displayClientMessage(Component.translatable("message.shanhai.combat.no_stamina"), true);
    }

    public static void resetStamina(ServerPlayer player) {
        ServerCombatData data = data(player);
        data.machine.stamina = CombatTuning.MAX_STAMINA;
        data.machine.lastStaminaSpend = (int) player.serverLevel().getGameTime();
        sync(player, data, (int) player.serverLevel().getGameTime(), true);
    }

    public static void onLogin(ServerPlayer player) {
        ServerCombatData data = data(player);
        data.machine.reset((int) player.serverLevel().getGameTime());
        data.savedMainHand = ItemStack.EMPTY;
        clearCombatSlow(player);
        sync(player, data, (int) player.serverLevel().getGameTime(), true);
        CombatWeaponSlot.sync(player);
        // 武器槽 Mixin 自检：原版 InventoryMenu 46 个槽，加上武器槽应为 47
        int slots = player.inventoryMenu.slots.size();
        com.shanhai.hunt.ShanhaiHunt.LOGGER.info("[山海猎录] 背包槽位自检: {} 个（期望 47，多出的一个是战斗武器槽）", slots);
    }

    /**
     * 死亡/退游戏：如果还在战斗态，先把主手武器收回槽里，避免作为掉落物掉出去。
     * （槽位本身不走玩家背包，死亡默认不掉落。）
     */
    public static void ensureStowed(ServerPlayer player) {
        ServerCombatData data = dataIfPresent(player);
        if (data == null) {
            return;
        }
        int now = (int) player.serverLevel().getGameTime();
        if (data.machine.mode.isCombat()) {
            stow(player, data, now);
        }
    }

    // ------------------------------------------------------------------
    // 命中结算
    // ------------------------------------------------------------------

    private static void resolveHit(ServerPlayer player, ServerCombatData data, int now) {
        CombatStateMachine machine = data.machine;
        if (!machine.action.isAttack() || machine.hitDone) {
            return;
        }
        CombatMove move = machine.move();
        if (move == null) {
            return;
        }
        if (now - machine.actionStart < move.hitOffset()) {
            return;
        }
        machine.hitDone = true;
        applyHit(player, machine, move, now);
    }

    private static void applyHit(ServerPlayer player, CombatStateMachine machine, CombatMove move, int now) {
        ICombatWeapon weapon = machine.weapon == null ? WeaponRegistry.fallback() : machine.weapon;

        float damage = move.damage();
        boolean heavy = false;
        int chargeLevel = 0;
        if (machine.action == ActionType.CHARGED_SLASH) {
            chargeLevel = machine.chargeLevel;
            damage = weapon.chargeDamage(chargeLevel);
            heavy = true;
        } else if (machine.action == ActionType.IRON_BODY) {
            damage += machine.chargeLevel * 3.0F;
            heavy = true;
        } else if (machine.action == ActionType.SPIN_SLASH) {
            heavy = true;
        }

        int hitstop = machine.action == ActionType.CHARGED_SLASH
                ? CombatTuning.HITSTOP_CHARGED_BASE + chargeLevel
                : CombatTuning.HITSTOP_HEAVY;

        Vec3 eye = player.getEyePosition();
        // 判定方向用权威朝向，不用 getLookAngle()：蓄力定身 / 肩撞改朝向时才能对上
        double yawRad = Math.toRadians(machine.facingYaw);
        Vec3 look = new Vec3(-Math.sin(yawRad), 0.0D, Math.cos(yawRad)).normalize();

        double reach = Math.max(move.reach(), weapon.reach() * 0.55D);
        AABB area = player.getBoundingBox().inflate(reach, 2.0D, reach);
        List<LivingEntity> candidates = player.level().getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != player && entity.isAlive() && !(entity instanceof Player));

        List<LivingEntity> hits = new ArrayList<>();
        for (LivingEntity target : candidates) {
            Vec3 delta = target.getBoundingBox().getCenter().subtract(eye);
            double distance = delta.length();
            if (distance > reach + target.getBbWidth() * 0.5D) {
                continue;
            }
            if (distance > 0.01D) {
                Vec3 horizontal = new Vec3(delta.x, 0.0D, delta.z).normalize();
                double angle = Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D, horizontal.dot(look)))));
                if (angle > move.arcDegrees() * 0.5D) {
                    continue;
                }
            }
            hits.add(target);
        }

        for (LivingEntity target : hits) {
            boolean hurt = target.hurt(player.damageSources().playerAttack(player), damage);
            if (!hurt) {
                continue;
            }
            target.knockback(move.knockback(), look.x, look.z);
            spawnHitFeedback(player, target, damage, heavy, chargeLevel, hitstop);
        }

        // 挥击风声：每次判定都放，命中的撞击声在 spawnHitFeedback 里分层播
        float pitch = heavy ? 0.70F : 1.05F;
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9F, pitch);
        if (heavy) {
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 0.8F, 0.65F);
        }
    }

    private static void spawnHitFeedback(ServerPlayer player, LivingEntity target, float damage,
                                         boolean heavy, int chargeLevel, int hitstop) {
        double x = target.getX();
        double y = target.getY() + target.getBbHeight() * 0.75D;
        double z = target.getZ();

        if (player.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, x, y, z, 2, 0.3D, 0.2D, 0.3D, 0.0D);
            // 火光：阶数越高越多，但总数有上限（避免多目标时掉帧）
            int fire = Math.min(CombatTuning.FIRE_HIT_CAP,
                    CombatTuning.FIRE_HIT_BASE + chargeLevel * CombatTuning.FIRE_HIT_PER_LEVEL);
            serverLevel.sendParticles(ParticleTypes.FLAME, x, y, z, fire,
                    0.28D, 0.24D, 0.28D, 0.045D);
            serverLevel.sendParticles(ParticleTypes.LAVA, x, y - 0.1D, z,
                    Math.max(1, fire / 4), 0.2D, 0.1D, 0.2D, 0.0D);
            serverLevel.sendParticles(ParticleTypes.CRIT, x, y, z, fire,
                    0.25D, 0.25D, 0.25D, 0.2D);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z,
                    Math.max(2, fire / 3), 0.2D, 0.2D, 0.2D, 0.08D);
            if (chargeLevel >= 2) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, x, y, z, 8, 0.2D, 0.2D, 0.2D, 0.05D);
            }
        }

        // 分层音效：轻击 / 重击 / 高蓄力各一层，叠加出「重量」
        target.level().playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, heavy ? 1.0F : 0.6F,
                heavy ? 0.75F : 1.35F);
        if (chargeLevel >= 3) {
            target.level().playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.35F, 1.7F);
        }

        CombatNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new S2CHitFeedbackPacket(player.getId(), x, y, z, damage, heavy, false, chargeLevel, hitstop));
    }

    /** 完美格挡反馈：反震特效 + hitstop + 弹开攻击者 */
    public static void parryFeedback(ServerPlayer player, @Nullable LivingEntity attacker) {
        int now = (int) player.serverLevel().getGameTime();
        if (player.level() instanceof ServerLevel serverLevel) {
            Vec3 eye = player.getEyePosition();
            serverLevel.sendParticles(ParticleTypes.ENCHANTED_HIT, eye.x, eye.y, eye.z, 24,
                    0.5D, 0.5D, 0.5D, 0.3D);
            serverLevel.sendParticles(ParticleTypes.END_ROD, eye.x, eye.y, eye.z, 10,
                    0.4D, 0.4D, 0.4D, 0.05D);
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.2F, 1.7F);
        if (attacker != null) {
            Vec3 dir = player.position().subtract(attacker.position());
            Vec3 horizontal = new Vec3(dir.x, 0.0D, dir.z);
            if (horizontal.lengthSqr() > 1.0E-4D) {
                horizontal = horizontal.normalize();
                attacker.knockback(CombatTuning.PARRY_KNOCKBACK, horizontal.x, horizontal.z);
            }
        }
        CombatNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new S2CHitFeedbackPacket(player.getId(), player.getX(), player.getEyeY(), player.getZ(), 0.0F,
                        true, true, 0, CombatTuning.HITSTOP_PARRY));
        sync(player, data(player), now, true);
    }

    // ------------------------------------------------------------------
    // 锁定
    // ------------------------------------------------------------------

    @Nullable
    private static LivingEntity getLockedTarget(ServerPlayer player, CombatStateMachine machine) {
        if (machine.lockTarget < 0) {
            return null;
        }
        Entity entity = player.level().getEntity(machine.lockTarget);
        if (entity instanceof LivingEntity living && living.isAlive()
                && player.distanceTo(living) <= CombatTuning.LOCK_RANGE + 4.0D) {
            return living;
        }
        return null;
    }

    private static List<LivingEntity> lockCandidates(ServerPlayer player) {
        return player.level().getEntitiesOfClass(LivingEntity.class,
                        player.getBoundingBox().inflate(CombatTuning.LOCK_RANGE),
                        entity -> entity != player && entity.isAlive() && !(entity instanceof Player))
                .stream()
                .sorted(Comparator.comparingDouble(player::distanceToSqr))
                .toList();
    }

    private static void toggleLock(ServerPlayer player, CombatStateMachine machine, int index) {
        List<LivingEntity> candidates = lockCandidates(player);
        if (index >= 0) {
            machine.lockTarget = index < candidates.size() ? candidates.get(index).getId() : -1;
            return;
        }
        if (machine.lockTarget >= 0 && getLockedTarget(player, machine) != null) {
            machine.lockTarget = -1;
        } else {
            machine.lockTarget = candidates.isEmpty() ? -1 : candidates.get(0).getId();
        }
    }

    private static void validateLock(ServerPlayer player, CombatStateMachine machine) {
        if (machine.lockTarget >= 0 && getLockedTarget(player, machine) == null) {
            machine.lockTarget = -1;
        }
    }

    private static float yawTo(ServerPlayer player, LivingEntity target) {
        Vec3 delta = target.position().subtract(player.position());
        return (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0D);
    }

    // ------------------------------------------------------------------
    // 同步
    // ------------------------------------------------------------------

    public static void sync(ServerPlayer player, ServerCombatData data, int now, boolean force) {
        CombatStateMachine machine = data.machine;
        boolean critical = machine.mode != data.lastSyncMode
                || machine.action != data.lastSyncAction
                || machine.actionStart != data.lastSyncActionStart
                || machine.seq != data.lastSyncSeq
                || Math.abs(machine.facingYaw - data.lastSyncFacing) > 0.5F;
        if (!force && !critical && data.syncCooldown > 0) {
            data.syncCooldown--;
            return;
        }
        data.syncCooldown = CombatTuning.SYNC_INTERVAL;
        data.lastSyncMode = machine.mode;
        data.lastSyncAction = machine.action;
        data.lastSyncActionStart = machine.actionStart;
        data.lastSyncSeq = machine.seq;
        data.lastSyncFacing = machine.facingYaw;

        S2CCombatSyncPacket packet = new S2CCombatSyncPacket(player.getId(), machine.mode, machine.action,
                machine.actionStart, machine.chargeStart, machine.computeChargeLevel(now),
                machine.stamina, machine.lockTarget, machine.seq,
                machine.isInvulnerable(now), machine.isParryWindow(now),
                machine.facingYaw, machine.moveYaw, machine.isHyperArmor(now));

        CombatNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), packet);
    }
}
