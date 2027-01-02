/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher;

import com.fasterxml.jackson.core.type.TypeReference;
import com.gummer.launcher.swing.SwingExtras;
import com.skcraft.concurrency.DefaultProgress;
import com.skcraft.concurrency.ProgressObservable;
import com.gummer.launcher.model.java.JavaManifest;
import com.skcraft.launcher.model.modpack.ManifestInfo;
import com.skcraft.launcher.model.modpack.PackageList;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.SharedLocale;
import lombok.Getter;
import lombok.NonNull;
import lombok.extern.java.Log;
import org.apache.commons.io.filefilter.DirectoryFileFilter;

import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.net.URL;
import java.util.*;
import java.util.concurrent.Callable;

import static com.skcraft.launcher.LauncherUtils.concat;

/**
 * Stores the list of instances.
 */
@Log
public class InstanceList {

    private final Launcher launcher;
    @Getter
    private final List<Instance> instances = new ArrayList<Instance>();

    @Getter
    private HashMap<String, JavaManifest[]> javaVersions = new HashMap<>();

    /** 1.32.2: маніфест Java для всіх ОС (Apple Silicon бере Java для Intel під старі версії гри, див. MacRosetta). */
    private HashMap<String, HashMap<String, JavaManifest[]>> allJavaVersions = new HashMap<>();

    /** Назви груп паків зі списку v2 (id групи -> назва для картки), порожньо для списку v1. */
    @Getter
    private Map<String, String> groupTitles = new LinkedHashMap<String, String>();

    /** Описи груп зі списку v2 (id групи -> опис для другого рядка картки). */
    @Getter
    private Map<String, String> groupSubtitles = new LinkedHashMap<String, String>();

    /** 1.32: список модпаків не завантажився, показано збережену копію (немає інтернету чи CDN недоступний). */
    @Getter
    private volatile boolean offline;

    /** 1.32.2: версії Java для заданої ОС (поточна ОС: те саме, що getJavaVersions). */
    public Map<String, JavaManifest[]> getJavaVersionsFor(String os) throws Exception {
        if (os.equals(Environment.getInstance().getMojangOs())) return javaVersions;
        HashMap<String, JavaManifest[]> versions = allJavaVersions.get(os);
        return versions != null ? versions : new HashMap<String, JavaManifest[]>();
    }

    /** Копія останнього вдалого списку Java. */
    private static final String JAVA_CACHE = "java_versions_cache.json";

    /**
     * Завантажити список Java.
     * 01.01.2027 (тікет #812): список читався лише разом зі списком збірок на старті. Один обрив у ту мить, і до перезапуску
     * лаунчера кожне встановлення закінчувалось «Не вдалось завантажити список Java», хоч інтернет уже був: 11 спроб
     * поспіль. Тепер його просить ще раз саме встановлення ({@link #retryJavaVersions}), а без мережі є копія на диску.
     */
    private void loadJavaVersions() throws Exception {
        String json = HttpRequest.get(launcher.getJavaManifestURL()).execute().expectResponseCode(200).returnContent().asString("UTF-8");
        useJavaVersions(json);
        try {
            java.nio.file.Files.write(new File(launcher.getBaseDir(), JAVA_CACHE).toPath(), json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            log.info("Could not keep a copy of the Java versions: " + e);
        }
    }

    void useJavaVersions(String json) throws Exception {
        HashMap<String, HashMap<String, JavaManifest[]>> all = com.gummer.launcher.util.Json.newMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .readValue(json, new TypeReference<HashMap<String, HashMap<String, JavaManifest[]>>>() {
                });
        HashMap<String, JavaManifest[]> mine = all.get(Environment.getInstance().getMojangOs());
        allJavaVersions = all;
        if (mine == null) throw new Exception("Unable to find a correct Java version for your os/arch: Not available in the manifest");
        javaVersions = mine;
    }

    /** Перед встановленням, коли списку Java немає: ще одна спроба, а тоді копія з диска. Не з потоку інтерфейсу. */
    public void retryJavaVersions() {
        if (!allJavaVersions.isEmpty()) return;
        try {
            loadJavaVersions();
            log.info("The Java versions were downloaded on the second try");
        } catch (Exception e) {
            log.log(java.util.logging.Level.WARNING, "The Java versions are still unavailable", e);
            File saved = new File(launcher.getBaseDir(), JAVA_CACHE);
            if (!saved.isFile()) return;
            try {
                useJavaVersions(new String(java.nio.file.Files.readAllBytes(saved.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                log.info("Using the saved copy of the Java versions");
            } catch (Exception bad) {
                log.info("The saved copy of the Java versions is unreadable: " + bad);
            }
        }
    }

    private static final String PACKAGE_CACHE = "packages_cache.json";

    /** Файл packages_cache.json. */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public static class PackageCache {
        public String url;
        public String savedAt;
        public PackageList list;
    }

    /**
     * Create a new instance list.
     *
     * @param launcher the launcher
     */
    public InstanceList(@NonNull Launcher launcher) {
        this.launcher = launcher;
    }

    /**
     * Get the instance at a particular index.
     *
     * @param index the index
     * @return the instance
     */
    public synchronized Instance get(int index) {
        return instances.get(index);
    }

    /**
     * Get the number of instances.
     *
     * @return the number of instances
     */
    public synchronized int size() {
        return instances.size();
    }

    /**
     * Create a worker that loads the list of instances from disk and from
     * the remote list of packages.
     *
     * @return the worker
     */
    public Enumerator createEnumerator() {
        return new Enumerator(false);
    }

    /**
     * 16.11.2026: {@code cacheOnly} - без мережі, лише з кешів на диску (packages_cache.json, *_versions.json тощо),
     * щоб вікно відкрилось одразу повним; справжнє оновлення списку потім у фоні. Кешу збірок немає: помилка.
     */
    public Enumerator createEnumerator(boolean cacheOnly) {
        return new Enumerator(cacheOnly);
    }

    /**
     * Get a list of selected instances.
     *
     * @return a list of instances
     */
    public synchronized List<Instance> getSelected() {
        List<Instance> selected = new ArrayList<Instance>();
        for (Instance instance : instances) {
            if (instance.isSelected()) {
                selected.add(instance);
            }
        }

        return selected;
    }

    /**
     * Sort the list of instances.
     */
    public synchronized void sort() {
        Collections.sort(instances);
    }

    public final class Enumerator implements Callable<InstanceList>, ProgressObservable {
        private ProgressObservable progress = new DefaultProgress(-1, null);
        private final boolean cacheOnly;

        private Enumerator(boolean cacheOnly) {
            this.cacheOnly = cacheOnly;
        }

        @Override
        public InstanceList call() throws Exception {
            if (!cacheOnly) return enumerate();
            // без збереженого списку збірок швидкий показ був би неповним (лише встановлені), а потім стрибав би
            if (readPackageCache() == null) throw new IOException("No saved modpack list for a cache-only pass");
            HttpRequest.setCacheOnly(true);
            try {
                InstanceList result = enumerate();
                InstanceList.this.offline = false; // це не «немає інтернету», а лише швидкий перший показ
                return result;
            } finally {
                HttpRequest.setCacheOnly(false);
            }
        }

        private InstanceList enumerate() throws Exception {
            // display local system info on debug
            SwingExtras.logDebugMessage(launcher,"system information",
                "\n   os.name: " + System.getProperty("os.name") +
                "\n   os.version: " + System.getProperty("os.version") +
                "\n   os.arch: " + System.getProperty("os.arch") +
                "\n   java.specification.version: " + System.getProperty("java.specification.version") +
                "\n   java.runtime.version: " + System.getProperty("java.runtime.version") +
                "\n   java.version.date: " + System.getProperty("java.version.date") +
                "\n   java.vm.vendor: " + System.getProperty("java.vm.vendor") +
                "\n   java.vm.name: " + System.getProperty("java.vm.name")
            );

            log.info("Enumerating instance list...");
            progress = new DefaultProgress(0, SharedLocale.tr("instanceLoader.loadingLocal"));

            List<Instance> local = new ArrayList<Instance>();
            List<Instance> remote = new ArrayList<Instance>();

            // раз за запуск і на самому початку, поки ще ніщо не встановлюється
            final boolean sweep = SWEPT.compareAndSet(false, true);
            File[] dirs = launcher.getInstancesDir().listFiles((FileFilter) DirectoryFileFilter.INSTANCE);
            if (dirs != null) {
                for (File dir : dirs) {
                    if (!com.gummer.launcher.modrinth.MrpackPacks.ENABLED
                            && com.gummer.launcher.modrinth.MrpackPacks.isMrpackName(dir.getName())) continue; // до 1.34
                    if (com.gummer.launcher.install.Downloads.isMaking(dir.getName())) continue; // 29.12.2026: ще складається у фоні
                    File file = new File(dir, "instance.json");
                    // 17.11.2026 ~23:15: «примарна» тека (без instance.json, лише порожні теки і updates-check.json) лишилась
                    // від перевірки «чи вже є мод» у ще не встановленій версії; це не збірка, версія лишається не встановленою
                    if (!file.exists() && isPhantom(dir)) {
                        if (sweep) dropEmpty(dir, System.currentTimeMillis());
                        continue;
                    }
                    Instance instance = Persistence.load(file, Instance.class);
                    instance.setDir(dir);
                    instance.setName(dir.getName());
                    instance.setSelected(true);
                    instance.setLocal(true);
                    if (instance.isCopy() || (instance.isMrpack() && com.gummer.launcher.manage.InstanceCopies.sectionOf(instance) != null)) {
                        // 17.11.2026 (власник: «модпаки та копії модпаків мають потрапляти не в ліве меню, а в список
                        // збірок, під оригінальною, чистою версією»): копія і збірка Modrinth стоять у виборі версії
                        // розділу свого завантажувача (копія Forge 1.16.5 у Forge одразу під 1.16.5), зі своєю назвою.
                        // Копія модпака GummerCraft це Fabric, тож вона у Fabric. Розділи зліва лише StalDayZ,
                        // GummerCraft, Vanilla і завантажувачі.
                        if (instance.isMrpack() && !com.gummer.launcher.modrinth.MrpackPacks.ENABLED) continue; // до 1.34
                        String section = com.gummer.launcher.manage.InstanceCopies.sectionOf(instance);
                        instance.setGroup(section != null ? section : instance.getName());
                        instance.setTitle(instance.isCopy() ? com.gummer.launcher.manage.InstanceCopies.defaultTitleOf(instance)
                                : com.gummer.launcher.modrinth.MrpackPacks.titleOf(instance));
                        instance.setPriority(com.gummer.launcher.manage.InstanceCopies.sectionPriority(section));
                        instance.setSortVersion(com.gummer.launcher.manage.InstanceCopies.minecraftVersionOf(instance));
                    } else if (instance.isVanilla()) {
                        // вкладка Vanilla: група і назва відомі з назви теки, навіть без інтернету
                        instance.setGroup(com.gummer.launcher.vanilla.VanillaVersions.GROUP);
                        instance.setTitle(com.gummer.launcher.vanilla.VanillaVersions.titleOf(
                                com.gummer.launcher.vanilla.VanillaVersions.versionIdOf(instance)));
                    } else if (instance.isHorizon()) {
                        // 14.12.2026: «Vanilla (Rust)», клієнт Horizon, одразу під Vanilla
                        instance.setGroup(com.gummer.launcher.horizon.Horizon.GROUP);
                        instance.setTitle(com.gummer.launcher.horizon.Horizon.title());
                        instance.setPriority(-1);
                    } else if (instance.isFabric()) {
                        instance.setGroup(com.gummer.launcher.fabric.FabricVersions.GROUP);
                        instance.setTitle(com.gummer.launcher.fabric.FabricVersions.titleOf(
                                com.gummer.launcher.fabric.FabricVersions.versionIdOf(instance)));
                        instance.setPriority(-2); // під Vanilla і Vanilla (Rust)
                    } else if (instance.isForgeLike()) {
                        com.gummer.launcher.forge.ForgeVersions.Kind kind = com.gummer.launcher.forge.ForgeVersions.kindOf(instance);
                        instance.setGroup(kind.group);
                        instance.setTitle(com.gummer.launcher.forge.ForgeVersions.titleOf(kind, com.gummer.launcher.forge.ForgeVersions.versionIdOf(instance)));
                        instance.setPriority(kind == com.gummer.launcher.forge.ForgeVersions.Kind.FORGE ? -4 : -5); // під Fabric і Quilt
                    } else if (instance.isQuilt()) {
                        instance.setGroup(com.gummer.launcher.quilt.QuiltVersions.GROUP);
                        instance.setTitle(com.gummer.launcher.quilt.QuiltVersions.titleOf(com.gummer.launcher.quilt.QuiltVersions.versionIdOf(instance)));
                        instance.setPriority(-3); // під Fabric
                    } else if (instance.isMrpack()) {
                        // збірка з Modrinth: окремий рядок (група = назва паку), під усіма розділами
                        instance.setGroup(instance.getName());
                        instance.setTitle(com.gummer.launcher.modrinth.MrpackPacks.titleOf(instance));
                        instance.setPriority(-10);
                    }
                    com.gummer.launcher.util.PlaySession.recover(instance); // 27.12.2026: сеанс, який минулий лаунчер не дорахував
                    local.add(instance);

                    log.info(instance.getName() + " local instance found at " + dir.getAbsolutePath());
                }
            }

            progress = new DefaultProgress(0.3, SharedLocale.tr("instanceLoader.checkingRemote"));
            InstanceList.this.offline = false;

            // 1.32: вкладка Vanilla, релізи з маніфесту Mojang. Окремо від списку модпаків: його помилка не ховає ванілу
            // і навпаки. Без інтернету: збережений список (vanilla_versions.json) або лише встановлені версії.
            Set<String> vanillaNames = new HashSet<String>();
            List<com.gummer.launcher.vanilla.VanillaVersions.Release> releases = new ArrayList<com.gummer.launcher.vanilla.VanillaVersions.Release>();
            // з «музеєм»: копія може бути зроблена і зі старої версії Vanilla (17.11.2026)
            List<com.gummer.launcher.vanilla.VanillaVersions.Release> allReleases = new ArrayList<com.gummer.launcher.vanilla.VanillaVersions.Release>();
            try {
                List<com.gummer.launcher.vanilla.VanillaVersions.Release> all = com.gummer.launcher.vanilla.VanillaVersions.releases(launcher);
                allReleases.addAll(all);
                // завантажувачі (Fabric, Quilt, Forge, NeoForge, mrpack) лише з 1.7.10, «музей» тільки у Vanilla
                for (com.gummer.launcher.vanilla.VanillaVersions.Release r : all) {
                    if (!r.museum && !r.snapshot) releases.add(r); // снапшоти лише у Vanilla (17.11.2026)
                }
                for (com.gummer.launcher.vanilla.VanillaVersions.Release r : all) {
                    String vname = com.gummer.launcher.vanilla.VanillaVersions.nameOf(r.id);
                    Instance found = null;
                    for (Instance instance : local) {
                        if (instance.getName().equalsIgnoreCase(vname)) found = instance;
                    }
                    URL vurl = new URL(r.url);
                    if (found != null) {
                        found.setManifestURL(vurl); // і старий снапшот, якщо стоїть: без адреси не оновився б
                    } else if (!r.listed) {
                        continue; // з 14.12.2026 усі версії listed (старі снапшоти в групі «Снапшоти»)
                    } else {
                        File dir = new File(launcher.getInstancesDir(), vname);
                        // через Persistence.load, як і паки з CDN: інакше Updater не може записати instance.json
                        // («Cannot persist unbound object») і установка ванільної версії падає одразу
                        Instance instance = Persistence.load(new File(dir, "instance.json"), Instance.class);
                        instance.setDir(dir);
                        instance.setName(vname);
                        instance.setTitle(com.gummer.launcher.vanilla.VanillaVersions.titleOf(r.id));
                        instance.setVersion(r.id);
                        instance.setGroup(com.gummer.launcher.vanilla.VanillaVersions.GROUP);
                        instance.setSelected(false);
                        instance.setManifestURL(vurl);
                        instance.setUpdatePending(true);
                        instance.setLocal(false);
                        remote.add(instance);
                    }
                    if (r.listed) vanillaNames.add(vname.toLowerCase(Locale.ROOT));
                }
                log.info(vanillaNames.size() + " vanilla version(s) listed");
            } catch (Exception e) {
                log.log(java.util.logging.Level.WARNING, "The vanilla version list is unavailable", e);
            }

            // 14.12.2026: розділ «Vanilla (Rust)» одразу під Vanilla: одна збірка, клієнт Horizon (Minecraft на Rust) з грою
            // тієї версії, яку він вимагає (26.3), див. com.gummer.launcher.horizon.Horizon
            if (com.gummer.launcher.horizon.Horizon.supported()) {
                try {
                    String mc = com.gummer.launcher.horizon.Horizon.minecraft(launcher);
                    com.gummer.launcher.vanilla.VanillaVersions.Release hr = null;
                    for (com.gummer.launcher.vanilla.VanillaVersions.Release r : allReleases) {
                        if (r.id.equals(mc)) hr = r;
                    }
                    if (hr != null) {
                        String hname = com.gummer.launcher.horizon.Horizon.NAME;
                        Instance found = null;
                        for (Instance instance : local) {
                            if (instance.getName().equalsIgnoreCase(hname)) found = instance;
                        }
                        URL vurl = new URL(hr.url);
                        if (found != null) {
                            found.setManifestURL(vurl);
                        } else {
                            File dir = new File(launcher.getInstancesDir(), hname);
                            Instance instance = Persistence.load(new File(dir, "instance.json"), Instance.class);
                            instance.setDir(dir);
                            instance.setName(hname);
                            instance.setTitle(com.gummer.launcher.horizon.Horizon.title());
                            instance.setVersion(mc);
                            instance.setGroup(com.gummer.launcher.horizon.Horizon.GROUP);
                            instance.setPriority(-1);
                            instance.setSelected(false);
                            instance.setManifestURL(vurl);
                            instance.setUpdatePending(true);
                            instance.setLocal(false);
                            remote.add(instance);
                        }
                    } else {
                        log.warning("Horizon needs Minecraft " + mc + ", which is not in the vanilla list");
                    }
                } catch (Exception e) {
                    log.log(java.util.logging.Level.WARNING, "Could not list Vanilla (Rust)", e);
                }
            }

            // 1.33: розділ Fabric, версії Minecraft, які є і в Mojang, і в Fabric (meta.fabricmc.net)
            try {
                List<String> games = com.gummer.launcher.fabric.FabricVersions.games(launcher);
                int n = 0;
                for (com.gummer.launcher.vanilla.VanillaVersions.Release r : releases) {
                    if (!games.contains(r.id)) continue;
                    String fname = com.gummer.launcher.fabric.FabricVersions.nameOf(r.id);
                    n++;
                    Instance found = null;
                    for (Instance instance : local) {
                        if (instance.getName().equalsIgnoreCase(fname)) found = instance;
                    }
                    URL vurl = new URL(r.url);
                    if (found != null) {
                        found.setManifestURL(vurl);
                    } else {
                        File dir = new File(launcher.getInstancesDir(), fname);
                        Instance instance = Persistence.load(new File(dir, "instance.json"), Instance.class);
                        instance.setDir(dir);
                        instance.setName(fname);
                        instance.setTitle(com.gummer.launcher.fabric.FabricVersions.titleOf(r.id));
                        instance.setVersion(r.id);
                        instance.setGroup(com.gummer.launcher.fabric.FabricVersions.GROUP);
                        instance.setPriority(-2);
                        instance.setSelected(false);
                        instance.setManifestURL(vurl);
                        instance.setUpdatePending(true);
                        instance.setLocal(false);
                        remote.add(instance);
                    }
                }
                log.info(n + " Fabric version(s) listed");
            } catch (Exception e) {
                log.log(java.util.logging.Level.WARNING, "The Fabric version list is unavailable", e);
            }

            // 1.33: розділ Quilt (як Fabric, meta.quiltmc.org)
            try {
                List<String> games = com.gummer.launcher.quilt.QuiltVersions.games(launcher);
                int n = 0;
                for (com.gummer.launcher.vanilla.VanillaVersions.Release r : releases) {
                    if (!games.contains(r.id)) continue;
                    String qname = com.gummer.launcher.quilt.QuiltVersions.nameOf(r.id);
                    n++;
                    Instance found = null;
                    for (Instance instance : local) {
                        if (instance.getName().equalsIgnoreCase(qname)) found = instance;
                    }
                    URL vurl = new URL(r.url);
                    if (found != null) {
                        found.setManifestURL(vurl);
                    } else {
                        File dir = new File(launcher.getInstancesDir(), qname);
                        Instance instance = Persistence.load(new File(dir, "instance.json"), Instance.class);
                        instance.setDir(dir);
                        instance.setName(qname);
                        instance.setTitle(com.gummer.launcher.quilt.QuiltVersions.titleOf(r.id));
                        instance.setVersion(r.id);
                        instance.setGroup(com.gummer.launcher.quilt.QuiltVersions.GROUP);
                        instance.setPriority(-3);
                        instance.setSelected(false);
                        instance.setManifestURL(vurl);
                        instance.setUpdatePending(true);
                        instance.setLocal(false);
                        remote.add(instance);
                    }
                }
                log.info(n + " Quilt version(s) listed");
            } catch (Exception e) {
                log.log(java.util.logging.Level.WARNING, "The Quilt version list is unavailable", e);
            }

            // 1.33: збірки .mrpack: адреса JSON версії Mojang за версією з mrpack.json; 17.11.2026: так само копії збірок
            for (Instance instance : local) {
                if (!instance.isMrpack() && !instance.isCopy()) continue;
                String mc = com.gummer.launcher.manage.InstanceCopies.minecraftVersionOf(instance);
                for (com.gummer.launcher.vanilla.VanillaVersions.Release r : allReleases) {
                    if (r.id.equals(mc)) {
                        try {
                            instance.setManifestURL(new URL(r.url));
                        } catch (java.net.MalformedURLException e) {
                            log.log(java.util.logging.Level.WARNING, "Bad Mojang URL " + r.url, e);
                        }
                    }
                }
            }

            // 1.33: розділи Forge (1.7.10 і новіші) і NeoForge, версії Minecraft, які є і в Mojang, і в maven завантажувача
            for (com.gummer.launcher.forge.ForgeVersions.Kind kind : com.gummer.launcher.forge.ForgeVersions.Kind.values()) {
                try {
                    java.util.Map<String, List<String>> lv = com.gummer.launcher.forge.ForgeVersions.versions(launcher, kind);
                    int n = 0;
                    for (com.gummer.launcher.vanilla.VanillaVersions.Release r : releases) {
                        if (!lv.containsKey(r.id)) continue;
                        String fname = com.gummer.launcher.forge.ForgeVersions.nameOf(kind, r.id);
                        n++;
                        Instance found = null;
                        for (Instance instance : local) {
                            if (instance.getName().equalsIgnoreCase(fname)) found = instance;
                        }
                        URL vurl = new URL(r.url);
                        if (found != null) {
                            found.setManifestURL(vurl);
                        } else {
                            File dir = new File(launcher.getInstancesDir(), fname);
                            Instance instance = Persistence.load(new File(dir, "instance.json"), Instance.class);
                            instance.setDir(dir);
                            instance.setName(fname);
                            instance.setTitle(com.gummer.launcher.forge.ForgeVersions.titleOf(kind, r.id));
                            instance.setVersion(r.id);
                            instance.setGroup(kind.group);
                            instance.setPriority(kind == com.gummer.launcher.forge.ForgeVersions.Kind.FORGE ? -4 : -5);
                            instance.setSelected(false);
                            instance.setManifestURL(vurl);
                            instance.setUpdatePending(true);
                            instance.setLocal(false);
                            remote.add(instance);
                        }
                    }
                    log.info(n + " " + kind.title + " version(s) listed");
                } catch (Exception e) {
                    log.log(java.util.logging.Level.WARNING, "The " + kind.title + " version list is unavailable", e);
                }
            }

            try {
                loadJavaVersions();
            } catch (Exception e) {
                // Без маніфесту Java список модпаків однаково показуємо: грати можна з уже встановленою Java,
                // а помилку про Java гравець побачить лише при встановленні модпаку (Updater). До 1.32 тут кидалась
                // помилка, і недоступний маніфест Java ховав увесь список модпаків.
                // 12.12.2026 (тікети #355, #356): у швидкому проході лише з кешу мережу свідомо пропущено, це не збій.
                // Раніше тут був WARNING зі стеком у кожному лозі, і розбір звернень брав його за причину вильоту
                if (e instanceof HttpRequest.CacheOnlySkipped) {
                    log.info("Cache-only pass: Java versions will be read on the full pass");
                } else {
                    log.log(java.util.logging.Level.WARNING, "The Java versions could not be downloaded, continuing with the modpack list", e);
                }
            }

            try {
                // 1.32+: спершу список v2 (ті самі паки + group, server, recommendedMemory). Не вдалося з будь-якої
                // причини: старий список v1, як у 1.31. Так лаунчер працює, навіть поки v2 не викладено на CDN.
                URL packagesURL = null;
                PackageList packages = null;
                URL packagesV2URL = launcher.getPackagesURLV2();
                if (packagesV2URL != null) {
                    try {
                        packages = fetchPackageList(packagesV2URL);
                        if (packages.getPackages() == null) {
                            throw new IOException("The modpack list v2 has no packages");
                        }
                        packagesURL = packagesV2URL;
                        log.info("Using the modpack list v2");
                    } catch (InterruptedException e) {
                        throw e;
                    } catch (Exception e) {
                        if (e instanceof HttpRequest.CacheOnlySkipped) {
                            log.info("Cache-only pass: the modpack list v2 is not cached, trying v1");
                        } else {
                            log.log(java.util.logging.Level.WARNING, "The modpack list v2 could not be used, falling back to v1", e);
                        }
                        packages = null;
                    }
                }
                if (packages == null) {
                    try {
                        packagesURL = launcher.getPackagesURL();
                        packages = fetchPackageList(packagesURL);
                    } catch (InterruptedException e) {
                        throw e;
                    } catch (Exception e) {
                        // 1.32: без інтернету - останній успішний список (packages_cache.json), щоб встановлені збірки
                        // лишились у своїх розділах і запускались. Кешу немає: помилка, як раніше
                        PackageCache cached = readPackageCache();
                        if (cached == null) throw e;
                        log.log(java.util.logging.Level.WARNING, "The modpack list is unavailable, using the saved copy from " + cached.savedAt, e);
                        packagesURL = new URL(cached.url);
                        packages = cached.list;
                        InstanceList.this.offline = true;
                    }
                }
                if (!InstanceList.this.offline) {
                    writePackageCache(packagesURL, packages);
                }

                Map<String, String> titles = new LinkedHashMap<String, String>();
                titles.put(com.gummer.launcher.vanilla.VanillaVersions.GROUP, "Vanilla");
                titles.put(com.gummer.launcher.horizon.Horizon.GROUP, com.gummer.launcher.horizon.Horizon.title());
                titles.put(com.gummer.launcher.fabric.FabricVersions.GROUP, "Fabric");
                titles.put(com.gummer.launcher.quilt.QuiltVersions.GROUP, "Quilt");
                titles.put(com.gummer.launcher.forge.ForgeVersions.Kind.FORGE.group, "Forge");
                titles.put(com.gummer.launcher.forge.ForgeVersions.Kind.NEOFORGE.group, "NeoForge");
                if (packages.getGroups() != null) {
                    for (Map.Entry<String, PackageList.PackageGroup> g : packages.getGroups().entrySet()) {
                        if (g.getValue() != null && g.getValue().getTitle() != null) {
                            titles.put(g.getKey(), g.getValue().getTitle());
                        }
                    }
                }
                InstanceList.this.groupTitles = titles;
                Map<String, String> subtitles = new LinkedHashMap<String, String>();
                if (packages.getGroups() != null) {
                    for (Map.Entry<String, PackageList.PackageGroup> g : packages.getGroups().entrySet()) {
                        if (g.getValue() != null && g.getValue().getSubtitle() != null) {
                            subtitles.put(g.getKey(), g.getValue().getSubtitle());
                        }
                    }
                }
                InstanceList.this.groupSubtitles = subtitles;

                if (packages.getMinimumVersion() > Launcher.PROTOCOL_VERSION) {
                    throw new LauncherException("Update required", SharedLocale.tr("errors.updateRequiredError"));
                }

                Set<String> listedNames = new HashSet<String>();
                for (ManifestInfo manifest : packages.getPackages()) {
                    if (manifest.getName() != null) {
                        listedNames.add(manifest.getName().toLowerCase(Locale.ROOT));
                    }
                }
                // Пак на диску, якого вже немає в списку CDN (наприклад main-1.19.3): позначка «більше не підтримується»
                // і місце в кінці списку. Лише коли список завантажився успішно: без інтернету нічого не позначаємо.
                for (Instance instance : local) {
                    if (instance.isBuiltIn()) continue; // Vanilla і Fabric не з нашого списку, вони не «покинуті»
                    instance.setOrphaned(!listedNames.contains(instance.getName().toLowerCase(Locale.ROOT)));
                    if (instance.isOrphaned()) {
                        log.info(instance.getName() + " is not in the modpack list anymore (orphaned)");
                    }
                }

                for (ManifestInfo manifest : packages.getPackages()) {
                    boolean foundLocal = false;

                    for (Instance instance : local) {
                        if (instance.getName().equalsIgnoreCase(manifest.getName())) {
                            foundLocal = true;

                            instance.setTitle(manifest.getTitle());
                            instance.setPriority(manifest.getPriority());
                            instance.setJavaRuntime(manifest.getJavaRuntime());
                            applyListFields(instance, manifest);
                            URL url = concat(packagesURL, manifest.getLocation());
                            instance.setManifestURL(url);

                            log.info("(" + instance.getName() + ").setManifestURL(" + url + ")");

                            // Check if an update is required
                            if (instance.getVersion() == null || !instance.getVersion().equals(manifest.getVersion())) {
                                instance.setUpdatePending(true);
                                instance.setVersion(manifest.getVersion());
                                Persistence.commitAndForget(instance);
                                log.info(instance.getName() + " requires an update to " + manifest.getVersion());
                            }
                        }
                    }

                    SwingExtras.logDebugMessage(launcher, "manifest.getJavaRuntime()", String.valueOf(manifest.getJavaRuntime()));

                    if (!foundLocal) {
                        File dir = new File(launcher.getInstancesDir(), manifest.getName());
                        File file = new File(dir, "instance.json");
                        Instance instance = Persistence.load(file, Instance.class);
                        instance.setDir(dir);
                        instance.setTitle(manifest.getTitle());
                        instance.setName(manifest.getName());
                        instance.setVersion(manifest.getVersion());
                        instance.setPriority(manifest.getPriority());
                        instance.setJavaRuntime(manifest.getJavaRuntime());
                        applyListFields(instance, manifest);
                        instance.setSelected(false);
                        instance.setManifestURL(concat(packagesURL, manifest.getLocation()));
                        instance.setUpdatePending(true);
                        instance.setLocal(false);
                        remote.add(instance);

                        log.info("Available remote instance: '" + instance.getName() +
                                "' at version " + instance.getVersion());
                    }
                }
            } catch (IOException e) {
                throw new IOException("The list of modpacks could not be downloaded.", e);
            } finally {
                // 17.11.2026: назва, яку дав гравець, поверх назви зі списку модпаків чи версій
                for (Instance instance : local) {
                    if (instance.getCustomTitle() != null && !instance.getCustomTitle().trim().isEmpty()) {
                        instance.setTitle(instance.getCustomTitle().trim());
                    }
                }
                synchronized (InstanceList.this) {
                    instances.clear();
                    // 29.12.2026: встановлення у фоні працює зі своїм об'єктом збірки, список бере його ж
                    for (Instance i : local) instances.add(com.gummer.launcher.install.Downloads.live(i));
                    for (Instance i : remote) instances.add(com.gummer.launcher.install.Downloads.live(i));
                    for (Instance i : instances) launcher.home(i); // 01.01.2027: диск обрали, поки список читався

                    log.info(instances.size() + " instance(s) enumerated.");
                }
                com.gummer.launcher.account.PlayStats.loaded(launcher);
            }

            return InstanceList.this;
        }

        /** Копія останнього успішного списку модпаків для гри без інтернету. Адреса без параметрів (ключ бети, ID) не зберігається. */
        private void writePackageCache(URL url, PackageList list) {
            try {
                PackageCache cache = new PackageCache();
                cache.url = new URL(url.getProtocol(), url.getHost(), url.getPort(), url.getPath()).toExternalForm();
                cache.savedAt = new Date().toString();
                cache.list = list;
                com.gummer.launcher.util.Json.newMapper().writeValue(new File(launcher.getBaseDir(), PACKAGE_CACHE), cache);
            } catch (Exception e) {
                log.log(java.util.logging.Level.INFO, "Could not save the modpack list copy", e);
            }
        }

        private PackageCache readPackageCache() {
            File file = new File(launcher.getBaseDir(), PACKAGE_CACHE);
            if (!file.isFile()) return null;
            try {
                PackageCache cache = com.gummer.launcher.util.Json.newMapper().readValue(file, PackageCache.class);
                return cache != null && cache.url != null && cache.list != null && cache.list.getPackages() != null ? cache : null;
            } catch (Exception e) {
                log.log(java.util.logging.Level.WARNING, "The saved modpack list copy is unreadable", e);
                return null;
            }
        }

        private PackageList fetchPackageList(URL url) throws IOException, InterruptedException {
            return HttpRequest
                    .get(url)
                    .execute()
                    .expectResponseCode(200)
                    .returnContent()
                    .asJson(PackageList.class);
        }

        /** Поля списку v2 (у v1 їх немає: null, false, null). */
        private void applyListFields(Instance instance, ManifestInfo manifest) {
            instance.setGroup(manifest.getGroup());
            instance.setServer(manifest.isServer());
            instance.setRecommendedMemory(manifest.getRecommendedMemory());
            instance.setServerAddress(manifest.getServerAddress());
        }

        @Override
        public double getProgress() {
            return -1;
        }

        @Override
        public String getStatus() {
            return progress.getStatus();
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean SWEPT = new java.util.concurrent.atomic.AtomicBoolean();
    private static final long EMPTY_AGE = java.util.concurrent.TimeUnit.HOURS.toMillis(1);

    /**
     * 29.12.2026: 1.47-1.48.6 створювали порожню теку «версія/minecraft» кожній версії каталогу. Прибирається лише така:
     * всередині тільки порожня «minecraft», і обом більше години. File.delete не видаляє теку, у якій щось є, тож файл, що
     * з'явився між перевіркою і видаленням, лишиться.
     */
    public static boolean dropEmpty(File dir, long now) {
        String[] in = dir.list();
        if (in == null || in.length != 1 || !"minecraft".equals(in[0])) return false;
        File game = new File(dir, "minecraft");
        if (java.nio.file.Files.isSymbolicLink(dir.toPath()) || java.nio.file.Files.isSymbolicLink(game.toPath())) return false;
        String[] inside = game.list();
        if (inside == null || inside.length > 0) return false;
        if (now - dir.lastModified() < EMPTY_AGE || now - game.lastModified() < EMPTY_AGE) return false;
        return game.delete() && dir.delete();
    }

    /** Тека, у якій немає нічого, крім порожніх тек і updates-check.json (див. виклик у переліку збірок). */
    public static boolean isPhantom(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return false;
        for (File f : fs) {
            if (f.isDirectory()) {
                if (!isPhantom(f)) return false;
            } else if (!com.gummer.launcher.manage.UpdateBadges.FILE.equals(f.getName())
                    // 17.12.2026 (тест 1.46: «збірка» copy-mxrthjul лише з minecraft/gummer-hashes.json): кеш хешів модів
                    // теж не робить теку збіркою
                    && !com.gummer.launcher.manage.ModSides.HASH_FILE.equals(f.getName())) {
                return false;
            }
        }
        return true;
    }
}
