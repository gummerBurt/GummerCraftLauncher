/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 22.12.2026 (гаммер: «три крапочки мають йти доти, доки все що на екрані бачить гравець не прогрузиться»): хто з
 * намальованого ще чекає на картинку. {@link DockFlow} малює картки в невидиму картинку, а обкладинки і голови
 * скінів самі кажуть сюди, що їх ще немає. Лише потік Swing.
 */
final class Loads {
    private static List<BooleanSupplier> to;

    private Loads() {
    }

    private static boolean patient;

    /**
     * 23.12.2026: малюється ще до показу (під трьома крапками чи наперед), тож важкі картинки можна складати у фоні: список
     * дочекається їх. Показаному списку ні: на місці картинки мигнула б порожнеча.
     */
    static boolean patient() {
        return to != null && patient;
    }

    static List<BooleanSupplier> patiently(Runnable paint) {
        boolean was = patient;
        patient = true;
        try {
            return of(paint);
        } finally {
            patient = was;
        }
    }

    /** Картинки ще немає; {@code done}: вже прийшла або не прийде. Поза збиранням нічого не робить. */
    static void pending(BooleanSupplier done) {
        if (to != null) to.add(done);
    }

    /** Що ще вантажиться з того, що малює {@code paint}. */
    static List<BooleanSupplier> of(Runnable paint) {
        List<BooleanSupplier> was = to, now = new ArrayList<BooleanSupplier>();
        to = now;
        try {
            paint.run();
        } finally {
            to = was;
        }
        return now;
    }
}
