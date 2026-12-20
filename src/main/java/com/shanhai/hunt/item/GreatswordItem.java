package com.shanhai.hunt.item;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;

/**
 * 大剑：战斗态下所有攻击都由模组状态机接管，
 * 非战斗态保留原版左键手感（作为普通武器使用）。
 */
public class GreatswordItem extends Item {

    private static final Multimap<Attribute, AttributeModifier> ATTRIBUTES;

    static {
        ImmutableMultimap.Builder<Attribute, AttributeModifier> builder = ImmutableMultimap.builder();
        builder.put(Attributes.ATTACK_DAMAGE, new AttributeModifier(BASE_ATTACK_DAMAGE_UUID, "Weapon modifier",
                4.0D, AttributeModifier.Operation.ADDITION));
        builder.put(Attributes.ATTACK_SPEED, new AttributeModifier(BASE_ATTACK_SPEED_UUID, "Weapon modifier",
                -3.2D, AttributeModifier.Operation.ADDITION));
        ATTRIBUTES = builder.build();
    }

    public GreatswordItem(Properties properties) {
        super(properties);
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        if (slot == EquipmentSlot.MAINHAND) {
            return ATTRIBUTES;
        }
        return super.getDefaultAttributeModifiers(slot);
    }
}
