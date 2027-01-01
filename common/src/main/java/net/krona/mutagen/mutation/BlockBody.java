package net.krona.mutagen.mutation;

import net.krona.mutagen.data.MutagenData;
import net.krona.mutagen.data.MutagenPlayer;
import net.krona.mutagen.network.MutagenNetwork;
import net.krona.mutagen.strain.Traits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A body that is a block, such as a shulker's (0.3).
 * <p>
 * When its owner stops, it slides into the middle of its cell and settles: others can stand on it and nothing
 * pushes it. Walking away, jumping or sneaking frees it. A teleport can also attach it to a wall or a ceiling,
 * where only a jump or sneaking lets go, so that a held movement key does not drop the player at once.
 * <p>
 * The owner's client moves the player, so it asks to settle; the server checks the place and keeps the state.
 */
public final class BlockBody {
    /** How far the body may drift from its place before it counts as having moved. One tick of falling is less. */
    private static final double SLACK = 0.1D;
    /** How close the surface it holds on to has to be. */
    private static final double TOUCH = 0.06D;
    /** Blocks per tick while sliding into the cell. */
    private static final double SLIDE = 0.1D;
    /** Ticks between requests to settle. */
    private static final int RETRY = 20;

    /** Where the feet of a settled body are, and the side it holds on to. */
    public record Anchor(double x, double y, double z, Direction side) {
        public Vec3 position() {
            return new Vec3(x, y, z);
        }

        public boolean near(Vec3 at) {
            return at.distanceToSqr(x, y, z) <= SLACK * SLACK;
        }
    }

    private BlockBody() {
    }

    /** Ticks without input before this player settles, or -1 when the body is not a block. */
    public static int delay(Player player) {
        int[] delay = {-1};
        Mutation.eachTrait(player, (trait, stage) -> {
            if (trait instanceof Traits.BlockBody body) {
                delay[0] = body.after();
            }
        });
        return delay[0];
    }

    public static boolean settled(Player player) {
        MutagenData data = MutagenPlayer.of(player);
        return data != null && data.anchor() != null;
    }

    /** The next step of a slide from {@code from} to the middle of its cell, never longer than {@link #SLIDE}. */
    public static Vec3 slide(Vec3 from) {
        Vec3 way = new Vec3(Mth.floor(from.x) + 0.5D - from.x, 0.0D, Mth.floor(from.z) + 0.5D - from.z);
        double length = way.length();
        return length <= SLIDE ? way : way.scale(SLIDE / length);
    }

    private static boolean free(Player player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isSleeping()
                && !player.isShiftKeyDown() && !player.getAbilities().flying && !player.isFallFlying();
    }

    /** Whether the body fits at {@code feet} and has something to hold on to on that side. */
    private static boolean fits(Player player, Vec3 feet, Direction side) {
        AABB body = player.getBoundingBox().move(feet.subtract(player.position()));
        return player.level().noCollision(player, body) && holds(player, body, side);
    }

    private static boolean holds(Player player, AABB body, Direction side) {
        return !player.level().noBlockCollision(player,
                body.move(side.getStepX() * TOUCH, side.getStepY() * TOUCH, side.getStepZ() * TOUCH));
    }

    // --- Owner's client ---

    /** Runs before the owner's own movement. Returns true when the body stays put or slides by itself. */
    public static boolean travel(Player player, Vec3 input) {
        if (!player.level().isClientSide || !player.isControlledByLocalInstance()) {
            return false;
        }
        MutagenData data = MutagenPlayer.of(player);
        Anchor anchor = data.anchor();
        if (anchor != null && player.position().distanceToSqr(anchor.position()) >= 1.0D) {
            // Teleported away. The server knows, and may already have a new place for us: do not ask it to let go.
            data.setAnchor(null);
            anchor = null;
        }
        boolean moving = input.horizontalDistanceSqr() > 1.0E-4D;
        boolean jumped = player.getDeltaMovement().y > 0.1D;
        if (anchor != null) {
            boolean walksOff = moving && anchor.side() == Direction.DOWN;
            if (!walksOff && !jumped && free(player)) {
                player.setPos(anchor.x(), anchor.y(), anchor.z());
                player.setDeltaMovement(Vec3.ZERO);
                // Otherwise a hanging player would mine as slowly as in mid-air, and could not jump off.
                player.setOnGround(true);
                player.resetFallDistance();
                player.calculateEntityAnimation(false);
                return true;
            }
            data.setAnchor(null);
            data.setIdle(0);
            MutagenNetwork.requestSettle(false);
            return false;
        }

        int delay = delay(player);
        if (delay < 0 || moving || jumped || !player.onGround() || !free(player)) {
            data.setIdle(0);
            return false;
        }
        data.setIdle(data.idle() + 1);
        if (data.idle() < delay) {
            return false;
        }
        Vec3 from = player.position();
        Vec3 middle = new Vec3(Mth.floor(from.x) + 0.5D, from.y, Mth.floor(from.z) + 0.5D);
        // Hanging over an edge, there is no cell to settle in.
        if (!fits(player, middle, Direction.DOWN)) {
            return false;
        }
        if (from.distanceToSqr(middle) > 1.0E-6D) {
            player.setDeltaMovement(Vec3.ZERO);
            player.move(MoverType.SELF, slide(from).add(0.0D, -0.05D, 0.0D));
            return true;
        }
        if ((data.idle() - delay) % RETRY == 0) {
            MutagenNetwork.requestSettle(true);
        }
        return false;
    }

    // --- Server ---

    /** The owner's client asks to settle on the floor, or says that it has let go. */
    public static void request(ServerPlayer player, boolean settle) {
        if (!settle) {
            release(player);
            return;
        }
        Vec3 at = player.position();
        Anchor anchor = new Anchor(Mth.floor(at.x) + 0.5D, at.y, Mth.floor(at.z) + 0.5D, Direction.DOWN);
        if (!settled(player) && delay(player) >= 0 && free(player) && player.onGround() && anchor.near(at)
                && fits(player, anchor.position(), Direction.DOWN)) {
            set(player, anchor);
        }
    }

    /**
     * Teleport into {@code cell} and hold on to {@code side}. Returns false, without moving, when the body is
     * not a block or does not fit there.
     */
    public static boolean attach(ServerPlayer player, BlockPos cell, Direction side) {
        Vec3 feet = Vec3.atBottomCenterOf(cell);
        if (delay(player) < 0 || !free(player) || !player.level().isInWorldBounds(cell)
                || player.level().containsAnyLiquid(new AABB(cell)) || !fits(player, feet, side)) {
            return false;
        }
        player.teleportTo(feet.x, feet.y, feet.z);
        set(player, new Anchor(feet.x, feet.y, feet.z, side));
        return true;
    }

    public static void tick(ServerPlayer player) {
        Anchor anchor = MutagenPlayer.of(player).anchor();
        if (anchor == null) {
            return;
        }
        if (delay(player) < 0 || !free(player) || !anchor.near(player.position())
                || !holds(player, player.getBoundingBox(), anchor.side())) {
            release(player);
            return;
        }
        player.resetFallDistance();
    }

    private static void release(ServerPlayer player) {
        if (settled(player)) {
            set(player, null);
        }
    }

    private static void set(ServerPlayer player, @Nullable Anchor anchor) {
        MutagenPlayer.of(player).setAnchor(anchor);
        Level level = player.level();
        if (anchor != null) {
            level.playSound(null, player.blockPosition(), SoundEvents.SHULKER_BOX_CLOSE, SoundSource.PLAYERS, 0.4F, 1.2F);
        }
        MutagenNetwork.syncAnchor(player);
    }
}
