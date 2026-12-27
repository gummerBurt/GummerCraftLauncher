/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 27.12.2026 (гаммер: «нехай буде і посилання і так як є - на вибір»): посилання «Гра з другом», {@value #SITE}. Веде до
 * гравця та його збірки, а не на адресу світу: адреса нова після кожного запуску, а посилання те саме 7 днів. Другу
 * акаунт ГК не потрібен. Сервер: {@code launcherSocial.php}, дії {@code play_new}, {@code play_info}, {@code play_pack}.
 *
 * <p>Гість, який чекає світ, нікого не перепитує: сервер шле підказку {@code play} ({@link Push#setPlay}), і лаунчер питає
 * один раз. Лише без з'єднання з {@link Push} він питає раз на {@value #SLOW_SEC} с.</p>
 */
@Log
public final class PlayLink {

    public static final String SITE = "https://gummercraft.fun/g/";
    private static final Pattern LINK = Pattern.compile("(?:gummercraft://play/|(?<![0-9a-z.-])(?:www[.])?gummercraft[.]fun/g/?(?:[?]en)?#)([0-9a-f]{24})(?![0-9a-z])",
            Pattern.CASE_INSENSITIVE);
    private static final int TIMEOUT_MS = 15_000, SLOW_SEC = 20;

    private PlayLink() {
    }

    /** Номер посилання з тексту або null. */
    public static String id(String text) {
        if (text == null || text.length() > 4000) return null;
        Matcher m = LINK.matcher(text);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : null;
    }

    /** Номер після #: сайт його не отримує і не пише в логи. */
    public static String url(String id) {
        boolean uk = "uk".equals(com.skcraft.launcher.util.SharedLocale.getLocale().getLanguage());
        return SITE + (uk ? "" : "?en") + "#" + id;
    }

    public static final class Info {
        public final String id, from, pack, packId, mc, loader, sha;
        public final long size, expires;
        /** Файл збірки вже на сервері; друг у мережі; грає в цій збірці; грає в іншій. */
        public final boolean ready, online, game, other;
        /** Світ цієї збірки, відкритий зараз, або null. */
        public final Friends.World world;

        Info(JsonNode n) {
            id = n.path("id").asText("");
            from = n.path("from").asText("");
            pack = n.path("pack").asText("").replaceAll("\\p{Cntrl}", " ").trim();
            packId = n.path("pack_id").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            sha = n.path("sha").asText("");
            size = n.path("size").asLong(0);
            expires = n.path("expires").asLong(0);
            ready = n.path("ready").asBoolean();
            online = n.path("online").asBoolean();
            game = n.path("game").asBoolean();
            other = n.path("other").asBoolean();
            JsonNode w = n.path("world");
            String a = w.path("address").asText("");
            world = a.matches("[a-z0-9][a-z0-9.-]{0,90}[.][a-z]{2,24}(:[0-9]{2,5})?") ? new Friends.World(a, w.path("pack").asText(""), w.path("mc").asText("")) : null;
        }

        /**
         * Як запрошення: те саме встановлення, перевірка файлу і пам'ять, яка збірка звідки. Друг змінив моди: номер інший,
         * і збірка встановлюється заново, а не береться стара.
         */
        public Friends.Invite toInvite() {
            String[] b = BuildId.parse(packId);
            Friends.Invite i = new Friends.Invite(id + (b == null ? "" : "." + b[1]), from, pack, packId, mc, loader, 0, expires, "accepted", online, world);
            i.packReady = ready;
            i.packSize = size;
            i.packSha = sha;
            return i;
        }
    }

    /** Мережа: не з потоку вікна. Немає чи минуло 7 днів: {@code play_gone}. */
    public static Info info(String id) throws IOException {
        Info i = new Info(Friends.api().socialPublic("play_info", TIMEOUT_MS, "id", id));
        if (i.id.isEmpty() || i.from.isEmpty() || i.pack.isEmpty()) throw FriendTransfer.error("server_error");
        return i;
    }

    /** Файл збірки з перевіркою розміру і SHA-256. */
    public static void download(Info i, File to, LongConsumer got) throws IOException, InterruptedException {
        FriendTransfer.downloadOpen("play_pack", i.id, i.size, i.sha, to, got);
    }

    public static final class Made {
        public final String id;
        /** Ті самі моди вже на сервері: файл слати не треба. */
        public final boolean ready;

        Made(JsonNode n) {
            id = n.path("id").asText("");
            ready = n.path("ready").asBoolean();
        }
    }

    /** Моє посилання на цю збірку: одне на збірку, те саме щоразу. Потрібен вхід в акаунт. */
    public static Made make(String pack, String packId, String mc, String loader) throws IOException {
        Made m = new Made(Friends.ask("play_new", "pack", pack, "pack_id", packId, "mc", mc == null ? "" : mc, "loader", loader == null ? "" : loader));
        if (id("gummercraft://play/" + m.id) == null) throw FriendTransfer.error("server_error");
        return m;
    }

    // ------------------------------------------------------------------ гість чекає світ

    private static final List<Runnable> WATCHERS = new CopyOnWriteArrayList<Runnable>();
    private static volatile String watched;
    private static volatile Info last;
    private static Thread slow;

    /** Стежити за цим посиланням, поки не {@link #unwatch}. {@code on} кличеться з фонового потоку. */
    public static synchronized void watch(Info first, Runnable on) {
        if (!first.id.equals(watched)) {
            watched = first.id;
            last = first;
            Push.setPlay(first.id);
        }
        WATCHERS.add(on);
        if (slow != null) return;
        slow = new Thread(PlayLink::withoutPush, "GummerCraft play link");
        slow.setDaemon(true);
        slow.start();
    }

    public static synchronized void unwatch(Runnable on) {
        WATCHERS.remove(on);
        if (!WATCHERS.isEmpty() || watched == null) return;
        watched = null;
        Push.setPlay(null);
        if (slow != null) slow.interrupt();
        slow = null;
    }

    /** Останнє відоме про посилання, за яким стежимо, або null. */
    public static Info now(String id) {
        Info i = last;
        return i != null && i.id.equals(id) ? i : null;
    }

    private static void withoutPush() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(SLOW_SEC * 1000L);
                if (!Push.play()) changed();
            }
        } catch (InterruptedException e) {
            // більше ніхто не чекає
        }
    }

    /** Підказка сервера: у того, хто кличе, щось змінилось (або з'єднання щойно відновилось). Мережа. */
    static void changed() {
        String id = watched;
        if (id == null) return;
        try {
            Info i = info(id);
            if (id.equals(watched)) last = i;
        } catch (IOException | RuntimeException e) {
            log.info("Play link was not refreshed: " + e);
            return;
        }
        for (Runnable r : WATCHERS) r.run();
    }
}
