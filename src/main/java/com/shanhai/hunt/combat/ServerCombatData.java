package com.shanhai.hunt.combat;

import net.minecraft.world.item.ItemStack;

/**
 * 服务端每个玩家的战斗数据（权威）。
 */
public class ServerCombatData {
    public final CombatStateMachine machine = new CombatStateMachine();

    /** 拔刀前主手的东西，收刀时原样还回去 */
    public ItemStack savedMainHand = ItemStack.EMPTY;

    public CombatMode lastSyncMode = CombatMode.EXPLORE;
    public ActionType lastSyncAction = ActionType.NONE;
    public int lastSyncActionStart = -1;
    public int lastSyncSeq = -1;
    public float lastSyncFacing = Float.NaN;
    public int syncCooldown;
    public int lockCheckCooldown;
    /** 上一 tick 的动作，用于闪避结束后把身体/头朝向复位 */
    public ActionType previousAction = ActionType.NONE;
    /** 上次「体力不足」提示的时间，避免刷屏 */
    public int staminaHintAt = -1000;
}
