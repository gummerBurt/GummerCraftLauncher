/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Feed;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026: «Активність друзів» (до 22.12.2026 «Стрічка друзів» окремим розділом, тепер вкладка {@link PeopleView}). Хто у що грає, що встановив, що виклав у спільноту, з ким подружився. Події вантажаться,
 * коли розділ відкрито і коли сервер каже, що з'явилась нова ({@link Friends.State#feedTop}).
 */
final class FeedView extends DockView {

    /** «нік:номер події», до якої стрічку переглянуто. */
    static final String PREF_SEEN = "community.feedSeen";

    private final DockFlow list = new DockFlow(290, 8, 12);
    private final JScrollPane scroll = scroll(list);
    private final JCheckBox show = new JCheckBox(tr("community.feed.show"));
    private final Map<Long, Feed.Event> events = new LinkedHashMap<Long, Feed.Event>();
    private final Map<String, Component> cache = new java.util.HashMap<String, Component>();
    /** 22.12.2026 (гаммер: «у стрічці друзів більшість карток про тебе самого -- виправляємо»): свої події окремо. */
    private boolean mine;
    private final HeadButton whose = new HeadButton(this::flip);
    private int run;
    /** «Зі спільноти»: коли друзі мовчать, стрічка не порожня. */
    private List<com.gummer.launcher.account.Hub.Item> hub;
    private boolean hubBusy;
    private String who = "", shown;
    private boolean more, busy, active;
    private long loadedTop = -1, loadedAt;

    /** «Мої події» і назад. */
    private void flip() {
        mine = !mine;
        events.clear();
        cache.clear();
        loadedTop = -1;
        shown = null;
        busy = false;
        run++;
        label();
        refresh();
        headChanged.run();
    }

    private void label() {
        whose.set(mine ? FunIcon.Kind.FRIENDS : FunIcon.Kind.HOUSE, tr(mine ? "community.feed.toFriends" : "community.feed.toMine"));
    }

    @Override
    HeadButton headAction() {
        return whose;
    }

    private void loadHub() {
        if (hub != null || hubBusy) return;
        hubBusy = true;
        CommunityDock.background(() -> com.gummer.launcher.account.Hub.list(com.gummer.launcher.account.Hub.BUILD,
                new com.gummer.launcher.account.Find(com.gummer.launcher.account.Find.NEW, "", com.gummer.launcher.account.Find.ANY, java.util.Collections.<String, String>emptyMap()), 0).items, l -> {
            hubBusy = false;
            hub = l;
            shown = null;
            if (loadedTop >= 0) build();
        }, ex -> hubBusy = false);
    }

    /** Кілька нових збірок спільноти під короткою стрічкою. */
    private void fromHub(List<Component> rows) {
        if (mine) return;
        loadHub();
        if (hub == null || hub.isEmpty()) return;
        rows.add(DockFlow.full(DockUi.section(tr("community.feed.hub"), 0)));
        for (com.gummer.launcher.account.Hub.Item i : hub.subList(0, Math.min(4, hub.size()))) rows.addAll(ShareCards.cards("[gcpub:" + i.id + "]"));
    }

    FeedView() {
        com.gummer.launcher.look.LookUi.secondary(whose); // не головна дія розділу
        label();
        add(scroll, BorderLayout.CENTER);
        show.setOpaque(false);
        show.setForeground(LookTheme.palette().text2);
        show.setFont(show.getFont().deriveFont(12f));
        show.setToolTipText(tr("community.feed.showTip"));
        show.setBorder(new EmptyBorder(4, 12, 8, 10));
        show.setVisible(false);
        show.addActionListener(e -> {
            final boolean on = show.isSelected();
            CommunityDock.background(() -> {
                Feed.setOn(on);
                return null;
            }, r -> load(), ex -> {
                show.setSelected(!on);
                CommunityDock.toastError(ex);
            });
        });
        add(show, BorderLayout.SOUTH);
    }

    /** Друзі зробили щось нове, чого гравець ще не бачив. */
    static boolean news() {
        Friends.State s = Friends.state();
        return s != null && s.feedTop > seen(s.me);
    }

    private static long seen(String me) {
        String v = LauncherPrefs.getString(PREF_SEEN, "");
        int at = v.lastIndexOf(':');
        if (at < 0 || me == null || !v.substring(0, at).equalsIgnoreCase(me)) return 0;
        try {
            return Long.parseLong(v.substring(at + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void markSeen() {
        Friends.State s = Friends.state();
        if (!active || s == null || s.me == null || s.feedTop <= seen(s.me)) return;
        LauncherPrefs.set(PREF_SEEN, s.me + ":" + s.feedTop);
        CommunityDock.badgesChanged();
    }

    @Override
    void opened() {
        active = true;
        refresh();
        markSeen();
    }

    @Override
    void closed() {
        active = false;
        whose.on(false);
    }

    @Override
    void refresh() {
        ServerAccount.Login l = ServerAccount.saved();
        String me = l == null ? "" : l.nick;
        if (!me.equalsIgnoreCase(who)) {
            who = me;
            events.clear();
            cache.clear();
            loadedTop = -1;
            shown = null;
        }
        show.setVisible(mine && l != null && loadedTop >= 0);
        whose.on(l != null && active);
        if (l == null) {
            fill("login", java.util.Collections.singletonList(DockFlow.full(login(FunIcon.Kind.FRIENDS, tr("community.feed.login")))));
            return;
        }
        Friends.State s = Friends.state();
        long top = s == null ? 0 : s.feedTop;
        if (active && (loadedTop < 0 || top > loadedTop || System.currentTimeMillis() - loadedAt > 60_000)) load();
        if (loadedTop < 0) {
            if (shown == null) fill("wait", java.util.Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
        } else {
            build();
        }
    }

    private void load() {
        if (busy) return;
        busy = true;
        final String me = who;
        final boolean own = mine;
        final int my = run;
        CommunityDock.background(() -> Feed.load(0, own), p -> {
            if (my != run) return;
            busy = false;
            if (!me.equals(who)) return;
            loadedAt = System.currentTimeMillis();
            events.clear();
            for (Feed.Event e : p.events) events.put(e.id, e);
            Friends.State s = Friends.state();
            loadedTop = s == null ? 0 : s.feedTop;
            more = p.more;
            show.setSelected(p.on);
            show.setVisible(mine);
            build();
            markSeen();
        }, ex -> {
            if (my != run) return;
            busy = false;
            loadedAt = System.currentTimeMillis();
            if (loadedTop < 0) fill("err", java.util.Collections.singletonList(DockFlow.full(empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex),
                    secondary(null, tr("community.retry"), this::load)))));
        });
    }

    private void loadMore() {
        if (busy || events.isEmpty()) return;
        long oldest = Long.MAX_VALUE;
        for (Long id : events.keySet()) oldest = Math.min(oldest, id);
        final long before = oldest;
        busy = true;
        final boolean own = mine;
        final int my = run;
        CommunityDock.background(() -> Feed.load(before, own), p -> {
            if (my != run) return;
            busy = false;
            for (Feed.Event e : p.events) events.put(e.id, e);
            more = p.more;
            build();
        }, ex -> {
            busy = false;
            CommunityDock.toastError(ex);
        });
    }

    private void fill(String key, List<? extends Component> rows) {
        if (key.equals(shown)) return;
        shown = key;
        list.show(rows);
        list.revalidate();
        list.repaint();
    }

    private void build() {
        if (events.isEmpty()) {
            Friends.State s = Friends.state();
            boolean alone = !mine && s != null && s.friends.isEmpty();
            List<Component> rows = new ArrayList<Component>();
            rows.add(DockFlow.full(empty(FunIcon.Kind.FRIENDS, tr(mine ? "community.feed.emptyMine" : alone ? "community.feed.alone" : "community.feed.empty"),
                    alone ? primary(FunIcon.Kind.LINK, tr("community.people.invite"), () -> PeopleView.codeDialog(window())) : null)));
            fromHub(rows);
            fill((alone ? "alone" : "empty") + mine + (hub == null), rows);
            return;
        }
        List<String> said = new ArrayList<String>();
        for (Feed.Event e : events.values()) if (!e.mine && ("install".equals(e.kind) || "publish".equals(e.kind))) said.addAll(com.gummer.launcher.look.Say.titles(e.title));
        if (!com.gummer.launcher.look.Say.ready(said, com.gummer.launcher.manage.DescTranslate.POST, 2500, this::build)) return;
        List<Component> rows = new ArrayList<Component>();
        StringBuilder key = new StringBuilder();
        Map<String, Component> keep = new java.util.HashMap<String, Component>();
        String day = null;
        Friends.State st = Friends.state();
        java.util.Set<String> pairs = new java.util.HashSet<String>();
        // 22.12.2026: нові дружби одного друга за день одним рядком («тепер дружить з Max, Oleh»), а не карткою на кожну
        Map<String, List<String>> made = new java.util.HashMap<String, List<String>>();
        for (Feed.Event e : events.values()) if ("friends".equals(e.kind)) {
            made.computeIfAbsent(e.nick.toLowerCase(java.util.Locale.ROOT) + "|" + ChatScroll.dayName(e.at), x -> new ArrayList<String>()).add(e.other);
        }
        java.util.Set<String> madeShown = new java.util.HashSet<String>();
        for (Feed.Event e : events.values()) {
            if (!e.mine && st != null && e.other.equalsIgnoreCase(st.me)) continue; // та сама дружба вже є моєю подією
            // 20.12.2026 (гаммер: «якшо два моїх друга стали другом, нехай про це пише тільки раз»): подію має кожен з двох
            if ("friends".equals(e.kind)) {
                String x = e.nick.toLowerCase(java.util.Locale.ROOT), y = e.other.toLowerCase(java.util.Locale.ROOT);
                if (!pairs.add(x.compareTo(y) < 0 ? x + "|" + y : y + "|" + x)) continue;
                if (!mine && !madeShown.add(x + "|" + ChatScroll.dayName(e.at))) continue;
            }
            List<String> others = "friends".equals(e.kind) && !mine ? made.get(e.nick.toLowerCase(java.util.Locale.ROOT) + "|" + ChatScroll.dayName(e.at)) : null;
            String d = ChatScroll.dayName(e.at);
            if (!d.equals(day)) {
                day = d;
                // гаммер: «"сьогодні" налазить на те шо сталось»: між плашкою дня і картками зазор, як між картками
                JPanel line = ChatScroll.line(d, false);
                line.setBorder(new javax.swing.border.EmptyBorder(rows.isEmpty() ? 6 : 14, 0, 10, 0));
                rows.add(DockFlow.full(line));
            }
            String sig = e.id + "|" + e.likes + e.liked + "|" + d + CommunityDock.time(e.at) + (canJoin(e) != null) + (others == null ? "" : others.size()) + name(e);
            Component row = cache.get(sig);
            if (row == null) row = new Card(e, others);
            keep.put(sig, row);
            rows.add(row);
            key.append(sig).append(';');
        }
        cache.clear();
        cache.putAll(keep);
        if (more) {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 6));
            p.setOpaque(false);
            p.add(secondary(null, tr("community.more"), this::loadMore));
            rows.add(DockFlow.full(p));
        }
        if (rows.size() < 9) { // коротка стрічка: нове зі спільноти, доки друзі мовчать
            fromHub(rows);
            key.append(hub == null);
        }
        fill(key.append(more).toString(), rows);
    }

    /** Друг досі там, де почав грати (Main чи StalDayZ): туди можна зайти одразу. */
    private static Friends.Friend canJoin(Feed.Event e) {
        if (e.mine || !"play".equals(e.kind) || !("main".equals(e.playKind) || "staldayz".equals(e.playKind))) return null;
        Friends.State s = Friends.state();
        if (s != null) for (Friends.Friend f : s.friends) {
            if (f.nick.equalsIgnoreCase(e.nick) && f.playing != null && f.playing.kind.equals(e.playKind)) return f;
        }
        return null;
    }

    /** Назва публікації зі спільноти; своя збірка друга («грає в ...») лишається як є: її бачать лише друзі. */
    private static String name(Feed.Event e) {
        return "play".equals(e.kind) ? e.title : com.gummer.launcher.look.Say.title(e.title, e.mine);
    }

    private static String what(Feed.Event e) {
        if ("play".equals(e.kind)) return FriendJoinFlow.playingText(new Friends.Playing(e.playKind, e.title, e.ver, e.mc, e.loader));
        if ("install".equals(e.kind)) return tr("community.feed.install", name(e));
        if ("publish".equals(e.kind)) return tr("schem".equals(e.what) ? "community.schem.feed" : "skin".equals(e.what) ? "community.skin.feed" : "look".equals(e.what) ? "community.feed.publishLook" : "community.feed.publish", name(e));
        if ("friends".equals(e.kind)) return tr("community.feed.friends", e.other);
        return e.title;
    }

    private static FunIcon.Kind icon(Feed.Event e) {
        if ("play".equals(e.kind)) return FunIcon.Kind.PLAY;
        if ("install".equals(e.kind)) return FunIcon.Kind.BOX;
        if ("publish".equals(e.kind)) return "schem".equals(e.what) ? FunIcon.Kind.BLUEPRINT : "skin".equals(e.what) ? FunIcon.Kind.SKIN : "look".equals(e.what) ? FunIcon.Kind.PALETTE : FunIcon.Kind.ROCKET;
        return FunIcon.Kind.PARTY;
    }

    /** Картка події. */
    private final class Card extends JPanel implements DockFlow.Tall {
        private final JTextArea text;

        Card(final Feed.Event e, List<String> others) {
            super(Mig.of("insets 10 12 8 12, gap 10 2, fillx", "[][0:0:,grow,fill][pref!][pref!]", "[][]4[]"));
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            AccountUi.Face head = new AccountUi.Face(new AccountUi.Avatar(e.nick, 34, null, false, e.uuid, e.avatar), null);
            MouseAdapter open = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent ev) {
                    if (SwingUtilities.isLeftMouseButton(ev)) PlayerCard.open(window(), e.nick);
                }
            };
            head.addMouseListener(open);
            add(head, "spany 2, aligny top, " + head.at());
            JPanel name = new JPanel(new NameFlow());
            name.setOpaque(false);
            JLabel nick = DockUi.plain(e.nick, 13.5f, true, ProfileBadges.nickColor(e.badges, p.text));
            nick.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            nick.addMouseListener(open);
            name.add(nick);
            ProfileBadges.addIcons(name, e.badges, 14);
            add(name, "wmin 0");
            add(CommunityDock.agoLabel("", e.at, 11.5f));
            add(new JLabel(new FunIcon(icon(e), 17)), "wrap");
            text = KidUi.said(others != null && others.size() > 1 ? tr("community.feed.friendsMany", String.join(", ", others)) : what(e), 13f, false);
            add(text, "spanx 3, wmin 0, wrap");
            if ("publish".equals(e.kind) && !e.pub.isEmpty()) { // нова публікація одразу з картинкою
                for (JComponent c : ShareCards.cards("[gcpub:" + e.pub + "]")) add(c, "skip 1, spanx 3, growx, wmin 0, gaptop 4, wrap");
            }
            JPanel acts = new JPanel(Mig.of("insets 0, gap 6 0, fillx", "[][grow][]", "[28!]"));
            acts.setOpaque(false);
            acts.add(new HeartButton(e.liked, e.likes, on -> {
                e.liked = on;
                e.likes = Math.max(0, e.likes + (on ? 1 : -1));
                CommunityDock.background(() -> Feed.like(e.id, on), n -> e.likes = n, CommunityDock::toastError);
            }));
            acts.add(new JLabel());
            final Friends.Friend f = canJoin(e);
            if (!e.pub.isEmpty() && !"publish".equals(e.kind)) {
                acts.add(small(LookUi.secondary(new JButton(tr("community.feed.view"))), () -> CommunityDock.openPub(e.pub)));
            } else if (f != null) {
                acts.add(small(LookUi.primary(new JButton(tr("community.feed.joinToo"))), () -> FriendJoinFlow.joinServer(window(), BuildShare.launcher, f)));
            } else if (e.mine) {
                JButton del = CommunityDock.flat(new JButton(new FunIcon(FunIcon.Kind.TRASH, 18)));
                del.setToolTipText(tr("community.feed.delete"));
                del.setMargin(new Insets(0, 4, 0, 4));
                del.addActionListener(ev -> CommunityDock.background(() -> {
                    Feed.delete(e.id);
                    return null;
                }, r -> {
                    events.remove(e.id);
                    build();
                }, CommunityDock::toastError));
                acts.add(del);
            }
            add(acts, "spanx 4, growx");
        }

        @Override
        public int heightFor(int w) {
            return wrapped(this, text, w - 24 - 34 - 10);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(DockUi.alpha(Color.WHITE, 16));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
            g.dispose();
        }
    }

    /** Мала кнопка в картці. */
    static JButton small(JButton b, Runnable run) {
        b.setFont(b.getFont().deriveFont(12f));
        b.setMargin(new Insets(3, 10, 3, 10));
        b.addActionListener(e -> run.run());
        return b;
    }

    /**
     * 21.12.2026: оцінка 1-5 зірок окремо від серця. Під мишею зірки підсвічуються до тієї, на якій миша; клік ставить
     * оцінку, клік по тій самій знімає. Праворуч середня і скільки оцінок. Свою роботу оцінити не можна: лише середня.
     * Зірки одразу показують нову оцінку, середню виправляє відповідь сервера ({@link #set}).
     */
    static final class StarsBar extends JComponent {
        private int star = 15, step = 18, pad = 10;
        private boolean small;
        private static final Color GOLD = new Color(0xFFC83D);
        private final boolean canRate;
        private final java.util.function.IntConsumer changed;
        private int mine, votes, hover;
        private double avg;

        StarsBar(com.gummer.launcher.account.Rating r, boolean canRate, java.util.function.IntConsumer changed) {
            this.canRate = canRate;
            this.changed = changed;
            set(r);
            setOpaque(false);
            setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 12f));
            if (canRate) setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    int h = canRate ? starAt(e.getX()) : 0;
                    if (h != hover) {
                        hover = h;
                        repaint();
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = 0;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    int s = canRate ? starAt(e.getX()) : 0;
                    if (s == 0 || !CommunityDock.needLogin()) return;
                    mine = s == mine ? 0 : s;
                    hover = 0;
                    tip();
                    repaint();
                    changed.accept(mine);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        /** 22.12.2026: під маленьким скріном на сторінці гравця зірки не влазили; число оцінки тоді лише в підказці. */
        StarsBar small() {
            small = true;
            star = 11;
            step = 12;
            pad = 3;
            return this;
        }

        /** Номер зірки під x (1-5) чи 0. */
        private int starAt(int x) {
            int i = (x - pad + (step - star) / 2) / step + 1;
            return x < pad - 2 || i < 1 || i > 5 ? 0 : i;
        }

        void set(com.gummer.launcher.account.Rating r) {
            mine = r.mine;
            votes = r.votes;
            avg = r.avg;
            tip();
            revalidate();
            repaint();
        }

        private String value() {
            if (votes <= 0) return "";
            java.text.DecimalFormat f = new java.text.DecimalFormat("0.0",
                    java.text.DecimalFormatSymbols.getInstance(com.skcraft.launcher.util.SharedLocale.getLocale()));
            return f.format(avg) + " (" + votes + ")";
        }

        private void tip() {
            String a = votes > 0 ? tr("community.rate.avg", value().substring(0, value().indexOf(' ')), votes) : tr("community.rate.none");
            String b = !canRate ? tr("community.rate.own") : mine > 0 ? tr("community.rate.mine", mine) + ". " + tr("community.rate.again") : tr("community.rate.tip");
            setToolTipText("<html>" + a + "<br>" + b + "</html>");
        }

        @Override
        public Dimension getPreferredSize() {
            String v = small ? "" : value();
            int tw = v.isEmpty() ? 0 : getFontMetrics(getFont()).stringWidth(v) + 8;
            return new Dimension(pad + 4 * step + star + tw + pad, 36);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int h = getHeight();
            com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), h, h, hover > 0 ? p.surface3 : p.surface2, mine > 0 ? DockUi.alpha(GOLD, 160) : null);
            // під мишею: до наведеної; моя оцінка: цілі зірки; інакше середня, остання зірка частково
            double fill = hover > 0 ? hover : mine > 0 ? mine : avg;
            boolean bright = hover > 0 || mine > 0;
            int y = (h - star) / 2;
            for (int i = 0; i < 5; i++) {
                int x = pad + i * step;
                java.awt.geom.Path2D s = shape(x, y);
                g.setColor(DockUi.alpha(p.text2, 70));
                g.fill(s);
                double part = Math.max(0, Math.min(1, fill - i));
                if (part > 0) {
                    Shape clip = g.getClip();
                    g.clipRect(x, 0, (int) Math.round(star * part), h);
                    g.setColor(bright ? GOLD : DockUi.alpha(GOLD, 190));
                    g.fill(s);
                    g.setClip(clip);
                }
            }
            String v = small ? "" : value();
            if (!v.isEmpty()) {
                g.setFont(getFont());
                g.setColor(mine > 0 ? p.text : p.text2);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(v, pad + 4 * step + star + 8, (h + fm.getAscent() - fm.getDescent()) / 2);
            }
            g.dispose();
        }

        private java.awt.geom.Path2D shape(int x0, int y0) {
            java.awt.geom.Path2D s = new java.awt.geom.Path2D.Double();
            for (int i = 0; i < 10; i++) {
                double a = -Math.PI / 2 + Math.PI / 5 * i, r = i % 2 == 0 ? star / 2.0 : star / 4.6;
                double x = x0 + star / 2.0 + Math.cos(a) * r, y = y0 + star * .54 + Math.sin(a) * r;
                if (i == 0) s.moveTo(x, y);
                else s.lineTo(x, y);
            }
            s.closePath();
            return s;
        }
    }

    /** Сердечко з лічильником: натиснули, і число міняється одразу, не чекаючи сервера. */
    static final class HeartButton extends JButton {
        private boolean on;
        private int count;

        HeartButton(boolean liked, int likes, final java.util.function.Consumer<Boolean> changed) {
            super(new FunIcon(FunIcon.Kind.HEART, 17));
            this.on = liked;
            this.count = likes;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setIconTextGap(6);
            setMargin(new Insets(3, 10, 3, 12));
            setFont(Fonts.derive(getFont(), Font.BOLD, 12f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            label();
            addActionListener(e -> {
                if (!CommunityDock.needLogin()) return;
                on = !on;
                count = Math.max(0, count + (on ? 1 : -1));
                label();
                changed.accept(on);
            });
        }

        void set(boolean liked, int likes) {
            on = liked;
            count = likes;
            label();
        }

        private void label() {
            LookTheme.Palette p = LookTheme.palette();
            setText(count > 0 ? String.valueOf(count) : null); // нуль нічого не каже
            setIcon(new FunIcon(on ? FunIcon.Kind.HEART : FunIcon.Kind.HEART_LINE, 17)); // 22.12.2026: порожнє, доки не вподобав
            setForeground(on ? p.text : p.text2);
            setToolTipText(tr(on ? "community.like.remove" : "community.like.add"));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), getHeight(),
                    on ? DockUi.alpha(AccountUi.BADGE, 90) : getModel().isRollover() ? p.surface3 : p.surface2, on ? AccountUi.BADGE : null);
            g.dispose();
            super.paintComponent(g0);
        }
    }
}
