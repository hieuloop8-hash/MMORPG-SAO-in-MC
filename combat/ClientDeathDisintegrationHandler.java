package com.saofulldive.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.saofulldive.SAOModMain;
import com.saofulldive.client.renderer.effect.SaoPolygonShardManager;
import com.saofulldive.common.network.packet.s2c.SaoPolygonDeathS2CPacket;
import com.saofulldive.core.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import team.lodestar.lodestone.registry.client.LodestoneRenderTypes;
import team.lodestar.lodestone.systems.rendering.rendeertype.RenderTypeToken;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles SAO Polygonal Death Disintegration on the Client:
 * - Cancels Minecraft's default red tint and sideways fall during the 0.3s (300ms) freeze window.
 * - Renders a crystalline cyan freeze shimmer over the frozen corpse.
 * - At t = 0.3s, explodes into 180-320 glowing cyan/translucent 3D polygons + crystal shatter SFX
 *   and hides the corpse model cleanly.
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientDeathDisintegrationHandler {

    private static final ResourceLocation ICE_CRYSTAL_TEX = SAOModMain.rl("textures/vfx/sao_ice_crystal_surface.png");
    private static final RenderType FREEZE_SHELL_TYPE = LodestoneRenderTypes.ADDITIVE_TEXTURE
            .apply(RenderTypeToken.createToken(ICE_CRYSTAL_TEX))
            .withModifier(b -> b.setCullState(LodestoneRenderTypes.NO_CULL))
            .getRenderType();

    public static final class DeathEntry {
        public final int entityId;
        public final long startMs;
        public final long freezeDurationMs;
        public final int colorRgb;
        public final boolean spawnRemainLight;
        public boolean shattered = false;
        public Vec3 lastCenter = Vec3.ZERO;
        public float width = 0.8F;
        public float height = 1.8F;

        DeathEntry(int entityId, long startMs, long freezeDurationMs, int colorRgb, boolean spawnRemainLight) {
            this.entityId = entityId;
            this.startMs = startMs;
            this.freezeDurationMs = freezeDurationMs;
            this.colorRgb = colorRgb;
            this.spawnRemainLight = spawnRemainLight;
        }
    }

    public static final class RemainLightEntry {
        public final Vec3 origin;
        public final long startMs;
        public final long durationMs;

        RemainLightEntry(Vec3 origin, long startMs, long durationMs) {
            this.origin = origin;
            this.startMs = startMs;
            this.durationMs = durationMs;
        }
    }

    private static final Map<Integer, DeathEntry> ENTRIES = new ConcurrentHashMap<>();
    private static final java.util.List<RemainLightEntry> REMAIN_LIGHTS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private ClientDeathDisintegrationHandler() {}

    public static void onDeathPacket(SaoPolygonDeathS2CPacket msg) {
        long freezeMs = msg.freezeTicks() <= 0 ? 0L : Math.max(250L, msg.freezeTicks() * 50L);
        Minecraft mc = Minecraft.getInstance();
        boolean isHumanoidOrPlayer = false;
        if (mc.level != null) {
            Entity probe = mc.level.getEntity(msg.entityId());
            isHumanoidOrPlayer = probe instanceof net.minecraft.world.entity.player.Player
                    || probe instanceof net.minecraft.world.entity.npc.AbstractVillager
                    || (probe != null && probe.hasCustomName());
        }
        DeathEntry entry = new DeathEntry(msg.entityId(), System.currentTimeMillis(), freezeMs, msg.colorRgb(), isHumanoidOrPlayer);
        if (mc.level != null) {
            Entity e = mc.level.getEntity(msg.entityId());
            if (e instanceof LivingEntity living) {
                entry.width = Math.max(0.5F, living.getBbWidth());
                entry.height = Math.max(0.6F, living.getBbHeight());
                entry.lastCenter = living.position().add(0.0D, entry.height * 0.5D, 0.0D);
                living.deathTime = 0;
                living.hurtTime = 0;
            }
            if (freezeMs == 0L) {
                entry.shattered = true;
                SaoPolygonShardManager.spawnDataErasureExplosion(entry.lastCenter, entry.width, entry.height);
                if (entry.spawnRemainLight) {
                    spawnRemainLight(mc.level, entry.lastCenter);
                }
                mc.level.playLocalSound(
                        entry.lastCenter.x, entry.lastCenter.y, entry.lastCenter.z,
                        ModSounds.POLYGON_SHATTER.get(), SoundSource.HOSTILE,
                        1.65F, 0.78F, false
                );
                mc.level.playLocalSound(
                        entry.lastCenter.x, entry.lastCenter.y, entry.lastCenter.z,
                        SoundEvents.GLASS_BREAK, SoundSource.HOSTILE,
                        1.25F, 1.55F, false
                );
            }
        }
        ENTRIES.put(msg.entityId(), entry);
    }

    public static void spawnRemainLight(ClientLevel level, Vec3 pos) {
        if (level == null || pos == null) return;
        REMAIN_LIGHTS.add(new RemainLightEntry(pos.add(0.0D, 0.25D, 0.0D), System.currentTimeMillis(), 4500L));
        level.playLocalSound(pos.x, pos.y, pos.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 1.2F, 1.35F, false);
        level.playLocalSound(pos.x, pos.y, pos.z, SoundEvents.BELL_RESONATE, SoundSource.AMBIENT, 0.7F, 1.85F, false);
    }

    public static boolean isFrozenOrShattered(Entity entity) {
        if (entity == null) return false;
        return ENTRIES.containsKey(entity.getId());
    }

    public static boolean isInFreezePhase(Entity entity) {
        if (entity == null) return false;
        DeathEntry e = ENTRIES.get(entity.getId());
        return e != null && !e.shattered && (System.currentTimeMillis() - e.startMs) < e.freezeDurationMs;
    }

    public static boolean shouldHideAfterShatter(Entity entity) {
        if (entity == null) return false;
        DeathEntry e = ENTRIES.get(entity.getId());
        return e != null && (e.shattered || (System.currentTimeMillis() - e.startMs) >= e.freezeDurationMs);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (mc.isPaused() || level == null) return;

        long now = System.currentTimeMillis();
        // Tick hovering Remain Light orbs (pale blue SAO soul wisps drifting upward)
        if (!REMAIN_LIGHTS.isEmpty()) {
            REMAIN_LIGHTS.removeIf(rl -> (now - rl.startMs) >= rl.durationMs);
            for (RemainLightEntry rl : REMAIN_LIGHTS) {
                float progress = Mth.clamp((now - rl.startMs) / (float) rl.durationMs, 0.0F, 1.0F);
                double y = rl.origin.y + progress * 1.1D + Math.sin(progress * Math.PI * 4.0D) * 0.06D;
                float scale = (1.0F - progress * 0.65F) * 0.42F;
                if (level.random.nextFloat() < 0.65F) {
                    team.lodestar.lodestone.systems.particle.builder.WorldParticleBuilder
                            .create(team.lodestar.lodestone.registry.common.particle.LodestoneParticleTypes.WISP_PARTICLE)
                            .setColorData(team.lodestar.lodestone.systems.particle.data.color.ColorParticleData
                                    .create(new java.awt.Color(0x9EF5FF), new java.awt.Color(0x30B8FF)).build())
                            .setScaleData(team.lodestar.lodestone.systems.particle.data.GenericParticleData.create(scale, 0.0F).build())
                            .setTransparencyData(team.lodestar.lodestone.systems.particle.data.GenericParticleData.create(0.9F * (1.0F - progress), 0.0F).build())
                            .setLifetime(14)
                            .setFullBrightLighting()
                            .spawn(level, rl.origin.x, y, rl.origin.z);
                }
            }
        }

        if (ENTRIES.isEmpty()) return;

        Iterator<Map.Entry<Integer, DeathEntry>> it = ENTRIES.entrySet().iterator();
        while (it.hasNext()) {
            DeathEntry entry = it.next().getValue();
            Entity e = level.getEntity(entry.entityId);
            if (e instanceof LivingEntity living) {
                entry.width = Math.max(0.5F, living.getBbWidth());
                entry.height = Math.max(0.6F, living.getBbHeight());
                entry.lastCenter = living.position().add(0.0D, entry.height * 0.5D, 0.0D);
                // Keep visual death/hurt counters pinned to 0 so no red flash or tilt occurs
                living.deathTime = 0;
                living.hurtTime = 0;
            }

            long elapsed = now - entry.startMs;
            if (!entry.shattered && elapsed >= entry.freezeDurationMs) {
                entry.shattered = true;
                if (entry.freezeDurationMs == 0L) {
                    SaoPolygonShardManager.spawnDataErasureExplosion(entry.lastCenter, entry.width, entry.height);
                } else {
                    SaoPolygonShardManager.spawnDeathDisintegration(
                            entry.lastCenter, entry.width, entry.height, entry.colorRgb
                    );
                }
                if (entry.spawnRemainLight) {
                    spawnRemainLight(level, entry.lastCenter);
                }
                level.playLocalSound(
                        entry.lastCenter.x, entry.lastCenter.y, entry.lastCenter.z,
                        ModSounds.POLYGON_SHATTER.get(), SoundSource.HOSTILE,
                        1.45F, 0.95F + level.random.nextFloat() * 0.2F, false
                );
                level.playLocalSound(
                        entry.lastCenter.x, entry.lastCenter.y, entry.lastCenter.z,
                        SoundEvents.GLASS_BREAK, SoundSource.HOSTILE,
                        1.1F, 1.35F, false
                );
            }

            // Retain hide state until entity is removed from client world (or 3s max)
            if (elapsed > 3000L && e == null) {
                it.remove();
            } else if (elapsed > 5000L) {
                it.remove();
            }
        }
    }

    /**
     * Renders a subtle glowing crystalline lattice / freeze aura around frozen dying entities during the 0.3s hold.
     */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || ENTRIES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;

        long now = System.currentTimeMillis();
        boolean anyFrozen = false;
        for (DeathEntry entry : ENTRIES.values()) {
            if (!entry.shattered && (now - entry.startMs) < entry.freezeDurationMs) {
                anyFrozen = true;
                break;
            }
        }
        if (!anyFrozen) return;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(FREEZE_SHELL_TYPE);

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);

        for (DeathEntry entry : ENTRIES.values()) {
            if (entry.shattered) continue;
            long elapsed = now - entry.startMs;
            if (elapsed >= entry.freezeDurationMs) continue;

            Entity entity = level.getEntity(entry.entityId);
            if (!(entity instanceof LivingEntity living)) continue;

            float p = Mth.clamp((float) elapsed / (float) entry.freezeDurationMs, 0.0F, 1.0F);
            int r = (entry.colorRgb >> 16) & 0xFF;
            int g = (entry.colorRgb >> 8) & 0xFF;
            int b = entry.colorRgb & 0xFF;
            int a = Math.round(95.0F + 115.0F * p);

            AABB box = living.getBoundingBox().inflate(0.06D);
            Matrix4f mat = poseStack.last().pose();
            emitCrystallineShell(mat, vc, box, r, g, b, a);
        }

        buffers.endBatch(FREEZE_SHELL_TYPE);
        poseStack.popPose();
    }

    private static void emitCrystallineShell(Matrix4f mat, VertexConsumer vc, AABB box, int r, int g, int b, int a) {
        double cx = (box.minX + box.maxX) * 0.5D;
        double cz = (box.minZ + box.maxZ) * 0.5D;
        double rx = Math.max(0.28D, (box.maxX - box.minX) * 0.56D);
        double rz = Math.max(0.28D, (box.maxZ - box.minZ) * 0.56D);
        float y0 = (float) box.minY;
        float yMid = (float) (box.minY + (box.maxY - box.minY) * 0.78D);
        float yTop = (float) (box.maxY + 0.22D);
        int sides = 8;
        for (int i = 0; i < sides; i++) {
            double a0 = (Math.PI * 2.0D * i) / sides;
            double a1 = (Math.PI * 2.0D * (i + 1)) / sides;
            float u0 = (float) i / (float) sides;
            float u1 = (float) (i + 1) / (float) sides;
            float bx0 = (float) (cx + Math.cos(a0) * rx);
            float bz0 = (float) (cz + Math.sin(a0) * rz);
            float bx1 = (float) (cx + Math.cos(a1) * rx);
            float bz1 = (float) (cz + Math.sin(a1) * rz);
            float mx0 = (float) (cx + Math.cos(a0) * rx * 0.90D);
            float mz0 = (float) (cz + Math.sin(a0) * rz * 0.90D);
            float mx1 = (float) (cx + Math.cos(a1) * rx * 0.90D);
            float mz1 = (float) (cz + Math.sin(a1) * rz * 0.90D);
            quadUv(mat, vc, bx0, y0, bz0, bx1, y0, bz1, mx1, yMid, mz1, mx0, yMid, mz0, u0, 1.0F, u1, 0.22F, r, g, b, a);
            quadUv(mat, vc, mx0, yMid, mz0, mx1, yMid, mz1, (float) cx, yTop, (float) cz, (float) cx, yTop, (float) cz, u0, 0.22F, u1, 0.0F, Math.min(255, r + 40), Math.min(255, g + 35), 255, a);
        }
    }

    private static void quadUv(Matrix4f mat, VertexConsumer vc,
                               float ax, float ay, float az, float bx, float by, float bz,
                               float cx, float cy, float cz, float dx, float dy, float dz,
                               float u0, float v0, float u1, float v1,
                               int r, int g, int b, int a) {
        vc.addVertex(mat, ax, ay, az).setColor(r, g, b, a).setUv(u0, v0).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, bx, by, bz).setColor(r, g, b, a).setUv(u1, v0).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, cx, cy, cz).setColor(r, g, b, a).setUv(u1, v1).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, dx, dy, dz).setColor(r, g, b, a).setUv(u0, v1).setLight(LightTexture.FULL_BRIGHT);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ENTRIES.clear();
        REMAIN_LIGHTS.clear();
    }
}
