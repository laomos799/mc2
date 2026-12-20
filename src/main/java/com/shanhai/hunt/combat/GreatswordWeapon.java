package com.shanhai.hunt.combat;

import java.util.EnumMap;
import java.util.Map;

/**
 * 大剑招式表（第一版唯一武器）。
 *
 * <p>数值取向：慢、重、可蓄力，靠取消窗口串连招，不靠数值堆叠。</p>
 */
public final class GreatswordWeapon implements ICombatWeapon {

    public static final String ID = "greatsword";
    public static final GreatswordWeapon INSTANCE = new GreatswordWeapon();

    private static final Map<ActionType, CombatMove> MOVES = new EnumMap<>(ActionType.class);

    static {
        //            前摇 判定 后摇 可取消起点 伤害 耐力 击退 触及 扇形角
        // 三段轻击：第 3 段是终结技，伤害与后摇都更大
        MOVES.put(ActionType.LIGHT_1, new CombatMove(5, 3, 10, 9, 6.0F, 8.0F, 0.20F, 2.6D, 80.0D));
        MOVES.put(ActionType.LIGHT_2, new CombatMove(5, 3, 12, 10, 7.0F, 9.0F, 0.25F, 2.6D, 80.0D));
        MOVES.put(ActionType.LIGHT_3, new CombatMove(8, 4, 18, 14, 12.0F, 14.0F, 0.60F, 2.8D, 90.0D));

        // 右键重击：慢、远、击退大
        MOVES.put(ActionType.HEAVY, new CombatMove(12, 4, 20, 17, 15.0F, 18.0F, 0.50F, 3.0D, 60.0D));

        // 蓄力斩：伤害按蓄力等级另算，释放时再扣耐力
        MOVES.put(ActionType.CHARGED_SLASH, new CombatMove(6, 4, 20, 12, 0.0F, 0.0F, 0.85F, 3.2D, 90.0D));

        // 斩上：前摇短，击退偏上挑，用于起手
        MOVES.put(ActionType.UP_SLASH, new CombatMove(7, 3, 16, 11, 10.0F, 12.0F, 0.35F, 2.8D, 70.0D));

        // 铁山靠：超短前摇、大击退，蓄力中的解围手段
        MOVES.put(ActionType.IRON_BODY, new CombatMove(4, 3, 14, 9, 7.0F, 10.0F, 1.20F, 2.2D, 70.0D));

        // 非攻击动作
        MOVES.put(ActionType.DODGE, new CombatMove(0, 0, CombatTuning.DODGE_TOTAL_TICKS, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D));
        MOVES.put(ActionType.DRAW, new CombatMove(0, 0, 8, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D));
        MOVES.put(ActionType.STOW, new CombatMove(0, 0, 8, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D));
        MOVES.put(ActionType.BLOCK, new CombatMove(0, 0, 0, 0, 0.0F, 0.0F, 0.0F, 0.0D, 0.0D));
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
    public float chargeDamage(int level) {
        return switch (level) {
            case 3 -> 30.0F;
            case 2 -> 20.0F;
            case 1 -> 12.0F;
            default -> 8.0F;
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
        return 3.2D;
    }
}
