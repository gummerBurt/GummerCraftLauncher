/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 20.12.2026: «Приватне лоббі» (до 22.12.2026 «Грати разом»), до 8 друзів. Один збирає друзів, обирає, у що грають, всі
 * бачать, хто готовий, і мають свій чат. З 22.12.2026 (гаммер: «може я хочу з різними гравцями різні паті») їх у гравця до
 * п'яти одночасно. Стан живе на сервері ({@code launcherHub.php}) і приходить разом зі станом друзів ({@link Friends.State#parties}).
 */
public final class Party {

    public static final class Member {
        public final String nick, uuid, avatar;
        public final List<String> badges;
        public final boolean online, ready, leader, me;
        /** 22.12.2026: вечір гри: 1 «Буду», 0 «Не зможу», -1 ще не відповів; збірка паті: 100 є, 0 немає, -1 невідомо. */
        public final int rsvp, have;
        /** 27.12.2026: як {@link Community.Card#lastSeen}. */
        public final long lastSeen;
        public final Friends.Playing playing;
        public final Friends.World world;

        Member(JsonNode n) {
            nick = n.path("nick").asText("");
            uuid = n.path("uuid").asText("");
            avatar = n.path("avatar").asText("");
            badges = Community.badgesOf(n.path("b"));
            online = n.path("online").asBoolean(false);
            ready = n.path("ready").asBoolean(false);
            leader = n.path("leader").asBoolean(false);
            me = n.path("me").asBoolean(false);
            lastSeen = Community.lastSeen(n);
            rsvp = n.path("rsvp").asInt(-1);
            have = n.path("have").asInt(-1);
            playing = Friends.Playing.of(n.path("playing"));
            JsonNode w = n.path("world");
            world = w.isObject() && !w.path("address").asText("").isEmpty()
                    ? new Friends.World(w.path("address").asText(), w.path("pack").asText(""), w.path("mc").asText("")) : null;
        }
    }

    /** У що грає паті: {@code kind} main, staldayz, own (збірка лідера, файл у {@code share}) або hub (публікація {@code pub}). */
    public static final class Game {
        public final String kind, title, ver, mc, loader, share, pub, packId;

        public Game(String kind, String title, String ver, String mc, String loader, String share, String pub, String packId) {
            this.kind = kind;
            this.title = title == null ? "" : title;
            this.ver = ver == null ? "" : ver;
            this.mc = mc == null ? "" : mc;
            this.loader = loader == null ? "" : loader;
            this.share = share == null ? "" : share;
            this.pub = pub == null ? "" : pub;
            this.packId = packId == null ? "" : packId;
        }

        static Game of(JsonNode n) {
            if (!n.isObject() || n.path("kind").asText("").isEmpty()) return null;
            return new Game(n.path("kind").asText(), n.path("title").asText(""), n.path("ver").asText(""), n.path("mc").asText(""),
                    n.path("loader").asText(""), n.path("share").asText(""), n.path("pub").asText(""), n.path("pack_id").asText(""));
        }

        String json() {
            ObjectNode o = new ObjectMapper().createObjectNode();
            o.put("kind", kind).put("title", title).put("ver", ver).put("mc", mc).put("loader", loader).put("share", share)
                    .put("pub", pub).put("pack_id", packId);
            return o.toString();
        }
    }

    public final String id;
    /** Назва, яку дав лідер, або порожньо. */
    public final String name;
    public final Game game;
    public final List<Member> members;
    /** Кого покликано, але ще не прийшов. */
    public final List<String> invited;
    public final int max;
    /** Номер останнього повідомлення чату паті (лічильник непрочитаних). */
    public final long last;
    /** 22.12.2026: вечір гри (null: не запланований). */
    public final Plus.Plan plan;

    private Party(JsonNode n) {
        plan = Plus.Plan.of(n.path("plan"));
        id = n.path("id").asText("");
        name = n.path("name").asText("");
        game = Game.of(n.path("game"));
        List<Member> ms = new ArrayList<Member>();
        for (JsonNode m : n.path("members")) ms.add(new Member(m));
        members = Collections.unmodifiableList(ms);
        List<String> inv = new ArrayList<String>();
        for (JsonNode i : n.path("invited")) inv.add(i.isObject() ? i.path("nick").asText("") : i.asText(""));
        invited = Collections.unmodifiableList(inv);
        max = n.path("max").asInt(8);
        last = n.path("last").asLong(0);
    }

    static Party of(JsonNode n) {
        return n != null && n.isObject() && !n.path("id").asText("").isEmpty() ? new Party(n) : null;
    }

    static List<Party> list(JsonNode arr) {
        List<Party> out = new ArrayList<Party>();
        for (JsonNode n : arr) {
            Party p = of(n);
            if (p != null) out.add(p);
        }
        return Collections.unmodifiableList(out);
    }

    public Member me() {
        for (Member m : members) if (m.me) return m;
        return null;
    }

    public Member leader() {
        for (Member m : members) if (m.leader) return m;
        return null;
    }

    public boolean iLead() {
        Member m = me();
        return m != null && m.leader;
    }

    /** Запрошення в чуже паті. */
    public static final class Call {
        public final String id, from;
        public final long at;
        public final int count;
        public final Game game;

        Call(JsonNode n) {
            id = n.path("id").asText("");
            from = n.path("from").asText("");
            at = n.path("at").asLong(0);
            count = n.path("count").asInt(1);
            game = Game.of(n.path("game"));
        }
    }

    static List<Call> calls(JsonNode arr) {
        List<Call> out = new ArrayList<Call>();
        for (JsonNode n : arr) out.add(new Call(n));
        return Collections.unmodifiableList(out);
    }

    /** Повідомлення чату паті. */
    public static final class Line {
        public final long id, at;
        public final String nick, text;
        /** 21.12.2026: картинка (номер для chat_file) або порожньо. */
        public final String img;
        public final boolean mine;

        Line(JsonNode n) {
            img = n.path("img").asText("");
            id = n.path("id").asLong(0);
            at = n.path("at").asLong(0);
            nick = n.path("nick").asText("");
            text = n.path("text").asText("");
            mine = n.path("mine").asBoolean(false);
        }

        /** 29.12.2026: моє повідомлення, яке ще в дорозі на сервер ({@code id} від'ємний). */
        public Line(long id, long at, String nick, String text) {
            this.id = id;
            this.at = at;
            this.nick = nick;
            this.text = text;
            img = "";
            mine = true;
        }
    }

    // ------------------------------------------------------------------ дії (усі з оновленням стану друзів одразу після)

    private static Party act(String action, String... kv) throws IOException {
        return of(Friends.act(action, kv).path("party"));
    }

    public static Party create() throws IOException {
        return act("party_new");
    }

    public Party invite(String nick) throws IOException {
        return act("party_invite", "pid", id, "nick", nick);
    }

    public static Party answer(String id, boolean accept) throws IOException {
        return act("party_answer", "id", id, "accept", accept ? "1" : "0");
    }

    public void leave() throws IOException {
        act("party_leave", "pid", id);
    }

    /** Порожньо: лаунчер підписує лоббі друзями. */
    public Party rename(String name) throws IOException {
        return act("party_name", "pid", id, "name", name);
    }

    public Party kick(String nick) throws IOException {
        return act("party_kick", "pid", id, "nick", nick);
    }

    public Party lead(String nick) throws IOException {
        return act("party_lead", "pid", id, "nick", nick);
    }

    public Party ready(boolean on) throws IOException {
        return act("party_ready", "pid", id, "on", on ? "1" : "0");
    }

    /** {@code null}: прибрати гру. */
    public Party setGame(Game g) throws IOException {
        return act("party_game", "pid", id, "data", g == null ? "" : g.json());
    }

    public void say(String text) throws IOException {
        say(text, "");
    }

    /** 21.12.2026: з картинкою ({@code img}: номер з Forum.attach), текст тоді може бути порожнім. */
    public long say(String text, String img) throws IOException {
        return Friends.act("party_say", "pid", id, "text", text, "img", img == null ? "" : img).path("id").asLong(0);
    }

    /** Нові рядки чату паті після {@code after}. */
    public static List<Line> lines(String pid, long after) throws IOException {
        List<Line> out = new ArrayList<Line>();
        for (JsonNode n : Friends.ask("party_get", "pid", pid, "rich", "1", "after", String.valueOf(after)).path("msgs")) out.add(new Line(n));
        return out;
    }

    /** 23.12.2026: старші рядки перед {@code before} (сервер дає по 50), від старшого до новішого; порожньо: це початок. */
    public static List<Line> older(String pid, long before) throws IOException {
        List<Line> out = new ArrayList<Line>();
        for (JsonNode n : Friends.ask("party_get", "pid", pid, "rich", "1", "before", String.valueOf(before)).path("msgs")) {
            Line l = new Line(n);
            if (l.id < before) out.add(l);
        }
        return out;
    }
}
