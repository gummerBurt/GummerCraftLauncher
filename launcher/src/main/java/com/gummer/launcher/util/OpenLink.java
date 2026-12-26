/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 26.12.2026: кнопка «Відкрити в ГК лаунчері» на сторінці запрошення. Windows відкриває {@code gummercraft://...} нашим
 * exe з аргументом {@value #ARG}. Якщо лаунчер вже працює, другий передає йому посилання і закривається.
 *
 * <p>Посилання може надіслати будь-який сайт, тож тут воно лише текст: що з ним робити, вирішує {@code HostInvite.code},
 * а далі гравець у вікні.</p>
 */
public final class OpenLink {

    private static final Logger log = Logger.getLogger(OpenLink.class.getName());
    public static final String ARG = "--join";
    private static final String FILE = "open-link", SCHEME = "Software\\Classes\\gummercraft";
    private static final int MAX = 300;
    private static volatile String pending;

    private OpenLink() {
    }

    /** Посилання з аргументів або null. */
    public static String of(String[] args) {
        int i = Arrays.asList(args).indexOf(ARG);
        return i < 0 || i + 1 >= args.length || args[i + 1].length() > MAX ? null : args[i + 1];
    }

    /** Аргументи без посилання і всього, що після нього: чужа адреса не має підмінити теку лаунчера. */
    public static String[] without(String[] args) {
        int i = Arrays.asList(args).indexOf(ARG);
        return i < 0 ? args : Arrays.copyOf(args, i);
    }

    /** Лаунчер з цією текою вже працює і взяв посилання. Ні: воно чекатиме на вікно цього ({@link #take}). */
    public static boolean handOver(File base, String link) {
        pending = link;
        File f = base == null ? null : new File(base, FILE);
        if (f == null || !f.isFile()) return false;
        try {
            String[] at = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim().split(" ");
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), Integer.parseInt(at[0])), 700);
                s.setSoTimeout(2000);
                s.getOutputStream().write((at[1] + "\n" + link + "\n").getBytes(StandardCharsets.UTF_8));
                return "ok".equals(line(s));
            }
        } catch (IOException | RuntimeException e) {
            log.info("No running launcher to pass the link to: " + e); // файл лишився від закритого лаунчера
            return false;
        }
    }

    /** Посилання, з яким лаунчер відкрили, один раз. */
    public static String take() {
        String l = pending;
        pending = null;
        return l;
    }

    /** Приймати посилання від другого запуску. {@code on} кличеться з фонового потоку. */
    public static void listen(File base, final Consumer<String> on) {
        final String key = UUID.randomUUID().toString();
        final ServerSocket server;
        try {
            server = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
            File f = new File(base, FILE);
            Files.write(f.toPath(), (server.getLocalPort() + " " + key).getBytes(StandardCharsets.UTF_8));
            f.deleteOnExit();
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Links from the browser will open a second launcher", e);
            return;
        }
        Thread t = new Thread(() -> {
            while (true) {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(2000);
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8), 512);
                    if (!key.equals(line(in))) continue;
                    String link = line(in);
                    OutputStream out = s.getOutputStream();
                    out.write("ok\n".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    if (link != null) on.accept(link);
                } catch (IOException | RuntimeException e) {
                    log.log(Level.FINE, "Bad link connection", e);
                    if (server.isClosed()) return;
                }
            }
        }, "GummerCraft links");
        t.setDaemon(true);
        t.start();
    }

    private static String line(Socket s) throws IOException {
        return line(new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8), 512));
    }

    /** Рядок не довший за {@link #MAX}: чужа програма на цьому ПК не має з'їсти пам'ять. */
    private static String line(BufferedReader in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') if (b.append((char) c).length() > MAX) return null;
        return b.toString().trim();
    }

    /** Лише Windows. {@code command}: чим запускати лаунчер, у лапках, як на панелі завдань. */
    static void register(String command) {
        try {
            WinReg.HKEY user = WinReg.HKEY_CURRENT_USER;
            String run = SCHEME + "\\shell\\open\\command", want = command + " " + ARG + " \"%1\"";
            if (Advapi32Util.registryKeyExists(user, run) && Advapi32Util.registryValueExists(user, run, "")
                    && want.equals(Advapi32Util.registryGetStringValue(user, run, ""))) return;
            Advapi32Util.registryCreateKey(user, SCHEME);
            Advapi32Util.registrySetStringValue(user, SCHEME, "", "URL:GummerCraft");
            Advapi32Util.registrySetStringValue(user, SCHEME, "URL Protocol", "");
            Advapi32Util.registryCreateKey(user, run);
            Advapi32Util.registrySetStringValue(user, run, "", want);
            log.info("Links gummercraft:// open with " + want);
        } catch (Throwable t) {
            log.log(Level.INFO, "Links gummercraft:// are not registered", t);
        }
    }
}
