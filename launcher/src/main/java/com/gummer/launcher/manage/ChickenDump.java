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
import java.util.Locale;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * 25.12.2026 (Leonid22, тікет #649 і тема в «Обговоренні», Fisk's Super Hero): CodeChickenLib для 1.7.10 на кожному запуску
 * пише на диск текст кожного зміненого класу ({@code asm/ccl_modular/dh.txt}, {@code bex.txt}...). Це для розробників, грі
 * не потрібно. Антивірус тримає щойно записаний файл, мод не може його перезаписати, і гра падає ще до вікна, щоразу на
 * іншому файлі. Перед запуском у налаштуваннях мода запис вимикається ({@code dump_asm=false}; у коді мода типово true, форк
 * GTNH вимкнув його так само). Значення, яке в файлі вже є, не міняється.
 */
@Log
public final class ChickenDump {

    private static final Pattern MOD = Pattern.compile("(codechicken|notenoughitems|nei[-_ ]).*[.]jar");
    private static final Pattern SET = Pattern.compile("(?m)^\\s*dump_asm\\s*=");

    private ChickenDump() {
    }

    /** Помилка тут гри не зупиняє. */
    public static void beforeLaunch(Instance instance) {
        try {
            String game = ModrinthBrowse.gameVersionOf(instance);
            if (game != null && game.startsWith("1.7.")) apply(instance.getContentDir(), game);
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "CodeChickenLib settings were left as they are", e);
        }
    }

    /** true: файл змінено. */
    static boolean apply(File content, String game) throws IOException {
        // саму CodeChickenLib мод CodeChickenCore завантажує під час першого запуску в mods/1.7.10
        if (!hasMod(new File(content, "mods")) && !hasMod(new File(content, "mods/" + game))) return false;
        File f = new File(content, "config/CodeChickenLib.cfg");
        String old = f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1) : "";
        if (SET.matcher(old).find()) return false;
        Files.createDirectories(f.getParentFile().toPath());
        String nl = old.isEmpty() || old.endsWith("\n") ? "" : "\n";
        Files.write(f.toPath(), (old + nl + "dump_asm=false\n").getBytes(StandardCharsets.ISO_8859_1));
        log.info("CodeChickenLib: writing every changed class to disk is turned off (dump_asm=false)");
        return true;
    }

    private static boolean hasMod(File mods) {
        String[] all = mods.list();
        if (all != null) for (String n : all) if (MOD.matcher(n.toLowerCase(Locale.ROOT)).matches()) return true;
        return false;
    }
}
