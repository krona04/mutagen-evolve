package net.krona.mutagen.client.body;

import net.krona.mutagen.strain.Infection;
import net.krona.mutagen.strain.Strain;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Continuously reshape the player's six bones into creature parts and change skin pixel by pixel. Supports
 * built-in and datapack strains.
 * <p>
 * Built-in strains supply custom timing, poses, and body partitions ({@link #builtIn}). Datapack strains
 * transform bones in {@code spread} order, merge unmatched bones into the torso, and split shared parts
 * without overlap. Models without a torso and the spider use the older overlay renderer.
 */
public final class ContinuousMorph {
    private static final Map<Strain, Boolean> GENERIC = new WeakHashMap<>();

    /** How far a shulker's lid stands out over its base, in model pixels. */
    private static final float LID = 0.12F;

    private ContinuousMorph() {}

    public static boolean supports(Strain strain) {
        if (builtIn(strain)) return true;
        if (SpiderMorph.supports(strain)) return false;
        return GENERIC.computeIfAbsent(strain, ContinuousMorph::usable);
    }

    /** Built-in strains with custom transformation sequences. */
    public static boolean builtIn(Strain strain) {
        if (!strain.id().getNamespace().equals("mutagen")) return false;
        return switch(strain.profile()) {
            case "wolf", "cat", "zombie", "drowned", "skeleton", "piglin", "enderman", "creeper",
                    "bee", "guardian", "phantom", "blaze", "fox", "goat", "axolotl" -> true;
            default -> false;
        };
    }

    /** Profile name for the timing tables, either built-in or {@code "custom"}. */
    public static String profile(Strain strain) {
        return builtIn(strain) ? strain.profile() : "custom";
    }

    /** The shared morph needs a torso and at least one cube in each target part. */
    private static boolean usable(Strain strain) {
        try {
            MorphPlan plan = MorphPlan.of(strain);
            if (plan.target(Strain.Bone.BODY) == null) return false;
            for (Strain.Bone bone : Strain.Bone.values()) {
                MorphPlan.Target target = target(strain, plan, bone);
                if (target == null) return false;
                core(strain, plan, bone);
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static WolfMorph.Pose reshape(Strain strain, Strain.Bone bone, ModelPart part,
                                          MorphCuboid.Core core, Matrix4f rootGoal, float progress) {
        if(!merged(strain,bone)) {
            if(builtIn(strain)) return reshape(strain.profile(),bone,part,core,rootGoal,progress);
            return reshapeBox(part,core,rootGoal,whole(strain,core),customPhase(strain,bone,progress),progress);
        }
        float t=builtIn(strain)
                ? net.krona.mutagen.strain.TransformationProgress.dimensions(strain.profile(),progress)
                : customPhase(strain,bone,progress);
        Box destination=surface(strain,bone,core).box();
        // The lid's sides lie in the same planes as the base's. Keep it a little wider, or they flicker.
        if(strain.profile().equals("shulker") && bone!=Strain.Bone.RIGHT_LEG && bone!=Strain.Bone.LEFT_LEG)
            destination=new Box(destination.minX()-LID,destination.minY(),destination.minZ()-LID,
                    destination.maxX()+LID,destination.maxY(),destination.maxZ()+LID);
        return reshapeBox(part,core,rootGoal,destination,t,progress);
    }

    /**
     * Datapack morph timing. Each bone in {@code spread} order starts later, and all finish together in
     * full form.
     */
    public static float customPhase(Strain strain, Strain.Bone bone, float progress) {
        // A slime sinks into its cube as one mass, and a shulker into its shell. Staggered bones would tear
        // them into slices. A witch keeps the human skeleton, so her crossing arms have to meet.
        if (strain.profile().equals("slime") || strain.profile().equals("shulker") || strain.profile().equals("witch")) return MorphSequence.window(Infection.overall(progress), 0.10F, 1);
        return MorphSequence.window(Infection.overall(progress), 0.04F + 0.06F * strain.spreadIndex(bone), 1);
    }

    public static WolfMorph.Pose reshape(String strain, Strain.Bone bone, ModelPart part,
                                          MorphCuboid.Core core, Matrix4f rootGoal, float progress) {
        if (strain.equals("enderman")) return stretch(part,core,rootGoal,progress);
        float t=JointMorph.supports(strain)?JointMorph.phase(strain,progress):MorphSequence.bone(strain,bone,Infection.overall(progress));
        return reshapeBox(part,core,rootGoal,core.box(),t,progress);
    }

    public static WolfMorph.Pose reshapeBox(ModelPart part, MorphCuboid.Core core, Matrix4f rootGoal,
                                              Box destination, float t, float progress) {
        Matrix4f goal=new Matrix4f(rootGoal).mul(core.relative());
        Vector3f pivot=new Vector3f(part.x,part.y,part.z).lerp(Poses.pivot(goal),t);
        Poses.setRotation(part,Poses.rotation(part).slerp(Poses.rotation(goal),t));
        Box original=Box.of(part);
        Box shape=original.lerp(destination.times(Poses.scale(goal)),t);
        Box.Fit fit=original.fit(shape);
        part.xScale=fit.scale().x; part.yScale=fit.scale().y; part.zScale=fit.scale().z;
        Vector3f position=BodyMorph.rotate(part,fit.offset()).add(pivot);
        part.setPos(position.x,position.y,position.z);
        return new WolfMorph.Pose(pivot,shape,MorphSequence.window(Infection.overall(progress),0.10F,1));
    }

    /**
     * The enderman grows tall first and thin second. Every bone shares one length phase, so the growing legs
     * lift the hips, shoulders and head together and no joint opens or sinks into the torso.
     */
    private static WolfMorph.Pose stretch(ModelPart part, MorphCuboid.Core core, Matrix4f rootGoal, float progress) {
        float p=Infection.overall(progress);
        float tall=net.krona.mutagen.strain.TransformationProgress.dimensions("enderman",progress);
        float thin=MorphSequence.window(p,0.38F,1);
        Matrix4f goal=new Matrix4f(rootGoal).mul(core.relative());
        Vector3f end=Poses.pivot(goal);
        Vector3f pivot=new Vector3f(part.x+(end.x-part.x)*thin,part.y+(end.y-part.y)*tall,part.z+(end.z-part.z)*thin);
        Poses.setRotation(part,Poses.rotation(part).slerp(Poses.rotation(goal),tall));
        Box original=Box.of(part), last=core.box().times(Poses.scale(goal));
        Box narrow=original.lerp(last,thin), high=original.lerp(last,tall);
        Box shape=new Box(narrow.minX(),high.minY(),narrow.minZ(),narrow.maxX(),high.maxY(),narrow.maxZ());
        Box.Fit fit=original.fit(shape);
        part.xScale=fit.scale().x; part.yScale=fit.scale().y; part.zScale=fit.scale().z;
        Vector3f position=BodyMorph.rotate(part,fit.offset()).add(pivot);
        part.setPos(position.x,position.y,position.z);
        return new WolfMorph.Pose(pivot,shape,MorphSequence.window(p,0.10F,1));
    }

    public static MorphPlan.Target target(Strain strain, MorphPlan plan, Strain.Bone bone) {
        MorphPlan.Target target=plan.target(bone);
        if(target!=null) return target;
        if(bone!=Strain.Bone.BODY && strain.body().absorb().contains(bone)) return plan.target(Strain.Bone.BODY);
        // Merge unmatched bones into the torso.
        if(bone!=Strain.Bone.BODY && !builtIn(strain)) return plan.target(Strain.Bone.BODY);
        if(bone==Strain.Bone.BODY && strain.profile().equals("blaze"))
            return plan.grown().stream().filter(t -> t.part().part().equals("part0")).findFirst().orElse(null);
        return null;
    }

    /** The box of the creature part that a bone turns into. */
    public static MorphCuboid.Core core(Strain strain, MorphPlan plan, Strain.Bone bone) {
        MorphPlan.Target target=target(strain,plan,bone);
        if(!builtIn(strain) && target.part().bone()==bone && (bone==Strain.Bone.RIGHT_ARM || bone==Strain.Bone.LEFT_ARM)) {
            MorphCuboid.Core half=MorphCuboid.half(target.model(),bone==Strain.Bone.RIGHT_ARM);
            if(half!=null) return half;
        }
        return MorphCuboid.core(target.model());
    }

    /**
     * Whether a transparent pixel of the creature's texture is already a hole. A skeleton's ribs open together
     * with the skin. An axolotl's legs are flat sheets with little painted on them: on a limb that is still
     * thick they would leave a wire frame, so new bodies stay solid and open at the very end.
     */
    public static boolean opens(Strain strain, Strain.Bone bone, float progress, InfectionMask mask, float u, float v) {
        boolean shell=strain.profile().equals("shulker");
        if(merged(strain,bone) && !shell) return false;
        if(builtIn(strain) && !JointMorph.supports(strain)) return true;
        float open=MorphSequence.window(Infection.overall(progress),0.84F,1);
        return open>=1 || PixelMorph.colour(0,1,mask,u,v,open)==1;
    }

    public static boolean merged(Strain strain, Strain.Bone bone) {
        if(!builtIn(strain)) return sharers(strain,bone).size()>1;
        return strain.body().absorb().contains(bone)
                || bone==Strain.Bone.BODY && !strain.body().absorb().isEmpty();
    }

    /** Bones that transform into the same box of the creature, in bone order. */
    public static List<Strain.Bone> sharers(Strain strain, Strain.Bone bone) {
        MorphPlan plan=MorphPlan.of(strain);
        List<Strain.Bone> result=new ArrayList<>(samePart(strain,bone));
        if(result.size()>1) {
            MorphCuboid.Core own=core(strain,plan,bone);
            result.removeIf(other -> core(strain,plan,other).cube()!=own.cube());
        }
        return result;
    }

    /** Bones that transform into the same creature part, in bone order. Crossed arms share a part, not a box. */
    private static List<Strain.Bone> samePart(Strain strain, Strain.Bone bone) {
        MorphPlan plan=MorphPlan.of(strain);
        MorphPlan.Target own=target(strain,plan,bone);
        List<Strain.Bone> result=new ArrayList<>();
        if(own==null) return result;
        for(Strain.Bone other:Strain.Bone.values()) {
            MorphPlan.Target target=target(strain,plan,other);
            if(target!=null && target.model()==own.model()) result.add(other);
        }
        return result;
    }

    /**
     * Assign shared details such as noses, ears, and folds to one bone per group to prevent duplicate
     * draws.
     */
    public static boolean carrier(Strain strain, Strain.Bone bone) {
        if(builtIn(strain)) return bone==Strain.Bone.BODY;
        List<Strain.Bone> group=samePart(strain,bone);
        return group.contains(Strain.Bone.BODY) ? bone==Strain.Bone.BODY : !group.isEmpty() && group.getFirst()==bone;
    }

    public static MorphCuboid.Surface surface(Strain strain, Strain.Bone bone, MorphCuboid.Core core) {
        if(!builtIn(strain)) {
            List<Strain.Bone> group=sharers(strain,bone);
            Box whole=whole(strain,core);
            Box piece=group.size()>1?share(core.box(),bone,group):core.box();
            // Let the magma cube's two halves overlap a little, so no slit shows while they close.
            if(group.size()==2 && !whole.equals(core.box())) piece=new Box(java.lang.Math.max(core.box().minX(),piece.minX()-1),
                    piece.minY(),piece.minZ(),java.lang.Math.min(core.box().maxX(),piece.maxX()+1),piece.maxY(),piece.maxZ());
            MorphCuboid.Surface surface=MorphCuboid.surface(core.cube(),piece);
            // Stretch the slab's own texture: the row below it may belong to another cube.
            return whole.equals(core.box())?surface:stretch(surface,core.box(),whole);
        }
        MorphCuboid.Surface surface = MorphCuboid.surface(core.cube(),partition(core.box(),bone,strain.body().absorb().size()));
        return MorphCuboid.rotate(surface,CompactMorph.alignment(strain.profile(),bone,core.box()).conjugate());
    }

    private static MorphCuboid.Surface stretch(MorphCuboid.Surface surface, Box from, Box to) {
        float scale=to.size().y/from.size().y;
        List<MorphCuboid.Vertex> vertices=new ArrayList<>();
        for(var v:surface.vertices()) vertices.add(new MorphCuboid.Vertex(v.x(),
                (to.minY()+(v.y()*16-from.minY())*scale)/16,v.z(),v.u(),v.v(),v.nx(),v.ny(),v.nz()));
        Box b=surface.box();
        return new MorphCuboid.Surface(new Box(b.minX(),to.minY()+(b.minY()-from.minY())*scale,b.minZ(),
                b.maxX(),to.minY()+(b.maxY()-from.minY())*scale,b.maxZ()),List.copyOf(vertices),to);
    }

    /**
     * The volume a target part stands for. The magma cube is a stack of eight thin slabs; four of them serve
     * as targets, each also covering the slab below it, so the stack has no gaps.
     */
    private static Box whole(Strain strain, MorphCuboid.Core core) {
        Box box=core.box();
        if(strain.entityType()!=net.minecraft.world.entity.EntityType.MAGMA_CUBE || box.size().y>1.01F) return box;
        return new Box(box.minX(),box.minY(),box.minZ(),box.maxX(),box.maxY()+1,box.maxZ());
    }

    public static Box partition(Box whole, Strain.Bone bone, int absorbed) {
        if(absorbed!=5 && absorbed!=2) return whole;
        if(bone!=Strain.Bone.BODY && bone!=Strain.Bone.HEAD
                && bone!=Strain.Bone.RIGHT_ARM && bone!=Strain.Bone.LEFT_ARM
                && bone!=Strain.Bone.RIGHT_LEG && bone!=Strain.Bone.LEFT_LEG) return whole;
        // The six human solids become six adjacent solids of the creature, rather than shrinking away.
        int length=whole.size().y>=whole.size().z?1:2, height=length==1?2:1;
        float low=length==1?whole.minY():whole.minZ(), high=length==1?whole.maxY():whole.maxZ();
        if(absorbed==2) {
            if(bone!=Strain.Bone.BODY && bone!=Strain.Bone.RIGHT_LEG && bone!=Strain.Bone.LEFT_LEG) return whole;
            float split=low+(high-low)*0.70F;
            if(bone==Strain.Bone.BODY) return slice(whole,length,low,split);
            return half(slice(whole,length,split,high),bone==Strain.Bone.RIGHT_LEG);
        }
        float front=low+(high-low)*0.25F;
        if(bone==Strain.Bone.HEAD) return slice(whole,length,low,front);
        Box back=slice(whole,length,front,high);
        float bottom=height==1?whole.minY():whole.minZ(), top=height==1?whole.maxY():whole.maxZ();
        float middle=(bottom+top)*0.5F;
        if(bone==Strain.Bone.BODY) return slice(back,height,bottom,middle);
        Box underside=slice(back,height,middle,top);
        float rear=(front+high)*0.5F;
        boolean arm=bone==Strain.Bone.RIGHT_ARM||bone==Strain.Bone.LEFT_ARM;
        return half(slice(underside,length,arm?front:rear,arm?rear:high),
                bone==Strain.Bone.RIGHT_ARM||bone==Strain.Bone.RIGHT_LEG);
    }

    /**
     * Partition a shared target along its long axis. The head comes first, followed by the arms, torso, and
     * legs. Paired bones split their section left and right so volumes do not overlap.
     */
    public static Box share(Box whole, Strain.Bone bone, List<Strain.Bone> group) {
        List<List<Strain.Bone>> slots=new ArrayList<>();
        addSlot(slots,group,Strain.Bone.HEAD);
        addSlot(slots,group,Strain.Bone.RIGHT_ARM,Strain.Bone.LEFT_ARM);
        addSlot(slots,group,Strain.Bone.BODY);
        addSlot(slots,group,Strain.Bone.RIGHT_LEG,Strain.Bone.LEFT_LEG);
        int axis=whole.size().y>=whole.size().z?1:2;
        float low=axis==1?whole.minY():whole.minZ(), high=axis==1?whole.maxY():whole.maxZ();
        for(int i=0;i<slots.size();i++) {
            List<Strain.Bone> slot=slots.get(i);
            if(!slot.contains(bone)) continue;
            Box piece=slice(whole,axis,low+(high-low)*i/slots.size(),low+(high-low)*(i+1)/slots.size());
            if(slot.size()<2) return piece;
            return half(piece,bone==Strain.Bone.RIGHT_ARM||bone==Strain.Bone.RIGHT_LEG);
        }
        return whole;
    }

    private static void addSlot(List<List<Strain.Bone>> slots, List<Strain.Bone> group, Strain.Bone... bones) {
        List<Strain.Bone> slot=new ArrayList<>();
        for(Strain.Bone bone:bones) if(group.contains(bone)) slot.add(bone);
        if(!slot.isEmpty()) slots.add(slot);
    }

    private static Box half(Box b,boolean right) {
        float middle=(b.minX()+b.maxX())*0.5F;
        return new Box(right?b.minX():middle,b.minY(),b.minZ(),right?middle:b.maxX(),b.maxY(),b.maxZ());
    }
    private static Box slice(Box b,int axis,float from,float to) {
        return axis==1?new Box(b.minX(),from,b.minZ(),b.maxX(),to,b.maxZ())
                :new Box(b.minX(),b.minY(),from,b.maxX(),b.maxY(),to);
    }
}
