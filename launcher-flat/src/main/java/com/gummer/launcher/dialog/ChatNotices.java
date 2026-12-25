/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Friends;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026 (гаммер: «Сповіщення Windows про особисті і згадки, коли лаунчер згорнутий ... дуже плюсую (або коли гравець
 * в грі)»).
 *
 * <p>Згадка @мене чи відповідь мені в загальному чаті ({@link Community#addMentionListener}) і нове особисте від друга
 * ({@link FriendNotices}) показуються так: лаунчер на екрані і гри немає: як і раніше картка {@link Toasts}; лаунчер
 * згорнутий чи схований або йде гра: системне сповіщення Windows (через значок у треї, який з'являється лише з першим
 * таким сповіщенням), клік по ньому відкриває лаунчер на потрібному місці. Вимикається галочками у вкладці «Сповіщення»
 * ({@link NotifyPrefs#MENTION}, {@link NotifyPrefs#WINDOWS}); без треїв (деякі Linux) лишається картка.</p>
 */
@Log
public final class ChatNotices {

    private static boolean started;
    private static TrayIcon tray;
    private static volatile Runnable trayClick;

    private ChatNotices() {
    }

    public static synchronized void start() {
        if (started) return;
        started = true;
        Community.addMentionListener(m -> SwingUtilities.invokeLater(() -> mention(m)));
    }

    private static void mention(Community.Message m) {
        if (!NotifyPrefs.on(NotifyPrefs.MENTION)) return;
        final String own = BuildShare.plain(m.text);
        com.gummer.launcher.manage.DescTranslate.wrote(m.lang, own);
        com.gummer.launcher.look.Say.once(java.util.Collections.singletonList(own), () -> mention(m, com.gummer.launcher.look.Say.now(own, com.gummer.launcher.manage.DescTranslate.TALK)));
    }

    private static void mention(Community.Message m, String text) {
        if (text.length() > 140) text = text.substring(0, 140) + "…";
        String title = m.replyId > 0 && !Community.mentions(m.text, nickOrEmpty()) ? tr("notify.replyTitle", m.nick) : tr("notify.mentionTitle", m.nick);
        show(FunIcon.Kind.CHAT, title, text, "chat");
    }

    private static String nickOrEmpty() {
        com.gummer.launcher.account.ServerAccount.Login l = com.gummer.launcher.account.ServerAccount.saved();
        return l == null ? "" : l.nick;
    }

    /** Картка в лаунчері або, коли його не видно чи йде гра, сповіщення Windows. Потік Swing. */
    static void show(FunIcon.Kind icon, String title, String text, final String act) {
        if (NotifyPrefs.on(NotifyPrefs.WINDOWS) && away() && windows(title, text, () -> NoteAct.open(act))) {
            Toasts.remember(icon, title, text, () -> NoteAct.open(act), act); // 21.12.2026: Windows ховає сповіщення за кілька секунд, у «дзвіночку» воно залишається
            return;
        }
        Toasts.news(icon, title, text, act);
    }

    /** Лаунчер згорнутий чи схований (немає жодного видимого незгорнутого вікна) або йде гра. */
    static boolean away() {
        if (Friends.myPlaying() != null) return true;
        for (Frame f : Frame.getFrames()) {
            if (f.isVisible() && (f.getExtendedState() & Frame.ICONIFIED) == 0 && f.getWidth() > 200) return false;
        }
        return true;
    }

    private static synchronized boolean windows(String title, String text, Runnable onClick) {
        try {
            if (!SystemTray.isSupported()) return false;
            if (tray == null) {
                tray = new TrayIcon(appIcon(), "GummerCraft Launcher");
                tray.setImageAutoSize(true);
                // клік по сповіщенню (і подвійний по значку): показати лаунчер і те, про що сповіщення
                tray.addActionListener(e -> SwingUtilities.invokeLater(() -> {
                    bringToFront();
                    Runnable r = trayClick;
                    if (r != null) r.run();
                }));
                SystemTray.getSystemTray().add(tray);
            }
            trayClick = onClick;
            tray.displayMessage(title, text, TrayIcon.MessageType.NONE);
            if (com.gummer.launcher.prefs.LauncherPrefs.getBoolean(Toasts.SOUND, true)) Toasts.chime();
            return true;
        } catch (AWTException | RuntimeException e) {
            log.log(Level.INFO, "Windows notification failed, showing a card instead", e);
            return false;
        }
    }

    private static void bringToFront() {
        for (Frame f : Frame.getFrames()) {
            if (!f.isVisible() || f.getWidth() <= 200) continue;
            if ((f.getExtendedState() & Frame.ICONIFIED) != 0) f.setExtendedState(f.getExtendedState() & ~Frame.ICONIFIED);
            f.toFront();
            f.requestFocus();
            return;
        }
    }

    private static Image appIcon() {
        for (Frame f : Frame.getFrames()) if (f.getIconImage() != null) return f.getIconImage();
        for (Window w : Window.getWindows()) if (!w.getIconImages().isEmpty()) return w.getIconImages().get(0);
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0x5FD35A));
        g.fillOval(1, 1, 14, 14);
        g.dispose();
        return img;
    }
}
