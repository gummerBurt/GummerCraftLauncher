/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.Instance;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 21.12.2026: ігри, які лаунчер запустив і які ще йдуть (процес, його номер, збірка). Потрібно оверлею спільноти поверх
 * гри: він має знати, чиє вікно зараз на передньому плані.
 */
public final class RunningGame {

    private static final Logger log = Logger.getLogger(RunningGame.class.getName());
    private static final CopyOnWriteArrayList<RunningGame> all = new CopyOnWriteArrayList<RunningGame>();
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();

    private final Process process;
    public final long pid;
    /** Коли гру запущено, мс. */
    public final long startedAt = System.currentTimeMillis();
    /** Назва збірки для заголовка оверлею, ніколи не null. */
    public final String title;
    /** Збірка, null у тестах. 21.12.2026: «Грати разом» в оверлеї перевіряє в ній мод для гри разом. */
    public final Instance instance;

    private RunningGame(Process process, long pid, String title, Instance instance) {
        this.process = process;
        this.pid = pid;
        this.title = title == null ? "" : title;
        this.instance = instance;
    }

    public static void started(Process process, Instance instance) {
        String title = "";
        try {
            if (instance != null) title = instance.getTitle() != null ? instance.getTitle() : instance.getName();
        } catch (RuntimeException e) {
            log.log(Level.FINE, "No title for the running game", e);
        }
        all.add(new RunningGame(process, GameWindow.pid(process), title, instance));
        changed();
    }

    static void started(Process process, long pid, String title) {
        all.add(new RunningGame(process, pid, title, null));
        changed();
    }

    public static void ended(Process process) {
        for (RunningGame g : all) if (g.process == process) all.remove(g);
        changed();
    }

    public static boolean any() {
        return !all.isEmpty();
    }

    /** Ігри, що йдуть, остання запущена в кінці. */
    public static List<RunningGame> list() {
        return new ArrayList<RunningGame>(all);
    }

    /** Гра з цим номером процесу або null. */
    public static RunningGame byPid(long pid) {
        if (pid <= 0) return null;
        for (RunningGame g : all) if (g.pid == pid) return g;
        return null;
    }

    /** Гра почалась чи закрилась; кличеться з потоку, що стежить за процесом. */
    public static void addListener(Runnable r) {
        listeners.addIfAbsent(r);
    }

    private static void changed() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Running game listener failed", e); // оверлей не має заважати грі
            }
        }
    }
}
