package com.gummer.launcher.account;

import com.gummer.launcher.manage.InstanceMods;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * 03.12.2026 (власник: «мене вем запросив зі збіркою з якою я його запрошував, і в мене її скачує ше раз», потім
 * «1 запросив 2, 2 запросив 3, а коли 1 запросить 3?», «2 просто експортує збірку 3»): номер збірки і відбиток її модів.
 *
 * <ul>
 * <li><b>Номер</b> ({@value #FILE} у теці збірки, 32 hex): з'являється, коли збірку вперше шлють другові чи
 *     експортують, і їде з нею далі: у запрошенні ({@code pack_id}, {@link #packId}) і всередині файлу експорту
 *     ({@value #ZIP_ENTRY}, {@code MrpackExport} пише, {@code MrpackPacks} при імпорті кладе в нову теку). Усі копії
 *     однієї збірки через будь-скільки друзів і файлів мають той самий номер.</li>
 * <li><b>Відбиток</b>: SHA-1 від відсортованих «ім'я:розмір» увімкнених модів (перші 12 hex). Друг додав чи прибрав
 *     мод: відбиток інший, і збірка з тим самим номером уже не вважається тією самою (інакше гравець зайшов би без
 *     нових модів і сервер друга його не пустив би).</li>
 * </ul>
 * Отримувач бере свою збірку замість завантаження, лише коли збігаються і номер, і відбиток ({@link #find}).
 */
public final class BuildId {

    public static final String FILE = "gummer-build.txt";
    /** Запис у файлі експорту (поза overrides, тож у гру не розпаковується). */
    public static final String ZIP_ENTRY = "gummercraft-build.json";
    private static final Logger log = Logger.getLogger(BuildId.class.getName());
    private static final Map<String, String> FP_CACHE = new ConcurrentHashMap<String, String>();

    private BuildId() {
    }

    public static boolean valid(String id) {
        return id != null && id.matches("[0-9a-f]{32}");
    }

    /** Номер збірки або null (ще не слали і не експортували). */
    public static String of(File instanceDir) {
        if (instanceDir == null) return null;
        File f = new File(instanceDir, FILE);
        if (!f.isFile()) return null;
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
            return valid(s) ? s : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Номер збірки; немає: створює новий. */
    public static synchronized String ensure(File instanceDir) throws IOException {
        String id = of(instanceDir);
        if (id != null) return id;
        id = UUID.randomUUID().toString().replace("-", "");
        set(instanceDir, id);
        return id;
    }

    /** Записати успадкований номер (імпорт файлу, встановлення з запрошення). Неправильний номер ігнорується. */
    public static void set(File instanceDir, String id) throws IOException {
        if (instanceDir == null || !valid(id)) return;
        instanceDir.mkdirs();
        Files.write(new File(instanceDir, FILE).toPath(), id.getBytes(StandardCharsets.UTF_8));
    }

    /** Як {@link #set}, але без помилок (номер не критичний: без нього лише качається ще раз). */
    public static void setQuietly(File instanceDir, String id) {
        try {
            set(instanceDir, id);
        } catch (IOException e) {
            log.info("Could not save the build id in " + instanceDir + ": " + e);
        }
    }

    // ------------------------------------------------------------------ відбиток модів

    /** Відбиток увімкнених модів збірки (12 hex). Порожня тека mods теж має відбиток. */
    public static String fingerprint(Instance instance) {
        File mods = InstanceMods.peekModsDir(instance);
        String key = mods.getPath() + "|" + mods.lastModified();
        String c = FP_CACHE.get(key);
        if (c != null) return c;
        List<String> names = new ArrayList<String>();
        for (File f : InstanceMods.enabledFiles(mods)) names.add(normalName(f.getName()) + ":" + f.length());
        String fp = fingerprint(names);
        FP_CACHE.put(key, fp);
        return fp;
    }

    /** Відбиток з готового переліку «ім'я:розмір» (порядок не важливий). */
    public static String fingerprint(List<String> nameSizes) {
        List<String> s = new ArrayList<String>(nameSizes);
        Collections.sort(s);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            for (String x : s) md.update((x + "\n").getBytes(StandardCharsets.UTF_8));
            byte[] d = md.digest();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) b.append(String.format("%02x", d[i] & 0xff));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Ім'я файлу мода для відбитка: без регістру, «%2B» як «+» (Modrinth інколи віддає ім'я з кодуванням). */
    public static String normalName(String name) {
        return name.toLowerCase(Locale.ROOT).replace("%2b", "+");
    }

    // ------------------------------------------------------------------ запрошення

    /** {@code pack_id} запрошення: «b:номер:відбиток». Старі лаунчери його не читають. */
    public static String packId(String id, String fingerprint) {
        return "b:" + id + ":" + fingerprint;
    }

    /** {номер, відбиток} з {@code pack_id} друга або null (старий лаунчер друга: там ім'я збірки). */
    public static String[] parse(String packId) {
        if (packId == null || !packId.startsWith("b:")) return null;
        String[] p = packId.substring(2).split(":", -1);
        if (p.length < 2 || !valid(p[0]) || !p[1].matches("[0-9a-f]{12}")) return null;
        return new String[]{p[0], p[1]};
    }

    /**
     * Моя встановлена збірка з тим самим номером і тими самими модами або null. Кілька таких: остання запущена з них
     * не важлива, усі однакові, береться перша.
     */
    public static Instance find(Iterable<Instance> all, String id, String fingerprint) {
        if (!valid(id) || fingerprint == null) return null;
        for (Instance in : all) {
            if (!in.isLocal() || !id.equals(of(in.peekDir()))) continue;
            if (fingerprint.equals(fingerprint(in))) return in;
        }
        return null;
    }

    /**
     * 27.12.2026: моя збірка для {@code pack_id} друга або null. Крім того самого номера: пара, яку вже звірено раніше
     * ({@link FriendJoin#rememberSame}), і збірка з тими самими файлами модів під іншим номером (той самий модпак кожен
     * поставив сам). {@code mc} порожня або {@code loader} null: невідомо, тоді збірки без модів не беруться.
     */
    public static Instance match(Iterable<Instance> all, String packId, String mc, String loader) {
        String[] b = parse(packId);
        if (b == null) return null;
        Instance same = find(all, b[0], b[1]);
        if (same != null) return same;
        String[] known = FriendJoin.sameAs(packId);
        boolean sure = mc != null && !mc.isEmpty() && loader != null;
        for (Instance in : all) {
            if (!in.isLocal()) continue;
            if (known != null && in.getName().equals(known[0]) && fingerprint(in).equals(known[1])) return in;
            if (!in.isInstalled() || mc != null && !mc.isEmpty() && !mc.equals(com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(in))) continue;
            if (loader != null && !loader.equals(com.gummer.launcher.manage.SamePack.loaderOf(in))) continue;
            if (b[1].equals(fingerprint(in)) && (sure || !b[1].equals(NO_MODS))) return in;
        }
        return null;
    }

    private static final String NO_MODS = fingerprint(Collections.<String>emptyList());
}
