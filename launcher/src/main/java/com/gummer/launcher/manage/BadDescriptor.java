/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 30.12.2026 (тікет #778, NeoForge 1.21.10): Forgematica 0.4.5 зібрана з {@code issueTrackerURL="provider(?)/issues"}, і
 * модлоадер зупиняє гру: «is not a valid mod file», «MalformedURLException: no protocol». Мод ставив сам лаунчер для
 * схематик. Forge і NeoForge розбирають {@code issueTrackerURL} і {@code updateJSONURL} через {@code StringUtils.toURL}, яка на
 * неправильне посилання кидає помилку (перевірено класами FML 4.0.45, Forge 1.20.1-47.4.6 і 1.21.11-61.2.4). Версію з
 * таким описом лаунчер не ставить і бере попередню.
 */
public final class BadDescriptor {

    private static final Pattern LINK = Pattern.compile("(?m)^[ \\t]*(?:issueTrackerURL|updateJSONURL)[ \\t]*=[ \\t]*([\"'])(.*?)\\1");
    private static final int MAX = 1024 * 1024;

    private BadDescriptor() {
    }

    /** Посилання в описі мода {@code jar}, через яке модлоадер {@code loader} не запустить гру, або null. */
    public static String link(File jar, String loader) {
        if (jar == null || !"forge".equalsIgnoreCase(loader) && !"neoforge".equalsIgnoreCase(loader)) return null;
        try (ZipFile zip = new ZipFile(jar)) {
            String toml = "neoforge".equalsIgnoreCase(loader) ? text(zip, "META-INF/neoforge.mods.toml") : null;
            return broken(toml != null ? toml : text(zip, "META-INF/mods.toml"));
        } catch (IOException | RuntimeException e) {
            return null; // битий jar: про нього скажуть інші перевірки
        }
    }

    /** Перше посилання, якого не розбере {@code StringUtils.toURL} модлоадера, або null. */
    static String broken(String toml) {
        if (toml == null) return null;
        Matcher m = LINK.matcher(toml);
        while (m.find()) {
            String url = m.group(2);
            // такі заглушки модлоадер пропускає сам
            if (url.trim().isEmpty() || url.contains("myurl.me") || url.contains("example.invalid")) continue;
            try {
                new URL(url);
            } catch (MalformedURLException e) {
                return url;
            }
        }
        return null;
    }

    private static String text(ZipFile zip, String name) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null || e.getSize() > MAX) return null;
        try (InputStream in = zip.getInputStream(e)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
