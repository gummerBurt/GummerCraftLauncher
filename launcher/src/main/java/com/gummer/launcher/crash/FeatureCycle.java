/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModInfo;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 25.12.2026 (тікет #663, Forge 1.20.1, Jurassic Saga 0.3.1 і Biomes O' Plenty 18.0.0.592): «Feature order cycle found, involved
 * sources: [... biomesoplenty:orchard]», світ не створюється, «Suspected Mods: NONE». Jurassic Saga додає ту саму рослину
 * окремо біомам {@code #minecraft:is_forest} і {@code #forge:is_plains}, а {@code orchard} є в обох тегах, тож рослина
 * потрапляє в біом двічі, і гра не може скласти порядок.
 * <p>
 * Винного видно з самих jar: {@code data/<ns>/(neo)forge/biome_modifier/*.json} і теги біомів. Мод, який двічі додає одне й те
 * саме в названий біом, і є причиною; другий мод це власник біома. Не знайшли - лише пояснення без імені.
 */
final class FeatureCycle {

    private static final Pattern CYCLE = Pattern.compile("Feature order cycle found, involved sources: \\[([^\\n]*)");
    private static final Pattern BIOME = Pattern.compile("worldgen/biome / ([a-z0-9_.\\-]+:[a-z0-9_./\\-]+)\\]");
    private static final String TAGS = "/tags/worldgen/biome/";

    private FeatureCycle() {
    }

    private static final class Adds {
        InstanceMods.Mod mod;
        String name;
        String feature;
        List<String> biomes;
    }

    static CrashAnalyzer.Diagnosis find(Instance instance, String crashText, File source) {
        if (crashText == null) return null;
        // не crashHead: він прибирає вміст дужок, а назви біомів саме там
        Matcher m = CYCLE.matcher(crashText);
        if (!m.find()) return null;
        List<String> biomes = new ArrayList<String>();
        Matcher b = BIOME.matcher(m.group(1));
        while (b.find()) biomes.add(b.group(1));
        Map<String, Set<String>> tags = new HashMap<String, Set<String>>();
        Map<String, String> owners = new HashMap<String, String>();
        List<Adds> adds = new ArrayList<Adds>();
        for (InstanceMods.Mod mod : InstanceMods.list(instance)) {
            if (mod.enabled) read(mod, tags, owners, adds);
        }
        for (String biome : biomes) {
            Map<String, Adds> seen = new HashMap<String, Adds>();
            for (Adds a : adds) {
                if (!in(biome, a.biomes, tags, new HashSet<String>())) continue;
                Adds first = seen.put(a.mod.file + "|" + a.feature, a);
                if (first == null) continue;
                String owner = owners.get(biome.substring(0, biome.indexOf(':')));
                boolean two = owner != null && !owner.equals(a.name);
                CrashAnalyzer.Diagnosis d = new CrashAnalyzer.Diagnosis(two ? "featureCycleTwo" : "featureCycle",
                        a.mod.locked ? CrashAnalyzer.Action.NONE : CrashAnalyzer.Action.DISABLE_MOD, a.name, source,
                        a.mod.locked ? null : a.mod.file, a.name);
                d.depName = owner;
                return d;
            }
        }
        return new CrashAnalyzer.Diagnosis("featureCycleUnknown", CrashAnalyzer.Action.NONE, null, source);
    }

    private static void read(InstanceMods.Mod mod, Map<String, Set<String>> tags, Map<String, String> owners, List<Adds> adds) {
        try (ZipFile z = new ZipFile(mod.file)) {
            ModInfo info = ModInfo.of(mod.file);
            String name = info.name != null ? info.name : mod.file.getName();
            for (String id : info.provides) owners.put(id, name);
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (!n.startsWith("data/") || !n.endsWith(".json")) continue;
                int t = n.indexOf(TAGS);
                boolean modifier = n.contains("/forge/biome_modifier/") || n.contains("/neoforge/biome_modifier/");
                if (t < 0 && !modifier) continue;
                try (InputStream in = z.getInputStream(e)) {
                    JsonNode j = Json.newMapper().readTree(in);
                    if (j == null) continue;
                    if (modifier) {
                        if (!j.path("type").asText().endsWith(":add_features")) continue;
                        for (String f : strings(j.path("features"))) {
                            Adds a = new Adds();
                            a.mod = mod;
                            a.name = name;
                            a.feature = f + "|" + j.path("step").asText();
                            a.biomes = strings(j.path("biomes"));
                            adds.add(a);
                        }
                    } else {
                        String tag = n.substring(5, t) + ":" + n.substring(t + TAGS.length(), n.length() - 5);
                        Set<String> all = tags.get(tag);
                        if (all == null) tags.put(tag, all = new HashSet<String>());
                        all.addAll(strings(j.path("values")));
                    }
                } catch (IOException | RuntimeException bad) {
                    // один зіпсований файл не заважає решті
                }
            }
        } catch (IOException | RuntimeException bad) {
            // jar не прочитався: без нього
        }
    }

    /** Рядок, список рядків або {@code {"id": ...}} у списку. */
    private static List<String> strings(JsonNode n) {
        List<String> out = new ArrayList<String>();
        if (n.isTextual()) out.add(n.asText());
        for (JsonNode x : n) {
            if (n.isArray()) out.add(x.isTextual() ? x.asText() : x.path("id").asText());
        }
        return out;
    }

    private static boolean in(String biome, Iterable<String> list, Map<String, Set<String>> tags, Set<String> seen) {
        for (String s : list) {
            if (s.equals(biome)) return true;
            if (!s.startsWith("#") || !seen.add(s)) continue;
            Set<String> inner = tags.get(s.substring(1));
            if (inner != null && in(biome, inner, tags, seen)) return true;
        }
        return false;
    }
}
