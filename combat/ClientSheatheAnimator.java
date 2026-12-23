package com.saofulldive.client.combat;

import com.saofulldive.SAOModMain;
import com.saofulldive.common.combat.SwordSheatheManager;
import com.saofulldive.common.network.ModPacketHandler;
import com.saofulldive.common.network.packet.c2s.ToggleSheatheC2SPacket;
import net.minecraft.Util;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.jetbrains.annotations.Nullable;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.model.Armature;
import yesman.epicfight.model.armature.HumanoidArmature;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure procedural client-side animator for SAO sword draw/sheathe motions and relaxed sheathed stance.
 *
 * <p>Why procedural instead of Epic Fight StaticAnimation / LivingMotion overrides:
 * <ul>
 *   <li>Zero interaction with Epic Fight's {@code ConcurrentLinkAnimation}, {@code AnimationClip},
 *       or {@code WeaponCapability.getStyle()} — completely eliminates the 21.17.3 NaN binary-search freeze.</li>
 *   <li>Uses sword-specific carry profiles without changing the equipped item or skill style.</li>
 *   <li>Shares a per-frame timestamp with both item layers and the arm solver.</li>
 * </ul>
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientSheatheAnimator {
    private ClientSheatheAnimator() {}

    public enum AnimType {
        NONE(0L, 0.50F, false),
        DRAW_HIP(760L, 0.42F, false),
        SHEATHE_HIP(1120L, 0.58F, false),
        DRAW_BACK(800L, 0.44F, true),
        SHEATHE_BACK(1180L, 0.58F, true);

        public final long durationMs;
        public final float handoffProgress;
        /** Back path for a single sword or a pair. */
        public final boolean backPath;

        AnimType(long durationMs, float handoffProgress, boolean backPath) {
            this.durationMs = durationMs;
            this.handoffProgress = handoffProgress;
            this.backPath = backPath;
        }

        public boolean isDraw() {
            return this == DRAW_HIP || this == DRAW_BACK;
        }

        public boolean isSheathe() {
            return this == SHEATHE_HIP || this == SHEATHE_BACK;
        }
    }

    /** Sampled procedural upper-body frame + per-region blend weights. */
    public record UpperBodySample(
            SkillPoseFrame frame,
            float torsoWeight,
            float rightArmWeight,
            float leftArmWeight
    ) {}

    private static final long MANUAL_TOGGLE_DEBOUNCE_MS = 250L;
    private static final long AUTO_DRAW_DEBOUNCE_MS = 320L;
    private static final long DRAW_ATTACK_LOCK_MS = 360L;
    private static final long SERVER_ECHO_DEDUP_MS = 260L;

    private static final class PlayerAnimState {
        AnimType animType = AnimType.NONE;
        boolean backMount;
        boolean switchingMount;
        long animStartMs = 0L;
        long attackLockUntilMs = 0L;
        long lastManualToggleReqMs = 0L;
        long lastAutoDrawReqMs = 0L;
    }

    private static final Map<UUID, PlayerAnimState> ANIM_STATES = new ConcurrentHashMap<>();

    // The two item layers and the skeleton can run several milliseconds apart on a slow frame.
    private static long frameTime;

    @SubscribeEvent
    public static void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        frameTime = Util.getMillis();
    }

    private static PlayerAnimState stateOf(UUID uuid) {
        return ANIM_STATES.computeIfAbsent(uuid, ignored -> new PlayerAnimState());
    }

    /** Called by {@link com.saofulldive.client.network.ClientPacketHandlers} on {@code SyncSheatheStateS2CPacket}. */
    public static void onStateSynced(UUID playerUuid, boolean sheathed, boolean animate, boolean backPath) {
        if (playerUuid == null) return;
        PlayerAnimState st = stateOf(playerUuid);
        long now = Util.getMillis();

        if (!animate) {
            // Instant state sync (e.g. Sword Skill unsheathe, login, respawn, inventory change)
            st.animType = AnimType.NONE;
            st.switchingMount = false;
            st.backMount = backPath;
            return;
        }

        AnimType desired = resolveAnimType(sheathed, backPath);
        // Avoid restarting an optimistic local draw animation when server echo arrives ~20-80ms later.
        if (st.animType == desired && (now - st.animStartMs) < SERVER_ECHO_DEDUP_MS) {
            return;
        }

        begin(st, desired, now);
        if (desired.isDraw()) {
            st.attackLockUntilMs = Math.max(st.attackLockUntilMs, now + DRAW_ATTACK_LOCK_MS);
        } else {
            st.attackLockUntilMs = 0L;
        }
    }

    /** Client-side debounce for [X] manual toggle key press. */
    public static boolean requestManualToggle(@Nullable Player player) {
        if (player == null || !SwordSheatheManager.isHoldingScabbardSword(player)) {
            return false;
        }
        PlayerAnimState st = stateOf(player.getUUID());
        long now = Util.getMillis();
        if (now - st.lastManualToggleReqMs < MANUAL_TOGGLE_DEBOUNCE_MS) {
            return false;
        }
        st.lastManualToggleReqMs = now;
        // Sample the key now, before the next movement packet updates sneak state on the server.
        boolean back = player.isShiftKeyDown() || net.minecraft.client.Minecraft.getInstance().options.keyShift.isDown();
        ModPacketHandler.sendToServer(back ? ToggleSheatheC2SPacket.toggleBack() : ToggleSheatheC2SPacket.toggle());
        return true;
    }

    /**
     * Optimistically starts a draw transition when the local player Left-Clicks or Right-Clicks
     * while sheathed, locks basic attacks during the draw, and sends a single debounced C2S packet.
     */
    public static void requestAutoDraw(@Nullable Player player) {
        if (player == null || !player.level().isClientSide()) return;
        if (!SwordSheatheManager.isHoldingScabbardSword(player)) return;

        PlayerAnimState st = stateOf(player.getUUID());
        long now = Util.getMillis();
        if (now - st.lastAutoDrawReqMs < AUTO_DRAW_DEBOUNCE_MS) {
            return;
        }
        st.lastAutoDrawReqMs = now;

        boolean backPath = SwordSheatheManager.usesBackMount(player,
                SwordSheatheManager.computeBackRenderPlan(player, true));
        SwordSheatheManager.setClientOptimisticSheathed(player.getUUID(), false);
        begin(st, resolveAnimType(false, backPath), now);
        st.attackLockUntilMs = now + DRAW_ATTACK_LOCK_MS;

        ModPacketHandler.sendToServer(ToggleSheatheC2SPacket.autoDraw());
    }

    /** Returns true while the local player's basic attack should be held back mid-draw. */
    private static void begin(PlayerAnimState st, AnimType desired, long now) {
        float elapsed = computeProgress(st, now);
        boolean reverse = elapsed >= 0 && elapsed < 1 && st.animType.backPath == desired.backPath
                && st.animType.isDraw() != desired.isDraw();
        st.switchingMount = desired.isSheathe() && st.backMount != desired.backPath;
        st.backMount = desired.backPath;
        st.animType = desired;
        st.animStartMs = now - (reverse ? Math.round((1 - elapsed) * desired.durationMs) : 0L);
    }

    static boolean changingMount(Player player) {
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        return st != null && st.switchingMount && st.animType.isSheathe();
    }

    public static float stowTime(Player player, boolean sheathed) {
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        if (st != null && st.animType.isDraw() && player.swinging && frameTime >= st.attackLockUntilMs) {
            st.animType = AnimType.NONE;
        }
        if (st != null && st.animType != AnimType.NONE && st.animType.isSheathe() == sheathed) {
            float t = computeProgress(st, frameTime);
            if (t >= 0 && t < 1) return st.animType.isDraw() ? 1 - t : t;
        }
        return sheathed ? 1 : 0;
    }

    public static boolean isAttackLocked(@Nullable Player player) {
        if (player == null) return false;
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        boolean locked = st != null && Util.getMillis() < st.attackLockUntilMs;
        if (!locked && st != null && st.animType.isDraw() && player.swinging) st.animType = AnimType.NONE;
        return locked;
    }

    /**
     * Exact timed visibility for hand-held scabbard swords:
     * - During DRAW: hidden until hand reaches hilt ({@code progress >= handoffProgress}), then appears in hand.
     * - During SHEATHE: visible in hand while sliding in, hidden once seated ({@code progress >= handoffProgress}).
     * - Idle: hidden iff logically sheathed.
     */
    public static boolean shouldHideHandItem(@Nullable Player player, InteractionHand hand, @Nullable ItemStack stack) {
        if (player == null || !SwordSheatheManager.hasBackScabbard(stack)) {
            return false;
        }
        boolean logicalSheathed = SwordSheatheManager.isSheathed(player);
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        if (st == null || st.animType == AnimType.NONE) {
            return logicalSheathed;
        }
        float progress = computeProgress(st, frameTime);
        if (progress < 0.0F || progress >= 1.0F) {
            st.animType = AnimType.NONE;
            return logicalSheathed;
        }
        if (st.animType.isSheathe() != logicalSheathed) return logicalSheathed;
        var plan = SwordSheatheManager.computeBackRenderPlan(player, false);
        var entry = hand == InteractionHand.OFF_HAND && plan.secondary() != null ? plan.secondary() : plan.primary();
        if (entry == null || !entry.held() || entry.offHand() != (hand == InteractionHand.OFF_HAND)) return false;
        return SwordCarryMotion.forEntry(player, plan, entry).ownsBlade();
    }

    /**
     * Exact timed visibility for the 3D scabbard model (sheathed-with-sword vs empty):
     * - Stowed weapons (in inventory, not held) are ALWAYS rendered sheathed.
     * - First-person visibility uses the handoff marker. Third person follows SwordCarryMotion.
     */
    public static boolean isScabbardVisuallySheathed(@Nullable Player player, boolean logicalSheathed, boolean held) {
        if (!held || player == null) {
            return true;
        }
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        if (st == null || st.animType == AnimType.NONE) {
            return logicalSheathed;
        }
        float progress = computeProgress(st, frameTime);
        if (progress < 0.0F || progress >= 1.0F) {
            st.animType = AnimType.NONE;
            return logicalSheathed;
        }
        return isVisuallyInScabbard(st.animType, progress, logicalSheathed);
    }

    /** Pure helper: returns whether the blade is visually inside the scabbard at the given animation progress. */
    public static boolean isVisuallyInScabbard(AnimType type, float progress, boolean logicalSheathed) {
        if (type == null || type == AnimType.NONE || !Float.isFinite(progress) || progress < 0.0F || progress >= 1.0F) {
            return logicalSheathed;
        }
        if (type.isDraw()) {
            return progress < type.handoffProgress;
        }
        if (type.isSheathe()) {
            return progress >= type.handoffProgress;
        }
        return logicalSheathed;
    }

    public static AnimType resolveAnimType(boolean targetSheathed, boolean backPath) {
        if (targetSheathed) {
            return backPath ? AnimType.SHEATHE_BACK : AnimType.SHEATHE_HIP;
        }
        return backPath ? AnimType.DRAW_BACK : AnimType.DRAW_HIP;
    }

    /**
     * Returns the active draw/sheathe sample for Vanilla 3rd-person {@code PlayerModel} posing,
     * or {@code null} when no transition is playing.
     */
    @Nullable
    public static UpperBodySample sampleActiveTransition(@Nullable AbstractClientPlayer player) {
        if (player == null || SkillPoseAnimator.isAnimating(player) || !SwordSheatheManager.isHoldingScabbardSword(player)) {
            return null;
        }
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        if (st == null || st.animType == AnimType.NONE) {
            return null;
        }
        float progress = computeProgress(st, frameTime);
        if (progress < 0.0F || progress >= 1.0F) {
            st.animType = AnimType.NONE;
            return null;
        }
        return samplePlayerPose(player, st.animType, progress);
    }

    /**
     * Applies a subtle smooth 1st-person raise/lower slide to the Vanilla held sword
     * while drawing or sheathing (called from {@code RenderHandEvent} when visible).
     */
    public static void applyFirstPersonHandTransform(
            @Nullable Player player,
            InteractionHand hand,
            @Nullable ItemStack stack,
            com.mojang.blaze3d.vertex.PoseStack poseStack
    ) {
        if (player == null || poseStack == null || !SwordSheatheManager.hasBackScabbard(stack)) {
            return;
        }
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        if (st == null || st.animType == AnimType.NONE) {
            return;
        }
        float progress = computeProgress(st, frameTime);
        if (progress < 0.0F || progress >= 1.0F) {
            st.animType = AnimType.NONE;
            return;
        }
        boolean left = (hand == InteractionHand.OFF_HAND) ^ (player.getMainArm() == HumanoidArm.LEFT);
        float side = left ? -1 : 1;
        float t = st.animType.isDraw() ? (1 - progress) / (1 - st.animType.handoffProgress)
                : progress / st.animType.handoffProgress;
        float u = smoothStep(t);
        float arc = Mth.sin(u * Mth.PI);
        if (st.animType.backPath) {
            poseStack.translate(side * (0.62F * u + 0.10F * arc), 0.69F * u, 0.22F * u);
            poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-side * 62 * u));
            poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-32 * arc));
        } else {
            poseStack.translate(-side * 0.53F * u, -0.68F * u + 0.09F * arc, 0.13F * u);
            poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(side * 53 * u));
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-side * 26 * arc));
        }
    }

    /**
     * Blends either the active draw/sheathe transition OR the relaxed unarmed arm stance
     * onto Epic Fight's {@link Pose} (3rd-person and 1st-person).
     * Never runs while an SAO Sword Skill is animating.
     */
    public static void blendIntoEpicFightPose(
            @Nullable Pose pose,
            @Nullable Armature armature,
            @Nullable AbstractClientPlayer player,
            float partialTicks
    ) {
        if (pose == null || !(armature instanceof HumanoidArmature rig) || player == null) {
            return;
        }
        if (SkillPoseAnimator.isAnimating(player)) {
            return;
        }
        if (!SwordSheatheManager.isHoldingScabbardSword(player)) {
            return;
        }

        boolean leftHanded = player.getMainArm() == HumanoidArm.LEFT;
        PlayerAnimState st = ANIM_STATES.get(player.getUUID());
        if (st != null && st.animType != AnimType.NONE) {
            float progress = computeProgress(st, frameTime);
            if (progress >= 0.0F && progress < 1.0F) {
                UpperBodySample sample = samplePlayerPose(player, st.animType, progress);
                EpicFightSkillPose.applyUpperBodyOverlay(
                        pose, rig, sample.frame(), leftHanded,
                        sample.torsoWeight(), sample.rightArmWeight(), sample.leftArmWeight()
                );
                var plan = SwordSheatheManager.computeBackRenderPlan(player, false);
                reachGrip(player, plan, plan.primary(), pose, rig, leftHanded);
                reachGrip(player, plan, plan.secondary(), pose, rig, leftHanded);
                return;
            }
            st.animType = AnimType.NONE;
        }

        // Relaxed unarmed arm posture when sheathed in Epic Fight mode (no LivingMotion mutation!).
        if (SwordSheatheManager.isSheathed(player) && canApplyRelaxedArmStance(player)) {
            float walkPos = player.walkAnimation.position(partialTicks);
            float walkSpeed = player.walkAnimation.speed(partialTicks);
            float ageInTicks = player.tickCount + partialTicks;
            boolean mainScabbard = SwordSheatheManager.hasBackScabbard(player.getMainHandItem());
            boolean offScabbard = SwordSheatheManager.hasBackScabbard(player.getOffhandItem());
            boolean relaxRight = mainScabbard;
            // Also relax the off-hand arm if off-hand holds a scabbard sword OR is empty (clears two-hand/rapier offhand stance).
            boolean relaxLeft = offScabbard || player.getOffhandItem().isEmpty();

            UpperBodySample relaxed = sampleRelaxedSheathedPose(walkPos, walkSpeed, ageInTicks, relaxRight, relaxLeft);
            EpicFightSkillPose.applyUpperBodyOverlay(
                    pose, rig, relaxed.frame(), leftHanded,
                    relaxed.torsoWeight(), relaxed.rightArmWeight(), relaxed.leftArmWeight()
            );
        }
    }

    private static void reachGrip(AbstractClientPlayer player, SwordSheatheManager.BackRenderPlan plan,
                                  SwordSheatheManager.RenderEntry entry, Pose pose, HumanoidArmature rig,
                                  boolean leftHanded) {
        if (entry == null || !entry.held()) return;
        reachGrip(player, entry, SwordCarryMotion.forEntry(player, plan, entry), pose, rig, leftHanded);
    }

    static void reachGrip(LivingEntity player, SwordSheatheManager.RenderEntry entry, SwordCarryMotion.Mount mount,
                          Pose pose, HumanoidArmature rig, boolean leftHanded) {
        if (mount.contact() <= 0 && mount.guideWeight() <= 0) return;
        boolean left = entry.offHand() ^ leftHanded;
        EpicFightSkillPose.reachCarryPoint(pose, rig, mount.handTarget(entry.profile(), left), left, mount.contact());
        if (mount.guideWeight() > 0 && player.getItemInHand(entry.offHand()
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND).isEmpty()) {
            EpicFightSkillPose.reachCarryPoint(pose, rig, mount.guide(), !left, mount.guideWeight(), true);
        }
    }

    private static UpperBodySample samplePlayerPose(AbstractClientPlayer player, AnimType type, float progress) {
        return sampleCarryPose(player, SwordSheatheManager.computeBackRenderPlan(player, false), type, progress);
    }

    static UpperBodySample sampleCarryPose(LivingEntity player, SwordSheatheManager.BackRenderPlan plan,
                                           AnimType type, float progress) {
        var entry = plan.primary() != null && plan.primary().held() ? plan.primary() : plan.secondary();
        if (entry == null) return sampleTransitionPose(type, progress);
        float time = type.isDraw() ? 1 - progress : progress;
        float phase = SwordCarryMotion.phase(entry.profile(), time, plan.isDual() && entry.offHand());
        UpperBodySample primary = sampleTransitionPose(type, type.isDraw() ? 1 - phase : phase);
        SkillPoseFrame f = primary.frame();
        float right = primary.rightArmWeight(), left = primary.leftArmWeight();
        if (entry.offHand()) {
            f.mirror();
            left = right;
            right = player.getMainHandItem().isEmpty() && !type.backPath ? primary.leftArmWeight() : 0;
        } else if (plan.isDual() && plan.secondary().held()) {
            float second = SwordCarryMotion.phase(plan.secondary().profile(), time, true);
            var other = sampleTransitionPose(type, type.isDraw() ? 1 - second : second);
            f.rotation[SkillPoseFrame.LEFT_ARM].set(other.frame().rotation[SkillPoseFrame.LEFT_ARM]);
            f.rotation[SkillPoseFrame.LEFT_ITEM].set(other.frame().rotation[SkillPoseFrame.LEFT_ITEM]);
            f.leftElbow = other.frame().leftElbow;
            left = other.leftArmWeight();
        } else if (type.backPath || !player.getOffhandItem().isEmpty()) {
            left = 0;
        }
        return new UpperBodySample(f, primary.torsoWeight(), right, left);
    }

    private static boolean canApplyRelaxedArmStance(AbstractClientPlayer player) {
        return !player.isSwimming()
                && !player.isFallFlying()
                && !player.isUsingItem()
                && !player.onClimbable()
                && !player.isSleeping()
                && !player.isAutoSpinAttack()
                && !player.swinging;
    }

    private static float computeProgress(PlayerAnimState st, long nowMs) {
        if (st.animType == AnimType.NONE || st.animType.durationMs <= 0L) {
            return -1.0F;
        }
        long elapsed = nowMs - st.animStartMs;
        if (elapsed < 0L) {
            return 0.0F;
        }
        return (float) elapsed / (float) st.animType.durationMs;
    }

    /**
     * Pure deterministic procedural pose sampler for all 4 draw/sheathe animations.
     * Guaranteed finite for any {@code progress}.
     */
    public static UpperBodySample sampleTransitionPose(AnimType type, float rawProgress) {
        float t = Float.isFinite(rawProgress) ? Mth.clamp(rawProgress, 0.0F, 1.0F) : 0.0F;
        return switch (type) {
            case DRAW_HIP -> sampleDrawHip(t);
            case SHEATHE_HIP -> sampleSheatheHip(t);
            case DRAW_BACK -> sampleDrawBack(t);
            case SHEATHE_BACK -> sampleSheatheBack(t);
            case NONE -> new UpperBodySample(new SkillPoseFrame(), 0.0F, 0.0F, 0.0F);
        };
    }

    /**
     * Pure deterministic natural empty-handed arm swing when sheathed.
     */
    public static UpperBodySample sampleRelaxedSheathedPose(
            float walkPos,
            float walkSpeed,
            float ageInTicks,
            boolean relaxRightArm,
            boolean relaxLeftArm
    ) {
        float safeWalkPos = Float.isFinite(walkPos) ? walkPos : 0.0F;
        float safeWalkSpeed = Float.isFinite(walkSpeed) ? Mth.clamp(walkSpeed, 0.0F, 1.25F) : 0.0F;
        float safeAge = Float.isFinite(ageInTicks) ? ageInTicks : 0.0F;

        float swing = Mth.cos(safeWalkPos * 0.6662F) * 0.85F * safeWalkSpeed;
        float breathe = Mth.sin(safeAge * 0.067F) * 0.035F;
        float idleOut = 0.055F + Mth.cos(safeAge * 0.09F) * 0.025F;

        SkillPoseFrame f = new SkillPoseFrame();
        f.set(SkillPoseFrame.RIGHT_ARM, -swing + breathe, 0.0F, idleOut);
        f.rightElbow = 0.14F + Math.max(0.0F, swing) * 0.24F;
        f.set(SkillPoseFrame.LEFT_ARM, swing - breathe, 0.0F, -idleOut);
        f.leftElbow = 0.14F + Math.max(0.0F, -swing) * 0.24F;
        f.weight = 1.0F;

        return new UpperBodySample(
                f,
                0.0F,
                relaxRightArm ? 0.96F : 0.0F,
                relaxLeftArm ? 0.92F : 0.0F
        );
    }

    /**
     * Single-wield hip draw:
     * 0.00 -> 0.42: right hand sweeps across waist to grasp left-hip hilt; left hand steadies scabbard.
     * 0.42 -> 0.80: crisp draw out along left-hip axis into ready flourish (sword appears in hand at 0.42).
     * 0.80 -> 1.00: smooth blend-out into Epic Fight combat idle/walk stance.
     */
    private static UpperBodySample sampleDrawHip(float t) {
        SkillPoseFrame f = new SkillPoseFrame();
        float torsoX, torsoY, headY;
        float rArmX, rArmY, rArmZ, rElbow;
        float lArmX, lArmY, lArmZ, lElbow;
        float rItemX, rItemY, rItemZ;
        float weight;

        if (t < 0.42F) {
            float u = smoothStep(t / 0.42F);
            torsoX = Mth.lerp(u, 0.0F, 0.09F);
            torsoY = Mth.lerp(u, 0.0F, -0.24F);
            headY = Mth.lerp(u, 0.0F, 0.20F);

            rArmX = Mth.lerp(u, 0.05F, -0.68F);
            rArmY = Mth.lerp(u, 0.0F, 0.44F);
            rArmZ = Mth.lerp(u, 0.06F, -0.58F);
            rElbow = Mth.lerp(u, 0.15F, 1.24F);

            lArmX = Mth.lerp(u, 0.05F, 0.16F);
            lArmY = Mth.lerp(u, 0.0F, -0.14F);
            lArmZ = Mth.lerp(u, -0.06F, -0.18F);
            lElbow = Mth.lerp(u, 0.15F, 0.56F);

            rItemX = 0.45F;
            rItemY = 0.0F;
            rItemZ = 0.0F;
            weight = smoothStep(Mth.clamp(t / 0.14F, 0.0F, 1.0F));
        } else if (t < 0.80F) {
            float u = smoothStep((t - 0.42F) / 0.38F);
            float midArc = Mth.sin(u * Mth.PI);
            torsoX = Mth.lerp(u, 0.09F, 0.04F);
            torsoY = Mth.lerp(u, -0.24F, 0.14F);
            headY = Mth.lerp(u, 0.20F, -0.10F);

            rArmX = Mth.lerp(u, -0.68F, -0.82F) - midArc * 0.42F;
            rArmY = Mth.lerp(u, 0.44F, -0.26F);
            rArmZ = Mth.lerp(u, -0.58F, 0.42F) + midArc * 0.14F;
            rElbow = Mth.lerp(u, 1.24F, 0.44F);

            lArmX = Mth.lerp(u, 0.16F, -0.08F);
            lArmY = Mth.lerp(u, -0.14F, 0.0F);
            lArmZ = Mth.lerp(u, -0.18F, -0.12F);
            lElbow = Mth.lerp(u, 0.56F, 0.24F);

            rItemX = Mth.lerp(u, 0.50F, 0.05F);
            rItemY = 0.0F;
            rItemZ = Mth.lerp(u, -0.28F, 0.0F);
            weight = 1.0F;
        } else {
            float u = smoothStep((t - 0.80F) / 0.20F);
            torsoX = Mth.lerp(u, 0.04F, 0.0F);
            torsoY = Mth.lerp(u, 0.14F, 0.0F);
            headY = Mth.lerp(u, -0.10F, 0.0F);

            rArmX = -0.82F;
            rArmY = -0.26F;
            rArmZ = 0.42F;
            rElbow = 0.44F;

            lArmX = -0.08F;
            lArmY = 0.0F;
            lArmZ = -0.12F;
            lElbow = 0.24F;

            rItemX = 0.05F;
            rItemY = 0.0F;
            rItemZ = 0.0F;
            weight = 1.0F - u;
        }

        f.set(SkillPoseFrame.TORSO, torsoX, torsoY, 0.0F);
        f.set(SkillPoseFrame.HEAD, 0.0F, headY, 0.0F);
        f.set(SkillPoseFrame.RIGHT_ARM, rArmX, rArmY, rArmZ);
        f.rightElbow = rElbow;
        f.set(SkillPoseFrame.LEFT_ARM, lArmX, lArmY, lArmZ);
        f.leftElbow = lElbow;
        f.set(SkillPoseFrame.RIGHT_ITEM, rItemX, rItemY, rItemZ);
        f.weight = weight;

        return new UpperBodySample(f, weight * 0.78F, weight, weight * 0.85F);
    }

    /**
     * Single-wield hip sheathe:
     * 0.00 -> 0.24: right arm aligns blade toward left-hip scabbard mouth; left hand steadies scabbard.
     * 0.24 -> 0.58: blade slides smoothly into hip scabbard (locks into scabbard at 0.58).
     * 0.58 -> 1.00: hands release hilt and settle smoothly into relaxed empty-handed posture.
     */
    private static UpperBodySample sampleSheatheHip(float t) {
        SkillPoseFrame f = new SkillPoseFrame();
        float torsoX, torsoY, headY;
        float rArmX, rArmY, rArmZ, rElbow;
        float lArmX, lArmY, lArmZ, lElbow;
        float rItemX, rItemZ;
        float torsoWeight, armWeight;

        if (t < 0.24F) {
            float u = smoothStep(t / 0.24F);
            torsoX = Mth.lerp(u, 0.0F, 0.06F);
            torsoY = Mth.lerp(u, 0.0F, -0.14F);
            headY = Mth.lerp(u, 0.0F, 0.12F);

            rArmX = Mth.lerp(u, -0.60F, -1.08F);
            rArmY = Mth.lerp(u, -0.10F, 0.24F);
            rArmZ = Mth.lerp(u, 0.28F, -0.20F);
            rElbow = Mth.lerp(u, 0.40F, 0.72F);

            lArmX = Mth.lerp(u, 0.0F, 0.16F);
            lArmY = Mth.lerp(u, 0.0F, -0.14F);
            lArmZ = Mth.lerp(u, -0.06F, -0.18F);
            lElbow = Mth.lerp(u, 0.16F, 0.58F);

            rItemX = Mth.lerp(u, 0.0F, 0.35F);
            rItemZ = Mth.lerp(u, 0.0F, -0.20F);
            torsoWeight = u * 0.75F;
            armWeight = smoothStep(Mth.clamp(t / 0.14F, 0.0F, 1.0F));
        } else if (t < 0.58F) {
            float u = smoothStep((t - 0.24F) / 0.34F);
            torsoX = Mth.lerp(u, 0.06F, 0.09F);
            torsoY = Mth.lerp(u, -0.14F, -0.24F);
            headY = Mth.lerp(u, 0.12F, 0.20F);

            rArmX = Mth.lerp(u, -1.08F, -0.66F);
            rArmY = Mth.lerp(u, 0.24F, 0.44F);
            rArmZ = Mth.lerp(u, -0.20F, -0.58F);
            rElbow = Mth.lerp(u, 0.72F, 1.26F);

            lArmX = 0.16F;
            lArmY = -0.14F;
            lArmZ = -0.18F;
            lElbow = 0.58F;

            rItemX = Mth.lerp(u, 0.35F, 0.55F);
            rItemZ = -0.20F;
            torsoWeight = 0.78F;
            armWeight = 1.0F;
        } else {
            float u = smoothStep((t - 0.58F) / 0.42F);
            torsoX = Mth.lerp(u, 0.09F, 0.0F);
            torsoY = Mth.lerp(u, -0.24F, 0.0F);
            headY = Mth.lerp(u, 0.20F, 0.0F);

            rArmX = Mth.lerp(u, -0.66F, 0.02F);
            rArmY = Mth.lerp(u, 0.44F, 0.0F);
            rArmZ = Mth.lerp(u, -0.58F, 0.06F);
            rElbow = Mth.lerp(u, 1.26F, 0.15F);

            lArmX = Mth.lerp(u, 0.16F, 0.02F);
            lArmY = Mth.lerp(u, -0.14F, 0.0F);
            lArmZ = Mth.lerp(u, -0.18F, -0.06F);
            lElbow = Mth.lerp(u, 0.58F, 0.15F);

            rItemX = 0.0F;
            rItemZ = 0.0F;
            // Keep armWeight near 0.96 so it meets sampleRelaxedSheathedPose seamlessly without snapping!
            torsoWeight = (1.0F - u) * 0.78F;
            armWeight = Mth.lerp(u, 1.0F, 0.96F);
        }

        f.set(SkillPoseFrame.TORSO, torsoX, torsoY, 0.0F);
        f.set(SkillPoseFrame.HEAD, 0.0F, headY, 0.0F);
        f.set(SkillPoseFrame.RIGHT_ARM, rArmX, rArmY, rArmZ);
        f.rightElbow = rElbow;
        f.set(SkillPoseFrame.LEFT_ARM, lArmX, lArmY, lArmZ);
        f.leftElbow = lElbow;
        f.set(SkillPoseFrame.RIGHT_ITEM, rItemX, 0.0F, rItemZ);
        f.weight = armWeight;

        return new UpperBodySample(f, torsoWeight, armWeight, armWeight * 0.92F);
    }

    /**
     * Dual-wield crossed-X back draw:
     * 0.00 -> 0.44: both hands reach up over shoulders to grip the crossed X-hilts.
     * 0.44 -> 0.80: synchronized pull up-outward and sweep into wide blade flourish.
     * 0.80 -> 1.00: smooth blend-out into Epic Fight stance.
     */
    private static UpperBodySample sampleDrawBack(float t) {
        SkillPoseFrame f = new SkillPoseFrame();
        float torsoX;
        float armX, armY, armZ, elbow;
        float itemX;
        float weight;

        if (t < 0.44F) {
            float u = smoothStep(t / 0.44F);
            torsoX = Mth.lerp(u, 0.0F, -0.10F);
            armX = Mth.lerp(u, 0.05F, -2.42F);
            armY = Mth.lerp(u, 0.0F, -0.24F);
            armZ = Mth.lerp(u, 0.06F, 0.24F);
            elbow = Mth.lerp(u, 0.15F, 1.42F);
            itemX = 0.45F;
            weight = smoothStep(Mth.clamp(t / 0.14F, 0.0F, 1.0F));
        } else if (t < 0.80F) {
            float u = smoothStep((t - 0.44F) / 0.36F);
            float sweepOut = Mth.sin(u * Mth.PI);
            torsoX = Mth.lerp(u, -0.10F, 0.08F);
            armX = Mth.lerp(u, -2.42F, -0.68F);
            armY = Mth.lerp(u, -0.24F, -0.18F);
            armZ = Mth.lerp(u, 0.24F, 0.44F) + sweepOut * 0.44F;
            elbow = Mth.lerp(u, 1.42F, 0.42F);
            itemX = Mth.lerp(u, 0.45F, 0.0F);
            weight = 1.0F;
        } else {
            float u = smoothStep((t - 0.80F) / 0.20F);
            torsoX = Mth.lerp(u, 0.08F, 0.0F);
            armX = -0.68F;
            armY = -0.18F;
            armZ = 0.44F;
            elbow = 0.42F;
            itemX = 0.0F;
            weight = 1.0F - u;
        }

        f.set(SkillPoseFrame.TORSO, torsoX, 0.0F, 0.0F);
        f.set(SkillPoseFrame.HEAD, -torsoX * 0.5F, 0.0F, 0.0F);
        f.set(SkillPoseFrame.RIGHT_ARM, armX, armY, armZ);
        f.rightElbow = elbow;
        f.set(SkillPoseFrame.LEFT_ARM, armX, -armY, -armZ);
        f.leftElbow = elbow;
        f.set(SkillPoseFrame.RIGHT_ITEM, itemX, 0.0F, 0.0F);
        f.set(SkillPoseFrame.LEFT_ITEM, itemX, 0.0F, 0.0F);
        f.weight = weight;

        return new UpperBodySample(f, weight * 0.72F, weight, weight);
    }

    /**
     * Dual-wield crossed-X back sheathe:
     * 0.00 -> 0.58: both arms sweep wide up over shoulders and slide blades into crossed back scabbards.
     * 0.58 -> 1.00: blades lock in at 0.58, arms lower smoothly to relaxed sides.
     */
    private static UpperBodySample sampleSheatheBack(float t) {
        SkillPoseFrame f = new SkillPoseFrame();
        float torsoX;
        float armX, armY, armZ, elbow;
        float itemX;
        float torsoWeight, armWeight;

        if (t < 0.58F) {
            float u = smoothStep(t / 0.58F);
            float sweepOut = Mth.sin(u * Mth.PI);
            torsoX = Mth.lerp(u, 0.04F, -0.10F);
            armX = Mth.lerp(u, -0.65F, -2.42F);
            armY = Mth.lerp(u, -0.12F, -0.24F);
            armZ = Mth.lerp(u, 0.36F, 0.24F) + sweepOut * 0.46F;
            elbow = Mth.lerp(u, 0.42F, 1.42F);
            itemX = Mth.lerp(u, 0.0F, 0.45F);
            torsoWeight = smoothStep(Mth.clamp(t / 0.16F, 0.0F, 1.0F)) * 0.72F;
            armWeight = smoothStep(Mth.clamp(t / 0.14F, 0.0F, 1.0F));
        } else {
            float u = smoothStep((t - 0.58F) / 0.42F);
            torsoX = Mth.lerp(u, -0.10F, 0.0F);
            armX = Mth.lerp(u, -2.42F, 0.02F);
            armY = Mth.lerp(u, -0.24F, 0.0F);
            armZ = Mth.lerp(u, 0.24F, 0.06F);
            elbow = Mth.lerp(u, 1.42F, 0.15F);
            itemX = 0.0F;
            torsoWeight = (1.0F - u) * 0.72F;
            armWeight = Mth.lerp(u, 1.0F, 0.96F);
        }

        f.set(SkillPoseFrame.TORSO, torsoX, 0.0F, 0.0F);
        f.set(SkillPoseFrame.HEAD, -torsoX * 0.5F, 0.0F, 0.0F);
        f.set(SkillPoseFrame.RIGHT_ARM, armX, armY, armZ);
        f.rightElbow = elbow;
        f.set(SkillPoseFrame.LEFT_ARM, armX, -armY, -armZ);
        f.leftElbow = elbow;
        f.set(SkillPoseFrame.RIGHT_ITEM, itemX, 0.0F, 0.0F);
        f.set(SkillPoseFrame.LEFT_ITEM, itemX, 0.0F, 0.0F);
        f.weight = armWeight;

        return new UpperBodySample(f, torsoWeight, armWeight, armWeight);
    }

    private static float smoothStep(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c * c * (3.0F - 2.0F * c);
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ANIM_STATES.clear();
        SwordSheatheManager.clearClientStates();
    }
}
