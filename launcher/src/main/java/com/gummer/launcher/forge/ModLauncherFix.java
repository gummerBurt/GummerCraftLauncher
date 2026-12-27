/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.forge;

import com.google.common.hash.Hashing;
import com.google.common.io.Files;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 27.12.2026 (тікет #715, Forge 1.16.4-35.1.4): ModLauncher 8.0.x кличе внутрішній конструктор Java
 * {@code ManifestEntryVerifier(Manifest)}, якого в оновленнях Java 8 з 2022 року немає ({@code NoSuchMethodError}), і гра
 * падає ще до вікна. Наша Java 8 саме така, тож падали всі збірки Forge 1.16.3-1.16.5 до 36.2.26. Forge полагодив це,
 * узявши ModLauncher 8.1.3 (36.2.26, #8423), а для 1.16.3 і 1.16.4 виправлення немає. Тут на запуску замість 8.0.x береться
 * той самий офіційний 8.1.3. Перевірено 27.12.2026 на Forge 1.16.4-35.1.4 з Java 8u502: з 8.0.6 падає, з 8.1.3 запускається.
 */
public final class ModLauncherFix {

    private static final Logger log = Logger.getLogger(ModLauncherFix.class.getName());

    private static final String OLD = "cpw.mods:modlauncher:8.0.";
    private static final String NEW = "cpw/mods/modlauncher/8.1.3/modlauncher-8.1.3.jar";
    private static final String SHA1 = "6d0bfd78e025a87d43985e30907aa9ecbc51b2d6";
    private static final String MAVEN = "https://maven.minecraftforge.net/";

    private ModLauncherFix() {
    }

    static boolean applies(String library) {
        return library != null && library.startsWith(OLD);
    }

    /** Файл бібліотеки для запуску: {@code path} або новий ModLauncher замість зламаного. Не вдалось скачати: {@code path}. */
    public static File pick(Launcher launcher, String library, File path) {
        if (!applies(library)) return path;
        File out = new File(launcher.getLibrariesDir(), NEW);
        try {
            if (!out.isFile() || !SHA1.equals(sha1(out))) download(out);
            log.info("ModLauncher 8.1.3 instead of " + library + ": the old one does not start on the current Java 8");
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return path;
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "ModLauncher 8.1.3 is unavailable, starting with " + library, e);
            return path;
        }
    }

    private static void download(File out) throws IOException, InterruptedException {
        File dir = out.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Can't create " + dir);
        File part = new File(dir, out.getName() + ".part");
        try {
            HttpRequest.get(new URL(MAVEN + NEW)).execute().expectResponseCode(200).saveContent(part);
            String got = sha1(part);
            if (!SHA1.equals(got)) throw new IOException("SHA-1 mismatch for ModLauncher 8.1.3: " + got);
            java.nio.file.Files.move(part.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (part.isFile()) part.delete();
        }
    }

    private static String sha1(File f) throws IOException {
        return Files.asByteSource(f).hash(Hashing.sha1()).toString();
    }
}
