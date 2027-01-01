package net.krona.mutagen.block;

import com.mojang.serialization.MapCodec;
import net.krona.mutagen.registry.MutagenBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** The med capsule (0.3): stabilizes the body, treats a breakdown, and safely removes a strain. */
public class MedCapsuleBlock extends MachineBlock {
    public static final MapCodec<MedCapsuleBlock> CODEC = simpleCodec(MedCapsuleBlock::new);

    public MedCapsuleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends MedCapsuleBlock> codec() {
        return CODEC;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MedCapsuleBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                 BlockEntityType<T> type) {
        return createTickerHelper(type, MutagenBlocks.MED_CAPSULE_ENTITY.get(), MachineBlockEntity::tick);
    }
}
