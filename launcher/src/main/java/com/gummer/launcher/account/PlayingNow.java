/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.InstanceTableModel;

/**
 * 29.11.2026: «Що зараз роблять друзі». Гра почалась: друзі бачать «Грає на Main (1.21)», «Грає на StalDayZ» чи
 * «Грає в «Назва» (Fabric 1.21.1)»; гра закрилась: знову «Лаунчер відкритий». Сигнал іде разом зі станом друзів
 * ({@link Friends}), галочка «Показувати друзям, у що я граю» його вимикає.
 */
public final class PlayingNow {

    private PlayingNow() {
    }

    /** Збірка, у яку зараз іде гра (для «Пустити»: агент цієї гри відкриває світ), або null. */
    private static volatile Instance current;

    public static Instance current() {
        return current;
    }

    public static void started(Instance instance) {
        current = instance;
        try {
            Friends.setPlaying(of(instance));
        } catch (RuntimeException e) {
            Friends.setPlaying(null); // незвична збірка: друзі побачать лише «Лаунчер відкритий»
        }
    }

    public static void ended() {
        current = null;
        Friends.setPlaying(null);
    }

    /** Опис гри для друзів або null (збірки GummerCraft, крім Main і StalDayZ, не показуються). */
    static Friends.Playing of(Instance instance) {
        if (instance == null) return null;
        String section = InstanceTableModel.installedSectionOf(instance);
        if ("gummercraft".equals(section)) {
            String n = instance.getName() == null ? "" : instance.getName().toLowerCase(java.util.Locale.ROOT);
            if (n.equals("staldayz") || n.startsWith("staldayz-") || n.startsWith("sdayz")) {
                return new Friends.Playing("staldayz", "StalDayZ", "", "", "");
            }
            if ("main".equals(instance.getGroup())) {
                return new Friends.Playing("main", instance.getTitle(), version(instance), "", "");
            }
            return null;
        }
        String mc;
        try {
            mc = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        } catch (RuntimeException e) {
            mc = null;
        }
        String title = instance.getTitle() != null ? instance.getTitle() : instance.getName();
        return new Friends.Playing("own", title, "", mc, section);
    }

    /** «main-1.21.1» -> «1.21.1». */
    public static String version(Instance instance) {
        int[] v = Instance.versionOf(instance);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) sb.append(i > 0 ? "." : "").append(v[i]);
        return sb.toString();
    }
}
