/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skcraft.concurrency.DefaultProgress;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.auth.Session;
import com.skcraft.launcher.auth.UserType;
import com.skcraft.launcher.model.minecraft.VersionManifest;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.Platform;
import com.gummer.launcher.util.Architecture;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 14.12.2026 (гаммер: «давай без ліцензії. Я б його взагалі окремо вивів під ванілою. Є "ваніла", а буде "Vanilla (Rust)"»):
 * розділ «Vanilla (Rust)», клієнт Horizon (https://github.com/horizon-rust/horizon, Minecraft 26.3, переписаний на Rust,
 * LGPL-3.0). Лаунчер іде за їхнім гайдом для сторонніх лаунчерів ({@code docs/api/launch-guide.md}, Launch API 0.1):
 * <ol>
 *   <li>збірка з GitHub Releases, тег {@code nightly}: {@code SHA256SUMS} підписано Ed25519 над
 *   {@code "horizon release nightly\n" + SHA256SUMS} одним з ключів {@link #KEYS} (їхній {@code release-keys.txt}), архів
 *   збігається з SHA-256 зі списку. У них були фейкові сайти зі стілером, тому без підпису нічого не ставимо;</li>
 *   <li>гра Vanilla тієї ж версії (клієнт, бібліотеки, ресурси, Java 25) ставиться звичайним встановленням лаунчера
 *   (маніфест з {@code VanillaVersions.buildManifest}), серверний jar завантажується з адреси Mojang у JSON версії;</li>
 *   <li>{@code horizon-prepare --check}, і якщо треба, {@code --prepare ... --complete --progress json} (перший раз близько
 *   хвилини, 650 МБ у {@code <дані>/horizon/prepared/<версія>});</li>
 *   <li>{@code horizon-client --resources --game-dir --home --session-stdin}: JSON акаунта у stdin. Гравець без
 *   ліцензії йде з ніком, офлайн-UUID і токеном-заглушкою: гра запускається, одиночна гра і офлайн-сервери працюють,
 *   онлайн-сервери відмовляють (перевірено 14.12 на nightly-2026-12-13).</li>
 * </ol>
 * Їхній гайд просить сторонні лаунчери запускати Horizon лише для власників ліцензії; ліцензія LGPL цього не забороняє,
 * рішення гаммера 14.12 «без ліцензії». Моди Java (Fabric, Forge, NeoForge) Horizon не вантажить, у нього свої.
 */
public final class Horizon {

    private static final Logger log = Logger.getLogger(Horizon.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Розділ у списку збірок. */
    public static final String GROUP = "horizon";
    /** Одна збірка розділу (тека {@code instances/horizon}). */
    public static final String NAME = "horizon";
    /**
     * Версія Minecraft, яку вимагає Horizon, якщо його збірки ще немає (з {@code horizon-prepare --launch-api}).
     * 26.12.2026 (тікет #689): з nightly-2026-12-24 це 26.4.1. Зі старою версією тут лаунчер спершу встановлював 26.3, а
     * перед першим запуском ще раз 26.4.1.
     */
    public static final String DEFAULT_MINECRAFT = "26.4.1";
    private static volatile String shown = DEFAULT_MINECRAFT;

    /** Версія Minecraft для напису на фоні «Vanilla (Rust)»: остання, яку назвав {@link #minecraft}. */
    public static String shownMinecraft() {
        return shown;
    }

    private static final String REPO = "https://github.com/horizon-rust/horizon/releases/download/nightly/";
    private static final String TAG_MESSAGE = "horizon release nightly\n";
    /** Публічні ключі релізів Horizon ({@code crates/horizon-release-sign/release-keys.txt}, 14.12.2026). */
    static final String[] KEYS = {
            "MU4oiIQcCxkZvbwSjjXs7SySCuM6ywRQ3nGaJYZG0gw=", // 2026-10-19, GitHub release environment
            "m++JJAsVOqwwVfOArWR4yvwctB7mxJbeapvFs2ZcUfw=", // 2026-12-06, GitLab release environment
    };
    /** DER-префікс SubjectPublicKeyInfo для сирого ключа Ed25519 (32 байти). */
    private static final byte[] ED25519_PREFIX = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};
    /** Скільки чекати між перевірками нової збірки (без інтернету береться встановлена). */
    private static final long CHECK_EVERY_MS = 6L * 60 * 60 * 1000;

    private Horizon() {
    }

    public static boolean isHorizon(Instance instance) {
        return instance != null && NAME.equalsIgnoreCase(instance.getKindName());
    }

    public static boolean isHorizonName(String name) {
        return name != null && NAME.equalsIgnoreCase(name);
    }

    /** Назва розділу і збірки. */
    public static String title() {
        return "Vanilla (Rust)";
    }

    /**
     * Чи є збірка Horizon під цю ОС (Windows 10+ x64 і ARM64, macOS, Linux x86_64). 14.12.2026, тікет #414: на Windows 7
     * і 8.1 її exe не стартує (ProcessPrng, WaitOnAddress, combase: Windows 8+; Rust 1.78+ офіційно лише Windows 10+; на Windows малює лише Vulkan чи DX12).
     * Підпис на Java 8 (без Ed25519) з 15.12 перевіряє {@link Ed25519Java}, тікет #417.
     */
    public static boolean supported() {
        return asset() != null;
    }

    /** Архів збірки для цієї ОС або null. */
    static String asset() {
        Environment env = Environment.getInstance();
        Platform p = env.getPlatform();
        Architecture a = env.getArchitecture();
        if (p == Platform.WINDOWS) {
            if (!com.gummer.launcher.install.SystemDlls.windows10Plus()) return null;
            return a == Architecture.ARM64 ? "horizon-windows-arm64.zip" : a == Architecture.AMD64 ? "horizon-windows-x64.zip" : null;
        }
        if (p == Platform.MAC_OS_X) return a == Architecture.ARM64 ? "horizon-macos-arm64.zip" : "horizon-macos-x64.zip";
        if (p == Platform.LINUX && a == Architecture.AMD64) return "horizon-linux-x86_64.tar.gz";
        return null;
    }

    /**
     * 18.12.2026 (гаммер: «Так, зроби» на «нову версію Minecraft для Vanilla (Rust) лаунчер встановлює сам, без кнопки
     * "Оновити"»): нова збірка Horizon хоче іншу версію Minecraft. Раніше запуск падав з «Натисни "Оновити"», хоча вибору
     * в гравця немає (старий Horizon лаунчер не тримає). Тепер {@code LaunchSupervisor} ловить це, оновлює збірку і
     * запускає ще раз сам. Це {@link java.util.concurrent.CancellationException}, щоб вікно помилки запуску не з'являлось.
     */
    public static final class NewMinecraft extends java.util.concurrent.CancellationException {
        public final String minecraft;

        NewMinecraft(String minecraft) {
            super("Horizon needs Minecraft " + minecraft);
            this.minecraft = minecraft;
        }
    }

    static File root(Launcher launcher) {
        return new File(launcher.getBaseDir(), "horizon");
    }

    /** Файл-позначка в {@link #root}: наступний запуск готує ресурси з нуля, навіть якщо {@code --check} каже «повні». */
    static final String REPREPARE = "reprepare";

    /*
     * 21.12.2026 (тікет #564, REYVIN, тека даних в OneDrive): Horizon падав на кожному запуску з «The system cannot find
     * the file specified. (os error 2) / Prepare resources with the launcher», а horizon-prepare --check вважав ресурси
     * повними, тож лаунчер їх не готував, і повторний запуск нічого не міняв. Тепер такий виліт ставить позначку, і
     * наступний запуск готує ресурси заново.
     */
    /**
     * Позначити ресурси Horizon як биті: наступний запуск підготує їх з нуля. Тека даних береться з теки збірки
     * ({@code <дані>/instances/<назва>}). true, якщо позначку поставлено.
     */
    public static boolean requestReprepare(Instance instance) {
        File dir = instance == null ? null : instance.getDir();
        File base = dir == null || dir.getParentFile() == null ? null : dir.getParentFile().getParentFile();
        File root = base == null ? null : new File(base, "horizon");
        if (root == null || !new File(root, "prepared").isDirectory()) return false;
        try {
            File f = new File(root, REPREPARE);
            return f.isFile() || f.createNewFile();
        } catch (IOException e) {
            log.log(java.util.logging.Level.WARNING, "Could not mark the Horizon resources for preparing again", e);
            return false;
        }
    }

    /** Версія Minecraft, яку вимагає встановлена збірка Horizon (або {@link #DEFAULT_MINECRAFT}). */
    public static String minecraft(Launcher launcher) {
        try {
            File f = new File(root(launcher), "minecraft.txt");
            if (f.isFile()) {
                String v = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
                if (v.matches("[0-9A-Za-z._-]+")) {
                    shown = v;
                    return v;
                }
            }
        } catch (IOException e) {
            log.log(Level.FINE, "Could not read the Horizon Minecraft version", e);
        }
        return DEFAULT_MINECRAFT;
    }

    // ---------------------------------------------------------------- збірка

    /** Встановлена збірка: тека з horizon-client і horizon-prepare. */
    static final class Build {
        final File dir;
        final String sha256;
        final String version;

        Build(File dir, String sha256, String version) {
            this.dir = dir;
            this.sha256 = sha256;
            this.version = version;
        }

        File exe(String name) {
            File f = new File(dir, Environment.getInstance().getPlatform() == Platform.WINDOWS ? name + ".exe" : name);
            if (!f.isFile()) {
                // архів може мати одну теку всередині (horizon-windows-x64/...)
                File[] subs = dir.listFiles(File::isDirectory);
                if (subs != null) {
                    for (File s : subs) {
                        File g = new File(s, f.getName());
                        if (g.isFile()) return g;
                    }
                }
            }
            return f;
        }
    }

    private static Build installed(Launcher launcher) {
        return installedIn(root(launcher));
    }

    /** {@code root}: тека {@code <база>/horizon}. */
    static Build installedIn(File root) {
        File cur = new File(root, "current.txt");
        try {
            if (!cur.isFile()) return null;
            String sha = new String(Files.readAllBytes(cur.toPath()), StandardCharsets.UTF_8).trim();
            if (!sha.matches("[0-9a-f]{64}")) return null;
            File dir = new File(root, "builds/" + sha.substring(0, 16));
            File ver = new File(dir, "horizon-version.txt");
            String version = ver.isFile() ? new String(Files.readAllBytes(ver.toPath()), StandardCharsets.UTF_8).trim() : "?";
            Build b = new Build(dir, sha, version);
            return b.exe("horizon-client").isFile() && b.exe("horizon-prepare").isFile() ? b : null;
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not read the installed Horizon build", e);
            return null;
        }
    }

    /**
     * Найновіша збірка: якщо давно не перевіряли, підписаний список з GitHub і, коли архів інший, завантаження, перевірка
     * і розпакування. Без інтернету чи з помилкою, а збірка вже є: вона.
     */
    static Build ensureBuild(Launcher launcher, Consumer<ProgressObservable> progress) throws Exception {
        String asset = asset();
        if (asset == null) throw new LauncherException("Horizon: unsupported platform", tr("horizon.unsupported"));
        Build have = installed(launcher);
        File checked = new File(root(launcher), "checked.txt");
        if (have != null && checked.isFile() && System.currentTimeMillis() - checked.lastModified() < CHECK_EVERY_MS) return have;
        progress.accept(new DefaultProgress(-1, tr("horizon.checking")));
        String sha;
        try {
            byte[] sums = HttpRequest.get(new URL(REPO + "SHA256SUMS")).execute().expectResponseCode(200).returnContent().asBytes();
            byte[] sig = HttpRequest.get(new URL(REPO + "SHA256SUMS.sig")).execute().expectResponseCode(200).returnContent().asBytes();
            if (!signed(sums, sig)) {
                throw new LauncherException("Horizon: SHA256SUMS signature does not match", tr("horizon.badSignature"));
            }
            sha = shaOf(sums, asset);
            if (sha == null) throw new IOException("No " + asset + " in SHA256SUMS");
        } catch (LauncherException e) {
            throw e;
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            if (have != null) {
                log.log(Level.WARNING, "Could not check for a new Horizon build, using " + have.version, e);
                return have;
            }
            throw new LauncherException(e, tr("horizon.downloadFailed", String.valueOf(e.getMessage())));
        }
        root(launcher).mkdirs();
        touch(checked);
        if (have != null && have.sha256.equals(sha)) return have;
        File dir = new File(root(launcher), "builds/" + sha.substring(0, 16));
        // 15.12.2026 (тікет #430): Windows заблокувала horizon-prepare, тож збірка так і не стала поточною, і кожен запуск
        // качав її ще раз та стирав попередню. Розпаковане повністю береться як є
        if (complete(dir, sha)) return adopt(root(launcher), new Build(dir, sha, "?"), have, Horizon::launchApi);

        // завантаження архіву
        File tmp = new File(root(launcher), asset + ".part");
        fetchResuming(new URL(REPO + asset), tmp, tr("horizon.downloading"), progress);
        String got = sha256(tmp);
        if (!got.equals(sha)) {
            Files.deleteIfExists(tmp.toPath());
            throw new LauncherException("Horizon: " + asset + " SHA-256 " + got + " != " + sha, tr("horizon.badSignature"));
        }
        progress.accept(new DefaultProgress(-1, tr("horizon.unpacking")));
        File staging = new File(root(launcher), "builds/" + sha.substring(0, 16) + ".part");
        deleteTree(staging);
        staging.mkdirs();
        if (asset.endsWith(".zip")) unzip(tmp, staging);
        else untar(tmp, staging);
        Files.deleteIfExists(tmp.toPath());
        Build b = new Build(staging, sha, "?");
        for (String exe : new String[]{"horizon-client", "horizon-prepare", "horizon-ctl", "horizon-server"}) {
            File f = b.exe(exe);
            if (f.isFile()) f.setExecutable(true);
        }
        place(staging, dir);
        Files.write(new File(dir, COMPLETE).toPath(), sha.getBytes(StandardCharsets.UTF_8));
        return adopt(root(launcher), new Build(dir, sha, "?"), have, Horizon::launchApi);
    }

    /**
     * 24.12.2026: Windows заблокувала поточну збірку (її рішення про файл може змінитись і після встановлення). Інша
     * повністю розпакована збірка на диску, яку вона пускає і яка для тієї самої версії Minecraft (світи назад не
     * конвертуються), стає поточною. null: такої немає.
     */
    static Build otherAllowed(File root, Build blocked, Api api) throws Exception {
        File[] dirs = new File(root, "builds").listFiles(File::isDirectory);
        if (dirs == null) return null;
        java.util.Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        File mcFile = new File(root, "minecraft.txt");
        String mc = mcFile.isFile() ? new String(Files.readAllBytes(mcFile.toPath()), StandardCharsets.UTF_8).trim() : DEFAULT_MINECRAFT;
        for (File dir : dirs) {
            if (dir.equals(blocked.dir) || !new File(dir, COMPLETE).isFile()) continue;
            String sha = new String(Files.readAllBytes(new File(dir, COMPLETE).toPath()), StandardCharsets.UTF_8).trim();
            if (!sha.matches("[0-9a-f]{64}") || !dir.getName().equals(sha.substring(0, 16)) || !complete(dir, sha)) continue;
            Build b = new Build(dir, sha, "?");
            try {
                if (!mc.equals(api.ask(b.exe("horizon-prepare")).path("minecraft").asText(DEFAULT_MINECRAFT))) continue;
                log.warning("Windows blocked Horizon " + blocked.version + ", trying " + dir.getName());
                return adopt(root, b, null, blocked.sha256, api);
            } catch (Blocked | IOException e) {
                log.info("Horizon build " + dir.getName() + " does not start either: " + e.getMessage());
            }
        }
        return null;
    }

    /** Відмітка в теці збірки: архів перевірено і розпаковано повністю (у ній sha256 архіву). */
    static final String COMPLETE = "gummer-complete.txt";

    static boolean complete(File dir, String sha) {
        File f = new File(dir, COMPLETE);
        try {
            Build b = new Build(dir, sha, "?");
            return f.isFile() && sha.equals(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim())
                    && b.exe("horizon-client").isFile() && b.exe("horizon-prepare").isFile();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 15.12.2026 (тікет #430: AccessDeniedException на теці старої збірки в OneDrive): поставити розпаковане на місце
     * {@code dir}. Стара тека не видаляється (її тримає OneDrive чи антивірус): спершу відсунути її вбік (прибере
     * {@link #cleanOldBuilds}), не вийшло: скопіювати нові файли поверх.
     */
    static void place(File staging, File dir) throws IOException {
        if (dir.exists()) {
            try {
                deleteTree(dir);
            } catch (IOException e) {
                File aside = new File(dir.getParentFile(), dir.getName() + ".old-" + System.currentTimeMillis());
                boolean moved = dir.renameTo(aside);
                log.info("Old Horizon build " + dir + " could not be removed (" + e + "), moved aside: " + moved);
            }
        }
        if (!dir.exists() && staging.renameTo(dir)) return;
        copyOver(staging, dir);
        try {
            deleteTree(staging);
        } catch (IOException e) {
            log.log(Level.FINE, "Could not remove " + staging, e);
        }
    }

    private static void copyOver(File from, File to) throws IOException {
        File[] kids = from.listFiles();
        if (kids == null) {
            Files.copy(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
            return;
        }
        if (!to.isDirectory() && !to.mkdirs()) throw new IOException("Could not create " + to);
        for (File k : kids) copyOver(k, new File(to, k.getName()));
    }

    /** {@code --launch-api} програми; окремо, щоб тести не запускали справжній Horizon. */
    interface Api {
        JsonNode ask(File exe) throws Exception;
    }

    /**
     * Розпаковану збірку зробити поточною: версії, {@code current.txt}, прибирання старих.
     *
     * <p>24.12.2026 (тікет #622): Horizon без цифрового підпису, і Windows (Smart App Control) може заблокувати свіжу
     * щоденну збірку, хоча попередня в гравця йшла. Тоді повертається попередня ({@code have}), поточною лишається вона, а
     * нову лаунчер спробує ще раз на наступній перевірці. Клієнт питається теж: Windows буває пускає horizon-prepare і
     * блокує horizon-client (тікет #476), а після {@code current.txt} вертатись було б пізно.
     */
    static Build adopt(File root, Build b, Build have, Api api) throws Exception {
        return adopt(root, b, have, have != null ? have.sha256 : null, api);
    }

    /** {@code previous}: sha збірки, яку лишити на диску поряд з новою. */
    private static Build adopt(File root, Build b, Build have, String previous, Api api) throws Exception {
        File dir = b.dir;
        String sha = b.sha256;
        // що вміє збірка (Launch API), версія Horizon і Minecraft
        JsonNode prep;
        try {
            prep = api.ask(b.exe("horizon-prepare"));
            api.ask(b.exe("horizon-client"));
        } catch (Blocked e) {
            if (have == null) throw e;
            log.warning("Windows blocked the new Horizon build " + dir.getName() + ", staying on " + have.version + " (" + have.dir.getName() + ")");
            BlockMark.write(root, false, e.sac);
            // щоденні збірки, які Windows блокує одну за одною, не мають накопичуватись на диску
            cleanOldBuilds(root, sha, have.sha256);
            return have;
        }
        String version = prep.path("horizon").asText("?");
        String mc = prep.path("minecraft").asText(DEFAULT_MINECRAFT);
        Files.write(new File(dir, "horizon-version.txt").toPath(), version.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(root, "minecraft.txt").toPath(), mc.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(root, "current.txt").toPath(), sha.getBytes(StandardCharsets.UTF_8));
        BlockMark.clear(root);
        log.info("Horizon " + version + " (Minecraft " + mc + ") installed: " + dir);
        // за гайдом: стара збірка лишається, доки нова не стартувала раз; тримаємо дві останні
        cleanOldBuilds(root, sha, previous);
        return new Build(dir, sha, version);
    }

    /** Чи підписано список ключем Horizon (будь-який рядок .sig будь-яким ключем). Пакетний доступ для перевірки. */
    static boolean signed(byte[] sums, byte[] sigFile) {
        byte[] head = TAG_MESSAGE.getBytes(StandardCharsets.UTF_8);
        byte[] message = new byte[head.length + sums.length];
        System.arraycopy(head, 0, message, 0, head.length);
        System.arraycopy(sums, 0, message, head.length, sums.length);
        for (String line : new String(sigFile, StandardCharsets.US_ASCII).split("\\r?\\n")) {
            line = line.trim();
            if (line.isEmpty()) continue;
            byte[] s;
            try {
                s = Base64.getDecoder().decode(line);
            } catch (IllegalArgumentException e) {
                continue;
            }
            for (String k : KEYS) {
                try {
                    byte[] raw = Base64.getDecoder().decode(k);
                    byte[] der = new byte[ED25519_PREFIX.length + raw.length];
                    System.arraycopy(ED25519_PREFIX, 0, der, 0, ED25519_PREFIX.length);
                    System.arraycopy(raw, 0, der, ED25519_PREFIX.length, raw.length);
                    PublicKey pub = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
                    Signature v = Signature.getInstance("Ed25519");
                    v.initVerify(pub);
                    v.update(message);
                    if (v.verify(s)) return true;
                } catch (java.security.NoSuchAlgorithmException e) {
                    // Java старша за 15 не має Ed25519 (Mac чи Linux із системною Java 8, тікет #417): своя перевірка
                    log.info("Ed25519 is not available in this Java (" + System.getProperty("java.version") + "), using the built-in check");
                    if (Ed25519Java.verify(Base64.getDecoder().decode(k), message, s)) return true;
                } catch (Exception e) {
                    log.log(Level.FINE, "Horizon signature check", e);
                }
            }
        }
        return false;
    }

    /** SHA-256 архіву зі списку у форматі sha256sum («хеш  назва» або «хеш *назва»). */
    static String shaOf(byte[] sums, String asset) {
        for (String line : new String(sums, StandardCharsets.UTF_8).split("\\r?\\n")) {
            String[] p = line.trim().split("\\s+", 2);
            if (p.length == 2 && p[0].matches("[0-9a-fA-F]{64}") && p[1].replaceFirst("^\\*", "").equals(asset)) {
                return p[0].toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private static void cleanOldBuilds(File root, String keep, String previous) {
        File[] dirs = new File(root, "builds").listFiles(File::isDirectory);
        if (dirs == null) return;
        for (File d : dirs) {
            String n = d.getName();
            if (n.equals(keep.substring(0, 16)) || previous != null && n.equals(previous.substring(0, 16))) continue;
            try {
                deleteTree(d);
            } catch (IOException e) {
                log.log(Level.FINE, "Could not remove an old Horizon build " + d, e);
            }
        }
    }

    // ---------------------------------------------------------------- запуск

    /**
     * Запустити Horizon для встановленої збірки «Vanilla (Rust)»: збірка, серверний jar, підготовка ресурсів, гра.
     * Викликає Runner замість запуску Java. Повертає процес гри (стан і вихід дивиться звичайний обробник запуску).
     */
    public static Process start(Launcher launcher, Instance instance, Session session, VersionManifest version,
                                File javaHome, Consumer<ProgressObservable> progress) throws Exception {
        Build build;
        Set<String> clientOpts;
        JsonNode prepApi;
        try {
            build = ensureBuild(launcher, progress);
            try {
                clientOpts = options(launchApi(build.exe("horizon-client")));
                prepApi = launchApi(build.exe("horizon-prepare"));
            } catch (Blocked e) {
                build = otherAllowed(root(launcher), build, Horizon::launchApi);
                if (build == null) throw e;
                clientOpts = options(launchApi(build.exe("horizon-client")));
                prepApi = launchApi(build.exe("horizon-prepare"));
            }
        } catch (Blocked e) {
            BlockMark.write(root(launcher), true, e.sac);
            throw e;
        }
        BlockMark m = BlockMark.read(root(launcher), () -> true);
        if (m != null) {
            // 24.12.2026: з логів #455, #511, #564 не видно, чи гравець вимкнув захист, чи Windows змінила рішення
            log.info("Windows allows Horizon " + build.version + " after a block, Smart App Control on: " + smartAppControl());
        }
        BlockMark.started(root(launcher));
        Set<String> prepOpts = options(prepApi);
        String mc = prepApi.path("minecraft").asText(DEFAULT_MINECRAFT);
        if (!mc.equals(version.getId())) {
            // нова збірка Horizon хоче іншу версію гри: збірку «Vanilla (Rust)» потрібно оновити (список версій перечитається)
            Files.write(new File(root(launcher), "minecraft.txt").toPath(), mc.getBytes(StandardCharsets.UTF_8));
            instance.setUpdatePending(true);
            com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
            log.info("Horizon needs Minecraft " + mc + ", installed " + version.getId() + ": updating the build and launching again");
            throw new NewMinecraft(mc);
        }
        for (String o : new String[]{"--prepare", "--server-jar", "--version-json", "--client-jar", "--libraries-dir", "--assets-dir",
                "--java-home", "--output", "--check", "--complete", "--progress"}) {
            if (!prepOpts.contains(o)) throw new LauncherException("horizon-prepare has no " + o, tr("horizon.apiChanged", o));
        }
        for (String o : new String[]{"--resources", "--game-dir", "--home", "--session-stdin"}) {
            if (!clientOpts.contains(o)) throw new LauncherException("horizon-client has no " + o, tr("horizon.apiChanged", o));
        }

        File prepared = new File(root(launcher), "prepared/" + mc);
        File again = new File(root(launcher), REPREPARE);
        boolean force = again.isFile() && prepared.isDirectory();
        if (force) {
            // 21.12.2026 (тікет #564): минулий запуск упав з «Prepare resources with the launcher», хоча --check казав
            // «повні»: старі ресурси вбік, підготувати з нуля (~2 хв)
            File old = new File(prepared.getParentFile(), prepared.getName() + ".broken-" + System.currentTimeMillis());
            if (prepared.renameTo(old)) {
                log.info("Horizon resources marked broken by the last crash; preparing them again");
                try {
                    deleteTree(old);
                } catch (IOException e) {
                    log.log(java.util.logging.Level.WARNING, "Could not remove the old Horizon resources " + old, e);
                }
            } else {
                log.warning("Could not move the broken Horizon resources away: " + prepared);
            }
        }
        if (again.isFile() && !again.delete()) log.warning("Could not remove " + again);
        if (!check(build, prepared)) {
            File versionJson = new File(instance.getDir(), "mojang-version.json");
            if (!versionJson.isFile()) throw new LauncherException("No " + versionJson, tr("runner.updateRequired"));
            versionJson = knownVersionJson(launcher, build, versionJson, mc);
            File serverJar = serverJar(launcher, versionJson, mc, progress);
            File clientJar = launcher.getJarPath(version);
            List<String> cmd = new ArrayList<String>();
            cmd.add(build.exe("horizon-prepare").getAbsolutePath());
            add(cmd, "--prepare");
            add(cmd, "--server-jar", serverJar.getAbsolutePath());
            add(cmd, "--version-json", versionJson.getAbsolutePath());
            add(cmd, "--client-jar", clientJar.getAbsolutePath());
            add(cmd, "--libraries-dir", launcher.getLibrariesDir().getAbsolutePath());
            add(cmd, "--assets-dir", launcher.getAssets().getDir().getAbsolutePath());
            add(cmd, "--java-home", javaHome.getAbsolutePath());
            add(cmd, "--output", prepared.getAbsolutePath());
            add(cmd, "--complete");
            add(cmd, "--progress", "json");
            prepare(build, cmd, progress);
        }

        File game = instance.getContentDir();
        game.mkdirs();
        List<String> cmd = new ArrayList<String>();
        cmd.add(build.exe("horizon-client").getAbsolutePath());
        add(cmd, "--resources", prepared.getAbsolutePath());
        add(cmd, "--game-dir", game.getAbsolutePath());
        add(cmd, "--home", game.getAbsolutePath());
        add(cmd, "--session-stdin");
        progress.accept(new DefaultProgress(1, tr("horizon.starting")));
        com.gummer.launcher.util.RedirectGuard.logState();
        log.info("Launching Horizon " + build.version + ": " + cmd);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(game);
        // 14.12.2026 (гаммер: «одразу підгружай наші скіни в раст»): свій скін GummerCraft, коли ні сервер, ні акаунт
        // скіна не дали (Horizon бере його сам з HORIZON_OFFLINE_SKIN), див. GameSkins.horizonSkin
        String[] skin = com.gummer.launcher.lan.GameSkins.horizonSkin(launcher.getBaseDir(), session, launcher.getProperties());
        if (skin != null) {
            pb.environment().put("HORIZON_OFFLINE_SKIN", skin[0]);
            pb.environment().put("HORIZON_OFFLINE_SKIN_MODEL", skin[1]);
        }
        com.gummer.launcher.util.Wine.horizon(pb.environment(), com.gummer.launcher.util.Wine.version()); // тікет #689
        Process p = pb.start();
        try (OutputStream in = p.getOutputStream()) {
            in.write(sessionJson(session).getBytes(StandardCharsets.UTF_8));
        }
        return p;
    }

    /** JSON акаунта для {@code --session-stdin}. Без ліцензії: нік, офлайн-UUID, токен-заглушка (гра каже «not signed in»). */
    static String sessionJson(Session session) {
        com.fasterxml.jackson.databind.node.ObjectNode o = MAPPER.createObjectNode();
        String name = session.getName();
        String uuid = session.getUuid();
        if (uuid == null || uuid.trim().isEmpty()) {
            uuid = java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString();
        }
        String token = session.getAccessToken();
        o.put("name", name);
        o.put("uuid", uuid.replace("-", ""));
        boolean msa = session.getUserType() == UserType.MICROSOFT && session.isOnline() && token != null && !token.isEmpty();
        o.put("access_token", msa ? token : "0");
        if (msa) o.put("user_type", "msa");
        return o.toString();
    }

    private static void add(List<String> cmd, String... parts) {
        for (String p : parts) cmd.add(p);
    }

    /** {@code horizon-prepare --check --output}: 0 = ресурси повні і для цієї збірки. */
    private static boolean check(Build build, File prepared) throws Exception {
        if (!prepared.isDirectory()) return false;
        Process p = new ProcessBuilder(build.exe("horizon-prepare").getAbsolutePath(), "--check", "--output", prepared.getAbsolutePath())
                .redirectErrorStream(true).start();
        String out = readAll(p.getInputStream());
        int code = p.waitFor();
        if (code != 0) log.info("Horizon resources need preparing (" + code + "): " + out.trim());
        return code == 0;
    }

    private static void prepare(Build build, List<String> cmd, Consumer<ProgressObservable> progress) throws Exception {
        log.info("Preparing Horizon resources: " + cmd);
        final DefaultProgress state = new DefaultProgress(0, tr("horizon.preparing"));
        progress.accept(state);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        File err = File.createTempFile("horizon-prepare", ".log");
        pb.redirectError(err);
        Process p = pb.start();
        String error = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                try {
                    JsonNode j = MAPPER.readTree(line);
                    if (j.has("fraction")) state.setProgress(j.path("fraction").asDouble());
                    if (j.has("message")) {
                        log.info("horizon-prepare: " + j.path("message").asText());
                        state.setStatus(tr("horizon.preparing"));
                    }
                    if (j.has("error")) error = j.path("error").asText();
                } catch (IOException e) {
                    log.info("horizon-prepare: " + line);
                }
            }
        }
        int code = p.waitFor();
        String stderr = new String(Files.readAllBytes(err.toPath()), StandardCharsets.UTF_8);
        Files.deleteIfExists(err.toPath());
        if (code != 0) {
            log.warning("horizon-prepare failed (" + code + "): " + error + "\n" + stderr);
            throw new LauncherException("horizon-prepare exit " + code + ": " + error, tr("horizon.prepareFailed", error != null ? error : stderr.trim()));
        }
    }

    /** Файл версії, який знає ця збірка (Mojang перевипускає JSON тієї самої версії), див. {@link HorizonVersionJson}. */
    private static File knownVersionJson(Launcher launcher, Build build, File current, String mc) throws Exception {
        HorizonVersionJson.Fetch fetch = HorizonVersionJson.retrying(url ->
                HttpRequest.get(new URL(url)).execute().expectResponseCode(200).returnContent().asBytes(), 2000, 5000);
        File lock = new File(build.exe("horizon-prepare").getParentFile(), "research-lock.json");
        try {
            File known = HorizonVersionJson.pick(current, lock, new File(root(launcher), "version-json"), mc, fetch);
            if (!known.equals(current)) {
                HorizonVersionJson.libraries(known, launcher.getLibrariesDir(), Environment.getInstance(), fetch);
            }
            return known;
        } catch (IOException e) {
            throw new LauncherException(e, tr("horizon.prepareFailed", String.valueOf(e.getMessage())));
        }
    }

    /** Серверний jar цієї версії (потрібен лише для першої підготовки), з адреси Mojang у JSON версії, з перевіркою SHA-1. */
    private static File serverJar(Launcher launcher, File versionJson, String mc, Consumer<ProgressObservable> progress) throws Exception {
        JsonNode server = MAPPER.readTree(versionJson).path("downloads").path("server");
        String url = server.path("url").asText(null), sha1 = server.path("sha1").asText(null);
        if (url == null || sha1 == null) throw new IOException("No server download in " + versionJson);
        File f = new File(root(launcher), "server-" + mc + ".jar");
        if (f.isFile() && sha1.equalsIgnoreCase(hash(f, "SHA-1"))) return f;
        File tmp = new File(f.getPath() + ".part");
        fetchResuming(new URL(url), tmp, tr("horizon.serverJar"), progress);
        if (!sha1.equalsIgnoreCase(hash(tmp, "SHA-1"))) {
            Files.deleteIfExists(tmp.toPath());
            throw new IOException("Server jar SHA-1 mismatch");
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return f;
    }

    static final int FETCH_TRIES = 4;

    /**
     * 16.12.2026 (тікет #460): великий файл (серверний jar Mojang ~60 МБ, архів Horizon) з повторами і докачкою.
     * Раніше один обрив зв'язку («Connection closed with 10943940 bytes transferred, expected 62294556») зривав запуск
     * Vanilla (Rust), і наступна спроба качала все спочатку. Тепер до {@link #FETCH_TRIES} спроб; сервер, що вміє Range,
     * віддає лише залишок (206), інакше файл качається наново (200 перезаписує {@code tmp}).
     */
    static void fetchResuming(URL url, File tmp, String label, Consumer<ProgressObservable> progress) throws IOException, InterruptedException {
        Files.deleteIfExists(tmp.toPath());
        long total = -1;
        IOException last = null;
        for (int t = 0; t < FETCH_TRIES; t++) {
            HttpRequest req = HttpRequest.get(url);
            long have = tmp.isFile() ? tmp.length() : 0;
            if (have > 0 && total > have) {
                log.info("Resuming " + tmp.getName() + " from byte " + have + " of " + total);
                req.setResumeInfo(new HttpRequest.PartialDownloadInfo(total, have));
            }
            progress.accept(new Labelled(req, label));
            try {
                req.execute().expectResponseCode(200, 206).saveContent(tmp);
                return;
            } catch (IOException e) {
                if (e instanceof java.nio.channels.ClosedByInterruptException || Thread.currentThread().isInterrupted()) throw e;
                if (total < 0 && !req.isResumedRequest() && req.getContentLength() > 0) total = req.getContentLength();
                log.log(Level.WARNING, "Download of " + url + " broke at " + tmp.length() + " bytes (try " + (t + 1) + " of " + FETCH_TRIES + ")", e);
                last = e;
                if (t + 1 < FETCH_TRIES) Thread.sleep(2000L * (t + 1));
            }
        }
        throw last;
    }

    /** Windows не дала запустити програму Horizon ({@link #blockedByPolicy}). */
    public static final class Blocked extends LauncherException {
        public final boolean sac;

        Blocked(IOException cause, boolean sac) {
            super(cause, blockedText(sac));
            this.sac = sac;
        }
    }

    static String blockedText(boolean sac) {
        return sac ? tr("horizon.blockedSac") + "\n\n" + tr("horizon.blockedSacWays") : tr("horizon.blocked");
    }

    /**
     * Сторінка Smart App Control у «Безпеці Windows» (адреса з довідки Microsoft). Лише відкрити: захист вимикає і вмикає
     * тільки гравець.
     */
    public static boolean openSmartAppControl() {
        try {
            java.awt.Desktop.getDesktop().browse(new java.net.URI("windowsdefender://smartapp/"));
            return true;
        } catch (Exception e) {
            log.log(Level.INFO, "Could not open the Smart App Control page", e);
            return false;
        }
    }

    /**
     * 24.12.2026 (тікет #622: у звіті «Наразі проблем не знайдено», хоча Windows щойно не дала запустити гру): що саме
     * заблоковано, для Помічника. Файл {@code blocked.txt} у {@link #root}: «game» (гра не запускається) чи «update»
     * (нова збірка заблокована, гра йде на попередній), далі «sac» чи «policy».
     */
    public static final class BlockMark {
        static final String FILE = "blocked.txt";
        /** true: гра не запускається; false: заблоковано лише нову збірку. */
        public final boolean game;
        public final boolean sac;

        private BlockMark(boolean game, boolean sac) {
            this.game = game;
            this.sac = sac;
        }

        /** Позначка або null. Smart App Control вимкнули після блокування: позначка вже нічого не каже. */
        public static BlockMark read(File baseDir) {
            return read(new File(baseDir, "horizon"), Horizon::smartAppControl);
        }

        static BlockMark read(File root, java.util.function.BooleanSupplier sacOn) {
            File f = new File(root, FILE);
            if (!f.isFile()) return null;
            try {
                String[] p = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim().split(" ");
                if (p.length != 2 || !p[0].equals("game") && !p[0].equals("update")) return null;
                boolean sac = p[1].equals("sac");
                return sac && !sacOn.getAsBoolean() ? null : new BlockMark(p[0].equals("game"), sac);
            } catch (IOException e) {
                log.log(Level.FINE, "Could not read " + f, e);
                return null;
            }
        }

        static void write(File root, boolean game, boolean sac) {
            try {
                root.mkdirs();
                Files.write(new File(root, FILE).toPath(), ((game ? "game" : "update") + " " + (sac ? "sac" : "policy")).getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                log.log(Level.WARNING, "Could not write the Horizon block mark", e);
            }
        }

        /** Windows пустила програми поточної збірки: «гра не запускається» більше не правда. */
        static void started(File root) {
            BlockMark m = read(root, () -> true);
            if (m != null && m.game) clear(root);
        }

        static void clear(File root) {
            try {
                Files.deleteIfExists(new File(root, FILE).toPath());
            } catch (IOException e) {
                log.log(Level.WARNING, "Could not remove the Horizon block mark", e);
            }
        }

        /** Текст для Помічника; {@code version}: на якій збірці йде гра. */
        public String text(String version) {
            return game ? blockedText(sac) : tr("helper.find.horizonUpdateBlocked", version);
        }
    }

    /** Windows заборонила запуск файлу: 4551 керування застосунками (Smart App Control, WDAC), 1260 групова політика. */
    static boolean blockedByPolicy(IOException e) {
        String m = String.valueOf(e.getMessage());
        return m.contains("error=4551,") || m.contains("error=1260,");
    }

    /**
     * 15.12.2026 (тікети #427, #430): чи ввімкнено Smart App Control (Windows 11). Він блокує непідписані програми, а
     * Horizon не підписано; інакше запуск забороняє політика комп'ютера чи інший захист, і порада там інша.
     */
    static boolean smartAppControl() {
        try {
            return com.sun.jna.platform.win32.Advapi32Util.registryGetIntValue(com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE,
                    "SYSTEM\\CurrentControlSet\\Control\\CI\\Policy", "VerifiedAndReputablePolicyState") == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code --launch-api}: JSON з версією, Minecraft і опціями. */
    static JsonNode launchApi(File exe) throws Exception {
        Process p;
        try {
            p = new ProcessBuilder(exe.getAbsolutePath(), "--launch-api").start();
        } catch (IOException e) {
            // 15.12.2026 (тікет #427): «CreateProcess error=4551, An Application Control policy has blocked this file»
            if (blockedByPolicy(e)) {
                boolean sac = smartAppControl();
                log.warning("Windows blocked " + exe.getName() + ", Smart App Control on: " + sac);
                throw new Blocked(e, sac);
            }
            throw e;
        }
        p.getOutputStream().close();
        String out = readAll(p.getInputStream());
        int code = p.waitFor();
        if (code != 0) throw new IOException(exe.getName() + " --launch-api exit " + code);
        JsonNode j = MAPPER.readTree(out);
        if (!j.path("launch_api").asText("").startsWith("0.1.")) {
            log.warning(exe.getName() + " Launch API " + j.path("launch_api").asText() + " (expected 0.1.x)");
        }
        return j;
    }

    private static Set<String> options(JsonNode api) {
        Set<String> out = new HashSet<String>();
        for (JsonNode o : api.path("options")) out.add(o.path("name").asText());
        return out;
    }

    // ---------------------------------------------------------------- файли

    private static String readAll(InputStream in) throws IOException {
        try (InputStream i = in) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static String sha256(File f) throws Exception {
        return hash(f, "SHA-256");
    }

    private static String hash(File f, String algo) throws Exception {
        MessageDigest md = MessageDigest.getInstance(algo);
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void unzip(File zip, File to) throws IOException {
        String base = to.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[1 << 16];
            while ((e = z.getNextEntry()) != null) {
                File out = new File(to, e.getName());
                if (!out.getCanonicalPath().startsWith(base)) throw new IOException("Bad path in archive: " + e.getName());
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                out.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(out)) {
                    int n;
                    while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
                }
            }
        }
    }

    /** Linux: архів tar.gz розпаковує системний tar. */
    private static void untar(File tgz, File to) throws Exception {
        Process p = new ProcessBuilder("tar", "-xzf", tgz.getAbsolutePath(), "-C", to.getAbsolutePath()).redirectErrorStream(true).start();
        String out = readAll(p.getInputStream());
        if (p.waitFor() != 0) throw new IOException("tar failed: " + out);
    }

    private static void touch(File f) throws IOException {
        Files.write(f.toPath(), String.valueOf(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
    }

    private static void deleteTree(File f) throws IOException {
        if (!f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null && !Files.isSymbolicLink(f.toPath())) for (File k : kids) deleteTree(k);
        try {
            Files.deleteIfExists(f.toPath());
        } catch (java.nio.file.AccessDeniedException e) {
            // «лише читання» (так позначає файли OneDrive) чи щойно зайнята тека: зняти позначку і ще раз
            f.setWritable(true);
            try {
                Thread.sleep(150);
            } catch (InterruptedException x) {
                Thread.currentThread().interrupt();
            }
            Files.deleteIfExists(f.toPath());
        }
    }

    /** Прогрес завантаження з нашим підписом замість адреси. */
    private static final class Labelled implements ProgressObservable {
        private final ProgressObservable inner;
        private final String label;

        Labelled(ProgressObservable inner, String label) {
            this.inner = inner;
            this.label = label;
        }

        @Override
        public double getProgress() {
            return inner.getProgress();
        }

        @Override
        public String getStatus() {
            return label;
        }
    }
}
