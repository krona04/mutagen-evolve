import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.entity.*;
import org.joml.*;

/** Contact sheet of a strain's transformation: three views in rows, progress in columns, the real creature last. */
public class MorphSheet {
    static final int W = 190, H = 230; static final float S = 5;
    public static void main(String[] args) throws Exception {
        if (!MorphWorld.enter("MorphSheet", args)) return;
        float[] steps = {21, 35, 45, 55, 65, 75, 85, 93, 99.9F};
        for (int a = 1; a < args.length; a++) {
            String id = args[a];
            MorphWorld world = new MorphWorld(id);
            BufferedImage fur = ImageIO.read(MorphSheet.class.getClassLoader().getResourceAsStream("assets/minecraft/textures/entity/" + switch (id) {
                case "wither_skeleton" -> "skeleton/wither_skeleton.png"; case "zombified_piglin" -> "piglin/zombified_piglin.png";
                case "axolotl" -> "axolotl/axolotl_lucy.png"; case "shulker" -> "shulker/shulker.png"; case "fox" -> "fox/fox.png";
                case "goat" -> "goat/goat.png"; case "skeleton" -> "skeleton/skeleton.png"; case "cat" -> "cat/black.png"; case "creeper" -> "creeper/creeper.png"; case "spider" -> "spider/spider.png"; case "zombie" -> "zombie/zombie.png"; case "wolf" -> "wolf/wolf.png"; default -> id + ".png"; }));
            BufferedImage out = new BufferedImage(W * (steps.length + 1), H * 3, BufferedImage.TYPE_INT_RGB);
            skin = ImageIO.read(MorphSheet.class.getClassLoader().getResourceAsStream("assets/minecraft/textures/entity/player/wide/steve.png"));
            strain = world.strain;
            for (int c = 0; c <= steps.length; c++) {
                progress = c < steps.length ? steps[c] : 100;
                var quads = c < steps.length ? world.at(steps[c]).quads() : world.creature();
                float[][] views = {{0.6F, 0.35F}, {1.5708F, 0}, {0, 0}};
                for (int r = 0; r < 3; r++) draw(out, c * W, r * H, quads, fur, views[r][0], views[r][1]);
            }
            ImageIO.write(out, "png", new File(args[0], id + ".png"));
            System.out.println("sheet " + id);
        }
    }
    static BufferedImage skin; static net.krona.mutagen.strain.Strain strain; static float progress;
    static final net.krona.mutagen.client.body.InfectionMask MASK = new net.krona.mutagen.client.body.InfectionMask(42);
    static void draw(BufferedImage out, int ox, int oy, List<MorphWorld.Quad> quads, BufferedImage fur, float yaw, float pitch) {
        float[] depth = new float[W * H]; Arrays.fill(depth, Float.MAX_VALUE);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) out.setRGB(ox + x, oy + y, y > H - 30 ? 0x404840 : 0x9098A8);
        Matrix4f m = new Matrix4f().rotateX(pitch).rotateY(yaw);
        for (var q : quads) {
            Vector3f[] p = new Vector3f[4];
            for (int i = 0; i < 4; i++) { p[i] = m.transformPosition(new Vector3f(q.p()[i]).sub(0, 24, 0)); p[i].set(W / 2F + p[i].x * S, H - 30 + p[i].y * S, p[i].z); }
            Vector3f n = new Vector3f(q.p()[1]).sub(q.p()[0]).cross(new Vector3f(q.p()[3]).sub(q.p()[0])).normalize();
            float light = 0.62F + 0.38F * java.lang.Math.abs(n.y) - 0.15F * java.lang.Math.abs(n.x);
            tri(out, ox, oy, depth, p, q, 0, 1, 2, fur, light); tri(out, ox, oy, depth, p, q, 0, 2, 3, fur, light);
        }
    }
    static void tri(BufferedImage out, int ox, int oy, float[] depth, Vector3f[] p, MorphWorld.Quad q, int a, int b, int c, BufferedImage fur, float light) {
        float area = (p[b].x - p[a].x) * (p[c].y - p[a].y) - (p[c].x - p[a].x) * (p[b].y - p[a].y);
        if (!(java.lang.Math.abs(area) > 0.001F)) return;
        int x0 = (int) java.lang.Math.max(0, java.lang.Math.min(p[a].x, java.lang.Math.min(p[b].x, p[c].x))), x1 = (int) java.lang.Math.min(W - 1, java.lang.Math.max(p[a].x, java.lang.Math.max(p[b].x, p[c].x)) + 1);
        int y0 = (int) java.lang.Math.max(0, java.lang.Math.min(p[a].y, java.lang.Math.min(p[b].y, p[c].y))), y1 = (int) java.lang.Math.min(H - 1, java.lang.Math.max(p[a].y, java.lang.Math.max(p[b].y, p[c].y)) + 1);
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            float px = x + .5F, py = y + .5F;
            float wb = ((px - p[a].x) * (p[c].y - p[a].y) - (p[c].x - p[a].x) * (py - p[a].y)) / area;
            float wc = ((p[b].x - p[a].x) * (py - p[a].y) - (px - p[a].x) * (p[b].y - p[a].y)) / area, wa = 1 - wb - wc;
            if (wa < 0 || wb < 0 || wc < 0) continue;
            float z = wa * p[a].z + wb * p[b].z + wc * p[c].z;
            if (z >= depth[y * W + x]) continue;
            float u = wa * q.u()[a] + wb * q.u()[b] + wc * q.u()[c], v = wa * q.v()[a] + wb * q.v()[b] + wc * q.v()[c];
            int rgb = fur.getRGB(java.lang.Math.clamp((int) (u * fur.getWidth()), 0, fur.getWidth() - 1), java.lang.Math.clamp((int) (v * fur.getHeight()), 0, fur.getHeight() - 1));
            boolean clear = (rgb >>> 24) < 25;
            if (q.bone() < 0) { if (clear) continue; } else {
                var bone = net.krona.mutagen.strain.Strain.Bone.values()[q.bone()];
                float su = wa * q.su()[a] + wb * q.su()[b] + wc * q.su()[c], sv = wa * q.sv()[a] + wb * q.sv()[b] + wc * q.sv()[c];
                int human = skin.getRGB(java.lang.Math.clamp((int) (su * 64), 0, 63), java.lang.Math.clamp((int) (sv * 64), 0, 63)) & 0xFFFFFF;
                boolean hole = clear && net.krona.mutagen.client.body.ContinuousMorph.opens(strain, bone, progress, MASK, su, sv);
                rgb = net.krona.mutagen.client.body.PixelMorph.colour(human, hole ? -1 : clear ? strain.color() & 0xFFFFFF : rgb & 0xFFFFFF, MASK, su, sv,
                        net.krona.mutagen.strain.Infection.bonePhase(strain, bone, progress));
                if (rgb == -1) continue;
            }
            depth[y * W + x] = z;
            int res = 0;
            for (int s = 0; s <= 16; s += 8) res |= (int) ((rgb >> s & 255) * light) << s;
            out.setRGB(ox + x, oy + y, res);
        }
    }
}
