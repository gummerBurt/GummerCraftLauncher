/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.ServerAccount.Login;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 27.12.2026 (гаммер: «Кнопку змінити аккаунт та запам'ятати пароль на пк, щоб через релогін гравець не мусів вводити
 * пароль ще раз і ще раз»): акаунти ГК, у які входили на цьому ПК. Пароля тут немає, лише вхід кожного (токен,
 * зашифрований Windows, {@link ServerAccount#protect}): вкрадений файл не відкриває пароль від серверів. Останній
 * використаний перший. Вхід погас (новий пароль, «Вийти на всіх пристроях», 30 днів): нік залишається, просимо пароль.
 */
public final class KnownAccounts {

    private static final String KEY = "serverAccountKnown";
    private static final int MAX = 12;
    private static final ObjectMapper MAPPER = Json.newMapper();

    public static final class Entry {
        public final String nick, uuid;
        final String token;
        final long expires;

        Entry(String nick, String uuid, String token, long expires) {
            this.nick = nick;
            this.uuid = uuid;
            this.token = token;
            this.expires = expires;
        }

        /** Пароль не потрібен. */
        public boolean ready() {
            return !token.isEmpty() && expires * 1000L > System.currentTimeMillis();
        }

        /** Вхід або null: погас чи його зашифровано на іншому ПК. */
        Login login() {
            String t = ready() ? ServerAccount.unprotect(token) : "";
            return t.isEmpty() ? null : new Login(t, nick, uuid, expires);
        }
    }

    private KnownAccounts() {
    }

    /** Усі, разом з тим, у який увійшли зараз. */
    public static synchronized List<Entry> list() {
        Login now = ServerAccount.temporary() ? null : ServerAccount.saved();
        if (now != null && find(now.nick) == null) put(now); // увійшов ще до появи списку
        return read();
    }

    static synchronized Entry find(String nick) {
        for (Entry e : read()) if (e.nick.equalsIgnoreCase(nick)) return e;
        return null;
    }

    /** Увійшли: цей акаунт перший у списку. */
    static synchronized void put(Login l) {
        List<Entry> all = read();
        all.removeIf(e -> e.nick.equalsIgnoreCase(l.nick));
        all.add(0, new Entry(l.nick, l.uuid, ServerAccount.protect(l.token), l.expires));
        while (all.size() > MAX) all.remove(all.size() - 1);
        write(all);
    }

    /** Новий строк того самого входу, місце в списку те саме. */
    static synchronized void renewed(Login l, String was) {
        List<Entry> all = read();
        for (int i = 0; i < all.size(); i++) {
            Entry e = all.get(i);
            if (e.nick.equalsIgnoreCase(l.nick) && was.equals(ServerAccount.unprotect(e.token))) {
                all.set(i, new Entry(l.nick, l.uuid, ServerAccount.protect(l.token), l.expires));
                write(all);
                return;
            }
        }
    }

    /** Сервер відкинув цей вхід: далі лише з паролем. */
    static synchronized void stale(String token) {
        List<Entry> all = read();
        for (int i = 0; i < all.size(); i++) {
            Entry e = all.get(i);
            if (!e.token.isEmpty() && token.equals(ServerAccount.unprotect(e.token))) {
                all.set(i, new Entry(e.nick, e.uuid, "", 0));
                write(all);
                return;
            }
        }
    }

    /** «Прибрати з цього ПК». */
    public static synchronized void remove(String nick) {
        List<Entry> all = read();
        if (all.removeIf(e -> e.nick.equalsIgnoreCase(nick))) write(all);
        AccountCache.forget(nick);
        PlayStats.forget(nick);
        FirstAccount.since(nick, "");
    }

    /** Збережений список як є: дешева ознака, що він змінився. */
    static String raw() {
        return LauncherPrefs.getString(KEY, "");
    }

    private static List<Entry> read() {
        List<Entry> out = new ArrayList<Entry>();
        try {
            for (JsonNode n : MAPPER.readTree(LauncherPrefs.getString(KEY, "[]"))) {
                String nick = n.path("nick").asText("");
                if (!nick.isEmpty()) out.add(new Entry(nick, n.path("uuid").asText(""), n.path("token").asText(""), n.path("expires").asLong(0)));
            }
        } catch (IOException | RuntimeException e) {
            java.util.logging.Logger.getLogger(KnownAccounts.class.getName()).info("Saved accounts are unreadable: " + e);
        }
        return out;
    }

    private static void write(List<Entry> all) {
        ArrayNode a = MAPPER.createArrayNode();
        for (Entry e : all) {
            ObjectNode n = a.addObject();
            n.put("nick", e.nick);
            n.put("uuid", e.uuid);
            n.put("token", e.token);
            n.put("expires", e.expires);
        }
        LauncherPrefs.set(KEY, a.toString());
    }
}
