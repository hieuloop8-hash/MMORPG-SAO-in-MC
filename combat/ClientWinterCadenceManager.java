package com.saofulldive.client.combat;

import com.mojang.blaze3d.platform.InputConstants;
import com.saofulldive.SAOModMain;
import com.saofulldive.client.input.ModKeyBindings;
import com.saofulldive.common.combat.EpicFightWoMBridge;
import com.saofulldive.common.combat.SaoEpicFightSkills;
import com.saofulldive.common.combat.winter.WinterCadenceAnimations;
import com.saofulldive.common.combat.winter.WinterCadenceCombatEngine;
import com.saofulldive.common.combat.winter.WinterCadenceTiming;
import com.saofulldive.common.network.ModPacketHandler;
import com.saofulldive.common.network.packet.c2s.WinterCadenceActionC2SPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.animation.LivingMotions;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.client.input.EpicFightKeyMappings;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/**
 * Client-side input state, conflict-proof physical GLFW polling for [C]/[Z]/RMB,
 * Battle-Mode LMB/RMB routing (paired with ControlEngineShieldMixin & KeyMappingWinterCadenceMixin),
 * and physical held-item suppression for Tsaritsa / Winter Cadence.
 */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class ClientWinterCadenceManager {

    private static final WinterPress SKILL = new WinterPress();
    private static final WinterPress BURST = new WinterPress();
    private static final WinterPress USE = new WinterPress();
    private static int chargeTicks;
    private static int lowEnergyTicks;
    private static int skillHoldTicks = 0;
    private static boolean skillHoldSent = false;
    private static boolean bowChargeActive = false;
    private static long lastAttackGameTime = Long.MIN_VALUE;
    private static long lastAttackMillis = 0L;
    private static long lastEvadeMillis = 0L;

    public static int skillProgress() { return skillHoldTicks; }
    public static int chargeProgress() { return chargeTicks; }
    public static boolean energyWarning() { return lowEnergyTicks > 0; }

    public static void captureKey(InputConstants.Key key, boolean held) {
        if (held && !shouldSuppressConflictingKeyPress(key)) return;
        if (key.equals(ModKeyBindings.WINTER_SKILL_KEY.getKey())) SKILL.edge(held);
        if (key.equals(ModKeyBindings.WINTER_BURST_KEY.getKey())) BURST.edge(held);
    }
    private ClientWinterCadenceManager() {}

    public static boolean isEquippedInBattleMode(Player player) {
        if (!WinterCadenceCombatEngine.isFullMovesetWeapon(player) || player.isSpectator()
                || !EpicFightWoMBridge.isEpicFightLoaded()) return false;
        SkillContainer container = WinterCadenceCombatEngine.getEquippedContainer(player);
        return container != null && container.getExecutor() != null && container.getExecutor().isEpicFightMode();
    }

    public static boolean isFullMovesetActive(Player player) {
        return isEquippedInBattleMode(player);
    }

    public static boolean isBowChargeInterceptActive(Player player) {
        return isEquippedInBattleMode(player);
    }

    public static boolean isDodgeOverrideActive(Player player) {
        if (!isEquippedInBattleMode(player)) return false;
        SkillContainer container = WinterCadenceCombatEngine.getEquippedContainer(player);
        return WinterCadenceCombatEngine.shouldOverrideDodge(container);
    }

    public static void triggerEvadeFromClient(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) return;
        if (!isDodgeOverrideActive(mc.player)) return;
        long now = System.currentTimeMillis();
        if (now - lastEvadeMillis < 250L) return;
        lastEvadeMillis = now;
        sendAction(mc, WinterCadenceActionC2SPacket.ACTION_EVADE);
    }

    /**
     * Suppresses conflicting external mod KeyMappings (e.g., Block Factory's Bosses Roll on [Z],
     * ParCool Crawl on [C], Battle Arts API Combat/Burst Art on [Z]/[C], Cataclysm on [C])
     * ONLY while Winter Cadence is actively equipped in Battle Mode with no GUI open.
     */
    public static boolean shouldSuppressConflictingKeyPress(InputConstants.Key key) {
        if (key == null || key.equals(InputConstants.UNKNOWN)) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) return false;
        if (!isEquippedInBattleMode(mc.player)) return false;
        return matchesBoundKey(ModKeyBindings.WINTER_SKILL_KEY, key)
                || matchesBoundKey(ModKeyBindings.WINTER_BURST_KEY, key);
    }

    private static boolean matchesBoundKey(KeyMapping mapping, InputConstants.Key pressed) {
        if (mapping == null || mapping.isUnbound()) return false;
        if (!mapping.getKey().equals(pressed)) return false;
        KeyModifier mod = mapping.getKeyModifier();
        return mod == KeyModifier.NONE || mod.isActive(mapping.getKeyConflictContext());
    }

    /**
     * Reads physical GLFW key/mouse state directly (mirroring Epic Fight's own ControlEngine.isKeyDown),
     * preventing NeoForge IN_GAME KeyMapping conflicts from swallowing [C], [Z], or RMB hold state.
     */
    public static boolean isPhysicalKeyDown(Minecraft mc, KeyMapping mapping) {
        if (mc == null || mc.screen != null || mapping == null || mapping.isUnbound()) {
            return false;
        }
        KeyModifier mod = mapping.getKeyModifier();
        if (mod != KeyModifier.NONE && !mod.isActive(mapping.getKeyConflictContext())) {
            return false;
        }
        InputConstants.Key key = mapping.getKey();
        long window = mc.getWindow().getWindow();
        if (key.getType() == InputConstants.Type.KEYSYM) {
            return GLFW.glfwGetKey(window, key.getValue()) == GLFW.GLFW_PRESS || mapping.isDown();
        }
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS || mapping.isDown();
        }
        return mapping.isDown();
    }

    public static int getVisualWeapon(Player player) {
        if (!isEquippedInBattleMode(player)) return WinterCadenceCombatEngine.VISUAL_NONE;
        SkillContainer container = WinterCadenceCombatEngine.getEquippedContainer(player);
        if (container == null) return WinterCadenceCombatEngine.VISUAL_NONE;
        int vis = WinterCadenceCombatEngine.getIntData(container, SaoEpicFightSkills.WC_VISUAL_WEAPON, 0);
        if (vis != WinterCadenceCombatEngine.VISUAL_NONE) return vis;
        int glory = WinterCadenceCombatEngine.getIntData(container, SaoEpicFightSkills.WC_GLORY_TICKS, 0);
        if (isPlayingWinterCadenceAnim(player)) {
            PlayerPatch<?> patch = container.getExecutor();
            AssetAccessor<?> anim = patch.getAnimator().getPlayerFor(null).getRealAnimation();
            if (WinterCadenceAnimations.isChargeAnimation(anim)) {
                return WinterCadenceCombatEngine.VISUAL_CHARGE_SIGIL;
            }
            if (WinterCadenceAnimations.isGatherAnimation(anim)) {
                return WinterCadenceCombatEngine.VISUAL_E_GATHER;
            }
            if (WinterCadenceAnimations.isBurstAnimation(anim)) {
                return WinterCadenceCombatEngine.VISUAL_BURST_HALO;
            }
            if (WinterCadenceAnimations.isSpearAnimation(anim)) {
                return WinterCadenceCombatEngine.VISUAL_FROST_SPEAR;
            }
            if (anim == WinterCadenceAnimations.WC_SEAL_VERDICT) return WinterCadenceCombatEngine.VISUAL_VERDICT;
            if (WinterCadenceAnimations.isBowAnimation(anim) || anim == WinterCadenceAnimations.WC_CHARGE_OUT) {
                return WinterCadenceCombatEngine.VISUAL_ICE_BOW;
            }
        }
        return glory > 0 ? WinterCadenceCombatEngine.VISUAL_FROST_SPEAR : WinterCadenceCombatEngine.VISUAL_ICE_BOW;
    }

    public static void blendLiving(Pose pose, PlayerPatch<?> patch, Player player, float partialTick,
                                   WinterSpearMotion gait) {
        if (!WinterCadenceAnimations.isRegistered() || player.isUsingItem() || player.isPassenger()) return;
        int weapon = getVisualWeapon(player);
        if (weapon == WinterCadenceCombatEngine.VISUAL_FROST_SPEAR) {
            if (gait != null) gait.blend(pose, patch, player, partialTick);
            return;
        }
        if (weapon != WinterCadenceCombatEngine.VISUAL_ICE_BOW || patch.getCurrentLivingMotion() != LivingMotions.IDLE
                || patch.getEntityState().inaction() || player.isCrouching() || !player.onGround()
                || isPlayingWinterCadenceAnim(player)) return;
        var clip = WinterCadenceAnimations.WC_IDLE.get().getAnimationClip();
        if (clip == null || clip.getClipTime() <= 0F) return;
        float t = ((player.tickCount % 40) + partialTick) / 20F;
        Pose relaxed = clip.getPoseInTime(t % clip.getClipTime());
        float weight = 0.82F * Math.clamp(1F - player.walkAnimation.speed(partialTick) * 3F, 0F, 1F);
        Pose mixed = Pose.interpolatePose(pose, relaxed, weight);
        mixed.getJointTransformData().forEach((name, joint) -> {
            switch (name) {
                case "Shoulder_R", "Shoulder_L", "Arm_R", "Arm_L", "Elbow_R", "Elbow_L",
                        "Hand_R", "Hand_L", "Tool_R", "Tool_L" -> pose.putJointData(name, joint);
                default -> { }
            }
        });
    }

    public static boolean isPlayingWinterCadenceAnim(Player player) {
        if (player == null || !WinterCadenceAnimations.isRegistered()) return false;
        PlayerPatch<?> patch = EpicFightCapabilities.getEntityPatch(player, PlayerPatch.class);
        if (patch == null || patch.getAnimator() == null) return false;
        var playerLayer = patch.getAnimator().getPlayerFor(null);
        if (playerLayer == null) return false;
        return WinterCadenceAnimations.isWinterCadenceAnimation(playerLayer.getRealAnimation());
    }

    public static boolean shouldHideHeldItem(Player player, InteractionHand hand) {
        if (player == null || !WinterCadenceAnimations.isRegistered()) return false;
        if (!isEquippedInBattleMode(player)) return false;
        int visual = getVisualWeapon(player);
        if (visual != WinterCadenceCombatEngine.VISUAL_NONE) {
            return hand == InteractionHand.MAIN_HAND || isPlayingWinterCadenceAnim(player);
        }
        return isPlayingWinterCadenceAnim(player);
    }

    /**
     * Dispatches LMB normal combo / mid-air plunge from either ControlEngine.maybeAttack()
     * (primary Battle Mode path) or InteractionKeyMappingTriggered (fallback path),
     * deduplicated across the same tick so a single click never fires twice.
     */
    public static void triggerAttackFromClient(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) return;
        if (!isFullMovesetActive(mc.player)) return;
        long tick = mc.level.getGameTime();
        long now = System.currentTimeMillis();
        if (tick == lastAttackGameTime || (now - lastAttackMillis) < 80L) {
            return;
        }
        lastAttackGameTime = tick;
        lastAttackMillis = now;

        while (EpicFightKeyMappings.ATTACK.consumeClick()) {}
        while (EpicFightKeyMappings.WEAPON_INNATE_SKILL.consumeClick()) {}

        boolean inAirHigh = !mc.player.onGround() && distanceBelow(mc.player) > 1.5D;
        sendAction(mc, inAirHigh
                ? WinterCadenceActionC2SPacket.ACTION_PLUNGE_START
                : WinterCadenceActionC2SPacket.ACTION_COMBO_LMB);
    }

    @SubscribeEvent
    public static void onMenuOpen(net.neoforged.neoforge.client.event.ScreenEvent.Opening event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getNewScreen() == null || mc.player == null || mc.level == null) return;
        if (skillHoldSent || bowChargeActive) sendAction(mc, WinterCadenceActionC2SPacket.ACTION_CANCEL_HOLD);
        resetKeys();
    }

    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            resetKeys();
            return;
        }

        if (mc.screen == null && mc.isWindowActive() && !WinterCadenceCombatEngine.isFullMovesetWeapon(mc.player)) {
            // Switching back while holding a key must not replay a press made with a different item.
            if (WinterCadenceCombatEngine.getEquippedContainer(mc.player) != null) {
                SKILL.edge(isPhysicalKeyDown(mc, ModKeyBindings.WINTER_SKILL_KEY));
                BURST.edge(isPhysicalKeyDown(mc, ModKeyBindings.WINTER_BURST_KEY));
                USE.edge(isPhysicalKeyDown(mc, mc.options.keyUse));
            }
            resetKeys();
            return;
        }
        if (mc.screen != null || !mc.isWindowActive() || !isEquippedInBattleMode(mc.player)) {
            if (skillHoldSent || bowChargeActive) {
                sendAction(mc, WinterCadenceActionC2SPacket.ACTION_CANCEL_HOLD);
            }
            resetKeys();
            return;
        }

        if (lowEnergyTicks > 0) lowEnergyTicks--;
        SkillContainer activeContainer = WinterCadenceCombatEngine.getEquippedContainer(mc.player);
        int sealStacks = activeContainer != null
                ? WinterCadenceCombatEngine.getIntData(activeContainer, SaoEpicFightSkills.WC_SEAL_STACKS, 0)
                : 0;
        boolean justPressed = SKILL.poll(isPhysicalKeyDown(mc, ModKeyBindings.WINTER_SKILL_KEY));
        boolean skillDown = SKILL.down();
        while (ModKeyBindings.WINTER_SKILL_KEY.consumeClick()) { /* captured by KeyMapping.set */ }
        if (sealStacks > 0) {
            if (justPressed) sendAction(mc, WinterCadenceActionC2SPacket.ACTION_SKILL_TAP);
            skillHoldTicks = 0;
            skillHoldSent = false;
        } else if (skillDown) {
            if (justPressed) {
                skillHoldTicks = 0;
                skillHoldSent = false;
            }
            // Do not start a new hold on the tail of the final enhanced press.
            if ((justPressed || skillHoldTicks > 0) && !skillHoldSent) {
                skillHoldTicks++;
                if (skillHoldTicks >= WinterCadenceTiming.HOLD) {
                    skillHoldSent = true;
                    sendAction(mc, WinterCadenceActionC2SPacket.ACTION_SKILL_HOLD_START);
                }
            }
        } else {
            if (skillHoldSent) {
                sendAction(mc, WinterCadenceActionC2SPacket.ACTION_SKILL_HOLD_RELEASE);
            } else if (justPressed || skillHoldTicks > 0) {
                sendAction(mc, WinterCadenceActionC2SPacket.ACTION_SKILL_TAP);
            }
            skillHoldTicks = 0;
            skillHoldSent = false;
        }
        boolean burstPressed = BURST.poll(isPhysicalKeyDown(mc, ModKeyBindings.WINTER_BURST_KEY));
        while (ModKeyBindings.WINTER_BURST_KEY.consumeClick()) { /* captured by KeyMapping.set */ }
        if (burstPressed && activeContainer != null) {
            float energy = WinterCadenceCombatEngine.getFloatData(activeContainer, SaoEpicFightSkills.WC_STELLAR_ENERGY, 0);
            if (energy < WinterCadenceCombatEngine.MAX_STELLAR_ENERGY && !mc.player.isCreative() && sealStacks == 0) {
                lowEnergyTicks = 28;
            }
            sendAction(mc, WinterCadenceActionC2SPacket.ACTION_BURST_OR_SEAL);
        }

        // 3. RMB Polestar Charged Bow press/hold/release tracking + vanilla bow draw safeguard
        boolean holdingBow = mc.player.getMainHandItem().getItem() instanceof BowItem;
        if (holdingBow && mc.player.isUsingItem() && mc.player.getUseItem().getItem() instanceof BowItem) {
            mc.player.stopUsingItem();
        }
        boolean usePressed = USE.poll(isPhysicalKeyDown(mc, mc.options.keyUse));
        if (holdingBow && usePressed && !bowChargeActive) tryStartBowCharge(mc);
        if (bowChargeActive && (!USE.down() || !holdingBow)) {
            bowChargeActive = false;
            sendAction(mc, holdingBow ? WinterCadenceActionC2SPacket.ACTION_CHARGE_RELEASE
                    : WinterCadenceActionC2SPacket.ACTION_CANCEL_HOLD);
        }
        chargeTicks = bowChargeActive ? Math.min(WinterCadenceTiming.CHARGE, chargeTicks + 1) : 0;
    }

    private static void tryStartBowCharge(Minecraft mc) {
        if (mc.player == null || !(mc.player.getMainHandItem().getItem() instanceof BowItem)) return;
        SkillContainer container = WinterCadenceCombatEngine.getEquippedContainer(mc.player);
        int glory = container != null
                ? WinterCadenceCombatEngine.getIntData(container, SaoEpicFightSkills.WC_GLORY_TICKS, 0)
                : 0;
        if (glory <= 0 && !bowChargeActive) {
            bowChargeActive = true;
            sendAction(mc, WinterCadenceActionC2SPacket.ACTION_CHARGE_START);
        }
    }

    /**
     * Intercepts LMB and RMB only with Winter Cadence active and a bow in the main hand.
     * Returns true if handled (caller must cancel the InteractionKeyMappingTriggered event).
     */
    public static boolean onInteraction(Minecraft mc, InputEvent.InteractionKeyMappingTriggered event) {
        if (mc.player == null || !isEquippedInBattleMode(mc.player)) {
            return false;
        }

        if (event.isAttack()) {
            triggerAttackFromClient(mc);
            return true;
        }

        if (event.isUseItem()) {
            while (EpicFightKeyMappings.GUARD.consumeClick()) {}
            if (mc.player.isUsingItem()) {
                mc.player.stopUsingItem();
            }
            // The tick sampler owns both edges, including re-arming after a menu.
            return true;
        }

        return false;
    }

    private static double distanceBelow(Player player) {
        BlockPos pos = player.blockPosition();
        for (int dy = 1; dy <= 5; dy++) {
            BlockPos check = pos.below(dy);
            if (!player.level().getBlockState(check).getCollisionShape(player.level(), check).isEmpty()) {
                return player.getY() - (check.getY() + 1.0D);
            }
        }
        return 5.0D;
    }

    private static void sendAction(Minecraft mc, byte action) {
        if (!isEquippedInBattleMode(mc.player)) return;
        int targetId = -1;
        if (mc.crosshairPickEntity instanceof LivingEntity le && le.isAlive()) {
            targetId = le.getId();
        } else {
            PlayerPatch<?> patch = EpicFightCapabilities.getEntityPatch(mc.player, PlayerPatch.class);
            LivingEntity lock = patch != null ? patch.getTarget() : null;
            if (lock != null && lock.isAlive()) {
                targetId = lock.getId();
            } else {
                // Soft target assist in look cone up to 12m
                var eye = mc.player.getEyePosition();
                var look = mc.player.getLookAngle();
                AABB box = mc.player.getBoundingBox().expandTowards(look.scale(12.0D)).inflate(2.5D);
                double bestScore = -1.0D;
                for (LivingEntity cand : mc.player.level().getEntitiesOfClass(LivingEntity.class, box,
                        e -> e.isAlive() && EpicFightWoMBridge.canTargetOrHarm(mc.player, e))) {
                    var toCand = cand.position().add(0.0D, cand.getBbHeight() * 0.5D, 0.0D).subtract(eye);
                    double dist = toCand.length();
                    if (dist < 0.2D || dist > 12.0D) continue;
                    double dot = toCand.scale(1.0D / dist).dot(look);
                    if (dot > 0.72D && dot > bestScore) {
                        bestScore = dot;
                        targetId = cand.getId();
                    }
                }
            }
        }
        ModPacketHandler.sendToServer(new WinterCadenceActionC2SPacket(
                action, mc.player.getYRot(), mc.player.getXRot(), targetId));
    }

    private static void resetKeys() {
        SKILL.cancel();
        BURST.cancel();
        USE.cancel();
        lowEnergyTicks = chargeTicks = 0;
        skillHoldTicks = 0;
        skillHoldSent = false;
        bowChargeActive = false;
        lastAttackGameTime = Long.MIN_VALUE;
        lastAttackMillis = 0L;
        lastEvadeMillis = 0L;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        resetKeys();
    }
}
