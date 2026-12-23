package com.saofulldive.client.combat;

import net.minecraft.world.entity.LivingEntity;
import com.saofulldive.client.cinematic.ClientCinematicManager;
import com.saofulldive.common.combat.skill.SaoSwordSkillAnimations;
import com.saofulldive.common.network.packet.s2c.PlayCinematicS2CPacket.SceneType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.utils.math.Vec3f;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Replaces the procedural SkillPoseProfile pose with a Blender-authored Epic Fight clip
 * for skills registered in {@link SaoSwordSkillAnimations}.
 *
 * Includes C2 quintic lower-body cushioning from walk/sprint, seamless pose-to-pose Skill Connect
 * chaining, shortest-arc SLERP (preventing 360-degree antipodal spin flips after aerial/spin skills),
 * and smooth release blending when a skill ends or cancels early.
 */
public final class SkillJsonPoseOverride {

    private static final float LOWER_BODY_MIN_RAMP_IN_SEC = 0.115F;
    private static final float SKILL_CONNECT_BLEND_SEC = 0.110F;
    private static final float SWITCH_SKIP_BLEND_SEC = 0.080F;
    private static final float RELEASE_BLEND_SEC = 0.160F;

    private static final Set<String> LOWER_BODY_JOINTS = Set.of(
            "Thigh_R", "Leg_R", "Knee_R",
            "Thigh_L", "Leg_L", "Knee_L"
    );

    private static final Map<String, String> MIRROR_JOINT_MAP = Map.ofEntries(
            Map.entry("Arm_R", "Arm_L"),
            Map.entry("Arm_L", "Arm_R"),
            Map.entry("Hand_R", "Hand_L"),
            Map.entry("Hand_L", "Hand_R"),
            Map.entry("Elbow_R", "Elbow_L"),
            Map.entry("Elbow_L", "Elbow_R"),
            Map.entry("Tool_R", "Tool_L"),
            Map.entry("Tool_L", "Tool_R"),
            Map.entry("Shoulder_R", "Shoulder_L"),
            Map.entry("Shoulder_L", "Shoulder_R"),
            Map.entry("Thigh_R", "Thigh_L"),
            Map.entry("Thigh_L", "Thigh_R"),
            Map.entry("Leg_R", "Leg_L"),
            Map.entry("Leg_L", "Leg_R"),
            Map.entry("Knee_R", "Knee_L"),
            Map.entry("Knee_L", "Knee_R")
    );

    private static final Map<UUID, ClipHistory> HISTORY = new HashMap<>();

    private static final class ClipHistory {
        String activeSkillId = "";
        int activeCastSequence = -1;
        double clipStartSeconds = -1.0;
        boolean switchSkippedCast = false;
        Pose lastOutputPose = new Pose();
        Pose connectFromPose = null;
        Pose releaseFromPose = null;
        double lastEvalSeconds = -1.0;
        double releaseStartSeconds = -1.0;
        boolean hadActiveClip = false;
    }

    private SkillJsonPoseOverride() {}

    static void clearHistory(UUID uuid) { HISTORY.remove(uuid); }

    static boolean isPreviewAnimating(LivingEntity player) {
        if (player == null || !ClientCinematicManager.isActive()) return false;
        ClientCinematicManager.ActiveScene scene = ClientCinematicManager.getActiveScene();
        return scene != null
                && scene.type == SceneType.SWORD_SKILL_ULTIMATE
                && scene.floorNumber == 1
                && scene.targetEntityId == player.getId()
                && SaoSwordSkillAnimations.get(scene.bossKey) != null;
    }

    static boolean isReleasing(LivingEntity player) {
        if (player == null) return false;
        ClipHistory h = HISTORY.get(player.getUUID());
        if (h == null || !h.hadActiveClip) return false;
        double nowSec = (player.level().getGameTime()) * 0.05;
        if (h.releaseStartSeconds < 0.0) {
            return nowSec - h.lastEvalSeconds <= RELEASE_BLEND_SEC + 0.10;
        }
        return nowSec - h.releaseStartSeconds <= RELEASE_BLEND_SEC + 0.05;
    }

    static void clearHistory() {
        HISTORY.clear();
    }

    /** @return true if a JSON clip (or its smooth release tail) drove the pose. */
    static boolean apply(Pose basePose, LivingEntity player, float partialTick) {
        UUID uuid = player.getUUID();
        double nowSec = (player.level().getGameTime() + Mth.clamp(partialTick, 0.0F, 1.0F)) * 0.05;
        ClientSwordSkillManager.ClientSkillState state = ClientSwordSkillManager.getActiveState(uuid);

        if (state == null || state.definition == null) {
            if (applyCutscenePreviewPose(basePose, player, partialTick, nowSec)) {
                return true;
            }
            return applyReleaseTail(basePose, uuid, nowSec);
        }

        SaoSwordSkillAnimations.Clip clip = SaoSwordSkillAnimations.get(state.definition.id());
        if (clip == null || clip.animation() == null) {
            HISTORY.remove(uuid);
            return false;
        }

        try {
            StaticAnimation animation = clip.animation().get();
            if (animation == null) return false;

            float elapsed = state.getRealtimeElapsedSeconds(partialTick);
            float total = animation.getTotalTime();
            if (total <= 0.0F) return false;

            float preSec = Math.max(0.05F, state.definition.preMotionTicks() / 20.0F);
            float actSec = Math.max(0.05F, state.definition.activeMotionTicks() / 20.0F);
            float postSec = Math.max(0.05F, state.definition.postMotionTicks() / 20.0F);
            float skillTotalSec = preSec + actSec + postSec;
            float sampleTime;
            float effectiveHoldEnd;
            if (clip.isPhaseSynced()) {
                sampleTime = computePhaseSyncedSampleTime(elapsed, preSec, actSec, postSec,
                        clip.activeStartSec(), clip.activeEndSec(), total);
                effectiveHoldEnd = Math.max(preSec + actSec * 0.85F, skillTotalSec - clip.fade());
            } else if (clip.fitToSkillDuration()) {
                sampleTime = Mth.clamp((elapsed / skillTotalSec) * total, 0.0F, total);
                effectiveHoldEnd = Math.max(0.08F, skillTotalSec - clip.fade() * 0.65F);
            } else {
                sampleTime = Mth.clamp(elapsed, 0.0F, total);
                effectiveHoldEnd = clip.holdEnd();
            }

            Pose clipPose = animation.getRawPose(sampleTime);
            if (clipPose == null || clipPose.getJointTransformData().isEmpty()) return false;
            if (player.getMainArm() == HumanoidArm.LEFT) {
                clipPose = mirrorPoseForLeftHand(clipPose);
            }

            ClipHistory h = HISTORY.computeIfAbsent(uuid, ignored -> new ClipHistory());
            String skillId = state.definition.id();
            boolean newCast = h.clipStartSeconds < 0.0
                    || !skillId.equals(h.activeSkillId)
                    || state.castSequence != h.activeCastSequence
                    || nowSec < h.clipStartSeconds - 0.05;
            boolean skillSwitched = h.hadActiveClip
                    && (!skillId.equals(h.activeSkillId) || state.castSequence != h.activeCastSequence)
                    && (nowSec - h.lastEvalSeconds) <= 0.35;
            if (skillSwitched && !h.lastOutputPose.getJointTransformData().isEmpty()) {
                h.connectFromPose = copyPose(h.lastOutputPose);
            } else if (newCast) {
                h.connectFromPose = null;
            }
            if (newCast) {
                h.activeSkillId = skillId;
                h.activeCastSequence = state.castSequence;
                h.clipStartSeconds = nowSec;
                h.switchSkippedCast = state.switchSkippedCast || state.isSwitchSkippedPreMotion();
            } else if (state.switchSkippedCast || state.isSwitchSkippedPreMotion()) {
                h.switchSkippedCast = true;
            }
            h.releaseStartSeconds = -1.0;
            h.releaseFromPose = null;

            float rampElapsed = h.switchSkippedCast
                    ? (float) Math.max(0.0, nowSec - h.clipStartSeconds)
                    : elapsed;
            float upperRamp = h.switchSkippedCast
                    ? Math.max(clip.rampIn(), SWITCH_SKIP_BLEND_SEC)
                    : clip.rampIn();
            float upperW = weightWithBlendClock(rampElapsed, elapsed, upperRamp, effectiveHoldEnd, clip.fade());
            float lowerRamp = Math.max(upperRamp, LOWER_BODY_MIN_RAMP_IN_SEC);
            float lowerW = weightWithBlendClock(rampElapsed, elapsed, lowerRamp, effectiveHoldEnd, clip.fade());

            if (upperW <= 0.0001F && lowerW <= 0.0001F) {
                if (elapsed > effectiveHoldEnd) {
                    h.hadActiveClip = false;
                }
                return true;
            }

            float connectAlpha = (h.connectFromPose != null && rampElapsed < SKILL_CONNECT_BLEND_SEC)
                    ? quinticStep(rampElapsed / SKILL_CONNECT_BLEND_SEC)
                    : 1.0F;

            Pose outSnapshot = new Pose();
            for (Map.Entry<String, JointTransform> entry : clipPose.getJointTransformData().entrySet()) {
                String joint = entry.getKey();
                JointTransform target = entry.getValue();

                // Smoothly bridge from previous skill pose during Skill Connect window
                if (connectAlpha < 0.9999F && h.connectFromPose != null && h.connectFromPose.hasTransform(joint)) {
                    target = interpolateShortestArc(h.connectFromPose.get(joint), target, connectAlpha);
                }

                float w = LOWER_BODY_JOINTS.contains(joint) ? lowerW : upperW;
                JointTransform blended;
                if ("Root".equals(joint) && basePose.hasTransform(joint)) {
                    // Blend Root translation with cushioned lowerW and clamp horizontal drift so StaticAnimation clips
                    // never push the rendered mesh away from the real entity/camera and rubber-band back on fade-out.
                    JointTransform baseRoot = basePose.get(joint);
                    JointTransform effectiveTarget = target;
                    if (clip.isPhaseSynced() && state.definition.trajectory().spinYawPerTick() != 0.0F) {
                        // Engine already drives model yaw spin (e.g. cyclone 1080 deg): strip Root yaw twist to prevent double-spin.
                        effectiveTarget = stripLocalYawTwist(target);
                    }
                    JointTransform rotBlend = interpolateShortestArc(baseRoot, effectiveTarget, 0.5F * (upperW + lowerW));
                    Vec3f targetTr = effectiveTarget.translation();
                    Vec3f clampedTargetTr = new Vec3f(
                            Mth.clamp(targetTr.x, -0.35F, 0.35F),
                            targetTr.y,
                            Mth.clamp(targetTr.z, -0.35F, 0.35F)
                    );
                    Vec3f tr = lerpVec(baseRoot.translation(), clampedTargetTr, lowerW);
                    blended = new JointTransform(tr, rotBlend.rotation(), rotBlend.scale());
                } else if (w >= 0.9999F || !basePose.hasTransform(joint)) {
                    blended = target.copy();
                } else {
                    blended = interpolateShortestArc(basePose.get(joint), target, w);
                }

                basePose.putJointData(joint, blended);
                outSnapshot.putJointData(joint, blended.copy());
            }

            if (nowSec >= h.lastEvalSeconds) {
                h.lastOutputPose = outSnapshot;
                h.lastEvalSeconds = nowSec;
                h.hadActiveClip = true;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean applyCutscenePreviewPose(
            Pose basePose, LivingEntity player, float partialTick, double nowSec
    ) {
        if (!ClientCinematicManager.isActive()) return false;
        ClientCinematicManager.ActiveScene scene = ClientCinematicManager.getActiveScene();
        if (scene == null
                || scene.type != SceneType.SWORD_SKILL_ULTIMATE
                || scene.floorNumber != 1
                || scene.targetEntityId != player.getId()) {
            return false;
        }
        SaoSwordSkillAnimations.Clip clip = SaoSwordSkillAnimations.get(scene.bossKey);
        if (clip == null || clip.animation() == null) return false;
        try {
            StaticAnimation animation = clip.animation().get();
            if (animation == null) return false;
            float total = animation.getTotalTime();
            if (total <= 0.0F) return false;

            float elapsed = scene.elapsed(partialTick) / 20.0F;
            float sampleTime = Mth.clamp(elapsed, 0.0F, total);
            Pose clipPose = animation.getRawPose(sampleTime);
            if (clipPose == null || clipPose.getJointTransformData().isEmpty()) return false;
            if (player.getMainArm() == HumanoidArm.LEFT) {
                clipPose = mirrorPoseForLeftHand(clipPose);
            }

            float holdEnd = Math.min(clip.holdEnd(), Math.max(0.10F, total - clip.fade()));
            float upperW = weight(elapsed, clip.rampIn(), holdEnd, clip.fade());
            float lowerW = weight(elapsed, Math.max(clip.rampIn(), LOWER_BODY_MIN_RAMP_IN_SEC), holdEnd, clip.fade());
            if (upperW <= 0.0001F && lowerW <= 0.0001F) {
                return false;
            }

            Pose outSnapshot = new Pose();
            for (Map.Entry<String, JointTransform> entry : clipPose.getJointTransformData().entrySet()) {
                String joint = entry.getKey();
                JointTransform target = entry.getValue();
                float w = LOWER_BODY_JOINTS.contains(joint) ? lowerW : upperW;
                JointTransform blended;
                if ("Root".equals(joint) && basePose.hasTransform(joint)) {
                    JointTransform baseRoot = basePose.get(joint);
                    JointTransform rotBlend = interpolateShortestArc(baseRoot, target, 0.5F * (upperW + lowerW));
                    Vec3f targetTr = target.translation();
                    Vec3f clampedTr = new Vec3f(
                            Mth.clamp(targetTr.x, -0.35F, 0.35F),
                            targetTr.y,
                            Mth.clamp(targetTr.z, -0.35F, 0.35F)
                    );
                    blended = new JointTransform(lerpVec(baseRoot.translation(), clampedTr, lowerW), rotBlend.rotation(), rotBlend.scale());
                } else if (w >= 0.9999F || !basePose.hasTransform(joint)) {
                    blended = target.copy();
                } else {
                    blended = interpolateShortestArc(basePose.get(joint), target, w);
                }
                basePose.putJointData(joint, blended);
                outSnapshot.putJointData(joint, blended.copy());
            }

            ClipHistory h = HISTORY.computeIfAbsent(player.getUUID(), ignored -> new ClipHistory());
            h.activeSkillId = scene.bossKey;
            h.releaseStartSeconds = -1.0;
            h.releaseFromPose = null;
            h.lastOutputPose = outSnapshot;
            h.lastEvalSeconds = nowSec;
            h.hadActiveClip = true;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean applyReleaseTail(Pose basePose, UUID uuid, double nowSec) {
        ClipHistory h = HISTORY.get(uuid);
        if (h == null || !h.hadActiveClip || h.lastOutputPose.getJointTransformData().isEmpty()) {
            HISTORY.remove(uuid);
            return false;
        }
        if (nowSec - h.lastEvalSeconds > RELEASE_BLEND_SEC + 0.25 || nowSec < h.lastEvalSeconds - 0.05) {
            HISTORY.remove(uuid);
            return false;
        }
        if (h.releaseStartSeconds < 0.0) {
            h.releaseStartSeconds = h.lastEvalSeconds;
            h.releaseFromPose = copyPose(h.lastOutputPose);
        }
        float elapsedRelease = (float) Math.max(0.0, nowSec - h.releaseStartSeconds);
        if (elapsedRelease >= RELEASE_BLEND_SEC) {
            HISTORY.remove(uuid);
            return false;
        }
        float w = 1.0F - quinticStep(elapsedRelease / RELEASE_BLEND_SEC);
        if (w <= 0.0001F) {
            HISTORY.remove(uuid);
            return false;
        }
        for (Map.Entry<String, JointTransform> entry : h.releaseFromPose.getJointTransformData().entrySet()) {
            String joint = entry.getKey();
            JointTransform from = entry.getValue();
            if (basePose.hasTransform(joint)) {
                basePose.putJointData(joint, interpolateShortestArc(basePose.get(joint), from, w));
            } else {
                basePose.putJointData(joint, from.copy());
            }
        }
        return true;
    }

    /** Maps symmetric Epic Fight biped limb joints (_R <-> _L) for left-handed mirroring. */
    static String mirrorJointName(String joint) {
        String mapped = MIRROR_JOINT_MAP.get(joint);
        if (mapped != null) return mapped;
        if (joint.endsWith("_R")) return joint.substring(0, joint.length() - 2) + "_L";
        if (joint.endsWith("_L")) return joint.substring(0, joint.length() - 2) + "_R";
        return joint;
    }

    /**
     * Reflects a bind-local JointTransform across the YZ plane (X -> -X).
     * On Epic Fight's HumanoidArmature, every joint satisfies B_world(j')^T * diag(-1,1,1) * B_world(j) == diag(-1,1,1),
     * so translation negates X and rotation pseudovector negates Y & Z.
     */
    static JointTransform mirrorJointTransform(JointTransform src) {
        Vec3f tr = src.translation();
        Quaternionf q = src.rotation();
        Vec3f sc = src.scale();
        return new JointTransform(
                new Vec3f(-tr.x, tr.y, tr.z),
                new Quaternionf(q.x, -q.y, -q.z, q.w),
                new Vec3f(sc.x, sc.y, sc.z)
        );
    }

    public static Pose mirrorPoseForLeftHand(Pose src) {
        Pose mirrored = new Pose();
        for (Map.Entry<String, JointTransform> entry : src.getJointTransformData().entrySet()) {
            mirrored.putJointData(mirrorJointName(entry.getKey()), mirrorJointTransform(entry.getValue()));
        }
        return mirrored;
    }

    static float weight(float elapsed, float rampIn, float holdEnd, float fade) {
        return weightWithBlendClock(elapsed, elapsed, rampIn, holdEnd, fade);
    }

    /**
     * Computes the C2 quintic blend envelope with separate ramp-in and fade-out clocks,
     * allowing Switch-Skip casts that jump into late pre-motion to ramp smoothly from 0 -> 1.
     */
    static float weightWithBlendClock(float rampElapsed, float fadeElapsed, float rampIn, float holdEnd, float fade) {
        float inW = rampElapsed < rampIn ? quinticStep(rampElapsed / Math.max(1.0E-4F, rampIn)) : 1.0F;
        float outW = fadeElapsed <= holdEnd ? 1.0F : 1.0F - quinticStep((fadeElapsed - holdEnd) / Math.max(1.0E-4F, fade));
        return Math.min(inW, outW);
    }

    /**
     * Exact 3-Phase Piecewise mapping aligning any skill or alias's PRE / ACTIVE / POST durations
     * directly onto the retargeted Nightfall clip's [0..activeStart], [activeStart..activeEnd], [activeEnd..total].
     */
    static float computePhaseSyncedSampleTime(
            float elapsedSec,
            float preSec,
            float actSec,
            float postSec,
            float clipActiveStart,
            float clipActiveEnd,
            float clipTotal
    ) {
        if (clipTotal <= 1.0E-4F) return 0.0F;
        float ca0 = Mth.clamp(clipActiveStart, 0.0F, clipTotal);
        float ca1 = Mth.clamp(clipActiveEnd, ca0, clipTotal);
        if (elapsedSec <= preSec) {
            float u = Mth.clamp(elapsedSec / Math.max(1.0E-4F, preSec), 0.0F, 1.0F);
            return u * ca0;
        }
        float actEnd = preSec + actSec;
        if (elapsedSec <= actEnd) {
            float u = Mth.clamp((elapsedSec - preSec) / Math.max(1.0E-4F, actSec), 0.0F, 1.0F);
            return Mth.lerp(u, ca0, ca1);
        }
        float u = Mth.clamp((elapsedSec - actEnd) / Math.max(1.0E-4F, postSec), 0.0F, 1.0F);
        return Mth.lerp(u, ca1, clipTotal);
    }

    /** Swing-twist decomposition removing vertical Y-axis yaw rotation while preserving pitch & roll tilt. */
    static JointTransform stripLocalYawTwist(JointTransform src) {
        Quaternionf q = new Quaternionf(src.rotation());
        if (q.lengthSquared() < 1.0E-6F) {
            return src;
        }
        q.normalize();
        Quaternionf twistY = new Quaternionf(0.0F, q.y, 0.0F, q.w);
        if (twistY.lengthSquared() < 1.0E-6F) {
            return src;
        }
        twistY.normalize();
        // Root stores q = twistY * swing (world-vertical Y yaw applied outside body-forward pitch/roll tilt).
        // Left-multiply by twistY^-1 so removing yaw preserves forward lean instead of rotating pitch into roll.
        Quaternionf swing = new Quaternionf(twistY).conjugate().mul(q).normalize();
        return new JointTransform(src.translation().copy(), swing, src.scale().copy());
    }

    static float quinticStep(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c * c * c * (c * (c * 6.0F - 15.0F) + 10.0F);
    }

    /** Shortest-hemisphere SLERP + linear translation/scale interpolation (prevents 360-deg antipodal flips). */
    static JointTransform interpolateShortestArc(JointTransform a, JointTransform b, float t) {
        float alpha = Mth.clamp(t, 0.0F, 1.0F);
        Vec3f tr = lerpVec(a.translation(), b.translation(), alpha);
        Vec3f sc = lerpVec(a.scale(), b.scale(), alpha);

        Quaternionf qa = new Quaternionf(a.rotation());
        Quaternionf qb = new Quaternionf(b.rotation());
        if (qa.lengthSquared() < 1.0E-6F) qa.identity(); else qa.normalize();
        if (qb.lengthSquared() < 1.0E-6F) qb.identity(); else qb.normalize();
        if (qa.dot(qb) < 0.0F) {
            qb.set(-qb.x, -qb.y, -qb.z, -qb.w);
        }
        Quaternionf qOut = qa.slerp(qb, alpha).normalize();
        return new JointTransform(tr, qOut, sc);
    }

    private static Vec3f lerpVec(Vec3f a, Vec3f b, float t) {
        return new Vec3f(
                Mth.lerp(t, a.x, b.x),
                Mth.lerp(t, a.y, b.y),
                Mth.lerp(t, a.z, b.z)
        );
    }

    private static Pose copyPose(Pose src) {
        Pose copy = new Pose();
        for (Map.Entry<String, JointTransform> e : src.getJointTransformData().entrySet()) {
            copy.putJointData(e.getKey(), e.getValue().copy());
        }
        return copy;
    }
}
