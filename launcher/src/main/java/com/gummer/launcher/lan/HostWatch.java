/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.lan;

import com.gummer.launcher.account.WorldWatch;
import com.gummer.launcher.manage.JoinClash;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 30.11.2026 (власник: «щоб лаунчер сам повідомляв та допомагав»): для вікна хоста «Гри з другом». Читає новий хвіст
 * {@code logs/latest.log} збірки і каже, що відбувається: гра стартувала, світ відкрито для мережі (чи не вдалося),
 * ретранслятор дав адресу, друг підключається, зайшов, вийшов, світ закрито, гра закрилась.
 *
 * <p>На відміну від {@link WorldWatch} працює і без акаунта GummerCraft (гра з другом поруч чи за адресою e4mc) і нічого
 * нікуди не надсилає: лише події для вікна. Рядки однакові для vanilla, Fabric, Forge і NeoForge 1.8-1.21: «Started serving
 * on», «joined the game», «lost connection», рядки агента {@code [GummerLAN]} і ретранслятора e4mc / e4all.</p>
 */
@Log
public final class HostWatch {

    public enum Event {
        /** Гра пише новий latest.log. */
        STARTED,
        /** Світ відкрито для мережі; значення: порт або порожньо. */
        LAN_OPEN,
        /** Агент не зміг відкрити світ сам (гравець відкриває через Esc). */
        LAN_FAIL,
        /** Адреса від ретранслятора (abc.de.e4mc.link). */
        ADDRESS,
        /** 27.12.2026: світ відкритий, але зв'язку з ретранслятором немає, тунель пробує ще ({@link FriendNet}). */
        ADDRESS_LOST,
        /** Хтось підключається (нік). */
        CONNECTING,
        /** Нік зайшов у світ. */
        JOINED,
        /** Нік вийшов чи не зміг зайти. */
        LEFT,
        /** 28.12.2026: друга не впустив мод хоста; значення «id мода|нік» ({@link com.gummer.launcher.manage.JoinClash}). */
        MOD_CLASH,
        /** Світ закрито (вихід у меню, ретранслятор відпав). */
        WORLD_CLOSED,
        /** Гра закрилась. */
        GAME_CLOSED
    }

    private static final long POLL_MS = 1500L;
    static final Pattern USER = Pattern.compile("Setting user: ([A-Za-z0-9_]{1,16})");
    static final Pattern LAN_OPEN = Pattern.compile(
            "(?i)started serving on (\\d{2,5})|local game hosted on port (\\d{2,5})|\\[GummerLAN\\] world opened for LAN");
    static final Pattern LAN_FAIL = Pattern.compile(
            "\\[GummerLAN\\] (?:opening the world for LAN failed|auto LAN: .*world stays closed|auto LAN failed)");
    static final Pattern ADDRESS_LOST = Pattern.compile("\\[GummerLAN\\] (?:relay connection lost|no internet address yet)");
    static final Pattern CONNECTING = Pattern.compile(
            "letting in '([A-Za-z0-9_]{1,16})'|UUID of player ([A-Za-z0-9_]{1,16}) is");
    /** 28.12.2026: e4mc 6 пише замість адреси {@code [endpointac3r...]}, без скісної риски, і в українській грі вхід друга не впізнавався. */
    static final Pattern JOINED = Pattern.compile(
            "(?:\\]: |\\[CHAT\\] )([A-Za-z0-9_]{1,16}) joined the game|\\]: ([A-Za-z0-9_]{1,16})\\[\\S*\\] logged in with entity id");
    static final Pattern LEFT = Pattern.compile(
            "(?:\\]: |\\[CHAT\\] )([A-Za-z0-9_]{1,16}) (?:left the game|lost connection)");

    private final Instance instance;
    private final long since;
    private final BiConsumer<Event, String> listener;
    private volatile boolean stopped;
    private String me, last = "";
    /** Скільки рядків після «Couldn't place player in world» ще шукати винний мод. */
    private int placing;

    private HostWatch(Instance instance, BiConsumer<Event, String> listener) {
        this.instance = instance;
        this.listener = listener;
        this.since = System.currentTimeMillis();
    }

    /**
     * Почати стежити за грою цієї збірки, яка зараз стартує. Події приходять з фонового потоку.
     *
     * @return зупинка (вікно закрили); без неї потік сам завершується, коли гра закрилась
     */
    public static HostWatch start(Instance instance, BiConsumer<Event, String> listener) {
        HostWatch w = new HostWatch(instance, listener);
        if (instance == null || instance.getContentDir() == null) return w;
        Thread t = new Thread(w::run, "GummerCraft host watch");
        t.setDaemon(true);
        t.start();
        return w;
    }

    public void stop() {
        stopped = true;
    }

    private void run() {
        File file = new File(new File(instance.getContentDir(), "logs"), "latest.log");
        long pos = -1;
        boolean started = false, gameSeen = false;
        StringBuilder tail = new StringBuilder();
        // гра ще може готуватись (завантаження файлів, Java): чекаємо до 30 хв, далі вікно саме вже не потрібне
        long giveUp = since + 30L * 60 * 1000;
        try {
            while (!stopped) {
                try {
                    Thread.sleep(POLL_MS);
                } catch (InterruptedException e) {
                    return;
                }
                int running = Uninstall.RUNNING_GAMES.get();
                if (running > 0) gameSeen = true;
                if (gameSeen && running == 0) {
                    fire(Event.GAME_CLOSED, "");
                    return;
                }
                if (!started && System.currentTimeMillis() > giveUp) return;
                // latest.log минулого запуску не читаємо: гра створює новий на старті
                if (!file.isFile() || file.lastModified() < since - 2000L) continue;
                if (!started) {
                    started = true;
                    fire(Event.STARTED, "");
                }
                long len = file.length();
                if (pos < 0 || len < pos) pos = 0;
                if (len == pos) continue;
                String chunk = read(file, pos, len);
                pos = len;
                tail.append(chunk);
                int nl = tail.lastIndexOf("\n");
                if (nl < 0) continue;
                String lines = tail.substring(0, nl + 1);
                tail.delete(0, nl + 1);
                for (String line : lines.split("\n")) scan(line);
            }
        } catch (RuntimeException e) {
            log.warning("Host watch failed: " + e);
        }
    }

    void scan(String line) {
        Matcher m = USER.matcher(line);
        if (me == null && m.find()) {
            me = m.group(1);
            return;
        }
        if (JoinClash.PLACE.matcher(line).find()) {
            placing = 5;
            return;
        }
        if (placing > 0) {
            placing--;
            m = JoinClash.PAYLOAD.matcher(line);
            if (m.find()) {
                placing = 0;
                fire(Event.MOD_CLASH, m.group(1) + "|" + last);
                return;
            }
        }
        if (LAN_FAIL.matcher(line).find()) {
            fire(Event.LAN_FAIL, "");
            return;
        }
        m = LAN_OPEN.matcher(line);
        if (m.find()) {
            String port = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : "";
            fire(Event.LAN_OPEN, port);
            return;
        }
        m = WorldWatch.OPENED.matcher(line);
        if (m.find()) {
            fire(Event.ADDRESS, m.group(1).toLowerCase(Locale.ROOT));
            return;
        }
        if (ADDRESS_LOST.matcher(line).find()) {
            fire(Event.ADDRESS_LOST, "");
            return;
        }
        if (WorldWatch.CLOSED.matcher(line).find()) {
            fire(Event.WORLD_CLOSED, "");
            return;
        }
        m = JOINED.matcher(line);
        if (m.find()) {
            String nick = m.group(1) != null ? m.group(1) : m.group(2);
            if (!nick.equalsIgnoreCase(me)) fire(Event.JOINED, last = nick);
            return;
        }
        m = CONNECTING.matcher(line);
        if (m.find()) {
            String nick = m.group(1) != null ? m.group(1) : m.group(2);
            if (!nick.equalsIgnoreCase(me)) fire(Event.CONNECTING, last = nick);
            return;
        }
        m = LEFT.matcher(line);
        if (m.find() && !m.group(1).equalsIgnoreCase(me)) fire(Event.LEFT, m.group(1));
    }

    private void fire(Event e, String value) {
        if (stopped) return;
        try {
            listener.accept(e, value);
        } catch (RuntimeException ex) {
            log.info("Host watch listener failed: " + ex);
        }
    }

    /** Нові байти файлу, не більше 1 МБ за раз. */
    private static String read(File f, long from, long to) {
        long start = Math.max(from, to - (1 << 20));
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] buf = new byte[(int) (to - start)];
            raf.seek(start);
            raf.readFully(buf);
            return new String(buf, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
