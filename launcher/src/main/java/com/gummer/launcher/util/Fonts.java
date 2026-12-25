/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import java.awt.Font;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Той самий шрифт іншої жирності, один на весь лаунчер.
 *
 * <p>25.12.2026 (гаммер: «в одній сесії накопичується дуже багато, і лаунчер перестає бути плавним»): шрифт інтерфейсу
 * складений (Inter і запасні для решти знаків), і {@link Font#deriveFont(int, float)} з іншою жирністю щоразу робить
 * новий складений шрифт з порожнім кешем літер. Полиця збірок, вкладки, панель спільноти просили його на кожне
 * малювання: літери щоразу малювались з нуля, а старі шрифти лишались у пам'яті. Тут кожен такий шрифт робиться один
 * раз. Зміна самого розміру ({@link Font#deriveFont(float)}) нового шрифту не створює, її сюди переносити не треба.</p>
 */
public final class Fonts {

    /** Розмірів кілька десятків; межа лише на випадок, коли розмір їде за шириною вікна. */
    private static final int MAX = 2000;
    private static final Map<Key, Font> DONE = new ConcurrentHashMap<Key, Font>();

    private Fonts() {
    }

    public static Font derive(Font f, int style) {
        return derive(f, style, f.getSize2D());
    }

    public static Font derive(Font f, int style, float size) {
        if (f.getStyle() == style) return f.deriveFont(size); // той самий набір літер
        Key k = new Key(f, style, size);
        Font r = DONE.get(k);
        if (r == null) {
            if (DONE.size() >= MAX) DONE.clear();
            r = f.deriveFont(style, size);
            Font was = DONE.putIfAbsent(k, r);
            if (was != null) r = was;
        }
        return r;
    }

    private static final class Key {
        private final Font base;
        private final int style;
        private final float size;
        /** Складений шрифт і голий файл з тією самою назвою для Java рівні, а запасні знаки має лише перший. */
        private final boolean spare;

        Key(Font base, int style, float size) {
            this.base = base;
            this.style = style;
            this.size = size;
            this.spare = base.canDisplay(0x4E2D);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) return false;
            Key k = (Key) o;
            return style == k.style && size == k.size && spare == k.spare && base.equals(k.base);
        }

        @Override
        public int hashCode() {
            return (base.hashCode() * 31 + style) * 31 + Float.floatToIntBits(size);
        }
    }
}
