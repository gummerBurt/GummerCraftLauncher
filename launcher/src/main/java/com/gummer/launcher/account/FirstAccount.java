/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.gummer.launcher.prefs.LauncherPrefs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 29.12.2026 (гаммер: «ок, давай так»): до 1.48.9 лаунчер не записував, хто грав, тож старі години і перемоги отримує
 * найстаріший з Акаунтів ГК цього ПК ({@link KnownAccounts}), а не той, який відкрито під час оновлення: новий акаунт
 * починає з нуля. Дату реєстрації каже сервер ({@link #learn}); поки її немає, господаря не вгадуємо.
 */
public final class FirstAccount {

    /** Дата реєстрації (с) або {@link #GONE}. */
    private static final String SINCE = "account.since.";
    private static final String GONE = "gone";
    private static final int TIMEOUT_MS = 10_000;

    /** {для чого пораховано, відповідь}: питають і плитки збірок, коли малюються. */
    private static volatile String[] cache;

    private FirstAccount() {
    }

    /** Нік у нижньому регістрі або null: дат ще немає. {@code me}: хто зараз у лаунчері, коли список порожній. */
    public static String of(String me) {
        String now = low(me), key = KnownAccounts.raw() + "|" + now;
        String[] c = cache;
        if (c != null && c[0].equals(key)) return c[1];
        String first = pick(nicks(), now);
        cache = new String[]{KnownAccounts.raw() + "|" + now, first}; // список міг щойно доповнитись цим акаунтом
        return first;
    }

    /** Господаря вибрано за датою з кількох акаунтів: «Недавнім збіркам» старих лаунчерів тут не віримо. */
    static boolean chosen(String me) {
        return nicks().size() > 1 && of(me) != null;
    }

    private static String pick(List<String> all, String me) {
        if (all.isEmpty()) return me;
        if (all.size() == 1) return all.get(0);
        String best = null;
        long since = Long.MAX_VALUE;
        for (String n : all) {
            String s = LauncherPrefs.getString(SINCE + n, "");
            if (GONE.equals(s)) continue;
            if (!s.matches("[0-9]{1,12}")) return null;
            if (best == null || Long.parseLong(s) < since) {
                best = n;
                since = Long.parseLong(s);
            }
        }
        return best == null ? me : best;
    }

    /** Запитати дати, яких ще немає. false: нічого нового. */
    static boolean learn() throws IOException {
        List<String> all = nicks();
        boolean any = false;
        if (all.size() < 2) return false;
        for (String n : all) {
            if (!LauncherPrefs.getString(SINCE + n, "").isEmpty()) continue;
            String s;
            try {
                s = String.valueOf(Math.max(0, Community.api().socialPublic("card", TIMEOUT_MS, "nick", n).path("registered").asLong(0)));
            } catch (ServerAccount.AccountException e) {
                if (!"friend_unknown".equals(e.code)) throw e;
                s = GONE; // такого акаунта вже немає
            }
            since(n, s);
            any = true;
        }
        return any;
    }

    static void since(String nick, String s) {
        LauncherPrefs.set(SINCE + low(nick), s);
        cache = null;
    }

    private static List<String> nicks() {
        List<String> out = new ArrayList<String>();
        for (KnownAccounts.Entry e : KnownAccounts.list()) out.add(low(e.nick));
        return out;
    }

    private static String low(String nick) {
        return nick == null ? "" : nick.toLowerCase(Locale.ROOT);
    }
}
