/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.manage.ModrinthBrowse;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 22.12.2026 (гаммер: «на каталог схематик MineMev. Зроби там адекватний пошук, категорії схематик, фільтри по популярності»):
 * публічний API <a href="https://www.minemev.com/developers/">minemev.com</a> («It is public and free to use», без ключа). Один
 * пошук по кількох сайтах (MineMev, RedenMC, Choculaterie, MCodex). Файли гравець завантажує прямо з їхніх серверів, на наші
 * нічого не копіюється. Усе звідси чуже: адреси лише https, розміри обмежені, файл потім читає {@link Schem}.
 */
public final class MineMev {

    private static final String SITE = "https://www.minemev.com";
    public static final int PAGE = 20;
    private static final int TIMEOUT_MS = 15000, JSON_MAX = 4 * 1024 * 1024, PIC_MAX = 12 * 1024 * 1024;
    private static final long PIC_PIXELS = 40_000_000L;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Порядок. */
    public enum Sort {
        POPULAR("downloads"), NEW("newest"), OLD("oldest");

        final String key;

        Sort(String key) {
            this.key = key;
        }
    }

    /** Категорії: лише ті теги MineMev, у яких є що показати (заміряно 22.12.2026). */
    public enum Category {
        ALL(""), BUILD("decorations"), RESOURCE("resource-farming"), MOB("mob-farming"), IRON("iron-golem"), XP("xp-farm"), CROP("crop-farming"),
        STORAGE("storage-tech"), FURNACE("furnace-array"), REDSTONE("redstone-tech"), FLYING("slimestone"), TNT("tnt-tech"), VILLAGER("trading-hall");

        final String tag;

        Category(String tag) {
            this.tag = tag;
        }
    }

    public static final class Post {
        public final String id, vendor, title, about, author, page;
        /** Адреса зображення або null. */
        public final String picture;
        public final long downloads;
        /** «1.16 - 26.x» або порожньо. */
        public final String versions;

        Post(JsonNode n) {
            id = n.path("uuid").asText("");
            vendor = n.path("vendor").asText("minemev");
            title = line(n.path("post_name").asText(""), 120);
            about = line(n.path("description").asText("").replaceAll("https?://[^ <>]+", " "), 600);
            author = line(n.path("User").asText(""), 40);
            downloads = Math.max(0, n.path("downloads").asLong(0));
            String p = n.path("thumbnail_url").asText("");
            if (p.isEmpty() && n.path("images").size() > 0) p = n.path("images").get(0).asText("");
            picture = safe(p) ? p : null;
            page = SITE + "/p/" + enc(vendor) + "/" + enc(id) + "/";
            List<String> v = new ArrayList<String>();
            for (JsonNode x : n.path("versions")) v.add(x.asText(""));
            versions = range(v);
        }

        /** Під яким номером додана схематика пам'ятається у збірці ({@link SchemFiles#added}). */
        public String key() {
            return "mm-" + vendor + "-" + id;
        }
    }

    public static final class Page {
        public final List<Post> posts = new ArrayList<Post>();
        public int total;
        public boolean more;
    }

    /** Файл публікації. */
    public static final class Item {
        public final String name, format, url, versions;
        public final long size;

        Item(String name, String format, String url, String versions, long size) {
            this.name = name;
            this.format = format;
            this.url = url;
            this.versions = versions;
            this.size = size;
        }
    }

    private MineMev() {
    }

    // ------------------------------------------------------------------ запити

    private static final Map<String, Object[]> SEEN = new LinkedHashMap<String, Object[]>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> e) {
            return size() > 60;
        }
    };
    private static final long KEEP_MS = 10 * 60_000L;

    /** Сторінка пошуку, з 1. {@code versions} порожньо: будь-яка версія гри. Мережа: не в потоці інтерфейсу. */
    public static Page search(String query, Category cat, Sort sort, String versions, int page) throws IOException {
        String path = "/api/v2/search?search=" + enc(english(query)) + "&tag=" + enc(cat.tag) + "&versions=" + enc(versions)
                + "&sort=" + sort.key + "&page=" + page + "&pagesize=" + PAGE;
        synchronized (SEEN) {
            Object[] was = SEEN.get(path);
            if (was != null && System.currentTimeMillis() - (Long) was[0] < KEEP_MS) return (Page) was[1];
        }
        Page p = page(com.gummer.launcher.util.Json.noHtml(JSON.readTree(get(SITE + path, JSON_MAX))), sort, page);
        if (sort == Sort.POPULAR) namedFirst(p.posts, english(query));
        synchronized (SEEN) {
            SEEN.put(path, new Object[]{System.currentTimeMillis(), p});
        }
        return p;
    }

    static Page page(JsonNode n, Sort sort, int page) {
        Page p = new Page();
        for (JsonNode x : n.path("posts")) {
            Post t = new Post(x);
            if (!t.id.isEmpty() && !t.title.isEmpty()) p.posts.add(t);
        }
        // їхній сервер чергує сайти, і між популярними стоять роботи з нулем завантажень
        if (sort == Sort.POPULAR) Collections.sort(p.posts, (a, b) -> Long.compare(b.downloads, a.downloads));
        p.total = Math.max(p.posts.size(), n.path("total_items").asInt(0));
        p.more = page < n.path("total_pages").asInt(0);
        return p;
    }

    /** Їхній пошук дивиться і в опис: спершу ті, у чиїй назві є всі слова запиту, решта в тому ж порядку. */
    static void namedFirst(List<Post> l, String q) {
        if (q.isEmpty()) return;
        final String[] words = q.split(" ");
        Collections.sort(l, (a, b) -> Boolean.compare(named(b, words), named(a, words)));
    }

    private static boolean named(Post p, String[] words) {
        String t = p.title.toLowerCase(Locale.ROOT);
        for (String w : words) if (!t.contains(w)) return false;
        return true;
    }

    /** Файли схематик публікації (без архівів та іншого). Мережа. */
    public static List<Item> files(Post p) throws IOException {
        return files(com.gummer.launcher.util.Json.noHtml(JSON.readTree(get(SITE + "/api/v2/files/" + enc(p.vendor) + "/" + enc(p.id) + "/", JSON_MAX))));
    }

    static List<Item> files(JsonNode n) {
        List<Item> out = new ArrayList<Item>();
        for (JsonNode x : n) {
            String url = x.path("file").asText(""), name = line(x.path("default_file_name").asText(""), 200), format = null;
            String path = url.replaceAll("[?#].*$", "").toLowerCase(Locale.ROOT), type = x.path("file_type").asText("");
            // архів сайт теж може назвати litematic: лаунчер його не розпаковує
            if (path.matches(".*[.](zip|rar|7z)") || name.toLowerCase(Locale.ROOT).matches(".*[.](zip|rar|7z)")) continue;
            for (String f : Schem.FORMATS) {
                if (name.toLowerCase(Locale.ROOT).endsWith("." + f)) {
                    format = f;
                    name = name.substring(0, name.length() - f.length() - 1);
                    break;
                }
                if (format == null && (path.endsWith("." + f) || type.equals(f))) format = f;
            }
            long size = x.path("file_size").asLong(0);
            if (format == null || !safe(url) || size > Schem.MAX_BYTES) continue;
            List<String> v = new ArrayList<String>();
            for (JsonNode y : x.path("versions")) v.add(y.asText(""));
            out.add(new Item(name, format, url, range(v), size));
        }
        return out;
    }

    public static void download(Item i, File to) throws IOException {
        Files.write(to.toPath(), get(i.url, (int) Schem.MAX_BYTES));
    }

    /** Зображення публікації, вписане в {@code w} x {@code h} з обрізаними краями. Мережа. */
    public static BufferedImage picture(Post p, int w, int h) throws IOException {
        if (p.picture == null) return null;
        BufferedImage img = ModrinthBrowse.picture(get(p.picture, PIC_MAX), PIC_PIXELS, w * 2);
        if (img == null) return null;
        double k = Math.max(w / (double) img.getWidth(), h / (double) img.getHeight());
        int iw = (int) Math.ceil(img.getWidth() * k), ih = (int) Math.ceil(img.getHeight() * k);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, (w - iw) / 2, (h - ih) / 2, iw, ih, null);
        g.dispose();
        return out;
    }

    private static byte[] get(String url, int max) throws IOException {
        if (!safe(url)) throw new IOException("bad address");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("User-Agent", "GummerCraft-Launcher");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode() + " " + c.getURL().getHost());
            if (!safe(c.getURL().toString())) throw new IOException("bad redirect");
            if (c.getContentLength() > max) throw new IOException("too big");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    bo.write(buf, 0, n);
                    if (bo.size() > max) throw new IOException("too big");
                }
            }
            return bo.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    /** Лише https і лише справжній сайт: не адреса в мережі гравця. */
    static boolean safe(String url) {
        try {
            URL u = new URL(url);
            String h = u.getHost().toLowerCase(Locale.ROOT);
            return "https".equals(u.getProtocol()) && u.getUserInfo() == null && (u.getPort() == -1 || u.getPort() == 443)
                    && h.matches("[a-z0-9.-]+[.][a-z]{2,}") && !h.endsWith(".local") && !h.endsWith(".internal") && !h.endsWith(".lan");
        } catch (IOException e) {
            return false;
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Один рядок без керівних знаків. */
    private static String line(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        return s.length() > max ? s.substring(0, max).trim() + "..." : s;
    }

    // ------------------------------------------------------------------ версії гри

    /** Для фільтра: «1.21» для 1.21.1, «26.» для 26.4 (у них ще «1.21.x» та «26.x»); порожньо, якщо версія невідома. */
    public static String family(String mc) {
        if (mc == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(1[.][0-9]+|[2-9][0-9][.])").matcher(mc);
        return m.find() ? m.group(1) : "";
    }

    static String range(List<String> all) {
        String lo = null, hi = null;
        for (String v : all) {
            if (!v.matches("[0-9]+([.][0-9x]+){1,2}")) continue;
            if (lo == null || SchemFiles.newer(lo, v)) lo = v;
            if (hi == null || SchemFiles.newer(v, hi)) hi = v;
        }
        if (lo == null) return "";
        lo = lo.startsWith("1.") ? lo.replace(".x", "") : lo; // «1.17.x» для людей це 1.17
        hi = hi.startsWith("1.") ? hi.replace(".x", "") : hi;
        return lo.equals(hi) ? lo : lo + " - " + hi;
    }

    // ------------------------------------------------------------------ пошук українською

    /**
     * Назви в каталозі англійською, і «будинок» не знаходив нічого. Початок українського слова і англійське слово, яким
     * його замінити; довші початки перші.
     */
    private static final String[][] WORDS = {
            {"редстоун", "redstone"}, {"автоматичн", "auto"}, {"середньовічн", "medieval"}, {"сортувал", "sorter"}, {"сортуван", "sorter"}, {"сховищ", "storage"},
            {"склад", "storage"}, {"скрин", "chest"}, {"скелет", "skeleton"}, {"світлофор", "traffic light"}, {"будиноч", "house"}, {"будинк", "house"},
            {"будинок", "house"}, {"хатин", "house"}, {"хата", "house"}, {"хати", "house"}, {"дім", "house"}, {"дом", "house"}, {"замок", "castle"}, {"замк", "castle"},
            {"фортец", "castle"}, {"палац", "palace"}, {"веж", "tower"}, {"башт", "tower"}, {"церкв", "church"}, {"собор", "cathedral"}, {"храм", "temple"},
            {"міст", "bridge"}, {"мост", "bridge"}, {"корабел", "ship"}, {"корабл", "ship"}, {"човен", "boat"}, {"літак", "plane"}, {"танк", "tank"}, {"машин", "machine"},
            {"механізм", "machine"}, {"ліфт", "elevator"}, {"двер", "door"}, {"поїзд", "train"}, {"потяг", "train"}, {"рейк", "rail"}, {"залізниц", "rail"},
            {"ферм", "farm"}, {"заліз", "iron"}, {"золот", "gold"}, {"смарагд", "emerald"}, {"алмаз", "diamond"}, {"незерит", "netherite"}, {"обсидіан", "obsidian"},
            {"кактус", "cactus"}, {"бамбук", "bamboo"}, {"тростин", "sugar cane"}, {"очерет", "sugar cane"}, {"пшениц", "wheat"}, {"гарбуз", "pumpkin"},
            {"кавун", "melon"}, {"моркв", "carrot"}, {"гриб", "mushroom"}, {"дерев", "tree"}, {"квіт", "flower"}, {"сад", "garden"}, {"слайм", "slime"},
            {"слиз", "slime"}, {"кріпер", "creeper"}, {"крипер", "creeper"}, {"порох", "gunpowder"}, {"зомбі", "zombie"}, {"павук", "spider"}, {"відьм", "witch"},
            {"ендермен", "enderman"}, {"гаст", "ghast"}, {"візер", "wither"}, {"блейз", "blaze"}, {"іфрит", "blaze"}, {"піглін", "piglin"}, {"страж", "guardian"},
            {"рейд", "raid"}, {"моб", "mob"}, {"досвід", "xp"}, {"жител", "villager"}, {"торгівл", "trading"}, {"піч", "furnace"}, {"печ", "furnace"},
            {"динаміт", "tnt"}, {"тнт", "tnt"}, {"гармат", "cannon"}, {"кар'єр", "quarry"}, {"тунел", "tunnel"}, {"шахт", "mine"}, {"портал", "portal"},
            {"пекл", "nether"}, {"незер", "nether"}, {"край", "end"}, {"дракон", "dragon"}, {"остр", "island"}, {"місто", "city"}, {"сел", "village"},
            {"кухн", "kitchen"}, {"інтер'єр", "interior"}, {"бібліотек", "library"}, {"фонтан", "fountain"}, {"статуя", "statue"}, {"статуї", "statue"},
            {"вишн", "cherry"}, {"дуб", "oak"}, {"ялин", "spruce"}, {"берез", "birch"}, {"мед", "honey"}, {"бджол", "bee"}, {"риб", "fish"}, {"лід", "ice"},
            {"сніг", "snow"}, {"камін", "stone"}, {"камен", "stone"}, {"бруківк", "cobblestone"}, {"пісок", "sand"}, {"піск", "sand"}, {"бетон", "concrete"},
            {"шерст", "wool"}, {"вовн", "wool"}, {"шалкер", "shulker"}, {"маяк", "beacon"}, {"сучасн", "modern"}, {"маленьк", "small"}, {"велик", "large"},
            {"прост", "simple"}, {"стартов", "starter"}, {"для", ""}, {"та", ""}, {"і", ""}, {"з", ""}
    };

    /** Запит англійською; слово, якого тут немає, залишається як було. */
    static String english(String q) {
        StringBuilder b = new StringBuilder();
        for (String w : (q == null ? "" : q).toLowerCase(Locale.ROOT).replace((char) 0x2019, '\'').trim().split("\\s+")) {
            String to = w;
            if (w.matches(".*[а-яіїєґ].*")) {
                int best = 0;
                for (String[] x : WORDS) {
                    // короткі слова лише цілком: «та» не початок «танка», а «сад» не «садиби»
                    boolean hit = x[0].length() < 4 && x[1].isEmpty() ? w.equals(x[0]) : w.startsWith(x[0]) && (x[0].length() > 3 || w.length() <= x[0].length() + 3);
                    if (hit && x[0].length() > best) {
                        best = x[0].length();
                        to = x[1];
                    }
                }
            }
            if (!to.isEmpty()) b.append(b.length() > 0 ? " " : "").append(to);
        }
        return b.toString();
    }
}
