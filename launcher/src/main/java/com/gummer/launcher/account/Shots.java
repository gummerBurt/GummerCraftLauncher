/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 20.12.2026 (гаммер: «Додай до "Спільнота" ще "Скріншоти спільноти" - скріншоти, котрі гравець позначить як "показувати
 * в профілі", також будуть показуватись в "Скріншоти спільноти" - і там їх можна буде лайкати та коментувати. А також
 * хочу, щоб лайкати та коментувати скріншоти можна було і прямо в гравця, під кожним скріншотом ... в синхроні»).
 *
 * <p>Ті самі скріни, що {@link Profile#share}, дії {@code shots_list}, {@code shot_*} у {@code launcherProfile.php}.
 * Синхрон: на сервері одні лайки і коментарі для обох місць, а в лаунчері один спільний стан тут ({@link #liked},
 * {@link #likes}, {@link #comments}), і кожна зміна будить усіх, хто підписався ({@link #listen}): плитка в «Скріншотах
 * спільноти», сторінка скріна і профіль гравця показують одне й те саме без перезавантаження.</p>
 */
public final class Shots {

    public static final int COMMENT = 500;
    private static final int TIMEOUT_MS = 15000;

    public static final class Shot {
        public final String sid;
        public final long at;
        public final int likes, comments;
        /** 22.12.2026: перегляди, по одному з адреси (клік по скріншоту). */
        public final int views;
        /** 21.12.2026: середня оцінка (0: ще ніхто) і скільки оцінок. */
        public final double rating;
        public final int votes;
        /** Модпак чи сервер, з якого скріншот, і версія гри; порожні: невідомо. */
        public final String pack, mc;
        /** 21.12.2026: теги, які написав власник скріна (чи модератор). */
        public final List<String> utags;
        public final Hub.By by;

        Shot(JsonNode n) {
            sid = n.path("sid").asText("");
            at = n.path("at").asLong(0);
            likes = n.path("likes").asInt(0);
            comments = n.path("comments").asInt(0);
            views = n.path("views").asInt(0);
            rating = n.path("rating").asDouble(0);
            votes = n.path("votes").asInt(0);
            pack = n.path("pack").asText("");
            mc = n.path("mc").asText("");
            utags = Find.list(n.path("utags"));
            by = new Hub.By(n.path("by"));
        }
    }

    public static final class Page {
        public final List<Shot> list;
        public final boolean more;
        public final int total;
        /** Значення фільтрів і скільки їх (лише з першою сторінкою), інакше null. */
        public final Map<String, List<Find.Facet>> facets;

        Page(JsonNode n) {
            facets = Find.facets(n);
            List<Shot> l = new ArrayList<Shot>();
            for (JsonNode x : n.path("list")) {
                Shot s = new Shot(x);
                l.add(s);
                seen(s.sid, s.likes, s.comments);
            }
            list = Collections.unmodifiableList(l);
            total = n.path("total").asInt(l.size());
            more = n.path("more").asBoolean(false);
        }
    }

    public static final class Info {
        public final Shot shot;
        /** Хто може коментувати: як стіна власника ({@link Profile#WALL_ALL} та інші). */
        public final String wallMode;
        public final List<Hub.Comment> comments;

        Info(JsonNode n) {
            shot = new Shot(n.path("shot"));
            wallMode = n.path("wall_mode").asText(Profile.WALL_ALL);
            List<Hub.Comment> l = new ArrayList<Hub.Comment>();
            for (JsonNode x : n.path("list")) l.add(new Hub.Comment(x));
            comments = Collections.unmodifiableList(l);
            seen(shot.sid, shot.likes, comments.size());
        }
    }

    private Shots() {
    }

    // ------------------------------------------------------------------ сервер

    public static Page list(Find f, int page) throws IOException {
        String[] a = f.args("", page);
        return new Page(f.login() ? Friends.ask("shot_find", a) : Friends.api().socialPublic("shots_list", TIMEOUT_MS, a));
    }

    /** З якої гри мій скріншот: за цим його знаходять пошук і фільтри. */
    public static void about(String sid, String pack, String mc) throws IOException {
        Friends.ask("prof_shot_about", "sid", sid, "pack", pack, "mc", mc);
    }

    /**
     * 21.12.2026: теги скріна (власник) і, для модератора, модпак і версія ({@code pack} null: не міняти). Повертає теги,
     * які сервер прийняв.
     */
    public static List<String> tags(String sid, String utags, String pack, String mc) throws IOException {
        JsonNode n = pack == null ? Friends.ask("prof_shot_tags", "sid", sid, "utags", utags)
                : Friends.ask("prof_shot_tags", "sid", sid, "utags", utags, "pack", pack, "mc", mc == null ? "" : mc);
        return Find.list(n.path("utags"));
    }

    public static Info info(String sid) throws IOException {
        return new Info(Friends.api().socialPublic("shot_info", TIMEOUT_MS, "sid", sid, "view", "1"));
    }

    /** Лайк чи зняти лайк; одразу видно всім підписаним, відповідь сервера потім виправляє число. */
    public static int like(String sid, boolean on) throws IOException {
        synchronized (LIKED) {
            if (on) LIKED.add(sid);
            else LIKED.remove(sid);
        }
        int n;
        try {
            n = Friends.ask("shot_like", "sid", sid, "on", on ? "1" : "0").path("likes").asInt(0);
        } catch (IOException e) {
            synchronized (LIKED) { // не вийшло: серце назад
                if (on) LIKED.remove(sid);
                else LIKED.add(sid);
            }
            fire();
            throw e;
        }
        synchronized (COUNTS) {
            COUNTS.put(sid, new int[]{n, comments(sid, 0)});
        }
        fire(); // навіть з тим самим числом: змінилось саме серце
        return n;
    }

    /** 21.12.2026: оцінка 1-5 (0 знімає); нове число одразу бачать усі підписані (стрічка, профіль, сторінка скріна). */
    public static Rating rate(String sid, int stars) throws IOException {
        Rating r = Rating.of(Friends.ask("shot_rate", "sid", sid, "stars", String.valueOf(stars)));
        synchronized (RATES) {
            RATES.put(sid, r);
        }
        fire();
        return r;
    }

    /** Середня і кількість з сервера там, де немає об'єкта {@link Shot} (скріни в профілі). */
    public static void seenRating(String sid, double avg, int votes) {
        if (sid == null || sid.isEmpty()) return;
        synchronized (RATES) {
            BASE.put(sid, new double[]{avg, votes});
        }
    }

    /** Оцінка скріна: свіжа після моєї оцінки, інакше з сервера (fallback чи {@link #seenRating}) і моя з {@link #loadLiked}. */
    public static Rating rating(String sid, double avg, int votes) {
        synchronized (RATES) {
            Rating r = RATES.get(sid);
            if (r != null) return r;
            double[] b = BASE.get(sid);
            if (b != null && avg == 0 && votes == 0) {
                avg = b[0];
                votes = (int) b[1];
            }
        }
        synchronized (LIKED) {
            Integer m = RATED.get(sid);
            return new Rating(avg, votes, m == null ? 0 : m);
        }
    }

    public static void comment(String sid, String text) throws IOException {
        int n = Friends.ask("shot_comment", "sid", sid, "text", text).path("comments").asInt(0);
        seen(sid, likes(sid, 0), n);
    }

    public static void commentDelete(String sid, long cid) throws IOException {
        int n = Friends.ask("shot_comment_del", "cid", String.valueOf(cid)).path("comments").asInt(0);
        if (sid != null) seen(sid, likes(sid, 0), n);
    }

    public static void reportComment(long cid, String reason) throws IOException {
        Friends.ask("prof_report", "kind", "shotc", "ref", String.valueOf(cid), "reason", reason);
    }

    // ------------------------------------------------------------------ спільний стан

    private static final Set<String> LIKED = new HashSet<String>();
    /** 21.12.2026: мої оцінки (під замком LIKED) і свіжі числа після оцінки. */
    private static final Map<String, Integer> RATED = new HashMap<String, Integer>();
    private static final Map<String, Rating> RATES = new HashMap<String, Rating>();
    private static final Map<String, double[]> BASE = new HashMap<String, double[]>();
    private static final Map<String, int[]> COUNTS = new HashMap<String, int[]>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<Runnable>();
    private static volatile String likedFor = "";

    /** Що я лайкнув: раз на вхід в акаунт (з будь-якого потоку, мережа). */
    public static void loadLiked() throws IOException {
        ServerAccount.Login l = ServerAccount.saved();
        String me = l == null ? "" : l.nick.toLowerCase(java.util.Locale.ROOT);
        if (me.equals(likedFor)) return;
        Set<String> got = new HashSet<String>();
        Map<String, Integer> rated = new HashMap<String, Integer>();
        if (!me.isEmpty()) {
            JsonNode n = Friends.ask("shot_liked");
            for (JsonNode x : n.path("sids")) got.add(x.asText(""));
            java.util.Iterator<Map.Entry<String, JsonNode>> it = n.path("rated").fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                rated.put(e.getKey(), e.getValue().asInt(0));
            }
        }
        synchronized (LIKED) {
            LIKED.clear();
            LIKED.addAll(got);
            RATED.clear();
            RATED.putAll(rated);
        }
        synchronized (RATES) {
            RATES.clear();
        }
        likedFor = me;
        fire();
    }

    public static boolean liked(String sid) {
        synchronized (LIKED) {
            return LIKED.contains(sid);
        }
    }

    public static int likes(String sid, int fallback) {
        synchronized (COUNTS) {
            int[] c = COUNTS.get(sid);
            return c == null ? fallback : c[0];
        }
    }

    public static int comments(String sid, int fallback) {
        synchronized (COUNTS) {
            int[] c = COUNTS.get(sid);
            return c == null ? fallback : c[1];
        }
    }

    /** Свіжі числа з сервера (стрічка, профіль, сторінка скріна, лайк, коментар): усі підписані перемальовуються. */
    public static void seen(String sid, int likes, int comments) {
        if (sid == null || sid.isEmpty()) return;
        boolean changed;
        synchronized (COUNTS) {
            int[] was = COUNTS.put(sid, new int[]{likes, comments});
            changed = was == null || was[0] != likes || was[1] != comments;
        }
        if (changed) fire();
    }

    /** Підписка на зміни; кличеться з будь-якого потоку, тож у Swing перекидати самому. */
    public static void listen(Runnable r) {
        LISTENERS.add(r);
    }

    public static void unlisten(Runnable r) {
        LISTENERS.remove(r);
    }

    private static void fire() {
        for (Runnable r : LISTENERS) r.run();
    }
}
