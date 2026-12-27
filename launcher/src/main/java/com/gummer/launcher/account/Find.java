/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 21.12.2026 (гаммер: «Якщо "Спільнота" розростеться ... треба зробити по них адекватний пошук і фільтрацію. "Популярні"
 * це гуд, але коли їх буде по 1000?»): що шукаємо у «Спільноті». Шукає, фільтрує і рахує сервер ({@code lh_find} у
 * launcherHub.php, {@code lp_find} у launcherProfile.php), сюди приходить лише одна сторінка.
 */
public final class Find {

    /**
     * Порядок: популярні за останній місяць (далі за всіма вподобайками), за весь час, найвища оцінка (21.12.2026,
     * середня з поправкою на кількість оцінок), найновіші, часто встановлювані.
     */
    public static final String TOP = "top", ALL = "all", RATE = "rate", NEW = "new", GOT = "got";
    /** Чиї: усіх, друзів, вподобані мною. */
    public static final String ANY = "", FRIENDS = "friends", LIKED = "liked";
    /** Фільтри: версія гри, модлоадер, категорія, вигляд лаунчера, модпак скріншота. */
    public static final String MC = "mc", LOADER = "loader", TAG = "tag", PACK = "pack";
    /** 21.12.2026: тег, який написав гравець (у збірок, інтерфейсів і скріншотів). */
    public static final String UTAG = "ut";
    /** Тегів гравця на одну публікацію чи скріншот і довжина тегу (LH_UTAGS_MAX, LH_UTAG_LEN на сервері). */
    public static final int UTAGS_MAX = 8, UTAG_LEN = 24;
    /** Категорії збірок (LH_TAGS на сервері), автор обирає до трьох. */
    public static final List<String> TAGS = Collections.unmodifiableList(java.util.Arrays.asList(
            "fps", "vanilla", "tech", "magic", "adventure", "horror", "build", "hard"));
    /** 22.12.2026: категорії схематик (LH_STAGS на сервері). */
    public static final List<String> SCHEM_TAGS = Collections.unmodifiableList(java.util.Arrays.asList(
            "house", "castle", "modern", "city", "farm", "redstone", "machine", "decor", "interior", "nature", "statue", "spawn"));
    /** 27.12.2026: категорії скінів (LH_KTAGS на сервері), ті самі, що в каталозі; назви {@code skinCatalog.cat.*}. */
    public static final List<String> SKIN_TAGS = Collections.unmodifiableList(java.util.Arrays.asList(
            "girls", "boys", "anime", "fantasy", "military", "animals", "monsters", "robots", "funny", "xmas"));
    public static final int TAGS_MAX = 3;

    /** Категорії цього виду публікацій; у інтерфейсів їх немає. */
    public static List<String> tagsOf(String kind) {
        return Hub.SCHEM.equals(kind) ? SCHEM_TAGS : Hub.SKIN.equals(kind) ? SKIN_TAGS : Hub.BUILD.equals(kind) ? TAGS : Collections.<String>emptyList();
    }

    public final String sort, q, from;
    private final Map<String, String> filters;

    public Find(String sort, String q, String from, Map<String, String> filters) {
        this.sort = sort;
        this.q = q == null ? "" : q.trim();
        this.from = from;
        this.filters = new LinkedHashMap<String, String>(filters);
    }

    /** Поля запиту; {@code kind} порожній у скріншотів. */
    String[] args(String kind, int page) {
        List<String> a = new ArrayList<String>();
        if (!kind.isEmpty()) Collections.addAll(a, "kind", kind);
        Collections.addAll(a, "sort", sort, "page", String.valueOf(page));
        if (!q.isEmpty()) Collections.addAll(a, "q", q);
        if (login()) Collections.addAll(a, "from", from);
        for (Map.Entry<String, String> e : filters.entrySet()) Collections.addAll(a, e.getKey(), e.getValue());
        return a.toArray(new String[0]);
    }

    /** «Від друзів» і «Вподобані» сервер знає лише з входом. */
    boolean login() {
        return !from.isEmpty();
    }

    /** Масив рядків з відповіді сервера. */
    static List<String> list(JsonNode arr) {
        List<String> l = new ArrayList<String>();
        for (JsonNode x : arr) if (!x.asText("").isEmpty()) l.add(x.asText());
        return Collections.unmodifiableList(l);
    }

    /**
     * Теги з того, що написав гравець, так само, як їх прийме сервер ({@code lh_utags}): через кому чи #, малими літерами,
     * 2-24 знаки (літери, цифри, пробіл, + . ' -), без повторів, до {@link #UTAGS_MAX}. Мат відкидає сервер.
     */
    public static List<String> utags(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) return out;
        for (String t : raw.split("[,#\r\n]+")) {
            t = t.trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
            int n = t.codePointCount(0, t.length());
            if (n < 2 || n > UTAG_LEN || !t.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} +.'-]*") || out.contains(t)) continue;
            out.add(t);
            if (out.size() >= UTAGS_MAX) break;
        }
        return out;
    }

    /** Значення фільтра і скільки публікацій його мають. */
    public static final class Facet {
        public final String value;
        public final int count;

        public Facet(String value, int count) {
            this.value = value;
            this.count = count;
        }
    }

    /** {@code facets} з першої сторінки відповіді: фільтр і його значення; null, якщо сервер їх не дав. */
    static Map<String, List<Facet>> facets(JsonNode n) {
        JsonNode f = n.path("facets");
        if (!f.isObject()) return null;
        Map<String, List<Facet>> out = new LinkedHashMap<String, List<Facet>>();
        for (java.util.Iterator<Map.Entry<String, JsonNode>> it = f.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            List<Facet> l = new ArrayList<Facet>();
            for (JsonNode x : e.getValue()) if (x.size() == 2 && !x.get(0).asText("").isEmpty()) l.add(new Facet(x.get(0).asText(), x.get(1).asInt(0)));
            out.put(e.getKey(), l);
        }
        return out;
    }

    /** {@code max} найчастіших версій, новіші перші. */
    public static List<Facet> versions(List<Facet> from, int max) {
        List<Facet> l = new ArrayList<Facet>(from.subList(0, Math.min(max, from.size())));
        Collections.sort(l, new Comparator<Facet>() {
            @Override
            public int compare(Facet a, Facet b) {
                return compareVersions(b.value, a.value);
            }
        });
        return l;
    }

    /** «1.9» старша за «1.20.1», «26.4.1» новіша за обидві; нечислове порівнюється як текст. */
    static int compareVersions(String a, String b) {
        String[] x = a.split("[.\\- ]"), y = b.split("[.\\- ]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String p = i < x.length ? x[i] : "0", q = i < y.length ? y[i] : "0";
            boolean n = p.matches("\\d{1,9}"), m = q.matches("\\d{1,9}");
            int c = n && m ? Integer.compare(Integer.parseInt(p), Integer.parseInt(q)) : n != m ? n ? 1 : -1 : p.compareTo(q);
            if (c != 0) return c;
        }
        return 0;
    }
}
