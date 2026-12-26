/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.util.CloudFiles;
import com.gummer.launcher.util.LevelDat;
import com.gummer.launcher.util.OfflineUuid;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.UserType;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.logging.Logger;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 26.12.2026 (гаммер: «світ з одиночної гри на сервер»): світ збірки одним zip для ГК хосту. Сам світ на комп'ютері лише
 * читається. Речі власника в одиночній грі прив'язані до номера, з яким він грав, а сервер шукає їх за своїм: без ліцензії
 * це номер з ніка, з ліцензією справжній. Тому в архів вони лягають під обома.
 */
public final class WorldToServer {
    private static final Logger log = Logger.getLogger(WorldToServer.class.getName());

    /** Світ, який можна взяти на сервер. */
    public static final class World {
        public final File dir;
        /** Назва, як її дав гравець. */
        public final String title;
        /** Скільки займе на сервері, байтів. */
        public final long size;
        final LevelDat dat;

        World(File dir, LevelDat dat, long size) {
            this.dir = dir;
            this.dat = dat;
            this.size = size;
            this.title = dat.name == null ? dir.getName() : dat.name.replaceAll("\u00a7.", "").trim();
        }
    }

    private WorldToServer() {
    }

    /** Світи збірки, які відкриє сервер з грою {@code mc}, від останнього зіграного. Читає диск: не з потоку вікна. */
    public static List<World> list(Instance instance, String mc) {
        List<World> l = new ArrayList<World>();
        for (File f : Worlds.list(instance)) {
            try {
                LevelDat d = LevelDat.read(new File(f, "level.dat"));
                if (Worlds.compareGame(d.version, mc) <= 0) l.add(new World(f, d, files(f).values().stream().mapToLong(File::length).sum()));
            } catch (IOException e) {
                log.info("World " + f.getName() + " cannot go to a server: " + e);
            }
        }
        return l;
    }

    /** Назви світів з новішої гри. У списку їх немає, і без пояснення гравець шукав би, куди вони зникли. */
    public static List<String> newer(Instance instance, String mc) {
        List<String> l = new ArrayList<String>();
        for (File f : Worlds.list(instance)) {
            try {
                LevelDat d = LevelDat.read(new File(f, "level.dat"));
                if (Worlds.compareGame(d.version, mc) > 0) l.add(new World(f, d, 0).title);
            } catch (IOException e) {
                // про такий файл вже написав list()
            }
        }
        return l;
    }

    /** Під якими номерами сервер може шукати цього гравця: без ліцензії і, коли акаунт ліцензійний, справжній. */
    static Set<UUID> players(Launcher launcher) {
        SavedSession s = launcher == null || launcher.getAccounts().getSize() == 0 ? null : launcher.getAccounts().getElementAt(0);
        return s == null ? new LinkedHashSet<UUID>() : players(s.getUsername(), s.getType() == UserType.MICROSOFT ? s.getUuid() : null);
    }

    static Set<UUID> players(String nick, String licensed) {
        Set<UUID> to = new LinkedHashSet<UUID>();
        to.add(UUID.fromString(OfflineUuid.standard(nick.trim())));
        UUID real = WorldImport.uuid(licensed);
        if (real != null) to.add(real);
        return to;
    }

    /** Усе, крім файлу блокування і великих кешів далекого краєвиду: їх моди створять наново. */
    static boolean wanted(String path) {
        String p = path.toLowerCase(Locale.ROOT), n = p.substring(p.lastIndexOf('/') + 1);
        return !n.equals("session.lock") && !n.startsWith("distanthorizons.sqlite") && !p.startsWith("voxy/");
    }

    private static Map<String, File> files(final File world) throws IOException {
        final Map<String, File> out = new LinkedHashMap<String, File>();
        final Path root = world.toPath();
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes at) {
                return !d.equals(root) && CloudFiles.isLink(d, at) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes at) {
                String rel = root.relativize(f).toString().replace(File.separatorChar, '/');
                if (CloudFiles.isFile(f, at) && wanted(rel)) out.put(rel, f.toFile());
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    /**
     * Zip з однією текою {@code world}. Повертає його sha1.
     *
     * @param to номери, під якими власник зайде на сервер
     * @param pct скільки зроблено, відсотків
     */
    static String pack(World w, Set<UUID> to, File zip, IntConsumer pct) throws IOException {
        Map<String, File> files = files(w.dir);
        // level.dat міг змінитись після того, як відкрили вікно
        Map<String, byte[]> own = owned(LevelDat.read(new File(w.dir, "level.dat")), files, to);
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-1");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        long done = 0;
        byte[] buf = new byte[64 * 1024];
        try (ZipOutputStream out = new ZipOutputStream(new DigestOutputStream(new BufferedOutputStream(new FileOutputStream(zip), 1 << 20), md), StandardCharsets.UTF_8)) {
            out.setLevel(Deflater.BEST_SPEED); // шматки світу вже стиснуті
            for (Map.Entry<String, byte[]> e : own.entrySet()) {
                out.putNextEntry(new ZipEntry("world/" + e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
            for (Map.Entry<String, File> e : files.entrySet()) {
                if (own.containsKey(e.getKey())) continue;
                try (InputStream in = Files.newInputStream(e.getValue().toPath())) {
                    out.putNextEntry(new ZipEntry("world/" + e.getKey()));
                    for (int n; (n = in.read(buf)) > 0; ) {
                        out.write(buf, 0, n);
                        done += n;
                        pct.accept((int) Math.min(99, 100 * done / Math.max(1, w.size)));
                    }
                    out.closeEntry();
                }
            }
        }
        return ServerMaker.hex(md);
    }

    /** Файли власника під новими номерами. Вони важливіші за однойменні зі світу: грав він саме з цими речами. */
    static Map<String, byte[]> owned(LevelDat dat, Map<String, File> files, Set<UUID> to) throws IOException {
        Map<String, byte[]> own = new LinkedHashMap<String, byte[]>();
        UUID from = dat.player;
        for (UUID t : to) {
            byte[] me = dat.playerFile(t);
            if (me != null) own.put("playerdata/" + t + ".dat", me);
            if (from == null || from.equals(t)) continue;
            String a = from.toString(), b = t.toString();
            for (Map.Entry<String, File> e : files.entrySet()) {
                String path = e.getKey(), name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
                if (!name.contains(a)) continue;
                String as = path.substring(0, path.length() - name.length()) + name.replace(a, b);
                if (own.containsKey(as)) continue;
                own.put(as, as.matches("(playerdata|players/data)/[0-9a-f-]+\\.dat(_old)?") ? LevelDat.playerFile(e.getValue(), t) : renamed(e.getValue(), name, a, b));
            }
        }
        return own;
    }

    /** Досягнення, статистика, квести: у текстових файлах номер буває ще й усередині. */
    private static byte[] renamed(File f, String name, String a, String b) throws IOException {
        byte[] x = Files.readAllBytes(f.toPath());
        if (!name.matches(".*\\.(json|json5|snbt|txt|toml|yml|yaml)")) return x;
        String s = new String(x, StandardCharsets.UTF_8);
        return s.replace(a, b).replace(a.replace("-", ""), b.replace("-", "")).replace(a.toUpperCase(Locale.ROOT), b.toUpperCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8);
    }
}
