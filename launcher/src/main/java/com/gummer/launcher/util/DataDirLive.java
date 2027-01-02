/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.stats.InstallId;
import com.gummer.launcher.support.LauncherLogFile;
import com.skcraft.launcher.InstanceList;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 01.01.2027 (гаммер: «а чому перезапускає? Інакше не можна?»): новачок обрав диск ще до першої збірки, і лаунчер
 * переходить туди на ходу. {@link DataDirMove} перезапускає, бо переносить готові гігабайти і відкриті файли. Тут
 * збірок ще немає: копіюється кілька мегабайтів (налаштування, акаунт, кеші, jar лаунчера), {@code bootstrap.yml}
 * вказує на нову теку, і те, що лаунчер відкрив на старті, перемикається на неї одразу.
 *
 * <p>Тому вимкнений посеред роботи ПК нічого не губить: з цієї миті все пишеться в нову теку, а наступний старт іде
 * вже з неї. Старе прибирає {@link DataDirMove#finishPending} на тому ж наступному старті.</p>
 */
public final class DataDirLive {

    private static final Logger log = Logger.getLogger(DataDirLive.class.getName());
    /** Більше за це в теці вже не «щойно встановлений лаунчер»: тоді звичайне перенесення з перезапуском. */
    static final long SMALL = 300L * 1024 * 1024;

    private DataDirLive() {
    }

    /** Збірок ще немає і копіювати майже нічого. Не з потоку інтерфейсу. */
    public static boolean possible(File base) {
        return !hasBuilds(base) && DataDirMove.size(DataDirMove.entries(base)) < SMALL;
    }

    /**
     * Чи є в теці хоч одна справжня збірка. 02.01.2027: майстер, показуючи моди, сам створює порожню теку
     * {@code instances/fabric-1.21.1/minecraft}, і за самими теками лаунчер вважав, що збірка вже є, та ігнорував обраний диск.
     */
    public static boolean hasBuilds(File base) {
        return count(base) > 0;
    }

    /** Скільки справжніх збірок у теці даних: порожні теки ({@link InstanceList#isPhantom}) не рахуються, як і в переліку збірок. */
    public static int count(File base) {
        File[] d = new File(base, "instances").listFiles(File::isDirectory);
        int n = 0;
        if (d != null) for (File i : d) if (!InstanceList.isPhantom(i)) n++;
        return n;
    }

    /** Теку даних задає {@code bootstrap.yml}, і його можна переписати (портативний лаунчер гравець уже поклав куди хотів). */
    public static boolean movable(File base) {
        File cfg = DataDirMoveUi.configuredDir();
        return cfg != null && DataDirMove.same(cfg.getAbsoluteFile(), base.getAbsoluteFile()) && DataDirMove.canSwitch();
    }

    /**
     * Перейти на {@code target}. Не з потоку інтерфейсу. Виняток: нічого не змінилось, лаунчер працює там, де був.
     */
    public static void move(Launcher launcher, File target) throws IOException {
        move(launcher, target, DataDirMoveUi.switchTo);
    }

    static void move(Launcher launcher, File target, DataDirMove.IOAction<File> switchTo) throws IOException {
        final File from = launcher.getBaseDir().getAbsoluteFile(), to = target.getAbsoluteFile();
        InstallId.get(from); // щоб номер установки вже був на диску: інакше наступний старт рахувався б новим гравцем
        LauncherPrefs.flush();
        Persistence.commitAndForget(launcher.getConfig());
        File[] hollows = new File(from, "instances").listFiles(File::isDirectory);
        if (hollows != null) for (File h : hollows) if (InstanceList.isPhantom(h)) DataDirMove.deleteTree(h); // інакше стара тека лишилась би «зі збіркою»
        List<File> copied = new ArrayList<File>(), old = DataDirMove.entries(from);
        Files.createDirectories(to.toPath());
        try {
            for (File f : old) {
                if (DataDirMove.DROP.contains(f.getName())) continue;
                File dst = new File(to, f.getName());
                if (dst.exists()) continue;
                copied.add(dst);
                copy(f.toPath(), dst.toPath());
            }
            // кеш, який саме пишеться, пропустити можна, а налаштування, акаунт і звернення ні
            for (String n : DataDirCheck.CARRY) {
                File a = new File(from, n), b = new File(to, n);
                if (a.isFile() && !b.isFile()) Files.copy(a.toPath(), b.toPath());
            }
            DataDirMove.rewritePaths(from, to);
            List<File> later = new ArrayList<File>(old);
            later.add(new File(from, DataDirMove.ALL));
            DataDirMove.writeMarker(to, from, later);
            switchTo.run(to);
        } catch (IOException | RuntimeException e) {
            for (File f : copied) DataDirMove.deleteTree(f);
            new File(to, DataDirMove.MARKER).delete();
            String[] rest = to.list();
            if (rest != null && rest.length == 0) to.delete();
            throw e;
        }
        launcher.moveTo(to);
        Persistence.rebind(launcher.getConfig(), new File(to, "config.json"));
        Persistence.rebind(launcher.getAccounts(), new File(to, "accounts.dat"));
        Persistence.commitAndForget(launcher.getConfig());
        LauncherPrefs.follow(to);
        LauncherPrefs.flush();
        LauncherLogFile.follow(to);
        launcher.useTranslator();
        log.info("Data dir: now " + to + " (was " + from + "), no restart");
    }

    private static void copy(final Path src, final Path dst) throws IOException {
        Files.walkFileTree(src, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(dst.resolve(src.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                try {
                    Files.copy(file, dst.resolve(src.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    log.log(Level.INFO, "Data dir: skipped busy " + file, e); // кеш чи лог, що пишеться саме зараз
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
