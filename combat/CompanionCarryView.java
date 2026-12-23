package com.saofulldive.client.combat;

import com.saofulldive.common.combat.SwordSheatheManager.BackRenderPlan;
import com.saofulldive.common.combat.SwordSheatheManager.RenderEntry;
import com.saofulldive.common.compat.modern.AincradCompanionCombat;
import com.saofulldive.common.compat.modern.CompanionCarry;
import com.saofulldive.common.compat.modern.CompanionProgression;
import com.saofulldive.common.world.dimension.ModDimensions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.jetbrains.annotations.Nullable;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.model.armature.HumanoidArmature;

/** Evaluate the player's X-key carry path against the server clock, including for late trackers. */
public record CompanionCarryView(LivingEntity mob, BackRenderPlan plan, boolean back, float time) {
    @Nullable
    public static CompanionCarryView of(LivingEntity mob, float partial) {
        if (!(mob instanceof CompanionProgression.Fighter npc) || !CompanionCarry.supports(mob, mob.getMainHandItem())) return null;
        long end = npc.sao$carryEnd();
        float time = CompanionCarry.stowTime(end, mob.level().getGameTime(), partial);
        var main = new RenderEntry(BuiltInRegistries.ITEM.getKey(mob.getMainHandItem().getItem()), end <= 0, true, false);
        var off = CompanionCarry.supports(mob, mob.getOffhandItem())
                ? new RenderEntry(BuiltInRegistries.ITEM.getKey(mob.getOffhandItem().getItem()), end <= 0, true, true) : null;
        return new CompanionCarryView(mob, new BackRenderPlan(main, off), off != null || main.profile().prefersBack(), time);
    }

    // The carry renderer owns both blades of a dual pair. Suppress only leftover combat items,
    // including a lone shield, without hiding a potion or changing the server equipment slots.
    public static boolean hideHeld(LivingEntity mob, ItemStack item, @Nullable CompanionCarryView view) {
        if (!(mob instanceof CompanionProgression.Fighter) || item.isEmpty()
                || !ModDimensions.isAincradRealm(mob.level())) return false;
        if (view != null && view.time() < CompanionCarry.RELAX_AT) return false;
        if (AincradCompanionCombat.meleeEquipment(EquipmentSlot.OFFHAND, item)) {
            return view != null || CompanionCarry.inSafeZone(mob);
        }
        return (view == null || view.time() >= 1) && CompanionCarry.inSafeZone(mob)
                && (CompanionCarry.supports(mob, item) || item.getItem() instanceof ProjectileWeaponItem);
    }

    public SwordCarryMotion.Mount mount(RenderEntry entry) {
        return SwordCarryMotion.forEntry(mob, plan, entry, back, time);
    }

    @Nullable
    public ClientSheatheAnimator.UpperBodySample sample(float partial) {
        if (time <= 0 || !mob.isAlive() || mob.isUsingItem() || mob.isSleeping() || mob.isSwimming()) return null;
        if (time >= 1) {
            return ClientSheatheAnimator.sampleRelaxedSheathedPose(mob.walkAnimation.position(partial),
                    mob.walkAnimation.speed(partial), mob.tickCount + partial, true,
                    plan.isDual() || mob.getOffhandItem().isEmpty() || hideHeld(mob, mob.getOffhandItem(), this));
        }
        var type = ClientSheatheAnimator.resolveAnimType(plan.primary().sheathed(), back);
        return ClientSheatheAnimator.sampleCarryPose(mob, plan, type, type.isDraw() ? 1 - time : time);
    }

    public void blend(Pose pose, HumanoidArmature rig, float partial) {
        var sample = sample(partial);
        if (pose == null || sample == null) return;
        boolean left = mob.getMainArm() == HumanoidArm.LEFT;
        EpicFightSkillPose.applyUpperBodyOverlay(pose, rig, sample.frame(), left,
                sample.torsoWeight(), sample.rightArmWeight(), sample.leftArmWeight());
        if (time >= 1) return;
        ClientSheatheAnimator.reachGrip(mob, plan.primary(), mount(plan.primary()), pose, rig, left);
        if (plan.isDual()) ClientSheatheAnimator.reachGrip(mob, plan.secondary(), mount(plan.secondary()), pose, rig, left);
    }
}
