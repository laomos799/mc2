package com.shanhai.hunt.combat;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * 物品 → 武器招式表。第一版只注册大剑，后续太刀等直接 put 即可。
 */
public final class WeaponRegistry {
    private static final Map<Item, ICombatWeapon> WEAPONS = new HashMap<>();

    private WeaponRegistry() {
    }

    public static void register(Item item, ICombatWeapon weapon) {
        WEAPONS.put(item, weapon);
    }

    @Nullable
    public static ICombatWeapon get(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return WEAPONS.get(stack.getItem());
    }

    /** 客户端预测与动画在武器不可用时使用的兜底招式表 */
    public static ICombatWeapon fallback() {
        return GreatswordWeapon.INSTANCE;
    }

    public static boolean isCombatWeapon(ItemStack stack) {
        return get(stack) != null;
    }
}
