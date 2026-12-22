package com.shanhai.hunt.combat;

/**
 * 客户端 → 服务端的输入意图。服务端逐条校验（耐力、状态、取消窗口）后才改变状态机。
 */
public enum InputAction {
    TOGGLE_MODE,
    /** 右键旋转劈（非蓄力时） */
    SPIN,
    /** 左键按下：开始蓄力 */
    CHARGE,
    /** 左键松开：释放蓄力斩 */
    CHARGE_RELEASE,
    /** 开背包 / 死亡 / 切物品等：主动取消蓄力，避免卡住 */
    CHARGE_CANCEL,
    /** 右键且在蓄力中：肩撞取消蓄力 */
    IRON_BODY,
    DODGE,
    BLOCK,
    BLOCK_RELEASE,
    LOCK_TOGGLE,
    LOCK_INDEX,
    /** 调试/异常态复位 */
    CANCEL
}
