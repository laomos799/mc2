package com.shanhai.hunt.combat;

/**
 * 战斗数值，全部按 tick 计。
 */
public final class CombatTuning {
    private CombatTuning() {
    }

    // ---------- 耐力 ----------
    public static final float MAX_STAMINA = 100.0F;
    /** 空闲时每 tick 恢复 */
    public static final float STAMINA_REGEN_IDLE = 1.0F;
    /** 格挡时每 tick 恢复 */
    public static final float STAMINA_REGEN_BLOCK = 0.15F;
    /** 蓄力时每 tick 恢复 */
    public static final float STAMINA_REGEN_CHARGE = 0.30F;
    /** 消耗耐力后多久开始恢复 */
    public static final int STAMINA_REGEN_DELAY = 10;

    // ---------- 闪避 ----------
    public static final float DODGE_STAMINA = 20.0F;
    public static final int DODGE_TOTAL_TICKS = 12;
    /** 无敌帧区间 [start, end]，含端点 */
    public static final int DODGE_INVULN_START = 1;
    public static final int DODGE_INVULN_END = 8;
    public static final float DODGE_POWER = 0.72F;

    // ---------- 格挡 / 完美格挡 ----------
    public static final float BLOCK_DAMAGE_REDUCTION = 0.75F;
    public static final float BLOCK_STAMINA_PER_DAMAGE = 1.6F;
    /** 举盾后多少 tick 内受击算完美格挡 */
    public static final int PARRY_WINDOW = 6;
    public static final float PARRY_STAMINA_COST = 5.0F;
    /** 格挡被打空耐力后的伤害倍率 */
    public static final float GUARD_BREAK_DAMAGE_MULTIPLIER = 0.6F;

    // ---------- 蓄力 ----------
    public static final float CHARGE_ENTRY_COST = 5.0F;
    public static final int CHARGE_LEVEL_1 = 10;
    public static final int CHARGE_LEVEL_2 = 24;
    public static final int CHARGE_LEVEL_3 = 40;
    /** 蓄满后自动释放 */
    public static final int CHARGE_MAX = 60;
    public static final float CHARGE_COST_LEVEL_1 = 12.0F;
    public static final float CHARGE_COST_LEVEL_2 = 18.0F;
    public static final float CHARGE_COST_LEVEL_3 = 26.0F;
    /** 各蓄力等级下的水平移动保留比例 */
    public static final float CHARGE_MOVE_LEVEL_0 = 0.60F;
    public static final float CHARGE_MOVE_LEVEL_1 = 0.50F;
    public static final float CHARGE_MOVE_LEVEL_2 = 0.38F;
    public static final float CHARGE_MOVE_LEVEL_3 = 0.28F;

    // ---------- 连击 ----------
    /** 连击计数在多久无命中后清零 */
    public static final int COMBO_EXPIRE = 60;

    // ---------- 锁定 ----------
    public static final double LOCK_RANGE = 16.0D;
    public static final int LOCK_CHECK_INTERVAL = 10;

    // ---------- 网络 ----------
    /** 服务端最多多少 tick 同步一次耐力等数值 */
    public static final int SYNC_INTERVAL = 3;
}
