package net.krona.mutagen.client.body;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.krona.mutagen.strain.Infection;
import net.krona.mutagen.strain.Strain;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import org.joml.Quaternionf;

/** Authored intermediate anatomy, evaluated from infection progress rather than wall-clock time. */
@Environment(EnvType.CLIENT)
public final class SpiderMorph {
    private SpiderMorph() {}

    public static boolean supports(Strain strain) {
        return strain.entityType() == EntityType.SPIDER || strain.entityType() == EntityType.CAVE_SPIDER;
    }

    public static float phase(float progress) {
        return Infection.overall(progress);
    }

    public static float window(float t, float from, float to) {
        float x = Mth.clamp((t - from) / (to - from), 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** How much of the human surface the spider's own surface covers. */
    public static float cover(float progress) {
        return window(phase(progress), 0.40F, 0.98F);
    }

    /** Additional front and rear pairs first; abdomen grows after the supports have emerged. */
    public static float growth(MorphPlan.Target target, float progress) {
        float p = phase(progress);
        String name = target.part().part();
        if (name.contains("middle_front")) return window(p, 0.04F, 0.27F);
        if (name.contains("middle_hind")) return window(p, 0.13F, 0.36F);
        return window(p, 0.42F, 0.90F);
    }

    /** Grow legs along their long axis and unfold them from the thorax, keeping their roots attached. */
    public static void unfold(ModelPart part, MorphPlan.Target target, float growth) {
        if (!target.part().part().contains("leg")) return;
        float side = target.part().part().contains("right") ? -1 : 1;
        Quaternionf folded = new Quaternionf().rotationZ(side * 1.25F);
        Poses.setRotation(part, Poses.rotation(part).mul(folded.slerp(new Quaternionf(), growth)));
        float scale = part.xScale / Math.max(growth, 0.0001F);
        part.xScale = scale * growth;
        part.yScale = scale * window(growth, 0, 0.35F);
        part.zScale = part.yScale;
    }
}
