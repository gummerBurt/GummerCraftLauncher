/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.ui;

import lombok.extern.java.Log;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 01.12.2026 (власник: «якщо на цьому етапі натиснути хрест на "обери аккаунт для гри" то ... треба закривати і
 * "граємо з друзями"»): подія «запуск збірки обірвався ще до старту гри». {@code LaunchSupervisor} кидає її, коли гравець
 * закрив вибір акаунта, скасував опитувальник, оновлення збірки не вдалось чи його скасовано, або процес гри не
 * запустився (перевірка модів, не та Java). Вікно хоста «Граємо з другом» на неї закривається само, а разова позначка
 * «відкрити світ для мережі» знімається ({@code LanAgent.forgetHost}), щоб наступний звичайний запуск її не підхопив.
 */
@Log
public final class LaunchAbort {

    private static final List<Consumer<String>> LISTENERS = new CopyOnWriteArrayList<Consumer<String>>();

    private LaunchAbort() {
    }

    /** Слухач отримує назву збірки ({@code Instance.getName()}); викликається з будь-якого потоку. */
    public static Runnable listen(Consumer<String> l) {
        LISTENERS.add(l);
        return () -> LISTENERS.remove(l);
    }

    public static void fire(String instanceName) {
        if (instanceName == null) return;
        log.info("Launch of " + instanceName + " ended before the game started");
        com.gummer.launcher.lan.LanAgent.forgetHost(instanceName);
        com.gummer.launcher.lan.EarlyJoin.forget(instanceName);
        for (Consumer<String> l : LISTENERS) {
            try {
                l.accept(instanceName);
            } catch (RuntimeException e) {
                log.log(java.util.logging.Level.WARNING, "Launch abort listener failed", e);
            }
        }
    }
}
