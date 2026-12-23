package com.saofulldive.client.compat.cinematic;

import com.saofulldive.SAOModMain;
import com.saofulldive.common.combat.EpicFightWoMBridge;
import com.saofulldive.common.compat.cinematic.SaoCinematicCommonCompat;
import com.saofulldive.common.compat.cinematic.SaoCinematicCompatBridge;
import dev.dyslexic.cinematic.api.client.AddonScenes;
import dev.dyslexic.cinematic.client.Scene;
import dev.dyslexic.cinematic.station.StationKind;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;

/**
 * Client-side Cinematic Interactions addon registration & runtime compatibility coordinator:
 * - Registers all 4 SAO 3D workstation scenes with {@link AddonScenes}.
 * - Wires {@link SaoCinematicCompatBridge} hooks (camera abort on SAO Boss/Ultimate cutscenes,
 *   blacksmith toast forwarding, Monument of Life live stele sync, station block query).
 * - Automatically suspends Epic Fight Battle Mode when entering ANY Cinematic Interactions
 *   scene (vanilla or SAO) and restores Battle Mode cleanly upon exit.
 */
public final class SaoCinematicClientCompat {

    private static boolean registered = false;
    private static boolean wasSceneActive = false;
    private static boolean suspendedEpicFightMode = false;

    private SaoCinematicClientCompat() {}

    public static void registerClient() {
        if (registered || !SaoCinematicCompatBridge.isApiReady()) {
            return;
        }
        try {
            AddonScenes.register(SaoCinematicCommonCompat.ID_REINFORCED_ANVIL,
                    (pos, state, player, side) -> new SaoReinforcedAnvilStation(pos, state, side));
            AddonScenes.register(SaoCinematicCommonCompat.ID_TELEPORT_GATE,
                    (pos, state, player, side) -> new SaoTeleportGateStation(pos, state, side));
            AddonScenes.register(SaoCinematicCommonCompat.ID_MONUMENT_OF_LIFE,
                    (pos, state, player, side) -> new SaoMonumentStation(pos, side));
            AddonScenes.register(SaoCinematicCommonCompat.ID_VENDORS_CARPET,
                    (pos, state, player, side) -> new SaoVendorCarpetStation(pos, side));

            SaoCinematicCompatBridge.installClientHooks(
                    Scene::active,
                    state -> state != null && StationKind.of(state) != null,
                    () -> {
                        if (Scene.active()) {
                            Scene.abort();
                        }
                    },
                    SaoReinforcedAnvilStation::onServerFeedback,
                    SaoMonumentStation::tryConsumePacket
            );

            NeoForge.EVENT_BUS.addListener(SaoCinematicClientCompat::onClientTickPost);
            NeoForge.EVENT_BUS.addListener(SaoCinematicClientCompat::onLogout);
            registered = true;
            SAOModMain.LOGGER.info("[Cardinal System] Cinematic Interactions client scenes & Epic Fight auto-mode bridge active.");
        } catch (Throwable t) {
            SaoCinematicCompatBridge.markApiReady(false);
            SAOModMain.LOGGER.error("[Cardinal System] Failed to initialize Cinematic Interactions client scenes.", t);
        }
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        boolean active = Scene.active();
        if (active == wasSceneActive) {
            return;
        }
        wasSceneActive = active;

        if (!EpicFightWoMBridge.isEpicFightLoaded()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            suspendedEpicFightMode = false;
            return;
        }
        try {
            LocalPlayerPatch patch = ClientEngine.getInstance().getPlayerPatch();
            if (patch == null) return;

            if (active) {
                if (patch.isEpicFightMode()) {
                    suspendedEpicFightMode = true;
                    patch.setLockOn(false);
                    patch.toVanillaMode(true);
                }
            } else if (suspendedEpicFightMode) {
                suspendedEpicFightMode = false;
                if (!patch.isEpicFightMode()) {
                    patch.toEpicFightMode(true);
                }
            }
        } catch (Throwable ignored) {
            suspendedEpicFightMode = false;
        }
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        wasSceneActive = false;
        suspendedEpicFightMode = false;
    }
}
