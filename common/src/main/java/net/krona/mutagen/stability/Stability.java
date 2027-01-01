package net.krona.mutagen.stability;

import net.krona.mutagen.strain.Temperament;

import java.util.Locale;

/**
 * Rules of the stability scale (0.3), kept free of game state so they can be checked in tests.
 * <p>
 * Stability runs from 0 to 100 and belongs to the body, not to a strain. Doses on top of an unabsorbed
 * reserve, impure serum, antimutagen, death in form and an unmastered full form wear it down; rest, the
 * strain's home environment, sleep and later suppressors and the med capsule restore it. Thresholds follow
 * docs/DESIGN.md: tremor below 70, flares below 40, critical below 15, breakdown at 0.
 */
public final class Stability {
    public static final float MAX = 100.0F;

    // Losses, before the strain's temperament and the config multiplier.
    public static final float OVERDOSE = 10.0F;
    public static final float IMPURE = 5.0F;
    /** Serum below this purity costs {@link #IMPURE} on top. */
    public static final float IMPURE_BELOW = 50.0F;
    public static final float REVERSAL = 8.0F;
    public static final float DEATH = 20.0F;
    public static final float UNMASTERED_FULL_PER_MINUTE = 0.2F;

    // Recovery while the body is not absorbing a dose.
    public static final float REST_PER_MINUTE = 0.5F;
    public static final float HOME_PER_MINUTE = 2.0F;
    /** A body with no strain left settles quickly. */
    public static final float CLEAN_PER_MINUTE = 5.0F;
    public static final float SLEEP = 25.0F;

    // Breakdown.
    public static final float AFTER_BREAKDOWN = 30.0F;
    public static final float BREAKDOWN_SETBACK = 20.0F;
    public static final int MIN_BREAKDOWN_SECONDS = 30;
    public static final int MAX_BREAKDOWN_SECONDS = 60;
    /** Genetic trauma lasts one in-game day and takes two hearts. */
    public static final int TRAUMA_TICKS = 24000;
    public static final double TRAUMA_HEALTH = -4.0D;

    /** Average seconds between flares; critical stability halves it. */
    public static final int FLARE_EVERY = 90;
    public static final int FLARE_SECONDS = 60;
    /** Progress jump of a flare, in either direction. */
    public static final float FLARE_JUMP = 5.0F;

    private Stability() {
    }

    public enum Condition {
        NORMAL(70), TREMOR(40), FLARES(15), CRITICAL(0.001F), BREAKDOWN(Float.NEGATIVE_INFINITY);

        /** Lowest stability that still counts as this condition. */
        private final float floor;

        Condition(float floor) {
            this.floor = floor;
        }

        public static Condition of(float stability) {
            for (Condition condition : values()) {
                if (stability >= condition.floor) {
                    return condition;
                }
            }
            return BREAKDOWN;
        }

        public float floor() {
            return floor;
        }

        public boolean atLeast(Condition other) {
            return ordinal() >= other.ordinal();
        }

        public String key() {
            return "mutagen.stability." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** A loss scaled by the strain's temperament and the server's multiplier. */
    public static float loss(float base, Temperament temperament, float multiplier) {
        return base * temperament.losses() * multiplier;
    }

    /** Loss from one dose: overdose when a reserve is still waiting, impurity when the serum is dirty. */
    public static float doseLoss(boolean reserveWaiting, float purity) {
        return (reserveWaiting ? OVERDOSE : 0.0F) + (purity < IMPURE_BELOW ? IMPURE : 0.0F);
    }

    /**
     * Recovery per second while the body rests. A reserve still being absorbed blocks recovery: the body
     * is busy, which is what makes stacking doses risky.
     */
    public static float recoveryPerSecond(boolean hasStrain, boolean absorbing, boolean atHome,
                                          Temperament temperament) {
        if (!hasStrain) {
            return CLEAN_PER_MINUTE / 60.0F;
        }
        if (absorbing) {
            return 0.0F;
        }
        float perMinute = REST_PER_MINUTE + (atHome ? HOME_PER_MINUTE : 0.0F);
        return perMinute * temperament.recovery() / 60.0F;
    }

    /** Dangerous strains rage longer: 30 seconds for the calmest, 60 for the wildest. */
    public static int breakdownSeconds(Temperament temperament) {
        float wild = Math.max(0.0F, Math.min(1.0F, (temperament.losses() - 0.5F) / 1.5F));
        return Math.round(MIN_BREAKDOWN_SECONDS + (MAX_BREAKDOWN_SECONDS - MIN_BREAKDOWN_SECONDS) * wild);
    }

    /** Chance per second that a flare happens in this condition. */
    public static float flareChance(Condition condition) {
        return switch (condition) {
            case FLARES -> 1.0F / FLARE_EVERY;
            case CRITICAL -> 2.0F / FLARE_EVERY;
            default -> 0.0F;
        };
    }

    public static float clamp(float stability) {
        return Math.max(0.0F, Math.min(MAX, stability));
    }
}
