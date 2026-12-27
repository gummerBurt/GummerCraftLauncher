/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 14.12.2026 (гаммер: «додавай можливість ставити моди ... поряд з кнопкою налаштування збірки додай кнопку "моди"»):
 * моди, шейдери і ресурспаки для «Vanilla (Rust)» з реєстру Horizon ({@code horizon-rust/horizon-mods}) одним кліком, з
 * оновленням перед кожним запуском.
 *
 * <p><b>Звідки і як перевіряється</b> (так само, як у їхньому лаунчері, {@code docs/security.md} «Signed lists»,
 * {@code crates/horizon-release-sign/src/dist.rs}): вбудований кореневий ключ {@link #ROOT_KEYS} підписує
 * {@code dist/roles-<n>.json} (епохи йдуть по одній, кожну підписує і попередній корінь, і свій), там ключі ролі
 * {@code registry}; ними підписано {@code dist/registry.json}, а в ньому SHA-256 і розмір каталогу {@code index.json}.
 * Кожен підпис Ed25519 над {@code "horizon dist v2 <вид>\n" + payload}. Новий список приймається, лише якщо його
 * {@code (epoch, seq)} не менший за вже прийнятий (той самий: байт у байт), тож старіший список підсунути не вийде.
 * Файл мода: розмір і SHA-256 з каталогу, підпис автора minisign, коли в проєкту є ключ ({@link Minisign}), id і версія
 * з {@code horizon-mod.toml} усередині, не відкликаний ({@code revoked}). Адреса лише релізи GitHub.</p>
 *
 * <p><b>Що ставиться:</b> моди ({@code mod}: вміст і WebAssembly з єдиною можливістю {@code registries}, як дозволяє
 * їхній лаунчер) у {@code horizon-mods/<id>.hmod} з рядком {@code mod.<id>:true} у {@code horizon-mods.txt}; шейдери
 * ({@code shader}, {@code shaderpack}) у {@code shaderpacks/}; ресурспаки в {@code resourcepacks/}. Нативні моди
 * ({@code native-mod}, на 14.12 більшість: 266 з 374) не показуються: їх лаунчер Horizon компілює в саму гру з
 * вихідним кодом і Rust, цього наш лаунчер не робить. Датапаки (по світу) поки ні.</p>
 *
 * <p>Що встановлено звідси, записано в {@code gummer-horizon-mods.json} у теці гри. Кеш каталогу:
 * {@code <база>/horizon/registry/}, з мережі не частіше ніж раз на 10 хв, без мережі з кешу.</p>
 */
public final class HorizonMods {

    private static final Logger log = Logger.getLogger(HorizonMods.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Корінь Horizon dist v2 ({@code crates/horizon-release-sign/root-keys.txt}, зроблено 07.12.2026). */
    static final String[] ROOT_KEYS = {"M552DlGPycMhcT7WEZ9xWhkUE+tAUO1KSNOx1sdQ9lU="};
    static final int ROOT_THRESHOLD = 1;
    /** Де лежать підписані списки ({@code horizon-addresses DIST_BASES}). */
    static final String DIST_BASE = "https://dl.playhorizon.dev/{tag}/{file}";
    static final long REFRESH_MS = 10L * 60 * 1000;
    static final long MAX_FILE = 64L << 20;
    static final String RECORD = "gummer-horizon-mods.json";
    static final String MODS_TXT = "horizon-mods.txt";

    private HorizonMods() {
    }

    // ------------------------------------------------------------------ дані каталогу

    /** Вид у нашому вікні: вкладка. */
    public enum Kind {
        MOD("horizon-mods"), SHADER("shaderpacks"), RESOURCEPACK("resourcepacks");

        public final String folder;

        Kind(String folder) {
            this.folder = folder;
        }

        static Kind of(String kind) {
            switch (kind) {
                case "mod":
                    return MOD;
                case "shader":
                case "shaderpack":
                    return SHADER;
                case "resourcepack":
                    return RESOURCEPACK;
                default:
                    return null;
            }
        }
    }

    public static final class Version {
        public String version, published, changelog, game;
        public String fileName, url, sha256, signature;
        public long size;
    }

    public static final class Project {
        public String id, rawKind, name, summary, description, license, source, icon, key, updated;
        public Kind kind;
        public List<String> authors = new ArrayList<String>();
        public long downloads, stars;
        public List<Version> versions = new ArrayList<Version>();

        /** Найновіша версія під цю версію гри або null. */
        public Version newest(String game) {
            for (Version v : versions) if (game == null || game.equals(v.game)) return v;
            return null;
        }

        public boolean signed() {
            return key != null && !key.isEmpty();
        }
    }

    public static final class Catalog {
        public final List<Project> projects = new ArrayList<Project>();
        /** Відкликане: id -> причина (усі версії) і sha256 -> причина (один файл). */
        public final Map<String, String> revokedIds = new LinkedHashMap<String, String>();
        public final Map<String, String> revokedFiles = new LinkedHashMap<String, String>();
        /** Нативних модів у каталозі (не показуються). */
        public int nativeMods;
        /** Їхні назви, id -> назва: щоб сказати, якого саме мода бракує ({@link NeedsMod}). */
        public final Map<String, String> nativeNames = new LinkedHashMap<String, String>();
        /** Коли підписано список. */
        public String issuedAt;
        /** Мережа не відповіла, каталог з кешу. */
        public boolean offline;

        public Project find(String id) {
            for (Project p : projects) if (p.id.equals(id)) return p;
            return null;
        }

        /** Назва мода за id, і нативного теж; невідомий: сам id. */
        public String title(String id) {
            Project p = find(id);
            String name = p != null ? p.name : nativeNames.get(id);
            return name != null ? name : id;
        }

        public String revoked(String id, String sha256) {
            String r = revokedIds.get(id);
            if (r == null && sha256 != null) r = revokedFiles.get(sha256.toLowerCase(Locale.ROOT));
            return r;
        }
    }

    // ------------------------------------------------------------------ підписані списки

    /** Ролі однієї епохи: корінь і ключі реєстру. */
    static final class Roles {
        final long epoch;
        final List<byte[]> root;
        final int threshold;
        final List<byte[]> registry;
        final long registryFloor;

        Roles(long epoch, List<byte[]> root, int threshold, List<byte[]> registry, long registryFloor) {
            this.epoch = epoch;
            this.root = root;
            this.threshold = threshold;
            this.registry = registry;
            this.registryFloor = registryFloor;
        }
    }

    static Roles builtInRoots() {
        List<byte[]> keys = new ArrayList<byte[]>();
        for (String k : ROOT_KEYS) keys.add(Base64.getDecoder().decode(k));
        return new Roles(0, keys, ROOT_THRESHOLD, Collections.<byte[]>emptyList(), 0);
    }

    /** Скільки ключів з {@code keys} підписали конверт (підпис над {@code "horizon dist v2 <kind>\n" + payload}). */
    static int signers(JsonNode envelope, byte[] payload, String kind, List<byte[]> keys) {
        byte[] head = ("horizon dist v2 " + kind + "\n").getBytes(StandardCharsets.UTF_8);
        byte[] message = new byte[head.length + payload.length];
        System.arraycopy(head, 0, message, 0, head.length);
        System.arraycopy(payload, 0, message, head.length, payload.length);
        List<byte[]> sigs = new ArrayList<byte[]>();
        for (JsonNode s : envelope.path("signatures")) {
            try {
                sigs.add(Base64.getDecoder().decode(s.asText("")));
            } catch (IllegalArgumentException ignored) {
                // не base64: не рахується
            }
            if (sigs.size() > 16) break;
        }
        int n = 0;
        for (byte[] key : keys) {
            for (byte[] s : sigs) {
                if (Minisign.ed25519(key, message, s)) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    static byte[] payloadOf(JsonNode envelope) throws IOException {
        try {
            return Base64.getDecoder().decode(envelope.path("payload").asText(""));
        } catch (IllegalArgumentException e) {
            throw new IOException("the list's payload is not base64");
        }
    }

    private static List<byte[]> keys(JsonNode arr) throws IOException {
        List<byte[]> out = new ArrayList<byte[]>();
        if (!arr.isArray() || arr.size() > 8) throw new IOException("a role lists no keys or more than 8");
        for (JsonNode k : arr) {
            byte[] b;
            try {
                b = Base64.getDecoder().decode(k.asText(""));
            } catch (IllegalArgumentException e) {
                throw new IOException("a key is not base64");
            }
            if (b.length != 32) throw new IOException("a key is not an Ed25519 key");
            out.add(b);
        }
        return out;
    }

    /** {@code roles-<prev.epoch+1>.json}: його мають підписати і попередній корінь, і свій. */
    static Roles nextRoles(Roles prev, byte[] bytes) throws IOException {
        JsonNode env = MAPPER.readTree(bytes);
        byte[] payload = payloadOf(env);
        if (signers(env, payload, "roles", prev.root) < prev.threshold) {
            throw new IOException("roles epoch " + (prev.epoch + 1) + " lacks the previous root's signatures");
        }
        JsonNode p = MAPPER.readTree(payload);
        if (p.path("format").asLong() != 2 || !"roles".equals(p.path("role").asText())) throw new IOException("not format 2 roles");
        long epoch = p.path("epoch").asLong(-1);
        if (epoch != prev.epoch + 1) throw new IOException("roles epoch " + epoch + ", wanted " + (prev.epoch + 1));
        List<byte[]> root = keys(p.path("root").path("keys"));
        int threshold = p.path("root").path("threshold").asInt(0);
        if (threshold < 1 || threshold > root.size()) throw new IOException("roles root threshold " + threshold);
        if (signers(env, payload, "roles", root) < threshold) throw new IOException("roles epoch " + epoch + " lacks its own root's signatures");
        return new Roles(epoch, root, threshold, keys(p.path("registry")), p.path("floors").path("registry").asLong(0));
    }

    /** Підписаний {@code registry.json} під цими ролями: {epoch, seq, sha256, size, issued_at, bases...}. */
    static JsonNode checkRegistry(byte[] bytes, Roles roles) throws IOException {
        JsonNode env = MAPPER.readTree(bytes);
        byte[] payload = payloadOf(env);
        if (signers(env, payload, "registry", roles.registry) == 0) throw new IOException("no registry key of epoch " + roles.epoch + " signed it");
        JsonNode p = MAPPER.readTree(payload);
        if (p.path("format").asLong() != 2 || !"registry".equals(p.path("role").asText())) throw new IOException("not format 2 registry");
        if (p.path("epoch").asLong(-1) != roles.epoch) throw new IOException("registry list of epoch " + p.path("epoch").asLong() + ", current " + roles.epoch);
        if (p.path("seq").asLong(-1) < roles.registryFloor) throw new IOException("registry list below the floor");
        String sha = p.path("index").path("sha256").asText("");
        if (!sha.matches("[0-9a-f]{64}") || p.path("index").path("size").asLong(0) <= 0) throw new IOException("registry list pins no index");
        if (!p.path("bases").isArray() || p.path("bases").size() == 0) throw new IOException("registry list names no base");
        return p;
    }

    static String fill(String base, String tag, String file) {
        return base.replace("{tag}", component(tag)).replace("{file}", component(file));
    }

    private static String component(String text) {
        StringBuilder sb = new StringBuilder();
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "-_.@+".indexOf(c) >= 0) sb.append(c);
            else sb.append(String.format("%%%02X", b & 0xFF));
        }
        return sb.toString();
    }

    /** Байти з адреси або null на 404; до {@code max} байт. */
    static byte[] fetch(String url, long max) throws IOException {
        try {
            HttpRequest r = HttpRequest.get(new URL(url)).execute();
            int code = r.getResponseCode();
            if (code == 404) return null;
            r.expectResponseCode(200);
            if (r.getContentLength() > max) throw new IOException(url + " is larger than " + max);
            byte[] b = r.returnContent().asBytes();
            if (b.length > max) throw new IOException(url + " is larger than " + max);
            return b;
        } catch (FileNotFoundException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    static File registryDir(File baseDir) {
        return new File(new File(baseDir, "horizon"), "registry");
    }

    /** Останній каталог за цей запуск лаунчера (щоб вікно відкривалось одразу). */
    private static volatile Catalog last;
    private static volatile long lastAt;

    /** Каталог з пам'яті, якщо свіжий, інакше {@link #catalog(File, boolean)}. */
    public static Catalog cached(File baseDir) throws IOException {
        Catalog c = last;
        if (c != null && !c.offline && System.currentTimeMillis() - lastAt < REFRESH_MS) return c;
        return catalog(baseDir, true);
    }

    /**
     * Перевірений каталог. {@code network}: спробувати мережу (не частіше ніж раз на 10 хв); без неї або коли мережа не
     * відповіла, з кешу (теж перевіреного). Немає ні того, ні того: IOException.
     */
    public static synchronized Catalog catalog(File baseDir, boolean network) throws IOException {
        File dir = registryDir(baseDir);
        dir.mkdirs();
        File checked = new File(dir, "checked.txt");
        boolean fresh = checked.isFile() && System.currentTimeMillis() - checked.lastModified() < REFRESH_MS;
        boolean online = network && !fresh;
        IOException netError = null;

        // 1. ролі: від вбудованого кореня, з кешу, далі з мережі наступна епоха
        Roles roles = builtInRoots();
        for (int i = 0; i < 64; i++) {
            long want = roles.epoch + 1;
            File f = new File(dir, "roles-" + want + ".json");
            byte[] bytes = f.isFile() ? Files.readAllBytes(f.toPath()) : null;
            boolean fromNet = false;
            if (bytes == null && online) {
                try {
                    bytes = fetch(fill(DIST_BASE, "dist", "roles-" + want + ".json"), 64 << 10);
                    fromNet = true;
                } catch (IOException e) {
                    netError = e;
                }
            }
            if (bytes == null) break;
            try {
                roles = nextRoles(roles, bytes);
                if (fromNet) Files.write(f.toPath(), bytes);
            } catch (IOException e) {
                if (fromNet) throw new IOException("Horizon's roles list does not verify: " + e.getMessage());
                log.warning("Horizon registry: cached " + f.getName() + " does not verify (" + e.getMessage() + "), removed");
                if (!f.delete()) log.info("Horizon registry: could not remove " + f);
                i--;
            }
        }
        if (roles.registry.isEmpty()) {
            throw new IOException(netError != null ? "Horizon's registry can't be reached: " + netError.getMessage() : "no verified Horizon roles yet");
        }

        // 2. підписаний список реєстру: новий з мережі, якщо не старіший за прийнятий
        File recordFile = new File(dir, "registry.json");
        JsonNode record = null;
        byte[] recordBytes = null;
        if (recordFile.isFile()) {
            recordBytes = Files.readAllBytes(recordFile.toPath());
            try {
                record = checkRegistry(recordBytes, roles);
            } catch (IOException e) {
                log.info("Horizon registry: kept list no longer verifies (" + e.getMessage() + ")");
                recordBytes = null;
            }
        }
        boolean offline = !network;
        if (online) {
            try {
                byte[] bytes = fetch(fill(DIST_BASE, "dist", "registry.json"), 4 << 20);
                if (bytes == null) throw new IOException("registry.json is not served");
                JsonNode list = checkRegistry(bytes, roles);
                if (record != null) {
                    int cmp = compare(list, record);
                    if (cmp < 0) throw new IOException("the served registry list is older than the one already verified");
                    if (cmp == 0 && !java.util.Arrays.equals(bytes, recordBytes)) throw new IOException("the served registry list differs from the one already verified");
                }
                if (record == null || compare(list, record) > 0) {
                    Files.write(recordFile.toPath(), bytes);
                    record = list;
                }
                touch(checked);
            } catch (IOException e) {
                netError = e;
                offline = true;
                log.info("Horizon registry: list not refreshed (" + e.getMessage() + ")");
            }
        }
        if (record == null) {
            throw new IOException(netError != null ? "Horizon's registry can't be reached: " + netError.getMessage() : "no verified Horizon registry list yet");
        }

        // 3. каталог, закріплений списком
        String sha = record.path("index").path("sha256").asText();
        long size = record.path("index").path("size").asLong();
        File index = new File(dir, "index-" + sha + ".json");
        byte[] bytes = null;
        if (index.isFile() && index.length() == size) {
            bytes = Files.readAllBytes(index.toPath());
            if (!sha.equals(sha256(bytes))) bytes = null;
        }
        if (bytes == null) {
            if (!network) throw new IOException("the Horizon registry index is not downloaded yet");
            IOException why = null;
            for (JsonNode base : record.path("bases")) {
                String b = base.asText("");
                if (!b.startsWith("https://") || !b.contains("{file}")) continue;
                try {
                    byte[] got = fetch(fill(b, "objects", sha), size);
                    if (got != null && got.length == size && sha.equals(sha256(got))) {
                        bytes = got;
                        break;
                    }
                    why = new IOException(b + " serves another file");
                } catch (IOException e) {
                    why = e;
                }
            }
            if (bytes == null) throw new IOException("the Horizon registry index can't be fetched" + (why != null ? ": " + why.getMessage() : ""));
            Files.write(index.toPath(), bytes);
            File[] old = dir.listFiles((d, n) -> n.startsWith("index-") && n.endsWith(".json") && !n.equals(index.getName()));
            if (old != null) for (File f : old) if (!f.delete()) log.info("Horizon registry: could not remove " + f);
        }
        Catalog c = parse(com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(bytes)));
        c.issuedAt = record.path("issued_at").asText(null);
        c.offline = offline;
        last = c;
        lastAt = System.currentTimeMillis();
        return c;
    }

    private static int compare(JsonNode a, JsonNode b) {
        int e = Long.compare(a.path("epoch").asLong(), b.path("epoch").asLong());
        return e != 0 ? e : Long.compare(a.path("seq").asLong(), b.path("seq").asLong());
    }

    // ------------------------------------------------------------------ розбір каталогу

    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[a-z0-9_]{1,64}");
    private static final java.util.regex.Pattern FILE_NAME = java.util.regex.Pattern.compile("[A-Za-z0-9._+-]{1,128}");
    /** Як у їхньому лаунчері: лише релізи GitHub (реєстру або репозиторію проєкту). */
    private static final java.util.regex.Pattern FILE_URL = java.util.regex.Pattern.compile(
            "https://github\\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases/download/[^/?#]+/[^/?#]+");

    static Catalog parse(JsonNode index) throws IOException {
        if (index.path("schema").asInt(0) != 1) {
            throw new IOException("Horizon's registry index is schema " + index.path("schema").asInt(0) + ", this launcher reads 1");
        }
        Catalog c = new Catalog();
        for (JsonNode r : index.path("revoked")) {
            String id = r.path("id").asText("");
            String reason = r.path("reason").asText("");
            if (r.hasNonNull("sha256")) c.revokedFiles.put(r.path("sha256").asText("").toLowerCase(Locale.ROOT), reason);
            else if (!id.isEmpty()) c.revokedIds.put(id, reason);
        }
        java.util.Set<String> seen = new java.util.HashSet<String>(), twice = new java.util.HashSet<String>();
        for (JsonNode p : index.path("projects")) {
            String id = p.path("id").asText("");
            if (!seen.add(id)) twice.add(id);
        }
        for (JsonNode p : index.path("projects")) {
            String raw = p.path("kind").asText("");
            if ("native-mod".equals(raw)) {
                c.nativeMods++;
                c.nativeNames.put(p.path("id").asText(""), p.path("name").asText(p.path("id").asText("")));
                continue;
            }
            Kind kind = Kind.of(raw);
            String id = p.path("id").asText("");
            if (kind == null || !ID.matcher(id).matches() || twice.contains(id)) continue;
            Project pr = new Project();
            pr.id = id;
            pr.rawKind = raw;
            pr.kind = kind;
            pr.name = p.path("name").asText(id);
            pr.summary = p.path("summary").asText("");
            pr.description = p.path("description").asText("");
            pr.license = p.path("license").asText("");
            pr.source = p.path("source").asText("");
            pr.icon = p.path("icon").asText("");
            pr.key = p.hasNonNull("key") ? p.path("key").asText() : null;
            pr.updated = p.path("updated").asText("");
            pr.downloads = p.path("downloads").asLong(0);
            pr.stars = p.path("stars").asLong(0);
            for (JsonNode a : p.path("authors")) pr.authors.add(a.asText());
            for (JsonNode v : p.path("versions")) {
                Version ver = version(kind, v);
                if (ver != null) pr.versions.add(ver);
            }
            if (!pr.versions.isEmpty()) c.projects.add(pr);
        }
        return c;
    }

    private static Version version(Kind kind, JsonNode v) {
        if (kind == Kind.MOD) {
            // лише моди без можливостей понад registries: так їх ставить і їхній лаунчер (решта лише в модпаках)
            for (JsonNode cap : v.path("capabilities")) if (!"registries".equals(cap.asText())) return null;
        }
        JsonNode f = v.path("file");
        Version out = new Version();
        out.version = v.path("version").asText("");
        out.published = v.path("published").asText("");
        out.changelog = v.path("changelog").asText("");
        out.game = v.path("game").asText("");
        out.fileName = f.path("name").asText("");
        out.url = f.path("url").asText("");
        out.size = f.path("size").asLong(0);
        out.sha256 = f.path("sha256").asText("").toLowerCase(Locale.ROOT);
        out.signature = f.hasNonNull("signature") ? f.path("signature").asText() : null;
        String ext = out.fileName.toLowerCase(Locale.ROOT);
        boolean extOk = kind == Kind.MOD ? ext.endsWith(".hmod") : kind == Kind.SHADER ? ext.endsWith(".hshader") || ext.endsWith(".zip") : ext.endsWith(".zip");
        if (!extOk || !FILE_NAME.matcher(out.fileName).matches() || out.fileName.startsWith(".")) return null;
        if (!FILE_URL.matcher(out.url).matches() || !out.sha256.matches("[0-9a-f]{64}")) return null;
        if (out.size <= 0 || out.size > MAX_FILE || out.version.isEmpty()) return null;
        return out;
    }

    // ------------------------------------------------------------------ встановлене

    /** Встановлене звідси в цій теці гри: id -> {kind, version, sha256, file}. */
    public static synchronized Map<String, JsonNode> installed(File game) {
        Map<String, JsonNode> out = new LinkedHashMap<String, JsonNode>();
        File f = new File(game, RECORD);
        if (!f.isFile()) return out;
        try {
            JsonNode n = MAPPER.readTree(f);
            java.util.Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                File file = new File(new File(game, folderOf(e.getValue())), e.getValue().path("file").asText(""));
                if (file.isFile()) out.put(e.getKey(), e.getValue());
            }
        } catch (IOException e) {
            log.log(Level.INFO, "Horizon mods: " + f + " is unreadable", e);
        }
        return out;
    }

    /**
     * 14.12.2026 (проба: chunkmap з каталогу Horizon гра відхилила, «imports `ClientHost::clipboard_text`, which wasm mods
     * may no longer use»): які встановлені моди гра не завантажила за останнім запуском, id -> причина з
     * {@code logs/latest.log}. Лише ті, чий файл старший за журнал: мод, оновлений після запуску, ще не перевірено.
     */
    public static Map<String, String> refused(File game, Map<String, JsonNode> installed) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        File logFile = new File(game, "logs/latest.log");
        if (!logFile.isFile() || logFile.length() > 64L * 1024 * 1024) return out;
        try (java.io.BufferedReader r = Files.newBufferedReader(logFile.toPath(), StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                java.util.regex.Matcher m = REFUSED.matcher(line);
                if (!m.find()) continue;
                JsonNode rec = installed.get(m.group(1));
                if (rec == null) continue;
                File file = new File(new File(game, folderOf(rec)), rec.path("file").asText(""));
                if (file.lastModified() > logFile.lastModified()) continue;
                String why = m.group(2).trim();
                out.put(m.group(1), why.length() > 300 ? why.substring(0, 300) + "…" : why);
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Horizon mods: " + logFile + " is unreadable", e);
        }
        return out;
    }

    /** «[11:40:21] [Render thread/WARN]: wasm mod chunkmap refused: imports ...» */
    private static final java.util.regex.Pattern REFUSED = java.util.regex.Pattern.compile("mod ([a-z0-9_.-]+) refused: (.*)$");

    private static String folderOf(JsonNode rec) {
        Kind k = Kind.of(rec.path("kind").asText(""));
        return k == null ? "horizon-mods" : k.folder;
    }

    private static synchronized void writeRecord(File game, String id, JsonNode value) throws IOException {
        File f = new File(game, RECORD);
        ObjectNode root = f.isFile() ? (ObjectNode) MAPPER.readTree(f) : MAPPER.createObjectNode();
        if (value == null) root.remove(id);
        else root.set(id, value);
        File tmp = new File(game, RECORD + ".tmp");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, root);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Що зробити з проєктом у цій теці: встановити, оновити до, встановлено. */
    public enum State { INSTALL, UPDATE, INSTALLED, REVOKED }

    public static State stateOf(Catalog c, Project p, Map<String, JsonNode> installed, String game) {
        Version v = p.newest(game);
        JsonNode rec = installed.get(p.id);
        if (rec == null) return v == null || c.revoked(p.id, v.sha256) != null ? State.REVOKED : State.INSTALL;
        if (c.revoked(p.id, rec.path("sha256").asText()) != null) return State.REVOKED;
        if (locked(rec)) return State.INSTALLED;
        if (v != null && !v.sha256.equals(rec.path("sha256").asText()) && c.revoked(p.id, v.sha256) == null) return State.UPDATE;
        return State.INSTALLED;
    }

    /** 24.12.2026: «Не оновлювати цей мод»: ні «Оновити все», ні оновлення перед запуском його не чіпають. */
    public static boolean locked(JsonNode rec) {
        return rec != null && rec.path("locked").asBoolean(false);
    }

    public static synchronized void lock(File game, String id, boolean on) throws IOException {
        JsonNode rec = installed(game).get(id);
        if (!(rec instanceof ObjectNode)) return;
        if (on) ((ObjectNode) rec).put("locked", true);
        else ((ObjectNode) rec).remove("locked");
        writeRecord(game, id, rec);
        log.info("Horizon mods: " + id + (on ? " locked" : " unlocked") + " for updates");
    }

    /**
     * Встановити (чи оновити) найновішу версію проєкту під цю гру. Повертає встановлену версію. Файл перевіряється до
     * того, як потрапить у теку гри; старий файл того самого проєкту замінюється.
     */
    public static synchronized Version install(File baseDir, File game, Catalog c, Project p, String mc) throws IOException {
        return install(baseDir, game, c, p, mc, new java.util.HashSet<String>());
    }

    private static Version install(File baseDir, File game, Catalog c, Project p, String mc, java.util.Set<String> chain) throws IOException {
        chain.add(p.id);
        Version v = p.newest(mc);
        if (v == null) throw new IOException(p.name + " has no version for Minecraft " + mc);
        String revoked = c.revoked(p.id, v.sha256);
        if (revoked != null) throw new IOException(p.name + " was taken down: " + revoked);
        File downloads = new File(registryDir(baseDir), "downloads");
        downloads.mkdirs();
        File part = new File(downloads, p.id + "-" + v.sha256.substring(0, 12) + ".part");
        byte[] data = fetch(v.url, v.size);
        if (data == null) throw new IOException(v.url + " is gone");
        if (data.length != v.size) throw new IOException(p.name + ": the file is " + data.length + " bytes, the registry says " + v.size);
        if (!v.sha256.equals(sha256(data))) throw new IOException(p.name + ": the file is not the one the registry lists");
        if (p.signed()) {
            if (v.signature == null) throw new IOException(p.name + ": the version is not signed by its author");
            String why = Minisign.verify(p.key, v.signature, data);
            if (why != null) throw new IOException(p.name + ": the author's signature does not verify (" + why + ")");
        }
        Files.write(part.toPath(), data);
        try {
            if (p.kind == Kind.MOD) {
                checkManifest(part, p.id, v.version);
                fetchMissing(baseDir, game, c, p.id, p.name, part, mc, chain);
            }
            File dir = new File(game, p.kind.folder);
            dir.mkdirs();
            String name = p.kind == Kind.MOD ? p.id + ".hmod" : v.fileName;
            File target = new File(dir, name);
            JsonNode old = installed(game).get(p.id);
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (old != null && !old.path("file").asText("").equals(name)) {
                File prev = new File(dir, old.path("file").asText(""));
                if (prev.isFile() && !prev.delete()) log.info("Horizon mods: could not remove the old " + prev);
            }
            if (p.kind == Kind.MOD) setEnabled(game, p.id, true);
            ObjectNode rec = MAPPER.createObjectNode();
            rec.put("kind", p.rawKind);
            rec.put("name", p.name);
            rec.put("version", v.version);
            rec.put("sha256", v.sha256);
            rec.put("file", name);
            rec.put("signed", p.signed());
            if (locked(old)) rec.put("locked", true);
            writeRecord(game, p.id, rec);
            log.info("Horizon mods: " + p.id + " " + v.version + " installed into " + target + (p.signed() ? " (author's signature OK)" : " (unsigned)"));
            return v;
        } finally {
            if (part.isFile() && !part.delete()) log.info("Horizon mods: could not remove " + part);
        }
    }

    /** Видалити встановлене звідси: файл у кошик (або в {@code .gummer/deleted-mods}), рядок мода вимикається. */
    public static synchronized boolean remove(File game, String id) throws IOException {
        JsonNode rec = installed(game).get(id);
        if (rec == null) return false;
        File file = new File(new File(game, folderOf(rec)), rec.path("file").asText(""));
        boolean trash = false;
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                Object ok = java.awt.Desktop.class.getMethod("moveToTrash", File.class).invoke(java.awt.Desktop.getDesktop(), file);
                trash = Boolean.TRUE.equals(ok);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Java 8 або система без кошика
        }
        if (!trash && file.isFile()) {
            File dir = new File(new File(game, ".gummer"), "deleted-mods");
            dir.mkdirs();
            Files.move(file.toPath(), new File(dir, System.currentTimeMillis() + "-" + file.getName()).toPath());
        }
        if (Kind.of(rec.path("kind").asText("")) == Kind.MOD) setEnabled(game, id, false);
        writeRecord(game, id, null);
        return trash;
    }

    /** Чи не вимкнено мод у {@code horizon-mods.txt} (рядка немає: увімкнено). */
    static boolean enabled(File game, String id) {
        File f = new File(game, MODS_TXT);
        try {
            return !f.isFile() || !Files.readAllLines(f.toPath(), StandardCharsets.UTF_8).contains("mod." + id + ":false");
        } catch (IOException e) {
            return true;
        }
    }

    /**
     * 16.12.2026 (тікет #453): встановлені моди, з якими гра точно не запуститься, бо потрібного їм мода немає і в
     * каталозі його не встановити: id -> назва потрібного. Без мережі (каталог з кешу).
     */
    public static Map<String, String> blocked(File baseDir, File game, String mc) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        Catalog c = null;
        for (Map.Entry<String, JsonNode> e : installed(game).entrySet()) {
            if (Kind.of(e.getValue().path("kind").asText("")) != Kind.MOD || !enabled(game, e.getKey())) continue;
            try {
                for (String dep : required(manifest(new File(new File(game, Kind.MOD.folder), e.getValue().path("file").asText(""))))) {
                    if (present(game, dep)) continue;
                    if (c == null) c = catalog(baseDir, false);
                    Project need = c.find(dep);
                    if (need == null || need.kind != Kind.MOD || need.newest(mc) == null) out.put(e.getKey(), c.title(dep));
                }
            } catch (IOException ex) {
                log.log(Level.INFO, "Horizon mods: dependencies of " + e.getKey() + " not checked", ex);
            }
        }
        return out;
    }

    /** Рядок {@code mod.<id>:true|false} у {@code horizon-mods.txt} (решта рядків як були). */
    static void setEnabled(File game, String id, boolean on) throws IOException {
        File f = new File(game, MODS_TXT);
        List<String> lines = f.isFile() ? new ArrayList<String>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) : new ArrayList<String>();
        String key = "mod." + id + ":";
        boolean found = false;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().startsWith(key)) {
                lines.set(i, key + on);
                found = true;
            }
        }
        if (!found) lines.add(key + on);
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        Files.write(f.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** {@code horizon-mod.toml} у {@code .hmod} (zip) має той самий id і версію, що в каталозі. */
    static void checkManifest(File hmod, String id, String version) throws IOException {
        String toml;
        try {
            toml = manifest(hmod);
        } catch (java.util.zip.ZipException e) {
            throw new IOException(id + ": the file is not a mod package");
        }
        if (toml.isEmpty()) throw new IOException(id + ": the file has no horizon-mod.toml");
        String fid = topLevel(toml, "id"), fver = topLevel(toml, "version");
        if (!id.equals(fid)) throw new IOException(id + ": the file says it is " + fid);
        if (fver != null && !version.equals(fver)) throw new IOException(id + ": the file says it is version " + fver + ", the registry " + version);
    }

    /** Текст {@code horizon-mod.toml} з пакета; порожній рядок, якщо його немає. */
    static String manifest(File hmod) throws IOException {
        try (ZipFile z = new ZipFile(hmod)) {
            ZipEntry e = z.getEntry("horizon-mod.toml");
            if (e == null) return "";
            try (InputStream in = z.getInputStream(e)) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && out.size() < (1 << 20)) out.write(buf, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }

    /**
     * 16.12.2026 (тікет #453): моду потрібен інший мод, якого наш лаунчер встановити не може: у каталозі він нативний
     * (збирається з вихідного коду) або його там немає.
     */
    public static final class NeedsMod extends IOException {
        public final String need;

        NeedsMod(String name, String need) {
            super(name + " needs " + need + ", which this launcher cannot install");
            this.need = need;
        }
    }

    /**
     * 16.12.2026 (тікет #453, Ocean's Delight без Farmer's Delight): Horizon не запускається зовсім, якщо моду бракує
     * обов'язкової залежності («mod load refused: oceansdelight requires missing mod farmersdelight»), а в каталозі
     * залежностей немає, вони лише в {@code horizon-mod.toml}. Потрібне з каталогу встановлюється разом, а якщо це
     * неможливо, {@link NeedsMod}. Версію залежності не звіряємо: у каталозі береться найновіша.
     */
    private static void fetchMissing(File baseDir, File game, Catalog c, String id, String name, File hmod, String mc,
                                     java.util.Set<String> chain) throws IOException {
        for (String dep : required(manifest(hmod))) {
            if (chain.contains(dep) || present(game, dep)) continue;
            Project need = c.find(dep);
            Version v = need == null || need.kind != Kind.MOD ? null : need.newest(mc);
            if (v == null || c.revoked(dep, v.sha256) != null) {
                throw new NeedsMod(name, c.title(dep));
            }
            log.info("Horizon mods: " + id + " needs " + dep + ", installing it too");
            install(baseDir, game, c, need, mc, chain);
        }
    }

    /** Чи є в {@code horizon-mods} мод з таким id (встановлений звідси чи покладений руками). */
    static boolean present(File game, String id) {
        File[] files = new File(game, Kind.MOD.folder).listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".hmod")) continue;
            try {
                if (id.equals(topLevel(manifest(f), "id"))) return true;
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Horizon mods: " + f + " is unreadable", e);
            }
        }
        return false;
    }

    private static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("\"[^\"]*\"|'[^']*'");
    private static final java.util.regex.Pattern OPTIONAL = java.util.regex.Pattern.compile("\\boptional\\s*=\\s*true\\b");
    private static final java.util.regex.Pattern SERVER_ONLY = java.util.regex.Pattern.compile("\\bside\\s*=\\s*[\"']server[\"']");

    /**
     * Id обов'язкових залежностей з {@code horizon-mod.toml}: {@code x = "^1"}, {@code x = { version = "^1", optional = true }}
     * у таблиці {@code [dependencies]} або окрема таблиця {@code [dependencies.x]}. Необов'язкові і лише для сервера ні.
     */
    static java.util.Set<String> required(String toml) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        boolean table = false;
        String own = null;
        for (String line : toml.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.startsWith("[")) {
                int end = t.indexOf(']');
                String head = end < 0 ? "" : t.substring(1, end).trim();
                table = "dependencies".equals(head);
                own = head.startsWith("dependencies.") ? unquote(head.substring("dependencies.".length())) : null;
                if (own != null && ID.matcher(own).matches()) out.add(own);
                continue;
            }
            boolean skip = OPTIONAL.matcher(QUOTED.matcher(t).replaceAll("''")).find() || SERVER_ONLY.matcher(t).find();
            if (own != null) {
                if (skip) out.remove(own);
            } else if (table && !skip && t.indexOf('=') > 0) {
                String id = unquote(t.substring(0, t.indexOf('=')));
                if (ID.matcher(id).matches()) out.add(id);
            }
        }
        return out;
    }

    private static String unquote(String s) {
        return s.trim().replaceAll("^[\"']|[\"']$", "");
    }

    /** Значення ключа до першої таблиці {@code [...]} у TOML ({@code key = "value"}). */
    static String topLevel(String toml, String key) {
        for (String line : toml.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith("[")) break;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^" + key + "\\s*=\\s*\"([^\"]*)\"").matcher(t);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    // ------------------------------------------------------------------ перед запуском

    /**
     * Перед кожним запуском «Vanilla (Rust)»: встановлене звідси оновлюється до найновішої версії, відкликане
     * вимикається (мод) або прибирається. Без мережі нічого не міняється. Помилки не заважають грі, лише в журнал.
     * Повертає короткий підсумок для журналу або null, якщо нічого не встановлено.
     */
    public static String beforeLaunch(File baseDir, File game, String mc) {
        Map<String, JsonNode> installed = installed(game);
        if (installed.isEmpty()) return null;
        Catalog c;
        try {
            c = catalog(baseDir, true);
        } catch (IOException e) {
            log.info("Horizon mods: no catalog before launch (" + e.getMessage() + "), mods stay as they are");
            return null;
        }
        int updated = 0, off = 0;
        for (Map.Entry<String, JsonNode> e : installed.entrySet()) {
            String id = e.getKey();
            Project p = c.find(id);
            String why = c.revoked(id, e.getValue().path("sha256").asText());
            try {
                if (why != null) {
                    log.warning("Horizon mods: " + id + " was taken down (" + why + "), removed");
                    remove(game, id);
                    off++;
                    continue;
                }
                if (p != null && stateOf(c, p, installed, mc) == State.UPDATE) {
                    Version v = install(baseDir, game, c, p, mc);
                    log.info("Horizon mods: " + id + " updated to " + v.version);
                    updated++;
                } else if (p != null && p.kind == Kind.MOD && enabled(game, id)) {
                    // 16.12.2026 (тікет #453): мод, встановлений раніше без потрібного йому: докачати, якщо можна
                    fetchMissing(baseDir, game, c, id, p.name, new File(new File(game, p.kind.folder), e.getValue().path("file").asText("")), mc,
                            new java.util.HashSet<String>(java.util.Collections.singleton(id)));
                }
            } catch (IOException ex) {
                log.log(Level.INFO, "Horizon mods: " + id + " not updated", ex);
            }
        }
        return installed.size() + " installed, " + updated + " updated, " + off + " taken down";
    }

    // ------------------------------------------------------------------ дрібне

    static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void touch(File f) throws IOException {
        if (!f.exists()) Files.write(f.toPath(), new byte[0]);
        if (!f.setLastModified(System.currentTimeMillis())) log.fine("Horizon registry: could not touch " + f);
    }
}
