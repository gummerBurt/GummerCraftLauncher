/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;

/**
 * 27.12.2026: адреса в інтернеті для відкритого світу без мода у збірці. Поруч із грою запускається маленька програма
 * (модуль {@code friend-tunnel}), яка тримає з'єднання з ретранслятором e4mc. Адреса пишеться в лог гри тими самими
 * словами, що і в мода e4mc, тож усе, що лаунчер робить з адресою (запрошення, «Попроситись у гру», вікно хоста),
 * працює і тут. Програма закривається разом зі світом або грою.
 *
 * <p>Лаунчер передає {@code -Dgummer.lan.tunnel=} (jar) і, якщо Java гри старша за 11, {@code -Dgummer.lan.java=}
 * (виконуваний файл іншої Java). Немає першого: тунелю в цій грі немає.</p>
 */
final class Net {

    private static final int CHECK_MS = 2000;

    private final Near near;
    private Process process;
    private int port;
    /** Адреса, яку тунель дав останньою; null: ще немає чи зв'язок обірвався. */
    private volatile String domain;

    Net(Near near) {
        this.near = near;
    }

    private static String prop(String name) {
        String v = System.getProperty(name);
        return v == null || v.isEmpty() || !new File(v).isFile() ? null : v;
    }

    static boolean available() {
        return prop("gummer.lan.tunnel") != null && java() != null;
    }

    /** Java для тунелю: задана лаунчером або та, на якій іде гра (потрібна 11 чи новіша). */
    private static String java() {
        String given = prop("gummer.lan.java");
        if (given != null) return given;
        String spec = System.getProperty("java.specification.version", "1.8");
        if (spec.startsWith("1.") || Double.parseDouble(spec) < 11) return null;
        File bin = new File(System.getProperty("java.home", ""), "bin");
        // javaw: java.exe з гри без консолі відкрив би чорне вікно
        for (String n : new String[]{"javaw.exe", "java.exe", "java"}) {
            File f = new File(bin, n);
            if (f.isFile()) return f.getPath();
        }
        return null;
    }

    /** Світ відкрито на цьому порту: запустити тунель, якщо для цього світу він ще не працює. */
    synchronized void open(final int worldPort) {
        if (process != null && process.isAlive() && port == worldPort) return;
        String jar = prop("gummer.lan.tunnel"), java = java();
        if (jar == null || java == null) return;
        close();
        List<String> cmd = new ArrayList<String>();
        cmd.add(java);
        cmd.add("-Xmx128m");
        cmd.add("-XX:+UseSerialGC");
        String broker = System.getProperty("gummer.lan.broker", ""); // адреси, а не файл
        if (!broker.isEmpty()) cmd.add("-Dgummer.tunnel.broker=" + broker);
        cmd.add("-cp");
        cmd.add(jar);
        cmd.add("com.gummer.friendtunnel.Tunnel");
        cmd.add(String.valueOf(worldPort));
        try {
            ProcessBuilder b = new ProcessBuilder(cmd).redirectErrorStream(true);
            b.directory(new File(jar).getParentFile());
            // параметри JVM гравця для гри (пам'ять, агенти) тунелю не потрібні
            b.environment().remove("JAVA_TOOL_OPTIONS");
            b.environment().remove("_JAVA_OPTIONS");
            process = b.start();
            port = worldPort;
        } catch (IOException e) {
            Hook.log("no internet address: the tunnel did not start: " + e);
            return;
        }
        final Process p = process;
        thread("GummerLAN tunnel", new Runnable() {
            @Override
            public void run() {
                listen(p);
            }
        });
        thread("GummerLAN tunnel watch", new Runnable() {
            @Override
            public void run() {
                untilClosed(p, worldPort);
            }
        });
    }

    /** Тунель для цього світу вже працює. */
    synchronized boolean runs(int worldPort) {
        return process != null && process.isAlive() && port == worldPort;
    }

    /** Ще раз сказати лаунчеру адресу тунелю, якщо він працює. */
    synchronized void again() {
        String d = domain;
        if (d != null && process != null && process.isAlive()) Hook.log("Domain assigned: " + d);
    }

    private static void thread(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    private void listen(Process p) {
        boolean had = false;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
            for (String s; (s = in.readLine()) != null; ) {
                if (s.startsWith("domain ")) {
                    Hook.log((had ? "Domain reassigned: " : "Domain assigned: ") + s.substring(7));
                    had = true;
                    domain = s.substring(7);
                    near.address(domain);
                } else if (s.startsWith("lost ")) {
                    domain = null;
                    Hook.log((had ? "relay connection lost, trying again: " : "no internet address yet, trying again: ") + s.substring(5));
                } else {
                    Hook.log("tunnel: " + s);
                }
            }
        } catch (IOException e) {
            // програма закрилась
        }
        domain = null;
        if (had) Hook.log("the world is no longer publicly hosted");
    }

    /** Порт світу вільний двічі поспіль: світ закрито, тунель більше не потрібен. */
    private void untilClosed(Process p, int worldPort) {
        int free = 0;
        while (p.isAlive() && free < 2) {
            try {
                Thread.sleep(CHECK_MS);
            } catch (InterruptedException e) {
                return;
            }
            free = free(worldPort) ? free + 1 : 0;
        }
        stop(p);
    }

    static boolean free(int port) {
        try (ServerSocket s = new ServerSocket()) {
            s.bind(new InetSocketAddress(port), 1);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    synchronized void close() {
        if (process != null) stop(process);
        process = null;
    }

    /** Кінець stdin: програма попереджає ретранслятор і виходить; за кілька секунд не вийшла, то закрити. */
    private static void stop(final Process p) {
        try {
            p.getOutputStream().close();
        } catch (IOException e) {
            // уже закрита
        }
        thread("GummerLAN tunnel stop", new Runnable() {
            @Override
            public void run() {
                try {
                    if (!p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)) p.destroy();
                } catch (InterruptedException e) {
                    p.destroy();
                }
            }
        });
    }
}
