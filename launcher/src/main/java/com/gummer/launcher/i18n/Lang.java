/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.i18n;

import java.util.Locale;

public enum Lang {
    UKRAINIAN("\u0423\u043A\u0440\u0430\u0457\u043D\u0441\u044C\u043A\u0430", "uk_ua", ""), // encode ukrainian via unicode
    ENGLISH("English", "en_us", "");

    private final String name;
    private final String id;
    private final String translataor;

    Lang(String name, String id, String translator) {
        this.name = name;
        this.id = id;
        this.translataor = translator;
    }

    public String getName() {
        return this.name;
    }

    public String getId() {
        return this.id;
    }

    /**
     * 24.12.2026: дати та числа мовою лаунчера, а не Windows. Доти {@code SharedLocale.getLocale()} був мовою системи, і в
     * англійському лаунчері на українській Windows виходило «until грудня 27», а в українському на російській «27 декабря».
     */
    public Locale getLocale() {
        return new Locale(id.substring(0, 2), id.substring(3).toUpperCase(Locale.ROOT));
    }

    public String getTranslataor() {
        return this.translataor;
    }

    public static Lang getFromName(String name) {
        for (Lang la : values()) {
            if (la.getName().equals(name)) {
                return la;
            }
        }
        return UKRAINIAN;
    }
}