/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.support.SupportMessage;
import com.gummer.launcher.support.SupportService;
import com.skcraft.launcher.Launcher;
import lombok.extern.java.Log;

import javax.swing.*;
import java.util.List;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026 (власник: сповіщення «так само і відповідь від підтримки»): {@link SupportUnread} питає підтримку, лише
 * поки вікно лаунчера видно, а під час гри вікна немає, тож відповідь гравець бачив лише після гри. Тут: поки йде гра,
 * раз на {@link #EVERY_MS} мс перевірка, нова відповідь стає сповіщенням поверх гри ({@link Toasts}). Повне вікно з
 * текстом і «Відкрити чат» і далі показує {@link SupportUnread}, коли лаунчер повернеться.
 */
@Log
public final class GameSupportWatch {

    static final int EVERY_MS = 150_000, HOT_MS = 15_000;
    private static Timer timer;
    private static SupportService service;
    private static long notifiedId;
    private static volatile boolean busy;

    private GameSupportWatch() {
    }

    public static synchronized void start(Launcher launcher) {
        if (service != null) return;
        service = SupportService.create(launcher);
        timer = new Timer(EVERY_MS, e -> check());
        timer.setInitialDelay(HOT_MS);
        timer.start();
    }

    private static void check() {
        if (busy || com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() <= 0 || !service.hasConversation()) return;
        busy = true;
        Thread th = new Thread(() -> {
            try {
                List<SupportMessage> all = service.messages();
                // 30.11.2026: гаряча розмова (гравець чекає відповіді) перевіряється частіше, ніж раз на 2,5 хв
                final boolean hot = SupportUnread.hot(all, System.currentTimeMillis());
                SwingUtilities.invokeLater(() -> timer.setDelay(hot ? HOT_MS : EVERY_MS));
                List<SupportMessage> unread = SupportUnread.unread(all, service.getState().lastSeenMessageId);
                if (unread.isEmpty()) return;
                SupportMessage newest = unread.get(unread.size() - 1);
                if (newest.id <= notifiedId) return;
                notifiedId = newest.id;
                log.info("Support: new reply " + newest.id + " during the game: corner card");
                String body = newest.content == null ? "" : newest.content.trim().replaceAll("\\s+", " ");
                if (body.length() > 140) body = body.substring(0, 140) + "...";
                final String text = (body.isEmpty() ? "" : "«" + body + "» ") + tr("notify.supportLater");
                SwingUtilities.invokeLater(() -> Toasts.show(FunIcon.Kind.CHAT, tr("notify.supportTitle"), text, null));
            } catch (Exception e) {
                log.log(Level.FINE, "Support check during the game failed", e);
            } finally {
                busy = false;
            }
        }, "GummerCraft support during game");
        th.setDaemon(true);
        th.start();
    }
}
