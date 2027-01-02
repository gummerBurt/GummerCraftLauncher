/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.crash.DiskCheck;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 01.01.2027 (гаммер: «майстер має питати, на який диск зберігати модпаки»): на яких дисках новачок може тримати
 * збірки. Лише вбудовані диски, на які можна писати і де вистачить місця. Флешка, мережевий диск чи розділ, про який
 * Windows нічого не сказала, сюди не потрапляють: тоді лаунчер поводиться так, наче диск один, і не питає.
 */
public final class Disks {

    private static final Logger log = Logger.getLogger(Disks.class.getName());
    private static final long GB = 1024L * 1024 * 1024;
    /** Менше вільного місця: на такий диск збірку не радимо (перша збірка з грою це близько 1 ГБ). */
    public static final long ENOUGH = 5 * GB;
    /** На теперішньому диску вільно менше: одразу обрано просторіший. */
    static final long ROOMY = 50 * GB;

    /** Які диски є (у пробах і тестах своє). */
    static java.util.function.Supplier<File[]> roots = File::listRoots;
    /** Чи це вбудований диск. */
    static Predicate<File> internal = Disks::builtIn;

    private Disks() {
    }

    public static final class Disk {
        /** «D:\» */
        public final File root;
        /** Тека даних лаунчера на цьому диску. */
        public final File dir;
        public final long free;
        /** Дані лаунчера вже на цьому диску. */
        public final boolean current;
        /** Там уже є тека GummerCraft зі збірками (лишилась від минулого разу). */
        public final boolean ours;
        /** 02.01.2027: теку гравець вказав сам, тож показуємо шлях, а не літеру диска. */
        public boolean custom;

        Disk(File root, File dir, long free, boolean current, boolean ours) {
            this.root = root;
            this.dir = dir;
            this.free = free;
            this.current = current;
            this.ours = ours;
        }

        /** «D:» */
        public String letter() {
            return letterOf(root);
        }
    }

    static String letterOf(File root) {
        String p = root.getPath();
        return p.endsWith("\\") || p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /**
     * Диски, між якими є що обирати: теперішній першим. Порожньо: обирати немає з чого, питати не треба. Не з потоку
     * інтерфейсу: жорсткий диск, що спав, розкручується кілька секунд.
     */
    public static List<Disk> forBuilds(File base) {
        List<Disk> out = new ArrayList<Disk>();
        if (!windows() || "one".equals(System.getProperty("gc.preview.disks"))) return out;
        try {
            File b = base.getAbsoluteFile();
            String here = DiskCheck.drive(b).toUpperCase(Locale.ROOT);
            File[] all = roots.get();
            if (all == null) return out;
            for (File r : all) {
                if (r.getPath().toUpperCase(Locale.ROOT).equals(here)) {
                    out.add(0, new Disk(r, b, DiskCheck.free(b), true, false));
                    continue;
                }
                long free = r.getUsableSpace();
                if (free < ENOUGH || !internal.test(r)) continue;
                DataDirMove.Target t = DataDirMove.resolve(new File(r, folder()), b);
                if (t.kind != DataDirMove.Kind.MOVE && t.kind != DataDirMove.Kind.EXISTING) continue;
                out.add(new Disk(r, t.dir, free, false, t.kind == DataDirMove.Kind.EXISTING));
            }
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.INFO, "Disks: could not list", e);
            return Collections.emptyList();
        }
        // теперішній диск не знайшовся (мережева тека «Документи») чи він єдиний: обирати немає з чого
        if (out.size() < 2 || !out.get(0).current) out.clear();
        return out;
    }

    /** Який диск обрати одразу: теперішній, а коли на ньому тісно, той, де вільно найбільше. */
    public static Disk best(List<Disk> disks) {
        Disk now = disks.get(0), best = now;
        if (now.free >= ROOMY) return now;
        for (Disk d : disks) if (d.free > best.free) best = d;
        return best;
    }

    /** Назва теки на іншому диску; тестовий лаунчер бере свою, щоб не чіпати справжньої. */
    private static String folder() {
        String test = System.getProperty("gc.preview.folder", "").trim();
        return test.isEmpty() ? "GummerCraft" : test;
    }

    private static boolean windows() {
        return System.getProperty("os.name", "").startsWith("Windows");
    }

    /** STORAGE_BUS_TYPE: USB, SD, MMC і файлові віртуальні диски (ISO, VHD) вбудованими не вважаємо. */
    private static final int USB = 7, SD = 12, MMC = 13, VIRTUAL_FILE = 15;
    private static final int DRIVE_FIXED = 3, IOCTL_STORAGE_QUERY_PROPERTY = 0x2D1400;

    private static boolean builtIn(File root) {
        com.sun.jna.platform.win32.Kernel32 k = com.sun.jna.platform.win32.Kernel32.INSTANCE;
        String letter = letterOf(root);
        if (k.GetDriveType(letter + "\\") != DRIVE_FIXED) return false;
        // зовнішній жорсткий диск для Windows теж «локальний», тож питаємо, як його підключено (прав адміністратора не треба)
        com.sun.jna.platform.win32.WinNT.HANDLE h = k.CreateFile("\\\\.\\" + letter, 0, 3, null, 3, 0, null);
        if (h == null || com.sun.jna.platform.win32.WinBase.INVALID_HANDLE_VALUE.equals(h)) return false;
        try {
            com.sun.jna.Memory in = new com.sun.jna.Memory(12), got = new com.sun.jna.Memory(1024);
            in.clear();
            got.clear();
            com.sun.jna.ptr.IntByReference n = new com.sun.jna.ptr.IntByReference();
            if (!k.DeviceIoControl(h, IOCTL_STORAGE_QUERY_PROPERTY, in, 12, got, 1024, n, null) || n.getValue() < 32) return false;
            int bus = got.getInt(28);
            return bus != USB && bus != SD && bus != MMC && bus != VIRTUAL_FILE;
        } finally {
            k.CloseHandle(h);
        }
    }
}
