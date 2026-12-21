package com.shanhai.hunt.combat;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * 物品 → 武器招式表。
 *
 * <p>第二版起物品本身就可以实现 {@link ICombatWeapon}（{@code GreatswordItem} 就是这么做的），
 * 注册表保留给「同一个物品需要不同招式表」的情况。</p>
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
        ICombatWeapon registered = WEAPONS.get(stack.getItem());
        if (registered != null) {
            return registered;
        }
        return stack.getItem() instanceof ICombatWeapon weapon ? weapon : null;
    }

    /** 客户端预测与动画在武器不可用时使用的兜底招式表 */
    public static ICombatWeapon fallback() {
        return GreatswordWeapon.INSTANCE;
    }

    public static boolean isCombatWeapon(ItemStack stack) {
        return get(stack) != null;
    }
}
