package net.krona.mutagen.stability;

import net.krona.mutagen.MutagenConfig;
import net.krona.mutagen.ability.AbilityUse;
import net.krona.mutagen.data.MutagenData;
import net.krona.mutagen.data.MutagenPlayer;
import net.krona.mutagen.knowledge.MutagenKnowledge;
import net.krona.mutagen.knowledge.Research;
import net.krona.mutagen.mutation.Mutation;
import net.krona.mutagen.network.MutagenNetwork;
import net.krona.mutagen.registry.MutagenEffects;
import net.krona.mutagen.stability.Stability.Condition;
import net.krona.mutagen.strain.Stage;
import net.krona.mutagen.strain.Strain;
import net.krona.mutagen.strain.Strains;
import net.krona.mutagen.strain.Temperament;
import net.krona.mutagen.strain.Trait;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server side of the stability scale: losses, recovery, tremor, flares, critical state, breakdown and
 * genetic trauma. Runs once per second from {@link Mutation#tick}.
 */
public final class StabilityLogic {
    /**
     * Trait types a flare may borrow from another strain. They only work through the once-per-second tick or
     * attributes, so they behave the same when they are not part of the player's own strain.
     */
    private static final Set<String> FLARE_TYPES = Set.of("attribute", "sun_burn", "dark_regeneration",
            "permanent_effect", "water_damage", "dark_effect", "water_effect", "climate", "light_sensitivity");

    /** Where the breakdown suppressor holds stability instead of letting it reach zero. */
    public static final float HELD_AT_EDGE = 0.5F;

    /** An ability's cooldown, stretched while the flare suppressor dulls the body. */
    public static int cooldown(ServerPlayer player, int base) {
        return MutagenEffects.has(player, MutagenEffects.FLARE_SUPPRESSION)
                ? Math.round(base * MutagenEffects.FLARE_COOLDOWN) : base;
    }

    /** Last values sent to each owner, to send only noticeable changes. */
    private static final Map<UUID, Sent> SENT = new HashMap<>();

    private record Sent(int stability, int breakdown, boolean trauma, @Nullable MutagenData.Flare flare) {
    }

    private StabilityLogic() {
    }

    public static boolean enabled() {
        return MutagenConfig.get().stability;
    }

    public static Condition condition(MutagenData data) {
        if (!enabled()) {
            return Condition.NORMAL;
        }
        return data.breakdown() > 0 ? Condition.BREAKDOWN : Condition.of(data.stability());
    }

    private static Temperament temperament(@Nullable MutagenData.Gene gene) {
        Strain strain = gene == null ? null : Strains.get(gene.strainId());
        return strain == null ? Temperament.DEFAULT : strain.temperament();
    }

    // --- Losses -------------------------------------------------------------------------------------

    /** Wear stability down by a base amount, scaled by the primary strain and the config. */
    public static void lose(ServerPlayer player, float base) {
        if (!enabled() || base <= 0.0F) {
            return;
        }
        MutagenData data = MutagenPlayer.of(player);
        float loss = Stability.loss(base, temperament(data.primary()), MutagenConfig.get().stabilityLoss);
        set(player, data, data.stability() - loss);
    }

    /** A dose on top of an unabsorbed reserve, or of dirty serum, shakes the body. */
    public static void onDose(ServerPlayer player, boolean reserveWaiting, float purity) {
        // The overdose suppressor takes the blow of a dose on top of the reserve (dirty serum still costs).
        if (reserveWaiting && enabled() && MutagenEffects.has(player, MutagenEffects.OVERDOSE_SUPPRESSION)) {
            reserveWaiting = false;
            player.displayClientMessage(Component.translatable("mutagen.suppressor.held_overdose")
                    .withStyle(ChatFormatting.AQUA), true);
        }
        float loss = Stability.doseLoss(reserveWaiting, purity);
        if (loss > 0.0F && enabled()) {
            lose(player, loss);
            if (reserveWaiting) {
                player.displayClientMessage(Component.translatable("mutagen.stability.overdose")
                        .withStyle(ChatFormatting.GOLD), false);
            }
        }
    }

    public static void onReversal(ServerPlayer player) {
        lose(player, Stability.REVERSAL);
    }

    /** Death in form costs stability; the respawned body is no longer mid-breakdown. */
    public static void onDeath(ServerPlayer player, MutagenData data) {
        data.setBreakdown(0);
        if (data.primary() != null) {
            lose(player, Stability.DEATH);
        }
    }

    private static void set(ServerPlayer player, MutagenData data, float value) {
        // The breakdown suppressor holds the body at the edge: critical, but never over it.
        if (value <= 0.0F && data.breakdown() <= 0 && MutagenEffects.has(player, MutagenEffects.BREAKDOWN_SUPPRESSION)) {
            value = HELD_AT_EDGE;
            player.displayClientMessage(Component.translatable("mutagen.suppressor.held_breakdown")
                    .withStyle(ChatFormatting.AQUA), true);
        }
        data.setStability(value);
        if (data.stability() <= 0.0F && data.breakdown() <= 0 && data.primary() != null) {
            startBreakdown(player, data);
        }
    }

    /** Set stability from a command: also ends a breakdown when raised, or starts one at 0. */
    public static void command(ServerPlayer player, float value) {
        MutagenData data = MutagenPlayer.of(player);
        if (value > 0.0F) {
            data.setBreakdown(0);
        }
        data.setFlare(null);
        set(player, data, value);
        sync(player, data, true);
    }

    /**
     * The med capsule puts the creature to sleep: a breakdown in progress ends at once, without the
     * setback and trauma of one that runs its course.
     */
    public static boolean calmBreakdown(ServerPlayer player) {
        MutagenData data = MutagenPlayer.of(player);
        if (data.breakdown() <= 0) {
            return false;
        }
        data.setBreakdown(0);
        Outburst.forget(player);
        data.setStability(Math.max(data.stability(), Stability.Condition.FLARES.floor()));
        player.removeEffect(MobEffects.CONFUSION);
        sync(player, data, true);
        return true;
    }

    /** A finished capsule session: stability rises, trauma heals, and any surfaced trait sinks back. */
    public static void treat(ServerPlayer player, float amount) {
        MutagenData data = MutagenPlayer.of(player);
        data.setBreakdown(0);
        data.setStability(data.stability() + amount);
        data.setTraumaUntil(0L);
        data.setFlare(null);
        player.removeEffect(MobEffects.CONFUSION);
        Mutation.refreshAttributes(player, data);
        sync(player, data, true);
    }

    // --- Every second -------------------------------------------------------------------------------

    public static void tick(ServerPlayer player, MutagenData data) {
        if (!enabled()) {
            if (data.stability() < Stability.MAX || data.breakdown() > 0 || data.flare() != null) {
                data.setStability(Stability.MAX);
                data.setBreakdown(0);
                data.setFlare(null);
            }
            sync(player, data, false);
            return;
        }
        long now = player.level().getGameTime();
        MutagenData.Gene gene = data.primary();
        Temperament temperament = temperament(gene);
        RandomSource random = player.getRandom();

        if (data.flare() != null && (data.flare().until() <= now || gene == null)) {
            data.setFlare(null);
        }

        if (data.breakdown() > 0) {
            breakdownSecond(player, data, gene, temperament, random);
            sync(player, data, false);
            return;
        }

        if (gene != null) {
            // An unmastered full form keeps wearing the body down.
            Strain strain = Strains.get(gene.strainId());
            if (strain != null && gene.stage().atLeast(Stage.FULL) && !Research.mastered(
                    MutagenKnowledge.get(player.server).research(player.getUUID(), gene.strainId()))) {
                lose(player, Stability.UNMASTERED_FULL_PER_MINUTE / 60.0F);
            }
        }
        boolean atHome = gene != null && temperament.home().map(home -> home.test(player)).orElse(false);
        float recovery = Stability.recoveryPerSecond(gene != null, gene != null && gene.pending() > 0.0F,
                atHome, temperament);
        if (data.stability() < Stability.MAX && recovery > 0.0F) {
            data.setStability(data.stability() + recovery);
        }
        sleep(player, data);

        Condition condition = condition(data);
        if (gene != null) {
            if (condition == Condition.TREMOR && random.nextInt(30) == 0) {
                tremor(player, gene, 0.6F);
            }
            if (condition.atLeast(Condition.CRITICAL) && player.tickCount % 400 < 20) {
                // Constant nausea in critical condition, renewed every 20 seconds.
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 160, 0, false, false, false));
            }
            if (random.nextFloat() < Stability.flareChance(condition)
                    && !MutagenEffects.has(player, MutagenEffects.FLARE_SUPPRESSION)) {
                flare(player, data, gene, random, now);
            }
        }
        sync(player, data, false);
    }

    /** A full night's sleep settles the body once per night. */
    private static final Set<UUID> SLEPT = new java.util.HashSet<>();

    private static void sleep(ServerPlayer player, MutagenData data) {
        if (player.isSleepingLongEnough()) {
            if (SLEPT.add(player.getUUID())) {
                data.setStability(data.stability() + Stability.SLEEP);
            }
        } else if (!player.isSleeping()) {
            SLEPT.remove(player.getUUID());
        }
    }

    /** Tremor: the creature's voice escapes the throat and the skin sheds a few particles. */
    private static void tremor(ServerPlayer player, MutagenData.Gene gene, float volume) {
        Strain strain = Strains.get(gene.strainId());
        if (strain == null) {
            return;
        }
        SoundEvent voice = ambientSound(player, strain);
        if (voice != null) {
            player.level().playSound(null, player.blockPosition(), voice, SoundSource.PLAYERS, volume, 0.9F);
        }
        player.serverLevel().sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 1.0D,
                player.getZ(), 6, 0.3D, 0.5D, 0.3D, 0.01D);
    }

    /** Idle voices by creature, looked up once: building a creature just to ask is not free. */
    private static final Map<net.minecraft.world.entity.EntityType<?>, java.util.Optional<SoundEvent>> VOICES =
            new HashMap<>();

    @Nullable
    private static SoundEvent ambientSound(ServerPlayer player, Strain strain) {
        return VOICES.computeIfAbsent(strain.entityType(), type -> {
            try {
                if (type.create(player.level()) instanceof Mob mob) {
                    SoundEvent sound = ((net.krona.mutagen.mixin.MobAmbientInvoker) mob).mutagen$ambientSound();
                    mob.discard();
                    return java.util.Optional.ofNullable(sound);
                }
            } catch (RuntimeException ignored) {
                // A modded creature that cannot be built off-world simply stays silent.
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    // --- Flares -------------------------------------------------------------------------------------

    private static void flare(ServerPlayer player, MutagenData data, MutagenData.Gene gene, RandomSource random,
                              long now) {
        Strain own = Strains.get(gene.strainId());
        int roll = random.nextInt(10);
        if (roll < 4 && data.flare() == null && surfaceTrait(player, data, own, random, now)) {
            return;
        }
        if (roll < 6) {
            if (AbilityUse.involuntary(player, random)) {
                player.displayClientMessage(Component.translatable("mutagen.stability.flare.ability")
                        .withStyle(ChatFormatting.GOLD), true);
                return;
            }
        }
        if (roll < 8) {
            // A jump of progress. Upward jumps stop short of the full form, which only doses can complete.
            boolean up = random.nextBoolean();
            float target = gene.progress() + (up ? Stability.FLARE_JUMP : -Stability.FLARE_JUMP);
            if (up) {
                target = Math.min(target, Math.max(gene.progress(), 99.0F));
            }
            Mutation.shift(player, gene, target);
            player.displayClientMessage(Component.translatable(up ? "mutagen.stability.flare.surge"
                    : "mutagen.stability.flare.ebb").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        player.hurt(player.damageSources().magic(), 1.0F + random.nextInt(2));
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, false, false, false));
        player.displayClientMessage(Component.translatable("mutagen.stability.flare.pain")
                .withStyle(ChatFormatting.GOLD), true);
    }

    /** Bring a trait of another strain to the surface for a minute. */
    private static boolean surfaceTrait(ServerPlayer player, MutagenData data, @Nullable Strain own,
                                        RandomSource random, long now) {
        List<MutagenData.Flare> options = new ArrayList<>();
        for (Strain other : Strains.all()) {
            if (own != null && (other.id().equals(own.id()))) {
                continue;
            }
            List<Trait> traits = other.traits();
            for (int i = 0; i < traits.size(); i++) {
                String type = typeName(traits.get(i));
                if (FLARE_TYPES.contains(type)) {
                    options.add(new MutagenData.Flare(other.id(), i, now + Stability.FLARE_SECONDS * 20L));
                }
            }
        }
        if (options.isEmpty()) {
            return false;
        }
        MutagenData.Flare flare = options.get(random.nextInt(options.size()));
        data.setFlare(flare);
        Trait trait = flareTrait(flare);
        Strain source = Strains.get(flare.strain());
        if (trait != null && source != null) {
            player.displayClientMessage(Component.translatable("mutagen.stability.flare.trait",
                    source.displayName(), trait.description()).withStyle(ChatFormatting.GOLD), false);
        }
        Mutation.refreshAttributes(player, data);
        return true;
    }

    private static String typeName(Trait trait) {
        return trait.type().id().getPath();
    }

    @Nullable
    public static Trait flareTrait(@Nullable MutagenData.Flare flare) {
        if (flare == null) {
            return null;
        }
        Strain strain = Strains.get(flare.strain());
        if (strain == null || flare.trait() < 0 || flare.trait() >= strain.traits().size()) {
            return null;
        }
        return strain.traits().get(flare.trait());
    }

    /** Run the surfaced trait like one of the player's own, at the player's stage. */
    public static void tickFlare(ServerPlayer player, MutagenData data) {
        Trait trait = flareTrait(data.flare());
        MutagenData.Gene gene = data.primary();
        if (trait != null && gene != null) {
            trait.tick(player, gene.stage());
        }
    }

    // --- Critical misfires --------------------------------------------------------------------------

    /** In critical condition an ability may fire the wrong one: the body no longer obeys exactly. */
    public static boolean misfires(ServerPlayer player) {
        return condition(MutagenPlayer.of(player)) == Condition.CRITICAL && player.getRandom().nextFloat() < 0.3F;
    }

    /** During a breakdown the player has no control over abilities. */
    public static boolean inBreakdown(ServerPlayer player) {
        return condition(MutagenPlayer.of(player)) == Condition.BREAKDOWN;
    }

    // --- Breakdown ----------------------------------------------------------------------------------

    private static void startBreakdown(ServerPlayer player, MutagenData data) {
        Temperament temperament = temperament(data.primary());
        int seconds = Stability.breakdownSeconds(temperament);
        data.setBreakdown(seconds * 20);
        data.setFlare(null);
        for (Temperament.BreakdownEffect effect : temperament.breakdown()) {
            player.addEffect(new MobEffectInstance(effect.effect(), seconds * 20, effect.amplifier(),
                    false, true, true));
        }
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, seconds * 20, 0, false, false, false));
        player.level().playSound(null, player.blockPosition(), SoundEvents.ELDER_GUARDIAN_CURSE,
                SoundSource.PLAYERS, 0.7F, 0.6F);
        player.sendSystemMessage(Component.translatable("mutagen.stability.breakdown.start")
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        sync(player, data, true);
    }

    private static void breakdownSecond(ServerPlayer player, MutagenData data, @Nullable MutagenData.Gene gene,
                                        Temperament temperament, RandomSource random) {
        data.setBreakdown(data.breakdown() - 20);
        if (gene == null) {
            data.setBreakdown(0);
        }
        if (data.breakdown() <= 0) {
            endBreakdown(player, data, gene);
            return;
        }
        // The creature lashes out in its own way: a zombie starves and lunges, an enderman blinks around, a
        // creeper hisses and blows up. It never strikes allies, pets or players when PvP is off.
        Outburst.tickFuse(player);
        for (Outburst outburst : temperament.rampage()) {
            if (random.nextFloat() < outburst.chance()) {
                outburst.run(player, random);
            }
        }
        if (data.breakdown() / 20 % 5 == 0 && gene != null) {
            tremor(player, gene, 1.0F);
        }
    }

    private static void endBreakdown(ServerPlayer player, MutagenData data, @Nullable MutagenData.Gene gene) {
        Temperament temperament = temperament(gene);
        data.setBreakdown(0);
        data.setStability(Stability.AFTER_BREAKDOWN);
        Outburst.forget(player);
        long now = player.level().getGameTime();
        if (temperament.trauma()) {
            data.setTraumaUntil(now + Stability.TRAUMA_TICKS);
        }
        player.removeEffect(MobEffects.CONFUSION);
        if (gene != null && temperament.setback() > 0.0F) {
            Mutation.shift(player, gene, gene.progress() - temperament.setback());
        }
        Mutation.refreshAttributes(player, data);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ZOMBIE_VILLAGER_CURE,
                SoundSource.PLAYERS, 0.6F, 0.7F);
        player.sendSystemMessage(Component.translatable(temperament.trauma() || temperament.setback() > 0.0F
                ? "mutagen.stability.breakdown.end" : "mutagen.stability.breakdown.end_mild")
                .withStyle(ChatFormatting.RED));
        sync(player, data, true);
    }

    // --- Sync ---------------------------------------------------------------------------------------

    public static void sync(ServerPlayer player, MutagenData data, boolean force) {
        long now = player.level().getGameTime();
        Sent sent = new Sent(Math.round(data.stability() * 2.0F), data.breakdown() > 0 ? 1 : 0,
                data.traumatized(now), data.flare());
        if (!force && sent.equals(SENT.get(player.getUUID()))) {
            return;
        }
        SENT.put(player.getUUID(), sent);
        MutagenNetwork.sendStability(player, data, now);
    }

    public static void forget(ServerPlayer player) {
        Outburst.forget(player);
        SENT.remove(player.getUUID());
        SLEPT.remove(player.getUUID());
    }
}
