package net.krona.mutagen.client.body;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.krona.mutagen.data.MutagenPlayer;
import net.krona.mutagen.mixin.client.ShulkerAccessor;
import net.krona.mutagen.mutation.BlockBody;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A shulker player's shell: ajar on the move, shut and lined up with the grid once settled, and turned to the
 * wall or ceiling it holds on to.
 */
@Environment(EnvType.CLIENT)
public final class ShellMotion {
    /** How far the lid lifts on the move. Vanilla shulkers peek at this amount. */
    private static final float AJAR = 0.3F;
    private static final Map<Player, ShellMotion> STATES = new WeakHashMap<>();

    private int tick = Integer.MIN_VALUE;
    private float peek;
    private float peekOld;
    private float turn;
    private float turnOld;

    private ShellMotion() {
    }

    public static void apply(Player player, Shulker dummy) {
        ShellMotion state = STATES.computeIfAbsent(player, key -> new ShellMotion());
        BlockBody.Anchor anchor = MutagenPlayer.of(player).anchor();
        if (state.tick != player.tickCount) {
            state.tick = player.tickCount;
            state.peekOld = state.peek;
            state.turnOld = state.turn;
            state.peek = Mth.approach(state.peek, anchor == null ? AJAR : 0.0F, 0.06F);
            state.turn = Mth.approach(state.turn, anchor == null ? 0.0F : 1.0F, 0.2F);
        }
        ShulkerAccessor shell = (ShulkerAccessor) dummy;
        shell.mutagen$setPeek(state.peek);
        shell.mutagen$setPeekOld(state.peekOld);
        Direction side = anchor == null ? Direction.DOWN : anchor.side();
        if (dummy.getAttachFace() != side) {
            shell.mutagen$setAttachFace(side);
        }
        if (side != Direction.DOWN) {
            // The renderer turns the model towards the wall only from a straight pose.
            dummy.yBodyRot = dummy.yBodyRotO = dummy.yHeadRot = dummy.yHeadRotO = 0.0F;
            return;
        }
        dummy.yBodyRot += squareTurn(dummy.yBodyRot) * state.turn;
        dummy.yBodyRotO += squareTurn(dummy.yBodyRotO) * state.turnOld;
    }

    /** The shortest turn that lines a cube up with the grid. */
    static float squareTurn(float yaw) {
        return Math.round(yaw / 90.0F) * 90.0F - yaw;
    }
}
