import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import javax.imageio.ImageIO;
import net.krona.mutagen.client.body.*;
import net.krona.mutagen.strain.*;
import org.joml.*;

/** Pictures for the website: five stages and a card per strain on a transparent background, drawn without a client. */
public class MorphSite {
    static final int SS = 3;
    static final InfectionMask MASK = new InfectionMask(42);

    public static void main(String[] args) throws Exception {
        if (!MorphWorld.enter("MorphSite", args)) return;
        BufferedImage skin = read("player/" + args[1]);
        for (int a = 2; a < args.length; a++) {
            String id = args[a];
            MorphWorld world = new MorphWorld(id);
            BufferedImage fur = read(switch (id) {
                case "wither_skeleton" -> "skeleton/wither_skeleton"; case "zombified_piglin" -> "piglin/zombified_piglin";
                case "axolotl" -> "axolotl/axolotl_lucy"; case "shulker", "fox", "goat", "wolf", "zombie" -> id + "/" + id; default -> id; });
            // The cape and the "ears" of a player-like model are never drawn for a mob.
            for (String hidden : new String[] {"cloak", "ear"}) if (world.creature.hasChild(hidden)) world.creature.getChild(hidden).visible = false;
            float[] steps = {15, 33, 55, 85};
            for (int i = 0; i < 4; i++) save(args[0], id + "-" + (i + 1), world.at(steps[i]).quads(), skin, fur, world.strain, steps[i], 520, 600, 10, 560, 0.5F, 0);
            save(args[0], id + "-5", world.creature(), skin, fur, world.strain, 100, 520, 600, 10, 560, 0.5F, 0);
            save(args[0], "card_" + id, world.creature(), skin, fur, world.strain, 100, 900, 900, 18, 700, -0.61F, 0.42F);
        }
    }

    static BufferedImage read(String name) throws Exception {
        return ImageIO.read(MorphSite.class.getClassLoader().getResourceAsStream("assets/minecraft/textures/entity/" + name + ".png"));
    }

    static void save(String dir, String name, List<MorphWorld.Quad> quads, BufferedImage skin, BufferedImage fur, Strain strain, float progress,
                     int w, int h, float scale, float ground, float yaw, float pitch) throws Exception {
        int W = w * SS, H = h * SS;
        int[] big = new int[W * H]; float[] depth = new float[W * H]; Arrays.fill(depth, Float.MAX_VALUE);
        Matrix4f m = new Matrix4f().rotateX(pitch).rotateY(yaw);
        for (var q : quads) {
            Vector3f[] p = new Vector3f[4];
            for (int i = 0; i < 4; i++) {
                p[i] = m.transformPosition(new Vector3f(q.p()[i]).sub(0, 24, 0));
                p[i].set(W / 2F + p[i].x * scale * SS, ground * SS + p[i].y * scale * SS, p[i].z);
            }
            Vector3f n = new Vector3f(q.p()[1]).sub(q.p()[0]).cross(new Vector3f(q.p()[3]).sub(q.p()[0])).normalize();
            float light = pitch == 0 ? 0.8F + 0.1F * java.lang.Math.abs(n.z) + 0.1F * java.lang.Math.abs(n.y)
                    : java.lang.Math.min(1, 0.62F + 0.38F * java.lang.Math.abs(n.y) + 0.16F * java.lang.Math.abs(n.z));
            for (int[] t : new int[][] {{0, 1, 2}, {0, 2, 3}}) {
                Vector3f a = p[t[0]], b = p[t[1]], c = p[t[2]];
                float area = (b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y);
                if (!(java.lang.Math.abs(area) > 0.01F)) continue;
                int x0 = (int) java.lang.Math.max(0, java.lang.Math.min(a.x, java.lang.Math.min(b.x, c.x))), x1 = (int) java.lang.Math.min(W - 1, java.lang.Math.max(a.x, java.lang.Math.max(b.x, c.x)) + 1);
                int y0 = (int) java.lang.Math.max(0, java.lang.Math.min(a.y, java.lang.Math.min(b.y, c.y))), y1 = (int) java.lang.Math.min(H - 1, java.lang.Math.max(a.y, java.lang.Math.max(b.y, c.y)) + 1);
                for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                    float px = x + .5F, py = y + .5F;
                    float wb = ((px - a.x) * (c.y - a.y) - (c.x - a.x) * (py - a.y)) / area;
                    float wc = ((b.x - a.x) * (py - a.y) - (px - a.x) * (b.y - a.y)) / area, wa = 1 - wb - wc;
                    if (wa < 0 || wb < 0 || wc < 0) continue;
                    float z = wa * a.z + wb * b.z + wc * c.z;
                    if (z >= depth[y * W + x]) continue;
                    int argb = pixel(q, t, wa, wb, wc, skin, fur, strain, progress);
                    if (argb == 0) continue;
                    depth[y * W + x] = z;
                    int out = 0xFF000000;
                    for (int s = 0; s <= 16; s += 8) out |= (int) ((argb >> s & 255) * light) << s;
                    big[y * W + x] = out;
                }
            }
        }
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int r = 0, g = 0, b = 0, n = 0;
            for (int j = 0; j < SS; j++) for (int i = 0; i < SS; i++) {
                int c = big[(y * SS + j) * W + x * SS + i];
                if (c != 0) { n++; r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; }
            }
            if (n > 0) image.setRGB(x, y, n * 255 / (SS * SS) << 24 | r / n << 16 | g / n << 8 | b / n);
        }
        ImageIO.write(image, "png", new File(dir, name + ".png"));
    }

    static int texel(BufferedImage image, float u, float v) {
        return image.getRGB(java.lang.Math.clamp((int) (u * image.getWidth()), 0, image.getWidth() - 1), java.lang.Math.clamp((int) (v * image.getHeight()), 0, image.getHeight() - 1));
    }

    /** The same choice of skin, fur or hole as InfectionTextures, including the skin's outer layer. */
    static int pixel(MorphWorld.Quad q, int[] t, float wa, float wb, float wc, BufferedImage skin, BufferedImage fur, Strain strain, float progress) {
        int rgb = texel(fur, wa * q.u()[t[0]] + wb * q.u()[t[1]] + wc * q.u()[t[2]], wa * q.v()[t[0]] + wb * q.v()[t[1]] + wc * q.v()[t[2]]);
        boolean clear = (rgb >>> 24) < 25;
        if (q.bone() < 0) return clear ? 0 : rgb | 0xFF000000;
        Strain.Bone bone = Strain.Bone.values()[q.bone()];
        float su = wa * q.su()[t[0]] + wb * q.su()[t[1]] + wc * q.su()[t[2]], sv = wa * q.sv()[t[0]] + wb * q.sv()[t[1]] + wc * q.sv()[t[2]];
        float layerX = switch (bone) { case HEAD -> 0.5F; case LEFT_ARM -> 0.25F; case LEFT_LEG -> -0.25F; default -> 0; };
        float layerY = switch (bone) { case BODY, RIGHT_ARM, RIGHT_LEG -> 0.25F; default -> 0; };
        int outer = texel(skin, su + layerX, sv + layerY), human = (outer >>> 24 > 128 ? outer : texel(skin, su, sv)) & 0xFFFFFF;
        boolean hole = clear && ContinuousMorph.opens(strain, bone, progress, MASK, su, sv);
        int out = PixelMorph.colour(human, hole ? -1 : clear ? strain.color() & 0xFFFFFF : rgb & 0xFFFFFF, MASK, su, sv, Infection.bonePhase(strain, bone, progress));
        return out == -1 ? 0 : out | 0xFF000000;
    }
}
