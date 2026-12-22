package com.shanhai.hunt.combat;

/**
 * 战斗数值与打击感参数，全部按 tick 计。
 *
 * <p>调手感只改这里：连段窗口、肩撞位移、hitstop、镜头震动、FOV、拖尾/粒子/音效强度
 * 都集中在这个类，方便一边进游戏一边改。</p>
 */
public final class CombatTuning {
    private CombatTuning() {
    }

    // ---------- 耐力（0.2.2 起只服务于闪避与肩撞） ----------
    public static final float MAX_STAMINA = 100.0F;
    /** 闪避消耗 */
    public static final float DODGE_STAMINA = 18.0F;
    /** 肩撞消耗（体力不足不能触发） */
    public static final float TACKLE_STAMINA = 20.0F;
    /** 一次闪避失败（体力不足）时的提示间隔 tick */
    public static final int STAMINA_HINT_COOLDOWN = 20;
    /** 空闲时每 tick 恢复 */
    public static final float STAMINA_REGEN_IDLE = 1.0F;
    /** 格挡时每 tick 恢复 */
    public static final float STAMINA_REGEN_BLOCK = 0.15F;
    /** 蓄力时每 tick 恢复 */
    public static final float STAMINA_REGEN_CHARGE = 0.30F;
    /** 消耗耐力后多久开始恢复 */
    public static final int STAMINA_REGEN_DELAY = 10;

    // ---------- 闪避 ----------
    public static final int DODGE_TOTAL_TICKS = 12;
    /** 无敌帧区间 [start, end]，含端点 */
    public static final int DODGE_INVULN_START = 1;
    public static final int DODGE_INVULN_END = 8;
    /** 有方向输入的闪避位移速度（格/tick 的动量） */
    public static final float DODGE_POWER = 0.72F;
    /** 无方向输入时的后撤速度，略小 */
    public static final float DODGE_BACK_POWER = 0.60F;

    // ---------- 格挡 / 完美格挡 ----------
    public static final float BLOCK_DAMAGE_REDUCTION = 0.75F;
    public static final float BLOCK_STAMINA_PER_DAMAGE = 0.0F;
    /** 举盾后多少 tick 内受击算完美格挡 */
    public static final int PARRY_WINDOW = 6;
    public static final float PARRY_STAMINA_COST = 5.0F;
    /** 完美格挡把攻击者弹开的力度 */
    public static final double PARRY_KNOCKBACK = 0.85D;
    /** 格挡被打空耐力后的伤害倍率 */
    public static final float GUARD_BREAK_DAMAGE_MULTIPLIER = 0.6F;

    // ---------- 蓄力（第二版改为定身） ----------
    public static final float CHARGE_ENTRY_COST = 0.0F;
    public static final int CHARGE_LEVEL_1 = 10;
    public static final int CHARGE_LEVEL_2 = 24;
    public static final int CHARGE_LEVEL_3 = 40;
    /** 蓄满后自动释放 */
    public static final int CHARGE_MAX = 60;
    public static final float CHARGE_COST_LEVEL_1 = 12.0F;
    public static final float CHARGE_COST_LEVEL_2 = 18.0F;
    public static final float CHARGE_COST_LEVEL_3 = 26.0F;
    /** 蓄力时是否定身（第二版要求：不能移动、不能转向，只能靠肩撞调整） */
    public static final boolean CHARGE_ROOTED = true;

    // ---------- 持剑移动（0.2.2） ----------
    /** 拔剑状态下的移动速度惩罚（MULTIPLY_TOTAL，0.45 = 慢 45%，约 0.55 倍速） */
    public static final float COMBAT_MOVE_SLOW = 0.45F;
    /** 攻击/旋转劈/肩撞进行中（含后摇）的移动输入倍率 */
    public static final float RECOVERY_MOVE_SCALE = 0.25F;

    // ---------- 输入缓冲 ----------
    /** 输入缓冲有效期：这段时间内的按键会在取消窗口开启时自动执行 */
    public static final int INPUT_BUFFER_TICKS = 8;

    // ---------- 铁山靠（肩撞） ----------
    /** 突进速度 */
    public static final float IRON_BODY_DASH_POWER = 0.92F;
    /** 突进持续 tick（从动作开始算） */
    public static final int IRON_BODY_DASH_TICKS = 6;
    /**
     * 霸体期间的伤害减免。0.2.2 按需求默认 0（不再无脑减伤），
     * 霸体本身只负责「不被打断」，窗口 = 前摇 + 判定，见 {@link #IRON_BODY_ARMOR_TICKS}。
     */
    public static final float IRON_BODY_DAMAGE_REDUCTION = 0.0F;
    /** 霸体持续 tick（前摇 + 判定 + 2） */
    public static final int IRON_BODY_ARMOR_TICKS = 9;
    /** 肩撞接蓄力斩时的起始蓄力等级 */
    public static final int IRON_BODY_FOLLOWUP_CHARGE_LEVEL = 1;

    // ---------- 打击感：hitstop ----------
    /** 肩撞命中冻结 tick */
    public static final int HITSTOP_HEAVY = 3;
    /** 蓄力斩命中冻结 tick（按蓄力等级再加） */
    public static final int HITSTOP_CHARGED_BASE = 2;
    /** 完美格挡反震冻结 tick */
    public static final int HITSTOP_PARRY = 3;

    // ---------- 打击感：镜头 ----------
    public static final float CAMERA_SHAKE_LIGHT = 1.1F;
    public static final float CAMERA_SHAKE_HEAVY = 2.2F;
    public static final float CAMERA_SHAKE_CHARGED = 3.0F;
    public static final int CAMERA_SHAKE_TICKS = 6;
    /** 抖动频率（弧度/tick） */
    public static final float CAMERA_SHAKE_FREQ = 1.9F;

    // ---------- 打击感：FOV ----------
    /** 蓄力时最多增加的 FOV */
    public static final float FOV_CHARGE_MAX = 7.0F;
    /** 蓄力斩释放瞬间的 FOV 冲击 */
    public static final float FOV_RELEASE_KICK = 9.0F;
    /** 每 tick 衰减比例 */
    public static final float FOV_DECAY = 0.55F;

    // ---------- 打击感：表现 ----------
    /** 受击白闪持续 tick */
    public static final int HIT_FLASH_TICKS = 6;
    /** 每次挥砍生成的拖尾粒子数 */
    public static final int TRAIL_PARTICLES = 4;
    /** 命中粒子数量（重击） */
    public static final int HIT_PARTICLES_HEAVY = 12;

    // ---------- 火光（0.2.2 新增） ----------
    /** 命中基础火星数量（0 阶） */
    public static final int FIRE_HIT_BASE = 6;
    /** 每高一阶额外增加的火星数量 */
    public static final int FIRE_HIT_PER_LEVEL = 5;
    /** 单次命中火光粒子上限（防止多目标时掉帧） */
    public static final int FIRE_HIT_CAP = 28;
    /** 蓄力后摇/释放时沿剑身撒的火光拖尾数量 */
    public static final int FIRE_RELEASE_TRAIL = 10;
    /** 蓄力过程中每 tick 的剑身光晕粒子（按等级最多 1+level 个） */
    public static final int FIRE_CHARGE_GLOW_PER_TICK = 1;
    /** 剑身光晕的粒子总数上限（每 tick 全局） */
    public static final int FIRE_CHARGE_GLOW_CAP = 4;
    /** 剑身光晕相对剑尖的高度（格），越大越靠上 */
    public static final double CHARGE_GLOW_HEIGHT = 2.6D;

    // ---------- 锁定 ----------
    public static final double LOCK_RANGE = 16.0D;
    public static final int LOCK_CHECK_INTERVAL = 10;

    // ---------- 网络 ----------
    /** 服务端最多多少 tick 同步一次耐力等数值 */
    public static final int SYNC_INTERVAL = 3;
}
