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
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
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
 *
 * <p>第二版重点修的「朝向」问题：
 * <ul>
 *     <li>闪避位移方向 {@code moveYaw} 与身体朝向 {@code facingYaw} 分开：横向闪避时身体不转</li>
 *     <li>蓄力时身体朝向锁死在 {@code chargeYaw}，相机仍可自由转动（只改 {@code yBodyRot}，不改 {@code yRot}）</li>
 *     <li>肩撞沿输入方向突进，并把朝向改成该方向</li>
 * </ul>
 */
public final class ClientCombatState {

    public static final CombatStateMachine MACHINE = new CombatStateMachine();

    private static final Map<Integer, RemoteState> REMOTE = new HashMap<>();
    private static final Set<Integer> PENDING = new HashSet<>();

    private static int nextSeq;
    private static int lockedSlot = -1;
    private static int shiftPressTick = -1;
    private static boolean wasAttackDown;
    private static boolean wasUseDown;
    private static ActionType lastBodyAction = ActionType.NONE;
    private static CombatMode lastSeenMode = CombatMode.EXPLORE;
    private static CameraType cameraBeforeCombat = CameraType.FIRST_PERSON;
    private static boolean cameraSaved;

    private ClientCombatState() {
    }

    // ------------------------------------------------------------------
    // 视图模型
    // ------------------------------------------------------------------

    public record RemoteState(CombatMode mode, ActionType action, int actionStart, int chargeStart,
                              int chargeLevel, float facingYaw, float moveYaw) {
    }

    public record PoseState(CombatMode mode, ActionType action, int actionStart, int chargeLevel,
                            float facingYaw) {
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
            float facing = MACHINE.action == ActionType.CHARGE ? MACHINE.chargeYaw : MACHINE.facingYaw;
            return new PoseState(MACHINE.mode, MACHINE.action, MACHINE.actionStart,
                    MACHINE.computeChargeLevel(now), facing);
        }
        RemoteState remote = REMOTE.get(player.getId());
        if (remote == null) {
            return null;
        }
        return new PoseState(remote.mode(), remote.action(), remote.actionStart(), remote.chargeLevel(),
                remote.facingYaw());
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

    /**
     * 蓄力发光的模型 predicate：0.0 / 0.33 / 0.67 / 1.0 对应 0..3 阶。
     * 本地玩家直接读预测状态机，其他玩家读同步下来的 chargeLevel。
     */
    public static float chargeRatio(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == null || mc.level == null) {
            return 0.0F;
        }
        int now = (int) mc.level.getGameTime();
        int level;
        if (mc.player != null && entity.getUUID().equals(mc.player.getUUID())) {
            level = MACHINE.glowLevel(now);
        } else {
            PoseState state = poseState(entity);
            level = state == null || state.action() != ActionType.CHARGE ? 0 : state.chargeLevel();
        }
        return level / 3.0F;
    }

    public static void resetAll() {
        MACHINE.reset(0);
        MACHINE.mode = CombatMode.EXPLORE;
        REMOTE.clear();
        PENDING.clear();
        nextSeq = 0;
        lockedSlot = -1;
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

        MACHINE.weapon = resolveWeapon(player);
        MACHINE.update(now);
        if (MACHINE.action != ActionType.CHARGE) {
            MACHINE.facingYaw = computeFacingYaw(player);
        }

        handleKeys(player, now);
        handleChargeRoot(player);
        handleModeChange();
        handleLockCamera(player);
        handleBodyFacing(player);
        // 位移放在按键处理之后：同 tick 起手的闪避/肩撞也能立刻吃到位移
        handleDash(player, now);
        if (MACHINE.mode.isCombat()) {
            ClientInputHandler.forceSelectedSlot(player);
            if (player.getMainHandItem().isEmpty() && MACHINE.action == ActionType.CHARGE) {
                MACHINE.cancelCharge(now, "no-weapon");
            }
        }
        applyCombatLocomotion(player);
        CombatFeel.tick(player, now);
    }

    /**
     * 持剑移动：不冲刺；攻击/旋转劈/肩撞/闪避期间移动输入大幅削弱，
     * 后摇结束才恢复。拔剑基础减速由服务端属性 modifier 负责（双端一致）。
     */
    private static void applyCombatLocomotion(LocalPlayer player) {
        if (!MACHINE.mode.isCombat()) {
            return;
        }
        player.setSprinting(false);
        if (MACHINE.action.isAttack() || MACHINE.action == ActionType.DODGE) {
            player.input.forwardImpulse *= CombatTuning.RECOVERY_MOVE_SCALE;
            player.input.leftImpulse *= CombatTuning.RECOVERY_MOVE_SCALE;
        }
    }

    /** 主手武器；刚拔刀还没同步时用武器槽里的兜底，避免动作表变空 */
    private static ICombatWeapon resolveWeapon(LocalPlayer player) {
        ICombatWeapon weapon = WeaponRegistry.get(player.getMainHandItem());
        if (weapon == null) {
            weapon = WeaponRegistry.get(ClientWeaponSlot.weaponOf(player));
        }
        return weapon != null ? weapon : WeaponRegistry.fallback();
    }

    /** 无锁定看相机前方，有锁定看目标 */
    public static float computeFacingYaw(LocalPlayer player) {
        if (MACHINE.lockTarget >= 0 && player.level() != null) {
            Entity target = player.level().getEntity(MACHINE.lockTarget);
            if (target instanceof LivingEntity living && living.isAlive()) {
                Vec3 delta = living.position().subtract(player.position());
                return (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0D);
            }
        }
        return player.getYRot();
    }

    private static void handleKeys(LocalPlayer player, int now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) {
            // 开背包 / 聊天 / 死亡界面：主动取消蓄力，避免“按不出来也放不出去”
            if (MACHINE.action == ActionType.CHARGE) {
                request(InputAction.CHARGE_CANCEL, -1, player, now, false, 0.0F);
            }
            wasAttackDown = false;
            wasUseDown = false;
            return;
        }
        if (MACHINE.mode.isCombat()) {
            ClientInputHandler.forceSelectedSlot(player);
        }

        // Tab：战斗/非战斗（只有武器槽里有武器才能进战斗）
        while (CombatKeybinds.TOGGLE_MODE.consumeClick()) {
            if (!MACHINE.mode.isCombat() && !ClientWeaponSlot.hasLocalWeapon()) {
                player.displayClientMessage(Component.translatable("message.shanhai.combat.need_weapon"), true);
                continue;
            }
            request(InputAction.TOGGLE_MODE, -1, player, now, false, 0.0F);
        }

        boolean attack = mc.options.keyAttack.isDown();
        boolean use = mc.options.keyUse.isDown();

        // 左键：按下开始蓄力，松手释放。0.2.2 没有轻击。
        if (attack && !wasAttackDown && MACHINE.mode.isCombat()) {
            MACHINE.facingYaw = computeFacingYaw(player);
            request(InputAction.CHARGE, -1, player, now, false, 0.0F);
        }
        if (!attack && wasAttackDown && MACHINE.action == ActionType.CHARGE) {
            MACHINE.facingYaw = MACHINE.chargeYaw;
            request(InputAction.CHARGE_RELEASE, -1, player, now, false, 0.0F);
        }

        // 右键：非蓄力 = 重击；蓄力中 = 肩撞（可用 WASD 改突进方向）
        if (use && !wasUseDown && MACHINE.mode.isCombat()) {
            if (MACHINE.action == ActionType.CHARGE) {
                boolean hasMove = hasDirectionalInput(player);
                float moveYaw = hasMove ? computeMoveYaw(player) : MACHINE.chargeYaw;
                MACHINE.facingYaw = moveYaw;
                request(InputAction.IRON_BODY, -1, player, now, true, moveYaw);
            } else {
                MACHINE.facingYaw = computeFacingYaw(player);
                request(InputAction.SPIN, -1, player, now, false, 0.0F);
            }
        }

        // 空格闪避（前方 1 格有障碍时改为起跳）
        while (CombatKeybinds.DODGE.consumeClick()) {
            if (!MACHINE.mode.isCombat()) {
                continue;
            }
            if (obstacleAhead(player)) {
                jump(player);
                continue;
            }
            boolean hasMove = hasDirectionalInput(player);
            float facing = computeFacingYaw(player);
            float moveYaw = hasMove ? computeMoveYaw(player) : facing + 180.0F;
            MACHINE.facingYaw = facing;
            MACHINE.moveYaw = moveYaw;
            // 位移在 handleDash 里按 actionStart 统一施放，缓冲输入也能生效
            request(InputAction.DODGE, -1, player, now, true, moveYaw);
        }

        // Ctrl 格挡
        while (CombatKeybinds.BLOCK.consumeClick()) {
            if (MACHINE.mode.isCombat()) {
                request(InputAction.BLOCK, -1, player, now, false, 0.0F);
            }
        }
        if (MACHINE.mode.isCombat() && MACHINE.action == ActionType.BLOCK && !CombatKeybinds.BLOCK.isDown()) {
            request(InputAction.BLOCK_RELEASE, -1, player, now, false, 0.0F);
        }

        // Q 锁定
        while (CombatKeybinds.LOCK.consumeClick()) {
            if (MACHINE.mode.isCombat()) {
                request(InputAction.LOCK_TOGGLE, -1, player, now, false, 0.0F);
            }
        }

        // Shift：长按冲刺，轻点收刀
        boolean aux = CombatKeybinds.SPRINT_OR_SHEATHE.isDown();
        if (aux && shiftPressTick < 0) {
            shiftPressTick = now;
        }
        if (!aux && shiftPressTick >= 0) {
            if (now - shiftPressTick <= 5 && MACHINE.mode.isCombat()) {
                request(InputAction.TOGGLE_MODE, -1, player, now, false, 0.0F);
            }
            shiftPressTick = -1;
        }
        if (MACHINE.mode.isCombat()) {
            // Shift 只保留“轻点收刀”，长按不冲刺
            player.setSprinting(false);
        }

        wasAttackDown = attack;
        wasUseDown = use;
    }

    /** 1–9：战斗中切换锁定目标（由 ClientEvents 的按键回调转发） */
    public static void onHotbarKey(int index) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !MACHINE.mode.isCombat()) {
            return;
        }
        request(InputAction.LOCK_INDEX, index, player, (int) mc.level.getGameTime(), false, 0.0F);
    }

    /** 中键 / 滚轮：锁定开关（由 ClientEvents 转发） */
    public static void toggleLock() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !MACHINE.mode.isCombat()) {
            return;
        }
        request(InputAction.LOCK_TOGGLE, -1, player, (int) mc.level.getGameTime(), false, 0.0F);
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
        request(InputAction.LOCK_INDEX, next, player, (int) mc.level.getGameTime(), false, 0.0F);
    }

    // ------------------------------------------------------------------
    // 输入发送 + 本地预测
    // ------------------------------------------------------------------

    private static boolean request(InputAction action, int targetIndex, LocalPlayer player, int now,
                                   boolean hasMove, float moveYaw) {
        boolean accepted = applyLocally(action, targetIndex, player, now);
        int seq = ++nextSeq;
        if (accepted) {
            PENDING.add(seq);
        }
        CombatNetwork.CHANNEL.sendToServer(new C2SCombatInputPacket(action, seq, targetIndex, hasMove, moveYaw));
        return accepted;
    }

    private static boolean applyLocally(InputAction action, int targetIndex, LocalPlayer player, int now) {
        return switch (action) {
            case TOGGLE_MODE -> {
                if (MACHINE.mode.isCombat()) {
                    MACHINE.exitCombat(now);
                    yield true;
                }
                if (!ClientWeaponSlot.hasLocalWeapon()) {
                    yield false;
                }
                MACHINE.weapon = resolveWeapon(player);
                MACHINE.enterCombat(now);
                MACHINE.facingYaw = player.getYRot();
                ClientInputHandler.lockHotbar(player);
                yield true;
            }
            case SPIN -> MACHINE.requestSpin(now);
            case CHARGE -> MACHINE.startCharge(now);
            case CHARGE_RELEASE -> MACHINE.releaseCharge(now);
            case CHARGE_CANCEL -> MACHINE.cancelCharge(now, "client");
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

    // ------------------------------------------------------------------
    // 位移
    // ------------------------------------------------------------------

    /** 闪避：位移沿 moveYaw，身体朝向不动（横向闪避保持面向） */
    private static void applyDodgeMotion(LocalPlayer player, float moveYaw, boolean hasMove) {
        double power = hasMove ? CombatTuning.DODGE_POWER : CombatTuning.DODGE_BACK_POWER;
        Vec3 dir = directionFromYaw(moveYaw);
        player.setDeltaMovement(dir.x * power, player.getDeltaMovement().y, dir.z * power);
        player.hurtMarked = true;
    }

    /**
     * 闪避 / 肩撞的位移，统一按 {@code actionStart} 施放：
     * 直接按下的输入和缓冲后自动执行的输入走同一条路径，位置表现一致。
     */
    private static void handleDash(LocalPlayer player, int now) {
        if (MACHINE.action == ActionType.DODGE) {
            int t = now - MACHINE.actionStart;
            if (t < 0 || t > 1) {
                return;
            }
            float diff = Math.abs(Mth.wrapDegrees(MACHINE.moveYaw - MACHINE.facingYaw));
            applyDodgeMotion(player, MACHINE.moveYaw, diff < 179.0F);
            return;
        }
        if (MACHINE.action != ActionType.IRON_BODY) {
            return;
        }
        int t = now - MACHINE.actionStart;
        if (t < 0 || t >= CombatTuning.IRON_BODY_DASH_TICKS) {
            return;
        }
        Vec3 dir = directionFromYaw(MACHINE.facingYaw);
        player.setDeltaMovement(dir.x * CombatTuning.IRON_BODY_DASH_POWER,
                player.getDeltaMovement().y, dir.z * CombatTuning.IRON_BODY_DASH_POWER);
        player.hurtMarked = true;
    }

    /** 蓄力定身：清空方向输入与水平动量，只有肩撞能改位置/朝向 */
    private static void handleChargeRoot(LocalPlayer player) {
        if (MACHINE.action != ActionType.CHARGE || !CombatTuning.CHARGE_ROOTED) {
            return;
        }
        player.input.forwardImpulse = 0.0F;
        player.input.leftImpulse = 0.0F;
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(0.0D, motion.y, 0.0D);
        player.setSprinting(false);
    }

    /**
     * 身体朝向与视角解耦：
     * 蓄力 / 攻击 / 闪避 / 肩撞时把 {@code yBodyRot}、{@code yHeadRot} 锁到权威朝向，
     * 相机（{@code yRot}）仍由鼠标自由控制。
     */
    private static void handleBodyFacing(LocalPlayer player) {
        ActionType action = MACHINE.action;
        boolean dodgeNow = action == ActionType.DODGE;
        boolean dodgeEnded = lastBodyAction == ActionType.DODGE && !dodgeNow;
        if (!MACHINE.mode.isCombat() && !dodgeEnded) {
            lastBodyAction = action;
            return;
        }
        float yaw;
        if (action == ActionType.CHARGE) {
            yaw = MACHINE.chargeYaw;
        } else if (dodgeNow || action == ActionType.IRON_BODY || action.isAttack()) {
            yaw = MACHINE.facingYaw;
        } else if (dodgeEnded) {
            // 闪避结束：身体/头朝向复位到权威朝向，避免腰部停在闪避方向
            yaw = MACHINE.facingYaw;
        } else {
            lastBodyAction = action;
            return;
        }
        player.yBodyRot = yaw;
        player.yBodyRotO = yaw;
        player.yHeadRot = yaw;
        player.yHeadRotO = yaw;
        lastBodyAction = action;
    }

    private static boolean hasDirectionalInput(LocalPlayer player) {
        return Math.abs(player.input.forwardImpulse) > 0.01F || Math.abs(player.input.leftImpulse) > 0.01F;
    }

    /** 相机前方为基准，把 WASD 合成成世界方向 yaw */
    private static float computeMoveYaw(LocalPlayer player) {
        float forward = player.input.forwardImpulse;
        float left = player.input.leftImpulse;
        if (Math.abs(forward) < 0.01F && Math.abs(left) < 0.01F) {
            return player.getYRot();
        }
        double yawRad = Math.toRadians(player.getYRot());
        Vec3 forwardVec = new Vec3(-Math.sin(yawRad), 0.0D, Math.cos(yawRad));
        Vec3 leftVec = new Vec3(Math.cos(yawRad), 0.0D, Math.sin(yawRad));
        Vec3 dir = forwardVec.scale(forward).add(leftVec.scale(left));
        if (dir.lengthSqr() < 1.0E-6D) {
            return player.getYRot();
        }
        dir = dir.normalize();
        return (float) (Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90.0D);
    }

    private static Vec3 directionFromYaw(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vec3(-Math.sin(rad), 0.0D, Math.cos(rad));
    }

    private static boolean obstacleAhead(LocalPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
        if (horiz.lengthSqr() < 1.0E-4D) {
            return false;
        }
        horiz = horiz.normalize();
        BlockPos front = BlockPos.containing(player.getX() + horiz.x, player.getY() + 0.6D,
                player.getZ() + horiz.z);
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
                            packet.chargeLevel(), packet.facingYaw(), packet.moveYaw()));
            return;
        }

        PENDING.removeIf(seq -> seq <= packet.seq());
        MACHINE.stamina = packet.stamina();
        MACHINE.lockTarget = packet.lockTarget();
        MACHINE.chargeLevel = packet.chargeLevel();
        MACHINE.moveYaw = packet.moveYaw();

        if (PENDING.isEmpty()) {
            MACHINE.mode = packet.mode();
            MACHINE.action = packet.action();
            MACHINE.actionStart = packet.actionStart();
            MACHINE.chargeStart = packet.chargeStart();
            if (MACHINE.action == ActionType.CHARGE) {
                MACHINE.chargeYaw = packet.facingYaw();
            }
            MACHINE.facingYaw = packet.facingYaw();
            MACHINE.hitDone = true;
            MACHINE.chargeHeld = MACHINE.action == ActionType.CHARGE;
            MACHINE.seq = Math.max(MACHINE.seq, packet.seq());
        }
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
        float targetPitch = (float) -Math.toDegrees(Math.atan2(delta.y,
                Math.sqrt(delta.x * delta.x + delta.z * delta.z)));
        float yawDelta = Mth.wrapDegrees(targetYaw - player.getYRot());
        player.setYRot(player.getYRot() + yawDelta * 0.35F);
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
                                e -> e != player && e.isAlive()
                                        && !(e instanceof net.minecraft.world.entity.player.Player))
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
