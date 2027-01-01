package net.krona.mutagen.mixin.client;

import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/**
 * The model definitions themselves, before {@code bakeLayer}. Model-replacing mods such as Entity Model
 * Features swap the result of {@code bakeLayer} for a resource pack's model; the transformation needs the
 * plain geometry its part paths were written for. Since 0.3.
 */
@Mixin(EntityModelSet.class)
public interface EntityModelSetAccessor {
    @Accessor("roots")
    Map<ModelLayerLocation, LayerDefinition> mutagen$getRoots();
}
