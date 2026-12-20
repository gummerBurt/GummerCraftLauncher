/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.Instance;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 28.11.2026 (власник: «придумати б щось з бекграундами - вони у всіх модпаків однакові, якщо автор модпаку як в SCP
 * не додав якусь картинку»; вибрано «скріншот + панорама»): фон збірки у «Встановлених», коли свого фону і картинки
 * модпака немає ({@link InstanceArt#background}): останній скріншот гравця з цієї збірки ({@code minecraft/screenshots}),
 * інакше панорама головного меню її версії гри (дві сусідні грані куба поруч, 2048x1024). Панорами беруться з ассетів
 * гри ({@code assets/indexes} -> {@code assets/objects}): у jar версії з 1.6 лише заглушка 1x1.
 *
 * <p>28.11.2026 ~18:40 (власник: «Для першої збірки збс бекграунд дефолтний ... А от якщо їх стає більше, тоді
 * додавати нові, щоб бекграунди не повторювались. Ну і до версії підв'язати»): перша збірка кожного вигляду (ваніль,
 * Fabric, Quilt, Forge, NeoForge) лишається на фоні свого завантажувача, як у «Додати»; кожна наступна бере панораму
 * своєї версії гри, друга збірка тієї ж версії той самий світ під іншим кутом (8 кадрів: пари граней 0-1, 2-3, 1-2,
 * 3-0 і вони ж зі зсувом на пів грані). Чужих версій не бере. Панорами своєї версії на диску немає: індекс і 4 грані
 * докачуються з серверів Mojang з перевіркою sha1 ({@link #ensurePanorama}); не вийшло: фон завантажувача. Розподіл
 * пам'ятається ({@code cache/backgrounds/state.json}), тож фон збірки не стрибає ({@link #assignAll}).</p>
 *
 * <p>28.11.2026 ~18:15 (власник: «коли лаунчер вмикається, на секунду в модпаку показується старий бекграунд»): готовий
 * фон лежить jpg у {@code cache/backgrounds/} і на старті читається одразу (2048x1024 jpg це ~20-40 мс), а у фоні лише
 * перевіряється, чи не з'явився новий скріншот.</p>
 *
 * <p>Читання скріншота, панорами, індексів (до 10 МБ) і докачування лише у фоновому потоці: {@link #of} одразу віддає
 * те, що вже готово (з пам'яті чи з кешу на диску) або null, а коли готове нове, кличе {@code ready} на потоці
 * інтерфейсу.</p>
 */
public final class AutoBackground {

    private static final Logger log = Logger.getLogger(AutoBackground.class.getName());

    /** Як часто дивитись, чи з'явився новий скріншот (повернувся з гри: наступний вибір збірки його покаже). */
    private static final long RECHECK_MS = 10_000;
    /** Скріншот зменшується до цього розміру (фон і так масштабується під вікно). */
    private static final int MAX_W = 1920, MAX_H = 1080;
    private static final String PANORAMA = "minecraft/textures/gui/title/background/panorama_%d.png";
    /**
     * Вигляди панорами: дві сусідні бічні грані куба поруч (4 і 5 це верх і низ). Спершу ті, що не перетинаються
     * (0-1 і 2-3), далі решта, далі ті самі зі зсувом на пів грані (три грані, середина): 8 різних фонів з однієї
     * панорами, щоб і в гравця з однією версією гри фони збірок не повторювались.
     */
    private static final int[][] VIEWS = {{0, 1}, {2, 3}, {1, 2}, {3, 0}, {0, 1, 2}, {2, 3, 0}, {1, 2, 3}, {3, 0, 1}};

    private AutoBackground() {
    }

    private static final class Entry {
        long checkedAt;
        /** звідки картинка: шлях скріншота і час зміни або хеші граней панорами; null, якщо нічого немає */
        String source;
        BufferedImage image;
    }

    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<String, Entry>();
    /** Готові картинки за джерелом, найстаріші витісняються (кожна ~8 МБ). */
    private static final Map<String, BufferedImage> IMAGES = Collections.synchronizedMap(new LinkedHashMap<String, BufferedImage>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
            return size() > 8;
        }
    });
    /** Збірки, для яких фон зараз готується, і кого сповістити, коли буде готовий (розігрів на старті без сповіщення). */
    private static final Map<String, List<Runnable>> PENDING = new ConcurrentHashMap<String, List<Runnable>>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft auto background");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Усі збірки, які бачив лаунчер, за ключем {@link #key}, у порядку списку лаунчера: перша збірка кожного вигляду
     * лишається на звичайному фоні свого завантажувача.
     */
    private static final Map<String, Instance> KNOWN = Collections.synchronizedMap(new LinkedHashMap<String, Instance>());

    private static List<String> knownNames() {
        synchronized (KNOWN) {
            return new ArrayList<String>(KNOWN.keySet());
        }
    }

    /** У state.json: перша збірка свого вигляду, фон завантажувача (як у «Додати»). */
    private static final String DEFAULT = "default";

    /** Збірки, яким підбирається фон: копії, ваніль і завантажувачі, модпаки Modrinth; не StalDayZ і не Main (свої фони). */
    public static boolean applies(Instance instance) {
        return instance != null && instance.peekDir() != null && instance.isInstalled()
                && (InstanceArt.supported(instance) || instance.isMrpack())
                // свій фон гравця: панорама не потрібна і не займає вигляд, потрібний іншим збіркам
                && !(InstanceArt.supported(instance) && InstanceArt.backgroundFile(instance).isFile());
    }

    /** Ключ збірки в розподілі і кеші: назва її теки (тека даних лаунчера може переїхати). */
    private static String key(Instance instance) {
        return instance.peekDir().getName();
    }

    /**
     * Фон для збірки, якщо вже готовий (у пам'яті чи в кеші на диску), інакше null; у фоні підбирається (чи
     * перевіряється, чи не з'явився новий скріншот), і коли картинка для цієї збірки змінилась, {@code ready} кличеться
     * на потоці інтерфейсу.
     *
     * @param assetsDir тека ассетів лаунчера ({@code launcher.getAssets().getDir()})
     */
    public static BufferedImage of(final Instance instance, final File assetsDir, final Runnable ready) {
        if (!applies(instance)) return null;
        final String key = key(instance);
        KNOWN.put(key, instance);
        Entry e = ENTRIES.get(key);
        if (e == null) {
            java.util.concurrent.Future<?> p = PRELOAD.remove(key);
            if (p != null) { // уже читається (preload на старті): дочекатися, а не читати вдруге
                try {
                    p.get();
                } catch (Exception ignored) {
                    // прочитаємо самі нижче
                }
                e = ENTRIES.get(key);
            }
        }
        if (e == null) e = fromDisk(assetsDir, key); // перший вибір за запуск: те, що показували минулого разу
        // 17.12.2026 (тест 1.46, гаммер: після перенесення збірки «на секунду з'явився бекграунд гаммервайбу»): ключ це
        // назва теки, і нова збірка з назвою видаленої (той самий mrpack-26-4) спершу показувала скріншот старої.
        // Скріншот, якого вже немає (чи він інший), не показувати, а підібрати фон заново
        if (e != null && !stillThere(e.source)) {
            ENTRIES.remove(key, e);
            e = null;
        }
        BufferedImage now = e != null ? image(e) : null;
        if (e != null && System.currentTimeMillis() - e.checkedAt < RECHECK_MS) return now;
        synchronized (PENDING) {
            List<Runnable> waiting = PENDING.get(key);
            if (waiting != null) { // уже готується (напр. розігрів): лише дописатись у сповіщення
                if (ready != null) waiting.add(ready);
                return now;
            }
            waiting = new ArrayList<Runnable>();
            if (ready != null) waiting.add(ready);
            PENDING.put(key, waiting);
        }
        final BufferedImage shown = now;
        WORKER.execute(() -> {
            Entry fresh = null;
            try {
                fresh = find(instance, assetsDir, ENTRIES.get(key));
                ENTRIES.put(key, fresh);
            } catch (Throwable t) {
                log.log(Level.FINE, "Auto background for " + instance.getName() + " failed", t);
            } finally {
                List<Runnable> waiting;
                synchronized (PENDING) {
                    waiting = PENDING.remove(key);
                }
                // 17.12.2026: і коли фону немає зовсім (стандартний), а вікно чекає ({@link #preparing}): щоб не чекало марно
                boolean news = fresh != null && (fresh.image != shown || shown == null);
                if (news && waiting != null) for (Runnable w : waiting) SwingUtilities.invokeLater(w);
            }
        });
        return now;
    }

    /**
     * 17.12.2026 (тест 1.46, гаммер: нова збірка «перескакує» через стандартний фон ванілі, а треба «одразу поставити новий»):
     * фон цієї збірки підбирається вперше і ще не готовий. Вікно тоді не міняє фон на стандартний, а чекає (BackgroundHold);
     * коли буде готовий, {@link #of} покличе своє сповіщення.
     */
    public static boolean preparing(Instance instance) {
        if (!applies(instance)) return false;
        String key = key(instance);
        return PENDING.containsKey(key) && !ENTRIES.containsKey(key);
    }

    private static final Map<String, java.util.concurrent.Future<?>> PRELOAD = new ConcurrentHashMap<String, java.util.concurrent.Future<?>>();

    /**
     * 28.11.2026: на старті, ще до вікна, прочитати з кешу на диску фон збірки {@code name} (остання вибрана), щоб
     * перший {@link #of} віддав готове без читання jpg у потоці інтерфейсу. Назва збірки це назва її теки.
     */
    public static void preload(final File assetsDir, final String name) {
        if (assetsDir == null || name == null || name.isEmpty() || ENTRIES.containsKey(name)) return;
        java.util.concurrent.FutureTask<Object> t = new java.util.concurrent.FutureTask<Object>(() -> {
            try {
                if (!ENTRIES.containsKey(name)) fromDisk(assetsDir, name);
            } catch (Throwable x) {
                log.log(Level.FINE, "Background preload of " + name + " failed", x);
            }
            return null;
        });
        if (PRELOAD.putIfAbsent(name, t) != null) return;
        Thread th = new Thread(t, "GummerCraft background preload");
        th.setDaemon(true);
        th.start();
    }

    private static volatile boolean warmed;

    /**
     * Раз за запуск: розподілити фони між усіма збірками і підготувати фони перших 8 у фоні (кеш на 8 картинок, решта
     * підбереться при виборі). Без цього перший вибір збірки показував спершу загальний фон, потім підібраний.
     */
    public static boolean isWarmed() {
        return warmed;
    }

    public static void warmOnce(Iterable<Instance> instances, final File assetsDir) {
        if (warmed) return;
        warmed = true;
        final List<Instance> own = new ArrayList<Instance>();
        for (Instance i : instances) {
            if (applies(i)) KNOWN.put(key(i), i);
            else if (own.size() < 8 && i != null && i.peekDir() != null && i.isInstalled() && InstanceArt.supported(i)) own.add(i);
        }
        WORKER.execute(() -> {
            try {
                assignAll(assetsDir);
            } catch (Throwable t) {
                log.log(Level.FINE, "Auto background assignment failed", t);
            }
            // 28.11.2026: свій фон збірки (copy-background.jpg) теж читається тут, а не при першому виборі в потоці
            // інтерфейсу (проба перемикання: ~30 мс на кожну таку збірку)
            for (Instance i : own) {
                try {
                    InstanceArt.background(i);
                } catch (Throwable t) {
                    log.log(Level.FINE, "Own background of " + i.getName() + " failed", t);
                }
            }
        });
        int n = 0;
        for (Instance i : instances) {
            if (n >= 8) break;
            if (!applies(i)) continue;
            n++;
            // 28.11.2026: у фоновому потоці (of спершу читає jpg з кешу на диску, 20-50 мс на збірку; тут це було в
            // потоці інтерфейсу на першому кадрі)
            final Instance inst = i;
            WORKER.execute(() -> of(inst, assetsDir, null));
        }
    }

    /** Картинка запису: з кешу за джерелом (запис міг пережити витіснення картинки, тоді знову не готова). */
    /** Скріншот джерела ще на місці і той самий (час зміни); панорама й інше: так. */
    static boolean stillThere(String source) {
        if (source == null || !source.startsWith("shot:")) return true;
        int bar = source.lastIndexOf('|');
        if (bar < 0) return false;
        File f = new File(source.substring("shot:".length(), bar));
        try {
            return f.isFile() && f.lastModified() == Long.parseLong(source.substring(bar + 1));
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static BufferedImage image(Entry e) {
        if (e.source == null) return null;
        BufferedImage img = e.image != null ? e.image : IMAGES.get(e.source);
        if (img == null) e.checkedAt = 0; // витіснено: перечитати наступного разу
        return img;
    }

    private static Entry find(Instance instance, File assetsDir, Entry old) {
        Entry e = new Entry();
        e.checkedAt = System.currentTimeMillis();
        String key = key(instance);
        String a = assigned(assetsDir, key);
        if (a == null) { // нова збірка, чи її панорами вже немає: розподілити заново, хто вже має, не міняється
            assignAll(assetsDir);
            a = assigned(assetsDir, key);
        }
        if (a == null || DEFAULT.equals(a)) { // перша свого вигляду (чи панорами своєї версії не дістати): фон завантажувача
            remember(assetsDir, key, null);
            return e;
        }
        File shot = newestScreenshot(instance);
        e.source = shot != null ? "shot:" + shot.getAbsolutePath() + "|" + shot.lastModified() : a;
        if (old != null && e.source.equals(old.source) && old.image != null) {
            // те саме джерело, що й було: той самий об'єкт, щоб of() не кликав ready зайвий раз
            e.image = old.image;
            IMAGES.put(e.source, e.image);
            remember(assetsDir, key, e.source);
            return e;
        }
        BufferedImage img = IMAGES.get(e.source);
        if (img == null) img = readCached(assetsDir, e.source);
        if (img == null) {
            img = shot != null ? readScreenshot(shot) : readPanorama(assetsDir, e.source);
            if (img == null) {
                e.source = null;
                return e;
            }
            writeCached(assetsDir, e.source, img);
        }
        IMAGES.put(e.source, img);
        e.image = img;
        remember(assetsDir, key, e.source);
        return e;
    }

    // ---------------------------------------------------------------- розподіл фонів

    /**
     * 28.11.2026 ~18:40 (власник: «Для першої збірки збс бекграунд дефолтний (той шо мають ваніла фабрік ітд у вкладці
     * "Додати"). А от якщо їх стає більше, тоді додавати нові, щоб бекграунди не повторювались. Ну і до версії
     * підв'язати - бо зараз той осінній ліс тупо на всіх збірках, просто з іншого кута»). Перша збірка кожного вигляду
     * (ваніль, Fabric, Quilt, Forge, NeoForge, як у {@code showPack}) у порядку списку лишається на фоні завантажувача;
     * кожна наступна бере панораму своєї версії гри (першу вільну з 8 кадрів), друга збірка тієї ж версії той самий світ
     * під іншим кутом. Панорами своєї версії немає на диску: докачується з Mojang ({@link #ensurePanorama}), не вийшло
     * (немає мережі, дуже стара версія без панорами): фон завантажувача. Хто вже має кадр, лишає його. Скріншот гравця
     * замінює панораму (не першій збірці). Лише на фоновому потоці.
     */
    static void assignAll(File assetsDir) {
        List<String> names = knownNames();
        Map<String, List<String>> sets = panoramaSets(assetsDir); // id індексу -> кадри своєї панорами
        // панорами своєї версії немає на диску: докачати до блокування стану (мережа; вікно в цей час читає стан)
        Set<String> firstLooks = new HashSet<String>(), tried = new HashSet<String>();
        boolean got = false;
        for (String name : names) {
            Instance i = KNOWN.get(name);
            if (i == null || !applies(i) || firstLooks.add(lookOf(i))) continue;
            String id = indexId(i);
            if (id != null && !sets.containsKey(id) && tried.add(id)) got |= ensurePanorama(assetsDir, i);
        }
        if (got) sets = panoramaSets(assetsDir);
        synchronized (STATE_LOCK) {
            ObjectNode assign = state(assetsDir).with("assign");
            Map<String, Integer> used = new HashMap<String, Integer>();
            Set<String> looks = new HashSet<String>();
            List<String> todo = new ArrayList<String>();
            for (String name : names) {
                Instance i = KNOWN.get(name);
                if (i == null || !applies(i)) { // видалена, не встановлена чи має свій фон: кадр вільний
                    assign.remove(name);
                    continue;
                }
                if (looks.add(lookOf(i))) {
                    assign.put(name, DEFAULT);
                    continue;
                }
                String had = assign.path(name).asText(null);
                List<String> own = sets.get(indexId(i));
                if (had != null && own != null && own.contains(had) && !used.containsKey(had)) {
                    used.put(had, 1);
                } else {
                    todo.add(name);
                }
            }
            // збірки, яких лаунчер більше не бачить, звільняють свої кадри (лише коли список повний: після warmOnce)
            if (warmed) {
                for (Iterator<String> it = assign.fieldNames(); it.hasNext(); ) if (!KNOWN.containsKey(it.next())) it.remove();
            }
            for (String name : todo) {
                Instance i = KNOWN.get(name);
                String id = indexId(i);
                List<String> own = sets.get(id);
                String pick = null;
                if (own != null) {
                    for (String v : own) if (!used.containsKey(v)) { pick = v; break; }
                    if (pick == null) pick = leastUsed(own, used);
                }
                if (pick == null) {
                    assign.put(name, DEFAULT);
                    continue;
                }
                Integer n = used.get(pick);
                used.put(pick, n == null ? 1 : n + 1);
                assign.put(name, pick);
            }
            saveState(assetsDir);
        }
    }

    private static String leastUsed(List<String> views, Map<String, Integer> used) {
        String best = null;
        int bestN = Integer.MAX_VALUE;
        for (String v : views) {
            Integer n = used.get(v);
            int c = n == null ? 0 : n;
            if (c < bestN) { best = v; bestN = c; }
        }
        return best;
    }

    /** Вигляд збірки, як у вікнах лаунчера ({@code showPack}): чий фон завантажувача вона показує. */
    static String lookOf(Instance i) {
        if (i.isVanilla()) return com.gummer.launcher.vanilla.VanillaVersions.GROUP;
        if (i.isFabric()) return com.gummer.launcher.fabric.FabricVersions.GROUP;
        if (i.isQuilt()) return com.gummer.launcher.quilt.QuiltVersions.GROUP;
        if (i.isMrpack()) return String.valueOf(InstanceCopies.sectionOf(i));
        if (i.isForgeLike()) return com.gummer.launcher.forge.ForgeVersions.kindOf(i).group;
        return String.valueOf(i.getName());
    }

    /** Призначене збірці: {@link #DEFAULT}, кадр панорами (файли є) чи null (ще не розподілено або файлів немає). */
    private static String assigned(File assetsDir, String key) {
        synchronized (STATE_LOCK) {
            String s = state(assetsDir).path("assign").path(key).asText(null);
            if (s == null || DEFAULT.equals(s)) return s;
            if (!s.startsWith("pano:")) return null;
            String[] h = s.substring("pano:".length()).split("\\|");
            for (String x : h) if (!"half".equals(x) && !object(assetsDir, x).isFile()) return null;
            return s;
        }
    }

    private static final String MOJANG_RESOURCES = "https://resources.download.minecraft.net/";

    /**
     * Докачати панораму версії збірки, як її качає сама гра: індекс ассетів з {@code version.json} ({@code assetIndex.url},
     * лише сервери Mojang, перевірка sha1) і 4 бічні грані з {@code resources.download.minecraft.net} (перевірка sha1 = ім'я)
     * у теку ассетів лаунчера. Решта ассетів не качається. true: грані є.
     */
    private static boolean ensurePanorama(File assetsDir, Instance instance) {
        try {
            File vj = new File(instance.peekDir(), "version.json");
            if (!vj.isFile() || assetsDir == null) return false;
            JsonNode ai = JSON.readTree(vj).path("assetIndex");
            String id = ai.path("id").asText(""), url = ai.path("url").asText(""), sha1 = ai.path("sha1").asText("");
            if (!id.matches("[A-Za-z0-9._-]+")) return false;
            File index = new File(new File(assetsDir, "indexes"), id + ".json");
            if (!index.isFile()) {
                if (!url.matches("https://(piston-meta|launchermeta)\\.mojang\\.com/.+")) return false;
                byte[] b = download(url);
                if (b == null || !sha1.isEmpty() && !sha1.equalsIgnoreCase(sha1(b))) return false;
                write(index, b);
            }
            JsonNode objects = JSON.readTree(index).path("objects");
            int have = 0;
            for (int f = 0; f < 4; f++) {
                String h = objects.path(String.format(PANORAMA, f)).path("hash").asText("");
                if (!h.matches("[0-9a-f]{40}")) continue;
                File o = object(assetsDir, h);
                if (!o.isFile()) {
                    byte[] b = download(MOJANG_RESOURCES + h.substring(0, 2) + "/" + h);
                    if (b == null || !h.equals(sha1(b))) continue;
                    write(o, b);
                }
                have++;
            }
            log.info("Auto background: panorama of assets " + id + " for " + instance.getName() + ": " + have + " of 4 faces");
            return have >= 2;
        } catch (Exception ex) {
            log.log(Level.INFO, "Auto background: panorama for " + instance.getName() + " not downloaded", ex);
            return false;
        }
    }

    private static byte[] download(String url) {
        try {
            return com.skcraft.launcher.util.HttpRequest.get(new java.net.URL(url)).execute().expectResponseCode(200)
                    .returnContent().asBytes();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ex) {
            log.info("Auto background: " + url + " failed: " + ex);
            return null;
        }
    }

    private static String sha1(byte[] b) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static void write(File f, byte[] b) throws java.io.IOException {
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        java.nio.file.Files.write(tmp.toPath(), b);
        if (!tmp.renameTo(f)) {
            java.nio.file.Files.copy(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            tmp.delete();
        }
    }

    /**
     * Панорами з усіх скачаних індексів ассетів: id індексу -> пари сусідніх граней ({@code pano:хеш|хеш}), лише ті,
     * файли яких є. Однакові панорами різних версій (вона міняється раз на кілька версій) лишаються одним набором.
     */
    private static Map<String, List<String>> panoramaSets(File assetsDir) {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        File[] idx = assetsDir != null ? new File(assetsDir, "indexes").listFiles((d, n) -> n.endsWith(".json")) : null;
        if (idx == null) return out;
        java.util.Arrays.sort(idx, (a, b) -> b.getName().compareTo(a.getName()));
        Map<String, List<String>> byFaces = new HashMap<String, List<String>>();
        for (File f : idx) {
            String id = f.getName().substring(0, f.getName().length() - 5);
            String[] faces = faces(assetsDir, f);
            if (faces == null) continue;
            String sig = String.join(",", faces);
            List<String> pairs = byFaces.get(sig);
            if (pairs == null) {
                pairs = new ArrayList<String>();
                for (int[] v : VIEWS) {
                    StringBuilder sb = new StringBuilder("pano:");
                    boolean ok = true;
                    for (int k = 0; k < v.length; k++) {
                        if (faces[v[k]] == null) ok = false;
                        sb.append(k > 0 ? "|" : "").append(faces[v[k]]);
                    }
                    if (ok) pairs.add(v.length == 3 ? sb.append("|half").toString() : sb.toString());
                }
                if (pairs.isEmpty()) continue;
                byFaces.put(sig, pairs);
            }
            out.put(id, pairs); // кожен id знає свої пари (і спільні з іншими версіями)
        }
        return out; // повтори пар (та сама панорама в кількох версіях) відсіює assignAll
    }

    /** Хеші бічних граней 0-3 панорами в індексі (null, якщо файлу грані немає); null, якщо панорами немає зовсім. */
    private static String[] faces(File assetsDir, File index) {
        String k = index.getName() + "|" + index.lastModified() + "|" + index.length();
        synchronized (STATE_LOCK) {
            JsonNode hit = state(assetsDir).path("indexes").path(k);
            if (hit.isArray()) return toFaces(assetsDir, hit);
        }
        ArrayNode arr = JSON.createArrayNode();
        try {
            JsonNode objects = JSON.readTree(index).path("objects");
            for (int i = 0; i < 4; i++) {
                String h = objects.path(String.format(PANORAMA, i)).path("hash").asText("");
                arr.add(h.matches("[0-9a-f]{40}") ? h : "");
            }
        } catch (Exception ex) {
            log.log(Level.FINE, "Assets index " + index + " unreadable", ex);
            return null;
        }
        synchronized (STATE_LOCK) {
            ObjectNode idx = state(assetsDir).with("indexes");
            for (Iterator<String> it = idx.fieldNames(); it.hasNext(); ) if (it.next().startsWith(index.getName() + "|")) it.remove();
            idx.set(k, arr);
        }
        return toFaces(assetsDir, arr);
    }

    private static String[] toFaces(File assetsDir, JsonNode arr) {
        String[] out = new String[4];
        boolean any = false;
        for (int i = 0; i < 4 && i < arr.size(); i++) {
            String h = arr.get(i).asText("");
            if (!h.isEmpty() && object(assetsDir, h).isFile()) { out[i] = h; any = true; }
        }
        return any ? out : null;
    }

    /** id індексу ассетів версії збірки ({@code version.json}), або null. */
    private static String indexId(Instance instance) {
        try {
            File vj = new File(instance.peekDir(), "version.json");
            if (!vj.isFile()) return null;
            JsonNode v = JSON.readTree(vj);
            String id = v.path("assetIndex").path("id").asText(v.path("assets").asText(""));
            return id.isEmpty() || !id.matches("[A-Za-z0-9._-]+") ? null : id;
        } catch (Exception ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------- стан і кеш на диску

    private static final Object STATE_LOCK = new Object();
    private static final int STATE_VERSION = 2;
    private static ObjectNode state;
    private static File stateDir;

    private static File dir(File assetsDir) {
        return new File(new File(assetsDir.getParentFile(), "cache"), "backgrounds");
    }

    /** {@code cache/backgrounds/state.json}: assign (збірка -> пара граней), shown (збірка -> що показано), indexes. */
    private static ObjectNode state(File assetsDir) {
        File d = dir(assetsDir);
        if (state == null || !d.equals(stateDir)) {
            stateDir = d;
            state = null;
            File f = new File(d, "state.json");
            try {
                if (f.isFile()) {
                    JsonNode n = JSON.readTree(f);
                    if (n instanceof ObjectNode) state = (ObjectNode) n;
                }
            } catch (Exception ex) {
                log.log(Level.FINE, "Background state unreadable, starting over", ex);
            }
            // 28.11.2026 ~18:40: інший розподіл (перша збірка вигляду на фоні завантажувача, панорама своєї версії):
            // старий стан з кадрами чужих версій не брати, інакше на старті мигнув би старий фон
            if (state == null || state.path("v").asInt(0) != STATE_VERSION) {
                state = JSON.createObjectNode();
                state.put("v", STATE_VERSION);
            }
        }
        return state;
    }

    private static void saveState(File assetsDir) {
        synchronized (STATE_LOCK) {
            File d = dir(assetsDir);
            try {
                d.mkdirs();
                File tmp = new File(d, "state.json.tmp"), f = new File(d, "state.json");
                JSON.writeValue(tmp, state(assetsDir));
                if (!tmp.renameTo(f)) {
                    f.delete();
                    if (!tmp.renameTo(f)) log.fine("Background state not saved");
                }
            } catch (Exception ex) {
                log.log(Level.FINE, "Background state not saved", ex);
            }
        }
    }

    /** Запам'ятати, що показано для збірки (для миттєвого показу на наступному старті), і прибрати непотрібні jpg. */
    private static void remember(File assetsDir, String key, String source) {
        synchronized (STATE_LOCK) {
            ObjectNode shown = state(assetsDir).with("shown");
            String was = shown.path(key).asText(null);
            if (source == null ? was == null : source.equals(was)) return;
            if (source == null) shown.remove(key);
            else shown.put(key, source);
            saveState(assetsDir);
            Set<String> keep = new HashSet<String>();
            for (JsonNode s : shown) keep.add(cacheName(s.asText()));
            File[] files = dir(assetsDir).listFiles((d, n) -> n.endsWith(".jpg"));
            if (files != null) for (File f : files) if (!keep.contains(f.getName())) f.delete();
        }
    }

    /** Те, що показували цій збірці минулого разу, з jpg у кеші; лише на старті, коли в пам'яті ще нічого. */
    private static Entry fromDisk(File assetsDir, String key) {
        if (assetsDir == null) return null;
        String source;
        synchronized (STATE_LOCK) {
            source = state(assetsDir).path("shown").path(key).asText(null);
        }
        if (source == null) return null;
        BufferedImage img = IMAGES.get(source);
        if (img == null) img = readCached(assetsDir, source);
        if (img == null) return null;
        IMAGES.put(source, img);
        Entry e = new Entry();
        e.source = source;
        e.image = img;
        e.checkedAt = 0; // у фоні одразу перевірити, чи не з'явився новий скріншот
        ENTRIES.put(key, e);
        return e;
    }

    private static String cacheName(String source) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(source.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.append(".jpg").toString();
        } catch (Exception ex) {
            return Integer.toHexString(source.hashCode()) + ".jpg";
        }
    }

    private static BufferedImage readCached(File assetsDir, String source) {
        if (assetsDir == null) return null;
        File f = new File(dir(assetsDir), cacheName(source));
        if (!f.isFile()) return null;
        try {
            return ImageIO.read(f);
        } catch (Exception ex) {
            f.delete();
            return null;
        }
    }

    private static void writeCached(File assetsDir, String source, BufferedImage img) {
        File d = dir(assetsDir);
        File tmp = new File(d, cacheName(source) + ".tmp"), f = new File(d, cacheName(source));
        try {
            d.mkdirs();
            ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.9f);
            try (ImageOutputStream out = ImageIO.createImageOutputStream(tmp)) {
                w.setOutput(out);
                w.write(null, new IIOImage(img, null, null), p);
            } finally {
                w.dispose();
            }
            if (!tmp.renameTo(f)) {
                f.delete();
                if (!tmp.renameTo(f)) tmp.delete();
            }
        } catch (Exception ex) {
            tmp.delete();
            log.log(Level.FINE, "Background cache not written", ex);
        }
    }

    // ---------------------------------------------------------------- картинки

    private static File newestScreenshot(Instance instance) {
        File dir = new File(new File(instance.peekDir(), "minecraft"), "screenshots");
        File[] files = dir.listFiles((d, n) -> {
            String l = n.toLowerCase(java.util.Locale.ROOT);
            return l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg");
        });
        if (files == null) return null;
        File best = null;
        for (File f : files) if (f.isFile() && f.length() > 0 && (best == null || f.lastModified() > best.lastModified())) best = f;
        return best;
    }

    private static BufferedImage readScreenshot(File f) {
        try {
            BufferedImage src = ImageIO.read(f);
            if (src == null || src.getWidth() < 16 || src.getHeight() < 16) return null;
            double k = Math.min(1.0, Math.min(MAX_W / (double) src.getWidth(), MAX_H / (double) src.getHeight()));
            int w = Math.max(1, (int) Math.round(src.getWidth() * k)), h = Math.max(1, (int) Math.round(src.getHeight() * k));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            return out;
        } catch (Exception ex) {
            log.log(Level.FINE, "Screenshot " + f + " unreadable", ex);
            return null;
        }
    }

    private static File object(File assetsDir, String hash) {
        if (assetsDir == null || hash == null || hash.length() < 2) return new File("");
        return new File(new File(new File(assetsDir, "objects"), hash.substring(0, 2)), hash);
    }

    /**
     * Дві сусідні грані панорами поруч (на стику ледь помітний злам перспективи), 2048x1024; з позначкою {@code half}
     * три грані, з яких береться середина шириною в дві (зсув на пів грані).
     */
    private static BufferedImage readPanorama(File assetsDir, String source) {
        try {
            String[] h = source.substring("pano:".length()).split("\\|");
            boolean half = h.length == 4 && "half".equals(h[3]);
            int n = half ? 3 : Math.min(2, h.length);
            BufferedImage[] f = new BufferedImage[n];
            for (int i = 0; i < n; i++) {
                f[i] = ImageIO.read(object(assetsDir, h[i]));
                if (f[i] == null || f[i].getWidth() < 16) return null;
            }
            int s = f[0].getHeight();
            BufferedImage out = new BufferedImage(n >= 2 ? s * 2 : s, s, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int x0 = half ? -s / 2 : 0;
            for (int i = 0; i < n; i++) g.drawImage(f[i], x0 + i * s, 0, s, s, null);
            g.dispose();
            return out;
        } catch (Exception ex) {
            log.log(Level.FINE, "Panorama unreadable", ex);
            return null;
        }
    }
}
