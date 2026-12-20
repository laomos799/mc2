package com.shanhai.hunt.combat;

/**
 * 武器通用接口：后续太刀等武器只需实现该接口并注册招式表。
 * 判定、耐力、连招、蓄力等通用逻辑都由状态机读取招式表驱动。
 */
public interface ICombatWeapon {

    /** 武器标识（用于调试与显示） */
    String id();

    /** 招式表；未定义的动作返回 null，表示该武器不支持 */
    CombatMove move(ActionType type);

    /** 蓄力斩伤害（level 0..3） */
    float chargeDamage(int level);

    /** 蓄力斩释放时的耐力消耗 */
    float chargeStaminaCost(int level);

    default int maxChargeLevel() {
        return 3;
    }

    /** 基础触及距离（格） */
    default double reach() {
        return 3.2D;
    }

    /** 是否允许该动作 */
    default boolean supports(ActionType type) {
        return move(type) != null;
    }
}
