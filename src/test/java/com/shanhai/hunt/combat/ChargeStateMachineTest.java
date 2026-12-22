package com.shanhai.hunt.combat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 蓄力状态机单测。只依赖纯 Java 类，不启动 Minecraft。
 *
 * <p>覆盖：按住不松、移动不打断、松手释放、重复释放、肩撞取消、过蓄自动放、
 * 模式切换取消、体力不足不能肩撞、后摇期间不能立刻再攻击。</p>
 */
class ChargeStateMachineTest {

    /** 测试用武器：招式表与正式大剑一致（后摇不可取消） */
    private static final class TestWeapon implements ICombatWeapon {
        @Override
        public String id() {
            return "test";
        }

        @Override
        public CombatMove move(ActionType type) {
            return switch (type) {
                case SPIN_SLASH -> new CombatMove(10, 4, 16, 999, 13.0F, 0.0F, 0.6F, 4.0D, 360.0D, 0.0F);
                case CHARGED_SLASH -> new CombatMove(6, 4, 20, 999, 0.0F, 0.0F, 0.85F, 4.6D, 130.0D, 0.0F);
                case IRON_BODY -> new CombatMove(4, 3, 12, 999, 9.0F, CombatTuning.TACKLE_STAMINA,
                        1.2F, 3.6D, 90.0D, 0.0F);
                case DODGE -> new CombatMove(2, 2, 8, 999, 0.0F, 0.0F, 0.0F, 0.0D, 360.0D, 0.0F);
                default -> null;
            };
        }

        @Override
        public float chargeDamage(int level) {
            return 9.0F + level * 7.0F;
        }

        @Override
        public float chargeStaminaCost(int level) {
            return 0.0F;
        }
    }

    private CombatStateMachine machine;
    private int now;

    @BeforeEach
    void setUp() {
        machine = new CombatStateMachine();
        machine.reset(0);
        machine.weapon = new TestWeapon();
        machine.enterCombat(0);
        now = 0;
    }

    private void tick(int ticks) {
        for (int i = 0; i < ticks; i++) {
            now++;
            machine.update(now);
        }
    }

    @Test
    @DisplayName("按住不松：等级按 tick 递增，且在过蓄前不会自己释放")
    void holdKeepsCharging() {
        assertTrue(machine.startCharge(now));
        assertEquals(ActionType.CHARGE, machine.action);

        tick(CombatTuning.CHARGE_LEVEL_1);
        assertEquals(1, machine.chargeLevel);
        assertEquals(ActionType.CHARGE, machine.action);

        tick(CombatTuning.CHARGE_LEVEL_2 - CombatTuning.CHARGE_LEVEL_1);
        assertEquals(2, machine.chargeLevel);

        tick(CombatTuning.CHARGE_LEVEL_3 - CombatTuning.CHARGE_LEVEL_2);
        assertEquals(3, machine.chargeLevel);
        assertEquals(ActionType.CHARGE, machine.action, "还没到过蓄 tick 不能自己放");
    }

    @Test
    @DisplayName("移动不打断：蓄力中持续 update（模拟按住 WASD）仍是 CHARGE")
    void movementDoesNotCancelCharge() {
        machine.startCharge(now);
        for (int i = 0; i < 20; i++) {
            now++;
            // 客户端每 tick 都会清零移动输入，服务端也会清零动量；状态机层面只要求不转移
            assertTrue(machine.isRooted(now));
            machine.update(now);
            assertEquals(ActionType.CHARGE, machine.action);
        }
    }

    @Test
    @DisplayName("松手释放：转成蓄力斩，且重复 release 不生效")
    void releaseOnce() {
        machine.startCharge(now);
        tick(CombatTuning.CHARGE_LEVEL_2);

        assertTrue(machine.releaseCharge(now));
        assertEquals(ActionType.CHARGED_SLASH, machine.action);
        assertEquals(2, machine.chargeLevel);
        assertFalse(machine.chargeHeld);
        assertFalse(machine.releaseCharge(now), "重复松手不应再次释放");

        tick(40);
        assertEquals(ActionType.NONE, machine.action);
    }

    @Test
    @DisplayName("肩撞取消：蓄力中右键 → 肩撞，清空蓄力层，扣 20 体力")
    void tackleCancelsCharge() {
        machine.startCharge(now);
        tick(CombatTuning.CHARGE_LEVEL_3);
        float before = machine.stamina;

        assertTrue(machine.tackleCancel(now));
        assertEquals(ActionType.IRON_BODY, machine.action);
        assertEquals(0, machine.chargeLevel);
        assertFalse(machine.chargeHeld);
        assertEquals(before - CombatTuning.TACKLE_STAMINA, machine.stamina, 0.001F);
    }

    @Test
    @DisplayName("体力不足不能肩撞")
    void tackleNeedsStamina() {
        machine.startCharge(now);
        machine.stamina = CombatTuning.TACKLE_STAMINA - 1.0F;
        assertFalse(machine.tackleCancel(now));
        assertEquals(ActionType.CHARGE, machine.action, "肩撞失败时保留蓄力状态");
        assertEquals("tackle:stamina", machine.lastReject);
    }

    @Test
    @DisplayName("过蓄自动放：到 CHARGE_MAX 自动释放并标记 overcharged")
    void overchargeAutoReleases() {
        machine.startCharge(now);
        tick(CombatTuning.CHARGE_MAX);

        assertEquals(ActionType.CHARGED_SLASH, machine.action);
        assertTrue(machine.overcharged);
        assertEquals(3, machine.chargeLevel);
        assertTrue(machine.lastTransition.contains("overcharge") || machine.lastTransition.contains("release"));
    }

    @Test
    @DisplayName("模式切换取消：收回非战斗态时蓄力被清掉")
    void exitCombatCancelsCharge() {
        machine.startCharge(now);
        tick(20);
        machine.exitCombat(now);

        assertEquals(ActionType.STOW, machine.action);
        assertEquals(0, machine.chargeLevel);
        assertFalse(machine.chargeHeld);
        assertEquals(CombatMode.EXPLORE, machine.mode);
    }

    @Test
    @DisplayName("重复 start 幂等：不会重置蓄力计时")
    void duplicateStartIsIdempotent() {
        machine.startCharge(now);
        tick(20);
        int start = machine.chargeStart;
        int level = machine.chargeLevel;

        assertTrue(machine.startCharge(now));
        assertEquals(start, machine.chargeStart);
        assertEquals(level, machine.chargeLevel);
        assertEquals(ActionType.CHARGE, machine.action);
    }

    @Test
    @DisplayName("后摇锁输入：旋转劈没结束前不能再起手，缓冲到结束后执行")
    void recoveryBlocksNextAttack() {
        assertTrue(machine.requestSpin(now));
        assertEquals(ActionType.SPIN_SLASH, machine.action);

        tick(25);
        assertFalse(machine.requestSpin(now), "后摇期间不能立刻再攻击");
        assertEquals(ActionType.SPIN_SLASH, machine.action);
        assertEquals(InputAction.SPIN, machine.buffered());

        tick(8);
        // 缓冲在动作结束后自动执行（新的旋转劈起手）
        assertEquals(ActionType.SPIN_SLASH, machine.action);
        assertTrue(machine.actionStart >= 30);
    }

    @Test
    @DisplayName("耐力只给闪避与肩撞：旋转劈/蓄力斩不扣体力")
    void onlyDodgeAndTackleCostStamina() {
        float start = machine.stamina;
        machine.requestSpin(0);
        assertEquals(start, machine.stamina, 0.001F);

        tick(40);
        machine.startCharge(now);
        tick(CombatTuning.CHARGE_LEVEL_2);
        machine.releaseCharge(now);
        assertEquals(start, machine.stamina, 0.001F);

        tick(30);
        assertTrue(machine.requestDodge(now));
        assertNotEquals(start, machine.stamina, "闪避应该扣体力");
    }
}
