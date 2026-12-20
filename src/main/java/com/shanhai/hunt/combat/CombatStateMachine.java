package com.shanhai.hunt.combat;

/**
 * 玩家战斗状态机（服务端权威 / 客户端预测共用）。
 *
 * <p>所有时间都使用所在世界的 game time（tick），服务端 tick 即判定真值：
 * 服务端推进同一份状态机并在 {@link CombatMove#hitOffset()} 结算伤害；
 * 客户端用同一份状态机做本地预测与动画，收到同步包后按输入确认情况校正。</p>
 */
public class CombatStateMachine {

    public CombatMode mode = CombatMode.EXPLORE;
    public ActionType action = ActionType.NONE;
    /** 当前动作开始的 game time */
    public int actionStart;
    /** 蓄力开始时间 */
    public int chargeStart;
    /** 蓄力等级 0..3（释放后保留本招等级用于结算） */
    public int chargeLevel;
    public float stamina = CombatTuning.MAX_STAMINA;
    /** 最近一次轻击段数，用于 HUD */
    public int comboStage;
    /** 连击命中计数 */
    public int comboHits;
    public int comboExpire;
    public int lastActionEnd;
    public int lastStaminaSpend = -10000;
    public int lockTarget = -1;
    /** 最近处理的输入序号（服务端回执给客户端） */
    public int seq;
    public int blockStart;
    /** 本次招式是否已结算过伤害（服务端用；客户端恒为 true） */
    public boolean hitDone = true;
    public ICombatWeapon weapon = WeaponRegistry.fallback();

    // ------------------------------------------------------------------
    // 时间轴查询
    // ------------------------------------------------------------------

    public CombatMove move() {
        if (weapon == null) {
            return null;
        }
        CombatMove move = weapon.move(action);
        if (move == null && action.isTimed()) {
            move = WeaponRegistry.fallback().move(action);
        }
        return move;
    }

    public int actionEnd() {
        CombatMove move = move();
        return actionStart + (move == null ? 0 : move.total());
    }

    public boolean isTimedAction() {
        return action.isTimed();
    }

    public boolean isIdle(int now) {
        return action == ActionType.NONE || (action.isTimed() && now >= actionEnd());
    }

    /** 当前是否处于可取消窗口（后摇中段之后） */
    public boolean inCancelWindow(int now) {
        CombatMove move = move();
        if (move == null || !action.isAttack()) {
            return false;
        }
        int t = now - actionStart;
        return t >= move.cancelFrom() && t < move.total();
    }

    public int chargeTicks(int now) {
        return action == ActionType.CHARGE ? Math.max(0, now - chargeStart) : 0;
    }

    /** 由时间推算蓄力等级；蓄力外返回已记录的等级 */
    public int computeChargeLevel(int now) {
        if (action != ActionType.CHARGE) {
            return chargeLevel;
        }
        int t = now - chargeStart;
        if (t >= CombatTuning.CHARGE_LEVEL_3) {
            return 3;
        }
        if (t >= CombatTuning.CHARGE_LEVEL_2) {
            return 2;
        }
        if (t >= CombatTuning.CHARGE_LEVEL_1) {
            return 1;
        }
        return 0;
    }

    public boolean isInvulnerable(int now) {
        if (action != ActionType.DODGE) {
            return false;
        }
        int t = now - actionStart;
        return t >= CombatTuning.DODGE_INVULN_START && t <= CombatTuning.DODGE_INVULN_END;
    }

    public boolean isParryWindow(int now) {
        return action == ActionType.BLOCK && now - blockStart <= CombatTuning.PARRY_WINDOW;
    }

    // ------------------------------------------------------------------
    // 输入 → 状态
    // ------------------------------------------------------------------

    public boolean requestLight(int now) {
        if (!mode.isCombat() || weapon == null || action == ActionType.CHARGE) {
            return false;
        }
        ActionType next = null;
        if (action == ActionType.BLOCK || isIdle(now)) {
            next = ActionType.LIGHT_1;
        } else if (action.isLight() && inCancelWindow(now)) {
            next = switch (action) {
                case LIGHT_1 -> ActionType.LIGHT_2;
                case LIGHT_2 -> ActionType.LIGHT_3;
                default -> ActionType.LIGHT_1;
            };
        }
        if (next == null) {
            return false;
        }
        CombatMove move = weapon.move(next);
        if (move == null || stamina < move.stamina()) {
            return false;
        }
        spend(now, move.stamina());
        begin(next, now);
        return true;
    }

    public boolean requestHeavy(int now) {
        if (!mode.isCombat() || weapon == null) {
            return false;
        }
        if (action == ActionType.CHARGE) {
            return requestIronBody(now);
        }
        if (!(isIdle(now) || action == ActionType.BLOCK || inCancelWindow(now))) {
            return false;
        }
        CombatMove move = weapon.move(ActionType.HEAVY);
        if (move == null || stamina < move.stamina()) {
            return false;
        }
        spend(now, move.stamina());
        begin(ActionType.HEAVY, now);
        return true;
    }

    public boolean requestUpSlash(int now) {
        if (!mode.isCombat() || weapon == null) {
            return false;
        }
        // 左键起手后 3 tick 内补右键时，允许在前摇阶段改成斩上（左右键同按）
        CombatMove current = move();
        boolean windupOverride = action.isAttack() && current != null
                && now - actionStart < Math.max(1, current.windup());
        if (!(isIdle(now) || action == ActionType.BLOCK || inCancelWindow(now) || windupOverride)) {
            return false;
        }
        CombatMove move = weapon.move(ActionType.UP_SLASH);
        if (move == null || stamina < move.stamina()) {
            return false;
        }
        spend(now, move.stamina());
        begin(ActionType.UP_SLASH, now);
        return true;
    }

    public boolean requestIronBody(int now) {
        if (action != ActionType.CHARGE) {
            return false;
        }
        CombatMove move = weapon.move(ActionType.IRON_BODY);
        if (move == null || stamina < move.stamina()) {
            return false;
        }
        spend(now, move.stamina());
        begin(ActionType.IRON_BODY, now);
        return true;
    }

    public boolean requestCharge(int now) {
        if (!mode.isCombat()) {
            return false;
        }
        if (action == ActionType.CHARGE) {
            return true;
        }
        if (!(isIdle(now) || inCancelWindow(now))) {
            return false;
        }
        if (stamina < CombatTuning.CHARGE_ENTRY_COST) {
            return false;
        }
        spend(now, CombatTuning.CHARGE_ENTRY_COST);
        action = ActionType.CHARGE;
        actionStart = now;
        chargeStart = now;
        chargeLevel = 0;
        hitDone = true;
        return true;
    }

    public boolean requestChargeRelease(int now) {
        if (action != ActionType.CHARGE) {
            return false;
        }
        int level = computeChargeLevel(now);
        while (level > 0 && stamina < weapon.chargeStaminaCost(level)) {
            level--;
        }
        spend(now, weapon.chargeStaminaCost(level));
        begin(ActionType.CHARGED_SLASH, now);
        chargeLevel = level;
        return true;
    }

    public boolean requestDodge(int now) {
        if (!mode.isCombat() || weapon == null || !weapon.supports(ActionType.DODGE)) {
            return false;
        }
        if (stamina < CombatTuning.DODGE_STAMINA) {
            return false;
        }
        if (!(isIdle(now) || action == ActionType.BLOCK || action == ActionType.CHARGE || inCancelWindow(now))) {
            return false;
        }
        spend(now, CombatTuning.DODGE_STAMINA);
        action = ActionType.DODGE;
        actionStart = now;
        hitDone = true;
        chargeLevel = 0;
        comboStage = 0;
        return true;
    }

    public boolean requestBlock(int now) {
        if (!mode.isCombat() || action == ActionType.BLOCK) {
            return false;
        }
        if (!(isIdle(now) || inCancelWindow(now))) {
            return false;
        }
        action = ActionType.BLOCK;
        actionStart = now;
        blockStart = now;
        hitDone = true;
        chargeLevel = 0;
        return true;
    }

    public boolean releaseBlock(int now) {
        if (action != ActionType.BLOCK) {
            return false;
        }
        action = ActionType.NONE;
        lastActionEnd = now;
        return true;
    }

    /** 耐力被打空：破防 */
    public void guardBreak(int now) {
        stamina = 0.0F;
        lastStaminaSpend = now;
        action = ActionType.NONE;
        lastActionEnd = now;
        hitDone = true;
    }

    public void spend(int now, float amount) {
        if (amount <= 0) {
            return;
        }
        stamina = Math.max(0.0F, stamina - amount);
        lastStaminaSpend = now;
    }

    private void begin(ActionType type, int now) {
        action = type;
        actionStart = now;
        hitDone = false;
        comboStage = type.lightStage();
    }

    // ------------------------------------------------------------------
    // 每 tick 推进
    // ------------------------------------------------------------------

    public void update(int now) {
        if (action.isTimed() && now >= actionEnd()) {
            action = ActionType.NONE;
            lastActionEnd = now;
            hitDone = false;
        }
        if (action == ActionType.CHARGE) {
            chargeLevel = computeChargeLevel(now);
        }
        if (now - lastStaminaSpend >= CombatTuning.STAMINA_REGEN_DELAY) {
            float rate = switch (action) {
                case BLOCK -> CombatTuning.STAMINA_REGEN_BLOCK;
                case CHARGE -> CombatTuning.STAMINA_REGEN_CHARGE;
                default -> action.isAttack() || action == ActionType.DODGE ? 0.0F : CombatTuning.STAMINA_REGEN_IDLE;
            };
            stamina = Math.min(CombatTuning.MAX_STAMINA, stamina + rate);
        }
        if (comboHits > 0 && now > comboExpire) {
            comboHits = 0;
        }
    }

    public void enterCombat(int now) {
        mode = CombatMode.COMBAT;
        action = ActionType.DRAW;
        actionStart = now;
        hitDone = true;
        chargeLevel = 0;
        comboStage = 0;
        comboHits = 0;
        stamina = Math.max(stamina, 30.0F);
    }

    public void exitCombat(int now) {
        mode = CombatMode.EXPLORE;
        action = ActionType.STOW;
        actionStart = now;
        hitDone = true;
        chargeLevel = 0;
        comboStage = 0;
        comboHits = 0;
        lockTarget = -1;
    }

    public void reset(int now) {
        mode = CombatMode.EXPLORE;
        action = ActionType.NONE;
        actionStart = now;
        chargeStart = now;
        chargeLevel = 0;
        stamina = CombatTuning.MAX_STAMINA;
        comboStage = 0;
        comboHits = 0;
        comboExpire = 0;
        lockTarget = -1;
        blockStart = now;
        lastStaminaSpend = now;
        hitDone = true;
    }

    public void copyFrom(CombatStateMachine other) {
        mode = other.mode;
        action = other.action;
        actionStart = other.actionStart;
        chargeStart = other.chargeStart;
        chargeLevel = other.chargeLevel;
        stamina = other.stamina;
        comboStage = other.comboStage;
        comboHits = other.comboHits;
        comboExpire = other.comboExpire;
        lastActionEnd = other.lastActionEnd;
        lastStaminaSpend = other.lastStaminaSpend;
        lockTarget = other.lockTarget;
        seq = other.seq;
        blockStart = other.blockStart;
        hitDone = true;
    }
}
