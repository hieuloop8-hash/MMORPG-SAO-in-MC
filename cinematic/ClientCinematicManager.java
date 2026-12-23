package com.saofulldive.client.cinematic;

import com.saofulldive.common.combat.winter.WinterCadenceTiming;
import com.saofulldive.common.combat.skill.SaoSwordSkillAnimations;
import com.saofulldive.common.quest.floorone.FloorOneRaidTiming;
import com.saofulldive.client.combat.ClientWinterCadenceManager;
import com.saofulldive.SAOModMain;
import com.saofulldive.client.combat.ClientSwordSkillManager;
import com.saofulldive.client.gui.overlay.SystemAlertOverlay;
import com.saofulldive.common.combat.skill.SwordSkillCutsceneRegistry;
import com.saofulldive.common.combat.skill.SwordSkillCutsceneRegistry.CutsceneProfile;
import com.saofulldive.common.network.packet.s2c.PlayCinematicS2CPacket;
import com.saofulldive.common.network.packet.s2c.PlayCinematicS2CPacket.SceneType;
import com.saofulldive.core.config.SAOClientConfig;
import com.saofulldive.core.registry.ModParticles;
import com.saofulldive.core.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side SaoCinematicEngine:
 * - Tách camera trực tiếp sang góc quay thứ 3 điện ảnh ngay trước mặt Boss (kiểu Soulsborne / Monster Hunter / Genshin)
 * - Có nhịp pre-delay chuyển cảnh (letterbox + film-cut blink), giữ khung hình quay quanh Boss, rồi bay mượt về người chơi
 * - Chống xuyên tường bằng raycast từ tâm Boss ra vị trí camera
 * - Hỗ trợ Skip bằng SPACE / ESC sau khoảng grace an toàn
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientCinematicManager {

    private static final int SKIP_GRACE_TICKS = 18;

    public static final int INTRO_PRE_DELAY_TICKS = 16;   // ~0.8s: cửa đóng + letterbox + chuyển cắt cảnh sang Boss
    public static final int INTRO_RETURN_TICKS = 22;      // ~1.1s: bay mượt từ Boss về góc nhìn người chơi
    public static final int PHASE_PRE_DELAY_TICKS = 8;    // ~0.4s: nhá chớp chuyển pha rồi cắt thẳng vào mặt Boss
    public static final int PHASE_RETURN_TICKS = 16;      // ~0.8s: thu nhanh về người chơi
    public static final int CLEAR_PRE_DELAY_TICKS = 12;   // ~0.6s: vỡ đa giác rồi cắt sang cột sáng
    public static final int CLEAR_RETURN_TICKS = 20;      // ~1.0s: bay mượt về người chơi
    public static final int ENDING_PRE_DELAY_TICKS = 18;  // ~0.9s: mở màn hoàng hôn
    public static final int ENDING_RETURN_TICKS = 26;     // ~1.3s: thu về người chơi
    public static final int WINTER_BURST_PRE_DELAY_TICKS = 0; // Cắt thẳng cận mặt ngay lập tức như Genshin Impact
    public static final int WINTER_BURST_RETURN_TICKS = 11;   // ~0.55s: lướt mượt về góc nhìn chiến đấu sau khi nổ Nộ

    public record CameraShot(Vec3 pos, float yaw, float pitch, float roll, boolean detached) {}

    public static final class ActiveScene {
        public final SceneType type;
        public final String bossKey;
        public final int floorNumber;
        public final int phaseNumber;
        public final int targetEntityId;
        public final double anchorX;
        public final double anchorY;
        public final double anchorZ;
        public final int durationTicks;
        public final boolean skippable;
        public final String title;
        public final String subtitle;
        public final String extraInfo;
        @Nullable
        public final CutsceneProfile skillProfile;

        public int elapsedTicks = 0;
        public float startYaw = 0.0F;
        public float startPitch = 0.0F;
        public boolean cutCuePlayed = false;
        public boolean titleCuePlayed = false;
        public boolean lateCuePlayed = false;

        // Cache shot của frame hiện tại để ComputeCameraAngles đồng bộ tuyệt đối với CameraMixin
        @Nullable
        public CameraShot lastComputedShot = null;

        ActiveScene(PlayCinematicS2CPacket packet, float startYaw, float startPitch) {
            this.type = packet.sceneType();
            this.bossKey = packet.bossKey();
            this.floorNumber = packet.floorNumber();
            this.phaseNumber = packet.phaseNumber();
            this.targetEntityId = packet.targetEntityId();
            this.anchorX = packet.anchorX();
            this.anchorY = packet.anchorY();
            this.anchorZ = packet.anchorZ();
            this.durationTicks = Math.max(20, packet.durationTicks());
            this.skippable = packet.skippable();
            this.title = packet.title();
            this.subtitle = packet.subtitle();
            this.extraInfo = packet.extraInfo();
            if ("f1_departure".equals(bossKey) && "terrace".equals(extraInfo))
                elapsedTicks=FloorOneRaidTiming.REUNION;
            this.skillProfile = packet.sceneType() == SceneType.SWORD_SKILL_ULTIMATE
                    ? SwordSkillCutsceneRegistry.get(packet.bossKey())
                    : null;
            this.startYaw = startYaw;
            this.startPitch = startPitch;
        }

        public int preDelayTicks() {
            return switch (type) {
                case BOSS_INTRO -> Math.min(INTRO_PRE_DELAY_TICKS, durationTicks / 4);
                case BOSS_PHASE_TRANSITION -> Math.min(PHASE_PRE_DELAY_TICKS, durationTicks / 5);
                case FLOOR_CLEAR -> Math.min(CLEAR_PRE_DELAY_TICKS, durationTicks / 5);
                case AINCRAD_ENDING -> Math.min(ENDING_PRE_DELAY_TICKS, durationTicks / 6);
                case WINTER_BURST, SWORD_SKILL_ULTIMATE -> WINTER_BURST_PRE_DELAY_TICKS;
                case STOP -> 0;
            };
        }

        public int returnTicks() {
            return switch (type) {
                case BOSS_INTRO -> Math.min(INTRO_RETURN_TICKS, durationTicks / 3);
                case BOSS_PHASE_TRANSITION -> Math.min(PHASE_RETURN_TICKS, durationTicks / 3);
                case FLOOR_CLEAR -> Math.min(CLEAR_RETURN_TICKS, durationTicks / 3);
                case AINCRAD_ENDING -> Math.min(ENDING_RETURN_TICKS, durationTicks / 4);
                case WINTER_BURST -> phaseNumber == WinterCadenceTiming.VERDICT
                        ? 9 : Math.min(WINTER_BURST_RETURN_TICKS, durationTicks / 4);
                case SWORD_SKILL_ULTIMATE -> {
                    int base = skillProfile != null ? skillProfile.returnTicks() : 9;
                    yield Math.min(base, Math.max(6, durationTicks / 3));
                }
                case STOP -> 0;
            };
        }

        public float elapsed(float partialTick) {
            return Math.min(durationTicks, elapsedTicks + partialTick);
        }

        public float progress(float partialTick) {
            return Mth.clamp(elapsed(partialTick) / (float) durationTicks, 0.0F, 1.0F);
        }

        /**
         * Tiến độ nằm trong đoạn quay trực tiếp vào Boss (0.0 -> 1.0), trừ khoảng pre-delay và return.
         */
        public float showcaseProgress(float partialTick) {
            float e = elapsed(partialTick);
            float start = preDelayTicks();
            float end = Math.max(start + 1.0F, durationTicks - returnTicks());
            return Mth.clamp((e - start) / (end - start), 0.0F, 1.0F);
        }

        public boolean isDetachedCameraPhase(float partialTick) {
            if (type == SceneType.STOP) return false;
            float e = elapsed(partialTick);
            return e >= preDelayTicks() && e < durationTicks;
        }

        public boolean isMovementLocked() {
            // A held strafe key can carry the viewer beyond the actor tracking range.
            if ("f1_departure".equals(bossKey)) return elapsedTicks < durationTicks;
            int unlockAt = Math.max(preDelayTicks() + 6, durationTicks - Math.max(8, returnTicks() / 2));
            return switch (type) {
                case BOSS_INTRO, BOSS_PHASE_TRANSITION -> elapsedTicks < unlockAt;
                case AINCRAD_ENDING -> elapsedTicks < Math.min(75, unlockAt);
                case FLOOR_CLEAR, WINTER_BURST, SWORD_SKILL_ULTIMATE, STOP -> false;
            };
        }
    }

    @Nullable
    private static ActiveScene activeScene = null;

    private ClientCinematicManager() {}

    @Nullable
    public static ActiveScene getActiveScene() {
        return activeScene;
    }

    public static boolean isActive() {
        return activeScene != null && !SystemAlertOverlay.isCutsceneActive();
    }

    public static boolean raidPose(com.saofulldive.common.quest.floorone.FloorOneActor actor, float partial,
                                   yesman.epicfight.api.animation.Pose pose) {
        var s = activeScene;
        if (s == null || pose == null || !actor.raidRig()) return false;
        boolean farewell = "f1_diavel".equals(s.bossKey);
        boolean main = s.targetEntityId == actor.getId();
        float tick = s.elapsed(partial);
        var anim = SaoSwordSkillAnimations.RAID_FALL_REACH;
        int start;
        if (farewell) {
            if (!main && !"W05".equals(actor.point())) return false;
            tick += FloorOneRaidTiming.IMPACT;
            start = main ? 46 : 62;
            if (!main) anim = SaoSwordSkillAnimations.RAID_KNEEL_AID;
        } else if ("f1_departure".equals(s.bossKey)) {
            if (!main && !"W06".equals(actor.point())) return false;
            if (tick >= FloorOneRaidTiming.READ_NAME) {
                start = FloorOneRaidTiming.READ_NAME;
                anim = main ? SaoSwordSkillAnimations.RAID_STEADY : SaoSwordSkillAnimations.RAID_GLANCE;
            } else if (tick >= FloorOneRaidTiming.BOW) {
                start = FloorOneRaidTiming.BOW;
                anim = main ? SaoSwordSkillAnimations.RAID_SURPRISE : SaoSwordSkillAnimations.RAID_APOLOGY;
            } else if (main && tick >= FloorOneRaidTiming.REACH && tick < FloorOneRaidTiming.REUNION) {
                // Sample only the forward reach. Keep the palm against the leaf during its charge.
                float reach = Mth.clamp(Math.min((tick-FloorOneRaidTiming.REACH)/16F,
                        (FloorOneRaidTiming.PUSH+24-tick)/14F),0F,1F);
                start = FloorOneRaidTiming.REACH;
                tick = start + 39*reach;
                anim = SaoSwordSkillAnimations.RAID_STEADY;
            } else if (main && tick >= FloorOneRaidTiming.COLLAR) {
                start = FloorOneRaidTiming.COLLAR;
                anim = SaoSwordSkillAnimations.RAID_COAT;
            } else {
                start = 0;
                anim = main ? SaoSwordSkillAnimations.RAID_OFFER : SaoSwordSkillAnimations.RAID_ANSWER;
            }
        } else return false;
        if (anim == null || anim.isEmpty()) return false;
        var clip = anim.get().getAnimationClip();
        float time = (tick-start)*.05F;
        if (time < 0 || clip == null || clip.getClipTime() <= 0) return false;
        var sample = clip.getPoseInTime(Math.min(time,clip.getClipTime()));
        float blend = Mth.clamp(time*8F,0F,1F);
        if (!farewell || !main) {
            float remaining = clip.getClipTime()*20F-(tick-start);
            blend = Math.min(blend,Mth.clamp(remaining/5F,0F,1F));
        }
        var mixed = yesman.epicfight.api.animation.Pose.interpolatePose(pose,sample,blend);
        mixed.getJointTransformData().forEach(pose::putJointData);
        return true;
    }

    public static boolean isRaidCloseUp() {
        var scene = activeScene;
        return isActive() && "f1_diavel".equals(scene.bossKey) && scene.elapsedTicks >= 59 - FloorOneRaidTiming.IMPACT;
    }

    public static boolean isFloorOneRaidScene() {
        return isActive() && FloorOneRaidScene.handles(activeScene);
    }

    @SubscribeEvent
    public static void hideRaidHud(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre event) {
        if (isFloorOneRaidScene() && event.getName().getNamespace().equals("minecraft"))
            event.setCanceled(true);
    }

    public static boolean isDetachedCameraActive() {
        ActiveScene scene = activeScene;
        return scene != null && !SystemAlertOverlay.isCutsceneActive() && scene.isDetachedCameraPhase(0.0F);
    }

    public static void handlePacket(PlayCinematicS2CPacket packet) {
        if (packet == null || packet.sceneType() == SceneType.STOP) {
            stop();
            return;
        }
        if (SystemAlertOverlay.isCutsceneActive()) {
            return;
        }
        if ((packet.sceneType() == SceneType.SWORD_SKILL_ULTIMATE || packet.sceneType() == SceneType.WINTER_BURST)
                && !SAOClientConfig.isUltimateCutscenesEnabled()) {
            return;
        }
        // Do not overwrite an ongoing Boss Intro / Ending cutscene with a player skill cutscene
        if (activeScene != null
                && (packet.sceneType() == SceneType.SWORD_SKILL_ULTIMATE || packet.sceneType() == SceneType.WINTER_BURST)
                && (activeScene.type == SceneType.BOSS_INTRO
                || activeScene.type == SceneType.BOSS_PHASE_TRANSITION
                || activeScene.type == SceneType.AINCRAD_ENDING)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        com.saofulldive.common.compat.cinematic.SaoCinematicCompatBridge.abortStationScene();
        float yaw = mc.player != null ? mc.player.getYRot() : 0.0F;
        float pitch = mc.player != null ? mc.player.getXRot() : 0.0F;

        activeScene = new ActiveScene(packet, yaw, pitch);
        playInitialSound(mc, activeScene);
    }

    public static void startSceneForTest(PlayCinematicS2CPacket packet) {
        if (packet == null || packet.sceneType() == SceneType.STOP) {
            activeScene = null;
            return;
        }
        activeScene = new ActiveScene(packet, 0.0F, 0.0F);
    }

    public static void stop() {
        activeScene = null;
    }

    public static boolean trySkip() {
        ActiveScene s = activeScene;
        if (s == null || !s.skippable || s.elapsedTicks < SKIP_GRACE_TICKS) {
            return false;
        }
        activeScene = null;
        return true;
    }

    // =========================================================================
    // DETACHED BOSS CAMERA SOLVER (Called by CameraMixin at Camera.setup TAIL)
    // =========================================================================

    @Nullable
    public static CameraShot computeCameraShot(
            BlockGetter level,
            Entity cameraEntity,
            Vec3 defaultCamPos,
            float defaultYaw,
            float defaultPitch,
            float partialTick
    ) {
        ActiveScene scene = activeScene;
        if (scene == null && !SystemAlertOverlay.isCutsceneActive() && cameraEntity != null)
            return FloorOneScene.camera(level, cameraEntity, partialTick, defaultCamPos);
        if (scene == null || SystemAlertOverlay.isCutsceneActive() || cameraEntity == null) {
            return null;
        }

        float elapsed = scene.elapsed(partialTick);
        if (FloorOneRaidScene.handles(scene)) {
            scene.lastComputedShot = FloorOneRaidScene.camera(scene,level,cameraEntity,defaultCamPos,partialTick);
            return scene.lastComputedShot;
        }
        int preDelay = scene.preDelayTicks();
        int retTicks = scene.returnTicks();
        int returnStart = Math.max(preDelay + 1, scene.durationTicks - retTicks);

        Entity targetEntity = resolveTargetEntity(scene);
        Vec3 focus = resolveFocusPosition(scene, targetEntity, partialTick);

        // 1. Giai đoạn PRE-DELAY: giữ vị trí người chơi nhưng xoay nhẹ mắt về hướng Boss trước khi cắt cảnh
        if (elapsed < preDelay) {
            float leadT = smoothstep(elapsed / Math.max(1.0F, (float) preDelay));
            float lookYaw = yawTo(defaultCamPos, focus);
            float lookPitch = Mth.clamp(pitchTo(defaultCamPos, focus), -45.0F, 35.0F);
            float yaw = Mth.rotLerp(leadT * 0.65F, defaultYaw, lookYaw);
            float pitch = Mth.lerp(leadT * 0.65F, defaultPitch, lookPitch);
            float[] shake = computeShakeAngles(scene.type, elapsed, preDelay);
            CameraShot leadShot = new CameraShot(defaultCamPos, yaw + shake[1], pitch + shake[0], shake[2], false);
            scene.lastComputedShot = leadShot;
            return leadShot;
        }

        // 2. Giai đoạn DETACHED BOSS SHOT (+ bay mượt về người chơi ở đoạn cuối)
        float sp = scene.showcaseProgress(partialTick);
        SaoUltimateCutsceneDirector.DirectorFrame skillFrame = resolveSkillDirectorFrame(scene, sp, elapsed);
        Vec3 playerEye = cameraEntity.getEyePosition(partialTick);
        Vec3 heroCamPos = computeDetachedStagePosition(level, cameraEntity, scene, targetEntity, focus, playerEye, sp, skillFrame, partialTick);

        // Điểm nhìn mục tiêu cho góc máy thứ 3
        Vec3 lookTarget = computeDetachedLookTarget(scene, targetEntity, focus, playerEye, sp, skillFrame);
        if (scene.type == SceneType.WINTER_BURST && scene.phaseNumber == WinterCadenceTiming.VERDICT) {
            // Keep the archer on the left third, then frame the server's actual impact point.
            Vec3 mark = new Vec3(scene.anchorX, scene.anchorY + 0.88D, scene.anchorZ);
            Vec3 aim = horizontalUnit(mark.subtract(focus), Vec3.directionFromRotation(0, scene.startYaw));
            Vec3 right = new Vec3(-aim.z, 0, aim.x);
            float draw = smoothstep(Mth.clamp(elapsed / 18F, 0F, 1F));
            float follow = smoothstep(Mth.clamp((elapsed - (WinterCadenceTiming.RELEASE - 2F)) / 6.5F, 0F, 1F));
            Vec3 shoulder = focus.subtract(aim.scale(2.8D - 1.24D * draw))
                    .add(right.scale(1.48D - 0.42D * draw)).add(0, 0.58D + 0.16D * draw, 0);
            Vec3 wide = mark.subtract(aim.scale(5.9D)).add(right.scale(0.85D)).add(0, 1.28D, 0);
            heroCamPos = clipCameraFromFocus(level, cameraEntity, focus, shoulder.lerp(wide, follow));
            Vec3 close = focus.add(right.scale(0.37D)).add(aim.scale(0.62D)).add(0, 0.36D + 0.14D * draw, 0);
            lookTarget = close.lerp(mark.add(0, 0.69D, 0), follow);
        }
        float bossYaw = yawTo(heroCamPos, lookTarget);
        float bossPitch = Mth.clamp(pitchTo(heroCamPos, lookTarget), -55.0F, 45.0F);
        float bossRoll = skillFrame != null ? skillFrame.rollDeg() : computeCinematicRoll(scene.type, sp, elapsed);

        // Nếu đang ở pha bay về người chơi (returnStart -> durationTicks)
        Vec3 finalPos = heroCamPos;
        float finalYaw = bossYaw;
        float finalPitch = bossPitch;
        float finalRoll = bossRoll;
        float returnBlend = 0.0F;

        if (elapsed >= returnStart) {
            float rt = smoothstep(Mth.clamp((elapsed - returnStart) / Math.max(1.0F, (float) retTicks), 0.0F, 1.0F));
            returnBlend = rt;
            finalPos = heroCamPos.lerp(defaultCamPos, rt);
            // Khi bay về người chơi, xoay mượt về hướng người chơi đang nhìn (riêng WINTER_BURST & SWORD_SKILL_ULTIMATE trả thẳng về góc nhìn chiến đấu)
            boolean directCombatReturn = scene.type == SceneType.WINTER_BURST || scene.type == SceneType.SWORD_SKILL_ULTIMATE;
            float returnYaw = (!directCombatReturn && targetEntity != null && targetEntity.isAlive())
                    ? Mth.rotLerp(0.55F, defaultYaw, yawTo(defaultCamPos, focus))
                    : defaultYaw;
            float returnPitch = (!directCombatReturn && targetEntity != null && targetEntity.isAlive())
                    ? Mth.lerp(0.55F, defaultPitch, Mth.clamp(pitchTo(defaultCamPos, focus), -35.0F, 25.0F))
                    : defaultPitch;
            finalYaw = Mth.rotLerp(rt, bossYaw, returnYaw);
            finalPitch = Mth.lerp(rt, bossPitch, returnPitch);
            finalRoll = Mth.lerp(rt, bossRoll, 0.0F);
        }

        float[] shake;
        if (scene.type == SceneType.WINTER_BURST) {
            float age = elapsed - WinterCadenceTiming.impact(scene.phaseNumber);
            float strength = age >= 0F && age < 5F ? (1F - age / 5F) * 0.55F : 0F;
            shake = computeShakeAnglesFromStrength(SAOClientConfig.isReducedFlash() ? 0F : strength, elapsed, preDelay);
        } else {
            shake = skillFrame != null
                    ? computeShakeAnglesFromStrength(skillFrame.shakeStrength() * (1.0F - returnBlend), elapsed, preDelay)
                    : computeShakeAngles(scene.type, elapsed, preDelay);
        }
        CameraShot shot = new CameraShot(
                finalPos,
                finalYaw + shake[1],
                Mth.clamp(finalPitch + shake[0], -85.0F, 85.0F),
                finalRoll + shake[2],
                true
        );
        scene.lastComputedShot = shot;
        return shot;
    }

    @Nullable
    private static SaoUltimateCutsceneDirector.DirectorFrame resolveSkillDirectorFrame(ActiveScene scene, float sp, float elapsed) {
        if (scene.type != SceneType.SWORD_SKILL_ULTIMATE) {
            return null;
        }
        CutsceneProfile profile = scene.skillProfile != null
                ? scene.skillProfile
                : SwordSkillCutsceneRegistry.get("night_sky_recollection");
        return profile != null ? SaoUltimateCutsceneDirector.evaluate(profile, sp, elapsed) : null;
    }

    private static Vec3 computeDetachedStagePosition(
            BlockGetter level,
            Entity cameraEntity,
            ActiveScene scene,
            @Nullable Entity targetEntity,
            Vec3 focus,
            Vec3 playerEye,
            float sp,
            @Nullable SaoUltimateCutsceneDirector.DirectorFrame skillFrame,
            float partialTick
    ) {
        float bossWidth = targetEntity != null ? targetEntity.getBbWidth() : 1.8F;
        float bossHeight = targetEntity != null ? targetEntity.getBbHeight() : 3.2F;

        // Xác định hướng mặt trước của Boss (ưu tiên hướng mặt Boss, fallback hướng về phía người chơi)
        Vec3 primaryForward = computePrimaryFrontDirection(targetEntity, focus, playerEye, partialTick);
        Vec3 fallbackToPlayer = horizontalUnit(playerEye.subtract(focus), primaryForward);

        return switch (scene.type) {
            case BOSS_INTRO -> {
                // Góc quay thấp nhìn ngước lên Boss (Hero Establishing Shot kiểu Elden Ring / Monster Hunter)
                double baseDist = Mth.clamp(bossWidth * 2.35D + bossHeight * 1.15D, 5.2D, 10.5D);
                double dist = Mth.lerp(smoothstep(sp), baseDist * 1.16D, baseDist * 0.90D);
                // Quét vòng cung mượt từ bên trái sang bên phải mặt Boss (-26° -> +24°)
                double orbitDeg = Mth.lerp(smoothstep(sp), -26.0D, 24.0D);
                // Nâng máy dần từ thấp (chân/bụng) lên ngang ngực để tôn dáng Boss
                double yOffset = Mth.lerp(smoothstep(sp), -bossHeight * 0.24D, bossHeight * 0.14D);

                Vec3 desired = computeOrbitPoint(focus, primaryForward, dist, orbitDeg, yOffset);
                Vec3 clipped = clipCameraFromFocus(level, cameraEntity, focus, desired);
                // Nếu hướng mặt Boss bị sát tường quá (< 2.8 block), tự xoay sang phía hướng về người chơi
                if (clipped.distanceTo(focus) < 2.8D) {
                    Vec3 altDesired = computeOrbitPoint(focus, fallbackToPlayer, dist, orbitDeg * 0.6D, yOffset);
                    clipped = clipCameraFromFocus(level, cameraEntity, focus, altDesired);
                }
                yield clipped;
            }
            case BOSS_PHASE_TRANSITION -> {
                // Cận cảnh kịch tính trực diện Boss khi rút Nodachi / gầm chuyển pha
                double baseDist = Mth.clamp(bossWidth * 1.95D + bossHeight * 0.95D, 4.2D, 8.2D);
                double dist = Mth.lerp(smoothstep(sp), baseDist * 1.08D, baseDist * 0.82D);
                double orbitDeg = Mth.lerp(smoothstep(sp), 24.0D, -22.0D);
                double yOffset = Mth.lerp(smoothstep(sp), -bossHeight * 0.22D, bossHeight * 0.08D);

                Vec3 desired = computeOrbitPoint(focus, primaryForward, dist, orbitDeg, yOffset);
                Vec3 clipped = clipCameraFromFocus(level, cameraEntity, focus, desired);
                if (clipped.distanceTo(focus) < 2.5D) {
                    Vec3 altDesired = computeOrbitPoint(focus, fallbackToPlayer, dist, orbitDeg * 0.5D, yOffset);
                    clipped = clipCameraFromFocus(level, cameraEntity, focus, altDesired);
                }
                yield clipped;
            }
            case FLOOR_CLEAR -> {
                // Quay vòng cung rộng quanh cột sáng chiến thắng tại nơi Boss tan biến
                double dist = Mth.lerp(smoothstep(sp), 6.8D, 9.2D);
                double orbitDeg = Mth.lerp(sp, -35.0D, 40.0D);
                double yOffset = Mth.lerp(smoothstep(sp), 0.6D, 3.4D);
                Vec3 desired = computeOrbitPoint(focus, fallbackToPlayer, dist, orbitDeg, yOffset);
                yield clipCameraFromFocus(level, cameraEntity, focus, desired);
            }
            case AINCRAD_ENDING -> {
                // Góc quay thứ 3 bay rộng vòng quanh người chơi & ngước lên bầu trời hoàng hôn Aincrad
                Vec3 heroAnchor = new Vec3(playerEye.x, playerEye.y - 0.3D, playerEye.z);
                double baseYawRad = Math.toRadians(scene.startYaw + 180.0F);
                Vec3 backDir = new Vec3(-Math.sin(baseYawRad), 0.0D, Math.cos(baseYawRad));
                double dist = Mth.lerp(smoothstep(sp), 4.6D, 9.8D);
                double orbitDeg = Mth.lerp(sp, -20.0D, 115.0D);
                double yOffset = Mth.lerp(smoothstep(sp), 0.4D, 3.6D);
                Vec3 desired = computeOrbitPoint(heroAnchor, backDir, dist, orbitDeg, yOffset);
                yield clipCameraFromFocus(level, cameraEntity, heroAnchor, desired);
            }
            case WINTER_BURST -> {
                // Clean 2-beat SAO:LR / Genshin Burst framing (zero spin, zero roll, behind-player Beat 2):
                // Beat 1 (0..42%): Steady front-3/4 hero close-up showing Tsaritsa's stance & Polar Star Halo
                // Beat 2 (42..100%): Crisp cut to elevated behind-shoulder wide shot framing Celestial Spear / Sanctuary ahead
                double castYawRad = Math.toRadians(scene.startYaw);
                Vec3 castForward = new Vec3(-Math.sin(castYawRad), 0.0D, Math.cos(castYawRad));
                boolean celestial = scene.phaseNumber >= 2;
                double dist;
                double orbitDeg;
                double yOffset;
                if (sp < 0.42F) {
                    float t1 = smoothstep(sp / 0.42F);
                    dist = Mth.lerp(t1, 2.22D, 1.98D);
                    orbitDeg = celestial ? Mth.lerp(t1, -24.0D, -16.0D) : Mth.lerp(t1, 24.0D, 16.0D);
                    yOffset = Mth.lerp(t1, 0.06D, 0.16D);
                } else {
                    float t2 = smoothstep((sp - 0.42F) / 0.58F);
                    dist = Mth.lerp(t2, celestial ? 4.70D : 4.45D, celestial ? 5.65D : 5.25D);
                    orbitDeg = celestial ? Mth.lerp(t2, 150.0D, 162.0D) : Mth.lerp(t2, -150.0D, -162.0D);
                    yOffset = Mth.lerp(t2, celestial ? 1.45D : 1.20D, celestial ? 1.95D : 1.60D);
                }
                Vec3 desired = computeOrbitPoint(focus, castForward, dist, orbitDeg, yOffset);
                Vec3 clipped = clipCameraFromFocus(level, cameraEntity, focus, desired);
                if (clipped.distanceTo(focus) < 1.25D) {
                    Vec3 altDesired = computeOrbitPoint(focus, castForward, dist, orbitDeg + 115.0D, yOffset + 0.35D);
                    clipped = clipCameraFromFocus(level, cameraEntity, focus, altDesired);
                }
                yield clipped;
            }
            case SWORD_SKILL_ULTIMATE -> {
                double castYawRad = Math.toRadians(scene.startYaw);
                Vec3 castForward = new Vec3(-Math.sin(castYawRad), 0.0D, Math.cos(castYawRad));
                double dist = skillFrame != null ? skillFrame.distance() : 3.2D;
                double orbitDeg = skillFrame != null ? skillFrame.orbitDeg() : -20.0D;
                double yOffset = skillFrame != null ? skillFrame.yOffset() : 0.45D;
                Vec3 desired = computeOrbitPoint(focus, castForward, dist, orbitDeg, yOffset);
                Vec3 clipped = clipCameraFromFocus(level, cameraEntity, focus, desired);
                if (clipped.distanceTo(focus) < 1.25D) {
                    // Fallback né tường mượt trong dungeon/hành lang hẹp
                    Vec3 altDesired = computeOrbitPoint(focus, castForward, dist, orbitDeg + 115.0D, yOffset + 0.35D);
                    clipped = clipCameraFromFocus(level, cameraEntity, focus, altDesired);
                    if (clipped.distanceTo(focus) < 1.05D) {
                        Vec3 backFallback = computeOrbitPoint(focus, castForward, Math.min(3.2D, dist), 165.0D, Math.max(0.85D, yOffset));
                        clipped = clipCameraFromFocus(level, cameraEntity, focus, backFallback);
                    }
                }
                yield clipped;
            }
            case STOP -> playerEye;
        };
    }

    private static Vec3 computeDetachedLookTarget(
            ActiveScene scene,
            @Nullable Entity targetEntity,
            Vec3 focus,
            Vec3 playerEye,
            float sp,
            @Nullable SaoUltimateCutsceneDirector.DirectorFrame skillFrame
    ) {
        float bossHeight = targetEntity != null ? targetEntity.getBbHeight() : 3.2F;
        return switch (scene.type) {
            case BOSS_INTRO -> focus.add(0.0D, Mth.lerp(smoothstep(sp), -bossHeight * 0.12D, bossHeight * 0.16D), 0.0D);
            case BOSS_PHASE_TRANSITION -> focus.add(0.0D, bossHeight * 0.12D, 0.0D);
            case FLOOR_CLEAR -> focus.add(0.0D, Mth.lerp(smoothstep(sp), 0.8D, 3.2D), 0.0D);
            case AINCRAD_ENDING -> new Vec3(
                    playerEye.x,
                    playerEye.y + Mth.lerp(smoothstep(sp), 0.2D, 7.5D),
                    playerEye.z
            );
            case WINTER_BURST -> {
                double castYawRad = Math.toRadians(scene.startYaw);
                Vec3 castForward = new Vec3(-Math.sin(castYawRad), 0.0D, Math.cos(castYawRad));
                if (sp < 0.42F) {
                    yield focus.add(0.0D, 0.34D, 0.0D);
                }
                yield focus.add(castForward.scale(2.2D)).add(0.0D, scene.phaseNumber >= 2 ? 0.55D : 0.35D, 0.0D);
            }
            case SWORD_SKILL_ULTIMATE -> {
                if (skillFrame != null) {
                    double castYawRad = Math.toRadians(scene.startYaw);
                    Vec3 castForward = new Vec3(-Math.sin(castYawRad), 0.0D, Math.cos(castYawRad));
                    yield focus.add(castForward.scale(skillFrame.lookForwardOffset())).add(0.0D, skillFrame.lookLift(), 0.0D);
                }
                yield focus.add(0.0D, 0.28D, 0.0D);
            }
            case STOP -> focus;
        };
    }

    public static Vec3 computeOrbitPoint(Vec3 center, Vec3 baseHorizontalDir, double distance, double orbitDeg, double yOffset) {
        Vec3 dir = horizontalUnit(baseHorizontalDir, new Vec3(0.0D, 0.0D, 1.0D));
        double rad = Math.toRadians(orbitDeg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double rx = dir.x * cos - dir.z * sin;
        double rz = dir.x * sin + dir.z * cos;
        return new Vec3(
                center.x + rx * distance,
                center.y + yOffset,
                center.z + rz * distance
        );
    }

    private static Vec3 computePrimaryFrontDirection(@Nullable Entity targetEntity, Vec3 focus, Vec3 playerEye, float partialTick) {
        if (targetEntity instanceof LivingEntity living) {
            float bodyYaw = Mth.rotLerp(partialTick, living.yBodyRotO, living.yBodyRot);
            double rad = Math.toRadians(bodyYaw);
            Vec3 facing = new Vec3(-Math.sin(rad), 0.0D, Math.cos(rad));
            if (facing.lengthSqr() > 1.0E-4D) {
                return facing.normalize();
            }
        } else if (targetEntity != null) {
            float yaw = targetEntity.getViewYRot(partialTick);
            double rad = Math.toRadians(yaw);
            Vec3 facing = new Vec3(-Math.sin(rad), 0.0D, Math.cos(rad));
            if (facing.lengthSqr() > 1.0E-4D) {
                return facing.normalize();
            }
        }
        return horizontalUnit(playerEye.subtract(focus), new Vec3(0.0D, 0.0D, 1.0D));
    }

    private static Vec3 horizontalUnit(Vec3 vec, Vec3 fallback) {
        double len = Math.sqrt(vec.x * vec.x + vec.z * vec.z);
        if (len < 1.0E-4D) {
            return fallback;
        }
        return new Vec3(vec.x / len, 0.0D, vec.z / len);
    }

    public static Vec3 clipCameraFromFocus(BlockGetter level, Entity entity, Vec3 focus, Vec3 desiredCamPos) {
        if (level == null) return desiredCamPos;
        HitResult hit = level.clip(new ClipContext(
                focus,
                desiredCamPos,
                ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE,
                entity
        ));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 hitPos = hit.getLocation();
            Vec3 toFocus = focus.subtract(hitPos);
            double dist = toFocus.length();
            if (dist > 0.45D) {
                return hitPos.add(toFocus.normalize().scale(0.42D));
            }
            return hitPos;
        }
        return desiredCamPos;
    }

    // =========================================================================
    // PURE MATH HELPERS (Dễ unit-test & tái sử dụng bởi Overlay + Camera)
    // =========================================================================

    public static float computeLetterboxProgress(SceneType type, float elapsedTicks, int durationTicks) {
        if (durationTicks <= 0) return 0.0F;
        float inTicks = (type == SceneType.WINTER_BURST || type == SceneType.SWORD_SKILL_ULTIMATE) ? 4.0F
                : (type == SceneType.BOSS_PHASE_TRANSITION ? 6.0F : 12.0F);
        float outTicks = type == SceneType.SWORD_SKILL_ULTIMATE ? 9.0F
                : (type == SceneType.WINTER_BURST ? 10.0F
                : (type == SceneType.BOSS_PHASE_TRANSITION ? 12.0F : 16.0F));
        float fadeIn = smoothstep(Mth.clamp(elapsedTicks / inTicks, 0.0F, 1.0F));
        float remaining = Math.max(0.0F, durationTicks - elapsedTicks);
        float fadeOut = smoothstep(Mth.clamp(remaining / outTicks, 0.0F, 1.0F));
        return Math.min(fadeIn, fadeOut);
    }

    /**
     * Màn chớp tối kiểu film-cut ở đúng điểm chuyển từ góc nhìn người chơi sang camera cận cảnh Boss.
     */
    public static float computeCutCurtainAlpha(SceneType type, float elapsedTicks, int preDelayTicks) {
        if (preDelayTicks <= 0 || type == SceneType.STOP || type == SceneType.AINCRAD_ENDING
                || type == SceneType.WINTER_BURST || type == SceneType.SWORD_SKILL_ULTIMATE) {
            return 0.0F;
        }
        float halfWindow = type == SceneType.BOSS_PHASE_TRANSITION ? 4.5F : 6.0F;
        float dist = Math.abs(elapsedTicks - preDelayTicks);
        if (dist >= halfWindow) return 0.0F;
        float peak = type == SceneType.BOSS_PHASE_TRANSITION ? 0.58F : 0.84F;
        return smoothstep(1.0F - dist / halfWindow) * peak;
    }

    public static float computeFovDelta(ActiveScene scene, float partialTick) {
        if (scene == null || scene.durationTicks <= 0) return 0.0F;
        float elapsed = scene.elapsed(partialTick);
        if (scene.type == SceneType.WINTER_BURST) {
            float end = 1F - smoothstep(Mth.clamp((elapsed - scene.durationTicks + scene.returnTicks())
                    / (float) scene.returnTicks(), 0F, 1F));
            if (scene.phaseNumber == WinterCadenceTiming.VERDICT) {
                float draw = smoothstep(Mth.clamp(elapsed / 17F, 0F, 1F));
                float release = smoothstep(Mth.clamp((elapsed - (WinterCadenceTiming.RELEASE - 2F)) / 6F, 0F, 1F));
                return Mth.lerp(release, -12F * draw, 5.5F) * end;
            }
            float cut = smoothstep(Mth.clamp((scene.showcaseProgress(partialTick) - 0.39F) / 0.06F, 0F, 1F));
            return Mth.lerp(cut, -10.5F * smoothstep(Mth.clamp(elapsed / 4F, 0F, 1F)), 3.5F) * end;
        }
        if (scene.type == SceneType.SWORD_SKILL_ULTIMATE) {
            CutsceneProfile profile = scene.skillProfile != null
                    ? scene.skillProfile
                    : SwordSkillCutsceneRegistry.get("night_sky_recollection");
            if (profile != null) {
                float sp = scene.showcaseProgress(partialTick);
                float rawFov = SaoUltimateCutsceneDirector.evaluate(profile, sp, elapsed).fovDelta();
                float fadeIn = smoothstep(Mth.clamp(elapsed / 3.5F, 0.0F, 1.0F));
                int retTicks = scene.returnTicks();
                int returnStart = Math.max(1, scene.durationTicks - retTicks);
                float fadeOut = elapsed >= returnStart
                        ? 1.0F - smoothstep(Mth.clamp((elapsed - returnStart) / Math.max(1.0F, (float) retTicks), 0.0F, 1.0F))
                        : 1.0F;
                return rawFov * fadeIn * fadeOut;
            }
        }
        return computeFovDelta(scene.type, elapsed, scene.durationTicks);
    }

    public static float computeFovDelta(SceneType type, float elapsedTicks, int durationTicks) {
        if (durationTicks <= 0) return 0.0F;
        float p = Mth.clamp(elapsedTicks / (float) durationTicks, 0.0F, 1.0F);
        return switch (type) {
            case BOSS_INTRO -> {
                // Giữ ống kính tele nhẹ (-10°) khi quay Boss để tạo cảm giác điện ảnh
                float env = computeLetterboxProgress(type, elapsedTicks, durationTicks);
                yield -10.5F * env;
            }
            case BOSS_PHASE_TRANSITION -> {
                float env = computeLetterboxProgress(type, elapsedTicks, durationTicks);
                yield -12.0F * env;
            }
            case FLOOR_CLEAR -> 4.5F * (float) Math.sin(p * Math.PI);
            case AINCRAD_ENDING -> 7.0F * computeLetterboxProgress(type, elapsedTicks, durationTicks);
            case WINTER_BURST, SWORD_SKILL_ULTIMATE -> {
                // Restrained SAO:LR / Genshin 2-beat lens: calm tele (-10.5°) on Beat 1 -> calm wide (+3.5°) on Beat 2 -> 0°
                if (p < 0.42F) {
                    float in = smoothstep(Mth.clamp(elapsedTicks / 4.0F, 0.0F, 1.0F));
                    yield -10.5F * in;
                } else if (p < 0.80F) {
                    yield 3.5F;
                } else {
                    float t = smoothstep((p - 0.80F) / 0.20F);
                    yield Mth.lerp(t, 3.5F, 0.0F);
                }
            }
            case STOP -> 0.0F;
        };
    }

    public static float computeImpactFlash(ActiveScene scene, float elapsedTicks) {
        if (scene == null) return 0.0F;
        return computeImpactFlash(scene, elapsedTicks, scene.showcaseProgress(0.0F));
    }

    public static float computeImpactFlash(ActiveScene scene, float elapsedTicks, float sp) {
        if (scene == null) return 0.0F;
        if (scene.type == SceneType.SWORD_SKILL_ULTIMATE && scene.skillProfile != null) {
            return SaoUltimateCutsceneDirector.computeFlashAlpha(scene.skillProfile, sp, elapsedTicks);
        }
        return computeImpactFlash(scene.type, scene.phaseNumber, elapsedTicks);
    }

    public static float computeImpactFlash(SceneType type, float elapsedTicks) {
        return computeImpactFlash(type, 2, elapsedTicks);
    }

    public static float computeImpactFlash(SceneType type, int phaseNumber, float elapsedTicks) {
        return switch (type) {
            case BOSS_INTRO -> {
                // Nhá sáng đỏ đúng nhịp Title Card đập xuống sau khi cắt sang Boss
                float dt = elapsedTicks - (INTRO_PRE_DELAY_TICKS + 8.0F);
                if (dt < 0.0F || dt > 12.0F) yield 0.0F;
                yield (1.0F - dt / 12.0F) * 0.40F;
            }
            case BOSS_PHASE_TRANSITION -> {
                float dt = elapsedTicks - PHASE_PRE_DELAY_TICKS;
                if (dt < 0.0F || dt > 14.0F) yield 0.0F;
                yield (1.0F - dt / 14.0F) * 0.52F;
            }
            case FLOOR_CLEAR -> {
                if (elapsedTicks > 18.0F) yield 0.0F;
                yield (1.0F - elapsedTicks / 18.0F) * 0.58F;
            }
            case AINCRAD_ENDING -> {
                if (elapsedTicks < 24.0F) yield (1.0F - elapsedTicks / 24.0F) * 0.65F;
                yield 0.0F;
            }
            case WINTER_BURST -> {
                // Crisp 2.5-tick Beat 1->2 transition flash + bright cryo burst detonation flash (28t Aurora / 38t Celestial)
                float flash = 0.0F;
                float cutTick = phaseNumber == WinterCadenceTiming.VERDICT ? WinterCadenceTiming.RELEASE
                        : (WinterCadenceTiming.duration(phaseNumber) - WINTER_BURST_RETURN_TICKS) * 0.42F;
                float dtCut = Math.abs(elapsedTicks - cutTick);
                if (dtCut <= 2.5F) {
                    flash = Math.max(flash, (1.0F - dtCut / 2.5F) * 0.36F);
                }
                float impactTick = WinterCadenceTiming.impact(phaseNumber);
                float dt = elapsedTicks - impactTick;
                if (dt >= 0.0F && dt <= 8.0F) {
                    flash = Math.max(flash, (1.0F - dt / 8.0F) * 0.50F);
                }
                yield flash;
            }
            case SWORD_SKILL_ULTIMATE -> elapsedTicks <= 4.0F ? (1.0F - elapsedTicks / 4.0F) * 0.22F : 0.0F;
            case STOP -> 0.0F;
        };
    }

    public static float computeCameraShakeStrength(SceneType type, float elapsedTicks) {
        return switch (type) {
            case BOSS_INTRO -> {
                // Rung nhẹ lúc cửa đóng (tick 2..12) + rung mạnh lúc Title Card / Boss gầm (tick 22..40)
                if (elapsedTicks >= 2.0F && elapsedTicks <= 12.0F) {
                    yield (1.0F - (elapsedTicks - 2.0F) / 10.0F) * 1.0F;
                }
                if (elapsedTicks >= 22.0F && elapsedTicks <= 42.0F) {
                    yield (1.0F - (elapsedTicks - 22.0F) / 20.0F) * 1.65F;
                }
                yield 0.0F;
            }
            case BOSS_PHASE_TRANSITION -> (elapsedTicks >= 7.0F && elapsedTicks <= 28.0F)
                    ? (1.0F - (elapsedTicks - 7.0F) / 21.0F) * 2.1F : 0.0F;
            case FLOOR_CLEAR -> (elapsedTicks <= 12.0F)
                    ? (1.0F - elapsedTicks / 12.0F) * 0.75F : 0.0F;
            case WINTER_BURST -> {
                if (elapsedTicks >= 28.0F && elapsedTicks <= 33.0F) {
                    yield (1.0F - (elapsedTicks - 28.0F) / 5.0F) * 0.85F;
                }
                if (elapsedTicks >= 38.0F && elapsedTicks <= 43.0F) {
                    yield (1.0F - (elapsedTicks - 38.0F) / 5.0F) * 0.95F;
                }
                yield 0.0F;
            }
            case SWORD_SKILL_ULTIMATE, AINCRAD_ENDING, STOP -> 0.0F;
        };
    }

    private static float computeCinematicRoll(SceneType type, float sp, float elapsed) {
        return switch (type) {
            case BOSS_INTRO -> (float) Math.sin(sp * Math.PI) * 1.4F;
            case BOSS_PHASE_TRANSITION -> (float) Math.sin(sp * Math.PI) * -2.2F;
            case FLOOR_CLEAR -> (float) Math.sin(sp * Math.PI) * 0.85F;
            case AINCRAD_ENDING -> (float) Math.sin(elapsed * 0.025F) * 1.2F;
            case WINTER_BURST, SWORD_SKILL_ULTIMATE, STOP -> 0.0F;
        };
    }

    private static float[] computeShakeAngles(SceneType type, float elapsed, int preDelay) {
        return computeShakeAnglesFromStrength(computeCameraShakeStrength(type, elapsed), elapsed, preDelay);
    }

    private static float[] computeShakeAnglesFromStrength(float strength, float elapsed, int preDelay) {
        if (strength <= 0.01F) return new float[]{0.0F, 0.0F, 0.0F};
        if (SAOClientConfig.isReducedFlash()) {
            strength *= 0.45F;
        }
        float t = (elapsed + preDelay * 0.25F) * 2.35F;
        return new float[]{
                (float) Math.sin(t * 2.1F) * strength,
                (float) Math.cos(t * 1.7F) * strength * 0.85F,
                (float) Math.sin(t * 2.9F) * strength * 0.65F
        };
    }

    public static float smoothstep(float x) {
        float t = Mth.clamp(x, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    public static float yawTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
    }

    public static float pitchTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        return (float) (-(Mth.atan2(dy, horiz) * (180.0D / Math.PI)));
    }

    // =========================================================================
    // CLIENT EVENTS
    // =========================================================================

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ActiveScene scene = activeScene;
        if (scene == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        if (mc.player == null || mc.level == null || SystemAlertOverlay.isCutsceneActive()) {
            activeScene = null;
            return;
        }

        if (scene.type == SceneType.WINTER_BURST && (!mc.player.isAlive()
                || !ClientWinterCadenceManager.isEquippedInBattleMode(mc.player))) {
            stop();
            return;
        }
        scene.elapsedTicks++;
        playTimelineCues(mc, scene);

        // Live skill early-abort safety: if player cancelled/parry-cancelled/died mid-skill, glide camera back smoothly
        if (scene.type == SceneType.SWORD_SKILL_ULTIMATE
                && scene.floorNumber == 0
                && scene.elapsedTicks >= 6
                && !ClientSwordSkillManager.isLocalPlayerActive()) {
            int fastForward = Math.max(scene.elapsedTicks, scene.durationTicks - scene.returnTicks());
            scene.elapsedTicks = fastForward;
        }
        // Preview mode (/sao cutscene skill <id>): lock hero body/head facing cleanly into the Beat 1 front-3/4 shot
        if (scene.type == SceneType.SWORD_SKILL_ULTIMATE && scene.floorNumber == 1) {
            mc.player.yBodyRot = scene.startYaw;
            mc.player.yHeadRot = scene.startYaw;
        }

        if (scene.type == SceneType.AINCRAD_ENDING && scene.elapsedTicks % 2 == 0) {
            for (int i = 0; i < 3; i++) {
                double ox = (mc.level.random.nextDouble() - 0.5D) * 18.0D;
                double oy = 3.0D + mc.level.random.nextDouble() * 10.0D;
                double oz = (mc.level.random.nextDouble() - 0.5D) * 18.0D;
                mc.level.addParticle(
                        i == 0 ? ModParticles.SWORD_SPARK.get() : ParticleTypes.END_ROD,
                        mc.player.getX() + ox, mc.player.getY() + oy, mc.player.getZ() + oz,
                        (mc.level.random.nextDouble() - 0.5D) * 0.04D,
                        0.04D + mc.level.random.nextDouble() * 0.05D,
                        (mc.level.random.nextDouble() - 0.5D) * 0.04D
                );
            }
        } else if (scene.type == SceneType.WINTER_BURST && scene.elapsedTicks % 2 == 0) {
            for (int i = 0; i < 2; i++) {
                double ox = (mc.level.random.nextDouble() - 0.5D) * 6.5D;
                double oy = 0.2D + mc.level.random.nextDouble() * 3.8D;
                double oz = (mc.level.random.nextDouble() - 0.5D) * 6.5D;
                mc.level.addParticle(
                        i == 0 ? ParticleTypes.END_ROD : ParticleTypes.SNOWFLAKE,
                        mc.player.getX() + ox, mc.player.getY() + oy, mc.player.getZ() + oz,
                        (mc.level.random.nextDouble() - 0.5D) * 0.04D,
                        -0.02D - mc.level.random.nextDouble() * 0.02D,
                        (mc.level.random.nextDouble() - 0.5D) * 0.04D
                );
            }
        }

        if (scene.elapsedTicks >= scene.durationTicks) {
            activeScene = null;
        }
    }

    /**
     * Khóa góc máy theo đúng CameraShot mà CameraMixin vừa đặt để NeoForge/EpicFight không ghi đè lại góc nhìn người chơi.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (FloorOneScene.align(event)) return;
        ActiveScene scene = activeScene;
        if (scene == null || SystemAlertOverlay.isCutsceneActive()) return;
        CameraShot shot = scene.lastComputedShot;
        if (shot == null) return;

        event.setYaw(shot.yaw());
        event.setPitch(shot.pitch());
        event.setRoll(shot.roll());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (isDetachedCameraActive() || FloorOneScene.active()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (FloorOneScene.active()) { event.setFOV(51.0D); return; }
        ActiveScene scene = activeScene;
        if (scene == null || SystemAlertOverlay.isCutsceneActive()) return;
        if (FloorOneRaidScene.handles(scene)) { event.setFOV(55D); return; }
        float delta = computeFovDelta(scene, (float) event.getPartialTick());
        if (Math.abs(delta) > 0.01F) {
            event.setFOV(Math.max(30.0D, event.getFOV() + delta));
        }
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        ActiveScene scene = activeScene;
        if (scene == null || SystemAlertOverlay.isCutsceneActive()) return;
        float elapsed = scene.elapsed((float) event.getPartialTick());
        float env = computeLetterboxProgress(scene.type, elapsed, scene.durationTicks);
        if (env <= 0.01F) return;

        if (scene.type == SceneType.AINCRAD_ENDING) {
            event.setRed(Mth.lerp(env * 0.82F, event.getRed(), 0.96F));
            event.setGreen(Mth.lerp(env * 0.82F, event.getGreen(), 0.56F));
            event.setBlue(Mth.lerp(env * 0.82F, event.getBlue(), 0.28F));
        } else if (scene.type == SceneType.BOSS_INTRO || scene.type == SceneType.BOSS_PHASE_TRANSITION) {
            float blend = env * (scene.type == SceneType.BOSS_PHASE_TRANSITION ? 0.35F : 0.28F);
            event.setRed(Mth.lerp(blend, event.getRed(), 0.52F));
            event.setGreen(Mth.lerp(blend, event.getGreen(), 0.08F));
            event.setBlue(Mth.lerp(blend, event.getBlue(), 0.10F));
        } else if (scene.type == SceneType.FLOOR_CLEAR) {
            float blend = env * 0.25F;
            event.setRed(Mth.lerp(blend, event.getRed(), 0.88F));
            event.setGreen(Mth.lerp(blend, event.getGreen(), 0.86F));
            event.setBlue(Mth.lerp(blend, event.getBlue(), 0.65F));
        } else if (scene.type == SceneType.WINTER_BURST) {
            // Starry dark glacial twilight atmosphere during Genshin Burst Cutscene
            float blend = env * 0.58F;
            event.setRed(Mth.lerp(blend, event.getRed(), 0.06F));
            event.setGreen(Mth.lerp(blend, event.getGreen(), 0.14F));
            event.setBlue(Mth.lerp(blend, event.getBlue(), 0.32F));
        } else if (scene.type == SceneType.SWORD_SKILL_ULTIMATE && scene.skillProfile != null) {
            float blend = env * scene.skillProfile.fogStrength();
            event.setRed(Mth.lerp(blend, event.getRed(), scene.skillProfile.fogR()));
            event.setGreen(Mth.lerp(blend, event.getGreen(), scene.skillProfile.fogG()));
            event.setBlue(Mth.lerp(blend, event.getBlue(), scene.skillProfile.fogB()));
        }
    }

    @SubscribeEvent
    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        ActiveScene scene = activeScene;
        if (scene == null || SystemAlertOverlay.isCutsceneActive()) return;
        if (!scene.isMovementLocked()) return;

        event.getInput().forwardImpulse = 0.0F;
        event.getInput().leftImpulse = 0.0F;
        event.getInput().up = false;
        event.getInput().down = false;
        event.getInput().left = false;
        event.getInput().right = false;
        event.getInput().jumping = false;
        event.getInput().shiftKeyDown = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onKeyInput(InputEvent.Key event) {
        ActiveScene scene = activeScene;
        if (scene == null || SystemAlertOverlay.isCutsceneActive()) return;
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        if (event.getKey() == GLFW.GLFW_KEY_SPACE || event.getKey() == GLFW.GLFW_KEY_ESCAPE) {
            trySkip();
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stop();
    }

    // =========================================================================
    // INTERNAL HELPERS
    // =========================================================================

    @Nullable
    private static Entity resolveTargetEntity(ActiveScene scene) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && scene.targetEntityId >= 0) {
            Entity entity = mc.level.getEntity(scene.targetEntityId);
            if (entity != null && entity.isAlive()) {
                return entity;
            }
        }
        return null;
    }

    private static Vec3 resolveFocusPosition(ActiveScene scene, @Nullable Entity targetEntity, float partialTick) {
        if (targetEntity != null) {
            Vec3 pos = targetEntity.getPosition(partialTick);
            return new Vec3(pos.x, pos.y + targetEntity.getBbHeight() * 0.56D, pos.z);
        }
        return new Vec3(scene.anchorX, scene.anchorY, scene.anchorZ);
    }

    private static void playInitialSound(Minecraft mc, ActiveScene scene) {
        if (mc.getSoundManager() == null) return;
        switch (scene.type) {
            case BOSS_INTRO -> {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.SYSTEM_WARNING.get(), 1.0F, 0.85F));
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ANVIL_LAND, 0.62F, 0.55F));
            }
            case BOSS_PHASE_TRANSITION -> {
                if ("illfang".equals(scene.bossKey) || "heathcliff".equals(scene.bossKey)) {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ANVIL_PLACE, 1.35F, 0.75F));
                } else {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ENDER_DRAGON_GROWL, 0.90F, 0.75F));
                }
            }
            case FLOOR_CLEAR -> {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.05F, 0.95F));
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.35F, 0.90F));
            }
            case AINCRAD_ENDING -> {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BELL_RESONATE, 0.85F, 0.95F));
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.90F, 0.95F));
            }
            case WINTER_BURST -> {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.55F, 0.90F));
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BEACON_ACTIVATE, 1.35F, 0.65F));
            }
            case SWORD_SKILL_ULTIMATE -> {
                if (scene.floorNumber == 1) {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.45F, 0.85F));
                }
            }
            case STOP -> {}
        }
    }

    private static void playTimelineCues(Minecraft mc, ActiveScene scene) {
        if (mc.getSoundManager() == null) return;
        int preDelay = scene.preDelayTicks();
        if (scene.type == SceneType.BOSS_INTRO) {
            if (!scene.cutCuePlayed && scene.elapsedTicks >= preDelay) {
                scene.cutCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WITHER_SPAWN, 0.68F, 0.45F));
            }
            if (!scene.titleCuePlayed && scene.elapsedTicks >= preDelay + 8) {
                scene.titleCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.END_PORTAL_SPAWN, 0.60F, 0.42F));
            }
        } else if (scene.type == SceneType.BOSS_PHASE_TRANSITION) {
            if (!scene.cutCuePlayed && scene.elapsedTicks >= preDelay) {
                scene.cutCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BEACON_ACTIVATE, 1.25F, 0.75F));
            }
        } else if (scene.type == SceneType.AINCRAD_ENDING) {
            if (!scene.cutCuePlayed && scene.elapsedTicks >= 95) {
                scene.cutCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.15F, 0.90F));
            }
            if (!scene.lateCuePlayed && scene.elapsedTicks >= 205) {
                scene.lateCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BEACON_DEACTIVATE, 1.10F, 0.85F));
            }
        } else if (scene.type == SceneType.WINTER_BURST) {
            int impactTick = WinterCadenceTiming.impact(scene.phaseNumber);
            if (!scene.cutCuePlayed && scene.elapsedTicks >= impactTick) {
                scene.cutCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_CLUSTER_BREAK, 1.20F, 0.95F));
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BELL_RESONATE, 1.50F, 0.75F));
            }
        } else if (scene.type == SceneType.SWORD_SKILL_ULTIMATE && scene.floorNumber == 1 && scene.skillProfile != null) {
            if (!scene.cutCuePlayed && scene.elapsedTicks >= scene.skillProfile.climaxTick()) {
                scene.cutCuePlayed = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BELL_RESONATE, 1.35F, 0.70F));
            }
        }
    }
}
