package net.krona.mutagen.data;

import io.netty.buffer.ByteBuf;
import net.krona.mutagen.strain.Stage;
import net.krona.mutagen.strain.Strains;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-side player mutation state, mirrored to clients for rendering.
 * <p>
 * Version the data from the first release so the 2.0 world converter can use this field.
 */
public final class MutagenData {
    public static final int FORMAT_VERSION = 1;
    public static final String ROOT_TAG = "Mutagen";

    private final List<Gene> genes = new ArrayList<>();
    /**
     * Ability cooldowns by strain and ability index, saved with the player since 0.2.2 so that a server
     * restart does not reset them. {@code ready} is in game time, which the world saves as well.
     */
    private final java.util.Map<String, Cooldown> cooldowns = new java.util.LinkedHashMap<>();
    private boolean dirty = true;

    /** Body stability from 0 to 100 (0.3). It belongs to the body, not to a strain. */
    private float stability = net.krona.mutagen.stability.Stability.MAX;
    /** Remaining ticks of a breakdown, 0 when there is none. */
    private int breakdown;
    /** Game time at which genetic trauma wears off. */
    private long traumaUntil;
    /** Game time at which a goat strain's broken horns grow back (0.3). */
    private long hornsBack;
    /** A foreign trait surfacing during a flare, or null. */
    @Nullable
    private Flare flare;

    /** Where a block body has settled (0.3), or null. */
    @Nullable
    private net.krona.mutagen.mutation.BlockBody.Anchor anchor;
    /** Ticks the owner's client has gone without movement input. Client only. */
    private int idle;

    @Nullable
    public net.krona.mutagen.mutation.BlockBody.Anchor anchor() {
        return anchor;
    }

    public void setAnchor(@Nullable net.krona.mutagen.mutation.BlockBody.Anchor anchor) {
        this.anchor = anchor;
    }

    public int idle() {
        return idle;
    }

    public void setIdle(int ticks) {
        idle = ticks;
    }

    /** A trait of another strain that a flare brought to the surface until {@code until} (game time). */
    public record Flare(ResourceLocation strain, int trait, long until) {
    }

    public float stability() {
        return stability;
    }

    public void setStability(float value) {
        stability = net.krona.mutagen.stability.Stability.clamp(value);
    }

    public int breakdown() {
        return breakdown;
    }

    public void setBreakdown(int ticks) {
        breakdown = Math.max(0, ticks);
    }

    public long traumaUntil() {
        return traumaUntil;
    }

    public void setTraumaUntil(long gameTime) {
        traumaUntil = gameTime;
    }

    public long hornsBack() {
        return hornsBack;
    }

    public void setHornsBack(long gameTime) {
        hornsBack = gameTime;
    }

    public boolean traumatized(long gameTime) {
        return traumaUntil > gameTime;
    }

    @Nullable
    public Flare flare() {
        return flare;
    }

    public void setFlare(@Nullable Flare flare) {
        this.flare = flare;
    }

    public List<Gene> genes() {
        return genes;
    }

    /** Keep strains from disabled datapacks in the save without counting them toward the slot limit. */
    public long activeGeneCount() {
        return genes.stream().filter(gene -> Strains.get(gene.strainId()) != null).count();
    }

    @Nullable
    public Gene gene(ResourceLocation strainId) {
        for (Gene gene : genes) {
            if (gene.strainId().equals(strainId)) {
                return gene;
            }
        }
        return null;
    }

    /** The primary strain is the registered strain with the highest progress. */
    @Nullable
    public Gene primary() {
        Gene best = null;
        for (Gene gene : genes) {
            if (Strains.get(gene.strainId()) != null && (best == null || gene.progress() > best.progress())) {
                best = gene;
            }
        }
        return best;
    }

    public Gene getOrCreate(ResourceLocation strainId) {
        Gene existing = gene(strainId);
        if (existing != null) {
            return existing;
        }
        Gene gene = new Gene(strainId);
        genes.add(gene);
        markDirty();
        return gene;
    }

    public boolean remove(ResourceLocation strainId) {
        boolean removed = genes.removeIf(gene -> gene.strainId().equals(strainId));
        if (removed) {
            markDirty();
        }
        return removed;
    }

    public void clear() {
        if (!genes.isEmpty()) {
            genes.clear();
            markDirty();
        }
    }

    public boolean isEmpty() {
        return genes.isEmpty();
    }

    public record Cooldown(ResourceLocation strain, int index, long ready, int duration) {
        public long remaining(long gameTime) {
            return Math.max(0L, Math.min(duration, ready - gameTime));
        }
    }

    @Nullable
    public Cooldown cooldown(ResourceLocation strain, int index) {
        return cooldowns.get(strain + "#" + index);
    }

    public void putCooldown(Cooldown cooldown) {
        cooldowns.put(cooldown.strain() + "#" + cooldown.index(), cooldown);
    }

    public java.util.Collection<Cooldown> cooldowns() {
        return cooldowns.values();
    }

    /** Forget cooldowns that have run out so the save does not grow. */
    public void pruneCooldowns(long gameTime) {
        cooldowns.values().removeIf(cooldown -> cooldown.remaining(gameTime) <= 0L);
    }

    /**
     * Humanity is 100 minus the highest strain progress. Version 0.4 will use a weighted sum of all genes.
     */
    public float humanity() {
        Gene primary = primary();
        return primary == null ? 100.0F : 100.0F - primary.progress();
    }

    /**
     * Mark changes such as adding, removing, or locking a gene for immediate sync. Gradual progress is sent
     * in increments by {@link net.krona.mutagen.network.MutagenNetwork}.
     */
    public boolean isDirty() {
        return dirty;
    }

    public void markDirty() {
        this.dirty = true;
    }

    public void clearDirty() {
        this.dirty = false;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", FORMAT_VERSION);
        ListTag list = new ListTag();
        for (Gene gene : genes) {
            list.add(gene.save());
        }
        tag.put("Genes", list);
        if (!cooldowns.isEmpty()) {
            ListTag timers = new ListTag();
            for (Cooldown cooldown : cooldowns.values()) {
                CompoundTag entry = new CompoundTag();
                entry.putString("Strain", cooldown.strain().toString());
                entry.putInt("Index", cooldown.index());
                entry.putLong("Ready", cooldown.ready());
                entry.putInt("Duration", cooldown.duration());
                timers.add(entry);
            }
            tag.put("Cooldowns", timers);
        }
        CompoundTag body = new CompoundTag();
        body.putFloat("Value", stability);
        if (breakdown > 0) {
            body.putInt("Breakdown", breakdown);
        }
        if (traumaUntil > 0L) {
            body.putLong("Trauma", traumaUntil);
        }
        if (flare != null) {
            body.putString("FlareStrain", flare.strain().toString());
            body.putInt("FlareTrait", flare.trait());
            body.putLong("FlareUntil", flare.until());
        }
        tag.put("Stability", body);
        if (hornsBack > 0L) {
            tag.putLong("HornsBack", hornsBack);
        }
        // Leaving the game while hanging from a wall must not end in a fall.
        if (anchor != null) {
            CompoundTag place = new CompoundTag();
            place.putDouble("X", anchor.x());
            place.putDouble("Y", anchor.y());
            place.putDouble("Z", anchor.z());
            place.putInt("Side", anchor.side().get3DDataValue());
            tag.put("Anchor", place);
        }
        return tag;
    }

    public void load(CompoundTag tag) {
        genes.clear();
        int version = tag.contains("Version", Tag.TAG_INT) ? tag.getInt("Version") : FORMAT_VERSION;
        ListTag list = tag.getList("Genes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Gene gene = Gene.load(list.getCompound(i), version);
            if (gene != null && (gene.progress() > 0.0F || gene.pending() > 0.0F)) {
                genes.add(gene);
            }
        }
        cooldowns.clear();
        ListTag timers = tag.getList("Cooldowns", Tag.TAG_COMPOUND);
        for (int i = 0; i < timers.size(); i++) {
            CompoundTag entry = timers.getCompound(i);
            ResourceLocation strain = ResourceLocation.tryParse(entry.getString("Strain"));
            if (strain != null) {
                putCooldown(new Cooldown(strain, entry.getInt("Index"), entry.getLong("Ready"),
                        Math.max(0, entry.getInt("Duration"))));
            }
        }
        // Saves from before 0.3 have no stability and start with a calm body.
        CompoundTag body = tag.getCompound("Stability");
        stability = body.contains("Value", Tag.TAG_FLOAT)
                ? net.krona.mutagen.stability.Stability.clamp(body.getFloat("Value"))
                : net.krona.mutagen.stability.Stability.MAX;
        breakdown = Math.max(0, body.getInt("Breakdown"));
        traumaUntil = body.getLong("Trauma");
        hornsBack = tag.getLong("HornsBack");
        CompoundTag place = tag.getCompound("Anchor");
        anchor = place.isEmpty() ? null : new net.krona.mutagen.mutation.BlockBody.Anchor(place.getDouble("X"),
                place.getDouble("Y"), place.getDouble("Z"),
                net.minecraft.core.Direction.from3DDataValue(place.getInt("Side")));
        ResourceLocation flareStrain = ResourceLocation.tryParse(body.getString("FlareStrain"));
        flare = flareStrain == null || body.getString("FlareStrain").isEmpty() ? null
                : new Flare(flareStrain, body.getInt("FlareTrait"), body.getLong("FlareUntil"));
        markDirty();
    }

    /** Copy the genes for client sync and comparison with the previous snapshot. */
    public List<Gene> snapshot() {
        List<Gene> copy = new ArrayList<>(genes.size());
        for (Gene gene : genes) {
            copy.add(gene.copy());
        }
        return copy;
    }

    /** Apply mutation state received from the server. */
    public void applySnapshot(List<Gene> snapshot) {
        genes.clear();
        for (Gene gene : snapshot) {
            genes.add(gene.copy());
        }
    }

    public void copyFrom(MutagenData other) {
        genes.clear();
        for (Gene gene : other.genes) {
            genes.add(gene.copy());
        }
        cooldowns.clear();
        cooldowns.putAll(other.cooldowns);
        stability = other.stability;
        breakdown = other.breakdown;
        traumaUntil = other.traumaUntil;
        hornsBack = other.hornsBack;
        flare = other.flare;
        markDirty();
    }

    /** Progress of a single strain in the player. */
    public static final class Gene {
        /** Treat values below this threshold as rounding error. */
        private static final float EDGE = 0.001F;

        /** Compact network representation without NBT string keys. */
        public static final StreamCodec<ByteBuf, Gene> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Gene::strainId,
                ByteBufCodecs.FLOAT, Gene::progress,
                ByteBufCodecs.FLOAT, Gene::pending,
                ByteBufCodecs.BOOL, Gene::locked,
                Gene::of);

        private final ResourceLocation strainId;
        private float progress;
        private float pending;
        private boolean locked;

        public Gene(ResourceLocation strainId) {
            this.strainId = strainId;
        }

        private static Gene of(ResourceLocation strainId, float progress, float pending, boolean locked) {
            Gene gene = new Gene(strainId);
            gene.progress = progress;
            gene.pending = pending;
            gene.locked = locked;
            return gene;
        }

        public ResourceLocation strainId() {
            return strainId;
        }

        /** Strain progress from 0 to 100. */
        public float progress() {
            return progress;
        }

        public void setProgress(float value) {
            // Absorption advances in steps of 1/30%, which can leave progress at 99.99999 and prevent full
            // form. Snap progress near the upper bound to 100.
            float clamped = Math.max(0.0F, Math.min(100.0F, value));
            this.progress = clamped > 100.0F - EDGE ? 100.0F : clamped;
        }

        /** Injected serum that the body has yet to absorb. */
        public float pending() {
            return pending;
        }

        public void setPending(float value) {
            float clamped = Math.max(0.0F, Math.min(100.0F, value));
            this.pending = clamped < EDGE ? 0.0F : clamped;
        }

        public void addPending(float value) {
            setPending(pending + value);
        }

        /** A stabilizer prevents progress from decaying on its own. */
        public boolean locked() {
            return locked;
        }

        public void setLocked(boolean locked) {
            this.locked = locked;
        }

        public Stage stage() {
            return Stage.of(progress);
        }

        public Gene copy() {
            Gene copy = new Gene(strainId);
            copy.progress = progress;
            copy.pending = pending;
            copy.locked = locked;
            return copy;
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Id", strainId.toString());
            tag.putFloat("Progress", progress);
            tag.putFloat("Pending", pending);
            tag.putBoolean("Locked", locked);
            return tag;
        }

        @Nullable
        public static Gene load(CompoundTag tag, int version) {
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("Id"));
            if (id == null) {
                return null;
            }
            Gene gene = new Gene(id);
            gene.progress = tag.getFloat("Progress");
            gene.pending = tag.getFloat("Pending");
            gene.locked = tag.getBoolean("Locked");
            return gene;
        }
    }
}
