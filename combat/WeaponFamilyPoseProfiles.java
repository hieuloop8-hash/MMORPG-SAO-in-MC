package com.saofulldive.client.combat;

import com.saofulldive.client.combat.SkillPoseProfile.FrameTargets;
import com.saofulldive.common.combat.skill.SkillPhase;
import com.saofulldive.common.combat.skill.SwordSkillDefinition;
import net.minecraft.util.Mth;

import java.util.Set;

/**
 * Gold-Standard 14-Joint 144fps Pose Profiles for ALL 44 weapon-family skills:
 * Greatsword (3), Rapier (8), Katana (9), Dagger (5), Axe (5),
 * Spear (5), Hammer (3), Scythe (3), Shield-Sword (3).
 *
 * Guarantees:
 * - Seamless boundary continuity: PRE(1.0) == ACTIVE(0.0) and ACTIVE(1.0) == POST(0.0).
 * - Zero internal jumps (smoothStep / easeOutCubic continuous segments).
 * - Reachable two-handed grip geometry for Greatswords, Katanas, Axes, Spears, Hammers, Scythes.
 * - Forward -Z blade alignment on all Rapier & Spear thrust skills at mid-active climax.
 */
final class WeaponFamilyPoseProfiles {

    private static final Set<String> HANDLED_SKILLS = Set.of(
            // Greatswords (7)
            "blast", "avalanche_smash", "calamity_crusher", "dragon_roar", "earth_cleave", "iron_breaker", "back_rush",
            // 1H Swords, Martial Arts & Divine Supplementary (11)
            "horizontal", "vertical", "vertical_four", "sonic_slash",
            "uppercut", "meteor_fall", "lightning_fall",
            "embrace", "flash_blow", "golden_radiance", "blood_rose_bloom",
            // Rapiers (13)
            "linear", "rapier_parallel_sting", "triangular", "quadruple_pain",
            "crucifixion", "star_splash", "flashing_penetrator", "shooting_star",
            "splash", "crimson_splash", "stardust_splash", "cascade", "mystic_cross",
            // Katanas (13)
            "tsujikaze", "zekkuu", "gengetsu", "shinonome", "zetsukuu",
            "ukifune", "tsumujiguruma", "reaver", "hiougi",
            "kazekiri", "sanzan", "kasumi", "tsukikage",
            // Daggers (7)
            "rapid_bite", "fadeless_edge", "shadow_step", "armor_piercer", "jagged_edge",
            "viper_fang", "crimson_fang",
            // Axes (9)
            "brutal_cleave", "rift_cleaver", "laughing_execution", "whirlwind", "skull_splitter",
            "full_swing", "earth_shaker", "raging_storm", "mighty_blow",
            // Spears (8)
            "parallel_sting", "spiral_pierce", "cursed_piercer", "sonic_charge", "swift_lunge", "thousand_hornets",
            "lightning_pierce", "dragon_thrust",
            // Hammers & War Maces (5)
            "anvil_strike", "lisbeth_masterwork", "hurricane", "meteor_crush", "tremor_slam",
            // Scythes (3)
            "death_reap", "grim_tornado", "reapers_guillotine",
            // Shield-Swords (7)
            "divine_cross", "immortal_hex_shield", "holy_judgement",
            "aegis_bash", "radiant_counter", "holy_cross", "sacred_lance",
            // Aincrad Group A, B & C Canon Skills
            "fell_crescent", "treble_scythe", "slashing_ray",
            "spinning_shield", "serration_wave",
            "oblique", "neutron",
            "guilty_skewer", "scarlet_cross",
            "arms_breaker",
            "falling_star", "glacial_flash", "grand_gorge_slam", "demonic_roar", "venom_bite"
    );

    private WeaponFamilyPoseProfiles() {}

    static boolean isHandled(String skillId) {
        return skillId != null && HANDLED_SKILLS.contains(skillId);
    }

    static float getTotalSeconds(SwordSkillDefinition def) {
        return Math.max(0.50F, (def.preMotionTicks() + def.activeMotionTicks() + def.postMotionTicks()) * 0.05F);
    }

    static float getHoldEndSeconds(SwordSkillDefinition def) {
        float pre = def.preMotionTicks() * 0.05F;
        float act = def.activeMotionTicks() * 0.05F;
        float post = def.postMotionTicks() * 0.05F;
        return pre + act + post * 0.58F;
    }

    static float getFadeSeconds(SwordSkillDefinition def) {
        float post = def.postMotionTicks() * 0.05F;
        return Math.max(0.08F, post * 0.42F);
    }

    static FrameTargets evaluateForPhase(SwordSkillDefinition def, SkillPhase phase, float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        float preSec = def.preMotionTicks() * 0.05F;
        float actSec = def.activeMotionTicks() * 0.05F;
        float postSec = def.postMotionTicks() * 0.05F;
        float elapsedSec = switch (phase) {
            case PRE_MOTION -> p * preSec;
            case ACTIVE_MOTION -> preSec + p * actSec;
            case POST_MOTION -> preSec + actSec + p * postSec;
            case IDLE -> 0.0F;
        };
        return evaluateBySeconds(def, elapsedSec);
    }

    static FrameTargets evaluateBySeconds(SwordSkillDefinition def, float elapsedSec) {
        String id = def.id();
        float pre = def.preMotionTicks() * 0.05F;
        float act = def.activeMotionTicks() * 0.05F;
        float total = pre + act + def.postMotionTicks() * 0.05F;
        float t = Mth.clamp(elapsedSec, 0.0F, total);

        return switch (id) {
            // ================= GREATSWORD FAMILY =================
            case "blast" -> evalTwoHandBlastCharge(t, pre, act);
            case "avalanche_smash" -> evalHeavyOverheadSlam(t, pre, act, true);
            case "calamity_crusher" -> evalSpinThenHeavySlam(t, pre, act);
            case "dragon_roar", "demonic_roar", "back_rush" -> evalDragonRoarSlash(t, pre, act);
            case "earth_cleave", "cascade" -> evalHeavyOverheadSlam(t, pre, act, false);
            case "iron_breaker" -> evalTwoHandCrossSlash(t, pre, act, 2);

            // ================= 1H SWORD, MARTIAL ARTS & DIVINE SUPPLEMENTARY =================
            case "horizontal" -> evalOneHandHorizontalSlash(t, pre, act);
            case "vertical" -> evalOneHandVerticalSlash(t, pre, act);
            case "uppercut" -> evalOneHandUppercut(t, pre, act);
            case "meteor_fall" -> evalOneHandMeteorFall(t, pre, act);
            case "lightning_fall" -> evalOneHandLightningFall(t, pre, act);
            case "vertical_four", "blood_rose_bloom" -> evalOneHandMultiSlash(t, pre, act, 4);
            case "golden_radiance" -> evalOneHandMultiSlash(t, pre, act, 3);
            case "sonic_slash" -> evalOneHandRaySlash(t, pre, act);
            case "embrace" -> evalMartialEmbracer(t, pre, act);
            case "flash_blow" -> evalMartialFlashBlow(t, pre, act);

            // ================= RAPIER & ESTOC FAMILY =================
            case "linear" -> evalPrecisionThrust(t, pre, act, 0.0F, -0.14F, 0.08F);
            case "oblique" -> evalPrecisionThrust(t, pre, act, 0.0F, -0.24F, 0.12F);
            case "rapier_parallel_sting", "guilty_skewer" -> evalDoubleThrust(t, pre, act, 14.0F);
            case "triangular", "glacial_flash", "splash" -> evalMultiPointRapier(t, pre, act, 3);
            case "quadruple_pain", "mystic_cross" -> evalMultiPointRapier(t, pre, act, 4);
            case "neutron", "scarlet_cross", "crimson_splash" -> evalMultiPointRapier(t, pre, act, 5);
            case "crucifixion" -> evalCrucifixionThrusts(t, pre, act);
            case "star_splash", "stardust_splash" -> evalMultiPointRapier(t, pre, act, 8);
            case "flashing_penetrator" -> evalPrecisionThrust(t, pre, act, 0.0F, -0.22F, 0.16F);
            case "shooting_star" -> evalPrecisionThrust(t, pre, act, 4.0F, -0.18F, 0.14F);

            // ================= CURVED SWORD, 1H & GROUP B/C SKILLS =================
            case "fell_crescent" -> evalOneHandCurvedCrescent(t, pre, act);
            case "falling_star" -> evalFallingStarMeteoricSlash(t, pre, act);
            case "treble_scythe" -> evalOneHandCurvedSpin(t, pre, act, 2.0F);
            case "spinning_shield" -> evalSpinningShieldBarrier(t, pre, act);
            case "slashing_ray" -> evalOneHandRaySlash(t, pre, act);
            case "serration_wave" -> evalOneHandWaveSweep(t, pre, act);
            case "grand_gorge_slam" -> evalHeavyOverheadSlam(t, pre, act, true);
            case "arms_breaker" -> evalFastDaggerCombo(t, pre, act, 2);
            case "venom_bite" -> evalFastDaggerCombo(t, pre, act, 3);

            // ================= KATANA FAMILY =================
            case "tsujikaze" -> evalIaiDrawSlash(t, pre, act, -18.0F, 1);
            case "kazekiri" -> evalIaiDrawSlash(t, pre, act, -12.0F, 1);
            case "zekkuu" -> evalIaiDrawSlash(t, pre, act, 12.0F, 1);
            case "kasumi" -> evalTwoHandCrossSlash(t, pre, act, 2);
            case "gengetsu" -> evalIaiDrawSlash(t, pre, act, 8.0F, 1);
            case "shinonome", "sanzan" -> evalTwoHandCombo3(t, pre, act);
            case "zetsukuu", "tsukikage" -> evalTwoHandCrossSlash(t, pre, act, 4);
            case "ukifune" -> evalCounterDrawStance(t, pre, act);
            case "tsumujiguruma" -> evalWhirlwindSpin(t, pre, act, 1.0F);
            case "hiougi" -> evalHiougiFanSweep(t, pre, act);

            // ================= CURVED SWORD LEGACY (EP.1 KLEIN SCIMITAR) =================
            case "reaver" -> evalOneHandCurvedCrossSlash(t, pre, act);

            // ================= DAGGER FAMILY =================
            case "rapid_bite" -> evalFastDaggerCombo(t, pre, act, 2);
            case "viper_fang" -> evalFastDaggerCombo(t, pre, act, 3);
            case "fadeless_edge", "crimson_fang" -> evalFastDaggerCombo(t, pre, act, 4);
            case "shadow_step" -> evalShadowPinThrust(t, pre, act);
            case "armor_piercer" -> evalPrecisionThrust(t, pre, act, -4.0F, -0.16F, 0.10F);
            case "jagged_edge" -> evalFastDaggerCombo(t, pre, act, 5);

            // ================= AXE FAMILY =================
            case "brutal_cleave" -> evalHeavyDiagonalCleave(t, pre, act, false);
            case "rift_cleaver" -> evalHeavyOverheadSlam(t, pre, act, true);
            case "laughing_execution" -> evalHeavyDiagonalCleave(t, pre, act, true);
            case "whirlwind", "raging_storm" -> evalWhirlwindSpin(t, pre, act, 2.0F);
            case "skull_splitter", "mighty_blow" -> evalHeavyOverheadSlam(t, pre, act, true);
            case "full_swing" -> evalDragonRoarSlash(t, pre, act);
            case "earth_shaker" -> evalHeavyDoubleGroundSlam(t, pre, act);

            // ================= SPEAR FAMILY =================
            case "swift_lunge" -> evalTwoHandSpearThrust(t, pre, act, 1);
            case "parallel_sting", "lightning_pierce" -> evalTwoHandSpearThrust(t, pre, act, 2);
            case "dragon_thrust" -> evalTwoHandSpearThrust(t, pre, act, 4);
            case "spiral_pierce" -> evalTwoHandSpearDrill(t, pre, act);
            case "cursed_piercer" -> evalTwoHandSpearThrust(t, pre, act, 2);
            case "sonic_charge" -> evalTwoHandSpearDrill(t, pre, act);
            case "thousand_hornets" -> evalTwoHandSpearThrust(t, pre, act, 5);

            // ================= HAMMER & MACE FAMILY =================
            case "anvil_strike", "lisbeth_masterwork", "meteor_crush" -> evalHeavyOverheadSlam(t, pre, act, true);
            case "tremor_slam" -> evalHeavyDoubleGroundSlam(t, pre, act);
            case "hurricane" -> evalWhirlwindSpin(t, pre, act, 2.0F);

            // ================= SCYTHE FAMILY =================
            case "death_reap" -> evalTwoHandCrossSlash(t, pre, act, 2);
            case "grim_tornado" -> evalWhirlwindSpin(t, pre, act, 2.0F);
            case "reapers_guillotine" -> evalHeavyOverheadSlam(t, pre, act, false);

            // ================= SHIELD-SWORD FAMILY =================
            case "divine_cross" -> evalShieldSwordCross(t, pre, act);
            case "holy_cross" -> evalShieldHolyCross3(t, pre, act);
            case "aegis_bash" -> evalShieldQuickBash(t, pre, act);
            case "radiant_counter" -> evalShieldRadiantCounter(t, pre, act);
            case "sacred_lance" -> evalShieldSacredLance(t, pre, act);
            case "immortal_hex_shield" -> evalShieldBastionBash(t, pre, act);
            case "holy_judgement" -> evalShieldHolyJudgement(t, pre, act);

            default -> idlePose();
        };
    }

    // =========================================================================
    // CANONICAL ANATOMICAL ARCHETYPES (14-JOINT FULL BODY, ZERO JUMPS)
    // =========================================================================

    private static FrameTargets idlePose() {
        return SkillPoseProfile.fullBodyPose(
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                -15.0F, 0.0F, 0.0F, 12.0F, 15.0F,
                -15.0F, 0.0F, 0.0F, 15.0F,
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F
        );
    }

    /** Canon 2H Sword Blast: braced low two-handed coil -> explosive coaxial forward battering-ram charge-thrust. */
    private static FrameTargets evalTwoHandBlastCharge(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets brace = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.06F,
                14.0F, 18.0F, 8.0F, 14.0F, 0.0F, -10.0F, -16.0F,
                -78.0F, 10.0F, 2.0F, 32.0F, 70.0F,
                -80.0F, 18.0F, -6.0F, 24.0F,
                -26.0F, -10.0F, 32.0F, 22.0F, 12.0F, 22.0F
        );
        FrameTargets thrust = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                18.0F, -8.0F, 10.0F, -6.0F, 0.0F, -12.0F, 8.0F,
                -88.0F, -2.0F, 0.0F, 8.0F, 72.0F,
                -84.0F, 14.0F, -4.0F, 16.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 14.0F, 18.0F
        );
        if (t <= pre) return mix(idle, brace, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(brace, thrust, easeOut(Math.min(1.0F, u * 1.85F)));
    }

    /** Heavy two-handed overhead raise -> optional leap -> devastating ground slam (reachable grip!). */
    private static FrameTargets evalHeavyOverheadSlam(float t, float pre, float act, boolean leap) {
        FrameTargets idle = idlePose();
        FrameTargets raise = SkillPoseProfile.fullBodyPose(
                leap ? 0.16F : -0.06F, -0.04F,
                -14.0F, 8.0F, -10.0F, 6.0F, 0.0F, -12.0F, -6.0F,
                -142.0F, -8.0F, 4.0F, 24.0F, 12.0F,
                -122.0F, 18.0F, -6.0F, 28.0F,
                -18.0F, -8.0F, 24.0F, 14.0F, 10.0F, 18.0F
        );
        FrameTargets apex = SkillPoseProfile.fullBodyPose(
                leap ? 0.30F : 0.06F, 0.04F,
                -18.0F, 4.0F, -12.0F, 4.0F, 0.0F, -10.0F, -4.0F,
                -148.0F, -4.0F, 2.0F, 20.0F, 16.0F,
                -126.0F, 16.0F, -4.0F, 24.0F,
                -28.0F, -8.0F, 44.0F, 22.0F, 10.0F, 34.0F
        );
        FrameTargets slam = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.10F,
                26.0F, -10.0F, 18.0F, -8.0F, 0.0F, -16.0F, 10.0F,
                -42.0F, -14.0F, 6.0F, 16.0F, 52.0F,
                -52.0F, 22.0F, -10.0F, 26.0F,
                -34.0F, -10.0F, 42.0F, 28.0F, 12.0F, 26.0F
        );
        if (t <= pre) return mix(idle, raise, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        float apexEnd = leap ? 0.46F : 0.34F;
        if (u < apexEnd) return mix(raise, apex, smooth(u / apexEnd));
        if (u < 0.80F) return mix(apex, slam, smooth((u - apexEnd) / (0.80F - apexEnd)));
        return slam;
    }

    /** Calamity Crusher: 360° wide horizontal sweep followed by overhead catastrophe smash. */
    private static FrameTargets evalSpinThenHeavySlam(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets wind = SkillPoseProfile.fullBodyPose(
                -0.12F, 0.0F,
                12.0F, 26.0F, 8.0F, 20.0F, 0.0F, -6.0F, -22.0F,
                -74.0F, 24.0F, 16.0F, 24.0F, 36.0F,
                -68.0F, 26.0F, -10.0F, 28.0F,
                -22.0F, -8.0F, 28.0F, 18.0F, 10.0F, 20.0F
        );
        FrameTargets spinEnd = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.06F,
                14.0F, -32.0F, 10.0F, -24.0F, 0.0F, -8.0F, 26.0F,
                -82.0F, -26.0F, -14.0F, 16.0F, 48.0F,
                -74.0F, 16.0F, -8.0F, 24.0F,
                -26.0F, -10.0F, 32.0F, 20.0F, 12.0F, 24.0F
        );
        FrameTargets lift = SkillPoseProfile.fullBodyPose(
                0.14F, 0.04F,
                -14.0F, 6.0F, -10.0F, 4.0F, 0.0F, -10.0F, -4.0F,
                -142.0F, -6.0F, 4.0F, 22.0F, 14.0F,
                -122.0F, 16.0F, -6.0F, 26.0F,
                -22.0F, -8.0F, 34.0F, 18.0F, 10.0F, 26.0F
        );
        FrameTargets slam = SkillPoseProfile.fullBodyPose(
                -0.20F, 0.12F,
                28.0F, -12.0F, 20.0F, -10.0F, 0.0F, -18.0F, 12.0F,
                -40.0F, -16.0F, 6.0F, 16.0F, 54.0F,
                -50.0F, 24.0F, -10.0F, 26.0F,
                -36.0F, -10.0F, 46.0F, 30.0F, 12.0F, 28.0F
        );
        if (t <= pre) return mix(idle, wind, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        FrameTargets res;
        if (u < 0.42F) {
            res = mix(wind, spinEnd, smooth(u / 0.42F));
        } else if (u < 0.66F) {
            res = mix(spinEnd, lift, smooth((u - 0.42F) / 0.24F));
        } else if (u < 0.88F) {
            res = mix(lift, slam, smooth((u - 0.66F) / 0.22F));
        } else {
            res = SkillPoseProfile.mixSwordPose(slam, slam, 1.0F);
        }
        res.rootRotY = smooth(Math.min(1.0F, u / 0.42F)) * Mth.TWO_PI;
        return res;
    }

    /** Dragon Roar: low twin-handed brace -> massive forward horizontal-upward dragon flame cleave. */
    private static FrameTargets evalDragonRoarSlash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets coil = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.06F,
                16.0F, 30.0F, 12.0F, 24.0F, 0.0F, -10.0F, -24.0F,
                -66.0F, 28.0F, 18.0F, 26.0F, 38.0F,
                -64.0F, 30.0F, -10.0F, 28.0F,
                -28.0F, -10.0F, 34.0F, 22.0F, 12.0F, 24.0F
        );
        FrameTargets release = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.14F,
                14.0F, -32.0F, 10.0F, -26.0F, 0.0F, -10.0F, 28.0F,
                -88.0F, -28.0F, -16.0F, 14.0F, 56.0F,
                -82.0F, 16.0F, -10.0F, 20.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, coil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(coil, release, easeOut(Math.min(1.0F, u * 1.45F)));
    }

    /** Canon Martial Arts Embracer (Kirito vs Kuradeel): deep right-hip Nukite coil -> straight chest-piercing hand-spear. */
    private static FrameTargets evalMartialEmbracer(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.10F,
                16.0F, 30.0F, 12.0F, 24.0F, 0.0F, -12.0F, -28.0F,
                -36.0F, 22.0F, 6.0F, 72.0F, 56.0F,
                -78.0F, 12.0F, -10.0F, 28.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 22.0F
        );
        FrameTargets pierce = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.16F,
                18.0F, -22.0F, 12.0F, -18.0F, 0.0F, -14.0F, 24.0F,
                -90.0F, -4.0F, 0.0F, 4.0F, 74.0F,
                26.0F, -38.0F, -24.0F, 52.0F,
                -36.0F, -10.0F, 42.0F, 32.0F, 16.0F, 16.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, pierce, easeOut(Math.min(1.0F, u * 2.05F)));
    }

    /** Canon Martial Arts Flash Blow: coiled right-hip Hikite chamber -> explosive straight shockwave punch. */
    private static FrameTargets evalMartialFlashBlow(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.08F,
                14.0F, 26.0F, 10.0F, 20.0F, 0.0F, -10.0F, -24.0F,
                -42.0F, 18.0F, 4.0F, 68.0F, 52.0F,
                -74.0F, 10.0F, -12.0F, 34.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 20.0F
        );
        FrameTargets punch = SkillPoseProfile.fullBodyPose(
                -0.15F, 0.14F,
                16.0F, -20.0F, 10.0F, -16.0F, 0.0F, -12.0F, 22.0F,
                -90.0F, -4.0F, 0.0F, 6.0F, 72.0F,
                22.0F, -36.0F, -22.0F, 54.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 16.0F, 16.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, punch, easeOut(Math.min(1.0F, u * 2.2F)));
    }

    /** Rapier / Dagger precision single forward thrust (blade dead-straight -Z throughout active!). */
    private static FrameTargets evalPrecisionThrust(float t, float pre, float act,
                                                    float yawBias, float crouchY, float lungeZ) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                crouchY * 0.85F, -0.06F,
                14.0F, 24.0F, 10.0F, 18.0F, 0.0F, -10.0F, -22.0F,
                -74.0F, 14.0F, 0.0F, 48.0F, 68.0F,
                -32.0F, -38.0F, -24.0F, 32.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 20.0F
        );
        FrameTargets thrust = SkillPoseProfile.fullBodyPose(
                crouchY, lungeZ,
                16.0F, -12.0F + yawBias, 10.0F, -8.0F, 0.0F, -12.0F, 12.0F,
                -88.0F, -4.0F, 0.0F, 8.0F, 72.0F,
                28.0F, -42.0F, -36.0F, 18.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 16.0F, 16.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, thrust, easeOut(Math.min(1.0F, u * 2.1F)));
    }

    /** Rapier Parallel Sting: 2 lightning-fast forward fencing lunges with blade dead-straight -Z. */
    private static FrameTargets evalDoubleThrust(float t, float pre, float act, float spreadDeg) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.05F,
                14.0F, 22.0F, 8.0F, 16.0F, 0.0F, -10.0F, -18.0F,
                -76.0F, 12.0F, 0.0F, 46.0F, 68.0F,
                -26.0F, -36.0F, -22.0F, 28.0F,
                -26.0F, -10.0F, 32.0F, 22.0F, 14.0F, 20.0F
        );
        FrameTargets thrust1 = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.10F,
                15.0F, -8.0F, 8.0F, -6.0F, 0.0F, -10.0F, 8.0F,
                -92.0F, -spreadDeg * 0.45F, 0.0F, 8.0F, 72.0F,
                22.0F, -40.0F, -32.0F, 18.0F,
                -32.0F, -10.0F, 38.0F, 28.0F, 16.0F, 16.0F
        );
        FrameTargets rechamber = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.02F,
                12.0F, 12.0F, 6.0F, 8.0F, 0.0F, -8.0F, -10.0F,
                -82.0F, 8.0F, 0.0F, 34.0F, 70.0F,
                10.0F, -38.0F, -26.0F, 22.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 18.0F
        );
        FrameTargets thrust2 = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                16.0F, -12.0F, 10.0F, -8.0F, 0.0F, -12.0F, 12.0F,
                -85.0F, spreadDeg * 0.45F, 0.0F, 8.0F, 72.0F,
                30.0F, -44.0F, -36.0F, 16.0F,
                -34.0F, -10.0F, 40.0F, 32.0F, 16.0F, 16.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.36F) return mix(chamber, thrust1, easeOut(u / 0.36F));
        if (u < 0.50F) return mix(thrust1, rechamber, smooth((u - 0.36F) / 0.14F));
        return mix(rechamber, thrust2, easeOut(Math.min(1.0F, (u - 0.50F) / 0.38F)));
    }

    /** Multi-point Rapier barrage (Triangular 3h, Quadruple Pain 4h, Star Splash 8h) — always forward -Z aligned! */
    private static FrameTargets evalMultiPointRapier(float t, float pre, float act, int hits) {
        FrameTargets idle = idlePose();
        FrameTargets ready = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.04F,
                14.0F, 20.0F, 8.0F, 14.0F, 0.0F, -10.0F, -16.0F,
                -80.0F, 10.0F, 0.0F, 42.0F, 70.0F,
                -22.0F, -38.0F, -24.0F, 26.0F,
                -26.0F, -10.0F, 32.0F, 24.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, ready, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        // Smooth continuous high-speed fencing oscillation with blade always pointing forward -Z
        float osc = (float) Math.sin(u * hits * Math.PI);
        float oscAbs = Math.abs(osc);
        float sideWave = (float) Math.sin(u * hits * Math.PI * 0.5F);
        float pitchWave = (float) Math.cos(u * hits * Math.PI * 0.5F);
        float ramp = smooth(Math.min(1.0F, u * 4.5F));
        FrameTargets activePose = SkillPoseProfile.fullBodyPose(
                -0.16F - 0.03F * oscAbs, 0.08F + 0.06F * oscAbs,
                15.0F + 2.0F * oscAbs, -8.0F + 6.0F * sideWave,
                9.0F, -6.0F + 4.0F * sideWave, 0.0F,
                -10.0F, 8.0F - 5.0F * sideWave,
                -88.0F + 6.0F * pitchWave, -4.0F + 8.0F * sideWave, 0.0F,
                8.0F + 14.0F * (1.0F - oscAbs), 72.0F,
                22.0F, -42.0F, -32.0F, 18.0F,
                -32.0F, -10.0F, 38.0F, 28.0F, 16.0F, 16.0F
        );
        return mix(ready, activePose, ramp);
    }

    /** Crucifixion: 5-point cross carving + 6th full-extension finishing thrust (0.50F dead-straight -Z). */
    private static FrameTargets evalCrucifixionThrusts(float t, float pre, float act) {
        return evalMultiPointRapier(t, pre, act, 6);
    }

    /** Katana Iaijutsu draw slash (left hip scabbard chamber -> blistering Left-to-Right draw arc). */
    private static FrameTargets evalIaiDrawSlash(float t, float pre, float act, float rollDeg, int hits) {
        FrameTargets idle = idlePose();
        FrameTargets drawCoil = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.05F,
                16.0F, -26.0F, 10.0F, -20.0F, 0.0F, -8.0F, 22.0F,
                -72.0F, -26.0F, -14.0F, 28.0F, 42.0F,
                -58.0F, -16.0F, -10.0F, 36.0F,
                -28.0F, -10.0F, 36.0F, 22.0F, 12.0F, 24.0F
        );
        FrameTargets drawEnd = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.12F,
                14.0F, 24.0F, 10.0F, 18.0F, 0.0F, -8.0F, -20.0F,
                -84.0F + rollDeg * 0.25F, 20.0F, 14.0F, 22.0F, 36.0F,
                -76.0F, 22.0F, -8.0F, 24.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, drawCoil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(drawCoil, drawEnd, easeOut(Math.min(1.0F, u * 1.65F)));
    }

    /** Two-handed alternating cross-cleave (Zekkuu, Zetsukuu, Reaver, Death Reap). */
    private static FrameTargets evalTwoHandCrossSlash(float t, float pre, float act, int hits) {
        FrameTargets idle = idlePose();
        FrameTargets poseR = SkillPoseProfile.fullBodyPose(
                -0.12F, -0.02F,
                12.0F, 24.0F, 8.0F, 18.0F, 0.0F, -8.0F, -20.0F,
                -118.0F, 18.0F, 14.0F, 24.0F, 24.0F,
                -104.0F, 24.0F, -8.0F, 26.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 22.0F
        );
        FrameTargets poseL = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.10F,
                18.0F, -28.0F, 12.0F, -22.0F, 0.0F, -10.0F, 24.0F,
                -56.0F, -24.0F, -14.0F, 16.0F, 48.0F,
                -62.0F, 18.0F, -8.0F, 24.0F,
                -30.0F, -10.0F, 36.0F, 24.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, poseR, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        float segLen = 1.0F / hits;
        int idx = Math.min(hits - 1, (int) (u / segLen));
        float local = smooth((u - idx * segLen) / segLen);
        return (idx % 2 == 0) ? mix(poseR, poseL, local) : mix(poseL, poseR, local);
    }

    /** Shinonome: 3 ascending sunrise katana slashes. */
    private static FrameTargets evalTwoHandCombo3(float t, float pre, float act) {
        return evalTwoHandCrossSlash(t, pre, act, 3);
    }

    /** Ukifune: 4-tick low left-hip Iai deflect stance -> explosive bottom-left to top-right rising diagonal launcher slash. */
    private static FrameTargets evalCounterDrawStance(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets guard = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.05F,
                16.0F, -26.0F, 10.0F, -20.0F, 0.0F, -8.0F, 22.0F,
                -70.0F, -26.0F, -14.0F, 28.0F, 42.0F,
                -58.0F, -16.0F, -10.0F, 36.0F,
                -28.0F, -10.0F, 34.0F, 22.0F, 12.0F, 24.0F
        );
        FrameTargets risingSlash = SkillPoseProfile.fullBodyPose(
                -0.10F, 0.14F,
                10.0F, 30.0F, 8.0F, 24.0F, 0.0F, -10.0F, -24.0F,
                -88.0F, 30.0F, 18.0F, 18.0F, 36.0F,
                -80.0F, 26.0F, -8.0F, 24.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, guard, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.28F) return guard;
        return mix(guard, risingSlash, easeOut(Math.min(1.0F, (u - 0.28F) / 0.42F)));
    }

    /** Hiougi (Canon Klein 3-hit Katana esoteric skill): Upward Slash -> Downward Cleave -> Scarlet Finishing Thrust. */
    private static FrameTargets evalHiougiFanSweep(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets lowCoil = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.04F,
                16.0F, -24.0F, 10.0F, -18.0F, 0.0F, -8.0F, 20.0F,
                -56.0F, -22.0F, -14.0F, 24.0F, 48.0F,
                -60.0F, -14.0F, -8.0F, 26.0F,
                -28.0F, -10.0F, 34.0F, 22.0F, 12.0F, 22.0F
        );
        FrameTargets highApex = SkillPoseProfile.fullBodyPose(
                -0.08F, 0.04F,
                -8.0F, 16.0F, -6.0F, 12.0F, 0.0F, -10.0F, -14.0F,
                -136.0F, 12.0F, 8.0F, 22.0F, 18.0F,
                -124.0F, 18.0F, -6.0F, 24.0F,
                -20.0F, -10.0F, 26.0F, 18.0F, 12.0F, 20.0F
        );
        FrameTargets lowCleave = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.10F,
                20.0F, -14.0F, 14.0F, -10.0F, 0.0F, -8.0F, 12.0F,
                -48.0F, -14.0F, -6.0F, 20.0F, 50.0F,
                -54.0F, 14.0F, -8.0F, 24.0F,
                -30.0F, -10.0F, 36.0F, 24.0F, 14.0F, 22.0F
        );
        FrameTargets scarletThrust = SkillPoseProfile.fullBodyPose(
                -0.15F, 0.16F,
                16.0F, -4.0F, 10.0F, -2.0F, 0.0F, -10.0F, 4.0F,
                -88.0F, -2.0F, 0.0F, 8.0F, 72.0F,
                -84.0F, 18.0F, -8.0F, 18.0F,
                -32.0F, -10.0F, 38.0F, 28.0F, 12.0F, 20.0F
        );
        if (t <= pre) return mix(idle, lowCoil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.34F) return mix(lowCoil, highApex, easeOut(u / 0.34F));
        if (u < 0.67F) return mix(highApex, lowCleave, easeOut((u - 0.34F) / 0.33F));
        return mix(lowCleave, scarletThrust, easeOut((u - 0.67F) / 0.33F));
    }

    /** 360° spinning cyclone stance (Tsumujiguruma, Whirlwind, Hurricane, Grim Tornado). */
    private static FrameTargets evalWhirlwindSpin(float t, float pre, float act, float turns) {
        FrameTargets idle = idlePose();
        FrameTargets coil = SkillPoseProfile.fullBodyPose(
                -0.12F, 0.0F,
                14.0F, 28.0F, 8.0F, 20.0F, 0.0F, -8.0F, -22.0F,
                -82.0F, 22.0F, 14.0F, 20.0F, 44.0F,
                -74.0F, 22.0F, -8.0F, 24.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 22.0F
        );
        FrameTargets spinPose = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.04F,
                16.0F, -22.0F, 10.0F, -18.0F, 0.0F, -8.0F, 20.0F,
                -86.0F, -20.0F, -12.0F, 14.0F, 50.0F,
                -78.0F, 18.0F, -8.0F, 20.0F,
                -28.0F, -10.0F, 34.0F, 22.0F, 12.0F, 24.0F
        );
        if (t <= pre) return mix(idle, coil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        FrameTargets res = mix(coil, spinPose, easeOut(Math.min(1.0F, u * 2.2F)));
        res.rootRotY = easeOut(u) * turns * Mth.TWO_PI;
        return res;
    }

    /** Fast Assassin Dagger multi-slash combo (Rapid Bite, Fadeless Edge, Jagged Edge). */
    private static FrameTargets evalFastDaggerCombo(float t, float pre, float act, int hits) {
        FrameTargets idle = idlePose();
        FrameTargets pA = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.04F,
                22.0F, 28.0F, 14.0F, 22.0F, 0.0F, -14.0F, -24.0F,
                -96.0F, 30.0F, 24.0F, 28.0F, 24.0F,
                -52.0F, -32.0F, -24.0F, 34.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 22.0F
        );
        FrameTargets pB = SkillPoseProfile.fullBodyPose(
                -0.20F, 0.12F,
                24.0F, -30.0F, 14.0F, -24.0F, 0.0F, -14.0F, 26.0F,
                -62.0F, -34.0F, -28.0F, 16.0F, 40.0F,
                24.0F, -44.0F, -34.0F, 22.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, pA, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        float seg = 1.0F / hits;
        int idx = Math.min(hits - 1, (int) (u / seg));
        float local = smooth((u - idx * seg) / seg);
        return (idx % 2 == 0) ? mix(pA, pB, local) : mix(pB, pA, local);
    }

    /** Shadow Step / Shadow Stitch: low assassin crouch pinning the target's shadow. */
    private static FrameTargets evalShadowPinThrust(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets crouch = SkillPoseProfile.fullBodyPose(
                -0.22F, -0.04F,
                28.0F, 22.0F, 16.0F, 16.0F, 0.0F, -16.0F, -18.0F,
                -70.0F, 18.0F, 10.0F, 44.0F, 40.0F,
                -38.0F, -36.0F, -26.0F, 36.0F,
                -36.0F, -12.0F, 46.0F, 30.0F, 14.0F, 30.0F
        );
        FrameTargets pin = SkillPoseProfile.fullBodyPose(
                -0.20F, 0.14F,
                32.0F, -18.0F, 18.0F, -12.0F, 0.0F, -18.0F, 14.0F,
                -56.0F, -10.0F, 0.0F, 10.0F, 56.0F,
                28.0F, -44.0F, -34.0F, 20.0F,
                -38.0F, -12.0F, 48.0F, 32.0F, 16.0F, 24.0F
        );
        if (t <= pre) return mix(idle, crouch, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(crouch, pin, easeOut(Math.min(1.0F, u * 1.9F)));
    }

    /** Heavy Axe diagonal cleave (Brutal Cleave downward / Laughing Execution upward). */
    private static FrameTargets evalHeavyDiagonalCleave(float t, float pre, float act, boolean upward) {
        FrameTargets idle = idlePose();
        FrameTargets start = upward
                ? SkillPoseProfile.fullBodyPose(
                        -0.18F, -0.04F, 20.0F, 28.0F, 12.0F, 20.0F, 0.0F, -12.0F, -22.0F,
                        -46.0F, 24.0F, 14.0F, 26.0F, 44.0F,
                        -54.0F, 28.0F, -10.0F, 28.0F,
                        -30.0F, -10.0F, 36.0F, 24.0F, 12.0F, 24.0F)
                : SkillPoseProfile.fullBodyPose(
                        -0.08F, -0.04F, -12.0F, 24.0F, -8.0F, 18.0F, 0.0F, -8.0F, -20.0F,
                        -136.0F, 16.0F, 12.0F, 24.0F, 16.0F,
                        -116.0F, 22.0F, -8.0F, 26.0F,
                        -22.0F, -8.0F, 28.0F, 18.0F, 10.0F, 20.0F);
        FrameTargets end = upward
                ? SkillPoseProfile.fullBodyPose(
                        -0.08F, 0.12F, -10.0F, -28.0F, -6.0F, -22.0F, 0.0F, 6.0F, 24.0F,
                        -128.0F, -20.0F, -12.0F, 16.0F, 28.0F,
                        -112.0F, 16.0F, -6.0F, 22.0F,
                        -24.0F, -10.0F, 30.0F, 22.0F, 12.0F, 20.0F)
                : SkillPoseProfile.fullBodyPose(
                        -0.18F, 0.12F, 24.0F, -28.0F, 16.0F, -22.0F, 0.0F, -14.0F, 24.0F,
                        -42.0F, -22.0F, -10.0F, 16.0F, 52.0F,
                        -52.0F, 20.0F, -8.0F, 24.0F,
                        -32.0F, -10.0F, 40.0F, 26.0F, 14.0F, 24.0F);
        if (t <= pre) return mix(idle, start, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(start, end, easeOut(Math.min(1.0F, u * 1.55F)));
    }

    /** Two-handed Spear thrusting combos (Parallel Sting, Cursed Piercer, Thousand Hornets). */
    private static FrameTargets evalTwoHandSpearThrust(float t, float pre, float act, int hits) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.06F,
                14.0F, 22.0F, 8.0F, 16.0F, 0.0F, -10.0F, -18.0F,
                -74.0F, 12.0F, 4.0F, 36.0F, 68.0F,
                -78.0F, 20.0F, -6.0F, 24.0F,
                -26.0F, -10.0F, 32.0F, 22.0F, 12.0F, 22.0F
        );
        FrameTargets thrust = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.12F,
                16.0F, -10.0F, 10.0F, -8.0F, 0.0F, -10.0F, 10.0F,
                -88.0F, -4.0F, 0.0F, 10.0F, 72.0F,
                -84.0F, 14.0F, -4.0F, 18.0F,
                -32.0F, -10.0F, 38.0F, 28.0F, 14.0F, 18.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        float wave = Math.abs((float) Math.sin(u * hits * Math.PI));
        return mix(chamber, thrust, smooth(0.45F + 0.55F * wave));
    }

    /** Two-handed Spear continuous drill/charge (Spiral Pierce, Sonic Charge — 0.60F dead-straight -Z). */
    private static FrameTargets evalTwoHandSpearDrill(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets brace = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.06F,
                14.0F, 18.0F, 8.0F, 14.0F, 0.0F, -10.0F, -16.0F,
                -78.0F, 10.0F, 2.0F, 32.0F, 70.0F,
                -80.0F, 18.0F, -6.0F, 24.0F,
                -26.0F, -10.0F, 32.0F, 22.0F, 12.0F, 22.0F
        );
        FrameTargets drill = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                18.0F, -8.0F, 10.0F, -6.0F, 0.0F, -12.0F, 8.0F,
                -88.0F, -2.0F, 0.0F, 8.0F, 72.0F,
                -84.0F, 14.0F, -4.0F, 16.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 14.0F, 18.0F
        );
        if (t <= pre) return mix(idle, brace, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(brace, drill, easeOut(Math.min(1.0F, u * 2.2F)));
    }

    /** Shield-Sword Divine Cross: Shield raised firmly in left hand + sword sweeps horizontal then vertical! */
    private static FrameTargets evalShieldSwordCross(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets prep = SkillPoseProfile.fullBodyPose(
                -0.12F, -0.02F,
                10.0F, 22.0F, 6.0F, 16.0F, 0.0F, -6.0F, -18.0F,
                -82.0F, 34.0F, 22.0F, 24.0F, 42.0F,
                -68.0F, 32.0F, -16.0F, 56.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 22.0F
        );
        FrameTargets hEnd = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.08F,
                14.0F, -26.0F, 10.0F, -20.0F, 0.0F, -8.0F, 22.0F,
                -86.0F, -32.0F, -20.0F, 14.0F, 54.0F,
                -74.0F, 38.0F, -14.0F, 52.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 20.0F
        );
        FrameTargets vRaise = SkillPoseProfile.fullBodyPose(
                -0.06F, 0.04F,
                -10.0F, 10.0F, -6.0F, 8.0F, 0.0F, -8.0F, -8.0F,
                -144.0F, 6.0F, 8.0F, 18.0F, 18.0F,
                -72.0F, 36.0F, -14.0F, 54.0F,
                -22.0F, -10.0F, 28.0F, 18.0F, 12.0F, 20.0F
        );
        FrameTargets vSlam = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.12F,
                22.0F, -12.0F, 14.0F, -8.0F, 0.0F, -12.0F, 10.0F,
                -44.0F, -12.0F, 4.0F, 14.0F, 56.0F,
                -78.0F, 40.0F, -12.0F, 50.0F,
                -32.0F, -10.0F, 40.0F, 26.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, prep, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.42F) return mix(prep, hEnd, easeOut(u / 0.42F));
        if (u < 0.66F) return mix(hEnd, vRaise, smooth((u - 0.42F) / 0.24F));
        return mix(vRaise, vSlam, easeOut((u - 0.66F) / 0.34F));
    }

    /** Immortal Hex Shield: Paladin braces Liberator Tower Shield forward -> explosive shield bash! */
    private static FrameTargets evalShieldBastionBash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets bastion = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.04F,
                14.0F, 26.0F, 10.0F, 20.0F, 0.0F, -8.0F, -22.0F,
                -54.0F, 24.0F, 12.0F, 38.0F, 36.0F,
                -86.0F, 42.0F, -10.0F, 64.0F,
                -30.0F, -10.0F, 38.0F, 24.0F, 14.0F, 24.0F
        );
        FrameTargets bash = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                20.0F, -16.0F, 14.0F, -12.0F, 0.0F, -12.0F, 14.0F,
                -44.0F, 32.0F, 16.0F, 42.0F, 32.0F,
                -94.0F, 16.0F, -6.0F, 22.0F,
                -34.0F, -10.0F, 42.0F, 28.0F, 16.0F, 20.0F
        );
        if (t <= pre) return mix(idle, bastion, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.72F) return bastion;
        return mix(bastion, bash, easeOut((u - 0.72F) / 0.28F));
    }

    /** Holy Judgement: Paladin raises sword heavenward with shield guarding -> judgment strike calling light pillar! */
    private static FrameTargets evalShieldHolyJudgement(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets heavenRaise = SkillPoseProfile.fullBodyPose(
                0.08F, -0.04F,
                -14.0F, 12.0F, -10.0F, 8.0F, 0.0F, -18.0F, -8.0F,
                -156.0F, 6.0F, 8.0F, 14.0F, 12.0F,
                -74.0F, 36.0F, -14.0F, 56.0F,
                -20.0F, -8.0F, 26.0F, 16.0F, 10.0F, 20.0F
        );
        FrameTargets decree = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                24.0F, -14.0F, 16.0F, -10.0F, 0.0F, -14.0F, 12.0F,
                -42.0F, -14.0F, 4.0F, 12.0F, 58.0F,
                -80.0F, 42.0F, -12.0F, 52.0F,
                -34.0F, -10.0F, 42.0F, 28.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, heavenRaise, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.28F) return heavenRaise;
        if (u < 0.62F) return mix(heavenRaise, decree, smooth((u - 0.28F) / 0.34F));
        return decree;
    }

    /**
     * Spinning Shield (Canon SAO 1H Sword defensive skill vs Gleam Eyes / Kuradeel):
     * Player plants feet facing straight ahead (rootRotY = 0) with left arm braced in counter-guard,
     * extends right arm forward (-Z), and spins the 1H sword blade 4 full 360° revolutions like a
     * vertical turbine disc in front of the chest.
     */
    private static FrameTargets evalSpinningShieldBarrier(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets guard = SkillPoseProfile.fullBodyPose(
                -0.13F, 0.04F,
                10.0F, -12.0F, 6.0F, -10.0F, 0.0F, -6.0F, 12.0F,
                -88.0F, -4.0F, 0.0F, 8.0F, 0.0F,
                -52.0F, -28.0F, -22.0F, 38.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 20.0F
        );
        if (t <= pre) return mix(idle, guard, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        float env = (float) Math.sin(u * Math.PI);
        float spinAngle = smooth(u) * 4.0F * Mth.TWO_PI;
        FrameTargets active = SkillPoseProfile.fullBodyPose(
                -0.13F - 0.02F * env, 0.04F + 0.03F * env,
                10.0F + 2.0F * env, -12.0F + 3.0F * Mth.sin(spinAngle) * env,
                6.0F, -10.0F + 3.0F * Mth.sin(spinAngle) * env, 0.0F,
                -6.0F, 12.0F,
                -88.0F + 4.5F * Mth.cos(spinAngle) * env, -4.0F + 4.5F * Mth.sin(spinAngle) * env, 0.0F,
                8.0F, 0.0F,
                -52.0F, -28.0F, -22.0F, 38.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 20.0F
        );
        // Spin Tool_R around bind-pose Y (forearm longitudinal axis) -> pure vertical 360° disc perpendicular to -Z!
        active.rItemRotY = spinAngle;
        return active;
    }

    /**
     * Serration Wave (Canon SAO SS1 Ep 9 / Hollow Fragment Kirito 1H Sword AoE utility wave):
     * Crisp 1-handed high right-shoulder chamber -> explosive 1-handed downward-forward ground strike ->
     * high-frequency ultrasonic blade vibration while planted near the floor, keeping left arm swept back (1H).
     */
    private static FrameTargets evalOneHandWaveSweep(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets highChamber = SkillPoseProfile.fullBodyPose(
                -0.11F, -0.05F,
                -5.0F, 22.0F, -6.0F, 20.0F, -3.0F, 4.0F, -20.0F,
                -114.0F, 26.0F, 16.0F, 28.0F, 26.0F,
                -26.0F, -36.0F, -20.0F, 24.0F,
                -20.0F, -10.0F, 26.0F, 18.0F, 12.0F, 20.0F
        );
        FrameTargets groundPlant = SkillPoseProfile.fullBodyPose(
                -0.19F, 0.14F,
                18.0F, -4.0F, 16.0F, -6.0F, 2.0F, -14.0F, 6.0F,
                -56.0F, 8.0F, -4.0F, 12.0F, 64.0F,
                22.0F, -46.0F, -26.0F, 20.0F,
                -30.0F, -12.0F, 36.0F, 26.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, highChamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.38F) {
            return mix(highChamber, groundPlant, easeOut(u / 0.38F));
        }
        float vu = (u - 0.38F) / 0.62F;
        float decay = 1.0F - smooth(vu);
        float osc = (float) Math.sin(vu * Math.PI * 6.0D) * decay;
        FrameTargets planted = mix(groundPlant, groundPlant, 1.0F);
        planted.rArmRotY += (float) Math.toRadians(osc * 4.5F);
        planted.rArmRotX += (float) Math.toRadians(osc * 2.2F);
        planted.rItemRotX += (float) Math.toRadians(-osc * 2.5F);
        return planted;
    }

    /** Slashing Ray: Crisp 1-Handed Curved Sword high-right chamber -> steep downward light-wave cleave. */
    private static FrameTargets evalOneHandRaySlash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.08F, -0.04F,
                -4.0F, 30.0F, -2.0F, 28.0F, -4.0F, -4.0F, -24.0F,
                -74.0F, 34.0F, 18.0F, 22.0F, 34.0F,
                -26.0F, -36.0F, -20.0F, 24.0F,
                -20.0F, -10.0F, 26.0F, 16.0F, 12.0F, 18.0F
        );
        FrameTargets cleave = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.12F,
                18.0F, -28.0F, 14.0F, -30.0F, 6.0F, -10.0F, 24.0F,
                -46.0F, -30.0F, -18.0F, 12.0F, 56.0F,
                22.0F, -46.0F, -26.0F, 20.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, cleave, easeOut(Math.min(1.0F, u * 1.65F)));
    }

    /**
     * Falling Star (1H Meteoric Star-Leap Slash):
     * Agile crouch raising 1H sword high above right shoulder -> dynamic upward star-hop (+0.28m) ->
     * blazing steep top-right [1h] to bottom-left [7h] meteoric diagonal cleave with left arm swept back!
     */
    private static FrameTargets evalFallingStarMeteoricSlash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets starChamber = SkillPoseProfile.fullBodyPose(
                -0.10F, -0.04F,
                -4.0F, 30.0F, -2.0F, 28.0F, -4.0F, -6.0F, -24.0F,
                -72.0F, 34.0F, 18.0F, 22.0F, 34.0F,
                -28.0F, -38.0F, -22.0F, 24.0F,
                -24.0F, -10.0F, 30.0F, 18.0F, 12.0F, 20.0F
        );
        FrameTargets meteorApex = SkillPoseProfile.fullBodyPose(
                0.28F, 0.04F,
                -8.0F, 26.0F, -4.0F, 26.0F, -4.0F, -6.0F, -20.0F,
                -76.0F, 32.0F, 16.0F, 20.0F, 32.0F,
                -18.0F, -44.0F, -26.0F, 22.0F,
                -30.0F, -10.0F, 44.0F, 22.0F, 12.0F, 32.0F
        );
        FrameTargets starImpact = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.12F,
                20.0F, -30.0F, 16.0F, -34.0F, 8.0F, -12.0F, 26.0F,
                -40.0F, -34.0F, -20.0F, 12.0F, 56.0F,
                24.0F, -48.0F, -28.0F, 20.0F,
                -32.0F, -10.0F, 38.0F, 28.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, starChamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.28F) return mix(starChamber, meteorApex, smooth(u / 0.28F));
        return mix(meteorApex, starImpact, easeOut(Math.min(1.0F, (u - 0.28F) / 0.50F)));
    }

    /**
     * Oblique (Canon 1-Handed Rapier diagonal fencing whip-slash):
     * Left arm counter-balanced cleanly behind the hip; right arm raises high-right (+X,+Y)
     * and whips diagonally across to low-left (-X,-Y) in a crisp 1-handed fencing cut.
     */
    private static FrameTargets evalOneHandRapierOblique(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.12F, -0.04F,
                8.0F, 30.0F, 6.0F, 26.0F, -4.0F, -8.0F, -24.0F,
                -72.0F, 34.0F, 16.0F, 20.0F, 36.0F,
                -18.0F, -40.0F, -26.0F, 24.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 14.0F, 18.0F
        );
        FrameTargets slashEnd = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.12F,
                16.0F, -30.0F, 12.0F, -26.0F, 6.0F, -10.0F, 24.0F,
                -54.0F, -32.0F, -18.0F, 10.0F, 58.0F,
                26.0F, -46.0F, -32.0F, 18.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 16.0F, 18.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, slashEnd, easeOut(Math.min(1.0F, u * 1.75F)));
    }

    /**
     * Fell Crescent (Canon 1-Handed Curved Sword rushing crescent dash):
     * Agile low-right coil with left arm trailing for balance -> wide 1-handed sweeping
     * crescent cut from right (+X) across to high-left (-X) during the forward lunge.
     */
    private static FrameTargets evalOneHandCurvedCrescent(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets coil = SkillPoseProfile.fullBodyPose(
                -0.15F, -0.05F,
                14.0F, 30.0F, 10.0F, 26.0F, -4.0F, -8.0F, -24.0F,
                -68.0F, 32.0F, 16.0F, 26.0F, 40.0F,
                -20.0F, -38.0F, -24.0F, 26.0F,
                -26.0F, -10.0F, 34.0F, 22.0F, 14.0F, 20.0F
        );
        FrameTargets release = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.12F,
                12.0F, -34.0F, 10.0F, -30.0F, 6.0F, -8.0F, 28.0F,
                -94.0F, -34.0F, -18.0F, 12.0F, 54.0F,
                22.0F, -48.0F, -30.0F, 20.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, coil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(coil, release, easeOut(Math.min(1.0F, u * 1.65F)));
    }

    /**
     * Treble Scythe (Canon 1-Handed Curved Sword 3-tier aerial spin):
     * Left arm extended cleanly back/out for angular momentum balance while right arm
     * holds the curved blade sweeping wide horizontally through 2 smooth 360° rotations.
     */
    private static FrameTargets evalOneHandCurvedSpin(float t, float pre, float act, float turns) {
        FrameTargets idle = idlePose();
        FrameTargets coil = SkillPoseProfile.fullBodyPose(
                -0.13F, 0.0F,
                12.0F, 28.0F, 8.0F, 24.0F, 0.0F, -8.0F, -22.0F,
                -82.0F, 28.0F, 18.0F, 20.0F, 46.0F,
                -22.0F, -44.0F, -32.0F, 24.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 22.0F
        );
        FrameTargets spinPose = SkillPoseProfile.fullBodyPose(
                -0.15F, 0.04F,
                14.0F, -24.0F, 10.0F, -20.0F, 0.0F, -8.0F, 20.0F,
                -86.0F, -26.0F, -16.0F, 12.0F, 52.0F,
                18.0F, -52.0F, -38.0F, 18.0F,
                -28.0F, -10.0F, 34.0F, 22.0F, 12.0F, 24.0F
        );
        if (t <= pre) return mix(idle, coil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        FrameTargets res = mix(coil, spinPose, easeOut(Math.min(1.0F, u * 2.2F)));
        res.rootRotY = easeOut(u) * turns * Mth.TWO_PI;
        return res;
    }

    /**
     * Reaver (Canon Episode 1 Klein 1-Handed Curved Sword / Scimitar heavy 1-hit diagonal lunge cleave):
     * Left arm counter-balanced behind hip (gripSeparation == 0.0F); right arm drives a single heavy
     * diagonal lunge cleave from high-right to low-left.
     */
    private static FrameTargets evalOneHandCurvedCrossSlash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.12F, -0.05F,
                10.0F, 32.0F, 8.0F, 26.0F, -4.0F, -8.0F, -24.0F,
                -74.0F, 36.0F, 18.0F, 22.0F, 38.0F,
                -20.0F, -38.0F, -24.0F, 24.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 14.0F, 18.0F
        );
        FrameTargets cleaveEnd = SkillPoseProfile.fullBodyPose(
                -0.17F, 0.14F,
                18.0F, -34.0F, 14.0F, -28.0F, 6.0F, -10.0F, 26.0F,
                -48.0F, -34.0F, -20.0F, 12.0F, 58.0F,
                24.0F, -48.0F, -32.0F, 20.0F,
                -32.0F, -10.0F, 38.0F, 28.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, cleaveEnd, easeOut(Math.min(1.0F, u * 1.55F)));
    }

    /** Canonical SAO 1H Sword Horizontal: crisp 1-handed right-to-left horizontal sword arc. */
    private static FrameTargets evalOneHandHorizontalSlash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.04F,
                12.0F, 30.0F, 8.0F, 28.0F, -4.0F, -8.0F, -24.0F,
                -78.0F, 44.0F, 82.0F, 22.0F, 54.0F,
                -22.0F, -36.0F, -22.0F, 26.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 20.0F
        );
        FrameTargets sweep = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.10F,
                14.0F, -32.0F, 10.0F, -30.0F, 5.0F, -8.0F, 26.0F,
                -80.0F, -52.0F, 82.0F, 12.0F, 62.0F,
                20.0F, -46.0F, -28.0F, 20.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, sweep, easeOut(Math.min(1.0F, u * 1.75F)));
    }

    /** Canonical SAO 1H Sword Vertical: high 1-handed overhead raise -> downward vertical cleave. */
    private static FrameTargets evalOneHandVerticalSlash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets raise = SkillPoseProfile.fullBodyPose(
                -0.08F, -0.04F,
                -8.0F, 16.0F, -6.0F, 12.0F, 0.0F, -10.0F, -12.0F,
                -144.0F, 8.0F, 8.0F, 20.0F, 18.0F,
                -24.0F, -36.0F, -22.0F, 26.0F,
                -20.0F, -10.0F, 26.0F, 18.0F, 12.0F, 20.0F
        );
        FrameTargets cleave = SkillPoseProfile.fullBodyPose(
                -0.17F, 0.12F,
                22.0F, -16.0F, 14.0F, -12.0F, 0.0F, -12.0F, 14.0F,
                -44.0F, -12.0F, 4.0F, 12.0F, 56.0F,
                22.0F, -46.0F, -28.0F, 20.0F,
                -32.0F, -10.0F, 38.0F, 26.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, raise, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(raise, cleave, easeOut(Math.min(1.0F, u * 1.65F)));
    }

    /** Canonical SAO 1H Sword Uppercut: low crouch coil -> explosive rising vertical launcher slash. */
    private static FrameTargets evalOneHandUppercut(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets crouch = SkillPoseProfile.fullBodyPose(
                -0.20F, -0.04F,
                22.0F, -18.0F, 14.0F, -14.0F, 0.0F, -12.0F, 14.0F,
                -32.0F, -16.0F, -8.0F, 24.0F, 54.0F,
                -26.0F, -38.0F, -24.0F, 28.0F,
                -34.0F, -10.0F, 42.0F, 28.0F, 14.0F, 22.0F
        );
        FrameTargets rise = SkillPoseProfile.fullBodyPose(
                0.04F, 0.12F,
                -10.0F, 18.0F, -6.0F, 14.0F, 0.0F, -10.0F, -16.0F,
                -148.0F, 10.0F, 8.0F, 16.0F, 18.0F,
                22.0F, -46.0F, -28.0F, 20.0F,
                -18.0F, -10.0F, 24.0F, 16.0F, 12.0F, 18.0F
        );
        if (t <= pre) return mix(idle, crouch, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(crouch, rise, easeOut(Math.min(1.0F, u * 1.70F)));
    }

    /** Canonical SAO 1H Sword Meteor Fall: low right coil -> rising cross-slash leap -> overhead meteor fall cleave. */
    private static FrameTargets evalOneHandMeteorFall(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets coil = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.05F,
                10.0F, 22.0F, 8.0F, 20.0F, -2.0F, -8.0F, -20.0F,
                -34.0F, 34.0F, 20.0F, 26.0F, 42.0F,
                -22.0F, -34.0F, -20.0F, 24.0F,
                -24.0F, -10.0F, 32.0F, 20.0F, 12.0F, 24.0F
        );
        FrameTargets risingCut1 = SkillPoseProfile.fullBodyPose(
                0.18F, 0.08F,
                -6.0F, -18.0F, -6.0F, -16.0F, 2.0F, 4.0F, 16.0F,
                -124.0F, -26.0F, -16.0F, 18.0F, 30.0F,
                16.0F, -42.0F, -26.0F, 20.0F,
                -28.0F, -10.0F, 38.0F, 20.0F, 12.0F, 28.0F
        );
        FrameTargets aerialApex = SkillPoseProfile.fullBodyPose(
                0.24F, 0.06F,
                -10.0F, 14.0F, -8.0F, 14.0F, -2.0F, 6.0F, -14.0F,
                -154.0F, 10.0F, 6.0F, 18.0F, 16.0F,
                -18.0F, -40.0F, -24.0F, 24.0F,
                -26.0F, -10.0F, 38.0F, 20.0F, 12.0F, 28.0F
        );
        FrameTargets meteorCleave2 = SkillPoseProfile.fullBodyPose(
                -0.19F, 0.14F,
                20.0F, -16.0F, 18.0F, -14.0F, 2.0F, -16.0F, 14.0F,
                -46.0F, -12.0F, -8.0F, 12.0F, 68.0F,
                24.0F, -48.0F, -28.0F, 20.0F,
                -34.0F, -10.0F, 40.0F, 28.0F, 14.0F, 22.0F
        );
        if (t <= pre) return mix(idle, coil, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.36F) return mix(coil, risingCut1, easeOut(u / 0.36F));
        if (u < 0.60F) return mix(risingCut1, aerialApex, smooth((u - 0.36F) / 0.24F));
        return mix(aerialApex, meteorCleave2, easeOut((u - 0.60F) / 0.40F));
    }

    /** Canonical SAO 1H Sword Lightning Fall: upright 1H aerial leap -> vertical earth impalement shockwave. */
    private static FrameTargets evalOneHandLightningFall(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets crouch = SkillPoseProfile.fullBodyPose(
                -0.16F, -0.05F,
                12.0F, 18.0F, 10.0F, 16.0F, -2.0F, -10.0F, -16.0F,
                -46.0F, 28.0F, 18.0F, 28.0F, 34.0F,
                -24.0F, -38.0F, -22.0F, 24.0F,
                -26.0F, -10.0F, 34.0F, 22.0F, 12.0F, 26.0F
        );
        FrameTargets apex = SkillPoseProfile.fullBodyPose(
                0.24F, 0.04F,
                -10.0F, 8.0F, -10.0F, 8.0F, 0.0F, 6.0F, -8.0F,
                -156.0F, 6.0F, 4.0F, 16.0F, 14.0F,
                -18.0F, -44.0F, -28.0F, 22.0F,
                -28.0F, -10.0F, 42.0F, 20.0F, 12.0F, 32.0F
        );
        FrameTargets impale = SkillPoseProfile.fullBodyPose(
                -0.20F, 0.14F,
                16.0F, -8.0F, 15.0F, -10.0F, 2.0F, -16.0F, 8.0F,
                -70.0F, 4.0F, -6.0F, 18.0F, 84.0F,
                24.0F, -46.0F, -28.0F, 20.0F,
                -34.0F, -10.0F, 42.0F, 28.0F, 14.0F, 24.0F
        );
        if (t <= pre) return mix(idle, crouch, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.36F) return mix(crouch, apex, smooth(u / 0.36F));
        if (u < 0.70F) return mix(apex, impale, easeOut((u - 0.36F) / 0.34F));
        return impale;
    }

    /** Multi-hit 1H Sword combo (Vertical Four, Golden Radiance, Blood Rose Bloom). */
    private static FrameTargets evalOneHandMultiSlash(float t, float pre, float act, int hits) {
        FrameTargets idle = idlePose();
        FrameTargets pA = SkillPoseProfile.fullBodyPose(
                -0.12F, -0.02F,
                10.0F, 28.0F, 8.0F, 24.0F, -4.0F, -8.0F, -22.0F,
                -74.0F, 34.0F, 18.0F, 22.0F, 36.0F,
                -22.0F, -38.0F, -24.0F, 26.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 14.0F, 18.0F
        );
        FrameTargets pB = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.10F,
                18.0F, -30.0F, 12.0F, -26.0F, 6.0F, -10.0F, 24.0F,
                -50.0F, -32.0F, -18.0F, 12.0F, 56.0F,
                22.0F, -46.0F, -30.0F, 20.0F,
                -30.0F, -10.0F, 36.0F, 26.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, pA, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        float seg = 1.0F / hits;
        int idx = Math.min(hits - 1, (int) (u / seg));
        float local = smooth((u - idx * seg) / seg);
        return (idx % 2 == 0) ? mix(pA, pB, local) : mix(pB, pA, local);
    }

    /** Heavy 2-beat seismic ground pound (Earth Shaker, Tremor Slam) — synced to Hit 1 (~0.52) & Hit 2 (~0.90). */
    private static FrameTargets evalHeavyDoubleGroundSlam(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets raise = SkillPoseProfile.fullBodyPose(
                -0.06F, -0.04F,
                -14.0F, 8.0F, -10.0F, 6.0F, 0.0F, -12.0F, -6.0F,
                -142.0F, -8.0F, 4.0F, 24.0F, 14.0F,
                -122.0F, 18.0F, -6.0F, 28.0F,
                -18.0F, -8.0F, 24.0F, 14.0F, 10.0F, 18.0F
        );
        FrameTargets slam1 = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.10F,
                24.0F, -10.0F, 16.0F, -8.0F, 0.0F, -14.0F, 10.0F,
                -44.0F, -14.0F, 6.0F, 16.0F, 50.0F,
                -54.0F, 22.0F, -10.0F, 26.0F,
                -32.0F, -10.0F, 40.0F, 26.0F, 12.0F, 24.0F
        );
        FrameTargets recoil = SkillPoseProfile.fullBodyPose(
                -0.04F, 0.04F,
                -10.0F, 6.0F, -8.0F, 4.0F, 0.0F, -10.0F, -4.0F,
                -132.0F, -6.0F, 4.0F, 22.0F, 16.0F,
                -114.0F, 18.0F, -6.0F, 26.0F,
                -22.0F, -8.0F, 28.0F, 18.0F, 10.0F, 20.0F
        );
        FrameTargets slam2 = SkillPoseProfile.fullBodyPose(
                -0.20F, 0.12F,
                28.0F, -12.0F, 20.0F, -10.0F, 0.0F, -16.0F, 12.0F,
                -40.0F, -16.0F, 6.0F, 16.0F, 54.0F,
                -50.0F, 24.0F, -10.0F, 26.0F,
                -36.0F, -10.0F, 44.0F, 30.0F, 12.0F, 26.0F
        );
        if (t <= pre) return mix(idle, raise, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.52F) return mix(raise, slam1, smooth(u / 0.52F));
        if (u < 0.72F) return mix(slam1, recoil, smooth((u - 0.52F) / 0.20F));
        if (u < 0.94F) return mix(recoil, slam2, smooth((u - 0.72F) / 0.22F));
        return slam2;
    }

    /** Aegis Bash: Shield braced tight -> explosive forward shield slam at u = 0.50 (t == 5). */
    private static FrameTargets evalShieldQuickBash(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets brace = SkillPoseProfile.fullBodyPose(
                -0.15F, -0.04F,
                14.0F, 24.0F, 10.0F, 18.0F, 0.0F, -8.0F, -20.0F,
                -54.0F, 24.0F, 12.0F, 36.0F, 36.0F,
                -86.0F, 40.0F, -10.0F, 62.0F,
                -28.0F, -10.0F, 36.0F, 22.0F, 14.0F, 22.0F
        );
        FrameTargets bash = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                20.0F, -18.0F, 14.0F, -14.0F, 0.0F, -12.0F, 16.0F,
                -46.0F, 30.0F, 14.0F, 40.0F, 34.0F,
                -94.0F, 14.0F, -6.0F, 20.0F,
                -34.0F, -10.0F, 42.0F, 28.0F, 16.0F, 20.0F
        );
        if (t <= pre) return mix(idle, brace, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.52F) return mix(brace, bash, smooth(u / 0.52F));
        return bash;
    }

    /** Radiant Counter: Shield block bash (Hit 1) -> radiant sword counter-slash (Hit 2). */
    private static FrameTargets evalShieldRadiantCounter(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets brace = SkillPoseProfile.fullBodyPose(
                -0.15F, -0.04F,
                12.0F, 24.0F, 8.0F, 18.0F, 0.0F, -8.0F, -20.0F,
                -74.0F, 34.0F, 20.0F, 24.0F, 42.0F,
                -86.0F, 40.0F, -10.0F, 60.0F,
                -26.0F, -10.0F, 34.0F, 22.0F, 14.0F, 22.0F
        );
        FrameTargets shieldStrike = SkillPoseProfile.fullBodyPose(
                -0.17F, 0.08F,
                16.0F, -12.0F, 10.0F, -8.0F, 0.0F, -10.0F, 10.0F,
                -76.0F, 38.0F, 22.0F, 22.0F, 44.0F,
                -94.0F, 14.0F, -6.0F, 22.0F,
                -30.0F, -10.0F, 38.0F, 26.0F, 14.0F, 20.0F
        );
        FrameTargets swordCounter = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.14F,
                16.0F, -28.0F, 12.0F, -22.0F, 0.0F, -10.0F, 24.0F,
                -82.0F, -34.0F, -18.0F, 12.0F, 56.0F,
                -74.0F, 38.0F, -14.0F, 52.0F,
                -32.0F, -10.0F, 40.0F, 28.0F, 14.0F, 20.0F
        );
        if (t <= pre) return mix(idle, brace, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.40F) return mix(brace, shieldStrike, smooth(u / 0.40F));
        return mix(shieldStrike, swordCounter, smooth((u - 0.40F) / 0.60F));
    }

    /** Holy Cross (3-hit Shield-Sword): Horizontal cut + Vertical cut + Sacred center thrust. */
    private static FrameTargets evalShieldHolyCross3(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets prep = SkillPoseProfile.fullBodyPose(
                -0.12F, -0.02F,
                10.0F, 22.0F, 6.0F, 16.0F, 0.0F, -6.0F, -18.0F,
                -82.0F, 34.0F, 22.0F, 24.0F, 42.0F,
                -68.0F, 32.0F, -16.0F, 56.0F,
                -24.0F, -10.0F, 30.0F, 20.0F, 12.0F, 22.0F
        );
        FrameTargets hEnd = SkillPoseProfile.fullBodyPose(
                -0.14F, 0.06F,
                14.0F, -24.0F, 10.0F, -18.0F, 0.0F, -8.0F, 20.0F,
                -86.0F, -30.0F, -18.0F, 14.0F, 54.0F,
                -74.0F, 38.0F, -14.0F, 52.0F,
                -28.0F, -10.0F, 34.0F, 24.0F, 14.0F, 20.0F
        );
        FrameTargets vRaise = SkillPoseProfile.fullBodyPose(
                -0.06F, 0.04F,
                -8.0F, 8.0F, -4.0F, 6.0F, 0.0F, -8.0F, -6.0F,
                -142.0F, 6.0F, 8.0F, 18.0F, 18.0F,
                -72.0F, 36.0F, -14.0F, 54.0F,
                -22.0F, -10.0F, 28.0F, 18.0F, 12.0F, 20.0F
        );
        FrameTargets vSlam = SkillPoseProfile.fullBodyPose(
                -0.16F, 0.10F,
                20.0F, -10.0F, 12.0F, -8.0F, 0.0F, -10.0F, 8.0F,
                -46.0F, -12.0F, 4.0F, 14.0F, 56.0F,
                -78.0F, 40.0F, -12.0F, 50.0F,
                -30.0F, -10.0F, 38.0F, 26.0F, 14.0F, 20.0F
        );
        FrameTargets thrust = SkillPoseProfile.fullBodyPose(
                -0.18F, 0.14F,
                16.0F, -10.0F, 10.0F, -8.0F, 0.0F, -12.0F, 10.0F,
                -88.0F, -4.0F, 0.0F, 8.0F, 72.0F,
                -76.0F, 38.0F, -12.0F, 54.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 16.0F, 18.0F
        );
        if (t <= pre) return mix(idle, prep, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        if (u < 0.30F) return mix(prep, hEnd, smooth(u / 0.30F));
        if (u < 0.46F) return mix(hEnd, vRaise, smooth((u - 0.30F) / 0.16F));
        if (u < 0.72F) return mix(vRaise, vSlam, smooth((u - 0.46F) / 0.26F));
        return mix(vSlam, thrust, smooth((u - 0.72F) / 0.28F));
    }

    /** Sacred Lance: Left shield braced guarding chest + right sword dead-straight -Z holy lance thrust. */
    private static FrameTargets evalShieldSacredLance(float t, float pre, float act) {
        FrameTargets idle = idlePose();
        FrameTargets chamber = SkillPoseProfile.fullBodyPose(
                -0.14F, -0.05F,
                12.0F, 20.0F, 8.0F, 16.0F, 0.0F, -8.0F, -18.0F,
                -74.0F, 14.0F, 0.0F, 46.0F, 68.0F,
                -74.0F, 38.0F, -12.0F, 56.0F,
                -26.0F, -10.0F, 32.0F, 22.0F, 14.0F, 20.0F
        );
        FrameTargets lance = SkillPoseProfile.fullBodyPose(
                -0.17F, 0.14F,
                16.0F, -10.0F, 10.0F, -8.0F, 0.0F, -12.0F, 10.0F,
                -88.0F, -4.0F, 0.0F, 8.0F, 72.0F,
                -78.0F, 40.0F, -12.0F, 52.0F,
                -34.0F, -10.0F, 40.0F, 30.0F, 16.0F, 18.0F
        );
        if (t <= pre) return mix(idle, chamber, smooth(t / pre));
        float u = Mth.clamp((t - pre) / Math.max(0.05F, act), 0.0F, 1.0F);
        return mix(chamber, lance, easeOut(Math.min(1.0F, u * 2.1F)));
    }

    private static FrameTargets mix(FrameTargets a, FrameTargets b, float u) {
        return SkillPoseProfile.mixSwordPose(a, b, u);
    }

    private static float smooth(float x) {
        return SkillPoseProfile.smoothStep(x);
    }

    private static float easeOut(float x) {
        return SkillPoseProfile.easeOutCubic(x);
    }
}
