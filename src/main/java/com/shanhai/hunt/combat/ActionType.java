package com.shanhai.hunt.combat;

/**
 * 战斗动作类型。服务端 tick 时间轴是判定真值，客户端只做预测与演出。
 *
 * <p>0.2.2 起删掉轻击三段与斩上：战斗态左键只剩「蓄力斩」一条路径，
 * 右键是重击 / 肩撞。这样状态机只有一条主线和三个分支，不会再出现
 * 「轻击接重击」「轻2 接肩撞」这类容易串味、也难调手感的连段。</p>
 */
public enum ActionType {
    NONE,
    /** 切战斗时从后背拔武器 */
    DRAW,
    /** 切回非战斗时收刀 */
    STOW,

    /** 右键旋转劈：360° 横扫，命中全周 */
    SPIN_SLASH,
    /** 左键按住蓄力、松手释放的蓄力斩 */
    CHARGED_SLASH,
    /** 蓄力中右键 / 重击后摇接：肩撞 */
    IRON_BODY,

    /** 蓄力状态（无招式时间轴，按住持续） */
    CHARGE,
    DODGE,
    /** 按住持续格挡 */
    BLOCK;

    /** 是否有命中判定时间轴 */
    public boolean isAttack() {
        return this == SPIN_SLASH || this == CHARGED_SLASH || this == IRON_BODY;
    }

    public boolean isTimed() {
        return this != NONE && this != BLOCK && this != CHARGE;
    }
}
