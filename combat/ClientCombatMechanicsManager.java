package com.saofulldive.client.combat;

import com.saofulldive.SAOModMain;
import com.saofulldive.common.network.packet.s2c.SyncCombatMechanicsS2CPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side cache for:
 * - CombatEvolution Enemy Stamina Bar (1.0 full -> 0.0 broken) & Execution Stagger timer
 * - Enemy Arms Blast weapon break stage (0=intact, 1=cracked, 2=shattered) for GeckoLib bone hiding
 * - Tactical Switch, Phantom Switch, Execution, and Battle Healing HUD banners
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientCombatMechanicsManager {

    public static final class EntityCombatState {
        /** -1.0F = untouched; 1.0F = full stamina; 0.0F = stance broken. */
        public float staminaRatio = -1.0F;
        public int staggerTicks = 0;
        public int maxStaggerTicks = 70;
        public int weaponBreakStage = 0;
        public float weaponDurabilityRatio = -1.0F;
        public long lastUpdateMs = 0L;

        public boolean isStaggered() {
            return staggerTicks > 0;
        }

        public boolean hasVisibleStaminaBar() {
            return staminaRatio >= 0.0F && (staminaRatio < 0.995F || staggerTicks > 0);
        }

        public float getStaggerRemainingRatio() {
            if (staggerTicks <= 0 || maxStaggerTicks <= 0) return 0.0F;
            return Mth.clamp(staggerTicks / (float) maxStaggerTicks, 0.0F, 1.0F);
        }
    }

    public static final class CombatBanner {
        public int type;
        public int value;
        public String text;
        public long startMs;
        public long durationMs;
    }

    private static final Map<Integer, EntityCombatState> ENTITY_STATES = new ConcurrentHashMap<>();
    private static volatile CombatBanner activeBanner = null;
    private static volatile long lastBattleHealingPulseMs = 0L;
    private static volatile int lastBattleHealingAmount = 0;
    private static volatile int lastCombatTargetId = -1;
    private static volatile long lastCombatTargetMs = 0L;
    private static volatile long lastExecutionRequestMs = 0L;
    private static volatile int finisherCameraPulseTicks = 0;
    private static volatile int finisherCameraMaxTicks = 1;
    private static volatile boolean finisherIsBossLastAttack = false;

    private ClientCombatMechanicsManager() {}

    public static void markExecutionRequested(int targetEntityId) {
        lastExecutionRequestMs = System.currentTimeMillis();
        EntityCombatState st = ENTITY_STATES.get(targetEntityId);
        if (st != null) {
            st.staggerTicks = 0;
        }
    }

    public static boolean isExecutionRequestDebounced() {
        return System.currentTimeMillis() - lastExecutionRequestMs < 1200L;
    }

    public static void onSyncPacket(SyncCombatMechanicsS2CPacket msg) {
        long now = System.currentTimeMillis();
        if (msg.entityId() >= 0) {
            EntityCombatState st = ENTITY_STATES.computeIfAbsent(msg.entityId(), k -> new EntityCombatState());
            st.staminaRatio = msg.staminaRatio() < 0.0F ? -1.0F : Mth.clamp(msg.staminaRatio(), 0.0F, 1.0F);
            st.staggerTicks = Math.max(0, msg.staggerTicks());
            st.maxStaggerTicks = Math.max(1, msg.maxStaggerTicks());
            st.weaponBreakStage = Mth.clamp(msg.weaponBreakStage(), 0, 2);
            st.weaponDurabilityRatio = msg.weaponDurabilityRatio();
            st.lastUpdateMs = now;
            lastCombatTargetId = msg.entityId();
            lastCombatTargetMs = now;
        }

        if (msg.bannerType() != SyncCombatMechanicsS2CPacket.BANNER_NONE) {
            if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_BATTLE_HEALING_TICK) {
                lastBattleHealingPulseMs = now;
                lastBattleHealingAmount = msg.bannerValue();
            } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_P1_DISCOVERY_STATE) {
                com.saofulldive.client.gui.map.ClientWaypointPinManager.applyDiscoveryBitmask(msg.bannerValue(), msg.bannerText());
            } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_P1_RALLY_SYNC) {
                com.saofulldive.client.gui.map.ClientWaypointPinManager.applyRallyPayload(msg.bannerValue(), msg.bannerText());
            } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_P1_RAID_PREP_STATE) {
                com.saofulldive.client.gui.map.ClientWaypointPinManager.applyRaidPrepPayload(msg.bannerText());
            } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_P1_CUSTOM_PIN) {
                com.saofulldive.client.gui.map.ClientWaypointPinManager.applyServerPinPayload(msg.bannerValue(), msg.bannerText());
            } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_P1_GUILD_SYNC) {
                com.saofulldive.common.cardinal.SaoSocialManager.applyServerGuildSync(msg.bannerValue(), msg.bannerText());
            } else {
                if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_DUEL_RESULT) {
                    com.saofulldive.client.gui.screen.SaoInventoryScreen.clearClientDuelState();
                } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_LAST_ATTACK_FINISH) {
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerImpactFlash(0.82F, 42L);
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerChromaticPulse(0.0F, 1.0F, 0.85F, 260L);
                    finisherCameraPulseTicks = 7;
                    finisherCameraMaxTicks = 7;
                    finisherIsBossLastAttack = true;
                } else if (msg.bannerType() == SyncCombatMechanicsS2CPacket.BANNER_EXECUTION) {
                    com.saofulldive.client.renderer.post.SaoCombatPostProcessManager.triggerImpactFlash(0.68F, 35L);
                    finisherCameraPulseTicks = 5;
                    finisherCameraMaxTicks = 5;
                    finisherIsBossLastAttack = false;
                }
                CombatBanner b = new CombatBanner();
                b.type = msg.bannerType();
                b.value = msg.bannerValue();
                b.text = msg.bannerText();
                b.startMs = now;
                b.durationMs = switch (msg.bannerType()) {
                    case SyncCombatMechanicsS2CPacket.BANNER_COOP_SWITCH_IN -> 2600L;
                    case SyncCombatMechanicsS2CPacket.BANNER_EXECUTION -> 2400L;
                    case SyncCombatMechanicsS2CPacket.BANNER_LAST_ATTACK_FINISH -> 3200L;
                    case SyncCombatMechanicsS2CPacket.BANNER_BATTLE_HEALING_UNLOCK -> 3600L;
                    case SyncCombatMechanicsS2CPacket.BANNER_PARRY_SWITCH_LESSON -> 3100L;
                    case SyncCombatMechanicsS2CPacket.BANNER_DUEL_RESULT -> 3800L;
                    default -> 2100L;
                };
                activeBanner = b;
            }
        }
    }

    public static void recordLookedAtTarget(int entityId) {
        if (entityId >= 0) {
            lastCombatTargetId = entityId;
            lastCombatTargetMs = System.currentTimeMillis();
        }
    }

    @Nullable
    public static LivingEntity getLastCombatTarget(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        int id = lastCombatTargetId;
        if (id < 0 || System.currentTimeMillis() - lastCombatTargetMs > 5000L) return null;
        Entity ent = mc.level.getEntity(id);
        if (ent instanceof LivingEntity living && living != mc.player && living.isAlive()
                && mc.player.distanceToSqr(living) <= 18.0D * 18.0D) {
            return living;
        }
        return null;
    }

    @Nullable
    public static EntityCombatState getEntityState(int entityId) {
        EntityCombatState st = ENTITY_STATES.get(entityId);
        if (st == null) return null;
        if (System.currentTimeMillis() - st.lastUpdateMs > 12000L
                && st.weaponBreakStage == 0
                && st.staggerTicks <= 0
                && (st.staminaRatio < 0.0F || st.staminaRatio >= 0.995F)) {
            return null;
        }
        return st;
    }

    public static int getWeaponBreakStage(int entityId) {
        EntityCombatState st = ENTITY_STATES.get(entityId);
        return st != null ? st.weaponBreakStage : 0;
    }

    public static boolean isEntityStaggered(int entityId) {
        EntityCombatState st = ENTITY_STATES.get(entityId);
        return st != null && st.staggerTicks > 0;
    }

    @Nullable
    public static CombatBanner getActiveBanner() {
        CombatBanner b = activeBanner;
        if (b == null) return null;
        if (System.currentTimeMillis() - b.startMs > b.durationMs) {
            activeBanner = null;
            return null;
        }
        return b;
    }

    public static long getLastBattleHealingPulseMs() {
        return lastBattleHealingPulseMs;
    }

    public static int getLastBattleHealingAmount() {
        return lastBattleHealingAmount;
    }

    /**
     * Finds the best stance-broken / staggered enemy in front within Execution range.
     */
    @Nullable
    public static LivingEntity findExecutionCandidate(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        if (mc.crosshairPickEntity instanceof LivingEntity picked && picked.isAlive()
                && isEntityStaggered(picked.getId())) {
            double maxRange = 4.8D + picked.getBbWidth() * 0.6D;
            if (mc.player.distanceToSqr(picked) <= maxRange * maxRange) {
                return picked;
            }
        }
        AABB box = mc.player.getBoundingBox().inflate(6.0D);
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        var look = mc.player.getLookAngle().normalize();
        for (LivingEntity e : mc.level.getEntitiesOfClass(LivingEntity.class, box,
                ent -> ent != mc.player && ent.isAlive() && isEntityStaggered(ent.getId()))) {
            double maxRange = 4.8D + e.getBbWidth() * 0.6D;
            var to = e.getEyePosition().subtract(mc.player.getEyePosition());
            double dist = to.length();
            if (dist > maxRange || dist < 0.01D) continue;
            double dot = look.dot(to.scale(1.0D / dist));
            if (dot < 0.35D && dist > 2.6D) continue;
            double score = dist * (1.7D - Math.max(0.0D, dot));
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) return;

        if (finisherCameraPulseTicks > 0) {
            finisherCameraPulseTicks--;
        }

        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Integer, EntityCombatState>> it = ENTITY_STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, EntityCombatState> entry = it.next();
            EntityCombatState st = entry.getValue();
            if (st.staggerTicks > 0) {
                st.staggerTicks--;
            }
            Entity ent = level.getEntity(entry.getKey());
            if (!(ent instanceof LivingEntity living) || !living.isAlive()) {
                if (now - st.lastUpdateMs > 4000L) {
                    it.remove();
                }
            }
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ENTITY_STATES.clear();
        activeBanner = null;
        lastBattleHealingPulseMs = 0L;
        lastCombatTargetId = -1;
        lastCombatTargetMs = 0L;
        lastExecutionRequestMs = 0L;
        finisherCameraPulseTicks = 0;
        com.saofulldive.client.input.CombatInputBuffer.clear();
        com.saofulldive.client.gui.screen.SaoInventoryScreen.clearClientDuelState();
        com.saofulldive.client.gui.screen.SaoInventoryScreen.clearPendingGuildInvite();
        com.saofulldive.common.cardinal.SaoSocialManager.leaveGuild();
    }

    @SubscribeEvent
    public static void onComputeFinisherFov(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFov event) {
        int rem = finisherCameraPulseTicks;
        if (rem <= 0) return;
        float progress = Mth.clamp((rem - (float) event.getPartialTick()) / Math.max(1.0F, (float) finisherCameraMaxTicks), 0.0F, 1.0F);
        float env = (float) Math.sin(progress * Math.PI);
        float zoom = finisherIsBossLastAttack ? -10.5F : -7.0F;
        event.setFOV(Math.max(32.0D, event.getFOV() + zoom * env));
    }

    @SubscribeEvent
    public static void onComputeFinisherAngles(net.neoforged.neoforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        int rem = finisherCameraPulseTicks;
        if (rem <= 0 || com.saofulldive.client.cinematic.ClientCinematicManager.isDetachedCameraActive()) return;
        float progress = Mth.clamp((rem - (float) event.getPartialTick()) / Math.max(1.0F, (float) finisherCameraMaxTicks), 0.0F, 1.0F);
        float env = (float) Math.sin(progress * Math.PI);
        float rollDelta = (finisherIsBossLastAttack ? 2.6F : 1.5F) * env;
        event.setRoll(event.getRoll() + rollDelta);
    }
}
