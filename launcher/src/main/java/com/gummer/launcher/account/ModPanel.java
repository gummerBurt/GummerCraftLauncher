package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 21.12.2026 (гаммер: «Зроби для модераторів "сторінку адміна", де буде журнал правопорушників (хто матюкався забагато),
 * історія мютів банів та інших покарань загалом, список замючених забанених в лаунчері та інший потрібний адміністрації
 * інструментарій. само собою бачити і користуватись ним мають лише адміни»): дані сторінки модератора (дія
 * {@code mod_panel} у {@code launcherMod.php}). Сервер віддає їх лише модераторам, решті 403 {@code not_mod}.
 * Самі покарання ставить {@link Community#modPunish} і {@link Community#modMute}.
 */
public final class ModPanel {

    /** Сервер пише «назавжди» як 01.01.2100. */
    public static final long FOREVER_AT = 4102444800L;

    private ModPanel() {
    }

    private static JsonNode ask(String op, String... kv) throws IOException {
        String[] a = new String[kv.length + 2];
        a[0] = "op";
        a[1] = op;
        System.arraycopy(kv, 0, a, 2, kv.length);
        return Friends.ask("mod_panel", a);
    }

    /** Хто матюкався: сума матів за {@code days} днів (0: за весь час). */
    public static final class Swearer {
        public final String nick, last;
        public final int n, msgs;
        public final long lastAt, until;
        public final boolean muted, banned;

        Swearer(JsonNode r) {
            nick = r.path("nick").asText("");
            last = r.path("last").asText("");
            n = r.path("n").asInt(0);
            msgs = r.path("msgs").asInt(0);
            lastAt = r.path("last_at").asLong(0);
            until = r.path("until").asLong(0);
            muted = r.path("muted").asBoolean(false);
            banned = r.path("banned").asBoolean(false);
        }
    }

    /** Мут чи бан, що діє зараз. */
    public static final class Punish {
        public final String nick, kind, by, reason;
        public final long until, at;
        public final boolean forever;

        Punish(JsonNode r) {
            nick = r.path("nick").asText("");
            kind = r.path("kind").asText("mute");
            by = r.path("by").asText("");
            reason = r.path("reason").asText("");
            until = r.path("until").asLong(0);
            at = r.path("at").asLong(0);
            forever = r.path("forever").asBoolean(false);
        }

        public boolean ban() {
            return "ban".equals(kind);
        }
    }

    /** Запис журналу дій модераторів. */
    public static final class Entry {
        public final long id, at;
        public final String mod, op, target, text;
        public final int minutes;

        Entry(JsonNode r) {
            id = r.path("id").asLong(0);
            at = r.path("at").asLong(0);
            mod = r.path("mod").asText("");
            op = r.path("op").asText("");
            target = r.path("target").asText("");
            text = r.path("text").asText("");
            minutes = r.path("minutes").asInt(0);
        }
    }

    /** Скарга гравця: kind chat, player, forum, pub, profile. */
    public static final class Report {
        public final String kind, reporter, target, reason, text;
        /** Що видаляти через {@link Community#modRemove} (порожньо: скарга на гравця, а не на щось одне). */
        public final String del, id;
        /** 25.12.2026: картинка в повідомленні чату, на яке скаржаться, або порожньо. */
        public final String img;
        /** Цього вже немає, або воно сховане. */
        public final boolean gone;
        public final long at;

        Report(JsonNode r) {
            img = r.path("img").asText("");
            del = r.path("del").asText("");
            id = r.path("id").asText("");
            gone = r.path("gone").asBoolean(false);
            kind = r.path("kind").asText("");
            reporter = r.path("reporter").asText("");
            target = r.path("target").asText("");
            reason = r.path("reason").asText("");
            text = r.path("text").asText("");
            at = r.path("at").asLong(0);
        }
    }

    /** Мат гравця: коли, скільки слів, де (дія сервера) і текст. */
    public static final class Swear {
        public final long at;
        public final int n;
        public final String src, text;

        Swear(JsonNode r) {
            at = r.path("at").asLong(0);
            n = r.path("n").asInt(0);
            src = r.path("src").asText("");
            text = r.path("text").asText("");
        }
    }

    /** Повідомлення гравця в загальному чаті. */
    public static final class Line {
        public final long at;
        public final String text, img;
        public final boolean hidden;

        Line(JsonNode r) {
            at = r.path("at").asLong(0);
            text = r.path("text").asText("");
            img = r.path("img").asText("");
            hidden = r.path("hidden").asBoolean(false);
        }
    }

    /** Усе про одного гравця. */
    public static final class Player {
        public final String nick;
        public final long registered, seen;
        public final boolean mod;
        /** Мені можна видавати цьому гравцю прикраси (лише творець). */
        public final boolean grant;
        public final Punish punish;
        public final int swears7, swears30, swearsAll;
        public final List<Swear> swears;
        public final List<Entry> log;
        public final List<Report> reports;
        public final List<Line> chat;

        Player(JsonNode r) {
            nick = r.path("nick").asText("");
            registered = r.path("registered").asLong(0);
            seen = r.path("seen").asLong(0);
            mod = r.path("mod").asBoolean(false);
            grant = r.path("grant").asBoolean(false);
            punish = r.path("mute").isObject() ? new Punish(r.path("mute")) : null;
            JsonNode s = r.path("swears");
            swears7 = s.path("d7").asInt(0);
            swears30 = s.path("d30").asInt(0);
            swearsAll = s.path("all").asInt(0);
            List<Swear> sw = new ArrayList<Swear>();
            for (JsonNode x : s.path("last")) sw.add(new Swear(x));
            swears = Collections.unmodifiableList(sw);
            List<Entry> l = new ArrayList<Entry>();
            for (JsonNode x : r.path("log")) l.add(new Entry(x));
            log = Collections.unmodifiableList(l);
            List<Report> rp = new ArrayList<Report>();
            for (JsonNode x : r.path("reports")) rp.add(new Report(x));
            reports = Collections.unmodifiableList(rp);
            List<Line> c = new ArrayList<Line>();
            for (JsonNode x : r.path("chat")) c.add(new Line(x));
            chat = Collections.unmodifiableList(c);
        }
    }

    public static List<Swearer> swearers(int days) throws IOException {
        List<Swearer> o = new ArrayList<Swearer>();
        for (JsonNode r : ask("swears", "days", String.valueOf(days)).path("rows")) o.add(new Swearer(r));
        return o;
    }

    public static List<Punish> active() throws IOException {
        List<Punish> o = new ArrayList<Punish>();
        for (JsonNode r : ask("active").path("rows")) o.add(new Punish(r));
        return o;
    }

    /** Журнал, нове вгорі; {@code nick} порожній: усі; {@code before} 0: з початку. */
    public static List<Entry> log(String nick, long before) throws IOException {
        List<Entry> o = new ArrayList<Entry>();
        for (JsonNode r : ask("log", "nick", nick == null ? "" : nick, "before", String.valueOf(before)).path("rows")) o.add(new Entry(r));
        return o;
    }

    public static List<Report> reports(int days) throws IOException {
        List<Report> o = new ArrayList<Report>();
        for (JsonNode r : ask("reports", "days", String.valueOf(days)).path("rows")) o.add(new Report(r));
        return o;
    }

    public static Player player(String nick) throws IOException {
        return new Player(ask("player", "nick", nick));
    }

    // ------------------------------------------------------------------ 28.12.2026: скін гравця (launcherModSkin.php)

    /** Скін гравця на одному сервері: {@code srv} gc або dz. */
    public static final class Skin {
        /** Хеш текстури; порожньо: скіна немає, у грі стандартний. */
        public final String srv, tex, by;
        public final boolean slim;
        /** Зараз на гравці те, що залишив модератор {@link #by}, і це можна скасувати. */
        public final boolean back;

        public Skin(String srv, String tex, boolean slim, boolean back, String by) {
            this.srv = srv;
            this.tex = tex;
            this.slim = slim;
            this.back = back;
            this.by = by;
        }
    }

    public static final class Skins {
        public final String nick;
        public final List<Skin> skins;

        Skins(JsonNode r) {
            nick = r.path("nick").asText("");
            List<Skin> l = new ArrayList<Skin>();
            for (JsonNode x : r.path("skins")) {
                l.add(new Skin(x.path("srv").asText(""), x.path("tex").asText(""), x.path("slim").asBoolean(false), x.path("back").asBoolean(false), x.path("by").asText("")));
            }
            skins = Collections.unmodifiableList(l);
        }
    }

    public static Skins skins(String nick) throws IOException {
        return new Skins(Friends.ask("mod_skin", "op", "get", "nick", nick));
    }

    /** Прибрати скін. {@code ban}: цей скін більше ніхто не вдягне з лаунчера. */
    public static Skins skinTake(String nick, String srv, boolean ban) throws IOException {
        return new Skins(Friends.ask("mod_skin", "op", "take", "nick", nick, "srv", srv, "ban", ban ? "1" : "0"));
    }

    /** Інший скін: з каталогу ({@code id} не порожній) або файл PNG. */
    public static Skins skinSet(String nick, String srv, String id, byte[] png, boolean slim, boolean ban) throws IOException {
        String b = ban ? "1" : "0";
        if (!id.isEmpty()) return new Skins(Friends.askLong("mod_skin", "op", "set", "nick", nick, "srv", srv, "ban", b, "mineskin", id));
        return new Skins(Friends.askLong("mod_skin", "op", "set", "nick", nick, "srv", srv, "ban", b, "slim", slim ? "1" : "0",
                "png", java.util.Base64.getEncoder().encodeToString(png)));
    }

    /** Повернути скін, який був до модератора, і зняти з нього заборону. */
    public static Skins skinBack(String nick, String srv) throws IOException {
        return new Skins(Friends.ask("mod_skin", "op", "back", "nick", nick, "srv", srv));
    }
}
