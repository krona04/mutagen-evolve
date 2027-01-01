package net.krona.mutagen.client.body;

import com.mojang.blaze3d.vertex.PoseStack;
import net.krona.mutagen.client.FullFormRenderer;
import net.krona.mutagen.mixin.client.ModelPartAccessor;
import net.krona.mutagen.strain.Infection;
import net.krona.mutagen.strain.Strain;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.*;
import java.util.List;

/** One opaque, continuously deforming core surface. Skin/fur replace individual texels through a persistent infection mask. */
public final class ContinuousMorphRenderer {
    private ContinuousMorphRenderer() {}

    /** Inputs shared by every bone of one draw: the infection atlas, the creature texture and the cores. */
    private record Mesh(MorphPlan plan, MorphCuboid.Core[] cores, MorphCuboid.Surface[] destination,
                        net.minecraft.resources.ResourceLocation atlas, net.minecraft.resources.ResourceLocation fur) {}

    @org.jetbrains.annotations.Nullable
    private static Mesh mesh(PlayerModel<?> model, AbstractClientPlayer player, Strain strain, float progress) {
        MorphPlan plan = MorphPlan.of(strain);
        int count = Strain.Bone.values().length;
        ModelPart.Cube[] source = new ModelPart.Cube[count];
        MorphCuboid.Surface[] destination = new MorphCuboid.Surface[count];
        MorphCuboid.Core[] cores = new MorphCuboid.Core[count];
        for (Strain.Bone bone : Strain.Bone.values()) {
            int i=bone.ordinal();
            cores[i]=ContinuousMorph.core(strain,plan,bone);
            source[i]=sourceCube(model,bone);
            destination[i]=ContinuousMorph.surface(strain,bone,cores[i]);
        }
        var atlas=InfectionTextures.continuousMorph(player,strain,progress,source,destination);
        var fur=FullFormRenderer.textureOf(strain.entityType(),player.level());
        if (atlas == null || fur == null) return null;
        return new Mesh(plan, cores, destination, atlas, fur);
    }

    /**
     * The player's own box for a bone. A resource pack may replace the player model and leave a bone without
     * boxes of its own; then the plain player model gives the starting shape.
     */
    private static ModelPart plainPlayer;

    private static ModelPart.Cube sourceCube(PlayerModel<?> model, Strain.Bone bone) {
        var cubes=((ModelPartAccessor)(Object)BodyMorph.bone(model,bone)).mutagen$getCubes();
        if(!cubes.isEmpty()) return cubes.getFirst();
        if(plainPlayer==null) plainPlayer=MorphPlan.plainLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER);
        var plain=plainPlayer.getChild(bone.name().toLowerCase(java.util.Locale.ROOT));
        return ((ModelPartAccessor)(Object)plain).mutagen$getCubes().getFirst();
    }

    public static void render(PlayerModel<?> model, AbstractClientPlayer player, Strain strain, float progress,
                              BodyMorph.Frame frame, PoseStack pose, MultiBufferSource buffers, int light) {
        Mesh mesh = mesh(model, player, strain, progress);
        if (mesh != null) draw(mesh, model, player, strain, progress, frame, pose, buffers, light);
    }

    /** Only the overlay textures need the player; the geometry checks draw bodies without overlays. */
    private static void draw(Mesh mesh, PlayerModel<?> model, AbstractClientPlayer player, Strain strain, float progress,
                             BodyMorph.Frame frame, PoseStack pose, MultiBufferSource buffers, int light) {
        MorphPlan plan = mesh.plan();
        MorphCuboid.Core[] cores = mesh.cores();
        var fur = mesh.fur();
        for (Strain.Bone bone : Strain.Bone.values()) {
            drawBone(model, player, strain, progress, frame, bone, mesh, pose, buffers, light);
        }
        List<MorphPlan.Target> grown=plan.grown();
        for(int i=0;i<grown.size();i++) {
            var part=grown.get(i);
            if(part==ContinuousMorph.target(strain,plan,Strain.Bone.BODY)) continue;
            var own=frame.grown(i);
            float t=MorphSequence.growth(strain,part,progress);
            if(own==null||t<=0.001F) continue;
            Strain.Bone parent=part.part().bone();
            Matrix4f parentGoal=frame.goal(parent);
            var current=BodyMorph.bone(model,parent);
            float[] pivot=frame.pivot(parent);
            if(detached(part.box())) {
                Box volume=parent==Strain.Bone.BODY?carrierShape(strain,model,frame,cores[parent.ordinal()],progress):frame.shape(parent);
                // The whole volume reaches further back than the torso until the body has fused.
                if(strain.profile().equals("guardian") && part.box().minZ()>0) volume=new Box(volume.minX(),volume.minY(),
                        volume.minZ(),volume.maxX(),volume.maxY(),frame.shape(parent).maxZ());
                drawDetached(part,volume,
                        cores[parent.ordinal()],parentGoal,own,pivot,Poses.rotation(current),t,pose,
                        buffers.getBuffer(RenderType.entityCutoutNoCull(fur)),light);
                continue;
            }
            Matrix4f transform=ContinuousMorph.profile(strain).equals("blaze")?orbit(own,t):attachment(cores[parent.ordinal()].box().rotated(CompactMorph.alignment(ContinuousMorph.profile(strain),parent,cores[parent.ordinal()].box()).conjugate()),
                    CompactMorph.alignment(ContinuousMorph.profile(strain),parent,cores[parent.ordinal()].box()), parent==Strain.Bone.BODY?carrierShape(strain,model,frame,cores[parent.ordinal()],progress):frame.shape(parent),
                    new Vector3f(pivot[0],pivot[1],pivot[2]),Poses.rotation(current),parentGoal,own,t);
            pose.pushPose();
            pose.mulPose(transform);
            // The transform already includes the part's root pose. Draw only its cubes and descendants.
            drawLocal(part.model(),pose,buffers.getBuffer(RenderType.entityCutoutNoCull(fur)),light);
            pose.popPose();
        }
        shell(model,player,strain,progress,frame,mesh,pose,buffers,light);
    }

    /**
     * Extra layers of a body that all six bones merged into, such as the slime's jelly. They cover the whole
     * volume, so draw them once around the torso, after everything inside them.
     */
    private static void shell(PlayerModel<?> model, AbstractClientPlayer player, Strain strain, float progress,
                              BodyMorph.Frame frame, Mesh mesh, PoseStack pose, MultiBufferSource buffers, int light) {
        Strain.Bone bone=Strain.Bone.BODY;
        if(ContinuousMorph.builtIn(strain) || !ContinuousMorph.merged(strain,bone) || frame.shape(bone)==null) return;
        float growth=MorphSequence.window(Infection.overall(progress),0.15F,0.90F);
        int alpha=java.lang.Math.round(255*growth);
        if(alpha<4) return;
        MorphPlan.Target target=ContinuousMorph.target(strain,mesh.plan(),bone);
        MorphCuboid.Core core=mesh.cores()[bone.ordinal()];
        Box.Fit fit=core.box().fit(carrierShape(strain,model,frame,core,progress));
        float[] pivot=frame.pivot(bone);
        for(int i=0;i<strain.body().overlays().size() && i<target.overlays().size();i++) {
            ModelPart part=target.overlays().get(i).orElse(null);
            if(part==null) continue;
            var overlay=strain.body().overlays().get(i);
            var type=overlay.emissive()?RenderType.eyes(overlay.texture()):RenderType.entityTranslucent(overlay.texture());
            pose.pushPose();
            pose.translate(pivot[0]/16F,pivot[1]/16F,pivot[2]/16F);
            pose.mulPose(Poses.rotation(BodyMorph.bone(model,bone)));
            pose.translate(fit.offset().x/16F,fit.offset().y/16F,fit.offset().z/16F);
            pose.scale(fit.scale().x,fit.scale().y,fit.scale().z);
            pose.mulPose(core.relative().invert());
            for(var cube:((ModelPartAccessor)(Object)part).mutagen$getCubes())
                cube.compile(pose.last(),buffers.getBuffer(type),light,OverlayTexture.NO_OVERLAY,alpha<<24|0xFFFFFF);
            pose.popPose();
        }
    }

    /**
     * Draw one bone of the mesh, for the first-person arm. It uses the same atlas, so the arm in the hand
     * shows the same shape and the same infected pixels as the arm seen from outside.
     */
    public static void renderBone(PlayerModel<?> model, AbstractClientPlayer player, Strain strain, float progress,
                                  BodyMorph.Frame frame, Strain.Bone bone, PoseStack pose,
                                  MultiBufferSource buffers, int light) {
        Mesh mesh = mesh(model, player, strain, progress);
        if (mesh != null) drawBone(model, player, strain, progress, frame, bone, mesh, pose, buffers, light);
    }

    private static void drawBone(PlayerModel<?> model, AbstractClientPlayer player, Strain strain, float progress,
                                 BodyMorph.Frame frame, Strain.Bone bone, Mesh mesh, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        MorphPlan plan = mesh.plan();
        MorphCuboid.Core[] cores = mesh.cores();
        MorphCuboid.Surface[] destination = mesh.destination();
        var fur = mesh.fur();
        var coreType = RenderType.entityCutoutNoCull(mesh.atlas());
            int i=bone.ordinal();
            Box shape=frame.shape(bone);
            if(shape == null) return;
            var corners=destination[i].vertices();
            Box target=destination[i].box();
            float[] pivot=frame.pivot(bone);
            pose.pushPose();
            pose.translate(pivot[0]/16F,pivot[1]/16F,pivot[2]/16F);
            pose.mulPose(Poses.rotation(BodyMorph.bone(model,bone)));
            emit(() -> buffers.getBuffer(coreType),pose,target,shape,corners,i,light,-1);
            for(int layer=0;!ContinuousMorph.merged(strain,bone) && layer<strain.body().overlays().size();layer++) {
                var targetPart=ContinuousMorph.target(strain,plan,bone);
                if(layer>=targetPart.overlays().size() || targetPart.overlays().get(layer).isEmpty()) continue;
                var overlay=strain.body().overlays().get(layer);
                var overlayCore=MorphCuboid.core(targetPart.overlays().get(layer).get());
                var texture=InfectionTextures.part(player,strain,targetPart.index(),
                        Infection.bonePhase(strain,bone,progress),overlay.texture(),layer+1);
                if(texture==null) continue;
                var type=overlay.emissive()?RenderType.eyes(texture):RenderType.entityTranslucent(texture);
                var layerCorners=MorphCuboid.rotate(MorphCuboid.surface(overlayCore.cube(),overlayCore.box()),
                        CompactMorph.alignment(ContinuousMorph.profile(strain),bone,cores[i].box()).conjugate()).vertices();
                Box layerBox=MorphCuboid.bounds(layerCorners);
                emit(() -> buffers.getBuffer(type),pose,layerBox,around(target,shape,layerBox),layerCorners,-1,light,-1);
            }
            float features=MorphSequence.window(Infection.overall(progress),0.12F,0.88F);
            // The goat's hindquarters are wider than a human waist. Let the torso tip over before they show.
            if(strain.profile().equals("goat") && bone==Strain.Bone.BODY) features=MorphSequence.window(Infection.overall(progress),0.46F,0.95F);
            if(ContinuousMorph.merged(strain,bone)) features=MorphSequence.window(
                    net.krona.mutagen.strain.TransformationProgress.dimensions(ContinuousMorph.profile(strain),progress),0.45F,1);
            if(ContinuousMorph.builtIn(strain) && !ContinuousMorph.merged(strain,bone) || ContinuousMorph.carrier(strain,bone)) {
                Box envelope=bone==Strain.Bone.BODY?carrierShape(strain,model,frame,cores[i],progress):shape;
                Quaternionf alignment=CompactMorph.alignment(ContinuousMorph.profile(strain),bone,cores[i].box());
                Box.Fit fit=cores[i].box().rotated(new Quaternionf(alignment).conjugate()).fit(envelope);
                pose.pushPose();
                pose.translate(fit.offset().x/16F,fit.offset().y/16F,fit.offset().z/16F);
                pose.scale(fit.scale().x,fit.scale().y,fit.scale().z);
                var planned=ContinuousMorph.target(strain,plan,bone);
                extras(planned.model(),new Matrix4f(),cores[i],cores,features,pose,buffers,fur,light,planned.hide(),alignment);
                pose.popPose();
            }
            pose.popPose();
    }

    /**
     * Put a clothing layer around a limb that is still changing. The gap between cloth and limb keeps its size
     * in pixels and never exceeds it, so a stray's sleeve does not balloon around a human arm.
     */
    private static Box around(Box target, Box shape, Box layer) {
        Vector3f from=target.size(), to=shape.size();
        float x=java.lang.Math.min(1,to.x/from.x)*java.lang.Math.min(1,from.x/to.x);
        float y=java.lang.Math.min(1,to.y/from.y)*java.lang.Math.min(1,from.y/to.y);
        float z=java.lang.Math.min(1,to.z/from.z)*java.lang.Math.min(1,from.z/to.z);
        return new Box(shape.minX()+(layer.minX()-target.minX())*x,shape.minY()+(layer.minY()-target.minY())*y,
                shape.minZ()+(layer.minZ()-target.minZ())*z,shape.maxX()+(layer.maxX()-target.maxX())*x,
                shape.maxY()+(layer.maxY()-target.maxY())*y,shape.maxZ()+(layer.maxZ()-target.maxZ())*z);
    }

    private static Box carrierShape(Strain strain, PlayerModel<?> model, BodyMorph.Frame frame,
                                    MorphCuboid.Core core, float progress) {
        if(!ContinuousMorph.builtIn(strain)) {
            // On a merged torso, map the extra details across the full target volume.
            if(ContinuousMorph.sharers(strain,Strain.Bone.BODY).size()<=1) return frame.shape(Strain.Bone.BODY);
            Matrix4f goal=new Matrix4f(frame.goal(Strain.Bone.BODY)).mul(core.relative());
            float t=ContinuousMorph.customPhase(strain,Strain.Bone.BODY,progress);
            return Box.of(model.body).lerp(core.box().times(Poses.scale(goal)),t);
        }
        if(strain.body().absorb().size()<=1) return frame.shape(Strain.Bone.BODY);
        Matrix4f goal=new Matrix4f(frame.goal(Strain.Bone.BODY)).mul(core.relative());
        if(CompactMorph.supports(strain)) return CompactMorph.envelope(Box.of(model.body),core.box(),Poses.scale(goal),ContinuousMorph.profile(strain),progress);
        float t=net.krona.mutagen.strain.TransformationProgress.dimensions(ContinuousMorph.profile(strain),progress);
        return Box.of(model.body).lerp(core.box().times(Poses.scale(goal)),t);
    }

    /** Parts such as slime eyes keep their pivot at the model origin, far from their own cubes. */
    private static boolean detached(Box box) {
        return box.minX()>8 || box.maxX()<-8 || box.minY()>8 || box.maxY()<-8 || box.minZ()>8 || box.maxZ()<-8;
    }

    /** Place such a part by its cubes inside the parent's current volume, and grow it around its own centre. */
    private static void drawDetached(MorphPlan.Target part, Box shape, MorphCuboid.Core core, Matrix4f parentGoal,
                                     Matrix4f own, float[] pivot, Quaternionf rotation, float growth, PoseStack pose,
                                     com.mojang.blaze3d.vertex.VertexConsumer vertices, int light) {
        Box.Fit fit=core.box().fit(shape);
        Vector3f center=part.box().center().div(16);
        Matrix4f place=new Matrix4f(parentGoal).mul(core.relative());
        float scale=Poses.scale(place);
        Matrix4f relative=place.invert().mul(own);
        // A guardian's tail starts outside the body: it must come out of the surface, not appear behind it.
        Vector3f at=JointMorph.grownAt(core.box().times(scale),shape,
                relative.transformPosition(new Vector3f(center)).mul(16*scale),
                new Vector3f(fit.scale()).div(scale).mul(growth)).div(16);
        pose.pushPose();
        pose.translate(pivot[0]/16F,pivot[1]/16F,pivot[2]/16F);
        pose.mulPose(rotation);
        pose.translate(at.x,at.y,at.z);
        pose.scale(fit.scale().x,fit.scale().y,fit.scale().z);
        pose.mulPose(relative.setTranslation(0,0,0));
        pose.scale(growth,growth,growth);
        pose.translate(-center.x,-center.y,-center.z);
        drawLocal(part.model(),pose,vertices,light);
        pose.popPose();
    }

    public static Matrix4f attachment(Box parentBox, Box shape, Vector3f pivot, Quaternionf rotation,
                                      Matrix4f parentGoal, Matrix4f own, float growth) {
        return attachment(parentBox,new Quaternionf(),shape,pivot,rotation,parentGoal,own,growth);
    }

    /** {@code parentBox} is in bone coordinates, as given by {@link MorphPlan.Target#aligned}. */
    public static Matrix4f attachment(Box parentBox, Quaternionf align, Box shape, Vector3f pivot, Quaternionf rotation,
                                      Matrix4f parentGoal, Matrix4f own, float growth) {
        float scale=Poses.scale(parentGoal);
        Quaternionf unaligned=new Quaternionf(align).conjugate();
        Vector3f relative=unaligned.transform(Poses.pivot(parentGoal.invert(new Matrix4f()).mul(own)).mul(scale));
        Vector3f place=rotation.transform(JointMorph.grownAt(parentBox.times(scale),shape,relative,growth)).add(pivot);
        // Position follows the pelvis, without transmitting its nonuniform scale into the tail's orientation.
        return new Matrix4f().translation(place.div(16))
                .rotate(new Quaternionf(rotation).mul(unaligned).mul(Poses.rotation(parentGoal).conjugate()).mul(Poses.rotation(own)))
                .scale(Poses.scale(own)*growth);
    }

    /** Blaze rods circle the whole body rather than hang on it. They leave the chest and widen to their orbit. */
    private static Matrix4f orbit(Matrix4f own, float growth) {
        Vector3f place=own.getTranslation(new Vector3f());
        float radius=0.35F+0.65F*growth;
        return new Matrix4f().translation(place.x*radius,place.y,place.z*radius)
                .rotate(Poses.rotation(own)).scale(Poses.scale(own)*growth);
    }

    public static void emit(java.util.function.Supplier<com.mojang.blaze3d.vertex.VertexConsumer> buffer, PoseStack pose,
                             Box target, Box shape, List<MorphCuboid.Vertex> corners, int atlasRow, int light, int colour) {
        // getBuffer for another RenderType may end the previous builder. Acquire only for this draw.
        var vertices=buffer.get();
        for(int v=0;v<corners.size();v++) {
            var corner=corners.get(v);
            var position=MorphCuboid.position(target,shape,corner).div(16);
            int face=v/4, k=v%4;
            float u=atlasRow<0?corner.u():(face+(k==1||k==2?1:0))/6F;
            float texV=atlasRow<0?corner.v():(atlasRow+(k>=2?1:0))/6F;
            vertices.addVertex(pose.last(),position).setColor(colour).setUv(u,texV)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(pose.last(),corner.nx(),corner.ny(),corner.nz());
        }
    }

    private static void extras(ModelPart part, Matrix4f path, MorphCuboid.Core core, MorphCuboid.Core[] cores, float growth,
                               PoseStack pose, MultiBufferSource buffers, net.minecraft.resources.ResourceLocation fur, int light, List<ModelPart> hidden, Quaternionf alignment) {
        if(growth<=0.001F || hidden.contains(part)) return;
        var access=(ModelPartAccessor)(Object)part;
        Matrix4f relative=new Matrix4f().rotate(new Quaternionf(alignment).conjugate()).mul(core.relative().invert()).mul(path);
        for(var cube:access.mutagen$getCubes()) {
            if(java.util.Arrays.stream(cores).anyMatch(other -> other.cube()==cube)) continue;
            Vector3f center=MorphCuboid.bounds(cube).center().div(16);
            relative.transformPosition(center);
            Box box=core.box().rotated(new Quaternionf(alignment).conjugate());
            center.mul(16);
            center.set(java.lang.Math.clamp(center.x,box.minX(),box.maxX()),java.lang.Math.clamp(center.y,box.minY(),box.maxY()),
                    java.lang.Math.clamp(center.z,box.minZ(),box.maxZ())).div(16);
            relative.invert(new Matrix4f()).transformPosition(center);
            pose.pushPose();
            pose.mulPose(relative);
            pose.translate(center.x,center.y,center.z);
            pose.scale(growth,growth,growth);
            pose.translate(-center.x,-center.y,-center.z);
            cube.compile(pose.last(),buffers.getBuffer(RenderType.entityCutoutNoCull(fur)),light,OverlayTexture.NO_OVERLAY,-1);
            pose.popPose();
        }
        for(var child:access.mutagen$getChildren().values()) extras(child,Poses.apply(new Matrix4f(path),child),core,cores,growth,pose,buffers,fur,light,hidden,alignment);
    }

    private static void drawLocal(ModelPart root, PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vertices, int light) {
        var access=(ModelPartAccessor)(Object)root;
        for(var cube:access.mutagen$getCubes()) cube.compile(pose.last(),vertices,light,OverlayTexture.NO_OVERLAY,-1);
        for(var child:access.mutagen$getChildren().values()) child.render(pose,vertices,light,OverlayTexture.NO_OVERLAY,-1);
    }
}
