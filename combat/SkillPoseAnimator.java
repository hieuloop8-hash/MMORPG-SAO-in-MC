package com.saofulldive.client.combat;

import net.minecraft.world.entity.LivingEntity;
import com.saofulldive.SAOModMain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Render history only. Does not advance or modify combat phases, hit stop, or network state. */
@EventBusSubscriber(modid = SAOModMain.MOD_ID, value = Dist.CLIENT)
public final class SkillPoseAnimator {
    private static final Map<UUID, History> HISTORY = new HashMap<>();
    private static final float TRANSITION_TICKS = 2.0F;
    private static final float RELEASE_TICKS = 3.0F;

    private SkillPoseAnimator() {}

    static void clearHistory(UUID uuid) { HISTORY.remove(uuid); }

    private static final class History {
        String key = "";
        SkillPoseFrame last = new SkillPoseFrame();
        SkillPoseFrame from = new SkillPoseFrame();
        double transitionStart, lastTime = -1.0;
        int lastPhaseTick;
        boolean releasing, directPhase;
    }

    public static boolean isAnimating(LivingEntity player) {
        if (ClientSwordSkillManager.getActiveState(player.getUUID()) != null) return true;
        if (SkillJsonPoseOverride.isPreviewAnimating(player)) return true;
        if (SkillJsonPoseOverride.isReleasing(player)) return true;
        History h = HISTORY.get(player.getUUID());
        return h != null && h.last.weight > 0.0001F
                && player.level().getGameTime() - h.lastTime <= RELEASE_TICKS + 1.0F;
    }

    static SkillPoseFrame sample(LivingEntity player, float partialTick) {
        double now = player.level().getGameTime() + Math.clamp(partialTick, 0.0F, 1.0F);
        ClientSwordSkillManager.ClientSkillState state = ClientSwordSkillManager.getActiveState(player.getUUID());
        if (state != null && state.definition != null
                && ("vertical_arc".equals(state.definition.id())
                || "slant".equals(state.definition.id())
                || "horizontal_arc".equals(state.definition.id())
                || "snake_bite".equals(state.definition.id())
                || "sharp_nail".equals(state.definition.id())
                || "deadly_sins".equals(state.definition.id())
                || "howling_octave".equals(state.definition.id())
                || "meteor_break".equals(state.definition.id())
                || "nova_ascension".equals(state.definition.id())
                || "mothers_rosario".equals(state.definition.id())
                || "ethereal_shift".equals(state.definition.id())
                || "cyclone".equals(state.definition.id())
                || "blazing_spin".equals(state.definition.id())
                || "heaven_piercing_enhance".equals(state.definition.id())
                || "twin_winged_blades".equals(state.definition.id())
                || WeaponFamilyPoseProfiles.isHandled(state.definition.id()))) {
            SkillPoseFrame direct = SkillPoseProfile.sampleFrame(player, state, partialTick);
            History h = HISTORY.computeIfAbsent(player.getUUID(), ignored -> new History());
            h.key = state.definition.id() + ":" + state.phase;
            h.last = direct;
            h.lastTime = now;
            h.lastPhaseTick = state.phaseTick;
            h.releasing = false;
            h.directPhase = true;
            return direct;
        }
        return advance(player.getUUID(), now, state,
                () -> state == null ? new SkillPoseFrame() : SkillPoseProfile.sampleFrame(player, state, partialTick),
                player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
    }

    static SkillPoseFrame advance(UUID id, double now, ClientSwordSkillManager.ClientSkillState state,
                                  Supplier<SkillPoseFrame> sample, boolean leftHanded) {
        History h = HISTORY.computeIfAbsent(id, ignored -> new History());
        String key = state == null ? "" : state.definition.id() + ":" + state.phase;
        // Repeated render passes (hands, shadows, reflections) must produce the same pose.
        if (now == h.lastTime && key.equals(h.key)) return h.last;
        if (state != null && state.hitStopTicks > 0 && key.equals(h.key) && h.lastTime >= 0.0) {
            h.transitionStart += Math.max(0.0, now - h.lastTime);
            h.lastTime = now;
            return h.last;
        }
        if (now < h.lastTime - 1.1 || now - h.lastTime > 40.0) {
            h.last = new SkillPoseFrame();
            h.key = "";
        }
        boolean restarted = state != null && key.equals(h.key) && state.phaseTick + 1 < h.lastPhaseTick;
        if (!key.equals(h.key) || restarted) {
            h.directPhase = state != null && !restarted
                    && SkillPoseProfile.usesSynchronizedOneHandedPose(state.definition.id())
                    && h.key.startsWith(state.definition.id() + ":");
            h.from = h.last.copy();
            h.transitionStart = now;
            h.releasing = state == null;
            h.key = key;
        }
        SkillPoseFrame target = sample.get();
        float duration = h.releasing ? RELEASE_TICKS : TRANSITION_TICKS;
        float progress = (float) Math.clamp((now - h.transitionStart) / duration, 0.0, 1.0);
        // Blend skill connections/cancels, but preserve the shared tick clock within a corrected combo.
        SkillPoseFrame rendered = h.directPhase ? target
                : SkillPoseFrame.blend(h.from, target, progress * progress * (3.0F - 2.0F * progress));
        if (h.from.gripSeparation > 0.0F && target.gripSeparation > 0.0F) {
            if (leftHanded) rendered.mirror();
            rendered.solveSupportGrip(rendered.gripSeparation);
            if (leftHanded) rendered.mirror();
        }
        // Epic Fight also queries poses at partialTick=1 for interpolation/other passes.
        // A subsequent render at a smaller partial tick must not reset the transition history.
        if (now < h.lastTime) return rendered;
        h.last = rendered;
        h.lastTime = now;
        h.lastPhaseTick = state == null ? 0 : state.phaseTick;
        if (state == null && progress >= 1.0F) HISTORY.remove(id);
        return h.last;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        HISTORY.clear();
        SkillJsonPoseOverride.clearHistory();
    }
}
