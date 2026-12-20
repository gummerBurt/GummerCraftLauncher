/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skcraft.launcher.model.minecraft.Library;
import com.skcraft.launcher.model.minecraft.VersionManifest;
import com.skcraft.launcher.util.Environment;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 14.12.2026: файл версії Mojang, який знає встановлена збірка Horizon.
 * <p>
 * Mojang час від часу перевипускає JSON тієї самої версії гри (інший індекс ресурсів, зрідка бібліотека), а
 * {@code horizon-prepare} приймає лише файли з хешами зі свого {@code research-lock.json} ({@code manifest_sha1} і
 * {@code accepted_manifest_sha1}). 14.12 о 07:01 UTC так змінився 26.3, і перше встановлення «Vanilla (Rust)» зупинялось
 * на «is not a 26.3 version file Horizon knows». Якщо поточний файл збірці невідомий, береться відомий: старі файли Mojang
 * лишаються за незмінною адресою з SHA-1 у шляху. Хеші читаються зі збірки (архів підписаний), тож новий nightly, який
 * знає новий файл, знову отримає його напряму.
 * <p>
 * Індекс ресурсів на диску лишається від поточного файлу: невідомий індекс Horizon приймає і звіряє кожен ресурс окремо.
 */
final class HorizonVersionJson {

    private static final Logger log = Logger.getLogger(HorizonVersionJson.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String PACKAGES = "https://piston-meta.mojang.com/v1/packages/";
    /** Після стількох невдалих завантажень далі не пробуємо (немає інтернету). */
    private static final int MAX_FAILURES = 3;

    /** Завантаження за адресою (у тестах своє). */
    interface Fetch {
        byte[] get(String url) throws IOException, InterruptedException;
    }

    private HorizonVersionJson() {
    }

    /**
     * 15.12.2026 (тікет #441): інтернет гравця зникав на кілька секунд («UnknownHostException: piston-meta.mojang.com»), і
     * підготовка Horizon одразу закінчувалась помилкою, хоча решту файлів щойно завантажено. Немає зв'язку: повтор після
     * кожної паузи з {@code waits}. Паузи спільні на всю підготовку, щоб без інтернету зовсім гравець не чекав довго.
     */
    static Fetch retrying(final Fetch fetch, final long... waits) {
        final int[] used = {0};
        return url -> {
            while (true) {
                try {
                    return fetch.get(url);
                } catch (java.net.UnknownHostException | java.net.SocketException | java.net.SocketTimeoutException e) {
                    if (used[0] >= waits.length) throw e;
                    long wait = waits[used[0]++];
                    log.info("No connection (" + e + "), retry in " + wait + " ms");
                    Thread.sleep(wait);
                }
            }
        };
    }

    /** SHA-1 файлів версії, які приймає збірка, від найновішого. Порожньо, якщо списку немає чи його не прочитати. */
    static List<String> known(File lock) {
        List<String> out = new ArrayList<String>();
        try {
            JsonNode mc = MAPPER.readTree(Files.readAllBytes(lock.toPath())).path("minecraft");
            add(out, mc.path("manifest_sha1"));
            for (JsonNode n : mc.path("accepted_manifest_sha1")) add(out, n); // Horizon дописує нові в кінець
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not read " + lock, e);
        }
        Collections.reverse(out);
        return out;
    }

    private static void add(List<String> out, JsonNode n) {
        String s = n.asText("").toLowerCase(java.util.Locale.ROOT);
        if (s.matches("[0-9a-f]{40}") && !out.contains(s)) out.add(s);
    }

    /**
     * Файл для {@code --version-json}: current, якщо збірка його знає (або список хешів не прочитати: тоді вирішує сам
     * horizon-prepare), інакше найновіший відомий з тими самими бібліотеками, а якщо таких немає, просто найновіший.
     *
     * @throws IOException жодного відомого файлу не вдалося завантажити
     */
    static File pick(File current, File lock, File cacheDir, String mc, Fetch fetch) throws IOException, InterruptedException {
        List<String> known = known(lock);
        byte[] body = Files.readAllBytes(current.toPath());
        String sha1 = sha1(body);
        if (known.isEmpty() || known.contains(sha1)) return current;

        JsonNode libraries = MAPPER.readTree(body).path("libraries");
        File newest = null;
        IOException last = null;
        int failures = 0;
        for (String k : known) {
            File f;
            try {
                f = load(k, cacheDir, mc, fetch);
            } catch (IOException e) {
                log.log(Level.WARNING, "Could not get the Mojang version file " + k, e);
                last = e;
                if (++failures >= MAX_FAILURES) break;
                continue;
            }
            if (newest == null) newest = f;
            if (libraries.equals(MAPPER.readTree(Files.readAllBytes(f.toPath())).path("libraries"))) {
                log.info("Horizon does not know the Mojang version file " + sha1 + ", using " + k);
                return f;
            }
        }
        if (newest == null) throw last;
        log.info("Horizon does not know the Mojang version file " + sha1 + ", using " + newest.getName() + " with other libraries");
        return newest;
    }

    private static File load(String sha1, File cacheDir, String mc, Fetch fetch) throws IOException, InterruptedException {
        File f = new File(cacheDir, sha1 + ".json");
        if (f.isFile() && sha1.equals(sha1(Files.readAllBytes(f.toPath())))) return f;
        save(f, fetch.get(PACKAGES + sha1 + "/" + mc + ".json"), sha1);
        return f;
    }

    /** Довантажити бібліотеки файлу версії, яких немає на диску (лаунчер ставив гру за іншим файлом). */
    static void libraries(File versionJson, File librariesDir, Environment env, Fetch fetch) throws IOException, InterruptedException {
        VersionManifest version = MAPPER.readValue(versionJson, VersionManifest.class);
        for (Library l : version.getLibraries()) {
            if (!l.matches(env)) continue;
            Library.Artifact a = l.getArtifact(env);
            if (a == null || a.getPath() == null || a.getUrl() == null || a.getSha1() == null) continue;
            File f = new File(librariesDir, a.getPath());
            if (f.isFile()) continue;
            log.info("Library for Horizon: " + a.getPath());
            save(f, fetch.get(a.getUrl()), a.getSha1());
        }
    }

    private static void save(File f, byte[] body, String sha1) throws IOException {
        String got = sha1(body);
        if (!sha1.equalsIgnoreCase(got)) throw new IOException(f.getName() + ": SHA-1 " + got + " != " + sha1);
        Files.createDirectories(f.getParentFile().toPath());
        File tmp = new File(f.getPath() + ".part");
        Files.write(tmp.toPath(), body);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    static String sha1(byte[] body) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-1").digest(body)) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
