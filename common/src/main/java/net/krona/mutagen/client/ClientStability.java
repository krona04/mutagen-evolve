package net.krona.mutagen.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.krona.mutagen.network.MutagenNetwork;
import net.krona.mutagen.stability.Stability;
import net.krona.mutagen.stability.Stability.Condition;
import net.krona.mutagen.strain.Strain;
import net.krona.mutagen.strain.Strains;
import net.krona.mutagen.strain.Trait;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;

/**
 * The owner's stability as the server reported it (0.3), and what the body does to the camera: tremor
 * twitches it, critical condition shakes it harder, and a breakdown throws the view out of the body.
 */
@Environment(EnvType.CLIENT)
public final class ClientStability {
    private static float stability = Stability.MAX;
    private static int breakdown;
    private static int trauma;
    @Nullable
    private static ResourceLocation flareStrain;
    private static int flareTrait;
    private static int flareTicks;

    /** The camera the player had before a breakdown took it, or null when none was taken. */
    @Nullable
    private static CameraType before;
    private static final RandomSource RANDOM = RandomSource.create();

    private ClientStability() {
    }

    public static void apply(MutagenNetwork.StabilityPayload payload) {
        stability = payload.stability();
        breakdown = payload.breakdown();
        trauma = payload.trauma();
        flareStrain = payload.flareStrain().isEmpty() ? null : ResourceLocation.tryParse(payload.flareStrain());
        flareTrait = payload.flareTrait();
        flareTicks = payload.flareTicks();
    }

    public static void reset() {
        apply(new MutagenNetwork.StabilityPayload(Stability.MAX, 0, 0, "", 0, 0));
        restoreCamera(Minecraft.getInstance());
    }

    public static float stability() {
        return stability;
    }

    public static Condition condition() {
        return breakdown > 0 ? Condition.BREAKDOWN : Condition.of(stability);
    }

    public static boolean traumatized() {
        return trauma > 0;
    }

    /** The surfaced foreign trait and its strain, or null. */
    @Nullable
    public static Strain flareStrain() {
        return flareStrain == null || flareTicks <= 0 ? null : Strains.get(flareStrain);
    }

    @Nullable
    public static Trait flare() {
        Strain strain = flareStrain();
        return strain == null || flareTrait < 0 || flareTrait >= strain.traits().size() ? null
                : strain.traits().get(flareTrait);
    }

    public static int flareSeconds() {
        return (flareTicks + 19) / 20;
    }

    public static void tick(Minecraft minecraft) {
        breakdown = Math.max(0, breakdown - 1);
        trauma = Math.max(0, trauma - 1);
        flareTicks = Math.max(0, flareTicks - 1);
        if (minecraft.player == null || minecraft.isPaused()) {
            return;
        }
        Condition condition = condition();
        if (condition == Condition.BREAKDOWN) {
            if (before == null) {
                before = minecraft.options.getCameraType();
            }
            minecraft.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        } else {
            restoreCamera(minecraft);
        }
        // Twitches: rare in tremor, frequent in critical condition and breakdown.
        int every = switch (condition) {
            case TREMOR -> 160;
            case FLARES -> 90;
            case CRITICAL -> 35;
            case BREAKDOWN -> 12;
            default -> 0;
        };
        if (every > 0 && RANDOM.nextInt(every) == 0) {
            float strength = condition == Condition.BREAKDOWN ? 6.0F : condition == Condition.CRITICAL ? 3.0F : 1.5F;
            minecraft.player.setYRot(minecraft.player.getYRot() + (RANDOM.nextFloat() - 0.5F) * 2.0F * strength);
            minecraft.player.setXRot(Math.max(-90.0F, Math.min(90.0F,
                    minecraft.player.getXRot() + (RANDOM.nextFloat() - 0.5F) * strength)));
        }
    }

    private static void restoreCamera(Minecraft minecraft) {
        if (before != null) {
            minecraft.options.setCameraType(before);
            before = null;
        }
    }
}
