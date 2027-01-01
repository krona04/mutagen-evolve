package net.krona.mutagen.mixin.client;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.monster.Shulker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Pose the shulker drawn in place of a player without running its AI. */
@Mixin(Shulker.class)
public interface ShulkerAccessor {
    @Accessor("currentPeekAmount")
    void mutagen$setPeek(float peek);

    @Accessor("currentPeekAmountO")
    void mutagen$setPeekOld(float peek);

    @Invoker("setAttachFace")
    void mutagen$setAttachFace(Direction side);
}
