package com.saofulldive.client.combat;

import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import net.minecraft.world.entity.LivingEntity;
import com.saofulldive.client.renderer.hologram.SaoMenuAirTouchSolver;
import com.saofulldive.client.renderer.hologram.SaoMenuHologramClientManager;
import com.saofulldive.common.combat.SwordSheatheManager;
import com.saofulldive.common.item.weapon.base.SAOSwordItem;
import com.saofulldive.common.item.weapon.base.SAOWeaponType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.client.animation.property.TrailInfo;
import yesman.epicfight.api.model.Armature;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.api.utils.math.Vec3f;
import yesman.epicfight.client.events.engine.RenderEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.AbstractClientPlayerPatch;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Converts model-space rotations through each joint's actual bind basis and exposes
 * world-space Tool_R / Tool_L blade endpoint transforms from Epic Fight's HumanoidArmature.
 */
public final class EpicFightSkillPose {
    private static final Map<HumanoidArmature, Map<Joint, Quaternionf>> BIND_BASES = new WeakHashMap<>();
    // Model space X/Y inverted -> Epic Fight model Y-up.
    private static final Quaternionf MODEL_TO_EPIC = new Quaternionf().rotationZ((float) Math.PI);

    private EpicFightSkillPose() {}

    static void apply(Pose pose, HumanoidArmature rig, SkillPoseFrame frame, boolean leftHanded) {
        float weight = frame.weight;
        if (weight <= 0.0F) return;
        // Epic Fight mirrors getPose(F) after getPose(FZ); author the overlay right-handed once.
        SkillPoseFrame f = frame.copy();
        if (leftHanded) f.mirror();
        Map<Joint, Quaternionf> bases = BIND_BASES.computeIfAbsent(rig, EpicFightSkillPose::bindBases);
        if (f.hasExplicitChestAndShoulder) {
            rotate(pose, rig.torso, f.rotation[SkillPoseFrame.TORSO], weight, bases);
            rotate(pose, rig.chest, f.chestRotation, weight, bases);
            rotate(pose, rig.head, f.rotation[SkillPoseFrame.HEAD], weight, bases);
            rotate(pose, rig.shoulderR, f.rightShoulderRotation, weight, bases);
            rotate(pose, rig.armR, f.hasExplicitHorizontalSwing
                    ? horizontalArcArmRotation(f.rotation[SkillPoseFrame.RIGHT_ARM])
                    : explicitDiagonalArmRotation(f.rotation[SkillPoseFrame.RIGHT_ARM]), weight, bases);
            rotate(pose, rig.handR, new Quaternionf().rotationX(-f.rightElbow), weight, bases);
            rotate(pose, rig.elbowR, new Quaternionf().rotationX(-f.rightElbow * 0.5F), weight, bases);
            rotate(pose, rig.shoulderL, f.leftShoulderRotation, weight, bases);
            rotate(pose, rig.armL, f.hasExplicitDualArmSwing
                    ? horizontalArcArmRotation(f.rotation[SkillPoseFrame.LEFT_ARM])
                    : f.rotation[SkillPoseFrame.LEFT_ARM], weight, bases);
            rotate(pose, rig.handL, new Quaternionf().rotationX(-f.leftElbow), weight, bases);
            rotate(pose, rig.elbowL, new Quaternionf().rotationX(-f.leftElbow * 0.5F), weight, bases);
        } else {
            rotate(pose, rig.torso, fraction(f.rotation[SkillPoseFrame.TORSO], 0.40F), weight, bases);
            rotate(pose, rig.chest, fraction(f.rotation[SkillPoseFrame.TORSO], 0.60F), weight, bases);
            rotate(pose, rig.head, f.rotation[SkillPoseFrame.HEAD], weight, bases);
            arm(pose, rig.shoulderR, rig.armR, rig.handR, rig.elbowR, f.rotation[SkillPoseFrame.RIGHT_ARM], f.rightElbow, weight, bases);
            arm(pose, rig.shoulderL, rig.armL, rig.handL, rig.elbowL, f.rotation[SkillPoseFrame.LEFT_ARM], f.leftElbow, weight, bases);
        }
        rotate(pose, rig.thighR, f.rotation[SkillPoseFrame.RIGHT_LEG], weight, bases);
        rotate(pose, rig.thighL, f.rotation[SkillPoseFrame.LEFT_LEG], weight, bases);
        rotate(pose, rig.legR, new Quaternionf().rotationX(f.rightKnee), weight, bases);
        rotate(pose, rig.legL, new Quaternionf().rotationX(f.leftKnee), weight, bases);
        rotate(pose, rig.kneeR, new Quaternionf().rotationX(f.rightKnee * 0.5F), weight, bases);
        rotate(pose, rig.kneeL, new Quaternionf().rotationX(f.leftKnee * 0.5F), weight, bases);
        if (f.hasExplicitChestAndShoulder) {
            rotate(pose, rig.toolR, f.hasExplicitHorizontalSwing
                    ? f.rotation[SkillPoseFrame.RIGHT_ITEM]
                    : explicitDiagonalToolRotation(f.rotation[SkillPoseFrame.RIGHT_ITEM], f.rotation[SkillPoseFrame.RIGHT_ARM]), weight, bases);
            rotate(pose, rig.toolL, f.hasExplicitDualArmSwing
                    ? f.rotation[SkillPoseFrame.LEFT_ITEM]
                    : toolRotation(f.rotation[SkillPoseFrame.LEFT_ITEM], f.rotation[SkillPoseFrame.LEFT_ARM]), weight, bases);
        } else {
            rotate(pose, rig.toolR, toolRotation(f.rotation[SkillPoseFrame.RIGHT_ITEM], f.rotation[SkillPoseFrame.RIGHT_ARM]), weight, bases);
            rotate(pose, rig.toolL, toolRotation(f.rotation[SkillPoseFrame.LEFT_ITEM], f.rotation[SkillPoseFrame.LEFT_ARM]), weight, bases);
        }
        if (f.gripSeparation > 0.0F && !f.hasExplicitDualArmSwing && !f.suppressSupportGrip) {
            solveGrip(pose, rig, f.gripSeparation / 16.0F, weight);
        }
        // Whole-body height, forward shift, and full-body 360 spin belong to Root. Preserve child translations and bind pose without addon entries.
        JointTransform existingRoot = pose.orElseEmpty(rig.rootJoint.getName());
        Quaternionf rootTarget = f.rootRotY != 0.0F
                ? jointSpace(new Quaternionf().rotationY(f.rootRotY), bases.get(rig.rootJoint))
                : new Quaternionf();
        Quaternionf rootRot = new Quaternionf().slerp(rootTarget, weight).normalize();
        Vec3f rootTrans = existingRoot.translation().copy();
        float keep = 1.0F - weight;
        rootTrans.x *= keep;
        rootTrans.y *= keep;
        rootTrans.z *= keep;
        Vector3f shift = new Quaternionf(bases.get(rig.rootJoint)).invert()
                .transform(new Vector3f(0.0F, f.bodyY * weight / 16.0F, f.bodyZ * weight / 16.0F));
        rootTrans.x += shift.x;
        rootTrans.y += shift.y;
        rootTrans.z += shift.z;
        pose.putJointData(rig.rootJoint.getName(), new JointTransform(rootTrans, rootRot, existingRoot.scale().copy()));
    }

    /**
     * Blends an upper-body-only procedural pose (torso, chest, head, arms, tools) onto Epic Fight's
     * existing Pose without touching legs, knees, or root translation/rotation.
     * Used by {@link ClientSheatheAnimator} for draw/sheathe animations and relaxed sheathed arms.
     */
    static void applyUpperBodyOverlay(
            Pose pose,
            HumanoidArmature rig,
            SkillPoseFrame frame,
            boolean leftHanded,
            float torsoWeight,
            float rightArmWeight,
            float leftArmWeight
    ) {
        if (pose == null || rig == null || frame == null) return;
        float tw = Math.clamp(torsoWeight, 0.0F, 1.0F);
        float rw = Math.clamp(rightArmWeight, 0.0F, 1.0F);
        float lw = Math.clamp(leftArmWeight, 0.0F, 1.0F);
        if (tw <= 1.0E-4F && rw <= 1.0E-4F && lw <= 1.0E-4F) return;

        SkillPoseFrame f = frame.copy();
        if (leftHanded) {
            f.mirror();
            float tmp = rw;
            rw = lw;
            lw = tmp;
        }
        Map<Joint, Quaternionf> bases = BIND_BASES.computeIfAbsent(rig, EpicFightSkillPose::bindBases);

        if (tw > 1.0E-4F) {
            blendExisting(pose, rig.torso, fraction(f.rotation[SkillPoseFrame.TORSO], 0.40F), tw, bases);
            blendExisting(pose, rig.chest, fraction(f.rotation[SkillPoseFrame.TORSO], 0.60F), tw, bases);
            blendExisting(pose, rig.head, f.rotation[SkillPoseFrame.HEAD], tw * 0.75F, bases);
        }
        if (rw > 1.0E-4F) {
            blendArmExisting(pose, rig.shoulderR, rig.armR, rig.handR, rig.elbowR, rig.toolR,
                    f.rotation[SkillPoseFrame.RIGHT_ARM], f.rightElbow, f.rotation[SkillPoseFrame.RIGHT_ITEM], rw, bases);
        }
        if (lw > 1.0E-4F) {
            blendArmExisting(pose, rig.shoulderL, rig.armL, rig.handL, rig.elbowL, rig.toolL,
                    f.rotation[SkillPoseFrame.LEFT_ARM], f.leftElbow, f.rotation[SkillPoseFrame.LEFT_ITEM], lw, bases);
        }
    }

    /**
     * Blends the SAO FullDive Menu air-touch hand/head/upper-body pose onto Epic Fight's
     * {@link Pose} using exact 2-bone IK toward the live 3D hologram cursor point.
     */
    public static void blendSaoMenuAirTouch(
            @Nullable Pose pose,
            @Nullable Armature armature,
            @Nullable AbstractClientPlayer player,
            float partialTicks
    ) {
        if (pose == null || !(armature instanceof HumanoidArmature rig) || player == null) {
            return;
        }
        if (SkillPoseAnimator.isAnimating(player) || SaoMenuHologramClientManager.isRenderingGuiPreview()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player && mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        SaoMenuHologramClientManager.HologramEntry holo = SaoMenuHologramClientManager.getEntry(player.getUUID());
        if (holo == null || holo.openProgress <= 0.008F) {
            return;
        }

        boolean leftHanded = player.getMainArm() == HumanoidArm.LEFT;
        float bodyYaw = Mth.rotLerp(partialTicks, player.yBodyRotO, player.yBodyRot);
        float yawDeltaDeg = Mth.wrapDegrees(holo.smoothYaw - bodyYaw);
        ItemStack offhand = player.getOffhandItem();
        boolean offhandFree = offhand.isEmpty()
                || (SwordSheatheManager.hasBackScabbard(offhand) && SwordSheatheManager.isSheathed(player));

        applySaoMenuAirTouch(
                pose, rig,
                holo.smoothMouseX, holo.smoothMouseY, holo.clickPulse,
                holo.openProgress, yawDeltaDeg, player.getBbHeight(),
                leftHanded, offhandFree
        );
    }

    /**
     * Pure deterministic Epic Fight 2-bone IK solver for SAO Menu hologram cursor tracking.
     * Separated from Minecraft client singletons so it is directly unit-testable on {@code biped.json}.
     */
    public static void applySaoMenuAirTouch(
            Pose pose,
            HumanoidArmature rig,
            float smoothMouseX,
            float smoothMouseY,
            float clickPulse,
            float openProgress,
            float yawDeltaDeg,
            float bbHeight,
            boolean leftHanded,
            boolean offhandFree
    ) {
        if (pose == null || rig == null) return;
        float p = Mth.clamp(openProgress, 0.0F, 1.0F);
        float w = 1.0F - (1.0F - p) * (1.0F - p) * (1.0F - p);
        if (w <= 1.0E-4F) return;

        SaoMenuAirTouchSolver.AirTouchTargets targets = SaoMenuAirTouchSolver.solve(
                smoothMouseX, smoothMouseY, clickPulse, yawDeltaDeg, bbHeight, leftHanded);
        Map<Joint, Quaternionf> bases = BIND_BASES.computeIfAbsent(rig, EpicFightSkillPose::bindBases);

        // Square upper torso slightly toward the floating SAO hologram (counters angled Epic Fight combat stances)
        Quaternionf torsoTarget = new Quaternionf().rotationZYX(0.0F, targets.torsoYaw(), 0.02F);
        float torsoWeight = w * 0.90F;
        blendExisting(pose, rig.torso, fraction(torsoTarget, 0.40F), torsoWeight, bases);
        blendExisting(pose, rig.chest, fraction(torsoTarget, 0.60F), torsoWeight, bases);

        // Head tracks the exact cursor point on the floating hologram (compensated for torso turn)
        Quaternionf headTarget = new Quaternionf().rotationZYX(0.0F, targets.headYRot() - targets.torsoYaw() * 0.85F, targets.headXRot());
        blendExisting(pose, rig.head, headTarget, w * 0.88F, bases);

        Joint shoulder = leftHanded ? rig.shoulderL : rig.shoulderR;
        Joint upper = leftHanded ? rig.armL : rig.armR;
        Joint forearm = leftHanded ? rig.handL : rig.handR;
        Joint elbow = leftHanded ? rig.elbowL : rig.elbowR;
        Joint tool = leftHanded ? rig.toolL : rig.toolR;

        // Clear any running/combat translation offsets on active arm before measuring reach
        float keep = 1.0F - w;
        fadeCarryOffset(pose, upper, keep);
        fadeCarryOffset(pose, tool, keep);

        // Neutralize shoulder roll/twist so upper arm raises cleanly toward the cursor
        blendExisting(pose, shoulder, new Quaternionf(), w * 0.88F, bases);

        OpenMatrix4f[] matrices = rig.getPoseAsTransformMatrix(pose, false);
        Vector3f shoulderPos = position(matrices, upper);
        float maxReach = length(matrices, upper, forearm) + length(matrices, forearm, tool);
        Vector3f handTarget = new Vector3f(shoulderPos).fma(maxReach * targets.epicReachRatio(), targets.armDirEpic());
        solveArm(pose, rig, upper, forearm, tool, elbow, handTarget, new Vector3f(targets.epicElbowPole()), w);

        Quaternionf neutralItem = new Quaternionf();
        blendExisting(pose, tool, neutralItem, w * 0.75F, bases);

        // Gently relax empty/sheathed off-hand so two-handed Epic Fight combat guards don't float awkwardly
        if (offhandFree) {
            Quaternionf offRot = new Quaternionf().rotationZYX(leftHanded ? 0.08F : -0.08F, 0.0F, 0.06F);
            if (leftHanded) {
                blendArmExisting(pose, rig.shoulderR, rig.armR, rig.handR, rig.elbowR, rig.toolR,
                        offRot, 0.20F, neutralItem, w * 0.72F, bases);
            } else {
                blendArmExisting(pose, rig.shoulderL, rig.armL, rig.handL, rig.elbowL, rig.toolL,
                        offRot, 0.20F, neutralItem, w * 0.72F, bases);
            }
        }
    }

    private static void blendArmExisting(
            Pose pose,
            Joint shoulder,
            Joint upper,
            Joint forearm,
            Joint elbow,
            Joint tool,
            Quaternionf armRot,
            float elbowBend,
            Quaternionf itemRot,
            float weight,
            Map<Joint, Quaternionf> bases
    ) {
        blendExisting(pose, shoulder, fraction(armRot, 0.14F), weight, bases);
        blendExisting(pose, upper, fraction(armRot, 0.86F), weight, bases);
        float safeBend = Float.isFinite(elbowBend) ? Math.clamp(elbowBend, 0.0F, 2.6F) : 0.0F;
        blendExisting(pose, forearm, new Quaternionf().rotationX(-safeBend), weight, bases);
        blendExisting(pose, elbow, new Quaternionf().rotationX(-safeBend * 0.5F), weight, bases);
        blendExisting(pose, tool, itemRot, weight, bases);
    }

    private static void blendExisting(
            Pose pose,
            Joint joint,
            Quaternionf modelRotation,
            float weight,
            Map<Joint, Quaternionf> bases
    ) {
        Quaternionf basis = bases.get(joint);
        if (joint == null || joint == Joint.EMPTY || basis == null) return;
        JointTransform existing = pose.orElseEmpty(joint.getName());
        Quaternionf baseRot = new Quaternionf(existing.rotation());
        if (!isFiniteQuaternion(baseRot) || baseRot.lengthSquared() < 1.0E-6F) {
            baseRot.identity();
        } else {
            baseRot.normalize();
        }
        Quaternionf target = jointSpace(modelRotation, basis);
        if (!isFiniteQuaternion(target) || target.lengthSquared() < 1.0E-6F) {
            target.identity();
        } else {
            target.normalize();
        }
        Quaternionf blended = baseRot.slerp(target, Math.clamp(weight, 0.0F, 1.0F)).normalize();
        if (!isFiniteQuaternion(blended)) {
            blended = new Quaternionf();
        }
        pose.putJointData(joint.getName(), new JointTransform(
                existing.translation().copy(),
                blended,
                existing.scale().copy()
        ));
    }

    private static boolean isFiniteQuaternion(Quaternionf q) {
        return Float.isFinite(q.x) && Float.isFinite(q.y) && Float.isFinite(q.z) && Float.isFinite(q.w);
    }

    /**
     * Direct overwrite helper for a named joint's rotation in degrees (ZYX Euler -> Radian Quaternion),
     * overwriting JointTransform.rotation() without multiplying onto Epic Fight's Idle pose.
     */
    public static void setJointRotationDeg(Pose pose, String jointName, float pitchDeg, float yawDeg, float rollDeg) {
        if (pose == null || jointName == null) return;
        JointTransform jt = pose.orElseEmpty(jointName);
        Quaternionf q = new Quaternionf().rotationZYX(
                rollDeg * ((float) Math.PI / 180.0F),
                yawDeg * ((float) Math.PI / 180.0F),
                pitchDeg * ((float) Math.PI / 180.0F)
        );
        jt.rotation().set(q);
        pose.putJointData(jointName, jt);
    }

    public static void setRootTranslation(Pose pose, float x, float y, float z) {
        if (pose == null) return;
        JointTransform jt = pose.orElseEmpty("Root");
        jt.translation().set(x, y, z);
        pose.putJointData("Root", jt);
    }

    /**
     * Computes real-time world-space [basePos, tipPos] of the held weapon directly from Epic Fight's
     * Tool_R / Tool_L armature joint and item skin trailInfo endpoints.
     */
    @Nullable
    public static Vec3[] computeWorldBladeEndpoints(@Nullable LivingEntity player, InteractionHand hand, float partialTick) {
        if (player == null) return null;
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return null;
        try {
            var patch = EpicFightCapabilities.getEntityPatch(player, LivingEntityPatch.class);
            if (patch == null || (patch instanceof AbstractClientPlayerPatch<?> p && !p.isEpicFightMode())) return null;
            if (!(patch.getArmature() instanceof HumanoidArmature rig)) return null;

            Joint toolJoint = hand == InteractionHand.OFF_HAND ? rig.toolL : rig.toolR;
            if (toolJoint == null || toolJoint == Joint.EMPTY) return null;

            Pose pose = patch.getAnimator().getPose(partialTick);
            if (pose == null) return null;

            Vec3 localStart = null;
            Vec3 localEnd = null;
            var itemRenderer = RenderEngine.getInstance().getItemRenderer(stack);
            if (itemRenderer != null && itemRenderer.trailInfo() != null) {
                TrailInfo ti = itemRenderer.trailInfo();
                localStart = ti.start();
                localEnd = ti.end();
            }
            if (localStart == null || localEnd == null || localStart.distanceToSqr(localEnd) < 1.0E-4D) {
                SAOWeaponType wtype = (stack.getItem() instanceof SAOSwordItem sao) ? sao.getWeaponType() : SAOWeaponType.ONE_HANDED_SWORD;
                double len = switch (wtype) {
                    case DAGGER -> 1.15D;
                    case TWO_HANDED_SWORD, THORN_SPEAR, SCYTHE -> 2.35D;
                    case KATANA, ESTOC -> 1.95D;
                    case RAPIER -> 1.85D;
                    case CURVED_SWORD -> 1.75D;
                    default -> 1.70D;
                };
                localStart = new Vec3(0.0D, 0.0D, -0.22D);
                localEnd = new Vec3(0.0D, 0.16D, -len);
            }

            Vec3 entityPos = player.getPosition(partialTick);
            OpenMatrix4f modelMatrix = patch.getModelMatrix(partialTick);
            OpenMatrix4f modelWorldMatrix = OpenMatrix4f.createTranslation((float) entityPos.x, (float) entityPos.y, (float) entityPos.z)
                    .rotateDeg(180.0F, Vec3f.Y_AXIS)
                    .mulBack(modelMatrix);
            OpenMatrix4f jointWorldMatrix = rig.getBoundTransformFor(pose, toolJoint).mulFront(modelWorldMatrix);
            Vec3 worldStart = OpenMatrix4f.transform(jointWorldMatrix, localStart);
            Vec3 worldEnd = OpenMatrix4f.transform(jointWorldMatrix, localEnd);
            return new Vec3[]{worldStart, worldEnd};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Re-solve against the actual arm lengths; modded rigs need not have Vanilla's proportions. */
    private static void solveGrip(Pose pose, HumanoidArmature rig, float separation, float weight) {
        OpenMatrix4f[] matrices = rig.getPoseAsTransformMatrix(pose, false);
        Quaternionf grip = physicalRotation(matrices[rig.toolR.getId()]);
        Vector3f offset = new Quaternionf(grip).transform(new Vector3f(0, 0, separation));
        Vector3f target = position(matrices, rig.toolR);
        Vector3f rightShoulder = position(matrices, rig.armR);
        Vector3f leftShoulder = position(matrices, rig.armL);
        float rightReach = length(matrices, rig.armR, rig.handR) + length(matrices, rig.handR, rig.toolR) - 0.005F;
        float leftReach = length(matrices, rig.armL, rig.handL) + length(matrices, rig.handL, rig.toolL) - 0.005F;
        for (int i = 0; i < 20; i++) {
            projectReach(target, new Vector3f(leftShoulder).sub(offset), leftReach);
            projectReach(target, rightShoulder, rightReach);
        }
        solveArm(pose, rig, rig.armR, rig.handR, rig.toolR, rig.elbowR, target, false, weight);
        solveArm(pose, rig, rig.armL, rig.handL, rig.toolL, rig.elbowL, new Vector3f(target).add(offset), true, weight);
        matrices = rig.getPoseAsTransformMatrix(pose, false);
        orientTool(pose, rig.toolR, matrices, grip, weight);
        orientTool(pose, rig.toolL, matrices, grip, weight);
    }

    static void reachCarryPoint(Pose pose, HumanoidArmature rig, Vector3f torsoPoint, boolean left, float weight) {
        reachCarryPoint(pose, rig, torsoPoint, left, weight, false);
    }

    static void reachCarryPoint(Pose pose, HumanoidArmature rig, Vector3f torsoPoint, boolean left,
                                float weight, boolean supportingCase) {
        // Longsword running offsets Arm_R and greatsword running offsets Tool_R.
        // Fade both translations before measuring reach, leaving the leg tracks intact.
        float keep = 1F - Math.clamp(weight, 0F, 1F);
        fadeCarryOffset(pose, left ? rig.armL : rig.armR, keep);
        fadeCarryOffset(pose, left ? rig.toolL : rig.toolR, keep);
        var matrices = rig.getPoseAsTransformMatrix(pose, false);
        var point = SwordCarryMotion.toEpicLocal(torsoPoint);
        Vec3 world = OpenMatrix4f.transform(matrices[rig.chest.getId()], new Vec3(point.x, point.y, point.z));
        Vector3f target = new Vector3f((float) world.x, (float) world.y, (float) world.z);
        Joint arm = left ? rig.armL : rig.armR;
        if (!target.isFinite() || target.distanceSquared(position(matrices, arm)) < 1.0E-6F) return;
        float inward = left ? torsoPoint.x : -torsoPoint.x;
        float front = 1 - SwordCarryMotion.ease(0.18F, 0.405F, inward);
        Vector3f pole = new Vector3f(left ? -0.35F : 0.35F, -1, 0.15F)
                .lerp(new Vector3f(left ? -0.78F : 0.78F, -0.82F, -0.72F), front);
        // Keep the supporting forearm across the mouth instead of along the case.
        if (supportingCase) pole.set(left ? -0.43F : 0.43F, 0.66F, -0.23F);
        solveArm(pose, rig, arm, left ? rig.handL : rig.handR, left ? rig.toolL : rig.toolR,
                left ? rig.elbowL : rig.elbowR, target, pole, weight);
    }

    private static void fadeCarryOffset(Pose pose, Joint joint, float keep) {
        var original = pose.orElseEmpty(joint.getName());
        var offset = original.translation();
        if (offset.x == 0F && offset.y == 0F && offset.z == 0F) return;
        pose.putJointData(joint.getName(), new JointTransform(
                new yesman.epicfight.api.utils.math.Vec3f(offset.x * keep, offset.y * keep, offset.z * keep),
                new Quaternionf(original.rotation()), original.scale().copy()));
    }

    private static void projectReach(Vector3f point, Vector3f center, float radius) {
        Vector3f delta = new Vector3f(point).sub(center);
        if (delta.lengthSquared() > radius * radius) point.set(center).add(delta.normalize().mul(radius));
    }

    private static void solveArm(Pose pose, HumanoidArmature rig, Joint upper, Joint forearm, Joint tool, Joint elbow,
                                 Vector3f target, boolean left, float weight) {
        solveArm(pose, rig, upper, forearm, tool, elbow, target,
                new Vector3f(left ? -0.35F : 0.35F, -1.0F, 0.15F), weight);
    }

    private static void solveArm(Pose pose, HumanoidArmature rig, Joint upper, Joint forearm, Joint tool, Joint elbow,
                                 Vector3f target, Vector3f pole, float weight) {
        OpenMatrix4f[] matrices = rig.getPoseAsTransformMatrix(pose, false);
        Vector3f shoulder = position(matrices, upper);
        Vector3f oldElbow = position(matrices, forearm);
        float first = length(matrices, upper, forearm), second = length(matrices, forearm, tool);
        Vector3f delta = new Vector3f(target).sub(shoulder);
        float distance = Math.clamp(delta.length(), Math.abs(first - second) + 0.001F, first + second - 0.001F);
        Vector3f direction = delta.normalize();
        pole.fma(-pole.dot(direction), direction);
        if (pole.lengthSquared() < 1.0E-6F) pole.set(1, 0, 0);
        pole.normalize();
        float along = (first * first - second * second + distance * distance) / (2.0F * distance);
        float height = (float) Math.sqrt(Math.max(0, first * first - along * along));
        Vector3f desiredElbow = new Vector3f(shoulder).fma(along, direction).fma(height, pole);
        Quaternionf swing = new Quaternionf().rotationTo(new Vector3f(oldElbow).sub(shoulder).normalize(),
                new Vector3f(desiredElbow).sub(shoulder).normalize());
        rotateWorld(pose, upper, matrices, swing, weight);
        matrices = rig.getPoseAsTransformMatrix(pose, false);
        Vector3f newElbow = position(matrices, forearm);
        swing.rotationTo(position(matrices, tool).sub(newElbow).normalize(), new Vector3f(target).sub(newElbow).normalize());
        rotateWorld(pose, forearm, matrices, swing, weight);
        // Elbow is a deformation helper, not the parent of Hand; distribute half of the correction.
        rotateWorld(pose, elbow, matrices, new Quaternionf().slerp(swing, 0.5F), weight);
    }

    private static void orientTool(Pose pose, Joint tool, OpenMatrix4f[] matrices, Quaternionf desired, float weight) {
        Quaternionf current = physicalRotation(matrices[tool.getId()]);
        Quaternionf worldDelta = new Quaternionf(desired).mul(new Quaternionf(current).conjugate());
        rotateWorld(pose, tool, matrices, worldDelta, weight);
    }

    private static void rotateWorld(Pose pose, Joint joint, OpenMatrix4f[] matrices, Quaternionf delta, float weight) {
        Quaternionf current = physicalRotation(matrices[joint.getId()]);
        Quaternionf correction = new Quaternionf(current).conjugate().mul(delta).mul(current).normalize();
        JointTransform result = pose.orElseEmpty(joint.getName()).copy();
        result.rotation().premul(new Quaternionf().slerp(correction, weight).conjugate()).normalize();
        pose.putJointData(joint.getName(), result);
    }

    private static Vector3f position(OpenMatrix4f[] matrices, Joint joint) {
        var v = matrices[joint.getId()].toTranslationVector();
        return new Vector3f(v.x, v.y, v.z);
    }

    private static float length(OpenMatrix4f[] matrices, Joint from, Joint to) {
        return position(matrices, from).distance(position(matrices, to));
    }

    private static void arm(Pose pose, Joint shoulder, Joint upper, Joint forearm, Joint elbow,
                            Quaternionf rotation, float bend, float weight, Map<Joint, Quaternionf> bases) {
        rotate(pose, shoulder, fraction(rotation, 0.12F), weight, bases);
        rotate(pose, upper, fraction(rotation, 0.88F), weight, bases);
        // Hand is the forearm in HumanoidArmature; Elbow is a sibling deformation helper.
        rotate(pose, forearm, new Quaternionf().rotationX(-bend), weight, bases);
        rotate(pose, elbow, new Quaternionf().rotationX(-bend * 0.5F), weight, bases);
    }

    static Quaternionf jointSpace(Quaternionf modelRotation, Quaternionf bindBasis) {
        Quaternionf epicModel = new Quaternionf(MODEL_TO_EPIC).mul(modelRotation)
                .mul(new Quaternionf(MODEL_TO_EPIC).conjugate());
        // OpenMatrix4f.fromQuaternion stores the transpose of JOML's rotation matrix.
        return new Quaternionf(bindBasis).conjugate().mul(epicModel).mul(bindBasis).conjugate().normalize();
    }

    private static Quaternionf explicitDiagonalArmRotation(Quaternionf armRot) {
        Vector3f armEuler = SkillPoseFrame.eulerZYX(armRot);
        // When roll > 0 (Top-Left uppercut with torso/chest twisted left & leaning back), keep pitch strictly in front of head
        float effectivePitch = armEuler.z > 0.0F ? armEuler.x * 0.78F : armEuler.x;
        // Pitch first in the sagittal plane, then tilt the entire slash plane by roll (Z), avoiding longitudinal forearm twist
        return new Quaternionf().rotateZ(armEuler.z).rotateX(effectivePitch);
    }

    private static Quaternionf horizontalArcArmRotation(Quaternionf armRot) {
        Vector3f armEuler = SkillPoseFrame.eulerZYX(armRot);
        // Raise arm forward first (X), roll flat sideways around forward axis (Z), then sweep left-right horizontally (Y)
        return new Quaternionf().rotateY(armEuler.y).rotateZ(armEuler.z).rotateX(armEuler.x);
    }

    private static Quaternionf explicitDiagonalToolRotation(Quaternionf itemRot, Quaternionf armRot) {
        Vector3f itemEuler = SkillPoseFrame.eulerZYX(itemRot);
        Vector3f armEuler = SkillPoseFrame.eulerZYX(armRot);
        float radToDeg = 180.0F / (float) Math.PI;
        float raiseFactor = Math.clamp((-armEuler.x * radToDeg - 20.0F) / (140.0F - 20.0F), 0.0F, 1.0F);
        // Compensates for HumanoidArmature's 90-deg bind offset between forearm (-Y) and blade (-Z) across the 3-pose Golden Rule
        float extraToolDeg = 25.0F * (1.0F - raiseFactor) + 74.0F * Math.max(0.0F, 2.0F * raiseFactor - 1.0F);
        return new Quaternionf().rotationZYX(itemEuler.z, itemEuler.y, itemEuler.x + (extraToolDeg / radToDeg));
    }

    private static Quaternionf toolRotation(Quaternionf itemRot, Quaternionf armRot) {
        Vector3f itemEuler = SkillPoseFrame.eulerZYX(itemRot);
        Vector3f armEuler = SkillPoseFrame.eulerZYX(armRot);
        if (Math.abs(armEuler.z) < 1.0E-4F && Math.abs(itemEuler.y) < 1.0E-4F && Math.abs(itemEuler.z) > 1.0E-4F) {
            return new Quaternionf().rotationXYZ(itemEuler.x, itemEuler.y, itemEuler.z);
        }
        return itemRot;
    }

    private static Quaternionf fraction(Quaternionf rotation, float amount) {
        return new Quaternionf().slerp(rotation, amount).normalize();
    }

    private static void rotate(Pose pose, Joint joint, Quaternionf modelRotation, float weight, Map<Joint, Quaternionf> bases) {
        Quaternionf basis = bases.get(joint);
        if (joint == Joint.EMPTY || basis == null) return;
        JointTransform existing = pose.orElseEmpty(joint.getName());
        // Direct Absolute Rotation Override: compute target rotation from identity bind-pose rather than
        // multiplying/blending with Epic Fight or addon Idle rotations, and omit addon entries.
        Quaternionf targetRotation = new Quaternionf().slerp(jointSpace(modelRotation, basis), weight).normalize();
        JointTransform result = new JointTransform(
                existing.translation().copy(),
                targetRotation,
                existing.scale().copy()
        );
        pose.putJointData(joint.getName(), result);
    }

    private static Map<Joint, Quaternionf> bindBases(HumanoidArmature rig) {
        Map<Joint, Quaternionf> result = new HashMap<>();
        collectBind(rig.rootJoint, new OpenMatrix4f(), result);
        return result;
    }

    private static void collectBind(Joint joint, OpenMatrix4f parent, Map<Joint, Quaternionf> result) {
        OpenMatrix4f model = OpenMatrix4f.mul(parent, joint.getLocalTransform(), null);
        result.put(joint, physicalRotation(model));
        for (Joint child : joint.getSubJoints()) collectBind(child, model, result);
    }

    private static Quaternionf physicalRotation(OpenMatrix4f matrix) {
        return matrix.toQuaternion().conjugate().normalize();
    }
}
