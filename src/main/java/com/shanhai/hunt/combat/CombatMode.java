package com.shanhai.hunt.combat;

/**
 * 玩家双模式：非战斗沿用原版，战斗为「拔刀姿态」。
 */
public enum CombatMode {
    EXPLORE,
    COMBAT;

    public boolean isCombat() {
        return this == COMBAT;
    }
}
