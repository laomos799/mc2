package com.shanhai.hunt.inventory;

/**
 * 背包界面里战斗武器槽的位置（相对 GUI 左上角）。
 *
 * <p>放在护甲列右侧、副手槽上方：与副手槽同列，形成「武器 / 副手」一列，
 * 不遮挡原版护甲与玩家预览。</p>
 */
public final class CombatSlotLayout {

    /** 槽位在背包 GUI 里的 x（护甲列 8，副手列 77） */
    public static final int SLOT_X = 77;
    /** 槽位在背包 GUI 里的 y（副手槽 62，上方 44） */
    public static final int SLOT_Y = 44;
    /** 原版 InventoryMenu 固定 46 个槽（0 结果 / 1-4 合成 / 5-8 护甲 / 9-35 背包 / 36-44 快捷栏 / 45 副手） */
    public static final int SLOT_INDEX = 46;

    private CombatSlotLayout() {
    }
}
