package com.shanhai.hunt.combat;

/**
 * 玩家战斗状态机（服务端权威 / 客户端预测共用）。
 *
 * <p>0.2.2 重写：删掉轻击三段与斩上，蓄力改成**单一 CHARGE 状态 + 显式转移**：</p>
 * <ul>
 *     <li>{@link #startCharge(int)}：开始蓄力（重复调用幂等，不会重置计时）</li>
 *     <li>{@link #holdCharge(int)}：每 tick 推进蓄力等级，满 tick 自动过蓄</li>
 *     <li>{@link #releaseCharge(int)}：松手释放蓄力斩（重复调用只生效一次）</li>
 *     <li>{@link #tackleCancel(int)}：蓄力中右键 → 肩撞取消（清空蓄力层、改朝向）</li>
 *     <li>{@link #cancelCharge(int, String)}：Tab / 开背包 / 死亡 / 切物品等强制取消</li>
 * </ul>
 *
 * <p>所有转移都会记录 {@link #lastTransition} 与 {@link #transitionAt}，
 * 方便 {@code /combat charge} 和日志排查「蓄力卡住 / 自己放 / 按不出来」。</p>
 *
 * <p>这个类不依赖任何 Minecraft 类，可以直接单元测试（见 {@code ChargeStateTest}）。</p>
 */
public class CombatStateMachine {

    public CombatMode mode = CombatMode.EXPLORE;
    public ActionType action = ActionType.NONE;
    /** 当前动作开始的 game time */
    public int actionStart;
    /** 蓄力开始时间 */
    public int chargeStart;
    /** 蓄力已经持续的 tick（holdCharge 每 tick 刷新） */
    public int chargeTick;
    /** 蓄力等级 0..3（释放后保留本招等级用于结算） */
    public int chargeLevel;
    /** 蓄力是否仍处于「按住」状态（松手/被取消后为 false） */
    public boolean chargeHeld;
    /** 本次蓄力是否过蓄自动释放 */
    public boolean overcharged;

    public float stamina = CombatTuning.MAX_STAMINA;
    public int lastActionEnd;
    public int lastStaminaSpend = -10000;
    public int lockTarget = -1;
    /** 最近处理的输入序号（服务端回执给客户端） */
    public int seq;
    public int blockStart;
    /** 本次招式是否已结算过伤害（服务端用；客户端恒为 true） */
    public boolean hitDone = true;
    public ICombatWeapon weapon;

    // ---------- 朝向 ----------
    /** 本次动作的权威朝向（度）。攻击/蓄力/闪避/肩撞时锁死，服务端判定与双端表现都用它 */
    public float facingYaw;
    /** 蓄力锁定朝向（蓄力期间不变，只能靠肩撞改） */
    public float chargeYaw;
    /** 闪避 / 肩撞的位移方向（度） */
    public float moveYaw;

    // ---------- 调试 ----------
    /** 最近一次状态转移的原因（HUD/命令/日志） */
    public String lastTransition = "init";
    public int transitionAt;
    /** 被拒绝的输入缓冲（只保留重击 / 蓄力 / 肩撞 / 闪避） */
    public InputAction buffered;
    public int bufferedAt;
    private boolean flushing;
    /** 最近一次输入被拒绝的原因（命令排查用） */
    public String lastReject = "—";

    // ------------------------------------------------------------------
    // 时间轴查询
    // ------------------------------------------------------------------

    public CombatMove move() {
        return weapon == null ? null : weapon.move(action);
    }

    public int actionEnd() {
        CombatMove move = move();
        return actionStart + (move == null ? 0 : move.total());
    }

    public boolean isIdle(int now) {
        return action == ActionType.NONE || (action.isTimed() && now >= actionEnd());
    }

    public boolean inCancelWindow(int now) {
        CombatMove move = move();
        if (move == null || !action.isAttack()) {
            return false;
        }
        int t = now - actionStart;
        return t >= move.cancelFrom() && t < move.total();
    }

    public int chargeTicks(int now) {
        return action == ActionType.CHARGE ? Math.max(0, now - chargeStart) : chargeTick;
    }

    public int computeChargeLevel(int now) {
        if (action != ActionType.CHARGE) {
            return chargeLevel;
        }
        return levelForTicks(Math.max(0, now - chargeStart));
    }

    /** 把 tick 映射成 0..3 阶（唯一的等级定义处） */
    public static int levelForTicks(int ticks) {
        if (ticks >= CombatTuning.CHARGE_LEVEL_3) {
            return 3;
        }
        if (ticks >= CombatTuning.CHARGE_LEVEL_2) {
            return 2;
        }
        if (ticks >= CombatTuning.CHARGE_LEVEL_1) {
            return 1;
        }
        return 0;
    }

    /** 剑身发光等级：只在蓄力中亮，松手/取消后立刻熄灭 */
    public int glowLevel(int now) {
        return action == ActionType.CHARGE ? computeChargeLevel(now) : 0;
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

    /** 肩撞霸体：前摇 + 判定这段窗口内不被打断（伤害减免见 CombatTuning，默认 0） */
    public boolean isHyperArmor(int now) {
        return action == ActionType.IRON_BODY && now - actionStart <= CombatTuning.IRON_BODY_ARMOR_TICKS;
    }

    /** 蓄力定身：不能移动、不能转向 */
    public boolean isRooted(int now) {
        return CombatTuning.CHARGE_ROOTED && action == ActionType.CHARGE;
    }

    public int actionTick(int now) {
        return action == ActionType.NONE ? 0 : now - actionStart;
    }

    // ------------------------------------------------------------------
    // 蓄力：显式 start / hold / release / tackle-cancel / overcharge
    // ------------------------------------------------------------------

    /** 开始蓄力。重复调用幂等：已经在蓄力时只把 held 重新置真，不重置计时。 */
    public boolean startCharge(int now) {
        if (!mode.isCombat() || weapon == null) {
            return reject("start:not-combat");
        }
        if (action == ActionType.CHARGE) {
            chargeHeld = true;
            return true;
        }
        if (!canStartCharge(now)) {
            buffer(InputAction.CHARGE, now);
            return reject("start:busy=" + action);
        }
        if (stamina < CombatTuning.CHARGE_ENTRY_COST) {
            return reject("start:stamina");
        }
        spend(now, CombatTuning.CHARGE_ENTRY_COST);
        action = ActionType.CHARGE;
        actionStart = now;
        chargeStart = now;
        chargeTick = 0;
        chargeLevel = 0;
        chargeHeld = true;
        overcharged = false;
        chargeYaw = facingYaw;
        moveYaw = facingYaw;
        hitDone = true;
        buffered = null;
        transition("charge-start", now);
        return true;
    }

    /** 每 tick 推进蓄力，返回当前等级。满 tick 自动过蓄释放。 */
    public int holdCharge(int now) {
        if (action != ActionType.CHARGE) {
            return chargeLevel;
        }
        chargeTick = Math.max(0, now - chargeStart);
        int level = levelForTicks(chargeTick);
        if (level != chargeLevel) {
            chargeLevel = level;
            transition("charge-level-" + level, now);
        }
        if (chargeTick >= CombatTuning.CHARGE_MAX) {
            overcharge(now);
        }
        return chargeLevel;
    }

    /** 过蓄：满 tick 自动放，按最高阶结算，并记录过蓄标记供 HUD 提示。 */
    public boolean overcharge(int now) {
        if (action != ActionType.CHARGE) {
            return false;
        }
        overcharged = true;
        chargeLevel = levelForTicks(chargeTick);
        transition("charge-overcharge", now);
        return releaseCharge(now);
    }

    /** 松手释放。重复调用只生效一次（chargeHeld 归零后直接返回 false）。 */
    public boolean releaseCharge(int now) {
        if (action != ActionType.CHARGE || !chargeHeld) {
            return false;
        }
        chargeHeld = false;
        int level = levelForTicks(Math.max(0, now - chargeStart));
        while (level > 0 && stamina < weapon.chargeStaminaCost(level)) {
            level--;
        }
        spend(now, weapon.chargeStaminaCost(level));
        chargeLevel = level;
        begin(ActionType.CHARGED_SLASH, now);
        transition("charge-release-L" + level + (overcharged ? "(over)" : ""), now);
        return true;
    }

    /** 蓄力中右键：肩撞取消蓄力（清空蓄力层，但保留「撞后接蓄力」的起手等级）。 */
    public boolean tackleCancel(int now) {
        if (action != ActionType.CHARGE) {
            return false;
        }
        chargeHeld = false;
        chargeLevel = 0;
        boolean started = requestIronBody(now);
        if (!started) {
            transition("tackle-failed", now);
        }
        return started;
    }

    /** 强制取消蓄力（Tab / 开背包 / 死亡 / 切物品 / 客户端兜底）。 */
    public boolean cancelCharge(int now, String reason) {
        if (action != ActionType.CHARGE) {
            return false;
        }
        chargeHeld = false;
        chargeLevel = 0;
        chargeTick = 0;
        action = ActionType.NONE;
        lastActionEnd = now;
        hitDone = true;
        buffered = null;
        transition("charge-cancel:" + reason, now);
        return true;
    }

    private boolean canStartCharge(int now) {
        if (isIdle(now) || action == ActionType.BLOCK) {
            return true;
        }
        if (action == ActionType.DODGE || action == ActionType.DRAW || action == ActionType.STOW) {
            return false;
        }
        return action.isAttack() && inCancelWindow(now);
    }

    // ------------------------------------------------------------------
    // 其它动作
    // ------------------------------------------------------------------

    /** 右键：非蓄力 = 旋转劈；蓄力中 = 肩撞（见 {@link #tackleCancel}，由调用方分流） */
    public boolean requestSpin(int now) {
        if (action == ActionType.CHARGE) {
            return tackleCancel(now);
        }
        return requestAttack(ActionType.SPIN_SLASH, now);
    }

    private boolean requestAttack(ActionType next, int now) {
        if (!mode.isCombat() || weapon == null) {
            return reject("attack:not-combat");
        }
        CombatMove move = weapon.move(next);
        if (move == null) {
            return reject("attack:no-move");
        }
        if (!canStartAttack(now)) {
            buffer(next == ActionType.SPIN_SLASH ? InputAction.SPIN : InputAction.CHARGE, now);
            return reject("attack:busy=" + action);
        }
        if (stamina < move.stamina()) {
            return reject("attack:stamina");
        }
        spend(now, move.stamina());
        begin(next, now);
        transition("attack:" + next, now);
        return true;
    }

    private boolean canStartAttack(int now) {
        if (isIdle(now) || action == ActionType.BLOCK) {
            return true;
        }
        if (action == ActionType.DODGE || action == ActionType.DRAW || action == ActionType.STOW) {
            return false;
        }
        return action.isAttack() && inCancelWindow(now);
    }

    /**
     * 招式转移表：保留下来只用于「后摇里能接什么」的校验与 HUD 提示。
     * 0.2.2 只有三条线：重击、蓄力斩、肩撞。
     */
    public static boolean allowed(ActionType from, ActionType to) {
        if (from == null || to == null) {
            return false;
        }
        if (from == ActionType.NONE || from == ActionType.BLOCK || from == ActionType.DRAW
                || from == ActionType.STOW) {
            return to == ActionType.SPIN_SLASH || to == ActionType.CHARGE || to == ActionType.IRON_BODY;
        }
        return switch (from) {
            case SPIN_SLASH -> to == ActionType.CHARGE || to == ActionType.IRON_BODY;
            case CHARGED_SLASH -> to == ActionType.SPIN_SLASH || to == ActionType.CHARGE
                    || to == ActionType.IRON_BODY;
            case IRON_BODY -> to == ActionType.CHARGE || to == ActionType.SPIN_SLASH
                    || to == ActionType.CHARGED_SLASH;
            default -> false;
        };
    }

    /** 肩撞：蓄力中随时可触发；重击/蓄力斩后摇也能接 */
    public boolean requestIronBody(int now) {
        if (!mode.isCombat() || weapon == null) {
            return reject("tackle:not-combat");
        }
        CombatMove move = weapon.move(ActionType.IRON_BODY);
        if (move == null) {
            return reject("tackle:no-move");
        }
        boolean fromCharge = action == ActionType.CHARGE;
        boolean canStart = fromCharge || isIdle(now) || action == ActionType.BLOCK
                || (action.isAttack() && inCancelWindow(now) && allowed(action, ActionType.IRON_BODY));
        if (!canStart) {
            buffer(InputAction.IRON_BODY, now);
            return reject("tackle:busy=" + action);
        }
        if (stamina < move.stamina()) {
            return reject("tackle:stamina");
        }
        spend(now, move.stamina());
        if (fromCharge) {
            chargeHeld = false;
        }
        begin(ActionType.IRON_BODY, now);
        transition(fromCharge ? "tackle-cancel-charge" : "tackle", now);
        return true;
    }

    public boolean requestDodge(int now) {
        if (!mode.isCombat() || weapon == null || !weapon.supports(ActionType.DODGE)) {
            return reject("dodge:no-weapon");
        }
        if (stamina < CombatTuning.DODGE_STAMINA) {
            return reject("dodge:stamina");
        }
        boolean fromCharge = action == ActionType.CHARGE;
        if (!(isIdle(now) || action == ActionType.BLOCK || fromCharge || inCancelWindow(now))) {
            buffer(InputAction.DODGE, now);
            return reject("dodge:busy=" + action);
        }
        spend(now, CombatTuning.DODGE_STAMINA);
        if (fromCharge) {
            chargeHeld = false;
            chargeLevel = 0;
        }
        action = ActionType.DODGE;
        actionStart = now;
        hitDone = true;
        transition(fromCharge ? "dodge-cancel-charge" : "dodge", now);
        return true;
    }

    public boolean requestBlock(int now) {
        if (!mode.isCombat() || action == ActionType.BLOCK) {
            return false;
        }
        if (!(isIdle(now) || inCancelWindow(now) || action == ActionType.CHARGE)) {
            return false;
        }
        if (action == ActionType.CHARGE) {
            chargeHeld = false;
            chargeLevel = 0;
        }
        action = ActionType.BLOCK;
        actionStart = now;
        blockStart = now;
        hitDone = true;
        transition("block", now);
        return true;
    }

    public boolean releaseBlock(int now) {
        if (action != ActionType.BLOCK) {
            return false;
        }
        action = ActionType.NONE;
        lastActionEnd = now;
        transition("block-release", now);
        return true;
    }

    /** 耐力被打空：破防 */
    public void guardBreak(int now) {
        stamina = 0.0F;
        lastStaminaSpend = now;
        action = ActionType.NONE;
        lastActionEnd = now;
        hitDone = true;
        chargeHeld = false;
        buffered = null;
        transition("guard-break", now);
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
    }

    // ------------------------------------------------------------------
    // 输入缓冲（只给「后摇中按早了」的情形兜底）
    // ------------------------------------------------------------------

    public void buffer(InputAction input, int now) {
        if (flushing || input == null) {
            return;
        }
        buffered = input;
        bufferedAt = now;
    }

    public boolean hasBuffered(int now) {
        return buffered != null && now - bufferedAt <= CombatTuning.INPUT_BUFFER_TICKS;
    }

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
                case SPIN -> requestSpin(now);
                case CHARGE -> startCharge(now);
                case IRON_BODY -> requestIronBody(now);
                case DODGE -> requestDodge(now);
                default -> false;
            };
        } finally {
            flushing = false;
        }
        if (done) {
            buffered = null;
        }
    }

    // ------------------------------------------------------------------
    // 每 tick 推进
    // ------------------------------------------------------------------

    public void update(int now) {
        if (action == ActionType.CHARGE) {
            holdCharge(now);
        }
        if (action.isTimed() && now >= actionEnd()) {
            action = ActionType.NONE;
            lastActionEnd = now;
            hitDone = false;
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
    }

    public void enterCombat(int now) {
        mode = CombatMode.COMBAT;
        action = ActionType.DRAW;
        actionStart = now;
        hitDone = true;
        chargeLevel = 0;
        chargeTick = 0;
        chargeHeld = false;
        overcharged = false;
        buffered = null;
        stamina = Math.max(stamina, 30.0F);
        transition("enter-combat", now);
    }

    public void exitCombat(int now) {
        mode = CombatMode.EXPLORE;
        action = ActionType.STOW;
        actionStart = now;
        hitDone = true;
        chargeLevel = 0;
        chargeTick = 0;
        chargeHeld = false;
        overcharged = false;
        lockTarget = -1;
        buffered = null;
        transition("exit-combat", now);
    }

    public void reset(int now) {
        mode = CombatMode.EXPLORE;
        action = ActionType.NONE;
        actionStart = now;
        chargeStart = now;
        chargeTick = 0;
        chargeLevel = 0;
        chargeHeld = false;
        overcharged = false;
        stamina = CombatTuning.MAX_STAMINA;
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
        lastTransition = "reset";
        transitionAt = now;
        lastReject = "—";
    }

    public void copyFrom(CombatStateMachine other) {
        mode = other.mode;
        action = other.action;
        actionStart = other.actionStart;
        chargeStart = other.chargeStart;
        chargeTick = other.chargeTick;
        chargeLevel = other.chargeLevel;
        chargeHeld = other.chargeHeld;
        overcharged = other.overcharged;
        stamina = other.stamina;
        lastActionEnd = other.lastActionEnd;
        lastStaminaSpend = other.lastStaminaSpend;
        lockTarget = other.lockTarget;
        seq = other.seq;
        blockStart = other.blockStart;
        facingYaw = other.facingYaw;
        chargeYaw = other.chargeYaw;
        moveYaw = other.moveYaw;
        lastTransition = other.lastTransition;
        transitionAt = other.transitionAt;
        hitDone = true;
    }

    // ------------------------------------------------------------------
    // 调试 / HUD
    // ------------------------------------------------------------------

    private boolean reject(String reason) {
        lastReject = reason;
        return false;
    }

    private void transition(String reason, int now) {
        lastTransition = reason;
        transitionAt = now;
    }

    /** `/combat charge` 的一行摘要 */
    public String chargeText(int now) {
        return String.format("action=%s held=%s tick=%d level=%d over=%s last=%s(%d) reject=%s",
                action, chargeHeld, chargeTicks(now), computeChargeLevel(now), overcharged,
                lastTransition, transitionAt, lastReject);
    }

    /** HUD 上的「可接 / 下一步」提示（返回 lang key 后缀，双端本地化） */
    public String nextKey(int now) {
        if (!mode.isCombat()) {
            return "none";
        }
        if (action == ActionType.CHARGE) {
            return "charge";
        }
        if (action == ActionType.BLOCK) {
            return "block";
        }
        if (!(isIdle(now) || inCancelWindow(now))) {
            return "recovery";
        }
        return "idle";
    }

    public static String shortName(ActionType type) {
        return switch (type) {
            case NONE -> "—";
            case DRAW -> "拔刀";
            case STOW -> "收刀";
            case SPIN_SLASH -> "旋转劈";
            case CHARGED_SLASH -> "蓄力斩";
            case IRON_BODY -> "肩撞";
            case CHARGE -> "蓄力";
            case DODGE -> "闪避";
            case BLOCK -> "防御";
        };
    }
}
