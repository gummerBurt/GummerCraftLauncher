/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Find;
import com.gummer.launcher.account.Forum;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.BuildDoctor;
import com.gummer.launcher.manage.BuildFolders;
import com.gummer.launcher.manage.UpdateBadges;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.PlayTime;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «головну - спробуй додати, гляну»): перший розділ спільноти, усе живе з інших розділів на одному
 * екрані: останні збірки, друзі онлайн, відкриті лоббі, хто шукає компанію, нове у «Спільноті», новини. Порожніх блоків
 * немає; «Показати все» веде у свій розділ.
 *
 * <p>Того ж дня (гаммер: «Головна це класно, але розшир функціонал ... фактично порожня»): вгорі привітання і швидкі
 * кнопки, далі що можна оновити чи полагодити у збірках, свої скріншоти, інтерфейси і обговорення, а в самому низу
 * останній чейнджлог лаунчера. Клік по збірці відкриває її в головному вікні.</p>
 *
 * <p>22.12.2026, вечір (гаммер: «UI/UX головної треба переробити. Він дивний і не юзерфрендлі»): вісім однакових сіток
 * карток підряд замінено на порядок за важливістю. Одна велика картка «Продовжити гру» з картинкою збірки ({@link Hero}),
 * під нею ще три недавні і «Нова збірка»; оновлення та проблеми одним рядком, список за кліком; друзі рядками, де
 * влазить статус; усе зі «Спільноти» в одному блоці з вкладками.</p>
 */
final class HomeView extends DockView {
    private static final int BUILDS = 4, FRIENDS = 4, LOBBIES = 4, TALKS = 3, SHOTS = 12, FRESH = 3, SIDE = 14;
    private static final long FRESH_MS = 60_000;
    private final DockFlow list = new DockFlow(340, 10, SIDE);
    private final LfgPanel lfg = new LfgPanel(true);
    private List<Lobby.World> lobbies = Collections.emptyList();
    private List<Hub.Item> pubs = Collections.emptyList();
    private List<Hub.Item> looks = Collections.emptyList(), schems = Collections.emptyList(), skins = Collections.emptyList();
    private List<Forum.Topic> news = Collections.emptyList(), talks = Collections.emptyList();
    private List<File> shots = Collections.emptyList();
    /** Список збірок, яким є що оновити чи полагодити, розгорнуто. */
    private boolean careOpen;
    private static final String TALK = "talk", NEW = "news";
    /** Вкладка блоку «Нове у спільноті». */
    private static String tab = Hub.BUILD;
    /** Останній розділ чейнджлогу; читається раз. */
    private static WhatsNew.Entry fresh;
    private boolean active;
    private int waiting;
    private long loadedAt;
    private String shown, who = "";

    HomeView() {
        setBorder(sheet());
        list.setBorder(new EmptyBorder(6, 0, 14, 0));
        lfg.setBorder(new EmptyBorder(10, 14, 6, 14));
        LfgPanel.listen(() -> {
            if (active) build();
        });
        RunningGame.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (active) build(); // гра закрилась: зіграний час і порядок збірок інші
        }));
        add(scroll(list), BorderLayout.CENTER);
    }

    @Override
    boolean compactHead() {
        return true;
    }

    @Override
    void opened() {
        active = true;
        refresh();
        build();
    }

    @Override
    void closed() {
        active = false;
    }

    /** 23.12.2026: усе для домашнього екрана читається наперед, і сам він збирається, поки його не видно. */
    @Override
    void prewarm() {
        if (active || waiting > 0 || loadedAt > 0) return;
        ServerAccount.Login l = ServerAccount.saved();
        who = l == null ? "" : l.nick;
        load();
    }

    @Override
    void refresh() {
        if (!active) return;
        ServerAccount.Login l = ServerAccount.saved();
        String me = l == null ? "" : l.nick;
        if (!me.equals(who)) {
            who = me;
            loadedAt = 0;
        }
        if (waiting == 0 && System.currentTimeMillis() - loadedAt > FRESH_MS) load();
        build();
    }

    // ------------------------------------------------------------------ дані

    private void load() {
        if (loadedAt == 0) {
            shown = null;
            list.show(Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
        }
        LfgPanel.load(20_000);
        waiting = 8;
        CommunityDock.background(() -> who.isEmpty() ? null : Lobby.list(), l -> {
            List<Lobby.World> live = new ArrayList<Lobby.World>();
            if (l != null) {
                for (Lobby.World w : l.friends) if (w.live && !w.closed) live.add(w);
                for (Lobby.World w : l.all) if (w.live && !w.closed) live.add(w);
            }
            lobbies = live;
            came();
        }, ex -> came());
        CommunityDock.background(() -> Hub.list(Hub.BUILD, new Find(Find.NEW, "", Find.ANY, Collections.<String, String>emptyMap()), 0), p -> {
            pubs = p.items;
            came();
        }, ex -> came());
        CommunityDock.background(() -> Hub.list(Hub.SCHEM, new Find(Find.NEW, "", Find.ANY, Collections.<String, String>emptyMap()), 0), p -> {
            schems = p.items;
            came();
        }, ex -> came());
        CommunityDock.background(() -> Hub.list(Hub.SKIN, new Find(Find.NEW, "", Find.ANY, Collections.<String, String>emptyMap()), 0), p -> {
            skins = p.items;
            came();
        }, ex -> came());
        CommunityDock.background(() -> Hub.list(Hub.LOOK, new Find(Find.NEW, "", Find.ANY, Collections.<String, String>emptyMap()), 0), p -> {
            looks = p.items;
            came();
        }, ex -> came());
        CommunityDock.background(() -> Forum.list("all", "active", "", "", 0), p -> {
            talks = p.topics;
            came();
        }, ex -> came());
        final List<Instance> from = builds(12);
        CommunityDock.background(() -> {
            if (fresh == null) {
                List<WhatsNew.Entry> l = WhatsNew.read("en".equals(tr("whatsNew.part")));
                if (!l.isEmpty()) fresh = l.get(0);
            }
            return shots(from);
        }, l -> {
            shots = l;
            came();
        }, ex -> came());
        CommunityDock.background(() -> Forum.list(Forum.NEWS, "new", "", "", 0), p -> {
            news = p.topics;
            came();
        }, ex -> came());
    }

    /** Останні скріншоти з теки кожної з недавніх збірок, новий перший. Читає диск. */
    private static List<File> shots(List<Instance> from) {
        final java.util.Map<File, Long> at = new java.util.HashMap<File, Long>();
        for (Instance in : from) {
            List<File> l = SessionShots.list(in, 0);
            for (File f : l.subList(0, Math.min(SHOTS, l.size()))) at.put(f, f.lastModified());
        }
        List<File> out = new ArrayList<File>(at.keySet());
        out.sort((a, b) -> Long.compare(at.get(b), at.get(a)));
        return out.size() > SHOTS ? new ArrayList<File>(out.subList(0, SHOTS)) : out;
    }

    /** Одна з шести відповідей (чи помилка: без мережі залишаються збірки і друзі). */
    private void came() {
        if (--waiting > 0) return;
        waiting = 1; // 25.12.2026: ще назви мовою лаунчера, щоб не мінялись на очах
        List<String> said = HubView.names(pubs);
        said.addAll(HubView.names(looks));
        said.addAll(HubView.names(schems));
        said.addAll(HubView.names(skins));
        for (Lobby.World w : lobbies) if (!w.mine) said.addAll(com.gummer.launcher.look.Say.titles(w.title));
        for (Forum.Topic t : talks) if (!t.by.mine()) said.add(t.title);
        for (Forum.Topic t : news) if (!t.by.mine()) said.add(t.title);
        com.gummer.launcher.look.Say.once(said, this::loaded);
    }

    private void loaded() {
        waiting = 0;
        loadedAt = System.currentTimeMillis();
        boolean hidden = !active;
        active = true;
        build();
        if (hidden) {
            active = false;
            list.warm();
        }
    }

    /** Останні запущені збірки, без схованих; недавня перша. */
    private static List<Instance> builds(int max) {
        List<Instance> out = new ArrayList<Instance>();
        Launcher l = BuildShare.launcher;
        if (l != null) for (int i = 0; i < l.getInstances().size(); i++) {
            Instance in = l.getInstances().get(i);
            if (in.isInstalled() && in.getLastAccessed() != null && !BuildFolders.hidden(in)) out.add(in);
        }
        out.sort((a, b) -> b.getLastAccessed().compareTo(a.getLastAccessed()));
        return out.size() > max ? new ArrayList<Instance>(out.subList(0, max)) : out;
    }

    /** Збірки, де є що оновити чи полагодити; недавно запущені перші. */
    private static List<Instance> care() {
        List<Instance> out = new ArrayList<Instance>();
        for (Instance in : builds(Integer.MAX_VALUE)) {
            UpdateBadges.Info u = UpdateBadges.of(in);
            if (u != null && u.any() || BuildDoctor.Badges.of(in) > 0) out.add(in);
        }
        return out;
    }

    // ------------------------------------------------------------------ вигляд

    /** Для кого вже питали гардероб. */
    private String asked = "";

    /** 22.12.2026 (гаммер: «Кнопка "Прикраси" мала б бути в кількох місцях, але не нав'язливо»): рядок зі своєю аватаркою. */
    private final class Dress extends JPanel {
        Dress() {
            super(new BorderLayout());
            setOpaque(false);
            DockUi.Box b = box();
            DockUi.Row r = new DockUi.Row(Mig.of("insets 9 12 9 12, gap 11 0, fillx", "[][0:0:,grow,fill][]", ""), () -> Wardrobe.open(window()));
            com.gummer.launcher.account.Community.Player me = com.gummer.launcher.account.Community.known(who);
            r.setToolTipText(tr("cos.homeSub"));
            r.add(new JLabel(new AccountUi.Avatar(who, 36, null, false, me.uuid, me.avatar)), "spany 2");
            r.add(DockUi.plain(tr("cos.title"), 13.5f, true, LookTheme.palette().text), "wmin 0");
            JButton shop = KidUi.iconButton(LookUi.secondary(new JButton(tr("shop.title"))), FunIcon.Kind.SHOP); // 23.12.2026
            shop.addActionListener(e -> Shop.open(window()));
            // 23.12.2026: у найвужчій панелі «Прикраси» ставало «Прикр...»: там кнопка лише зі значком
            shop.setToolTipText(tr("shop.title"));
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    String t = getWidth() < 320 ? "" : tr("shop.title");
                    if (t.equals(shop.getText())) return;
                    shop.setText(t);
                    r.revalidate();
                }
            });
            r.add(shop, "spany 2, h 34!, wrap");
            r.add(DockUi.plain(tr("cos.homeSub"), 12f, false, LookTheme.palette().text2), "wmin 0");
            b.add(r);
            add(b);
        }
    }

    private void build() {
        if (!active || loadedAt == 0) return;
        pubs = HubView.left(pubs); // 22.12.2026: видалене щойно тут теж не показувати
        looks = HubView.left(looks);
        schems = HubView.left(schems);
        skins = HubView.left(skins);
        news = ForumView.left(news);
        talks = ForumView.left(talks);
        Friends.State s = who.isEmpty() ? null : Friends.state();
        List<Instance> mine = builds(BUILDS), care = care();
        List<RunningGame> games = RunningGame.list();
        RunningGame game = games.isEmpty() ? null : games.get(games.size() - 1);
        if (game != null && game.instance != null) { // у грі: велика картка саме про неї
            mine.remove(game.instance);
            mine.add(0, game.instance);
            if (mine.size() > BUILDS) mine.remove(BUILDS);
        }
        List<Friends.Friend> on = new ArrayList<Friends.Friend>();
        if (s != null) for (Friends.Friend f : s.friends) if (f.online) on.add(f);
        on.sort((a, b) -> Boolean.compare(b.playing != null, a.playing != null)); // хто грає, той вище

        final boolean dressing = !who.isEmpty() && com.gummer.launcher.account.Cosmetics.mineNow() != null;
        if (!who.isEmpty() && !dressing && !who.equals(asked)) { // сервер ще не казав, чи відкрито прикраси цьому гравцю
            asked = who;
            Wardrobe.whenOpen(this::build);
        }
        StringBuilder k = new StringBuilder(who).append(dressing).append(loadedAt).append(' ').append(pubs.size()).append(' ').append(looks.size()).append(' ').append(schems.size()).append(' ').append(skins.size())
                .append(' ').append(news.size()).append(' ').append(talks.size()).append(' ').append(game == null ? 0 : game.pid).append(LfgPanel.count()).append('|');
        com.gummer.launcher.account.Cosmetics.Goal goal = com.gummer.launcher.account.Cosmetics.goal();
        if (goal != null) k.append(goal.title).append(goal.have).append('/').append(goal.need).append('|');
        for (Instance i : mine) k.append(i.getName()).append(i.getPlaySeconds()).append(i.getLastAccessed() == null ? 0 : i.getLastAccessed().getTime()).append(',');
        final com.gummer.launcher.account.Cosmetics.Mine sale = Sale.on() ? com.gummer.launcher.account.Cosmetics.mineNow() : null; // 24.12.2026
        if (sale != null) k.append(sale.off).append('%').append(sale.offUntil).append('|');
        k.append(careOpen);
        final List<QuickAccess.Item> more = QuickAccess.more(builds(BUILDS));
        for (QuickAccess.Item i : more) k.append(i.icon).append(',');
        for (Instance i : care) {
            UpdateBadges.Info u = UpdateBadges.of(i);
            k.append(i.getName()).append(u == null ? "" : u.mods + "/" + u.pack).append(BuildDoctor.Badges.of(i)).append(',');
        }
        for (Friends.Friend f : on) k.append(f.nick).append(PeopleView.status(s, f)).append(f.unread).append(',');
        if (k.toString().equals(shown)) return;
        shown = k.toString();

        List<Component> rows = new ArrayList<Component>();
        if (sale != null) rows.add(wide(new Sale.Banner(sale, () -> Shop.open(window())), 4, 10));
        rows.add(DockFlow.full(new Hero(mine.isEmpty() ? null : mine.get(0), game)));
        if (!mine.isEmpty()) rows.add(DockFlow.full(new Recent(mine.subList(1, mine.size()))));
        // 25.12.2026 (гаммер: «одне місце, де дитина побачить все, що лаунчер вміє»)
        rows.add(DockFlow.full(new Head(tr("community.home.add"), null)));
        rows.add(DockFlow.full(new QuickAccess.Grid(QuickAccess.add(), true)));
        if (!more.isEmpty()) {
            rows.add(DockFlow.full(new Head(tr("community.home.more"), null)));
            rows.add(DockFlow.full(new QuickAccess.Grid(more, false)));
        }
        if (care.size() == 1) {
            rows.add(wide(new CareCard(care.get(0)), 12, 0));
        } else if (!care.isEmpty()) {
            rows.add(wide(careLine(care), 12, careOpen ? 10 : 0));
            if (careOpen) for (Instance i : care) rows.add(new CareCard(i));
        }
        if (who.isEmpty()) {
            rows.add(DockFlow.full(login(FunIcon.Kind.FRIENDS, tr("community.home.login"))));
        } else {
            rows.add(DockFlow.full(new Head(on.isEmpty() ? tr("community.sec.people.title") : tr("overlay.home.friends") + " · " + on.size(), CommunityDock.Section.PEOPLE)));
            if (on.isEmpty()) {
                JTextArea t = KidUi.text(tr("community.home.nobody"), 13f, true);
                rows.add(wide(t, -4, 10));
            }
            int n = Math.min(FRIENDS, on.size());
            for (Friends.Friend f : on.subList(0, n)) rows.add(DockFlow.roomy(friend(s, f), 460));
            rows.add(n % 2 == 1 ? acts() : wide(acts(), 0, 0)); // непарно: дії займають вільне місце поруч з останнім
            if (dressing) rows.add(wide(new Dress(), 8, 0));
        }
        if (!lobbies.isEmpty()) {
            rows.add(DockFlow.full(new Head(tr("community.home.lobbies"), CommunityDock.Section.LOBBY)));
            for (final Lobby.World w : lobbies.subList(0, Math.min(LOBBIES, lobbies.size()))) rows.add(new LobbyView.Card(w, () -> LobbyView.openPage(w.id)));
        }
        if (LfgPanel.count() > 0) rows.add(DockFlow.full(lfg));
        community(rows);
        if (!shots.isEmpty()) {
            rows.add(DockFlow.full(new Head(tr("community.home.shots"), null)));
            rows.add(DockFlow.full(new Shots(shots)));
        }
        if (goal != null) rows.add(DockFlow.full(Wardrobe.goal())); // спільна ціль, коли її увімкне сервер
        if (fresh != null) {
            rows.add(DockFlow.full(new Head(tr("community.home.fresh", fresh.title), tr("community.home.freshAll"), null,
                    HomeView::changes)));
            rows.add(DockFlow.full(new Fresh(fresh)));
        }
        list.show(rows);
        list.revalidate();
        list.repaint();
    }

    /** Картка на всю ширину з полями, як у сітки. */
    private static JComponent wide(JComponent c, int top, int bottom) {
        JPanel p = new Wide(c);
        p.setBorder(new EmptyBorder(Math.max(0, top), SIDE + (top < 0 ? 2 : 0), bottom, SIDE));
        return DockFlow.full(p);
    }

    private static final class Wide extends JPanel implements DockFlow.Tall {
        private final JComponent in;

        Wide(JComponent in) {
            super(new BorderLayout());
            this.in = in;
            setOpaque(false);
            add(in);
        }

        @Override
        public int heightFor(int w) {
            Insets i = getInsets();
            return in instanceof DockFlow.Tall ? i.top + i.bottom + ((DockFlow.Tall) in).heightFor(w - i.left - i.right) : getPreferredSize().height;
        }
    }

    /** Дві кнопки поруч на всю висоту рядка; не влазять (найвужча панель): одна під одною. */
    private static final class Two extends JPanel implements DockFlow.Tall {
        private static final int GAP = 8, H = 34;
        private final JComponent a, b;

        Two(JComponent a, JComponent b) {
            super(null);
            this.a = a;
            this.b = b;
            setOpaque(false);
            add(a);
            add(b);
        }

        private boolean side(int w) {
            return a.getPreferredSize().width + GAP + b.getPreferredSize().width <= w;
        }

        @Override
        public int heightFor(int w) {
            return side(w) ? H : 2 * H + GAP;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(getWidth() > 0 ? getWidth() : 400));
        }

        @Override
        public void doLayout() {
            int w = getWidth(), h = getHeight(), aw = a.getPreferredSize().width, bw = b.getPreferredSize().width;
            if (side(w)) { // зайве місце порівну: довша назва влазить
                int first = aw + (w - GAP - aw - bw) / 2;
                a.setBounds(0, 0, first, h);
                b.setBounds(first + GAP, 0, w - first - GAP, h);
            } else {
                a.setBounds(0, 0, w, (h - GAP) / 2);
                b.setBounds(0, (h + GAP) / 2, w, h - (h + GAP) / 2);
            }
        }
    }

    /** Збірки, інтерфейси, обговорення та новини в одному блоці: вкладка обирає, що показати. */
    private void community(List<Component> rows) {
        List<String> have = new ArrayList<String>();
        if (!pubs.isEmpty()) have.add(Hub.BUILD);
        if (!schems.isEmpty()) have.add(Hub.SCHEM);
        if (!skins.isEmpty()) have.add(Hub.SKIN);
        if (!looks.isEmpty()) have.add(Hub.LOOK);
        if (!talks.isEmpty()) have.add(TALK);
        if (!news.isEmpty()) have.add(NEW);
        if (have.isEmpty()) return;
        final String at = have.contains(tab) ? tab : have.get(0);
        rows.add(DockFlow.full(new Head(tr("community.feed.hub"), tr("community.hub.showAll"), null, () -> {
            String now = have.contains(tab) ? tab : at;
            if (now.equals(TALK) || now.equals(NEW)) CommunityDock.openSection(now.equals(TALK) ? CommunityDock.Section.FORUM : CommunityDock.Section.NEWS);
            else CommunityDock.openHub(now);
        })));
        final Same same = new Same();
        DockTabs t = new DockTabs(true, id -> {
            tab = id;
            same.pick(id); // без перебудови сторінки: міняється лише цей блок
        });
        for (String id : have) {
            t.tab(id, id.equals(TALK) ? FunIcon.Kind.CHAT : id.equals(NEW) ? FunIcon.Kind.STAR : HubView.icon(id),
                    tr(id.equals(Hub.SCHEM) ? "community.schem.tab" : id.equals(Hub.SKIN) ? "community.skin.tab" : id.equals(Hub.BUILD) ? "community.hub.builds" : id.equals(Hub.LOOK) ? "community.hub.looks" : id.equals(TALK) ? "community.sec.forum.title" : "community.home.news"));
        }
        t.select(at);
        rows.add(wide(t, -4, 10));
        for (String id : have) {
            if (!id.equals(TALK) && !id.equals(NEW)) {
                same.put(id, new Tiles(id.equals(Hub.BUILD) ? pubs : id.equals(Hub.SCHEM) ? schems : id.equals(Hub.SKIN) ? skins : looks));
                continue;
            }
            JPanel box = new JPanel(Mig.of("insets 0, gap 0 0, fillx, wrap 1", "[0:0:,grow,fill]", ""));
            box.setOpaque(false);
            List<Forum.Topic> l = id.equals(TALK) ? talks : news;
            for (Forum.Topic x : l.subList(0, Math.min(TALKS, l.size()))) box.add(topic(x));
            same.put(id, box);
        }
        same.pick(at);
        rows.add(DockFlow.full(same));
        JButton tour = CommunityDock.flat(new JButton(tr("tour.open"))); // 22.12.2026: знайомство з розділами ще раз
        tour.addActionListener(e -> SectionTour.open());
        JPanel mid = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        mid.setOpaque(false);
        mid.add(tour);
        rows.add(wide(mid, 6, 10));
    }

    /**
     * Вкладки одного блоку в одному місці: висота завжди за найвищою. 22.12.2026 (гаммер: «мають мати зарезервований той
     * самий розмір, бо коли переключаєшся між ними, стрибає екран»).
     */
    private static final class Same extends JPanel implements DockFlow.Tall {
        private final java.util.Map<String, JComponent> all = new java.util.LinkedHashMap<String, JComponent>();

        Same() {
            super(null);
            setOpaque(false);
        }

        void put(String id, JComponent c) {
            all.put(id, c);
            c.setVisible(false);
            add(c);
        }

        void pick(String id) {
            for (java.util.Map.Entry<String, JComponent> e : all.entrySet()) e.getValue().setVisible(e.getKey().equals(id));
            repaint();
        }

        private static int tall(JComponent c, int w) {
            return c instanceof DockFlow.Tall ? ((DockFlow.Tall) c).heightFor(w) : c.getPreferredSize().height;
        }

        @Override
        public int heightFor(int w) {
            int h = 0;
            for (JComponent c : all.values()) h = Math.max(h, tall(c, w));
            return h;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        public void doLayout() {
            for (JComponent c : all.values()) c.setBounds(0, 0, getWidth(), tall(c, getWidth()));
        }
    }

    /** «Оновлення для збірок: 4 · Збірки з проблемами: 1», клік розгортає список. */
    private JComponent careLine(List<Instance> care) {
        int bad = 0, up = 0;
        for (Instance in : care) {
            UpdateBadges.Info u = UpdateBadges.of(in);
            if (BuildDoctor.Badges.of(in) > 0) bad++;
            if (u != null && u.any()) up++;
        }
        LookTheme.Palette p = LookTheme.palette();
        List<String> what = new ArrayList<String>();
        if (up > 0) what.add(tr("community.home.careUpd", up));
        if (bad > 0) what.add(tr("community.home.careBad", bad));
        String text = String.join(" · ", what);
        DockUi.Box b = box();
        DockUi.Row r = new DockUi.Row(Mig.of("insets 11 12 11 12, gap 8 0, fillx", "[][0:0:,grow,fill][]", ""), () -> {
            careOpen = !careOpen;
            build();
        });
        r.setToolTipText(text);
        String rows = "spany " + what.size();
        r.add(new JLabel(new FunIcon(FunIcon.Kind.WRENCH, 24)), rows);
        r.add(DockUi.plain(what.get(0), 13.5f, true, p.text), "wmin 0");
        r.add(DockUi.plain(tr(careOpen ? "community.home.careHide" : "community.home.careShow"), 13f, false, p.accentText), rows + ", wrap");
        if (what.size() > 1) r.add(DockUi.plain(what.get(1), 12f, false, p.text2), "wmin 0");
        b.add(r);
        return b;
    }

    /** Назва блоку і «Показати все» праворуч, якщо в блоку є свій розділ. */
    private static final class Head extends JPanel {
        private JButton all;

        Head(String text, final CommunityDock.Section to) {
            this(text, to == null ? null : tr("community.hub.showAll"), to == null ? null : tr(to.key("title")), () -> CommunityDock.openSection(to));
        }

        /** {@code link} null: без посилання праворуч. */
        Head(String text, String link, String tip, final Runnable go) {
            super(new BorderLayout(8, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(16, 16, 8, 4));
            add(DockUi.plain(text, 15.5f, true, LookTheme.palette().text), BorderLayout.CENTER);
            if (link == null) return;
            all = AccountUi.link(link);
            all.addActionListener(e -> go.run());
            all.setToolTipText(tip);
            add(all, BorderLayout.EAST);
        }

        /** Назва важливіша за посилання: не влазять обидва (найвужча панель), посилання ховається, блок і сам клікається. */
        @Override
        public void doLayout() {
            if (all != null && getWidth() > 0) {
                Insets i = getInsets();
                boolean fit = getComponent(0).getPreferredSize().width + 8 + all.getPreferredSize().width <= getWidth() - i.left - i.right;
                if (all.isVisible() != fit) all.setVisible(fit);
            }
            super.doLayout();
        }
    }

    private static DockUi.Box box() {
        return new DockUi.Box(new BorderLayout(), DockUi.alpha(Color.WHITE, 16), 18, null);
    }

    /** Дії з друзями під їхнім списком. */
    private JComponent acts() {
        return new Two(act(FunIcon.Kind.FRIENDS, tr("community.people.findBtn"), () -> {
            if (CommunityDock.needLogin()) PeopleView.addDialog(window());
        }), act(FunIcon.Kind.DOOR, tr("myWorld.button"), () -> WorldWho.privacyDialog(window())));
    }

    private static JButton act(FunIcon.Kind icon, String text, Runnable go) {
        JButton b = LookUi.secondary(KidUi.iconButton(new JButton(text), icon));
        b.setFont(Fonts.derive(b.getFont(), Font.BOLD, 12f));
        b.setIconTextGap(5);
        b.setMargin(new Insets(8, 3, 8, 3));
        b.setToolTipText(text);
        b.addActionListener(e -> go.run());
        return b;
    }

    /** «6 хв тому · зіграно 2 год»: чого немає, того не пишемо. */
    private static String about(Instance in) {
        String played = PlayTime.label(in.getPlaySeconds());
        if (in.getLastAccessed() == null) return played;
        String when = FriendsPanel.ago(Math.max(0, (System.currentTimeMillis() - in.getLastAccessed().getTime()) / 1000));
        if (!when.isEmpty()) when = when.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + when.substring(1);
        return played.isEmpty() ? when : when + " · " + played;
    }

    /**
     * Остання збірка на всю ширину: її картинка, назва, коли грали і велика кнопка. Поки йде гра, вона веде в гру. Збірок
     * ще немає: привітання і «Нова збірка».
     */
    private final class Hero extends JPanel implements DockFlow.Tall {
        private static final int PAD = 18, ARC = 20, BTN = 42;
        private final Instance in;
        private final String label, name, sub;
        private final Icon face;
        private final JButton go;
        private BufferedImage made;
        private String madeKey = "";
        private boolean hover;

        Hero(final Instance in, final RunningGame game) {
            super(null);
            this.in = in;
            setOpaque(false);
            boolean inGame = in != null && game != null && game.instance == in;
            if (in == null) {
                label = "";
                name = who.isEmpty() ? tr("community.home.hi") : tr("community.home.hello", who);
                sub = tr("community.home.empty");
                go = LookUi.primary(new JButton(tr("community.home.newBuild")));
                go.addActionListener(e -> BuildWizard.open());
            } else {
                label = tr(inGame ? "launchBar.playing" : "community.home.builds");
                name = LaunchBar.titleOf(in);
                sub = about(in);
                go = LookUi.primary(new JButton(tr(inGame ? "community.home.back" : "community.home.play")));
                go.setEnabled(game == null || inGame);
                if (game != null && !inGame) go.setToolTipText(tr("community.home.inGame"));
                go.addActionListener(e -> {
                    if (inGame) {
                        LaunchBar.back(game);
                        return;
                    }
                    if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(CommunityDock.mainWindow())) return;
                    if (UiHooks.launchInstance != null) UiHooks.launchInstance.accept(in);
                });
                setToolTipText(name + ". " + sub);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseEntered(MouseEvent e) {
                        hover = true;
                        repaint();
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        hover = false;
                        repaint();
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) CommunityDock.openBuild(in);
                    }
                });
                Scenes.want(in, this);
            }
            Icon i = in == null ? null : LaunchBar.iconOf(in);
            face = in == null ? new FunIcon(FunIcon.Kind.HAND, 56) : i == null ? new FunIcon(FunIcon.Kind.BOX, 56) : LaunchBar.sized(i, 56);
            go.setFont(Fonts.derive(go.getFont(), Font.BOLD, 16f));
            go.setMargin(new Insets(4, 26, 4, 26));
            go.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(name);
            add(go);
        }

        /** Вузька панель: кнопка під назвою на всю ширину. */
        private boolean narrow(int w) {
            return w < 480;
        }

        @Override
        public int heightFor(int w) {
            return narrow(w) ? 176 : 190;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        public void doLayout() {
            int w = getWidth(), bottom = getHeight() - PAD, bw = Math.max(130, go.getPreferredSize().width);
            if (narrow(w)) go.setBounds(SIDE + PAD, bottom - BTN + 4, w - 2 * (SIDE + PAD), BTN);
            else go.setBounds(w - SIDE - PAD - bw, bottom - BTN - 4, bw, BTN);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth() - 2 * SIDE, h = getHeight();
            if (w <= 0 || h <= 0) return;
            DevicePixels.draw(g, scene(w, h, DevicePixels.scale(g)), SIDE, 0, w, h);
            if (hover) {
                g.setColor(DockUi.alpha(Color.WHITE, 16));
                g.fillRoundRect(SIDE, 0, w, h, ARC, ARC);
            }
            boolean slim = narrow(getWidth());
            int x = SIDE + PAD, y = slim ? PAD + 20 : h - PAD - 58;
            g.setFont(Fonts.derive(getFont(), Font.BOLD, 12.5f));
            g.setColor(new Color(255, 255, 255, 190));
            g.drawString(label, x, PAD + 9);
            face.paintIcon(this, g, x, y);
            int tx = x + 56 + 14, max = (slim ? getWidth() - SIDE - PAD : go.getX() - 18) - tx;
            g.setFont(Fonts.derive(getFont(), Font.BOLD, slim ? 19f : 24f));
            g.setColor(Color.WHITE);
            g.drawString(HubView.cut(name, g.getFontMetrics(), max), tx, y + 28);
            g.setFont(Fonts.derive(getFont(), Font.PLAIN, 13f));
            g.setColor(new Color(255, 255, 255, 205));
            g.drawString(HubView.cut(sub, g.getFontMetrics(), max), tx, y + 49);
            g.dispose();
        }

        /** Картинка збірки, обрізана під картку, з темним низом і лівим краєм під білий текст. */
        private BufferedImage scene(int w, int h, double sc) {
            BufferedImage src = in == null ? null : Scenes.of(in);
            String key = w + "x" + h + "@" + sc + ":" + System.identityHashCode(src);
            if (key.equals(madeKey)) return made;
            // зменшений знімок вікна під скло: готова картинка, а не друга поверх неї (потім малювалась би ще раз велика)
            if (sc < 1 && made != null && madeKey.startsWith(w + "x" + h + "@")) return made;
            int dw = Math.max(1, DevicePixels.px(w, sc)), dh = Math.max(1, DevicePixels.px(h, sc));
            BufferedImage img = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D c = DockUi.smooth(img.createGraphics());
            c.setColor(Color.BLACK);
            double arc = ARC * sc;
            c.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, dw, dh, arc, arc));
            c.setComposite(AlphaComposite.SrcAtop);
            if (src == null) {
                LookTheme.Palette p = LookTheme.palette();
                c.setPaint(new GradientPaint(0, 0, new Color(0x26, 0x34, 0x2B), dw, dh, new Color(0x15, 0x1A, 0x20)));
                c.fillRect(0, 0, dw, dh);
                c.setPaint(new GradientPaint(0, dh, DockUi.alpha(p.accent, 70), dw / 2f, 0, DockUi.alpha(p.accent, 0)));
                c.fillRect(0, 0, dw, dh);
            } else {
                double k = Math.max(dw / (double) src.getWidth(), dh / (double) src.getHeight());
                int iw = (int) Math.ceil(src.getWidth() * k), ih = (int) Math.ceil(src.getHeight() * k);
                c.drawImage(DevicePixels.cached(src, iw, ih, false), (dw - iw) / 2, (dh - ih) * 2 / 5, null); // на кількох ядрах
                c.setPaint(new GradientPaint(0, dh * .15f, new Color(0, 0, 0, w < 452 ? 125 : 70), 0, dh, new Color(0, 0, 0, 215)));
                c.fillRect(0, 0, dw, dh);
                c.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 165), w < 452 ? dw * 1.3f : dw * .6f, 0, new Color(0, 0, 0, 0)));
                c.fillRect(0, 0, dw, dh);
            }
            c.dispose();
            made = img;
            madeKey = key;
            return img;
        }
    }

    /** Картинки збірок для {@link Hero}: свій останній скріншот, інакше фон збірки чи її модлоадера. Потік Swing. */
    private static final class Scenes {
        private static final int W = 1400;
        private static final java.util.Map<String, BufferedImage> READY = new java.util.HashMap<String, BufferedImage>();
        /** З чого зроблено готову картинку: файл не змінився, то вдруге не читаємо. */
        private static final java.util.Map<String, String> FROM = new java.util.concurrent.ConcurrentHashMap<String, String>();

        static BufferedImage of(Instance in) {
            final String key = in.getName();
            BufferedImage b = READY.get(key);
            if (b == null) Loads.pending(() -> READY.containsKey(key));
            return b;
        }

        static void want(final Instance in, final Component who) {
            final String key = in.getName();
            CommunityDock.background(() -> read(in), b -> {
                if (b == null && READY.containsKey(key)) return; // та сама
                READY.put(key, b);
                who.repaint();
            }, ex -> {
                if (!READY.containsKey(key)) READY.put(key, null);
                who.repaint();
            });
        }

        /** null: картинка та сама, що вже показана (або немає жодної). */
        private static BufferedImage read(Instance in) throws java.io.IOException {
            List<File> own = SessionShots.list(in, 0);
            for (File f : own.subList(0, Math.min(3, own.size()))) { // останній міг не дописатись, якщо гра впала
                String from = f.getPath() + f.lastModified();
                if (from.equals(FROM.get(in.getName()))) return null;
                BufferedImage im = javax.imageio.ImageIO.read(f);
                if (im == null) continue;
                FROM.put(in.getName(), from);
                return small(im);
            }
            Image bg = LookShots.backdrop(in);
            return bg instanceof BufferedImage ? small((BufferedImage) bg) : null;
        }

        private static BufferedImage small(BufferedImage im) {
            return im.getWidth() <= W ? im : DevicePixels.resize(im, W, Math.max(1, im.getHeight() * W / im.getWidth()), false);
        }
    }

    /** Під великою карткою: ще кілька недавніх збірок і «Нова збірка», рівними плитками в один чи два рядки. */
    private static final class Recent extends JPanel implements DockFlow.Tall {
        private static final int CELL = 190, GAP = 10, H = 58, TOP = 10, SMALL = 156;
        private static final String FACE = "gc.face", BIG = "gc.faceBig";

        Recent(List<Instance> l) {
            super(null);
            setOpaque(false);
            for (final Instance in : l) {
                Icon i = LaunchBar.iconOf(in);
                String name = LaunchBar.titleOf(in), played = PlayTime.label(in.getPlaySeconds());
                add(tile(i == null ? new FunIcon(FunIcon.Kind.BOX, 30) : LaunchBar.sized(i, 30), name, played.isEmpty() ? about(in) : played,
                        name + ". " + about(in), () -> CommunityDock.openBuild(in)));
            }
            add(tile(new FunIcon(FunIcon.Kind.ROCKET, 30), tr("community.home.newBuild"), tr("community.home.newSub"), tr("community.home.newBuild"),
                    BuildWizard::open));
        }

        private static JComponent tile(Icon icon, String name, String sub, String tip, Runnable go) {
            LookTheme.Palette p = LookTheme.palette();
            DockUi.Box b = box();
            DockUi.Row r = new DockUi.Row(Mig.of("insets 0 10 0 6, gap 9 0, fill", "[][0:0:,grow,fill]", "push[]1[]push"), go);
            r.setToolTipText(tip);
            JLabel face = new JLabel(icon);
            r.add(face, "spany 2");
            b.putClientProperty(FACE, face);
            r.add(DockUi.plain(name, 13.5f, true, p.text), "wmin 0, wrap");
            r.add(DockUi.plain(sub, 12f, false, p.text2), "wmin 0");
            b.add(r);
            return b;
        }

        /** 22.12.2026 («Fabric 1....»): у найвужчій панелі значок менший, щоб назва влізла. */
        private static void dress(JComponent tile, boolean small) {
            JLabel face = (JLabel) tile.getClientProperty(FACE);
            Icon big = (Icon) tile.getClientProperty(BIG);
            if (big == null) tile.putClientProperty(BIG, big = face.getIcon());
            if (small == (face.getIcon() != big)) return;
            face.setIcon(small ? LaunchBar.sized(big, 22) : big);
            Container r = face.getParent();
            Mig.layout((MigLayout) r.getLayout(), small ? "insets 0 7 0 2, gap 6 0, fill" : "insets 0 10 0 6, gap 9 0, fill");
            r.invalidate();
        }

        private int cols(int w) {
            int n = getComponentCount(), fit = Math.max(1, (w - 2 * SIDE + GAP) / (CELL + GAP));
            return fit >= n ? n : n == 4 && fit == 3 || fit == 1 && n > 1 ? 2 : fit; // без самотньої плитки в другому рядку
        }

        @Override
        public int heightFor(int w) {
            int lines = (getComponentCount() + cols(w) - 1) / cols(w);
            return TOP + lines * (H + GAP) - GAP;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        public void doLayout() {
            int n = cols(getWidth()), w = (getWidth() - 2 * SIDE - GAP * (n - 1)) / n;
            for (Component c : getComponents()) dress((JComponent) c, w < SMALL);
            for (int i = 0; i < getComponentCount(); i++) getComponent(i).setBounds(SIDE + i % n * (w + GAP), TOP + i / n * (H + GAP), w, H);
        }
    }

    /** Збірка, яку можна оновити чи полагодити. */
    private static final class CareCard extends JPanel {
        CareCard(final Instance in) {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            final UpdateBadges.Info u = UpdateBadges.of(in);
            final int bad = BuildDoctor.Badges.of(in);
            List<String> what = new ArrayList<String>();
            if (bad > 0) what.add(tr("community.home.problems", bad));
            if (u != null && u.pack != null) what.add(tr("community.home.packNew", u.pack));
            if (u != null && u.mods > 0) what.add(tr("community.home.modsNew", u.mods));
            DockUi.Box b = box();
            DockUi.Row r = new DockUi.Row(Mig.of("insets 10 12 10 12, gap 12 0, fillx", "[][0:0:,grow,fill][]", "[]1[]"), () -> CommunityDock.openBuild(in));
            Icon face = LaunchBar.iconOf(in);
            r.add(new JLabel(face == null ? new FunIcon(FunIcon.Kind.BOX, 38) : LaunchBar.sized(face, 38)), "spany 2");
            String name = LaunchBar.titleOf(in), sub = String.join(" · ", what);
            r.setToolTipText(name + ". " + sub);
            r.add(DockUi.plain(name, 14f, true, p.text), "wmin 0");
            JButton go = LookUi.secondary(new JButton(tr(bad > 0 ? "community.home.fix" : "community.home.update")));
            go.setMargin(new Insets(5, 12, 5, 12));
            go.addActionListener(e -> {
                UiHooks.InstanceAction a = bad > 0 ? UiHooks.openHelper : UiHooks.openMods;
                if (a != null) a.run(CommunityDock.mainWindow(), in);
            });
            r.add(go, "spany 2, wrap");
            r.add(DockUi.plain(sub, 12.5f, false, bad > 0 ? p.danger : p.accentText), "wmin 0");
            b.add(r);
            add(b);
        }
    }

    /** Свої скріншоти: скільки влазить в один рядок (вузька панель: у два), клік відкриває переглядач. */
    private static final class Shots extends JPanel implements DockFlow.Tall {
        private static final int GAP = 8, CELL = 170;

        Shots(final List<File> files) {
            super(null);
            setOpaque(false);
            for (final File f : files) {
                SessionShots.Thumb t = new SessionShots.Thumb(f, false);
                t.changed = () -> SessionShots.view(CommunityDock.mainWindow(), files, f);
                add(t);
            }
        }

        private static int cols(int w) {
            return Math.max(2, (w - 2 * SIDE + GAP) / (CELL + GAP));
        }

        private int lines(int w) {
            return cols(w) > 2 ? 1 : Math.max(1, Math.min(2, getComponentCount() / cols(w)));
        }

        private static int cell(int w) {
            int n = cols(w);
            return (w - 2 * SIDE - GAP * (n - 1)) / n;
        }

        @Override
        public int heightFor(int w) {
            int h = cell(w) * 9 / 16;
            return lines(w) * (h + GAP) - GAP;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        public void doLayout() {
            int w = getWidth(), n = cols(w), c = cell(w), h = c * 9 / 16, max = n * lines(w);
            for (int i = 0; i < getComponentCount(); i++) {
                getComponent(i).setVisible(i < max);
                getComponent(i).setBounds(SIDE + i % n * (c + GAP), i / n * (h + GAP), c, h);
            }
        }
    }

    /** Перші пункти чейнджлогу: заголовок і до двох рядків тексту, решта у вікні «Що нового» (клік відкриває його). */
    private static final class Fresh extends JPanel implements DockFlow.Tall {
        private static final int PAD = 16, HEAD = 20, LINE = 17, GAP = 9;
        private final List<String[]> items = new ArrayList<String[]>();

        Fresh(WhatsNew.Entry e) {
            setOpaque(false);
            for (String html : e.items.subList(0, Math.min(FRESH, e.items.size()))) {
                int end = html.indexOf("</b>");
                String head = plain(end < 0 ? html : html.substring(0, end));
                items.add(new String[]{head.endsWith(".") ? head.substring(0, head.length() - 1) : head, end < 0 ? "" : plain(html.substring(end))});
            }
            getAccessibleContext().setAccessibleName(tr("community.home.fresh", e.title));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent ev) {
                    if (SwingUtilities.isLeftMouseButton(ev) && contains(ev.getPoint())) changes();
                }
            });
        }

        private Font small() {
            return Fonts.derive(getFont(), Font.PLAIN, 12.5f);
        }

        /*
         * 23.12.2026 (гаммер: «скрол в "Головній" йде в 3 фпс»): текст розкладався на рядки в кожному кадрі, і з довшими
         * пунктами чейнджлогу це були 12,7 мс із 14,2 мс усього кадру. Тепер раз на ширину і шрифт.
         */
        private final java.util.Map<String, List<String>> split = new java.util.HashMap<String, List<String>>();
        private int splitW = -1;
        private Font splitFont;

        private List<String> lines(String text, int w) {
            Font f = small();
            if (w != splitW || !f.equals(splitFont)) {
                split.clear();
                splitW = w;
                splitFont = f;
            }
            List<String> l = split.get(text);
            if (l == null) split.put(text, l = wrap(text, w));
            return l;
        }

        /** Текст у не більш ніж два рядки ширини {@code w}. */
        private List<String> wrap(String text, int w) {
            FontMetrics fm = getFontMetrics(small());
            List<String> out = new ArrayList<String>();
            StringBuilder line = new StringBuilder();
            String[] words = text.isEmpty() ? new String[0] : text.split(" ");
            for (int i = 0; i < words.length; i++) {
                if (line.length() > 0 && fm.stringWidth(line + " " + words[i]) > w) {
                    if (out.size() == 1) { // другий рядок останній: решта з трьома крапками
                        out.add(HubView.cut(line + " " + String.join(" ", java.util.Arrays.asList(words).subList(i, words.length)), fm, w));
                        return out;
                    }
                    out.add(line.toString());
                    line.setLength(0);
                }
                line.append(line.length() > 0 ? " " : "").append(words[i]);
            }
            if (line.length() > 0) out.add(line.toString());
            return out;
        }

        @Override
        public int heightFor(int w) {
            int h = 2 * PAD - GAP;
            for (String[] it : items) h += HEAD + LINE * lines(it[1], w - 2 * (SIDE + PAD) - 12).size() + GAP;
            return h;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            Graphics2D b = (Graphics2D) g.create();
            b.translate(SIDE, 0);
            com.gummer.launcher.look.RoundBg.paint(b, getWidth() - 2 * SIDE, getHeight(), 18, DockUi.alpha(Color.WHITE, 16), null, 0);
            b.dispose();
            int x = SIDE + PAD, w = getWidth() - 2 * x, y = PAD;
            for (String[] it : items) {
                g.setFont(Fonts.derive(getFont(), Font.BOLD, 13.5f));
                g.setColor(p.text);
                g.drawString(HubView.cut(it[0], g.getFontMetrics(), w), x, y + 13);
                y += HEAD;
                g.setFont(small());
                g.setColor(p.text2);
                for (String l : lines(it[1], w - 12)) { // запас: дробові ширини літер на екрані трохи більші
                    g.drawString(l, x, y + 12);
                    y += LINE;
                }
                y += GAP;
            }
            g.dispose();
        }
    }

    private static void changes() {
        WhatsNew.show(CommunityDock.mainWindow(), BuildShare.launcher, false);
    }

    private static String plain(String html) {
        return html.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&").trim();
    }

    private JComponent friend(Friends.State s, final Friends.Friend f) {
        LookTheme.Palette p = LookTheme.palette();
        DockUi.Box b = box();
        DockUi.Row r = new DockUi.Row(Mig.of("insets 9 12 9 12, gap 11 0, fillx", "[][0:0:,grow,fill][]", "[]1[]"),
                () -> PlayerCard.open(CommunityDock.mainWindow(), f.nick));
        r.add(new JLabel(new AccountUi.Avatar(f, 38, true, false)), "spany 2");
        r.add(DockUi.plain(f.nick, 14f, true, p.text), "wmin 0");
        r.add(PeopleView.go(this, f), "spany 2, wrap");
        r.add(PeopleView.statusLabel(PeopleView.status(s, f), true), "wmin 0");
        b.add(r);
        return b;
    }

    private JComponent topic(final Forum.Topic t) {
        LookTheme.Palette p = LookTheme.palette();
        DockUi.Box b = box();
        DockUi.Row r = new DockUi.Row(Mig.of("insets 11 14 11 14, gap 0 0, fillx", "[0:0:,grow,fill]", "[]3[]"), () -> CommunityDock.openTopic(t.tid));
        String title = ForumView.name(t);
        r.setToolTipText(title);
        r.add(DockUi.plain(title, 14f, true, p.text), "wmin 0, wrap");
        r.add(DockUi.plain(FriendsPanel.ago(Math.max(0, System.currentTimeMillis() / 1000 - t.at)) + (t.replies > 0 ? " · " + tr("community.home.replies", t.replies) : ""),
                12.5f, false, p.text2), "wmin 0");
        b.add(r);
        JPanel wide = new JPanel(new BorderLayout());
        wide.setOpaque(false);
        wide.setBorder(new EmptyBorder(0, 14, 8, 14));
        wide.add(b);
        return DockFlow.full(wide); // назви новин довгі
    }

    /** Публікації одним рядком: скільки влазить, решта за «Показати все». */
    private static final class Tiles extends JPanel implements DockFlow.Tall {
        private static final int GAP = 12, FOOT = 46, CELL = 190;
        private final List<Hub.Item> items;
        private int hot = -1;

        Tiles(List<Hub.Item> items) {
            this.items = items;
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(tr("community.feed.hub"));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    point(at(e.getX()));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    point(-1);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    int i = at(e.getX());
                    if (SwingUtilities.isLeftMouseButton(e) && i >= 0 && contains(e.getPoint())) CommunityDock.openPub(Tiles.this.items.get(i).id, Tiles.this.items.get(i).kind);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private void point(int i) {
            if (i == hot) return;
            hot = i;
            setToolTipText(i < 0 ? null : HubView.name(items.get(i)));
            repaint();
        }

        private int cols(int w) {
            return Math.max(2, Math.min(4, (w - 2 * SIDE + GAP) / (CELL + GAP)));
        }

        private int cell(int w) {
            int n = cols(w);
            return (w - 2 * SIDE - GAP * (n - 1)) / n;
        }

        private int at(int x) {
            int c = cell(getWidth()), i = (x - SIDE) / (c + GAP);
            return x < SIDE || i >= Math.min(cols(getWidth()), items.size()) || (x - SIDE) % (c + GAP) >= c ? -1 : i;
        }

        @Override
        public int heightFor(int w) {
            return cell(w) * 9 / 16 + FOOT;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int c = cell(getWidth()), ph = c * 9 / 16, n = Math.min(cols(getWidth()), items.size());
            for (int i = 0; i < n; i++) {
                Hub.Item it = items.get(i);
                int x = SIDE + i * (c + GAP);
                if (i == hot) {
                    g.setColor(DockUi.alpha(Color.WHITE, 20));
                    g.fillRoundRect(x, 0, c, getHeight(), 16, 16);
                }
                BufferedImage src = it.shots.length == 0 ? null : HubView.Pics.get(it, it.shots[0], true, this);
                DevicePixels.draw(g, HubView.Round.of(src, c, ph, 16, DevicePixels.scale(g), HubView.icon(it.kind)), x, 0, c, ph);
                g.setFont(Fonts.derive(getFont(), Font.BOLD, 13.5f));
                g.setColor(p.text);
                g.drawString(HubView.cut(HubView.name(it), g.getFontMetrics(), c - 8), x + 4, ph + 19);
                g.setFont(Fonts.derive(getFont(), Font.PLAIN, 12f));
                g.setColor(p.text2);
                g.drawString(HubView.cut(HubView.under(it), g.getFontMetrics(), c - 8), x + 4, ph + 36);
            }
            g.dispose();
        }
    }
}
