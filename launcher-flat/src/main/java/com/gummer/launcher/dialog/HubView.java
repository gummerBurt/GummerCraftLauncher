/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.modrinth.HubPack;
import com.gummer.launcher.account.Feed;
import com.gummer.launcher.account.Find;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.PlayingNow;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.account.Shots;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.UiPlace;
import com.gummer.launcher.manage.InstanceArt;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.InstanceList;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026 (гаммер: «Збірки як ігри в стім - оце топ ... Кожна збірка - як плитка де автор пише назву, опис, скріни,
 * гравці можуть ставити на них лайки і коменти і ставити собі однією кнопкою. Ту ж майстерню куди гравці будуть
 * викладати свої кастомізації інтерфейсів»): розділ «Спільнота» з вкладками збірок та інтерфейсів, сторінка публікації
 * всередині панелі. Публікує {@link HubPublish}.
 * <p>
 * 21.12.2026 (гаммер: «Переробити за макетом»): спокійні вкладки з підкресленням ({@link DockTabs}), пошук і «Опублікувати»
 * в рядку заголовка панелі, зверху «Вибір редакції» ({@link Pick}, обирає гаммер), у плитках велика картинка без рамки
 * довкола і без нулів.
 */
final class HubView extends DockView {
    /** 25.12.2026: чужі слова мовою лаунчера ({@link com.gummer.launcher.look.Say}). */
    private static String say(Hub.By by, String text) {
        return by.mine() ? text : com.gummer.launcher.look.Say.now(text, POST);
    }

    private static final String POST = com.gummer.launcher.manage.DescTranslate.POST;

    /** Назва публікації для показу; у файлах, запитах і порівняннях лишається {@code i.title}. */
    static String name(Hub.Item i) {
        return com.gummer.launcher.look.Say.title(i.title, i.by.mine());
    }

    /** Чужі назви, які треба перекласти перед показом. */
    static List<String> names(java.util.Collection<Hub.Item> l) {
        List<String> out = new ArrayList<String>();
        for (Hub.Item i : l) if (!i.by.mine()) out.addAll(com.gummer.launcher.look.Say.titles(i.title));
        return out;
    }


    private static final String[] SORTS = {Find.TOP, Find.ALL, Find.RATE, Find.NEW, Find.GOT};
    /** Лише мої публікації ({@link Hub#mine}), поруч з {@link Find#FRIENDS} і {@link Find#LIKED}. */
    private static final String MINE = "mine";
    /** Стільки часу після публікації плитка без вподобайок підписана «Новинка». */
    private static final long FRESH_SEC = 30L * 86400;
    /** 20.12.2026: третя вкладка, скріни з профілів гравців ({@link Shots}). */
    private static final String SHOTS = "shots";

    /*
     * 21.12.2026 (гаммер: «В спільноті за прикладом з Обговорення зроби для широкої розгорнутої панелі розділення на два
     * екрана. Клацнув збірку - на другій половині екрана її бачиш. Так само інтерфейси та скріншоти»): як у ForumView,
     * від ширини SPLIT список ліворуч, а збірка, інтерфейс чи скріншот праворуч; у вузькій панелі сторінка на всю панель.
     */
    /** Від такої ширини список і сторінка стоять поруч. */
    private static final int SPLIT = 760;
    private final JPanel list = new JPanel(new BorderLayout());
    private final JPanel pages = new JPanel(null) {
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
    /** Список і сторінка зараз поруч. */
    private boolean two;
    private final DockFlow grid = new DockFlow(236, 16, 14);
    private final JScrollPane gridScroll = scroll(grid);
    private final DockTabs tabs = new DockTabs(true, this::tab);
    private final DockTabs.Order order = new DockTabs.Order(this::sortMenu);
    private final JTextField search = com.gummer.launcher.look.SearchFocus.of(AccountUi.field(new JTextField(), tr("community.hub.search")));
    private final HubFilters filters;
    private final HeadButton action = new HeadButton(this::act);
    private final Timer searchDelay = new Timer(450, e -> turned());
    private final JPanel itemHost = new JPanel(new BorderLayout());
    /** Хрестик над сторінкою, коли вона поруч зі списком. */
    private final JPanel closeBar = DockUi.closeBar(this::back);

    private String kind = Hub.BUILD, sort = SORTS[0];
    /** Чиї публікації: усіх (""), {@link #MINE}, друзів чи вподобані. */
    private String from = Find.ANY;
    private boolean active, busy, more;
    private int page, seq;
    private long loadedAt;
    private final List<Hub.Item> items = new ArrayList<Hub.Item>();
    /** «Вибір редакції» цієї вкладки. */
    private Hub.Item pick;
    /** 22.12.2026: гравець сам обрав порядок; зараз показано полицю «Нові» (див. {@link #fill}). */
    private boolean sortPicked, shelf;
    private static final Set<String> LIKED = new HashSet<String>();
    /** 21.12.2026: «Моя колекція» (спільна для обох HubView: «Спільнота» і «Моя колекція»). */
    private static final Set<String> SAVED = new HashSet<String>();
    /** 21.12.2026: цей HubView показує «Мою колекцію» (окремий розділ смуги під «Спільнотою»). */
    private final boolean coll;
    /** Колекцію змінено (зберегли чи прибрали): розділ «Моя колекція» перезавантажиться, коли його відкриють. */
    private static volatile long savedAt;
    private long savedSeen;
    /** 21.12.2026: мої оцінки (id → зірки) і свіжі числа після моєї оцінки, поки список не перезавантажено. */
    private static final java.util.Map<String, Integer> RATED = new java.util.HashMap<String, Integer>();
    private static final java.util.Map<String, com.gummer.launcher.account.Rating> RATES = new java.util.HashMap<String, com.gummer.launcher.account.Rating>();
    private String likedFor = "";
    private ItemPage open;
    private ShotPage shotOpen;
    private final List<Shots.Shot> shots = new ArrayList<Shots.Shot>();
    /** Лайк чи коментар деінде (профіль, сторінка скріна): плитки перемальовуються з новими числами. */
    private final Runnable shotSync = () -> SwingUtilities.invokeLater(grid::repaint);

    HubView() {
        this(false);
    }

    HubView(boolean coll) {
        this.coll = coll;
        filters = new HubFilters(this::turned, !coll);
        shelf = !coll && LauncherPrefs.getBoolean(PREF_SHELF, false);
        pages.setOpaque(false);
        list.setOpaque(false);
        setBorder(sheet());
        tabs.tab(Hub.BUILD, FunIcon.Kind.BOX, tr("community.hub.builds"));
        tabs.tab(Hub.SCHEM, FunIcon.Kind.BLUEPRINT, tr("community.schem.tab"));
        tabs.tab(Hub.SKIN, FunIcon.Kind.SKIN, tr("community.skin.tab")); // 27.12.2026
        tabs.tab(Hub.LOOK, FunIcon.Kind.PALETTE, tr("community.hub.looks")); // 22.12.2026 (гаммер): «Інтерфейси збірок»
        if (!coll) {
            tabs.tab(SHOTS, FunIcon.Kind.CAMERA, tr("community.hub.shots"));
        }
        tabs.order(order);
        grid.view(DockFlow.saved(PREF_VIEW, DockFlow.AUTO));
        tabs.setBorder(new EmptyBorder(8, 8, 10, 10));
        search.putClientProperty("FlatLaf.style", "arc: 999; margin: 4,8,4,8");
        search.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
        search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        ((AbstractDocument) search.getDocument()).setDocumentFilter(new CommunityDock.Limit(40));
        searchDelay.setRepeats(false);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                searchDelay.restart();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                if (search.getText().trim().isEmpty()) {
                    searchDelay.stop();
                    turned();
                } else {
                    searchDelay.restart();
                }
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(tabs, BorderLayout.NORTH);
        north.add(filters, BorderLayout.CENTER);
        list.add(north, BorderLayout.NORTH);
        gridScroll.setBorder(new EmptyBorder(0, 0, 8, 0));
        list.add(gridScroll, BorderLayout.CENTER);
        final JScrollBar bar = gridScroll.getVerticalScrollBar();
        bar.addAdjustmentListener(e -> {
            if (more && !busy && bar.getValue() > 0 && bar.getValue() + bar.getVisibleAmount() > bar.getMaximum() - 500) load(page + 1);
        });
        pages.add(list);
        itemHost.setOpaque(false);
        itemHost.setVisible(false);
        pages.add(itemHost);
        pages.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                arrange();
            }
        });
        add(pages, BorderLayout.CENTER);
        tabs.select(kind);
        labels();
        arrows(this, WHEN_IN_FOCUSED_WINDOW);
    }

    /** Відкрити вкладку, як клік по ній (з «Головної»). */
    void showKind(String k) {
        if (k.equals(kind)) return;
        tabs.select(k);
        tab(k);
    }

    // ------------------------------------------------------------------ клавіші

    /** 21.12.2026: стрілки ліворуч і праворуч гортають скріншоти збірки, а на сторінці скріншота сусідні зі списку. */
    private void arrows(JComponent c, int when) {
        for (final int step : new int[]{-1, 1}) {
            c.getInputMap(when).put(KeyStroke.getKeyStroke(step < 0 ? "LEFT" : "RIGHT"), "gc.step" + step);
            c.getActionMap().put("gc.step" + step, new AbstractAction() {
                @Override
                public boolean isEnabled() {
                    return canStep();
                }

                @Override
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    com.gummer.launcher.look.FocusVisible.quiet();
                    if (open != null) open.step(step);
                    else openShot(shots.get((shotAt() + step + shots.size()) % shots.size()).sid);
                }
            });
        }
    }

    private int shotAt() {
        for (int i = 0; shotOpen != null && i < shots.size(); i++) if (shots.get(i).sid.equals(shotOpen.sid())) return i;
        return -1;
    }

    private boolean canStep() {
        if (!isShowing() || open == null && shotOpen == null) return false;
        Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (f instanceof javax.swing.text.JTextComponent) return false;
        // вибір деінде у вікні (список збірок, вкладки): його стрілки
        if (f != null && !(f instanceof JRootPane) && !(f instanceof Window) && !SwingUtilities.isDescendingFrom(f, this)) return false;
        return open != null ? open.info != null && open.info.item.shots.length > 1 : shots.size() > 1 && shotAt() >= 0;
    }

    /** Після кліку по плитці клавіші належать сторінці. */
    private static void keysTo(final JComponent page) {
        page.setFocusable(true);
        SwingUtilities.invokeLater(page::requestFocusInWindow);
    }

    // ------------------------------------------------------------------ що встановлено

    /** Моя збірка з публікації: немає, є, є старша версія. */
    private static final int NONE = 0, HERE = 1, OLD = 2;

    /** Встановлені публікації: номер -> збірка (сама збірка, а не її копія), а для схематик збірка, у яку її додано. */
    private static Map<String, Instance> mineAll() {
        Map<String, Instance> m = new java.util.HashMap<String, Instance>();
        Launcher l = BuildShare.launcher;
        if (l != null) for (int i = 0; i < l.getInstances().size(); i++) {
            Instance in = l.getInstances().get(i);
            String id = in.isLocal() ? HubPack.idOf(in) : "";
            if (!id.isEmpty() && (!m.containsKey(id) || m.get(id).isCopy())) m.put(id, in);
        }
        if (l != null) m.putAll(com.gummer.launcher.schem.SchemFiles.where(l));
        return m;
    }

    private static int mark(Hub.Item i, Map<String, Instance> all) {
        Instance in = i.isLook() || i.isSkin() ? null : all.get(i.id);
        return in == null ? NONE : i.isBuild() && i.ver > HubPack.versionOf(in) ? OLD : HERE;
    }

    /** Позначки на плитках: після встановлення, оновлення і повернення в розділ. */
    private void marks() {
        if (SHOTS.equals(kind)) return;
        Map<String, Instance> all = mineAll();
        for (Component c : grid.getComponents()) if (c instanceof Tile) ((Tile) c).mark(mark(((Tile) c).item, all));
        Component first = grid.getComponentCount() > 0 ? grid.getComponent(0) : null;
        if (first instanceof Pick && ((Pick) first).state != mark(((Pick) first).item, all)) fill();
    }

    // ------------------------------------------------------------------ заголовок панелі

    @Override
    boolean compactHead() {
        return true;
    }

    @Override
    JTextField headSearch() {
        return search;
    }

    @Override
    boolean searchOn() {
        return !coll && !MINE.equals(from);
    }

    @Override
    HeadButton headAction() {
        return coll ? null : action;
    }

    @Override
    boolean canBack() {
        return open != null || shotOpen != null;
    }

    @Override
    void goBack() {
        back();
    }

    /** 21.12.2026: у широкій панелі список видно і поруч з відкритою збіркою, тож пошук лишається. */
    @Override
    boolean listShown() {
        return !canBack() || two;
    }

    /** Зелена кнопка: опублікувати, а у вкладці скріншотів додати скріншот. */
    private void act() {
        if (!SHOTS.equals(kind)) {
            publish();
            return;
        }
        if (!CommunityDock.needLogin()) return;
        ForumCompose.shotMenu(action, window(), false, this::shareShot);
    }

    /** Плитки за шириною, по 2 чи 3 в ряд або список; одне на «Спільноту» і «Мою колекцію». */
    private static final String PREF_VIEW = "community.hub.view";

    private void view(int v) {
        LauncherPrefs.set(PREF_VIEW, String.valueOf(v));
        grid.view(v);
        pages.revalidate(); // три в ряд поруч зі сторінкою просять ширшого списку
        gridScroll.getVerticalScrollBar().setValue(0);
        SwingUtilities.invokeLater(this::loadShort);
    }

    /** Дрібні плитки вмістились без прокрутки, а публікації ще є: наступна сторінка одразу. */
    private void loadShort() {
        if (!active || !more || busy || !isShowing() || !list.isVisible() || !grid.isValid() || grid.getHeight() <= 0) return;
        if (grid.getPreferredSize().height <= gridScroll.getViewport().getHeight()) load(page + 1);
    }

    private void sortMenu(JButton at) {
        JPopupMenu m = DockUi.menu();
        if (coll) {
            DockFlow.menu(m, true, grid.view(), this::view);
            DockUi.showInside(m, at, 0, at.getHeight());
            return;
        }
        FunIcon.Kind[] icons = {FunIcon.Kind.FLAME, FunIcon.Kind.HEART, FunIcon.Kind.STAR, FunIcon.Kind.SUN, FunIcon.Kind.ROCKET};
        boolean sh = SHOTS.equals(kind);
        for (int i = 0; i < SORTS.length; i++) {
            final String s = SORTS[i];
            if (sh && Find.GOT.equals(s)) continue; // у скрінів «встановлюють» немає
            DockUi.item(m, icons[i], tr("community.hub.sort." + s), () -> {
                sort = s;
                sortPicked = true;
                from(Find.ANY);
            });
        }
        DockUi.separator(m);
        whose(m, FunIcon.Kind.FRIENDS, Find.FRIENDS);
        whose(m, FunIcon.Kind.HEART, Find.LIKED);
        if (!sh) whose(m, FunIcon.Kind.PIN, MINE);
        DockUi.separator(m);
        DockFlow.menu(m, true, grid.view(), this::view);
        DockUi.showInside(m, at, 0, at.getHeight());
    }

    private void whose(JPopupMenu m, FunIcon.Kind icon, final String who) {
        DockUi.item(m, icon, tr(fromKey(who)), () -> {
            if (CommunityDock.needLogin()) from(who);
        });
    }

    private static String fromKey(String who) {
        return MINE.equals(who) ? "community.hub.mine" : "community.hub.from." + who;
    }

    private void from(String who) {
        from = who;
        labels();
        turned();
    }

    /** 23.12.2026: чи була минулого разу полиця «Нові»: інакше напис порядку мінявся після відповіді сервера і їхав. */
    private static final String PREF_SHELF = "community.hub.shelf";

    private void labels() {
        boolean sh = SHOTS.equals(kind);
        boolean fresh = shelf && Hub.BUILD.equals(kind) && Find.TOP.equals(sort) && !sortPicked && !narrow();
        if (coll) order.set(tr("community.view"), true, false);
        else order.set(tr(from.isEmpty() ? "community.hub.sort." + (fresh ? Find.NEW : sort) : fromKey(from)), true, !from.isEmpty());
        search.putClientProperty("JTextField.placeholderText", tr(sh ? "community.shots.search" : Hub.BUILD.equals(kind) ? "community.hub.searchBuilds" : "community.hub.search"));
        action.set(sh ? FunIcon.Kind.CAMERA : FunIcon.Kind.ROCKET, tr(sh ? "community.shots.add" : "community.hub.publish"));
        headChanged.run();
    }

    private void tab(String k) {
        if (k.equals(kind)) return;
        // 22.12.2026 (гаммер: «перейшов до схематик - збірка досі справа в вікні»): відкрите належить попередній вкладці
        shut();
        turn(k);
    }

    /**
     * 23.12.2026 (гаммер: «сторінка схематики відкрилась, але зліва чомусь були "Збірки" ... вони завжди мали б бути з одної
     * категорії»): публікацію відкрили не зі списку (пошук, сповіщення, посилання, профіль, «Знайти схематики»). Список
     * ліворуч переходить на її категорію, сама сторінка лишається.
     */
    private void follow(String k) {
        if (k == null || k.equals(kind) || coll && SHOTS.equals(k)) return;
        tabs.select(k);
        turn(k);
    }

    private void turn(String k) {
        kind = k;
        if (SHOTS.equals(k)) {
            if (MINE.equals(from)) from = Find.ANY;
            if (Find.GOT.equals(sort)) sort = SORTS[0];
        }
        filters.kind(k);
        labels();
        if (active) turned();
        else loadedAt = 0;
    }

    @Override
    void opened() {
        active = true;
        grid.view(DockFlow.saved(PREF_VIEW, DockFlow.AUTO)); // могли змінити в «Моїй колекції»
        refresh();
        if (quieting) grid.await(() -> !quieting);
        if (open != null) open.load();
        if (shotOpen != null) shotOpen.load();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Shots.listen(shotSync);
    }

    @Override
    public void removeNotify() {
        Shots.unlisten(shotSync);
        super.removeNotify();
    }

    @Override
    void closed() {
        active = false;
    }

    @Override
    void refresh() {
        liked();
        marks();
        if (coll && ServerAccount.saved() == null) {
            show(login(FunIcon.Kind.FOLDER, tr("community.saved.login")));
            loadedAt = 0;
            return;
        }
        if (coll && active && savedSeen != savedAt) {
            savedSeen = savedAt;
            reload();
            return;
        }
        if (!active || System.currentTimeMillis() - loadedAt <= KEEP_MS) return;
        if (firstKey.isEmpty() || !state().equals(shownFor)) turned();
        else quiet();
    }

    // ------------------------------------------------------------------ готове наперед (23.12.2026)

    /*
     * Гаммер: «всюди де є підгрузка мають бути три крапочки, а де можна, має бути холодний прогрів». Перша сторінка кожної
     * вкладки і вибору лежить у пам'яті 5 хвилин (стільки ж, скільки раніше вважався свіжим показаний список): повернення
     * на вкладку без запиту і без крапок. Після старту лаунчера вкладки читаються наперед ({@link #prewarm}).
     */
    private static final long KEEP_MS = 5 * 60_000;

    private static final class Kept {
        final Object page;
        final long at = System.currentTimeMillis();
        final boolean narrow;

        Kept(Object page, boolean narrow) {
            this.page = page;
            this.narrow = narrow;
        }
    }

    private final Map<String, Kept> kept = new java.util.HashMap<String, Kept>();

    private String keptKey() {
        return coll ? "saved" : state();
    }

    private void keep(String key, Object page, boolean narrow) {
        if (kept.size() > 24) kept.clear();
        kept.put(key, new Kept(page, narrow));
    }

    /** Вкладку, порядок, фільтр чи пошук змінено: готове з пам'яті, інакше з сервера. */
    private void turned() {
        Kept k = kept.get(keptKey());
        if (k == null || System.currentTimeMillis() - k.at > KEEP_MS) {
            start();
            return;
        }
        seq++;
        busy = false;
        page = 0;
        items.clear();
        shots.clear();
        pick = null;
        loadedAt = k.at;
        grid.fresh();
        take(k.page, 0, kind, k.narrow);
        gridScroll.getVerticalScrollBar().setValue(0);
    }

    @Override
    void prewarm() {
        if (coll && ServerAccount.saved() == null) return;
        liked();
        if (!coll) loadPlayed();
        prewarm(coll ? Collections.singletonList(kind) : java.util.Arrays.asList(Hub.BUILD, Hub.SCHEM, Hub.SKIN, Hub.LOOK, SHOTS), 0);
    }

    /** Вкладки одна за одною, щоб старт лаунчера не засипав сервер запитами. */
    private void prewarm(final List<String> kinds, final int n) {
        if (n >= kinds.size()) return;
        final String k = kinds.get(n);
        final Find f = new Find(SORTS[0], "", Find.ANY, Collections.<String, String>emptyMap());
        final String key = coll ? "saved" : k + "|" + SORTS[0] + "|" + Find.ANY + "||" + Collections.emptyMap();
        if (kept.containsKey(key)) {
            prewarm(kinds, n + 1);
            return;
        }
        CommunityDock.background(() -> coll ? Hub.saved() : SHOTS.equals(k) ? Shots.list(f, 0) : Hub.list(k, f, 0), r -> {
            if (!kept.containsKey(key)) keep(key, r, false);
            if (coll) savedSeen = savedAt;
            // вкладка збирається, поки її не видно, і просить усе, що намалює: картинки, голови авторів, значки
            if (!active) {
                String was = kind;
                kind = k;
                turned();
                grid.warm();
                kind = was;
                firstKey = "";
                loadedAt = 0; // у сітці чужа вкладка: перше відкриття бере свою з пам'яті
            }
            prewarm(kinds, n + 1);
        }, ex -> {
        });
    }

    /** Що саме показано: вкладка, порядок, чиї, пошук і фільтри. */
    private String state() {
        return kind + "|" + sort + "|" + from + "|" + search.getText().trim() + "|" + filters.chosen();
    }

    /** Перша сторінка списку, як її віддав сервер (щоб не чіпати те, що не змінилось), і для чого вона. */
    private String firstKey = "", shownFor = "";

    /**
     * 22.12.2026 (гаммер: «Якщо довго відкрита "спільнота - збірки", час від часу воно саме перезавантажується»): раз на
     * 5 хвилин перша сторінка звіряється у фоні. Без крапок; картки міняються, лише якщо справді є нове і гравець угорі
     * списку, інакше до наступного разу.
     */
    private void quiet() {
        if (busy) return;
        loadedAt = System.currentTimeMillis();
        final int my = ++seq;
        final String k = kind, was = state();
        final boolean narrow = narrow();
        final String at = keptKey();
        quieting = true;
        CommunityDock.background(fetch(0), r -> {
            quieting = false;
            if (my != seq || !was.equals(state())) return;
            keep(at, r, narrow);
            if (key(r).equals(firstKey)) return;
            if (gridScroll.getVerticalScrollBar().getValue() > 0) {
                loadedAt = System.currentTimeMillis() - 4 * 60_000; // читає нижче: спитати ще раз за хвилину
                return;
            }
            items.clear();
            shots.clear();
            pick = null;
            page = 0;
            take(r, 0, k, narrow);
        }, ex -> quieting = false);
    }

    /** Йде тиха звірка списку з сервером. */
    private boolean quieting;

    private static String key(Object r) {
        StringBuilder b = new StringBuilder(" ");
        List<?> l = r instanceof List ? (List<?>) r : r instanceof Hub.Mine ? ((Hub.Mine) r).items : r instanceof Hub.Page ? ((Hub.Page) r).items : ((Shots.Page) r).list;
        if (r instanceof Hub.Page && ((Hub.Page) r).pick != null) b.append(((Hub.Page) r).pick.id).append(';');
        for (Object o : l) {
            if (o instanceof Hub.Item) {
                Hub.Item i = (Hub.Item) o;
                b.append(i.id).append(' ').append(i.updated).append(' ').append(i.state).append(' ').append(i.likes).append(' ').append(i.got).append(' ').append(i.comments).append(' ').append(i.votes).append(';');
            } else {
                b.append(((Shots.Shot) o).sid).append(';');
            }
        }
        return b.toString();
    }

    @Override
    void rewidth() {
        if (open != null) open.rewidth();
        if (shotOpen != null) shotOpen.rewidth();
    }

    /** Що я вже вподобав: раз на вхід у акаунт. */
    private void liked() {
        ServerAccount.Login l = ServerAccount.saved();
        final String me = l == null ? "" : l.nick;
        if (me.equalsIgnoreCase(likedFor)) return;
        likedFor = me;
        LIKED.clear();
        RATED.clear();
        RATES.clear();
        SAID.clear();
        SAVED.clear();
        playedAt = 0; // 23.12.2026: «Грають друзі» лишались від попереднього акаунта і після виходу
        if (!played.isEmpty()) {
            played = Collections.emptyList();
            if (!busy && Hub.BUILD.equals(kind) && !items.isEmpty()) fill();
        }
        if (me.isEmpty()) return;
        likedBusy = true;
        CommunityDock.background(Hub::mine, m -> {
            likedBusy = false;
            LIKED.addAll(m.liked);
            RATED.putAll(m.rated);
            SAVED.addAll(m.saved);
            grid.repaint();
            if (open != null) open.likes();
        }, ex -> {
            likedBusy = false;
            likedFor = "?";
        });
        CommunityDock.background(() -> {
            Shots.loadLiked(); // серця на скрінах (те саме, що в профілях)
            return null;
        }, r -> grid.repaint(), ex -> {
        });
    }

    // ------------------------------------------------------------------ список

    void reload() {
        kept.clear();
        start();
    }

    private void start() {
        page = 0;
        items.clear();
        pick = null;
        shots.clear();
        more = false;
        loadedAt = System.currentTimeMillis();
        grid.show(Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
        grid.revalidate();
        grid.repaint();
        busy = false;
        load(0);
    }

    private void load(final int n) {
        busy = true;
        final int my = ++seq;
        final String k = kind, key = keptKey();
        final boolean narrow = narrow();
        CommunityDock.background(fetch(n), r -> {
            if (my != seq) return;
            busy = false;
            if (n == 0) keep(key, r, narrow);
            page = n;
            take(r, n, k, narrow);
        }, ex -> {
            if (my != seq) return;
            busy = false;
            if (items.isEmpty() && shots.isEmpty()) show(empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex), secondary(null, tr("community.retry"), this::reload)));
        });
    }

    /** Запит сторінки {@code n} того, що обрано зараз. */
    private java.util.concurrent.Callable<Object> fetch(final int n) {
        final String k = kind;
        final boolean own = MINE.equals(from);
        final Find f = new Find(sort, search.getText(), own ? Find.ANY : from, filters.chosen());
        return () -> {
            if (coll) return Hub.saved();
            if (SHOTS.equals(k)) return Shots.list(f, n);
            if (!own) return Hub.list(k, f, n);
            return Hub.mine();
        };
    }

    private void take(Object r, int n, String k, boolean narrow) {
        if (n == 0) {
            SAID.clear(); // у щойно завантаженому списку числа свіжі
            firstKey = key(r);
            shownFor = state();
        }
        if (r instanceof Shots.Page) {
            Set<String> have = new HashSet<String>();
            for (Shots.Shot x : shots) have.add(x.sid);
            for (Shots.Shot x : ((Shots.Page) r).list) if (!GONE.contains(x.sid) && have.add(x.sid)) shots.add(x);
            more = ((Shots.Page) r).more;
            if (n == 0) filters.answer(k, ((Shots.Page) r).facets, narrow ? ((Shots.Page) r).total : -1);
        } else if (r instanceof List) {
            for (Object o : (List<?>) r) if (((Hub.Item) o).kind.equals(k) && !GONE.contains(((Hub.Item) o).id)) items.add((Hub.Item) o);
            more = false;
        } else if (r instanceof Hub.Mine) {
            for (Hub.Item i : left(((Hub.Mine) r).items)) if (i.kind.equals(k)) items.add(i);
            more = false;
            filters.answer(k, null, -1);
        } else {
            Hub.Page p = (Hub.Page) r;
            Set<String> have = new HashSet<String>();
            for (Hub.Item i : items) have.add(i.id);
            for (Hub.Item i : left(p.items)) if (have.add(i.id)) items.add(i);
            more = p.more;
            if (n == 0) {
                pick = p.pick != null && GONE.contains(p.pick.id) ? null : p.pick;
                filters.answer(k, p.facets, narrow ? p.total : -1);
            }
        }
        fill();
        SwingUtilities.invokeLater(this::loadShort);
    }

    /** Публікацій менше: лише «Нові», без поділу. */
    private static final int FEW = 16;
    /** Що встановили друзі; питається раз на 5 хв. */
    private static List<com.gummer.launcher.account.Plus.Played> played = Collections.emptyList();
    private static long playedAt;
    private boolean playedBusy, likedBusy;

    private void loadPlayed() {
        if (ServerAccount.saved() == null) {
            played = Collections.emptyList();
            return;
        }
        if (System.currentTimeMillis() - playedAt < 300_000) return;
        playedAt = System.currentTimeMillis();
        playedBusy = true;
        CommunityDock.background(com.gummer.launcher.account.Plus::friendsPlay, l -> {
            playedBusy = false;
            boolean same = l.isEmpty() && played.isEmpty();
            List<com.gummer.launcher.account.Plus.Played> alive = new ArrayList<com.gummer.launcher.account.Plus.Played>();
            for (com.gummer.launcher.account.Plus.Played x : l) if (!GONE.contains(x.pub.id)) alive.add(x);
            played = alive;
            if (!same && !busy && Hub.BUILD.equals(kind)) fill();
        }, ex -> playedBusy = false);
    }

    /** «Sonya, Max та ще 2»: збірка, яку встановили друзі. */
    private final class PlayedRow extends JPanel implements DockFlow.Tall {
        PlayedRow(final com.gummer.launcher.account.Plus.Played x) {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            DockUi.Row r = new DockUi.Row(Mig.of("insets 6 10 6 10, gap 10 0, fillx", "[72!][0:0:,grow,fill]", "[]1[]"), () -> openItem(x.pub.id));
            final JComponent pic = new JComponent() {
                @Override
                protected void paintComponent(Graphics g0) {
                    BufferedImage im = x.pub.shots.length == 0 ? null : Pics.get(x.pub, x.pub.shots[0], true, this);
                    if (im == null) {
                        new FunIcon(FunIcon.Kind.BOX, 28).paintIcon(this, g0, (getWidth() - 28) / 2, (getHeight() - 28) / 2);
                        return;
                    }
                    Graphics2D g = DockUi.smooth(g0);
                    DevicePixels.draw(g, Round.of(im, getWidth(), getHeight(), 10, DevicePixels.scale(g), FunIcon.Kind.BOX), 0, 0, getWidth(), getHeight());
                    g.dispose();
                }
            };
            r.add(pic, "spany 2, w 72!, h 42!");
            r.add(DockUi.plain(name(x.pub), 13.5f, true, p.text), "wmin 0, wrap");
            StringBuilder who = new StringBuilder();
            for (String n : x.friends.subList(0, Math.min(2, x.friends.size()))) who.append(who.length() == 0 ? "" : ", ").append(n);
            int rest = x.count - Math.min(2, x.friends.size());
            r.add(DockUi.plain(rest > 0 ? tr("community.hub.friendsMore", who, rest) : who.toString(), 12f, false, p.text3), "wmin 0");
            add(r);
        }

        @Override
        public int heightFor(int w) {
            return 56;
        }
    }

    private void show(JPanel one) {
        grid.show(Collections.singletonList(DockFlow.full(one)));
        grid.revalidate();
        grid.repaint();
    }

    /** Показано не все: є запит, фільтр чи «Від друзів». */
    private boolean narrow() {
        return !MINE.equals(from) && (!search.getText().trim().isEmpty() || !filters.chosen().isEmpty() || !from.isEmpty());
    }

    /** Порожньо через пошук чи фільтри: що саме і як повернутись; null: публікацій справді ще немає. */
    private JPanel nothing() {
        if (coll || !narrow()) return null;
        String q = search.getText().trim();
        if (filters.chosen().isEmpty() && q.isEmpty()) return empty(Find.LIKED.equals(from) ? FunIcon.Kind.HEART : FunIcon.Kind.FRIENDS, tr("community.hub.none." + from), null);
        String text = filters.chosen().isEmpty() ? tr("community.hub.notFound", q) : tr("community.hub.noneFiltered");
        return empty(FunIcon.Kind.CONFUSED, text, secondary(null, tr("community.hub.showAll"), () -> {
            filters.clear();
            search.setText("");
            searchDelay.stop();
            from(Find.ANY);
        }));
    }

    private void fill() {
        JPanel none = items.isEmpty() && shots.isEmpty() ? nothing() : null;
        if (none != null) {
            show(none);
            return;
        }
        if (SHOTS.equals(kind)) {
            if (shots.isEmpty()) {
                show(empty(FunIcon.Kind.CAMERA, tr("community.shots.none"), null));
                return;
            }
            List<Component> rows = new ArrayList<Component>();
            Map<String, Component> have = new java.util.HashMap<String, Component>();
            for (Component c : grid.getComponents()) if (c instanceof ShotTile) have.put(((ShotTile) c).shot.sid, c);
            for (Shots.Shot x : shots) rows.add(have.containsKey(x.sid) ? have.get(x.sid) : new ShotTile(x));
            grid.show(rows);
            grid.revalidate();
            grid.repaint();
            return;
        }
        if (items.isEmpty()) {
            boolean looks = Hub.LOOK.equals(kind), schem = Hub.SCHEM.equals(kind), skins = Hub.SKIN.equals(kind);
            show(empty(coll ? FunIcon.Kind.FOLDER : icon(kind),
                    tr(coll ? (schem ? "community.schem.noneSaved" : skins ? "community.skin.noneSaved" : looks ? "community.saved.noneLooks" : "community.saved.noneBuilds") : MINE.equals(from) ? "community.hub.noneMine"
                            : schem ? "community.schem.noneYet" : skins ? "community.skin.noneYet" : looks ? "community.hub.noneLooks" : "community.hub.noneBuilds"),
                    coll || !schem && !skins ? null : primary(FunIcon.Kind.ROCKET, tr(skins ? "community.skin.head" : "community.schem.head"), this::publish)));
            return;
        }
        List<String> said = names(this.items);
        if (pick != null) said.addAll(names(Collections.singletonList(pick)));
        if (pick != null && !pick.by.mine()) said.add(pick.about);
        for (com.gummer.launcher.account.Plus.Played x : played) said.addAll(names(Collections.singletonList(x.pub)));
        if (!com.gummer.launcher.look.Say.ready(said, POST, 2500, this::fill)) return;
        List<Component> rows = new ArrayList<Component>();
        // 22.12.2026 (гаммер вибрав: «Вітрина спільноти»): «Грають друзі» над сіткою, а поки публікацій мало, одна полиця «Нові»
        boolean front = !coll && !narrow() && !MINE.equals(from) && Hub.BUILD.equals(kind);
        List<Hub.Item> items = this.items;
        boolean few = front && !more && page == 0 && items.size() < FEW && Find.TOP.equals(sort) && !sortPicked;
        if (front && Find.TOP.equals(sort) && !sortPicked && few != shelf) {
            shelf = few;
            LauncherPrefs.set(PREF_SHELF, String.valueOf(few));
            labels();
        }
        if (few) {
            items = new ArrayList<Hub.Item>(items);
            items.sort((a, b) -> Long.compare(b.created, a.created));
        }
        if (pick != null) {
            Component was = grid.getComponentCount() > 0 ? grid.getComponent(0) : null;
            rows.add(was instanceof Pick && ((Pick) was).item == pick && ((Pick) was).state == mark(pick, mineAll()) ? was : DockFlow.full(new Pick(pick)));
        }
        if (front) {
            loadPlayed();
            if (!GONE.isEmpty()) played = new ArrayList<com.gummer.launcher.account.Plus.Played>(played);
            if (!GONE.isEmpty()) played.removeIf(x -> GONE.contains(x.pub.id));
            if (!played.isEmpty()) {
                rows.add(DockFlow.full(DockUi.section(tr("community.hub.friendsPlay"), played.size())));
                for (com.gummer.launcher.account.Plus.Played x : played.subList(0, Math.min(6, played.size()))) rows.add(new PlayedRow(x));
            }
            if (few || !played.isEmpty()) rows.add(DockFlow.full(DockUi.section(tr(few ? "community.hub.newest" : "community.hub.all"), few ? items.size() : 0)));
        }
        Map<Hub.Item, Component> have = new java.util.HashMap<Hub.Item, Component>();
        for (Component c : grid.getComponents()) if (c instanceof Tile) have.put(((Tile) c).item, c);
        for (Hub.Item i : items) if (pick == null || !pick.id.equals(i.id)) rows.add(have.containsKey(i) ? have.get(i) : new Tile(i));
        Map<String, Instance> all = mineAll();
        for (Component c : rows) if (c instanceof Tile) ((Tile) c).mark(mark(((Tile) c).item, all));
        grid.hold(() -> !playedBusy && !likedBusy); // «Грають друзі» зсунули б картки, а серця перефарбувались би на очах
        grid.show(rows);
        grid.revalidate();
        grid.repaint();
    }

    /** Встановлення, вподобайки і коментарі без нулів; зовсім без них свіжа публікація підписана «Новинка». */
    private static void stats(Graphics2D g, Component c, Hub.Item i, int x, int base) {
        g.setFont(Fonts.derive(getFontBold(11.5f), Font.PLAIN));
        if (!"live".equals(i.state)) { // 21.12.2026: у «Моїй колекції»
            g.setFont(getFontBold(11.5f));
            g.setColor("gone".equals(i.state) ? LookTheme.palette().text2 : LookTheme.palette().danger);
            g.drawString(tr("gone".equals(i.state) ? "community.saved.gone" : "community.saved.hidden"), x, base);
            return;
        }
        com.gummer.launcher.account.Rating r = rating(i);
        if (i.got == 0 && i.likes == 0 && said(i) == 0 && r.votes == 0 && views(i) == 0) {
            if (System.currentTimeMillis() / 1000 - i.created > FRESH_SEC) return;
            g.setFont(getFontBold(11.5f));
            g.setColor(LookTheme.palette().accentText);
            g.drawString(tr("community.hub.fresh"), x, base);
            return;
        }
        x = stat(g, c, FunIcon.Kind.ROCKET, i.got, x, base, false);
        x = stat(g, c, LIKED.contains(i.id) ? FunIcon.Kind.HEART : FunIcon.Kind.HEART_LINE, i.likes, x, base, LIKED.contains(i.id));
        x = stat(g, c, FunIcon.Kind.STAR, r.votes > 0 ? avg(r) : "", x, base, r.mine > 0);
        x = stat(g, c, FunIcon.Kind.CHAT, said(i), x, base, false);
        stat(g, c, FunIcon.Kind.VIEWS, views(i), x, base, false);
    }

    /** 21.12.2026: оцінка публікації: свіжа після моєї, інакше зі списку, і моя. */
    static com.gummer.launcher.account.Rating rating(Hub.Item i) {
        com.gummer.launcher.account.Rating r = RATES.get(i.id);
        if (r != null) return r;
        Integer m = RATED.get(i.id);
        return new com.gummer.launcher.account.Rating(i.rating, i.votes, m == null ? 0 : m);
    }

    /** 22.12.2026: перегляди, свіжі після відкриття сторінки (сервер щойно зарахував), інакше зі списку. Скріни з ключем «s:». */
    static final Map<String, Integer> VIEWS = new java.util.concurrent.ConcurrentHashMap<String, Integer>();

    /** 23.12.2026: число коментарів зі сторінки публікації, щоб плитка не чекала наступного завантаження списку. */
    private static final Map<String, Integer> SAID = new java.util.HashMap<String, Integer>();

    private static int said(Hub.Item i) {
        Integer n = SAID.get(i.id);
        return n == null ? i.comments : n;
    }

    static int views(Hub.Item i) {
        Integer v = VIEWS.get(i.id);
        return v == null ? i.views : Math.max(v, i.views);
    }

    static int shotViews(String sid, int fallback) {
        Integer v = VIEWS.get("s:" + sid);
        return v == null ? fallback : Math.max(v, fallback);
    }

    /** Рядок дати й око з числом переглядів поряд, як у Telegram; без переглядів лише дата. */
    static JComponent withViews(JComponent date, int n) {
        if (n <= 0) return date;
        JPanel row = new JPanel(new NameFlow());
        row.setOpaque(false);
        row.add(date);
        row.add(viewsLabel(n));
        return row;
    }

    /** Око і число; підказка повним текстом «Переглядів: N». */
    static JLabel viewsLabel(int n) {
        JLabel l = DockUi.plain(String.valueOf(n), 11.5f, false, LookTheme.palette().text3);
        l.setIcon(new FunIcon(FunIcon.Kind.VIEWS, 15));
        l.setIconTextGap(4);
        l.setBorder(new EmptyBorder(0, 12, 0, 0));
        l.setToolTipText(tr("community.forum.views", n));
        return l;
    }

    /** Середня оцінка з одним знаком («4,3»). */
    static String avg(com.gummer.launcher.account.Rating r) {
        return new java.text.DecimalFormat("0.0", java.text.DecimalFormatSymbols.getInstance(com.skcraft.launcher.util.SharedLocale.getLocale())).format(r.avg);
    }

    private static int stat(Graphics2D g, Component c, FunIcon.Kind k, int n, int x, int base, boolean on) {
        return stat(g, c, k, n > 0 ? String.valueOf(n) : "", x, base, on);
    }

    private static int stat(Graphics2D g, Component c, FunIcon.Kind k, String s, int x, int base, boolean on) {
        if (s.isEmpty() || x + 19 + g.getFontMetrics().stringWidth(s) > c.getWidth()) return x; // на вузькій плитці лише те, що влізло
        new FunIcon(k, 15).paintIcon(c, g, x, base - 12);
        g.setColor(on ? LookTheme.palette().accentText : k == FunIcon.Kind.VIEWS ? LookTheme.palette().text3 : LookTheme.palette().text2);
        g.drawString(s, x + 19, base);
        return x + 19 + g.getFontMetrics().stringWidth(s) + 14;
    }

    /** Під мишею плитка світлішає разом з полем довкола: рамки в спокої немає. */
    private static void lit(Graphics2D g, int w, int h) {
        g.setColor(DockUi.alpha(Color.WHITE, 20));
        g.fillRoundRect(0, 0, w, h, 16, 16);
    }

    /**
     * «Вибір редакції»: одна публікація на всю ширину над сіткою, картинка, назва, кілька слів і «Встановити». Обирає
     * гаммер у меню публікації («Зробити вибором редакції»).
     */
    private final class Pick extends JPanel implements DockFlow.Tall {
        private static final int SIDE = 14, WIDE = 520;
        private final Hub.Item item;
        private final JButton go;
        private final int state;
        private boolean hover;

        Pick(final Hub.Item i) {
            super(null);
            item = i;
            state = HubView.mark(i, mineAll());
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(tr("community.hub.pick") + ": " + name(i));
            go = mainButton(i, false, x -> {
                pick = null;
                loadedAt = 0;
                refresh();
            });
            add(go);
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) openItem(item.id);
                }
            });
        }

        /** Картинка: у широкій панелі ліворуч, у вузькій зверху. */
        private Dimension pic(int w) {
            int in = w - 2 * SIDE - 12, pw = in >= WIDE ? Math.min(in * 56 / 100, 480) : in;
            return new Dimension(pw, pw * 9 / 16);
        }

        private boolean wide(int w) {
            return w - 2 * SIDE - 12 >= WIDE;
        }

        @Override
        public int heightFor(int w) {
            int ph = pic(w).height;
            return 12 + (wide(w) ? Math.max(ph, 186) : ph + 142) + 16;
        }

        @Override
        public void doLayout() {
            Dimension d = pic(getWidth());
            int h = getHeight() - 16, bw = go.getPreferredSize().width;
            if (wide(getWidth())) go.setBounds(SIDE + 6 + d.width + 18, h - 6 - 34, bw, 34);
            else go.setBounds(SIDE + 10, h - 8 - 34, bw, 34);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight() - 16;
            Dimension d = pic(w);
            boolean wide = wide(w);
            g.setColor(DockUi.alpha(Color.WHITE, hover ? 28 : 16));
            g.fillRoundRect(SIDE, 0, w - 2 * SIDE, h, 18, 18);
            BufferedImage src = item.shots.length == 0 ? null : Pics.get(item, item.shots[0], d.width > 420, this);
            if (src == null && item.shots.length > 0) src = Pics.get(item, item.shots[0], true, this);
            DevicePixels.draw(g, Round.of(src, d.width, d.height, 14, DevicePixels.scale(g), icon(item.kind)), SIDE + 6, 6, d.width, d.height);
            int x = wide ? SIDE + 6 + d.width + 18 : SIDE + 10, tw = w - SIDE - 14 - x, y = wide ? 26 : d.height + 28;
            g.setFont(getFontBold(12f));
            g.setColor(p.accentText);
            g.drawString(cut(tr("community.hub.pick"), g.getFontMetrics(), tw), x, y);
            y += 24;
            g.setFont(getFontBold(wide ? 19f : 17f));
            g.setColor(p.text);
            for (String l : ForumView.lines(name(item), g.getFontMetrics(), tw, wide ? 2 : 1)) {
                g.drawString(l, x, y);
                y += 24;
            }
            g.setFont(Fonts.derive(getFontBold(12.5f), Font.PLAIN));
            g.setColor(p.text2);
            if (!item.about.isEmpty()) {
                for (String l : ForumView.lines(say(item.by, item.about), g.getFontMetrics(), tw, wide ? 3 : 1)) {
                    g.drawString(l, x, y - 3);
                    y += 17;
                }
            }
            int by = h - (wide ? 6 : 8) - 34 + 22, bx = go.getX() + go.getWidth() + 14;
            g.setFont(Fonts.derive(getFontBold(12f), Font.PLAIN));
            g.setColor(p.text3);
            if (w - SIDE - 14 - bx > 60) g.drawString(cut(under(item), g.getFontMetrics(), w - SIDE - 14 - bx), bx, by);
            g.dispose();
        }
    }

    /** Публікацію змінено, а список поруч зі сторінкою показує ще стару: замінити картку без перечитування списку. */
    private void fresh(Hub.Item i) {
        for (int n = 0; n < items.size(); n++) {
            Hub.Item was = items.get(n);
            if (!was.id.equals(i.id) || was.ver == i.ver && was.title.equals(i.title) && java.util.Arrays.equals(was.shots, i.shots)) continue;
            items.set(n, i);
            if (pick != null && pick.id.equals(i.id)) pick = i;
            fill();
            return;
        }
    }

    private interface Taken {
        void run(byte[] png) throws IOException;
    }

    /** Значок виду публікації. */
    static FunIcon.Kind icon(String kind) {
        return Hub.LOOK.equals(kind) ? FunIcon.Kind.PALETTE : Hub.SCHEM.equals(kind) ? FunIcon.Kind.BLUEPRINT : Hub.SKIN.equals(kind) ? FunIcon.Kind.SKIN : FunIcon.Kind.BOX;
    }

    /** Що це: «Збірка», «Схематика», «Інтерфейс» чи «Скін». */
    static String one(String kind) {
        return tr(Hub.SCHEM.equals(kind) ? "community.schem.one" : Hub.SKIN.equals(kind) ? "community.skin.one" : Hub.LOOK.equals(kind) ? "profile.works.look" : "profile.works.build");
    }

    /** Автор і для чого це: версія гри збірки чи розмір схематики (інтерфейс працює в усіх виглядах лаунчера). */
    static String under(Hub.Item i) {
        String ver = i.isLook() || i.isSkin() ? "" : i.isSchem() ? i.w > 0 ? tr("community.schem.size", i.w, i.h, i.l) : "" : version(i.loader, i.mc);
        return i.by.nick + (ver.isEmpty() ? "" : "  •  " + ver);
    }

    /**
     * Готові картинки плиток, останні {@link #MAX}. 21.12.2026: раніше кожна плитка тримала свою разом з мініатюрою, доки
     * відкрито список, і тисяча догорнутих плиток зайняла б сотні мегабайтів. Прокрутив назад: намалюється знову.
     */
    private static final class Top {
        private static final int MAX = 90;
        private static final Map<Component, Top> READY = new LinkedHashMap<Component, Top>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Component, Top> e) {
                return size() > MAX;
            }
        };
        private final BufferedImage img;
        private final String key;
        /** Справжня картинка, а не значок, поки вона вантажиться. */
        private final boolean done;

        Top(BufferedImage img, String key, boolean done) {
            this.img = img;
            this.key = key;
            this.done = done;
        }
    }

    /** Рядок списку: висота і ширина картинки. Вужча за NARROW плитка скріна пише нік і числа двома рядками. */
    private static final int ROW_H = 68, ROW_W = 100, NARROW = 210;

    /** Плитка публікації: велика картинка, під нею назва, автор з версією і числа. */
    private final class Tile extends JPanel implements DockFlow.Card {
        private static final int FOOT = 72;
        private final Hub.Item item;
        private int state;
        private boolean hover;

        Tile(final Hub.Item i) {
            item = i;
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(i.title); // що показати, каже getToolTipText: плитка могла з'явитись раніше за переклад
            getAccessibleContext().setAccessibleName(name(i));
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) openItem(item.id);
                }
            });
        }

        @Override
        public int heightFor(int w) {
            return grid.view() == DockFlow.LIST ? ROW_H : w * 9 / 16 + FOOT;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            boolean list = grid.view() == DockFlow.LIST;
            int x = list ? ROW_W + 18 : 4, w = getWidth(), base = list ? 58 : w * 9 / 16 + 59;
            // 29.12.2026 (гаммер: «Нехай буде ракета, але коли на неї навестись, там писатиме "Встановлень: "»)
            if (item.got > 0 && "live".equals(item.state) && e.getY() >= base - 15 && e.getY() <= base + 7 && e.getX() >= x - 2
                    && e.getX() <= x + 25 + getFontMetrics(Fonts.derive(getFontBold(11.5f), Font.PLAIN)).stringWidth(String.valueOf(item.got))) {
                return tr("community.hub.got", item.got);
            }
            String n = name(item);
            return getFontMetrics(getFontBold(14f)).stringWidth(n) > w - (list ? x + 8 : 8) ? n : null;
        }

        /** Рядок списку: картинка ліворуч, назва, автор і числа праворуч від неї. */
        private void row(Graphics2D g, int w, int h) {
            LookTheme.Palette p = LookTheme.palette();
            DevicePixels.draw(g, top(g, ROW_W, h - 12), 6, 6, ROW_W, h - 12);
            moving(g, ROW_W + 6, 10);
            if (state != NONE) {
                g.setColor(new Color(12, 16, 20, 205));
                g.fillRoundRect(10, 10, 22, 22, 11, 11);
                new FunIcon(state == OLD ? FunIcon.Kind.ROCKET : FunIcon.Kind.CHECK, 14).paintIcon(this, g, 14, 14);
            }
            int x = ROW_W + 18, tw = w - x - 8;
            g.setFont(getFontBold(14f));
            g.setColor(p.text);
            g.drawString(cut(name(item), g.getFontMetrics(), tw), x, 22);
            g.setFont(Fonts.derive(getFontBold(12f), Font.PLAIN));
            g.setColor(p.text2);
            g.drawString(cut(under(item), g.getFontMetrics(), tw), x, 40);
            stats(g, this, item, x, 58);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), ph = w * 9 / 16;
            if (grid.view() == DockFlow.LIST) {
                if (hover || open != null && open.id.equals(item.id)) lit(g, w, h);
                row(g, w, h);
                g.dispose();
                return;
            }
            // 20.12.2026 (гаммер: «скрол ... в 3фпс»): картинка з уже закругленими кутами з кешу, кадр прокрутки її лише копіює
            if (hover || open != null && open.id.equals(item.id)) lit(g, w, h);
            DevicePixels.draw(g, top(g, w, ph), 0, 0, w, ph);
            chip(g, w);
            moving(g, w, 8);
            int x = 4, y = ph + 21;
            g.setFont(getFontBold(14f));
            g.setColor(p.text);
            g.drawString(cut(name(item), g.getFontMetrics(), w - 8), x, y);
            g.setFont(Fonts.derive(getFontBold(12f), Font.PLAIN));
            g.setColor(p.text2);
            g.drawString(cut(under(item), g.getFontMetrics(), w - 8), x, y + 18);
            stats(g, this, item, x, y + 38);
            g.dispose();
        }

        private String hereKey() {
            return item.isSchem() ? "community.schem.added" : "community.hub.here";
        }

        void mark(int s) {
            if (s == state) return;
            state = s;
            getAccessibleContext().setAccessibleDescription(s == NONE ? null : tr(s == OLD ? "community.hub.hasNew" : hereKey()));
            repaint();
        }

        /**
         * 22.12.2026 (гаммер: «було б добре позначати їх в списку "Анімована" (якийсь лейбл давати)»): праворуч угорі картинки;
         * де тісно, лише трикутник. Самі плитки не рухаються, рух видно на сторінці.
         */
        private void moving(Graphics2D g, int right, int y) {
            if (!item.moving) return;
            g.setFont(getFontBold(11.5f));
            FontMetrics fm = g.getFontMetrics();
            String s = tr("community.hub.moving");
            if (right < (state == NONE ? 130 : 260)) s = "";
            int w = s.isEmpty() ? 24 : fm.stringWidth(s) + 32, x = right - 8 - w;
            g.setColor(new Color(12, 16, 20, 205));
            g.fillRoundRect(x, y, w, 24, 12, 12);
            g.setColor(new Color(0x8FE36B));
            g.fillPolygon(new int[]{x + 9, x + 17, x + 9}, new int[]{y + 7, y + 12, y + 17}, 3);
            g.setColor(Color.WHITE);
            g.drawString(s, x + 23, y + (24 - fm.getHeight()) / 2 + fm.getAscent());
        }

        /** 21.12.2026: «Встановлено» чи «Є нова версія» в кутку картинки. */
        private void chip(Graphics2D g, int w) {
            if (state == NONE) return;
            g.setFont(getFontBold(11.5f));
            FontMetrics fm = g.getFontMetrics();
            String s = cut(tr(state == OLD ? "community.hub.hasNew" : hereKey()), fm, w - 50);
            g.setColor(new Color(12, 16, 20, 205));
            g.fillRoundRect(8, 8, fm.stringWidth(s) + 34, 24, 12, 12);
            new FunIcon(state == OLD ? FunIcon.Kind.ROCKET : FunIcon.Kind.CHECK, 14).paintIcon(this, g, 14, 13);
            g.setColor(Color.WHITE);
            g.drawString(s, 33, 8 + (24 - fm.getHeight()) / 2 + fm.getAscent());
        }

        /** Картинка плитки з закругленими верхніми кутами під цей розмір і масштаб екрана. */
        private BufferedImage top(Graphics2D g, int w, int ph) {
            double sc = DevicePixels.scale(g);
            String key = w + "x" + ph + "@" + sc + (item.hidden() ? "h" : "");
            Top t = Top.READY.get(this);
            if (t != null && t.done && (t.key.equals(key) || sc < 1 && t.key.startsWith(w + "x" + ph + "@"))) return t.img; // sc < 1: знімок під скло
            BufferedImage src = item.shots.length == 0 ? null : Pics.get(item, item.shots[0], true, this);
            if (t != null && t.key.equals(key) && src == null) return t.img;
            if (src != null && Loads.patient()) {
                // до показу: у фоні, список під крапками дочекається (раніше всі плитки сторінки разом: до 25 мс одним шматком)
                if (!key.equals(making)) {
                    making = key;
                    CommunityDock.background(() -> compose(src, w, ph, sc), img -> {
                        making = null;
                        Top.READY.put(this, new Top(img, key, true));
                        repaint();
                    }, x -> making = null);
                }
                Loads.pending(() -> making == null);
                return src;
            }
            BufferedImage img = compose(src, w, ph, sc);
            Top.READY.put(this, new Top(img, key, src != null || item.shots.length == 0));
            return img;
        }

        /** Ключ картинки, яка саме складається у фоні. */
        private String making;

        private BufferedImage compose(BufferedImage src, int w, int ph, double sc) {
            int dw = DevicePixels.px(w, sc), dh = DevicePixels.px(ph, sc);
            BufferedImage img = new BufferedImage(Math.max(1, dw), Math.max(1, dh), BufferedImage.TYPE_INT_ARGB);
            Graphics2D c = DockUi.smooth(img.createGraphics());
            c.scale(dw / (double) w, dh / (double) ph);
            c.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            c.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, ph, 16, 16));
            picture(c, src, 0, 0, w, ph, icon(item.kind));
            if (item.hidden()) {
                c.setColor(new Color(0, 0, 0, 150));
                c.fillRect(0, 0, w, ph);
                c.setColor(Color.WHITE);
                if (w > 125) FunIcon.centerText(c, getFontBold(w < 200 ? 11f : 13f), tr("community.hub.hidden"), w / 2.0, ph / 2.0);
            }
            c.dispose();
            return img;
        }
    }

    /** Плитка скріна: картинка, нік і коли, серце і коментарі (числа зі спільного стану {@link Shots}). */
    private final class ShotTile extends JPanel implements DockFlow.Card {
        private static final int FOOT = 32;
        private final Shots.Shot shot;
        private boolean hover;

        ShotTile(final Shots.Shot s) {
            shot = s;
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(s.by.nick);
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) openShot(shot.sid);
                }
            });
        }

        @Override
        public int heightFor(int w) {
            return grid.view() == DockFlow.LIST ? ROW_H : w * 9 / 16 + (w < NARROW ? FOOT + 20 : FOOT);
        }

        /** Нік, коли і числа окремими рядками: у списку та на вузькій плитці. */
        private void lines(Graphics2D g, int x, int y, int tw, boolean when) {
            LookTheme.Palette p = LookTheme.palette();
            g.setFont(getFontBold(when ? 14f : 13f));
            g.setColor(ProfileBadges.nickColor(shot.by.badges, p.text));
            g.drawString(cut(shot.by.nick, g.getFontMetrics(), tw), x, y);
            g.setFont(Fonts.derive(getFontBold(12f), Font.PLAIN));
            if (when) {
                g.setColor(p.text2);
                g.drawString(cut(CommunityDock.ago(shot.at), g.getFontMetrics(), tw), x, y + 18);
                y += 18;
            }
            g.setFont(Fonts.derive(getFontBold(11.5f), Font.PLAIN));
            com.gummer.launcher.account.Rating rt = Shots.rating(shot.sid, shot.rating, shot.votes);
            boolean mine = Shots.liked(shot.sid);
            int sx = stat(g, this, mine ? FunIcon.Kind.HEART : FunIcon.Kind.HEART_LINE, Shots.likes(shot.sid, shot.likes), x, y + 18, mine);
            sx = stat(g, this, FunIcon.Kind.STAR, rt.votes > 0 ? avg(rt) : "", sx, y + 18, rt.mine > 0);
            sx = stat(g, this, FunIcon.Kind.CHAT, Shots.comments(shot.sid, shot.comments), sx, y + 18, false);
            stat(g, this, FunIcon.Kind.VIEWS, shotViews(shot.sid, shot.views), sx, y + 18, false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), ph = w * 9 / 16;
            boolean row = grid.view() == DockFlow.LIST;
            if (row || w < NARROW) {
                if (hover || shotOpen != null && shotOpen.sid().equals(shot.sid)) lit(g, w, h);
                if (row) {
                    DevicePixels.draw(g, top(g, ROW_W, h - 12), 6, 6, ROW_W, h - 12);
                    lines(g, ROW_W + 18, 22, w - ROW_W - 26, true);
                } else {
                    DevicePixels.draw(g, top(g, w, ph), 0, 0, w, ph);
                    lines(g, 4, ph + 19, w - 8, false);
                }
                g.dispose();
                return;
            }
            if (hover || shotOpen != null && shotOpen.sid().equals(shot.sid)) lit(g, w, h);
            DevicePixels.draw(g, top(g, w, ph), 0, 0, w, ph);
            // один рядок: чий скрін, праворуч вподобайки і коментарі, якщо вони є
            int y = ph + 21, likes = Shots.likes(shot.sid, shot.likes), said = Shots.comments(shot.sid, shot.comments);
            com.gummer.launcher.account.Rating rt = Shots.rating(shot.sid, shot.rating, shot.votes);
            String stars = rt.votes > 0 ? avg(rt) : "";
            g.setFont(Fonts.derive(getFontBold(11.5f), Font.PLAIN));
            FontMetrics fm = g.getFontMetrics();
            int right = w - 4;
            if (said > 0) right -= 33 + fm.stringWidth(String.valueOf(said));
            if (likes > 0) right -= 33 + fm.stringWidth(String.valueOf(likes));
            if (!stars.isEmpty()) right -= 33 + fm.stringWidth(stars);
            int seen = shotViews(shot.sid, shot.views);
            if (seen > 0) right -= 33 + fm.stringWidth(String.valueOf(seen));
            int sx = stat(g, this, Shots.liked(shot.sid) ? FunIcon.Kind.HEART : FunIcon.Kind.HEART_LINE, likes, right + 14, y, Shots.liked(shot.sid));
            stat(g, this, FunIcon.Kind.VIEWS, seen, stat(g, this, FunIcon.Kind.CHAT, said, stat(g, this, FunIcon.Kind.STAR, stars, sx, y, rt.mine > 0), y, false), y, false);
            g.setFont(getFontBold(13f));
            g.setColor(ProfileBadges.nickColor(shot.by.badges, p.text));
            String nick = cut(shot.by.nick, g.getFontMetrics(), right - 4);
            g.drawString(nick, 4, y);
            int at = 4 + g.getFontMetrics().stringWidth(nick) + 10;
            g.setFont(Fonts.derive(getFontBold(11.5f), Font.PLAIN));
            g.setColor(p.text3);
            String when = CommunityDock.ago(shot.at);
            if (at + fm.stringWidth(when) < right) g.drawString(when, at, y);
            g.dispose();
        }

        private BufferedImage top(Graphics2D g, int w, int ph) {
            double sc = DevicePixels.scale(g);
            String key = w + "x" + ph + "@" + sc;
            Top t = Top.READY.get(this);
            if (t != null && (t.key.equals(key) || sc < 1 && t.key.startsWith(w + "x" + ph + "@"))) return t.img;
            BufferedImage src = ShotPage.Pics.get(shot.sid, true, this);
            int dw = DevicePixels.px(w, sc), dh = DevicePixels.px(ph, sc);
            BufferedImage img = new BufferedImage(Math.max(1, dw), Math.max(1, dh), BufferedImage.TYPE_INT_ARGB);
            Graphics2D c = DockUi.smooth(img.createGraphics());
            c.scale(dw / (double) w, dh / (double) ph);
            c.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            c.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, ph, 16, 16));
            if (src == null) {
                c.setColor(new Color(0, 0, 0, 60));
                c.fillRect(0, 0, w, ph);
                Icon i = new FunIcon(FunIcon.Kind.CAMERA, 44);
                i.paintIcon(null, c, (w - i.getIconWidth()) / 2, (ph - i.getIconHeight()) / 2);
            } else {
                picture(c, src, 0, 0, w, ph, FunIcon.Kind.CAMERA);
            }
            c.dispose();
            if (src != null) Top.READY.put(this, new Top(img, key, true)); // значок, поки вантажиться, не запам'ятовується
            return img;
        }
    }

    private static Font getFontBold(float size) {
        return Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, size);
    }

    static String cut(String t, FontMetrics fm, int w) {
        if (fm.stringWidth(t) <= w) return t;
        // 23.12.2026: діленням навпіл, а не по літері: довгий текст міряли сотні разів на кожен кадр прокрутки
        int lo = 1, hi = t.length();
        while (lo < hi) {
            int m = (lo + hi + 1) / 2;
            if (fm.stringWidth(t.substring(0, m) + "…") <= w) lo = m;
            else hi = m - 1;
        }
        if (lo > 1 && Character.isHighSurrogate(t.charAt(lo - 1))) lo--;
        return t.substring(0, lo).trim() + "…";
    }

    /**
     * Картинка цілком, або значок, поки вантажиться. 21.12.2026 (гаммер: «скріншот в "інтерфейси спільноти" обрізаний - не
     * видно головного - інтерфейсу»): раніше вона заповнювала всю площу, а зайве обрізалось. Тепер видно всю, а поля, якщо
     * пропорції інші, займає вона ж, розмита і темніша.
     */
    private static void picture(Graphics2D g, BufferedImage img, int x, int y, int w, int h, FunIcon.Kind none) {
        g.setColor(new Color(0, 0, 0, 60));
        g.fillRect(x, y, w, h);
        if (img == null) {
            Icon i = new FunIcon(none, 44);
            i.paintIcon(null, g, x + (w - i.getIconWidth()) / 2, y + (h - i.getIconHeight()) / 2);
            return;
        }
        double kw = w / (double) img.getWidth(), kh = h / (double) img.getHeight();
        double fill = Math.max(kw, kh), whole = Math.min(kw, kh);
        Shape old = g.getClip();
        g.clipRect(x, y, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (fill / whole < (none == FunIcon.Kind.PALETTE ? 1.01 : 1.06)) { // майже ті самі пропорції: без волосини поля збоку
            whole = fill;
        } else {
            put(g, tiny(img), img, fill * 1.08, x, y, w, h);
            g.setColor(new Color(0, 0, 0, 120));
            g.fillRect(x, y, w, h);
        }
        put(g, img, img, whole, x, y, w, h);
        g.setClip(old);
    }

    private static void put(Graphics2D g, BufferedImage what, BufferedImage of, double k, int x, int y, int w, int h) {
        double dw = of.getWidth() * k, dh = of.getHeight() * k;
        if (DevicePixels.plain(g.getTransform())) { // 23.12.2026: на кількох ядрах, 1-2 мс замість 5-7 на картинку
            double sx = g.getTransform().getScaleX(), sy = g.getTransform().getScaleY();
            int pw = Math.max(1, (int) Math.ceil(dw * sx)), ph = Math.max(1, (int) Math.ceil(dh * sy));
            if ((long) pw * ph <= 16_000_000L) {
                DevicePixels.draw(g, DevicePixels.resize(what, pw, ph, what.getColorModel().hasAlpha()), x + (w - dw) / 2, y + (h - dh) / 2, (int) Math.round(dw), (int) Math.round(dh));
                return;
            }
        }
        java.awt.geom.AffineTransform t = java.awt.geom.AffineTransform.getTranslateInstance(x + (w - dw) / 2, y + (h - dh) / 2);
        t.scale(dw / what.getWidth(), dh / what.getHeight());
        g.drawImage(what, t, null);
    }

    /** Зменшена до кількох пікселів: розтягнута назад стає розмитим тлом. */
    private static BufferedImage tiny(BufferedImage img) {
        return DevicePixels.resize(img, 20, Math.max(2, Math.min(40, 20 * img.getHeight() / img.getWidth())), false);
    }

    static String version(String loader, String mc) {
        String l = loader == null ? "" : loader.toLowerCase(java.util.Locale.ROOT), n = "";
        if (l.startsWith("neo")) n = "NeoForge";
        else if (l.contains("forge")) n = "Forge";
        else if (l.contains("fabric")) n = "Fabric";
        else if (l.contains("quilt")) n = "Quilt";
        return ((n.isEmpty() ? "Minecraft" : n) + " " + (mc == null ? "" : mc)).trim();
    }

    /**
     * «Встановити», «Встановити інтерфейс», «Грати», якщо збірка вже є, або «Оновити» (21.12.2026), якщо автор виклав нову
     * версію. Нова версія для іншої гри встановлюється окремою збіркою: стара зі світами лишається.
     * {@code after}: встановлення скінчилось.
     */
    private JButton mainButton(final Hub.Item i, boolean green, final Consumer<Instance> after) {
        if (i.isSchem()) {
            Runnable add = () -> SchemUi.add(window(), i, () -> {
                marks();
                after.accept(null);
            });
            return green ? primary(FunIcon.Kind.BLUEPRINT, tr("community.schem.add"), add) : secondary(FunIcon.Kind.BLUEPRINT, tr("community.schem.add"), add);
        }
        if (i.isSkin()) {
            Runnable on = () -> SkinWear.wear(window(), () -> Hub.takeSkin(i.id), i.slim, () -> after.accept(null));
            return green ? primary(FunIcon.Kind.SKIN, tr("skinCatalog.wear"), on) : secondary(FunIcon.Kind.SKIN, tr("skinCatalog.wear"), on);
        }
        final Instance have = i.isLook() ? null : installed(BuildShare.launcher, i.id);
        final int ver = HubPack.versionOf(have);
        final boolean old = ver > 0 && i.ver > ver, same = !old || HubPack.sameGame(have, i.mc, i.loader);
        final Instance in = same ? have : null;
        FunIcon.Kind icon = i.isLook() ? FunIcon.Kind.PALETTE : in == null ? FunIcon.Kind.BOX : old ? FunIcon.Kind.ROCKET : FunIcon.Kind.PLAY;
        String text = tr(i.isLook() ? "community.hub.installLook" : in == null ? "share.install" : old ? "community.hub.upgrade" : "community.hub.play");
        Runnable run = () -> {
            if (i.isLook()) {
                HubPublish.installLook(window(), i);
            } else if (in == null) {
                install(window(), i, after);
            } else if (old) {
                MrpackUpdateFlow.updateHub(window(), BuildShare.launcher, in, x -> {
                    marks();
                    after.accept(x);
                });
            } else {
                if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(window())) return;
                Consumer<Instance> launch = UiHooks.launchInstance;
                if (launch != null) launch.accept(in);
            }
        };
        return green ? primary(icon, text, run) : secondary(icon, text, run);
    }

    /** Моя збірка, встановлена з публікації {@code pub}, або null. */
    static Instance installed(Launcher l, String pub) {
        if (l == null || pub.isEmpty()) return null;
        String name = FriendJoin.instanceForInvite("pub-" + pub, n -> find(l, n) != null);
        return name == null ? mineAll().get(pub) : find(l, name);
    }

    static Instance find(Launcher l, String name) {
        InstanceList all = l.getInstances();
        for (int i = 0; i < all.size(); i++) if (name.equals(all.get(i).getName()) && all.get(i).isLocal()) return all.get(i);
        return null;
    }

    /** Поставити збірку публікації: та сама перевірка файлу, що в збірки від друга. */
    static void install(Window owner, final Hub.Item i, final Consumer<Instance> done) {
        Launcher l = BuildShare.launcher;
        if (l == null || !CommunityDock.needLogin()) return;
        final Instance was = installed(l, i.id);
        final int ver = HubPack.versionOf(was);
        final boolean had = was != null, other = ver > 0 && i.ver > ver && !HubPack.sameGame(was, i.mc, i.loader);
        com.gummer.launcher.account.Friends.Invite v = i.toInvite(other ? i.key() + "." + i.ver : i.key());
        FriendInvite.installShare(owner, l, v, i, in -> {
            if (in != null && other) FriendJoin.rememberInvite(i.key(), in.getName()); // далі сторінка знає нову
            if (in != null && !had) Feed.add("install", PlayingNow.of(in), i.id);
            if (done != null) done.accept(in);
        });
    }

    /**
     * Показати скріншот у профілі і в «Скріншотах» разом з тим, з якої він гри (мережа). Назва лише в модпаків з Modrinth і
     * CurseForge та серверів GummerCraft: назву власної збірки гравець бачить тільки сам, а з вимкненим «Показувати друзям,
     * в що я граю» назви немає зовсім.
     */
    static String share(File f) throws java.io.IOException {
        String sid = com.gummer.launcher.account.Profile.share(f, ForumCompose.readShot(f, Hub.SHOT_BYTES));
        try {
            Launcher l = BuildShare.launcher;
            java.nio.file.Path at = f.toPath().toAbsolutePath().normalize();
            if (l != null) for (int i = 0; i < l.getInstances().size(); i++) {
                Instance in = l.getInstances().get(i);
                if (in.peekDir() == null || !at.startsWith(in.peekContentDir().toPath().toAbsolutePath().normalize())) continue;
                String mc = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(in), pack = "";
                com.gummer.launcher.account.Friends.Playing p = PlayingNow.of(in);
                com.fasterxml.jackson.databind.JsonNode info = com.gummer.launcher.modrinth.MrpackPacks.info(in);
                if (!com.gummer.launcher.account.Friends.showPlaying() || p == null) pack = "";
                else if ("staldayz".equals(p.kind)) pack = "StalDayZ";
                else if ("main".equals(p.kind)) pack = "GummerCraft Main";
                else if (info != null && !info.path("projectId").asText("").isEmpty()) pack = info.path("name").asText("");
                if ("main".equals(p == null ? "" : p.kind)) mc = p.ver;
                Shots.about(sid, pack, mc == null ? "" : mc);
                break;
            }
        } catch (Exception e) {
            // скріншот уже показано, без версії його просто не знайде фільтр
        }
        return sid;
    }

    private void shareShot(final File f) {
        action.setEnabled(false);
        CommunityDock.background(() -> {
            com.gummer.launcher.account.Profile.mine(false);
            return share(f);
        }, sid -> {
            action.setEnabled(true);
            Toasts.done(FunIcon.Kind.CAMERA, tr("profile.shot.shownTitle"), tr("profile.shot.shownText"));
            loadedAt = 0;
            reload();
        }, ex -> {
            action.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    private void publish() {
        if (!CommunityDock.needLogin()) return;
        HubPublish.open(window(), kind, null, id -> {
            loadedAt = 0;
            from = Find.ANY;
            labels();
            reload();
            openItem(id);
        });
    }

    // ------------------------------------------------------------------ сторінка публікації

    /**
     * 21.12.2026: клік по тегу гравця на сторінці публікації чи скріна: список цієї вкладки лише з цим тегом (фільтр
     * «Теги» над списком, прибирається хрестиком).
     */
    void showTag(String tag) {
        if (MINE.equals(from)) from = Find.ANY;
        back();
        filters.pick(Find.UTAG, tag);
        labels();
    }

    /** Сторінка скріна з «Скріншотів спільноти». */
    void openShot(String sid) {
        Toasts.visited("shot:" + sid);
        follow(SHOTS);
        if (shotOpen == null || !shotOpen.sid().equals(sid)) {
            open = null;
            shotOpen = new ShotPage(sid, null, () -> gone(sid, true));
            shotOpen.onTag(this::showTag);
            shotOpen.setBorder(new EmptyBorder(12, 0, 0, 0)); // як сторінка збірки: не впритул до заголовка
            arrows(shotOpen, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
            itemHost.removeAll();
            itemHost.add(closeBar, BorderLayout.NORTH);
            itemHost.add(shotOpen);
        }
        arrange();
        itemHost.revalidate();
        itemHost.repaint();
        grid.repaint();
        shotOpen.load();
        keysTo(shotOpen);
    }

    /** {@code k}: категорія публікації, якщо відома (null: її скаже сервер, див. {@link #follow}). */
    void openItem(String id, String k) {
        follow(k);
        openItem(id);
    }

    /** 28.12.2026: публікація ({@code shot}: скріншот) на останньому коментарі. */
    void openSaid(String id, boolean shot) {
        if (shot) {
            openShot(id);
            shotOpen.end();
        } else {
            openItem(id);
            open.toEnd = true; // сторінка вже завантажується
        }
    }

    void openItem(String id) {
        Toasts.visited("pub:" + id);
        shotOpen = null;
        if (open == null || !open.id.equals(id)) {
            open = new ItemPage(id);
            itemHost.removeAll();
            itemHost.add(closeBar, BorderLayout.NORTH);
            itemHost.add(open);
        }
        arrange();
        itemHost.revalidate();
        itemHost.repaint();
        grid.repaint(); // відкрита плитка підсвічена
        open.load();
        keysTo(open);
    }

    /** Що видно за цієї ширини: лише список, лише сторінка чи обидва. */
    private void arrange() {
        boolean item = open != null || shotOpen != null;
        two = item && pages.getWidth() >= SPLIT;
        list.setVisible(!item || two);
        itemHost.setVisible(item);
        closeBar.setVisible(two);
        pages.revalidate();
        pages.repaint();
        headChanged.run();
    }

    private void place() {
        int w = pages.getWidth(), h = pages.getHeight();
        if (!two) {
            list.setBounds(0, 0, w, h);
            itemHost.setBounds(0, 0, w, h);
            return;
        }
        // ліворуч вміщаються дві плитки (по 236 і зазор), праворуч сторінка не вужча за 420
        int lw = Math.max(300, Math.min(Math.min(540, w - 420), w * 45 / 100));
        if (grid.view() == 3) lw = Math.max(lw, Math.min(540, w - 380)); // щоб три плитки в ряд не були дрібними
        list.setBounds(0, 0, lw, h);
        itemHost.setBounds(lw + 1, 0, w - lw - 1, h);
    }

    /**
     * 22.12.2026 (гаммер: «Видалив зі спільноти - інтерфейси дві тестові інтерфейси і вони не видалились»): сервер їх видалив, а
     * список звірявся тихо ({@link #quiet}) і не мінявся, якщо гравець прокрутив його вниз. Видалене зникає одразу в усіх
     * списках, і звірка (чи пам'ять «Головної») його не повертає.
     */
    private static final Set<String> GONE = new HashSet<String>();

    /** Те, чого вже немає, зі списку прибрати. */
    static List<Hub.Item> left(List<Hub.Item> l) {
        if (GONE.isEmpty()) return l;
        List<Hub.Item> out = new ArrayList<Hub.Item>();
        for (Hub.Item i : l) if (!GONE.contains(i.id)) out.add(i);
        return out.size() == l.size() ? l : out;
    }

    /** Публікацію чи скріншот видалено ({@code forever}) або сховано: прибрати картку і повернутись до списку. */
    private void gone(String id, boolean forever) {
        if (forever) GONE.add(id);
        items.removeIf(i -> i.id.equals(id));
        shots.removeIf(x -> x.sid.equals(id));
        if (pick != null && pick.id.equals(id)) pick = null;
        loadedAt = 0;
        fill();
        back();
    }

    /** Закрити сторінку публікації чи скріншота, список не чіпати. */
    private void shut() {
        if (open == null && shotOpen == null) return;
        open = null;
        shotOpen = null;
        itemHost.removeAll();
        arrange();
    }

    private void back() {
        Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        boolean here = f != null && SwingUtilities.isDescendingFrom(f, itemHost);
        shut();
        arrange();
        refresh();
        if (here) keysTo(this); // інакше фокус стрибає на кнопку під панеллю, і Enter запустив би гру
    }

    private final class ItemPage extends JPanel {
        private final String id;
        private final DockFlow body = new DockFlow(100000, 10, 12); // один стовпець
        private final JScrollPane sp = scroll(body);
        private final ChatInput input;
        private final JPanel south = new JPanel(new BorderLayout(6, 0));
        private Hub.Info info;
        private int shot;
        private FeedView.HeartButton heart;
        private FeedView.StarsBar stars;
        private boolean busy, sending, again, toEnd;
        /** 21.12.2026: назви модів (null: ще не питали) і чи розгорнуто їх список; чи показано всі версії. */
        private List<Hub.Mod> mods;
        private boolean modsOpen, modsBusy, allNews;

        ItemPage(String id) {
            super(new BorderLayout());
            this.id = id;
            setOpaque(false);
            body.show(Collections.singletonList(DockFlow.full(new DockUi.Dots(tr("community.loading")))));
            add(sp, BorderLayout.CENTER);
            input = new ChatInput(tr("community.hub.commentHint"), Hub.COMMENT, this::send);
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(8, 12, 12, 12));
            sp.setBorder(new EmptyBorder(12, 0, 0, 0));
            south.add(input, BorderLayout.CENTER);
            JPanel low = new JPanel(new BorderLayout());
            low.setOpaque(false);
            low.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("community.send"), null, this::send), BorderLayout.SOUTH);
            south.add(low, BorderLayout.EAST);
            south.setVisible(false);
            add(south, BorderLayout.SOUTH);
            arrows(body, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT); // раніше за прокрутку, яка стрілки забирає собі
        }

        void step(int by) {
            int n = info.item.shots.length;
            shot = (shot + by + n) % n;
            body.repaint();
        }

        /** Моди збірки. {@code found}: розгорнути, лише якщо серед них є те, що шукали. */
        private void loadMods(final boolean found) {
            if (modsBusy || info == null) return;
            modsBusy = true;
            final Hub.Item i = info.item;
            CommunityDock.background(() -> HubMods.load(i), l -> {
                modsBusy = false;
                mods = l;
                modsOpen = !found || HubMods.any(l, search.getText());
                if (modsOpen) build();
            }, ex -> {
                modsBusy = false;
                if (!found) CommunityDock.toastError(ex);
            });
        }

        void load() {
            if (busy) return;
            busy = true;
            CommunityDock.background(() -> {
                if (coll || SAVED.contains(id)) return Hub.infoSaved(id); // і видалена автором, і прибрана модератором
                return Hub.info(id, true); // 22.12.2026: клік по публікації, сервер рахує перегляд
            }, i -> {
                busy = false;
                if (again) {
                    again = false;
                    load();
                    return;
                }
                if (info != null && info.item.ver != i.item.ver) mods = null; // автор оновив збірку: моди могли змінитись
                info = i;
                if (open == this) HubView.this.follow(i.item.kind);
                fresh(i.item);
                VIEWS.put(id, i.item.views);
                SAID.put(id, i.item.comments);
                grid.repaint();
                body.tail(south, "live".equals(i.item.state));
                List<String> said = names(Collections.singletonList(i.item));
                said.addAll(com.gummer.launcher.look.Say.titles(i.item.utags.toArray(new String[0])));
                if (!i.item.by.mine()) {
                    said.add(i.item.about);
                    for (Hub.Version v : i.versions) said.add(v.news);
                }
                for (Hub.Comment c : i.comments) if (!c.by.mine()) said.add(c.text);
                final Runnable show = () -> {
                    build();
                    if (toEnd) {
                        toEnd = false;
                        DockUi.toEnd(body);
                    }
                };
                if (com.gummer.launcher.look.Say.ready(said, POST, 3000, show)) show.run();
                if (mods == null && i.item.isBuild() && i.item.mods > 0 && (modsOpen || !search.getText().trim().isEmpty())) loadMods(!modsOpen);
            }, ex -> {
                busy = false;
                if (info == null) body.show(Collections.singletonList(DockFlow.full(empty(FunIcon.Kind.CONFUSED, CommunityDock.errorText(ex), null))));
                body.revalidate();
                body.repaint();
            });
        }

        void likes() {
            if (heart != null && info != null) heart.set(LIKED.contains(id), info.item.likes);
            if (stars != null && info != null) stars.set(rating(info.item));
        }

        void rewidth() {
            body.revalidate();
        }

        private void build() {
            final Hub.Item i = info.item;
            LookTheme.Palette p = LookTheme.palette();
            if (shot >= i.shots.length) shot = 0;
            List<Component> rows = new ArrayList<Component>();
            if (i.isSkin()) rows.add(skinStage == null ? (skinStage = new SkinStage(i)) : skinStage); // одна на сторінку: повернута мишею фігурка не стрибає назад
            else if (i.shots.length > 0) rows.add(new Gallery(i));
            rows.add(new Text(name(i), 18f, true, p.text));
            if (!"live".equals(i.state)) rows.add(new Text(tr("gone".equals(i.state) ? "community.saved.goneLong" : "community.saved.hiddenLong"), 13f, true,
                    "gone".equals(i.state) ? p.text2 : p.danger));

            JPanel by = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[][0:0:,grow,fill]", "[]0[]"));
            by.setOpaque(false);
            by.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            by.add(new JLabel(new AccountUi.Avatar(i.by.nick, 32, null, false, i.by.uuid, i.by.avatar)), "spany 2");
            JPanel nick = new JPanel(new NameFlow());
            nick.setOpaque(false);
            nick.add(DockUi.plain(i.by.nick, 13.5f, true, ProfileBadges.nickColor(i.by.badges, p.text)));
            ProfileBadges.addIcons(nick, i.by.badges, 14);
            by.add(nick, "wrap, wmin 0");
            by.add(withViews(DockUi.plain(tr("community.hub.date", CommunityDock.ago(i.created)), 11.5f, false, p.text3), views(i)), "wmin 0");
            by.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) PlayerCard.open(window(), i.by.nick);
                }
            });
            rows.add(by);

            StringBuilder facts = new StringBuilder(i.isLook() ? "" : i.isSkin() ? tr(i.slim ? "serverAccount.armsSlim" : "serverAccount.armsClassic") : i.isSchem() ? SchemUi.facts(i.w, i.h, i.l, i.blocks, i.mc) : version(i.loader, i.mc));
            if (i.mods > 0) facts.append("  •  ").append(tr("community.hub.mods", i.mods));
            if (!i.tags.isEmpty()) facts.append("  •  ").append(HubFilters.tags(i.tags));
            if (i.ver > 1) facts.append("  •  ").append(tr("community.hub.ver", i.ver));
            // 22.12.2026: у збірці без вкладених файлів лише список модів, і «0.1 МБ» виглядало розміром усієї збірки
            if (i.isLook() || i.isBuild() && i.size >= 1 << 20) facts.append("  •  ").append(tr("community.hub.size", FriendInvite.mb(i.size)));
            facts.append("  •  ").append(tr(i.isSchem() ? "community.schem.got" : i.isSkin() ? "community.skin.got" : "community.hub.got", i.got));
            rows.add(new Text(facts.indexOf("  •  ") == 0 ? facts.substring(5) : facts.toString(), 12.5f, false, p.text2));
            if (!i.utags.isEmpty()) rows.add(HubFilters.tagRow(i.utags, HubView.this::showTag));
            rows.add(buttons(i));
            if (i.isSkin() && !"hidden".equals(i.state)) rows.add(skinButtons(i));
            if (i.isSchem()) {
                Instance in = mineAll().get(i.id);
                if (in != null) rows.add(new Text(tr("community.schem.here", LaunchBar.titleOf(in)), 12.5f, false, p.accentText));
                if (!i.needs.isEmpty()) rows.add(new Text(tr("community.schem.needs", String.join(", ", i.needs)), 12.5f, false, p.text2));
                if (i.commands) rows.add(new Text(tr("community.schem.commands"), 12.5f, false, p.text2));
            }
            // уже встановлена: спершу новини версій; незнайома збірка: спершу опис і моди
            boolean here = i.isBuild() && installed(BuildShare.launcher, i.id) != null;
            if (here) news(rows, i);
            if (!i.about.isEmpty()) rows.add(new Text(say(i.by, i.about), 13.5f, false, p.text));
            JPanel auto = i.by.mine() ? null : com.gummer.launcher.look.Say.noteTitled(this::build, i.title, i.about);
            if (auto != null) rows.add(auto);
            if (i.isBuild() && i.mods > 0) {
                boolean on = modsOpen && mods != null;
                rows.add(new AdaptRow(null, 34, secondary(FunIcon.Kind.BOX, tr(on ? "community.hub.modsHide" : "community.hub.modsShow", i.mods), () -> {
                    if (mods == null) {
                        loadMods(false);
                        return;
                    }
                    modsOpen = !modsOpen;
                    build();
                })));
                if (on && HubMods.pages(mods)) rows.add(new Text(tr("community.hub.modsTip"), 12f, false, p.text3));
                if (on) rows.add(new HubMods(mods, search.getText()));
            }
            if (!i.missing.isEmpty()) rows.add(new Text(tr("community.hub.missing", i.missing), 12.5f, false, p.text2));
            if (!here) news(rows, i);
            if ("live".equals(i.state)) { // видаленої автором коментарів уже немає
                rows.add(new Text(tr("community.hub.comments", info.comments.size()), 14.5f, true, p.text));
                if (info.comments.isEmpty()) rows.add(new Text(tr("community.hub.noComments"), 12.5f, false, p.text3));
                for (Hub.Comment c : info.comments) rows.add(new Said(c));
            }
            body.show(rows);
            body.revalidate();
            body.repaint();
        }

        /**
         * 21.12.2026: що автор написав про нові версії. Встановлено старішу: усе, що з'явилось після неї; інакше остання
         * новина, решта за кнопкою.
         */
        private void news(List<Component> rows, final Hub.Item i) {
            LookTheme.Palette p = LookTheme.palette();
            int newest = 0, ver = !i.isBuild() ? 0 : HubPack.versionOf(installed(BuildShare.launcher, i.id));
            for (Hub.Version v : info.versions) {
                if (v.news.isEmpty()) continue;
                newest = Math.max(newest, v.ver);
            }
            if (newest == 0) return;
            boolean since = ver > 0 && ver < newest;
            String text = HubPack.changelog(info.versions, allNews ? 0 : since ? ver : newest - 1);
            if (text == null) return;
            rows.add(new Text(tr("community.hub.news"), 14.5f, true, p.text));
            rows.add(new Text(say(i.by, text), 13f, false, p.text2));
            if (allNews || !text.equals(HubPack.changelog(info.versions, 0))) rows.add(new AdaptRow(null, 34, secondary(null, tr(allNews ? "community.hub.newsLess" : "community.hub.newsAll"), () -> {
                allNews = !allNews;
                build();
            })));
        }

        private SkinStage skinStage;

        /** 27.12.2026: домалювати, скачати чи забрати скін у «Мої скіни». */
        private JPanel skinButtons(final Hub.Item i) {
            JButton draw = secondary(FunIcon.Kind.PENCIL, tr("skinCatalog.edit"), () -> SkinStage.load(i, png -> SkinWear.paint(window(), SkinCatalogWindow.pixels(png), i.slim), CommunityDock::toastError));
            JButton down = secondary(FunIcon.Kind.DOWNLOAD, tr("skin.download"), () -> takeSkin(i, png -> {
                String f = SkinWear.save(ItemPage.this, png, "skin-" + i.id.substring(0, 6) + ".png");
                if (f != null) Toasts.done(FunIcon.Kind.DOWNLOAD, tr("skinCatalog.saved"), f);
            }));
            JButton mine = secondary(FunIcon.Kind.FOLDER, tr("mySkins.to"), () -> takeSkin(i, png -> {
                MySkins.add(BuildShare.launcher.getBaseDir(), SkinCatalogWindow.pixels(png), i.slim);
                Toasts.done(FunIcon.Kind.SKIN, tr("mySkins.added"), name(i));
            }));
            return new AdaptRow(null, 36, draw, down, mine);
        }

        private void takeSkin(final Hub.Item i, final Taken use) {
            if (!CommunityDock.needLogin()) return;
            CommunityDock.background(() -> Hub.takeSkin(i.id), png -> {
                try {
                    use.run(png);
                } catch (IOException e) {
                    Toasts.done(FunIcon.Kind.SKIN, name(i), tr("serverAccount.skinSaveFailed", String.valueOf(e.getMessage())));
                }
            }, CommunityDock::toastError);
        }

        private JPanel buttons(final Hub.Item i) {
            final JButton main = mainButton(i, true, x -> {
                marks();
                load();
            });
            heart = new FeedView.HeartButton(LIKED.contains(i.id), i.likes, on -> {
                if (on) LIKED.add(i.id);
                else LIKED.remove(i.id);
                CommunityDock.background(() -> Hub.like(i.id, on), n -> {
                    if (heart != null) heart.set(LIKED.contains(i.id), n);
                }, CommunityDock::toastError);
            });
            stars = new FeedView.StarsBar(rating(i), !i.by.mine(), n -> CommunityDock.background(() -> Hub.rate(i.id, n), r -> {
                RATES.put(i.id, r);
                RATED.put(i.id, r.mine);
                if (stars != null) stars.set(r);
                grid.repaint();
            }, ex -> {
                if (stars != null) stars.set(rating(i));
                CommunityDock.toastError(ex);
            }));
            final DockUi.Round dots = new DockUi.Round(new FunIcon(FunIcon.Kind.WRENCH, 18), 34, null, tr("community.hub.moreTip"), null, () -> {
            });
            dots.addActionListener(e -> menu(i, dots));
            final JButton keep = saveButton(i);
            if (!"live".equals(i.state)) { // у колекції: встановити (видалена автором) і прибрати з колекції
                AdaptRow b = "gone".equals(i.state) ? new AdaptRow(null, 36, main, keep) : new AdaptRow(null, 36, keep);
                return b;
            }
            loadFollow(i);
            followBtn = secondary(FunIcon.Kind.VIEWS, tr("community.follow.off"), () -> follow(i, 0));
            followText();
            AdaptRow b = i.by.mine() || !i.isBuild() ? new AdaptRow(null, 36, main, heart, stars, keep, dots).alone()
                    : new AdaptRow(null, 36, main, heart, stars, keep, followBtn, dots).alone();
            return !i.isBuild() ? b : b.tail(secondary(FunIcon.Kind.PARTY, tr("community.hub.party"), () -> PartyView.playPub(i)));
        }

        /** Стежу за публікацією, за автором; null: сервер ще не сказав або гравець не ввійшов. */
        private boolean[] follow;
        private JButton followBtn;

        private void loadFollow(final Hub.Item i) {
            if (follow != null || i.by.mine() || ServerAccount.saved() == null) return;
            CommunityDock.background(() -> com.gummer.launcher.account.Plus.following(id), f -> {
                follow = f;
                followText();
            }, ex -> {
            });
        }

        private void followText() {
            if (followBtn == null) return;
            boolean on = follow != null && follow[0];
            followBtn.setText(tr(on ? "community.follow.on" : "community.follow.off"));
            followBtn.setIcon(new FunIcon(on ? FunIcon.Kind.CHECK : FunIcon.Kind.VIEWS, 18));
            followBtn.setToolTipText(tr(on ? "community.follow.onTip" : "community.follow.offTip"));
        }

        /** {@code n}: 0 публікація, 1 автор. */
        private void follow(final Hub.Item i, final int n) {
            if (!CommunityDock.needLogin()) return;
            final boolean want = follow == null || !follow[n];
            CommunityDock.background(() -> {
                com.gummer.launcher.account.Plus.follow(n == 0 ? "pub" : "author", n == 0 ? i.id : i.by.nick, want);
                return null;
            }, r -> {
                if (follow == null) follow = new boolean[2];
                follow[n] = want;
                followText();
                Toasts.done(FunIcon.Kind.VIEWS, tr(want ? "community.follow.doneTitle" : "community.follow.undoneTitle"),
                        tr(!want ? "community.follow.undone" : n == 0 ? "community.follow.donePub" : "community.follow.doneAuthor", n == 0 ? name(i) : i.by.nick));
            }, CommunityDock::toastError);
        }

        /** 21.12.2026: «В колекцію» / «У колекції» (повторний клік прибирає). */
        private JButton saveButton(final Hub.Item i) {
            final boolean[] on = {SAVED.contains(i.id)};
            final JButton b = secondary(on[0] ? FunIcon.Kind.CHECK : FunIcon.Kind.FOLDER, tr(on[0] ? "community.saved.in" : "community.saved.add"), null);
            b.setToolTipText(tr(on[0] ? "community.saved.removeTip" : "community.saved.addTip"));
            b.addActionListener(e -> {
                if (!CommunityDock.needLogin()) return;
                final boolean want = !SAVED.contains(i.id);
                b.setEnabled(false);
                CommunityDock.background(() -> Hub.save(i.id, want), now -> {
                    b.setEnabled(true);
                    if (now) SAVED.add(i.id);
                    else SAVED.remove(i.id);
                    savedAt = System.nanoTime();
                    b.setIcon(new FunIcon(now ? FunIcon.Kind.CHECK : FunIcon.Kind.FOLDER, 18));
                    b.setText(tr(now ? "community.saved.in" : "community.saved.add"));
                    b.setToolTipText(tr(now ? "community.saved.removeTip" : "community.saved.addTip"));
                    Toasts.done(FunIcon.Kind.FOLDER, tr(now ? "community.saved.addedTitle" : "community.saved.removedTitle"), name(i));
                    if (coll && !now) {
                        back();
                        reload();
                    }
                }, ex -> {
                    b.setEnabled(true);
                    CommunityDock.toastError(ex);
                });
            });
            return b;
        }

        private void menu(final Hub.Item i, Component at) {
            JPopupMenu m = DockUi.menu();
            DockUi.item(m, FunIcon.Kind.SEND, tr("community.share.item"), () -> ShareCards.share(window(), "[gcpub:" + i.id + "]", name(i)));
            // 22.12.2026 (гаммер вибрав: «Стежити за збіркою»)
            if (!i.by.mine() && follow != null) {
                if (i.isBuild()) DockUi.item(m, FunIcon.Kind.VIEWS, tr(follow[0] ? "community.follow.pubOff" : "community.follow.pubOn"), () -> follow(i, 0));
                DockUi.item(m, FunIcon.Kind.FRIENDS, tr(follow[1] ? "community.follow.authorOff" : "community.follow.authorOn", i.by.nick), () -> follow(i, 1));
            }
            DockUi.separator(m);
            if (i.by.mine()) {
                DockUi.item(m, FunIcon.Kind.PENCIL, tr("community.hub.edit"), () -> HubPublish.open(window(), i.kind, i, x -> changed()));
                if (!i.isSkin()) DockUi.item(m, FunIcon.Kind.ROCKET, tr(i.isSchem() ? "community.schem.update" : i.isLook() ? "community.hub.updateLook" : "community.hub.update"), () -> HubPublish.update(window(), i, this::changed));
                DockUi.separator(m);
                DockUi.item(m, FunIcon.Kind.TRASH, tr("community.hub.delete"), () -> {
                    if (JOptionPane.showConfirmDialog(window(), tr("community.hub.deleteAsk", name(i)), tr("community.hub.delete"),
                            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
                    CommunityDock.background(() -> {
                        Hub.delete(i.id);
                        return null;
                    }, r -> gone(i.id, true), CommunityDock::toastError);
                });
            } else {
                DockUi.item(m, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> {
                    if (!CommunityDock.needLogin()) return;
                    final String why = CommunityDock.askReason(window(), tr("community.hub.reportTitle", name(i)), null);
                    if (why != null) reported(() -> Hub.report(i.id, why));
                });
            }
            if (com.gummer.launcher.account.Forum.newsWriter()) { // обирає той, хто пише новини
                final boolean now = info != null && info.pick;
                DockUi.item(m, FunIcon.Kind.STAR, tr(now ? "community.hub.pickOff" : "community.hub.pickOn"), () -> CommunityDock.background(() -> {
                    Hub.pick(i.id, !now);
                    return null;
                }, r -> {
                    loadedAt = 0;
                    Toasts.done(FunIcon.Kind.STAR, tr(now ? "community.hub.pickOffDone" : "community.hub.pickOnDone"), name(i));
                    load();
                }, CommunityDock::toastError));
            }
            if (PlayerCard.isMod() && !i.by.mine()) {
                JMenu mod = DockUi.submenu(m, FunIcon.Kind.SHIELD, tr("community.mod.section"));
                // 21.12.2026 (гаммер: «дай можливість адмінам редагувати усе що є в спільноті»): та сама форма, що в автора
                DockUi.item(mod, FunIcon.Kind.PENCIL, tr("community.hub.modEdit"), () -> HubPublish.open(window(), i.kind, i, x -> changed()));
                DockUi.item(mod, FunIcon.Kind.EYE, tr("community.hub.hide"), () -> CommunityDock.background(() -> {
                    Hub.modHide(i.id, true);
                    return null;
                }, r -> {
                    gone(i.id, false);
                    Toasts.done(FunIcon.Kind.SHIELD, tr("community.hub.hiddenTitle"), name(i), 12000, new String[]{tr("community.hub.unhide")},
                            k -> CommunityDock.background(() -> {
                                Hub.modHide(i.id, false);
                                return null;
                            }, x -> reload(), CommunityDock::toastError));
                }, CommunityDock::toastError));
                DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.hub.delete"), () -> ModTools.remove(window(), "pub", i.id, tr("community.hub.delete"),
                        tr("community.mod.removePubAsk", name(i), i.by.nick), null, () -> gone(i.id, true)));
            }
            DockUi.showInside(m, at, 0, at.getHeight() + 2);
        }

        private void changed() {
            Pics.forget(id);
            loadedAt = 0;
            load();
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
                Hub.comment(id, t);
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

        /** Великий скрін і мініатюри решти; клік по великому відкриває перегляд на весь екран. */
        private final class Gallery extends JComponent implements DockFlow.Tall {
            private static final int SMALL = 46;
            private final Hub.Item i;
            /** Наступний кадр рухомого інтерфейсу; сторінки не видно: ніхто не малює і таймер стоїть. */
            private final Timer beat = new Timer(80, e -> {
                if (isShowing()) next();
            });

            private void next() {
                if (com.gummer.launcher.look.Scrolling.elsewhere(this)) beat.restart();
                else repaint(0, 0, getWidth(), big(getWidth()));
            }

            Gallery(final Hub.Item i) {
                this.i = i;
                beat.setRepeats(false);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseReleased(MouseEvent e) {
                        if (!SwingUtilities.isLeftMouseButton(e)) return;
                        int big = big(getWidth());
                        ItemPage.this.requestFocusInWindow(); // далі можна стрілками
                        if (e.getY() < big) {
                            view();
                            return;
                        }
                        int n = e.getX() / (SMALL * 16 / 9 + 6);
                        if (e.getY() > big + 6 && n < i.shots.length) {
                            shot = n;
                            repaint();
                        }
                    }
                });
            }

            private int big(int w) {
                return Math.min(w * 9 / 16, 460);
            }

            @Override
            public int heightFor(int w) {
                return big(w) + (i.shots.length > 1 ? SMALL + 6 : 0);
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                int w = getWidth(), h = big(w);
                // 20.12.2026 (гаммер: «скрол ... в 3фпс»): картинка до 1600x1000 масштабувалась крізь закруглену обрізку на
                // кожному кадрі прокрутки, тепер готова під цей розмір з кешу
                BufferedImage full = Pics.get(i, i.shots[shot], false, this);
                if (!moving(g, w, h)) DevicePixels.draw(g, Round.of(full != null ? full : Pics.get(i, i.shots[shot], true, this), w, h, 18, DevicePixels.scale(g), icon(i.kind)), 0, 0, w, h);
                if (i.shots.length > 1) for (int n = 0; n < i.shots.length; n++) {
                    int x = n * (SMALL * 16 / 9 + 6), sw = SMALL * 16 / 9;
                    DevicePixels.draw(g, Round.of(Pics.get(i, i.shots[n], true, this), sw, SMALL, 10, DevicePixels.scale(g), icon(i.kind)), x, h + 6, sw, SMALL);
                    if (n != shot) {
                        g.setColor(new Color(0, 0, 0, 90));
                        g.fill(new java.awt.geom.RoundRectangle2D.Double(x, h + 6, sw, SMALL, 10, 10));
                    }
                }
                g.dispose();
            }

            /** Перший скріншот рухомого інтерфейсу замінює його анімація; поки вона вантажиться або йде гра, видно скріншот. */
            private boolean moving(Graphics2D g, int w, int h) {
                if (i.clip == 0 || i.shots[shot] != 0 || !com.gummer.launcher.util.RunningGame.list().isEmpty()) return false;
                com.gummer.launcher.swing.MovingImage m = LookClip.of(i, this);
                if (m == null) return false;
                double sc = DevicePixels.scale(g);
                BufferedImage f = com.gummer.launcher.swing.MovingImage.frameFor(m, DevicePixels.px(w, sc), DevicePixels.px(h, sc));
                Graphics2D c = (Graphics2D) g.create();
                c.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 18, 18));
                picture(c, f, 0, 0, w, h, icon(i.kind));
                c.dispose();
                beat.setInitialDelay(Math.max(30, Math.min(1000, m.left())));
                beat.restart();
                return true;
            }

            private void view() {
                final Launcher l = BuildShare.launcher;
                if (l == null) return;
                CommunityDock.background(() -> {
                    File dir = new File(l.getTemporaryDir(), "hub-shots");
                    dir.mkdirs();
                    File[] fs = new File[i.shots.length];
                    for (int n = 0; n < fs.length; n++) {
                        fs[n] = new File(dir, i.id + "-" + (n + 1) + ".jpg");
                        java.nio.file.Files.write(fs[n].toPath(), Hub.image(i.id, i.shots[n], false));
                    }
                    return fs;
                }, fs -> ScreenshotViewer.show(window(), fs, shot, n -> Pics.get(i, i.shots[n], true, Gallery.this)), CommunityDock::toastError);
            }
        }

        /** Коментар: права кнопка або прапорець для скарги і видалення. */
        private final class Said extends JPanel implements DockFlow.Tall {
            private final javax.swing.text.JTextComponent text;

            Said(final Hub.Comment c) {
                super(Mig.of("insets 8 10 8 10, gap 8 1, fillx", "[][0:0:,grow,fill][pref!]", "[]1[]"));
                setOpaque(false);
                LookTheme.Palette p = LookTheme.palette();
                AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(c.by.nick, 28, null, false, c.by.uuid, c.by.avatar), () -> PlayerCard.open(window(), c.by.nick));
                add(face, "spany 2, aligny top, " + face.at());
                JPanel nick = new JPanel(new NameFlow());
                nick.setOpaque(false);
                nick.add(DockUi.plain(c.by.nick, 12.5f, true, ProfileBadges.nickColor(c.by.badges, p.text)));
                ProfileBadges.addIcons(nick, c.by.badges, 13);
                nick.add(Box.createHorizontalStrut(8));
                nick.add(CommunityDock.agoLabel("", c.at, 11.5f));
                add(nick, "wmin 0");
                final boolean mine = c.by.mine(), own = mine || info.item.by.mine() || PlayerCard.isMod();
                JButton b = CommunityDock.flat(new JButton(new FunIcon(own ? FunIcon.Kind.TRASH : FunIcon.Kind.FLAG, 15)));
                b.setMargin(new Insets(0, 2, 0, 2));
                b.setToolTipText(tr(own ? "community.hub.commentDelete" : "community.menu.report"));
                b.addActionListener(e -> {
                    if (!CommunityDock.needLogin()) return;
                    if (own) {
                        if (JOptionPane.showConfirmDialog(window(), tr("community.hub.commentDeleteAsk"), tr("community.hub.commentDelete"),
                                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
                        CommunityDock.background(() -> {
                            Hub.commentDelete(c.cid);
                            return null;
                        }, r -> load(), CommunityDock::toastError);
                    } else {
                        final String why = CommunityDock.askReason(window(), tr("community.report.titleMsg", c.by.nick), "«" + c.text + "»");
                        if (why != null) reported(() -> Hub.reportComment(c.cid, why));
                    }
                });
                add(b, "wrap");
                text = Selections.clearable(KidUi.words(say(c.by, c.text), 13f));
                add(text, "spanx 2, wmin 0, wrap");
                JPanel auto = c.by.mine() ? null : com.gummer.launcher.look.Say.note(POST, ItemPage.this::build, c.text);
                if (auto != null) add(auto, "skip 1, spanx 2, wmin 0");
            }

            @Override
            public int heightFor(int w) {
                return wrapped(this, text, w - 20 - 28 - 8);
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(DockUi.alpha(Color.WHITE, 14));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g.dispose();
            }
        }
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

        @Override
        public int heightFor(int w) {
            return wrapped(this, t, w);
        }
    }

    // ------------------------------------------------------------------ картинки

    /** Скріни публікацій: у пам'яті лише останні, вантажаться у два потоки, готова картинка сама перемальовує картку. */
    /** Картинки з закругленими кутами під розмір на екрані: прокрутка лише копіює їх. */
    static final class Round {
        private static final Map<String, BufferedImage> MADE = new LinkedHashMap<String, BufferedImage>(32, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
                return size() > 90;
            }
        };

        /** {@code src} null: значок, поки вантажиться (не кешується). */
        static BufferedImage of(BufferedImage src, int w, int h, int arc, double sc, FunIcon.Kind none) {
            String key = src == null ? null : System.identityHashCode(src) + ":" + w + "x" + h + "@" + sc + ":" + arc;
            BufferedImage have = key == null ? null : MADE.get(key);
            if (have != null) return have;
            int dw = Math.max(1, DevicePixels.px(w, sc)), dh = Math.max(1, DevicePixels.px(h, sc));
            BufferedImage img = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D c = DockUi.smooth(img.createGraphics());
            c.scale(dw / (double) Math.max(1, w), dh / (double) Math.max(1, h));
            c.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            c.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, arc, arc));
            picture(c, src, 0, 0, w, h, none);
            c.dispose();
            if (key != null) MADE.put(key, img);
            return img;
        }

        /** Те саме, але картинка заповнює все місце, зайве обрізано по боках. */
        static BufferedImage cover(BufferedImage src, int w, int h, int arc, double sc) {
            return of(LobbyPics.fill(src, Math.max(1, w), Math.max(1, h)), w, h, arc, sc, FunIcon.Kind.CAMERA);
        }
    }

    static final class Pics {
        private static final int MAX = 60;
        private static final Map<String, BufferedImage> READY = new LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
                return size() > MAX;
            }
        };
        private static final Map<String, List<Component>> WAIT = new java.util.HashMap<String, List<Component>>();
        private static final Map<String, Long> FAILED = new java.util.HashMap<String, Long>();
        private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "community-pictures");
            t.setDaemon(true);
            return t;
        });

        /** Потік Swing. null: ще немає, {@code who} перемалюється, коли буде. */
        static BufferedImage get(Hub.Item i, final int n, final boolean thumb, Component who) {
            final String id = i.id;
            return get(id + "/" + n + (thumb ? "t" : "") + "/" + i.updated, () -> Hub.image(id, n, thumb), who);
        }

        /** 22.12.2026: картинка сторінки лоббі. */
        static BufferedImage get(com.gummer.launcher.account.Lobby.World w, final int n, final boolean thumb, Component who) {
            final String id = w.id;
            return get("w" + id + "/" + n + (thumb ? "t" : "") + "/" + w.pics, () -> com.gummer.launcher.account.Lobby.image(id, n, thumb), who);
        }

        /** 22.12.2026: обкладинка публікації, вкладеної в допис: самої публікації тут немає, лише її номер. */
        static BufferedImage get(final com.gummer.launcher.account.Forum.Att a, Component who) {
            return get(a.pub + "/" + a.pubShot + "t/" + a.pubAt, () -> Hub.image(a.pub, a.pubShot, true), who);
        }

        static BufferedImage get(final String key, final java.util.concurrent.Callable<byte[]> load, Component who) {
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
                    img = LookPack.picture(load.call());
                } catch (Exception e) {
                    // немає мережі чи картинку прибрали: лишиться значок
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

        static void forget(String id) {
            for (java.util.Iterator<String> it = READY.keySet().iterator(); it.hasNext(); ) if (it.next().startsWith(id + "/")) it.remove();
        }
    }
}
