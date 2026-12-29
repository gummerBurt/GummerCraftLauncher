/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.util.LauncherUa;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 24.12.2026 (гаммер: «чи можемо ми додати каталог скінів в "скіни" з якогось ресурсу по АРІ», «залиши повний каталог, але з
 * можливістю адміну приховувати деякі скіни»): відкрита галерея MineSkin через наш сервер ({@code launcherSkins.php}, дії
 * {@code skins_*}). Прихованого модератором сервер не віддає, картинки йдуть прямо з серверів Mojang.
 *
 * <p>Скін з галереї вже підписаний, тож його вдягає {@link ServerAccount#wearSkin} без нового завантаження в MineSkin.</p>
 */
public final class SkinCatalog {

    public static final class Item {
        /** Номер у галереї і хеш текстури. */
        public final String id, tex;
        /** Приховано модератором (приходить лише модератору, який попросив показати приховане). */
        public final boolean hidden;

        public Item(String id, String tex, boolean hidden) {
            this.id = id;
            this.tex = tex;
            this.hidden = hidden;
        }
    }

    public static final class Page {
        public final List<Item> items;
        /** Звідки читати далі; порожньо: кінець. */
        public final String next;
        public final boolean mod;
        public final List<String> cats;

        Page(List<Item> items, String next, boolean mod, List<String> cats) {
            this.items = items;
            this.next = next;
            this.mod = mod;
            this.cats = cats;
        }
    }

    /** «Історія скінів»: скін, який уже був на гравці. */
    public static final class Past {
        public final String tex;
        public final boolean slim;
        /** Коли його вдягли чи замінили, секунди. */
        public final long at;
        /** Саме він зараз на гравці. */
        public final boolean now;
        /** Його можна прибрати з історії: сервер це вміє, і скін зараз не на гравці. */
        public final boolean canForget;

        public Past(String tex, boolean slim, long at, boolean now, boolean canForget) {
            this.canForget = canForget && !now;
            this.tex = tex;
            this.slim = slim;
            this.at = at;
            this.now = now;
        }
    }

    /** {@code history} з відповіді {@code status} або null: сервер історії ще не знає. */
    static List<Past> history(JsonNode n) {
        if (!n.path("history").isArray()) return null;
        List<Past> l = new ArrayList<Past>();
        for (JsonNode x : n.path("history")) {
            String tex = x.path("tex").asText("");
            if (TEX.matcher(tex).matches()) l.add(new Past(tex, x.path("slim").asBoolean(false), x.path("at").asLong(0), x.path("now").asBoolean(false), n.path("forget").asBoolean(false)));
        }
        return l;
    }

    private static final Pattern TEX = Pattern.compile("[0-9a-f]{32,64}"), ID = Pattern.compile("[0-9a-f]{32}");
    private static final int TIMEOUT_MS = 15000, MAX_PNG = 65536, KEEP = 1500;

    /** Уже завантажені PNG: повернутись до прокрученого можна без мережі. */
    private static final Map<String, byte[]> PNGS = new LinkedHashMap<String, byte[]>(256, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) {
            return size() > KEEP;
        }
    };

    private SkinCatalog() {
    }

    /** Сторінка каталогу. {@code cat} і {@code query} порожні: найновіші. */
    public static Page list(String query, String cat, String after, boolean hidden) throws IOException {
        String k = key(query, cat, after, hidden);
        synchronized (PAGES) {
            Kept was = PAGES.get(k);
            if (was != null && was.fresh()) return was.page;
        }
        Page p = parse(Friends.ask("skins_list", "q", query, "cat", cat, "after", after, "hidden", hidden ? "1" : "0"));
        synchronized (PAGES) {
            PAGES.put(k, new Kept(p, (query + cat + after).isEmpty() ? NEWEST_MS : PAGE_MS));
        }
        return p;
    }

    /**
     * 29.12.2026 (Vemchik: каталог відповів «Забагато невдалих спроб»): кожен клік по категорії просив сторінку знову, і за
     * хвилину їх набиралось 60, межа сервера. Побачені сторінки тримаються тут.
     */
    private static final long PAGE_MS = 10 * 60000L, NEWEST_MS = 60000L;
    private static final Map<String, Kept> PAGES = new LinkedHashMap<String, Kept>(64, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Kept> e) {
            return size() > 300;
        }
    };

    private static final class Kept {
        final Page page;
        private final long until;

        Kept(Page page, long ms) {
            this.page = page;
            this.until = System.nanoTime() / 1000000 + ms;
        }

        boolean fresh() {
            return System.nanoTime() / 1000000 < until;
        }
    }

    private static String key(String query, String cat, String after, boolean hidden) {
        return query + '|' + cat + '|' + after + '|' + hidden;
    }

    /** Ця сторінка вже є: показати можна одразу, без запиту. */
    public static boolean kept(String query, String cat, String after, boolean hidden) {
        synchronized (PAGES) {
            Kept k = PAGES.get(key(query, cat, after, hidden));
            return k != null && k.fresh();
        }
    }

    static Page parse(JsonNode n) {
        List<Item> l = new ArrayList<Item>();
        for (JsonNode x : n.path("items")) {
            String id = x.path("id").asText(""), tex = x.path("tex").asText("");
            if (ID.matcher(id).matches() && TEX.matcher(tex).matches()) l.add(new Item(id, tex, x.path("hid").asInt(0) == 1));
        }
        List<String> c = new ArrayList<String>();
        for (JsonNode x : n.path("cats")) c.add(x.asText(""));
        return new Page(Collections.unmodifiableList(l), n.path("next").asText(""), n.path("mod").asBoolean(false), Collections.unmodifiableList(c));
    }

    /** Модератор: сховати скін від усіх чи повернути в каталог. */
    public static void hide(Item i, boolean hide) throws IOException {
        Friends.ask("skins_hide", "id", i.id, "tex", i.tex, "op", hide ? "hide" : "show");
        synchronized (PAGES) {
            PAGES.clear();
        }
    }

    /** PNG текстури з серверів Mojang або null. У потоці виклику. */
    public static byte[] png(String tex) {
        if (tex == null || !TEX.matcher(tex).matches()) return null;
        synchronized (PNGS) {
            byte[] b = PNGS.get(tex);
            if (b != null) return b;
        }
        byte[] b = null;
        for (int i = 0; i < 2 && b == null; i++) b = load("https://textures.minecraft.net/texture/" + tex);
        if (b != null) {
            synchronized (PNGS) {
                PNGS.put(tex, b);
            }
        }
        return b;
    }

    /** PNG, який уже завантажено, або null: без мережі, для потоку Swing. */
    public static byte[] cached(String tex) {
        synchronized (PNGS) {
            return PNGS.get(tex);
        }
    }

    private static byte[] load(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            if (c.getResponseCode() != 200) {
                c.disconnect();
                return null;
            }
            try (InputStream in = c.getInputStream()) { // дочитаний потік лишає з'єднання живим для наступної картинки
                ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n);
                    if (out.size() > MAX_PNG) return null;
                }
                return out.toByteArray();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
