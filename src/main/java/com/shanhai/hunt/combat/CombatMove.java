package com.shanhai.hunt.combat;

/**
 * 单个招式的服务端时间轴。
 *
 * <p>时间单位是 tick（20 TPS）：
 * <ul>
 *     <li>{@code windup} 前摇：不可取消、不结算伤害</li>
 *     <li>{@code active} 判定帧：在 windup 结束的那一 tick 结算一次</li>
 *     <li>{@code recovery} 后摇：从 {@code cancelFrom} 开始允许被下一招/闪避取消</li>
 * </ul>
 *
 * @param damage      基础伤害
 * @param stamina     耐力消耗
 * @param knockback   击退强度
 * @param reach       额外触及距离（格）
 * @param arcDegrees  水平扇形判定角
 * @param dash        前摇+判定期间沿朝向的突进速度（0 表示不位移），用于肩撞
 */
public record CombatMove(int windup, int active, int recovery, int cancelFrom,
                         float damage, float stamina, float knockback,
                         double reach, double arcDegrees, float dash) {

    public CombatMove(int windup, int active, int recovery, int cancelFrom,
                      float damage, float stamina, float knockback,
                      double reach, double arcDegrees) {
        this(windup, active, recovery, cancelFrom, damage, stamina, knockback, reach, arcDegrees, 0.0F);
    }

    public int total() {
        return windup + active + recovery;
    }

    /** 伤害结算的 tick 偏移（相对 actionStart） */
    public int hitOffset() {
        return windup;
    }

    /** 是否处于前摇/判定（可结算、不可被普通取消） */
    public boolean inWindup(int t) {
        return t < windup + active;
    }
}
