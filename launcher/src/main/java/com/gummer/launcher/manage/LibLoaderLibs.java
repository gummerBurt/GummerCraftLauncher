package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.logging.Logger;

/**
 * 06.12.2026 (власник, RLCraft 2.9.2d: гра падає до меню з {@code FileNotFoundException ... WhoCalled-1.1.jar}). Моди
 * nallar і MinimallyCorrect для 1.12 (TickProfiler, TickThreading та інші з {@code # LibLoader.jar}) на старті самі
 * качають свої бібліотеки за списком у MANIFEST.MF ({@code LibLoader-group/name/version/sha512hash/url/file N}): спершу з
 * jcenter.bintray.com (закрито), потім з Maven Central. WhoCalled 1.1 і JavaTransformer 1.8.3 на Maven Central немає,
 * тож у будь-якого гравця свіжа установка такої збірки падає.
 * <p>
 * LibLoader бере бібліотеку з диска, якщо файл {@code libraries/<група>/<назва>-<версія>/<назва>-<версія>.jar} у теці гри
 * вже є і його SHA-512 збігається з маніфестом. Тут перед запуском такі файли кладуться заздалегідь: ті самі шляхи, ті самі
 * байти (повний SHA-512 з маніфесту мода), з дзеркал, де вони ще є (сховище самого автора repo.nallar.me і сховище Sponge).
 * Лише версії без мітки (для «-SNAPSHOT», «-CR1» LibLoader додає до теки частину хешу, і такі він бере з самого мода чи
 * з Maven Central), лише бібліотеки без вкладеного файлу ({@code LibLoader-fileN}) і лише збірки до 1.13.
 */
public final class LibLoaderLibs {

    private static final Logger log = Logger.getLogger(LibLoaderLibs.class.getName());

    /** Сховища в порядку спроб: перші два мають усе, що вже зникло з jcenter. */
    private static final String[] MIRRORS = {
            "https://repo1.maven.org/maven2/",
            "https://repo.nallar.me/",
            "https://repo.spongepowered.org/repository/maven-public/",
    };
    private static final int TIMEOUT = 15000;
    private static final long MAX_SIZE = 64L * 1024 * 1024;

    /** Бібліотеки з маніфесту мода (за шляхом, розміром і датою jar). */
    private static final Map<String, List<Lib>> CACHE = new ConcurrentHashMap<String, List<Lib>>();

    static final class Lib {
        final String group, name, version, sha512;

        Lib(String group, String name, String version, String sha512) {
            this.group = group;
            this.name = name;
            this.version = version;
            this.sha512 = sha512;
        }

        /** Шлях так, як його будує LibLoader для версії без мітки. */
        String localPath() {
            return group.replace('.', '/') + "/" + name + "-" + version + "/" + name + "-" + version + ".jar";
        }

        String mavenPath() {
            return group.replace('.', '/') + "/" + name + "/" + version + "/" + name + "-" + version + ".jar";
        }

        @Override
        public String toString() {
            return group + ":" + name + ":" + version;
        }
    }

    private LibLoaderLibs() {
    }

    /**
     * Докласти бібліотеки, яких бракує (мережа: не з потоку інтерфейсу). Повертає покладені ({@code група:назва:версія}).
     * Будь-яка помилка лише в журнал: гра запускається як і раніше.
     */
    public static List<String> beforeLaunch(Instance instance) {
        List<String> done = new ArrayList<String>();
        try {
            String game = ModrinthBrowse.gameVersionOf(instance);
            int[] g = McRange.parse(game);
            if (g == null || McRange.cmp(g, new int[]{1, 13}) >= 0) return done;
            if (!"forge".equals(PreLaunchCheck.loaderOf(instance))) return done;
            done = place(instance.getContentDir());
            if (!done.isEmpty()) log.info("LibLoader libraries placed for " + instance.getName() + ": " + done);
        } catch (RuntimeException e) {
            log.info("LibLoader library check failed: " + e);
        }
        return done;
    }

    /** Те саме для теки гри (з {@code mods} і {@code libraries}) без перевірки версії гри. */
    static List<String> place(File gameDir) {
        List<String> done = new ArrayList<String>();
        {
            File mods = new File(gameDir, "mods");
            File[] jars = mods.listFiles();
            if (jars == null) return done;
            java.util.Set<String> seen = new java.util.HashSet<String>();
            for (File jar : jars) {
                String n = jar.getName().toLowerCase(Locale.ROOT);
                if (!jar.isFile() || !n.endsWith(".jar")) continue;
                for (Lib lib : libsOf(jar)) {
                    if (!seen.add(lib.localPath())) continue;
                    File target = new File(new File(gameDir, "libraries"), lib.localPath());
                    try {
                        if (target.isFile() && lib.sha512.equalsIgnoreCase(sha512(target))) continue;
                        if (fetch(lib, target)) done.add(lib.toString());
                    } catch (IOException | RuntimeException e) {
                        log.info("LibLoader library " + lib + " not placed: " + e);
                    }
                }
            }
        }
        return done;
    }

    /** Бібліотеки з маніфесту jar, які можна покласти заздалегідь (порожньо, якщо LibLoader-списку немає). */
    static List<Lib> libsOf(File jar) {
        String key = jar.getAbsolutePath() + "|" + jar.length() + "|" + jar.lastModified();
        List<Lib> cached = CACHE.get(key);
        if (cached != null) return cached;
        List<Lib> out = new ArrayList<Lib>();
        try (JarFile j = new JarFile(jar, false)) {
            Manifest mf = j.getManifest();
            if (mf != null) out = parse(mf.getMainAttributes());
        } catch (IOException | RuntimeException e) {
            // битий jar: без бібліотек
        }
        CACHE.put(key, out);
        return out;
    }

    static List<Lib> parse(Attributes a) {
        List<Lib> out = new ArrayList<Lib>();
        for (int i = 0; i < 200; i++) {
            String group = a.getValue("LibLoader-group" + i);
            if (group == null) break;
            String name = a.getValue("LibLoader-name" + i), version = a.getValue("LibLoader-version" + i);
            String hash = a.getValue("LibLoader-sha512hash" + i);
            if (a.getValue("LibLoader-file" + i) != null || a.getValue("LibLoader-classifier" + i) != null) continue;
            if (name == null || version == null || hash == null) continue;
            if (!version.matches("\\d+(\\.\\d+)*") || !hash.matches("[0-9a-fA-F]{128}")) continue;
            if (!group.matches("[A-Za-z0-9_.\\-]+") || !name.matches("[A-Za-z0-9_.\\-]+")) continue;
            out.add(new Lib(group, name, version, hash.toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    private static boolean fetch(Lib lib, File target) throws IOException {
        File dir = target.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        File part = new File(dir, target.getName() + ".part");
        for (String m : MIRRORS) {
            try {
                if (!download(new URL(m + lib.mavenPath()), part)) continue;
                if (!lib.sha512.equalsIgnoreCase(sha512(part))) {
                    log.info("LibLoader library " + lib + " from " + m + ": wrong hash");
                    continue;
                }
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                log.info("LibLoader library " + lib + " placed from " + m);
                return true;
            } catch (IOException e) {
                log.info("LibLoader library " + lib + " from " + m + ": " + e);
            } finally {
                if (part.exists() && !part.delete()) part.deleteOnExit();
            }
        }
        return false;
    }

    private static boolean download(URL url, File to) throws IOException {
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "GummerCraft-Launcher");
        try {
            if (c.getResponseCode() != 200) return false;
            long size = 0;
            byte[] buf = new byte[65536];
            try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(to.toPath())) {
                for (int r; (r = in.read(buf)) > 0; ) {
                    size += r;
                    if (size > MAX_SIZE) throw new IOException("too large");
                    out.write(buf, 0, r);
                }
            }
            return true;
        } finally {
            c.disconnect();
        }
    }

    static String sha512(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-512");
            byte[] buf = new byte[65536];
            try (InputStream in = Files.newInputStream(f.toPath())) {
                for (int r; (r = in.read(buf)) > 0; ) md.update(buf, 0, r);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
