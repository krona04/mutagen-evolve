package net.krona.mutagen.item;

import dev.architectury.registry.registries.RegistrySupplier;
import net.krona.mutagen.registry.MutagenEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.function.Supplier;

/** A suppressor injects a ten-minute effect that quiets one stability risk (0.3). */
public class SuppressorItem extends Item {
    private final Supplier<RegistrySupplier<MobEffect>> effect;
    private final String name;

    public SuppressorItem(Properties properties, String name, Supplier<RegistrySupplier<MobEffect>> effect) {
        super(properties);
        this.name = name;
        this.effect = effect;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
        }
        player.addEffect(new MobEffectInstance(MutagenEffects.holder(effect.get()), MutagenEffects.DURATION, 0,
                false, true, true));
        player.displayClientMessage(Component.translatable("mutagen.suppressor.applied",
                Component.translatable("effect.mutagen." + name + "_suppression")).withStyle(ChatFormatting.AQUA), true);
        level.playSound(null, player.blockPosition(), SoundEvents.BREWING_STAND_BREW, SoundSource.PLAYERS, 0.7F, 0.8F);
        if (!player.hasInfiniteMaterials()) {
            stack.shrink(1);
        }
        player.getCooldowns().addCooldown(this, 20);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("mutagen.tooltip." + name + "_suppressor").withStyle(ChatFormatting.GRAY));
    }
}
