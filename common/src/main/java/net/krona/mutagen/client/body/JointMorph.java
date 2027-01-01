package net.krona.mutagen.client.body;

import net.krona.mutagen.strain.Infection;
import net.krona.mutagen.strain.Strain;
import net.krona.mutagen.strain.TransformationProgress;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The human body goes down on all fours as one jointed skeleton: wolf, cat, fox, goat, axolotl,
 * creeper and both spiders.
 * <p>
 * The torso tips over its hips. The neck, shoulders and hips are points on the torso's surface that slide from
 * their human place to the creature's, so no joint opens however far the torso has tipped. Limbs keep their feet
 * on the ground while they change length.
 */
public final class JointMorph {
    /** Model space has the ground 24 pixels below its origin. */
    static final float GROUND = 24;

    private JointMorph() {}

    public static boolean supports(String profile) {
        return switch (profile) {
            case "wolf", "cat", "fox", "goat", "axolotl", "creeper", "spider", "cave_spider" -> true;
            default -> false;
        };
    }

    public static boolean supports(Strain strain) {
        return strain.id().getNamespace().equals("mutagen") && supports(strain.profile()) || SpiderMorph.supports(strain);
    }

    /** Shape and joints share one phase with the hitbox and the camera. */
    public static float phase(String profile, float progress) {
        return TransformationProgress.dimensions(profile, progress);
    }

    /** The torso tips ahead of the rest, so the hands reach the ground before the legs shorten. */
    private static float tip(float t) {
        return MorphSequence.window(t, 0, 0.80F);
    }

    /** A bone's place at one end of the transformation. The box is in bone coordinates, in model pixels. */
    public record End(Vector3f pivot, Quaternionf rotation, Box box) {
        public static End of(ModelPart part) {
            return new End(new Vector3f(part.x, part.y, part.z), Poses.rotation(part), Box.of(part));
        }

        public static End of(Matrix4f goal, Quaternionf align, Box aligned) {
            return new End(Poses.pivot(goal), Poses.rotation(goal).mul(align), aligned.times(Poses.scale(goal)));
        }

        Vector3f local(Vector3f point) {
            return new Quaternionf(rotation).conjugate().transform(new Vector3f(point).sub(pivot));
        }

        Vector3f world(Vector3f point) {
            return rotation.transform(new Vector3f(point)).add(pivot);
        }
    }

    /** A point near a box: the nearest point of the box in relative coordinates, and the rest in pixels. */
    private record Anchor(Vector3f inside, Vector3f outside) {
        static Anchor of(Box box, Vector3f point) {
            Vector3f nearest = clamp(box, point);
            Vector3f size = box.size();
            return new Anchor(new Vector3f((nearest.x - box.minX()) / size.x, (nearest.y - box.minY()) / size.y,
                    (nearest.z - box.minZ()) / size.z), new Vector3f(point).sub(nearest));
        }

        Vector3f on(Box box) {
            Vector3f size = box.size();
            return new Vector3f(box.minX() + size.x * inside.x, box.minY() + size.y * inside.y,
                    box.minZ() + size.z * inside.z).add(outside);
        }

        Anchor lerp(Anchor to, float t) {
            return new Anchor(new Vector3f(inside).lerp(to.inside, t), new Vector3f(outside).lerp(to.outside, t));
        }
    }

    private static Vector3f clamp(Box box, Vector3f point) {
        return new Vector3f(Math.clamp(point.x, box.minX(), box.maxX()), Math.clamp(point.y, box.minY(), box.maxY()),
                Math.clamp(point.z, box.minZ(), box.maxZ()));
    }

    /**
     * Where a growing part sits on a torso that still has a different size. The distance from the surface grows
     * with the part and does not stretch with the torso, so a small part never floats away from the body.
     */
    public static Vector3f grownAt(Box creature, Box shape, Vector3f point, float growth) {
        return grownAt(creature, shape, point, new Vector3f(growth));
    }

    /** The same with a separate growth for each axis. */
    public static Vector3f grownAt(Box creature, Box shape, Vector3f point, Vector3f growth) {
        Anchor anchor = Anchor.of(creature, point);
        return new Anchor(anchor.inside, new Vector3f(anchor.outside).mul(growth)).on(shape);
    }

    public static final class Frame {
        private final End[] human = new End[Strain.Bone.values().length];
        private final String profile;
        private final float t, overall;
        private final End creatureTorso;
        private final End torso;

        public Frame(PlayerModel<?> model, String profile, float progress, End creatureTorso) {
            for (Strain.Bone bone : Strain.Bone.values()) human[bone.ordinal()] = End.of(BodyMorph.bone(model, bone));
            this.profile = profile;
            this.t = phase(profile, progress);
            this.overall = Infection.overall(progress);
            this.creatureTorso = creatureTorso;
            End own = human[Strain.Bone.BODY.ordinal()];
            Box shape = own.box.lerp(creatureTorso.box, t);
            Quaternionf rotation = new Quaternionf(own.rotation).slerp(creatureTorso.rotation, tip(t));
            Vector3f hips = own.world(hips(own.box)).lerp(creatureTorso.world(hips(creatureTorso.box)), t);
            this.torso = new End(hips.sub(rotation.transform(hips(shape))), rotation, shape);
        }

        private static Vector3f hips(Box box) {
            return new Vector3f((box.minX() + box.maxX()) / 2, box.maxY(), (box.minZ() + box.maxZ()) / 2);
        }

        public WolfMorph.Pose reshape(Strain.Bone bone, ModelPart part, End creature) {
            End result = bone == Strain.Bone.BODY ? torso : limb(bone, creature);
            Poses.setRotation(part, result.rotation);
            Box.Fit fit = Box.of(part).fit(result.box);
            part.xScale = fit.scale().x;
            part.yScale = fit.scale().y;
            part.zScale = fit.scale().z;
            Vector3f position = BodyMorph.rotate(part, fit.offset()).add(result.pivot);
            part.setPos(position.x, position.y, position.z);
            return new WolfMorph.Pose(result.pivot, result.box, MorphSequence.window(overall, 0.10F, 1));
        }

        private End limb(Strain.Bone bone, End creature) {
            End own = human[bone.ordinal()], ownTorso = human[Strain.Bone.BODY.ordinal()];
            Anchor joint = Anchor.of(ownTorso.box, ownTorso.local(own.pivot))
                    .lerp(Anchor.of(creatureTorso.box, creatureTorso.local(creature.pivot)), t);
            Vector3f pivot = torso.world(joint.on(torso.box));
            Quaternionf rotation = new Quaternionf(own.rotation).slerp(creature.rotation, t);
            Box shape = own.box.lerp(creature.box, t);
            if (bone != Strain.Bone.HEAD) shape = stand(bone, creature, pivot, shape);
            return new End(pivot, rotation, shape);
        }

        /** Change a limb's length so that its foot meets the ground. A walking limb still swings freely. */
        private Box stand(Strain.Bone bone, End creature, Vector3f pivot, Box shape) {
            boolean arm = bone == Strain.Bone.RIGHT_ARM || bone == Strain.Bone.LEFT_ARM;
            float weight = (arm ? MorphSequence.window(t, 0.25F, 0.65F) : MorphSequence.window(t, 0, 0.25F))
                    * (1 - MorphSequence.window(t, 0.88F, 1));
            if (weight <= 0) return shape;
            // The legs of a spider and an axolotl spread sideways; the others stand straight.
            float down = profile.endsWith("spider") || profile.equals("axolotl")
                    ? new Quaternionf().slerp(creature.rotation, t).transform(new Vector3f(0, 1, 0)).y : 1;
            // A nearly level leg cannot reach the ground by growing longer.
            weight *= MorphSequence.window(down, 0.25F, 0.55F);
            if (weight <= 0) return shape;
            float thickness = (shape.maxX() - shape.minX()) / 2 * (float) Math.sqrt(Math.max(0, 1 - down * down));
            float reach = Math.clamp((GROUND - pivot.y - thickness) / down, shape.maxY() * 0.6F, shape.maxY() * (profile.equals("creeper") ? 1.4F : 1.25F));
            float overlap = weight * 1.5F;
            return new Box(shape.minX(), shape.minY() - (arm ? 0 : overlap), shape.minZ(), shape.maxX(),
                    shape.maxY() + (reach - shape.maxY()) * weight, shape.maxZ());
        }
    }
}
