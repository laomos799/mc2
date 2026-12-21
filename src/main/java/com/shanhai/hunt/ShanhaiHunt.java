package com.shanhai.hunt;

import com.mojang.logging.LogUtils;
import com.shanhai.hunt.combat.GreatswordWeapon;
import com.shanhai.hunt.combat.WeaponRegistry;
import com.shanhai.hunt.network.CombatNetwork;
import com.shanhai.hunt.registry.ModEntities;
import com.shanhai.hunt.registry.ModItems;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * 山海猎录 · 战斗原型主类。
 *
 * <p>第一版只做「双模式玩家战斗 + 大剑 + 训练假人」，
 * 不含 Boss、狩猎循环、任务、装备掉落与多人匹配。</p>
 */
@Mod(ShanhaiHunt.MODID)
public class ShanhaiHunt {
    public static final String MODID = "shanhai";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ShanhaiHunt() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModItems.ITEMS.register(modBus);
        ModEntities.ENTITIES.register(modBus);

        modBus.addListener(this::commonSetup);
        MinecraftForge.EVENT_BUS.register(this);

        CombatNetwork.register();
        LOGGER.info("[山海猎录] 战斗原型加载中…");
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            WeaponRegistry.register(ModItems.GREATSWORD.get(), GreatswordWeapon.INSTANCE);
            // 提前加载背包菜单类：让武器槽 Mixin 在启动阶段就完成注入，
            // 注入失败会立刻在日志里暴露，而不是等玩家打开背包才崩。
            try {
                Class<?> menu = Class.forName("net.minecraft.world.inventory.InventoryMenu");
                LOGGER.info("[山海猎录] 背包菜单已加载（战斗武器槽 Mixin 检查点）: {}", menu.getName());
            } catch (Throwable throwable) {
                LOGGER.error("[山海猎录] 背包菜单加载失败，战斗武器槽 Mixin 可能未生效", throwable);
            }
        });
    }
}
