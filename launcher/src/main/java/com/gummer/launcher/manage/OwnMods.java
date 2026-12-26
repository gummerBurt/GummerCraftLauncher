/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.util.HttpRequest;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 25.12.2026 (гаммер: «Нє, давай вже 2. Фордж 1.21 і новіші? Ти рофлиш? Це ж найпопулярніші версії»): моди, які роздаємо
 * самі, бо на Modrinth і CurseForge їх більше немає. Поки один: e4all (MIT, Synquox/e4all), зібраний з відкритого коду з
 * нашими виправленнями, для версій, де немає e4mc: Forge 1.21+ і Minecraft 26.4+.
 * <p>
 * Таблиця в {@code mod-sets.json} ({@code own}): копія в jar і свіжа на CDN, тож новий файл чи нова версія гри не чекають
 * оновлення лаунчера. Файл лише з нашого CDN і лише зі збігом sha512.
 */
@Log
final class OwnMods {

    private static final Set<String> HOSTS = new HashSet<String>(Arrays.asList("cdn.gummercraft.fun", "cdn.gummer.cc"));

    /** Файл мода для однієї гри і модлоадера. */
    static final class Own {
        final String slug, file, sha512;
        final List<String> urls;

        Own(String slug, String file, String sha512, List<String> urls) {
            this.slug = slug;
            this.file = file;
            this.sha512 = sha512;
            this.urls = urls;
        }
    }

    private OwnMods() {
    }

    /** null: своєї збірки під цю гру немає. */
    static Own find(String slug, String game, String[] loaders) {
        return find(ModSets.config(), slug, game, loaders);
    }

    static Own find(JsonNode config, String slug, String game, String[] loaders) {
        if (game == null || loaders == null) return null;
        for (JsonNode f : config.path("own").path(slug)) {
            if (!has(f.path("games"), game)) continue;
            boolean fits = false;
            for (String l : loaders) fits |= has(f.path("loaders"), l);
            String name = f.path("file").asText(""), sha = f.path("sha512").asText("");
            if (!fits || !name.matches("[A-Za-z0-9._+-]+") || name.startsWith(".") || !name.endsWith(".jar") || !sha.matches("[0-9a-fA-F]{128}")) continue;
            List<String> urls = new java.util.ArrayList<String>();
            for (JsonNode u : f.path("urls")) urls.add(u.asText());
            return new Own(slug, name, sha, urls);
        }
        return null;
    }

    /** Сторінка мода, якщо файл з цим sha1 (малі літери) роздаємо ми, інакше null. */
    static String page(String sha1) {
        for (JsonNode mod : ModSets.config().path("own")) {
            for (JsonNode f : mod) {
                String page = f.path("page").asText("");
                if (sha1.equalsIgnoreCase(f.path("sha1").asText()) && page.startsWith("https://")) return page;
            }
        }
        return null;
    }

    private static boolean has(JsonNode list, String s) {
        for (JsonNode n : list) if (n.asText().equalsIgnoreCase(s)) return true;
        return false;
    }

    /** Встановити в теку модів; {@code false}: не завантажилось. Не з потоку інтерфейсу. */
    static boolean install(Own own, File dir) throws InterruptedException {
        File to = new File(dir, own.file);
        if (to.isFile()) return true;
        File part = new File(dir, "." + own.file + ".part");
        for (String address : own.urls) {
            try {
                URL u = new URL(address);
                if (!"https".equals(u.getProtocol()) || !HOSTS.contains(u.getHost().toLowerCase(Locale.ROOT))) throw new IOException("Not our address: " + u.getHost());
                HttpRequest.get(u).execute().expectResponseCode(200).saveContent(part);
                if (!ModrinthBrowse.sha(part, "SHA-512").equalsIgnoreCase(own.sha512)) throw new IOException("sha512 mismatch for " + own.file);
                com.skcraft.launcher.install.FileMover.move(part, to);
                log.info("Own build of " + own.slug + ": " + own.file + " from " + u.getHost());
                return true;
            } catch (IOException e) {
                log.info("Own build of " + own.slug + " from " + address + ": " + e);
            } finally {
                if (part.exists() && !part.delete()) part.deleteOnExit();
            }
        }
        return false;
    }
}
