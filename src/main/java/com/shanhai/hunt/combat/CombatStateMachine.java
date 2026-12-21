package com.shanhai.hunt.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * 玩家战斗状态机（服务端权威 / 客户端预测共用）。
 *
 * <p>所有时间都使用所在世界的 game time（tick），服务端 tick 即判定真值：
 * 服务端推进同一份状态机并在 {@link CombatMove#hitOffset()} 结算伤害；
 * 客户端用同一份状态机做本地预测与动画，收到同步包后按输入确认情况校正。</p>
 *
 * <p>第二版新增：连段转移表、输入缓冲、肩撞（突进 + 霸体 + 取消蓄力）、
 * 权威朝向 {@link #facingYaw}（服务端判定与双端表现统一）、闪避位移方向 {@link #moveYaw}。</p>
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

    // ---------- 第二版新增 ----------
    /** 本次动作的权威朝向（度）。攻击/蓄力/闪避/肩撞时锁死，服务端判定与双端表现都用它 */
    public float facingYaw;
    /** 蓄力锁定朝向（蓄力期间不变，只能靠肩撞改） */
    public float chargeYaw;
    /** 闪避 / 肩撞的位移方向（度） */
    public float moveYaw;
    /** 输入缓冲：在取消窗口开启时自动执行 */
    public InputAction buffered;
    public int bufferedAt;
    public int bufferedIndex = -1;
    /** 连段路线（最近若干招，HUD 与 /combat status 用） */
    public final List<ActionType> route = new ArrayList<>();
    /** 内部：正在执行缓冲输入时置 true，避免失败后反复自我缓冲 */
    private boolean flushing;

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

    /** 肩撞霸体：前摇与被撞开的那几 tick 减伤且不被打断 */
    public boolean isHyperArmor(int now) {
        return action == ActionType.IRON_BODY && now - actionStart <= CombatTuning.IRON_BODY_ARMOR_TICKS;
    }

    /** 蓄力定身：不能移动、不能转向 */
    public boolean isRooted(int now) {
        return CombatTuning.CHARGE_ROOTED && action == ActionType.CHARGE;
    }

    /** 动作进行到第几 tick（HUD/调试用） */
    public int actionTick(int now) {
        return action == ActionType.NONE ? 0 : now - actionStart;
    }

    // ------------------------------------------------------------------
    // 输入 → 状态
    // ------------------------------------------------------------------

    public boolean requestLight(int now) {
        return requestAttack(nextLight(), now, false);
    }

    public boolean requestHeavy(int now) {
        if (action == ActionType.CHARGE) {
            return requestIronBody(now);
        }
        // 轻2 的取消窗口内右键 = 肩撞（连段：轻1 → 轻2 → 肩撞 → 蓄力斩）
        if (action == ActionType.LIGHT_2 && inCancelWindow(now) && allowed(ActionType.LIGHT_2, ActionType.IRON_BODY)) {
            return requestIronBody(now);
        }
        return requestAttack(ActionType.HEAVY, now, false);
    }

    public boolean requestUpSlash(int now) {
        // 左键起手后 3 tick 内补右键时，允许在前摇阶段改成斩上（左右键同按）
        return requestAttack(ActionType.UP_SLASH, now, true);
    }

    /** 轻击连段：轻1 → 轻2 → 轻3 → 轻1 */
    private ActionType nextLight() {
        return switch (action) {
            case LIGHT_1 -> ActionType.LIGHT_2;
            case LIGHT_2 -> ActionType.LIGHT_3;
            default -> ActionType.LIGHT_1;
        };
    }

    private boolean requestAttack(ActionType next, int now, boolean allowWindupOverride) {
        if (!mode.isCombat() || weapon == null || action == ActionType.CHARGE) {
            return false;
        }
        CombatMove move = weapon.move(next);
        if (move == null) {
            return false;
        }
        if (!canStartAttack(next, now, allowWindupOverride)) {
            buffer(toInput(next), -1, now);
            return false;
        }
        if (stamina < move.stamina()) {
            return false;
        }
        spend(now, move.stamina());
        begin(next, now);
        return true;
    }

    private boolean canStartAttack(ActionType next, int now, boolean allowWindupOverride) {
        if (isIdle(now) || action == ActionType.BLOCK) {
            return true;
        }
        if (action == ActionType.DODGE || action == ActionType.DRAW || action == ActionType.STOW) {
            return false;
        }
        if (action.isAttack() && inCancelWindow(now)) {
            return allowed(action, next);
        }
        if (allowWindupOverride && action.isAttack()) {
            CombatMove current = move();
            if (current != null && now - actionStart < Math.max(1, current.windup())) {
                return allowed(action, next);
            }
        }
        return false;
    }

    /**
     * 连段转移表：当前招式在取消窗口内可以接哪些招。
     * 这是「连段」的唯一事实来源，HUD、命令、服务端校验都读它。
     */
    public static boolean allowed(ActionType from, ActionType to) {
        if (from == null || to == null) {
            return false;
        }
        if (from == ActionType.NONE || from == ActionType.BLOCK || from == ActionType.DRAW
                || from == ActionType.STOW) {
            return to.isAttack();
        }
        if (!from.isAttack()) {
            return false;
        }
        return switch (from) {
            case LIGHT_1 -> to == ActionType.LIGHT_2 || to == ActionType.HEAVY
                    || to == ActionType.UP_SLASH;
            case LIGHT_2 -> to == ActionType.LIGHT_3 || to == ActionType.HEAVY
                    || to == ActionType.IRON_BODY || to == ActionType.UP_SLASH;
            case LIGHT_3 -> to == ActionType.UP_SLASH || to == ActionType.HEAVY;
            case HEAVY -> to == ActionType.LIGHT_1 || to == ActionType.UP_SLASH;
            case UP_SLASH -> to == ActionType.LIGHT_1 || to == ActionType.LIGHT_2;
            case IRON_BODY -> to == ActionType.CHARGED_SLASH || to == ActionType.LIGHT_1;
            case CHARGED_SLASH -> to == ActionType.LIGHT_1 || to == ActionType.HEAVY;
            default -> false;
        };
    }

    /**
     * 铁山靠 / 肩撞：
     * <ul>
     *     <li>蓄力中随时可触发：取消蓄力、突进、霸体、把朝向改成输入方向</li>
     *     <li>轻2 的取消窗口内也可接</li>
     *     <li>肩撞后可接蓄力斩或轻击</li>
     * </ul>
     */
    public boolean requestIronBody(int now) {
        if (!mode.isCombat() || weapon == null) {
            return false;
        }
        CombatMove move = weapon.move(ActionType.IRON_BODY);
        if (move == null) {
            return false;
        }
        boolean fromCharge = action == ActionType.CHARGE;
        boolean fromCombo = action.isAttack() && inCancelWindow(now) && allowed(action, ActionType.IRON_BODY);
        if (!(fromCharge || isIdle(now) || action == ActionType.BLOCK || fromCombo)) {
            buffer(InputAction.IRON_BODY, -1, now);
            return false;
        }
        if (stamina < move.stamina()) {
            return false;
        }
        spend(now, move.stamina());
        int carried = fromCharge ? chargeLevel : 0;
        begin(ActionType.IRON_BODY, now);
        // 肩撞后接蓄力斩：把蓄力等级带到下一招
        chargeLevel = Math.max(carried, 0);
        return true;
    }

    public boolean requestCharge(int now) {
        if (!mode.isCombat() || weapon == null) {
            return false;
        }
        if (action == ActionType.CHARGE) {
            return true;
        }
        boolean fromCombo = action.isAttack() && inCancelWindow(now)
                && allowed(action, ActionType.CHARGED_SLASH);
        if (!(isIdle(now) || action == ActionType.BLOCK || fromCombo)) {
            buffer(InputAction.CHARGE, -1, now);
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
        chargeYaw = facingYaw;
        hitDone = true;
        pushRoute(ActionType.CHARGE);
        return true;
    }

    public boolean requestChargeRelease(int now) {
        if (action == ActionType.CHARGE) {
            int level = computeChargeLevel(now);
            while (level > 0 && stamina < weapon.chargeStaminaCost(level)) {
                level--;
            }
            spend(now, weapon.chargeStaminaCost(level));
            begin(ActionType.CHARGED_SLASH, now);
            chargeLevel = level;
            return true;
        }
        // 肩撞后直接接蓄力斩（1 阶），按怪猎大剑的「撞→真蓄」手感
        if (action == ActionType.IRON_BODY && inCancelWindow(now)) {
            int level = Math.max(CombatTuning.IRON_BODY_FOLLOWUP_CHARGE_LEVEL, chargeLevel);
            while (level > 0 && stamina < weapon.chargeStaminaCost(level)) {
                level--;
            }
            if (stamina < weapon.chargeStaminaCost(level)) {
                return false;
            }
            spend(now, weapon.chargeStaminaCost(level));
            begin(ActionType.CHARGED_SLASH, now);
            chargeLevel = level;
            return true;
        }
        return false;
    }

    public boolean requestDodge(int now) {
        if (!mode.isCombat() || weapon == null || !weapon.supports(ActionType.DODGE)) {
            return false;
        }
        if (stamina < CombatTuning.DODGE_STAMINA) {
            return false;
        }
        if (!(isIdle(now) || action == ActionType.BLOCK || action == ActionType.CHARGE
                || inCancelWindow(now))) {
            buffer(InputAction.DODGE, -1, now);
            return false;
        }
        spend(now, CombatTuning.DODGE_STAMINA);
        action = ActionType.DODGE;
        actionStart = now;
        hitDone = true;
        chargeLevel = 0;
        comboStage = 0;
        pushRoute(ActionType.DODGE);
        return true;
    }

    public boolean requestBlock(int now) {
        if (!mode.isCombat() || action == ActionType.BLOCK) {
            return false;
        }
        if (!(isIdle(now) || inCancelWindow(now) || action == ActionType.CHARGE)) {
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
        buffered = null;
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
        pushRoute(type);
    }

    // ------------------------------------------------------------------
    // 输入缓冲
    // ------------------------------------------------------------------

    /** 把被拒绝的输入存起来，等取消窗口开启时自动执行 */
    public void buffer(InputAction input, int targetIndex, int now) {
        if (flushing || input == null) {
            return;
        }
        buffered = input;
        bufferedAt = now;
        bufferedIndex = targetIndex;
    }

    public boolean hasBuffered(int now) {
        return buffered != null && now - bufferedAt <= CombatTuning.INPUT_BUFFER_TICKS;
    }

    @SuppressWarnings("unused")
    public InputAction buffered() {
        return buffered;
    }

    private void flushBuffer(int now) {
        if (buffered == null) {
            return;
        }
        if (now - bufferedAt > CombatTuning.INPUT_BUFFER_TICKS) {
            buffered = null;
            return;
        }
        InputAction input = buffered;
        flushing = true;
        boolean done;
        try {
            done = switch (input) {
                case LIGHT -> requestLight(now);
                case HEAVY -> requestHeavy(now);
                case UP_SLASH -> requestUpSlash(now);
                case IRON_BODY -> requestIronBody(now);
                case CHARGE -> requestCharge(now);
                case CHARGE_RELEASE -> requestChargeRelease(now);
                case DODGE -> requestDodge(now);
                case BLOCK -> requestBlock(now);
                default -> false;
            };
        } finally {
            flushing = false;
        }
        if (done) {
            buffered = null;
            bufferedIndex = -1;
        }
    }

    private static InputAction toInput(ActionType type) {
        return switch (type) {
            case LIGHT_1, LIGHT_2, LIGHT_3 -> InputAction.LIGHT;
            case HEAVY -> InputAction.HEAVY;
            case UP_SLASH -> InputAction.UP_SLASH;
            case IRON_BODY -> InputAction.IRON_BODY;
            case CHARGED_SLASH -> InputAction.CHARGE_RELEASE;
            default -> null;
        };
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
                default -> action.isAttack() || action == ActionType.DODGE ? 0.0F
                        : CombatTuning.STAMINA_REGEN_IDLE;
            };
            stamina = Math.min(CombatTuning.MAX_STAMINA, stamina + rate);
        }
        flushBuffer(now);
        if (comboHits > 0 && now > comboExpire) {
            comboHits = 0;
        }
        if (comboStage > 0 && action == ActionType.NONE && now - lastActionEnd > CombatTuning.COMBO_EXPIRE) {
            comboStage = 0;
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
        buffered = null;
        route.clear();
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
        buffered = null;
        route.clear();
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
        lastActionEnd = now;
        hitDone = true;
        facingYaw = 0.0F;
        chargeYaw = 0.0F;
        moveYaw = 0.0F;
        buffered = null;
        bufferedAt = 0;
        bufferedIndex = -1;
        route.clear();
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
        facingYaw = other.facingYaw;
        chargeYaw = other.chargeYaw;
        moveYaw = other.moveYaw;
        hitDone = true;
    }

    // ------------------------------------------------------------------
    // 连段信息（HUD / 命令 / 调试）
    // ------------------------------------------------------------------

    private void pushRoute(ActionType type) {
        route.add(type);
        while (route.size() > CombatTuning.ROUTE_LENGTH) {
            route.remove(0);
        }
    }

    public String routeText() {
        if (route.isEmpty()) {
            return "—";
        }
        StringBuilder builder = new StringBuilder();
        for (ActionType type : route) {
            if (builder.length() > 0) {
                builder.append(" > ");
            }
            builder.append(shortName(type));
        }
        return builder.toString();
    }

    /** 当前可以接的招（HUD 用） */
    public String nextOptions(int now) {
        List<String> options = new ArrayList<>();
        if (!mode.isCombat()) {
            return "—";
        }
        if (action == ActionType.CHARGE) {
            options.add("肩撞");
            options.add("松开释放");
            return String.join(" / ", options);
        }
        if (!(isIdle(now) || action == ActionType.BLOCK || inCancelWindow(now))) {
            return "后摇中";
        }
        for (ActionType candidate : new ActionType[]{ActionType.LIGHT_1, ActionType.LIGHT_2,
                ActionType.LIGHT_3, ActionType.HEAVY, ActionType.UP_SLASH, ActionType.IRON_BODY}) {
            if (action.isAttack() && !allowed(action, candidate)) {
                continue;
            }
            if (candidate == ActionType.LIGHT_1 && action == ActionType.LIGHT_1) {
                continue;
            }
            options.add(shortName(candidate));
        }
        options.add("蓄力");
        return options.isEmpty() ? "—" : String.join(" / ", options);
    }

    public static String shortName(ActionType type) {
        return switch (type) {
            case NONE -> "—";
            case DRAW -> "拔刀";
            case STOW -> "收刀";
            case LIGHT_1 -> "轻1";
            case LIGHT_2 -> "轻2";
            case LIGHT_3 -> "轻3";
            case HEAVY -> "重击";
            case CHARGED_SLASH -> "蓄力斩";
            case UP_SLASH -> "斩上";
            case IRON_BODY -> "肩撞";
            case CHARGE -> "蓄力";
            case DODGE -> "闪避";
            case BLOCK -> "防御";
        };
    }
}
