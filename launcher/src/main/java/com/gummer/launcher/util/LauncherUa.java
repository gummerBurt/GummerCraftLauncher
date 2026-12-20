/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.shared.Toolbox;

/**
 * User-Agent запитів самого лаунчера з його справжньою версією (17.12.2026).
 *
 * <p>Стартер ({@code Bootstrap}) завантажує jar лаунчера через {@code URLClassLoader} з власним завантажувачем як
 * батьківським, тому клас {@link Toolbox} з модуля launcher-shared береться зі стартера, і в
 * {@code Toolbox.USER_AGENT} стоїть версія стартера (на 16.12 у 700 з 719 людей «1.40.0»), а не лаунчера.
 * Статистика Jarvis з логу CDN через це не бачила версій лаунчера. Тут версія підставляється з цього модуля
 * (blossom замінює токен під час збірки), решта рядка (ОС, Java) лишається з {@link Toolbox}.</p>
 */
public final class LauncherUa {

    public static final String USER_AGENT = withVersion(Toolbox.USER_AGENT, "@version@");

    private LauncherUa() {
    }

    /** {@code GCLauncher/<будь-що> (...)} → {@code GCLauncher/<version> (...)}; інший рядок або незамінений токен без змін. */
    static String withVersion(String ua, String version) {
        if (ua == null || !ua.startsWith("GCLauncher/") || version == null || version.isEmpty() || version.startsWith("@")) {
            return ua;
        }
        int sp = ua.indexOf(' ');
        return "GCLauncher/" + version + (sp < 0 ? "" : ua.substring(sp));
    }
}
