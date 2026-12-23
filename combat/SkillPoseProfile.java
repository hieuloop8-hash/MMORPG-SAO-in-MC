package com.saofulldive.client.combat;

import net.minecraft.world.entity.LivingEntity;
import com.saofulldive.common.combat.skill.SkillPhase;
import com.saofulldive.common.item.weapon.base.SAOSwordItem;
import com.saofulldive.common.item.weapon.base.SAOWeaponType;
import com.saofulldive.common.combat.skill.SwordSkillDefinition;
import net.minecraft.world.entity.HumanoidArm;
import java.util.LinkedHashMap;
import java.util.Map;
import com.saofulldive.common.combat.skill.SkillPoseType;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.model.Armature;
import yesman.epicfight.model.armature.HumanoidArmature;

/**
 * Procedural 3-Phase Skeletal Posing Engine exclusively driving Epic Fight's HumanoidArmature.
 */
public final class SkillPoseProfile {

    private SkillPoseProfile() {}

    private record CurveKey(SwordSkillDefinition definition, SAOWeaponType type) {}
    private static final Map<CurveKey, SkillPoseFrame[]> CURVES = new LinkedHashMap<>(32, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<CurveKey, SkillPoseFrame[]> eldest) {
            return size() > 64;
        }
    };

    static final class FrameTargets {
        float bodyPosY;
        float bodyPosZ;
        float rootRotY;
        float torsoRotX, torsoRotY, torsoRotZ;
        float chestRotX, chestRotY, chestRotZ;
        float rShoulderRotX, rShoulderRotY, rShoulderRotZ;
        boolean hasExplicitChestAndShoulder;
        boolean hasExplicitHorizontalSwing;
        boolean hasExplicitDualArmSwing;
        boolean suppressSupportGrip;
        float headRotX, headRotY;
        float rArmRotX, rArmRotY, rArmRotZ;
        float lArmRotX, lArmRotY, lArmRotZ;
        float rLegRotX, rLegRotY, rLegRotZ;
        float lLegRotX, lLegRotY, lLegRotZ;
        float rItemRotX, rItemRotY, rItemRotZ;
        float lItemRotX, lItemRotY, lItemRotZ;
        float rightElbowOverride = -1.0F;
        float leftElbowOverride = -1.0F;
        float rightKneeOverride = -1.0F;
        float leftKneeOverride = -1.0F;
    }

    /** These profiles share the renderer's tick clock; no additional phase cross-fade is permitted. */
    static boolean usesSynchronizedOneHandedPose(String skillId) {
        if (skillId == null) return false;
        if (WeaponFamilyPoseProfiles.isHandled(skillId)) return true;
        return switch (skillId) {
            case "slant", "vertical_arc", "horizontal_arc", "savage_fulcrum", "horizontal_square",
                    "vertical_square", "sonic_leap", "vorpal_strike", "rage_spike", "deadly_sins",
                    "snake_bite", "sharp_nail", "howling_octave", "meteor_break", "nova_ascension",
                    "heaven_piercing_enhance", "twin_winged_blades", "starburst_stream", "the_eclipse",
                    "double_circular", "mothers_rosario" -> true;
            default -> false;
        };
    }

    private static float radians(float degrees) {
        return degrees * Mth.DEG_TO_RAD;
    }

    private static float lerpDeg(float startDeg, float endDeg, float t) {
        return Mth.lerp(t, startDeg, endDeg) * Mth.DEG_TO_RAD;
    }

    private static float easeInOutQuad(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c < 0.5F ? 2.0F * c * c : 1.0F - (float) Math.pow(-2.0F * c + 2.0F, 2.0D) / 2.0F;
    }

    /** Degrees describe the authored joints; positive elbow bend becomes ForeArm_R negative pitch. */
    private static FrameTargets swordPose(float torsoPitch, float torsoYaw, float armPitch, float armYaw,
                                          float armRoll, float elbow, float toolPitch, float toolRoll, float bodyY) {
        FrameTargets t = new FrameTargets();
        t.bodyPosY = bodyY;
        t.torsoRotX = radians(torsoPitch);
        t.torsoRotY = radians(torsoYaw);
        t.headRotY = -t.torsoRotY * 0.5F;
        t.rArmRotX = radians(armPitch);
        t.rArmRotY = radians(armYaw);
        t.rArmRotZ = radians(armRoll);
        t.rightElbowOverride = radians(elbow);
        t.rItemRotX = radians(toolPitch);
        t.rItemRotZ = radians(toolRoll);
        t.lArmRotX = radians(-35.0F);
        t.lArmRotY = radians(-25.0F);
        t.lArmRotZ = radians(-20.0F);
        t.leftElbowOverride = radians(20.0F);
        t.rLegRotX = radians(-20.0F);
        t.lLegRotX = radians(15.0F);
        return t;
    }

    private static FrameTargets horizontalSquarePose(float torsoPitch, float torsoYaw, float armPitch, float armYaw,
                                                     float elbow, float toolPitch, float toolRoll, float bodyY) {
        FrameTargets t = swordPose(torsoPitch, torsoYaw, armPitch, armYaw, 0.0F, elbow, toolPitch, toolRoll, bodyY);
        t.lArmRotX = radians(35.0F);
        t.lArmRotY = radians(-30.0F);
        t.lArmRotZ = 0.0F;
        return t;
    }

    /**
     * Full 14-Joint 3-Phase Animation Table for Slant (total 0.58s):
     * - Phase 1 (0.00s -> 0.14s): Pre-motion Upper-Right chamber (1h-2h)
     * - Phase 2 (0.14s -> 0.36s): Active diagonal cleave Top-Right [1h] -> Lower-Left [7h]
     * - Phase 3 (0.36s -> 0.58s): Post-motion Hold (0.36s -> 0.50s) & smooth recovery to (0, 0, 0) (0.50s -> 0.58s)
     */
    static FrameTargets slantFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets t = new FrameTargets();
        t.hasExplicitChestAndShoulder = true;
        t.rShoulderRotX = 0.0F;
        t.rShoulderRotY = 0.0F;
        t.rShoulderRotZ = 0.0F;
        t.rItemRotY = 0.0F;
        t.rItemRotZ = 0.0F;

        if (elapsedSec <= 0.14F) {
            float prep = smoothStep(Mth.clamp(elapsedSec / 0.14F, 0.0F, 1.0F));
            t.bodyPosY = Mth.lerp(prep, 0.0F, -0.08F * 16.0F);
            t.bodyPosZ = 0.0F;
            t.lLegRotX = lerpDeg(0.0F, -20.0F, prep);
            t.lLegRotY = radians(-10.0F);
            t.lLegRotZ = 0.0F;
            t.leftKneeOverride = lerpDeg(0.0F, 24.0F, prep);
            t.rLegRotX = lerpDeg(0.0F, 16.0F, prep);
            t.rLegRotY = radians(12.0F);
            t.rLegRotZ = 0.0F;
            t.rightKneeOverride = lerpDeg(0.0F, 15.0F, prep);
            t.torsoRotX = lerpDeg(0.0F, -6.0F, prep);
            t.torsoRotY = lerpDeg(0.0F, 24.0F, prep);
            t.torsoRotZ = 0.0F;
            t.chestRotX = lerpDeg(0.0F, -8.0F, prep);
            t.chestRotY = lerpDeg(0.0F, 28.0F, prep);
            t.chestRotZ = lerpDeg(0.0F, -6.0F, prep);
            t.headRotX = lerpDeg(0.0F, 5.0F, prep);
            t.headRotY = lerpDeg(0.0F, -22.0F, prep);
            t.rArmRotX = lerpDeg(-45.0F, -140.0F, prep);
            t.rArmRotY = lerpDeg(0.0F, 38.0F, prep);
            t.rArmRotZ = lerpDeg(0.0F, -42.0F, prep);
            t.rightElbowOverride = radians(18.0F);
            t.rItemRotX = lerpDeg(25.0F, 8.0F, prep);
            t.lArmRotX = lerpDeg(0.0F, -22.0F, prep);
            t.lArmRotY = lerpDeg(0.0F, -32.0F, prep);
            t.lArmRotZ = radians(-18.0F);
            t.leftElbowOverride = radians(20.0F);
            return t;
        }

        float s = Mth.clamp((elapsedSec - 0.14F) / 0.22F, 0.0F, 1.0F);
        float easeS = (elapsedSec >= 0.36F)
                ? 1.0F
                : (1.0F - (1.0F - s) * (1.0F - s) * (1.0F - s));
        t.bodyPosY = Mth.lerp(easeS, -0.08F * 16.0F, -0.16F * 16.0F);
        t.bodyPosZ = Mth.lerp(easeS, 0.0F, -0.10F * 16.0F);
        t.lLegRotX = lerpDeg(-20.0F, -30.0F, easeS);
        t.lLegRotY = radians(-10.0F);
        t.lLegRotZ = 0.0F;
        t.leftKneeOverride = lerpDeg(24.0F, 34.0F, easeS);
        t.rLegRotX = lerpDeg(16.0F, 26.0F, easeS);
        t.rLegRotY = radians(12.0F);
        t.rLegRotZ = 0.0F;
        t.rightKneeOverride = lerpDeg(15.0F, 18.0F, easeS);
        t.torsoRotX = lerpDeg(-6.0F, 12.0F, easeS);
        t.torsoRotY = lerpDeg(24.0F, -26.0F, easeS);
        t.torsoRotZ = 0.0F;
        t.chestRotX = lerpDeg(-8.0F, 15.0F, easeS);
        t.chestRotY = lerpDeg(28.0F, -32.0F, easeS);
        t.chestRotZ = lerpDeg(-6.0F, 8.0F, easeS);
        t.headRotX = lerpDeg(5.0F, -8.0F, easeS);
        t.headRotY = lerpDeg(-22.0F, 24.0F, easeS);
        t.rArmRotX = lerpDeg(-140.0F, -20.0F, easeS);
        t.rArmRotY = lerpDeg(38.0F, -48.0F, easeS);
        t.rArmRotZ = lerpDeg(-42.0F, -45.0F, easeS);
        t.rightElbowOverride = lerpDeg(18.0F, 15.0F, easeS);
        t.rItemRotX = (easeS < 0.5F)
                ? lerpDeg(8.0F, 58.0F, easeS * 2.0F)
                : lerpDeg(58.0F, 30.0F, (easeS - 0.5F) * 2.0F);
        t.lArmRotX = lerpDeg(-22.0F, 20.0F, easeS);
        t.lArmRotY = lerpDeg(-32.0F, -48.0F, easeS);
        t.lArmRotZ = lerpDeg(-18.0F, -22.0F, easeS);
        t.leftElbowOverride = radians(20.0F);
        return t;
    }

    private static FrameTargets slantFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) {
            return slantFullBodyTargetsBySeconds(clamped * 0.14F);
        }
        if (phase == SkillPhase.ACTIVE_MOTION) {
            return slantFullBodyTargetsBySeconds(0.14F + clamped * 0.22F);
        }
        return slantFullBodyTargetsBySeconds(0.36F + clamped * 0.22F);
    }

    /**
     * Full 14-Joint 4-Phase Animation Table for Vertical Arc (total 0.76s):
     * - Phase 1 (0.00s -> 0.14s): Pre-motion Top-Right chamber & knee crouch
     * - Phase 2 (0.14s -> 0.36s): Active Hit 1 downward cleave from Top-Right to Ground V-Bottom
     * - Phase 3 (0.36s -> 0.58s): Active Hit 2 wrist flip & rising uppercut from Ground V-Bottom to Top-Left (-132 deg)
     * - Phase 4 (0.58s -> 0.76s): Post-motion Hold (0.58s -> 0.70s) & smooth recovery to (0, 0, 0) (0.70s -> 0.76s)
     */
    static FrameTargets verticalArcFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets t = new FrameTargets();
        t.hasExplicitChestAndShoulder = true;
        t.rShoulderRotX = 0.0F;
        t.rShoulderRotY = 0.0F;
        t.rShoulderRotZ = 0.0F;
        t.rItemRotY = 0.0F;
        t.rItemRotZ = 0.0F;

        if (elapsedSec <= 0.14F) {
            float p = Mth.clamp(elapsedSec / 0.14F, 0.0F, 1.0F);
            float u = smoothStep(p);
            t.bodyPosY = Mth.lerp(u, 0.0F, -0.08F * 16.0F);
            t.bodyPosZ = 0.0F;
            t.lLegRotX = lerpDeg(0.0F, -18.0F, u);
            t.lLegRotY = lerpDeg(0.0F, -10.0F, u);
            t.lLegRotZ = 0.0F;
            t.leftKneeOverride = lerpDeg(0.0F, 22.0F, u);
            t.rLegRotX = lerpDeg(0.0F, 15.0F, u);
            t.rLegRotY = lerpDeg(0.0F, 12.0F, u);
            t.rLegRotZ = 0.0F;
            t.rightKneeOverride = lerpDeg(0.0F, 15.0F, u);
            t.torsoRotX = lerpDeg(0.0F, -8.0F, u);
            t.torsoRotY = lerpDeg(0.0F, 24.0F, u);
            t.torsoRotZ = 0.0F;
            t.chestRotX = lerpDeg(0.0F, -10.0F, u);
            t.chestRotY = lerpDeg(0.0F, 26.0F, u);
            t.chestRotZ = lerpDeg(0.0F, -6.0F, u);
            t.headRotX = lerpDeg(0.0F, 6.0F, u);
            t.headRotY = lerpDeg(0.0F, -20.0F, u);
            t.rArmRotX = lerpDeg(-45.0F, -140.0F, u);
            t.rArmRotY = lerpDeg(0.0F, 30.0F, u);
            t.rArmRotZ = lerpDeg(0.0F, -24.0F, u);
            t.rightElbowOverride = radians(18.0F);
            t.rItemRotX = lerpDeg(25.0F, 10.0F, u);
            t.lArmRotX = lerpDeg(0.0F, -25.0F, u);
            t.lArmRotY = lerpDeg(0.0F, -35.0F, u);
            t.lArmRotZ = lerpDeg(0.0F, -18.0F, u);
            t.leftElbowOverride = radians(22.0F);
            return t;
        }

        if (elapsedSec <= 0.36F) {
            float s1 = Mth.clamp((elapsedSec - 0.14F) / 0.22F, 0.0F, 1.0F);
            float easeS1 = 1.0F - (1.0F - s1) * (1.0F - s1) * (1.0F - s1);
            t.bodyPosY = Mth.lerp(easeS1, -0.08F * 16.0F, -0.18F * 16.0F);
            t.bodyPosZ = Mth.lerp(easeS1, 0.0F, -0.12F * 16.0F);
            t.lLegRotX = lerpDeg(-18.0F, -32.0F, easeS1);
            t.lLegRotY = radians(-10.0F);
            t.lLegRotZ = 0.0F;
            t.leftKneeOverride = lerpDeg(22.0F, 36.0F, easeS1);
            t.rLegRotX = lerpDeg(15.0F, 28.0F, easeS1);
            t.rLegRotY = radians(12.0F);
            t.rLegRotZ = 0.0F;
            t.rightKneeOverride = lerpDeg(15.0F, 18.0F, easeS1);
            t.torsoRotX = lerpDeg(-8.0F, 16.0F, easeS1);
            t.torsoRotY = lerpDeg(24.0F, -6.0F, easeS1);
            t.torsoRotZ = 0.0F;
            t.chestRotX = lerpDeg(-10.0F, 18.0F, easeS1);
            t.chestRotY = lerpDeg(26.0F, -8.0F, easeS1);
            t.chestRotZ = lerpDeg(-6.0F, 4.0F, easeS1);
            t.headRotX = lerpDeg(6.0F, -12.0F, easeS1);
            t.headRotY = lerpDeg(-20.0F, 8.0F, easeS1);
            t.rArmRotX = lerpDeg(-140.0F, -18.0F, easeS1);
            t.rArmRotY = lerpDeg(30.0F, -4.0F, easeS1);
            t.rArmRotZ = lerpDeg(-24.0F, -16.0F, easeS1);
            t.rightElbowOverride = lerpDeg(18.0F, 15.0F, easeS1);
            t.rItemRotX = (easeS1 < 0.5F)
                    ? lerpDeg(10.0F, 58.0F, easeS1 * 2.0F)
                    : lerpDeg(58.0F, 32.0F, (easeS1 - 0.5F) * 2.0F);
            t.lArmRotX = lerpDeg(-25.0F, 25.0F, easeS1);
            t.lArmRotY = lerpDeg(-35.0F, -45.0F, easeS1);
            t.lArmRotZ = lerpDeg(-18.0F, -20.0F, easeS1);
            t.leftElbowOverride = radians(22.0F);
            return t;
        }

        float s2 = Mth.clamp((elapsedSec - 0.36F) / 0.22F, 0.0F, 1.0F);
        float easeS2 = (elapsedSec >= 0.58F)
                ? 1.0F
                : (1.0F - (1.0F - s2) * (1.0F - s2) * (1.0F - s2));
        float flipRollDeg = (s2 < 0.12F)
                ? Mth.lerp(smoothStep(s2 / 0.12F), -16.0F, 22.0F)
                : Mth.lerp(easeS2, 22.0F, 26.0F);
        t.bodyPosY = Mth.lerp(easeS2, -0.18F * 16.0F, -0.04F * 16.0F);
        t.bodyPosZ = Mth.lerp(easeS2, -0.12F * 16.0F, -0.05F * 16.0F);
        t.lLegRotX = lerpDeg(-32.0F, -14.0F, easeS2);
        t.lLegRotY = radians(-10.0F);
        t.lLegRotZ = 0.0F;
        t.leftKneeOverride = lerpDeg(36.0F, 16.0F, easeS2);
        t.rLegRotX = lerpDeg(28.0F, 12.0F, easeS2);
        t.rLegRotY = radians(12.0F);
        t.rLegRotZ = 0.0F;
        t.rightKneeOverride = lerpDeg(18.0F, 12.0F, easeS2);
        t.torsoRotX = lerpDeg(16.0F, -6.0F, easeS2);
        t.torsoRotY = lerpDeg(-6.0F, -26.0F, easeS2);
        t.torsoRotZ = 0.0F;
        t.chestRotX = lerpDeg(18.0F, -8.0F, easeS2);
        t.chestRotY = lerpDeg(-8.0F, -30.0F, easeS2);
        t.chestRotZ = lerpDeg(4.0F, 8.0F, easeS2);
        t.headRotX = lerpDeg(-12.0F, 4.0F, easeS2);
        t.headRotY = lerpDeg(8.0F, 22.0F, easeS2);
        t.rArmRotX = lerpDeg(-18.0F, -130.0F, easeS2);
        t.rArmRotY = lerpDeg(-4.0F, -36.0F, easeS2);
        t.rArmRotZ = radians(flipRollDeg);
        t.rightElbowOverride = lerpDeg(15.0F, 14.0F, easeS2);
        t.rItemRotX = (easeS2 < 0.5F)
                ? lerpDeg(32.0F, 58.0F, easeS2 * 2.0F)
                : lerpDeg(58.0F, 15.0F, (easeS2 - 0.5F) * 2.0F);
        t.lArmRotX = lerpDeg(25.0F, -15.0F, easeS2);
        t.lArmRotY = lerpDeg(-45.0F, -55.0F, easeS2);
        t.lArmRotZ = lerpDeg(-20.0F, -22.0F, easeS2);
        t.leftElbowOverride = radians(22.0F);
        return t;
    }

    private static FrameTargets verticalArcFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) {
            return verticalArcFullBodyTargetsBySeconds(clamped * 0.14F);
        }
        if (phase == SkillPhase.ACTIVE_MOTION) {
            float tick = clamped * 13.0F;
            float elapsedSec = (tick <= 6.0F)
                    ? (0.14F + (tick / 6.0F) * 0.22F)
                    : (0.36F + ((tick - 6.0F) / 7.0F) * 0.22F);
            return verticalArcFullBodyTargetsBySeconds(elapsedSec);
        }
        return verticalArcFullBodyTargetsBySeconds(0.58F + clamped * 0.18F);
    }

    /**
     * Full 14-Joint 4-Phase Animation Table for Horizontal Arc (total 0.76s):
     * Keeps the sword blade 180 deg parallel to the ground across BOTH swings:
     * - Phase 1 (0.00s -> 0.14s): Pre-motion step & open sword horizontally to Right (+55 deg)
     * - Phase 2 (0.14s -> 0.36s): Active Hit 1 upper-chest horizontal sweep Right (+55) -> Left (-58)
     * - Phase 3 (0.36s -> 0.58s): Active Hit 2 180-deg flip (Roll +85) & horizontal return Left (-58) -> Right (+58)
     * - Phase 4 (0.58s -> 0.76s): Post-motion Hold (0.58s -> 0.70s) & smooth recovery to (0, 0, 0) (0.70s -> 0.76s)
     */
    static FrameTargets horizontalArcFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets t = new FrameTargets();
        t.hasExplicitChestAndShoulder = true;
        t.hasExplicitHorizontalSwing = true;
        t.rShoulderRotX = 0.0F;
        t.rShoulderRotY = 0.0F;
        t.rShoulderRotZ = 0.0F;
        t.rItemRotY = 0.0F;
        t.rItemRotZ = 0.0F;

        if (elapsedSec <= 0.14F) {
            float u = smoothStep(Mth.clamp(elapsedSec / 0.14F, 0.0F, 1.0F));
            t.bodyPosY = Mth.lerp(u, 0.0F, -0.10F * 16.0F);
            t.bodyPosZ = 0.0F;
            t.lLegRotX = lerpDeg(0.0F, -22.0F, u);
            t.lLegRotY = radians(-14.0F);
            t.lLegRotZ = 0.0F;
            t.leftKneeOverride = lerpDeg(0.0F, 26.0F, u);
            t.rLegRotX = lerpDeg(0.0F, 18.0F, u);
            t.rLegRotY = radians(14.0F);
            t.rLegRotZ = 0.0F;
            t.rightKneeOverride = lerpDeg(0.0F, 16.0F, u);
            t.torsoRotX = lerpDeg(0.0F, 6.0F, u);
            t.torsoRotY = lerpDeg(0.0F, 32.0F, u);
            t.torsoRotZ = 0.0F;
            t.chestRotX = lerpDeg(0.0F, 8.0F, u);
            t.chestRotY = lerpDeg(0.0F, 36.0F, u);
            t.chestRotZ = lerpDeg(0.0F, -4.0F, u);
            t.headRotX = 0.0F;
            t.headRotY = lerpDeg(0.0F, -28.0F, u);
            t.rArmRotX = lerpDeg(-40.0F, -84.0F, u);
            t.rArmRotY = lerpDeg(0.0F, 55.0F, u);
            t.rArmRotZ = lerpDeg(0.0F, -85.0F, u);
            t.rightElbowOverride = radians(12.0F);
            t.rItemRotX = lerpDeg(25.0F, 65.0F, u);
            t.lArmRotX = lerpDeg(0.0F, -25.0F, u);
            t.lArmRotY = lerpDeg(0.0F, -40.0F, u);
            t.lArmRotZ = radians(-20.0F);
            t.leftElbowOverride = radians(20.0F);
            return t;
        }

        if (elapsedSec <= 0.36F) {
            float s1 = Mth.clamp((elapsedSec - 0.14F) / 0.22F, 0.0F, 1.0F);
            float easeS1 = 1.0F - (1.0F - s1) * (1.0F - s1) * (1.0F - s1);
            t.bodyPosY = -0.10F * 16.0F;
            t.bodyPosZ = Mth.lerp(easeS1, 0.0F, -0.08F * 16.0F);
            t.lLegRotX = lerpDeg(-22.0F, -24.0F, easeS1);
            t.lLegRotY = radians(-14.0F);
            t.lLegRotZ = 0.0F;
            t.leftKneeOverride = lerpDeg(26.0F, 28.0F, easeS1);
            t.rLegRotX = lerpDeg(18.0F, 20.0F, easeS1);
            t.rLegRotY = radians(14.0F);
            t.rLegRotZ = 0.0F;
            t.rightKneeOverride = radians(16.0F);
            t.torsoRotX = lerpDeg(6.0F, 8.0F, easeS1);
            t.torsoRotY = lerpDeg(32.0F, -32.0F, easeS1);
            t.torsoRotZ = 0.0F;
            t.chestRotX = lerpDeg(8.0F, 10.0F, easeS1);
            t.chestRotY = lerpDeg(36.0F, -38.0F, easeS1);
            t.chestRotZ = lerpDeg(-4.0F, 5.0F, easeS1);
            t.headRotX = 0.0F;
            t.headRotY = lerpDeg(-28.0F, 28.0F, easeS1);
            t.rArmRotX = lerpDeg(-84.0F, -78.0F, easeS1);
            t.rArmRotY = lerpDeg(55.0F, -58.0F, easeS1);
            t.rArmRotZ = radians(-85.0F);
            t.rightElbowOverride = lerpDeg(12.0F, 8.0F, easeS1);
            t.rItemRotX = radians(65.0F);
            t.lArmRotX = lerpDeg(-25.0F, -20.0F, easeS1);
            t.lArmRotY = lerpDeg(-40.0F, -55.0F, easeS1);
            t.lArmRotZ = lerpDeg(-20.0F, -25.0F, easeS1);
            t.leftElbowOverride = radians(20.0F);
            return t;
        }

        float s2 = Mth.clamp((elapsedSec - 0.36F) / 0.22F, 0.0F, 1.0F);
        float easeS2 = (elapsedSec >= 0.58F)
                ? 1.0F
                : (1.0F - (1.0F - s2) * (1.0F - s2) * (1.0F - s2));
        float flipRollDeg = (s2 < 0.12F)
                ? Mth.lerp(smoothStep(s2 / 0.12F), -85.0F, 85.0F)
                : 85.0F;
        t.bodyPosY = Mth.lerp(easeS2, -0.10F * 16.0F, -0.16F * 16.0F);
        t.bodyPosZ = -0.08F * 16.0F;
        t.lLegRotX = lerpDeg(-24.0F, -30.0F, easeS2);
        t.lLegRotY = radians(-14.0F);
        t.lLegRotZ = 0.0F;
        t.leftKneeOverride = lerpDeg(28.0F, 34.0F, easeS2);
        t.rLegRotX = lerpDeg(20.0F, 22.0F, easeS2);
        t.rLegRotY = radians(14.0F);
        t.rLegRotZ = 0.0F;
        t.rightKneeOverride = lerpDeg(16.0F, 18.0F, easeS2);
        t.torsoRotX = lerpDeg(8.0F, 10.0F, easeS2);
        t.torsoRotY = lerpDeg(-32.0F, 34.0F, easeS2);
        t.torsoRotZ = 0.0F;
        t.chestRotX = lerpDeg(10.0F, 12.0F, easeS2);
        t.chestRotY = lerpDeg(-38.0F, 40.0F, easeS2);
        t.chestRotZ = lerpDeg(5.0F, -6.0F, easeS2);
        t.headRotX = 0.0F;
        t.headRotY = lerpDeg(28.0F, -30.0F, easeS2);
        t.rArmRotX = lerpDeg(-78.0F, -70.0F, easeS2);
        t.rArmRotY = lerpDeg(-58.0F, 58.0F, easeS2);
        t.rArmRotZ = radians(flipRollDeg);
        t.rightElbowOverride = (s2 < 0.15F)
                ? lerpDeg(8.0F, 14.0F, s2 / 0.15F)
                : lerpDeg(14.0F, 8.0F, (s2 - 0.15F) / 0.85F);
        t.rItemRotX = radians(65.0F);
        t.lArmRotX = lerpDeg(-20.0F, -30.0F, easeS2);
        t.lArmRotY = lerpDeg(-55.0F, -35.0F, easeS2);
        t.lArmRotZ = lerpDeg(-25.0F, -20.0F, easeS2);
        t.leftElbowOverride = radians(20.0F);
        return t;
    }

    private static FrameTargets horizontalArcFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) {
            return horizontalArcFullBodyTargetsBySeconds(clamped * 0.14F);
        }
        if (phase == SkillPhase.ACTIVE_MOTION) {
            float tick = clamped * 13.0F;
            float elapsedSec = (tick <= 6.0F)
                    ? (0.14F + (tick / 6.0F) * 0.22F)
                    : (0.36F + ((tick - 6.0F) / 7.0F) * 0.22F);
            return horizontalArcFullBodyTargetsBySeconds(elapsedSec);
        }
        return horizontalArcFullBodyTargetsBySeconds(0.58F + clamped * 0.18F);
    }

    static FrameTargets fullBodyPose(float rootYm, float rootZm, float torsoPitch, float torsoYaw,
                                             float chestPitch, float chestYaw, float chestRoll,
                                             float headPitch, float headYaw,
                                             float armPitch, float armYaw, float armRoll, float elbowDeg, float toolPitch,
                                             float lArmPitch, float lArmYaw, float lArmRoll, float lElbowDeg,
                                             float lLegPitch, float lLegYaw, float lKneeDeg,
                                             float rLegPitch, float rLegYaw, float rKneeDeg) {
        FrameTargets t = new FrameTargets();
        t.hasExplicitChestAndShoulder = true;
        t.hasExplicitHorizontalSwing = true;
        t.bodyPosY = rootYm * 16.0F;
        t.bodyPosZ = rootZm * 16.0F;
        t.torsoRotX = radians(torsoPitch);
        t.torsoRotY = radians(torsoYaw);
        t.chestRotX = radians(chestPitch);
        t.chestRotY = radians(chestYaw);
        t.chestRotZ = radians(chestRoll);
        t.headRotX = radians(headPitch);
        t.headRotY = radians(headYaw);
        t.rArmRotX = radians(armPitch);
        t.rArmRotY = radians(armYaw);
        t.rArmRotZ = radians(armRoll);
        t.rightElbowOverride = radians(elbowDeg);
        t.rItemRotX = radians(toolPitch);
        t.lArmRotX = radians(lArmPitch);
        t.lArmRotY = radians(lArmYaw);
        t.lArmRotZ = radians(lArmRoll);
        t.leftElbowOverride = radians(lElbowDeg);
        t.lLegRotX = radians(lLegPitch);
        t.lLegRotY = radians(lLegYaw);
        t.leftKneeOverride = radians(lKneeDeg);
        t.rLegRotX = radians(rLegPitch);
        t.rLegRotY = radians(rLegYaw);
        t.rightKneeOverride = radians(rKneeDeg);
        return t;
    }

    private static FrameTargets dualFullBodyPose(float rootYm, float rootZm, float torsoPitch, float torsoYaw,
                                                 float chestPitch, float chestYaw, float chestRoll,
                                                 float headPitch, float headYaw,
                                                 float armPitch, float armYaw, float armRoll, float elbowDeg, float toolPitch,
                                                 float lArmPitch, float lArmYaw, float lArmRoll, float lElbowDeg, float lToolPitch,
                                                 float lLegPitch, float lLegYaw, float lKneeDeg,
                                                 float rLegPitch, float rLegYaw, float rKneeDeg) {
        FrameTargets t = fullBodyPose(rootYm, rootZm, torsoPitch, torsoYaw,
                chestPitch, chestYaw, chestRoll, headPitch, headYaw,
                armPitch, armYaw, armRoll, elbowDeg, toolPitch,
                lArmPitch, lArmYaw, lArmRoll, lElbowDeg,
                lLegPitch, lLegYaw, lKneeDeg,
                rLegPitch, rLegYaw, rKneeDeg);
        t.hasExplicitDualArmSwing = true;
        t.lItemRotX = radians(lToolPitch);
        return t;
    }

    private static FrameTargets smoothBeat(FrameTargets prevEnd, FrameTargets beatStart, FrameTargets beatEnd,
                                           float rawU, float rechamberFrac) {
        float u = Mth.clamp(rawU, 0.0F, 1.0F);
        if (u < rechamberFrac) {
            return mixSwordPose(prevEnd, beatStart, smoothStep(u / rechamberFrac));
        }
        float strokeS = easeOutCubic((u - rechamberFrac) / (1.0F - rechamberFrac));
        return mixSwordPose(beatStart, beatEnd, strokeS);
    }

    /**
     * Full 14-Joint 4-Phase Animation Table for Snake Bite (total 0.68s):
     * - Phase 1 (0.00s -> 0.16s): Pre-motion crouch & place sword horizontally at Left Waist (Yaw -62, Roll +85, Tool +65)
     * - Phase 2 (0.16s -> 0.28s): Active Hit 1 high-speed Left -> Right horizontal fang slash (-62 -> +62)
     * - Phase 3 (0.28s -> 0.40s): Active Hit 2 immediate 180-deg wrist flip (-85) & Right -> Left return (+62 -> -62)
     * - Phase 4 (0.40s -> 0.68s): Hold finish pose (0.40s -> 0.56s) & smooth recovery to Idle (0.56s -> 0.68s)
     */
    static FrameTargets snakeBiteFullBodyTargetsBySeconds(float elapsedSec) {
        if (elapsedSec <= 0.16F) {
            float t = smoothStep(Mth.clamp(elapsedSec / 0.16F, 0.0F, 1.0F));
            return fullBodyPose(
                    Mth.lerp(t, 0.0F, -0.14F), 0.0F,
                    Mth.lerp(t, 0.0F, 10.0F), Mth.lerp(t, 0.0F, -34.0F),
                    Mth.lerp(t, 0.0F, 12.0F), Mth.lerp(t, 0.0F, -40.0F), Mth.lerp(t, 0.0F, 5.0F),
                    Mth.lerp(t, 0.0F, -6.0F), Mth.lerp(t, 0.0F, 34.0F),
                    Mth.lerp(t, -40.0F, -52.0F), Mth.lerp(t, 0.0F, -62.0F), Mth.lerp(t, 0.0F, 85.0F),
                    Mth.lerp(t, 15.0F, 26.0F), Mth.lerp(t, 25.0F, 65.0F),
                    Mth.lerp(t, 0.0F, -38.0F), Mth.lerp(t, 0.0F, 22.0F), Mth.lerp(t, 0.0F, 15.0F), Mth.lerp(t, 0.0F, 28.0F),
                    Mth.lerp(t, 0.0F, -24.0F), Mth.lerp(t, 0.0F, -12.0F), Mth.lerp(t, 0.0F, 28.0F),
                    Mth.lerp(t, 0.0F, 20.0F), Mth.lerp(t, 0.0F, 14.0F), Mth.lerp(t, 0.0F, 18.0F)
            );
        }
        if (elapsedSec <= 0.28F) {
            float s1 = easeOutCubic(Mth.clamp((elapsedSec - 0.16F) / 0.12F, 0.0F, 1.0F));
            return fullBodyPose(
                    -0.14F, Mth.lerp(s1, 0.0F, -0.08F),
                    10.0F, Mth.lerp(s1, -34.0F, 36.0F),
                    12.0F, Mth.lerp(s1, -40.0F, 42.0F), Mth.lerp(s1, 5.0F, -6.0F),
                    -6.0F, Mth.lerp(s1, 34.0F, -36.0F),
                    Mth.lerp(s1, -52.0F, -82.0F), Mth.lerp(s1, -62.0F, 62.0F), 85.0F,
                    Mth.lerp(s1, 26.0F, 8.0F), 65.0F,
                    Mth.lerp(s1, -38.0F, -25.0F), Mth.lerp(s1, 22.0F, -48.0F), Mth.lerp(s1, 15.0F, -22.0F), 28.0F,
                    -24.0F, -12.0F, 28.0F,
                    20.0F, 14.0F, 18.0F
            );
        }
        float rawS2 = Mth.clamp((elapsedSec - 0.28F) / 0.12F, 0.0F, 1.0F);
        float s2 = (elapsedSec >= 0.40F) ? 1.0F : easeOutCubic(rawS2);
        float flipRollDeg = (rawS2 < 0.12F)
                ? Mth.lerp(smoothStep(rawS2 / 0.12F), 85.0F, -85.0F)
                : -85.0F;
        return fullBodyPose(
                Mth.lerp(s2, -0.14F, -0.16F), Mth.lerp(s2, -0.08F, -0.10F),
                Mth.lerp(s2, 10.0F, 12.0F), Mth.lerp(s2, 36.0F, -36.0F),
                Mth.lerp(s2, 12.0F, 14.0F), Mth.lerp(s2, 42.0F, -42.0F), Mth.lerp(s2, -6.0F, 6.0F),
                -6.0F, Mth.lerp(s2, -36.0F, 36.0F),
                Mth.lerp(s2, -82.0F, -72.0F), Mth.lerp(s2, 62.0F, -62.0F), flipRollDeg,
                8.0F, 65.0F,
                Mth.lerp(s2, -25.0F, -22.0F), Mth.lerp(s2, -48.0F, -45.0F), Mth.lerp(s2, -22.0F, -20.0F), 28.0F,
                -24.0F, -12.0F, 28.0F,
                20.0F, 14.0F, 18.0F
        );
    }

    private static FrameTargets snakeBiteFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return snakeBiteFullBodyTargetsBySeconds(clamped * 0.16F);
        if (phase == SkillPhase.ACTIVE_MOTION) return snakeBiteFullBodyTargetsBySeconds(0.16F + clamped * 0.24F);
        return snakeBiteFullBodyTargetsBySeconds(0.40F + clamped * 0.28F);
    }

    /**
     * Full 14-Joint 5-Phase Animation Table for Sharp Nail (total 0.85s):
     * - Phase 1 (0.00s -> 0.12s): Pre-motion Upper-Right chamber (-138, +38, Tool +32)
     * - Phase 2 (0.12s -> 0.30s): Hit 1 diagonal cleave Upper-Right -> Lower-Left (-138 -> -22, +38 -> -46, Tool +32)
     * - Phase 3 (0.30s -> 0.48s): Hit 2 flip upward Lower-Left -> Upper-Right (-22 -> -135, -46 -> +38, Tool +15)
     * - Phase 4 (0.48s -> 0.66s): Hit 3 finisher cleave Upper-Right -> Lower-Left (-135 -> -20, +38 -> -50, Tool +30)
     * - Phase 5 (0.66s -> 0.85s): Hold (0.66s -> 0.76s) & weight fade (0.76s -> 0.85s)
     */
    static FrameTargets sharpNailFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets idle = new FrameTargets();
        idle.hasExplicitChestAndShoulder = true;
        idle.hasExplicitHorizontalSwing = true;
        FrameTargets prep = fullBodyPose(-0.08F, 0.0F, -4.0F, 26.0F, -6.0F, 30.0F, -4.0F, 4.0F, -22.0F,
                -138.0F, 38.0F, -40.0F, 16.0F, 32.0F,
                -24.0F, -34.0F, -18.0F, 20.0F,
                -18.0F, -10.0F, 22.0F, 14.0F, 12.0F, 14.0F);
        if (elapsedSec <= 0.12F) {
            return mixSwordPose(idle, prep, smoothStep(Mth.clamp(elapsedSec / 0.12F, 0.0F, 1.0F)));
        }
        FrameTargets hit1End = fullBodyPose(-0.14F, -0.06F, 10.0F, -26.0F, 12.0F, -30.0F, 6.0F, -6.0F, 22.0F,
                -22.0F, -46.0F, -42.0F, 16.0F, 32.0F,
                18.0F, -44.0F, -20.0F, 20.0F,
                -26.0F, -10.0F, 28.0F, 22.0F, 12.0F, 18.0F);
        if (elapsedSec <= 0.30F) {
            return mixSwordPose(prep, hit1End, easeOutCubic(Mth.clamp((elapsedSec - 0.12F) / 0.18F, 0.0F, 1.0F)));
        }
        FrameTargets hit2Start = fullBodyPose(-0.14F, -0.06F, 10.0F, -26.0F, 12.0F, -30.0F, 4.0F, -6.0F, 22.0F,
                -22.0F, -46.0F, 42.0F, 16.0F, 15.0F,
                18.0F, -44.0F, -20.0F, 20.0F,
                -26.0F, -10.0F, 28.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets hit2End = fullBodyPose(-0.06F, -0.06F, -4.0F, 28.0F, -4.0F, 32.0F, -4.0F, 4.0F, -24.0F,
                -135.0F, 38.0F, 42.0F, 16.0F, 15.0F,
                -22.0F, -36.0F, -18.0F, 20.0F,
                -20.0F, -10.0F, 22.0F, 16.0F, 12.0F, 16.0F);
        if (elapsedSec <= 0.48F) {
            return smoothBeat(hit1End, hit2Start, hit2End, (elapsedSec - 0.30F) / 0.18F, 0.14F);
        }
        FrameTargets hit3Start = fullBodyPose(-0.06F, -0.06F, -4.0F, 28.0F, -4.0F, 32.0F, -4.0F, 4.0F, -24.0F,
                -135.0F, 38.0F, -42.0F, 16.0F, 30.0F,
                -22.0F, -36.0F, -18.0F, 20.0F,
                -20.0F, -10.0F, 22.0F, 16.0F, 12.0F, 16.0F);
        FrameTargets hit3End = fullBodyPose(-0.16F, -0.10F, 15.0F, -32.0F, 16.0F, -36.0F, 8.0F, -10.0F, 28.0F,
                -20.0F, -50.0F, -42.0F, 16.0F, 30.0F,
                22.0F, -48.0F, -22.0F, 20.0F,
                -30.0F, -10.0F, 34.0F, 26.0F, 12.0F, 18.0F);
        if (elapsedSec < 0.66F) {
            float u3 = Mth.clamp((elapsedSec - 0.48F) / 0.18F, 0.0F, 1.0F);
            return smoothBeat(hit2End, hit3Start, hit3End, u3, 0.14F);
        }
        return hit3End;
    }

    private static FrameTargets sharpNailFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return sharpNailFullBodyTargetsBySeconds(clamped * 0.12F);
        if (phase == SkillPhase.ACTIVE_MOTION) return sharpNailFullBodyTargetsBySeconds(0.12F + clamped * 0.54F);
        return sharpNailFullBodyTargetsBySeconds(0.66F + clamped * 0.19F);
    }

    /**
     * Full 14-Joint 7-Hit Real-Time Animation Table for Deadly Sins (total 1.35s):
     * - Pre-motion (0.00s -> 0.10s)
     * - 7 Rapid Combo Hits (0.10s -> 1.15s, 0.15s per hit)
     * - Hold (1.15s -> 1.25s) & weight fade (1.25s -> 1.35s)
     */
    static FrameTargets deadlySinsFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets idle = new FrameTargets();
        idle.hasExplicitChestAndShoulder = true;
        idle.hasExplicitHorizontalSwing = true;

        FrameTargets h0Start = fullBodyPose(-0.10F, 0.0F, 8.0F, 32.0F, 10.0F, 34.0F, -4.0F, -4.0F, -28.0F,
                -82.0F, 55.0F, -85.0F, 12.0F, 65.0F,
                -24.0F, -40.0F, -20.0F, 20.0F,
                -22.0F, -14.0F, 26.0F, 18.0F, 14.0F, 16.0F);
        if (elapsedSec <= 0.10F) {
            return mixSwordPose(idle, h0Start, smoothStep(Mth.clamp(elapsedSec / 0.10F, 0.0F, 1.0F)));
        }

        FrameTargets h0End = fullBodyPose(-0.10F, -0.06F, 10.0F, -32.0F, 10.0F, -34.0F, 4.0F, -4.0F, 28.0F,
                -82.0F, -55.0F, -85.0F, 10.0F, 65.0F,
                -20.0F, -52.0F, -24.0F, 20.0F,
                -24.0F, -14.0F, 28.0F, 20.0F, 14.0F, 16.0F);
        FrameTargets h1Start = fullBodyPose(-0.10F, -0.06F, 10.0F, -32.0F, 10.0F, -34.0F, 4.0F, -4.0F, 28.0F,
                -74.0F, -55.0F, 85.0F, 12.0F, 65.0F,
                -20.0F, -52.0F, -24.0F, 20.0F,
                -24.0F, -14.0F, 28.0F, 20.0F, 14.0F, 16.0F);
        FrameTargets h1End = fullBodyPose(-0.12F, -0.06F, 10.0F, 32.0F, 10.0F, 34.0F, -4.0F, -4.0F, -28.0F,
                -74.0F, 55.0F, 85.0F, 10.0F, 65.0F,
                -26.0F, -36.0F, -20.0F, 20.0F,
                -26.0F, -12.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h2Start = fullBodyPose(-0.08F, -0.06F, -4.0F, 28.0F, -4.0F, 30.0F, -4.0F, 4.0F, -24.0F,
                -138.0F, 40.0F, -42.0F, 16.0F, 14.0F,
                -22.0F, -34.0F, -18.0F, 20.0F,
                -20.0F, -10.0F, 24.0F, 16.0F, 12.0F, 16.0F);
        FrameTargets h2End = fullBodyPose(-0.14F, -0.08F, 12.0F, -28.0F, 14.0F, -30.0F, 6.0F, -6.0F, 24.0F,
                -22.0F, -48.0F, -42.0F, 16.0F, 35.0F,
                18.0F, -46.0F, -22.0F, 20.0F,
                -28.0F, -10.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h3Start = fullBodyPose(-0.14F, -0.08F, 12.0F, -28.0F, 14.0F, -30.0F, 4.0F, -6.0F, 24.0F,
                -22.0F, -48.0F, 42.0F, 16.0F, 35.0F,
                18.0F, -46.0F, -22.0F, 20.0F,
                -28.0F, -10.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h3End = fullBodyPose(-0.08F, -0.06F, -4.0F, 28.0F, -4.0F, 30.0F, -4.0F, 4.0F, -24.0F,
                -132.0F, 40.0F, 42.0F, 16.0F, 25.0F,
                -22.0F, -34.0F, -18.0F, 20.0F,
                -20.0F, -10.0F, 24.0F, 16.0F, 12.0F, 16.0F);
        FrameTargets h4Start = fullBodyPose(-0.12F, -0.06F, 10.0F, 0.0F, 12.0F, 0.0F, 0.0F, -4.0F, 0.0F,
                -80.0F, 45.0F, -85.0F, 12.0F, 65.0F,
                -24.0F, -42.0F, -22.0F, 20.0F,
                -24.0F, -12.0F, 26.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h4End = fullBodyPose(-0.12F, -0.06F, 10.0F, 0.0F, 12.0F, 0.0F, 0.0F, -4.0F, 0.0F,
                -80.0F, -45.0F, -85.0F, 10.0F, 65.0F,
                -22.0F, -48.0F, -24.0F, 20.0F,
                -24.0F, -12.0F, 26.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h5Start = fullBodyPose(-0.08F, -0.06F, -4.0F, -28.0F, -4.0F, -30.0F, 4.0F, 4.0F, 24.0F,
                -135.0F, -42.0F, 42.0F, 16.0F, 16.0F,
                -20.0F, -46.0F, -20.0F, 20.0F,
                -20.0F, -10.0F, 24.0F, 16.0F, 12.0F, 16.0F);
        FrameTargets h5End = fullBodyPose(-0.14F, -0.08F, 12.0F, 28.0F, 14.0F, 30.0F, -6.0F, -6.0F, -24.0F,
                -25.0F, 45.0F, 42.0F, 16.0F, 35.0F,
                16.0F, -38.0F, -18.0F, 20.0F,
                -28.0F, -10.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h6Start = fullBodyPose(-0.04F, -0.06F, -10.0F, 0.0F, -10.0F, 0.0F, 0.0F, 6.0F, 0.0F,
                -145.0F, 0.0F, 0.0F, 14.0F, 58.0F,
                -28.0F, -35.0F, -20.0F, 22.0F,
                -18.0F, -10.0F, 22.0F, 14.0F, 10.0F, 14.0F);
        FrameTargets h6End = fullBodyPose(-0.18F, -0.10F, 18.0F, 0.0F, 18.0F, 0.0F, 0.0F, -10.0F, 0.0F,
                -18.0F, 0.0F, 0.0F, 14.0F, 30.0F,
                26.0F, -45.0F, -24.0F, 22.0F,
                -32.0F, -10.0F, 36.0F, 28.0F, 12.0F, 18.0F);

        if (elapsedSec >= 1.15F) {
            return h6End;
        }
        float rel = Math.max(0.0F, elapsedSec - 0.10F);
        int hitIndex = Mth.clamp((int) (rel / 0.15F), 0, 6);
        float rawU = Mth.clamp((rel - hitIndex * 0.15F) / 0.15F, 0.0F, 1.0F);
        return switch (hitIndex) {
            case 0 -> mixSwordPose(h0Start, h0End, easeOutCubic(rawU));
            case 1 -> smoothBeat(h0End, h1Start, h1End, rawU, 0.16F);
            case 2 -> smoothBeat(h1End, h2Start, h2End, rawU, 0.16F);
            case 3 -> smoothBeat(h2End, h3Start, h3End, rawU, 0.16F);
            case 4 -> {
                FrameTargets t = smoothBeat(h3End, h4Start, h4End, rawU, 0.16F);
                t.rootRotY = lerpDeg(0.0F, -360.0F, easeOutCubic(rawU));
                t.bodyPosY += 0.26F * Mth.sin(rawU * Mth.PI);
                yield t;
            }
            case 5 -> smoothBeat(h4End, h5Start, h5End, rawU, 0.16F);
            default -> {
                FrameTargets t = smoothBeat(h5End, h6Start, h6End, rawU, 0.16F);
                if (rawU < 0.35F) {
                    t.bodyPosY += 0.22F * Mth.sin((rawU / 0.35F) * Mth.PI);
                }
                if (rawU >= 0.16F) {
                    float s6 = easeOutCubic((rawU - 0.16F) / 0.84F);
                    t.rItemRotX = (s6 < 0.5F)
                            ? radians(58.0F)
                            : lerpDeg(58.0F, 30.0F, (s6 - 0.5F) * 2.0F);
                }
                yield t;
            }
        };
    }

    private static FrameTargets deadlySinsFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return deadlySinsFullBodyTargetsBySeconds(clamped * 0.10F);
        if (phase == SkillPhase.ACTIVE_MOTION) return deadlySinsFullBodyTargetsBySeconds(0.10F + clamped * 1.05F);
        return deadlySinsFullBodyTargetsBySeconds(1.15F + clamped * 0.40F);
    }

    /**
     * Full 14-Joint 8-Hit Real-Time Animation Table for Howling Octave (total 1.55s):
     * - Phase 1 (0.00s -> 0.55s): Hits 1..5 — 5 rapid straight-forward horizontal thrusts (Yaw = 0 deg, Tool_R = +68 deg)
     * - Phase 2 (0.55s -> 0.90s): Hits 6 & 7 — 2 ascending vertical slashes rising to overhead peak (Arm_R -148 deg)
     * - Phase 3 (0.90s -> 1.55s): Hit 8 overhead slam (0.90s -> 1.10s, Arm_R -148 -> -20, Yaw=0, Tool_R +32)
     *   + Pillar Hold (1.10s -> 1.45s) + Smooth Idle Recovery (1.45s -> 1.55s)
     */
    static FrameTargets howlingOctaveFullBodyTargetsBySeconds(float elapsedSec) {
        if (elapsedSec <= 0.55F) {
            int thrustIdx = Mth.clamp((int) (elapsedSec / 0.11F), 0, 4);
            float localT = Mth.clamp((elapsedSec - thrustIdx * 0.11F) / 0.11F, 0.0F, 1.0F);
            float startExt = (thrustIdx == 0) ? 0.30F : 1.0F;
            float thrustExt = (localT < 0.35F)
                    ? Mth.lerp(smoothStep(localT / 0.35F), startExt, 0.0F)
                    : easeOutCubic((localT - 0.35F) / 0.65F);
            float yawJitter = ((thrustIdx % 2 == 0) ? 1.0F : -1.0F) * 4.0F * (1.0F - thrustExt);
            return fullBodyPose(
                    -0.14F, Mth.lerp(thrustExt, -0.04F, -0.12F),
                    8.0F, yawJitter,
                    10.0F, yawJitter, 0.0F,
                    -6.0F, -yawJitter,
                    Mth.lerp(thrustExt, -55.0F, -86.0F), yawJitter, 0.0F,
                    Mth.lerp(thrustExt, 28.0F, 5.0F), 68.0F,
                    -20.0F, -42.0F, -20.0F, 22.0F,
                    -26.0F, -10.0F, 30.0F,
                    22.0F, 12.0F, 18.0F
            );
        }

        FrameTargets p1End = fullBodyPose(
                -0.14F, -0.12F, 8.0F, 0.0F, 10.0F, 0.0F, 0.0F, -6.0F, 0.0F,
                -86.0F, 0.0F, 0.0F, 5.0F, 68.0F,
                -20.0F, -42.0F, -20.0F, 22.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F
        );
        FrameTargets h6Start = fullBodyPose(
                -0.14F, -0.08F, 12.0F, 14.0F, 14.0F, 16.0F, 0.0F, -6.0F, -14.0F,
                -18.0F, 12.0F, 12.0F, 15.0F, 32.0F,
                -20.0F, -42.0F, -20.0F, 22.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F
        );
        FrameTargets h6End = fullBodyPose(
                -0.04F, -0.08F, -6.0F, -14.0F, -8.0F, -16.0F, 0.0F, 4.0F, 14.0F,
                -138.0F, -12.0F, 12.0F, 15.0F, 12.0F,
                -20.0F, -42.0F, -20.0F, 22.0F,
                -18.0F, -10.0F, 22.0F, 16.0F, 12.0F, 18.0F
        );
        if (elapsedSec <= 0.72F) {
            float u6 = Mth.clamp((elapsedSec - 0.55F) / 0.17F, 0.0F, 1.0F);
            FrameTargets res = smoothBeat(p1End, h6Start, h6End, u6, 0.16F);
            if (u6 >= 0.16F) {
                float s6 = easeOutCubic((u6 - 0.16F) / 0.84F);
                res.rItemRotX = (s6 < 0.5F)
                        ? lerpDeg(32.0F, 58.0F, s6 * 2.0F)
                        : lerpDeg(58.0F, 12.0F, (s6 - 0.5F) * 2.0F);
            }
            return res;
        }

        FrameTargets h7Start = fullBodyPose(
                -0.04F, -0.05F, 10.0F, -14.0F, 12.0F, -16.0F, 0.0F, -6.0F, 14.0F,
                -22.0F, -12.0F, 0.0F, 14.0F, 32.0F,
                -20.0F, -42.0F, -20.0F, 22.0F,
                -18.0F, -10.0F, 22.0F, 16.0F, 12.0F, 18.0F
        );
        FrameTargets h7End = fullBodyPose(
                0.18F, -0.05F, -10.0F, 0.0F, -12.0F, 0.0F, 0.0F, 6.0F, 0.0F,
                -148.0F, 0.0F, 0.0F, 14.0F, 8.0F,
                -20.0F, -42.0F, -20.0F, 22.0F,
                -14.0F, -10.0F, 16.0F, 12.0F, 12.0F, 18.0F
        );
        if (elapsedSec <= 0.90F) {
            float u7 = Mth.clamp((elapsedSec - 0.72F) / 0.18F, 0.0F, 1.0F);
            FrameTargets res = smoothBeat(h6End, h7Start, h7End, u7, 0.16F);
            if (u7 >= 0.16F) {
                float s7 = easeOutCubic((u7 - 0.16F) / 0.84F);
                res.rItemRotX = (s7 < 0.5F)
                        ? lerpDeg(32.0F, 58.0F, s7 * 2.0F)
                        : lerpDeg(58.0F, 8.0F, (s7 - 0.5F) * 2.0F);
            }
            return res;
        }

        FrameTargets h8End = fullBodyPose(
                -0.18F, -0.14F, 18.0F, 0.0F, 20.0F, 0.0F, 0.0F, -10.0F, 0.0F,
                -20.0F, 0.0F, 0.0F, 15.0F, 32.0F,
                28.0F, -45.0F, -22.0F, 22.0F,
                -32.0F, -10.0F, 36.0F, 28.0F, 12.0F, 18.0F
        );
        if (elapsedSec < 1.10F) {
            float s8 = easeOutCubic(Mth.clamp((elapsedSec - 0.90F) / 0.20F, 0.0F, 1.0F));
            FrameTargets res = mixSwordPose(h7End, h8End, s8);
            res.rItemRotX = (s8 < 0.5F)
                    ? lerpDeg(8.0F, 58.0F, s8 * 2.0F)
                    : lerpDeg(58.0F, 32.0F, (s8 - 0.5F) * 2.0F);
            return res;
        }
        return h8End;
    }

    private static FrameTargets howlingOctaveFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return howlingOctaveFullBodyTargetsBySeconds(clamped * 0.10F);
        if (phase == SkillPhase.ACTIVE_MOTION) return howlingOctaveFullBodyTargetsBySeconds(0.10F + clamped * 1.00F);
        return howlingOctaveFullBodyTargetsBySeconds(1.10F + clamped * 0.45F);
    }

    /**
     * Full 14-Joint 7-Hit Real-Time Animation Table for Meteor Break (total 1.35s within 28t = 1.40s window):
     * - Phase 1 (0.00s -> 0.70s): 5 center-chest-crossing blazing slashes (0.14s/beat, Yaw +45 -> -48 deg)
     * - Phase 2a (0.70s -> 0.86s): Jump Overhead (Root Y -0.10 -> +0.32m, both arms overhead)
     * - Phase 2b (0.86s -> 1.06s): Two-handed Meteor Slam down (Root Y +0.32 -> -0.20m)
     * - Hold (1.06s -> 1.28s) & weight fade (1.28s -> 1.35s)
     */
    static FrameTargets meteorBreakFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets h0Start = fullBodyPose(-0.14F, -0.08F, 10.0F, 24.0F, 10.0F, 28.0F, -4.0F, 4.0F, -20.0F,
                -135.0F, 32.0F, -40.0F, 16.0F, 32.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h0End = fullBodyPose(-0.14F, -0.08F, 10.0F, -26.0F, 12.0F, -30.0F, 6.0F, -4.0F, 22.0F,
                -22.0F, -42.0F, -40.0F, 15.0F, 32.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h1Start = fullBodyPose(-0.14F, -0.08F, 6.0F, -26.0F, 8.0F, -30.0F, 4.0F, 4.0F, 22.0F,
                -22.0F, -42.0F, 40.0F, 16.0F, 20.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h1End = fullBodyPose(-0.14F, -0.08F, 6.0F, 26.0F, 8.0F, 30.0F, -6.0F, -4.0F, -22.0F,
                -132.0F, 34.0F, 40.0F, 15.0F, 20.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h2Start = fullBodyPose(-0.14F, -0.08F, 10.0F, 26.0F, 10.0F, 30.0F, -4.0F, -4.0F, -22.0F,
                -80.0F, 45.0F, -85.0F, 12.0F, 65.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h2End = fullBodyPose(-0.14F, -0.08F, 10.0F, -28.0F, 10.0F, -34.0F, 4.0F, -4.0F, 24.0F,
                -80.0F, -48.0F, -85.0F, 10.0F, 65.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h3Start = fullBodyPose(-0.14F, -0.08F, 12.0F, -28.0F, 12.0F, -34.0F, 4.0F, -4.0F, 24.0F,
                -132.0F, -38.0F, 40.0F, 14.0F, 32.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h3End = fullBodyPose(-0.14F, -0.08F, 12.0F, 22.0F, 12.0F, 26.0F, -4.0F, -4.0F, -20.0F,
                -24.0F, 32.0F, 40.0F, 14.0F, 32.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h4Start = fullBodyPose(-0.14F, -0.08F, 14.0F, 22.0F, 14.0F, 24.0F, 0.0F, -6.0F, -18.0F,
                -20.0F, 20.0F, 0.0F, 16.0F, 10.0F,
                -22.0F, -40.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        FrameTargets h4End = fullBodyPose(-0.10F, -0.05F, -10.0F, 0.0F, -10.0F, 0.0F, 0.0F, 6.0F, 0.0F,
                -148.0F, 0.0F, 0.0F, 14.0F, 10.0F,
                -35.0F, -25.0F, -14.0F, 20.0F,
                -18.0F, -10.0F, 22.0F, 16.0F, 12.0F, 16.0F);

        if (elapsedSec <= 0.70F) {
            float rel = Math.max(0.0F, elapsedSec);
            int k = Mth.clamp((int) (rel / 0.14F), 0, 4);
            float rawU = Mth.clamp((rel - k * 0.14F) / 0.14F, 0.0F, 1.0F);
            return switch (k) {
                case 0 -> mixSwordPose(h0Start, h0End, easeOutCubic(rawU));
                case 1 -> smoothBeat(h0End, h1Start, h1End, rawU, 0.16F);
                case 2 -> smoothBeat(h1End, h2Start, h2End, rawU, 0.16F);
                case 3 -> smoothBeat(h2End, h3Start, h3End, rawU, 0.16F);
                default -> smoothBeat(h3End, h4Start, h4End, rawU, 0.16F);
            };
        }

        FrameTargets jumpPeak = fullBodyPose(0.32F, -0.05F, -12.0F, 0.0F, -14.0F, 0.0F, 0.0F, 8.0F, 0.0F,
                -150.0F, -8.0F, 0.0F, 16.0F, 8.0F,
                -145.0F, 22.0F, 0.0F, 18.0F,
                -15.0F, -10.0F, 18.0F, 12.0F, 12.0F, 20.0F);
        if (elapsedSec <= 0.86F) {
            return mixSwordPose(h4End, jumpPeak, smoothStep(Mth.clamp((elapsedSec - 0.70F) / 0.16F, 0.0F, 1.0F)));
        }

        FrameTargets slamEnd = fullBodyPose(-0.20F, -0.15F, 20.0F, 0.0F, 22.0F, 0.0F, 0.0F, -12.0F, 0.0F,
                -18.0F, 0.0F, 0.0F, 15.0F, 32.0F,
                -22.0F, 18.0F, 0.0F, 16.0F,
                -34.0F, -10.0F, 38.0F, 28.0F, 12.0F, 20.0F);
        if (elapsedSec < 1.06F) {
            float sSlam = easeOutCubic(Mth.clamp((elapsedSec - 0.86F) / 0.20F, 0.0F, 1.0F));
            FrameTargets res = mixSwordPose(jumpPeak, slamEnd, sSlam);
            res.rItemRotX = (sSlam < 0.5F)
                    ? lerpDeg(8.0F, 58.0F, sSlam * 2.0F)
                    : lerpDeg(58.0F, 32.0F, (sSlam - 0.5F) * 2.0F);
            return res;
        }
        return slamEnd;
    }

    private static FrameTargets meteorBreakFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return meteorBreakFullBodyTargetsBySeconds(clamped * 0.10F);
        if (phase == SkillPhase.ACTIVE_MOTION) return meteorBreakFullBodyTargetsBySeconds(0.10F + clamped * 1.00F);
        return meteorBreakFullBodyTargetsBySeconds(1.10F + clamped * 0.30F);
    }

    /**
     * Full 14-Joint 10-Hit Real-Time Animation Table for Nova Ascension (total 1.75s):
     * - Pre-motion (0.00s -> 0.08s)
     * - Phase 1 (0.08s -> 0.92s): 6 starlight slashes
     * - Phase 2 (0.92s -> 1.32s): 540-deg ascending spiral spin
     * - Phase 3 (1.32s -> 1.56s): Supernova X-Cross Finale slam + Hold (1.56s -> 1.68s) + Fade (1.68s -> 1.75s)
     */
    static FrameTargets novaAscensionFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets idle = new FrameTargets();
        idle.hasExplicitChestAndShoulder = true;
        idle.hasExplicitHorizontalSwing = true;

        FrameTargets h0Start = fullBodyPose(-0.08F, 0.0F, -4.0F, 34.0F, -6.0F, 34.0F, -4.0F, 4.0F, -28.0F,
                -138.0F, 40.0F, -42.0F, 15.0F, 14.0F,
                -24.0F, -34.0F, -18.0F, 20.0F,
                -18.0F, -10.0F, 22.0F, 14.0F, 12.0F, 14.0F);
        if (elapsedSec <= 0.08F) {
            return mixSwordPose(idle, h0Start, smoothStep(Mth.clamp(elapsedSec / 0.08F, 0.0F, 1.0F)));
        }

        FrameTargets h0End = fullBodyPose(-0.14F, -0.06F, 12.0F, -34.0F, 14.0F, -34.0F, 6.0F, -6.0F, 28.0F,
                -22.0F, -48.0F, -42.0F, 15.0F, 34.0F,
                18.0F, -46.0F, -20.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 16.0F);
        FrameTargets h1Start = fullBodyPose(-0.08F, -0.06F, -4.0F, -34.0F, -4.0F, -34.0F, 4.0F, 4.0F, 28.0F,
                -138.0F, -40.0F, 42.0F, 15.0F, 14.0F,
                -22.0F, -42.0F, -18.0F, 20.0F,
                -20.0F, -10.0F, 24.0F, 16.0F, 12.0F, 16.0F);
        FrameTargets h1End = fullBodyPose(-0.14F, -0.06F, 12.0F, 34.0F, 14.0F, 34.0F, -6.0F, -6.0F, -28.0F,
                -22.0F, 48.0F, 42.0F, 15.0F, 34.0F,
                16.0F, -38.0F, -18.0F, 20.0F,
                -26.0F, -10.0F, 30.0F, 22.0F, 12.0F, 16.0F);
        FrameTargets h2Start = fullBodyPose(-0.10F, -0.06F, 8.0F, 34.0F, 10.0F, 36.0F, -4.0F, -4.0F, -28.0F,
                -82.0F, 58.0F, -85.0F, 12.0F, 65.0F,
                -24.0F, -40.0F, -20.0F, 20.0F,
                -22.0F, -12.0F, 26.0F, 18.0F, 12.0F, 16.0F);
        FrameTargets h2End = fullBodyPose(-0.10F, -0.06F, 10.0F, -34.0F, 10.0F, -36.0F, 4.0F, -4.0F, 28.0F,
                -82.0F, -58.0F, -85.0F, 10.0F, 65.0F,
                -20.0F, -50.0F, -22.0F, 20.0F,
                -24.0F, -12.0F, 28.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h3Start = fullBodyPose(-0.10F, -0.06F, 10.0F, -34.0F, 10.0F, -36.0F, 4.0F, -4.0F, 28.0F,
                -74.0F, -58.0F, 85.0F, 12.0F, 65.0F,
                -20.0F, -50.0F, -22.0F, 20.0F,
                -24.0F, -12.0F, 28.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h3End = fullBodyPose(-0.10F, -0.06F, 10.0F, 34.0F, 10.0F, 36.0F, -4.0F, -4.0F, -28.0F,
                -74.0F, 58.0F, 85.0F, 10.0F, 65.0F,
                -24.0F, -38.0F, -20.0F, 20.0F,
                -24.0F, -12.0F, 28.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h4Start = fullBodyPose(-0.14F, -0.06F, 10.0F, 30.0F, 12.0F, 32.0F, -4.0F, -6.0F, -24.0F,
                -20.0F, 42.0F, 35.0F, 16.0F, 32.0F,
                16.0F, -42.0F, -20.0F, 20.0F,
                -26.0F, -10.0F, 28.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h4End = fullBodyPose(-0.06F, -0.06F, -6.0F, -30.0F, -6.0F, -32.0F, 4.0F, 4.0F, 24.0F,
                -135.0F, -42.0F, 35.0F, 14.0F, 14.0F,
                -24.0F, -36.0F, -18.0F, 20.0F,
                -18.0F, -10.0F, 22.0F, 14.0F, 12.0F, 14.0F);
        FrameTargets h5Start = fullBodyPose(-0.14F, -0.06F, 10.0F, -30.0F, 12.0F, -32.0F, 4.0F, -6.0F, 24.0F,
                -20.0F, -42.0F, -35.0F, 16.0F, 32.0F,
                16.0F, -44.0F, -20.0F, 20.0F,
                -26.0F, -10.0F, 28.0F, 20.0F, 12.0F, 16.0F);
        FrameTargets h5End = fullBodyPose(-0.06F, -0.06F, -6.0F, 30.0F, -6.0F, 32.0F, -4.0F, 4.0F, -24.0F,
                -135.0F, 42.0F, -35.0F, 14.0F, 14.0F,
                -24.0F, -34.0F, -18.0F, 20.0F,
                -18.0F, -10.0F, 22.0F, 14.0F, 12.0F, 14.0F);

        if (elapsedSec <= 0.92F) {
            float rel = elapsedSec - 0.08F;
            int k = Mth.clamp((int) (rel / 0.14F), 0, 5);
            float rawU = Mth.clamp((rel - k * 0.14F) / 0.14F, 0.0F, 1.0F);
            return switch (k) {
                case 0 -> mixSwordPose(h0Start, h0End, easeOutCubic(rawU));
                case 1 -> smoothBeat(h0End, h1Start, h1End, rawU, 0.16F);
                case 2 -> smoothBeat(h1End, h2Start, h2End, rawU, 0.16F);
                case 3 -> smoothBeat(h2End, h3Start, h3End, rawU, 0.16F);
                case 4 -> smoothBeat(h3End, h4Start, h4End, rawU, 0.16F);
                default -> smoothBeat(h4End, h5Start, h5End, rawU, 0.16F);
            };
        }

        FrameTargets spinStart = fullBodyPose(-0.04F, -0.04F, 6.0F, 0.0F, 8.0F, 0.0F, 0.0F, -4.0F, 0.0F,
                -65.0F, 10.0F, -80.0F, 12.0F, 60.0F,
                -26.0F, -36.0F, -20.0F, 22.0F,
                -22.0F, -12.0F, 26.0F, 18.0F, 12.0F, 16.0F);
        FrameTargets spinEnd = fullBodyPose(0.32F, -0.04F, -8.0F, 0.0F, -8.0F, 0.0F, 0.0F, 6.0F, 0.0F,
                -138.0F, 10.0F, -80.0F, 12.0F, 60.0F,
                -28.0F, -34.0F, -20.0F, 22.0F,
                -14.0F, -10.0F, 16.0F, 10.0F, 10.0F, 14.0F);
        if (elapsedSec <= 1.32F) {
            float rawSpin = Mth.clamp((elapsedSec - 0.92F) / 0.40F, 0.0F, 1.0F);
            float sSpin = easeOutCubic(rawSpin);
            FrameTargets t = smoothBeat(h5End, spinStart, spinEnd, rawSpin, 0.12F);
            t.rootRotY = lerpDeg(0.0F, -540.0F, sSpin);
            // Smooth aerial ascension arc peaking at +0.34m (+5.44 model units)
            t.bodyPosY = Mth.lerp(sSpin, -0.04F, 0.34F) * 16.0F;
            return t;
        }

        FrameTargets finStart = fullBodyPose(0.30F, -0.06F, -8.0F, 20.0F, -8.0F, 22.0F, -4.0F, 6.0F, -18.0F,
                -148.0F, 35.0F, -40.0F, 14.0F, 58.0F,
                -26.0F, -36.0F, -20.0F, 22.0F,
                -14.0F, -10.0F, 16.0F, 10.0F, 10.0F, 14.0F);
        FrameTargets finEnd = fullBodyPose(-0.18F, -0.10F, 16.0F, -24.0F, 18.0F, -26.0F, 8.0F, -10.0F, 24.0F,
                -18.0F, -45.0F, -40.0F, 14.0F, 30.0F,
                24.0F, -48.0F, -22.0F, 22.0F,
                -32.0F, -10.0F, 36.0F, 26.0F, 12.0F, 18.0F);
        finEnd.rootRotY = radians(-720.0F);
        if (elapsedSec < 1.56F) {
            float rawFin = Mth.clamp((elapsedSec - 1.32F) / 0.24F, 0.0F, 1.0F);
            float sFinal = easeOutCubic(rawFin);
            FrameTargets t = smoothBeat(spinEnd, finStart, finEnd, rawFin, 0.12F);
            t.rootRotY = lerpDeg(-540.0F, -720.0F, sFinal);
            if (rawFin >= 0.12F) {
                float strokeS = easeOutCubic((rawFin - 0.12F) / 0.88F);
                t.rItemRotX = (strokeS < 0.5F)
                        ? radians(58.0F)
                        : lerpDeg(58.0F, 30.0F, (strokeS - 0.5F) * 2.0F);
            }
            return t;
        }
        return finEnd;
    }

    private static FrameTargets novaAscensionFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return novaAscensionFullBodyTargetsBySeconds(clamped * 0.08F);
        if (phase == SkillPhase.ACTIVE_MOTION) return novaAscensionFullBodyTargetsBySeconds(0.08F + clamped * 1.48F);
        return novaAscensionFullBodyTargetsBySeconds(1.56F + clamped * 0.19F);
    }

    /**
     * Full 14-Joint Dual-Wield Real-Time Animation Table for Twin Winged Blades: Star King's Embrace (total 2.10s):
     * - Phase 1A (0.00s -> 0.20s): Cross Night Sky Sword (R) & Blue Rose Sword (L) in an X before chest
     * - Phase 1A (0.00s -> 0.35s): Symmetric X-Cross in front of chest (-95, +-38, Tool +40)
     * - Phase 1B (0.35s -> 0.70s): Fling both wings wide open (-135, +-58)
     * - Phase 2  (0.70s -> 2.32s): 16-Hit Incarnation Starburst Stream dual-blade flurry (Beat 4 360-deg spin, Beat 5 parallel Eugeo chamber)
     * - Phase 3  (2.32s -> 3.60s): Hit 17 Eugeo Dual-Blade Forward Piercing Convergence (2.32s -> 2.56s), Zanshin Lock Hold (2.56s -> 3.44s), smooth Idle fade (3.44s -> 3.60s)
     */
    static FrameTargets twinWingedBladesFullBodyTargetsBySeconds(float elapsedSec) {
        if (elapsedSec <= 0.35F) {
            float t1 = smoothStep(Mth.clamp(elapsedSec / 0.35F, 0.0F, 1.0F));
            return dualFullBodyPose(
                    Mth.lerp(t1, 0.0F, -0.12F), 0.0F,
                    Mth.lerp(t1, 0.0F, 8.0F), 0.0F,
                    Mth.lerp(t1, 0.0F, 10.0F), 0.0F, 0.0F,
                    0.0F, 0.0F,
                    Mth.lerp(t1, -45.0F, -95.0F), Mth.lerp(t1, 0.0F, -38.0F), Mth.lerp(t1, 0.0F, -45.0F), 22.0F, 40.0F,
                    Mth.lerp(t1, -45.0F, -95.0F), Mth.lerp(t1, 0.0F, 38.0F), Mth.lerp(t1, 0.0F, 45.0F), 22.0F, 40.0F,
                    Mth.lerp(t1, 0.0F, -22.0F), -12.0F, Mth.lerp(t1, 0.0F, 26.0F),
                    Mth.lerp(t1, 0.0F, 18.0F), 12.0F, Mth.lerp(t1, 0.0F, 16.0F)
            );
        }
        if (elapsedSec <= 0.70F) {
            float t2 = easeOutCubic(Mth.clamp((elapsedSec - 0.35F) / 0.35F, 0.0F, 1.0F));
            float toolP = Mth.lerp(t2, 40.0F, 16.0F);
            return dualFullBodyPose(
                    Mth.lerp(t2, -0.12F, -0.06F), 0.0F,
                    Mth.lerp(t2, 8.0F, -8.0F), 0.0F,
                    Mth.lerp(t2, 10.0F, -15.0F), 0.0F, 0.0F,
                    0.0F, 0.0F,
                    Mth.lerp(t2, -95.0F, -135.0F), Mth.lerp(t2, -38.0F, 58.0F), Mth.lerp(t2, -45.0F, -42.0F), 16.0F, toolP,
                    Mth.lerp(t2, -95.0F, -135.0F), Mth.lerp(t2, 38.0F, -58.0F), Mth.lerp(t2, 45.0F, 42.0F), 16.0F, toolP,
                    -22.0F, -12.0F, 26.0F,
                    18.0F, 12.0F, 16.0F
            );
        }

        FrameTargets h0Start = dualFullBodyPose(-0.06F, 0.0F, -8.0F, 0.0F, -15.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -135.0F, 58.0F, -42.0F, 16.0F, 16.0F,
                -135.0F, -58.0F, 42.0F, 16.0F, 16.0F,
                -22.0F, -12.0F, 26.0F, 18.0F, 12.0F, 16.0F);
        FrameTargets h0End = dualFullBodyPose(-0.15F, -0.08F, 14.0F, 0.0F, 16.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -24.0F, -45.0F, -42.0F, 16.0F, 34.0F,
                -24.0F, 45.0F, 42.0F, 16.0F, 34.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);

        FrameTargets h1Start = dualFullBodyPose(-0.15F, -0.08F, 14.0F, 0.0F, 16.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -24.0F, -45.0F, 42.0F, 16.0F, 18.0F,
                -24.0F, 45.0F, -42.0F, 16.0F, 18.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h1End = dualFullBodyPose(-0.15F, -0.08F, -6.0F, 0.0F, -8.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -132.0F, 48.0F, 42.0F, 16.0F, 18.0F,
                -132.0F, -48.0F, -42.0F, 16.0F, 18.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);

        FrameTargets h2Start = dualFullBodyPose(-0.15F, -0.08F, 10.0F, 32.0F, 12.0F, 36.0F, 0.0F, 0.0F, -24.0F,
                -82.0F, 55.0F, -85.0F, 12.0F, 65.0F,
                -85.0F, -20.0F, 0.0F, 12.0F, 68.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h2End = dualFullBodyPose(-0.15F, -0.08F, 10.0F, -32.0F, 12.0F, -36.0F, 0.0F, 0.0F, 24.0F,
                -82.0F, -55.0F, -85.0F, 12.0F, 65.0F,
                -85.0F, 10.0F, 0.0F, 12.0F, 68.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);

        FrameTargets h3Start = dualFullBodyPose(-0.15F, -0.08F, 10.0F, -32.0F, 12.0F, -36.0F, 0.0F, 0.0F, 24.0F,
                -85.0F, 20.0F, 0.0F, 12.0F, 68.0F,
                -78.0F, -55.0F, 85.0F, 12.0F, 65.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h3End = dualFullBodyPose(-0.15F, -0.08F, 10.0F, 32.0F, 12.0F, 36.0F, 0.0F, 0.0F, -24.0F,
                -85.0F, -10.0F, 0.0F, 12.0F, 68.0F,
                -78.0F, 55.0F, 85.0F, 12.0F, 65.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);

        FrameTargets h4Start = dualFullBodyPose(-0.15F, -0.08F, 12.0F, 0.0F, 14.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -80.0F, 45.0F, -85.0F, 12.0F, 65.0F,
                -80.0F, -45.0F, 85.0F, 12.0F, 65.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets h4End = dualFullBodyPose(-0.15F, -0.08F, 12.0F, 0.0F, 14.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -80.0F, 45.0F, -85.0F, 12.0F, 65.0F,
                -80.0F, -45.0F, 85.0F, 12.0F, 65.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        h4End.rootRotY = radians(-360.0F);

        // Beat 5 (2.05s -> 2.32s): Eugeo's Spirit Resonance — Twin Parallel Rib-Level Piercing Chamber
        FrameTargets h5Start = dualFullBodyPose(-0.14F, -0.04F, 12.0F, 0.0F, 14.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -75.0F, 30.0F, -38.0F, 16.0F, 10.0F,
                -75.0F, -30.0F, 38.0F, 16.0F, 10.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        h5Start.rootRotY = radians(-360.0F);
        FrameTargets h5End = dualFullBodyPose(-0.16F, -0.06F, 14.0F, 0.0F, 14.0F, 0.0F, 0.0F, -10.0F, 0.0F,
                -52.0F, 22.0F, -10.0F, 28.0F, 52.0F,
                -52.0F, -22.0F, 10.0F, 28.0F, 52.0F,
                -26.0F, -12.0F, 30.0F, 22.0F, 14.0F, 18.0F);
        h5End.rootRotY = radians(-360.0F);

        if (elapsedSec <= 2.32F) {
            float rel = Math.max(0.0F, elapsedSec - 0.70F);
            int strikeIdx = Mth.clamp((int) (rel / 0.27F), 0, 5);
            float rawU = Mth.clamp((rel - strikeIdx * 0.27F) / 0.27F, 0.0F, 1.0F);
            return switch (strikeIdx) {
                case 0 -> mixSwordPose(h0Start, h0End, easeOutCubic(rawU));
                case 1 -> smoothBeat(h0End, h1Start, h1End, rawU, 0.14F);
                case 2 -> smoothBeat(h1End, h2Start, h2End, rawU, 0.14F);
                case 3 -> smoothBeat(h2End, h3Start, h3End, rawU, 0.14F);
                case 4 -> {
                    FrameTargets t = smoothBeat(h3End, h4Start, h4End, rawU, 0.14F);
                    t.rootRotY = lerpDeg(0.0F, -360.0F, easeOutCubic(rawU));
                    yield t;
                }
                default -> smoothBeat(h4End, h5Start, h5End, rawU, 0.14F);
            };
        }

        // Phase 3 Finale (2.32s -> 3.60s): Hit 17 Decisive Forward Twin-Blade Piercing Convergence (chest level, ZERO ground slam!)
        FrameTargets finEnd = dualFullBodyPose(-0.15F, 0.18F, 14.0F, 0.0F, 14.0F, 0.0F, 0.0F, -12.0F, 0.0F,
                -88.0F, -12.0F, 0.0F, 12.0F, 72.0F,
                -88.0F, 12.0F, 0.0F, 12.0F, 72.0F,
                -30.0F, -12.0F, 34.0F, 26.0F, 14.0F, 20.0F);
        finEnd.rootRotY = radians(-360.0F);
        if (elapsedSec < 2.56F) {
            float sFin = easeOutCubic(Mth.clamp((elapsedSec - 2.32F) / 0.24F, 0.0F, 1.0F));
            FrameTargets res = mixSwordPose(h5End, finEnd, sFin);
            res.rootRotY = radians(-360.0F);
            float toolDeg = Mth.lerp(sFin, 52.0F, 72.0F);
            res.rItemRotX = radians(toolDeg);
            res.lItemRotX = radians(toolDeg);
            return res;
        }
        return finEnd;
    }

    private static FrameTargets twinWingedBladesFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return twinWingedBladesFullBodyTargetsBySeconds(clamped * 0.70F);
        if (phase == SkillPhase.ACTIVE_MOTION) return twinWingedBladesFullBodyTargetsBySeconds(0.70F + clamped * 1.70F);
        return twinWingedBladesFullBodyTargetsBySeconds(2.40F + clamped * 1.20F);
    }

    /**
     * Full 14-Joint 4-Chapter Real-Time Dual-Blade Choreography for Starburst Stream (total 2.55s = 51 ticks),
     * matching Canon SAO Episode 9 / Wiki & STARBURST_BEATS timestamps:
     * - Ch.1 (0.00s -> 0.14s): Twin pullback coil
     *        (0.14s -> 0.25s): Beat 1 Right horizontal opening slash
     *        (0.25s -> 0.36s): Beat 2 Left uppercut
     * - Ch.2 (0.36s -> 0.62s): Beats 3-4 Aerial 360-deg double spin jump (bodyPosY +2.8, rootRotY 0 -> -360)
     *        (0.62s -> 0.76s): Beats 5-6 Downward X-Slash
     *        (0.76s -> 0.90s): Beats 7-8 Upward X-Slash
     * - Ch.3 (0.90s -> 1.09s): Beats 9-10 Split diagonals
     *        (1.09s -> 1.28s): Beat 11 Corkscrew 360-deg spin roll (rootRotY -360 -> -720, chest roll bank)
     *        (1.28s -> 1.74s): Beats 12-14 High-speed alternating flurry + heavy diagonal
     *        (1.74s -> 1.92s): Hit 15 Left guard-break wide sweep + Right pullback for thrust
     * - Ch.4 (1.92s -> 2.12s): Hit 16 Kirito Heart-Piercing Lunge/Thrust (Arm_R Pitch -88, Tool_R Pitch 68, Arm_L swept back)
     *        (2.12s -> 2.44s): Strict hold | (2.44s -> 2.55s): Smooth fade to Idle via realtimeWeight
     */
    static FrameTargets starburstStreamFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets p0 = dualFullBodyPose(-0.04F, 0.0F, 4.0F, 0.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -55.0F, -20.0F, 0.0F, 18.0F, 25.0F,
                -55.0F, 20.0F, 0.0F, 18.0F, 25.0F,
                -14.0F, -10.0F, 18.0F, 14.0F, 10.0F, 14.0F);
        FrameTargets p1 = dualFullBodyPose(-0.14F, 0.0F, 12.0F, 36.0F, 14.0F, 38.0F, 0.0F, -4.0F, -30.0F,
                -86.0F, 56.0F, -78.0F, 14.0F, 52.0F,
                -42.0F, -32.0F, 24.0F, 24.0F, 20.0F,
                -26.0F, -12.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        if (elapsedSec <= 0.14F) {
            return mixSwordPose(p0, p1, smoothStep(Mth.clamp(elapsedSec / 0.14F, 0.0F, 1.0F)));
        }

        // Ch.1 Beat 1 (0.14s -> 0.25s): Right Horizontal Opening Slash
        FrameTargets openREnd = dualFullBodyPose(-0.16F, -0.06F, 14.0F, -36.0F, 16.0F, -38.0F, 0.0F, -6.0F, 28.0F,
                -82.0F, -54.0F, -82.0F, 12.0F, 64.0F,
                -24.0F, -42.0F, 42.0F, 22.0F, 22.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        if (elapsedSec <= 0.25F) {
            float u = easeOutCubic(Mth.clamp((elapsedSec - 0.14F) / 0.11F, 0.0F, 1.0F));
            return mixSwordPose(p1, openREnd, u);
        }

        // Ch.1 Beat 2 (0.25s -> 0.36s): Left Uppercut Rising Slash
        FrameTargets openLStart = dualFullBodyPose(-0.16F, -0.06F, 14.0F, -36.0F, 16.0F, -38.0F, 0.0F, -6.0F, 28.0F,
                -68.0F, -38.0F, -48.0F, 18.0F, 36.0F,
                -24.0F, -48.0F, 52.0F, 18.0F, 26.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets openLEnd = dualFullBodyPose(-0.04F, -0.06F, -4.0F, 32.0F, -6.0F, 36.0F, 0.0F, 4.0F, -26.0F,
                -110.0F, 44.0F, -56.0F, 16.0F, 32.0F,
                -138.0F, 48.0F, -46.0F, 14.0F, 18.0F,
                -20.0F, -10.0F, 22.0F, 18.0F, 12.0F, 16.0F);
        if (elapsedSec <= 0.36F) {
            float u = Mth.clamp((elapsedSec - 0.25F) / 0.11F, 0.0F, 1.0F);
            return smoothBeat(openREnd, openLStart, openLEnd, u, 0.16F);
        }

        // Ch.2 Beats 3-4 (0.36s -> 0.62s): Aerial Double Spin Jump (bodyPosY +2.8F, rootRotY 0 -> -360)
        FrameTargets airSpinStart = dualFullBodyPose(0.02F, -0.05F, 8.0F, 0.0F, 10.0F, 0.0F, 0.0F, -2.0F, 0.0F,
                -86.0F, 56.0F, -88.0F, 10.0F, 64.0F,
                -86.0F, -56.0F, 88.0F, 10.0F, 64.0F,
                -30.0F, -12.0F, 40.0F, 18.0F, 12.0F, 26.0F);
        FrameTargets airSpinEnd = dualFullBodyPose(-0.04F, -0.05F, -6.0F, 0.0F, -8.0F, 0.0F, 0.0F, 4.0F, 0.0F,
                -142.0F, -46.0F, -40.0F, 14.0F, 18.0F,
                -142.0F, 46.0F, 40.0F, 14.0F, 18.0F,
                -18.0F, -10.0F, 22.0F, 16.0F, 12.0F, 16.0F);
        airSpinEnd.rootRotY = radians(-360.0F);
        if (elapsedSec <= 0.62F) {
            float u = Mth.clamp((elapsedSec - 0.36F) / 0.26F, 0.0F, 1.0F);
            FrameTargets t = smoothBeat(openLEnd, airSpinStart, airSpinEnd, u, 0.14F);
            t.rootRotY = lerpDeg(0.0F, -360.0F, easeOutCubic(u));
            t.bodyPosY += Mth.sin(u * Mth.PI) * 2.8F;
            return t;
        }

        // Ch.2 Beats 5-6 (0.62s -> 0.76s): Downward Twin X-Slash
        FrameTargets xDownStart = dualFullBodyPose(-0.08F, -0.06F, 6.0F, 0.0F, 6.0F, 0.0F, 0.0F, -2.0F, 0.0F,
                -140.0F, -44.0F, -42.0F, 14.0F, 20.0F,
                -140.0F, 44.0F, 42.0F, 14.0F, 20.0F,
                -24.0F, -12.0F, 28.0F, 20.0F, 12.0F, 18.0F);
        xDownStart.rootRotY = radians(-360.0F);
        FrameTargets xDownEnd = dualFullBodyPose(-0.20F, -0.08F, 20.0F, 0.0F, 18.0F, 0.0F, 0.0F, -10.0F, 0.0F,
                -22.0F, 44.0F, -46.0F, 14.0F, 42.0F,
                -22.0F, -44.0F, 46.0F, 14.0F, 42.0F,
                -30.0F, -12.0F, 34.0F, 26.0F, 12.0F, 20.0F);
        xDownEnd.rootRotY = radians(-360.0F);
        if (elapsedSec <= 0.76F) {
            float u = Mth.clamp((elapsedSec - 0.62F) / 0.14F, 0.0F, 1.0F);
            return smoothBeat(airSpinEnd, xDownStart, xDownEnd, u, 0.14F);
        }

        // Ch.2 Beats 7-8 (0.76s -> 0.90s): Upward Twin X-Slash
        FrameTargets xUpStart = dualFullBodyPose(-0.18F, -0.08F, 16.0F, 0.0F, 14.0F, 0.0F, 0.0F, -8.0F, 0.0F,
                -24.0F, 48.0F, 48.0F, 16.0F, 24.0F,
                -24.0F, -48.0F, -48.0F, 16.0F, 24.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        xUpStart.rootRotY = radians(-360.0F);
        FrameTargets xUpEnd = dualFullBodyPose(0.04F, -0.04F, -10.0F, 0.0F, -12.0F, 0.0F, 0.0F, 6.0F, 0.0F,
                -138.0F, -48.0F, 46.0F, 16.0F, 18.0F,
                -138.0F, 48.0F, -46.0F, 16.0F, 18.0F,
                -18.0F, -10.0F, 22.0F, 18.0F, 10.0F, 14.0F);
        xUpEnd.rootRotY = radians(-360.0F);
        if (elapsedSec <= 0.90F) {
            float u = Mth.clamp((elapsedSec - 0.76F) / 0.14F, 0.0F, 1.0F);
            return smoothBeat(xDownEnd, xUpStart, xUpEnd, u, 0.16F);
        }

        // Ch.3 Beats 9-10 (0.90s -> 1.09s): Split Diagonals & Reverse-Grip X
        FrameTargets splitStart = dualFullBodyPose(-0.14F, -0.06F, 12.0F, 38.0F, 14.0F, 40.0F, 0.0F, -4.0F, -30.0F,
                -122.0F, 50.0F, -44.0F, 12.0F, 34.0F,
                -36.0F, -36.0F, 30.0F, 22.0F, 24.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        splitStart.rootRotY = radians(-360.0F);
        FrameTargets splitEnd = dualFullBodyPose(-0.16F, -0.08F, 14.0F, -38.0F, 16.0F, -40.0F, 0.0F, -4.0F, 30.0F,
                -34.0F, -48.0F, -42.0F, 14.0F, 46.0F,
                -122.0F, -48.0F, 44.0F, 12.0F, 34.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        splitEnd.rootRotY = radians(-360.0F);
        if (elapsedSec <= 1.09F) {
            float u = Mth.clamp((elapsedSec - 0.90F) / 0.19F, 0.0F, 1.0F);
            return smoothBeat(xUpEnd, splitStart, splitEnd, u, 0.16F);
        }

        // Ch.3 Beat 11 (1.09s -> 1.28s): Corkscrew 360 Spin Roll (rootRotY -360 -> -720 + dynamic roll bank)
        FrameTargets corkStart = dualFullBodyPose(-0.08F, -0.06F, 12.0F, 0.0F, 14.0F, 0.0F, 0.0F, -4.0F, 0.0F,
                -88.0F, 54.0F, -84.0F, 12.0F, 62.0F,
                -88.0F, -54.0F, 84.0F, 12.0F, 62.0F,
                -26.0F, -12.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        corkStart.rootRotY = radians(-360.0F);
        FrameTargets corkEnd = dualFullBodyPose(-0.14F, -0.06F, 12.0F, 36.0F, 14.0F, 38.0F, 0.0F, -4.0F, -28.0F,
                -118.0F, 48.0F, -42.0F, 12.0F, 36.0F,
                -42.0F, -32.0F, 22.0F, 24.0F, 20.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        corkEnd.rootRotY = radians(-720.0F);
        if (elapsedSec <= 1.28F) {
            float u = Mth.clamp((elapsedSec - 1.09F) / 0.19F, 0.0F, 1.0F);
            FrameTargets t = smoothBeat(splitEnd, corkStart, corkEnd, u, 0.14F);
            t.rootRotY = lerpDeg(-360.0F, -720.0F, easeOutCubic(u));
            t.chestRotZ += radians(Mth.sin(u * Mth.PI) * 14.0F);
            t.torsoRotZ += radians(Mth.sin(u * Mth.PI) * 8.0F);
            t.bodyPosY += Mth.sin(u * Mth.PI) * 1.4F;
            return t;
        }

        // Ch.3 Beats 12-14 (1.28s -> 1.74s): Rising Flurry (3 rapid high-velocity alternating beats)
        FrameTargets f12Start = dualFullBodyPose(-0.15F, -0.06F, 14.0F, 38.0F, 16.0F, 40.0F, 0.0F, -4.0F, -28.0F,
                -118.0F, 48.0F, -42.0F, 12.0F, 36.0F,
                -42.0F, -32.0F, 22.0F, 24.0F, 20.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        f12Start.rootRotY = radians(-720.0F);
        FrameTargets f12End = dualFullBodyPose(-0.16F, -0.08F, 14.0F, -38.0F, 16.0F, -40.0F, 0.0F, -4.0F, 28.0F,
                -32.0F, -48.0F, -42.0F, 14.0F, 46.0F,
                -116.0F, 36.0F, 28.0F, 18.0F, 22.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        f12End.rootRotY = radians(-720.0F);

        FrameTargets f13Start = dualFullBodyPose(-0.16F, -0.08F, 14.0F, -38.0F, 16.0F, -40.0F, 0.0F, -4.0F, 28.0F,
                -42.0F, 32.0F, -22.0F, 24.0F, 20.0F,
                -122.0F, -48.0F, 42.0F, 12.0F, 36.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        f13Start.rootRotY = radians(-720.0F);
        FrameTargets f13End = dualFullBodyPose(-0.14F, -0.08F, 12.0F, 38.0F, 14.0F, 40.0F, 0.0F, -2.0F, -30.0F,
                -114.0F, -36.0F, -28.0F, 18.0F, 22.0F,
                -30.0F, 48.0F, 42.0F, 14.0F, 46.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        f13End.rootRotY = radians(-720.0F);

        FrameTargets f14Start = dualFullBodyPose(-0.08F, -0.06F, 8.0F, 40.0F, 10.0F, 42.0F, 0.0F, -2.0F, -32.0F,
                -144.0F, 44.0F, -46.0F, 12.0F, 24.0F,
                -46.0F, -32.0F, 24.0F, 24.0F, 22.0F,
                -26.0F, -12.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        f14Start.rootRotY = radians(-720.0F);
        FrameTargets f14End = dualFullBodyPose(-0.20F, -0.08F, 18.0F, -36.0F, 18.0F, -38.0F, 0.0F, -8.0F, 28.0F,
                -24.0F, -48.0F, -44.0F, 14.0F, 44.0F,
                -88.0F, -54.0F, 82.0F, 12.0F, 56.0F,
                -30.0F, -12.0F, 34.0F, 26.0F, 12.0F, 20.0F);
        f14End.rootRotY = radians(-720.0F);

        if (elapsedSec <= 1.74F) {
            float beatDur = (1.74F - 1.28F) / 3.0F;
            float rel = Math.max(0.0F, elapsedSec - 1.28F);
            int k = Mth.clamp((int) (rel / beatDur), 0, 2);
            float u = Mth.clamp((rel - k * beatDur) / beatDur, 0.0F, 1.0F);
            return switch (k) {
                case 0 -> smoothBeat(corkEnd, f12Start, f12End, u, 0.16F);
                case 1 -> smoothBeat(f12End, f13Start, f13End, u, 0.16F);
                default -> smoothBeat(f13End, f14Start, f14End, u, 0.16F);
            };
        }

        // Ch.3 Hit 15 (1.74s -> 1.92s): Left Wide Guard-Break Sweep + Right Deep Pullback for Piercing Thrust
        FrameTargets c3Hit15Start = dualFullBodyPose(-0.18F, -0.08F, 16.0F, -34.0F, 16.0F, -36.0F, 0.0F, -6.0F, 28.0F,
                18.0F, -32.0F, 18.0F, 58.0F, 22.0F,
                -86.0F, -56.0F, 86.0F, 12.0F, 62.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        c3Hit15Start.rootRotY = radians(-720.0F);
        FrameTargets c3Hit15End = dualFullBodyPose(-0.18F, -0.08F, 16.0F, 44.0F, 18.0F, 46.0F, 0.0F, -8.0F, -38.0F,
                30.0F, -28.0F, 14.0F, 74.0F, 18.0F,
                -86.0F, 54.0F, 86.0F, 12.0F, 62.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        c3Hit15End.rootRotY = radians(-720.0F);
        if (elapsedSec <= 1.92F) {
            float u = Mth.clamp((elapsedSec - 1.74F) / 0.18F, 0.0F, 1.0F);
            return smoothBeat(f14End, c3Hit15Start, c3Hit15End, u, 0.16F);
        }

        // Ch.4 Hit 16 Finale (1.92s -> 2.12s): Gleam Eyes Simultaneous Overhead Dual-Blade Converging Cleave -> Zanshin Hold
        FrameTargets finChamber = dualFullBodyPose(0.08F, -0.04F, -6.0F, 0.0F, -8.0F, 0.0F, 0.0F, 4.0F, 0.0F,
                -152.0F, -18.0F, -22.0F, 14.0F, 16.0F,
                -152.0F, 18.0F, 22.0F, 14.0F, 16.0F,
                -20.0F, -10.0F, 26.0F, 18.0F, 10.0F, 22.0F);
        finChamber.rootRotY = radians(-720.0F);
        FrameTargets finCleave = dualFullBodyPose(-0.22F, -0.16F, 22.0F, 0.0F, 16.0F, 0.0F, 0.0F, -12.0F, 0.0F,
                -42.0F, -24.0F, -18.0F, 14.0F, 48.0F,
                -42.0F, 24.0F, 18.0F, 14.0F, 48.0F,
                -34.0F, -10.0F, 36.0F, 28.0F, 10.0F, 22.0F);
        finCleave.rootRotY = radians(-720.0F);
        if (elapsedSec < 1.96F) {
            float u = smoothStep(Mth.clamp((elapsedSec - 1.92F) / 0.04F, 0.0F, 1.0F));
            return mixSwordPose(c3Hit15End, finChamber, u);
        }
        if (elapsedSec < 2.12F) {
            float u = easeOutCubic(Mth.clamp((elapsedSec - 1.96F) / 0.16F, 0.0F, 1.0F));
            return mixSwordPose(finChamber, finCleave, u);
        }
        return finCleave;
    }

    private static FrameTargets starburstStreamFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return starburstStreamFullBodyTargetsBySeconds(clamped * 0.15F);
        if (phase == SkillPhase.ACTIVE_MOTION) return starburstStreamFullBodyTargetsBySeconds(0.15F + clamped * 1.90F);
        return starburstStreamFullBodyTargetsBySeconds(2.05F + clamped * 0.90F);
    }

    /**
     * Full 14-Joint 5-Chapter Canon Choreography for The Eclipse (27 Hits, total 3.40s = 68 ticks):
     * - Ch.1 (0.00s -> 0.30s): Hollow Kirito Deep Dual-Blade Crouch Coil (low center of gravity, blades drawn back)
     * - Ch.2 (0.30s -> 0.85s): Blistering Opening Assault (Hits 1-6 @ 0.10s)
     * - Ch.3 (0.85s -> 1.65s): Twin Corona Aerial Whirlwind (Hits 7-14 @ 0.10s, 720-deg double spin carving sphere)
     * - Ch.4 (1.65s -> 2.60s): Accelerated Eclipse Vortex + Guard-Break Wide Sweep (Hits 15-26, third 360-deg spin -> -1080)
     * - Ch.5 (2.60s -> 3.40s): Hit 27 Total Eclipse Corona Twin Cross-Thrust Lunge (peak at 2.75s = tick 49) & Strict Hold
     */
    static FrameTargets theEclipseFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets p0 = dualFullBodyPose(-0.04F, 0.0F, 4.0F, 0.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -58.0F, -22.0F, 0.0F, 18.0F, 26.0F,
                -58.0F, 22.0F, 0.0F, 18.0F, 26.0F,
                -14.0F, -10.0F, 18.0F, 14.0F, 10.0F, 14.0F);
        // Deep Hollow Kirito crouch coil
        FrameTargets pCoil = dualFullBodyPose(-0.26F, 0.0F, 24.0F, 28.0F, 22.0F, 30.0F, 0.0F, -10.0F, -22.0F,
                -42.0F, 52.0F, -62.0F, 22.0F, 48.0F,
                -42.0F, -52.0F, 62.0F, 22.0F, 48.0F,
                -38.0F, -14.0F, 44.0F, 32.0F, 14.0F, 24.0F);
        if (elapsedSec <= 0.30F) {
            return mixSwordPose(p0, pCoil, smoothStep(Mth.clamp(elapsedSec / 0.30F, 0.0F, 1.0F)));
        }

        // Ch.2 (0.30s -> 0.85s): Hits 1-6 Blistering Opening Cross Flurry (3 uniform 2-hit cycles)
        FrameTargets c2aStart = dualFullBodyPose(-0.20F, -0.06F, 18.0F, 38.0F, 20.0F, 40.0F, 0.0F, -8.0F, -30.0F,
                -92.0F, 56.0F, -80.0F, 12.0F, 58.0F,
                -38.0F, -34.0F, 26.0F, 24.0F, 22.0F,
                -30.0F, -12.0F, 34.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets c2aEnd = dualFullBodyPose(-0.18F, -0.06F, 16.0F, -38.0F, 18.0F, -40.0F, 0.0F, -6.0F, 30.0F,
                -84.0F, -54.0F, -80.0F, 12.0F, 64.0F,
                -118.0F, 46.0F, -44.0F, 16.0F, 28.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets c2bStart = dualFullBodyPose(-0.08F, -0.06F, 8.0F, 0.0F, 10.0F, 0.0F, 0.0F, -2.0F, 0.0F,
                -142.0F, -44.0F, -40.0F, 14.0F, 20.0F,
                -142.0F, 44.0F, 40.0F, 14.0F, 20.0F,
                -24.0F, -12.0F, 28.0F, 20.0F, 12.0F, 18.0F);
        FrameTargets c2bEnd = dualFullBodyPose(-0.22F, -0.08F, 20.0F, 0.0F, 18.0F, 0.0F, 0.0F, -10.0F, 0.0F,
                -20.0F, 46.0F, -46.0F, 14.0F, 44.0F,
                -20.0F, -46.0F, 46.0F, 14.0F, 44.0F,
                -30.0F, -12.0F, 34.0F, 26.0F, 12.0F, 20.0F);
        FrameTargets c2cStart = dualFullBodyPose(-0.18F, -0.08F, 16.0F, 36.0F, 16.0F, 38.0F, 0.0F, -6.0F, -28.0F,
                -30.0F, 48.0F, 48.0F, 16.0F, 24.0F,
                -124.0F, -48.0F, 44.0F, 12.0F, 34.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        FrameTargets c2cEnd = dualFullBodyPose(-0.02F, -0.04F, -4.0F, -36.0F, -6.0F, -38.0F, 0.0F, 4.0F, 28.0F,
                -136.0F, -48.0F, 46.0F, 14.0F, 20.0F,
                -32.0F, -48.0F, -42.0F, 16.0F, 44.0F,
                -20.0F, -10.0F, 24.0F, 18.0F, 10.0F, 14.0F);
        if (elapsedSec <= 0.85F) {
            float rel = Math.max(0.0F, elapsedSec - 0.30F);
            float beatDur = 0.55F / 3.0F;
            int k = Mth.clamp((int) (rel / beatDur), 0, 2);
            float u = Mth.clamp((rel - k * beatDur) / beatDur, 0.0F, 1.0F);
            return switch (k) {
                case 0 -> smoothBeat(pCoil, c2aStart, c2aEnd, u, 0.15F);
                case 1 -> smoothBeat(c2aEnd, c2bStart, c2bEnd, u, 0.15F);
                default -> smoothBeat(c2bEnd, c2cStart, c2cEnd, u, 0.15F);
            };
        }

        // Ch.3 (0.85s -> 1.65s): Twin Corona Aerial Whirlwind (Hits 7-14: 2 continuous 360-deg spins -> -720 deg, hovering +2.4F)
        FrameTargets whirlAStart = dualFullBodyPose(0.08F, -0.04F, 10.0F, 0.0F, 12.0F, 0.0F, 0.0F, -2.0F, 0.0F,
                -88.0F, 58.0F, -88.0F, 10.0F, 64.0F,
                -88.0F, -58.0F, 88.0F, 10.0F, 64.0F,
                -26.0F, -12.0F, 34.0F, 18.0F, 12.0F, 24.0F);
        FrameTargets whirlAEnd = dualFullBodyPose(0.08F, -0.04F, -4.0F, 0.0F, -6.0F, 0.0F, 0.0F, 4.0F, 0.0F,
                -132.0F, -50.0F, -44.0F, 14.0F, 22.0F,
                -132.0F, 50.0F, 44.0F, 14.0F, 22.0F,
                -20.0F, -10.0F, 24.0F, 18.0F, 12.0F, 16.0F);
        whirlAEnd.rootRotY = radians(-360.0F);
        if (elapsedSec <= 1.25F) {
            float u = Mth.clamp((elapsedSec - 0.85F) / 0.40F, 0.0F, 1.0F);
            FrameTargets t = smoothBeat(c2cEnd, whirlAStart, whirlAEnd, u, 0.14F);
            t.rootRotY = lerpDeg(0.0F, -360.0F, easeInOutQuad(u));
            t.bodyPosY += Mth.sin(u * Mth.PI) * 2.4F;
            t.chestRotZ += radians(Mth.sin(u * Mth.PI) * 10.0F);
            return t;
        }

        FrameTargets whirlBStart = dualFullBodyPose(0.04F, -0.06F, 12.0F, 26.0F, 14.0F, 28.0F, 0.0F, -4.0F, -20.0F,
                -90.0F, 56.0F, -86.0F, 12.0F, 62.0F,
                -42.0F, -52.0F, 68.0F, 14.0F, 44.0F,
                -26.0F, -12.0F, 32.0F, 20.0F, 12.0F, 20.0F);
        whirlBStart.rootRotY = radians(-360.0F);
        FrameTargets whirlBEnd = dualFullBodyPose(-0.14F, -0.06F, 14.0F, -38.0F, 16.0F, -40.0F, 0.0F, -4.0F, 28.0F,
                -34.0F, -48.0F, -42.0F, 14.0F, 46.0F,
                -122.0F, 46.0F, 42.0F, 14.0F, 30.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        whirlBEnd.rootRotY = radians(-720.0F);
        if (elapsedSec <= 1.65F) {
            float u = Mth.clamp((elapsedSec - 1.25F) / 0.40F, 0.0F, 1.0F);
            FrameTargets t = smoothBeat(whirlAEnd, whirlBStart, whirlBEnd, u, 0.14F);
            t.rootRotY = lerpDeg(-360.0F, -720.0F, easeOutCubic(u));
            t.bodyPosY += Mth.sin(u * Mth.PI) * 1.9F;
            t.chestRotZ -= radians(Mth.sin(u * Mth.PI) * 12.0F);
            return t;
        }

        // Ch.4 (1.65s -> 2.60s): Third Corkscrew (-720 -> -1080) + Hyper Corona Cross Flurry + Hit 26 Wide Sweep
        FrameTargets c4CorkStart = dualFullBodyPose(-0.10F, -0.06F, 12.0F, 0.0F, 14.0F, 0.0F, 0.0F, -4.0F, 0.0F,
                -88.0F, 54.0F, -84.0F, 12.0F, 62.0F,
                -88.0F, -54.0F, 84.0F, 12.0F, 62.0F,
                -26.0F, -12.0F, 30.0F, 22.0F, 12.0F, 18.0F);
        c4CorkStart.rootRotY = radians(-720.0F);
        FrameTargets c4CorkEnd = dualFullBodyPose(-0.16F, -0.08F, 16.0F, 40.0F, 18.0F, 42.0F, 0.0F, -6.0F, -30.0F,
                -118.0F, 48.0F, -42.0F, 12.0F, 36.0F,
                -38.0F, -36.0F, 24.0F, 24.0F, 22.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        c4CorkEnd.rootRotY = radians(-1080.0F);
        if (elapsedSec <= 2.02F) {
            float u = Mth.clamp((elapsedSec - 1.65F) / 0.37F, 0.0F, 1.0F);
            FrameTargets t = smoothBeat(whirlBEnd, c4CorkStart, c4CorkEnd, u, 0.14F);
            t.rootRotY = lerpDeg(-720.0F, -1080.0F, easeOutCubic(u));
            t.bodyPosY += Mth.sin(u * Mth.PI) * 1.2F;
            return t;
        }

        FrameTargets c4FlurryEnd = dualFullBodyPose(-0.18F, -0.08F, 16.0F, -42.0F, 18.0F, -44.0F, 0.0F, -6.0F, 32.0F,
                -28.0F, -50.0F, -44.0F, 14.0F, 46.0F,
                -126.0F, 44.0F, 44.0F, 14.0F, 32.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        c4FlurryEnd.rootRotY = radians(-1080.0F);
        if (elapsedSec <= 2.32F) {
            float u = Mth.clamp((elapsedSec - 2.02F) / 0.30F, 0.0F, 1.0F);
            return smoothBeat(c4CorkEnd, c4CorkEnd, c4FlurryEnd, u, 0.16F);
        }

        // Hit 26 Wide Dual Guard-Break Sweep -> Twin Cross Pullback for Hit 27 Finale (2.32s -> 2.60s)
        FrameTargets c4WideStart = dualFullBodyPose(-0.18F, -0.08F, 16.0F, 0.0F, 16.0F, 0.0F, 0.0F, -8.0F, 0.0F,
                -84.0F, 22.0F, -24.0F, 16.0F, 34.0F,
                -84.0F, -22.0F, 24.0F, 16.0F, 34.0F,
                -30.0F, -12.0F, 34.0F, 26.0F, 12.0F, 20.0F);
        c4WideStart.rootRotY = radians(-1080.0F);
        FrameTargets c4WideEnd = dualFullBodyPose(-0.20F, -0.06F, 18.0F, 0.0F, 18.0F, 0.0F, 0.0F, -10.0F, 0.0F,
                -74.0F, -58.0F, -78.0F, 18.0F, 46.0F,
                -74.0F, 58.0F, 78.0F, 18.0F, 46.0F,
                -32.0F, -12.0F, 36.0F, 28.0F, 12.0F, 22.0F);
        c4WideEnd.rootRotY = radians(-1080.0F);
        if (elapsedSec <= 2.60F) {
            float u = Mth.clamp((elapsedSec - 2.32F) / 0.28F, 0.0F, 1.0F);
            return smoothBeat(c4FlurryEnd, c4WideStart, c4WideEnd, u, 0.16F);
        }

        // Ch.5 Hit 27 Total Eclipse Finale (2.60s -> 2.75s): Synchronized Twin Cross-Thrust Lunge -> Strict Hold (2.75s -> 3.40s)
        FrameTargets finThrust = dualFullBodyPose(-0.24F, -0.20F, 26.0F, 0.0F, 18.0F, 0.0F, 0.0F, -14.0F, 0.0F,
                -88.0F, 8.0F, -12.0F, 5.0F, 68.0F,
                -88.0F, -8.0F, 12.0F, 5.0F, 68.0F,
                -38.0F, -10.0F, 40.0F, 32.0F, 10.0F, 22.0F);
        finThrust.rootRotY = radians(-1080.0F);
        if (elapsedSec < 2.75F) {
            float u = easeOutCubic(Mth.clamp((elapsedSec - 2.60F) / 0.15F, 0.0F, 1.0F));
            return mixSwordPose(c4WideEnd, finThrust, u);
        }
        return finThrust;
    }

    private static FrameTargets theEclipseFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return theEclipseFullBodyTargetsBySeconds(clamped * 0.30F);
        if (phase == SkillPhase.ACTIVE_MOTION) return theEclipseFullBodyTargetsBySeconds(0.30F + clamped * 2.50F);
        return theEclipseFullBodyTargetsBySeconds(2.80F + clamped * 1.30F);
    }

    /**
     * Full 14-Joint Real-Time Animation Table for Double Circular (25 ticks = 1.25s, Dual Blades):
     * - Pre-Motion  (0.00s -> 0.20s): Low crouched bullet-dash coil; Right blade drawn low-back, Left blade tucked across flank.
     * - Active Hit1 (0.20s -> 0.56s): Bullet rush + sharp 360-deg counter-clockwise spin (rootRotY 0 -> -360 deg); Right Sword carves rising orange flame circle to break guard.
     * - Active Hit2 (0.56s -> 0.84s): Left Sword whips through broken guard in counter-circular piercing follow-through while Right Sword sweeps wide.
     * - Post-Motion (0.84s -> 1.25s): Athletic Dual-Blade landing hold (to 1.12s) & smooth return to Idle (1.12s -> 1.25s).
     */
    static FrameTargets doubleCircularFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets p0 = dualFullBodyPose(-0.04F, 0.0F, 4.0F, 0.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -56.0F, -20.0F, 0.0F, 18.0F, 26.0F,
                -56.0F, 20.0F, 0.0F, 18.0F, 26.0F,
                -14.0F, -10.0F, 18.0F, 14.0F, 10.0F, 14.0F);
        FrameTargets pCoil = dualFullBodyPose(-0.24F, 0.0F, 24.0F, 32.0F, 22.0F, 34.0F, 0.0F, -10.0F, -24.0F,
                -34.0F, 56.0F, -68.0F, 20.0F, 52.0F,
                -44.0F, -48.0F, 54.0F, 24.0F, 42.0F,
                -36.0F, -14.0F, 42.0F, 30.0F, 14.0F, 22.0F);
        if (elapsedSec <= 0.20F) {
            return mixSwordPose(p0, pCoil, smoothStep(Mth.clamp(elapsedSec / 0.20F, 0.0F, 1.0F)));
        }

        // Hit 1 (0.20s -> 0.56s): Bullet-Dash + 360-deg Counter-Clockwise Rising Circular Flame Slash (Right Sword leads)
        FrameTargets spinStart = dualFullBodyPose(-0.10F, -0.06F, 14.0F, 38.0F, 16.0F, 40.0F, 0.0F, -6.0F, -28.0F,
                -88.0F, 58.0F, -86.0F, 10.0F, 64.0F,
                -52.0F, -54.0F, 62.0F, 20.0F, 44.0F,
                -26.0F, -12.0F, 32.0F, 22.0F, 12.0F, 20.0F);
        FrameTargets spinEnd = dualFullBodyPose(-0.14F, -0.08F, 12.0F, -36.0F, 14.0F, -38.0F, 0.0F, -4.0F, 28.0F,
                -118.0F, -56.0F, -68.0F, 12.0F, 56.0F,
                -68.0F, -58.0F, 78.0F, 16.0F, 54.0F,
                -28.0F, -12.0F, 32.0F, 24.0F, 12.0F, 18.0F);
        spinEnd.rootRotY = radians(-360.0F);
        if (elapsedSec <= 0.56F) {
            float u = Mth.clamp((elapsedSec - 0.20F) / 0.36F, 0.0F, 1.0F);
            FrameTargets t = smoothBeat(pCoil, spinStart, spinEnd, u, 0.14F);
            t.rootRotY = lerpDeg(0.0F, -360.0F, easeInOutQuad(u));
            t.bodyPosY += Mth.sin(u * Mth.PI) * 0.65F;
            t.chestRotZ += radians(Mth.sin(u * Mth.PI) * 14.0F);
            return t;
        }

        // Hit 2 (0.56s -> 0.84s): Left-Sword Counter-Circular Piercing Follow-Through + Wide Right-Sword Balance Sweep
        FrameTargets hit2Start = dualFullBodyPose(-0.16F, -0.08F, 16.0F, -38.0F, 18.0F, -40.0F, 0.0F, -6.0F, 30.0F,
                -74.0F, 42.0F, -56.0F, 14.0F, 48.0F,
                -92.0F, -62.0F, 86.0F, 12.0F, 64.0F,
                -30.0F, -12.0F, 34.0F, 24.0F, 12.0F, 20.0F);
        hit2Start.rootRotY = radians(-360.0F);
        FrameTargets finFollow = dualFullBodyPose(-0.20F, -0.18F, 24.0F, 34.0F, 20.0F, 36.0F, 0.0F, -12.0F, -28.0F,
                -32.0F, 58.0F, -64.0F, 16.0F, 46.0F,
                -88.0F, 14.0F, 12.0F, 6.0F, 68.0F,
                -38.0F, -12.0F, 40.0F, 32.0F, 12.0F, 22.0F);
        finFollow.rootRotY = radians(-360.0F);
        if (elapsedSec < 0.84F) {
            float u = Mth.clamp((elapsedSec - 0.56F) / 0.28F, 0.0F, 1.0F);
            return smoothBeat(spinEnd, hit2Start, finFollow, u, 0.18F);
        }
        return finFollow;
    }

    private static FrameTargets doubleCircularFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return doubleCircularFullBodyTargetsBySeconds(clamped * 0.20F);
        if (phase == SkillPhase.ACTIVE_MOTION) return doubleCircularFullBodyTargetsBySeconds(0.20F + clamped * 0.70F);
        return doubleCircularFullBodyTargetsBySeconds(0.90F + clamped * 0.35F);
    }

    static FrameTargets mixSwordPose(FrameTargets a, FrameTargets b, float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        FrameTargets t = new FrameTargets();
        t.bodyPosY = Mth.lerp(p, a.bodyPosY, b.bodyPosY);
        t.bodyPosZ = Mth.lerp(p, a.bodyPosZ, b.bodyPosZ);
        t.rootRotY = Mth.lerp(p, a.rootRotY, b.rootRotY);
        t.torsoRotX = Mth.lerp(p, a.torsoRotX, b.torsoRotX);
        t.torsoRotY = Mth.lerp(p, a.torsoRotY, b.torsoRotY);
        t.torsoRotZ = Mth.lerp(p, a.torsoRotZ, b.torsoRotZ);
        t.chestRotX = Mth.lerp(p, a.chestRotX, b.chestRotX);
        t.chestRotY = Mth.lerp(p, a.chestRotY, b.chestRotY);
        t.chestRotZ = Mth.lerp(p, a.chestRotZ, b.chestRotZ);
        t.rShoulderRotX = Mth.lerp(p, a.rShoulderRotX, b.rShoulderRotX);
        t.rShoulderRotY = Mth.lerp(p, a.rShoulderRotY, b.rShoulderRotY);
        t.rShoulderRotZ = Mth.lerp(p, a.rShoulderRotZ, b.rShoulderRotZ);
        t.hasExplicitChestAndShoulder = a.hasExplicitChestAndShoulder || b.hasExplicitChestAndShoulder;
        t.hasExplicitHorizontalSwing = a.hasExplicitHorizontalSwing || b.hasExplicitHorizontalSwing;
        t.hasExplicitDualArmSwing = a.hasExplicitDualArmSwing || b.hasExplicitDualArmSwing;
        t.suppressSupportGrip = a.suppressSupportGrip || b.suppressSupportGrip;
        t.headRotX = Mth.lerp(p, a.headRotX, b.headRotX);
        t.headRotY = Mth.lerp(p, a.headRotY, b.headRotY);
        t.rArmRotX = Mth.lerp(p, a.rArmRotX, b.rArmRotX);
        t.rArmRotY = Mth.lerp(p, a.rArmRotY, b.rArmRotY);
        t.rArmRotZ = Mth.lerp(p, a.rArmRotZ, b.rArmRotZ);
        t.rightElbowOverride = Mth.lerp(p, Math.max(0.0F, a.rightElbowOverride), Math.max(0.0F, b.rightElbowOverride));
        t.rItemRotX = Mth.lerp(p, a.rItemRotX, b.rItemRotX);
        t.rItemRotY = Mth.lerp(p, a.rItemRotY, b.rItemRotY);
        t.rItemRotZ = Mth.lerp(p, a.rItemRotZ, b.rItemRotZ);
        t.lArmRotX = Mth.lerp(p, a.lArmRotX, b.lArmRotX);
        t.lArmRotY = Mth.lerp(p, a.lArmRotY, b.lArmRotY);
        t.lArmRotZ = Mth.lerp(p, a.lArmRotZ, b.lArmRotZ);
        t.leftElbowOverride = Mth.lerp(p, Math.max(0.0F, a.leftElbowOverride), Math.max(0.0F, b.leftElbowOverride));
        t.lItemRotX = Mth.lerp(p, a.lItemRotX, b.lItemRotX);
        t.lItemRotY = Mth.lerp(p, a.lItemRotY, b.lItemRotY);
        t.lItemRotZ = Mth.lerp(p, a.lItemRotZ, b.lItemRotZ);
        t.rLegRotX = Mth.lerp(p, a.rLegRotX, b.rLegRotX);
        t.rLegRotY = Mth.lerp(p, a.rLegRotY, b.rLegRotY);
        t.rLegRotZ = Mth.lerp(p, a.rLegRotZ, b.rLegRotZ);
        t.lLegRotX = Mth.lerp(p, a.lLegRotX, b.lLegRotX);
        t.lLegRotY = Mth.lerp(p, a.lLegRotY, b.lLegRotY);
        t.lLegRotZ = Mth.lerp(p, a.lLegRotZ, b.lLegRotZ);
        if (a.rightKneeOverride >= 0.0F || b.rightKneeOverride >= 0.0F) {
            t.rightKneeOverride = Mth.lerp(p, Math.max(0.0F, a.rightKneeOverride), Math.max(0.0F, b.rightKneeOverride));
        }
        if (a.leftKneeOverride >= 0.0F || b.leftKneeOverride >= 0.0F) {
            t.leftKneeOverride = Mth.lerp(p, Math.max(0.0F, a.leftKneeOverride), Math.max(0.0F, b.leftKneeOverride));
        }
        return t;
    }

    /** Re-chamber continuously before a stroke which cannot start at the preceding stroke's endpoint. */
    private static FrameTargets rechamberedStroke(FrameTargets previous, FrameTargets chamber, FrameTargets end,
                                                  float tick, float duration, float chamberTicks) {
        if (tick < chamberTicks) return mixSwordPose(previous, chamber, smoothStep(tick / chamberTicks));
        return mixSwordPose(chamber, end, (tick - chamberTicks) / (duration - chamberTicks));
    }

    private static FrameTargets oneHandedActivePose(String id, float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        return switch (id) {
            case "slant" -> slantFullBodyTargets(SkillPhase.ACTIVE_MOTION, p);
            case "vertical_arc" -> verticalArcFullBodyTargets(SkillPhase.ACTIVE_MOTION, p);
            case "horizontal_arc" -> horizontalArcFullBodyTargets(SkillPhase.ACTIVE_MOTION, p);
            case "savage_fulcrum" -> {
                FrameTargets top = swordPose(-10, -12, -160, -15, 35, 15, 0, 35, -0.6F);
                FrameTargets left = swordPose(18, 22, -30, 50, 35, 15, 30, 35, -1.3F);
                FrameTargets right = swordPose(15, -25, -85, -55, -90, 12, 65, -90, -1.3F);
                FrameTargets cleaveTop = swordPose(-12, 0, -160, 0, 0, 12, 0, 0, -0.6F);
                FrameTargets bottom = swordPose(28, 0, -15, 0, 0, 15, 35, 0, -1.8F);
                float tick = p * 17.0F;
                if (tick <= 5.0F) yield mixSwordPose(top, left, tick / 5.0F);
                if (tick <= 10.0F) yield mixSwordPose(left, right, (tick - 5.0F) / 5.0F);
                yield rechamberedStroke(right, cleaveTop, bottom, tick - 10.0F, 7.0F, 0.75F);
            }
            case "horizontal_square" -> {
                FrameTargets preChamber = horizontalSquarePose(8, -40, -85, 70, 12, 75, 90, -0.8F);
                FrameTargets hit1End = horizontalSquarePose(10, 40, -85, -75, 10, 75, 90, -0.9F);
                FrameTargets hit2Start = horizontalSquarePose(10, 40, -82, -75, 10, 75, -90, -0.9F);
                FrameTargets hit2End = horizontalSquarePose(10, -40, -82, 70, 10, 75, -90, -0.8F);
                FrameTargets hit3Start = horizontalSquarePose(10, -40, -85, 60, 10, 75, 90, -0.9F);
                FrameTargets hit3End = horizontalSquarePose(10, 40, -85, -75, 10, 75, 90, -0.9F);
                FrameTargets hit4Start = horizontalSquarePose(16, 45, -85, -80, 10, 75, -90, -1.0F);
                FrameTargets hit4End = horizontalSquarePose(16, -50, -85, 75, 10, 75, -90, -1.1F);
                float tick = p * 16.0F;
                if (tick <= 4.0F) {
                    yield mixSwordPose(preChamber, hit1End, tick / 4.0F);
                }
                if (tick <= 8.0F) {
                    yield rechamberedStroke(hit1End, hit2Start, hit2End, tick - 4.0F, 4.0F, 0.60F);
                }
                if (tick < 12.0F) {
                    float local = tick - 8.0F;
                    FrameTargets t = rechamberedStroke(hit2End, hit3Start, hit3End, local, 4.0F, 0.60F);
                    t.rootRotY = Mth.lerp(smoothStep(local / 4.0F), 0.0F, Mth.TWO_PI);
                    yield t;
                }
                yield rechamberedStroke(hit3End, hit4Start, hit4End, tick - 12.0F, 4.0F, 0.60F);
            }
            case "vertical_square" -> {
                FrameTargets bottom = swordPose(22, 0, -25, 0, 0, 12, 30, 0, -1.2F);
                FrameTargets left = swordPose(6, 20, -90, 45, -45, 12, 35, -45, -0.8F);
                FrameTargets top = swordPose(-10, 0, -155, 0, 0, 10, 10, 0, -0.4F);
                FrameTargets right = swordPose(6, -20, -90, -45, 45, 12, 35, 45, -0.8F);
                FrameTargets[] corners = {bottom, left, top, right, bottom};
                float cut = p * 4.0F;
                int edge = Math.min(3, (int) cut);
                yield mixSwordPose(corners[edge], corners[edge + 1], cut - edge);
            }
            case "sonic_leap" -> {
                FrameTargets top = swordPose(-10, 0, -160, 0, 0, 15, 0, 0, -1.0F);
                FrameTargets bottom = swordPose(28, 0, -15, 0, 0, 20, 30, 0, -2.0F);
                float tick = p * 9.0F;
                FrameTargets t = mixSwordPose(top, bottom, (tick - 3.0F) / 6.0F);
                if (tick < 3.0F) t.bodyPosY = Mth.lerp(tick / 3.0F, -1.0F, 1.2F);
                else t.bodyPosY = Mth.lerp((tick - 3.0F) / 6.0F, 1.2F, -2.0F);
                yield t;
            }
            case "vorpal_strike", "rage_spike" -> {
                // +28 -91 -5 +68 = 0 degrees: deep forward lunge while keeping Tool_R 100% horizontal and coaxial.
                FrameTargets t = swordPose(28, 0, -91, 0, 0, 5, 68, 0, -2.0F);
                t.headRotX = radians(-14);
                t.lArmRotX = radians(55);
                t.lArmRotY = radians(-20);
                t.rLegRotX = radians(-32);
                t.lLegRotX = radians(30);
                yield t;
            }
            default -> throw new IllegalArgumentException("Not a synchronized one-handed skill: " + id);
        };
    }

    /**
     * Full 14-Joint 11-Hit Real-Time Animation Table for Mother's Rosario (SAO II: ALO OSS — 43 ticks = 2.15s):
     * - PRE_MOTION (0.00s -> 0.25s, 5t): Low Zekken/Asuna rapier lunge coil, blade aimed straight ahead at right hip
     * - Arm 1 (0.25s -> 0.75s, Hits 1..5): 5 rapid diagonal thrusts Top-Right -> Bottom-Left tracing Cross Arm 1
     * - Arm 2 (0.75s -> 1.25s, Hits 6..10): 5 rapid orthogonal diagonal thrusts Top-Left -> Bottom-Right tracing Cross Arm 2
     * - Pullback Beat (1.25s -> 1.40s, ticks 20..22): Brief elastic recoil drawing hilt back while 10 Cross Stars converge
     * - Hit 11 Finale (1.40s -> 1.54s, ticks 23..24): Full-extension pass-through piercing lance straight through Cross center
     * - POST_MOTION Hold (1.54s -> 2.00s) & smooth fade (2.00s -> 2.15s)
     */
    static FrameTargets mothersRosarioFullBodyTargetsBySeconds(float elapsedSec) {
        FrameTargets idleRef = fullBodyPose(
                0.0F, 0.0F, 0.0F, 0.0F,
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -18.0F, 0.0F, 0.0F, 20.0F, 24.0F,
                -10.0F, 0.0F, -6.0F, 18.0F,
                0.0F, 0.0F, 6.0F,
                0.0F, 0.0F, 6.0F
        );
        FrameTargets preReady = fullBodyPose(
                -0.14F, 0.06F, 14.0F, 24.0F,
                12.0F, 20.0F, -6.0F, -10.0F, -36.0F,
                -52.0F, 14.0F, -8.0F, 34.0F, 66.0F,
                34.0F, -32.0F, -30.0F, 26.0F,
                -30.0F, -12.0F, 34.0F,
                28.0F, 14.0F, 24.0F
        );
        if (elapsedSec <= 0.25F) {
            float u = smoothStep(Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F));
            return mixSwordPose(idleRef, preReady, u);
        }

        // Hits 1..5 (0.25s -> 0.75s, 0.10s per thrust): Continuous Diagonal Arm 1 (Top-Left -> Bottom-Right)
        if (elapsedSec < 0.75F) {
            float u = Mth.clamp((elapsedSec - 0.25F) / 0.50F, 0.0F, 1.0F);
            FrameTargets arm1 = mothersRosarioArmPose(u, true);
            if (elapsedSec < 0.30F) {
                float entry = smoothStep(Mth.clamp((elapsedSec - 0.25F) / 0.05F, 0.0F, 1.0F));
                return mixSwordPose(preReady, arm1, entry);
            }
            return arm1;
        }

        FrameTargets arm1End = mothersRosarioArmPose(1.0F, true);

        // Hits 6..10 (0.75s -> 1.25s, 0.10s per thrust): Continuous Orthogonal Diagonal Arm 2 (Top-Right -> Bottom-Left)
        if (elapsedSec < 1.25F) {
            float u = Mth.clamp((elapsedSec - 0.75F) / 0.50F, 0.0F, 1.0F);
            FrameTargets arm2 = mothersRosarioArmPose(u, false);
            if (elapsedSec < 0.81F) {
                float crossBlend = smoothStep(Mth.clamp((elapsedSec - 0.75F) / 0.06F, 0.0F, 1.0F));
                return mixSwordPose(arm1End, arm2, crossBlend);
            }
            return arm2;
        }

        // End of Hit 10 -> Elastic Two-Handed Pullback Anticipation (1.25s -> 1.40s)
        FrameTargets hit10End = mothersRosarioArmPose(1.0F, false);
        FrameTargets pullbackCoil = fullBodyPose(
                -0.18F, 0.11F, 10.0F, 18.0F,
                8.0F, 14.0F, -4.0F, -6.0F, -24.0F,
                -46.0F, 16.0F, -10.0F, 44.0F, 64.0F,
                -44.0F, 28.0F, 10.0F, 46.0F,
                -34.0F, -12.0F, 40.0F,
                32.0F, 14.0F, 28.0F
        );
        if (elapsedSec < 1.40F) {
            float u = smoothStep(Mth.clamp((elapsedSec - 1.25F) / 0.15F, 0.0F, 1.0F));
            return mixSwordPose(hit10End, pullbackCoil, u);
        }

        // Hit 11 Finale (1.40s -> 1.54s): Two-Handed Hilt-Grip Piercing Lance straight through Cross center
        FrameTargets finalePierce = fullBodyPose(
                -0.13F, -0.18F, 24.0F, -8.0F,
                18.0F, -6.0F, 2.0F, -16.0F, 12.0F,
                -92.0F, 8.0F, -4.0F, 4.0F, 78.0F,
                -84.0F, 32.0F, 8.0F, 18.0F,
                -36.0F, -10.0F, 38.0F,
                36.0F, 14.0F, 22.0F
        );
        if (elapsedSec < 1.54F) {
            float u = smoothStep(Mth.clamp((elapsedSec - 1.40F) / 0.14F, 0.0F, 1.0F));
            return mixSwordPose(pullbackCoil, finalePierce, u);
        }

        // POST_MOTION Hold (1.54s -> 2.15s): Poised two-handed follow-through after phasing past the target
        FrameTargets postSettle = fullBodyPose(
                -0.10F, -0.12F, 18.0F, -8.0F,
                14.0F, -6.0F, 2.0F, -12.0F, 12.0F,
                -84.0F, 6.0F, -4.0F, 8.0F, 72.0F,
                -74.0F, 28.0F, 6.0F, 22.0F,
                -26.0F, -10.0F, 28.0F,
                28.0F, 12.0F, 20.0F
        );
        float settleT = smoothStep(Mth.clamp((elapsedSec - 1.54F) / 0.36F, 0.0F, 1.0F));
        return mixSwordPose(finalePierce, postSettle, settleT);
    }

    private static FrameTargets mothersRosarioArmPose(float armProgress, boolean firstArm) {
        float frac = Mth.clamp(armProgress, 0.0F, 1.0F);
        // 5 smooth zero-jump thrust cycles across [0, 1] (Arm 1: Top-Left -> Bottom-Right, Arm 2: Top-Right -> Bottom-Left)
        float phase = frac * 5.0F * Mth.TWO_PI;
        float ext = 0.5F - 0.5F * Mth.cos(phase);
        float jitter = (firstArm ? -1.0F : 1.0F) * 4.2F * Mth.sin(phase);

        float targetPitch = Mth.lerp(frac, -104.0F, -72.0F);
        float targetYaw = firstArm ? Mth.lerp(frac, -15.0F, 15.0F) : Mth.lerp(frac, 15.0F, -15.0F);
        float bodyYaw = firstArm ? Mth.lerp(frac, -16.0F, 14.0F) : Mth.lerp(frac, 16.0F, -14.0F);
        float chestRoll = firstArm ? Mth.lerp(frac, 8.0F, -8.0F) : Mth.lerp(frac, -8.0F, 8.0F);
        float armRoll = firstArm ? Mth.lerp(frac, 10.0F, -10.0F) : Mth.lerp(frac, -10.0F, 10.0F);

        return fullBodyPose(
                -0.13F, Mth.lerp(ext, 0.02F, -0.14F),
                15.0F, bodyYaw * 0.55F + jitter,
                14.0F, bodyYaw * 0.60F, chestRoll,
                -10.0F, -bodyYaw * 0.85F,
                Mth.lerp(ext, targetPitch + 24.0F, targetPitch), targetYaw + jitter * 0.55F, armRoll,
                Mth.lerp(ext, 28.0F, 5.0F), Mth.lerp(ext, 64.0F, 72.0F),
                42.0F + jitter, -36.0F, -34.0F, 24.0F,
                -28.0F, -10.0F, 32.0F,
                26.0F, 12.0F, 22.0F
        );
    }

    private static FrameTargets mothersRosarioFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return mothersRosarioFullBodyTargetsBySeconds(clamped * 0.25F);
        if (phase == SkillPhase.ACTIVE_MOTION) return mothersRosarioFullBodyTargetsBySeconds(0.25F + clamped * 1.20F);
        return mothersRosarioFullBodyTargetsBySeconds(1.45F + clamped * 0.70F);
    }

    private static FrameTargets synchronizedOneHandedTargets(String id, SkillPhase phase, float progress) {
        if ("slant".equals(id)) return slantFullBodyTargets(phase, progress);
        if ("vertical_arc".equals(id)) return verticalArcFullBodyTargets(phase, progress);
        if ("horizontal_arc".equals(id)) return horizontalArcFullBodyTargets(phase, progress);
        if ("snake_bite".equals(id)) return snakeBiteFullBodyTargets(phase, progress);
        if ("sharp_nail".equals(id)) return sharpNailFullBodyTargets(phase, progress);
        if ("deadly_sins".equals(id)) return deadlySinsFullBodyTargets(phase, progress);
        if ("howling_octave".equals(id)) return howlingOctaveFullBodyTargets(phase, progress);
        if ("meteor_break".equals(id)) return meteorBreakFullBodyTargets(phase, progress);
        if ("nova_ascension".equals(id)) return novaAscensionFullBodyTargets(phase, progress);
        if ("mothers_rosario".equals(id)) return mothersRosarioFullBodyTargets(phase, progress);
        if ("heaven_piercing_enhance".equals(id)) return heavenPiercingEnhanceFullBodyTargets(phase, progress);
        if ("twin_winged_blades".equals(id)) return twinWingedBladesFullBodyTargets(phase, progress);
        if ("starburst_stream".equals(id)) return starburstStreamFullBodyTargets(phase, progress);
        if ("the_eclipse".equals(id)) return theEclipseFullBodyTargets(phase, progress);
        if ("double_circular".equals(id)) return doubleCircularFullBodyTargets(phase, progress);
        if (phase == SkillPhase.ACTIVE_MOTION) return oneHandedActivePose(id, progress);
        if (phase == SkillPhase.POST_MOTION) return oneHandedActivePose(id, 1.0F);
        FrameTargets ready = oneHandedActivePose(id, 0.0F);
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        if ("vorpal_strike".equals(id) || "rage_spike".equals(id)) {
            FrameTargets coil = swordPose(14, 20, -40, 20, 0, 35, 45, 0, -2.2F);
            if (p < 0.55F) return mixSwordPose(new FrameTargets(), coil, smoothStep(p / 0.55F));
            // Finish extending before Active starts: no sideways blade during the laser frame.
            return mixSwordPose(coil, ready, smoothStep((p - 0.55F) / 0.45F));
        }
        return mixSwordPose(new FrameTargets(), ready, smoothStep(p));
    }

    private static FrameTargets evaluateTargets(String skillId, SkillPoseType poseType, SkillPhase phase, float progress, float hitStopJitter) {
        if (usesSynchronizedOneHandedPose(skillId)) return synchronizedOneHandedTargets(skillId, phase, progress);
        FrameTargets t = new FrameTargets();
        float ease = smoothStep(progress);
        float slashSnap = easeOutCubic(progress);

        if (skillId != null) {
            switch (skillId) {
                case "crimson_sonic_leap" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Pre-motion (5t): Khuỵu gối hạ thấp trọng tâm, mũi kiếm chúc xuống sau lưng
                        t.bodyPosY = -4.2F * ease;
                        t.torsoRotX = 0.48F * ease;
                        t.torsoRotY = -0.35F * ease;
                        t.headRotX = -0.28F * ease;
                        t.rArmRotX = 1.05F * ease;
                        t.rArmRotY = -0.35F * ease;
                        t.rArmRotZ = 0.32F * ease;
                        t.lArmRotX = -0.65F * ease;
                        t.rLegRotX = 0.72F * ease;
                        t.lLegRotX = -0.78F * ease;
                        t.rItemRotX = 0.45F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Active: Phóng vút lên không trung rồi bổ dọc từ đỉnh đầu xuống
                        float arcLift = Mth.sin(progress * Mth.PI) * 2.4F;
                        t.bodyPosY = arcLift - 1.0F;
                        t.torsoRotX = Mth.lerp(progress, 0.15F, 0.62F);
                        t.rArmRotX = Mth.lerp(easeOutCubic(progress), -2.75F, -0.45F);
                        t.rArmRotZ = 0.18F;
                        t.lArmRotX = 0.85F;
                        t.lArmRotZ = -0.55F;
                        t.rLegRotX = -0.55F;
                        t.lLegRotX = 0.65F;
                        t.rItemRotX = 0.65F;
                    } else {
                        t.bodyPosY = -2.4F * (1.0F - ease * 0.35F);
                        t.torsoRotX = 0.50F;
                        t.rArmRotX = -0.48F;
                        t.rItemRotX = 0.52F;
                        t.lArmRotX = 0.75F;
                        t.lArmRotZ = -0.48F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "crimson_vorpal_strike", "incarnation_vorpal_strike" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-6: Thu kiếm sát hông phải (xoay ngực +45° phải, cúi +20°), tay trái hạ thấp giữ thăng bằng, mũi kiếm chĩa ngang thẳng về trước
                        t.bodyPosY = -2.4F * ease;
                        t.torsoRotX = 0.35F * ease;
                        t.torsoRotY = 0.785F * ease;
                        t.headRotX = -0.18F * ease;
                        t.headRotY = -0.70F * ease;
                        t.rArmRotX = 0.58F * ease;
                        t.rArmRotY = -0.55F * ease;
                        t.rArmRotZ = 0.28F * ease;
                        t.rightElbowOverride = 0.98F * ease;
                        t.lArmRotX = -0.35F * ease;
                        t.lArmRotY = -0.55F * ease;
                        t.lArmRotZ = -0.22F * ease;
                        t.leftElbowOverride = 0.55F * ease;
                        t.lLegRotX = -0.58F * ease;
                        t.rLegRotX = 0.52F * ease;
                        t.rItemRotX = 0.08F * ease;
                        t.rItemRotY = -0.24F * ease;
                        t.rItemRotZ = -0.10F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 6-11: Đâm kiếm thẳng ngang vai (Torso +22°/0°/0°, Arm_R -85°/0°/0°, ForeArm_R -5°, Tool_R +70°/0°/0°), tay trái vung ra sau đối trọng
                        float thrust = easeOutCubic(Mth.clamp(progress / 0.45F, 0.0F, 1.0F));
                        t.bodyPosY = Mth.lerp(thrust, -2.4F, -2.1F);
                        t.torsoRotX = Mth.lerp(thrust, 0.35F, 0.384F);  // +22°
                        t.torsoRotY = Mth.lerp(thrust, 0.785F, 0.0F);   // 0°
                        t.torsoRotZ = 0.0F;
                        t.headRotX = Mth.lerp(thrust, -0.18F, -0.24F);
                        t.headRotY = Mth.lerp(thrust, -0.70F, 0.0F);
                        t.rArmRotX = Mth.lerp(thrust, 0.58F, -1.484F);   // -85°
                        t.rArmRotY = Mth.lerp(thrust, -0.55F, 0.0F);     // 0°
                        t.rArmRotZ = Mth.lerp(thrust, 0.28F, 0.0F);      // 0°
                        t.rightElbowOverride = Mth.lerp(thrust, 0.98F, 0.087F); // ForeArm_R -5°
                        t.lArmRotX = Mth.lerp(thrust, -0.35F, 1.05F);
                        t.lArmRotY = Mth.lerp(thrust, -0.55F, 0.35F);
                        t.lArmRotZ = Mth.lerp(thrust, -0.22F, -0.52F);
                        t.leftElbowOverride = Mth.lerp(thrust, 0.55F, 0.25F);
                        t.lLegRotX = Mth.lerp(thrust, -0.58F, 0.62F);
                        t.rLegRotX = Mth.lerp(thrust, 0.52F, -0.68F);
                        t.rItemRotX = Mth.lerp(thrust, 0.08F, 1.222F);   // Tool_R +70°
                        t.rItemRotY = Mth.lerp(thrust, -0.24F, 0.0F);
                        t.rItemRotZ = Mth.lerp(thrust, -0.10F, 0.0F);
                    } else {
                        // Ticks 11-24: Khựng cứng 100% ở tư thế đâm kiếm hết tay của Tick 11 (weight giữ 1.0 đến Tick 20, hồi 20-24)
                        t.bodyPosY = -2.1F;
                        t.torsoRotX = 0.384F;
                        t.torsoRotY = 0.0F;
                        t.torsoRotZ = 0.0F;
                        t.headRotX = -0.24F;
                        t.headRotY = 0.0F;
                        t.rArmRotX = -1.484F;
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.087F;
                        t.lArmRotX = 1.05F;
                        t.lArmRotY = 0.35F;
                        t.lArmRotZ = -0.52F;
                        t.leftElbowOverride = 0.25F;
                        t.lLegRotX = 0.62F;
                        t.rLegRotX = -0.68F;
                        t.rItemRotX = 1.222F;                            // Tool_R +70°
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "starburst_stream" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.6F * ease;
                        t.torsoRotX = 0.34F * ease;
                        t.rArmRotX = -1.40F * ease;
                        t.rArmRotY = 0.85F * ease;
                        t.lArmRotX = -1.40F * ease;
                        t.lArmRotY = -0.85F * ease;
                        t.rLegRotX = 0.42F * ease;
                        t.lLegRotX = -0.46F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress >= 0.90F) {
                            // Hit 16: Nhào lộn trên không bổ chữ X kết liễu
                            float fin = (progress - 0.90F) / 0.10F;
                            t.bodyPosY = 2.2F * Mth.sin(fin * Mth.PI);
                            t.torsoRotX = Mth.lerp(fin, -0.45F, 0.78F);
                            t.rArmRotX = Mth.lerp(fin, -2.65F, -0.55F);
                            t.rArmRotZ = 0.48F;
                            t.lArmRotX = Mth.lerp(fin, -2.65F, -0.55F);
                            t.lArmRotZ = -0.48F;
                            t.rItemRotX = 0.55F;
                            t.lItemRotX = 0.55F;
                        } else if ((progress >= 0.30F && progress < 0.44F) || (progress >= 0.68F && progress < 0.80F)) {
                            // Xoay tròn song kiếm (entity yaw xoay, thân giữ góc nghiêng ổn định)
                            t.bodyPosY = -1.4F;
                            t.torsoRotX = 0.32F;
                            t.torsoRotY = -0.62F;
                            t.rArmRotX = -1.45F;
                            t.rArmRotZ = 1.25F;
                            t.lArmRotX = -1.45F;
                            t.lArmRotZ = -1.25F;
                            t.rItemRotX = 0.48F;
                            t.lItemRotX = 0.48F;
                        } else {
                            // Liên hoàn chém chéo tăng tốc độ liên tục
                            float freq = 10.0F + progress * 10.0F;
                            float wave = Mth.sin(progress * Mth.PI * freq);
                            t.bodyPosY = -1.8F;
                            t.torsoRotX = 0.44F;
                            t.torsoRotY = wave * 0.72F;
                            t.headRotY = -t.torsoRotY * 0.65F;
                            t.rArmRotX = -1.35F + wave * 0.88F;
                            t.rArmRotY = -0.45F + wave * 0.75F;
                            t.lArmRotX = -1.35F - wave * 0.88F;
                            t.lArmRotY = 0.45F - wave * 0.75F;
                            t.rItemRotX = 0.55F;
                            t.lItemRotX = 0.55F;
                        }
                    } else {
                        t.bodyPosY = -1.6F;
                        t.torsoRotX = 0.32F;
                        t.rArmRotX = -0.95F;
                        t.rArmRotZ = 0.92F;
                        t.lArmRotX = -0.95F;
                        t.lArmRotZ = -0.92F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "calibur_wrath" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Pre-motion (10t): Hai tay nâng Thánh Kiếm Excalibur thẳng đứng lên đỉnh đầu tụ thánh quang & hào quang cầu vồng ALO
                        float chargeEase = smoothStep(Mth.clamp(progress * 2.6F, 0.0F, 1.0F));
                        t.bodyPosY = -0.65F * chargeEase;
                        t.torsoRotX = -0.22F * chargeEase;
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.22F * chargeEase;
                        t.rArmRotX = -2.74F * chargeEase;
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = 0.22F * chargeEase;
                        t.rightElbowOverride = 0.05F * chargeEase;
                        t.lArmRotX = -2.74F * chargeEase;
                        t.lArmRotY = 0.0F;
                        t.lArmRotZ = -0.22F * chargeEase;
                        t.leftElbowOverride = 0.05F * chargeEase;
                        t.rItemRotX = 1.38F * chargeEase;
                        t.rItemRotZ = 0.20F * chargeEase;
                        t.rLegRotX = -0.22F * chargeEase;
                        t.lLegRotX = 0.26F * chargeEase;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Active (12t): Bổ thẳng hai tay uy lực từ đỉnh đầu xuống phía trước, phóng sóng trăng lưỡi liềm hoàng kim 3D
                        float cleaveT = Mth.clamp(progress / 0.34F, 0.0F, 1.0F);
                        float u = easeOutCubic(cleaveT);
                        t.bodyPosY = Mth.lerp(u, -0.65F, -2.15F);
                        t.torsoRotX = Mth.lerp(u, -0.22F, 0.68F);
                        t.torsoRotY = Mth.lerp(u, 0.0F, 0.14F);
                        t.headRotX = Mth.lerp(u, -0.22F, -0.34F);
                        t.rArmRotX = Mth.lerp(u, -2.74F, -1.48F);
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = Mth.lerp(u, 0.22F, 0.18F);
                        t.rightElbowOverride = Mth.lerp(u, 0.05F, 0.08F);
                        t.lArmRotX = Mth.lerp(u, -2.74F, -1.44F);
                        t.lArmRotY = 0.0F;
                        t.lArmRotZ = Mth.lerp(u, -0.22F, -0.18F);
                        t.leftElbowOverride = Mth.lerp(u, 0.05F, 0.08F);
                        t.rItemRotX = Mth.lerp(u, 1.38F, 1.57F);
                        t.rItemRotZ = Mth.lerp(u, 0.20F, 0.0F);
                        t.rLegRotX = Mth.lerp(u, -0.22F, -0.58F);
                        t.lLegRotX = Mth.lerp(u, 0.26F, 0.56F);
                    } else {
                        // Post-motion (14t): Giữ nguyên tư thế kết thúc uy nghi khi weight thu mượt về 0
                        t.bodyPosY = -2.15F;
                        t.torsoRotX = 0.68F;
                        t.torsoRotY = 0.14F;
                        t.headRotX = -0.34F;
                        t.rArmRotX = -1.48F;
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = 0.18F;
                        t.rightElbowOverride = 0.08F;
                        t.lArmRotX = -1.44F;
                        t.lArmRotY = 0.0F;
                        t.lArmRotZ = -0.18F;
                        t.leftElbowOverride = 0.08F;
                        t.rItemRotX = 1.57F;
                        t.rItemRotZ = 0.0F;
                        t.rLegRotX = -0.58F;
                        t.lLegRotX = 0.56F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "ar_overdrive" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Pre-motion (8t): Tư thế kích hoạt Augma — tay trái đưa lên chạm thiết bị đeo tai Augma, tay phải cầm kiếm hạ thấp sẵn sàng
                        float u = smoothStep(progress);
                        t.bodyPosY = -1.35F * u;
                        t.torsoRotX = 0.22F * u;
                        t.torsoRotY = 0.34F * u;
                        t.headRotX = -0.10F * u;
                        t.headRotY = -0.24F * u;
                        t.rArmRotX = -0.46F * u;
                        t.rArmRotY = 0.42F * u;
                        t.rArmRotZ = -0.32F * u;
                        t.rightElbowOverride = 0.48F * u;
                        t.rItemRotX = 0.16F * u;
                        t.rItemRotZ = 0.18F * u;
                        t.lArmRotX = -1.84F * u;
                        t.lArmRotY = 0.46F * u;
                        t.lArmRotZ = -0.22F * u;
                        t.leftElbowOverride = 1.12F * u;
                        t.rLegRotX = -0.32F * u;
                        t.lLegRotX = 0.36F * u;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Active (10t): Bung sóng âm AR Overdrive — bật thẳng người, vung kiếm chéo lên trên & mở rộng thế sẵn sàng tốc độ cao
                        if (progress < 0.42F) {
                            float u = easeOutCubic(progress / 0.42F);
                            t.bodyPosY = Mth.lerp(u, -1.35F, 0.35F);
                            t.torsoRotX = Mth.lerp(u, 0.22F, -0.14F);
                            t.torsoRotY = Mth.lerp(u, 0.34F, -0.48F);
                            t.headRotX = Mth.lerp(u, -0.10F, 0.08F);
                            t.headRotY = Mth.lerp(u, -0.24F, 0.32F);
                            t.rArmRotX = Mth.lerp(u, -0.46F, -2.18F);
                            t.rArmRotY = Mth.lerp(u, 0.42F, -0.22F);
                            t.rArmRotZ = Mth.lerp(u, -0.32F, 0.38F);
                            t.rightElbowOverride = Mth.lerp(u, 0.48F, 0.14F);
                            t.rItemRotX = Mth.lerp(u, 0.16F, -0.24F);
                            t.rItemRotZ = Mth.lerp(u, 0.18F, -0.18F);
                            t.lArmRotX = Mth.lerp(u, -1.84F, 0.56F);
                            t.lArmRotY = Mth.lerp(u, 0.46F, -0.24F);
                            t.lArmRotZ = Mth.lerp(u, -0.22F, -0.46F);
                            t.leftElbowOverride = Mth.lerp(u, 1.12F, 0.22F);
                            t.rLegRotX = Mth.lerp(u, -0.32F, 0.22F);
                            t.lLegRotX = Mth.lerp(u, 0.36F, -0.28F);
                        } else {
                            float u = easeInOutQuad((progress - 0.42F) / 0.58F);
                            t.bodyPosY = Mth.lerp(u, 0.35F, -0.85F);
                            t.torsoRotX = Mth.lerp(u, -0.14F, 0.14F);
                            t.torsoRotY = Mth.lerp(u, -0.48F, 0.26F);
                            t.headRotX = Mth.lerp(u, 0.08F, -0.04F);
                            t.headRotY = Mth.lerp(u, 0.32F, -0.18F);
                            t.rArmRotX = Mth.lerp(u, -2.18F, -0.96F);
                            t.rArmRotY = Mth.lerp(u, -0.22F, 0.34F);
                            t.rArmRotZ = Mth.lerp(u, 0.38F, -0.26F);
                            t.rightElbowOverride = Mth.lerp(u, 0.14F, 0.28F);
                            t.rItemRotX = Mth.lerp(u, -0.24F, 0.28F);
                            t.rItemRotZ = Mth.lerp(u, -0.18F, 0.12F);
                            t.lArmRotX = Mth.lerp(u, 0.56F, -0.52F);
                            t.lArmRotY = Mth.lerp(u, -0.24F, 0.28F);
                            t.lArmRotZ = Mth.lerp(u, -0.46F, -0.24F);
                            t.leftElbowOverride = Mth.lerp(u, 0.22F, 0.42F);
                            t.rLegRotX = Mth.lerp(u, 0.22F, -0.28F);
                            t.lLegRotX = Mth.lerp(u, -0.28F, 0.30F);
                        }
                    } else {
                        // Post-motion (6t): Giữ thế thủ sẵn sàng Overdrive trước khi trả về trạng thái chiến đấu
                        t.bodyPosY = -0.85F;
                        t.torsoRotX = 0.14F;
                        t.torsoRotY = 0.26F;
                        t.headRotX = -0.04F;
                        t.headRotY = -0.18F;
                        t.rArmRotX = -0.96F;
                        t.rArmRotY = 0.34F;
                        t.rArmRotZ = -0.26F;
                        t.rightElbowOverride = 0.28F;
                        t.rItemRotX = 0.28F;
                        t.rItemRotZ = 0.12F;
                        t.lArmRotX = -0.52F;
                        t.lArmRotY = 0.28F;
                        t.lArmRotZ = -0.24F;
                        t.leftElbowOverride = 0.42F;
                        t.rLegRotX = -0.28F;
                        t.lLegRotX = 0.30F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "avalanche_smash" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Pre-motion (8t): Hai tay kéo lê đại kiếm sau lưng dưới đất
                        t.bodyPosY = -3.4F * ease;
                        t.torsoRotX = 0.44F * ease;
                        t.torsoRotY = -0.52F * ease;
                        t.rArmRotX = 1.05F * ease;
                        t.rArmRotY = -0.25F * ease;
                        t.lArmRotX = 0.95F * ease;
                        t.lArmRotY = 0.52F * ease;
                        t.rLegRotX = 0.55F * ease;
                        t.lLegRotX = -0.58F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.52F) {
                            // Bật nhảy lên cao + xoay người nhào lộn vung đại kiếm qua đầu
                            float u = progress / 0.52F;
                            t.bodyPosY = 3.2F * Mth.sin(u * Mth.PI);
                            t.torsoRotX = Mth.lerp(u, 0.44F, -0.35F);
                            t.torsoRotY = -0.52F;
                            t.rArmRotX = Mth.lerp(u, 1.05F, -2.85F);
                            t.lArmRotX = Mth.lerp(u, 0.95F, -2.80F);
                            t.lArmRotY = -0.28F;
                        } else {
                            // Bổ thẳng 2 tay đại kiếm cắm xuống mặt đất
                            float u = (progress - 0.52F) / 0.48F;
                            float snap = easeOutCubic(u);
                            t.bodyPosY = Mth.lerp(snap, 1.4F, -2.8F);
                            t.torsoRotX = Mth.lerp(snap, -0.35F, 0.72F);
                            t.rArmRotX = Mth.lerp(snap, -2.85F, -0.38F);
                            t.lArmRotX = Mth.lerp(snap, -2.80F, -0.42F);
                            t.lArmRotY = -0.32F;
                            t.rLegRotX = -0.58F;
                            t.lLegRotX = 0.58F;
                        }
                    } else {
                        t.bodyPosY = -2.6F;
                        t.torsoRotX = 0.62F;
                        t.rArmRotX = -0.42F;
                        t.lArmRotX = -0.45F;
                        t.lArmRotY = -0.30F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "calamity_crusher" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Hai tay nắm chuôi kiếm kéo sang hông lấy đà xoay
                        t.bodyPosY = -2.6F * ease;
                        t.torsoRotX = 0.30F * ease;
                        t.torsoRotY = -0.82F * ease;
                        t.rArmRotX = -1.25F * ease;
                        t.rArmRotY = -0.55F * ease;
                        t.lArmRotX = -1.15F * ease;
                        t.lArmRotY = 0.62F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.65F) {
                            t.bodyPosY = -1.8F;
                            t.torsoRotX = 0.36F;
                            t.torsoRotY = -0.62F;
                            t.rArmRotX = -1.48F;
                            t.rArmRotY = 0.35F;
                            t.rArmRotZ = 0.85F;
                            t.lArmRotX = -1.45F;
                            t.lArmRotY = -0.55F;
                            t.rItemRotZ = 1.25F;
                        } else {
                            float u = easeOutCubic((progress - 0.65F) / 0.35F);
                            t.bodyPosY = Mth.lerp(u, -1.8F, -2.7F);
                            t.torsoRotX = Mth.lerp(u, 0.36F, 0.68F);
                            t.rArmRotX = Mth.lerp(u, -1.85F, -0.44F);
                            t.lArmRotX = Mth.lerp(u, -1.80F, -0.48F);
                            t.rLegRotX = -0.52F;
                            t.lLegRotX = 0.52F;
                        }
                    } else {
                        t.bodyPosY = -2.4F;
                        t.torsoRotX = 0.58F;
                        t.rArmRotX = -0.48F;
                        t.lArmRotX = -0.52F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "dragon_roar" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -1.4F * ease;
                        t.torsoRotX = -0.28F * ease;
                        t.headRotX = -0.20F * ease;
                        t.rArmRotX = -2.85F * ease;
                        t.rArmRotY = 0.25F * ease;
                        t.lArmRotX = -2.75F * ease;
                        t.lArmRotY = -0.35F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float snap = easeOutCubic(Math.min(1.0F, progress * 2.2F));
                        t.bodyPosY = Mth.lerp(snap, -1.4F, -2.9F);
                        t.torsoRotX = Mth.lerp(snap, -0.28F, 0.72F);
                        t.rArmRotX = Mth.lerp(snap, -2.85F, -0.42F);
                        t.lArmRotX = Mth.lerp(snap, -2.75F, -0.45F);
                        t.rLegRotX = -0.56F;
                        t.lLegRotX = 0.56F;
                    } else {
                        t.bodyPosY = -2.5F;
                        t.torsoRotX = 0.62F;
                        t.rArmRotX = -0.46F;
                        t.lArmRotX = -0.48F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "ethereal_shift" -> {
                    // Canon ALO Demonic Sword Gram (General Eugene) — 2-Handed Greatsword Spectral Cross-Phase
                    // Pre (6t / 0.30s): High-right athletic greatsword coil while blade dissolves into spectral phase
                    // Active (14t / 0.70s):
                    //   0.00..0.46 -> Stroke 1: Explosive Top-Right -> Bottom-Left diagonal phase-cleave
                    //   0.46..0.56 -> Kinetic hitch at Bottom-Left loading the rising reversal
                    //   0.56..1.00 -> Stroke 2: Rising Bottom-Left -> Top-Right Cross-Rift solidification cleave
                    // Post (11t / 0.55s): Authoritative high-right Salamander follow-through settling gently
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.8F * ease;
                        t.torsoRotX = 0.28F * ease;
                        t.torsoRotY = 0.78F * ease;
                        t.torsoRotZ = -0.10F * ease;
                        t.headRotX = -0.12F * ease;
                        t.headRotY = -0.68F * ease;
                        t.rArmRotX = -1.95F * ease;
                        t.rArmRotY = -0.35F * ease;
                        t.rArmRotZ = 0.42F * ease;
                        t.lArmRotX = -1.72F * ease;
                        t.lArmRotY = 0.48F * ease;
                        t.lArmRotZ = 0.25F * ease;
                        t.rItemRotX = 0.32F * ease;
                        t.rItemRotZ = 0.25F * ease;
                        t.lLegRotX = -0.45F * ease;
                        t.rLegRotX = 0.42F * ease;
                        t.rLegRotY = 0.14F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.46F) {
                            float u = easeOutCubic(progress / 0.46F);
                            t.bodyPosY = Mth.lerp(u, -2.8F, -2.2F);
                            t.bodyPosZ = Mth.lerp(u, 0.0F, 1.35F);
                            t.torsoRotX = Mth.lerp(u, 0.28F, 0.44F);
                            t.torsoRotY = Mth.lerp(u, 0.78F, -0.82F);
                            t.torsoRotZ = Mth.lerp(u, -0.10F, 0.14F);
                            t.headRotX = Mth.lerp(u, -0.12F, -0.18F);
                            t.headRotY = Mth.lerp(u, -0.68F, 0.72F);
                            t.rArmRotX = Mth.lerp(u, -1.95F, -0.48F);
                            t.rArmRotY = Mth.lerp(u, -0.35F, 0.62F);
                            t.rArmRotZ = Mth.lerp(u, 0.42F, -0.58F);
                            t.lArmRotX = Mth.lerp(u, -1.72F, -0.56F);
                            t.lArmRotY = Mth.lerp(u, 0.48F, 0.22F);
                            t.lArmRotZ = Mth.lerp(u, 0.25F, -0.32F);
                            t.rItemRotX = Mth.lerp(u, 0.32F, 0.65F);
                            t.rItemRotZ = Mth.lerp(u, 0.25F, -0.48F);
                            t.lLegRotX = Mth.lerp(u, -0.45F, 0.48F);
                            t.rLegRotX = Mth.lerp(u, 0.42F, -0.54F);
                            t.rLegRotY = Mth.lerp(u, 0.14F, -0.12F);
                        } else if (progress < 0.56F) {
                            float u = smoothStep((progress - 0.46F) / 0.10F);
                            t.bodyPosY = Mth.lerp(u, -2.2F, -2.5F);
                            t.bodyPosZ = Mth.lerp(u, 1.35F, 0.90F);
                            t.torsoRotX = Mth.lerp(u, 0.44F, 0.48F);
                            t.torsoRotY = Mth.lerp(u, -0.82F, -0.88F);
                            t.torsoRotZ = Mth.lerp(u, 0.14F, 0.16F);
                            t.headRotX = -0.18F;
                            t.headRotY = Mth.lerp(u, 0.72F, 0.76F);
                            t.rArmRotX = Mth.lerp(u, -0.48F, -0.42F);
                            t.rArmRotY = Mth.lerp(u, 0.62F, 0.68F);
                            t.rArmRotZ = Mth.lerp(u, -0.58F, -0.62F);
                            t.lArmRotX = Mth.lerp(u, -0.56F, -0.50F);
                            t.lArmRotY = Mth.lerp(u, 0.22F, 0.28F);
                            t.lArmRotZ = Mth.lerp(u, -0.32F, -0.36F);
                            t.rItemRotX = Mth.lerp(u, 0.65F, 0.70F);
                            t.rItemRotZ = Mth.lerp(u, -0.48F, -0.52F);
                            t.lLegRotX = 0.48F;
                            t.rLegRotX = -0.54F;
                            t.rLegRotY = -0.12F;
                        } else {
                            float u = easeOutCubic((progress - 0.56F) / 0.44F);
                            t.bodyPosY = Mth.lerp(u, -2.5F, -1.1F);
                            t.bodyPosZ = Mth.lerp(u, 0.90F, 1.65F);
                            t.torsoRotX = Mth.lerp(u, 0.48F, 0.18F);
                            t.torsoRotY = Mth.lerp(u, -0.88F, 0.86F);
                            t.torsoRotZ = Mth.lerp(u, 0.16F, -0.12F);
                            t.headRotX = Mth.lerp(u, -0.18F, -0.08F);
                            t.headRotY = Mth.lerp(u, 0.76F, -0.74F);
                            t.rArmRotX = Mth.lerp(u, -0.42F, -2.05F);
                            t.rArmRotY = Mth.lerp(u, 0.68F, -0.38F);
                            t.rArmRotZ = Mth.lerp(u, -0.62F, 0.52F);
                            t.lArmRotX = Mth.lerp(u, -0.50F, -1.82F);
                            t.lArmRotY = Mth.lerp(u, 0.28F, 0.42F);
                            t.lArmRotZ = Mth.lerp(u, -0.36F, 0.28F);
                            t.rItemRotX = Mth.lerp(u, 0.70F, 0.22F);
                            t.rItemRotZ = Mth.lerp(u, -0.52F, 0.42F);
                            t.lLegRotX = Mth.lerp(u, 0.48F, -0.46F);
                            t.rLegRotX = Mth.lerp(u, -0.54F, 0.44F);
                            t.rLegRotY = Mth.lerp(u, -0.12F, 0.14F);
                        }
                    } else {
                        float u = smoothStep(progress);
                        t.bodyPosY = Mth.lerp(u, -1.1F, -1.4F);
                        t.bodyPosZ = Mth.lerp(u, 1.65F, 1.05F);
                        t.torsoRotX = Mth.lerp(u, 0.18F, 0.22F);
                        t.torsoRotY = Mth.lerp(u, 0.86F, 0.68F);
                        t.torsoRotZ = Mth.lerp(u, -0.12F, -0.06F);
                        t.headRotX = Mth.lerp(u, -0.08F, -0.06F);
                        t.headRotY = Mth.lerp(u, -0.74F, -0.58F);
                        t.rArmRotX = Mth.lerp(u, -2.05F, -1.85F);
                        t.rArmRotY = Mth.lerp(u, -0.38F, -0.28F);
                        t.rArmRotZ = Mth.lerp(u, 0.52F, 0.36F);
                        t.lArmRotX = Mth.lerp(u, -1.82F, -1.65F);
                        t.lArmRotY = Mth.lerp(u, 0.42F, 0.35F);
                        t.lArmRotZ = Mth.lerp(u, 0.28F, 0.20F);
                        t.rItemRotX = Mth.lerp(u, 0.22F, 0.26F);
                        t.rItemRotZ = Mth.lerp(u, 0.42F, 0.30F);
                        t.lLegRotX = Mth.lerp(u, -0.46F, -0.34F);
                        t.rLegRotX = Mth.lerp(u, 0.44F, 0.32F);
                        t.rLegRotY = Mth.lerp(u, 0.14F, 0.08F);
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "linear" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Thế kiếm thuật Rapier siêu tốc (3t): thu chuôi ngang ngực, tay trái vươn sau giữ thăng bằng
                        t.bodyPosY = -2.1F * ease;
                        t.torsoRotX = 0.28F * ease;
                        t.torsoRotY = -0.68F * ease;
                        t.headRotY = 0.58F * ease;
                        t.rArmRotX = -1.15F * ease;
                        t.rArmRotY = -0.32F * ease;
                        t.lArmRotX = 0.92F * ease;
                        t.lArmRotZ = -0.62F * ease;
                        t.lLegRotX = -0.52F * ease;
                        t.rLegRotX = 0.48F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Đâm thẳng xuyên mục tiêu tốc độ tia chớp
                        t.bodyPosY = -1.9F;
                        t.torsoRotX = 0.52F;
                        t.torsoRotY = Mth.lerp(slashSnap, -0.68F, -0.32F);
                        t.headRotY = -t.torsoRotY * 0.85F;
                        t.rArmRotX = -1.72F;
                        t.rArmRotY = 0.08F;
                        t.lArmRotX = 1.08F;
                        t.lArmRotZ = -0.72F;
                        t.lLegRotX = 0.62F;
                        t.rLegRotX = -0.64F;
                        t.rItemRotX = 1.42F;
                    } else {
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.38F;
                        t.torsoRotY = -0.34F;
                        t.headRotY = 0.30F;
                        t.rArmRotX = -1.64F;
                        t.lArmRotX = 0.92F;
                        t.lArmRotZ = -0.58F;
                        t.rItemRotX = 1.32F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "quadruple_pain" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.0F * ease;
                        t.torsoRotX = 0.26F * ease;
                        t.torsoRotY = -0.58F * ease;
                        t.headRotY = 0.50F * ease;
                        t.rArmRotX = -1.25F * ease;
                        t.lArmRotX = 0.88F * ease;
                        t.lArmRotZ = -0.56F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float jab = Mth.sin(progress * Mth.PI * 8.0F);
                        t.bodyPosY = -1.7F;
                        t.torsoRotX = 0.44F;
                        t.torsoRotY = -0.38F + jab * 0.14F;
                        t.headRotY = -t.torsoRotY * 0.80F;
                        t.rArmRotX = -1.62F + jab * 0.42F;
                        t.rArmRotY = 0.08F;
                        t.lArmRotX = 1.00F;
                        t.lArmRotZ = -0.66F;
                        t.rItemRotX = 1.38F;
                    } else {
                        t.bodyPosY = -1.4F;
                        t.torsoRotX = 0.34F;
                        t.torsoRotY = -0.32F;
                        t.rArmRotX = -1.58F;
                        t.lArmRotX = 0.88F;
                        t.rItemRotX = 1.28F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "star_splash" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.2F * ease;
                        t.torsoRotX = 0.30F * ease;
                        t.torsoRotY = -0.60F * ease;
                        t.headRotY = 0.52F * ease;
                        t.rArmRotX = -1.22F * ease;
                        t.lArmRotX = 0.90F * ease;
                        t.lArmRotZ = -0.58F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        int sub = Math.min(7, (int) (progress * 8.0F));
                        double rayAng = sub * (Math.PI / 4.0D);
                        float jab = Mth.sin(progress * Mth.PI * 16.0F);
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = 0.45F;
                        t.torsoRotY = -0.35F + (float) Math.cos(rayAng) * 0.32F;
                        t.headRotY = -t.torsoRotY * 0.78F;
                        t.rArmRotX = -1.60F + (float) Math.sin(rayAng) * 0.38F + jab * 0.25F;
                        t.rArmRotY = (float) Math.cos(rayAng) * 0.42F;
                        t.lArmRotX = 1.02F;
                        t.lArmRotZ = -0.68F;
                        t.rItemRotX = 1.38F;
                    } else {
                        t.bodyPosY = -1.4F;
                        t.torsoRotX = 0.35F;
                        t.rArmRotX = -1.62F;
                        t.lArmRotX = 0.92F;
                        t.rItemRotX = 1.32F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "flashing_penetrator" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Lùi chân đệm không khí 2 blocks, hạ thấp người giữ kiếm liễu ngang hông
                        t.bodyPosY = -3.8F * ease;
                        t.torsoRotX = 0.46F * ease;
                        t.torsoRotY = -0.72F * ease;
                        t.headRotY = 0.62F * ease;
                        t.rArmRotX = 0.72F * ease;
                        t.rArmRotY = -0.45F * ease;
                        t.lArmRotX = -0.85F * ease;
                        t.lArmRotZ = 0.38F * ease;
                        t.rLegRotX = 0.68F * ease;
                        t.lLegRotX = -0.72F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Mũi khoan thiên thạch đâm xuyên 16 blocks
                        t.bodyPosY = -2.2F;
                        t.torsoRotX = 0.68F;
                        t.torsoRotY = -0.32F;
                        t.headRotY = 0.28F;
                        t.headRotX = -0.35F;
                        t.rArmRotX = -1.76F;
                        t.rArmRotY = 0.05F;
                        t.lArmRotX = 1.18F;
                        t.lArmRotZ = -0.78F;
                        t.rLegRotX = 0.85F;
                        t.lLegRotX = 0.78F;
                        t.rItemRotX = 1.52F;
                        t.rItemRotY = progress * Mth.TWO_PI * 6.0F;
                    } else {
                        t.bodyPosY = -1.6F;
                        t.torsoRotX = 0.42F;
                        t.torsoRotY = -0.35F;
                        t.rArmRotX = -1.65F;
                        t.lArmRotX = 0.95F;
                        t.lArmRotZ = -0.60F;
                        t.rItemRotX = 1.36F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "tsujikaze" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Iaijutsu: hạ gối, tay trái giữ vỏ bên hông trái, tay phải đặt trên chuôi đao
                        t.bodyPosY = -3.6F * ease;
                        t.torsoRotX = 0.40F * ease;
                        t.torsoRotY = 0.52F * ease;
                        t.headRotY = -0.44F * ease;
                        t.rArmRotX = -0.70F * ease;
                        t.rArmRotY = 1.12F * ease;
                        t.lArmRotX = -0.58F * ease;
                        t.lArmRotY = 0.46F * ease;
                        t.rLegRotX = 0.58F * ease;
                        t.lLegRotX = -0.60F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Rút đao chém ngang siêu tốc kết hợp lướt 7 blocks
                        t.bodyPosY = -1.6F;
                        t.torsoRotX = 0.36F;
                        t.torsoRotY = Mth.lerp(slashSnap, 0.52F, -1.05F);
                        t.headRotY = -t.torsoRotY * 0.78F;
                        t.rArmRotX = Mth.lerp(slashSnap, -0.70F, -1.42F);
                        t.rArmRotY = Mth.lerp(slashSnap, 1.12F, -1.25F);
                        t.rArmRotZ = Mth.lerp(slashSnap, 0.0F, 1.10F);
                        t.lArmRotX = 0.72F;
                        t.lArmRotZ = -0.52F;
                        t.rItemRotZ = 1.15F;
                    } else {
                        t.bodyPosY = -1.3F;
                        t.torsoRotX = 0.24F;
                        t.torsoRotY = -0.88F;
                        t.headRotY = 0.70F;
                        t.rArmRotX = -1.18F;
                        t.rArmRotY = -1.02F;
                        t.rArmRotZ = 0.92F;
                        t.lArmRotX = 0.58F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "zekkuu" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -3.4F * ease;
                        t.torsoRotX = 0.38F * ease;
                        t.torsoRotY = 0.48F * ease;
                        t.rArmRotX = -0.72F * ease;
                        t.rArmRotY = 1.08F * ease;
                        t.lArmRotX = -0.55F * ease;
                        t.lArmRotY = 0.45F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Chém chéo 2 nhát chữ X cực nhanh
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.34F;
                        if (progress < 0.50F) {
                            float u = easeOutCubic(progress / 0.50F);
                            t.torsoRotY = Mth.lerp(u, 0.48F, -0.85F);
                            t.rArmRotX = Mth.lerp(u, -1.85F, -0.68F);
                            t.rArmRotY = Mth.lerp(u, 0.95F, -0.95F);
                        } else {
                            float u = easeOutCubic((progress - 0.50F) / 0.50F);
                            t.torsoRotY = Mth.lerp(u, -0.85F, 0.78F);
                            t.rArmRotX = Mth.lerp(u, -1.85F, -0.68F);
                            t.rArmRotY = Mth.lerp(u, -0.95F, 0.95F);
                        }
                        t.lArmRotX = 0.68F;
                        t.lArmRotZ = -0.48F;
                    } else {
                        t.bodyPosY = -1.3F;
                        t.torsoRotX = 0.25F;
                        t.torsoRotY = 0.68F;
                        t.rArmRotX = -1.12F;
                        t.rArmRotY = 0.88F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "hiougi" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -3.5F * ease;
                        t.torsoRotX = 0.40F * ease;
                        t.torsoRotY = 0.50F * ease;
                        t.rArmRotX = -0.70F * ease;
                        t.rArmRotY = 1.08F * ease;
                        t.lArmRotX = -0.58F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.58F) {
                            // 2 nhát ngang-chéo tạo vòng xoáy lửa
                            float u = progress / 0.58F;
                            float wave = Mth.sin(u * Mth.TWO_PI);
                            t.bodyPosY = -1.6F;
                            t.torsoRotX = 0.36F;
                            t.torsoRotY = wave * 0.95F;
                            t.rArmRotX = -1.38F + wave * 0.42F;
                            t.rArmRotY = -wave * 0.95F;
                            t.rArmRotZ = 0.85F;
                        } else {
                            // Xoay người chém hất ngược từ dưới đất lên trời tạo Cột Lửa Phượng Hoàng
                            float u = (progress - 0.58F) / 0.42F;
                            float snap = easeOutCubic(u);
                            t.bodyPosY = Mth.lerp(snap, -1.6F, 2.4F);
                            t.torsoRotX = Mth.lerp(snap, 0.36F, -0.35F);
                            t.torsoRotY = -0.62F;
                            t.rArmRotX = Mth.lerp(snap, -0.35F, -2.85F);
                            t.rArmRotY = 0.22F;
                            t.rArmRotZ = 0.32F;
                        }
                        t.lArmRotX = 0.68F;
                        t.lArmRotZ = -0.55F;
                    } else {
                        t.bodyPosY = -1.2F;
                        t.torsoRotX = -0.18F;
                        t.rArmRotX = -2.45F;
                        t.lArmRotX = 0.55F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "rapid_bite", "fadeless_edge" -> {
                    t.rItemRotX = Mth.PI; // Reverse Grip
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.2F * ease;
                        t.torsoRotX = 0.35F * ease;
                        t.rArmRotX = -1.05F * ease;
                        t.rArmRotY = 0.65F * ease;
                        t.lArmRotX = -0.95F * ease;
                        t.lArmRotY = -0.55F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float freq = "fadeless_edge".equals(skillId) ? 6.0F : 4.0F;
                        float wave = Mth.sin(progress * Mth.PI * freq);
                        t.bodyPosY = -1.9F;
                        t.torsoRotX = 0.44F;
                        t.torsoRotY = wave * 0.72F;
                        t.headRotY = -t.torsoRotY * 0.65F;
                        t.rArmRotX = -1.45F + wave * 0.65F;
                        t.rArmRotY = -0.35F + wave * 0.85F;
                        t.lArmRotX = -1.30F - wave * 0.55F;
                        t.lArmRotY = 0.35F - wave * 0.65F;
                    } else {
                        t.bodyPosY = -1.6F;
                        t.torsoRotX = 0.32F;
                        t.rArmRotX = -1.15F;
                        t.rArmRotY = -0.65F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "shadow_step" -> {
                    t.rItemRotX = Mth.PI; // Reverse Grip backstab
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -4.0F * ease;
                        t.torsoRotX = 0.55F * ease;
                        t.rArmRotX = 0.75F * ease;
                        t.lArmRotX = 0.75F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        t.bodyPosY = -2.4F;
                        t.torsoRotX = 0.58F;
                        t.torsoRotY = Mth.lerp(slashSnap, -0.65F, 0.55F);
                        t.rArmRotX = Mth.lerp(slashSnap, -2.15F, -0.85F);
                        t.rArmRotY = 0.35F;
                        t.lArmRotX = -1.25F;
                        t.lArmRotZ = -0.55F;
                    } else {
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = 0.40F;
                        t.rArmRotX = -0.95F;
                        t.lArmRotX = 0.65F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "brutal_cleave", "laughing_execution" -> {
                    boolean isLaugh = "laughing_execution".equals(skillId);
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.6F * ease;
                        t.torsoRotX = (isLaugh ? 0.42F : 0.25F) * ease;
                        t.torsoRotY = -0.78F * ease;
                        t.rArmRotX = (isLaugh ? 0.65F : -2.25F) * ease;
                        t.rArmRotY = -0.55F * ease;
                        t.lArmRotX = -0.85F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = isLaugh ? 0.25F : 0.54F;
                        t.torsoRotY = Mth.lerp(slashSnap, -0.78F, 0.92F);
                        t.rArmRotX = isLaugh ? Mth.lerp(slashSnap, 0.55F, -2.05F) : Mth.lerp(slashSnap, -2.35F, -0.45F);
                        t.rArmRotY = Mth.lerp(slashSnap, -0.55F, 0.78F);
                        t.rArmRotZ = 0.75F;
                        t.lArmRotX = 0.78F;
                    } else {
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.35F;
                        t.torsoRotY = 0.72F;
                        t.rArmRotX = -1.15F;
                        t.lArmRotX = 0.62F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "spiral_pierce", "cursed_piercer" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.4F * ease;
                        t.torsoRotX = 0.30F * ease;
                        t.torsoRotY = -0.65F * ease;
                        t.rArmRotX = -1.15F * ease;
                        t.lArmRotX = -1.10F * ease;
                        t.lArmRotY = 0.55F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float jab = Mth.sin(progress * Mth.PI * 10.0F) * 0.28F;
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = 0.48F;
                        t.torsoRotY = -0.35F;
                        t.rArmRotX = -1.68F + jab;
                        t.lArmRotX = -1.45F + jab;
                        t.lArmRotY = 0.45F;
                        t.rItemRotX = 1.52F;
                        t.rItemRotY = progress * Mth.TWO_PI * 5.0F;
                    } else {
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.36F;
                        t.rArmRotX = -1.55F;
                        t.rItemRotX = 1.36F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "anvil_strike", "lisbeth_masterwork" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -1.4F * ease;
                        t.torsoRotX = -0.25F * ease;
                        t.rArmRotX = -2.85F * ease;
                        t.lArmRotX = -2.75F * ease;
                        t.lArmRotY = 0.32F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.48F) {
                            float u = progress / 0.48F;
                            t.bodyPosY = 2.6F * Mth.sin(u * Mth.PI);
                            t.torsoRotX = -0.32F;
                            t.rArmRotX = -2.90F;
                            t.lArmRotX = -2.80F;
                        } else {
                            float u = easeOutCubic((progress - 0.48F) / 0.52F);
                            t.bodyPosY = Mth.lerp(u, 1.2F, -2.7F);
                            t.torsoRotX = Mth.lerp(u, -0.32F, 0.72F);
                            t.rArmRotX = Mth.lerp(u, -2.90F, -0.42F);
                            t.lArmRotX = Mth.lerp(u, -2.80F, -0.45F);
                        }
                    } else {
                        t.bodyPosY = -2.4F;
                        t.torsoRotX = 0.62F;
                        t.rArmRotX = -0.48F;
                        t.lArmRotX = -0.50F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "death_reap", "grim_tornado" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.4F * ease;
                        t.torsoRotX = 0.28F * ease;
                        t.torsoRotY = -0.75F * ease;
                        t.rArmRotX = -1.35F * ease;
                        t.rArmRotY = -0.65F * ease;
                        t.lArmRotX = -1.25F * ease;
                        t.lArmRotY = 0.55F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.34F;
                        t.torsoRotY = -0.65F;
                        t.rArmRotX = -1.48F;
                        t.rArmRotZ = 1.15F;
                        t.lArmRotX = -1.42F;
                        t.lArmRotY = -0.45F;
                        t.rItemRotZ = 1.25F;
                    } else {
                        t.bodyPosY = -1.3F;
                        t.torsoRotX = 0.28F;
                        t.torsoRotY = -0.65F;
                        t.rArmRotX = -1.25F;
                        t.lArmRotX = -1.15F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "immortal_hex_shield" -> {
                    t.bodyPosY = -2.2F;
                    t.torsoRotX = 0.22F;
                    t.torsoRotY = 0.35F;
                    t.headRotY = -0.30F;
                    t.rArmRotX = -1.15F;
                    t.rArmRotY = 0.55F;
                    t.lArmRotX = -1.28F;
                    t.lArmRotY = 0.75F;
                    t.lArmRotZ = 0.32F;
                    return applyJitter(t, hitStopJitter);
                }
                case "divine_cross" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.2F * ease;
                        t.torsoRotX = 0.28F * ease;
                        t.torsoRotY = 0.42F * ease;
                        t.lArmRotX = -1.32F * ease;
                        t.lArmRotY = 0.65F * ease;
                        t.rArmRotX = 0.45F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.48F) {
                            // Hit 1: Shield Bash forward
                            float u = easeOutCubic(progress / 0.48F);
                            t.bodyPosY = -1.8F;
                            t.torsoRotX = 0.45F;
                            t.torsoRotY = Mth.lerp(u, 0.42F, -0.35F);
                            t.lArmRotX = -1.48F;
                            t.lArmRotY = 0.15F;
                            t.rArmRotX = -0.75F;
                        } else {
                            // Hit 2: Sword locked across shield -> Divine Cross beam wave
                            float u = easeOutCubic((progress - 0.48F) / 0.52F);
                            t.bodyPosY = -1.6F;
                            t.torsoRotX = 0.38F;
                            t.torsoRotY = Mth.lerp(u, -0.45F, 0.65F);
                            t.rArmRotX = -1.52F;
                            t.rArmRotY = Mth.lerp(u, -0.65F, 0.85F);
                            t.lArmRotX = -1.35F;
                            t.lArmRotY = 0.55F;
                        }
                    } else {
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.28F;
                        t.rArmRotX = -1.25F;
                        t.lArmRotX = -1.28F;
                        t.lArmRotY = 0.62F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "night_sky_enhance" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Stage 1 (0.00-0.58): Heroic upright Alicization display stance - Night Sky Sword held forward-right
                        //   at chest/eye level while left hand reaches INWARD (+lArmRotY) near crossguard to invoke Sacred Arts
                        // Stage 2 (0.58-1.00): Grounded coiled right-flank battle draw as Gigas Cedar tendrils crawl hilt->tip
                        if (progress < 0.58F) {
                            float u = easeOutCubic(progress / 0.58F);
                            t.bodyPosY = -0.45F * u;
                            t.torsoRotX = 0.06F * u;
                            t.torsoRotY = 0.26F * u;
                            t.headRotX = -0.04F * u;
                            t.headRotY = -0.18F * u;
                            t.rArmRotX = -1.24F * u;
                            t.rArmRotY = -0.18F * u;
                            t.rArmRotZ = 0.10F * u;
                            t.rightElbowOverride = 0.24F * u;
                            t.rItemRotX = 0.28F * u;
                            t.lArmRotX = -1.16F * u;
                            t.lArmRotY = 0.46F * u;
                            t.lArmRotZ = -0.14F * u;
                            t.leftElbowOverride = 0.48F * u;
                            t.rLegRotX = -0.14F * u;
                            t.lLegRotX = 0.16F * u;
                        } else {
                            float u = easeInOutQuad((progress - 0.58F) / 0.42F);
                            float tremor = 0.018F * Mth.sin(progress * Mth.PI * 14.0F);
                            t.bodyPosY = Mth.lerp(u, -0.45F, -0.82F);
                            t.torsoRotX = Mth.lerp(u, 0.06F, 0.10F);
                            t.torsoRotY = Mth.lerp(u, 0.26F, 0.58F);
                            t.headRotX = Mth.lerp(u, -0.04F, 0.02F);
                            t.headRotY = Mth.lerp(u, -0.18F, -0.42F);
                            t.rArmRotX = Mth.lerp(u, -1.24F, -1.42F) + tremor;
                            t.rArmRotY = Mth.lerp(u, -0.18F, 0.46F);
                            t.rArmRotZ = Mth.lerp(u, 0.10F, -0.22F) - tremor;
                            t.rightElbowOverride = Mth.lerp(u, 0.24F, 0.36F);
                            t.rItemRotX = Mth.lerp(u, 0.28F, 0.18F);
                            t.lArmRotX = Mth.lerp(u, -1.16F, -0.68F);
                            t.lArmRotY = Mth.lerp(u, 0.46F, 0.26F);
                            t.lArmRotZ = Mth.lerp(u, -0.14F, -0.24F);
                            t.leftElbowOverride = Mth.lerp(u, 0.48F, 0.34F);
                            t.rLegRotX = Mth.lerp(u, -0.14F, -0.26F);
                            t.lLegRotX = Mth.lerp(u, 0.16F, 0.28F);
                        }
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Stage 3a (0.00-0.30): Braced Incarnation Flame eruption right-high
                        // Stage 3b (0.30-0.68): Explosive sweeping one-handed diagonal cleave across the front
                        // Stage 3c (0.68-1.00): Stylish extended follow-through with burning blade
                        if (progress < 0.30F) {
                            float u = easeOutCubic(progress / 0.30F);
                            float surge = 0.022F * Mth.sin(progress * Mth.PI * 16.0F);
                            t.bodyPosY = Mth.lerp(u, -0.82F, -0.92F);
                            t.torsoRotX = Mth.lerp(u, 0.10F, 0.08F);
                            t.torsoRotY = Mth.lerp(u, 0.58F, 0.68F);
                            t.headRotX = 0.02F;
                            t.headRotY = Mth.lerp(u, -0.42F, -0.50F);
                            t.rArmRotX = Mth.lerp(u, -1.42F, -1.52F) + surge;
                            t.rArmRotY = Mth.lerp(u, 0.46F, 0.54F);
                            t.rArmRotZ = Mth.lerp(u, -0.22F, -0.26F);
                            t.rightElbowOverride = Mth.lerp(u, 0.36F, 0.28F);
                            t.rItemRotX = 0.18F;
                            t.lArmRotX = Mth.lerp(u, -0.68F, -0.42F);
                            t.lArmRotY = Mth.lerp(u, 0.26F, 0.18F);
                            t.lArmRotZ = -0.26F;
                            t.leftElbowOverride = 0.32F;
                            t.rLegRotX = -0.28F;
                            t.lLegRotX = 0.30F;
                        } else if (progress < 0.68F) {
                            float u = easeInOutQuad((progress - 0.30F) / 0.38F);
                            t.bodyPosY = Mth.lerp(u, -0.92F, -1.18F);
                            t.torsoRotX = Mth.lerp(u, 0.08F, 0.22F);
                            t.torsoRotY = Mth.lerp(u, 0.68F, -0.82F);
                            t.headRotX = Mth.lerp(u, 0.02F, 0.06F);
                            t.headRotY = Mth.lerp(u, -0.50F, 0.56F);
                            t.rArmRotX = Mth.lerp(u, -1.52F, -0.92F);
                            t.rArmRotY = Mth.lerp(u, 0.54F, -0.86F);
                            t.rArmRotZ = Mth.lerp(u, -0.26F, 0.34F);
                            t.rightElbowOverride = Mth.lerp(u, 0.28F, 0.14F);
                            t.rItemRotX = Mth.lerp(u, 0.18F, -0.45F);
                            t.lArmRotX = Mth.lerp(u, -0.42F, 0.52F);
                            t.lArmRotY = Mth.lerp(u, 0.18F, -0.24F);
                            t.lArmRotZ = Mth.lerp(u, -0.26F, -0.32F);
                            t.leftElbowOverride = Mth.lerp(u, 0.32F, 0.22F);
                            t.rLegRotX = Mth.lerp(u, -0.28F, 0.32F);
                            t.lLegRotX = Mth.lerp(u, 0.30F, -0.34F);
                        } else {
                            float u = easeOutCubic((progress - 0.68F) / 0.32F);
                            t.bodyPosY = Mth.lerp(u, -1.18F, -0.90F);
                            t.torsoRotX = Mth.lerp(u, 0.22F, 0.14F);
                            t.torsoRotY = Mth.lerp(u, -0.82F, -0.62F);
                            t.headRotX = Mth.lerp(u, 0.06F, 0.03F);
                            t.headRotY = Mth.lerp(u, 0.56F, 0.42F);
                            t.rArmRotX = Mth.lerp(u, -0.92F, -1.04F);
                            t.rArmRotY = Mth.lerp(u, -0.86F, -0.64F);
                            t.rArmRotZ = Mth.lerp(u, 0.34F, 0.22F);
                            t.rightElbowOverride = Mth.lerp(u, 0.14F, 0.20F);
                            t.rItemRotX = Mth.lerp(u, -0.45F, -0.30F);
                            t.lArmRotX = Mth.lerp(u, 0.52F, 0.36F);
                            t.lArmRotY = Mth.lerp(u, -0.24F, -0.14F);
                            t.lArmRotZ = Mth.lerp(u, -0.32F, -0.20F);
                            t.leftElbowOverride = Mth.lerp(u, 0.22F, 0.18F);
                            t.rLegRotX = Mth.lerp(u, 0.32F, 0.20F);
                            t.lLegRotX = Mth.lerp(u, -0.34F, -0.22F);
                        }
                    } else {
                        // POST_MOTION: Smooth easeOutCubic return to neutral ready stance across all joints
                        float u = easeOutCubic(progress);
                        t.bodyPosY = Mth.lerp(u, -0.90F, 0.0F);
                        t.torsoRotX = Mth.lerp(u, 0.14F, 0.0F);
                        t.torsoRotY = Mth.lerp(u, -0.62F, 0.0F);
                        t.headRotX = Mth.lerp(u, 0.03F, 0.0F);
                        t.headRotY = Mth.lerp(u, 0.42F, 0.0F);
                        t.rArmRotX = Mth.lerp(u, -1.04F, 0.0F);
                        t.rArmRotY = Mth.lerp(u, -0.64F, 0.0F);
                        t.rArmRotZ = Mth.lerp(u, 0.22F, 0.0F);
                        t.rightElbowOverride = Mth.lerp(u, 0.20F, 0.0F);
                        t.rItemRotX = Mth.lerp(u, -0.30F, 0.0F);
                        t.lArmRotX = Mth.lerp(u, 0.36F, 0.0F);
                        t.lArmRotY = Mth.lerp(u, -0.14F, 0.0F);
                        t.lArmRotZ = Mth.lerp(u, -0.20F, 0.0F);
                        t.leftElbowOverride = Mth.lerp(u, 0.18F, 0.0F);
                        t.rLegRotX = Mth.lerp(u, 0.20F, 0.0F);
                        t.lLegRotX = Mth.lerp(u, -0.22F, 0.0F);
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "night_sky_recollection" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-22 (Saber Excalibur Charge): Hai tay nắm chặt kiếm giơ thẳng đứng 90° lên trời chính giữa thân người
                        float chargeEase = Mth.clamp(progress * 5.5F, 0.0F, 1.0F);
                        t.bodyPosY = -0.5F * chargeEase;
                        t.torsoRotX = -0.18F * chargeEase;
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.16F * chargeEase;
                        t.rArmRotX = -2.72F * chargeEase;
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = 0.22F * chargeEase;
                        t.rightElbowOverride = 0.04F * chargeEase;
                        t.lArmRotX = -2.72F * chargeEase;
                        t.lArmRotY = 0.0F;
                        t.lArmRotZ = -0.22F * chargeEase;
                        t.leftElbowOverride = 0.04F * chargeEase;
                        t.rItemRotX = 1.37F * chargeEase;
                        t.rItemRotZ = 0.21F * chargeEase;
                        t.rLegRotX = -0.18F * chargeEase;
                        t.lLegRotX = 0.22F * chargeEase;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 22-26 (4 ticks): Bổ thẳng hai tay từ đỉnh đầu xuống phía trước; Ticks 26-42 (16 ticks): Giữ nguyên tư thế phóng sóng kiếm
                        float cleaveT = Mth.clamp(progress / (4.0F / 20.0F), 0.0F, 1.0F);
                        float u = easeOutCubic(cleaveT);
                        t.bodyPosY = Mth.lerp(u, -0.5F, -2.0F);
                        t.torsoRotX = Mth.lerp(u, -0.18F, 0.70F);
                        t.torsoRotY = 0.0F;
                        t.headRotX = Mth.lerp(u, -0.16F, -0.38F);
                        t.rArmRotX = Mth.lerp(u, -2.72F, -1.56F);
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = Mth.lerp(u, 0.22F, 0.20F);
                        t.rightElbowOverride = Mth.lerp(u, 0.04F, 0.08F);
                        t.lArmRotX = Mth.lerp(u, -2.72F, -1.52F);
                        t.lArmRotY = 0.0F;
                        t.lArmRotZ = Mth.lerp(u, -0.22F, -0.20F);
                        t.leftElbowOverride = Mth.lerp(u, 0.04F, 0.08F);
                        t.rItemRotX = Mth.lerp(u, 1.37F, 1.57F);
                        t.rItemRotZ = Mth.lerp(u, 0.21F, 0.0F);
                        t.rLegRotX = Mth.lerp(u, -0.18F, -0.56F);
                        t.lLegRotX = Mth.lerp(u, 0.22F, 0.54F);
                    } else {
                        // Ticks 42-48 (6 ticks Recovery): Giữ nguyên tư thế kết thúc trong khi weight giảm mượt 1.0 -> 0.0
                        t.bodyPosY = -2.0F;
                        t.torsoRotX = 0.70F;
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.38F;
                        t.rArmRotX = -1.56F;
                        t.rArmRotY = 0.0F;
                        t.rArmRotZ = 0.20F;
                        t.rightElbowOverride = 0.08F;
                        t.lArmRotX = -1.52F;
                        t.lArmRotY = 0.0F;
                        t.lArmRotZ = -0.20F;
                        t.leftElbowOverride = 0.08F;
                        t.rItemRotX = 1.57F;
                        t.rItemRotZ = 0.0F;
                        t.rLegRotX = -0.56F;
                        t.lLegRotX = 0.54F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "blue_rose_enhance" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-9: Sacred Chant - giơ thẳng Blue Rose Sword 90° lên trời (khớp 100% với Pha 1 Bloom, Blue Rose)
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge; // ForeArm -12°
                        t.rItemRotX = 1.954F * charge;
                        t.lArmRotX = -2.618F * charge;  // -150°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 10-15: Ground Plunge - gập người cắm mũi kiếm chếch xuống đất 1.2 blocks trước chân
                        float u = easeOutCubic(progress);
                        t.bodyPosY = Mth.lerp(u, -0.4F, -2.2F);
                        t.torsoRotX = Mth.lerp(u, -0.384F, 0.733F); // +24° + +18° = +42°
                        t.torsoRotY = Mth.lerp(u, 0.0F, -0.175F);   // -5° + -5° = -10°
                        t.headRotX = Mth.lerp(u, -0.20F, 0.20F);
                        t.rArmRotX = Mth.lerp(u, -2.932F, -0.436F); // -25°
                        t.rArmRotY = Mth.lerp(u, 0.087F, -0.175F);  // -10°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.349F); // -20°
                        t.rItemRotX = Mth.lerp(u, 1.954F, -1.658F); // -95° negative pitch forward-down
                        t.lArmRotX = Mth.lerp(u, -2.618F, -0.611F); // -35°
                        t.lArmRotY = Mth.lerp(u, -0.262F, -0.524F); // -30°
                        t.lArmRotZ = Mth.lerp(u, 0.262F, -0.262F);  // -15°
                        t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.250F);
                        t.rLegRotX = Mth.lerp(u, 0.0F, -0.489F);    // -28°
                        t.lLegRotX = Mth.lerp(u, 0.0F, 0.450F);
                    } else {
                        // Ticks 16-27 Hold + 28-32 Recovery
                        t.bodyPosY = -2.2F;
                        t.torsoRotX = 0.733F;
                        t.torsoRotY = -0.175F;
                        t.headRotX = 0.20F;
                        t.rArmRotX = -0.436F;
                        t.rArmRotY = -0.175F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.349F;
                        t.rItemRotX = -1.658F;
                        t.lArmRotX = -0.611F;
                        t.lArmRotY = -0.524F;
                        t.lArmRotZ = -0.262F;
                        t.leftElbowOverride = 0.250F;
                        t.rLegRotX = -0.489F;
                        t.lLegRotX = 0.450F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "blue_rose_recollection" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-14: Sacred Recollection Chant - giơ cao Blue Rose Sword thẳng đứng +Y lên trời (GIỮ NGUYÊN 100%)
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge; // ForeArm -12°
                        t.rItemRotX = 1.954F * charge;
                        t.lArmRotX = -2.618F * charge;  // -150°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 15-20 (5/8): Two-Handed Vertical Earth Plunge (Tool_R negative -110° forward-down into ground)
                        float plungeT = Mth.clamp(progress / (5.0F / 8.0F), 0.0F, 1.0F);
                        float u = easeOutCubic(plungeT);
                        t.bodyPosY = Mth.lerp(u, -0.4F, -2.2F);
                        t.torsoRotX = Mth.lerp(u, -0.384F, 0.663F); // Torso +22° + Chest +16° = +38°
                        t.torsoRotY = 0.0F;
                        t.headRotX = Mth.lerp(u, -0.20F, 0.209F);   // +12°
                        t.rArmRotX = Mth.lerp(u, -2.932F, -0.873F); // -50°
                        t.rArmRotY = Mth.lerp(u, 0.087F, -0.175F);  // -10°
                        t.rArmRotZ = 0.0F;                          // 0° Roll
                        t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.349F); // -20°
                        t.rItemRotX = Mth.lerp(u, 1.954F, -1.920F); // -110° negative pitch folds blade forward-down into earth
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = Mth.lerp(u, -2.618F, -0.873F); // -50°
                        t.lArmRotY = Mth.lerp(u, -0.262F, 0.349F);  // +20°
                        t.lArmRotZ = Mth.lerp(u, 0.262F, 0.0F);     // 0° Roll
                        t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.349F);  // -20°
                        t.rLegRotX = Mth.lerp(u, 0.0F, -0.436F);    // -25°
                        t.lLegRotX = Mth.lerp(u, 0.0F, 0.436F);     // +25°
                    } else {
                        // Ticks 23-72 (50t Freeze Hold) + Ticks 73-80 Smooth Pull-out Recovery
                        t.bodyPosY = -2.2F;
                        t.torsoRotX = 0.663F;
                        t.torsoRotY = 0.0F;
                        t.headRotX = 0.209F;
                        t.rArmRotX = -0.873F;
                        t.rArmRotY = -0.175F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.349F;
                        t.rItemRotX = -1.920F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -0.873F;
                        t.lArmRotY = 0.349F;
                        t.lArmRotZ = 0.0F;
                        t.leftElbowOverride = 0.349F;
                        t.rLegRotX = -0.436F;
                        t.lLegRotX = 0.436F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "red_rose_enhance" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-9: Overhead Crimson Chant - copy 100% thông số Pha 1 của Bloom, Blue Rose (kiếm chĩa thẳng 90° +Y lên trời)
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge; // ForeArm -12°
                        t.rItemRotX = 1.954F * charge;
                        t.lArmRotX = -2.618F * charge;  // -150°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 10-16: One-Handed Right-Foot Lunge & Downward Ground Cleave
                        float u = easeOutCubic(progress);
                        t.bodyPosY = Mth.lerp(u, -0.4F, -2.2F);
                        t.torsoRotX = Mth.lerp(u, -0.384F, 0.628F); // Torso +20° + Chest +16°
                        t.torsoRotY = Mth.lerp(u, 0.0F, -0.384F);   // Torso -10° + Chest -12°
                        t.headRotX = Mth.lerp(u, -0.20F, 0.20F);
                        t.rArmRotX = Mth.lerp(u, -2.932F, -0.611F); // -35°
                        t.rArmRotY = Mth.lerp(u, 0.087F, -0.175F);  // -10°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.349F); // -20°
                        t.rItemRotX = Mth.lerp(u, 1.954F, -1.658F); // -95° negative pitch forward-down
                        t.lArmRotX = Mth.lerp(u, -2.618F, -0.611F); // -35°
                        t.lArmRotY = Mth.lerp(u, -0.262F, -0.611F); // -35°
                        t.lArmRotZ = Mth.lerp(u, 0.262F, -0.349F);  // -20°
                        t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.250F);
                        t.rLegRotX = Mth.lerp(u, 0.0F, -0.454F);    // -26°
                        t.lLegRotX = Mth.lerp(u, 0.0F, 0.450F);
                    } else {
                        // Ticks 17-29 (13t Freeze Hold) + Ticks 30-34 Smooth Recovery
                        t.bodyPosY = -2.2F;
                        t.torsoRotX = 0.628F;
                        t.torsoRotY = -0.384F;
                        t.headRotX = 0.20F;
                        t.rArmRotX = -0.611F;
                        t.rArmRotY = -0.175F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.349F;
                        t.rItemRotX = -1.658F;
                        t.lArmRotX = -0.611F;
                        t.lArmRotY = -0.611F;
                        t.lArmRotZ = -0.349F;
                        t.leftElbowOverride = 0.250F;
                        t.rLegRotX = -0.454F;
                        t.lLegRotX = 0.450F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "red_rose_recollection" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-14: High Chant - copy y hệt 100% Pha 1 của Bloom, Blue Rose (giơ kiếm thẳng đứng +Y lên trời)
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge;
                        t.rItemRotX = 1.954F * charge;
                        t.lArmRotX = -2.618F * charge;  // -150°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 15-20 (5/8): Two-Handed Vertical Earth Plunge (Tool_R negative -110° forward-down into ground)
                        float plungeT = Mth.clamp(progress / (5.0F / 8.0F), 0.0F, 1.0F);
                        float u = easeOutCubic(plungeT);
                        t.bodyPosY = Mth.lerp(u, -0.4F, -2.2F);
                        t.torsoRotX = Mth.lerp(u, -0.384F, 0.663F); // Torso +22° + Chest +16° = +38°
                        t.torsoRotY = 0.0F;
                        t.headRotX = Mth.lerp(u, -0.20F, 0.209F);   // +12°
                        t.rArmRotX = Mth.lerp(u, -2.932F, -0.873F); // -50°
                        t.rArmRotY = Mth.lerp(u, 0.087F, -0.175F);  // -10°
                        t.rArmRotZ = 0.0F;                          // 0° Roll
                        t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.349F); // -20°
                        t.rItemRotX = Mth.lerp(u, 1.954F, -1.920F); // -110° negative pitch folds blade forward-down into earth
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = Mth.lerp(u, -2.618F, -0.873F); // -50°
                        t.lArmRotY = Mth.lerp(u, -0.262F, 0.349F);  // +20°
                        t.lArmRotZ = Mth.lerp(u, 0.262F, 0.0F);     // 0° Roll
                        t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.349F);  // -20°
                        t.rLegRotX = Mth.lerp(u, 0.0F, -0.436F);    // -25°
                        t.lLegRotX = Mth.lerp(u, 0.0F, 0.436F);     // +25°
                    } else {
                        // Ticks 23-72 (50t Freeze Hold) + Ticks 73-80 Smooth Pull-out Recovery
                        t.bodyPosY = -2.2F;
                        t.torsoRotX = 0.663F;
                        t.torsoRotY = 0.0F;
                        t.headRotX = 0.209F;
                        t.rArmRotX = -0.873F;
                        t.rArmRotY = -0.175F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.349F;
                        t.rItemRotX = -1.920F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -0.873F;
                        t.lArmRotY = 0.349F;
                        t.lArmRotZ = 0.0F;
                        t.leftElbowOverride = 0.349F;
                        t.rLegRotX = -0.436F;
                        t.lLegRotX = 0.436F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "fragrant_olive_enhance" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-9 (10 ticks): Sacred Chant Overhead - Arm_R -168°/+5°/0°, ForeArm_R -12°, Tool_R 0°/0°/0°
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge; // ForeArm_R -12°
                        t.rItemRotX = 0.0F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -2.443F * charge;  // -140°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 10-16 (7 ticks): Alice's Forward Petal-Command Extension (Arm_R -85°/-8°/0°, ForeArm_R -5°, Tool_R +5°)
                        float u = smoothStep(progress);
                        t.bodyPosY = Mth.lerp(u, -0.4F, -0.6F);
                        t.torsoRotX = Mth.lerp(u, -0.384F, 0.244F);  // Torso +8° + Chest +6° = +14°
                        t.torsoRotY = Mth.lerp(u, 0.0F, 0.576F);     // Torso +15° + Chest +18° = +33°
                        t.torsoRotZ = 0.0F;
                        t.headRotX = Mth.lerp(u, -0.20F, 0.05F);
                        t.rArmRotX = Mth.lerp(u, -2.932F, -1.484F);  // -85°
                        t.rArmRotY = Mth.lerp(u, 0.087F, -0.140F);   // -8°
                        t.rArmRotZ = 0.0F;                           // 0°
                        t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.087F); // ForeArm_R -5°
                        t.rItemRotX = Mth.lerp(u, 0.0F, 0.087F);     // Tool_R +5°
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = Mth.lerp(u, -2.443F, -1.484F);  // -85°
                        t.lArmRotY = -0.262F;                        // -15°
                        t.lArmRotZ = Mth.lerp(u, 0.262F, 0.0F);      // 0°
                        t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.175F);  // ForeArm_L -10°
                    } else {
                        // Ticks 17-27 (11t Freeze Hold) + Ticks 28-32 Smooth Recovery
                        t.bodyPosY = -0.6F;
                        t.torsoRotX = 0.244F;
                        t.torsoRotY = 0.576F;
                        t.torsoRotZ = 0.0F;
                        t.headRotX = 0.05F;
                        t.rArmRotX = -1.484F;
                        t.rArmRotY = -0.140F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.087F;
                        t.rItemRotX = 0.087F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -1.484F;
                        t.lArmRotY = -0.262F;
                        t.lArmRotZ = 0.0F;
                        t.leftElbowOverride = 0.175F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "fragrant_olive_recollection" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Ticks 0-15 (16 ticks): Sacred Recollection Chant Overhead - Arm_R -168°/+5°/0°, ForeArm_R -12°, Tool_R 0°/0°/0°
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge; // ForeArm_R -12°
                        t.rItemRotX = 0.0F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -2.618F * charge;  // -150°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Ticks 16-23 (8 ticks): Alice's Tempest Command Extension (Arm_R -85°/-8°/0°, ForeArm_R -5°, Tool_R +5°)
                        float u = easeOutCubic(progress);
                        t.bodyPosY = Mth.lerp(u, -0.4F, -1.2F);
                        t.torsoRotX = Mth.lerp(u, -0.384F, 0.489F);  // Torso +16° + Chest +12° = +28°
                        t.torsoRotY = Mth.lerp(u, 0.0F, -0.384F);    // Torso -10° + Chest -12° = -22°
                        t.torsoRotZ = 0.0F;
                        t.headRotX = Mth.lerp(u, -0.20F, 0.087F);    // Head Pitch +5°
                        t.rArmRotX = Mth.lerp(u, -2.932F, -1.484F);  // -85°
                        t.rArmRotY = Mth.lerp(u, 0.087F, -0.140F);   // -8°
                        t.rArmRotZ = 0.0F;                           // 0°
                        t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.087F); // ForeArm_R -5°
                        t.rItemRotX = Mth.lerp(u, 0.0F, 0.087F);     // Tool_R +5°
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = Mth.lerp(u, -2.618F, -1.396F);  // -80°
                        t.lArmRotY = Mth.lerp(u, -0.262F, 0.262F);   // +15°
                        t.lArmRotZ = Mth.lerp(u, 0.262F, 0.0F);      // 0°
                        t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.262F);  // ForeArm_L -15°
                        t.rLegRotX = Mth.lerp(u, 0.0F, -0.436F);     // Thigh_R -25°
                        t.lLegRotX = Mth.lerp(u, 0.0F, 0.262F);
                    } else {
                        // Ticks 24-68 (45t Freeze Hold) + Ticks 69-76 Smooth Recovery
                        t.bodyPosY = -1.2F;
                        t.torsoRotX = 0.489F;
                        t.torsoRotY = -0.384F;
                        t.torsoRotZ = 0.0F;
                        t.headRotX = 0.087F;
                        t.rArmRotX = -1.484F;
                        t.rArmRotY = -0.140F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.087F;
                        t.rItemRotX = 0.087F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -1.396F;
                        t.lArmRotY = 0.262F;
                        t.lArmRotZ = 0.0F;
                        t.leftElbowOverride = 0.262F;
                        t.rLegRotX = -0.436F;
                        t.lLegRotX = 0.262F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "time_piercing_enhance" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Phase 1 (Tick 0 -> 7 = 8 ticks): Bercouli plants wide warrior footing & chambers Time Piercing Sword above right shoulder (Tool_R 0°/0°/0°)
                        float charge = smoothStep(progress * 1.35F);
                        t.bodyPosY = -1.2F * charge;
                        t.torsoRotX = -0.192F * charge; // Torso -5° + Chest -6° = -11° (-0.192F)
                        t.torsoRotY = 1.012F * charge;  // Torso +28° + Chest +30° = +58° (+1.012F)
                        t.torsoRotZ = -0.14F * charge;  // Coiled lean back-right into the chambered broadsword
                        t.headRotX = 0.04F * charge;
                        t.headRotY = -0.52F * charge;
                        t.rArmRotX = -1.920F * charge;  // -110°
                        t.rArmRotY = 0.698F * charge;   // +40°
                        t.rArmRotZ = 1.047F * charge;   // +60°
                        t.rightElbowOverride = 0.349F * charge; // ForeArm_R -20°
                        t.rItemRotX = 0.0F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -0.92F * charge;   // Forward balance guard during windup
                        t.lArmRotY = -0.45F * charge;
                        t.lArmRotZ = -0.22F * charge;
                        t.leftElbowOverride = 0.52F * charge;
                        t.rLegRotX = 0.26F * charge;    // Right leg coiled back loaded with weight
                        t.lLegRotX = -0.34F * charge;   // Left foot planted forward firmly
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Phase 2 (Tick 8 -> 14 = 7 ticks): Explosive 160° Spatial-Temporal Broadsword Cleave from Right to Left (Tool_R 0°/0°/0°)
                        float inv = 1.0F - Mth.clamp(progress, 0.0F, 1.0F);
                        float u = 1.0F - inv * inv * inv * inv; // Crisp whip-acceleration cleave
                        t.bodyPosY = Mth.lerp(u, -1.2F, -1.9F);
                        t.torsoRotX = Mth.lerp(u, -0.192F, 0.454F); // Torso +14° + Chest +12° = +26° (+0.454F)
                        t.torsoRotY = Mth.lerp(u, 1.012F, -1.082F); // Torso -30° + Chest -32° = -62° (-1.082F)
                        t.torsoRotZ = Mth.lerp(u, -0.14F, 0.18F);   // Drive torso weight into follow-through
                        t.headRotX = Mth.lerp(u, 0.04F, 0.08F);
                        t.headRotY = -t.torsoRotY * 0.55F;
                        t.rArmRotX = Mth.lerp(u, -1.920F, -1.396F); // -80°
                        t.rArmRotY = Mth.lerp(u, 0.698F, -1.047F);  // -60°
                        t.rArmRotZ = Mth.lerp(u, 1.047F, -1.309F);  // -75°
                        t.rightElbowOverride = Mth.lerp(u, 0.349F, 0.262F); // ForeArm_R -15°
                        t.rItemRotX = 0.0F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        // Dynamic left-arm counterweight sweep backward-outward as broadsword cleaves left
                        t.lArmRotX = Mth.lerp(u, -0.92F, 0.42F);
                        t.lArmRotY = Mth.lerp(u, -0.45F, 0.48F);
                        t.lArmRotZ = Mth.lerp(u, -0.22F, -0.78F);
                        t.leftElbowOverride = Mth.lerp(u, 0.52F, 0.22F);
                        t.rLegRotX = Mth.lerp(u, 0.26F, -0.48F);    // Deep forward lunge anchor
                        t.lLegRotX = Mth.lerp(u, -0.34F, 0.36F);
                    } else {
                        // Phase 3 (Tick 15 -> 32): Ticks 15 -> 26 (12t Freeze Frame Hold through Tick 25 Rupture) + Ticks 27 -> 32 smooth fade
                        t.bodyPosY = -1.9F;
                        t.torsoRotX = 0.454F;
                        t.torsoRotY = -1.082F;
                        t.torsoRotZ = 0.18F;
                        t.headRotX = 0.08F;
                        t.headRotY = 0.595F;
                        t.rArmRotX = -1.396F;
                        t.rArmRotY = -1.047F;
                        t.rArmRotZ = -1.309F;
                        t.rightElbowOverride = 0.262F;
                        t.rItemRotX = 0.0F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = 0.42F;
                        t.lArmRotY = 0.48F;
                        t.lArmRotZ = -0.78F;
                        t.leftElbowOverride = 0.22F;
                        t.rLegRotX = -0.48F;
                        t.lLegRotX = 0.36F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "time_piercing_recollection" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Phase 1 (Tick 0 -> 18 = 19 ticks): Summon System Clock Overhead (Arm_R -168°/+5°/0°, ForeArm_R -12°, Tool_R 0°/0°/0°)
                        float charge = smoothStep(progress * 2.5F);
                        t.bodyPosY = -0.4F * charge;
                        t.torsoRotX = -0.384F * charge; // Torso -10° + Chest -12°
                        t.torsoRotY = 0.0F;
                        t.headRotX = -0.20F * charge;
                        t.rArmRotX = -2.932F * charge;  // -168°
                        t.rArmRotY = 0.087F * charge;   // +5°
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.209F * charge; // ForeArm_R -12°
                        t.rItemRotX = 0.0F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -2.618F * charge;  // -150°
                        t.lArmRotY = -0.262F * charge;  // -15°
                        t.lArmRotZ = 0.262F * charge;   // +15°
                        t.leftElbowOverride = 0.209F * charge;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float actTick = progress * 31.0F;
                        if (actTick <= 26.0F) {
                            // Phase 2A (Tick 19 -> 44 = 26 ticks): High Daijodan Time-Rewind Charge (Tool_R 0°/0°/0°)
                            float u = smoothStep(Math.min(1.0F, actTick / 5.0F));
                            t.bodyPosY = Mth.lerp(u, -0.4F, -0.9F);
                            t.torsoRotX = -0.384F;                      // Torso -12° + Chest -10° = -22° (-0.384F)
                            t.torsoRotY = Mth.lerp(u, 0.0F, 0.733F);    // Torso +20° + Chest +22° = +42° (+0.733F)
                            t.torsoRotZ = 0.0F;
                            t.headRotX = Mth.lerp(u, -0.20F, -0.08F);
                            t.headRotY = Mth.lerp(u, 0.0F, -0.35F);
                            t.rArmRotX = Mth.lerp(u, -2.932F, -2.356F); // -135°
                            t.rArmRotY = Mth.lerp(u, 0.087F, 0.314F);   // +18°
                            t.rArmRotZ = 0.0F;                          // 0°
                            t.rightElbowOverride = Mth.lerp(u, 0.209F, 0.611F); // -35°
                            t.rItemRotX = 0.0F;
                            t.rItemRotY = 0.0F;
                            t.rItemRotZ = 0.0F;
                            t.lArmRotX = Mth.lerp(u, -2.618F, -2.182F); // -125°
                            t.lArmRotY = Mth.lerp(u, -0.262F, -0.349F); // -20°
                            t.lArmRotZ = 0.262F;                        // +15°
                            t.leftElbowOverride = Mth.lerp(u, 0.209F, 0.524F);  // -30°
                            t.rLegRotX = Mth.lerp(u, 0.0F, 0.209F);
                            t.lLegRotX = Mth.lerp(u, 0.0F, -0.209F);
                        } else {
                            // Phase 2B (Tick 45 -> 49 = 5 ticks): Uragiri Past-Severing Low Forward Cleave (Torso +20°/-10°, Arm_R -45°/-8°, ForeArm_R -20°, Tool_R +15°)
                            float u = easeOutCubic((actTick - 26.0F) / 5.0F);
                            t.bodyPosY = Mth.lerp(u, -0.9F, -1.8F);
                            t.torsoRotX = Mth.lerp(u, -0.384F, 0.349F);  // +20°
                            t.torsoRotY = Mth.lerp(u, 0.733F, -0.175F);  // -10°
                            t.torsoRotZ = 0.0F;
                            t.headRotX = Mth.lerp(u, -0.08F, 0.14F);
                            t.headRotY = Mth.lerp(u, -0.35F, 0.24F);
                            t.rArmRotX = Mth.lerp(u, -2.356F, -0.785F);  // -45°
                            t.rArmRotY = Mth.lerp(u, 0.314F, -0.140F);   // -8°
                            t.rArmRotZ = 0.0F;                           // 0°
                            t.rightElbowOverride = Mth.lerp(u, 0.611F, 0.349F); // ForeArm_R -20°
                            t.rItemRotX = Mth.lerp(u, 0.0F, 0.262F);     // Tool_R +15°
                            t.rItemRotY = 0.0F;
                            t.rItemRotZ = 0.0F;
                            t.lArmRotX = Mth.lerp(u, -2.182F, -0.611F);  // -35°
                            t.lArmRotY = Mth.lerp(u, -0.349F, -0.524F);  // -30°
                            t.lArmRotZ = Mth.lerp(u, 0.262F, -0.349F);   // -20°
                            t.leftElbowOverride = Mth.lerp(u, 0.524F, 0.349F);
                            t.rLegRotX = Mth.lerp(u, 0.209F, -0.489F);   // Thigh_R -28° (& Leg_R +28° via rightKnee)
                            t.lLegRotX = Mth.lerp(u, -0.209F, 0.314F);
                        }
                    } else {
                        // Phase 3 (Tick 50 -> 70): Ticks 50 -> 63 (14t Freeze Frame Hold) + Ticks 64 -> 70 smooth recovery
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = 0.349F;
                        t.torsoRotY = -0.175F;
                        t.torsoRotZ = 0.0F;
                        t.headRotX = 0.14F;
                        t.headRotY = 0.24F;
                        t.rArmRotX = -0.785F;
                        t.rArmRotY = -0.140F;
                        t.rArmRotZ = 0.0F;
                        t.rightElbowOverride = 0.349F;
                        t.rItemRotX = 0.262F;
                        t.rItemRotY = 0.0F;
                        t.rItemRotZ = 0.0F;
                        t.lArmRotX = -0.611F;
                        t.lArmRotY = -0.524F;
                        t.lArmRotZ = -0.349F;
                        t.leftElbowOverride = 0.349F;
                        t.rLegRotX = -0.489F;
                        t.lLegRotX = 0.314F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "heaven_piercing_enhance" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Chĩa thẳng mũi kiếm về trước, tay trái đỡ cổ tay phải tích tụ Quả Cầu Mặt Trời
                        t.bodyPosY = -1.8F * ease;
                        t.torsoRotX = 0.20F * ease;
                        t.torsoRotY = -0.45F * ease;
                        t.headRotY = 0.40F * ease;
                        t.rArmRotX = -1.62F * ease;
                        t.rArmRotY = 0.08F * ease;
                        t.lArmRotX = -1.38F * ease;
                        t.lArmRotY = -0.52F * ease;
                        t.rItemRotX = 1.45F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // Khóa chặt mũi kiếm bắn tia Laser Mặt Trời siêu nhiệt 35 blocks
                        t.bodyPosY = -1.6F;
                        t.torsoRotX = 0.14F;
                        t.torsoRotY = -0.32F;
                        t.headRotY = 0.28F;
                        t.rArmRotX = -1.68F;
                        t.rArmRotY = 0.05F;
                        t.lArmRotX = -1.42F;
                        t.lArmRotY = -0.48F;
                        t.rItemRotX = 1.50F;
                    } else {
                        t.bodyPosY = -1.2F;
                        t.torsoRotX = 0.08F;
                        t.rArmRotX = -1.52F;
                        t.rItemRotX = 1.35F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "heaven_piercing_recollection" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        // Seraphic levitation raising the Heaven Piercing Sword skyward to invoke the 7 Solar Pillars
                        t.bodyPosY = 1.85F * ease;
                        t.torsoRotX = -0.22F * ease;
                        t.headRotX = -0.26F * ease;
                        t.rArmRotX = -3.02F * ease;
                        t.rArmRotZ = 0.16F * ease;
                        t.rItemRotX = 0.08F * ease;
                        t.lArmRotX = -2.02F * ease;
                        t.lArmRotZ = -0.44F * ease;
                        t.rLegRotX = 0.24F * ease;
                        t.lLegRotX = -0.14F * ease;
                        t.rLegRotZ = 0.08F * ease;
                        t.lLegRotZ = -0.08F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.80F) {
                            // Beat 1 (0..80%): Ascend serenely while sweeping arms wide then compressing the 7 pillars into the Miniature Sun
                            float conv = progress / 0.80F;
                            float hoverWave = Mth.sin(conv * Mth.PI * 2.0F) * 0.10F;
                            float wideArch = Mth.sin(conv * Mth.PI);
                            t.bodyPosY = Mth.lerp(easeOutCubic(conv), 1.85F, 2.55F) + hoverWave;
                            t.torsoRotX = Mth.lerp(conv, -0.22F, -0.10F);
                            t.headRotX = Mth.lerp(conv, -0.26F, -0.08F);
                            t.rArmRotX = Mth.lerp(conv, -3.02F, -2.62F);
                            t.rArmRotZ = 0.16F + 0.72F * wideArch;
                            t.rItemRotX = 0.08F;
                            t.lArmRotX = Mth.lerp(conv, -2.02F, -1.62F);
                            t.lArmRotZ = -0.44F - 0.52F * wideArch;
                            t.rLegRotX = 0.26F + 0.06F * wideArch;
                            t.lLegRotX = -0.16F - 0.05F * wideArch;
                            t.rLegRotZ = 0.09F;
                            t.lLegRotZ = -0.09F;
                        } else {
                            // Beat 2 (80..100%): Authoritative Judgment Decree downward point/slash synchronizing with Supernova detonation
                            float dec = easeOutCubic((progress - 0.80F) / 0.20F);
                            t.bodyPosY = Mth.lerp(dec, 2.55F, 2.10F);
                            t.torsoRotX = Mth.lerp(dec, -0.10F, 0.34F);
                            t.torsoRotY = Mth.lerp(dec, 0.0F, -0.22F);
                            t.headRotX = Mth.lerp(dec, -0.08F, 0.16F);
                            t.rArmRotX = Mth.lerp(dec, -2.62F, -0.94F);
                            t.rArmRotZ = Mth.lerp(dec, 0.24F, 0.06F);
                            t.rItemRotX = Mth.lerp(dec, 0.08F, 1.24F);
                            t.lArmRotX = Mth.lerp(dec, -1.62F, 0.36F);
                            t.lArmRotZ = Mth.lerp(dec, -0.44F, -0.76F);
                            t.rLegRotX = Mth.lerp(dec, 0.26F, 0.34F);
                            t.lLegRotX = Mth.lerp(dec, -0.16F, -0.26F);
                            t.rLegRotZ = 0.08F;
                            t.lLegRotZ = -0.08F;
                        }
                    } else {
                        // Noble seraphic descent returning cleanly to combat stance
                        float inv = 1.0F - ease;
                        t.bodyPosY = 2.10F * inv;
                        t.torsoRotX = 0.34F * inv;
                        t.torsoRotY = -0.22F * inv;
                        t.headRotX = 0.16F * inv;
                        t.rArmRotX = -0.94F * inv;
                        t.rArmRotZ = 0.06F * inv;
                        t.rItemRotX = 1.24F * inv;
                        t.lArmRotX = 0.36F * inv;
                        t.lArmRotZ = -0.76F * inv;
                        t.rLegRotX = 0.34F * inv;
                        t.lLegRotX = -0.26F * inv;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "object_eraser_authority" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        if (progress < 0.72F) {
                            // Beat 0A (0..72%): Composed Cardinal Administrator stance — left hand invokes & taps floating Console, right hand coils Object Eraser at hip
                            float u = easeOutCubic(progress / 0.72F);
                            float tapWave = Mth.sin(u * Mth.PI * 3.0F) * 0.06F;
                            t.bodyPosY = -0.85F * u;
                            t.torsoRotX = 0.14F * u;
                            t.torsoRotY = 0.26F * u;
                            t.headRotY = -0.20F * u;
                            t.lArmRotX = (-1.50F + tapWave) * u;
                            t.lArmRotY = 0.34F * u;
                            t.lArmRotZ = -0.14F * u;
                            t.rArmRotX = -0.62F * u;
                            t.rArmRotY = -0.78F * u;
                            t.rArmRotZ = 0.48F * u;
                            t.rItemRotX = 0.55F * u;
                            t.rLegRotX = 0.28F * u;
                            t.lLegRotX = -0.34F * u;
                        } else {
                            // Beat 0B (72..100%): Target-ID Lock confirmation jab + deep Glitch-Step coil
                            float c = easeOutCubic((progress - 0.72F) / 0.28F);
                            t.bodyPosY = Mth.lerp(c, -0.85F, -1.48F);
                            t.torsoRotX = Mth.lerp(c, 0.14F, 0.26F);
                            t.torsoRotY = Mth.lerp(c, 0.26F, -0.52F);
                            t.headRotY = Mth.lerp(c, -0.20F, 0.36F);
                            t.lArmRotX = Mth.lerp(c, -1.50F, -1.68F);
                            t.lArmRotY = Mth.lerp(c, 0.34F, 0.22F);
                            t.lArmRotZ = -0.14F;
                            t.rArmRotX = Mth.lerp(c, -0.62F, -0.48F);
                            t.rArmRotY = Mth.lerp(c, -0.78F, -0.92F);
                            t.rArmRotZ = Mth.lerp(c, 0.48F, 0.62F);
                            t.rItemRotX = Mth.lerp(c, 0.55F, 0.38F);
                            t.rLegRotX = Mth.lerp(c, 0.28F, 0.46F);
                            t.lLegRotX = Mth.lerp(c, -0.34F, -0.52F);
                        }
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.42F) {
                            // Beat 1 (0..42%): Blazing Pass-Through Glitch-Step diagonal Reality-Tear Cleave!
                            float s = easeOutCubic(progress / 0.42F);
                            t.bodyPosY = Mth.lerp(s, -1.85F, -1.35F);
                            t.torsoRotX = Mth.lerp(s, 0.46F, 0.32F);
                            t.torsoRotY = Mth.lerp(s, -0.52F, 0.96F);
                            t.headRotY = -t.torsoRotY * 0.68F;
                            t.lArmRotX = Mth.lerp(s, -1.68F, 0.48F);
                            t.lArmRotY = Mth.lerp(s, 0.22F, -0.35F);
                            t.lArmRotZ = Mth.lerp(s, -0.14F, -0.52F);
                            t.rArmRotX = Mth.lerp(s, -0.48F, -1.88F);
                            t.rArmRotY = Mth.lerp(s, -0.92F, 0.92F);
                            t.rArmRotZ = Mth.lerp(s, 0.62F, -0.52F);
                            t.rItemRotX = Mth.lerp(s, 0.38F, 1.35F);
                            t.rLegRotX = Mth.lerp(s, 0.52F, -0.44F);
                            t.lLegRotX = Mth.lerp(s, -0.56F, 0.48F);
                        } else if (progress < 0.78F) {
                            // Beat 2 (42..78%): Icy Administrator Dead-Stop Brake — sword angled downward-right, left hand returns to Console
                            float b = easeOutCubic((progress - 0.42F) / 0.36F);
                            t.bodyPosY = Mth.lerp(b, -1.35F, -0.32F);
                            t.torsoRotX = Mth.lerp(b, 0.32F, 0.06F);
                            t.torsoRotY = Mth.lerp(b, 0.96F, -0.26F);
                            t.headRotY = Mth.lerp(b, -0.65F, 0.22F);
                            t.lArmRotX = Mth.lerp(b, 0.48F, -1.58F);
                            t.lArmRotY = Mth.lerp(b, -0.35F, 0.24F);
                            t.lArmRotZ = Mth.lerp(b, -0.52F, -0.10F);
                            t.rArmRotX = Mth.lerp(b, -1.88F, -0.42F);
                            t.rArmRotY = Mth.lerp(b, 0.92F, -0.24F);
                            t.rArmRotZ = Mth.lerp(b, -0.52F, 0.46F);
                            t.rItemRotX = Mth.lerp(b, 1.35F, 0.72F);
                            t.rLegRotX = Mth.lerp(b, -0.44F, 0.16F);
                            t.lLegRotX = Mth.lerp(b, 0.48F, -0.18F);
                        } else {
                            // Beat 3 (78..100%): [EXECUTE: DELETE_OBJECT] sharp left-hand downward console snap!
                            float snap = easeOutCubic((progress - 0.78F) / 0.22F);
                            t.bodyPosY = Mth.lerp(snap, -0.32F, -0.58F);
                            t.torsoRotX = Mth.lerp(snap, 0.06F, 0.20F);
                            t.torsoRotY = Mth.lerp(snap, -0.26F, 0.14F);
                            t.headRotX = 0.10F * snap;
                            t.headRotY = Mth.lerp(snap, 0.22F, -0.12F);
                            t.lArmRotX = Mth.lerp(snap, -1.58F, -0.88F);
                            t.lArmRotY = Mth.lerp(snap, 0.24F, 0.08F);
                            t.lArmRotZ = Mth.lerp(snap, -0.10F, -0.46F);
                            t.rArmRotX = -0.42F;
                            t.rArmRotY = -0.24F;
                            t.rArmRotZ = Mth.lerp(snap, 0.46F, 0.56F);
                            t.rItemRotX = 0.72F;
                            t.rLegRotX = 0.18F;
                            t.lLegRotX = -0.20F;
                        }
                    } else {
                        // Dignified post-execution return: brief hold (0..22%) then smooth blend to neutral
                        float ret = progress <= 0.22F ? 0.0F : easeOutCubic((progress - 0.22F) / 0.78F);
                        float inv = 1.0F - ret;
                        t.bodyPosY = -0.58F * inv;
                        t.torsoRotX = 0.20F * inv;
                        t.torsoRotY = 0.14F * inv;
                        t.headRotX = 0.10F * inv;
                        t.headRotY = -0.12F * inv;
                        t.lArmRotX = -0.88F * inv;
                        t.lArmRotY = 0.08F * inv;
                        t.lArmRotZ = -0.46F * inv;
                        t.rArmRotX = -0.42F * inv;
                        t.rArmRotY = -0.24F * inv;
                        t.rArmRotZ = 0.56F * inv;
                        t.rItemRotX = 0.72F * inv;
                        t.rLegRotX = 0.18F * inv;
                        t.lLegRotX = -0.20F * inv;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "twin_winged_blades" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = 0.8F * ease;
                        t.torsoRotX = -0.14F * ease;
                        t.rArmRotX = -1.35F * ease;
                        t.rArmRotZ = 0.92F * ease;
                        t.lArmRotX = -1.35F * ease;
                        t.lArmRotZ = -0.92F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float wave = Mth.sin(progress * Mth.PI * 10.0F);
                        t.bodyPosY = 1.2F + Math.abs(wave) * 0.5F;
                        t.torsoRotX = 0.28F;
                        t.torsoRotY = wave * 0.72F;
                        t.rArmRotX = -1.45F + wave * 0.68F;
                        t.rArmRotY = -0.35F + wave * 0.62F;
                        t.rArmRotZ = 0.45F;
                        t.lArmRotX = -1.45F - wave * 0.68F;
                        t.lArmRotY = 0.35F - wave * 0.62F;
                        t.lArmRotZ = -0.45F;
                    } else {
                        t.bodyPosY = 0.4F;
                        t.torsoRotX = 0.16F;
                        t.rArmRotX = -1.05F;
                        t.rArmRotZ = 0.95F;
                        t.lArmRotX = -1.05F;
                        t.lArmRotZ = -0.95F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "rapier_parallel_sting" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -1.6F * ease;
                        t.torsoRotY = -0.52F * ease;
                        t.rArmRotX = -1.42F * ease;
                        t.lArmRotX = 0.75F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float jab = Mth.sin(progress * Mth.PI * 2.0F);
                        t.bodyPosY = -1.4F;
                        t.torsoRotX = 0.38F;
                        t.torsoRotY = -0.30F;
                        t.rArmRotX = -1.65F + Math.abs(jab) * 0.35F;
                        t.rItemRotX = 1.38F;
                        t.lArmRotX = 0.88F;
                    } else {
                        t.bodyPosY = -1.1F;
                        t.rArmRotX = -1.55F;
                        t.rItemRotX = 1.25F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "triangular" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -1.8F * ease;
                        t.torsoRotY = -0.58F * ease;
                        t.rArmRotX = -1.48F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float tri = Mth.sin(progress * Mth.PI * 3.0F);
                        t.bodyPosY = -1.5F;
                        t.torsoRotX = 0.42F;
                        t.torsoRotY = -0.35F + tri * 0.22F;
                        t.rArmRotX = -1.65F + tri * 0.25F;
                        t.rArmRotY = tri * 0.24F;
                        t.rItemRotX = 1.38F;
                        t.lArmRotX = 0.92F;
                    } else {
                        t.bodyPosY = -1.2F;
                        t.rArmRotX = -1.52F;
                        t.rItemRotX = 1.25F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "crucifixion" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -1.8F * ease;
                        t.torsoRotY = -0.62F * ease;
                        t.rArmRotX = -1.42F * ease;
                        t.lArmRotX = 0.85F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.78F) {
                            float p = progress / 0.78F;
                            float cross = Mth.sin(p * Mth.PI * 5.0F);
                            t.bodyPosY = -1.5F;
                            t.torsoRotX = 0.40F;
                            t.rArmRotX = -1.62F + cross * 0.28F;
                            t.rArmRotY = cross * 0.35F;
                            t.rItemRotX = 1.36F;
                        } else {
                            // 6th center intersection piercing thrust
                            t.bodyPosY = -1.9F;
                            t.torsoRotX = 0.56F;
                            t.rArmRotX = -1.78F;
                            t.rArmRotY = 0.0F;
                            t.rItemRotX = 1.48F;
                        }
                    } else {
                        t.bodyPosY = -1.3F;
                        t.torsoRotX = 0.38F;
                        t.rArmRotX = -1.68F;
                        t.rItemRotX = 1.32F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "shooting_star" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.8F * ease;
                        t.torsoRotX = 0.32F * ease;
                        t.rArmRotX = -1.35F * ease;
                        t.lArmRotX = 0.75F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.42F) {
                            float p = progress / 0.42F;
                            t.bodyPosY = Mth.lerp(p, -1.0F, 3.2F);
                            t.torsoRotX = -0.25F;
                            t.rArmRotX = -2.35F;
                            t.rItemRotX = 0.65F;
                        } else {
                            float p = (progress - 0.42F) / 0.58F;
                            t.bodyPosY = Mth.lerp(p, 3.2F, -2.4F);
                            t.torsoRotX = 0.72F;
                            t.rArmRotX = -1.85F;
                            t.rItemRotX = 1.45F;
                            t.lArmRotX = 1.05F;
                            t.rLegRotX = 0.55F;
                            t.lLegRotX = 0.45F;
                        }
                    } else {
                        t.bodyPosY = -1.6F;
                        t.torsoRotX = 0.45F;
                        t.rArmRotX = -1.68F;
                        t.rItemRotX = 1.32F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "cyclone" -> {
                    // Canon SAO «Cyclone» / «Whirling Current» (Two-Handed Sword 1080° Emerald Gale Vortex)
                    // Pre (6t / 0.30s): Right-waist two-handed coil drawing greatsword low-right to whip into spin
                    // Active (18t / 0.90s): Rapidly whips into wide 360° upward-tilted greatsword whirlwind across 3 revs
                    // Post (12t / 0.60s): Decelerating high-left gale follow-through settling to balanced guard
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.4F * ease;
                        t.torsoRotX = 0.24F * ease;
                        t.torsoRotY = 0.82F * ease;
                        t.torsoRotZ = -0.10F * ease;
                        t.headRotX = -0.08F * ease;
                        t.headRotY = -0.68F * ease;
                        t.rArmRotX = -1.18F * ease;
                        t.rArmRotY = -0.58F * ease;
                        t.rArmRotZ = 0.42F * ease;
                        t.lArmRotX = -1.12F * ease;
                        t.lArmRotY = 0.56F * ease;
                        t.lArmRotZ = 0.24F * ease;
                        t.rItemRotX = 0.38F * ease;
                        t.rItemRotZ = 0.34F * ease;
                        t.lLegRotX = -0.44F * ease;
                        t.rLegRotX = 0.40F * ease;
                        t.rLegRotY = 0.16F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // First 16% smoothly launches from right-waist coil into full whirlwind extension;
                        // remaining 84% carries a dynamic rising gale cadence across the 3 full revolutions.
                        float launch = easeOutCubic(Mth.clamp(progress / 0.16F, 0.0F, 1.0F));
                        float revWave = Mth.sin(progress * Mth.TWO_PI * 3.0F);
                        float risingLift = smoothStep(progress);
                        t.bodyPosY = Mth.lerp(launch, -2.4F, -1.65F + 0.55F * risingLift + 0.18F * revWave);
                        t.bodyPosZ = Mth.lerp(launch, 0.0F, 0.65F);
                        t.torsoRotX = Mth.lerp(launch, 0.24F, 0.30F - 0.10F * risingLift);
                        t.torsoRotY = Mth.lerp(launch, 0.82F, -0.42F - 0.12F * revWave);
                        t.torsoRotZ = Mth.lerp(launch, -0.10F, 0.16F);
                        t.headRotX = Mth.lerp(launch, -0.08F, -0.14F);
                        t.headRotY = Mth.lerp(launch, -0.68F, 0.38F);
                        t.rArmRotX = Mth.lerp(launch, -1.18F, -1.52F - 0.18F * risingLift + 0.08F * revWave);
                        t.rArmRotY = Mth.lerp(launch, -0.58F, 0.34F);
                        t.rArmRotZ = Mth.lerp(launch, 0.42F, -0.84F + 0.10F * risingLift);
                        t.lArmRotX = Mth.lerp(launch, -1.12F, -1.42F - 0.16F * risingLift);
                        t.lArmRotY = Mth.lerp(launch, 0.56F, -0.46F);
                        t.lArmRotZ = Mth.lerp(launch, 0.24F, -0.42F);
                        t.rItemRotX = Mth.lerp(launch, 0.38F, 0.22F);
                        t.rItemRotZ = Mth.lerp(launch, 0.34F, 1.24F - 0.14F * risingLift);
                        t.lLegRotX = Mth.lerp(launch, -0.44F, 0.46F);
                        t.rLegRotX = Mth.lerp(launch, 0.40F, -0.48F);
                        t.rLegRotY = Mth.lerp(launch, 0.16F, -0.14F);
                    } else {
                        float u = smoothStep(progress);
                        // Exact match with ACTIVE_MOTION at progress = 1.0 (launch=1, revWave=0, risingLift=1)
                        t.bodyPosY = Mth.lerp(u, -1.10F, -1.35F);
                        t.bodyPosZ = Mth.lerp(u, 0.65F, 0.30F);
                        t.torsoRotX = Mth.lerp(u, 0.20F, 0.16F);
                        t.torsoRotY = Mth.lerp(u, -0.42F, -0.26F);
                        t.torsoRotZ = Mth.lerp(u, 0.16F, 0.06F);
                        t.headRotX = Mth.lerp(u, -0.14F, -0.06F);
                        t.headRotY = Mth.lerp(u, 0.38F, 0.22F);
                        t.rArmRotX = Mth.lerp(u, -1.70F, -1.38F);
                        t.rArmRotY = Mth.lerp(u, 0.34F, 0.18F);
                        t.rArmRotZ = Mth.lerp(u, -0.74F, -0.35F);
                        t.lArmRotX = Mth.lerp(u, -1.58F, -1.25F);
                        t.lArmRotY = Mth.lerp(u, -0.46F, -0.20F);
                        t.lArmRotZ = Mth.lerp(u, -0.42F, -0.18F);
                        t.rItemRotX = Mth.lerp(u, 0.22F, 0.18F);
                        t.rItemRotZ = Mth.lerp(u, 1.10F, 0.48F);
                        t.lLegRotX = Mth.lerp(u, 0.46F, 0.26F);
                        t.rLegRotX = Mth.lerp(u, -0.48F, -0.28F);
                        t.rLegRotY = Mth.lerp(u, -0.14F, -0.06F);
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "blazing_spin" -> {
                    // Canon Two-Handed Greatsword 3-Revolution Molten Vertical Fire-Wheel
                    // Pre (6t / 0.30s): Deep spring crouch raising greatsword high overhead
                    // Active (21t / 1.05s): 3 continuous pop-free overhead wheel cleaves (cosine/sine harmonic — ZERO teleport snaps!)
                    //   Ends right on Slam 3 embedded downward at progress = 1.0
                    // Post (13t / 0.65s): Heavy molten slam follow-through holding low before recovering
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.5F * ease;
                        t.torsoRotX = -0.26F * ease;
                        t.headRotX = -0.18F * ease;
                        t.rArmRotX = -2.58F * ease;
                        t.rArmRotY = -0.16F * ease;
                        t.rArmRotZ = 0.22F * ease;
                        t.lArmRotX = -2.46F * ease;
                        t.lArmRotY = 0.24F * ease;
                        t.lArmRotZ = -0.18F * ease;
                        t.rItemRotX = -0.32F * ease;
                        t.lLegRotX = -0.52F * ease;
                        t.rLegRotX = 0.46F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        // 2.5 full cosine oscillations => starts at cos(0)=+1 (high overhead matching PRE_MOTION)
                        // hits 3 crisp downward slams at theta = pi (progress=0.20 -> ~0.51s), 3*pi (0.60 -> ~0.93s), 5*pi (1.00 -> 1.35s)
                        // Wait: align the 3 downward slams directly with server hit ticks {6, 13, 20} (progress ~0.28, 0.62, 0.96)
                        // Using smooth piecewise-continuous cosine waves across [0..0.32], [0.32..0.66], [0.66..1.00]:
                        //   Each revolution starts high (u=0 -> c=+1), slams low (u=0.82 -> c=-1), rebounds smoothly for revs 1 & 2,
                        //   and lands planted into Slam 3 at progress=1.0 (c=-1).
                        float slamPhase; // +1.0 = high overhead windup, -1.0 = crushed forward slam
                        float liftArc;   // +1.0 = airborne apex of wheel leap, 0.0 = ground impact
                        if (progress < 0.34F) {
                            float u = progress / 0.34F;
                            slamPhase = Mth.cos(u * Mth.TWO_PI); // +1 -> -1 (at u=0.5 / tick 4-5) -> +1
                            liftArc = Mth.sin(u * Mth.PI);
                        } else if (progress < 0.68F) {
                            float u = (progress - 0.34F) / 0.34F;
                            slamPhase = Mth.cos(u * Mth.TWO_PI); // +1 -> -1 -> +1
                            liftArc = Mth.sin(u * Mth.PI);
                        } else {
                            float u = (progress - 0.68F) / 0.32F;
                            slamPhase = Mth.cos(u * Mth.PI); // +1 -> -1 (Slam 3 planted finish at progress=1.0)
                            liftArc = Mth.sin(u * Mth.PI) * 1.15F;
                        }
                        float down = 0.5F * (1.0F - slamPhase); // 0.0 at high overhead -> 1.0 at full slam
                        t.bodyPosY = Mth.lerp(down, -2.5F, -2.05F) + liftArc * 4.75F;
                        t.bodyPosZ = Mth.lerp(down, 0.0F, 1.45F);
                        t.torsoRotX = Mth.lerp(down, -0.26F, 0.68F);
                        t.headRotX = Mth.lerp(down, -0.18F, 0.24F);
                        t.rArmRotX = Mth.lerp(down, -2.58F, -0.46F);
                        t.rArmRotY = Mth.lerp(down, -0.16F, 0.14F);
                        t.rArmRotZ = Mth.lerp(down, 0.22F, -0.16F);
                        t.lArmRotX = Mth.lerp(down, -2.46F, -0.52F);
                        t.lArmRotY = Mth.lerp(down, 0.24F, -0.12F);
                        t.lArmRotZ = Mth.lerp(down, -0.18F, 0.14F);
                        t.rItemRotX = Mth.lerp(down, -0.32F, 0.92F);
                        t.lLegRotX = Mth.lerp(down, -0.52F, 0.50F);
                        t.rLegRotX = Mth.lerp(down, 0.46F, -0.56F);
                    } else {
                        float u = smoothStep(progress);
                        // Exact match with ACTIVE_MOTION at progress = 1.0 (down=1.0, liftArc=0.0)
                        t.bodyPosY = Mth.lerp(u, -2.05F, -1.65F);
                        t.bodyPosZ = Mth.lerp(u, 1.45F, 0.85F);
                        t.torsoRotX = Mth.lerp(u, 0.68F, 0.42F);
                        t.headRotX = Mth.lerp(u, 0.24F, 0.10F);
                        t.rArmRotX = Mth.lerp(u, -0.46F, -0.78F);
                        t.rArmRotY = Mth.lerp(u, 0.14F, 0.06F);
                        t.rArmRotZ = Mth.lerp(u, -0.16F, -0.06F);
                        t.lArmRotX = Mth.lerp(u, -0.52F, -0.82F);
                        t.lArmRotY = Mth.lerp(u, -0.12F, -0.04F);
                        t.lArmRotZ = Mth.lerp(u, 0.14F, 0.06F);
                        t.rItemRotX = Mth.lerp(u, 0.92F, 0.56F);
                        t.lLegRotX = Mth.lerp(u, 0.50F, 0.30F);
                        t.rLegRotX = Mth.lerp(u, -0.56F, -0.32F);
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "gengetsu" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -3.2F * ease;
                        t.torsoRotX = 0.38F * ease;
                        t.torsoRotY = 0.48F * ease;
                        t.rArmRotX = -0.68F * ease;
                        t.rArmRotY = 1.02F * ease;
                        t.lArmRotX = -0.58F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        t.bodyPosY = -1.2F + slashSnap * 1.4F;
                        t.torsoRotX = Mth.lerp(slashSnap, 0.38F, -0.24F);
                        t.torsoRotY = Mth.lerp(slashSnap, 0.48F, -0.82F);
                        t.rArmRotX = Mth.lerp(slashSnap, -0.45F, -2.55F);
                        t.rArmRotY = Mth.lerp(slashSnap, 0.85F, -0.65F);
                    } else {
                        t.bodyPosY = -0.8F;
                        t.torsoRotY = -0.78F;
                        t.rArmRotX = -2.25F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "shinonome" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.8F * ease;
                        t.rArmRotX = -0.72F * ease;
                        t.rArmRotY = 0.95F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.62F) {
                            float wave = Mth.sin((progress / 0.62F) * Mth.PI * 2.0F);
                            t.bodyPosY = -1.4F;
                            t.torsoRotY = wave * 0.65F;
                            t.rArmRotX = -1.45F + wave * 0.72F;
                            t.rArmRotY = wave * 0.85F;
                        } else {
                            float p = (progress - 0.62F) / 0.38F;
                            t.bodyPosY = Mth.sin(p * Mth.PI) * 1.8F - 0.8F;
                            t.torsoRotX = Mth.lerp(p, -0.25F, 0.58F);
                            t.rArmRotX = Mth.lerp(p, -2.65F, -0.48F);
                        }
                    } else {
                        t.bodyPosY = -1.6F;
                        t.rArmRotX = -0.58F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "zetsukuu" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.6F * ease;
                        t.rArmRotX = -0.75F * ease;
                        t.rArmRotY = 1.05F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float wave = Mth.sin(progress * Mth.PI * 4.0F);
                        t.bodyPosY = -1.8F;
                        t.torsoRotY = wave * 0.55F;
                        t.rArmRotX = -1.35F;
                        t.rArmRotY = wave * 0.95F;
                    } else {
                        t.bodyPosY = -1.2F;
                        t.rArmRotX = -1.15F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "ukifune" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.6F * ease;
                        t.torsoRotY = 0.52F * ease;
                        t.rArmRotX = -0.72F * ease;
                        t.rArmRotY = 1.05F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        t.bodyPosY = -3.0F;
                        t.torsoRotX = 0.28F;
                        t.torsoRotY = 0.42F;
                        t.headRotY = -0.35F;
                        t.rArmRotX = -1.18F;
                        t.rArmRotY = 0.92F;
                        t.rArmRotZ = -0.45F;
                        t.lArmRotX = -0.92F;
                        t.lArmRotY = 0.65F;
                        t.rItemRotZ = 1.15F;
                    } else {
                        t.bodyPosY = -1.4F;
                        t.torsoRotY = -0.75F;
                        t.rArmRotX = -1.25F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "armor_piercer" -> {
                    t.rItemRotX = Mth.PI;
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.6F * ease;
                        t.torsoRotX = 0.42F * ease;
                        t.rArmRotX = 0.55F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = 0.52F;
                        t.rArmRotX = Mth.lerp(slashSnap, 0.55F, -1.78F);
                    } else {
                        t.bodyPosY = -1.5F;
                        t.rArmRotX = -1.58F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "jagged_edge" -> {
                    t.rItemRotX = Mth.PI;
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -2.2F * ease;
                        t.rArmRotX = -1.10F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        float wave = Mth.sin(progress * Mth.PI * 5.0F);
                        t.bodyPosY = -1.8F;
                        t.torsoRotX = 0.45F;
                        t.torsoRotY = wave * 0.72F;
                        t.rArmRotX = -1.45F + wave * 0.52F;
                        t.rArmRotY = wave * 0.85F;
                        t.lArmRotX = -1.30F - wave * 0.52F;
                    } else {
                        t.bodyPosY = -1.3F;
                        t.rArmRotX = -1.05F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "reapers_guillotine" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = -1.8F * ease;
                        t.torsoRotY = -0.82F * ease;
                        t.rArmRotX = -1.45F * ease;
                        t.rArmRotY = -0.78F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.45F) {
                            float p = progress / 0.45F;
                            t.torsoRotY = Mth.lerp(p, -0.82F, 0.95F);
                            t.rArmRotX = -1.55F;
                            t.rArmRotY = Mth.lerp(p, -0.78F, 0.92F);
                        } else {
                            float p = (progress - 0.45F) / 0.55F;
                            t.torsoRotX = Mth.lerp(p, 0.25F, -0.18F);
                            t.torsoRotY = Mth.lerp(p, 0.95F, -0.55F);
                            t.rArmRotX = Mth.lerp(p, -1.62F, -0.85F);
                        }
                    } else {
                        t.bodyPosY = -1.2F;
                        t.rArmRotX = -0.95F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                case "holy_judgement" -> {
                    if (phase == SkillPhase.PRE_MOTION) {
                        t.bodyPosY = 1.4F * ease;
                        t.lArmRotX = -1.85F * ease;
                        t.rArmRotX = -2.45F * ease;
                    } else if (phase == SkillPhase.ACTIVE_MOTION) {
                        if (progress < 0.35F) {
                            float p = progress / 0.35F;
                            t.bodyPosY = Mth.lerp(p, 1.4F, -3.4F);
                            t.torsoRotX = 0.55F;
                            t.lArmRotX = -0.68F;
                            t.lArmRotY = 0.45F;
                            t.rArmRotX = -2.75F;
                        } else {
                            t.bodyPosY = -2.4F;
                            t.torsoRotX = 0.18F;
                            t.lArmRotX = -0.82F;
                            t.lArmRotY = 0.45F;
                            t.rArmRotX = progress > 0.60F ? -0.95F : -2.75F;
                        }
                    } else {
                        t.bodyPosY = -1.6F;
                        t.lArmRotX = -1.15F;
                        t.rArmRotX = -0.95F;
                    }
                    return applyJitter(t, hitStopJitter);
                }
                default -> {}
            }
        }

        switch (poseType) {
            case LOW_STANCE_HIP_DRAW -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    // Hạ trọng tâm, kéo kiếm ra sau hông phải
                    t.bodyPosY = -2.8F * ease;
                    t.torsoRotX = 0.34F * ease;
                    t.torsoRotY = -0.58F * ease;
                    t.headRotY = 0.48F * ease;
                    t.rArmRotX = 0.85F * ease;
                    t.rArmRotY = -0.52F * ease;
                    t.rArmRotZ = 0.32F * ease;
                    t.lArmRotX = -0.55F * ease;
                    t.lArmRotY = 0.42F * ease;
                    t.rLegRotX = 0.48F * ease;
                    t.lLegRotX = -0.52F * ease;
                    t.rItemRotX = 0.35F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    // Lao tới chém/đâm bùng nổ
                    t.bodyPosY = -1.6F;
                    t.torsoRotX = 0.42F;
                    t.torsoRotY = Mth.lerp(slashSnap, -0.58F, 0.72F);
                    t.headRotY = -t.torsoRotY * 0.75F;
                    t.rArmRotX = Mth.lerp(slashSnap, 0.85F, -1.65F);
                    t.rArmRotY = Mth.lerp(slashSnap, -0.52F, 0.45F);
                    t.rArmRotZ = Mth.lerp(slashSnap, 0.32F, -0.45F);
                    t.lArmRotX = 0.65F;
                    t.lArmRotZ = -0.42F;
                    t.rLegRotX = -0.55F;
                    t.lLegRotX = 0.58F;
                    t.rItemRotX = 1.15F;
                } else {
                    // Ending pose rigidity with subtle exhale
                    float recover = ease * 0.18F;
                    t.bodyPosY = -1.6F * (1.0F - recover);
                    t.torsoRotX = 0.38F * (1.0F - recover);
                    t.torsoRotY = 0.68F * (1.0F - recover);
                    t.headRotY = -t.torsoRotY * 0.72F;
                    t.rArmRotX = -1.52F * (1.0F - recover);
                    t.rArmRotY = 0.40F;
                    t.rArmRotZ = -0.42F;
                    t.lArmRotX = 0.60F;
                    t.lArmRotZ = -0.38F;
                    t.rLegRotX = -0.45F * (1.0F - recover);
                    t.lLegRotX = 0.48F * (1.0F - recover);
                    t.rItemRotX = 0.95F;
                }
            }
            case CHEST_CROSS_GUARD -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    // Thu kiếm ngang ngực chuẩn bị bùng nổ
                    t.bodyPosY = -1.8F * ease;
                    t.torsoRotX = 0.18F * ease;
                    t.torsoRotY = 0.38F * ease;
                    t.headRotY = -0.32F * ease;
                    t.rArmRotX = -1.25F * ease;
                    t.rArmRotY = 0.95F * ease;
                    t.rArmRotZ = -0.42F * ease;
                    t.lArmRotX = -1.10F * ease;
                    t.lArmRotY = -0.65F * ease;
                    t.rLegRotX = 0.30F * ease;
                    t.lLegRotX = -0.30F * ease;
                    t.rItemRotZ = 1.15F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.0F;
                    t.torsoRotX = 0.28F;
                    t.torsoRotY = Mth.lerp(slashSnap, 0.38F, -0.78F);
                    t.headRotY = -t.torsoRotY * 0.70F;
                    t.rArmRotX = Mth.lerp(slashSnap, -1.25F, -0.85F);
                    t.rArmRotY = Mth.lerp(slashSnap, 0.95F, -0.95F);
                    t.rArmRotZ = Mth.lerp(slashSnap, -0.42F, 0.75F);
                    t.lArmRotX = -0.65F;
                    t.lArmRotZ = -0.55F;
                    t.rLegRotX = -0.42F;
                    t.lLegRotX = 0.45F;
                } else {
                    float recover = ease * 0.2F;
                    t.torsoRotX = 0.24F * (1.0F - recover);
                    t.torsoRotY = -0.72F * (1.0F - recover);
                    t.rArmRotX = -0.85F;
                    t.rArmRotY = -0.88F * (1.0F - recover);
                    t.rArmRotZ = 0.70F;
                    t.lArmRotX = 0.45F;
                    t.lArmRotZ = -0.50F;
                }
            }
            case IAI_SCABBARD_STANCE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    // Thế Iaijutsu: hạ thấp gối, tay trái giữ vỏ, tay phải đặt trên chuôi kiếm bên hông trái
                    t.bodyPosY = -3.4F * ease;
                    t.torsoRotX = 0.38F * ease;
                    t.torsoRotY = 0.46F * ease;
                    t.headRotY = -0.40F * ease;
                    t.rArmRotX = -0.72F * ease;
                    t.rArmRotY = 1.05F * ease;
                    t.lArmRotX = -0.55F * ease;
                    t.lArmRotY = 0.45F * ease;
                    t.rLegRotX = 0.55F * ease;
                    t.lLegRotX = -0.58F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    // Bạt đao tốc độ siêu thanh
                    t.bodyPosY = -1.4F;
                    t.torsoRotX = 0.32F;
                    t.torsoRotY = Mth.lerp(slashSnap, 0.46F, -0.92F);
                    t.headRotY = -t.torsoRotY * 0.75F;
                    t.rArmRotX = Mth.lerp(slashSnap, -0.72F, -1.35F);
                    t.rArmRotY = Mth.lerp(slashSnap, 1.05F, -1.15F);
                    t.rArmRotZ = Mth.lerp(slashSnap, 0.0F, 0.95F);
                    t.lArmRotX = 0.65F;
                    t.lArmRotZ = -0.45F;
                    t.rLegRotX = -0.52F;
                    t.lLegRotX = 0.52F;
                } else {
                    // Zanshin ending pose: giữ nguyên mũi đao chếch sang phải sau nhát chém
                    t.bodyPosY = -1.2F;
                    t.torsoRotX = 0.22F;
                    t.torsoRotY = -0.82F;
                    t.headRotY = 0.65F;
                    t.rArmRotX = -1.15F;
                    t.rArmRotY = -0.95F;
                    t.rArmRotZ = 0.85F;
                    t.lArmRotX = 0.55F;
                    t.lArmRotZ = -0.40F;
                }
            }
            case RAPIER_THRUST_STANCE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    // Tư thế Kiếm Liễu: nghiêng người, tay trái giơ ra sau giữ thăng bằng, kiếm thu ngang vai
                    t.bodyPosY = -1.8F * ease;
                    t.torsoRotX = 0.25F * ease;
                    t.torsoRotY = -0.62F * ease;
                    t.headRotY = 0.55F * ease;
                    t.rArmRotX = -1.35F * ease;
                    t.rArmRotY = -0.25F * ease;
                    t.lArmRotX = 0.85F * ease;
                    t.lArmRotZ = -0.55F * ease;
                    t.rLegRotX = 0.35F * ease;
                    t.lLegRotX = -0.42F * ease;
                    t.rItemRotX = 0.85F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    // Đâm thẳng xuyên phá (hoặc đâm liên hoàn)
                    float jabWave = (float) Math.sin(progress * Math.PI * 10.0F) * 0.25F;
                    t.bodyPosY = -1.5F;
                    t.torsoRotX = 0.45F;
                    t.torsoRotY = -0.35F;
                    t.headRotY = 0.30F;
                    t.rArmRotX = -1.68F + jabWave;
                    t.rArmRotY = 0.15F;
                    t.lArmRotX = 0.95F;
                    t.lArmRotZ = -0.65F;
                    t.rItemRotX = 1.42F;
                } else {
                    t.bodyPosY = -1.2F;
                    t.torsoRotX = 0.35F;
                    t.torsoRotY = -0.32F;
                    t.headRotY = 0.28F;
                    t.rArmRotX = -1.58F;
                    t.lArmRotX = 0.85F;
                    t.lArmRotZ = -0.55F;
                    t.rItemRotX = 1.28F;
                }
            }
            case DUAL_BLADE_CROSS_STANCE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    // Song kiếm bắt chéo trước ngực
                    t.bodyPosY = -2.4F * ease;
                    t.torsoRotX = 0.30F * ease;
                    t.rArmRotX = -1.35F * ease;
                    t.rArmRotY = 0.82F * ease;
                    t.lArmRotX = -1.35F * ease;
                    t.lArmRotY = -0.82F * ease;
                    t.rLegRotX = 0.38F * ease;
                    t.lLegRotX = -0.42F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    float wave = (float) Math.sin(progress * Math.PI * 12.0F);
                    t.bodyPosY = -1.8F;
                    t.torsoRotX = 0.42F;
                    t.torsoRotY = wave * 0.65F;
                    t.headRotY = -t.torsoRotY * 0.6F;
                    t.rArmRotX = -1.35F + wave * 0.75F;
                    t.rArmRotY = -0.45F + wave * 0.65F;
                    t.lArmRotX = -1.35F - wave * 0.75F;
                    t.lArmRotY = 0.45F - wave * 0.65F;
                } else {
                    // Ending cross-out stance
                    t.bodyPosY = -1.6F;
                    t.torsoRotX = 0.32F;
                    t.rArmRotX = -0.95F;
                    t.rArmRotZ = 0.85F;
                    t.lArmRotX = -0.95F;
                    t.lArmRotZ = -0.85F;
                }
            }
            case OVERHEAD_CLEAVE_STANCE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    // Giơ hai tay/kiếm cao qua đầu
                    t.bodyPosY = -1.2F * ease;
                    t.torsoRotX = -0.25F * ease;
                    t.rArmRotX = -2.75F * ease;
                    t.rArmRotY = 0.35F * ease;
                    t.lArmRotX = -2.65F * ease;
                    t.lArmRotY = -0.35F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -2.0F * slashSnap;
                    t.torsoRotX = Mth.lerp(slashSnap, -0.25F, 0.62F);
                    t.rArmRotX = Mth.lerp(slashSnap, -2.75F, -0.55F);
                    t.lArmRotX = Mth.lerp(slashSnap, -2.65F, -0.55F);
                    t.rLegRotX = -0.48F;
                    t.lLegRotX = 0.48F;
                } else {
                    t.bodyPosY = -1.8F;
                    t.torsoRotX = 0.52F;
                    t.rArmRotX = -0.58F;
                    t.lArmRotX = -0.58F;
                }
            }
            case DAGGER_REVERSE_GRIP -> {
                t.rItemRotX = Mth.PI;
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -2.2F * ease;
                    t.torsoRotX = 0.36F * ease;
                    t.rArmRotX = -1.05F * ease;
                    t.lArmRotX = -0.95F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    float wave = Mth.sin(progress * Mth.PI * 5.0F);
                    t.bodyPosY = -1.8F;
                    t.torsoRotX = 0.42F;
                    t.torsoRotY = wave * 0.68F;
                    t.rArmRotX = -1.42F + wave * 0.55F;
                    t.rArmRotY = wave * 0.75F;
                    t.lArmRotX = -1.25F - wave * 0.45F;
                } else {
                    t.bodyPosY = -1.4F;
                    t.torsoRotX = 0.30F;
                    t.rArmRotX = -1.12F;
                }
            }
            case SHIELD_GUARD_BASH -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -2.2F * ease;
                    t.torsoRotX = 0.25F * ease;
                    t.lArmRotX = -1.28F * ease;
                    t.lArmRotY = 0.72F * ease;
                    t.rArmRotX = -0.95F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.7F;
                    t.torsoRotX = 0.38F;
                    t.torsoRotY = Mth.lerp(slashSnap, 0.35F, -0.45F);
                    t.lArmRotX = -1.45F;
                    t.lArmRotY = 0.45F;
                    t.rArmRotX = -1.42F;
                } else {
                    t.bodyPosY = -1.5F;
                    t.torsoRotX = 0.26F;
                    t.lArmRotX = -1.25F;
                    t.lArmRotY = 0.65F;
                }
            }
            case DIVINE_VERTICAL_RAISE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -0.8F * ease;
                    t.torsoRotX = -0.18F * ease;
                    t.rArmRotX = -2.65F * ease;
                    t.rArmRotZ = -0.15F * ease;
                    t.lArmRotX = -0.85F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.2F;
                    t.torsoRotX = Mth.lerp(slashSnap, -0.22F, 0.36F);
                    t.rArmRotX = Mth.lerp(slashSnap, -2.75F, -0.25F);
                    t.lArmRotX = -0.75F;
                } else {
                    t.bodyPosY = -0.6F;
                    t.torsoRotX = 0.16F;
                    t.rArmRotX = -0.45F;
                }
            }
            case DIVINE_GROUND_PLUNGE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = 1.6F * ease;
                    t.torsoRotX = -0.18F * ease;
                    t.rArmRotX = -2.55F * ease;
                    t.lArmRotX = -2.35F * ease;
                    t.lArmRotY = -0.42F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = Mth.lerp(slashSnap, 2.0F, -4.2F);
                    t.torsoRotX = Mth.lerp(slashSnap, -0.15F, 0.72F);
                    t.rArmRotX = Mth.lerp(slashSnap, -2.50F, -0.45F);
                    t.lArmRotX = Mth.lerp(slashSnap, -2.30F, -0.42F);
                    t.lArmRotY = -0.45F;
                } else {
                    t.bodyPosY = -3.4F;
                    t.torsoRotX = 0.62F;
                    t.rArmRotX = -0.52F;
                    t.lArmRotX = -0.48F;
                    t.lArmRotY = -0.40F;
                }
            }
            case SOLAR_BEAM_THRUST -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -1.6F * ease;
                    t.torsoRotX = 0.18F * ease;
                    t.rArmRotX = -1.58F * ease;
                    t.lArmRotX = -1.35F * ease;
                    t.rItemRotX = 1.35F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.4F;
                    t.torsoRotX = 0.14F;
                    t.rArmRotX = -1.68F;
                    t.lArmRotX = -1.40F;
                    t.rItemRotX = 1.50F;
                } else {
                    t.bodyPosY = -1.0F;
                    t.torsoRotX = 0.10F;
                    t.rArmRotX = -1.48F;
                    t.rItemRotX = 1.35F;
                }
            }
            case CARDINAL_CONSOLE_SLASH -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -1.2F * ease;
                    t.lArmRotX = -1.45F * ease;
                    t.rArmRotX = -1.78F * ease;
                    t.rArmRotY = -0.45F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.1F;
                    t.torsoRotY = Mth.lerp(slashSnap, -0.38F, 0.85F);
                    t.rArmRotX = Mth.lerp(slashSnap, -2.05F, -0.65F);
                    t.rArmRotY = Mth.lerp(slashSnap, -0.45F, 0.88F);
                    t.lArmRotX = -1.32F;
                } else {
                    t.bodyPosY = -0.9F;
                    t.rArmRotX = -0.82F;
                    t.lArmRotX = -1.15F;
                }
            }
            case MARTIAL_SWORD_COMBO -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -2.2F * ease;
                    t.torsoRotX = 0.30F * ease;
                    t.rArmRotX = -1.25F * ease;
                    t.lArmRotX = -1.45F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.torsoRotX = 0.35F;
                    t.rArmRotX = -1.45F;
                    t.lArmRotX = -1.20F;
                } else {
                    t.bodyPosY = -1.4F;
                    t.rArmRotX = -0.75F;
                }
            }
            case CROSS_BLOCK_GUARD -> {
                t.bodyPosY = -1.8F;
                t.torsoRotX = 0.22F;
                t.rArmRotX = -1.42F;
                t.rArmRotY = 0.92F;
                t.lArmRotX = -1.42F;
                t.lArmRotY = -0.92F;
                t.rItemRotZ = 0.95F;
                t.lItemRotZ = -0.95F;
            }
            case AERIAL_METEOR_DIVE -> {
                t.bodyPosY = phase == SkillPhase.ACTIVE_MOTION ? 1.8F : -1.8F;
                t.torsoRotX = 0.65F;
                t.rArmRotX = -1.85F;
                t.rItemRotX = 1.45F;
                t.lArmRotX = 0.95F;
            }
            case TWIN_WINGED_DIVINE -> {
                t.bodyPosY = phase == SkillPhase.ACTIVE_MOTION ? 1.2F : 0.4F;
                t.torsoRotX = 0.24F;
                t.rArmRotX = -1.35F;
                t.rArmRotZ = 0.85F;
                t.lArmRotX = -1.35F;
                t.lArmRotZ = -0.85F;
            }
            case BACK_CROUCH_THRUST -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -3.8F * ease;
                    t.torsoRotX = 0.46F * ease;
                    t.torsoRotY = -0.78F * ease;
                    t.headRotY = 0.65F * ease;
                    t.rArmRotX = 1.05F * ease;
                    t.rArmRotY = -0.58F * ease;
                    t.lArmRotX = -0.75F * ease;
                    t.rLegRotX = 0.65F * ease;
                    t.lLegRotX = -0.68F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -2.2F;
                    t.torsoRotX = 0.56F;
                    t.torsoRotY = Mth.lerp(slashSnap, -0.75F, 0.52F);
                    t.rArmRotX = Mth.lerp(slashSnap, 0.95F, -1.78F);
                    t.rItemRotX = 1.52F;
                    t.lArmRotX = 0.92F;
                } else {
                    t.bodyPosY = -1.5F;
                    t.torsoRotX = 0.36F;
                    t.rArmRotX = -1.62F;
                    t.rItemRotX = 1.38F;
                }
            }
            case GREATSWORD_CYCLONE_SPIN -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -2.0F * ease;
                    t.rArmRotX = -1.25F * ease;
                    t.lArmRotX = -1.15F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.4F;
                    t.torsoRotX = 0.28F;
                    t.rArmRotX = -1.48F;
                    t.rArmRotZ = -0.90F;
                    t.lArmRotX = -1.38F;
                    t.lArmRotY = -0.55F;
                } else {
                    t.bodyPosY = -1.0F;
                    t.rArmRotX = -1.15F;
                    t.lArmRotX = -0.95F;
                }
            }
            case GREATSWORD_OVERHEAD_HEAVE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -1.4F * ease;
                    t.torsoRotX = -0.26F * ease;
                    t.rArmRotX = -2.80F * ease;
                    t.lArmRotX = -2.70F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = Mth.sin(progress * Mth.PI) * 1.6F - 1.6F;
                    t.torsoRotX = Mth.lerp(slashSnap, -0.25F, 0.65F);
                    t.rArmRotX = Mth.lerp(slashSnap, -2.80F, -0.52F);
                    t.lArmRotX = Mth.lerp(slashSnap, -2.70F, -0.52F);
                } else {
                    t.bodyPosY = -2.2F;
                    t.torsoRotX = 0.56F;
                    t.rArmRotX = -0.58F;
                    t.lArmRotX = -0.58F;
                }
            }
            case AXE_BRUTAL_HEAVE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -1.8F * ease;
                    t.torsoRotY = -0.72F * ease;
                    t.rArmRotX = -1.35F * ease;
                    t.lArmRotX = -1.15F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    float swing = Mth.sin(progress * Mth.PI * 2.0F);
                    t.bodyPosY = -1.3F;
                    t.torsoRotX = 0.30F;
                    t.rArmRotX = -1.42F;
                    t.rArmRotY = swing * 0.95F;
                    t.rArmRotZ = -0.72F;
                } else {
                    t.bodyPosY = -1.0F;
                    t.rArmRotX = -1.05F;
                }
            }
            case SPEAR_TUCK_CHARGE -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -2.4F * ease;
                    t.torsoRotX = 0.32F * ease;
                    t.torsoRotY = -0.55F * ease;
                    t.rArmRotX = 0.45F * ease;
                    t.lArmRotX = -0.95F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    float jab = Mth.sin(progress * Mth.PI * 10.0F) * 0.28F;
                    t.bodyPosY = -1.6F;
                    t.torsoRotX = 0.46F;
                    t.rArmRotX = -1.65F + jab;
                    t.rItemRotX = 1.50F;
                    t.lArmRotX = 0.85F;
                } else {
                    t.bodyPosY = -1.2F;
                    t.rArmRotX = -1.50F;
                    t.rItemRotX = 1.35F;
                }
            }
            case HAMMER_SKY_CRUSH -> {
                if (phase == SkillPhase.PRE_MOTION) {
                    t.bodyPosY = -1.6F * ease;
                    t.rArmRotX = -1.55F * ease;
                    t.lArmRotX = -1.45F * ease;
                } else if (phase == SkillPhase.ACTIVE_MOTION) {
                    t.bodyPosY = -1.4F;
                    t.torsoRotX = progress > 0.65F ? 0.58F : 0.25F;
                    t.rArmRotX = progress > 0.65F ? -0.55F : -1.52F;
                    t.lArmRotX = progress > 0.65F ? -0.55F : -1.42F;
                } else {
                    t.bodyPosY = -1.8F;
                    t.rArmRotX = -0.62F;
                    t.lArmRotX = -0.62F;
                }
            }
            case SCYTHE_GRIM_SWEEP -> {
                t.bodyPosY = -1.4F;
                t.torsoRotX = 0.25F;
                t.rArmRotX = phase == SkillPhase.ACTIVE_MOTION ? -1.52F : -1.15F;
                t.rArmRotY = phase == SkillPhase.ACTIVE_MOTION ? 0.68F : -0.45F;
            }
            case SHIELD_BASTION_SLAM -> {
                t.bodyPosY = phase == SkillPhase.ACTIVE_MOTION ? -2.2F : -1.5F;
                t.torsoRotX = 0.34F;
                t.lArmRotX = -0.78F;
                t.lArmRotY = 0.45F;
                t.rArmRotX = -2.45F;
            }
        }

        return applyJitter(t, hitStopJitter);
    }

    private static FrameTargets applyJitter(FrameTargets t, float hitStopJitter) {
        if (hitStopJitter != 0.0F) {
            t.torsoRotZ += hitStopJitter * 0.04F;
            t.rArmRotZ += hitStopJitter * 0.06F;
        }
        return t;
    }

    /**
     * Full 14-Joint 4-Phase Real-Time Animation Table for Heaven Piercing Solar Ray (total 1.45s = 29 ticks):
     * - Phase 1A (0.00s -> 0.18s): Solar Gather (raise sword diagonally in front of chest, Shoulder_R/L = 0)
     * - Phase 1B (0.18s -> 0.35s): Forward Solar Aim (horizontal forward thrust at shoulder height, Tool_R +68 deg)
     * - Phase 2  (0.35s -> 1.18s): Solar Ray Firing & Dynamic Recoil + high-frequency energy vibration
     * - Phase 3  (1.18s -> 1.45s): Hold (1.18s -> 1.32s) & smooth recovery to Epic Fight Idle (1.32s -> 1.45s)
     */
    static FrameTargets heavenPiercingEnhanceFullBodyTargetsBySeconds(float elapsedSec) {
        if (elapsedSec <= 0.18F) {
            float t1 = smoothStep(Mth.clamp(elapsedSec / 0.18F, 0.0F, 1.0F));
            return fullBodyPose(
                    Mth.lerp(t1, 0.0F, -0.08F), 0.0F,
                    Mth.lerp(t1, 0.0F, -4.0F), Mth.lerp(t1, 0.0F, -18.0F),
                    Mth.lerp(t1, 0.0F, -6.0F), Mth.lerp(t1, 0.0F, -22.0F), 0.0F,
                    0.0F, Mth.lerp(t1, 0.0F, 18.0F),
                    Mth.lerp(t1, -40.0F, -105.0F), Mth.lerp(t1, 0.0F, -25.0F), Mth.lerp(t1, 0.0F, -35.0F),
                    Mth.lerp(t1, 15.0F, 32.0F), Mth.lerp(t1, 20.0F, 35.0F),
                    Mth.lerp(t1, 0.0F, -55.0F), Mth.lerp(t1, 0.0F, 25.0F), 15.0F, 30.0F,
                    Mth.lerp(t1, 0.0F, -18.0F), -10.0F, Mth.lerp(t1, 0.0F, 22.0F),
                    Mth.lerp(t1, 0.0F, 16.0F), 12.0F, Mth.lerp(t1, 0.0F, 14.0F)
            );
        }
        if (elapsedSec <= 0.35F) {
            float t2 = easeOutCubic(Mth.clamp((elapsedSec - 0.18F) / 0.17F, 0.0F, 1.0F));
            return fullBodyPose(
                    Mth.lerp(t2, -0.08F, -0.14F), Mth.lerp(t2, 0.0F, -0.06F),
                    Mth.lerp(t2, -4.0F, 8.0F), Mth.lerp(t2, -18.0F, 0.0F),
                    Mth.lerp(t2, -6.0F, 10.0F), Mth.lerp(t2, -22.0F, 0.0F), 0.0F,
                    Mth.lerp(t2, 0.0F, -6.0F), Mth.lerp(t2, 18.0F, 0.0F),
                    Mth.lerp(t2, -105.0F, -86.0F), Mth.lerp(t2, -25.0F, 0.0F), Mth.lerp(t2, -35.0F, 0.0F),
                    Mth.lerp(t2, 32.0F, 5.0F), Mth.lerp(t2, 35.0F, 68.0F),
                    Mth.lerp(t2, -55.0F, -35.0F), Mth.lerp(t2, 25.0F, -48.0F), Mth.lerp(t2, 15.0F, -25.0F), 22.0F,
                    Mth.lerp(t2, -18.0F, -28.0F), -10.0F, Mth.lerp(t2, 22.0F, 32.0F),
                    Mth.lerp(t2, 16.0F, 24.0F), 14.0F, 18.0F
            );
        }
        if (elapsedSec <= 1.18F) {
            float fireTime = elapsedSec - 0.35F;
            float recoilKick = (fireTime < 0.20F)
                    ? (float) Math.sin((fireTime / 0.20F) * Math.PI) * 0.10F
                    : 0.04F;
            float energyVib = (float) Math.sin(fireTime * 85.0F) * 0.8F;
            return fullBodyPose(
                    -0.14F, -0.06F - recoilKick,
                    8.0F - recoilKick * 25.0F, 0.0F,
                    10.0F - recoilKick * 20.0F, 0.0F, 0.0F,
                    -6.0F, 0.0F,
                    -86.0F + energyVib, 0.0F, 0.0F,
                    5.0F, 68.0F,
                    -35.0F, -48.0F, -25.0F, 22.0F,
                    -28.0F, -10.0F, 32.0F,
                    24.0F, 14.0F, 18.0F
            );
        }
        // Phase 3 (1.18s -> 1.32s hold, 1.32s -> 1.45s smooth weight fade to 0f via realtimeWeight)
        return fullBodyPose(
                -0.14F, -0.10F,
                7.0F, 0.0F,
                9.2F, 0.0F, 0.0F,
                -6.0F, 0.0F,
                -86.0F, 0.0F, 0.0F,
                5.0F, 68.0F,
                -35.0F, -48.0F, -25.0F, 22.0F,
                -28.0F, -10.0F, 32.0F,
                24.0F, 14.0F, 18.0F
        );
    }

    private static FrameTargets heavenPiercingEnhanceFullBodyTargets(SkillPhase phase, float progress) {
        float clamped = Mth.clamp(progress, 0.0F, 1.0F);
        if (phase == SkillPhase.PRE_MOTION) return heavenPiercingEnhanceFullBodyTargetsBySeconds(clamped * 0.35F);
        if (phase == SkillPhase.ACTIVE_MOTION) return heavenPiercingEnhanceFullBodyTargetsBySeconds(0.35F + clamped * 0.83F);
        return heavenPiercingEnhanceFullBodyTargetsBySeconds(1.18F + clamped * 0.27F);
    }

    /** Sample all bones together; drive Slant, Vertical/Horizontal Arc, and the overhauled full-body skills directly from the real-time millisecond clock. */
    static SkillPoseFrame sampleFrame(LivingEntity player, ClientSwordSkillManager.ClientSkillState state, float partialTick) {
        SAOWeaponType type = player.getMainHandItem().getItem() instanceof SAOSwordItem sword
                ? sword.getWeaponType() : SAOWeaponType.ONE_HANDED_SWORD;
        SkillPoseFrame frame;
        String skillId = state.definition != null ? state.definition.id() : null;
        if ("vertical_arc".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            FrameTargets targets = verticalArcFullBodyTargetsBySeconds(elapsedSec);
            frame = anatomicalFrame(targets, state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 0.70F, 0.06F);
        } else if ("slant".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            FrameTargets targets = slantFullBodyTargetsBySeconds(elapsedSec);
            frame = anatomicalFrame(targets, state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 0.50F, 0.08F);
        } else if ("horizontal_arc".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            FrameTargets targets = horizontalArcFullBodyTargetsBySeconds(elapsedSec);
            frame = anatomicalFrame(targets, state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 0.70F, 0.06F);
        } else if ("snake_bite".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(snakeBiteFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 0.56F, 0.12F);
        } else if ("sharp_nail".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(sharpNailFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 0.76F, 0.09F);
        } else if ("deadly_sins".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(deadlySinsFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 1.38F, 0.17F);
        } else if ("howling_octave".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(howlingOctaveFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 1.45F, 0.10F);
        } else if ("meteor_break".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(meteorBreakFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 1.28F, 0.07F);
        } else if ("nova_ascension".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(novaAscensionFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 1.68F, 0.07F);
        } else if ("heaven_piercing_enhance".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(heavenPiercingEnhanceFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 1.32F, 0.13F);
        } else if ("twin_winged_blades".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(twinWingedBladesFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 3.44F, 0.16F);
        } else if ("starburst_stream".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(starburstStreamFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 2.44F, 0.11F);
        } else if ("the_eclipse".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(theEclipseFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 3.22F, 0.18F);
        } else if ("double_circular".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(doubleCircularFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 1.12F, 0.13F);
        } else if ("mothers_rosario".equals(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(mothersRosarioFullBodyTargetsBySeconds(elapsedSec), state.definition, type);
            frame.weight = realtimeWeight(elapsedSec, 2.00F, 0.15F);
        } else if (WeaponFamilyPoseProfiles.isHandled(skillId)) {
            float elapsedSec = state.getRealtimeElapsedSeconds(partialTick);
            frame = anatomicalFrame(WeaponFamilyPoseProfiles.evaluateBySeconds(state.definition, elapsedSec), state.definition, type);
            if (frame.gripSeparation > 0.0F && !frame.hasExplicitDualArmSwing && !frame.suppressSupportGrip) {
                frame.solveSupportGrip(frame.gripSeparation);
            }
            if (type == SAOWeaponType.KATANA && state.definition.poseType() == SkillPoseType.IAI_SCABBARD_STANCE) {
                float preSec = state.definition.preMotionTicks() * 0.05F;
                float gripBlend = smoothStep((elapsedSec - preSec) / 0.0625F);
                SkillPoseFrame gripped = frame.copy();
                gripped.solveSupportGrip(2.0F);
                frame = SkillPoseFrame.blend(frame, gripped, gripBlend);
                frame.gripSeparation = gripBlend >= 1.0F ? 2.0F : 0.0F;
            }
            frame.weight = realtimeWeight(elapsedSec,
                    WeaponFamilyPoseProfiles.getHoldEndSeconds(state.definition),
                    WeaponFamilyPoseProfiles.getFadeSeconds(state.definition));
        } else {
            frame = sampleFrame(state.definition, state.phase, state.getPhaseProgress(partialTick), type);
        }
        if (type == SAOWeaponType.DAGGER && player.getOffhandItem().getItem() instanceof SAOSwordItem offhand
                && offhand.getWeaponType() == SAOWeaponType.DAGGER) frame.rotation[SkillPoseFrame.LEFT_ITEM].rotationX(Mth.PI);
        if (player.getMainArm() == HumanoidArm.LEFT) frame.mirror();
        return frame;
    }

    private static float realtimeWeight(float elapsedSec, float holdEndSec, float fadeSec) {
        if (elapsedSec <= 0.001F) return 0.01F;
        if (elapsedSec <= holdEndSec) return 1.0F;
        return 1.0F - smoothStep((elapsedSec - holdEndSec) / fadeSec);
    }

    public static SkillPoseFrame sampleFrame(SwordSkillDefinition definition, SkillPhase phase, float progress, SAOWeaponType type) {
        if (definition == null || phase == SkillPhase.IDLE) return new SkillPoseFrame();
        float pre = definition.preMotionTicks();
        float active = definition.activeMotionTicks();
        float post = definition.postMotionTicks();
        float time = switch (phase) {
            case PRE_MOTION -> progress * pre;
            case ACTIVE_MOTION -> pre + progress * active;
            case POST_MOTION -> pre + active + progress * post;
            case IDLE -> 0.0F;
        };
        SkillPoseFrame frame;
        if (WeaponFamilyPoseProfiles.isHandled(definition.id())) {
            frame = anatomicalFrame(WeaponFamilyPoseProfiles.evaluateForPhase(definition, phase,
                    Mth.clamp(progress, 0.0F, 1.0F)), definition, type);
        } else if (usesSynchronizedOneHandedPose(definition.id())) {
            // Keep the exact same swingProgress as the slash renderer. Cubic lookahead used to
            // anticipate wrist flips and delay the beginning of every Active stroke.
            frame = anatomicalFrame(evaluateTargets(definition.id(), definition.poseType(), phase,
                    Mth.clamp(progress, 0.0F, 1.0F), 0.0F), definition, type);
        } else {
            // Retain the C1 quaternion curves for the other weapon families.
            float keyTime = (float) Math.floor(time * 2.0F) * 0.5F;
            SkillPoseFrame[] curve = CURVES.computeIfAbsent(new CurveKey(definition, type), key -> {
                int count = (key.definition.preMotionTicks() + key.definition.activeMotionTicks() + key.definition.postMotionTicks()) * 2 + 4;
                SkillPoseFrame[] frames = new SkillPoseFrame[count];
                for (int i = 0; i < count; i++) frames[i] = continuousFrame(key.definition, key.type, (i - 1) * 0.5F);
                return frames;
            });
            int keyIndex = Math.clamp((int) Math.floor(time * 2.0F) + 1, 1, curve.length - 3);
            frame = SkillPoseFrame.cubic(
                    curve[keyIndex - 1], curve[keyIndex], curve[keyIndex + 1], curve[keyIndex + 2], (time - keyTime) * 2.0F);
        }
        if (frame.gripSeparation > 0.0F && !frame.hasExplicitDualArmSwing && !frame.suppressSupportGrip) {
            frame.solveSupportGrip(frame.gripSeparation);
        }
        if (type == SAOWeaponType.KATANA && definition.poseType() == SkillPoseType.IAI_SCABBARD_STANCE) {
            // During windup the left hand stays on the scabbard; once the draw slash begins, close both hands onto the hilt.
            float gripBlend = smoothStep((time - pre) / 1.25F);
            SkillPoseFrame gripped = frame.copy();
            gripped.solveSupportGrip(2.0F);
            frame = SkillPoseFrame.blend(frame, gripped, gripBlend);
            frame.gripSeparation = gripBlend >= 1.0F ? 2.0F : 0.0F;
        }
        boolean isVorpal = "vorpal_strike".equals(definition.id())
                || "crimson_vorpal_strike".equals(definition.id())
                || "incarnation_vorpal_strike".equals(definition.id());
        boolean isHorizontalSquare = "horizontal_square".equals(definition.id());
        boolean isVerticalSquare = "vertical_square".equals(definition.id());
        boolean isSonicLeap = "sonic_leap".equals(definition.id())
                || "crimson_sonic_leap".equals(definition.id());
        boolean isSavageFulcrum = "savage_fulcrum".equals(definition.id());
        boolean isNightSkyRecollection = "night_sky_recollection".equals(definition.id());
        boolean isBlueRoseEnhance = "blue_rose_enhance".equals(definition.id());
        boolean isBlueRoseRecollection = "blue_rose_recollection".equals(definition.id());
        boolean isRedRoseEnhance = "red_rose_enhance".equals(definition.id());
        boolean isRedRoseRecollection = "red_rose_recollection".equals(definition.id());
        boolean isFragrantOliveEnhance = "fragrant_olive_enhance".equals(definition.id());
        boolean isFragrantOliveRecollection = "fragrant_olive_recollection".equals(definition.id());
        boolean isTimePiercingEnhance = "time_piercing_enhance".equals(definition.id());
        boolean isTimePiercingRecollection = "time_piercing_recollection".equals(definition.id());
        boolean isSlant = "slant".equals(definition.id());
        boolean isVerticalArc = "vertical_arc".equals(definition.id());
        boolean isHorizontalArc = "horizontal_arc".equals(definition.id());
        boolean isRageSpike = "rage_spike".equals(definition.id());
        boolean isSnakeBite = "snake_bite".equals(definition.id());
        boolean isSharpNail = "sharp_nail".equals(definition.id());
        boolean isDeadlySins = "deadly_sins".equals(definition.id());
        boolean isHowlingOctave = "howling_octave".equals(definition.id());
        boolean isMeteorBreak = "meteor_break".equals(definition.id());
        boolean isNovaAscension = "nova_ascension".equals(definition.id());
        boolean isHeavenPiercingEnhance = "heaven_piercing_enhance".equals(definition.id());
        boolean isTwinWingedBlades = "twin_winged_blades".equals(definition.id());
        boolean isStarburstStream = "starburst_stream".equals(definition.id());
        boolean isEclipse = "the_eclipse".equals(definition.id());
        boolean isDoubleCircular = "double_circular".equals(definition.id());
        boolean isMothersRosario = "mothers_rosario".equals(definition.id());
        boolean isEtherealShift = "ethereal_shift".equals(definition.id());
        boolean isCyclone = "cyclone".equals(definition.id());
        boolean isBlazingSpin = "blazing_spin".equals(definition.id());
        if (isVorpal) {
            float holdEnd = pre + active + Math.max(1.0F, post - 4.0F);
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isSlant) {
            // Phase 1 (3t = 0.14s), Phase 2 (4t = 0.22s), Phase 3 Hold (0.36s -> 0.50s), Recovery (0.50s -> 0.58s)
            float holdEnd = pre + active + 3.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isSnakeBite) {
            // Post 0.40->0.68 (hold to 0.56s, fade 0.56s->0.68s) => 4/7 of post held, 3/7 fade
            float holdEnd = pre + active + post * (4.0F / 7.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isSharpNail) {
            // Post 0.66->0.85 (hold to 0.76, fade 0.76->0.85) => 10/19 of post held, 9/19 fade
            float holdEnd = pre + active + post * (10.0F / 19.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isDeadlySins) {
            // Post 1.15->1.55 (hold to 1.38s through 7-Sin detonation, fade 1.38s->1.55s) => 23/40 held, 17/40 fade
            float holdEnd = pre + active + post * (23.0F / 40.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isHowlingOctave) {
            // Post 1.10->1.55 (hold to 1.45s, fade 1.45s->1.55s) => 7/9 of post held, 2/9 fade
            float holdEnd = pre + active + post * (7.0F / 9.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isMeteorBreak) {
            // Post 1.20->1.40 (hold to 1.32s) => 0.60 of post held, 0.40 fade
            float holdEnd = pre + active + post * 0.60F;
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isNovaAscension) {
            // Post 1.56->1.75 (hold to 1.68s) => 12/19 of post held, 7/19 fade
            float holdEnd = pre + active + post * (12.0F / 19.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isHeavenPiercingEnhance) {
            // Post 1.18->1.45 (hold to 1.32s) => 14/27 of post held, 13/27 fade
            float holdEnd = pre + active + post * (14.0F / 27.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isTwinWingedBlades) {
            // Post 2.40->3.60 (hold to 3.44s) => 104/120 of post held, 16/120 fade
            float holdEnd = pre + active + post * (104.0F / 120.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isStarburstStream) {
            // Post 2.05->2.55 (hold to 2.44s) => 39/50 of post held, 11/50 fade
            float holdEnd = pre + active + post * (39.0F / 50.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isEclipse) {
            // Post 2.80->3.40 (hold to 3.22s) => 42/60 of post held, 18/60 fade
            float holdEnd = pre + active + post * (42.0F / 60.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isDoubleCircular) {
            // Post 0.90->1.25 (hold to 1.12s) => 22/35 of post held, 13/35 fade
            float holdEnd = pre + active + post * (22.0F / 35.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isMothersRosario) {
            // Post 1.45->2.15 (hold to 2.00s) => 55/70 of post held, 15/70 fade
            float holdEnd = pre + active + post * (55.0F / 70.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isEtherealShift) {
            // Post 1.00s->1.55s: hold high-right Salamander follow-through through 1.32s (58% of post), then smooth release
            float holdEnd = pre + active + post * 0.58F;
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isCyclone) {
            // Post 1.20s->1.80s: hold wide 2-handed emerald gale follow-through through 55% of post, then smooth settle
            float holdEnd = pre + active + post * 0.55F;
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isBlazingSpin) {
            // Post 1.35s->2.00s: hold planted Inferno Slam 3 stance through 56% of post, then smooth lift
            float holdEnd = pre + active + post * 0.56F;
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isRageSpike) {
            // Ticks 0..11 windup/thrust, Ticks 12..18 freeze hold (7 ticks), Ticks 19..21 smooth recovery (3 ticks)
            float holdEnd = pre + active + 7.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isVerticalArc || isHorizontalArc) {
            // Hold Phase 3 end pose from 0.58s to 0.70s (first 2/3 of Post-motion), then smooth recovery 0.70s -> 0.76s
            float holdEnd = pre + active + post * (12.0F / 18.0F);
            float fadeTicks = Math.max(0.5F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 0.15F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isHorizontalSquare) {
            // Ticks 18..22 hold end of Hit 4 during Detonation, Ticks 22..24 smooth recovery
            float holdEnd = pre + active + Math.max(1.0F, post - 2.0F);
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.0F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isVerticalSquare) {
            float holdEnd = pre + active + Math.max(1.0F, post - 2.0F);
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.0F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isSonicLeap) {
            float holdEnd = pre + active + Math.max(1.0F, post - 3.0F);
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.0F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isSavageFulcrum) {
            float holdEnd = pre + active + Math.max(1.0F, post - 2.0F);
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.0F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isNightSkyRecollection) {
            float holdEnd = pre + active;
            float fadeTicks = Math.max(1.0F, post);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isBlueRoseEnhance) {
            // Ticks 0..15 windup/plunge, Ticks 16..27 freeze hold (12 ticks), Ticks 28..32 smooth fade
            float holdEnd = pre + active + 12.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isBlueRoseRecollection || isRedRoseRecollection) {
            // Ticks 0..22 windup/plunge, Ticks 23..72 freeze hold (50 ticks), Ticks 73..80 smooth fade (8 ticks)
            float holdEnd = pre + active + 50.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isRedRoseEnhance) {
            // Ticks 0..16 windup/cleave, Ticks 17..29 freeze hold (13 ticks), Ticks 30..34 smooth fade
            float holdEnd = pre + active + 13.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isFragrantOliveEnhance) {
            // Ticks 0..16 windup/sweep, Ticks 17..27 freeze hold (11 ticks), Ticks 28..32 smooth fade
            float holdEnd = pre + active + 11.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isFragrantOliveRecollection) {
            // Ticks 0..23 windup/slash-point, Ticks 24..68 freeze hold (45 ticks), Ticks 69..76 smooth fade
            float holdEnd = pre + active + 45.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isTimePiercingEnhance) {
            // Ticks 0..14 windup/cleave, Ticks 15..26 freeze hold (12 ticks), Ticks 27..32 smooth fade
            float holdEnd = pre + active + 12.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else if (isTimePiercingRecollection) {
            // Ticks 0..49 windup/charge/cleave, Ticks 50..63 freeze hold (14 ticks), Ticks 64..70 smooth fade
            float holdEnd = pre + active + 14.0F;
            float fadeTicks = Math.max(1.0F, (pre + active + post) - holdEnd);
            frame.weight = smoothStep(time / 1.5F) * (1.0F - smoothStep((time - holdEnd) / fadeTicks));
        } else {
            frame.weight = smoothStep(time / 1.5F)
                    * (1.0F - smoothStep((time - pre - active - post * 0.55F) / (post * 0.45F)));
        }
        return frame;
    }

    private static SkillPoseFrame continuousFrame(SwordSkillDefinition def, SAOWeaponType type, float time) {
        float pre = def.preMotionTicks(), active = def.activeMotionTicks();
        if (time <= pre) {
            return anatomicalFrame(evaluateTargets(def.id(), def.poseType(), SkillPhase.PRE_MOTION,
                    Mth.clamp(time / pre, 0.0F, 1.0F), 0.0F), def, type);
        }
        if (time <= pre + active) {
            SkillPoseFrame current = anatomicalFrame(evaluateTargets(def.id(), def.poseType(), SkillPhase.ACTIVE_MOTION,
                    (time - pre) / active, 0.0F), def, type);
            if (time - pre < 1.0F) {
                SkillPoseFrame previous = anatomicalFrame(evaluateTargets(def.id(), def.poseType(), SkillPhase.PRE_MOTION, 1.0F, 0.0F), def, type);
                return SkillPoseFrame.blend(previous, current, smoothStep(time - pre));
            }
            return current;
        }
        SkillPoseFrame current = anatomicalFrame(evaluateTargets(def.id(), def.poseType(), SkillPhase.POST_MOTION,
                Mth.clamp((time - pre - active) / def.postMotionTicks(), 0.0F, 1.0F), 0.0F), def, type);
        if (time - pre - active < 1.25F) {
            SkillPoseFrame previous = anatomicalFrame(evaluateTargets(def.id(), def.poseType(), SkillPhase.ACTIVE_MOTION, 1.0F, 0.0F), def, type);
            return SkillPoseFrame.blend(previous, current, smoothStep((time - pre - active) / 1.25F));
        }
        return current;
    }

    static SkillPoseFrame anatomicalFrame(FrameTargets t, SwordSkillDefinition def, SAOWeaponType type) {
        SkillPoseFrame f = new SkillPoseFrame();
        f.weight = 1.0F;
        boolean isMeteorBreak = def != null && "meteor_break".equals(def.id());
        boolean isHowlingOctave = def != null && "howling_octave".equals(def.id());
        boolean isTwinWingedBlades = def != null && "twin_winged_blades".equals(def.id());
        boolean isStarburstStream = def != null && "starburst_stream".equals(def.id());
        boolean isEclipse = def != null && "the_eclipse".equals(def.id());
        boolean isDoubleCircular = def != null && "double_circular".equals(def.id());
        boolean isNovaAscension = def != null && "nova_ascension".equals(def.id());
        boolean isBlazingSpin = def != null && "blazing_spin".equals(def.id());
        boolean isWeaponFamilyFull = def != null && WeaponFamilyPoseProfiles.isHandled(def.id());
        f.bodyY = Mth.clamp(t.bodyPosY, -3.2F, (isMeteorBreak || isHowlingOctave || isNovaAscension || isTwinWingedBlades || isStarburstStream || isEclipse || isDoubleCircular || isBlazingSpin || isWeaponFamilyFull) ? 5.6F : 1.6F);
        f.bodyZ = Mth.clamp(t.bodyPosZ, -3.2F, 3.2F);
        f.rootRotY = t.rootRotY;
        boolean isVorpal = def != null && ("vorpal_strike".equals(def.id())
                || "crimson_vorpal_strike".equals(def.id())
                || "incarnation_vorpal_strike".equals(def.id()));
        boolean isHorizontalSquare = def != null && "horizontal_square".equals(def.id());
        boolean isSavageFulcrum = def != null && "savage_fulcrum".equals(def.id());
        boolean isRoseSkill = def != null && ("blue_rose_enhance".equals(def.id()) || "blue_rose_recollection".equals(def.id())
                || "red_rose_enhance".equals(def.id()) || "red_rose_recollection".equals(def.id()));
        boolean isFragrantOliveSkill = def != null && ("fragrant_olive_enhance".equals(def.id()) || "fragrant_olive_recollection".equals(def.id()));
        boolean isTimePiercingSkill = def != null && ("time_piercing_enhance".equals(def.id()) || "time_piercing_recollection".equals(def.id()));
        boolean isSlant = def != null && "slant".equals(def.id());
        boolean isVerticalArc = def != null && "vertical_arc".equals(def.id());
        boolean isHorizontalArc = def != null && "horizontal_arc".equals(def.id());
        boolean isRageSpike = def != null && "rage_spike".equals(def.id());
        boolean isSnakeBite = def != null && "snake_bite".equals(def.id());
        boolean isSharpNail = def != null && "sharp_nail".equals(def.id());
        boolean isDeadlySins = def != null && "deadly_sins".equals(def.id());
        boolean isHeavenPiercingEnhance = def != null && "heaven_piercing_enhance".equals(def.id());
        boolean isMothersRosario = def != null && "mothers_rosario".equals(def.id());
        boolean isEtherealShift = def != null && "ethereal_shift".equals(def.id());
        boolean isCyclone = def != null && "cyclone".equals(def.id());
        boolean isFullBodyNine = isSnakeBite || isSharpNail || isDeadlySins || isHowlingOctave
                || isMeteorBreak || isNovaAscension || isHeavenPiercingEnhance || isTwinWingedBlades
                || isStarburstStream || isEclipse || isDoubleCircular || isMothersRosario || isEtherealShift
                || isCyclone || isBlazingSpin || isWeaponFamilyFull;
        // Entity yaw already carries a spinning skill. Do not wind the spine through multiple turns.
        float torsoYaw = (isVorpal || isRageSpike)
                ? Mth.clamp(t.torsoRotY, -0.85F, 0.85F)
                : ((isHorizontalArc || isFullBodyNine)
                    ? Mth.clamp(t.torsoRotY, -1.28F, 1.28F)
                    : ((isSlant || isVerticalArc)
                        ? Mth.clamp(t.torsoRotY, -1.18F, 1.18F)
                        : ((isHorizontalSquare || isSavageFulcrum || isFragrantOliveSkill || isTimePiercingSkill)
                            ? Mth.clamp(t.torsoRotY, -1.10F, 1.10F)
                            : 0.80F * Mth.sin(t.torsoRotY / 0.80F))));
        f.set(SkillPoseFrame.TORSO, Mth.clamp(t.torsoRotX, -0.65F, (isRoseSkill || isFragrantOliveSkill || isTimePiercingSkill || isVerticalArc || isFullBodyNine) ? 0.86F : 0.72F),
                torsoYaw, Mth.clamp(t.torsoRotZ, -0.35F, 0.35F));
        f.chestRotation.rotationZYX(t.chestRotZ, t.chestRotY, t.chestRotX);
        f.rightShoulderRotation.rotationZYX(t.rShoulderRotZ, t.rShoulderRotY, t.rShoulderRotX);
        f.set(SkillPoseFrame.HEAD, Mth.clamp(t.headRotX, -0.45F, 0.45F), Mth.clamp(t.headRotY, -0.88F, 0.88F), 0.0F);
        f.rightElbow = t.rightElbowOverride >= 0.0F ? t.rightElbowOverride
                : (0.18F + 0.30F * Math.abs(Mth.sin(t.rArmRotX)));
        f.leftElbow = t.leftElbowOverride >= 0.0F ? t.leftElbowOverride
                : (0.25F + 0.35F * Math.abs(Mth.sin(t.lArmRotX)));
        if ((type == SAOWeaponType.RAPIER || type == SAOWeaponType.ESTOC) && t.rightElbowOverride < 0.0F) f.rightElbow *= 0.35F;
        float minArmRotX = (isRoseSkill || isFragrantOliveSkill || isTimePiercingSkill || isVerticalArc || isFullBodyNine) ? -2.96F : -2.9F;
        float maxArmRotY = isHorizontalSquare ? 1.50F : 1.25F;
        float maxArmRotZ = (usesSynchronizedOneHandedPose(def.id()) || isFullBodyNine || isHorizontalArc) ? 1.65F : 1.5F;
        f.set(SkillPoseFrame.RIGHT_ARM, Mth.clamp(t.rArmRotX, minArmRotX, 1.4F), Mth.clamp(t.rArmRotY, -maxArmRotY, maxArmRotY), Mth.clamp(t.rArmRotZ, -maxArmRotZ, maxArmRotZ));
        f.set(SkillPoseFrame.LEFT_ARM, Mth.clamp(t.lArmRotX, minArmRotX, 1.4F), Mth.clamp(t.lArmRotY, -maxArmRotY, maxArmRotY), Mth.clamp(t.lArmRotZ, -maxArmRotZ, maxArmRotZ));
        f.set(SkillPoseFrame.RIGHT_LEG, t.rLegRotX, t.rLegRotY, t.rLegRotZ);
        f.set(SkillPoseFrame.LEFT_LEG, t.lLegRotX, t.lLegRotY, t.lLegRotZ);
        float crouch = Mth.clamp(-f.bodyY / 5.0F, 0.0F, 0.55F);
        f.rightKnee = t.rightKneeOverride >= 0.0F ? t.rightKneeOverride
                : (((isFragrantOliveSkill || isTimePiercingSkill || isSlant || isVerticalArc || isHorizontalArc || isRageSpike || isFullBodyNine) && t.rLegRotX < 0.0F) ? -t.rLegRotX : (crouch + Math.max(0.0F, -t.rLegRotX) * 0.45F));
        f.leftKnee = t.leftKneeOverride >= 0.0F ? t.leftKneeOverride
                : (crouch + Math.max(0.0F, -t.lLegRotX) * 0.45F);
        f.set(SkillPoseFrame.RIGHT_ITEM, t.rItemRotX, t.rItemRotY, t.rItemRotZ);
        f.set(SkillPoseFrame.LEFT_ITEM, t.lItemRotX, t.lItemRotY, t.lItemRotZ);
        if (type == SAOWeaponType.DAGGER) {
            // A single consistent reverse grip, including profiles which omit the item transform.
            f.rotation[SkillPoseFrame.RIGHT_ITEM].rotationX(Mth.PI);
        }
        if (type == SAOWeaponType.SHIELD_SWORD) {
            if (!t.hasExplicitChestAndShoulder) {
                f.set(SkillPoseFrame.LEFT_ARM, -0.95F, 0.38F, -0.22F);
                f.leftElbow = 0.85F;
                // The shield's baked hand transform supplies its facing when no explicit shield-hand pose is authored.
                f.rotation[SkillPoseFrame.LEFT_ITEM].identity();
            }
        }
        boolean dual = def.requiresDualWield() || def.poseType() == SkillPoseType.DUAL_BLADE_CROSS_STANCE
                || def.poseType() == SkillPoseType.TWIN_WINGED_DIVINE || def.poseType() == SkillPoseType.CROSS_BLOCK_GUARD;
        boolean twoHands = !dual && !isTimePiercingSkill && (type == SAOWeaponType.TWO_HANDED_SWORD
                || type == SAOWeaponType.BLACKSMITH_HAMMER || type == SAOWeaponType.CLEAVER_AXE
                || type == SAOWeaponType.THORN_SPEAR || type == SAOWeaponType.SCYTHE
                || (type == SAOWeaponType.KATANA && def.poseType() != SkillPoseType.IAI_SCABBARD_STANCE)
                || def.id().equals("calibur_wrath") || def.id().equals("night_sky_recollection")
                || (def.poseType() == SkillPoseType.DIVINE_GROUND_PLUNGE
                    && !"blue_rose_enhance".equals(def.id())
                    && !"red_rose_enhance".equals(def.id())));
        f.hasExplicitChestAndShoulder = t.hasExplicitChestAndShoulder;
        f.hasExplicitHorizontalSwing = t.hasExplicitHorizontalSwing;
        f.hasExplicitDualArmSwing = t.hasExplicitDualArmSwing;
        f.suppressSupportGrip = t.suppressSupportGrip;
        if (twoHands && !t.hasExplicitDualArmSwing && !t.suppressSupportGrip) {
            f.gripSeparation = type == SAOWeaponType.THORN_SPEAR || type == SAOWeaponType.SCYTHE ? 4.0F : 2.0F;
        }
        return f;
    }

    public static void blendIntoEpicFightPose(Pose basePose, Armature armature, LivingEntity player, float partialTick) {
        if (basePose == null || !(armature instanceof HumanoidArmature biped)) return;
        if (SkillJsonPoseOverride.apply(basePose, player, partialTick)) return;
        EpicFightSkillPose.apply(basePose, biped, SkillPoseAnimator.sample(player, partialTick), player.getMainArm() == HumanoidArm.LEFT);
    }

    static float smoothStep(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c * c * (3.0F - 2.0F * c);
    }

    static float easeOutCubic(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        float inv = 1.0F - c;
        return 1.0F - inv * inv * inv;
    }
}
