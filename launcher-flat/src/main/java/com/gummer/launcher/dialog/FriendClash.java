/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.JoinClash;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Instance;

import javax.swing.*;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 28.12.2026 (гравець сам здогадався видалити мод, через який друг не заходив, а лаунчер мовчав): мод хоста не впустив
 * друга ({@link JoinClash}), і лаунчер одразу каже, який саме, та пропонує його вимкнути. Гра тримає файли модів, тому
 * вимикається він, коли її закрито. Файл лишається, увімкнути його можна у «Модах».
 */
final class FriendClash {
    /** Про що вже сказано: одне сповіщення на мод, скільки б разів друг не пробував і скільки б спостерігачів це не бачили. */
    private static final Set<String> told = ConcurrentHashMap.newKeySet(), waiting = ConcurrentHashMap.newKeySet();

    /** Мод, який можна вимкнути, або null (невідомий, потрібен іншим, без нього світ втратить блоки). */
    final InstanceMods.Mod mod;
    final String name, nick;
    private final Instance instance;

    private FriendClash(Instance instance, InstanceMods.Mod mod, String name, String nick) {
        this.instance = instance;
        this.mod = mod;
        this.name = name;
        this.nick = nick;
    }

    /** Подія {@code HostWatch.MOD_CLASH}: «id мода|нік». Читає диск. */
    static FriendClash of(Instance instance, String value) {
        int cut = value.indexOf('|');
        String id = value.substring(0, cut), nick = value.substring(cut + 1);
        InstanceMods.Mod m = JoinClash.mod(instance, id);
        return new FriendClash(instance, m != null && JoinClash.canDisable(instance, m) ? m : null, m == null ? id : JoinClash.nameOf(m), nick);
    }

    /** Сказати про мод сповіщенням з кнопкою. Потік Swing. */
    void tell() {
        if (!told.add(instance.getName() + "|" + name)) return;
        if (mod == null) {
            Toasts.show(FunIcon.Kind.CONFUSED, tr("friend.clash.title", nick), tr("friend.clash.keep", name), null);
            return;
        }
        Toasts.show(FunIcon.Kind.CONFUSED, tr("friend.clash.title", nick), tr("friend.clash.text", name), 45000, null,
                new String[]{tr("friend.clash.off", name), tr("notify.joinNo")}, k -> {
                    if (k == 0) off();
                });
    }

    /** Вимкнути мод зараз або щойно гру закрито. */
    void off() {
        if (mod == null || !waiting.add(instance.getName() + "|" + name)) return;
        if (Uninstall.RUNNING_GAMES.get() > 0) {
            Toasts.show(FunIcon.Kind.WRENCH, tr("friend.clash.waitTitle", name), tr("friend.clash.waitText"), null);
        }
        Thread t = new Thread(() -> {
            IOException last = null;
            try {
                while (Uninstall.RUNNING_GAMES.get() > 0) Thread.sleep(700);
                // Windows відпускає файли закритої гри не одразу
                for (int i = 0; i < 8; i++) {
                    try {
                        JoinClash.disable(instance, mod);
                        last = null;
                        break;
                    } catch (IOException e) {
                        last = e;
                        Thread.sleep(1000);
                    }
                }
            } catch (InterruptedException e) {
                return;
            } finally {
                waiting.remove(instance.getName() + "|" + name);
                told.remove(instance.getName() + "|" + name);
            }
            final IOException failed = last;
            SwingUtilities.invokeLater(() -> {
                if (failed == null) Toasts.show(FunIcon.Kind.CHECK, tr("friend.clash.doneTitle", name), tr("friend.clash.doneText"), null);
                else Toasts.show(FunIcon.Kind.CONFUSED, tr("friend.clash.title", nick), tr("helper.fail.disable", name, failed.getLocalizedMessage()), null);
            });
        }, "GummerCraft friend clash");
        t.setDaemon(true);
        t.start();
    }
}
