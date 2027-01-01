package net.krona.mutagen.client.screen;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.krona.mutagen.Mutagen;
import net.krona.mutagen.block.MedCapsuleBlockEntity;
import net.krona.mutagen.client.ClientStability;
import net.krona.mutagen.data.MutagenPlayer;
import net.krona.mutagen.menu.MedCapsuleMenu;
import net.krona.mutagen.stability.Stability;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/**
 * Reagent and antimutagen on the left; on the right the patient's stability and the session buttons.
 */
@Environment(EnvType.CLIENT)
public class MedCapsuleScreen extends MachineScreen<MedCapsuleMenu> {
    private static final ResourceLocation TEXTURE = Mutagen.id("textures/gui/container/med_capsule.png");
    private static final int PANEL_X = 88;
    private static final int PANEL_Y = 19;
    private static final int PANEL_WIDTH = 78;

    private Button stabilize;
    private Button reset;
    private Button cancel;

    public MedCapsuleScreen(MedCapsuleMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, TEXTURE);
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos + PANEL_X;
        int y = topPos + PANEL_Y + 20;
        stabilize = addRenderableWidget(Button.builder(Component.translatable("mutagen.med_capsule.stabilize"),
                button -> press(MedCapsuleBlockEntity.MODE_STABILIZE)).bounds(x, y, PANEL_WIDTH, 13).build());
        reset = addRenderableWidget(Button.builder(Component.translatable("mutagen.med_capsule.reset"),
                button -> press(MedCapsuleBlockEntity.MODE_RESET)).bounds(x, y + 15, PANEL_WIDTH, 13).build());
        cancel = addRenderableWidget(Button.builder(Component.translatable("mutagen.med_capsule.cancel"),
                button -> press(MedCapsuleBlockEntity.BUTTON_CANCEL)).bounds(x, y + 15, PANEL_WIDTH, 13).build());
        stabilize.setTooltip(Tooltip.create(Component.translatable("mutagen.med_capsule.stabilize.tooltip",
                (int) MedCapsuleBlockEntity.STABILIZE_AMOUNT, MedCapsuleBlockEntity.STABILIZE_TICKS / 20)));
        reset.setTooltip(Tooltip.create(Component.translatable("mutagen.med_capsule.reset.tooltip",
                MedCapsuleBlockEntity.RESET_SERUMS, MedCapsuleBlockEntity.RESET_TICKS / 20,
                (int) MedCapsuleBlockEntity.AFTER_RESET)));
        updateButtons();
    }

    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private void updateButtons() {
        boolean idle = menu.mode() == MedCapsuleBlockEntity.MODE_IDLE;
        boolean infected = minecraft != null && minecraft.player != null
                && MutagenPlayer.of(minecraft.player).primary() != null;
        stabilize.visible = idle;
        reset.visible = idle;
        cancel.visible = !idle;
        stabilize.active = MedCapsuleBlockEntity.stocked(MedCapsuleBlockEntity.MODE_STABILIZE, menu.reagent(),
                menu.antimutagen());
        reset.active = infected && MedCapsuleBlockEntity.stocked(MedCapsuleBlockEntity.MODE_RESET, menu.reagent(),
                menu.antimutagen());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateButtons();
    }

    @Override
    protected boolean usesFuel() {
        return false;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.blit(TEXTURE, x, y, 0, 0, imageWidth, imageHeight);
        if (menu.mode() != MedCapsuleBlockEntity.MODE_IDLE) {
            int arrow = Math.round(24.0F * menu.progress() / menu.maxProgress());
            graphics.blit(TEXTURE, x + 58, y + 34, 176, 0, arrow, 17);
        }

        int px = x + PANEL_X;
        int py = y + PANEL_Y;
        int mode = menu.mode();
        if (mode == MedCapsuleBlockEntity.MODE_IDLE) {
            Stability.Condition condition = ClientStability.condition();
            graphics.drawString(font, font.plainSubstrByWidth(Component.translatable("mutagen.command.stability",
                    String.format("%.0f", ClientStability.stability())).getString(), PANEL_WIDTH), px, py,
                    0xFFFFFFFF, true);
            graphics.drawString(font, font.plainSubstrByWidth(Component.translatable(condition.key()).getString(),
                    PANEL_WIDTH), px, py + 10, 0xFFB8C0CC, false);
        } else {
            Component name = Component.translatable(mode == MedCapsuleBlockEntity.MODE_RESET
                    ? "mutagen.med_capsule.reset" : "mutagen.med_capsule.stabilize");
            int seconds = Math.max(0, (menu.maxProgress() - menu.progress()) / 20);
            graphics.drawString(font, font.plainSubstrByWidth(name.getString(), PANEL_WIDTH), px, py,
                    0xFF7FE0C8, true);
            graphics.drawString(font, String.format("%d:%02d", seconds / 60, seconds % 60), px, py + 10,
                    0xFFFFFFFF, false);
        }
    }
}
