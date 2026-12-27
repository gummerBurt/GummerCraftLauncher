/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * 22.12.2026 (гаммер: «"Відкрити світ" додаватиме світ гравця у "Відкриті лоббі"»): «Публічні лоббі». Кожен відкритий світ
 * має сторінку на сервері ({@code launcherLobby.php}): друзі бачать її завжди, решта, коли господар обрав «Для всіх».
 * Адресу світу сервер віддає лише тому, хто заходить ({@link #join}).
 */
@Log
public final class Lobby {

    /** Чий це світ чи хто написав. */
    public static final class By {
        /** {@code lang}: мова його лаунчера, {@code uk} чи {@code en}; порожньо: невідома. */
        public final String nick, uuid, avatar, lang;
        public final List<String> badges;

        /** 25.12.2026: ці слова написав він ({@link com.gummer.launcher.manage.DescTranslate#wrote}). */
        By wrote(String... texts) {
            com.gummer.launcher.manage.DescTranslate.wrote(lang, texts);
            return this;
        }

        By(JsonNode n) {
            lang = n.path("lang").asText("");
            nick = n.path("nick").asText("");
            uuid = n.path("uuid").asText("");
            avatar = n.path("avatar").asText("");
            badges = Cosmetics.learn(nick, Community.badgesOf(n.path("b")));
        }
    }

    /** Картинок на сторінці лоббі: перша фон, решта скріни. */
    public static final int PICS = 5, NAME = 60, ABOUT = 600;

    public static final class World {
        /** {@code title}: своя назва лоббі або назва збірки, {@code name}: лише своя (порожньо: немає), {@code build}: збірка. */
        public final String id, title, name, build, mc, loader, packId, about, share;
        /** Номери картинок на сервері (0: фон) і коли їх міняли (для кешу). */
        public final int[] shots;
        public final long pics;
        public final By by;
        /** {@code closed}: сторінка для мене вже закрита (лише в історії), {@code all}: зайти може будь-хто. */
        public final boolean mine, friend, closed, live, all, hidden, wanted;
        /** Коли відкривали востаннє і коли господар обіцяв відкрити (0: не сказав), с. */
        public final long opened, next, size;
        public final int visits, wants;
        /** Історія: коли я був тут востаннє і скільки разів. */
        public final long last;
        public final int times;

        World(JsonNode n) {
            id = n.path("id").asText("");
            title = n.path("title").asText("");
            name = n.path("name").asText("");
            build = n.path("build").asText(title);
            shots = new int[n.path("shots").size()];
            for (int i = 0; i < shots.length; i++) shots[i] = n.path("shots").get(i).asInt(0);
            pics = n.path("pics").asLong(0);
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            packId = n.path("pack_id").asText("");
            about = n.path("about").asText("");
            share = n.path("share").asText("");
            by = new By(n.path("by")).wrote(title, name, about);
            mine = n.path("mine").asBoolean(false);
            friend = n.path("friend").asBoolean(false);
            closed = n.path("closed").asBoolean(false);
            live = n.path("live").asBoolean(false);
            all = "all".equals(n.path("mode").asText(""));
            hidden = n.path("hidden").asBoolean(false);
            wanted = n.path("wanted").asBoolean(false);
            opened = n.path("opened").asLong(0);
            next = n.path("next").asLong(0);
            size = n.path("size").asLong(0);
            visits = n.path("visits").asInt(0);
            wants = n.path("wants").asInt(0);
            last = n.path("last").asLong(0);
            times = n.path("n").asInt(0);
        }

        /** 23.12.2026: чим грають у лоббі. Господар відкрив його іншою збіркою: сторінка і «Зайти» мають взяти нову. */
        public String pack() {
            return mc + "|" + loader + "|" + packId + "|" + share + "|" + build;
        }

        public boolean has(int n) {
            for (int x : shots) if (x == n) return true;
            return false;
        }
    }

    private static List<World> worlds(JsonNode arr) {
        List<World> out = new ArrayList<World>();
        for (JsonNode n : arr) out.add(new World(n));
        return Collections.unmodifiableList(out);
    }

    public static final class Lists {
        public final List<World> friends, all, mine;
        /** Чому «Для всіх» мені зараз не можна (код помилки) або порожньо. */
        public final String can;

        Lists(JsonNode n) {
            friends = worlds(n.path("friends"));
            all = worlds(n.path("all"));
            mine = worlds(n.path("mine"));
            can = n.path("can").asText("");
        }
    }

    /** Запитання чи відповідь на сторінці світу. */
    public static final class Said {
        public final long cid, at;
        public final By by;
        public final String text;
        public final boolean host;

        Said(JsonNode n) {
            cid = n.path("cid").asLong(0);
            at = n.path("at").asLong(0);
            text = n.path("text").asText("");
            by = new By(n.path("by")).wrote(text);
            host = n.path("host").asBoolean(false);
        }
    }

    public static final class Visitor {
        public final By by;
        public final long last;
        public final int times;
        public final boolean banned;

        Visitor(JsonNode n) {
            by = new By(n.path("by"));
            last = n.path("last").asLong(0);
            times = n.path("n").asInt(1);
            banned = n.path("ban").asBoolean(false);
        }
    }

    public static final class Page {
        public final World world;
        public final List<Said> said;
        public final List<Visitor> visitors;

        Page(JsonNode n) {
            world = new World(n.path("world"));
            List<Said> s = new ArrayList<Said>();
            for (JsonNode x : n.path("said")) s.add(new Said(x));
            said = Collections.unmodifiableList(s);
            List<Visitor> v = new ArrayList<Visitor>();
            for (JsonNode x : n.path("visitors")) v.add(new Visitor(x));
            visitors = Collections.unmodifiableList(v);
        }
    }

    /** Одна новина: просять відкрити світ, запитання, відповідь, світ відкрито, хтось зайшов. */
    public static final class Event {
        public final String id, title, nick, text;
        public final long at, cid;

        Event(JsonNode n) {
            id = n.path("id").asText("");
            title = n.path("title").asText("");
            nick = n.path("nick").asText("");
            text = n.path("text").asText("");
            at = n.path("at").asLong(0);
            cid = n.path("cid").asLong(0);
        }
    }

    public static final class News {
        static final News NONE = new News(com.fasterxml.jackson.databind.node.MissingNode.getInstance());
        /** Сторінка мого світу, що зараз відкритий, або порожньо. */
        public final String open;
        public final List<Event> wants, said, ready, joined;

        private News(JsonNode n) {
            open = n.path("open").asText("");
            wants = events(n.path("wants"));
            said = events(n.path("said"));
            ready = events(n.path("ready"));
            joined = events(n.path("joined"));
        }

        static News of(JsonNode n) {
            return n.isObject() ? new News(n) : NONE;
        }

        private static List<Event> events(JsonNode arr) {
            List<Event> out = new ArrayList<Event>();
            for (JsonNode n : arr) out.add(new Event(n));
            return Collections.unmodifiableList(out);
        }
    }

    private Lobby() {
    }

    // ------------------------------------------------------------------ дії

    public static Lists list() throws IOException {
        return new Lists(Friends.ask("lobby_list"));
    }

    public static List<World> history() throws IOException {
        return worlds(Friends.ask("lobby_history").path("items"));
    }

    public static Page page(String id) throws IOException {
        return new Page(Friends.ask("lobby_get", "id", id));
    }

    /** Лише дані лоббі для картки в чаті: запитання на сторінці залишаються непрочитаними. */
    public static World peek(String id) throws IOException {
        return new World(Friends.ask("lobby_get", "id", id, "peek", "1").path("world"));
    }

    /** Адреса світу; сервер запам'ятовує відвідини. Закритий світ: помилка {@code lobby_closed}. */
    public static String join(String id) throws IOException {
        return Friends.ask("lobby_join", "id", id).path("address").asText("");
    }

    /**
     * 22.12.2026 (гаммер: «сторінка лоббі має бути мінімальна»): сторінка цієї збірки ще до відкриття світу або та, що вже є.
     * Далі {@link #set} і {@link #shot}.
     */
    public static World create(Instance in) throws IOException {
        String[] ld = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, in);
        String key = BuildId.ensure(in.getDir()), mc = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(in);
        return new World(Friends.ask("lobby_new", "title", plainTitle(in.getTitle()), "key", key, "mc", mc == null ? "" : mc,
                "loader", ld == null || ld.length == 0 ? "" : ld[0], "pack_id", key).path("world"));
    }

    /** Чи це сторінка цієї моєї збірки. */
    public static boolean isOf(World w, Instance in) {
        String id = in == null ? null : BuildId.of(in.getDir());
        return id != null && id.equals(w.packId);
    }

    /** Картинка сторінки (JPEG), 0: фон. Лише з входом: сторінку «для друзів» решта не бачить. */
    public static byte[] image(String id, int n, boolean thumb) throws IOException {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) throw new ServerAccount.AccountException("token_invalid", 0, null);
        return FriendTransfer.bytes("lobby_img", 8 * 1024 * 1024, "token", l.token, "id", id, "n", String.valueOf(n), "t", thumb ? "1" : "0");
    }

    public static void shot(String id, int n, byte[] jpeg) throws IOException {
        FriendTransfer.post("lobby_shot", id, n, jpeg);
    }

    public static void shotDelete(String id, int n) throws IOException {
        Friends.ask("lobby_shot_del", "id", id, "n", String.valueOf(n));
    }

    /** Назва (порожня: як у збірки) і опис. */
    public static void text(String id, String name, String about) throws IOException {
        Friends.act("lobby_set", "id", id, "name", name, "about", about);
    }

    /** {@code field}: about, next (с, 0: прибрати) або mode (all, friends). */
    public static void set(String id, String field, String value) throws IOException {
        Friends.act("lobby_set", "id", id, field, value);
    }

    public static void delete(String id) throws IOException {
        Friends.act("lobby_del", "id", id);
    }

    /** «Попросити відкрити»: господар отримає сповіщення, а я, коли світ відкриється. */
    public static void want(String id, boolean on) throws IOException {
        Friends.act("lobby_want", "id", id, "on", on ? "1" : "0");
    }

    public static void say(String id, String text) throws IOException {
        Friends.act("lobby_say", "id", id, "text", text);
    }

    public static void unsay(long cid) throws IOException {
        Friends.act("lobby_unsay", "cid", String.valueOf(cid));
    }

    /** {@code cid} 0: скарга на сам світ. */
    public static void report(String id, long cid, String reason) throws IOException {
        Friends.act("lobby_report", "id", id, "cid", String.valueOf(cid), "reason", reason);
    }

    public static void ban(String nick, boolean on) throws IOException {
        Friends.act("lobby_ban", "nick", nick, "on", on ? "1" : "0");
    }

    public static void hide(String id, boolean on) throws IOException {
        Friends.act("lobby_mod", "id", id, "op", on ? "hide" : "show");
    }

    public static void seen(String id) throws IOException {
        Friends.ask("lobby_seen", "id", id);
    }

    // ------------------------------------------------------------------ мій світ

    /** Збірки, наступний світ яких буде «Для всіх»: ім'я збірки -> файл збірки на сервері. Лише до закриття світу. */
    private static final Map<String, String> FOR_ALL = new ConcurrentHashMap<String, String>();
    private static volatile Instance hosting;
    /** Для якої адреси вже пробували назвати сторінку: раз на 30 с, доки не вийде. */
    private static volatile String told = "";
    private static volatile long toldAt;
    /** Чому «Для всіх» не вийшло (код помилки): світ відкрито для друзів. Читає вікно. */
    private static volatile java.util.function.Consumer<String> failed;

    /** Наступний світ цієї збірки: для всіх (файл збірки {@code share}) чи лише для друзів ({@code null}). */
    public static void next(Instance in, String share) {
        if (share == null) FOR_ALL.remove(in.getName());
        else FOR_ALL.put(in.getName(), share);
        told = "";
    }

    public static boolean forAll(Instance in) {
        return in != null && FOR_ALL.containsKey(in.getName());
    }

    public static void onFail(java.util.function.Consumer<String> c) {
        failed = c;
    }

    /** Збірка, чий світ зараз відкритий, або null. */
    public static Instance hosting() {
        return Friends.myWorld() == null ? null : hosting;
    }

    static void opening(Instance in) {
        hosting = in;
    }

    /** Після кожного свіжого стану: мій світ відкрито, а сервер ще не знає, чия це сторінка. Мережа, не потік Swing. */
    static void host(Friends.World w, Friends.State s) {
        final Instance in = hosting;
        if (w == null) {
            told = "";
            return;
        }
        if (in == null || !s.lobby.open.isEmpty() || w.address.equals(told) && System.currentTimeMillis() - toldAt < (refused ? REFUSED_MS : 30_000)) return;
        told = w.address;
        toldAt = System.currentTimeMillis();
        refused = false;
        String share = FOR_ALL.get(in.getName());
        try {
            open(in, w, share);
        } catch (ServerAccount.AccountException e) {
            log.info("Lobby: the world page was not opened: " + e.code);
            if (share == null) {
                refused = true;
                return;
            }
            FOR_ALL.remove(in.getName());
            java.util.function.Consumer<String> f = failed;
            if (f != null) f.accept(e.code);
            try {
                open(in, w, null); // друзі все одно побачать
            } catch (IOException | RuntimeException x) {
                log.log(Level.INFO, "Lobby: the world page for friends was not opened", x);
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Lobby: the world page was not opened", e);
        }
    }

    /** 27.12.2026: сервер не прийняв сторінку світу: той самий запит раз на 45 с нічого не змінить. */
    private static final long REFUSED_MS = 10 * 60_000L;
    private static volatile boolean refused;

    /** Назву збірки перевіряє той самий фільтр, що і чат: «MyPack.net» для нього посилання. Крапка зникає лише на сторінці світу. */
    static String plainTitle(String title) {
        return title == null ? "" : title.replaceAll("(?i)[a-z][a-z0-9+.-]*://|\\bwww[.]", "").replaceAll("[.](?=\\p{L})", " ");
    }

    private static void open(Instance in, Friends.World w, String share) throws IOException {
        String[] ld = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, in);
        String key = BuildId.ensure(in.getDir());
        Friends.act("lobby_open", "world", w.address, "title", plainTitle(in.getTitle()), "key", key == null || key.isEmpty() ? in.getName() : key,
                "mc", w.mc, "loader", ld == null || ld.length == 0 ? "" : ld[0], "pack_id", key == null ? "" : key,
                "mode", share == null ? "friends" : "all", "share", share == null ? "" : share);
    }
}
