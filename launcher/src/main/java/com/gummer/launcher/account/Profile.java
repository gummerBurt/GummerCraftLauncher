/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 20.12.2026 (гаммер: «розширення сторінки гравця "як в стімі"»): друга половина сторінки гравця, дії {@code prof*} у
 * {@code launcherProfile.php}. Нік, голова, статус, улюблена збірка і години, як і раніше, у {@link Community.Card}.
 *
 * <p>Скріншоти в профілі завжди вибирає сам гравець кнопкою «Показувати в профілі» на кожному скріні. Сервер перекодовує
 * картинку, а той самий файл вдруге не заливається (ключ файлу: перші 24 знаки sha1 вмісту).</p>
 */
public final class Profile {

    public static final int NAME = 40, PLACE = 60, BIO = 1000, WALL = 300, SHOTS = 24;
    public static final String WALL_ALL = "all", WALL_FRIENDS = "friends", WALL_OFF = "off";
    private static final int TIMEOUT_MS = 15000;

    /** Збірка з «Недавніх»: назва, версія, Minecraft, модлоадер, вид (main, staldayz, own, hub), коли востаннє (с). */
    public static final class Recent {
        public final String title, ver, mc, loader, kind, pub;
        public final long at;
        /** 22.12.2026: зіграний час (с), 0: невідомо чи сховано. {@code src}: проєкт для іконки (mr:номер) або порожньо. */
        public final long sec;
        public final String src;

        Recent(JsonNode n) {
            title = n.path("title").asText("");
            ver = n.path("ver").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            kind = n.path("pkind").asText("");
            pub = n.path("pub").asText("");
            sec = n.path("sec").asLong(0);
            src = n.path("src").asText("");
            at = n.path("at").asLong(0);
        }
    }

    public static final class Post {
        public final long wid, at;
        public final String text;
        public final Hub.By by;
        /** 24.12.2026: останні коментарі під записом (старі вгорі) і скільки їх усього. */
        public final List<Hub.Comment> comments;
        public final int said;

        Post(JsonNode n) {
            wid = n.path("wid").asLong(0);
            at = n.path("at").asLong(0);
            text = n.path("text").asText("");
            by = new Hub.By(n.path("by")).wrote(text);
            List<Hub.Comment> c = new ArrayList<Hub.Comment>();
            for (JsonNode x : n.path("comments")) c.add(new Hub.Comment(x));
            comments = Collections.unmodifiableList(c);
            said = Math.max(c.size(), n.path("cn").asInt(0));
        }
    }

    public static final class Info {
        public final String nick, name, place, bio, wallMode;
        /** 21.12.2026: соцмережі (ключ ds, yt, st, ig, tw -> нік); без входу лише ті, що гравець показує всім. */
        public final Map<String, String> soc;
        /** Кому гравець показує соцмережі: {@link #SOC_ALL}, друзям чи нікому. */
        public final String socShow;
        /** Є ще соцмережі, яких без входу не видно. */
        public final boolean socMore;
        public final List<Recent> recent;
        /** null: гравець сховав друзів. */
        public final List<Hub.By> friends;
        public final int friendCount;
        public final List<String> shots;
        public final List<Hub.Item> works;
        public final List<Post> wall;
        public final boolean wallMore;
        public final long now;

        Info(JsonNode n) {
            nick = n.path("nick").asText("");
            name = n.path("name").asText("");
            place = n.path("place").asText("");
            bio = n.path("bio").asText("");
            com.gummer.launcher.manage.DescTranslate.wrote(n.path("lang").asText(""), bio);
            wallMode = n.path("wall_mode").asText(WALL_ALL);
            soc = socOf(n.path("soc"));
            socShow = n.path("soc_show").asText(SOC_AUTO);
            socMore = n.path("soc_more").asBoolean(false);
            List<Recent> r = new ArrayList<Recent>();
            for (JsonNode x : n.path("recent")) r.add(new Recent(x));
            recent = Collections.unmodifiableList(r);
            JsonNode f = n.path("friends");
            if (f.isObject()) {
                List<Hub.By> l = new ArrayList<Hub.By>();
                for (JsonNode x : f.path("list")) l.add(new Hub.By(x));
                friends = Collections.unmodifiableList(l);
                friendCount = f.path("count").asInt(l.size());
            } else {
                friends = null;
                friendCount = 0;
            }
            List<String> s = new ArrayList<String>();
            for (JsonNode x : n.path("shots")) s.add(x.asText(""));
            shots = Collections.unmodifiableList(s);
            // 20.12.2026: лайки і коментарі під скрінами, ті самі, що в «Скріншотах спільноти» (спільний стан Shots)
            for (JsonNode x : n.path("shots_meta")) {
                Shots.seen(x.path("sid").asText(""), x.path("likes").asInt(0), x.path("comments").asInt(0));
                Shots.seenRating(x.path("sid").asText(""), x.path("rating").asDouble(0), x.path("votes").asInt(0));
            }
            List<Hub.Item> w = new ArrayList<Hub.Item>();
            for (JsonNode x : n.path("works")) w.add(new Hub.Item(x));
            works = Collections.unmodifiableList(w);
            List<Post> p = new ArrayList<Post>();
            for (JsonNode x : n.path("wall")) p.add(new Post(x));
            wall = Collections.unmodifiableList(p);
            wallMore = n.path("wall_more").asBoolean(false);
            now = n.path("now").asLong(System.currentTimeMillis() / 1000L);
        }
    }

    /** Мої налаштування профілю. */
    public static final class Mine {
        public final String name, place, bio, wall;
        public final boolean friends;
        /** 21.12.2026: мої соцмережі і кому я їх показую. */
        public final Map<String, String> soc;
        public final String socShow;
        /** 21.12.2026: показувати в профілі «Недавні збірки» (останні, в які грав). */
        public final boolean recent;
        /** Ключ файлу на ПК -> номер скріна на сервері. */
        public final Map<String, String> shots = new LinkedHashMap<String, String>();

        Mine(JsonNode n) {
            name = n.path("name").asText("");
            place = n.path("place").asText("");
            bio = n.path("bio").asText("");
            wall = n.path("wall").asText(WALL_ALL);
            friends = n.path("friends").asBoolean(true);
            recent = n.path("recent").asBoolean(true);
            soc = socOf(n.path("soc"));
            socShow = n.path("soc_show").asText(SOC_AUTO);
            for (JsonNode s : n.path("shots")) shots.put(s.path("src").asText(""), s.path("sid").asText(""));
        }
    }

    private static volatile Mine mine;
    private static volatile String mineFor;

    private Profile() {
    }

    public static Info get(String nick) throws IOException {
        return new Info(Friends.api().socialPublic("prof", TIMEOUT_MS, "nick", nick));
    }

    /** Скрін профілю (JPEG); {@code thumb}: мініатюра до 640x400. */
    public static byte[] image(String sid, boolean thumb) throws IOException {
        return FriendTransfer.bytes("prof_img", 8 * 1024 * 1024, "sid", sid, "t", thumb ? "1" : "0");
    }

    /** Мої налаштування (пам'ятаються до зміни акаунта). */
    public static Mine mine(boolean fresh) throws IOException {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) throw new ServerAccount.AccountException("token_invalid", 0, null);
        Mine m = mine;
        if (fresh || m == null || !l.nick.equalsIgnoreCase(mineFor)) {
            m = new Mine(Friends.ask("prof_mine"));
            mine = m;
            mineFor = l.nick;
        }
        return m;
    }

    /** Те, що вже відомо без мережі, або null. */
    public static Mine mineNow() {
        ServerAccount.Login l = ServerAccount.saved();
        Mine m = mine;
        return l != null && m != null && l.nick.equalsIgnoreCase(mineFor) ? m : null;
    }

    public static void set(String name, String place, String bio, boolean showFriends, String wall) throws IOException {
        Friends.ask("prof_set", "name", name, "place", place, "bio", bio, "friends", showFriends ? "1" : "0", "wall", wall);
        mine = null;
    }

    public static final String SOC_ALL = "all", SOC_FRIENDS = "friends", SOC_OFF = "off";
    /** 22.12.2026, типово: YouTube та Twitch усім, решта друзям. Telegram усім не показується ніколи. */
    public static final String SOC_AUTO = "auto";
    /** Ключі соцмереж, як на сервері. */
    public static final String[] SOC_KEYS = {"ds", "yt", "st", "ig", "tw", "tg"};

    static Map<String, String> socOf(JsonNode n) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (String k : SOC_KEYS) {
            String v = n.path(k).asText("");
            if (!v.isEmpty()) m.put(k, v);
        }
        return Collections.unmodifiableMap(m);
    }

    /**
     * 21.12.2026: профіль разом із соцмережами (нік чи посилання; сервер лишає з посилання нік, а непідходяще відмовляє
     * помилкою soc_bad з полем {@code field}).
     */
    public static void set(String name, String place, String bio, boolean showFriends, String wall, Map<String, String> soc) throws IOException {
        List<String> kv = new ArrayList<String>();
        Collections.addAll(kv, "name", name, "place", place, "bio", bio, "friends", showFriends ? "1" : "0", "wall", wall, "soc", "1");
        for (String k : SOC_KEYS) Collections.addAll(kv, k, soc.containsKey(k) ? soc.get(k) : "");
        Friends.ask("prof_set", kv.toArray(new String[0]));
        mine = null;
    }

    /** Соцмережі гравця для мене (друг бачить «лише друзям», модератор бачить усе). */
    public static Map<String, String> soc(String nick) throws IOException {
        return socOf(Friends.ask("prof_soc", "nick", nick).path("soc"));
    }

    /** Кому показувати мої соцмережі: {@link #SOC_ALL}, {@link #SOC_FRIENDS}, {@link #SOC_OFF}. */
    public static void socShow(String who) throws IOException {
        Friends.ask("prof_privacy", "soc_show", who);
        mine = null;
    }

    /**
     * 21.12.2026 (гаммер: «Все що не показувати треба вивести в налаштування - "Приватність"»): лише перемикачі профілю,
     * без імені й опису. null: не міняти.
     */
    public static void privacy(Boolean showFriends, String wall, Boolean recent) throws IOException {
        java.util.List<String> kv = new java.util.ArrayList<String>();
        if (showFriends != null) java.util.Collections.addAll(kv, "friends", showFriends ? "1" : "0");
        if (wall != null) java.util.Collections.addAll(kv, "wall", wall);
        if (recent != null) java.util.Collections.addAll(kv, "recent", recent ? "1" : "0");
        Friends.ask("prof_privacy", kv.toArray(new String[0]));
        mine = null;
    }

    /** Ключ файлу на ПК: перші 24 знаки sha1 вмісту. */
    public static String key(File f) throws IOException {
        try (InputStream in = Files.newInputStream(f.toPath())) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
            StringBuilder s = new StringBuilder();
            for (byte b : md.digest()) s.append(String.format("%02x", b & 0xff));
            return s.substring(0, 24);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Показати скрін у профілі; той самий файл вдруге дає той самий номер. */
    /** {@code data}: байти картинки до відправки (великий скріншот стискає інтерфейс). */
    public static String share(File f, byte[] data) throws IOException {
        if (data.length > Hub.SHOT_BYTES) throw new ServerAccount.AccountException("pub_shot_bad", 0, null);
        String k = key(f);
        String sid = FriendTransfer.post("prof_shot", k, 0, data).path("sid").asText("");
        Mine m = mineNow();
        if (m != null) m.shots.put(k, sid);
        return sid;
    }

    public static void unshare(String sid) throws IOException {
        Friends.ask("prof_shot_del", "sid", sid);
        Mine m = mineNow();
        if (m != null) m.shots.values().remove(sid);
    }

    public static void write(String nick, String text) throws IOException {
        Friends.ask("prof_wall", "nick", nick, "text", text);
    }

    /** Коментар під записом на стіні: хто може писати на стіні, той може і коментувати. */
    public static void comment(long wid, String text) throws IOException {
        Friends.ask("prof_wall_comment", "wid", String.valueOf(wid), "text", text);
    }

    public static void deleteComment(long cid) throws IOException {
        Friends.ask("prof_wall_comment_del", "cid", String.valueOf(cid));
    }

    public static void reportComment(long cid, String reason) throws IOException {
        Friends.ask("prof_report", "kind", "wallc", "ref", String.valueOf(cid), "reason", reason);
    }

    public static void deletePost(long wid) throws IOException {
        Friends.ask("prof_wall_del", "wid", String.valueOf(wid));
    }

    public static void reportPost(long wid, String reason) throws IOException {
        Friends.ask("prof_report", "kind", "wall", "ref", String.valueOf(wid), "reason", reason);
    }

    public static void reportShot(String sid, String reason) throws IOException {
        Friends.ask("prof_report", "kind", "shot", "ref", sid, "reason", reason);
    }
}
