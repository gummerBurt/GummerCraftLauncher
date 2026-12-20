/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 19.12.2026: як {@code Executors.newFixedThreadPool}, але потоки без роботи за 30 с закінчуються. Пул на кілька
 * паралельних запитів (іконки, набори модів, голови скінів) потрібен на секунди, а його потоки жили до закриття
 * лаунчера, і весь час гри теж.
 */
public final class IdlePool {

    private IdlePool() {
    }

    public static ExecutorService of(int threads, ThreadFactory factory) {
        ThreadPoolExecutor p = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), factory);
        p.allowCoreThreadTimeOut(true);
        return p;
    }
}
