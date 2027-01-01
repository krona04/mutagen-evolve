package net.krona.mutagen.stability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.krona.mutagen.ability.AbilityTargets;
import net.krona.mutagen.ability.AbilityUse;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One way a creature lashes out during a breakdown (0.3). A strain lists them in its {@code "stability"}
 * block as {@code "outbursts"}; each one rolls its {@code chance} every second of the breakdown. A strain without
 * outbursts falls back to {@link #GENERIC}.
 * <p>
 * Outbursts never strike allies, tamed pets or players when PvP is off, never break blocks, and never take
 * the player below half a heart.
 *
 * @param type    what happens
 * @param chance  chance per second, 0–1
 * @param radius  reach in blocks: target search, teleport range, explosion size
 * @param power   push strength, jump height, or hunger drained
 * @param damage  damage dealt to targets
 * @param effect  status effect for {@code aura}
 * @param seconds how long effects or burning last
 */
public record Outburst(Type type, float chance, float radius, float power, float damage,
                       Optional<Holder<MobEffect>> effect, int seconds) {
    public static final Codec<Outburst> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Type.CODEC.fieldOf("type").forGetter(Outburst::type),
            Codec.floatRange(0.0F, 1.0F).optionalFieldOf("chance", 0.25F).forGetter(Outburst::chance),
            Codec.floatRange(0.5F, 32.0F).optionalFieldOf("radius", 4.0F).forGetter(Outburst::radius),
            Codec.floatRange(0.0F, 4.0F).optionalFieldOf("power", 1.0F).forGetter(Outburst::power),
            Codec.floatRange(0.0F, 40.0F).optionalFieldOf("damage", 2.0F).forGetter(Outburst::damage),
            BuiltInRegistries.MOB_EFFECT.holderByNameCodec().optionalFieldOf("effect").forGetter(Outburst::effect),
            Codec.intRange(1, 120).optionalFieldOf("seconds", 5).forGetter(Outburst::seconds)
    ).apply(instance, Outburst::new));

    /** The breakdown of a strain that describes none: random abilities, jerks, and a strike every few seconds. */
    public static final List<Outburst> GENERIC = List.of(
            new Outburst(Type.ABILITY, 0.25F, 4.0F, 1.0F, 2.0F, Optional.empty(), 5),
            new Outburst(Type.JERK, 0.33F, 4.0F, 1.0F, 2.0F, Optional.empty(), 5),
            new Outburst(Type.PULSE, 0.2F, 3.0F, 1.0F, 2.0F, Optional.empty(), 5));

    /** Creeper-style fuses: the hiss comes first, the blast a second and a half later. */
    private static final Map<UUID, Fuse> FUSES = new HashMap<>();

    private record Fuse(long at, Outburst outburst) {
    }

    public enum Type implements StringRepresentable {
        /** Fire one of the strain's own abilities involuntarily. */
        ABILITY,
        /** A random jerk of the body. */
        JERK,
        /** Strike everything within the radius. */
        PULSE,
        /** Leap at the nearest target and bite or strike it. */
        LUNGE,
        /** Burn food: the creature is starving. */
        HUNGER,
        /** Teleport at random within the radius. */
        TELEPORT,
        /** Hiss, then blow up without breaking blocks. */
        DETONATE,
        /** Bounce high into the air. */
        BOUNCE,
        /** Apply {@code effect} to everything within the radius. */
        AURA,
        /** Set everything within the radius on fire. */
        IGNITE,
        /** Throw everything within the radius back with a hiss. */
        SHOCKWAVE;

        public static final Codec<Type> CODEC = StringRepresentable.fromEnum(Type::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Run every second of a breakdown, before the outbursts roll: a lit fuse goes off. */
    static void tickFuse(ServerPlayer player) {
        Fuse fuse = FUSES.get(player.getUUID());
        long now = player.level().getGameTime();
        if (fuse != null && now >= fuse.at()) {
            FUSES.remove(player.getUUID());
            // A fuse left over from a breakdown that ended early does not go off in the next one.
            if (now - fuse.at() < 40) {
                fuse.outburst().explode(player);
            }
        }
    }

    static void forget(ServerPlayer player) {
        FUSES.remove(player.getUUID());
    }

    void run(ServerPlayer player, RandomSource random) {
        switch (type) {
            case ABILITY -> AbilityUse.involuntary(player, random);
            case JERK -> jerk(player, random, 0.35D * power);
            case PULSE -> {
                for (LivingEntity target : targets(player)) {
                    target.hurt(player.damageSources().playerAttack(player), damage);
                }
                particles(player, ParticleTypes.SWEEP_ATTACK, 4);
                sound(player, SoundEvents.PLAYER_ATTACK_SWEEP, 0.8F);
            }
            case LUNGE -> lunge(player, random);
            case HUNGER -> {
                player.causeFoodExhaustion(4.0F * power);
                sound(player, SoundEvents.PLAYER_BURP, 0.5F);
            }
            case TELEPORT -> teleport(player, random);
            case DETONATE -> {
                if (!FUSES.containsKey(player.getUUID())) {
                    FUSES.put(player.getUUID(), new Fuse(player.level().getGameTime() + 30, this));
                    sound(player, SoundEvents.CREEPER_PRIMED, 1.0F);
                }
            }
            case BOUNCE -> {
                Vec3 motion = player.getDeltaMovement();
                double lift = Math.min(0.75D, 0.42D + 0.25D * power);
                player.setDeltaMovement(motion.x + random.nextGaussian() * 0.2D, lift, motion.z + random.nextGaussian() * 0.2D);
                player.hurtMarked = true;
                sound(player, SoundEvents.SLIME_JUMP, 0.8F);
            }
            case AURA -> effect.ifPresent(holder -> {
                for (LivingEntity target : targets(player)) {
                    target.addEffect(new MobEffectInstance(holder, seconds * 20, 0), player);
                }
                particles(player, ParticleTypes.WITCH, 12);
            });
            case IGNITE -> {
                for (LivingEntity target : targets(player)) {
                    target.igniteForSeconds(seconds);
                }
                particles(player, ParticleTypes.FLAME, 20);
                sound(player, SoundEvents.BLAZE_SHOOT, 0.8F);
            }
            case SHOCKWAVE -> {
                for (LivingEntity target : targets(player)) {
                    Vec3 away = target.position().subtract(player.position()).multiply(1.0D, 0.0D, 1.0D);
                    target.knockback(0.6D * power, -away.x, -away.z);
                    if (damage > 0.0F) {
                        target.hurt(player.damageSources().playerAttack(player), damage);
                    }
                }
                particles(player, ParticleTypes.CLOUD, 16);
                sound(player, SoundEvents.CAT_HISS, 1.0F);
            }
        }
    }

    private List<LivingEntity> targets(ServerPlayer player) {
        return player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius),
                target -> AbilityTargets.valid(player, target, radius));
    }

    private static void jerk(ServerPlayer player, RandomSource random, double strength) {
        player.push(random.nextGaussian() * strength, 0.15D, random.nextGaussian() * strength);
        player.hurtMarked = true;
    }

    private void lunge(ServerPlayer player, RandomSource random) {
        LivingEntity target = targets(player).stream()
                .min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
        if (target == null) {
            jerk(player, random, 0.5D * power);
            return;
        }
        Vec3 toward = target.position().subtract(player.position());
        Vec3 flat = new Vec3(toward.x, 0.0D, toward.z).normalize();
        player.setDeltaMovement(flat.x * 0.9D * power, 0.35D, flat.z * 0.9D * power);
        player.hurtMarked = true;
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        if (player.distanceToSqr(target) <= 9.0D) {
            target.hurt(player.damageSources().playerAttack(player), damage);
            player.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        }
    }

    private void teleport(ServerPlayer player, RandomSource random) {
        if (player.isPassenger()) {
            player.stopRiding();
        }
        Vec3 from = player.position();
        for (int attempt = 0; attempt < 16; attempt++) {
            double x = player.getX() + (random.nextDouble() - 0.5D) * 2.0D * radius;
            double y = Mth.clamp(player.getY() + random.nextInt(17) - 8, player.level().getMinBuildHeight(),
                    player.serverLevel().getMinBuildHeight() + player.serverLevel().getLogicalHeight() - 1);
            double z = player.getZ() + (random.nextDouble() - 0.5D) * 2.0D * radius;
            if (player.randomTeleport(x, y, z, true)) {
                player.level().playSound(null, from.x, from.y, from.z, SoundEvents.ENDERMAN_TELEPORT,
                        SoundSource.PLAYERS, 1.0F, 1.0F);
                sound(player, SoundEvents.ENDERMAN_TELEPORT, 1.0F);
                player.resetFallDistance();
                return;
            }
        }
    }

    private void explode(ServerPlayer player) {
        // A blast that hurts and throws, but breaks no blocks and spares the player's life.
        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.5D,
                player.getZ(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.PLAYERS, 2.0F, 0.9F);
        for (LivingEntity target : targets(player)) {
            double falloff = 1.0D - Math.sqrt(player.distanceToSqr(target)) / (radius + 1.0D);
            target.hurt(player.damageSources().playerAttack(player), (float) (damage * Math.max(0.25D, falloff)));
            Vec3 away = target.position().subtract(player.position());
            target.knockback(1.2D * power * falloff, -away.x, -away.z);
        }
        hurtSelf(player, damage / 3.0F);
    }

    /** Self-harm that never takes the player below half a heart. */
    static void hurtSelf(ServerPlayer player, float amount) {
        float allowed = Math.min(amount, player.getHealth() - 1.0F);
        if (allowed > 0.0F) {
            player.hurt(player.damageSources().magic(), allowed);
        }
    }

    private static void sound(ServerPlayer player, @Nullable SoundEvent sound, float volume) {
        if (sound != null) {
            player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, volume,
                    0.8F + player.getRandom().nextFloat() * 0.4F);
        }
    }

    private void particles(ServerPlayer player, ParticleOptions particle, int count) {
        player.serverLevel().sendParticles(particle, player.getX(), player.getY() + 1.0D, player.getZ(), count,
                radius * 0.4D, 0.5D, radius * 0.4D, 0.02D);
    }
}
