/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.manage.DescTranslate;
import com.gummer.launcher.util.LauncherUa;
import lombok.extern.java.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * 19.12.2026 (гаммер: «Чому не зробити запрос/відповідь? З дискорду написали - дискорд стукає на сервер - сервер
 * отримав - сам послав запит в лаунчер на оновлення. І навпаки. Найдебільніше це коли панель сама шле запит на своє
 * оновлення»; «підключи його всюди, де лаунчер отак по дибільному сам шось в когось питає»).
 *
 * <p>Одне постійне з'єднання (Server-Sent Events) з {@value #URL} (служба gc-social-push на node01). Сервер шле лише
 * підказки без вмісту: {@code chat} (змінився загальний чат) і {@code me} (щось нове саме в мене: особисте, заявка,
 * запрошення, «Попроситись у гру», друг зайшов чи почав гру). Тоді лаунчер одразу бере свіже звичайним запитом
 * ({@link Community}, {@link Friends}, розмова в «Повідомленнях»), а часті опитування, поки з'єднання живе, вимкнено.
 * Обірвалось: опитування як раніше, а з'єднання відновлюється з паузою від 2 с до 2 хв.</p>
 *
 * <p>Хто я: квиток від сервера (дія {@code push_ticket} з токеном входу, 24 год) у заголовку {@code X-GC-Push}. Без
 * входу лише {@code chat}.</p>
 *
 * <p>Підтримка (19.12.2026, гаммер: «не має лаунчер весь час моніторити такі речі, має бути обсервер»): заголовок
 * {@code X-GC-Support} з хешем контакту Chatwoot ({@link #setSupport}), підказка {@code support}, коли адміністрація
 * відповіла. Працює і без акаунта.</p>
 *
 * <p>Переклад (25.12.2026, гаммер: «нахуя їх постійно перепитувати? Про обсервер чув?»): заголовок {@code X-GC-Words},
 * підказка {@code words} з відбитками щойно перекладених текстів; потрібне забирає {@link DescTranslate#arrived}.</p>
 */
@Log
public final class Push {

    public static final String URL = "https://skin.gummercraft.fun/api/launcher/push";
    /** Сервер шле «пульс» раз на 25 с: довша тиша означає, що з'єднання мертве. */
    private static final int READ_TIMEOUT_MS = 70_000;
    private static final int TIMEOUT_MS = 15_000;
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

    private static volatile boolean connected, authed, supported;
    /** 27.12.2026: посилання «Гра з другом», за яким чекаємо світ ({@link PlayLink}), і чи сервер його знає. */
    private static volatile String playTopic;
    private static volatile boolean playing;
    /** Хеш контакту підтримки цього гравця або null (звернень ще не було). */
    private static volatile String supportTopic;
    private static volatile ServerAccount api;
    /** Номер чинного з'єднання: потік зі старим номером (попередній акаунт) мовчки закінчується. */
    private static volatile int generation;
    private static volatile String ticket, ticketNick, connectedNick;
    private static volatile long ticketUntil;
    private static boolean started;
    private static final List<Runnable> stateListeners = new CopyOnWriteArrayList<Runnable>();
    private static final List<Runnable> meListeners = new CopyOnWriteArrayList<Runnable>();
    private static final List<Runnable> supportListeners = new CopyOnWriteArrayList<Runnable>();
    private static final List<Runnable> hostListeners = new CopyOnWriteArrayList<Runnable>();

    private Push() {
    }

    /** Один раз з лаунчера, після {@link Friends#start} і {@link Community#start}. */
    public static synchronized void start(Properties launcherProperties) {
        if (started) return;
        started = true;
        api = new ServerAccount(launcherProperties);
        // вхід чи вихід з акаунта: перепідключитись з квитком нового гравця (або без нього)
        Friends.addListener(() -> {
            ServerAccount.Login l = ServerAccount.saved();
            String nick = l != null ? l.nick : null;
            String was = connectedNick;
            if (connected && (nick == null ? was != null : !nick.equals(was))) reconnect();
        });
        // 19.12.2026: і одразу за самим входом чи виходом, не чекаючи списку друзів
        ServerAccount.addAccountListener(Push::reconnect);
        spawn();
    }

    private static synchronized void spawn() {
        final int my = ++generation;
        Thread t = new Thread(() -> loop(my), "GummerCraft push");
        t.setDaemon(true);
        t.start();
    }

    /** З'єднання живе: чат приходить сам, часто питати не треба. */
    public static boolean connected() {
        return connected;
    }

    /** З'єднання живе і сервер знає, хто я: особисті, заявки і запрошення приходять самі. */
    public static boolean authed() {
        return connected && authed;
    }

    /** З'єднання живе і сервер знає контакт підтримки: нові відповіді приходять самі. */
    public static boolean support() {
        return connected && supported;
    }

    /** Контакт підтримки гравця ({@code source_id} Chatwoot) або null. Новий: перепідключитись з ним. */
    public static void setSupport(String sourceId) {
        String topic = sourceId == null || sourceId.isEmpty() ? null : supportTopic(sourceId);
        synchronized (Push.class) {
            if (topic == null ? supportTopic == null : topic.equals(supportTopic)) return;
            supportTopic = topic;
            if (!started) return;
        }
        reopen();
    }

    /** Посилання, про яке надсилати підказки, або null. Нове: перепідключитись з ним; null просто забувається. */
    static void setPlay(String id) {
        synchronized (Push.class) {
            playTopic = id;
            playing = false;
            if (!started || id == null) return;
        }
        reopen();
    }

    /** З'єднання живе і сервер скаже, коли в посиланні щось зміниться. */
    static boolean play() {
        return connected && playing;
    }

    /** Те саме рахує помічник Chatwoot ({@code helper.py}, {@code push_launcher}). Сам source_id на цей сервер не йде. */
    static String supportTopic(String sourceId) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(("gc-support|" + sourceId).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Нова відповідь підтримки або зміна {@link #support()} (у потоці push). */
    public static void addSupportListener(Runnable r) {
        supportListeners.add(r);
    }

    public static void removeSupportListener(Runnable r) {
        supportListeners.remove(r);
    }

    /** 25.12.2026: нове в розмові з підтримкою ГК хоста (у потоці push). Приходить за акаунтом, тож лише з {@link #authed}. */
    public static void addHostListener(Runnable r) {
        hostListeners.add(r);
    }

    public static void removeHostListener(Runnable r) {
        hostListeners.remove(r);
    }

    /** Зміна {@link #connected()} (у потоці push). */
    public static void addStateListener(Runnable r) {
        stateListeners.add(r);
    }

    /** Підказка «щось нове в мене» (у потоці push). */
    public static void addMeListener(Runnable r) {
        meListeners.add(r);
    }

    public static void removeMeListener(Runnable r) {
        meListeners.remove(r);
    }

    /**
     * Нове з'єднання одразу (новий вхід, новий квиток). Старе не обривається звідси: {@code disconnect()} з іншого потоку
     * чекає, поки той дочитає рядок, тобто до «пульсу» сервера (у пробі 19.12.2026 22 с). Старий потік сам закриє його на
     * найближчому рядку, а його підказки вже не враховуються.
     */
    public static void reconnect() {
        ticket = null;
        reopen();
    }

    private static void reopen() {
        setConnected(false, false, false);
        spawn();
    }

    private static void loop(int my) {
        long pause = 2000;
        while (my == generation) {
            long started = System.currentTimeMillis();
            try {
                once(my);
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Push connection ended", e);
            }
            if (my != generation) return;
            setConnected(false, false, false);
            // довге з'єднання обірвалось (сервер перезапустився, мережа): скоро знову; одразу падає: пауза росте
            boolean was = System.currentTimeMillis() - started > 60_000;
            pause = was ? 2000 : Math.min(pause * 2, 120_000);
            try {
                // перезапуск служби обриває всі лаунчери в ту саму мить: назад вони йдуть протягом ~8 с, а не всі за 1 с
                Thread.sleep(was ? 1000 + ThreadLocalRandom.current().nextLong(8000) : pause + ThreadLocalRandom.current().nextLong(pause / 2 + 1));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static String ticketFor(ServerAccount.Login l) {
        long now = System.currentTimeMillis() / 1000;
        if (ticket != null && l.nick.equals(ticketNick) && now < ticketUntil - 600) return ticket;
        try {
            JsonNode n = api.social(l, "push_ticket", TIMEOUT_MS);
            String t = n.path("t").asText("");
            if (t.isEmpty()) return null;
            ticket = t;
            ticketNick = l.nick;
            ticketUntil = n.path("until").asLong(now + 3600);
            return t;
        } catch (IOException | RuntimeException e) {
            // сервер ще без push_ticket чи мережа: з'єднання без входу (лише чат), друзі як раніше опитуванням
            log.log(Level.FINE, "Push ticket failed", e);
            return null;
        }
    }

    private static void once(int my) throws IOException {
        ServerAccount.Login l = ServerAccount.saved();
        String t = l != null ? ticketFor(l) : null;
        HttpURLConnection c = (HttpURLConnection) new URL(URL).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(READ_TIMEOUT_MS);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
        c.setRequestProperty("Accept", "text/event-stream");
        c.setRequestProperty("Cache-Control", "no-cache");
        c.setRequestProperty("X-GC-Rich", "1"); // 22.12.2026: наліпки і картки в чаті як є, а не словами
        c.setRequestProperty("X-GC-Files", "1"); // 27.12.2026: надіслані скіни, схематики і світи карткою
        c.setRequestProperty("X-GC-Words", "1");
        if (t != null) c.setRequestProperty("X-GC-Push", t);
        String sup = supportTopic;
        if (sup != null) c.setRequestProperty("X-GC-Support", sup);
        String play = playTopic;
        if (play != null) c.setRequestProperty("X-GC-Play", play);
        int code = c.getResponseCode();
        if (code == 401) {
            ticket = null; // прострочений квиток: наступна спроба з новим
            throw new IOException("push ticket refused");
        }
        if (code != 200) throw new IOException("push HTTP " + code);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String event = null, data = null, line;
            while ((line = in.readLine()) != null) {
                if (my != generation) return;
                if (line.isEmpty()) {
                    if (event != null) dispatch(event, data, l);
                    event = null;
                    data = null;
                } else if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    data = line.substring(5).trim();
                }
            }
        } finally {
            c.disconnect();
        }
    }

    private static void dispatch(String event, String data, ServerAccount.Login l) {
        switch (event) {
            case "hello":
                connectedNick = l != null ? l.nick : null;
                List<String> got = java.util.Arrays.asList((data == null ? "" : data).split(" "));
                boolean me = got.contains("me"), sup = got.contains("support");
                playing = got.contains("play");
                setConnected(true, me, sup);
                if (playing) PlayLink.changed(); // поки з'єднання не було, світ міг відкритись
                DescTranslate.reconnected();
                log.info("Push connected" + (me ? " as " + connectedNick : " (chat only)") + (sup ? ", with support" : ""));
                break;
            case "chat":
                JsonNode chat = data != null && data.startsWith("{") ? parse(data) : null;
                if (chat != null) Community.pushedChat(chat);
                else Community.pushedChat(); // служба вмісту не забрала: питаємо самі
                break;
            case "me":
                Friends.refreshNow();
                fire(meListeners);
                break;
            case "typing": // 22.12.2026: «пише…» в особистих і паті
                JsonNode who = data == null ? null : parse(data);
                if (who != null) Plus.typing(who);
                break;
            case "play": // 27.12.2026: у того, хто дав посилання, відкрився світ чи змінилась збірка
                PlayLink.changed();
                break;
            case "support":
                fire(supportListeners);
                break;
            case "host": // 25.12.2026: розмова з підтримкою ГК хоста
                fire(hostListeners);
                break;
            case "words": // 25.12.2026: готові переклади
                JsonNode w = data == null ? null : parse(data);
                if (w == null) break;
                List<String> prints = new java.util.ArrayList<String>();
                for (JsonNode p : w.path("p")) prints.add(p.asText());
                DescTranslate.arrived(w.path("l").asText(), prints);
                break;
            default:
                break;
        }
    }

    private static JsonNode parse(String data) {
        try {
            JsonNode n = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(data));
            return n != null && n.isObject() ? n : null;
        } catch (IOException e) {
            log.log(Level.FINE, "Push data not parsed", e);
            return null;
        }
    }

    private static void setConnected(boolean on, boolean me, boolean sup) {
        boolean changed = connected != on || authed != me, supChanged = supported != sup;
        connected = on;
        authed = me;
        supported = sup;
        if (changed) {
            if (!on) log.info("Push disconnected, polling as before");
            fire(stateListeners);
        }
        if (supChanged) fire(supportListeners);
    }

    private static void fire(List<Runnable> listeners) {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.FINE, "Push listener failed", e);
            }
        }
    }
}
