/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendPackCheck;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.HostInvite;
import com.gummer.launcher.manage.HostSync;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.modrinth.HostPack;
import com.gummer.launcher.modrinth.MrpackUpdate;
import com.gummer.launcher.swing.Mig;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 26.12.2026 (гаммер: синхрон збірки і сервера з однією згодою, пункт 2 з 5): одне вікно з усім, що змінилось, і одна кнопка.
 * Друг бачить, що нового на сервері ({@link HostPack.News}), власник ще й те, що змінив у своїй збірці ({@link HostSync}).
 * Без згоди нічого не змінюється, а грати можна і без оновлення.
 */
@Log
final class HostChanges {

    private static final int W = 440;
    /** Гравець щойно вирішив грати без оновлення: перед самим запуском вдруге не питаємо. */
    private static final Set<String> asked = new HashSet<String>();

    private HostChanges() {
    }

    // ------------------------------------------------------------------ друг

    /** Перед запуском збірки сервера. true: запускати гру. */
    static boolean ask(Window owner, Launcher launcher, Instance in, HostPack.News n) {
        if (asked.remove(in.getName())) return true;
        return offer(owner, launcher, in, n);
    }

    /** Те саме вікно, коли друг відкрив запрошення, а збірка в нього вже є. true: заходити без оновлення. */
    static boolean guest(Window owner, Launcher launcher, Instance in, HostPack.News n) {
        if (!offer(owner, launcher, in, n)) return false;
        asked.add(in.getName());
        return true;
    }

    private static boolean offer(final Window owner, final Launcher launcher, final Instance in, HostPack.News n) {
        final HostInvite.Info i = n.server;
        Object[] o = {tr(n.otherGame ? "hostGuest.install" : "hostSync.update"), tr("hostSync.skip")};
        int r = JOptionPane.showOptionDialog(owner, friend(n), tr("hostGuest.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]);
        if (r != 0) return r == 1;
        // лише після того, як цей запуск повністю скасовано: інакше його скасування зачепило б наступний
        SwingUtilities.invokeLater(() -> {
            if (n.otherGame) FriendInvite.installHost(owner, launcher, i, x -> HostGuest.play(x, i));
            else MrpackUpdateFlow.fromServer(owner, launcher, in, n.target(), x -> HostGuest.play(x, i));
        });
        return false;
    }

    static JComponent friend(HostPack.News n) {
        JPanel p = page(tr("hostSync.server", n.server.name));
        if (n.otherGame) {
            p.add(KidUi.dialogText(tr("hostSync.otherGame", HostGuest.about(n.server)), W));
            return LookUi.freeze(p);
        }
        group(p, "hostSync.new", n.added);
        group(p, "hostSync.updated", n.updated);
        group(p, "hostSync.removed", n.removed);
        p.add(KidUi.dialogText(tr("hostSync.friendNote"), W));
        return LookUi.freeze(p);
    }

    // ------------------------------------------------------------------ власник

    /**
     * Перед входом на свій сервер. {@code go}: заходити; не викликається, якщо гравець закрив вікно.
     * Не вдалось порівняти: заходимо як завжди, бо грати важливіше.
     */
    static void owner(final Window owner, final Launcher launcher, final Instance in, final String server, final Runnable go, final Runnable stop) {
        CommunityDock.background(() -> HostSync.look(in, server), d -> {
            if (!owner.isDisplayable()) stop.run();
            else if (d.empty() || HostSync.isLater(server, d)) go.run();
            else decide(owner, launcher, in, server, d, go, stop);
        }, e -> {
            log.log(Level.INFO, "Build and server were not compared: " + e);
            (owner.isDisplayable() ? go : stop).run();
        });
    }

    private static void decide(Window owner, Launcher launcher, Instance in, String server, HostSync.Diff d, Runnable go, Runnable stop) {
        final JRadioButton keep = new JRadioButton(tr("hostSync.goneBack"), true), cut = new JRadioButton(tr("hostSync.goneCut"));
        boolean up = !d.send.isEmpty();
        Object[] o = {tr(up ? "hostSync.send" : "hostSync.update"), tr("hostSync.asIs")};
        int r = JOptionPane.showOptionDialog(owner, mine(in.getTitle(), d, keep, cut), tr("hostSync.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]);
        if (r == 0) {
            if (ProgressDialog.refuseWhileBusy(owner)) stop.run();
            else work(owner, launcher, in, server, d, cut.isSelected(), go, stop);
        } else if (r == 1) {
            HostSync.later(server, d);
            go.run();
        } else stop.run();
    }

    static JComponent mine(String build, HostSync.Diff d, JRadioButton keep, JRadioButton cut) {
        JPanel p = page(tr("hostSync.mine", build));
        List<String> fresh = new ArrayList<String>(), newer = new ArrayList<String>(), took = new ArrayList<String>(), tookNewer = new ArrayList<String>(),
                gone = new ArrayList<String>(), drop = new ArrayList<String>();
        for (HostSync.Mod m : d.send) (m.old.isEmpty() ? fresh : newer).add(m.title);
        for (HostSync.Mod m : d.take) (m.old.isEmpty() ? took : tookNewer).add(m.title);
        for (HostSync.Mod m : d.gone) if (!m.client) gone.add(m.title);
        for (HostSync.Mod m : d.drop) drop.add(m.title);
        group(p, "hostSync.youAdded", fresh);
        group(p, "hostSync.youUpdated", newer);
        group(p, "hostSync.new", took);
        group(p, "hostSync.updated", tookNewer);
        group(p, "hostSync.dropped", drop);
        group(p, "hostSync.gone", gone);
        if (!gone.isEmpty()) {
            ButtonGroup g = new ButtonGroup();
            for (JRadioButton b : new JRadioButton[]{keep, cut}) {
                b.setOpaque(false);
                g.add(b);
                p.add(b, "gapleft 4");
            }
            p.add(KidUi.dialogText(tr("hostSync.cutWarn"), W - 24), "gapleft 28");
        }
        if (d.on && (d.server(false) || !gone.isEmpty())) {
            p.add(KidUi.dialogText(d.online > 0 ? tr("hostSync.restartPeople", d.online) : tr("hostSync.restart"), W));
        }
        return LookUi.freeze(p);
    }

    private static void work(final Window owner, Launcher launcher, final Instance in, String server, HostSync.Diff d, boolean cut, final Runnable go, final Runnable stop) {
        final HostSync.Work w = new HostSync.Work(launcher, in, server, d, cut, r -> agree(owner, r));
        final ListenableFuture<List<String[]>> task = launcher.getExecutor().submit(w);
        ProgressDialog.showProgress(owner, new ObservableFuture<List<String[]>>(task, w), tr("hostSync.title"), tr("hostSync.working"));
        task.addListener(() -> {
            List<String[]> left;
            try {
                left = task.get();
            } catch (Exception e) {
                stop.run();
                if (MrpackUpdateFlow.cancelled(e)) return;
                Throwable t = e.getCause() != null ? e.getCause() : e;
                log.log(Level.WARNING, "Build and server were not synchronized: " + in.getName(), t);
                String m = String.valueOf(t.getMessage());
                String text = m.startsWith(MrpackUpdate.CF_MISSING) ? tr("mrpack.update.cfMissing", m.substring(MrpackUpdate.CF_MISSING.length()))
                        : tr("hostSync.failed", t instanceof ServerMaker.Refused ? HostWindow.failText(t) : m);
                JOptionPane.showMessageDialog(owner, KidUi.dialogText(text, W), tr("hostSync.title"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (!left.isEmpty()) JOptionPane.showMessageDialog(owner, left(left), tr("hostSync.title"), JOptionPane.WARNING_MESSAGE);
            go.run();
        }, SwingExecutor.INSTANCE);
    }

    private static JComponent left(List<String[]> left) {
        JPanel p = page(null);
        List<String> l = new ArrayList<String>();
        for (String[] x : left) l.add(x[0] + (x[1].isEmpty() ? "" : " - " + x[1]));
        p.add(KidUi.dialogText(tr("hostSync.left"), W));
        list(p, l);
        return LookUi.freeze(p);
    }

    /** На сервері є моди, яких немає на Modrinth та CurseForge. Викликається з фонового потоку. */
    private static boolean agree(final Window owner, final FriendPackCheck.Report r) {
        final AtomicBoolean yes = new AtomicBoolean();
        try {
            SwingUtilities.invokeAndWait(() -> yes.set(FriendInvite.trust(ProgressDialog.getLastDialog() != null ? ProgressDialog.getLastDialog() : owner, r, tr("hostSync.title"))));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            log.log(Level.WARNING, "The question about unknown mods failed", e);
        }
        return yes.get();
    }

    // ------------------------------------------------------------------ вигляд

    private static JPanel page(String head) {
        JPanel p = new JPanel(Mig.of("insets 4 4 8 4, wrap 1, gap 0 6, hidemode 3", "[]", ""));
        p.setOpaque(false);
        if (head == null) return p;
        JPanel h = new JPanel(Mig.of("insets 0, gap 14 0", "[][]", "[]"));
        h.setOpaque(false);
        h.add(FunIcon.label(FunIcon.Kind.BOX, 40), "aligny top");
        h.add(HostGuest.big(head, W - 54), "aligny center");
        p.add(h, "gapbottom 4");
        return p;
    }

    private static void group(JPanel p, String key, List<String> names) {
        if (names.isEmpty()) return;
        JLabel t = new JLabel(tr(key, names.size()));
        t.setFont(com.gummer.launcher.util.Fonts.derive(t.getFont(), Font.BOLD));
        p.add(t, "gaptop 4");
        list(p, names);
    }

    /** До п'яти назв видно одразу, далі список гортається: кілька таких списків разом мають вміститись на екран. */
    private static void list(JPanel p, List<String> names) {
        JTextArea a = KidUi.dialogText("• " + String.join("\n• ", names), W - 24);
        if (names.size() <= 5) {
            p.add(a, "gapleft 4");
            return;
        }
        JScrollPane s = new JScrollPane(a, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setOpaque(false);
        s.getViewport().setOpaque(false);
        s.getVerticalScrollBar().setUnitIncrement(20);
        a.setCaretPosition(0);
        p.add(s, "gapleft 4, w " + W + "!, h 104!");
    }
}
