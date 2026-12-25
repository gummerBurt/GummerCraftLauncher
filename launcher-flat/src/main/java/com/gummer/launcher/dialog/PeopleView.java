/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Plus;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Усі люди в одному місці»): розділ «Друзі» (кілька годин звався «Люди») замість вкладок вікна
 * акаунта, яких там більше немає. Угорі заявки і куди покликали, далі друзі групами за грою, не в мережі та мої заявки згорнуто. Пошук один:
 * друзі одразу, від трьох літер ще всі гравці. Головні дії підписаними кнопками вгорі списку: лупу без підпису діти не
 * помічали (гаммер того ж дня).
 */
final class PeopleView extends DockView {
    private static final String PREF_OFF = "community.people.offline", PREF_OUT = "community.people.sent";

    private final JTextField search = com.gummer.launcher.look.SearchFocus.of(AccountUi.field(new JTextField(), tr("community.people.find")));
    private final Timer delay = new Timer(400, e -> look());
    private final DockFlow list = new DockFlow(300, 2, 0);
    private final JScrollPane scroll = scroll(list);
    private static final String PEOPLE = "people", FEED = "feed";
    /** 22.12.2026 (гаммер: «стрічку друзів запхай в "друзі" окремою категорією, назви "Активність друзів"»). */
    private final FeedView feed = new FeedView();
    private final DockTabs tabs = new DockTabs(true, this::tab);
    /** Запрошення в гру (той самий список, що був у вікні акаунта) замість списку людей. */
    private JPanel calls;
    private boolean active;
    private String shown;
    private int seq;
    /** Знайдені серед усіх гравців (null: не шукали), що саме шукали. */
    private List<Community.Found> found;
    private String foundFor = "", foundError;

    PeopleView() {
        setBorder(sheet());
        list.setBorder(new EmptyBorder(6, 0, 10, 0));
        tabs.tab(PEOPLE, FunIcon.Kind.FRIENDS, tr("community.sec.people.title")).tab(FEED, FunIcon.Kind.HEART, tr("community.feed.title"));
        tabs.setBorder(new EmptyBorder(4, 8, 2, 8));
        tabs.select(PEOPLE);
        add(tabs, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        feed.headAction().on(false);
        search.putClientProperty("FlatLaf.style", "arc: 999; margin: 4,8,4,8");
        search.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
        search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        ((AbstractDocument) search.getDocument()).setDocumentFilter(new CommunityDock.Limit(64));
        delay.setRepeats(false);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                typed();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                typed();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
    }

    @Override
    boolean compactHead() {
        return true;
    }

    @Override
    JTextField headSearch() {
        return search;
    }

    @Override
    boolean findIcon() {
        return true; // 22.12.2026: кнопка поруч відкриває своє вікно, а поле шукає в списку
    }

    private boolean feedOn() {
        return calls == null && FEED.equals(tabs.selected());
    }

    private void tab(String id) {
        boolean on = FEED.equals(id);
        remove(on ? scroll : feed);
        add(on ? feed : scroll, BorderLayout.CENTER);
        feed.headChanged = () -> headChanged.run();
        if (on) feed.opened();
        else feed.closed();
        refresh();
        headChanged.run();
        revalidate();
        repaint();
    }

    @Override
    HeadButton headAction() {
        return feed.headAction();
    }

    @Override
    boolean searchOn() {
        return !feedOn();
    }

    @Override
    boolean canBack() {
        return calls != null;
    }

    @Override
    void goBack() {
        if (calls == null) return;
        remove(calls);
        calls = null;
        tabs.setVisible(true);
        add(scroll, BorderLayout.CENTER);
        shown = null;
        build();
        headChanged.run();
        revalidate();
        repaint();
    }

    @Override
    void opened() {
        active = true;
        Friends.refreshNow();
        if (feedOn()) feed.opened();
        refresh();
    }

    @Override
    void closed() {
        active = false;
        feed.closed();
    }

    @Override
    void refresh() {
        tabs.dot(FEED, FeedView.news());
        if (feedOn()) feed.refresh();
        build();
    }

    // ------------------------------------------------------------------ пошук

    private String query() {
        return search.getText().trim();
    }

    private void typed() {
        seq++;
        if (query().length() < 3 || query().length() > 16) {
            found = null;
            foundFor = "";
            foundError = null;
            delay.stop();
        } else delay.restart();
        SwingUtilities.invokeLater(this::build);
    }

    private void look() {
        final String q = query();
        final int my = ++seq;
        if (q.length() < 3 || q.length() > 16 || ServerAccount.saved() == null) return;
        CommunityDock.background(() -> Community.search(q), r -> {
            if (my != seq) return;
            found = r;
            foundFor = q;
            foundError = null;
            build();
        }, ex -> {
            if (my != seq) return;
            found = null;
            foundFor = q;
            foundError = CommunityDock.errorText(ex);
            build();
        });
    }

    // ------------------------------------------------------------------ список

    private void build() {
        if (calls != null) return;
        Friends.State s = Friends.state();
        String q = query().toLowerCase(java.util.Locale.ROOT);
        String key = ServerAccount.saved() == null ? "login" : s == null ? "wait" + Friends.lastError() : s.key + '|' + q + '|' + foundFor + '|' + (found == null ? "-" : found.size())
                + '|' + foundError + '|' + LauncherPrefs.getBoolean(PREF_OFF, true) + LauncherPrefs.getBoolean(PREF_OUT, false);
        if (key.equals(shown)) return;
        shown = key;
        List<Component> rows = new ArrayList<Component>();
        if (ServerAccount.saved() == null) {
            rows.add(DockFlow.full(login(FunIcon.Kind.FRIENDS, tr("community.people.login"))));
        } else if (s == null) {
            rows.add(DockFlow.full(Friends.lastError() != null ? empty(FunIcon.Kind.CONFUSED, tr("friends.noNet"), null) : new DockUi.Dots(tr("friends.loading"))));
        } else if (!q.isEmpty()) {
            find(rows, s, q);
        } else {
            people(rows, s);
        }
        list.show(rows);
        list.revalidate();
        list.repaint();
    }

    /** Код друга, вставлений у пошук: з дефісом, посиланням чи цифрою всередині (нік з восьми літер кодом не вважаємо). */
    private static String code(String q) {
        String c = Plus.codeOf(q);
        return c != null && (q.length() > 8 || c.matches(".*[0-9].*")) ? c : null;
    }

    private JComponent codeRow(final String code) {
        final JButton[] b = new JButton[1];
        b[0] = primary(FunIcon.Kind.LINK, tr("community.people.useCode", code.substring(0, 4) + "-" + code.substring(4)), () -> {
            b[0].setEnabled(false);
            CommunityDock.background(() -> Plus.useCode(code), nick -> {
                search.setText("");
                Friends.refreshNow();
                Toasts.done(FunIcon.Kind.FRIENDS, tr("community.code.title"), tr("community.code.done", nick));
            }, ex -> {
                b[0].setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(8, 12, 4, 12));
        p.add(new AdaptRow(null, 36, b[0]));
        return p;
    }

    private void find(List<Component> rows, Friends.State s, String q) {
        String code = code(q);
        if (code != null) rows.add(DockFlow.full(codeRow(code)));
        if (q.length() > 16) { // довше за будь-який нік: лише код чи посилання
            if (code == null) rows.add(DockFlow.full(hint(tr("community.code.bad"))));
            return;
        }
        List<Friends.Friend> mine = new ArrayList<Friends.Friend>();
        for (Friends.Friend f : s.friends) if (f.nick.toLowerCase(java.util.Locale.ROOT).contains(q)) mine.add(f);
        if (!mine.isEmpty()) rows.add(DockFlow.full(DockUi.section(tr("community.openFriends"), mine.size())));
        for (Friends.Friend f : mine) rows.add(new FriendRow(s, f));
        if (q.length() < 3) {
            rows.add(DockFlow.full(hint(tr("community.people.more"))));
            return;
        }
        if (foundError != null) rows.add(DockFlow.full(hint(foundError)));
        else if (found == null || !foundFor.equalsIgnoreCase(q)) rows.add(DockFlow.full(new DockUi.Dots(tr("community.searching"))));
        else {
            int n = 0;
            List<Component> rest = new ArrayList<Component>();
            for (Community.Found f : found) {
                CommunityDock.Rel rel = CommunityDock.relation(s, f.nick);
                if (rel == CommunityDock.Rel.FRIEND || rel == CommunityDock.Rel.SELF) continue;
                rest.add(new FoundRow(f, rel));
                n++;
            }
            if (n > 0) rows.add(DockFlow.full(DockUi.section(tr("community.players"), n)));
            rows.addAll(rest);
            if (n == 0 && mine.isEmpty()) rows.add(DockFlow.full(empty(FunIcon.Kind.CONFUSED, tr("community.searchNone", query()), null)));
        }
    }

    private void people(List<Component> rows, final Friends.State s) {
        for (Friends.Request r : s.incoming) rows.add(DockFlow.full(new AskCard(r)));
        int waiting = s.pendingInvites();
        boolean worlds = false; // відкритий світ друга без запрошення: його адреса там само
        for (Friends.Friend f : s.friends) worlds |= f.world != null;
        if (waiting > 0 || worlds || !s.invitesIn.isEmpty() || !s.invitesOut.isEmpty()) rows.add(DockFlow.full(callsRow(waiting, s)));
        if (s.friends.isEmpty()) {
            rows.add(DockFlow.full(acts()));
            JPanel none = empty(FunIcon.Kind.FRIENDS, tr("community.people.empty"), null);
            rows.add(DockFlow.full(none));
        } else {
            rows.add(DockFlow.full(acts()));
            List<Friends.Friend> on = new ArrayList<Friends.Friend>(), off = new ArrayList<Friends.Friend>();
            java.util.Map<FriendsPanel.Group, Integer> groups = new java.util.EnumMap<FriendsPanel.Group, Integer>(FriendsPanel.Group.class);
            for (Friends.Friend f : s.friends) {
                FriendsPanel.Group g = group(s, f);
                groups.merge(g, 1, Integer::sum);
                (g == FriendsPanel.Group.OFFLINE ? off : on).add(f);
            }
            on.sort(java.util.Comparator.comparing(f -> group(s, f)));
            FriendsPanel.Group at = null;
            for (Friends.Friend f : on) {
                FriendsPanel.Group g = group(s, f);
                if (g != at) rows.add(DockFlow.full(FriendsPanel.groupLine(g, groups.get(g))));
                at = g;
                // «Грає в ...» довге, а друзів у групі часто один-два; один займає весь ряд (23.12.2026: поруч порожньо, а назву обрізано)
                rows.add(groups.get(g) == 1 ? DockFlow.full(new FriendRow(s, f)) : DockFlow.roomy(DockFlow.few(new FriendRow(s, f)), 480));
            }
            // нікого в мережі немає: список одразу відкритий, інакше розділ порожній
            fold(rows, tr("friends.offline"), off.size(), PREF_OFF, on.isEmpty(), () -> {
                for (Friends.Friend f : off) rows.add(new FriendRow(s, f));
            });
        }
        fold(rows, tr("friends.requestsOut"), s.outgoing.size(), PREF_OUT, false, () -> {
            for (Friends.Request r : s.outgoing) rows.add(new SentRow(r));
        });
        rows.add(DockFlow.full(onlineRow()));
    }

    private static FriendsPanel.Group group(Friends.State s, Friends.Friend f) {
        return FriendsPanel.Group.of(f.wantUntil > s.now, f.online, f.playing, f.world != null);
    }

    private void fold(List<Component> rows, String title, int n, final String pref, boolean force, Runnable fill) {
        if (n == 0) return;
        final boolean usual = PREF_OFF.equals(pref); // друзі не в мережі видні одразу, свої заявки згорнуті
        final boolean open = force || LauncherPrefs.getBoolean(pref, usual);
        DockUi.Row r = new DockUi.Row(new MigLayout("insets 8 14 6 14, gap 6 0", "[][]", ""), () -> {
            LauncherPrefs.set(pref, String.valueOf(!LauncherPrefs.getBoolean(pref, usual)));
            build();
        });
        LookTheme.Palette p = LookTheme.palette();
        r.add(DockUi.plain(tr("friends.group.line", title, n), 12.5f, true, p.text2));
        r.add(DockUi.plain(open ? "▾" : "›", open ? 12.5f : 15f, true, p.text3)); // «▸» у шрифті лаунчера немає
        rows.add(DockFlow.full(r));
        if (open) fill.run();
    }

    private static JComponent hint(String text) {
        JTextArea t = KidUi.text(text, 12.5f, true);
        t.setBorder(new EmptyBorder(8, 14, 8, 14));
        return t;
    }

    /** Головні дії розділу («Хочу грати разом» і «Відкрити світ» з 22.12.2026 у «Публічних лоббі»). */
    private JComponent acts() {
        JButton find = primary(FunIcon.Kind.FRIENDS, tr("community.people.findBtn"), () -> addDialog(window()));
        JButton invite = secondary(FunIcon.Kind.LINK, tr("community.people.invite"), () -> codeDialog(window()));
        for (JButton x : new JButton[]{find, invite}) {
            x.setFont(x.getFont().deriveFont(12.5f));
            x.setMargin(new Insets(4, 8, 4, 8));
        }
        return new Acts(new AdaptRow(null, 34, find, invite).even());
    }

    /** Ряд кнопок з полями: висоту знає лише за справжньою шириною. */
    static final class Acts extends JPanel implements DockFlow.Tall {
        private final AdaptRow row;

        Acts(AdaptRow row) {
            super(new BorderLayout());
            this.row = row;
            setOpaque(false);
            setBorder(new EmptyBorder(6, 12, 2, 12));
            add(row);
        }

        @Override
        public int heightFor(int width) {
            return row.heightFor(width - 24) + 8;
        }
    }

    private JComponent callsRow(int waiting, Friends.State s) {
        LookTheme.Palette p = LookTheme.palette();
        DockUi.Row r = new DockUi.Row(new MigLayout("insets 8 14 8 14, gap 10 0, fillx", "[][0:0:,grow,fill][]", ""), this::openCalls);
        r.add(FunIcon.label(FunIcon.Kind.PARTY, 26));
        r.add(DockUi.plain(waiting > 0 ? tr("community.people.calls", waiting) : tr("community.people.callsAll"), 13.5f, true, waiting > 0 ? p.accentText : p.text), "wmin 0");
        r.add(DockUi.plain("›", 18f, false, p.text3));
        return r;
    }

    /** Запрошення в гру і відкриті світи друзів. */
    void openCalls() {
        if (calls != null) return;
        if (feedOn()) {
            tabs.select(PEOPLE);
            tab(PEOPLE);
        }
        tabs.setVisible(false);
        calls = new JPanel(new BorderLayout());
        calls.setOpaque(false);
        calls.add(new FriendsPanel(BuildShare.launcher));
        remove(scroll);
        add(calls, BorderLayout.CENTER);
        headChanged.run();
        revalidate();
        repaint();
    }

    private JComponent onlineRow() {
        LookTheme.Palette p = LookTheme.palette();
        Community.Counts c = Community.counts();
        DockUi.Row r = new DockUi.Row(new MigLayout("insets 10 14 8 14, gap 10 0, fillx", "[][0:0:,grow,fill][]", ""), CommunityDock::openPlayers);
        r.add(FunIcon.label(FunIcon.Kind.GLOBE, 24));
        r.add(DockUi.plain(c == null ? tr("community.people.online") : tr("community.people.onlineN", c.launcher), 13f, false, p.text2), "wmin 0");
        r.add(DockUi.plain("›", 18f, false, p.text3));
        return r;
    }

    // ------------------------------------------------------------------ рядки

    /** Перепитати перед видаленням друга (список і сторінка гравця). */
    static boolean sureRemove(Component at, String nick) {
        return JOptionPane.showConfirmDialog(at, tr("friends.removeAsk", nick), tr("friends.remove"),
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    /** Дія з кнопки: під час неї кнопка сіра, стан прийде сам. */
    private static void act(final JButton b, final java.util.concurrent.Callable<?> work) {
        b.setEnabled(false);
        CommunityDock.background(work, r -> {
        }, ex -> {
            b.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    private static JButton round(FunIcon.Kind icon, String tip, final Runnable run) {
        return new DockUi.Round(new FunIcon(icon, 18), 32, null, tip, null, run);
    }

    private abstract static class Line extends JPanel {
        final DockUi.Row row;

        Line(String nick, Icon face, List<String> known, String sub, boolean live, Runnable open) {
            super(new BorderLayout());
            List<String> badges = known == null ? java.util.Collections.<String>emptyList() : known;
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            row = new DockUi.Row(new MigLayout("insets 6 14 6 10, gap 10 0, fillx, hidemode 3", "[][0:0:,grow,fill][]", "[]0[]"), open);
            row.add(new JLabel(face), "cell 0 0, spany 2");
            JPanel name = new JPanel(new NameFlow());
            name.setOpaque(false);
            name.add(DockUi.plain(nick, 13.5f, true, ProfileBadges.nickColor(badges, p.text)));
            ProfileBadges.addIcons(name, badges, 14);
            row.add(name, "cell 1 0, wmin 0");
            JLabel st = statusLabel(sub, live);
            row.setToolTipText(sub); // на самому тексті вона забирала б клік у рядка
            row.add(st, "cell 1 1, wmin 0");
            add(row);
        }

        final void right(JComponent... cs) {
            JPanel r = new JPanel(new MigLayout("insets 0 0 0 4, gap 4 0", "", "[center]")); // без полів зліва: нік і статус довші
            r.setOpaque(false);
            for (JComponent c : cs) r.add(c);
            row.add(r, "cell 2 0, spany 2, aligny center");
        }
    }

    /** Статус друга: «Грає в «...»», а де на назву немає місця (найвужча панель), «У грі» замість «Грає ...». */
    static JLabel statusLabel(final String full, boolean live) {
        final String brief = tr("discord.inGame"), noVersion = full.replaceAll(" [(][^()]*[)]$", "");
        final boolean plays = live && !full.equals(tr("community.inLauncher"));
        JLabel l = new JLabel(full) {
            private boolean cut;
            /** 23.12.2026: спершу без версії: «Грає в «Fabric 26.4»», бо «(Fabric 26.4)» обривалось на дужці. */
            private boolean bare;

            @Override
            public FontMetrics getFontMetrics(Font f) { // 23.12.2026: на 125% від «...» лишалась одна крапка
                return com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }

            @Override
            public String getText() {
                return cut ? brief : bare ? noVersion : super.getText();
            }

            @Override
            public Dimension getPreferredSize() {
                boolean was = cut, wasBare = bare;
                cut = bare = false;
                Dimension d = super.getPreferredSize();
                cut = was;
                bare = wasBare;
                return d;
            }

            @Override
            public void setBounds(int x, int y, int w, int h) {
                cut = plays && w < 110 && w < getPreferredSize().width;
                bare = plays && !cut && w < getPreferredSize().width;
                super.setBounds(x, y, w, h);
            }
        };
        l.setFont(l.getFont().deriveFont(12.5f));
        l.setForeground(live ? AccountUi.ONLINE : LookTheme.palette().text3);
        return l;
    }

    static String status(Friends.State s, Friends.Friend f) {
        if (f.world != null) return tr("friends.inWorld", f.world.pack.isEmpty() ? f.world.address : f.world.pack);
        if (f.online && f.playing != null) return FriendJoinFlow.playingText(f.playing);
        if (f.online) return tr("community.inLauncher");
        return f.seen > 0 ? tr("friends.offlineAgo", FriendsPanel.ago(s.now - f.seen)) : tr("friends.offline");
    }

    /** Кнопка друга в мережі: зайти до нього, попроситись або покликати до себе. */
    static JButton go(final Component at, final Friends.Friend f) {
        final JButton b;
        if (f.playing != null && !f.playing.own()) {
            b = LookUi.primary(new JButton(tr("friends.joinServer")));
            b.addActionListener(e -> FriendJoinFlow.joinServer(SwingUtilities.getWindowAncestor(at), BuildShare.launcher, f));
        } else if (f.playing != null) {
            b = LookUi.primary(new JButton(tr("friends.joinAsk")));
            b.addActionListener(e -> FriendJoinFlow.ask(b, f));
        } else {
            b = LookUi.secondary(new JButton(tr("friends.invite")));
            b.addActionListener(e -> FriendsPanel.invite(at, BuildShare.launcher, f.nick));
        }
        b.setFont(b.getFont().deriveFont(12f));
        b.setMargin(new Insets(4, 9, 4, 9));
        return b;
    }

    private final class FriendRow extends Line {
        FriendRow(final Friends.State s, final Friends.Friend f) {
            super(f.nick, new AccountUi.Avatar(f, 36, f.online, !f.online), null, (f.wantUntil > s.now ? tr("friends.want.badge") + " · " : "") + status(s, f), f.online || f.world != null,
                    () -> PlayerCard.open(CommunityDock.mainWindow(), f.nick));
            JButton write = round(FunIcon.Kind.CHAT, tr("friends.msg.write"), () -> CommunityDock.openMail(f.nick));
            if (f.online) right(go(this, f), write);
            else right(write);
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    pop(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    pop(e);
                }

                private void pop(MouseEvent e) {
                    if (e.isPopupTrigger()) menu(f, e);
                }
            };
            row.addMouseListener(m);
        }

        private void menu(final Friends.Friend f, MouseEvent e) {
            JPopupMenu m = DockUi.menu();
            DockUi.item(m, FunIcon.Kind.VIEWS, tr("community.menu.card"), () -> PlayerCard.open(CommunityDock.mainWindow(), f.nick));
            DockUi.item(m, FunIcon.Kind.CHAT, tr("friends.msg.write"), () -> CommunityDock.openMail(f.nick));
            DockUi.item(m, FunIcon.Kind.SEND, tr("friends.invite"), () -> FriendsPanel.invite(this, BuildShare.launcher, f.nick));
            DockUi.separator(m);
            DockUi.item(m, FunIcon.Kind.TRASH, tr("friends.remove"), () -> {
                if (!sureRemove(PeopleView.this, f.nick)) return;
                CommunityDock.background(() -> Friends.act("remove", "nick", f.nick), r -> {
                }, CommunityDock::toastError);
            });
            DockUi.showInside(m, e.getComponent(), e.getX(), e.getY());
        }
    }

    /** Заявка в друзі: хто, скільки спільних друзів, «Прийняти» і «Ні». */
    private final class AskCard extends Line {
        AskCard(final Friends.Request r) {
            super(r.nick, new AccountUi.Avatar(r.nick, 36, null, false), null,
                    r.common > 0 ? tr("community.people.common", r.common) : tr("friends.kid.wantsFriend"), r.common > 0, () -> PlayerCard.open(CommunityDock.mainWindow(), r.nick));
            final JButton yes = LookUi.primary(new JButton(tr("friends.accept")));
            yes.setFont(yes.getFont().deriveFont(12f));
            yes.setMargin(new Insets(4, 9, 4, 9));
            yes.addActionListener(e -> act(yes, () -> Friends.act("answer", "nick", r.nick, "accept", "1")));
            final JButton no = LookUi.secondary(new JButton(tr("community.party.no")));
            no.setFont(no.getFont().deriveFont(12f));
            no.setMargin(new Insets(4, 9, 4, 9));
            no.addActionListener(e -> act(no, () -> Friends.act("answer", "nick", r.nick, "accept", "0")));
            right(yes, no);
        }
    }

    private final class SentRow extends Line {
        SentRow(final Friends.Request r) {
            super(r.nick, new AccountUi.Avatar(r.nick, 32, null, true), null, tr("friends.invitePending"), false, () -> PlayerCard.open(CommunityDock.mainWindow(), r.nick));
            final JButton no = LookUi.secondary(new JButton(tr("friends.cancel")));
            no.setFont(no.getFont().deriveFont(12f));
            no.setMargin(new Insets(4, 9, 4, 9));
            no.addActionListener(e -> act(no, () -> Friends.act("cancel", "nick", r.nick)));
            right(no);
        }
    }

    private static final class FoundRow extends Line {
        FoundRow(final Community.Found f, final CommunityDock.Rel rel) {
            super(f.nick, new AccountUi.Avatar(f.nick, 36, f.online, false, f.uuid, ""), f.badges, tr(f.online ? "community.inLauncher" : "friends.offline"), f.online,
                    () -> PlayerCard.open(CommunityDock.mainWindow(), f.nick));
            final JButton b = rel == CommunityDock.Rel.SENT ? LookUi.secondary(new JButton(PlayerCard.friendLabel(rel))) : LookUi.primary(new JButton(PlayerCard.friendLabel(rel)));
            b.setFont(b.getFont().deriveFont(12f));
            b.setMargin(new Insets(4, 9, 4, 9));
            b.setEnabled(rel != CommunityDock.Rel.SENT);
            b.addActionListener(e -> act(b, () -> rel == CommunityDock.Rel.INCOMING ? Friends.act("answer", "nick", f.nick, "accept", "1") : Friends.act("add", "nick", f.nick)));
            right(b);
        }
    }

    // ------------------------------------------------------------------ додати друга

    /**
     * 22.12.2026 (гаммер: «Шукати друга все-таки переназви як "Додати друга по ніку", і нехай це буде окреме віконечко - так
     * більш звично дітям»): нік, збіги під ним одразу під час набору, кнопка додає і без вибору зі списку.
     */
    static void addDialog(final Window owner) {
        if (!CommunityDock.needLogin() || DockUi.raise(tr("community.people.findBtn"))) return;
        final JDialog d = DockUi.dialog(owner, tr("community.people.findBtn"), false);
        final int w = 400;
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.FRIENDS, tr("community.people.findBtn"), tr("community.people.addSub"), w));
        final JTextField in = addLine(c, tr("community.people.addHint"));
        final DockFlow list = new DockFlow(100000, 0, 0);
        final JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        c.add(sp, "growx, h 232!");
        final Object[] have = {null, ""}; // знайдене (список чи текст помилки) і для якого ніку
        final Runnable show = () -> {
            String q = in.getText().trim();
            List<Component> rows = new ArrayList<Component>();
            if (q.length() < 3 || q.length() > 16) rows.add(DockFlow.full(DockUi.empty(FunIcon.Kind.FRIENDS, tr("community.people.addEmpty"))));
            else if (!q.equalsIgnoreCase((String) have[1])) rows.add(DockFlow.full(new DockUi.Dots(tr("community.searching"))));
            else if (have[0] instanceof String) rows.add(DockFlow.full(hint((String) have[0])));
            else {
                Friends.State s = Friends.state();
                for (Object f : (List<?>) have[0]) {
                    CommunityDock.Rel rel = CommunityDock.relation(s, ((Community.Found) f).nick);
                    if (rel != CommunityDock.Rel.SELF) rows.add(new FoundRow((Community.Found) f, rel));
                }
                String k = code(q); // 23.12.2026: під вставленим кодом друга «немає гравців, нік яких...» збиває з пантелику
                if (rows.isEmpty()) rows.add(DockFlow.full(k != null ? DockUi.empty(FunIcon.Kind.LINK, tr("community.people.useCode", k.substring(0, 4) + "-" + k.substring(4)))
                        : DockUi.empty(FunIcon.Kind.CONFUSED, tr("community.searchNone", q))));
            }
            list.show(rows);
            list.revalidate();
            list.repaint();
        };
        final int[] seq = {0};
        final Timer look = new Timer(350, e -> {
            final String q = in.getText().trim();
            final int my = ++seq[0];
            CommunityDock.background(() -> Community.search(q), r -> {
                if (my != seq[0]) return;
                have[0] = r;
                have[1] = q;
                show.run();
            }, ex -> {
                if (my != seq[0]) return;
                have[0] = CommunityDock.errorText(ex);
                have[1] = q;
                show.run();
            });
        });
        look.setRepeats(false);
        in.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                changedUpdate(e);
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                changedUpdate(e);
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                seq[0]++;
                int n = in.getText().trim().length();
                if (n >= 3 && n <= 16) look.restart();
                else look.stop();
                SwingUtilities.invokeLater(show);
            }
        });
        // заявку надіслано чи прийнято: кнопка в рядку показує нове
        final Runnable fresh = () -> SwingUtilities.invokeLater(show);
        Friends.addListener(fresh);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                look.stop();
                Friends.removeListener(fresh);
            }
        });
        show.run();
        DockUi.show(d, c, owner);
        in.requestFocusInWindow();
    }

    // ------------------------------------------------------------------ код запрошення

    /** «Запросити друга»: свій код з посиланням і поле для чужого коду. */
    static void codeDialog(final Window owner) {
        if (DockUi.raise(tr("community.code.title"))) return;
        final JDialog d = DockUi.dialog(owner, tr("community.code.title"), false);
        final int w = 380;
        final LookTheme.Palette p = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.LINK, tr("community.code.title"), tr("community.code.sub"), w));
        final JLabel code = DockUi.plain("····-····", 28f, true, p.text);
        code.setHorizontalAlignment(SwingConstants.CENTER);
        DockUi.Box box = new DockUi.Box(new MigLayout("insets 14 14 12 14, wrap 1, fillx, gap 0 4", "[grow,fill]", ""), DockUi.alpha(Color.WHITE, 16), 18, null);
        box.add(code);
        final JLabel till = DockUi.plain(" ", 12f, false, p.text3);
        till.setHorizontalAlignment(SwingConstants.CENTER);
        box.add(till);
        c.add(box, "growx");
        final Plus.Code[] mine = {null};
        final JButton link = LookUi.primary(new JButton(tr("community.code.copyLink"))), copy = LookUi.secondary(new JButton(tr("community.code.copyCode")));
        link.setEnabled(false);
        copy.setEnabled(false);
        link.addActionListener(e -> copied(link, mine[0].link()));
        copy.addActionListener(e -> copied(copy, mine[0].shown()));
        c.add(new AdaptRow(null, 36, link, copy).even(), "growx");
        final java.util.function.Consumer<Plus.Code> set = k -> {
            mine[0] = k;
            code.setText(k.shown());
            till.setText(tr("community.code.until", new java.text.SimpleDateFormat("dd.MM").format(new java.util.Date(k.until * 1000L)), k.left));
            link.setEnabled(true);
            copy.setEnabled(true);
        };
        final JButton fresh = CommunityDock.flat(new JButton(tr("community.code.fresh")));
        fresh.setForeground(p.text2);
        fresh.setToolTipText(tr("community.code.freshTip"));
        fresh.addActionListener(e -> {
            fresh.setEnabled(false);
            CommunityDock.background(() -> Plus.code(true), k -> {
                set.accept(k);
                fresh.setEnabled(true);
            }, ex -> {
                fresh.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        c.add(fresh, "alignx center");
        CommunityDock.background(() -> Plus.code(false), set, ex -> till.setText(CommunityDock.errorText(ex)));

        c.add(DockUi.plain(tr("community.code.have"), 13f, true, p.text), "gaptop 8");
        addLine(c, tr("community.code.hint"));
        JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
        close.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(close));
        DockUi.show(d, c, owner);
    }

    /** Поле ніку чи коду з кнопкою «Додати друга» і відповіддю під ним. */
    private static JTextField addLine(JPanel c, String hint) {
        final LookTheme.Palette p = LookTheme.palette();
        final JTextField in = AccountUi.field(new JTextField(), hint);
        final JButton use = LookUi.primary(new JButton(tr("friends.add")));
        final JTextArea says = KidUi.text(" ", 12f, true); // 23.12.2026: причина відмови буває на два рядки, а обрізалась на першому
        Runnable go = () -> {
            // 22.12.2026 (гаммер: «Додати гравця в друзі потрібно і за пошуком по ніку»): те саме поле бере і нік
            final String typed = in.getText().trim(), k = Plus.codeOf(typed);
            final boolean nickLike = typed.matches("[A-Za-z0-9_]{3,16}");
            if (k == null && !nickLike) {
                says.setForeground(p.danger);
                says.setText(tr("community.code.bad"));
                return;
            }
            use.setEnabled(false);
            CommunityDock.background(() -> {
                if (k != null) try {
                    return tr("community.code.done", Plus.useCode(k));
                } catch (Exception e) {
                    if (!nickLike) throw e; // нік з восьми літер теж схожий на код
                }
                Friends.act("add", "nick", typed);
                return tr("community.code.sent", typed);
            }, done -> {
                use.setEnabled(true);
                in.setText("");
                says.setForeground(AccountUi.ONLINE);
                says.setText(done);
                Friends.refreshNow();
            }, ex -> {
                use.setEnabled(true);
                says.setForeground(p.danger);
                says.setText(CommunityDock.errorText(ex));
            });
        };
        use.addActionListener(e -> go.run());
        in.addActionListener(e -> go.run());
        JPanel line = new JPanel(new BorderLayout(8, 0));
        line.setOpaque(false);
        line.add(in, BorderLayout.CENTER);
        line.add(use, BorderLayout.EAST);
        c.add(line, "growx, h 36!");
        c.add(says, "growx, wmin 0, h 34!");
        return in;
    }

    private static void copied(final JButton b, String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        final String was = b.getText();
        b.setText(tr("friends.copied"));
        Timer t = new Timer(1500, e -> b.setText(was));
        t.setRepeats(false);
        t.start();
    }
}
