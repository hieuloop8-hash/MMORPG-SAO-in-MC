package com.saofulldive.client.cinematic;

import com.saofulldive.common.combat.skill.SwordSkillCutsceneRegistry.CutsceneArchetype;
import com.saofulldive.common.combat.skill.SwordSkillCutsceneRegistry.CutsceneProfile;
import net.minecraft.util.Mth;

/**
 * Pure-math 3rd-person camera director modeled directly on Sword Art Online: Last Recollection
 * (Finish Arts & Unisons), Granblue Fantasy: Relink (Skybound Arts), and Genshin Impact (Bursts).
 * <p>
 * Anti-motion-sickness & cinematography invariants enforced across all 20 profiles:
 * 1. Strict 2-beat budget (no rapid 4-cut bouncing or continuous 180-deg orbital spinning).
 *    - Beat 1 (Activation / Identity): steady front-3/4 hero close-up locked to the skill's oath/draw pose
 *      (orbit drift <= 12 deg, slow push-in <= 0.25m, tele lens -9..-11 deg, zero shake).
 *    - Beat 2 (Action / Climax): ONE crisp cut (bridged by a 2.5-tick flash) directly into the
 *      behind-player 3/4 combat hemisphere (|orbit| in 138..166 deg, drift <= 16 deg, wide +2.5..+5.0 deg,
 *      strict 0.0 deg horizon roll) so forward slashes, AoE blooms, and enemies stay 100% readable.
 *    - Return phase glides straight forward from the behind-player hemisphere into normal gameplay
 *      without flipping the 180-degree spatial line.
 * 2. Restrained FOV span (<= 16 deg total delta, changed on the clean cut rather than sinusoidal pumping).
 * 3. Impact-only micro camera shake strictly within 5 ticks of profile.climaxTick().
 */
public final class SaoUltimateCutsceneDirector {

    public record DirectorFrame(
            double distance,
            double orbitDeg,
            double yOffset,
            double lookLift,
            double lookForwardOffset,
            float fovDelta,
            float rollDeg,
            float shakeStrength
    ) {}

    private SaoUltimateCutsceneDirector() {}

    /**
     * Normalized showcase progress {@code sp} where Beat 1 (front-3/4 hero close-up)
     * cuts cleanly on flash to Beat 2 (behind-player combat-hemisphere wide shot),
     * synced to each Blender clip's exact pose transition.
     */
    public static float beatCutSp(CutsceneProfile profile) {
        return switch (profile.archetype()) {
            case NIGHT_SKY_ENHANCE -> 0.36F;      // Oath salute (0..10t) -> High-Right cleave
            case NIGHT_SKY_RECOLLECTION -> 0.42F; // 2H skyward invocation (0..16t) -> sky-split cleave & 28m beam
            case ROSE_ENHANCE -> 0.34F;           // Oath raise (0..8t) -> vertical frost plunge
            case ROSE_RECOLLECTION -> 0.26F;      // Calm face invocation (0..19t) -> earth plunge & blooming rose garden
            case OLIVE_ENHANCE -> 0.34F;          // Integrity Knight salute (0..8t) -> forward petal river
            case OLIVE_RECOLLECTION -> 0.28F;     // Skyward salute (0..20t) -> wide sunlight osmanthus tempest
            case TIME_ENHANCE -> 0.36F;           // Stoic draw -> Karagiri cleave & delayed rupture
            case TIME_URAGIRI -> 0.46F;           // Stoic face + 5 stacked rune rings -> decisive Uragiri cleave (47t)
            case SOLAR_BEAM -> 0.32F;             // Chest solar core flare -> coaxial solar ray
            case SOLAR_JUDGMENT -> 0.38F;         // Levitation + skyward charge -> 7 solar pillars & supernova
            case SYSTEM_ERASER -> 0.38F;          // Cardinal console tap -> Glitch-Slash & DELETE_OBJECT
            case DUAL_FLURRY_ULTIMATE -> 0.24F;   // Tight dual-blade hero close-up -> behind-shoulder flurry & finisher
            case MOTHERS_ROSARIO -> 0.24F;        // Crisp rapier stance -> behind-shoulder magenta 11-hit constellation
            case EXCALIBUR_CLEAVE -> 0.34F;       // Skyward golden sword raise -> behind-shoulder golden wave cleave
        };
    }

    public static DirectorFrame evaluate(CutsceneProfile profile, float sp, float elapsedTicks) {
        float cSp = Mth.clamp(sp, 0.0F, 1.0F);
        float cutSp = beatCutSp(profile);

        // Impact-only micro-impulse shake strictly at climaxTick (0..5t), zero continuous jitter during charge
        float dtClimax = elapsedTicks - profile.climaxTick();
        float climaxShake = (dtClimax >= 0.0F && dtClimax <= 5.0F)
                ? (1.0F - dtClimax / 5.0F) * 0.80F
                : 0.0F;

        if (cSp < cutSp) {
            float t1 = smooth(cSp / Math.max(0.01F, cutSp));
            return evaluateBeat1HeroCloseUp(profile.archetype(), t1);
        }

        float t2 = smooth((cSp - cutSp) / Math.max(0.01F, 1.0F - cutSp));
        return evaluateBeat2CombatWide(profile.archetype(), t2, climaxShake);
    }

    /**
     * Beat 1 (SAO: Last Recollection hero bust/draw framing):
     * Steady front-3/4 close-up (distance 1.95..2.35m, orbit drift <= 10 deg, roll 0..+-2.5 deg, shake 0).
     */
    private static DirectorFrame evaluateBeat1HeroCloseUp(CutsceneArchetype arch, float t1) {
        return switch (arch) {
            case NIGHT_SKY_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t1, 2.25D, 2.02D),
                    Mth.lerp(t1, -24.0D, -16.0D),
                    Mth.lerp(t1, 0.06D, 0.16D),
                    0.34D, 0.0D,
                    -9.5F, 0.0F, 0.0F
            );
            case NIGHT_SKY_RECOLLECTION -> new DirectorFrame(
                    // SAO:LR 0:07-0:11 Kirito upright hero close-up looking into eyes & raised Night Sky Blade
                    Mth.lerp(t1, 2.20D, 1.92D),
                    Mth.lerp(t1, -22.0D, -14.0D),
                    Mth.lerp(t1, 0.02D, 0.18D),
                    0.42D, 0.0D,
                    -10.5F, 0.0F, 0.0F
            );
            case ROSE_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t1, 2.30D, 2.08D),
                    Mth.lerp(t1, 24.0D, 18.0D),
                    Mth.lerp(t1, 0.02D, 0.12D),
                    0.32D, 0.0D,
                    -9.5F, 0.0F, 0.0F
            );
            case ROSE_RECOLLECTION -> new DirectorFrame(
                    // SAO:LR 1:38 Eugeo calm front-3/4 face close-up, pure stillness before the bloom
                    Mth.lerp(t1, 2.22D, 1.98D),
                    Mth.lerp(t1, 26.0D, 18.0D),
                    Mth.lerp(t1, 0.06D, 0.16D),
                    0.36D, 0.0D,
                    -10.5F, 0.0F, 0.0F
            );
            case OLIVE_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t1, 2.25D, 2.05D),
                    Mth.lerp(t1, -26.0D, -18.0D),
                    Mth.lerp(t1, 0.04D, 0.16D),
                    0.38D, 0.0D,
                    -9.5F, 0.0F, 0.0F
            );
            case OLIVE_RECOLLECTION -> new DirectorFrame(
                    // SAO:LR 1:43-1:46 Alice front-3/4 bust close-up raising golden osmanthus blade skyward
                    Mth.lerp(t1, 2.28D, 1.98D),
                    Mth.lerp(t1, -28.0D, -20.0D),
                    Mth.lerp(t1, 0.02D, 0.18D),
                    0.42D, 0.0D,
                    -10.5F, 0.0F, 0.0F
            );
            case TIME_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t1, 2.20D, 2.02D),
                    Mth.lerp(t1, 28.0D, 22.0D),
                    0.10D, 0.34D, 0.0D,
                    -10.0F, 0.0F, 0.0F
            );
            case TIME_URAGIRI -> new DirectorFrame(
                    // SAO:LR 2:14-2:16 Bercouli upright medium-close framing stacked vertical teal rune rings
                    Mth.lerp(t1, 2.45D, 2.15D),
                    Mth.lerp(t1, 26.0D, 18.0D),
                    Mth.lerp(t1, 0.08D, 0.22D),
                    0.50D, 0.0D,
                    -10.5F, 0.0F, 0.0F
            );
            case SOLAR_BEAM -> new DirectorFrame(
                    // SAO:LR 2:20 Fanatio centered front hero bust framing pure-white solar core at hilt
                    Mth.lerp(t1, 2.22D, 2.00D),
                    Mth.lerp(t1, -20.0D, -12.0D),
                    0.06D, 0.34D, 0.0D,
                    -10.0F, 0.0F, 0.0F
            );
            case SOLAR_JUDGMENT -> new DirectorFrame(
                    Mth.lerp(t1, 2.40D, 2.15D),
                    Mth.lerp(t1, -24.0D, -16.0D),
                    Mth.lerp(t1, -0.05D, 0.18D),
                    0.56D, 0.0D,
                    -10.5F, 0.0F, 0.0F
            );
            case SYSTEM_ERASER -> new DirectorFrame(
                    Mth.lerp(t1, 2.15D, 1.95D),
                    Mth.lerp(t1, 24.0D, 16.0D),
                    0.12D, 0.34D, 0.15D,
                    -10.0F, 0.0F, 0.0F
            );
            case DUAL_FLURRY_ULTIMATE -> new DirectorFrame(
                    // SAO:LR 0:28 Kirito Dual-Wielding tight front hero close-up (zero wobble!)
                    Mth.lerp(t1, 2.12D, 1.92D),
                    Mth.lerp(t1, -22.0D, -14.0D),
                    0.08D, 0.34D, 0.0D,
                    -10.0F, -2.0F, 0.0F
            );
            case MOTHERS_ROSARIO -> new DirectorFrame(
                    // SAO:LR 7:56 Asuna/Yuuki crisp front-3/4 rapier close-up
                    Mth.lerp(t1, 2.18D, 1.96D),
                    Mth.lerp(t1, 22.0D, 14.0D),
                    0.06D, 0.34D, 0.0D,
                    -10.0F, 2.0F, 0.0F
            );
            case EXCALIBUR_CLEAVE -> new DirectorFrame(
                    Mth.lerp(t1, 2.35D, 2.10D),
                    Mth.lerp(t1, -24.0D, -16.0D),
                    -0.06D, 0.52D, 0.0D,
                    -10.0F, 0.0F, 0.0F
            );
        };
    }

    /**
     * Beat 2 (Granblue Fantasy: Relink / Genshin / SAO:LR combat-hemisphere wide shot):
     * Always anchored behind-left or behind-right shoulder (|orbit| in 138..166 deg, drift <= 16 deg),
     * strict 0.0 deg horizon roll, calm wide FOV (+2.5..+5.0 deg), showing the full action & targets ahead.
     */
    private static DirectorFrame evaluateBeat2CombatWide(CutsceneArchetype arch, float t2, float climaxShake) {
        return switch (arch) {
            case NIGHT_SKY_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t2, 4.30D, 5.05D),
                    Mth.lerp(t2, 150.0D, 162.0D),
                    Mth.lerp(t2, 0.95D, 1.30D),
                    0.35D, 2.6D,
                    Mth.lerp(t2, 3.0F, 4.0F),
                    0.0F, climaxShake
            );
            case NIGHT_SKY_RECOLLECTION -> new DirectorFrame(
                    // Behind-right elevated wide shot showcasing vertical violet pillar + 28m Starry Beam ahead
                    Mth.lerp(t2, 4.65D, 5.65D),
                    Mth.lerp(t2, 152.0D, 164.0D),
                    Mth.lerp(t2, 1.25D, 1.75D),
                    0.45D, 4.2D,
                    Mth.lerp(t2, 3.5F, 5.0F),
                    0.0F, climaxShake
            );
            case ROSE_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t2, 4.60D, 5.45D),
                    Mth.lerp(t2, -148.0D, -160.0D),
                    Mth.lerp(t2, 1.35D, 1.85D),
                    0.25D, 1.4D,
                    Mth.lerp(t2, 2.8F, 3.8F),
                    0.0F, climaxShake
            );
            case ROSE_RECOLLECTION -> new DirectorFrame(
                    // SAO:LR 1:41 wide stationary/slow-pullback arena overview showing full crystalline blue/red rose bloom
                    Mth.lerp(t2, 5.60D, 6.90D),
                    Mth.lerp(t2, -142.0D, -156.0D),
                    Mth.lerp(t2, 2.15D, 2.85D),
                    0.25D, 1.5D,
                    Mth.lerp(t2, 3.5F, 4.8F),
                    0.0F, climaxShake
            );
            case OLIVE_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t2, 4.45D, 5.25D),
                    Mth.lerp(t2, 148.0D, 160.0D),
                    Mth.lerp(t2, 1.05D, 1.45D),
                    0.35D, 2.8D,
                    Mth.lerp(t2, 2.8F, 4.0F),
                    0.0F, climaxShake
            );
            case OLIVE_RECOLLECTION -> new DirectorFrame(
                    // Elevated behind-shoulder wide overview framing Alice + colossal golden osmanthus tempest dome
                    Mth.lerp(t2, 5.50D, 6.75D),
                    Mth.lerp(t2, 142.0D, 156.0D),
                    Mth.lerp(t2, 1.95D, 2.65D),
                    0.50D, 2.4D,
                    Mth.lerp(t2, 3.5F, 5.0F),
                    0.0F, climaxShake
            );
            case TIME_ENHANCE -> new DirectorFrame(
                    Mth.lerp(t2, 4.25D, 4.90D),
                    Mth.lerp(t2, -150.0D, -162.0D),
                    Mth.lerp(t2, 0.85D, 1.15D),
                    0.30D, 2.5D,
                    Mth.lerp(t2, 2.5F, 3.8F),
                    0.0F, climaxShake
            );
            case TIME_URAGIRI -> new DirectorFrame(
                    // Steady combat-hemisphere wide framing Bercouli's vertical space-splitting cleave forward
                    Mth.lerp(t2, 4.80D, 5.65D),
                    Mth.lerp(t2, -148.0D, -162.0D),
                    Mth.lerp(t2, 1.10D, 1.55D),
                    0.35D, 3.2D,
                    Mth.lerp(t2, 3.0F, 4.8F),
                    0.0F, climaxShake
            );
            case SOLAR_BEAM -> new DirectorFrame(
                    // Behind-right shoulder tracking Fanatio's coaxial Heaven Piercing Solar Ray forward
                    Mth.lerp(t2, 4.20D, 4.95D),
                    Mth.lerp(t2, 152.0D, 162.0D),
                    Mth.lerp(t2, 0.85D, 1.15D),
                    0.35D, 4.5D,
                    Mth.lerp(t2, 3.0F, 4.5F),
                    0.0F, climaxShake
            );
            case SOLAR_JUDGMENT -> new DirectorFrame(
                    // SAO:LR 2:23 wide sky-void establishing shot framing Fanatio + 7 Solar Pillars & diagonal beams
                    Mth.lerp(t2, 5.55D, 6.70D),
                    Mth.lerp(t2, 144.0D, 158.0D),
                    Mth.lerp(t2, 2.05D, 2.75D),
                    0.75D, 2.2D,
                    Mth.lerp(t2, 3.8F, 5.0F),
                    0.0F, climaxShake
            );
            case SYSTEM_ERASER -> new DirectorFrame(
                    Mth.lerp(t2, 4.65D, 5.55D),
                    Mth.lerp(t2, -146.0D, -158.0D),
                    Mth.lerp(t2, 1.45D, 1.95D),
                    0.28D, 2.8D,
                    Mth.lerp(t2, 3.0F, 4.5F),
                    0.0F, climaxShake
            );
            case DUAL_FLURRY_ULTIMATE -> new DirectorFrame(
                    // Granblue / Genshin behind-right wide action frame: full dual-blade flurry & finisher readable ahead!
                    Mth.lerp(t2, 4.25D, 5.20D),
                    Mth.lerp(t2, 150.0D, 164.0D),
                    Mth.lerp(t2, 0.90D, 1.35D),
                    0.32D, 2.8D,
                    Mth.lerp(t2, 2.8F, 4.5F),
                    0.0F, climaxShake
            );
            case MOTHERS_ROSARIO -> new DirectorFrame(
                    // SAO:LR 7:59 steady behind-left 3/4 framing hot-magenta diagonal slash & 11-hit constellation
                    Mth.lerp(t2, 4.15D, 5.00D),
                    Mth.lerp(t2, -150.0D, -162.0D),
                    Mth.lerp(t2, 0.85D, 1.25D),
                    0.34D, 3.2D,
                    Mth.lerp(t2, 2.8F, 4.5F),
                    0.0F, climaxShake
            );
            case EXCALIBUR_CLEAVE -> new DirectorFrame(
                    // Behind-right elevated wide shot framing Excalibur / Liberator golden crescent wave ahead
                    Mth.lerp(t2, 4.85D, 5.85D),
                    Mth.lerp(t2, 152.0D, 164.0D),
                    Mth.lerp(t2, 1.40D, 1.95D),
                    0.45D, 4.0D,
                    Mth.lerp(t2, 3.2F, 4.8F),
                    0.0F, climaxShake
            );
        };
    }

    /**
     * Computes clean SAO: Last Recollection transition & impact flashes:
     * - Crisp 2.5-tick cut bridge flash right at Beat 1 -> Beat 2 transition (like Alice 1:49 / Fanatio 2:23)
     * - Clean impact flash at profile.climaxTick() (decays over 7 ticks)
     */
    public static float computeFlashAlpha(CutsceneProfile profile, float sp, float elapsedTicks) {
        float flash = 0.0F;

        // 1. Crisp Beat 1 -> Beat 2 cut bridge flash
        float cutSp = beatCutSp(profile);
        float showcaseLen = Math.max(1.0F, profile.durationTicks() - profile.returnTicks());
        float cutTick = cutSp * showcaseLen;
        float dtCut = Math.abs(elapsedTicks - cutTick);
        if (dtCut <= 2.5F) {
            flash = Math.max(flash, (1.0F - dtCut / 2.5F) * 0.36F);
        }

        // 2. Main climax impact flash
        float dtClimax = elapsedTicks - profile.climaxTick();
        if (dtClimax >= 0.0F && dtClimax <= 7.0F) {
            flash = Math.max(flash, (1.0F - dtClimax / 7.0F) * 0.48F);
        }
        return flash;
    }

    public static float computeFlashAlpha(CutsceneProfile profile, float elapsedTicks) {
        float showcaseLen = Math.max(1.0F, profile.durationTicks() - profile.returnTicks());
        return computeFlashAlpha(profile, Mth.clamp(elapsedTicks / showcaseLen, 0.0F, 1.0F), elapsedTicks);
    }

    private static float smooth(float x) {
        float t = Mth.clamp(x, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
