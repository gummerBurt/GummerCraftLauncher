/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «Під "Приватне лоббі" додай "Публічні лоббі"»): відкриті світи. Спершу «Лоббі друзів», далі світи,
 * які господарі відкрили для всіх, і картки «Шукаю гравців». Поруч «Історія» відвіданих світів і мої світи. Клік по
 * світу відкриває його сторінку ({@link LobbyPage}).
 */
final class LobbyView extends DockView {
    private static final String OPEN = "open", PAST = "past", MINE = "mine";

    private final DockTabs tabs = new DockTabs(true, id -> {
        shown = null;
        failed = null;
        // 23.12.2026: порожня з минулого разу «Історія» встигала сказати «тут нічого немає», доки вантажилась нова
        // і «Мої лоббі»: перевірка «вантажили щойно» спільна на два списки, тож створене лоббі могло так і не з'явитись
        if (PAST.equals(id) && this.past != null && this.past.isEmpty()) this.past = null;
        if (MINE.equals(id) && this.open != null && this.open.mine.isEmpty()) this.open = null;
        this.loadedAt = 0;
        load();
        build();
    });
    private final DockFlow list = new DockFlow(300, 8, 12);
    private final JPanel lists = new JPanel(new BorderLayout());
    private final LfgPanel lfg = new LfgPanel(true);
    private LobbyPage page;
    private Lobby.Lists open;
    private List<Lobby.World> past;
    private String shown, failed, key = "", who = "";
    private boolean active, busy;
    private long loadedAt;
    /** Світ закрили, відкрили, господар змінив час: список живий, поки він на екрані. */
    private final Timer tick = new Timer(20_000, e -> {
        if (page == null) load();
    });

    LobbyView() {
        setBorder(sheet());
        tabs.tab(OPEN, FunIcon.Kind.GLOBE, tr("community.lobby.tab.open")).tab(PAST, FunIcon.Kind.CLOCK, tr("community.lobby.tab.past")).tab(MINE, FunIcon.Kind.HOUSE, tr("community.lobby.tab.mine"));
        tabs.setBorder(new EmptyBorder(4, 8, 6, 8)); // 23.12.2026: картка під вкладкою стояла впритул
        tabs.select(OPEN);
        list.setBorder(new EmptyBorder(6, 0, 12, 0));
        lfg.setBorder(new EmptyBorder(8, 12, 0, 12));
        LfgPanel.listen(() -> {
            if (active) build();
        });
        lists.setOpaque(false);
        lists.add(tabs, BorderLayout.NORTH);
        lists.add(scroll(list), BorderLayout.CENTER);
        add(lists, BorderLayout.CENTER);
    }

    // ------------------------------------------------------------------ розділ

    /** Лічильник на смузі: запитання числом, прохання і відкриті світи, яких чекав, крапкою. */
    static int news() {
        Friends.State s = Friends.state();
        if (s == null || ServerAccount.saved() == null) return 0;
        if (!s.lobby.said.isEmpty()) return s.lobby.said.size();
        return s.lobby.wants.isEmpty() && s.lobby.ready.isEmpty() ? 0 : -1;
    }

    /** Сторінка світу {@code id} (сповіщення, вікно «Відкрити світ»). */
    static void openPage(String id) {
        openPage(id, false);
    }

    /** {@code said}: одразу на останньому запитанні чи відповіді. */
    static void openPage(String id, boolean said) {
        LobbyView v = (LobbyView) CommunityDock.openView(CommunityDock.Section.LOBBY);
        if (v == null || id == null || id.isEmpty()) return;
        v.page(id);
        if (said) v.page.end();
    }

    @Override
    boolean compactHead() {
        return true;
    }

    @Override
    boolean canBack() {
        return page != null;
    }

    @Override
    void goBack() {
        if (page == null) return;
        remove(page);
        page = null;
        add(lists, BorderLayout.CENTER);
        loadedAt = 0;
        load();
        headChanged.run();
        revalidate();
        repaint();
    }

    private void page(String id) {
        Toasts.visited("lobby:" + id);
        if (page != null) {
            if (page.id.equals(id)) {
                page.load();
                return;
            }
            remove(page);
        } else remove(lists);
        page = new LobbyPage(id, this::goBack);
        add(page, BorderLayout.CENTER);
        page.load();
        headChanged.run();
        revalidate();
        repaint();
    }

    @Override
    void opened() {
        active = true;
        tick.start();
        LfgPanel.load(20_000);
        if (page != null) page.load();
        refresh();
        boolean old = System.currentTimeMillis() - loadedAt > 30_000;
        load();
        if (old && busy && page == null && ready()) list.await(() -> !busy); // 23.12.2026: старий список не міняється на очах
    }

    private boolean warming;

    @Override
    void prewarm() {
        if (active || loadedAt > 0 || page != null) return;
        warming = true;
        refresh();
        load();
    }

    @Override
    void closed() {
        active = false;
        tick.stop();
    }

    @Override
    void rewidth() {
        if (page != null) page.revalidate();
    }

    @Override
    void refresh() {
        ServerAccount.Login l = ServerAccount.saved();
        String me = l == null ? "" : l.nick;
        if (!me.equalsIgnoreCase(who)) { // інший акаунт: чужих списків не показувати
            who = me;
            open = null;
            past = null;
            shown = null;
            loadedAt = 0;
            if (page != null) goBack();
        }
        Friends.State s = Friends.state();
        StringBuilder k = new StringBuilder();
        if (s != null) {
            for (Friends.Friend f : s.friends) if (f.world != null) k.append(f.nick).append(f.world.address).append('|');
            k.append(s.lobby.open).append(s.lobby.wants.size()).append('/').append(s.lobby.said.size()).append('/').append(s.lobby.ready.size());
        }
        if (!k.toString().equals(key)) { // друг відкрив чи закрив світ
            key = k.toString();
            loadedAt = 0;
            if (active && page != null) page.load();
            load();
        }
        build();
    }

    private void load() {
        if (!active && !warming || busy || ServerAccount.saved() == null || System.currentTimeMillis() - loadedAt < 3_000 && ready()) return;
        busy = true;
        final boolean history = PAST.equals(tabs.selected());
        final String me = who;
        CommunityDock.background(() -> history ? Lobby.history() : Lobby.list(), r -> {
            busy = false;
            if (!me.equals(who)) return;
            failed = null;
            loadedAt = System.currentTimeMillis();
            if (r instanceof Lobby.Lists) open = (Lobby.Lists) r;
            else {
                @SuppressWarnings("unchecked")
                List<Lobby.World> h = (List<Lobby.World>) r;
                past = h;
            }
            if (history != PAST.equals(tabs.selected())) load(); // поки вантажилось, вкладку змінили
            build();
            warming = false;
            if (!active) list.warm();
        }, ex -> {
            busy = warming = false;
            loadedAt = System.currentTimeMillis();
            if (!ready()) {
                failed = CommunityDock.errorText(ex);
                shown = null;
                build();
            }
        });
    }

    private boolean ready() {
        return PAST.equals(tabs.selected()) ? past != null : open != null;
    }

    // ------------------------------------------------------------------ списки

    private static String mark(List<Lobby.World> ws) {
        StringBuilder sb = new StringBuilder();
        for (Lobby.World w : ws) sb.append(w.id).append(w.pack()).append(w.live).append(w.all).append(w.closed).append(w.hidden).append(w.next).append(w.title).append(w.pics).append(w.wants).append(w.times).append(w.wanted).append(w.by.avatar)
                .append(status(w)).append('|');
        return sb.toString();
    }

    private void build() {
        if (page != null) return;
        String tab = tabs.selected();
        Friends.State s = Friends.state();
        boolean in = ServerAccount.saved() != null, has = ready();
        if (in && has) {
            List<String> said = new ArrayList<String>();
            for (Lobby.World w : PAST.equals(tab) ? past : MINE.equals(tab) ? open.mine : open.friends) if (!w.mine) said.addAll(com.gummer.launcher.look.Say.titles(w.title));
            if (!PAST.equals(tab) && !MINE.equals(tab)) for (Lobby.World w : open.all) if (!w.mine) said.addAll(com.gummer.launcher.look.Say.titles(w.title));
            if (!com.gummer.launcher.look.Say.ready(said, com.gummer.launcher.manage.DescTranslate.POST, 2500, this::build)) return;
        }
        long want = in && s != null ? Math.max(0, s.wantUntil - s.now) : 0;
        String k = !in ? "login" : tab + (has ? PAST.equals(tab) ? mark(past) : MINE.equals(tab) ? mark(open.mine) : mark(open.friends) + "/" + mark(open.all) : "wait" + failed) + (want + 59) / 60 + (Friends.myWorld() != null) + cards();
        if (k.equals(shown)) return;
        shown = k;
        tabs.setVisible(in);
        List<Component> rows = new ArrayList<Component>();
        if (!in) rows.add(DockFlow.full(login(FunIcon.Kind.GLOBE, tr("community.lobby.login"))));
        else if (!has) {
            rows.add(DockFlow.full(failed == null ? new DockUi.Dots(tr("community.loading")) : empty(FunIcon.Kind.CONFUSED, failed, secondary(null, tr("community.retry"), () -> {
                loadedAt = 0;
                failed = null;
                shown = null;
                load();
                build();
            }))));
        } else if (PAST.equals(tab)) {
            if (past.isEmpty()) rows.add(DockFlow.full(empty(FunIcon.Kind.CLOCK, tr("community.lobby.pastEmpty"), null)));
            for (Lobby.World w : past) rows.add(card(w));
        } else if (MINE.equals(tab)) {
            if (open.mine.isEmpty()) {
                rows.add(DockFlow.full(empty(FunIcon.Kind.DOOR, tr("community.lobby.mineEmpty"), primary(FunIcon.Kind.GLOBE, tr("myWorld.button"), () -> WorldWho.privacyDialog(this)))));
            }
            for (Lobby.World w : open.mine) rows.add(card(w));
        } else {
            rows.add(DockFlow.full(acts(want)));
            rows.add(DockFlow.full(DockUi.section(tr("community.lobby.friends"), open.friends.size())));
            if (open.friends.isEmpty()) rows.add(DockFlow.full(new LobbyPage.Text(tr("community.lobby.friendsEmpty"), 12.5f, false, LookTheme.palette().text3, 14)));
            for (Lobby.World w : open.friends) rows.add(card(w));
            rows.add(DockFlow.full(DockUi.section(tr("community.lobby.all"), open.all.size())));
            if (open.all.isEmpty()) rows.add(DockFlow.full(new LobbyPage.Text(tr("community.lobby.allEmpty"), 12.5f, false, LookTheme.palette().text3, 14)));
            for (Lobby.World w : open.all) rows.add(card(w));
            if (cards()) rows.add(DockFlow.full(lfg)); // порожнього заголовка не показувати: картку додає «Хочу грати разом»
        }
        list.show(rows);
        list.revalidate();
        list.repaint();
    }

    private Card card(final Lobby.World w) {
        return new Card(w, () -> page(w.id));
    }

    private static boolean cards() {
        return LfgPanel.count() > 0 || LfgPanel.mine() != null;
    }

    /** «Відкрити світ» і «Хочу грати разом». */
    private JComponent acts(long want) {
        boolean opened = Friends.myWorld() != null;
        JButton world = primary(opened ? FunIcon.Kind.CHECK : FunIcon.Kind.GLOBE, tr(opened ? "myWorld.buttonOpen" : "myWorld.button"), () -> WorldWho.privacyDialog(this));
        world.setToolTipText(tr("friends.privacy.tip"));
        final JButton play = LookUi.secondary(new JButton(want > 0 ? tr("friends.want.off", Math.max(1, (want + 59) / 60)) : tr("friends.want.on")));
        KidUi.iconButton(play, FunIcon.Kind.PARTY);
        if (want > 0) play.setToolTipText(tr("friends.want.offTip"));
        play.addActionListener(e -> {
            if (want > 0) {
                want(play, "0");
                return;
            }
            JPopupMenu m = DockUi.menu();
            DockUi.item(m, FunIcon.Kind.FRIENDS, tr("community.lobby.wantFriends"), () -> want(play, "60"));
            DockUi.item(m, FunIcon.Kind.GLOBE, tr("community.lobby.wantAll"), () -> LfgPanel.create(window()));
            DockUi.showInside(m, play, 0, play.getHeight() + 2);
        });
        for (JButton b : new JButton[]{world, play}) {
            b.setFont(b.getFont().deriveFont(12.5f));
            b.setMargin(new Insets(4, 8, 4, 8));
        }
        return new PeopleView.Acts(new AdaptRow(null, 34, world, play).even());
    }

    private static void want(final JButton b, final String minutes) {
        b.setEnabled(false);
        CommunityDock.background(() -> Friends.act("want", "minutes", minutes, "where", ""), r -> {
        }, ex -> {
            b.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    // ------------------------------------------------------------------ світ

    /** «Відкрито», «Відкриється сьогодні о 19:00» або «Відкривали 2 год тому». */
    static String status(Lobby.World w) {
        long now = System.currentTimeMillis() / 1000L;
        if (w.closed) return tr("community.lobby.st.gone");
        if (w.live) return tr("community.lobby.st.open");
        if (w.next > now - 1800) return tr("community.lobby.st.next", low(PartyView.day(w.next)));
        if (w.opened == 0) return tr("community.lobby.st.never"); // сторінку створено, світ ще не відкривали
        return tr("community.lobby.st.was", FriendsPanel.ago(Math.max(0, now - w.opened)));
    }

    /** «Сьогодні о 19:00» посеред речення. */
    private static String low(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + s.substring(1);
    }

    /** Назва лоббі для показу. */
    static String name(Lobby.World w) {
        return w.title.isEmpty() ? "Minecraft" : com.gummer.launcher.look.Say.title(w.title, w.mine);
    }

    static String about(Lobby.World w) {
        StringBuilder sb = new StringBuilder(w.mc.isEmpty() ? "Minecraft" : "Minecraft " + w.mc);
        if (!w.loader.isEmpty()) sb.append(" · ").append(BuildShare.cap(w.loader));
        return sb.toString();
    }

    /** Картка лоббі; у «Головній» та сама, {@code open} відкриває сторінку. */
    static final class Card extends DockUi.Box {
        private final Lobby.World w;

        Card(final Lobby.World w, final Runnable open) {
            super(new BorderLayout(), DockUi.alpha(Color.WHITE, 16), 18, null);
            this.w = w;
            LookTheme.Palette p = LookTheme.palette();
            final Runnable go = w.closed ? () -> PlayerCard.open(CommunityDock.mainWindow(), w.by.nick) : open;
            DockUi.Row r = new DockUi.Row(Mig.of("insets 10 14 10 12, gap 12 0, fillx, hidemode 3", "[][0:0:,grow,fill][]", "[]1[]1[]"), go);
            AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(w.by.nick, 40, null, false, w.by.uuid, w.by.avatar), () -> PlayerCard.open(CommunityDock.mainWindow(), w.by.nick));
            r.add(face, "spany 3, " + face.at());
            r.add(DockUi.plain(name(w), 14f, true, p.text), "wmin 0");
            JButton b = null;
            if (w.live && !w.mine && !w.closed) {
                b = LookUi.primary(new JButton(tr("community.lobby.join")));
                final JButton at = b;
                b.addActionListener(e -> LobbyPage.join(at, w));
                b.setFont(b.getFont().deriveFont(12f));
                b.setMargin(new Insets(4, 10, 4, 10));
            }
            r.add(b != null ? b : DockUi.plain("›", 18f, false, p.text3), "spany 3, wrap");
            JPanel by = new JPanel(new NameFlow());
            by.setOpaque(false);
            by.add(DockUi.plain(w.mine ? tr(w.all ? "community.lobby.modeAll" : "community.lobby.modeFriends") : w.by.nick, 12.5f, true, w.mine ? p.text2 : ProfileBadges.nickColor(w.by.badges, p.text2)));
            if (!w.mine) ProfileBadges.addIcons(by, w.by.badges, 13);
            by.add(NameFlow.first(DockUi.plain("  " + about(w), 12f, false, p.text3)));
            r.add(by, "wmin 0, wrap");
            // прохання першим: у кінці рядка його ніхто не бачив, він там обрізається
            StringBuilder st = new StringBuilder(status(w));
            if (w.mine && w.wants > 0 && !w.live) {
                String ask = tr("community.lobby.wants", w.wants);
                st = new StringBuilder(ask.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + ask.substring(1));
            }
            if (w.hidden) st.append(" · ").append(tr("community.lobby.hidden"));
            r.add(AccountUi.status(st.toString(), w.live && !w.closed), "wmin 0");
            r.setToolTipText(name(w) + ", " + st);
            add(r);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            boolean own = LobbyPics.paintCard(g, w, this, 18);
            g.dispose();
            if (!own) super.paintComponent(g0);
        }
    }
}
