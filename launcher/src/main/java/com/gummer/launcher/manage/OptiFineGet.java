/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 13.12.2026 (гаммер: «коли гравець хоче шейдери на фордж - додай посилання на оптифайн для цієї версії збірки фордж і
 * принцип як у модів з курсфордж котрі тре качати окремо "гравець скачав - лаунчер підтягнув"»).
 * <p>
 * OptiFine можна брати лише з optifine.net (ліцензія, рішення 18.11: без перевикладання), тож лаунчер файл не качає
 * сам: зі сторінки {@code optifine.net/downloads} бере назву файлу для версії гри збірки і сумісний Forge (колонка
 * «Forge 47.2.18» чи «NeoForge #119»), відкриває гравцю офіційну сторінку файлу ({@code adloadx?f=...}, там кнопка
 * Download), а потім знаходить скачаний файл у «Завантаженнях» (як заборонені для лаунчерів моди CurseForge,
 * {@link com.gummer.launcher.curseforge.CurseForge#pickup}) і кладе в {@code mods} збірки. sha1 сайт не дає, тому
 * впізнається за точною назвою файлу (браузер може дописати « (1)») і за вмістом (класи OptiFine всередині).
 */
public final class OptiFineGet {

    private static final Logger log = Logger.getLogger(OptiFineGet.class.getName());
    static final String DOWNLOADS = "https://optifine.net/downloads";
    private static final long TTL = 60 * 60 * 1000L;
    private static volatile String page;
    private static volatile long pageAt;

    private OptiFineGet() {
    }

    /** Один файл OptiFine зі сторінки завантажень. */
    public static final class Build {
        /** Назва файлу: OptiFine_1.20.1_HD_U_I6.jar чи preview_OptiFine_26.2_HD_U_K2_pre5.jar. */
        public final String file;
        /** Як на сайті: «OptiFine HD U I6». */
        public final String title;
        /** Колонка сумісності: «Forge 47.2.18», «NeoForge #119», «Forge N/A». */
        public final String forge;
        public final boolean preview;

        Build(String file, String title, String forge) {
            this.file = file;
            this.title = title;
            this.forge = forge;
            this.preview = file.startsWith("preview_");
        }

        /** Офіційна сторінка цього файлу на optifine.net (там кнопка Download). */
        public String page() {
            return "https://optifine.net/adloadx?f=" + file;
        }

        /** Версія Forge, з якої OptiFine працює («47.2.18»), або null (NeoForge, N/A). */
        public String forgeNeed() {
            Matcher m = Pattern.compile("^Forge ([0-9][0-9.]*)").matcher(forge);
            return m.find() ? m.group(1) : null;
        }

        @Override
        public String toString() {
            return file + " (" + forge + ")";
        }
    }

    private static final Pattern ROW = Pattern.compile("<tr class='downloadLine[^']*'>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern FILE = Pattern.compile("adloadx\\?f=([A-Za-z0-9._-]+\\.jar)");
    private static final Pattern TITLE = Pattern.compile("<td class='colFile'>([^<]*)</td>");
    private static final Pattern FORGE = Pattern.compile("<td class='colForge'>([^<]*)</td>");

    /**
     * Найновіший OptiFine для гри {@code mc} під завантажувач збірки ({@code forge} чи {@code neoforge}): стабільний,
     * а якщо його немає, preview. null: для цієї гри OptiFine немає чи він не йде з цим завантажувачем.
     */
    public static Build find(String mc, String loader) throws IOException, InterruptedException {
        if (mc == null || loader == null) return null;
        String want = "neoforge".equals(loader) ? "NeoForge" : "forge".equals(loader) ? "Forge" : null;
        if (want == null) return null;
        return pick(builds(fetch()), mc, want);
    }

    /**
     * 14.12.2026: те саме без мережі і диска, для потоку інтерфейсу: null, якщо список ще не завантажено (тоді
     * {@link #find} у фоні), порожнє, якщо OptiFine під цю версію немає.
     */
    public static java.util.Optional<Build> peek(String mc, String loader) {
        Object[] l = list;
        if (l == null || l[0] != page || System.currentTimeMillis() - pageAt >= TTL) return null;
        String want = "neoforge".equals(loader) ? "NeoForge" : "forge".equals(loader) ? "Forge" : null;
        if (mc == null || want == null) return java.util.Optional.empty();
        @SuppressWarnings("unchecked")
        List<Build> all = (List<Build>) l[1];
        return java.util.Optional.ofNullable(pick(all, mc, want));
    }

    /** Сторінка і розібраний з неї список, разом: {html, List<Build>}. */
    private static volatile Object[] list;

    private static List<Build> builds(String html) {
        Object[] l = list;
        if (l != null && l[0] == html) {
            @SuppressWarnings("unchecked")
            List<Build> known = (List<Build>) l[1];
            return known;
        }
        List<Build> fresh = parse(html);
        list = new Object[]{html, fresh};
        return fresh;
    }

    private static Build pick(List<Build> all, String mc, String want) {
        Build stable = null, preview = null;
        for (Build b : all) {
            String rest = b.preview ? b.file.substring("preview_".length()) : b.file;
            if (!rest.startsWith("OptiFine_" + mc + "_HD_")) continue;
            if (!b.forge.startsWith(want + " ") || b.forge.contains("N/A")) continue;
            if (!b.preview && stable == null) stable = b;
            if (b.preview && preview == null) preview = b;
        }
        return stable != null ? stable : preview;
    }

    /** Рядки сторінки завантажень, як на сайті (від новішої версії гри і новішого файлу). */
    static List<Build> parse(String html) {
        List<Build> out = new java.util.ArrayList<Build>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            String r = row.group(1);
            Matcher f = FILE.matcher(r), t = TITLE.matcher(r), g = FORGE.matcher(r);
            if (!f.find()) continue;
            String file = f.group(1);
            boolean dup = false;
            for (Build b : out) if (b.file.equals(file)) dup = true;
            if (dup) continue;
            out.add(new Build(file, t.find() ? t.group(1).trim() : file, g.find() ? g.group(1).trim() : ""));
        }
        return out;
    }

    private static String fetch() throws IOException, InterruptedException {
        String p = page;
        if (p != null && System.currentTimeMillis() - pageAt < TTL) return p;
        p = HttpRequest.get(HttpRequest.url(DOWNLOADS)).execute().expectResponseCode(200).returnContent().asString("UTF-8");
        page = p;
        pageAt = System.currentTimeMillis();
        return p;
    }

    /** Чи вже лежить OptiFine у модах збірки (увімкнений чи вимкнений). */
    public static boolean present(Instance instance) {
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (m.file.getName().toLowerCase(Locale.ROOT).contains("optifine")) return true;
        }
        return false;
    }

    /**
     * Знайти скачаний {@code b} у теках завантажень і покласти в {@code mods} збірки. Повертає файл у збірці або null
     * (ще не скачано, ще качається, чи файл з такою назвою не OptiFine).
     */
    public static File pickup(Instance instance, Build b, List<File> dirs) {
        File mods = new File(instance.getContentDir(), "mods");
        for (File dir : dirs) {
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile() || !sameName(f.getName(), b.file) || !looksLikeOptiFine(f)) continue;
                try {
                    mods.mkdirs();
                    File dest = new File(mods, b.file);
                    Files.copy(f.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    log.info("OptiFine: picked up " + f + " into " + dest);
                    return dest;
                } catch (IOException e) {
                    log.info("OptiFine: can't copy " + f + ": " + e);
                }
            }
        }
        return null;
    }

    /** Та сама назва, з точністю до « (1)», яку браузер дописує до повторного завантаження. */
    static boolean sameName(String got, String want) {
        if (got.equalsIgnoreCase(want)) return true;
        String base = want.substring(0, want.length() - ".jar".length());
        return got.toLowerCase(Locale.ROOT).matches(Pattern.quote(base.toLowerCase(Locale.ROOT)) + " \\(\\d+\\)\\.jar");
    }

    /** Архів з класами OptiFine (новіші: net/optifine/, старі: optifine/ чи Config.class у корені). */
    static boolean looksLikeOptiFine(File f) {
        try (ZipFile z = new ZipFile(f)) {
            Enumeration<? extends ZipEntry> e = z.entries();
            int n = 0;
            while (e.hasMoreElements() && n++ < 20000) {
                String name = e.nextElement().getName();
                if (name.startsWith("net/optifine/") || name.startsWith("optifine/") || name.equals("Config.class")) return true;
            }
        } catch (IOException e) {
            return false; // ще качається чи не архів
        }
        return false;
    }

    /** Для проб: розібрати збережену сторінку. */
    static List<Build> parseFile(File html) throws IOException {
        return parse(new String(Files.readAllBytes(html.toPath()), StandardCharsets.UTF_8));
    }
}
