/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.Profile;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.account.Shots;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026 (гаммер: «лайкати та коментувати скріншоти можна було і прямо в гравця, під кожним скріншотом. І взагалі ці
 * лайки та скріни там і там можуть бути в синхроні»): сторінка одного скріна. Та сама в «Скріншотах спільноти» (усередині
 * панелі, з кнопкою «Назад») і поверх профілю гравця (окреме вікно). Числа й серце беруться зі спільного стану
 * {@link Shots}, тож лайк в одному місці одразу видно в іншому.
 */
final class ShotPage extends JPanel {

    private final String sid;
    private final DockFlow body = new DockFlow(100000, 10, 12); // один стовпець
    private final JPanel south = new JPanel(new BorderLayout(6, 0));
    private final ChatInput input;
    private final JTextArea closed = KidUi.text("", 12.5f, false);
    private final JPanel sayRow = new JPanel(new BorderLayout(6, 0));
    private Shots.Info info;
    private FeedView.HeartButton heart;
    private FeedView.StarsBar stars;
    private Text header;
    private boolean busy, sending, again, toEnd;
    private final Runnable sync = () -> SwingUtilities.invokeLater(this::likes);
    /** Скрін прибрали (своя дія): хто відкрив, той і закриває. */
    private final Runnable gone;
    /** Збоку від великого скріна в переглядачі: сам скрін тут не потрібен. Отримує нік, чию сторінку відкрити. */
    private final java.util.function.Consumer<String> side;

    ShotPage(String sid, Runnable back, Runnable gone) {
        this(sid, back, gone, null);
    }

    ShotPage(String sid, Runnable back, Runnable gone, java.util.function.Consumer<String> side) {
        super(new BorderLayout());
        this.sid = sid;
        this.gone = gone;
        this.side = side;
        setOpaque(false);
        if (back != null) {
            JPanel head = new JPanel(new BorderLayout());
            head.setOpaque(false);
            head.setBorder(new EmptyBorder(0, 8, 6, 12));
            JButton b = CommunityDock.flat(new JButton(tr("community.back"), new FunIcon(FunIcon.Kind.BACK, 20)));
            b.setMargin(new Insets(4, 6, 4, 8));
            b.addActionListener(e -> back.run());
            head.add(b, BorderLayout.WEST);
            add(head, BorderLayout.NORTH);
        }
        body.show(Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
        add(DockView.scroll(body), BorderLayout.CENTER);
        input = new ChatInput(tr("community.hub.commentHint"), Shots.COMMENT, this::send);
        sayRow.setOpaque(false);
        sayRow.add(input, BorderLayout.CENTER);
        JPanel low = new JPanel(new BorderLayout());
        low.setOpaque(false);
        low.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("community.send"), null, this::send), BorderLayout.SOUTH);
        sayRow.add(low, BorderLayout.EAST);
        closed.setForeground(LookTheme.palette().text3);
        south.setOpaque(false);
        south.setBorder(new EmptyBorder(8, 12, 12, 20));
        south.setVisible(false);
        add(south, BorderLayout.SOUTH);
        if (side == null) addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                if (info != null && getWidth() > 0 && tight != getWidth() < TIGHT) build();
            }
        });
    }

    String sid() {
        return sid;
    }

    /** 21.12.2026: клік по тегу скріна (у «Скріншотах спільноти» показує всі з цим тегом); без нього теги лише видно. */
    private java.util.function.Consumer<String> onTag;

    void onTag(java.util.function.Consumer<String> c) {
        onTag = c;
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Shots.listen(sync);
    }

    @Override
    public void removeNotify() {
        Shots.unlisten(sync);
        super.removeNotify();
    }

    private Window window() {
        return SwingUtilities.getWindowAncestor(this);
    }

    /** 28.12.2026: коли завантажиться, показати останній коментар. */
    void end() {
        toEnd = true;
        load();
    }

    void load() {
        if (busy) return;
        busy = true;
        CommunityDock.background(() -> {
            try {
                Shots.loadLiked();
            } catch (Exception e) {
                // без «що я лайкнув» серце просто порожнє
            }
            return Shots.info(sid);
        }, i -> {
            busy = false;
            if (again) {
                again = false;
                load();
                return;
            }
            info = i;
            HubView.VIEWS.put("s:" + sid, i.shot.views); // 22.12.2026: сервер щойно зарахував перегляд
            List<String> said = com.gummer.launcher.look.Say.titles(i.shot.utags.toArray(new String[0]));
            if (!i.shot.by.mine()) said.addAll(com.gummer.launcher.look.Say.titles(i.shot.pack));
            for (Hub.Comment c : i.comments) if (!c.by.mine()) said.add(c.text);
            com.gummer.launcher.look.Say.once(said, () -> {
                if (info != i) return;
                build();
                if (toEnd) {
                    toEnd = false;
                    DockUi.toEnd(body);
                }
            });
        }, ex -> {
            busy = false;
            if (info == null) {
                body.show(Collections.singletonList(DockFlow.full(DockView.empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex), null))));
                body.revalidate();
                body.repaint();
            }
        });
    }

    void rewidth() {
        body.revalidate();
    }

    /** Серце і число коментарів зі спільного стану (лайкнули в профілі чи в стрічці). */
    private void likes() {
        if (info == null) return;
        if (heart != null) heart.set(Shots.liked(sid), Shots.likes(sid, info.shot.likes));
        if (stars != null) stars.set(Shots.rating(sid, info.shot.rating, info.shot.votes));
        if (header != null) header.set(tr("community.hub.comments", Shots.comments(sid, info.comments.size())));
    }

    /** null: можна писати; інакше чому ні (як стіна власника скріна). */
    private String block() {
        String nick = info.shot.by.nick;
        ServerAccount.Login me = ServerAccount.saved();
        if (me != null && me.nick.equalsIgnoreCase(nick)) return null;
        if (Profile.WALL_OFF.equals(info.wallMode)) return tr("community.shots.closed");
        if (Profile.WALL_FRIENDS.equals(info.wallMode) && CommunityDock.relation(Friends.state(), nick) != CommunityDock.Rel.FRIEND) {
            return tr("community.shots.friendsOnly");
        }
        return null;
    }

    private static final int TIGHT = 500;
    private boolean tight;

    private void build() {
        final Shots.Shot s = info.shot;
        LookTheme.Palette p = LookTheme.palette();
        List<Component> rows = new ArrayList<Component>();
        if (side == null) rows.add(new Big());

        // 23.12.2026: у вікні скріна і вузькій панелі нік обривався до «Va...»: серце і зірки там окремим рядком нижче
        tight = side != null || getWidth() > 0 && getWidth() < TIGHT;
        JPanel by = new JPanel(tight ? Mig.of("insets 0, gap 8 0, fillx", "[][0:0:,grow,fill][pref!]", "[]0[]")
                : Mig.of("insets 0, gap 8 0, fillx", "[][0:0:,grow,fill][pref!][pref!][pref!]", "[]0[]"));
        by.setOpaque(false);
        AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(s.by.nick, 32, null, false, s.by.uuid, s.by.avatar), null);
        by.add(face, "spany 2");
        JPanel nick = new JPanel(new NameFlow());
        nick.setOpaque(false);
        nick.add(DockUi.plain(s.by.nick, 13.5f, true, ProfileBadges.nickColor(s.by.badges, p.text)));
        ProfileBadges.addIcons(nick, s.by.badges, 14);
        by.add(nick, "wmin 0");
        heart = new FeedView.HeartButton(Shots.liked(sid), Shots.likes(sid, s.likes), on -> CommunityDock.background(() -> Shots.like(sid, on),
                n -> likes(), ex -> {
                    likes();
                    CommunityDock.toastError(ex);
                }));
        if (!tight) by.add(heart, "spany 2, h 36!");
        stars = new FeedView.StarsBar(Shots.rating(sid, s.rating, s.votes), !s.by.mine(), n -> CommunityDock.background(() -> Shots.rate(sid, n),
                r -> likes(), ex -> {
                    likes();
                    CommunityDock.toastError(ex);
                }));
        if (!tight) by.add(stars, "spany 2, h 36!");
        final DockUi.Round dots = new DockUi.Round(new FunIcon(FunIcon.Kind.WRENCH, 18), 34, null, tr("community.hub.moreTip"), null, () -> {
        });
        dots.addActionListener(e -> menu(dots));
        by.add(dots, "spany 2, wrap");
        String when = tr("community.shots.date", CommunityDock.time(s.at)) + (s.pack.isEmpty() ? "" : "  •  " + com.gummer.launcher.look.Say.title(s.pack, s.by.mine())) + (s.mc.isEmpty() ? "" : "  •  Minecraft " + s.mc);
        by.add(HubView.withViews(DockUi.plain(when, 11.5f, false, p.text3), HubView.shotViews(sid, s.views)), "wmin 0");
        MouseAdapter profile = new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                player(s.by.nick);
            }
        };
        face.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        nick.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        face.addMouseListener(profile);
        nick.addMouseListener(profile);
        rows.add(by);
        if (tight) {
            JPanel votes = new JPanel(Mig.of("insets 0, gap 8 0", "[pref!][pref!]", "[]"));
            votes.setOpaque(false);
            votes.add(heart, "h 36!");
            votes.add(stars, "h 36!");
            rows.add(votes);
        }
        if (!s.utags.isEmpty()) rows.add(HubFilters.tagRow(s.utags, onTag));

        header = new Text(tr("community.hub.comments", info.comments.size()), 14.5f, true, p.text);
        rows.add(header);
        if (info.comments.isEmpty()) rows.add(new Text(tr("community.hub.noComments"), 12.5f, false, p.text3));
        for (Hub.Comment c : info.comments) rows.add(new Said(c));
        body.show(rows);
        body.revalidate();
        body.repaint();

        south.removeAll();
        String why = block();
        if (why == null) {
            south.add(sayRow, BorderLayout.CENTER);
        } else {
            closed.setText(why);
            south.add(closed, BorderLayout.CENTER);
        }
        body.tail(south, true);
        south.revalidate();
        south.repaint();
        likes();
    }

    private void menu(Component at) {
        JPopupMenu m = DockUi.menu();
        final Shots.Shot s = info.shot;
        DockUi.item(m, FunIcon.Kind.SEND, tr("community.share.item"), () -> ShareCards.share(window(), "[gcshot:" + sid + "]"));
        if (s.by.mine()) {
            DockUi.item(m, FunIcon.Kind.PENCIL, tr("community.utag.edit"), () -> editTags(false));
            DockUi.item(m, FunIcon.Kind.TRASH, tr("profile.shot.remove"), () -> CommunityDock.background(() -> {
                Profile.unshare(sid);
                return null;
            }, r -> {
                if (gone != null) gone.run();
            }, CommunityDock::toastError));
        } else {
            DockUi.item(m, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> {
                if (!CommunityDock.needLogin()) return;
                final String why = CommunityDock.askReason(window(), tr("profile.reportShot", s.by.nick), null);
                if (why != null) reported(() -> Profile.reportShot(sid, why));
            });
            if (PlayerCard.isMod()) {
                JMenu mod = DockUi.submenu(m, FunIcon.Kind.SHIELD, tr("community.mod.section"));
                DockUi.item(mod, FunIcon.Kind.PENCIL, tr("community.hub.modEdit"), () -> editTags(true));
                // 22.12.2026: тут було «Сховати від усіх», хоча сервер стирав картинку і повернути її не можна
                DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.mod.removeShot"), () -> ModTools.remove(window(), "shot", sid, tr("community.mod.removeShot"),
                        tr("community.mod.removeShotAsk", s.by.nick), null, gone));
            }
        }
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    /**
     * 21.12.2026 (гаммер: «теги від самих гравців ... і для скріншотів», «дай можливість адмінам редагувати усе»): теги
     * скріна пише власник; модератор ще й модпак та версію гри, з яких скрін.
     */
    private void editTags(final boolean mod) {
        final Shots.Shot s = info.shot;
        JPanel c = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[400!]"));
        c.setOpaque(false);
        c.add(DockUi.plain(tr("community.utag.label"), 12.5f, true, LookTheme.palette().text2));
        final JTextField tags = HubFilters.tagField(s.utags, false);
        c.add(tags, "h 34!, growx");
        final JTextField pack = AccountUi.field(new JTextField(s.pack), tr("community.shots.packHint"));
        final JTextField mc = AccountUi.field(new JTextField(s.mc), "1.21.1");
        if (mod) {
            c.add(DockUi.plain(tr("community.shots.pack"), 12.5f, true, LookTheme.palette().text2), "gaptop 6");
            c.add(pack, "h 34!, growx");
            c.add(DockUi.plain(tr("community.shots.mc"), 12.5f, true, LookTheme.palette().text2), "gaptop 6");
            c.add(mc, "h 34!, growx");
        }
        SwingUtilities.invokeLater(tags::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(window(), c, tr(mod ? "community.hub.modEdit" : "community.utag.edit"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        final String t = HubFilters.tagValue(tags), p = mod ? pack.getText().trim() : null, v = mc.getText().trim();
        CommunityDock.background(() -> Shots.tags(sid, t, p, v), r -> {
            busy = false;
            load();
        }, CommunityDock::toastError);
    }

    /** 23.12.2026: своє повідомлення лишалось під нижнім краєм, видно було лише нове число. Після надсилання сторінка стає на нього. */
    private void sent() {
        toEnd = true;
        if (busy) again = true; // саме йде планове оновлення: воно ще без цього повідомлення
        else load();
    }

    private void send() {
        final String t = input.area.getText().trim();
        if (t.isEmpty() || sending || !CommunityDock.needLogin()) return;
        sending = true;
        CommunityDock.background(() -> {
            Shots.comment(sid, t);
            return null;
        }, r -> {
            sending = false;
            if (t.equals(input.area.getText().trim())) input.area.setText("");
            sent();
        }, ex -> {
            sending = false;
            CommunityDock.toastError(ex);
        });
    }

    private interface Act {
        void run() throws Exception;
    }

    private static void reported(final Act work) {
        CommunityDock.background(() -> {
            work.run();
            return null;
        }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
    }

    /** Скрін на всю ширину; клік відкриває його на весь екран. */
    private final class Big extends JComponent implements DockFlow.Tall {
        Big() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) ScreenshotViewer.shared(window(), Collections.singletonList(sid), 0, gone);
                }
            });
        }

        @Override
        public int heightFor(int w) {
            return Math.min(w * 9 / 16, 460);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            BufferedImage full = Pics.get(sid, false, this), src = full != null ? full : Pics.get(sid, true, this);
            if (src == null) { // ще вантажиться: фотоапарат, а не коробка збірки
                g.setColor(new Color(0, 0, 0, 60));
                g.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 18, 18));
                Icon i = new FunIcon(FunIcon.Kind.CAMERA, 52);
                i.paintIcon(this, g, (w - i.getIconWidth()) / 2, (h - i.getIconHeight()) / 2);
            } else {
                DevicePixels.draw(g, HubView.Round.of(src, w, h, 18, DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, w, h);
            }
            g.dispose();
        }
    }

    private void player(String nick) {
        if (side != null) side.accept(nick);
        else PlayerCard.open(window(), nick);
    }

    /** Коментар: кошик (свій, під своїм скріном, модератор) або прапорець для скарги. */
    private final class Said extends JPanel implements DockFlow.Tall {
        private final javax.swing.text.JTextComponent text;

        Said(final Hub.Comment c) {
            super(Mig.of("insets 8 10 8 10, gap 8 1, fillx", "[][0:0:,grow,fill][pref!]", "[]1[]"));
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(c.by.nick, 28, null, false, c.by.uuid, c.by.avatar), () -> player(c.by.nick));
            add(face, "spany 2, aligny top, " + face.at());
            JPanel nick = new JPanel(new NameFlow());
            nick.setOpaque(false);
            nick.add(DockUi.plain(c.by.nick, 12.5f, true, ProfileBadges.nickColor(c.by.badges, p.text)));
            ProfileBadges.addIcons(nick, c.by.badges, 13);
            nick.add(Box.createHorizontalStrut(8));
            nick.add(CommunityDock.agoLabel("", c.at, 11.5f));
            add(nick, "wmin 0");
            final boolean own = c.by.mine() || info.shot.by.mine() || PlayerCard.isMod();
            JButton b = CommunityDock.flat(new JButton(new FunIcon(own ? FunIcon.Kind.TRASH : FunIcon.Kind.FLAG, 15)));
            b.setMargin(new Insets(0, 2, 0, 2));
            b.setToolTipText(tr(own ? "community.hub.commentDelete" : "community.menu.report"));
            b.addActionListener(e -> {
                if (!CommunityDock.needLogin()) return;
                if (own) {
                    if (JOptionPane.showConfirmDialog(window(), tr("community.hub.commentDeleteAsk"), tr("community.hub.commentDelete"),
                            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
                    CommunityDock.background(() -> {
                        Shots.commentDelete(sid, c.cid);
                        return null;
                    }, r -> load(), CommunityDock::toastError);
                } else {
                    final String why = CommunityDock.askReason(window(), tr("community.report.titleMsg", c.by.nick), "«" + c.text + "»");
                    if (why != null) reported(() -> Shots.reportComment(c.cid, why));
                }
            });
            add(b, "wrap");
            String post = com.gummer.launcher.manage.DescTranslate.POST; // 25.12.2026: чуже мовою лаунчера
            text = Selections.clearable(KidUi.words(c.by.mine() ? c.text : com.gummer.launcher.look.Say.now(c.text, post), 13f));
            add(text, "spanx 2, wmin 0, wrap");
            JPanel auto = c.by.mine() ? null : com.gummer.launcher.look.Say.note(post, ShotPage.this::build, c.text);
            if (auto != null) add(auto, "skip 1, spanx 2, wmin 0");
        }

        @Override
        public int heightFor(int w) {
            return DockView.wrapped(this, text, w - 20 - 28 - 8);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(DockUi.alpha(Color.WHITE, 14));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
            g.dispose();
        }
    }

    /** Текст на всю ширину з переносом. */
    private static final class Text extends JPanel implements DockFlow.Tall {
        private final JTextArea t;

        Text(String s, float size, boolean bold, Color fg) {
            super(new BorderLayout());
            setOpaque(false);
            // 23.12.2026: назви, описи і коментарі гравців: KidUi.text вирізав з них емодзі і все в <дужках>
            t = KidUi.said(s, size, false);
            if (bold) t.setFont(Fonts.derive(t.getFont(), Font.BOLD));
            t.setForeground(fg);
            add(t);
        }

        void set(String s) {
            if (!s.equals(t.getText())) t.setText(s);
        }

        @Override
        public int heightFor(int w) {
            return DockView.wrapped(this, t, w);
        }
    }

    /** Скріни гравців: у пам'яті лише останні, вантажаться у два потоки, готова картинка сама перемальовує, хто чекав. */
    static final class Pics {
        private static final Map<String, BufferedImage> READY = new LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
                return size() > 60;
            }
        };
        private static final Map<String, List<Component>> WAIT = new java.util.HashMap<String, List<Component>>();
        private static final Map<String, Long> FAILED = new java.util.HashMap<String, Long>();
        private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "community-shots");
            t.setDaemon(true);
            return t;
        });

        /** Потік Swing. null: ще немає, {@code who} перемалюється, коли буде. */
        static BufferedImage get(final String sid, final boolean thumb, Component who) {
            final String key = sid + (thumb ? "t" : "");
            BufferedImage have = READY.get(key);
            if (have != null) return have;
            Long bad = FAILED.get(key);
            if (bad != null && System.currentTimeMillis() - bad < 30_000) return null;
            Loads.pending(() -> !WAIT.containsKey(key));
            List<Component> w = WAIT.get(key);
            if (w != null) {
                if (!w.contains(who)) w.add(who);
                return null;
            }
            w = new ArrayList<Component>();
            w.add(who);
            WAIT.put(key, w);
            POOL.execute(() -> {
                BufferedImage img = null;
                try {
                    img = LookPack.picture(Profile.image(sid, thumb));
                } catch (Exception e) {
                    // прибрали чи немає мережі: лишиться значок
                }
                final BufferedImage got = img;
                SwingUtilities.invokeLater(() -> {
                    if (got != null) READY.put(key, got);
                    else FAILED.put(key, System.currentTimeMillis());
                    List<Component> all = WAIT.remove(key);
                    if (all != null) for (Component c : all) c.repaint();
                });
            });
            return null;
        }
    }
}
