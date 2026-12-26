package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.FriendPackCheck;
import com.gummer.launcher.manage.HostInvite;
import com.gummer.launcher.manage.ModInfo;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.ServerMaker;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.logging.Logger;

/**
 * 26.12.2026 (гаммер: синхрон з однією згодою): збірка сервера ГК хоста як ще одне джерело для {@link MrpackUpdate}, поруч зі
 * «Спільнотою» ({@link HubPack}). Версія збірки це {@code rev} сервера: він росте, коли на сервері змінились моди. Моди, без
 * яких на сервер не пустить, мають збігатись з ним, а клієнтські друг може прибрати чи замінити у себе.
 */
public final class HostPack {

    static final String ID = "host", CODE = "hostCode", REV = "hostRev";
    private static final Logger log = Logger.getLogger(HostPack.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HostPack() {
    }

    public static boolean is(JsonNode info) {
        return info != null && !info.path(ID).asText("").isEmpty() && !info.path(CODE).asText("").isEmpty();
    }

    public static boolean is(Instance in) {
        return in != null && in.isMrpack() && in.isLocal() && is(MrpackPacks.info(in));
    }

    static void write(ObjectNode info, String id, String code, int rev) {
        info.put(ID, id).put(CODE, code).put(REV, rev);
        info.put("versionNumber", String.valueOf(rev));
    }

    /** Нове запрошення на той самий сервер: попередній код міг перестати діяти. */
    public static void code(Instance in, String code) {
        JsonNode info = is(in) ? MrpackPacks.info(in) : null;
        if (info == null || info.path(CODE).asText().equals(code)) return;
        ObjectNode now = info.deepCopy();
        now.put(CODE, code);
        try {
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(in.getDir(), MrpackPacks.INFO), now);
            MrpackPacks.forgetInfo(in.getDir());
            MrpackUpdate.forget(in);
        } catch (IOException e) {
            log.info("Server build: the new invite code was not saved: " + e);
        }
    }

    private static String loader(String l) {
        return l == null || l.isEmpty() ? "vanilla" : l;
    }

    private static boolean sameGame(JsonNode info, HostInvite.Info i) {
        return i.mc.equals(info.path("mc").asText("")) && loader(i.loader).equals(loader(info.path("loader").asText("")));
    }

    static MrpackUpdate.Check check(JsonNode info) throws IOException {
        MrpackUpdate.Check c = new MrpackUpdate.Check();
        int have = info.path(REV).asInt(1);
        c.currentNumber = String.valueOf(have);
        HostInvite.Info i;
        try {
            i = HostInvite.info(info.path(CODE).asText());
        } catch (ServerMaker.Refused e) {
            if (e.code != 404) throw e;
            c.gone = true;
            return c;
        }
        ModrinthBrowse.PackVersion p = target(i);
        if (i.rev <= have) c.current = i.rev == have ? p : null;
        else if (sameGame(info, i)) c.newest = p;
        else c.otherGame = p;
        return c;
    }

    static ModrinthBrowse.PackVersion target(HostInvite.Info i) {
        ModrinthBrowse.PackVersion p = new ModrinthBrowse.PackVersion();
        p.id = String.valueOf(i.rev);
        p.number = p.id;
        p.name = p.id;
        p.type = "release";
        p.games.add(i.mc);
        p.loaders.add(loader(i.loader));
        p.extra = i;
        return p;
    }

    /** Файл збірки сервера, перевірений. {@code plan.report}: що про нього варто знати гравцю. */
    static File download(String code, File temp, MrpackUpdate.Plan plan, LongConsumer progress) throws Exception {
        temp.mkdirs();
        File dir = new File(temp, "host-update-" + System.currentTimeMillis());
        dir.mkdirs();
        try {
            File got = new File(dir, "pack.mrpack");
            HostInvite.download(code, got, progress);
            FriendPackCheck.Report r = FriendPackCheck.check(got, dir);
            if (r.blocked()) throw new IOException(SharedLocale.tr(r.malware.isEmpty() ? "mrpack.hub.broken" : "mrpack.hub.malware"));
            plan.report = r;
            File out = File.createTempFile("gummer-hostupdate-", ".mrpack", temp);
            Files.move(r.clean.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return out;
        } finally {
            MrpackUpdate.deleteTree(dir);
        }
    }

    static File download(JsonNode info, File temp, MrpackUpdate.Plan plan) throws Exception {
        return download(info.path(CODE).asText(), temp, plan, got -> {
        });
    }

    /** Мод, без якого сервер не пустить. */
    static boolean needed(MrpackUpdate.Entry e) {
        return e.path.startsWith("mods/") && !e.client;
    }

    /**
     * Після звичайного порівняння. Мод, потрібний серверу, береться з сервера, навіть якщо друг його вимкнув, прибрав чи замінив:
     * інакше на сервер не зайти.
     */
    static void adjust(MrpackUpdate.Plan plan, File content) throws IOException {
        Map<String, MrpackUpdate.Change> to = new HashMap<String, MrpackUpdate.Change>();
        for (MrpackUpdate.Change c : plan.changes) if (c.newPath != null) to.put(c.newPath, c);
        for (MrpackUpdate.Entry e : plan.entries.values()) {
            if (!needed(e)) continue;
            MrpackUpdate.Change c = to.get(e.path);
            if (c != null) {
                if (c.type == MrpackUpdate.Change.Type.ADD || c.type == MrpackUpdate.Change.Type.UPDATE && !c.disabled) continue;
                plan.changes.remove(c);
                plan.changes.add(c.type == MrpackUpdate.Change.Type.DELETED_BY_YOU ? add(e.path) : update(c.path, e.path));
                continue;
            }
            String[] cur = MrpackUpdate.state(content, e.path);
            if (cur == null) plan.changes.add(add(e.path));
            else if ("1".equals(cur[1]) || !e.sha1.isEmpty() && !cur[0].equalsIgnoreCase(e.sha1)) plan.changes.add(update(e.path, e.path));
        }
    }

    private static MrpackUpdate.Change add(String path) {
        return new MrpackUpdate.Change(MrpackUpdate.Change.Type.ADD, path, path, false);
    }

    private static MrpackUpdate.Change update(String was, String path) {
        return new MrpackUpdate.Change(MrpackUpdate.Change.Type.UPDATE, was, path, false);
    }

    /** Друг міг встановити той самий мод під іншою назвою. Дві копії гра не запустить, тому залишається версія сервера. */
    static void doubles(MrpackUpdate.Plan plan, File tmp, File content) {
        Set<String> ids = new HashSet<String>(), busy = new HashSet<String>();
        for (MrpackUpdate.Change c : plan.changes) {
            busy.add(c.path);
            MrpackUpdate.Entry e = c.newPath == null ? null : plan.entries.get(c.newPath);
            if (e == null || !needed(e)) continue;
            File f = new File(tmp, c.newPath);
            String id = f.isFile() ? ModInfo.idOf(f) : null;
            if (id != null) ids.add(id);
        }
        File[] mods = new File(content, "mods").listFiles();
        if (mods == null || ids.isEmpty()) return;
        for (File f : mods) {
            String path = "mods/" + f.getName();
            if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".jar") || busy.contains(path) || plan.entries.containsKey(path)) continue;
            String id = ModInfo.idOf(f);
            if (id != null && ids.contains(id)) plan.changes.add(new MrpackUpdate.Change(MrpackUpdate.Change.Type.REMOVE, path, null, false));
        }
    }

    /** У звіті залишається лише те, що справді з'явиться у збірці: про решту гравець вирішив, коли її встановлював. */
    static void onlyNew(MrpackUpdate.Plan plan, List<MrpackUpdate.Change> writes) {
        if (plan.report == null) return;
        final Set<String> in = new HashSet<String>();
        for (MrpackUpdate.Change c : writes) {
            MrpackUpdate.Entry e = plan.entries.get(c.newPath);
            if (e != null) in.add(e.zipName != null ? e.zipName : e.path);
        }
        plan.report.unknown.removeIf(u -> !in.contains(u.path));
        plan.report.suspicious.removeIf(s -> !in.contains(s.substring(0, Math.max(0, s.indexOf(": ")))));
    }

    // ------------------------------------------------------------------ що нового на сервері

    /** Чим збірка друга відрізняється від сервера. */
    public static final class News {
        public final List<String> added = new ArrayList<String>(), updated = new ArrayList<String>(), removed = new ArrayList<String>();
        public HostInvite.Info server;
        /** Сервер перейшов на іншу версію гри чи модлоадер: цю збірку вже не оновити. */
        public boolean otherGame;

        public ModrinthBrowse.PackVersion target() {
            return HostPack.target(server);
        }
    }

    /** null: збірка така сама, як на сервері, або запрошення вже не діє. Мережа: не з потоку вікна. */
    public static News news(Instance in) throws IOException {
        JsonNode info = is(in) ? MrpackPacks.info(in) : null;
        if (info == null) return null;
        try {
            return news(in, HostInvite.info(info.path(CODE).asText()));
        } catch (ServerMaker.Refused e) {
            if (e.code == 404) return null;
            throw e;
        }
    }

    public static News news(Instance in, HostInvite.Info i) throws IOException {
        JsonNode info = is(in) ? MrpackPacks.info(in) : null;
        if (info == null || !i.id.equals(info.path(ID).asText()) || i.rev <= info.path(REV).asInt(1)) return null;
        News n;
        if (!sameGame(info, i)) {
            n = new News();
            n.otherGame = true;
        } else {
            File f = new File(in.getDir(), MrpackPacks.FILES);
            n = diff(HostInvite.parts(i.code), f.isFile() ? MAPPER.readTree(f).path("files") : MAPPER.createObjectNode());
            // прибраного мода на сервері вже немає, тому його справжню назву знає лише файл у збірці
            for (int k = 0; k < n.removed.size(); k++) {
                File m = new File(in.getContentDir(), "mods/" + n.removed.get(k) + ".jar");
                String title = m.isFile() ? ModInfo.of(m).name : null;
                if (title != null && !title.isEmpty()) n.removed.set(k, title);
            }
        }
        n.server = i;
        return n;
    }

    /** {@code base}: файли, які збірка отримала минулого разу ({@code mrpack-files.json}). */
    static News diff(JsonNode mods, JsonNode base) {
        News n = new News();
        Map<String, String> byProject = new HashMap<String, String>(), bySum = new HashMap<String, String>();
        Set<String> left = new LinkedHashSet<String>();
        for (Iterator<Map.Entry<String, JsonNode>> it = base.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            if (!e.getKey().startsWith("mods/")) continue;
            left.add(e.getKey());
            String p = e.getValue().path("project").asText("");
            if (p.isEmpty() && e.getValue().path("curseforge").asInt() > 0) p = "cf-" + e.getValue().path("curseforge").asInt();
            if (!p.isEmpty()) byProject.put(p, e.getKey());
            bySum.put(e.getValue().path("sha1").asText().toLowerCase(Locale.ROOT), e.getKey());
        }
        List<JsonNode> rest = new ArrayList<JsonNode>();
        for (JsonNode m : mods) {
            String same = bySum.get(m.path("sha").asText());
            if (same == null || !left.remove(same)) rest.add(m);
        }
        for (JsonNode m : rest) {
            String path = "mods/" + m.path("name").asText(), was = left.contains(path) ? path : byProject.get(m.path("pid").asText());
            (was != null && left.remove(was) ? n.updated : n.added).add(m.path("title").asText(m.path("name").asText()));
        }
        for (String p : left) n.removed.add(p.substring(5).replaceFirst("(?i)\\.jar$", ""));
        return n;
    }
}
