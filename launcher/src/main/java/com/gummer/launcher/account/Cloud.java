/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.curseforge.CurseForge;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.modrinth.HubPack;
import com.gummer.launcher.modrinth.MrpackExport;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.HttpRequest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 22.12.2026 (гаммер: «Пороби всім автоматичні хмари, але щоб в гравців від них глючити не почало. Хмари по ніку,
 * зберігається лише необхідний мінімум. Світи зберігати не будемо»): налаштування і список збірок в акаунті ГК.
 *
 * <p>Щоб нічого не глючило, хмара лише пише. Кожен ПК має свій запис, тож два ПК нічого не перетирають один в одного, а
 * збережене потрапляє в лаунчер тільки тоді, коли гравець натисне кнопку у вікні «Хмара». Немає мережі чи сервер
 * відмовив: спроба пізніше, гравець нічого не бачить. Під час гри хмара мовчить.</p>
 *
 * <p>Є: вигляд, мова і сповіщення ({@link #PREFS}); назва, версія гри, модлоадер і джерело збірки (Modrinth, CurseForge,
 * «Спільнота»), а для власних збірок ще назви і відбитки модів. Немає: світів, конфігів, скріншотів, самих файлів,
 * паролів, токенів, шляхів, назви ПК.</p>
 */
public final class Cloud {

    private static final Logger log = Logger.getLogger(Cloud.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final String ON = "cloud.on", DEV = "cloud.dev", SENT = "cloud.sent", KNOWN = "cloud.known";
    /** Що їде з налаштувань панелі; решта ключів (входи, чернетки, місця вікон, розкладки з картинками) ні. */
    static final List<String> PREFS = Collections.unmodifiableList(Arrays.asList("desktopSort", "desktopList", "desktopTiles", "desktopTileDim",
            "notify.request", "notify.invite", "notify.message", "notify.world", "notify.want", "notify.joinAsk", "notify.joinMine", "notify.away",
            "notify.sound", "notify.mention", "notify.windows", "friends.worldOnlyChosen", "look.glassDark", "overlay.pin", "quickJoin"));
    private static final List<String> LOOKS = Arrays.asList("glass", "classic", "library");
    static final int BUILDS = 40, MODS = 500, BYTES = 60 * 1024;
    private static final long TICK = 10 * 60_000L, FRESH_SEC = 6 * 86400L;

    private Cloud() {
    }

    /** Збірка з хмари. */
    public static final class Build {
        /** {@code mr} Modrinth, {@code cf} CurseForge, {@code hub} «Спільнота», {@code own} своя (моди списком). */
        public final String kind;
        /** Проєкт (публікація) і версія на сайті. */
        public final String project, version;
        public final String title, mc, loader, loaderVersion;
        public final int mods;
        /** Коли грали востаннє (с), 0: ніколи. */
        public final long played;
        /** {назва файлу, sha1 шістнадцятковим, fingerprint CurseForge}. */
        public final List<String[]> files = new ArrayList<String[]>();

        Build(JsonNode n) {
            kind = n.path("k").asText("own");
            project = n.path("p").asText("");
            version = n.path("v").asText("");
            title = n.path("t").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("l").asText("");
            loaderVersion = n.path("lv").asText("");
            mods = Math.max(0, n.path("n").asInt(0));
            played = n.path("at").asLong(0);
            for (JsonNode m : n.path("m")) {
                String sha = hex(m.path(1).asText(""));
                if (sha != null && m.path(2).asText("").matches("[0-9]{1,10}") && m.path(0).asText("").matches("[^/\\\\:*?\"<>|\\x00-\\x1f]{1,180}[.]jar")) files.add(new String[]{m.path(0).asText(), sha, m.path(2).asText()});
            }
        }

        /** Список модів не вмістився в хмару: відновити можна лише назву, версію і модлоадер. */
        public boolean cut() {
            return "own".equals(kind) && files.size() < mods;
        }

        /** Для ключа {@code fabric-loader} назва {@code fabric}. */
        public String loaderName() {
            return loader.isEmpty() ? "vanilla" : loader.replace("-loader", "");
        }
    }

    /** Запис одного ПК. */
    public static final class Pc {
        public final String dev, os;
        public final long at;
        public final boolean mine;
        public final List<Build> builds = new ArrayList<Build>();
        final JsonNode data;

        Pc(JsonNode n, JsonNode data, String my) {
            dev = n.path("dev").asText("");
            os = n.path("os").asText("");
            at = n.path("at").asLong(0);
            mine = dev.equals(my);
            this.data = data;
            for (JsonNode b : data.path("builds")) builds.add(new Build(b));
        }
    }

    // ------------------------------------------------------------------ стан

    public static boolean on() {
        return LauncherPrefs.getBoolean(ON, true);
    }

    public static void on(boolean on) {
        LauncherPrefs.set(ON, on);
        if (on) LauncherPrefs.set(SENT, "");
    }

    /** Номер цього ПК: випадковий, з анонімним сигналом онлайну ({@code community.iid}) не пов'язаний. */
    static String dev() {
        String v = LauncherPrefs.getString(DEV, "");
        if (v.matches("[0-9a-f]{24}")) return v;
        byte[] b = new byte[12];
        new SecureRandom().nextBytes(b);
        v = hexOf(b);
        LauncherPrefs.set(DEV, v);
        return v;
    }

    /** Коли цей ПК востаннє збережено в хмарі поточного акаунта (с), 0: ще ні. */
    public static long savedAt() {
        String[] s = LauncherPrefs.getString(SENT, "").split("[|]");
        ServerAccount.Login l = ServerAccount.saved();
        return s.length == 3 && l != null && s[0].equalsIgnoreCase(l.nick) ? Long.parseLong(s[2]) : 0;
    }

    private static Thread worker;

    /** {@code offer}: на цьому ПК вперше, а в хмарі є збірки, яких тут немає (виклик не з потоку вікна). */
    public static synchronized void start(final Launcher launcher, final Runnable offer) {
        if (worker != null) return;
        worker = new Thread(() -> {
            try {
                Thread.sleep(90_000L); // запуск лаунчера важливіший
                while (true) {
                    tick(launcher, offer);
                    Thread.sleep(TICK);
                }
            } catch (InterruptedException ignored) {
                // лаунчер закривається
            }
        }, "GummerCraft cloud");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    private static void tick(Launcher launcher, Runnable offer) throws InterruptedException {
        ServerAccount.Login l = ServerAccount.saved();
        if (!on() || l == null || Uninstall.RUNNING_GAMES.get() > 0) return;
        try {
            String nick = l.nick.toLowerCase(Locale.ROOT);
            List<String> known = Arrays.asList(LauncherPrefs.getString(KNOWN, "").split(","));
            if (!known.contains(nick)) {
                boolean any = !missing(launcher, load()).isEmpty();
                LauncherPrefs.set(KNOWN, (known.size() > 20 ? "" : LauncherPrefs.getString(KNOWN, "") + ",") + nick);
                if (any && offer != null) offer.run();
            }
            save(launcher, false);
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Cloud: later", e);
        }
    }

    /** Зберегти цей ПК. {@code now}: і тоді, коли нічого не змінилось. false: гра запущена або зберігати нічого. */
    public static boolean save(Launcher launcher, boolean now) throws IOException, InterruptedException {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) return false;
        ObjectNode data = collect(launcher);
        if (data == null) return false;
        String sum = hexOf(sha1(data.toString().getBytes(StandardCharsets.UTF_8)));
        String[] s = LauncherPrefs.getString(SENT, "").split("[|]");
        long sec = System.currentTimeMillis() / 1000;
        if (!now && s.length == 3 && s[0].equalsIgnoreCase(l.nick) && s[1].equals(sum) && sec - Long.parseLong(s[2]) < FRESH_SEC) return true;
        Friends.ask("cloud_put", "dev", dev(), "os", os(), "data", Base64.getEncoder().encodeToString(squeeze(data)));
        LauncherPrefs.set(SENT, l.nick + "|" + sum + "|" + sec);
        return true;
    }

    /** Усі ПК акаунта, новіші перші. */
    public static List<Pc> load() throws IOException {
        List<Pc> out = new ArrayList<Pc>();
        for (JsonNode n : Friends.ask("cloud_get").path("list")) {
            JsonNode d = unsqueeze(n.path("data").asText(""));
            if (d != null && d.path("v").asInt(0) == 1) out.add(new Pc(n, d, dev()));
        }
        return out;
    }

    /** Стерти все, що є в хмарі. */
    public static void clear() throws IOException {
        Friends.ask("cloud_del");
        LauncherPrefs.set(SENT, "");
    }

    // ------------------------------------------------------------------ що їде

    /** null: почалась гра. */
    static ObjectNode collect(Launcher launcher) throws InterruptedException {
        ObjectNode data = MAPPER.createObjectNode();
        data.put("v", 1);
        ObjectNode set = data.putObject("set");
        for (String k : PREFS) {
            String v = LauncherPrefs.getString(k, null);
            if (v != null && v.length() <= 40) set.put(k, v);
        }
        ObjectNode cfg = data.putObject("cfg");
        cfg.put("lang", launcher.getConfig().getLang());
        cfg.put("look", launcher.getConfig().getLauncherLook());
        List<Instance> all = new ArrayList<Instance>();
        for (int i = 0; i < launcher.getInstances().size(); i++) {
            Instance in = launcher.getInstances().get(i);
            // збірки серверів GummerCraft і так є в кожного, а копію модпака за списком модів не зібрати
            if (in.isInstalled() && in.isLocal() && (in.isBuiltIn() || in.isCopy()) && !new File(in.getDir(), MrpackExport.FROM_PACK).isFile()) all.add(in);
        }
        all.sort((a, b) -> Long.compare(at(b), at(a)));
        ArrayNode builds = data.putArray("builds");
        Map<String, String> sums = readSums(), used = new HashMap<String, String>();
        for (Instance in : all.subList(0, Math.min(BUILDS, all.size()))) {
            if (Uninstall.RUNNING_GAMES.get() > 0) return null;
            try {
                ObjectNode b = build(in, sums, used);
                if (b != null) builds.add(b);
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Cloud: skipping " + in.getName(), e);
            }
        }
        writeSums(used);
        return data;
    }

    private static long at(Instance in) {
        return in.getLastAccessed() == null ? 0 : in.getLastAccessed().getTime();
    }

    private static ObjectNode build(Instance in, Map<String, String> sums, Map<String, String> used) throws IOException, InterruptedException {
        String mc = InstanceCopies.minecraftVersionOf(in);
        String[] loader = in.isVanilla() ? new String[0] : MrpackExport.loaderOf(in);
        JsonNode info = in.isMrpack() ? MrpackPacks.info(in) : null;
        String project = info == null ? "" : info.path("projectId").asText("");
        String hub = HubPack.idOf(in);
        ObjectNode b = MAPPER.createObjectNode();
        if (!hub.isEmpty()) {
            b.put("k", "hub").put("p", hub).put("v", String.valueOf(HubPack.versionOf(in)));
        } else if (project.startsWith("cf-")) {
            b.put("k", "cf").put("p", project).put("v", info.path("cfFileId").asText(""));
        } else if (!project.isEmpty()) {
            b.put("k", "mr").put("p", project).put("v", info.path("mrVersionId").asText(""));
        } else if (mc == null || loader == null) {
            return null; // версія ще невідома: збірку жодного разу не запускали
        } else {
            b.put("k", "own");
        }
        String title = in.getTitle();
        b.put("t", title.length() > 80 ? title.substring(0, 80) : title);
        b.put("mc", mc == null ? "" : mc);
        b.put("l", loader != null && loader.length == 2 ? loader[0] : "");
        b.put("lv", loader != null && loader.length == 2 ? loader[1] : "");
        b.put("at", at(in) / 86_400_000L * 86_400L); // день: щоразу після гри запис не переписується
        int n = 0;
        ArrayNode mods = "own".equals(b.path("k").asText()) ? b.putArray("m") : null;
        for (InstanceMods.Mod m : InstanceMods.list(in)) {
            if (!m.enabled) continue;
            n++;
            if (mods == null || mods.size() >= MODS) continue;
            String[] s = sum(m.file, sums, used);
            mods.addArray().add(m.file.getName()).add(s[0]).add(s[1]);
        }
        b.put("n", n);
        return b;
    }

    /** {sha1 base64, fingerprint} файлу; повторно читається лише змінений файл. */
    private static String[] sum(File f, Map<String, String> sums, Map<String, String> used) throws IOException, InterruptedException {
        String key = f.getName() + "|" + f.length() + "|" + f.lastModified(), v = sums.get(key);
        if (v == null) {
            v = Base64.getEncoder().withoutPadding().encodeToString(sha1(Files.readAllBytes(f.toPath()))) + "|" + CurseForge.fingerprint(f);
            sums.put(key, v);
            Thread.sleep(15); // диск не лише для хмари
        }
        used.put(key, v);
        return v.split("[|]");
    }

    private static File sumsFile() {
        return new File(LauncherPrefs.baseDir(), "cache/cloud-mods.json");
    }

    private static Map<String, String> readSums() {
        Map<String, String> out = new HashMap<String, String>();
        try {
            JsonNode n = MAPPER.readTree(sumsFile());
            for (java.util.Iterator<Map.Entry<String, JsonNode>> it = n.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                if (e.getValue().asText("").matches("[A-Za-z0-9+/]{27}[|][0-9]+")) out.put(e.getKey(), e.getValue().asText());
            }
        } catch (IOException | RuntimeException ignored) {
            // ще немає чи зіпсований: порахується заново
        }
        return out;
    }

    private static void writeSums(Map<String, String> sums) {
        try {
            sumsFile().getParentFile().mkdirs();
            Files.write(sumsFile().toPath(), MAPPER.writeValueAsBytes(sums));
        } catch (IOException e) {
            log.log(Level.FINE, "Cloud: no cache", e);
        }
    }

    /** Стиснути; завелике втрачає списки модів, починаючи зі збірок, у які давно не грали. */
    static byte[] squeeze(ObjectNode data) throws IOException {
        ObjectNode d = data.deepCopy();
        byte[] out = gzip(d.toString());
        for (int i = d.path("builds").size() - 1; i >= 0 && out.length > BYTES; i--) {
            JsonNode b = d.path("builds").path(i);
            if (b.has("m")) {
                ((ObjectNode) b).putArray("m");
                out = gzip(d.toString());
            }
        }
        return out;
    }

    private static byte[] gzip(String s) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(bo)) {
            z.write(s.getBytes(StandardCharsets.UTF_8));
        }
        return bo.toByteArray();
    }

    /** null: зіпсоване. */
    static JsonNode unsqueeze(String base64) {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64)))) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 1 << 20) return null;
            }
            return MAPPER.readTree(bo.toByteArray());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ відновити

    /** Збірки з інших ПК, яких тут немає; однакова з двох ПК один раз. */
    public static List<Build> missing(Launcher launcher, List<Pc> pcs) {
        List<Instance> here = new ArrayList<Instance>();
        for (int i = 0; i < launcher.getInstances().size(); i++) if (launcher.getInstances().get(i).isLocal() && launcher.getInstances().get(i).isInstalled()) here.add(launcher.getInstances().get(i));
        Map<String, Build> out = new LinkedHashMap<String, Build>();
        for (Pc p : pcs) {
            if (p.mine) continue;
            for (Build b : p.builds) {
                boolean have = false;
                for (Instance in : here) have |= same(b, in);
                if (!have) out.putIfAbsent(b.kind + "|" + (b.project.isEmpty() ? b.title + "|" + b.mc + "|" + b.loader : b.project), b);
            }
        }
        return new ArrayList<Build>(out.values());
    }

    private static boolean same(Build b, Instance in) {
        if ("hub".equals(b.kind)) return b.project.equals(HubPack.idOf(in));
        JsonNode info = in.isMrpack() ? MrpackPacks.info(in) : null;
        if (!"own".equals(b.kind)) return info != null && b.project.equals(info.path("projectId").asText(""));
        return b.title.equals(in.getTitle()) && b.mc.equals(String.valueOf(InstanceCopies.minecraftVersionOf(in)));
    }

    /** Чи є в записі налаштування. */
    public static boolean hasSettings(Pc p) {
        return p.data.path("set").size() > 0 || p.data.path("cfg").size() > 0;
    }

    /** Налаштування з іншого ПК; true: мова чи вигляд лаунчера інші, потрібен перезапуск. */
    public static boolean apply(Launcher launcher, Pc p) {
        for (String k : PREFS) {
            JsonNode v = p.data.path("set").get(k);
            if (v == null || !v.isTextual() || v.asText().length() > 40) continue;
            if ("true".equals(v.asText()) || "false".equals(v.asText())) LauncherPrefs.set(k, "true".equals(v.asText()));
            else LauncherPrefs.set(k, v.asText());
        }
        String lang = p.data.path("cfg").path("lang").asText(""), look = p.data.path("cfg").path("look").asText("");
        boolean again = false;
        if (("Українська".equals(lang) || "English".equals(lang)) && !lang.equals(launcher.getConfig().getLang())) {
            launcher.getConfig().setLang(lang);
            again = true;
        }
        if (LOOKS.contains(look) && !look.equals(launcher.getConfig().getLauncherLook())) {
            launcher.getConfig().setLauncherLook(look);
            again = true;
        }
        if (again) Persistence.commitAndForget(launcher.getConfig());
        return again;
    }

    /**
     * Власна збірка файлом .mrpack: моди посиланнями на Modrinth, а чого там немає, на CurseForge (як в експорті).
     * Повертає назви модів, яких немає ні там, ні там.
     */
    public static List<String> pack(Launcher launcher, Build b, File out) throws IOException, InterruptedException {
        ObjectNode index = MAPPER.createObjectNode();
        index.put("formatVersion", 1).put("game", "minecraft").put("versionId", "1").put("name", b.title).put("summary", "GummerCraft Launcher");
        ArrayNode files = index.putArray("files"), curse = MAPPER.createArrayNode();
        List<String[]> left = new ArrayList<String[]>();
        List<String> lost = new ArrayList<String>();
        IOException down = null;
        if (!b.files.isEmpty()) {
            List<String> shas = new ArrayList<String>();
            for (String[] f : b.files) shas.add(f[1]);
            Map<String, Object> body = new HashMap<String, Object>();
            body.put("hashes", shas);
            body.put("algorithm", "sha1");
            JsonNode versions = com.fasterxml.jackson.databind.node.MissingNode.getInstance();
            try {
                versions = MAPPER.readTree(HttpRequest.post(new URL("https://api.modrinth.com/v2/version_files")).bodyJson(body).execute()
                        .expectResponseCode(200).returnContent().asString("UTF-8"));
            } catch (IOException e) {
                down = e; // 29.12.2026: решту шукаємо на CurseForge; чого немає і там, невідомо, тоді помилка
            }
            for (String[] f : b.files) {
                JsonNode hit = null;
                for (JsonNode x : versions.path(f[1]).path("files")) {
                    if (f[1].equalsIgnoreCase(x.path("hashes").path("sha1").asText("")) && x.path("url").asText("").startsWith("https://cdn.modrinth.com/")
                            && x.path("hashes").hasNonNull("sha512")) hit = x;
                }
                if (hit == null) {
                    left.add(f);
                    continue;
                }
                ObjectNode o = files.addObject().put("path", "mods/" + f[0]);
                o.putObject("hashes").put("sha1", f[1]).put("sha512", hit.path("hashes").path("sha512").asText());
                o.putArray("downloads").add(hit.path("url").asText());
                o.put("fileSize", hit.path("size").asLong(0));
            }
        }
        if (!left.isEmpty()) {
            List<Long> fps = new ArrayList<Long>();
            for (String[] f : left) fps.add(Long.parseLong(f[2]));
            Map<Long, int[]> found = CurseForge.matchFingerprints(launcher, fps);
            for (String[] f : left) {
                int[] id = found.get(Long.parseLong(f[2]));
                if (id == null) lost.add(f[0]);
                else curse.addObject().put("projectID", id[1]).put("fileID", id[0]).put("path", "mods/" + f[0]).put("sha1", f[1]).put("name", f[0]);
            }
        }
        if (down != null && !lost.isEmpty()) throw down;
        ObjectNode deps = index.putObject("dependencies").put("minecraft", b.mc);
        if (!b.loader.isEmpty()) deps.put(b.loader, b.loaderVersion);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            z.putNextEntry(new ZipEntry("modrinth.index.json"));
            z.write(MAPPER.writeValueAsBytes(index));
            z.closeEntry();
            if (curse.size() > 0) {
                ObjectNode cf = MAPPER.createObjectNode().put("formatVersion", 1);
                cf.set("files", curse);
                z.putNextEntry(new ZipEntry(MrpackExport.CF_FILE));
                z.write(MAPPER.writeValueAsBytes(cf));
                z.closeEntry();
            }
        }
        return lost;
    }

    // ------------------------------------------------------------------ дрібне

    private static String os() {
        String s = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return s.contains("win") ? "Windows" : s.contains("mac") ? "macOS" : "Linux";
    }

    private static byte[] sha1(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(b);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hexOf(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        return sb.toString();
    }

    private static String hex(String base64) {
        try {
            byte[] b = Base64.getDecoder().decode(base64);
            return b.length == 20 ? hexOf(b) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
