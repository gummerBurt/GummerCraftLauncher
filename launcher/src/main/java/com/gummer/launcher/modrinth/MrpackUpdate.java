/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.util.Json;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 17.11.2026 (власник: оновлення модпаків з Modrinth, «може не автооновлювати, а пропонувати?»). Оновлення збірки
 * {@code mrpack-*} до новішої версії того самого модпака, лише на вибір гравця і лише в межах тієї ж версії Minecraft
 * (інакше світи можуть зіпсуватись: нову гру ставлять окремою збіркою).
 *
 * <p>Порівнюються три стани кожного файлу: як його поставив модпак ({@link MrpackPacks#FILES}), як він лежить зараз і як
 * він у новій версії. Файл, який гравець не міняв, оновлюється чи прибирається разом з модпаком. Файл, який гравець
 * змінив (конфіг, свою версію мода), чи свій мод гравця на місці мода модпака лишаються, якщо гравець не вибере «взяти з
 * модпака» (конфлікти показуються списком перед оновленням). Видалене гравцем не повертається. Свої моди, світи,
 * скріншоти й налаштування поза модпаком не чіпаються. Вимкнений мод модпака лишається вимкненим і в новій версії.</p>
 *
 * <p>Перед змінами все, що перезаписується чи прибирається, кладеться в {@value #BACKUP}, а з ним старі
 * {@code mrpack.json} і {@code mrpack-files.json}: «Повернути попередню версію» відновлює збірку як була (лише останнє
 * оновлення). Нові файли спершу качаються й звіряються (sha1, sha512) у тимчасову теку, і лише потім щось міняється.</p>
 */
public final class MrpackUpdate implements ProgressObservable {

    private static final Logger log = Logger.getLogger(MrpackUpdate.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    public static final String BACKUP = "update-backup";
    private static final String TMP = ".update-tmp";
    private static final long CHECK_TTL = 30 * 60 * 1000L;
    private static final Map<String, Object[]> CHECKS = new ConcurrentHashMap<String, Object[]>();

    /** Що відомо про оновлення збірки. */
    public static final class Check {
        /** Поточна версія на Modrinth (null: не вдалося визначити, наприклад збірку імпортовано з файлу). */
        public ModrinthBrowse.PackVersion current;
        /** Новіша версія для тієї ж гри і завантажувача, або null. */
        public ModrinthBrowse.PackVersion newest;
        /** Новіша версія модпака для іншої версії Minecraft (ставиться окремою збіркою), або null. */
        public ModrinthBrowse.PackVersion otherGame;
        /** Номер версії, записаний у збірці. */
        public String currentNumber;
        /** 21.12.2026: публікації зі «Спільноти» більше немає, оновлень не буде. */
        public boolean gone;
    }

    /** Одна зміна плану. */
    public static final class Change {
        public enum Type {
            /** Файл модпака оновлюється (можливо, під новою назвою). */
            UPDATE,
            /** Новий файл модпака. */
            ADD,
            /** Модпак цей файл більше не має, гравець його не міняв. */
            REMOVE,
            /** Гравець змінив файл, а модпак теж його міняє (чи прибирає). За замовчуванням лишається версія гравця. */
            CHANGED_BY_YOU,
            /** Гравець поставив свою версію мода модпака. За замовчуванням лишається його версія. */
            OWN_VERSION,
            /** Гравець прибрав цей файл модпака: не повертаємо. */
            DELETED_BY_YOU
        }

        public final Type type;
        /** Шлях у теці гри зараз (для ADD той самий, що {@link #newPath}). */
        public final String path;
        /** Шлях у новій версії, або null (прибирається). */
        public final String newPath;
        final boolean disabled;
        /** Для CHANGED_BY_YOU і OWN_VERSION: true - взяти з модпака (гравець вирішує в списку перед оновленням). */
        public boolean takePack;

        Change(Type type, String path, String newPath, boolean disabled) {
            this.type = type;
            this.path = path;
            this.newPath = newPath;
            this.disabled = disabled;
        }

        public boolean isConflict() {
            return type == Type.CHANGED_BY_YOU || type == Type.OWN_VERSION;
        }
    }

    /** Файл нової версії: з адреси (index) чи з overrides архіву. */
    static final class Entry {
        String path, sha1, sha512, project, zipName;
        final List<String> urls = new ArrayList<String>();
        /** 09.12.2026: файл CurseForge (адреси лише з CDN CurseForge; без адреси: заборонений автором для лаунчерів). */
        com.gummer.launcher.curseforge.CurseForge.FileInfo cf;
        /** 26.12.2026: мод збірки сервера, потрібний лише гравцям ({@link HostPack}). */
        boolean client;
        /** 26.12.2026: файл з переліку модпака ({@link PackExtras}): без нього оновлення однаково йде далі. */
        boolean extra;
    }

    /** Що зміниться (рахується до будь-яких змін на диску). */
    public static final class Plan {
        public final List<Change> changes = new ArrayList<Change>();
        public ModrinthBrowse.PackVersion target;
        public String fromNumber;
        /** 18.11.2026: що змінилось від поточної версії до нової (усі проміжні версії, простий текст), або null. */
        public String changelog;
        /** 21.12.2026: моди нової версії, яких немає ні на Modrinth, ні на CurseForge (збірка зі «Спільноти»), без них. */
        public final List<String> skipped = new ArrayList<String>();
        /** 26.12.2026: збірка сервера ГК хоста: моди, яких немає на сайтах, гравець має побачити до встановлення. */
        public com.gummer.launcher.account.FriendPackCheck.Report report;
        File packFile;
        JsonNode index;
        final Map<String, Entry> entries = new LinkedHashMap<String, Entry>();

        public int count(Change.Type type) {
            int n = 0;
            for (Change c : changes) if (c.type == type) n++;
            return n;
        }

        public List<Change> conflicts() {
            List<Change> out = new ArrayList<Change>();
            for (Change c : changes) if (c.isConflict()) out.add(c);
            return out;
        }

        /** Прибрати тимчасовий файл модпака (гравець передумав). */
        public void discard() {
            if (packFile != null) packFile.delete();
        }
    }

    private final Launcher launcher;
    private final Instance instance;
    private final MrpackPacks download = new MrpackPacks();
    private volatile boolean downloading;
    private volatile String status = "";
    private volatile double progress = -1;

    public MrpackUpdate(Launcher launcher, Instance instance) {
        this.launcher = launcher;
        this.instance = instance;
    }

    /**
     * Збірку можна оновлювати: модпак Modrinth чи CurseForge, поставлений зі сторінки модпака (відомий проєкт).
     * 09.12.2026 (тікет #318, гаммер: «роби вже»): і збірки CurseForge (source curseforge, projectId «cf-…»), версії
     * беруться з CurseForge через наш проксі.
     */
    public static boolean canUpdate(Instance instance) {
        if (instance == null || !instance.isMrpack() || !instance.isLocal()) return false;
        JsonNode info = MrpackPacks.info(instance);
        if (HubPack.is(info) || HostPack.is(info)) return info.hasNonNull("mc");
        if (info == null || info.path("projectId").asText(null) == null || info.path("mc").asText(null) == null) return false;
        return !isCurse(info) || com.gummer.launcher.curseforge.CurseBrowse.isCurseId(info.path("projectId").asText(""));
    }

    static boolean isCurse(JsonNode info) {
        return info != null && "curseforge".equals(info.path("source").asText(null));
    }

    /** Версії модпака від новішої: Modrinth чи CurseForge (з пам'яті 10 хв). */
    private static List<ModrinthBrowse.PackVersion> versionsOf(JsonNode info) throws IOException, InterruptedException {
        String project = info.path("projectId").asText(null);
        if (!isCurse(info)) return ModrinthBrowse.modpackVersions(project);
        Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (l == null) throw new IOException("CurseForge is not ready yet");
        ModrinthBrowse.Hit hit = new ModrinthBrowse.Hit();
        hit.id = project;
        hit.title = info.path("name").asText("");
        hit.author = info.path("author").asText("");
        return com.gummer.launcher.curseforge.CurseBrowse.versions(l, hit);
    }

    /** Точна поставлена версія: id файлу Modrinth чи CurseForge, якщо записано. */
    private static String exactId(JsonNode info) {
        return info.path(isCurse(info) ? "cfFileId" : "mrVersionId").asText(null);
    }

    /** Остання перевірка з пам'яті (без мережі), або null. */
    public static Check cached(Instance instance) {
        if (instance == null) return null;
        Object[] c = CHECKS.get(instance.getDir().getAbsolutePath());
        return c != null && System.currentTimeMillis() - (Long) c[0] < CHECK_TTL ? (Check) c[1] : null;
    }

    /** Після оновлення чи відкату: перевірити заново. */
    public static void forget(Instance instance) {
        if (instance != null) CHECKS.remove(instance.getDir().getAbsolutePath());
    }

    /**
     * 19.12.2026 (гаммер: «пкм і перевірення оновлення не оновлює»): забути і список версій модпака в пам'яті лаунчера
     * (10 хв CurseForge, 5 хв Modrinth), щоб «Перевірити оновлення» питало сайт заново. Проксі CurseForge тримає свій кеш
     * версій 30 хв.
     */
    public static void forgetAll(Instance instance) {
        forget(instance);
        JsonNode info = instance == null ? null : MrpackPacks.info(instance);
        if (HubPack.is(info)) HubPack.forget(info);
        String pid = info == null ? null : info.path("projectId").asText(null);
        if (pid == null) return;
        if (isCurse(info)) com.gummer.launcher.curseforge.CurseBrowse.forgetVersions(pid);
        else ModrinthBrowse.forgetPackVersions(pid);
    }

    /**
     * Перевірити, чи є новіша версія (мережа). Порівнюється з точною версією Modrinth, якщо її записано
     * ({@code mrVersionId}), інакше за номером версії. Бета пропонується, лише якщо гравець уже на беті.
     */
    public static Check check(Instance instance) throws IOException, InterruptedException {
        Check cached = cached(instance);
        if (cached != null) return cached;
        JsonNode info = MrpackPacks.info(instance);
        if (info == null) return null;
        if (HubPack.is(info) || HostPack.is(info)) {
            Check h = HubPack.is(info) ? HubPack.check(info) : HostPack.check(info);
            CHECKS.put(instance.getDir().getAbsolutePath(), new Object[]{System.currentTimeMillis(), h});
            return h;
        }
        String project = info.path("projectId").asText(null);
        String mc = info.path("mc").asText(null);
        String loader = info.path("loader").asText("");
        if (project == null || mc == null) return null;
        List<ModrinthBrowse.PackVersion> all = versionsOf(info);
        String mrId = exactId(info);
        String number = info.path("versionNumber").asText(info.path("versionId").asText(null));
        Check c = new Check();
        c.currentNumber = number;
        int cur = -1;
        for (int i = 0; i < all.size() && cur < 0; i++) {
            ModrinthBrowse.PackVersion v = all.get(i);
            if (mrId != null ? mrId.equals(v.id) : number != null && number.equals(v.number) && loader.equals(v.loader()) && v.games.contains(mc)) cur = i;
        }
        c.current = cur >= 0 ? all.get(cur) : null;
        boolean beta = c.current != null && !"release".equals(c.current.type);
        // список від новішої: усе до поточної новіше за неї
        for (int i = 0; i < (cur >= 0 ? cur : all.size()); i++) {
            ModrinthBrowse.PackVersion v = all.get(i);
            if (!beta && !"release".equals(v.type)) continue;
            if (!loader.equals(v.loader())) continue;
            if (number != null && number.equals(v.number)) break;
            if (v.games.contains(mc)) {
                if (c.newest == null) c.newest = v;
            } else if (c.otherGame == null && c.newest == null) {
                c.otherGame = v;
            }
        }
        // збірка, поставлена до 17.11.2026 ~21:40, не знає свого id версії на Modrinth, а versionId у старому mrpack.json
        // це те, що автор вписав у свій index (часто просто «1.20.1», а в «2.3-Fix» Zombie Invade просто «2.3»): за номером
        // поточну версію або не знайти, або знайти не ту. Тож для таких збірок новішою вважається лише версія, опублікована
        // пізніше, ніж збірку поставлено (17.11 ~23:15: раніше лише коли номер не знайдено, і Zombie Invade 2.3-Fix
        // показував стрілку «є оновлення до 2.3-Fix», хоча 2.3-Fix і стоїть)
        if (mrId == null) {
            long installedAt = new File(instance.getDir(), MrpackPacks.INFO).lastModified();
            if (c.newest != null && !publishedAfter(c.newest, installedAt)) c.newest = null;
            if (c.otherGame != null && !publishedAfter(c.otherGame, installedAt)) c.otherGame = null;
        }
        CHECKS.put(instance.getDir().getAbsolutePath(), new Object[]{System.currentTimeMillis(), c});
        return c;
    }

    /**
     * 18.11.2026 (власник: «список змін модпака перед оновленням»). Тексти змін від автора для всіх версій новіших за
     * поставлену до {@code target} включно (тієї ж гри і завантажувача), від новішої, простим текстом. null: автор
     * нічого не писав.
     */
    public static String changelog(Instance instance, ModrinthBrowse.PackVersion target) throws IOException, InterruptedException {
        JsonNode info = MrpackPacks.info(instance);
        if (info == null) return null;
        if (HubPack.is(info)) return HubPack.changelog(info);
        if (HostPack.is(info)) return null;
        String project = info.path("projectId").asText(null);
        String mc = info.path("mc").asText("");
        String loader = info.path("loader").asText("");
        if (project == null) return null;
        Check c = check(instance);
        long installedAt = new File(instance.getDir(), MrpackPacks.INFO).lastModified();
        StringBuilder out = new StringBuilder();
        boolean started = false;
        int n = 0;
        for (ModrinthBrowse.PackVersion v : versionsOf(info)) {
            if (!started) {
                if (!v.id.equals(target.id)) continue;
                started = true;
            }
            if (c != null && c.current != null ? v.id.equals(c.current.id) : !publishedAfter(v, installedAt)) break;
            if (!loader.equals(v.loader()) || !v.games.contains(mc)) continue;
            String text = plain(v.changelog);
            out.append(out.length() > 0 ? "\n\n" : "").append(v.number);
            if (v.date != null && v.date.length() >= 10) out.append("  (").append(v.date, 8, 10).append('.').append(v.date, 5, 7).append('.').append(v.date, 0, 4).append(')');
            out.append('\n').append(text.isEmpty() ? SharedLocale.tr("mrpack.update.noChangelog") : text);
            if (++n >= 15 || out.length() > 20000) break;
        }
        return out.length() == 0 ? null : out.toString();
    }

    /** Markdown автора простим текстом: без заголовків, жирного, посилань і HTML. */
    public static String plain(String md) {
        if (md == null) return "";
        String s = md.replace("\r", "");
        s = s.replaceAll("(?s)<!--.*?-->", "");
        s = s.replaceAll("<br\\s*/?>", "\n");
        s = s.replaceAll("<[^>]{1,200}>", "");
        s = s.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "");
        s = s.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        s = s.replaceAll("(?m)^#{1,6}\\s*", "");
        s = s.replaceAll("(?m)^\\s*[-*+]\\s+", "• ");
        s = s.replace("**", "").replace("__", "").replace("`", "");
        s = s.replaceAll("&nbsp;", " ").replaceAll("&amp;", "&").replaceAll("&lt;", "<").replaceAll("&gt;", ">");
        s = s.replaceAll("\n{3,}", "\n\n");
        return s.trim();
    }

    private static boolean publishedAfter(ModrinthBrowse.PackVersion v, long time) {
        if (v.date == null || time <= 0) return false;
        try {
            return java.time.Instant.parse(v.date).toEpochMilli() > time;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- план

    /** Завантажити нову версію і порахувати, що зміниться. На диску збірки нічого не міняє. */
    public Plan prepare(ModrinthBrowse.PackVersion target) throws Exception {
        return prepare(target, false);
    }

    /**
     * 18.11.2026 (власник: «зробити, щоб збірку, в котрій ти щось наклацав, можна було повернути до початкового стану»).
     * План повернення до встановленої версії модпака {@code current}: файли модпака, змінені чи видалені гравцем,
     * повертаються, вимкнені моди модпака вмикаються, свої моди гравця (у mods, яких немає в модпаку) прибираються.
     * Застосовується тим самим {@link #apply}: усе, що міняється, спершу в {@value #BACKUP}, тож «Повернути попередню
     * версію» вертає як було. Світи, скріншоти, options.txt і конфіги, яких немає в модпаку, не чіпаються.
     */
    public Plan prepareReset(ModrinthBrowse.PackVersion current) throws Exception {
        return prepare(current, true);
    }

    private Plan prepare(ModrinthBrowse.PackVersion target, boolean reset) throws Exception {
        JsonNode info = MrpackPacks.info(instance);
        if (info == null) throw new IOException("No " + MrpackPacks.INFO);
        String mc = info.path("mc").asText("");
        if (!target.games.contains(mc)) throw new IOException("The new version is for another Minecraft version");
        File content = new File(instance.getDir(), "minecraft");
        Plan plan = new Plan();
        plan.target = target;
        plan.fromNumber = info.path("versionNumber").asText(info.path("versionId").asText("?"));

        status = SharedLocale.tr("mrpack.update.status.download", target.number);
        downloading = true;
        try {
            if (HubPack.is(info)) {
                downloading = false;
                final long size = ((com.gummer.launcher.account.Hub.Versions) target.extra).size;
                launcher.getTemporaryDir().mkdirs();
                plan.packFile = HubPack.download(info, target, launcher.getTemporaryDir(), plan.skipped,
                        got -> progress = size > 0 && got < size ? (double) got / size : -1);
            } else if (HostPack.is(info)) {
                downloading = false;
                plan.packFile = HostPack.download(info, launcher.getTemporaryDir(), plan);
            } else {
                plan.packFile = isCurse(info) ? downloadCurse(target, info.path("name").asText("CurseForge"))
                        : ModrinthBrowse.downloadPackFile(launcher, target, download);
            }
        } finally {
            downloading = false;
        }
        boolean ok = false;
        try {
            status = SharedLocale.tr("mrpack.update.status.compare");
            progress = -1;
            try (ZipFile zip = com.gummer.launcher.manage.WorldImport.open(plan.packFile)) { // тікет #470: не UTF-8
                if (isCurse(info)) {
                    plan.index = readCurse(zip, plan.entries);
                } else {
                    plan.index = readIndex(zip);
                    readOurCurse(zip, plan.entries);
                    readEntries(zip, plan.index, plan.entries);
                    addExtras(zip, plan.entries);
                }
                if (!mc.equals(plan.index.path("dependencies").path("minecraft").asText(""))) {
                    throw new IOException("The new version is for another Minecraft version");
                }
            }
            if (reset) {
                planReset(plan, content);
            } else {
                Map<String, String[]> base = readBase(info);
                planChanges(plan, base, content);
                if (HostPack.is(info)) HostPack.adjust(plan, content);
                try {
                    plan.changelog = changelog(instance, target);
                } catch (IOException e) {
                    plan.changelog = null; // без списку змін оновлення однаково можливе
                }
            }
            if (HostPack.is(info)) HostPack.onlyNew(plan, writes(plan));
            ok = true;
            return plan;
        } finally {
            if (!ok) plan.discard();
        }
    }

    /**
     * 09.12.2026: zip версії модпака CurseForge з CDN (звірка sha1, інакше розміру) або, якщо автор дозволяє лише сайт,
     * через вікно «Скачай з CurseForge», як при встановленні ({@code CurseBrowse.install}).
     */
    private File downloadCurse(ModrinthBrowse.PackVersion target, String title) throws Exception {
        com.gummer.launcher.curseforge.CurseForge.FileInfo f = (com.gummer.launcher.curseforge.CurseForge.FileInfo) target.extra;
        if (f == null) throw new IOException("No CurseForge file");
        launcher.getTemporaryDir().mkdirs();
        File tmp = File.createTempFile("gummer-cfupdate-", ".zip", launcher.getTemporaryDir());
        boolean ok = false;
        try {
            if (f.downloadUrl != null) {
                Files.write(tmp.toPath(), MrpackPacks.fetch(com.gummer.launcher.curseforge.CurseForge.fileUrl(f.downloadUrl), null));
            } else {
                com.gummer.launcher.curseforge.CurseForge.BlockedHandler h = com.gummer.launcher.curseforge.CurseForge.blockedHandler();
                if (h == null || f.length <= 0) throw new IOException("The author allows this modpack only on the CurseForge website");
                com.gummer.launcher.curseforge.CurseForge.Blocked b = new com.gummer.launcher.curseforge.CurseForge.Blocked(f, tmp);
                h.resolve(title, java.util.Collections.singletonList(b));
                if (!b.isDone()) throw new InterruptedException("The modpack file was not downloaded");
            }
            if (f.sha1 != null) {
                if (!com.gummer.launcher.curseforge.CurseForge.sha1(tmp).equalsIgnoreCase(f.sha1)) throw new IOException("sha1 mismatch for the modpack");
            } else if (f.length > 0 && tmp.length() != f.length) {
                throw new IOException("Size mismatch for the modpack");
            }
            ok = true;
            return tmp;
        } finally {
            if (!ok) tmp.delete();
        }
    }

    /**
     * 09.12.2026: файли версії модпака CurseForge (manifest.json: файли за ID через проксі, тека overrides) у тому самому
     * вигляді, що й Modrinth, і замість modrinth.index.json його подоба з версією гри і завантажувачем ({@link #writeInfo}).
     * Шлях файлу мода: тека за класом (mods, resourcepacks, shaderpacks) і назва файлу, як ставить імпорт.
     */
    private JsonNode readCurse(ZipFile zip, Map<String, Entry> out) throws Exception {
        JsonNode m;
        ZipEntry me = zip.getEntry("manifest.json");
        if (me == null) throw new IOException("Not a CurseForge modpack: no manifest.json");
        try (InputStream in = zip.getInputStream(me)) {
            m = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(in));
        }
        ObjectNode index = MAPPER.createObjectNode();
        index.put("versionId", m.path("version").asText(""));
        ObjectNode deps = index.putObject("dependencies");
        String mc = m.path("minecraft").path("version").asText("");
        deps.put("minecraft", mc);
        JsonNode chosen = null;
        for (JsonNode l : m.path("minecraft").path("modLoaders")) {
            if (chosen == null || l.path("primary").asBoolean(false)) chosen = l;
        }
        if (chosen != null) {
            String id = chosen.path("id").asText("");
            int dash = id.indexOf('-');
            if (dash <= 0) throw new IOException("Unknown mod loader " + id);
            String kind = id.substring(0, dash).toLowerCase(Locale.ROOT), lv = id.substring(dash + 1);
            String key = "forge".equals(kind) ? "forge" : "neoforge".equals(kind) ? "neoforge"
                    : "fabric".equals(kind) ? "fabric-loader" : "quilt".equals(kind) ? "quilt-loader" : null;
            if (key == null) throw new IOException("Unknown mod loader " + id);
            if ("forge".equals(key) && lv.startsWith(mc + "-")) lv = lv.substring(mc.length() + 1);
            deps.put(key, lv);
        }
        List<Integer> ids = new ArrayList<Integer>();
        for (JsonNode f : m.path("files")) {
            if (!f.path("required").asBoolean(true)) continue;
            int id = f.path("fileID").asInt(0);
            if (id > 0 && !ids.contains(id)) ids.add(id);
        }
        addCurse(ids, out);
        String ov = m.path("overrides").asText("overrides").replace('\\', '/');
        if (ov.isEmpty()) ov = "overrides";
        if (!ov.endsWith("/")) ov += "/";
        java.util.Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry z = en.nextElement();
            if (z.isDirectory() || !z.getName().startsWith(ov)) continue;
            Entry e = new Entry();
            e.path = z.getName().substring(ov.length());
            if (e.path.isEmpty()) continue;
            e.zipName = z.getName();
            try (InputStream in = zip.getInputStream(z)) {
                e.sha1 = sha1(in);
            }
            out.put(e.path, e);
        }
        return index;
    }

    /**
     * 21.12.2026: моди CurseForge збірки, зробленої нашим експортом ({@link MrpackExport#CF_FILE} поруч з індексом): без них
     * оновлення збірки зі «Спільноти» вважало б їх прибраними.
     */
    private void readOurCurse(ZipFile zip, Map<String, Entry> out) throws Exception {
        ZipEntry e = zip.getEntry(MrpackExport.CF_FILE);
        if (e == null) return;
        JsonNode list;
        try (InputStream in = zip.getInputStream(e)) {
            list = MAPPER.readTree(in);
        }
        addCurse(HubPack.curseIds(list), out);
        Set<Integer> client = new HashSet<Integer>();
        for (JsonNode f : list.path("files")) if (f.path("client").asBoolean()) client.add(f.path("fileID").asInt());
        if (!client.isEmpty()) for (Entry x : out.values()) if (x.cf != null && client.contains(x.cf.id)) x.client = true;
    }

    /** 26.12.2026 (тікети #696, #699): файли, які модпак з Modrinth вимагає взяти з CurseForge ({@link PackExtras}). */
    private void addExtras(ZipFile zip, Map<String, Entry> out) throws Exception {
        Entry list = out.get(PackExtras.FILE);
        if (list == null || list.zipName == null) return;
        List<Integer> ids;
        try (InputStream in = zip.getInputStream(zip.getEntry(list.zipName))) {
            ids = PackExtras.ids(PackExtras.read(in));
        }
        Map<String, Entry> extra = new LinkedHashMap<String, Entry>();
        addCurse(ids, extra, true);
        for (Entry e : extra.values()) {
            e.extra = true;
            out.putIfAbsent(e.path, e);
        }
    }

    private void addCurse(List<Integer> ids, Map<String, Entry> out) throws Exception {
        addCurse(ids, out, false);
    }

    private void addCurse(List<Integer> ids, Map<String, Entry> out, boolean skipGone) throws Exception {
        status = SharedLocale.tr("curseforge.status.lookup", ids.size());
        List<com.gummer.launcher.curseforge.CurseForge.FileInfo> infos = ids.isEmpty()
                ? new ArrayList<com.gummer.launcher.curseforge.CurseForge.FileInfo>()
                : com.gummer.launcher.curseforge.CurseForge.lookup(launcher, ids, skipGone);
        for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : infos) {
            Entry e = new Entry();
            e.path = i.folder() + "/" + i.fileName;
            MrpackPacks.safe(new File(instance.getDir(), "minecraft"), e.path);
            e.sha1 = i.sha1 != null ? i.sha1 : "";
            e.project = com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + i.modId;
            e.cf = i;
            if (i.downloadUrl != null) e.urls.add(com.gummer.launcher.curseforge.CurseForge.fileUrl(i.downloadUrl).toString());
            out.put(e.path, e);
        }
    }

    private static JsonNode readIndex(ZipFile zip) throws IOException {
        ZipEntry ie = zip.getEntry("modrinth.index.json");
        if (ie == null) throw new IOException("Not a Modrinth modpack: no modrinth.index.json");
        try (InputStream in = zip.getInputStream(ie)) {
            return MAPPER.readTree(in);
        }
    }

    /** Файли версії: з адрес (без тих, що клієнту не потрібні) і з overrides, client-overrides (перекривають). */
    private static void readEntries(ZipFile zip, JsonNode index, Map<String, Entry> out) throws IOException {
        for (JsonNode f : index.path("files")) {
            if ("unsupported".equals(f.path("env").path("client").asText(""))) continue;
            Entry e = new Entry();
            e.path = f.path("path").asText("").replace('\\', '/');
            if (e.path.isEmpty()) continue;
            e.sha1 = f.path("hashes").path("sha1").asText("");
            e.sha512 = f.path("hashes").path("sha512").asText(null);
            e.project = MrpackPacks.projectOf(f);
            e.client = "unsupported".equals(f.path("env").path("server").asText(""));
            for (JsonNode u : f.path("downloads")) e.urls.add(u.asText());
            out.put(e.path, e);
        }
        for (String prefix : new String[]{"overrides/", "client-overrides/"}) {
            java.util.Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry z = en.nextElement();
                if (z.isDirectory() || !z.getName().startsWith(prefix)) continue;
                Entry e = new Entry();
                e.path = z.getName().substring(prefix.length());
                if (e.path.isEmpty()) continue;
                e.zipName = z.getName();
                e.client = prefix.startsWith("client");
                try (InputStream in = zip.getInputStream(z)) {
                    e.sha1 = sha1(in);
                }
                out.put(e.path, e);
            }
        }
    }

    /**
     * Як модпак поставив файли: {@link MrpackPacks#FILES} (з 17.11.2026 ~21:40). Для старіших збірок: файли поточної
     * версії з Modrinth (качається її .mrpack). path -> {sha1, project}.
     */
    private Map<String, String[]> readBase(JsonNode info) throws Exception {
        Map<String, String[]> base = new HashMap<String, String[]>();
        File f = new File(instance.getDir(), MrpackPacks.FILES);
        if (f.isFile()) {
            JsonNode files = MAPPER.readTree(f).path("files");
            java.util.Iterator<Map.Entry<String, JsonNode>> it = files.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode v = e.getValue();
                String project = v.path("project").asText(null);
                // 09.12.2026: імпорт CurseForge пише id мода як «curseforge» (число): той самий ключ, що й у readCurse
                if (project == null && v.path("curseforge").asInt(0) > 0) project = com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + v.path("curseforge").asInt();
                base.put(e.getKey(), new String[]{v.path("sha1").asText(""), project});
            }
            return base;
        }
        Check c = check(instance);
        if (c == null || c.current == null) throw new IOException(UNKNOWN_BASE);
        status = SharedLocale.tr("mrpack.update.status.downloadOld", c.current.number);
        downloading = true;
        File old;
        try {
            // 19.12.2026: збірка CurseForge, перенесена з іншого лаунчера, не має списку файлів модпака: беремо його з
            // архіву поточної версії, як для старих збірок Modrinth
            old = isCurse(info) ? downloadCurse(c.current, info.path("name").asText("CurseForge"))
                    : ModrinthBrowse.downloadPackFile(launcher, c.current, download);
        } finally {
            downloading = false;
        }
        try (ZipFile zip = com.gummer.launcher.manage.WorldImport.open(old)) { // тікет #470: не UTF-8
            Map<String, Entry> entries = new LinkedHashMap<String, Entry>();
            if (isCurse(info)) readCurse(zip, entries);
            else readEntries(zip, readIndex(zip), entries);
            for (Entry e : entries.values()) base.put(e.path, new String[]{e.sha1, e.project});
        } finally {
            old.delete();
        }
        return base;
    }

    /**
     * 22.12.2026 (тікет #583, Slimes Adventure): автор поклав у сам модпак свою копію мода (clientsort, на байт менша за ту,
     * що на Modrinth). За sha1 її немає ні на Modrinth, ні на CurseForge, тож Помічник не міг її повернути. Беремо такі
     * файли з архіву тієї самої версії модпака. {@code want}: шлях у збірці -> sha1; повертає лише ті, що збіглись.
     */
    public static Map<String, byte[]> originals(Instance instance, Map<String, String> want) throws Exception {
        Map<String, byte[]> out = new HashMap<String, byte[]>();
        JsonNode info = MrpackPacks.info(instance);
        Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (want.isEmpty() || info == null || l == null) return out;
        Check c = check(instance);
        if (c == null || c.current == null) return out;
        MrpackUpdate u = new MrpackUpdate(l, instance);
        l.getTemporaryDir().mkdirs();
        File pack = HubPack.is(info) ? HubPack.download(info, c.current, l.getTemporaryDir(), new ArrayList<String>(), got -> { })
                : HostPack.is(info) ? HostPack.download(info, l.getTemporaryDir(), new Plan())
                : isCurse(info) ? u.downloadCurse(c.current, info.path("name").asText("CurseForge"))
                : ModrinthBrowse.downloadPackFile(l, c.current, u.download);
        try (ZipFile zip = com.gummer.launcher.manage.WorldImport.open(pack)) { // тікет #470: не UTF-8
            pick(zip, want, out);
        } finally {
            pack.delete();
        }
        return out;
    }

    /** Файли архіву модпака («overrides/mods/x.jar»), чий шлях і sha1 збіглись з тим, що записано у збірці. */
    static void pick(ZipFile zip, Map<String, String> want, Map<String, byte[]> out) throws IOException {
        for (java.util.Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements(); ) {
            ZipEntry z = en.nextElement();
            if (z.isDirectory()) continue;
            String name = z.getName().replace('\\', '/');
            for (Map.Entry<String, String> w : want.entrySet()) {
                if (out.containsKey(w.getKey()) || !name.endsWith("/" + w.getKey())) continue;
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                try (InputStream in = zip.getInputStream(z)) {
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                }
                if (w.getValue().equalsIgnoreCase(sha1(new java.io.ByteArrayInputStream(b.toByteArray())))) out.put(w.getKey(), b.toByteArray());
            }
        }
    }

    /** 09.12.2026: початок тексту помилки, коли гравець не скачав файли CurseForge, заборонені автором (далі назви). */
    public static final String CF_MISSING = "CF_MISSING:";

    /** Текст помилки, коли невідомо, з якої версії ставилась збірка (вікно показує його гравцю по-людськи). */
    public static final String UNKNOWN_BASE = "UNKNOWN_BASE";

    /** Стан файлу в теці гри: sha1 (чи null, якщо немає), вимкнений (.disabled). */
    static String[] state(File content, String path) throws IOException {
        File f = new File(content, path);
        if (f.isFile()) return new String[]{sha1(f), "0"};
        File d = new File(content, path + com.gummer.launcher.manage.InstanceMods.DISABLED);
        if (d.isFile()) return new String[]{sha1(d), "1"};
        return null;
    }

    private static boolean protectedPath(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.startsWith("saves/") || p.startsWith("screenshots/") || p.startsWith("logs/") || p.startsWith("crash-reports/");
    }

    private void planChanges(Plan plan, Map<String, String[]> base, File content) throws IOException {
        Set<String> handled = new HashSet<String>();
        File modsDir = new File(content, "mods");
        // 1) моди за проєктом Modrinth: нова версія мода зазвичай має іншу назву файлу
        Map<String, List<String>> baseByProject = new HashMap<String, List<String>>();
        Map<String, List<Entry>> newByProject = new HashMap<String, List<Entry>>();
        for (Map.Entry<String, String[]> b : base.entrySet()) {
            if (b.getValue()[1] != null) baseByProject.computeIfAbsent(b.getValue()[1], k -> new ArrayList<String>()).add(b.getKey());
        }
        for (Entry e : plan.entries.values()) {
            if (e.project != null) newByProject.computeIfAbsent(e.project, k -> new ArrayList<Entry>()).add(e);
        }
        for (Map.Entry<String, List<Entry>> np : newByProject.entrySet()) {
            String project = np.getKey();
            List<String> olds = baseByProject.get(project);
            if (np.getValue().size() != 1) continue;
            Entry t = np.getValue().get(0);
            String own = ModrinthBrowse.recordedFile(modsDir, project);
            String ownPath = own != null ? "mods/" + own : null;
            boolean ownHere = ownPath != null && !base.containsKey(ownPath) && !ownPath.equals(t.path) && state(content, ownPath) != null;
            if (olds == null) {
                // новий мод модпака, а гравець уже поставив його сам
                if (ownHere) {
                    plan.changes.add(new Change(Change.Type.OWN_VERSION, ownPath, t.path, "1".equals(state(content, ownPath)[1])));
                    handled.add(t.path);
                }
                continue;
            }
            if (olds.size() != 1 || olds.get(0).equals(t.path)) continue; // та сама назва: нижче за шляхом
            String b = olds.get(0);
            String[] cur = state(content, b);
            handled.add(b);
            handled.add(t.path);
            if (cur == null) {
                if (ownHere) {
                    plan.changes.add(new Change(Change.Type.OWN_VERSION, ownPath, t.path, "1".equals(state(content, ownPath)[1])));
                } else {
                    plan.changes.add(new Change(Change.Type.DELETED_BY_YOU, b, t.path, false));
                }
            } else if (cur[0].equalsIgnoreCase(base.get(b)[0])) {
                plan.changes.add(new Change(Change.Type.UPDATE, b, t.path, "1".equals(cur[1])));
            } else {
                plan.changes.add(new Change(Change.Type.CHANGED_BY_YOU, b, t.path, "1".equals(cur[1])));
            }
        }
        // 2) решта за шляхом
        Set<String> all = new java.util.TreeSet<String>(base.keySet());
        all.addAll(plan.entries.keySet());
        for (String p : all) {
            if (handled.contains(p)) continue;
            String[] b = base.get(p);
            Entry t = plan.entries.get(p);
            String[] cur = state(content, p);
            boolean disabled = cur != null && "1".equals(cur[1]);
            if (b != null && t != null) {
                if (b[0].equalsIgnoreCase(t.sha1)) continue; // модпак файл не міняв
                if (protectedPath(p)) continue;
                if (cur == null) plan.changes.add(new Change(Change.Type.DELETED_BY_YOU, p, p, false));
                else if (cur[0].equalsIgnoreCase(t.sha1)) continue;
                else if (cur[0].equalsIgnoreCase(b[0])) plan.changes.add(new Change(Change.Type.UPDATE, p, p, disabled));
                else plan.changes.add(new Change(Change.Type.CHANGED_BY_YOU, p, p, disabled));
            } else if (b != null) {
                if (cur == null || protectedPath(p)) continue;
                if (cur[0].equalsIgnoreCase(b[0])) plan.changes.add(new Change(Change.Type.REMOVE, p, null, disabled));
                else plan.changes.add(new Change(Change.Type.CHANGED_BY_YOU, p, null, disabled));
            } else {
                if (cur == null) plan.changes.add(new Change(Change.Type.ADD, p, p, false));
                else if (!cur[0].equalsIgnoreCase(t.sha1) && !protectedPath(p)) plan.changes.add(new Change(Change.Type.CHANGED_BY_YOU, p, p, disabled));
            }
        }
        // 19.12.2026 (гаммер, FTB Continuum 2: «особливо зверни увагу шоб оновлення конфігів підтягувало, це ж основа
        // апдейту»): «змінене тобою» найчастіше переписала гра. Моди при першому запуску дописують у свої конфіги коментарі
        // та нові ключі, Modern Industrialization щозапуску генерує тисячі файлів, і в оновленні 1.0.3 -> 1.2.0 через це за
        // замовчуванням залишались старі конфіги, квести та скрипти. Тепер за замовчуванням береться версія модпака (стара
        // йде в резервну копію, «Повернути попередню версію» її поверне), а твоєю залишаються лише особисті налаштування і
        // твої версії модів
        for (Change c : plan.changes) {
            if (c.type == Change.Type.CHANGED_BY_YOU && !personal(c.path)) c.takePack = true;
        }
    }

    /**
     * 19.12.2026: файл, який гравець змінює свідомо і який оновлення модпака за замовчуванням не чіпає: файли в корені теки
     * гри (options.txt, servers.dat), моди, мітки та карти мінікарт, закладки JEI, схеми.
     */
    static boolean personal(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.indexOf('/') < 0) return true;
        return p.startsWith("mods/") || p.startsWith("journeymap/") || p.startsWith("xaero/") || p.startsWith("xaeroworldmap/")
                || p.startsWith("xaerowaypoints/") || p.startsWith("local/") || p.startsWith("schematics/")
                || p.equals("config/jei/bookmarks.ini");
    }

    /** 19.12.2026: збірка з mrpack.json без проєкту (імпортована з файлу), яку ще можна спробувати впізнати. */
    public static boolean needsIdentify(Instance instance) {
        if (instance == null || !instance.isMrpack() || !instance.isLocal() || instance.getDir() == null) return false;
        JsonNode info = MrpackPacks.info(instance);
        return info != null && !HubPack.is(info) && !HostPack.is(info) && !info.hasNonNull("projectId") && info.hasNonNull("mc") && !info.path("name").asText("").trim().isEmpty();
    }

    /**
     * 19.12.2026 (гаммер, Сергій: FTB Continuum 2 з 11.12, «лаунчер не шарить шо збірку треба оновити»). Збірка,
     * імпортована з файлу (zip CurseForge чи .mrpack), не знає свого проєкту, і оновлень для неї не шукали зовсім. Шукаємо
     * модпак за назвою на його сайті і приймаємо лише точний збіг назви та версії (номер, гра, модлоадер): тоді в
     * mrpack.json пишуться projectId і id версії. Дата mrpack.json зберігається (від неї рахується «опубліковано
     * пізніше»). Відбитком файлу CurseForge архіви модпаків не впізнає (перевірено 19.12: 0 збігів для двох версій
     * Continuum 2), а сам архів після імпорту вже не лежить. Мережа: викликати не з потоку інтерфейсу.
     */
    public static boolean identify(Instance instance) {
        if (!needsIdentify(instance)) return false;
        try {
            JsonNode info = MrpackPacks.info(instance);
            // 19.12.2026 (Сергій «з курса»): збірка, перенесена з іншого лаунчера до 1.46, без номерів модпака. Тека того
            // лаунчера ще знає, з якого модпака і версії її поставлено (minecraftinstance.json, instance.cfg, profile.json).
            String from = info.path("importedPath").asText("");
            if (!from.isEmpty()) {
                String[] ref = com.gummer.launcher.manage.LauncherImport.packRef(new File(from));
                if (ref != null) {
                    File f = new File(instance.getDir(), MrpackPacks.INFO);
                    long at = f.lastModified();
                    ObjectNode o = (ObjectNode) MAPPER.readTree(f);
                    com.gummer.launcher.manage.LauncherImport.putPack(o, ref);
                    MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, o);
                    if (at > 0) f.setLastModified(at);
                    MrpackPacks.forgetInfo(instance.getDir());
                    forget(instance);
                    log.info("Identified modpack " + instance.getName() + " from " + info.path("importedFrom").asText("?") + " as "
                            + ref[1] + " version " + ref[3] + " (" + ref[2] + ")");
                    return true;
                }
            }
            String name = info.path("name").asText("").trim();
            String mc = info.path("mc").asText(null);
            String loader = info.path("loader").asText("");
            String number = info.path("versionNumber").asText(info.path("versionId").asText("")).trim();
            if (number.isEmpty() || loader.isEmpty() || "vanilla".equals(loader)) return false;
            boolean curse = isCurse(info);
            Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
            if (curse && l == null) return false;
            ModrinthBrowse.Page page = curse
                    ? com.gummer.launcher.curseforge.CurseBrowse.search(l, name, mc, null, null, com.gummer.launcher.curseforge.CurseBrowse.Sort.BEST, 0)
                    : ModrinthBrowse.search(ModrinthBrowse.Kind.MODPACK, name, mc, null, 0);
            for (ModrinthBrowse.Hit h : page.hits) {
                if (h.title == null || !h.title.trim().equalsIgnoreCase(name)) continue;
                List<ModrinthBrowse.PackVersion> vs = curse ? com.gummer.launcher.curseforge.CurseBrowse.versions(l, h) : ModrinthBrowse.modpackVersions(h.id);
                for (ModrinthBrowse.PackVersion v : vs) {
                    if (!number.equals(v.number) || !loader.equals(v.loader()) || !v.games.contains(mc)) continue;
                    File f = new File(instance.getDir(), MrpackPacks.INFO);
                    long at = f.lastModified();
                    ObjectNode o = (ObjectNode) MAPPER.readTree(f);
                    o.put("projectId", h.id);
                    o.put(curse ? "cfFileId" : "mrVersionId", v.id);
                    if (!o.hasNonNull("versionNumber")) o.put("versionNumber", v.number);
                    MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, o);
                    if (at > 0) f.setLastModified(at);
                    MrpackPacks.forgetInfo(instance.getDir());
                    forget(instance);
                    log.info("Identified imported modpack " + instance.getName() + " as " + h.id + " version " + v.number + " (" + v.id + ")");
                    return true;
                }
            }
            log.info("Imported modpack " + instance.getName() + " (" + name + " " + number + ") not found on " + (curse ? "CurseForge" : "Modrinth"));
        } catch (Exception e) {
            log.log(Level.FINE, "Could not identify modpack " + instance.getName(), e);
        }
        return false;
    }

    private static void planReset(Plan plan, File content) throws IOException {
        for (Entry t : plan.entries.values()) {
            String p = t.path;
            if (protectedPath(p)) continue;
            String[] cur = state(content, p);
            if (cur == null) {
                plan.changes.add(new Change(Change.Type.ADD, p, p, false));
            } else if (!cur[0].equalsIgnoreCase(t.sha1)) {
                Change c = new Change(Change.Type.CHANGED_BY_YOU, p, p, false);
                c.takePack = true;
                plan.changes.add(c);
            } else if ("1".equals(cur[1])) {
                plan.changes.add(new Change(Change.Type.UPDATE, p, p, false)); // вимкнений мод модпака: знову увімкнений
            }
        }
        File[] mods = new File(content, "mods").listFiles();
        if (mods == null) return;
        Set<String> seen = new HashSet<String>();
        String off = com.gummer.launcher.manage.InstanceMods.DISABLED;
        for (File f : mods) {
            if (!f.isFile()) continue;
            String name = f.getName();
            if (name.endsWith(off)) name = name.substring(0, name.length() - off.length());
            String p = "mods/" + name;
            if (plan.entries.containsKey(p) || !seen.add(p)) continue;
            plan.changes.add(new Change(Change.Type.REMOVE, p, null, f.getName().endsWith(off)));
        }
    }

    // ---------------------------------------------------------------- застосування

    /** Які файли треба завантажити. */
    private static List<Change> writes(Plan plan) {
        List<Change> writes = new ArrayList<Change>();
        for (Change c : plan.changes) {
            boolean write = c.type == Change.Type.UPDATE || c.type == Change.Type.ADD || c.isConflict() && c.takePack && c.newPath != null;
            if (write) writes.add(c);
        }
        return writes;
    }

    /** Застосувати план (у фоні). Повертає назву збірки. Помилка посередині: усе повертається з резервної копії. */
    public String apply(Plan plan) throws Exception {
        File dir = instance.getDir();
        File content = new File(dir, "minecraft");
        File tmp = new File(dir, TMP);
        deleteTree(tmp);
        tmp.mkdirs();
        try {
            // 1. нові файли: спершу всі на диск поруч і звірити, нічого в збірці ще не змінено
            fetch(plan, writes(plan), tmp);
            for (java.util.Iterator<Change> it = plan.changes.iterator(); it.hasNext(); ) {
                Change c = it.next(); // 26.12.2026: файл з переліку модпака гравець не завантажив, решта оновлюється
                Entry e = c.newPath == null ? null : plan.entries.get(c.newPath);
                if (e == null || !e.extra || !writes(plan).contains(c) || MrpackPacks.safe(tmp, c.newPath).isFile()) continue;
                it.remove();
                plan.entries.remove(c.newPath);
            }
            final boolean host = HostPack.is(MrpackPacks.info(instance));
            if (host) HostPack.doubles(plan, tmp, content);
            Set<String> chosen = host ? null : com.gummer.launcher.manage.PackDeps.chosen(instance);

            // 2. резервна копія попереднього стану
            status = SharedLocale.tr("mrpack.update.status.apply");
            progress = -1;
            File backup = new File(dir, BACKUP);
            deleteTree(backup);
            File backupFiles = new File(backup, "files");
            backupFiles.mkdirs();
            for (String meta : new String[]{MrpackPacks.INFO, MrpackPacks.FILES}) {
                File m = new File(dir, meta);
                if (m.isFile()) Files.copy(m.toPath(), new File(backup, meta).toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            ObjectNode journal = MAPPER.createObjectNode();
            journal.put("from", plan.fromNumber);
            journal.put("to", plan.target.number);
            journal.put("at", System.currentTimeMillis());
            ArrayNode added = journal.putArray("added");
            ArrayNode moved = journal.putArray("backedUp");
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(backup, "backup.json"), journal);

            try {
                // 3. зміни
                for (Change c : plan.changes) {
                    boolean take = c.type == Change.Type.UPDATE || c.type == Change.Type.REMOVE || c.isConflict() && c.takePack;
                    if (c.type == Change.Type.ADD) {
                        place(tmp, c.newPath, content, c.newPath, false, added);
                        continue;
                    }
                    if (!take) continue;
                    // старий файл (увімкнений чи вимкнений) у резервну копію
                    String[] cur = state(content, c.path);
                    if (cur != null) {
                        String actual = "1".equals(cur[1]) ? c.path + com.gummer.launcher.manage.InstanceMods.DISABLED : c.path;
                        File from = new File(content, actual);
                        File to = MrpackPacks.safe(backupFiles, actual);
                        to.getParentFile().mkdirs();
                        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
                        moved.add(actual);
                    }
                    if (c.newPath != null) place(tmp, c.newPath, content, c.newPath, c.disabled, added);
                }

                // 4. нові mrpack.json і mrpack-files.json
                writeInfo(plan);
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(backup, "backup.json"), journal);
            } catch (Exception e) {
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(backup, "backup.json"), journal);
                log.log(Level.WARNING, "Modpack update failed half-way, restoring " + instance.getName(), e);
                try {
                    restore(instance);
                } catch (Exception r) {
                    log.log(Level.SEVERE, "Restore after a failed update also failed: " + instance.getName(), r);
                }
                throw e;
            }
            forget(instance);
            log.info("Modpack " + instance.getName() + " updated " + plan.fromNumber + " -> " + plan.target.number + ": "
                    + plan.count(Change.Type.UPDATE) + " updated, " + plan.count(Change.Type.ADD) + " added, "
                    + plan.count(Change.Type.REMOVE) + " removed, " + plan.conflicts().size() + " kept or chosen");
            if (chosen != null) fillDeps(chosen, added, journal, new File(backup, "backup.json"));
            return instance.getName();
        } finally {
            deleteTree(tmp);
            plan.discard();
        }
    }

    /**
     * 26.12.2026: нова версія модпака теж може вимагати мод, якого в ній немає ({@link com.gummer.launcher.manage.PackDeps}).
     * Збірку вже оновлено, тож скасування чи помилка тут оновлення не псує. Докачане йде в журнал: «Повернути попередню
     * версію» його прибере.
     */
    private void fillDeps(Set<String> chosen, ArrayNode added, ObjectNode journal, File file) throws IOException {
        List<String> got;
        try {
            got = com.gummer.launcher.manage.PackDeps.fill(instance, chosen, s -> status = s);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        if (got.isEmpty()) return;
        for (String n : got) added.add("mods/" + n);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(file, journal);
    }

    /**
     * 26.12.2026: моди з сервера ГК хоста у збірку його власника. Це його власна збірка, а не копія серверної, тому береться лише
     * назване, а попередня версія мода йде туди ж, куди і після звичайного оновлення
     * ({@link com.gummer.launcher.manage.ModRollback}).
     *
     * @param want    назва файлу на сервері і його sha1
     * @param replace назва файлу на сервері і файл збірки, замість якого він буде
     * @param trust   гравець погодився на моди, яких немає на сайтах; викликається з цього ж потоку
     */
    public void take(String code, Map<String, String> want, Map<String, File> replace,
                     java.util.function.Predicate<com.gummer.launcher.account.FriendPackCheck.Report> trust) throws Exception {
        File tmp = new File(instance.getDir(), TMP);
        deleteTree(tmp);
        tmp.mkdirs();
        Plan plan = new Plan();
        try {
            status = SharedLocale.tr("mrpack.update.status.compare");
            plan.packFile = HostPack.download(code, launcher.getTemporaryDir(), plan, got -> { });
            try (ZipFile zip = com.gummer.launcher.manage.WorldImport.open(plan.packFile)) {
                plan.index = readIndex(zip);
                readOurCurse(zip, plan.entries);
                readEntries(zip, plan.index, plan.entries);
            }
            // на CurseForge файл може зватись інакше, ніж на сервері, тому шукаємо і за сумою
            Map<String, String> names = new HashMap<String, String>();
            for (Map.Entry<String, String> w : want.entrySet()) names.put(w.getValue(), w.getKey());
            Map<Change, String> todo = new LinkedHashMap<Change, String>();
            for (Entry e : plan.entries.values()) {
                if (!e.path.startsWith("mods/")) continue;
                String file = e.path.substring(5), name = want.containsKey(file) ? file : names.get(e.sha1.toLowerCase(Locale.ROOT));
                if (name != null && !todo.containsValue(name)) todo.put(new Change(Change.Type.ADD, e.path, e.path, false), name);
            }
            if (todo.size() < want.size()) throw new IOException("Not in the server pack: " + want.keySet() + ", found " + todo.values());
            List<Change> writes = new ArrayList<Change>(todo.keySet());
            HostPack.onlyNew(plan, writes);
            if (plan.report.doubtful() && !trust.test(plan.report)) throw new java.util.concurrent.CancellationException();
            fetch(plan, writes, tmp);
            File mods = com.gummer.launcher.manage.InstanceMods.modsDir(instance);
            mods.mkdirs();
            for (Map.Entry<Change, String> t : todo.entrySet()) {
                File from = MrpackPacks.safe(tmp, t.getKey().newPath), to = MrpackPacks.safe(mods, t.getValue()), old = replace.get(t.getValue());
                if (to.exists() && !com.gummer.launcher.manage.ModRollback.keep(to, to.getName(), null, null)) throw new IOException("In use: " + to.getName());
                Files.move(from.toPath(), to.toPath());
                if (old != null && !old.equals(to) && old.isFile()) com.gummer.launcher.manage.ModRollback.replace(old, to, null, null);
            }
            log.info("Server mods for " + instance.getName() + ": " + todo.values());
        } finally {
            deleteTree(tmp);
            plan.discard();
        }
    }

    /** Покласти файл з тимчасової теки на місце (вимкнений лишається вимкненим), записати в журнал доданих. */
    private static void place(File tmp, String path, File content, String target, boolean disabled, ArrayNode added) throws IOException {
        File from = MrpackPacks.safe(tmp, path);
        String name = disabled ? target + com.gummer.launcher.manage.InstanceMods.DISABLED : target;
        File to = MrpackPacks.safe(content, name);
        to.getParentFile().mkdirs();
        if (to.exists()) {
            // такий файл уже лежить (наприклад, гравець поклав той самий): лишаємо його
            return;
        }
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        added.add(name);
    }

    /** Завантажити (6 одночасно) або дістати з архіву потрібні файли, звірити хеші. */
    private void fetch(final Plan plan, List<Change> writes, final File tmp) throws Exception {
        final List<Entry> todo = new ArrayList<Entry>();
        for (Change c : writes) {
            Entry e = plan.entries.get(c.newPath);
            if (e != null && !todo.contains(e)) todo.add(e);
        }
        // 09.12.2026: файли CurseForge, заборонені автором для лаунчерів: точна копія з Modrinth за sha1, «Завантаження»
        // чи вікно «Скачай з CurseForge», як при встановленні. Чого гравець так і не скачав, оновлення не почнеться
        List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked = new ArrayList<com.gummer.launcher.curseforge.CurseForge.Blocked>();
        for (java.util.Iterator<Entry> it = todo.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (e.cf == null || !e.urls.isEmpty()) continue;
            File target = MrpackPacks.safe(tmp, e.path);
            target.getParentFile().mkdirs();
            blocked.add(new com.gummer.launcher.curseforge.CurseForge.Blocked(e.cf, target));
            it.remove();
        }
        byHand(blocked, plan);
        // 25.12.2026 (тікет #669): файли, які автор прибрав з CurseForge: той самий шлях, що й заборонені
        final List<com.gummer.launcher.curseforge.CurseForge.Blocked> gone = java.util.Collections.synchronizedList(new ArrayList<com.gummer.launcher.curseforge.CurseForge.Blocked>());
        // 29.12.2026, як в імпорті: файл, якого не віддала адреса з модпака, з CurseForge за sha1; лише з сайту: одним вікном
        final com.gummer.launcher.curseforge.CurseBrowse.SiteLater later = new com.gummer.launcher.curseforge.CurseBrowse.SiteLater();
        final java.util.Map<String, Entry> waiting = new java.util.concurrent.ConcurrentHashMap<String, Entry>();
        final String mc = plan.index == null ? null : plan.index.path("dependencies").path("minecraft").asText(null);
        final int total = todo.size();
        final java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
        status = SharedLocale.tr("mrpack.update.status.files", 0, total);
        progress = 0;
        try (final ZipFile zip = com.gummer.launcher.manage.WorldImport.open(plan.packFile)) { // тікет #470: не UTF-8
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(16, // 24.11.2026: 6 -> 16, як HttpDownloader
                     r -> {
                Thread t = new Thread(r, "mrpack-update");
                t.setDaemon(true);
                return t;
            });
            try {
                List<java.util.concurrent.Future<?>> jobs = new ArrayList<java.util.concurrent.Future<?>>();
                for (final Entry e : todo) {
                    jobs.add(pool.submit(() -> {
                        byte[] data;
                        if (e.zipName != null) {
                            try (InputStream in = zip.getInputStream(zip.getEntry(e.zipName))) {
                                data = com.google.common.io.ByteStreams.toByteArray(in);
                            }
                        } else {
                            data = null;
                            IOException last = null;
                            for (String u : e.urls) {
                                URL url = new URL(u);
                                List<String> hosts = e.cf != null ? com.gummer.launcher.curseforge.CurseForge.HOSTS : MrpackPacks.HOSTS;
                                if (!"https".equals(url.getProtocol()) || !hosts.contains(url.getHost().toLowerCase(Locale.ROOT))) {
                                    last = new IOException("Download host not allowed by the .mrpack format: " + url.getHost());
                                    continue;
                                }
                                try {
                                    byte[] got = MrpackPacks.fetch(url, null); // 24.11.2026: з повторами
                                    MrpackPacks.check(e.path, got, "SHA-512", e.sha512);
                                    MrpackPacks.check(e.path, got, "SHA-1", e.sha1);
                                    data = got;
                                    break;
                                } catch (IOException ex) {
                                    last = ex;
                                }
                            }
                            if (data == null && e.cf != null && last != null && com.gummer.launcher.curseforge.CurseForge.gone(last)) {
                                File target = MrpackPacks.safe(tmp, e.path);
                                target.getParentFile().mkdirs();
                                com.gummer.launcher.curseforge.CurseForge.Blocked b = new com.gummer.launcher.curseforge.CurseForge.Blocked(e.cf, target);
                                b.gone = true;
                                gone.add(b);
                                return null;
                            }
                            if (data == null) data = otherSite(e, mc, MrpackPacks.safe(tmp, e.path).getParentFile(), later);
                            if (data == null && later.has(e.sha1)) {
                                waiting.put(e.sha1.toLowerCase(Locale.ROOT), e);
                                return null;
                            }
                            if (data == null) throw last != null ? last : new IOException("No download for " + e.path);
                            MrpackPacks.check(e.path, data, "SHA-512", e.sha512);
                            if (e.cf != null && (e.sha1 == null || e.sha1.isEmpty()) && e.cf.length > 0 && data.length != e.cf.length) {
                                throw new IOException(e.path + ": size does not match"); // CurseForge буває без sha1
                            }
                        }
                        MrpackPacks.check(e.path, data, "SHA-1", e.sha1);
                        File target = MrpackPacks.safe(tmp, e.path);
                        target.getParentFile().mkdirs();
                        Files.write(target.toPath(), data);
                        int n = done.incrementAndGet();
                        status = SharedLocale.tr("mrpack.update.status.files", n, total) + "\n" + e.path;
                        progress = (double) n / Math.max(1, total);
                        return null;
                    }));
                }
                for (java.util.concurrent.Future<?> j : jobs) {
                    try {
                        j.get();
                    } catch (java.util.concurrent.ExecutionException ex) {
                        Throwable c = ex.getCause();
                        if (c instanceof Exception) throw (Exception) c;
                        throw new IOException(c);
                    }
                }
            } finally {
                pool.shutdownNow();
            }
        }
        byHand(gone, plan);
        if (waiting.isEmpty()) return;
        JsonNode info = MrpackPacks.info(instance);
        Map<String, File> got = later.resolve(tmp, info != null ? info.path("name").asText("") : "");
        List<String> left = new ArrayList<String>();
        for (Map.Entry<String, Entry> w : waiting.entrySet()) {
            File f = got.get(w.getKey());
            if (f != null) Files.move(f.toPath(), MrpackPacks.safe(tmp, w.getValue().path).toPath(), StandardCopyOption.REPLACE_EXISTING);
            else if (!w.getValue().extra) left.add(w.getValue().path);
        }
        if (!left.isEmpty()) throw new IOException(CF_MISSING + String.join(", ", left));
    }

    /** Той самий файл (sha1) з другого сайту: для файлу CurseForge копія з Modrinth, для решти CurseForge. Немає: null. */
    private static byte[] otherSite(Entry e, String mc, File dir, com.gummer.launcher.curseforge.CurseBrowse.SiteLater later)
            throws IOException, InterruptedException {
        if (e.sha1 == null || e.sha1.isEmpty()) return null;
        if (e.cf != null) {
            com.gummer.launcher.curseforge.CurseForge.ModrinthCopy copy = com.gummer.launcher.curseforge.CurseForge
                    .modrinthCopies(java.util.Collections.singletonList(e.sha1)).get(e.sha1.toLowerCase(Locale.ROOT));
            return copy == null ? null : MrpackPacks.fetch(new URL(copy.url), null);
        }
        dir.mkdirs();
        File part = com.gummer.launcher.curseforge.CurseBrowse.fetchBySha1(0, e.sha1, e.path, mc, dir, null, later);
        if (part == null) return null;
        try {
            return Files.readAllBytes(part.toPath());
        } finally {
            if (!part.delete()) part.deleteOnExit();
        }
    }

    /** Файли, яких CurseForge лаунчеру не дає: копія з Modrinth, «Завантаження», вікно. Не всі знайдено: оновлення не буде. */
    private void byHand(List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked, Plan plan) throws IOException, InterruptedException {
        if (blocked.isEmpty()) return;
        JsonNode info = MrpackPacks.info(instance);
        download.cfBlocked(info != null ? info.path("name").asText("CurseForge") : "CurseForge", blocked);
        List<String> left = new ArrayList<String>();
        for (com.gummer.launcher.curseforge.CurseForge.Blocked b : blocked) {
            Entry e = plan.entries.get(b.file.folder() + "/" + b.file.fileName);
            if (!b.isDone() && (e == null || !e.extra)) left.add(b.file.title());
        }
        if (!left.isEmpty()) throw new IOException(CF_MISSING + String.join(", ", left));
    }

    private void writeInfo(Plan plan) throws IOException {
        File dir = instance.getDir();
        JsonNode old = MrpackPacks.info(instance);
        ObjectNode info = old instanceof ObjectNode ? ((ObjectNode) old).deepCopy() : MAPPER.createObjectNode();
        JsonNode deps = plan.index.path("dependencies");
        String mc = deps.path("minecraft").asText();
        String[][] known = {{"fabric-loader", "fabric"}, {"quilt-loader", "quilt"}, {"forge", "forge"}, {"neoforge", "neoforge"}};
        for (String[] k : known) {
            if (!deps.has(k[0])) continue;
            String lv = deps.path(k[0]).asText();
            if (!lv.matches("[0-9A-Za-z.+_-]+")) throw new IOException("Bad loader version " + lv);
            if ("forge".equals(k[1]) && !lv.startsWith(mc + "-")) lv = mc + "-" + lv;
            info.put("loader", k[1]);
            info.put("loaderVersion", lv);
        }
        info.put("versionId", plan.index.path("versionId").asText(""));
        if (HubPack.is(old)) {
            HubPack.write(info, old.path(HubPack.ID).asText(""), Integer.parseInt(plan.target.id), null);
            info.remove("missing");
        } else if (HostPack.is(old)) {
            HostPack.write(info, old.path(HostPack.ID).asText(), old.path(HostPack.CODE).asText(), Integer.parseInt(plan.target.id));
            info.remove("missing");
        } else if (isCurse(old)) {
            info.put("cfFileId", plan.target.id);   // 09.12.2026: збірка CurseForge
            info.remove("missing");                 // цього разу все потрібне скачано (інакше оновлення не почалось би)
        } else {
            info.put("mrVersionId", plan.target.id);
        }
        info.put("versionNumber", plan.target.number);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, MrpackPacks.INFO), info);
        MrpackPacks.forgetInfo(dir);
        ObjectNode files = MAPPER.createObjectNode();
        ObjectNode map = files.putObject("files");
        for (Entry e : plan.entries.values()) {
            ObjectNode o = map.putObject(e.path);
            o.put("sha1", e.sha1);
            if (e.project != null) o.put("project", e.project);
            if (e.cf != null) o.put("curseforge", e.cf.modId);
        }
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, MrpackPacks.FILES), files);
    }

    // ---------------------------------------------------------------- відкат

    /** Версія, до якої можна повернутись (з {@value #BACKUP}), або null. */
    public static String backupVersion(Instance instance) {
        File j = new File(new File(instance.getDir(), BACKUP), "backup.json");
        if (!j.isFile()) return null;
        try {
            return MAPPER.readTree(j).path("from").asText(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** Повернути збірку до стану перед останнім оновленням. */
    public static void restore(Instance instance) throws IOException {
        File dir = instance.getDir();
        File content = new File(dir, "minecraft");
        File backup = new File(dir, BACKUP);
        JsonNode journal = MAPPER.readTree(new File(backup, "backup.json"));
        for (JsonNode a : journal.path("added")) {
            File f = MrpackPacks.safe(content, a.asText());
            Files.deleteIfExists(f.toPath());
        }
        File files = new File(backup, "files");
        for (JsonNode b : journal.path("backedUp")) {
            File from = MrpackPacks.safe(files, b.asText());
            if (!from.isFile()) continue;
            File to = MrpackPacks.safe(content, b.asText());
            to.getParentFile().mkdirs();
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        for (String meta : new String[]{MrpackPacks.INFO, MrpackPacks.FILES}) {
            File m = new File(backup, meta);
            if (m.isFile()) Files.copy(m.toPath(), new File(dir, meta).toPath(), StandardCopyOption.REPLACE_EXISTING);
            else if (meta.equals(MrpackPacks.FILES)) Files.deleteIfExists(new File(dir, meta).toPath());
        }
        deleteTree(backup);
        MrpackPacks.forgetInfo(dir);
        forget(instance);
        log.info("Modpack " + instance.getName() + " restored to " + journal.path("from").asText("?"));
    }

    // ---------------------------------------------------------------- дрібне

    static String sha1(InputStream in) throws IOException {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    static String sha1(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return sha1(in);
        }
    }

    static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    /** Шляхи модів модпака (малими літерами, «mods/x.jar»), щоб не пропонувати їх як свої моди гравця. */
    public static Set<String> packPaths(Instance instance) {
        Set<String> out = new HashSet<String>();
        File f = new File(instance.getDir(), MrpackPacks.FILES);
        if (!f.isFile()) return out;
        try {
            java.util.Iterator<String> it = MAPPER.readTree(f).path("files").fieldNames();
            while (it.hasNext()) out.add(it.next().toLowerCase(Locale.ROOT));
        } catch (IOException ignored) {
            // як без журналу
        }
        return out;
    }

    @Override
    public double getProgress() {
        return downloading ? download.getProgress() : progress;
    }

    @Override
    public String getStatus() {
        if (downloading) {
            String d = download.getStatus();
            return d == null || d.isEmpty() ? status : status + "\n" + d;
        }
        return status;
    }

    /** Для тестів і вікна: список змін у зрозумілому порядку (конфлікти перші). */
    public static List<Change> sorted(Plan plan) {
        List<Change> out = new ArrayList<Change>(plan.changes);
        Collections.sort(out, (a, b) -> a.type.ordinal() != b.type.ordinal() ? b.type.ordinal() - a.type.ordinal() : a.path.compareTo(b.path));
        return out;
    }
}
