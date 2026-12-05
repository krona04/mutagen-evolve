import java.util.*;
import net.krona.mutagen.client.body.*;
import net.krona.mutagen.strain.Strain;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Bodies that go down on all fours: exact endpoints, closed joints, no jumps, feet at ground level. */
public class JointMorphCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    static float gap(Box box, Vector3f p) {
        return new Vector3f(Math.max(0, Math.max(box.minX() - p.x, p.x - box.maxX())),
                Math.max(0, Math.max(box.minY() - p.y, p.y - box.maxY())),
                Math.max(0, Math.max(box.minZ() - p.z, p.z - box.maxZ()))).length();
    }

    public static void main(String[] args) throws Exception {
        var cacheField = Box.class.getDeclaredField("CACHE"); cacheField.setAccessible(true);
        @SuppressWarnings("unchecked") Map<ModelPart, Box> cache = (Map<ModelPart, Box>) cacheField.get(null);
        int poses = 0;
        for (String profile : List.of("wolf", "creeper", "spider", "cave_spider")) {
            ModelPart root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot();
            PlayerModel<?> player = new PlayerModel<>(root, false);
            for (Strain.Bone bone : Strain.Bone.values())
                cache.put(BodyMorph.bone(player, bone), CompactMorphCheck.core(BodyMorph.bone(player, bone)).box());
            boolean spider = profile.endsWith("spider");
            ModelPart mob = switch (profile) {
                case "wolf" -> LayerDefinition.create(WolfModel.createMeshDefinition(CubeDeformation.NONE), 64, 32).bakeRoot();
                case "creeper" -> CreeperModel.createBodyLayer(CubeDeformation.NONE).bakeRoot();
                default -> SpiderModel.createSpiderBodyLayer().bakeRoot();
            };
            var ends = new EnumMap<Strain.Bone, JointMorph.End>(Strain.Bone.class);
            for (Strain.Bone bone : Strain.Bone.values()) {
                ModelPart part = mob.getChild(switch (bone) {
                    case HEAD -> "head";
                    case BODY -> spider ? "body0" : "body";
                    case RIGHT_ARM -> "right_front_leg";
                    case LEFT_ARM -> "left_front_leg";
                    case RIGHT_LEG -> "right_hind_leg";
                    case LEFT_LEG -> "left_hind_leg";
                });
                var core = CompactMorphCheck.core(part);
                Quaternionf align = new Quaternionf();
                if (spider && bone == Strain.Bone.BODY) align.rotationX((float) Math.PI / 2);
                if (spider && bone != Strain.Bone.BODY && bone != Strain.Bone.HEAD)
                    align.rotationZ((core.box().maxX() > 8 ? -1 : 1) * (float) Math.PI / 2);
                float scale = profile.equals("cave_spider") ? 0.7F : 1;
                Matrix4f goal = new Matrix4f().translate(0, 1.5F * (1 - scale), 0).scale(scale);
                ends.put(bone, JointMorph.End.of(Poses.apply(goal, part).mul(core.relative()), align,
                        core.box().rotated(new Quaternionf(align).conjugate())));
            }
            var previous = new EnumMap<Strain.Bone, Vector3f[]>(Strain.Bone.class);
            for (int i = 0; i <= 1000; i++) {
                float progress = 21 + 79F * i / 1000;
                root.getAllParts().forEach(ModelPart::resetPose);
                var human = new EnumMap<Strain.Bone, Vector3f>(Strain.Bone.class);
                for (Strain.Bone bone : Strain.Bone.values()) {
                    ModelPart part = BodyMorph.bone(player, bone);
                    human.put(bone, new Vector3f(part.x, part.y, part.z));
                }
                var frame = new JointMorph.Frame(player, profile, progress, ends.get(Strain.Bone.BODY));
                float t = JointMorph.phase(profile, progress);
                WolfMorph.Pose torso = null;
                Quaternionf torsoRotation = null;
                for (Strain.Bone bone : new Strain.Bone[]{Strain.Bone.BODY, Strain.Bone.HEAD, Strain.Bone.RIGHT_ARM,
                        Strain.Bone.LEFT_ARM, Strain.Bone.RIGHT_LEG, Strain.Bone.LEFT_LEG}) {
                    ModelPart part = BodyMorph.bone(player, bone);
                    var end = ends.get(bone);
                    var pose = frame.reshape(bone, part, end);
                    var rotation = Poses.rotation(part);
                    String at = profile + " " + bone + " at " + progress;
                    if (bone == Strain.Bone.BODY) { torso = pose; torsoRotation = rotation; }
                    else {
                        Vector3f local = new Quaternionf(torsoRotation).conjugate()
                                .transform(new Vector3f(pose.pivot()).sub(torso.pivot()));
                        // Never wider than in the finished creature, where a mane or an abdomen fills it.
                        var last = ends.get(Strain.Bone.BODY);
                        float finalGap = gap(last.box(), new Quaternionf(last.rotation()).conjugate()
                                .transform(new Vector3f(end.pivot()).sub(last.pivot())));
                        check(gap(torso.shape(), local) < Math.max(1, finalGap) + 0.01F, "Open joint: " + at + " " + gap(torso.shape(), local));
                    }
                    Box box = pose.shape();
                    Vector3f[] corners = new Vector3f[8];
                    float low = -100;
                    for (int c = 0; c < 8; c++) {
                        corners[c] = rotation.transform(new Vector3f((c & 1) == 0 ? box.minX() : box.maxX(),
                                (c & 2) == 0 ? box.minY() : box.maxY(), (c & 4) == 0 ? box.minZ() : box.maxZ())).add(pose.pivot());
                        check(corners[c].isFinite(), "Invalid pose: " + at);
                        low = Math.max(low, corners[c].y);
                        if (previous.get(bone) != null)
                            check(corners[c].distance(previous.get(bone)[c]) < 0.6F, "Jump: " + at);
                    }
                    previous.put(bone, corners);
                    check(low < 25.2F, "Below the ground: " + at + " " + low);
                    // A spider's own front legs do not quite touch the ground in the rest pose.
                    float tip = -100;
                    for (int c = 0; c < 8; c++) tip = Math.max(tip, end.rotation().transform(new Vector3f(
                            (c & 1) == 0 ? end.box().minX() : end.box().maxX(), (c & 2) == 0 ? end.box().minY() : end.box().maxY(),
                            (c & 4) == 0 ? end.box().minZ() : end.box().maxZ())).add(end.pivot()).y);
                    if (bone == Strain.Bone.RIGHT_LEG || bone == Strain.Bone.LEFT_LEG)
                        check(low > (spider ? tip - 1.5F : 22.5F), "Hind foot in the air: " + at + " " + low);
                    if (t > 0.72F && (bone == Strain.Bone.RIGHT_ARM || bone == Strain.Bone.LEFT_ARM))
                        check(low > (spider ? tip - 1.5F : 22F), "Front foot in the air: " + at + " " + low + ", finished " + tip);
                    if (i == 0) check(pose.pivot().distance(human.get(bone)) < 0.001F
                            && box.size().distance(Box.of(part).size()) < 0.001F, "Human endpoint moved: " + at);
                    if (i == 1000) check(pose.pivot().distance(end.pivot()) < 0.001F
                            && box.size().distance(end.box().size()) < 0.001F
                            && java.lang.Math.abs(rotation.dot(end.rotation())) > 0.9999F, "Creature endpoint missed: " + at);
                    poses++;
                }
            }
        }
        System.out.println("PASS: " + poses + " jointed poses of wolf, creeper and both spiders, closed joints and grounded feet");
    }
}
