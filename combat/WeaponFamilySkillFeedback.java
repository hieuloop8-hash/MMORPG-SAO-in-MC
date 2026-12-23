package com.saofulldive.client.combat;

import net.minecraft.world.entity.LivingEntity;
import com.saofulldive.client.renderer.effect.AfterimageRenderer;
import com.saofulldive.client.renderer.effect.SaoPolygonShardManager;
import com.saofulldive.client.renderer.effect.lodestone.SaoLodestoneFx;
import com.saofulldive.common.combat.skill.SkillGroundSurface;
import com.saofulldive.common.combat.skill.ExternalCompatBridge;
import com.saofulldive.common.combat.skill.SkillPhase;
import com.saofulldive.common.combat.skill.SwordSkillDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import team.lodestar.lodestone.handlers.ScreenshakeHandler;
import team.lodestar.lodestone.registry.common.particle.LodestoneParticleTypes;
import team.lodestar.lodestone.systems.easing.Easing;
import team.lodestar.lodestone.systems.particle.builder.WorldParticleBuilder;
import team.lodestar.lodestone.systems.particle.data.GenericParticleData;
import team.lodestar.lodestone.systems.particle.data.color.ColorParticleData;
import team.lodestar.lodestone.systems.particle.data.spin.SpinParticleData;
import team.lodestar.lodestone.systems.particle.render_types.LodestoneWorldParticleRenderType;
import team.lodestar.lodestone.systems.screenshake.ScreenshakeBuilder;

import java.awt.Color;
import java.util.Random;

/**
 * Gold-Standard Client Feedback (Lodestone Particles, Safe Optional Modpack Particles,
 * Polygon Shards, Synchronized Afterimage Mirages, Dynamic Screenshake & FOV)
 * for ALL 44 weapon-family skills.
 *
 * Strict Lore Rules:
 * - Zero dirt/smoke particles on light weapons (Rapier, Katana, Dagger).
 * - Zero purple cataclysm:shock_wave on non-purple skills (only shadow_step, jagged_edge, cursed_piercer, thousand_hornets).
 * - Heavy seismic dust_expansive + wom_ground_slam on Greatswords, Axes, Hammers, Holy Judgement.
 */
public final class WeaponFamilySkillFeedback {

    private static final Random RNG = new Random();

    private WeaponFamilySkillFeedback() {}

    public static boolean isHandled(String skillId) {
        return WeaponFamilyPoseProfiles.isHandled(skillId);
    }

    private static Vec3 horizontalForward(Vec3 raw) {
        if (raw == null) return new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 h = new Vec3(raw.x, 0.0D, raw.z);
        return h.lengthSqr() > 1.0E-4D ? h.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
    }

    private static final java.util.Map<String, int[]> CONTACT_FRAMES = java.util.Map.ofEntries(
            java.util.Map.entry("zekkuu", new int[]{24}),
            java.util.Map.entry("oblique", new int[]{18}),
            java.util.Map.entry("tsumujiguruma", new int[]{54}),
            java.util.Map.entry("hiougi", new int[]{27,39,54}),
            java.util.Map.entry("back_rush", new int[]{33}),
            java.util.Map.entry("cascade", new int[]{36}),
            java.util.Map.entry("rapier_parallel_sting", new int[]{18,30}),
            java.util.Map.entry("quadruple_pain", new int[]{18,27,36,45}),
            java.util.Map.entry("star_splash", new int[]{21,27,36,42,51,57,66,72})
    );

    private static boolean tickBladeContacts(LivingEntity player, ClientSwordSkillManager.ClientSkillState state,
                                             Level level, Vec3 forward, float elapsed) {
        int[] frames = CONTACT_FRAMES.get(state.definition.id());
        if (frames == null) return false;
        if (state.phase != SkillPhase.ACTIVE_MOTION) return true;
        for (int i = 0; i < frames.length; i++) {
            int bit = 1 << i;
            double age = 60.0D * elapsed - frames[i];
            if (age < -0.01D || (state.vfxBeatMask & bit) != 0) continue;
            state.vfxBeatMask |= bit;
            if (age > 5) continue;
            Vec3[] blade = EpicFightSkillPose.computeWorldBladeEndpoints(player,
                    net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = blade != null && blade.length >= 2 ? blade[1]
                    : player.position().add(forward.scale("back_rush".equals(state.definition.id()) ? -1.5D : 1.5D))
                            .add(0, 1.05D, 0);
            SaoLodestoneFx.spawnImpactBurst(level, tip, 0xFFFFFF, state.definition.colorRgb(),
                    i == frames.length - 1 ? 7 : 3, 0.075F);
        }
        return true;
    }

    static void tickFeedback(Minecraft mc, LivingEntity player,
                             ClientSwordSkillManager.ClientSkillState state, float elapsedSec) {
        if (mc.level == null || state == null || state.definition == null || state.phase == SkillPhase.IDLE) return;
        SwordSkillDefinition def = state.definition;
        String id = def.id();
        if (!isHandled(id)) return;

        Level level = mc.level;
        boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");
        Vec3 basePos = player.position();
        Vec3 fwd = state.hasLockedYaw
                ? horizontalForward(Vec3.directionFromRotation(0.0F, state.lockedYaw))
                : horizontalForward(state.direction);
        Vec3 chest = basePos.add(0.0D, 1.24D, 0.0D);
        int baseColor = state.colorRgb != 0 ? state.colorRgb : def.colorRgb();

        float preSec = def.preMotionTicks() * 0.05F;
        float actSec = def.activeMotionTicks() * 0.05F;
        // Each contact can emit once, even when two rendered frames share one game tick.
        if (tickBladeContacts(player, state, level, fwd, elapsedSec)) return;

        // 1. PRE-MOTION: crisp converging blade sparks anchored directly to live Tool_R blade when available
        if (state.phase == SkillPhase.PRE_MOTION) {
            Vec3 gatherPos = chest.add(fwd.scale(0.65D));
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
                gatherPos = liveBlade[0].lerp(liveBlade[1], 0.58D);
            }
            for (int i = 0; i < 3; i++) {
                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                double r = 0.85D + RNG.nextDouble() * 1.15D;
                Vec3 start = gatherPos.add(Math.cos(ang) * r, (RNG.nextDouble() - 0.35D) * 0.9D, Math.sin(ang) * r);
                SaoPolygonShardManager.spawnConvergingMote(start, gatherPos, i == 0 ? 0xFFFFFF : baseColor);
            }
            if ("serration_wave".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 4);
            } else if ("lightning_fall".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF,
                        RNG.nextBoolean() ? 0x60A5FA : 0xA855F7, 5);
            } else if ("meteor_fall".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF3C7, 0xF59E0B, 4);
            } else if ("falling_star".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF,
                        RNG.nextBoolean() ? 0xC084FC : 0xF472B6, 5);
            } else if ("oblique".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xE5F1FF, 4);
            } else if ("linear".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xE0FFFF, 4);
            } else if ("splash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xF472B6, 4);
            } else if ("triangular".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x00BFFF, 4);
            } else if ("crimson_splash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFB7185, 4);
            } else if ("mystic_cross".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xC084FC, 4);
            } else if ("neutron".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xE2E8F0, 5);
            } else if ("crucifixion".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF8DC, 0xFDE68A, 5);
            } else if ("cascade".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x70F6A2, 4);
            } else if ("glacial_flash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xE0F2FE, 0x38BDF8, 5);
            } else if ("guilty_skewer".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xECFDF5, 0x10B981, 5);
            } else if ("scarlet_cross".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF1F2, 0xDC143C, 5);
            } else if ("shooting_star".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xFFB6C1, 5);
            } else if ("star_splash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xE0FFFF, 0x7FFFD4, 5);
            } else if ("stardust_splash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFCE7F3, 0xF9A8D4, 5);
            } else if ("rapier_parallel_sting".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x00FA9A, 4);
            } else if ("flashing_penetrator".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 5);
            } else if ("quadruple_pain".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFF69B4, 4);
            } else if ("ukifune".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xEF4444, 4);
            } else if ("zekkuu".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xF0F8FF, 4);
            } else if ("tsumujiguruma".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFE4E6, 0xDC143C, 5);
            } else if ("kazekiri".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xEF4444, 4);
            } else if ("tsujikaze".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x7DD3FC, 4);
            } else if ("gengetsu".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFFFACD, 5);
            } else if ("sanzan".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xDC2626, 4);
            } else if ("kasumi".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF1F2, 0xF87171, 4);
            } else if ("tsukikage".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFACC15, 0xB91C1C, 5);
            } else if ("shinonome".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF08A, 0xFF7F50, 5);
            } else if ("zetsukuu".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFF3333, 5);
            } else if ("blast".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF7ED, 0xFF6B00, 5);
            } else if ("avalanche_smash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF08A, 0xFF4500, 6);
            } else if ("earth_cleave".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xF97316, 5);
            } else if ("iron_breaker".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xF8FAFC, 0x94A3B8, 5);
            } else if ("back_rush".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF7ED, 0xF97316, 5);
            } else if ("calamity_crusher".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF08A, 0xFF2400, 6);
            } else if ("demonic_roar".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xE0E7FF, 0x6366F1, 6);
            } else if ("dragon_roar".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0x00BFFF, 0xFF2400, 6);
            } else if ("full_swing".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xD97706, 5);
            } else if ("brutal_cleave".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEE2E2, 0xDC2626, 5);
            } else if ("mighty_blow".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xB45309, 5);
            } else if ("rift_cleaver".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEE2E2, 0xDC2626, 6);
            } else if ("whirlwind".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xECFDF5, 0x10B981, 5);
            } else if ("raging_storm".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xF59E0B, 6);
            } else if ("earth_shaker".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF7ED, 0xEA580C, 6);
            } else if ("skull_splitter".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF7ED, 0xFF4500, 6);
            } else if ("laughing_execution".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFECACA, 0x8B0000, 5);
            } else if ("grand_gorge_slam".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF3C7, 0xEA580C, 6);
            } else if ("anvil_strike".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xFF8C00, 6);
            } else if ("lisbeth_masterwork".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFF69B4, 0xFFD700, 6);
            } else if ("tremor_slam".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xD97706, 6);
            } else if ("meteor_crush".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xF59E0B, 6);
            } else if ("hurricane".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xFFD700, 6);
            } else if ("blood_rose_bloom".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF1F2, 0xFF1744, 5);
            } else if ("golden_radiance".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFDE7, 0xFFD700, 5);
            } else if ("holy_judgement".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xFFD700, 6);
            } else if ("immortal_hex_shield".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xFFD700, 5);
            } else if ("divine_cross".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFFD700, 5);
            } else if ("sacred_lance".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xEAB308, 5);
            } else if ("holy_cross".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFEF08A, 5);
            } else if ("radiant_counter".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0xFDE047, 5);
            } else if ("aegis_bash".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFBEB, 0xFACC15, 5);
            } else if ("swift_lunge".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 4);
            } else if ("parallel_sting".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xECFDF5, 0x10B981, 4);
            } else if ("lightning_pierce".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 5);
            } else if ("sonic_charge".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x00FF7F, 5);
            } else if ("spiral_pierce".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xF0FDF4, 0x32CD32, 5);
            } else if ("dragon_thrust".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xE0F2FE, 0x0EA5E9, 5);
            } else if ("thousand_hornets".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xF3E8FF, 0x9932CC, 5);
            } else if ("cursed_piercer".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xD9F99D, 0x7C3AED, 5);
            } else if ("flash_blow".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 4);
            } else if ("embrace".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF3C7, 0xF59E0B, 5);
            } else if ("rapid_bite".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xECFDF5, 0x00FA9A, 4);
            } else if ("viper_fang".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xECFDF5, 0x4ADE80, 4);
            } else if ("fadeless_edge".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x00FA9A, 4);
            } else if ("shadow_step".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xE9D5FF, 0x4B0082, 4);
            } else if ("crimson_fang".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF1F2, 0xF43F5E, 5);
            } else if ("armor_piercer".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF9C3, 0xFFD700, 5);
            } else if ("jagged_edge".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFAF5FF, 0x8A2BE2, 5);
            } else if ("arms_breaker".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEF3C7, 0xF59E0B, 5);
            } else if ("venom_bite".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xD9F99D, 0x22C55E, 5);
            } else if ("death_reap".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFAF5FF, 0xA855F7, 5);
            } else if ("grim_tornado".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xF5D0FE, 0xA855F7, 6);
            } else if ("reapers_guillotine".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFDF4FF, 0xC026D3, 6);
            } else if ("fell_crescent".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFF7ED, 0xFF6B00, 4);
            } else if ("treble_scythe".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xF5F3FF, 0x8B5CF6, 5);
            } else if ("reaver".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFEE2E2, 0xEF4444, 5);
            } else if ("horizontal".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 4);
            } else if ("vertical".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x60A5FA, 4);
            } else if ("uppercut".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x38BDF8, 4);
            } else if ("vertical_four".equals(id)) {
                SaoLodestoneFx.spawnPreMotionBladeGather(level, gatherPos, 0xFFFFFF, 0x3B82F6, 4);
            }
            return;
        }

        // Oblique emerald diagonal whip-slash polygon shatter during POST_MOTION (0.62s)
        if ("oblique".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickObliquePostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Linear ice-cyan straight lightning corridor polygon shatter during POST_MOTION (0.48s)
        if ("linear".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickLinearPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }
        // Splash rose-pink 3-thrust triad polygon shatter during POST_MOTION (0.62s)
        if ("splash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSplashPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Triangular electric-cyan equilateral triangle polygon shatter during POST_MOTION (0.98s)
        if ("triangular".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickTriangularPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Crimson Splash 5-point crimson-rose starburst polygon shatter during POST_MOTION (0.92s)
        if ("crimson_splash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickCrimsonSplashPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Mystic Cross 4-hit violet figure-8 X-cross polygon shatter during POST_MOTION (0.86s)
        if ("mystic_cross".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickMysticCrossPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Neutron 5-point silver-white starlight core cluster polygon shatter during POST_MOTION (1.14s)
        if ("neutron".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickNeutronPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Crucifixion 6-hit radiant golden Holy Cross polygon shatter during POST_MOTION (1.42s)
        if ("crucifixion".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickCrucifixionPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Cascade 6-hit descending magenta spiral polygon shatter during POST_MOTION (1.04s)
        if ("cascade".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickCascadePostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Glacial Flash 3-hit frost crystal polygon shatter during POST_MOTION (0.90s)
        if ("glacial_flash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickGlacialFlashPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Guilty Skewer 2-hit emerald-thorn & crimson Estoc polygon shatter during POST_MOTION (1.04s)
        if ("guilty_skewer".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickGuiltySkewerPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Scarlet Cross 5-hit crimson 8-ray seal & Heart Execution polygon shatter during POST_MOTION (1.26s)
        if ("scarlet_cross".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickScarletCrossPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Shooting Star supersonic rose-gold comet corridor polygon shatter during POST_MOTION (1.18s)
        if ("shooting_star".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickShootingStarPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Star Splash 8-point aquamarine constellation polygon shatter during POST_MOTION (1.46s)
        if ("star_splash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickStarSplashPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Stardust Splash 8-point sakura-pink stardust halo polygon shatter during POST_MOTION (1.28s)
        if ("stardust_splash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickStardustSplashPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Parallel Sting geometric beam shatter fires cleanly during POST_MOTION (~450ms after Hit 2)
        if ("rapier_parallel_sting".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickParallelStingPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Quadruple Pain geometric upright-square shatter fires during POST_MOTION (~530ms after Hit 4)
        if ("quadruple_pain".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickQuadruplePainPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Zekkuu Vacuum X-Cut polygon shatter after geometric hold during POST_MOTION (1.06s)
        if ("zekkuu".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickZekkuuPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Ukifune rising crimson crescent polygon shatter during POST_MOTION Zanshin hold (0.78s)
        if ("ukifune".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickUkifunePostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Kazekiri +10 deg crimson wind-draw crescent polygon shatter during POST_MOTION Zanshin (0.66s)
        if ("kazekiri".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickKazekiriPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Kasumi dual +/-13 deg rose mist crescent polygon shatter during POST_MOTION Zanshin (0.66s)
        if ("kasumi".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickKasumiPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Shinonome vertical sunrise crescent polygon shatter during POST_MOTION Zanshin (1.16s)
        if ("shinonome".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickShinonomePostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Sanzan vertical deep-crimson Karatake-wari crescent polygon shatter during POST_MOTION Zanshin (0.84s)
        if ("sanzan".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSanzanPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Tsukikage golden blood-moon execution crescent polygon shatter during POST_MOTION Zanshin (0.96s)
        if ("tsukikage".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickTsukikagePostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Tsujikaze sky-blue descending whirlwind draw crescent polygon shatter during POST_MOTION Zanshin (0.78s)
        if ("tsujikaze".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickTsujikazePostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Gengetsu pale-gold flanking crescent moon polygon shatter during POST_MOTION Zanshin (0.78s)
        if ("gengetsu".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickGengetsuPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Hiougi trailing scarlet-gold embers & upper Phoenix ring shatter during POST_MOTION Zanshin (1.22s)
        if ("hiougi".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickHiougiPostShatter(level, state, basePos, elapsedSec);
            return;
        }
        // Slashing Ray steep +68 deg sky-ice crescent shatter during POST_MOTION Zanshin (0.78s)
        if ("slashing_ray".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSlashingRayPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Fell Crescent +56 deg fiery-orange overhead crescent shatter during POST_MOTION Zanshin (0.72s)
        if ("fell_crescent".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickFellCrescentPostShatter(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Treble Scythe 3-spin amethyst-violet ring shatter during POST_MOTION Zanshin (1.12s)
        if ("treble_scythe".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickTrebleScythePostShatter(state, basePos, elapsedSec);
            return;
        }
        // Reaver +26 deg heavy crimson diagonal cleave shatter during POST_MOTION Zanshin (0.98s)
        if ("reaver".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickReaverPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Flash Blow straight cyan kinetic shockwave shard dissolve during POST_MOTION recovery (0.56s)
        if ("flash_blow".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickFlashBlowPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Embracer molten amber Nukite chest-pierce corridor shard dissolve during POST_MOTION withdrawal (0.72s)
        if ("embrace".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickEmbracerPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Tsumujiguruma trailing centrifugal crimson embers fading during POST_MOTION Zanshin brake
        if ("tsumujiguruma".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            if (elapsedSec <= 1.28F && state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnCentrifugalCrimsonWheelSparks(level, basePos.add(0.0D, 1.08D, 0.0D), 3.4D, elapsedSec * 14.0F, 5);
            }
            return;
        }
        // Zetsukuu scabbard-snap (Noto) simultaneous 4-plane cage detonation right at POST_MOTION onset (0.90s)
        if ("zetsukuu".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            if (elapsedSec >= 0.90F && (state.vfxBeatMask & 16) == 0) {
                state.vfxBeatMask |= 16;
                Vec3 detPt = basePos.add(0.0D, 1.44D, 0.0D).add(fwd.scale(2.55D));
                double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
                Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                double[] rolls = {5.0D, 27.0D, -24.0D, 84.0D};
                for (int p = 0; p < 4; p++) {
                    double rad = Math.toRadians(rolls[p]);
                    Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
                    for (int s = 0; s < 5; s++) {
                        double offset = Mth.lerp(s / 4.0D, -1.05D, 1.05D);
                        Vec3 sp = detPt.add(axis.scale(offset));
                        SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 2 == 0) ? 0xFFFFFF : 0xFF3333, 0.66F);
                    }
                }
                SaoLodestoneFx.spawnActivationStarFlare(level, detPt, 0xFFFFFF, 0xFF3333);
                SaoLodestoneFx.spawnImpactBurst(level, detPt, 0xFFFFFF, 0xFF3333, 22, 0.30F);
                SaoLodestoneFx.triggerTieredScreenshake(detPt, 2, 0.56F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(detPt, 0.54F, 225L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.26F, 0.24F, 175L);
            }
            return;
        }
        // Flashing Penetrator supersonic Mach vapor dispersion + 22-shard polygon dissolve during early POST_MOTION braking slide
        if ("flashing_penetrator".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            Vec3 bladeAnchor = basePos.add(0.0D, 1.08D, 0.0D).add(fwd.scale(1.05D));
            if (elapsedSec <= 0.96F && state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnCometSonicStreak(level, bladeAnchor, fwd, 0xFFFFFF, 0x38BDF8, 3);
            }
            if (elapsedSec >= 0.82F && (state.vfxBeatMask & 4) == 0) {
                state.vfxBeatMask |= 4;
                for (int i = 0; i < 22; i++) {
                    double along = -1.60D + (i / 21.0D) * 3.40D;
                    double lat = ((i % 5) - 2) * 0.16D;
                    double vy = ((i % 3) - 1) * 0.14D;
                    Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                    right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                    Vec3 sp = bladeAnchor.add(fwd.scale(along)).add(right.scale(lat)).add(0.0D, vy, 0.0D);
                    SaoPolygonShardManager.spawnRibbonShatter(sp, (i % 3 == 0) ? 0xFFFFFF : 0x38BDF8, 0.95F);
                }
            }
            return;
        }
        // Canon 2H Sword Blast molten-amber wake embers & corridor shard dissolve during POST_MOTION braking stance (0.86s)
        if ("blast".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            if (elapsedSec <= 0.92F && state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnCometSonicStreak(level, basePos.add(0.0D, 1.13D, 0.0D).add(fwd.scale(1.15D)), fwd, 0xFFF7ED, 0xFF6B00, 3);
            }
            tickBlastPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 2H Sword Avalanche volcanic vertical cleave & crater rim shard dissolve during POST_MOTION (1.36s)
        if ("avalanche_smash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickAvalanchePostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 2H Sword Earth Cleave molten-orange vertical rift & forward lava trench shard dissolve during POST_MOTION (1.04s)
        if ("earth_cleave".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickEarthCleavePostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 2H Sword Iron Breaker tempered steel-silver & forge-gold X-cleave shard dissolve during POST_MOTION (0.98s)
        if ("iron_breaker".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickIronBreakerPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 2H Sword Back Rush blaze-orange blindside crescent shard dissolve during POST_MOTION (0.92s)
        if ("back_rush".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickBackRushPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 2H Sword Calamity Crusher crimson Jodan rift & crater rim shard dissolve during POST_MOTION (1.40s)
        if ("calamity_crusher".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickCalamityCrusherPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 2H Sword Demonic Zanbatou Wave abyssal indigo wave-arc & crater rim shard dissolve during POST_MOTION (1.22s)
        if ("demonic_roar".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickDemonicRoarPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Tyrant Dragon Sword Dragon Roar crimson-azure +18° sweep & corridor shard dissolve during POST_MOTION (1.22s)
        if ("dragon_roar".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickDragonRoarPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Full Swing bronze-amber horizontal haymaker shard dissolve during POST_MOTION (0.88s)
        if ("full_swing".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickFullSwingPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Brutal Cleave crimson +53° diagonal chop & crater shard dissolve during POST_MOTION (1.04s)
        if ("brutal_cleave".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickBrutalCleavePostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Mighty Blow bronze-copper +84° vault slam & crater shard dissolve during POST_MOTION (1.04s)
        if ("mighty_blow".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickMightyBlowPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Rift Cleaver crimson +76° guillotine & 7.5m rift shard dissolve during POST_MOTION (1.20s)
        if ("rift_cleaver".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickRiftCleaverPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Whirlwind emerald 720-deg twin-tier spiral shard dissolve during POST_MOTION (1.06s)
        if ("whirlwind".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickWhirlwindPostShatter(state, basePos, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Raging Storm molten-amber 1080-deg 3-tier spiral shard dissolve during POST_MOTION (1.14s)
        if ("raging_storm".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickRagingStormPostShatter(state, basePos, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Earth Shaker volcanic +83° double-quake & crater shard dissolve during POST_MOTION (1.18s)
        if ("earth_shaker".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickEarthShakerPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Cleaver Axe Skull Splitter fiery +88° sky-vault & 6m fissure shard dissolve during POST_MOTION (1.36s)
        if ("skull_splitter".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSkullSplitterPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon PoH Mate Chopper Laughing Execution blood-crimson +28° rising butcher cleave shatter during POST_MOTION (0.86s)
        if ("laughing_execution".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickLaughingExecutionPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Agil Ground Gorge Exclusive Grand Gorge Fissure +68° titan canyon cleave shatter during POST_MOTION (1.30s)
        if ("grand_gorge_slam".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickGrandGorgePostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO Hammer Anvil Strike molten-amber +87° forge-hammer & crater shatter during POST_MOTION (1.22s)
        if ("anvil_strike".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickAnvilStrikePostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon Lisbeth Exclusive Hammer Anvil Strike: Masterwork gold & crystallite-rose +75° forge shatter during POST_MOTION (1.22s)
        if ("lisbeth_masterwork".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickLisbethMasterworkPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO War Mace Tremor Slam bronze-amber 2-beat counter-quake shatter during POST_MOTION (1.04s)
        if ("tremor_slam".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickTremorSlamPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO War Mace Meteor Crush solar-amber +110° meteor crater shatter during POST_MOTION (1.14s)
        if ("meteor_crush".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickMeteorCrushPostShatter(player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO Hammer Hurricane solar-gold 1080-deg 3-tier spiral shatter during POST_MOTION (1.28s)
        if ("hurricane".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickHurricanePostShatter(state, basePos, elapsedSec);
            return;
        }
        // Canon SAO Alicization Red Rose Sword Blood Rose Bloom 4-petal crimson/frost shatter during POST_MOTION (1.26s)
        if ("blood_rose_bloom".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickBloodRoseBloomPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO Alicization Fragrant Olive Sword Golden Radiance osmanthus shatter during POST_MOTION (1.36s)
        if ("golden_radiance".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickGoldenRadiancePostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO Aincrad SHIELD_SWORD Ultimate Holy Judgement sanctuary shatter during POST_MOTION (1.48s)
        if ("holy_judgement".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickHolyJudgementPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO Aincrad Liberator Immortal Hex Shield honeycomb dome shatter during POST_MOTION (1.34s)
        if ("immortal_hex_shield".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickImmortalHexShieldPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon SAO Aincrad Liberator Exclusive Divine Cross + shatter during POST_MOTION (1.12s)
        if ("divine_cross".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickDivineCrossPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("sacred_lance".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSacredLancePostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("holy_cross".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickHolyCrossPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("radiant_counter".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickRadiantCounterPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("aegis_bash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickAegisBashPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("swift_lunge".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSwiftLungePostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("parallel_sting".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSpearParallelStingPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("lightning_pierce".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickLightningPiercePostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("sonic_charge".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSonicChargePostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("spiral_pierce".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSpiralPiercePostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("dragon_thrust".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickDragonThrustPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("thousand_hornets".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickThousandHornetsPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        if ("cursed_piercer".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickCursedPiercerPostShatter(state, basePos, fwd, elapsedSec);
            return;
        }
        // All 9 Dagger & 3 Mito Scythe skills dedicated POST polygon shatter
        if (("rapid_bite".equals(id) || "viper_fang".equals(id) || "fadeless_edge".equals(id)
                || "shadow_step".equals(id) || "crimson_fang".equals(id) || "armor_piercer".equals(id)
                || "jagged_edge".equals(id) || "arms_breaker".equals(id) || "venom_bite".equals(id))
                && state.phase == SkillPhase.POST_MOTION) {
            tickDaggerFamilyPostShatter(id, state, basePos, fwd, elapsedSec);
            return;
        }
        if (("death_reap".equals(id) || "grim_tornado".equals(id) || "reapers_guillotine".equals(id))
                && state.phase == SkillPhase.POST_MOTION) {
            tickScytheFamilyPostShatter(id, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 1H Sword Horizontal cyan crescent shatter into 12 SAO polygon shards after ~300ms persistence
        if ("horizontal".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickHorizontalPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 1H Sword Vertical azure 12h->6h crescent shatter into 12 SAO polygon shards after ~300ms persistence
        if ("vertical".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickVerticalPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 1H Sword Uppercut sky-blue 6h->12h rising crescent shatter into 12 SAO polygon shards
        if ("uppercut".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickUppercutPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 1H Sword Sonic Slash electric-cyan 2h->8h crescent shatter into 14 SAO polygon shards
        if ("sonic_slash".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSonicSlashPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 1H Sword Spinning Shield circular cyan rotor shatter into 16 SAO polygon shards
        if ("spinning_shield".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickSpinningShieldPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }
        // Canon 1H Sword Vertical Four 4-beat azure crescent shatter into 18 SAO polygon shards
        if ("vertical_four".equals(id) && state.phase == SkillPhase.POST_MOTION) {
            tickVerticalFourPostShatter(level, state, basePos, fwd, elapsedSec);
            return;
        }

        if (state.phase != SkillPhase.ACTIVE_MOTION) return;

        // Bespoke 3-layer Lodestone + SAO polygon feedback for Serration Wave (1H ground strike + ultrasonic sawtooth wave)
        if ("serration_wave".equals(id)) {
            tickSerrationWaveFeedback(level, player, state, basePos, fwd, elapsedSec, baseColor);
            return;
        }
        // Bespoke 3-layer Lodestone comet starlight feedback for Falling Star (violet-pink TWINKLE comet tail)
        if ("falling_star".equals(id)) {
            tickFallingStarFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone emerald fencing sparkle feedback for Oblique (sidestep + #34D399 needle sparkles)
        if ("oblique".equals(id)) {
            tickObliqueFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone blinding-speed straight lunge feedback for Linear (#FFFFFF / #E0FFFF)
        if ("linear".equals(id)) {
            tickLinearFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone rose-pink 3-thrust radiating burst feedback for Splash (#FFFFFF / #F472B6)
        if ("splash".equals(id)) {
            tickSplashFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone cyan equilateral triangle feedback for Triangular (#FFFFFF / #00BFFF)
        if ("triangular".equals(id)) {
            tickTriangularFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 5-point crimson starburst feedback for Crimson Splash (#FFFFFF / #FB7185 / #E11D48)
        if ("crimson_splash".equals(id)) {
            tickCrimsonSplashFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 4-hit violet figure-8 X-cross feedback for Mystic Cross (#FFFFFF / #E879F9 / #C084FC)
        if ("mystic_cross".equals(id)) {
            tickMysticCrossFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 5-hit silver-white starlight core feedback for Neutron (#FFFFFF / #E2E8F0 / #CBD5E1)
        if ("neutron".equals(id)) {
            tickNeutronFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 6-hit radiant golden Holy Cross feedback for Crucifixion (#FFF8DC / #FDE68A)
        if ("crucifixion".equals(id)) {
            tickCrucifixionFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 6-hit descending magenta spiral feedback for Cascade (#FFFFFF / #E879F9 / #C026D3)
        if ("cascade".equals(id)) {
            tickCascadeFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 3-hit ice-crystal lunge feedback for Glacial Flash (#FFFFFF / #E0F2FE / #38BDF8)
        if ("glacial_flash".equals(id)) {
            tickGlacialFlashFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 2-hit Estoc emerald-thorn & crimson judgment feedback for Guilty Skewer (#10B981 / #DC143C)
        if ("guilty_skewer".equals(id)) {
            tickGuiltySkewerFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 5-hit crimson 8-ray seal & Heart Execution feedback for Scarlet Cross (#DC143C / #EF4444 / #FB7185)
        if ("scarlet_cross".equals(id)) {
            tickScarletCrossFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone supersonic rose-gold comet lunge feedback for Shooting Star (#FFFBEB / #FFB6C1)
        if ("shooting_star".equals(id)) {
            tickShootingStarFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 8-hit Asuna aquamarine constellation feedback for Star Splash (#FFFFFF / #7FFFD4)
        if ("star_splash".equals(id)) {
            tickStarSplashFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 8-hit sakura stardust halo feedback for Stardust Splash (#FFFFFF / #FCE7F3 / #F9A8D4)
        if ("stardust_splash".equals(id)) {
            tickStardustSplashFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone twin-beam feedback for Rapier Parallel Sting (#00FA9A twin thrusts -> 450ms dust dissolve)
        if ("rapier_parallel_sting".equals(id)) {
            tickParallelStingFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone comet shockwave feedback for Flashing Penetrator (3 white afterimages + Tier 3 shake + comet streaks)
        if ("flashing_penetrator".equals(id)) {
            tickFlashingPenetratorFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 4-corner square pin feedback for Quadruple Pain (#FF69B4 upright square -> SPARKLE shatter)
        if ("quadruple_pain".equals(id)) {
            tickQuadruplePainFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone rising crimson wave launcher feedback for Katana Ukifune (#EF4444 updraft vortex + Tier 2 shake)
        if ("ukifune".equals(id)) {
            tickUkifuneFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone + Air Distortion post-process feedback for Katana Zekkuu (#F0F8FF silver X vacuum cut)
        if ("zekkuu".equals(id)) {
            tickZekkuuFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone centrifugal crimson fire-wheel feedback for Katana Tsumujiguruma (#DC143C 720-deg crowd-clearer)
        if ("tsumujiguruma".equals(id)) {
            tickTsumujigurumaFeedback(level, player, state, basePos, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for Katana starter Tsujikaze (#7DD3FC descending Iai whirlwind draw)
        if ("tsujikaze".equals(id)) {
            tickTsujikazeFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for Katana Gengetsu (#FFFACD/#FACC15 flanking crescent moon)
        if ("gengetsu".equals(id)) {
            tickGengetsuFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for Karakurenai ultimate Hiougi (#FF4500/#FFD700 3-ring ascending Phoenix whirlwind)
        if ("hiougi".equals(id)) {
            tickHiougiFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for Curved Sword Slashing Ray (#BAE6FD/#E0F2FE steep overhead ray cleave)
        if ("slashing_ray".equals(id)) {
            tickSlashingRayFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for 1H Curved Sword Treble Scythe (#8B5CF6/#C084FC 3-spin scythe vortex)
        if ("treble_scythe".equals(id)) {
            tickTrebleScytheFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for 1H Curved Sword Reaver (#EF4444/#FEE2E2 heavy +26 deg diagonal lunge cleave)
        if ("reaver".equals(id)) {
            tickReaverFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for the 6 Katana Iaijutsu techniques (Kazekiri, Sanzan, Kasumi, Tsukikage, Shinonome, Zetsukuu)
        if ("kazekiri".equals(id) || "sanzan".equals(id) || "kasumi".equals(id)
                || "tsukikage".equals(id) || "shinonome".equals(id) || "zetsukuu".equals(id)) {
            tickKatanaSixPackFeedback(level, player, state, id, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone + Air Distortion kinetic shockwave feedback for Canon 2H Sword Blast (#FF6B00)
        if ("blast".equals(id)) {
            tickBlastFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("avalanche_smash".equals(id)) {
            tickAvalancheFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("earth_cleave".equals(id)) {
            tickEarthCleaveFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("iron_breaker".equals(id)) {
            tickIronBreakerFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("back_rush".equals(id)) {
            tickBackRushFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("calamity_crusher".equals(id)) {
            tickCalamityCrusherFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("demonic_roar".equals(id)) {
            tickDemonicRoarFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("dragon_roar".equals(id)) {
            tickDragonRoarFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("full_swing".equals(id)) {
            tickFullSwingFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("brutal_cleave".equals(id)) {
            tickBrutalCleaveFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("mighty_blow".equals(id)) {
            tickMightyBlowFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("rift_cleaver".equals(id)) {
            tickRiftCleaverFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("whirlwind".equals(id)) {
            tickWhirlwindFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("raging_storm".equals(id)) {
            tickRagingStormFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("earth_shaker".equals(id)) {
            tickEarthShakerFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("skull_splitter".equals(id)) {
            tickSkullSplitterFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("laughing_execution".equals(id)) {
            tickLaughingExecutionFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("grand_gorge_slam".equals(id)) {
            tickGrandGorgeFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("anvil_strike".equals(id)) {
            tickAnvilStrikeFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("lisbeth_masterwork".equals(id)) {
            tickLisbethMasterworkFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("tremor_slam".equals(id)) {
            tickTremorSlamFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("meteor_crush".equals(id)) {
            tickMeteorCrushFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("hurricane".equals(id)) {
            tickHurricaneFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("blood_rose_bloom".equals(id)) {
            tickBloodRoseBloomFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        if ("golden_radiance".equals(id)) {
            tickGoldenRadianceFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("holy_judgement".equals(id)) {
            tickHolyJudgementFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("immortal_hex_shield".equals(id)) {
            tickImmortalHexShieldFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("divine_cross".equals(id)) {
            tickDivineCrossFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("sacred_lance".equals(id)) {
            tickSacredLanceFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("holy_cross".equals(id)) {
            tickHolyCrossFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("radiant_counter".equals(id)) {
            tickRadiantCounterFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("aegis_bash".equals(id)) {
            tickAegisBashFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("swift_lunge".equals(id)) {
            tickSwiftLungeFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("parallel_sting".equals(id)) {
            tickSpearParallelStingFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("lightning_pierce".equals(id)) {
            tickLightningPierceFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("sonic_charge".equals(id)) {
            tickSonicChargeFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("spiral_pierce".equals(id)) {
            tickSpiralPierceFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("dragon_thrust".equals(id)) {
            tickDragonThrustFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("thousand_hornets".equals(id)) {
            tickThousandHornetsFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        if ("cursed_piercer".equals(id)) {
            tickCursedPiercerFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone straight shockwave-punch feedback for Martial Arts Flash Blow (#38BDF8 + 2 white air rings)
        if ("flash_blow".equals(id)) {
            tickFlashBlowFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone chest-piercing hand-spear feedback for Martial Arts Embracer (#F59E0B + exit shock sparks)
        if ("embrace".equals(id)) {
            tickEmbracerFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone mint-emerald Reverse-X + 1 green Afterimage feedback for Dagger Rapid Bite (#00FA9A)
        if ("rapid_bite".equals(id)) {
            tickRapidBiteFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone feedback for the remaining 8 Dagger skills (ZERO legacy er_animations / zero stray bursts!)
        if ("viper_fang".equals(id) || "fadeless_edge".equals(id) || "shadow_step".equals(id)
                || "crimson_fang".equals(id) || "armor_piercer".equals(id) || "jagged_edge".equals(id)
                || "arms_breaker".equals(id) || "venom_bite".equals(id)) {
            tickDaggerFamilyFeedback(id, level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone Mito Phantom Scythe feedback for ALL 3 Scythe skills (death_reap, grim_tornado, reapers_guillotine)
        if ("death_reap".equals(id) || "grim_tornado".equals(id) || "reapers_guillotine".equals(id)) {
            tickScytheFamilyFeedback(id, level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone fiery overhead crescent lunge feedback for Curved Sword Fell Crescent (#FF6B00, 4m/0.4s)
        if ("fell_crescent".equals(id)) {
            tickFellCrescentFeedback(level, player, state, lodestoneLoaded, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone razor-level cyan slash feedback for 1H Sword Horizontal (#38BDF8)
        if ("horizontal".equals(id)) {
            tickHorizontalFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 12h->6h vertical cleave + ground-contact sparks feedback for 1H Sword Vertical (#60A5FA)
        if ("vertical".equals(id)) {
            tickVerticalFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 6h->12h rising launcher feedback for 1H Sword Uppercut (#38BDF8)
        if ("uppercut".equals(id)) {
            tickUppercutFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone supersonic pass-through + wave-release feedback for 1H Sword Sonic Slash (#22D3EE)
        if ("sonic_slash".equals(id)) {
            tickSonicSlashFeedback(level, player, state, basePos, chest, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone circular blade-rotor feedback for 1H Sword Spinning Shield (#00D8FF)
        if ("spinning_shield".equals(id)) {
            tickSpinningShieldFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }
        // Bespoke 3-layer Lodestone 4-beat vertical piston feedback for 1H Sword Vertical Four (#3B82F6)
        if ("vertical_four".equals(id)) {
            tickVerticalFourFeedback(level, player, state, basePos, fwd, elapsedSec);
            return;
        }

        // 2. ACTIVE-MOTION: Synchronized Mirages for high-speed & spinning skills
        if (shouldSpawnMirage(id) && state.phaseTick % 2 == 1) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, baseColor, 3, 0.42D, 0.46F, 280L);
        }

        // Continuous light-ribbon sparks along live Tool_R blade & swing tangent vector
        Vec3 strikePos = chest.add(fwd.scale(getStrikeReach(id)));
        Vec3 sparkOrigin = strikePos;
        Vec3 sparkDir = fwd;
        if (com.saofulldive.common.combat.skill.SaoSwordSkillAnimations.isPhaseSyncedSkill(id)) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
                sparkOrigin = liveBlade[0].lerp(liveBlade[1], 0.78D);
                Vec3[] prevBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 0.40F);
                if (prevBlade != null && prevBlade.length >= 2) {
                    Vec3 swingVec = liveBlade[1].subtract(prevBlade[1]);
                    if (swingVec.lengthSqr() > 0.01D) {
                        sparkDir = swingVec.normalize();
                    }
                }
            }
        }
        spawnLodestoneSparks(level, lodestoneLoaded, sparkOrigin, sparkDir, baseColor, isHeavyWeapon(id) ? 8 : 5,
                isHeavyWeapon(id) ? 0.24F : 0.16F, isThrustSkill(id) || sparkDir != fwd);

        if (usesServerGroundImpact(id)) return;

        // Timed cast accents and terrain dust. Entity contact shards come from SwordSkillImpactS2CPacket.
        boolean groundSlam = isGroundSlamSkill(id);
        float impactSec = groundSlam ? getGroundImpactSeconds(id) : (preSec + actSec * 0.82F);
        float midSec = preSec + actSec * 0.48F;

        if ((!groundSlam || "calamity_crusher".equals(id) || "earth_shaker".equals(id) || "tremor_slam".equals(id))
                && elapsedSec >= (groundSlam ? getFirstSubHitSeconds(id) : midSec)
                && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            fireCastBeat(level, lodestoneLoaded, id, basePos, strikePos, fwd, baseColor, false);
        }

        if (elapsedSec >= impactSec && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            fireCastBeat(level, lodestoneLoaded, id, basePos, strikePos, fwd, baseColor, true);
        }
    }

    private static float getFirstSubHitSeconds(String id) {
        return switch (id) {
            case "calamity_crusher", "earth_shaker" -> 0.70F;
            case "tremor_slam" -> 0.60F;
            default -> 0.50F;
        };
    }

    public static float getGroundImpactSeconds(String id) {
        return switch (id) {
            case "calamity_crusher" -> 1.05F;
            case "skull_splitter", "holy_judgement" -> 0.95F;
            case "earth_shaker", "anvil_strike", "lisbeth_masterwork" -> 0.90F;
            case "avalanche_smash", "grand_gorge_slam" -> 0.85F;
            case "meteor_crush", "rift_cleaver", "tremor_slam" -> 0.80F;
            case "lightning_fall", "mighty_blow", "earth_cleave" -> 0.70F;
            case "brutal_cleave" -> 0.65F;
            case "reapers_guillotine" -> 0.55F;
            default -> 0.75F;
        };
    }

    public static boolean usesServerGroundImpact(String id) {
        return "holy_judgement".equals(id) || "grand_gorge_slam".equals(id);
    }

    public static boolean isGroundSlamSkill(String id) {
        return switch (id) {
            case "avalanche_smash", "calamity_crusher", "skull_splitter",
                 "anvil_strike", "lisbeth_masterwork", "grand_gorge_slam",
                 "rift_cleaver", "brutal_cleave", "holy_judgement", "reapers_guillotine",
                 "earth_shaker", "mighty_blow", "earth_cleave", "meteor_crush", "tremor_slam",
                 "lightning_fall" -> true;
            default -> false;
        };
    }

    private static void fireCastBeat(Level level, boolean lodestoneLoaded, String id,
                                         Vec3 basePos, Vec3 strikePos, Vec3 fwd, int color, boolean isFinisher) {
        Vec3 groundCandidate = basePos.add(fwd.scale(2.55D)).add(0.0D, 0.16D, 0.0D);
        Vec3 groundImpact = isGroundSlamSkill(id) ? SkillGroundSurface.sample(level, groundCandidate) : groundCandidate;
        switch (id) {
            case "lightning_fall" -> {
                if (!isFinisher) return;
                Vec3 impaledCandidate = basePos.add(fwd.scale(0.85D)).add(0.0D, 0.12D, 0.0D);
                Vec3 elecSurface = SkillGroundSurface.sample(level, impaledCandidate);
                Vec3 origin = elecSurface != null ? elecSurface : impaledCandidate;
                for (int k = 0; k < 6; k++) {
                    double ang = (Math.PI * 2.0D * k) / 6.0D;
                    double dx = Math.cos(ang);
                    double dz = Math.sin(ang);
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_lightning",
                            origin.x + dx * 1.45D, origin.y + 0.25D, origin.z + dz * 1.45D, dx * 0.22D, 0.16D, dz * 0.22D);
                }
                SaoLodestoneFx.spawnRadialLightningSparks(level, origin, 3.60D, 0x60A5FA, 0xA855F7, 28);
                SaoLodestoneFx.spawnActivationStarFlare(level, origin.add(0.0D, 0.34D, 0.0D), 0xFFFFFF, 0xA855F7);
                SaoPolygonShardManager.spawnImpactBurst(origin.add(0.0D, 0.24D, 0.0D), 0x60A5FA, 0.85F, 14);
                SaoLodestoneFx.triggerTieredScreenshake(origin, 2, 0.68F);
            }
            case "dragon_roar" -> {
                // Handled exclusively by tickDragonRoarFeedback (stripped legacy external arc_lightning/arc_fire/dust_expansive & 1.05F shake)
            }
            case "meteor_fall" -> {
                if (isFinisher) {
                    Vec3 impactCandidate = basePos.add(fwd.scale(1.55D)).add(0.0D, 0.14D, 0.0D);
                    Vec3 surf = SkillGroundSurface.sample(level, impactCandidate);
                    Vec3 origin = surf != null ? surf : impactCandidate;
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_fire",
                            origin.x, origin.y + 0.25D, origin.z, fwd.x * 0.20D, 0.14D, fwd.z * 0.20D);
                    SaoLodestoneFx.spawnMeteorImpactEmbers(level, origin, 2.35D, 0xF59E0B, 0xEF4444, 24);
                    SaoLodestoneFx.spawnActivationStarFlare(level, origin.add(0.0D, 0.34D, 0.0D), 0xFEF3C7, 0xEF4444);
                    SaoPolygonShardManager.spawnImpactBurst(origin.add(0.0D, 0.22D, 0.0D), 0xF97316, 0.82F, 14);
                    SaoLodestoneFx.triggerTieredScreenshake(origin, 2, 0.64F);
                } else {
                    SaoLodestoneFx.spawnImpactBurst(level, strikePos, 0xFEF3C7, 0xF59E0B, 10, 0.20F);
                    SaoLodestoneFx.triggerTieredScreenshake(strikePos, 1, 0.26F);
                }
            }
            case "grim_tornado", "tsumujiguruma" -> {
                Vec3 vortexCenter = basePos.add(0.0D, 0.95D, 0.0D);
                spawnLodestoneBurst(level, lodestoneLoaded, vortexCenter, 0xFFFFFF, color, 20, 0.24F);
                addLodestoneShake(lodestoneLoaded, vortexCenter, 8, "tsumujiguruma".equals(id) ? 0.34F : 0.68F);
            }
            case "reapers_guillotine" -> {
                if (!isFinisher || groundImpact == null) return;
                spawnRadialGroundDust(level, groundImpact, 8, 2.1D, null, null);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact, 0xF0FDFA, 0x00FFCC, 24, 0.26F);
                addLodestoneShake(lodestoneLoaded, groundImpact, 10, 0.90F);
            }
            // Purple and cursed attack trails
            case "shadow_step", "jagged_edge" -> {
                spawnLodestoneSparks(level, lodestoneLoaded, strikePos, fwd, color, 9, 0.22F, true);
            }
            case "treble_scythe" -> {
                Vec3 spinCenter = basePos.add(0.0D, 1.32D, 0.0D);
                spawnLodestoneBurst(level, lodestoneLoaded, spinCenter, 0xF5F3FF, 0x8B5CF6, isFinisher ? 22 : 14, 0.23F);
                if (isFinisher) addLodestoneShake(lodestoneLoaded, spinCenter, 7, 0.58F);
            }
            case "spinning_shield" -> {
                Vec3 shieldCenter = basePos.add(0.0D, 1.28D, 0.0D).add(fwd.scale(1.08D));
                spawnLodestoneBurst(level, lodestoneLoaded, shieldCenter, 0xFFFFFF, 0x00D8FF, isFinisher ? 20 : 12, 0.20F);
                if (isFinisher) addLodestoneShake(lodestoneLoaded, shieldCenter, 5, 0.42F);
            }
            case "sonic_slash" -> {
                Vec3 waveCenter = basePos.add(fwd.scale(1.35D)).add(0.0D, 0.65D, 0.0D);
                spawnLodestoneBurst(level, lodestoneLoaded, waveCenter, 0xFFFFFF, color, isFinisher ? 22 : 14, 0.23F);
                if (isFinisher) addLodestoneShake(lodestoneLoaded, waveCenter, 6, 0.55F);
            }
            case "crimson_fang" -> {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_blood",
                        strikePos.x, strikePos.y, strikePos.z, fwd.x * 0.22D, 0.14D, fwd.z * 0.22D);
                spawnLodestoneSparks(level, lodestoneLoaded, strikePos, fwd, color, isFinisher ? 11 : 7, 0.24F, true);
            }
            case "arms_breaker" -> {
                spawnLodestoneSparks(level, lodestoneLoaded, strikePos, fwd, color, 10, 0.24F, true);
            }
            case "venom_bite", "viper_fang" -> {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_poison",
                        strikePos.x, strikePos.y, strikePos.z, fwd.x * 0.18D, 0.10D, fwd.z * 0.18D);
                spawnLodestoneSparks(level, lodestoneLoaded, strikePos, fwd, 0x16A34A, 9, 0.22F, true);
            }
            // ================= CLEAN LUMINOUS / RAZOR SKILLS (ZERO DIRT/SMOKE) =================
            default -> {
                if ("hiougi".equals(id)) {
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_fire",
                            strikePos.x, strikePos.y, strikePos.z, fwd.x * 0.25D, 0.15D, fwd.z * 0.25D);
                } else if ("zetsukuu".equals(id)) {
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_blood",
                            strikePos.x, strikePos.y, strikePos.z, fwd.x * 0.20D, 0.12D, fwd.z * 0.20D);
                }
                spawnLodestoneSparks(level, lodestoneLoaded, strikePos, fwd, color, isFinisher ? 10 : 6, 0.22F, true);
            }
        }
    }

    private static void tickSerrationWaveFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec,
            int color
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 waveCenter = basePos.add(fwd.scale(1.05D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        Vec3 hilt = (liveBlade != null && liveBlade.length >= 2)
                ? liveBlade[0]
                : basePos.add(right.scale(0.16D)).add(fwd.scale(0.82D)).add(0.0D, 0.68D, 0.0D);
        Vec3 tip = (liveBlade != null && liveBlade.length >= 2)
                ? liveBlade[1]
                : waveCenter.add(fwd.scale(0.45D)).add(0.0D, 0.12D, 0.0D);

        // Phase-2 ignition star flare on high-chambered blade (t = 0.20s)
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, hilt.lerp(tip, 0.65D), 0xFFFFFF, color);
        }

        // Ground contact beat at f=22 / t=4 (~0.37s): crisp Tier-2 ultrasonic tremor + luminous cyan burst + SAO shards
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 strikePt = waveCenter.add(0.0D, 0.12D, 0.0D);
            SaoLodestoneFx.triggerTieredScreenshake(strikePt, 2, 0.58F);
            SaoLodestoneFx.spawnImpactBurst(level, strikePt, 0xFFFFFF, color, 18, 0.22F);
            SaoPolygonShardManager.spawnImpactBurst(strikePt.add(0.0D, 0.14D, 0.0D), color, 0.72F, 12);
        }

        // Ultrasonic resonance window (0.35s..0.70s): standing-wave blade sparks + tangential sawtooth perimeter sparks
        if (elapsedSec >= 0.35F && elapsedSec <= 0.72F) {
            SaoLodestoneFx.spawnBladeResonanceSparks(level, hilt, tip, 0xFFFFFF, 0x00E5FF, 5);
            float uWave = Mth.clamp((elapsedSec - 0.35F) / 1.03F, 0.0F, 1.0F);
            float expand = 1.0F - (float) Math.pow(1.0F - Math.min(1.0F, uWave * 1.26F), 3.0D);
            double curRadius = 0.62D + 4.22D * expand;
            SaoLodestoneFx.spawnSawtoothPerimeterSparks(
                    level, waveCenter, right, fwd, curRadius, 28,
                    Math.sin(elapsedSec * 68.0D) * 0.045D, 0xFFFFFF, color, 8);
        }

        // Outer crest polygonal shatter accent at ~0.64s as sawtooth ring reaches full 4.8m span
        if (elapsedSec >= 0.64F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            for (int i = 0; i < 6; i++) {
                double ang = (Math.PI * 2.0D * i) / 6.0D;
                Vec3 rimPt = waveCenter.add(right.scale(Math.cos(ang) * 4.25D))
                        .add(fwd.scale(Math.sin(ang) * 4.25D))
                        .add(0.0D, 0.22D, 0.0D);
                SaoPolygonShardManager.spawnImpactBurst(rimPt, i % 2 == 0 ? 0xFFFFFF : color, 0.55F, 4);
            }
        }
    }

    private static void tickFallingStarFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (state.phaseTick % 2 == 1) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xC084FC, 3, 0.42D, 0.48F, 300L);
        }
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        Vec3 bladeAnchor = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                ? liveBlade[0].lerp(liveBlade[1], 0.78D)
                : chest.add(fwd.scale(0.95D));
        Vec3 backDir = fwd.scale(-1.0D);

        // Activation starlight ignition flash at start of Active Motion (0.20s)
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeAnchor, 0xFFFFFF, 0xF472B6);
        }

        // Long glittering violet-pink TWINKLE comet tail streaming behind dash & live blade
        SaoLodestoneFx.spawnCometTwinkleTrail(level, bladeAnchor, backDir, 0xFFFFFF, 0xF472B6, 0xC084FC, 6);
        SaoLodestoneFx.spawnCometTwinkleTrail(level, chest.add(backDir.scale(0.35D)), backDir, 0xFFFFFF, 0xF9A8D4, 0xA855F7, 4);

        // Comet strike burst synced with exact hit tick t=5 (~0.44s)
        if (elapsedSec >= 0.43F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 impactPt = basePos.add(fwd.scale(2.85D)).add(0.0D, 0.68D, 0.0D);
            SaoLodestoneFx.spawnImpactBurst(level, impactPt, 0xFFFFFF, 0xF472B6, 18, 0.24F);
            SaoLodestoneFx.spawnActivationStarFlare(level, impactPt, 0xFFFFFF, 0xC084FC);
            SaoPolygonShardManager.spawnImpactBurst(impactPt, 0xC084FC, 0.80F, 14);
            SaoLodestoneFx.triggerTieredScreenshake(impactPt, 2, 0.56F);
        }
    }

    private static void tickObliqueFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (state.phaseTick % 2 == 1) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x34D399, 2, 0.38D, 0.44F, 240L);
        }
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        Vec3 bladeAnchor = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                ? liveBlade[0].lerp(liveBlade[1], 0.80D)
                : chest.add(fwd.scale(1.05D));
        Vec3 bladeDir = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                ? liveBlade[1].subtract(liveBlade[0]).normalize()
                : fwd;

        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeAnchor, 0xFFFFFF, 0x34D399);
        }

        // Fine emerald SPARKLE_PARTICLE stream trailing along the oblique rapier blade
        SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, bladeAnchor, bladeDir, 0xFFFFFF, 0x34D399, 6);

        if (elapsedSec >= 0.28F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 impactPt = basePos.add(fwd.scale(2.55D)).add(0.0D, 1.22D, 0.0D);
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, impactPt, bladeDir, 0xFFFFFF, 0x6EE7B7, 14);
            SaoPolygonShardManager.spawnImpactBurst(impactPt, 0x34D399, 0.60F, 10);
            SaoLodestoneFx.triggerTieredScreenshake(impactPt, 1, 0.26F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(impactPt, 0.38F, 180L);
        }
    }

    private static void tickObliquePostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.62F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 up = new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 right = fwd.cross(up);
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            double tiltRad = Math.toRadians(27.0D);
            Vec3 axis = right.scale(Math.cos(tiltRad) * handSign).add(up.scale(Math.sin(tiltRad))).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(0.34D));
            for (int i = 0; i < 7; i++) {
                double ang = Math.toRadians(Mth.lerp((float) i / 6.0F, 58.0F, -42.0F));
                Vec3 pt = pivot.add(fwd.scale(Math.cos(ang) * 2.24D)).add(axis.scale(Math.sin(ang) * 2.24D));
                int col = (i % 3 == 0) ? 0xFFFFFF : (i % 2 == 0 ? 0x34D399 : 0x6EE7B7);
                SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.42F, 2);
            }
        }
    }

    private static void tickParallelStingFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;

        // Hit 1 (t=3, 0.30s): Inner-upper parallel sting ignition synced to Tool_R (-0.10, +0.78, +1.14)
        if (elapsedSec >= 0.25F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 p1 = basePos.add(0.0D, 1.14D, 0.0D).add(right.scale(-0.10D * handSign)).add(fwd.scale(2.55D));
            SaoLodestoneFx.spawnActivationStarFlare(level, p1, 0xFFFFFF, 0x00FA9A);
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, p1, fwd, 0xFFFFFF, 0x00FA9A, 10);
            SaoLodestoneFx.triggerTieredScreenshake(p1, 1, 0.22F);
        }
        // Hit 2 (t=7, 0.50s): Outer-lower parallel sting ignition synced to Tool_R (+0.26, +0.96, +1.05)
        if (elapsedSec >= 0.45F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 p2 = basePos.add(0.0D, 1.05D, 0.0D).add(right.scale(0.26D * handSign)).add(fwd.scale(2.95D));
            SaoLodestoneFx.spawnActivationStarFlare(level, p2, 0xFFFFFF, 0x00FA9A);
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, p2, fwd, 0xFFFFFF, 0x00FA9A, 12);
            SaoLodestoneFx.triggerTieredScreenshake(p2, 1, 0.28F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(p2, 0.42F, 200L);
        }
        if (elapsedSec >= 0.25F && elapsedSec <= 0.58F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.25D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0x00FA9A, 4);
        }
    }

    private static void tickParallelStingPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.84F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            double[] rOff = {-0.10D, 0.26D};
            double[] yOff = {1.14D, 1.05D};
            double[] fOff = {0.78D, 0.96D};
            for (int lane = 0; lane < 2; lane++) {
                for (int s = 0; s < 9; s++) {
                    double d = fOff[lane] + 0.35D + s * 0.44D;
                    Vec3 pt = basePos.add(0.0D, yOff[lane], 0.0D).add(right.scale(rOff[lane] * handSign)).add(fwd.scale(d));
                    SaoPolygonShardManager.spawnRibbonShatter(pt, s % 3 == 0 ? 0xFFFFFF : 0x00FA9A, 0.58F);
                }
                Vec3 mid = basePos.add(0.0D, yOff[lane], 0.0D).add(right.scale(rOff[lane] * handSign)).add(fwd.scale(2.55D));
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, mid, fwd, 0xFFFFFF, 0x00FA9A, 8);
            }
        }
    }

    private static void tickLinearFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // 2 crisp pure-white / ice-cyan speed-blur Afterimage silhouettes across the 5t flash lunge
        if (state.phaseTick == 1 || state.phaseTick == 3) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, state.phaseTick == 1 ? 0xFFFFFF : 0xE0FFFF, 2, 1.15D, 0.52F, 320L);
        }
        Vec3 bladeOrigin = basePos.add(0.0D, 1.08D, 0.0D);
        // Launch Flash Ignition (0.14s): star flare + AirDistortion + Tier-1/2 screenshake + 12 shards
        if (elapsedSec >= 0.14F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 launchPt = bladeOrigin.add(fwd.scale(1.05D));
            SaoLodestoneFx.spawnActivationStarFlare(level, launchPt, 0xFFFFFF, 0xE0FFFF);
            SaoLodestoneFx.spawnCometSonicStreak(level, launchPt, fwd, 0xFFFFFF, 0xE0FFFF, 10);
            SaoPolygonShardManager.spawnImpactBurst(launchPt, 0xFFFFFF, 0.56F, 6);
            SaoPolygonShardManager.spawnImpactBurst(launchPt, 0xE0FFFF, 0.52F, 6);
            SaoLodestoneFx.triggerTieredScreenshake(launchPt, 1, 0.34F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(launchPt, 0.44F, 180L);
        }
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                ? liveBlade[1]
                : bladeOrigin.add(fwd.scale(1.55D));
        SaoLodestoneFx.spawnCometSonicStreak(level, tip, fwd, 0xFFFFFF, 0xE0FFFF, 4);
    }

    private static void tickLinearPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 bladeOrigin = basePos.add(0.0D, 1.08D, 0.0D).add(fwd.scale(1.05D));
            for (int i = 0; i < 16; i++) {
                double along = (i / 15.0D) * 4.40D;
                Vec3 sp = bladeOrigin.add(fwd.scale(along));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (i % 3 == 0) ? 0xFFFFFF : 0xE0FFFF, 0.72F);
            }
        }
    }

    private static void tickSplashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        double[] vX = {-0.24D, 0.43D, 0.02D};
        double[] vY = {1.60D, 1.45D, 0.79D};
        float[] beatTimes = {0.18F, 0.33F, 0.48F};
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(3.55D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, 0xF472B6);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0xF472B6, i == 2 ? 14 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, 1, i == 2 ? 0.36F : 0.18F);
                if (i == 2) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xF472B6, 0.56F, 12);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.40F, 180L);
                }
            }
        }
        if (elapsedSec >= 0.18F && elapsedSec <= 0.56F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.15D, 0.0D).add(fwd.scale(1.40D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xF472B6, 3);
        }
    }

    private static void tickSplashPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.62F && (state.vfxBeatMask & (1 << 3)) == 0) {
            state.vfxBeatMask |= (1 << 3);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] vX = {-0.24D, 0.43D, 0.02D};
            double[] vY = {1.60D, 1.45D, 0.79D};
            for (int i = 0; i < 3; i++) {
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(3.55D));
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0xF472B6, 6);
                for (int s = 0; s < 6; s++) {
                    Vec3 jitter = pt.add(fwd.scale(-s * 0.36D));
                    SaoPolygonShardManager.spawnRibbonShatter(jitter, (s % 3 == 0) ? 0xFFFFFF : 0xF472B6, 0.66F);
                }
            }
        }
    }

    private static void tickTriangularFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Matched 1:1 with Blender-calibrated SaoWeaponFamilyVfxRenderer triangle vertices at fwd=3.35m
        Vec3[] verts = {
                basePos.add(0.0D, 0.72D, 0.0D).add(right.scale(-0.54D * handSign)).add(fwd.scale(3.35D)),
                basePos.add(0.0D, 0.72D, 0.0D).add(right.scale(0.70D * handSign)).add(fwd.scale(3.35D)),
                basePos.add(0.0D, 1.92D, 0.0D).add(right.scale(0.08D * handSign)).add(fwd.scale(3.35D))
        };
        float[] beatTimes = {0.26F, 0.45F, 0.66F};
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 pt = verts[i];
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, 0x00BFFF);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0x00BFFF, i == 2 ? 16 : 9);
                SaoLodestoneFx.triggerTieredScreenshake(pt, i == 2 ? 2 : 1, i == 2 ? 0.44F : 0.20F);
                if (i == 2) {
                    Vec3 triCenter = basePos.add(0.0D, 1.16D, 0.0D).add(right.scale(0.08D * handSign)).add(fwd.scale(3.35D));
                    SaoPolygonShardManager.spawnImpactBurst(triCenter, 0x00BFFF, 0.60F, 14);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(triCenter, 0.46F, 200L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.26F, 0.24F, 160L);
                }
            }
        }
        if (elapsedSec >= 0.24F && elapsedSec <= 0.78F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.16D, 0.0D).add(fwd.scale(1.40D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0x00BFFF, 3);
        }
    }

    private static void tickTriangularPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.98F && (state.vfxBeatMask & (1 << 3)) == 0) {
            state.vfxBeatMask |= (1 << 3);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3[] verts = {
                    basePos.add(0.0D, 0.72D, 0.0D).add(right.scale(-0.54D * handSign)).add(fwd.scale(3.35D)),
                    basePos.add(0.0D, 0.72D, 0.0D).add(right.scale(0.70D * handSign)).add(fwd.scale(3.35D)),
                    basePos.add(0.0D, 1.92D, 0.0D).add(right.scale(0.08D * handSign)).add(fwd.scale(3.35D))
            };
            for (int e = 0; e < 3; e++) {
                Vec3 a = verts[e];
                Vec3 b = verts[(e + 1) % 3];
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, a, fwd, 0xFFFFFF, 0x00BFFF, 7);
                for (int s = 0; s < 6; s++) {
                    Vec3 pt = a.lerp(b, s / 6.0D);
                    SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 3 == 0) ? 0xFFFFFF : 0x00BFFF, 0.66F);
                }
            }
        }
    }

    private static void tickCrimsonSplashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        double[] vX = {-0.37D, 0.53D, 0.56D, -0.34D, -0.04D};
        double[] vY = {1.30D, 1.65D, 0.59D, 1.71D, 1.06D};
        float[] beatTimes = {0.23F, 0.38F, 0.48F, 0.63F, 0.73F};
        for (int i = 0; i < 5; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 4);
                int col = fin ? 0xE11D48 : 0xFB7185;
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(3.65D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, col, fin ? 16 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.44F : 0.18F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xE11D48, 0.62F, 14);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.48F, 200L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.24F, 0.24F, 165L);
                }
            }
        }
        if (elapsedSec >= 0.22F && elapsedSec <= 0.82F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.12D, 0.0D).add(fwd.scale(1.45D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xFB7185, 3);
        }
    }

    private static void tickCrimsonSplashPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.92F && (state.vfxBeatMask & (1 << 5)) == 0) {
            state.vfxBeatMask |= (1 << 5);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] vX = {-0.37D, 0.53D, 0.56D, -0.34D, -0.04D};
            double[] vY = {1.30D, 1.65D, 0.59D, 1.71D, 1.06D};
            for (int i = 0; i < 5; i++) {
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(3.65D));
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0xFB7185, 5);
                for (int s = 0; s < 4; s++) {
                    Vec3 sp = pt.add(fwd.scale(-s * 0.40D));
                    int col = (s == 0) ? 0xFFFFFF : ((i == 4) ? 0xE11D48 : 0xFB7185);
                    SaoPolygonShardManager.spawnRibbonShatter(sp, col, 0.68F);
                }
            }
        }
    }

    private static void tickMysticCrossFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        float[] beatTimes = {0.23F, 0.38F, 0.53F, 0.68F};
        for (int i = 0; i < 4; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 3);
                int col = (i % 2 == 0) ? 0xE879F9 : 0xC084FC;
                double sideX = ((i % 2 == 0) ? -0.22D : 0.22D) * handSign;
                Vec3 pt = basePos.add(0.0D, 1.24D, 0.0D).add(right.scale(sideX)).add(fwd.scale(2.25D + i * 0.08D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, col, fin ? 16 : 9);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.42F : 0.18F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xC084FC, 0.60F, 14);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.44F, 190L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.22F, 0.22F, 160L);
                }
            }
        }
        if (elapsedSec >= 0.18F && elapsedSec <= 0.76F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(1.45D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xC084FC, 3);
        }
    }

    private static void tickMysticCrossPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.86F && (state.vfxBeatMask & (1 << 4)) == 0) {
            state.vfxBeatMask |= (1 << 4);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 pivot = basePos.add(0.0D, 1.26D, 0.0D).add(fwd.scale(0.36D));
            double[] rolls = {28.0D, -28.0D};
            for (int arm = 0; arm < 2; arm++) {
                double rad = Math.toRadians(rolls[arm]);
                Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
                for (int s = 0; s < 9; s++) {
                    double theta = Math.toRadians(Mth.lerp(s / 8.0D, 56.0D, -48.0D));
                    Vec3 pt = pivot.add(fwd.scale(Math.cos(theta) * 2.40D)).add(axis.scale(Math.sin(theta) * 2.40D));
                    int col = (s % 3 == 0) ? 0xFFFFFF : ((arm == 0) ? 0xE879F9 : 0xC084FC);
                    SaoPolygonShardManager.spawnRibbonShatter(pt, col, 0.66F);
                }
            }
        }
    }

    private static void tickNeutronFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Matched 1:1 with Blender-measured rapier_neutron.json 5-point Neutron Core cluster at fwd=4.15m
        double[] vX = {0.07D, 0.37D, 0.34D, -0.19D, -0.07D};
        double[] vY = {1.55D, 1.18D, 0.74D, 1.24D, 1.06D};
        float[] beatTimes = {0.28F, 0.43F, 0.58F, 0.73F, 0.88F};
        if (state.phaseTick == 13) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE2E8F0, 2, 0.80D, 0.46F, 300L);
        }
        for (int i = 0; i < 5; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 4);
                int col = fin ? 0xE2E8F0 : 0xCBD5E1;
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(fin ? 4.35D : 4.15D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, col, fin ? 18 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.48F : 0.19F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xE2E8F0, 0.64F, 16);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.50F, 210L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.22F, 0.24F, 175L);
                }
            }
        }
        if (elapsedSec >= 0.28F && elapsedSec <= 0.96F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.08D, 0.0D).add(fwd.scale(1.55D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xE2E8F0, 3);
        }
    }

    private static void tickNeutronPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.14F && (state.vfxBeatMask & (1 << 5)) == 0) {
            state.vfxBeatMask |= (1 << 5);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] vX = {0.07D, 0.37D, 0.34D, -0.19D, -0.07D};
            double[] vY = {1.55D, 1.18D, 0.74D, 1.24D, 1.06D};
            for (int i = 0; i < 5; i++) {
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(4.15D));
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0xE2E8F0, 5);
                int count = (i == 4) ? 6 : 4;
                for (int s = 0; s < count; s++) {
                    Vec3 sp = pt.add(fwd.scale(-s * 0.42D));
                    int col = (s % 2 == 0) ? 0xFFFFFF : 0xCBD5E1;
                    SaoPolygonShardManager.spawnRibbonShatter(sp, col, 0.68F);
                }
            }
        }
    }

    private static void tickCrucifixionFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Matched 1:1 with Blender-calibrated rapier_crucifixion.json upright golden Holy Cross at fwd=3.30m
        Vec3 spineBase = basePos.add(right.scale(0.12D * handSign)).add(fwd.scale(3.30D));
        Vec3[] pts = {
                spineBase.add(0.0D, 2.08D, 0.0D),
                spineBase.add(0.0D, 1.24D, 0.0D),
                spineBase.add(0.0D, 0.56D, 0.0D),
                spineBase.add(0.0D, 1.48D, 0.0D).add(right.scale(-0.62D * handSign)),
                spineBase.add(0.0D, 1.48D, 0.0D),
                spineBase.add(0.0D, 1.48D, 0.0D).add(right.scale(0.50D * handSign))
        };
        float[] beatTimes = {0.31F, 0.46F, 0.61F, 0.76F, 0.88F, 1.06F};
        for (int i = 0; i < 6; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 5);
                int col = i < 3 ? 0xFFF8DC : 0xFDE68A;
                Vec3 pt = pts[i];
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, col, fin ? 18 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.50F : 0.18F);
                if (fin) {
                    Vec3 crossCenter = spineBase.add(0.0D, 1.40D, 0.0D);
                    SaoPolygonShardManager.spawnImpactBurst(crossCenter, 0xFDE68A, 0.68F, 16);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(crossCenter, 0.52F, 210L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.22F, 0.24F, 175L);
                }
            }
        }
        if (elapsedSec >= 0.30F && elapsedSec <= 1.15F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(1.50D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xFDE68A, 3);
        }
    }

    private static void tickCrucifixionPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.42F && (state.vfxBeatMask & (1 << 6)) == 0) {
            state.vfxBeatMask |= (1 << 6);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 spineBase = basePos.add(right.scale(0.12D * handSign)).add(fwd.scale(3.30D));
            Vec3 top = spineBase.add(0.0D, 2.08D, 0.0D);
            Vec3 bot = spineBase.add(0.0D, 0.56D, 0.0D);
            Vec3 crossBar = spineBase.add(0.0D, 1.48D, 0.0D);
            Vec3 left = crossBar.add(right.scale(-0.62D * handSign));
            Vec3 rightPt = crossBar.add(right.scale(0.50D * handSign));
            for (int s = 0; s < 14; s++) {
                Vec3 pt = top.lerp(bot, s / 13.0D);
                SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 3 == 0) ? 0xFFFFFF : 0xFFF8DC, 0.68F);
            }
            for (int s = 0; s < 10; s++) {
                Vec3 pt = left.lerp(rightPt, s / 9.0D);
                SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 2 == 0) ? 0xFFFFFF : 0xFDE68A, 0.68F);
            }
        }
    }

    private static void tickCascadeFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Matched 1:1 with Blender-measured rapier_cascade.json 6-point descending waterfall spiral at fwd=4.10m
        double[] vX = {0.45D, -0.25D, 0.46D, -0.29D, 0.41D, -0.06D};
        double[] vY = {1.82D, 1.65D, 1.13D, 1.02D, 0.62D, 1.06D};
        float[] beatTimes = {0.23F, 0.33F, 0.48F, 0.58F, 0.73F, 0.83F};
        if (state.phaseTick == 13) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE879F9, 2, 0.75D, 0.44F, 280L);
        }
        for (int i = 0; i < 6; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 5);
                int col = fin ? 0xC026D3 : 0xE879F9;
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(fin ? 4.30D : 4.10D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, col, fin ? 18 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.46F : 0.18F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xE879F9, 0.64F, 16);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.48F, 200L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.24F, 0.24F, 170L);
                }
            }
        }
        if (elapsedSec >= 0.22F && elapsedSec <= 0.90F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.12D, 0.0D).add(fwd.scale(1.50D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xE879F9, 3);
        }
    }

    private static void tickCascadePostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.04F && (state.vfxBeatMask & (1 << 6)) == 0) {
            state.vfxBeatMask |= (1 << 6);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] vX = {0.45D, -0.25D, 0.46D, -0.29D, 0.41D, -0.06D};
            double[] vY = {1.82D, 1.65D, 1.13D, 1.02D, 0.62D, 1.06D};
            for (int i = 0; i < 6; i++) {
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(4.10D));
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0x70F6A2, 4);
                for (int s = 0; s < 4; s++) {
                    Vec3 sp = pt.add(fwd.scale(-s * 0.40D));
                    int col = (s == 0) ? 0xFFFFFF : ((i == 5) ? 0xC026D3 : 0xE879F9);
                    SaoPolygonShardManager.spawnRibbonShatter(sp, col, 0.66F);
                }
            }
        }
    }

    private static void tickGlacialFlashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Matched 1:1 with Blender-measured rapier_glacial_flash.json 3 frost crystal thrust focal points
        double[] vX = {0.41D, -0.28D, -0.08D};
        double[] vY = {1.61D, 1.36D, 1.06D};
        float[] beatTimes = {0.28F, 0.43F, 0.63F};
        if (state.phaseTick == 9) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x38BDF8, 2, 0.70D, 0.46F, 280L);
        }
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 2);
                int col = fin ? 0x38BDF8 : 0xE0F2FE;
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(fin ? 4.45D : 4.25D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0x38BDF8, fin ? 18 : 9);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.46F : 0.20F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0x38BDF8, 0.64F, 16);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.46F, 200L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.22F, 0.24F, 165L);
                }
            }
        }
        if (elapsedSec >= 0.26F && elapsedSec <= 0.74F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.12D, 0.0D).add(fwd.scale(1.50D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xE0F2FE, 0x38BDF8, 4);
        }
    }

    private static void tickGlacialFlashPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.90F && (state.vfxBeatMask & (1 << 3)) == 0) {
            state.vfxBeatMask |= (1 << 3);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] vX = {0.41D, -0.28D, -0.08D};
            double[] vY = {1.61D, 1.36D, 1.06D};
            for (int i = 0; i < 3; i++) {
                Vec3 pt = basePos.add(0.0D, vY[i], 0.0D).add(right.scale(vX[i] * handSign)).add(fwd.scale(4.25D));
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0x38BDF8, 6);
                for (int s = 0; s < 6; s++) {
                    Vec3 sp = pt.add(fwd.scale(-s * 0.45D));
                    int col = (s % 2 == 0) ? 0xE0F2FE : 0x38BDF8;
                    SaoPolygonShardManager.spawnRibbonShatter(sp, col, 0.68F);
                }
            }
        }
    }

    private static void tickGuiltySkewerFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        if (state.phaseTick == 3) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x10B981, 2, 0.65D, 0.44F, 280L);
        } else if (state.phaseTick == 8) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC143C, 2, 0.65D, 0.48F, 300L);
        }
        // Hit 1 (0.35s) Emerald Thorn Skewer & Hit 2 (0.61s) Crimson Judgment Skewer matched to rapier_guilty_skewer.json
        double[] rOff = {0.23D, -0.04D};
        double[] yOff = {1.18D, 1.05D};
        double[] reach = {3.85D, 4.40D};
        float[] beatTimes = {0.35F, 0.61F};
        for (int i = 0; i < 2; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 1);
                int col = fin ? 0xDC143C : 0x10B981;
                int core = fin ? 0xFFF1F2 : 0xECFDF5;
                Vec3 pt = basePos.add(0.0D, yOff[i], 0.0D).add(right.scale(rOff[i] * handSign)).add(fwd.scale(reach[i]));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, core, col);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, core, col, fin ? 18 : 11);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.50F : 0.24F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xDC143C, 0.66F, 16);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.50F, 210L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.26F, 0.24F, 175L);
                }
            }
        }
        if (elapsedSec >= 0.34F && elapsedSec <= 0.78F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.08D, 0.0D).add(fwd.scale(1.60D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, elapsedSec >= 0.60F ? 0xDC143C : 0x10B981, 4);
        }
    }

    private static void tickGuiltySkewerPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.04F && (state.vfxBeatMask & (1 << 2)) == 0) {
            state.vfxBeatMask |= (1 << 2);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] rOff = {0.23D, -0.04D};
            double[] yOff = {1.18D, 1.05D};
            for (int i = 0; i < 2; i++) {
                int col = (i == 1) ? 0xDC143C : 0x10B981;
                Vec3 origin = basePos.add(0.0D, yOff[i], 0.0D).add(right.scale(rOff[i] * handSign));
                for (int s = 0; s < 10; s++) {
                    Vec3 sp = origin.add(fwd.scale(1.20D + s * 0.42D));
                    SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : col, 0.70F);
                }
            }
        }
    }

    private static void tickScarletCrossFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        if (state.phaseTick == 13) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC143C, 2, 0.75D, 0.50F, 300L);
        }
        // Matched 1:1 with Blender-measured rapier_scarlet_cross.json 8-ray Crimson Seal (fwd=3.35m) + Hit 5 Heart Execution Lance
        Vec3 center = basePos.add(right.scale(-0.05D * handSign)).add(0.0D, 1.24D, 0.0D).add(fwd.scale(3.35D));
        Vec3[] pts = {
                center.add(0.0D, 0.45D, 0.0D),
                center,
                center.add(right.scale(0.36D * handSign)).add(0.0D, -0.36D, 0.0D),
                center.add(right.scale(-0.36D * handSign)).add(0.0D, -0.36D, 0.0D),
                basePos.add(right.scale(-0.05D * handSign)).add(0.0D, 1.14D, 0.0D).add(fwd.scale(4.20D))
        };
        float[] beatTimes = {0.28F, 0.43F, 0.58F, 0.73F, 0.88F};
        int[] cols = {0xDC143C, 0xEF4444, 0xFB7185, 0xFB7185, 0xDC143C};
        for (int i = 0; i < 5; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 4);
                Vec3 pt = pts[i];
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFF1F2, cols[i]);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFF1F2, cols[i], fin ? 20 : 9);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.54F : 0.20F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(center, 0xDC143C, 0.72F, 18);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(center, 0.54F, 220L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.50F, -0.28F, 0.26F, 185L);
                }
            }
        }
        if (elapsedSec >= 0.28F && elapsedSec <= 1.05F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.18D, 0.0D).add(fwd.scale(1.65D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFF1F2, 0xDC143C, 3);
        }
    }

    private static void tickScarletCrossPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.26F && (state.vfxBeatMask & (1 << 5)) == 0) {
            state.vfxBeatMask |= (1 << 5);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 c = basePos.add(right.scale(-0.05D * handSign)).add(0.0D, 1.24D, 0.0D).add(fwd.scale(3.35D));
            Vec3[][] rays = {
                    {c.add(0.0D, 0.92D, 0.0D), c.add(0.0D, -0.92D, 0.0D)},
                    {c.add(right.scale(-0.96D * handSign)), c.add(right.scale(0.96D * handSign))},
                    {c.add(right.scale(-0.74D * handSign)).add(0.0D, 0.74D, 0.0D), c.add(right.scale(0.74D * handSign)).add(0.0D, -0.74D, 0.0D)},
                    {c.add(right.scale(0.74D * handSign)).add(0.0D, 0.74D, 0.0D), c.add(right.scale(-0.74D * handSign)).add(0.0D, -0.74D, 0.0D)}
            };
            int[] rayCols = {0xDC143C, 0xEF4444, 0xFB7185, 0xFB7185};
            for (int r = 0; r < 4; r++) {
                for (int s = 0; s < 6; s++) {
                    Vec3 pt = rays[r][0].lerp(rays[r][1], s / 5.0D);
                    SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 3 == 0) ? 0xFFF1F2 : rayCols[r], 0.70F);
                }
            }
        }
    }

    private static void tickShootingStarFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // 4 crisp rose-gold / starlight comet silhouettes spaced across the 14-block supersonic flight
        if (state.phaseTick == 2 || state.phaseTick == 4 || state.phaseTick == 6 || state.phaseTick == 8) {
            int mirageRgb = (state.phaseTick == 2 || state.phaseTick == 6) ? 0xFFFBEB : 0xFFB6C1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, mirageRgb, 4, 1.10D, 0.50F, 360L);
        }
        Vec3 hand = basePos.add(0.0D, 1.05D, 0.0D).add(right.scale(-0.12D * handSign)).add(fwd.scale(1.12D));
        // Beat 0 (0.25s): Comet ignition launch flare + Tier-2 impulse shake + AirDistortion/ChromaticPulse
        if (elapsedSec >= 0.25F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 launchPt = hand.add(fwd.scale(0.85D));
            SaoLodestoneFx.spawnActivationStarFlare(level, launchPt, 0xFFFBEB, 0xFFB6C1);
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, launchPt, fwd, 0xFFFBEB, 0xFFB6C1, 16);
            SaoLodestoneFx.triggerTieredScreenshake(launchPt, 2, 0.42F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(launchPt, 0.46F, 190L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.22F, 0.22F, 160L);
        }
        // Beat 1 (0.40s = t=3): Supersonic Mach barrier break flare
        if (elapsedSec >= 0.40F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 machPt = hand.add(fwd.scale(1.45D));
            SaoLodestoneFx.spawnActivationStarFlare(level, machPt, 0xFFFFFF, 0xFFB6C1);
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, machPt, fwd, 0xFFFFFF, 0xFFB6C1, 12);
            SaoLodestoneFx.triggerTieredScreenshake(machPt, 1, 0.26F);
        }
        if (elapsedSec >= 0.25F && elapsedSec <= 0.95F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : hand.add(fwd.scale(1.20D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFBEB, 0xFFB6C1, 4);
        }
    }

    private static void tickShootingStarPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.18F && (state.vfxBeatMask & (1 << 2)) == 0) {
            state.vfxBeatMask |= (1 << 2);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(0.0D, 1.05D, 0.0D).add(right.scale(-0.12D * handSign));
            for (int s = 0; s < 22; s++) {
                Vec3 sp = origin.add(fwd.scale(1.10D + s * 0.24D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFBEB : 0xFFB6C1, 0.72F);
            }
        }
    }

    private static void tickStarSplashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        if (state.phaseTick == 18) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x7FFFD4, 2, 0.85D, 0.48F, 300L);
        }
        // Matched 1:1 with Blender-calibrated rapier_star_splash.json 8-point Asuna constellation (fwd=3.55m -> Hit 8 fwd=5.15m)
        Vec3 center = basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(3.55D));
        double[][] offsets = {
                {-0.54D,  0.00D}, { 0.00D,  0.04D}, { 0.54D,  0.00D},
                {-0.50D, -0.46D}, { 0.50D, -0.46D},
                {-0.48D,  0.48D}, { 0.48D,  0.48D},
                {-0.07D, -0.14D}
        };
        float[] beatTimes = {0.31F, 0.41F, 0.53F, 0.65F, 0.77F, 0.90F, 1.02F, 1.18F};
        for (int i = 0; i < 8; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 7);
                Vec3 pt = center.add(right.scale(offsets[i][0] * handSign))
                        .add(0.0D, offsets[i][1], 0.0D)
                        .add(fwd.scale(fin ? 1.60D : 0.0D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, 0x7FFFD4);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0x7FFFD4, fin ? 20 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.54F : 0.16F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0x7FFFD4, 0.72F, 18);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.52F, 215L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.24F, 175L);
                }
            }
        }
        if (elapsedSec >= 0.30F && elapsedSec <= 1.28F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.20D, 0.0D).add(fwd.scale(1.60D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0x7FFFD4, 3);
        }
    }

    private static void tickStarSplashPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.46F && (state.vfxBeatMask & (1 << 8)) == 0) {
            state.vfxBeatMask |= (1 << 8);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(3.55D));
            double[][] offsets = {
                    {-0.54D,  0.00D}, { 0.00D,  0.04D}, { 0.54D,  0.00D},
                    {-0.50D, -0.46D}, { 0.50D, -0.46D},
                    {-0.48D,  0.48D}, { 0.48D,  0.48D},
                    {-0.07D, -0.14D}
            };
            for (int i = 0; i < 8; i++) {
                Vec3 pt = center.add(right.scale(offsets[i][0] * handSign))
                        .add(0.0D, offsets[i][1], 0.0D)
                        .add(fwd.scale(i == 7 ? 1.60D : 0.0D));
                int count = (i == 7) ? 5 : 3;
                for (int s = 0; s < count; s++) {
                    Vec3 sp = pt.subtract(fwd.scale(s * 0.42D));
                    SaoPolygonShardManager.spawnRibbonShatter(sp, (s == 0) ? 0xFFFFFF : 0x7FFFD4, 0.68F);
                }
            }
        }
    }

    private static void tickStardustSplashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        if (state.phaseTick == 16) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF9A8D4, 2, 0.80D, 0.48F, 300L);
        }
        // Matched 1:1 with Blender-calibrated rapier_stardust_splash.json 7-point revolving sakura halo + Hit 8 Stardust Core
        Vec3 center = basePos.add(0.0D, 1.26D, 0.0D).add(fwd.scale(3.85D));
        double[][] offsets = {
                { 0.00D,  0.48D}, { 0.50D,  0.30D}, { 0.62D, -0.11D},
                { 0.28D, -0.43D}, {-0.28D, -0.43D}, {-0.62D, -0.11D},
                {-0.50D,  0.30D}, {-0.05D, -0.15D}
        };
        float[] beatTimes = {0.28F, 0.38F, 0.48F, 0.58F, 0.68F, 0.83F, 0.93F, 1.03F};
        for (int i = 0; i < 8; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (i == 7);
                Vec3 pt = center.add(right.scale(offsets[i][0] * handSign))
                        .add(0.0D, offsets[i][1], 0.0D)
                        .add(fwd.scale(fin ? 1.10D : 0.0D));
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFCE7F3, 0xF9A8D4);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0xF9A8D4, fin ? 20 : 8);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, fin ? 0.52F : 0.16F);
                if (fin) {
                    SaoPolygonShardManager.spawnImpactBurst(pt, 0xF9A8D4, 0.72F, 18);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.50F, 210L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.24F, 175L);
                }
            }
        }
        if (elapsedSec >= 0.28F && elapsedSec <= 1.14F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(1.60D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xF9A8D4, 3);
            if (state.phaseTick % 2 == 1) {
                SaoPolygonShardManager.spawnStarDustMote(tip, 0xF9A8D4, 0.85F, 10);
            }
        }
    }

    private static void tickStardustSplashPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.28F && (state.vfxBeatMask & (1 << 8)) == 0) {
            state.vfxBeatMask |= (1 << 8);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = basePos.add(0.0D, 1.26D, 0.0D).add(fwd.scale(3.85D));
            double[][] offsets = {
                    { 0.00D,  0.48D}, { 0.50D,  0.30D}, { 0.62D, -0.11D},
                    { 0.28D, -0.43D}, {-0.28D, -0.43D}, {-0.62D, -0.11D},
                    {-0.50D,  0.30D}, {-0.05D, -0.15D}
            };
            for (int i = 0; i < 8; i++) {
                Vec3 pt = center.add(right.scale(offsets[i][0] * handSign))
                        .add(0.0D, offsets[i][1], 0.0D)
                        .add(fwd.scale(i == 7 ? 1.10D : 0.0D));
                int count = (i == 7) ? 5 : 3;
                for (int s = 0; s < count; s++) {
                    Vec3 sp = pt.subtract(fwd.scale(s * 0.42D));
                    SaoPolygonShardManager.spawnRibbonShatter(sp, (s == 0) ? 0xFCE7F3 : 0xF9A8D4, 0.68F);
                }
            }
        }
    }

    private static void tickFlashingPenetratorFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // 4 crisp pure-white / ice-blue comet Afterimage silhouettes spaced evenly across the 16-block dash (ticks 1, 3, 5, 7)
        if (state.phaseTick == 1 || state.phaseTick == 3 || state.phaseTick == 5 || state.phaseTick == 7) {
            int mirageRgb = (state.phaseTick == 1 || state.phaseTick == 5) ? 0xFFFFFF : 0xE0F2FE;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, mirageRgb, 4, 1.25D, 0.58F, 440L);
        }

        // Measured Tool_R blade height (+1.08m, X=0.00 centerline) for anti-Type-E feedback anchoring
        Vec3 bladeOrigin = basePos.add(0.0D, 1.08D, 0.0D);

        // Launch Mach Ignition (0.28s): Star flare + Tier-3 Screenshake + AirDistortion + ChromaticPulse + 18 polygon shards
        if (elapsedSec >= 0.28F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 launchPt = bladeOrigin.add(fwd.scale(1.12D));
            SaoLodestoneFx.spawnActivationStarFlare(level, launchPt, 0xFFFFFF, 0x38BDF8);
            SaoLodestoneFx.spawnCometSonicStreak(level, launchPt, fwd, 0xFFFFFF, 0x38BDF8, 14);
            SaoPolygonShardManager.spawnImpactBurst(launchPt, 0xFFFFFF, 0.70F, 10);
            SaoPolygonShardManager.spawnImpactBurst(launchPt, 0x38BDF8, 0.62F, 8);
            SaoLodestoneFx.triggerTieredScreenshake(launchPt, 3, 0.84F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(launchPt, 0.64F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.62F, -0.38F, 0.34F, 180L);
        }

        // Mid-flight Sonic Boom Peak (0.46s): Secondary AirDistortion + Tier-2/3 pulse + comet shatter trail
        if (elapsedSec >= 0.46F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 midPt = bladeOrigin.add(fwd.scale(1.40D));
            SaoLodestoneFx.spawnCometSonicStreak(level, midPt, fwd, 0xFFFFFF, 0x7DD3FC, 12);
            SaoPolygonShardManager.spawnImpactBurst(midPt, 0xE0F2FE, 0.62F, 12);
            SaoLodestoneFx.triggerTieredScreenshake(midPt, 2, 0.50F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(midPt, 0.46F, 170L);
        }

        // Continuous comet slipstream streaks along the live rapier tip during active supersonic flight
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                ? liveBlade[1]
                : bladeOrigin.add(fwd.scale(1.65D));
        SaoLodestoneFx.spawnCometSonicStreak(level, tip, fwd, 0xFFFFFF, 0x38BDF8, 4);
    }

    private static void tickQuadruplePainFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Matched 1:1 with Blender-calibrated SaoWeaponFamilyVfxRenderer square (Y=1.15, right*0.10*handSign, fwd*3.25, halfX=0.50, halfY=0.52)
        Vec3 center = basePos.add(0.0D, 1.15D, 0.0D).add(right.scale(0.10D * handSign)).add(fwd.scale(3.25D));
        double halfX = 0.50D * handSign;
        double halfY = 0.52D;
        Vec3[] corners = {
                center.add(right.scale(-halfX)).add(0.0D, halfY, 0.0D),
                center.add(right.scale(halfX)).add(0.0D, halfY, 0.0D),
                center.add(right.scale(halfX)).add(0.0D, -halfY, 0.0D),
                center.add(right.scale(-halfX)).add(0.0D, -halfY, 0.0D)
        };
        float[] beatTimes = {0.28F, 0.43F, 0.58F, 0.73F};
        for (int i = 0; i < 4; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beatTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 pt = corners[i];
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, 0xFF69B4);
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, pt, fwd, 0xFFFFFF, 0xFF69B4, i == 3 ? 16 : 10);
                SaoLodestoneFx.triggerTieredScreenshake(pt, i == 3 ? 2 : 1, i == 3 ? 0.48F : 0.22F);
                if (i == 3) {
                    SaoPolygonShardManager.spawnImpactBurst(center, 0xFF69B4, 0.58F, 14);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(center, 0.54F, 220L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.30F, 0.26F, 170L);
                }
            }
        }
        if (elapsedSec >= 0.28F && elapsedSec <= 0.84F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : basePos.add(0.0D, 1.15D, 0.0D).add(fwd.scale(1.35D));
            SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, tip, fwd, 0xFFFFFF, 0xFF69B4, 4);
        }
    }

    private static void tickQuadruplePainPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the glowing 4-corner upright pink square after ~530ms geometric hold (1.26s) into SPARKLE + 24 SAO polygon shards
        if (elapsedSec >= 1.26F && (state.vfxBeatMask & (1 << 4)) == 0) {
            state.vfxBeatMask |= (1 << 4);
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = basePos.add(0.0D, 1.15D, 0.0D).add(right.scale(0.10D * handSign)).add(fwd.scale(3.25D));
            double halfX = 0.50D * handSign;
            double halfY = 0.52D;
            Vec3[] corners = {
                    center.add(right.scale(-halfX)).add(0.0D, halfY, 0.0D),
                    center.add(right.scale(halfX)).add(0.0D, halfY, 0.0D),
                    center.add(right.scale(halfX)).add(0.0D, -halfY, 0.0D),
                    center.add(right.scale(-halfX)).add(0.0D, -halfY, 0.0D)
            };
            for (int e = 0; e < 4; e++) {
                Vec3 a = corners[e];
                Vec3 b = corners[(e + 1) % 4];
                SaoLodestoneFx.spawnObliqueEmeraldSparkles(level, a, fwd, 0xFFFFFF, 0xFF69B4, 8);
                for (int s = 0; s < 6; s++) {
                    Vec3 pt = a.lerp(b, s / 6.0D);
                    SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 3 == 0) ? 0xFFFFFF : 0xFF69B4, 0.64F);
                }
            }
        }
    }

    private static void tickUkifuneFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 launchFoot = basePos.add(fwd.scale(2.15D));
        // Rising Crimson Wave Launch Beat (synced to exact Hit t=5 = 0.40s)
        if (elapsedSec >= 0.35F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xEF4444, 2, 0.35D, 0.52F, 320L);
            Vec3 hitPt = launchFoot.add(0.0D, 1.46D, 0.0D);
            SaoLodestoneFx.spawnActivationStarFlare(level, hitPt, 0xFFFFFF, 0xEF4444);
            SaoLodestoneFx.spawnRisingCrimsonWaveSparks(level, launchFoot, fwd, 0xFFFFFF, 0xEF4444, 18);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0xEF4444, 0.68F, 14);
            SaoPolygonShardManager.spawnImpactBurst(launchFoot.add(0.0D, 0.32D, 0.0D), 0xFFFFFF, 0.50F, 8);
            SaoLodestoneFx.triggerTieredScreenshake(hitPt, 2, 0.52F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(hitPt, 0.46F, 195L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.22F, 0.22F, 160L);
        }
        if (elapsedSec >= 0.26F && elapsedSec <= 0.62F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.45D));
            SaoLodestoneFx.spawnRisingCrimsonWaveSparks(level, tip.subtract(0.0D, 0.30D, 0.0D), fwd, 0xFFFFFF, 0xEF4444, 4);
        }
    }

    private static void tickUkifunePostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            double handSign = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 axis = right.scale(Math.cos(Math.toRadians(68.0)) * handSign)
                    .add(0.0D, Math.sin(Math.toRadians(68.0)), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.46D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 16; s++) {
                double ang = Mth.lerp(s / 15.0D, Math.toRadians(-26.0), Math.toRadians(96.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(2.68D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : 0xEF4444, 0.68F);
            }
        }
    }

    private static void tickKazekiriPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.66F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(10.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.18D, 0.0D).add(fwd.scale(0.34D));
            for (int s = 0; s < 14; s++) {
                double ang = Mth.lerp(s / 13.0D, Math.toRadians(-104.0), Math.toRadians(104.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(2.95D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : 0xEF4444, 0.64F);
            }
        }
    }

    private static void tickKasumiPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.66F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double[] tilts = {13.0, -13.0};
            double[] heights = {1.18D, 1.24D};
            double[] radii = {2.88D, 2.98D};
            for (int k = 0; k < 2; k++) {
                double rad = Math.toRadians(tilts[k]);
                Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
                Vec3 pivot = basePos.add(0.0D, heights[k], 0.0D).add(fwd.scale(0.32D + k * 0.12D));
                for (int s = 0; s < 8; s++) {
                    double ang = Mth.lerp(s / 7.0D, Math.toRadians(-102.0), Math.toRadians(102.0));
                    Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                    Vec3 sp = pivot.add(dir.scale(radii[k]));
                    SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFF1F2 : 0xF87171, 0.58F);
                }
            }
        }
    }

    private static void tickShinonomePostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.16F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(86.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.62D, 0.0D).add(fwd.scale(0.44D));
            for (int s = 0; s < 20; s++) {
                double ang = Mth.lerp(s / 19.0D, Math.toRadians(-16.0), Math.toRadians(110.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(3.00D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFDE047 : 0xFF7F50), 0.68F);
            }
        }
    }

    private static void tickSanzanPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.84F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(86.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.62D, 0.0D).add(fwd.scale(0.42D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(-16.0), Math.toRadians(112.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(3.04D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xEF4444 : 0xDC2626), 0.66F);
            }
        }
    }

    private static void tickTsukikagePostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.96F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(24.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.49D));
            for (int s = 0; s < 20; s++) {
                double ang = Mth.lerp(s / 19.0D, Math.toRadians(114.0), Math.toRadians(-114.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(3.04D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFEF08A : ((s % 2 == 0) ? 0xFACC15 : 0xB91C1C), 0.66F);
            }
        }
    }

    private static void tickTsujikazeFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 drawPt = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(2.55D));
        if (elapsedSec >= 0.24F && elapsedSec <= 0.62F) {
            SaoLodestoneFx.spawnWindGaleWispStream(level, basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(1.15D)), fwd, 0xE0F2FE, 0x7DD3FC, 5);
        }
        if (elapsedSec >= 0.26F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x7DD3FC, 2, 0.30D, 0.48F, 320L);
        }
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE0F2FE, 2, 0.30D, 0.44F, 300L);
            SaoLodestoneFx.spawnActivationStarFlare(level, drawPt, 0xFFFFFF, 0x7DD3FC);
            SaoLodestoneFx.spawnImpactBurst(level, drawPt, 0xFFFFFF, 0x7DD3FC, 18, 0.26F);
            SaoPolygonShardManager.spawnImpactBurst(drawPt, 0x7DD3FC, 0.66F, 12);
            SaoLodestoneFx.triggerTieredScreenshake(drawPt, 1, 0.44F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(drawPt, 0.46F, 200L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.36F, -0.20F, 0.20F, 155L);
        }
    }

    private static void tickTsujikazePostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(-18.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(0.32D));
            for (int s = 0; s < 16; s++) {
                double ang = Mth.lerp(s / 15.0D, Math.toRadians(-112.0), Math.toRadians(112.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(2.98D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xE0F2FE : 0x7DD3FC), 0.62F);
            }
        }
    }

    private static void tickGengetsuFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 moonPt = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(2.75D));
        if (elapsedSec >= 0.24F && elapsedSec <= 0.58F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.60D));
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, fwd, 0xFFFACD, 0xFDE68A, 5, 0.18F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xFFFACD, 0.98F, 11);
        }
        if (elapsedSec >= 0.26F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFACD, 2, 0.28D, 0.48F, 320L);
        }
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFDE68A, 2, 0.28D, 0.46F, 300L);
            SaoLodestoneFx.spawnActivationStarFlare(level, moonPt, 0xFFFFFF, 0xFFFACD);
            SaoLodestoneFx.spawnImpactBurst(level, moonPt, 0xFFFFFF, 0xFACC15, 20, 0.27F);
            SaoPolygonShardManager.spawnImpactBurst(moonPt, 0xFFFACD, 0.68F, 14);
            SaoLodestoneFx.triggerTieredScreenshake(moonPt, 2, 0.48F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(moonPt, 0.48F, 210L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.38F, -0.22F, 0.20F, 160L);
        }
    }

    private static void tickGengetsuPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(-15.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(0.28D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(124.0), Math.toRadians(-124.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(3.22D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFFFACD : 0xFACC15), 0.64F);
            }
        }
    }

    private static void tickHiougiFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.28F && elapsedSec <= 1.08F) {
            float spinAngle = (float) (((elapsedSec - 0.28F) / 0.80F) * Math.PI * 6.0D);
            double curY = Mth.lerp(Mth.clamp((elapsedSec - 0.28F) / 0.72F, 0.0F, 1.0F), 1.14D, 1.66D);
            SaoLodestoneFx.spawnCentrifugalCrimsonWheelSparks(level, basePos.add(0.0D, curY, 0.0D), 3.15D, spinAngle, 6);
            if (state.phaseTick % 2 == 1) {
                Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
                Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                        ? liveBlade[1]
                        : chest.add(fwd.scale(1.65D));
                SaoPolygonShardManager.spawnStarDustMote(tip, 0xFFD700, 1.02F, 12);
            }
        }
        float[] beats = {0.42F, 0.62F, 0.87F};
        double[] heights = {1.14D, 1.40D, 1.66D};
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 pt = basePos.add(0.0D, heights[i], 0.0D).add(fwd.scale(1.10D));
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, (i == 2) ? 0xFFD700 : 0xFF4500, 3, 0.24D, 0.50F, 340L);
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFD700, 0xFF4500);
                if (i < 2) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, pt, fwd, 0xFFD700, 0xFF4500, 10, 0.23F);
                    SaoLodestoneFx.triggerTieredScreenshake(pt, 1, i == 0 ? 0.28F : 0.34F);
                } else {
                    SaoLodestoneFx.spawnImpactBurst(level, basePos.add(0.0D, 1.66D, 0.0D), 0xFFD700, 0xFF4500, 26, 0.30F);
                    SaoPolygonShardManager.spawnImpactBurst(basePos.add(0.0D, 1.66D, 0.0D), 0xFF4500, 0.82F, 16);
                    SaoPolygonShardManager.spawnImpactBurst(basePos.add(0.0D, 1.72D, 0.0D), 0xFFD700, 0.68F, 10);
                    SaoLodestoneFx.triggerTieredScreenshake(basePos.add(0.0D, 1.50D, 0.0D), 3, 0.62F);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                            basePos.add(0.0D, 1.55D, 0.0D), 0.58F, 250L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                            0.48F, -0.28F, 0.24F, 185L);
                }
            }
        }
    }

    private static void tickHiougiPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            float elapsedSec
    ) {
        if (elapsedSec <= 1.38F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCentrifugalCrimsonWheelSparks(level, basePos.add(0.0D, 1.48D, 0.0D), 3.10D, elapsedSec * 15.0F, 5);
        }
        if (elapsedSec >= 1.22F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 center = basePos.add(0.0D, 1.66D, 0.0D);
            for (int s = 0; s < 24; s++) {
                double ang = (Math.PI * 2.0D * s) / 24.0D;
                Vec3 sp = center.add(Math.cos(ang) * 3.20D, Math.sin(ang) * 0.28D, Math.sin(ang) * 3.20D);
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFEF08A : ((s % 2 == 0) ? 0xFFD700 : 0xFF4500), 0.72F);
            }
        }
    }

    private static void tickSlashingRayFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 rayPt = basePos.add(0.0D, 1.48D, 0.0D).add(fwd.scale(2.55D));
        if (elapsedSec >= 0.24F && elapsedSec <= 0.56F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.55D));
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, fwd, 0xFFFFFF, 0xBAE6FD, 5, 0.19F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xE0F2FE, 0.96F, 11);
        }
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xBAE6FD, 2, 0.26D, 0.48F, 320L);
            SaoLodestoneFx.spawnActivationStarFlare(level, rayPt, 0xFFFFFF, 0xBAE6FD);
            SaoLodestoneFx.spawnImpactBurst(level, rayPt, 0xFFFFFF, 0x38BDF8, 20, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(rayPt, 0xBAE6FD, 0.68F, 14);
            SaoLodestoneFx.triggerTieredScreenshake(rayPt, 2, 0.48F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(rayPt, 0.48F, 205L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.38F, -0.20F, 0.20F, 160L);
        }
    }

    private static void tickSlashingRayPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(68.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(112.0), Math.toRadians(-18.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(2.88D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xE0F2FE : 0xBAE6FD), 0.64F);
            }
        }
    }

    private static void tickZekkuuFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 cutPt = basePos.add(0.0D, 1.44D, 0.0D).add(fwd.scale(2.55D));
        // Hit 1 (t=3, 0.40s): First diagonal silver vacuum slash + mild air distortion
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF0F8FF, 2, 0.35D, 0.48F, 300L);
            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFFFFFF, 0xE2E8F0);
            SaoLodestoneFx.spawnVacuumSilverSparks(level, cutPt, fwd, 12);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.28F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.42F, 210L);
        }
        // Hit 2 (t=7, 0.60s): Orthogonal vacuum X-Cut completion + spatial Air Distortion shockwave + cold sparks!
        if (elapsedSec >= 0.56F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 2, 0.35D, 0.54F, 340L);
            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFFFFFF, 0xF0F8FF);
            SaoLodestoneFx.spawnVacuumSilverSparks(level, cutPt, fwd, 20);
            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xF0F8FF, 0.68F, 14);
            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xFFFFFF, 0.55F, 8);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 2, 0.54F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.60F, 260L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, -0.30F, 0.26F, 175L);
        }
        if (elapsedSec >= 0.34F && elapsedSec <= 0.68F) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.55D));
            SaoLodestoneFx.spawnVacuumSilverSparks(level, tip, fwd, 4);
        }
    }

    private static void tickZekkuuPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the hanging silver-white +/-50 deg Vacuum X-Cut into 16 cold SAO polygon shards at 1.06s
        if (elapsedSec >= 1.06F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = basePos.add(0.0D, 1.44D, 0.0D).add(fwd.scale(2.55D));
            for (int arm = 0; arm < 2; arm++) {
                double sx = (arm == 0 ? -0.80D : 0.80D) * handSign;
                Vec3 a = center.add(right.scale(sx)).add(0.0D, 0.95D, 0.0D);
                Vec3 b = center.add(right.scale(-sx)).add(0.0D, -0.95D, 0.0D);
                for (int s = 0; s < 8; s++) {
                    Vec3 pt = a.lerp(b, s / 7.0D);
                    SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 2 == 0) ? 0xFFFFFF : 0xF0F8FF, 0.62F);
                }
            }
            SaoLodestoneFx.spawnVacuumSilverSparks(level, center, fwd, 10);
        }
    }

    private static void tickTsumujigurumaFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            float elapsedSec
    ) {
        Vec3 wheelCenter = basePos.add(0.0D, 1.08D, 0.0D);
        float spinAngle = (float) (Math.max(0.0F, (elapsedSec - 0.30F) / 0.75F) * Math.PI * 4.0D);
        // Continuous centrifugal rose-crimson sparks whipping off the 4.0m waist wheel
        if (elapsedSec >= 0.30F && elapsedSec <= 1.06F) {
            SaoLodestoneFx.spawnCentrifugalCrimsonWheelSparks(level, wheelCenter, 3.65D, spinAngle, 7);
        }
        // 4 spaced crimson afterimages around the 720-deg spin + beat-synced screenshake on Hits {3, 6, 10, 14}
        float[] hitTimes = {0.42F, 0.58F, 0.78F, 0.98F};
        for (int i = 0; i < hitTimes.length; i++) {
            int bit = 1 << i;
            if (elapsedSec >= hitTimes[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, (i == 3) ? 0xFFE4E6 : 0xDC143C, 4, 0.25D, 0.50F, 340L);
                if (i < 3) {
                    SaoLodestoneFx.spawnCentrifugalCrimsonWheelSparks(level, wheelCenter, 3.85D, spinAngle, 12);
                    SaoLodestoneFx.triggerTieredScreenshake(wheelCenter, 1, 0.26F);
                } else {
                    // Hit 4 crowd-clearing finale burst: 24 crimson-rose SAO polygon shards + Tier 2 shake + subtle chromatic pulse
                    SaoLodestoneFx.spawnActivationStarFlare(level, wheelCenter, 0xFFE4E6, 0xDC143C);
                    SaoLodestoneFx.spawnCentrifugalCrimsonWheelSparks(level, wheelCenter, 4.05D, spinAngle, 22);
                    for (int k = 0; k < 12; k++) {
                        double theta = (Math.PI * 2.0D * k) / 12.0D;
                        Vec3 rimPt = wheelCenter.add(Math.cos(theta) * 3.85D, 0.0D, Math.sin(theta) * 3.85D);
                        SaoPolygonShardManager.spawnRibbonShatter(rimPt, (k % 2 == 0) ? 0xDC143C : 0xFFE4E6, 0.72F);
                    }
                    SaoPolygonShardManager.spawnImpactBurst(wheelCenter, 0xDC143C, 0.85F, 12);
                    SaoLodestoneFx.triggerTieredScreenshake(wheelCenter, 2, 0.56F);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(wheelCenter, 0.52F, 220L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.45F, 0.45F, 0.28F, 170L);
                }
            }
        }
    }

    private static void tickKatanaSixPackFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            String id,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 cutPt = basePos.add(0.0D, 1.42D, 0.0D).add(fwd.scale(2.55D));
        switch (id) {
            case "kazekiri" -> {
                // Crimson-red (#EF4444) white-core horizontal wind draw + WISP_PARTICLE gale stream synced to Y=1.18m
                Vec3 windPt = basePos.add(0.0D, 1.18D, 0.0D).add(fwd.scale(2.55D));
                SaoLodestoneFx.spawnWindGaleWispStream(level, basePos.add(0.0D, 1.18D, 0.0D).add(fwd.scale(1.15D)), fwd, 0xFFFFFF, 0xEF4444, 5);
                if (elapsedSec >= 0.26F && (state.vfxBeatMask & 1) == 0) {
                    state.vfxBeatMask |= 1;
                    AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xEF4444, 1, 0.30D, 0.46F, 260L);
                    SaoLodestoneFx.spawnActivationStarFlare(level, windPt, 0xFFFFFF, 0xEF4444);
                    SaoLodestoneFx.spawnImpactBurst(level, windPt, 0xFFFFFF, 0xEF4444, 14, 0.24F);
                    SaoLodestoneFx.spawnWindGaleWispStream(level, windPt, fwd, 0xFFFFFF, 0xEF4444, 10);
                    SaoLodestoneFx.triggerTieredScreenshake(windPt, 1, 0.36F);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(windPt, 0.42F, 185L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.32F, -0.18F, 0.18F, 140L);
                }
            }
            case "kasumi" -> {
                // Soft luminous rose-red (#F87171) mist wisps + dual Z-step Afterimages synced to Y=1.22m
                Vec3 mistPt = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(2.50D));
                SaoLodestoneFx.spawnWindGaleWispStream(level, basePos.add(0.0D, 1.20D, 0.0D).add(fwd.scale(1.10D)), fwd, 0xFFF1F2, 0xF87171, 5);
                if (elapsedSec >= 0.22F && (state.vfxBeatMask & 1) == 0) {
                    state.vfxBeatMask |= 1;
                    AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF87171, 2, 0.25D, 0.44F, 320L);
                    SaoLodestoneFx.spawnImpactBurst(level, mistPt, 0xFFF1F2, 0xF87171, 10, 0.20F);
                    SaoLodestoneFx.triggerTieredScreenshake(mistPt, 1, 0.24F);
                }
                if (elapsedSec >= 0.42F && (state.vfxBeatMask & 2) == 0) {
                    state.vfxBeatMask |= 2;
                    AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFCA5A5, 2, 0.25D, 0.48F, 340L);
                    SaoLodestoneFx.spawnActivationStarFlare(level, mistPt, 0xFFFFFF, 0xF87171);
                    SaoLodestoneFx.spawnImpactBurst(level, mistPt, 0xFFFFFF, 0xF87171, 14, 0.24F);
                    SaoPolygonShardManager.spawnImpactBurst(mistPt, 0xF87171, 0.56F, 10);
                    SaoLodestoneFx.triggerTieredScreenshake(mistPt, 1, 0.36F);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(mistPt, 0.42F, 185L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.32F, -0.18F, 0.18F, 145L);
                }
            }
            case "sanzan" -> {
                // 3-beat deep crimson (#DC2626) twin-fang X -> vertical Karatake-wari guard-break burst + Afterimage + AirDistortion
                float[] beats = {0.28F, 0.48F, 0.68F};
                for (int i = 0; i < beats.length; i++) {
                    int bit = 1 << i;
                    if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                        state.vfxBeatMask |= bit;
                        if (i < 2) {
                            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFFFFF, 0xDC2626, 10, 0.22F);
                            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.22F);
                        } else {
                            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC2626, 2, 0.25D, 0.50F, 320L);
                            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFFFFFF, 0xDC2626);
                            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFFFFF, 0xDC2626, 20, 0.28F);
                            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xDC2626, 0.72F, 16);
                            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 2, 0.54F);
                            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.50F, 210L);
                            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.22F, 0.22F, 165L);
                        }
                    }
                }
            }
            case "tsukikage" -> {
                // 4 blood-moon (#B91C1C) gold-trimmed (#FACC15) beats + 2 crimson-gold Afterimage ghosts
                float[] beats = {0.33F, 0.48F, 0.68F, 0.83F};
                for (int i = 0; i < beats.length; i++) {
                    int bit = 1 << i;
                    if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                        state.vfxBeatMask |= bit;
                        if (i == 0 || i == 2) {
                            AfterimageRenderer.tryCaptureSpacedAfterimage(player, (i == 0) ? 0xB91C1C : 0xFACC15, 2, 0.30D, 0.48F, 340L);
                        }
                        if (i < 3) {
                            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFACC15, 0xB91C1C, 10, 0.22F);
                            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.24F);
                        } else {
                            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFEF08A, 0xB91C1C);
                            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFACC15, 0xB91C1C, 20, 0.28F);
                            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xB91C1C, 0.72F, 12);
                            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xFACC15, 0.62F, 6);
                            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 2, 0.54F);
                            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.50F, 215L);
                            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.24F, 0.22F, 170L);
                        }
                    }
                }
            }
            case "shinonome" -> {
                // Escalating coral (#FF7F50) -> radiant dawn gold (#FDE047) sunrise beats + Hit 3 golden dawn explosion
                float[] beats = {0.38F, 0.58F, 0.83F};
                for (int i = 0; i < beats.length; i++) {
                    int bit = 1 << i;
                    if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                        state.vfxBeatMask |= bit;
                        if (i < 2) {
                            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFF7ED, i == 0 ? 0xFF7F50 : 0xFB923C, 12, 0.24F);
                            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.26F);
                        } else {
                            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFDE047, 2, 0.25D, 0.52F, 340L);
                            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFFFFFF, 0xFDE047);
                            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFEF08A, 0xFF7F50, 22, 0.30F);
                            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xFDE047, 0.78F, 14);
                            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xFF7F50, 0.68F, 8);
                            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 2, 0.56F);
                            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.52F, 220L);
                            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.24F, 175L);
                        }
                    }
                }
            }
            case "zetsukuu" -> {
                // 4 razor crimson (#FF3333) cage-plane flashes + dual Afterimages before scabbard-snap Noto detonation at POST
                float[] beats = {0.38F, 0.53F, 0.68F, 0.83F};
                for (int i = 0; i < beats.length; i++) {
                    int bit = 1 << i;
                    if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                        state.vfxBeatMask |= bit;
                        if (i == 0 || i == 3) {
                            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF3333, 2, 0.24D, i == 3 ? 0.52F : 0.44F, 310L);
                        }
                        SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFFFFF, 0xFF3333, 12, 0.22F);
                        SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.22F);
                    }
                }
            }
            default -> {}
        }
    }

    private static void tickBlastFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Continuous forward molten-amber (#FF6B00) sparks streaming along the charging 2H greatsword blade
        Vec3 sparkOrigin = chest.add(fwd.scale(1.65D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            sparkOrigin = liveBlade[0].lerp(liveBlade[1], 0.78D);
        }
        spawnLodestoneSparks(level, lodestoneLoaded, sparkOrigin, fwd, 0xFF6B00, 7, 0.24F, true);
        if (elapsedSec >= 0.28F && elapsedSec <= 0.72F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCometSonicStreak(level, sparkOrigin, fwd, 0xFFF7ED, 0xFF6B00, 4);
        }
        // Two spaced molten-amber Afterimage ghosts along the straight battering-ram charge
        if (elapsedSec >= 0.30F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF6B00, 2, 0.32D, 0.50F, 300L);
        }
        if (elapsedSec >= 0.44F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFB923C, 2, 0.32D, 0.54F, 320L);
        }
        // Hit 1 (t=5, 0.50s): Siege-thrust kinetic shockwave burst + 22 polygon shards + Air Distortion + calibrated Tier 2 shake
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 cutPt = basePos.add(0.0D, 1.13D, 0.0D).add(right.scale(0.13D * handSign)).add(fwd.scale(2.85D));
            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFFF7ED, 0xFF6B00);
            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFF7ED, 0xFF6B00, 26, 0.30F);
            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xFF6B00, 0.86F, 16);
            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xFFF7ED, 0.64F, 6);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.58F, 250L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.26F, 0.24F, 175L);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 2, 0.60F);
        }
    }

    private static void tickBlastPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.86F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(0.0D, 1.13D, 0.0D).add(right.scale(0.13D * handSign)).add(fwd.scale(0.84D));
            for (int s = 0; s < 20; s++) {
                double dist = Mth.lerp(s / 19.0D, 0.45D, 4.65D);
                double ang = s * 1.10D;
                Vec3 sp = origin.add(fwd.scale(dist))
                        .add(right.scale(Math.cos(ang) * 0.24D))
                        .add(0.0D, Math.sin(ang) * 0.24D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFF7ED : ((s % 2 == 0) ? 0xFB923C : 0xFF6B00), 0.72F);
            }
        }
    }

    private static void tickAvalancheFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Volcanic embers trailing the hoisted 2H greatsword across leap & plunge
        if (elapsedSec >= 0.40F && elapsedSec <= 1.05F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.85D, 0.0D).add(fwd.scale(0.85D));
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, new Vec3(0.0D, elapsedSec < 0.70F ? 1.0D : -1.0D, 0.0D), 0xFEF08A, 0xFF4500, 5, 0.22F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xFF6B00, 1.04F, 12);
        }
        // Two spaced volcanic Afterimage ghosts tracing leap ascent (0.48s) and plunging dive (0.72s)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF4500, 2, 0.34D, 0.48F, 320L);
        }
        if (elapsedSec >= 0.72F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF6B00, 2, 0.34D, 0.54F, 340L);
        }
        // Ground-synced slam climax right at impactSec (0.85s = f51) — strict §2.5 zero midair ground burst!
        if (elapsedSec >= 0.83F && (state.vfxBeatMask & 4) == 0) {
            Vec3 groundImpact = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.40D)).add(0.0D, 0.16D, 0.0D));
            if (groundImpact != null) {
                state.vfxBeatMask |= 4;
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.45D, 0.0D), 0xFEF08A, 0xFF4500);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact.add(0.0D, 0.20D, 0.0D), 0xFFF7ED, 0xFF4500, 28, 0.32F);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.25D, 0.0D), 0xFF4500, 0.90F, 16);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.35D, 0.0D), 0xFEF08A, 0.70F, 8);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(groundImpact.add(0.0D, 0.60D, 0.0D), 0.62F, 260L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, -0.30F, 0.26F, 190L);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.66F);
            }
        }
    }

    private static void tickAvalanchePostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.36F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(83.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 14; s++) {
                double ang = Mth.lerp(s / 13.0D, Math.toRadians(116.0), Math.toRadians(-18.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.20D)),
                        (s % 3 == 0) ? 0xFEF08A : ((s % 2 == 0) ? 0xFF6B00 : 0xFF4500), 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.40D)).add(0.0D, 0.22D, 0.0D);
            for (int s = 0; s < 8; s++) {
                double ang = (Math.PI * 2.0D * s) / 8.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.10D, 0.0D, Math.sin(ang) * 3.10D),
                        (s % 2 == 0) ? 0xFF4500 : 0xFEF08A, 0.70F);
            }
        }
    }

    private static void tickEarthCleaveFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Molten-orange #F97316 embers tracing the grounded 2H greatsword surge & centerline trench chop
        if (elapsedSec >= 0.30F && elapsedSec <= 0.86F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.75D, 0.0D).add(fwd.scale(0.80D));
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, new Vec3(0.0D, elapsedSec < 0.50F ? 0.85D : -1.0D, 0.0D), 0xFFFBEB, 0xF97316, 5, 0.21F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xEA580C, 1.00F, 11);
        }
        // Heavy grounded forward stride Afterimage ghost at peak surge (0.42s)
        if (elapsedSec >= 0.42F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF97316, 2, 0.32D, 0.50F, 300L);
        }
        // Ground-synced seismic trench impact beat right at impactSec (0.70s = f42) — strict §2.5 zero midair ground burst!
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 2) == 0) {
            Vec3 groundImpact = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.65D)).add(0.0D, 0.16D, 0.0D));
            if (groundImpact != null) {
                state.vfxBeatMask |= 2;
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.42D, 0.0D), 0xFFFBEB, 0xF97316);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact.add(0.0D, 0.18D, 0.0D), 0xFFFBEB, 0xF97316, 24, 0.30F);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.22D, 0.0D), 0xF97316, 0.86F, 14);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.32D, 0.0D), 0xFFFBEB, 0.68F, 7);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(groundImpact.add(0.0D, 0.55D, 0.0D), 0.58F, 240L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.26F, 0.22F, 180L);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.62F);
            }
        }
    }

    private static void tickEarthCleavePostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.04F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(89.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.54D, 0.0D).add(fwd.scale(0.38D));
            // 12 shards along vertical +89° molten-orange cleave arc
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(116.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.22D)),
                        (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xF97316 : 0xEA580C), 0.72F);
            }
            // 8 shards erupting along the forward 1.4 -> 6.8m lava trench line
            for (int s = 0; s < 8; s++) {
                double dist = Mth.lerp(s / 7.0D, 1.40D, 6.80D);
                double lat = ((s % 2 == 0) ? 0.34D : -0.34D) * handSign;
                SaoPolygonShardManager.spawnRibbonShatter(
                        basePos.add(fwd.scale(dist)).add(right.scale(lat)).add(0.0D, 0.24D, 0.0D),
                        (s % 2 == 0) ? 0xF97316 : 0xFFFBEB, 0.68F);
            }
        }
    }

    private static void tickIronBreakerFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Tempered steel-silver & forge-amber tangential sparks flying off the live 2H blade across both X-cleave strokes
        if (elapsedSec >= 0.30F && elapsedSec <= 0.84F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.22D, 0.0D).add(fwd.scale(1.45D));
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 sweepDir = (elapsedSec < 0.56F ? right.scale(-1.0D) : right).add(0.0D, -0.38D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, sweepDir, 0xFFFFFF, 0x94A3B8, 5, 0.21F);
            SaoPolygonShardManager.spawnStarDustMote(tip, (state.phaseTick % 4 == 1) ? 0xF59E0B : 0xCBD5E1, 0.98F, 11);
        }
        // Two spaced steel-silver Afterimages tracing Stroke 1 (0.36s) and Stroke 2 (0.62s)
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x94A3B8, 2, 0.30D, 0.46F, 280L);
        }
        if (elapsedSec >= 0.62F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xCBD5E1, 2, 0.30D, 0.52F, 300L);
        }
        Vec3 crossCenter = basePos.add(0.0D, 1.44D, 0.0D).add(fwd.scale(2.15D));
        // Beat 1: Hit 1 @ t=5 (0.50s) armor-crack spark flash
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            spawnLodestoneBurst(level, lodestoneLoaded, crossCenter, 0xFFFFFF, 0x94A3B8, 16, 0.25F);
            SaoPolygonShardManager.spawnImpactBurst(crossCenter, 0xCBD5E1, 0.72F, 9);
            SaoLodestoneFx.triggerTieredScreenshake(crossCenter, 2, 0.36F);
        }
        // Beat 2: Hit 2 @ t=10 (0.75s) full X armor-shatter climax with anvil-gold flash
        if (elapsedSec >= 0.73F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            SaoLodestoneFx.spawnActivationStarFlare(level, crossCenter, 0xFFFFFF, 0xF59E0B);
            spawnLodestoneBurst(level, lodestoneLoaded, crossCenter, 0xF8FAFC, 0x94A3B8, 24, 0.30F);
            SaoPolygonShardManager.spawnImpactBurst(crossCenter, 0xE2E8F0, 0.84F, 12);
            SaoPolygonShardManager.spawnImpactBurst(crossCenter, 0xF59E0B, 0.68F, 7);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(crossCenter, 0.54F, 225L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.24F, 0.20F, 175L);
            SaoLodestoneFx.triggerTieredScreenshake(crossCenter, 3, 0.58F);
        }
    }

    private static void tickIronBreakerPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.98F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.32D));
            double[] tilts = {25.0, -26.0};
            for (int arm = 0; arm < 2; arm++) {
                double rad = Math.toRadians(tilts[arm]);
                Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
                for (int s = 0; s < 10; s++) {
                    double ang = Mth.lerp(s / 9.0D, Math.toRadians(-108.0), Math.toRadians(108.0));
                    Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                    int col = (s % 4 == 0) ? 0xF59E0B : ((s % 2 == 0) ? 0xE2E8F0 : 0x94A3B8);
                    SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(arm == 0 ? 3.06D : 3.14D)), col, 0.70F);
                }
            }
        }
    }

    private static void tickBackRushFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // High-speed flanking wind-rush streaks & trailing embers across the curved blindside rush
        if (elapsedSec >= 0.25F && elapsedSec <= 0.56F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCometSonicStreak(level, chest.add(fwd.scale(0.35D)), fwd, 0xFFF7ED, 0xF97316, 4);
        }
        if (elapsedSec >= 0.34F && elapsedSec <= 0.74F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.55D));
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, right.scale(-1.0D).add(0.0D, 0.34D, 0.0D).normalize(),
                    0xFFF7ED, 0xF97316, 5, 0.22F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xFB923C, 1.00F, 11);
        }
        // Two spaced blaze-orange Afterimage ghosts tracing the right-flank blindside arc
        if (elapsedSec >= 0.31F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF97316, 2, 0.34D, 0.48F, 300L);
        }
        if (elapsedSec >= 0.45F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFB923C, 2, 0.34D, 0.54F, 320L);
        }
        // Climax beat right at t=6 (0.55s) blindside cleave release
        if (elapsedSec >= 0.53F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 hitOrigin = basePos.add(0.0D, 1.34D, 0.0D).add(fwd.scale(2.25D));
            SaoLodestoneFx.spawnActivationStarFlare(level, hitOrigin, 0xFFF7ED, 0xF97316);
            spawnLodestoneBurst(level, lodestoneLoaded, hitOrigin, 0xFFF7ED, 0xF97316, 22, 0.29F);
            SaoPolygonShardManager.spawnImpactBurst(hitOrigin, 0xF97316, 0.84F, 12);
            SaoPolygonShardManager.spawnImpactBurst(hitOrigin, 0xFED7AA, 0.68F, 6);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(hitOrigin, 0.54F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.24F, 0.20F, 175L);
            SaoLodestoneFx.triggerTieredScreenshake(hitOrigin, 3, 0.58F);
        }
    }

    private static void tickBackRushPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.92F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(-19.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.34D, 0.0D).add(fwd.scale(0.34D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(130.0), Math.toRadians(-130.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFF7ED : ((s % 2 == 0) ? 0xF97316 : 0xFB923C);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.36D)), col, 0.72F);
            }
        }
    }

    private static void tickCalamityCrusherFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Crimson calamity embers trailing the live 2H greatsword across the 360° spin & Jodan smash
        if (elapsedSec >= 0.35F && elapsedSec <= 1.12F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, elapsedSec >= 0.74F ? 0.75D : 0.0D, 0.0D).add(fwd.scale(1.10D));
            Vec3 dir = elapsedSec < 0.74F ? fwd : new Vec3(0.0D, elapsedSec < 0.88F ? 0.95D : -1.0D, 0.0D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, dir, 0xFEF08A, 0xFF2400, 5, 0.23F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xFF2400, 1.05F, 12);
        }
        // Two spaced crimson Afterimages tracing the 360° spin (0.48s) and Jodan plunge (0.90s)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF2400, 2, 0.32D, 0.48F, 320L);
        }
        if (elapsedSec >= 0.90F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC2626, 2, 0.32D, 0.54F, 340L);
        }
        // Beat 1: Hit 1 @ t=7 (0.70s) 360° centrifugal cleave flash (no ground slam burst!)
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 spinPos = basePos.add(0.0D, 1.14D, 0.0D);
            spawnLodestoneBurst(level, lodestoneLoaded, spinPos, 0xFEF08A, 0xFF2400, 18, 0.26F);
            SaoPolygonShardManager.spawnImpactBurst(spinPos, 0xFF2400, 0.82F, 12);
            SaoLodestoneFx.triggerTieredScreenshake(spinPos, 2, 0.38F);
        }
        // Beat 2: Hit 2 @ t=14 (1.05s) ground-synced Calamity crater climax (§2.5)
        if (elapsedSec >= 1.03F && (state.vfxBeatMask & 8) == 0) {
            Vec3 groundImpact = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.50D)).add(0.0D, 0.16D, 0.0D));
            if (groundImpact != null) {
                state.vfxBeatMask |= 8;
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.48D, 0.0D), 0xFEF08A, 0xFF2400);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact.add(0.0D, 0.20D, 0.0D), 0xFFFBEB, 0xFF2400, 26, 0.32F);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.24D, 0.0D), 0xFF2400, 0.92F, 16);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.34D, 0.0D), 0xFEF08A, 0.72F, 8);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(groundImpact.add(0.0D, 0.60D, 0.0D), 0.62F, 250L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, -0.28F, 0.24F, 185L);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.66F);
            }
        }
    }

    private static void tickCalamityCrusherPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.40F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(84.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(116.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.32D)),
                        (s % 3 == 0) ? 0xFEF08A : ((s % 2 == 0) ? 0xFF2400 : 0xDC2626), 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.50D)).add(0.0D, 0.22D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.45D, 0.0D, Math.sin(ang) * 3.45D),
                        (s % 3 == 0) ? 0xFEF08A : 0xFF2400, 0.72F);
            }
        }
    }

    private static void tickDemonicRoarFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Abyssal indigo-cyan embers trailing the live 2H Zanbatou across Earth-Rend (0.38..0.64s) & Wave Release (0.68..0.88s)
        if (elapsedSec >= 0.38F && elapsedSec <= 0.88F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.20D));
            Vec3 dir = elapsedSec < 0.65F ? new Vec3(fwd.x * 0.45D, -0.89D, fwd.z * 0.45D).normalize() : fwd;
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, dir, 0x38BDF8, 0x6366F1, 5, 0.23F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0x6366F1, 1.02F, 11);
        }
        // Dual spaced Gleam Eyes boss Afterimages tracing Earth-Rend (0.48s) and Wave Release windup (0.74s)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x6366F1, 2, 0.30D, 0.46F, 300L);
        }
        if (elapsedSec >= 0.74F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x38BDF8, 2, 0.30D, 0.52F, 320L);
        }
        // Beat 1: Hit 1 @ t=5 (0.60s) ground-synced Earth-Rend impact (§2.5)
        if (elapsedSec >= 0.58F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 cand = basePos.add(fwd.scale(2.35D)).add(0.0D, 0.16D, 0.0D);
            Vec3 surf = SkillGroundSurface.sample(level, cand);
            Vec3 impact = surf != null ? surf : cand;
            if (surf != null) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        surf.x, surf.y, surf.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, surf, 6, 2.05D, null, null);
            }
            spawnLodestoneBurst(level, lodestoneLoaded, impact.add(0.0D, 0.18D, 0.0D), 0xE0E7FF, 0x6366F1, 20, 0.27F);
            SaoPolygonShardManager.spawnImpactBurst(impact.add(0.0D, 0.22D, 0.0D), 0x6366F1, 0.85F, 14);
            SaoLodestoneFx.triggerTieredScreenshake(impact, 2, 0.44F);
        }
        // Beat 2: Hit 2 @ t=9 (0.80s) Zanbatou Wave Release climax + AirDistortion + ChromaticPulse + calibrated shake (removed 30.0F!)
        if (elapsedSec >= 0.79F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 releasePos = basePos.add(0.0D, 1.34D, 0.0D).add(fwd.scale(1.65D));
            SaoLodestoneFx.spawnActivationStarFlare(level, releasePos, 0xFFFFFF, 0x38BDF8);
            SaoLodestoneFx.spawnCometSonicStreak(level, releasePos, fwd, 0x38BDF8, 0x6366F1, 14);
            spawnLodestoneBurst(level, lodestoneLoaded, releasePos, 0xFFFFFF, 0x6366F1, 26, 0.30F);
            SaoPolygonShardManager.spawnImpactBurst(releasePos, 0x38BDF8, 0.90F, 16);
            SaoPolygonShardManager.spawnImpactBurst(releasePos, 0x6366F1, 0.74F, 10);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(releasePos, 0.60F, 250L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.26F, 0.24F, 185L);
            SaoLodestoneFx.triggerTieredScreenshake(releasePos, 3, 0.64F);
        }
    }

    private static void tickDemonicRoarPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.22F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(19.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.48D, 0.0D).add(fwd.scale(0.42D));
            for (int s = 0; s < 14; s++) {
                double ang = Mth.lerp(s / 13.0D, Math.toRadians(-128.0), Math.toRadians(128.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0x38BDF8 : 0x6366F1);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.40D)), col, 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.35D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 8; s++) {
                double ang = (Math.PI * 2.0D * s) / 8.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.25D, 0.0D, Math.sin(ang) * 3.25D),
                        (s % 2 == 0) ? 0xE0E7FF : 0x6366F1, 0.70F);
            }
        }
    }

    private static void tickDragonRoarFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Twin Crimson-Orange (#FF2400) & Azure (#00BFFF) dragon-flame embers trailing live Tyrant Dragon greatsword (0.40..0.78s)
        if (elapsedSec >= 0.40F && elapsedSec <= 0.78F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.25D));
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 sweepTang = right.scale(-0.92D).add(0.0D, -0.31D, 0.0D).add(fwd.scale(0.24D)).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, sweepTang, 0x00BFFF, 0xFF2400, 6, 0.24F);
            SaoPolygonShardManager.spawnStarDustMote(tip, (state.phaseTick % 4 == 1) ? 0xFF2400 : 0x00BFFF, 1.06F, 11);
        }
        // Dual Tyrant Dragon Afterimages across the +18° cleave (0.48s crimson, 0.60s azure)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF2400, 2, 0.28D, 0.48F, 310L);
        }
        if (elapsedSec >= 0.60F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x00BFFF, 2, 0.28D, 0.50F, 320L);
        }
        // Primary Hit Tick @ ACT t=4 (0.60s): Dragon Roar cleave & 15m Twin Fire Corridor release (calibrated 0.70F shake, replaces 26.0F!)
        if (elapsedSec >= 0.58F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 releasePos = basePos.add(0.0D, 1.28D, 0.0D).add(fwd.scale(2.15D));
            SaoLodestoneFx.spawnActivationStarFlare(level, releasePos, 0xFFFFFF, 0xFF2400);
            SaoLodestoneFx.spawnCometSonicStreak(level, releasePos, fwd, 0x00BFFF, 0xFF2400, 14);
            spawnLodestoneBurst(level, lodestoneLoaded, releasePos, 0x00BFFF, 0xFF2400, 24, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(releasePos, 0xFF2400, 0.88F, 14);
            SaoPolygonShardManager.spawnImpactBurst(releasePos, 0x00BFFF, 0.76F, 12);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(releasePos, 0.78F, 280L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.58F, -0.30F, 0.28F, 210L);
            SaoLodestoneFx.triggerTieredScreenshake(releasePos, 3, 0.70F);
        }
    }

    private static void tickDragonRoarPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.22F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(18.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.42D, 0.0D).add(fwd.scale(0.36D));
            double minShardY = basePos.y + 0.22D;
            for (int s = 0; s < 14; s++) {
                double ang = Mth.lerp(s / 13.0D, Math.toRadians(128.0), Math.toRadians(-128.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 pt = pivot.add(dir.scale(3.38D));
                if (pt.y < minShardY) pt = new Vec3(pt.x, minShardY, pt.z);
                int col = (s % 4 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFF2400 : 0x00BFFF);
                SaoPolygonShardManager.spawnRibbonShatter(pt, col, 0.76F);
            }
            for (int s = 0; s < 8; s++) {
                double dist = 2.2D + s * 1.35D;
                double lat = ((s % 2 == 0) ? -0.65D : 0.65D);
                Vec3 pt = basePos.add(fwd.scale(dist)).add(right.scale(lat)).add(0.0D, 0.24D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 2 == 0) ? 0xFF4500 : 0x00BFFF, 0.72F);
            }
        }
    }

    private static void tickFullSwingFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        // Bronze-amber Battle Axe tangential sparks sweeping Right -> Left across the heavy haymaker (0.36..0.64s)
        if (elapsedSec >= 0.36F && elapsedSec <= 0.64F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.30D));
            Vec3 sweepTan = right.scale(-0.88D).add(fwd.scale(0.36D)).add(0.0D, -0.22D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, sweepTan, 0xFFFBEB, 0xD97706, 5, 0.22F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xF59E0B, 1.00F, 11);
        }
        // Heavy Battle Axe stride Afterimage at swing launch (0.42s)
        if (elapsedSec >= 0.42F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xD97706, 2, 0.28D, 0.46F, 280L);
        }
        // Impact Climax @ t=6 (0.55s = f33): calibrated shake (0.56F vs old 0.92F), AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.53F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 cutPos = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(2.15D));
            SaoLodestoneFx.spawnActivationStarFlare(level, cutPos, 0xFFFBEB, 0xD97706);
            spawnLodestoneBurst(level, lodestoneLoaded, cutPos, 0xFFFBEB, 0xD97706, 22, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(cutPos, 0xD97706, 0.88F, 14);
            SaoPolygonShardManager.spawnImpactBurst(cutPos, 0xFFFBEB, 0.68F, 8);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPos, 0.52F, 215L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.22F, 0.20F, 165L);
            SaoLodestoneFx.triggerTieredScreenshake(cutPos, 2, 0.56F);
        }
    }

    private static void tickFullSwingPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.88F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(15.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.38D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(128.0), Math.toRadians(-128.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xF59E0B : 0xD97706);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.36D)), col, 0.72F);
            }
        }
    }

    private static void tickBrutalCleaveFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Crimson executioner embers trailing the live 2H cleaver across the +53° diagonal chop (0.42..0.72s)
        if (elapsedSec >= 0.42F && elapsedSec <= 0.72F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.45D, 0.0D).add(fwd.scale(1.10D));
            Vec3 chopDir = new Vec3(fwd.x * 0.48D, -0.88D, fwd.z * 0.48D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, chopDir, 0xFEE2E2, 0xDC2626, 5, 0.23F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xDC2626, 1.04F, 11);
        }
        // Heavy crimson Cleaver Axe stride Afterimage during downward drop (0.48s)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC2626, 2, 0.30D, 0.48F, 300L);
        }
        // Ground-Synced Impact Climax @ t=7 (0.65s = f39, §2.5): calibrated shake (0.58F vs old 20.0F+20.0F!), AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.64F && (state.vfxBeatMask & 2) == 0) {
            Vec3 groundImpact = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.15D)).add(0.0D, 0.16D, 0.0D));
            if (groundImpact != null) {
                state.vfxBeatMask |= 2;
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 6, 2.05D, null, null);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.42D, 0.0D), 0xFEE2E2, 0xDC2626);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact.add(0.0D, 0.20D, 0.0D), 0xFEE2E2, 0xDC2626, 22, 0.28F);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.24D, 0.0D), 0xDC2626, 0.88F, 14);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.32D, 0.0D), 0xFEE2E2, 0.68F, 8);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.50D, 0.0D), 0.56F, 225L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.44F, -0.24F, 0.22F, 175L);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 2, 0.58F);
            }
        }
    }

    private static void tickBrutalCleavePostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.04F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(53.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(114.0), Math.toRadians(-18.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFEE2E2 : ((s % 2 == 0) ? 0xEF4444 : 0xDC2626);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.28D)), col, 0.72F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.15D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 8; s++) {
                double ang = (Math.PI * 2.0D * s) / 8.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 2.95D, 0.0D, Math.sin(ang) * 2.95D),
                        (s % 2 == 0) ? 0xFEE2E2 : 0xDC2626, 0.70F);
            }
        }
    }

    private static void tickMightyBlowFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Bronze-copper & forge-amber embers trailing the live 2H battle-axe across the +84° vault slam (0.44..0.76s)
        if (elapsedSec >= 0.44F && elapsedSec <= 0.76F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.55D, 0.0D).add(fwd.scale(1.05D));
            Vec3 plungeDir = new Vec3(fwd.x * 0.34D, -0.94D, fwd.z * 0.34D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, plungeDir, 0xFFFBEB, 0xB45309, 5, 0.24F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xF59E0B, 1.06F, 11);
        }
        // Athletic Battle-Axe vault Afterimage near zenith before downward plunge (0.46s)
        if (elapsedSec >= 0.46F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xB45309, 2, 0.32D, 0.50F, 310L);
        }
        // Ground-Synced Crater Impact Climax @ t=8 (0.70s = f42, §2.5): calibrated shake (0.62F vs old 20.0F!), AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 2) == 0) {
            Vec3 groundImpact = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.35D)).add(0.0D, 0.16D, 0.0D));
            if (groundImpact != null) {
                state.vfxBeatMask |= 2;
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 8, 2.25D, null, null);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.44D, 0.0D), 0xFFFBEB, 0xF59E0B);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact.add(0.0D, 0.22D, 0.0D), 0xFFFBEB, 0xB45309, 24, 0.29F);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.24D, 0.0D), 0xB45309, 0.90F, 14);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.34D, 0.0D), 0xFDE68A, 0.70F, 8);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.52D, 0.0D), 0.58F, 240L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.46F, -0.26F, 0.22F, 180L);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 2, 0.62F);
            }
        }
    }

    private static void tickMightyBlowPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.04F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(84.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xF59E0B : 0xB45309);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.30D)), col, 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.35D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 8; s++) {
                double ang = (Math.PI * 2.0D * s) / 8.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.10D, 0.0D, Math.sin(ang) * 3.10D),
                        (s % 2 == 0) ? 0xFDE68A : 0xB45309, 0.72F);
            }
        }
    }

    private static void tickRiftCleaverFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Crimson rift-cleaver embers trailing the live 2H blade across the +76° vault dive (0.54..0.86s)
        if (elapsedSec >= 0.54F && elapsedSec <= 0.86F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.55D, 0.0D).add(fwd.scale(1.10D));
            Vec3 diveDir = new Vec3(fwd.x * 0.38D, -0.92D, fwd.z * 0.38D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, diveDir, 0xFEE2E2, 0xDC2626, 6, 0.24F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xDC2626, 1.08F, 12);
        }
        // Vault zenith crimson Afterimage right before +76° earth-splitting dive (0.55s)
        if (elapsedSec >= 0.55F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC2626, 2, 0.34D, 0.50F, 320L);
        }
        // Ground-Synced Rift Split Climax @ t=9 (0.80s = f48, §2.5): calibrated shake (0.64F vs old 20.0F!), forward rift dust, AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 2) == 0) {
            Vec3 groundImpact = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.55D)).add(0.0D, 0.16D, 0.0D));
            if (groundImpact != null) {
                state.vfxBeatMask |= 2;
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 8, 2.30D, null, null);
                for (int step = 1; step <= 4; step++) {
                    Vec3 riftPt = SkillGroundSurface.sample(level, basePos.add(fwd.scale(1.8D + step * 1.45D)).add(0.0D, 0.16D, 0.0D));
                    if (riftPt != null) {
                        ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "epicfight:dust_expansive",
                                riftPt.x, riftPt.y, riftPt.z, 0.0D, 0.16D, 0.0D);
                        SaoLodestoneFx.spawnTangentialSlashSparks(level, riftPt.add(0.0D, 0.18D, 0.0D),
                                new Vec3(fwd.x * 0.4D, 0.9D, fwd.z * 0.4D).normalize(), 0xFEE2E2, 0xDC2626, 3, 0.22F);
                    }
                }
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.46D, 0.0D), 0xFEE2E2, 0xDC2626);
                spawnLodestoneBurst(level, lodestoneLoaded, groundImpact.add(0.0D, 0.22D, 0.0D), 0xFEE2E2, 0xDC2626, 26, 0.29F);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.24D, 0.0D), 0xDC2626, 0.92F, 14);
                SaoPolygonShardManager.spawnImpactBurst(groundImpact.add(0.0D, 0.34D, 0.0D), 0xFEE2E2, 0.72F, 8);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.54D, 0.0D), 0.60F, 250L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.46F, -0.26F, 0.24F, 185L);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 2, 0.64F);
            }
        }
    }

    private static void tickRiftCleaverPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.20F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(76.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFEE2E2 : ((s % 2 == 0) ? 0xEF4444 : 0xDC2626);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.34D)), col, 0.74F);
            }
            for (int s = 0; s < 10; s++) {
                double dist = Mth.lerp(s / 9.0D, 1.5D, 8.4D);
                double lateral = ((s % 2 == 0) ? 0.28D : -0.28D) * handSign;
                Vec3 riftPt = basePos.add(fwd.scale(dist)).add(right.scale(lateral)).add(0.0D, 0.22D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(riftPt, (s % 2 == 0) ? 0xFEE2E2 : 0xB91C1C, 0.74F);
            }
        }
    }

    private static void tickWhirlwindFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Continuous emerald wind-gale embers orbiting the live 2H battle-axe tip across 720° double spin (0.25..0.95s)
        if (elapsedSec >= 0.25F && elapsedSec <= 0.95F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            double ang = (elapsedSec - 0.25F) * 18.0D;
            Vec3 tang = new Vec3(-Math.sin(ang), 0.14D, Math.cos(ang)).normalize();
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(Math.cos(ang) * 1.45D, 0.05D, Math.sin(ang) * 1.45D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, tang, 0xECFDF5, 0x10B981, 5, 0.22F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0x6EE7B7, 1.02F, 10);
        }
        // 4 rotational emerald gale Afterimages across Rev 1 & Rev 2 (0.32s, 0.48s, 0.64s, 0.79s)
        if (elapsedSec >= 0.32F && elapsedSec <= 0.84F && state.phaseTick % 3 == 1) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x10B981, 4, 0.26D, 0.44F, 280L);
        }
        // Hit 1 Rev 1 Waist Gale Beat @ t=5 (0.50s = f30): crisp emerald gust + Tier-1 micro-shake (0.34F)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 center1 = basePos.add(0.0D, 1.06D, 0.0D);
            spawnRadialGroundDust(level, basePos.add(0.0D, 0.14D, 0.0D), 4, 2.05D, null, null);
            spawnLodestoneBurst(level, lodestoneLoaded, center1, 0xECFDF5, 0x10B981, 14, 0.24F);
            SaoLodestoneFx.triggerTieredScreenshake(center1, 1, 0.34F);
        }
        // Hit 2 Rev 2 Cyclone Finisher Beat @ t=11 (0.80s = f48): calibrated shake (0.58F), radial dust, AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 center2 = basePos.add(0.0D, 1.24D, 0.0D);
            spawnRadialGroundDust(level, basePos.add(0.0D, 0.14D, 0.0D), 8, 2.55D, null, null);
            SaoLodestoneFx.spawnActivationStarFlare(level, center2, 0xFFFFFF, 0x10B981);
            spawnLodestoneBurst(level, lodestoneLoaded, center2, 0xFFFFFF, 0x10B981, 24, 0.27F);
            SaoPolygonShardManager.spawnImpactBurst(center2, 0x10B981, 0.86F, 14);
            SaoPolygonShardManager.spawnImpactBurst(center2.add(0.0D, 0.16D, 0.0D), 0xECFDF5, 0.68F, 8);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(center2, 0.56F, 235L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.22F, 0.20F, 175L);
            SaoLodestoneFx.triggerTieredScreenshake(center2, 2, 0.58F);
        }
    }

    private static void tickWhirlwindPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.06F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            for (int s = 0; s < 10; s++) {
                double ang = (Math.PI * 2.0D * s) / 10.0D;
                SaoPolygonShardManager.spawnRibbonShatter(
                        basePos.add(Math.cos(ang) * 3.18D, 1.06D, Math.sin(ang) * 3.18D),
                        (s % 2 == 0) ? 0xA7F3D0 : 0x10B981, 0.68F);
            }
            for (int s = 0; s < 10; s++) {
                double ang = (Math.PI * 2.0D * s) / 10.0D + 0.31D;
                SaoPolygonShardManager.spawnRibbonShatter(
                        basePos.add(Math.cos(ang) * 3.40D, 1.28D, Math.sin(ang) * 3.40D),
                        (s % 2 == 0) ? 0xECFDF5 : 0x34D399, 0.72F);
            }
        }
    }

    private static void tickRagingStormFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Continuous molten-amber tempest sparks orbiting the live 2H battle-axe tip across 1080° 4-beat storm (0.25..1.05s)
        if (elapsedSec >= 0.25F && elapsedSec <= 1.05F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            double ang = (elapsedSec - 0.25F) * 23.0D;
            Vec3 tang = new Vec3(-Math.sin(ang), 0.16D, Math.cos(ang)).normalize();
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(Math.cos(ang) * 1.50D, 0.08D, Math.sin(ang) * 1.50D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, tang, 0xFFFBEB, 0xF59E0B, 6, 0.23F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xEA580C, 1.05F, 11);
        }
        // 5 rotational molten-amber tempest Afterimages across the 1080° storm
        if (elapsedSec >= 0.30F && elapsedSec <= 0.98F && state.phaseTick % 3 == 1) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF59E0B, 5, 0.25D, 0.45F, 280L);
        }
        // Hit 1 @ t=3 (0.40s = f24): low-waist amber vortex pulse (0.26F)
        if (elapsedSec >= 0.38F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 c1 = basePos.add(0.0D, 1.02D, 0.0D);
            spawnLodestoneBurst(level, lodestoneLoaded, c1, 0xFFFBEB, 0xF59E0B, 12, 0.22F);
            SaoLodestoneFx.triggerTieredScreenshake(c1, 1, 0.26F);
        }
        // Hit 2 @ t=7 (0.60s = f36): mid-torso tempest surge (0.32F)
        if (elapsedSec >= 0.58F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 c2 = basePos.add(0.0D, 1.20D, 0.0D);
            spawnRadialGroundDust(level, basePos.add(0.0D, 0.14D, 0.0D), 4, 2.15D, null, null);
            spawnLodestoneBurst(level, lodestoneLoaded, c2, 0xFFFBEB, 0xF59E0B, 14, 0.24F);
            SaoLodestoneFx.triggerTieredScreenshake(c2, 1, 0.32F);
        }
        // Hit 3 @ t=11 (0.80s = f48): upper chest storm gale (0.38F)
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 c3 = basePos.add(0.0D, 1.32D, 0.0D);
            spawnRadialGroundDust(level, basePos.add(0.0D, 0.14D, 0.0D), 6, 2.35D, null, null);
            spawnLodestoneBurst(level, lodestoneLoaded, c3, 0xFFFBEB, 0xEA580C, 16, 0.26F);
            SaoLodestoneFx.triggerTieredScreenshake(c3, 1, 0.38F);
        }
        // Hit 4 Finisher @ t=15 (1.00s = f60): roaring tempest detonation (0.62F), AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.98F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 c4 = basePos.add(0.0D, 1.36D, 0.0D);
            spawnRadialGroundDust(level, basePos.add(0.0D, 0.14D, 0.0D), 8, 2.75D, null, null);
            SaoLodestoneFx.spawnActivationStarFlare(level, c4, 0xFFFFFF, 0xF59E0B);
            spawnLodestoneBurst(level, lodestoneLoaded, c4, 0xFFFBEB, 0xEA580C, 26, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(c4, 0xF59E0B, 0.90F, 14);
            SaoPolygonShardManager.spawnImpactBurst(c4.add(0.0D, 0.16D, 0.0D), 0xFFFBEB, 0.72F, 8);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(c4, 0.60F, 250L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.22F, 180L);
            SaoLodestoneFx.triggerTieredScreenshake(c4, 2, 0.62F);
        }
    }

    private static void tickRagingStormPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.14F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double[] ys = {1.02D, 1.20D, 1.38D};
            double[] rs = {3.18D, 3.38D, 3.54D};
            for (int tier = 0; tier < 3; tier++) {
                for (int s = 0; s < 8; s++) {
                    double ang = (Math.PI * 2.0D * s) / 8.0D + tier * 0.35D;
                    int col = (s % 3 == 0) ? 0xFFFBEB : ((tier == 2) ? 0xEA580C : 0xF59E0B);
                    SaoPolygonShardManager.spawnRibbonShatter(
                            basePos.add(Math.cos(ang) * rs[tier], ys[tier], Math.sin(ang) * rs[tier]),
                            col, 0.72F);
                }
            }
        }
    }

    private static void tickEarthShakerFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Volcanic seismic embers trailing the live 2H battle-axe across both quake slams (0.50..0.96s)
        if (elapsedSec >= 0.50F && elapsedSec <= 0.96F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(0.0D, 0.45D, 0.0D).add(fwd.scale(1.10D));
            Vec3 slamDir = new Vec3(fwd.x * 0.36D, -0.93D, fwd.z * 0.36D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, slamDir, 0xFFF7ED, 0xEA580C, 6, 0.24F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xFF6B00, 1.06F, 11);
        }
        // Two heavy seismic Afterimages on Beat 1 descent (0.52s) & Beat 2 rebound hoist (0.78s)
        if (elapsedSec >= 0.52F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xEA580C, 2, 0.30D, 0.46F, 290L);
        }
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF6B00, 2, 0.30D, 0.50F, 310L);
        }
        // Beat 1 First Quake Touchdown @ t=7 (0.70s = f42): ground-synced tremor dust + burst + Tier-1 shake (0.40F)
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            Vec3 imp1 = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.25D)).add(0.0D, 0.16D, 0.0D));
            if (imp1 != null) {
                state.vfxBeatMask |= 4;
                spawnRadialGroundDust(level, imp1, 6, 1.95D, null, null);
                spawnLodestoneBurst(level, lodestoneLoaded, imp1.add(0.0D, 0.20D, 0.0D), 0xFFF7ED, 0xEA580C, 16, 0.25F);
                SaoPolygonShardManager.spawnImpactBurst(imp1.add(0.0D, 0.22D, 0.0D), 0xEA580C, 0.78F, 10);
                SaoLodestoneFx.triggerTieredScreenshake(imp1, 1, 0.40F);
            }
        }
        // Beat 2 Cataclysmic Seismic Finisher @ t=11 (0.90s = f54, §2.5): calibrated shake (0.66F vs old 24.0F!), AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.88F && (state.vfxBeatMask & 8) == 0) {
            Vec3 imp2 = SkillGroundSurface.sample(level, basePos.add(fwd.scale(2.65D)).add(0.0D, 0.16D, 0.0D));
            if (imp2 != null) {
                state.vfxBeatMask |= 8;
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        imp2.x, imp2.y, imp2.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, imp2, 10, 2.55D, null, null);
                SaoLodestoneFx.spawnActivationStarFlare(level, imp2.add(0.0D, 0.46D, 0.0D), 0xFFFBEB, 0xEA580C);
                spawnLodestoneBurst(level, lodestoneLoaded, imp2.add(0.0D, 0.24D, 0.0D), 0xFFF7ED, 0xEA580C, 26, 0.30F);
                SaoPolygonShardManager.spawnImpactBurst(imp2.add(0.0D, 0.26D, 0.0D), 0xEA580C, 0.94F, 14);
                SaoPolygonShardManager.spawnImpactBurst(imp2.add(0.0D, 0.36D, 0.0D), 0xFFFBEB, 0.74F, 8);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        imp2.add(0.0D, 0.54D, 0.0D), 0.62F, 255L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.48F, -0.26F, 0.24F, 185L);
                SaoLodestoneFx.triggerTieredScreenshake(imp2, 2, 0.66F);
            }
        }
    }

    private static void tickEarthShakerPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.18F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(83.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.38D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xFF6B00 : 0xEA580C);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.34D)), col, 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.65D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.35D, 0.0D, Math.sin(ang) * 3.35D),
                        (s % 2 == 0) ? 0xFFF7ED : 0xEA580C, 0.74F);
            }
        }
    }

    private static void tickSkullSplitterFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.95D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFF7ED, 0xFF4500);
        }
        // Sky-vault launch & zenith Afterimages (0.48s ascent, 0.74s zenith plunge)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF4500, 2, 0.65D, 0.44F, 340L);
        }
        if (elapsedSec >= 0.74F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFDBA74, 2, 0.75D, 0.50F, 380L);
        }
        // Molten ember sparks trailing overhead battle-axe during sky-vault & vertical dive (0.42..0.95s)
        if (elapsedSec >= 0.42F && elapsedSec <= 0.95F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, new Vec3(fwd.x, -0.55D, fwd.z).normalize(),
                    0xFFF7ED, 0xFF4500, 5, 0.21F);
        }
        // Ground-synced crown-cracking touchdown @ t=12 = 0.95s (replaces monster 24.0F shake!)
        if (elapsedSec >= 0.93F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 groundCandidate = basePos.add(fwd.scale(2.65D)).add(0.0D, 0.14D, 0.0D);
            Vec3 groundImpact = SkillGroundSurface.sample(level, groundCandidate);
            if (groundImpact != null) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 12, 2.55D, null, null);
                SaoLodestoneFx.spawnImpactBurst(level, groundImpact.add(0.0D, 0.18D, 0.0D), 0xFFF7ED, 0xFF4500, 24, 0.26F);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.34D, 0.0D), 0xFFFFFF, 0xFF4500);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.68F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.56D, 0.0D), 0.64F, 265L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.50F, -0.28F, 0.26F, 195L);
                addLodestoneShake(lodestoneLoaded, groundImpact, 12, 0.68F);
            }
        }
    }

    private static void tickSkullSplitterPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.36F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(88.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.58D, 0.0D).add(fwd.scale(0.38D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(120.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFF7ED : ((s % 2 == 0) ? 0xFDBA74 : 0xFF4500);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.38D)), col, 0.76F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.65D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double tFrac = s / 11.0D;
                double lateral = ((s % 2 == 0) ? 1.0D : -1.0D) * (0.45D + 0.55D * Math.sin(tFrac * Math.PI));
                Vec3 pt = crater.add(fwd.scale(tFrac * 4.2D - 0.6D)).add(right.scale(lateral));
                SaoPolygonShardManager.spawnRibbonShatter(pt, (s % 2 == 0) ? 0xFFF7ED : 0xFF4500, 0.76F);
            }
        }
    }

    private static void tickLaughingExecutionFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.95D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFECACA, 0x8B0000);
        }
        // Two sinister blood-crimson predator Afterimages along the 4.70b pass-through dash (0.28s & 0.39s)
        if (elapsedSec >= 0.28F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x8B0000, 2, 0.70D, 0.44F, 310L);
        }
        if (elapsedSec >= 0.39F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC143C, 2, 0.80D, 0.50F, 340L);
        }
        // Blood-crimson comet streaks & tangential sparks during pass-through cleave surge (0.26..0.52s)
        if (elapsedSec >= 0.26F && elapsedSec <= 0.52F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCometSonicStreak(level, chest.add(fwd.scale(0.75D)), fwd, 0xFECACA, 0x8B0000, 3);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, fwd, 0xFECACA, 0xDC143C, 4, 0.19F);
        }
        // Execution cleave climax @ t=3 = 0.40s (replaces monster 18.0F shake!)
        if (elapsedSec >= 0.39F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 burstPt = basePos.add(0.0D, 1.38D, 0.0D).add(fwd.scale(2.15D));
            SaoLodestoneFx.spawnImpactBurst(level, burstPt, 0xFECACA, 0x8B0000, 20, 0.23F);
            SaoLodestoneFx.spawnActivationStarFlare(level, burstPt, 0xFFFFFF, 0xDC143C);
            SaoLodestoneFx.triggerTieredScreenshake(burstPt, 2, 0.58F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                    burstPt, 0.56F, 225L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                    0.46F, -0.32F, 0.16F, 180L);
            addLodestoneShake(lodestoneLoaded, burstPt, 10, 0.58F);
        }
    }

    private static void tickLaughingExecutionPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.86F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(28.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.68D, 0.0D).add(fwd.scale(0.34D));
            for (int s = 0; s < 20; s++) {
                double ang = Mth.lerp(s / 19.0D, Math.toRadians(-118.0), Math.toRadians(112.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFECACA : ((s % 2 == 0) ? 0xDC143C : 0x8B0000);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.00D)), col, 0.72F);
            }
        }
    }

    private static void tickGrandGorgeFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Server-synced ground impact skill (usesServerGroundImpact == true):
        // Active phase emits activation flare, 2 titan vault Afterimages, and trailing molten embers;
        // crater detonation, AirDistortion, ChromaticPulse & calibrated shake fire strictly on GRAND_GORGE_IMPACT packet in spawnGrandGorgeImpact()
        Vec3 bladeTip = chest.add(fwd.scale(0.95D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFEF3C7, 0xEA580C);
        }
        if (elapsedSec >= 0.44F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xEA580C, 2, 0.70D, 0.46F, 340L);
        }
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF97316, 2, 0.75D, 0.52F, 380L);
        }
        if (elapsedSec >= 0.40F && elapsedSec <= 0.90F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, new Vec3(fwd.x, -0.50D, fwd.z).normalize(),
                    0xFEF3C7, 0xEA580C, 5, 0.22F);
        }
    }

    private static void tickGrandGorgePostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.30F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(68.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.58D, 0.0D).add(fwd.scale(0.38D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFEF3C7 : ((s % 2 == 0) ? 0xF97316 : 0xEA580C);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.34D)), col, 0.76F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.55D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.70D, 0.0D, Math.sin(ang) * 3.70D),
                        (s % 2 == 0) ? 0xFEF3C7 : 0xEA580C, 0.76F);
            }
        }
    }

    private static void tickAnvilStrikeFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.92D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFBEB, 0xFF8C00);
        }
        // Two blacksmith forge-vault Afterimages (0.44s ascent, 0.68s overhead zenith)
        if (elapsedSec >= 0.44F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF8C00, 2, 0.65D, 0.44F, 320L);
        }
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF59E0B, 2, 0.72D, 0.50F, 360L);
        }
        // Molten forge sparks trailing overhead sledgehammer during leap & plunge (0.40..0.90s)
        if (elapsedSec >= 0.40F && elapsedSec <= 0.90F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, new Vec3(fwd.x, -0.52D, fwd.z).normalize(),
                    0xFFFBEB, 0xFF8C00, 5, 0.21F);
        }
        // Ground-synced blacksmith anvil impact @ t=11 = 0.90s (replaces monster 24.0F shake!)
        if (elapsedSec >= 0.88F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 groundCandidate = basePos.add(fwd.scale(2.45D)).add(0.0D, 0.14D, 0.0D);
            Vec3 groundImpact = SkillGroundSurface.sample(level, groundCandidate);
            if (groundImpact != null) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 10, 2.35D, null, null);
                SaoLodestoneFx.spawnImpactBurst(level, groundImpact.add(0.0D, 0.18D, 0.0D), 0xFFFBEB, 0xFF8C00, 22, 0.25F);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.34D, 0.0D), 0xFFFFFF, 0xFF8C00);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.66F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.52D, 0.0D), 0.60F, 245L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.46F, -0.24F, 0.26F, 185L);
                addLodestoneShake(lodestoneLoaded, groundImpact, 11, 0.66F);
            }
        }
    }

    private static void tickAnvilStrikePostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.22F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(87.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 10; s++) {
                double ang = Mth.lerp(s / 9.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xF59E0B : 0xFF8C00);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.30D)), col, 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.45D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.25D, 0.0D, Math.sin(ang) * 3.25D),
                        (s % 2 == 0) ? 0xFFFBEB : 0xFF8C00, 0.74F);
            }
        }
    }

    private static void tickLisbethMasterworkFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.94D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFF0F5, 0xFF69B4);
        }
        // Two Lisbeth masterwork crystallite-gold Afterimages (0.44s ascent, 0.68s zenith)
        if (elapsedSec >= 0.44F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 2, 0.68D, 0.46F, 330L);
        }
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF69B4, 2, 0.74D, 0.52F, 370L);
        }
        // Dual forge-gold & crystallite-rose sparks trailing the elevated sledgehammer (0.40..0.90s)
        if (elapsedSec >= 0.40F && elapsedSec <= 0.90F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, new Vec3(fwd.x, -0.50D, fwd.z).normalize(),
                    0xFFF0F5, 0xFF69B4, 5, 0.22F);
        }
        // Ground-synced Crystallite Masterwork detonation @ t=11 = 0.90s (replaces monster 24.0F shake!)
        if (elapsedSec >= 0.88F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 groundCandidate = basePos.add(fwd.scale(2.45D)).add(0.0D, 0.14D, 0.0D);
            Vec3 groundImpact = SkillGroundSurface.sample(level, groundCandidate);
            if (groundImpact != null) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 10, 2.50D, null, null);
                SaoLodestoneFx.spawnImpactBurst(level, groundImpact.add(0.0D, 0.18D, 0.0D), 0xFFF0F5, 0xFF69B4, 24, 0.26F);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.36D, 0.0D), 0xFFFFFF, 0xFFD700);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.68F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.54D, 0.0D), 0.64F, 260L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.50F, -0.26F, 0.24F, 195L);
                addLodestoneShake(lodestoneLoaded, groundImpact, 12, 0.68F);
            }
        }
    }

    private static void tickLisbethMasterworkPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.22F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(75.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.58D, 0.0D).add(fwd.scale(0.38D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFF0F5 : ((s % 2 == 0) ? 0xFFD700 : 0xFF69B4);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.36D)), col, 0.76F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.45D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.55D, 0.0D, Math.sin(ang) * 3.55D),
                        (s % 2 == 0) ? 0xFFD700 : 0xFF69B4, 0.76F);
            }
        }
    }

    private static void tickTremorSlamFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.92D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFBEB, 0xD97706);
        }
        // Two bronze-amber counter-quake Afterimages (0.44s Beat 1 plunge, 0.68s Beat 2 overhead rebound)
        if (elapsedSec >= 0.44F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xD97706, 2, 0.55D, 0.44F, 300L);
        }
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF59E0B, 2, 0.62D, 0.50F, 340L);
        }
        if (elapsedSec >= 0.36F && elapsedSec <= 0.82F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, new Vec3(fwd.x, -0.52D, fwd.z).normalize(),
                    0xFFFBEB, 0xD97706, 5, 0.21F);
        }
        // Beat 1 Ground-Pin Quake @ t=7 = 0.60s
        if (elapsedSec >= 0.58F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 pinCandidate = basePos.add(fwd.scale(2.15D)).add(0.0D, 0.14D, 0.0D);
            Vec3 pinImpact = SkillGroundSurface.sample(level, pinCandidate);
            if (pinImpact != null) {
                spawnRadialGroundDust(level, pinImpact, 7, 1.95D, null, null);
                SaoLodestoneFx.spawnImpactBurst(level, pinImpact.add(0.0D, 0.16D, 0.0D), 0xFFFBEB, 0xD97706, 16, 0.22F);
                SaoLodestoneFx.triggerTieredScreenshake(pinImpact, 2, 0.40F);
                addLodestoneShake(lodestoneLoaded, pinImpact, 8, 0.40F);
            }
        }
        // Beat 2 Pile-Driver Tectonic Detonation @ t=11 = 0.80s (replaces monster 20.0F shake!)
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            Vec3 groundCandidate = basePos.add(fwd.scale(2.45D)).add(0.0D, 0.14D, 0.0D);
            Vec3 groundImpact = SkillGroundSurface.sample(level, groundCandidate);
            if (groundImpact != null) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 10, 2.35D, null, null);
                SaoLodestoneFx.spawnImpactBurst(level, groundImpact.add(0.0D, 0.18D, 0.0D), 0xFFFBEB, 0xD97706, 22, 0.25F);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.34D, 0.0D), 0xFFFFFF, 0xF59E0B);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.64F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.50D, 0.0D), 0.60F, 240L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.46F, -0.22F, 0.24F, 180L);
                addLodestoneShake(lodestoneLoaded, groundImpact, 11, 0.64F);
            }
        }
    }

    private static void tickTremorSlamPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.04F && (state.vfxBeatMask & 32) == 0) {
            state.vfxBeatMask |= 32;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(85.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.56D, 0.0D).add(fwd.scale(0.38D));
            for (int s = 0; s < 10; s++) {
                double ang = Mth.lerp(s / 9.0D, Math.toRadians(118.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xF59E0B : 0xD97706);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.34D)), col, 0.74F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.45D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.30D, 0.0D, Math.sin(ang) * 3.30D),
                        (s % 2 == 0) ? 0xFFFBEB : 0xD97706, 0.74F);
            }
        }
    }

    private static void tickMeteorCrushFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.94D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFBEB, 0xF59E0B);
        }
        // Two solar-amber meteor vault Afterimages (0.40s ascent, 0.60s zenith)
        if (elapsedSec >= 0.40F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF59E0B, 2, 0.66D, 0.46F, 320L);
        }
        if (elapsedSec >= 0.60F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 2, 0.72D, 0.52F, 360L);
        }
        if (elapsedSec >= 0.36F && elapsedSec <= 0.80F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, new Vec3(fwd.x, -0.54D, fwd.z).normalize(),
                    0xFFFBEB, 0xF59E0B, 5, 0.22F);
        }
        // Ground-synced Meteor Crater detonation @ t=10 = 0.80s (replaces monster 24.0F shake!)
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 groundCandidate = basePos.add(fwd.scale(2.50D)).add(0.0D, 0.14D, 0.0D);
            Vec3 groundImpact = SkillGroundSurface.sample(level, groundCandidate);
            if (groundImpact != null) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        groundImpact.x, groundImpact.y, groundImpact.z, 0.0D, 0.0D, 0.0D);
                spawnRadialGroundDust(level, groundImpact, 10, 2.45D, null, null);
                SaoLodestoneFx.spawnImpactBurst(level, groundImpact.add(0.0D, 0.18D, 0.0D), 0xFFFBEB, 0xF59E0B, 24, 0.26F);
                SaoLodestoneFx.spawnActivationStarFlare(level, groundImpact.add(0.0D, 0.36D, 0.0D), 0xFFFFFF, 0xFFD700);
                SaoLodestoneFx.triggerTieredScreenshake(groundImpact, 3, 0.66F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        groundImpact.add(0.0D, 0.54D, 0.0D), 0.62F, 255L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        0.48F, -0.24F, 0.24F, 190L);
                addLodestoneShake(lodestoneLoaded, groundImpact, 11, 0.66F);
            }
        }
    }

    private static void tickMeteorCrushPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.14F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(110.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.58D, 0.0D).add(fwd.scale(0.38D));
            for (int s = 0; s < 12; s++) {
                double ang = Mth.lerp(s / 11.0D, Math.toRadians(120.0), Math.toRadians(-16.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xFFD700 : 0xF59E0B);
                SaoPolygonShardManager.spawnRibbonShatter(pivot.add(dir.scale(3.34D)), col, 0.76F);
            }
            Vec3 crater = basePos.add(fwd.scale(2.50D)).add(0.0D, 0.18D, 0.0D);
            for (int s = 0; s < 12; s++) {
                double ang = (Math.PI * 2.0D * s) / 12.0D;
                SaoPolygonShardManager.spawnRibbonShatter(crater.add(Math.cos(ang) * 3.50D, 0.0D, Math.sin(ang) * 3.50D),
                        (s % 2 == 0) ? 0xFFD700 : 0xF59E0B, 0.76F);
            }
        }
    }

    private static void tickHurricaneFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(1.10D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.88D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFBEB, 0xFFD700);
        }
        // Five spaced solar-gold Afterimages tracing the 1080-deg 3-revolution hammer tornado
        if (elapsedSec >= 0.34F && elapsedSec <= 1.04F && state.phaseTick % 3 == 1) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 5, 0.35D, 0.46F, 300L);
        }
        if (elapsedSec >= 0.32F && elapsedSec <= 1.06F && state.phaseTick % 2 == 1) {
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, right, 0xFFFBEB, 0xFFD700, 5, 0.21F);
        }
        // Beat 1 @ t=4 (0.50s): Rev 1 waist gale pulse
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 c1 = basePos.add(0.0D, 1.06D, 0.0D);
            SaoLodestoneFx.spawnImpactBurst(level, c1, 0xFFFBEB, 0xFFD700, 14, 0.21F);
            SaoLodestoneFx.triggerTieredScreenshake(c1, 1, 0.28F);
        }
        // Beat 2 @ t=9 (0.75s): Rev 2 chest gale pulse
        if (elapsedSec >= 0.73F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 c2 = basePos.add(0.0D, 1.24D, 0.0D);
            SaoLodestoneFx.spawnImpactBurst(level, c2, 0xFFFFFF, 0xFFD700, 16, 0.23F);
            SaoLodestoneFx.triggerTieredScreenshake(c2, 2, 0.36F);
        }
        // Beat 3 Finisher @ t=14 (1.00s): Grand golden hurricane release (replaces monster 20.0F shake!)
        if (elapsedSec >= 0.98F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 c3 = basePos.add(0.0D, 1.38D, 0.0D);
            SaoLodestoneFx.spawnImpactBurst(level, c3, 0xFFFFFF, 0xFFD700, 22, 0.26F);
            SaoLodestoneFx.spawnActivationStarFlare(level, c3, 0xFFFBEB, 0xFFD700);
            SaoLodestoneFx.triggerTieredScreenshake(c3, 3, 0.64F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(c3, 0.62F, 250L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, -0.22F, 0.24F, 185L);
            addLodestoneShake(lodestoneLoaded, c3, 11, 0.64F);
        }
    }

    private static void tickHurricanePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.28F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            double[] tierYs = {1.06D, 1.24D, 1.44D};
            double[] tierRs = {3.28D, 3.48D, 3.66D};
            for (int tier = 0; tier < 3; tier++) {
                Vec3 center = basePos.add(0.0D, tierYs[tier], 0.0D);
                for (int s = 0; s < 8; s++) {
                    double ang = (Math.PI * 2.0D * s) / 8.0D + tier * 0.42D;
                    int col = (s % 3 == 0) ? 0xFFFBEB : ((s % 2 == 0) ? 0xFFD700 : 0xF59E0B);
                    SaoPolygonShardManager.spawnRibbonShatter(
                            center.add(Math.cos(ang) * tierRs[tier], 0.0D, Math.sin(ang) * tierRs[tier]), col, 0.74F);
                }
            }
        }
    }

    private static void tickBloodRoseBloomFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 cutPt = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(2.35D));
        if (state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, cutPt, fwd, 0xFFF1F2, 0xFF1744, 5, 0.20F);
        }
        // 4 Crimson Rose-Cross beats synced 1:1 with ACT hitTicks {3, 6, 10, 13} ({0.50, 0.65, 0.85, 1.00s})
        float[] beats = {0.48F, 0.63F, 0.83F, 0.98F};
        float[] shakes = {0.24F, 0.28F, 0.34F, 0.58F};
        double[] sways = {-0.38D, 0.38D, -0.34D, 0.42D};
        for (int i = 0; i < beats.length; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 beatPt = cutPt.add(right.scale(sways[i])).add(0.0D, i == 3 ? 0.16D : 0.0D, 0.0D);
                if (i == 0 || i == 2 || i == 3) {
                    int ghostCol = (i == 2) ? 0xF43F5E : (i == 3 ? 0xFFF1F2 : 0xFF1744);
                    AfterimageRenderer.tryCaptureSpacedAfterimage(player, ghostCol, 2, 0.28D, i == 3 ? 0.54F : 0.44F, 340L);
                }
                if (i < 3) {
                    SaoLodestoneFx.spawnImpactBurst(level, beatPt, 0xFFF1F2, 0xE11D48, 10 + i * 2, 0.22F);
                    SaoPolygonShardManager.spawnCrimsonRosePetalBurst(beatPt, 1.65F + i * 0.20F, 8, 4);
                    SaoLodestoneFx.triggerTieredScreenshake(beatPt, 1, shakes[i]);
                } else {
                    Vec3 rosePt = basePos.add(0.0D, 0.26D, 0.0D).add(fwd.scale(2.45D));
                    SaoLodestoneFx.spawnActivationStarFlare(level, beatPt, 0xFFF1F2, 0xFF1744);
                    SaoLodestoneFx.spawnImpactBurst(level, beatPt, 0xE0F7FA, 0xFF1744, 22, 0.28F);
                    SaoPolygonShardManager.spawnImpactBurst(beatPt, 0xFF1744, 0.78F, 12);
                    SaoPolygonShardManager.spawnImpactBurst(beatPt, 0xB3E5FC, 0.56F, 6);
                    SaoPolygonShardManager.spawnCrimsonRosePetalBurst(rosePt, 2.85F, 24, 12);
                    SaoLodestoneFx.triggerTieredScreenshake(beatPt, 2, shakes[i]);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(beatPt, 0.54F, 225L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.24F, 0.22F, 175L);
                }
            }
        }
    }

    private static void tickBloodRoseBloomPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Dissolve the blooming 4-petal crimson/frost rose arcs into 22 SAO polygon shards + drifting rose petals at Zanshin fade (1.26s)
        if (elapsedSec >= 1.26F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            Vec3 roseCenter = basePos.add(0.0D, 0.34D, 0.0D).add(fwd.scale(2.45D));
            for (int s = 0; s < 14; s++) {
                double ang = (Math.PI * 2.0D * s) / 14.0D;
                int col = (s % 4 == 0) ? 0xB3E5FC : ((s % 2 == 0) ? 0xFF1744 : 0xFFF1F2);
                SaoPolygonShardManager.spawnRibbonShatter(
                        roseCenter.add(Math.cos(ang) * 1.65D, 0.12D + (s % 3) * 0.14D, Math.sin(ang) * 1.65D), col, 0.68F);
            }
            Vec3 arcCenter = basePos.add(0.0D, 1.54D, 0.0D).add(fwd.scale(0.44D));
            for (int s = 0; s < 8; s++) {
                double ang = Math.toRadians(-105.0D + s * 30.0D);
                Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D)).normalize();
                Vec3 p = arcCenter.add(fwd.scale(Math.cos(ang) * 2.95D)).add(right.scale(Math.sin(ang) * 2.95D));
                SaoPolygonShardManager.spawnRibbonShatter(p, (s % 2 == 0) ? 0xE11D48 : 0xFFF1F2, 0.64F);
            }
            SaoPolygonShardManager.spawnCrimsonRosePetalBurst(roseCenter, 2.40F, 18, 8);
        }
    }

    private static void tickGoldenRadianceFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 cutPt = basePos.add(0.0D, 1.38D, 0.0D).add(fwd.scale(2.40D));
        if (state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, cutPt, fwd, 0xFFFDE7, 0xFFD700, 5, 0.21F);
        }
        // 3 Fragrant Olive Trinity Radiance beats synced 1:1 with ACT hitTicks {4, 9, 14} ({0.55, 0.80, 1.05s})
        float[] beats = {0.53F, 0.78F, 1.03F};
        float[] shakes = {0.26F, 0.34F, 0.62F};
        double[] sways = {-0.38D, 0.38D, -0.42D};
        for (int i = 0; i < beats.length; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 beatPt = cutPt.add(right.scale(sways[i])).add(0.0D, i == 2 ? 0.18D : 0.0D, 0.0D);
                int ghostCol = (i == 2) ? 0xFFFDE7 : (i == 1 ? 0xFDE047 : 0xFFD700);
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, ghostCol, 2, 0.30D, i == 2 ? 0.56F : 0.44F, 340L);
                int petalCount = (i == 2) ? 16 : 8;
                for (int p = 0; p < petalCount; p++) {
                    double ang = (Math.PI * 2.0D * p) / petalCount + i * 0.55D;
                    double rad = (i == 2 ? 0.55D : 0.32D);
                    Vec3 pPos = new Vec3(beatPt.x + Math.cos(ang) * rad, Math.max(basePos.y + 0.22D, beatPt.y + ((p % 3) - 1) * 0.18D), beatPt.z + Math.sin(ang) * rad);
                    Vec3 pVel = new Vec3(Math.cos(ang) * (i == 2 ? 0.16D : 0.11D), 0.04D + (p % 3) * 0.03D, Math.sin(ang) * (i == 2 ? 0.16D : 0.11D));
                    int pCol = (p % 3 == 0) ? 0xFFFDE7 : ((p % 2 == 0) ? 0xFFD700 : 0xFFA000);
                    SaoPolygonShardManager.spawnFragrantOliveBlossom(pPos, pVel, pCol, i == 2 ? 0.92F : 0.72F, i == 2 ? 22 : 16);
                }
                if (i < 2) {
                    SaoLodestoneFx.spawnImpactBurst(level, beatPt, 0xFFFDE7, 0xFFD700, 12 + i * 2, 0.23F);
                    SaoLodestoneFx.triggerTieredScreenshake(beatPt, 1, shakes[i]);
                } else {
                    SaoLodestoneFx.spawnActivationStarFlare(level, beatPt, 0xFFFFFF, 0xFFD700);
                    SaoLodestoneFx.spawnImpactBurst(level, beatPt, 0xFFFDE7, 0xFFD700, 22, 0.29F);
                    SaoPolygonShardManager.spawnImpactBurst(beatPt, 0xFFD700, 0.80F, 12);
                    SaoPolygonShardManager.spawnImpactBurst(beatPt, 0xFFFDE7, 0.58F, 6);
                    SaoLodestoneFx.triggerTieredScreenshake(beatPt, 2, shakes[i]);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(beatPt, 0.60F, 240L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, 0.22F, -0.18F, 185L);
                }
            }
        }
    }

    private static void tickGoldenRadiancePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Dissolve the grounded Osmanthus seal & soaring Hit 3 solar halo into 22 golden polygon shards + 14 drifting blossoms (1.36s)
        if (elapsedSec >= 1.36F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 sealCenter = basePos.add(0.0D, 0.30D, 0.0D).add(fwd.scale(2.55D));
            for (int s = 0; s < 14; s++) {
                double ang = (Math.PI * 2.0D * s) / 14.0D;
                int col = (s % 3 == 0) ? 0xFFFDE7 : ((s % 2 == 0) ? 0xFFD700 : 0xFFA000);
                Vec3 pt = sealCenter.add(Math.cos(ang) * 1.72D, 0.10D + (s % 3) * 0.12D, Math.sin(ang) * 1.72D);
                SaoPolygonShardManager.spawnRibbonShatter(pt, col, 0.68F);
                SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(pt, col, 0.80F, 24);
            }
            Vec3 arcCenter = basePos.add(0.0D, 1.66D, 0.0D).add(fwd.scale(0.42D));
            double rollRad = Math.toRadians(-22.0D);
            Vec3 axis = right.scale(Math.cos(rollRad)).add(0.0D, Math.sin(rollRad), 0.0D).normalize();
            for (int s = 0; s < 8; s++) {
                double ang = Math.toRadians(-105.0D + s * 30.0D);
                Vec3 p = arcCenter.add(fwd.scale(Math.cos(ang) * 3.05D)).add(axis.scale(Math.sin(ang) * 3.05D));
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.24D, p.y), p.z),
                        (s % 2 == 0) ? 0xFDE047 : 0xFFFDE7, 0.66F);
            }
        }
    }

    private static void tickFlashBlowFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // High-speed cyan-blue (#38BDF8) air sparks streaming forward off the punching fist (anchored to upright Blender f18 Tool_R Y=1.17m)
        double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 fistOrigin = basePos.add(0.0D, 1.17D, 0.0D).add(right.scale(-0.03D * handSign)).add(fwd.scale(0.97D));
        spawnLodestoneSparks(level, lodestoneLoaded, fistOrigin, fwd, 0x38BDF8, 6, 0.21F, true);
        if (elapsedSec >= 0.18F && elapsedSec <= 0.44F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCometSonicStreak(level, fistOrigin, fwd, 0xFFFFFF, 0x38BDF8, 4);
        }
        // Single crisp cyan Afterimage during the explosive hip-coil step-in
        if (elapsedSec >= 0.20F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x38BDF8, 1, 0.28D, 0.46F, 240L);
        }
        // Hit 1 (t=3, 0.30s): Supersonic straight-punch shockwave burst + 14 shards + AirDistortion + ChromaticPulse + Tier 2 shake
        if (elapsedSec >= 0.28F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 hitPt = fistOrigin.add(fwd.scale(1.45D));
            SaoLodestoneFx.spawnActivationStarFlare(level, hitPt, 0xFFFFFF, 0x38BDF8);
            SaoLodestoneFx.spawnImpactBurst(level, hitPt, 0xFFFFFF, 0x38BDF8, 20, 0.26F);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0x38BDF8, 0.68F, 10);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0xFFFFFF, 0.52F, 4);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(hitPt, 0.42F, 185L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.32F, -0.16F, 0.16F, 140L);
            SaoLodestoneFx.triggerTieredScreenshake(hitPt, 2, 0.44F);
        }
    }

    private static void tickFlashBlowPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.56F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(0.0D, 1.17D, 0.0D).add(right.scale(-0.03D * handSign)).add(fwd.scale(0.97D));
            for (int s = 0; s < 14; s++) {
                double dist = Mth.lerp(s / 13.0D, 0.35D, 3.65D);
                double ang = s * 1.15D;
                Vec3 sp = origin.add(fwd.scale(dist))
                        .add(right.scale(Math.cos(ang) * 0.16D))
                        .add(0.0D, Math.sin(ang) * 0.16D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xE0F2FE : 0x38BDF8), 0.56F);
            }
        }
    }

    private static void tickEmbracerFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Red-hot molten amber (#F59E0B) energy sheathing the piercing Nukite hand-spear (anchored to upright Blender f24 Tool_R Y=1.17m)
        double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearHand = basePos.add(0.0D, 1.17D, 0.0D).add(right.scale(-0.085D * handSign)).add(fwd.scale(0.99D));
        spawnLodestoneSparks(level, lodestoneLoaded, spearHand, fwd, 0xF59E0B, 7, 0.24F, true);
        if (elapsedSec >= 0.22F && elapsedSec <= 0.56F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCometSonicStreak(level, spearHand, fwd, 0xFEF3C7, 0xF59E0B, 4);
        }
        // Single sharp amber Afterimage during the lethal straight chest-piercing lunge
        if (elapsedSec >= 0.28F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF59E0B, 1, 0.30D, 0.50F, 280L);
        }
        // Hit 1 (t=4, 0.40s): Exit-wound shockwave bursting out behind target's back + calibrated Tier 2 shake
        if (elapsedSec >= 0.38F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 exitPt = spearHand.add(fwd.scale(2.15D));
            SaoLodestoneFx.spawnActivationStarFlare(level, exitPt, 0xFFFFFF, 0xF59E0B);
            SaoLodestoneFx.spawnImpactBurst(level, exitPt, 0xFEF3C7, 0xF59E0B, 24, 0.28F);
            spawnLodestoneSparks(level, lodestoneLoaded, exitPt, fwd, 0xF59E0B, 18, 0.26F, true);
            SaoPolygonShardManager.spawnImpactBurst(exitPt, 0xF59E0B, 0.78F, 12);
            SaoPolygonShardManager.spawnImpactBurst(exitPt, 0xFEF3C7, 0.58F, 6);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(exitPt, 0.52F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.28F, 0.24F, 170L);
            SaoLodestoneFx.triggerTieredScreenshake(exitPt, 2, 0.56F);
        }
    }

    private static void tickEmbracerPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.72F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(0.0D, 1.17D, 0.0D).add(right.scale(-0.085D * handSign)).add(fwd.scale(0.99D));
            for (int s = 0; s < 16; s++) {
                double dist = Mth.lerp(s / 15.0D, 0.40D, 4.25D);
                double ang = s * 1.18D;
                Vec3 sp = origin.add(fwd.scale(dist))
                        .add(right.scale(Math.cos(ang) * 0.18D))
                        .add(0.0D, Math.sin(ang) * 0.18D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFEF3C7 : 0xF59E0B), 0.62F);
            }
        }
    }

    private static void tickRapidBiteFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 cutPt = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(1.65D));
        // Fine surgical mint-emerald (#00FA9A) dagger sparks
        spawnLodestoneSparks(level, lodestoneLoaded, cutPt, fwd, 0x00FA9A, 4, 0.16F, false);
        // Single crisp green Afterimage right on the close-range flank slip
        if (elapsedSec >= 0.12F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x00FA9A, 1, 0.25D, 0.46F, 260L);
        }
        // Hit 1 (t=2, 0.20s): First upward-right slash burst
        if (elapsedSec >= 0.18F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xECFDF5, 0x00FA9A, 10, 0.20F);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.22F);
        }
        // Hit 2 (t=5, 0.35s): Reverse-X backstab completion flare + 12 mint-emerald SAO polygon shards
        if (elapsedSec >= 0.33F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, 0xFFFFFF, 0x00FA9A);
            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xECFDF5, 0x00FA9A, 16, 0.24F);
            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0x00FA9A, 0.58F, 8);
            SaoPolygonShardManager.spawnImpactBurst(cutPt, 0xECFDF5, 0.46F, 4);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.34F);
        }
    }

    private static void tickFellCrescentFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            boolean lodestoneLoaded,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Fiery-orange (#FF6B00) sparks trailing off the overhead scimitar across the 4m/0.4s lunge
        Vec3 bladePt = chest.add(fwd.scale(1.45D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladePt = liveBlade[0].lerp(liveBlade[1], 0.78D);
        }
        spawnLodestoneSparks(level, lodestoneLoaded, bladePt, fwd, 0xFF6B00, 6, 0.22F, true);
        if (elapsedSec >= 0.22F && elapsedSec <= 0.54F && state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnCometSonicStreak(level, bladePt, fwd, 0xFFF7ED, 0xFF6B00, 4);
        }
        // 2 spaced fiery-orange Afterimage ghosts tracing the 4m in 0.4s explosive crescent lunge
        if (elapsedSec >= 0.24F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF6B00, 2, 0.32D, 0.48F, 280L);
        }
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFB923C, 2, 0.32D, 0.52F, 300L);
        }
        // Overhead crescent cleave climax (0.38s = f23..24): fiery impact burst + 18 polygon shards + calibrated shake + AirDistortion/ChromaticPulse
        if (elapsedSec >= 0.38F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 hitPt = basePos.add(0.0D, 1.05D, 0.0D).add(fwd.scale(2.65D));
            SaoLodestoneFx.spawnActivationStarFlare(level, hitPt, 0xFFF7ED, 0xFF6B00);
            SaoLodestoneFx.spawnImpactBurst(level, hitPt, 0xFFF7ED, 0xFF6B00, 22, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0xFF6B00, 0.76F, 12);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0xFFF7ED, 0.58F, 6);
            SaoLodestoneFx.triggerTieredScreenshake(hitPt, 2, 0.54F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(hitPt, 0.54F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.22F, 0.22F, 175L);
        }
    }

    private static void tickFellCrescentPostShatter(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.72F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(56.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.62D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(130.0), Math.toRadians(-22.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(2.96D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFF7ED : ((s % 2 == 0) ? 0xFF6B00 : 0xFB923C), 0.68F);
            }
        }
    }

    private static void tickTrebleScytheFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.25F && elapsedSec <= 1.00F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.60D));
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, right, 0xF5F3FF, 0x8B5CF6, 5, 0.20F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xC084FC, 0.98F, 12);
        }
        float[] beats = {0.42F, 0.67F, 0.92F};
        double[] heights = {1.06D, 1.28D, 1.48D};
        int[] ghostColors = {0x8B5CF6, 0xA855F7, 0xC084FC};
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            if (elapsedSec >= beats[i] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 pt = basePos.add(0.0D, heights[i], 0.0D).add(fwd.scale(1.35D));
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, ghostColors[i], 3, 0.24D, 0.48F, 320L);
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xF5F3FF, 0x8B5CF6);
                if (i < 2) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, pt, fwd, 0xF5F3FF, 0xA855F7, 10, 0.22F);
                    SaoLodestoneFx.triggerTieredScreenshake(pt, 1, i == 0 ? 0.26F : 0.32F);
                } else {
                    Vec3 burstPt = basePos.add(0.0D, 1.48D, 0.0D);
                    SaoLodestoneFx.spawnImpactBurst(level, burstPt, 0xF5F3FF, 0x8B5CF6, 24, 0.28F);
                    SaoPolygonShardManager.spawnImpactBurst(burstPt, 0x8B5CF6, 0.78F, 14);
                    SaoPolygonShardManager.spawnImpactBurst(burstPt.add(0.0D, 0.08D, 0.0D), 0xEDE9FE, 0.62F, 8);
                    SaoLodestoneFx.triggerTieredScreenshake(burstPt, 2, 0.54F);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(burstPt, 0.54F, 225L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.24F, 0.24F, 175L);
                }
            }
        }
    }

    private static void tickTrebleScythePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            float elapsedSec
    ) {
        if (elapsedSec >= 1.12F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 center = basePos.add(0.0D, 1.48D, 0.0D);
            for (int s = 0; s < 21; s++) {
                double ang = (Math.PI * 2.0D * s) / 21.0D;
                Vec3 sp = center.add(Math.cos(ang) * 3.24D, Math.sin(ang) * 0.24D, Math.sin(ang) * 3.24D);
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xF5F3FF : ((s % 2 == 0) ? 0xC084FC : 0x8B5CF6), 0.68F);
            }
        }
    }

    private static void tickReaverFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.35F && elapsedSec <= 0.78F && state.phaseTick % 2 == 1) {
            Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
            Vec3 tip = (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D)
                    ? liveBlade[1]
                    : chest.add(fwd.scale(1.60D));
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 tangent = right.scale(-0.88D).add(0.0D, -0.40D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tip, tangent, 0xFEE2E2, 0xEF4444, 6, 0.21F);
            SaoPolygonShardManager.spawnStarDustMote(tip, 0xF87171, 0.98F, 11);
        }
        if (elapsedSec >= 0.38F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xEF4444, 2, 0.30D, 0.48F, 300L);
        }
        if (elapsedSec >= 0.52F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xDC2626, 2, 0.30D, 0.52F, 320L);
        }
        if (elapsedSec >= 0.57F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 hitPt = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(2.55D));
            SaoLodestoneFx.spawnActivationStarFlare(level, hitPt, 0xFFFFFF, 0xEF4444);
            SaoLodestoneFx.spawnImpactBurst(level, hitPt, 0xFEE2E2, 0xEF4444, 24, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0xEF4444, 0.80F, 14);
            SaoPolygonShardManager.spawnImpactBurst(hitPt, 0xFEE2E2, 0.62F, 6);
            SaoLodestoneFx.triggerTieredScreenshake(hitPt, 2, 0.56F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(hitPt, 0.56F, 230L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.24F, 180L);
        }
    }

    private static void tickReaverPostShatter(
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        if (elapsedSec >= 0.98F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            double handSign = player != null && player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double rad = Math.toRadians(26.0);
            Vec3 axis = right.scale(Math.cos(rad) * handSign).add(0.0D, Math.sin(rad), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.50D, 0.0D).add(fwd.scale(0.32D));
            for (int s = 0; s < 18; s++) {
                double ang = Mth.lerp(s / 17.0D, Math.toRadians(102.0), Math.toRadians(-60.0));
                Vec3 dir = fwd.scale(Math.cos(ang)).add(axis.scale(Math.sin(ang))).normalize();
                Vec3 sp = pivot.add(dir.scale(3.08D));
                SaoPolygonShardManager.spawnRibbonShatter(sp, (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFEE2E2 : 0xEF4444), 0.68F);
            }
        }
    }

    private static void tickHorizontalFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 bladeTip = chest.add(fwd.scale(1.45D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.82D);
        }
        // Ignition star flare at ACTIVE onset right on the chambered horizontal blade
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFFFF, 0x38BDF8);
        }
        // Razor horizontal tangential sparks streaming strictly along the Right -> Left sweep plane (zero smoke/dust)
        if (elapsedSec >= 0.13F && elapsedSec <= 0.30F) {
            Vec3 tangent = right.scale(-0.88D).add(fwd.scale(0.32D)).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, tangent, 0xFFFFFF, 0x38BDF8, 5, 0.16F);
        }
        // Contact apex at t=3 (0.23s..0.25s = f14..15): crisp Tier-1 shake + luminous cyan slash accent
        if (elapsedSec >= 0.23F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 cutPt = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(2.45D));
            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFFFFF, 0x38BDF8, 12, 0.18F);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.24F);
        }
    }

    private static void tickHorizontalPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // After ~300ms luminous persistence on air, dissolve the horizontal cyan crescent into 12 SAO polygon shards
        if (elapsedSec >= 0.54F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 pivot = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(0.28D));
            final double[] anglesDeg = {96.0D, 48.0D, 0.0D, -48.0D, -96.0D};
            for (int i = 0; i < anglesDeg.length; i++) {
                double rad = Math.toRadians(anglesDeg[i]);
                Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.60D)).add(right.scale(Math.sin(rad) * 2.60D));
                SaoPolygonShardManager.spawnImpactBurst(arcPt, (i % 2 == 0) ? 0x38BDF8 : 0xE0F2FE, 0.50F, i == 2 ? 4 : 2);
            }
        }
    }

    private static void tickVerticalFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(0.0D, 0.55D, 0.0D).add(fwd.scale(0.45D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.84D);
        }
        // Ignition star flare at ACTIVE onset right on the 12h overhead crown blade
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFFFF, 0x60A5FA);
        }
        // Downward vertical tangential sparks streaming cleanly along the 12h -> 6h falling blade (zero smoke/dust)
        if (elapsedSec >= 0.17F && elapsedSec <= 0.32F) {
            Vec3 tangent = fwd.scale(0.44D).add(0.0D, -0.90D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, tangent, 0xFFFFFF, 0x60A5FA, 5, 0.16F);
        }
        // Contact apex at t=4 (0.29s..0.30s = f18): razor THIN_EXTRUDING_SPARK ground-contact fan + Tier-1 Screenshake
        if (elapsedSec >= 0.29F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 groundCandidate = basePos.add(fwd.scale(2.35D)).add(0.0D, 0.14D, 0.0D);
            Vec3 surf = SkillGroundSurface.sample(level, groundCandidate);
            Vec3 groundPt = surf != null ? surf.add(0.0D, 0.08D, 0.0D) : groundCandidate;
            Vec3 bounceDir = fwd.scale(0.68D).add(0.0D, 0.73D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, groundPt, bounceDir, 0xFFFFFF, 0x60A5FA, 10, 0.19F);
            SaoLodestoneFx.spawnImpactBurst(level, groundPt, 0xEFF6FF, 0x60A5FA, 12, 0.19F);
            SaoLodestoneFx.triggerTieredScreenshake(groundPt, 1, 0.30F);
        }
    }

    private static void tickVerticalPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // After ~300ms luminous persistence, dissolve the 12h -> 6h azure crescent into 12 SAO polygon shards
        if (elapsedSec >= 0.58F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 axis = right.scale(Math.cos(Math.toRadians(85.0D)))
                    .add(0.0D, Math.sin(Math.toRadians(85.0D)), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.44D, 0.0D).add(fwd.scale(0.32D));
            final double[] anglesDeg = {104.0D, 66.0D, 28.0D, -6.0D, -20.0D};
            for (int i = 0; i < anglesDeg.length; i++) {
                double rad = Math.toRadians(anglesDeg[i]);
                Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.58D)).add(axis.scale(Math.sin(rad) * 2.58D));
                SaoPolygonShardManager.spawnImpactBurst(arcPt, (i % 2 == 0) ? 0x60A5FA : 0xEFF6FF, 0.50F, i == 2 ? 4 : 2);
            }
        }
    }

    private static void tickUppercutFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = basePos.add(0.0D, 0.85D, 0.0D).add(fwd.scale(0.75D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.84D);
        }
        // Ignition star flare at ACTIVE onset right on the low-right rising scoop blade
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFFFF, 0x38BDF8);
        }
        // Upward rising tangential sparks streaming cleanly along the 6h -> 12h launcher arc (zero smoke/dust)
        if (elapsedSec >= 0.16F && elapsedSec <= 0.40F) {
            Vec3 upTangent = fwd.scale(0.40D).add(0.0D, 0.92D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, upTangent, 0xFFFFFF, 0x38BDF8, 5, 0.17F);
        }
        // Launcher apex at t=4 (0.34s..0.35s = f21): rising sky-blue fan + AirDistortion + Tier-1 Screenshake
        if (elapsedSec >= 0.34F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 apexPt = basePos.add(0.0D, 1.85D, 0.0D).add(fwd.scale(2.15D));
            Vec3 liftDir = fwd.scale(0.32D).add(0.0D, 0.95D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, apexPt, liftDir, 0xFFFFFF, 0x38BDF8, 10, 0.19F);
            SaoLodestoneFx.spawnImpactBurst(level, apexPt, 0xE0F2FE, 0x38BDF8, 12, 0.19F);
            SaoLodestoneFx.triggerTieredScreenshake(apexPt, 1, 0.30F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(apexPt, 0.34F, 180L);
        }
    }

    private static void tickUppercutPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // After ~330ms luminous persistence on air, dissolve the 6h -> 12h rising crescent into 12 SAO polygon shards
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 axis = right.scale(Math.cos(Math.toRadians(98.0D)))
                    .add(0.0D, Math.sin(Math.toRadians(98.0D)), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.40D, 0.0D).add(fwd.scale(0.32D));
            final double[] anglesDeg = {-16.0D, 18.0D, 52.0D, 86.0D, 112.0D};
            for (int i = 0; i < anglesDeg.length; i++) {
                double rad = Math.toRadians(anglesDeg[i]);
                Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.56D)).add(axis.scale(Math.sin(rad) * 2.56D));
                SaoPolygonShardManager.spawnImpactBurst(arcPt, (i % 2 == 0) ? 0x38BDF8 : 0xE0F2FE, 0.50F, i == 2 ? 4 : 2);
            }
        }
    }

    private static void tickVerticalFourFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = basePos.add(0.0D, 1.35D, 0.0D).add(fwd.scale(1.10D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.84D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFFFF, 0x3B82F6);
        }
        if (state.phaseTick % 2 == 1 && state.phaseTick <= 13) {
            boolean risingBeat = (state.phaseTick >= 5 && state.phaseTick <= 7);
            Vec3 tang = fwd.scale(0.32D).add(0.0D, risingBeat ? 0.94D : -0.94D, 0.0D).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, tang, 0xFFFFFF, 0x3B82F6, 5, 0.19F);
        }
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        final float[] beatTimes = {0.22F, 0.42F, 0.62F, 0.78F};
        final double[] latOff = {-0.18D, 0.18D, -0.08D, 0.0D};
        final float[] shakes = {0.20F, 0.22F, 0.26F, 0.48F};
        for (int b = 0; b < 4; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= beatTimes[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean fin = (b == 3);
                Vec3 pt = basePos.add(0.0D, fin ? 1.24D : 1.38D, 0.0D).add(fwd.scale(2.35D)).add(right.scale(latOff[b]));
                SaoLodestoneFx.spawnImpactBurst(level, pt, 0xFFFFFF, fin ? 0x60A5FA : 0x3B82F6, fin ? 18 : 10, fin ? 0.23F : 0.18F);
                SaoLodestoneFx.triggerTieredScreenshake(pt, fin ? 2 : 1, shakes[b]);
                if (fin) {
                    SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, 0x60A5FA);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt, 0.44F, 200L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.22F, 0.22F, 150L);
                }
            }
        }
    }

    private static void tickVerticalFourPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Dissolve the 4 vertical cobalt-azure crescents into 18 SAO polygon shards during Zanshin
        if (elapsedSec >= 1.00F && (state.vfxBeatMask & 32) == 0) {
            state.vfxBeatMask |= 32;
            Vec3 pivot = basePos.add(0.0D, 1.44D, 0.0D).add(fwd.scale(0.44D));
            final double[] anglesDeg = {-16.0D, 14.0D, 46.0D, 78.0D, 108.0D};
            for (int i = 0; i < anglesDeg.length; i++) {
                double rad = Math.toRadians(anglesDeg[i]);
                Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.60D)).add(0.0D, Math.sin(rad) * 2.60D, 0.0D);
                SaoPolygonShardManager.spawnImpactBurst(arcPt, (i % 2 == 0) ? 0x3B82F6 : 0xEFF6FF, 0.56F, i == 2 ? 6 : 3);
            }
        }
    }

    private static void tickSonicSlashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 chest,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bladeTip = chest.add(fwd.scale(0.85D));
        Vec3[] liveBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, net.minecraft.world.InteractionHand.MAIN_HAND, 1.0F);
        if (liveBlade != null && liveBlade.length >= 2 && liveBlade[0].distanceToSqr(liveBlade[1]) > 0.04D) {
            bladeTip = liveBlade[0].lerp(liveBlade[1], 0.85D);
        }
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, bladeTip, 0xFFFFFF, 0x22D3EE);
        }
        // 3 crisp cyan pass-through afterimages across the 7.0-block flash-step (t=1..4)
        if (state.phaseTick <= 4) {
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x22D3EE, 3, 1.15D, 0.44F, 340L);
        }
        // Supersonic backward-streaming sparks along pass-through dash (0.10..0.34s)
        if (elapsedSec >= 0.10F && elapsedSec <= 0.34F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bladeTip, fwd.scale(-1.0D), 0xFFFFFF, 0x22D3EE, 5, 0.22F);
        }
        // Wave-launch & contact peak at t=3 (0.24s..0.25s = f15): supersonic cyan burst + Tier-2 micro-shake
        if (elapsedSec >= 0.24F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 releasePt = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(2.45D));
            SaoLodestoneFx.spawnImpactBurst(level, releasePt, 0xFFFFFF, 0x22D3EE, 16, 0.22F);
            SaoLodestoneFx.spawnActivationStarFlare(level, releasePt, 0xFFFFFF, 0x22D3EE);
            SaoLodestoneFx.triggerTieredScreenshake(releasePt, 2, 0.42F);
        }
    }

    private static void tickSonicSlashPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Dissolve the 26 deg supersonic cyan crescent (108 -> -52 deg, R=2.76m) into 14 SAO polygon shards
        if (elapsedSec >= 0.60F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 axis = right.scale(Math.cos(Math.toRadians(26.0D)))
                    .add(0.0D, Math.sin(Math.toRadians(26.0D)), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(0.34D));
            final double[] anglesDeg = {96.0D, 68.0D, 40.0D, 12.0D, -14.0D, -34.0D, -50.0D};
            for (int i = 0; i < anglesDeg.length; i++) {
                double rad = Math.toRadians(anglesDeg[i]);
                Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.76D)).add(axis.scale(Math.sin(rad) * 2.76D));
                SaoPolygonShardManager.spawnImpactBurst(arcPt, (i % 2 == 0) ? 0x22D3EE : 0xE0F9FF, 0.48F, 2);
            }
        }
    }

    private static void tickSpinningShieldFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 hub = basePos.add(0.0D, 1.16D, 0.0D).add(fwd.scale(1.02D));
        if ((state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, hub, 0xFFFFFF, 0x00D8FF);
        }
        // Continuous tangential cyan sparks orbiting the circular spinning blade perimeter (Y=1.16m, fwd+1.02m, R=0.98m)
        if (state.phaseTick % 2 == 1) {
            double ang = elapsedSec * 24.0D;
            Vec3 rimPos = hub.add(right.scale(Math.sin(ang) * 0.98D)).add(0.0D, Math.cos(ang) * 0.98D, 0.0D);
            Vec3 tang = right.scale(Math.cos(ang)).add(0.0D, -Math.sin(ang), 0.0D);
            SaoLodestoneFx.spawnTangentialSlashSparks(level, rimPos, tang, 0xFFFFFF, 0x00D8FF, 4, 0.17F);
        }
        // Hit 4 finisher blowback burst + crisp Tier-1 shake at t=15 (0.88s..0.90s)
        if (elapsedSec >= 0.88F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            SaoLodestoneFx.spawnImpactBurst(level, hub, 0xFFFFFF, 0x00D8FF, 16, 0.20F);
            SaoLodestoneFx.triggerTieredScreenshake(hub, 1, 0.34F);
        }
    }

    private static void tickSpinningShieldPostShatter(
            Level level,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Dissolve the circular cyan rotor shield (Y=1.16m, fwd+1.02m, R=0.98m) into 16 SAO polygon shards
        if (elapsedSec >= 1.10F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 hub = basePos.add(0.0D, 1.16D, 0.0D).add(fwd.scale(1.02D));
            for (int i = 0; i < 8; i++) {
                double ang = (Math.PI * 2.0D * i) / 8.0D;
                Vec3 pt = hub.add(right.scale(Math.sin(ang) * 0.98D)).add(0.0D, Math.cos(ang) * 0.98D, 0.0D);
                SaoPolygonShardManager.spawnImpactBurst(pt, (i % 2 == 0) ? 0x00D8FF : 0xE0F9FF, 0.48F, 2);
            }
        }
    }

    public static void spawnHolyJudgementImpact(Level level, Vec3 origin) {
        // Pure sacred cathedral detonation (stripped wom_ground_slam, 10x dust_expansive, 5x er_animations:arc_fire & calibrated 1.10F->0.82F shake!)
        boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");
        Vec3 burstPos = origin.add(0.0D, 0.75D, 0.0D);
        SaoLodestoneFx.spawnActivationStarFlare(level, burstPos, 0xFFFFFF, 0xFFD700);
        SaoPolygonShardManager.spawnImpactBurst(burstPos, 0xFFFBEB, 0.92F, 16);
        spawnLodestoneBurst(level, lodestoneLoaded, origin.add(0.0D, 0.35D, 0.0D), 0xFFFFFF, 0xFFD700, 24, 0.30F);
        addLodestoneShake(lodestoneLoaded, origin, 12, 0.82F);
        com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(origin.add(0.0D, 1.25D, 0.0D), 0.86F, 300L);
        com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.68F, 0.28F, -0.22F, 230L);
    }

    private static void tickHolyJudgementFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Note: camera shake fires strictly on packet detonation tick 12 inside spawnHolyJudgementImpact (usesServerGroundImpact contract)
        if (elapsedSec >= 0.35F && elapsedSec < 0.74F && state.phaseTick % 2 == 1) {
            Vec3 oathTip = basePos.add(0.0D, 2.45D, 0.0D).add(fwd.scale(0.24D));
            SaoLodestoneFx.spawnPreMotionBladeGather(level, oathTip, 0xFFFFFF, 0xFFD700, 4);
        }
        if (elapsedSec >= 0.74F && elapsedSec <= 1.00F && state.phaseTick % 2 == 1) {
            Vec3 slamPt = basePos.add(0.0D, 1.52D, 0.0D).add(fwd.scale(2.15D));
            SaoLodestoneFx.spawnTangentialSlashSparks(level, slamPt, fwd, 0xFFFFFF, 0xFFD700, 6, 0.23F);
        }
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 2, 0.25D, 0.46F, 360L);
        }
        if (elapsedSec >= 0.94F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFBEB, 2, 0.25D, 0.56F, 380L);
        }
    }

    private static void tickHolyJudgementPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the vertical decree arc & distant sanctuary ring into 22 golden-ivory SAO polygon shards at 1.48s
        if (elapsedSec >= 1.48F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 zone = basePos.add(fwd.scale(5.5D)).add(0.0D, 0.32D, 0.0D);
            for (int s = 0; s < 14; s++) {
                double ang = (Math.PI * 2.0D * s) / 14.0D;
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFFD700 : 0xFDE047);
                SaoPolygonShardManager.spawnRibbonShatter(
                        zone.add(Math.cos(ang) * 2.85D, 0.12D + (s % 3) * 0.18D, Math.sin(ang) * 2.85D), col, 0.76F);
            }
            Vec3 arcCenter = basePos.add(0.0D, 1.60D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 8; s++) {
                double ang = Math.toRadians(-12.0D + s * 18.0D);
                Vec3 p = arcCenter.add(fwd.scale(Math.cos(ang) * 3.04D)).add(0.0D, Math.sin(ang) * 3.04D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.28D, p.y), p.z),
                        (s % 2 == 0) ? 0xFFD700 : 0xFFFBEB, 0.68F);
            }
        }
    }

    private static void tickImmortalHexShieldFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 dome = basePos.add(0.0D, 1.54D, 0.0D).add(fwd.scale(1.48D));
        // ACT t=2 (0.18s) greatshield plant bash cue
        if (elapsedSec >= 0.18F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, dome, 0xFFFFFF, 0xFFD700);
            SaoLodestoneFx.spawnImpactBurst(level, dome, 0xFFFBEB, 0xFFD700, 14, 0.24F);
            SaoLodestoneFx.triggerTieredScreenshake(dome, 1, 0.36F);
        }
        // Periodic golden honeycomb motes orbiting dome edge (clamped >= basePos.y + 0.30m)
        if (state.phaseTick % 3 == 1 && elapsedSec < 1.12F) {
            double ang = state.phaseTick * 1.15D;
            Vec3 mPos = dome.add(right.scale(Math.cos(ang) * 0.72D)).add(0.0D, Math.sin(ang) * 0.56D, 0.0D);
            SaoPolygonShardManager.spawnStarDustMote(
                    new Vec3(mPos.x, Math.max(basePos.y + 0.30D, mPos.y), mPos.z),
                    (state.phaseTick % 6 == 1) ? 0xFFFBEB : 0xFFD700, 0.98F, 12);
        }
        // ACT t=20 (1.10s) hexagonal barrier release repulse blast
        if (elapsedSec >= 1.10F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 2, 0.25D, 0.52F, 340L);
            Vec3 repulsePt = dome.add(fwd.scale(0.65D));
            SaoLodestoneFx.spawnActivationStarFlare(level, repulsePt, 0xFFFFFF, 0xFFD700);
            SaoLodestoneFx.spawnImpactBurst(level, repulsePt, 0xFFFBEB, 0xFFD700, 22, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(repulsePt, 0xFFD700, 0.72F, 14);
            SaoLodestoneFx.triggerTieredScreenshake(repulsePt, 2, 0.64F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(repulsePt, 0.62F, 230L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, 0.20F, -0.16F, 180L);
        }
    }

    private static void tickImmortalHexShieldPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 6 hexagonal honeycomb plates into 18 golden-ivory polygon shards at 1.34s
        if (elapsedSec >= 1.34F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 dome = basePos.add(0.0D, 1.54D, 0.0D).add(fwd.scale(1.48D));
            for (int s = 0; s < 18; s++) {
                double ang = (Math.PI * 2.0D * s) / 18.0D;
                double rad = (s < 6) ? 0.55D : 1.05D;
                Vec3 pt = dome.add(right.scale(Math.cos(ang) * rad)).add(0.0D, Math.sin(ang) * rad * 0.78D, 0.0D)
                        .add(fwd.scale(s < 6 ? 0.05D : -0.18D));
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(pt.x, Math.max(basePos.y + 0.28D, pt.y), pt.z),
                        (s % 3 == 0) ? 0xFFFBEB : 0xFFD700, 0.64F);
            }
        }
    }

    private static void tickDivineCrossFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 crossPt = basePos.add(0.0D, 1.38D, 0.0D).add(fwd.scale(2.35D));
        if (state.phaseTick % 2 == 1 && elapsedSec <= 0.88F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, crossPt, fwd, 0xFFFBEB, 0xFFD700, 5, 0.22F);
        }
        // Hit 1 (ACT t=4 = 0.45s): shield bash + horizontal crossbar flare
        if (elapsedSec >= 0.43F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 2, 0.28D, 0.46F, 320L);
            SaoLodestoneFx.spawnImpactBurst(level, crossPt.add(0.0D, -0.14D, 0.0D), 0xFFFBEB, 0xFFD700, 14, 0.24F);
            SaoLodestoneFx.triggerTieredScreenshake(crossPt, 1, 0.38F);
        }
        // Hit 2 (ACT t=10 = 0.75s): vertical crossbar cleave + 15m cross beam release
        if (elapsedSec >= 0.73F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 2, 0.28D, 0.54F, 360L);
            SaoLodestoneFx.spawnActivationStarFlare(level, crossPt, 0xFFFFFF, 0xFFD700);
            SaoLodestoneFx.spawnImpactBurst(level, crossPt, 0xFFFFFF, 0xFFD700, 22, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(crossPt, 2, 0.62F);
        }
    }

    private static void tickDivineCrossPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter both bars of the golden + Divine Cross into 20 SAO polygon shards at 1.12s
        if (elapsedSec >= 1.12F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 hPivot = basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(0.32D));
            for (int s = 0; s < 10; s++) {
                double ang = Math.toRadians(-100.0D + s * 22.0D);
                Vec3 p = hPivot.add(fwd.scale(Math.cos(ang) * 2.95D)).add(right.scale(Math.sin(ang) * 2.95D));
                SaoPolygonShardManager.spawnRibbonShatter(p, (s % 2 == 0) ? 0xFFD700 : 0xFFFBEB, 0.64F);
            }
            Vec3 vPivot = basePos.add(0.0D, 1.58D, 0.0D).add(fwd.scale(0.36D));
            for (int s = 0; s < 10; s++) {
                double ang = Math.toRadians(-14.0D + s * 14.5D);
                Vec3 p = vPivot.add(fwd.scale(Math.cos(ang) * 3.04D)).add(0.0D, Math.sin(ang) * 3.04D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.26D, p.y), p.z),
                        (s % 3 == 0) ? 0xFFFFFF : 0xFFD700, 0.68F);
            }
        }
    }

    private static void tickSacredLanceFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 lanceAnchor = basePos.add(right.scale(0.04D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(2.15D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.20F && elapsedSec <= 0.62F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, lanceAnchor, fwd, 0xFFFBEB, 0xEAB308, 5, 0.24F);
        }
        // Pass-through joust Afterimages (0.23s launch, 0.34s mid-surge, 0.44s pierce-through)
        if (elapsedSec >= 0.23F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xEAB308, 3, 0.26D, 0.44F, 280L);
            SaoLodestoneFx.spawnActivationStarFlare(level, basePos.add(0.0D, 1.18D, 0.0D).add(fwd.scale(1.15D)), 0xFFFFFF, 0xEAB308);
            SaoLodestoneFx.triggerTieredScreenshake(lanceAnchor, 1, 0.32F);
        }
        if (elapsedSec >= 0.34F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 3, 0.26D, 0.48F, 300L);
        }
        // Hit 1 (ACT t=4 = 0.40s): Sacred Lance peak supersonic pierce + AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.39F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 piercePt = basePos.add(right.scale(0.04D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(3.10D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 3, 0.26D, 0.54F, 340L);
            SaoLodestoneFx.spawnImpactBurst(level, piercePt, 0xFFFFFF, 0xFFD700, 20, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(piercePt, 2, 0.58F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(piercePt, 0.66F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, -0.22F, 0.20F, 180L);
        }
    }

    private static void tickSacredLancePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 5.40m Sacred Lance beam shaft into 18 golden SAO polygon shards at 0.86s
        if (elapsedSec >= 0.86F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.04D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(0.95D));
            for (int s = 0; s < 18; s++) {
                double along = (4.35D * s) / 17.0D;
                double ang = s * 1.5707963D;
                double rad = (s % 3 == 0) ? 0.08D : 0.16D;
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFFD700 : 0xEAB308);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.58F);
            }
        }
    }

    private static void tickHolyCrossFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 crossPt = basePos.add(0.0D, 1.38D, 0.0D).add(fwd.scale(2.35D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.22F && elapsedSec <= 0.86F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, crossPt, fwd, 0xFFFFFF, 0xFEF08A, 5, 0.22F);
        }
        // Hit 1 (ACT t=3 = 0.35s): Horizontal golden crossbar
        if (elapsedSec >= 0.33F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFEF08A, 3, 0.26D, 0.42F, 280L);
            SaoLodestoneFx.spawnImpactBurst(level, crossPt.add(0.0D, -0.14D, 0.0D), 0xFFFBEB, 0xFEF08A, 12, 0.22F);
            SaoLodestoneFx.triggerTieredScreenshake(crossPt, 1, 0.32F);
        }
        // Hit 2 (ACT t=8 = 0.60s): Vertical golden crossbar
        if (elapsedSec >= 0.58F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 3, 0.26D, 0.48F, 300L);
            SaoLodestoneFx.spawnImpactBurst(level, crossPt, 0xFFFFFF, 0xFFD700, 14, 0.25F);
            SaoLodestoneFx.triggerTieredScreenshake(crossPt, 1, 0.42F);
        }
        // Hit 3 (ACT t=12 = 0.80s): Paladin Shield-Ram Cross-Seal Detonation!
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 sealPt = basePos.add(0.0D, 1.42D, 0.0D).add(fwd.scale(2.75D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 3, 0.26D, 0.56F, 340L);
            SaoLodestoneFx.spawnActivationStarFlare(level, sealPt, 0xFFFFFF, 0xFFD700);
            SaoLodestoneFx.spawnImpactBurst(level, sealPt, 0xFFFFFF, 0xFEF08A, 22, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(sealPt, 2, 0.60F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(sealPt, 0.64F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.20F, 0.20F, 180L);
        }
    }

    private static void tickHolyCrossPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the Sacred + Cross Seal into 18 white-gold SAO polygon shards at 0.94s
        if (elapsedSec >= 0.94F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 c = basePos.add(0.0D, 1.42D, 0.0D).add(fwd.scale(2.80D));
            for (int s = 0; s < 9; s++) {
                double off = -1.35D + (2.70D * s) / 8.0D;
                SaoPolygonShardManager.spawnRibbonShatter(c.add(right.scale(off)),
                        (s % 2 == 0) ? 0xFEF08A : 0xFFD700, 0.62F);
            }
            for (int s = 0; s < 9; s++) {
                double off = -0.90D + (2.00D * s) / 8.0D;
                Vec3 p = c.add(0.0D, off, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z),
                        (s % 2 == 0) ? 0xFFFFFF : 0xFFD700, 0.64F);
            }
        }
    }

    private static void tickRadiantCounterFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 guardPt = basePos.add(0.0D, 1.28D, 0.0D).add(fwd.scale(1.35D));
        Vec3 ripostePt = basePos.add(0.0D, 1.38D, 0.0D).add(fwd.scale(2.25D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.34F && elapsedSec <= 0.68F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, ripostePt, fwd, 0xFFFFFF, 0xFDE047, 5, 0.24F);
        }
        // Hit 1 (ACT t=4 = 0.30s): Shield-Parry Deflect Flash
        if (elapsedSec >= 0.28F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFDE047, 2, 0.24D, 0.44F, 260L);
            SaoLodestoneFx.spawnActivationStarFlare(level, guardPt, 0xFFFFFF, 0xFDE047);
            SaoLodestoneFx.spawnImpactBurst(level, guardPt, 0xFFFFFF, 0xFDE047, 14, 0.22F);
            SaoLodestoneFx.triggerTieredScreenshake(guardPt, 1, 0.36F);
        }
        // Hit 2 (ACT t=9 = 0.55s): Blazing +34° Radiant Riposte Cleave!
        if (elapsedSec >= 0.53F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 2, 0.26D, 0.54F, 320L);
            SaoLodestoneFx.spawnImpactBurst(level, ripostePt, 0xFFFFFF, 0xFDE047, 20, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(ripostePt, 2, 0.58F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(ripostePt, 0.62F, 210L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.22F, 0.20F, 170L);
        }
    }

    private static void tickRadiantCounterPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the +26° Radiant Riposte arc into 16 golden SAO polygon shards at 0.72s
        if (elapsedSec >= 0.72F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double tilt = Math.toRadians(26.0D);
            Vec3 axis = right.scale(Math.cos(tilt)).add(0.0D, Math.sin(tilt), 0.0D).normalize();
            Vec3 pivot = basePos.add(0.0D, 1.54D, 0.0D).add(fwd.scale(0.34D));
            for (int s = 0; s < 16; s++) {
                double ang = Math.toRadians(-96.0D + (206.0D * s) / 15.0D);
                Vec3 p = pivot.add(fwd.scale(Math.cos(ang) * 2.68D)).add(axis.scale(Math.sin(ang) * 2.68D));
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.28D, p.y), p.z),
                        (s % 3 == 0) ? 0xFFFFFF : 0xFDE047, 0.60F);
            }
        }
    }

    private static void tickAegisBashFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 bashPt = basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(1.65D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.16F && elapsedSec <= 0.56F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, bashPt, fwd, 0xFFFBEB, 0xFACC15, 5, 0.22F);
        }
        // Charge launch (0.20s): armored surge Afterimage + golden star flare
        if (elapsedSec >= 0.20F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFACC15, 2, 0.24D, 0.44F, 260L);
            SaoLodestoneFx.spawnActivationStarFlare(level, basePos.add(0.0D, 1.22D, 0.0D).add(fwd.scale(1.05D)), 0xFFFFFF, 0xFACC15);
            SaoLodestoneFx.triggerTieredScreenshake(bashPt, 1, 0.30F);
        }
        // Hit 1 (ACT t=5 = 0.40s): heavy Aegis Greatshield impact burst (calibrated 0.64F shake replacing 18.0F monster shake!)
        if (elapsedSec >= 0.38F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 impactPt = basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(2.10D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 2, 0.26D, 0.54F, 320L);
            SaoLodestoneFx.spawnImpactBurst(level, impactPt, 0xFFFFFF, 0xFACC15, 20, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(impactPt, 2, 0.64F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(impactPt, 0.72F, 230L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.50F, -0.22F, 0.22F, 185L);
        }
    }

    private static void tickAegisBashPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the golden hexagonal Aegis ram barrier into 18 SAO polygon shards at 0.78s
        if (elapsedSec >= 0.78F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = basePos.add(0.0D, 1.24D, 0.0D).add(fwd.scale(2.45D));
            for (int s = 0; s < 18; s++) {
                double ang = (Math.PI * 2.0D * s) / 18.0D;
                double rad = (s % 2 == 0) ? 0.96D : 0.62D;
                Vec3 p = center.add(right.scale(Math.cos(ang) * rad)).add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xFACC15 : 0xFFD700);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.26D, p.y), p.z), col, 0.60F);
            }
        }
    }

    private static void tickSwiftLungeFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.06D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(1.85D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.15F && elapsedSec <= 0.54F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, spearAnchor, fwd, 0xE0F2FE, 0x38BDF8, 4, 0.22F);
        }
        // Launch push-off Afterimage & star flare (0.18s)
        if (elapsedSec >= 0.18F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x38BDF8, 2, 0.24D, 0.42F, 250L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(0.06D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(0.95D)), 0xFFFFFF, 0x38BDF8);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.26F);
        }
        // Hit 1 (ACT t=4 = 0.35s): crisp sky-blue spear pierce burst + AirDistortion & ChromaticPulse
        if (elapsedSec >= 0.34F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 piercePt = basePos.add(right.scale(0.06D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(2.90D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE0F2FE, 2, 0.24D, 0.48F, 290L);
            SaoLodestoneFx.spawnImpactBurst(level, piercePt, 0xFFFFFF, 0x38BDF8, 16, 0.26F);
            SaoLodestoneFx.triggerTieredScreenshake(piercePt, 2, 0.52F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(piercePt, 0.56F, 200L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.40F, -0.18F, 0.18F, 165L);
        }
    }

    private static void tickSwiftLungePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 4.80m Swift Lunge spear shaft into 14 sky-blue SAO polygon shards at 0.70s
        if (elapsedSec >= 0.70F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.06D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(0.55D));
            for (int s = 0; s < 14; s++) {
                double along = (4.15D * s) / 13.0D;
                double ang = s * 1.5707963D;
                double rad = (s % 3 == 0) ? 0.07D : 0.14D;
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0xE0F2FE : 0x38BDF8);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.54F);
            }
        }
    }

    private static void tickSpearParallelStingFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = elapsedSec < 0.58F
                ? basePos.add(right.scale(-0.06D)).add(0.0D, 1.24D, 0.0D).add(fwd.scale(1.90D))
                : basePos.add(right.scale(0.15D)).add(0.0D, 1.13D, 0.0D).add(fwd.scale(2.05D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.32F && elapsedSec <= 0.82F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, spearAnchor, fwd, 0xECFDF5, 0x10B981, 4, 0.22F);
        }
        // Hit 1 Sting 1 (ACT t=4 = 0.45s, Left-Upper corridor)
        if (elapsedSec >= 0.43F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 pt1 = basePos.add(right.scale(-0.06D)).add(0.0D, 1.24D, 0.0D).add(fwd.scale(2.70D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x10B981, 2, 0.24D, 0.44F, 260L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(-0.06D)).add(0.0D, 1.24D, 0.0D).add(fwd.scale(1.05D)), 0xFFFFFF, 0x10B981);
            SaoLodestoneFx.spawnImpactBurst(level, pt1, 0xECFDF5, 0x10B981, 12, 0.24F);
            SaoLodestoneFx.triggerTieredScreenshake(pt1, 1, 0.34F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt1, 0.38F, 165L);
        }
        // Hit 2 Sting 2 (ACT t=9 = 0.70s, Right-Lower deeper corridor + AirDistortion & ChromaticPulse)
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 pt2 = basePos.add(right.scale(0.15D)).add(0.0D, 1.13D, 0.0D).add(fwd.scale(3.00D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x34D399, 2, 0.24D, 0.50F, 310L);
            SaoLodestoneFx.spawnImpactBurst(level, pt2, 0xFFFFFF, 0x34D399, 18, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(pt2, 2, 0.56F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt2, 0.60F, 210L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.44F, -0.20F, 0.18F, 175L);
        }
    }

    private static void tickSpearParallelStingPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter both parallel 4.80m emerald spear shafts into 18 SAO polygon shards at 0.94s
        if (elapsedSec >= 0.94F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3[] origins = {
                    basePos.add(right.scale(-0.06D)).add(0.0D, 1.24D, 0.0D).add(fwd.scale(0.55D)),
                    basePos.add(right.scale(0.15D)).add(0.0D, 1.13D, 0.0D).add(fwd.scale(0.58D))
            };
            for (int lane = 0; lane < 2; lane++) {
                for (int s = 0; s < 9; s++) {
                    double along = (4.10D * s) / 8.0D;
                    double ang = (lane * 9 + s) * 1.5707963D;
                    double rad = (s % 3 == 0) ? 0.06D : 0.13D;
                    Vec3 p = origins[lane].add(fwd.scale(along))
                            .add(right.scale(Math.cos(ang) * rad))
                            .add(0.0D, Math.sin(ang) * rad, 0.0D);
                    int col = (s % 3 == 0) ? 0xECFDF5 : ((s % 2 == 0) ? 0x34D399 : 0x10B981);
                    SaoPolygonShardManager.spawnRibbonShatter(
                            new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.56F);
                }
            }
        }
    }

    private static void tickLightningPierceFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.06D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(2.15D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.16F && elapsedSec <= 0.68F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, spearAnchor, fwd, 0xFFFFFF, 0x38BDF8, 5, 0.25F);
        }
        // Launch blitz ignition Afterimage & flare (0.18s)
        if (elapsedSec >= 0.18F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x38BDF8, 3, 0.25D, 0.44F, 260L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(0.05D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(1.05D)), 0xFFFFFF, 0x38BDF8);
        }
        // Hit 1 Entry Flash-Pierce (ACT t=3 = 0.30s)
        if (elapsedSec >= 0.29F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 pt1 = basePos.add(right.scale(0.05D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(2.90D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x7DD3FC, 3, 0.25D, 0.48F, 290L);
            SaoLodestoneFx.spawnImpactBurst(level, pt1, 0xFFFFFF, 0x38BDF8, 14, 0.26F);
            SaoLodestoneFx.triggerTieredScreenshake(pt1, 1, 0.38F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt1, 0.42F, 175L);
        }
        // Hit 2 Supersonic Thunder Exit-Pierce (ACT t=7 = 0.50s + AirDistortion & ChromaticPulse)
        if (elapsedSec >= 0.49F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 pt2 = basePos.add(right.scale(0.07D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(3.30D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFFFF, 3, 0.25D, 0.54F, 330L);
            SaoLodestoneFx.spawnImpactBurst(level, pt2, 0xFFFFFF, 0x7DD3FC, 22, 0.30F);
            SaoLodestoneFx.triggerTieredScreenshake(pt2, 2, 0.60F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(pt2, 0.66F, 220L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.48F, -0.22F, 0.20F, 185L);
        }
    }

    private static void tickLightningPiercePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 5.60m electric Lightning Pierce shaft into 18 white-cyan SAO polygon shards at 0.76s
        if (elapsedSec >= 0.76F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.07D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(0.60D));
            for (int s = 0; s < 18; s++) {
                double along = (4.90D * s) / 17.0D;
                double ang = s * 1.5707963D;
                double rad = (s % 3 == 0) ? 0.08D : 0.16D;
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0x7DD3FC : 0x38BDF8);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.58F);
            }
        }
    }

    private static void tickSonicChargeFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.07D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(2.10D));
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.25F && elapsedSec <= 0.72F) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, spearAnchor, fwd, 0xECFDF5, 0x00FF7F, 5, 0.26F);
        }
        // Sonic Boom ignition (ACT t=1 = 0.26s)
        if (elapsedSec >= 0.26F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x00FF7F, 4, 0.24D, 0.46F, 280L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(0.07D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(1.15D)), 0xFFFFFF, 0x00FF7F);
            SaoLodestoneFx.spawnImpactBurst(level, spearAnchor, 0xFFFFFF, 0x00FF7F, 18, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 2, 0.58F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.22F, 0.20F, 180L);
        }
        // High-speed Mach corridor Afterimage 2 (0.36s)
        if (elapsedSec >= 0.36F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x34D399, 4, 0.24D, 0.48F, 300L);
        }
        // Mid-charge Mach barrier break (ACT t=5 = 0.48s)
        if (elapsedSec >= 0.48F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 midPt = basePos.add(right.scale(0.07D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(2.80D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xECFDF5, 4, 0.24D, 0.52F, 320L);
            SaoLodestoneFx.spawnImpactBurst(level, midPt, 0xFFFFFF, 0x34D399, 16, 0.26F);
            SaoLodestoneFx.triggerTieredScreenshake(midPt, 2, 0.48F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, 0.18F, -0.18F, 165L);
        }
        // Deceleration exit Afterimage 4 (0.60s)
        if (elapsedSec >= 0.60F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x00FF7F, 4, 0.24D, 0.42F, 260L);
        }
    }

    private static void tickSonicChargePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 4.20m Mach-cone spring-emerald spear charge into 18 SAO polygon shards at 0.88s
        if (elapsedSec >= 0.88F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.07D)).add(0.0D, 1.17D, 0.0D).add(fwd.scale(0.55D));
            for (int s = 0; s < 18; s++) {
                double along = (3.60D * s) / 17.0D;
                double ang = s * 1.5707963D;
                double rad = 0.08D + 0.18D * (1.0D - along / 3.60D);
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0x6EE7B7 : 0x00FF7F);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.58F);
            }
        }
    }

    private static void tickSpiralPierceFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.07D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(2.25D));
        // Continuous 5-beat corkscrew venom-lime spiral sparks around the boring drill axis (0.26s..0.96s)
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.26F && elapsedSec <= 0.96F) {
            double ang = elapsedSec * 16.0D;
            Vec3 rimPt = spearAnchor.add(right.scale(Math.cos(ang) * 0.24D)).add(0.0D, Math.sin(ang) * 0.24D, 0.0D);
            Vec3 tang = right.scale(-Math.sin(ang)).add(0.0D, Math.cos(ang), 0.0D).add(fwd.scale(0.65D)).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, rimPt, tang, 0xF0FDF4, 0x32CD32, 5, 0.22F);
        }
        // Hit 1 Corkscrew Bite (ACT t=2 = 0.35s)
        if (elapsedSec >= 0.34F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x32CD32, 3, 0.26D, 0.44F, 280L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(0.07D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(1.20D)), 0xF0FDF4, 0x32CD32);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.30F);
        }
        // Hit 3 Mid-Bore Spiral Acceleration (ACT t=8 = 0.65s)
        if (elapsedSec >= 0.64F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x86EFAC, 3, 0.26D, 0.48F, 300L);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.38F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(spearAnchor, 0.36F, 155L);
        }
        // Hit 5 40% Armor-Shatter Breakthrough (ACT t=13 = 0.90s)
        if (elapsedSec >= 0.89F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 tipPt = basePos.add(right.scale(0.07D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(3.40D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF0FDF4, 3, 0.26D, 0.54F, 330L);
            SaoLodestoneFx.spawnImpactBurst(level, tipPt, 0xF0FDF4, 0x32CD32, 20, 0.28F);
            SaoLodestoneFx.triggerTieredScreenshake(tipPt, 2, 0.62F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(tipPt, 0.68F, 225L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.50F, -0.24F, 0.22F, 185L);
        }
    }

    private static void tickSpiralPiercePostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 5.20m venom-lime helical corkscrew drill into 20 SAO polygon shards at 1.10s
        if (elapsedSec >= 1.10F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.07D)).add(0.0D, 1.18D, 0.0D).add(fwd.scale(0.50D));
            for (int s = 0; s < 20; s++) {
                double frac = (double) s / 19.0D;
                double along = 4.65D * frac;
                double ang = frac * (Math.PI * 5.0D);
                double rad = 0.26D * (1.0D - frac * 0.85D);
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0x86EFAC : 0x32CD32);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.58F);
            }
        }
    }

    private static void tickDragonThrustFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.08D)).add(0.0D, 1.19D, 0.0D).add(fwd.scale(2.40D));
        // Continuous azure dragon-vortex tangential sparks during 4-hit serpentine barrage (0.33s..0.92s)
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.33F && elapsedSec <= 0.92F) {
            double ang = elapsedSec * 15.0D;
            Vec3 rimPt = spearAnchor.add(right.scale(Math.cos(ang) * 0.26D)).add(0.0D, Math.sin(ang) * 0.26D, 0.0D);
            Vec3 tang = right.scale(-Math.sin(ang)).add(0.0D, Math.cos(ang), 0.0D).add(fwd.scale(0.75D)).normalize();
            SaoLodestoneFx.spawnTangentialSlashSparks(level, rimPt, tang, 0xE0F2FE, 0x0EA5E9, 5, 0.24F);
        }
        // Hit 1 Fang 1 Lower-Left (ACT t=3 = 0.40s)
        if (elapsedSec >= 0.39F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x0EA5E9, 3, 0.26D, 0.44F, 280L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(-0.02D)).add(0.0D, 1.14D, 0.0D).add(fwd.scale(1.25D)), 0xFFFFFF, 0x0EA5E9);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.32F);
        }
        // Hit 2 Fang 2 Upper-Right (ACT t=6 = 0.55s)
        if (elapsedSec >= 0.54F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.36F);
        }
        // Hit 3 Fang 3 Rising Center-Throat (ACT t=9 = 0.70s)
        if (elapsedSec >= 0.69F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x7DD3FC, 3, 0.26D, 0.48F, 300L);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.42F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(spearAnchor, 0.40F, 160L);
        }
        // Hit 4 FINISHER Azure Dragon Heart Thrust (ACT t=12 = 0.85s)
        if (elapsedSec >= 0.84F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 tipPt = basePos.add(right.scale(0.08D)).add(0.0D, 1.19D, 0.0D).add(fwd.scale(3.60D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE0F2FE, 3, 0.26D, 0.56F, 340L);
            SaoLodestoneFx.spawnImpactBurst(level, tipPt, 0xFFFFFF, 0x0EA5E9, 22, 0.30F);
            SaoLodestoneFx.triggerTieredScreenshake(tipPt, 2, 0.66F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(tipPt, 0.72F, 235L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.52F, -0.26F, 0.24F, 195L);
        }
    }

    private static void tickDragonThrustPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 5.80m Azure Dragon Heart twin-helix lance into 22 SAO polygon shards at 1.02s
        if (elapsedSec >= 1.02F && (state.vfxBeatMask & 16) == 0) {
            state.vfxBeatMask |= 16;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.08D)).add(0.0D, 1.19D, 0.0D).add(fwd.scale(0.50D));
            for (int s = 0; s < 22; s++) {
                double frac = (double) s / 21.0D;
                double along = 5.25D * frac;
                double ang = frac * (Math.PI * 4.0D) + ((s & 1) == 0 ? 0.0D : Math.PI);
                double rad = 0.28D * (1.0D - frac * 0.85D);
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xFFFFFF : ((s % 2 == 0) ? 0x7DD3FC : 0x0EA5E9);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.60F);
            }
        }
    }

    private static void tickThousandHornetsFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.07D)).add(0.0D, 1.20D, 0.0D).add(fwd.scale(2.35D));
        // Rapid alternating amethyst-violet & venom-emerald hornet swarm sparks (0.24s..1.02s)
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.24F && elapsedSec <= 1.02F) {
            double ang = elapsedSec * 19.0D;
            Vec3 rimPt = spearAnchor.add(right.scale(Math.cos(ang) * 0.22D)).add(0.0D, Math.sin(ang) * 0.22D, 0.0D);
            int sparkCol = (state.phaseTick % 4 == 1) ? 0x9932CC : 0x34D399;
            SaoLodestoneFx.spawnTangentialSlashSparks(level, rimPt, fwd, 0xF3E8FF, sparkCol, 5, 0.24F);
        }
        // Hit 1 Hornet Swarm Opener (ACT t=2 = 0.30s)
        if (elapsedSec >= 0.29F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x9932CC, 3, 0.24D, 0.44F, 280L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(-0.01D)).add(0.0D, 1.14D, 0.0D).add(fwd.scale(1.20D)), 0xF3E8FF, 0x9932CC);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.28F);
        }
        // Hit 4 Mid-Swarm Surge (ACT t=8 = 0.60s)
        if (elapsedSec >= 0.59F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE879F9, 3, 0.24D, 0.48F, 300L);
            SaoLodestoneFx.triggerTieredScreenshake(spearAnchor, 1, 0.36F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(spearAnchor, 0.36F, 155L);
        }
        // Hit 8 FINISHER Hornet-Queen Venom Piercer (ACT t=15 = 0.95s)
        if (elapsedSec >= 0.94F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 tipPt = basePos.add(right.scale(0.07D)).add(0.0D, 1.20D, 0.0D).add(fwd.scale(3.45D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xF3E8FF, 3, 0.24D, 0.56F, 340L);
            SaoLodestoneFx.spawnImpactBurst(level, tipPt, 0xF3E8FF, 0x9932CC, 22, 0.29F);
            SaoLodestoneFx.triggerTieredScreenshake(tipPt, 2, 0.66F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(tipPt, 0.70F, 230L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.52F, -0.26F, 0.22F, 190L);
        }
    }

    private static void tickThousandHornetsPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 5.20m amethyst-emerald Hornet-Queen swarm into 22 SAO polygon shards at 1.14s
        if (elapsedSec >= 1.14F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.07D)).add(0.0D, 1.20D, 0.0D).add(fwd.scale(0.50D));
            for (int s = 0; s < 22; s++) {
                double frac = (double) s / 21.0D;
                double along = 4.65D * frac;
                double ang = s * 1.15D;
                double rad = 0.14D + 0.14D * (1.0D - frac);
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 4 == 0) ? 0xFFFFFF : ((s % 3 == 0) ? 0x34D399 : ((s % 2 == 0) ? 0xE879F9 : 0x9932CC));
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.58F);
            }
        }
    }

    private static void tickCursedPiercerFeedback(
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 spearAnchor = basePos.add(right.scale(0.07D)).add(0.0D, 1.23D, 0.0D).add(fwd.scale(2.25D));
        // Alternating toxic-lime & abyssal-violet Guilty Thorn cursed sparks during 2-stage pass-through (0.26s..0.76s)
        if (state.phaseTick % 2 == 1 && elapsedSec >= 0.26F && elapsedSec <= 0.76F) {
            int sparkCol = (state.phaseTick % 4 == 1) ? 0x32CD32 : 0x7C3AED;
            SaoLodestoneFx.spawnTangentialSlashSparks(level, spearAnchor, fwd, 0xD9F99D, sparkCol, 5, 0.24F);
        }
        // Pass-through launch Afterimage 1 (ACT t=1 = 0.26s)
        if (elapsedSec >= 0.26F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x32CD32, 3, 0.26D, 0.44F, 280L);
            SaoLodestoneFx.spawnActivationStarFlare(level,
                    basePos.add(right.scale(0.04D)).add(0.0D, 1.14D, 0.0D).add(fwd.scale(1.15D)), 0xD9F99D, 0x7C3AED);
        }
        // Hit 1 Entry Cursed Impalement (ACT t=4 = 0.44s)
        if (elapsedSec >= 0.44F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 h1Pt = basePos.add(right.scale(0.04D)).add(0.0D, 1.14D, 0.0D).add(fwd.scale(2.45D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x7C3AED, 3, 0.26D, 0.48F, 300L);
            SaoLodestoneFx.spawnImpactBurst(level, h1Pt, 0xD9F99D, 0x32CD32, 16, 0.26F);
            SaoLodestoneFx.triggerTieredScreenshake(h1Pt, 1, 0.36F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(h1Pt, 0.42F, 165L);
        }
        // Hit 2 Rising Heart-Line Cursed Extraction (ACT t=8 = 0.64s)
        if (elapsedSec >= 0.64F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 h2Pt = basePos.add(right.scale(0.07D)).add(0.0D, 1.23D, 0.0D).add(fwd.scale(3.30D));
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xD9F99D, 3, 0.26D, 0.54F, 330L);
            SaoLodestoneFx.spawnImpactBurst(level, h2Pt, 0xF5F3FF, 0x7C3AED, 20, 0.29F);
            SaoLodestoneFx.triggerTieredScreenshake(h2Pt, 2, 0.64F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(h2Pt, 0.68F, 225L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.50F, -0.26F, 0.24F, 185L);
        }
    }

    private static void tickCursedPiercerPostShatter(
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        // Shatter the 5.00m Guilty Thorn dual-tone cursed vines into 20 SAO polygon shards at 0.94s
        if (elapsedSec >= 0.94F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 origin = basePos.add(right.scale(0.07D)).add(0.0D, 1.23D, 0.0D).add(fwd.scale(0.51D));
            for (int s = 0; s < 20; s++) {
                double frac = (double) s / 19.0D;
                double along = 4.45D * frac;
                double ang = frac * (Math.PI * 4.0D) + ((s & 1) == 0 ? 0.0D : Math.PI);
                double rad = 0.24D * (1.0D - frac * 0.85D);
                Vec3 p = origin.add(fwd.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad, 0.0D);
                int col = (s % 3 == 0) ? 0xD9F99D : ((s % 2 == 0) ? 0x32CD32 : 0x7C3AED);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z), col, 0.58F);
            }
        }
    }

    private static void tickDaggerFamilyFeedback(
            String id,
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        int coreCol = switch (id) {
            case "shadow_step" -> 0xE9D5FF;
            case "crimson_fang" -> 0xFFF1F2;
            case "armor_piercer" -> 0xFEF9C3;
            case "jagged_edge" -> 0xFAF5FF;
            case "arms_breaker" -> 0xFEF3C7;
            case "venom_bite" -> 0xD9F99D;
            default -> 0xECFDF5;
        };
        int mainCol = switch (id) {
            case "viper_fang" -> 0x4ADE80;
            case "fadeless_edge" -> 0x00FA9A;
            case "shadow_step" -> 0x7E22CE;
            case "crimson_fang" -> 0xF43F5E;
            case "armor_piercer" -> 0xFFD700;
            case "jagged_edge" -> 0x8A2BE2;
            case "arms_breaker" -> 0xF59E0B;
            case "venom_bite" -> 0x22C55E;
            default -> 0x00FA9A;
        };
        Vec3 cutPt = "armor_piercer".equals(id)
                ? basePos.add(0.0D, 1.233D, 0.0D).add(right.scale(0.329D)).add(fwd.scale(2.35D))
                : ("shadow_step".equals(id)
                ? basePos.add(0.0D, 0.22D, 0.0D).add(fwd.scale(3.05D))
                : basePos.add(0.0D, 1.34D, 0.0D).add(fwd.scale(1.85D)));
        if (state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, cutPt, fwd, coreCol, mainCol, 5, 0.19F);
        }
        // Beat 1: Opening flank/blink Afterimage + activation flare
        float b1Sec = "shadow_step".equals(id) ? 0.07F : ("armor_piercer".equals(id) ? 0.18F : 0.14F);
        if (elapsedSec >= b1Sec && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, mainCol, 2, 0.28D, 0.44F, 260L);
            SaoLodestoneFx.spawnActivationStarFlare(level, cutPt, coreCol, mainCol);
        }
        // Beat 2: Mid-combo surge
        float b2Sec = switch (id) {
            case "shadow_step" -> 0.14F;
            case "armor_piercer" -> 0.28F;
            case "arms_breaker" -> 0.29F;
            case "venom_bite" -> 0.38F;
            default -> 0.32F;
        };
        if (elapsedSec >= b2Sec && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, mainCol, 2, 0.26D, 0.46F, 280L);
            SaoLodestoneFx.spawnImpactBurst(level, cutPt, coreCol, mainCol, 14, 0.23F);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, "armor_piercer".equals(id) ? 0.46F : 0.30F);
            if ("armor_piercer".equals(id) || "shadow_step".equals(id)) {
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.56F, 195L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.42F, -0.22F, 0.20F, 165L);
            }
        }
        // Beat 3: Finisher impact + calibrated screenshake & AirDistortion
        float b3Sec = switch (id) {
            case "viper_fang" -> 0.48F;
            case "fadeless_edge" -> 0.52F;
            case "crimson_fang" -> 0.62F;
            case "jagged_edge" -> 0.58F;
            case "arms_breaker" -> 0.58F;
            case "venom_bite" -> 0.58F;
            default -> 99.0F;
        };
        if (elapsedSec >= b3Sec && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, coreCol, 3, 0.26D, 0.50F, 300L);
            SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFFFFF, mainCol, 18, 0.26F);
            SaoLodestoneFx.triggerTieredScreenshake(cutPt, 2, "arms_breaker".equals(id) ? 0.56F : 0.44F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cutPt, 0.54F, 190L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.38F, -0.20F, 0.18F, 155L);
        }
    }

    private static void tickDaggerFamilyPostShatter(
            String id,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        float shatterSec = switch (id) {
            case "rapid_bite" -> 0.52F;
            case "shadow_step", "viper_fang" -> 0.58F;
            case "armor_piercer" -> 0.56F;
            case "fadeless_edge" -> 0.66F;
            case "jagged_edge", "crimson_fang", "venom_bite" -> 0.76F;
            case "arms_breaker" -> 0.88F;
            default -> 0.68F;
        };
        if (elapsedSec >= shatterSec && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            int col = switch (id) {
                case "viper_fang" -> 0x4ADE80;
                case "shadow_step" -> 0x7E22CE;
                case "crimson_fang" -> 0xF43F5E;
                case "armor_piercer" -> 0xFFD700;
                case "jagged_edge" -> 0x8A2BE2;
                case "arms_breaker" -> 0xF59E0B;
                case "venom_bite" -> 0x22C55E;
                default -> 0x00FA9A;
            };
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(1.85D));
            for (int s = 0; s < 14; s++) {
                double ang = (Math.PI * 2.0D * s) / 14.0D;
                Vec3 p = center.add(right.scale(Math.cos(ang) * 0.95D)).add(0.0D, Math.sin(ang) * 0.42D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.28D, p.y), p.z), (s % 3 == 0) ? 0xFFFFFF : col, 0.48F);
            }
        }
    }

    private static void tickScytheFamilyFeedback(
            String id,
            Level level,
            LivingEntity player,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        int coreCol = "reapers_guillotine".equals(id) ? 0xFDF4FF : 0xFAF5FF;
        int mainCol = "reapers_guillotine".equals(id) ? 0xC026D3 : 0xA855F7;
        Vec3 reaperCenter = "grim_tornado".equals(id)
                ? basePos.add(0.0D, 1.24D, 0.0D)
                : basePos.add(0.0D, 1.36D, 0.0D).add(fwd.scale(2.45D));
        if (state.phaseTick % 2 == 1) {
            SaoLodestoneFx.spawnTangentialSlashSparks(level, reaperCenter, fwd, coreCol, mainCol, 6, 0.24F);
        }
        if ("death_reap".equals(id)) {
            if (elapsedSec >= 0.48F && (state.vfxBeatMask & 1) == 0) {
                state.vfxBeatMask |= 1;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xA855F7, 2, 0.30D, 0.46F, 280L);
                SaoLodestoneFx.spawnImpactBurst(level, reaperCenter, 0xFAF5FF, 0xA855F7, 16, 0.25F);
                SaoLodestoneFx.triggerTieredScreenshake(reaperCenter, 1, 0.38F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(reaperCenter, 0.46F, 175L);
            }
            if (elapsedSec >= 0.73F && (state.vfxBeatMask & 2) == 0) {
                state.vfxBeatMask |= 2;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xC026D3, 2, 0.30D, 0.52F, 320L);
                SaoLodestoneFx.spawnActivationStarFlare(level, reaperCenter, 0xFFFFFF, 0xC026D3);
                SaoLodestoneFx.spawnImpactBurst(level, reaperCenter, 0xFFFFFF, 0xC026D3, 22, 0.28F);
                SaoLodestoneFx.triggerTieredScreenshake(reaperCenter, 2, 0.60F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(reaperCenter, 0.66F, 220L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.22F, 180L);
            }
            return;
        }
        if ("grim_tornado".equals(id)) {
            if (elapsedSec >= 0.43F && (state.vfxBeatMask & 1) == 0) {
                state.vfxBeatMask |= 1;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xA855F7, 3, 0.28D, 0.46F, 280L);
                SaoLodestoneFx.spawnImpactBurst(level, reaperCenter, 0xFAF5FF, 0xA855F7, 16, 0.25F);
                SaoLodestoneFx.triggerTieredScreenshake(reaperCenter, 1, 0.36F);
            }
            if (elapsedSec >= 0.68F && (state.vfxBeatMask & 2) == 0) {
                state.vfxBeatMask |= 2;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xC026D3, 3, 0.28D, 0.48F, 300L);
                SaoLodestoneFx.spawnImpactBurst(level, reaperCenter.add(0.0D, 0.16D, 0.0D), 0xF5D0FE, 0xC026D3, 18, 0.27F);
                SaoLodestoneFx.triggerTieredScreenshake(reaperCenter, 1, 0.44F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(reaperCenter, 0.52F, 190L);
            }
            if (elapsedSec >= 0.98F && (state.vfxBeatMask & 4) == 0) {
                state.vfxBeatMask |= 4;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE879F9, 3, 0.28D, 0.54F, 330L);
                SaoLodestoneFx.spawnActivationStarFlare(level, reaperCenter.add(0.0D, 0.22D, 0.0D), 0xFFFFFF, 0xC026D3);
                SaoLodestoneFx.spawnImpactBurst(level, reaperCenter.add(0.0D, 0.20D, 0.0D), 0xFFFFFF, 0xE879F9, 24, 0.30F);
                SaoLodestoneFx.triggerTieredScreenshake(reaperCenter, 2, 0.66F);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(reaperCenter, 0.72F, 235L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.50F, -0.26F, 0.24F, 190L);
            }
            return;
        }
        // reapers_guillotine (Impact @ 0.55s = f33 -> ZERO premature midair shake or ground burst!)
        if (elapsedSec >= 0.54F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 groundCand = basePos.add(fwd.scale(2.85D)).add(0.0D, 0.16D, 0.0D);
            Vec3 groundImpact = SkillGroundSurface.sample(level, groundCand);
            Vec3 hitPos = groundImpact != null ? groundImpact : groundCand;
            AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xC026D3, 2, 0.30D, 0.54F, 340L);
            spawnRadialGroundDust(level, hitPos, 8, 2.2D, null, null);
            SaoLodestoneFx.spawnActivationStarFlare(level, hitPos.add(0.0D, 0.35D, 0.0D), 0xFFFFFF, 0xC026D3);
            SaoLodestoneFx.spawnImpactBurst(level, hitPos.add(0.0D, 0.28D, 0.0D), 0xFDF4FF, 0xC026D3, 24, 0.29F);
            SaoLodestoneFx.triggerTieredScreenshake(hitPos, 2, 0.68F);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(hitPos, 0.74F, 240L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.52F, -0.28F, 0.26F, 195L);
        }
    }

    private static void tickScytheFamilyPostShatter(
            String id,
            ClientSwordSkillManager.ClientSkillState state,
            Vec3 basePos,
            Vec3 fwd,
            float elapsedSec
    ) {
        float shatterSec = "grim_tornado".equals(id) ? 1.24F : 1.06F;
        if (elapsedSec >= shatterSec && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            int col = "reapers_guillotine".equals(id) ? 0xC026D3 : 0xA855F7;
            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 center = "grim_tornado".equals(id)
                    ? basePos.add(0.0D, 1.24D, 0.0D)
                    : basePos.add(0.0D, 1.32D, 0.0D).add(fwd.scale(2.45D));
            int count = "grim_tornado".equals(id) ? 22 : 18;
            for (int s = 0; s < count; s++) {
                double ang = (Math.PI * 2.0D * s) / count;
                double rad = "grim_tornado".equals(id) ? 2.45D : 1.85D;
                Vec3 p = center.add(right.scale(Math.cos(ang) * rad)).add(fwd.scale(Math.sin(ang) * rad * 0.55D));
                SaoPolygonShardManager.spawnRibbonShatter(
                        new Vec3(p.x, Math.max(basePos.y + 0.30D, p.y), p.z),
                        (s % 3 == 0) ? 0xFAF5FF : ((s % 2 == 0) ? col : 0xE879F9), 0.62F);
            }
        }
    }

    private static void spawnRadialGroundDust(Level level, Vec3 center, int count, double radius,
                                              String optionalArc, String optionalBead) {
        for (int i = 0; i < count; i++) {
            double theta = (Math.PI * 2.0D * i) / count;
            double dx = Math.cos(theta);
            double dz = Math.sin(theta);
            Vec3 surface = SkillGroundSurface.sampleAlong(level, center, center.add(dx * radius, 0.0D, dz * radius));
            if (surface == null) continue;
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "epicfight:dust_expansive",
                    surface.x, surface.y, surface.z, dx * 0.42D, 0.18D, dz * 0.42D);
            if (optionalArc != null && i % 2 == 0) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, optionalArc,
                        surface.x, surface.y + 0.35D, surface.z, dx * 0.20D, 0.22D, dz * 0.20D);
            }
            if (optionalBead != null && i % 2 == 0) {
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, optionalBead,
                        surface.x, surface.y + 0.55D, surface.z, dx * 0.24D, 0.26D, dz * 0.24D);
            }
        }
    }

    private static void spawnLodestoneSparks(Level level, boolean lodestoneLoaded, Vec3 origin, Vec3 fwd,
                                             int rgb, int count, float scale, boolean forwardStream) {
        if (!lodestoneLoaded) return;
        Color cCore = new Color(255, 255, 255);
        Color cMain = new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);
        try {
            for (int i = 0; i < count; i++) {
                Vec3 p = origin.add((RNG.nextDouble() - 0.5D) * 1.35D, (RNG.nextDouble() - 0.45D) * 1.15D,
                        (RNG.nextDouble() - 0.5D) * 1.35D);
                Vec3 vel = forwardStream
                        ? fwd.scale(0.32D + RNG.nextDouble() * 0.28D).add((RNG.nextDouble() - 0.5D) * 0.12D, (RNG.nextDouble() - 0.5D) * 0.12D, (RNG.nextDouble() - 0.5D) * 0.12D)
                        : new Vec3((RNG.nextDouble() - 0.5D) * 0.34D, 0.08D + RNG.nextDouble() * 0.22D, (RNG.nextDouble() - 0.5D) * 0.34D);
                boolean star = !forwardStream && i % 2 == 0;
                WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                        .setColorData(ColorParticleData.create(star ? cCore : cMain, cMain).build())
                        .setScaleData(GenericParticleData.create(scale, 0.02F).build())
                        .setTransparencyData(GenericParticleData.create(0.95F, 0.0F).build())
                        .setMotion(vel)
                        .setLifetime(7 + RNG.nextInt(5))
                        .setFullBrightLighting()
                        .enableNoClip()
                        .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                        .spawn(level, p.x, p.y, p.z);
            }
        } catch (Throwable ignored) {}
    }

    private static void spawnLodestoneBurst(Level level, boolean lodestoneLoaded, Vec3 center,
                                            int coreRgb, int outerRgb, int count, float scale) {
        if (!lodestoneLoaded) return;
        Color cCore = new Color((coreRgb >> 16) & 255, (coreRgb >> 8) & 255, coreRgb & 255);
        Color cOut = new Color((outerRgb >> 16) & 255, (outerRgb >> 8) & 255, outerRgb & 255);
        try {
            for (int i = 0; i < count; i++) {
                double theta = (Math.PI * 2.0D * i) / count;
                double radSpd = 0.26D + RNG.nextDouble() * 0.34D;
                Vec3 vel = new Vec3(Math.cos(theta) * radSpd, 0.18D + RNG.nextDouble() * 0.30D, Math.sin(theta) * radSpd);
                boolean star = (i % 2 == 0);
                WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                        .setColorData(ColorParticleData.create(cCore, cOut).build())
                        .setScaleData(GenericParticleData.create(scale, 0.02F).build())
                        .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                        .setSpinData(SpinParticleData.create(star ? 0.32F : -0.32F).build())
                        .setMotion(vel)
                        .setLifetime(8 + RNG.nextInt(5))
                        .setFullBrightLighting()
                        .enableNoClip()
                        .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                        .spawn(level, center.x, center.y + 0.15D, center.z);
            }
        } catch (Throwable ignored) {}
    }

    private static void addLodestoneShake(boolean lodestoneLoaded, Vec3 pos, int duration, float strength) {
        if (!lodestoneLoaded) return;
        try {
            ScreenshakeHandler.addScreenshake(
                    ScreenshakeBuilder.create()
                            .setDuration(duration)
                            .setStrength(strength, 0.0F)
                            .setEasing(Easing.EXPO_OUT)
                            .placedAt(pos, 26.0F)
                            .build()
            );
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // CAMERA SCREENSHAKE & FOV CURVES FOR ALL HANDLED SKILLS
    // =========================================================================

    public static void spawnGrandGorgeImpact(Level level, Vec3 impact) {
        boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");
        if (SkillGroundSurface.sample(level, impact) != null) {
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                    impact.x, impact.y, impact.z, 0.0D, 0.0D, 0.0D);
            spawnRadialGroundDust(level, impact, 12, 2.70D, null, null);
            SaoLodestoneFx.spawnActivationStarFlare(level, impact.add(0.0D, 0.42D, 0.0D), 0xFEF3C7, 0xEA580C);
            spawnLodestoneBurst(level, lodestoneLoaded, impact.add(0.0D, 0.22D, 0.0D), 0xFEF3C7, 0xEA580C, 26, 0.28F);
            SaoPolygonShardManager.spawnImpactBurst(impact.add(0.0D, 0.25D, 0.0D), 0xEA580C, 1.35F, 22);
        }
        SaoLodestoneFx.triggerTieredScreenshake(impact, 3, 0.70F);
        com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                impact.add(0.0D, 0.58D, 0.0D), 0.68F, 275L);
        com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                0.52F, -0.28F, 0.28F, 200L);
        addLodestoneShake(lodestoneLoaded, impact, 12, 0.70F);
    }

    static float[] computeGrandGorgeImpactShake(float secondsSinceImpact) {
        return computeImpactShake(secondsSinceImpact, 2.35F);
    }

    public static float[] computeScreenshakeOffsets(String skillId, float elapsedSec) {
        if (!isHandled(skillId) || elapsedSec < 0.0F || usesServerGroundImpact(skillId)) {
            return new float[] {0.0F, 0.0F, 0.0F};
        }
        float peakTime;
        float amp;
        if (isGroundSlamSkill(skillId)) {
            peakTime = getGroundImpactSeconds(skillId);
            amp = switch (skillId) {
                case "avalanche_smash", "calamity_crusher", "skull_splitter" -> 2.35F;
                case "rift_cleaver", "anvil_strike", "lisbeth_masterwork", "earth_shaker", "meteor_crush" -> 1.90F;
                case "lightning_fall" -> 1.12F;
                default -> 1.55F;
            };
        } else if (isHeavyWeapon(skillId)) {
            peakTime = switch (skillId) {
                case "blast" -> 0.50F;
                case "dragon_roar", "demonic_roar" -> 0.62F;
                default -> 0.56F;
            };
            amp = switch (skillId) {
                case "blast" -> 1.65F;
                case "dragon_roar", "demonic_roar" -> 1.85F;
                default -> 1.35F;
            };
        } else {
            peakTime = switch (skillId) {
                case "meteor_fall" -> 0.68F;
                case "falling_star" -> 0.44F;
                case "embrace", "fell_crescent" -> 0.40F;
                case "flashing_penetrator", "flash_blow", "vertical" -> 0.30F;
                case "uppercut" -> 0.35F;
                case "golden_radiance", "blood_rose_bloom" -> 0.52F;
                case "horizontal", "kasumi", "viper_fang", "splash" -> 0.24F;
                default -> 0.36F;
            };
            amp = switch (skillId) {
                case "flashing_penetrator" -> 1.24F;
                case "shooting_star", "crucifixion", "star_splash", "stardust_splash",
                     "hiougi", "reaver", "dragon_thrust",
                     "meteor_fall",
                     "golden_radiance", "blood_rose_bloom", "flash_blow", "embrace", "holy_cross", "sacred_lance",
                     "scarlet_cross", "neutron", "slashing_ray", "serration_wave", "falling_star", "glacial_flash" -> 1.05F;
                default -> 0.65F;
            };
        }
        return computeImpactShake(elapsedSec - peakTime, amp);
    }

    private static float[] computeImpactShake(float dt, float amp) {
        if (dt < 0.0F || dt > 0.38F) return new float[] {0.0F, 0.0F, 0.0F};
        float decay = (float) Math.exp(-8.5D * dt);
        float pitch = (float) Math.sin(dt * 72.0D) * amp * decay;
        float yaw = (float) Math.cos(dt * 64.0D) * amp * 0.72F * decay;
        float roll = (float) Math.sin(dt * 54.0D) * amp * 0.55F * decay;
        return new float[] {pitch, yaw, roll};
    }

    static float computeFovOffset(String skillId, float elapsedSec) {
        if (!isHandled(skillId) || elapsedSec < 0.0F || elapsedSec > 1.98F) return 0.0F;
        if ("blood_rose_bloom".equals(skillId)) {
            if (elapsedSec > 1.65F) return 0.0F;
            if (elapsedSec <= 0.35F) {
                // PRE knightly crimson rose salute (0.00s -> 0.35s): inward focus pullback
                float u = Mth.clamp(elapsedSec / 0.35F, 0.0F, 1.0F);
                return -2.25F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.96F) {
                // ACT Hits 1..3 zigzag crimson petal dance (0.35s -> 0.96s)
                float t = Mth.clamp((elapsedSec - 0.35F) / 0.61F, 0.0F, 1.0F);
                return 3.40F * (float) Math.exp(-3.4D * t);
            }
            // ACT Hit 4 Grand Blood Rose Bloom finale & Zanshin fade (0.96s -> 1.65s)
            float t = Mth.clamp((elapsedSec - 0.96F) / 0.69F, 0.0F, 1.0F);
            return 5.00F * (float) Math.exp(-4.6D * t);
        }
        if ("golden_radiance".equals(skillId)) {
            if (elapsedSec > 1.80F) return 0.0F;
            if (elapsedSec <= 0.35F) {
                // PRE Integrity Knight Fragrant Olive salute (0.00s -> 0.35s): inward focus pullback
                float u = Mth.clamp(elapsedSec / 0.35F, 0.0F, 1.0F);
                return -2.35F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.01F) {
                // ACT Hits 1..2 Golden X-Cross sacred dance (0.35s -> 1.01s)
                float t = Mth.clamp((elapsedSec - 0.35F) / 0.66F, 0.0F, 1.0F);
                return 3.25F * (float) Math.exp(-3.2D * t);
            }
            // ACT Hit 3 Grand Golden Radiance soaring halo finale & Zanshin fade (1.01s -> 1.80s)
            float t = Mth.clamp((elapsedSec - 1.01F) / 0.79F, 0.0F, 1.0F);
            return 5.10F * (float) Math.exp(-4.5D * t);
        }
        if ("holy_judgement".equals(skillId)) {
            if (elapsedSec > 1.95F) return 0.0F;
            if (elapsedSec <= 0.35F) {
                // PRE tower-shield raise & oath start (0.00s -> 0.35s)
                float u = Mth.clamp(elapsedSec / 0.35F, 0.0F, 1.0F);
                return -2.20F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.88F) {
                // ACT Skyward Oath summoning 4 giant light swords (0.35s -> 0.88s): deep dramatic pullback
                float u = Mth.clamp((elapsedSec - 0.35F) / 0.53F, 0.0F, 1.0F);
                return Mth.lerp(u * u * (3.0F - 2.0F * u), -2.20F, -3.40F);
            }
            // ACT Decree Slam & Sky Swords detonation burst + bastion Zanshin fade (0.88s -> 1.95s)
            float t = Mth.clamp((elapsedSec - 0.88F) / 1.07F, 0.0F, 1.0F);
            return 5.65F * (float) Math.exp(-4.2D * t);
        }
        if ("immortal_hex_shield".equals(skillId)) {
            if (elapsedSec > 1.60F) return 0.0F;
            if (elapsedSec <= 0.10F) {
                float u = Mth.clamp(elapsedSec / 0.10F, 0.0F, 1.0F);
                return -1.45F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.08F) {
                // Steady locked fortress focus during 6-plate Immortal Object hold
                float u = Mth.clamp((elapsedSec - 0.10F) / 0.98F, 0.0F, 1.0F);
                return Mth.lerp(u, -1.45F, -0.95F);
            }
            // ACT t=20 (1.08s -> 1.60s) Hex Barrier release shockwave burst
            float t = Mth.clamp((elapsedSec - 1.08F) / 0.52F, 0.0F, 1.0F);
            return 3.85F * (float) Math.exp(-4.8D * t);
        }
        if ("divine_cross".equals(skillId)) {
            if (elapsedSec > 1.45F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -2.10F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.72F) {
                // ACT Hit 1 shield-bash + horizontal crossbar sweep
                float t = Mth.clamp((elapsedSec - 0.25F) / 0.47F, 0.0F, 1.0F);
                return 2.90F * (float) Math.exp(-3.4D * t);
            }
            // ACT Hit 2 vertical crossbar cleave + 15m cross beam release
            float t = Mth.clamp((elapsedSec - 0.72F) / 0.73F, 0.0F, 1.0F);
            return 4.95F * (float) Math.exp(-4.5D * t);
        }
        if ("sacred_lance".equals(skillId)) {
            if (elapsedSec > 1.10F) return 0.0F;
            if (elapsedSec <= 0.20F) {
                // PRE hip-draw phalanx shield lock (0.00s -> 0.20s): crisp inward focus pullback
                float u = Mth.clamp(elapsedSec / 0.20F, 0.0F, 1.0F);
                return -2.40F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.39F) {
                // ACT t=1..4 high-speed shield-couched lance acceleration
                float t = Mth.clamp((elapsedSec - 0.20F) / 0.19F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 2.80F, 4.10F);
            }
            // ACT t=4 (0.40s) peak supersonic pierce-through burst & Zanshin fade (0.39s -> 1.10s)
            float t = Mth.clamp((elapsedSec - 0.39F) / 0.71F, 0.0F, 1.0F);
            return 5.15F * (float) Math.exp(-4.6D * t);
        }
        if ("holy_cross".equals(skillId)) {
            if (elapsedSec > 1.20F) return 0.0F;
            if (elapsedSec <= 0.20F) {
                float u = Mth.clamp(elapsedSec / 0.20F, 0.0F, 1.0F);
                return -1.95F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.78F) {
                // ACT Hits 1..2 horizontal + vertical cross carve
                float t = Mth.clamp((elapsedSec - 0.20F) / 0.58F, 0.0F, 1.0F);
                return 2.75F * (float) Math.exp(-3.0D * t);
            }
            // ACT Hit 3 (0.80s) Paladin Shield-Ram cross-seal detonation & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.78F) / 0.42F, 0.0F, 1.0F);
            return 4.65F * (float) Math.exp(-4.8D * t);
        }
        if ("radiant_counter".equals(skillId)) {
            if (elapsedSec > 0.95F) return 0.0F;
            if (elapsedSec <= 0.10F) {
                float u = Mth.clamp(elapsedSec / 0.10F, 0.0F, 1.0F);
                return -1.75F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.52F) {
                // ACT Hit 1 shield-parry guard deflect tension
                float t = Mth.clamp((elapsedSec - 0.10F) / 0.42F, 0.0F, 1.0F);
                return Mth.lerp(t, -1.75F, 1.65F);
            }
            // ACT Hit 2 (0.55s) blazing +34° Radiant Riposte Cleave & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.52F) / 0.43F, 0.0F, 1.0F);
            return 4.45F * (float) Math.exp(-4.8D * t);
        }
        if ("aegis_bash".equals(skillId)) {
            if (elapsedSec > 1.00F) return 0.0F;
            if (elapsedSec <= 0.15F) {
                float u = Mth.clamp(elapsedSec / 0.15F, 0.0F, 1.0F);
                return -2.05F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.38F) {
                // ACT t=1..5 armored Aegis greatshield charge
                float t = Mth.clamp((elapsedSec - 0.15F) / 0.23F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 1.40F, 3.10F);
            }
            // ACT Hit 1 (0.40s) heavy battering impact burst & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.38F) / 0.62F, 0.0F, 1.0F);
            return 4.75F * (float) Math.exp(-4.6D * t);
        }
        if ("swift_lunge".equals(skillId)) {
            if (elapsedSec > 0.90F) return 0.0F;
            if (elapsedSec <= 0.15F) {
                // PRE 2H spear hip-draw coil (0.00s -> 0.15s): crisp inward focus pullback
                float u = Mth.clamp(elapsedSec / 0.15F, 0.0F, 1.0F);
                return -1.95F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.34F) {
                // ACT t=1..3 polearm lunge surge acceleration
                float t = Mth.clamp((elapsedSec - 0.15F) / 0.19F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 1.50F, 3.20F);
            }
            // ACT Hit 1 (0.35s) crisp sky-blue spear pierce burst & Zanshin fade (0.34s -> 0.90s)
            float t = Mth.clamp((elapsedSec - 0.34F) / 0.56F, 0.0F, 1.0F);
            return 4.50F * (float) Math.exp(-4.8D * t);
        }
        if ("parallel_sting".equals(skillId)) {
            if (elapsedSec > 1.20F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                // PRE 2H spear coil (0.00s -> 0.25s): crisp inward focus pullback
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -2.00F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.67F) {
                // ACT Hit 1 Sting 1 surge (0.25s -> 0.67s)
                float t = Mth.clamp((elapsedSec - 0.25F) / 0.42F, 0.0F, 1.0F);
                return 2.95F * (float) Math.exp(-3.0D * t);
            }
            // ACT Hit 2 Sting 2 deeper pierce burst & Zanshin fade (0.67s -> 1.20s)
            float t = Mth.clamp((elapsedSec - 0.67F) / 0.53F, 0.0F, 1.0F);
            return 4.65F * (float) Math.exp(-4.8D * t);
        }
        if ("lightning_pierce".equals(skillId)) {
            if (elapsedSec > 1.00F) return 0.0F;
            if (elapsedSec <= 0.15F) {
                // PRE tucked lightning-blitz coil (0.00s -> 0.15s)
                float u = Mth.clamp(elapsedSec / 0.15F, 0.0F, 1.0F);
                return -2.15F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.47F) {
                // ACT Hit 1 Entry Flash-Pierce blitz acceleration (0.15s -> 0.47s)
                float t = Mth.clamp((elapsedSec - 0.15F) / 0.32F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 2.40F, 3.60F);
            }
            // ACT Hit 2 Supersonic Thunder Exit-Pierce burst & Zanshin fade (0.47s -> 1.00s)
            float t = Mth.clamp((elapsedSec - 0.47F) / 0.53F, 0.0F, 1.0F);
            return 5.05F * (float) Math.exp(-4.8D * t);
        }
        if ("sonic_charge".equals(skillId)) {
            if (elapsedSec > 1.15F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                // PRE sprinter pneumatic coil pullback (0.00s -> 0.25s)
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -2.55F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.52F) {
                // ACT t=1..5 supersonic sonic-boom blitz rush (0.25s -> 0.52s)
                float t = Mth.clamp((elapsedSec - 0.25F) / 0.27F, 0.0F, 1.0F);
                return 5.40F * (float) Math.exp(-2.1D * t);
            }
            // ACT t=6..9 aerodynamic brake & Zanshin fade (0.52s -> 1.15s)
            float t = Mth.clamp((elapsedSec - 0.52F) / 0.63F, 0.0F, 1.0F);
            return 3.10F * (float) Math.exp(-4.8D * t);
        }
        if ("spiral_pierce".equals(skillId)) {
            if (elapsedSec > 1.40F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                // PRE corkscrew torque hip coil (0.00s -> 0.25s)
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -2.25F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.88F) {
                // ACT Hits 1..4 escalating helical drill climb (0.25s -> 0.88s)
                float t = Mth.clamp((elapsedSec - 0.25F) / 0.63F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 1.80F, 3.40F);
            }
            // ACT Hit 5 (0.88s -> 1.40s) 40% armor-pierce breakthrough burst & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.88F) / 0.52F, 0.0F, 1.0F);
            return 5.10F * (float) Math.exp(-4.8D * t);
        }
        if ("dragon_thrust".equals(skillId)) {
            if (elapsedSec > 1.30F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                // PRE Azure Dragon coil pullback (0.00s -> 0.25s)
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -2.35F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.82F) {
                // ACT Hits 1..3 serpentine Dragon-Fang surge climb (0.25s -> 0.82s)
                float t = Mth.clamp((elapsedSec - 0.25F) / 0.57F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 1.90F, 3.55F);
            }
            // ACT Hit 4 (0.82s -> 1.30s) Azure Dragon Heart Finisher burst & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.82F) / 0.48F, 0.0F, 1.0F);
            return 5.30F * (float) Math.exp(-4.8D * t);
        }
        if ("thousand_hornets".equals(skillId)) {
            if (elapsedSec > 1.45F) return 0.0F;
            if (elapsedSec <= 0.20F) {
                // PRE Hornet-Coil pullback (0.00s -> 0.20s)
                float u = Mth.clamp(elapsedSec / 0.20F, 0.0F, 1.0F);
                return -2.20F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.92F) {
                // ACT Hits 1..7 rapid hornet-nest rosette climb (0.20s -> 0.92s)
                float t = Mth.clamp((elapsedSec - 0.20F) / 0.72F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 1.70F, 3.45F);
            }
            // ACT Hit 8 (0.92s -> 1.45s) Hornet-Queen Finisher burst & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.92F) / 0.53F, 0.0F, 1.0F);
            return 5.25F * (float) Math.exp(-4.8D * t);
        }
        if ("cursed_piercer".equals(skillId)) {
            if (elapsedSec > 1.20F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                // PRE Guilty Thorn cursed coil pullback (0.00s -> 0.25s)
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -2.20F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.62F) {
                // ACT Hit 1 Entry Cursed Impalement blitz (0.25s -> 0.62s)
                float t = Mth.clamp((elapsedSec - 0.25F) / 0.37F, 0.0F, 1.0F);
                return Mth.lerp(t * t * (3.0F - 2.0F * t), 2.15F, 3.45F);
            }
            // ACT Hit 2 (0.62s -> 1.20s) Rising Heart-Line Cursed Extraction burst & Zanshin fade
            float t = Mth.clamp((elapsedSec - 0.62F) / 0.58F, 0.0F, 1.0F);
            return 5.10F * (float) Math.exp(-4.8D * t);
        }
        if ("death_reap".equals(skillId) || "grim_tornado".equals(skillId) || "reapers_guillotine".equals(skillId)) {
            float totalSec = "grim_tornado".equals(skillId) ? 1.70F : 1.45F;
            if (elapsedSec > totalSec) return 0.0F;
            float preEnd = "reapers_guillotine".equals(skillId) ? 0.25F : 0.30F;
            if (elapsedSec <= preEnd) {
                float u = Mth.clamp(elapsedSec / preEnd, 0.0F, 1.0F);
                return -2.25F * (u * u * (3.0F - 2.0F * u));
            }
            float peakSec = "grim_tornado".equals(skillId) ? 0.98F : ("reapers_guillotine".equals(skillId) ? 0.54F : 0.72F);
            if (elapsedSec < peakSec) {
                float u = Mth.clamp((elapsedSec - preEnd) / Math.max(0.10F, peakSec - preEnd), 0.0F, 1.0F);
                return Mth.lerp(u * u * (3.0F - 2.0F * u), 1.80F, 3.30F);
            }
            float t = Mth.clamp((elapsedSec - peakSec) / Math.max(0.20F, totalSec - peakSec), 0.0F, 1.0F);
            return 5.15F * (float) Math.exp(-4.4D * t);
        }
        boolean heavy = isHeavyWeapon(skillId);
        SwordSkillDefinition def = com.saofulldive.common.combat.skill.SwordSkillRegistry.getOrDefault(skillId);
        float preEnd = def != null ? Math.max(0.05F, def.preMotionTicks() * 0.05F) : (heavy ? 0.32F : 0.18F);
        if (elapsedSec <= preEnd) {
            float u = Mth.clamp(elapsedSec / preEnd, 0.0F, 1.0F);
            return -(heavy ? 2.15F : 1.35F) * (u * u * (3.0F - 2.0F * u));
        }
        float dt = elapsedSec - preEnd;
        float burst = (isThrustSkill(skillId) || "dragon_roar".equals(skillId) || "demonic_roar".equals(skillId)
                || "holy_judgement".equals(skillId) || "golden_radiance".equals(skillId) || "blood_rose_bloom".equals(skillId))
                ? 4.20F : (heavy ? 3.50F : 2.35F);
        return burst * (float) Math.exp(-4.8D * dt);
    }

    private static boolean isHeavyWeapon(String id) {
        return switch (id) {
            case "blast", "avalanche_smash", "calamity_crusher", "dragon_roar", "demonic_roar",
                 "full_swing", "earth_shaker", "raging_storm", "mighty_blow", "back_rush",
                 "brutal_cleave", "rift_cleaver", "laughing_execution", "whirlwind", "skull_splitter",
                 "grand_gorge_slam", "earth_cleave", "iron_breaker",
                 "anvil_strike", "lisbeth_masterwork", "hurricane", "meteor_crush", "tremor_slam",
                 "reapers_guillotine", "holy_judgement" -> true;
            default -> false;
        };
    }

    private static boolean isThrustSkill(String id) {
        return switch (id) {
            case "blast", "linear", "rapier_parallel_sting", "triangular", "quadruple_pain",
                 "crucifixion", "star_splash", "flashing_penetrator", "shooting_star",
                 "splash", "crimson_splash", "stardust_splash", "embrace", "flash_blow", "sacred_lance",
                 "neutron", "glacial_flash", "guilty_skewer", "scarlet_cross",
                 "armor_piercer", "shadow_step",
                 "parallel_sting", "spiral_pierce", "cursed_piercer", "sonic_charge", "swift_lunge", "thousand_hornets",
                 "lightning_pierce", "dragon_thrust" -> true;
            default -> false;
        };
    }

    private static boolean shouldSpawnMirage(String id) {
        return switch (id) {
            case "blast", "flashing_penetrator", "shooting_star", "star_splash", "stardust_splash", "crucifixion",
                 "embrace", "flash_blow", "golden_radiance", "blood_rose_bloom", "meteor_fall", "lightning_fall",
                 "oblique", "neutron", "glacial_flash", "scarlet_cross", "fell_crescent", "falling_star", "treble_scythe",
                 "tsujikaze", "zekkuu", "gengetsu", "ukifune", "tsumujiguruma", "hiougi", "kasumi", "tsukikage",
                 "rapid_bite", "fadeless_edge", "shadow_step", "jagged_edge", "venom_bite", "crimson_fang",
                 "whirlwind", "raging_storm", "back_rush", "dragon_thrust",
                 "hurricane", "grim_tornado", "calamity_crusher", "dragon_roar", "demonic_roar", "full_swing", "brutal_cleave", "mighty_blow", "rift_cleaver", "earth_shaker", "skull_splitter", "laughing_execution", "grand_gorge_slam", "anvil_strike", "lisbeth_masterwork", "tremor_slam", "meteor_crush" -> true;
            default -> false;
        };
    }

    private static double getStrikeReach(String id) {
        if (isThrustSkill(id)) return 3.2D;
        if (isHeavyWeapon(id)) return 2.55D;
        return 2.25D;
    }
}
