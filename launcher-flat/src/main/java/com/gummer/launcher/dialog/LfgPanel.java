/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Party;
import com.gummer.launcher.account.PlayingNow;
import com.gummer.launcher.account.Plus;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.modrinth.MrpackExport;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Картка Шукаю гравців»): хто зараз шукає компанію. Картка одна на людину, живе 2 години, зникає
 * з останнім місцем. «Приєднатись»: автор підтверджує, і людина одразу в його паті з цією грою ({@link PartyView} сам
 * встановить збірку і запустить).
 */
final class LfgPanel extends JPanel {
    // ------------------------------------------------------------------ спільний список

    private static List<Plus.Card> cards = Collections.emptyList();
    private static long loadedAt;
    private static boolean busy;
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<Runnable>();

    /** Скільки людей шукають компанію (без мене). */
    static int count() {
        int n = 0;
        for (Plus.Card c : cards) if (!c.mine) n++;
        return n;
    }

    static Plus.Card mine() {
        for (Plus.Card c : cards) if (c.mine) return c;
        return null;
    }

    static void listen(Runnable r) {
        LISTENERS.add(r);
    }

    static void unlisten(Runnable r) {
        LISTENERS.remove(r);
    }

    private static void set(List<Plus.Card> l) {
        cards = l;
        loadedAt = System.currentTimeMillis();
        for (Runnable r : LISTENERS) r.run();
    }

    /** Свіжий список, якщо старий давніший за {@code ms}. Потік Swing. */
    /** Картки вже питали (чи мережі немає): далі список сам по собі не з'явиться. */
    static boolean ready() {
        return loadedAt > 0;
    }

    static void load(long ms) {
        if (busy || System.currentTimeMillis() - loadedAt < ms) return;
        busy = true;
        CommunityDock.background(Plus::cards, l -> {
            List<String> said = new java.util.ArrayList<String>();
            for (Plus.Card c : l) if (!c.mine) {
                said.add(c.text);
                said.addAll(com.gummer.launcher.look.Say.titles(c.game.title));
            }
            com.gummer.launcher.look.Say.once(said, () -> {
                busy = false;
                set(l);
            });
        }, ex -> {
            busy = false;
            loadedAt = System.currentTimeMillis(); // без мережі не питати щосекунди
        });
    }

    // ------------------------------------------------------------------ вигляд

    private long asksKey;
    private String shown;
    private final JPanel list = new CommunityDock.Rows();
    private JLabel head;
    private final Timer tick = new Timer(30_000, e -> {
        load(25_000);
        build();
    });
    private final Runnable changed = this::build;
    private final Runnable friends = () -> SwingUtilities.invokeLater(() -> {
        Friends.State s = Friends.state();
        long key = s == null ? 0 : s.lfgMine * 31 + s.lfgAsks.size();
        if (key != asksKey) {
            asksKey = key;
            load(0);
            build();
        }
    });

    /** @param title показувати заголовок «Шукають компанію» */
    LfgPanel(boolean title) {
        super(new BorderLayout(0, 6));
        setOpaque(false);
        if (title) {
            head = DockUi.plain(tr("community.lfg.title"), 13.5f, true, LookTheme.palette().text);
            head.setBorder(new EmptyBorder(0, 2, 0, 0));
            add(head, BorderLayout.NORTH);
        }
        add(list, BorderLayout.CENTER);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing()) {
                load(5_000);
                tick.start();
                build();
            } else tick.stop();
        });
        build();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        LISTENERS.add(changed);
        Friends.addListener(friends);
    }

    @Override
    public void removeNotify() {
        LISTENERS.remove(changed);
        Friends.removeListener(friends);
        tick.stop();
        super.removeNotify();
    }

    private void build() {
        Friends.State s = Friends.state();
        List<Plus.Ask> asks = s == null ? Collections.<Plus.Ask>emptyList() : s.lfgAsks;
        StringBuilder k = new StringBuilder().append(ServerAccount.saved() != null).append(System.currentTimeMillis() / 60_000);
        for (Plus.Card c : cards) k.append('|').append(c.id).append(c.have).append(c.asked).append(c.at).append(words(c)).append(game(c));
        for (Plus.Ask a : asks) k.append('?').append(a.nick);
        if (k.toString().equals(shown)) return;
        shown = k.toString();
        list.removeAll();
        if (head != null) head.setVisible(!cards.isEmpty()); // нікого: заголовок над порожнім лише плутає
        Plus.Card my = mine();
        if (my != null) list.add(new CardBox(my, asks));
        for (Plus.Card c : cards) if (!c.mine && !Community.isIgnored(c.nick)) {
            list.add(Box.createVerticalStrut(list.getComponentCount() == 0 ? 0 : 6));
            list.add(new CardBox(c, asks));
        }
        if (cards.isEmpty() && head == null) { // у колонці чату досить самої кнопки
            JTextArea t = KidUi.text(tr("community.lfg.empty"), 12.5f, true);
            t.setBorder(new EmptyBorder(2, 2, 6, 2));
            list.add(t);
        }
        if (my == null) {
            JButton b = DockView.secondary(FunIcon.Kind.HAND, tr("community.lfg.look"), () -> {
                if (CommunityDock.needLogin()) create(SwingUtilities.getWindowAncestor(this));
            });
            b.setFont(b.getFont().deriveFont(12.5f));
            b.setToolTipText(tr("community.lfg.sub"));
            JPanel p = new JPanel(new BorderLayout());
            p.setOpaque(false);
            p.setBorder(new EmptyBorder(cards.isEmpty() ? 0 : 8, 0, 0, 0));
            p.add(b);
            p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
            list.add(p);
        }
        list.revalidate();
        list.repaint();
        revalidate();
    }

    /** 25.12.2026: чужі слова і назва збірки мовою лаунчера. */
    private static String words(Plus.Card c) {
        return c.mine ? c.text : com.gummer.launcher.look.Say.now(c.text, com.gummer.launcher.manage.DescTranslate.POST);
    }

    private static String game(Plus.Card c) {
        return com.gummer.launcher.look.Say.title(PartyView.gameText(c.game), c.mine);
    }

    private final class CardBox extends DockUi.Box {
        CardBox(final Plus.Card c, List<Plus.Ask> asks) {
            super(new MigLayout("insets 10 12 10 12, gap 8 3, fillx, hidemode 3", "[30!][0:0:,grow,fill][pref!]", ""), c.mine ? DockUi.alpha(LookTheme.palette().accentText, 34) : DockUi.alpha(Color.WHITE, 16), 16, null);
            LookTheme.Palette p = LookTheme.palette();
            AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(c.nick, 30, null, false, c.uuid, c.avatar), null);
            MouseAdapter open = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    PlayerCard.open(CommunityDock.mainWindow(), c.nick);
                }
            };
            face.addMouseListener(open);
            add(face, "spany 2, aligny top, " + face.at());
            String game = game(c);
            JLabel head = DockUi.plain(game, 13.5f, true, p.text);
            head.setToolTipText(game);
            add(head, "wmin 0");
            JLabel seats = DockUi.plain(tr("community.lfg.seats", c.have, c.seats), 12f, true, p.accentText);
            add(seats, "wrap");
            boolean server = "main".equals(c.game.kind) || "staldayz".equals(c.game.kind);
            String by = c.mine ? tr("community.lfg.mine") : c.nick;
            JLabel line = DockUi.plain(by + " · " + (server ? "" : HubView.version(c.game.loader, c.game.mc) + " · ") + left(c), 11.5f, false, p.text3);
            line.setCursor(face.getCursor());
            line.addMouseListener(open); // нік відкриває сторінку гравця так само, як аватарка
            add(line, "spanx 2, growx, w 0:0:, wrap");
            if (!c.text.isEmpty()) add(KidUi.said(words(c), 12.5f, false), "skip 1, spanx 2, growx, w 0:0:, wrap");
            JPanel auto = c.mine || c.text.isEmpty() ? null : com.gummer.launcher.look.Say.note(com.gummer.launcher.manage.DescTranslate.POST, LfgPanel.this::build, c.text);
            if (auto != null) add(auto, "skip 1, spanx 2, wmin 0, wrap");
            if (c.mine) {
                for (final Plus.Ask a : asks) add(ask(c, a), "spanx 3, growx, wmin 0, wrap");
                JButton off = small(LookUi.secondary(new JButton(tr("community.lfg.stop"))));
                off.addActionListener(e -> run(off, Plus::lookStop));
                add(off, "skip 1, spanx 2, split 2, growx 0, gaptop 4");
            } else {
                final JButton b = small("".equals(c.asked) ? LookUi.primary(new JButton(tr("community.lfg.join"))) : LookUi.secondary(new JButton(tr("community.lfg.asked." + c.asked))));
                b.setEnabled("".equals(c.asked));
                b.addActionListener(e -> {
                    if (CommunityDock.needLogin()) run(b, () -> Plus.askIn(c.id));
                });
                add(b, "skip 1, spanx 2, growx 0, gaptop 4");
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
                        if (!e.isPopupTrigger()) return;
                        JPopupMenu menu = DockUi.menu();
                        DockUi.item(menu, FunIcon.Kind.VIEWS, tr("community.menu.card"), () -> PlayerCard.open(CommunityDock.mainWindow(), c.nick));
                        DockUi.item(menu, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> report(c));
                        if (PlayerCard.isMod()) {
                            JMenu mod = DockUi.submenu(menu, FunIcon.Kind.SHIELD, tr("community.mod.section"));
                            DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.mod.removeLfg"), () -> ModTools.remove(CommunityDock.mainWindow(), "lfg",
                                    String.valueOf(c.id), tr("community.mod.removeLfg"), tr("community.mod.removeLfgAsk", c.nick), c.text, () -> load(0)));
                        }
                        DockUi.showInside(menu, e.getComponent(), e.getX(), e.getY());
                    }
                };
                addMouseListener(m);
            }
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private JComponent ask(final Plus.Card c, final Plus.Ask a) {
        JPanel r = new JPanel(new MigLayout("insets 4 0 0 0, gap 8 0, fillx", "[][0:0:,grow,fill][][]", ""));
        r.setOpaque(false);
        AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(a.nick, 24, null, false, a.uuid, a.avatar), () -> PlayerCard.open(CommunityDock.mainWindow(), a.nick));
        r.add(face, face.at());
        JLabel n = DockUi.plain(a.nick, 12.5f, true, LookTheme.palette().text);
        n.setToolTipText(tr("community.lfg.wants", a.nick));
        r.add(n, "wmin 0");
        final JButton yes = small(LookUi.primary(new JButton(tr("friends.accept")))), no = small(LookUi.secondary(new JButton(tr("community.party.no"))));
        yes.addActionListener(e -> answer(yes, c, a, true));
        no.addActionListener(e -> answer(no, c, a, false));
        r.add(yes);
        r.add(no);
        return r;
    }

    private static void answer(final JButton b, final Plus.Card c, final Plus.Ask a, final boolean yes) {
        b.setEnabled(false);
        CommunityDock.background(() -> Plus.answer(c.id, a.nick, yes), r -> {
            if (yes) PartyView.open(r == null ? null : r.id);
        }, ex -> {
            b.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    private static String left(Plus.Card c) {
        long min = Math.max(1, (c.until - System.currentTimeMillis() / 1000L + 59) / 60);
        return tr("community.lfg.left", min);
    }

    private static JButton small(JButton b) {
        b.setFont(b.getFont().deriveFont(12f));
        b.setMargin(new Insets(4, 10, 4, 10));
        return b;
    }

    private static void run(final JButton b, final java.util.concurrent.Callable<List<Plus.Card>> work) {
        b.setEnabled(false);
        CommunityDock.background(work, LfgPanel::set, ex -> {
            b.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    private void report(final Plus.Card c) {
        if (!CommunityDock.needLogin()) return;
        final String why = CommunityDock.askReason(this, tr("community.lfg.reportTitle", c.nick), c.text.isEmpty() ? null : "«" + c.text + "»");
        if (why == null) return;
        CommunityDock.background(() -> {
            Plus.report(c.id, why);
            return null;
        }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
    }

    // ------------------------------------------------------------------ нова картка

    /** «Шукаю гравців»: гра, скільки людей, кілька слів. */
    static void create(final Window owner) {
        final Launcher l = BuildShare.launcher;
        if (l == null || DockUi.raise(tr("community.lfg.look"))) return;
        final JDialog d = DockUi.dialog(owner, tr("community.lfg.look"), false);
        final int w = 380;
        LookTheme.Palette p = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.HAND, tr("community.lfg.look"), tr("community.lfg.sub"), w));
        final List<Object> games = new ArrayList<Object>();
        games.add("StalDayZ");
        games.add("Main");
        for (int i = 0; i < l.getInstances().size() && games.size() < 40; i++) if (MrpackExport.canExport(l.getInstances().get(i))) games.add(l.getInstances().get(i));
        final JComboBox<Object> game = new JComboBox<Object>(games.toArray());
        game.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> li, Object v, int i, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(li, v instanceof Instance ? ((Instance) v).getTitle() : v, i, sel, focus);
            }
        });
        c.add(DockUi.plain(tr("community.lfg.game"), 13f, true, p.text));
        c.add(game, "h 36!, wmin 0");
        c.add(DockUi.plain(tr("community.lfg.people"), 13f, true, p.text));
        final JSpinner seats = new JSpinner(new SpinnerNumberModel(4, 2, 8, 1));
        c.add(seats, "h 34!, w 80!, growx 0");
        final JTextField text = AccountUi.field(Emoji.field(""), tr("community.lfg.hint"));
        ((AbstractDocument) text.getDocument()).setDocumentFilter(new CommunityDock.Limit(100));
        c.add(text, "h 36!");
        c.add(DockUi.fixed(KidUi.text(tr("community.lfg.safe"), 12.5f, true), w));
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        final JButton ok = LookUi.primary(new JButton(tr("community.lfg.publish")));
        ok.addActionListener(e -> {
            Object g = game.getSelectedItem();
            final int n = ((Number) seats.getValue()).intValue();
            final String t = text.getText().trim();
            if (g instanceof Instance) {
                own(owner, l, (Instance) g, n, t);
                d.dispose();
                return;
            }
            ok.setEnabled(false);
            String kind = "Main".equals(g) ? "main" : "staldayz";
            put(new Party.Game(kind, String.valueOf(g), "", "", "", "", "", ""), n, t, d::dispose, () -> ok.setEnabled(true));
        });
        c.add(DockUi.buttons(cancel, ok));
        DockUi.show(d, c, owner);
    }

    /** Своя збірка: файл на сервер, щоб той, хто приєднається, встановив її в один клік. */
    private static void own(Window owner, Launcher l, final Instance in, final int seats, final String text) {
        FriendInvite.shareForParty(owner, l, in, tag -> {
            java.util.regex.Matcher m = Community.SHARE.matcher(tag);
            if (!m.find()) return;
            FriendJoin.rememberInvite(m.group(1), in.getName());
            Friends.Playing p = PlayingNow.of(in);
            put(new Party.Game("own", in.getTitle(), "", p == null ? "" : p.mc, p == null ? "" : p.loader, m.group(1), "", ""), seats, text, () -> {
            }, () -> {
            });
        });
    }

    private static void put(final Party.Game g, final int seats, final String text, final Runnable ok, final Runnable fail) {
        CommunityDock.background(() -> Plus.look(g, seats, text), l -> {
            set(l);
            ok.run();
            Toasts.done(FunIcon.Kind.HAND, tr("community.lfg.title"), tr("community.lfg.put"));
        }, ex -> {
            fail.run();
            CommunityDock.toastError(ex);
        });
    }
}
