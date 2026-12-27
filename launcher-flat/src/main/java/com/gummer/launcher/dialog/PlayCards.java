/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.PlayLink;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 27.12.2026 (гаммер: «нехай буде і посилання і так як є - на вибір (з дуже великим АБО)»): два способи покликати друга поруч
 * у вікні «Граємо з другом»: посилання ({@link PlayLink}) або адреса світу. Посилання можна скопіювати ще до того, як світ
 * відкриється: воно веде до гравця, а не на адресу.
 */
@Log
final class PlayCards extends JPanel {

    private static final int CARD = 206;

    private final Launcher launcher;
    private final Instance in;
    private final JTextArea linkText, addrText;
    private final JButton link, copy;
    private final Runnable account = () -> SwingUtilities.invokeLater(this::login);
    private String address;
    private boolean busy, closed;

    PlayCards(Launcher launcher, Instance in) {
        super(Mig.of("insets 0, gap 0, fillx", "[" + (CARD + 28) + "!,fill]push[]push[" + (CARD + 28) + "!,fill]", "[fill]"));
        this.launcher = launcher;
        this.in = in;
        setOpaque(false);
        linkText = KidUi.text("", 12.5f, true);
        addrText = KidUi.text(tr("playLink.addrWait"), 12.5f, true);
        link = KidUi.iconButton(LookUi.primary(new JButton()), FunIcon.Kind.COPY);
        link.addActionListener(e -> {
            if (ServerAccount.saved() == null) {
                if (UiHooks.openAccount != null) UiHooks.openAccount.run();
            } else {
                make();
            }
        });
        copy = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.copyAddress"))), FunIcon.Kind.COPY);
        copy.setEnabled(false);
        copy.addActionListener(e -> {
            if (address == null) return;
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(address), null);
            said(copy, tr("friends.copyAddress"));
        });
        add(card(FunIcon.Kind.GLOBE, tr("playLink.link"), linkText, link));
        JLabel or = LookUi.title(tr("playLink.or"), 32f);
        or.setForeground(LookTheme.palette().accent);
        add(or, "aligny center");
        add(card(FunIcon.Kind.HOUSE, tr("playLink.addr"), addrText, copy));
        ServerAccount.addAccountListener(account);
        login();
    }

    /** Разом з блоком «Хто бачить мій світ» під картками. */
    JComponent with(JComponent below) {
        if (below == null) return this;
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        p.add(this);
        p.add(below);
        return p;
    }

    private static JPanel card(FunIcon.Kind icon, String title, JTextArea text, JButton b) {
        JPanel c = new JPanel(Mig.of("insets 12 14 12 14, wrap 2, gap 8 6", "[]0[grow,fill]", "[][grow,top][]")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                LookTheme.Palette pal = LookTheme.palette();
                com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 20, pal.surface, pal.line, 1.5);
                g.dispose();
            }
        };
        c.setOpaque(false);
        c.add(FunIcon.label(icon, 28), "gapright 8");
        c.add(LookUi.title(title, 16f));
        c.add(text, "span 2, w " + CARD + "!, wmin 0");
        c.add(b, "span 2, w " + CARD + "!, h 36!");
        return c;
    }

    /** Адреса світу з'явилась, змінилась або (null) зникла. */
    void address(String a) {
        address = a;
        copy.setEnabled(a != null);
        addrText.setText(tr(a == null ? "playLink.addrWait" : "playLink.addrText"));
        refit();
    }

    /** Вікно закрито: файл, який уже їде на сервер, доїде, і посилання скопіюється. */
    void closed() {
        closed = true;
        ServerAccount.removeAccountListener(account);
    }

    private void login() {
        if (busy) return;
        boolean in = ServerAccount.saved() != null;
        linkText.setText(tr(in ? "playLink.linkText" : "playLink.linkLogin"));
        link.setText(tr(in ? "community.code.copyLink" : "playLink.login"));
        refit();
    }

    private void make() {
        if (busy) return;
        busy = true;
        link.setEnabled(false);
        link.setText(tr("playLink.making"));
        final FriendInvite.ShareTask task = new FriendInvite.ShareTask(launcher, in);
        task.play = true;
        final Timer show = new Timer(400, e -> {
            double p = task.getProgress();
            if (task.uploading && p >= 0) link.setText(tr("playLink.sending", (int) (p * 100)));
        });
        show.start();
        CommunityDock.background(task, id -> {
            show.stop();
            busy = false;
            link.setEnabled(true);
            clipboard(id);
            login();
            said(link, tr("community.code.copyLink"));
            // поки файл їхав, гравець уже міг бути в грі
            if (task.uploading || closed) Toasts.done(FunIcon.Kind.COPY, tr("playLink.doneTitle"), tr("playLink.done"));
        }, e -> {
            show.stop();
            busy = false;
            link.setEnabled(true);
            login();
            log.log(Level.INFO, "Play link was not made", e);
            linkText.setText(FriendsPanel.errorText(e));
            refit();
            if (closed) Toasts.show(FunIcon.Kind.CONFUSED, tr("playLink.failTitle"), FriendsPanel.errorText(e), null);
        });
    }

    /** Посилання з картки «Адреса для друга», коли вікна «Граємо з другом» немає. */
    static void quick(Launcher launcher, Instance in) {
        FriendInvite.ShareTask task = new FriendInvite.ShareTask(launcher, in);
        task.play = true;
        CommunityDock.background(task, id -> {
            clipboard(id);
            Toasts.done(FunIcon.Kind.COPY, tr("playLink.doneTitle"), tr("playLink.done"));
        }, e -> Toasts.show(FunIcon.Kind.CONFUSED, tr("playLink.failTitle"), FriendsPanel.errorText(e), null));
    }

    /** Посилання в буфер; власному лаунчеру про нього питати не треба. */
    private static void clipboard(String id) {
        com.gummer.launcher.prefs.LauncherPrefs.set(PlayGuest.SEEN, id);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(PlayLink.url(id)), null);
    }

    private static void said(final JButton b, final String back) {
        final String now = tr("friends.copied");
        b.setText(now);
        Timer t = new Timer(2500, e -> {
            if (now.equals(b.getText())) b.setText(back);
        });
        t.setRepeats(false);
        t.start();
    }

    /** Текст картки став довшим чи коротшим: вікно під нього, на тому самому місці. */
    private void refit() {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (!(w instanceof JDialog) || !w.isShowing()) return;
        Point at = w.getLocation();
        w.pack();
        KidUi.invalidateAll(((JDialog) w).getContentPane());
        w.pack();
        w.setLocation(at);
    }
}
