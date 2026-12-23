/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.logging.Logger;

/**
 * 21.12.2026 (тікет #562: гра з двома AmbientSounds працює, а «Помічник» відкривався перед кожним запуском, і гравець
 * питав, як це прибрати): проблеми збірки, з якими гравець уже вибрав грати. Доки нових немає і гра не вилітає, «Запуск»
 * про них більше не питає; число проблем біля збірки і сам «Помічник» показують їх, як і раніше. Після вильоту
 * ({@link BuildDoctor#LAST_CRASH}) питає знову.
 */
public final class HelperSeen {

    private static final Logger log = Logger.getLogger(HelperSeen.class.getName());
    static final String FILE = ".gummer/helper-seen.txt";

    private HelperSeen() {
    }

    private static File file(Instance i) {
        return i == null || i.getContentDir() == null ? null : new File(i.getContentDir(), FILE);
    }

    private static Set<String> read(Instance i) {
        Set<String> out = new HashSet<String>();
        File f = file(i);
        if (f == null || !f.isFile()) return out;
        try {
            out.addAll(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            log.info("Helper: seen problems unreadable: " + e);
        }
        return out;
    }

    /** Ключ проблеми з модами: вид, мод і файли чи моди, яких вона стосується. */
    static String key(PreLaunchCheck.Issue is) {
        return line("mod|" + is.kind + "|" + is.mod + "|" + is.detail + "|" + is.extra);
    }

    static String line(String s) {
        return s.replace((char) 10, ' ').replace((char) 13, ' ');
    }

    /** Чи гравець уже вибрав грати з усіма цими проблемами, і відтоді гра не вилітала. */
    public static boolean accepted(Instance i, Collection<String> keys) {
        if (keys.isEmpty() || file(i) == null || new File(i.getContentDir(), BuildDoctor.LAST_CRASH).isFile()) return false;
        return read(i).containsAll(keys);
    }

    /** Гравець вибрав грати: {@code keys} це все, що в збірці зараз не так (порожньо: забути). */
    public static void accept(Instance i, Collection<String> keys) {
        File f = file(i);
        if (f == null) return;
        try {
            if (keys.isEmpty() && !f.isFile()) return;
            Files.createDirectories(f.getParentFile().toPath());
            Files.write(f.toPath(), new HashSet<String>(keys), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            log.info("Helper: seen problems not written: " + e);
        }
    }
}
