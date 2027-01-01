package net.krona.mutagen.strain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.krona.mutagen.ability.AbilityRequirement;
import net.krona.mutagen.stability.Outburst;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;

import java.util.List;
import java.util.Optional;

/**
 * How a strain treats the body's stability, since 0.3. Written in a strain as {@code "stability"}.
 *
 * @param losses    multiplier for every stability loss: below 1 the strain is forgiving, above 1 dangerous
 * @param recovery  multiplier for natural recovery
 * @param home      environment where the body settles faster, such as water for aquatic strains
 * @param breakdown effects the body suffers during a breakdown
 * @param outbursts how the creature lashes out during a breakdown; empty means the generic breakdown
 * @param setback   progress lost when a breakdown runs its course
 * @param trauma    whether a breakdown leaves genetic trauma
 */
public record Temperament(float losses, float recovery, Optional<AbilityRequirement> home,
                          List<BreakdownEffect> breakdown, List<Outburst> outbursts, float setback, boolean trauma) {
    public static final Temperament DEFAULT = new Temperament(1.0F, 1.0F, Optional.empty(), List.of());

    public Temperament(float losses, float recovery, Optional<AbilityRequirement> home, List<BreakdownEffect> breakdown) {
        this(losses, recovery, home, breakdown, List.of(), 20.0F, true);
    }

    /** The outbursts this strain's breakdown uses, the generic ones when it describes none. */
    public List<Outburst> rampage() {
        return outbursts.isEmpty() ? Outburst.GENERIC : outbursts;
    }

    /** At most this multiplier counts as stable, from {@link #UNSTABLE} on the strain is dangerous. */
    public static final float STABLE = 0.85F;
    public static final float UNSTABLE = 1.25F;

    public static final Codec<Temperament> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.floatRange(0.1F, 5.0F).optionalFieldOf("losses", 1.0F).forGetter(Temperament::losses),
            Codec.floatRange(0.0F, 5.0F).optionalFieldOf("recovery", 1.0F).forGetter(Temperament::recovery),
            AbilityRequirement.CODEC.optionalFieldOf("home").forGetter(Temperament::home),
            BreakdownEffect.CODEC.listOf().optionalFieldOf("breakdown", List.of()).forGetter(Temperament::breakdown),
            Outburst.CODEC.listOf().optionalFieldOf("outbursts", List.of()).forGetter(Temperament::outbursts),
            Codec.floatRange(0.0F, 100.0F).optionalFieldOf("setback", 20.0F).forGetter(Temperament::setback),
            Codec.BOOL.optionalFieldOf("trauma", true).forGetter(Temperament::trauma)
    ).apply(instance, Temperament::new));

    /** A status effect applied for the length of a breakdown. */
    public record BreakdownEffect(Holder<MobEffect> effect, int amplifier) {
        public static final Codec<BreakdownEffect> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BuiltInRegistries.MOB_EFFECT.holderByNameCodec().fieldOf("effect").forGetter(BreakdownEffect::effect),
                Codec.intRange(0, 9).optionalFieldOf("amplifier", 0).forGetter(BreakdownEffect::amplifier)
        ).apply(instance, BreakdownEffect::new));
    }

    public enum Kind {
        STABLE(ChatFormatting.GREEN), CAPRICIOUS(ChatFormatting.YELLOW), DANGEROUS(ChatFormatting.RED);

        private final ChatFormatting color;

        Kind(ChatFormatting color) {
            this.color = color;
        }

        public Component displayName() {
            return Component.translatable("mutagen.temperament." + name().toLowerCase(java.util.Locale.ROOT))
                    .withStyle(color);
        }
    }

    /** The label the gene tree shows: stable, capricious, or dangerous. */
    public Kind kind() {
        if (losses <= STABLE) {
            return Kind.STABLE;
        }
        return losses >= UNSTABLE ? Kind.DANGEROUS : Kind.CAPRICIOUS;
    }
}
