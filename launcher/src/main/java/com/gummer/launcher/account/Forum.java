/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 21.12.2026 (гаммер: «Форум "Обговорення" ... Дошки: Загальне, Збірки та моди, Допомога, Сервери, Пошук гравців, Творчість,
 * Пропозиції ... "Новини ГаммерКрафту" - туди писатиму тільки я (gummer)»): форум спільноти лаунчера (сервер
 * launcherForum.php). Читати можуть усі, писати ті, хто ввійшов в акаунт GummerCraft. Теми з форум-каналу Discord
 * приходять сюди мостом, і навпаки.
 */
public final class Forum {

    public static final String NEWS = "news", HELP = "help", IDEAS = "ideas";
    /** Дошки форуму в порядку показу (без новин: у них свій розділ). */
    /** Не дошка, а всі разом (без новин): лише для списку. */
    public static final String ALL = "all";
    public static final String[] BOARDS = {"general", "builds", HELP, "servers", "lfg", "art", IDEAS};
    /** Статуси пропозицій; ставить лише гаммер. */
    public static final String[] STATUSES = {"review", "planned", "done", "declined"};
    public static final int TITLE = 80, POST = 4000, LOG_BYTES = 256 * 1024, SHOT_BYTES = 6 * 1024 * 1024;
    /** 21.12.2026: скільки скріншотів можна прикріпити до одного допису (сервер: LF_SHOTS). */
    public static final int SHOTS = 4;
    /** Хто пише новини (як LF_NEWS_BY на сервері). */
    public static final String NEWS_BY = "gummer";

    private static final int TIMEOUT_MS = 15000;

    private Forum() {
    }

    public static boolean signedIn() {
        return ServerAccount.saved() != null;
    }

    /** Я пишу новини і ставлю статуси пропозицій. */
    public static boolean newsWriter() {
        ServerAccount.Login l = ServerAccount.saved();
        return l != null && NEWS_BY.equalsIgnoreCase(l.nick);
    }

    public static final class Topic {
        public final long tid, at, lastAt, solved;
        public final String board, title, lastNick, status;
        /** Початок першого допису одним рядком (порожньо: сервер ще не дає). */
        public final String text;
        public final int replies, views, votes;
        public final boolean pinned, closed, hidden, discord;
        public final Hub.By by;
        /** З входом: я голосував, я підписаний, є непрочитане; на сторінці теми ще модератор, автор новин і моя тема. */
        public final boolean voted, sub, unread, mod, news, mine;
        /**
         * 21.12.2026 (гаммер: «новинам ГК теж дай можливість ставити лайки і коментувати, але коменти як в фейсбуці - видно
         * тільки останні 3»): у списку новин сама новина повністю ({@code null}: сервер ще не дає) і до 3 останніх коментарів.
         */
        public final Post post;
        public final List<Post> last;
        /** 22.12.2026: що прикріплено до першого допису, для мініатюри в списку ({@code null}: нічого). */
        public final Att att;

        Topic(JsonNode n) {
            post = n.has("post") ? new Post(n.path("post")) : null;
            att = n.has("att") ? new Att(n.path("att")) : null;
            List<Post> l = new java.util.ArrayList<Post>();
            for (JsonNode c : n.path("last")) l.add(new Post(c));
            last = java.util.Collections.unmodifiableList(l);
            tid = n.path("tid").asLong(0);
            board = n.path("board").asText("general");
            title = n.path("title").asText("");
            text = n.path("text").asText("");
            at = n.path("at").asLong(0);
            lastAt = n.path("last_at").asLong(0);
            lastNick = n.path("last_nick").asText("");
            replies = n.path("replies").asInt(0);
            views = n.path("views").asInt(0);
            pinned = n.path("pinned").asBoolean(false);
            closed = n.path("closed").asBoolean(false);
            solved = n.path("solved").asLong(0);
            status = n.path("status").asText("");
            votes = n.path("votes").asInt(0);
            hidden = n.path("hidden").asBoolean(false);
            discord = n.path("discord").asBoolean(false);
            by = new Hub.By(n.path("by")).wrote(title, text);
            voted = n.path("voted").asBoolean(false);
            sub = n.path("sub").asBoolean(false);
            unread = n.path("unread").asBoolean(false);
            mod = n.path("mod").asBoolean(false);
            news = n.path("news").asBoolean(false);
            mine = n.path("mine").asBoolean(false);
        }
    }

    /** Вкладення коротко: перший скріншот і публікація з обкладинкою. */
    public static final class Att {
        public final String shot, pub, pubTitle, pubKind, pubBy;
        /** Номер скріншота обкладинки (-1: немає) і час зміни публікації (для кешу картинки). */
        public final int pubShot;
        public final long pubAt;

        Att(JsonNode a) {
            shot = a.path("shot").asText("");
            pub = a.path("pub").asText("");
            pubTitle = a.path("pub_title").asText("");
            pubKind = a.path("pub_kind").asText(Hub.BUILD);
            pubBy = a.path("pub_by").asText("");
            pubShot = a.path("pub_shot").asInt(-1);
            pubAt = a.path("pub_at").asLong(0);
        }
    }

    public static final class Post {
        public final long pid, at, edited;
        public final String text;
        public final Hub.By by;
        public final int likes;
        public final boolean liked, discord;
        /** Вкладення: скрін (номер файла), лог (номер і розмір), збірка чи інтерфейс спільноти. */
        public final String shot, log, pub, pubTitle, pubKind;
        public final Att att;
        /** Усі скріншоти допису по порядку (перший = {@link #shot}); порожній список, якщо їх немає. */
        public final java.util.List<String> shots;
        public final long logSize;
        /** На що відповідь (null: ні на що). */
        public final Quote quote;

        Post(JsonNode n) {
            pid = n.path("pid").asLong(0);
            at = n.path("at").asLong(0);
            edited = n.path("edited").asLong(0);
            text = n.path("text").asText("");
            by = new Hub.By(n.path("by")).wrote(text);
            likes = n.path("likes").asInt(0);
            liked = n.path("liked").asBoolean(false);
            discord = n.path("discord").asBoolean(false);
            JsonNode a = n.path("att");
            att = new Att(a);
            shot = a.path("shot").asText("");
            java.util.List<String> sh = new java.util.ArrayList<String>();
            for (JsonNode s : a.path("shots")) if (!s.asText("").isEmpty() && sh.size() < SHOTS) sh.add(s.asText());
            if (sh.isEmpty() && !shot.isEmpty()) sh.add(shot);
            shots = java.util.Collections.unmodifiableList(sh);
            log = a.path("log").asText("");
            logSize = a.path("log_size").asLong(0);
            pub = a.path("pub").asText("");
            pubTitle = a.path("pub_title").asText("");
            pubKind = a.path("pub_kind").asText(Hub.BUILD);
            quote = n.has("quote") ? new Quote(n.path("quote")) : null;
        }
    }

    public static final class Quote {
        public final long pid;
        public final String nick, text;

        Quote(JsonNode n) {
            pid = n.path("pid").asLong(0);
            nick = n.path("nick").asText("");
            text = n.path("text").asText("");
        }
    }

    public static final class Page {
        public final List<Topic> topics;
        public final int total;
        public final boolean more, canPost;

        Page(JsonNode n) {
            topics = topics(n.path("topics"));
            total = n.path("total").asInt(topics.size());
            more = n.path("more").asBoolean(false);
            canPost = n.path("can_post").asBoolean(true);
        }
    }

    public static final class Talk {
        public final Topic topic;
        public final List<Post> posts;
        /** Найкраща відповідь («Вирішено»), null: немає. */
        public final Post best;
        public final int total, page;
        public final boolean more;

        Talk(JsonNode n) {
            topic = new Topic(n.path("topic"));
            List<Post> l = new ArrayList<Post>();
            for (JsonNode p : n.path("posts")) l.add(new Post(p));
            posts = Collections.unmodifiableList(l);
            best = n.has("best") ? new Post(n.path("best")) : null;
            total = n.path("total").asInt(l.size());
            page = n.path("page").asInt(0);
            more = n.path("more").asBoolean(false);
        }
    }

    /** Тема з новою відповіддю (зі стану друзів, для сповіщення). */
    public static final class Fresh {
        public final long tid, top;
        public final String title, nick;

        Fresh(JsonNode n) {
            tid = n.path("tid").asLong(0);
            top = n.path("top").asLong(0);
            title = n.path("title").asText("");
            nick = n.path("nick").asText("");
        }
    }

    static List<Fresh> fresh(JsonNode arr) {
        List<Fresh> l = new ArrayList<Fresh>();
        for (JsonNode n : arr) l.add(new Fresh(n));
        return Collections.unmodifiableList(l);
    }

    private static List<Topic> topics(JsonNode arr) {
        List<Topic> l = new ArrayList<Topic>();
        for (JsonNode n : arr) l.add(new Topic(n));
        return Collections.unmodifiableList(l);
    }

    // ------------------------------------------------------------------ читання

    /** {@code sort}: active, new, top; {@code only}: порожньо, open, solved чи статус пропозиції. */
    public static Page list(String board, String sort, String only, String q, int page) throws IOException {
        String[] kv = {"board", board, "sort", sort, "only", only == null ? "" : only, "q", q == null ? "" : q, "page", String.valueOf(page)};
        return new Page(signedIn() ? Friends.ask("forum_list", with(kv, "me", "1")) : Friends.api().socialPublic("forum_list", TIMEOUT_MS, kv));
    }

    public static Talk topic(long tid, int page) throws IOException {
        String[] kv = {"tid", String.valueOf(tid), "page", String.valueOf(page)};
        return new Talk(signedIn() ? Friends.ask("forum_topic", with(kv, "me", "1")) : Friends.api().socialPublic("forum_topic", TIMEOUT_MS, kv));
    }

    /**
     * 22.12.2026: клік по новині в стрічці новин (вона там уже вся, тему ніхто не відкриває). Сервер рахує одну адресу
     * один раз, без входу теж; відповідь - скільки переглядів тепер.
     */
    public static int view(long tid) throws IOException {
        return Friends.api().socialPublic("forum_view", TIMEOUT_MS, "tid", String.valueOf(tid)).path("views").asInt(0);
    }

    /** Схожі теми (вирішені з «Допомоги» вище): перед тікетом і новою темою. */
    public static List<Topic> similar(String text, String board) throws IOException {
        return topics(Friends.api().socialPublic("forum_similar", TIMEOUT_MS, "q", text, "board", board == null ? "" : board).path("topics"));
    }

    /** Мої теми (підписки) з позначкою непрочитаного, одною сторінкою. */
    public static Page minePage() throws IOException {
        return new Page(Friends.ask("forum_subs"));
    }

    /** Скрін (JPEG; {@code thumb}: мініатюра 480x270) чи лог (текст). */
    /** 21.12.2026: картинка з особистого повідомлення чи чату паті (лише учасникам розмови, з токеном). */
    public static byte[] chatFile(String aid, boolean thumb, int max) throws IOException {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) throw new ServerAccount.AccountException("token_invalid", 0, null);
        return FriendTransfer.bytes("chat_file", max, "token", l.token, "aid", aid, "t", thumb ? "1" : "0");
    }

    /** 25.12.2026: картинка загального чату; чат читають і без акаунта, тож і токена не треба. Повідомлення сховали: немає і її. */
    public static byte[] chatPic(String aid, boolean thumb, int max) throws IOException {
        return FriendTransfer.bytes("chat_pic", max, "aid", aid, "t", thumb ? "1" : "0");
    }

    public static byte[] file(String aid, boolean thumb, int max) throws IOException {
        return FriendTransfer.bytes("forum_file", max, "aid", aid, "t", thumb ? "1" : "0");
    }

    // ------------------------------------------------------------------ запис

    /** Вкладення до допису: 0 скрін, 1 лог. Повертає номер, який іде в {@link #create} чи {@link #reply}. */
    public static String attach(boolean log, byte[] data) throws IOException {
        return FriendTransfer.post("forum_att", "", log ? 1 : 0, data).path("aid").asText("");
    }

    /** Нова тема; {@code atts}: номери з {@link #attach} через кому; {@code pub}: публікація спільноти. Повертає номер теми. */
    public static long create(String board, String title, String text, String atts, String pub) throws IOException {
        return Friends.ask("forum_new", "board", board, "title", title, "text", text, "atts", atts == null ? "" : atts, "pub", pub == null ? "" : pub)
                .path("tid").asLong(0);
    }

    public static long reply(long tid, String text, long quote, String atts, String pub) throws IOException {
        return Friends.ask("forum_reply", "tid", String.valueOf(tid), "text", text, "quote", String.valueOf(quote), "atts", atts == null ? "" : atts,
                "pub", pub == null ? "" : pub).path("pid").asLong(0);
    }

    /** Правка свого допису; {@code title} (не null) для першого допису міняє і назву теми. */
    public static void edit(long pid, String text, String title) throws IOException {
        if (title == null) Friends.ask("forum_edit", "pid", String.valueOf(pid), "text", text);
        else Friends.ask("forum_edit", "pid", String.valueOf(pid), "text", text, "title", title);
    }

    /** Свій допис (чи будь-який, якщо я модератор). Перший допис ховає всю тему: тоді true. */
    public static boolean delete(long pid) throws IOException {
        return Friends.ask("forum_del", "pid", String.valueOf(pid)).path("topic_gone").asBoolean(false);
    }

    public static void subscribe(long tid, boolean on) throws IOException {
        Friends.ask("forum_sub", "tid", String.valueOf(tid), "on", on ? "1" : "0");
    }

    public static int vote(long tid, boolean on) throws IOException {
        return Friends.ask("forum_vote", "tid", String.valueOf(tid), "on", on ? "1" : "0").path("votes").asInt(0);
    }

    public static int like(long pid, boolean on) throws IOException {
        return Friends.ask("forum_like", "pid", String.valueOf(pid), "on", on ? "1" : "0").path("likes").asInt(0);
    }

    /** Найкраща відповідь у «Допомозі» (автор теми чи модератор); 0 знімає. */
    public static void solve(long tid, long pid) throws IOException {
        Friends.ask("forum_solve", "tid", String.valueOf(tid), "pid", String.valueOf(pid));
    }

    public static void report(long pid, String reason) throws IOException {
        Friends.ask("forum_report", "pid", String.valueOf(pid), "reason", reason);
    }

    /** Модератор: pin, unpin, close, open, hide, unhide; move з дошкою. */
    public static void mod(long tid, String op, String board) throws IOException {
        if (board == null) Friends.ask("forum_mod", "tid", String.valueOf(tid), "op", op);
        else Friends.ask("forum_mod", "tid", String.valueOf(tid), "op", op, "board", board);
    }

    /** Гаммер: статус пропозиції. */
    public static void status(long tid, String status) throws IOException {
        Friends.ask("forum_mod", "tid", String.valueOf(tid), "op", "status", "status", status);
    }

    private static String[] with(String[] kv, String k, String v) {
        String[] out = java.util.Arrays.copyOf(kv, kv.length + 2);
        out[kv.length] = k;
        out[kv.length + 1] = v;
        return out;
    }
}
