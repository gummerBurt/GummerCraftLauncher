/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.util;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import java.util.Collection;
import java.util.logging.Level;

/**
 * 29.11.2026: скільки награно на збірці (власник: «в збірках варто писати, скільки гравець на якій збірці зіграв»;
 * «старі награні години не вгадуй, лише нові, після апдейту»). Лаунчер рахує час від запуску гри до закриття процесу
 * і додає до {@link Instance#getPlaySeconds()} у instance.json. Показ: «Встановлені», «Робочий стіл».
 */
@Log
public final class PlayTime {

    /** Коротші запуски (гра впала на старті) не рахуються. */
    static final long MIN_MS = 10_000L;

    private PlayTime() {
    }

    /** Додати час одного запуску гри і записати instance.json. */
    public static void add(Instance instance, long elapsedMs) {
        if (instance == null || elapsedMs < MIN_MS) return;
        try {
            instance.setPlaySeconds(Math.max(0, instance.getPlaySeconds()) + elapsedMs / 1000L);
            Persistence.commitAndForget(instance);
            log.info("Play time of " + instance.getName() + ": +" + elapsedMs / 1000L + " s, " + instance.getPlaySeconds() + " s in total");
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Could not save the play time", e);
        }
    }

    /** Номер лічильника збірки ({@link Instance#getPlayId()}), за першим разом новий. */
    public static synchronized String id(Instance instance) {
        String id = instance.getPlayId();
        if (id == null || !id.matches("[0-9a-f]{16}")) {
            id = String.format("%016x", new java.security.SecureRandom().nextLong());
            instance.setPlayId(id);
            Persistence.commitAndForget(instance);
        }
        return id;
    }

    /** Сума для групи (Main, StalDayZ, Vanilla одним рядком). */
    public static long sum(Collection<Instance> instances) {
        long s = 0;
        if (instances != null) for (Instance i : instances) if (i != null) s += Math.max(0, i.getPlaySeconds());
        return s;
    }

    /** «Награно 12 год», «Награно 2 год 15 хв», «Награно 40 хв»; менше хвилини: порожній рядок (нічого не показувати). */
    public static String label(long seconds) {
        String t = duration(seconds);
        return t.isEmpty() ? "" : SharedLocale.tr("playtime.label", t);
    }

    /** «12 год», «2 год 15 хв», «40 хв» або порожній рядок. */
    public static String duration(long seconds) {
        long min = seconds / 60;
        if (min < 1) return "";
        if (min < 60) return SharedLocale.tr("playtime.m", min);
        long h = min / 60, m = min % 60;
        // до 10 годин з хвилинами, далі лише години: на плитці мало місця
        return h < 10 && m > 0 ? SharedLocale.tr("playtime.hm", h, m) : SharedLocale.tr("playtime.h", h);
    }
}
