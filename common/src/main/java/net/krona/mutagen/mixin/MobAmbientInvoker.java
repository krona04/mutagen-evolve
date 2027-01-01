package net.krona.mutagen.mixin;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The creature's idle voice, which a trembling body lets slip (0.3 stability). */
@Mixin(Mob.class)
public interface MobAmbientInvoker {
    @Invoker("getAmbientSound")
    @Nullable
    SoundEvent mutagen$ambientSound();
}
