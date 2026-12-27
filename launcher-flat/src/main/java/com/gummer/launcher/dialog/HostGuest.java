/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.manage.HostInvite;
import com.gummer.launcher.modrinth.HostPack;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.OpenLink;
import com.gummer.launcher.vanilla.VanillaDefaults;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.UserType;
import com.skcraft.launcher.dialog.ProgressDialog;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 26.12.2026: друг отримав запрошення на сервер ГК хоста ({@link HostInvite}). Лаунчер дізнається про нього з кнопки на
 * сайті, з буфера обміну, коли гравець повертається у вікно, або з посилання, вставленого в пошук чи меню. Далі одне
 * вікно: «Встановити і зайти». Без згоди нічого не встановлюється.
 */
@Log
final class HostGuest {

    /** Останнє запрошення з буфера, яке вже показали: вдруге про нього не питаємо. */
    private static final String SEEN = "hostInvite.seen";
    private static volatile boolean reading, open;
    private static Launcher main;

    private HostGuest() {
    }

    /** Один раз для головного вікна будь-якого з трьох виглядів. */
    static void install(final JFrame frame, final Launcher launcher) {
        main = launcher;
        com.gummer.launcher.ui.UiHooks.serverNews = (w, in, news) -> HostChanges.ask(w == null ? frame : w, launcher, in, news);
        HostInvite.refused = text -> SwingUtilities.invokeLater(() -> Toasts.done(FunIcon.Kind.LOCK, tr("hostGuest.refused"), text));
        OpenLink.listen(launcher.getBaseDir(), link -> SwingUtilities.invokeLater(() -> {
            if ((frame.getExtendedState() & Frame.ICONIFIED) != 0) frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
            frame.setVisible(true);
            frame.toFront();
            frame.requestFocus();
            look(frame, launcher, link);
        }));
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowActivated(WindowEvent e) {
                String link = OpenLink.take();
                if (link != null) look(frame, launcher, link);
                else clipboard(frame, launcher);
            }
        });
    }

    /** Буфер читається у фоні: інша програма може його тримати, і вікно б завмерло. Текст нікуди не йде. */
    private static void clipboard(final JFrame frame, final Launcher launcher) {
        if (reading || open) return;
        reading = true;
        CommunityDock.background(() -> {
            try {
                String s = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
                String play = com.gummer.launcher.account.PlayLink.id(s);
                return play != null ? play : HostInvite.code(s);
            } catch (java.awt.datatransfer.UnsupportedFlavorException | java.io.IOException | IllegalStateException e) {
                return null; // картинка, файл або буфер зайнятий
            }
        }, code -> {
            reading = false;
            if (code != null && code.length() == 24) PlayGuest.copied(frame, launcher, code); // 27.12.2026: посилання «Гра з другом»
            else if (code != null && !code.equals(LauncherPrefs.getString(SEEN, ""))) ask(frame, launcher, code, true);
        }, e -> reading = false);
    }

    /** Своє запрошення щойно скопійовано тут: кликати власника до себе не треба. */
    static void own(String link) {
        String c = HostInvite.code(link);
        if (c != null) LauncherPrefs.set(SEEN, c);
    }

    /** Посилання, вставлене в пошук. */
    static void look(Window owner, String link) {
        if (main != null) look(owner, main, link);
    }

    private static void look(Window owner, Launcher launcher, String link) {
        if (PlayGuest.look(owner, launcher, link)) return;
        String code = HostInvite.code(link);
        if (code == null) JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("playLink.bad"), 400), tr("playLink.title"), JOptionPane.INFORMATION_MESSAGE);
        else ask(owner, launcher, code, false);
    }

    /** «Зайти за посиланням друга» у меню: і до друга у світ, і на сервер ГК хоста. */
    static void paste(Window owner, Launcher launcher) {
        Object s = JOptionPane.showInputDialog(owner, tr("hostGuest.paste"), tr("playLink.title"), JOptionPane.PLAIN_MESSAGE, null, null, "");
        if (s != null && !s.toString().trim().isEmpty()) look(owner, launcher, s.toString());
    }

    /** {@code quiet}: гравець сам нічого не просив, тож про помилку і про власний сервер мовчимо. */
    private static void ask(final Window owner, final Launcher launcher, final String code, final boolean quiet) {
        if (open) return;
        open = true;
        final HostPack.News[] news = new HostPack.News[1];
        CommunityDock.background(() -> {
            HostInvite.Info i = HostInvite.info(code);
            Instance have = mine(launcher, i);
            if (have != null) try {
                HostPack.code(have, i.code);
                news[0] = HostPack.news(have, i);
            } catch (java.io.IOException | RuntimeException e) {
                log.log(Level.INFO, "What is new on the server is unknown: " + e);
            }
            return i;
        }, i -> {
            try {
                if (quiet) LauncherPrefs.set(SEEN, code);
                if (quiet && (i.mine || ProgressDialog.isBusy() || GameOverlay.game() != null)) return;
                show(owner, launcher, i, news[0]);
            } finally {
                open = false;
            }
        }, e -> {
            open = false;
            log.log(Level.INFO, "Server invite is not available: " + e);
            if (!quiet) JOptionPane.showMessageDialog(owner, KidUi.dialogText(HostWindow.failText(e), 400), tr("hostGuest.title"), JOptionPane.WARNING_MESSAGE);
        });
    }

    private static void show(Window owner, Launcher launcher, HostInvite.Info i, HostPack.News news) {
        final Instance mine = mine(launcher, i);
        if (mine != null && news != null) {
            if (HostChanges.guest(owner, launcher, mine, news)) play(mine, i);
            return;
        }
        SavedSession s = launcher.getAccounts().getSize() > 0 ? launcher.getAccounts().getElementAt(0) : null;
        String note = !i.open && (s == null || s.getType() != UserType.MICROSOFT) ? tr("hostGuest.license") : i.white && !i.auto ? tr("hostGuest.ask") : null;
        Object[] o = {tr(mine == null ? "hostGuest.install" : "hostGuest.join"), tr("hostGuest.later")};
        if (JOptionPane.showOptionDialog(owner, page(i, mine != null, note), tr("hostGuest.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]) != 0) return;
        if (mine != null) play(mine, i);
        else FriendInvite.installHost(owner, launcher, i, in -> play(in, i));
    }

    static JComponent page(HostInvite.Info i, boolean have, String note) {
        JPanel p = new JPanel(Mig.of("insets 4 4 8 4, wrap 1, gap 0 10", "[]", ""));
        p.setOpaque(false);
        JPanel h = new JPanel(Mig.of("insets 0, gap 14 4", "[][]", "[][]"));
        h.setOpaque(false);
        h.add(FunIcon.label(FunIcon.Kind.GLOBE, 52), "spany 2, aligny top");
        h.add(big(tr("hostGuest.head", i.name), 390), "wrap");
        h.add(KidUi.dialogText(about(i), 390));
        p.add(h);
        p.add(KidUi.dialogText(tr(have ? "hostGuest.have" : "hostGuest.text"), 460));
        if (note != null) p.add(KidUi.dialogText(note, 460));
        return com.gummer.launcher.look.LookUi.freeze(p);
    }

    /** Назва сервера буває довгою, тож заголовок переноситься. */
    static JTextArea big(String s, int width) {
        JTextArea a = KidUi.text(s, 13.5f, false);
        a.setFont(com.gummer.launcher.util.Fonts.derive(a.getFont(), Font.BOLD, a.getFont().getSize2D() * 1.4f));
        int w = com.formdev.flatlaf.util.UIScale.scale(width);
        a.setSize(w, Short.MAX_VALUE);
        a.setPreferredSize(new Dimension(w, a.getPreferredSize().height));
        return a;
    }

    static String about(HostInvite.Info i) {
        StringBuilder b = new StringBuilder("Minecraft ").append(i.mc);
        String l = i.loader.equals("neoforge") ? "NeoForge" : i.loader.isEmpty() ? "" : Character.toUpperCase(i.loader.charAt(0)) + i.loader.substring(1);
        if (!l.isEmpty()) b.append(" · ").append(l);
        if (i.mods > 0) b.append(" · ").append(tr("hostGuest.mods", i.mods));
        return b.toString();
    }

    private static Instance mine(Launcher launcher, HostInvite.Info i) {
        final com.skcraft.launcher.InstanceList all = launcher.getInstances();
        String name = FriendJoin.instanceForInvite(i.key(), n -> FriendInvite.find(all, n) != null);
        return name == null ? null : FriendInvite.find(all, name);
    }

    /** Гра запускається і заходить на сервер. Адреса ще й у списку серверів: вікно якогось мода може збити автовхід. */
    static void play(Instance in, HostInvite.Info i) {
        if (in == null) return;
        VanillaDefaults.addServer(in.getContentDir(), i.name, i.address);
        HostInvite.enterOnNextLaunch(in.getName(), i.code);
        FriendInvite.join(null, in, i.address);
    }
}
