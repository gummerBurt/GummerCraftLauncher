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
        started(instance, true);
    }

    /** 31.12.2026: лаунчер перезапустили посеред гри: друзі далі бачать, у що я граю, без нового запису в «Активності». */
    public static void resumed(Instance instance) {
        started(instance, false);
    }

    /** Таку гру закрито; її час рахує {@link #recovered}. */
    public static void over() {
        current = null;
        Friends.setPlaying(null);
    }

    private static void started(Instance instance, boolean news) {
        current = instance;
        try {
            Friends.Playing p = of(instance);
            if (p != null && p.own()) {
                try {
                    p.pack = BuildId.packId(BuildId.ensure(instance.getDir()), BuildId.fingerprint(instance));
                } catch (java.io.IOException e) {
                    // без номера друг, який проситься в гру, звірить збірку за її файлом
                }
            }
            Friends.setPlaying(p);
            if (news) Feed.add("play", p, "", com.gummer.launcher.util.PlayTime.of(instance), com.gummer.launcher.manage.PackSource.of(instance), com.gummer.launcher.util.PlayTime.id(instance));
        } catch (RuntimeException e) {
            Friends.setPlaying(null); // незвична збірка: друзі побачать лише «Лаунчер відкритий»
        }
    }

    /** 22.12.2026: зіграний час у «Недавніх збірках» свіжий одразу після гри. */
    private static void played(Instance instance) {
        final long mine = instance == null ? 0 : com.gummer.launcher.util.PlayTime.of(instance);
        if (mine < 60 || ServerAccount.saved() == null || !Friends.showPlaying()) return;
        final Friends.Playing p;
        try {
            p = of(instance);
        } catch (RuntimeException e) {
            return;
        }
        if (p == null) return;
        final String sec = String.valueOf(mine), id = com.gummer.launcher.util.PlayTime.id(instance);
        Thread t = new Thread(() -> {
            try {
                Friends.ask("prof_play", "pkind", p.kind, "title", p.title, "sec", sec, "pid", id);
            } catch (java.io.IOException | RuntimeException e) {
                // час оновиться з наступним запуском
            }
        }, "community-played");
        t.setDaemon(true);
        t.start();
    }

    /** 27.12.2026: час сеансу, який минулий запуск лаунчера не дорахував ({@link com.gummer.launcher.util.PlaySession}). */
    public static void recovered(Instance instance) {
        PlayStats.played();
        Awards.played();
        played(instance);
    }

    public static void ended() {
        PlayStats.played();
        played(current);
        Awards.played();
        current = null;
        Friends.setPlaying(null);
    }

    /** Опис гри для друзів або null (збірки GummerCraft, крім Main і StalDayZ, не показуються). */
    public static Friends.Playing of(Instance instance) {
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
        return new Friends.Playing("own", title(instance), "", mc, section);
    }

    /** Назва збірки для друзів. */
    public static String title(Instance instance) {
        String title = instance.getTitle() != null ? instance.getTitle() : instance.getName();
        if (instance.isMrpack() && title.equals(instance.getName())) title = com.gummer.launcher.modrinth.MrpackPacks.titleOf(instance); // а не назва теки
        return title;
    }

    /** «main-1.21.1» -> «1.21.1». */
    public static String version(Instance instance) {
        int[] v = Instance.versionOf(instance);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) sb.append(i > 0 ? "." : "").append(v[i]);
        return sb.toString();
    }
}
