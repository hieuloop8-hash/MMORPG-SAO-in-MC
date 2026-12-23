package com.saofulldive.client.combat;

import net.minecraft.world.entity.LivingEntity;
import com.saofulldive.SAOModMain;
import com.saofulldive.client.renderer.effect.AfterimageRenderer;
import com.saofulldive.client.renderer.effect.EugeoSpiritRenderer;
import com.saofulldive.client.renderer.effect.MultiLayeredSlashRibbonRenderer;
import com.saofulldive.client.renderer.effect.SaoPolygonShardManager;
import com.saofulldive.client.renderer.effect.SaoSkillSpecialVfxRenderer;
import com.saofulldive.client.renderer.effect.WeaponGlowRenderer;
import com.saofulldive.client.renderer.effect.lodestone.SaoLodestoneFx;
import com.saofulldive.common.combat.EpicFightWoMBridge;
import com.saofulldive.common.combat.SwordSheatheManager;
import com.saofulldive.common.combat.skill.ExternalCompatBridge;
import com.saofulldive.common.combat.skill.SkillPhase;
import com.saofulldive.common.combat.skill.SwordSkillDefinition;
import com.saofulldive.common.combat.skill.SwordSkillEngine;
import com.saofulldive.common.combat.skill.SwordSkillRegistry;
import com.saofulldive.common.combat.skill.WeaponIdentityHelper;
import com.saofulldive.common.item.weapon.base.SAOSwordItem;
import com.saofulldive.common.network.packet.s2c.SwordSkillImpactS2CPacket;
import com.saofulldive.common.network.packet.s2c.SyncSwordSkillCooldownsS2CPacket;
import com.saofulldive.common.network.packet.s2c.SyncSwordSkillStateS2CPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;
import team.lodestar.lodestone.handlers.ScreenshakeHandler;
import team.lodestar.lodestone.registry.common.particle.LodestoneParticleTypes;
import team.lodestar.lodestone.systems.easing.Easing;
import team.lodestar.lodestone.systems.particle.builder.WorldParticleBuilder;
import team.lodestar.lodestone.systems.particle.data.GenericParticleData;
import team.lodestar.lodestone.systems.particle.data.color.ColorParticleData;
import team.lodestar.lodestone.systems.particle.data.spin.SpinParticleData;
import team.lodestar.lodestone.systems.particle.render_types.LodestoneWorldParticleRenderType;
import team.lodestar.lodestone.systems.screenshake.ScreenshakeBuilder;
import yesman.epicfight.client.world.capabilites.entitypatch.player.AbstractClientPlayerPatch;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

import java.awt.Color;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side mirror of the 3-Phase Sword Skill Engine running exclusively on Epic Fight.
 * Drives skeletal posing, weapon glow intensity, Phase 1 converging motes,
 * Phase 2 multi-layered 3D slash ribbons & EntitySnapshot afterimages, Hit-Stop freeze frames,
 * Phase 3 glow evaporation, Epic Fight normal attack weapon ribbons, and skill selection cycling.
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientSwordSkillManager {

    public static final class ClientSkillState {
        public SwordSkillDefinition definition;
        public SkillPhase phase = SkillPhase.IDLE;
        public int phaseTick = 0;
        public int phaseDuration = 1;
        public int hitStopTicks = 0;
        public int colorRgb = 0x38BDF8;
        public Vec3 direction = new Vec3(0.0D, 0.0D, 1.0D);
        public boolean hasLockedYaw = false;
        public float lockedYaw = 0.0F;
        public boolean hasModelYaw = false;
        public float modelYaw = 0.0F;
        public Vec3 activeAnchorPos = null;
        public int mirageHitMask = 0;
        public int vfxBeatMask = 0;
        public int targetEntityId = -1;
        public int activeComboCounter = 0;
        public boolean skillConnectEmpowered = false;
        public int skillConnectChainCount = 0;
        public long lastConnectFlashMs = 0L;
        public int castSequence = 0;
        public int syncedCastSequence = 0;
        public boolean switchSkippedCast = false;
        public boolean clashStaggered = false;
        private boolean hitStopThisTick;

        public boolean isActive() {
            return phase != SkillPhase.IDLE && definition != null;
        }

        /**
         * True when Switch Burst / Quick Change compresses a long pre-motion (>= 5t)
         * into <= 2 ticks. Instead of playing the entire windup at 5x-14x speed,
         * we jump to the final {@code phaseDuration} ticks of pre-motion at 1.0x speed.
         */
        public boolean isSwitchSkippedPreMotion() {
            return definition != null
                    && phase == SkillPhase.PRE_MOTION
                    && phaseDuration <= 2
                    && definition.preMotionTicks() >= 5;
        }

        public float getPhaseProgress(float partialTick) {
            return getPhaseTimeTicks(partialTick) / Math.max(1.0F, (float) phaseDuration);
        }

        private float getPhaseTimeTicks(float partialTick) {
            float pt = hitStopTicks > 0 || hitStopThisTick ? 0.0F : Mth.clamp(partialTick, 0.0F, 1.0F);
            return Mth.clamp(phaseTick + pt, 0.0F, Math.max(1.0F, (float) phaseDuration));
        }

        /**
         * Samples the authored timeline at the current server-synchronized phase.
         * Scale each phase by its effective duration, and wait at its end for the server transition.
         */
        public float getRealtimeElapsedSeconds(float partialTick) {
            return getRealtimeElapsedTicks(partialTick) / 20.0F;
        }

        public float getRealtimeElapsedTicks(float partialTick) {
            if (definition == null) return 0.0F;
            float phaseTime = getPhaseTimeTicks(partialTick);
            float duration = Math.max(1.0F, (float) phaseDuration);
            return switch (phase) {
                case PRE_MOTION -> isSwitchSkippedPreMotion()
                        ? Math.max(0.0F, (definition.preMotionTicks() - duration) + phaseTime)
                        : phaseTime * (definition.preMotionTicks() / duration);
                case ACTIVE_MOTION -> definition.preMotionTicks() + phaseTime * (definition.activeMotionTicks() / duration);
                case POST_MOTION -> definition.preMotionTicks() + definition.activeMotionTicks()
                        + computePostMotionElapsedTicks(definition, phaseTime, duration);
                case IDLE -> 0.0F;
            };
        }

        static float computePostMotionElapsedTicks(SwordSkillDefinition definition, float phaseTime, float duration) {
            float authoredPost = Math.max(1.0F, (float) definition.postMotionTicks());
            if (duration <= authoredPost + 1.0E-4F) {
                return phaseTime * (authoredPost / Math.max(1.0F, duration));
            }
            com.saofulldive.common.combat.skill.SaoSwordSkillAnimations.Clip clip =
                    com.saofulldive.common.combat.skill.SaoSwordSkillAnimations.get(definition.id());
            float holdPostTicks;
            if (clip != null) {
                float clipHoldFromPostStart = clip.holdEnd() * 20.0F
                        - (definition.preMotionTicks() + definition.activeMotionTicks());
                holdPostTicks = Mth.clamp(clipHoldFromPostStart, 0.0F, authoredPost);
            } else {
                float releaseTail = Math.min(4.0F, authoredPost * 0.30F);
                holdPostTicks = Math.max(0.0F, authoredPost - releaseTail);
            }
            float extraRigidity = duration - authoredPost;
            if (phaseTime <= holdPostTicks) {
                return phaseTime;
            }
            if (phaseTime <= holdPostTicks + extraRigidity) {
                return holdPostTicks;
            }
            return Math.min(authoredPost, holdPostTicks + (phaseTime - holdPostTicks - extraRigidity));
        }

        boolean advancePredictedPhaseTick() {
            hitStopThisTick = hitStopTicks > 0;
            if (hitStopThisTick) {
                hitStopTicks--;
                return false;
            }
            phaseTick++;
            return true;
        }

        public float getGlowIntensity(float partialTick) {
            if (!isActive()) return 0.0F;
            if (definition != null && ("vertical_arc".equals(definition.id())
                    || "slant".equals(definition.id())
                    || "horizontal_arc".equals(definition.id())
                    || "snake_bite".equals(definition.id())
                    || "sharp_nail".equals(definition.id())
                    || "deadly_sins".equals(definition.id())
                    || "howling_octave".equals(definition.id())
                    || "meteor_break".equals(definition.id())
                    || "nova_ascension".equals(definition.id())
                    || "mothers_rosario".equals(definition.id())
                    || "calibur_wrath".equals(definition.id())
                    || "ar_overdrive".equals(definition.id())
                    || "ethereal_shift".equals(definition.id())
                    || "heaven_piercing_enhance".equals(definition.id())
                    || "twin_winged_blades".equals(definition.id())
                    || "starburst_stream".equals(definition.id())
                    || "the_eclipse".equals(definition.id())
                    || "double_circular".equals(definition.id())
                    || "time_piercing_enhance".equals(definition.id())
                    || "time_piercing_recollection".equals(definition.id())
                    || "heaven_piercing_recollection".equals(definition.id())
                    || "object_eraser_authority".equals(definition.id())
                    || "night_sky_enhance".equals(definition.id())
                    || "night_sky_recollection".equals(definition.id())
                    || "blue_rose_enhance".equals(definition.id())
                    || "blue_rose_recollection".equals(definition.id())
                    || "red_rose_enhance".equals(definition.id())
                    || "red_rose_recollection".equals(definition.id())
                    || "blood_rose_bloom".equals(definition.id())
                    || "golden_radiance".equals(definition.id())
                    || "holy_judgement".equals(definition.id())
                    || "immortal_hex_shield".equals(definition.id())
                    || "divine_cross".equals(definition.id())
                    || "sacred_lance".equals(definition.id())
                    || "holy_cross".equals(definition.id())
                    || "radiant_counter".equals(definition.id())
                    || "aegis_bash".equals(definition.id())
                    || "swift_lunge".equals(definition.id())
                    || "parallel_sting".equals(definition.id())
                    || "lightning_pierce".equals(definition.id())
                    || "sonic_charge".equals(definition.id())
                    || "spiral_pierce".equals(definition.id())
                    || "dragon_thrust".equals(definition.id())
                    || "thousand_hornets".equals(definition.id())
                    || "cursed_piercer".equals(definition.id())
                    || "fragrant_olive_enhance".equals(definition.id())
                    || "fragrant_olive_recollection".equals(definition.id()))) {
                float elapsedSec = getRealtimeElapsedSeconds(partialTick);
                String sid = definition.id();
                float rampEnd;
                float holdEnd;
                float fadeLen;
                switch (sid) {
                    case "slant" -> { rampEnd = 0.14F; holdEnd = 0.50F; fadeLen = 0.08F; }
                    case "snake_bite" -> { rampEnd = 0.14F; holdEnd = 0.56F; fadeLen = 0.12F; }
                    case "sharp_nail" -> { rampEnd = 0.12F; holdEnd = 0.76F; fadeLen = 0.09F; }
                    case "deadly_sins" -> { rampEnd = 0.08F; holdEnd = 1.38F; fadeLen = 0.17F; }
                    case "howling_octave" -> { rampEnd = 0.08F; holdEnd = 1.48F; fadeLen = 0.07F; }
                    case "meteor_break" -> { rampEnd = 0.08F; holdEnd = 1.30F; fadeLen = 0.08F; }
                    case "nova_ascension" -> { rampEnd = 0.08F; holdEnd = 1.68F; fadeLen = 0.07F; }
                    case "mothers_rosario" -> { rampEnd = 0.10F; holdEnd = 1.92F; fadeLen = 0.22F; }
                    case "calibur_wrath" -> { rampEnd = 0.18F; holdEnd = 1.48F; fadeLen = 0.32F; }
                    case "ar_overdrive" -> { rampEnd = 0.14F; holdEnd = 0.96F; fadeLen = 0.24F; }
                    case "ethereal_shift" -> { rampEnd = 0.14F; holdEnd = 1.26F; fadeLen = 0.29F; }
                    case "heaven_piercing_enhance" -> { rampEnd = 0.08F; holdEnd = 1.24F; fadeLen = 0.21F; }
                    case "heaven_piercing_recollection" -> { rampEnd = 0.24F; holdEnd = 1.88F; fadeLen = 0.32F; }
                    case "object_eraser_authority" -> { rampEnd = 0.24F; holdEnd = 1.38F; fadeLen = 0.32F; }
                    case "night_sky_enhance" -> { rampEnd = 0.22F; holdEnd = 1.55F; fadeLen = 0.35F; }
                    case "night_sky_recollection" -> { rampEnd = 0.24F; holdEnd = 2.08F; fadeLen = 0.32F; }
                    case "blue_rose_enhance" -> { rampEnd = 0.18F; holdEnd = 1.28F; fadeLen = 0.32F; }
                    case "blue_rose_recollection" -> { rampEnd = 0.22F; holdEnd = 3.62F; fadeLen = 0.38F; }
                    case "red_rose_enhance" -> { rampEnd = 0.18F; holdEnd = 1.36F; fadeLen = 0.34F; }
                    case "red_rose_recollection" -> { rampEnd = 0.22F; holdEnd = 3.62F; fadeLen = 0.38F; }
                    case "blood_rose_bloom" -> { rampEnd = 0.16F; holdEnd = 1.32F; fadeLen = 0.33F; }
                    case "golden_radiance" -> { rampEnd = 0.16F; holdEnd = 1.46F; fadeLen = 0.34F; }
                    case "holy_judgement" -> { rampEnd = 0.18F; holdEnd = 1.62F; fadeLen = 0.33F; }
                    case "immortal_hex_shield" -> { rampEnd = 0.08F; holdEnd = 1.34F; fadeLen = 0.26F; }
                    case "divine_cross" -> { rampEnd = 0.14F; holdEnd = 1.18F; fadeLen = 0.27F; }
                    case "sacred_lance" -> { rampEnd = 0.12F; holdEnd = 0.88F; fadeLen = 0.22F; }
                    case "holy_cross" -> { rampEnd = 0.14F; holdEnd = 0.98F; fadeLen = 0.22F; }
                    case "radiant_counter" -> { rampEnd = 0.08F; holdEnd = 0.76F; fadeLen = 0.19F; }
                    case "aegis_bash" -> { rampEnd = 0.10F; holdEnd = 0.80F; fadeLen = 0.20F; }
                    case "swift_lunge" -> { rampEnd = 0.10F; holdEnd = 0.72F; fadeLen = 0.18F; }
                    case "parallel_sting" -> { rampEnd = 0.14F; holdEnd = 0.96F; fadeLen = 0.24F; }
                    case "lightning_pierce" -> { rampEnd = 0.10F; holdEnd = 0.78F; fadeLen = 0.22F; }
                    case "sonic_charge" -> { rampEnd = 0.14F; holdEnd = 0.90F; fadeLen = 0.25F; }
                    case "spiral_pierce" -> { rampEnd = 0.14F; holdEnd = 1.12F; fadeLen = 0.28F; }
                    case "dragon_thrust" -> { rampEnd = 0.14F; holdEnd = 1.04F; fadeLen = 0.26F; }
                    case "thousand_hornets" -> { rampEnd = 0.12F; holdEnd = 1.15F; fadeLen = 0.30F; }
                    case "cursed_piercer" -> { rampEnd = 0.14F; holdEnd = 0.96F; fadeLen = 0.24F; }
                    case "fragrant_olive_enhance" -> { rampEnd = 0.18F; holdEnd = 1.28F; fadeLen = 0.32F; }
                    case "fragrant_olive_recollection" -> { rampEnd = 0.22F; holdEnd = 3.44F; fadeLen = 0.36F; }
                    case "twin_winged_blades" -> { rampEnd = 0.08F; holdEnd = 3.44F; fadeLen = 0.16F; }
                    case "starburst_stream" -> { rampEnd = 0.06F; holdEnd = 2.75F; fadeLen = 0.20F; }
                    case "the_eclipse" -> { rampEnd = 0.08F; holdEnd = 3.84F; fadeLen = 0.26F; }
                    case "double_circular" -> { rampEnd = 0.08F; holdEnd = 1.12F; fadeLen = 0.13F; }
                    case "time_piercing_enhance" -> { rampEnd = 0.36F; holdEnd = 1.32F; fadeLen = 0.28F; }
                    case "time_piercing_recollection" -> { rampEnd = 0.28F; holdEnd = 2.85F; fadeLen = 0.55F; }
                    default -> { rampEnd = 0.14F; holdEnd = 0.70F; fadeLen = 0.06F; }
                }
                if (elapsedSec < rampEnd) {
                    float p = Mth.clamp(elapsedSec / rampEnd, 0.0F, 1.0F);
                    return 0.25F + 0.75F * (p * p);
                }
                if (elapsedSec <= holdEnd) return 1.0F;
                return Mth.clamp(1.0F - (elapsedSec - holdEnd) / fadeLen, 0.0F, 1.0F);
            }
            float p = getPhaseProgress(partialTick);
            return switch (phase) {
                case PRE_MOTION -> 0.25F + 0.75F * (p * p);
                case ACTIVE_MOTION -> 1.0F;
                case POST_MOTION -> Math.max(0.0F, 1.0F - p * 1.15F);
                case IDLE -> 0.0F;
            };
        }
    }

    public record ClientCooldownEntry(long endClientTick, int totalTicks) {}

    // The normal player lookup cannot resolve companion UUIDs in the shared phase packets.
    private static final Map<UUID, Integer> COMPANIONS = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onCompanionJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof com.saofulldive.common.compat.modern.CompanionProgression.Fighter) {
            COMPANIONS.put(event.getEntity().getUUID(), event.getEntity().getId());
        }
    }

    @SubscribeEvent
    public static void onCompanionLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() || !(event.getEntity() instanceof com.saofulldive.common.compat.modern.CompanionProgression.Fighter)) return;
        UUID id = event.getEntity().getUUID();
        if (!COMPANIONS.remove(id, event.getEntity().getId())) return;
        STATES.remove(id);
        LAST_EF_ATTACKING.remove(id);
        RECENT_SKILL_END_MS.remove(id);
        RECENT_VORPAL_END_MS.remove(id);
        MultiLayeredSlashRibbonRenderer.finishPlayerStroke(id);
        AfterimageRenderer.clearPlayer(id);
        SkillJsonPoseOverride.clearHistory(id);
        SkillPoseAnimator.clearHistory(id);
    }

    @Nullable
    public static LivingEntity findCaster(net.minecraft.world.level.Level level, UUID uuid) {
        Integer id = COMPANIONS.get(uuid);
        if (id == null) return level.getPlayerByUUID(uuid);
        var entity = level.getEntity(id);
        return entity instanceof LivingEntity mob && uuid.equals(mob.getUUID()) ? mob : null;
    }

    public static Iterable<? extends LivingEntity> skillCasters(ClientLevel level) {
        if (COMPANIONS.isEmpty() || STATES.isEmpty()) return level.players();
        var casters = new java.util.ArrayList<LivingEntity>(level.players());
        for (var entry : STATES.entrySet()) {
            if (!entry.getValue().isActive() || !COMPANIONS.containsKey(entry.getKey())) continue;
            LivingEntity mob = findCaster(level, entry.getKey());
            if (mob != null) casters.add(mob);
        }
        return casters;
    }

    private static final Map<UUID, ClientSkillState> STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> RECENT_VORPAL_END_MS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> RECENT_SKILL_END_MS = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> LAST_EF_ATTACKING = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> NORMAL_SWING_COUNTER = new ConcurrentHashMap<>();
    private static final Map<String, Integer> SELECTED_INDEX_BY_WEAPON = new ConcurrentHashMap<>();
    private static final Map<String, ClientCooldownEntry> CLIENT_COOLDOWNS = new ConcurrentHashMap<>();
    private static volatile boolean clientNoCooldown = false;
    private static final RandomSource RNG = RandomSource.create();

    static {
        SwordSkillEngine.registerClientPassThroughChecker(ClientSwordSkillManager::isPassThroughDashActive);
    }

    private ClientSwordSkillManager() {}

    public static boolean isPassThroughDashActive(@Nullable LivingEntity player) {
        if (player == null) return false;
        ClientSkillState st = STATES.get(player.getUUID());
        if (st == null || !st.isActive() || st.definition == null) return false;
        return SwordSkillEngine.isPassThroughDashPhase(st.definition.id(), st.phase, st.phaseTick);
    }

    public static boolean shouldRecordLiveSkillBladeRibbon(@Nullable String skillId) {
        if (skillId == null) return false;
        // Bespoke 3D coplanar Pass 2 + Pass 3 skills suppress duplicate Type-C Tool_R ribbon cleanly
        if ("uppercut".equals(skillId) || "oblique".equals(skillId)
                || "rapier_parallel_sting".equals(skillId) || "flashing_penetrator".equals(skillId)
                || "quadruple_pain".equals(skillId) || "linear".equals(skillId)
                || "splash".equals(skillId) || "triangular".equals(skillId)
                || "crimson_splash".equals(skillId) || "mystic_cross".equals(skillId)
                || "neutron".equals(skillId) || "crucifixion".equals(skillId)
                || "cascade".equals(skillId) || "glacial_flash".equals(skillId)
                || "guilty_skewer".equals(skillId) || "scarlet_cross".equals(skillId)
                || "shooting_star".equals(skillId) || "star_splash".equals(skillId)
                || "stardust_splash".equals(skillId) || "ukifune".equals(skillId)
                || "zekkuu".equals(skillId) || "tsumujiguruma".equals(skillId)
                || "kazekiri".equals(skillId) || "kasumi".equals(skillId)
                || "shinonome".equals(skillId) || "zetsukuu".equals(skillId)
                || "sanzan".equals(skillId) || "tsukikage".equals(skillId)
                || "tsujikaze".equals(skillId) || "gengetsu".equals(skillId)
                || "hiougi".equals(skillId) || "slashing_ray".equals(skillId)
                || "fell_crescent".equals(skillId) || "treble_scythe".equals(skillId)
                || "reaver".equals(skillId) || "flash_blow".equals(skillId)
                || "embrace".equals(skillId) || "blast".equals(skillId)
                || "avalanche_smash".equals(skillId) || "earth_cleave".equals(skillId)
                || "iron_breaker".equals(skillId) || "back_rush".equals(skillId)
                || "cyclone".equals(skillId) || "calamity_crusher".equals(skillId)
                || "blazing_spin".equals(skillId) || "demonic_roar".equals(skillId)
                || "full_swing".equals(skillId) || "brutal_cleave".equals(skillId)
                || "mighty_blow".equals(skillId) || "rift_cleaver".equals(skillId)
                || "whirlwind".equals(skillId) || "raging_storm".equals(skillId)
                || "earth_shaker".equals(skillId) || "skull_splitter".equals(skillId)
                || "laughing_execution".equals(skillId) || "grand_gorge_slam".equals(skillId)
                || "anvil_strike".equals(skillId) || "lisbeth_masterwork".equals(skillId)
                || "tremor_slam".equals(skillId) || "meteor_crush".equals(skillId)
                || "hurricane".equals(skillId) || "blood_rose_bloom".equals(skillId)
                || "golden_radiance".equals(skillId) || "holy_judgement".equals(skillId)
                || "immortal_hex_shield".equals(skillId) || "divine_cross".equals(skillId)
                || "sacred_lance".equals(skillId) || "holy_cross".equals(skillId)
                || "radiant_counter".equals(skillId) || "aegis_bash".equals(skillId)
                || "swift_lunge".equals(skillId) || "parallel_sting".equals(skillId)
                || "lightning_pierce".equals(skillId) || "sonic_charge".equals(skillId)
                || "spiral_pierce".equals(skillId) || "dragon_thrust".equals(skillId)
                || "thousand_hornets".equals(skillId) || "cursed_piercer".equals(skillId)
                || "rapid_bite".equals(skillId) || "viper_fang".equals(skillId)
                || "fadeless_edge".equals(skillId) || "shadow_step".equals(skillId)
                || "crimson_fang".equals(skillId) || "armor_piercer".equals(skillId)
                || "jagged_edge".equals(skillId) || "arms_breaker".equals(skillId)
                || "venom_bite".equals(skillId) || "death_reap".equals(skillId)
                || "grim_tornado".equals(skillId) || "reapers_guillotine".equals(skillId)) return false;
        return com.saofulldive.common.combat.skill.SaoSwordSkillAnimations.isPhaseSyncedSkill(skillId);
    }

    public static void sampleRenderFrameSkillBladeRibbons(net.minecraft.world.level.Level level, float partialTick) {
        if (level == null || STATES.isEmpty()) return;
        for (Map.Entry<UUID, ClientSkillState> entry : STATES.entrySet()) {
            ClientSkillState st = entry.getValue();
            if (st == null || st.phase != SkillPhase.ACTIVE_MOTION || st.definition == null) continue;
            if (!shouldRecordLiveSkillBladeRibbon(st.definition.id())) continue;
            LivingEntity acp = findCaster(level, entry.getKey());
            if (acp != null) {
                int baseTick = Math.max(0, st.phaseTick - 1);
                MultiLayeredSlashRibbonRenderer.recordLiveSkillRenderFrame(
                        acp, st.definition, st.colorRgb, baseTick, st.phaseDuration, partialTick);
            }
        }
    }

    public static boolean isNoCooldown() {
        return clientNoCooldown;
    }

    public static void setClientNoCooldown(boolean enabled) {
        clientNoCooldown = enabled;
        if (enabled) {
            CLIENT_COOLDOWNS.clear();
        }
    }

    public static void markSkillConnectEmpowered(UUID playerUuid) {
        if (playerUuid == null) return;
        ClientSkillState st = STATES.computeIfAbsent(playerUuid, k -> new ClientSkillState());
        st.skillConnectEmpowered = true;
        st.lastConnectFlashMs = System.currentTimeMillis();
    }

    private static String getWeaponSelectionKey(@Nullable Player player) {
        if (player == null) return "";
        String key = SwordSkillRegistry.getWeaponLoadoutKey(player.getMainHandItem(), player.getOffhandItem());
        if (!key.isEmpty()) return key;
        return WeaponIdentityHelper.getItemPath(player.getMainHandItem()) + "|" + WeaponIdentityHelper.getItemPath(player.getOffhandItem());
    }

    public static List<String> getEquippedSwordSkillsForPlayer(@Nullable Player player) {
        if (player == null) return List.of();
        ItemStack mainHand = player.getMainHandItem();
        ItemStack offHand = player.getOffhandItem();
        var opt = com.saofulldive.common.capability.SAOPlayerCapability.get(player);
        if (opt.isPresent()) {
            return opt.get().getActiveEquippedSwordSkills(mainHand, offHand, player.getAbilities().instabuild);
        }
        return SwordSkillRegistry.getSkillListForWeapon(mainHand, offHand);
    }

    public static int getSelectedSkillIndex(@Nullable Player player) {
        if (player == null) return -1;
        List<String> list = getEquippedSwordSkillsForPlayer(player);
        if (list.isEmpty()) return -1;
        String key = getWeaponSelectionKey(player);
        int idx = SELECTED_INDEX_BY_WEAPON.getOrDefault(key, 0);
        return Math.floorMod(idx, list.size());
    }

    @Nullable
    public static String getSelectedSkillId(@Nullable Player player) {
        if (player == null) return null;
        List<String> list = getEquippedSwordSkillsForPlayer(player);
        if (list.isEmpty()) return null;
        int idx = getSelectedSkillIndex(player);
        return idx >= 0 && idx < list.size() ? list.get(idx) : null;
    }

    public static void cycleLocalSkill(AbstractClientPlayer player) {
        if (player == null) return;
        List<String> list = getEquippedSwordSkillsForPlayer(player);
        if (list.isEmpty()) {
            player.displayClientMessage(
                    Component.literal("⚔ Vũ khí chưa lắp Sword Skill! Mở [E] → Skills → Chiêu Vũ Khí để trang bị.")
                            .withStyle(net.minecraft.ChatFormatting.YELLOW),
                    true
            );
            return;
        }
        String key = getWeaponSelectionKey(player);
        int nextIdx = (SELECTED_INDEX_BY_WEAPON.getOrDefault(key, 0) + 1) % list.size();
        SELECTED_INDEX_BY_WEAPON.put(key, nextIdx);
        String skillId = list.get(nextIdx);
        SwordSkillDefinition def = SwordSkillRegistry.getOrDefault(skillId);
        int color = WeaponIdentityHelper.resolveSkillColor(player.getMainHandItem(), player.getOffhandItem(), def);
        player.displayClientMessage(
                Component.literal("⚔ Sword Skill [" + (nextIdx + 1) + "/" + list.size() + "]: " + def.displayName())
                        .withStyle(style -> style.withColor(TextColor.fromRgb(color))),
                true
        );
    }

    @Nullable
    public static String resolveSelectedSkillForLocalPlayer(AbstractClientPlayer player, boolean advanceForConnect) {
        if (player == null) return null;
        List<String> list = getEquippedSwordSkillsForPlayer(player);
        if (list.isEmpty()) return null;
        String key = getWeaponSelectionKey(player);
        int idx = Math.floorMod(SELECTED_INDEX_BY_WEAPON.getOrDefault(key, 0), list.size());
        if (advanceForConnect && list.size() > 1) {
            ClientSkillState active = getActiveState(player.getUUID());
            if (active == null || active.definition == null || list.get(idx).equals(active.definition.id())) {
                idx = (idx + 1) % list.size();
            }
        }
        SELECTED_INDEX_BY_WEAPON.put(key, idx);
        return list.get(idx);
    }

    public static void onCooldownSyncPacket(SyncSwordSkillCooldownsS2CPacket msg) {
        CLIENT_COOLDOWNS.clear();
        clientNoCooldown = msg.noCooldown();
        if (clientNoCooldown) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || msg.cooldownEndTicks() == null) return;
        long clientNow = mc.level.getGameTime();
        for (Map.Entry<String, Long> entry : msg.cooldownEndTicks().entrySet()) {
            String skillId = entry.getKey();
            long serverEnd = entry.getValue() != null ? entry.getValue() : 0L;
            long remTicks = Math.max(0L, serverEnd - msg.serverGameTime());
            if (remTicks <= 0L) continue;
            int total = 0;
            if (msg.cooldownTotalTicks() != null) {
                total = msg.cooldownTotalTicks().getOrDefault(skillId, 0);
            }
            if (total <= 0) {
                total = SwordSkillRegistry.getOrDefault(skillId).cooldownTicks();
            }
            total = Math.max(total, (int) remTicks);
            CLIENT_COOLDOWNS.put(skillId, new ClientCooldownEntry(clientNow + remTicks, total));
        }
    }

    public static long getRemainingCooldownTicks(@Nullable Player player, @Nullable String skillId) {
        if (clientNoCooldown || player == null || player.level() == null || skillId == null) return 0L;
        ClientCooldownEntry entry = CLIENT_COOLDOWNS.get(skillId);
        if (entry == null) return 0L;
        long rem = entry.endClientTick() - player.level().getGameTime();
        return Math.max(0L, rem);
    }

    public static float getRemainingCooldownSeconds(@Nullable Player player, @Nullable String skillId, float partialTick) {
        if (clientNoCooldown) return 0.0F;
        long rem = getRemainingCooldownTicks(player, skillId);
        if (rem <= 0L) return 0.0F;
        return Math.max(0.0F, (rem - partialTick) / 20.0F);
    }

    public static float getCooldownProgress(@Nullable Player player, @Nullable String skillId, float partialTick) {
        if (clientNoCooldown || player == null || player.level() == null || skillId == null) return 0.0F;
        ClientCooldownEntry entry = CLIENT_COOLDOWNS.get(skillId);
        if (entry == null) return 0.0F;
        long rem = entry.endClientTick() - player.level().getGameTime();
        if (rem <= 0L) return 0.0F;
        return Mth.clamp((rem - partialTick) / Math.max(1.0F, (float) entry.totalTicks()), 0.0F, 1.0F);
    }

    @Nullable
    public static ClientSkillState getActiveState(UUID playerUuid) {
        if (playerUuid == null) return null;
        ClientSkillState st = STATES.get(playerUuid);
        return (st != null && st.isActive()) ? st : null;
    }

    public static boolean isLocalPlayerInPostMotion() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        ClientSkillState st = getActiveState(mc.player.getUUID());
        return st != null && st.phase == SkillPhase.POST_MOTION;
    }

    public static boolean isLocalPlayerActive() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        return getActiveState(mc.player.getUUID()) != null;
    }

    static boolean updateClientCastLifecycle(
            ClientSkillState state,
            SkillPhase prevPhase,
            String prevSkillId,
            SkillPhase newPhase,
            String newSkillId,
            int packetCastSeq,
            boolean packetSwitchSkipped,
            int packetChainCount,
            boolean packetClashStaggered
    ) {
        state.skillConnectChainCount = Math.max(0, packetChainCount);
        state.clashStaggered = packetClashStaggered;
        if (newPhase == SkillPhase.IDLE) {
            state.skillConnectChainCount = 0;
            state.switchSkippedCast = false;
            state.clashStaggered = false;
            return false;
        }

        boolean enteringNewCast;
        if (packetCastSeq > 0) {
            enteringNewCast = packetCastSeq != state.syncedCastSequence;
        } else {
            enteringNewCast = (newPhase == SkillPhase.PRE_MOTION && prevPhase != SkillPhase.PRE_MOTION)
                    || (newPhase == SkillPhase.ACTIVE_MOTION
                        && prevPhase != SkillPhase.PRE_MOTION
                        && prevPhase != SkillPhase.ACTIVE_MOTION)
                    || prevSkillId == null
                    || !prevSkillId.equals(newSkillId);
        }

        if (enteringNewCast) {
            if (packetCastSeq > 0) {
                state.syncedCastSequence = packetCastSeq;
            }
            state.castSequence++;
            state.mirageHitMask = 0;
            state.vfxBeatMask = 0;
            boolean skippedPreObservation = newPhase == SkillPhase.ACTIVE_MOTION && prevPhase != SkillPhase.PRE_MOTION;
            state.switchSkippedCast = packetSwitchSkipped
                    || state.isSwitchSkippedPreMotion()
                    || skippedPreObservation;
        } else if (packetSwitchSkipped) {
            state.switchSkippedCast = true;
        }
        return enteringNewCast;
    }

    public static void onSyncPacket(SyncSwordSkillStateS2CPacket msg) {
        ClientSkillState state = STATES.computeIfAbsent(msg.playerUuid(), k -> new ClientSkillState());
        SkillPhase newPhase = SkillPhase.fromOrdinal(msg.phaseOrdinal());

        Minecraft mc = Minecraft.getInstance();
        LivingEntity syncedPlayer = mc.level != null ? findCaster(mc.level, msg.playerUuid()) : null;

        if (newPhase == SkillPhase.IDLE || msg.skillId() == null || msg.skillId().isEmpty()) {
            if (state.definition != null && (isAnyVorpalStrikeId(state.definition.id())
                    || usesDedicatedOneHandedVfx(state.definition.id()))) {
                RECENT_VORPAL_END_MS.put(msg.playerUuid(), System.currentTimeMillis());
            }
            if (syncedPlayer != null && (state.hasLockedYaw || state.hasModelYaw || (state.definition != null && state.definition.trajectory().spinYawPerTick() != 0.0F))) {
                releaseVorpalLockedFacing(syncedPlayer);
            }
            state.phase = SkillPhase.IDLE;
            state.definition = null;
            state.phaseTick = 0;
            state.hitStopTicks = 0;
            state.hasLockedYaw = false;
            state.lockedYaw = 0.0F;
            state.hasModelYaw = false;
            state.modelYaw = 0.0F;
            state.activeAnchorPos = null;
            state.mirageHitMask = 0;
            state.vfxBeatMask = 0;
            state.skillConnectEmpowered = false;
            state.skillConnectChainCount = 0;
            state.switchSkippedCast = false;
            state.clashStaggered = false;
            state.hitStopThisTick = false;
            if (mc.player != null && mc.player.getUUID().equals(msg.playerUuid())) {
                com.saofulldive.client.input.CombatInputBuffer.clear();
            }
            MultiLayeredSlashRibbonRenderer.finishPlayerStroke(msg.playerUuid());
            return;
        }

        if (syncedPlayer != null) {
            if (syncedPlayer instanceof Player p) EpicFightWoMBridge.ensureEpicFightMode(p);
        }

        if (state.phase == SkillPhase.ACTIVE_MOTION && newPhase != SkillPhase.ACTIVE_MOTION) {
            if (syncedPlayer != null && state.definition != null && state.definition.trajectory().spinYawPerTick() != 0.0F
                    && !"horizontal_square".equals(state.definition.id())) {
                state.modelYaw = Mth.wrapDegrees(syncedPlayer.getYRot());
            }
            MultiLayeredSlashRibbonRenderer.finishPlayerStroke(msg.playerUuid());
        }

        SkillPhase prevPhase = state.phase;
        String prevSkillId = state.definition != null ? state.definition.id() : null;
        state.definition = SwordSkillRegistry.getOrDefault(msg.skillId());
        state.phase = newPhase;
        state.phaseTick = msg.phaseTick();
        state.phaseDuration = Math.max(1, msg.phaseDuration());
        state.hitStopTicks = msg.hitStopTicks();
        state.hitStopThisTick = state.hitStopTicks > 0;
        state.colorRgb = msg.colorRgb();
        boolean enteringNewCast = updateClientCastLifecycle(
                state,
                prevPhase,
                prevSkillId,
                newPhase,
                state.definition.id(),
                msg.castSequence(),
                msg.switchSkippedCast(),
                msg.skillConnectChainCount(),
                msg.clashStaggered()
        );
        if (enteringNewCast && (System.currentTimeMillis() - state.lastConnectFlashMs) > 250L) {
            state.skillConnectEmpowered = false;
        }
        if (enteringNewCast && isAnyVorpalStrikeId(msg.skillId())) {
            MultiLayeredSlashRibbonRenderer.finishPlayerStroke(msg.playerUuid());
            if (syncedPlayer != null) {
                SaoSkillSpecialVfxRenderer.clearVorpalBeamsForEntity(syncedPlayer.getId());
            }
            RECENT_VORPAL_END_MS.put(msg.playerUuid(), System.currentTimeMillis());
        }
        Vec3 d = new Vec3(msg.dirX(), msg.dirY(), msg.dirZ());
        Vec3 horiz = new Vec3(d.x, 0.0D, d.z);
        float yaw = horiz.lengthSqr() > 1.0E-4D
                ? Mth.wrapDegrees((float) (Mth.atan2(-horiz.x, horiz.z) * (180.0D / Math.PI)))
                : (syncedPlayer != null ? Mth.wrapDegrees(syncedPlayer.getYRot()) : 0.0F);
        boolean isNightSky = "night_sky_recollection".equals(state.definition.id());
        boolean isBlueRose = "blue_rose_enhance".equals(state.definition.id())
                || "blue_rose_recollection".equals(state.definition.id());
        boolean isRedRose = "red_rose_enhance".equals(state.definition.id())
                || "red_rose_recollection".equals(state.definition.id());
        boolean isFragrantOlive = "fragrant_olive_enhance".equals(state.definition.id())
                || "fragrant_olive_recollection".equals(state.definition.id());
        boolean isTimePiercing = "time_piercing_enhance".equals(state.definition.id())
                || "time_piercing_recollection".equals(state.definition.id());
        boolean isIncarnationVorpal = "incarnation_vorpal_strike".equals(state.definition.id());
        boolean isSlant = "slant".equals(state.definition.id());
        boolean isVerticalArc = "vertical_arc".equals(state.definition.id());
        boolean isHorizontalArc = "horizontal_arc".equals(state.definition.id());
        boolean isRageSpike = "rage_spike".equals(state.definition.id());
        boolean isDeadlySins = "deadly_sins".equals(state.definition.id());
        boolean isSnakeBite = "snake_bite".equals(state.definition.id());
        boolean isSharpNail = "sharp_nail".equals(state.definition.id());
        boolean isHowlingOctave = "howling_octave".equals(state.definition.id());
        boolean isMeteorBreak = "meteor_break".equals(state.definition.id());
        boolean isNovaAscension = "nova_ascension".equals(state.definition.id());
        boolean isHeavenPiercingEnhance = "heaven_piercing_enhance".equals(state.definition.id());
        boolean isTwinWingedBlades = "twin_winged_blades".equals(state.definition.id());
        boolean isStarburstStream = "starburst_stream".equals(state.definition.id());
        boolean isEclipse = "the_eclipse".equals(state.definition.id());
        boolean isDoubleCircular = "double_circular".equals(state.definition.id());
        boolean isObjectEraser = "object_eraser_authority".equals(state.definition.id());
        boolean isNightSkyEnhance = "night_sky_enhance".equals(state.definition.id());
        if (enteringNewCast) {
            LAST_EF_ATTACKING.put(msg.playerUuid(), false);
            if (syncedPlayer instanceof net.minecraft.client.player.AbstractClientPlayer acp) {
                MultiLayeredSlashRibbonRenderer.recordNormalWeaponTick(acp, ItemStack.EMPTY, ItemStack.EMPTY, false, false);
            }
            MultiLayeredSlashRibbonRenderer.finishPlayerStroke(msg.playerUuid());
            if (usesDedicatedOneHandedVfx(state.definition.id())
                    || WeaponFamilySkillFeedback.isHandled(state.definition.id())
                    || "crimson_sonic_leap".equals(state.definition.id())
                    || isObjectEraser
                    || isNightSkyEnhance) {
                AfterimageRenderer.clearPlayer(msg.playerUuid());
            }
        }
        if (isDeadlySins) {
            if (enteringNewCast || newPhase == SkillPhase.PRE_MOTION) {
                state.activeAnchorPos = null;
                AfterimageRenderer.clearPlayer(msg.playerUuid());
            }
            if (newPhase == SkillPhase.ACTIVE_MOTION && (prevPhase != SkillPhase.ACTIVE_MOTION || state.activeAnchorPos == null)) {
                state.activeAnchorPos = syncedPlayer != null ? syncedPlayer.position() : null;
            }
        } else if (enteringNewCast || newPhase == SkillPhase.PRE_MOTION) {
            state.activeAnchorPos = null;
            if (isRageSpike) {
                AfterimageRenderer.clearPlayer(msg.playerUuid());
            }
        }
        boolean hardLock = msg.yawLocked()
                || isVorpalStrikeId(state.definition.id())
                || isSlant
                || isVerticalArc
                || isHorizontalArc
                || isRageSpike
                || isDeadlySins
                || isSnakeBite
                || isSharpNail
                || isHowlingOctave
                || isMeteorBreak
                || isNovaAscension
                || isHeavenPiercingEnhance
                || isTwinWingedBlades
                || isStarburstStream
                || isEclipse
                || isDoubleCircular
                || isObjectEraser
                || isNightSkyEnhance
                || "horizontal_square".equals(state.definition.id())
                || "vertical_square".equals(state.definition.id())
                || "sonic_leap".equals(state.definition.id())
                || "crimson_sonic_leap".equals(state.definition.id())
                || "savage_fulcrum".equals(state.definition.id())
                || isBlueRose
                || isRedRose
                || isFragrantOlive
                || isTimePiercing
                || isIncarnationVorpal
                || (com.saofulldive.common.combat.skill.SaoSwordSkillAnimations.isPhaseSyncedSkill(state.definition.id())
                        && state.definition.trajectory().spinYawPerTick() == 0.0F)
                || (isNightSky && newPhase != SkillPhase.PRE_MOTION);
        if (hardLock) {
            state.hasLockedYaw = true;
            state.lockedYaw = yaw;
            state.direction = Vec3.directionFromRotation(0.0F, yaw).normalize();
            if ("vertical_square".equals(state.definition.id())
                    || "savage_fulcrum".equals(state.definition.id())
                    || isSlant
                    || isVerticalArc
                    || isHorizontalArc
                    || isSnakeBite
                    || isSharpNail
                    || isDeadlySins
                    || isHowlingOctave
                    || isMeteorBreak
                    || isNovaAscension
                    || isHeavenPiercingEnhance
                    || isTwinWingedBlades
                    || isStarburstStream
                    || isEclipse
                    || isDoubleCircular
                    || isObjectEraser
                    || isNightSkyEnhance
                    || isNightSky
                    || isBlueRose
                    || isRedRose
                    || isFragrantOlive
                    || isTimePiercing) {
                AfterimageRenderer.clearPlayer(msg.playerUuid());
            }
        } else {
            state.hasLockedYaw = false;
            state.lockedYaw = 0.0F;
            if (isNightSky) {
                AfterimageRenderer.clearPlayer(msg.playerUuid());
                float liveYaw = (syncedPlayer != null && syncedPlayer == mc.player)
                        ? Mth.wrapDegrees(syncedPlayer.getYRot())
                        : yaw;
                state.direction = Vec3.directionFromRotation(0.0F, liveYaw).normalize();
                yaw = liveYaw;
            } else {
                state.direction = d.lengthSqr() > 1.0E-4D ? d.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
            }
        }
        state.hasModelYaw = true;
        if (!isActiveSpinning(state)) {
            state.modelYaw = yaw;
        }
        if (syncedPlayer != null) {
            enforceActiveSkillModelFacing(syncedPlayer, state, null, !isActiveSpinning(state));
        }
        state.targetEntityId = msg.targetEntityId();
        if (mc.player != null && mc.player.getUUID().equals(msg.playerUuid()) && mc.level != null) {
            flushBufferedLocalCombatAction(mc.player, state, mc.level.getGameTime());
        }
    }

    /**
     * Wave 6: Remaining 49 skills (9 Dagger + 8 Thorn Spear + 3 Scythe + 7 Shield-Sword + 14 Divine/Authority +
     * 6 Exclusive/OSS + 2 Martial Arts), completing 139 / 139 unified 3-layer Lodestone VFX coverage.
     */
    public static boolean isWave6RemainingSkill(@Nullable String skillId) {
        if (skillId == null) return false;
        return switch (skillId) {
            case "rapid_bite", "viper_fang", "fadeless_edge", "shadow_step", "crimson_fang",
                 "armor_piercer", "jagged_edge", "arms_breaker", "venom_bite",
                 "swift_lunge", "parallel_sting", "lightning_pierce", "sonic_charge",
                 "spiral_pierce", "dragon_thrust", "thousand_hornets", "cursed_piercer",
                 "death_reap", "grim_tornado", "reapers_guillotine",
                 "aegis_bash", "radiant_counter", "holy_cross", "sacred_lance",
                 "divine_cross", "immortal_hex_shield", "holy_judgement",
                 "night_sky_enhance", "night_sky_recollection", "blue_rose_enhance", "blue_rose_recollection",
                 "red_rose_enhance", "red_rose_recollection", "blood_rose_bloom",
                 "fragrant_olive_enhance", "fragrant_olive_recollection",
                 "time_piercing_enhance", "time_piercing_recollection",
                 "heaven_piercing_enhance", "heaven_piercing_recollection", "object_eraser_authority",
                 "mothers_rosario", "calibur_wrath", "ar_overdrive", "dragon_roar", "ethereal_shift", "golden_radiance",
                 "embrace", "flash_blow" -> true;
            default -> false;
        };
    }

    /** Returns true when a skill participates in the unified Wave 2–6 3-layer Lodestone VFX pipeline (139/139). */
    public static boolean isAnyLodestoneCoveredSkill(@Nullable String skillId) {
        return isWave2OneHandedOrDualSkill(skillId)
                || isWave3RapierOrEstocSkill(skillId)
                || isWave4KatanaOrCurvedSkill(skillId)
                || isWave5HeavyWeaponSkill(skillId)
                || isWave6RemainingSkill(skillId);
    }

    private static void spawnWave6PreMotionLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave6RemainingSkill(id) || state.phaseTick % 2 != 1) return;
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 anchor = (mainBlade != null && mainBlade.length >= 2)
                ? mainBlade[0].lerp(mainBlade[1], 0.58D)
                : computeApproxBladeWorldPos(player, state);
        int coreCol = switch (id) {
            case "immortal_hex_shield", "divine_cross", "holy_judgement", "sacred_lance",
                 "aegis_bash", "radiant_counter", "holy_cross", "calibur_wrath",
                 "fragrant_olive_enhance", "fragrant_olive_recollection", "golden_radiance" -> 0xFFFBEB;
            case "blue_rose_enhance", "blue_rose_recollection" -> 0xE0F7FA;
            case "time_piercing_enhance", "time_piercing_recollection" -> 0xE0FFFF;
            case "night_sky_enhance", "night_sky_recollection" -> 0xB026FF;
            case "object_eraser_authority" -> 0xFF0055;
            default -> 0xFFFFFF;
        };
        int outerCol = switch (id) {
            case "rapid_bite" -> 0xFFD34F;
            case "fadeless_edge" -> 0x00FA9A;
            case "shadow_step" -> 0x4B0082;
            case "crimson_fang" -> 0xF43F5E;
            case "thousand_hornets" -> 0x9932CC;
            case "death_reap", "grim_tornado", "reapers_guillotine" -> 0xA855F7;
            case "immortal_hex_shield", "divine_cross", "holy_judgement", "calibur_wrath" -> 0xFFD700;
            case "aegis_bash", "radiant_counter" -> 0xFACC15;
            case "blue_rose_enhance", "blue_rose_recollection" -> 0x40C4FF;
            case "red_rose_enhance", "red_rose_recollection", "blood_rose_bloom" -> 0xFF1744;
            case "embrace" -> 0xF59E0B;
            case "flash_blow" -> 0x38BDF8;
            case "mothers_rosario" -> 0xD946EF;
            default -> state.colorRgb;
        };
        SaoLodestoneFx.spawnPreMotionGather(level, anchor, coreCol, outerCol, 5);
    }

    private static void spawnWave6ActiveLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave6RemainingSkill(id)) return;
        Vec3 fwd = state.hasLockedYaw
                ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                : (state.direction.lengthSqr() > 1.0E-4D ? state.direction.normalize() : player.getLookAngle().normalize());
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tipPos = (mainBlade != null && mainBlade.length >= 2) ? mainBlade[1] : computeApproxBladeWorldPos(player, state);

        if (state.phaseTick == 1 && !"flash_blow".equals(id) && !"embrace".equals(id)
                && !"blood_rose_bloom".equals(id) && !"golden_radiance".equals(id) && !"holy_judgement".equals(id)
                && !"immortal_hex_shield".equals(id) && !"divine_cross".equals(id)
                && !"sacred_lance".equals(id) && !"holy_cross".equals(id)
                && !"radiant_counter".equals(id) && !"aegis_bash".equals(id)
                && !"swift_lunge".equals(id) && !"parallel_sting".equals(id)
                && !"lightning_pierce".equals(id) && !"sonic_charge".equals(id)
                && !"spiral_pierce".equals(id) && !"dragon_thrust".equals(id)
                && !"thousand_hornets".equals(id) && !"cursed_piercer".equals(id)
                && !"rapid_bite".equals(id) && !"viper_fang".equals(id)
                && !"fadeless_edge".equals(id) && !"shadow_step".equals(id)
                && !"crimson_fang".equals(id) && !"armor_piercer".equals(id)
                && !"jagged_edge".equals(id) && !"arms_breaker".equals(id)
                && !"venom_bite".equals(id) && !"death_reap".equals(id)
                && !"grim_tornado".equals(id) && !"reapers_guillotine".equals(id)) {
            SaoLodestoneFx.spawnActivationStarFlare(level, tipPos, 0xFFFFFF, state.colorRgb);
        }

        switch (id) {
            case "rapid_bite", "viper_fang", "fadeless_edge", "shadow_step", "crimson_fang",
                 "armor_piercer", "jagged_edge", "arms_breaker", "venom_bite",
                 "death_reap", "grim_tornado", "reapers_guillotine" -> {
                // Dedicated Dagger (9/9) & Mito Scythe (3/3) sparks, Afterimages, calibrated shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "thousand_hornets" -> {
                // Dedicated 2H Spear Thousand Hornets 8-sting violet-emerald swarm sparks, 3 Afterimages, calibrated 0.28/0.36/0.66F shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "aegis_bash" -> {
                // Dedicated Aegis Bash surge Afterimages, calibrated 0.64F shake, AirDistortion/ChromaticPulse & hex shatter live in WeaponFamilySkillFeedback (removed 18.0F monster shake!)
            }
            case "swift_lunge" -> {
                // Dedicated 2H Spear Swift Lunge Afterimages, tangential sparks, calibrated 0.52F shake, AirDistortion/ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            case "parallel_sting" -> {
                // Dedicated 2H Spear Parallel Sting 2-beat Afterimages, emerald tangential sparks, calibrated 0.34/0.56F shake, Post-FX & dual-shaft POST shatter live in WeaponFamilySkillFeedback
            }
            case "lightning_pierce" -> {
                // Dedicated 2H Spear Lightning Pierce 3-Afterimage pass-through blitz, electric sparks, calibrated 0.38/0.60F shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "sonic_charge" -> {
                // Dedicated 2H Spear Sonic Charge 4-Afterimage supersonic Mach charge, emerald sparks, calibrated 0.58/0.48F shake, ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            case "spiral_pierce" -> {
                // Dedicated 2H Spear Spiral Pierce 5-beat corkscrew drill sparks, 3 Afterimages, calibrated 0.30/0.38/0.62F shake, Post-FX & helical POST shatter live in WeaponFamilySkillFeedback
            }
            case "dragon_thrust" -> {
                // Dedicated 2H Spear Dragon Thrust 4-beat azure dragon-fang sparks, 3 Afterimages, calibrated 0.32/0.36/0.42/0.66F shake, Post-FX & dragon-helix POST shatter live in WeaponFamilySkillFeedback
            }
            case "cursed_piercer" -> {
                // Dedicated Guilty Thorn Cursed Piercer 2-stage pass-through toxic/violet sparks, 3 Afterimages, calibrated 0.36/0.64F shake, Post-FX & cursed POST shatter live in WeaponFamilySkillFeedback
            }
            case "immortal_hex_shield" -> {
                // Dedicated hexagonal dome star motes, bash flare, t=20 repulse Afterimage/shake/Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "divine_cross" -> {
                // Dedicated horizontal+vertical + Divine Cross sparks, Afterimages, calibrated shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback / DIVINE_CROSS_SLASH_WAVE
            }
            case "sacred_lance" -> {
                // Dedicated pass-through Sacred Lance sparks, 3 Afterimages, calibrated shake, AirDistortion/ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            case "holy_cross" -> {
                // Dedicated 3-beat Holy Cross (Horizontal + Vertical + Shield-Ram Cross-Seal) sparks, Afterimages, calibrated shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "radiant_counter" -> {
                // Dedicated 2-beat Radiant Counter (Shield-Parry Deflect + +34° Riposte Cleave) sparks, Afterimages, calibrated shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "holy_judgement" -> {
                // Calibrated 0.82F shake, AirDistortion(0.86F), ChromaticPulse(0.68F) & golden shard burst live in spawnHolyJudgementImpact at packet tick 12 (removed 26.0F monster shake!)
            }
            case "dragon_roar" -> {
                // Dedicated Crimson-Azure sparks, Afterimages, calibrated 0.70F shake, AirDistortion/ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback (removed 26.0F monster shake!)
            }
            case "heaven_piercing_recollection" -> {
                // Calibrated camera shake & AirDistortion/ChromaticPulse live in computeSunlightJudgmentScreenshakeOffsets + HEAVEN_PIERCING_SEVEN_PILLARS (removed final 30.0F monster shake!)
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFFF, state.colorRgb, 5, 0.20F);
                    SaoPolygonShardManager.spawnStarDustMote(tipPos, state.colorRgb, 1.05F, 12);
                }
            }
            case "fragrant_olive_recollection" -> {
                // Calibrated camera shake & AirDistortion/ChromaticPulse live in computeFragrantOliveRecollectionScreenshakeOffsets + FRAGRANT_OLIVE_TORNADO (removed 30.0F monster shake!)
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd,
                            WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE, WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD, 5, 0.21F);
                    SaoPolygonShardManager.spawnStarDustMote(tipPos, WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD, 1.05F, 12);
                }
            }
            case "red_rose_recollection" -> {
                // Calibrated camera shake & AirDistortion/ChromaticPulse live in computeRedRoseRecollectionScreenshakeOffsets + RED_ROSE_GARDEN_FIELD / RED_ROSE_SHATTER (removed 30.0F shake!)
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd,
                            WeaponIdentityHelper.COLOR_RED_ROSE_WHITE, WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD, 5, 0.21F);
                    SaoPolygonShardManager.spawnStarDustMote(tipPos, WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD, 1.05F, 12);
                }
            }
            case "blue_rose_recollection" -> {
                // Calibrated camera shake & AirDistortion/ChromaticPulse live in computeBlueRoseRecollectionScreenshakeOffsets + BLUE_ROSE_BLOOMING_FIELD / BLUE_ROSE_ICE_SHATTER (removed 30.0F shake!)
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd,
                            WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST, WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE, 5, 0.20F);
                    SaoPolygonShardManager.spawnStarDustMote(tipPos, WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE, 1.05F, 12);
                }
            }
            case "night_sky_recollection" -> {
                // Calibrated camera shake & AirDistortion/ChromaticPulse live in computeNightSkyRecollectionScreenshakeOffsets + NIGHT_SKY_METEOR_CANNON (removed 30.0F shake!)
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFF8DC, 0xB026FF, 5, 0.22F);
                    SaoPolygonShardManager.spawnStarDustMote(tipPos, 0xFFD700, 1.05F, 12);
                }
            }
            case "calibur_wrath" -> {
                // Dedicated gold/turquoise tangential sparks, Afterimage, t=3 cleave burst, camera shake & Post-FX live in ACTIVE_MOTION / EXCALIBUR_CRESCENT_WAVE
            }
            case "ar_overdrive" -> {
                // Dedicated cyan/orange AR Overdrive spire sparks, Afterimage, calibrated shake & Post-FX live in ACTIVE_MOTION / ORDINAL_OVERDRIVE_BURST
            }
            case "ethereal_shift" -> {
                // Dedicated Gram crimson/violet spectral mirages, sparks, calibrated shake, Post-FX & POST X-Rift shatter live in spawnEtherealShiftLodestoneParticles
            }
            case "golden_radiance" -> {
                // Dedicated Fragrant Olive gold osmanthus petals, tangential sparks, Afterimages, calibrated shake, Post-FX & POST shatter live in WeaponFamilySkillFeedback
            }
            case "embrace" -> {
                // Dedicated molten amber #F59E0B Nukite chest-pierce sparks, sonic streaks, Afterimage, exit burst, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "flash_blow" -> {
                // Dedicated cyan-blue #38BDF8 straight Gyaku-zuki sonic streaks, Afterimage, flare, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            default -> {
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFFF, state.colorRgb, 4, 0.17F);
                }
            }
        }
    }

    /**
     * Wave 5: All 23 Heavy Weapon skills (8 Two-Handed Sword + 10 Cleaver Axe + 5 Blacksmith Hammer / War Mace,
     * plus Blast = 24 IDs) participating in the unified 3-layer Lodestone VFX + Tiered Screenshake pipeline.
     */
    public static boolean isWave5HeavyWeaponSkill(@Nullable String skillId) {
        if (skillId == null) return false;
        return switch (skillId) {
            case "avalanche_smash", "blast", "cascade", "earth_cleave", "iron_breaker", "back_rush",
                 "cyclone", "calamity_crusher", "blazing_spin", "demonic_roar",
                 "full_swing", "brutal_cleave", "mighty_blow", "rift_cleaver", "whirlwind",
                 "raging_storm", "earth_shaker", "skull_splitter", "laughing_execution", "grand_gorge_slam",
                 "anvil_strike", "lisbeth_masterwork", "tremor_slam", "meteor_crush", "hurricane" -> true;
            default -> false;
        };
    }

    private static void spawnWave5PreMotionLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave5HeavyWeaponSkill(id) || state.phaseTick % 2 != 1) return;
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 anchor = (mainBlade != null && mainBlade.length >= 2)
                ? mainBlade[0].lerp(mainBlade[1], 0.62D)
                : computeApproxBladeWorldPos(player, state);
        int coreCol = switch (id) {
            case "lisbeth_masterwork" -> 0xFF69B4;
            case "demonic_roar" -> 0x38BDF8;
            case "laughing_execution" -> 0xDC143C;
            case "iron_breaker" -> 0xE2E8F0;
            case "cascade", "cyclone", "whirlwind" -> 0xA7F3D0;
            default -> 0xFFD700;
        };
        int outerCol = switch (id) {
            case "lisbeth_masterwork", "anvil_strike" -> 0xFF8C00;
            case "demonic_roar" -> 0x6366F1;
            case "laughing_execution" -> 0x8B0000;
            case "iron_breaker" -> 0x94A3B8;
            case "cascade" -> 0x70F6A2;
            case "cyclone" -> 0x6EE7B7;
            case "whirlwind" -> 0x10B981;
            case "calamity_crusher", "blazing_spin" -> 0xFF2400;
            case "avalanche_smash", "skull_splitter" -> 0xFF4500;
            case "earth_shaker", "grand_gorge_slam" -> 0xEA580C;
            case "brutal_cleave", "rift_cleaver" -> 0xDC2626;
            case "raging_storm", "meteor_crush" -> 0xF59E0B;
            case "full_swing", "tremor_slam" -> 0xD97706;
            case "mighty_blow" -> 0xB45309;
            case "hurricane" -> 0xFFD700;
            default -> state.colorRgb;
        };
        SaoLodestoneFx.spawnPreMotionGather(level, anchor, coreCol, outerCol, "demonic_roar".equals(id) || "lisbeth_masterwork".equals(id) ? 6 : 5);
    }

    private static void spawnWave5ActiveLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave5HeavyWeaponSkill(id)) return;
        Vec3 fwd = state.hasLockedYaw
                ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                : (state.direction.lengthSqr() > 1.0E-4D ? state.direction.normalize() : player.getLookAngle().normalize());
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tipPos = (mainBlade != null && mainBlade.length >= 2) ? mainBlade[1] : computeApproxBladeWorldPos(player, state);

        if (state.phaseTick == 1 && !"blast".equals(id) && !"avalanche_smash".equals(id)
                && !"earth_cleave".equals(id) && !"iron_breaker".equals(id)
                && !"back_rush".equals(id) && !"cyclone".equals(id)
                && !"calamity_crusher".equals(id) && !"blazing_spin".equals(id)
                && !"demonic_roar".equals(id) && !"full_swing".equals(id)
                && !"brutal_cleave".equals(id) && !"mighty_blow".equals(id)
                && !"rift_cleaver".equals(id) && !"whirlwind".equals(id)
                && !"raging_storm".equals(id) && !"earth_shaker".equals(id)
                && !"skull_splitter".equals(id) && !"laughing_execution".equals(id)
                && !"grand_gorge_slam".equals(id) && !"anvil_strike".equals(id)
                && !"lisbeth_masterwork".equals(id) && !"tremor_slam".equals(id)
                && !"meteor_crush".equals(id) && !"hurricane".equals(id)) {
            int flareCore = "lisbeth_masterwork".equals(id) ? 0xFF69B4 : ("demonic_roar".equals(id) ? 0x38BDF8 : 0xFFFFFF);
            SaoLodestoneFx.spawnActivationStarFlare(level, tipPos, flareCore, state.colorRgb);
        }

        switch (id) {
            case "lisbeth_masterwork" -> {
                // Dedicated Lisbeth Exclusive Forge-Gold & Crystallite-Rose #FF8C00/#FFD700/#FF69B4 +75° masterwork vault blow feedback (removed 24.0F shake!), 2 Afterimages, AirDistortion, ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            case "demonic_roar" -> {
                // Dedicated Gleam Eyes #6366F1/#38BDF8 2-hit Zanbatou Earth-Rend + Wave Release feedback (removed 30.0F shake!), dual Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "laughing_execution" -> {
                // Dedicated PoH Mate Chopper #8B0000/#DC143C rising butcher flash-draw feedback (removed 18.0F shake!), 2 Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "iron_breaker" -> {
                // Dedicated steel-silver #94A3B8 + anvil-forge spark 2H X-cleave feedback (t=5,10 synced), dual Afterimages, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "blast" -> {
                // Dedicated molten-amber #FF6B00 2H battering-ram charge sparks, sonic streaks, dual Afterimages, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "avalanche_smash" -> {
                // Dedicated volcanic #FF4500 2H Jodan leap-slam blade embers, dual Afterimages, crater burst, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "earth_cleave" -> {
                // Dedicated molten-orange #F97316 2H grounded trench-cleave blade embers, stride Afterimage, ground-synced slam burst, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "back_rush" -> {
                // Dedicated blaze-orange #F97316 2H blindside flank-rush streaks, dual Afterimages, t=6 climax burst, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "cyclone" -> {
                // Dedicated emerald-gale #6EE7B7 1080-deg whirlwind particles, 6 mirages, calibrated hit shakes, AirDistortion & POST spiral shatter live in spawnCycloneLodestoneParticles
            }
            case "calamity_crusher" -> {
                // Dedicated crimson #FF2400 360-deg spin + Jodan slam feedback (removed 24.0F shake!), dual Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "blazing_spin" -> {
                // Dedicated molten scarlet-orange #FF2400 3-slam vertical fire-wheel particles, calibrated shakes, AirDistortion & POST shatter live in spawnBlazingSpinLodestoneParticles
            }
            case "full_swing" -> {
                // Dedicated bronze-amber #D97706 Battle Axe horizontal haymaker feedback, stride Afterimage, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "brutal_cleave" -> {
                // Dedicated crimson #DC2626 +53° diagonal executioner chop feedback (removed 20.0F shake!), Afterimage, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "mighty_blow" -> {
                // Dedicated bronze-copper #B45309 +84° athletic battle-axe vault slam feedback (removed 20.0F shake!), Afterimage, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "rift_cleaver" -> {
                // Dedicated crimson #DC2626 +76° rift-splitting vault slam feedback (removed 20.0F shake!), Afterimage, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "whirlwind" -> {
                // Dedicated emerald #10B981 720-deg battle-axe whirlwind feedback, 4 rotational Afterimages, AirDistortion & POST spiral shatter live in WeaponFamilySkillFeedback
            }
            case "raging_storm" -> {
                // Dedicated molten-amber #F59E0B 1080-deg 4-beat storm feedback, 5 rotational Afterimages, AirDistortion & POST spiral shatter live in WeaponFamilySkillFeedback
            }
            case "earth_shaker" -> {
                // Dedicated seismic volcanic #EA580C 2-beat double earth-pound feedback (removed 24.0F shake!), 2 Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "skull_splitter" -> {
                // Dedicated fiery-orange #FF4500 +88° sky-vault crown-cracking slam feedback (removed 24.0F shake!), 2 Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "grand_gorge_slam" -> {
                // Dedicated Agil Ground Gorge #EA580C +68° titan canyon-splitting slam feedback (removed 24.0F shake!), server-synced GRAND_GORGE_IMPACT, 2 Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "anvil_strike" -> {
                // Dedicated blacksmith #FF8C00 +87° forge-hammer anvil slam feedback (removed 24.0F shake!), 2 Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "meteor_crush" -> {
                // Dedicated War Mace Solar Meteor Amber #F59E0B +110° soaring meteor dive feedback (removed 24.0F shake!), 2 Afterimages, AirDistortion, ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            case "tremor_slam" -> {
                // Dedicated War Mace Bronze-Amber #D97706 2-beat counter-quake (+124° High-Left -> Center-Right & +85° vertical pile-driver) feedback (removed 20.0F shake!), 2 Afterimages, AirDistortion, ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            case "hurricane" -> {
                // Dedicated Hammer Solar-Gold #FFD700 1080-deg 3-tier tornado feedback (removed 20.0F shake!), 5 Afterimages, AirDistortion, ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            default -> {
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFFF, state.colorRgb, 5, 0.19F);
                }
            }
        }
    }

    /**
     * Wave 4: All 16 Katana (12) & Curved Sword (4) skills participating in the unified 3-layer Lodestone VFX pipeline.
     */
    public static boolean isWave4KatanaOrCurvedSkill(@Nullable String skillId) {
        if (skillId == null) return false;
        return switch (skillId) {
            case "tsujikaze", "kazekiri", "kasumi", "zekkuu", "sanzan", "gengetsu",
                 "ukifune", "tsukikage", "tsumujiguruma", "shinonome", "zetsukuu", "hiougi",
                 "reaver", "fell_crescent", "slashing_ray", "treble_scythe" -> true;
            default -> false;
        };
    }

    private static void spawnWave4PreMotionLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave4KatanaOrCurvedSkill(id) || state.phaseTick % 2 != 1) return;
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 anchor = (mainBlade != null && mainBlade.length >= 2)
                ? mainBlade[0].lerp(mainBlade[1], 0.55D)
                : computeApproxBladeWorldPos(player, state);
        int coreCol = switch (id) {
            case "hiougi", "shinonome" -> 0xFFD700;
            case "gengetsu" -> 0xFFFACD;
            case "zekkuu" -> 0xF0F8FF;
            case "slashing_ray" -> 0xE0F2FE;
            default -> 0xFFFFFF;
        };
        int outerCol = switch (id) {
            case "tsujikaze" -> 0x7DD3FC;
            case "kazekiri", "ukifune", "reaver" -> 0xEF4444;
            case "kasumi" -> 0xF87171;
            case "zekkuu" -> 0xCBD5E1;
            case "sanzan" -> 0xDC2626;
            case "gengetsu" -> 0xFDE68A;
            case "tsukikage" -> 0xB91C1C;
            case "tsumujiguruma" -> 0xDC143C;
            case "shinonome" -> 0xFF7F50;
            case "zetsukuu" -> 0xFF3333;
            case "hiougi" -> 0xFF4500;
            case "fell_crescent" -> 0xFF6B00;
            case "slashing_ray" -> 0xBAE6FD;
            case "treble_scythe" -> 0x8B5CF6;
            default -> state.colorRgb;
        };
        SaoLodestoneFx.spawnPreMotionGather(level, anchor, coreCol, outerCol, "hiougi".equals(id) ? 6 : 4);
    }

    private static void spawnWave4ActiveLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave4KatanaOrCurvedSkill(id)) return;
        Vec3 fwd = state.hasLockedYaw
                ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                : (state.direction.lengthSqr() > 1.0E-4D ? state.direction.normalize() : player.getLookAngle().normalize());
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tipPos = (mainBlade != null && mainBlade.length >= 2) ? mainBlade[1] : computeApproxBladeWorldPos(player, state);

        if (state.phaseTick == 1 && !"ukifune".equals(id) && !"zekkuu".equals(id)
                && !"tsumujiguruma".equals(id) && !"kazekiri".equals(id)
                && !"kasumi".equals(id) && !"shinonome".equals(id)
                && !"zetsukuu".equals(id) && !"sanzan".equals(id)
                && !"tsukikage".equals(id) && !"tsujikaze".equals(id)
                && !"gengetsu".equals(id) && !"hiougi".equals(id)
                && !"slashing_ray".equals(id) && !"fell_crescent".equals(id)
                && !"treble_scythe".equals(id) && !"reaver".equals(id)) {
            int flareCore = "hiougi".equals(id) ? 0xFFD700 : 0xFFFFFF;
            SaoLodestoneFx.spawnActivationStarFlare(level, tipPos, flareCore, state.colorRgb);
        }

        switch (id) {
            case "tsujikaze" -> {
                // Dedicated sky-blue whirlwind draw gale wisps, Afterimage, flare, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "kasumi" -> {
                // Dedicated Z-step mist wisps, dual Afterimages, star flare, AirDistortion & POST mist shatter live in WeaponFamilySkillFeedback
            }
            case "tsukikage" -> {
                // Dedicated blood-moon/gold beats, dual Afterimages, calibrated shake, AirDistortion & POST crescent shatter live in WeaponFamilySkillFeedback
            }
            case "gengetsu" -> {
                // Dedicated pale-gold crescent moon dust motes, dual Afterimages, flare, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "ukifune" -> {
                // Dedicated rising crimson wave flare, sparks, Afterimage, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "zekkuu" -> {
                // Dedicated Vacuum X-Cut flares, vacuum silver sparks, Afterimages, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "slashing_ray" -> {
                // Dedicated steep +68° sky-ice ray cleave sparks, Afterimage, flare, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "hiougi" -> {
                // Dedicated 3-ring ascending scarlet-gold Phoenix whirlwind sparks, 3 Afterimages, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "tsumujiguruma" -> {
                // Dedicated 720-deg crimson fire wheel sparks, Afterimages, calibrated shake, AirDistortion & rim shatter live in WeaponFamilySkillFeedback
            }
            case "kazekiri" -> {
                // Dedicated horizontal crimson gale wisps, Afterimage, star flare, AirDistortion & POST arc shatter live in WeaponFamilySkillFeedback
            }
            case "shinonome" -> {
                // Dedicated rising coral -> golden dawn feedback, Afterimage, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "sanzan" -> {
                // Dedicated 3-hit deep crimson guard-break flashes, Afterimage, calibrated shake, AirDistortion & POST vertical shatter live in WeaponFamilySkillFeedback
            }
            case "zetsukuu" -> {
                // Dedicated 4-plane crimson Iai cage flashes, Afterimages, calibrated shake, AirDistortion & POST Noto shatter live in WeaponFamilySkillFeedback
            }
            case "fell_crescent" -> {
                // Dedicated fiery-orange #FF6B00 overhead crescent sparks, sonic streaks, dual Afterimages, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "treble_scythe" -> {
                // Dedicated 3-spin amethyst-violet #8B5CF6 scythe sparks, 3 Afterimages, star flares, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "reaver" -> {
                // Dedicated heavy +26° crimson #EF4444 diagonal cleave sparks, dual Afterimages, star flare, calibrated shake, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            default -> {
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFFF, state.colorRgb, 4, 0.17F);
                }
            }
        }
    }

    /**
     * Wave 3: All 18 Rapier & Estoc skills participating in the unified 3-layer Lodestone VFX pipeline
     * (pure luminous SAO light needles, hanging geometric shapes & zero gray smoke/dust).
     */
    public static boolean isWave3RapierOrEstocSkill(@Nullable String skillId) {
        if (skillId == null) return false;
        return switch (skillId) {
            case "linear", "oblique", "splash", "rapier_parallel_sting",
                 "triangular", "quadruple_pain", "crimson_splash", "mystic_cross",
                 "neutron", "crucifixion", "glacial_flash",
                 "guilty_skewer", "scarlet_cross", "shooting_star", "flashing_penetrator",
                 "star_splash", "stardust_splash" -> true;
            default -> false;
        };
    }

    private static void spawnWave3PreMotionLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave3RapierOrEstocSkill(id) || state.phaseTick % 2 != 1) return;
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tipAnchor = (mainBlade != null && mainBlade.length >= 2)
                ? mainBlade[0].lerp(mainBlade[1], 0.72D)
                : computeApproxBladeWorldPos(player, state);
        int coreCol = switch (id) {
            case "crucifixion" -> 0xFFF8DC;
            case "guilty_skewer" -> 0xA7F3D0;
            case "scarlet_cross" -> 0xFFF1F2;
            case "shooting_star" -> 0xFFFBEB;
            case "star_splash" -> 0xE0FFFF;
            case "stardust_splash" -> 0xFCE7F3;
            default -> 0xFFFFFF;
        };
        int outerCol = switch (id) {
            case "flashing_penetrator" -> 0x38BDF8;
            case "crucifixion" -> 0xFDE68A;
            case "shooting_star" -> 0xFFB6C1;
            case "star_splash" -> 0x7FFFD4;
            case "stardust_splash" -> 0xF9A8D4;
            case "triangular" -> 0x00BFFF;
            case "quadruple_pain" -> 0xFF3648;
            case "rapier_parallel_sting" -> 0x00FA9A;
            case "scarlet_cross" -> 0xDC143C;
            case "guilty_skewer" -> 0x10B981;
            default -> state.colorRgb;
        };
        SaoLodestoneFx.spawnPreMotionGather(level, tipAnchor, coreCol, outerCol, "flashing_penetrator".equals(id) ? 6 : 4);
    }

    private static void spawnWave3ActiveLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave3RapierOrEstocSkill(id)) return;
        Vec3 fwd = state.hasLockedYaw
                ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                : (state.direction.lengthSqr() > 1.0E-4D ? state.direction.normalize() : player.getLookAngle().normalize());
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tipPos = (mainBlade != null && mainBlade.length >= 2) ? mainBlade[1] : computeApproxBladeWorldPos(player, state);

        if (state.phaseTick == 1 && !"flashing_penetrator".equals(id) && !"quadruple_pain".equals(id)
                && !"linear".equals(id) && !"splash".equals(id) && !"triangular".equals(id)
                && !"crimson_splash".equals(id) && !"mystic_cross".equals(id) && !"neutron".equals(id)
                && !"crucifixion".equals(id) && !"cascade".equals(id) && !"glacial_flash".equals(id)
                && !"guilty_skewer".equals(id) && !"scarlet_cross".equals(id)
                && !"shooting_star".equals(id) && !"star_splash".equals(id)
                && !"stardust_splash".equals(id)) {
            SaoLodestoneFx.spawnActivationStarFlare(level, tipPos, 0xFFFFFF, state.colorRgb);
        }

        switch (id) {
            case "linear", "splash", "triangular", "crimson_splash", "mystic_cross", "neutron", "crucifixion", "glacial_flash", "guilty_skewer", "scarlet_cross", "shooting_star", "star_splash", "stardust_splash" -> {
                // Dedicated flares, sparkles, Afterimages, AirDistortion & POST shatter live in WeaponFamilySkillFeedback
            }
            case "flashing_penetrator" -> {
                // Dedicated supersonic launch flare, Tier-3 shake, AirDistortion, ChromaticPulse, 4 afterimages & streaks live in WeaponFamilySkillFeedback
            }
            case "quadruple_pain" -> {
                // Dedicated 4-corner pin flares, sparkles, screenshake, Hit 4 AirDistortion/ChromaticPulse & POST shatter live in WeaponFamilySkillFeedback
            }
            default -> {
                if (state.phaseTick % 2 == 1) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFFF, state.colorRgb, 4, 0.16F);
                }
            }
        }
    }

    /**
     * Wave 2: Canonical 29-skill roster (25 One-Handed Sword + 4 Dual Blades, plus Vorpal/Sonic variants)
     * participating in the unified 3-layer Lodestone VFX pipeline.
     */
    public static boolean isWave2OneHandedOrDualSkill(@Nullable String skillId) {
        if (skillId == null) return false;
        return switch (skillId) {
            case "horizontal", "vertical", "slant", "uppercut",
                 "vertical_arc", "horizontal_arc", "rage_spike", "sonic_leap", "crimson_sonic_leap",
                 "sonic_slash", "meteor_fall", "lightning_fall", "spinning_shield",
                 "snake_bite", "sharp_nail", "falling_star",
                 "horizontal_square", "vertical_square", "vertical_four",
                 "savage_fulcrum", "serration_wave",
                 "vorpal_strike", "crimson_vorpal_strike", "incarnation_vorpal_strike",
                 "meteor_break", "deadly_sins", "howling_octave", "nova_ascension",
                 "double_circular", "starburst_stream", "the_eclipse", "twin_winged_blades" -> true;
            default -> false;
        };
    }

    private static void spawnWave2PreMotionLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave2OneHandedOrDualSkill(id) || state.phaseTick % 2 != 1) return;
        // Uppercut & Vertical Four pre-motion gather are handled exclusively by WeaponFamilySkillFeedback (zero duplicate gather)
        if ("uppercut".equals(id) || "vertical_four".equals(id)) return;
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 anchor = (mainBlade != null && mainBlade.length >= 2)
                ? mainBlade[0].lerp(mainBlade[1], 0.58D)
                : computeApproxBladeWorldPos(player, state);
        if (isAnyVorpalStrikeId(id)) {
            int coreCol = "incarnation_vorpal_strike".equals(id) ? 0xFFD700
                    : ("crimson_vorpal_strike".equals(id) ? 0xFEF08A : 0xFFFFFF);
            int outerCol = "crimson_vorpal_strike".equals(id) ? 0xE11D48 : 0xFF0033;
            SaoLodestoneFx.spawnPreMotionGather(level, anchor, coreCol, outerCol, 6);
        } else if ("twin_winged_blades".equals(id)) {
            SaoLodestoneFx.spawnPreMotionGather(level, anchor, 0xFFD700, 0x6A0DAD, 5);
            Vec3[] offBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.OFF_HAND, 1.0F);
            if (offBlade != null && offBlade.length >= 2) {
                SaoLodestoneFx.spawnPreMotionGather(level, offBlade[0].lerp(offBlade[1], 0.58D), 0xE0F7FA, 0x40C4FF, 5);
            }
        } else if ("sonic_leap".equals(id)) {
            SaoLodestoneFx.spawnPreMotionGather(level, anchor, 0xFFFFFF, 0x00FF7F, 5);
        } else if ("crimson_sonic_leap".equals(id)) {
            SaoLodestoneFx.spawnPreMotionGather(level, anchor, 0xFEF08A, 0xF43F5E, 6);
        } else if ("meteor_break".equals(id)) {
            SaoLodestoneFx.spawnPreMotionGather(level, anchor, 0xF59E0B, 0xFF2200, 5);
        } else {
            SaoLodestoneFx.spawnPreMotionGather(level, anchor, 0xFFFFFF, state.colorRgb, 4);
        }
    }

    private static void spawnWave2ActiveLodestone(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null || state.definition == null) return;
        String id = state.definition.id();
        if (!isWave2OneHandedOrDualSkill(id)) return;
        // Uppercut & Vertical Four active sparks/flares are owned exclusively by WeaponFamilySkillFeedback (zero duplicate flare)
        if ("uppercut".equals(id) || "vertical_four".equals(id)) return;
        Vec3 fwd = state.hasLockedYaw
                ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                : (state.direction.lengthSqr() > 1.0E-4D ? state.direction.normalize() : player.getLookAngle().normalize());
        Vec3[] mainBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tipPos = (mainBlade != null && mainBlade.length >= 2) ? mainBlade[1] : computeApproxBladeWorldPos(player, state);

        if (state.phaseTick == 1) {
            int flareCore = "incarnation_vorpal_strike".equals(id) ? 0xFFD700 : 0xFFFFFF;
            SaoLodestoneFx.spawnActivationStarFlare(level, tipPos, flareCore, state.colorRgb);
        }

        if (isAnyVorpalStrikeId(id)) {
            int outerCol = "incarnation_vorpal_strike".equals(id) ? 0xFFD700 : state.colorRgb;
            if (state.phaseTick == 1) {
                float shake = "incarnation_vorpal_strike".equals(id) ? 0.92F
                        : ("crimson_vorpal_strike".equals(id) ? 0.84F : 0.78F);
                SaoLodestoneFx.triggerTieredScreenshake(player.position(), 3, shake);
            } else if ("vorpal_strike".equals(id) && state.phaseTick == 2) {
                Vec3 piercePt = player.position().add(0.0D, 1.15D, 0.0D).add(fwd.scale(2.85D));
                SaoLodestoneFx.spawnImpactBurst(level, piercePt, 0xFFFFFF, 0xFF0033, 20, 0.24F);
                SaoLodestoneFx.spawnActivationStarFlare(level, piercePt, 0xFFFFFF, 0xFF0033);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(piercePt, 0.62F, 260L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.65F, -0.35F, 0.36F, 200L);
            } else if ("crimson_vorpal_strike".equals(id) && state.phaseTick == 2) {
                Vec3 piercePt = player.position().add(0.0D, 1.18D, 0.0D).add(fwd.scale(3.85D));
                SaoLodestoneFx.spawnImpactBurst(level, piercePt, 0xFEF08A, 0xE11D48, 26, 0.28F);
                SaoLodestoneFx.spawnActivationStarFlare(level, piercePt, 0xFEF08A, 0xE11D48);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(piercePt, 0.72F, 280L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.72F, -0.38F, 0.38F, 220L);
            } else if ("incarnation_vorpal_strike".equals(id) && state.phaseTick == 2) {
                Vec3 piercePt = player.position().add(0.0D, 1.18D, 0.0D).add(fwd.scale(5.20D));
                SaoLodestoneFx.spawnImpactBurst(level, piercePt, 0xFFD700, 0xFF1744, 32, 0.32F);
                SaoLodestoneFx.spawnActivationStarFlare(level, piercePt, 0xFFD700, 0xFF1744);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(piercePt, 0.85F, 320L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.82F, -0.42F, 0.42F, 240L);
            }
            SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd.scale(-1.0D),
                    "incarnation_vorpal_strike".equals(id) ? 0xFFD700 : 0xFFFFFF, outerCol, 6, 0.22F);
        } else if ("meteor_break".equals(id)) {
            if (state.phaseTick == 4 || state.phaseTick == 10) {
                // Amber #F59E0B martial-arts shoulder/elbow body-check shockwave bursts + Tier 1 micro-shake
                Vec3 checkPt = player.position().add(0.0D, 1.15D, 0.0D).add(fwd.scale(1.15D));
                SaoLodestoneFx.spawnImpactBurst(level, checkPt, 0xFFFBEB, 0xF59E0B, 14, 0.20F);
                SaoLodestoneFx.spawnActivationStarFlare(level, checkPt, 0xFFFFFF, 0xF59E0B);
                SaoLodestoneFx.triggerTieredScreenshake(checkPt, 1, 0.22F);
            } else if (state.phaseTick == 19) {
                // Hit 7 (t=19) 2-handed Meteor Slam touchdown: Tier 3 crimson-gold recoil + distortion + burst
                Vec3 slamPt = player.position().add(fwd.scale(2.2D)).add(0.0D, 0.45D, 0.0D);
                SaoLodestoneFx.triggerTieredScreenshake(slamPt, 3, 0.68F);
                SaoLodestoneFx.spawnImpactBurst(level, slamPt, 0xFFFBEB, 0xFF2200, 22, 0.24F);
                SaoLodestoneFx.spawnActivationStarFlare(level, slamPt, 0xFFFFFF, 0xFF6A00);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(slamPt, 0.58F, 260L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.55F, -0.32F, 0.32F, 190L);
            } else if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFE0, 0xFF2200, 4, 0.18F);
            }
        } else if ("starburst_stream".equals(id)) {
            if (state.phaseTick == 37) {
                Vec3 climaxPt = player.position().add(fwd.scale(1.85D)).add(0.0D, 1.15D, 0.0D);
                SaoLodestoneFx.triggerTieredScreenshake(climaxPt, 4, 28.0F);
                SaoLodestoneFx.spawnImpactBurst(level, climaxPt, 0x1E90FF, 0x00FA9A, 24, 0.24F);
                SaoLodestoneFx.spawnActivationStarFlare(level, climaxPt, 0xFFFFFF, 0x00FA9A);
            }
        } else if ("the_eclipse".equals(id)) {
            if (state.phaseTick == 49) {
                Vec3 climaxPt = player.position().add(fwd.scale(2.0D)).add(0.0D, 1.25D, 0.0D);
                SaoLodestoneFx.triggerTieredScreenshake(climaxPt, 4, 32.0F);
                SaoLodestoneFx.spawnImpactBurst(level, climaxPt, 0xFFD966, 0x8A2BE2, 28, 0.26F);
                SaoLodestoneFx.spawnActivationStarFlare(level, climaxPt, 0xFFFFFF, 0xFFD966);
            }
        } else if ("twin_winged_blades".equals(id)) {
            if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFD700, 0x6A0DAD, 4, 0.18F);
                Vec3[] offBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.OFF_HAND, 1.0F);
                if (offBlade != null && offBlade.length >= 2) {
                    SaoLodestoneFx.spawnTangentialSlashSparks(level, offBlade[1], fwd, 0xE0F7FA, 0x40C4FF, 4, 0.18F);
                }
            }
        } else if ("sonic_leap".equals(id)) {
            // Canon SAO 1H Sword Sonic Leap (#00FF7F): supersonic emerald rush sparks (t=1..6) + landing cleave burst & Tier-2 shake (t=7)
            if (state.phaseTick <= 6) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd.scale(-1.0D), 0xFFFFFF, 0x00FF7F, 5, 0.22F);
            }
            if (state.phaseTick == 7) {
                Vec3 cleavePt = player.position().add(0.0D, 1.10D, 0.0D).add(fwd.scale(2.35D));
                SaoLodestoneFx.spawnImpactBurst(level, cleavePt, 0xFFFFFF, 0x00FF7F, 18, 0.22F);
                SaoLodestoneFx.spawnActivationStarFlare(level, cleavePt, 0xFFFFFF, 0x00FF7F);
                SaoLodestoneFx.triggerTieredScreenshake(cleavePt, 2, 0.56F);
            }
        } else if ("crimson_sonic_leap".equals(id)) {
            // Red Rose Incarnation Crimson Sonic Leap (#F43F5E / #FF2400): supersonic crimson-gold rush sparks (t=1..6) + cleave burst & Tier-2 shake (t=7)
            if (state.phaseTick <= 6) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd.scale(-1.0D), 0xFEF08A, 0xF43F5E, 6, 0.24F);
            }
            if (state.phaseTick == 7) {
                Vec3 cleavePt = player.position().add(0.0D, 1.08D, 0.0D).add(fwd.scale(2.55D));
                SaoLodestoneFx.spawnImpactBurst(level, cleavePt, 0xFEF08A, 0xFF2400, 22, 0.25F);
                SaoLodestoneFx.spawnActivationStarFlare(level, cleavePt, 0xFEF08A, 0xF43F5E);
                SaoLodestoneFx.triggerTieredScreenshake(cleavePt, 2, 0.64F);
            }
        } else if ("sonic_slash".equals(id)) {
            // Handled exclusively by WeaponFamilySkillFeedback.tickSonicSlashFeedback + tickSonicSlashPostShatter (zero duplicate sparks/afterimages)
        } else if ("falling_star".equals(id)) {
            if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd.scale(-1.0D), 0xFFFFFF, 0xC084FC, 5, 0.18F);
            }
        } else if ("slant".equals(id)) {
            // Canon SAO 1H Sword Slant (1h -> 7h diagonal breeze #5CE1FF): diagonal tangential sparks + Tier-1 micro shake at t=2
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double tilt = Math.toRadians(42.0D);
            Vec3 diagTangent = rightAxis.scale(-Math.cos(tilt)).add(0.0D, -Math.sin(tilt), 0.0D).add(fwd.scale(0.32D)).normalize();
            if (state.phaseTick <= 3) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, diagTangent, 0xFFFFFF, 0x5CE1FF, 5, 0.16F);
            }
            if (state.phaseTick == 2) {
                Vec3 cutPt = player.position().add(0.0D, 1.24D, 0.0D).add(fwd.scale(2.15D));
                SaoLodestoneFx.spawnImpactBurst(level, cutPt, 0xFFFFFF, 0x5CE1FF, 12, 0.18F);
                SaoLodestoneFx.triggerTieredScreenshake(cutPt, 1, 0.24F);
            }
        } else if ("vertical_arc".equals(id)) {
            // Canon SAO 1H Sword Vertical Arc (2-hit V-shaped combo #00D8FF):
            // Branch 1 downstroke sparks (t=1..4) + V-bottom rebound burst (t=5) + Branch 2 rising sparks (t=7..11) + Tier-1 shakes
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double vTilt = Math.toRadians(20.0D);
            if (state.phaseTick <= 4) {
                Vec3 downTang = rightAxis.scale(-Math.sin(vTilt)).add(0.0D, -Math.cos(vTilt), 0.0D).add(fwd.scale(0.28D)).normalize();
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, downTang, 0xFFFFFF, 0x00D8FF, 5, 0.16F);
            } else if (state.phaseTick >= 7 && state.phaseTick <= 11) {
                Vec3 upTang = rightAxis.scale(-Math.sin(vTilt)).add(0.0D, Math.cos(vTilt), 0.0D).add(fwd.scale(0.28D)).normalize();
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, upTang, 0xFFFFFF, 0x00D8FF, 5, 0.18F);
            }
            if (state.phaseTick == 3) {
                Vec3 hit1Pt = player.position().add(0.0D, 1.15D, 0.0D).add(fwd.scale(2.15D)).add(rightAxis.scale(0.32D));
                SaoLodestoneFx.spawnImpactBurst(level, hit1Pt, 0xFFFFFF, 0x00D8FF, 11, 0.18F);
                SaoLodestoneFx.triggerTieredScreenshake(hit1Pt, 1, 0.24F);
            } else if (state.phaseTick == 5) {
                Vec3 vBottom = player.position().add(0.0D, 0.28D, 0.0D).add(fwd.scale(2.15D));
                SaoLodestoneFx.spawnImpactBurst(level, vBottom, 0xE0F9FF, 0x00D8FF, 9, 0.14F);
            } else if (state.phaseTick == 10) {
                Vec3 hit2Pt = player.position().add(0.0D, 1.52D, 0.0D).add(fwd.scale(2.15D)).add(rightAxis.scale(-0.34D));
                SaoLodestoneFx.spawnImpactBurst(level, hit2Pt, 0xFFFFFF, 0x00D8FF, 14, 0.20F);
                SaoLodestoneFx.triggerTieredScreenshake(hit2Pt, 1, 0.30F);
            }
        } else if ("horizontal_arc".equals(id)) {
            // Canon SAO 1H Sword Horizontal Arc (2-hit twin horizontal figure-S sweep #00E5FF):
            // Tier 1 Right->Left sparks (t=1..4) + turnaround spark (t=5) + Tier 2 Left->Right backhand sparks (t=7..11) + Tier-1 shakes
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
            if (state.phaseTick <= 4) {
                Vec3 leftTang = rightAxis.scale(-sideSign).add(fwd.scale(0.25D)).normalize();
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, leftTang, 0xFFFFFF, 0x00E5FF, 5, 0.17F);
            } else if (state.phaseTick >= 7 && state.phaseTick <= 11) {
                Vec3 rightTang = rightAxis.scale(sideSign).add(fwd.scale(0.25D)).normalize();
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, rightTang, 0xFFFFFF, 0x00E5FF, 5, 0.18F);
            }
            if (state.phaseTick == 3) {
                Vec3 hit1Pt = player.position().add(0.0D, 1.28D, 0.0D).add(fwd.scale(2.45D));
                SaoLodestoneFx.spawnImpactBurst(level, hit1Pt, 0xFFFFFF, 0x00E5FF, 11, 0.18F);
                SaoLodestoneFx.triggerTieredScreenshake(hit1Pt, 1, 0.24F);
            } else if (state.phaseTick == 5) {
                Vec3 turnPt = player.position().add(0.0D, 1.12D, 0.0D).add(fwd.scale(1.15D)).add(rightAxis.scale(-sideSign * 1.95D));
                SaoLodestoneFx.spawnImpactBurst(level, turnPt, 0xE0F9FF, 0x00E5FF, 8, 0.14F);
            } else if (state.phaseTick == 10) {
                Vec3 hit2Pt = player.position().add(0.0D, 0.96D, 0.0D).add(fwd.scale(2.55D));
                SaoLodestoneFx.spawnImpactBurst(level, hit2Pt, 0xFFFFFF, 0x00E5FF, 14, 0.20F);
                SaoLodestoneFx.triggerTieredScreenshake(hit2Pt, 1, 0.28F);
            }
        } else if ("rage_spike".equals(id)) {
            // Canon SAO 1H Sword Rage Spike (#38BDF8): high-velocity backward-streaming rush sparks (t=1..5) + piercing impact burst & Tier-2 shake (t=4)
            if (state.phaseTick <= 5) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd.scale(-1.0D), 0xE0F2FE, 0x38BDF8, 5, 0.22F);
            }
            if (state.phaseTick == 4) {
                Vec3 piercePt = player.position().add(0.0D, 1.15D, 0.0D).add(fwd.scale(2.85D));
                SaoLodestoneFx.spawnImpactBurst(level, piercePt, 0xFFFFFF, 0x38BDF8, 16, 0.22F);
                SaoLodestoneFx.spawnActivationStarFlare(level, piercePt, 0xFFFFFF, 0x38BDF8);
                SaoLodestoneFx.triggerTieredScreenshake(piercePt, 2, 0.42F);
            }
        } else if ("snake_bite".equals(id)) {
            // Canon SAO 1H Sword Snake Bite (#A855F7): Fang 1 Left->Right sparks (t=1..2) + Fang 2 Right->Left sparks (t=3..4) + twin Tier-1 impact bursts
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
            if (state.phaseTick <= 2) {
                Vec3 tang1 = rightAxis.scale(sideSign).add(fwd.scale(0.28D)).normalize();
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, tang1, 0xFFFFFF, 0xA855F7, 5, 0.18F);
            } else if (state.phaseTick <= 4) {
                Vec3 tang2 = rightAxis.scale(-sideSign).add(fwd.scale(0.28D)).normalize();
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, tang2, 0xFFFFFF, 0xD8B4FE, 5, 0.19F);
            }
            if (state.phaseTick == 1) {
                Vec3 bite1 = player.position().add(0.0D, 0.94D, 0.0D).add(fwd.scale(2.20D));
                SaoLodestoneFx.spawnImpactBurst(level, bite1, 0xFFFFFF, 0xA855F7, 11, 0.18F);
                SaoLodestoneFx.triggerTieredScreenshake(bite1, 1, 0.24F);
            } else if (state.phaseTick == 3) {
                Vec3 bite2 = player.position().add(0.0D, 1.08D, 0.0D).add(fwd.scale(2.25D));
                SaoLodestoneFx.spawnImpactBurst(level, bite2, 0xFFFFFF, 0xD8B4FE, 15, 0.21F);
                SaoLodestoneFx.spawnActivationStarFlare(level, bite2, 0xFFFFFF, 0xA855F7);
                SaoLodestoneFx.triggerTieredScreenshake(bite2, 1, 0.30F);
            }
        } else if ("sharp_nail".equals(id)) {
            // Canon SAO 1H Sword Sharp Nail (#FF1E00 -> #FF6A00): 3-beat diagonal crimson-orange claw sparks + bursts & shakes at t=3/7/11
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
            double tilt = Math.toRadians(42.0D);
            Vec3 downTang = rightAxis.scale(-Math.cos(tilt) * sideSign).add(0.0D, -Math.sin(tilt), 0.0D).add(fwd.scale(0.28D)).normalize();
            Vec3 upTang = rightAxis.scale(Math.cos(tilt) * sideSign).add(0.0D, Math.sin(tilt), 0.0D).add(fwd.scale(0.28D)).normalize();
            if (state.phaseTick <= 4) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, downTang, 0xFF6A00, 0xFF1E00, 5, 0.18F);
            } else if (state.phaseTick <= 8) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, upTang, 0xFFF0F0, 0xFF6A00, 5, 0.19F);
            } else {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, downTang, 0xFFFFFF, 0xFF1E00, 6, 0.21F);
            }
            if (state.phaseTick == 3) {
                Vec3 pt = tipPos;
                SaoLodestoneFx.spawnImpactBurst(level, pt, 0xFF6A00, 0xFF1E00, 11, 0.18F);
                SaoLodestoneFx.triggerTieredScreenshake(pt, 1, 0.22F);
            } else if (state.phaseTick == 7) {
                Vec3 pt = tipPos;
                SaoLodestoneFx.spawnImpactBurst(level, pt, 0xFFF0F0, 0xFF6A00, 12, 0.19F);
                SaoLodestoneFx.triggerTieredScreenshake(pt, 1, 0.24F);
            } else if (state.phaseTick == 11) {
                Vec3 pt = tipPos;
                SaoLodestoneFx.spawnImpactBurst(level, pt, 0xFFFFFF, 0xFF1E00, 18, 0.23F);
                SaoLodestoneFx.spawnActivationStarFlare(level, pt, 0xFFFFFF, 0xFF6A00);
                SaoLodestoneFx.triggerTieredScreenshake(pt, 2, 0.38F);
            }
        } else if ("horizontal_square".equals(id)) {
            // Canon SAO 1H Sword Horizontal Square (#00F0FF): 4-edge tangential cyan sparks + corner lock bursts at t=1/5/9/13
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 sweepTang;
            if (state.phaseTick <= 4) {
                sweepTang = rightAxis.scale(-sideSign).add(fwd.scale(0.30D)).normalize();
            } else if (state.phaseTick <= 8) {
                sweepTang = rightAxis.scale(sideSign).add(fwd.scale(0.30D)).normalize();
            } else if (state.phaseTick <= 12) {
                double spinAng = ((state.phaseTick - 9) / 4.0D) * Math.PI * 2.0D;
                sweepTang = fwd.scale(-Math.sin(spinAng)).add(rightAxis.scale(-Math.cos(spinAng) * sideSign)).normalize();
            } else {
                sweepTang = rightAxis.scale(-sideSign).add(fwd.scale(0.25D)).normalize();
            }
            if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, sweepTang, 0xFFFFFF, 0x00F0FF, 5, 0.18F);
            }
            if (state.phaseTick == 1 || state.phaseTick == 5 || state.phaseTick == 9 || state.phaseTick == 13) {
                int edgeIdx = (state.phaseTick - 1) / 4;
                Vec3 sqCenter = player.position().add(fwd.scale(1.15D)).add(0.0D, 1.05D, 0.0D);
                Vec3[] corners = com.saofulldive.client.renderer.effect.OneHandedSkillGeometry
                        .horizontalSquare(sqCenter, fwd, 2.05D);
                Vec3 lockPt = corners[edgeIdx];
                float[] shakes = {0.18F, 0.20F, 0.24F, 0.28F};
                SaoLodestoneFx.spawnImpactBurst(level, lockPt, 0xFFFFFF, 0x00F0FF, edgeIdx == 3 ? 14 : 10, 0.19F);
                if (edgeIdx == 3) {
                    SaoLodestoneFx.spawnActivationStarFlare(level, sqCenter, 0xFFFFFF, 0x00F0FF);
                }
                SaoLodestoneFx.triggerTieredScreenshake(lockPt, 1, shakes[edgeIdx]);
            }
        } else if ("vertical_square".equals(id)) {
            // Canon SAO 1H Sword Vertical Square (#00BFFF): 4-edge sapphire diamond sparks (Bottom->Left->Top->Right->Bottom) + corner bursts at t=3/6/9/12
            double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 diamondCenter = player.position().add(0.0D, 1.30D, 0.0D).add(fwd.scale(1.55D));
            Vec3[] corners = com.saofulldive.client.renderer.effect.OneHandedSkillGeometry
                    .verticalSquare(diamondCenter, fwd, 1.15D);
            int edgeIdx = Math.min(3, Math.max(0, (state.phaseTick - 1) / 3));
            if (sideSign < 0.0D) {
                Vec3 swap = corners[1];
                corners[1] = corners[3];
                corners[3] = swap;
            }
            Vec3 edgeTang = corners[(edgeIdx + 1) % 4].subtract(corners[edgeIdx]).normalize();
            if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, edgeTang, 0xFFFFFF, 0x00BFFF, 5, 0.18F);
            }
            if (state.phaseTick == 3 || state.phaseTick == 6 || state.phaseTick == 9 || state.phaseTick == 12) {
                int targetCorner = (edgeIdx + 1) % 4;
                Vec3 lockPt = corners[targetCorner];
                float[] shakes = {0.18F, 0.20F, 0.24F, 0.30F};
                SaoLodestoneFx.spawnImpactBurst(level, lockPt, 0xFFFFFF, 0x00BFFF, edgeIdx == 3 ? 14 : 10, 0.19F);
                if (edgeIdx == 3) {
                    SaoLodestoneFx.spawnActivationStarFlare(level, diamondCenter, 0xFFFFFF, 0x00BFFF);
                }
                SaoLodestoneFx.triggerTieredScreenshake(lockPt, 1, shakes[edgeIdx]);
            }
        } else if ("savage_fulcrum".equals(id)) {
            // Canon SAO 1H Sword Savage Fulcrum (#00FFFF): 3-stroke icy numeral "4" sparks + node bursts at t=3/8/14
            Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
            rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
            double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
            Vec3 strokeTang;
            if (state.phaseTick <= 5) {
                strokeTang = rightAxis.scale(-sideSign).add(fwd.scale(0.24D)).normalize();
            } else if (state.phaseTick <= 10) {
                strokeTang = rightAxis.scale(sideSign).add(0, 1.0D, 0).add(fwd.scale(0.24D)).normalize();
            } else {
                strokeTang = new Vec3(0.0D, -1.0D, 0.0D).add(fwd.scale(0.28D)).normalize();
            }
            if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, strokeTang, 0xFFFFFF, 0x00FFFF, 5, 0.18F);
            }
            if (state.phaseTick == 3 || state.phaseTick == 8 || state.phaseTick == 14) {
                Vec3[] nodes = computeSavageFulcrumDigit4Points(player, state);
                Vec3 burstPt = state.phaseTick == 3 ? nodes[1] : (state.phaseTick == 8 ? nodes[0] : tipPos);
                float shake = state.phaseTick == 3 ? 0.20F : (state.phaseTick == 8 ? 0.22F : 0.32F);
                SaoLodestoneFx.spawnImpactBurst(level, burstPt, 0xFFFFFF, 0x00FFFF, state.phaseTick == 14 ? 14 : 10, 0.19F);
                SaoLodestoneFx.triggerTieredScreenshake(burstPt, 1, shake);
            }
        } else if ("vertical_four".equals(id)) {
            if (state.phaseTick % 2 == 1) {
                SaoLodestoneFx.spawnTangentialSlashSparks(level, tipPos, fwd, 0xFFFFFF, state.colorRgb, 4, 0.16F);
            }
        }
    }

    /**
     * Wave 0 (W0.4): True during the 8-tick Skill Connect post-motion cancel window when the active
     * skill permits chaining, chain count is below cap, and the player's loadout qualifies
     * (Dual Wield or 1H Sword + Martial Arts).
     */
    public static boolean isSkillConnectCueWindow(@Nullable ClientSkillState state, boolean canPerformSkillConnect) {
        if (!canPerformSkillConnect || state == null || state.definition == null) return false;
        if (state.phase != SkillPhase.POST_MOTION) return false;
        if (!state.definition.allowSkillConnect()) return false;
        if (state.skillConnectChainCount >= SwordSkillEngine.MAX_SKILL_CONNECT_LINKS) return false;
        return state.phaseTick >= 1 && state.phaseTick <= SwordSkillEngine.SKILL_CONNECT_WINDOW_TICKS;
    }

    private static void flushBufferedLocalCombatAction(AbstractClientPlayer player, ClientSkillState state, long clientTick) {
        if (player == null || state == null || !state.isActive() || state.definition == null) return;
        var ready = com.saofulldive.client.input.CombatInputBuffer.pollReadyAction(
                clientTick,
                state.phase,
                state.phaseTick,
                state.phaseDuration,
                state.definition.allowSkillConnect(),
                state.definition.allowParryCancel(),
                state.definition.allowSwitchCancel()
        );
        switch (ready) {
            case SKILL_CONNECT -> {
                String skillId = resolveSelectedSkillForLocalPlayer(player, true);
                if (skillId != null) {
                    com.saofulldive.common.network.ModPacketHandler.sendToServer(
                            new com.saofulldive.common.network.packet.c2s.CancelSwordSkillC2SPacket(
                                    SwordSkillEngine.CancelReason.SKILL_CONNECT.ordinal(), skillId));
                }
            }
            case PARRY_CANCEL -> com.saofulldive.common.network.ModPacketHandler.sendToServer(
                    new com.saofulldive.common.network.packet.c2s.CancelSwordSkillC2SPacket(
                            SwordSkillEngine.CancelReason.PARRY_CANCEL.ordinal(), ""));
            case SWITCH_CANCEL -> com.saofulldive.common.network.ModPacketHandler.sendToServer(
                    new com.saofulldive.common.network.packet.c2s.CancelSwordSkillC2SPacket(
                            SwordSkillEngine.CancelReason.SWITCH_CANCEL.ordinal(), ""));
            case NONE -> {}
        }
    }

    public static void onImpactPacket(SwordSkillImpactS2CPacket msg) {
        SaoPolygonShardManager.spawnImpactBurst(
                new Vec3(msg.x(), msg.y(), msg.z()),
                msg.colorRgb(),
                msg.shakeStrength(),
                msg.sparkCount(),
                msg.fragrantOliveBlossom()
        );
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null) return;

        for (LivingEntity player : skillCasters(mc.level)) {
            ClientSkillState state = STATES.get(player.getUUID());
            if (state != null && state.isActive() && state.definition != null) {
                if (player instanceof Player p) EpicFightWoMBridge.ensureEpicFightMode(p);
                LAST_EF_ATTACKING.put(player.getUUID(), false);
                MultiLayeredSlashRibbonRenderer.recordNormalWeaponTick(player, ItemStack.EMPTY, ItemStack.EMPTY, false, false);
                RECENT_SKILL_END_MS.put(player.getUUID(), System.currentTimeMillis());
                if ((isAnyVorpalStrikeId(state.definition.id())
                        || usesDedicatedOneHandedVfx(state.definition.id()))
                        && !isHeavyGroundSlamSkill(state.definition.id())) {
                    RECENT_VORPAL_END_MS.put(player.getUUID(), System.currentTimeMillis());
                    player.setSprinting(false);
                } else if (isHeavyGroundSlamSkill(state.definition.id())) {
                    player.setSprinting(false);
                } else if ("blue_rose_enhance".equals(state.definition.id())
                        || "blue_rose_recollection".equals(state.definition.id())
                        || "red_rose_enhance".equals(state.definition.id())
                        || "red_rose_recollection".equals(state.definition.id())
                        || "fragrant_olive_enhance".equals(state.definition.id())
                        || "fragrant_olive_recollection".equals(state.definition.id())
                        || "time_piercing_enhance".equals(state.definition.id())
                        || "time_piercing_recollection".equals(state.definition.id())
                        || "object_eraser_authority".equals(state.definition.id())
                        || "night_sky_enhance".equals(state.definition.id())) {
                    player.setSprinting(false);
                }
                if ("vertical_arc".equals(state.definition.id())
                        || "slant".equals(state.definition.id())
                        || "horizontal_arc".equals(state.definition.id())
                        || "snake_bite".equals(state.definition.id())
                        || "sharp_nail".equals(state.definition.id())
                        || "deadly_sins".equals(state.definition.id())
                        || "howling_octave".equals(state.definition.id())
                        || "meteor_break".equals(state.definition.id())
                        || "nova_ascension".equals(state.definition.id())
                        || "heaven_piercing_enhance".equals(state.definition.id())
                        || "twin_winged_blades".equals(state.definition.id())
                        || "starburst_stream".equals(state.definition.id())
                        || "the_eclipse".equals(state.definition.id())
                        || "double_circular".equals(state.definition.id())
                        || "mothers_rosario".equals(state.definition.id())
                        || "night_sky_enhance".equals(state.definition.id())
                        || "night_sky_recollection".equals(state.definition.id())
                        || "blue_rose_enhance".equals(state.definition.id())
                        || "blue_rose_recollection".equals(state.definition.id())
                        || "red_rose_enhance".equals(state.definition.id())
                        || "red_rose_recollection".equals(state.definition.id())) {
                    Vec3 curVel = player.getDeltaMovement();
                    if (curVel.y > 0.0D) {
                        player.setDeltaMovement(curVel.x, 0.0D, curVel.z);
                    }
                }
                if (!isActiveSpinning(state)) {
                    enforceActiveSkillModelFacing(player, state, null, true);
                }
                if (!state.advancePredictedPhaseTick()) continue;
                if (player == mc.player) {
                    flushBufferedLocalCombatAction(mc.player, state, mc.level.getGameTime());
                }
                Vec3 bladeApprox = computeApproxBladeWorldPos(player, state);

                switch (state.phase) {
                    case PRE_MOTION -> {
                        spawnWave2PreMotionLodestone(mc.level, player, state);
                        spawnWave3PreMotionLodestone(mc.level, player, state);
                        spawnWave4PreMotionLodestone(mc.level, player, state);
                        spawnWave5PreMotionLodestone(mc.level, player, state);
                        spawnWave6PreMotionLodestone(mc.level, player, state);
                        if ("night_sky_recollection".equals(state.definition.id())) {
                            // Phase 1 Charge (Ticks 0-22): converge motes straight into swordGatherPos (playerPos + 0, 4.5, 0)
                            Vec3 swordGatherPos = player.position().add(0.0D, 4.5D, 0.0D);
                            for (int i = 0; i < 7; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double dist = 7.0D + RNG.nextDouble() * 14.0D;
                                double yOff = 4.0D + RNG.nextDouble() * 14.0D;
                                Vec3 start = player.position().add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                int bucket = RNG.nextInt(20);
                                int col = (bucket < 6) ? 0xFFFFFF
                                        : ((bucket < 12) ? 0xF8F8FF
                                        : ((bucket < 15) ? 0xFFD700
                                        : ((bucket < 17) ? 0xFFE875
                                        : ((bucket < 19) ? 0xB026FF : 0x8A2BE2))));
                                SaoPolygonShardManager.spawnConvergingMote(start, swordGatherPos, col);
                            }
                            for (int i = 0; i < 2; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double r = 0.6D + RNG.nextDouble() * 2.9D;
                                Vec3 circlePos = player.position().add(Math.cos(ang) * r, 0.12D + RNG.nextDouble() * 0.45D, Math.sin(ang) * r);
                                SaoPolygonShardManager.spawnStarDustMote(circlePos,
                                        (i == 0) ? 0xFFFFFF : ((state.phaseTick & 1) == 0 ? 0xFFD700 : 0xB026FF),
                                        1.10F, 11);
                            }
                            if (state.phaseTick == 15 || state.phaseTick == 20) {
                                float chargeShake = state.phaseTick == 15 ? 0.34F : 0.24F;
                                ScreenshakeHandler.addScreenshake(
                                        ScreenshakeBuilder.create()
                                                .setDuration(7)
                                                .setStrength(chargeShake, 0.0F)
                                                .setEasing(Easing.EXPO_OUT)
                                                .placedAt(player.position(), 26.0F)
                                                .build()
                                );
                            }
                        } else if ("blue_rose_enhance".equals(state.definition.id())
                                || "blue_rose_recollection".equals(state.definition.id())) {
                            Vec3 raisedGatherPos = player.position().add(0.0D, 2.55D, 0.0D);
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                raisedGatherPos = endpoints[0].lerp(endpoints[1], 0.55D);
                            }
                            boolean isUlt = "blue_rose_recollection".equals(state.definition.id());
                            int count = isUlt ? 10 : 7;
                            for (int i = 0; i < count; i++) {
                                double ang = (state.phaseTick * 0.45D) + (Math.PI * 2.0D * i) / count + (RNG.nextDouble() - 0.5D) * 0.35D;
                                double dist = (isUlt ? 2.4D : 1.6D) + RNG.nextDouble() * (isUlt ? 3.2D : 1.8D);
                                double yOff = (RNG.nextDouble() - 0.25D) * 2.4D;
                                Vec3 start = raisedGatherPos.add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE : WeaponIdentityHelper.COLOR_BLUE_ROSE_SAPPHIRE);
                                SaoPolygonShardManager.spawnConvergingMote(start, raisedGatherPos, col);
                            }
                            for (int i = 0; i < 3; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double r = 0.7D + RNG.nextDouble() * 1.6D;
                                Vec3 starPos = player.position().add(Math.cos(ang) * r, 0.35D + RNG.nextDouble() * 2.4D, Math.sin(ang) * r);
                                SaoPolygonShardManager.spawnStarDustMote(starPos,
                                        (i == 0) ? WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST : WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE,
                                        1.15F, 12);
                            }
                        } else if ("red_rose_enhance".equals(state.definition.id())
                                || "red_rose_recollection".equals(state.definition.id())) {
                            Vec3 raisedGatherPos = player.position().add(0.0D, 2.55D, 0.0D);
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                raisedGatherPos = endpoints[0].lerp(endpoints[1], 0.55D);
                            }
                            boolean isUlt = "red_rose_recollection".equals(state.definition.id());
                            int count = isUlt ? 10 : 7;
                            for (int i = 0; i < count; i++) {
                                double ang = (state.phaseTick * 0.45D) + (Math.PI * 2.0D * i) / count + (RNG.nextDouble() - 0.5D) * 0.35D;
                                double dist = (isUlt ? 2.4D : 1.6D) + RNG.nextDouble() * (isUlt ? 3.2D : 1.8D);
                                double yOff = (RNG.nextDouble() - 0.25D) * 2.4D;
                                Vec3 start = raisedGatherPos.add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                int col = (i % 4 == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_WHITE
                                        : ((i % 4 == 1) ? WeaponIdentityHelper.COLOR_RED_ROSE_ICE_SHARD : WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD);
                                SaoPolygonShardManager.spawnConvergingMote(start, raisedGatherPos, col);
                            }
                            for (int i = 0; i < 4; i++) {
                                double ang = state.phaseTick * 0.38D + (Math.PI * 2.0D * i) / 4.0D + RNG.nextDouble() * 0.4D;
                                double r = 0.8D + RNG.nextDouble() * (isUlt ? 2.1D : 1.4D);
                                Vec3 pPos = player.position().add(Math.cos(ang) * r, 0.30D + RNG.nextDouble() * 2.2D, Math.sin(ang) * r);
                                Vec3 pVel = new Vec3(-Math.sin(ang) * 0.09D, 0.04D + RNG.nextDouble() * 0.05D, Math.cos(ang) * 0.09D);
                                int col = (i == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_WHITE
                                        : ((i == 1) ? WeaponIdentityHelper.COLOR_RED_ROSE_DARK : WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD);
                                SaoPolygonShardManager.spawnCrimsonRosePetal(pPos, pVel, col, 1.05F, 14, i != 1);
                            }
                        } else if ("fragrant_olive_enhance".equals(state.definition.id())
                                || "fragrant_olive_recollection".equals(state.definition.id())) {
                            Vec3 raisedGatherPos = player.position().add(0.0D, 2.55D, 0.0D);
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                raisedGatherPos = endpoints[0].lerp(endpoints[1], 0.55D);
                            }
                            boolean isUlt = "fragrant_olive_recollection".equals(state.definition.id());
                            int count = isUlt ? 10 : 7;
                            for (int i = 0; i < count; i++) {
                                double ang = (state.phaseTick * 0.45D) + (Math.PI * 2.0D * i) / count + (RNG.nextDouble() - 0.5D) * 0.35D;
                                double dist = (isUlt ? 2.4D : 1.6D) + RNG.nextDouble() * (isUlt ? 3.2D : 1.8D);
                                double yOff = (RNG.nextDouble() - 0.25D) * 2.4D;
                                Vec3 start = raisedGatherPos.add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                SaoPolygonShardManager.spawnFragrantOliveConvergingBlossom(start, raisedGatherPos, col);
                            }
                            for (int i = 0; i < 3; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double r = 0.7D + RNG.nextDouble() * (isUlt ? 2.4D : 1.6D);
                                Vec3 blossomPos = player.position().add(Math.cos(ang) * r, 0.35D + RNG.nextDouble() * 2.4D, Math.sin(ang) * r);
                                SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(blossomPos,
                                        (i == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD,
                                        1.10F, 12);
                            }
                        } else if ("time_piercing_enhance".equals(state.definition.id())
                                || "time_piercing_recollection".equals(state.definition.id())) {
                            boolean isUlt = "time_piercing_recollection".equals(state.definition.id());
                            Vec3 raisedGatherPos = isUlt
                                    ? player.position().add(0.0D, 2.55D, 0.0D)
                                    : bladeApprox;
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                raisedGatherPos = endpoints[0].lerp(endpoints[1], isUlt ? 0.55D : 0.35D);
                            }
                            int count = isUlt ? 10 : 7;
                            for (int i = 0; i < count; i++) {
                                double ang = -(state.phaseTick * 0.52D) + (Math.PI * 2.0D * i) / count + (RNG.nextDouble() - 0.5D) * 0.35D;
                                double dist = (isUlt ? 2.6D : 1.5D) + RNG.nextDouble() * (isUlt ? 3.4D : 1.8D);
                                double yOff = (RNG.nextDouble() - 0.25D) * 2.2D;
                                Vec3 start = raisedGatherPos.add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_TIME_PIERCING_CORE
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_TIME_PIERCING_CYAN : WeaponIdentityHelper.COLOR_TIME_PIERCING_TEAL);
                                SaoPolygonShardManager.spawnConvergingMote(start, raisedGatherPos, col);
                            }
                            if (!isUlt) {
                                spawnEmptySlashLodestoneParticles(mc.level, player, state, state.getRealtimeElapsedSeconds(0.0F));
                            }
                        } else if ("night_sky_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                            if (right.lengthSqr() < 1.0E-4D) right = new Vec3(1.0D, 0.0D, 0.0D);
                            else right = right.normalize();
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            Vec3 anchorHilt;
                            Vec3 bladeAxis;
                            double bladeLen = 1.25D;
                            if (endpoints != null && endpoints.length >= 2 && endpoints[1].subtract(endpoints[0]).lengthSqr() > 0.04D) {
                                anchorHilt = endpoints[0];
                                Vec3 bv = endpoints[1].subtract(endpoints[0]);
                                bladeLen = Mth.clamp(bv.length(), 0.90D, 1.75D);
                                bladeAxis = bv.normalize();
                            } else {
                                anchorHilt = player.position().add(0.0D, 1.24D, 0.0D)
                                        .add(fwd.scale(0.58D)).add(right.scale(0.24D));
                                bladeAxis = new Vec3(0.0D, 0.96D, 0.0D).add(fwd.scale(0.24D)).subtract(right.scale(0.14D)).normalize();
                            }
                            Vec3 midBlade = anchorHilt.add(bladeAxis.scale(bladeLen * 0.52D));
                            if (elapsedSec < 0.42F) {
                                // Stage 1 (0.00-0.42s): Crisp SAO Sacred Arts silver-white & cool-lavender calibration motes
                                for (int i = 0; i < 4; i++) {
                                    double ang = (state.phaseTick * 0.52D) + (Math.PI * 2.0D * i) / 4.0D;
                                    double r = 0.68D + RNG.nextDouble() * 0.72D;
                                    Vec3 start = midBlade.add(Math.cos(ang) * r, (RNG.nextDouble() - 0.5D) * 0.78D, Math.sin(ang) * r);
                                    int col = (i % 3 == 0) ? 0xF4F2FF : ((i % 3 == 1) ? 0xD8C6FF : 0xB892FF);
                                    SaoPolygonShardManager.spawnConvergingMote(start, midBlade, col);
                                }
                            } else {
                                // Stage 2 (0.42-0.70s): Fine obsidian-violet Gigas Cedar sparks + Wave 1 dark light-suction Lodestone wisps
                                double growFrac = Mth.clamp((elapsedSec - 0.42F) / 0.28F, 0.0F, 1.0F);
                                for (int i = 0; i < 3; i++) {
                                    double dist = growFrac * (0.14D + RNG.nextDouble() * (bladeLen * 0.88D));
                                    Vec3 p = anchorHilt.add(bladeAxis.scale(dist)).add(
                                            (RNG.nextDouble() - 0.5D) * 0.14D,
                                            (RNG.nextDouble() - 0.5D) * 0.14D,
                                            (RNG.nextDouble() - 0.5D) * 0.14D);
                                    int col = (i == 0) ? 0x220A33 : ((i == 1) ? 0xB026FF : 0xF066FF);
                                    SaoPolygonShardManager.spawnStarDustMote(p, col, 0.58F, 8);
                                }
                                if (state.phaseTick % 2 == 0) {
                                    SaoLodestoneFx.spawnPreMotionGather(
                                            mc.level,
                                            midBlade,
                                            0x090414,
                                            0xB026FF,
                                            8);
                                }
                            }
                        } else if ("calibur_wrath".equals(state.definition.id())) {
                            // SAO II: ALO Calibur Arc PRE_MOTION — gather Royal Gold, Pure White & subtle Turquoise jewel motes into Excalibur
                            Vec3 raisedGatherPos = player.position().add(0.0D, 2.55D, 0.0D);
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                raisedGatherPos = endpoints[0].lerp(endpoints[1], 0.62D);
                            }
                            for (int i = 0; i < 8; i++) {
                                double ang = (state.phaseTick * 0.52D) + (Math.PI * 2.0D * i) / 8.0D + (RNG.nextDouble() - 0.5D) * 0.22D;
                                double dist = 1.6D + RNG.nextDouble() * 2.8D;
                                double yOff = (RNG.nextDouble() - 0.30D) * 2.2D;
                                Vec3 start = raisedGatherPos.add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                int col = (i < 3) ? 0xFFFDF0
                                        : ((i < 7) ? 0xFFD700 : 0x26F5E0);
                                SaoPolygonShardManager.spawnConvergingMote(start, raisedGatherPos, col);
                            }
                            for (int i = 0; i < 3; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double r = 0.70D + RNG.nextDouble() * 1.85D;
                                Vec3 ringPos = player.position().add(Math.cos(ang) * r, 0.18D + RNG.nextDouble() * 0.90D, Math.sin(ang) * r);
                                int col = (i == 0) ? 0xFFFDF0 : ((i == 1) ? 0xFFD700 : 0xFFE87C);
                                SaoPolygonShardManager.spawnStarDustMote(ringPos, col, 1.02F, 10);
                            }
                            if (state.phaseTick == 8) {
                                ScreenshakeHandler.addScreenshake(
                                        ScreenshakeBuilder.create()
                                                .setDuration(6)
                                                .setStrength(0.24F, 0.0F)
                                                .setEasing(Easing.EXPO_OUT)
                                                .placedAt(player.position(), 22.0F)
                                                .build()
                                );
                            }
                        } else if ("ar_overdrive".equals(state.definition.id())) {
                            // SAO: Ordinal Scale PRE_MOTION — Augma AR data grid motes converging into blade & ground HUD ring
                            Vec3 bladeGatherPos = player.position().add(0.0D, 1.15D, 0.0D);
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                bladeGatherPos = endpoints[0].lerp(endpoints[1], 0.58D);
                            }
                            double minMoteY = player.getY() + 0.16D;
                            for (int i = 0; i < 8; i++) {
                                double ang = (state.phaseTick * 0.65D) + (Math.PI * 2.0D * i) / 8.0D;
                                double dist = 1.4D + RNG.nextDouble() * 2.4D;
                                double yOff = (RNG.nextDouble() - 0.4D) * 1.9D;
                                Vec3 start = bladeGatherPos.add(Math.cos(ang) * dist, yOff, Math.sin(ang) * dist);
                                if (start.y < minMoteY) {
                                    start = new Vec3(start.x, minMoteY, start.z);
                                }
                                int col = (i % 3 == 0) ? 0x00FFFF : ((i % 3 == 1) ? 0xFF8C00 : 0xE0FFFF);
                                SaoPolygonShardManager.spawnConvergingMote(start, bladeGatherPos, col);
                            }
                            for (int i = 0; i < 4; i++) {
                                double ang = (state.phaseTick * 0.45D) + (Math.PI * 0.5D * i);
                                double r = 1.35D + (state.phaseTick / 7.0D) * 0.95D;
                                Vec3 hudPos = player.position().add(Math.cos(ang) * r, 0.14D + (i % 2) * 0.45D, Math.sin(ang) * r);
                                int col = (i % 2 == 0) ? 0x00FFFF : 0xFF8C00;
                                SaoPolygonShardManager.spawnStarDustMote(hudPos, col, 0.85F, 8);
                            }
                        } else if ("object_eraser_authority".equals(state.definition.id())) {
                            // Phase 1 Cardinal Console Invocation & Target-ID Scan data motes
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                            if (right.lengthSqr() < 1.0E-4D) right = new Vec3(1.0D, 0.0D, 0.0D);
                            else right = right.normalize();
                            Vec3 consolePos = player.position().add(0.0D, 1.54D, 0.0D)
                                    .add(fwd.scale(1.18D)).subtract(right.scale(0.96D));
                            for (int i = 0; i < 6; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double dist = 1.1D + RNG.nextDouble() * 1.9D;
                                Vec3 start = consolePos.add(Math.cos(ang) * dist, (RNG.nextDouble() - 0.35D) * 1.5D, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? 0xFFF0F5
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE);
                                SaoPolygonShardManager.spawnConvergingMote(start, consolePos, col);
                            }
                            if (state.phaseTick % 2 == 0) {
                                SaoPolygonShardManager.spawnStarDustMote(
                                        player.position().add((RNG.nextDouble() - 0.5D) * 2.8D, 0.18D, (RNG.nextDouble() - 0.5D) * 2.8D),
                                        RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE,
                                        1.05F, 11);
                            }
                        } else if ("cyclone".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            spawnCycloneLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("blazing_spin".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            spawnBlazingSpinLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if (WeaponFamilySkillFeedback.isHandled(state.definition.id())) {
                            WeaponFamilySkillFeedback.tickFeedback(mc, player, state, state.getRealtimeElapsedSeconds(0.0F));
                        } else if (isAnyVorpalStrikeId(state.definition.id())
                                || "slant".equals(state.definition.id())
                                || "vertical_arc".equals(state.definition.id())
                                || "horizontal_arc".equals(state.definition.id())
                                || "snake_bite".equals(state.definition.id())
                                || "sharp_nail".equals(state.definition.id())
                                || "deadly_sins".equals(state.definition.id())
                                || "howling_octave".equals(state.definition.id())
                                || "meteor_break".equals(state.definition.id())
                                || "nova_ascension".equals(state.definition.id())
                                || "heaven_piercing_enhance".equals(state.definition.id())
                                || "twin_winged_blades".equals(state.definition.id())
                                || "starburst_stream".equals(state.definition.id())
                                || "the_eclipse".equals(state.definition.id())
                                || "double_circular".equals(state.definition.id())
                                || "mothers_rosario".equals(state.definition.id())
                                || "ethereal_shift".equals(state.definition.id())) {
                            // PRE_MOTION: keep back/air clean with zero converging streaks
                        } else {
                            for (int i = 0; i < 4; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double dist = 1.1D + RNG.nextDouble() * 1.1D;
                                Vec3 start = bladeApprox.add(
                                        Math.cos(ang) * dist,
                                        (RNG.nextDouble() - 0.35D) * 1.4D,
                                        Math.sin(ang) * dist
                                );
                                SaoPolygonShardManager.spawnConvergingMote(start, bladeApprox, state.colorRgb);
                            }
                        }
                    }
                    case ACTIVE_MOTION -> {
                        spawnWave2ActiveLodestone(mc.level, player, state);
                        spawnWave3ActiveLodestone(mc.level, player, state);
                        spawnWave4ActiveLodestone(mc.level, player, state);
                        spawnWave5ActiveLodestone(mc.level, player, state);
                        spawnWave6ActiveLodestone(mc.level, player, state);
                        int baseTick = Math.max(0, state.phaseTick - 1);
                        String activeId = state.definition.id();
                        if ("time_piercing_recollection".equals(activeId) && state.phaseTick <= 26) {
                            Vec3 chargePos = player.position().add(0.0D, 2.35D, 0.0D);
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            if (endpoints != null && endpoints.length >= 2) {
                                chargePos = endpoints[0].lerp(endpoints[1], 0.55D);
                            }
                            for (int i = 0; i < 8; i++) {
                                double ang = -(state.phaseTick * 0.65D) + (Math.PI * 2.0D * i) / 8.0D;
                                double dist = 2.2D + RNG.nextDouble() * 3.0D;
                                Vec3 start = chargePos.add(Math.cos(ang) * dist, (RNG.nextDouble() - 0.3D) * 2.0D, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_TIME_PIERCING_CORE
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_TIME_PIERCING_CYAN : WeaponIdentityHelper.COLOR_TIME_PIERCING_TEAL);
                                SaoPolygonShardManager.spawnConvergingMote(start, chargePos, col);
                            }
                        }
                        boolean recordRibbon = shouldRecordLegacySlashRibbon(activeId);
                        if (recordRibbon) {
                            MultiLayeredSlashRibbonRenderer.recordNormalWeaponTick(player, ItemStack.EMPTY, ItemStack.EMPTY, false, false);
                            MultiLayeredSlashRibbonRenderer.recordActiveFrame(
                                    player, state.definition, state.colorRgb, state.direction, baseTick, state.phaseDuration, 0.33F);
                            MultiLayeredSlashRibbonRenderer.recordActiveFrame(
                                    player, state.definition, state.colorRgb, state.direction, baseTick, state.phaseDuration, 0.66F);
                            MultiLayeredSlashRibbonRenderer.recordActiveFrame(
                                    player, state.definition, state.colorRgb, state.direction, baseTick, state.phaseDuration, 1.0F);
                        } else if (shouldRecordLiveSkillBladeRibbon(activeId)) {
                            MultiLayeredSlashRibbonRenderer.recordLiveSkillBladeRibbon(
                                    player, state.definition, state.colorRgb, baseTick <= 0, baseTick, state.phaseDuration);
                        }
                        if ("incarnation_vorpal_strike".equals(activeId)) {
                            if (state.phaseTick <= 5) {
                                int col = (state.phaseTick % 2 == 0) ? 0xFFD700 : 0xFF1744;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 5, 1.25D, 0.50F, 440L);
                            }
                        } else if ("calibur_wrath".equals(activeId)) {
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (state.phaseTick <= 4) {
                                int col = (state.phaseTick % 2 == 0) ? 0xFFD700 : 0x26F5E0;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 3, 0.35D, 0.44F, 320L);
                                if (mc.level != null) {
                                    Vec3[] blade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                                    Vec3 tipPos = (blade != null && blade.length >= 2) ? blade[1] : computeApproxBladeWorldPos(player, state);
                                    Vec3 downTang = fwd.scale(0.65D).add(0.0D, -0.76D, 0.0D).normalize();
                                    SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, tipPos, downTang,
                                            0xFFFDF0, (state.phaseTick % 2 == 0) ? 0x26F5E0 : 0xFFD700, 5, 0.21F);
                                }
                            }
                            if (state.phaseTick == 3) {
                                // Aligned 1:1 to Hit Tick t=3 (calibrated 0.74F shake + AirDistortion/ChromaticPulse fire on EXCALIBUR_CRESCENT_WAVE)
                                Vec3 impactPos = player.position().add(fwd.scale(2.2D)).add(0.0D, 0.85D, 0.0D);
                                SaoPolygonShardManager.spawnImpactBurst(impactPos, 0xFFD700, 0.65F, 22);
                                SaoPolygonShardManager.spawnImpactBurst(impactPos, 0xFFFDF0, 0.50F, 14);
                                final int[] excaliburCols = {0xFFD700, 0xFFFDF0, 0xFFE87C, 0x26F5E0, 0xFFD700};
                                for (int col : excaliburCols) {
                                    Vec3 pt = impactPos.add((RNG.nextDouble() - 0.5D) * 2.2D, RNG.nextDouble() * 1.2D, (RNG.nextDouble() - 0.5D) * 2.2D);
                                    SaoPolygonShardManager.spawnRibbonShatter(pt, col, 1.25F);
                                }
                            }
                        } else if ("ar_overdrive".equals(activeId)) {
                            // SAO: Ordinal Scale — Augma Overdrive Buff activation sonic surge
                            // (calibrated 0.58F shake, AirDistortion, ChromaticPulse & 44 burst shards fire on ORDINAL_OVERDRIVE_BURST @ t=2)
                            if (state.phaseTick <= 4 && mc.level != null) {
                                Vec3[] blade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                                Vec3 tipPos = (blade != null && blade.length >= 2) ? blade[1] : computeApproxBladeWorldPos(player, state);
                                Vec3 upTang = new Vec3(0.0D, 0.92D, 0.0D).add(state.direction.scale(0.39D)).normalize();
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, tipPos, upTang,
                                        0xE0FFFF, (state.phaseTick % 2 == 0) ? 0xFF8C00 : 0x00FFFF, 5, 0.20F);
                            }
                            if (state.phaseTick == 2) {
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x00FFFF, 4, 0.0D, 0.50F, 360L);
                            } else if (state.phaseTick == 5) {
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFF8C00, 4, 0.0D, 0.44F, 300L);
                            }
                        } else if ("rage_spike".equals(activeId)) {
                            if (state.phaseTick <= 5) {
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x38BDF8, 3, 1.35D, 0.45F, 450L);
                            }
                        } else if ("sonic_leap".equals(activeId)) {
                            if (state.phaseTick <= 5) {
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0x00FF7F, 3, 1.15D, 0.44F, 380L);
                            }
                        } else if ("crimson_sonic_leap".equals(activeId)) {
                            if (state.phaseTick <= 6) {
                                int col = (state.phaseTick % 2 == 0) ? 0xFF2400 : 0xF43F5E;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 4, 1.10D, 0.46F, 400L);
                            }
                        } else if ("vorpal_strike".equals(activeId)) {
                            if (state.phaseTick <= 4) {
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, state.colorRgb, 3, 1.25D, 0.46F, 400L);
                            }
                        } else if ("crimson_vorpal_strike".equals(activeId)) {
                            if (state.phaseTick <= 5) {
                                int col = (state.phaseTick % 2 == 0) ? 0x9F1239 : 0xE11D48;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 4, 1.20D, 0.48F, 420L);
                            }
                        } else if ("object_eraser_authority".equals(activeId)) {
                            // High-speed Glitch-Step crimson/violet mirage silhouettes across the 10.5m pass-through flash
                            if (state.phaseTick <= 5) {
                                int glitchCol = (state.phaseTick % 2 == 0)
                                        ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE
                                        : WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, glitchCol, 5, 1.15D, 0.52F, 380L);
                            }
                        } else if ("twin_winged_blades".equals(activeId)) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            if (elapsedSec >= 0.72F && elapsedSec <= 2.28F) {
                                // Alternating Night Sky violet & Blue Rose cyan high-speed Incarnation Starburst afterimages
                                int col = (state.phaseTick % 2 == 0) ? 0x9B30FF : 0x40C4FF;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 4, 0.0D, 0.38F, 220L);
                            }
                            // Eugeo's full 20-joint animated Fluctlight spirit renders via EugeoSpiritRenderer [1.95s..3.45s]
                        } else if (shouldCaptureFallbackEveryTickAfterimage(activeId)) {
                            AfterimageRenderer.tryCaptureAfterimage(player, state.colorRgb);
                        }
                        if ("deadly_sins".equals(activeId)) {
                            state.activeAnchorPos = player.position();
                        }
                        if ("savage_fulcrum".equals(state.definition.id())) {
                            spawnSavageFulcrumDigitMotes(player, state,
                                    state.definition.preMotionTicks() + state.phaseTick);
                        }

                        var traj = state.definition.trajectory();
                        if (traj.spinYawPerTick() != 0.0F && !"horizontal_square".equals(state.definition.id())) {
                            float spinDelta = traj.spinYawPerTick();
                            float prevYaw = player.getYRot();
                            float newYaw = prevYaw + spinDelta;
                            player.yRotO = prevYaw;
                            player.yBodyRotO = prevYaw;
                            player.yHeadRotO = prevYaw;
                            player.setYRot(newYaw);
                            player.setYHeadRot(newYaw);
                            player.setYBodyRot(newYaw);
                            state.modelYaw = Mth.wrapDegrees(newYaw);
                            if (EpicFightWoMBridge.isEpicFightLoaded()) {
                                try {
                                    PlayerPatch<?> patch = player instanceof Player ? EpicFightCapabilities.getEntityPatch(player, PlayerPatch.class) : null;
                                    if (patch != null) {
                                        patch.setYRotO(prevYaw);
                                        if (patch instanceof AbstractClientPlayerPatch<?> acp) {
                                            acp.modelYRotO2 = prevYaw;
                                        }
                                        patch.setModelYRot(newYaw, false);
                                    }
                                } catch (Throwable ignored) {}
                            }
                        }

                        if ("starburst_stream".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureStarburstStreamMirages(player, state, elapsedSec);
                            spawnStarburstLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("the_eclipse".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureTheEclipseMirages(player, state, elapsedSec);
                            spawnTheEclipseLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("double_circular".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureDoubleCircularMirages(player, state, elapsedSec);
                            spawnDoubleCircularLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("deadly_sins".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureDeadlySinsMirages(player, state, elapsedSec);
                            spawnDeadlySinsLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("howling_octave".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureHowlingOctaveMirages(player, state, elapsedSec);
                            spawnHowlingOctaveLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("nova_ascension".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureNovaAscensionMirages(player, state, elapsedSec);
                            spawnNovaAscensionLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("mothers_rosario".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureMothersRosarioMirages(player, state, elapsedSec);
                            spawnMothersRosarioLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("ethereal_shift".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureEtherealShiftMirages(player, state, elapsedSec);
                            spawnEtherealShiftLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("time_piercing_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureEmptySlashMirage(player, state, elapsedSec);
                            spawnEmptySlashLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if (WeaponFamilySkillFeedback.isHandled(state.definition.id())) {
                            WeaponFamilySkillFeedback.tickFeedback(mc, player, state, state.getRealtimeElapsedSeconds(0.0F));
                        } else if ("blazing_spin".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            captureBlazingSpinMirages(player, state, elapsedSec);
                            spawnBlazingSpinLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("cyclone".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            spawnCycloneLodestoneParticles(mc.level, player, state, elapsedSec);
                        } else if ("night_sky_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                            if (right.lengthSqr() < 1.0E-4D) right = new Vec3(1.0D, 0.0D, 0.0D);
                            else right = right.normalize();
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            Vec3 burstCenter = (endpoints != null && endpoints.length >= 2
                                    && endpoints[1].subtract(endpoints[0]).lengthSqr() > 0.04D)
                                    ? endpoints[0].lerp(endpoints[1], 0.55D)
                                    : player.position().add(0.0D, 1.38D, 0.0D).add(fwd.scale(0.82D)).add(right.scale(0.18D));
                            for (int i = 0; i < 4; i++) {
                                double frac = 0.15D + RNG.nextDouble() * 0.90D;
                                Vec3 onBlade = (endpoints != null && endpoints.length >= 2)
                                        ? endpoints[0].lerp(endpoints[1], frac)
                                        : burstCenter;
                                Vec3 ptBlade = onBlade.add(
                                        (RNG.nextDouble() - 0.5D) * 0.42D,
                                        (RNG.nextDouble() - 0.5D) * 0.42D,
                                        (RNG.nextDouble() - 0.5D) * 0.42D);
                                int col = (i == 0) ? 0xFFF0FF
                                        : ((i == 1) ? 0xF055FF
                                        : ((i == 2) ? 0xB026FF : 0x220836));
                                SaoPolygonShardManager.spawnStarDustMote(ptBlade, col, 0.66F, 9);
                            }
                            if (state.phaseTick == 1) {
                                SaoLodestoneFx.spawnActivationStarFlare(mc.level, burstCenter, 0xFFD700, 0xB026FF);
                            }
                            // Stage 3a (0.70s+): Colossal Violet-Magenta Incarnation Flame eruption pulse + obsidian-violet Afterimage
                            if (elapsedSec >= 0.70F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xB026FF, 2, 0.15D, 0.46F, 300L);
                                if (player == mc.player) {
                                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(burstCenter, 0.58F, 240L);
                                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.46F, -0.24F, 0.34F, 180L);
                                }
                                SaoPolygonShardManager.spawnImpactBurst(burstCenter, 0xD946EF, 0.54F, 10);
                            }
                            // Stage 3b (0.94s+): +24-deg Flaming Cleave & 16m Void-Starlight Crescent Wave Release!
                            if (elapsedSec >= 0.94F && (state.vfxBeatMask & 2) == 0) {
                                state.vfxBeatMask |= 2;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xE879F9, 2, 0.20D, 0.48F, 340L);
                                Vec3 cleavePt = player.position().add(0.0D, 1.38D, 0.0D).add(fwd.scale(1.85D));
                                if (player == mc.player) {
                                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(cleavePt, 0.66F, 260L);
                                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.54F, -0.28F, 0.38F, 200L);
                                }
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, cleavePt, right.scale(-1.0D).add(0.0D, -0.40D, 0.0D).normalize(),
                                        0xFFF0FF, 0xB026FF, 8, 0.24F);
                                SaoPolygonShardManager.spawnImpactBurst(cleavePt, 0xB026FF, 0.58F, 12);
                            }
                        } else if ("night_sky_recollection".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (elapsedSec >= 1.12F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFD700, 2, 0.14D, 0.46F, 340L);
                                SaoLodestoneFx.spawnActivationStarFlare(mc.level, player.position().add(0.0D, 1.65D, 0.0D).add(fwd.scale(0.85D)), 0xFFF8DC, 0xB026FF);
                            }
                            if (elapsedSec >= 1.20F && (state.vfxBeatMask & 2) == 0) {
                                state.vfxBeatMask |= 2;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xB026FF, 2, 0.18D, 0.48F, 380L);
                            }
                        } else if ("blue_rose_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (elapsedSec >= 0.54F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE, 1, 0.12D, 0.44F, 320L);
                                Vec3 plungeAnchor = player.position().add(fwd.scale(0.85D)).add(0.0D, 0.38D, 0.0D);
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, plungeAnchor, new Vec3(0.0D, -1.0D, 0.0D),
                                        WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST, WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE, 8, 0.22F);
                            }
                        } else if ("blue_rose_recollection".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (elapsedSec >= 0.96F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE, 1, 0.14D, 0.48F, 380L);
                                Vec3 plungeAnchor = player.position().add(fwd.scale(0.65D)).add(0.0D, 0.42D, 0.0D);
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, plungeAnchor, new Vec3(0.0D, -1.0D, 0.0D),
                                        WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST, WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE, 10, 0.24F);
                            }
                        } else if ("red_rose_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (elapsedSec >= 0.52F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD, 1, 0.12D, 0.46F, 320L);
                                Vec3 plungeAnchor = player.position().add(fwd.scale(0.85D)).add(0.0D, 0.40D, 0.0D);
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, plungeAnchor, new Vec3(0.0D, -1.0D, 0.0D),
                                        WeaponIdentityHelper.COLOR_RED_ROSE_WHITE, WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD, 9, 0.24F);
                            }
                            if (elapsedSec >= 0.82F && (state.vfxBeatMask & 2) == 0) {
                                state.vfxBeatMask |= 2;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_RED_ROSE_DARK, 1, 0.14D, 0.44F, 340L);
                            }
                        } else if ("red_rose_recollection".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (elapsedSec >= 0.96F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD, 1, 0.14D, 0.50F, 390L);
                                Vec3 plungeAnchor = player.position().add(fwd.scale(0.65D)).add(0.0D, 0.44D, 0.0D);
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, plungeAnchor, new Vec3(0.0D, -1.0D, 0.0D),
                                        WeaponIdentityHelper.COLOR_RED_ROSE_WHITE, WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD, 10, 0.25F);
                            }
                        } else if ("spinning_shield".equals(state.definition.id())) {
                            // Handled exclusively by WeaponFamilySkillFeedback.tickSpinningShieldFeedback + tickSpinningShieldPostShatter
                        } else if ("serration_wave".equals(state.definition.id())) {
                            if (state.phaseTick >= 4 && state.phaseTick <= 8) {
                                double ang = state.phaseTick * 1.45D;
                                double r = 0.85D + (state.phaseTick - 3) * 0.72D;
                                Vec3 rim = player.position().add(Math.cos(ang) * r, 0.14D, Math.sin(ang) * r);
                                Vec3 tang = new Vec3(-Math.sin(ang), 0.12D, Math.cos(ang));
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, rim, tang, 0xFFFFFF, 0x38BDF8, 4, 0.18F);
                            }
                        } else if ("lightning_fall".equals(state.definition.id())) {
                            if (state.phaseTick == 9) {
                                Vec3 fwd = state.hasLockedYaw
                                        ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                        : state.direction;
                                Vec3 impactPt = player.position().add(fwd.scale(0.85D)).add(0.0D, 0.14D, 0.0D);
                                SaoLodestoneFx.spawnImpactBurst(mc.level, impactPt, 0x60A5FA, 0xA855F7, 18, 0.22F);
                                SaoLodestoneFx.spawnActivationStarFlare(mc.level, impactPt, 0xFFFFFF, 0xA855F7);
                                SaoLodestoneFx.triggerTieredScreenshake(impactPt, 2, 18.0F);
                            }
                        } else if ("fragrant_olive_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            if (elapsedSec >= 0.52F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                        WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD, 2, 0.22D, 0.48F, 360L);
                            }
                            if (elapsedSec >= 0.82F && (state.vfxBeatMask & 2) == 0) {
                                state.vfxBeatMask |= 2;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                        WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE, 1, 0.20D, 0.42F, 320L);
                            }
                            for (int i = 0; i < 5; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double dist = 0.7D + RNG.nextDouble() * 1.4D;
                                Vec3 p = player.position().add(Math.cos(ang) * dist, 0.5D + RNG.nextDouble() * 1.6D, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(p, col, 1.0F, 10);
                            }
                        } else if ("fragrant_olive_recollection".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            if (elapsedSec >= 0.96F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                        WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD, 2, 0.24D, 0.54F, 420L);
                            }
                            for (int i = 0; i < 5; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double dist = 0.7D + RNG.nextDouble() * 1.4D;
                                Vec3 p = player.position().add(Math.cos(ang) * dist, 0.5D + RNG.nextDouble() * 1.6D, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(p, col, 1.0F, 10);
                            }
                        } else if ("heaven_piercing_enhance".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                            Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                            fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                            Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D)).normalize();
                            double sign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                            Vec3 tipPt = player.position().add(fwd.scale(2.04D)).add(right.scale(sign * 0.21D)).add(0.0D, 1.30D, 0.0D);
                            if (elapsedSec >= 0.35F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                        WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_SUN, 2, 0.20D, 0.50F, 340L);
                                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(tipPt, 0.68F, 280L);
                                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                                        0.52F, -0.26F, 0.28F, 210L);
                            }
                            if (elapsedSec >= 0.75F && (state.vfxBeatMask & 2) == 0) {
                                state.vfxBeatMask |= 2;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player, 0xFFFACD, 1, 0.18D, 0.44F, 300L);
                            }
                            if (state.phaseTick % 2 == 1) {
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, tipPt, fwd, 0xFFFFFF,
                                        WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_SUN, 4, 0.18F);
                            }
                        } else if ("heaven_piercing_recollection".equals(state.definition.id())) {
                            float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                            if (elapsedSec >= 0.42F && (state.vfxBeatMask & 1) == 0) {
                                state.vfxBeatMask |= 1;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                        WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_GOLD, 2, 0.22D, 0.54F, 400L);
                            }
                            if (elapsedSec >= 1.44F && (state.vfxBeatMask & 2) == 0) {
                                state.vfxBeatMask |= 2;
                                AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                        WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_SUN, 2, 0.24D, 0.56F, 400L);
                            }
                            Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                            Vec3 raisedTip = (endpoints != null && endpoints.length >= 2)
                                    ? endpoints[0].lerp(endpoints[1], 0.72D)
                                    : player.position().add(0.0D, 2.55D, 0.0D);
                            for (int i = 0; i < 6; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double dist = 1.4D + RNG.nextDouble() * 2.8D;
                                Vec3 start = raisedTip.add(Math.cos(ang) * dist, (RNG.nextDouble() - 0.35D) * 2.1D, Math.sin(ang) * dist);
                                int col = (i % 3 == 0) ? 0xFFFBEB
                                        : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_SUN : WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_GOLD);
                                SaoPolygonShardManager.spawnConvergingMote(start, raisedTip, col);
                            }
                            for (int i = 0; i < 3; i++) {
                                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                                double r = 0.65D + RNG.nextDouble() * 1.15D;
                                Vec3 auraPos = player.position().add(Math.cos(ang) * r, 0.35D + RNG.nextDouble() * 1.9D, Math.sin(ang) * r);
                                SaoPolygonShardManager.spawnStarDustMote(auraPos,
                                        (i == 0) ? 0xFFFBEB : WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_GOLD, 1.10F, 12);
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, auraPos,
                                        new Vec3(0.0D, 1.0D, 0.0D), 0xFFFBEB, WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_GOLD, 1, 0.10F);
                            }
                        } else if ("object_eraser_authority".equals(state.definition.id())) {
                            Vec3 fwd = state.hasLockedYaw
                                    ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                    : state.direction;
                            if (state.phaseTick <= 5) {
                                // Glitch-Step crimson/violet reality-tear sparks shedding behind the dash
                                for (int i = 0; i < 6; i++) {
                                    int col = (i == 0) ? 0xFFF0F5
                                            : (RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE);
                                    Vec3 sp = bladeApprox.add((RNG.nextDouble() - 0.5D) * 1.3D, (RNG.nextDouble() - 0.35D) * 1.0D, (RNG.nextDouble() - 0.5D) * 1.3D);
                                    if (sp.y < player.getY() + 0.16D) sp = new Vec3(sp.x, player.getY() + 0.16D, sp.z);
                                    SaoPolygonShardManager.spawnRibbonShatter(sp, col, 1.22F);
                                }
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, bladeApprox, fwd,
                                        0xFFF0F5, WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED, 3, 0.18F);
                            } else if (state.phaseTick == 11) {
                                // [EXECUTE: DELETE_OBJECT] left-hand console snap shock burst + tangential sparks
                                Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                if (right.lengthSqr() < 1.0E-4D) right = new Vec3(1.0D, 0.0D, 0.0D);
                                else right = right.normalize();
                                Vec3 snapPos = player.position().add(0.0D, 1.54D, 0.0D)
                                        .add(fwd.scale(1.18D)).subtract(right.scale(0.96D));
                                for (int i = 0; i < 10; i++) {
                                    int col = (i % 3 == 0) ? 0xFFF0F5
                                            : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE);
                                    SaoPolygonShardManager.spawnRibbonShatter(snapPos, col, 1.30F);
                                }
                                SaoLodestoneFx.spawnTangentialSlashSparks(mc.level, snapPos, new Vec3(0.0D, -1.0D, 0.0D),
                                        0xFFF0F5, WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE, 6, 0.22F);
                                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(snapPos, 0.72F, 260L);
                                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                                        0.58F, -0.30F, 0.30F, 190L);
                            } else {
                                // Icy Administrator dead-stop stillness: sparse floating data fragments
                                for (int i = 0; i < 2; i++) {
                                    SaoPolygonShardManager.spawnStarDustMote(
                                            bladeApprox.add((RNG.nextDouble() - 0.5D) * 0.9D, (RNG.nextDouble() - 0.35D) * 0.8D, (RNG.nextDouble() - 0.5D) * 0.9D),
                                            RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE,
                                            1.05F, 10);
                                }
                            }
                        }
                    }
                    case POST_MOTION -> {
                        if (state.phaseTick < state.phaseDuration) {
                            // Wave 0 (W0.4): Visual Skill Connect window cue (first 8 ticks) on next-hand hilt + cooling blade flecks
                            if (state.phaseTick == 1 || state.phaseTick == 5) {
                                com.saofulldive.common.capability.SAOPlayerStats playerStats =
                                        player.getData(com.saofulldive.common.capability.SAOPlayerCapability.PLAYER_STATS);
                                boolean canConnect = SwordSkillRegistry.canPerformSkillConnect(
                                        player.getMainHandItem(), player.getOffhandItem(),
                                        playerStats, player instanceof Player p && p.getAbilities().instabuild);
                                if (isSkillConnectCueWindow(state, canConnect)) {
                                    Vec3[] offBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.OFF_HAND, 1.0F);
                                    Vec3 hiltCuePos;
                                    if (offBlade != null) {
                                        hiltCuePos = offBlade[0];
                                    } else {
                                        Vec3 fwdDir = state.hasLockedYaw
                                                ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                                : (state.direction.lengthSqr() > 1.0E-4D ? state.direction.normalize() : player.getLookAngle().normalize());
                                        Vec3 rightDir = fwdDir.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                        rightDir = rightDir.lengthSqr() > 1.0E-4D ? rightDir.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                        hiltCuePos = player.position().add(0.0D, 1.12D, 0.0D)
                                                .add(fwdDir.scale(0.32D)).subtract(rightDir.scale(0.42D));
                                    }
                                    SaoLodestoneFx.spawnSkillConnectHandFlash(mc.level, hiltCuePos, 0x00E5FF, 0xFDE047);
                                }
                            }
                            if (state.phaseTick % 2 == 1) {
                                Vec3[] coolBlade = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
                                if (coolBlade != null) {
                                    SaoLodestoneFx.spawnPostMotionCoolingFleck(mc.level, coolBlade[0], coolBlade[1], 0xFFFFFF, state.colorRgb, 2);
                                }
                            }
                            if ("night_sky_recollection".equals(state.definition.id())) {
                                Vec3 fwd = state.hasLockedYaw
                                        ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                        : state.direction;
                                for (int i = 0; i < 3; i++) {
                                    double d = 1.5D + RNG.nextDouble() * 26.5D;
                                    Vec3 motePos = player.position().add(0.0D, 0.25D + RNG.nextDouble() * 2.6D, 0.0D)
                                            .add(fwd.scale(d))
                                            .add((RNG.nextDouble() - 0.5D) * 1.6D, 0.0D, (RNG.nextDouble() - 0.5D) * 1.6D);
                                    SaoPolygonShardManager.spawnEvaporationMote(motePos,
                                            (i % 3 == 0) ? 0xB026FF
                                                    : ((i % 2 == 0) ? 0xFFFFFF : WeaponIdentityHelper.COLOR_NIGHT_SKY_GOLD));
                                    if (i == 0) {
                                        SaoPolygonShardManager.spawnStarDustMote(
                                                motePos, WeaponIdentityHelper.COLOR_NIGHT_SKY_GOLD, 0.90F, 10);
                                    }
                                }
                                SaoPolygonShardManager.spawnEvaporationMote(bladeApprox, WeaponIdentityHelper.COLOR_NIGHT_SKY_GOLD);
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 2.12F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    for (int i = 0; i < 6; i++) {
                                        double dist = 1.6D + i * 2.2D;
                                        Vec3 shatterPt = player.position().add(fwd.scale(dist)).add(0.0D, 1.15D + (i % 2) * 0.55D, 0.0D);
                                        int col = (i % 3 == 0) ? 0xFFD700 : ((i % 3 == 1) ? 0xB026FF : 0xFFFFFF);
                                        SaoPolygonShardManager.spawnImpactBurst(shatterPt, col, 0.54F, 4);
                                    }
                                }
                            } else if ("night_sky_enhance".equals(state.definition.id())) {
                                // Dissolve Stage 3b +24-deg Incarnation Cleave Crescent into 20 SAO obsidian-violet-starlight polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 1.38F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    if (player.getMainArm() == HumanoidArm.LEFT) rightAxis = rightAxis.scale(-1.0D);
                                    double tilt = Math.toRadians(24.0D);
                                    Vec3 slashAxis = rightAxis.scale(-Math.cos(tilt)).add(0.0D, -Math.sin(tilt), 0.0D).normalize();
                                    Vec3 pivot = player.position().add(0.0D, 1.44D, 0.0D).add(fwd.scale(0.32D));
                                    final double[] angs = {-66.0D, -34.0D, 0.0D, 34.0D, 66.0D};
                                    for (int i = 0; i < angs.length; i++) {
                                        double rad = Math.toRadians(angs[i]);
                                        Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.84D)).add(slashAxis.scale(Math.sin(rad) * 2.84D));
                                        int col = (i == 2) ? 0x38BDF8 : ((i % 2 == 0) ? 0xB026FF : 0xE879F9);
                                        SaoPolygonShardManager.spawnImpactBurst(arcPt, col, 0.50F, 4);
                                    }
                                }
                            } else if ("savage_fulcrum".equals(state.definition.id())) {
                                float totalTick = state.definition.preMotionTicks()
                                        + state.definition.activeMotionTicks() + state.phaseTick;
                                if (state.phaseTick <= 6) {
                                    spawnSavageFulcrumDigitMotes(player, state, totalTick);
                                } else if (state.phaseTick == 7) {
                                    spawnSavageFulcrumDigitShatter(player, state);
                                }
                            } else if ("blue_rose_enhance".equals(state.definition.id())
                                    || "blue_rose_recollection".equals(state.definition.id())) {
                                int moteColor = ("blue_rose_recollection".equals(state.definition.id()) && state.phaseTick >= 32 && state.phaseTick <= 48)
                                        ? WeaponIdentityHelper.COLOR_BLUE_ROSE_CRIMSON
                                        : (RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST : WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE);
                                SaoPolygonShardManager.spawnStarDustMote(bladeApprox, moteColor, 1.0F, 10);
                                if ("blue_rose_enhance".equals(state.definition.id())) {
                                    float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                    if (elapsedSec >= 1.22F && (state.vfxBeatMask & 4) == 0) {
                                        state.vfxBeatMask |= 4;
                                        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                        Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                        fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                        Vec3 sealCenter = player.position().add(fwd.scale(0.85D)).add(0.0D, 0.34D, 0.0D);
                                        for (int i = 0; i < 6; i++) {
                                            double ang = (Math.PI * 2.0D * i) / 6.0D;
                                            Vec3 pt = sealCenter.add(Math.cos(ang) * 1.80D, 0.0D, Math.sin(ang) * 1.80D);
                                            int shardCol = (i % 2 == 0) ? WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE : WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST;
                                            SaoPolygonShardManager.spawnImpactBurst(pt, shardCol, 0.46F, 3);
                                        }
                                    }
                                } else {
                                    float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                    if (elapsedSec >= 2.75F && (state.vfxBeatMask & 2) == 0) {
                                        state.vfxBeatMask |= 2;
                                        AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_BLUE_ROSE_CRIMSON, 1, 0.12D, 0.44F, 360L);
                                    }
                                    if (elapsedSec >= 3.54F && (state.vfxBeatMask & 8) == 0) {
                                        state.vfxBeatMask |= 8;
                                        AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST, 1, 0.14D, 0.48F, 380L);
                                        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                        Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                        fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                        Vec3 gardenCenter = player.position().add(fwd.scale(0.65D)).add(0.0D, 0.42D, 0.0D);
                                        for (int i = 0; i < 8; i++) {
                                            double ang = (Math.PI * 2.0D * i) / 8.0D;
                                            Vec3 pt = gardenCenter.add(Math.cos(ang) * 2.60D, 0.0D, Math.sin(ang) * 2.60D);
                                            int shardCol = (i % 4 == 0) ? WeaponIdentityHelper.COLOR_BLUE_ROSE_CRIMSON
                                                    : ((i % 2 == 0) ? WeaponIdentityHelper.COLOR_BLUE_ROSE_ICE : WeaponIdentityHelper.COLOR_BLUE_ROSE_FROST);
                                            SaoPolygonShardManager.spawnImpactBurst(pt, shardCol, 0.54F, 3);
                                        }
                                    }
                                }
                            } else if ("red_rose_enhance".equals(state.definition.id())
                                    || "red_rose_recollection".equals(state.definition.id())) {
                                int moteColor = (RNG.nextInt(4) == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_WHITE
                                        : ((RNG.nextInt(3) == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_ICE_SHARD : WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD);
                                SaoPolygonShardManager.spawnStarDustMote(bladeApprox, moteColor, 1.0F, 10);
                                if ("red_rose_enhance".equals(state.definition.id())) {
                                    float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                    if (elapsedSec >= 1.42F && (state.vfxBeatMask & 4) == 0) {
                                        state.vfxBeatMask |= 4;
                                        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                        Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                        fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                        for (int i = 0; i < 6; i++) {
                                            double dist = 1.6D + i * 1.05D;
                                            Vec3 pt = player.position().add(fwd.scale(dist)).add(0.0D, 0.42D, 0.0D);
                                            int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_ICE_SHARD
                                                    : ((i % 2 == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD : WeaponIdentityHelper.COLOR_RED_ROSE_WHITE);
                                            SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.48F, 3);
                                        }
                                    }
                                } else {
                                    float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                    if (elapsedSec >= 2.75F && (state.vfxBeatMask & 2) == 0) {
                                        state.vfxBeatMask |= 2;
                                        AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_RED_ROSE_DARK, 1, 0.12D, 0.46F, 370L);
                                    }
                                    if (elapsedSec >= 3.54F && (state.vfxBeatMask & 8) == 0) {
                                        state.vfxBeatMask |= 8;
                                        AfterimageRenderer.tryCaptureSpacedAfterimage(player, WeaponIdentityHelper.COLOR_RED_ROSE_WHITE, 1, 0.14D, 0.50F, 390L);
                                        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                        Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                        fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                        Vec3 gardenCenter = player.position().add(fwd.scale(0.65D)).add(0.0D, 0.44D, 0.0D);
                                        for (int i = 0; i < 8; i++) {
                                            double ang = (Math.PI * 2.0D * i) / 8.0D;
                                            Vec3 pt = gardenCenter.add(Math.cos(ang) * 2.70D, 0.0D, Math.sin(ang) * 2.70D);
                                            int col = (i % 4 == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_ICE_SHARD
                                                    : ((i % 2 == 0) ? WeaponIdentityHelper.COLOR_RED_ROSE_BLOOD : WeaponIdentityHelper.COLOR_RED_ROSE_WHITE);
                                            SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.56F, 3);
                                        }
                                    }
                                }
                            } else if ("fragrant_olive_enhance".equals(state.definition.id())) {
                                int moteColor = (RNG.nextInt(3) == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                        : (RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(bladeApprox, moteColor, 1.0F, 10);
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 1.22F && (state.vfxBeatMask & 8) == 0) {
                                    state.vfxBeatMask |= 8;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D)).normalize();
                                    for (int i = 0; i < 6; i++) {
                                        double dist = 1.6D + i * 1.15D;
                                        double sway = Math.sin(i * 1.15D) * 0.85D;
                                        Vec3 pt = player.position().add(0.0D, 1.05D + (i % 2) * 0.22D, 0.0D)
                                                .add(fwd.scale(dist)).add(right.scale(sway));
                                        int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                                : ((i % 2 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.52F, 3);
                                    }
                                }
                            } else if ("fragrant_olive_recollection".equals(state.definition.id())) {
                                int moteColor = (RNG.nextInt(3) == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                        : (RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(bladeApprox, moteColor, 1.05F, 11);
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 2.20F && (state.vfxBeatMask & 2) == 0) {
                                    state.vfxBeatMask |= 2;
                                    AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                            WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER, 1, 0.22D, 0.44F, 360L);
                                }
                                if (elapsedSec >= 3.38F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    AfterimageRenderer.tryCaptureSpacedAfterimage(player,
                                            WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE, 2, 0.26D, 0.56F, 420L);
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    for (int i = 0; i < 8; i++) {
                                        double ang = (Math.PI * 2.0D * i) / 8.0D;
                                        Vec3 pt = player.position().add(Math.cos(ang) * 4.8D, 0.90D + (i % 3) * 0.35D, Math.sin(ang) * 4.8D);
                                        int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE
                                                : ((i % 2 == 0) ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_AMBER);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.62F, 3);
                                    }
                                    SaoPolygonShardManager.spawnFragrantOliveDriftingBlossom(
                                            player.position().add(0.0D, 1.35D, 0.0D).add(fwd.scale(3.2D)),
                                            WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_CORE, 1.25F, 18);
                                }
                            } else if ("slant".equals(state.definition.id())) {
                                // Dissolve Slant's 42-deg light-blue (#5CE1FF) diagonal crescent into 12 SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.45F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double tilt = Math.toRadians(42.0D);
                                    Vec3 slashAxis = rightAxis.scale(-Math.cos(tilt)).add(0.0D, -Math.sin(tilt), 0.0D).normalize();
                                    Vec3 pivot = player.position().add(0.0D, 1.24D, 0.0D).add(fwd.scale(0.30D));
                                    final double[] angs = {-62.0D, -31.0D, 0.0D, 31.0D, 62.0D};
                                    for (int i = 0; i < angs.length; i++) {
                                        double rad = Math.toRadians(angs[i]);
                                        Vec3 arcPt = pivot.add(fwd.scale(Math.cos(rad) * 2.40D)).add(slashAxis.scale(Math.sin(rad) * 2.40D));
                                        SaoPolygonShardManager.spawnImpactBurst(arcPt, (i % 2 == 0) ? 0x5CE1FF : 0xE0F9FF, 0.48F, i == 2 ? 4 : 2);
                                    }
                                }
                            } else if ("vertical_arc".equals(state.definition.id())) {
                                // Dissolve both arms of Vertical Arc's glowing azure-cyan V into 16 SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.94F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    Vec3 vBottom = player.position().add(fwd.scale(2.15D)).add(0.0D, 0.26D, 0.0D);
                                    SaoPolygonShardManager.spawnImpactBurst(vBottom, 0xE0F9FF, 0.52F, 4);
                                    for (int arm = 0; arm < 2; arm++) {
                                        double armSide = (arm == 0 ? 1.0D : -1.0D) * sideSign;
                                        for (int k = 1; k <= 3; k++) {
                                            double frac = k / 3.0D;
                                            Vec3 pt = vBottom
                                                    .add(rightAxis.scale(armSide * 0.78D * frac))
                                                    .add(0.0D, 2.12D * frac, 0.0D)
                                                    .add(fwd.scale(0.26D * Math.sin(Math.PI * frac)));
                                            SaoPolygonShardManager.spawnImpactBurst(pt, (k % 2 == 0) ? 0xE0F9FF : 0x00D8FF, 0.46F, 2);
                                        }
                                    }
                                }
                            } else if ("horizontal_arc".equals(state.definition.id())) {
                                // Dissolve both horizontal crescent tiers (Y=1.28m & Y=0.96m) into 16 SAO cyan polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.94F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    final double[] tierY = {1.28D, 0.96D};
                                    final double[] tierR = {2.54D, 2.60D};
                                    final double[] angs = {-62.0D, -21.0D, 21.0D, 62.0D};
                                    for (int tier = 0; tier < 2; tier++) {
                                        Vec3 pivot = player.position().add(0.0D, tierY[tier], 0.0D).add(fwd.scale(0.32D));
                                        for (int i = 0; i < angs.length; i++) {
                                            double rad = Math.toRadians(angs[i]);
                                            Vec3 pt = pivot.add(fwd.scale(Math.cos(rad) * tierR[tier]))
                                                    .add(rightAxis.scale(Math.sin(rad) * tierR[tier]));
                                            SaoPolygonShardManager.spawnImpactBurst(pt, ((tier + i) % 2 == 0) ? 0x00E5FF : 0xE0F9FF, 0.46F, 2);
                                        }
                                    }
                                }
                            } else if ("rage_spike".equals(state.definition.id())) {
                                // Dissolve the 3.65m sky-blue piercing lance into 14 SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.78F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    Vec3 start = player.position().add(fwd.scale(0.85D)).add(rightAxis.scale(0.28D * sideSign)).add(0.0D, 1.15D, 0.0D);
                                    for (int i = 0; i < 7; i++) {
                                        double dist = 0.45D + i * 0.52D;
                                        Vec3 pt = start.add(fwd.scale(dist));
                                        SaoPolygonShardManager.spawnImpactBurst(pt, (i % 2 == 0) ? 0x38BDF8 : 0xE0F2FE, 0.48F, 2);
                                    }
                                }
                            } else if ("sonic_leap".equals(state.definition.id())) {
                                // Dissolve the overhead vertical emerald cleave crescent (116 deg -> -26 deg, R=2.50m) into 16 SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.76F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 up = new Vec3(0.0D, 1.0D, 0.0D);
                                    Vec3 rightAxis = fwd.cross(up);
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    double tilt = Math.toRadians(84.0D);
                                    Vec3 slashAxis = rightAxis.scale(Math.cos(tilt) * sideSign).add(up.scale(Math.sin(tilt))).normalize();
                                    Vec3 pivot = player.position().add(0.0D, 1.44D, 0.0D).add(fwd.scale(0.30D));
                                    final double[] angs = {104.0D, 84.0D, 64.0D, 44.0D, 24.0D, 4.0D, -12.0D, -24.0D};
                                    for (int i = 0; i < angs.length; i++) {
                                        double rad = Math.toRadians(angs[i]);
                                        Vec3 radial = fwd.scale(Math.cos(rad)).add(slashAxis.scale(Math.sin(rad)));
                                        Vec3 pt = pivot.add(radial.scale(2.50D));
                                        SaoPolygonShardManager.spawnImpactBurst(pt, (i % 2 == 0) ? 0x00FF7F : 0xE0FFF0, 0.50F, 2);
                                    }
                                }
                            } else if ("crimson_sonic_leap".equals(state.definition.id())) {
                                // Dissolve the 78 deg crimson-gold Incarnation cleave crescent (122 -> -26 deg, R=2.72m) into 20 SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.90F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 up = new Vec3(0.0D, 1.0D, 0.0D);
                                    Vec3 rightAxis = fwd.cross(up);
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    double tilt = Math.toRadians(78.0D);
                                    Vec3 slashAxis = rightAxis.scale(Math.cos(tilt) * sideSign).add(up.scale(Math.sin(tilt))).normalize();
                                    Vec3 pivot = player.position().add(0.0D, 1.48D, 0.0D).add(fwd.scale(0.34D));
                                    final double[] angs = {112.0D, 96.0D, 80.0D, 64.0D, 48.0D, 32.0D, 16.0D, 0.0D, -14.0D, -24.0D};
                                    for (int i = 0; i < angs.length; i++) {
                                        double rad = Math.toRadians(angs[i]);
                                        Vec3 radial = fwd.scale(Math.cos(rad)).add(slashAxis.scale(Math.sin(rad)));
                                        Vec3 pt = pivot.add(radial.scale(2.72D));
                                        int col = (i % 3 == 0) ? 0xFEF08A : ((i % 2 == 0) ? 0xFF2400 : 0xF43F5E);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.54F, 2);
                                    }
                                }
                            } else if ("snake_bite".equals(state.definition.id())) {
                                // Dissolve both crossed violet viper fangs (Y=0.94m & Y=1.08m) into 16 SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.56F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 up = new Vec3(0.0D, 1.0D, 0.0D);
                                    Vec3 rightAxis = fwd.cross(up);
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    double tilt = Math.toRadians(10.0D);
                                    final double[] fangY = {0.94D, 1.08D};
                                    final double[] fangR = {2.40D, 2.46D};
                                    final double[] angs = {-58.0D, -20.0D, 20.0D, 58.0D};
                                    for (int f = 0; f < 2; f++) {
                                        double dirSign = (f == 0 ? 1.0D : -1.0D) * sideSign;
                                        Vec3 slashAxis = rightAxis.scale(Math.cos(tilt) * dirSign)
                                                .add(up.scale(Math.sin(tilt) * (f == 0 ? 1.0D : -1.0D))).normalize();
                                        Vec3 pivot = player.position().add(0.0D, fangY[f], 0.0D).add(fwd.scale(0.32D + f * 0.03D));
                                        for (int i = 0; i < angs.length; i++) {
                                            double rad = Math.toRadians(angs[i]);
                                            Vec3 pt = pivot.add(fwd.scale(Math.cos(rad) * fangR[f]))
                                                    .add(slashAxis.scale(Math.sin(rad) * fangR[f]));
                                            SaoPolygonShardManager.spawnImpactBurst(pt, ((f + i) % 2 == 0) ? 0xA855F7 : 0xE9D5FF, 0.46F, 2);
                                        }
                                    }
                                }
                            } else if ("sharp_nail".equals(state.definition.id())) {
                                // Dissolve all 3 parallel crimson-orange claw scars into 18 flaming SAO polygon shards
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 0.74F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 up = new Vec3(0.0D, 1.0D, 0.0D);
                                    Vec3 rightAxis = fwd.cross(up);
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double sideSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    double tilt42 = Math.toRadians(42.0D);
                                    Vec3 axisDown = rightAxis.scale(-Math.cos(tilt42) * sideSign).add(up.scale(-Math.sin(tilt42))).normalize();
                                    Vec3 planeNormal = fwd.cross(axisDown).normalize();
                                    Vec3 basePivot = player.position().add(0.0D, 1.18D, 0.0D).add(fwd.scale(0.32D));
                                    final double[] offsets = {-0.36D, 0.00D, 0.36D};
                                    final double[] angs = {-48.0D, 0.0D, 48.0D};
                                    for (int k = 0; k < 3; k++) {
                                        Vec3 pivot = basePivot.add(planeNormal.scale(offsets[k]));
                                        for (int i = 0; i < angs.length; i++) {
                                            double rad = Math.toRadians(angs[i]);
                                            Vec3 pt = pivot.add(fwd.scale(Math.cos(rad) * 2.40D))
                                                    .add(axisDown.scale(Math.sin(rad) * 2.40D));
                                            int col = ((k + i) % 3 == 0) ? 0xFFF0F0 : ((k + i) % 2 == 0 ? 0xFF1E00 : 0xFF6A00);
                                            SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.48F, 2);
                                        }
                                    }
                                }
                            } else if ("vorpal_strike".equals(state.definition.id())) {
                                // Dissolve Vorpal Strike's 5.5m crimson lance into 20 SAO polygon shards as Zanshin fades
                                if (state.phaseTick == 9) {
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw).normalize();
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double handSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    Vec3 origin = player.position().add(0.0D, 1.02D, 0.0D)
                                            .add(rightAxis.scale(0.06D * handSign));
                                    for (int i = 0; i < 10; i++) {
                                        double dist = 0.85D + i * 0.48D;
                                        Vec3 pt = origin.add(fwd.scale(dist));
                                        int col = (i % 3 == 0) ? 0xFFFFFF : (i % 2 == 0 ? 0xFF0033 : 0xFFE4E6);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.45F, 2);
                                    }
                                }
                            } else if ("crimson_vorpal_strike".equals(state.definition.id())) {
                                // Dissolve Crimson Vorpal Strike's 9.0m blood-rose lance into 28 SAO polygon shards as Zanshin fades
                                if (state.phaseTick == 9) {
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw).normalize();
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double handSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    Vec3 origin = player.position().add(0.0D, 1.08D, 0.0D)
                                            .add(rightAxis.scale(0.08D * handSign));
                                    for (int i = 0; i < 14; i++) {
                                        double dist = 0.90D + i * 0.60D;
                                        Vec3 pt = origin.add(fwd.scale(dist));
                                        int col = (i % 3 == 0) ? 0xFEF08A : (i % 2 == 0 ? 0xE11D48 : 0x9F1239);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.48F, 2);
                                    }
                                }
                            } else if ("incarnation_vorpal_strike".equals(state.definition.id())) {
                                // Dissolve Incarnation Vorpal Strike's 13.5m sovereign crimson-gold lance into 36 SAO polygon shards as Zanshin fades
                                if (state.phaseTick == 9) {
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw).normalize();
                                    Vec3 rightAxis = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    rightAxis = rightAxis.lengthSqr() > 1.0E-5D ? rightAxis.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double handSign = player.getMainArm() == HumanoidArm.LEFT ? -1.0D : 1.0D;
                                    Vec3 origin = player.position().add(0.0D, 1.10D, 0.0D)
                                            .add(rightAxis.scale(0.04D * handSign));
                                    for (int i = 0; i < 18; i++) {
                                        double dist = 1.00D + i * 0.70D;
                                        Vec3 pt = origin.add(fwd.scale(dist));
                                        int col = (i % 3 == 0) ? 0xFFD700 : (i % 2 == 0 ? 0xFF1744 : 0xFFFBEB);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.52F, 2);
                                    }
                                }
                            } else if ("heaven_piercing_enhance".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 1.16F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                                    Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
                                    fwd = fwd.lengthSqr() > 1.0E-5D ? new Vec3(fwd.x, 0.0D, fwd.z).normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                                    Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D)).normalize();
                                    Vec3 tipPt = player.position().add(fwd.scale(2.04D)).add(right.scale(0.21D)).add(0.0D, 1.30D, 0.0D);
                                    for (int i = 0; i < 10; i++) {
                                        Vec3 pt = tipPt.add(fwd.scale(0.8D + i * 1.72D));
                                        int col = (i % 3 == 0) ? 0xFFFFFF : (i % 2 == 0 ? 0xFFFACD : 0xFFD700);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.46F, 2);
                                    }
                                }
                            } else if ("heaven_piercing_recollection".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 1.88F && (state.vfxBeatMask & 4) == 0) {
                                    state.vfxBeatMask |= 4;
                                    for (int i = 0; i < 10; i++) {
                                        double ang = (Math.PI * 2.0D * i) / 10.0D;
                                        Vec3 pt = player.position().add(Math.cos(ang) * 1.65D, 0.85D + (i % 3) * 0.45D, Math.sin(ang) * 1.65D);
                                        int col = (i % 3 == 0) ? 0xFFFBEB : (i % 2 == 0 ? WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_SUN : WeaponIdentityHelper.COLOR_HEAVEN_PIERCING_GOLD);
                                        SaoPolygonShardManager.spawnImpactBurst(pt, col, 0.48F, 2);
                                    }
                                }
                            } else if ("meteor_break".equals(state.definition.id())) {
                                // Clean finish once the geometric VFX fades
                            } else if ("starburst_stream".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                spawnStarburstLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("the_eclipse".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                spawnTheEclipseLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("double_circular".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                spawnDoubleCircularLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("deadly_sins".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureDeadlySinsMirages(player, state, elapsedSec);
                                spawnDeadlySinsLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("howling_octave".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureHowlingOctaveMirages(player, state, elapsedSec);
                                spawnHowlingOctaveLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("nova_ascension".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureNovaAscensionMirages(player, state, elapsedSec);
                                spawnNovaAscensionLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("mothers_rosario".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureMothersRosarioMirages(player, state, elapsedSec);
                                spawnMothersRosarioLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("ethereal_shift".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureEtherealShiftMirages(player, state, elapsedSec);
                                spawnEtherealShiftLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("cyclone".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                spawnCycloneLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("blazing_spin".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureBlazingSpinMirages(player, state, elapsedSec);
                                spawnBlazingSpinLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("time_piercing_enhance".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                captureEmptySlashMirage(player, state, elapsedSec);
                                spawnEmptySlashLodestoneParticles(mc.level, player, state, elapsedSec);
                            } else if ("twin_winged_blades".equals(state.definition.id())) {
                                float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
                                if (elapsedSec >= 2.38F && elapsedSec <= 2.58F) {
                                    // Twin Star King & Eugeo convergence piercing afterimages
                                    int col = (state.phaseTick % 2 == 0) ? 0xFFD700 : 0x40E0FF;
                                    AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 3, 0.0D, 0.44F, 260L);
                                }
                            } else if ("object_eraser_authority".equals(state.definition.id())) {
                                if (state.phaseTick == 3) {
                                    // Crisp POST console-decompile 18-shard crimson/violet/obsidian polygon burst
                                    Vec3 fwd = state.hasLockedYaw
                                            ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                            : state.direction;
                                    Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    Vec3 shatterPt = player.position().add(0.0D, 1.48D, 0.0D)
                                            .add(fwd.scale(1.18D)).subtract(right.scale(0.96D));
                                    for (int i = 0; i < 18; i++) {
                                        int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_DARK
                                                : ((i % 3 == 1) ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE);
                                        Vec3 off = new Vec3((RNG.nextDouble() - 0.5D) * 1.4D, (RNG.nextDouble() - 0.45D) * 0.95D, (RNG.nextDouble() - 0.5D) * 1.4D);
                                        SaoPolygonShardManager.spawnRibbonShatter(shatterPt.add(off), col, 1.15F);
                                    }
                                } else if (state.phaseTick % 2 == 0) {
                                    int col = (RNG.nextInt(3) == 0) ? 0xFFF0F5
                                            : (RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_OBJECT_ERASER_RED : WeaponIdentityHelper.COLOR_OBJECT_ERASER_PURPLE);
                                    SaoPolygonShardManager.spawnStarDustMote(bladeApprox, col, 1.0F, 10);
                                }
                            } else if ("calibur_wrath".equals(state.definition.id())) {
                                if (state.phaseTick == 4) {
                                    // Crisp 20-shard Royal Gold / Radiant White / ALO Turquoise cleave-corridor dissipation @ 1.30s
                                    Vec3 fwd = state.hasLockedYaw
                                            ? Vec3.directionFromRotation(0.0F, state.lockedYaw).normalize()
                                            : state.direction;
                                    Vec3 right = fwd.cross(new Vec3(0.0D, 1.0D, 0.0D));
                                    right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                                    double minShardY = player.getY() + 0.24D;
                                    for (int i = 0; i < 20; i++) {
                                        double dist = 1.4D + (i / 19.0D) * 6.8D;
                                        double lat = (RNG.nextDouble() - 0.5D) * 1.9D;
                                        double yOff = 0.28D + RNG.nextDouble() * 1.65D;
                                        Vec3 pt = player.position().add(fwd.scale(dist)).add(right.scale(lat)).add(0.0D, yOff, 0.0D);
                                        if (pt.y < minShardY) {
                                            pt = new Vec3(pt.x, minShardY, pt.z);
                                        }
                                        int col = (i % 4 == 0) ? 0x26F5E0 : ((i % 2 == 0) ? 0xFFD700 : 0xFFFDF0);
                                        SaoPolygonShardManager.spawnRibbonShatter(pt, col, 1.12F);
                                    }
                                } else if (state.phaseTick % 2 == 0) {
                                    int col = (RNG.nextInt(4) == 0) ? 0x26F5E0 : (RNG.nextBoolean() ? 0xFFD700 : 0xFFFDF0);
                                    SaoPolygonShardManager.spawnStarDustMote(bladeApprox, col, 1.02F, 10);
                                }
                            } else if ("ar_overdrive".equals(state.definition.id())) {
                                if (state.phaseTick == 2) {
                                    // Crisp 16-shard Cyan / Ordinal Orange / White AR HUD ring decompile @ 1.00s
                                    double minShardY = player.getY() + 0.24D;
                                    for (int i = 0; i < 16; i++) {
                                        double ang = (Math.PI * 2.0D * i) / 16.0D;
                                        double rad = 1.05D + (i % 3) * 0.52D;
                                        double yOff = 0.28D + (i % 4) * 0.38D;
                                        Vec3 pt = new Vec3(
                                                player.getX() + Math.cos(ang) * rad,
                                                Math.max(minShardY, player.getY() + yOff),
                                                player.getZ() + Math.sin(ang) * rad);
                                        int col = (i % 4 == 0) ? 0xE0FFFF : ((i % 2 == 0) ? 0x00FFFF : 0xFF8C00);
                                        SaoPolygonShardManager.spawnRibbonShatter(pt, col, 1.05F);
                                    }
                                } else if (state.phaseTick % 2 == 1) {
                                    int col = RNG.nextBoolean() ? 0x00FFFF : 0xFF8C00;
                                    SaoPolygonShardManager.spawnStarDustMote(bladeApprox, col, 0.92F, 9);
                                }
                            } else {
                                for (int i = 0; i < 2; i++) {
                                    SaoPolygonShardManager.spawnEvaporationMote(bladeApprox, state.colorRgb);
                                }
                            }
                        } else {
                            if (state.definition != null) {
                                RECENT_SKILL_END_MS.put(player.getUUID(), System.currentTimeMillis());
                                if ((isAnyVorpalStrikeId(state.definition.id())
                                        || usesDedicatedOneHandedVfx(state.definition.id()))
                                        && !isHeavyGroundSlamSkill(state.definition.id())) {
                                    RECENT_VORPAL_END_MS.put(player.getUUID(), System.currentTimeMillis());
                                }
                            }
                            if (state.hasLockedYaw || state.hasModelYaw
                                    || (state.definition != null && state.definition.trajectory().spinYawPerTick() != 0.0F)) {
                                releaseVorpalLockedFacing(player);
                            }
                            state.phase = SkillPhase.IDLE;
                            state.definition = null;
                            state.hasLockedYaw = false;
                            state.lockedYaw = 0.0F;
                            state.hasModelYaw = false;
                            state.modelYaw = 0.0F;
                            state.activeAnchorPos = null;
                            state.mirageHitMask = 0;
                            state.vfxBeatMask = 0;
                            state.skillConnectEmpowered = false;
                            state.hitStopThisTick = false;
                            MultiLayeredSlashRibbonRenderer.finishPlayerStroke(player.getUUID());
                        }
                    }
                    case IDLE -> {}
                }
                if (state.isActive() && state.definition != null
                        && "twin_winged_blades".equals(state.definition.id())) {
                    spawnTwinWingLodestoneParticles(mc.level, player, state);
                }
                continue;
            }

            // Idle / Normal Epic Fight combat passive VFX per weapon
            if (!(player instanceof AbstractClientPlayer acp)) continue;
            EpicFightWoMBridge.ensureEpicFightModeIfHoldingSaoWeapon(acp);
            ItemStack mainHand = acp.getMainHandItem();
            ItemStack offHand = acp.getOffhandItem();
            boolean drawn = !SwordSheatheManager.isSheathed(acp);

            if (drawn && WeaponIdentityHelper.isNightSkySword(mainHand) && WeaponGlowRenderer.isNightSkyEnhanced(acp)) {
                if (acp.tickCount % 3 == 0) {
                    Vec3 fallbackPos = acp.position().add(acp.getLookAngle().scale(0.65D)).add(0.0D, 1.05D, 0.0D);
                    double frac = 0.08D + RNG.nextDouble() * 0.28D;
                    Vec3 bladePos = computeWeaponBladePoint(acp, InteractionHand.MAIN_HAND, frac, fallbackPos);
                    int starCol = (acp.tickCount % 6 == 0) ? 0xF28BFF : 0xB026FF;
                    SaoPolygonShardManager.spawnStarDustMote(bladePos, starCol, 0.46F, 7);
                }
            }

            if ((WeaponIdentityHelper.isFragrantOliveSword(mainHand) || WeaponIdentityHelper.isFragrantOliveSword(offHand))
                    && WeaponGlowRenderer.isFragrantOliveEnhanced(acp)) {
                for (int i = 0; i < 3; i++) {
                    double swirlAng = (acp.tickCount * 0.35D) + i * (Math.PI * 2.0D / 3.0D);
                    double rad = 1.05D + 0.35D * Math.sin(acp.tickCount * 0.15D + i);
                    double y = 0.65D + ((acp.tickCount * 0.08D + i * 0.45D) % 1.35D);
                    Vec3 petalPos = acp.position().add(Math.cos(swirlAng) * rad, y, Math.sin(swirlAng) * rad);
                    Vec3 drift = new Vec3((RNG.nextDouble() - 0.5D) * 0.03D,
                            0.05D + RNG.nextDouble() * 0.06D, (RNG.nextDouble() - 0.5D) * 0.03D);
                    SaoPolygonShardManager.spawnFragrantOliveBlossom(petalPos, drift,
                            i == 0 ? WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_LIGHT : WeaponIdentityHelper.COLOR_FRAGRANT_OLIVE_GOLD,
                            0.95F, 10 + RNG.nextInt(8));
                }
            }

            if ((WeaponIdentityHelper.isOrdinalScale(mainHand) || WeaponIdentityHelper.isOrdinalScale(offHand))
                    && WeaponGlowRenderer.isArOverdriveActive(acp)) {
                if (acp.tickCount % 3 == 0) {
                    double swirlAng = (acp.tickCount * 0.42D);
                    double rad = 0.92D + 0.18D * Math.sin(acp.tickCount * 0.25D);
                    Vec3 motePos = acp.position().add(Math.cos(swirlAng) * rad, 0.35D + RNG.nextDouble() * 1.15D, Math.sin(swirlAng) * rad);
                    int arCol = (acp.tickCount % 6 == 0) ? WeaponIdentityHelper.COLOR_ORDINAL_CYAN : WeaponIdentityHelper.COLOR_ORDINAL_ORANGE;
                    SaoPolygonShardManager.spawnStarDustMote(motePos, arCol, 0.48F, 7);
                    if (drawn && WeaponIdentityHelper.isOrdinalScale(mainHand)) {
                        Vec3 bladePos = computeWeaponBladePoint(acp, InteractionHand.MAIN_HAND,
                                0.30D + RNG.nextDouble() * 0.55D,
                                acp.position().add(acp.getLookAngle().scale(0.65D)).add(0.0D, 1.05D, 0.0D));
                        SaoPolygonShardManager.spawnStarDustMote(bladePos,
                                (acp.tickCount % 6 == 0) ? 0xE0FFFF : WeaponIdentityHelper.COLOR_ORDINAL_CYAN, 0.44F, 6);
                    }
                }
                if (acp.isSprinting() || acp.getDeltaMovement().horizontalDistanceSqr() > 0.032D) {
                    int holoCol = ((acp.tickCount / 3) & 1) == 0
                            ? WeaponIdentityHelper.COLOR_ORDINAL_CYAN
                            : WeaponIdentityHelper.COLOR_ORDINAL_ORANGE;
                    AfterimageRenderer.tryCaptureSpacedAfterimage(acp, holoCol, 3, 0.95D, 0.34F, 240L);
                }
            }

            if (drawn && (WeaponIdentityHelper.isKagemitsuG4(mainHand) || WeaponIdentityHelper.isKagemitsuG4(offHand))) {
                if (acp.getDeltaMovement().horizontalDistanceSqr() > 0.008D) {
                    InteractionHand khand = WeaponIdentityHelper.isKagemitsuG4(mainHand) ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                    Vec3 handPos = computeWeaponBladePoint(acp, khand, 0.55D,
                            acp.position().add(acp.getLookAngle().scale(0.65D)).add(0.0D, 1.05D, 0.0D));
                    SaoPolygonShardManager.spawnEvaporationMote(handPos, WeaponIdentityHelper.COLOR_KAGEMITSU_PURPLE);
                }
            }

            if (drawn && WeaponIdentityHelper.isMateChopper(mainHand)) {
                int kills = SAOSwordItem.getSoulKills(mainHand);
                if (kills > 0 && (acp.tickCount % (kills >= 20 ? 1 : 2) == 0)) {
                    Vec3 bladePos = computeWeaponBladePoint(acp, InteractionHand.MAIN_HAND, 0.65D,
                            acp.position().add(acp.getLookAngle().scale(0.85D)).add(0.0D, 1.05D, 0.0D));
                    SaoPolygonShardManager.spawnEvaporationMote(
                            bladePos.add((RNG.nextDouble() - 0.5D) * 0.35D, (RNG.nextDouble() - 0.5D) * 0.35D, (RNG.nextDouble() - 0.5D) * 0.35D),
                            RNG.nextBoolean() ? WeaponIdentityHelper.COLOR_MATE_BLOOD : 0x2A0005);
                }
            }

            if (drawn && WeaponIdentityHelper.isPhantomScythe(mainHand) && acp.tickCount % 3 == 0) {
                Vec3 scythePos = computeWeaponBladePoint(acp, InteractionHand.MAIN_HAND, 0.85D,
                        acp.position().add(acp.getLookAngle().scale(0.75D)).add(0.0D, 1.25D, 0.0D));
                mc.level.addParticle(ParticleTypes.SOUL_FIRE_FLAME,
                        scythePos.x, scythePos.y, scythePos.z,
                        (RNG.nextDouble() - 0.5D) * 0.02D, 0.025D, (RNG.nextDouble() - 0.5D) * 0.02D);
            }

            // Detect Epic Fight normal attack state & track Tool_R / Tool_L blade ribbons continuously
            boolean efAttacking = false;
            if (EpicFightWoMBridge.isEpicFightLoaded()) {
                try {
                    PlayerPatch<?> patch = EpicFightCapabilities.getEntityPatch(acp, PlayerPatch.class);
                    if (patch != null && patch.isEpicFightMode() && patch.getEntityState().attacking()) {
                        efAttacking = true;
                    }
                } catch (Throwable ignored) {}
            }

            if (drawn && WeaponIdentityHelper.isKarakurenai(mainHand) && efAttacking) {
                Vec3 flamePos = computeWeaponBladePoint(acp, InteractionHand.MAIN_HAND, 0.70D,
                        acp.position().add(acp.getLookAngle().scale(1.05D)).add(0.0D, 1.15D, 0.0D));
                mc.level.addParticle(ParticleTypes.FLAME,
                        flamePos.x + (RNG.nextDouble() - 0.5D) * 0.35D,
                        flamePos.y + (RNG.nextDouble() - 0.5D) * 0.35D,
                        flamePos.z + (RNG.nextDouble() - 0.5D) * 0.35D,
                        (RNG.nextDouble() - 0.5D) * 0.04D, 0.04D, (RNG.nextDouble() - 0.5D) * 0.04D);
            }

            boolean prevEf = Boolean.TRUE.equals(LAST_EF_ATTACKING.put(acp.getUUID(), efAttacking));
            boolean efSwingStart = efAttacking && !prevEf;
            MultiLayeredSlashRibbonRenderer.recordNormalWeaponTick(acp, mainHand, offHand, efAttacking, efSwingStart);

            if (efSwingStart && !mainHand.isEmpty()) {
                NORMAL_SWING_COUNTER.merge(acp.getUUID(), 1, Integer::sum);
                if (WeaponIdentityHelper.isOrdinalScale(mainHand)) {
                    boolean overdrive = WeaponGlowRenderer.isArOverdriveActive(acp);
                    SaoSkillSpecialVfxRenderer.spawnLocalArRing(
                            acp.position().add(0.0D, 1.05D, 0.0D),
                            acp.getLookAngle(),
                            overdrive ? 1.32F : 0.95F
                    );
                    if (overdrive) {
                        int swingIdx = NORMAL_SWING_COUNTER.getOrDefault(acp.getUUID(), 0);
                        int swingCol = (swingIdx % 2 == 0)
                                ? WeaponIdentityHelper.COLOR_ORDINAL_CYAN
                                : WeaponIdentityHelper.COLOR_ORDINAL_ORANGE;
                        AfterimageRenderer.tryCaptureSpacedAfterimage(acp, swingCol, 4, 0.0D, 0.38F, 250L);
                    }
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null) return;
        for (LivingEntity player : skillCasters(mc.level)) {
            ClientSkillState state = STATES.get(player.getUUID());
            if (state != null && state.isActive() && !isActiveSpinning(state)) {
                enforceActiveSkillModelFacing(player, state, null, true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide()) return;
        ClientSkillState state = STATES.get(player.getUUID());
        if (state != null && state.isActive() && !isActiveSpinning(state)) {
            enforceActiveSkillModelFacing(player, state, null, true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityTickPreLowest(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Player player) || !player.level().isClientSide()) return;
        ClientSkillState state = STATES.get(player.getUUID());
        if (state != null && state.isActive() && !isActiveSpinning(state)) {
            enforceActiveSkillModelFacing(player, state, null, true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityTickPostLowest(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Player player) || !player.level().isClientSide()) return;
        ClientSkillState state = STATES.get(player.getUUID());
        if (state != null && state.isActive() && !isActiveSpinning(state)) {
            enforceActiveSkillModelFacing(player, state, null, true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ClientSkillState state = STATES.get(player.getUUID());
        if (state != null && state.isActive() && !isActiveSpinning(state)) {
            enforceActiveSkillModelFacing(player, state, null, true);
        }
    }

    private static final float[] STARBURST_CAMERA_BEATS = {
            0.14F, 0.25F, 0.38F, 0.49F, 0.64F, 0.78F, 0.94F, 1.14F, 1.30F, 1.44F, 1.58F, 1.74F
    };

    private static final float[] ECLIPSE_CAMERA_BEATS = {
            0.35F, 0.45F, 0.55F, 0.65F, 0.75F, 0.85F,
            0.95F, 1.05F, 1.15F, 1.25F, 1.35F, 1.45F, 1.55F, 1.65F,
            1.75F, 1.80F, 1.90F, 1.95F, 2.05F, 2.10F, 2.20F, 2.25F, 2.35F, 2.40F, 2.50F, 2.55F
    };

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.player == null) return;
        float impactAge = SaoSkillSpecialVfxRenderer.getGrandGorgeImpactAgeSeconds(
                mc.player.getId(), (float) event.getPartialTick());
        if (impactAge >= 0.0F) {
            float[] shake = WeaponFamilySkillFeedback.computeGrandGorgeImpactShake(impactAge);
            event.setPitch(event.getPitch() + shake[0]);
            event.setYaw(event.getYaw() + shake[1]);
            event.setRoll(event.getRoll() + shake[2]);
        }
        ClientSkillState state = STATES.get(mc.player.getUUID());
        if (state == null || !state.isActive() || state.definition == null) return;
        String id = state.definition.id();
        float elapsedSec = state.getRealtimeElapsedSeconds((float) event.getPartialTick());
        if ("twin_winged_blades".equals(id)) {
            float[] shake = computeTwinWingScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setRoll(event.getRoll() + shake[1]);
            }
        } else if ("starburst_stream".equals(id)) {
            float[] shake = computeStarburstScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("the_eclipse".equals(id)) {
            float[] shake = computeEclipseScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("double_circular".equals(id)) {
            float[] shake = computeDoubleCircularScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("deadly_sins".equals(id)) {
            float[] shake = computeDeadlySinsScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("howling_octave".equals(id)) {
            float[] shake = computeHowlingOctaveScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("nova_ascension".equals(id)) {
            float[] shake = computeNovaAscensionScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("mothers_rosario".equals(id)) {
            float[] shake = computeMothersRosarioScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("calibur_wrath".equals(id)) {
            float[] shake = computeCaliburWrathScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("ar_overdrive".equals(id)) {
            float[] shake = computeArOverdriveScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("ethereal_shift".equals(id)) {
            float[] shake = computeEtherealShiftScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("cyclone".equals(id)) {
            float[] shake = computeCycloneScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("blazing_spin".equals(id)) {
            float[] shake = computeBlazingSpinScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("time_piercing_enhance".equals(id)) {
            float[] shake = computeEmptySlashScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("time_piercing_recollection".equals(id)) {
            float[] shake = computeUragiriScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("heaven_piercing_enhance".equals(id)) {
            float[] shake = computeHeavenPiercingEnhanceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("heaven_piercing_recollection".equals(id)) {
            float[] shake = computeSunlightJudgmentScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("object_eraser_authority".equals(id)) {
            float[] shake = computeObjectEraserScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("night_sky_enhance".equals(id)) {
            float[] shake = computeNightSkyEnhanceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("night_sky_recollection".equals(id)) {
            float[] shake = computeNightSkyRecollectionScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("blue_rose_enhance".equals(id)) {
            float[] shake = computeBlueRoseEnhanceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("blue_rose_recollection".equals(id)) {
            float[] shake = computeBlueRoseRecollectionScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("red_rose_enhance".equals(id)) {
            float[] shake = computeRedRoseEnhanceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("red_rose_recollection".equals(id)) {
            float[] shake = computeRedRoseRecollectionScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("blood_rose_bloom".equals(id)) {
            float[] shake = computeBloodRoseBloomScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("golden_radiance".equals(id)) {
            float[] shake = computeGoldenRadianceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("immortal_hex_shield".equals(id)) {
            float[] shake = computeImmortalHexShieldScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("divine_cross".equals(id)) {
            float[] shake = computeDivineCrossScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("sacred_lance".equals(id)) {
            float[] shake = computeSacredLanceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("holy_cross".equals(id)) {
            float[] shake = computeHolyCrossScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("radiant_counter".equals(id)) {
            float[] shake = computeRadiantCounterScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("aegis_bash".equals(id)) {
            float[] shake = computeAegisBashScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("swift_lunge".equals(id)) {
            float[] shake = computeSwiftLungeScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("parallel_sting".equals(id)) {
            float[] shake = computeSpearParallelStingScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("lightning_pierce".equals(id)) {
            float[] shake = computeLightningPierceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("sonic_charge".equals(id)) {
            float[] shake = computeSonicChargeScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("spiral_pierce".equals(id)) {
            float[] shake = computeSpiralPierceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("dragon_thrust".equals(id)) {
            float[] shake = computeDragonThrustScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("thousand_hornets".equals(id)) {
            float[] shake = computeThousandHornetsScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("cursed_piercer".equals(id)) {
            float[] shake = computeCursedPiercerScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("fragrant_olive_enhance".equals(id)) {
            float[] shake = computeFragrantOliveEnhanceScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if ("fragrant_olive_recollection".equals(id)) {
            float[] shake = computeFragrantOliveRecollectionScreenshakeOffsets(elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        } else if (WeaponFamilySkillFeedback.isHandled(id)) {
            float[] shake = WeaponFamilySkillFeedback.computeScreenshakeOffsets(id, elapsedSec);
            if (shake[0] != 0.0F || shake[1] != 0.0F || shake[2] != 0.0F) {
                event.setPitch(event.getPitch() + shake[0]);
                event.setYaw(event.getYaw() + shake[1]);
                event.setRoll(event.getRoll() + shake[2]);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!SaoSkillSpecialVfxRenderer.isTimeStoppedActive()) return;
        float progress = SaoSkillSpecialVfxRenderer.getTimeStopNormalizedProgress();
        long elapsedMs = SaoSkillSpecialVfxRenderer.getTimeStopElapsedMs();
        float blend = elapsedMs >= 0L ? Mth.clamp(elapsedMs / 220.0F, 0.0F, 1.0F) * 0.80F : 0.80F;
        blend *= (1.0F - 0.12F * progress);
        event.setRed(Mth.lerp(blend, event.getRed(), 0.14F));
        event.setGreen(Mth.lerp(blend, event.getGreen(), 0.28F));
        event.setBlue(Mth.lerp(blend, event.getBlue(), 0.38F));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.player == null) return;
        if (com.saofulldive.client.cinematic.ClientCinematicManager.isActive()) return;
        ClientSkillState state = STATES.get(mc.player.getUUID());
        if (state == null || !state.isActive() || state.definition == null) return;
        float elapsedSec = state.getRealtimeElapsedSeconds((float) event.getPartialTick());
        float fovDelta = computeSkillFovOffset(state.definition.id(), elapsedSec);
        if (fovDelta != 0.0F) {
            event.setFOV(Math.max(30.0D, event.getFOV() + fovDelta));
        }
    }

    public static float computeSkillFovOffset(@Nullable String skillId, float elapsedSec) {
        if (WeaponFamilySkillFeedback.isHandled(skillId)) {
            return WeaponFamilySkillFeedback.computeFovOffset(skillId, elapsedSec);
        }
        if ("night_sky_enhance".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.90F) return 0.0F;
            if (elapsedSec <= 0.42F) {
                // Stage 1 (0.00s -> 0.42s): SAO Sacred Arts Rings focus draws FOV smoothly inward
                float u = Mth.clamp(elapsedSec / 0.42F, 0.0F, 1.0F);
                return -2.20F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.72F) {
                // Stage 2 (0.42s -> 0.72s): Gigas Cedar shadow tendrils tighten tension inward
                float u = Mth.clamp((elapsedSec - 0.42F) / 0.30F, 0.0F, 1.0F);
                return Mth.lerp(u * u, -2.20F, -3.45F);
            }
            // Stage 3 (0.72s -> 1.90s): Giant Violet-Magenta Incarnation Flame eruption & crescent sweep FOV punch
            float t = Mth.clamp((elapsedSec - 0.72F) / 1.18F, 0.0F, 1.0F);
            float eruptPulse = 5.40F * (float) Math.exp(-4.2D * t);
            float sweepKick = (elapsedSec >= 0.94F && elapsedSec <= 1.45F)
                    ? 2.10F * (float) Math.exp(-6.5D * Mth.clamp((elapsedSec - 0.94F) / 0.51F, 0.0F, 1.0F))
                    : 0.0F;
            return eruptPulse + sweepKick;
        }
        if ("night_sky_recollection".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 2.40F) return 0.0F;
            if (elapsedSec <= 0.75F) {
                // Phase 1a (0.00s -> 0.75s): Starry Sky invocation smoothly compresses FOV inward
                float u = Mth.clamp(elapsedSec / 0.75F, 0.0F, 1.0F);
                return -2.40F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.12F) {
                // Phase 1b (0.75s -> 1.12s): Gigas Cedar & star-convergence peak tightens inward
                float u = Mth.clamp((elapsedSec - 0.75F) / 0.37F, 0.0F, 1.0F);
                return Mth.lerp(u * u, -2.40F, -3.65F);
            }
            // Phase 2 Climax (1.12s -> 2.40s): 28m Starry Sky Celestial Beam & Gigas Cedar World-Tree release FOV explosion
            float t = Mth.clamp((elapsedSec - 1.12F) / 1.28F, 0.0F, 1.0F);
            return 6.20F * (float) Math.exp(-4.0D * t);
        }
        if ("blue_rose_enhance".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.60F) return 0.0F;
            if (elapsedSec < 0.56F) {
                // PRE Invocation & overhead plunge draw (0.00s -> 0.56s): frost air draws smoothly inward
                float u = Mth.clamp(elapsedSec / 0.56F, 0.0F, 1.0F);
                return -2.45F * (u * u * (3.0F - 2.0F * u));
            }
            // ACT Plunge Detonation & Zanshin Ice Seal Bloom (0.56s -> 1.60s): 10m crystal wave FOV burst
            float t = Mth.clamp((elapsedSec - 0.56F) / 1.04F, 0.0F, 1.0F);
            return 4.80F * (float) Math.exp(-4.4D * t);
        }
        if ("blue_rose_recollection".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 4.00F) return 0.0F;
            if (elapsedSec < 0.98F) {
                // PRE Skyward Invocation (0.00s -> 0.98s): frost light draws FOV inward
                float u = Mth.clamp(elapsedSec / 0.98F, 0.0F, 1.0F);
                return -3.40F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 2.70F) {
                // ACT Plunge & 14m Blue Rose Blooming Field (0.98s -> 2.70s): crystalline wave FOV burst
                float t = Mth.clamp((elapsedSec - 0.98F) / 1.72F, 0.0F, 1.0F);
                return 5.80F * (float) Math.exp(-3.6D * t);
            }
            if (elapsedSec < 3.52F) {
                // POST Climax Spires & Crimson Life-Drain peak (2.70s -> 3.52s): tightening tension before shatter
                float u = Mth.clamp((elapsedSec - 2.70F) / 0.82F, 0.0F, 1.0F);
                return -2.10F * (u * u * (3.0F - 2.0F * u));
            }
            // Final Ice Shatter Climax (3.52s -> 4.00s): 14m rose garden explosion FOV release
            float t = Mth.clamp((elapsedSec - 3.52F) / 0.48F, 0.0F, 1.0F);
            return 4.60F * (float) Math.exp(-4.8D * t);
        }
        if ("red_rose_enhance".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.70F) return 0.0F;
            if (elapsedSec < 0.52F) {
                // PRE Crimson Impale draw (0.00s -> 0.52s): inward FOV focus
                float u = Mth.clamp(elapsedSec / 0.52F, 0.0F, 1.0F);
                return -2.65F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.42F) {
                // ACT Plunge & 3-wave Crimson Crystal Spear cascade (0.52s -> 1.42s)
                float t = Mth.clamp((elapsedSec - 0.52F) / 0.90F, 0.0F, 1.0F);
                return 5.10F * (float) Math.exp(-3.8D * t);
            }
            // POST Crimson Spear Shatter release kick (1.42s -> 1.70s)
            float t = Mth.clamp((elapsedSec - 1.42F) / 0.28F, 0.0F, 1.0F);
            return 2.40F * (float) Math.exp(-4.8D * t);
        }
        if ("red_rose_recollection".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 4.00F) return 0.0F;
            if (elapsedSec < 0.98F) {
                // PRE Blood-Oath Skyward Invocation (0.00s -> 0.98s): inward sacrificial FOV draw
                float u = Mth.clamp(elapsedSec / 0.98F, 0.0F, 1.0F);
                return -3.65F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 2.70F) {
                // ACT Plunge & 14m Blood Rose Garden bloom (0.98s -> 2.70s): crimson surge FOV burst
                float t = Mth.clamp((elapsedSec - 0.98F) / 1.72F, 0.0F, 1.0F);
                return 6.10F * (float) Math.exp(-3.6D * t);
            }
            if (elapsedSec < 3.52F) {
                // POST Climax 5.2m Giant Crimson Crystal Spires tension pullback (2.70s -> 3.52s)
                float u = Mth.clamp((elapsedSec - 2.70F) / 0.82F, 0.0F, 1.0F);
                return -2.35F * (u * u * (3.0F - 2.0F * u));
            }
            // Final Blood Rose Garden Shatter (3.52s -> 4.00s): explosive petal-crystal release
            float t = Mth.clamp((elapsedSec - 3.52F) / 0.48F, 0.0F, 1.0F);
            return 4.90F * (float) Math.exp(-4.8D * t);
        }
        if ("fragrant_olive_enhance".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.60F) return 0.0F;
            if (elapsedSec < 0.50F) {
                // PRE Integrity Knight vertical salute (0.00s -> 0.50s): sunlit osmanthus blades draw focus inward
                float u = Mth.clamp(elapsedSec / 0.50F, 0.0F, 1.0F);
                return -2.40F * (u * u * (3.0F - 2.0F * u));
            }
            // ACT Forward command decree & 9.0m Golden Petal River release (0.50s -> 1.60s)
            float t = Mth.clamp((elapsedSec - 0.50F) / 1.10F, 0.0F, 1.0F);
            return 4.65F * (float) Math.exp(-4.2D * t);
        }
        if ("fragrant_olive_recollection".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 3.80F) return 0.0F;
            if (elapsedSec < 0.98F) {
                // PRE Skyward Sunlight Invocation (0.00s -> 0.98s): inward sacred focus
                float u = Mth.clamp(elapsedSec / 0.98F, 0.0F, 1.0F);
                return -3.45F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 2.65F) {
                // ACT/POST Torrent Launch & 16m Sunlight Olive Tempest surge (0.98s -> 2.65s)
                float t = Mth.clamp((elapsedSec - 0.98F) / 1.67F, 0.0F, 1.0F);
                return 5.85F * (float) Math.exp(-3.6D * t);
            }
            if (elapsedSec < 3.38F) {
                // Pre-Finale convergence tension pullback (2.65s -> 3.38s)
                float u = Mth.clamp((elapsedSec - 2.65F) / 0.73F, 0.0F, 1.0F);
                return -2.15F * (u * u * (3.0F - 2.0F * u));
            }
            // Grand Finale Detonation @ t=68 (3.38s -> 3.80s): golden osmanthus burst release
            float t = Mth.clamp((elapsedSec - 3.38F) / 0.42F, 0.0F, 1.0F);
            return 4.80F * (float) Math.exp(-4.8D * t);
        }
        if ("object_eraser_authority".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.68F) return 0.0F;
            if (elapsedSec <= 0.48F) {
                // Phase 1 (0.00s -> 0.48s): Cardinal Terminal invocation & Target-ID Lock compresses FOV inward
                float u = Mth.clamp(elapsedSec / 0.48F, 0.0F, 1.0F);
                return -3.20F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.82F) {
                // Phase 2a (0.48s -> 0.82s): Glitch-Step 10.5m pass-through flash explodes FOV outward
                float t = Mth.clamp((elapsedSec - 0.48F) / 0.34F, 0.0F, 1.0F);
                return 6.20F * (float) Math.exp(-4.4D * t);
            }
            if (elapsedSec < 1.04F) {
                // Phase 2b (0.82s -> 1.04s): Icy Administrator dead-stop stillness pulls FOV subtly inward before snap
                float u = Mth.clamp((elapsedSec - 0.82F) / 0.22F, 0.0F, 1.0F);
                return Mth.lerp(u * u, 0.08F, -1.25F);
            }
            // Phase 3 Climax (1.04s -> 1.68s): Tick 21 [EXECUTE: DELETE_OBJECT] snap explosive FOV pulse decaying smoothly
            float t = Mth.clamp((elapsedSec - 1.04F) / 0.64F, 0.0F, 1.0F);
            return 4.45F * (float) Math.exp(-4.8D * t);
        }
        if ("heaven_piercing_recollection".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 2.18F) return 0.0F;
            if (elapsedSec <= 0.40F) {
                // Phase 1 (0.00s -> 0.40s): Sacred levitation invocation draws FOV smoothly inward
                float u = Mth.clamp(elapsedSec / 0.40F, 0.0F, 1.0F);
                return -1.85F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.48F) {
                // Phase 2 (0.40s -> 1.48s): 7 Solar Pillars tighten into the Miniature Sun singularity, compressing FOV further
                float u = Mth.clamp((elapsedSec - 0.40F) / 1.08F, 0.0F, 1.0F);
                float baseComp = Mth.lerp(u * u, -1.85F, -3.15F);
                float pulse = 0.22F * Mth.sin((elapsedSec - 0.40F) * (Mth.PI * 10.0F));
                return baseComp + pulse;
            }
            // Phase 3 Climax (1.48s -> 2.18s): Tick 30 Thermonuclear Supernova explosive FOV snap decaying smoothly to 0
            float t = Mth.clamp((elapsedSec - 1.48F) / 0.70F, 0.0F, 1.0F);
            return 6.40F * (float) Math.exp(-4.2D * t);
        }
        if ("heaven_piercing_enhance".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.45F) return 0.0F;
            if (elapsedSec < 0.35F) {
                // PRE Sunlight Convergence Lens (0.00s -> 0.35s): sharp inward focus lock
                float u = Mth.clamp(elapsedSec / 0.35F, 0.0F, 1.0F);
                return -2.55F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.05F) {
                // ACT 18.0m Solar Laser sustained recoil (0.35s -> 1.05s): explosive burst settling into steady beam push
                float t = Mth.clamp((elapsedSec - 0.35F) / 0.70F, 0.0F, 1.0F);
                return 2.10F + 3.05F * (float) Math.exp(-6.5D * t);
            }
            // POST clean beam taper (1.05s -> 1.45s)
            float t = Mth.clamp((elapsedSec - 1.05F) / 0.40F, 0.0F, 1.0F);
            return 2.10F * (1.0F - t * t * (3.0F - 2.0F * t));
        }
        if ("time_piercing_recollection".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 3.20F) return 0.0F;
            if (elapsedSec < 0.32F) {
                // Phase 1 (0.00s -> 0.32s): Time-Stop Chrono-Dome shockwave bursts FOV outward then snaps into stillness
                float u = Mth.clamp(elapsedSec / 0.32F, 0.0F, 1.0F);
                return Mth.lerp(u * u, 4.20F * (float) Math.exp(-3.8D * u), -2.40F);
            }
            if (elapsedSec < 2.34F) {
                // Phase 2 (0.32s -> 2.34s): Deep frozen-time compression steadily tightening toward Tick 47 cleave
                float u = Mth.clamp((elapsedSec - 0.32F) / 2.02F, 0.0F, 1.0F);
                return Mth.lerp(u * u, -2.40F, -3.25F);
            }
            // Phase 3 Climax (2.34s -> 3.20s): Tick 47-48 Time-Resume & Giant Vertical Rift Sever explosive FOV snap
            float t = Mth.clamp((elapsedSec - 2.34F) / 0.86F, 0.0F, 1.0F);
            return 6.20F * (float) Math.exp(-4.0D * t);
        }
        if ("time_piercing_enhance".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.60F) return 0.0F;
            if (elapsedSec <= 0.40F) {
                // Phase 1 (0.00s -> 0.40s): Enhance Armament blade-chambering temporal compression pulls FOV inward
                float u = Mth.clamp(elapsedSec / 0.40F, 0.0F, 1.0F);
                return -1.85F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.75F) {
                // Phase 2 (0.40s -> 0.75s): Wide 160-deg broadsword cleave launches the crescent wave with crisp outward FOV snap
                float t = Mth.clamp((elapsedSec - 0.40F) / 0.35F, 0.0F, 1.0F);
                return 3.15F * (float) Math.exp(-4.2D * t);
            }
            if (elapsedSec < 1.24F) {
                // Suspended Karagiri cut plane stillness gently inhales right before the Tick 25 rupture
                float u = Mth.clamp((elapsedSec - 0.75F) / 0.49F, 0.0F, 1.0F);
                return Mth.lerp(u * u, 0.05F, -0.95F);
            }
            // Phase 3 Climax (1.24s -> 1.60s): Tick 25 Delayed Temporal Rupture shatters the glass plane with explosive FOV snap
            float t = Mth.clamp((elapsedSec - 1.24F) / 0.36F, 0.0F, 1.0F);
            return 4.65F * (float) Math.exp(-4.8D * t);
        }
        if ("nova_ascension".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.75F) return 0.0F;
            if (elapsedSec <= 0.08F) {
                // Cosmic starlight coil pulls FOV slightly inward
                float u = Mth.clamp(elapsedSec / 0.08F, 0.0F, 1.0F);
                return -1.5F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.92F) {
                // 6-slash cosmic blitz rushes FOV outward with rhythmic starlight cadence
                float ramp = Mth.clamp((elapsedSec - 0.08F) / 0.16F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -1.5F, 2.10F);
                float pulse = 0.50F * Mth.sin((elapsedSec - 0.08F) * 44.8F);
                return baseRush + pulse;
            }
            if (elapsedSec < 1.34F) {
                // 540-deg ascending spiral lift compresses slightly before apex detonation
                float u = Mth.clamp((elapsedSec - 0.92F) / 0.42F, 0.0F, 1.0F);
                return Mth.lerp(u, 2.10F, 1.20F);
            }
            // Hit 10 Supernova X-Cross Finale explosive FOV snap decaying smoothly to 0
            float t = Mth.clamp((elapsedSec - 1.34F) / 0.41F, 0.0F, 1.0F);
            return 5.6F * (float) Math.exp(-4.4D * t);
        }
        if ("mothers_rosario".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 2.15F) return 0.0F;
            if (elapsedSec <= 0.25F) {
                // PRE_MOTION (0.00s -> 0.25s): Yuuki OSS stance coil focuses FOV inward
                float u = Mth.clamp(elapsedSec / 0.25F, 0.0F, 1.0F);
                return -1.65F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.25F) {
                // 10-Hit X-Cross Constellation flurry (0.25s -> 1.25s): rhythmic outward rush across Arm 1 & Arm 2
                float ramp = Mth.clamp((elapsedSec - 0.25F) / 0.14F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -1.65F, 2.25F);
                float thrustCadence = 0.48F * Mth.sin((elapsedSec - 0.25F) * (Mth.PI * 20.0F));
                return baseRush + thrustCadence;
            }
            if (elapsedSec < 1.40F) {
                // Elastic pullback & starlight convergence (1.25s -> 1.40s): tight inhale before Hit 11 lance
                float u = Mth.clamp((elapsedSec - 1.25F) / 0.15F, 0.0F, 1.0F);
                float s = u * u * (3.0F - 2.0F * u);
                return Mth.lerp(s, 2.25F, -2.20F);
            }
            // Hit 11 7-Color Prismatic Helical Piercing Finale (1.40s -> 2.15s): explosive breakthrough FOV snap
            float t = Mth.clamp((elapsedSec - 1.40F) / 0.75F, 0.0F, 1.0F);
            return 6.20F * (float) Math.exp(-4.8D * t);
        }
        if ("calibur_wrath".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.80F) return 0.0F;
            if (elapsedSec <= 0.50F) {
                // Excalibur skyward 2H invocation charge inhale (0.00s -> 0.50s): draws FOV inward to -2.85 deg
                float u = Mth.clamp(elapsedSec / 0.50F, 0.0F, 1.0F);
                return -2.85F * (u * u * (3.0F - 2.0F * u));
            }
            // Colossal overhead Royal Gold cleave & 26m Crescent Wave release (0.50s -> 1.80s): explosive FOV surge
            float t = Mth.clamp((elapsedSec - 0.50F) / 1.30F, 0.0F, 1.0F);
            return 5.45F * (float) Math.exp(-4.5D * t);
        }
        if ("ar_overdrive".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.20F) return 0.0F;
            if (elapsedSec <= 0.40F) {
                // Augma AR visor telemetry scan focus zoom-in (0.00s -> 0.40s): draws FOV inward to -3.10 deg
                float u = Mth.clamp(elapsedSec / 0.40F, 0.0F, 1.0F);
                return -3.10F * (u * u * (3.0F - 2.0F * u));
            }
            // Overdrive sonic pulse release snap (0.40s -> 1.20s): crisp digital surge decaying to 0
            float t = Mth.clamp((elapsedSec - 0.40F) / 0.80F, 0.0F, 1.0F);
            return 4.85F * (float) Math.exp(-4.8D * t);
        }
        if ("ethereal_shift".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.55F) return 0.0F;
            if (elapsedSec <= 0.30F) {
                // Spectral phase-dissolve coil (0.00s -> 0.30s): draws FOV inward to -1.85 deg
                float u = Mth.clamp(elapsedSec / 0.30F, 0.0F, 1.0F);
                return -1.85F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.62F) {
                // Stroke 1 Top-Right -> Bottom-Left phase-through surge (+3.6 deg peaking at 0.35s, decaying cleanly)
                float snap = Mth.clamp((elapsedSec - 0.30F) / 0.05F, 0.0F, 1.0F);
                float decayT = Mth.clamp((elapsedSec - 0.35F) / 0.27F, 0.0F, 1.0F);
                return Mth.lerp(snap, -1.85F, 3.60F * (float) Math.exp(-2.6D * decayT));
            }
            // Stroke 2 Bottom-Left -> Top-Right Cross-Rift solidification snap (+4.8 deg exponential decay to 0)
            float t = Mth.clamp((elapsedSec - 0.62F) / 0.93F, 0.0F, 1.0F);
            return 4.80F * (float) Math.exp(-4.4D * t);
        }
        if ("cyclone".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.75F) return 0.0F;
            if (elapsedSec <= 0.30F) {
                // Canon right-waist coil draws FOV inward to -1.60 deg
                float u = Mth.clamp(elapsedSec / 0.30F, 0.0F, 1.0F);
                return -1.60F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.05F) {
                // 3-Revolution 1080-deg emerald gale centrifugal rush ramping up to +2.80 deg
                float ramp = Mth.clamp((elapsedSec - 0.30F) / 0.25F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -1.60F, 2.40F);
                float spinPulse = 0.40F * Mth.sin((elapsedSec - 0.30F) * 25.0F);
                return baseRush + spinPulse;
            }
            // Hit 3 Gale Finisher radial shockwave snap (+4.40 deg decaying smoothly to 0)
            float t = Mth.clamp((elapsedSec - 1.05F) / 0.70F, 0.0F, 1.0F);
            return 4.40F * (float) Math.exp(-4.6D * t);
        }
        if ("blazing_spin".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.95F) return 0.0F;
            if (elapsedSec <= 0.30F) {
                // Overhead spring crouch coil draws FOV inward to -2.00 deg
                float u = Mth.clamp(elapsedSec / 0.30F, 0.0F, 1.0F);
                return -2.00F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.60F) {
                // Revolution 1 vertical ascent into Slam 1
                float u = Mth.clamp((elapsedSec - 0.30F) / 0.30F, 0.0F, 1.0F);
                return Mth.lerp(u, -2.00F, 1.80F);
            }
            if (elapsedSec < 0.95F) {
                // Slam 1 surge (+3.00 deg) easing through Revolution 2 climb
                float u = Mth.clamp((elapsedSec - 0.60F) / 0.35F, 0.0F, 1.0F);
                return 3.00F * (float) Math.exp(-3.4D * u) + 0.90F * u;
            }
            if (elapsedSec < 1.30F) {
                // Slam 2 surge (+3.60 deg) into Revolution 3 apex
                float u = Mth.clamp((elapsedSec - 0.95F) / 0.35F, 0.0F, 1.0F);
                return 3.60F * (float) Math.exp(-3.6D * u) + 1.10F * u;
            }
            // Slam 3 Inferno Nova Finisher explosive FOV snap (+5.20 deg exponential decay to 0)
            float t = Mth.clamp((elapsedSec - 1.30F) / 0.65F, 0.0F, 1.0F);
            return 5.20F * (float) Math.exp(-4.5D * t);
        }
        if ("howling_octave".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.54F) return 0.0F;
            if (elapsedSec <= 0.08F) {
                // Brief harmonic coil pulls FOV slightly inward
                float u = Mth.clamp(elapsedSec / 0.08F, 0.0F, 1.0F);
                return -1.4F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.55F) {
                // 5 rapid sonic thrusts surge FOV with staccato octave pulses
                float ramp = Mth.clamp((elapsedSec - 0.08F) / 0.14F, 0.0F, 1.0F);
                float baseThrust = Mth.lerp(ramp, -1.4F, 1.85F);
                float staccato = 0.55F * Mth.sin((elapsedSec - 0.08F) * 56.0F);
                return baseThrust + staccato;
            }
            if (elapsedSec < 0.98F) {
                // 2 rising ascending cleaves ease toward apex anticipation
                float u = Mth.clamp((elapsedSec - 0.55F) / 0.43F, 0.0F, 1.0F);
                return Mth.lerp(u, 1.85F, 0.75F);
            }
            // Hit 8 Overhead Slam & Golden Pillar Eruption explosive FOV snap decaying to 0
            float t = Mth.clamp((elapsedSec - 0.98F) / 0.56F, 0.0F, 1.0F);
            return 5.2F * (float) Math.exp(-4.6D * t);
        }
        if ("deadly_sins".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.52F) return 0.0F;
            if (elapsedSec <= 0.10F) {
                // Pre-motion crimson ignition coil pulls FOV inward
                float u = Mth.clamp(elapsedSec / 0.10F, 0.0F, 1.0F);
                return -1.5F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.00F) {
                // 6 rapid crimson slashes surge FOV with rhythmic pulse
                float ramp = Mth.clamp((elapsedSec - 0.10F) / 0.16F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -1.5F, 2.2F);
                float beatPulse = 0.45F * Mth.sin((elapsedSec - 0.10F) * 30.0F);
                return baseRush + beatPulse;
            }
            if (elapsedSec < 1.26F) {
                // Hit 7 Overhead Crimson Cleaver slam snap
                float t = Mth.clamp((elapsedSec - 1.00F) / 0.26F, 0.0F, 1.0F);
                return 3.4F * (float) Math.exp(-3.6D * t);
            }
            // 7-Sin Crimson Mark Detonation explosive FOV punch decaying cleanly to 0
            float t = Mth.clamp((elapsedSec - 1.26F) / 0.26F, 0.0F, 1.0F);
            return 5.0F * (float) Math.exp(-4.8D * t);
        }
        if ("double_circular".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 1.16F) return 0.0F;
            if (elapsedSec <= 0.20F) {
                // Crouched coil pulls FOV slightly inward
                float u = Mth.clamp(elapsedSec / 0.20F, 0.0F, 1.0F);
                return -1.6F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 0.66F) {
                // Bullet dash + 360-deg rising flame spin surges FOV outward
                float ramp = Mth.clamp((elapsedSec - 0.20F) / 0.16F, 0.0F, 1.0F);
                float rush = Mth.lerp(ramp, -1.6F, 2.5F);
                float hit1Bump = (elapsedSec >= 0.36F && elapsedSec <= 0.56F)
                        ? 1.4F * (float) Math.exp(-12.0D * (elapsedSec - 0.36F))
                        : 0.0F;
                return rush + hit1Bump;
            }
            if (elapsedSec <= 1.12F) {
                // Hit 2 Left-Sword counter-circular fiery thrust snaps FOV outward and decays cleanly
                float t = Mth.clamp((elapsedSec - 0.66F) / 0.46F, 0.0F, 1.0F);
                return 4.6F * (float) Math.exp(-4.6D * t);
            }
            return 0.0F;
        }
        if ("the_eclipse".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 3.22F) return 0.0F;
            if (elapsedSec <= 0.30F) {
                float u = Mth.clamp(elapsedSec / 0.30F, 0.0F, 1.0F);
                return -3.4F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 2.54F) {
                float ramp = Mth.clamp((elapsedSec - 0.30F) / 0.18F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -3.4F, 3.8F);
                float beatPulse = 0.95F * Mth.sin((elapsedSec - 0.30F) * 38.0F);
                float slamKick = (elapsedSec >= 1.58F && elapsedSec <= 1.76F)
                        ? 2.4F * (float) Math.exp(-14.0D * (elapsedSec - 1.58F))
                        : 0.0F;
                return baseRush + beatPulse + slamKick;
            }
            if (elapsedSec < 2.68F) {
                // Vacuum compression right before Hit 27 Total Eclipse Pierce
                float u = Mth.clamp((elapsedSec - 2.54F) / 0.14F, 0.0F, 1.0F);
                return Mth.lerp(u * u, 1.6F, -2.8F);
            }
            float t = Mth.clamp((elapsedSec - 2.68F) / 0.54F, 0.0F, 1.0F);
            float pierceBlast = 9.4F * (float) Math.exp(-4.8D * t);
            float xRipKick = (elapsedSec >= 2.83F)
                    ? 3.2F * (float) Math.exp(-9.5D * Mth.clamp((elapsedSec - 2.83F) / 0.39F, 0.0F, 1.0F))
                    : 0.0F;
            return pierceBlast + xRipKick;
        }
        if ("starburst_stream".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 2.95F) return 0.0F;
            if (elapsedSec <= 0.14F) {
                float u = Mth.clamp(elapsedSec / 0.14F, 0.0F, 1.0F);
                return -1.8F * (u * u * (3.0F - 2.0F * u));
            }
            if (elapsedSec < 1.92F) {
                float ramp = Mth.clamp((elapsedSec - 0.14F) / 0.20F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -1.8F, 2.2F);
                float beatPulse = 0.45F * Mth.sin((elapsedSec - 0.14F) * 28.0F);
                return baseRush + beatPulse;
            }
            if (elapsedSec < 1.95F) {
                return -0.8F;
            }
            if (elapsedSec <= 2.34F) {
                float t = Mth.clamp((elapsedSec - 1.95F) / 0.39F, 0.0F, 1.0F);
                return 5.4F * (float) Math.exp(-5.2D * t);
            }
            return 0.0F;
        }
        if ("twin_winged_blades".equals(skillId)) {
            if (elapsedSec < 0.0F || elapsedSec > 3.60F) return 0.0F;
            if (elapsedSec <= 0.70F) {
                return -1.8F * Mth.sin((elapsedSec / 0.70F) * (Mth.PI * 0.5F));
            }
            if (elapsedSec < 2.32F) {
                float ramp = Mth.clamp((elapsedSec - 0.70F) / 0.25F, 0.0F, 1.0F);
                float baseRush = Mth.lerp(ramp, -1.8F, 1.8F);
                float beatPulse = 0.40F * Mth.sin((elapsedSec - 0.70F) * 23.2F);
                return baseRush + beatPulse;
            }
            if (elapsedSec < 2.38F) {
                return -0.7F;
            }
            if (elapsedSec <= 3.05F) {
                float t = Mth.clamp((elapsedSec - 2.38F) / 0.67F, 0.0F, 1.0F);
                return 5.2F * (float) Math.exp(-4.2D * t);
            }
            return 0.0F;
        }
        return 0.0F;
    }

    public static float[] computeEclipseScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.30F || elapsedSec > 3.22F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        for (int i = 0; i < ECLIPSE_CAMERA_BEATS.length; i++) {
            float age = elapsedSec - ECLIPSE_CAMERA_BEATS[i];
            if (age >= 0.0F && age <= 0.10F) {
                float decay = (float) Math.exp(-22.0D * age);
                float dir = (i % 2 == 0) ? 1.0F : -1.0F;
                pitch += 1.25F * decay * Mth.sin(age * 128.0F);
                yaw += 0.88F * decay * dir * Mth.cos(age * 108.0F);
                roll += 1.05F * decay * dir;
            }
        }

        if (elapsedSec >= 0.85F && elapsedSec <= 1.65F) {
            float u = (elapsedSec - 0.85F) / 0.80F;
            roll += 1.75F * Mth.sin(u * Mth.PI * 2.0F);
            if (elapsedSec >= 1.58F) {
                float slamAge = elapsedSec - 1.58F;
                pitch += 1.85F * (float) Math.exp(-18.0D * slamAge) * Mth.cos(slamAge * 95.0F);
            }
        } else if (elapsedSec >= 2.03F && elapsedSec <= 2.34F) {
            float u = (elapsedSec - 2.03F) / 0.31F;
            roll -= 1.65F * Mth.sin(u * Mth.PI);
        }

        if (elapsedSec >= 2.68F) {
            float t = Mth.clamp((elapsedSec - 2.68F) / 0.54F, 0.0F, 1.0F);
            float amp = 4.65F * (float) Math.exp(-5.0D * t);
            if (elapsedSec >= 2.83F && elapsedSec <= 3.05F) {
                amp += 1.55F * (float) Math.exp(-12.0D * (elapsedSec - 2.83F));
            }
            pitch += amp * Mth.sin(elapsedSec * 132.0F);
            yaw += amp * 0.74F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.98F * Mth.cos(elapsedSec * 144.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeStarburstScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.14F || elapsedSec > 2.38F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        for (int i = 0; i < STARBURST_CAMERA_BEATS.length; i++) {
            float age = elapsedSec - STARBURST_CAMERA_BEATS[i];
            if (age >= 0.0F && age <= 0.11F) {
                float decay = (float) Math.exp(-22.0D * age);
                float dir = (i % 2 == 0) ? 1.0F : -1.0F;
                pitch += 0.85F * decay * Mth.sin(age * 115.0F);
                yaw += 0.55F * decay * dir * Mth.cos(age * 96.0F);
                roll += 0.72F * decay * dir;
            }
        }

        // Dynamic camera bank during aerial 360 spin (0.36s -> 0.62s) and corkscrew roll (1.09s -> 1.28s)
        if (elapsedSec >= 0.36F && elapsedSec <= 0.62F) {
            float u = (elapsedSec - 0.36F) / 0.26F;
            roll += 1.25F * Mth.sin(u * Mth.PI);
        } else if (elapsedSec >= 1.09F && elapsedSec <= 1.28F) {
            float u = (elapsedSec - 1.09F) / 0.19F;
            roll -= 1.35F * Mth.sin(u * Mth.PI);
        }

        // Heavy Finale Heart-Piercing Quake (1.95s -> 2.38s)
        if (elapsedSec >= 1.95F) {
            float t = Mth.clamp((elapsedSec - 1.95F) / 0.43F, 0.0F, 1.0F);
            float amp = 3.10F * (float) Math.exp(-5.0D * t);
            pitch += amp * Mth.sin(elapsedSec * 124.0F);
            yaw += amp * 0.65F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.90F * Mth.cos(elapsedSec * 136.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeTwinWingScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec >= 0.70F && elapsedSec <= 2.32F) {
            float pitchJitter = 0.60F * Mth.sin(elapsedSec * 78.0F);
            float rollJitter = 0.60F * Mth.cos(elapsedSec * 94.0F);
            return new float[]{pitchJitter, rollJitter};
        }
        if (elapsedSec >= 2.36F && elapsedSec <= 2.95F) {
            float t = Mth.clamp((elapsedSec - 2.36F) / (2.95F - 2.36F), 0.0F, 1.0F);
            float amp = 2.50F * (float) Math.exp(-3.4D * t);
            float pitchShake = amp * Mth.sin(elapsedSec * 116.0F);
            float rollShake = amp * Mth.cos(elapsedSec * 132.0F);
            return new float[]{pitchShake, rollShake};
        }
        return new float[]{0.0F, 0.0F};
    }

    public static float[] computeDoubleCircularScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.22F || elapsedSec > 1.12F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Hit 1 (0.36s -> 0.56s): Right-Sword rising 360-deg guard-break circular slash snap
        if (elapsedSec >= 0.36F && elapsedSec <= 0.56F) {
            float age = elapsedSec - 0.36F;
            float decay = (float) Math.exp(-16.0D * age);
            pitch += 1.45F * decay * Mth.sin(age * 96.0F);
            yaw += 0.85F * decay * Mth.cos(age * 88.0F);
            roll += -1.35F * decay * Mth.sin(age * 80.0F + 0.4F);
        }

        // Hit 2 (0.66s -> 1.08s): Left-Sword counter-circular fiery follow-through burst
        if (elapsedSec >= 0.66F && elapsedSec <= 1.08F) {
            float t = Mth.clamp((elapsedSec - 0.66F) / 0.42F, 0.0F, 1.0F);
            float amp = 2.40F * (float) Math.exp(-4.8D * t);
            pitch += amp * Mth.sin(elapsedSec * 118.0F);
            yaw += amp * 0.60F * Mth.cos(elapsedSec * 102.0F);
            roll += amp * 0.85F * Mth.cos(elapsedSec * 128.0F);
        }

        // Subtle kinetic spin vibration during dash-spin (0.22s -> 0.66s)
        if (elapsedSec >= 0.22F && elapsedSec <= 0.66F) {
            roll += 0.45F * Mth.sin((elapsedSec - 0.22F) * 28.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeDeadlySinsScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.10F || elapsedSec > 1.52F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // 6 rapid alternating crimson slashes (0.10s -> 0.85s)
        final float[] slashBeats = {0.10F, 0.25F, 0.40F, 0.55F, 0.70F, 0.85F};
        for (int i = 0; i < slashBeats.length; i++) {
            float age = elapsedSec - slashBeats[i];
            if (age >= 0.0F && age <= 0.11F) {
                float decay = (float) Math.exp(-20.0D * age);
                float sign = (i % 2 == 0) ? 1.0F : -1.0F;
                float intensity = 0.85F + 0.08F * i;
                pitch += intensity * decay * Mth.sin(age * 92.0F);
                yaw += sign * intensity * 0.55F * decay * Mth.cos(age * 84.0F);
                roll += sign * intensity * 0.75F * decay * Mth.sin(age * 78.0F + 0.5F);
            }
        }

        // Dynamic roll bank during Hit 5 360-deg crimson cyclone spin (0.70s -> 0.85s)
        if (elapsedSec >= 0.70F && elapsedSec <= 0.85F) {
            float u = (elapsedSec - 0.70F) / 0.15F;
            roll += -1.35F * Mth.sin(u * Mth.PI);
        }

        // Hit 7 Overhead Crimson Cleaver vertical slam (1.00s -> 1.22s)
        if (elapsedSec >= 1.00F && elapsedSec <= 1.22F) {
            float age = elapsedSec - 1.00F;
            float decay = (float) Math.exp(-13.0D * age);
            pitch += 2.05F * decay * Mth.sin(age * 86.0F + 0.35F);
            yaw += 0.65F * decay * Mth.cos(age * 74.0F);
            roll += 1.20F * decay * Mth.cos(age * 92.0F);
        }

        // 7-Sin Crimson Mark Detonation explosive quake (1.26s -> 1.52s)
        if (elapsedSec >= 1.26F && elapsedSec <= 1.52F) {
            float t = Mth.clamp((elapsedSec - 1.26F) / 0.26F, 0.0F, 1.0F);
            float amp = 2.85F * (float) Math.exp(-4.8D * t);
            pitch += amp * Mth.sin(elapsedSec * 124.0F);
            yaw += amp * 0.65F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.90F * Mth.cos(elapsedSec * 134.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeHowlingOctaveScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.04F || elapsedSec > 1.54F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // 5 staccato rapid sonic thrusts (0.05s -> 0.56s)
        final float[] thrustBeats = {0.05F, 0.16F, 0.27F, 0.38F, 0.49F};
        for (int i = 0; i < thrustBeats.length; i++) {
            float age = elapsedSec - thrustBeats[i];
            if (age >= 0.0F && age <= 0.095F) {
                float decay = (float) Math.exp(-24.0D * age);
                float sign = (i % 2 == 0) ? 1.0F : -1.0F;
                float amp = 0.78F + 0.09F * i;
                pitch += -amp * 0.85F * decay * Mth.sin(age * 105.0F + 0.35F);
                yaw += sign * amp * 0.48F * decay * Mth.cos(age * 92.0F);
                roll += sign * amp * 0.62F * decay * Mth.sin(age * 88.0F);
            }
        }

        // 2 ascending rising slashes (Hit 6 @ 0.58s, Hit 7 @ 0.76s)
        final float[] ascentBeats = {0.58F, 0.76F};
        for (int i = 0; i < ascentBeats.length; i++) {
            float age = elapsedSec - ascentBeats[i];
            if (age >= 0.0F && age <= 0.14F) {
                float decay = (float) Math.exp(-15.0D * age);
                float sign = (i == 0) ? 1.0F : -1.0F;
                pitch += -1.25F * decay * Mth.sin(age * 78.0F + 0.4F);
                roll += sign * 1.15F * decay * Mth.sin(age * 72.0F);
            }
        }

        // Hit 8 Overhead Slam & Golden Octave Pillar Eruption quake (0.98s -> 1.54s)
        if (elapsedSec >= 0.98F && elapsedSec <= 1.54F) {
            float t = Mth.clamp((elapsedSec - 0.98F) / 0.56F, 0.0F, 1.0F);
            float amp = 3.00F * (float) Math.exp(-4.5D * t);
            pitch += amp * Mth.sin(elapsedSec * 120.0F + 0.3F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 104.0F);
            roll += amp * 0.88F * Mth.cos(elapsedSec * 130.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeNovaAscensionScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.08F || elapsedSec > 1.75F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Phase 1 (0.08s -> 0.92s): 6 rapid alternating starlight slash punches
        final float[] slashBeats = {0.08F, 0.22F, 0.36F, 0.50F, 0.64F, 0.78F};
        for (int i = 0; i < slashBeats.length; i++) {
            float age = elapsedSec - slashBeats[i];
            if (age >= 0.0F && age <= 0.11F) {
                float decay = (float) Math.exp(-20.0D * age);
                float sign = (i % 2 == 0) ? 1.0F : -1.0F;
                float amp = 0.82F + 0.08F * i;
                pitch += amp * 0.85F * decay * Mth.sin(age * 112.0F + 0.35F);
                yaw += sign * amp * 0.55F * decay * Mth.cos(age * 96.0F);
                roll += sign * amp * 0.72F * decay * Mth.sin(age * 92.0F + 0.25F);
            }
        }

        // Phase 2 (0.92s -> 1.32s): Sweeping 540-deg ascending spiral camera roll bank & lift tremor
        if (elapsedSec >= 0.92F && elapsedSec <= 1.32F) {
            float u = (elapsedSec - 0.92F) / 0.40F;
            roll += 1.55F * Mth.sin(u * Mth.PI * 1.5F);
            pitch += -0.65F * Mth.sin(u * Mth.PI);
            yaw += 0.45F * Mth.cos(u * Mth.PI * 3.0F);
        }

        // Phase 3 Finale (1.36s -> 1.75s): Massive Supernova X-Cross detonation quake decaying exponentially
        if (elapsedSec >= 1.36F && elapsedSec <= 1.75F) {
            float t = Mth.clamp((elapsedSec - 1.36F) / 0.39F, 0.0F, 1.0F);
            float amp = 3.20F * (float) Math.exp(-4.3D * t);
            pitch += amp * Mth.sin(elapsedSec * 126.0F + 0.35F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 110.0F);
            roll += amp * 0.92F * Mth.cos(elapsedSec * 136.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeEmptySlashScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.38F || elapsedSec > 1.60F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Beat 1 (0.40s -> 0.68s): Authoritative Right-to-Left broadsword cleave snap + diagonal roll kick
        if (elapsedSec >= 0.40F && elapsedSec <= 0.68F) {
            float t = Mth.clamp((elapsedSec - 0.40F) / 0.28F, 0.0F, 1.0F);
            float amp = 1.65F * (float) Math.exp(-4.6D * t);
            pitch += amp * 0.72F * Mth.sin(elapsedSec * 108.0F + 0.30F);
            yaw += -amp * 0.65F * Mth.cos(elapsedSec * 92.0F);
            roll += -amp * 1.10F * Mth.sin(t * Mth.PI);
        }

        // Beat 2 (1.24s -> 1.60s): Tick 25 Delayed Temporal Rupture glass-shatter quake decaying exponentially
        if (elapsedSec >= 1.24F && elapsedSec <= 1.60F) {
            float t = Mth.clamp((elapsedSec - 1.24F) / 0.36F, 0.0F, 1.0F);
            float amp = 2.65F * (float) Math.exp(-4.4D * t);
            pitch += amp * Mth.sin(elapsedSec * 124.0F + 0.40F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 106.0F);
            roll += amp * 0.85F * Mth.cos(elapsedSec * 132.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeUragiriScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.0F || elapsedSec > 3.10F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Beat 1 (0.00s -> 0.42s): Time-Stop Chrono-Dome activation sub-bass shudder
        if (elapsedSec <= 0.42F) {
            float t = Mth.clamp(elapsedSec / 0.42F, 0.0F, 1.0F);
            float amp = 1.85F * (float) Math.exp(-5.0D * t);
            pitch += amp * 0.85F * Mth.sin(elapsedSec * 96.0F + 0.25F);
            yaw += amp * 0.55F * Mth.cos(elapsedSec * 84.0F);
            roll += amp * 0.90F * Mth.sin(elapsedSec * 112.0F);
        }

        // Beats 2-4 (0.60s, 1.20s, 1.80s): Stark clockwork tick micro-jolts matching Ticks 12, 24, 36
        float[] tickBeats = {0.60F, 1.20F, 1.80F};
        for (int i = 0; i < tickBeats.length; i++) {
            float dt = elapsedSec - tickBeats[i];
            if (dt >= 0.0F && dt <= 0.14F) {
                float u = dt / 0.14F;
                float amp = (0.34F + i * 0.07F) * (float) Math.exp(-6.5D * u);
                pitch += amp * Mth.sin(dt * 140.0F + 0.30F);
                roll += amp * 0.60F * Mth.cos(dt * 120.0F);
            }
        }

        // Beat 5 (2.34s -> 3.10s): Tick 47-48 Giant Vertical Rift Cleave & Time-Resume Shatter Quake
        if (elapsedSec >= 2.34F && elapsedSec <= 3.10F) {
            float t = Mth.clamp((elapsedSec - 2.34F) / 0.76F, 0.0F, 1.0F);
            float amp = 3.25F * (float) Math.exp(-3.9D * t);
            pitch += amp * Mth.sin(elapsedSec * 128.0F + 0.45F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.95F * Mth.cos(elapsedSec * 136.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeSunlightJudgmentScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.04F || elapsedSec > 2.15F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Phase 1 (0.04s -> 0.40s): Sacred levitation invocation harmonic hum
        if (elapsedSec <= 0.40F) {
            float u = Mth.clamp((elapsedSec - 0.04F) / 0.36F, 0.0F, 1.0F);
            float amp = 0.28F * u;
            pitch += amp * Mth.sin(elapsedSec * 72.0F);
            roll += amp * 0.55F * Mth.cos(elapsedSec * 64.0F);
        }

        // Phase 2 (0.60s, 0.80s, 1.00s, 1.20s, 1.40s): 5 escalating 7-Pillar Convergence Gravity & Sear Pulses
        final float[] convergenceBeats = {0.60F, 0.80F, 1.00F, 1.20F, 1.40F};
        for (int i = 0; i < convergenceBeats.length; i++) {
            float dt = elapsedSec - convergenceBeats[i];
            if (dt >= 0.0F && dt <= 0.14F) {
                float u = dt / 0.14F;
                float amp = (0.38F + 0.13F * i) * (float) Math.exp(-5.8D * u);
                float sign = (i % 2 == 0) ? 1.0F : -1.0F;
                pitch += amp * Mth.sin(dt * 132.0F + 0.35F);
                yaw += sign * amp * 0.50F * Mth.cos(dt * 112.0F);
                roll += sign * amp * 0.65F * Mth.cos(dt * 124.0F);
            }
        }

        // Phase 3 Climax (1.48s -> 2.15s): Tick 30 Thermonuclear Sunlight Judgment Supernova Quake
        if (elapsedSec >= 1.48F && elapsedSec <= 2.15F) {
            float t = Mth.clamp((elapsedSec - 1.48F) / 0.67F, 0.0F, 1.0F);
            float amp = 3.45F * (float) Math.exp(-4.1D * t);
            pitch += amp * Mth.sin(elapsedSec * 124.0F + 0.42F);
            yaw += amp * 0.72F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.96F * Mth.cos(elapsedSec * 134.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeObjectEraserScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.04F || elapsedSec > 1.56F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Phase 1 (0.14s & 0.36s): Crisp Cardinal Terminal Target-ID Lock confirmation micro-pings
        final float[] lockPings = {0.14F, 0.36F};
        for (int i = 0; i < lockPings.length; i++) {
            float dt = elapsedSec - lockPings[i];
            if (dt >= 0.0F && dt <= 0.10F) {
                float u = dt / 0.10F;
                float amp = (0.28F + 0.12F * i) * (float) Math.exp(-7.0D * u);
                pitch += amp * Mth.sin(dt * 155.0F);
                roll += (i == 0 ? 1.0F : -1.0F) * amp * 0.65F * Mth.cos(dt * 140.0F);
            }
        }

        // Phase 2a (0.48s -> 0.78s): Explosive Glitch-Step diagonal cleave & reality-tear roll kick
        if (elapsedSec >= 0.48F && elapsedSec <= 0.78F) {
            float t = Mth.clamp((elapsedSec - 0.48F) / 0.30F, 0.0F, 1.0F);
            float amp = 2.15F * (float) Math.exp(-5.6D * t);
            pitch += amp * 0.65F * Mth.sin(elapsedSec * 138.0F + 0.30F);
            yaw += amp * 0.92F * Mth.cos(elapsedSec * 126.0F);
            roll += amp * 1.15F * Mth.cos(elapsedSec * 144.0F + 0.50F);
        }

        // Phase 3 Climax (1.04s -> 1.54s): Tick 21 [EXECUTE: DELETE_OBJECT] left-hand console snap shock jolt
        if (elapsedSec >= 1.04F && elapsedSec <= 1.54F) {
            float t = Mth.clamp((elapsedSec - 1.04F) / 0.50F, 0.0F, 1.0F);
            float amp = 2.85F * (float) Math.exp(-4.6D * t);
            pitch += amp * Mth.sin(elapsedSec * 132.0F + 0.45F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.94F * Mth.cos(elapsedSec * 140.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeNightSkyEnhanceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.06F || elapsedSec > 1.65F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Stage 1 (0.10s -> 0.24s): Crisp Sacred Arts ring calibration micro-ping
        if (elapsedSec >= 0.10F && elapsedSec <= 0.24F) {
            float u = (elapsedSec - 0.10F) / 0.14F;
            float amp = 0.34F * (float) Math.exp(-6.5D * u);
            pitch += amp * Mth.sin(elapsedSec * 142.0F);
            roll += amp * 0.60F * Mth.cos(elapsedSec * 128.0F);
        }

        // Stage 2 (0.42s -> 0.70s): Deep Gigas Cedar shadow-wood coiling rumble building toward ignition
        if (elapsedSec >= 0.42F && elapsedSec <= 0.70F) {
            float u = Mth.clamp((elapsedSec - 0.42F) / 0.28F, 0.0F, 1.0F);
            float amp = 0.48F * u;
            pitch += amp * Mth.sin(elapsedSec * 105.0F);
            yaw += amp * 0.55F * Mth.cos(elapsedSec * 94.0F);
        }

        // Stage 3a (0.70s -> 1.05s): Anime 00:03 Giant Violet-Magenta Incarnation Flame eruption burst!
        if (elapsedSec >= 0.70F && elapsedSec <= 1.05F) {
            float t = Mth.clamp((elapsedSec - 0.70F) / 0.35F, 0.0F, 1.0F);
            float amp = 2.45F * (float) Math.exp(-5.0D * t);
            pitch += amp * 0.85F * Mth.sin(elapsedSec * 136.0F + 0.35F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 120.0F);
            roll += amp * 0.92F * Mth.cos(elapsedSec * 144.0F);
        }

        // Stage 3b (0.94s -> 1.48s): Sweeping flaming greatsword cleave releasing Void-Starlight Crescent Wave
        if (elapsedSec >= 0.94F && elapsedSec <= 1.48F) {
            float t = Mth.clamp((elapsedSec - 0.94F) / 0.54F, 0.0F, 1.0F);
            float amp = 1.95F * (float) Math.exp(-5.2D * t);
            pitch += amp * 0.58F * Mth.sin(elapsedSec * 128.0F);
            yaw += amp * 0.95F * Mth.cos(elapsedSec * 118.0F + 0.40F);
            roll += amp * 1.10F * Mth.sin(elapsedSec * 132.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeNightSkyRecollectionScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.72F || elapsedSec > 1.68F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Phase 1b (0.72s -> 1.10s): Starry Sky & Gigas Cedar resonance rumble rising toward overhead cleave
        if (elapsedSec >= 0.72F && elapsedSec < 1.10F) {
            float u = Mth.clamp((elapsedSec - 0.72F) / 0.38F, 0.0F, 1.0F);
            float amp = 0.42F * u;
            pitch += amp * Mth.sin(elapsedSec * 98.0F);
            yaw += amp * 0.55F * Mth.cos(elapsedSec * 86.0F);
        }

        // Phase 2 Launch (1.10s -> 1.68s): 28m Starry Sky Celestial Beam & 14m Gigas Cedar World-Tree release burst
        if (elapsedSec >= 1.10F) {
            float t = Mth.clamp((elapsedSec - 1.10F) / 0.58F, 0.0F, 1.0F);
            float amp = 2.25F * (float) Math.exp(-5.2D * t);
            pitch += amp * 0.92F * Mth.sin(elapsedSec * 124.0F + 0.30F);
            yaw += amp * 0.54F * Mth.cos(elapsedSec * 112.0F);
            roll += amp * 0.78F * Mth.cos(elapsedSec * 136.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeBlueRoseEnhanceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.28F || elapsedSec > 1.05F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE frost resonance (0.28s -> 0.54s): crisp glacial chill tremor as Blue Rose Sword climbs overhead
        if (elapsedSec >= 0.28F && elapsedSec < 0.54F) {
            float u = Mth.clamp((elapsedSec - 0.28F) / 0.26F, 0.0F, 1.0F);
            float amp = 0.28F * u;
            pitch += amp * Mth.sin(elapsedSec * 102.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 90.0F);
        }

        // ACT plunge crack burst (0.56s -> 1.05s): sword drives vertically into frost floor, 10m Ice Seal erupts
        if (elapsedSec >= 0.56F) {
            float t = Mth.clamp((elapsedSec - 0.56F) / 0.49F, 0.0F, 1.0F);
            float amp = 1.75F * (float) Math.exp(-5.6D * t);
            pitch += amp * 0.96F * Mth.sin(elapsedSec * 132.0F + 0.25F);
            yaw += amp * 0.42F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.64F * Mth.cos(elapsedSec * 140.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeBlueRoseRecollectionScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.55F || elapsedSec > 3.96F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE skyward frost resonance (0.55s -> 0.96s)
        if (elapsedSec >= 0.55F && elapsedSec < 0.96F) {
            float u = Mth.clamp((elapsedSec - 0.55F) / 0.41F, 0.0F, 1.0F);
            float amp = 0.34F * u;
            pitch += amp * Mth.sin(elapsedSec * 96.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 84.0F);
        }

        // ACT Plunge Detonation "Bloom, Blue Rose!" (0.98s -> 1.54s): 14m garden eruption burst
        if (elapsedSec >= 0.98F && elapsedSec < 1.54F) {
            float t = Mth.clamp((elapsedSec - 0.98F) / 0.56F, 0.0F, 1.0F);
            float amp = 1.95F * (float) Math.exp(-5.0D * t);
            pitch += amp * 0.94F * Mth.sin(elapsedSec * 128.0F + 0.25F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 114.0F);
            roll += amp * 0.68F * Mth.cos(elapsedSec * 138.0F);
        }

        // POST Climax Spires rising crimson-frost tension (2.72s -> 3.52s)
        if (elapsedSec >= 2.72F && elapsedSec < 3.52F) {
            float u = Mth.clamp((elapsedSec - 2.72F) / 0.80F, 0.0F, 1.0F);
            float amp = 0.42F * u;
            pitch += amp * Mth.sin(elapsedSec * 108.0F);
            yaw += amp * 0.50F * Mth.cos(elapsedSec * 94.0F);
        }

        // Final Ice Shatter Climax (3.52s -> 3.96s): 14m crystal rose garden burst
        if (elapsedSec >= 3.52F) {
            float t = Mth.clamp((elapsedSec - 3.52F) / 0.44F, 0.0F, 1.0F);
            float amp = 2.30F * (float) Math.exp(-5.5D * t);
            pitch += amp * 0.95F * Mth.sin(elapsedSec * 136.0F + 0.40F);
            yaw += amp * 0.52F * Mth.cos(elapsedSec * 120.0F);
            roll += amp * 0.74F * Mth.cos(elapsedSec * 144.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeRedRoseEnhanceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.26F || elapsedSec > 1.68F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE blood-rose resonance tremor (0.26s -> 0.52s)
        if (elapsedSec >= 0.26F && elapsedSec < 0.52F) {
            float u = Mth.clamp((elapsedSec - 0.26F) / 0.26F, 0.0F, 1.0F);
            float amp = 0.30F * u;
            pitch += amp * Mth.sin(elapsedSec * 104.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 92.0F);
        }

        // Three escalating Crimson Crystal Spear wave eruptions (t=1 @ 0.54s, t=4 @ 0.70s, t=7 @ 0.85s)
        float[] waveStarts = {0.54F, 0.70F, 0.85F};
        float[] waveAmps = {1.35F, 1.55F, 1.88F};
        for (int i = 0; i < waveStarts.length; i++) {
            float dt = elapsedSec - waveStarts[i];
            if (dt >= 0.0F && dt <= 0.24F) {
                float u = dt / 0.24F;
                float amp = waveAmps[i] * (float) Math.exp(-5.4D * u);
                pitch += amp * 0.94F * Mth.sin(elapsedSec * 138.0F + 0.30F * (i + 1));
                yaw += amp * 0.46F * Mth.cos(elapsedSec * 122.0F);
                roll += amp * 0.68F * Mth.cos(elapsedSec * 144.0F);
            }
        }

        // POST Crimson Spear Shatter kick (1.44s -> 1.68s)
        if (elapsedSec >= 1.44F) {
            float t = Mth.clamp((elapsedSec - 1.44F) / 0.24F, 0.0F, 1.0F);
            float amp = 1.45F * (float) Math.exp(-5.6D * t);
            pitch += amp * 0.92F * Mth.sin(elapsedSec * 134.0F + 0.20F);
            yaw += amp * 0.48F * Mth.cos(elapsedSec * 118.0F);
            roll += amp * 0.62F * Mth.cos(elapsedSec * 140.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeRedRoseRecollectionScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.55F || elapsedSec > 3.96F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE blood-oath skyward tremor (0.55s -> 0.96s)
        if (elapsedSec >= 0.55F && elapsedSec < 0.96F) {
            float u = Mth.clamp((elapsedSec - 0.55F) / 0.41F, 0.0F, 1.0F);
            float amp = 0.38F * u;
            pitch += amp * Mth.sin(elapsedSec * 100.0F);
            yaw += amp * 0.48F * Mth.cos(elapsedSec * 86.0F);
        }

        // ACT Plunge Detonation "Blood Rose Garden!" (0.98s -> 1.54s): heavy sacrificial impale burst
        if (elapsedSec >= 0.98F && elapsedSec < 1.54F) {
            float t = Mth.clamp((elapsedSec - 0.98F) / 0.56F, 0.0F, 1.0F);
            float amp = 2.10F * (float) Math.exp(-5.0D * t);
            pitch += amp * 0.95F * Mth.sin(elapsedSec * 130.0F + 0.25F);
            yaw += amp * 0.46F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.72F * Mth.cos(elapsedSec * 140.0F);
        }

        // POST Climax 5.2m Crimson Crystal Spires rising tension (2.72s -> 3.52s)
        if (elapsedSec >= 2.72F && elapsedSec < 3.52F) {
            float u = Mth.clamp((elapsedSec - 2.72F) / 0.80F, 0.0F, 1.0F);
            float amp = 0.48F * u;
            pitch += amp * Mth.sin(elapsedSec * 112.0F);
            yaw += amp * 0.52F * Mth.cos(elapsedSec * 96.0F);
        }

        // Final Blood Rose Garden Shatter (3.52s -> 3.96s): explosive crystal-petal burst
        if (elapsedSec >= 3.52F) {
            float t = Mth.clamp((elapsedSec - 3.52F) / 0.44F, 0.0F, 1.0F);
            float amp = 2.45F * (float) Math.exp(-5.4D * t);
            pitch += amp * 0.96F * Mth.sin(elapsedSec * 138.0F + 0.35F);
            yaw += amp * 0.54F * Mth.cos(elapsedSec * 122.0F);
            roll += amp * 0.76F * Mth.cos(elapsedSec * 146.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeBloodRoseBloomScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.20F || elapsedSec > 1.44F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE knightly crimson salute tension (0.20s -> 0.44s)
        if (elapsedSec >= 0.20F && elapsedSec < 0.44F) {
            float u = Mth.clamp((elapsedSec - 0.20F) / 0.24F, 0.0F, 1.0F);
            float amp = 0.22F * u;
            pitch += amp * Mth.sin(elapsedSec * 96.0F);
            yaw += amp * 0.42F * Mth.cos(elapsedSec * 84.0F);
        }

        // 4 escalating Crimson Rose-Cross slash kicks synced 1:1 to ACT hitTicks {3, 6, 10, 13} ({0.50, 0.65, 0.85, 1.00s})
        float[] beatStarts = {0.48F, 0.63F, 0.83F, 0.98F};
        float[] beatAmps = {0.85F, 1.02F, 1.22F, 1.92F};
        float[] beatDurs = {0.18F, 0.18F, 0.20F, 0.42F};
        for (int i = 0; i < beatStarts.length; i++) {
            float dt = elapsedSec - beatStarts[i];
            if (dt >= 0.0F && dt <= beatDurs[i]) {
                float u = dt / beatDurs[i];
                float amp = beatAmps[i] * (float) Math.exp((i == 3 ? -5.8D : -6.2D) * u);
                float dirSign = (i % 2 == 0) ? 1.0F : -1.0F;
                pitch += amp * 0.86F * Mth.sin(elapsedSec * 134.0F + 0.35F * (i + 1));
                yaw += amp * 0.56F * dirSign * Mth.cos(elapsedSec * 120.0F);
                roll += amp * 0.68F * dirSign * Mth.cos(elapsedSec * 142.0F);
            }
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeGoldenRadianceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.20F || elapsedSec > 1.54F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE Integrity Knight Fragrant Olive salute hum (0.20s -> 0.48s)
        if (elapsedSec >= 0.20F && elapsedSec < 0.48F) {
            float u = Mth.clamp((elapsedSec - 0.20F) / 0.28F, 0.0F, 1.0F);
            float amp = 0.22F * u;
            pitch += amp * Mth.sin(elapsedSec * 92.0F);
            yaw += amp * 0.40F * Mth.cos(elapsedSec * 82.0F);
        }

        // 3 escalating sacred osmanthus slash kicks synced 1:1 to ACT hitTicks {4, 9, 14} ({0.55, 0.80, 1.05s})
        float[] beatStarts = {0.53F, 0.78F, 1.03F};
        float[] beatAmps = {0.88F, 1.15F, 1.98F};
        float[] beatDurs = {0.20F, 0.20F, 0.46F};
        for (int i = 0; i < beatStarts.length; i++) {
            float dt = elapsedSec - beatStarts[i];
            if (dt >= 0.0F && dt <= beatDurs[i]) {
                float u = dt / beatDurs[i];
                float amp = beatAmps[i] * (float) Math.exp((i == 2 ? -5.6D : -6.2D) * u);
                float dirSign = (i % 2 == 0) ? 1.0F : -1.0F;
                pitch += amp * 0.86F * Mth.sin(elapsedSec * 130.0F + 0.40F * (i + 1));
                yaw += amp * 0.56F * dirSign * Mth.cos(elapsedSec * 116.0F);
                roll += amp * 0.66F * dirSign * Mth.cos(elapsedSec * 138.0F);
            }
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeImmortalHexShieldScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.16F || elapsedSec > 1.38F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // ACT t=2 (0.20s) greatshield plant thud
        if (elapsedSec >= 0.16F && elapsedSec <= 0.40F) {
            float u = (elapsedSec - 0.16F) / 0.24F;
            float amp = 0.78F * (float) Math.exp(-6.5D * u);
            pitch += amp * Mth.sin(elapsedSec * 124.0F);
            yaw += amp * 0.42F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.35F * Mth.cos(elapsedSec * 132.0F);
        }
        // Subtle Immortal Object golden resonance hum during active dome hold
        if (elapsedSec >= 0.28F && elapsedSec < 1.08F) {
            pitch += 0.09F * Mth.sin(elapsedSec * 74.0F);
            yaw += 0.06F * Mth.cos(elapsedSec * 66.0F);
        }
        // ACT t=20 (1.10s) hexagonal barrier release repulse kick
        if (elapsedSec >= 1.08F && elapsedSec <= 1.38F) {
            float u = (elapsedSec - 1.08F) / 0.30F;
            float amp = 1.36F * (float) Math.exp(-5.8D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 132.0F);
            yaw += amp * 0.52F * Mth.cos(elapsedSec * 118.0F);
            roll += amp * 0.48F * Mth.sin(elapsedSec * 140.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeDivineCrossScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.16F || elapsedSec > 1.22F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE shield raise & right draw tension (0.16s -> 0.40s)
        if (elapsedSec >= 0.16F && elapsedSec < 0.40F) {
            float u = (elapsedSec - 0.16F) / 0.24F;
            float amp = 0.20F * u;
            pitch += amp * Mth.sin(elapsedSec * 90.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 78.0F);
        }
        // Hit 1 (ACT t=4 = 0.45s): shield bash + horizontal crossbar kick
        if (elapsedSec >= 0.42F && elapsedSec <= 0.66F) {
            float u = (elapsedSec - 0.42F) / 0.24F;
            float amp = 1.02F * (float) Math.exp(-6.2D * u);
            pitch += amp * 0.65F * Mth.sin(elapsedSec * 126.0F);
            yaw += amp * 0.85F * Mth.cos(elapsedSec * 114.0F);
            roll += amp * 0.50F * Mth.sin(elapsedSec * 134.0F);
        }
        // Hit 2 (ACT t=10 = 0.75s): vertical crossbar cleave + 15m beam launch kick
        if (elapsedSec >= 0.72F && elapsedSec <= 1.22F) {
            float u = (elapsedSec - 0.72F) / 0.50F;
            float amp = 1.88F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.94F * Mth.sin(elapsedSec * 138.0F);
            yaw += amp * 0.48F * Mth.cos(elapsedSec * 122.0F);
            roll += amp * 0.58F * Mth.cos(elapsedSec * 144.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeSacredLanceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.14F || elapsedSec > 0.90F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE shield-lock coil tension (0.14s -> 0.20s)
        if (elapsedSec >= 0.14F && elapsedSec < 0.20F) {
            float u = (elapsedSec - 0.14F) / 0.06F;
            float amp = 0.18F * u;
            pitch += amp * Mth.sin(elapsedSec * 96.0F);
            yaw += amp * 0.40F * Mth.cos(elapsedSec * 84.0F);
        }
        // ACT t=1..4 (0.20s -> 0.39s): shield-couched jousting surge rumble
        if (elapsedSec >= 0.20F && elapsedSec < 0.39F) {
            float u = (elapsedSec - 0.20F) / 0.19F;
            float amp = 0.64F * (float) Math.exp(-3.4D * u);
            pitch += amp * 0.55F * Mth.sin(elapsedSec * 124.0F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.42F * Mth.sin(elapsedSec * 132.0F);
        }
        // Hit 1 (ACT t=4 = 0.40s, 0.38s -> 0.90s): supersonic Sacred Lance pierce kick
        if (elapsedSec >= 0.38F && elapsedSec <= 0.90F) {
            float u = (elapsedSec - 0.38F) / 0.52F;
            float amp = 1.56F * (float) Math.exp(-5.8D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 142.0F);
            yaw += amp * 0.56F * Mth.cos(elapsedSec * 128.0F);
            roll += amp * 0.52F * Mth.cos(elapsedSec * 148.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeHolyCrossScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.14F || elapsedSec > 1.06F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        if (elapsedSec >= 0.14F && elapsedSec < 0.33F) {
            float u = (elapsedSec - 0.14F) / 0.19F;
            float amp = 0.18F * u;
            pitch += amp * Mth.sin(elapsedSec * 92.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 82.0F);
        }
        if (elapsedSec >= 0.33F && elapsedSec <= 0.56F) {
            float u = (elapsedSec - 0.33F) / 0.23F;
            float amp = 0.85F * (float) Math.exp(-6.0D * u);
            pitch += amp * 0.58F * Mth.sin(elapsedSec * 124.0F);
            yaw += amp * 0.86F * Mth.cos(elapsedSec * 112.0F);
            roll += amp * 0.48F * Mth.sin(elapsedSec * 130.0F);
        }
        if (elapsedSec >= 0.58F && elapsedSec <= 0.78F) {
            float u = (elapsedSec - 0.58F) / 0.20F;
            float amp = 1.05F * (float) Math.exp(-6.0D * u);
            pitch += amp * 0.90F * Mth.sin(elapsedSec * 132.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 118.0F);
            roll += amp * 0.50F * Mth.cos(elapsedSec * 136.0F);
        }
        if (elapsedSec >= 0.78F && elapsedSec <= 1.06F) {
            float u = (elapsedSec - 0.78F) / 0.28F;
            float amp = 1.68F * (float) Math.exp(-5.8D * u);
            pitch += amp * 0.92F * Mth.sin(elapsedSec * 140.0F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 126.0F);
            roll += amp * 0.56F * Mth.cos(elapsedSec * 146.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeRadiantCounterScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.08F || elapsedSec > 0.86F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // Hit 1 (ACT t=4 = 0.30s): shield-parry clang kick
        if (elapsedSec >= 0.26F && elapsedSec <= 0.50F) {
            float u = (elapsedSec - 0.26F) / 0.24F;
            float amp = 0.92F * (float) Math.exp(-6.2D * u);
            pitch += amp * 0.62F * Mth.sin(elapsedSec * 128.0F);
            yaw += amp * 0.78F * Mth.cos(elapsedSec * 118.0F);
            roll += amp * 0.46F * Mth.sin(elapsedSec * 134.0F);
        }
        // Hit 2 (ACT t=9 = 0.55s): blazing +34° Radiant Riposte Cleave kick
        if (elapsedSec >= 0.52F && elapsedSec <= 0.86F) {
            float u = (elapsedSec - 0.52F) / 0.34F;
            float amp = 1.62F * (float) Math.exp(-5.8D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 140.0F);
            yaw += amp * 0.72F * Mth.cos(elapsedSec * 126.0F);
            roll += amp * 0.56F * Mth.cos(elapsedSec * 146.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeAegisBashScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.12F || elapsedSec > 0.88F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE armored coil (0.12s -> 0.20s)
        if (elapsedSec >= 0.12F && elapsedSec < 0.20F) {
            float u = (elapsedSec - 0.12F) / 0.08F;
            float amp = 0.20F * u;
            pitch += amp * Mth.sin(elapsedSec * 90.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 82.0F);
        }
        // ACT t=1..5 (0.20s -> 0.38s): heavy armored shoulder-charge rumble
        if (elapsedSec >= 0.20F && elapsedSec < 0.38F) {
            float u = (elapsedSec - 0.20F) / 0.18F;
            float amp = 0.58F * (float) Math.exp(-3.2D * u);
            pitch += amp * 0.54F * Mth.sin(elapsedSec * 116.0F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.40F * Mth.sin(elapsedSec * 124.0F);
        }
        // Hit 1 (ACT t=5 = 0.40s, 0.38s -> 0.88s): massive Aegis Greatshield impact kick
        if (elapsedSec >= 0.38F && elapsedSec <= 0.88F) {
            float u = (elapsedSec - 0.38F) / 0.50F;
            float amp = 1.72F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.92F * Mth.sin(elapsedSec * 136.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 122.0F);
            roll += amp * 0.56F * Mth.cos(elapsedSec * 142.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeSwiftLungeScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.10F || elapsedSec > 0.76F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE 2H spear hip-draw coil (0.10s -> 0.16s)
        if (elapsedSec >= 0.10F && elapsedSec < 0.16F) {
            float u = (elapsedSec - 0.10F) / 0.06F;
            float amp = 0.14F * u;
            pitch += amp * Mth.sin(elapsedSec * 96.0F);
            yaw += amp * 0.40F * Mth.cos(elapsedSec * 84.0F);
        }
        // ACT t=1..3 (0.16s -> 0.33s): polearm lunge push-off acceleration rumble
        if (elapsedSec >= 0.16F && elapsedSec < 0.33F) {
            float u = (elapsedSec - 0.16F) / 0.17F;
            float amp = 0.48F * (float) Math.exp(-3.4D * u);
            pitch += amp * 0.56F * Mth.sin(elapsedSec * 128.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.36F * Mth.sin(elapsedSec * 134.0F);
        }
        // Hit 1 (ACT t=4 = 0.35s, 0.33s -> 0.76s): crisp sky-blue spear pierce kick
        if (elapsedSec >= 0.33F && elapsedSec <= 0.76F) {
            float u = (elapsedSec - 0.33F) / 0.43F;
            float amp = 1.36F * (float) Math.exp(-6.0D * u);
            pitch += amp * 0.86F * Mth.sin(elapsedSec * 146.0F);
            yaw += amp * 0.56F * Mth.cos(elapsedSec * 132.0F);
            roll += amp * 0.48F * Mth.cos(elapsedSec * 150.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeSpearParallelStingScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.18F || elapsedSec > 1.04F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE 2H spear coil tension (0.18s -> 0.26s)
        if (elapsedSec >= 0.18F && elapsedSec < 0.26F) {
            float u = (elapsedSec - 0.18F) / 0.08F;
            float amp = 0.14F * u;
            pitch += amp * Mth.sin(elapsedSec * 94.0F);
            yaw += amp * 0.42F * Mth.cos(elapsedSec * 82.0F);
        }
        // Hit 1 Sting 1 (ACT t=4 = 0.45s, 0.43s -> 0.66s): crisp Left-Upper spear pierce kick
        if (elapsedSec >= 0.43F && elapsedSec <= 0.66F) {
            float u = (elapsedSec - 0.43F) / 0.23F;
            float amp = 1.08F * (float) Math.exp(-6.2D * u);
            pitch += amp * 0.76F * Mth.sin(elapsedSec * 142.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 128.0F);
            roll += amp * 0.44F * Mth.sin(elapsedSec * 136.0F);
        }
        // Hit 2 Sting 2 (ACT t=9 = 0.70s, 0.68s -> 1.04s): deeper Right-Lower spear finisher kick
        if (elapsedSec >= 0.68F && elapsedSec <= 1.04F) {
            float u = (elapsedSec - 0.68F) / 0.36F;
            float amp = 1.44F * (float) Math.exp(-5.8D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 148.0F);
            yaw += amp * 0.60F * Mth.cos(elapsedSec * 134.0F);
            roll += amp * 0.50F * Mth.cos(elapsedSec * 152.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeLightningPierceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.10F || elapsedSec > 0.88F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE lightning blitz coil tension (0.10s -> 0.16s)
        if (elapsedSec >= 0.10F && elapsedSec < 0.16F) {
            float u = (elapsedSec - 0.10F) / 0.06F;
            float amp = 0.16F * u;
            pitch += amp * Mth.sin(elapsedSec * 102.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 90.0F);
        }
        // Hit 1 Entry Flash-Pierce (ACT t=3 = 0.30s, 0.28s -> 0.48s): crackling entry shock
        if (elapsedSec >= 0.28F && elapsedSec <= 0.48F) {
            float u = (elapsedSec - 0.28F) / 0.20F;
            float amp = 1.12F * (float) Math.exp(-6.0D * u);
            pitch += amp * 0.78F * Mth.sin(elapsedSec * 152.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 138.0F);
            roll += amp * 0.46F * Mth.sin(elapsedSec * 144.0F);
        }
        // Hit 2 Supersonic Thunder Exit-Pierce (ACT t=7 = 0.50s, 0.48s -> 0.88s): blazing thunder exit kick
        if (elapsedSec >= 0.48F && elapsedSec <= 0.88F) {
            float u = (elapsedSec - 0.48F) / 0.40F;
            float amp = 1.54F * (float) Math.exp(-5.8D * u);
            pitch += amp * 0.90F * Mth.sin(elapsedSec * 156.0F);
            yaw += amp * 0.60F * Mth.cos(elapsedSec * 142.0F);
            roll += amp * 0.52F * Mth.cos(elapsedSec * 160.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeSonicChargeScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.18F || elapsedSec > 0.98F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE sprinter pneumatic coil tension (0.18s -> 0.25s)
        if (elapsedSec >= 0.18F && elapsedSec < 0.25F) {
            float u = (elapsedSec - 0.18F) / 0.07F;
            float amp = 0.18F * u;
            pitch += amp * Mth.sin(elapsedSec * 100.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 88.0F);
        }
        // ACT t=1 (0.25s -> 0.50s): Sonic Boom ignition kick
        if (elapsedSec >= 0.25F && elapsedSec <= 0.50F) {
            float u = (elapsedSec - 0.25F) / 0.25F;
            float amp = 1.58F * (float) Math.exp(-5.4D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 150.0F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 136.0F);
            roll += amp * 0.50F * Mth.cos(elapsedSec * 154.0F);
        }
        // ACT t=5 (0.48s -> 0.98s): Mid-charge Mach barrier surge & skid-brake settle
        if (elapsedSec >= 0.48F && elapsedSec <= 0.98F) {
            float u = (elapsedSec - 0.48F) / 0.50F;
            float amp = 1.32F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.82F * Mth.sin(elapsedSec * 144.0F);
            yaw += amp * 0.58F * Mth.cos(elapsedSec * 130.0F);
            roll += amp * 0.46F * Mth.sin(elapsedSec * 148.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeSpiralPierceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.18F || elapsedSec > 1.24F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE corkscrew torque coil (0.18s -> 0.25s)
        if (elapsedSec >= 0.18F && elapsedSec < 0.25F) {
            float u = (elapsedSec - 0.18F) / 0.07F;
            float amp = 0.16F * u;
            pitch += amp * Mth.sin(elapsedSec * 102.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 90.0F);
        }
        // ACT Hits 1..4 (0.26s -> 0.90s): escalating helical corkscrew drill vibration
        if (elapsedSec >= 0.26F && elapsedSec <= 0.90F) {
            float drillProg = (elapsedSec - 0.26F) / 0.64F;
            float pulse = 0.72F + 0.28F * Math.abs(Mth.sin((elapsedSec - 0.26F) * 21.0F));
            float amp = (0.30F + 0.36F * drillProg) * pulse;
            pitch += amp * 0.80F * Mth.sin(elapsedSec * 158.0F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 144.0F);
            roll += amp * 0.54F * Mth.sin(elapsedSec * 164.0F);
        }
        // ACT Hit 5 (0.88s -> 1.24s): 40% armor-shatter corkscrew breakthrough punch & Zanshin settle
        if (elapsedSec >= 0.88F && elapsedSec <= 1.24F) {
            float u = (elapsedSec - 0.88F) / 0.36F;
            float amp = 1.56F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 154.0F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 140.0F);
            roll += amp * 0.52F * Mth.cos(elapsedSec * 158.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeDragonThrustScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.18F || elapsedSec > 1.18F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE dragon-coil tension (0.18s -> 0.25s)
        if (elapsedSec >= 0.18F && elapsedSec < 0.25F) {
            float u = (elapsedSec - 0.18F) / 0.07F;
            float amp = 0.18F * u;
            pitch += amp * Mth.sin(elapsedSec * 104.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 92.0F);
        }
        // ACT Hits 1..3 (0.38s / 0.53s / 0.68s): 3 crisp escalating serpentine Dragon-Fang strike pulses
        float[] fangStarts = {0.38F, 0.53F, 0.68F};
        float[] fangAmps = {0.82F, 0.92F, 1.04F};
        for (int i = 0; i < 3; i++) {
            float dt = elapsedSec - fangStarts[i];
            if (dt >= 0.0F && dt <= 0.14F) {
                float u = dt / 0.14F;
                float amp = fangAmps[i] * (float) Math.exp(-5.2D * u);
                pitch += amp * 0.82F * Mth.sin(elapsedSec * 148.0F + i * 0.9F);
                yaw += amp * 0.60F * Mth.cos(elapsedSec * 136.0F + i * 0.7F);
                roll += amp * 0.46F * Mth.sin(elapsedSec * 152.0F);
            }
        }
        // ACT Hit 4 (0.83s -> 1.18s): Azure Dragon Heart Finisher shockwave punch & Zanshin settle
        if (elapsedSec >= 0.83F && elapsedSec <= 1.18F) {
            float u = (elapsedSec - 0.83F) / 0.35F;
            float amp = 1.64F * (float) Math.exp(-5.4D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 156.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 142.0F);
            roll += amp * 0.52F * Mth.cos(elapsedSec * 160.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeThousandHornetsScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.14F || elapsedSec > 1.30F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE hornet-coil tension (0.14s -> 0.20s)
        if (elapsedSec >= 0.14F && elapsedSec < 0.20F) {
            float u = (elapsedSec - 0.14F) / 0.06F;
            float amp = 0.16F * u;
            pitch += amp * Mth.sin(elapsedSec * 108.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 94.0F);
        }
        // ACT Hits 1..7 (0.26s -> 0.94s): blistering high-frequency 7-sting hornet vibration
        if (elapsedSec >= 0.26F && elapsedSec <= 0.94F) {
            float flurryProg = (elapsedSec - 0.26F) / 0.68F;
            float pulse = 0.68F + 0.32F * Math.abs(Mth.sin((elapsedSec - 0.26F) * 31.4F));
            float amp = (0.34F + 0.36F * flurryProg) * pulse;
            pitch += amp * 0.78F * Mth.sin(elapsedSec * 168.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 154.0F);
            roll += amp * 0.48F * Mth.sin(elapsedSec * 172.0F);
        }
        // ACT Hit 8 (0.93s -> 1.30s): Hornet-Queen Venom Piercer Finisher punch & Zanshin settle
        if (elapsedSec >= 0.93F && elapsedSec <= 1.30F) {
            float u = (elapsedSec - 0.93F) / 0.37F;
            float amp = 1.62F * (float) Math.exp(-5.4D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 158.0F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 144.0F);
            roll += amp * 0.52F * Mth.cos(elapsedSec * 162.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeCursedPiercerScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.18F || elapsedSec > 1.08F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        // PRE Guilty Thorn cursed coil tension (0.18s -> 0.25s)
        if (elapsedSec >= 0.18F && elapsedSec < 0.25F) {
            float u = (elapsedSec - 0.18F) / 0.07F;
            float amp = 0.18F * u;
            pitch += amp * Mth.sin(elapsedSec * 100.0F);
            yaw += amp * 0.44F * Mth.cos(elapsedSec * 88.0F);
        }
        // ACT Hit 1 (0.43s -> 0.64s): Entry Cursed Impalement kick
        if (elapsedSec >= 0.43F && elapsedSec <= 0.64F) {
            float u = (elapsedSec - 0.43F) / 0.21F;
            float amp = 1.18F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.86F * Mth.sin(elapsedSec * 150.0F);
            yaw += amp * 0.60F * Mth.cos(elapsedSec * 138.0F);
            roll += amp * 0.48F * Mth.sin(elapsedSec * 154.0F);
        }
        // ACT Hit 2 (0.63s -> 1.08s): Rising Heart-Line Cursed Extraction shock & Zanshin settle
        if (elapsedSec >= 0.63F && elapsedSec <= 1.08F) {
            float u = (elapsedSec - 0.63F) / 0.45F;
            float amp = 1.58F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 156.0F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 142.0F);
            roll += amp * 0.52F * Mth.cos(elapsedSec * 160.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeHeavenPiercingEnhanceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.20F || elapsedSec > 1.32F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE lens convergence hum (0.20s -> 0.34s)
        if (elapsedSec < 0.34F) {
            float u = Mth.clamp((elapsedSec - 0.20F) / 0.14F, 0.0F, 1.0F);
            float amp = 0.24F * u;
            pitch += amp * Mth.sin(elapsedSec * 110.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 96.0F);
        }
        // ACT ignition kick (0.35s -> 0.62s)
        if (elapsedSec >= 0.35F && elapsedSec < 0.62F) {
            float u = (elapsedSec - 0.35F) / 0.27F;
            float amp = 1.42F * (float) Math.exp(-5.6D * u);
            pitch += amp * 0.86F * Mth.sin(elapsedSec * 138.0F + 0.18F);
            yaw += amp * 0.50F * Mth.cos(elapsedSec * 124.0F);
            roll += amp * 0.62F * Mth.cos(elapsedSec * 148.0F);
        }
        // ACT sustained plasma laser rumble (0.58s -> 1.06s)
        if (elapsedSec >= 0.58F && elapsedSec < 1.06F) {
            float amp = 0.32F;
            pitch += amp * 0.80F * Mth.sin(elapsedSec * 165.0F);
            yaw += amp * 0.55F * Mth.cos(elapsedSec * 152.0F);
            roll += amp * 0.42F * Mth.sin(elapsedSec * 144.0F);
        }
        // Pulse 8 flare decay (1.05s -> 1.32s)
        if (elapsedSec >= 1.05F) {
            float u = (elapsedSec - 1.05F) / 0.27F;
            float amp = 0.58F * (float) Math.exp(-6.2D * u);
            pitch += amp * 0.82F * Mth.sin(elapsedSec * 132.0F);
            yaw += amp * 0.48F * Mth.cos(elapsedSec * 118.0F);
        }
        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeFragrantOliveEnhanceScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.22F || elapsedSec > 1.38F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE osmanthus blade shatter harmonic shimmer (0.22s -> 0.48s)
        if (elapsedSec >= 0.22F && elapsedSec < 0.48F) {
            float u = Mth.clamp((elapsedSec - 0.22F) / 0.26F, 0.0F, 1.0F);
            float amp = 0.22F * u;
            pitch += amp * Mth.sin(elapsedSec * 98.0F);
            yaw += amp * 0.45F * Mth.cos(elapsedSec * 86.0F);
        }

        // ACT Golden Petal River launch decree (0.50s -> 0.92s)
        if (elapsedSec >= 0.50F && elapsedSec < 0.92F) {
            float u = (elapsedSec - 0.50F) / 0.42F;
            float amp = 1.32F * (float) Math.exp(-5.4D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 126.0F + 0.22F);
            yaw += amp * 0.52F * Mth.cos(elapsedSec * 112.0F);
            roll += amp * 0.58F * Mth.cos(elapsedSec * 136.0F);
        }

        // Secondary S-curve river crest resonance (0.84s -> 1.18s)
        if (elapsedSec >= 0.84F && elapsedSec < 1.18F) {
            float u = (elapsedSec - 0.84F) / 0.34F;
            float amp = 0.68F * (float) Math.exp(-6.0D * u);
            pitch += amp * 0.78F * Mth.sin(elapsedSec * 118.0F);
            yaw += amp * 0.62F * Mth.cos(elapsedSec * 108.0F);
            roll += amp * 0.48F * Mth.sin(elapsedSec * 124.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeFragrantOliveRecollectionScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.40F || elapsedSec > 3.78F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // PRE skyward sun-tree harmonic tremor (0.40s -> 0.96s)
        if (elapsedSec >= 0.40F && elapsedSec < 0.96F) {
            float u = Mth.clamp((elapsedSec - 0.40F) / 0.56F, 0.0F, 1.0F);
            float amp = 0.34F * u;
            pitch += amp * Mth.sin(elapsedSec * 98.0F);
            yaw += amp * 0.46F * Mth.cos(elapsedSec * 86.0F);
        }

        // Torrent Launch burst @ Global t=20 (0.98s -> 1.52s)
        if (elapsedSec >= 0.98F && elapsedSec < 1.52F) {
            float t = Mth.clamp((elapsedSec - 0.98F) / 0.54F, 0.0F, 1.0F);
            float amp = 1.95F * (float) Math.exp(-5.0D * t);
            pitch += amp * 0.92F * Mth.sin(elapsedSec * 128.0F + 0.24F);
            yaw += amp * 0.52F * Mth.cos(elapsedSec * 116.0F);
            roll += amp * 0.68F * Mth.cos(elapsedSec * 138.0F);
        }

        // Sustained 12m mandala & 16m tempest harmonic vibration (1.52s -> 3.36s)
        if (elapsedSec >= 1.52F && elapsedSec < 3.36F) {
            float u = Mth.clamp((elapsedSec - 1.52F) / 1.84F, 0.0F, 1.0F);
            float amp = 0.22F + 0.24F * u;
            pitch += amp * Mth.sin(elapsedSec * 108.0F);
            yaw += amp * 0.50F * Mth.cos(elapsedSec * 94.0F);
        }

        // Grand Finale Detonation @ Global t=68 (3.38s -> 3.78s)
        if (elapsedSec >= 3.38F) {
            float t = Mth.clamp((elapsedSec - 3.38F) / 0.40F, 0.0F, 1.0F);
            float amp = 2.35F * (float) Math.exp(-5.4D * t);
            pitch += amp * 0.95F * Mth.sin(elapsedSec * 136.0F + 0.32F);
            yaw += amp * 0.54F * Mth.cos(elapsedSec * 120.0F);
            roll += amp * 0.74F * Mth.cos(elapsedSec * 144.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeMothersRosarioScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.24F || elapsedSec > 2.02F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // 10-Hit X-Cross Constellation rhythmic micro-jolts (0.25s -> 1.25s, 0.10s per thrust)
        for (int i = 0; i < 10; i++) {
            float beatT = 0.25F + i * 0.10F;
            float dt = elapsedSec - beatT;
            if (dt >= 0.0F && dt <= 0.085F) {
                float u = dt / 0.085F;
                float amp = (0.42F + 0.03F * i) * (float) Math.exp(-6.2D * u);
                float armSign = (i < 5) ? 1.0F : -1.0F;
                pitch += amp * 0.65F * Mth.sin(dt * 165.0F);
                yaw += armSign * amp * 0.55F * Mth.cos(dt * 145.0F);
                roll += armSign * amp * 0.85F * Mth.sin(dt * 155.0F);
            }
        }

        // Elastic pullback starlight convergence tremor (1.25s -> 1.40s)
        if (elapsedSec >= 1.25F && elapsedSec < 1.40F) {
            float u = Mth.clamp((elapsedSec - 1.25F) / 0.15F, 0.0F, 1.0F);
            float amp = 0.36F * u;
            pitch += amp * Mth.sin(elapsedSec * 120.0F);
            yaw += amp * 0.50F * Mth.cos(elapsedSec * 108.0F);
        }

        // Hit 11 7-Color Prismatic Helical Piercing Finale breakthrough jolt (1.40s -> 1.98s)
        if (elapsedSec >= 1.40F && elapsedSec <= 1.98F) {
            float t = Mth.clamp((elapsedSec - 1.40F) / 0.58F, 0.0F, 1.0F);
            float amp = 2.65F * (float) Math.exp(-4.6D * t);
            pitch += amp * 0.78F * Mth.sin(elapsedSec * 142.0F + 0.35F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 128.0F);
            roll += amp * 1.05F * Mth.cos(elapsedSec * 150.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeCaliburWrathScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.22F || elapsedSec > 1.22F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Skyward Excalibur 2H invocation resonance hum (0.22s -> 0.50s)
        if (elapsedSec <= 0.50F) {
            float u = Mth.clamp((elapsedSec - 0.22F) / 0.28F, 0.0F, 1.0F);
            float amp = 0.34F * u;
            pitch += amp * Mth.sin(elapsedSec * 98.0F);
            yaw += amp * 0.48F * Mth.cos(elapsedSec * 86.0F);
        }

        // Overhead vertical cleave impact & 26m Golden Crescent Wave quake (0.54s -> 1.20s)
        if (elapsedSec >= 0.54F && elapsedSec <= 1.20F) {
            float t = Mth.clamp((elapsedSec - 0.54F) / 0.66F, 0.0F, 1.0F);
            float amp = 2.55F * (float) Math.exp(-4.4D * t);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 124.0F + 0.25F);
            yaw += amp * 0.52F * Mth.cos(elapsedSec * 112.0F);
            roll += amp * 0.68F * Mth.cos(elapsedSec * 134.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeArOverdriveScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.18F || elapsedSec > 0.94F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Augma earpiece digital telemetry lock-on buzz (0.18s -> 0.40s)
        if (elapsedSec <= 0.40F) {
            float u = Mth.clamp((elapsedSec - 0.18F) / 0.22F, 0.0F, 1.0F);
            float amp = 0.22F * u;
            pitch += amp * Mth.sin(elapsedSec * 145.0F);
            yaw += amp * 0.55F * Mth.cos(elapsedSec * 132.0F);
        }

        // Overdrive radial sonic shockwave ignition pulse (0.46s -> 0.92s)
        if (elapsedSec >= 0.46F && elapsedSec <= 0.92F) {
            float t = Mth.clamp((elapsedSec - 0.46F) / 0.46F, 0.0F, 1.0F);
            float amp = 1.65F * (float) Math.exp(-5.0D * t);
            pitch += amp * 0.72F * Mth.sin(elapsedSec * 156.0F + 0.30F);
            yaw += amp * 0.64F * Mth.cos(elapsedSec * 142.0F);
            roll += amp * 0.58F * Mth.cos(elapsedSec * 164.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeEtherealShiftScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.45F || elapsedSec > 1.12F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Stroke 1 Top-Right -> Bottom-Left internal phase solidification impulse (0.46s -> 0.64s)
        if (elapsedSec >= 0.46F && elapsedSec <= 0.64F) {
            float u = Mth.clamp((elapsedSec - 0.46F) / 0.18F, 0.0F, 1.0F);
            float amp = 1.85F * (float) Math.exp(-5.0D * u);
            pitch += amp * 0.76F * Mth.sin(elapsedSec * 138.0F);
            yaw += amp * 0.68F * Mth.cos(elapsedSec * 124.0F);
            roll += amp * 0.96F * Mth.sin(elapsedSec * 144.0F);
        }

        // Stroke 2 Bottom-Left -> Top-Right Cross-Rift solidification shockwave (0.76s -> 1.08s)
        if (elapsedSec >= 0.76F && elapsedSec <= 1.08F) {
            float u = Mth.clamp((elapsedSec - 0.76F) / 0.32F, 0.0F, 1.0F);
            float amp = 3.15F * (float) Math.exp(-4.4D * u);
            pitch += amp * 0.84F * Mth.sin(elapsedSec * 148.0F + 0.40F);
            yaw += amp * 0.74F * Mth.cos(elapsedSec * 132.0F);
            roll += amp * 1.10F * Mth.cos(elapsedSec * 156.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeCycloneScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.30F || elapsedSec > 1.54F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Heavy centrifugal emerald claymore spin bank during 3-revolution 1080-deg whirlwind (0.30s -> 1.15s)
        if (elapsedSec <= 1.15F) {
            float spinU = Mth.clamp((elapsedSec - 0.30F) / 0.85F, 0.0F, 1.0F);
            float env = Mth.sin(spinU * Mth.PI);
            roll += 1.35F * env * Mth.sin((elapsedSec - 0.30F) * 18.0F);
            pitch += 0.45F * env * Mth.cos((elapsedSec - 0.30F) * 24.0F);
        }

        // Hit 1 (0.55s) & Hit 2 (0.80s) heavy greatsword ground-gouge impact jolts
        final float[] hitBeats = {0.55F, 0.80F};
        for (int i = 0; i < hitBeats.length; i++) {
            float dt = elapsedSec - hitBeats[i];
            if (dt >= 0.0F && dt <= 0.20F) {
                float u = dt / 0.20F;
                float amp = (1.50F + 0.40F * i) * (float) Math.exp(-5.0D * u);
                pitch += amp * 0.78F * Mth.sin(dt * 140.0F);
                yaw += amp * 0.72F * Mth.cos(dt * 126.0F);
                roll += amp * 1.02F * Mth.sin(dt * 148.0F);
            }
        }

        // Hit 3 (1.05s -> 1.52s): Gale Finisher earth-rending shockwave blast
        if (elapsedSec >= 1.05F && elapsedSec <= 1.52F) {
            float u = Mth.clamp((elapsedSec - 1.05F) / 0.47F, 0.0F, 1.0F);
            float amp = 3.10F * (float) Math.exp(-4.2D * u);
            pitch += amp * 0.88F * Mth.sin(elapsedSec * 142.0F + 0.30F);
            yaw += amp * 0.76F * Mth.cos(elapsedSec * 128.0F);
            roll += amp * 1.15F * Mth.cos(elapsedSec * 150.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    public static float[] computeBlazingSpinScreenshakeOffsets(float elapsedSec) {
        if (elapsedSec < 0.58F || elapsedSec > 1.84F) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;

        // Slam 1 (0.60s) & Slam 2 (0.95s): Heavy earth-cracking vertical molten fire-wheel ground slams
        final float[] slamBeats = {0.60F, 0.95F};
        final float[] slamAmps = {1.85F, 2.35F};
        for (int i = 0; i < slamBeats.length; i++) {
            float dt = elapsedSec - slamBeats[i];
            if (dt >= 0.0F && dt <= 0.28F) {
                float u = dt / 0.28F;
                float amp = slamAmps[i] * (float) Math.exp(-4.6D * u);
                pitch += amp * 1.02F * Mth.sin(dt * 136.0F + 0.25F);
                yaw += amp * 0.58F * Mth.cos(dt * 118.0F);
                roll += amp * 0.90F * Mth.sin(dt * 142.0F);
            }
        }

        // Slam 3 (1.30s -> 1.82s): Inferno Nova Finisher colossal seismic earthquake
        if (elapsedSec >= 1.30F && elapsedSec <= 1.82F) {
            float u = Mth.clamp((elapsedSec - 1.30F) / 0.52F, 0.0F, 1.0F);
            float amp = 3.55F * (float) Math.exp(-3.9D * u);
            pitch += amp * 1.05F * Mth.sin(elapsedSec * 132.0F + 0.40F);
            yaw += amp * 0.72F * Mth.cos(elapsedSec * 114.0F);
            roll += amp * 1.12F * Mth.cos(elapsedSec * 144.0F);
        }

        return new float[]{pitch, yaw, roll};
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            clearLevelEffects();
        }
    }

    public static boolean isVorpalStrikeId(@Nullable String skillId) {
        return "vorpal_strike".equals(skillId) || "crimson_vorpal_strike".equals(skillId);
    }

    /** Skills rendered exclusively by bespoke 3D VFX renderers without duplicate MultiLayeredSlashRibbon overlays. */
    public static boolean usesDedicatedOneHandedVfx(@Nullable String skillId) {
        if (skillId == null) return false;
        if (WeaponFamilySkillFeedback.isHandled(skillId)) return true;
        return switch (skillId) {
            case "slant", "vertical_arc", "horizontal_arc", "savage_fulcrum",
                    "horizontal_square", "vertical_square", "sonic_leap", "crimson_sonic_leap",
                    "vorpal_strike", "crimson_vorpal_strike", "incarnation_vorpal_strike",
                    "rage_spike", "deadly_sins",
                    "snake_bite", "sharp_nail", "howling_octave",
                    "meteor_break", "nova_ascension", "mothers_rosario",
                    "ethereal_shift", "cyclone", "blazing_spin",
                    "calibur_wrath", "ar_overdrive",
                    "night_sky_enhance", "night_sky_recollection",
                    "blue_rose_enhance", "blue_rose_recollection",
                    "red_rose_enhance", "red_rose_recollection",
                    "fragrant_olive_enhance", "fragrant_olive_recollection",
                    "time_piercing_enhance", "time_piercing_recollection",
                    "heaven_piercing_enhance", "heaven_piercing_recollection",
                    "object_eraser_authority",
                    "twin_winged_blades", "starburst_stream", "the_eclipse",
                    "double_circular" -> true;
            default -> false;
        };
    }

    /** Returns true only for legacy/custom skills that do NOT have bespoke 3D VFX in SaoSkillSpecialVfxRenderer or SaoWeaponFamilyVfxRenderer. */
    public static boolean shouldRecordLegacySlashRibbon(@Nullable String activeId) {
        if (activeId == null) return false;
        return !usesDedicatedOneHandedVfx(activeId);
    }

    /** Prevents every-tick ghost-clone stacking on stationary casts and skills that already schedule timed mirages. */
    public static boolean shouldCaptureFallbackEveryTickAfterimage(@Nullable String activeId) {
        if (activeId == null) return false;
        return !usesDedicatedOneHandedVfx(activeId);
    }

    public static boolean isHeavyGroundSlamSkill(@Nullable String skillId) {
        if (skillId == null) return false;
        if (WeaponFamilySkillFeedback.isGroundSlamSkill(skillId)) return true;
        return switch (skillId) {
            case "meteor_break", "hurricane", "raging_storm", "whirlwind" -> true;
            default -> false;
        };
    }

    public static boolean isAnyVorpalStrikeId(@Nullable String skillId) {
        return "vorpal_strike".equals(skillId)
                || "crimson_vorpal_strike".equals(skillId)
                || "incarnation_vorpal_strike".equals(skillId);
    }

    public static boolean isAnySwordSkillCastActiveNear(double x, double y, double z, double maxDist) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        double maxDistSq = maxDist * maxDist;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, ClientSkillState> entry : STATES.entrySet()) {
            ClientSkillState st = entry.getValue();
            if (st != null && st.isActive() && st.definition != null) {
                LivingEntity p = findCaster(mc.level, entry.getKey());
                if (p != null && p.distanceToSqr(x, y, z) <= maxDistSq) {
                    return true;
                }
            }
        }
        for (Map.Entry<UUID, Long> entry : RECENT_SKILL_END_MS.entrySet()) {
            if (now - entry.getValue() <= 1200L) {
                LivingEntity p = findCaster(mc.level, entry.getKey());
                if (p != null && p.distanceToSqr(x, y, z) <= maxDistSq) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isAnyVorpalCastActiveNear(double x, double y, double z, double maxDist) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        double maxDistSq = maxDist * maxDist;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, ClientSkillState> entry : STATES.entrySet()) {
            ClientSkillState st = entry.getValue();
            if (st != null && st.isActive() && st.definition != null
                    && !isHeavyGroundSlamSkill(st.definition.id())
                    && (isAnyVorpalStrikeId(st.definition.id())
                            || usesDedicatedOneHandedVfx(st.definition.id()))) {
                LivingEntity p = findCaster(mc.level, entry.getKey());
                if (p != null && p.distanceToSqr(x, y, z) <= maxDistSq) {
                    return true;
                }
            }
        }
        for (Map.Entry<UUID, Long> entry : RECENT_VORPAL_END_MS.entrySet()) {
            if (now - entry.getValue() <= 1500L) {
                LivingEntity p = findCaster(mc.level, entry.getKey());
                if (p != null && p.distanceToSqr(x, y, z) <= maxDistSq) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isActiveSpinning(@Nullable ClientSkillState state) {
        return state != null && state.definition != null
                && state.phase == SkillPhase.ACTIVE_MOTION
                && state.definition.trajectory().spinYawPerTick() != 0.0F
                && !"horizontal_square".equals(state.definition.id());
    }

    public static void enforceActiveSkillModelFacing(@Nullable LivingEntity player, @Nullable ClientSkillState state,
                                                     @Nullable LivingEntityPatch<?> existingPatch, boolean snapOld) {
        if (player == null || state == null || !state.isActive()) return;
        if (!state.hasLockedYaw && !state.hasModelYaw) return;

        if (!state.hasLockedYaw && state.definition != null) {
            String activeId = state.definition.id();
            if (state.phase == SkillPhase.PRE_MOTION && "night_sky_recollection".equals(activeId)) {
                float liveYaw = Mth.wrapDegrees(player.getYRot());
                state.modelYaw = liveYaw;
                state.hasModelYaw = true;
                Vec3 liveDir = Vec3.directionFromRotation(0.0F, liveYaw);
                state.direction = liveDir.lengthSqr() > 1.0E-4D ? liveDir.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
            }
        }

        float targetYaw = state.hasLockedYaw ? state.lockedYaw : state.modelYaw;
        if (state.hasLockedYaw) {
            player.setYRot(targetYaw);
            if (snapOld) {
                player.yRotO = targetYaw;
            }
        }
        player.yBodyRot = targetYaw;
        player.yHeadRot = targetYaw;
        if (snapOld) {
            player.yBodyRotO = targetYaw;
            player.yHeadRotO = targetYaw;
        }
        if (player instanceof Player && EpicFightWoMBridge.isEpicFightLoaded()) {
            try {
                PlayerPatch<?> patch = (existingPatch instanceof PlayerPatch<?> p)
                        ? p
                        : EpicFightCapabilities.getEntityPatch(player, PlayerPatch.class);
                if (patch != null) {
                    if (snapOld) {
                        patch.setYRotO(targetYaw);
                        if (patch instanceof AbstractClientPlayerPatch<?> acp) {
                            acp.modelYRotO2 = targetYaw;
                        }
                    }
                    patch.setModelYRot(targetYaw, false);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void releaseVorpalLockedFacing(@Nullable LivingEntity player) {
        if (!(player instanceof Player) || !EpicFightWoMBridge.isEpicFightLoaded()) return;
        try {
            PlayerPatch<?> patch = EpicFightCapabilities.getEntityPatch(player, PlayerPatch.class);
            if (patch != null) {
                patch.disableModelYRot(false);
            }
        } catch (Throwable ignored) {}
    }

    public static void clearAll() {
        clearLevelEffects();
        SELECTED_INDEX_BY_WEAPON.clear();
        CLIENT_COOLDOWNS.clear();
        clientNoCooldown = false;
        SaoSkillSpecialVfxRenderer.clear();
        WeaponGlowRenderer.clear();
    }

    private static void clearLevelEffects() {
        COMPANIONS.clear();
        STATES.clear();
        RECENT_VORPAL_END_MS.clear();
        RECENT_SKILL_END_MS.clear();
        LAST_EF_ATTACKING.clear();
        NORMAL_SWING_COUNTER.clear();
        MultiLayeredSlashRibbonRenderer.clear();
        AfterimageRenderer.clear();
        SaoPolygonShardManager.clear();
    }

    private static Vec3 computeWeaponBladePoint(LivingEntity player, InteractionHand hand, double along, Vec3 fallback) {
        Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, hand, 1.0F);
        if (endpoints != null) {
            return endpoints[0].lerp(endpoints[1], along);
        }
        return fallback;
    }

    private static Vec3 computeApproxBladeWorldPos(LivingEntity player, ClientSkillState state) {
        Vec3[] endpoints = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        if (endpoints != null) {
            return endpoints[0].lerp(endpoints[1], 0.72D);
        }

        Vec3 forward = new Vec3(state.direction.x, 0.0D, state.direction.z);
        if (forward.lengthSqr() < 1.0E-4D) {
            Vec3 look = player.getLookAngle();
            forward = new Vec3(look.x, 0.0D, look.z);
        }
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);

        return switch (state.definition.poseType()) {
            case LOW_STANCE_HIP_DRAW, IAI_SCABBARD_STANCE -> player.position()
                    .add(right.scale(0.55D)).add(0.0D, 0.85D, 0.0D).subtract(forward.scale(0.35D));
            case CHEST_CROSS_GUARD, DUAL_BLADE_CROSS_STANCE, SHIELD_GUARD_BASH, SHIELD_BASTION_SLAM,
                 CARDINAL_CONSOLE_SLASH, CROSS_BLOCK_GUARD, MARTIAL_SWORD_COMBO,
                 GREATSWORD_CYCLONE_SPIN, SCYTHE_GRIM_SWEEP -> player.position()
                    .add(forward.scale(0.45D)).add(0.0D, 1.25D, 0.0D);
            case RAPIER_THRUST_STANCE, DAGGER_REVERSE_GRIP, SOLAR_BEAM_THRUST, AERIAL_METEOR_DIVE,
                 BACK_CROUCH_THRUST, SPEAR_TUCK_CHARGE -> player.position()
                    .add(forward.scale(0.95D)).add(right.scale(0.35D)).add(0.0D, 1.20D, 0.0D);
            case OVERHEAD_CLEAVE_STANCE, GREATSWORD_OVERHEAD_HEAVE, AXE_BRUTAL_HEAVE, HAMMER_SKY_CRUSH -> player.position()
                    .add(0.0D, 2.05D, 0.0D).subtract(forward.scale(0.15D));
            case DIVINE_VERTICAL_RAISE, TWIN_WINGED_DIVINE -> player.position()
                    .add(0.0D, 2.15D, 0.0D).add(forward.scale(0.35D));
            case DIVINE_GROUND_PLUNGE -> player.position()
                    .add(forward.scale(0.75D)).add(0.0D, 0.35D, 0.0D);
        };
    }

    private static void captureDeadlySinsMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (elapsedSec >= 1.42F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.12F || elapsedSec > 1.40F) return;

        final float[] pulseTimes = {0.14F, 0.42F, 0.72F, 1.02F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 3);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 targetFeet = resolveDeadlySinsTargetFeet(player, state, forward);
                Vec3 targetCenter = targetFeet.add(0.0D, 1.15D, 0.0D);
                Vec3 basePos = player.position();

                Vec3 phantomPos = switch (p) {
                    case 0 -> basePos.add(right.scale(-0.95D)).add(forward.scale(0.35D));
                    case 1 -> basePos.add(right.scale(1.05D)).add(forward.scale(0.55D));
                    case 2 -> targetFeet.add(right.scale(-1.25D)).add(forward.scale(0.45D));
                    default -> targetFeet.add(right.scale(1.15D)).subtract(forward.scale(0.65D));
                };

                Vec3 aim = targetCenter.subtract(phantomPos.add(0.0D, 1.15D, 0.0D));
                float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-aim.x, aim.z) * (180.0D / Math.PI)));
                float aimPitch = (float) -Math.toDegrees(Mth.atan2(aim.y, Math.max(1.0E-4D, aim.horizontalDistance())));
                int col = (p % 2 == 0) ? 0xDC143C : 0xFF1A4B;
                AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, aimYaw, aimPitch, col, 0.72F, 260L);
                break;
            }
        }
    }

    private static Vec3 resolveDeadlySinsTargetFeet(LivingEntity player, ClientSkillState state, Vec3 forward) {
        Entity target = player.level().getEntity(state.targetEntityId);
        return target != null && target.isAlive() ? target.position()
                : player.position().add(forward.scale(2.05D));
    }

    private static Vec3[] computeSavageFulcrumDigit4Points(LivingEntity player, ClientSkillState state) {
        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, aimYaw);
        if (forward.lengthSqr() < 1.0E-4D) forward = new Vec3(0.0D, 0.0D, 1.0D);
        else forward = forward.normalize();
        Vec3[] nodes = com.saofulldive.client.renderer.effect.OneHandedSkillGeometry.numeralFour(player.position(), forward);
        if (player.getMainArm() == HumanoidArm.LEFT) {
            Vec3 right = forward.cross(new Vec3(0,1,0)).normalize();
            for (int i = 0; i < nodes.length; i++) {
                nodes[i] = nodes[i].subtract(right.scale(2.0D * nodes[i].subtract(player.position()).dot(right)));
            }
        }
        return nodes;
    }

    private static void spawnSavageFulcrumDigitMotes(LivingEntity player, ClientSkillState state, float totalTick) {
        Vec3[] pts = computeSavageFulcrumDigit4Points(player, state);
        Vec3 pTop = pts[0], pLeft = pts[1], pRight = pts[2], pVTop = pts[0], pVBot = pts[3];

        if (totalTick >= 4.0F && totalTick <= 9.0F) {
            float prevU = Mth.clamp((totalTick - 5.0F) / 5.0F, 0.0F, 1.0F);
            float curU = Mth.clamp((totalTick - 4.0F) / 5.0F, 0.0F, 1.0F);
            spawnChainAlongSegment(pRight.lerp(pLeft, prevU), pRight.lerp(pLeft, curU), 0.05D);
        }
        if (totalTick >= 9.0F && totalTick <= 14.0F) {
            float prevU = Mth.clamp((totalTick - 10.0F) / 5.0F, 0.0F, 1.0F);
            float curU = Mth.clamp((totalTick - 9.0F) / 5.0F, 0.0F, 1.0F);
            spawnChainAlongSegment(pLeft.lerp(pTop, prevU), pLeft.lerp(pTop, curU), 0.05D);
        }
        if (totalTick >= 14.0F && totalTick <= 21.0F) {
            float prevU = Mth.clamp((totalTick - 15.0F) / 7.0F, 0.0F, 1.0F);
            float curU = Mth.clamp((totalTick - 14.0F) / 7.0F, 0.0F, 1.0F);
            spawnChainAlongSegment(pVTop.lerp(pVBot, prevU), pVTop.lerp(pVBot, curU), 0.05D);
        }
        // Subtle crisp starlight shimmer along already-retained strokes
        if (totalTick >= 9.0F) {
            SaoPolygonShardManager.spawnStarDustMote(pRight.lerp(pLeft, RNG.nextDouble()), RNG.nextBoolean() ? 0x00FFFF : 0x80FFFF, 0.9F, 6);
        }
        if (totalTick >= 14.0F) {
            SaoPolygonShardManager.spawnStarDustMote(pLeft.lerp(pTop, RNG.nextDouble()), RNG.nextBoolean() ? 0x00FFFF : 0x80FFFF, 0.9F, 6);
        }
        if (totalTick >= 21.0F) {
            SaoPolygonShardManager.spawnStarDustMote(pVTop.lerp(pVBot, RNG.nextDouble()), RNG.nextBoolean() ? 0x00FFFF : 0x80FFFF, 0.9F, 6);
        }
    }

    private static void spawnChainAlongSegment(Vec3 from, Vec3 to, double stepMeters) {
        double dist = from.distanceTo(to);
        if (dist < 1.0E-4D) return;
        int steps = Math.max(1, (int) Math.ceil(dist / stepMeters));
        for (int i = 0; i <= steps; i++) {
            double u = (double) i / (double) steps;
            Vec3 pos = from.lerp(to, u);
            int col = (i % 3 == 0) ? 0x80FFFF : 0x00FFFF;
            SaoPolygonShardManager.spawnStarDustMote(pos, col, 0.95F, 6);
        }
    }

    private static void spawnSavageFulcrumDigitShatter(LivingEntity player, ClientSkillState state) {
        Vec3[] pts = computeSavageFulcrumDigit4Points(player, state);
        Vec3 pTop = pts[0], pLeft = pts[1], pRight = pts[2], pVTop = pts[0], pVBot = pts[3];
        for (int i = 0; i < 40; i++) {
            Vec3 pos;
            if (i < 14) {
                pos = pRight.lerp(pLeft, i / 13.0D);
            } else if (i < 27) {
                pos = pLeft.lerp(pTop, (i - 14) / 12.0D);
            } else {
                pos = pVTop.lerp(pVBot, (i - 27) / 12.0D);
            }
            int col = (i % 2 == 0) ? 0x00FFFF : 0x80FFFF;
            SaoPolygonShardManager.spawnRibbonShatter(pos, col, 1.15F);
        }
    }

    private static void spawnDeadlySinsCageDetonation(LivingEntity player, ClientSkillState state) {
        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, aimYaw);
        if (fwd.lengthSqr() < 1.0E-4D) fwd = new Vec3(0.0D, 0.0D, 1.0D);
        else fwd = fwd.normalize();
        Vec3 targetCenter = resolveDeadlySinsTargetFeet(player, state, fwd).add(0.0D, 1.20D, 0.0D);

        if (ModList.get().isLoaded("lodestone")) {
            try {
                ScreenshakeHandler.addScreenshake(
                        ScreenshakeBuilder.create()
                                .setDuration(10)
                                .setStrength(0.76F, 0.0F)
                                .setEasing(Easing.EXPO_OUT)
                                .placedAt(targetCenter, 24.0F)
                                .build()
                );
            } catch (Throwable ignored) {}
        }
        if (player.level() instanceof ClientLevel cl) {
            SaoLodestoneFx.spawnImpactBurst(cl, targetCenter, 0xFFF0F3, 0xDC143C, 22, 0.24F);
            SaoLodestoneFx.spawnActivationStarFlare(cl, targetCenter, 0xFFFFFF, 0xDC143C);
        }
        com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(targetCenter, 0.65F, 280L);
        com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.68F, -0.38F, 0.36F, 210L);

        for (int i = 0; i < 32; i++) {
            double theta = RNG.nextDouble() * Math.PI * 2.0D;
            double phi = (RNG.nextDouble() - 0.35D) * Math.PI;
            double rad = 0.25D + RNG.nextDouble() * 1.15D;
            Vec3 pos = targetCenter.add(
                    Math.cos(theta) * Math.cos(phi) * rad,
                    Math.sin(phi) * rad * 0.85D,
                    Math.sin(theta) * Math.cos(phi) * rad
            );
            double speed = 0.22D + RNG.nextDouble() * 0.28D;
            Vec3 vel = new Vec3(
                    Math.cos(theta) * Math.cos(phi) * speed,
                    Math.sin(phi) * speed + 0.05D,
                    Math.sin(theta) * Math.cos(phi) * speed
            );
            int col = (i % 5 == 0) ? 0xFFFFFF : ((i % 2 == 0) ? 0xFF1A4B : 0xDC143C);
            float fullSizeMeters = 0.12F + RNG.nextFloat() * 0.06F;
            SaoPolygonShardManager.spawnDiamondCrystalShard(pos, vel, col, fullSizeMeters);
        }
    }

    private static void spawnTwinWingLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state) {
        if (level == null || player == null || state == null) return;
        float elapsedSec = state.getRealtimeElapsedSeconds(0.0F);
        if (elapsedSec < 0.0F || elapsedSec > 3.48F) return;

        float aimYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, aimYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 basePos = player.position();
        Vec3 vortexCenter = basePos.add(forward.scale(2.8D));
        Vec3 rSword = computeWeaponBladePoint(player, InteractionHand.MAIN_HAND, 0.62D,
                basePos.add(0.0D, 1.25D, 0.0D).add(right.scale(0.55D)).add(forward.scale(0.45D)));
        Vec3 lSword = computeWeaponBladePoint(player, InteractionHand.OFF_HAND, 0.62D,
                basePos.add(0.0D, 1.25D, 0.0D).add(right.scale(-0.55D)).add(forward.scale(0.45D)));

        if (elapsedSec >= 2.38F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            Vec3 burstPos = vortexCenter.add(0.0D, 1.08D, 0.0D);
            SaoLodestoneFx.triggerTieredScreenshake(burstPos, 4, 32.0F);
            SaoLodestoneFx.spawnImpactBurst(level, burstPos, 0xFFD700, 0x40C4FF, 28, 0.26F);
            SaoLodestoneFx.spawnActivationStarFlare(level, burstPos, 0xFFFFFF, 0xFFD700);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "cataclysm:amethyst_crash",
                    burstPos.x, burstPos.y, burstPos.z, 0.0D, 0.0D, 0.0D);
            // 24 SAO diamond crystal & golden starlight polygon shards radiating from Hit 17 convergence
            final int[] shardPalette = {0xFFFFFF, 0xFFD700, 0xB026FF, 0x40C4FF, 0xFFB6C1, 0x34D399};
            for (int s = 0; s < 24; s++) {
                double th = (Math.PI * 2.0D * s) / 24.0D + RNG.nextDouble() * 0.25D;
                double ph = (RNG.nextDouble() - 0.35D) * Math.PI * 0.65D;
                double spd = 0.22D + RNG.nextDouble() * 0.26D;
                Vec3 vel = new Vec3(
                        Math.cos(th) * Math.cos(ph) * spd,
                        Math.sin(ph) * spd + 0.08D,
                        Math.sin(th) * Math.cos(ph) * spd
                );
                SaoPolygonShardManager.spawnDiamondCrystalShard(burstPos, vel, shardPalette[s % shardPalette.length], 0.11F + RNG.nextFloat() * 0.06F);
            }
        }
        float eugeoLocalPre = elapsedSec - EugeoSpiritRenderer.START_SEC;
        if (eugeoLocalPre >= 0.43F && eugeoLocalPre <= EugeoSpiritRenderer.DURATION_SEC && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            boolean leftHanded = player.getMainArm() == HumanoidArm.LEFT;
            Vec3 eugeoBase = EugeoSpiritRenderer.computeWorldPosition(basePos, forward, right, eugeoLocalPre, leftHanded);
            Vec3 tipPos = eugeoBase.add(forward.scale(1.45D)).add(0.0D, 1.12D, 0.0D);
            for (int s = 0; s < 8; s++) {
                double ang = (Math.PI * 2.0D * s) / 8.0D;
                Vec3 vel = forward.scale(0.24D).add(right.scale(Math.cos(ang) * 0.14D)).add(0.0D, Math.sin(ang) * 0.14D + 0.05D, 0.0D);
                SaoPolygonShardManager.spawnDiamondCrystalShard(tipPos, vel, (s % 2 == 0) ? 0xE8FAFF : 0x40E0FF, 0.095F);
            }
        }

        if (!ModList.get().isLoaded("lodestone")) return;
        try {
            final Color royalViolet = new Color(0xD580FF);
            final Color deepPurple = new Color(0x7A00FF);
            final Color iceCyan = new Color(0x40E0FF);
            final Color frostBlue = new Color(0x0077FF);
            final Color starGold = new Color(0xFFD700);
            // Multi-colored Underworld prayer star palette (Gold, Asuna Rose, Sinon Aqua, Leafa Emerald, Violet)
            final Color[] prayerPalette = {
                    starGold, new Color(0xFFB6C1), new Color(0x38BDF8), new Color(0x34D399), royalViolet
            };

            // 1. Underworld Prayer Stars streaming from Starry Sky Canopy into Night Sky Sword & Blue Rose frost motes (0.00s -> 2.34s)
            if (elapsedSec <= 2.34F) {
                for (int i = 0; i < 3; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 3.2D + RNG.nextDouble() * 3.8D;
                    double y = 3.4D + RNG.nextDouble() * 4.2D;
                    Vec3 start = basePos.add(Math.cos(ang) * rad, y, Math.sin(ang) * rad);
                    Vec3 vel = rSword.subtract(start).normalize().scale(0.38D + RNG.nextDouble() * 0.16D);
                    Color pCol = prayerPalette[(player.tickCount + i) % prayerPalette.length];
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.TWINKLE_PARTICLE)
                            .setColorData(ColorParticleData.create(pCol, deepPurple).build())
                            .setScaleData(GenericParticleData.create(0.11F, 0.015F).build())
                            .setTransparencyData(GenericParticleData.create(0.92F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(0.24F).build())
                            .setMotion(vel)
                            .setLifetime(11)
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, start.x, start.y, start.z);
                }
                for (int i = 0; i < 2; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 2.0D + RNG.nextDouble() * 1.4D;
                    double y = 0.25D + RNG.nextDouble() * 1.3D;
                    Vec3 start = basePos.add(Math.cos(ang) * rad, y, Math.sin(ang) * rad);
                    Vec3 vel = lSword.subtract(start).normalize().scale(0.28D + RNG.nextDouble() * 0.12D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.SPARKLE_PARTICLE : LodestoneParticleTypes.TWINKLE_PARTICLE)
                            .setColorData(ColorParticleData.create(iceCyan, frostBlue).build())
                            .setScaleData(GenericParticleData.create(0.095F, 0.015F).build())
                            .setTransparencyData(GenericParticleData.create(0.88F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(-0.22F).build())
                            .setMotion(vel)
                            .setLifetime(10)
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, start.x, start.y, start.z);
                }
            }

            // 2. Hit 17 Star King's Embrace — Ascending Prayer Starlight & Blue Rose Crystal Petals (2.38s -> 3.35s)
            if (elapsedSec >= 2.38F && elapsedSec <= 3.35F) {
                for (int i = 0; i < 3; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.5D + RNG.nextDouble() * 2.8D;
                    Vec3 p = vortexCenter.add(Math.cos(ang) * rad, 0.45D + RNG.nextDouble() * 1.8D, Math.sin(ang) * rad);
                    Color pCol = (i == 0) ? iceCyan : prayerPalette[(player.tickCount + i) % prayerPalette.length];
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.SPARKLE_PARTICLE : LodestoneParticleTypes.STAR_PARTICLE)
                            .setColorData(ColorParticleData.create(pCol, i == 0 ? frostBlue : deepPurple).build())
                            .setScaleData(GenericParticleData.create(0.125F, 0.015F).build())
                            .setTransparencyData(GenericParticleData.create(0.92F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(0.24F).build())
                            .setMotion(0.0D, 0.08D + RNG.nextDouble() * 0.08D, 0.0D)
                            .setLifetime(10)
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
                for (int i = 0; i < 3; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.40D + RNG.nextDouble() * 1.85D;
                    double y = 0.8D + RNG.nextDouble() * 12.5D;
                    Vec3 p = vortexCenter.add(Math.cos(ang) * rad, y, Math.sin(ang) * rad);
                    boolean isGold = (i % 2 == 0);
                    WorldParticleBuilder.create(LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(isGold ? starGold : iceCyan, isGold ? royalViolet : frostBlue).build())
                            .setScaleData(GenericParticleData.create(0.16F, 0.02F).build())
                            .setTransparencyData(GenericParticleData.create(0.92F, 0.0F).build())
                            .setMotion(0.0D, 0.68D + RNG.nextDouble() * 0.45D, 0.0D)
                            .setLifetime(8)
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            }
            // 3. Eugeo Fluctlight Spirit Ambience — Manifestation Swirl, Hit 17 Blue Rose Shards & Farewell Ascension (1.95s -> 3.45s)
            float eugeoLocal = elapsedSec - EugeoSpiritRenderer.START_SEC;
            if (eugeoLocal >= 0.0F && eugeoLocal <= EugeoSpiritRenderer.DURATION_SEC) {
                boolean leftHanded = player.getMainArm() == HumanoidArm.LEFT;
                Vec3 eugeoBase = EugeoSpiritRenderer.computeWorldPosition(basePos, forward, right, eugeoLocal, leftHanded);
                Vec3 eugeoCenter = eugeoBase.add(0.0D, 1.05D, 0.0D);

                if ((state.vfxBeatMask & 2) == 0) {
                    state.vfxBeatMask |= 2;
                    SaoLodestoneFx.spawnActivationStarFlare(level, eugeoCenter, 0xE8FAFF, 0x40E0FF);
                }
                if (eugeoLocal <= 0.34F) {
                    for (int i = 0; i < 2; i++) {
                        double ang = RNG.nextDouble() * Math.PI * 2.0D;
                        double rad = 0.25D + RNG.nextDouble() * 0.42D;
                        Vec3 p = eugeoBase.add(Math.cos(ang) * rad, 0.15D + RNG.nextDouble() * 1.45D, Math.sin(ang) * rad);
                        WorldParticleBuilder.create(LodestoneParticleTypes.SPARKLE_PARTICLE)
                                .setColorData(ColorParticleData.create(iceCyan, frostBlue).build())
                                .setScaleData(GenericParticleData.create(0.085F, 0.012F).build())
                                .setTransparencyData(GenericParticleData.create(0.86F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(0.22F).build())
                                .setMotion(0.0D, 0.06D + RNG.nextDouble() * 0.05D, 0.0D)
                                .setLifetime(11)
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                }
                if (eugeoLocal >= 0.96F) {
                    // "Stay Cool" peaceful skyward ascension motes as Eugeo dissolves into blue rose starlight
                    for (int i = 0; i < 3; i++) {
                        double ang = RNG.nextDouble() * Math.PI * 2.0D;
                        double rad = 0.18D + RNG.nextDouble() * 0.50D;
                        Vec3 p = eugeoBase.add(Math.cos(ang) * rad, 0.25D + RNG.nextDouble() * 1.55D, Math.sin(ang) * rad);
                        WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.SPARKLE_PARTICLE)
                                .setColorData(ColorParticleData.create(i == 0 ? new Color(0xE8FAFF) : iceCyan, frostBlue).build())
                                .setScaleData(GenericParticleData.create(0.090F, 0.012F).build())
                                .setTransparencyData(GenericParticleData.create(0.84F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(0.18F).build())
                                .setMotion((RNG.nextDouble() - 0.5D) * 0.02D, 0.08D + RNG.nextDouble() * 0.07D, (RNG.nextDouble() - 0.5D) * 0.02D)
                                .setLifetime(13)
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void captureStarburstStreamMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (player == null || state == null) return;
        if (elapsedSec >= 1.92F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.64F || elapsedSec > 1.86F) {
            return;
        }

        float[] pulseTimes = {0.64F, 0.90F, 1.14F, 1.36F, 1.58F, 1.76F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.clearMirages(player.getUUID());

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(2.2D));

                Vec3 leftPos = basePos.subtract(right.scale(2.10D)).add(forward.scale(1.10D));
                float leftAimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - leftPos.x), (targetCenter.z - leftPos.z)) * (180.0D / Math.PI)));
                AfterimageRenderer.spawnMiragePhantom(player, leftPos, lockedYaw, leftAimYaw, 0.0F, 0x00FA9A, 0.48F, 250L);

                Vec3 rightPos = basePos.add(right.scale(2.10D)).add(forward.scale(1.10D));
                float rightAimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - rightPos.x), (targetCenter.z - rightPos.z)) * (180.0D / Math.PI)));
                AfterimageRenderer.spawnMiragePhantom(player, rightPos, lockedYaw, rightAimYaw, 0.0F, 0x1E90FF, 0.48F, 250L);

                Vec3 overPos = basePos.subtract(forward.scale(0.85D)).add(0.0D, 1.35D, 0.0D);
                float overAimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - overPos.x), (targetCenter.z - overPos.z)) * (180.0D / Math.PI)));
                int overCol = (p % 2 == 0) ? 0x1E90FF : 0x00FA9A;
                AfterimageRenderer.spawnMiragePhantom(player, overPos, lockedYaw, overAimYaw, 16.0F, overCol, 0.44F, 250L);
                break;
            }
        }
    }

    private static void spawnStarburstLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 2.90F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

        Vec3 focusCenter = player.position().add(forward.scale(2.15D)).add(0.0D, 1.18D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color elucidatorCore = new Color(0x38C6FF);
        final Color elucidatorOuter = new Color(0x1E90FF);
        final Color darkRepulserCore = new Color(0x5EEAD4);
        final Color darkRepulserOuter = new Color(0x00FA9A);
        final Color saoWhite = new Color(0xFFFFFF);

        // Phase 1 Pre-Motion dual-blade gather (Elucidator #1E90FF right + Dark Repulser #00FA9A left)
        if (elapsedSec < 0.14F) {
            Vec3 rightBlade = player.position().add(right.scale(0.55D)).add(forward.scale(0.35D)).add(0.0D, 1.05D, 0.0D);
            Vec3 leftBlade = player.position().subtract(right.scale(0.55D)).add(forward.scale(0.35D)).add(0.0D, 1.05D, 0.0D);
            SaoLodestoneFx.spawnPreMotionBladeGather(level, rightBlade, 0xFFFFFF, 0x1E90FF, 2);
            SaoLodestoneFx.spawnPreMotionBladeGather(level, leftBlade, 0xFFFFFF, 0x00FA9A, 2);
            return;
        }

        // Multi-beat kinetic screenshake pulses + activation star flare at opening beat (zero muddy grey dust)
        float[] beatPulseTimes = {0.14F, 0.38F, 0.64F, 0.94F, 1.14F, 1.44F, 1.74F};
        for (int b = 0; b < beatPulseTimes.length; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= beatPulseTimes[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                if (b == 0) {
                    SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter.subtract(forward.scale(0.95D)), 0xFFFFFF, 0x1E90FF);
                    SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter.subtract(forward.scale(0.95D)).subtract(right.scale(0.35D)), 0xFFFFFF, 0x00FA9A);
                }
                SaoLodestoneFx.triggerTieredScreenshake(focusCenter, 1, 0.28F);
            }
        }

        // Hit 16 Gleam Eyes Simultaneous Overhead Twin Cleave: Tier-4 Screenshake + Dual-Stream Interference Burst + Polygon Shatter
        if (elapsedSec >= 1.95F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.triggerTieredScreenshake(focusCenter, 4, 0.96F);
            SaoLodestoneFx.spawnDualStreamInterferenceBurst(level, focusCenter, forward, right, 0x1E90FF, 0x00FA9A, 34);
            for (int s = 0; s < 32; s++) {
                double ang = (Math.PI * 2.0D * s) / 32.0D + (RNG.nextDouble() - 0.5D) * 0.22D;
                double rad = 0.25D + RNG.nextDouble() * 1.45D;
                Vec3 shardPos = focusCenter.add(right.scale(Math.cos(ang) * rad))
                        .add(0.0D, Math.sin(ang) * rad * 0.72D, 0.0D)
                        .add(forward.scale((RNG.nextDouble() - 0.3D) * 0.85D));
                int shardCol = (s % 2 == 0) ? 0x1E90FF : 0x00FA9A;
                SaoPolygonShardManager.spawnRibbonShatter(shardPos, shardCol, 0.85F + RNG.nextFloat() * 0.45F);
            }
        }

        // Fast Opposing Dual-Blade Sparks during 16-Hit Chain (Elucidator #1E90FF × Dark Repulser #00FA9A)
        if (lodestoneLoaded && elapsedSec >= 0.14F && elapsedSec <= 1.92F) {
            try {
                for (int i = 0; i < 4; i++) {
                    boolean rightBladeSpark = (i % 2 == 0);
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.35D + RNG.nextDouble() * 1.25D;
                    Vec3 p = focusCenter.add(
                            Math.cos(ang) * rad,
                            (RNG.nextDouble() - 0.5D) * 0.95D,
                            Math.sin(ang) * rad
                    );
                    Vec3 vel = forward.scale(0.28D + RNG.nextDouble() * 0.20D)
                            .add(right.scale(Math.cos(ang) * 0.18D))
                            .add(0.0D, (RNG.nextDouble() - 0.5D) * 0.14D, 0.0D);
                    Color startCol = (i < 2) ? saoWhite : (rightBladeSpark ? elucidatorCore : darkRepulserCore);
                    Color endCol = rightBladeSpark ? elucidatorOuter : darkRepulserOuter;
                    WorldParticleBuilder.create(LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(startCol, endCol).build())
                            .setScaleData(GenericParticleData.create(0.11F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.94F, 0.0F).build())
                            .setMotion(vel)
                            .setLifetime(5 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }

        // Post-Motion Zanshin cooling flecks evaporating off both blades during 18-tick rigidity (2.15s..2.85s)
        if (elapsedSec >= 2.15F && elapsedSec <= 2.85F && (player.tickCount % 2 == 0)) {
            Vec3 rTip = player.position().add(forward.scale(1.10D)).add(right.scale(0.22D)).add(0.0D, 0.62D, 0.0D);
            Vec3 lTip = player.position().add(forward.scale(1.10D)).subtract(right.scale(0.22D)).add(0.0D, 0.62D, 0.0D);
            SaoPolygonShardManager.spawnEvaporationMote(rTip, 0x1E90FF);
            SaoPolygonShardManager.spawnEvaporationMote(lTip, 0x00FA9A);
        }
    }

    private static void captureTheEclipseMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (player == null || state == null) return;
        if (elapsedSec >= 2.62F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.34F || elapsedSec > 2.58F) {
            return;
        }

        float[] pulseTimes = {
                0.34F, 0.54F, 0.74F, 0.94F, 1.13F, 1.32F,
                1.51F, 1.70F, 1.89F, 2.08F, 2.27F, 2.46F
        };
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 5);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(2.15D));
                double orbit = p * 0.85D;

                // 5 simultaneous pentagonal MiragePhantom clones encircling the 27-hit Eclipse sphere
                int[] mirageColors = {0xFFD966, 0xC084FC, 0xFFB703, 0xA855F7, (p % 2 == 0) ? 0xFFF3B0 : 0xC084FC};
                for (int m = 0; m < 5; m++) {
                    Vec3 mPos;
                    float pitchOff;
                    if (m < 4) {
                        double ang = orbit + m * (Math.PI * 0.5D);
                        double radX = (m % 2 == 0) ? 1.65D : 1.48D;
                        double radZ = (m % 2 == 0) ? 1.25D : 1.15D;
                        double elev = (m >= 2) ? 0.42D : 0.0D;
                        mPos = targetCenter.add(right.scale(Math.cos(ang) * radX))
                                .add(forward.scale(Math.sin(ang) * radZ))
                                .add(0.0D, elev, 0.0D);
                        pitchOff = (m >= 2) ? 8.0F : 0.0F;
                    } else {
                        mPos = targetCenter.subtract(forward.scale(0.95D))
                                .add(right.scale((p % 2 == 0) ? 0.65D : -0.65D))
                                .add(0.0D, 1.05D, 0.0D);
                        pitchOff = 16.0F;
                    }
                    float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - mPos.x), (targetCenter.z - mPos.z)) * (180.0D / Math.PI)));
                    AfterimageRenderer.spawnMiragePhantom(player, mPos, lockedYaw, aimYaw, pitchOff, mirageColors[m], 0.74F, 330L);
                }
                break;
            }
        }
    }

    private static void spawnTheEclipseLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 4.05F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

        Vec3 focusCenter = player.position().add(forward.scale(2.15D)).add(0.0D, 1.24D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color solarGold = new Color(0xFFD966);
        final Color solarAmber = new Color(0xFF7B00);
        final Color eclipseViolet = new Color(0xC084FC);
        final Color eclipseDeep = new Color(0x5B21B6);

        // Phase 1 Pre-Motion: Solar-Gold (#FFD966) & Umbra-Violet (#A855F7) blade gather during deep crouch coil
        if (elapsedSec < 0.30F) {
            Vec3 rightBlade = player.position().add(right.scale(0.55D)).add(forward.scale(0.32D)).add(0.0D, 1.02D, 0.0D);
            Vec3 leftBlade = player.position().subtract(right.scale(0.55D)).add(forward.scale(0.32D)).add(0.0D, 1.02D, 0.0D);
            SaoLodestoneFx.spawnPreMotionBladeGather(level, rightBlade, 0xFFFDF0, 0xFFD966, 2);
            SaoLodestoneFx.spawnPreMotionBladeGather(level, leftBlade, 0xF3E8FF, 0xA855F7, 2);
            return;
        }

        float[] beatPulseTimes = {0.35F, 0.65F, 0.95F, 1.25F, 1.55F, 1.80F, 2.10F, 2.35F, 2.55F};
        for (int b = 0; b < beatPulseTimes.length; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= beatPulseTimes[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                if (b == 0) {
                    SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter.subtract(forward.scale(0.85D)), 0xFFFDF0, 0xFFD966);
                    SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter.subtract(forward.scale(0.85D)).subtract(right.scale(0.35D)), 0xF3E8FF, 0xA855F7);
                }
                SaoLodestoneFx.triggerTieredScreenshake(focusCenter, 1, 0.30F);
            }
        }

        // Hit 27 Total Eclipse Detonation: Tier-4 Shake + Spherical Nova + 56-Shard Gold-Violet SAO Polygon Rain
        if (elapsedSec >= 2.70F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.triggerTieredScreenshake(focusCenter, 4, 1.25F);
            SaoLodestoneFx.spawnEclipseShatterNova(level, focusCenter, forward, right, 0xFFD966, 0xA855F7, 42);
            for (int s = 0; s < 56; s++) {
                double theta = (Math.PI * 2.0D * s) / 28.0D + (RNG.nextDouble() - 0.5D) * 0.22D;
                double phi = ((s < 28 ? 0.35D : -0.35D) + (RNG.nextDouble() - 0.5D) * 0.70D) * Math.PI * 0.5D;
                double rad = 0.85D + RNG.nextDouble() * 1.55D;
                double cp = Math.cos(phi);
                Vec3 shardPos = focusCenter
                        .add(right.scale(Math.cos(theta) * cp * rad))
                        .add(forward.scale(Math.sin(theta) * cp * rad))
                        .add(0.0D, Math.sin(phi) * rad * 0.85D, 0.0D);
                int shardCol = (s % 2 == 0) ? 0xFFD966 : 0xA855F7;
                SaoPolygonShardManager.spawnRibbonShatter(shardPos, shardCol, 0.92F + RNG.nextFloat() * 0.55F);
            }
        }

        if (lodestoneLoaded && elapsedSec >= 0.30F && elapsedSec <= 2.60F) {
            try {
                for (int i = 0; i < 4; i++) {
                    boolean gold = (i % 2 == 0);
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.55D + RNG.nextDouble() * 1.45D;
                    Vec3 p = focusCenter.add(
                            Math.cos(ang) * rad,
                            (RNG.nextDouble() - 0.45D) * 1.15D,
                            Math.sin(ang) * rad
                    );
                    Vec3 vel = right.scale(-Math.sin(ang) * 0.24D)
                            .add(forward.scale(Math.cos(ang) * 0.24D))
                            .add(0.0D, (RNG.nextDouble() - 0.45D) * 0.14D, 0.0D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(gold ? solarGold : eclipseViolet, gold ? solarAmber : eclipseDeep).build())
                            .setScaleData(GenericParticleData.create(0.11F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.92F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(gold ? 0.24F : -0.24F).build())
                            .setMotion(vel)
                            .setLifetime(6 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }

        // Post-Motion 26-tick (1.30s) Heathcliff vulnerability window: slow solar-gold & umbra-violet blade cooling
        if (elapsedSec >= 2.95F && elapsedSec <= 4.00F && (player.tickCount % 2 == 0)) {
            Vec3 rTip = player.position().add(right.scale(1.15D)).add(forward.scale(0.35D)).add(0.0D, 0.65D, 0.0D);
            Vec3 lTip = player.position().subtract(right.scale(1.15D)).add(forward.scale(0.35D)).add(0.0D, 0.65D, 0.0D);
            SaoPolygonShardManager.spawnEvaporationMote(rTip, 0xFFD966);
            SaoPolygonShardManager.spawnEvaporationMote(lTip, 0xA855F7);
        }
    }

    private static void captureDoubleCircularMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (player == null || state == null) return;
        if (elapsedSec >= 1.16F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.24F || elapsedSec > 1.14F) {
            return;
        }

        float[] pulseTimes = {0.26F, 0.42F, 0.66F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 3);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(1.95D));
                double sideSign = (p % 2 == 0) ? 1.0D : -1.0D;
                Vec3 phantomPos = (p == 0)
                        ? basePos.subtract(forward.scale(0.55D)).add(right.scale(0.45D))
                        : basePos.add(right.scale(sideSign * 0.95D)).add(forward.scale(p == 1 ? 0.25D : 0.55D));
                float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - phantomPos.x), (targetCenter.z - phantomPos.z)) * (180.0D / Math.PI)));
                int col = (p == 2) ? 0xFFB347 : 0xFF7A00;
                AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, aimYaw, 0.0F, col, 0.76F, 300L);
                break;
            }
        }
    }

    private static void spawnDoubleCircularLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.22F || elapsedSec > 1.16F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

        Vec3 focusCenter = player.position().add(forward.scale(1.95D)).add(0.0D, 1.15D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color flameCore = new Color(0xFFF4D2);
        final Color flameGold = new Color(0xFFB347);
        final Color flameOrange = new Color(0xFF7A00);
        final Color flameDeep = new Color(0xD93800);

        // Hit 1 (0.38s): Guard-Break rising orange ring impact burst (pure SAO luminous sparks, zero dust_expansive)
        if (elapsedSec >= 0.38F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter, 0xFFFFFF, 0xFF7A00);

            if (lodestoneLoaded) {
                try {
                    ScreenshakeHandler.addScreenshake(
                            ScreenshakeBuilder.create()
                                    .setDuration(5)
                                    .setStrength(0.42F, 0.0F)
                                    .setEasing(Easing.EXPO_OUT)
                                    .placedAt(focusCenter, 18.0F)
                                    .build()
                    );
                    for (int i = 0; i < 18; i++) {
                        double theta = (Math.PI * 2.0D * i) / 18.0D;
                        Vec3 dir = right.scale(Math.cos(theta))
                                .add(forward.scale(Math.sin(theta)))
                                .add(0.0D, 0.22D + Math.sin(theta) * 0.18D, 0.0D)
                                .normalize();
                        double speed = 0.28D + RNG.nextDouble() * 0.20D;
                        boolean bright = (i % 3 == 0);
                        WorldParticleBuilder.create(bright ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(bright ? flameCore : flameGold, flameOrange).build())
                                .setScaleData(GenericParticleData.create(0.13F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.94F, 0.0F).build())
                                .setMotion(dir.scale(speed))
                                .setLifetime(6 + RNG.nextInt(3))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, focusCenter.x, focusCenter.y, focusCenter.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Hit 2 (0.68s): Counter-Circular Piercing Finisher burst + 20 Diamond Crystal Shards + Distortion + Screenshake
        if (elapsedSec >= 0.68F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter, 0xFFFFFF, 0xFFB347);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(focusCenter, 0.56F, 240L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.52F, -0.28F, 0.28F, 170L);

            for (int i = 0; i < 20; i++) {
                double dist = 0.65D + (i / 20.0D) * 3.40D;
                double theta = RNG.nextDouble() * Math.PI * 2.0D;
                double rad = 0.15D + RNG.nextDouble() * 0.55D;
                Vec3 pos = player.position().add(0.0D, 1.18D, 0.0D)
                        .add(forward.scale(dist))
                        .add(right.scale(Math.cos(theta) * rad))
                        .add(0.0D, Math.sin(theta) * rad * 0.65D, 0.0D);
                Vec3 vel = forward.scale(0.18D + RNG.nextDouble() * 0.22D)
                        .add(right.scale(Math.cos(theta) * 0.14D))
                        .add(0.0D, 0.08D + RNG.nextDouble() * 0.16D, 0.0D);
                int col = (i % 4 == 0) ? 0xFFFFFF : ((i % 2 == 0) ? 0xFFB347 : 0xFF7A00);
                SaoPolygonShardManager.spawnDiamondCrystalShard(pos, vel, col, 0.10F + RNG.nextFloat() * 0.05F);
            }

            if (lodestoneLoaded) {
                try {
                    ScreenshakeHandler.addScreenshake(
                            ScreenshakeBuilder.create()
                                    .setDuration(9)
                                    .setStrength(0.68F, 0.0F)
                                    .setEasing(Easing.EXPO_OUT)
                                    .placedAt(focusCenter, 24.0F)
                                    .build()
                    );
                    for (int i = 0; i < 26; i++) {
                        double theta = (Math.PI * 2.0D * i) / 26.0D + (RNG.nextDouble() - 0.5D) * 0.16D;
                        double elev = (RNG.nextDouble() - 0.45D) * 0.52D;
                        Vec3 dir = right.scale(Math.cos(theta))
                                .add(forward.scale(0.45D + Math.sin(theta) * 0.55D))
                                .add(0.0D, elev, 0.0D)
                                .normalize();
                        double speed = 0.36D + RNG.nextDouble() * 0.28D;
                        boolean star = (i % 4 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? flameCore : flameGold, star ? flameOrange : flameDeep).build())
                                .setScaleData(GenericParticleData.create(0.14F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.95F, 0.0F).build())
                                .setMotion(dir.scale(speed))
                                .setLifetime(7 + RNG.nextInt(3))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, focusCenter.x, focusCenter.y, focusCenter.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Continuous swirling orange-amber flame sparks orbiting the Double Circular spin zone
        if (lodestoneLoaded && elapsedSec >= 0.22F && elapsedSec <= 0.92F) {
            try {
                for (int i = 0; i < 4; i++) {
                    boolean gold = (i % 2 == 0);
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.55D + RNG.nextDouble() * 1.45D;
                    Vec3 p = focusCenter.add(
                            Math.cos(ang) * rad,
                            (RNG.nextDouble() - 0.45D) * 0.90D,
                            Math.sin(ang) * rad
                    );
                    Vec3 vel = right.scale(-Math.sin(ang) * 0.24D)
                            .add(forward.scale(Math.cos(ang) * 0.24D))
                            .add(0.0D, 0.06D + (RNG.nextDouble() - 0.35D) * 0.12D, 0.0D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(gold ? flameGold : flameOrange, flameDeep).build())
                            .setScaleData(GenericParticleData.create(0.11F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.90F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(gold ? 0.22F : -0.22F).build())
                            .setMotion(vel)
                            .setLifetime(5 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void captureMothersRosarioMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (player == null || state == null) return;
        if (elapsedSec >= 2.12F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.25F || elapsedSec > 2.10F) {
            return;
        }

        // 5 Mirage Phantoms: Hits 2 & 5 (Arm 1 Violet), Hits 7 & 10 (Arm 2 Rose-Magenta), Hit 11 Pass-Through Surge
        final float[] pulseTimes = {0.35F, 0.65F, 0.85F, 1.15F, 1.42F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 4);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(2.35D));
                Vec3 phantomPos;
                int col;
                long lifeMs;
                if (p < 2) {
                    // Arm 1 (Top-Left -> Bottom-Right): Violet mirages stepping across left-to-right diagonal
                    double side = (p == 0) ? -0.72D : 0.62D;
                    phantomPos = basePos.add(right.scale(side)).subtract(forward.scale(0.28D - p * 0.14D));
                    col = 0xD946EF;
                    lifeMs = 260L;
                } else if (p < 4) {
                    // Arm 2 (Top-Right -> Bottom-Left): Rose-Magenta mirages crossing orthogonally right-to-left
                    double side = (p == 2) ? 0.74D : -0.66D;
                    phantomPos = basePos.add(right.scale(side)).subtract(forward.scale(0.24D - (p - 2) * 0.14D));
                    col = 0xFF1493;
                    lifeMs = 260L;
                } else {
                    // Hit 11 Pass-Through Surge: luminous afterimage left directly behind the piercing dash launch
                    phantomPos = basePos.subtract(forward.scale(0.85D));
                    col = 0xF472B6;
                    lifeMs = 340L;
                }
                float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - phantomPos.x), (targetCenter.z - phantomPos.z)) * (180.0D / Math.PI)));
                AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, aimYaw, 0.0F, col, 0.78F, lifeMs);
                break;
            }
        }
    }

    private static void spawnMothersRosarioLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 2.12F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 localUp = right.cross(forward).normalize();

        Vec3 focusCenter = player.position().add(forward.scale(2.35D)).add(0.0D, 1.32D, 0.0D);
        Vec3 bladeTip = player.position().add(0.0D, 1.40D, 0.0D)
                .add(right.scale(0.10D)).add(forward.scale(1.22D));
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color starWhite = new Color(0xFFFFFF);
        final Color aloViolet = new Color(0xD946EF);
        final Color aloRose = new Color(0xFF1493);
        final Color aloLavender = new Color(0xC084FC);

        // PRE_MOTION (0.00s -> 0.25s): Pure OSS violet-rose starlight gathering into the blade tip
        if (elapsedSec < 0.25F) {
            SaoLodestoneFx.spawnPreMotionBladeGather(level, bladeTip, 0xFFFFFF,
                    RNG.nextBoolean() ? 0xD946EF : 0xFF1493, 4);
            return;
        }

        // 5 Staggered X-Cross Constellation star bursts across the 10 rapid thrusts (Arm 1: Top-Left->Bot-Right, Arm 2: Top-Right->Bot-Left)
        final float[] beatTimes = {0.28F, 0.48F, 0.78F, 0.98F, 1.18F};
        final int[] starIndices = {0, 3, 5, 8, 9};
        for (int b = 0; b < beatTimes.length; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= beatTimes[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                int starIdx = starIndices[b];
                boolean arm1 = starIdx < 5;
                double diag = arm1 ? (2 - starIdx) * 0.44D : (7 - starIdx) * 0.44D;
                Vec3 starPos = focusCenter
                        .add(right.scale(arm1 ? -diag : diag))
                        .add(localUp.scale(diag));

                if (lodestoneLoaded) {
                    try {
                        ScreenshakeHandler.addScreenshake(
                                ScreenshakeBuilder.create()
                                        .setDuration(3)
                                        .setStrength(0.28F, 0.0F)
                                        .setEasing(Easing.EXPO_OUT)
                                        .placedAt(starPos, 16.0F)
                                        .build()
                        );
                        Color primary = arm1 ? aloViolet : aloRose;
                        for (int i = 0; i < 10; i++) {
                            double theta = (Math.PI * 2.0D * i) / 10.0D + RNG.nextDouble() * 0.25D;
                            Vec3 dir = right.scale(Math.cos(theta))
                                    .add(localUp.scale(Math.sin(theta)))
                                    .add(forward.scale(0.32D))
                                    .normalize();
                            double speed = 0.20D + RNG.nextDouble() * 0.16D;
                            boolean star = (i % 3 == 0);
                            WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(star ? starWhite : primary, arm1 ? aloLavender : aloViolet).build())
                                    .setScaleData(GenericParticleData.create(star ? 0.14F : 0.10F, 0.01F).build())
                                    .setTransparencyData(GenericParticleData.create(0.94F, 0.0F).build())
                                    .setMotion(dir.scale(speed))
                                    .setLifetime(6 + RNG.nextInt(3))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, starPos.x, starPos.y, starPos.z);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // Elastic Pullback Starlight Convergence (1.25s): crisp inward star filaments pulling to X-Cross center
        if (elapsedSec >= 1.25F && (state.vfxBeatMask & (1 << 6)) == 0) {
            state.vfxBeatMask |= (1 << 6);
            if (lodestoneLoaded) {
                try {
                    for (int i = 0; i < 14; i++) {
                        double theta = (Math.PI * 2.0D * i) / 14.0D;
                        double rad = 1.15D + RNG.nextDouble() * 0.45D;
                        Vec3 offset = right.scale(Math.cos(theta) * rad).add(localUp.scale(Math.sin(theta) * rad));
                        Vec3 spawnPos = focusCenter.add(offset);
                        Vec3 inwardVel = offset.normalize().scale(-0.26D);
                        boolean violet = (i % 2 == 0);
                        WorldParticleBuilder.create(i % 3 == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.SPARKLE_PARTICLE)
                                .setColorData(ColorParticleData.create(starWhite, violet ? aloViolet : aloRose).build())
                                .setScaleData(GenericParticleData.create(0.12F, 0.02F).build())
                                .setTransparencyData(GenericParticleData.create(0.92F, 0.0F).build())
                                .setMotion(inwardVel)
                                .setLifetime(6)
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, spawnPos.x, spawnPos.y, spawnPos.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Hit 11 Center-X Breakthrough (1.40s): 7-color ALO prismatic burst + 20 SAO polygon X-Cross shards + Post-FX
        if (elapsedSec >= 1.40F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(focusCenter, 0.78F, 280L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                    0.64F, -0.32F, 0.34F, 210L);

            // Shatter all 10 glowing X-Cross stars into 20 prismatic SAO polygon shards (clamped >= +0.20m)
            final int[] rainbowCols = {0xFF2A5F, 0xFF8C2A, 0xFFE63B, 0x2EE86C, 0x26D0FF, 0x8A5CFF, 0xFF33B8};
            for (int k = 0; k < 10; k++) {
                Vec3 rawStar = com.saofulldive.client.renderer.effect.OneHandedSkillGeometry.computeRosarioStarPos(focusCenter, forward, k);
                Vec3 starPt = new Vec3(rawStar.x, Math.max(player.getY() + 0.20D, rawStar.y), rawStar.z);
                for (int s = 0; s < 2; s++) {
                    SaoPolygonShardManager.spawnRibbonShatter(starPt, rainbowCols[(k + s) % rainbowCols.length], 0.92F);
                }
            }

            if (lodestoneLoaded) {
                try {
                    SaoLodestoneFx.triggerTieredScreenshake(focusCenter, 4, 0.72F);
                    for (int i = 0; i < 16; i++) {
                        double theta = (Math.PI * 2.0D * i) / 16.0D;
                        double radial = 0.24D + RNG.nextDouble() * 0.28D;
                        Vec3 dir = forward
                                .add(right.scale(Math.cos(theta) * radial))
                                .add(localUp.scale(Math.sin(theta) * radial))
                                .normalize();
                        Color prismatic = new Color(rainbowCols[i % rainbowCols.length]);
                        boolean twinkle = (i % 2 == 0);
                        WorldParticleBuilder.create(twinkle ? LodestoneParticleTypes.TWINKLE_PARTICLE : LodestoneParticleTypes.STAR_PARTICLE)
                                .setColorData(ColorParticleData.create(starWhite, prismatic).build())
                                .setScaleData(GenericParticleData.create(twinkle ? 0.18F : 0.14F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                                .setSpinData(SpinParticleData.create((i % 2 == 0 ? 0.34F : -0.34F)).build())
                                .setMotion(dir.scale(0.22D + RNG.nextDouble() * 0.16D))
                                .setLifetime(8 + RNG.nextInt(5))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, focusCenter.x, focusCenter.y, focusCenter.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // POST_MOTION Zanshin prismatic dissipation shatter (1.78s): 16 violet/rose/rainbow polygon shards along pierced corridor
        if (elapsedSec >= 1.78F && (state.vfxBeatMask & (1 << 7)) == 0) {
            state.vfxBeatMask |= (1 << 7);
            final int[] postCols = {0xD946EF, 0xFF1493, 0xFFFFFF, 0x8A5CFF, 0x26D0FF, 0xFF8C2A, 0xFFE63B};
            for (int i = 0; i < 16; i++) {
                double along = 0.8D + (i / 15.0D) * 4.8D;
                double ang = i * 1.35D;
                double rad = 0.22D + (i % 4) * 0.24D;
                Vec3 sp = player.position().add(0.0D, 1.26D, 0.0D)
                        .add(forward.scale(along))
                        .add(right.scale(Math.cos(ang) * rad))
                        .add(localUp.scale(Math.sin(ang) * rad * 0.72D));
                if (sp.y < player.getY() + 0.18D) sp = new Vec3(sp.x, player.getY() + 0.18D, sp.z);
                SaoPolygonShardManager.spawnRibbonShatter(sp, postCols[i % postCols.length], 0.98F);
            }
        }

        // Starlight motes during the ten opening thrusts.
        if (lodestoneLoaded && elapsedSec >= 0.25F && elapsedSec < 1.40F) {
            try {
                for (int i = 0; i < 3; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.45D + RNG.nextDouble() * 1.15D;
                    Vec3 p = focusCenter.add(
                            right.scale(Math.cos(ang) * rad)
                                    .add(localUp.scale(Math.sin(ang) * rad * 0.85D))
                                    .add(forward.scale((RNG.nextDouble() - 0.35D) * 0.90D))
                    );
                    Vec3 vel = forward.scale(0.18D)
                            .add(right.scale(-Math.sin(ang) * 0.10D)).add(localUp.scale(Math.cos(ang) * 0.10D));
                    Color cStart = i == 0 ? starWhite : aloViolet;
                    Color cEnd = (i % 2 == 0) ? aloRose : aloLavender;
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.SPARKLE_PARTICLE)
                            .setColorData(ColorParticleData.create(cStart, cEnd).build())
                            .setScaleData(GenericParticleData.create(0.10F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.90F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(i % 2 == 0 ? 0.20F : -0.20F).build())
                            .setMotion(vel)
                            .setLifetime(5 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void captureEtherealShiftMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (player == null || state == null) return;
        if (elapsedSec >= 1.48F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.32F || elapsedSec > 1.46F) {
            return;
        }

        // 4 Alternating Crimson (#DC143C) / Abyssal-Violet (#6D28D9) Spectral Phase Afterimages
        // Stroke 1 phase launch & cleave (0.34s, 0.48s) + Stroke 2 rising cross-rift reversal (0.68s, 0.82s)
        final float[] pulseTimes = {0.34F, 0.48F, 0.68F, 0.82F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 4);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(2.60D));
                double side = (p % 2 == 0) ? (p == 0 ? 0.52D : -0.56D) : (p == 1 ? -0.34D : 0.40D);
                double back = (p == 0 || p == 2) ? 0.48D : 0.22D;
                Vec3 phantomPos = basePos.add(right.scale(side)).subtract(forward.scale(back));
                int col = (p % 2 == 0) ? 0xDC143C : 0x6D28D9;
                long lifeMs = (p == 3) ? 340L : 260L;
                float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-(targetCenter.x - phantomPos.x), (targetCenter.z - phantomPos.z)) * (180.0D / Math.PI)));
                AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, aimYaw, 0.0F, col, 0.72F, lifeMs);
                break;
            }
        }
    }

    private static void spawnEtherealShiftLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 1.38F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 localUp = right.cross(forward).normalize();

        Vec3 focusCenter = player.position().add(forward.scale(2.45D)).add(0.0D, 1.24D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color flareWhite = new Color(0xFFF0F3);
        final Color gramCrimson = new Color(0xDC143C);
        final Color abyssViolet = new Color(0x7C3AED);
        final Color deepAbyss = new Color(0x4C1D95);

        // Stroke 1 Solidification Burst (0.48s) & Stroke 2 Cross-Rift Solidification Detonation (0.78s)
        final float[] beatTimes = {0.48F, 0.78F};
        for (int b = 0; b < beatTimes.length; b++) {
            int bit = 1 << b;
            if (elapsedSec >= beatTimes[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean finisher = (b == 1);
                int sparkCount = finisher ? 20 : 14;

                // Crisp high-contrast crimson & abyssal-violet polygon shards (stripped legacy external arc_blood/bead_blood/dust_expansive!)
                SaoPolygonShardManager.spawnImpactBurst(focusCenter, 0xDC143C, finisher ? 1.18F : 0.92F, sparkCount);
                SaoPolygonShardManager.spawnImpactBurst(focusCenter, 0x7C3AED, finisher ? 0.96F : 0.72F, sparkCount / 2);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                        focusCenter, finisher ? 0.82F : 0.56F, finisher ? 290L : 210L);
                com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                        finisher ? 0.66F : 0.44F, finisher ? -0.34F : -0.22F, finisher ? 0.34F : 0.22F, finisher ? 230L : 170L);

                if (lodestoneLoaded) {
                    try {
                        ScreenshakeHandler.addScreenshake(
                                ScreenshakeBuilder.create()
                                        .setDuration(finisher ? 11 : 7)
                                        .setStrength(finisher ? 0.72F : 0.48F, 0.0F)
                                        .setEasing(Easing.EXPO_OUT)
                                        .placedAt(focusCenter, 26.0F)
                                        .build()
                        );
                        for (int i = 0; i < sparkCount; i++) {
                            double theta = (Math.PI * 2.0D * i) / sparkCount + (RNG.nextDouble() - 0.5D) * 0.18D;
                            Vec3 dir = right.scale(Math.cos(theta))
                                    .add(localUp.scale(Math.sin(theta)))
                                    .add(forward.scale(0.35D + RNG.nextDouble() * 0.35D))
                                    .normalize();
                            double speed = (finisher ? 0.38D : 0.26D) + RNG.nextDouble() * 0.26D;
                            int mod = i % 3;
                            var pType = (mod == 0)
                                    ? LodestoneParticleTypes.STAR_PARTICLE
                                    : (mod == 1 ? LodestoneParticleTypes.SPARKLE_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE);
                            Color startCol = (mod == 0) ? flareWhite : (mod == 1 ? gramCrimson : abyssViolet);
                            Color endCol = (mod == 2) ? deepAbyss : gramCrimson;
                            float scale = (mod == 0) ? (finisher ? 0.32F : 0.26F) : (finisher ? 0.25F : 0.22F);
                            WorldParticleBuilder.create(pType)
                                    .setColorData(ColorParticleData.create(startCol, endCol).build())
                                    .setScaleData(GenericParticleData.create(scale, 0.02F).build())
                                    .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                                    .setSpinData(SpinParticleData.create(i % 2 == 0 ? 0.28F : -0.28F).build())
                                    .setMotion(dir.scale(speed))
                                    .setLifetime(finisher ? (9 + RNG.nextInt(5)) : (7 + RNG.nextInt(4)))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, focusCenter.x, focusCenter.y, focusCenter.z);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // Crisp 18-shard POST X-Rift crimson/abyssal-violet shatter dissipation @ 1.18s
        if (elapsedSec >= 1.18F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 riftPt = player.position().add(forward.scale(2.45D)).add(0.0D, 1.38D, 0.0D);
            double minShardY = player.getY() + 0.24D;
            for (int s = 0; s < 18; s++) {
                double frac = ((s % 9) / 8.0D) * 2.0D - 1.0D;
                double signY = (s < 9) ? 1.0D : -1.0D;
                Vec3 pt = riftPt.add(right.scale(frac * 1.18D)).add(0.0D, frac * signY * 0.96D, 0.0D);
                if (pt.y < minShardY) pt = new Vec3(pt.x, minShardY, pt.z);
                int col = (s % 4 == 0) ? 0xFFF0F3 : ((s % 2 == 0) ? 0xDC143C : 0x9333EA);
                SaoPolygonShardManager.spawnRibbonShatter(pt, col, 1.08F);
            }
        }

        // Continuous blade-tip crimson/abyssal-violet spectral sparks during coil & twin phase strokes (0.00s -> 1.35s)
        if (elapsedSec <= 1.35F) {
            Vec3 bladeOrigin = player.position().add(0.0D, 1.28D, 0.0D).add(forward.scale(1.15D));
            double minMoteY = player.getY() + 0.18D;
            if (lodestoneLoaded) {
                try {
                    for (int i = 0; i < 3; i++) {
                        double ang = RNG.nextDouble() * Math.PI * 2.0D;
                        double rad = 0.45D + RNG.nextDouble() * 1.05D;
                        Vec3 p = bladeOrigin.add(
                                right.scale(Math.cos(ang) * rad)
                                        .add(localUp.scale(Math.sin(ang) * rad * 0.80D))
                                        .add(forward.scale((RNG.nextDouble() - 0.25D) * 1.40D))
                        );
                        if (p.y < minMoteY) p = new Vec3(p.x, minMoteY, p.z);
                        Vec3 vel = forward.scale(0.14D)
                                .add(right.scale(-Math.sin(ang) * 0.08D))
                                .add(localUp.scale(0.03D + Math.cos(ang) * 0.06D));
                        var pType = (i == 0) ? LodestoneParticleTypes.STAR_PARTICLE
                                : ((i == 1) ? LodestoneParticleTypes.SPARKLE_PARTICLE : LodestoneParticleTypes.WISP_PARTICLE);
                        Color cStart = (i == 0) ? flareWhite : ((i == 1) ? gramCrimson : abyssViolet);
                        Color cEnd = (i % 2 == 0) ? gramCrimson : deepAbyss;
                        WorldParticleBuilder.create(pType)
                                .setColorData(ColorParticleData.create(cStart, cEnd).build())
                                .setScaleData(GenericParticleData.create(i == 2 ? 0.13F : 0.095F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.88F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(i % 2 == 0 ? 0.22F : -0.22F).build())
                                .setMotion(vel)
                                .setLifetime(6 + RNG.nextInt(4))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                } catch (Throwable ignored) {}
            } else {
                for (int i = 0; i < 2; i++) {
                    Vec3 p = bladeOrigin.add((RNG.nextDouble() - 0.5D) * 1.2D, (RNG.nextDouble() - 0.5D) * 0.9D, (RNG.nextDouble() - 0.5D) * 1.2D);
                    SaoPolygonShardManager.spawnStarDustMote(p, (i == 0) ? 0xDC143C : 0x7C3AED, 0.90F, 8);
                }
            }
        }
    }

    private static void spawnDeadlySinsLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 1.52F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

        Vec3 focusCenter = resolveDeadlySinsTargetFeet(player, state, forward).add(0.0D, 1.18D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color crimsonCore = new Color(0xFFF0F3);
        final Color crimsonBright = new Color(0xFF1A4B);
        final Color crimsonMain = new Color(0xDC143C);
        final Color crimsonDark = new Color(0x660015);

        // Per-hit crimson slash sparks across Hits 1..7 (0.10s -> 1.00s)
        final float[] hitBeats = {0.10F, 0.25F, 0.40F, 0.55F, 0.70F, 0.85F, 1.00F};
        for (int b = 0; b < hitBeats.length; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= hitBeats[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                boolean isSpinHit5 = (b == 4);
                boolean isCleaverHit7 = (b == 6);

                if (isSpinHit5 || isCleaverHit7) {
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_blood",
                            focusCenter.x, focusCenter.y, focusCenter.z, 0.0D, 0.02D, 0.0D);
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "epicfight:dust_expansive",
                            focusCenter.x, player.getY() + 0.12D, focusCenter.z, 0.0D, 0.0D, 0.0D);
                }

                if (lodestoneLoaded) {
                    try {
                        if (isCleaverHit7) {
                            ScreenshakeHandler.addScreenshake(
                                    ScreenshakeBuilder.create()
                                            .setDuration(6)
                                            .setStrength(0.55F, 0.0F)
                                            .setEasing(Easing.EXPO_OUT)
                                            .placedAt(focusCenter, 20.0F)
                                            .build()
                            );
                        }
                        int count = isCleaverHit7 ? 14 : (isSpinHit5 ? 12 : 8);
                        for (int i = 0; i < count; i++) {
                            double theta = (Math.PI * 2.0D * i) / count + (RNG.nextDouble() - 0.5D) * 0.25D;
                            double elev = isCleaverHit7
                                    ? (-0.35D + RNG.nextDouble() * 0.75D)
                                    : ((RNG.nextDouble() - 0.45D) * 0.60D);
                            Vec3 dir = right.scale(Math.cos(theta))
                                    .add(forward.scale(Math.sin(theta)))
                                    .add(0.0D, elev, 0.0D)
                                    .normalize();
                            double speed = (isCleaverHit7 ? 0.30D : 0.22D) + RNG.nextDouble() * 0.18D;
                            boolean star = (i % 3 == 0);
                            WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(star ? crimsonCore : crimsonBright, crimsonMain).build())
                                    .setScaleData(GenericParticleData.create(isCleaverHit7 ? 0.14F : 0.11F, 0.01F).build())
                                    .setTransparencyData(GenericParticleData.create(0.94F, 0.0F).build())
                                    .setMotion(dir.scale(speed))
                                    .setLifetime(5 + RNG.nextInt(3))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, focusCenter.x, focusCenter.y, focusCenter.z);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // 7-Sin Crimson Mark Detonation burst at 1.26s
        if (elapsedSec >= 1.26F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            spawnDeadlySinsCageDetonation(player, state);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "bks_weapon_arts:bead_blood",
                    focusCenter.x, focusCenter.y, focusCenter.z, 0.0D, 0.04D, 0.0D);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_blood",
                    focusCenter.x, focusCenter.y, focusCenter.z, 0.0D, 0.02D, 0.0D);

            if (lodestoneLoaded) {
                try {
                    for (int i = 0; i < 28; i++) {
                        double theta = (Math.PI * 2.0D * i) / 28.0D + (RNG.nextDouble() - 0.5D) * 0.18D;
                        double elev = (RNG.nextDouble() - 0.42D) * 0.72D;
                        Vec3 dir = right.scale(Math.cos(theta))
                                .add(forward.scale(Math.sin(theta)))
                                .add(0.0D, elev, 0.0D)
                                .normalize();
                        double speed = 0.36D + RNG.nextDouble() * 0.30D;
                        boolean star = (i % 4 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? crimsonCore : crimsonBright, star ? crimsonMain : crimsonDark).build())
                                .setScaleData(GenericParticleData.create(0.15F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.95F, 0.0F).build())
                                .setMotion(dir.scale(speed))
                                .setLifetime(7 + RNG.nextInt(3))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, focusCenter.x, focusCenter.y, focusCenter.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Continuous swirling deep crimson sparks orbiting the 7-Sin combo zone (0.12s -> 1.24s)
        if (lodestoneLoaded && elapsedSec >= 0.12F && elapsedSec <= 1.24F) {
            try {
                for (int i = 0; i < 4; i++) {
                    boolean bright = (i % 2 == 0);
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.50D + RNG.nextDouble() * 1.40D;
                    Vec3 p = focusCenter.add(
                            Math.cos(ang) * rad,
                            (RNG.nextDouble() - 0.45D) * 0.95D,
                            Math.sin(ang) * rad
                    );
                    Vec3 vel = right.scale(-Math.sin(ang) * 0.22D)
                            .add(forward.scale(Math.cos(ang) * 0.22D))
                            .add(0.0D, 0.05D + (RNG.nextDouble() - 0.35D) * 0.12D, 0.0D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(bright ? crimsonBright : crimsonMain, crimsonDark).build())
                            .setScaleData(GenericParticleData.create(0.10F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.88F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(bright ? 0.24F : -0.24F).build())
                            .setMotion(vel)
                            .setLifetime(5 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void captureHowlingOctaveMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (elapsedSec >= 1.46F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.08F || elapsedSec > 1.44F) return;

        final float[] pulseTimes = {0.10F, 0.32F, 0.62F, 0.96F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 3);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(2.35D)).add(0.0D, 1.20D, 0.0D);
                Vec3 phantomPos = switch (p) {
                    case 0 -> basePos.add(right.scale(-0.75D)).subtract(forward.scale(0.25D));
                    case 1 -> basePos.add(right.scale(0.75D)).add(forward.scale(0.15D));
                    case 2 -> basePos.add(right.scale(-0.85D)).add(0.0D, 0.25D, 0.0D);
                    default -> basePos.subtract(forward.scale(0.35D)).add(0.0D, 0.48D, 0.0D);
                };

                Vec3 aim = targetCenter.subtract(phantomPos.add(0.0D, 1.15D, 0.0D));
                float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-aim.x, aim.z) * (180.0D / Math.PI)));
                float aimPitch = (float) -Math.toDegrees(Mth.atan2(aim.y, Math.max(1.0E-4D, aim.horizontalDistance())));
                int col = (p == 3) ? 0xFF8C42 : 0xFF4500;
                AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, aimYaw, aimPitch, col, 0.74F, 270L);
                break;
            }
        }
    }

    private static void spawnHowlingOctaveLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.08F || elapsedSec > 1.54F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

        Vec3 basePos = player.position();
        Vec3 pillarBase = basePos.add(forward.scale(2.35D));
        Vec3 focusCenter = pillarBase.add(0.0D, 1.20D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color flameCore = new Color(0xFFF5EB);
        final Color flameBright = new Color(0xFF8C42);
        final Color flameMain = new Color(0xFF4500);
        final Color flameDeep = new Color(0xDC2626);

        // Phase 1 (0.08s -> 0.52s): 5 staccato fiery crimson-orange thrust spark bursts shooting forward along the lance
        final float[] thrustBeats = {0.08F, 0.19F, 0.30F, 0.41F, 0.52F};
        for (int b = 0; b < thrustBeats.length; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= thrustBeats[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                if (lodestoneLoaded) {
                    try {
                        Vec3 thrustOrigin = basePos.add(forward.scale(1.15D)).add(0.0D, 1.18D, 0.0D);
                        for (int i = 0; i < 8; i++) {
                            double spreadR = (RNG.nextDouble() - 0.5D) * 0.45D;
                            double spreadY = (RNG.nextDouble() - 0.5D) * 0.42D;
                            Vec3 vel = forward.scale(0.42D + RNG.nextDouble() * 0.24D)
                                    .add(right.scale(spreadR * 0.32D))
                                    .add(0.0D, spreadY * 0.28D, 0.0D);
                            boolean star = (i % 3 == 0);
                            WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(star ? flameCore : flameBright, flameMain).build())
                                    .setScaleData(GenericParticleData.create(0.11F, 0.01F).build())
                                    .setTransparencyData(GenericParticleData.create(0.94F, 0.0F).build())
                                    .setMotion(vel)
                                    .setLifetime(5 + RNG.nextInt(3))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, thrustOrigin.x + right.x * spreadR, thrustOrigin.y + spreadY, thrustOrigin.z + right.z * spreadR);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // Phase 2 (0.60s & 0.78s): 2 ascending fiery crimson-orange cleave bursts
        final float[] ascentBeats = {0.70F, 0.90F};
        for (int a = 0; a < ascentBeats.length; a++) {
            int bit = 1 << (a + 6);
            if (elapsedSec >= ascentBeats[a] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                if (lodestoneLoaded) {
                    try {
                        for (int i = 0; i < 12; i++) {
                            double theta = (Math.PI * 2.0D * i) / 12.0D;
                            Vec3 vel = right.scale(Math.cos(theta) * 0.20D)
                                    .add(forward.scale(Math.sin(theta) * 0.20D))
                                    .add(0.0D, (a == 0 ? -1 : 1) * (0.18D + RNG.nextDouble() * 0.16D), 0.0D);
                            WorldParticleBuilder.create(i % 3 == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(flameCore, flameMain).build())
                                    .setScaleData(GenericParticleData.create(0.12F, 0.01F).build())
                                    .setTransparencyData(GenericParticleData.create(0.94F, 0.0F).build())
                                    .setMotion(vel)
                                    .setLifetime(6 + RNG.nextInt(3))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, focusCenter.x, focusCenter.y - 0.25D, focusCenter.z);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        if (elapsedSec >= 1.05F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, focusCenter, 0xFFFFFF, 0xFF4500);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(focusCenter, 0.64F, 280L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.62F, -0.35F, 0.34F, 200L);

            for (int i = 0; i < 12; i++) {
                double theta = RNG.nextDouble() * Math.PI * 2.0D;
                double rad = 0.20D + RNG.nextDouble() * 1.10D;
                double yOff = 0.10D + RNG.nextDouble() * 0.36D;
                Vec3 pos = pillarBase.add(Math.cos(theta) * rad, yOff, Math.sin(theta) * rad);
                double horizSpd = 0.18D + RNG.nextDouble() * 0.24D;
                Vec3 vel = new Vec3(Math.cos(theta) * horizSpd, 0.14D + RNG.nextDouble() * 0.26D, Math.sin(theta) * horizSpd);
                int col = (i % 4 == 0) ? 0xFFFFFF : ((i % 2 == 0) ? 0xFF4500 : 0xDC2626);
                SaoPolygonShardManager.spawnDiamondCrystalShard(pos, vel, col, 0.11F + RNG.nextFloat() * 0.06F);
            }

            if (lodestoneLoaded) {
                try {
                    ScreenshakeHandler.addScreenshake(
                            ScreenshakeBuilder.create()
                                    .setDuration(11)
                                    .setStrength(0.78F, 0.0F)
                                    .setEasing(Easing.EXPO_OUT)
                                    .placedAt(focusCenter, 26.0F)
                                    .build()
                    );
                    for (int i = 0; i < 32; i++) {
                        double theta = (Math.PI * 2.0D * i) / 32.0D + (RNG.nextDouble() - 0.5D) * 0.16D;
                        boolean upwardSpire = (i % 2 == 0);
                        Vec3 dir = upwardSpire
                                ? new Vec3(Math.cos(theta) * 0.32D, 0.85D + RNG.nextDouble() * 0.55D, Math.sin(theta) * 0.32D).normalize()
                                : right.scale(Math.cos(theta)).add(forward.scale(Math.sin(theta))).add(0.0D, 0.18D + RNG.nextDouble() * 0.28D, 0.0D).normalize();
                        double speed = upwardSpire ? (0.42D + RNG.nextDouble() * 0.34D) : (0.34D + RNG.nextDouble() * 0.26D);
                        boolean star = (i % 3 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? flameCore : flameBright, star ? flameMain : flameDeep).build())
                                .setScaleData(GenericParticleData.create(0.15F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.96F, 0.0F).build())
                                .setMotion(dir.scale(speed))
                                .setLifetime(8 + RNG.nextInt(4))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, pillarBase.x, pillarBase.y + 0.35D, pillarBase.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

    }

    private static void captureNovaAscensionMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (elapsedSec >= 1.68F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.08F || elapsedSec > 1.66F) return;

        // 5 cosmic starlight mirage pulses: 3 flanking blitz phantoms + 2 elevated aerial spiral phantoms
        final float[] pulseTimes = {0.12F, 0.40F, 0.70F, 1.04F, 1.34F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 3);

                float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
                Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
                forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
                Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

                Vec3 basePos = player.position();
                Vec3 targetCenter = basePos.add(forward.scale(2.35D)).add(0.0D, 1.25D, 0.0D);
                Vec3 phantomPos = switch (p) {
                    case 0 -> basePos.add(right.scale(-0.85D)).subtract(forward.scale(0.30D));
                    case 1 -> basePos.add(right.scale(0.85D)).add(forward.scale(0.10D));
                    case 2 -> basePos.add(right.scale(-0.78D)).add(forward.scale(0.35D)).add(0.0D, 0.14D, 0.0D);
                    case 3 -> basePos.add(right.scale(0.90D)).add(0.0D, 0.35D, 0.0D);
                    default -> basePos.subtract(forward.scale(0.38D)).add(0.0D, 0.48D, 0.0D);
                };

                Vec3 aim = targetCenter.subtract(phantomPos.add(0.0D, 1.15D, 0.0D));
                float aimYaw = Mth.wrapDegrees((float) (Mth.atan2(-aim.x, aim.z) * (180.0D / Math.PI)));
                float aimPitch = (float) -Math.toDegrees(Mth.atan2(aim.y, Math.max(1.0E-4D, aim.horizontalDistance())));
                int col = (p % 2 == 0) ? 0xE6F7FF : 0x38E4FF;
                AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, aimYaw, aimPitch, col, 0.76F, 280L);
                break;
            }
        }
    }

    private static void spawnNovaAscensionLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.08F || elapsedSec > 1.76F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

        Vec3 basePos = player.position();
        Vec3 supernovaGround = basePos.add(forward.scale(2.35D));
        Vec3 supernovaCenter = supernovaGround.add(0.0D, 1.25D, 0.0D);
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color starWhite = new Color(0xFFFFFF);
        final Color starMagenta = new Color(0xD8F5FF);
        final Color starHotPink = new Color(0xE6F7FF);
        final Color starCyan = new Color(0x38E4FF);
        final Color starDeepBlue = new Color(0x0088FF);

        // Phase 1 (0.08s -> 0.80s): 6 alternating Starlight Magenta / Celestial Cyan slash spark arcs
        final float[] slashBeats = {0.08F, 0.22F, 0.36F, 0.50F, 0.64F, 0.78F};
        for (int b = 0; b < slashBeats.length; b++) {
            int bit = 1 << (b + 1);
            if (elapsedSec >= slashBeats[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                if (lodestoneLoaded) {
                    try {
                        boolean cyan = (b % 2 == 1);
                        Color primary = cyan ? starCyan : starMagenta;
                        Color secondary = cyan ? starDeepBlue : starHotPink;
                        Vec3 slashOrigin = basePos.add(forward.scale(1.35D)).add(0.0D, 1.18D, 0.0D);
                        for (int i = 0; i < 9; i++) {
                            double sweepSign = cyan ? -1.0D : 1.0D;
                            double spreadR = (RNG.nextDouble() - 0.5D) * 0.90D;
                            double spreadY = (RNG.nextDouble() - 0.5D) * 0.75D;
                            Vec3 vel = right.scale(sweepSign * (0.22D + RNG.nextDouble() * 0.20D))
                                    .add(forward.scale(0.18D + RNG.nextDouble() * 0.16D))
                                    .add(0.0D, spreadY * 0.24D, 0.0D);
                            boolean star = (i % 3 == 0);
                            WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(star ? starWhite : primary, secondary).build())
                                    .setScaleData(GenericParticleData.create(star ? 0.14F : 0.10F, 0.01F).build())
                                    .setTransparencyData(GenericParticleData.create(0.95F, 0.0F).build())
                                    .setSpinData(SpinParticleData.create(cyan ? -0.25F : 0.25F).build())
                                    .setMotion(vel)
                                    .setLifetime(6 + RNG.nextInt(3))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, slashOrigin.x + right.x * spreadR, slashOrigin.y + spreadY, slashOrigin.z + right.z * spreadR);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // Phase 2 (0.96s, 1.12s, 1.26s): 3 ascending spiral cosmic vortex bursts climbing around the caster
        final float[] spiralBeats = {0.96F, 1.12F, 1.26F};
        for (int a = 0; a < spiralBeats.length; a++) {
            int bit = 1 << (a + 7);
            if (elapsedSec >= spiralBeats[a] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                if (lodestoneLoaded) {
                    try {
                        double yBase = 0.75D + a * 0.55D;
                        for (int i = 0; i < 14; i++) {
                            double theta = (Math.PI * 2.0D * i) / 14.0D;
                            boolean cyan = (i % 2 == 1);
                            Vec3 p = basePos.add(Math.cos(theta) * 1.15D, yBase, Math.sin(theta) * 1.15D);
                            Vec3 vel = new Vec3(-Math.sin(theta) * 0.28D, 0.22D + RNG.nextDouble() * 0.22D, Math.cos(theta) * 0.28D);
                            WorldParticleBuilder.create(i % 3 == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(i % 3 == 0 ? starWhite : (cyan ? starCyan : starMagenta), cyan ? starDeepBlue : starHotPink).build())
                                    .setScaleData(GenericParticleData.create(0.13F, 0.01F).build())
                                    .setTransparencyData(GenericParticleData.create(0.95F, 0.0F).build())
                                    .setSpinData(SpinParticleData.create(cyan ? -0.30F : 0.30F).build())
                                    .setMotion(vel)
                                    .setLifetime(7 + RNG.nextInt(3))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, p.x, p.y, p.z);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // Phase 3 (1.38s): Pure SAO Supernova Detonation Burst + 36 Diamond Crystal Shards + Distortion + Screenshake
        if (elapsedSec >= 1.38F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            SaoLodestoneFx.spawnActivationStarFlare(level, supernovaCenter, 0xFFFFFF, 0xD8F5FF);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(supernovaCenter, 0.72F, 300L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.70F, -0.38F, 0.36F, 220L);

            for (int i = 0; i < 36; i++) {
                double theta = RNG.nextDouble() * Math.PI * 2.0D;
                double phi = (RNG.nextDouble() - 0.35D) * Math.PI * 0.75D;
                double rad = 0.25D + RNG.nextDouble() * 0.95D;
                Vec3 dir = new Vec3(Math.cos(theta) * Math.cos(phi), Math.sin(phi) + 0.28D, Math.sin(theta) * Math.cos(phi)).normalize();
                Vec3 pos = supernovaCenter.add(dir.scale(rad));
                double speed = 0.24D + RNG.nextDouble() * 0.32D;
                int col = (i % 4 == 0) ? 0xFFFFFF : ((i % 2 == 0) ? 0xD8F5FF : 0x38E4FF);
                SaoPolygonShardManager.spawnDiamondCrystalShard(pos, dir.scale(speed), col, 0.12F + RNG.nextFloat() * 0.07F);
            }

            if (lodestoneLoaded) {
                try {
                    ScreenshakeHandler.addScreenshake(
                            ScreenshakeBuilder.create()
                                    .setDuration(12)
                                    .setStrength(0.82F, 0.0F)
                                    .setEasing(Easing.EXPO_OUT)
                                    .placedAt(supernovaCenter, 28.0F)
                                    .build()
                    );
                    for (int i = 0; i < 36; i++) {
                        double theta = (Math.PI * 2.0D * i) / 36.0D + (RNG.nextDouble() - 0.5D) * 0.18D;
                        double elev = (i % 3 == 0) ? (0.45D + RNG.nextDouble() * 0.55D) : ((RNG.nextDouble() - 0.30D) * 0.70D);
                        Vec3 dir = new Vec3(Math.cos(theta), elev, Math.sin(theta)).normalize();
                        double speed = 0.36D + RNG.nextDouble() * 0.34D;
                        boolean star = (i % 2 == 0);
                        boolean cyan = (i % 3 == 1);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? starWhite : (cyan ? starCyan : starMagenta), cyan ? starDeepBlue : starHotPink).build())
                                .setScaleData(GenericParticleData.create(star ? 0.18F : 0.13F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(cyan ? -0.32F : 0.32F).build())
                                .setMotion(dir.scale(speed))
                                .setLifetime(9 + RNG.nextInt(4))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, supernovaCenter.x, supernovaCenter.y, supernovaCenter.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Continuous orbiting cosmic stardust motes around caster & Supernova focal point (0.10s -> 1.66s)
        if (lodestoneLoaded && elapsedSec >= 0.10F && elapsedSec <= 1.66F) {
            try {
                for (int i = 0; i < 4; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.45D + RNG.nextDouble() * 1.45D;
                    boolean cyan = (i % 2 == 1);
                    Vec3 anchor = (elapsedSec >= 1.32F) ? supernovaCenter : basePos.add(forward.scale(1.10D)).add(0.0D, 1.15D, 0.0D);
                    Vec3 p = anchor.add(Math.cos(ang) * rad, (RNG.nextDouble() - 0.40D) * 1.35D, Math.sin(ang) * rad);
                    Vec3 vel = new Vec3(-Math.sin(ang) * 0.18D, 0.14D + RNG.nextDouble() * 0.16D, Math.cos(ang) * 0.18D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(i == 0 ? starWhite : (cyan ? starCyan : starMagenta), cyan ? starDeepBlue : starHotPink).build())
                            .setScaleData(GenericParticleData.create(0.11F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.90F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(cyan ? -0.24F : 0.24F).build())
                            .setMotion(vel)
                            .setLifetime(6 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void captureEmptySlashMirage(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (elapsedSec >= 0.92F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.40F) return;

        // Subtle chrono-echo of Bercouli's broadsword cleave lingering briefly at the swing origin
        if ((state.mirageHitMask & 1) == 0 && elapsedSec >= 0.42F) {
            state.mirageHitMask |= 1;
            AfterimageRenderer.trimMirages(player.getUUID(), 1);

            float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
            Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
            forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
            Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);

            Vec3 phantomPos = player.position().subtract(forward.scale(0.28D)).add(right.scale(0.24D));
            AfterimageRenderer.spawnMiragePhantom(player, phantomPos, lockedYaw, lockedYaw, 0.0F,
                    WeaponIdentityHelper.COLOR_TIME_PIERCING_CYAN, 0.56F, 340L);
        }
    }

    private static void spawnEmptySlashLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 1.62F) return;

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 localUp = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 slashRight = right.scale(0.91D).add(localUp.scale(-0.41D)).normalize();

        Vec3 basePos = player.position();
        Vec3 origin = basePos.add(0.0D, 1.15D, 0.0D).add(forward.scale(0.85D));
        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");

        final Color chronoCore = new Color(0xF0FFFF);
        final Color chronoCyan = new Color(0x40E0D0);
        final Color chronoTeal = new Color(0x00BFA5);

        // Phase 1 (0.00s -> 0.40s): Chambering Time Piercing Sword — crisp silver-aqua chrono sparks orbiting blade
        if (lodestoneLoaded && elapsedSec < 0.40F) {
            try {
                Vec3 bladeAnchor = computeWeaponBladePoint(player, InteractionHand.MAIN_HAND, 0.65D,
                        basePos.add(0.0D, 1.55D, 0.0D).add(right.scale(0.55D)));
                for (int i = 0; i < 3; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.25D + RNG.nextDouble() * 0.55D;
                    Vec3 p = bladeAnchor.add(Math.cos(ang) * rad, (RNG.nextDouble() - 0.5D) * 0.45D, Math.sin(ang) * rad);
                    Vec3 vel = bladeAnchor.subtract(p).scale(0.18D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(i == 0 ? chronoCore : chronoCyan, chronoTeal).build())
                            .setScaleData(GenericParticleData.create(0.11F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.92F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(-0.28F).build())
                            .setMotion(vel)
                            .setLifetime(6 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }

        // Phase 2 Launch Beat (0.40s): Authoritative Broadsword Cleave launch shockwave + silver-aqua arc sparks
        if (elapsedSec >= 0.40F && (state.vfxBeatMask & 1) == 0) {
            state.vfxBeatMask |= 1;
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "epicfight:dust_expansive",
                    basePos.x, basePos.y + 0.12D, basePos.z, 0.0D, 0.0D, 0.0D);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "bks_weapon_arts:bead_ice",
                    origin.x, origin.y, origin.z, forward.x * 0.12D, 0.02D, forward.z * 0.12D);

            if (lodestoneLoaded) {
                try {
                    for (int i = 0; i < 22; i++) {
                        float u = (float) i / 21.0F;
                        double ang = Mth.lerp(u, -1.25F, 1.25F);
                        Vec3 arcDir = forward.scale(Math.cos(ang)).add(slashRight.scale(Math.sin(ang))).normalize();
                        Vec3 p = origin.add(arcDir.scale(1.15D + RNG.nextDouble() * 0.75D));
                        double spd = 0.34D + RNG.nextDouble() * 0.32D;
                        boolean star = (i % 4 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? chronoCore : chronoCyan, chronoTeal).build())
                                .setScaleData(GenericParticleData.create(star ? 0.15F : 0.11F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.95F, 0.0F).build())
                                .setMotion(arcDir.scale(spd))
                                .setLifetime(7 + RNG.nextInt(4))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Suspended Karagiri Cut Plane Shimmer (0.48s -> 1.22s): Weightless shimmering heat-haze motes hovering along the 12.0m plane
        if (lodestoneLoaded && elapsedSec >= 0.48F && elapsedSec <= 1.22F) {
            try {
                for (int i = 0; i < 4; i++) {
                    double u = 0.08D + RNG.nextDouble() * 0.88D;
                    double lens = Math.sin(u * Math.PI);
                    double dist = u * 12.0D;
                    double lat = (RNG.nextDouble() - 0.5D) * 4.2D * lens;
                    Vec3 p = origin.add(forward.scale(dist))
                            .add(slashRight.scale(lat))
                            .add(0.0D, (RNG.nextDouble() - 0.5D) * 0.35D, 0.0D);
                    Vec3 vel = new Vec3((RNG.nextDouble() - 0.5D) * 0.02D, 0.035D + RNG.nextDouble() * 0.03D, (RNG.nextDouble() - 0.5D) * 0.02D);
                    boolean core = (i == 0);
                    WorldParticleBuilder.create(core ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(core ? chronoCore : chronoCyan, chronoTeal).build())
                            .setScaleData(GenericParticleData.create(core ? 0.10F : 0.08F, 0.01F).build())
                            .setTransparencyData(GenericParticleData.create(0.84F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(core ? -0.22F : 0.22F).build())
                            .setMotion(vel)
                            .setLifetime(8 + RNG.nextInt(4))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }

        // Phase 3 Climax Beat (1.24s -> Tick 25): Delayed Temporal Rupture glass-shatter eruption along the entire 12.0m corridor
        if (elapsedSec >= 1.24F && (state.vfxBeatMask & 2) == 0) {
            state.vfxBeatMask |= 2;
            Vec3 midPoint = origin.add(forward.scale(6.0D));
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "bks_weapon_arts:bead_ice",
                    midPoint.x, midPoint.y, midPoint.z, 0.0D, 0.04D, 0.0D);

            for (int i = 0; i < 32; i++) {
                double u = (i + 0.5D) / 32.0D;
                double dist = u * 12.0D;
                double lens = Math.max(0.25D, Math.sin(u * Math.PI));
                double lat = (RNG.nextDouble() - 0.5D) * 3.8D * lens;
                Vec3 pos = origin.add(forward.scale(dist)).add(slashRight.scale(lat));
                double ang = RNG.nextDouble() * Math.PI * 2.0D;
                double spd = 0.16D + RNG.nextDouble() * 0.24D;
                Vec3 vel = slashRight.scale(Math.cos(ang) * spd)
                        .add(0.0D, 0.08D + Math.sin(ang) * spd * 0.65D, 0.0D)
                        .add(forward.scale((RNG.nextDouble() - 0.35D) * 0.14D));
                int col = (i % 3 == 0) ? WeaponIdentityHelper.COLOR_TIME_PIERCING_CORE
                        : ((i % 2 == 0) ? WeaponIdentityHelper.COLOR_TIME_PIERCING_CYAN : WeaponIdentityHelper.COLOR_TIME_PIERCING_TEAL);
                SaoPolygonShardManager.spawnDiamondCrystalShard(pos, vel, col, 0.10F + RNG.nextFloat() * 0.06F);
            }

            if (lodestoneLoaded) {
                try {
                    ScreenshakeHandler.addScreenshake(
                            ScreenshakeBuilder.create()
                                    .setDuration(10)
                                    .setStrength(0.88F, 0.0F)
                                    .setEasing(Easing.EXPO_OUT)
                                    .placedAt(midPoint, 28.0F)
                                    .build()
                    );
                    for (int i = 0; i < 36; i++) {
                        double u = (i + 0.5D) / 36.0D;
                        double dist = u * 12.0D;
                        Vec3 p = origin.add(forward.scale(dist))
                                .add(slashRight.scale((RNG.nextDouble() - 0.5D) * 2.6D));
                        double ang = RNG.nextDouble() * Math.PI * 2.0D;
                        Vec3 vel = slashRight.scale(Math.cos(ang) * 0.28D)
                                .add(0.0D, 0.12D + Math.sin(ang) * 0.22D, 0.0D);
                        boolean star = (i % 3 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? chronoCore : chronoCyan, chronoTeal).build())
                                .setScaleData(GenericParticleData.create(star ? 0.17F : 0.12F, 0.01F).build())
                                .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(star ? -0.32F : 0.32F).build())
                                .setMotion(vel)
                                .setLifetime(8 + RNG.nextInt(5))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void spawnCycloneLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (elapsedSec < 0.80F || elapsedSec > 1.03F || (state.vfxBeatMask & 1) != 0) return;
        state.vfxBeatMask |= 1;
        Vec3[] edge = EpicFightSkillPose.computeWorldBladeEndpoints(player, InteractionHand.MAIN_HAND, 1.0F);
        Vec3 tip = edge != null && edge.length > 1 ? edge[1] : computeApproxBladeWorldPos(player, state);
        SaoLodestoneFx.spawnImpactBurst(level, tip, 0xE4FFF9, 0x6EE7B7, 7, 0.08F);
    }

    private static void captureBlazingSpinMirages(LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (elapsedSec >= 1.72F) {
            AfterimageRenderer.clearMirages(player.getUUID());
            return;
        }
        if (elapsedSec < 0.40F || elapsedSec > 1.70F) return;

        // 4 molten blazing afterimages synchronized with the 3 vertical fire-wheel leaps and Inferno Slam 3
        final float[] pulseTimes = {0.45F, 0.62F, 0.96F, 1.30F};
        for (int p = 0; p < pulseTimes.length; p++) {
            int bit = 1 << p;
            if (elapsedSec >= pulseTimes[p] && (state.mirageHitMask & bit) == 0) {
                state.mirageHitMask |= bit;
                AfterimageRenderer.trimMirages(player.getUUID(), 3);
                int col = (p % 2 == 0) ? 0xFF2400 : 0xFF8C00;
                AfterimageRenderer.tryCaptureSpacedAfterimage(player, col, 5, 0.0D, 0.56F, 380L);
                break;
            }
        }
    }

    private static void spawnBlazingSpinLodestoneParticles(ClientLevel level, LivingEntity player, ClientSkillState state, float elapsedSec) {
        if (level == null || player == null || state == null) return;
        if (elapsedSec < 0.0F || elapsedSec > 1.92F) return;

        final boolean lodestoneLoaded = ModList.get().isLoaded("lodestone");
        final Color goldCore = new Color(0xFFF4C2);
        final Color amberMid = new Color(0xFF7B00);
        final Color scarletOuter = new Color(0xC81400);

        float lockedYaw = state.hasLockedYaw ? state.lockedYaw : player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0.0F, lockedYaw);
        forward = forward.lengthSqr() > 1.0E-4D ? forward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-4D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 basePos = player.position();

        // Phase 1 (0.02s -> 0.30s): Intense molten-crimson ignition flames climbing around the raised greatsword
        if (lodestoneLoaded && elapsedSec >= 0.02F && elapsedSec <= 0.30F) {
            try {
                Vec3 bladeAnchor = basePos.add(forward.scale(-0.20D)).add(0.0D, 1.80D, 0.0D);
                for (int i = 0; i < 4; i++) {
                    double ang = RNG.nextDouble() * Math.PI * 2.0D;
                    double rad = 0.40D + RNG.nextDouble() * 0.85D;
                    Vec3 p = bladeAnchor.add(Math.cos(ang) * rad, (RNG.nextDouble() - 0.5D) * 0.65D, Math.sin(ang) * rad);
                    Vec3 vel = new Vec3((RNG.nextDouble() - 0.5D) * 0.07D, 0.18D + RNG.nextDouble() * 0.12D, (RNG.nextDouble() - 0.5D) * 0.07D);
                    WorldParticleBuilder.create(i == 0 ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                            .setColorData(ColorParticleData.create(i == 0 ? goldCore : amberMid, scarletOuter).build())
                            .setScaleData(GenericParticleData.create(0.19F, 0.02F).build())
                            .setTransparencyData(GenericParticleData.create(0.96F, 0.0F).build())
                            .setSpinData(SpinParticleData.create(0.28F).build())
                            .setMotion(vel)
                            .setLifetime(6 + RNG.nextInt(3))
                            .setFullBrightLighting()
                            .enableNoClip()
                            .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                            .spawn(level, p.x, p.y, p.z);
                }
            } catch (Throwable ignored) {}
        }

        // Phase 2 (0.30s -> 1.35s): Heavy vertical molten fire-wheel ember sheets clamped strictly above floor (+142° -> -24°)
        if (elapsedSec >= 0.30F && elapsedSec <= 1.35F) {
            float localT = elapsedSec - 0.30F;
            int revIdx = Math.min(2, (int) (localT / 0.35F));
            float revU = Mth.clamp((localT - revIdx * 0.35F) / 0.30F, 0.0F, 1.0F);
            float accel = revU * (0.45F + 0.55F * revU);
            double leadRad = Math.toRadians(142.0D - accel * 166.0D);
            Vec3 wheelPivot = basePos.add(forward.scale(0.48D)).add(0.0D, 1.58D, 0.0D);
            if (state.phaseTick % 2 == 0) {
                Vec3 wheelPos = wheelPivot
                        .add(forward.scale(Math.cos(leadRad) * 2.55D))
                        .add(0.0D, Math.sin(leadRad) * 2.55D, 0.0D);
                SaoPolygonShardManager.spawnRibbonShatter(wheelPos, RNG.nextBoolean() ? 0xFF7B00 : 0xFF2400, 1.25F);
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_fire",
                        wheelPos.x, wheelPos.y, wheelPos.z,
                        forward.x * 0.16D, 0.10D, forward.z * 0.16D);
            }
            if (lodestoneLoaded) {
                try {
                    for (int i = 0; i < 6; i++) {
                        double theta = Math.min(Math.toRadians(142.0D),
                                Math.max(Math.toRadians(-24.0D), leadRad + i * 0.28D + (RNG.nextDouble() - 0.5D) * 0.18D));
                        double r = 2.05D + RNG.nextDouble() * 0.95D;
                        Vec3 p = wheelPivot
                                .add(forward.scale(Math.cos(theta) * r))
                                .add(right.scale((RNG.nextDouble() - 0.5D) * 0.50D))
                                .add(0.0D, Math.sin(theta) * r, 0.0D);
                        Vec3 tang = forward.scale(Math.sin(theta)).add(0.0D, -Math.cos(theta), 0.0D).normalize();
                        Vec3 vel = tang.scale(0.28D + RNG.nextDouble() * 0.20D).add(0.0D, 0.08D, 0.0D);
                        boolean star = (i % 2 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? goldCore : amberMid, scarletOuter).build())
                                .setScaleData(GenericParticleData.create(star ? 0.24F : 0.18F, 0.02F).build())
                                .setTransparencyData(GenericParticleData.create(0.96F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(star ? -0.32F : 0.32F).build())
                                .setMotion(vel)
                                .setLifetime(7 + RNG.nextInt(4))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Slam 1 (0.60s) & Slam 2 (0.95s): Heavy Earth-Cracking Molten Impact Bursts + Dust Shockwaves + Calibrated Screenshake
        final float[] slamBeats = {0.60F, 0.95F};
        for (int b = 0; b < slamBeats.length; b++) {
            int bit = 1 << b;
            if (elapsedSec >= slamBeats[b] && (state.vfxBeatMask & bit) == 0) {
                state.vfxBeatMask |= bit;
                Vec3 impact = basePos.add(forward.scale(1.70D)).add(0.0D, 0.22D, 0.0D);
                SaoPolygonShardManager.spawnImpactBurst(impact, 0xFF6A00, 1.05F + b * 0.25F, 18 + b * 6);
                SaoPolygonShardManager.spawnImpactBurst(impact, 0xFFF4C2, 0.78F + b * 0.15F, 10 + b * 4);
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                        impact.x, impact.y, impact.z, 0.0D, 0.0D, 0.0D);
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_fire",
                        impact.x, impact.y + 0.35D, impact.z, 0.0D, 0.14D, 0.0D);
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "bks_weapon_arts:bead_fire",
                        impact.x, impact.y + 0.45D, impact.z, 0.0D, 0.18D, 0.0D);
                for (int d = 0; d < 8 + b * 2; d++) {
                    double theta = (Math.PI * 2.0D * d) / (8.0D + b * 2.0D);
                    double r = 1.65D + b * 0.55D;
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "epicfight:dust_expansive",
                            impact.x + Math.cos(theta) * r, impact.y, impact.z + Math.sin(theta) * r,
                            Math.cos(theta) * (0.34D + b * 0.08D), 0.14D, Math.sin(theta) * (0.34D + b * 0.08D));
                }
                if (lodestoneLoaded) {
                    try {
                        ScreenshakeHandler.addScreenshake(
                                ScreenshakeBuilder.create()
                                        .setDuration(6 + b * 2)
                                        .setStrength(0.34F + b * 0.12F, 0.0F)
                                        .setEasing(Easing.EXPO_OUT)
                                        .placedAt(impact, 20.0F)
                                        .build()
                        );
                        int count = 20 + b * 6;
                        for (int i = 0; i < count; i++) {
                            double theta = (Math.PI * 2.0D * i) / count;
                            double radSpd = 0.32D + b * 0.08D + RNG.nextDouble() * 0.24D;
                            Vec3 p = impact.add(Math.cos(theta) * 0.75D, 0.18D, Math.sin(theta) * 0.75D);
                            Vec3 vel = new Vec3(Math.cos(theta) * radSpd, 0.24D + RNG.nextDouble() * 0.24D, Math.sin(theta) * radSpd);
                            boolean star = (i % 2 == 0);
                            WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                    .setColorData(ColorParticleData.create(star ? goldCore : amberMid, scarletOuter).build())
                                    .setScaleData(GenericParticleData.create(star ? 0.26F : 0.20F, 0.02F).build())
                                    .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                                    .setMotion(vel)
                                    .setLifetime(8 + RNG.nextInt(4))
                                    .setFullBrightLighting()
                                    .enableNoClip()
                                    .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                    .spawn(level, p.x, p.y, p.z);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }

        // Slam 3 (1.30s): Inferno Nova Finisher — Volcanic Shockwave, Dust Ring, Post-Process Distortion & Calibrated Earthquake
        if (elapsedSec >= 1.30F && (state.vfxBeatMask & 4) == 0) {
            state.vfxBeatMask |= 4;
            Vec3 novaCenter = basePos.add(forward.scale(2.10D)).add(0.0D, 0.25D, 0.0D);
            SaoPolygonShardManager.spawnImpactBurst(novaCenter, 0xFF2400, 1.55F, 34);
            SaoPolygonShardManager.spawnImpactBurst(novaCenter, 0xFFF4C2, 1.10F, 18);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "cataclysm:ignis_explode",
                    novaCenter.x, novaCenter.y + 0.35D, novaCenter.z, 0.0D, 0.05D, 0.0D);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "cataclysm:flame_jet",
                    novaCenter.x, novaCenter.y + 0.20D, novaCenter.z, 0.0D, 0.15D, 0.0D);
            ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "wom:wom_ground_slam",
                    novaCenter.x, novaCenter.y, novaCenter.z, 0.0D, 0.0D, 0.0D);
            for (int d = 0; d < 12; d++) {
                double theta = (Math.PI * 2.0D * d) / 12.0D;
                double r = 2.45D + (d % 2) * 0.95D;
                double px = novaCenter.x + Math.cos(theta) * r;
                double pz = novaCenter.z + Math.sin(theta) * r;
                ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "epicfight:dust_expansive",
                        px, novaCenter.y, pz,
                        Math.cos(theta) * 0.48D, 0.20D, Math.sin(theta) * 0.48D);
                if (d % 2 == 0) {
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "er_animations:arc_fire",
                            px, novaCenter.y + 0.45D, pz, Math.cos(theta) * 0.22D, 0.24D, Math.sin(theta) * 0.22D);
                    ExternalCompatBridge.spawnClientOptionalSimpleParticle(level, "bks_weapon_arts:bead_fire",
                            px, novaCenter.y + 0.65D, pz, Math.cos(theta) * 0.26D, 0.30D, Math.sin(theta) * 0.26D);
                }
            }
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerAirDistortion(
                    novaCenter.add(0.0D, 0.55D, 0.0D), 0.62F, 260L);
            com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(
                    0.48F, -0.28F, 0.24F, 190L);
            if (lodestoneLoaded) {
                try {
                    ScreenshakeHandler.addScreenshake(
                            ScreenshakeBuilder.create()
                                    .setDuration(11)
                                    .setStrength(0.66F, 0.0F)
                                    .setEasing(Easing.EXPO_OUT)
                                    .placedAt(novaCenter, 28.0F)
                                    .build()
                    );
                    for (int i = 0; i < 38; i++) {
                        double theta = (Math.PI * 2.0D * i) / 38.0D;
                        double r = 0.95D + (i % 3) * 0.65D;
                        Vec3 p = novaCenter.add(Math.cos(theta) * r, 0.28D + (i % 4) * 0.35D, Math.sin(theta) * r);
                        double radSpd = 0.42D + RNG.nextDouble() * 0.38D;
                        Vec3 vel = new Vec3(Math.cos(theta) * radSpd, 0.34D + RNG.nextDouble() * 0.36D, Math.sin(theta) * radSpd);
                        boolean star = (i % 2 == 0);
                        WorldParticleBuilder.create(star ? LodestoneParticleTypes.STAR_PARTICLE : LodestoneParticleTypes.THIN_EXTRUDING_SPARK_PARTICLE)
                                .setColorData(ColorParticleData.create(star ? goldCore : amberMid, scarletOuter).build())
                                .setScaleData(GenericParticleData.create(star ? 0.34F : 0.24F, 0.02F).build())
                                .setTransparencyData(GenericParticleData.create(0.98F, 0.0F).build())
                                .setSpinData(SpinParticleData.create(star ? -0.38F : 0.38F).build())
                                .setMotion(vel)
                                .setLifetime(9 + RNG.nextInt(5))
                                .setFullBrightLighting()
                                .enableNoClip()
                                .setRenderType(LodestoneWorldParticleRenderType.ADDITIVE)
                                .spawn(level, p.x, p.y, p.z);
                    }
                } catch (Throwable ignored) {}
            }
        }

        // POST_MOTION (1.52s): 24 molten scarlet-gold SAO polygon shards dissolving cleanly off the vertical fire-wheel & crater rim
        if (elapsedSec >= 1.52F && (state.vfxBeatMask & 8) == 0) {
            state.vfxBeatMask |= 8;
            Vec3 wheelPivot = basePos.add(forward.scale(0.48D)).add(0.0D, 1.58D, 0.0D);
            for (int i = 0; i < 14; i++) {
                double ang = Math.toRadians(124.0D - (148.0D * i) / 13.0D);
                Vec3 sp = wheelPivot.add(forward.scale(Math.cos(ang) * 3.00D)).add(0.0D, Math.sin(ang) * 3.00D, 0.0D);
                int col = (i % 3 == 0) ? 0xFFF4C2 : ((i % 2 == 0) ? 0xFF7B00 : 0xFF2400);
                SaoPolygonShardManager.spawnRibbonShatter(sp, col, 0.78F);
            }
            Vec3 craterCenter = basePos.add(forward.scale(2.05D)).add(0.0D, 0.22D, 0.0D);
            for (int i = 0; i < 10; i++) {
                double ang = (Math.PI * 2.0D * i) / 10.0D + 0.20D;
                double r = 2.60D + (i % 2) * 1.15D;
                Vec3 sp = craterCenter.add(Math.cos(ang) * r, 0.14D, Math.sin(ang) * r);
                int col = (i % 2 == 0) ? 0xFF2400 : 0xFF8C00;
                SaoPolygonShardManager.spawnRibbonShatter(sp, col, 0.72F);
            }
        }
    }
}


