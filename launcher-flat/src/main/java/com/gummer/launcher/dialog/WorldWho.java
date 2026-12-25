/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.util.RunningGame;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 30.11.2026 (власник: «Дороби перемикач: "Зайти можуть усі друзі" та "Зайти можуть лише обрані друзі", і оцих обраних
 * друзів щоб можна було позначити в списку ... бо ще весь френдлист попреться»): кому сервер друзів показує адресу
 * мого відкритого світу ({@link Friends#worldOnlyChosen}). Той самий перемикач у вкладці «Друзі» і у вікні хоста
 * «Граємо з другом». Кого покликали запрошенням, той бачить світ і так.
 */
final class WorldWho {

    private WorldWho() {
    }

    /** Заголовок, два перемикачі і «Обрати друзів (N)». */
    static JPanel panel() {
        return panel(false, null);
    }

    /**
     * @param stacked перемикачі один під одним (вікно приватності)
     * @param changed після кожної зміни
     */
    private static JPanel panel(boolean stacked, Runnable changed) {
        JPanel p = new JPanel(new MigLayout("insets 0, gap 12 2, fillx" + (stacked ? ", wrap 2" : ""), stacked ? "[][grow]" : "[][][grow]", ""));
        p.setOpaque(false);
        JLabel title = new JLabel(tr("worldWho.title"));
        title.setFont(Fonts.derive(title.getFont(), Font.BOLD));
        p.add(title, "span, wrap");
        JRadioButton all = new JRadioButton(tr("worldWho.all"));
        JRadioButton chosen = new JRadioButton(tr("worldWho.chosen"));
        all.setOpaque(false);
        chosen.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        g.add(all);
        g.add(chosen);
        com.gummer.launcher.look.GroupKeys.install(g);
        boolean only = Friends.worldOnlyChosen();
        (only ? chosen : all).setSelected(true);
        JButton pick = LookUi.secondary(new JButton(pickText()));
        pick.setEnabled(only);
        all.addActionListener(e -> {
            Friends.setWorldWho(false, null);
            pick.setEnabled(false);
            run(changed);
        });
        chosen.addActionListener(e -> {
            Friends.setWorldWho(true, null);
            pick.setEnabled(true);
            // нікого ще не обрано: одразу список, інакше світ не побачить ніхто
            if (chosenCount() == 0) pick(p, () -> pick.setText(pickText()));
            run(changed);
        });
        pick.addActionListener(e -> {
            pick(p, () -> pick.setText(pickText()));
            run(changed);
        });
        p.add(all, stacked ? "spanx 2" : "");
        p.add(chosen);
        p.add(pick, stacked ? "h 28!, alignx right" : "h 30!, wrap");
        return p;
    }

    private static void run(Runnable r) {
        if (r != null) r.run();
    }

    private static String pickText() {
        return tr("worldWho.pick", chosenCount());
    }

    /** Скільки обраних справді є в друзях: видалений друг лишається в списку ніків, та світу вже не бачить. */
    static int chosenCount() {
        Set<String> chosen = Friends.worldChosen();
        Friends.State s = Friends.state();
        if (s == null) return chosen.size();
        int n = 0;
        for (Friend f : s.friends) if (chosen.contains(f.nick.toLowerCase(Locale.ROOT))) n++;
        return n;
    }

    /** «Створити лоббі» або, коли світ уже відкрито, хто в нього зайде. */
    static void privacyDialog(Component parent) {
        privacyDialog(parent, null);
    }

    /**
     * 14.12.2026 (тестер Vemchik: «вкладку "хто з друзів бачить світ" винести»): своє вікно, вибір друзів діє одразу.
     * 22.12.2026 (гаммер: «Відкрити світ -- Створити лоббі»): збірка, для кого лоббі, його сторінка і запуск гри.
     *
     * @param first збірка, з якої відкрили вікно (меню збірки, сторінка лоббі), або null
     */
    static void privacyDialog(Component parent, com.skcraft.launcher.Instance first) {
        if (DockUi.raise(tr("myWorld.title"))) return;
        final Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        final int w = 420;
        final JDialog d = DockUi.dialog(owner, tr("myWorld.title"), false);
        JPanel c = DockUi.column(w);
        Friends.World mine = Friends.myWorld();
        c.add(DockUi.head(FunIcon.Kind.GLOBE, tr(mine == null ? "myWorld.title" : "myWorld.buttonOpen"),
                mine == null ? tr("myWorld.sub") : tr("myWorld.open", mine.pack.isEmpty() ? "Minecraft" : mine.pack), w));
        final RunningGame game = GameOverlay.game();
        if (mine != null) {
            Friends.State s = Friends.state();
            final String id = s == null ? "" : s.lobby.open;
            if (!id.isEmpty()) {
                JButton page = DockView.primary(FunIcon.Kind.DOOR, tr("myWorld.page"), () -> {
                    d.dispose();
                    LobbyView.openPage(id);
                });
                JButton call = DockView.secondary(FunIcon.Kind.SEND, tr("community.lobby.call"), () -> ShareCards.share(owner, LobbyPage.tag(id)));
                c.add(new AdaptRow(null, 36, page, call).even(), "growx");
            }
            c.add(friendsOnly(d), "gaptop 4");
        } else if (game != null) { // гра вже йде: світ відкривається лише в грі, яку запустив лаунчер з цього вікна
            c.add(DockUi.fixed(KidUi.text(tr("myWorld.inGame"), 13f, true), w));
            c.add(DockView.primary(FunIcon.Kind.GLOBE, tr("myWorld.inGameGo"), () -> {
                d.dispose();
                GameOverlay.leave(game, () -> privacyDialog(CommunityDock.mainWindow(), game.instance));
            }), "h 38!");
        } else create(d, c, w, first);
        JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
        close.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(close));
        DockUi.show(d, c, owner);
    }

    /** Збірка, для кого лоббі, сторінка і «Створити лоббі». */
    private static void create(final JDialog d, JPanel c, final int w, com.skcraft.launcher.Instance first) {
        final com.skcraft.launcher.Launcher launcher = BuildShare.launcher;
        final List<com.skcraft.launcher.Instance> packs = new ArrayList<com.skcraft.launcher.Instance>();
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        for (int k = 0; k < all.size(); k++) {
            com.skcraft.launcher.Instance i = all.get(k);
            if (i.isInstalled() && FriendPlay.availability(i) != FriendPlay.Availability.LOCKED) packs.add(i);
        }
        if (packs.isEmpty()) {
            c.add(DockUi.fixed(KidUi.text(tr("friends.inviteNoPacks"), 13f, true), w));
            return;
        }
        final JComboBox<com.skcraft.launcher.Instance> pick = FriendsPanel.packBox(packs);
        final com.skcraft.launcher.Instance now = first != null ? first : LaunchBar.selected();
        final boolean[] own = {first != null && packs.contains(first), false}; // гравець обрав сам; зараз обираємо ми
        final Runnable fit = () -> { // обрана в списку, а коли для неї мода немає, перша, що підходить
            com.skcraft.launcher.Instance at = (com.skcraft.launcher.Instance) pick.getSelectedItem();
            if (own[0] || !Boolean.FALSE.equals(FriendPlay.netModKnown(at))) return;
            for (com.skcraft.launcher.Instance i : packs) if (!Boolean.FALSE.equals(FriendPlay.netModKnown(i))) {
                own[1] = true;
                pick.setSelectedItem(i);
                own[1] = false;
                return;
            }
        };
        if (now != null && packs.contains(now)) pick.setSelectedItem(now);
        pick.addActionListener(e -> own[0] |= !own[1]);
        fit.run();
        // чи є мод під версію, лаунчер дізнається у фоні: перші секунди вибір ще може уточнитись
        final int[] left = {25};
        Timer wait = new Timer(200, null);
        wait.addActionListener(e -> {
            fit.run();
            pick.repaint();
            if (--left[0] <= 0 || own[0] || !d.isDisplayable()) wait.stop();
        });
        wait.start();
        c.add(DockUi.plain(tr("myWorld.build"), 12.5f, true, LookTheme.palette().text2));
        c.add(pick, "h 34!, wmin 0");
        // 22.12.2026 (гаммер: «гравець обере: або тільки для друзів ... або "для всіх"»)
        final JRadioButton some = who(tr("myWorld.forFriends")), everyone = who(tr("myWorld.forAll"));
        ButtonGroup g = new ButtonGroup();
        g.add(some);
        g.add(everyone);
        some.setSelected(true);
        JPanel two = new JPanel(new NameFlow());
        two.setOpaque(false);
        two.add(some);
        two.add(Box.createHorizontalStrut(18));
        two.add(everyone);
        c.add(two);
        final JTextArea text = DockUi.fixed(KidUi.text(tr("myWorld.forFriendsText"), 12.5f, true), w);
        c.add(text);
        final JPanel friends = friendsOnly(d);
        c.add(friends, "hidemode 3");
        // сторінка: у лоббі для всіх одразу перед очима, у лоббі для друзів за кнопкою (два кліки мають залишитись двома)
        final Runnable pack = () -> DockUi.refit(d);
        final JTextArea note = LobbyForm.note(w);
        final LobbyForm form = new LobbyForm(w, () -> d, CommunityDock.mainWindow(), () -> (com.skcraft.launcher.Instance) pick.getSelectedItem(), s -> LobbyForm.say(note, s, w, pack));
        form.setVisible(false);
        final JButton more = LookUi.secondary(new JButton(tr("community.lobby.edit")));
        KidUi.iconButton(more, FunIcon.Kind.PENCIL);
        c.add(more, "h 32!, hidemode 3");
        c.add(form, "hidemode 3");
        final boolean[] opened = {false};
        final String[] cant = {null};
        final Runnable say = () -> {
            boolean pub = everyone.isSelected();
            text.setPreferredSize(null);
            text.setText(pub ? tr("myWorld.forAllText") : cant[0] == null ? tr("myWorld.forFriendsText") : cant[0]);
            DockUi.fixed(text, w);
            friends.setVisible(!pub);
            form.setVisible(pub || opened[0]);
            more.setVisible(!pub && !opened[0] && more.isEnabled());
            pack.run();
        };
        some.addActionListener(e -> say.run());
        everyone.addActionListener(e -> say.run());
        more.addActionListener(e -> {
            opened[0] = true;
            say.run();
        });
        final List<Lobby.World> pages = new ArrayList<Lobby.World>();
        final Runnable page = () -> { // та сама збірка вже мала лоббі: його назва, опис і картинки
            com.skcraft.launcher.Instance i = (com.skcraft.launcher.Instance) pick.getSelectedItem();
            Lobby.World had = null;
            for (Lobby.World x : pages) if (Lobby.isOf(x, i)) had = x;
            form.hint(i == null ? "" : i.getTitle());
            form.fill(had);
        };
        pick.addActionListener(e -> page.run());
        page.run();
        if (com.gummer.launcher.account.ServerAccount.saved() == null) {
            everyone.setEnabled(false);
            more.setEnabled(false);
            more.setVisible(false);
        } else CommunityDock.background(Lobby::list, l -> {
            pages.addAll(l.mine);
            page.run();
            if (l.can.isEmpty()) return;
            cant[0] = CommunityDock.errorCode(l.can);
            everyone.setEnabled(false);
            some.setSelected(true);
            say.run();
        }, ex -> {
        });
        c.add(DockUi.fixed(KidUi.text(tr("myWorld.then"), 12.5f, true), w));
        c.add(note, "hidemode 3");
        final JButton[] go = new JButton[1];
        go[0] = DockView.primary(FunIcon.Kind.PLAY, tr("myWorld.go"), () -> {
            final com.skcraft.launcher.Instance i = (com.skcraft.launcher.Instance) pick.getSelectedItem();
            if (i == null) return;
            final boolean pub = everyone.isSelected();
            final Runnable start = () -> {
                if (!d.isDisplayable()) return; // вікно закрили, поки записувалась сторінка
                Window owner = d.getOwner();
                d.dispose();
                start(owner, launcher, i, pub);
            };
            // у звичайну версію без модлоадера мод не встановиться: «Гра з другом» зробить нову збірку, лоббі буде в неї
            if (!form.touched() || FriendPlay.availability(i) == FriendPlay.Availability.VANILLA) {
                start.run();
                return;
            }
            final LobbyForm.Work work = form.work();
            go[0].setEnabled(false);
            CommunityDock.background(() -> {
                work.to(Lobby.create(i).id);
                return null;
            }, r -> start.run(), ex -> {
                go[0].setEnabled(true);
                LobbyForm.say(note, CommunityDock.errorText(ex), w, pack);
            });
        });
        c.add(go[0], "h 38!");
    }

    private static void start(Window owner, com.skcraft.launcher.Launcher l, com.skcraft.launcher.Instance i, boolean pub) {
        if (FriendPlay.availability(i) == FriendPlay.Availability.VANILLA) {
            if (com.gummer.launcher.ui.UiHooks.friendPlay != null) com.gummer.launcher.ui.UiHooks.friendPlay.run(owner, i);
            return;
        }
        if (pub) {
            forAll(owner, l, i);
            return;
        }
        Lobby.next(i, null);
        PartyView.host(owner, l, i);
    }

    private static JRadioButton who(String text) {
        JRadioButton b = new JRadioButton(text);
        b.setOpaque(false);
        b.setFont(Fonts.derive(b.getFont(), Font.BOLD, 13f));
        return b;
    }

    /** Світ для всіх: збірка файлом на сервер (гість встановить її однією кнопкою), далі гра з відкриттям світу. */
    private static void forAll(final Window owner, final com.skcraft.launcher.Launcher l, final com.skcraft.launcher.Instance in) {
        if (!com.gummer.launcher.modrinth.MrpackExport.canExport(in)) {
            JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("myWorld.forAllCant", in.getTitle()), 380), tr("myWorld.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        FriendInvite.shareForParty(owner, l, in, tag -> {
            java.util.regex.Matcher m = com.gummer.launcher.account.Community.SHARE.matcher(tag);
            if (!m.find()) return;
            com.gummer.launcher.account.FriendJoin.rememberInvite(m.group(1), in.getName());
            Lobby.next(in, m.group(1));
            Lobby.onFail(code -> SwingUtilities.invokeLater(() ->
                    Toasts.show(FunIcon.Kind.CONFUSED, tr("myWorld.forAllFail"), CommunityDock.errorCode(code), null)));
            PartyView.host(owner, l, in);
        });
    }

    /** Усі друзі чи лише обрані. */
    private static JPanel friendsOnly(final JDialog d) {
        JPanel body = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 8, hidemode 3", "[380!,fill]", ""));
        body.setOpaque(false);
        JTextArea warn = KidUi.dialogText(tr("friends.privacy.noneText"), 380);
        DockUi.fixed(warn, 380);
        Runnable paint = () -> {
            boolean on = Friends.worldOnlyChosen() && chosenCount() == 0;
            if (warn.isVisible() == on) return;
            warn.setVisible(on);
            DockUi.refit(d); // 22.12.2026: порожнє місце під попередження більше не тримаємо
        };
        body.add(panel(true, paint));
        body.add(warn);
        paint.run();
        return body;
    }

    /** Список друзів з галочками: кому видно мій світ. */
    static void pick(Component parent, Runnable after) {
        Friends.State s = Friends.state();
        if (s == null || s.friends.isEmpty()) {
            JOptionPane.showMessageDialog(parent, KidUi.dialogText(tr(s == null ? "friends.noNet" : "friends.noFriendsYet"), 380),
                    tr("worldWho.pickTitle"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Set<String> was = Friends.worldChosen();
        List<Friend> sorted = new ArrayList<Friend>(s.friends);
        sorted.sort((a, b) -> a.nick.compareToIgnoreCase(b.nick));
        JPanel list = new JPanel(new MigLayout("insets 4, wrap 1, gap 0 4", "[grow,fill]", ""));
        List<JCheckBox> boxes = new ArrayList<JCheckBox>();
        for (Friend f : sorted) {
            JCheckBox b = new JCheckBox(f.nick);
            b.setSelected(was.contains(f.nick.toLowerCase(Locale.ROOT)));
            b.setOpaque(false);
            boxes.add(b);
            list.add(b);
        }
        JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        int h = Math.min(320, list.getPreferredSize().height + 8);
        scroll.setPreferredSize(new Dimension(320, h));
        JPanel body = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 8", "[grow,fill]", ""));
        body.add(KidUi.dialogText(tr("worldWho.pickText"), 320));
        body.add(scroll);
        // 30.11.2026: розмір наперед, інакше NPE FlatLaf «xTotal is null» і вікно не з'являється (як «Запросити в гру»)
        LookUi.freeze(body);
        int r = JOptionPane.showConfirmDialog(parent, body, tr("worldWho.pickTitle"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        Set<String> now = new TreeSet<String>();
        for (JCheckBox b : boxes) if (b.isSelected()) now.add(b.getText());
        Friends.setWorldWho(true, now);
        if (after != null) after.run();
    }
}
