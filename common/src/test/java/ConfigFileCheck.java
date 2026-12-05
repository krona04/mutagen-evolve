import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.krona.mutagen.MutagenConfig;
import net.krona.mutagen.MutagenConfig.Option;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The commented config file reads back, clamps bad values, documents every entry, and is translated. */
public final class ConfigFileCheck {
    private static int failures;

    public static void main(String[] args) throws Exception {
        MutagenConfig defaults = new MutagenConfig();
        String text = defaults.write();
        System.out.println(text);
        check(text.startsWith("//"), "file starts with a comment header");
        for (Option option : MutagenConfig.OPTIONS) {
            int at = text.indexOf("\"" + option.key() + "\":");
            check(at > 0, option.key() + " is written");
            String before = text.substring(text.lastIndexOf("\n\n", at), at);
            check(before.contains("// Default: "), option.key() + " documents its default");
            check(option.kind() == MutagenConfig.Kind.TOGGLE || before.contains("Range: ") || before.contains("Values: "),
                    option.key() + " documents range or values");
            check(before.lines().filter(l -> l.trim().startsWith("//")).count() >= 2, option.key() + " has a description");
        }

        MutagenConfig changed = new MutagenConfig();
        changed.transformationSpeed = 2.5F;
        changed.maxGenes = 3;
        changed.hudCorner = "bottom_right";
        changed.knowledgeScope = MutagenConfig.SCOPE_PLAYER;
        changed.mobVision = true;
        changed.doubleSerumPurity = 101F;
        MutagenConfig back = MutagenConfig.read(changed.write());
        for (Option option : MutagenConfig.OPTIONS) {
            check(option.value(back).equals(option.value(changed)), option.key() + " round-trips: " + option.value(back));
        }

        MutagenConfig clamped = MutagenConfig.read("""
                // hand edited
                { "transformationSpeed": 500, "doseStrength": -3, "maxGenes": 9, "hudCorner": "MIDDLE",
                  /* block comment */ "knowledgeScope": "galaxy", "HUDCORNER": 1, "researchSpeed": 0.051 }
                """);
        check(clamped.transformationSpeed == 20F, "speed clamped to 20");
        check(clamped.doseStrength == 0.5F, "dose clamped to 0.5");
        check(clamped.maxGenes == 5, "genes clamped to 5");
        check(clamped.hudCorner.equals("top_left"), "bad corner falls back");
        check(clamped.knowledgeScope.equals("world"), "bad scope falls back");
        check(Math.abs(clamped.researchSpeed - 0.051F) < 1e-6, "in-range value kept");
        check(clamped.hud, "missing entry keeps default");
        check(MutagenConfig.read("{ \"hudCorner\": \"Top_Right\" }").hudCorner.equals("top_right"), "corner case-insensitive");
        check(MutagenConfig.read("").transformationSpeed == 1F, "empty file is defaults");

        Path lang = Path.of("common/src/main/resources/assets/mutagen/lang");
        List<Path> files;
        try (var list = Files.list(lang)) {
            files = list.filter(p -> p.toString().endsWith(".json")).toList();
        }
        check(files.size() == 20, "20 languages");
        for (Path file : files) {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            for (Option option : MutagenConfig.OPTIONS) {
                String key = "mutagen.config.option." + option.key();
                check(json.has(key) && json.has(key + ".tooltip"), file.getFileName() + " translates " + option.key());
                for (String choice : option.choices()) {
                    check(json.has("mutagen.config.choice." + choice), file.getFileName() + " translates " + choice);
                }
            }
            for (String section : MutagenConfig.SECTIONS) {
                check(json.has("mutagen.config.section." + section), file.getFileName() + " translates " + section);
            }
            for (String key : List.of("title", "open", "reset", "default", "range", "restart", "server_locked", "hint")) {
                check(json.has("mutagen.config." + key), file.getFileName() + " translates " + key);
            }
        }
        if (failures > 0) {
            throw new AssertionError(failures + " config checks failed");
        }
        System.out.println("Config checks passed");
    }

    private static void check(boolean condition, String name) {
        if (!condition) {
            failures++;
            System.out.println("FAIL: " + name);
        }
    }
}
