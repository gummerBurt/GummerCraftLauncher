/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * 19.12.2026 (гаммер: «шукай не лише дропи фпс, але і затупи загалом, лаунчер має літати, плавність як в айфоні»).
 * Сторож потоку малювання (EDT): лише з {@code -Dgc.edtWatch=true}. Окремий потік кожні 8 мс ставить у чергу Swing
 * порожню задачу; якщо вона не виконалась за 40 мс, знімає стек EDT посеред затупу і пише в лог, а після кінця пише,
 * скільки той затуп тривав. Так видно, що саме тримає вікно (скло, розкладка, файли, мережа на EDT), без здогадок.
 */
public final class EdtWatch {
    private static final Logger log = Logger.getLogger(EdtWatch.class.getName());
    private static final long STALL_MS = 40;
    private static volatile Thread edt;

    private EdtWatch() {
    }

    public static void startIfAsked() {
        if (!Boolean.getBoolean("gc.edtWatch")) return;
        Thread t = new Thread(EdtWatch::run, "edt-watch");
        t.setDaemon(true);
        t.start();
        log.info("EDT watch on: stalls over " + STALL_MS + " ms are logged with a stack");
    }

    private static void run() {
        try {
            EventQueue.invokeAndWait(() -> edt = Thread.currentThread());
        } catch (Exception e) {
            return;
        }
        while (true) {
            try {
                final long[] done = {0};
                final long posted = System.nanoTime();
                EventQueue.invokeLater(() -> done[0] = System.nanoTime());
                String stack = null;
                long sampledAt = 0;
                while (true) {
                    Thread.sleep(2);
                    long now = System.nanoTime();
                    if (done[0] != 0) break;
                    if (stack == null && now - posted > STALL_MS * 1_000_000L) {
                        stack = stackOf(edt);
                        sampledAt = (now - posted) / 1_000_000L;
                    }
                    if (now - posted > 5_000_000_000L) break;
                }
                if (stack != null) {
                    long ms = ((done[0] != 0 ? done[0] : System.nanoTime()) - posted) / 1_000_000L;
                    log.info(String.format(Locale.ROOT, "EDT stall %d ms (stack at %d ms):%n%s", ms, sampledAt, stack));
                }
                Thread.sleep(8);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static String stackOf(Thread t) {
        if (t == null) return "?";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (StackTraceElement e : t.getStackTrace()) {
            String s = e.toString();
            // рамки самого Swing до першої нашої лишаємо, але не більше 28 рядків
            b.append("    at ").append(s).append('\n');
            if (++n >= 28) break;
        }
        return b.toString();
    }
}
