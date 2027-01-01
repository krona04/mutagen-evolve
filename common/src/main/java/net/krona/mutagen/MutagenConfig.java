package net.krona.mutagen;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.architectury.platform.Platform;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Mod settings in {@code config/mutagen.json}. The file is written with an English comment above every
 * entry; Gson reads it leniently, so the comments survive hand edits. {@link #OPTIONS} describes every
 * entry once and drives both the file comments and the in-game settings screen.
 */
public final class MutagenConfig {
    public static final String SCOPE_WORLD = "world";
    public static final String SCOPE_PLAYER = "player";

    public static final String GAMEPLAY = "gameplay";
    public static final String VISUALS = "visuals";
    public static final String INTERFACE = "interface";
    public static final List<String> SECTIONS = List.of(GAMEPLAY, VISUALS, INTERFACE);

    private static final Gson GSON = new GsonBuilder().setLenient().create();
    private static MutagenConfig instance;

    /** Multiplier for absorption and decay rates. */
    public float transformationSpeed = 1.0F;
    /** Progress added by a single dose of 100% pure serum. */
    public float doseStrength = 20.0F;
    /** Stability scale, flares and breakdowns (0.3). */
    public boolean stability = true;
    /** Multiplier for every stability loss. */
    public float stabilityLoss = 1.0F;
    /** Humanity penalties, including restrictions on wearing armor. */
    public boolean humanityPenalties = true;
    /** Whether undead strains burn in sunlight. */
    public boolean sunlightBurn = true;
    /** Mutation indicator in the HUD. */
    public boolean hud = true;
    /** HUD indicator corner. Chat overlaps the bottom-left corner, so it is not the default. */
    public String hudCorner = "top_left";
    /** Replace the player model in full form. Disable if a skin mod conflicts with it. */
    public boolean fullFormRender = true;
    /** Number of genes the body can carry. Chimeras are planned for 0.5. */
    public int maxGenes = 1;
    /** Research scope: shared across the world or kept per player. */
    public String knowledgeScope = SCOPE_WORLD;
    /** Multiplier for research gained per sequencer run. */
    public float researchSpeed = 1.0F;
    /** Minimum genome purity for two vials per synthesis. 101 disables the extra vial. */
    public float doubleSerumPurity = 85.0F;
    /** Render creature parts on the player during hybrid stages III–IV. */
    public boolean hybridRender = true;
    /** Change body proportions and posture as the infection progresses. */
    public boolean bodyMorph = true;
    /** Animate convulsions on stage changes and involuntary twitches from stage III. */
    public boolean bodyMotion = true;
    /** Use Pehkui when installed to adjust the hitbox, eye height, reach, and inertia. */
    public boolean pehkuiIntegration = true;
    /** Creature vision from stage IV. Press N in-game to toggle it. */
    public boolean mobVision = false;
    /** Check CurseForge once per launch and announce available updates in chat. */
    public boolean checkForUpdates = true;
    /** Welcome message on the first visit and a Ko-fi line on later visits. */
    public boolean showSupportMessage = true;

    public enum Kind { NUMBER, INTEGER, TOGGLE, CHOICE }

    /**
     * One config entry: the field it maps to, its section and limits, and the English comment written to
     * the file. {@code restart} marks entries read only once per launch.
     */
    public record Option(String key, String section, Kind kind, double min, double max, double step,
                         List<String> choices, boolean restart, String comment) {
        public Object value(MutagenConfig config) {
            try {
                return field().get(config);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        public Object defaultValue() {
            return value(new MutagenConfig());
        }

        public void set(MutagenConfig config, Object value) {
            try {
                Field field = field();
                switch (kind) {
                    case NUMBER -> field.setFloat(config, (float) clamp(((Number) value).doubleValue()));
                    case INTEGER -> field.setInt(config, (int) Math.round(clamp(((Number) value).doubleValue())));
                    case TOGGLE -> field.setBoolean(config, (Boolean) value);
                    case CHOICE -> field.set(config, choices.contains(value) ? value : defaultValue());
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        public double clamp(double value) {
            return Double.isNaN(value) ? ((Number) defaultValue()).doubleValue() : Math.max(min, Math.min(max, value));
        }

        private Field field() throws NoSuchFieldException {
            return MutagenConfig.class.getField(key);
        }

        /** Default, range or choices, as written under the description in the file. */
        String limits() {
            String def = "Default: " + literal(defaultValue()) + ".";
            return switch (kind) {
                case NUMBER -> def + " Range: " + decimal(min) + " to " + decimal(max) + ".";
                case INTEGER -> def + " Range: " + (int) min + " to " + (int) max + " (whole numbers).";
                case TOGGLE -> def + " Values: true or false.";
                case CHOICE -> def + " Values: " + String.join(", ", choices.stream().map(c -> "\"" + c + "\"").toList()) + ".";
            } + (restart ? " Takes effect after a game restart." : "");
        }
    }

    private static Option number(String key, String section, double min, double max, double step, String comment) {
        return new Option(key, section, Kind.NUMBER, min, max, step, List.of(), false, comment);
    }

    private static Option toggle(String key, String section, String comment) {
        return new Option(key, section, Kind.TOGGLE, 0, 1, 1, List.of(), false, comment);
    }

    public static final List<Option> OPTIONS = List.of(
            number("transformationSpeed", GAMEPLAY, 0.05, 20, 0.05,
                    "Multiplier for how fast serum is absorbed and how fast the mutation decays without doses. 2.0 makes transformations twice as fast."),
            number("doseStrength", GAMEPLAY, 0.5, 100, 0.5,
                    "Absorption reserve added by one injection of 100% pure serum, in percent of a full transformation. Less pure serum adds proportionally less."),
            toggle("stability", GAMEPLAY,
                    "Stability scale: doses on top of an unabsorbed reserve, dirty serum, antimutagen and death in form wear the body down. Low stability brings tremor, flares and finally a breakdown. false keeps the body always stable."),
            number("stabilityLoss", GAMEPLAY, 0, 5, 0.05,
                    "Multiplier for every stability loss. 0.5 halves them, 0 turns losses off while keeping the scale. Strains multiply it further by their temperament."),
            toggle("humanityPenalties", GAMEPLAY,
                    "Humanity penalties of advanced stages: armor, tools and crafting become unavailable as the body changes. false keeps the creature's abilities without these restrictions."),
            toggle("sunlightBurn", GAMEPLAY,
                    "Whether undead strains (zombie, skeleton and their varieties) set the player on fire in daylight."),
            new Option("maxGenes", GAMEPLAY, Kind.INTEGER, 1, 5, 1, List.of(), false,
                    "How many strains one body can carry at the same time. Values above 1 allow injecting a second strain without curing the first one."),
            new Option("knowledgeScope", GAMEPLAY, Kind.CHOICE, 0, 0, 0, List.of(SCOPE_WORLD, SCOPE_PLAYER), false,
                    "Who owns genome research. \"world\": research is shared by every player in the world. \"player\": each player researches on their own."),
            number("researchSpeed", GAMEPLAY, 0.05, 20, 0.05,
                    "Multiplier for genome research gained per sequencer run. 2.0 halves the number of samples needed."),
            number("doubleSerumPurity", GAMEPLAY, 0, 101, 1,
                    "Minimum genome purity, in percent, at which the synthesizer makes two vials instead of one. 101 turns the second vial off."),
            new Option("pehkuiIntegration", GAMEPLAY, Kind.TOGGLE, 0, 1, 1, List.of(), true,
                    "When Pehkui is installed, use it to change the hitbox, eye height, reach and inertia of the transformed body. Without Pehkui Mutagen scales the body itself."),
            toggle("fullFormRender", VISUALS,
                    "Draw the creature instead of the player model at full transformation. Turn off if a skin or player-model mod conflicts with it."),
            toggle("hybridRender", VISUALS,
                    "Draw creature parts (heads, limbs, shells) on the player during hybrid stages III and IV. Turn off if a model mod conflicts with them."),
            toggle("bodyMorph", VISUALS,
                    "Gradually change the player's body proportions, posture and skin as the infection progresses."),
            toggle("bodyMotion", VISUALS,
                    "Animate convulsions when the stage changes and involuntary twitches from stage III."),
            toggle("mobVision", VISUALS,
                    "Creature vision from stage IV: a creeper's green tint, a spider's eight eyes, a blaze's heat vision and so on. Can also be toggled in game with the N key."),
            toggle("hud", INTERFACE,
                    "Show the mutation indicator (stage, absorption reserve, ability cooldowns) on screen."),
            new Option("hudCorner", INTERFACE, Kind.CHOICE, 0, 0, 0,
                    List.of("top_left", "top_right", "bottom_right", "bottom_left"), false,
                    "Screen corner for the mutation indicator. Chat covers the bottom-left corner."),
            toggle("checkForUpdates", INTERFACE,
                    "Check CurseForge once per launch for a newer Mutagen version and mention it in chat."),
            toggle("showSupportMessage", INTERFACE,
                    "Show a welcome message the first time you join a world, and a short line about supporting the mod on Ko-fi on later visits."));

    public static MutagenConfig get() {
        if (instance == null) {
            instance = new MutagenConfig();
        }
        return instance;
    }

    public static void load() {
        Path path = configPath();
        if (Files.exists(path)) {
            try {
                instance = read(Files.readString(path));
            } catch (Exception e) {
                instance = new MutagenConfig();
            }
        }
        if (instance == null) {
            instance = new MutagenConfig();
        }
        save();
    }

    /**
     * Read a config file, comments included. Missing entries keep their defaults, numbers are clamped to
     * their range and unknown choices fall back to the default.
     */
    public static MutagenConfig read(String text) {
        MutagenConfig config = GSON.fromJson(text, MutagenConfig.class);
        if (config == null) {
            config = new MutagenConfig();
        }
        config.sanitize();
        return config;
    }

    public static void save() {
        try {
            Path path = configPath();
            Files.createDirectories(path.getParent());
            Files.writeString(path, get().write());
        } catch (IOException ignored) {
            // Use defaults if the config cannot be saved.
        }
    }

    /** The file text: a header, then every entry under its section with a comment above it. */
    public String write() {
        StringBuilder out = new StringBuilder();
        out.append("// Mutagen settings.\n")
                .append("// Lines starting with // are comments and are ignored. Every entry lists its default value and the allowed\n")
                .append("// range or values; out-of-range numbers are clamped and unknown values fall back to the default.\n")
                .append("// You can also change these in game: Mods > Mutagen > Configure (Mod Menu on Fabric), or the gear button\n")
                .append("// in the Gene Tree. Gameplay entries on a dedicated server are read from the server's own copy of this file.\n")
                .append("{\n");
        int index = 0;
        for (String section : SECTIONS) {
            out.append("  // ===== ").append(section.substring(0, 1).toUpperCase(Locale.ROOT)).append(section.substring(1))
                    .append(" =====\n\n");
            for (Option option : OPTIONS) {
                if (!option.section().equals(section)) {
                    continue;
                }
                for (String line : wrap(option.comment(), 100)) {
                    out.append("  // ").append(line).append('\n');
                }
                out.append("  // ").append(option.limits()).append('\n');
                out.append("  \"").append(option.key()).append("\": ").append(literal(option.value(this)));
                out.append(++index < OPTIONS.size() ? ",\n\n" : "\n");
            }
        }
        return out.append("}\n").toString();
    }

    private static String literal(Object value) {
        if (value instanceof Float f) {
            return decimal(f);
        }
        return GSON.toJson(value);
    }

    private static String decimal(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e9 ? String.format(Locale.ROOT, "%.1f", value)
                : String.format(Locale.ROOT, "%s", (float) value);
    }

    private static List<String> wrap(String text, int width) {
        List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        lines.add(line.toString());
        return lines;
    }

    private void sanitize() {
        if (hudCorner != null) {
            hudCorner = hudCorner.toLowerCase(Locale.ROOT);
        }
        for (Option option : OPTIONS) {
            Object value = option.value(this);
            option.set(this, value == null ? option.defaultValue() : value);
        }
    }

    private static Path configPath() {
        return Platform.getConfigFolder().resolve(Mutagen.MOD_ID + ".json");
    }
}
