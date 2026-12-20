package com.shanhai.hunt.combat;

/**
 * 客户端 → 服务端的输入意图。服务端逐条校验（耐力、状态、取消窗口）后才改变状态机。
 */
public enum InputAction {
    TOGGLE_MODE,
    LIGHT,
    HEAVY,
    UP_SLASH,
    CHARGE,
    CHARGE_RELEASE,
    IRON_BODY,
    DODGE,
    BLOCK,
    BLOCK_RELEASE,
    LOCK_TOGGLE,
    LOCK_INDEX,
    /** 调试/异常态复位 */
    CANCEL
}
