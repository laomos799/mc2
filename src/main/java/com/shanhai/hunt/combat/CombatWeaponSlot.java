package com.shanhai.hunt.combat;

import com.shanhai.hunt.network.CombatNetwork;
import com.shanhai.hunt.network.S2CWeaponSlotPacket;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.util.INBTSerializable;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.network.PacketDistributor;

import javax.annotation.Nullable;

/**
 * 战斗武器槽（第二版新增）。
 *
 * <p>玩家身上只有一个武器槽，用 Forge Capability 挂在玩家实体上，随玩家 NBT 存档。
 * 只有 {@link ICombatWeapon} 能放进去；只有槽里有武器，Tab 才能进战斗。
 * 非战斗时武器渲染在背上，进战斗后换到主手并显示在快捷栏左侧的 HUD 槽里。</p>
 *
 * <p>同步策略：槽内容变化、玩家登录、其他玩家开始追踪时，服务端主动发
 * {@link S2CWeaponSlotPacket}；打开背包时额外的点击/Shift 点击由原版容器同步处理。</p>
 */
public class CombatWeaponSlot implements INBTSerializable<CompoundTag> {

    private static final String TAG_ITEM = "CombatWeapon";

    private static Capability<CombatWeaponSlot> capability;

    private final Player owner;
    private ItemStack stack = ItemStack.EMPTY;

    public CombatWeaponSlot(Player owner) {
        this.owner = owner;
    }

    public static Capability<CombatWeaponSlot> capability() {
        if (capability == null) {
            // 1.19+ 的能力在第一次 get 时按 token 自动注册，不需要额外的事件
            capability = CapabilityManager.get(new CapabilityToken<>() {
            });
        }
        return capability;
    }

    @Nullable
    public static CombatWeaponSlot get(@Nullable Player player) {
        if (player == null) {
            return null;
        }
        return player.getCapability(capability()).orElse(null);
    }

    /** 便捷：读槽里的武器，没有则返回空栈 */
    public static ItemStack weaponOf(@Nullable Player player) {
        CombatWeaponSlot slot = get(player);
        return slot == null ? ItemStack.EMPTY : slot.get();
    }

    /** 便捷：槽里是否有可用武器 */
    public static boolean hasWeapon(@Nullable Player player) {
        return !weaponOf(player).isEmpty();
    }

    public ItemStack get() {
        return stack;
    }

    public void set(ItemStack newStack) {
        this.stack = newStack == null ? ItemStack.EMPTY : newStack.copy();
        setChanged();
    }

    public boolean isEmpty() {
        return stack.isEmpty();
    }

    public boolean holdsWeapon() {
        return stack.getItem() instanceof ICombatWeapon;
    }

    /** 槽内容变化：服务端立刻广播一次，避免背挂渲染与 Tab 判定不同步 */
    public void setChanged() {
        if (!owner.level().isClientSide && owner instanceof ServerPlayer player) {
            sync(player);
        }
    }

    public static void sync(ServerPlayer player) {
        CombatWeaponSlot slot = get(player);
        if (slot == null) {
            return;
        }
        CombatNetwork.CHANNEL.send(
                PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new S2CWeaponSlotPacket(player.getId(), slot.stack));
    }

    /** 新玩家开始追踪某个玩家时补发一次 */
    public static void syncTo(ServerPlayer target, ServerPlayer viewer) {
        CombatWeaponSlot slot = get(target);
        if (slot == null) {
            return;
        }
        CombatNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer),
                new S2CWeaponSlotPacket(target.getId(), slot.stack));
    }

    // ------------------------------------------------------------------
    // NBT
    // ------------------------------------------------------------------

    @Override
    public CompoundTag serializeNBT() {
        CompoundTag tag = new CompoundTag();
        if (!stack.isEmpty()) {
            tag.put(TAG_ITEM, stack.save(new CompoundTag()));
        }
        return tag;
    }

    @Override
    public void deserializeNBT(CompoundTag tag) {
        stack = tag.contains(TAG_ITEM) ? ItemStack.of(tag.getCompound(TAG_ITEM)) : ItemStack.EMPTY;
    }

    /**
     * 挂在玩家实体上的能力提供者。放在单独的类里，避免 capability 在实体构造阶段被提前初始化。
     */
    public static class Provider implements ICapabilitySerializable<CompoundTag> {

        private final CombatWeaponSlot slot;
        private final LazyOptional<CombatWeaponSlot> optional;

        public Provider(Player owner) {
            this.slot = new CombatWeaponSlot(owner);
            this.optional = LazyOptional.of(() -> this.slot);
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
            return cap == capability() ? optional.cast() : LazyOptional.empty();
        }

        @Override
        public CompoundTag serializeNBT() {
            return slot.serializeNBT();
        }

        @Override
        public void deserializeNBT(CompoundTag nbt) {
            slot.deserializeNBT(nbt);
        }
    }
}
