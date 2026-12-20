package com.shanhai.hunt.combat;

/**
 * 战斗动作类型。服务端 tick 时间轴是判定真值，客户端只做预测与演出。
 */
public enum ActionType {
    NONE,
    /** 切战斗时从后背拔武器 */
    DRAW,
    /** 切回非战斗时收刀 */
    STOW,

    LIGHT_1,
    LIGHT_2,
    LIGHT_3,
    /** 右键重击 */
    HEAVY,
    /** 左键长按蓄力后的释放斩 */
    CHARGED_SLASH,
    /** 左右键同按：斩上 */
    UP_SLASH,
    /** 蓄力中右键：铁山靠 */
    IRON_BODY,

    /** 蓄力状态（无招式时间轴，按住持续） */
    CHARGE,
    DODGE,
    /** 按住持续格挡 */
    BLOCK;

    public boolean isAttack() {
        return switch (this) {
            case LIGHT_1, LIGHT_2, LIGHT_3, HEAVY, CHARGED_SLASH, UP_SLASH, IRON_BODY -> true;
            default -> false;
        };
    }

    public boolean isTimed() {
        return this != NONE && this != BLOCK && this != CHARGE;
    }

    public boolean isLight() {
        return this == LIGHT_1 || this == LIGHT_2 || this == LIGHT_3;
    }

    /** 轻击连招段数，非轻击返回 0 */
    public int lightStage() {
        return switch (this) {
            case LIGHT_1 -> 1;
            case LIGHT_2 -> 2;
            case LIGHT_3 -> 3;
            default -> 0;
        };
    }
}
