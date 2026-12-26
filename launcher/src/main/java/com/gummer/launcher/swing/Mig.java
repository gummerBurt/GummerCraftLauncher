/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import net.miginfocom.layout.LC;
import net.miginfocom.swing.MigLayout;

import java.lang.reflect.Field;

/**
 * 25.12.2026: MigLayout без перерахунку всього вікна. MigLayout 3.7.4 після розкладки кожної нової панелі окремо рахує бажаний
 * розмір цілого вікна, щоб підігнати вікно під вміст, навіть коли про це не просили (перевіряє {@code null}, а там
 * {@code BoundSize.NULL_SIZE}). Розмір вікна від цього не міняється, а на старті і в великих вікнах це до половини часу.
 * Без бажаного розміру вікна в розкладці він виходить одразу. Усі розкладки лаунчера створюються тут ({@code MigRuleTest}).
 */
public final class Mig {

    private static final Field[] FIELDS = fields();

    private Mig() {
    }

    /** {@code MigLayout.lc}, {@code LC.packW}, {@code LC.packH}; null: інша версія бібліотеки, працює як раніше. */
    private static Field[] fields() {
        try {
            Field[] f = {MigLayout.class.getDeclaredField("lc"), LC.class.getDeclaredField("packW"), LC.class.getDeclaredField("packH")};
            for (Field x : f) x.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    public static MigLayout of(String layout) {
        return quiet(new MigLayout(layout));
    }

    public static MigLayout of(String layout, String columns) {
        return quiet(new MigLayout(layout, columns));
    }

    public static MigLayout of(String layout, String columns, String rows) {
        return quiet(new MigLayout(layout, columns, rows));
    }

    /** Замість {@code setLayoutConstraints}: нові обмеження повертають перерахунок вікна. */
    public static void layout(MigLayout m, String layout) {
        m.setLayoutConstraints(layout);
        quiet(m);
    }

    private static MigLayout quiet(MigLayout m) {
        if (FIELDS == null) return m;
        try {
            Object lc = FIELDS[0].get(m);
            FIELDS[1].set(lc, null);
            FIELDS[2].set(lc, null);
        } catch (IllegalAccessException | RuntimeException e) {
            // лишається звичайна розкладка
        }
        return m;
    }
}
