/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 29.12.2026 (гаммер: «Знов той самий баг ... побачив мені майнкрафту», запуск з «Одразу на сервер»). Мод Distant Horizons
 * при старті питає про свою нову версію вікном {@code UpdateModScreen}, за яким стоїть нове головне меню
 * ({@code DhUpdateScreenBase}: {@code new UpdateModScreen(new TitleScreen(false), ...)}). Вікно лягає поверх сервера чи
 * світу, який гра щойно відкрила сама: гравець закриває його і бачить меню, хоча з'єднання живе, а зайти вдруге не може.
 * Тому для запуску одразу на сервер, до друга чи у світ перевірка нової версії мода вимикається в його налаштуваннях, а
 * для звичайного запуску повертається. Гравець вимкнув її сам або мод оновлюється мовчки (вікна немає): нічого не міняється.
 */
@Log
public final class DhUpdateWindow {

    private static final Pattern CHECK = key("enableAutoUpdater"), SILENT = key("enableSilentUpdates");
    /**
     * Мод уже є, а його налаштувань ще немає (перший запуск). Решту мод допише сам: без {@code _version} він вважає файл
     * своїм теперішнім і не скидає його ({@code ConfigFileHandler.loadFromFile}, 3.4.1).
     */
    private static final String FIRST = "[client.advanced.autoUpdater]\nenableAutoUpdater = false\n";

    private DhUpdateWindow() {
    }

    private static Pattern key(String name) {
        return Pattern.compile("(?m)^([ \\t]*" + name + "[ \\t]*=[ \\t]*)(true|false)\\b");
    }

    /** {@code args}: аргументи гри цього запуску. Помилка тут гри не зупиняє. */
    public static void beforeLaunch(Instance instance, List<String> args) {
        try {
            apply(instance.getContentDir(), straightIn(args));
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Distant Horizons settings were left as they are", e);
        }
    }

    /** Гра сама зайде на сервер чи у світ, повз головне меню. */
    static boolean straightIn(List<String> args) {
        return args.contains("--quickPlayMultiplayer") || args.contains("--quickPlaySingleplayer") || args.contains("--server");
    }

    /** true: файл змінено. */
    static boolean apply(File content, boolean straightIn) throws IOException {
        File f = new File(content, "config/DistantHorizons.toml"), mark = new File(content, ".gummer/dh-updater");
        String text;
        if (f.isFile() && f.length() > 0) {
            text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = CHECK.matcher(text), silent = SILENT.matcher(text);
            if (!m.find()) return false;
            boolean on = m.group(2).equals("true");
            if (straightIn ? !on || silent.find() && silent.group(2).equals("true") : on || !mark.isFile()) return false;
            text = text.substring(0, m.start(2)) + !straightIn + text.substring(m.end(2));
        } else {
            if (!straightIn || !hasMod(new File(content, "mods"))) return false;
            text = FIRST;
        }
        if (straightIn) { // позначка першою: обрив між двома записами не залишить перевірку вимкненою назавжди
            Files.createDirectories(mark.getParentFile().toPath());
            Files.write(mark.toPath(), new byte[0]);
        }
        Files.createDirectories(f.getParentFile().toPath());
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        Files.write(tmp.toPath(), text.getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!straightIn) Files.deleteIfExists(mark.toPath());
        log.info("Distant Horizons: its update window is " + (straightIn ? "off, the game goes straight in" : "back on"));
        return true;
    }

    private static boolean hasMod(File mods) {
        String[] all = mods.list();
        if (all != null) for (String n : all) if (n.toLowerCase(Locale.ROOT).matches("distant[-_ ]?horizons.*[.]jar")) return true;
        return false;
    }
}
