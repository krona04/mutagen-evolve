import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import net.krona.mutagen.MutagenConfig;
import net.krona.mutagen.client.body.*;
import net.krona.mutagen.strain.*;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.*;
import org.objectweb.asm.*;

/**
 * Runs the production transformation (BodyMorph.deform and ContinuousMorphRenderer.draw) for a shipped strain
 * without a Minecraft client, and returns every quad it would draw.
 */
public class MorphWorld {
    public record Quad(Vector3f[] p, float[] u, float[] v, float[] su, float[] sv, int bone) {}
    public record Body(List<Quad> quads, Map<Strain.Bone, Vector3f[]> corners) {}

    /** Start {@code name} in a loader that gives ModelPart the accessor interface, as the mixin does in the game. */
    static boolean enter(String name, String[] args) throws Exception {
        if (MorphWorld.class.getClassLoader().getClass().getName().equals("MorphWorld$Loader")) return true;
        List<URL> urls = new ArrayList<>();
        for (String path : System.getProperty("java.class.path").split(java.io.File.pathSeparator)) urls.add(Path.of(path).toUri().toURL());
        var loader = new Loader(urls.toArray(URL[]::new));
        Thread.currentThread().setContextClassLoader(loader);
        try {
            loader.loadClass(name).getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Error error) throw error;
            throw (Exception) e.getCause();
        }
        return false;
    }

    static final class Loader extends URLClassLoader {
        Loader(URL[] urls) { super(urls, ClassLoader.getPlatformClassLoader()); }
        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (!name.equals("net.minecraft.client.model.geom.ModelPart")) return super.findClass(name);
            try (var in = getResourceAsStream(name.replace('.', '/') + ".class")) {
                ClassReader reader = new ClassReader(in.readAllBytes());
                ClassWriter writer = new ClassWriter(reader, 0);
                reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override public void visit(int v, int a, String n, String s, String sup, String[] i) {
                        super.visit(v, a, n, s, sup, new String[]{"net/krona/mutagen/mixin/client/ModelPartAccessor"});
                    }
                    @Override public void visitEnd() {
                        getter("mutagen$getCubes", "cubes", "Ljava/util/List;");
                        getter("mutagen$getChildren", "children", "Ljava/util/Map;");
                        super.visitEnd();
                    }
                    void getter(String method, String field, String type) {
                        MethodVisitor m = cv.visitMethod(Opcodes.ACC_PUBLIC, method, "()" + type, null, null);
                        m.visitCode(); m.visitVarInsn(Opcodes.ALOAD, 0);
                        m.visitFieldInsn(Opcodes.GETFIELD, "net/minecraft/client/model/geom/ModelPart", field, type);
                        m.visitInsn(Opcodes.ARETURN); m.visitMaxs(1, 1); m.visitEnd();
                    }
                }, 0);
                byte[] code = writer.toByteArray();
                return defineClass(name, code, 0, code.length);
            } catch (java.io.IOException e) { throw new ClassNotFoundException(name, e); }
        }
    }

    final Strain strain;
    final MorphPlan plan;
    final ModelPart root, creature;
    final PlayerModel<?> player;
    final Matrix4f correction;

    static Object get(Class<?> type, Object owner, String name) throws Exception {
        Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(owner);
    }
    static Method method(Class<?> type, String name) {
        Method m = Arrays.stream(type.getDeclaredMethods()).filter(x -> x.getName().equals(name)).findFirst().orElseThrow();
        m.setAccessible(true); return m;
    }

    MorphWorld(String id) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        JsonObject json = JsonParser.parseString(Files.readString(
                Path.of("common/src/main/resources/data/mutagen/mutagen/strains/" + id + ".json"))).getAsJsonObject();
        json.addProperty("id", "mutagen:" + id);
        json.remove("synthesis");
        strain = Strain.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var layers = LayerDefinitions.createRoots();
        @SuppressWarnings("unchecked") var roots = (Map<String, Optional<ModelPart>>) get(MorphPlan.class, null, "ROOTS");
        for (var e : layers.entrySet())
            roots.computeIfAbsent(e.getKey().getModel() + (e.getKey().getLayer().equals("main") ? "" : "#" + e.getKey().getLayer()),
                    k -> Optional.of(e.getValue().bakeRoot()));
        plan = MorphPlan.of(strain);
        creature = (ModelPart) get(MorphPlan.class, plan, "root");
        // Only the axolotl stands nothing like its baked rest pose.
        if (id.equals("axolotl")) {
            method(AxolotlModel.class, "setupLayStillOnGroundAnimation").invoke(new AxolotlModel<>(creature), 0F, 0F);
        }
        float scale = switch (id) { case "wither_skeleton" -> 1.2F; case "witch" -> 0.9375F; default -> 1; } / 0.9375F;
        correction = new Matrix4f().translate(0, 1.501F, 0).scale(scale).translate(0, -1.501F, 0);
        ((Matrix4f) get(MorphPlan.class, plan, "correction")).set(correction);
        // Overlay textures need a running client. An unreadable one is skipped, as it is in the game.
        @SuppressWarnings("unchecked") var sources = (Map<ResourceLocation, Optional<?>>) get(InfectionTextures.class, null, "SOURCES");
        strain.body().overlays().forEach(overlay -> sources.put(overlay.texture(), Optional.empty()));
        root = layers.get(ModelLayers.PLAYER).bakeRoot();
        player = new PlayerModel<>(root, false);
    }

    /** Everything drawn at this progress. Quads of the six bones carry the bone, grown details have -1. */
    Body at(float progress) throws Exception {
        root.getAllParts().forEach(part -> { part.resetPose(); part.xScale = part.yScale = part.zScale = 1; });
        var frame = (BodyMorph.Frame) get(BodyMorph.class, null, "FRAME");
        method(BodyMorph.Frame.class, "clear").invoke(frame, 1);
        MutagenConfig config = new MutagenConfig();
        method(BodyMorph.class, "goals").invoke(null, strain, plan, config);
        method(BodyMorph.class, "deform").invoke(null, player, strain, plan, config, progress, 0F);
        Class<?> meshType = Class.forName("net.krona.mutagen.client.body.ContinuousMorphRenderer$Mesh");
        int n = Strain.Bone.values().length;
        var cores = new MorphCuboid.Core[n]; var human = new ModelPart.Cube[n]; var surfaces = new MorphCuboid.Surface[n];
        for (Strain.Bone bone : Strain.Bone.values()) {
            cores[bone.ordinal()] = ContinuousMorph.core(strain, plan, bone);
            human[bone.ordinal()] = ((net.krona.mutagen.mixin.client.ModelPartAccessor) (Object) BodyMorph.bone(player, bone)).mutagen$getCubes().getFirst();
            surfaces[bone.ordinal()] = ContinuousMorph.surface(strain, bone, cores[bone.ordinal()]);
        }
        var make = meshType.getDeclaredConstructors()[0]; make.setAccessible(true);
        Object mesh = make.newInstance(plan, cores, surfaces, ResourceLocation.parse("test:atlas"), ResourceLocation.parse("test:fur"));
        List<Quad> quads = new ArrayList<>();
        method(ContinuousMorphRenderer.class, "draw").invoke(null, mesh, player, null, strain, progress, frame, new PoseStack(),
                (net.minecraft.client.renderer.MultiBufferSource) type -> new Capture(quads, type.toString().contains("test:atlas") ? surfaces : null, human), 0);
        var corners = new EnumMap<Strain.Bone, Vector3f[]>(Strain.Bone.class);
        for (Strain.Bone bone : Strain.Bone.values()) {
            Box box = frame.shape(bone);
            if (box == null) continue;
            Vector3f[] c = new Vector3f[8];
            for (int i = 0; i < 8; i++) c[i] = Poses.rotation(BodyMorph.bone(player, bone)).transform(new Vector3f(
                    (i & 1) == 0 ? box.minX() : box.maxX(), (i & 2) == 0 ? box.minY() : box.maxY(),
                    (i & 4) == 0 ? box.minZ() : box.maxZ())).add(new Vector3f(frame.pivot(bone)));
            corners.put(bone, c);
        }
        return new Body(quads, corners);
    }

    /** The creature as its own renderer draws it in full form. */
    List<Quad> creature() {
        List<Quad> quads = new ArrayList<>();
        PoseStack pose = new PoseStack(); pose.mulPose(correction);
        creature.render(pose, new Capture(quads, null, null), 0, 0);
        return quads;
    }

    static final class Capture implements VertexConsumer {
        final List<Quad> out; final MorphCuboid.Surface[] atlas; final ModelPart.Cube[] human;
        Vector3f[] p = new Vector3f[4]; float[] u = new float[4], v = new float[4], su = new float[4], sv = new float[4]; int k;
        Capture(List<Quad> out, MorphCuboid.Surface[] atlas, ModelPart.Cube[] human) { this.out = out; this.atlas = atlas; this.human = human; }
        public VertexConsumer addVertex(float x, float y, float z) { p[k] = new Vector3f(x, y, z).mul(16); return this; }
        public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        public VertexConsumer setUv(float u, float v) { this.u[k] = u; this.v[k] = v; return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) {
            if (++k < 4) return this;
            k = 0; int bone = -1;
            if (atlas != null) {
                bone = (int) java.lang.Math.floor((v[0] + v[2]) / 2 * 6);
                int face = (int) java.lang.Math.floor((u[0] + u[2]) / 2 * 6);
                for (int i = 0; i < 4; i++) { var c = atlas[bone].vertices().get(face * 4 + i); u[i] = c.u(); v[i] = c.v();
                    var s = MorphCuboid.match(human[bone], atlas[bone].box(), c); su[i] = s.u(); sv[i] = s.v(); }
            }
            out.add(new Quad(p, u, v, su, sv, bone));
            p = new Vector3f[4]; u = new float[4]; v = new float[4]; su = new float[4]; sv = new float[4];
            return this;
        }
    }
}
