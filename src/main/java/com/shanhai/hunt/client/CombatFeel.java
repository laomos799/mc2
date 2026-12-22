package com.shanhai.hunt.client;

import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatMove;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.network.S2CHitFeedbackPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.ViewportEvent;

/**
 * 打击感客户端实现：hitstop、镜头震动、蓄力/释放 FOV、武器拖尾、蓄力音效。
 *
 * <p>所有强度与时长都来自 {@link CombatTuning}，目标不是堆特效，
 * 而是让「出刀—命中—收招」有重量：命中瞬间停住、镜头一震、伤害数字跳出来。</p>
 */
public final class CombatFeel {

    /** 剩余冻结 tick */
    private static int hitstopTicks;
    /** 累计冻结了多少 tick（用于让动画时间轴也停住） */
    private static int frozenAccum;
    private static int shakeTicks;
    private static float shakeStrength;
    private static float fovBoost;
    private static float fovKick;
    private static int lastChargeLevel = -1;
    private static ActionType lastAction = ActionType.NONE;
    private static int lastTrailTick = -100;

    private CombatFeel() {
    }

    // ------------------------------------------------------------------
    // 由命中/格挡反馈驱动
    // ------------------------------------------------------------------

    public static void onHit(S2CHitFeedbackPacket packet) {
        if (packet.parried()) {
            hitstopTicks = Math.max(hitstopTicks, CombatTuning.HITSTOP_PARRY);
            startShake(CombatTuning.CAMERA_SHAKE_HEAVY);
            fovKick = Math.max(fovKick, CombatTuning.FOV_RELEASE_KICK * 0.5F);
            return;
        }
        hitstopTicks = Math.max(hitstopTicks, packet.hitstop());
        float strength = CombatTuning.CAMERA_SHAKE_LIGHT;
        if (packet.chargeLevel() >= 3) {
            strength = CombatTuning.CAMERA_SHAKE_CHARGED;
        } else if (packet.heavy()) {
            strength = CombatTuning.CAMERA_SHAKE_HEAVY;
        }
        startShake(strength);
        if (packet.chargeLevel() > 0) {
            fovKick = Math.max(fovKick, CombatTuning.FOV_RELEASE_KICK * (0.4F + 0.2F * packet.chargeLevel()));
        }
    }

    private static void startShake(float strength) {
        shakeTicks = CombatTuning.CAMERA_SHAKE_TICKS;
        shakeStrength = Math.max(shakeStrength, strength);
    }

    public static void reset() {
        hitstopTicks = 0;
        frozenAccum = 0;
        shakeTicks = 0;
        shakeStrength = 0.0F;
        fovBoost = 0.0F;
        fovKick = 0.0F;
        lastChargeLevel = -1;
        lastAction = ActionType.NONE;
    }

    // ------------------------------------------------------------------
    // 每客户端 tick
    // ------------------------------------------------------------------

    public static void tick(LocalPlayer player, int now) {
        if (hitstopTicks > 0) {
            hitstopTicks--;
            frozenAccum++;
            // 命中冻结：本地玩家短暂停住，出刀有「咬住」的感觉
            Vec3 motion = player.getDeltaMovement();
            player.setDeltaMovement(0.0D, motion.y, 0.0D);
            player.hurtMarked = true;
        }
        if (shakeTicks > 0) {
            shakeTicks--;
            if (shakeTicks == 0) {
                shakeStrength = 0.0F;
            }
        }

        ActionType action = ClientCombatState.MACHINE.action;
        int level = ClientCombatState.MACHINE.chargeLevel;

        // 蓄力阶段：FOV 随等级推进
        if (action == ActionType.CHARGE) {
            float target = CombatTuning.FOV_CHARGE_MAX * (level + 1) / 4.0F;
            fovBoost = Mth.lerp(0.25F, fovBoost, target);
            if (level > lastChargeLevel) {
                playChargeLevel(player, level);
            }
        } else {
            fovBoost *= 1.0F - CombatTuning.FOV_DECAY;
        }
        fovKick *= 1.0F - CombatTuning.FOV_DECAY;
        lastChargeLevel = action == ActionType.CHARGE ? level : -1;

        // 蓄力斩释放：FOV 冲击 + 释放音效 + 一条短火光拖尾
        if (lastAction == ActionType.CHARGE && action != ActionType.CHARGE) {
            fovKick = CombatTuning.FOV_RELEASE_KICK;
            player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0F, 0.65F, false);
            if (action == ActionType.CHARGED_SLASH) {
                spawnReleaseFire(player, level);
            }
        }
        if (action == ActionType.CHARGE) {
            spawnChargeGlow(player, level);
        }
        if (action == ActionType.IRON_BODY && lastAction != ActionType.IRON_BODY) {
            player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.0F, 0.8F, false);
        }
        lastAction = action;

        spawnTrail(player, now, action);
    }

    /**
     * 蓄力时剑身光晕：沿剑身高度撒 FLAME，3 阶再加 END_ROD。
     * 数量 = 1 + level，受 {@link CombatTuning#FIRE_CHARGE_GLOW_CAP} 限制。
     */
    private static void spawnChargeGlow(LocalPlayer player, int level) {
        if (player.level() == null) {
            return;
        }
        int count = Math.min(CombatTuning.FIRE_CHARGE_GLOW_CAP,
                CombatTuning.FIRE_CHARGE_GLOW_PER_TICK * (1 + level));
        float facing = ClientCombatState.MACHINE.chargeYaw;
        Vec3 forward = direction(facing);
        Vec3 side = new Vec3(-forward.z, 0.0D, forward.x);
        double height = CombatTuning.CHARGE_GLOW_HEIGHT;
        for (int i = 0; i < count; i++) {
            double t = (i + 1.0D) / (count + 1.0D);
            double x = player.getX() + forward.x * 0.55D + side.x * (t - 0.5D) * 0.25D;
            double y = player.getY() + 0.4D + height * t * 0.75D;
            double z = player.getZ() + forward.z * 0.55D + side.z * (t - 0.5D) * 0.25D;
            player.level().addParticle(ParticleTypes.FLAME, x, y, z, 0.0D, 0.01D, 0.0D);
            if (level >= 3) {
                player.level().addParticle(ParticleTypes.END_ROD, x, y, z, 0.0D, 0.005D, 0.0D);
            }
        }
    }

    /** 蓄力斩释放：沿挥砍弧线拉一条短火光 */
    private static void spawnReleaseFire(LocalPlayer player, int level) {
        if (player.level() == null) {
            return;
        }
        float facing = ClientCombatState.MACHINE.facingYaw;
        Vec3 forward = direction(facing);
        Vec3 side = new Vec3(-forward.z, 0.0D, forward.x);
        int count = Math.min(CombatTuning.FIRE_HIT_CAP,
                CombatTuning.FIRE_RELEASE_TRAIL + level * 4);
        for (int i = 0; i < count; i++) {
            double k = (i + 0.5D) / count;
            double lateral = (k - 0.5D) * 2.6D;
            double out = 1.6D + 1.4D * Math.sin(k * Math.PI);
            player.level().addParticle(ParticleTypes.FLAME,
                    player.getX() + forward.x * out + side.x * lateral,
                    player.getY() + 1.0D + 0.4D * Math.sin(k * Math.PI),
                    player.getZ() + forward.z * out + side.z * lateral,
                    0.0D, 0.01D, 0.0D);
        }
    }

    private static void playChargeLevel(LocalPlayer player, int level) {
        float pitch = 0.9F + level * 0.22F;
        player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, pitch, false);
    }

    /** 武器拖尾：判定帧期间沿挥砍弧线撒扫击粒子 */
    private static void spawnTrail(LocalPlayer player, int now, ActionType action) {
        if (!action.isAttack()) {
            return;
        }
        CombatMove move = ClientCombatState.MACHINE.weapon.move(action);
        if (move == null) {
            return;
        }
        int t = now - ClientCombatState.MACHINE.actionStart;
        if (t < move.windup() - 1 || t > move.windup() + move.active()) {
            return;
        }
        if (now - lastTrailTick < 1) {
            return;
        }
        lastTrailTick = now;
        float facing = ClientCombatState.MACHINE.facingYaw;
        Vec3 forward = direction(facing);
        Vec3 side = new Vec3(-forward.z, 0.0D, forward.x);
        double reach = Math.max(1.2D, move.reach() * 0.75D);
        float progress = Mth.clamp((t - move.windup() + 1) / (float) (move.active() + 1), 0.0F, 1.0F);
        for (int i = 0; i < CombatTuning.TRAIL_PARTICLES; i++) {
            double k = progress - 0.25D + i * 0.16D;
            double lateral = (k - 0.5D) * 2.0D * reach * 0.55D;
            double forwardOffset = reach * 0.65D;
            double x = player.getX() + forward.x * forwardOffset + side.x * lateral;
            double y = player.getY() + 1.05D + (1.0D - Math.abs(k - 0.5D) * 2.0D) * 0.35D;
            double z = player.getZ() + forward.z * forwardOffset + side.z * lateral;
            player.level().addParticle(ParticleTypes.SWEEP_ATTACK, x, y, z, 0.0D, 0.0D, 0.0D);
            if (action == ActionType.CHARGED_SLASH) {
                player.level().addParticle(ParticleTypes.END_ROD, x, y, z, 0.0D, 0.01D, 0.0D);
            }
        }
    }

    private static Vec3 direction(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vec3(-Math.sin(rad), 0.0D, Math.cos(rad));
    }

    // ------------------------------------------------------------------
    // 相机
    // ------------------------------------------------------------------

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shakeTicks <= 0) {
            return;
        }
        float decay = shakeTicks / (float) CombatTuning.CAMERA_SHAKE_TICKS;
        float amp = shakeStrength * decay;
        float t = (float) ((Minecraft.getInstance().level == null ? 0
                : Minecraft.getInstance().level.getGameTime()) + event.getPartialTick());
        event.setYaw(event.getYaw() + Mth.sin(t * CombatTuning.CAMERA_SHAKE_FREQ) * amp);
        event.setPitch(event.getPitch() + Mth.cos(t * CombatTuning.CAMERA_SHAKE_FREQ * 1.3F) * amp * 0.7F);
        event.setRoll(event.getRoll() + Mth.sin(t * CombatTuning.CAMERA_SHAKE_FREQ * 0.7F) * amp * 0.5F);
    }

    public static void onComputeFov(ComputeFovModifierEvent event) {
        float boost = fovBoost + fovKick;
        if (Math.abs(boost) < 0.01F) {
            return;
        }
        event.setNewFovModifier(event.getNewFovModifier() * (1.0F + boost / 100.0F));
    }

    /** 动画时间轴：hitstop 期间停住（姿势与拖尾都靠它） */
    public static int animationTime(int now) {
        return now - frozenAccum;
    }

    public static boolean isFrozen() {
        return hitstopTicks > 0;
    }
}
