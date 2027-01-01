package net.krona.mutagen.mixin;

import net.krona.mutagen.mutation.Mutation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Effect immunity, wall climbing, and attacks by mutated players against mobs.
 * <p>
 * Player overrides {@code actuallyHurt}. Incoming player damage is handled by {@link PlayerMixin}.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "canBreatheUnderwater", at = @At("HEAD"), cancellable = true)
    private void mutagen$gills(CallbackInfoReturnable<Boolean> cir) {
        if ((Object)this instanceof Player player
                && net.krona.mutagen.mutation.AquaticAdaptation.aquatic(player)) cir.setReturnValue(true);
    }

    @Inject(method = "increaseAirSupply", at = @At("HEAD"), cancellable = true)
    private void mutagen$noLandRefill(int air, CallbackInfoReturnable<Integer> cir) {
        if ((Object)this instanceof Player player && !player.isCreative() && !player.isSpectator()
                && net.krona.mutagen.mutation.AquaticAdaptation.dependent(player)
                && !net.krona.mutagen.mutation.AquaticAdaptation.wet(player)) cir.setReturnValue(air);
    }

    /** Nothing shoves a settled block body (0.3). */
    @Inject(method = "isPushable", at = @At("HEAD"), cancellable = true)
    private void mutagen$notPushable(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player player && net.krona.mutagen.mutation.BlockBody.settled(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "knockback", at = @At("HEAD"), cancellable = true)
    private void mutagen$noKnockback(double strength, double x, double z, CallbackInfo ci) {
        if ((Object) this instanceof Player player && net.krona.mutagen.mutation.BlockBody.settled(player)) {
            ci.cancel();
        }
    }

    /** Apply the attacker's traits, such as bee venom, when they hit a mob. */
    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void mutagen$melee(DamageSource source, float amount, CallbackInfo ci) {
        Mutation.onDamaged((LivingEntity) (Object) this, source);
    }

    /** Traits may change an effect before it applies, such as longer potions for the witch (0.3). */
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), argsOnly = true)
    private MobEffectInstance mutagen$modifyEffect(MobEffectInstance instance) {
        if ((Object) this instanceof Player player && !player.level().isClientSide) {
            return Mutation.modifyEffect(player, instance);
        }
        return instance;
    }

    @Inject(method = "canBeAffected", at = @At("HEAD"), cancellable = true)
    private void mutagen$blockEffects(MobEffectInstance instance, CallbackInfoReturnable<Boolean> cir) {
        if (Mutation.blocksEffect((LivingEntity) (Object) this, instance.getEffect())) {
            cir.setReturnValue(false);
        }
    }

    /** Strains used to the cold, such as the stray, do not freeze in powder snow. */
    @Inject(method = "canFreeze", at = @At("HEAD"), cancellable = true)
    private void mutagen$coldBlooded(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player player && Mutation.resistsFreezing(player)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * Treat a wall the player presses against as climbable. Client and server both know the strain and
     * stage, so run the check on both sides.
     */
    @Inject(method = "onClimbable", at = @At("HEAD"), cancellable = true)
    private void mutagen$climbWalls(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player player && player.horizontalCollision && !player.isSpectator()
                && !player.getAbilities().flying && Mutation.climbs(player)) {
            cir.setReturnValue(true);
        }
    }
}
