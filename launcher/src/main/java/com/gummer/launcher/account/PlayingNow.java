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
            Friends.Playing p = of(instance);
            Friends.setPlaying(p);
            Feed.add("play", p, "", instance.getPlaySeconds(), source(instance));
        } catch (RuntimeException e) {
            Friends.setPlaying(null); // незвична збірка: друзі побачать лише «Лаунчер відкритий»
        }
    }

    /** Проєкт Modrinth, з якого збірка: за ним інші бачать її справжню іконку. */
    private static String source(Instance instance) {
        com.fasterxml.jackson.databind.JsonNode info = instance.isMrpack() ? com.gummer.launcher.modrinth.MrpackPacks.info(instance) : null;
        String id = info == null || "curseforge".equals(info.path("source").asText("")) ? "" : info.path("projectId").asText("");
        return id.matches("[A-Za-z0-9]{6,12}") ? "mr:" + id : "";
    }

    /** 22.12.2026: зіграний час у «Недавніх збірках» свіжий одразу після гри. */
    private static void played(Instance instance) {
        if (instance == null || instance.getPlaySeconds() < 60 || ServerAccount.saved() == null || !Friends.showPlaying()) return;
        final Friends.Playing p;
        try {
            p = of(instance);
        } catch (RuntimeException e) {
            return;
        }
        if (p == null) return;
        final String sec = String.valueOf(instance.getPlaySeconds());
        Thread t = new Thread(() -> {
            try {
                Friends.ask("prof_play", "pkind", p.kind, "title", p.title, "sec", sec);
            } catch (java.io.IOException | RuntimeException e) {
                // час оновиться з наступним запуском
            }
        }, "community-played");
        t.setDaemon(true);
        t.start();
    }

    public static void ended() {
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
        String title = instance.getTitle() != null ? instance.getTitle() : instance.getName();
        if (instance.isMrpack() && title.equals(instance.getName())) title = com.gummer.launcher.modrinth.MrpackPacks.titleOf(instance); // а не назва теки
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
