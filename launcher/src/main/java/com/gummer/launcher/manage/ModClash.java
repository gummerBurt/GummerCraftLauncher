package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * 11.12.2026 (тікет #329): несумісності модів з урахуванням модів, вкладених в інші моди. Набір модів «Більше FPS»
 * поставив Sodium для NeoForge 1.21.1 у збірку з Sable, а Sable несе всередині себе Veil 4.3.2, з яким Sodium
 * несумісний («Mod sodium is incompatible with veil below 4.5.3»). {@link ModInfo} знає лише id вкладених модів, без
 * версій (і його кеш на диску не міняємо), тож версії вкладених читаються тут, окремо, з тих самих описів.
 */
public final class ModClash {

    private static final Logger log = Logger.getLogger(ModClash.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static final Map<String, Map<String, String>> CACHE = new ConcurrentHashMap<String, Map<String, String>>();
    private static final Pattern TOML_ID = Pattern.compile("^modId\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern TOML_VERSION = Pattern.compile("^version\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern FILE_VERSION = Pattern.compile("-([0-9]+(?:\\.[0-9]+)+)(?:[-+][^/]*)?\\.jar$");

    private ModClash() {
    }

    /** Знайдена несумісність: мод {@code mod} (файл {@code modFile}) не працює з {@code other} версії {@code version}. */
    public static final class Clash {
        public final File modFile;
        public final String mod;
        public final String other;
        public final String version;
        /** jar, у якому лежить {@code other} (сам він чи мод, що несе його всередині). */
        public final File holder;

        Clash(File modFile, String mod, String other, String version, File holder) {
            this.modFile = modFile;
            this.mod = mod;
            this.other = other;
            this.version = version;
            this.holder = holder;
        }
    }

    /**
     * id модів у jar (сам мод і вкладені, до 2 рівнів) з версіями. Версія «${file.jarVersion}» чи інший шаблон: з
     * MANIFEST вкладеного jar чи з назви файлу; невідома: null.
     */
    public static Map<String, String> versions(File jar) {
        String key = jar.getAbsolutePath() + "|" + jar.length() + "|" + jar.lastModified();
        Map<String, String> got = CACHE.get(key);
        if (got != null) return got;
        Map<String, String> out = new LinkedHashMap<String, String>();
        try (ZipFile zip = new ZipFile(jar)) {
            java.util.Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.toLowerCase(Locale.ROOT).endsWith(".jar") && !e.isDirectory() && e.getSize() < 64L * 1024 * 1024) {
                    try (ZipInputStream in = new ZipInputStream(zip.getInputStream(e))) {
                        scan(in, n, out, 1);
                    } catch (IOException | RuntimeException ignored) {
                        // битий вкладений jar
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            log.fine("ModClash: " + jar + ": " + e);
        }
        CACHE.put(key, out);
        return out;
    }

    private static void scan(ZipInputStream in, String path, Map<String, String> out, int depth) throws IOException {
        Map<String, String> found = new LinkedHashMap<String, String>();
        String manifestVersion = null;
        ZipEntry x;
        while ((x = in.getNextEntry()) != null) {
            String n = x.getName();
            if (n.equals("META-INF/mods.toml") || n.equals("META-INF/neoforge.mods.toml")) {
                toml(new String(read(in), StandardCharsets.UTF_8), found);
            } else if (n.equals("fabric.mod.json") || n.equals("quilt.mod.json")) {
                JsonNode j = MAPPER.readTree(read(in));
                if (n.startsWith("quilt")) j = j.path("quilt_loader");
                String id = j.path("id").asText(null);
                if (id != null) found.put(id.toLowerCase(Locale.ROOT), j.path("version").asText(null));
            } else if (n.equals("META-INF/MANIFEST.MF")) {
                Matcher m = Pattern.compile("(?m)^Implementation-Version:\\s*(\\S+)").matcher(new String(read(in), StandardCharsets.UTF_8));
                if (m.find()) manifestVersion = m.group(1);
            } else if (depth < 2 && n.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                ZipInputStream inner = new ZipInputStream(new java.io.ByteArrayInputStream(read(in)));
                scan(inner, n, out, depth + 1);
            }
        }
        Matcher fv = FILE_VERSION.matcher(path);
        String fileVersion = fv.find() ? fv.group(1) : null;
        for (Map.Entry<String, String> e : found.entrySet()) {
            String v = e.getValue();
            if (v == null || v.contains("${")) v = manifestVersion != null && !manifestVersion.contains("${") ? manifestVersion : fileVersion;
            if (!out.containsKey(e.getKey())) out.put(e.getKey(), v);
        }
    }

    /** modId і version кожного {@code [[mods]]}. */
    private static void toml(String toml, Map<String, String> out) {
        boolean inMods = false;
        String id = null;
        for (String raw : toml.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("[")) {
                if (id != null && !out.containsKey(id)) out.put(id, null);
                id = null;
                int hash = line.indexOf('#');
                inMods = (hash > 0 ? line.substring(0, hash) : line).trim().equals("[[mods]]");
                continue;
            }
            if (!inMods) continue;
            Matcher m = TOML_ID.matcher(line);
            if (m.find()) {
                id = m.group(1).toLowerCase(Locale.ROOT);
                continue;
            }
            Matcher v = TOML_VERSION.matcher(line);
            if (v.find() && id != null) {
                out.put(id, v.group(1));
                id = null;
            }
        }
        if (id != null && !out.containsKey(id)) out.put(id, null);
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > 64 * 1024 * 1024) throw new IOException("too big");
        }
        return b.toByteArray();
    }

    /** Версії модів збірки: сам мод з його опису, вкладені з {@link #versions}. Ключ id, значення {версія, jar}. */
    private static Map<String, Object[]> installed(List<InstanceMods.Mod> mods, Set<String> skipNames, String loader, String game) {
        Map<String, Object[]> out = new LinkedHashMap<String, Object[]>();
        for (InstanceMods.Mod m : mods) {
            if (!m.enabled || skipNames.contains(m.file.getName())) continue;
            ModInfo mi = ModInfo.of(m.file);
            ModInfo view = loader != null ? mi.forLoader(loader, game) : mi;
            if (view.id != null) out.put(view.id.toLowerCase(Locale.ROOT), new Object[]{McRange.plainModVersion(view.version), m.file});
            for (Map.Entry<String, String> e : versions(m.file).entrySet()) {
                if (!out.containsKey(e.getKey())) out.put(e.getKey(), new Object[]{McRange.plainModVersion(e.getValue()), m.file});
            }
        }
        return out;
    }

    /**
     * 11.12.2026 (перевірка збірок ПК гаммера: хибне «AppleSkin несумісний з REI» у робочій main-1.17): версія кожного
     * id, яку справді завантажить модлоадер, з усіх увімкнених jar збірки (нових і старих). Fabric, Forge і NeoForge з
     * кількох копій вкладеного мода беруть найновішу, тож старий cloth-config 5.0 всередині AppleSkin не важить, коли
     * інший jar несе 5.3+.
     */
    private static Map<String, Object[]> loaded(List<InstanceMods.Mod> mods, String loader, String game) {
        Map<String, Object[]> out = new LinkedHashMap<String, Object[]>();
        for (InstanceMods.Mod m : mods) {
            if (!m.enabled) continue;
            ModInfo mi = ModInfo.of(m.file);
            ModInfo view = loader != null ? mi.forLoader(loader, game) : mi;
            if (view.id != null) keepNewest(out, view.id.toLowerCase(Locale.ROOT), McRange.plainModVersion(view.version), m.file);
            for (Map.Entry<String, String> e : versions(m.file).entrySet()) {
                keepNewest(out, e.getKey(), McRange.plainModVersion(e.getValue()), m.file);
            }
        }
        return out;
    }

    private static void keepNewest(Map<String, Object[]> out, String id, String v, File jar) {
        Object[] was = out.get(id);
        if (was == null) {
            out.put(id, new Object[]{v, jar});
            return;
        }
        int[] pv = v != null ? McRange.parse(v) : null, pw = was[0] != null ? McRange.parse((String) was[0]) : null;
        if (pv != null && (pw == null || McRange.cmp(pv, pw) > 0)) out.put(id, new Object[]{v, jar});
    }

    /** Чи версія {@code version} влучає в умову несумісності. */
    private static boolean hits(ModInfo view, String id, String version) {
        List<String> fab = view.breaksFabric.get(id);
        if (fab != null) {
            if (fab.contains("*")) return true;
            if (Boolean.TRUE.equals(McRange.fabric(fab, version))) return true;
        }
        String r = view.breaksMaven.get(id);
        if (r != null) {
            r = r.trim();
            if (r.isEmpty() || r.equals("*")) return true;
            if (Boolean.TRUE.equals(McRange.maven(r, version))) return true;
        }
        return false;
    }

    /**
     * Перша несумісність між новими модами ({@code fresh}, назви файлів у теці модів) і рештою увімкнених модів збірки,
     * з вкладеними: новий мод проти старих і старий проти нових. Немає: null.
     */
    public static Clash find(Instance instance, Set<String> fresh) {
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] ls = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        String loader = null;
        if (ls != null) for (String l : ls) if ("forge".equals(l) || "neoforge".equals(l)) loader = l;
        List<InstanceMods.Mod> all = InstanceMods.list(instance);
        Map<String, Object[]> old = installed(all, fresh, loader, game);
        Map<String, Object[]> eff = loaded(all, loader, game);
        java.util.Set<String> none = java.util.Collections.emptySet();
        for (InstanceMods.Mod m : all) {
            if (!m.enabled || !fresh.contains(m.file.getName())) continue;
            ModInfo view = loader != null ? ModInfo.of(m.file).forLoader(loader, game) : ModInfo.of(m.file);
            for (Map.Entry<String, Object[]> e : old.entrySet()) {
                String v = (String) e.getValue()[0];
                if (v != null && !v.equals(eff.get(e.getKey())[0])) continue; // завантажиться новіша копія з іншого jar
                if (v != null && hits(view, e.getKey(), v)) {
                    return new Clash(m.file, view.name != null ? view.name : m.name, e.getKey(), v, (File) e.getValue()[1]);
                }
            }
        }
        // старі моди проти нових: нові з версіями, як і старі
        java.util.List<InstanceMods.Mod> freshMods = new java.util.ArrayList<InstanceMods.Mod>();
        for (InstanceMods.Mod m : all) if (m.enabled && fresh.contains(m.file.getName())) freshMods.add(m);
        Map<String, Object[]> added = installed(freshMods, none, loader, game);
        for (InstanceMods.Mod m : all) {
            if (!m.enabled || fresh.contains(m.file.getName())) continue;
            ModInfo view = loader != null ? ModInfo.of(m.file).forLoader(loader, game) : ModInfo.of(m.file);
            for (Map.Entry<String, Object[]> e : added.entrySet()) {
                String v = (String) e.getValue()[0];
                if (v != null && !v.equals(eff.get(e.getKey())[0])) continue; // завантажиться новіша копія з іншого jar
                if (v != null && hits(view, e.getKey(), v)) {
                    File newJar = (File) e.getValue()[1];
                    ModInfo ni = ModInfo.of(newJar);
                    return new Clash(newJar, ni.name != null ? ni.name : newJar.getName(), view.id != null ? view.id : m.name,
                            McRange.plainModVersion(view.version), m.file);
                }
            }
        }
        return null;
    }

    /** Увімкнений мод збірки, що несе {@code id} всередині себе (не сам ним є), або null. */
    public static File holder(Instance instance, String id) {
        String want = id.toLowerCase(Locale.ROOT);
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled) continue;
            ModInfo mi = ModInfo.of(m.file);
            if (mi.id != null && mi.id.equalsIgnoreCase(want)) return null;
            if (versions(m.file).containsKey(want)) return m.file;
        }
        return null;
    }
}
