package net.krona.mutagen.registry;

import dev.architectury.registry.registries.DeferredRegister;
import dev.architectury.registry.registries.RegistrySupplier;
import net.krona.mutagen.Mutagen;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

/**
 * Suppressor effects (0.3). Each quiets one stability risk for as long as it lasts, at the price of some of
 * the strain's strength. As effects they show their timer, and milk washes them out like any other.
 */
public final class MutagenEffects {
    public static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(Mutagen.MOD_ID, Registries.MOB_EFFECT);

    /** No flares; abilities recharge half again as slowly. */
    public static final RegistrySupplier<MobEffect> FLARE_SUPPRESSION = EFFECTS.register("flare_suppression",
            () -> new Suppression(0x3FD0E0));
    /** Stability cannot fall into a breakdown; the strain's bonuses are halved. */
    public static final RegistrySupplier<MobEffect> BREAKDOWN_SUPPRESSION = EFFECTS.register("breakdown_suppression",
            () -> new Suppression(0x8A4FE0));
    /** A dose on top of an unabsorbed reserve costs no stability; absorption slows down. */
    public static final RegistrySupplier<MobEffect> OVERDOSE_SUPPRESSION = EFFECTS.register("overdose_suppression",
            () -> new Suppression(0x3FD060));

    /** Suppressor effects last ten minutes. */
    public static final int DURATION = 12000;
    public static final float FLARE_COOLDOWN = 1.5F;
    public static final float BREAKDOWN_STRENGTH = 0.5F;
    public static final float OVERDOSE_ABSORPTION = 0.6F;

    private MutagenEffects() {
    }

    public static Holder<MobEffect> holder(RegistrySupplier<MobEffect> effect) {
        return BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect.get());
    }

    public static boolean has(LivingEntity entity, RegistrySupplier<MobEffect> effect) {
        return effect.isPresent() && entity.hasEffect(holder(effect));
    }

    public static void register() {
        EFFECTS.register();
    }

    private static final class Suppression extends MobEffect {
        Suppression(int color) {
            super(MobEffectCategory.BENEFICIAL, color);
        }
    }
}
