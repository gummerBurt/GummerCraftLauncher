/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.update;

import com.google.common.base.Strings;
import com.google.common.collect.Iterables;
import com.google.common.collect.Maps;
import com.gummer.launcher.install.FilePermissions;
import com.skcraft.launcher.AssetsRoot;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.dialog.FeatureSelectionDialog;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.install.*;
import com.gummer.launcher.model.java.JavaFile;
import com.gummer.launcher.model.java.JavaFileDownload;
import com.skcraft.launcher.model.loader.LoaderManifest;
import com.skcraft.launcher.model.loader.LocalLoader;
import com.skcraft.launcher.model.minecraft.*;
import com.skcraft.launcher.model.modpack.DownloadableFile;
import com.skcraft.launcher.model.modpack.Feature;
import com.skcraft.launcher.model.modpack.Manifest;
import com.skcraft.launcher.model.modpack.ManifestEntry;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.FileUtils;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.SharedLocale;
import lombok.NonNull;
import lombok.extern.java.Log;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Level;

import static com.skcraft.launcher.LauncherUtils.checkInterrupted;
import static com.skcraft.launcher.LauncherUtils.concat;
import static com.skcraft.launcher.util.HttpRequest.url;

/**
 * The base implementation of the various routines involved in downloading
 * and updating Minecraft (including the launcher's modpacks), such as asset
 * downloading, .jar downloading, and so on.
 * </p>
 * Updating actually starts in {@link com.skcraft.launcher.update.Updater},
 * which is the update worker. This class exists to allow updaters that don't
 * use the launcher's default modpack format to reuse these update
 * routines. (It also makes the size of the <code>Updater</code> class smaller.)
 */
@Log
public abstract class BaseUpdater {

    private static final long JAR_SIZE_ESTIMATE = 5 * 1024 * 1024;
    private static final long LIBRARY_SIZE_ESTIMATE = 3 * 1024 * 1024;

    private final Launcher launcher;
    private final Environment environment = Environment.getInstance();
    private final List<Runnable> executeOnCompletion = new ArrayList<Runnable>();
    /** 1.33: бібліотеки спершу з їхньої власної адреси (Vanilla, Fabric, Forge, NeoForge; не наші модпаки). */
    protected boolean preferOwnLibraryUrl;

    protected BaseUpdater(@NonNull Launcher launcher) {
        this.launcher = launcher;
    }

    protected void complete() {
        for (Runnable runnable : executeOnCompletion) {
            runnable.run();
        }
    }

    /** 1.41.6: перед повтором встановлення в тому самому оновлювачі прибрати завершальні дії невдалої спроби. */
    protected void forgetCompletion() {
        executeOnCompletion.clear();
    }

    protected Manifest installPackage(@NonNull Installer installer, @NonNull Instance instance) throws Exception {
        final File contentDir = instance.getContentDir();
        final File logPath = new File(instance.getDir(), "install_log.json");
        final File cachePath = new File(instance.getDir(), "update_cache.json");
        final File featuresPath = new File(instance.getDir(), "features.json");

        // Make sure the temp dir exists
        installer.getTempDir().mkdirs();

        final InstallLog previousLog = Persistence.read(logPath, InstallLog.class);
        final InstallLog currentLog = new InstallLog();
        currentLog.setBaseDir(contentDir);
        final UpdateCache updateCache = Persistence.read(cachePath, UpdateCache.class);
        final FeatureCache featuresCache = Persistence.read(featuresPath, FeatureCache.class);

        Manifest manifest;
        if (instance.isVanilla()) {
            // 1.32, вкладка Vanilla: маніфест збирається з JSON версії від Mojang (без модів і файлів паку)
            manifest = com.gummer.launcher.vanilla.VanillaVersions.buildManifest(instance);
        } else if (instance.isHorizon()) {
            // 18.12.2026: адреса JSON версії Mojang зберігається в самій збірці, і раніше її оновлював лише список збірок на
            // старті лаунчера, та й то лише для першої «Vanilla (Rust)». Нова збірка Horizon з іншою версією Minecraft
            // давала номер нової версії, а файли старої (знайдено перевіркою 18.12: «оновлено до 26.2», а JSON 26.3), копії
            // назавжди лишались на старій. Тепер адреса береться тут для потрібної версії, для кожної збірки Vanilla (Rust)
            horizonVersionUrl(launcher, instance, com.gummer.launcher.horizon.Horizon.minecraft(launcher));
            // 14.12.2026, «Vanilla (Rust)»: та сама гра Vanilla (клієнт, бібліотеки, ресурси, Java), яку Horizon бере для
            // підготовки своїх ресурсів; точна копія JSON версії Mojang лишається в mojang-version.json (versionJson)
            manifest = com.gummer.launcher.vanilla.VanillaVersions.buildManifest(instance,
                    com.gummer.launcher.horizon.Horizon.minecraft(launcher), com.gummer.launcher.horizon.Horizon.title());
        } else if (instance.isFabric()) {
            // 1.33, розділ Fabric: JSON версії Mojang плюс профіль Fabric Loader
            manifest = com.gummer.launcher.fabric.FabricVersions.buildManifest(launcher, instance);
        } else if (instance.isQuilt()) {
            manifest = com.gummer.launcher.quilt.QuiltVersions.buildManifest(launcher, instance);
        } else if (instance.isMrpack()) {
            // 1.33: збірка з Modrinth: гра і завантажувач з mrpack.json, моди вже в теці (скачані при імпорті)
            manifest = com.gummer.launcher.modrinth.MrpackPacks.buildManifest(launcher, instance);
        } else if (instance.isForgeLike()) {
            // 1.33, розділи Forge і NeoForge: JSON версії Mojang плюс установник (version.json, processors)
            manifest = com.gummer.launcher.forge.ForgeVersions.buildManifest(launcher, instance);
        } else {
            manifest = HttpRequest
                    .get(instance.getManifestURL())
                    .execute()
                    .expectResponseCode(200)
                    .returnContent()
                    .saveContent(instance.getManifestPath())
                    .asJson(Manifest.class);
        }

        if (manifest.getMinimumVersion() > Launcher.PROTOCOL_VERSION) {
            throw new LauncherException("Update required", SharedLocale.tr("errors.updateRequiredError"));
        }

        if (manifest.getBaseUrl() == null) {
            manifest.setBaseUrl(instance.getManifestURL());
        }

        final List<Feature> features = manifest.getFeatures();
        if (!features.isEmpty()) {
            for (Feature feature : features) {
                Boolean last = featuresCache.getSelected().get(feature.getName());
                if (last != null) {
                    feature.setSelected(last);
                }
            }

            Collections.sort(features);

            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    new FeatureSelectionDialog(ProgressDialog.getLastDialog(), features, BaseUpdater.this)
                            .setVisible(true);
                }
            });

            synchronized (this) {
                this.wait();
            }

            for (Feature feature : features) {
                featuresCache.getSelected().put(Strings.nullToEmpty(feature.getName()), feature.isSelected());
            }
        }

        // Download any extra processing files for each loader
        HashMap<String, LocalLoader> loaders = Maps.newHashMap();
        for (Map.Entry<String, LoaderManifest> entry : manifest.getLoaders().entrySet()) {
            HashMap<String, DownloadableFile.LocalFile> localFilesMap = Maps.newHashMap();

            for (DownloadableFile file : entry.getValue().getDownloadableFiles()) {
                if (file.getSide() != Side.CLIENT) continue;

                // 1.33: Forge і NeoForge беруть дані processors з уже скачаного установника (file:), не з CDN
                DownloadableFile.LocalFile localFile = file.getLocation() != null && file.getLocation().startsWith("file:")
                        ? new DownloadableFile.LocalFile(new File(new java.net.URI(file.getLocation())), file.getName())
                        : file.download(installer, manifest);
                localFilesMap.put(localFile.getName(), localFile);
            }

            loaders.put(entry.getKey(), new LocalLoader(entry.getValue(), localFilesMap));
        }

        InstallExtras extras = new InstallExtras(contentDir, loaders);
        for (ManifestEntry entry : manifest.getTasks()) {
            entry.install(installer, currentLog, updateCache, extras);
        }

        executeOnCompletion.add(new Runnable() {
            @Override
            public void run() {
                for (Map.Entry<String, Set<String>> entry : previousLog.getEntrySet()) {
                    for (String path : entry.getValue()) {
                        if (!currentLog.has(path)) {
                            new File(contentDir, path).delete();
                        }
                    }
                }

                writeDataFile(logPath, currentLog);
                writeDataFile(cachePath, updateCache);
                writeDataFile(featuresPath, featuresCache);
            }
        });

        return manifest;
    }

    protected void installJvm(@NonNull Installer installer,
                              @NonNull File jvmDir,
                              @NonNull JavaFile[] files) throws InterruptedException, IOException {
        for (JavaFile jf : files) {
            File output = new File(jvmDir, jf.getPath());
            switch(jf.getType()) {
                case "file":
                    checkInterrupted();

                    // 25.12.2026 (тікет #659): на Windows 10+ копії системних DLL не потрібні, а антивірус через них блокує лаунчер
                    if (com.gummer.launcher.install.SystemDlls.unneeded(output)) break;

                    // Not done: LZMA download
                    JavaFileDownload raw = jf.getDownloads().getRaw();
                    if (raw == null) {
                        throw new InterruptedException("No raw file for " + jf.getPath());
                    }

                    if (output.exists()) {
                        // Check SHA1
                        String existingHash;
                        try {
                            existingHash = FileUtils.getShaHash(output);
                        } catch (IOException e) {
                            // 1.41.3: копію системної DLL Windows не дає прочитати антивірус; на Windows 10+ вона не потрібна
                            if (!com.gummer.launcher.install.SystemDlls.optional(output)) throw e;
                            com.gummer.launcher.install.SystemDlls.skipped(output, e);
                            break;
                        }
                        if (existingHash.equals(raw.getHash())) {
                            System.out.println("File " + output.getAbsolutePath() + " OK");
                            break;
                        }
                    }

                    File tempFile = installer.getDownloader().download(url(raw.getUrl()), "", raw.getSize(), output.getName());
                    // 1.41.3: tolerant() повертає ту саму задачу для всіх файлів, крім копій системних DLL на Windows 10+
                    installer.queue(com.gummer.launcher.install.SystemDlls.tolerant(output, new FileMover(tempFile, output)));
                    if (raw.getHash() != null) {
                        installer.queue(com.gummer.launcher.install.SystemDlls.tolerant(output,
                                new FileVerify(output, output.getName(), raw.getHash())));
                    }

                    if (jf.isExecutable()) {
                        installer.queue(new FilePermissions(output));
                    }

                    log.info("Installing " + output.getName() + " from " + raw.getUrl());

                    break;
                case "directory":
                    if (output.isFile()) {
                        output.delete();
                    }

                    if (!output.exists()) {
                        output.mkdirs();
                    }

                    break;
                default:
                    System.out.println("JVM File type not handled: " + jf.getType());
                    break;
            }
        }
    }


    protected void installJar(@NonNull Installer installer,
                              @NonNull VersionManifest.Artifact artifact,
                              @NonNull File jarFile,
                              @NonNull URL url) throws InterruptedException {
        // If the JAR does not exist, install it
        if (!jarFile.exists()) {
            long size = artifact.getSize();
            if (size <= 0) size = JAR_SIZE_ESTIMATE;

            File tempFile = installer.getDownloader().download(url, "", size, jarFile.getName(), artifact.getHash());
            installer.queue(new FileMover(tempFile, jarFile));
            if (artifact.getHash() != null) {
                installer.queue(new FileVerify(jarFile, jarFile.getName(), artifact.getHash()));
            }
            log.info("Installing " + jarFile.getName() + " from " + url);
        }
    }

    protected void installAssets(@NonNull Installer installer,
                                 @NonNull VersionManifest versionManifest,
                                 @NonNull URL indexUrl,
                                 @NonNull List<URL> sources) throws IOException, InterruptedException {
        AssetsRoot assetsRoot = launcher.getAssets();

        AssetsIndex index = HttpRequest
                .get(indexUrl)
                .execute()
                .expectResponseCode(200)
                .returnContent()
                .saveContent(assetsRoot.getIndexPath(versionManifest))
                .asJson(AssetsIndex.class);

        // Keep track of duplicates
        Set<String> downloading = new HashSet<String>();

        for (Map.Entry<String, Asset> entry : index.getObjects().entrySet()) {
            checkInterrupted();

            String hash = entry.getValue().getHash();
            String path = String.format("%s/%s", hash.subSequence(0, 2), hash);
            File targetFile = assetsRoot.getObjectPath(entry.getValue());

            if (!targetFile.exists() && !downloading.contains(path)) {
                List<URL> urls = new ArrayList<URL>();
                for (URL sourceUrl : sources) {
                    try {
                        urls.add(concat(sourceUrl, path));
                    } catch (MalformedURLException e) {
                        log.log(Level.WARNING, "Bad source URL for library: " + sourceUrl);
                    }
                }

                // 14.11.2026: ім'я ассета і є його sha1, завантажувач звіряє і перекачує зіпсований
                File tempFile = installer.getDownloader().download(
                        urls, "", entry.getValue().getSize(), entry.getKey(), hash);
                installer.queue(new FileMover(tempFile, targetFile));
                log.info("Fetching " + path + " from " + urls);
                downloading.add(path);
            }
        }
    }

    protected void installLibraries(@NonNull Installer installer,
                                    @NonNull Manifest manifest,
                                    @NonNull File librariesDir,
                                    @NonNull List<URL> sources) throws InterruptedException, IOException {
        VersionManifest versionManifest = manifest.getVersionManifest();

        Iterable<Library> allLibraries = versionManifest.getLibraries();
        for (LoaderManifest loader : manifest.getLoaders().values()) {
            allLibraries = Iterables.concat(allLibraries, loader.getLibraries());
        }

        for (Library library : allLibraries) {
            if (library.isGenerated()) continue; // Skip generated libraries.

            if (library.matches(environment)) {
                checkInterrupted();

                Library.Artifact artifact = library.getArtifact(environment);
                String path = artifact.getPath();

                long size = artifact.getSize();
                if (size <= 0) size = LIBRARY_SIZE_ESTIMATE;

                File targetFile = new File(librariesDir, path);

                if (!targetFile.exists()) {
                    List<URL> urls = new ArrayList<URL>();
                    for (URL sourceUrl : sources) {
                        try {
                            urls.add(concat(sourceUrl, path));
                        } catch (MalformedURLException e) {
                            log.log(Level.WARNING, "Bad source URL for library: " + sourceUrl);
                        }
                    }
                    // 1.33: адреса з самої бібліотеки (Forge і NeoForge мають бібліотеки з різних maven). Для паків,
                    // які лаунчер збирає сам (preferOwnLibraryUrl), першою, щоб не було зайвих 404; для наших модпаків
                    // останньою, як запасна (CDN лишається першим)
                    if (artifact.getUrl() != null && artifact.getUrl().startsWith("https://")) {
                        try {
                            // старий формат бібліотек (Fabric, Quilt, старий Forge): url це база maven, шлях окремо
                            URL own = artifact.getUrl().endsWith("/")
                                    ? concat(new URL(artifact.getUrl()), path)
                                    : new URL(artifact.getUrl());
                            urls.remove(own);
                            if (preferOwnLibraryUrl) urls.add(0, own);
                            else urls.add(own);
                        } catch (MalformedURLException e) {
                            log.log(Level.FINE, "Bad library URL: " + artifact.getUrl());
                        }
                    }

                    // 14.11.2026: sha1 і в завантажувач: зіпсований файл перекачується одразу, FileVerify лишається
                    File tempFile = installer.getDownloader().download(urls, "", size,
                            library.getName().toString(), artifact.getSha1());
                    log.info("Fetching " + path + " from " + urls);
                    installer.queue(new FileMover(tempFile, targetFile));
                    if (artifact.getSha1() != null) {
                        installer.queue(new FileVerify(targetFile, library.getName().toString(), artifact.getSha1()));
                    }
                }
            }
        }

        // Use our custom logging config depending on what the manifest specifies
        if (versionManifest.getLogging() != null && versionManifest.getLogging().getClient() != null) {
            VersionManifest.LoggingConfig config = versionManifest.getLogging().getClient();

            VersionManifest.Artifact file = config.getFile();
            File targetFile = new File(librariesDir, file.getId());
            InputStream embeddedConfig = Launcher.class.getResourceAsStream("logging/" + file.getId());

            if (embeddedConfig == null) {
                // No embedded config, just use whatever the server gives us
                File tempFile = installer.getDownloader().download(url(file.getUrl()), file.getHash(), file.getSize(), file.getId());

                log.info("Downloading logging config " + file.getId() + " from " + file.getUrl());
                installer.queue(new FileMover(tempFile, targetFile));
            } else if (!targetFile.exists() || FileUtils.getShaHash(targetFile).equals(file.getHash())) {
                // Use our embedded replacement

                Path tempFile = installer.getTempDir().toPath().resolve(file.getId());
                Files.copy(embeddedConfig, tempFile, StandardCopyOption.REPLACE_EXISTING);

                log.info("Substituting embedded logging config " + file.getId());
                installer.queue(new FileMover(tempFile.toFile(), targetFile));
            }
        }
    }

    /** Адреса JSON версії Mojang саме для {@code mc}; немає у списку версій (без інтернету і кешу): лишається стара. */
    private static void horizonVersionUrl(Launcher launcher, Instance instance, String mc) {
        try {
            for (com.gummer.launcher.vanilla.VanillaVersions.Release r : com.gummer.launcher.vanilla.VanillaVersions.releases(launcher)) {
                if (!r.id.equals(mc)) continue;
                java.net.URL url = new java.net.URL(r.url);
                if (!url.equals(instance.getManifestURL())) {
                    log.info("Vanilla (Rust) " + instance.getName() + ": Minecraft " + mc + " from " + url);
                    instance.setManifestURL(url);
                }
                return;
            }
            log.warning("Vanilla (Rust) " + instance.getName() + ": Minecraft " + mc + " is not in the vanilla list, keeping " + instance.getManifestURL());
        } catch (Exception e) {
            log.log(Level.WARNING, "Vanilla (Rust) " + instance.getName() + ": could not look up Minecraft " + mc, e);
        }
    }

    private static void writeDataFile(File path, Object object) {
        try {
            Persistence.write(path, object);
        } catch (IOException e) {
            log.log(Level.WARNING, "Failed to write to " + path.getAbsolutePath() +
                    " for object " + object.getClass().getCanonicalName(), e);
        }
    }

}
