package net.krona.mutagen.client.body;

import net.krona.mutagen.strain.Strain;
import net.minecraft.world.entity.EntityType;
import org.joml.*;

/** Every human core cuboid persists and deforms into its wolf or cat counterpart. No limb alpha or collapse. */
public final class WolfMorph {
    private WolfMorph() {}
    public static boolean supports(Strain strain) { return strain.entityType() == EntityType.WOLF || strain.entityType() == EntityType.CAT; }
    public record Pose(Vector3f pivot, Box shape, float material) {}
}
