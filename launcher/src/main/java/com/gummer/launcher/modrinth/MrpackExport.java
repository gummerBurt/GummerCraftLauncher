/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.util.Json;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 17.11.2026: експорт збірки у файл {@code .mrpack} (формат Modrinth), щоб друг поставив такий самий набір: у нашому
 * лаунчері («Імпортувати збірку»), у Prism чи Modrinth App. Моди, які Modrinth знає (за sha1, один запит на всі),
 * ідуть посиланнями на cdn.modrinth.com, тож файл маленький. Решта модів (CurseForge, свої) кладеться у файл
 * ({@code overrides/mods}). Також конфіги ({@code config}, {@code defaultconfigs}, {@code kubejs}) і за вибором
 * ресурспаки та шейдери. Світів, налаштувань гри ({@code options.txt}), серверів, логів і скріншотів немає.
 *
 * <p>17.11.2026 (власник: «нехай гравці зможуть експортувати її і в зіпці»): {@code selfContained} пише .zip того самого
 * формату, але всі моди лежать у самому файлі ({@code overrides/mods}), без посилань на Modrinth. Його відкриває наш
 * лаунчер («Відкрити файл збірки») і Prism.</p>
 *
 * <p>Копія модпаку GummerCraft ({@value #FROM_PACK} у теці збірки): самі файли модів у файл не кладуться (це файли
 * наших модпаків). З 16.12.2026 мод, якого немає на Modrinth, але є на CurseForge тим самим файлом, іде посиланням
 * CurseForge; чого немає ніде, іде в {@link #skipped}.</p>
 *
 * <p>25.11.2026 (власник: «чи можемо ми зробити якийсь такий експорт ... шоб він важив там кілька кілобайт/мегабайт і
 * містив лише інфу "що лаунчер має скачати"», «тоді роби»): моди, яких немає на Modrinth, шукаються на CurseForge за
 * fingerprint (через наш проксі) і йдуть у {@value #CF_FILE} поруч з {@code modrinth.index.json} (проект, файл, sha1),
 * а не у файл. Посилань на CDN CurseForge у {@code modrinth.index.json} немає: Modrinth прибрав forgecdn зі
 * специфікації .mrpack, Modrinth App і Prism такі посилання не беруть. Тому ці моди ставить лише наш лаунчер (через
 * API CurseForge, з вікном для заборонених автором файлів, як при імпорті zip CurseForge); інші лаунчери їх пропустять.</p>
 */
public final class MrpackExport implements Callable<File>, ProgressObservable {

    /** Позначка в теці копії модпаку GummerCraft (пише {@code InstanceCopies.Copier}). */
    public static final String FROM_PACK = "gummer-pack.txt";
    private static final Logger log = Logger.getLogger(MrpackExport.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static final String[] CONFIG_DIRS = {"config", "defaultconfigs", "kubejs"};

    private final Instance instance;
    private final File target;
    private final boolean packs;
    private final boolean selfContained;
    /** Що не потрапило у файл (моди модпака GummerCraft поза Modrinth). */
    public final List<String> skipped = new ArrayList<String>();
    /** 25.11.2026: список модів CurseForge у файлі .mrpack (читає {@link MrpackPacks}). */
    public static final String CF_FILE = "gummercraft-curseforge.json";
    /** 25.11.2026: для запиту до проксі CurseForge; null: моди поза Modrinth ідуть у файл, як раніше. */
    public volatile com.skcraft.launcher.Launcher launcher;
    /** Скільки модів пішло посиланнями на Modrinth і на CurseForge (для повідомлення після експорту). */
    public volatile int modrinthLinks, curseLinks;
    /**
     * 03.12.2026: моди, що поїхали у файлі (посиланням чи всередині), як «ім'я:розмір» для відбитка
     * ({@link com.gummer.launcher.account.BuildId#fingerprint(List)}): таку збірку отримає друг.
     */
    public volatile List<String> exportedMods = new ArrayList<String>();
    /**
     * 03.12.2026: писати номер збірки у файл. Для запрошення друга ні: номер їде в {@code pack_id}, а лаунчер друга
     * до 1.43.6 прибрав би незнайомий файл і написав би гравцеві «прибрано 1 файл».
     */
    public volatile boolean writeBuildId = true;
    /**
     * 20.12.2026: публікація в спільноті. Моди лише посиланнями: чого немає ні на Modrinth, ні на CurseForge, іде в
     * {@link #skipped}, а не всередину файлу, і без відповіді сайтів експорт не вдається (інакше пропали б усі моди).
     * Файли, яких сервер не приймає (архіви, програми, скрипти), з конфігів теж не кладуться.
     */
    public volatile boolean linksOnly;
    /** Назва збірки у файлі, якщо вона не та, що в самої збірки (назва публікації у спільноті). */
    public volatile String title;
    private volatile String status = "";
    private volatile double progress = -1;

    public MrpackExport(Instance instance, File target, boolean packs) {
        this(instance, target, packs, false);
    }

    /** selfContained: усі моди у файлі (.zip), без посилань на Modrinth. */
    public MrpackExport(Instance instance, File target, boolean packs, boolean selfContained) {
        this.instance = instance;
        this.target = target;
        this.packs = packs;
        this.selfContained = selfContained;
    }

    /**
     * Чи можна експортувати: встановлені Vanilla, Fabric, Quilt, Forge, NeoForge, їхні копії і Modrinth-збірки (не модпаки
     * з CDN). 20.11.2026 (власник: «збірка вже давно скачана, майнкрафт 26.3, а експорт недоступний»): Vanilla теж, у файлі
     * лише версія гри і за вибором ресурспаки; раніше її відсікало, а вікно писало «натисни Грати хоча б раз».
     */
    public static boolean canExport(Instance instance) {
        // 17.12.2026 (тест 1.46, сценарій 36): і копія, що ще чекає першого запуску (щойно «Дублювати»): моди і версія
        // завантажувача в неї вже є
        if (!InstanceCopies.ready(instance)) return false;
        if (!(instance.isBuiltIn() || instance.isCopy())) return false;
        return instance.isVanilla() || loader(instance) != null;
    }

    /** {завантажувач у форматі .mrpack, версія}, або null. */
    public static String[] loaderOf(Instance instance) {
        return loader(instance);
    }

    static String[] loader(Instance instance) {
        if (instance.isMrpack()) {
            JsonNode i = MrpackPacks.info(instance);
            if (i == null) return null;
            String l = i.path("loader").asText("vanilla"), v = i.path("loaderVersion").asText(null);
            if ("vanilla".equals(l)) return new String[0]; // 20.11.2026: .mrpack без завантажувача (і наш експорт Vanilla)
            if (v == null) return null;
            if ("forge".equals(l)) v = forgeShort(v);
            String key = "fabric".equals(l) ? "fabric-loader" : "quilt".equals(l) ? "quilt-loader" : l;
            return new String[]{key, v};
        }
        if (instance.isQuilt()) {
            String v = com.gummer.launcher.quilt.QuiltVersions.pinnedLoader(instance);
            return v != null ? new String[]{"quilt-loader", v} : null;
        }
        if (instance.isFabric()) {
            String v = com.gummer.launcher.fabric.FabricVersions.pinnedLoader(instance);
            return v != null ? new String[]{"fabric-loader", v} : null;
        }
        if (instance.isForgeLike()) {
            String v = com.gummer.launcher.forge.ForgeVersions.pinnedLoader(instance);
            if (v == null) return null;
            boolean forge = com.gummer.launcher.forge.ForgeVersions.kindOf(instance) == com.gummer.launcher.forge.ForgeVersions.Kind.FORGE;
            // у maven Forge версія повна (1.20.1-47.3.0), у .mrpack без версії гри
            if (forge) v = forgeShort(v);
            return new String[]{forge ? "forge" : "neoforge", v};
        }
        return null;
    }

    /**
     * Версія Forge для .mrpack: без версії гри спереду і (25.11.2026, тікет #115) без хвоста гілки старих версій:
     * {@code 1.7.10-10.13.4.1614-1.7.10} -> {@code 10.13.4.1614}, {@code 1.20.1-47.3.0} -> {@code 47.3.0}.
     */
    static String forgeShort(String v) {
        if (v.contains("-")) v = v.substring(v.indexOf('-') + 1);
        int dash = v.indexOf('-');
        return dash > 0 ? v.substring(0, dash) : v;
    }

    @Override
    public File call() throws Exception {
        String mc = InstanceCopies.minecraftVersionOf(instance);
        String[] loader = instance.isVanilla() ? new String[0] : loader(instance); // Vanilla: без завантажувача
        if (mc == null || loader == null) throw new IOException("Cannot export " + instance.getName() + ": unknown game or loader version");
        boolean fromPack = new File(instance.getDir(), FROM_PACK).isFile();
        File content = instance.getContentDir();

        // 1. увімкнені моди і їхні sha1
        status = instance.getTitle();
        List<File> mods = new ArrayList<File>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) if (m.enabled) mods.add(m.file);
        Map<String, File> byHash = new LinkedHashMap<String, File>();
        for (File f : mods) byHash.put(hash(f, "SHA-1"), f);

        // 2. що з них знає Modrinth (один запит)
        Map<File, JsonNode> known = new HashMap<File, JsonNode>();
        if (!byHash.isEmpty() && !selfContained) {
            try {
                Map<String, Object> body = new HashMap<String, Object>();
                body.put("hashes", new ArrayList<String>(byHash.keySet()));
                body.put("algorithm", "sha1");
                JsonNode versions = MAPPER.readTree(HttpRequest.post(new URL("https://api.modrinth.com/v2/version_files"))
                        .bodyJson(body).execute().expectResponseCode(200).returnContent().asString("UTF-8"));
                for (Map.Entry<String, File> e : byHash.entrySet()) {
                    for (JsonNode f : versions.path(e.getKey()).path("files")) {
                        if (e.getKey().equalsIgnoreCase(f.path("hashes").path("sha1").asText(""))
                                && f.path("url").asText("").startsWith("https://cdn.modrinth.com/")) {
                            known.put(e.getValue(), f);
                        }
                    }
                }
            } catch (IOException e) {
                if (linksOnly) throw e;
                // без інтернету: усі моди у файл (крім копій модпаків)
                log.info("Modrinth is unavailable for export, mods go into the file: " + e);
            }
        }

        // 3. modrinth.index.json
        ObjectNode index = MAPPER.createObjectNode();
        index.put("formatVersion", 1);
        index.put("game", "minecraft");
        index.put("versionId", "1");
        index.put("name", title == null || title.isEmpty() ? instance.getTitle() : title);
        index.put("summary", "GummerCraft Launcher");
        ArrayNode files = index.putArray("files");
        List<File[]> overrides = new ArrayList<File[]>(); // {файл, шлях у zip}
        // 2б. 25.11.2026: решту шукаємо на CurseForge (не для .zip «усе всередині» і не для копій наших модпаків)
        // 16.12.2026 (гаммер: «де щось шукається на модрінті, і якщо на модрінті не знайшлось, має шукатись на
        // курсфорджі»): і для копій наших модпаків. Раніше мод, якого немає на Modrinth, просто випадав з файлу, хоча
        // на CurseForge він є; тепер він іде посиланням CurseForge, а випадає лише те, чого немає ніде
        Map<File, com.gummer.launcher.curseforge.CurseForge.FileInfo> curse = selfContained
                ? new HashMap<File, com.gummer.launcher.curseforge.CurseForge.FileInfo>()
                : curseForgeOf(byHash, known);
        ArrayNode cfFiles = MAPPER.createArrayNode();
        List<String> sent = new ArrayList<String>();
        for (Map.Entry<String, File> e : byHash.entrySet()) {
            File f = e.getValue();
            JsonNode k = known.get(f);
            com.gummer.launcher.curseforge.CurseForge.FileInfo cf = curse.get(f);
            if (k == null && cf != null) {
                ObjectNode o = cfFiles.addObject();
                o.put("projectID", cf.modId);
                o.put("fileID", cf.id);
                o.put("path", "mods/" + cf.fileName);
                o.put("sha1", e.getKey());
                o.put("name", cf.title());
                sent.add(com.gummer.launcher.account.BuildId.normalName(cf.fileName) + ":" + f.length());
                continue;
            }
            if (k != null) {
                ObjectNode o = files.addObject();
                o.put("path", "mods/" + f.getName());
                ObjectNode h = o.putObject("hashes");
                h.put("sha1", e.getKey());
                h.put("sha512", k.path("hashes").path("sha512").asText(hash(f, "SHA-512")));
                o.putArray("downloads").add(k.path("url").asText());
                o.put("fileSize", f.length());
                sent.add(com.gummer.launcher.account.BuildId.normalName(f.getName()) + ":" + f.length());
            } else if (fromPack || linksOnly) {
                skipped.add(f.getName());
            } else {
                overrides.add(new File[]{f, new File("overrides/mods/" + f.getName())});
                sent.add(com.gummer.launcher.account.BuildId.normalName(f.getName()) + ":" + f.length());
            }
        }
        ObjectNode deps = index.putObject("dependencies");
        deps.put("minecraft", mc);
        if (loader.length == 2) deps.put(loader[0], loader[1]);

        // 4. конфіги і за вибором ресурспаки, шейдери
        List<String> dirs = new ArrayList<String>(java.util.Arrays.asList(CONFIG_DIRS));
        if (packs) {
            dirs.add("resourcepacks");
            dirs.add("shaderpacks");
        }
        for (String d : dirs) collect(new File(content, d), "overrides/" + d, overrides);
        if (linksOnly) overrides.removeIf(o -> badForHub(o[1].getPath()));

        // 5. запис у тимчасовий файл поруч, потім заміна (недописаний файл не лишиться)
        File part = new File(target.getPath() + ".part");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(part))) {
            zip.putNextEntry(new ZipEntry("modrinth.index.json"));
            zip.write(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(index));
            zip.closeEntry();
            // 03.12.2026: номер збірки їде у файлі: хто імпортує, має ту саму збірку (BuildId), і друг-автор її впізнає
            if (writeBuildId) {
                ObjectNode bid = MAPPER.createObjectNode();
                bid.put("formatVersion", 1);
                bid.put("id", com.gummer.launcher.account.BuildId.ensure(instance.getDir()));
                zip.putNextEntry(new ZipEntry(com.gummer.launcher.account.BuildId.ZIP_ENTRY));
                zip.write(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(bid));
                zip.closeEntry();
            }
            if (cfFiles.size() > 0) {
                ObjectNode cf = MAPPER.createObjectNode();
                cf.put("formatVersion", 1);
                cf.put("note", "GummerCraft Launcher: mods from CurseForge (projectID/fileID), installed through the CurseForge API");
                cf.set("files", cfFiles);
                zip.putNextEntry(new ZipEntry(CF_FILE));
                zip.write(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(cf));
                zip.closeEntry();
            }
            byte[] buf = new byte[64 * 1024];
            int n = 0;
            for (File[] o : overrides) {
                if (Thread.interrupted()) throw new InterruptedException();
                status = o[0].getName();
                progress = (double) ++n / Math.max(1, overrides.size());
                zip.putNextEntry(new ZipEntry(o[1].getPath().replace('\\', '/')));
                try (InputStream in = new FileInputStream(o[0])) {
                    int r;
                    while ((r = in.read(buf)) > 0) zip.write(buf, 0, r);
                }
                zip.closeEntry();
            }
        } catch (Exception e) {
            part.delete();
            throw e;
        }
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        exportedMods = sent;
        modrinthLinks = known.size();
        curseLinks = cfFiles.size();
        log.info("Exported " + instance.getName() + " to " + target + ": " + known.size() + " mods as Modrinth links, "
                + cfFiles.size() + " as CurseForge links, " + overrides.size() + " files inside, " + skipped.size() + " skipped");
        return target;
    }

    /**
     * 25.11.2026: моди поза Modrinth, які є на CurseForge точно цим файлом (fingerprint, потім sha1 з CurseForge, якщо
     * він там є). Без інтернету чи зі старим проксі: порожньо, моди підуть у файл.
     */
    private Map<File, com.gummer.launcher.curseforge.CurseForge.FileInfo> curseForgeOf(Map<String, File> byHash, Map<File, JsonNode> known) throws IOException {
        Map<File, com.gummer.launcher.curseforge.CurseForge.FileInfo> out = new HashMap<File, com.gummer.launcher.curseforge.CurseForge.FileInfo>();
        if (launcher == null) return out;
        Map<Long, File> byFp = new LinkedHashMap<Long, File>();
        Map<File, String> sha = new HashMap<File, String>();
        try {
            for (Map.Entry<String, File> e : byHash.entrySet()) {
                if (known.containsKey(e.getValue())) continue;
                status = e.getValue().getName();
                byFp.put(com.gummer.launcher.curseforge.CurseForge.fingerprint(e.getValue()), e.getValue());
                sha.put(e.getValue(), e.getKey());
            }
            if (byFp.isEmpty()) return out;
            Map<Long, Integer> ids = com.gummer.launcher.curseforge.CurseForge.byFingerprint(launcher, byFp.keySet());
            if (ids.isEmpty()) return out;
            List<Integer> list = new ArrayList<Integer>(new java.util.LinkedHashSet<Integer>(ids.values()));
            Map<Integer, com.gummer.launcher.curseforge.CurseForge.FileInfo> infos = new HashMap<Integer, com.gummer.launcher.curseforge.CurseForge.FileInfo>();
            for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : com.gummer.launcher.curseforge.CurseForge.lookup(launcher, list)) infos.put(i.id, i);
            for (Map.Entry<Long, Integer> e : ids.entrySet()) {
                File f = byFp.get(e.getKey());
                com.gummer.launcher.curseforge.CurseForge.FileInfo i = infos.get(e.getValue());
                if (f == null || i == null || !"mods".equals(i.folder())) continue;
                if (i.sha1 != null && !i.sha1.equalsIgnoreCase(sha.get(f))) continue; // fingerprint збігся, а файл інший
                if (i.fileName.isEmpty() || i.fileName.contains("/") || i.fileName.contains("\\")) continue;
                out.put(f, i);
            }
        } catch (IOException | RuntimeException e) {
            if (linksOnly) throw e instanceof IOException ? (IOException) e : new IOException(e);
            log.info("CurseForge lookup for export is unavailable, these mods go into the file: " + e);
            out.clear();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            out.clear();
        }
        return out;
    }

    /** Файл, через який сервер спільноти відхилив би всю збірку: заборонене розширення чи крапка або пробіл у кінці назви теки. */
    static boolean badForHub(String path) {
        String p = path.replace(File.separatorChar, '/');
        if (com.gummer.launcher.account.Hub.BAD_FILE.matcher(p).find() || p.indexOf(':') >= 0) return true;
        for (String part : p.split("/")) if (part.endsWith(".") || part.endsWith(" ")) return true;
        return false;
    }

    private static void collect(File dir, String prefix, List<File[]> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.getName().startsWith(".")) continue;
            // 24.12.2026 (тікет #638): кеш хешів лаунчера, який старі версії писали в теки шейдерпаків
            if (k.getName().equals(com.gummer.launcher.manage.ModSides.HASH_FILE)) continue;
            if (k.isDirectory()) collect(k, prefix + "/" + k.getName(), out);
            else out.add(new File[]{k, new File(prefix + "/" + k.getName())});
        }
    }

    private static String hash(File f, String algo) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance(algo);
            byte[] buf = new byte[64 * 1024];
            try (InputStream in = new FileInputStream(f)) {
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    @Override
    public double getProgress() {
        return progress;
    }

    @Override
    public String getStatus() {
        return status;
    }

    /** Назва файлу за замовчуванням: назва збірки латиницею чи цифрами, інакше «pack». */
    public static String fileNameOf(Instance instance) {
        String t = instance.getTitle() == null ? "" : instance.getTitle().replaceAll("[\\\\/:*?\"<>|]+", " ").trim();
        if (t.isEmpty()) t = "pack";
        if (t.length() > 60) t = t.substring(0, 60).trim();
        return t + ".mrpack";
    }
}
