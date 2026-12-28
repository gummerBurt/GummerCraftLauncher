/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Forum;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «Форум "Обговорення" ... Закріплені теми і підписка на тему зі сповіщенням про відповідь. У
 * "Допомозі" позначка "Вирішено" з найкращою відповіддю ... Наші новини - зроби, "Новини ГаммерКрафту" - туди писатиму
 * тільки я (gummer)»): розділ панелі спільноти. Один клас на два розділи: «Обговорення» (сім дошок) і «Новини
 * ГаммерКрафту» (одна дошка news, теми пише лише гаммер, коментувати можуть усі). Нову тему пише {@link ForumCompose}.
 * <p>
 * 21.12.2026 (гаммер: «Переробити за макетом»): дошки чіпсами на видноті ({@link DockTabs}), пошук і «Нова тема» в рядку
 * заголовка панелі, рядок теми з аватаром і початком тексту, лінії замість карток. У широкій панелі тема відкривається
 * поруч зі списком, у вузькій на всю панель з «Назад» у заголовку.
 */
final class ForumView extends DockView {
    /** 25.12.2026: чужі слова мовою лаунчера ({@link com.gummer.launcher.look.Say}). */
    private static String say(Hub.By by, String text) {
        return by.mine() ? text : com.gummer.launcher.look.Say.now(text, POST);
    }

    private static final String POST = com.gummer.launcher.manage.DescTranslate.POST;

    /** Назва теми для показу. */
    static String name(Forum.Topic t) {
        return say(t.by, t.title);
    }


    private static final String PREF_NEWS_SEEN = "community.forum.newsSeen";

    private final boolean newsOnly;
    /** Не дошка: теми, за якими я стежу. */
    private static final String MINE = "mine";
    /** Від такої ширини список і тема стоять поруч. */
    private static final int SPLIT = 640;

    private final JPanel listPage = new JPanel(new BorderLayout());
    private final JPanel split = new JPanel(null) {
        @Override
        public void doLayout() {
            place();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!two) return;
            g.setColor(DockUi.alpha(Color.WHITE, 22));
            g.fillRect(itemHost.getX() - 1, 0, 1, getHeight());
        }
    };
    private final DockFlow list = new DockFlow(100000, 0, 6);
    private final JScrollPane listScroll = scroll(list);
    private final DockTabs boards = new DockTabs(false, this::pick);
    private final DockTabs.Order order = new DockTabs.Order(this::sortMenu);
    private final JTextField search = com.gummer.launcher.look.SearchFocus.of(AccountUi.field(new JTextField(), tr("community.forum.search")));
    private final Timer searchDelay = new Timer(450, e -> reload());
    private final JPanel itemHost = new JPanel(new BorderLayout());
    /** Хрестик над темою, коли вона поруч зі списком. */
    private final JPanel closeBar = DockUi.closeBar(this::back);
    private final HeadButton writeButton = new HeadButton(this::write);
    /** Список і тема зараз поруч. */
    private boolean two;
    /** Теми, відкриті щойно: вже не жирні, поки сервер не віддасть список наново. */
    private final java.util.Set<Long> read = new java.util.HashSet<Long>();

    private String board, sort = "active", only = "";
    private boolean mineOnly, active, busy, more, canPost = true;
    private int page, seq;
    private long loadedAt;
    private final List<Forum.Topic> topics = new ArrayList<Forum.Topic>();
    private TopicPage open;

    ForumView(boolean news) {
        newsOnly = news;
        board = news ? Forum.NEWS : Forum.ALL; // 21.12.2026 (гаммер): «Усі» відкривається першою
        setBorder(sheet());
        split.setOpaque(false);
        listPage.setOpaque(false);
        itemHost.setOpaque(false);
        if (!news) {
            for (String b : new String[]{Forum.ALL, Forum.HELP, "builds", "lfg", Forum.IDEAS}) boards.tab(b, boardIcon(b), tr("community.forum.board." + b));
            for (String b : new String[]{"general", "servers", "art"}) boards.more(b, boardIcon(b), tr("community.forum.board." + b));
            boards.more(MINE, FunIcon.Kind.PIN, tr("community.forum.mine"));
            boards.order(order);
            list.view(Math.max(DockFlow.LIST, DockFlow.saved(PREF_VIEW, DockFlow.LIST)));
            boards.setBorder(new EmptyBorder(10, 12, 8, 10));
            boards.select(board);
            listPage.add(boards, BorderLayout.NORTH);
            search.putClientProperty("FlatLaf.style", "arc: 999; margin: 4,8,4,8");
            search.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
            search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
            ((AbstractDocument) search.getDocument()).setDocumentFilter(new CommunityDock.Limit(60));
            searchDelay.setRepeats(false);
            search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    searchDelay.restart();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    searchDelay.restart();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                }
            });
        } else {
            list.setBorder(new EmptyBorder(0, 0, 0, 0));
            listPage.setBorder(new EmptyBorder(6, 0, 0, 0));
        }
        writeButton.set(FunIcon.Kind.PENCIL, tr(news ? "community.news.write" : "community.forum.new"));
        listPage.add(listScroll, BorderLayout.CENTER);
        listScroll.setBorder(new EmptyBorder(0, 0, 8, 0));
        final JScrollBar bar = listScroll.getVerticalScrollBar();
        bar.addAdjustmentListener(e -> {
            if (more && !busy && bar.getValue() > 0 && bar.getValue() + bar.getVisibleAmount() > bar.getMaximum() - 400) load(page + 1);
        });
        split.add(listPage);
        split.add(itemHost);
        itemHost.setVisible(false);
        split.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                arrange();
            }
        });
        add(split, BorderLayout.CENTER);
        labels();
    }

    // ------------------------------------------------------------------ заголовок панелі

    @Override
    boolean compactHead() {
        return true;
    }

    @Override
    JTextField headSearch() {
        return newsOnly ? null : search;
    }

    @Override
    boolean searchOn() {
        return !mineOnly;
    }

    @Override
    HeadButton headAction() {
        return writeButton;
    }

    @Override
    boolean canBack() {
        return open != null; // 25.12.2026: і поруч зі списком, як у «Спільноті»: стрілка в заголовку та Esc
    }

    @Override
    boolean listShown() {
        return !canBack() || two;
    }

    @Override
    void goBack() {
        back();
    }

    // ------------------------------------------------------------------ список і тема поруч

    /** Що видно за цієї ширини: лише список, лише тема чи обидва. */
    private void arrange() {
        boolean was = two, item = open != null;
        two = item && split.getWidth() >= SPLIT;
        listPage.setVisible(!item || two);
        itemHost.setVisible(item);
        closeBar.setVisible(two);
        if (was != two && open != null && open.talk != null) {
            final JScrollBar bar = open.sp.getVerticalScrollBar();
            final boolean top = bar.getValue() == 0;
            // 23.12.2026: тему читають згори, а після зміни ширини панелі її назва опинялась за краєм
            if (top) SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> bar.setValue(0)));
        }
        split.revalidate();
        split.repaint();
        headChanged.run();
    }

    private void place() {
        int w = split.getWidth(), h = split.getHeight();
        if (!two) {
            listPage.setBounds(0, 0, w, h);
            itemHost.setBounds(0, 0, w, h);
            return;
        }
        int lw = Math.max(290, Math.min(400, w * 42 / 100));
        if (list.view() > DockFlow.LIST) lw = Math.max(lw, Math.min(180 * list.view(), w - 380)); // місце для плиток
        listPage.setBounds(0, 0, lw, h);
        itemHost.setBounds(lw + 1, 0, w - lw - 1, h);
    }

    private void pick(String id) {
        if (MINE.equals(id)) {
            if (!CommunityDock.needLogin()) {
                boards.select(mineOnly ? MINE : board);
                return;
            }
            mineOnly = true;
        } else {
            mineOnly = false;
            board = id;
            only = "";
            if (!Forum.IDEAS.equals(id) && "top".equals(sort)) sort = "active";
        }
        if (open != null) { // як у «Спільноті»: тема з попередньої дошки не залишається поруч зі списком іншої
            open = null;
            itemHost.removeAll();
            arrange();
        }
        labels();
        reload();
    }

    static FunIcon.Kind boardIcon(String b) {
        switch (b) {
            case "builds":
                return FunIcon.Kind.BOX;
            case Forum.HELP:
                return FunIcon.Kind.WRENCH;
            case "servers":
                return FunIcon.Kind.COMPUTER;
            case "lfg":
                return FunIcon.Kind.PARTY;
            case "art":
                return FunIcon.Kind.PALETTE;
            case Forum.IDEAS:
                return FunIcon.Kind.BOLT;
            case Forum.NEWS:
                return FunIcon.Kind.STAR;
            case Forum.ALL:
                return FunIcon.Kind.CHAT;
            default:
                return FunIcon.Kind.FORUM;
        }
    }

    /** 22.12.2026: теми списком (звичайно) чи плитками по 2-3 в ряд. */
    private static final String PREF_VIEW = "community.forum.view";

    private void view(int v) {
        LauncherPrefs.set(PREF_VIEW, String.valueOf(v));
        list.view(v);
        split.revalidate();
        listScroll.getVerticalScrollBar().setValue(0);
        SwingUtilities.invokeLater(this::loadShort);
    }

    /** Теми вмістились без прокрутки, а є ще: наступна сторінка одразу. */
    private void loadShort() {
        if (!active || !more || busy || !isShowing() || !listPage.isVisible() || !list.isValid() || list.getHeight() <= 0) return;
        if (list.getPreferredSize().height <= listScroll.getViewport().getHeight()) load(page + 1);
    }

    private void sortMenu(JButton at) {
        JPopupMenu m = DockUi.menu();
        String[] sorts = Forum.IDEAS.equals(board) ? new String[]{"active", "new", "top"} : new String[]{"active", "new"};
        for (final String s : sorts) {
            DockUi.item(m, mark(s.equals(sort)), tr("community.forum.sort." + s), () -> {
                sort = s;
                labels();
                reload();
            });
        }
        String[] filters = Forum.HELP.equals(board) ? new String[]{"", "open", "solved"} : Forum.IDEAS.equals(board)
                ? new String[]{"", "review", "planned", "done", "declined"} : new String[0];
        if (filters.length > 0) DockUi.separator(m);
        for (final String f : filters) {
            DockUi.item(m, mark(f.equals(only)), tr(f.isEmpty() ? "community.forum.only.all"
                    : Forum.IDEAS.equals(board) ? "community.forum.status." + f : "community.forum.only." + f), () -> {
                only = f;
                labels();
                reload();
            });
        }
        DockUi.separator(m);
        DockFlow.menu(m, false, list.view(), this::view);
        DockUi.showInside(m, at, 0, at.getHeight());
    }

    /** Позначка вибраного в меню (порожнє місце того ж розміру, щоб написи стояли рівно). */
    private static Icon mark(boolean on) {
        if (on) return new FunIcon(FunIcon.Kind.CHECK, 18);
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
            }

            @Override
            public int getIconWidth() {
                return 18;
            }

            @Override
            public int getIconHeight() {
                return 18;
            }
        };
    }

    static FunIcon.Kind statusIcon(String s) {
        switch (s) {
            case "planned":
                return FunIcon.Kind.MAP;
            case "done":
                return FunIcon.Kind.CHECK;
            case "declined":
                return FunIcon.Kind.ESC;
            default:
                return FunIcon.Kind.EYE;
        }
    }

    private void labels() {
        order.set(only.isEmpty() ? tr("community.forum.sort." + sort)
                : tr(Forum.IDEAS.equals(board) ? "community.forum.status." + only : "community.forum.only." + only), !mineOnly, !only.isEmpty());
        writeButton.on(!newsOnly || Forum.newsWriter());
        if (!newsOnly) boards.select(mineOnly ? MINE : board);
        headChanged.run();
    }

    @Override
    void opened() {
        active = true;
        labels();
        // 23.12.2026: крапка кликала в «Новини», а список до 3 хвилин показував старе
        if (newsOnly && newsFresh() || System.currentTimeMillis() - loadedAt > 60_000) loadedAt = 0;
        if (newsOnly) markNewsSeen();
        if (open != null) open.load();
        refresh();
        if (quieting) list.await(() -> !quieting); // 23.12.2026: список не міняється на очах, до відповіді три крапки
    }

    @Override
    void prewarm() {
        if (loadedAt == 0 && open == null && !busy) reload();
    }

    /** Йде тиха звірка списку з сервером. */
    private boolean quieting;

    @Override
    void closed() {
        active = false;
    }

    @Override
    void refresh() {
        labels();
        if (newsOnly && active) {
            if (newsFresh()) loadedAt = 0;
            markNewsSeen();
        }
        if (!active || System.currentTimeMillis() - loadedAt <= 3 * 60_000) return;
        if (shownKey == null) reload();
        else quiet();
    }

    /** Що зараз на першій сторінці; null: ще нічого чи помилка. */
    private String shownKey;

    /**
     * 22.12.2026 (гаммер про «Збірки»: «час від часу воно саме перезавантажується»): тут те саме. Теми звіряються у фоні,
     * список міняється, лише якщо є нове, гравець угорі списку і нічого не пише.
     */
    private void quiet() {
        if (busy) return;
        loadedAt = System.currentTimeMillis();
        final int my = seq;
        final String b = board, s = sort, o = only, q = newsOnly ? "" : search.getText().trim();
        final boolean own = mineOnly;
        quieting = true;
        CommunityDock.background(() -> own ? Forum.minePage() : Forum.list(b, s, o, q, 0), p -> {
            quieting = false;
            if (my != seq || busy || key(p.topics).equals(shownKey)) return;
            Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, list);
            if (page > 0 || sp != null && sp.getVerticalScrollBar().getValue() > 0 || f != null && SwingUtilities.isDescendingFrom(f, list)) {
                loadedAt = System.currentTimeMillis() - 2 * 60_000; // читає чи пише: спитати ще раз за хвилину
                return;
            }
            topics.clear();
            put(p, 0);
        }, ex -> quieting = false);
    }

    private static String key(List<Forum.Topic> l) {
        StringBuilder b = new StringBuilder();
        for (Forum.Topic t : l) b.append(t.tid).append(' ').append(t.lastAt).append(' ').append(t.replies).append(' ').append(t.votes).append(' ').append(t.status)
                .append(t.pinned).append(t.closed).append(t.hidden).append(t.solved).append(t.unread).append(t.title).append(t.post == null ? 0 : t.post.likes).append(';');
        return b.toString();
    }

    @Override
    void rewidth() {
        list.revalidate();
        if (open != null) open.body.revalidate();
    }

    // ------------------------------------------------------------------ новини: лічильник на смузі

    static boolean newsFresh() {
        return newsFresh(com.gummer.launcher.account.Friends.state());
    }

    /** 23.12.2026: свою щойно опубліковану новину автор вже бачив: без червоної крапки і сповіщення. */
    static void newsWritten(long tid) {
        com.gummer.launcher.account.Friends.State s = com.gummer.launcher.account.Friends.state();
        if (s != null && s.me != null && tid > newsSeen(s.me)) LauncherPrefs.set(PREF_NEWS_SEEN, s.me + ":" + tid);
    }

    static boolean newsFresh(com.gummer.launcher.account.Friends.State s) {
        return s != null && s.newsTop > newsSeen(s.me);
    }

    private static long newsSeen(String me) {
        String v = LauncherPrefs.getString(PREF_NEWS_SEEN, "");
        int c = v.lastIndexOf(':');
        if (c <= 0 || !v.substring(0, c).equalsIgnoreCase(me)) return 0;
        try {
            return Long.parseLong(v.substring(c + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void markNewsSeen() {
        com.gummer.launcher.account.Friends.State s = com.gummer.launcher.account.Friends.state();
        if (s == null || s.me == null || s.newsTop <= newsSeen(s.me)) return;
        LauncherPrefs.set(PREF_NEWS_SEEN, s.me + ":" + s.newsTop);
        CommunityDock.badgesChanged();
    }

    // ------------------------------------------------------------------ список тем

    void reload() {
        page = 0;
        topics.clear();
        shownKey = null;
        more = false;
        loadedAt = System.currentTimeMillis();
        show(new DockUi.Dots(tr("community.loading")));
        busy = false;
        load(0);
    }

    private void show(JComponent one) {
        list.show(Collections.singletonList(DockFlow.full(one)));
        list.revalidate();
        list.repaint();
    }

    private void load(final int n) {
        busy = true;
        final int my = ++seq;
        final String b = board, s = sort, o = only, q = newsOnly ? "" : search.getText().trim();
        final boolean own = mineOnly;
        CommunityDock.background(() -> own ? Forum.minePage() : Forum.list(b, s, o, q, n), p -> {
            if (my != seq) return;
            busy = false;
            put(p, n);
        }, ex -> {
            if (my != seq) return;
            busy = false;
            if (topics.isEmpty()) show(empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex), secondary(null, tr("community.retry"), this::reload)));
        });
    }

    private void put(Forum.Page p, int n) {
        page = n;
        more = p.more;
        canPost = p.canPost;
        if (n == 0) shownKey = key(p.topics);
        java.util.Set<Long> have = new java.util.HashSet<Long>();
        for (Forum.Topic t : topics) have.add(t.tid);
        for (Forum.Topic t : left(p.topics)) if (have.add(t.tid)) topics.add(t);
        if (n == 0) read.clear();
        for (Forum.Topic t : p.topics) now.remove(t.tid);
        if (open != null) read.add(open.tid);
        List<String> said = new ArrayList<String>();
        for (Forum.Topic t : topics) {
            if (!t.by.mine()) said.addAll(java.util.Arrays.asList(t.title, t.text, t.post == null ? "" : t.post.text));
            for (Forum.Post c : t.last) if (!c.by.mine()) said.add(c.text);
        }
        final int my = seq;
        final Runnable show = () -> {
            if (my != seq) return;
            fill();
            if (!isShowing()) list.warm();
            SwingUtilities.invokeLater(this::loadShort);
        };
        if (com.gummer.launcher.look.Say.ready(said, POST, 3000, show)) show.run();
    }

    private void fill() {
        if (topics.isEmpty()) {
            boolean found = !newsOnly && !search.getText().trim().isEmpty() && !mineOnly;
            show(empty(newsOnly ? FunIcon.Kind.STAR : boardIcon(board), found ? tr("community.forum.notFound", search.getText().trim())
                    : mineOnly ? tr("community.forum.noneMine") : tr(newsOnly ? "community.news.none" : "community.forum.none"), null));
            return;
        }
        List<Component> rows = new ArrayList<Component>();
        // 21.12.2026: новини картками (повний текст, вподобайки, 3 останні коментарі); сервер без post: рядком, як раніше
        for (Forum.Topic t : topics) rows.add(newsOnly && t.post != null ? new NewsCard(t) : new TopicRow(t));
        list.show(rows);
        list.revalidate();
        list.repaint();
    }

    private void write() {
        if (!CommunityDock.needLogin()) return;
        ForumCompose.open(window(), newsOnly ? Forum.NEWS : board, null, null, null, tid -> {
            loadedAt = 0;
            mineOnly = false;
            labels();
            reload();
            openTopic(tid);
        });
    }

    /** Шматок рядка під назвою теми: текст і колір. */
    private static final class Bit {
        final String text;
        final Color color;
        final boolean bold;
        /** 22.12.2026: значок перед текстом (око переглядів), null: без нього. */
        final Icon icon;

        Bit(String text, Color color, boolean bold) {
            this(text, color, bold, null);
        }

        Bit(String text, Color color, boolean bold, Icon icon) {
            this.text = text;
            this.color = color;
            this.bold = bold;
            this.icon = icon;
        }
    }

    /** 22.12.2026: перегляди теми, свіжі після відкриття (сервер щойно зарахував), інакше зі списку. */
    static final Map<Long, Integer> TOPIC_VIEWS = new java.util.concurrent.ConcurrentHashMap<Long, Integer>();

    /** 23.12.2026: стан відкритої теми після своєї дії (рішення, статус, закріплення, голос): рядок у списку показував старий, доки не звіриться. */
    private final Map<Long, Forum.Topic> now = new java.util.HashMap<Long, Forum.Topic>();

    private Forum.Topic now(Forum.Topic t) {
        Forum.Topic n = now.get(t.tid);
        return n == null ? t : n;
    }

    static int views(Forum.Topic t) {
        Integer v = TOPIC_VIEWS.get(t.tid);
        return v == null ? t.views : Math.max(v, t.views);
    }

    /** Під назвою: стан теми кольором, дошка, решта спокійно. {@code time} null: без часу. */
    private static List<Bit> bits(Forum.Topic t, boolean withBoard, String time) {
        return bits(t, withBoard, time, false);
    }

    /** {@code fresh}: є непрочитані відповіді, їх число кольором. */
    private static List<Bit> bits(Forum.Topic t, boolean withBoard, String time, boolean fresh) {
        LookTheme.Palette p = LookTheme.palette();
        List<Bit> l = new ArrayList<Bit>();
        if (t.pinned) l.add(new Bit(tr("community.forum.pinned"), p.text2, true));
        if (t.solved > 0) l.add(new Bit(tr("community.forum.solved"), AccountUi.ONLINE, true));
        if (!t.status.isEmpty()) l.add(new Bit(tr("community.forum.status." + t.status), "done".equals(t.status) ? AccountUi.ONLINE
                : "planned".equals(t.status) ? p.info : p.text2, true));
        if (t.closed) l.add(new Bit(tr("community.forum.closed"), p.text3, true));
        if (withBoard) l.add(new Bit(tr("community.forum.board." + t.board), p.text3, false));
        if (time != null) l.add(new Bit(time, p.text3, false));
        if (Forum.IDEAS.equals(t.board) && t.votes > 0) l.add(new Bit(tr("community.forum.votes", t.votes), p.text3, false));
        // 22.12.2026: відповіді поруч з переглядами; на сторінці теми (без часу) їх уже показує заголовок «Відповіді (N)»
        if (time != null && t.replies > 0) l.add(new Bit(String.valueOf(t.replies), fresh ? p.accentText : p.text2, true, new FunIcon(FunIcon.Kind.CHAT, 15)));
        if (views(t) > 0) l.add(new Bit(String.valueOf(views(t)), p.text3, false, new FunIcon(FunIcon.Kind.VIEWS, 15)));
        if (t.discord) l.add(new Bit("Discord", p.text3, false));
        return l;
    }

    private static Font face(float size, boolean bold) {
        return Fonts.derive(UIManager.getFont("Label.font"), bold ? Font.BOLD : Font.PLAIN, size);
    }

    private static void draw(Graphics2D g, List<Bit> l, float size, int x, int y, int w) {
        int end = x + w;
        for (int i = 0; i < l.size(); i++) {
            Bit b = l.get(i);
            if (i > 0) {
                if (end - x < 48) return; // далі влізла б лише крапка чи дві літери
                g.setColor(LookTheme.palette().text3);
                g.fillOval(x + 6, y - 5, 3, 3);
                x += 15;
            }
            g.setFont(face(size, b.bold));
            FontMetrics fm = g.getFontMetrics();
            if (b.icon != null) {
                b.icon.paintIcon(null, g, x, y - b.icon.getIconHeight() + 2);
                x += b.icon.getIconWidth() + 4;
            }
            String s = HubView.cut(b.text, fm, end - x);
            g.setColor(b.color);
            g.drawString(s, x, y);
            x += fm.stringWidth(s);
        }
    }

    /** До {@code max} рядків завширшки {@code w}, останній скорочено. */
    static List<String> lines(String text, FontMetrics fm, int w, int max) {
        List<String> out = new ArrayList<String>();
        String rest = text.trim();
        while (!rest.isEmpty()) {
            if (out.size() == max - 1 || fm.stringWidth(rest) <= w) {
                out.add(HubView.cut(rest, fm, w));
                break;
            }
            int end = 1;
            while (end < rest.length() && fm.stringWidth(rest.substring(0, end + 1)) <= w) end++;
            int space = rest.lastIndexOf(' ', end);
            int at = space > 0 ? space : end;
            out.add(rest.substring(0, at).trim());
            rest = rest.substring(at).trim();
        }
        return out;
    }

    /** Рядок теми: аватар, назва, початок тексту, стан, дошка і час; праворуч скільки відповідей. */
    private final class TopicRow extends JComponent implements DockFlow.Card {
        private static final int PAD = 11, TW = 76, TH = 44;
        private final Forum.Topic t;
        private final Icon face;
        /** Аватар і лівий край тексту (значок сам знає свій розмір з масштабом). */
        private final int PIC, X;
        private boolean hover;
        private int fitW = -1, fitView;
        private List<String> lead = Collections.emptyList();
        private Icon small;
        private List<String> title = Collections.emptyList();
        private String text = "";

        TopicRow(final Forum.Topic t) {
            this.t = t;
            face = new AccountUi.Avatar(t.by.nick, 32, null, false, t.by.uuid, t.by.avatar);
            PIC = face.getIconWidth();
            X = 10 + PIC + 12;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(t.by.nick);
            MouseAdapter m = new MouseAdapter() {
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) openTopic(t.tid);
                }
            };
            addMouseListener(m);
        }

        /** Підказка з ніком лише над аватаром: над усім рядком вона заважала б читати. */
        @Override
        public String getToolTipText(MouseEvent e) {
            if (tile()) return null; // на плитці нік підписано
            return e.getX() < X ? t.by.nick : null;
        }

        private boolean fresh() {
            return t.unread && !read.contains(t.tid);
        }

        /** 22.12.2026: мініатюра праворуч (скріншот першого допису чи обкладинка публікації), якщо рядок не вузький. */
        private int side(int w) {
            return w >= 300 && t.att != null && (!t.att.shot.isEmpty() || !t.att.pub.isEmpty()) ? TW + 10 : 0;
        }

        private void thumb(Graphics2D g, int x, int h) {
            com.gummer.launcher.look.DevicePixels.draw(g, picture(g, TW, TH, 9), x, (h - TH) / 2, TW, TH);
        }

        // ---- плитка (по 2-3 в ряд): картинка, якщо вона є, назва, початок тексту, унизу автор і стан

        private boolean tile() {
            return list.view() > DockFlow.LIST;
        }

        /** Висота картинки на плитці шириною {@code w}; 0: картинки немає. */
        private int photo(int w) {
            return t.att != null && (!t.att.shot.isEmpty() || !t.att.pub.isEmpty()) ? (w - 12) * 9 / 16 : 0;
        }

        private int tileH(int w) {
            int ph = photo(w);
            return 6 + (ph > 0 ? ph + 4 : 0) + 6 + title.size() * 18 + (lead.isEmpty() ? 0 : 4 + lead.size() * 16) + 12 + 22 + 22;
        }

        private void tile(Graphics2D g, int w, int h) {
            LookTheme.Palette p = LookTheme.palette();
            boolean here = two && open != null && open.tid == t.tid, fresh = fresh();
            g.setColor(DockUi.alpha(Color.WHITE, here ? 38 : hover ? 26 : 14));
            g.fillRoundRect(0, 0, w, h, 16, 16);
            int ph = photo(w), y = 6;
            if (ph > 0) {
                com.gummer.launcher.look.DevicePixels.draw(g, picture(g, w - 12, ph, 12), 6, 6, w - 12, ph);
                y += ph + 4;
            }
            y += 19;
            g.setFont(face(14f, true));
            g.setColor(p.text);
            for (String l : title) {
                g.drawString(l, 10, y);
                y += 18;
            }
            y += 2;
            g.setFont(face(12.5f, false));
            g.setColor(fresh ? p.text : p.text2);
            for (String l : lead) {
                g.drawString(l, 10, y);
                y += 16;
            }
            // автор і стан притиснуті донизу: у сусідніх плиток вони на одному рівні
            if (small == null) small = new AccountUi.Avatar(t.by.nick, 18, null, false, t.by.uuid, t.by.avatar);
            int s = small.getIconWidth(), fy = h - 44;
            small.paintIcon(this, g, 10, fy);
            g.setFont(face(12f, true));
            g.setColor(p.text2);
            g.drawString(HubView.cut(t.by.nick, g.getFontMetrics(), w - 10 - s - 6 - (fresh ? 22 : 10)), 10 + s + 6, fy + s / 2 + 4);
            draw(g, bits(now(t), !newsOnly && (mineOnly || Forum.ALL.equals(board)) && w > 200, CommunityDock.ago("new".equals(sort) || newsOnly ? t.at : t.lastAt), fresh), 11.5f, 10, h - 9, w - 20);
            if (fresh) {
                g.setColor(p.accentText);
                g.fillOval(w - 16, fy + s / 2 - 3, 6, 6);
            }
        }

        private BufferedImage picture(Graphics2D g, int w, int h, int arc) {
            final Forum.Att a = t.att;
            BufferedImage img = !a.shot.isEmpty() ? HubView.Pics.get("f" + a.shot, () -> Forum.file(a.shot, true, 2 * 1024 * 1024), this)
                    : a.pubShot >= 0 ? HubView.Pics.get(a, this) : null;
            return HubView.Round.of(img, w, h, arc, com.gummer.launcher.look.DevicePixels.scale(g), a.shot.isEmpty() ? HubView.icon(a.pubKind) : FunIcon.Kind.CAMERA);
        }

        private void fit(int w) {
            if (w == fitW && fitView == list.view()) return;
            fitW = w;
            fitView = list.view();
            if (tile()) {
                title = lines(say(t.by, t.title), DockUi.metrics(face(14f, true)), w - 20, 3);
                lead = t.text.isEmpty() ? Collections.<String>emptyList() : lines(say(t.by, t.text), DockUi.metrics(face(12.5f, false)), w - 20, photo(w) > 0 ? 2 : 4);
                return;
            }
            int tw = Math.max(60, w - X - 12 - side(w));
            title = lines(say(t.by, t.title), DockUi.metrics(face(14f, true)), tw, 2);
            text = t.text.isEmpty() ? "" : HubView.cut(say(t.by, t.text), DockUi.metrics(face(12.5f, false)), tw);
        }

        @Override
        public int heightFor(int w) {
            fit(w);
            if (tile()) return tileH(w);
            return Math.max(PIC + 2 * PAD, 2 * PAD + title.size() * 19 + (text.isEmpty() ? 0 : 18) + 17);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            fit(w);
            if (tile()) {
                tile(g, w, h);
                g.dispose();
                return;
            }
            boolean here = two && open != null && open.tid == t.tid;
            if (here || hover) {
                g.setColor(here ? DockUi.alpha(Color.WHITE, 30) : DockUi.alpha(Color.WHITE, 14));
                g.fillRoundRect(0, 1, w, h - 2, 12, 12);
            }
            face.paintIcon(this, g, 10, PAD + 1);
            boolean fresh = fresh();
            int y = PAD + 14;
            g.setFont(face(14f, true));
            g.setColor(p.text);
            for (String l : title) {
                g.drawString(l, X, y);
                y += 19;
            }
            if (!text.isEmpty()) {
                g.setFont(face(12.5f, false));
                g.setColor(fresh ? p.text : p.text2);
                g.drawString(text, X, y);
                y += 18;
            }
            draw(g, bits(now(t), !newsOnly && (mineOnly || Forum.ALL.equals(board)), CommunityDock.ago("new".equals(sort) || newsOnly ? t.at : t.lastAt), fresh), 12f, X, y, w - X - 12 - side(w));
            if (side(w) > 0) thumb(g, w - 12 - TW, h);
            if (fresh) { // є нові відповіді
                g.setColor(p.accentText);
                g.fillOval(2, PAD + 1 + PIC / 2 - 3, 6, 6);
            }
            g.setColor(DockUi.alpha(Color.WHITE, 14));
            if (!here && !hover) g.fillRect(X, h - 1, w - X - 6, 1);
            g.dispose();
        }
    }

    /**
     * 21.12.2026 (гаммер: «новинам ГК теж дай можливість ставити лайки і коментувати, але коменти як в фейсбуці - видно
     * тільки останні 3, інші в пості і їх треба відкривати окремо (щоб новини не були "заховані" за коментами)»).
     * Новина у стрічці повністю: назва, текст, скріншоти, серце і «Коментувати»; під нею до 3 останніх коментарів і
     * «Показати всі коментарі (N)», що відкриває новину з усіма коментарями і полем відповіді.
     */
    private final class NewsCard extends JPanel implements DockFlow.Tall {
        private final List<JTextArea> texts = new ArrayList<JTextArea>();
        private final List<Integer> indents = new ArrayList<Integer>();

        /** 22.12.2026: око з переглядами; клік по новині в стрічці (вона вже вся тут) рахує перегляд, раз на картку. */
        private JLabel eye;
        private boolean viewed;

        NewsCard(final Forum.Topic t) {
            super(Mig.of("insets 10 6 14 6, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            final Forum.Post x = t.post;
            JPanel head = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][0:0:,grow,fill]", "[]0[]"));
            head.setOpaque(false);
            Icon face = new AccountUi.Avatar(t.by.nick, 32, null, false, t.by.uuid, t.by.avatar);
            head.add(new JLabel(face), "spany 2, aligny top");
            JTextArea title = text(say(t.by, t.title), 15f, false, 42); // довга назва переноситься, а не обрізається
            title.setFont(Fonts.derive(title.getFont(), Font.BOLD));
            title.setForeground(p.text);
            head.add(title, "wrap, wmin 0");
            JPanel line = new JPanel(new NameFlow());
            line.setOpaque(false);
            line.add(DockUi.plain(t.by.nick + "  •  " + CommunityDock.ago(t.at) + (t.pinned ? "  •  " + tr("community.forum.pinned") : ""), 11f, false, p.text3));
            eye = HubView.viewsLabel(Math.max(1, views(t)));
            eye.setVisible(views(t) > 0);
            line.add(eye);
            head.add(line, "wmin 0");
            add(head, "wmin 0");
            add(text(say(t.by, x.text), 13.5f, false, 0), "wmin 0");
            JPanel auto = t.by.mine() ? null : com.gummer.launcher.look.Say.note(POST, ForumView.this::fill, x.text, t.title);
            if (auto != null) add(auto, "wmin 0, gaptop -2");
            if (!x.shots.isEmpty()) {
                JPanel pics = com.gummer.launcher.look.WrapRow.panel();
                for (String s : x.shots) pics.add(new Thumb(s));
                add(pics, "wmin 0");
            }
            JPanel low = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            low.setOpaque(false);
            low.add(new FeedView.HeartButton(x.liked, x.likes, on -> {
                if (!CommunityDock.needLogin()) return;
                CommunityDock.background(() -> Forum.like(x.pid, on), k -> {
                }, CommunityDock::toastError);
            }));
            if (!t.closed) {
                JButton c = CommunityDock.flat(new JButton(tr("community.news.comment"), new FunIcon(FunIcon.Kind.CHAT, 15)));
                c.setFont(c.getFont().deriveFont(12f));
                c.addActionListener(e -> commentNews(t.tid));
                low.add(c);
            }
            add(low, "wmin 0, gaptop 2");
            for (Forum.Post c : t.last) add(comment(c, p), "wmin 0");
            MouseAdapter seen = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (viewed || !SwingUtilities.isLeftMouseButton(e)) return;
                    viewed = true;
                    CommunityDock.background(() -> Forum.view(t.tid), v -> {
                        TOPIC_VIEWS.put(t.tid, v);
                        eye.setText(String.valueOf(views(t)));
                        eye.setToolTipText(tr("community.forum.views", views(t)));
                        eye.setVisible(views(t) > 0);
                        revalidate();
                        repaint();
                    }, ex -> viewed = false);
                }
            };
            addMouseListener(seen);
            for (JTextArea a : texts) a.addMouseListener(seen);
            if (t.replies > t.last.size()) {
                JButton all = CommunityDock.flat(new JButton(tr("community.news.allComments", t.replies)));
                all.setFont(Fonts.derive(all.getFont(), Font.BOLD, 12f));
                all.setForeground(p.text2);
                all.addActionListener(e -> openTopic(t.tid));
                add(all, "wmin 0, gapleft 30");
            }
        }

        private JTextArea text(String s, float size, boolean dim, int indent) {
            JTextArea a = Selections.clearable(KidUi.said(s, size, dim));
            texts.add(a);
            indents.add(indent);
            return a;
        }

        /** Коментар під новиною: маленький аватар, нік (клік: картка гравця), час і текст. */
        private JPanel comment(final Forum.Post c, LookTheme.Palette p) {
            JPanel r = new JPanel(Mig.of("insets 2 30 0 0, gap 8 0, fillx", "[][0:0:,grow,fill]", "[]0[]"));
            r.setOpaque(false);
            Icon head = new AccountUi.Avatar(c.by.nick, 22, null, false, c.by.uuid, c.by.avatar);
            if (c.discord) {
                r.add(new JLabel(head), "spany 2, aligny top");
            } else {
                AccountUi.Face face = new AccountUi.Face(head, () -> PlayerCard.open(window(), c.by.nick));
                r.add(face, "spany 2, aligny top, " + face.at());
            }
            JLabel n = DockUi.plain(c.by.nick + "   " + CommunityDock.ago(c.at), 11.5f, true, ProfileBadges.nickColor(c.by.badges, p.text2));
            if (!c.discord) {
                n.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                n.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseReleased(MouseEvent e) {
                        PlayerCard.open(window(), c.by.nick);
                    }
                });
            }
            r.add(n, "wrap, wmin 0");
            r.add(text(say(c.by, c.text), 12.5f, false, 30 + 22 + 8), "wmin 0");
            return r;
        }

        @Override
        public int heightFor(int w) {
            boolean moved = false;
            for (int i = 0; i < texts.size(); i++) {
                int tw = Math.max(40, w - 12 - indents.get(i));
                JTextArea a = texts.get(i);
                if (a.getWidth() != tw) {
                    a.setSize(tw, Short.MAX_VALUE);
                    moved = true;
                }
            }
            if (moved) invalidate();
            return getPreferredSize().height;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(DockUi.alpha(Color.WHITE, 18));
            g.fillRect(0, getHeight() - 1, getWidth(), 1);
            g.dispose();
        }
    }

    /** «Коментувати» під новиною: новина з усіма коментарями і курсор одразу в полі. */
    private void commentNews(long tid) {
        if (!CommunityDock.needLogin()) return;
        openTopic(tid);
        SwingUtilities.invokeLater(() -> {
            if (open != null && open.tid == tid) open.input.area.requestFocusInWindow();
        });
    }

    // ------------------------------------------------------------------ сторінка теми

    void openTopic(long tid) {
        openTopic(tid, false);
    }

    /** {@code end}: одразу на останній відповіді (28.12.2026, клік по сповіщенню), тож читаються всі сторінки теми. */
    void openTopic(long tid, boolean end) {
        Toasts.visited("topic:" + tid);
        if (open == null || open.tid != tid) {
            open = new TopicPage(tid);
            itemHost.removeAll();
            itemHost.add(closeBar, BorderLayout.NORTH);
            itemHost.add(open);
        }
        read.add(tid);
        if (end) {
            open.toEnd = true;
            open.loadedPages = Math.max(open.loadedPages, 50);
            open.again = open.busy;
        }
        arrange();
        itemHost.revalidate();
        itemHost.repaint();
        list.repaint();
        open.load();
    }

    /** 22.12.2026: видалені теми; те саме, що у «Збірках» ({@link HubView}): прокручений список показував їх далі. */
    private static final java.util.Set<Long> GONE = new java.util.HashSet<Long>();

    static List<Forum.Topic> left(List<Forum.Topic> l) {
        if (GONE.isEmpty()) return l;
        List<Forum.Topic> out = new ArrayList<Forum.Topic>();
        for (Forum.Topic t : l) if (!GONE.contains(t.tid)) out.add(t);
        return out.size() == l.size() ? l : out;
    }

    /** Тему видалено ({@code forever}) або сховано: зі списку одразу. */
    private void gone(long tid, boolean forever) {
        if (forever) GONE.add(tid);
        topics.removeIf(t -> t.tid == tid);
        fill();
        back();
    }

    private void back() {
        open = null;
        itemHost.removeAll();
        arrange();
        loadedAt = 0;
        refresh();
    }

    private final class TopicPage extends JPanel {
        final long tid;
        final DockFlow body = new DockFlow(100000, 10, 12);
        private final JScrollPane sp = scroll(body);
        private final ChatInput input;
        private final JPanel south = new JPanel(new BorderLayout(6, 0));
        private final JLabel quoteLine = new JLabel();
        private final JLabel attLine = new JLabel();
        private final List<Forum.Post> posts = new ArrayList<Forum.Post>();
        private Forum.Talk talk;
        private long quote;
        private final List<File> shotFiles = new ArrayList<File>();
        private int loadedPages;
        private boolean busy, sending, again, toEnd;

        TopicPage(long tid) {
            super(new BorderLayout());
            this.tid = tid;
            setOpaque(false);
            body.show(Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
            add(sp, BorderLayout.CENTER);
            final DockUi.Round shot = new DockUi.Round(new FunIcon(FunIcon.Kind.CAMERA, 18), 34, null, tr("community.forum.attachShotTip"), null, () -> {
            });
            shot.addActionListener(e -> pickShot(shot));
            input = new ChatInput(tr(newsOnly ? "community.hub.commentHint" : "community.forum.replyHint"), Forum.POST, this::send);
            ChatPics.keepDraft(input.area, "topic." + tid); // 21.12.2026: чернетка відповіді
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(6, 12, 12, 12));
            sp.setBorder(new EmptyBorder(10, 0, 0, 0));
            JPanel lines = new JPanel(Mig.of("insets 0, gap 0 2, wrap 1, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
            lines.setOpaque(false);
            for (JLabel l : new JLabel[]{quoteLine, attLine}) {
                l.setFont(l.getFont().deriveFont(11.5f));
                l.setForeground(LookTheme.palette().text2);
                l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                l.setVisible(false);
                lines.add(l, "wmin 0");
            }
            quoteLine.setToolTipText(tr("community.forum.cancelTip"));
            attLine.setToolTipText(tr("community.forum.cancelTip"));
            quoteLine.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    setQuote(null);
                }
            });
            attLine.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    shotFiles.clear();
                    shotsChanged();
                }
            });
            // 21.12.2026 (гаммер: Ctrl + V скріна з буфера, перетягування картинки, кілька картинок): у поле відповіді
            ForumCompose.acceptImages(input.area, f -> {
                if (!CommunityDock.needLogin() || !ForumCompose.addShot(shotFiles, f)) return;
                shotsChanged();
            });
            south.add(lines, BorderLayout.NORTH);
            JPanel left = new JPanel(new BorderLayout());
            left.setOpaque(false);
            left.add(shot, BorderLayout.SOUTH);
            south.add(left, BorderLayout.WEST);
            south.add(input, BorderLayout.CENTER);
            JPanel right = new JPanel(new BorderLayout());
            right.setOpaque(false);
            right.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("community.send"), null, this::send), BorderLayout.SOUTH);
            south.add(right, BorderLayout.EAST);
            south.setVisible(false);
            add(south, BorderLayout.SOUTH);
        }

        void load() {
            if (busy) return;
            busy = true;
            final int pagesWanted = Math.max(1, loadedPages);
            CommunityDock.background(() -> {
                List<Forum.Talk> all = new ArrayList<Forum.Talk>();
                for (int n = 0; n < pagesWanted; n++) {
                    Forum.Talk t = Forum.topic(tid, n);
                    all.add(t);
                    if (!t.more) break;
                }
                return all;
            }, all -> {
                busy = false;
                if (again) {
                    again = false;
                    load();
                    return;
                }
                posts.clear();
                for (Forum.Talk t : all) posts.addAll(t.posts);
                talk = all.get(all.size() - 1);
                TOPIC_VIEWS.put(talk.topic.tid, talk.topic.views); // 22.12.2026: сервер щойно зарахував перегляд
                now.put(talk.topic.tid, talk.topic);
                list.repaint();
                loadedPages = all.size();
                body.tail(south, !talk.topic.closed || talk.topic.mod);
                List<String> said = new ArrayList<String>();
                if (!talk.topic.by.mine()) said.add(talk.topic.title);
                for (Forum.Post x : posts) {
                    if (!x.by.mine()) said.add(x.text);
                    if (x.quote != null) said.add(x.quote.text);
                }
                if (talk.best != null) said.add(talk.best.text);
                final Runnable show = () -> {
                    build();
                    if (toEnd) {
                        toEnd = false;
                        DockUi.toEnd(body);
                    }
                };
                if (com.gummer.launcher.look.Say.ready(said, POST, 3000, show)) show.run();
            }, ex -> {
                busy = false;
                if (talk == null) body.show(Collections.singletonList(DockFlow.full(empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex), secondary(null, tr("community.back"), ForumView.this::back)))));
                body.revalidate();
                body.repaint();
            });
        }

        private void more() {
            loadedPages++;
            load();
        }

        private void build() {
            final Forum.Topic t = talk.topic;
            LookTheme.Palette p = LookTheme.palette();
            List<Component> rows = new ArrayList<Component>();
            rows.add(new Title(say(t.by, t.title)));
            List<Bit> under = bits(t, !newsOnly, null);
            rows.add(new Under(under));
            rows.add(actions(t));
            for (int i = 0; i < posts.size(); i++) {
                Forum.Post x = posts.get(i);
                boolean first = i == 0; // сторінки дочитуються від першої, тож перший допис завжди перший
                rows.add(new PostView(x, first, false));
                if (first) {
                    if (talk.best != null) rows.add(new PostView(talk.best, false, true));
                    rows.add(new Text(tr(newsOnly ? "community.news.comments" : "community.forum.replies", Math.max(0, talk.total - 1)), 14f, true, p.text));
                    if (talk.total <= 1) rows.add(new Text(tr(newsOnly ? "community.news.noComments" : "community.forum.noReplies"), 12.5f, false, p.text3));
                }
            }
            if (talk.more) rows.add(new AdaptRow(null, 34, secondary(null, tr("community.forum.more"), this::more)));
            if (t.closed) rows.add(new Text(tr("community.forum.closedNote"), 12.5f, false, p.text3));
            body.show(rows);
            body.revalidate();
            body.repaint();
        }

        /** Підписка, голос за пропозицію і меню теми. */
        private JPanel actions(final Forum.Topic t) {
            JPanel b = new JPanel(Mig.of("insets 0, gap 6 0", "", "[34!]"));
            b.setOpaque(false);
            if (Forum.IDEAS.equals(t.board)) {
                final JButton vote = LookUi.secondary(new JButton()); // зелена кнопка на екрані одна, «Нова тема»
                vote.setText(tr(t.voted ? "community.forum.voted" : "community.forum.vote", t.votes));
                KidUi.iconButton(vote, FunIcon.Kind.HEART);
                vote.addActionListener(e -> {
                    if (!CommunityDock.needLogin()) return;
                    CommunityDock.background(() -> Forum.vote(t.tid, !t.voted), n -> load(), CommunityDock::toastError);
                });
                b.add(vote, "wmin 0, shrinkprio 200");
            }
            JButton sub = secondary(FunIcon.Kind.MAIL, tr(t.sub ? "community.forum.unsub" : "community.forum.sub"), () -> {
                if (!CommunityDock.needLogin()) return;
                CommunityDock.background(() -> {
                    Forum.subscribe(t.tid, !t.sub);
                    return null;
                }, r -> {
                    Toasts.done(FunIcon.Kind.MAIL, tr(t.sub ? "community.forum.unsubDone" : "community.forum.subDone"), name(t));
                    load();
                }, CommunityDock::toastError);
            });
            sub.setToolTipText(tr("community.forum.subTip"));
            b.add(sub);
            b.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 34, null, tr("community.share.item"), null, () -> ShareCards.share(window(), "[gctopic:" + t.tid + "]", name(t))));
            if (t.mod || t.news) {
                final DockUi.Round dots = new DockUi.Round(new FunIcon(FunIcon.Kind.SHIELD, 18), 34, null, tr("community.mod.section"), null, () -> {
                });
                dots.addActionListener(e -> modMenu(t, dots));
                b.add(dots);
            }
            return b;
        }

        private void modMenu(final Forum.Topic t, Component at) {
            JPopupMenu m = DockUi.menu();
            if (t.news && Forum.IDEAS.equals(t.board)) {
                JMenu st = DockUi.submenu(m, FunIcon.Kind.CHECK, tr("community.forum.setStatus"));
                for (final String s : Forum.STATUSES) {
                    DockUi.item(st, statusIcon(s), (s.equals(t.status) ? "• " : "") + tr("community.forum.status." + s), () -> act(() -> Forum.status(t.tid, s)));
                }
            }
            if (t.mod) {
                DockUi.item(m, FunIcon.Kind.PIN, tr(t.pinned ? "community.forum.unpin" : "community.forum.pin"), () -> act(() -> Forum.mod(t.tid, t.pinned ? "unpin" : "pin", null)));
                DockUi.item(m, FunIcon.Kind.UNLOCK, tr(t.closed ? "community.forum.open" : "community.forum.close"), () -> act(() -> Forum.mod(t.tid, t.closed ? "open" : "close", null)));
                if (!Forum.NEWS.equals(t.board)) {
                    JMenu mv = DockUi.submenu(m, FunIcon.Kind.FOLDER, tr("community.forum.move"));
                    for (final String bd : Forum.BOARDS) {
                        if (!bd.equals(t.board)) DockUi.item(mv, boardIcon(bd), tr("community.forum.board." + bd), () -> act(() -> Forum.mod(t.tid, "move", bd)));
                    }
                }
                DockUi.separator(m);
                DockUi.item(m, FunIcon.Kind.EYE, tr("community.forum.hideTopic"), () -> {
                    CommunityDock.background(() -> {
                        Forum.mod(t.tid, "hide", null);
                        return null;
                    }, r -> {
                        gone(t.tid, false);
                        Toasts.done(FunIcon.Kind.SHIELD, tr("community.forum.hiddenTitle"), name(t), 12000, new String[]{tr("community.hub.unhide")},
                                k -> CommunityDock.background(() -> {
                                    Forum.mod(t.tid, "unhide", null);
                                    return null;
                                }, x -> reload(), CommunityDock::toastError));
                    }, CommunityDock::toastError);
                });
                DockUi.item(m, FunIcon.Kind.TRASH, tr("community.forum.deleteTopic"), () -> ModTools.remove(window(), "topic", String.valueOf(t.tid),
                        tr("community.forum.deleteTopic"), tr("community.mod.removeTopicAsk", name(t), t.by.nick), null, () -> gone(t.tid, true)));
            }
            DockUi.showInside(m, at, 0, at.getHeight() + 2);
        }

        private void act(final Act a) {
            CommunityDock.background(() -> {
                a.run();
                return null;
            }, r -> {
                loadedAt = 0;
                load();
            }, CommunityDock::toastError);
        }

        void setQuote(Forum.Post x) {
            quote = x == null ? 0 : x.pid;
            quoteLine.setText(x == null ? "" : tr("community.forum.quoteLine", x.by.nick));
            quoteLine.setVisible(x != null);
            if (x != null) input.area.requestFocusInWindow();
            south.revalidate();
        }

        private void pickShot(AbstractButton b) {
            if (!CommunityDock.needLogin()) return;
            ForumCompose.shotMenu(b, window(), true, f -> {
                if (ForumCompose.addShot(shotFiles, f)) shotsChanged();
            });
        }

        /** Рядок над полем: які скріншоти прикріплено. */
        private void shotsChanged() {
            attLine.setText(shotFiles.isEmpty() ? " " : tr(shotFiles.size() == 1 ? "community.forum.attLine" : "community.forum.attLines", ForumCompose.names(shotFiles)));
            attLine.setVisible(!shotFiles.isEmpty());
            south.revalidate();
            south.repaint();
        }

        /** 23.12.2026: своє повідомлення лишалось під нижнім краєм, видно було лише нове число. Після надсилання сторінка стає на нього. */
        private void sent() {
            toEnd = true;
            if (busy) again = true; // саме йде планове оновлення: воно ще без цього повідомлення
            else load();
        }

        private void send() {
            final String text = input.area.getText().trim();
            if (text.isEmpty() || sending || !CommunityDock.needLogin()) return;
            sending = true;
            final List<File> shots = new ArrayList<File>(shotFiles);
            final long q = quote;
            CommunityDock.background(() -> {
                List<String> atts = new ArrayList<String>();
                for (File f : shots) atts.add(Forum.attach(false, ForumCompose.readShot(f)));
                return Forum.reply(tid, text, q, String.join(",", atts), null);
            }, pid -> {
                sending = false;
                if (text.equals(input.area.getText().trim())) input.area.setText("");
                shotFiles.clear();
                shotsChanged();
                setQuote(null);
                loadedPages = Math.max(loadedPages, (talk == null ? 1 : talk.total) / 40 + 1);
                sent();
            }, ex -> {
                sending = false;
                CommunityDock.toastError(ex);
            });
        }

        /** Допис: автор, час, текст, цитата, вкладення; кнопки «Відповісти», серце і меню. */
        private final class PostView extends JPanel implements DockFlow.Tall {
            private final javax.swing.text.JTextComponent text;
            private JTextArea quoteText;
            private final Forum.Post x;
            private final boolean first;
            /** Рішення вгорі теми («Допомога»): на зеленому тлі, з підписом. */
            private final boolean answer;
            private final int pad, faceW;
            private final JComponent extra;
            private JPanel buttons;

            PostView(final Forum.Post x, final boolean first, final boolean answer) {
                super(Mig.of(answer ? "insets 10 12 8 12, gap 8 2, fillx" : "insets 6 0 10 0, gap 8 2, fillx", "[][0:0:,grow,fill][pref!]", ""));
                this.x = x;
                this.first = first;
                this.answer = answer;
                pad = answer ? 24 : 0;
                setOpaque(false);
                LookTheme.Palette p = LookTheme.palette();
                if (answer) {
                    JLabel l = DockUi.plain(tr("community.forum.solution", x.by.nick), 13f, true, AccountUi.ONLINE);
                    l.setIcon(new FunIcon(FunIcon.Kind.CHECK, 16));
                    l.setIconTextGap(6);
                    add(l, "spanx, wmin 0, wrap 8");
                }
                Icon face = new AccountUi.Avatar(x.by.nick, 28, null, false, x.by.uuid, x.by.avatar);
                faceW = face.getIconWidth();
                if (x.discord) {
                    add(new JLabel(face), "spany 2, aligny top");
                } else {
                    AccountUi.Face head = new AccountUi.Face(face, () -> PlayerCard.open(window(), x.by.nick));
                    add(head, "spany 2, aligny top, " + head.at());
                }
                JPanel nick = new JPanel(new NameFlow());
                nick.setOpaque(false);
                JLabel n = DockUi.plain(x.by.nick, 12.5f, true, ProfileBadges.nickColor(x.by.badges, p.text));
                if (!x.discord) {
                    n.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    n.addMouseListener(new MouseAdapter() {
                        @Override
                        public void mouseReleased(MouseEvent e) {
                            PlayerCard.open(window(), x.by.nick);
                        }
                    });
                }
                nick.add(n);
                ProfileBadges.addIcons(nick, x.by.badges, 13);
                if (!answer && talk.topic.solved == x.pid) nick.add(spaced(new FunIcon(FunIcon.Kind.CHECK, 14))); // це рішення теми
                nick.add(Box.createHorizontalStrut(8));
                JLabel when = CommunityDock.agoLabel("", x.at, 11.5f);
                when.setText(when.getText() + (x.edited > 0 ? "  " + tr("community.forum.edited") : "") + (x.discord ? "  •  Discord" : ""));
                nick.add(when);
                add(nick, "wmin 0");
                final DockUi.Round dots = new DockUi.Round(new FunIcon(FunIcon.Kind.WRENCH, 15), 26, null, tr("community.hub.moreTip"), null, () -> {
                });
                dots.addActionListener(e -> menu(dots));
                add(dots, "wrap");
                JPanel col = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[0:0:,grow,fill]", ""));
                col.setOpaque(false);
                if (x.quote != null) {
                    quoteText = KidUi.said("↪ " + x.quote.nick + ": " + com.gummer.launcher.look.Say.now(x.quote.text, POST), 11.5f, true);
                    col.add(quoteText, "wmin 0");
                }
                text = Selections.clearable(KidUi.words(say(x.by, x.text), first ? 14f : 13f));
                col.add(text, "wmin 0");
                final Runnable redo = () -> {
                    build();
                    if (first) fill(); // і назва в списку поруч
                };
                JPanel auto = x.by.mine() ? null : first ? com.gummer.launcher.look.Say.note(POST, redo, x.text, talk.topic.title) : com.gummer.launcher.look.Say.note(POST, redo, x.text);
                if (auto != null) col.add(auto, "wmin 0");
                extra = attachments();
                if (extra != null) col.add(extra, "wmin 0");
                JPanel low = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
                low.setOpaque(false);
                low.add(new FeedView.HeartButton(x.liked, x.likes, on -> {
                    if (!CommunityDock.needLogin()) return;
                    CommunityDock.background(() -> Forum.like(x.pid, on), k -> {
                    }, CommunityDock::toastError);
                }));
                if (!talk.topic.closed || talk.topic.mod) {
                    JButton r = CommunityDock.flat(new JButton(tr("community.forum.reply"), new FunIcon(FunIcon.Kind.REPLY, 15)));
                    r.setFont(r.getFont().deriveFont(12f));
                    r.addActionListener(e -> setQuote(quote == x.pid ? null : x)); // повторний клік прибирає цитату
                    low.add(r);
                }
                col.add(low, "wmin 0");
                add(col, "spanx 2, wmin 0");
            }

            private JComponent attachments() {
                if (x.shots.isEmpty() && x.log.isEmpty() && x.pub.isEmpty()) return null;
                // скрін своїм рядком, кнопки під ним; довга назва збірки у вузькій панелі переносить кнопку нижче
                JPanel all = new JPanel(Mig.of("insets 4 0 4 0, wrap 1, gap 0 8, fillx", "[0:0:,grow,fill]", ""));
                all.setOpaque(false);
                if (!x.shots.isEmpty()) { // 21.12.2026: до 4 скріншотів, рядком з переносом
                    JPanel pics = com.gummer.launcher.look.WrapRow.panel();
                    for (String s : x.shots) pics.add(new Thumb(s));
                    all.add(pics, "wmin 0");
                }
                JPanel a = com.gummer.launcher.look.WrapRow.panel();
                if (!x.log.isEmpty()) {
                    JButton b = LookUi.secondary(new JButton(tr("community.forum.logButton", Math.max(1, x.logSize / 1024))));
                    KidUi.iconButton(b, FunIcon.Kind.FOLDER);
                    b.addActionListener(e -> ForumCompose.showLog(window(), x.log));
                    a.add(b);
                }
                if (!x.pub.isEmpty()) all.add(pubCard(x.att), "wmin 0");
                if (a.getComponentCount() > 0) all.add(buttons = a, "wmin 0");
                return all;
            }

            private void menu(Component at) {
                JPopupMenu m = DockUi.menu();
                final Forum.Topic t = talk.topic;
                boolean mine = x.by.mine() && !x.discord;
                DockUi.item(m, FunIcon.Kind.REPLY, tr("community.forum.reply"), () -> setQuote(x));
                DockUi.item(m, FunIcon.Kind.COPY, tr("community.forum.copy"), () ->
                        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(BuildShare.plain(say(x.by, x.text))), null));
                if (Forum.HELP.equals(t.board) && !first && (t.mine || t.mod)) {
                    boolean best = t.solved == x.pid;
                    DockUi.item(m, FunIcon.Kind.CHECK, tr(best ? "community.forum.unbest" : "community.forum.best"), () -> act(() -> Forum.solve(t.tid, best ? 0 : x.pid)));
                }
                if (mine) {
                    DockUi.item(m, FunIcon.Kind.PENCIL, tr("community.forum.edit"), () ->
                            ForumCompose.edit(window(), x.pid, x.text, first ? t.title : null, () -> load()));
                }
                if (mine || t.mod) {
                    DockUi.item(m, FunIcon.Kind.TRASH, tr(first ? "community.forum.deleteTopic" : "community.forum.delete"), () -> {
                        if (JOptionPane.showConfirmDialog(window(), tr(first ? "community.forum.deleteTopicAsk" : "community.forum.deleteAsk"),
                                tr("community.forum.delete"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
                        CommunityDock.background(() -> Forum.delete(x.pid), gone -> {
                            if (gone) gone(tid, true);
                            else load();
                        }, CommunityDock::toastError);
                    });
                }
                if (!mine) {
                    DockUi.item(m, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> {
                        if (!CommunityDock.needLogin()) return;
                        final String why = CommunityDock.askReason(window(), tr("community.report.titleMsg", x.by.nick), "«" + x.text + "»");
                        if (why != null) CommunityDock.background(() -> {
                            Forum.report(x.pid, why);
                            return null;
                        }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
                    });
                }
                DockUi.showInside(m, at, 0, at.getHeight() + 2);
            }

            @Override
            public int heightFor(int w) {
                int tw = Math.max(40, w - pad - faceW - 8);
                if (quoteText != null && quoteText.getWidth() != tw) quoteText.setSize(tw, Short.MAX_VALUE); // цитата теж переноситься
                if (buttons != null && buttons.getWidth() != tw) { // і ряд кнопок вкладень: інакше висота за старою шириною
                    buttons.setSize(tw, Math.max(1, buttons.getHeight()));
                    buttons.invalidate();
                }
                return wrapped(this, text, tw);
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                if (answer) { // рамки лише через look.Edge, як усюди в лаунчері
                    com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 16, DockUi.alpha(AccountUi.ONLINE, 30), DockUi.alpha(AccountUi.ONLINE, 110));
                } else {
                    g.setColor(DockUi.alpha(Color.WHITE, first ? 26 : 14));
                    g.fillRect(first ? 0 : 36, getHeight() - 1, getWidth() - (first ? 0 : 36), 1);
                }
                g.dispose();
            }
        }
    }

    private static JLabel spaced(Icon i) {
        JLabel l = new JLabel(i);
        l.setBorder(new EmptyBorder(0, 6, 0, 0));
        return l;
    }

    /** Назва теми. */
    private final class Title extends JPanel implements DockFlow.Tall {
        private final JTextArea t;

        Title(String s) {
            super(new BorderLayout(8, 0));
            setOpaque(false);
            // 23.12.2026: назви, описи і коментарі гравців: KidUi.text вирізав з них емодзі і все в <дужках>
            t = Selections.clearable(KidUi.said(s, 18f, false));
            t.setFont(Fonts.derive(t.getFont(), Font.BOLD));
            t.setForeground(LookTheme.palette().text);
            add(t, BorderLayout.CENTER);
        }

        @Override
        public int heightFor(int w) {
            return wrapped(this, t, w);
        }
    }

    /** Рядок під назвою теми: стан, дошка, перегляди. */
    private static final class Under extends JComponent implements DockFlow.Tall {
        private final List<Bit> l;

        Under(List<Bit> l) {
            this.l = l;
        }

        @Override
        public int heightFor(int w) {
            return 16;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            draw(g, l, 12f, 0, 12, getWidth());
            g.dispose();
        }
    }

    /** 22.12.2026: публікація в дописі: обкладинка, назва, що це і чиє; клік відкриває її сторінку. */
    private static JComponent pubCard(final Forum.Att a) {
        LookTheme.Palette p = LookTheme.palette();
        DockUi.Row r = new DockUi.Row(Mig.of("insets 6 8 6 12, gap 12 0", "[96!][0:0:300,grow,fill]", ""), () -> CommunityDock.openPub(a.pub));
        JComponent pic = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.of(a.pubShot < 0 ? null : HubView.Pics.get(a, this), getWidth(), getHeight(), 10,
                        com.gummer.launcher.look.DevicePixels.scale(g), HubView.icon(a.pubKind)), 0, 0, getWidth(), getHeight());
                g.dispose();
            }
        };
        r.add(pic, "w 96!, h 54!");
        JPanel col = new JPanel(Mig.of("insets 0, gap 0 2, wrap 1, fillx", "[0:0:,grow,fill]", ""));
        col.setOpaque(false);
        col.add(DockUi.plain(a.pubTitle, 13.5f, true, p.text), "wmin 0");
        String what = HubView.one(a.pubKind);
        col.add(DockUi.plain(what + (a.pubBy.isEmpty() ? "" : "  •  " + a.pubBy), 12f, false, p.text3), "wmin 0");
        r.add(col, "wmin 0, aligny center");
        r.setToolTipText(tr("profile.works.open"));
        return r;
    }

    /** Мініатюра скріна допису; клік відкриває його на весь екран. */
    private final class Thumb extends JComponent {
        private final String aid;
        private BufferedImage img;
        private boolean loading;

        Thumb(String aid) {
            this.aid = aid;
            setPreferredSize(new Dimension(192, 108));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            BufferedImage c = THUMBS.get(aid);
            if (c != null) img = c;
            loading = c == null;
            if (loading) CommunityDock.background(() -> ImageIO.read(new ByteArrayInputStream(Forum.file(aid, true, 2 * 1024 * 1024))), i -> {
                if (i != null) THUMBS.put(aid, i);
                img = i;
                loading = false;
                repaint();
            }, ex -> loading = false);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || BuildShare.launcher == null) return;
                    CommunityDock.background(() -> {
                        File dir = new File(BuildShare.launcher.getTemporaryDir(), "forum-shots");
                        dir.mkdirs();
                        File f = new File(dir, aid + ".jpg");
                        if (!f.isFile()) java.nio.file.Files.write(f.toPath(), Forum.file(aid, false, 8 * 1024 * 1024));
                        return new File[]{f};
                    }, fs -> ScreenshotViewer.show(window(), fs, 0, n -> img), CommunityDock::toastError);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            if (img != null) {
                com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.of(img, w, h, 12, com.gummer.launcher.look.DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, w, h);
            } else {
                if (loading) Loads.pending(() -> !loading);
                g.setColor(DockUi.alpha(Color.WHITE, 20));
                g.fillRoundRect(0, 0, w, h, 12, 12);
            }
            g.dispose();
        }
    }

    private static final Map<String, BufferedImage> THUMBS = Collections.synchronizedMap(new java.util.LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
            return size() > 80;
        }
    });

    private interface Act {
        void run() throws Exception;
    }

    /** Текст на всю ширину з переносом. */
    private static final class Text extends JPanel implements DockFlow.Tall {
        private final JTextArea t;

        Text(String s, float size, boolean bold, Color fg) {
            super(new BorderLayout());
            setOpaque(false);
            t = KidUi.said(s, size, false);
            if (bold) t.setFont(Fonts.derive(t.getFont(), Font.BOLD));
            t.setForeground(fg);
            add(t);
        }

        @Override
        public int heightFor(int w) {
            return wrapped(this, t, w);
        }
    }
}
