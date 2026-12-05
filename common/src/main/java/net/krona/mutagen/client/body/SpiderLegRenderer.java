package net.krona.mutagen.client.body;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.krona.mutagen.Mutagen;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoObjectRenderer;
import software.bernie.geckolib.util.Color;
import software.bernie.geckolib.util.GeckoLibUtil;

/** A jointed transitional limb. Progress is sampled directly, so reversal and remote players agree. */
@Environment(EnvType.CLIENT)
public final class SpiderLegRenderer extends GeoObjectRenderer<SpiderLegRenderer.Leg> {
    private static final ResourceLocation TEXTURE = Mutagen.id("textures/entity/spider_limb.png");
    private static final SpiderLegRenderer INSTANCE = new SpiderLegRenderer();
    private final Leg leg = new Leg();

    private SpiderLegRenderer() { super(new Model()); }

    /** Average colour of the limb texture, used to tint it towards each spider's own legs. */
    private static final float[] LIMB = {49 / 255F, 40 / 255F, 34 / 255F};
    private static final java.util.Map<ResourceLocation, float[]> TINTS = new java.util.HashMap<>();

    /**
     * How far the vanilla legs have taken over, from 0 to 1. Since 0.2.2 the jointed legs fade out over a
     * short window while the vanilla legs are already drawn underneath, instead of switching at once.
     */
    public static float handoff(float progress) {
        return SpiderMorph.window(net.krona.mutagen.strain.Infection.overall(progress), 0.90F, 0.98F);
    }

    /**
     * Tint that brings the limb texture to the colour of the creature's own legs: brown for the spider,
     * blue-green for the cave spider. Both use the same texture layout, legs at (18, 0) to (54, 4).
     */
    public static float[] tint(@org.jetbrains.annotations.Nullable ResourceLocation texture) {
        if (texture == null) return new float[]{1, 1, 1};
        return TINTS.computeIfAbsent(texture, key -> {
            var resource = net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(key);
            if (resource.isEmpty()) return new float[]{1, 1, 1};
            try (var stream = resource.get().open();
                 var image = com.mojang.blaze3d.platform.NativeImage.read(stream)) {
                long r = 0, g = 0, b = 0, count = 0;
                int scale = Math.max(1, image.getWidth() / 64);
                for (int y = 0; y < 4 * scale && y < image.getHeight(); y++) {
                    for (int x = 18 * scale; x < 54 * scale && x < image.getWidth(); x++) {
                        int abgr = image.getPixelRGBA(x, y);
                        if ((abgr >>> 24) == 0) continue;
                        r += abgr & 0xFF;
                        g += (abgr >> 8) & 0xFF;
                        b += (abgr >> 16) & 0xFF;
                        count++;
                    }
                }
                if (count == 0) return new float[]{1, 1, 1};
                return new float[]{
                        Math.min(1, r / (count * 255F) / LIMB[0]),
                        Math.min(1, g / (count * 255F) / LIMB[1]),
                        Math.min(1, b / (count * 255F) / LIMB[2])};
            } catch (Exception e) {
                return new float[]{1, 1, 1};
            }
        });
    }

    public static void render(ModelPart posed, MorphPlan.Target target, float growth, float progress,
                              float age, float[] tint, PoseStack pose, MultiBufferSource buffers, int light) {
        float alpha = 1 - handoff(progress);
        if (alpha <= 0.01F) return;
        INSTANCE.leg.growth = growth;
        INSTANCE.leg.progress = SpiderMorph.phase(progress);
        INSTANCE.leg.alpha = alpha;
        INSTANCE.leg.tint = tint;
        INSTANCE.leg.age = age;
        Box box = target.box();
        boolean right = target.part().part().contains("right");
        pose.pushPose();
        try {
            posed.translateAndRotate(pose);
            // Gecko geometry is authored root-to-tip along +X. ModelPart right legs point along -X.
            pose.translate((right ? box.maxX() : box.minX()) / 16.0F,
                    box.center().y / 16.0F, box.center().z / 16.0F);
            pose.scale((right ? -1 : 1) * box.size().x / 16.0F,
                    -box.size().y / 2.0F, box.size().z / 2.0F);
            RenderType type = alpha < 1 ? RenderType.entityTranslucent(TEXTURE)
                    : RenderType.entityCutoutNoCull(TEXTURE);
            INSTANCE.render(pose, INSTANCE.leg, buffers, type, buffers.getBuffer(type), light, 0);
        } finally {
            pose.popPose();
        }
    }

    @Override
    public Color getRenderColor(Leg animatable, float partialTick, int light) {
        float[] tint = animatable.tint;
        return Color.ofRGBA(tint[0], tint[1], tint[2], animatable.alpha);
    }

    @Override
    public void preRender(PoseStack pose, Leg animatable, BakedGeoModel model, MultiBufferSource buffers,
                          VertexConsumer vertices, boolean rerender, float partialTick, int light,
                          int overlay, int colour) {
        // ObjectRenderer's default half-block offset is inappropriate for an attached body part.
        this.objectRenderTranslations.set(pose.last().pose());
    }

    public static final class Leg implements GeoAnimatable {
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
        float growth, progress, alpha, age;
        float[] tint = {1, 1, 1};
        @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {}
        @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
        @Override public double getTick(Object object) { return age; }
    }

    private static final class Model extends GeoModel<Leg> {
        @Override public ResourceLocation getModelResource(Leg leg) {
            return Mutagen.id("geo/spider_limb.geo.json");
        }
        @Override public ResourceLocation getTextureResource(Leg leg) { return TEXTURE; }
        @Override public ResourceLocation getAnimationResource(Leg leg) {
            return Mutagen.id("animations/spider_limb.animation.json");
        }

        @Override
        public void handleAnimations(Leg leg, long instance, AnimationState<Leg> state, float partialTick) {
            // No shared playback clock or growing per-player manager cache: overwrite every joint per draw.
            float folded = 1 - SpiderMorph.window(leg.growth, 0.10F, 0.95F);
            float joint = (1 - SpiderMorph.window(leg.progress, 0.65F, 0.96F));
            float breath = (float)Math.sin(leg.age * 0.12F) * 0.025F * joint;
            getBone("upper").ifPresent(b -> b.setRotZ(-0.75F * folded + breath));
            getBone("lower").ifPresent(b -> b.setRotZ(1.65F * folded + 0.28F * joint));
            getBone("tip").ifPresent(b -> b.setRotZ(-0.90F * folded - 0.28F * joint));
        }
    }
}
