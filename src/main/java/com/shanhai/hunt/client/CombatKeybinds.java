package com.shanhai.hunt.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 战斗态独立按键上下文。
 *
 * <p>非战斗态完全沿用原版键位；切到战斗时把原版里「被占用」的键位临时解绑，
 * 收刀时再原样归还（见 {@link ClientInputHandler}）。</p>
 */
public final class CombatKeybinds {

    public static final String CATEGORY = "key.categories.shanhai";

    /** Tab：仅切换战斗/非战斗（玩家列表已在启动时迁到 P） */
    public static final KeyMapping TOGGLE_MODE =
            new KeyMapping("key.shanhai.toggle_mode", GLFW.GLFW_KEY_TAB, CATEGORY);
    /** Ctrl：防御 */
    public static final KeyMapping BLOCK =
            new KeyMapping("key.shanhai.block", GLFW.GLFW_KEY_LEFT_CONTROL, CATEGORY);
    /** 空格：闪避（前方 1 格有障碍时改为起跳） */
    public static final KeyMapping DODGE =
            new KeyMapping("key.shanhai.dodge", GLFW.GLFW_KEY_SPACE, CATEGORY);
    /** Q：锁定开关 */
    public static final KeyMapping LOCK =
            new KeyMapping("key.shanhai.lock", GLFW.GLFW_KEY_Q, CATEGORY);
    /** Shift：长按冲刺，轻点收刀 */
    public static final KeyMapping SPRINT_OR_SHEATHE =
            new KeyMapping("key.shanhai.sprint_sheathe", GLFW.GLFW_KEY_LEFT_SHIFT, CATEGORY);

    /** 玩家列表新键位：P */
    public static final InputConstants.Key PLAYER_LIST_KEY =
            InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_P);

    private CombatKeybinds() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_MODE);
        event.register(BLOCK);
        event.register(DODGE);
        event.register(LOCK);
        event.register(SPRINT_OR_SHEATHE);
    }
}
