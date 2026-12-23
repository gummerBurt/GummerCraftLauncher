/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.FriendPackCheck;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;

/**
 * 21.12.2026 (гаммер схвалив: «Є нова версія ... Що змінилось від автора ... бекап»): збірка, встановлена зі «Спільноти»,
 * як третє джерело для {@link MrpackUpdate} поруч з Modrinth і CurseForge: ті самі вікна, стрілка оновлення, резервна
 * копія і «Повернути версію». У {@code mrpack.json} записано публікацію ({@value #ID}), її версію ({@value #VER}) і автора
 * ({@value #BY}). Сервер тримає лише останній файл публікації, тож оновлення завжди до найновішої версії. Кожен файл
 * проходить ту саму перевірку, що і під час встановлення ({@link FriendPackCheck}).
 */
public final class HubPack {

    static final String ID = "hub", VER = "hubVer", BY = "hubBy";
    private static final long TTL = 5 * 60_000L;
    private static final Map<String, Object[]> SEEN = new ConcurrentHashMap<String, Object[]>();

    private HubPack() {
    }

    public static boolean is(JsonNode info) {
        return info != null && !info.path(ID).asText("").isEmpty();
    }

    /** Публікація, з якої збірка, або порожньо. */
    public static String idOf(Instance in) {
        JsonNode i = in == null || !in.isMrpack() ? null : MrpackPacks.info(in);
        return i == null ? "" : i.path(ID).asText("");
    }

    /** Встановлена версія публікації (0: збірка не зі «Спільноти»). */
    public static int versionOf(Instance in) {
        JsonNode i = in == null || !in.isMrpack() ? null : MrpackPacks.info(in);
        return is(i) ? i.path(VER).asInt(1) : 0;
    }

    /** Нова версія {@code pub} для тієї самої гри і модлоадера: оновлюється сама збірка, світи цілі. */
    public static boolean sameGame(Instance in, String mc, String loader) {
        JsonNode i = in == null ? null : MrpackPacks.info(in);
        return i != null && i.path("mc").asText("").equals(mc) && loader(i.path("loader").asText("")).equals(loader(loader));
    }

    static void write(ObjectNode info, String id, int ver, String by) {
        info.put(ID, id);
        info.put(VER, ver);
        info.put("versionNumber", String.valueOf(ver));
        if (by != null && !by.isEmpty()) info.put(BY, by);
    }

    private static String loader(String l) {
        return l == null || l.isEmpty() ? "vanilla" : l;
    }

    static void forget(JsonNode info) {
        SEEN.remove(info.path(ID).asText(""));
    }

    private static Hub.Versions versions(String id) throws IOException {
        Object[] c = SEEN.get(id);
        if (c != null && System.currentTimeMillis() - (Long) c[0] < TTL) return (Hub.Versions) c[1];
        Hub.Versions v = Hub.versions(id);
        SEEN.put(id, new Object[]{System.currentTimeMillis(), v});
        return v;
    }

    static MrpackUpdate.Check check(JsonNode info) throws IOException {
        MrpackUpdate.Check c = new MrpackUpdate.Check();
        int have = info.path(VER).asInt(1);
        c.currentNumber = String.valueOf(have);
        Hub.Versions v;
        try {
            v = versions(info.path(ID).asText(""));
        } catch (ServerAccount.AccountException e) {
            if (!"pub_gone".equals(e.code)) throw e;
            c.gone = true;
            return c;
        }
        ModrinthBrowse.PackVersion p = pack(v);
        if (v.ver <= have) c.current = v.ver == have ? p : null;
        else if (v.mc.equals(info.path("mc").asText("")) && loader(v.loader).equals(loader(info.path("loader").asText("")))) c.newest = p;
        else c.otherGame = p;
        return c;
    }

    private static ModrinthBrowse.PackVersion pack(Hub.Versions v) {
        ModrinthBrowse.PackVersion p = new ModrinthBrowse.PackVersion();
        p.id = String.valueOf(v.ver);
        p.number = p.id;
        p.name = p.id;
        p.type = "release";
        p.date = Instant.ofEpochSecond(v.at).toString();
        p.games.add(v.mc);
        p.loaders.add(loader(v.loader));
        p.extra = v;
        return p;
    }

    /** Що автор написав про версії після {@code after}, від новішої; null: нічого не написав. */
    static String changelog(JsonNode info) throws IOException {
        return changelog(versions(info.path(ID).asText("")).list, info.path(VER).asInt(1));
    }

    public static String changelog(List<Hub.Version> all, int after) {
        StringBuilder out = new StringBuilder();
        for (Hub.Version v : all) {
            if (v.ver <= after || v.news.isEmpty()) continue;
            if (out.length() > 0) out.append("\n\n");
            out.append(SharedLocale.tr("mrpack.hub.version", String.valueOf(v.ver), new SimpleDateFormat("dd.MM.yyyy").format(new Date(v.at * 1000))));
            out.append('\n').append(v.news);
        }
        return out.length() == 0 ? null : out.toString();
    }

    /**
     * Файл версії, завантажений і перевірений. {@code skipped}: сюди назви модів, яких немає на сайтах, їх у файлі вже
     * немає. Поганий файл: помилка з людським текстом, збірка не змінюється.
     */
    static File download(JsonNode info, ModrinthBrowse.PackVersion target, File temp, List<String> skipped, LongConsumer progress) throws Exception {
        Hub.Versions v = (Hub.Versions) target.extra;
        File dir = new File(temp, "hub-update-" + System.currentTimeMillis());
        dir.mkdirs();
        try {
            File got = new File(dir, "pack.mrpack");
            Hub.download(info.path(ID).asText(""), v.size, v.sha, got, progress);
            FriendPackCheck.Report r = FriendPackCheck.check(got, dir);
            if (r.blocked()) throw new IOException(SharedLocale.tr(r.malware.isEmpty() ? "mrpack.hub.broken" : "mrpack.hub.malware"));
            File ready = r.clean;
            if (r.doubtful()) {
                for (FriendPackCheck.Unknown u : r.unknown) skipped.add(u.name);
                for (String s : r.suspicious) skipped.add(s.replaceAll("^.*/", "").replaceAll(": .*$", ""));
                ready = r.withoutUnknown();
            }
            File out = File.createTempFile("gummer-hubupdate-", ".mrpack", temp);
            Files.move(ready.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return out;
        } finally {
            MrpackUpdate.deleteTree(dir);
        }
    }

    /** Номери файлів CurseForge зі списку поруч з індексом ({@link MrpackExport#CF_FILE}). */
    static List<Integer> curseIds(JsonNode list) {
        if (list == null) return Collections.emptyList();
        List<Integer> ids = new ArrayList<Integer>();
        for (JsonNode f : list.path("files")) {
            int id = f.path("fileID").asInt(0);
            if (id > 0 && !ids.contains(id)) ids.add(id);
        }
        return ids;
    }
}
