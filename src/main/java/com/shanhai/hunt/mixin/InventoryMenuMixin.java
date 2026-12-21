package com.shanhai.hunt.mixin;

import com.shanhai.hunt.inventory.CombatSlotLayout;
import com.shanhai.hunt.inventory.CombatSlotQuickMove;
import com.shanhai.hunt.inventory.CombatWeaponContainer;
import com.shanhai.hunt.inventory.CombatWeaponItemSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 背包界面的战斗武器槽（第二版新增，开发环境 official 名称）。
 *
 * <p>为什么必须用 Mixin：原版 {@link InventoryMenu} 的槽位表在构造时写死，
 * 服务端和客户端各自 new 一份，只有两边在同一下标加同一个槽，
 * 原版点击 / Shift 点击 / 容器同步才会一致。Forge 没有「往已有菜单加槽」的事件。</p>
 *
 * <ul>
 *     <li>{@code <init>}：末尾加武器槽，下标固定 46（原版占 0–45）。构造器名不会被混淆。</li>
 *     <li>{@code quickMoveStack}：Shift 点击；生产环境由 {@link InventoryMenuSrgMixin} 接。</li>
 * </ul>
 */
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuMixin extends AbstractContainerMenu {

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
        ItemStack handled = CombatSlotQuickMove.handle(this, player, index, this::moveItemStackTo);
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }
}
