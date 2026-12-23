package com.saofulldive.client.combat;

import com.saofulldive.SAOModMain;
import com.saofulldive.common.capability.SAOPlayerCapability;
import com.saofulldive.common.capability.SAOPlayerStats;
import com.saofulldive.common.combat.SaoEquipmentRequirementManager;
import com.saofulldive.common.item.weapon.base.SAOSwordItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.Locale;

/**
 * Client-side tooltip decorator showing live Level/STR/Overweight compatibility for SAOSwordItem.
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientEquipmentTooltipHandler {

    private ClientEquipmentTooltipHandler() {}

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        Player player = event.getEntity();
        if (player == null) return;
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof SAOSwordItem sword)) return;

        SAOPlayerStats stats = player.getData(SAOPlayerCapability.PLAYER_STATS);
        if (stats == null) return;

        float currentWeight = SaoEquipmentRequirementManager.computeEquippedWeight(player);
        boolean isEquipped = player.getMainHandItem() == stack || player.getOffhandItem() == stack;
        float projectedWeight = isEquipped ? currentWeight : (currentWeight + sword.getWeight());

        var eval = SaoEquipmentRequirementManager.evaluateRaw(
                stats.getLevel(),
                stats.getStr(),
                sword.getRequiredLevel(),
                sword.getRequiredStr(),
                projectedWeight,
                player.getAbilities().instabuild
        );

        if (eval.creativeBypass()) return;

        if (!eval.meetsRequirements()) {
            event.getToolTip().add(Component.literal("⚠ [CHƯA ĐỦ ĐIỀU KIỆN] " + eval.buildWarningText())
                    .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            event.getToolTip().add(Component.literal("  Khóa Sword Skill · -65% Sát thương · Giảm tốc đánh & chạy")
                    .withStyle(ChatFormatting.DARK_RED));
        } else if (eval.overweight()) {
            event.getToolTip().add(Component.literal(String.format(Locale.ROOT,
                            "⚠ [OVERWEIGHT] Tổng tải %.1f / %.1f Kg (Tăng STR để nâng giới hạn)",
                            eval.equippedWeightKg(), eval.maxWeightKg()))
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        } else {
            event.getToolTip().add(Component.literal(String.format(Locale.ROOT,
                            "✔ Đủ điều kiện trang bị (Tải trọng: %.1f / %.1f Kg)",
                            eval.equippedWeightKg(), eval.maxWeightKg()))
                    .withStyle(ChatFormatting.GREEN));
        }
    }
}
