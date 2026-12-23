package com.gummer.launcher.account;

import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 29.11.2026, друзі етап 2: поки гра працює, читає новий хвіст {@code logs/latest.log} збірки і ловить адресу,
 * яку дав ретранслятор e4all / e4mc («Domain assigned: xxx.e4mc.link», «Local game hosted on domain [xxx]»),
 * і закриття світу («no longer publicly hosted», «Relay connection lost», «Stopping server»). Адресу отримують
 * лише друзі ({@link Friends#setMyWorld}). Гра закрилась: світ закрито.
 *
 * <p>Читаємо файл, а не вивід процесу: Forge і NeoForge пишуть у консоль не все, а latest.log однаковий для всіх
 * завантажувачів. Раз на {@link #POLL_MS} мс, лише нові байти.</p>
 */
@Log
public final class WorldWatch {

    private static final long POLL_MS = 3000L;
    /** «Domain assigned: abc.e4mc.link» / «Domain reassigned: new (was: old)» / чат «hosted on domain [abc]». */
    public static final Pattern OPENED = Pattern.compile(
            "(?i)(?:domain (?:re)?assigned: |hosted on domain \\[)([a-z0-9][a-z0-9.-]{0,90}\\.[a-z]{2,24})");
    public static final Pattern CLOSED = Pattern.compile(
            "(?i)no longer publicly hosted|relay connection lost|stopping server|stopping singleplayer server");

    private WorldWatch() {
    }

    /** Почати стежити за грою цієї збірки. Потік фоновий, завершується з грою і закриває світ. */
    public static void watch(final Process process, final Instance instance, final long startedAt) {
        if (instance == null || instance.getContentDir() == null || ServerAccount.saved() == null) return;
        final File log = new File(new File(instance.getContentDir(), "logs"), "latest.log");
        final String pack = instance.getTitle();
        String version;
        try {
            version = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        } catch (RuntimeException e) {
            version = null; // збірка без опису версії: друзі побачать лише назву
        }
        final String mc = version;
        Thread t = new Thread(() -> {
            long pos = -1;
            StringBuilder tail = new StringBuilder();
            try {
                while (process.isAlive()) {
                    try {
                        Thread.sleep(POLL_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    // старий latest.log минулого запуску не читаємо: гра створює новий на старті
                    if (!log.isFile() || log.lastModified() < startedAt - 2000L) continue;
                    long len = log.length();
                    if (pos < 0 || len < pos) pos = 0;
                    if (len == pos) continue;
                    String chunk = read(log, pos, len);
                    pos = len;
                    tail.append(chunk);
                    int nl = tail.lastIndexOf("\n");
                    if (nl < 0) continue;
                    String lines = tail.substring(0, nl + 1);
                    tail.delete(0, nl + 1);
                    for (String line : lines.split("\n")) {
                        if (OPENED.matcher(line).find()) Lobby.opening(instance); // 22.12.2026: чия сторінка в «Публічних лоббі»
                        scan(line, pack, mc);
                    }
                }
            } catch (RuntimeException e) {
                WorldWatch.log.warning("World watch failed: " + e);
            } finally {
                Friends.setMyWorld(null, null, null);
            }
        }, "GummerCraft world watch");
        t.setDaemon(true);
        t.start();
    }

    static void scan(String line, String pack, String mc) {
        Matcher m = OPENED.matcher(line);
        if (m.find()) {
            Friends.setMyWorld(m.group(1).toLowerCase(java.util.Locale.ROOT), pack, mc);
        } else if (CLOSED.matcher(line).find()) {
            Friends.setMyWorld(null, null, null);
        }
    }

    /** Нові байти файлу, не більше 1 МБ за раз (лог з тисячами рядків на старті). */
    private static String read(File f, long from, long to) {
        long start = Math.max(from, to - (1 << 20));
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] buf = new byte[(int) (to - start)];
            raf.seek(start);
            raf.readFully(buf);
            return new String(buf, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
