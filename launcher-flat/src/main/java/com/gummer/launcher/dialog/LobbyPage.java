/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «Збірки повинні мати свою "сторінку", якщо гравці захочуть запитати хоста коли він планує зайти»):
 * сторінка одного світу. Чий він, чи відкритий зараз, коли відкриється, «Зайти» чи «Попросити відкрити», запитання і
 * відповіді. Господар тут само пише кілька слів про світ, каже, коли відкриє, і бачить, хто заходив.
 */
final class LobbyPage extends JPanel {
    final String id;
    private final Runnable gone;
    private final DockFlow body = new DockFlow(100000, 10, 12); // один стовпець
    private final JPanel south = new JPanel(new BorderLayout());
    private final ChatInput input;
    private Lobby.Page page;
    private String shown;
    private boolean busy, sending, again, toEnd;
    private final Timer tick = new Timer(15_000, e -> load());

    LobbyPage(String id, Runnable gone) {
        super(new BorderLayout());
        this.id = id;
        this.gone = gone;
        setOpaque(false);
        body.show(Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
        add(DockView.scroll(body), BorderLayout.CENTER);
        input = new ChatInput(tr("community.lobby.askHint"), 500, this::send);
        south.setOpaque(false);
        south.setBorder(new EmptyBorder(6, 10, 10, 10));
        south.add(input);
        JPanel low = new JPanel(new BorderLayout());
        low.setOpaque(false);
        low.setBorder(new EmptyBorder(0, 6, 0, 0));
        low.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("community.send"), null, this::send), BorderLayout.SOUTH);
        south.add(low, BorderLayout.EAST);
        south.setVisible(false);
        add(south, BorderLayout.SOUTH);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing()) tick.start();
            else tick.stop();
        });
    }

    private Window window() {
        return SwingUtilities.getWindowAncestor(this);
    }

    /** 28.12.2026: коли завантажиться, показати кінець розмови. */
    void end() {
        toEnd = true;
        load();
    }

    void load() {
        if (busy) return;
        busy = true;
        CommunityDock.background(() -> Lobby.page(id), p -> {
            busy = false;
            if (again) {
                again = false;
                load();
                return;
            }
            page = p;
            build();
            if (toEnd) {
                toEnd = false;
                DockUi.toEnd(body);
            }
        }, ex -> {
            busy = false;
            if (page != null && !(ex instanceof com.gummer.launcher.account.ServerAccount.AccountException)) return; // мережа блимнула: лишаємо, що було
            shown = null;
            body.tail(south, false);
            body.show(Collections.singletonList(DockFlow.full(DockView.empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex), null))));
            body.revalidate();
            body.repaint();
        });
    }

    // ------------------------------------------------------------------ вигляд

    /** 25.12.2026: чужі слова мовою лаунчера. */
    private static String say(Lobby.By by, String text) {
        return me(by) ? text : com.gummer.launcher.look.Say.now(text, com.gummer.launcher.manage.DescTranslate.POST);
    }

    private static boolean me(Lobby.By by) {
        return by.nick.equalsIgnoreCase(com.gummer.launcher.account.ServerAccount.savedNick());
    }

    /** Показати інакше те саме (оригінал чи переклад). */
    private void again() {
        shown = null;
        build();
    }

    private void build() {
        final Lobby.World w = page.world;
        List<String> foreign = new ArrayList<String>();
        if (!me(w.by)) {
            foreign.add(w.about);
            foreign.addAll(com.gummer.launcher.look.Say.titles(w.title, w.build));
        }
        for (Lobby.Said x : page.said) if (!me(x.by)) foreign.add(x.text);
        if (!com.gummer.launcher.look.Say.ready(foreign, com.gummer.launcher.manage.DescTranslate.POST, 3000, this::build)) return;
        Friends.State s = Friends.state();
        CommunityDock.Rel rel = CommunityDock.relation(s, w.by.nick);
        StringBuilder k = new StringBuilder(LobbyView.status(w)).append(w.title).append(w.pics).append(w.pack()).append(w.about).append(w.all).append(w.wanted).append(w.wants).append(w.visits).append(w.hidden).append(w.size).append(rel)
                .append(Friends.myWorld() != null).append('|');
        for (Lobby.Said x : page.said) k.append(x.cid).append(',');
        for (Lobby.Visitor v : page.visitors) k.append(v.by.nick).append(v.last).append(v.banned);
        if (k.toString().equals(shown)) return;
        shown = k.toString();

        // 23.12.2026: господар тут відповідає, а не питає
        input.area.getAccessibleContext().setAccessibleName(tr(w.mine ? "community.forum.replyHint" : "community.lobby.askHint"));
        input.repaint();
        LookTheme.Palette p = LookTheme.palette();
        List<Component> rows = new ArrayList<Component>();
        if (w.has(0)) rows.add(new LobbyPics.Cover(w));
        rows.add(top(w));
        if (!w.about.isEmpty()) rows.add(new Text(say(w.by, w.about), 13.5f, false, p.text, 2));
        JPanel auto = me(w.by) ? null : com.gummer.launcher.look.Say.noteTitled(this::again, w.title, w.about);
        if (auto != null) rows.add(auto);
        if (LobbyPics.any(w)) rows.add(new LobbyPics.Shots(w));
        rows.add(facts(w));
        rows.add(acts(w, rel));
        if (!w.mine && w.all && rel != CommunityDock.Rel.FRIEND) rows.add(new Text(tr("community.lobby.safe"), 12f, false, p.text3, 2));
        if (!page.visitors.isEmpty()) {
            rows.add(DockFlow.full(DockUi.section(tr("community.lobby.visitors"), page.visitors.size())));
            for (Lobby.Visitor v : page.visitors) rows.add(visitor(v));
        }
        rows.add(DockFlow.full(DockUi.section(tr("community.lobby.talk"), page.said.size())));
        if (page.said.isEmpty() && (w.mine || !w.live)) rows.add(new Text(tr(w.mine ? "community.lobby.talkEmptyMine" : "community.lobby.talkEmpty"), 12.5f, false, p.text3, 2));
        for (Lobby.Said x : page.said) rows.add(new Line(x));
        body.show(rows);
        body.revalidate();
        body.repaint();
        body.tail(south, true);
    }

    private JComponent top(final Lobby.World w) {
        LookTheme.Palette p = LookTheme.palette();
        JPanel t = new JPanel(Mig.of("insets 10 0 0 0, gap 12 0, fillx", "[][0:0:,grow,fill][pref!]", "[]1[]1[]"));
        t.setOpaque(false);
        AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(w.by.nick, 48, null, false, w.by.uuid, w.by.avatar), () -> PlayerCard.open(CommunityDock.mainWindow(), w.by.nick));
        t.add(face, "spany 3, " + face.at());
        t.add(DockUi.plain(LobbyView.name(w), 16.5f, true, p.text), "wmin 0");
        final JButton dots = new DockUi.Round(new DockUi.Dots3(), 34, null, tr("community.hub.moreTip"), null, () -> {
        });
        dots.addActionListener(e -> menu(w, dots));
        t.add(dots, "spany 3, wrap");
        JPanel by = new JPanel(new NameFlow());
        by.setOpaque(false);
        by.add(DockUi.plain(w.by.nick, 13f, true, ProfileBadges.nickColor(w.by.badges, p.text2)));
        ProfileBadges.addIcons(by, w.by.badges, 14);
        t.add(by, "wmin 0, wrap");
        t.add(AccountUi.status(LobbyView.status(w), w.live), "wmin 0");
        return t;
    }

    private JComponent facts(Lobby.World w) {
        StringBuilder sb = new StringBuilder(LobbyView.about(w));
        if (!w.build.equals(w.title)) sb.insert(0, com.gummer.launcher.look.Say.title(w.build, me(w.by)) + " · "); // лоббі має свою назву: яка це збірка
        if (w.size > 0) sb.append(" · ").append(tr("community.lobby.size", FriendInvite.mb(w.size)));
        sb.append(" · ").append(tr(w.all ? "community.lobby.modeAll" : "community.lobby.modeFriends"));
        if (w.visits > 0) sb.append(" · ").append(tr("community.lobby.visits", w.visits));
        if (w.wants > 0) sb.append(" · ").append(tr("community.lobby.wants", w.wants));
        if (w.hidden) sb.append(" · ").append(tr("community.lobby.hidden"));
        return new Text(sb.toString(), 12.5f, false, LookTheme.palette().text2, 2);
    }

    private JComponent acts(final Lobby.World w, CommunityDock.Rel rel) {
        if (w.mine) {
            JButton when = DockView.secondary(FunIcon.Kind.CLOCK, tr(w.next > System.currentTimeMillis() / 1000L ? "community.lobby.whenChange" : "community.lobby.when"), () -> when(w));
            JButton text = DockView.secondary(FunIcon.Kind.PENCIL, tr("community.lobby.edit"), () -> edit(w));
            JButton call = DockView.secondary(FunIcon.Kind.SEND, tr("community.lobby.call"), () -> share(w));
            if (w.live) return new AdaptRow(null, 36, call, text).even();
            JButton open = DockView.primary(FunIcon.Kind.GLOBE, tr("community.lobby.reopen"), () -> WorldWho.privacyDialog(this, LobbyForm.buildOf(w)));
            return new AdaptRow(null, 36, open, when, text).alone();
        }
        final JButton main;
        if (w.live) {
            main = DockView.primary(FunIcon.Kind.PLAY, tr(installed(w) != null || w.share.isEmpty() ? "community.lobby.join" : "community.lobby.install"), () -> {
            });
            main.addActionListener(e -> join(main, w));
        } else {
            main = w.wanted ? LookUi.secondary(new JButton(tr("community.lobby.wanted"))) : LookUi.primary(new JButton(tr("community.lobby.want")));
            KidUi.iconButton(main, w.wanted ? FunIcon.Kind.CHECK : FunIcon.Kind.HAND);
            main.setToolTipText(tr(w.wanted ? "community.lobby.wantedTip" : "community.lobby.wantTip"));
            main.addActionListener(e -> act(main, () -> {
                Lobby.want(id, !w.wanted);
                return null;
            }));
        }
        final JButton write;
        if (rel == CommunityDock.Rel.FRIEND) write = DockView.secondary(FunIcon.Kind.CHAT, tr("friends.msg.write"), () -> CommunityDock.openMail(w.by.nick));
        else {
            write = LookUi.secondary(new JButton(PlayerCard.friendLabel(rel)));
            KidUi.iconButton(write, FunIcon.Kind.FRIENDS);
            write.setEnabled(rel != CommunityDock.Rel.SENT);
            write.addActionListener(e -> act(write, () -> rel == CommunityDock.Rel.INCOMING ? Friends.act("answer", "nick", w.by.nick, "accept", "1") : Friends.act("add", "nick", w.by.nick)));
        }
        return new AdaptRow(null, 36, main, write).even();
    }

    /** Дія з кнопки: поки йде, вона сіра, далі сторінка свіжа. */
    private void act(final JButton b, java.util.concurrent.Callable<?> work) {
        if (!CommunityDock.needLogin()) return;
        b.setEnabled(false);
        CommunityDock.background(work, r -> {
            Friends.refreshNow();
            shown = null;
            load();
        }, ex -> {
            b.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    private void act(java.util.concurrent.Callable<?> work) {
        act(new JButton(), work);
    }

    private interface Work {
        void run() throws Exception;
    }

    private void set(final Work w) {
        act(() -> {
            w.run();
            return null;
        });
    }

    private void menu(final Lobby.World w, Component at) {
        JPopupMenu m = DockUi.menu();
        DockUi.item(m, FunIcon.Kind.VIEWS, tr("community.menu.card"), () -> PlayerCard.open(CommunityDock.mainWindow(), w.by.nick));
        DockUi.item(m, FunIcon.Kind.SEND, tr("community.share.item"), () -> share(w));
        if (w.mine) {
            if (w.live) DockUi.item(m, FunIcon.Kind.CLOCK, tr("community.lobby.when"), () -> when(w));
            if (w.all) DockUi.item(m, FunIcon.Kind.FRIENDS, tr("community.lobby.toFriends"), () -> set(() -> Lobby.set(id, "mode", "friends")));
            DockUi.separator(m);
            DockUi.item(m, FunIcon.Kind.TRASH, tr("community.lobby.delete"), () -> {
                if (JOptionPane.showConfirmDialog(window(), KidUi.dialogText(tr("community.lobby.deleteAsk"), 360), tr("community.lobby.delete"),
                        JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
                CommunityDock.background(() -> {
                    Lobby.delete(id);
                    return null;
                }, r -> gone.run(), CommunityDock::toastError);
            });
        } else {
            DockUi.item(m, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> report(0, tr("community.lobby.reportTitle", w.by.nick), w.about.isEmpty() ? null : "«" + w.about + "»"));
            if (PlayerCard.isMod()) {
                JMenu mod = DockUi.submenu(m, FunIcon.Kind.SHIELD, tr("community.mod.section"));
                DockUi.item(mod, FunIcon.Kind.EYE, tr(w.hidden ? "community.lobby.show" : "community.hub.hide"), () -> set(() -> Lobby.hide(id, !w.hidden)));
                DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.lobby.delete"), () -> ModTools.remove(window(), "lobby", id, tr("community.lobby.delete"),
                        tr("community.mod.removeLobbyAsk", w.by.nick), w.about, gone));
            }
        }
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    private void report(final long cid, String title, String quote) {
        if (!CommunityDock.needLogin()) return;
        final String why = CommunityDock.askReason(window(), title, quote);
        if (why == null) return;
        CommunityDock.background(() -> {
            Lobby.report(id, cid, why);
            return null;
        }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
    }

    // ------------------------------------------------------------------ господар

    private void edit(Lobby.World w) {
        LobbyForm.edit(this, w, () -> {
            busy = false;
            load();
        });
    }

    /** Позначка лоббі в повідомленні: лаунчер малює її карткою ({@link ShareCards}). */
    static String tag(String id) {
        return "[gclobby:" + id + "]";
    }

    private void share(Lobby.World w) {
        ShareCards.share(window(), tag(w.id), w.title);
    }

    /** Коли відкрию: день і година, як у «Вечорі гри». */
    private void when(Lobby.World w) {
        PartyView.DayHour pick = new PartyView.DayHour();
        boolean had = w.next > System.currentTimeMillis() / 1000L;
        Object[] options = had ? new Object[]{tr("community.lobby.whenOk"), tr("community.lobby.whenOff"), tr("button.cancel")} : new Object[]{tr("community.lobby.whenOk"), tr("button.cancel")};
        JPanel c = new JPanel(new BorderLayout(0, 8));
        c.setOpaque(false);
        c.add(KidUi.dialogText(tr("community.lobby.whenText"), 340), BorderLayout.NORTH);
        c.add(pick, BorderLayout.CENTER);
        LookUi.freeze(c);
        int r = JOptionPane.showOptionDialog(window(), c, tr("community.lobby.when"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (r == 0) set(() -> Lobby.set(id, "next", String.valueOf(pick.at())));
        else if (had && r == 1) set(() -> Lobby.set(id, "next", "0"));
    }

    private JComponent visitor(final Lobby.Visitor v) {
        LookTheme.Palette p = LookTheme.palette();
        JPanel r = new JPanel(Mig.of("insets 2 0 2 0, gap 10 0, fillx", "[][0:0:,grow,fill][pref!]", "[]0[]"));
        r.setOpaque(false);
        AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(v.by.nick, 30, null, false, v.by.uuid, v.by.avatar), () -> PlayerCard.open(CommunityDock.mainWindow(), v.by.nick));
        r.add(face, "spany 2, " + face.at());
        r.add(DockUi.plain(v.by.nick, 13f, true, ProfileBadges.nickColor(v.by.badges, p.text)), "wmin 0");
        final JButton b = LookUi.secondary(new JButton(tr(v.banned ? "community.lobby.unban" : "community.lobby.ban")));
        b.setToolTipText(tr(v.banned ? "community.lobby.unbanTip" : "community.lobby.banTip", v.by.nick));
        b.setFont(b.getFont().deriveFont(12f));
        b.setMargin(new Insets(3, 9, 3, 9));
        b.addActionListener(e -> act(b, () -> {
            Lobby.ban(v.by.nick, !v.banned);
            return null;
        }));
        r.add(b, "spany 2, wrap");
        r.add(DockUi.plain(tr(v.banned ? "community.lobby.banned" : "community.lobby.was", CommunityDock.time(v.last)), 12f, false, p.text3), "wmin 0");
        return r;
    }

    // ------------------------------------------------------------------ запитання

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
            Lobby.say(id, t);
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

    /** Запитання чи відповідь: кошик (своє, на сторінці свого світу, модератор) або прапорець для скарги. */
    private final class Line extends JPanel implements DockFlow.Tall {
        private final javax.swing.text.JTextComponent text;

        Line(final Lobby.Said c) {
            super(Mig.of("insets 8 10 8 10, gap 8 1, fillx", "[][0:0:,grow,fill][pref!]", "[]1[]"));
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(c.by.nick, 28, null, false, c.by.uuid, c.by.avatar), () -> PlayerCard.open(CommunityDock.mainWindow(), c.by.nick));
            add(face, "spany 2, aligny top, " + face.at());
            JPanel nick = new JPanel(new NameFlow());
            nick.setOpaque(false);
            nick.add(DockUi.plain(c.by.nick, 12.5f, true, ProfileBadges.nickColor(c.by.badges, p.text)));
            ProfileBadges.addIcons(nick, c.by.badges, 13);
            if (c.host) nick.add(DockUi.plain("  " + tr("community.lobby.host"), 11f, true, p.accentText));
            nick.add(CommunityDock.agoLabel("  ", c.at, 11.5f));
            add(nick, "wmin 0");
            final boolean own = page.world.mine || PlayerCard.isMod() || CommunityDock.relation(Friends.state(), c.by.nick) == CommunityDock.Rel.SELF;
            JButton b = CommunityDock.flat(new JButton(new FunIcon(own ? FunIcon.Kind.TRASH : FunIcon.Kind.FLAG, 15)));
            b.setMargin(new Insets(0, 2, 0, 2));
            b.setToolTipText(tr(own ? "community.menu.delete" : "community.menu.report"));
            b.addActionListener(e -> {
                if (own) {
                    if (JOptionPane.showConfirmDialog(window(), tr("community.lobby.unsayAsk"), tr("community.menu.delete"),
                            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) set(() -> Lobby.unsay(c.cid));
                } else report(c.cid, tr("community.report.titleMsg", c.by.nick), "«" + c.text + "»");
            });
            add(b, "wrap");
            text = Selections.clearable(KidUi.words(say(c.by, c.text), 13f));
            add(text, "spanx 2, wmin 0, wrap");
            JPanel auto = me(c.by) ? null : com.gummer.launcher.look.Say.note(com.gummer.launcher.manage.DescTranslate.POST, LobbyPage.this::again, c.text);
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
    static final class Text extends JPanel implements DockFlow.Tall {
        private final JTextArea t;
        private final int side;

        Text(String s, float size, boolean bold, Color fg, int side) {
            super(new BorderLayout());
            this.side = side;
            setOpaque(false);
            setBorder(new EmptyBorder(0, side, 0, side));
            // 23.12.2026: назви, описи і коментарі гравців: KidUi.text вирізав з них емодзі і все в <дужках>
            t = KidUi.said(s, size, false);
            if (bold) t.setFont(Fonts.derive(t.getFont(), Font.BOLD));
            t.setForeground(fg);
            add(t);
        }

        @Override
        public int heightFor(int w) {
            return DockView.wrapped(this, t, w - 2 * side);
        }
    }

    // ------------------------------------------------------------------ зайти

    /** Моя збірка, з якою можна зайти в цей світ, або null. */
    private static Instance installed(Lobby.World w) {
        return FriendInvite.installedFor(BuildShare.launcher, invite(w));
    }

    private static Friends.Invite invite(Lobby.World w) {
        return new Friends.Invite(w.share.isEmpty() ? w.id : w.share, w.by.nick, w.title, w.packId, w.mc, w.loader, 0, 0, "accepted", false, null);
    }

    /**
     * «Зайти»: адресу дає сервер саме зараз, збірка з модами господаря встановлюється, якщо її ще немає. Світ друга без
     * файлу збірки: проситись у гру, як і раніше, господар надішле збірку сам.
     */
    static void join(final JButton at, final Lobby.World w) {
        final Launcher l = BuildShare.launcher;
        if (l == null || !CommunityDock.needLogin()) return;
        final Window owner = SwingUtilities.getWindowAncestor(at);
        Instance have = installed(w);
        if (have != null) {
            enter(owner, at, w.id, have);
            return;
        }
        Friends.State s = Friends.state();
        Friends.Friend friend = null;
        if (s != null) for (Friends.Friend f : s.friends) if (f.nick.equalsIgnoreCase(w.by.nick)) friend = f;
        if (w.share.isEmpty()) {
            if (friend != null && friend.online && friend.playing != null && friend.playing.own()) FriendJoinFlow.ask(at, friend);
            else CommunityDock.openMail(w.by.nick);
            return;
        }
        final boolean stranger = friend == null;
        at.setEnabled(false);
        CommunityDock.background(() -> Community.shareInfo(w.share), i -> {
            at.setEnabled(true);
            FriendInvite.installShare(owner, l, i.toInvite(), null, stranger, in -> enter(owner, at, w.id, in));
        }, ex -> {
            at.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    private static void enter(final Window owner, final JButton at, final String id, final Instance in) {
        at.setEnabled(false);
        CommunityDock.background(() -> Lobby.join(id), address -> {
            at.setEnabled(true);
            FriendInvite.join(null, in, address);
        }, ex -> {
            at.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }
}
