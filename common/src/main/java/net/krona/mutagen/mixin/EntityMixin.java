package net.krona.mutagen.mixin;

import net.krona.mutagen.mutation.Mutation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Let spider strains move through cobwebs. Berry bushes and powder snow still slow them.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    /** Silent paws: no footstep sound and no vibration for the sculk (0.3). */
    @Inject(method = "vibrationAndSoundEffectsFromBlock", at = @At("HEAD"), cancellable = true)
    private void mutagen$silentSteps(net.minecraft.core.BlockPos pos, BlockState state, boolean playStepSound,
                                     boolean broadcastGameEvent, Vec3 movement,
                                     org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player player && !player.isSpectator() && Mutation.silentSteps(player)) {
            cir.setReturnValue(false);
        }
    }

    /** A settled block body is solid: others can stand on it and cannot walk through it (0.3). */
    @Inject(method = "canBeCollidedWith", at = @At("HEAD"), cancellable = true)
    private void mutagen$solidBody(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player player && player.isAlive()
                && net.krona.mutagen.mutation.BlockBody.settled(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "makeStuckInBlock", at = @At("HEAD"), cancellable = true)
    private void mutagen$walkThroughWebs(BlockState state, Vec3 motionMultiplier, CallbackInfo ci) {
        if (state.is(Blocks.COBWEB) && (Object) this instanceof Player player && Mutation.walksThroughWebs(player)) {
            ci.cancel();
        }
    }
}
