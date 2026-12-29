/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.util;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import java.util.Collection;
import java.util.logging.Level;

/**
 * 29.11.2026: скільки награно на збірці (власник: «в збірках варто писати, скільки гравець на якій збірці зіграв»;
 * «старі награні години не вгадуй, лише нові, після апдейту»). Лаунчер рахує час від запуску гри до закриття процесу
 * і додає до {@link Instance#getPlaySeconds()} у instance.json. Показ: «Встановлені», «Робочий стіл».
 */
@Log
public final class PlayTime {

    /** Коротші запуски (гра впала на старті) не рахуються. */
    static final long MIN_MS = 10_000L;

    private PlayTime() {
    }

    /** Господар часу інший акаунт, а який саме, знає лише сервер: своє рахуємо в {@code playBy}. Нік таким не буває. */
    public static final String SOMEONE = "?";

    /**
     * Додати час одного запуску гри і записати instance.json.
     *
     * @param nick чий це сеанс: акаунт, який був у лаунчері на старті гри; порожній: грали без входу
     */
    public static void add(Instance instance, long elapsedMs, String nick) {
        if (instance == null || elapsedMs < MIN_MS) return;
        try {
            synchronized (instance) {
                String me = low(nick);
                boolean mine = !me.isEmpty() && instance.getPlayOwner() == null
                        && (fresh(instance) || me.equals(com.gummer.launcher.account.FirstAccount.of(me)));
                instance.setPlaySeconds(Math.max(0, instance.getPlaySeconds()) + elapsedMs / 1000L);
                if (mine) own(instance, me);
                else if (!me.isEmpty() && !me.equals(instance.getPlayOwner())) give(instance, me, elapsedMs / 1000L);
            }
            Persistence.commitAndForget(instance);
            log.info("Play time of " + instance.getName() + ": +" + elapsedMs / 1000L + " s, " + instance.getPlaySeconds() + " s in total");
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Could not save the play time", e);
        }
    }

    // ------------------------------------------------------------------ чий це час (29.12.2026)

    /** Скільки на цій збірці награв акаунт, який зараз у лаунчері, разом з іншими її встановленнями. */
    public static long shown(Instance i) {
        return i == null ? 0 : of(i) + com.gummer.launcher.account.PlayStats.elsewhere(i);
    }

    /** Те саме, але лише в цьому встановленні. */
    public static long of(Instance i) {
        return of(i, com.gummer.launcher.account.ServerAccount.savedNick());
    }

    /** Без входу видно весь час цього ПК. Награне без входу належить господарю збірки. */
    public static long of(Instance i, String nick) {
        long all = Math.max(0, i.getPlaySeconds());
        String me = low(nick), owner = i.getPlayOwner();
        if (me.isEmpty() || all == 0) return all;
        if (owner == null) owner = com.gummer.launcher.account.FirstAccount.of(me);
        java.util.Map<String, Long> by = i.getPlayBy();
        if (!me.equals(owner)) {
            Long s = by == null ? null : by.get(me);
            return s == null ? 0 : Math.min(all, Math.max(0, s));
        }
        long others = 0;
        if (by != null) for (java.util.Map.Entry<String, Long> e : by.entrySet()) if (!me.equals(e.getKey())) others += Math.max(0, e.getValue());
        return Math.max(0, all - others);
    }

    /** На збірці ще ніхто нічого не награв. */
    private static boolean fresh(Instance i) {
        return i.getPlaySeconds() <= 0 && i.getKillOld() == null;
    }

    /**
     * Збірка ще нічия. Нова: тепер цього акаунта. Награна: разом з усім награним найстарішого акаунта цього ПК, а поки
     * його не визначено, нічия.
     */
    public static void claim(Instance i, String nick) {
        if (nick == null || nick.isEmpty() || i.getPlayOwner() != null || fresh(i) && !i.isInstalled()) return;
        String to = fresh(i) ? low(nick) : com.gummer.launcher.account.FirstAccount.of(nick);
        if (to == null || to.isEmpty()) return;
        java.io.File dir = i.peekDir();
        if (dir == null || !dir.isDirectory()) return; // теку вже прибрали: запис створив би її знову
        own(i, to);
        Persistence.commitAndForget(i);
    }

    /** Сервер упізнав господаря: його час це все, крім {@code playBy} інших. */
    public static void own(Instance i, String nick) {
        synchronized (i) {
            i.setPlayOwner(low(nick));
            if (i.getPlayBy() == null) return;
            java.util.Map<String, Long> by = new java.util.TreeMap<String, Long>(i.getPlayBy());
            by.remove(low(nick));
            i.setPlayBy(by.isEmpty() ? null : by);
        }
    }

    /** Додати {@code sec} цьому акаунту (на сервері більше, ніж у збірці). */
    public static void raise(Instance i, String nick, long sec) {
        synchronized (i) {
            i.setPlaySeconds(Math.max(0, i.getPlaySeconds()) + sec);
            if (!low(nick).equals(i.getPlayOwner())) give(i, low(nick), sec);
        }
    }

    private static void give(Instance i, String me, long sec) {
        java.util.Map<String, Long> by = new java.util.TreeMap<String, Long>();
        if (i.getPlayBy() != null) by.putAll(i.getPlayBy());
        by.merge(me, sec, Long::sum);
        i.setPlayBy(by); // нова мапа: стару саме може малювати вікно
    }

    /** Та сама збірка в іншій теці (нова версія гри, повернення на попередню): чий це був час, їде з нею. */
    public static void moved(Instance from, Instance to) {
        to.setKillOld(from == null ? null : from.getKillOld());
        to.setPlayOwner(from == null ? null : from.getPlayOwner());
        to.setPlayBy(from == null || from.getPlayBy() == null ? null : new java.util.TreeMap<String, Long>(from.getPlayBy()));
    }

    private static String low(String nick) {
        return nick == null ? "" : nick.toLowerCase(java.util.Locale.ROOT);
    }

    /** Номер лічильника збірки ({@link Instance#getPlayId()}), за першим разом новий. */
    public static synchronized String id(Instance instance) {
        String id = instance.getPlayId();
        if (id == null || !id.matches("[0-9a-f]{16}")) {
            id = String.format("%016x", new java.security.SecureRandom().nextLong());
            instance.setPlayId(id);
            Persistence.commitAndForget(instance);
        }
        return id;
    }

    /** Сума для групи (Main, StalDayZ, Vanilla одним рядком). */
    public static long sum(Collection<Instance> instances) {
        long s = 0;
        if (instances != null) for (Instance i : instances) if (i != null) s += shown(i);
        return s;
    }

    /** «Награно 12 год», «Награно 2 год 15 хв», «Награно 40 хв»; менше хвилини: порожній рядок (нічого не показувати). */
    public static String label(long seconds) {
        String t = duration(seconds);
        return t.isEmpty() ? "" : SharedLocale.tr("playtime.label", t);
    }

    /** «12 год», «2 год 15 хв», «40 хв» або порожній рядок. */
    public static String duration(long seconds) {
        long min = seconds / 60;
        if (min < 1) return "";
        if (min < 60) return SharedLocale.tr("playtime.m", min);
        long h = min / 60, m = min % 60;
        // до 10 годин з хвилинами, далі лише години: на плитці мало місця
        return h < 10 && m > 0 ? SharedLocale.tr("playtime.hm", h, m) : SharedLocale.tr("playtime.h", h);
    }
}
