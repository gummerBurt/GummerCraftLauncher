/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;

import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 26.12.2026 (тікет #689): лаунчер для Windows, запущений через Wine на Linux чи Mac. Гра і Java бачать «Windows 10», тож
 * відрізнити можна лише за {@code wine_get_version} у {@code ntdll}: у справжній Windows такої функції немає.
 */
public final class Wine {
    private static final Logger log = Logger.getLogger(Wine.class.getName());
    private static volatile String version;

    private Wine() {
    }

    /** Версія Wine («10.0») або порожній рядок, якщо це не Wine. */
    public static String version() {
        String v = version;
        if (v == null) {
            v = "";
            if (Environment.getInstance().getPlatform() == Platform.WINDOWS) {
                try {
                    Function f = NativeLibrary.getInstance("ntdll").getFunction("wine_get_version");
                    v = String.valueOf(f.invokeString(new Object[0], false));
                    log.info("Running under Wine " + v);
                } catch (UnsatisfiedLinkError e) {
                    // справжня Windows
                } catch (Throwable t) {
                    log.log(Level.FINE, "Wine check failed", t);
                }
            }
            version = v;
        }
        return v;
    }

    /**
     * Змінні для гри Horizon під Wine. {@code HORIZON_SERVER_CORE=0} вимикає закріплення сервера світу за ядром процесора:
     * воно кличе {@code GetProcessDefaultCpuSets}, якої у Wine немає, і гра закривалась під час створення світу.
     */
    public static void horizon(Map<String, String> env, String wine) {
        if (!wine.isEmpty() && !env.containsKey("HORIZON_SERVER_CORE")) env.put("HORIZON_SERVER_CORE", "0");
    }
}
