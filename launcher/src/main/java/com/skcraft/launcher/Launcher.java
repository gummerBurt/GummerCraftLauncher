/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher;

import com.beust.jcommander.JCommander;
import com.beust.jcommander.ParameterException;
import com.google.common.base.Strings;
import com.google.common.base.Supplier;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;
import com.gummer.launcher.swing.SwingExtras;
import com.skcraft.launcher.auth.*;
import com.skcraft.launcher.launch.LaunchSupervisor;
import com.skcraft.launcher.model.minecraft.Library;
import com.skcraft.launcher.model.minecraft.VersionManifest;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.update.UpdateManager;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.HttpRequest;
//import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SimpleLogFormatter;
import com.gummer.launcher.util.PasteUtils;
import javax.swing.filechooser.*;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import lombok.extern.java.Log;
import org.apache.commons.io.FileUtils;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URL;
import java.net.URLEncoder;
//import java.util.Locale;
import com.gummer.launcher.i18n.I18n;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * The main entry point for the launcher.
 */
@Log
public final class Launcher {

    public static final int PROTOCOL_VERSION = 3;
    /** Версія exe-завантажувача ({@code --bootstrap-version}), 0: без нього. 2 і новіше читає bootstrap.yml з AppData. */
    public static volatile int bootstrapVersion;
    public static String HASTE_URL;

    @Getter
    private final ListeningExecutorService executor = MoreExecutors.listeningDecorator(Executors.newCachedThreadPool());
    @Getter @Setter private Supplier<Window> mainWindowSupplier = new DefaultLauncherSupplier(this);
    @Getter private volatile File baseDir;
    /** 01.01.2027: звідки переїхали на ходу ({@link com.gummer.launcher.util.DataDirLive}), або null. */
    private volatile File movedFrom;
    @Getter private final Properties properties;
    @Getter private final InstanceList instances;
    @Getter private final Configuration config;
    @Getter private final AccountList accounts;
    @Getter private volatile AssetsRoot assets;
    @Getter private final LaunchSupervisor launchSupervisor = new LaunchSupervisor(this);
    @Getter private final UpdateManager updateManager = new UpdateManager(this);
    @Getter private final InstanceTasks instanceTasks = new InstanceTasks(this);
    private final Environment env = Environment.getInstance();

    /**
     * Create a new launcher instance with the given base directory.
     *
     * @param baseDir the base directory
     * @throws java.io.IOException on load error
     */
    public Launcher(@NonNull File baseDir) throws IOException {
        this(baseDir, baseDir);
    }

    /**
     * 14.12.2026: описи модів через наш сервер; з 25.12.2026 ще чат, обговорення і публікації, мовою лаунчера. На старті і
     * після зміни мови без перезапуску ({@link I18n#load}).
     */
    public void useTranslator() {
        boolean ukrainian = com.gummer.launcher.i18n.Lang.getFromName(getConfig().getLang()) == com.gummer.launcher.i18n.Lang.UKRAINIAN;
        com.gummer.launcher.manage.DescTranslate.use(getProperties().getProperty("translateUrl"),
                new File(this.baseDir, ukrainian ? "cache/mod-descriptions-uk.json" : "cache/translations-en.json"), ukrainian);
    }

    /**
     * Create a new launcher instance with the given base and configuration
     * directories.
     *
     * @param baseDir the base directory
     * @param configDir the config directory
     * @throws java.io.IOException on load error
     */
    public Launcher(@NonNull File baseDir, @NonNull File configDir) throws IOException {
        //SharedLocale.loadBundle("com.skcraft.launcher.lang.Launcher", Locale.getDefault());
        this.config = Persistence.load(new File(configDir, "config.json"), Configuration.class);
        I18n.load(this);

        this.baseDir = baseDir.getAbsoluteFile();
        this.properties = LauncherUtils.loadProperties(Launcher.class, "launcher.properties", "com.skcraft.launcher.propertiesFile");
        com.skcraft.launcher.swing.SwingHelper.setNewLauncherDownloadUrl(properties.getProperty("newLauncherDownloadUrl"));
        com.gummer.launcher.support.SupportLogBuffer.install(); // лог лаунчера для звернень у підтримку (1.32)
        com.gummer.launcher.support.LauncherLogFile.install(this.baseDir); // і у файл logs/launcher.log (16.11.2026)
        com.gummer.launcher.util.RedirectGuard.logState();
        com.gummer.launcher.util.JavaSecurity.protectLauncherJvm(); // 1.36.1, java4shell: прапорець для Java лаунчера
        // 06.12.2026: прочитані описи модів на диску, щоб старт не перечитував усі jar усіх збірок (ModInfo.DiskCache)
        com.gummer.launcher.manage.ModInfo.useDiskCache(new File(this.baseDir, "cache/modinfo.bin"));
        // 19.12.2026 (тікет #499): значки списку з минулого запуску, щоб старт не рахував збірки (BadgeStore)
        com.gummer.launcher.manage.BadgeStore.load(this.baseDir);
        this.instances = new InstanceList(this);
        com.gummer.launcher.curseforge.CurseBrowse.use(this); // 24.11.2026: залежності модів Modrinth можуть прийти з CurseForge
        com.gummer.launcher.manage.ModSets.useUrl(getProperties().getProperty("modSetsUrl")); // 26.11.2026: набори модів, свіжий список з CDN
        useTranslator();
        this.assets = new AssetsRoot(new File(baseDir, "assets"));
        this.accounts = Persistence.load(new File(configDir, "accounts.dat"), AccountList.class);

        setDefaultConfig();

        executor.submit(new Runnable() {
            @Override
            public void run() {
                cleanupExtractDir();
            }
        });

        updateManager.checkForUpdate(null);

        PasteUtils.setPasteURL(properties.getProperty("HasteUrl"));
    }

    /**
     * 01.01.2027: новачок обрав інший диск ще до першої збірки: далі всі шляхи рахуються від нової теки. Викликає лише
     * {@link com.gummer.launcher.util.DataDirLive}, коли важливе вже скопійовано.
     */
    public void moveTo(File to) {
        movedFrom = this.baseDir;
        this.baseDir = to.getAbsoluteFile();
        this.assets = new AssetsRoot(new File(this.baseDir, "assets"));
        synchronized (instances) {
            for (Instance i : instances.getInstances()) home(i);
        }
    }

    /** Збірка, яку список прочитав ще зі старої теки, показує на нову (список перечитується у фоні, тож і після переїзду). */
    void home(Instance i) {
        File from = movedFrom, dir = i.peekDir();
        if (from == null || dir == null) return;
        java.nio.file.Path old = from.toPath(), at = dir.getAbsoluteFile().toPath();
        if (at.startsWith(old)) i.setDir(new File(baseDir, old.relativize(at).toString()));
    }

    /**
     * Updates any incorrect / unset configuration settings with defaults.
     */
    public void setDefaultConfig() {
        double configMax = config.getMaxMemory() / 1024.0;
        double suggestedMax = 2;
        double available = Double.MAX_VALUE;

        long ram = com.gummer.launcher.util.Jvm.totalMemory(); // 29.12.2026 (тікет #748): без management.dll лаунчер тут падав
        if (ram > 0) {
            available = ram / 1024.0 / 1024.0 / 1024.0;
            if (available <= 6) {
                suggestedMax = available * 0.48;
            } else {
                suggestedMax = 4;
            }
        }

        if (config.getMaxMemory() <= 0 || configMax >= available - 1) {
            config.setMaxMemory((int) (suggestedMax * 1024));
        }
    }

    /**
     * Get the launcher title.
     *
     * @return The launcher title.
     */
    public String getTitle() {
        return tr("launcher.appTitle");
    }

    /**
     * Get the launcher version.
     *
     * @return the launcher version
     */
    public String getVersion() {
        String version = getProperties().getProperty("version");
        if (version.equals("${project.version}")) {
            return "1.0.0-SNAPSHOT";
        }
        return version;
    }

    /**
     * Get the Yggdrasil login service.
     *
     * @return the Yggdrasil (legacy) login service
     */
    public YggdrasilLoginService getYggdrasil() {
        return new YggdrasilLoginService(HttpRequest.url(getProperties().getProperty("yggdrasilAuthUrl")), accounts.getClientId());
    }

    /**
     * Get the Microsoft login service.
     *
     * @return the Microsoft (current) login service
     */
    public MicrosoftLoginService getMicrosoftLogin() {
        return new MicrosoftLoginService(getProperties().getProperty("microsoftClientId"));
    }

    public LoginService getLoginService(UserType type) {
        if (type == UserType.MICROSOFT) {
            return getMicrosoftLogin();
        } else {
            return getYggdrasil();
        }
    }

    /**
     * Get the directory containing the instances.
     *
     * @return the instances dir
     */
    public File getInstancesDir() {
        return new File(getBaseDir(), "instances");
    }

    /**
     * Get the directory to store temporary files.
     *
     * @return the temporary directory
     */
    public File getTemporaryDir() {
        return new File(getBaseDir(), "temp");
    }

    /**
     * Get the directory to store temporary install files.
     *
     * @return the temporary install directory
     */
    public File getInstallerDir() {
        return new File(getTemporaryDir(), "install");
    }

    /**
     * Get the directory to store temporarily extracted files.
     *
     * @return the directory
     */
    private File getExtractDir() {
        return new File(getTemporaryDir(), "extract");
    }

    /**
     * Delete old extracted files.
     */
    public void cleanupExtractDir() {
        log.info("Cleaning up temporary extracted files directory...");

        final long now = System.currentTimeMillis();

        File[] dirs = getExtractDir().listFiles(new FileFilter() {
            @Override
            public boolean accept(File pathname) {
                try {
                    long time = Long.parseLong(pathname.getName());
                    return (now - time) > (1000 * 60 * 60);
                } catch (NumberFormatException e) {
                    return false;
                }
            }
        });

        if (dirs != null) {
            for (File dir : dirs) {
                log.info("Removing " + dir.getAbsolutePath() + "...");
                try {
                    FileUtils.deleteDirectory(dir);
                } catch (IOException e) {
                    log.log(Level.WARNING, "Failed to delete " + dir.getAbsolutePath(), e);
                }
            }
        }
    }

    /**
     * Create a new temporary directory to extract files to.
     *
     * @return the directory path
     */
    public File createExtractDir() {
        File dir = new File(getExtractDir(), String.valueOf(System.currentTimeMillis()));
        dir.mkdirs();
        log.info("Created temporary directory " + dir.getAbsolutePath());
        return dir;
    }

    /**
     * Get the directory to store the launcher binaries.
     *
     * @return the libraries directory
     */
    public File getLauncherBinariesDir() {
        return new File(getBaseDir(), "launcher");
    }

    /**
     * Get the directory to store common data files.
     *
     * @return the common data directory
     */
    public File getCommonDataDir() {
        return getBaseDir();
    }

    /**
     * Get the directory to store libraries.
     *
     * @return the libraries directory
     */
    public File getLibrariesDir() {
        return new File(getCommonDataDir(), "libraries");
    }

    /**
     * Fetch a library file.
     * @param library Library to fetch
     * @return File pointing to the library on disk.
     */
    public File getLibraryFile(Library library) {
        return new File(getLibrariesDir(), library.getPath(env));
    }

    /**
     * Get the directory to store versions.
     *
     * @return the versions directory
     */
    public File getVersionsDir() {
        return new File(getCommonDataDir(), "versions");
    }

    /**
     * Get the directory to store a version.
     *
     * @param version the version
     * @return the directory
     */
    public File getVersionDir(String version) {
        return new File(getVersionsDir(), version);
    }

    /**
     * Get the path to the JAR for the given version manifest.
     *
     * @param versionManifest the version manifest
     * @return the path
     */
    public File getJarPath(VersionManifest versionManifest) {
        return new File(getVersionDir(versionManifest.getId()), versionManifest.getId() + ".jar");
    }

    /**
     * Get the news URL.
     *
     * @return the news URL
     */
    public URL getNewsURL() {
        try {
            return HttpRequest.url(
                    String.format(getProperties().getProperty("newsUrl"),
                            URLEncoder.encode(getVersion(), "UTF-8")));
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Get the packages URL.
     *
     * @return the packages URL
     */
    public URL getPackagesURL() {
        return packagesUrlFrom("packageListUrl");
    }

    /**
     * Адреса списку модпаків v2 (1.32+, нові поля group, server, recommendedMemory), або null, якщо її не задано.
     * Старий список v1 не змінюється, бо лаунчери 1.31 і старші падають на будь-якому новому полі.
     */
    public URL getPackagesURLV2() {
        String template = getProperties().getProperty("packageListUrlV2");
        if (template == null || template.trim().isEmpty()) {
            return null;
        }
        URL url = packagesUrlFrom("packageListUrlV2");
        // анонімний ID установки для статистики (com.gummer.launcher.stats.InstallId): лише в цьому запиті і лише на наш CDN
        String id = com.gummer.launcher.stats.InstallId.get(getBaseDir());
        if (id != null && ("." + url.getHost().toLowerCase(java.util.Locale.ROOT)).endsWith(".gummercraft.fun")) {
            url = HttpRequest.url(url.toString() + (url.getQuery() != null ? "&" : "?") + "i=" + id);
        }
        return url;
    }

    private URL packagesUrlFrom(String property) {
        try {
            String key = Strings.nullToEmpty(getConfig().getGameKey());
            return HttpRequest.url(
                    String.format(getProperties().getProperty(property),
                            URLEncoder.encode(key, "UTF-8")));
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Get the Java manifest URL.
     *
     * @return the java manifest URL
     */
    public URL getJavaManifestURL() {
        try {
            String key = Strings.nullToEmpty(getConfig().getGameKey());
            return HttpRequest.url(
                String.format(getProperties().getProperty("javaVersionManifestUrl"),
                    URLEncoder.encode(key, "UTF-8")));
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Convenient method to fetch a property.
     *
     * @param key the key
     * @return the property
     */
    public String prop(String key) {
        return getProperties().getProperty(key);
    }

    /**
     * Convenient method to fetch a property.
     *
     * @param key the key
     * @param args formatting arguments
     * @return the property
     */
    public String prop(String key, String... args) {
        return String.format(getProperties().getProperty(key), (Object[]) args);
    }

    /**
     * Convenient method to fetch a property.
     *
     * @param key the key
     * @return the property
     */
    public URL propUrl(String key) {
        return HttpRequest.url(prop(key));
    }

    /**
     * Convenient method to fetch a property.
     *
     * @param key the key
     * @param args formatting arguments
     * @return the property
     */
    public URL propUrl(String key, String... args) {
        return HttpRequest.url(prop(key, args));
    }

    /**
     * Show the launcher.
     */
    public Window showLauncherWindow() {
        Window window = mainWindowSupplier.get();
        window.setVisible(true);

        return window;
    }

    /**
     * Create a new launcher from arguments.
     *
     * @param args the arguments
     * @return the launcher
     * @throws ParameterException thrown on a bad parameter
     * @throws IOException throw on an I/O error
     */
    public static Launcher createFromArguments(String[] args) throws ParameterException, IOException {
        LauncherArguments options = new LauncherArguments();
        new JCommander(options).parse(args);

        Integer bsVersion = options.getBootstrapVersion();
        log.info(bsVersion != null ? "Bootstrap version " + bsVersion + " detected" : "Not bootstrapped");
        bootstrapVersion = bsVersion != null ? bsVersion : 0;

        File dir = options.getDir();
        // 09.12.2026: тестовий лаунчер без exe з -Dgummer.bootstrap.local: тека з тестового bootstrap.yml, як у exe
        String testBoot = System.getProperty("gummer.bootstrap.local");
        if (dir == null && testBoot != null && !testBoot.trim().isEmpty()) {
            dir = com.gummer.launcher.util.BootCfg.get().getWorkingDirectory();
        }
        if (dir != null) {
            dir = dir.getAbsoluteFile();
            log.info("Using given base directory " + dir.getAbsolutePath());
        } else {
            dir = new File("").getAbsoluteFile();
            log.info("Using current directory " + dir.getAbsolutePath());
        }

        return new Launcher(dir);
    }

    /**
     * Setup loggers and perform initialization.
     */
    public static void setupLogger() {
        SimpleLogFormatter.configureGlobalLogger();
    }

    /**
     * Bootstrap.
     *
     * @param args args
     */
    public static void main(final String[] args) {
        SwingExtras.enforceMacDefaults(); // tune and enforce macos defaults
        setupLogger();
        // 15.12.2026 (#420, #422, #431): запуск зі скачаного exe: до першого вікна відкритись як з ярлика (os error 448)
        if (com.gummer.launcher.util.RedirectGuard.reopenIfNeeded()) System.exit(0);
        com.gummer.launcher.util.WinTaskbar.install(); // 06.12.2026: «Закріпити на панелі завдань» на Windows

        SwingUtilities.invokeLater(() -> {
            try {
                Launcher launcher = createFromArguments(args);
                SwingHelper.setSwingProperties(tr("launcher.appTitle", launcher.getVersion()));
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                Window mainWindow = launcher.showLauncherWindow();
                // 04.12.2026 (тікет #214): тека даних без запису (контрольований доступ до папок): одразу пояснення
                com.gummer.launcher.util.DataDirCheck.warnIfNotWritable(mainWindow, launcher);
                com.gummer.launcher.util.DataDirMove.finishPending(launcher.getBaseDir());
                // 1.36.2 (java4shell): Java самого лаунчера оновлюється новим GummerCraft.exe, якщо стара
                com.gummer.launcher.util.LauncherJreUpdate.start(launcher, mainWindow);
            } catch (Throwable t) {
                log.log(Level.WARNING, "Load failure", t);
                SwingHelper.showStartupError(t);
            }
         });

    }

}
