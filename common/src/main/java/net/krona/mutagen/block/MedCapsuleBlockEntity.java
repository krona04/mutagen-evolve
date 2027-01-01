package net.krona.mutagen.block;

import net.krona.mutagen.data.MutagenData;
import net.krona.mutagen.data.MutagenPlayer;
import net.krona.mutagen.menu.MedCapsuleMenu;
import net.krona.mutagen.mutation.Mutation;
import net.krona.mutagen.registry.MutagenBlocks;
import net.krona.mutagen.registry.MutagenItems;
import net.krona.mutagen.stability.StabilityLogic;
import net.krona.mutagen.strain.Strain;
import net.krona.mutagen.strain.Strains;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A med capsule session runs on the player who started it, as long as they stay at the capsule.
 * <ul>
 *     <li><b>Stabilization</b>: one glistering melon slice and half a minute. Stability +40, genetic trauma
 *     healed, a surfaced trait sinks back. A breakdown in progress ends at once, without its setback.</li>
 *     <li><b>Full reset</b>: a glistering melon slice, three doses of antimutagen and two minutes. The strain
 *     leaves the body without pain or damage, far cheaper than seven doses by hand. The body is shaken:
 *     stability drops to at most 50.</li>
 * </ul>
 * Reagents are taken only when the session completes; leaving the capsule interrupts it for free.
 */
public class MedCapsuleBlockEntity extends MachineBlockEntity {
    public static final int SLOT_REAGENT = 0;
    public static final int SLOT_ANTIMUTAGEN = 1;
    /** The capsule burns no fuel, so the fuel data slot carries the session mode to the screen. */
    public static final int DATA_MODE = DATA_BURN;

    public static final int MODE_IDLE = 0;
    public static final int MODE_STABILIZE = 1;
    public static final int MODE_RESET = 2;
    public static final int BUTTON_CANCEL = 3;

    public static final int STABILIZE_TICKS = 600;
    public static final int RESET_TICKS = 2400;
    public static final int RESET_SERUMS = 3;
    public static final float STABILIZE_AMOUNT = 40.0F;
    public static final float AFTER_RESET = 50.0F;
    /** How far from the capsule's center the patient may stand. */
    public static final double REACH = 2.5D;

    @Nullable
    private UUID patient;

    public MedCapsuleBlockEntity(BlockPos pos, BlockState state) {
        super(MutagenBlocks.MED_CAPSULE_ENTITY.get(), pos, state, 2, STABILIZE_TICKS);
    }

    public static boolean isReagent(ItemStack stack) {
        return stack.is(Items.GLISTERING_MELON_SLICE);
    }

    public static boolean isAntimutagen(ItemStack stack) {
        return stack.is(MutagenItems.REVERSAL_SERUM.get());
    }

    private int mode() {
        return burnTime;
    }

    /** Whether the slots hold what a session in this mode needs. Shared with the screen. */
    public static boolean stocked(int mode, ItemStack reagent, ItemStack antimutagen) {
        if (!isReagent(reagent)) {
            return false;
        }
        return mode != MODE_RESET || isAntimutagen(antimutagen) && antimutagen.getCount() >= RESET_SERUMS;
    }

    private boolean near(Player player) {
        return player.isAlive() && player.level() == level
                && player.position().distanceTo(Vec3.atBottomCenterOf(worldPosition)) <= REACH;
    }

    /** A button in the capsule's menu: start a session in a mode, or cancel the current one. */
    public void press(ServerPlayer player, int button) {
        if (button == BUTTON_CANCEL) {
            if (mode() != MODE_IDLE) {
                stop(Component.translatable("mutagen.med_capsule.cancelled"));
            }
            return;
        }
        if (button != MODE_STABILIZE && button != MODE_RESET) {
            return;
        }
        Component refusal = null;
        MutagenData data = MutagenPlayer.of(player);
        if (mode() != MODE_IDLE) {
            refusal = Component.translatable("mutagen.med_capsule.busy");
        } else if (!near(player)) {
            refusal = Component.translatable("mutagen.med_capsule.too_far");
        } else if (!stocked(button, items.get(SLOT_REAGENT), items.get(SLOT_ANTIMUTAGEN))) {
            refusal = Component.translatable(button == MODE_RESET ? "mutagen.med_capsule.need_reset"
                    : "mutagen.med_capsule.need_reagent", RESET_SERUMS);
        } else if (button == MODE_RESET && data.primary() == null) {
            refusal = Component.translatable("mutagen.med_capsule.nothing_to_reset");
        }
        if (refusal != null) {
            player.sendSystemMessage(refusal.copy().withStyle(ChatFormatting.RED));
            return;
        }
        patient = player.getUUID();
        burnTime = button;
        burnDuration = 0;
        progress = 1;
        maxProgress = button == MODE_RESET ? RESET_TICKS : STABILIZE_TICKS;
        owner = patient;
        // The capsule puts a raging creature to sleep before anything else.
        if (StabilityLogic.calmBreakdown(player)) {
            player.sendSystemMessage(Component.translatable("mutagen.med_capsule.calmed")
                    .withStyle(ChatFormatting.AQUA));
        }
        level.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.6F, 1.4F);
        player.sendSystemMessage(Component.translatable(button == MODE_RESET ? "mutagen.med_capsule.reset_start"
                : "mutagen.med_capsule.stabilize_start", maxProgress / 20).withStyle(ChatFormatting.AQUA));
        setLit(true);
        setChanged();
    }

    @Override
    protected void serverTick(Level level, BlockPos pos, BlockState state) {
        if (mode() == MODE_IDLE) {
            if (state.getValue(MachineBlock.LIT)) {
                setLit(false);
            }
            return;
        }
        ServerPlayer player = patient == null || level.getServer() == null ? null
                : level.getServer().getPlayerList().getPlayer(patient);
        if (player == null || !near(player)) {
            stop(Component.translatable("mutagen.med_capsule.interrupted"));
            return;
        }
        if (!stocked(mode(), items.get(SLOT_REAGENT), items.get(SLOT_ANTIMUTAGEN))) {
            stop(Component.translatable("mutagen.med_capsule.emptied"));
            return;
        }
        // The patient lies still under the glass.
        if (progress % 20 == 1) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 3, false, false, false));
            if (level instanceof ServerLevel server) {
                server.sendParticles(ParticleTypes.HAPPY_VILLAGER, player.getX(), player.getY() + 1.0D,
                        player.getZ(), 3, 0.3D, 0.5D, 0.3D, 0.0D);
            }
        }
        if (progress % 60 == 1) {
            level.playSound(null, pos, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.4F, 1.6F);
        }
        progress++;
        if (progress >= maxProgress) {
            finish(player);
        }
        setChanged();
    }

    private void finish(ServerPlayer player) {
        int mode = mode();
        items.get(SLOT_REAGENT).shrink(1);
        if (mode == MODE_RESET) {
            items.get(SLOT_ANTIMUTAGEN).shrink(RESET_SERUMS);
            MutagenData data = MutagenPlayer.of(player);
            MutagenData.Gene gene = data.primary();
            if (gene != null) {
                Strain strain = Strains.get(gene.strainId());
                Mutation.shift(player, gene, 0.0F);
                data.setStability(Math.min(data.stability(), AFTER_RESET));
                data.setFlare(null);
                Mutation.refreshAttributes(player, data);
                StabilityLogic.sync(player, data, true);
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 2400, 0));
                player.sendSystemMessage(Component.translatable("mutagen.med_capsule.reset_done",
                        strain == null ? Component.literal(gene.strainId().toString()) : strain.displayName())
                        .withStyle(ChatFormatting.GREEN));
            }
        } else {
            StabilityLogic.treat(player, STABILIZE_AMOUNT);
            player.sendSystemMessage(Component.translatable("mutagen.med_capsule.stabilize_done")
                    .withStyle(ChatFormatting.GREEN));
        }
        level.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.6F, 1.4F);
        clear();
    }

    private void stop(Component reason) {
        ServerPlayer player = patient == null || level == null || level.getServer() == null ? null
                : level.getServer().getPlayerList().getPlayer(patient);
        if (player != null) {
            player.sendSystemMessage(reason.copy().withStyle(ChatFormatting.GOLD));
        }
        clear();
    }

    private void clear() {
        patient = null;
        burnTime = MODE_IDLE;
        progress = 0;
        maxProgress = STABILIZE_TICKS;
        setLit(false);
        setChanged();
    }

    private void setLit(boolean lit) {
        if (level != null) {
            BlockState state = level.getBlockState(worldPosition);
            if (state.hasProperty(MachineBlock.LIT) && state.getValue(MachineBlock.LIT) != lit) {
                level.setBlock(worldPosition, state.setValue(MachineBlock.LIT, lit), 3);
            }
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        patient = tag.hasUUID("Patient") ? tag.getUUID("Patient") : null;
        maxProgress = tag.getInt("MaxProgress") > 0 ? tag.getInt("MaxProgress") : STABILIZE_TICKS;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (patient != null) {
            tag.putUUID("Patient", patient);
        }
        tag.putInt("MaxProgress", maxProgress);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.mutagen.med_capsule");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new MedCapsuleMenu(id, inventory, this, data);
    }
}
