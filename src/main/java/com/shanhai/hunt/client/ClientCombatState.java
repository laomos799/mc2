package com.shanhai.hunt.client;

import com.shanhai.hunt.combat.ActionType;
import com.shanhai.hunt.combat.CombatMode;
import com.shanhai.hunt.combat.CombatStateMachine;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.combat.ICombatWeapon;
import com.shanhai.hunt.combat.InputAction;
import com.shanhai.hunt.combat.WeaponRegistry;
import com.shanhai.hunt.network.C2SCombatInputPacket;
import com.shanhai.hunt.network.CombatNetwork;
import com.shanhai.hunt.network.S2CCombatSyncPacket;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 客户端战斗状态：本地预测 + 服务端校正。
 *
 * <p>预测规则：
 * <ul>
 *     <li>输入先在本地状态机上尝试执行，立刻播放动作（手感优先）</li>
 *     <li>每个输入带单调递增 seq，服务端同步包回执 seq</li>
 *     <li>还有未回执输入时，只采纳服务端的耐力/连击数值，不覆盖动作</li>
 *     <li>全部回执后，完整采纳服务端动作（否决时客户端自然回到服务端状态）</li>
 * </ul>
 */
public final class ClientCombatState {

    public static final CombatStateMachine MACHINE = new CombatStateMachine();

    private static final Map<Integer, RemoteState> REMOTE = new HashMap<>();
    private static final Set<Integer> PENDING = new HashSet<>();

    private static int nextSeq;
    private static int lockedSlot = -1;
    private static int shiftPressTick = -1;
    private static boolean chargeRequested;
    private static boolean wasAttackDown;
    private static boolean wasUseDown;
    private static int lastAttackPress = -10000;
    private static int lastUsePress = -10000;
    private static CombatMode lastSeenMode = CombatMode.EXPLORE;
    private static CameraType cameraBeforeCombat = CameraType.FIRST_PERSON;
    private static boolean cameraSaved;

    private ClientCombatState() {
    }

    // ------------------------------------------------------------------
    // 视图模型
    // ------------------------------------------------------------------

    public record RemoteState(CombatMode mode, ActionType action, int actionStart, int chargeStart, int chargeLevel) {
    }

    public record PoseState(CombatMode mode, ActionType action, int actionStart, int chargeLevel) {
    }

    @Nullable
    public static PoseState poseState(Entity entity) {
        if (!(entity instanceof Player player)) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        int now = (int) mc.level.getGameTime();
        if (mc.player != null && player.getUUID().equals(mc.player.getUUID())) {
            return new PoseState(MACHINE.mode, MACHINE.action, MACHINE.actionStart, MACHINE.computeChargeLevel(now));
        }
        RemoteState remote = REMOTE.get(player.getId());
        if (remote == null) {
            return null;
        }
        return new PoseState(remote.mode(), remote.action(), remote.actionStart(), remote.chargeLevel());
    }

    public static int lockedSlot() {
        return lockedSlot;
    }

    public static int getLockedSlot() {
        return lockedSlot;
    }

    public static void setLockedSlot(int slot) {
        lockedSlot = slot;
    }

    public static void resetAll() {
        MACHINE.reset(0);
        MACHINE.mode = CombatMode.EXPLORE;
        REMOTE.clear();
        PENDING.clear();
        nextSeq = 0;
        lockedSlot = -1;
        chargeRequested = false;
        wasAttackDown = false;
        wasUseDown = false;
        shiftPressTick = -1;
        lastSeenMode = CombatMode.EXPLORE;
        if (cameraSaved) {
            Minecraft.getInstance().options.setCameraType(cameraBeforeCombat);
            cameraSaved = false;
        }
    }

    // ------------------------------------------------------------------
    // 每客户端 tick
    // ------------------------------------------------------------------

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        int now = (int) mc.level.getGameTime();

        ICombatWeapon weapon = WeaponRegistry.get(player.getMainHandItem());
        MACHINE.weapon = weapon != null ? weapon : WeaponRegistry.fallback();
        MACHINE.update(now);

        handleKeys(player, now);
        handleModeChange();
        handleChargeSlow(player);
        handleLockCamera(player);
        if (MACHINE.mode.isCombat()) {
            ClientInputHandler.forceSelectedSlot(player);
        }
    }

    private static void handleKeys(LocalPlayer player, int now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) {
            return;
        }
        if (MACHINE.mode.isCombat()) {
            ClientInputHandler.forceSelectedSlot(player);
        }

        // Tab：战斗/非战斗
        while (CombatKeybinds.TOGGLE_MODE.consumeClick()) {
            request(InputAction.TOGGLE_MODE, -1, player, now);
        }

        boolean attack = mc.options.keyAttack.isDown();
        boolean use = mc.options.keyUse.isDown();

        if (attack && !wasAttackDown) {
            if (MACHINE.action == ActionType.CHARGE) {
                // 蓄力中左键按住不放，继续蓄力
            } else if (now - lastUsePress <= 3) {
                request(InputAction.UP_SLASH, -1, player, now);
            } else if (MACHINE.mode.isCombat()) {
                request(InputAction.LIGHT, -1, player, now);
            }
            lastAttackPress = now;
        }
        if (!attack && wasAttackDown) {
            if (MACHINE.action == ActionType.CHARGE) {
                request(InputAction.CHARGE_RELEASE, -1, player, now);
            }
            chargeRequested = false;
        }

        if (use && !wasUseDown) {
            if (MACHINE.mode.isCombat()) {
                if (MACHINE.action == ActionType.CHARGE) {
                    request(InputAction.IRON_BODY, -1, player, now);
                } else if (now - lastAttackPress <= 3) {
                    request(InputAction.UP_SLASH, -1, player, now);
                } else {
                    request(InputAction.HEAVY, -1, player, now);
                }
            }
            lastUsePress = now;
        }

        // 长按左键：当前招式结束后自动转入蓄力
        if (attack && !use && MACHINE.mode.isCombat() && !chargeRequested
                && MACHINE.action != ActionType.CHARGE
                && now - lastAttackPress >= 6
                && (MACHINE.isIdle(now) || MACHINE.inCancelWindow(now))) {
            if (machineCanCharge(now)) {
                request(InputAction.CHARGE, -1, player, now);
                chargeRequested = true;
            }
        }

        // 空格闪避（前方 1 格有障碍时改为起跳）
        while (CombatKeybinds.DODGE.consumeClick()) {
            if (!MACHINE.mode.isCombat()) {
                continue;
            }
            if (obstacleAhead(player)) {
                jump(player);
            } else {
                boolean ok = request(InputAction.DODGE, -1, player, now);
                if (ok) {
                    applyDodgeMotion(player);
                }
            }
        }

        // Ctrl 格挡
        while (CombatKeybinds.BLOCK.consumeClick()) {
            if (MACHINE.mode.isCombat()) {
                request(InputAction.BLOCK, -1, player, now);
            }
        }
        if (MACHINE.mode.isCombat() && MACHINE.action == ActionType.BLOCK && !CombatKeybinds.BLOCK.isDown()) {
            request(InputAction.BLOCK_RELEASE, -1, player, now);
        }

        // Q 锁定
        while (CombatKeybinds.LOCK.consumeClick()) {
            if (MACHINE.mode.isCombat()) {
                request(InputAction.LOCK_TOGGLE, -1, player, now);
            }
        }

        // Shift：长按冲刺，轻点收刀
        boolean aux = CombatKeybinds.SPRINT_OR_SHEATHE.isDown();
        if (aux && shiftPressTick < 0) {
            shiftPressTick = now;
        }
        if (!aux && shiftPressTick >= 0) {
            if (now - shiftPressTick <= 5 && MACHINE.mode.isCombat()) {
                request(InputAction.TOGGLE_MODE, -1, player, now);
            }
            shiftPressTick = -1;
        }
        if (MACHINE.mode.isCombat()) {
            boolean sprint = aux && shiftPressTick >= 0 && now - shiftPressTick > 5;
            player.setSprinting(sprint);
        }

        wasAttackDown = attack;
        wasUseDown = use;
    }

    private static boolean machineCanCharge(int now) {
        return MACHINE.stamina >= CombatTuning.CHARGE_ENTRY_COST;
    }

    /** 1–9：战斗中切换锁定目标（由 ClientEvents 的按键回调转发） */
    public static void onHotbarKey(int index) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !MACHINE.mode.isCombat()) {
            return;
        }
        request(InputAction.LOCK_INDEX, index, player, (int) mc.level.getGameTime());
    }

    /** 中键 / 滚轮：锁定开关（由 ClientEvents 转发） */
    public static void toggleLock() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !MACHINE.mode.isCombat()) {
            return;
        }
        request(InputAction.LOCK_TOGGLE, -1, player, (int) mc.level.getGameTime());
    }

    /** 滚轮：在附近目标之间轮换锁定 */
    public static void cycleLock(int direction) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !MACHINE.mode.isCombat()) {
            return;
        }
        java.util.List<LivingEntity> candidates = player.level()
                .getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(CombatTuning.LOCK_RANGE),
                        e -> e != player && e.isAlive() && !(e instanceof net.minecraft.world.entity.player.Player))
                .stream()
                .sorted(java.util.Comparator.comparingDouble(player::distanceToSqr))
                .toList();
        if (candidates.isEmpty()) {
            return;
        }
        int current = candidates.indexOf(candidates.stream()
                .filter(e -> e.getId() == MACHINE.lockTarget).findFirst().orElse(null));
        int next = current < 0 ? 0 : Math.floorMod(current + direction, candidates.size());
        request(InputAction.LOCK_INDEX, next, player, (int) mc.level.getGameTime());
    }

    // ------------------------------------------------------------------
    // 输入发送 + 本地预测
    // ------------------------------------------------------------------

    private static boolean request(InputAction action, int targetIndex, LocalPlayer player, int now) {
        boolean accepted = applyLocally(action, targetIndex, player, now);
        int seq = ++nextSeq;
        if (accepted) {
            PENDING.add(seq);
        }
        CombatNetwork.CHANNEL.sendToServer(new C2SCombatInputPacket(action, seq, targetIndex));
        return accepted;
    }

    private static boolean applyLocally(InputAction action, int targetIndex, LocalPlayer player, int now) {
        return switch (action) {
            case TOGGLE_MODE -> {
                if (MACHINE.mode.isCombat()) {
                    MACHINE.exitCombat(now);
                    yield true;
                }
                ICombatWeapon weapon = WeaponRegistry.get(player.getMainHandItem());
                if (weapon == null) {
                    yield false;
                }
                MACHINE.weapon = weapon;
                MACHINE.enterCombat(now);
                ClientInputHandler.lockHotbar(player);
                yield true;
            }
            case LIGHT -> MACHINE.requestLight(now);
            case HEAVY -> MACHINE.requestHeavy(now);
            case UP_SLASH -> MACHINE.requestUpSlash(now);
            case CHARGE -> MACHINE.requestCharge(now);
            case CHARGE_RELEASE -> MACHINE.requestChargeRelease(now);
            case IRON_BODY -> MACHINE.requestIronBody(now);
            case DODGE -> MACHINE.requestDodge(now);
            case BLOCK -> MACHINE.requestBlock(now);
            case BLOCK_RELEASE -> MACHINE.releaseBlock(now);
            case LOCK_TOGGLE -> {
                MACHINE.lockTarget = MACHINE.lockTarget >= 0 ? -1 : LockPreview.peek(0);
                yield true;
            }
            case LOCK_INDEX -> {
                MACHINE.lockTarget = LockPreview.peek(targetIndex);
                yield true;
            }
            case CANCEL -> {
                MACHINE.action = ActionType.NONE;
                yield true;
            }
        };
    }

    private static void applyDodgeMotion(LocalPlayer player) {
        float forward = player.input.forwardImpulse;
        float left = player.input.leftImpulse;
        Vec3 look = player.getLookAngle();
        Vec3 forwardVec = new Vec3(look.x, 0.0D, look.z);
        if (forwardVec.lengthSqr() < 1.0E-4D) {
            forwardVec = new Vec3(0.0D, 0.0D, 1.0D);
        }
        forwardVec = forwardVec.normalize();
        Vec3 leftVec = new Vec3(-forwardVec.z, 0.0D, forwardVec.x);
        Vec3 dir = forwardVec.scale(forward).add(leftVec.scale(left));
        if (dir.lengthSqr() < 1.0E-4D) {
            dir = forwardVec.reverse();
        }
        dir = dir.normalize();
        player.setDeltaMovement(dir.x * CombatTuning.DODGE_POWER, player.getDeltaMovement().y, dir.z * CombatTuning.DODGE_POWER);
        player.hurtMarked = true;
    }

    private static boolean obstacleAhead(LocalPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
        if (horiz.lengthSqr() < 1.0E-4D) {
            return false;
        }
        horiz = horiz.normalize();
        BlockPos front = BlockPos.containing(player.getX() + horiz.x, player.getY() + 0.6D, player.getZ() + horiz.z);
        return !player.level().getBlockState(front).getCollisionShape(player.level(), front).isEmpty();
    }

    private static void jump(LocalPlayer player) {
        if (!player.onGround()) {
            return;
        }
        player.setDeltaMovement(player.getDeltaMovement().x, 0.42D, player.getDeltaMovement().z);
        player.hasImpulse = true;
        player.setOnGround(false);
    }

    // ------------------------------------------------------------------
    // 服务端同步
    // ------------------------------------------------------------------

    public static void onSync(S2CCombatSyncPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer local = mc.player;
        int now = mc.level == null ? 0 : (int) mc.level.getGameTime();

        if (local == null || packet.entityId() != local.getId()) {
            REMOTE.put(packet.entityId(),
                    new RemoteState(packet.mode(), packet.action(), packet.actionStart(), packet.chargeStart(),
                            packet.chargeLevel()));
            return;
        }

        PENDING.removeIf(seq -> seq <= packet.seq());
        MACHINE.stamina = packet.stamina();
        MACHINE.comboStage = packet.comboStage();
        MACHINE.comboHits = packet.comboHits();
        MACHINE.lockTarget = packet.lockTarget();
        MACHINE.chargeLevel = packet.chargeLevel();

        if (PENDING.isEmpty()) {
            MACHINE.mode = packet.mode();
            MACHINE.action = packet.action();
            MACHINE.actionStart = packet.actionStart();
            MACHINE.chargeStart = packet.chargeStart();
            MACHINE.hitDone = true;
            MACHINE.seq = Math.max(MACHINE.seq, packet.seq());
        }
        // 服务端已确认的耐力/姿态立即生效，避免数值回弹
        if (packet.mode() == CombatMode.EXPLORE && MACHINE.mode.isCombat() && PENDING.isEmpty()) {
            MACHINE.mode = CombatMode.EXPLORE;
        }
        MACHINE.update(now);
        handleModeChange();
    }

    // ------------------------------------------------------------------
    // 模式切换的镜头与键位上下文
    // ------------------------------------------------------------------

    private static void handleModeChange() {
        if (MACHINE.mode == lastSeenMode) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (MACHINE.mode.isCombat()) {
            cameraBeforeCombat = mc.options.getCameraType();
            cameraSaved = true;
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            ClientInputHandler.enterCombatContext();
            if (mc.player != null) {
                ClientInputHandler.lockHotbar(mc.player);
            }
        } else {
            if (cameraSaved) {
                mc.options.setCameraType(cameraBeforeCombat);
                cameraSaved = false;
            }
            ClientInputHandler.exitCombatContext();
            lockedSlot = -1;
        }
        lastSeenMode = MACHINE.mode;
    }

    private static void handleChargeSlow(LocalPlayer player) {
        if (MACHINE.action != ActionType.CHARGE) {
            return;
        }
        float factor = switch (MACHINE.chargeLevel) {
            case 3 -> CombatTuning.CHARGE_MOVE_LEVEL_3;
            case 2 -> CombatTuning.CHARGE_MOVE_LEVEL_2;
            case 1 -> CombatTuning.CHARGE_MOVE_LEVEL_1;
            default -> CombatTuning.CHARGE_MOVE_LEVEL_0;
        };
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x * factor, motion.y, motion.z * factor);
    }

    private static void handleLockCamera(LocalPlayer player) {
        if (MACHINE.lockTarget < 0 || player.level() == null) {
            return;
        }
        Entity target = player.level().getEntity(MACHINE.lockTarget);
        if (!(target instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        Vec3 delta = living.getBoundingBox().getCenter().subtract(player.getEyePosition());
        float targetYaw = (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0D);
        float targetPitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z)));
        float yawDelta = net.minecraft.util.Mth.wrapDegrees(targetYaw - player.getYRot());
        player.setYRot(player.getYRot() + yawDelta * 0.35F);
        player.setYHeadRot(player.getYRot());
        player.setXRot(player.getXRot() + (targetPitch - player.getXRot()) * 0.30F);
    }

    /** 客户端锁定预览：根据附近目标列表推算目标 id，与服务端规则保持一致 */
    private static final class LockPreview {
        private static java.util.List<LivingEntity> candidates;
        private static int candidatesTick = -1;

        static int peek(int index) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null) {
                return -1;
            }
            int now = (int) mc.level.getGameTime();
            if (now != candidatesTick) {
                candidatesTick = now;
                candidates = player.level()
                        .getEntitiesOfClass(LivingEntity.class,
                                player.getBoundingBox().inflate(CombatTuning.LOCK_RANGE),
                                e -> e != player && e.isAlive() && !(e instanceof net.minecraft.world.entity.player.Player))
                        .stream()
                        .sorted(java.util.Comparator.comparingDouble(player::distanceToSqr))
                        .toList();
            }
            if (candidates == null || index < 0 || index >= candidates.size()) {
                return -1;
            }
            return candidates.get(index).getId();
        }
    }
}
