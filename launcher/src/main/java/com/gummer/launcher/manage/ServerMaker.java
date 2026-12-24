/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.shared.TrustedTls;
import com.gummer.launcher.util.Json;
import com.gummer.launcher.util.LauncherUa;
import com.skcraft.launcher.Instance;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 24.12.2026 (гаммер: «на будь-якій збірці гравець в два кліка робить сервер. Прямо з лаунчера»): сервер на ГК хост зі
 * збірки гравця.
 *
 * <p>Лаунчер надсилає список модів (назва, sha1, розмір), а сервіс бере їх з Modrinth. Чого там немає, те лаунчер
 * вивантажує частинами разом із zip налаштувань ({@link #DIRS}). Далі все робить сервіс, і лаунчер можна закрити.
 * Світи, скриншоти, паролі та шляхи нікуди не йдуть.</p>
 *
 * <p>Кому це доступно, вирішує сервіс: {@code GET /api/make} іншим відповідає 404, і кнопки в них немає.</p>
 */
public final class ServerMaker {

    private static final Logger log = Logger.getLogger(ServerMaker.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Адресу міняє лише перевірка на пробному сервісі. */
    public static final String SITE = System.getProperty("gc.host.url", "https://host.gummercraft.fun");
    public static final String EULA = "https://aka.ms/MinecraftEULA";
    /** Теки збірки, котрі потрібні і серверу (той самий перелік у gc-host, {@code Pack.DIRS}). */
    static final List<String> DIRS = Collections.unmodifiableList(Arrays.asList("config", "defaultconfigs", "kubejs", "scripts",
            "global_packs", "openloader", "resources", "structures", "patchouli_books", "oresources", "groovy", "tacz"));
    static final int PART = 4_000_000, MAX_FILES = 40_000;
    static final long MAX_EXTRA = 280L << 20;
    private static final String K_REF = "myServer.ref", K_FROM = "myServer.from";
    private static final long FRESH = 30 * 60_000L;

    private ServerMaker() {
    }

    /** Відмова сервісу з текстом для гравця (українською) або {@link #network}. */
    public static final class Refused extends IOException {
        public final int code;
        public final boolean network;

        Refused(int code, String text, Throwable cause) {
            super(text, cause);
            this.code = code;
            this.network = code == 0;
        }
    }

    // ------------------------------------------------------------------ чи можна

    private static volatile JsonNode options;
    private static volatile String optionsNick = "";
    private static volatile long optionsAt;
    private static volatile boolean asking;

    static {
        ServerAccount.addAccountListener(ServerMaker::refresh);
    }

    /** Спитати сервіс у фоні, чи може цей акаунт робити сервери. Викликати можна з потоку вікна. */
    public static void refresh() {
        final String nick = ServerAccount.savedNick();
        if (nick.isEmpty()) {
            options = null;
            optionsNick = "";
            return;
        }
        if (asking || nick.equals(optionsNick) && System.currentTimeMillis() - optionsAt < FRESH) return;
        asking = true;
        Thread t = new Thread(() -> {
            try {
                JsonNode n = call("GET", "/api/make", null);
                options = allowed(n) ? n : null;
                optionsNick = nick;
                optionsAt = System.currentTimeMillis();
            } catch (Refused e) {
                // 404: цьому акаунту ще не відкрито. Без мережі спитаємо наступного разу
                if (!e.network && e.code < 500) {
                    options = null;
                    optionsNick = nick;
                    optionsAt = System.currentTimeMillis();
                }
            } finally {
                asking = false;
            }
        }, "GummerCraft server maker");
        t.setDaemon(true);
        t.start();
    }

    /** Вимикач на сервісі ({@code launcher.make}). Сервіс, старший за цю можливість, поля не має: тоді кнопки немає. */
    static boolean allowed(JsonNode answer) {
        return answer.path("launcher").asBoolean(false);
    }

    /** Чи показувати кнопку: сервіс дозволив цьому акаунту. Заразом оновлює відповідь, якщо вона стара. */
    public static boolean open() {
        refresh();
        return options != null && ServerAccount.savedNick().equals(optionsNick);
    }

    public static boolean available(Instance instance) {
        return FriendPlay.availability(instance) != FriendPlay.Availability.LOCKED && open();
    }

    /** Що стане сервером. */
    public static final class Fit {
        /** Ядро (paper, vanilla, fabric, quilt, forge, neoforge) або null: для цієї версії сервера немає. */
        public final String core;
        public final String mc, loader;
        public final int mods;

        Fit(String core, String mc, String loader, int mods) {
            this.core = core;
            this.mc = mc;
            this.loader = loader;
            this.mods = mods;
        }

        /** Тариф за кількістю модів. */
        public String plan() {
            return mods == 0 ? "friends" : mods <= 40 ? "mods" : mods <= 150 ? "pack" : "max";
        }
    }

    public static Fit fit(Instance instance) {
        String mc = InstanceCopies.minecraftVersionOf(instance);
        List<File> mods = instance.isVanillaLike() ? Collections.<File>emptyList() : mods(instance, mc);
        LoaderVersion lv = LoaderVersion.of(instance);
        String section = InstanceCopies.sectionOf(instance);
        return fit(options, instance.isVanillaLike() ? null : lv != null ? lv.loader : section, lv == null ? null : lv.version, mc, mods.size());
    }

    static Fit fit(JsonNode options, String loader, String version, String mc, int mods) {
        String core = null;
        if (options != null && mc != null) {
            for (String c : loader == null ? new String[]{"paper", "vanilla"} : new String[]{loader}) {
                for (JsonNode v : options.path("cores").path(c)) if (core == null && v.asText().equals(mc)) core = c;
            }
        }
        return new Fit(core, mc, version == null ? "latest" : version, mods);
    }

    public static List<String> plans() {
        List<String> l = new ArrayList<String>();
        JsonNode o = options;
        if (o != null) for (JsonNode p : o.path("plans")) l.add(p.asText());
        return l;
    }

    /** Увімкнені моди. Старий Forge читає ще й {@code mods/<версія гри>}. */
    static List<File> mods(Instance instance, String mc) {
        File dir = InstanceMods.peekModsDir(instance);
        List<File> l = new ArrayList<File>();
        for (File d : mc == null ? new File[]{dir} : new File[]{dir, new File(dir, mc)}) {
            File[] all = d.listFiles();
            if (all == null) continue;
            Arrays.sort(all);
            for (File f : all) if (f.isFile() && f.length() > 0 && f.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) l.add(f);
        }
        return l;
    }

    // ------------------------------------------------------------------ робота

    public enum State {
        /** Лаунчер збирає і вивантажує файли: закривати його ще не можна. */
        SENDING,
        /** Далі працює сервіс. */
        MAKING, DONE, FAILED
    }

    /** Одне створення. Живе без вікна: закрите вікно його не зупиняє. */
    public static final class Job {
        /** Збірка, з якої роблять сервер ({@link Instance#getName()}), і назва сервера. */
        public final String instance, name;
        public volatile State state = State.SENDING;
        /** {@code list}, {@code pack}, {@code send}, {@code install} або готовий текст від сервісу в {@link #step}. */
        public volatile String phase = "list";
        public volatile String step = "", error = "";
        public volatile int pct;
        public volatile String ref = "", server = "", address = "";
        /** Файли дійшли, і сервіс вже створює: повтор робить він, а не лаунчер. */
        public volatile boolean sent;
        final String nick = ServerAccount.savedNick();
        /** Що не перенеслось: назва і причина. */
        public volatile List<String[]> left = Collections.emptyList();
        private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();

        Job(String instance, String name) {
            this.instance = instance;
            this.name = name;
        }

        /** Зміни приходять з фонового потоку. */
        public void listen(Runnable r) {
            listeners.add(r);
        }

        public void quiet(Runnable r) {
            listeners.remove(r);
        }

        /** Чи дивиться хтось на це зараз. */
        public boolean watched() {
            return !listeners.isEmpty();
        }

        public boolean busy() {
            return state == State.SENDING || state == State.MAKING;
        }

        void tell() {
            for (Runnable r : listeners) r.run();
        }

        void fail(String text) {
            error = text == null ? "" : text;
            state = State.FAILED;
            tell();
        }
    }

    private static volatile Job current;
    /** Кличеться з фонового потоку, коли сервер готовий або не вдався, а вікна вже немає. */
    public static volatile java.util.function.Consumer<Job> finished;

    /** Створення цього акаунта: на спільному ПК чужого не показуємо. */
    public static Job current() {
        Job j = current;
        return j != null && j.nick.equals(ServerAccount.savedNick()) ? j : null;
    }

    /** Готове чи невдале переглянуто: наступне відкриття починає спочатку. */
    public static void forget() {
        Job j = current;
        if (j != null && j.busy()) return;
        current = null;
        LauncherPrefs.set(ServerAccount.own(K_REF), "");
    }

    /**
     * Створення, розпочате до перезапуску лаунчера, або null. Мережа: не з потоку вікна.
     */
    public static synchronized Job resume() {
        if (current() != null) return current;
        if (current != null && current.busy()) return null;
        String ref = LauncherPrefs.getString(ServerAccount.own(K_REF), "");
        if (!ref.matches("[0-9a-f-]{36}")) return null;
        try {
            JsonNode n = call("GET", "/api/make/" + ref, null);
            Job j = new Job(LauncherPrefs.getString(ServerAccount.own(K_FROM), ""), n.path("name").asText());
            j.ref = ref;
            j.sent = true;
            if (n.path("state").asText().equals("files")) { // файли не дійшли, а лаунчер закрили
                LauncherPrefs.set(ServerAccount.own(K_REF), "");
                return null;
            }
            read(j, n);
            current = j;
            if (j.busy()) start(j, () -> follow(j));
            return j;
        } catch (Refused e) {
            if (e.code == 404) LauncherPrefs.set(ServerAccount.own(K_REF), "");
            return null;
        }
    }

    /**
     * @param open пускати гравців без ліцензії (лише тих, кого додано до списку)
     * @param nick під яким ніком гравець заходить у гру, або null
     */
    public static synchronized Job make(final Instance instance, final Fit fit, String name, final String plan, final boolean open, final String nick) {
        if (current != null && current.busy() && current() != null) return current;
        final Job j = new Job(instance.getName(), name);
        current = j;
        start(j, () -> send(j, instance, fit, plan, open, nick));
        return j;
    }

    /** Ще раз після невдачі на сервері. */
    public static void again(final Job j) {
        if (j.ref.isEmpty() || j.busy()) return;
        j.state = State.MAKING;
        j.phase = "install";
        j.step = "";
        j.pct = 0;
        j.tell();
        start(j, () -> {
            call("POST", "/api/make", MAPPER.createObjectNode().put("action", "again").put("ref", j.ref));
            follow(j);
        });
    }

    private interface Work {
        void run() throws IOException;
    }

    private static void start(final Job j, final Work w) {
        Thread t = new Thread(() -> {
            try {
                w.run();
            } catch (Refused e) {
                log.log(Level.INFO, "Server from build: " + e.code + " " + e.getMessage(), e.network ? e : null);
                j.fail(e.network ? null : e.getMessage());
            } catch (IOException | RuntimeException e) {
                log.log(Level.WARNING, "Server from build failed", e);
                j.fail(null);
            }
            java.util.function.Consumer<Job> f = finished;
            if (!j.watched() && f != null) f.accept(j);
        }, "GummerCraft server from build");
        t.setDaemon(true);
        t.start();
    }

    private static void send(Job j, Instance instance, Fit fit, String plan, boolean open, String nick) throws IOException {
        Map<String, File> files = new HashMap<String, File>();
        File zip = null;
        try {
            ObjectNode q = MAPPER.createObjectNode().put("action", "pack").put("name", j.name).put("core", fit.core).put("mc", fit.mc)
                    .put("loader", fit.loader).put("plan", plan).put("eula", true).put("open", open);
            if (nick != null) q.put("nick", nick);
            ArrayNode a = q.putArray("mods");
            List<File> mods = fit.mods == 0 ? Collections.<File>emptyList() : mods(instance, fit.mc);
            for (int i = 0; i < mods.size(); i++) {
                File f = mods.get(i);
                // кеш сум пишеться поруч з mods, тож для mods/1.7.10 він ліг би в саму теку модів
                String sha = "mods".equals(f.getParentFile().getName()) ? ModSides.sha1Cached(f) : sha1(f);
                a.addObject().put("name", f.getName()).put("sha", sha).put("size", f.length());
                files.put(sha, f);
                j.pct = 100 * i / mods.size();
                j.tell();
            }
            if (!mods.isEmpty()) {
                j.phase = "pack";
                j.pct = 0;
                j.tell();
                zip = File.createTempFile("gc-server-", ".zip");
                String sha = pack(InstanceMods.peekModsDir(instance).getParentFile(), zip);
                if (sha != null) {
                    q.putObject("extra").put("sha", sha).put("size", zip.length());
                    files.put(sha, zip);
                }
            }
            JsonNode n = call("POST", "/api/make", q);
            j.ref = n.path("ref").asText();
            LauncherPrefs.set(ServerAccount.own(K_REF), j.ref);
            LauncherPrefs.set(ServerAccount.own(K_FROM), j.instance);
            j.phase = "send";
            j.pct = 0;
            j.tell();
            long all = 0, done = 0;
            List<String> need = new ArrayList<String>();
            for (JsonNode s : n.path("need")) {
                File f = files.get(s.asText());
                if (f == null) throw new IOException("Unknown file requested: " + s.asText());
                need.add(s.asText());
                all += f.length();
            }
            for (String sha : need) {
                upload(j, sha, files.get(sha), done, all);
                done += files.get(sha).length();
            }
            call("POST", "/api/make", MAPPER.createObjectNode().put("action", "go").put("ref", j.ref));
        } finally {
            if (zip != null && !zip.delete()) zip.deleteOnExit();
        }
        j.sent = true;
        j.state = State.MAKING;
        j.phase = "install";
        j.pct = 0;
        j.tell();
        follow(j);
    }

    /** Частинами: Cloudflare не пропускає запитів, більших за 100 МБ, а після обриву сервіс каже, звідки продовжити. */
    private static void upload(Job j, String sha, File f, long before, long all) throws IOException {
        long at = 0;
        int bad = 0;
        try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(f, "r")) {
            while (at < f.length()) {
                byte[] b = new byte[(int) Math.min(PART, f.length() - at)];
                in.seek(at);
                in.readFully(b);
                try {
                    long have = request("POST", "/api/make/" + j.ref + "/files/" + sha + "?at=" + at, b, "application/octet-stream").path("have").asLong(-1);
                    if (have < 0 || have > f.length()) throw new IOException("Bad upload answer");
                    if (have <= at) bad++;
                    else bad = 0;
                    at = have;
                } catch (Refused e) {
                    if (!e.network && e.code < 500 && e.code != 422 && e.code != 429) throw e;
                    if (++bad > 4) throw e;
                    if (e.code == 422) at = 0;
                    pause(2000L * bad);
                }
                if (bad > 4) throw new IOException("Upload does not move");
                j.pct = (int) (100 * (before + at) / Math.max(1, all));
                j.tell();
            }
        }
    }

    private static void follow(Job j) throws IOException {
        long lost = 0;
        while (j.state == State.MAKING) {
            try {
                read(j, call("GET", "/api/make/" + j.ref, null));
                lost = 0;
            } catch (Refused e) {
                // сервіс могли перезапустити, а інтернет зникнути: сервер тим часом створюється далі
                if (!e.network && e.code < 500 && e.code != 429) throw e;
                if (lost == 0) lost = System.currentTimeMillis();
                if (System.currentTimeMillis() - lost > 5 * 60_000L) throw e;
            }
            j.tell();
            if (j.state == State.MAKING) pause(2000);
        }
    }

    static void read(Job j, JsonNode n) {
        String s = n.path("state").asText();
        j.server = n.path("server").asText("");
        j.address = n.path("address").asText("");
        List<String[]> l = new ArrayList<String[]>();
        for (JsonNode x : n.path("left")) l.add(new String[]{x.path("name").asText(), x.path("why").asText()});
        j.left = l;
        j.step = n.path("step").asText("");
        j.pct = n.path("pct").asInt();
        if (s.equals("done")) j.state = State.DONE;
        else if (s.equals("fail")) {
            j.error = n.path("error").asText("");
            j.state = State.FAILED;
        } else {
            j.phase = "install";
            j.state = State.MAKING;
        }
    }

    /** Адреса панелі цього сервера: з одноразовим входом, а без мережі просто сторінка входу. Мережа: не з потоку вікна. */
    public static String panelUrl(String server) {
        try {
            String p = call("POST", "/api/pass", MAPPER.createObjectNode().put("server", server)).path("path").asText();
            if (p.startsWith("/enter?c=")) return SITE + p;
        } catch (Refused e) {
            log.info("No panel pass: " + e.getMessage());
        }
        return SITE + "/panel" + (server.isEmpty() ? "" : "#" + server);
    }

    // ------------------------------------------------------------------ налаштування збірки

    /** Zip тек {@link #DIRS}; повертає його sha1 або null, коли переносити нічого. */
    static String pack(File game, File zip) throws IOException {
        Map<String, File> files = new LinkedHashMap<String, File>();
        long[] size = {0};
        for (String d : DIRS) collect(new File(game, d), d, files, size, 0);
        if (files.isEmpty()) return null;
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-1");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buf = new byte[64 * 1024];
        try (ZipOutputStream out = new ZipOutputStream(new DigestOutputStream(new FileOutputStream(zip), md), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, File> e : files.entrySet()) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(e.getValue()))) {
                    out.putNextEntry(new ZipEntry(e.getKey()));
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.closeEntry();
                } catch (java.io.FileNotFoundException gone) {
                    log.info("Server from build, skipped: " + gone.getMessage()); // зник або зайнятий
                }
            }
        }
        return hex(md);
    }

    private static String sha1(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return hex(md);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static String hex(MessageDigest md) {
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void collect(File f, String path, Map<String, File> to, long[] size, int depth) {
        if (depth > 12 || java.nio.file.Files.isSymbolicLink(f.toPath())) return;
        if (f.isDirectory()) {
            File[] all = f.listFiles();
            if (all == null) return;
            Arrays.sort(all);
            for (File k : all) collect(k, path + "/" + k.getName(), to, size, depth + 1);
        } else if (f.isFile() && depth > 0 && wanted(path) && to.size() < MAX_FILES && size[0] + f.length() <= MAX_EXTRA) {
            size[0] += f.length();
            to.put(path, f);
        }
    }

    /** Без старих копій налаштувань, логів і службових файлів. */
    static boolean wanted(String path) {
        String n = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return !n.startsWith(".") && !n.endsWith(".bak") && !n.endsWith(".log") && !n.endsWith(".tmp") && !n.equals("thumbs.db");
    }

    // ------------------------------------------------------------------ запити

    private static JsonNode call(String method, String path, JsonNode body) throws Refused {
        return request(method, path, body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8), "application/json");
    }

    private static JsonNode request(String method, String path, byte[] body, String type) throws Refused {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) throw new Refused(401, "Потрібно увійти в Акаунт ГК", null);
        TrustedTls.install();
        int code;
        byte[] resp;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(SITE + path).openConnection();
            c.setInstanceFollowRedirects(false); // токен лише нашому сервісу
            c.setConnectTimeout(15_000);
            c.setReadTimeout(90_000);
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            c.setRequestProperty("Authorization", "Bearer " + l.token);
            c.setRequestProperty("X-GC-From", "launcher");
            if (body != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                c.setRequestProperty("Content-Type", type);
                try (OutputStream o = c.getOutputStream()) {
                    o.write(body);
                }
            }
            code = c.getResponseCode();
            try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
                resp = in == null ? new byte[0] : all(in);
            }
        } catch (IOException e) {
            throw new Refused(0, "network", e);
        }
        JsonNode n = null;
        try {
            n = MAPPER.readTree(resp);
        } catch (IOException e) {
            // сторінка Cloudflare чи порожня відповідь
        }
        if (code != 200 || n == null) throw new Refused(code == 200 ? 502 : code, n == null ? "" : n.path("error").asText(""), null);
        return n;
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
            if (out.size() > 4 << 20) throw new IOException("response too large");
        }
        return out.toByteArray();
    }

    private static void pause(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException();
        }
    }
}
