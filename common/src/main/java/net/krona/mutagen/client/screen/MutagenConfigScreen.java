package net.krona.mutagen.client.screen;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.krona.mutagen.MutagenConfig;
import net.krona.mutagen.MutagenConfig.Kind;
import net.krona.mutagen.MutagenConfig.Option;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-game editor for {@code config/mutagen.json}. Edits go to a working copy; Done copies it into the live
 * config and writes the file, Cancel drops it. In singleplayer the integrated server shares the live config,
 * so gameplay changes apply at once. On a remote server gameplay entries come from the server's own file, so
 * they are shown read-only.
 */
@Environment(EnvType.CLIENT)
public class MutagenConfigScreen extends Screen {
    private static final int ROW = 22;
    private static final int PAD = 6;
    private static final int SIDEBAR = 92;
    private static final int CONTROL = 90;
    private static final int TEXT = 0xFFE6E6E6;
    private static final int MUTED = 0xFF8A8F99;
    private static final int CHANGED = 0xFFFFD866;

    @Nullable
    private final Screen parent;
    private final MutagenConfig working = new MutagenConfig();
    private String section = MutagenConfig.GAMEPLAY;
    private int scroll;

    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private final List<Row> rows = new ArrayList<>();

    private record Row(Option option, int y) {
    }

    public MutagenConfigScreen(@Nullable Screen parent) {
        super(Component.translatable("mutagen.config.title"));
        this.parent = parent;
        for (Option option : MutagenConfig.OPTIONS) {
            option.set(working, option.value(MutagenConfig.get()));
        }
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 20, 420);
        panelHeight = Math.min(height - 20, 260);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        rebuild();
    }

    /** Lay out the sidebar, the visible rows of the current section, and the footer buttons. */
    private void rebuild() {
        clearWidgets();
        rows.clear();
        int y = top + 22;
        for (String name : MutagenConfig.SECTIONS) {
            Button button = Button.builder(Component.translatable("mutagen.config.section." + name), b -> {
                section = name;
                scroll = 0;
                rebuild();
            }).bounds(left + PAD, y, SIDEBAR - PAD, 20).build();
            button.active = !name.equals(section);
            addRenderableWidget(button);
            y += 24;
        }

        List<Option> options = sectionOptions();
        scroll = Math.max(0, Math.min(scroll, options.size() - visibleRows()));
        int controlX = left + panelWidth - PAD - 20 - 2 - CONTROL;
        boolean locked = locked(section);
        for (int i = scroll; i < options.size() && i < scroll + visibleRows(); i++) {
            Option option = options.get(i);
            int rowY = top + 22 + (i - scroll) * ROW;
            rows.add(new Row(option, rowY));
            addControl(option, controlX, rowY, locked);
            Button reset = Button.builder(Component.literal("↺"), b -> {
                option.set(working, option.defaultValue());
                rebuild();
            }).bounds(controlX + CONTROL + 2, rowY, 20, 20)
                    .tooltip(Tooltip.create(Component.translatable("mutagen.config.reset"))).build();
            reset.active = !locked && !option.value(working).equals(option.defaultValue());
            addRenderableWidget(reset);
        }

        int buttonsY = top + panelHeight - 26;
        int buttonWidth = 90;
        int right = left + panelWidth - PAD;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> saveAndClose())
                .bounds(right - buttonWidth, buttonsY, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(right - buttonWidth * 2 - 4, buttonsY, buttonWidth, 20).build());
    }

    private void addControl(Option option, int x, int y, boolean locked) {
        Tooltip tooltip = Tooltip.create(describe(option));
        if (option.kind() == Kind.NUMBER || option.kind() == Kind.INTEGER) {
            EditBox box = new EditBox(font, x + 1, y + 1, CONTROL - 2, 18, name(option));
            box.setMaxLength(8);
            box.setValue(format(option, option.value(working)));
            box.setFilter(text -> text.matches("[0-9]*([.,][0-9]*)?"));
            box.setResponder(text -> {
                Double value = parse(text);
                boolean valid = value != null && value >= option.min() && value <= option.max()
                        && (option.kind() != Kind.INTEGER || value == Math.rint(value));
                box.setTextColor(valid ? 0xFFE0E0E0 : 0xFFFF6060);
                if (valid) {
                    option.set(working, value);
                }
            });
            box.setTooltip(tooltip);
            box.setEditable(!locked);
            box.active = !locked;
            addRenderableWidget(box);
            return;
        }
        Button button = Button.builder(valueText(option), b -> {
            if (option.kind() == Kind.TOGGLE) {
                option.set(working, !(Boolean) option.value(working));
            } else {
                List<String> choices = option.choices();
                int next = (choices.indexOf((String) option.value(working)) + 1) % choices.size();
                option.set(working, choices.get(next));
            }
            rebuild();
        }).bounds(x, y, CONTROL, 20).tooltip(tooltip).build();
        button.active = !locked;
        addRenderableWidget(button);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        int labelX = left + SIDEBAR + PAD + 2;
        int labelWidth = left + panelWidth - PAD - 22 - CONTROL - 6 - labelX;
        Option hovered = null;
        for (Row row : rows) {
            Option option = row.option();
            boolean changed = !option.value(working).equals(option.value(MutagenConfig.get()));
            Component name = name(option);
            String shown = font.plainSubstrByWidth(name.getString(), labelWidth);
            graphics.drawString(font, shown, labelX, row.y() + 6, changed ? CHANGED : TEXT, false);
            if (mouseX >= labelX && mouseX < labelX + labelWidth && mouseY >= row.y() && mouseY < row.y() + 20) {
                hovered = option;
            }
        }

        List<Option> options = sectionOptions();
        if (options.size() > visibleRows()) {
            int trackTop = top + 22;
            int trackHeight = visibleRows() * ROW - 2;
            int thumb = Math.max(10, trackHeight * visibleRows() / options.size());
            int thumbY = trackTop + (trackHeight - thumb) * scroll / Math.max(1, options.size() - visibleRows());
            int x = left + panelWidth - 3;
            graphics.fill(x, trackTop, x + 2, trackTop + trackHeight, 0xFF20282C);
            graphics.fill(x, thumbY, x + 2, thumbY + thumb, 0xFF6A7A82);
        }

        Component status = locked(section) ? Component.translatable("mutagen.config.server_locked")
                : Component.translatable("mutagen.config.hint");
        String statusText = font.plainSubstrByWidth(status.getString(), panelWidth - 2 * 90 - 4 - PAD * 3);
        graphics.drawString(font, statusText, left + PAD + 2, top + panelHeight - 20, MUTED, false);

        if (hovered != null) {
            graphics.renderTooltip(font, font.split(describe(hovered), 240), mouseX, mouseY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE0101418);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF3A4A52);
        graphics.drawString(font, title, left + PAD + 2, top + 7, 0xFFFFFFFF, true);
        int dividerX = left + SIDEBAR + PAD / 2;
        graphics.fill(dividerX, top + 20, dividerX + 1, top + panelHeight - 32, 0xFF3A4A52);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int before = scroll;
        scroll -= (int) Math.signum(scrollY);
        scroll = Math.max(0, Math.min(scroll, sectionOptions().size() - visibleRows()));
        if (scroll != before) {
            rebuild();
        }
        return true;
    }

    private void saveAndClose() {
        MutagenConfig live = MutagenConfig.get();
        for (Option option : MutagenConfig.OPTIONS) {
            if (!locked(option.section())) {
                option.set(live, option.value(working));
            }
        }
        MutagenConfig.save();
        onClose();
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    private List<Option> sectionOptions() {
        return MutagenConfig.OPTIONS.stream().filter(option -> option.section().equals(section)).toList();
    }

    private int visibleRows() {
        return Math.max(1, (panelHeight - 22 - 34) / ROW);
    }

    /** Gameplay is decided by the server; on a remote one the local file has no effect. */
    private static boolean locked(String section) {
        Minecraft minecraft = Minecraft.getInstance();
        return MutagenConfig.GAMEPLAY.equals(section) && minecraft.getConnection() != null
                && !minecraft.hasSingleplayerServer();
    }

    private static Component name(Option option) {
        return Component.translatable("mutagen.config.option." + option.key());
    }

    private Component valueText(Option option) {
        Object value = option.value(working);
        if (option.kind() == Kind.TOGGLE) {
            return ((Boolean) value ? CommonComponents.OPTION_ON.copy().withStyle(ChatFormatting.GREEN)
                    : CommonComponents.OPTION_OFF.copy().withStyle(ChatFormatting.RED));
        }
        if (option.kind() == Kind.CHOICE) {
            return Component.translatable("mutagen.config.choice." + value);
        }
        return Component.literal(format(option, value));
    }

    /** Tooltip: the description, then default, range and restart notes in gray. */
    private Component describe(Option option) {
        MutableComponent text = Component.translatable("mutagen.config.option." + option.key() + ".tooltip");
        Object def = option.defaultValue();
        Component defText = option.kind() == Kind.TOGGLE
                ? ((Boolean) def ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF)
                : option.kind() == Kind.CHOICE ? Component.translatable("mutagen.config.choice." + def)
                : Component.literal(format(option, def));
        text.append("\n\n").append(Component.translatable("mutagen.config.default", defText)
                .withStyle(ChatFormatting.GRAY));
        if (option.kind() == Kind.NUMBER || option.kind() == Kind.INTEGER) {
            text.append("\n").append(Component.translatable("mutagen.config.range",
                    format(option, option.min()), format(option, option.max())).withStyle(ChatFormatting.GRAY));
        }
        if (option.restart()) {
            text.append("\n").append(Component.translatable("mutagen.config.restart")
                    .withStyle(ChatFormatting.GOLD));
        }
        return text;
    }

    private static String format(Option option, Object value) {
        double number = ((Number) value).doubleValue();
        if (option.kind() == Kind.INTEGER) {
            return Integer.toString((int) Math.round(number));
        }
        // Floats carry noise (0.05F → 0.0500000007); round to what a person typed.
        String text = String.format(Locale.ROOT, "%.3f", number).replaceAll("0+$", "");
        return text.endsWith(".") ? text + "0" : text;
    }

    @Nullable
    private static Double parse(String text) {
        if (text.isEmpty() || text.equals(".") || text.equals(",")) {
            return null;
        }
        try {
            return Double.parseDouble(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
