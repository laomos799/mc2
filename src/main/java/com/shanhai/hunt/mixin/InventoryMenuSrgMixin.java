package com.shanhai.hunt.mixin;

import com.shanhai.hunt.inventory.CombatSlotQuickMove;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 生产 jar（SRG 成员名 {@code m_38853_}）下的背包 Shift 点击注入。
 *
 * <p>与动画 Mixin 同样的处理：本工程不生成 refmap，所以官方名与 SRG 名各写一份、
 * 互斥生效、{@code require = 0}。武器槽本身的添加在 {@link InventoryMenuMixin} 的构造器注入里，
 * 构造器名不会被混淆，两个环境都生效。</p>
 */
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuSrgMixin extends AbstractContainerMenu {

    protected InventoryMenuSrgMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Inject(method = "m_38853_(Lnet/minecraft/world/entity/player/Player;I)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void shanhai$quickMoveStackSrg(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack handled = CombatSlotQuickMove.handle(this, player, index, this::moveItemStackTo);
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }
}
