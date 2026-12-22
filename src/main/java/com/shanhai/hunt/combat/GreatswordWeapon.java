package com.shanhai.hunt.combat;

import java.util.EnumMap;
import java.util.Map;

/**
 * 大剑招式表（第一版唯一武器）。
 *
 * <p>数值取向：慢、重、可蓄力，靠取消窗口串连招，不靠数值堆叠。
 * 第二版把「肩撞」做成真正的位移技：前摇+判定期间沿朝向突进，带霸体减伤，
 * 用来取消蓄力、贴脸和调整朝向。</p>
 */
public final class GreatswordWeapon implements ICombatWeapon {

    public static final String ID = "greatsword";
    public static final GreatswordWeapon INSTANCE = new GreatswordWeapon();

    private static final Map<ActionType, CombatMove> MOVES = new EnumMap<>(ActionType.class);

    static {
        //            前摇 判定 后摇 可取消起点 伤害 耐力 击退 触及 扇形角 突进
        // 0.2.2：没有轻击。左键=蓄力斩，右键=重击/肩撞。
        // 触及与扇形都比模型（3 格）略大，保证「看得见的刃」能打到。
        // 旋转劈：360° 横扫，命中全周；不耗耐力（0.2.2 耐力只给闪避）
        MOVES.put(ActionType.SPIN_SLASH, new CombatMove(10, 4, 16, 999, 13.0F, 0.0F, 0.60F, 4.0D, 360.0D, 0.0F));

        // 蓄力斩：伤害按蓄力等级另算，释放时再扣耐力；扇形 130° 覆盖横扫
        MOVES.put(ActionType.CHARGED_SLASH, new CombatMove(6, 4, 20, 999, 0.0F, 0.0F, 0.85F, 4.6D, 130.0D, 0.0F));

        // 肩撞：短前摇 + 突进，蓄力中的解围与贴脸手段；后摇可接蓄力/重击
        MOVES.put(ActionType.IRON_BODY, new CombatMove(4, 3, 12, 999, 9.0F, 0.0F, 1.20F, 3.6D, 90.0D,
                CombatTuning.IRON_BODY_DASH_POWER));

        // 非攻击动作
        MOVES.put(ActionType.DODGE, new CombatMove(0, 0, CombatTuning.DODGE_TOTAL_TICKS, 0,
                0.0F, 0.0F, 0.0F, 0.0D, 0.0D, 0.0F));
        MOVES.put(ActionType.DRAW, new CombatMove(0, 0, 8, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D, 0.0F));
        MOVES.put(ActionType.STOW, new CombatMove(0, 0, 8, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D, 0.0F));
        MOVES.put(ActionType.BLOCK, new CombatMove(0, 0, 0, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D, 0.0F));
    }

    private GreatswordWeapon() {
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public CombatMove move(ActionType type) {
        return MOVES.get(type);
    }

    @Override
    @Override
    public float chargeStaminaCost(int level) {
        return 0.0F;
    }

    @Override
    public float chargeDamage(int level) {
        return switch (level) {
            case 3 -> 32.0F;
            case 2 -> 21.0F;
            case 1 -> 13.0F;
            default -> 9.0F;
        };
    }

    @Override
    public float chargeStaminaCost(int level) {
        return switch (level) {
            case 3 -> CombatTuning.CHARGE_COST_LEVEL_3;
            case 2 -> CombatTuning.CHARGE_COST_LEVEL_2;
            default -> CombatTuning.CHARGE_COST_LEVEL_1;
        };
    }

    @Override
    public double reach() {
        // 模型 3 格 + 判定 4 格：视觉与命中大致对齐（扇形在招式表里另调）
        return 4.0D;
    }
}
