package com.saofulldive.client.combat;

import com.saofulldive.common.combat.winter.WinterCadenceAnimations;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.LivingMotions;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/** Per-animator gait. Sampling the installed clips leaves the equipped bow's capability intact. */
public final class WinterSpearMotion {
    private float previousWalk, walk, previousRun, run;

    public void tick(PlayerPatch<?> patch) {
        var motion = patch.getCurrentLivingMotion();
        boolean sprint = motion == LivingMotions.RUN || motion == LivingMotions.CHASE;
        advance(sprint || motion == LivingMotions.WALK || motion == LivingMotions.SNEAK, sprint);
    }

    void advance(boolean moving, boolean sprint) {
        previousWalk = walk;
        previousRun = run;
        walk = Mth.approach(walk, moving ? 1F : 0F, 0.25F);
        run = Mth.approach(run, sprint ? 1F : 0F, 0.25F);
    }

    private static float ease(float f) {
        float t = Math.clamp(f, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** Leave the timed attack and all hit frames intact. Recover into the carry in the last four ticks. */
    public static float carryWeight(PlayerPatch<?> patch, float pt) {
        var layer = patch.getAnimator().getPlayerFor(null);
        if (layer == null) return 0F;
        var current = layer.getRealAnimation();
        if (!WinterCadenceAnimations.isWinterCadenceAnimation(current)) {
            return patch.getEntityState().inaction() ? 0F : 1F;
        }
        if (current.get().isRepeat() || layer.getAnimation().get().isLinkAnimation()) return 0F;
        float time = Mth.lerp(pt, layer.getPrevElapsedTime(), layer.getElapsedTime());
        return recovery(current.get().getAnimationClip().getClipTime(), time);
    }

    static float recovery(float duration, float elapsed) {
        return ease(1F - (duration - elapsed) / 0.20F);
    }

    public void blend(Pose pose, PlayerPatch<?> patch, Player player, float pt) {
        float weight = carryWeight(patch, pt);
        if (weight <= 0F || player.isSwimming() || player.isFallFlying() || player.isSleeping()
                || player.onClimbable() || !player.isAlive()) return;
        var hold = Animations.BIPED_HOLD_SPEAR;
        var step = Animations.BIPED_WALK_SPEAR;
        var sprint = Animations.BIPED_RUN_SPEAR;
        if (hold == null || step == null || sprint == null) return;
        Pose carry = sample(hold.get().getAnimationClip(), step.get().getAnimationClip(),
                sprint.get().getAnimationClip(), (player.tickCount + pt) * 0.05F,
                player.walkAnimation.position(pt) / 10.6667F, pt);
        if (carry == null) return;
        boolean armsOnly = player.isCrouching() || !player.onGround();
        Pose mixed = weight >= 1F ? carry : Pose.interpolatePose(pose, carry, weight);
        mixed.getJointTransformData().forEach((name, joint) -> {
            switch (name) {
                case "Shoulder_R", "Shoulder_L", "Arm_R", "Arm_L", "Elbow_R", "Elbow_L",
                        "Hand_R", "Hand_L", "Tool_R", "Tool_L" -> pose.putJointData(name, joint);
                case "Root", "Torso", "Chest", "Thigh_R", "Thigh_L", "Leg_R", "Leg_L", "Knee_R", "Knee_L" -> {
                    if (!armsOnly) pose.putJointData(name, joint);
                }
                default -> { } // Retain head tracking and any extra joints supplied by other mods.
            }
        });
    }

    Pose sample(AnimationClip hold, AnimationClip step, AnimationClip sprint, float seconds, float stride, float pt) {
        if (hold == null || step == null || sprint == null || hold.getClipTime() <= 0F
                || step.getClipTime() <= 0F || sprint.getClipTime() <= 0F) return null;
        float moving = ease(Mth.lerp(pt, previousWalk, walk));
        float fast = ease(Mth.lerp(pt, previousRun, run));
        float phase = stride - (float) Math.floor(stride);
        if (moving <= 0F) return hold.getPoseInTime(seconds % hold.getClipTime());
        Pose gait;
        if (fast >= 1F) gait = sprint.getPoseInTime(phase * sprint.getClipTime());
        else {
            gait = step.getPoseInTime(phase * step.getClipTime());
            if (fast > 0F) gait = Pose.interpolatePose(gait, sprint.getPoseInTime(phase * sprint.getClipTime()), fast);
        }
        if (moving >= 1F) return gait;
        return Pose.interpolatePose(hold.getPoseInTime(seconds % hold.getClipTime()), gait, moving);
    }
}
