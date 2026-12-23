package com.saofulldive.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.saofulldive.common.compat.modern.CompanionActions;
import com.saofulldive.common.compat.modern.CompanionPotionMotion;
import com.saofulldive.common.compat.modern.CompanionProgression;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.utils.math.MathUtils;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

/** Sample the same contact clock for the rig and the temporary left-hand prop. */
public record CompanionPotionView(ItemStack bottle, CompanionPotionMotion motion, AnimationClip clip) {
    public static CompanionPotionView of(LivingEntityPatch<?> patch, float partial) {
        var mob = patch.getOriginal();
        if (!(mob instanceof CompanionProgression.Fighter npc) || npc.sao$potionContact() == 0
                || !mob.isAlive() || patch.getEntityState().inaction()) return null;
        ItemStack bottle = npc.sao$bottle();
        if (bottle.isEmpty()) return null;
        var motion = CompanionPotionMotion.sample(npc.sao$potionContact(), mob.level().getGameTime(),
                partial, bottle.getUseDuration(mob));
        if (motion == null) return null;
        var action = motion.throwing() ? CompanionActions.THROW : CompanionActions.DRINK;
        if (action == null || action.isEmpty()) return null;
        var clip = action.get().getAnimationClip();
        return clip == null || clip.getClipTime() <= 0 ? null : new CompanionPotionView(bottle, motion, clip);
    }

    public void blend(Pose pose) {
        if (motion.poseWeight() <= 0) return;
        Pose upper = clip.getPoseInTime(Math.min(motion.frame() / 60F, clip.getClipTime()));
        Pose mixed = motion.poseWeight() >= 1 ? upper : Pose.interpolatePose(pose, upper, motion.poseWeight());
        // Keep the leg cycle and the active weapon stance on the right arm.
        mixed.getJointTransformData().forEach((name, joint) -> {
            switch (name) {
                case "Root" -> {
                    // A rapier stance can turn the pelvis sideways. During a stationary throw
                    // align it to the baked grip from which the server spawns the projectile.
                    if (motion.throwing()) pose.putJointData(name, joint);
                }
                case "Torso", "Chest", "Head", "Shoulder_L", "Arm_L", "Elbow_L", "Hand_L", "Tool_L" ->
                        pose.putJointData(name, joint);
                default -> { }
            }
        });
    }

    public void render(LivingEntityPatch<?> patch, OpenMatrix4f[] poses, PoseStack stack,
                       MultiBufferSource buffer, int light) {
        var mob = patch.getOriginal();
        if (motion.bottleScale() <= 0 || mob.isInvisible()) return;
        var tool = patch.getArmature().searchJointByName("Tool_L");
        if (tool == null || poses == null || tool.getId() < 0 || tool.getId() >= poses.length
                || poses[tool.getId()] == null) return;
        var items = Minecraft.getInstance().getItemRenderer();
        var model = items.getModel(bottle, mob.level(), mob, mob.getId());
        stack.pushPose();
        try {
            MathUtils.mulStack(stack, poses[tool.getId()]);
            stack.translate(0, 0.025, 0.125);
            // Generated items are flat. Turn only the label about the bottle's own long axis
            // to keep the silhouette legible without moving the neck away from the lips.
            if (!model.isGui3d()) {
                var view = stack.last().pose();
                float x = view.m00() * view.m30() + view.m01() * view.m31() + view.m02() * view.m32();
                float z = view.m20() * view.m30() + view.m21() * view.m31() + view.m22() * view.m32();
                stack.mulPose(com.mojang.math.Axis.YP.rotation((float) Math.atan2(-x, -z)));
            }
            float size = 0.43F * motion.bottleScale();
            stack.scale(size, size, size);
            items.render(bottle, ItemDisplayContext.NONE, false, stack, buffer, light, OverlayTexture.NO_OVERLAY, model);
        } finally {
            stack.popPose();
        }
    }
}
