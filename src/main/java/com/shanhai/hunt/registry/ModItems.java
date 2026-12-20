package com.shanhai.hunt.registry;

import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.item.GreatswordItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ShanhaiHunt.MODID);

    public static final RegistryObject<Item> GREATSWORD = ITEMS.register("greatsword",
            () -> new GreatswordItem(new Item.Properties().stacksTo(1).durability(1500)));

    private ModItems() {
    }
}
