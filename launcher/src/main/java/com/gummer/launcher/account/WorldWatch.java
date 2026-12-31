package com.gummer.launcher.account;

import com.gummer.launcher.lan.GameLog;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 29.11.2026, друзі етап 2: поки гра працює, читає новий хвіст журналу збірки ({@link GameLog}) і ловить адресу,
 * яку дав ретранслятор e4all / e4mc («Domain assigned: xxx.e4mc.link», «Local game hosted on domain [xxx]»),
 * і закриття світу («no longer publicly hosted», «Relay connection lost», «Stopping server»). Адресу отримують
 * лише друзі ({@link Friends#setMyWorld}). Гра закрилась: світ закрито.
 *
 * <p>Читаємо файли, а не вивід процесу: Forge і NeoForge пишуть у консоль не все. Адресу від агента (і e4mc.link, і наш
 * ретранслятор {@code *.world.gummercraft.fun}) беремо з його файла: у latest.log вона є не на всіх модлоадерах, див.
 * {@link GameLog}. Раз на {@link #POLL_MS} мс, лише нові байти.</p>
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
        watch(process::isAlive, instance, startedAt, false);
    }

    /** 31.12.2026: гра вже йде, а лаунчер щойно відкрили: світ, відкритий раніше, друзі бачать знову. */
    public static void resume(BooleanSupplier playing, Instance instance, long startedAt) {
        watch(playing, instance, startedAt, true);
    }

    // акаунта на старті гри може ще не бути: увійшов під час гри, і друзі бачать світ ({@link Friends} без входу мовчить)
    private static void watch(final BooleanSupplier playing, final Instance instance, final long startedAt, final boolean resumed) {
        if (instance == null || instance.getContentDir() == null) return;
        final GameLog said = new GameLog(instance, startedAt);
        final String pack = instance.getTitle();
        String version;
        try {
            version = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        } catch (RuntimeException e) {
            version = null; // збірка без опису версії: друзі побачать лише назву
        }
        final String mc = version;
        Thread t = new Thread(() -> {
            try {
                String open = resumed ? said.opened() : null;
                if (open != null) {
                    Lobby.opening(instance);
                    Friends.setMyWorld(open, pack, mc);
                }
                while (playing.getAsBoolean()) {
                    try {
                        Thread.sleep(POLL_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    for (String line : said.lines()) {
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
}
