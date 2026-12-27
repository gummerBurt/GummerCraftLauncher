/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.java.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

/**
 * 20.12.2026 (гаммер: «сама спільнота з часом переросла в стім»): стрічка друзів. Хто у що грає, хто встановив збірку,
 * хто опублікував щось у спільноті, хто з ким подружився. Події бачать лише друзі ({@code launcherHub.php} на сервері),
 * гравець може вимкнути свою стрічку. Живе на сервері 14 днів.
 */
@Log
public final class Feed {

    /** Подія стрічки. */
    public static final class Event {
        public final long id, at;
        /** play, install, publish, friends */
        public final String kind;
        public final boolean mine;
        public final String nick, uuid, avatar;
        public final List<String> badges;
        public final String title, ver, mc, loader, playKind, pub, other, what;
        public volatile int likes;
        public volatile boolean liked;

        Event(JsonNode n) {
            id = n.path("id").asLong(0);
            at = n.path("at").asLong(0);
            kind = n.path("kind").asText("");
            mine = n.path("mine").asBoolean(false);
            nick = n.path("nick").asText("");
            uuid = n.path("uuid").asText("");
            avatar = n.path("avatar").asText("");
            badges = Community.badgesOf(n.path("b"));
            JsonNode d = n.path("data");
            title = d.path("title").asText("");
            ver = d.path("ver").asText("");
            mc = d.path("mc").asText("");
            loader = d.path("loader").asText("");
            playKind = d.path("pkind").asText("");
            pub = d.path("pub").asText("");
            other = d.path("other").asText("");
            what = d.path("what").asText("");
            likes = n.path("likes").asInt(0);
            liked = n.path("liked").asBoolean(false);
        }
    }

    public static final class Page {
        public final List<Event> events;
        public final boolean more;
        /** Моя стрічка ввімкнена (друзі бачать мої події). */
        public final boolean on;
        public final long now;

        Page(JsonNode n) {
            List<Event> l = new ArrayList<Event>();
            for (JsonNode e : n.path("events")) l.add(new Event(e));
            events = Collections.unmodifiableList(l);
            more = n.path("more").asBoolean(false);
            on = n.path("on").asBoolean(true);
            now = n.path("now").asLong(System.currentTimeMillis() / 1000L);
        }
    }

    private Feed() {
    }

    /** {@code before}: старіші за цю подію, 0: найновіші. */
    public static Page load(long before) throws IOException {
        return load(before, false);
    }

    /** 22.12.2026: стрічка про друзів без моїх власних подій; {@code mine}: лише мої (щоб їх можна було прибрати). */
    public static Page load(long before, boolean mine) throws IOException {
        String whose = mine ? "mine" : "friends";
        return new Page(before > 0 ? Friends.ask("feed_list", "whose", whose, "before", String.valueOf(before)) : Friends.ask("feed_list", "whose", whose));
    }

    public static int like(long id, boolean on) throws IOException {
        return Friends.ask("feed_like", "id", String.valueOf(id), "on", on ? "1" : "0").path("likes").asInt(0);
    }

    public static void delete(long id) throws IOException {
        Friends.ask("feed_del", "id", String.valueOf(id));
    }

    public static void setOn(boolean on) throws IOException {
        Friends.ask("feed_set", "on", on ? "1" : "0");
    }

    /**
     * Записати свою подію у фоні, мовчки: без входу, з вимкненим «друзі бачать, у що я граю» чи без мережі нічого.
     * {@code pub}: номер публікації спільноти (встановив збірку) або порожньо.
     */
    public static void add(final String kind, Friends.Playing p, String pub) {
        add(kind, p, pub, 0, "", "");
    }

    /** {@code sec}: скільки вже зіграно у збірці (0: не казати), {@code src}: звідки модпак, для іконки в «Недавніх збірках». */
    public static void add(final String kind, Friends.Playing p, String pub, long sec, String src, String playId) {
        if (p == null || ServerAccount.saved() == null || !Friends.showPlaying()) return;
        final ObjectNode d = new ObjectMapper().createObjectNode();
        d.put("title", p.title).put("ver", p.ver).put("mc", p.mc).put("loader", p.loader).put("pkind", p.kind);
        if (pub != null && !pub.isEmpty()) d.put("pub", pub);
        if (sec >= 60) d.put("sec", String.valueOf(sec));
        if (src != null && !src.isEmpty()) d.put("src", src);
        if (playId != null && !playId.isEmpty()) d.put("pid", playId); // 27.12.2026: чий це рахунок ({@link com.gummer.launcher.util.PlayTime#id})
        Thread t = new Thread(() -> {
            try {
                Friends.ask("feed_add", "kind", kind, "data", d.toString());
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Feed event not sent", e);
            }
        }, "community-feed");
        t.setDaemon(true);
        t.start();
    }
}
