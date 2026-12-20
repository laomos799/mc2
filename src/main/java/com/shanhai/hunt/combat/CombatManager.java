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
import net.minecraft.world.entity.player.Player;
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
 * <p>判定真值全部在服务端：客户端只发输入意图并做本地预测，命中与伤害以本类为准。</p>
 */
public final class CombatManager {

    private static final Map<UUID, ServerCombatData> DATA = new HashMap<>();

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
            // 手上的武器没了：强制收刀，避免停留在无法交互的状态
            machine.exitCombat(now);
        }
        if (weapon != null) {
            machine.weapon = weapon;
        }

        if (machine.action == ActionType.CHARGE && machine.chargeTicks(now) >= CombatTuning.CHARGE_MAX) {
            machine.requestChargeRelease(now);
        }

        resolveHit(player, data, now);
        machine.update(now);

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

        switch (packet.action()) {
            case TOGGLE_MODE -> toggleMode(player, data);
            case LIGHT -> machine.requestLight(now);
            case HEAVY -> machine.requestHeavy(now);
            case UP_SLASH -> machine.requestUpSlash(now);
            case CHARGE -> machine.requestCharge(now);
            case CHARGE_RELEASE -> machine.requestChargeRelease(now);
            case IRON_BODY -> machine.requestIronBody(now);
            case DODGE -> machine.requestDodge(now);
            case BLOCK -> machine.requestBlock(now);
            case BLOCK_RELEASE -> machine.releaseBlock(now);
            case LOCK_TOGGLE -> toggleLock(player, machine, -1);
            case LOCK_INDEX -> toggleLock(player, machine, packet.targetIndex());
            case CANCEL -> {
                machine.action = ActionType.NONE;
                machine.hitDone = true;
            }
            default -> {
            }
        }

        // 攻击时朝锁定目标对齐，保证服务端判定方向与客户端表现一致
        if (machine.action.isAttack() && machine.lockTarget >= 0) {
            faceLockedTarget(player, machine);
        }

        sync(player, data, now, true);
    }

    public static void toggleMode(ServerPlayer player, ServerCombatData data) {
        CombatStateMachine machine = data.machine;
        int now = (int) player.serverLevel().getGameTime();
        if (machine.mode.isCombat()) {
            machine.exitCombat(now);
            player.displayClientMessage(Component.translatable("message.shanhai.combat.stowed"), true);
        } else {
            ICombatWeapon weapon = WeaponRegistry.get(player.getMainHandItem());
            if (weapon == null) {
                player.displayClientMessage(Component.translatable("message.shanhai.combat.need_weapon"), true);
                return;
            }
            machine.weapon = weapon;
            machine.enterCombat(now);
            player.displayClientMessage(Component.translatable("message.shanhai.combat.drawn"), true);
        }
        sync(player, data, now, true);
    }

    public static void toggleMode(ServerPlayer player) {
        toggleMode(player, data(player));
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
        sync(player, data, (int) player.serverLevel().getGameTime(), true);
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
        if (machine.action == ActionType.CHARGED_SLASH) {
            damage = weapon.chargeDamage(machine.chargeLevel);
            heavy = true;
        } else if (machine.action == ActionType.IRON_BODY) {
            damage += machine.chargeLevel * 3.0F;
            heavy = true;
        } else if (machine.action == ActionType.HEAVY) {
            heavy = true;
        }

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        LivingEntity locked = getLockedTarget(player, machine);
        if (locked != null) {
            look = locked.getBoundingBox().getCenter().subtract(eye).normalize();
        }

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
                double angle = Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D, delta.normalize().dot(look)))));
                if (angle > move.arcDegrees() * 0.5D) {
                    continue;
                }
            }
            hits.add(target);
        }

        Vec3 knockDir = new Vec3(look.x, 0.0D, look.z);
        if (knockDir.lengthSqr() < 1.0E-4D) {
            knockDir = new Vec3(0.0D, 0.0D, 1.0D);
        }
        knockDir = knockDir.normalize();

        for (LivingEntity target : hits) {
            boolean hurt = target.hurt(player.damageSources().playerAttack(player), damage);
            if (!hurt) {
                continue;
            }
            target.knockback(move.knockback(), knockDir.x, knockDir.z);
            if (machine.action == ActionType.UP_SLASH) {
                target.setDeltaMovement(target.getDeltaMovement().add(0.0D, 0.32D, 0.0D));
                target.hurtMarked = true;
            }
            spawnHitFeedback(player, target, damage, heavy);
        }

        if (!hits.isEmpty()) {
            machine.comboHits += hits.size();
            machine.comboExpire = now + CombatTuning.COMBO_EXPIRE;
            player.resetAttackStrengthTicker();
        }

        float pitch = heavy ? 0.70F : 1.05F;
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9F, pitch);
    }

    private static void spawnHitFeedback(ServerPlayer player, LivingEntity target, float damage, boolean heavy) {
        double x = target.getX();
        double y = target.getY() + target.getBbHeight() * 0.75D;
        double z = target.getZ();

        if (player.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, x, y, z, 2, 0.3D, 0.2D, 0.3D, 0.0D);
            serverLevel.sendParticles(ParticleTypes.CRIT, x, y, z, heavy ? 12 : 6, 0.25D, 0.25D, 0.25D, 0.2D);
        }

        CombatNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new S2CHitFeedbackPacket(x, y, z, damage, heavy, false));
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
        if (entity instanceof LivingEntity living && living.isAlive() && player.distanceTo(living) <= CombatTuning.LOCK_RANGE + 4.0D) {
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
            if (index < candidates.size()) {
                machine.lockTarget = candidates.get(index).getId();
            } else {
                machine.lockTarget = -1;
            }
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

    /** 攻击瞬间把身体朝向锁定目标（服务端视角一致） */
    private static void faceLockedTarget(ServerPlayer player, CombatStateMachine machine) {
        LivingEntity target = getLockedTarget(player, machine);
        if (target == null) {
            return;
        }
        Vec3 delta = target.position().subtract(player.position());
        float yaw = (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0D);
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setYBodyRot(yaw);
    }

    // ------------------------------------------------------------------
    // 同步
    // ------------------------------------------------------------------

    public static void sync(ServerPlayer player, ServerCombatData data, int now, boolean force) {
        CombatStateMachine machine = data.machine;
        boolean critical = machine.mode != data.lastSyncMode
                || machine.action != data.lastSyncAction
                || machine.actionStart != data.lastSyncActionStart
                || machine.seq != data.lastSyncSeq;
        if (!force && !critical && data.syncCooldown > 0) {
            data.syncCooldown--;
            return;
        }
        data.syncCooldown = CombatTuning.SYNC_INTERVAL;
        data.lastSyncMode = machine.mode;
        data.lastSyncAction = machine.action;
        data.lastSyncActionStart = machine.actionStart;
        data.lastSyncSeq = machine.seq;

        S2CCombatSyncPacket packet = new S2CCombatSyncPacket(player.getId(), machine.mode, machine.action,
                machine.actionStart, machine.chargeStart, machine.computeChargeLevel(now),
                machine.stamina, machine.comboStage, machine.comboHits, machine.lockTarget, machine.seq,
                machine.isInvulnerable(now), machine.isParryWindow(now));

        CombatNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), packet);
    }
}
