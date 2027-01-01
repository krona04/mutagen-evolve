import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.krona.mutagen.data.MutagenData;
import net.krona.mutagen.stability.Stability;
import net.krona.mutagen.stability.Stability.Condition;
import net.krona.mutagen.strain.Temperament;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Rules of the 0.3 stability scale, its save format, and the temperament of every built-in strain. */
public final class StabilityCheck {
    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var out = System.out;
        var err = System.err;
        try {
            Bootstrap.bootStrap();
        } finally {
            System.setOut(out);
            System.setErr(err);
        }

        // Thresholds from docs/DESIGN.md: 100–70 normal, 69–40 tremor, 39–15 flares, 14–1 critical, 0 breakdown.
        Object[][] scale = {{100F, Condition.NORMAL}, {70F, Condition.NORMAL}, {69.9F, Condition.TREMOR},
                {40F, Condition.TREMOR}, {39.9F, Condition.FLARES}, {15F, Condition.FLARES},
                {14.9F, Condition.CRITICAL}, {0.5F, Condition.CRITICAL}, {0F, Condition.BREAKDOWN}};
        for (Object[] row : scale) {
            check(Condition.of((Float) row[0]) == row[1], "condition at " + row[0]);
        }
        check(Condition.BREAKDOWN.atLeast(Condition.CRITICAL) && !Condition.TREMOR.atLeast(Condition.FLARES),
                "conditions are ordered");

        check(Stability.doseLoss(false, 100F) == 0F, "clean, spaced dose is free");
        check(Stability.doseLoss(true, 100F) == 10F, "overdose costs 10");
        check(Stability.doseLoss(false, 40F) == 5F, "dirty serum costs 5");
        check(Stability.doseLoss(true, 40F) == 15F, "both add up");
        Temperament calm = new Temperament(0.5F, 1.5F, Optional.empty(), List.of());
        Temperament wild = new Temperament(2.0F, 0.5F, Optional.empty(), List.of());
        check(Stability.loss(10F, calm, 1F) == 5F && Stability.loss(10F, wild, 1F) == 20F, "temperament scales losses");
        check(Stability.loss(10F, Temperament.DEFAULT, 0F) == 0F, "config 0 turns losses off");

        check(Stability.recoveryPerSecond(true, true, true, Temperament.DEFAULT) == 0F, "absorbing body does not recover");
        float rest = Stability.recoveryPerSecond(true, false, false, Temperament.DEFAULT);
        float home = Stability.recoveryPerSecond(true, false, true, Temperament.DEFAULT);
        check(Math.abs(rest * 60 - 0.5F) < 1e-5 && Math.abs(home * 60 - 2.5F) < 1e-5, "rest and home recovery");
        check(Stability.recoveryPerSecond(false, false, false, Temperament.DEFAULT) * 60 == Stability.CLEAN_PER_MINUTE,
                "clean body settles fast");
        check(Stability.recoveryPerSecond(true, false, false, calm) > rest, "temperament speeds recovery");
        // From the floor of flares a resting body climbs back to normal in under an hour of play.
        check((70F - 39F) / (rest * 60) <= 62F, "recovery pace from flares to normal");

        int lo = Stability.breakdownSeconds(new Temperament(0.1F, 1F, Optional.empty(), List.of()));
        int hi = Stability.breakdownSeconds(new Temperament(5F, 1F, Optional.empty(), List.of()));
        check(lo == 30 && hi == 60, "breakdown lasts 30–60 s");
        check(Stability.breakdownSeconds(calm) <= Stability.breakdownSeconds(Temperament.DEFAULT)
                && Stability.breakdownSeconds(Temperament.DEFAULT) <= Stability.breakdownSeconds(wild),
                "wilder strains rage longer");
        check(Stability.flareChance(Condition.NORMAL) == 0F && Stability.flareChance(Condition.TREMOR) == 0F
                && Stability.flareChance(Condition.CRITICAL) == 2 * Stability.flareChance(Condition.FLARES),
                "flares only from 39 down, twice as often when critical");

        // Save format: stability, breakdown, trauma and a flare survive; old saves start calm.
        MutagenData data = new MutagenData();
        data.getOrCreate(ResourceLocation.parse("mutagen:zombie")).setProgress(50F);
        data.setStability(23.5F);
        data.setBreakdown(400);
        data.setTraumaUntil(123456L);
        data.setFlare(new MutagenData.Flare(ResourceLocation.parse("mutagen:blaze"), 2, 999L));
        MutagenData back = new MutagenData();
        back.load(data.save());
        check(back.stability() == 23.5F && back.breakdown() == 400 && back.traumaUntil() == 123456L,
                "stability state round-trips");
        check(back.flare() != null && back.flare().strain().getPath().equals("blaze") && back.flare().trait() == 2
                && back.flare().until() == 999L, "flare round-trips");
        CompoundTag old = data.save();
        old.remove("Stability");
        MutagenData legacy = new MutagenData();
        legacy.load(old);
        check(legacy.stability() == Stability.MAX && legacy.breakdown() == 0 && legacy.flare() == null,
                "pre-0.3 save starts calm");
        data.setStability(140F);
        check(data.stability() == Stability.MAX, "stability is clamped");
        MutagenData copy = new MutagenData();
        copy.copyFrom(back);
        check(copy.stability() == 23.5F && copy.traumaUntil() == 123456L, "respawn copies stability");

        // Every built-in strain declares a temperament, and all three kinds are represented.
        Map<Temperament.Kind, Integer> kinds = new EnumMap<>(Temperament.Kind.class);
        java.util.Set<net.krona.mutagen.stability.Outburst.Type> types =
                java.util.EnumSet.noneOf(net.krona.mutagen.stability.Outburst.Type.class);
        Path strains = Path.of("common/src/main/resources/data/mutagen/mutagen/strains");
        try (var files = Files.list(strains)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                String id = file.getFileName().toString().replace(".json", "");
                check(json.has("stability"), id + " declares stability");
                Temperament t = Temperament.CODEC.parse(JsonOps.INSTANCE, json.get("stability")).getOrThrow();
                check(!t.breakdown().isEmpty(), id + " has a breakdown of its own");
                check(!t.outbursts().isEmpty(), id + " lashes out in its own way");
                for (var outburst : t.outbursts()) {
                    types.add(outburst.type());
                    check(outburst.type() != net.krona.mutagen.stability.Outburst.Type.AURA || outburst.effect().isPresent(),
                            id + " aura names its effect");
                }
                kinds.merge(t.kind(), 1, Integer::sum);
            }
        }
        for (Temperament.Kind kind : Temperament.Kind.values()) {
            check(kinds.getOrDefault(kind, 0) >= 3, "at least three " + kind + " strains: " + kinds);
        }
        check(types.size() == net.krona.mutagen.stability.Outburst.Type.values().length,
                "every outburst type is used by some strain: " + types);
        check(Temperament.DEFAULT.rampage() == net.krona.mutagen.stability.Outburst.GENERIC
                && Temperament.DEFAULT.setback() == Stability.BREAKDOWN_SETBACK && Temperament.DEFAULT.trauma(),
                "a strain without outbursts breaks down the generic way");
        Temperament mild = Temperament.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"setback\":0,\"trauma\":false,\"outbursts\":[{\"type\":\"teleport\",\"radius\":12}]}")).getOrThrow();
        check(mild.setback() == 0F && !mild.trauma() && mild.outbursts().get(0).radius() == 12F
                && mild.outbursts().get(0).chance() == 0.25F, "setback, trauma and outburst defaults parse");
        check(Temperament.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"outbursts\":[{\"type\":\"sneeze\"}]}")).error().isPresent(), "unknown outburst is rejected");
        check(Temperament.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{}")).getOrThrow()
                .equals(Temperament.DEFAULT), "empty stability block is the default");
        check(Temperament.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"home\":\"lava\"}")).error().isPresent(), "unknown home is rejected");

        // Med capsule: its block files, recipe and every string in every language.
        Path assets = Path.of("common/src/main/resources/assets/mutagen");
        Path data2 = Path.of("common/src/main/resources/data");
        for (Path file : List.of(assets.resolve("blockstates/med_capsule.json"),
                assets.resolve("models/block/med_capsule.json"), assets.resolve("models/block/med_capsule_on.json"),
                assets.resolve("models/item/med_capsule.json"), assets.resolve("textures/block/med_capsule_front.png"),
                assets.resolve("textures/block/med_capsule_front_on.png"),
                assets.resolve("textures/gui/container/med_capsule.png"),
                data2.resolve("mutagen/loot_table/blocks/med_capsule.json"), data2.resolve("mutagen/recipe/med_capsule.json"))) {
            check(Files.isRegularFile(file), "exists: " + file);
        }
        for (String kind : List.of("flare", "breakdown", "overdose")) {
            check(Files.isRegularFile(assets.resolve("models/item/" + kind + "_suppressor.json"))
                    && Files.isRegularFile(assets.resolve("textures/item/" + kind + "_suppressor.png"))
                    && Files.isRegularFile(assets.resolve("textures/mob_effect/" + kind + "_suppression.png"))
                    && Files.isRegularFile(data2.resolve("mutagen/recipe/" + kind + "_suppressor.json")),
                    kind + " suppressor files");
        }
        JsonObject recipe = JsonParser.parseString(Files.readString(data2.resolve("mutagen/recipe/med_capsule.json")))
                .getAsJsonObject();
        check(recipe.getAsJsonObject("result").get("id").getAsString().equals("mutagen:med_capsule"), "capsule recipe");
        check(Files.readString(data2.resolve("minecraft/tags/block/mineable/pickaxe.json")).contains("mutagen:med_capsule"),
                "capsule is mined with a pickaxe");
        JsonObject english = JsonParser.parseString(Files.readString(assets.resolve("lang/en_us.json"))).getAsJsonObject();
        List<String> keys = english.keySet().stream().filter(key -> key.contains("med_capsule")
                || key.contains("suppress")
                || key.startsWith("mutagen.stability.") || key.startsWith("mutagen.temperament.")
                || key.startsWith("mutagen.hud.") || key.startsWith("mutagen.gene_tree.temperament")).toList();
        check(keys.size() >= 60, "stability and capsule strings: " + keys.size());
        try (var langs = Files.list(assets.resolve("lang"))) {
            for (Path file : langs.toList()) {
                JsonObject lang = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                for (String key : keys) {
                    check(lang.has(key) && !lang.get(key).getAsString().isBlank(), file.getFileName() + " " + key);
                    String value = lang.has(key) ? lang.get(key).getAsString() : "";
                    int plain = value.replace("%%", "").replaceAll("%(\\d\\$)?s", "").indexOf('%');
                    check(plain < 0, file.getFileName() + " stray % in " + key);
                }
            }
        }

        if (failures > 0) {
            throw new AssertionError(failures + " of " + checks + " stability checks failed");
        }
        System.out.println("Stability checks passed: " + checks);
    }

    private static void check(boolean ok, String name) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + name);
        }
    }
}
