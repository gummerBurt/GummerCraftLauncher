/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.shared.BootstrapConfig;

/**
 * 06.12.2026 (аудит мікрозатримок): {@code BootstrapConfig.get()} при кожному виклику питає Windows про теку
 * «Документи» ({@code SharedData.getFileChooseDefaultDir}, системний потік оболонки, проба: ~10 мс), а налаштування
 * кличуть його з потоку інтерфейсу. Сам об'єкт конфігу і так один на процес, тож посилання на нього тримається тут.
 * Саме тут, а не в {@code launcher-shared}: той модуль входить і в завантажувач усередині exe, і будь-яка зміна в ньому
 * вимагає нового підписаного exe замість хотфікса лише jar.
 */
public final class BootCfg {
    private static volatile BootstrapConfig cfg;

    private BootCfg() {
    }

    public static BootstrapConfig get() {
        BootstrapConfig c = cfg;
        if (c == null) {
            // 01.01.2027: проба і тестовий лаунчер «як новачок» тримають свій bootstrap.yml, справжнього не чіпають
            String own = System.getProperty("gc.preview.boot", "").trim();
            cfg = c = own.isEmpty() ? BootstrapConfig.get() : BootstrapConfig.get(BootstrapConfig.class, new java.io.File(own));
        }
        return c;
    }
}
