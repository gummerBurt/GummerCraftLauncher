/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.Playing;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026: «Що зараз роблять друзі» (власник: «1 - збс, ідеально»).
 *
 * <ul>
 * <li><b>Друг на Main</b>: є свої версії Main, то вибір з якої (наперед версія друга, якщо є, інакше найновіша), а якщо
 *     версії друга немає, ще й «Встановити Main …»; жодної Main, то одразу «Встановити Main … і зайти». Гра стартує і
 *     заходить на сервер.</li>
 * <li><b>Друг на StalDayZ</b>: так само, без вибору версії.</li>
 * <li><b>Друг у своїй збірці</b>: лише «Попроситись у гру»; друг вирішує («Пустити» / «Не зараз», {@link FriendNotices}).</li>
 * </ul>
 */
final class FriendJoinFlow {

    private FriendJoinFlow() {
    }

    /** «Грає на Main (1.21)», «Грає на StalDayZ», «Грає в «Назва» (Fabric 1.21.1)». */
    static String playingText(Playing p) {
        if ("main".equals(p.kind)) return p.ver.isEmpty() ? tr("friends.playingMainAny") : tr("friends.playingMain", p.ver);
        if ("staldayz".equals(p.kind)) return tr("friends.playingStal");
        String game = (loaderName(p.loader) + " " + p.mc).trim();
        // 22.12.2026: модпак без своєї назви друзі бачили як «mrpack-main-client» (назва теки, її шлють і старі версії)
        String title = p.title.startsWith("mrpack-") ? p.title.substring(7).replace('-', ' ') : p.title;
        return game.isEmpty() ? tr("friends.playingOwnBare", title) : tr("friends.playingOwn", title, game);
    }

    private static String loaderName(String section) {
        if (section == null || section.isEmpty() || "other".equals(section)) return "";
        String s = tr("launcher.installed.section." + section);
        return s == null || s.startsWith("${") ? section : s;
    }

    // ------------------------------------------------------------------ Main, StalDayZ

    static void joinServer(Window owner, Launcher launcher, Friend f) {
        joinServer(owner, launcher, f.nick, f.playing);
    }

    /** 20.12.2026: і для паті, де кличе не обов'язково друг ({@code nick}: хто вибрав цю гру). */
    static void joinServer(Window owner, Launcher launcher, String nick, Playing playing) {
        if (launcher == null || playing == null) return;
        List<Instance> all = new ArrayList<Instance>();
        com.skcraft.launcher.InstanceList list = launcher.getInstances();
        boolean stal = "staldayz".equals(playing.kind);
        for (int k = 0; k < list.size(); k++) {
            Instance i = list.get(k);
            if (i.isOrphaned() || i.isBuiltIn()) continue;
            if (stal ? isStal(i) : "main".equals(i.getGroup())) all.add(i);
        }
        if (all.isEmpty()) {
            JOptionPane.showMessageDialog(owner, tr("friends.joinNoPack"), tr("friends.joinServer"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // новіші версії першими
        all.sort((a, b) -> compare(Instance.versionOf(b), Instance.versionOf(a)));
        List<Instance> installed = new ArrayList<Instance>();
        for (Instance i : all) if (i.isLocal() && i.isInstalled()) installed.add(i);
        Instance friends = null;
        if (!stal && !playing.ver.isEmpty()) {
            for (Instance i : all) if (playing.ver.equals(com.gummer.launcher.account.PlayingNow.version(i))) friends = i;
        }
        Instance pick;
        if (stal) {
            pick = installed.isEmpty() ? all.get(0) : installed.get(0);
            if (installed.isEmpty() && !confirm(owner, tr("friends.joinInstallStal", nick))) return;
        } else if (installed.isEmpty()) {
            pick = friends != null ? friends : all.get(0);
            if (!confirm(owner, tr("friends.joinInstallMain", nick, com.gummer.launcher.account.PlayingNow.version(pick)))) return;
        } else {
            pick = chooseMain(owner, nick, playing, installed, friends);
            if (pick == null) return;
        }
        String address = pick.getServerAddress();
        if (address != null && !address.trim().isEmpty()) FriendJoin.joinOnNextLaunch(pick.getName(), address.trim());
        java.util.function.Consumer<Instance> launch = UiHooks.launchInstance;
        if (launch != null) launch.accept(pick);
    }

    /** Вибір встановленої версії Main; якщо версії друга немає серед встановлених, ще й «Встановити Main …». */
    private static Instance chooseMain(Window owner, String nick, Playing playing, List<Instance> installed, Instance friends) {
        JComboBox<Instance> box = new JComboBox<Instance>(installed.toArray(new Instance[0]));
        box.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus) {
                Instance in = (Instance) v;
                String text = in == null ? "" : "Main " + com.gummer.launcher.account.PlayingNow.version(in);
                return super.getListCellRendererComponent(l, text, i, sel, focus);
            }
        });
        if (friends != null && installed.contains(friends)) box.setSelectedItem(friends);
        JPanel p = new JPanel(new MigLayout("insets 0, wrap 1, fillx", "[380:380:,grow,fill]", ""));
        String ver = playing.ver;
        p.add(new JLabel("<html>" + com.skcraft.launcher.swing.SwingHelper.htmlEscape(
                ver.isEmpty() ? tr("friends.joinChooseAny", nick) : tr("friends.joinChoose", nick, ver)) + "</html>"));
        p.add(box, "gaptop 6");
        boolean offerInstall = friends != null && !installed.contains(friends);
        List<String> options = new ArrayList<String>(Arrays.asList(tr("friends.joinPlay")));
        if (offerInstall) options.add(tr("friends.joinInstallVer", ver));
        options.add(tr("friends.cancel"));
        // 30.11.2026: розмір наперед, інакше NPE FlatLaf «xTotal is null» і вікно не з'являється (як «Запросити в гру»)
        com.gummer.launcher.look.LookUi.freeze(p);
        int r = JOptionPane.showOptionDialog(owner, p, tr("friends.joinServer"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null,
                options.toArray(), options.get(0));
        if (r == 0) return (Instance) box.getSelectedItem();
        if (offerInstall && r == 1) return friends;
        return null;
    }

    private static boolean confirm(Window owner, String text) {
        Object[] o = {tr("friends.joinInstallGo"), tr("friends.cancel")};
        return JOptionPane.showOptionDialog(owner, text, tr("friends.joinServer"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, o, o[0]) == 0;
    }

    private static boolean isStal(Instance i) {
        String n = i.getName() == null ? "" : i.getName().toLowerCase(java.util.Locale.ROOT);
        return n.equals("staldayz") || n.startsWith("staldayz-") || n.startsWith("sdayz");
    }

    private static int compare(int[] a, int[] b) {
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    // ------------------------------------------------------------------ своя збірка друга

    /** «Попроситись у гру»: запит другу; відповідь прийде сповіщенням ({@link FriendNotices}). */
    static void ask(JButton button, Friend f) {
        boolean have = FriendNotices.mine(f.nick, f.playing.title) != null;
        button.setEnabled(false);
        Thread t = new Thread(() -> {
            String err = null, id = "";
            try {
                id = Friends.act("join_ask", "nick", f.nick, "have", have ? "1" : "0").path("id").asText("");
                Friends.fastFor(5 * 60_000L);
            } catch (Exception e) {
                err = FriendsPanel.errorText(e);
            }
            final String error = err, askId = id;
            SwingUtilities.invokeLater(() -> {
                button.setEnabled(true);
                if (error != null) {
                    JOptionPane.showMessageDialog(button, error, tr("friends.joinAsk"), JOptionPane.INFORMATION_MESSAGE);
                } else {
                    // 30.11.2026: вікно з кроками замість картки «Попросився»: видно, що чекаємо і що буде далі
                    FriendWait.asked(SwingUtilities.getWindowAncestor(button), f, have, askId);
                }
            });
        }, "GummerCraft join ask");
        t.setDaemon(true);
        t.start();
    }
}
