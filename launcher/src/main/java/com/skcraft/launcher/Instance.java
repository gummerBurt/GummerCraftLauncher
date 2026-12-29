/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.common.io.Files;
import com.skcraft.launcher.launch.JavaProcessBuilder;
import com.skcraft.launcher.model.modpack.LaunchModifier;
import lombok.Data;
import lombok.Getter;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.Date;

/**
 * An instance is a profile that represents one particular installation
 * of the game, with separate files and so on.
 */
@Data
public class Instance implements Comparable<Instance> {

    private String title;
    private String name;
    private String version;
    private boolean updatePending;
    private boolean installed;
    private Date lastAccessed;
    private String icon;
    @JsonProperty("launch")
    private LaunchModifier launchModifier;
    @JsonProperty("javaRuntime")
    private String javaRuntime;
    /**
     * 04.12.2026 (тікет #230): не нижче цієї Java для збірки (мод зібрано під новішу Java, ніж просить версія гри:
     * Veinminer під Java 21 у збірці 1.20.1 на Java 17). Ставить «Новіша Java» у вікні вильоту чи помічник;
     * встановлення збірки заново ({@link #setJavaRuntime} з маніфесту) цього не скидає.
     */
    private Integer javaAtLeast;
    private InstanceSettings settings = new InstanceSettings();

    @JsonIgnore private File dir;
    @JsonIgnore private URL manifestURL;
    @JsonIgnore private int priority;
    @JsonIgnore private boolean selected;
    @JsonIgnore private boolean local;
    /** Пак є на диску, але його вже немає в успішно завантаженому списку модпаків CDN (з 1.32). */
    @JsonIgnore private boolean orphaned;
    /**
     * 17.12.2026 (тест 1.46, гаммер: в «instances» з'явилась «збірка» copy-mxrthjul лише з порожньою «minecraft»): тека
     * збірки переїхала під іншу назву (зміна версії Minecraft, «Повернутись»). Цей об'єкт ще живе у вікнах і фонових
     * задачах, і {@link #getDir()} / {@link #getContentDir()} відтворювали стару теку. Тепер, коли теки вже немає, вони її
     * не створюють.
     */
    @JsonIgnore private volatile boolean dirGone;
    /** Нова назва теки, коли {@link #dirGone}: папки збірок шукають стару збірку за нею, доки список не перечитано. */
    @JsonIgnore private volatile String dirNowNamed;
    /** Зі списку v2 (1.32+): група паків (наприклад "main"), або null. */
    @JsonIgnore private String group;
    /**
     * 17.11.2026: версія Minecraft копії чи збірки Modrinth для порядку у виборі версії (ставить InstanceList). Копія і
     * збірка стоять у розділі свого завантажувача одразу під чистою версією, з якої зроблені.
     */
    @JsonIgnore private String sortVersion;
    /** Зі списку v2: у паку є свій сервер. */
    @JsonIgnore private boolean server;
    /** Зі списку v2: рекомендована пам'ять у МБ, або null. */
    @JsonIgnore private Integer recommendedMemory;
    /** Зі списку v2 (1.32+): адреса сервера паку для «Запуск одразу на сервер» і онлайну на картці, або null. */
    @JsonIgnore private String serverAddress;
    /**
     * 17.11.2026: назва, яку гравець дав збірці у вікні «Керування збіркою» (null: звичайна назва). Зберігається в
     * instance.json; InstanceList ставить її в title після того, як назва прийшла зі списку модпаків чи версій.
     */
    private String customTitle;
    /**
     * 17.11.2026: копія збірки («Мої збірки»). Тут назва збірки, з якої вона зроблена (vanilla-1.21.1, fabric-1.20.1,
     * forge-1.16.5): тип, версія гри і завантажувач беруться з неї, а не з назви теки копії (copy-...). null: не копія.
     */
    private String copyOf;
    /**
     * 15.12.2026: не копія, а сама збірка гравця, переведена на іншу версію Minecraft (manage.GameMigrate): технічно теж
     * тека copy-... з {@link #copyOf}, але слова «копія» і «оригінал залишиться» для неї неправда.
     */
    private boolean moved;
    /**
     * 29.11.2026: скільки секунд гра цієї збірки працювала (лаунчер рахує від запуску до закриття процесу). Рахується
     * лише з цієї версії лаунчера: старий час не відновлюється. Копія збірки починає з нуля.
     */
    private long playSeconds;
    /**
     * 27.12.2026: номер цього лічильника. За ним сервер відрізняє «та сама збірка, час зріс» від «збірку встановлено знову,
     * рахунок з нуля» і додає, а не затирає. Їде разом з {@link #playSeconds}.
     */
    private String playId;
    /**
     * 29.12.2026 (гаммер: «Години в збірці ... якому аккаунту її віддати?»): Акаунт ГК, якому належить {@link #playSeconds}
     * без {@link #playBy}: той, що був в лаунчері, коли з'явився рахунок за акаунтами. Нік у нижньому регістрі.
     */
    private String playOwner;
    /** Скільки з {@link #playSeconds} награли інші акаунти цього ПК: нік у нижньому регістрі -> секунди. */
    private java.util.Map<String, Long> playBy;
    /**
     * 29.12.2026 (гаммер: «На якому аккаунті вбив дракона - на той аккаунт і значок»): скільки драконів і візерів світи
     * показували востаннє: «світ|uuid» -> «дракони візери». Лік веде {@code account.Kills}; null: ще не почато.
     */
    private java.util.Map<String, String> killSeen;
    /** Перемоги, які були до початку цього ліку, «дракони візери»: належать {@link #playOwner}. */
    private String killOld;

    /** Назва, за якою визначається тип і версія: для копії назва оригіналу, інакше власна. */
    /**
     * Java збірки: як просить версія гри, але не нижче {@link #javaAtLeast} (до найближчої Java, яку ставить лаунчер:
     * 8, 17, 21, 25). Нечислову назву (свій рантайм модпака) не чіпає. У instance.json пишеться саме поле.
     */
    @JsonIgnore
    public String getJavaRuntime() {
        // 20.12.2026 (тікет #537, GTNH 2.9.3): «Новіша Java» з вікна вильоту підняла Forge 1.7.10 до Java 17, і гра
        // падала одразу (ClassCastException у launchwrapper). Forge до 1.12.2 запускається лише на Java 8, тож тут
        // підвищення не діє, навіть якщо його колись поставили
        if (javaAtLeast != null && javaAtLeast > 8 && "8".equals(javaRuntime) && isLaunchwrapperForge()) return javaRuntime;
        return raiseJava(javaRuntime, javaAtLeast);
    }

    /** Forge на Minecraft 1.12.2 і старших (launchwrapper): працює лише на Java 8. */
    @JsonIgnore
    public boolean isLaunchwrapperForge() {
        try {
            String section = com.gummer.launcher.manage.InstanceCopies.sectionOf(this);
            if (!com.gummer.launcher.forge.ForgeVersions.Kind.FORGE.group.equals(section)) return false;
            String mc = com.gummer.launcher.manage.InstanceCopies.minecraftVersionOf(this);
            java.util.regex.Matcher m = mc == null ? null : java.util.regex.Pattern.compile("^1\\.(\\d+)").matcher(mc);
            return m != null && m.find() && Integer.parseInt(m.group(1)) <= 12;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String raiseJava(String runtime, Integer atLeast) {
        if (atLeast == null || atLeast <= 0 || runtime == null || !runtime.trim().matches("[0-9]+")) return runtime;
        int have = Integer.parseInt(runtime.trim());
        if (have >= atLeast) return runtime;
        for (int c : new int[]{8, 17, 21, 25}) if (c >= atLeast) return String.valueOf(c);
        return String.valueOf(atLeast);
    }

    @JsonIgnore
    public String getKindName() {
        return copyOf != null && !copyOf.isEmpty() ? copyOf : name;
    }

    /** Копія збірки, зроблена гравцем (тека copy-...). */
    @JsonIgnore
    public boolean isCopy() {
        return copyOf != null && !copyOf.isEmpty();
    }

    /** Пак вкладки Vanilla: чиста версія Minecraft з маніфесту Mojang (назва vanilla-&lt;версія&gt;). */
    @JsonIgnore
    public boolean isVanilla() {
        return com.gummer.launcher.vanilla.VanillaVersions.isVanilla(this);
    }

    /** 1.33, розділ Fabric: чистий Minecraft з Fabric Loader (назва fabric-&lt;версія&gt;). */
    @JsonIgnore
    public boolean isFabric() {
        return com.gummer.launcher.fabric.FabricVersions.isFabric(this);
    }

    /** 1.33, розділи Forge і NeoForge: чистий Minecraft з Forge чи NeoForge (назва forge-, neoforge-&lt;версія&gt;). */
    @JsonIgnore
    public boolean isForgeLike() {
        return com.gummer.launcher.forge.ForgeVersions.kindOf(this) != null;
    }

    /** 1.33, розділ Quilt: чистий Minecraft з Quilt Loader (назва quilt-&lt;версія&gt;). */
    @JsonIgnore
    public boolean isQuilt() {
        return com.gummer.launcher.quilt.QuiltVersions.isQuilt(this);
    }

    /** 1.33: збірка, імпортована з файлу Modrinth .mrpack (назва mrpack-&lt;назва&gt;). */
    @JsonIgnore
    public boolean isMrpack() {
        return com.gummer.launcher.modrinth.MrpackPacks.isMrpackName(getKindName());
    }

    /** Чистий Minecraft з завантажувачем модів (Fabric, Quilt, Forge, NeoForge): моди гравець кладе сам. */
    @JsonIgnore
    public boolean isLoaderPack() {
        return isFabric() || isQuilt() || isForgeLike();
    }

    /** 14.12.2026, розділ «Vanilla (Rust)»: клієнт Horizon на Rust (тека horizon), див. com.gummer.launcher.horizon.Horizon. */
    @JsonIgnore
    public boolean isHorizon() {
        return com.gummer.launcher.horizon.Horizon.isHorizon(this);
    }

    /**
     * 14.12.2026: Vanilla або «Vanilla (Rust)»: гра без завантажувача модів Java. Там, де лаунчер вирішує, чи показувати
     * моди, шейдери, Modrinth, підбір версій модів, пам'ять під моди.
     */
    @JsonIgnore
    public boolean isVanillaLike() {
        // 17.12.2026 (тест 1.46, гаммер: «дві ваніли поводяться як модовані збірки»): ваніль, імпортована з іншого
        // лаунчера, це збірка .mrpack без завантажувача; без цього в неї були «Моди» і вікно модів
        return isVanilla() || isHorizon() || com.gummer.launcher.modrinth.MrpackPacks.isPlainVanilla(this);
    }

    /** Версія, яку лаунчер збирає сам з Mojang (Vanilla, Vanilla (Rust), завантажувачі, збірки .mrpack), а не модпак з нашого CDN. */
    @JsonIgnore
    public boolean isBuiltIn() {
        return isVanilla() || isHorizon() || isLoaderPack() || isMrpack();
    }

    /**
     * Get the tile of the instance, which might be the same as the
     * instance name if no title is set.
     *
     * @return a title
     */
    public String getTitle() {
        // 17.11.2026 (власник: «нехай гравець може змінити назву, іконку та бекграунд усіх скачаних збірок, крім збірок
        // гаммеркрафту та сталдейз»): своя назва гравця сильніша за назву, яку ставлять список версій і маніфест при
        // кожному оновленні (VanillaVersions.buildManifest і т. ін.). Модпаки з нашого CDN своєї назви не мають.
        if (customTitle != null && !customTitle.trim().isEmpty() && (isBuiltIn() || isCopy())) return customTitle.trim();
        return title != null ? title : name;
    }

    /**
     * Update the given process builder with launch settings that are
     * specific to this instance.
     *
     * @param builder the process builder
     */
    public void modify(JavaProcessBuilder builder) {
        if (launchModifier != null) {
            launchModifier.modify(builder);
        }
    }

    /**
     * Get the instance directory, creating it if possible.
     *
     * @return the directory
     * @see #getContentDir() where game files are stored
     */
    /**
     * 17.11.2026: тека збірки без звертання до диска. {@link #getDir()} щоразу створює теку (createParentDirs + mkdir), а
     * малювання списку збірок кликало його десятки разів на кадр (бейдж оновлень, mrpack.json): для читання брати це.
     */
    public File peekDir() {
        return dir;
    }

    public File getDir() {
        // 28.11.2026 (власник: «прокрутка списків, швидке перемикання між модпаками» гальмують): тека вже є, тож без
        // createParentDirs (канонізує шлях) і mkdir; замір: список 236x716 малювався 34 мс на кадр, з них більше
        // половини тут (FriendReady, значки рядків). Один stat замість кількох звертань
        if (dir.isDirectory() || dirGone) return dir;
        try {
            Files.createParentDirs(dir);
            dir.mkdir();
        } catch (IOException ignored) {
        }
        return dir;
    }

    /** Тека цієї збірки переїхала під іншу назву: старої теки більше не створювати (див. {@link #dirGone}). */
    @JsonIgnore
    public void markDirGone(String now) {
        dirNowNamed = now;
        dirGone = true;
    }

    /** Назва, під якою ця збірка лежить зараз: нова назва теки після переїзду, інакше своя. */
    @JsonIgnore
    public String currentName() {
        String n = dirNowNamed;
        return n != null ? n : getName();
    }

    /**
     * Get the file for the directory where Minecraft's game files are
     * stored, including user files (screenshots, etc.).
     *
     * @return the content directory, which may not exist
     */
    @JsonIgnore
    public File getContentDir() {
        File dir = new File(this.dir, "minecraft");
        if (this.dir == null || dir.isDirectory() || dirGone) return dir; // 29.11.2026: рядок без теки (Modrinth): не створювати «minecraft» у робочій теці
 // 28.11.2026: як getDir, без звертань до диска, коли тека вже є
        try {
            Files.createParentDirs(dir);
            dir.mkdir();
        } catch (IOException ignored) {
        }
        return dir;
    }

    /**
     * 29.12.2026: тека гри, як {@link #getContentDir()}, але на диску нічого не створюється. Для читання, а надто в обході
     * всього каталогу: з 1.47 пошук скріншотів створював порожню теку кожній версії Minecraft, понад тисячу за раз.
     */
    public File peekContentDir() {
        return new File(dir, "minecraft");
    }

    /**
     * Get the file for the package manifest.
     *
     * @return the manifest path, which may not exist
     */
    @JsonIgnore
    public File getManifestPath() {
        return new File(getDir(), "manifest.json");
    }

    /**
     * Get the file for the Minecraft version manfiest file.
     *
     * @return the version path, which may not exist
     */
    @JsonIgnore
    public File getVersionPath() {
        return new File(getDir(), "version.json");
    }

    /**
     * Get the file for the custom JAR file.
     *
     * @return the JAR file, which may not exist
     */
    @JsonIgnore
    public File getCustomJarPath() {
        return new File(getContentDir(), "custom_jar.jar");
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public int hashCode() {
        return super.hashCode();
    }

    @Override
    public boolean equals(Object other) {
        return super.equals(other);
    }

    /**
     * Порядок у списку (з 1.32): покинуті паки в кінці; далі пріоритет зі списку модпаків (більший вище);
     * далі версія Minecraft з назви паку, від новішої до старішої, числами (26.2 вище 1.21, 1.21 вище 1.9);
     * далі назва. До 1.32 встановлені паки йшли першими за датою запуску, а решта за пріоритетом, тож список
     * виглядав випадковим. Останній вибраний пак і так запам'ятовується (Configuration.lastInstance).
     */
    @Override
    public int compareTo(Instance o) {
        if (orphaned != o.orphaned) {
            return orphaned ? 1 : -1;
        }
        if (priority != o.priority) {
            return priority > o.priority ? -1 : 1;
        }
        // 13.12.2026: першоквітневі версії Vanilla окремим блоком між звичайними і «музеєм», за часом виходу
        int aa = com.gummer.launcher.vanilla.VanillaVersions.aprilIndex(this);
        int ab = com.gummer.launcher.vanilla.VanillaVersions.aprilIndex(o);
        int ma = com.gummer.launcher.vanilla.VanillaVersions.museumIndex(this);
        int mb = com.gummer.launcher.vanilla.VanillaVersions.museumIndex(o);
        int bandA = ma >= 0 ? 2 : aa >= 0 ? 1 : 0, bandB = mb >= 0 ? 2 : ab >= 0 ? 1 : 0;
        if (bandA != bandB) {
            return Integer.compare(bandA, bandB);
        }
        if (aa != ab) {
            return Integer.compare(aa, ab);
        }
        // «музей» Vanilla (з 16.11.2026): після звичайних версій, у порядку Mojang
        if (ma != mb && (ma < 0 || mb < 0)) {
            return ma < 0 ? -1 : 1;
        }
        if (ma != mb) {
            return Integer.compare(ma, mb);
        }
        int byVersion = compareVersions(versionOf(o), versionOf(this));
        if (byVersion != 0) {
            return byVersion;
        }
        // 17.11.2026: снапшоти наступної версії одразу під останнім релізом (і його копіями), від новішого; з 14.12.2026 і
        // старі снапшоти під релізом, до якого вони вийшли (versionOf бере його версію)
        int sa = com.gummer.launcher.vanilla.VanillaVersions.snapshotIndex(this);
        int sb = com.gummer.launcher.vanilla.VanillaVersions.snapshotIndex(o);
        if (sa != sb) {
            if (sa < 0 || sb < 0) return sa < 0 ? -1 : 1;
            return Integer.compare(sa, sb);
        }
        // 17.11.2026: чиста версія перша, під нею її копії і збірки Modrinth (за назвою)
        boolean da = isCopy() || isMrpack(), db = o.isCopy() || o.isMrpack();
        if (da != db) {
            return da ? 1 : -1;
        }
        String a = title != null ? title : (name != null ? name : "");
        String b = o.title != null ? o.title : (o.name != null ? o.name : "");
        return a.compareToIgnoreCase(b);
    }

    /** Версія Minecraft з назви паку (main-1.19.3 -> [1, 19, 3]), або з заголовка; немає -> порожній масив. */
    public static int[] versionOf(Instance instance) {
        // снапшот 26.4 стоїть за версією останнього релізу (26.3), а не вище за нього (17.11.2026)
        String snapshotBase = com.gummer.launcher.vanilla.VanillaVersions.snapshotBase(instance);
        if (snapshotBase != null) {
            int[] s = parseVersion(snapshotBase);
            if (s.length > 0) return s;
        }
        if (instance.sortVersion != null) {
            int[] s = parseVersion(instance.sortVersion);
            if (s.length > 0) return s;
        }
        int[] v = parseVersion(instance.getKindName());
        return v.length > 0 ? v : parseVersion(instance.getTitle());
    }

    static int[] parseVersion(String text) {
        if (text == null) {
            return new int[0];
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)+)").matcher(text);
        if (!m.find()) {
            return new int[0];
        }
        String[] parts = m.group(1).split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    /** Порівняння версій покомпонентно; пак без версії вважається найстарішим. */
    static int compareVersions(int[] a, int[] b) {
        if (a.length == 0 || b.length == 0) {
            return Integer.compare(a.length == 0 ? 0 : 1, b.length == 0 ? 0 : 1);
        }
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    /**
     * Get the raw name of the instance.
     *
     * @return a raw instance name as String
     */
    @JsonIgnore public String getRawName() {
        return name;
    }

    /**
     * Get the raw version of the instance.
     *
     * @return a raw instance version as String
     */
    @JsonIgnore public String getRawVersion() {
        return version;
    }

    /**
     * Get the icon of the instance.
     *
     * @return a icon file name
     */
    public String getIcon() {
        return icon;
    }

}
