/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.server.ServerPing;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * 27.12.2026 (гаммер: «Ранній старт гри в друга - робимо»): друг пустив, а його світ ще не відкрито. Гра гостя запускається
 * одразу з умовною адресою {@link #HOLD}, вантажиться і чекає на екрані входу (агент, {@code hold}). Щойно світ з'явився,
 * лаунчер шукає його у своїй мережі ({@link NearWorld}), інакше бере адресу в інтернеті, і пише її грі в файл керування.
 */
@Log
public final class EarlyJoin {

    /** Порт 1 ніхто не слухає: якщо агент не спрацював, гра одразу скаже, що не змогла з'єднатись, а не зависне. */
    public static final String HOLD = "127.0.0.1:1";
    /**
     * Скільки гра чекає світ, рахуючи від її екрана входу; далі закривається сама (гаммер: «Чи буде вічно грузити комп?»).
     * Лише у своїй мережі менше, і гра лишається: друг зі старим лаунчером на запит не відповість, а світ видно в грі.
     */
    static final int WAIT_SEC = 15 * 60, WAIT_NEAR_SEC = 120;

    private static final class Wait {
        final String nick;
        final boolean near;
        String address = "";
        /** Гра вже запущена з цим очікуванням, адресу писати у файл. */
        boolean armed;
        boolean asking;

        Wait(String nick, boolean near) {
            this.nick = nick;
            this.near = near;
        }
    }

    private static final Map<String, Wait> WAITS = new ConcurrentHashMap<String, Wait>();

    private EarlyJoin() {
    }

    /** Наступний запуск збірки не чекає, доки гравець {@code nick} відкриє світ: гра вантажиться, а зайде потім. */
    public static synchronized void begin(String instanceName, String nick, boolean nearOnly) {
        WAITS.put(instanceName, new Wait(nick, nearOnly));
        FriendJoin.waitOnNextLaunch(instanceName, nick);
    }

    /** Адреси ще немає, гра чекає (чи ще запускається). */
    public static synchronized boolean waiting(String instanceName) {
        Wait w = instanceName == null ? null : WAITS.get(instanceName);
        return w != null && w.address.isEmpty();
    }

    public static synchronized void forget(String instanceName) {
        if (instanceName != null) WAITS.remove(instanceName);
    }

    /** Світ відкрився ще до старту гри: адреса, з якою її запускати, інакше {@link #HOLD}. */
    public static synchronized String target(Instance instance) {
        Wait w = WAITS.get(instance.getName());
        if (w == null || w.address.isEmpty()) return HOLD;
        WAITS.remove(instance.getName());
        return w.address;
    }

    /** Для {@link LanAgent}: секунди очікування для агента; 0, якщо ця гра не чекає. Далі адреса піде у файл керування. */
    static synchronized int arm(Instance instance) {
        Wait w = instance == null ? null : WAITS.get(instance.getName());
        if (w == null) return 0;
        w.armed = true;
        return w.near ? WAIT_NEAR_SEC : WAIT_SEC;
    }

    /** Після {@link #arm}: закрити гру, якщо світ так і не відкриється. */
    static synchronized boolean leaves(Instance instance) {
        Wait w = WAITS.get(instance.getName());
        return w != null && !w.near;
    }

    /** Друг вийшов з лаунчера чи з гри: гра, яка досі чекає його світ, закриється. Гравець уже скасував вхід: нічого. */
    public static synchronized void leave(Instance instance) {
        Wait w = WAITS.remove(instance.getName());
        if (w != null && w.armed) LanAgent.quit(instance);
    }

    /** Чи гру закрив агент, бо світ не відкрився ({@code latest.log}). Читає файл: не в потоці вікон. */
    public static boolean closed(Instance instance) {
        try {
            File f = new File(new File(instance.getContentDir(), "logs"), "latest.log");
            return f.isFile() && new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("[GummerLAN] closing the game");
        } catch (IOException e) {
            return false;
        }
    }

    /** Після {@link #arm}: адреса з'явилась, поки готувався запуск. */
    static synchronized String ready(Instance instance) {
        Wait w = WAITS.get(instance.getName());
        if (w == null || w.address.isEmpty()) return null;
        WAITS.remove(instance.getName());
        return w.address;
    }

    /**
     * Світ друга видно ({@code address}) або варто пошукати його у своїй мережі ({@code null}). Мережа у фоні; викликати
     * можна скільки завгодно разів, поки {@link #waiting}.
     */
    public static void world(final Instance instance, final String address) {
        final Wait w;
        synchronized (EarlyJoin.class) {
            w = WAITS.get(instance.getName());
            if (w == null || w.asking || !w.address.isEmpty()) return;
            w.asking = true;
        }
        Thread t = new Thread(() -> {
            String to = null;
            try {
                to = address == null || ServerPing.relay(address) ? NearWorld.find(address, address == null ? w.nick : null) : null; // саме цей світ, а не інший того ж гравця
                if (to == null && address != null && !ServerPing.relayLost(address)) to = address;
            } finally {
                give(instance, w, to);
            }
        }, "GummerCraft early join");
        t.setDaemon(true);
        t.start();
    }

    private static synchronized void give(Instance instance, Wait w, String to) {
        w.asking = false;
        if (to == null || WAITS.get(instance.getName()) != w) return;
        w.address = to.trim();
        log.info("The world of " + w.nick + " is open at " + w.address + (w.armed ? ", telling the game" : ", the game is not started yet"));
        if (!w.armed) return;
        WAITS.remove(instance.getName());
        if (LanAgent.join(instance, w.address)) follow(instance, w);
        else lost(w);
    }

    /** Гра не змогла почекати (чужий мод замінив екран входу): нік друга і адреса його світу, щоб зайти вручну. */
    public static volatile BiConsumer<String, String> manual;

    private static void lost(Wait w) {
        log.info("The game did not wait for the world of " + w.nick + ", showing the address");
        BiConsumer<String, String> m = manual;
        if (m != null) m.accept(w.nick, w.address);
    }

    /** Чи пішла гра за адресою: агент пише про це в latest.log. Гра може ще вантажитись, тому чекаємо до її входу. */
    private static void follow(final Instance instance, final Wait w) {
        final File file = new File(new File(instance.getContentDir(), "logs"), "latest.log");
        Thread t = new Thread(() -> {
            long until = System.currentTimeMillis() + 15 * 60_000L;
            try {
                while (System.currentTimeMillis() < until && Uninstall.RUNNING_GAMES.get() > 0) {
                    Thread.sleep(2000);
                    int s = state(file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "");
                    if (s > 0) return;
                    if (s < 0) {
                        lost(w);
                        return;
                    }
                }
            } catch (InterruptedException | IOException e) {
                log.info("Could not see whether the game joined: " + e);
            }
        }, "GummerCraft early join check");
        t.setDaemon(true);
        t.start();
    }

    /** 1: гра взяла адресу або гравець скасував; -1: пішла за умовною адресою і не зайшла; 0: ще вантажиться чи чекає. */
    static int state(String gameLog) {
        if (gameLog.contains("[GummerLAN] the friend's world is open") || gameLog.contains("[GummerLAN] the player does not want to wait")) return 1;
        if (gameLog.contains("[GummerLAN] the game is ready, waiting")) return gameLog.contains("[GummerLAN] could not wait") ? -1 : 0;
        return gameLog.contains("Couldn't connect to server") ? -1 : 0;
    }
}
