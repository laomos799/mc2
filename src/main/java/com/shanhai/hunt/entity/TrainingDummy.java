package com.shanhai.hunt.entity;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

/**
 * 训练假人：不死亡、不移动、每次命中都完整结算，用来验证连招/蓄力/闪避。
 */
public class TrainingDummy extends PathfinderMob {

    public TrainingDummy(EntityType<? extends TrainingDummy> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        this.xpReward = 0;
        this.setCanPickUpLoot(false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1000.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.6D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.FOLLOW_RANGE, 24.0D);
    }

    @Override
    protected void registerGoals() {
        // 无 AI：站在原地当靶子
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean isPersistenceRequired() {
        return true;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return false;
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    /**
     * 固定沙包：不进入死亡流程，避免血条归零后被移除；
     * 同时绕过原版 20 tick 受击无敌，保证每次命中都有伤害数字。
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide || amount <= 0.0F) {
            return false;
        }
        if (source.getEntity() instanceof Player player) {
            this.setLastHurtByPlayer(player);
        }
        this.setLastHurtByMob(source.getEntity() instanceof LivingEntity living ? living : null);

        this.invulnerableTime = 0;
        this.hurtTime = 10;
        this.hurtDuration = 10;
        this.markHurt();
        // 通知客户端播放受击动画（白闪层靠 hurtTime 驱动）
        this.level().broadcastEntityEvent(this, (byte) 2);
        this.playSound(this.getHurtSound(source), this.getSoundVolume(), this.getVoicePitch());

        float remaining = this.getHealth() - amount;
        if (remaining <= 0.0F) {
            this.setHealth(this.getMaxHealth());
        } else {
            this.setHealth(remaining);
        }
        return true;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.level().isClientSide && this.tickCount % 20 == 0) {
            this.heal(5.0F);
        }
    }

    @Nullable
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ARMOR_STAND_HIT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ARMOR_STAND_BREAK;
    }
}
