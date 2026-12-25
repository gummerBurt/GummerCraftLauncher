/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 22.12.2026 (гаммер вибрав 19 ідей брейншторму спільноти): «Шукаю гравців», код запрошення, стеження за збірками, «пише…»,
 * пошук у розмові, «Грають друзі». Сервер: {@code launcherPlus.php} (ті самі дії {@code /api/launcher/s/}).
 */
public final class Plus {
    private Plus() {
    }

    // ------------------------------------------------------------------ «Шукаю гравців»

    /** Картка «Шукаю гравців»: одна на людину, живе 2 години або доки є місця. */
    public static final class Card {
        public final long id, at, until;
        public final Party.Game game;
        /** Скільки людей треба разом з автором і скільки вже є. */
        public final int seats, have;
        public final String text, nick, uuid, avatar;
        public final List<String> badges;
        public final boolean mine;
        /** Мій запит: порожньо, {@code pending}, {@code ok}, {@code no}. */
        public final String asked;

        Card(JsonNode n) {
            id = n.path("id").asLong(0);
            at = n.path("at").asLong(0);
            until = n.path("until").asLong(0);
            game = Party.Game.of(n.path("game"));
            seats = n.path("seats").asInt(2);
            have = n.path("have").asInt(1);
            text = n.path("text").asText("");
            JsonNode b = n.path("by");
            com.gummer.launcher.manage.DescTranslate.wrote(b.path("lang").asText(""), text);
            nick = b.path("nick").asText("");
            uuid = b.path("uuid").asText("");
            avatar = b.path("avatar").asText("");
            badges = Community.badgesOf(b.path("b"));
            mine = n.path("mine").asBoolean(false);
            asked = n.path("asked").asText("");
        }
    }

    /** Хтось проситься в мою картку. */
    public static final class Ask {
        public final long id, at;
        public final String nick, uuid, avatar;

        Ask(JsonNode n) {
            id = n.path("id").asLong(0);
            at = n.path("at").asLong(0);
            nick = n.path("nick").asText("");
            uuid = n.path("uuid").asText("");
            avatar = n.path("avatar").asText("");
        }
    }

    static List<Ask> asks(JsonNode arr) {
        List<Ask> out = new ArrayList<Ask>();
        for (JsonNode n : arr) out.add(new Ask(n));
        return Collections.unmodifiableList(out);
    }

    private static List<Card> cardsOf(JsonNode r) {
        List<Card> out = new ArrayList<Card>();
        for (JsonNode n : r.path("cards")) {
            Card c = new Card(n);
            if (c.game != null) out.add(c);
        }
        return out;
    }

    /** Живі картки; без входу теж можна подивитись. */
    public static List<Card> cards() throws IOException {
        return cardsOf(ServerAccount.saved() != null ? Friends.ask("lfg_list") : Friends.api().socialPublic("lfg_list", 8000));
    }

    public static List<Card> look(Party.Game game, int seats, String text) throws IOException {
        return cardsOf(Friends.act("lfg_set", "data", game.json(), "seats", String.valueOf(seats), "text", text));
    }

    public static List<Card> lookStop() throws IOException {
        return cardsOf(Friends.act("lfg_del"));
    }

    public static List<Card> askIn(long id) throws IOException {
        return cardsOf(Friends.act("lfg_ask", "id", String.valueOf(id)));
    }

    /** Пустити людину: вона одразу в приватному лоббі цієї картки. */
    public static Party answer(long id, String nick, boolean yes) throws IOException {
        return Party.of(Friends.act("lfg_answer", "id", String.valueOf(id), "nick", nick, "accept", yes ? "1" : "0").path("party"));
    }

    public static void report(long id, String reason) throws IOException {
        Friends.act("lfg_report", "id", String.valueOf(id), "reason", reason);
    }

    // ------------------------------------------------------------------ код запрошення

    public static final class Code {
        /** 8 знаків без 0, O, 1, I. */
        public final String code;
        public final long until;
        public final int left;

        Code(JsonNode n) {
            code = n.path("code").asText("");
            until = n.path("until").asLong(0);
            left = n.path("left").asInt(0);
        }

        /** Як його читати вголос: «ABCD-EFGH». */
        public String shown() {
            return code.length() == 8 ? code.substring(0, 4) + "-" + code.substring(4) : code;
        }

        public String link() {
            // код після #: сайт його не отримує і не пише в логи
            boolean uk = "uk".equals(com.skcraft.launcher.util.SharedLocale.getLocale().getLanguage());
            return "https://gummercraft.fun/i/" + (uk ? "" : "?en") + "#" + code;
        }
    }

    public static Code code(boolean fresh) throws IOException {
        return new Code(Friends.ask(fresh ? "code_new" : "code_get"));
    }

    /** Нік того, хто дав код: він уже мій друг. */
    public static String useCode(String code) throws IOException {
        return Friends.act("code_use", "code", code).path("nick").asText("");
    }

    /** Код з того, що вставили: сам код, «ABCD-EFGH» або посилання. null: це не код. */
    public static String codeOf(String pasted) {
        String s = pasted == null ? "" : pasted.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)gummercraft\\.fun/i/?(?:\\?en)?#?([0-9a-z-]{8,9})").matcher(s);
        if (m.find()) s = m.group(1);
        s = s.replace("-", "").replace(" ", "").toUpperCase(java.util.Locale.ROOT);
        return s.matches("[2-9A-HJ-NP-Z]{8}") ? s : null;
    }

    // ------------------------------------------------------------------ стежити

    /** Нове в тих, за ким стежу: версія збірки ({@code pub}) або нова публікація автора ({@code author}). */
    public static final class Fresh {
        public final String k, ref, id, title, nick, news;
        public final long ver;

        Fresh(JsonNode n) {
            k = n.path("k").asText("");
            ref = n.path("ref").asText("");
            id = n.path("id").asText("");
            title = n.path("title").asText("");
            nick = n.path("nick").asText("");
            news = n.path("news").asText("");
            ver = n.path("ver").asLong(0);
        }

        public boolean author() {
            return "author".equals(k);
        }
    }

    static List<Fresh> fresh(JsonNode arr) {
        List<Fresh> out = new ArrayList<Fresh>();
        for (JsonNode n : arr) out.add(new Fresh(n));
        return Collections.unmodifiableList(out);
    }

    public static void follow(String k, String ref, boolean on) throws IOException {
        Friends.act("follow_set", "k", k, "ref", ref, "on", on ? "1" : "0");
    }

    /** Чи стежу за публікацією {@code id} і чи за її автором. */
    public static boolean[] following(String id) throws IOException {
        JsonNode n = Friends.ask("follow_get", "id", id).path("follow");
        return new boolean[]{n.path("pub").asBoolean(false), n.path("author").asBoolean(false)};
    }

    public static void followSeen(Fresh f) throws IOException {
        Friends.act("follow_seen", "k", f.k, "ref", f.ref, "ver", String.valueOf(f.ver));
    }

    // ------------------------------------------------------------------ розмови

    /** Чи показувати друзям, що їхні повідомлення прочитано (взаємно). */
    public static void showRead(boolean on) throws IOException {
        Friends.act("read_set", "on", on ? "1" : "0");
    }

    /** Знайдене в розмові з {@code nick}, нові перші. */
    public static List<JsonNode> find(String nick, String q) throws IOException {
        List<JsonNode> out = new ArrayList<JsonNode>();
        for (JsonNode n : Friends.ask("msg_find", "nick", nick, "q", q).path("messages")) out.add(n);
        return out;
    }

    /** Хто зараз пише мені: ключ {@code dm|нік} або {@code party:номер|нік}, коли сигнал прийшов (мс). */
    private static final java.util.Map<String, Long> typing = new java.util.concurrent.ConcurrentHashMap<String, Long>();
    /** Сигнал живе стільки: співрозмовник повторює його раз на 3 с, доки друкує. */
    private static final long TYPING_MS = 6000;
    private static final List<Runnable> typingListeners = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    static void typing(JsonNode n) {
        String k = n.path("w").asText("") + "|" + n.path("n").asText("").toLowerCase(java.util.Locale.ROOT);
        typing.put(k, System.currentTimeMillis());
        names.put(k, n.path("n").asText(""));
        for (Runnable r : typingListeners) r.run();
    }

    private static final java.util.Map<String, String> names = new java.util.concurrent.ConcurrentHashMap<String, String>();

    public static void addTypingListener(Runnable r) {
        typingListeners.add(r);
    }

    public static void removeTypingListener(Runnable r) {
        typingListeners.remove(r);
    }

    /** Друг {@code nick} саме друкує мені. */
    public static boolean isTyping(String nick) {
        Long t = typing.get("dm|" + nick.toLowerCase(java.util.Locale.ROOT));
        return t != null && System.currentTimeMillis() - t < TYPING_MS;
    }

    /** Хто друкує в чаті цього приватного лоббі. */
    public static List<String> typingInParty(String pid) {
        List<String> out = new ArrayList<String>();
        for (java.util.Map.Entry<String, Long> e : typing.entrySet()) {
            if (e.getKey().startsWith("party:" + pid + "|") && System.currentTimeMillis() - e.getValue() < TYPING_MS) out.add(names.get(e.getKey()));
        }
        return out;
    }

    /** Повідомлення прийшло: «пише…» одразу зникає. */
    public static void typed(String where, String nick) {
        typing.remove(where + "|" + nick.toLowerCase(java.util.Locale.ROOT));
    }

    private static volatile long typingSent;

    /** Я друкую другу {@code nick} або в лоббі {@code pid} (тоді nick null). Не частіше разу на 3 с, помилка нікого не цікавить. */
    public static void iType(final String nick, final String pid) {
        long now = System.currentTimeMillis();
        if (now - typingSent < 3000 || ServerAccount.saved() == null) return;
        typingSent = now;
        Thread t = new Thread(() -> {
            try {
                if (nick == null) Friends.ask("typing", "party", "1", "pid", pid);
                else Friends.ask("typing", "nick", nick);
            } catch (IOException | RuntimeException ignored) {
            }
        }, "typing");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ вечір гри

    private static Party plan(Party p, String action, String... kv) throws IOException {
        String[] all = java.util.Arrays.copyOf(kv, kv.length + 2);
        all[kv.length] = "pid";
        all[kv.length + 1] = p.id;
        return Party.of(Friends.act(action, all).path("party"));
    }

    /** Один час: домовлено; два-чотири: голосування; порожньо: скасувати. */
    public static Party plan(Party p, List<Long> times) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Long t : times) sb.append(sb.length() == 0 ? "" : ",").append(t);
        return plan(p, "plan_set", "times", sb.toString());
    }

    public static Party vote(Party p, int n, boolean on) throws IOException {
        return plan(p, "plan_vote", "n", String.valueOf(n), "on", on ? "1" : "0");
    }

    public static Party pick(Party p, int n) throws IOException {
        return plan(p, "plan_pick", "n", String.valueOf(n));
    }

    public static Party come(Party p, boolean yes) throws IOException {
        return plan(p, "plan_rsvp", "yes", yes ? "1" : "0");
    }

    /** Чи є в мене збірка паті: 100 є, 0 немає. */
    public static void have(Party p, boolean yes) throws IOException {
        plan(p, "plan_have", "pct", yes ? "100" : "0");
    }

    /** Час гри паті: домовлений ({@link #at}) або варіанти, за які голосують. */
    public static final class Plan {
        public final long at;
        public final List<Option> options;

        private Plan(JsonNode n) {
            at = n.path("at").asLong(0);
            List<Option> o = new ArrayList<Option>();
            for (JsonNode x : n.path("opts")) o.add(new Option(x));
            options = Collections.unmodifiableList(o);
        }

        static Plan of(JsonNode n) {
            return n.isObject() ? new Plan(n) : null;
        }
    }

    public static final class Option {
        public final long at;
        public final int votes;
        public final boolean mine;

        Option(JsonNode n) {
            at = n.path("at").asLong(0);
            votes = n.path("n").asInt(0);
            mine = n.path("mine").asBoolean(false);
        }
    }

    // ------------------------------------------------------------------ вітрина

    /** Збірка спільноти і хто з друзів її встановив. */
    public static final class Played {
        public final Hub.Item pub;
        public final List<String> friends;
        public final int count;

        Played(JsonNode n) {
            pub = new Hub.Item(n);
            List<String> f = new ArrayList<String>();
            for (JsonNode x : n.path("friends")) f.add(x.asText(""));
            friends = Collections.unmodifiableList(f);
            count = n.path("friends_n").asInt(f.size());
        }
    }

    /** «Грають друзі»: до 12 збірок, спершу ті, що в найбільшої кількості друзів. */
    public static List<Played> friendsPlay() throws IOException {
        List<Played> out = new ArrayList<Played>();
        for (JsonNode n : Friends.ask("plus_friends").path("items")) out.add(new Played(n));
        return out;
    }
}
