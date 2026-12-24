/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 15.12.2026 (тікет #442): які версії залежностей приймають моди Forge до 1.13. Там це не в описі, а в анотації
 * {@code @Mod} ({@code dependencies = "required-after:mixinbooter@[10.7,11.0),[11.5,12.0)"}). «Оновити все» поставило
 * MixinBooter 12.7 поруч з UniversalModCore 1.3.1, який приймає лише 10.7-10.x і 11.5-11.x, і гра не запускалась.
 * <p>
 * Класи всіх модів читаються лише під час оновлення чи встановлення (у фоні), не перед кожним запуском: у збірці 1.12 їх
 * десятки тисяч. Як і в {@link DepRanges}, «не підходить» лише тоді, коли і умову, і версію розібрано повністю.
 */
public final class LegacyDeps {

    private static final Logger log = Logger.getLogger(LegacyDeps.class.getName());
    private static final Pattern DEP = Pattern.compile(
            "required(?:-after|-before)?(?:-client|-server)?:([A-Za-z0-9_\\-]+)@([\\[(][^;\\x00-\\x1f\"]*[\\])])");
    /** Версія в кінці назви файлу: «!mixinbooter-12.7.jar» -> 12.7. */
    private static final Pattern FILE_VERSION = Pattern.compile("[-_ ]v?([0-9]+(?:\\.[0-9]+)+)(?:\\.jar)?$");
    /** «[1.12.2,)», «[1.12,1.13)»: автор написав версію гри замість версії мода, така умова нічого не каже. */
    private static final Pattern GAME_RANGE = Pattern.compile("[\\[(]\\s*1\\.(?:7\\.10|8\\.9|9\\.4|10\\.2|11\\.2|12(?:\\.[12])?)\\s*[,\\])].*");
    private static final Map<String, List<DepRanges.Cond>> CACHE = new ConcurrentHashMap<String, List<DepRanges.Cond>>();

    private LegacyDeps() {
    }

    /** Збірка Forge до 1.13. */
    static boolean applies(String game, String... loaders) {
        int[] g = McRange.parse(game);
        return g != null && McRange.cmp(g, new int[]{1, 13}) < 0 && loaders != null && Arrays.asList(loaders).contains("forge");
    }

    /** Умови мода з {@code @Mod}. Без версії (просто «required-after:x») тут не потрібні: їх дає {@link ModInfo#legacyRequired}. */
    static List<DepRanges.Cond> of(File jar) {
        String key = jar.getAbsolutePath() + "|" + jar.length() + "|" + jar.lastModified();
        List<DepRanges.Cond> got = CACHE.get(key);
        if (got != null) return got;
        List<DepRanges.Cond> out = new ArrayList<DepRanges.Cond>();
        try (ZipFile zip = new ZipFile(jar)) {
            int scanned = 0;
            for (Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements() && scanned < 3000; ) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory() || !e.getName().endsWith(".class") || e.getSize() > 512 * 1024) continue;
                scanned++;
                byte[] b;
                try (InputStream in = zip.getInputStream(e)) {
                    b = com.google.common.io.ByteStreams.toByteArray(in);
                }
                String s = new String(b, StandardCharsets.ISO_8859_1);
                if (!s.contains("Lnet/minecraftforge/fml/common/Mod;") && !s.contains("Lcpw/mods/fml/common/Mod;")) continue;
                Matcher m = DEP.matcher(s);
                while (m.find()) {
                    String id = m.group(1).toLowerCase(Locale.ROOT);
                    if (id.equals("forge") || id.equals("minecraft") || id.equals("fml")) continue;
                    if (GAME_RANGE.matcher(m.group(2)).matches()) continue;
                    ModInfo mi = ModInfo.of(jar);
                    out.add(new DepRanges.Cond(mi.name != null ? mi.name : jar.getName(), jar, id, null, m.group(2)));
                }
            }
        } catch (IOException | RuntimeException e) {
            log.fine("LegacyDeps: " + jar + ": " + e);
        }
        CACHE.put(key, out);
        return out;
    }

    private static List<File> enabled(File dir) {
        List<File> out = new ArrayList<File>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (f.isFile() && n.endsWith(".jar") && !n.startsWith(".")) out.add(f);
        }
        return out;
    }

    private static ModInfo view(File jar, String game) {
        return ModInfo.of(jar).forLoader("forge", game);
    }

    /** Id мода, малими літерами: за ними його називають інші моди. */
    private static java.util.Set<String> ids(File jar, String game) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        ModInfo v = view(jar, game);
        if (v.id != null) out.add(v.id.toLowerCase(Locale.ROOT));
        for (String p : v.provides) out.add(p.toLowerCase(Locale.ROOT));
        return out;
    }

    /** Версія з номера сайту («12.7», «1.12.2-12.7») або з назви файлу; не розібрати: null. */
    static String version(String number, String fileName, String game) {
        String v = DepRanges.modrinthVersion(number, game);
        if (v != null || fileName == null) return v;
        Matcher m = FILE_VERSION.matcher(fileName);
        return m.find() && !m.group(1).equals(game) ? m.group(1) : null;
    }

    /** Умова увімкненого мода теки, яка не приймає {@code jar} у версії {@code version}, або null. */
    static DepRanges.Cond rejects(File jar, String version, String game) {
        if (version == null) return null;
        java.util.Set<String> ids = ids(jar, game);
        if (ids.isEmpty()) return null;
        for (File f : enabled(jar.getParentFile())) {
            if (f.equals(jar)) continue;
            for (DepRanges.Cond c : of(f)) {
                if (ids.contains(c.id) && Boolean.FALSE.equals(c.accepts(version))) return c;
            }
        }
        return null;
    }

    /**
     * Умова нової версії мода {@code part} (ще не на місці), для якої в теці {@code dir} стоїть уже ЗАНАДТО НОВА залежність.
     * Застарілу не рахуємо: її оновить те саме «Оновити все» чи перевірка перед запуском.
     */
    static DepRanges.Cond tooNewFor(File part, File dir, String game) {
        List<DepRanges.Cond> conds = of(part);
        if (conds.isEmpty()) return null;
        for (File f : enabled(dir)) {
            java.util.Set<String> ids = ids(f, game);
            String have = view(f, game).version;
            for (DepRanges.Cond c : conds) {
                if (ids.contains(c.id) && Boolean.FALSE.equals(c.accepts(have)) && above(have, c.maven)) return c;
            }
        }
        return null;
    }

    /** Версія не нижча за найбільше число умови: «12.7» для «[10.7,11.0),[11.5,12.0)» так, «11.2» ні. */
    static boolean above(String version, String range) {
        int[] v = McRange.parse(McRange.plainModVersion(version));
        if (v == null || range.matches(".*,\\s*[\\])]\\s*$")) return false; // «[1.2,)»: згори відкрито
        Matcher m = Pattern.compile("[0-9]+(?:\\.[0-9]+)*").matcher(range);
        int[] max = null;
        while (m.find()) {
            int[] x = McRange.parse(m.group());
            if (x != null && (max == null || McRange.cmp(x, max) > 0)) max = x;
        }
        return max != null && McRange.cmp(v, max) >= 0;
    }

    /**
     * Порядок «Оновити все»: спершу моди, які самі чогось вимагають, потім їхні бібліотеки. Тоді версію бібліотеки
     * підбирають уже за новою версією мода (UniversalModCore 1.3.1, а за ним MixinBooter 11.18, а не 12.7).
     */
    public static List<ModUpdates.Update> order(List<ModUpdates.Update> todo, String game, String[] loaders) {
        if (todo.size() < 2 || !applies(game, loaders)) return todo;
        List<ModUpdates.Update> left = new ArrayList<ModUpdates.Update>(todo), out = new ArrayList<ModUpdates.Update>();
        Map<File, java.util.Set<String>> needs = new java.util.HashMap<File, java.util.Set<String>>();
        for (ModUpdates.Update u : todo) {
            java.util.Set<String> n = new java.util.HashSet<String>(ModInfo.legacyRequired(u.file));
            for (DepRanges.Cond c : of(u.file)) n.add(c.id);
            needs.put(u.file, n);
        }
        while (!left.isEmpty()) {
            ModUpdates.Update next = left.get(0);
            for (ModUpdates.Update u : left) {
                java.util.Set<String> ids = ids(u.file, game);
                boolean wanted = false;
                for (ModUpdates.Update o : left) if (o != u && !Collections.disjoint(needs.get(o.file), ids)) wanted = true;
                if (!wanted) {
                    next = u;
                    break;
                }
            }
            left.remove(next);
            out.add(next);
        }
        return out;
    }

    /** Чи {@code jar} (щойно увімкнений) стоїть у версії, якої не приймає інший мод збірки. Не з потоку інтерфейсу. */
    private static DepRanges.Cond misfit(File jar, String game) {
        return rejects(jar, view(jar, game).version, game);
    }

    /**
     * Мод щойно увімкнено, а інший мод його версії не приймає (MixinBooter 12.7 для UniversalModCore 1.3.1): поставити
     * найновішу стабільну, яку приймають усі. Повертає її номер або null (міняти не треба чи немає на що). Не з потоку
     * інтерфейсу.
     */
    public static String refit(File jar, String game, String[] loaders) throws InterruptedException {
        return refit(jar, game, loaders, null);
    }

    /**
     * Те саме; {@code buildTitle} для вікна «Скачай з CurseForge» (без нього версії «лише з сайту» не пропонуються).
     * 16.12.2026 (гаммер: «де щось шукається на модрінті, і якщо на модрінті не знайшлось, має шукатись на
     * курсфорджі»): мода немає на Modrinth чи там немає версії, яку приймуть усі: те саме на CurseForge.
     */
    public static String refit(File jar, String game, String[] loaders, String buildTitle) throws InterruptedException {
        if (!applies(game, loaders)) return null;
        DepRanges.Cond c = misfit(jar, game);
        if (c == null || !ModLock.allow(jar)) return null;
        String mr = refitModrinth(jar, game, loaders, c);
        return mr != null ? mr : refitCurse(jar, game, loaders, c, buildTitle);
    }

    private static String refitModrinth(File jar, String game, String[] loaders, DepRanges.Cond c) throws InterruptedException {
        try {
            JsonNode now = ModrinthBrowse.getJson(ModUpdates.API + "version_file/" + ModrinthBrowse.sha(jar, "SHA-1") + "?algorithm=sha1");
            String project = now.path("project_id").asText("");
            if (!project.matches("[A-Za-z0-9]+")) return null;
            for (JsonNode v : ModUpdates.newerThan(project, game, loaders, 0)) {
                if (!"release".equals(v.path("version_type").asText("release"))) continue;
                JsonNode primary = ModUpdates.primaryFile(v);
                if (primary == null) continue;
                String number = v.path("version_number").asText("?");
                String plain = version(number, primary.path("filename").asText(null), game);
                if (plain == null || rejects(jar, plain, game) != null) continue;
                ModUpdates.apply(new ModUpdates.Update(jar, project, number, v, primary, now.path("version_number").asText("?"), ""),
                        game, loaders, new ArrayList<String>(), new ArrayList<String>());
                log.info("Refitted " + jar.getName() + " to " + number + ": " + c);
                return number;
            }
        } catch (IOException e) {
            log.info("Could not refit " + jar.getName() + " from Modrinth (" + c + "): " + e);
        }
        return null;
    }

    /**
     * 16.12.2026: найновіша стабільна версія з CurseForge (мод за fingerprint), яку приймають усі моди збірки. Файл, який
     * автор дозволяє лише з сайту, через вікно «Скачай з CurseForge», якщо скачати напряму нічого не вийшло.
     */
    private static String refitCurse(File jar, String game, String[] loaders, DepRanges.Cond c, String buildTitle) throws InterruptedException {
        int[] hit = CurseFit.locate(jar, game, loaders); // 20.12.2026: і за назвою, не лише за відбитком
        if (hit == null) return null;
        List<com.gummer.launcher.curseforge.CurseBrowse.Pick> all = new ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
        for (String loader : loaders) {
            try {
                all.addAll(com.gummer.launcher.curseforge.CurseBrowse.files(hit[1], game, loader));
            } catch (IOException e) {
                log.info("Refit: CurseForge files unavailable: " + e.getMessage());
            }
        }
        all.sort((x, y) -> Integer.compare(y.id, x.id));
        File dir = jar.getParentFile();
        String from = view(jar, game).version;
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        com.gummer.launcher.curseforge.CurseBrowse.Pick site = null;
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : all) {
            if (p.id <= hit[0] || !p.release || !seen.add(p.id)) continue;
            String plain = version(null, p.fileName, game);
            if (plain == null || rejects(jar, plain, game) != null) continue;
            File part;
            try {
                part = com.gummer.launcher.curseforge.CurseBrowse.fetchQuiet(p, dir);
            } catch (IOException e) {
                if (com.gummer.launcher.curseforge.CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage()) && site == null) site = p;
                continue;
            }
            String done = placeRefit(jar, part, p, from, c);
            if (done != null) return done;
        }
        if (site == null || buildTitle == null) return null;
        File part = com.gummer.launcher.curseforge.CurseBrowse.fetchFromSite(Collections.singletonList(site), dir, buildTitle).get(site);
        return part == null ? null : placeRefit(jar, part, site, from, c);
    }

    private static String placeRefit(File jar, File part, com.gummer.launcher.curseforge.CurseBrowse.Pick p, String from, DepRanges.Cond c) {
        try {
            LoaderChoice.place(jar, part, p.fileName, from, com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + p.modId);
            log.info("Refitted " + jar.getName() + " to " + p.fileName + " from CurseForge: " + c);
            return p.displayName;
        } catch (IOException e) {
            log.info("Refit: CurseForge " + p.fileName + " not placed: " + e.getMessage());
            return null;
        } finally {
            if (part.exists() && !part.delete()) part.deleteOnExit();
        }
    }

    /** Жодна новіша версія мода не підходить решті збірки: мод лишається як був. */
    public static final class HeldBack extends IOException {
        private final String mod;
        private final DepRanges.Cond by;

        HeldBack(String mod, DepRanges.Cond by) {
            super(mod + " not updated: " + by);
            this.mod = mod;
            this.by = by;
        }

        @Override
        public String getLocalizedMessage() {
            // умова або іншого мода до цього, або нової версії цього мода до встановленої залежності
            return SharedLocale.tr("manage.mods.heldBack", mod, mod.equals(by.by) ? by.id : by.by);
        }
    }
}
