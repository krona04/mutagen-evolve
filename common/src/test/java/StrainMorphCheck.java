import java.io.File;
import java.util.*;
import net.krona.mutagen.strain.Strain.Bone;
import org.joml.*;

/** Runs the production transformation of every shipped strain: finite, smooth, connected, and ending as the creature. */
public class StrainMorphCheck {
    /** Strains whose body must stay one connected skeleton on the way down. A wolf's mane fills the gap at its neck. */
    static final Set<String> JOINTED = Set.of("cat", "fox", "goat", "axolotl");
    /** Humanoids add their outer clothing layer only in full form, so their last stage is not compared. */
    static final Set<String> EXACT = Set.of("fox", "goat", "axolotl", "witch", "shulker");
    static final Set<String> NEW = Set.of("fox", "goat", "axolotl", "witch", "shulker", "wither_skeleton", "zombified_piglin");

    public static void main(String[] args) throws Exception {
        if (!MorphWorld.enter("StrainMorphCheck", args)) return;
        int bodies = 0, strains = 0;
        List<String> failures = new ArrayList<>();
        File[] files = new File("common/src/main/resources/data/mutagen/mutagen/strains").listFiles((d, n) -> n.endsWith(".json"));
        Arrays.sort(files);
        for (File file : files) {
            String id = file.getName().replace(".json", "");
            MorphWorld world = new MorphWorld(id);
            strains++;
            Map<Bone, Vector3f[]> last = null;
            float jump = 0, gap = 0, sink = 0;
            for (int step = 0; step <= 320; step++) {
                var body = world.at(java.lang.Math.min(99.99F, 20 + step * 0.25F));
                bodies++;
                for (var q : body.quads()) for (Vector3f p : q.p()) if (!p.isFinite()) throw new AssertionError(id + ": not finite at step " + step);
                for (Bone bone : Bone.values()) {
                    Vector3f[] c = body.corners().get(bone);
                    for (int i = 0; i < 8; i++) {
                        sink = java.lang.Math.max(sink, c[i].y - 24);
                        if (last != null) jump = java.lang.Math.max(jump, c[i].distance(last.get(bone)[i]));
                    }
                    if (bone != Bone.BODY) gap = java.lang.Math.max(gap, gap(c, body.corners().get(Bone.BODY)));
                }
                last = body.corners();
            }
            // Every corner of the finished creature has to be drawn by the last stage.
            float miss = 0;
            var end = world.at(99.99F).quads();
            for (var q : world.creature()) for (Vector3f p : q.p()) {
                float best = Float.MAX_VALUE;
                for (var e : end) for (Vector3f o : e.p()) best = java.lang.Math.min(best, o.distance(p));
                miss = java.lang.Math.max(miss, best);
            }
            float own = 0;
            for (var q : world.creature()) for (Vector3f p : q.p()) own = java.lang.Math.max(own, p.y - 24);
            sink -= own;
            System.out.printf("%-17s jump %.2f  gap %.2f  sinks %.2f  final miss %.2f%n", id, jump, gap, sink, miss);
            if (NEW.contains(id)) {
                if (sink > 0.5F) failures.add(id + " sinks " + sink + " px deeper than the creature");
                if (jump > 0.6F) failures.add(id + " jumps " + jump);
                if (EXACT.contains(id) && miss > 0.35F) failures.add(id + " ends " + miss + " px away from the creature");
            }
            if (JOINTED.contains(id) && gap > 1.5F) failures.add(id + " comes apart by " + gap);
        }
        if (!failures.isEmpty()) throw new AssertionError(failures);
        System.out.println("PASS: " + strains + " strains, " + bodies + " bodies");
    }

    /** Distance between the axis-aligned bounds of two boxes, 0 when they touch. */
    static float gap(Vector3f[] a, Vector3f[] b) {
        Vector3f d = new Vector3f();
        for (int axis = 0; axis < 3; axis++) {
            float a0 = Float.MAX_VALUE, a1 = -Float.MAX_VALUE, b0 = a0, b1 = a1;
            for (int i = 0; i < 8; i++) {
                a0 = java.lang.Math.min(a0, a[i].get(axis)); a1 = java.lang.Math.max(a1, a[i].get(axis));
                b0 = java.lang.Math.min(b0, b[i].get(axis)); b1 = java.lang.Math.max(b1, b[i].get(axis));
            }
            d.setComponent(axis, java.lang.Math.max(0, java.lang.Math.max(a0 - b1, b0 - a1)));
        }
        return d.length();
    }
}
