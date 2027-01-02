/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 17.11.2026: що за мод лежить у jar, для списку модів у вікні «Збірка». Читається з того, що кожен завантажувач
 * вимагає від мода: {@code fabric.mod.json} (Fabric), {@code quilt.mod.json} (Quilt), {@code META-INF/mods.toml} і
 * {@code META-INF/neoforge.mods.toml} (Forge, NeoForge), {@code mcmod.info} (старий Forge до 1.13). Звідти назва,
 * версія, опис, сайт і шлях до іконки всередині jar. Нічого не знайшли: лише назва файлу.
 * <p>
 * Читання jar займає мілісекунди, але модів у збірці буває 200, тож це лише у фоновому потоці; результат кешується
 * за шляхом, розміром і часом зміни файлу (перейменування в .disabled дає новий шлях, але той самий вміст: ключ без
 * суфікса .disabled).
 */
public final class ModInfo implements java.io.Serializable {
    // 06.12.2026: без serialVersionUID навмисно: Java рахує його з будови класу, тож будь-яка зміна ModInfo (розбір,
    // нові поля) сама робить кеш на диску ({@link DiskCache}) недійсним

    public final String id;
    public final String name;
    public final String version;
    public final String description;
    public final String url;
    /** Шлях до іконки всередині jar або null. */
    final String iconPath;
    /**
     * Які id цей jar дає грі: свій, «provides» і моди, вкладені всередину (Fabric API це ~50 модулів у
     * META-INF/jars, і інші моди залежать саме від них). Малими літерами.
     */
    public final java.util.Set<String> provides = new java.util.TreeSet<String>();
    /** Без яких модів цей не запуститься (обов'язкові залежності, без самої гри, Java і завантажувача). */
    public final java.util.Set<String> depends = new java.util.TreeSet<String>();
    /**
     * 17.11.2026: найменша версія залежності, яку мод приймає (id -> версія), з {@code versionRange} Forge і NeoForge
     * (і для необов'язкових: якщо такий мод стоїть, Forge все одно вимагає діапазон) та {@code depends} Fabric
     * ({@code >=1.2}, {@code ^1.2}, {@code ~1.2}). Для {@link ModVersionFix}: модпак з Modrinth може класти стару
     * версію залежності (The Pixelmon Modpack 9.1.13: byg 1.1.6, а Pixelmon вимагає 1.3.4 і новіше).
     */
    public final Map<String, String> minVersions = new java.util.TreeMap<String, String>();
    /** 17.11.2026: {@code environment} з fabric.mod.json чи quilt.mod.json (client, server, *), або null ({@link ModSides}). */
    public String environment;
    /**
     * 17.11.2026 ~23:30: під які завантажувачі jar має опис (fabric, quilt, forge, neoforge); порожньо, якщо опису немає
     * (бібліотека, старий порт). Для {@link PreLaunchCheck}: Fabric-мод у Forge-збірці гра не завантажить.
     */
    public final java.util.Set<String> loaders = new java.util.TreeSet<String>();
    /** 02.12.2026: шляхи вкладених jar, уже прочитаних при розборі (щоб загальний прохід не читав їх удруге). */
    private transient java.util.Set<String> nestedSeen = new java.util.HashSet<String>();

    /**
     * 19.11.2026: умови версії Minecraft з опису мода для {@link PreLaunchCheck}. Fabric: {@code depends.minecraft} (рядок
     * або масив, досить будь-якої з умов). Forge і NeoForge: {@code versionRange} залежності {@code minecraft} (кожна з
     * них має виконатись). Перевіряє {@link McRange} за правилами самих завантажувачів.
     */
    public final java.util.List<String> mcFabric = new java.util.ArrayList<String>();
    public final java.util.List<String> mcMaven = new java.util.ArrayList<String>();
    /**
     * 01.12.2026 (власник: «помічник наш фолспозитив часто ловить»; Create Cosmos на Forge 1.20.1: Better Weaponry і
     * Sandwich Delight «для версії Minecraft [1.21.1]», FDLib «не для цього завантажувача»): jar під кілька завантажувачів
     * має і {@code META-INF/mods.toml} (Forge), і {@code META-INF/neoforge.mods.toml} (NeoForge 1.20.5+) з різними
     * умовами. Цей об'єкт описаний з боку NeoForge, а тут те саме з {@code mods.toml}; null, якщо файлу лише один.
     * Брати через {@link #forLoader}.
     */
    public ModInfo forgeView;
    /**
     * 01.12.2026 (тест помічника на збірках власника: Create Cosmos «Origins++ потребує pehkui 3.4.0, а стоїть
     * 0.0.0+forge»): jar під Forge, у якому ще лежить заглушка {@code fabric.mod.json} (Pehkui кладе її з версією
     * «0.0.0+forge», щоб Fabric сказав «не той jar»). Цей об'єкт тоді описаний з боку Fabric, {@link #forgeView} з
     * {@code mods.toml}, а тут з {@code neoforge.mods.toml}; null, якщо його немає.
     */
    public ModInfo neoView;
    /**
     * 06.12.2026 (власник, RLCraft 2.9.2d: помічник по колу «EnhancedVisuals потребує creativecore 2.0.0, а стоїть 1.10»,
     * «Полагодити» нічого не дає): у jar під Forge 1.12.2 лишився {@code META-INF/mods.toml} від порту на 1.16 з умовою
     * {@code creativecore [2.0.0,)}. Forge до 1.13 {@code mods.toml} не читає зовсім (лише {@code mcmod.info} і
     * анотацію {@code @Mod}), тож для збірок до 1.13 тут опис без умов з {@code mods.toml}: з {@code mcmod.info}, якщо
     * він є, інакше лише id, назва і версія. null, якщо в jar немає {@code mods.toml}. Брати через {@link #forLoader}.
     */
    public ModInfo legacyView;

    /**
     * Опис так, як його читає завантажувач збірки: Forge лише {@code mods.toml}, NeoForge до 1.20.5 теж (з 1.20.5 лише
     * {@code neoforge.mods.toml}).
     */
    /**
     * 02.12.2026: обов'язкові залежності так, як їх читає завантажувач збірки: Fabric і Quilt з цього опису, Forge і
     * NeoForge з {@link #forLoader} (у jar під кілька завантажувачів опис Fabric вимагає fabric-api, а Forge ні).
     */
    public java.util.Set<String> dependsFor(String loader, String game) {
        return "forge".equals(loader) || "neoforge".equals(loader) ? forLoader(loader, game).depends : depends;
    }

    public ModInfo forLoader(String loader, String game) {
        if ("forge".equals(loader)) {
            if (legacyView != null) {
                int[] g = McRange.parse(game);
                if (g != null && McRange.cmp(g, new int[]{1, 13}) < 0) return legacyView;
            }
            return forgeView != null ? forgeView : this;
        }
        if ("neoforge".equals(loader)) {
            int[] g = McRange.parse(game);
            boolean old = g != null && McRange.cmp(g, new int[]{1, 20, 5}) < 0;
            if (old && forgeView != null) return forgeView;
            if (!old && neoView != null) return neoView;
        }
        return this;
    }
    /**
     * 19.11.2026: з якими модами цей мод сам себе оголосив несумісним (id -> умова версії): Fabric {@code breaks} (будь-яка
     * з умов масиву), NeoForge {@code type = "incompatible"} (Maven-діапазон, «*» будь-яка версія). Завантажувач з
     * такою парою гру не запускає.
     */
    public final Map<String, java.util.List<String>> breaksFabric = new java.util.TreeMap<String, java.util.List<String>>();
    public final Map<String, String> breaksMaven = new java.util.TreeMap<String, String>();
    /**
     * 03.12.2026 (тікет #199, UaDennis: Iris 1.6.11 у збірці Fabric 1.20 вимагає Sodium рівно «0.5.3», а стояв 0.4.10):
     * повні умови версій залежностей (id -> умова), а не лише нижня межа ({@link #minVersions}). Fabric {@code depends} і
     * Quilt {@code versions} (будь-яка з умов масиву: точна версія, «&lt;», «~», «^», «>=a &lt;b»), Forge і NeoForge
     * {@code versionRange} (Maven-діапазон; і для необов'язкових, бо завантажувач перевіряє діапазон, якщо мод стоїть).
     * Перевіряє {@link PreLaunchCheck} ({@code WRONG_DEP}) і вибір версії залежності ({@link DepRanges}).
     */
    public final Map<String, java.util.List<String>> needsFabric = new java.util.TreeMap<String, java.util.List<String>>();
    public final Map<String, String> needsMaven = new java.util.TreeMap<String, String>();
    /**
     * 25.11.2026 (тікет #122): найменша версія завантажувача, яку вимагає мод (fabric, quilt, forge, neoforge -> версія), з
     * {@code depends.fabricloader} Fabric, {@code depends quilt_loader} Quilt і {@code versionRange} залежності forge чи
     * neoforge. Для {@link ModUpdates}: новіша версія мода може вимагати новіший завантажувач, ніж стоїть у збірці (Create
     * 6.0.8 для Fabric хоче Fabric Loader 0.17.2, а збірка на 0.16.0), і тоді гра не запуститься взагалі.
     */
    public final Map<String, String> loaderMin = new java.util.TreeMap<String, String>();
    /**
     * 23.12.2026 (тест 1.47: набір «Більше ФПС» у збірці з .mrpack на Fabric Loader 0.19.3, гра не запустилась): Sodium 0.9.4
     * сам модлоадера не обмежує, але несе вкладені частини Fabric API, без яких не працює, а їм потрібен Fabric Loader
     * 0.20.0. Id вкладеного мода, від якого залежить цей мод -> потрібна йому версія Fabric Loader. Діє, лише якщо той самий
     * id не дає інший мод збірки (окремий старіший Fabric API): тоді гра бере його. Питати через
     * {@link LoaderVersion#needOf(ModInfo, File)}.
     */
    public final Map<String, String> nestedLoader = new java.util.TreeMap<String, String>();

    /**
     * 25.12.2026 (тікет #675): для {@link HiddenMixinExtras}. Мод Forge вимагає {@code mixinextras} як мод; версія вкладеного
     * mixinextras-forge (або null); у jar (чи у вкладеному) є опис мода з id {@code mixinextras}.
     */
    public boolean needsMixinExtras;
    public String mixinExtrasLib;
    public boolean mixinExtrasMod;

    /** 26.12.2026 (тікет #701): для {@link LoginClash}, 1 e4mc, 2 Krypton: обидва змінюють те саме місце входу у світ. */
    public int loginHook;
    /** 27.12.2026 (тікет #711): Forge має бути досить новим, щоб створити цей мод ({@link ContextCtor}). */
    public boolean contextCtor;

    private ModInfo(String id, String name, String version, String description, String url, String iconPath) {
        this.id = blankToNull(id);
        this.name = name;
        this.version = blankToNull(version);
        this.description = blankToNull(description);
        this.url = cleanUrl(url);
        this.iconPath = blankToNull(iconPath);
        if (this.id != null) provides.add(this.id.toLowerCase(Locale.ROOT));
    }

    /** Залежності, які дає сама гра чи завантажувач: їх не перевіряємо. */
    private static final java.util.Set<String> SYSTEM = new java.util.HashSet<String>(java.util.Arrays.asList(
            "minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader", "quilt_base", "forge", "neoforge",
            "fml", "javafml", "mixinextras"));

    static boolean isSystem(String id) {
        return SYSTEM.contains(id);
    }

    private void depend(String id) {
        if (id == null) return;
        id = id.trim().toLowerCase(Locale.ROOT);
        if (!id.isEmpty() && !SYSTEM.contains(id)) depends.add(id);
    }

    static final String MIXIN_BOOTER = "zone/rong/mixinbooter/";
    /**
     * 29.12.2026 (тікет #753, Entity Culling 1.6.3 у SevTech: Ages): Forge до 1.13 завантажує coremod раніше за всі
     * моди, і клас, що реалізує {@code zone.rong.mixinbooter.IEarlyMixinLoader}, без MixinBooter валить гру на старті.
     * Ні в {@code mcmod.info}, ні в {@code @Mod} цього не сказано, тож видно лише з самого класу.
     */
    public boolean mixinBooter;

    /** Чи coremod {@code plugin} реалізує щось із MixinBooter (згадки в тілі класу не рахуються: вони бувають під умовою). */
    private static boolean coreNeeds(ZipFile zip, String plugin) {
        ZipEntry e = plugin == null ? null : zip.getEntry(plugin.trim().replace('.', '/') + ".class");
        if (e == null || e.getSize() > MAX_ENTRY) return false;
        try (InputStream in = zip.getInputStream(e)) {
            for (String i : ContextCtor.interfaces(com.google.common.io.ByteStreams.toByteArray(in))) if (i.startsWith(MIXIN_BOOTER)) return true;
        } catch (IOException | RuntimeException ex) {
            // незвичний клас: гра покаже сама
        }
        return false;
    }

    private void provide(String id) {
        if (id != null && !id.trim().isEmpty()) provides.add(id.trim().toLowerCase(Locale.ROOT));
    }

    // 17.11.2026 ~23:30: поблажливо, як сам Fabric: у fabric.mod.json частини модів сирі переноси рядків в описі
    // (genshinstrument, mega_showdown), коментарі; без цього мод лишався без id, і перевірка перед запуском казала «бракує»
    private static final ObjectMapper MAPPER = com.gummer.launcher.util.Json.newMapper()
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_UNQUOTED_CONTROL_CHARS, true)
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS, true);
    private static final Map<String, ModInfo> CACHE = new ConcurrentHashMap<String, ModInfo>();
    /** Найбільший файл метаданих чи іконки, який читаємо (захист від битого чи дивного jar). */
    private static final int MAX_ENTRY = 2 * 1024 * 1024;

    /** Відомості про мод (з кешу, якщо файл не змінився). Ніколи не null. */
    public static ModInfo of(File jar) {
        DiskCache.load();
        String key = key(jar);
        ModInfo cached = CACHE.get(key);
        // 09.12.2026: порожній запис (без id, provides і loaders) не вірити наосліп. Битий jar (нулі після збою диска чи
        // невдалого відновлення) раніше потрапляв у кеш як «мод без нічого», а відновлений файл з тим самим розміром і датою
        // брав цей запис: Помічник писав «бракує gummervibe_art», хоча jar цілий. Такий запис читаємо заново.
        if (cached != null && (cached.id != null || !cached.provides.isEmpty() || !cached.loaders.isEmpty())) return cached;
        ModInfo info;
        try {
            info = read(jar);
        } catch (IOException | RuntimeException e) {
            info = null;
        }
        if (info == null) {
            // jar не читається: у кеш не класти, щоб після заміни файлу (той самий розмір і дата) прочитати знову
            return cached != null ? cached : new ModInfo(null, baseName(jar), null, null, null, null);
        }
        CACHE.put(key, info);
        DiskCache.changed();
        return info;
    }

    /** 24.11.2026: відомості з кешу без читання jar, або null, якщо цей файл (з таким розміром і датою) ще не читали. */
    public static ModInfo peek(File jar) {
        DiskCache.load();
        return CACHE.get(key(jar));
    }

    /** 06.12.2026: тримати прочитане на диску (з {@link com.skcraft.launcher.Launcher}, один раз на старті). */
    public static void useDiskCache(File file) {
        DiskCache.use(file);
    }

    /**
     * 06.12.2026 (власник: «ЗНОВУ фпс лаунчера пішов» і «іконки "оновлення" та синя "гра з друзями" з'являються з
     * запізненням»). Кеш {@link #CACHE} жив лише в пам'яті, тож на кожному старті синій значок ({@link FriendReady}),
     * «Проблем: N» ({@link BuildDoctor.Badges}) і «Набори модів» заново читали всі jar усіх збірок, ще й паралельно та
     * часом ті самі. Замір на збірках власника: 21 збірка, 1173 jar, 5,6 с в одному потоці холодно, 20 мс з кешем.
     * Тут прочитане зберігається у файл: ключ той самий (шлях, розмір, час зміни), у заголовку відбиток будови класу
     * ({@code serialVersionUID}, який Java рахує сама), тож будь-яка зміна розбору робить старий файл недійсним. Читаються
     * лише класи з {@link #ALLOWED}. Запис у фоні через 3 с після останньої зміни і при виході, атомарно.
     */
    static final class DiskCache {
        // 2 (07.12.2026, тікет #300): змінився розбір вкладених модів, а будова класу ні, тож старий кеш треба скинути тут
        // 3 (13.12.2026, тікет #399): залежності з чужих блоків «[[dependencies.examplemod]]» більше не читаються
        // 4 (13.12.2026): незаповнений шаблон neoforge.mods.toml більше не основний опис
        // 5 (15.12.2026, тікети #425, #426): вкладене в неописаний jar мода Fabric більше не рахується
        // 6 (23.12.2026, тікет #595): «type = incompatible» з «mandatory = true» більше не обов'язкова залежність
        // 7 (26.12.2026, тікет #701): loginHook
        // 8 (27.12.2026, тікет #711): contextCtor
        // 9 (01.01.2027, тікет #802): MixinBooter без mcmod.info
        private static final int FORMAT = 9;
        private static final java.util.Set<String> ALLOWED = new java.util.HashSet<String>(java.util.Arrays.asList(
                ModInfo.class.getName(), String.class.getName(), java.util.TreeSet.class.getName(), java.util.TreeMap.class.getName(),
                java.util.ArrayList.class.getName(), java.util.HashSet.class.getName(), java.util.HashMap.class.getName(),
                Integer.class.getName(), Long.class.getName(), Number.class.getName()));
        private static volatile File file;
        private static volatile boolean loaded;
        private static volatile boolean dirty;
        private static final Object LOCK = new Object();
        private static final java.util.concurrent.ScheduledExecutorService SAVER = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "modinfo-cache");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        private static java.util.concurrent.ScheduledFuture<?> pending;

        static void use(File f) {
            if (f == null || file != null) return;
            file = f;
            Runtime.getRuntime().addShutdownHook(new Thread(DiskCache::save, "modinfo-cache-exit"));
            // одразу у фоні, поки будується вікно (заставка ще на екрані)
            Thread t = new Thread(DiskCache::load, "modinfo-cache-load");
            t.setDaemon(true);
            t.start();
        }

        static long stamp() {
            return java.io.ObjectStreamClass.lookup(ModInfo.class).getSerialVersionUID();
        }

        static void load() {
            if (loaded || file == null) return;
            synchronized (LOCK) {
                if (loaded) return;
                loaded = true;
                File f = file;
                if (!f.isFile()) return;
                long t0 = System.nanoTime();
                try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f))) {
                    @Override
                    protected Class<?> resolveClass(java.io.ObjectStreamClass desc) throws IOException, ClassNotFoundException {
                        if (!ALLOWED.contains(desc.getName())) throw new java.io.InvalidClassException(desc.getName(), "not allowed in the mod info cache");
                        return super.resolveClass(desc);
                    }
                }) {
                    if (in.readInt() != FORMAT || in.readLong() != stamp()) return;
                    int n = in.readInt();
                    int took = 0;
                    for (int i = 0; i < n; i++) {
                        String key = (String) in.readObject();
                        ModInfo m = (ModInfo) in.readObject();
                        if (key != null && m != null && CACHE.putIfAbsent(key, m) == null) took++;
                    }
                    java.util.logging.Logger.getLogger(ModInfo.class.getName()).info("Mod info cache: " + took + " mods in "
                            + (System.nanoTime() - t0) / 1000000 + " ms");
                } catch (Exception | Error e) {
                    // битий, старий чи чужий файл: просто читаємо jar, як раніше
                    java.util.logging.Logger.getLogger(ModInfo.class.getName()).info("Mod info cache ignored: " + e);
                }
            }
        }

        static void changed() {
            if (file == null) return;
            dirty = true;
            synchronized (LOCK) {
                if (pending != null) pending.cancel(false);
                pending = SAVER.schedule(DiskCache::save, 3, java.util.concurrent.TimeUnit.SECONDS);
            }
        }

        static void save() {
            File f = file;
            if (f == null || !dirty) return;
            synchronized (LOCK) {
                if (!dirty) return;
                dirty = false;
                // лише jar, які ще лежать на місці (видалені й оновлені моди з файлу випадають)
                java.util.List<Map.Entry<String, ModInfo>> keep = new java.util.ArrayList<Map.Entry<String, ModInfo>>();
                for (Map.Entry<String, ModInfo> e : CACHE.entrySet()) {
                    String k = e.getKey();
                    int a = k.lastIndexOf('|'), b = a > 0 ? k.lastIndexOf('|', a - 1) : -1;
                    if (b <= 0) continue;
                    String path = k.substring(0, b);
                    File jar = new File(path);
                    if (!jar.isFile()) jar = new File(path + InstanceMods.DISABLED);
                    // 22.12.2026: замінений мод з тим самим ім'ям лишав і старий запис: лише розмір і час, як зараз на диску
                    if (jar.isFile() && k.equals(path + "|" + jar.length() + "|" + jar.lastModified())) keep.add(e);
                }
                File dir = f.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
                File tmp = new File(dir, f.getName() + ".tmp");
                try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(tmp)))) {
                    out.writeInt(FORMAT);
                    out.writeLong(stamp());
                    out.writeInt(keep.size());
                    for (Map.Entry<String, ModInfo> e : keep) {
                        out.writeObject(e.getKey());
                        out.writeObject(e.getValue());
                    }
                } catch (IOException | RuntimeException e) {
                    tmp.delete();
                    return;
                }
                try {
                    java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException e) {
                    try {
                        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e2) {
                        tmp.delete();
                    }
                }
            }
        }
    }

    /** Лише ідентифікатор мода (modId), або null. */
    public static String idOf(File jar) {
        return of(jar).id;
    }

    private static String key(File jar) {
        String path = jar.getAbsolutePath();
        if (path.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED)) path = path.substring(0, path.length() - InstanceMods.DISABLED.length());
        return path + "|" + jar.length() + "|" + jar.lastModified();
    }

    /** Іконка мода з jar (як є, без масштабу), або null. */
    public BufferedImage readIcon(File jar) {
        if (iconPath == null) return null;
        try (ZipFile zip = new ZipFile(jar)) {
            ZipEntry e = zip.getEntry(iconPath.startsWith("/") ? iconPath.substring(1) : iconPath);
            if (e == null || e.getSize() > MAX_ENTRY) return null;
            try (InputStream in = zip.getInputStream(e)) {
                return ImageIO.read(in);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ читання

    private static ModInfo read(File jar) throws IOException {
        try (ZipFile zip = new ZipFile(jar)) {
            ModInfo m = readFrom(zip, jar);
            // 01.01.2027 (тікет #802): MixinBooter до 10 не має mcmod.info, лаунчер його не бачив і клав у модпак другий
            if (m == null && zip.getEntry(MIXIN_BOOTER + "IEarlyMixinLoader.class") != null) {
                m = new ModInfo(null, "MixinBooter", LegacyDeps.version(null, jar.getName(), null), null, null, null);
            }
            if (m != null) {
                if (zip.getEntry("fabric.mod.json") != null) m.loaders.add("fabric");
                if (zip.getEntry("quilt.mod.json") != null) m.loaders.add("quilt");
                if (zip.getEntry("META-INF/mods.toml") != null || zip.getEntry("mcmod.info") != null) m.loaders.add("forge");
                if (zip.getEntry("META-INF/neoforge.mods.toml") != null) m.loaders.add("neoforge");
                // 30.11.2026 (власник: у збірці Forge 1.16.5 «CustomSkinLoader Bootstrap: мод для fabric», хоча гра з ним
                // іде): універсальні jar без mods.toml, які Forge чи NeoForge вантажать як службу ModLauncher / FML
                // (META-INF/services) або старий Forge як coremod (FMLCorePlugin у MANIFEST). CustomSkinLoader_Universal
                // має fabric.mod.json, служби Forge і NeoForge та FMLCorePlugin одночасно
                if (anyEntry(zip, FORGE_SERVICES) || manifestAttr(zip, "FMLCorePlugin") != null) m.loaders.add("forge");
                if (anyEntry(zip, NEOFORGE_SERVICES)) m.loaders.add("neoforge");
                // старий опис 1.12 і раніше: id там ненадійні (шаблонний «examplemod», чужий id в бібліотеці), див. PreLaunchCheck
                if (zip.getEntry("mcmod.info") != null) m.loaders.add("mcmod");
                // 19.11.2026: OptiFine (у новіших jar є mods.toml з id optifine, у старих лише класи встановлювача)
                if (zip.getEntry("optifine/Installer.class") != null || zip.getEntry("optifine/OptiFineClassTransformer.class") != null) m.provide("optifine");
                if (zip.getEntry(MIXIN_BOOTER + "IEarlyMixinLoader.class") != null) m.provide("mixinbooter");
                else m.mixinBooter = coreNeeds(zip, manifestAttr(zip, "FMLCorePlugin"));
                m.loginHook = LoginClash.hook(zip, m.id);
                m.contextCtor = ContextCtor.only(zip);
                allNested(zip, m);
                // id з обох описів і вкладених jar: «бракує мода» в збірці 1.12 не має з'явитись через вибір опису
                if (m.legacyView != null) m.legacyView.provides.addAll(m.provides);
            }
            return m;
        }
    }

    private static ModInfo readFrom(ZipFile zip, File jar) throws IOException {
        {
            String fabric = text(zip, "fabric.mod.json");
            String neo = text(zip, "META-INF/neoforge.mods.toml");
            String old = text(zip, "META-INF/mods.toml");
            // 13.12.2026 (WarBorn Renewed 0.6.x): neoforge.mods.toml лишився незаповненим шаблоном («modId = "${mod_id}"»),
            // справжній опис лише в mods.toml. Такий шаблон не опис (його не прочитає і NeoForge), тож береться mods.toml
            if (neo != null && old != null && templated(neo)) neo = null;
            if (fabric != null) return forgeViews(fabric(MAPPER.readTree(fabric), zip, jar), old, neo, zip, jar);
            String quilt = text(zip, "quilt.mod.json");
            if (quilt != null) return forgeViews(quilt(MAPPER.readTree(quilt), jar), old, neo, zip, jar);
            if (neo != null) {
                ModInfo m = forge(neo, zip, jar);
                if (old != null) {
                    try {
                        m.forgeView = forge(old, zip, jar);
                        m.provides.addAll(m.forgeView.provides);
                    } catch (IOException | RuntimeException e) {
                        // зіпсований mods.toml: лишається опис NeoForge, як раніше
                    }
                }
                return m;
            }
            String mcmod = text(zip, "mcmod.info");
            if (old != null) {
                ModInfo m = forge(old, zip, jar);
                try {
                    if (mcmod != null) m.legacyView = mcmod(MAPPER.readTree(mcmod), jar);
                } catch (IOException | RuntimeException e) {
                    // зіпсований mcmod.info: нижче опис лише з id
                }
                if (m.legacyView == null) m.legacyView = new ModInfo(m.id, m.name, m.version, m.description, m.url, m.iconPath);
                return m;
            }
            if (mcmod != null) return mcmod(MAPPER.readTree(mcmod), jar);
            // без опису мода (старі порти, бібліотеки): назва і версія з MANIFEST.MF, якщо є
            String[] mf = manifestTitle(zip);
            // 02.12.2026: обгортка без опису, що несе моди у jarjar (Kotlin for Forge: FMLModType LIBRARY, id
            // kotlinforforge лише у вкладеному kffmod): її вкладені id теж є в грі, інакше хибне «бракує kotlinforforge»
            if (mf[0] != null || zip.getEntry("META-INF/jarjar/metadata.json") != null
                    || manifestAttr(zip, "Embedded-Dependencies-Mod") != null || hasNestedJar(zip)) {
                ModInfo m = new ModInfo(null, mf[0] != null ? mf[0] : nameOr(null, jar), mf[1], null, null, null);
                jarjar(zip, m);
                return m;
            }
        }
        return null;
    }

    /** modId першого {@code [[mods]]} незаповнений: «${mod_id}». */
    static boolean templated(String toml) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']([^\"']*)[\"']").matcher(toml);
        int mods = toml.indexOf("[[mods]]");
        while (m.find()) {
            if (mods >= 0 && m.start() < mods) continue;
            return m.group(1).contains("${");
        }
        return false;
    }

    /** Опис з боку Fabric чи Quilt плюс описи Forge і NeoForge з того ж jar, якщо вони є ({@link #neoView}). */
    private static ModInfo forgeViews(ModInfo m, String old, String neo, ZipFile zip, File jar) {
        try {
            if (old != null) m.forgeView = forge(old, zip, jar);
        } catch (IOException | RuntimeException e) {
            // зіпсований mods.toml: лишається опис Fabric, як раніше
        }
        try {
            if (neo != null) m.neoView = forge(neo, zip, jar);
        } catch (IOException | RuntimeException e) {
            // так само
        }
        // 02.12.2026: jar дає грі всі свої id з будь-якого опису (для «бракує мода» в збірках Forge і NeoForge)
        if (m.forgeView != null) m.provides.addAll(m.forgeView.provides);
        if (m.neoView != null) m.provides.addAll(m.neoView.provides);
        return m;
    }

    private static ModInfo fabric(JsonNode n, ZipFile zip, File jar) {
        JsonNode contact = n.path("contact");
        ModInfo m = new ModInfo(n.path("id").asText(null), nameOr(n.path("name").asText(null), jar), n.path("version").asText(null),
                n.path("description").asText(null), firstOf(contact.path("homepage"), contact.path("sources")), icon(n.path("icon")));
        fabricIds(n, m);
        m.environment = n.path("environment").asText(null);
        for (Iterator<Map.Entry<String, JsonNode>> it = n.path("depends").fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> d = it.next();
            m.depend(d.getKey());
            m.needs(d.getKey(), fabricMin(d.getValue()));
            m.needsFabric(d.getKey(), strings(d.getValue()));
            if ("minecraft".equalsIgnoreCase(d.getKey().trim())) m.mcFabric.addAll(strings(d.getValue()));
        }
        for (Iterator<Map.Entry<String, JsonNode>> it = n.path("breaks").fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> d = it.next();
            java.util.List<String> cond = strings(d.getValue());
            if (!d.getKey().trim().isEmpty() && !cond.isEmpty()) m.breaksFabric.put(d.getKey().trim().toLowerCase(Locale.ROOT), cond);
        }
        // вкладені моди (Fabric API: fabric-api-base, fabric-lifecycle-events-v1...): інші моди залежать саме від них
        for (JsonNode j : n.path("jars")) nested(zip, j.path("file").asText(null), m);
        m.nestedLoader.keySet().retainAll(m.depends);
        m.nestedLoader.values().removeAll(java.util.Collections.singleton(ANY_LOADER));
        return m;
    }

    private static final String ANY_LOADER = "0";

    /** Скільки вкладений мод Fabric вимагає від Fabric Loader; однаковий id у двох вкладених jar: найменше з двох. */
    private void nestedLoader(JsonNode fabric) {
        String min = fabricMin(fabric.path("depends").get("fabricloader"));
        if (min == null) min = ANY_LOADER;
        java.util.List<String> ids = new java.util.ArrayList<String>();
        ids.add(fabric.path("id").asText(""));
        for (JsonNode p : fabric.path("provides")) ids.add(p.asText(""));
        for (String id : ids) {
            String k = id.trim().toLowerCase(Locale.ROOT), was = nestedLoader.get(k);
            if (!k.isEmpty() && (was == null || ModVersionFix.compare(min, was) < 0)) nestedLoader.put(k, min);
        }
    }

    /** Рядок або масив рядків з JSON (умови версій Fabric). */
    private static java.util.List<String> strings(JsonNode v) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (v == null) return out;
        if (v.isTextual()) out.add(v.asText());
        else if (v.isArray()) for (JsonNode x : v) if (x.isTextual()) out.add(x.asText());
        return out;
    }

    private static void fabricIds(JsonNode n, ModInfo m) {
        m.provide(n.path("id").asText(null));
        for (JsonNode p : n.path("provides")) m.provide(p.asText(null));
    }

    /** 02.12.2026: вкладені jar Forge і NeoForge зі списку {@code META-INF/jarjar/metadata.json} ({@code jars[].path}). */
    private static void jarjar(ZipFile zip, ModInfo m) {
        // 02.12.2026: обгортка FML з модом у MANIFEST (Sinytra Connector: «Embedded-Dependencies-Mod», id connectormod
        // лише у вкладеному jar; без цього Continuity для Forge у The SCP «бракувало connectormod»)
        for (String attr : new String[]{"Embedded-Dependencies-Mod", "Embedded-Dependencies-Library"}) {
            String v = manifestAttr(zip, attr);
            if (v != null) for (String p : v.split("[,\\s]+")) if (!p.isEmpty()) nested(zip, p, m);
        }
        try {
            String meta = text(zip, "META-INF/jarjar/metadata.json");
            if (meta == null) return;
            for (JsonNode j : MAPPER.readTree(meta).path("jars")) {
                if ("mixinextras-forge".equals(j.path("identifier").path("artifact").asText(""))) {
                    m.mixinExtrasLib = j.path("version").path("artifactVersion").asText(null);
                }
                nested(zip, j.path("path").asText(null), m);
            }
        } catch (IOException | RuntimeException ignored) {
            // зіпсований список: без вкладених id, як раніше
        }
    }

    /** 02.12.2026: modId усіх {@code [[mods]]} з mods.toml чи neoforge.mods.toml (без розбору залежностей). */
    static java.util.List<String> tomlModIds(String toml) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        boolean inMods = false;
        for (String raw : toml.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("[")) {
                int hash = line.indexOf('#');
                inMods = (hash > 0 ? line.substring(0, hash) : line).trim().equals("[[mods]]");
                continue;
            }
            if (!inMods || !line.startsWith("modId")) continue;
            java.util.regex.Matcher mm = java.util.regex.Pattern.compile("^modId\\s*=\\s*[\"']([^\"']+)[\"']").matcher(line);
            if (mm.find()) out.add(mm.group(1));
        }
        // 02.12.2026: «provides = ["iris"]» у [[mods]] (Oculus дає iris, Radium lithium, Sodium для NeoForge indium):
        // інакше аддон, що вимагає iris, у збірці з Oculus «бракував би iris»
        java.util.regex.Matcher pm = java.util.regex.Pattern.compile("(?m)^\\s*provides\\s*=\\s*\\[([^\\]]*)\\]").matcher(toml);
        while (pm.find()) {
            java.util.regex.Matcher q = java.util.regex.Pattern.compile("[\"']([^\"']+)[\"']").matcher(pm.group(1));
            while (q.find()) out.add(q.group(1));
        }
        return out;
    }

    private static void nested(ZipFile zip, String path, ModInfo m) {
        nested(zip, path, m, true);
    }

    /**
     * 02.12.2026 (власник: «якісь універсальні рішення є, щоб уникнути такого?»): кожен вкладений jar будь-де в моді, хоч
     * би як автор на нього вказав (Kotlin for Forge: {@code metadata.json}, Sinytra Connector: рядок у MANIFEST, інші
     * по-своєму), і вкладені у вкладених. Лише з описом мода (mods.toml, fabric.mod.json...): без назви файлу як id, бо
     * всередині модів лежать і чужі бібліотеки («fabric-mixin.jar» дав би id fabric). Мод з цього проходу може лише
     * додати id: у гіршому разі пропуск справжньої тривоги, хибної тривоги він не дає
     *
     * 15.12.2026 (тікети #425, #426): Fabric і Quilt вантажать лише jar зі списку {@code jars}. Essential 1.5.2 несе
     * fabric-language-kotlin у essential-*.jar, якого в списку немає, тож гра Kotlin не бачить, а лаунчер вважав, що він є:
     * набір «Зручність» поставив Inventory Profiles Next без Kotlin, і «Помічник» мовчав. Для мода лише Fabric чи Quilt
     * з неописаного jar береться тільки його власний id (essential), а не те, що всередині нього
     */
    private static void allNested(ZipFile zip, ModInfo m) {
        boolean listedOnly = (zip.getEntry("fabric.mod.json") != null || zip.getEntry("quilt.mod.json") != null)
                && zip.getEntry("META-INF/mods.toml") == null && zip.getEntry("META-INF/neoforge.mods.toml") == null;
        java.util.Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(".jar") && !m.nestedSeen.contains(e.getName())) {
                nested(zip, e.getName(), m, false, listedOnly ? NESTED_DEPTH : 0);
            }
        }
    }

    private static boolean hasNestedJar(ZipFile zip) {
        java.util.Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) return true;
        }
        return false;
    }

    /**
     * id вкладеного jar: лише читання його fabric.mod.json чи quilt.mod.json з потоку, без розпакування на диск.
     * 02.12.2026: і mods.toml / neoforge.mods.toml (jarjar Forge і NeoForge: GeckoLib, Kotlin, бібліотеки всередині мода).
     * {@code stem}: jar без опису дає id з назви файлу (лише для jar, які сам опис мода назвав вкладеними).
     */
    private static void nested(ZipFile zip, String path, ModInfo m, boolean stem) {
        nested(zip, path, m, stem, 0);
    }

    /** Скільки рівнів вкладених jar читає {@link #scanNested}. */
    private static final int NESTED_DEPTH = 2;

    /** {@code depth}: з якого рівня рахувати; {@link #NESTED_DEPTH} = лише опис самого jar, без його вкладених. */
    private static void nested(ZipFile zip, String path, ModInfo m, boolean stem, int depth) {
        if (path == null) return;
        String name = path.startsWith("/") ? path.substring(1) : path;
        if (!m.nestedSeen.add(name)) return;
        ZipEntry e = zip.getEntry(name);
        if (e == null || e.getSize() > 64L * 1024 * 1024) return;
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(zip.getInputStream(e))) {
            if (scanNested(in, path, m, depth)) return;
            if (!stem) return;
            // 17.11.2026 ~23:30: вкладена бібліотека без опису: Fabric дає їй id сам. Impactor вимагає «cloud», а несе
            // cloud-annotations-2.0.0.jar та інші: id з назви файлу без версії і перше слово
            String st = path.substring(path.lastIndexOf('/') + 1).replaceAll("(?i)[.]jar$", "").replaceAll("-[0-9].*$", "").toLowerCase(Locale.ROOT);
            if (!st.isEmpty()) {
                m.provide(st);
                int dash = st.indexOf('-');
                if (dash > 0) m.provide(st.substring(0, dash));
            }
        } catch (IOException | RuntimeException ignored) {
            // битий вкладений jar: просто без його id
        }
    }

    /** Прочитати описи з потоку вкладеного jar (і його вкладених, до 2 рівнів). true: опис мода знайдено. */
    private static boolean scanNested(java.util.zip.ZipInputStream in, String path, ModInfo m, int depth) throws IOException {
        ZipEntry x;
        boolean found = false;
        while ((x = in.getNextEntry()) != null) {
            String n = x.getName();
            if (n.equals("META-INF/mods.toml") || n.equals("META-INF/neoforge.mods.toml")) {
                for (String id : tomlModIds(new String(readEntry(in), java.nio.charset.StandardCharsets.UTF_8))) {
                    m.provide(id);
                    m.mixinExtrasMod |= HiddenMixinExtras.ID.equalsIgnoreCase(id);
                }
                found = true;
            } else if (n.equals("fabric.mod.json") || n.equals("quilt.mod.json")) {
                JsonNode j = MAPPER.readTree(readEntry(in));
                if (n.startsWith("fabric")) {
                    fabricIds(j, m);
                    m.nestedLoader(j);
                } else quiltIds(j.path("quilt_loader"), m);
                // 17.11.2026 ~23:30: бібліотеці Loom дає id з групи Maven (org_incendo_cloud-annotations), а моди
                // вимагають коротке («cloud» в Impactor): ще і хвіст після групи, і його перше слово
                String nid = j.path("id").asText("");
                int us = nid.lastIndexOf('_');
                if (us > 0 && us < nid.length() - 1) {
                    String tail = nid.substring(us + 1).toLowerCase(Locale.ROOT);
                    m.provide(tail);
                    if (tail.indexOf('-') > 0) m.provide(tail.substring(0, tail.indexOf('-')));
                }
                // 07.12.2026 (тікет #300): SkyOcean несе skyblock-api, а той hypixel-mod-api. Читання зупинялось на описі
                // skyblock-api, і помічник казав «BtrBz, SkyHanni: бракує hypixel-mod-api», хоча гра його мала. Вкладений сам
                // має вкладені: читаємо далі, інакше, як і раніше, опису досить
                found = true;
                JsonNode deeper = n.startsWith("fabric") ? j.path("jars") : j.path("quilt_loader").path("jars");
                if (deeper.size() == 0) return true;
            } else if (depth < NESTED_DEPTH && !x.isDirectory() && n.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                // вкладений у вкладеному (Fabric API всередині мода, бібліотеки бібліотек): без закриття зовнішнього потоку
                java.util.zip.ZipInputStream inner = new java.util.zip.ZipInputStream(new java.io.FilterInputStream(in) {
                    @Override
                    public void close() {
                    }
                });
                try {
                    scanNested(inner, n, m, depth + 1);
                } catch (IOException | RuntimeException ignored) {
                    // битий: без його id
                }
            }
        }
        return found;
    }

    private static byte[] readEntry(java.io.InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0 && out.size() <= MAX_ENTRY) out.write(buf, 0, r);
        return out.toByteArray();
    }

    private static void quiltIds(JsonNode q, ModInfo m) {
        m.provide(q.path("id").asText(null));
        for (JsonNode p : q.path("provides")) m.provide(p.isTextual() ? p.asText() : p.path("id").asText(null));
    }

    private static ModInfo quilt(JsonNode n, File jar) {
        JsonNode q = n.path("quilt_loader");
        JsonNode meta = q.path("metadata");
        JsonNode contact = meta.path("contact");
        ModInfo m = new ModInfo(q.path("id").asText(null), nameOr(meta.path("name").asText(null), jar), q.path("version").asText(null),
                meta.path("description").asText(null), firstOf(contact.path("homepage"), contact.path("sources")), icon(meta.path("icon")));
        quiltIds(q, m);
        m.environment = n.path("minecraft").path("environment").asText(null);
        for (JsonNode d : q.path("depends")) {
            if (d.isTextual()) m.depend(d.asText());
            else if (!d.path("optional").asBoolean(false) && !d.has("any")) {
                m.depend(d.path("id").asText(null));
                if (d.has("versions")) m.needs(d.path("id").asText(null), fabricMin(d.path("versions")));
                if (d.has("versions")) m.needsFabric(d.path("id").asText(null), strings(d.path("versions")));
            }
        }
        return m;
    }

    /**
     * 09.12.2026 (тікет #323): обов'язкові залежності мода Forge до 1.13. Там вони не в описі, а в анотації {@code @Mod}
     * ({@code dependencies = "required-after:creativecore@[1.10,)"}), і Modrinth для таких версій часто не знає залежностей
     * (набір «Атмосфера» ставив AmbientSounds 3.1.5 без CreativeCore). Читаємо рядок з класу з анотацією. Навмисно окремо
     * від {@link #depends}: лише для того, що лаунчер сам щойно встановив, щоб не дати хибних тривог у старих збірках.
     */
    public static java.util.Set<String> legacyRequired(File jar) {
        java.util.Set<String> out = new java.util.TreeSet<String>();
        java.util.regex.Pattern dep = java.util.regex.Pattern.compile("required(?:-after|-before)?:([A-Za-z0-9_\\-]+)");
        try (ZipFile zip = new ZipFile(jar)) {
            int scanned = 0;
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries(); en.hasMoreElements() && scanned < 3000; ) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (e.isDirectory() || !e.getName().endsWith(".class") || e.getSize() > 512 * 1024) continue;
                scanned++;
                byte[] b;
                try (java.io.InputStream in = zip.getInputStream(e)) {
                    b = com.google.common.io.ByteStreams.toByteArray(in);
                }
                String s = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
                if (!s.contains("Lnet/minecraftforge/fml/common/Mod;") && !s.contains("Lcpw/mods/fml/common/Mod;")) continue;
                java.util.regex.Matcher m = dep.matcher(s);
                while (m.find()) {
                    String id = m.group(1).toLowerCase(Locale.ROOT);
                    if (!SYSTEM.contains(id)) out.add(id);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // не jar: без залежностей
        }
        if (ModInfo.of(jar).mixinBooter) out.add("mixinbooter");
        return out;
    }

    /** Чи є в jar мод для Forge до 1.13 (клас з анотацією {@code @Mod}): лише тоді порожній {@link #legacyRequired} щось означає. */
    public static boolean legacyMod(File jar) {
        try (ZipFile zip = new ZipFile(jar)) {
            int scanned = 0;
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries(); en.hasMoreElements() && scanned < 3000; ) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (e.isDirectory() || !e.getName().endsWith(".class") || e.getSize() > 512 * 1024) continue;
                scanned++;
                try (java.io.InputStream in = zip.getInputStream(e)) {
                    String s = new String(com.google.common.io.ByteStreams.toByteArray(in), java.nio.charset.StandardCharsets.ISO_8859_1);
                    if (s.contains("Lnet/minecraftforge/fml/common/Mod;") || s.contains("Lcpw/mods/fml/common/Mod;")) return true;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // не jar
        }
        return false;
    }

    private static ModInfo mcmod(JsonNode n, File jar) {
        JsonNode list = n.isArray() ? n : n.path("modList");
        JsonNode m = list.isArray() && list.size() > 0 ? list.get(0) : n;
        String logo = m.path("logoFile").asText(null);
        return new ModInfo(m.path("modid").asText(null), nameOr(m.path("name").asText(null), jar), m.path("version").asText(null),
                m.path("description").asText(null), m.path("url").asText(null), logo);
    }

    /** Fabric: "icon": "assets/x/icon.png" або {"16": "...", "128": "..."} (беремо найбільшу до 128, інакше найменшу). */
    private static String icon(JsonNode icon) {
        if (icon.isTextual()) return icon.asText();
        if (!icon.isObject()) return null;
        String best = null, smallest = null;
        int bestSize = -1, smallestSize = Integer.MAX_VALUE;
        for (Iterator<Map.Entry<String, JsonNode>> it = icon.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            int s;
            try {
                s = Integer.parseInt(e.getKey());
            } catch (NumberFormatException ex) {
                continue;
            }
            if (s <= 128 && s > bestSize) {
                bestSize = s;
                best = e.getValue().asText(null);
            }
            if (s < smallestSize) {
                smallestSize = s;
                smallest = e.getValue().asText(null);
            }
        }
        return best != null ? best : smallest;
    }

    private static String firstOf(JsonNode... nodes) {
        for (JsonNode n : nodes) {
            String s = n.asText(null);
            if (s != null && !s.trim().isEmpty()) return s;
        }
        return null;
    }

    /** 13.12.2026: службовий ключ блоку залежностей: id мода з заголовка «[[dependencies.<id>]]». */
    private static final String DEP_OWNER = "\u0000owner";

    /** Forge і NeoForge: перший блок [[mods]] файлу TOML. Повний розбір TOML не потрібен: лише кілька рядкових ключів. */
    private static ModInfo forge(String toml, ZipFile zip, File jar) throws IOException {
        Map<String, String> top = new java.util.HashMap<String, String>(), mod = null;
        Map<String, String> cur = top;
        java.util.List<Map<String, String>> deps = new java.util.ArrayList<Map<String, String>>();
        // 02.12.2026: другий і далі [[mods]] у тому ж jar (Kotlin for Forge, бібліотеки з кількома модами): лише їхні id
        java.util.List<Map<String, String>> more = new java.util.ArrayList<Map<String, String>>();
        int i = 0, n = toml.length();
        while (i < n) {
            int eol = toml.indexOf('\n', i);
            if (eol < 0) eol = n;
            String line = toml.substring(i, eol).trim();
            if (line.startsWith("[")) {
                int hash = line.indexOf('#');
                String header = (hash > 0 ? line.substring(0, hash) : line).trim(); // "[[mods]] #mandatory"
                if (header.equals("[[mods]]")) {
                    cur = new java.util.HashMap<String, String>();
                    if (mod == null) mod = cur;
                    else more.add(cur);
                }
                else if (header.startsWith("[[dependencies.")) {
                    deps.add(cur = new java.util.HashMap<String, String>());
                    // 13.12.2026 (тікет #399): чиї це залежності («[[dependencies.spore]]»), див. нижче
                    String owner = header.substring("[[dependencies.".length()).replace("]]", "").replace("\"", "").replace("'", "").trim();
                    cur.put(DEP_OWNER, owner);
                }
                else cur = null; // [mc-publish] та інше
                i = eol + 1;
                continue;
            }
            int eq = line.indexOf('=');
            if (cur == null || line.startsWith("#") || eq <= 0) {
                i = eol + 1;
                continue;
            }
            String k = line.substring(0, eq).trim();
            int vStart = toml.indexOf('=', i) + 1;
            while (vStart < n && (toml.charAt(vStart) == ' ' || toml.charAt(vStart) == '\t')) vStart++;
            String rest = toml.substring(vStart);
            String value = null;
            int next = eol + 1;
            for (String q : new String[]{"'''", "\"\"\""}) {
                if (rest.startsWith(q)) {
                    int end = rest.indexOf(q, 3);
                    if (end < 0) end = rest.length();
                    value = rest.substring(3, end);
                    if (q.equals("\"\"\"")) value = unescape(value);
                    int consumed = vStart + Math.min(rest.length(), end + 3);
                    int lineEnd = toml.indexOf('\n', consumed);
                    next = lineEnd < 0 ? n : lineEnd + 1;
                    break;
                }
            }
            if (value == null) {
                String v = line.substring(eq + 1).trim();
                if (v.startsWith("\"")) {
                    int end = closingQuote(v);
                    value = unescape(v.substring(1, end));
                } else if (v.startsWith("'")) {
                    int end = v.indexOf('\'', 1);
                    value = v.substring(1, end < 0 ? v.length() : end);
                } else {
                    int hash = v.indexOf('#'); // mandatory = true #коментар
                    value = (hash >= 0 ? v.substring(0, hash) : v).trim();
                }
            }
            if (value != null) cur.put(k, value);
            i = next;
        }
        if (mod == null) mod = new java.util.HashMap<String, String>();
        String version = mod.get("version");
        if (version != null && version.contains("${")) {
            version = jarVersion(zip);
        }
        String logo = mod.containsKey("logoFile") ? mod.get("logoFile") : top.get("logoFile");
        String url = mod.containsKey("displayURL") ? mod.get("displayURL") : top.get("displayURL");
        ModInfo m = new ModInfo(mod.get("modId"), nameOr(mod.get("displayName"), jar), version, mod.get("description"), url, logo);
        for (Map<String, String> x : more) m.provide(x.get("modId"));
        for (String id : tomlModIds(toml)) m.provide(id); // і provides = [...]
        // 02.12.2026 (власник: «Цього помічник не побачив», cruisemissiles без geckolib у NeoForge 1.21.1): вкладені моди
        // Forge і NeoForge (META-INF/jarjar), щоб перевірка «бракує мода» знала, що їх дає цей jar
        jarjar(zip, m);
        m.mixinExtrasMod |= m.id != null && HiddenMixinExtras.ID.equalsIgnoreCase(m.id);
        // 13.12.2026 (тікет #399, Spore 2.2.0j): Forge і NeoForge беруть залежності лише з «[[dependencies.<modId>]]» модів
        // цього файлу. У Spore вони під «[[dependencies.examplemod]]» (шаблон автора), тож межа «minecraft [1.20,1.20.1)»
        // грі байдужа, а помічник казав «цей мод для іншої версії Minecraft». Чужі блоки не читаємо; id з «${...}»
        // (не підставлено при збірці) не перевіряємо, як раніше
        java.util.Set<String> ownIds = new java.util.HashSet<String>();
        boolean templated = false;
        for (Map<String, String> x : more) if (x.get("modId") != null) ownIds.add(x.get("modId").trim());
        if (mod.get("modId") != null) ownIds.add(mod.get("modId").trim());
        for (String id : ownIds) templated |= id.contains("${");
        for (Map<String, String> d : deps) {
            String owner = d.get(DEP_OWNER);
            if (!templated && !ownIds.isEmpty() && owner != null && !owner.isEmpty() && !owner.contains("${") && !ownIds.contains(owner)) continue;
            // Forge: mandatory = true; NeoForge 1.20.2+: type = "required"; лише серверні залежності клієнту не потрібні
            // 23.12.2026 (тікет #595, Dragon Survival 2.0.78): автор лишив і старе «mandatory = true», і «type =
            // "incompatible"» для geckoanimfix та trinketsandbaubles. NeoForge слухає type, а лаунчер вимагав ВСТАНОВИТИ ці
            // моди і радив вимкнути Dragon Survival, з яким гра працює. Тож є type: mandatory не рахується
            String type = d.get("type") == null ? "" : d.get("type").trim().toLowerCase(Locale.ROOT);
            boolean unwanted = "incompatible".equals(type) || "discouraged".equals(type);
            boolean required = "required".equals(type) || !unwanted && !"optional".equals(type) && "true".equalsIgnoreCase(d.get("mandatory"));
            if (required && !"SERVER".equalsIgnoreCase(d.get("side"))) {
                m.depend(d.get("modId"));
                m.needsMixinExtras |= d.get("modId") != null && HiddenMixinExtras.ID.equalsIgnoreCase(d.get("modId").trim());
            }
            if (!unwanted && !"SERVER".equalsIgnoreCase(d.get("side"))) m.needs(d.get("modId"), mavenMin(d.get("versionRange")));
            // 03.12.2026: повний діапазон; «incompatible» це breaksMaven, «discouraged» лише попередження NeoForge
            if (!"SERVER".equalsIgnoreCase(d.get("side")) && !unwanted) {
                m.needsMaven(d.get("modId"), d.get("versionRange"));
            }
            String depId = d.get("modId") == null ? "" : d.get("modId").trim().toLowerCase(Locale.ROOT);
            // 19.11.2026: діапазон версій гри Forge перевіряє і для необов'язкової залежності (minecraft є завжди)
            if ("minecraft".equals(depId) && d.get("versionRange") != null && !"SERVER".equalsIgnoreCase(d.get("side"))) m.mcMaven.add(d.get("versionRange"));
            if ("incompatible".equalsIgnoreCase(d.get("type")) && !depId.isEmpty()) m.breaksMaven.put(depId, d.get("versionRange") == null ? "*" : d.get("versionRange"));
        }
        return m;
    }

    private void needs(String id, String min) {
        if (id == null || min == null) return;
        id = id.trim().toLowerCase(Locale.ROOT);
        String loader = LOADER_IDS.get(id);
        if (loader != null) {
            String was = loaderMin.get(loader);
            if (was == null || ModVersionFix.compare(min, was) > 0) loaderMin.put(loader, min);
        }
        if (!id.isEmpty() && !SYSTEM.contains(id)) minVersions.put(id, min);
    }

    /** 03.12.2026: умова Fabric чи Quilt для залежності (не гра і не завантажувач: їх перевіряють окремо). */
    private void needsFabric(String id, java.util.List<String> cond) {
        if (id == null || cond == null || cond.isEmpty()) return;
        id = id.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty() || SYSTEM.contains(id) || LOADER_IDS.containsKey(id) || id.equals("minecraft")) return;
        for (String c : cond) if (c == null || c.contains("${")) return;
        if (cond.size() == 1 && cond.get(0).trim().equals("*")) return;
        needsFabric.put(id, cond);
    }

    /** 03.12.2026: діапазон Forge чи NeoForge для залежності; лише справжній діапазон у дужках (без дужок це рекомендація). */
    private void needsMaven(String id, String range) {
        if (id == null || range == null) return;
        id = id.trim().toLowerCase(Locale.ROOT);
        String r = range.trim();
        if (id.isEmpty() || SYSTEM.contains(id) || LOADER_IDS.containsKey(id) || id.equals("minecraft")) return;
        if (r.contains("${") || !(r.startsWith("[") || r.startsWith("("))) return;
        needsMaven.put(id, r);
    }

    /** id залежності -> завантажувач, як його звуть {@link LoaderVersion} (fabric, quilt, forge, neoforge). */
    private static final Map<String, String> LOADER_IDS = new java.util.HashMap<String, String>();
    static {
        LOADER_IDS.put("fabricloader", "fabric");
        LOADER_IDS.put("fabric-loader", "fabric");
        LOADER_IDS.put("quilt_loader", "quilt");
        LOADER_IDS.put("forge", "forge");
        LOADER_IDS.put("neoforge", "neoforge");
    }

    /** Нижня межа діапазону Maven: «[1.3.4,)» -> 1.3.4, «(1.2,2)» -> 1.2; «1.0» (м'яка вимога) і «*» -> null. */
    static String mavenMin(String range) {
        if (range == null) return null;
        String r = range.trim();
        if (r.isEmpty() || r.contains("${") || !(r.startsWith("[") || r.startsWith("("))) return null;
        int comma = r.indexOf(',');
        String low = (comma < 0 ? r.substring(1, r.length() - 1) : r.substring(1, comma)).trim();
        // 12.12.2026 (тікет #387): автор WaterMedia: Binaries записав межу з зайвою дужкою, і «3.0.1]» не порівнювалась
        // з умовами інших модів
        low = low.replaceAll("[\\[\\]()\\s]", "");
        return low.isEmpty() ? null : low;
    }

    /**
     * Нижня межа версії Fabric: «>=1.3.4», «>1.3», «^1.2.0», «~1.2» -> версія; «*», точна версія і «<...» -> null.
     * Масив (будь-яка з умов): найменша з нижніх меж, і лише якщо межа є в усіх умовах.
     */
    static String fabricMin(JsonNode v) {
        if (v == null) return null;
        if (v.isArray()) {
            String best = null;
            for (JsonNode x : v) {
                String m = fabricMin(x);
                if (m == null) return null;
                if (best == null || ModVersionFix.compare(m, best) < 0) best = m;
            }
            return best;
        }
        String s = v.asText("").trim();
        String low = null;
        for (String part : s.split("\\s+")) { // «>=1.2 <2.0»
            String p = part.trim();
            if (p.startsWith(">=")) low = p.substring(2);
            else if (p.startsWith(">")) low = p.substring(1);
            else if (p.startsWith("^") || p.startsWith("~")) low = p.substring(1);
        }
        if (low == null) return null;
        low = low.trim();
        return low.isEmpty() || low.contains("x") || low.contains("*") || low.contains("${") ? null : low;
    }

    private static int closingQuote(String v) {
        for (int i = 1; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\') i++;
            else if (c == '"') return i;
        }
        return v.length();
    }

    private static String unescape(String s) {
        return s.replace("\\n", "\n").replace("\\t", " ").replace("\\\"", "\"").replace("\\\\", "\\");
    }

    /** Служби, через які Forge вантажить jar без mods.toml (ModLauncher, пошук модів FML 1.13-1.20). */
    private static final String[] FORGE_SERVICES = {
            "META-INF/services/cpw.mods.modlauncher.api.ITransformationService",
            "META-INF/services/net.minecraftforge.forgespi.locating.IModLocator",
            "META-INF/services/net.minecraftforge.fml.loading.moddiscovery.IModLocator",
            "META-INF/services/net.minecraftforge.forgespi.locating.IDependencyLocator"};
    /** Те саме для NeoForge. */
    private static final String[] NEOFORGE_SERVICES = {
            "META-INF/services/net.neoforged.neoforgespi.locating.IModLocator",
            "META-INF/services/net.neoforged.neoforgespi.locating.IModFileCandidateLocator",
            "META-INF/services/net.neoforged.neoforgespi.locating.IDependencyLocator",
            "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"};

    private static boolean anyEntry(ZipFile zip, String[] names) {
        for (String n : names) if (zip.getEntry(n) != null) return true;
        return false;
    }

    /** Значення атрибута головного розділу MANIFEST.MF (або null). */
    private static String manifestAttr(ZipFile zip, String name) {
        try {
            ZipEntry e = zip.getEntry("META-INF/MANIFEST.MF");
            if (e == null) return null;
            try (InputStream in = zip.getInputStream(e)) {
                return new Manifest(in).getMainAttributes().getValue(name);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Implementation-Title і Implementation-Version з MANIFEST.MF (або null). */
    private static String[] manifestTitle(ZipFile zip) {
        try {
            ZipEntry e = zip.getEntry("META-INF/MANIFEST.MF");
            if (e == null) return new String[2];
            try (InputStream in = zip.getInputStream(e)) {
                java.util.jar.Attributes a = new Manifest(in).getMainAttributes();
                return new String[]{a.getValue("Implementation-Title"), a.getValue("Implementation-Version")};
            }
        } catch (IOException | RuntimeException e) {
            return new String[2];
        }
    }

    /** ${file.jarVersion}: версія з MANIFEST.MF (Implementation-Version), так її підставляє і сам Forge. */
    private static String jarVersion(ZipFile zip) {
        try {
            ZipEntry e = zip.getEntry("META-INF/MANIFEST.MF");
            if (e == null) return null;
            try (InputStream in = zip.getInputStream(e)) {
                return new Manifest(in).getMainAttributes().getValue("Implementation-Version");
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String text(ZipFile zip, String name) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null || e.isDirectory() || e.getSize() > MAX_ENTRY) return null;
        try (InputStream in = zip.getInputStream(e)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                if (out.size() > MAX_ENTRY) return null;
            }
            String s = new String(out.toByteArray(), StandardCharsets.UTF_8);
            return s.startsWith("﻿") ? s.substring(1) : s;
        }
    }

    // ------------------------------------------------------------------ дрібниці

    private static String nameOr(String name, File jar) {
        name = blankToNull(name);
        return name != null ? clean(name) : baseName(jar);
    }

    /** Назва файлу без .jar і .disabled. */
    static String baseName(File jar) {
        String n = jar.getName();
        if (n.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED)) n = n.substring(0, n.length() - InstanceMods.DISABLED.length());
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    private static String blankToNull(String s) {
        if (s == null) return null;
        s = clean(s);
        return s.isEmpty() ? null : s;
    }

    /** Без кольорових кодів Minecraft (§a) і зайвих пробілів і переносів. */
    private static String clean(String s) {
        return com.gummer.launcher.util.Json.noHtml(fixMojibake(s).replaceAll("§.", "")).replaceAll("\\s+", " ").trim();
    }

    /**
     * Мод зібрано з неправильним кодуванням (UTF-8 прочитано як Latin-1 і записано знову): «ÐÐµÑ...» замість
     * кирилиці. Так зіпсовано, наприклад, опис ModWhiteList. Якщо всі символи вміщаються в Latin-1, а їх байти дають
     * чистий UTF-8, повертаємо розкодоване.
     */
    static String fixMojibake(String s) {
        if (s.indexOf('Ð') < 0 && s.indexOf('Ñ') < 0 && s.indexOf('Ã') < 0) return s;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0xFF) return s;
        try {
            byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return s;
        }
    }

    /** Лише http(s): посилання з jar відкривається в браузері гравця, тож file: і подібне не пускаємо. */
    private static String cleanUrl(String url) {
        url = blankToNull(url);
        if (url == null) return null;
        String l = url.toLowerCase(Locale.ROOT);
        if (l.startsWith("http://") || l.startsWith("https://")) return url;
        return null;
    }
}
