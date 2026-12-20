/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.LoginTicket;
import com.gummer.launcher.account.ServerAccount;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.auth.Session;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Properties;
import java.util.logging.Level;

/**
 * 07.12.2026: скін-система лаунчера (план {@code Лаунчер - робоча/СКІН-СИСТЕМА.md}), лаунчерна частина. Перед запуском
 * гри бере свій скін з бази SkinsRestorer (дія {@code textures} сервера скінів GummerCraft), кладе його у файл
 * {@code gummer-skin.txt} у теці гри і вмикає агенту GummerLAN параметр {@code skins=1}: тоді в одиночній грі, у світі
 * друга і на чужих серверах без ліцензії гравець без скіна бачить свій скін GummerCraft, а гравці нашого лаунчера
 * бачать одне одного.
 *
 * <p><b>Вимикач</b> (1.44): {@code https://cdn.gummercraft.fun/launcher/skins.json}
 * ({@code {"version":1, "enabled":true, "mods":["customskinloader", ...]}}), раз за запуск лаунчера, копія на диску
 * {@code <база>/launcher/skins/skins.json}. {@code "enabled": false} вимикає скіни всім без релізу; {@code mods} замінює
 * вбудований список модів на скіни. Немає ні CDN, ні копії: скіни увімкнено, список з jar. Для проб
 * {@code -Dgummer.skins=1} вмикає, {@code =0} вимикає незалежно від CDN, {@code -Dgummer.skins.url=} інша адреса.</p>
 * <ul>
 * <li>StalDayZ: не вмикається, там скіни показує SkinsRestorer.</li>
 * <li>Збірка з модом на скіни (CustomSkinLoader та інші, {@link #SKIN_MODS}): не вмикається, мод має пріоритет.</li>
 * <li>Скін StalDayZ замість GummerCraft (якщо скіна GummerCraft немає, {@code from: dayz}): так, крім збірок
 *     GummerCraft, де SkinsRestorer його іншим не покаже.</li>
 * <li>Без інтернету: скін з останнього вдалого запиту ({@code <база>/launcher/skins/<нік>.txt}).</li>
 * </ul>
 */
@Log
public final class GameSkins {

    static final String FILE = "gummer-skin.txt";
    static final String DEFAULT_URL = "https://cdn.gummercraft.fun/launcher/skins.json";
    /** Моди, які показують скіни самі (частини назв jar, малими). Запасний список, якщо CDN не дав свого. */
    static final String[] SKIN_MODS = {"customskinloader", "offlineskins", "skinshuffle", "skinsrestorer", "tlskincape",
            "tlauncher", "elybyskins", "ely.by", "skinlayers3d-ely", "fabrictailor", "skin-swapper", "skinswapper"};

    private GameSkins() {
    }

    /** Налаштування з CDN за цей запуск лаунчера: {увімкнено, моди}. */
    private static volatile Object[] remote;

    /** Чи вмикати скіни: {@code -Dgummer.skins} для проб, інакше вимикач на CDN (без нього увімкнено). */
    public static boolean enabled(File baseDir) {
        String v = System.getProperty("gummer.skins", "").trim();
        if (v.equals("1") || v.equalsIgnoreCase("on") || v.equalsIgnoreCase("true")) return true;
        if (v.equals("0") || v.equalsIgnoreCase("off") || v.equalsIgnoreCase("false")) return false;
        return (Boolean) remote(baseDir)[0];
    }

    static String[] skinMods(File baseDir) {
        return (String[]) remote(baseDir)[1];
    }

    /** skins.json з CDN раз за запуск лаунчера; без мережі копія з диска; без неї увімкнено і список з jar. */
    static Object[] remote(File baseDir) {
        Object[] r = remote;
        if (r != null) return r;
        synchronized (GameSkins.class) {
            if (remote != null) return remote;
            File cache = new File(new File(new File(baseDir, "launcher"), "skins"), "skins.json");
            String url = System.getProperty("gummer.skins.url", DEFAULT_URL);
            JsonNode n = null;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setConnectTimeout(3000);
                c.setReadTimeout(3000);
                c.setRequestProperty("User-Agent", com.gummer.launcher.util.LauncherUa.USER_AGENT);
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                byte[] body;
                try (java.io.InputStream in = c.getInputStream()) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int k;
                    while ((k = in.read(buf)) > 0 && bo.size() < 65536) bo.write(buf, 0, k);
                    body = bo.toByteArray();
                }
                n = parse(body);
                if (n != null) {
                    cache.getParentFile().mkdirs();
                    Files.write(cache.toPath(), body);
                }
            } catch (Exception e) {
                log.info("Skins: switch on CDN unavailable (" + e + "), using the saved copy");
            }
            if (n == null && cache.isFile()) {
                try {
                    n = parse(Files.readAllBytes(cache.toPath()));
                } catch (IOException ignored) {
                    // немає копії
                }
            }
            boolean on = n == null || n.path("enabled").asBoolean(true);
            String[] mods = SKIN_MODS;
            if (n != null && n.path("mods").isArray() && n.path("mods").size() > 0) {
                java.util.List<String> l = new java.util.ArrayList<String>();
                for (JsonNode m : n.path("mods")) {
                    String t = m.asText("").trim().toLowerCase(Locale.ROOT);
                    if (t.length() >= 3) l.add(t);
                }
                if (!l.isEmpty()) mods = l.toArray(new String[0]);
            }
            log.info("Skins: " + (on ? "on" : "OFF by the switch on CDN") + (n == null ? " (no switch file)" : "") + ", skin mods: " + mods.length);
            remote = new Object[]{on, mods};
            return remote;
        }
    }

    private static JsonNode parse(byte[] body) {
        try {
            JsonNode n = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
            return n != null && n.isObject() && n.path("version").asInt(0) == 1 ? n : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Параметри агента для скінів ({@code skins=1} або {@code skins=1,dayz=1}) або null, якщо скіни в цьому запуску не
     * вмикаються. Пише {@code gummer-skin.txt} у теку гри (або прибирає старий).
     */
    static String prepare(File baseDir, Instance instance, Session session, Properties launcherProperties, boolean gummerCraftPack) {
        File dir = instance == null ? null : instance.getContentDir();
        File file = dir == null ? null : new File(dir, FILE);
        try {
            if (instance == null || session == null || launcherProperties == null) return clear(file, null);
            if (!enabled(baseDir)) return clear(file, "switched off (CDN or -Dgummer.skins=0)");
            if (LoginTicket.isStalDayZ(instance)) return clear(file, "StalDayZ shows skins with SkinsRestorer");
            String mod = skinMod(dir, skinMods(baseDir));
            if (mod != null) return clear(file, "the build has a skin mod (" + mod + "), it decides");
            String nick = session.getName();
            if (nick == null || !nick.matches("[A-Za-z0-9_]{1,32}")) return clear(file, "nick " + nick + " cannot have a skin");

            String[] own = fetchOwn(baseDir, nick, launcherProperties);
            boolean useDayz = !gummerCraftPack;
            StringBuilder sb = new StringBuilder("nick=").append(nick).append('\n');
            if (own != null && (useDayz || !"dayz".equals(own[2]))) {
                sb.append("value=").append(own[0]).append('\n').append("signature=").append(own[1]).append('\n');
                sb.append("from=").append(own[2]).append('\n');
            }
            dir.mkdirs();
            Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            log.info("Skins: own skin " + (own == null ? "none" : "from " + own[2] + (useDayz || !"dayz".equals(own[2]) ? "" : ", not used in a GummerCraft build"))
                    + ", others by nick" + (useDayz ? " (StalDayZ skin if there is no GummerCraft one)" : ""));
            return useDayz ? "skins=1,dayz=1" : "skins=1";
        } catch (Exception e) {
            log.log(Level.INFO, "Skins: not this time", e);
            return clear(file, null);
        }
    }

    private static String clear(File file, String why) {
        if (file != null && file.isFile() && !file.delete()) log.info("Skins: could not remove " + file);
        if (why != null) log.info("Skins: off for this launch: " + why);
        return null;
    }

    /** Назва jar моду на скіни в {@code mods} або null. */
    static String skinMod(File contentDir, String[] skinMods) {
        File[] mods = contentDir == null ? null : new File(contentDir, "mods").listFiles();
        if (mods == null) return null;
        for (File f : mods) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!n.endsWith(".jar")) continue;
            for (String m : skinMods) if (n.contains(m)) return f.getName();
        }
        return null;
    }

    /**
     * 14.12.2026, «Vanilla (Rust)» (гаммер: «одразу підгружай наші скіни в раст»): свій скін для Horizon. Агента Java там
     * немає, але Horizon сам бере скін офлайн-ніка з PNG ({@code HORIZON_OFFLINE_SKIN}, {@code HORIZON_OFFLINE_SKIN_MODEL}
     * classic або slim), коли ні сервер, ні акаунт скіна не дали. Скін той самий, що для Java (дія {@code textures}): з
     * його текстури береться адреса PNG на textures.minecraft.net, PNG кешується в {@code <база>/launcher/skins/<hash>.png}.
     * Повертає {шлях PNG, модель} або null (вимкнено, немає скіна, нік без скіна, помилка). Скіни інших гравців на
     * серверах дає сам сервер (SkinsRestorer підписує їх Mojang), тут нічого не треба.
     */
    public static String[] horizonSkin(File baseDir, Session session, Properties launcherProperties) {
        try {
            if (session == null || launcherProperties == null || !enabled(baseDir)) return null;
            String nick = session.getName();
            if (nick == null || !nick.matches("[A-Za-z0-9_]{1,32}")) return null;
            String[] own = fetchOwn(baseDir, nick, launcherProperties);
            if (own == null) {
                log.info("Skins: Horizon, no own skin for " + nick);
                return null;
            }
            JsonNode skin = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(java.util.Base64.getDecoder().decode(own[0])).path("textures").path("SKIN");
            String url = skin.path("url").asText("");
            if (!url.matches("https?://textures\\.minecraft\\.net/texture/[0-9a-fA-F]{16,128}")) {
                log.info("Skins: Horizon, unexpected skin address " + url);
                return null;
            }
            String hash = url.substring(url.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            File png = new File(new File(new File(baseDir, "launcher"), "skins"), hash + ".png");
            if (!png.isFile() || png.length() == 0) {
                png.getParentFile().mkdirs();
                File part = new File(png.getPath() + ".part");
                com.skcraft.launcher.util.HttpRequest.get(new java.net.URL(url.replaceFirst("^http:", "https:")))
                        .execute().expectResponseCode(200).saveContent(part);
                Files.move(part.toPath(), png.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            String model = "slim".equals(skin.path("metadata").path("model").asText("")) ? "slim" : "classic";
            log.info("Skins: Horizon, own skin from " + own[2] + " (" + model + ")");
            return new String[]{png.getAbsolutePath(), model};
        } catch (Exception e) {
            log.log(Level.INFO, "Skins: Horizon, not this time", e);
            return null;
        }
    }

    /**
     * 18.12.2026 (тікет #477): нік останньої гри малими літерами, або null. {@link #fetchOwn} пише
     * {@code <база>/launcher/skins/<нік>.txt} на кожному запуску гри, тож найновіший файл це останній нік.
     */
    public static String lastNick(File baseDir) {
        File[] files = new File(new File(baseDir, "launcher"), "skins").listFiles();
        File best = null;
        if (files != null) for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".txt") && (best == null || f.lastModified() > best.lastModified())) best = f;
        }
        return best == null ? null : best.getName().substring(0, best.getName().length() - ".txt".length());
    }

    /** Свій скін {текстура, підпис, звідки (gc / dayz)} з сервера, без мережі з диска; null, якщо скіна немає. */
    static String[] fetchOwn(File baseDir, String nick, Properties launcherProperties) {
        File cache = new File(new File(new File(baseDir, "launcher"), "skins"), nick.toLowerCase(Locale.ROOT) + ".txt");
        try {
            JsonNode n = new ServerAccount(launcherProperties).textures(nick).path("skins").path(nick.toLowerCase(Locale.ROOT));
            String[] s = n.isObject() ? new String[]{n.path("value").asText(""), n.path("signature").asText(""), n.path("from").asText("gc")} : null;
            if (s != null && (s[0].isEmpty() || s[1].isEmpty())) s = null;
            cache.getParentFile().mkdirs();
            Files.write(cache.toPath(), (s == null ? "none\n" : s[0] + "\n" + s[1] + "\n" + s[2] + "\n").getBytes(StandardCharsets.UTF_8));
            return s;
        } catch (IOException e) {
            log.info("Skins: server did not answer (" + e + "), using the saved skin");
            try {
                if (!cache.isFile()) return null;
                String[] l = new String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8).split("\\r?\\n");
                return l.length >= 3 && !l[0].isEmpty() && !l[1].isEmpty() ? new String[]{l[0], l[1], l[2]} : null;
            } catch (IOException e2) {
                return null;
            }
        }
    }
}
