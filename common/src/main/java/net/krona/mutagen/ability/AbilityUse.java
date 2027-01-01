package net.krona.mutagen.ability;

import net.krona.mutagen.data.MutagenData;
import net.krona.mutagen.data.MutagenPlayer;
import net.krona.mutagen.knowledge.MutagenKnowledge;
import net.krona.mutagen.knowledge.Research;
import net.krona.mutagen.network.MutagenNetwork;
import net.krona.mutagen.network.MutagenNetwork.AbilityUsedPayload;
import net.krona.mutagen.strain.Stage;
import net.krona.mutagen.strain.Strain;
import net.krona.mutagen.strain.Strains;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Validate, charge for, and apply cooldowns to ability uses.
 * <p>
 * Validate and activate first, then charge the player. A miss costs neither hunger nor cooldown.
 */
public final class AbilityUse {
    private AbilityUse() {
    }

    /** Abilities for the player's strain in the order used by the client. */
    public static List<Ability> available(ServerPlayer player) {
        MutagenData.Gene gene = MutagenPlayer.of(player).primary();
        if (gene == null) {
            return List.of();
        }
        Strain strain = Strains.get(gene.strainId());
        return strain == null ? List.of() : strain.abilities();
    }

    public static void use(ServerPlayer player, int index) {
        MutagenData.Gene gene = MutagenPlayer.of(player).primary();
        if (gene == null) {
            return;
        }
        Strain strain = Strains.get(gene.strainId());
        if (strain == null) {
            return;
        }
        List<Ability> abilities = strain.abilities();
        if (index < 0 || index >= abilities.size()) {
            return;
        }

        // During a breakdown the creature, not the player, decides; in critical condition the body may
        // answer with the wrong ability (0.3).
        if (net.krona.mutagen.stability.StabilityLogic.inBreakdown(player)) {
            player.displayClientMessage(Component.translatable("mutagen.stability.no_control")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        if (abilities.size() > 1 && net.krona.mutagen.stability.StabilityLogic.misfires(player)) {
            index = (index + 1 + player.getRandom().nextInt(abilities.size() - 1)) % abilities.size();
            player.displayClientMessage(Component.translatable("mutagen.stability.misfire")
                    .withStyle(ChatFormatting.GOLD), true);
        }
        Ability ability = abilities.get(index);
        Stage stage = gene.stage();

        String refusal = refuse(player, strain, ability, stage, index);
        if (refusal != null) {
            player.displayClientMessage(Component.translatable(refusal).withStyle(ChatFormatting.RED), true);
            return;
        }

        if (!ability.activate(player, stage)) {
            return;
        }

        pay(player, ability.cost());
        int cooldown = net.krona.mutagen.stability.StabilityLogic.cooldown(player, ability.cooldown());
        long ready = player.level().getGameTime() + cooldown;
        // Timers live in the player's save, keyed by strain and index: the same index can mean different
        // abilities on different strains.
        MutagenPlayer.of(player).putCooldown(new MutagenData.Cooldown(strain.id(), index, ready, cooldown));
        MutagenNetwork.sendAbilityUsed(player, new AbilityUsedPayload(strain.id(), index, ready, cooldown));
    }

    /**
     * Fire a random ability the body has unlocked, without the player's will and without paying for it:
     * flares and breakdowns (0.3). Respects the stage, the environment and the cooldown, so an involuntary
     * strike still uses up the ability.
     */
    public static boolean involuntary(ServerPlayer player, net.minecraft.util.RandomSource random) {
        MutagenData.Gene gene = MutagenPlayer.of(player).primary();
        Strain strain = gene == null ? null : Strains.get(gene.strainId());
        if (strain == null) {
            return false;
        }
        Stage stage = gene.stage();
        java.util.List<Integer> ready = new java.util.ArrayList<>();
        for (int i = 0; i < strain.abilities().size(); i++) {
            Ability ability = strain.abilities().get(i);
            if (!ability.apex() && stage.atLeast(ability.minStage()) && ability.requirement().test(player)
                    && remaining(player, strain, i) <= 0) {
                ready.add(i);
            }
        }
        if (ready.isEmpty()) {
            return false;
        }
        int index = ready.get(random.nextInt(ready.size()));
        Ability ability = strain.abilities().get(index);
        if (!ability.activate(player, stage)) {
            return false;
        }
        int cooldown = net.krona.mutagen.stability.StabilityLogic.cooldown(player, ability.cooldown());
        long when = player.level().getGameTime() + cooldown;
        MutagenPlayer.of(player).putCooldown(new MutagenData.Cooldown(strain.id(), index, when, cooldown));
        MutagenNetwork.sendAbilityUsed(player, new AbilityUsedPayload(strain.id(), index, when, cooldown));
        return true;
    }

    /**
     * Restore active cooldowns on join, including those for the player's other strains. They survive
     * reconnects and server restarts.
     */
    public static void syncCooldowns(ServerPlayer player) {
        long now = player.level().getGameTime();
        MutagenData data = MutagenPlayer.of(player);
        data.pruneCooldowns(now);
        for (MutagenData.Cooldown cooldown : data.cooldowns()) {
            MutagenNetwork.sendAbilityUsed(player, new AbilityUsedPayload(cooldown.strain(), cooldown.index(),
                    cooldown.ready(), cooldown.duration()));
        }
    }

    /** Translation key for the refusal reason, or null if the ability is allowed. */
    @Nullable
    private static String refuse(ServerPlayer player, Strain strain, Ability ability, Stage stage, int index) {
        if (!player.isAlive() || player.isSpectator()) return "mutagen.ability.unavailable";
        if (!ability.requirement().test(player)) return ability.requirement().key();
        if (!stage.atLeast(ability.minStage())) {
            return "mutagen.ability.too_early";
        }
        if (ability.apex()) {
            float research = MutagenKnowledge.get(player.server).research(player.getUUID(), strain.id());
            if (research < Research.MASTERED) {
                return "mutagen.ability.needs_mastery";
            }
        }
        if (remaining(player, strain, index) > 0) {
            return "mutagen.ability.cooling_down";
        }
        if (!canPay(player, ability.cost())) {
            return "mutagen.ability.too_weak";
        }
        return null;
    }

    /** Remaining cooldown in ticks for an ability of the current strain. */
    public static long remaining(ServerPlayer player, int index) {
        MutagenData.Gene gene = MutagenPlayer.of(player).primary();
        Strain strain = gene == null ? null : Strains.get(gene.strainId());
        return strain == null ? 0L : remaining(player, strain, index);
    }

    private static long remaining(ServerPlayer player, Strain strain, int index) {
        MutagenData.Cooldown cooldown = MutagenPlayer.of(player).cooldown(strain.id(), index);
        return cooldown == null ? 0L : cooldown.remaining(player.level().getGameTime());
    }

    private static boolean canPay(ServerPlayer player, Ability.Cost cost) {
        if (cost.isFree() || player.isCreative()) {
            return true;
        }
        FoodData food = player.getFoodData();
        boolean enoughFood = cost.hunger() <= 0.0F
                || AbilityBudget.food(food.getFoodLevel(), food.getSaturationLevel(), cost.hunger()) != null;
        // Keep the player alive when charging a health cost.
        boolean enoughHealth = cost.health() <= 0.0F || AbilityBudget.healthAvailable(player.getHealth(), cost.health());
        return enoughFood && enoughHealth;
    }

    private static void pay(ServerPlayer player, Ability.Cost cost) {
        if (cost.isFree() || player.isCreative()) {
            return;
        }
        if (cost.hunger() > 0.0F) {
            FoodData food = player.getFoodData();
            AbilityBudget.FoodPayment payment = AbilityBudget.food(food.getFoodLevel(), food.getSaturationLevel(), cost.hunger());
            if (payment != null) {
                food.setSaturation(payment.saturation());
                food.setFoodLevel(payment.food());
            }
        }
        if (cost.health() > 0.0F) {
            player.setHealth(AbilityBudget.healthAfter(player.getHealth(), cost.health()));
        }
    }
}
