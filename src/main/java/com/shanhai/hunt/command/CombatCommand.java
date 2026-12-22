package com.shanhai.hunt.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.shanhai.hunt.ShanhaiHunt;
import com.shanhai.hunt.combat.CombatManager;
import com.shanhai.hunt.combat.CombatStateMachine;
import com.shanhai.hunt.combat.CombatTuning;
import com.shanhai.hunt.combat.CombatWeaponSlot;
import com.shanhai.hunt.combat.ServerCombatData;
import com.shanhai.hunt.entity.TrainingDummy;
import com.shanhai.hunt.registry.ModEntities;
import com.shanhai.hunt.registry.ModItems;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * /combat：查看状态（含连段路线与可接招式）、重置耐力、刷训练假人、把大剑放进武器槽。
 */
@Mod.EventBusSubscriber(modid = ShanhaiHunt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CombatCommand {

    private CombatCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("combat")
                .then(Commands.literal("status").executes(CombatCommand::status))
                .then(Commands.literal("charge").executes(CombatCommand::charge))
                .then(Commands.literal("stamina")
                        .executes(ctx -> {
                            ServerCombatData data = CombatManager.data(player(ctx));
                            return feedback(ctx, "耐力 " + Math.round(data.machine.stamina) + " / "
                                    + Math.round(CombatTuning.MAX_STAMINA));
                        })
                        .then(Commands.literal("reset").executes(ctx -> {
                            ServerPlayer player = player(ctx);
                            CombatManager.resetStamina(player);
                            return feedback(ctx, "耐力已回满");
                        })))
                .then(Commands.literal("dummy")
                        .executes(ctx -> spawnDummies(ctx, 1))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 16))
                                .executes(ctx -> spawnDummies(ctx, IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("clear").executes(CombatCommand::clearDummies))
                .then(Commands.literal("weapon").executes(CombatCommand::giveWeapon))
                .then(Commands.literal("slot").executes(CombatCommand::slotStatus))
                .then(Commands.literal("mode")
                        .then(Commands.literal("combat").executes(ctx -> setMode(ctx, true)))
                        .then(Commands.literal("explore").executes(ctx -> setMode(ctx, false)))));
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ctx.getSource().getPlayerOrException();
    }

    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        CombatStateMachine machine = CombatManager.data(player).machine;
        int now = (int) player.serverLevel().getGameTime();
        String text = String.format(
                "模式=%s 动作=%s 已进行=%d tick 耐力=%.1f 可接=%s 锁定=%s 霸体=%s",
                machine.mode, CombatStateMachine.shortName(machine.action), now - machine.actionStart,
                machine.stamina, machine.nextOptions(now),
                machine.lockTarget >= 0 ? String.valueOf(machine.lockTarget) : "无",
                machine.isHyperArmor(now) ? "是" : "否");
        feedback(ctx, text);
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        String slotText = slot == null ? "无能力"
                : (slot.isEmpty() ? "空" : slot.get().getHoverName().getString() + " ×" + slot.get().getCount());
        return feedback(ctx, "武器槽=" + slotText + " 缓冲输入=" + (machine.buffered() == null ? "无" : machine.buffered().name()));
    }

    /** /combat charge：蓄力状态机排查（tick / level / held / 最近一次转移原因） */
    private static int charge(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        CombatStateMachine machine = CombatManager.data(player).machine;
        int now = (int) player.serverLevel().getGameTime();
        return feedback(ctx, "蓄力 " + machine.chargeText(now));
    }

    private static int slotStatus(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        if (slot == null) {
            return feedback(ctx, "武器槽能力未挂载");
        }
        ItemStack stack = slot.get();
        return feedback(ctx, "武器槽=" + (stack.isEmpty() ? "空" : stack.getHoverName().getString()));
    }

    /** 测试用：直接把大剑放进战斗武器槽（免去手动从背包拖） */
    private static int giveWeapon(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        CombatWeaponSlot slot = CombatWeaponSlot.get(player);
        if (slot == null) {
            return feedback(ctx, "武器槽能力未挂载");
        }
        if (!slot.isEmpty()) {
            return feedback(ctx, "武器槽里已经有东西了，先拿出来");
        }
        slot.set(new ItemStack(ModItems.GREATSWORD.get()));
        return feedback(ctx, "已把大剑放进战斗武器槽，按 Tab 进战斗");
    }

    private static int spawnDummies(CommandContext<CommandSourceStack> ctx, int count) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 horizontal = new Vec3(look.x, 0.0D, look.z);
        if (horizontal.lengthSqr() < 1.0E-4D) {
            horizontal = new Vec3(0.0D, 0.0D, 1.0D);
        }
        horizontal = horizontal.normalize();
        Vec3 side = new Vec3(-horizontal.z, 0.0D, horizontal.x);

        int spawned = 0;
        for (int i = 0; i < count; i++) {
            TrainingDummy dummy = ModEntities.TRAINING_DUMMY.get().create(level);
            if (dummy == null) {
                continue;
            }
            double offset = (i - (count - 1) / 2.0D) * 1.4D;
            double x = player.getX() + horizontal.x * 3.0D + side.x * offset;
            double z = player.getZ() + horizontal.z * 3.0D + side.z * offset;
            dummy.moveTo(x, player.getY(), z, player.getYRot() + 180.0F, 0.0F);
            dummy.setYHeadRot(player.getYRot() + 180.0F);
            dummy.setYBodyRot(player.getYRot() + 180.0F);
            level.addFreshEntity(dummy);
            spawned++;
        }
        int result = spawned;
        ctx.getSource().sendSuccess(() -> Component.literal("已生成 " + result + " 个训练假人"), true);
        return spawned;
    }

    private static int clearDummies(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        List<TrainingDummy> dummies = player.level().getEntitiesOfClass(TrainingDummy.class,
                player.getBoundingBox().inflate(48.0D));
        dummies.forEach(Entity::discard);
        int removed = dummies.size();
        return feedback(ctx, "已清除 " + removed + " 个训练假人");
    }

    private static int setMode(CommandContext<CommandSourceStack> ctx, boolean combat) throws CommandSyntaxException {
        ServerPlayer player = player(ctx);
        CombatStateMachine machine = CombatManager.data(player).machine;
        if (machine.mode.isCombat() != combat) {
            CombatManager.toggleMode(player);
        }
        return feedback(ctx, combat ? "已切换到战斗态" : "已切换到非战斗态");
    }

    private static int feedback(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendSuccess(() -> Component.literal(message), false);
        return 1;
    }
}
