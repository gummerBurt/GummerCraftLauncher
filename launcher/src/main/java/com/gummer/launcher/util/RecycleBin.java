/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinReg;

import java.io.File;
import java.util.logging.Logger;

/**
 * 28.12.2026 (світи видаленої збірки в кошик). {@code Desktop.moveToTrash} на Windows це SHFileOperation без
 * FOF_WANTNUKEWARNING (awt_Desktop.cpp в OpenJDK): файл, більший за місткість кошика, і будь-що на флешці чи мережевому
 * диску Windows стирає назавжди, а Java відповідає «успішно». Тому місткість перевіряється до видалення.
 */
public final class RecycleBin {
    private static final Logger log = Logger.getLogger(RecycleBin.class.getName());
    private static final String KEY = "Software/Microsoft/Windows/CurrentVersion/".replace('/', (char) 92);

    private RecycleBin() {
    }

    /** Чи вміститься стільки байтів у кошик диска, де лежить {@code f}. Не вдалось дізнатись: ні. Не Windows: так. */
    public static boolean fits(File f, long bytes) {
        if (Environment.getInstance().getPlatform() != Platform.WINDOWS) return true;
        try {
            char[] root = new char[1024], volume = new char[64];
            if (!Kernel32.INSTANCE.GetVolumePathName(f.getAbsolutePath(), root, root.length)) return false;
            String at = com.sun.jna.Native.toString(root);
            if (Kernel32.INSTANCE.GetDriveType(at) != 3) return false; // лише постійні диски мають кошик (DRIVE_FIXED)
            if (!Kernel32.INSTANCE.GetVolumeNameForVolumeMountPoint(at, volume, volume.length)) return false;
            String id = com.sun.jna.Native.toString(volume);
            id = id.substring(id.indexOf('{'), id.indexOf('}') + 1);
            if (number(KEY + "Policies" + (char) 92 + "Explorer", "NoRecycleFiles") == 1) return false;
            String vol = KEY + "Explorer" + (char) 92 + "BitBucket" + (char) 92 + "Volume" + (char) 92 + id;
            if (number(vol, "NukeOnDelete") == 1) return false;
            long mb = number(vol, "MaxCapacity");
            // запису ще немає (кошик цього диска не відкривали): Windows бере щонайменше 5% диска
            long max = mb >= 0 ? mb << 20 : new File(at).getTotalSpace() / 20;
            return bytes < max;
        } catch (RuntimeException | LinkageError e) {
            log.info("Recycle bin capacity is unknown for " + f + ": " + e);
            return false;
        }
    }

    private static long number(String key, String name) {
        if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key)
                || !Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, key, name)) return -1;
        return Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, key, name) & 0xffffffffL;
    }
}
