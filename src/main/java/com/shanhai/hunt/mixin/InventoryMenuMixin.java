package com.shanhai.hunt.mixin;

import com.shanhai.hunt.combat.ICombatWeapon;
import com.shanhai.hunt.inventory.CombatSlotLayout;
import com.shanhai.hunt.inventory.CombatWeaponContainer;
import com.shanhai.hunt.inventory.CombatWeaponItemSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 背包界面的战斗武器槽（第二版新增）。
 *
 * <p>为什么必须用 Mixin：原版 {@link InventoryMenu} 的槽位表在构造时写死，
 * 服务端和客户端各自 new 一份，只有两边在同一下标加同一个槽，
 * 原版点击 / Shift 点击 / 容器同步才会一致。Forge 没有「往已有菜单加槽」的事件。</p>
 *
 * <ul>
 *     <li>{@code <init>}：末尾加武器槽，下标固定 46（原版占 0–45）。构造器名不会被混淆。</li>
 *     <li>{@code quickMoveStack}：Shift 点击，方法名由 refmap 映射到生产环境名（{@code m_7648_}）。</li>
 * </ul>
 *
 * <p><b>注意</b>：这里刻意不写 lambda / 方法引用。{@code this::moveItemStackTo} 会生成
 * 参数类型为 {@code InventoryMenuMixin} 的合成方法，Mixin 重命名后描述符不会一起改写，
 * 目标类在校验时会去加载已被 Mixin 标记为 invalid 的 Mixin 类，直接崩在客户端启动阶段
 * （{@code NoClassDefFoundError: ...InventoryMenuMixin is invalid}）。</p>
 */
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuMixin extends AbstractContainerMenu implements com.shanhai.hunt.inventory.CombatSlotMarker {

    protected InventoryMenuMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Inject(method = "<init>", at = @At("TAIL"), remap = false)
    private void shanhai$addCombatWeaponSlot(Inventory inventory, boolean active, Player player,
                                             CallbackInfo ci) {
        this.addSlot(new CombatWeaponItemSlot(new CombatWeaponContainer(player), 0,
                CombatSlotLayout.SLOT_X, CombatSlotLayout.SLOT_Y));
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true, require = 0)
    private void shanhai$quickMoveStack(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        int combatIndex = CombatSlotLayout.SLOT_INDEX;
        if (combatIndex >= this.slots.size()) {
            return;
        }
        Slot combatSlot = this.slots.get(combatIndex);

        // 1) 从武器槽 Shift 点击 → 放回背包主体（9–44）
        if (index == combatIndex) {
            if (!combatSlot.hasItem()) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            ItemStack stack = combatSlot.getItem();
            ItemStack copy = stack.copy();
            if (!this.moveItemStackTo(stack, 9, 45, false)) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            if (stack.isEmpty()) {
                combatSlot.setByPlayer(ItemStack.EMPTY);
            } else {
                combatSlot.setChanged();
            }
            if (stack.getCount() == copy.getCount()) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            combatSlot.onTake(player, stack);
            cir.setReturnValue(copy);
            return;
        }

        // 2) 从背包/快捷栏 Shift 点击战斗武器 → 优先塞进武器槽
        if (index >= 9 && index < 45) {
            Slot source = this.slots.get(index);
            ItemStack stack = source.getItem();
            if (!stack.isEmpty() && stack.getItem() instanceof ICombatWeapon && !combatSlot.hasItem()) {
                ItemStack copy = stack.copy();
                if (!this.moveItemStackTo(stack, combatIndex, combatIndex + 1, false)) {
                    cir.setReturnValue(ItemStack.EMPTY);
                    return;
                }
                if (stack.isEmpty()) {
                    source.setByPlayer(ItemStack.EMPTY);
                } else {
                    source.setChanged();
                }
                if (stack.getCount() == copy.getCount()) {
                    cir.setReturnValue(ItemStack.EMPTY);
                    return;
                }
                source.onTake(player, stack);
                cir.setReturnValue(copy);
            }
        }
    }
}
