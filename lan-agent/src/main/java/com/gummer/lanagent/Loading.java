/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 31.12.2026: Minecraft 1.14 - 1.19 з адресою в рядку запуску ({@code --server}) під'єднується ще до того, як завантажить
 * моделі блоків. Світ приходить швидше за них, і гра вилітає («Tesselating block in world», у Fabric 1.16.5 два рази з
 * чотирьох). Тут потік входу чекає, доки гра створена і заставка завантаження зникла. З 1.20 ({@code --quickPlay...}) і до
 * 1.13 гра сама робить це по черзі, там чекати нічого, і вхід не затримується.
 *
 * <p>Назв гри не знає, лише форму класів: у самої гри є поле {@link java.net.Proxy}, у заставки функція, якій вона каже про
 * помилку завантаження, два моменти часу і частка виконаного.</p>
 */
final class Loading {

    private static final long LIMIT_MS = 90_000;

    private Loading() {
    }

    interface Stop {
        boolean now() throws Exception;
    }

    /** @param thread потік входу на сервер; {@code stop}: гравець скасував вхід */
    static void await(Object thread, Stop stop) throws Exception {
        Object game = game(thread);
        if (game == null) return;
        long since = System.currentTimeMillis();
        boolean waited = false;
        while (System.currentTimeMillis() - since < LIMIT_MS && !stop.now() && (building(game.getClass()) || splash(game))) {
            waited = true;
            Thread.sleep(50);
        }
        if (waited) Hook.log("joined after the game had loaded, waited " + (System.currentTimeMillis() - since) + " ms");
    }

    /** Гра: сам потік або екран, який його створив, тримає її в полі. */
    static Object game(Object thread) throws Exception {
        Object g = field(thread, thread.getClass());
        if (g != null) return g;
        for (Field f : thread.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType().getName().startsWith("java")) continue;
            f.setAccessible(true);
            Object screen = f.get(thread);
            for (Class<?> c = screen == null ? null : screen.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                g = field(screen, c);
                if (g != null) return g;
            }
        }
        return null;
    }

    private static Object field(Object of, Class<?> c) throws Exception {
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType().getName().startsWith("java")) continue;
            f.setAccessible(true);
            Object v = f.get(of);
            if (v != null && has(v.getClass(), java.net.Proxy.class, 1)) return v;
        }
        return null;
    }

    /** Гру ще створюють: її конструктор на стеку якогось потоку. */
    private static boolean building(Class<?> game) {
        for (StackTraceElement[] s : Thread.getAllStackTraces().values()) {
            for (StackTraceElement e : s) if (e.getMethodName().equals("<init>") && e.getClassName().equals(game.getName())) return true;
        }
        return false;
    }

    /** На екрані заставка завантаження. */
    static boolean splash(Object game) throws Exception {
        for (Class<?> c = game.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType().getName().startsWith("java")) continue;
                f.setAccessible(true);
                Object v = f.get(game);
                if (v == null) continue;
                for (Class<?> k = v.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                    if (has(k, java.util.function.Consumer.class, 1) && has(k, long.class, 2) && has(k, float.class, 1)) return true;
                }
            }
        }
        return false;
    }

    private static boolean has(Class<?> c, Class<?> type, int times) {
        int n = 0;
        for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && f.getType() == type) n++;
        return n >= times;
    }
}
