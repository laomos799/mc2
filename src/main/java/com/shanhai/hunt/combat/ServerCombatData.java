package com.shanhai.hunt.combat;

import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatMode;

/**
 * 服务端每个玩家的战斗数据（权威）。
 */
public class ServerCombatData {
    public final CombatStateMachine machine = new CombatStateMachine();

    public CombatMode lastSyncMode = CombatMode.EXPLORE;
    public ActionType lastSyncAction = ActionType.NONE;
    public int lastSyncActionStart = -1;
    public int lastSyncSeq = -1;
    public int syncCooldown;
    public int lockCheckCooldown;
}
