/*
 * GummerCraft Launcher
 * Copyright (C) 2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.popup.Notification;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 17.11.2026 (власник: «окрема іконка модрінт. гравець на неї тисне та прямо там, де бекграунд у інших версіях та
 * модпаках, гравець зможе подивитись усі модпаки з модрінт та обравши версію поставити її у відповідний лоадер, і вона
 * з'явиться у випадаючому меню»). Сторінка модпаків Modrinth на місці головної області вікна (рядок «Modrinth» зліва):
 * пошук, фільтр завантажувача і версії гри, у кожного модпака список версій, які лаунчер уміє ставити, і «Встановити».
 * Модпак стає збіркою {@code mrpack-*} у виборі версії свого завантажувача (InstanceList, InstanceCopies.sectionOf).
 * Мережа лише в пулі Modrinth ({@link ModrinthBrowse#POOL}), потік інтерфейсу не чекає.
 *
 * <p>17.11.2026 (власник: «розділи це на модпаки та моди - щоб гравець і моди міг качати прямо з Modrinth ... і обирати,
 * в який вже скачаний модпак їх встановити (який підходить по лоадеру та версії), або створити новий модпак з цим
 * модом»; «сортування, фільтри за категоріями, на встановленому модпаку "Грати"»): вкладки «Модпаки» і «Моди»,
 * порядок (популярні, нові, оновлені), категорія; у мода «Встановити» зі списком збірок, куди він підходить, і «Нова
 * збірка з цим модом»; у встановленого модпака «Грати» і, якщо вийшла новіша версія, «Оновити до ...».</p>
 *
 * <p>1.40.0 (24.11.2026, власник: «зроби тут вкладку CurseForge і скачку модпаків з курсфордж точно як з модрінта»):
 * та сама сторінка в режимі CurseForge ({@code curse}): лише модпаки, категорії CurseForge, пошук і версії через наш
 * проксі (curseforge.CurseBrowse), «Встановити» ставить zip-збірку CurseForge. Оновлення встановленого модпака
 * CurseForge поки немає (MrpackUpdate вміє лише Modrinth).</p>
 *
 * <p>24.11.2026 (власник: «модпаки одним кліком - курсфордж працювали так само як модрінт - мали вкладку і модпаки, і
 * моди»): у режимі CurseForge теж вкладка «Моди» з тими самими «Встановити в збірку» і «Нова збірка з цим модом»
 * (curseforge.CurseBrowse.modVersions і installFile), категорії свого виду.</p>
 */
public final class ModrinthPage extends JPanel {

    private static final Logger log = Logger.getLogger(ModrinthPage.class.getName());
    private static final int ICON = 48;
    /** Скільки найдовше чекати іконки сторінки під крапками (19.12.2026, тест 1.46, 62). */
    private static final long ICON_WAIT_MS = 1500;
    private static final String[] LOADERS = {null, "fabric", "forge", "neoforge", "quilt"};
    /** Скільки версій показати одразу (решта за «Показати всі»). */
    private static final int FIRST_VERSIONS = 6;

    private final Launcher launcher;
    /** 1.40.0: сторінка CurseForge, інакше Modrinth. */
    private final boolean curse;

    /** Звідки показане зараз. 25.12.2026: мап на Modrinth немає, тож вкладка «Мапи» і там бере їх з CurseForge. */
    private boolean cf() {
        return cf(kind);
    }

    private boolean cf(ModrinthBrowse.Kind k) {
        return curse || k == ModrinthBrowse.Kind.WORLD;
    }
    /** Категорії CurseForge {id, назва} для поточної вкладки, довантажуються при її першому показі. */
    /** Модпак встановлено: назва нової збірки (вікно перечитує список і вибирає її). */
    private final Consumer<String> installed;
    /** «Грати»: назва збірки, яку вибрати і запустити. */
    private final Consumer<String> play;
    private ModrinthBrowse.Kind kind = ModrinthBrowse.Kind.MODPACK;
    private final JLabel title = LookUi.title(tr("mpage.title"), 22f);
    /**
     * 20.11.2026 (власник: «Де кнопка зміни дизайну?»): місце праворуч у шапці. Бібліотека переносить сюди «Вигляд» з
     * лайком, бо сторінка закриває героя, де вони живуть; у Склі та Класиці порожнє (там «Вигляд» у бічній панелі).
     */
    private final JPanel headerSlot = new JPanel(new BorderLayout());

    public JPanel headerSlot() {
        return headerSlot;
    }
    private final WrapText hint;
    /** 25.12.2026 (ідея №42): замість списку з однією категорією. */
    private final ModFilters filter;
    /** 25.12.2026 (ідея №42): «Обрані моди», спільні для сторінок Modrinth і CurseForge. */
    private final com.gummer.launcher.manage.ModCart cart = com.gummer.launcher.manage.ModCart.of("add+");
    private final ModCartUi.Bar cartBar;
    private final Runnable cartChanged = () -> results().repaint();
    /** Скільки сторінок поспіль довантажено саме, бо все на них сховано («Не показувати встановлені»). */
    private int autoPages;
    private final JComboBox<String> sortBox = new JComboBox<String>();
    private boolean adjusting;

    private final JTextField search = com.gummer.launcher.look.SearchFocus.of(new JTextField());
    private final JComboBox<String> loaderBox = new JComboBox<String>();
    private final JComboBox<String> gameBox = new JComboBox<String>();
    // 17.11.2026: список тягнеться рівно по ширині видимої області (Scrollable), тож висота описів рахується від
    // справжньої ширини (див. WrapText)
    private final JPanel results = new WidthTrack(Mig.of("insets 0 0 8 0, gap 0 8, wrap 1, fillx", "[grow,fill]", ""));
    private final JScrollPane scroll;
    /** 06.12.2026: «Завантажую» з крапками, що біжать (гаммер: «хоча б якийсь "індикатор завантаження"»). */
    private final com.gummer.launcher.look.Loading.Dots status = new com.gummer.launcher.look.Loading.Dots();
    private final JButton more = LookUi.secondary(new JButton(tr("manage.browse.more")));
    private final Timer debounce;

    private int generation;
    private int offset;
    private boolean loadedOnce;
    private boolean gamesLoaded;
    private boolean busy;
    /** 05.12.2026: вкладки «Модпаки» і «Моди» (для {@link #focusMod}). */
    private com.gummer.launcher.look.ListModeSwitch tabs;
    /** 05.12.2026: мод, який показати, щойно сторінку відкриють (див. {@link #focusMod}). */
    private ModrinthBrowse.Hit pendingFocus;
    /** 05.12.2026: мод, чия картка після пошуку стає першою, з рамкою. */
    private ModrinthBrowse.Hit focusHit;
    /** 27.12.2026: вкладка картки {@link #focusHit}: мод із пошуку збірки чи модпак зі сторінки гравця. */
    private ModrinthBrowse.Kind focusAs = ModrinthBrowse.Kind.MOD;
    /** 20.12.2026: замість картки мода повторити пошук іншої сторінки: {запит, вкладка, модлоадер, версія гри}. */
    private Object[] pendingLike;
    /** 20.12.2026: відкрити знайдене на сторінці другого сайту (дає вікно, див. {@link #otherSite}). */
    private java.util.function.BiConsumer<ModrinthBrowse.Hit, ModrinthBrowse.Kind> openOther;
    private JPanel otherRow;

    public void setOpenOther(java.util.function.BiConsumer<ModrinthBrowse.Hit, ModrinthBrowse.Kind> open) {
        openOther = open;
    }

    /**
     * 20.12.2026 (гаммер: «чому знайшло FTB Quests лише для неофордж, якщо їх є два»): наступний {@link #focusMod}
     * покаже не одну картку, а той самий пошук, що і на сторінці {@code from}, з її вкладкою, модлоадером і версією гри.
     */
    public void searchLike(ModrinthPage from) {
        pendingLike = new Object[]{from.search.getText().trim(), from.kind, from.loaderBox.getSelectedIndex(), from.gameFilter()};
    }

    /**
     * 20.12.2026 (гаммер: «на модрінті нема, на курсфордж мені похуй, мода нема»): на цьому сайті немає нічого з точно
     * такою назвою (чи він не відповів): те саме питається на другому, і якщо там є, над списком рядок «... є на
     * CurseForge» з кнопкою, яка відкриває його там. {@code page} null: сайт не відповів.
     */
    private java.util.List<ModrinthBrowse.Hit> otherSite(ModrinthBrowse.Page page, String text, ModrinthBrowse.Kind k, String loader, String game) {
        final java.util.List<ModrinthBrowse.Hit> best = new java.util.ArrayList<ModrinthBrowse.Hit>();
        final String q = text.trim();
        if (openOther == null || q.length() < 3 || k == ModrinthBrowse.Kind.WORLD) return best; // мапи лише на CurseForge
        final java.util.List<String> qs = java.util.Collections.singletonList(q);
        if (page != null) {
            for (ModrinthBrowse.Hit h : page.hits) if (com.gummer.launcher.manage.SmartSearch.tier(h, qs) == 3) return best;
        }
        // усі з найкращим збігом назви: «FTB Quests (NeoForge)» і «FTB Quests (Fabric)» це різні проєкти CurseForge
        final int floor = page == null || page.total == 0 ? 0 : 2; // щось знайшлось і тут: другий сайт лише з точною назвою
        int rank = floor;
        try {
            for (ModrinthBrowse.Hit h : query(!curse, k, q, loader, game, null, null, ModrinthBrowse.Filter.POPULAR, false, ModrinthBrowse.Sort.BEST, 0).hits) {
                int t = com.gummer.launcher.manage.SmartSearch.tier(h, qs);
                if (t > rank) {
                    rank = t;
                    best.clear();
                }
                if (t == rank && t > floor && best.size() < 3) best.add(h);
            }
        } catch (Exception e) {
            log.log(Level.INFO, "Search on the other site failed: " + q, e);
        }
        return best;
    }

    /** Рядок «На CurseForge є ...» над списком. */
    private void showOther(final java.util.List<ModrinthBrowse.Hit> best, final ModrinthBrowse.Kind k) {
        if (otherRow != null) results.remove(otherRow);
        otherRow = null;
        if (best == null || best.isEmpty()) return;
        StringBuilder b = new StringBuilder();
        for (ModrinthBrowse.Hit h : best) b.append(b.length() > 0 ? ", " : "").append(tr("mpage.other.name", LookUi.plainText(h.title)));
        final String names = b.toString();
        String site = curse ? "Modrinth" : "CurseForge";
        otherRow = new JPanel(Mig.of("insets 6 12 6 8, gap 12, fillx", "[grow,fill][]", "[]"));
        otherRow.setOpaque(false);
        JLabel text = new JLabel(tr("mpage.other.found", site, names));
        text.setForeground(LookTheme.palette().text);
        text.setFont(Fonts.derive(text.getFont(), Font.BOLD, 13f));
        text.setToolTipText(names); // у вузькому вікні назви обрізаються
        otherRow.add(text, "wmin 0");
        JButton open = LookUi.secondary(new JButton(tr("mpage.other.open", site)));
        open.addActionListener(e -> openOther.accept(best.get(0), k));
        otherRow.add(open, "h 32!");
        results.add(otherRow, "", 0);
    }

    /**
     * 20.12.2026 (гаммер: «нехай і підказка на курсфорджі є теж з'являється після трьох крапок»): список чекає на
     * відповідь другого сайту під тими самими крапками, але не довше цього; запізніла підказка з'явиться потім.
     */
    static final long OTHER_WAIT_MS = 4000;

    public ModrinthPage(Launcher launcher, Consumer<String> installed, Consumer<String> play) {
        this(launcher, false, installed, play);
    }

    public ModrinthPage(Launcher launcher, boolean curse, Consumer<String> installed, Consumer<String> play) {
        // рядки: заголовок, підказка, фільтри, «Знайдено», результати. 17.11.2026: після появи підказки розтягувався рядок
        // «Знайдено» (на весь екран «Знайдено: 1» посередині, картки внизу), тепер росте лише список результатів
        super(Mig.of("insets 20 22 14 18, gap 0, wrap 1, fill, hidemode 3", "[grow,fill]", "[][]12[]8[][grow,fill][]"));
        this.launcher = launcher;
        this.curse = curse;
        this.installed = installed;
        this.play = play;
        setOpaque(false);
        LookTheme.Palette p = LookTheme.palette();

        if (curse) title.setText(tr("cpage.title"));
        // 25.12.2026: на обох сторінках усе, що можна додати в гру (раніше мапи лише в CurseForge, а ресурспаки і шейдери
        // лише всередині збірки)
        String[] names = new String[TABS.length];
        for (int i = 0; i < names.length; i++) names[i] = tr("mpage.tab." + tabKey(TABS[i]));
        tabs = new com.gummer.launcher.look.ListModeSwitch(names, 1, i -> setKind(TABS[i]));
        headerSlot.setOpaque(false);
        add(new Top(title, tabs, headerSlot), "wmin 0");
        hint = new WrapText(tr(curse ? "cpage.hint" : "mpage.hint")); // 17.11.2026: у Класиці звичайний текст обрізався збоку
        add(hint, "gaptop 4, wmin 0");

        // 17.11.2026: з категоріями і сортуванням рядок став ширшим за сторінку (сторінка виїжджала за край, обрізались
        // «Популярні» і підказка): пошук тепер стискається, списки заповнюють свої колонки (без дірок між ними), ширина
        // списку за його найдовшим пунктом, але не більше 150-170 (раніше фіксовані 130 обрізали «Усі завантажувачі»)
        JPanel filters = new JPanel(Mig.of("insets 0, gap 8", "[grow,fill,100::][pref:pref:170,fill][pref:pref:150,fill][pref:pref:170,fill][pref:pref:170,fill]", "[34!]"));
        filters.setOpaque(false);
        search.putClientProperty("JTextField.placeholderText", tr(curse ? "cpage.placeholder" : "mpage.placeholder"));
        search.putClientProperty("JTextField.showClearButton", true);
        // клітинки явні: на «Мапах» списку модлоадерів немає, і без цього решта з'їхала б у чужі колонки
        filters.add(search, "cell 0 0, wmin 100");
        loaderBox.addItem(tr("mpage.allLoaders"));
        for (int i = 1; i < LOADERS.length; i++) loaderBox.addItem(loaderTitle(LOADERS[i]));
        loaderBox.setFocusable(false);
        filters.add(loaderBox, "cell 1 0, wmin 60, hidemode 3"); // інакше мінімум = найдовший пункт, і список виїжджає за рядок
        gameBox.addItem(tr("mpage.allGames"));
        gameBox.setFocusable(false);
        gameBox.setMaximumRowCount(16);
        filters.add(gameBox, "cell 2 0, wmin 60"); // інакше мінімум = найдовший пункт, і список виїжджає за рядок
        filter = new ModFilters(launcher, false, this::reload);
        filter.kind(kind, cf());
        filters.add(filter, "cell 3 0, wmin 60, h " + loaderBox.getPreferredSize().height + "!"); // інакше мінімум = найдовший пункт, і список виїжджає за рядок
        sortBox.addItem(tr("mpage.sort.best"));
        sortBox.addItem(tr("mpage.sort.new"));
        sortBox.addItem(tr("mpage.sort.updated"));
        sortBox.setFocusable(false);
        filters.add(sortBox, "cell 4 0, wmin 60"); // інакше мінімум = найдовший пункт, і список виїжджає за рядок
        add(filters, "wmin 0");

        status.setForeground(p.text3);
        add(status);

        results.setOpaque(false);
        // 06.12.2026: місце під смугу прокрутки постійне: перша сторінка результатів більше не звужує список (StableScroll)
        scroll = com.gummer.launcher.look.StableScroll.install(new JScrollPane(results,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER));
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setViewportBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        scroll.getVerticalScrollBar().putClientProperty("FlatLaf.style", "width: 8; thumbArc: 999; trackArc: 999");
        add(scroll, "grow, hmin 0");
        cartBar = new ModCartUi.Bar(cart, this::openCart);
        add(cartBar, "wmin 0");
        cart.listen(cartChanged);

        more.addActionListener(e -> fetch(generation, offset));

        // 06.12.2026: таймер після набору і Enter не перешукують те саме, що вже шукається чи показано (раніше Enter
        // після паузи в наборі давав другий такий самий пошук: результати зникали і з'являлись знову)
        debounce = new Timer(400, e -> reloadIfChanged());
        debounce.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        // 06.12.2026 (гаммер): Enter шукає завжди, ще раз теж (оновити результати); пропускається лише повтор від таймера
        search.addActionListener(e -> {
            debounce.stop();
            reload();
        });
        loaderBox.addActionListener(e -> {
            if (!adjusting) reload();
        });
        gameBox.addActionListener(e -> {
            if (gamesLoaded && !adjusting) reload();
        });
        sortBox.addActionListener(e -> {
            if (!adjusting) reload();
        });
    }

    /**
     * 05.12.2026 (гаммер: «кнопочка котра відкриє цей мод в меню "додати+" вже з цим модом вибраним»): з пошуку збірки,
     * коли мода немає під її версію. Вкладка «Моди», фільтри скинуто, у пошуку назва мода, його картка першою з рамкою.
     * Якщо сторінку ще не показували, це станеться в {@link #shown()}. 20.12.2026 (гаммер: «моментально автоматично маю
     * натиснуту кнопку "встановити" втф»): меню «Встановити» більше не відкривається без кліку.
     */
    public void focusMod(ModrinthBrowse.Hit hit) {
        focus(hit, ModrinthBrowse.Kind.MOD);
    }

    /** 27.12.2026: те саме для будь-якого виду: його вкладка, картка проєкту першою з рамкою. */
    public void focus(ModrinthBrowse.Hit hit, ModrinthBrowse.Kind as) {
        pendingFocus = hit;
        focusAs = as;
        if (hit == null) pendingLike = null;
        mapsFor = null;
        if (loadedOnce) applyFocus();
    }

    private void applyFocus() {
        ModrinthBrowse.Hit h = pendingFocus;
        pendingFocus = null;
        if (h == null) return;
        final Object[] like = pendingLike;
        pendingLike = null;
        focusHit = like == null ? h : null;
        adjusting = true;
        try {
            loaderBox.setSelectedIndex(0);
            if (gameBox.getItemCount() > 0) gameBox.setSelectedIndex(0);
            sortBox.setSelectedIndex(0);
            filter.clear();
            search.setText(like == null ? LookUi.plainText(h.title) : (String) like[0]);
            if (like != null) {
                loaderBox.setSelectedIndex((Integer) like[2]);
                if (like[3] != null) {
                    // список версій ще міг не завантажитись на цій сторінці
                    if (!hasGame((String) like[3])) gameBox.addItem((String) like[3]);
                    gameBox.setSelectedItem(like[3]);
                }
            }
        } finally {
            adjusting = false;
        }
        debounce.stop();
        ModrinthBrowse.Kind want = like == null ? focusAs : (ModrinthBrowse.Kind) like[1];
        if (kind != want && tabs != null) {
            tabs.select(java.util.Arrays.asList(TABS).indexOf(want)); // слухач вкладок: setKind, а він перешукує
            debounce.stop();
            if (kind == want) return;
        }
        reload();
    }

    private boolean hasGame(String game) {
        for (int i = 0; i < gameBox.getItemCount(); i++) if (game.equals(gameBox.getItemAt(i))) return true;
        return false;
    }

    private static final ModrinthBrowse.Kind[] TABS = {ModrinthBrowse.Kind.MOD, ModrinthBrowse.Kind.MODPACK, ModrinthBrowse.Kind.WORLD,
            ModrinthBrowse.Kind.RESOURCEPACK, ModrinthBrowse.Kind.SHADER};

    /** Кінець ключів mpage.tab.* цього виду. */
    static String tabKey(ModrinthBrowse.Kind k) {
        switch (k) {
            case MOD:
                return "mods";
            case WORLD:
                return "maps";
            case RESOURCEPACK:
                return "rps";
            case SHADER:
                return "shaders";
            default:
                return "packs";
        }
    }

    /** Модлоадер обирають лише модам і модпакам: мапі та ресурспаку він байдужий, шейдер залежить від Iris чи OptiFine. */
    private static boolean loaderMatters(ModrinthBrowse.Kind k) {
        return k == ModrinthBrowse.Kind.MOD || k == ModrinthBrowse.Kind.MODPACK;
    }

    /** Вкладка, яку ще треба відкрити, коли сторінку покажуть; тека збірки, яка в меню мапи перша. */
    private ModrinthBrowse.Kind pendingKind;
    private String mapsFor;

    /** 23.12.2026: зі «Світів» збірки («Знайти мапи»). */
    public void focusMaps(com.skcraft.launcher.Instance build) {
        focusKind(ModrinthBrowse.Kind.WORLD);
        mapsFor = build == null ? null : build.getName();
    }

    /** 25.12.2026: «Додати у гру» на «Головній»: каталог цього виду з початку, без пошуку, що лишився від минулого разу. */
    public void focusKind(ModrinthBrowse.Kind k) {
        mapsFor = null;
        pendingFocus = null;
        pendingLike = null;
        pendingKind = k;
        if (loadedOnce) applyKind();
    }

    /** false: ця вкладка вже відкрита і без пошуку та фільтрів, перешукувати нічого. */
    private boolean applyKind() {
        ModrinthBrowse.Kind k = pendingKind;
        pendingKind = null;
        boolean clean = search.getText().trim().isEmpty() && loaderBox.getSelectedIndex() <= 0 && gameBox.getSelectedIndex() <= 0
                && filter.count() == 0 && sortBox.getSelectedIndex() <= 0;
        if (kind == k && clean) return false;
        debounce.stop();
        adjusting = true;
        search.setText("");
        loaderBox.setSelectedIndex(0);
        if (gameBox.getItemCount() > 0) gameBox.setSelectedIndex(0);
        filter.clear();
        sortBox.setSelectedIndex(0);
        adjusting = false;
        debounce.stop();
        if (kind == k) reload();
        else tabs.select(java.util.Arrays.asList(TABS).indexOf(k)); // слухач вкладок: setKind, а він шукає
        return true;
    }

    /** Вкладка: свій заголовок, підказка, категорії; пошук і фільтри лишаються. */
    private void setKind(ModrinthBrowse.Kind k) {
        if (k == kind) return;
        kind = k;
        String site = cf() ? "CurseForge" : "Modrinth", p = curse ? "cpage." : "mpage.";
        switch (k) {
            case MOD:
                texts(tr(p + "titleMods"), tr("mpage.hintMods"), tr("mpage.placeholderMods")); // підказка модів однакова
                break;
            case WORLD:
                texts(tr("cpage.titleMaps"), tr(curse ? "cpage.hintMaps" : "mpage.hintMaps"), tr("cpage.placeholderMaps"));
                break;
            case RESOURCEPACK:
                texts(tr("mpage.titleRps", site), tr("mpage.hintRps"), tr("manage.browse.placeholderPacks"));
                break;
            case SHADER:
                texts(tr("mpage.titleShaders", site), tr("mpage.hintShaders"), tr("manage.browse.placeholderShaders"));
                break;
            default:
                texts(tr(p + "title"), tr(p + "hint"), tr(p + "placeholder"));
        }
        loaderBox.setVisible(loaderMatters(k));
        search.repaint();
        filter.kind(k, cf());
        reload();
    }

    private void texts(String name, String tip, String placeholder) {
        title.setText(name);
        hint.setText(tip);
        search.putClientProperty("JTextField.placeholderText", placeholder);
    }

    /**
     * 25.12.2026: заголовок, вкладки і «Вигляд» Бібліотеки в один рядок. З п'ятьма вкладками у вузькому вікні вони вже не
     * влазять, тоді вкладки стають під заголовок на всю ширину.
     */
    private static final class Top extends JPanel {
        private static final int GAP = 16, TABS_H = 30, LINE = 10;
        private final JComponent title, tabs, slot;

        Top(JComponent title, JComponent tabs, JComponent slot) {
            super(null);
            this.title = title;
            this.tabs = tabs;
            this.slot = slot;
            setOpaque(false);
            add(title);
            add(tabs);
            add(slot);
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    if (heightFor(getWidth()) != getHeight()) revalidate(); // інша ширина склала рядок інакше
                }
            });
        }

        private boolean one(int w) {
            int s = slot.getPreferredSize().width;
            return title.getPreferredSize().width + GAP + tabs.getPreferredSize().width + (s > 0 ? GAP + s : 0) <= w;
        }

        private int line() {
            return Math.max(TABS_H, Math.max(title.getPreferredSize().height, slot.getPreferredSize().height));
        }

        private int heightFor(int w) {
            return one(w) ? line() : line() + LINE + TABS_H;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, heightFor(getWidth() > 0 ? getWidth() : 900));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public void doLayout() {
            int w = getWidth(), h = line();
            Dimension s = slot.getPreferredSize(), t = title.getPreferredSize(), k = tabs.getPreferredSize();
            slot.setBounds(w - s.width, (h - s.height) / 2, s.width, s.height);
            title.setBounds(0, (h - t.height) / 2, Math.min(t.width, Math.max(0, w - (s.width > 0 ? s.width + GAP : 0))), t.height);
            if (one(w)) tabs.setBounds(t.width + GAP, (h - TABS_H) / 2, k.width, TABS_H);
            else tabs.setBounds(0, h + LINE, Math.min(w, Math.max(k.width, 480)), TABS_H);
        }
    }

    private ModrinthBrowse.Sort sortFilter() {
        int i = sortBox.getSelectedIndex();
        return i == 1 ? ModrinthBrowse.Sort.NEWEST : i == 2 ? ModrinthBrowse.Sort.UPDATED : ModrinthBrowse.Sort.BEST;
    }

    /** Сторінку показано: перший раз завантажити найпопулярніші модпаки і список версій гри. */
    public void shown() {
        if (loadedOnce && pendingFocus != null) {
            applyFocus();
            return;
        }
        if (loadedOnce && pendingKind != null) {
            applyKind();
            return;
        }
        if (loadedOnce) {
            // 18.11.2026 (власник: «після видалення збірки в модрінті вона залишилась як "встановлено"»): позначка
            // рахувалась лише при пошуку. Тепер при кожному поверненні на сторінку вона звіряється з диском у фоні, і якщо
            // модпак видалили чи поставили, сторінка перешукується
            final java.util.List<ModrinthBrowse.Hit> hits = new java.util.ArrayList<ModrinthBrowse.Hit>();
            for (Component c : results.getComponents()) if (c instanceof Card && ((Card) c).cardKind == ModrinthBrowse.Kind.MODPACK) hits.add(((Card) c).hit);
            if (hits.isEmpty()) return;
            ModrinthBrowse.POOL.submit(() -> {
                for (ModrinthBrowse.Hit h : hits) {
                    if (h.installed != !com.gummer.launcher.modrinth.MrpackPacks.dirsOfProject(launcher, h.id).isEmpty()) {
                        SwingUtilities.invokeLater(this::reload);
                        return;
                    }
                }
            });
            return;
        }
        loadedOnce = true;
        filter.load();
        if (pendingFocus != null) applyFocus();
        else if (pendingKind == null || !applyKind()) reload();
        ModrinthBrowse.POOL.submit(() -> {
            try {
                List<com.gummer.launcher.vanilla.VanillaVersions.Release> all = com.gummer.launcher.vanilla.VanillaVersions.releases(launcher);
                SwingUtilities.invokeLater(() -> {
                    for (com.gummer.launcher.vanilla.VanillaVersions.Release r : all) {
                        if (!r.museum && !r.snapshot && !hasGame(r.id)) gameBox.addItem(r.id);
                    }
                    gamesLoaded = true;
                });
            } catch (Exception e) {
                log.log(Level.INFO, "No game version list for the Modrinth page", e);
                SwingUtilities.invokeLater(() -> gamesLoaded = true);
            }
        });
    }

    private String loaderFilter() {
        int i = loaderBox.getSelectedIndex();
        return i > 0 && i < LOADERS.length && loaderMatters(kind) ? LOADERS[i] : null;
    }

    private String gameFilter() {
        return gameBox.getSelectedIndex() > 0 ? (String) gameBox.getSelectedItem() : null;
    }

    /** Що шукається зараз: вид, джерело, запит і фільтри (див. {@link #reloadIfChanged}). */
    private String searchKey() {
        return kind + "|" + curse + "|" + search.getText().trim() + "|" + loaderBox.getSelectedIndex() + "|" + gameBox.getSelectedIndex()
                + "|" + filter.key() + "|" + sortBox.getSelectedIndex();
    }

    private String lastKey;

    private void reloadIfChanged() {
        if (searchKey().equals(lastKey)) return;
        reload();
    }

    private void reload() {
        generation++;
        offset = 0;
        autoPages = 0;
        lastKey = searchKey();
        // 06.12.2026 (гаммер: «моди та модпаки з модрінта і курсфорджа в списку "додати" ... підгрузка до пів секунди, і
        // гравець її БАЧИТЬ»): список не очищається до приходу нового (заміна одним кадром, show), а перший раз на місці
        // карток сірі заглушки тієї ж висоти з відблиском; над списком «Завантажую» з крапками (06.12: старі результати
        // більше не лишаються, див. нижче)
        // 06.12.2026 (гаммер: «новий пошук -- анімація завантаження -- новий результат»): старі картки прибираються
        // одразу, на їхньому місці заглушки, поки не прийде нове. Сторінка з пам'яті (fetch) замінює їх у тому ж кадрі
        results.removeAll();
        scroll.getVerticalScrollBar().setValue(0);
        com.gummer.launcher.look.Loading.fill(results, 6, CARD_H, ICON, "");
        results.revalidate();
        results.repaint();
        fetch(generation, 0);
    }

    /** Приблизна висота картки результату: для заглушок до першої сторінки. */
    private static final int CARD_H = 74;

    private void fetch(final int gen, final int from) {
        final String query = search.getText();
        final String loader = loaderFilter();
        final String game = gameFilter();
        final String category = cf() ? null : filter.categories();
        final Integer curseCat = cf() ? filter.curseCategory() : null;
        final ModrinthBrowse.Filter side = filter.side();
        final boolean open = filter.open();
        final ModrinthBrowse.Sort sort = sortFilter();
        final ModrinthBrowse.Kind k = kind;
        // 06.12.2026 (гаммер: «все підвантажуватись має або наперед, або так щоб гравець ніколи цього не помітив»): перша
        // сторінка, яку вже прогріто (prewarm) чи показано за останні хвилини, береться з пам'яті і показується в тому ж
        // кадрі, без заглушок і без «Завантажую». Лише звичайний пошук (порожній запит чи порядок не «популярні»):
        // розумний пошук має свій стан гортання. Чи встановлено модпак, перевіряється потім у фоні
        if (from == 0 && (query.trim().length() < 2 || sort != ModrinthBrowse.Sort.BEST && query.trim().length() < 3)) {
            ModrinthBrowse.Page cached = null;
            try {
                cached = ModrinthBrowse.cachedOnly(() -> query(cf(k), k, query, loader, game, category, curseCat, side, open, sort, 0));
            } catch (Exception ignored) {
                // немає в пам'яті: як звичайно, з мережі
            }
            if (cached != null) {
                final ModrinthBrowse.Page page = cached;
                show(page, 0);
                ModrinthBrowse.POOL.submit(() -> {
                    if ((markInstalled(page, k) & 2) == 0) return;
                    SwingUtilities.invokeLater(() -> {
                        if (gen == generation && k == kind) show(page, 0); // позначка «Встановлено» змінилась
                    });
                });
                return;
            }
        }
        status.busy(tr("manage.browse.loading").replaceAll("[.…]+$", ""));
        more.setEnabled(false);
        ModrinthBrowse.POOL.submit(() -> {
            ModrinthBrowse.Page found = null;
            try {
                found = query(cf(k), k, query, loader, game, category, curseCat, side, open, sort, from);
                markInstalled(found, k);
                ModrinthBrowse.preloadIcons(found.hits, ICON_WAIT_MS); // 19.12.2026 (тест 1.46, 62): іконки під крапками
            } catch (Exception e) {
                found = null;
                log.log(Level.INFO, (curse ? "CurseForge" : "Modrinth") + " modpack search failed", e);
            }
            final ModrinthBrowse.Page page = found;
            java.util.List<ModrinthBrowse.Hit> hint = null;
            if (from == 0 && gen == generation) {
                java.util.concurrent.CompletableFuture<java.util.List<ModrinthBrowse.Hit>> other =
                        java.util.concurrent.CompletableFuture.supplyAsync(() -> otherSite(page, query, k, loader, game), ModrinthBrowse.POOL);
                try {
                    hint = other.get(OTHER_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (java.util.concurrent.TimeoutException e) {
                    other.thenAccept(late -> SwingUtilities.invokeLater(() -> {
                        if (gen != generation || k != kind || late.isEmpty()) return;
                        showOther(late, k);
                        settle();
                    }));
                } catch (Exception e) {
                    log.log(Level.INFO, "Search on the other site failed: " + query, e);
                }
            }
            final java.util.List<ModrinthBrowse.Hit> best = hint;
            SwingUtilities.invokeLater(() -> {
                if (gen != generation || k != kind) return; // гравець уже шукає інше
                if (page != null) {
                    show(page, from);
                    if (from == 0) {
                        showOther(best, k);
                        settle();
                    }
                    return;
                }
                status.idle(tr(cf(k) ? "manage.browse.failedCurse" : "manage.browse.failed"));
                if (com.gummer.launcher.look.Loading.onlySkeletons(results)) results.removeAll();
                if (from == 0) showOther(best, k);
                results.revalidate();
                results.repaint();
                lastKey = null; // таймер набору теж спробує ще раз
                more.setEnabled(true);
            });
        });
    }

    /**
     * Позначки «Встановлено» модпаків сторінки (і іконка та фон уже поставлених збірок, якщо їх ще немає). Не з потоку
     * інтерфейсу. Біт 1: додано іконку чи фон; біт 2: якась позначка змінилась.
     */
    private int markInstalled(ModrinthBrowse.Page page, ModrinthBrowse.Kind k) {
        boolean iconAdded = false, changed = false;
        for (ModrinthBrowse.Hit h : page.hits) {
            if (k != ModrinthBrowse.Kind.MODPACK) continue;
            java.util.List<java.io.File> dirs = com.gummer.launcher.modrinth.MrpackPacks.dirsOfProject(launcher, h.id);
            boolean was = h.installed;
            h.installed = !dirs.isEmpty();
            if (was != h.installed) changed = true;
            // 17.11.2026: збірки, поставлені до цієї версії, теж отримують іконку свого модпака
            for (java.io.File d : dirs) {
                // 17.11.2026 ~23:15: і фон зі скріна галереї модпака (раз, якщо фону ще немає)
                if (h.galleryUrl != null && !new java.io.File(d, com.gummer.launcher.manage.InstanceArt.BACKGROUND).isFile()) {
                    ModrinthBrowse.savePackBackground(d, h);
                    iconAdded = true;
                }
                if (new java.io.File(d, com.gummer.launcher.modrinth.MrpackPacks.PACK_ICON).isFile()) continue;
                ModrinthBrowse.savePackIcon(d, h);
                iconAdded = true;
            }
        }
        if (iconAdded) SwingUtilities.invokeLater(() -> {
            for (java.awt.Frame f : java.awt.Frame.getFrames()) f.repaint();
        });
        return (iconAdded ? 1 : 0) | (changed ? 2 : 0);
    }

    /** Одна сторінка пошуку (не з потоку інтерфейсу); результати пам'ятаються в ModrinthBrowse / CurseBrowse. */
    private ModrinthBrowse.Page query(final boolean cf, ModrinthBrowse.Kind k, String query, final String loader, final String game,
                                      final String category, final Integer curseCat, final ModrinthBrowse.Filter side, final boolean open,
                                      final ModrinthBrowse.Sort sort, int from)
            throws java.io.IOException, InterruptedException {
        // 05.12.2026: розумний пошук (помилки, «IBEEditor», спершу збіг назви, під ним опис), див. SmartSearch
        return com.gummer.launcher.manage.SmartSearch.search(
                (cf ? "cf|" + curseCat : "mr|" + category + "|" + side + "|" + open) + "|page|" + game + "|" + loader, k, query, from,
                sort == ModrinthBrowse.Sort.BEST, (qq, off) -> cf
                        ? com.gummer.launcher.curseforge.CurseBrowse.search(launcher, k, qq, game, loader, curseCat,
                        sort == ModrinthBrowse.Sort.NEWEST ? com.gummer.launcher.curseforge.CurseBrowse.Sort.NEWEST
                                : sort == ModrinthBrowse.Sort.UPDATED ? com.gummer.launcher.curseforge.CurseBrowse.Sort.UPDATED
                                : com.gummer.launcher.curseforge.CurseBrowse.Sort.BEST, off)
                        : ModrinthBrowse.search(k, qq, game,
                        loader != null ? new String[]{loader} : k == ModrinthBrowse.Kind.SHADER ? SHADER_LOADERS : null, off, side, sort, category, open));
    }

    /** Шейдери, які лаунчер уміє ставити в збірку. */
    private static final String[] SHADER_LOADERS = {"iris", "optifine"};

    private boolean prewarmStarted;

    /**
     * 06.12.2026 (гаммер: «все підвантажуватись має або наперед, або так щоб гравець ніколи цього не помітив»): через
     * кілька секунд після показу головного вікна, коли гравець нічого не робить, перша сторінка «Додати +» (те саме, що
     * покаже {@link #shown}) і її іконки вантажаться у фоні в пам'ять (сторінки пошуку там 10 хв, CurseForge 5 хв).
     * Поки сторінку не відкрили, це повторюється перед тим, як пам'ять застаріє. Потік інтерфейсу тут нічого не робить.
     */
    @Override
    public void addNotify() {
        super.addNotify();
        if (prewarmStarted) return;
        prewarmStarted = true;
        final Timer t = new Timer(curse ? 6000 : 4000, null);
        t.addActionListener(e -> {
            if (loadedOnce || !isDisplayable()) {
                t.stop();
                return;
            }
            // гравець саме клацає чи гортає: спробувати трохи згодом
            if (com.gummer.launcher.look.PackPrewarm.idleMs() < 1200) {
                t.setInitialDelay(1500);
                t.restart();
                return;
            }
            prewarm();
            // 06.12.2026 (гаммер): CurseForge прогрівається один раз: він іде через наш cf.php з нашим ключем, і повтор
            // у кожного гравця з відкритим лаунчером це зайве навантаження на ключ. Modrinth повторюється раз на 9 хв,
            // поки сторінку не відкрили (пам'ять сторінок там 10 хв)
            if (curse) {
                t.stop();
                return;
            }
            t.setInitialDelay(9 * 60_000); // 22.12.2026: restart() бере саме initialDelay, з setDelay прогрів ішов кожні 4 с
            t.restart();
        });
        t.setRepeats(false);
        t.start();
    }

    private void prewarm() {
        final String q = search.getText();
        final String loader = loaderFilter();
        final String game = gameFilter();
        final String category = cf() ? null : filter.categories();
        final Integer curseCat = cf() ? filter.curseCategory() : null;
        final ModrinthBrowse.Filter side = filter.side();
        final boolean open = filter.open();
        final ModrinthBrowse.Sort sort = sortFilter();
        final ModrinthBrowse.Kind k = kind;
        final boolean cf = cf(k);
        ModrinthBrowse.POOL.submit(() -> {
            long t0 = System.nanoTime();
            try {
                ModrinthBrowse.Page page = query(cf, k, q, loader, game, category, curseCat, side, open, sort, 0);
                markInstalled(page, k); // позначки «Встановлено» теж наперед: сторінка покажеться з пам'яті одразу з ними
                int n = 0;
                for (ModrinthBrowse.Hit h : page.hits) {
                    if (h.iconUrl != null && n++ < 12) ModrinthBrowse.icon(h.iconUrl);
                }
                log.info((cf ? "CurseForge" : "Modrinth") + " page prewarmed in " + (System.nanoTime() - t0) / 1000000 + " ms");
            } catch (Exception e) {
                log.log(Level.FINE, "Page prewarm failed", e); // покаже, як і раніше, при відкритті
            }
        });
    }

    private void show(ModrinthBrowse.Page page, int from) {
        if (from == 0) {
            // нова сторінка замість старих результатів чи заглушок, одним кадром (див. reload)
            results.removeAll();
            scroll.getVerticalScrollBar().setValue(0);
        }
        results.remove(more);
        final ModrinthBrowse.Hit want = from == 0 && kind == focusAs ? focusHit : null;
        if (from == 0) focusHit = null;
        if (want != null) {
            // мод з пошуку збірки першим, навіть якщо пошук за назвою поставив його нижче чи не знайшов
            ModrinthBrowse.Hit same = null;
            for (ModrinthBrowse.Hit h : page.hits) if (want.id != null && want.id.equals(h.id)) same = h;
            Card focused = new Card(same != null ? same : want, kind);
            focused.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(LookTheme.palette().accent, 2, true), BorderFactory.createEmptyBorder(2, 2, 2, 2)));
            results.add(focused);
        }
        // 06.12.2026 (проба: 20 карток разом тримали потік інтерфейсу ~170 мс на першому відкритті): спершу стільки,
        // скільки видно у вікні, решта порціями наступними подіями, під краєм вікна, тож гравець їх появи не бачить
        final java.util.List<ModrinthBrowse.Hit> todo = new java.util.ArrayList<ModrinthBrowse.Hit>();
        for (ModrinthBrowse.Hit h : page.hits) {
            if (filter.hidden() && h.installed) continue;
            if (want != null && want.id != null && want.id.equals(h.id)) continue;
            todo.add(h);
        }
        int visible = Math.max(4, scroll.getViewport().getHeight() / (CARD_H + 8) + 2);
        int first = from == 0 ? Math.min(todo.size(), visible) : todo.size();
        for (int i = 0; i < first; i++) results.add(new Card(todo.get(i), kind));
        offset = from + page.hits.size();
        // 24.11.2026 (власник: «чому знайдено лише 10000 модпаків курсфордж?»): CurseForge більше 10000 не рахує
        status.idle(page.total == 0 ? tr("manage.browse.nothing")
                : cf() && page.total >= com.gummer.launcher.curseforge.CurseBrowse.MAX_RESULTS ? tr("cpage.foundMany")
                : tr("manage.browse.found", page.total));
        final boolean hasMore = offset < page.total && !page.hits.isEmpty();
        if (hasMore && first >= todo.size()) {
            more.setEnabled(true);
            results.add(more, "growx 0, alignx center, gaptop 4");
        }
        settle();
        // 25.12.2026: «Не показувати встановлені» сховало майже всю сторінку: наступна вантажиться без кліку, до 5 поспіль
        if (hasMore && filter.hidden() && todo.size() < 6 && autoPages < 5) {
            autoPages++;
            fetch(generation, offset);
        }
        if (first < todo.size()) {
            final int gen = generation;
            final ModrinthBrowse.Kind k = kind;
            final int[] at = {first};
            final Runnable[] step = new Runnable[1];
            step[0] = () -> {
                if (gen != generation || k != kind) return; // уже новий пошук
                int to = Math.min(todo.size(), at[0] + 4);
                for (int i = at[0]; i < to; i++) results.add(new Card(todo.get(i), k));
                at[0] = to;
                if (to < todo.size()) {
                    settle();
                    SwingUtilities.invokeLater(step[0]);
                    return;
                }
                if (hasMore) {
                    more.setEnabled(true);
                    results.add(more, "growx 0, alignx center, gaptop 4");
                }
                settle();
            };
            SwingUtilities.invokeLater(step[0]);
        }
        if (want != null) SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
    }

    static String loaderTitle(String loader) {
        if (loader == null || loader.isEmpty()) return "?";
        if (loader.equals("neoforge")) return "NeoForge";
        return Character.toUpperCase(loader.charAt(0)) + loader.substring(1);
    }

    private static String downloads(long n) {
        if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1f M", n / 1_000_000.0);
        if (n >= 1_000) return String.format(Locale.ROOT, "%.0f K", n / 1_000.0);
        return String.valueOf(n);
    }

    @Override
    protected void paintComponent(Graphics g) {
        // підкладка, щоб текст читався на будь-якому фоні; у Liquid Glass фон вікна трохи видно
        LookTheme.Palette p = LookTheme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        Color base = p.bg;
        g2.setColor(p.glass() ? new Color(8, 10, 14, 175) : new Color(base.getRed(), base.getGreen(), base.getBlue(), 236));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
    }

    /** Список карток: ширина як у видимої області, прокрутка лише вертикальна. */
    private static final class WidthTrack extends JPanel implements Scrollable {
        WidthTrack(LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return Math.max(24, r.height - 48);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /**
     * 17.11.2026 (власник: «модпакам явно не потрібно таке велике вікно, доки гравець не натиснув "версії". А коли
     * натиснув, вікно кудись втікає»). Опис модпака: JTextArea з переносом рахує висоту від ширини, яку мав під час
     * останньої розкладки, а нова картка спершу має ширину 0 чи випадкову. Від того картка бувала на весь екран, а при
     * наступному перерахунку (кнопка «Версії») всі картки над нею міняли висоту, і список з'їжджав. Тут висота завжди
     * від справжньої ширини (або ширини списку, поки її немає), і зміна ширини одразу перераховує розкладку.
     */
    private final class WrapText extends JTextArea {
        private int laidOutWidth = -1;

        WrapText(String text) {
            // порожні рядки в описах деяких модпаків робили картку вдвічі вищою: усе в один абзац
            super(LookUi.plainText(LookUi.stripHtml(text == null ? "" : text)).replaceAll("\\s*\\n\\s*", " ").trim());
            setLineWrap(true);
            setWrapStyleWord(true);
            setEditable(false);
            setFocusable(false);
            setOpaque(false);
            setBorder(null);
            if (getCaret() instanceof javax.swing.text.DefaultCaret) {
                ((javax.swing.text.DefaultCaret) getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
            }
            setFont(UIManager.getFont("Label.font").deriveFont(12.5f));
            setForeground(LookTheme.palette().text3);
        }

        @Override
        public void scrollRectToVisible(Rectangle r) {
        }

        /**
         * Запас праворуч: перенос рахується метриками шрифту компонента, а малюється текст з іншими (згладжування,
         * масштаб), і рядок, що «влазив», виходив за край на 2-3 % (у Класиці обрізалось «...під своєю назв»).
         */
        @Override
        public Insets getInsets() {
            Insets i = super.getInsets();
            return new Insets(i.top, i.left, i.bottom, i.right + Math.max(8, getWidth() / 33));
        }

        private int heightFor(int w) {
            javax.swing.text.View root = getUI().getRootView(this);
            Insets in = getInsets();
            root.setSize(Math.max(1, w - in.left - in.right), Integer.MAX_VALUE / 2);
            return (int) Math.ceil(root.getPreferredSpan(javax.swing.text.View.Y_AXIS)) + in.top + in.bottom;
        }

        @Override
        public Dimension getPreferredSize() {
            int w = getWidth() > 0 ? getWidth() : Math.max(200, results.getWidth() - 90);
            return new Dimension(40, heightFor(w));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            if (w != laidOutWidth) {
                laidOutWidth = w;
                if (w > 0 && heightFor(w) != h) SwingUtilities.invokeLater(this::revalidate);
            }
        }
    }

    /**
     * 06.12.2026 (проба «кнопки бігають», головне вікно: картки «Додати +» за ~0,1 с після появи стискались, і список
     * їхав угору на 144-272 px). Опис картки (WrapText) рахує висоту від ширини, а справжню ширину отримує лише в першій
     * розкладці, і друга розкладка йшла наступною подією, тобто після кадру з неправильними висотами. Тут обидва
     * проходи до малювання: розкласти, перерахувати описи, у яких ширина змінилась, і розкласти ще раз.
     */
    private void settle() {
        if (!scroll.isShowing()) {
            results.revalidate();
            results.repaint();
            return;
        }
        results.invalidate();
        scroll.validate();
        boolean again = false;
        java.util.ArrayDeque<Component> todo = new java.util.ArrayDeque<Component>();
        todo.add(results);
        while (!todo.isEmpty()) {
            Component c = todo.poll();
            if (c instanceof WrapText) {
                // картка просила висоту від ширини-оцінки (до першої розкладки сторінки ширини списку ще немає, тоді
                // 200 px, і картка виходила 218 замість 74), тож перерахувати всі описи, а не лише ті, що змінились
                if (c.getWidth() > 0) {
                    c.invalidate();
                    again = true;
                }
            } else if (c instanceof Container) {
                for (Component x : ((Container) c).getComponents()) todo.add(x);
            }
        }
        if (again) scroll.validate();
        results.repaint();
    }

    /** Іконка модпака: з пам'яті одразу, інакше довантажується в пулі Modrinth. */
    static final class PackIcon extends JComponent {
        private Image image;
        private final String letter;

        PackIcon(Image image, String title) {
            this.image = image;
            this.letter = title == null || title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(Locale.ROOT);
        }

        void set(Image image) {
            this.image = image;
            repaint();
        }

        /** Готова заокруглена іконка у фізичних пікселях: фігурне обрізання на кожен кадр прокрутки дороге для відеокарти. */
        private static final java.util.Map<Image, BufferedImage> READY = new java.util.WeakHashMap<Image, BufferedImage>();

        private static BufferedImage ready(Image image, int px, double arc) {
            BufferedImage was = READY.get(image);
            if (was != null && was.getWidth() == px) return was;
            BufferedImage i = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D b = i.createGraphics();
            b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            b.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, px, px, arc, arc));
            b.setComposite(AlphaComposite.SrcIn);
            b.drawImage(com.gummer.launcher.look.DevicePixels.resize(image, px, px, true), 0, 0, null);
            b.dispose();
            READY.put(image, i);
            return i;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int s = Math.min(getWidth(), getHeight());
            if (s > 0 && image instanceof BufferedImage && com.gummer.launcher.look.DevicePixels.plain(g2.getTransform())) {
                double k = com.gummer.launcher.look.DevicePixels.scale(g2);
                com.gummer.launcher.look.DevicePixels.draw(g2, ready(image, com.gummer.launcher.look.DevicePixels.px(s, k), 12 * k), 0, 0, s, s);
                g2.dispose();
                return;
            }
            // 17.11.2026: clip, а не setClip: setClip скидав межу прокрутки, і іконка картки під низом списку
            // малювалась поверх вікна («запікалась»)
            g2.clip(new java.awt.geom.RoundRectangle2D.Float(0, 0, s, s, 12, 12));
            if (image != null) {
                g2.drawImage(image, 0, 0, s, s, null);
            } else {
                LookTheme.Palette p = LookTheme.palette();
                g2.setColor(p.surface3);
                g2.fillRect(0, 0, s, s);
                g2.setColor(p.text2);
                g2.setFont(Fonts.derive(getFont(), Font.BOLD, s / 2f));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(letter, (s - fm.stringWidth(letter)) / 2, (s - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    /** Картка модпака: іконка, назва, автор і завантаження, опис; «Версії» розгортає список версій з «Встановити». */
    private final class Card extends JPanel {
        private final ModrinthBrowse.Hit hit;
        private final ModrinthBrowse.Kind cardKind;
        private final JPanel versions = new JPanel(Mig.of("insets 6 0 0 0, gap 0 4, wrap 1, fillx", "[grow,fill]", ""));
        private final JButton versionsButton = LookUi.secondary(new JButton(tr("mpage.versions")));
        private final JPanel actions = new JPanel(Mig.of("insets 0, gap 6", "[][][]", "[]"));
        private List<ModrinthBrowse.PackVersion> loaded;
        /** Кнопка «Встановити» картки мода (для {@link #focusMod}), для модпаків null. */
        private JButton modInstall;

        Card(final ModrinthBrowse.Hit h, ModrinthBrowse.Kind cardKind) {
            super(new BorderLayout());
            this.hit = h;
            this.cardKind = cardKind;
            setOpaque(false);
            JPanel card = LookUi.card("insets 10 12 10 12, gap 12 2, fillx", "[" + ICON + "!][grow,fill][]", "[][][]");
            BufferedImage known = ModrinthBrowse.cachedIcon(h.iconUrl);
            final PackIcon icon = new PackIcon(known, h.title);
            card.add(icon, "spany 3, aligny top, w " + ICON + "!, h " + ICON + "!");
            if (h.iconUrl != null && known == null) {
                ModrinthBrowse.POOL.submit(() -> {
                    BufferedImage img = ModrinthBrowse.icon(h.iconUrl);
                    if (img != null) SwingUtilities.invokeLater(() -> icon.set(img));
                });
            }
            JLabel name = LookUi.title(LookUi.plainText(h.title), 15f);
            JPanel head = new JPanel(Mig.of("insets 0, gap 8", "[]", "[]"));
            head.setOpaque(false);
            head.add(name, "wmin 0");
            if (h.installed) {
                JLabel badge = new JLabel(tr("manage.browse.installed"));
                badge.setForeground(LookTheme.palette().success);
                badge.setFont(Fonts.derive(badge.getFont(), Font.BOLD, 11.5f));
                head.add(badge);
            }
            card.add(head, "wmin 0");
            actions.setOpaque(false);
            if (cardKind == ModrinthBrowse.Kind.MOD) {
                final JButton install = LookUi.primary(new JButton(tr("mpage.mod.install")));
                install.putClientProperty("FlatLaf.styleClass", null);
                install.addActionListener(e -> modMenu(install));
                actions.add(new ModCartUi.Plus(cart, h), "w 30!, h 30!");
                actions.add(install, "h 30!");
                modInstall = install;
            } else if (cardKind == ModrinthBrowse.Kind.WORLD) {
                final JButton install = LookUi.primary(new JButton(tr("mpage.mod.install")));
                install.putClientProperty("FlatLaf.styleClass", null);
                final MapInstall map = new MapInstall(launcher, ModrinthPage.this, h, installed, play, ModrinthPage.this::toast);
                install.addActionListener(e -> map.ask(install, mapsFor));
                actions.add(install, "h 30!");
            } else if (cardKind == ModrinthBrowse.Kind.RESOURCEPACK || cardKind == ModrinthBrowse.Kind.SHADER) {
                final JButton install = LookUi.primary(new JButton(tr("mpage.mod.install")));
                install.putClientProperty("FlatLaf.styleClass", null);
                final PackInstall pack = new PackInstall(launcher, ModrinthPage.this, h, cardKind, installed, ModrinthPage.this::toast);
                install.addActionListener(e -> pack.ask(install));
                actions.add(install, "h 30!");
            } else {
                if (h.installed && play != null) {
                    JButton go = LookUi.primary(new JButton(tr("mpage.play")));
                    go.putClientProperty("FlatLaf.styleClass", null);
                    go.addActionListener(e -> {
                        java.io.File dir = newestDir();
                        if (dir != null) play.accept(dir.getName());
                    });
                    actions.add(go, "h 30!");
                    checkUpdate();
                }
                versionsButton.addActionListener(e -> toggleVersions());
                actions.add(versionsButton, "h 30!");
            }
            card.add(actions, "spany 2, aligny top, wrap");
            JLabel meta = new JLabel(tr("manage.browse.meta", LookUi.plainText(h.author), downloads(h.downloads)));
            meta.setForeground(LookTheme.palette().text3);
            meta.setFont(meta.getFont().deriveFont(11.5f));
            // 17.11.2026 (власник: «в самих збірках бракує більше інформації або хоча б посилання на збірку, щоб
            // гравець міг скріншоти глянути»): сторінка модпака на Modrinth у браузері (галерея, повний опис)
            JLabel site = new JLabel(tr(cf(cardKind) ? "cpage.page" : "mpage.page"));
            site.setFont(site.getFont().deriveFont(11.5f));
            site.setForeground(LookTheme.palette().accent);
            site.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            final String url = ModrinthBrowse.projectUrl(cardKind, h);
            site.setToolTipText(url);
            site.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    SwingHelper.openURL(url, ModrinthPage.this);
                }
            });
            JLabel send = new JLabel(tr("send.link")); // 27.12.2026: картка цього проєкту в чат чи другу
            send.setFont(site.getFont());
            send.setForeground(LookTheme.palette().accent);
            send.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            send.setToolTipText(tr("send.linkTip"));
            send.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) ShareCards.share(SwingUtilities.getWindowAncestor(ModrinthPage.this), com.gummer.launcher.manage.ProjectLink.of(cardKind, hit), LookUi.plainText(hit.title));
                }
            });
            JPanel metaRow = new JPanel(Mig.of("insets 0, gap 10", "[][][]", "[]"));
            metaRow.setOpaque(false);
            metaRow.add(meta, "wmin 0");
            metaRow.add(send); // перед довгим посиланням на сайт: з відкритою панеллю той край картки не видно
            metaRow.add(site);
            card.add(metaRow, "cell 1 1, wmin 0");
            // 14.12.2026: опис українською, поки перекладу немає, три крапки
            com.gummer.launcher.look.DescPane desc = com.gummer.launcher.look.DescPane.of(new WrapText(h.description), h.description, h.title, Integer.MAX_VALUE);
            card.add(desc, "cell 1 2, span 2, wmin 0");
            if ((cardKind == ModrinthBrowse.Kind.MOD || cardKind == ModrinthBrowse.Kind.RESOURCEPACK) && ModrinthBrowse.isXray(h)) {
                card.add(InstanceManageDialog.xrayWarning(), "cell 1 3, span 2, wmin 0"); // 24.11.2026: червона позначка X-ray
            }
            versions.setOpaque(false);
            versions.setVisible(false);
            card.add(versions, "cell 1 4, span 2, growx, wmin 0, hidemode 3");
            add(card, BorderLayout.CENTER);
        }

        private void toggleVersions() {
            if (versions.isVisible()) {
                versions.setVisible(false);
                com.gummer.launcher.look.Loading.keepWidth(versionsButton, tr("mpage.versions"));
                revalidateAll();
                keepInView();
                return;
            }
            if (loaded != null) {
                versions.setVisible(true);
                com.gummer.launcher.look.Loading.keepWidth(versionsButton, tr("mpage.hide"));
                revalidateAll();
                keepInView();
                return;
            }
            versionsButton.setEnabled(false);
            com.gummer.launcher.look.Loading.keepWidth(versionsButton, tr("manage.browse.loading"));
            ModrinthBrowse.POOL.submit(() -> {
                try {
                    final List<ModrinthBrowse.PackVersion> list = curse
                            ? com.gummer.launcher.curseforge.CurseBrowse.versions(launcher, hit)
                            : ModrinthBrowse.modpackVersions(hit.id);
                    SwingUtilities.invokeLater(() -> fill(list, false));
                } catch (Exception e) {
                    log.log(Level.INFO, (curse ? "CurseForge" : "Modrinth") + " modpack versions failed: " + hit.slug, e);
                    SwingUtilities.invokeLater(() -> {
                        versionsButton.setEnabled(true);
                        com.gummer.launcher.look.Loading.keepWidth(versionsButton, tr("mpage.versions"));
                        status.setText(tr(curse ? "manage.browse.failedCurse" : "manage.browse.failed"));
                    });
                }
            });
        }

        private void fill(final List<ModrinthBrowse.PackVersion> list, boolean all) {
            loaded = list;
            versions.removeAll();
            String loader = loaderFilter(), game = gameFilter();
            int shown = 0;
            for (ModrinthBrowse.PackVersion v : list) {
                if (loader != null && !loader.equals(v.loader())) continue;
                if (game != null && !v.games.contains(game)) continue;
                if (!all && shown >= FIRST_VERSIONS) {
                    int left = 0;
                    for (ModrinthBrowse.PackVersion x : list) {
                        if ((loader == null || loader.equals(x.loader())) && (game == null || x.games.contains(game))) left++;
                    }
                    JButton rest = LookUi.secondary(new JButton(tr("mpage.showAll", left)));
                    rest.addActionListener(e -> fill(list, true));
                    versions.add(rest, "growx 0, gaptop 2");
                    break;
                }
                versions.add(versionRow(v));
                shown++;
            }
            if (shown == 0) {
                JTextArea none = LookUi.body(tr("mpage.versionsNone"), true);
                versions.add(none, "wmin 0");
            }
            versions.setVisible(true);
            versionsButton.setEnabled(true);
            com.gummer.launcher.look.Loading.keepWidth(versionsButton, tr("mpage.hide"));
            revalidateAll();
            keepInView();
        }

        /** 17.11.2026: після «Версії» і «Сховати» картка лишається на місці: її верх видно, версії під ним. */
        private void keepInView() {
            SwingUtilities.invokeLater(() -> {
                scroll.validate();
                Rectangle r = getBounds();
                int vh = scroll.getViewport().getExtentSize().height;
                results.scrollRectToVisible(new Rectangle(r.x, r.y, r.width, Math.min(r.height, vh)));
            });
        }

        private JComponent versionRow(final ModrinthBrowse.PackVersion v) {
            JPanel row = new JPanel(Mig.of("insets 4 8 4 4, gap 10", "[grow,fill][]", "[]")) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(LookTheme.palette().glass() ? new Color(255, 255, 255, 12) : LookTheme.palette().surface2);
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                    g2.dispose();
                }
            };
            row.setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            String type = "beta".equals(v.type) ? tr("mpage.type.beta") : "alpha".equals(v.type) ? tr("mpage.type.alpha") : null;
            String text = "<html><b>" + SwingHelper.htmlEscape(LookUi.plainText(v.number)) + "</b>&nbsp;&nbsp;<span style=\"color:"
                    + LookUi.hex(p.text3) + "\">" + SwingHelper.htmlEscape(loaderTitle(v.loader()) + " " + v.game())
                    + (type != null ? " · " + SwingHelper.htmlEscape(type) : "") + "</span></html>";
            JLabel label = new JLabel(text);
            label.setForeground(p.text);
            label.setToolTipText(LookUi.plainText(v.name));
            row.add(label, "wmin 0");
            final JButton install = LookUi.primary(new JButton(tr("manage.browse.install")));
            install.addActionListener(e -> install(v, install));
            row.add(install, "h 28!");
            return row;
        }

        /** Найновіша (за часом зміни) збірка цього модпака на диску, або null. */
        private java.io.File newestDir() {
            java.io.File best = null;
            for (java.io.File d : com.gummer.launcher.modrinth.MrpackPacks.dirsOfProject(launcher, hit.id)) {
                if (best == null || d.lastModified() > best.lastModified()) best = d;
            }
            return best;
        }

        private com.skcraft.launcher.Instance instanceOf(java.io.File dir) {
            if (dir == null) return null;
            synchronized (launcher.getInstances()) {
                for (com.skcraft.launcher.Instance i : launcher.getInstances().getInstances()) {
                    if (dir.getName().equalsIgnoreCase(i.getName())) return i;
                }
            }
            return null;
        }

        /** 17.11.2026: новіша версія встановленого модпака: кнопка «Оновити до ...» (перевірка у фоні). */
        private void checkUpdate() {
            final com.skcraft.launcher.Instance inst = instanceOf(newestDir());
            if (!com.gummer.launcher.modrinth.MrpackUpdate.canUpdate(inst)) return;
            ModrinthBrowse.POOL.submit(() -> {
                try {
                    final com.gummer.launcher.modrinth.MrpackUpdate.Check c = com.gummer.launcher.modrinth.MrpackUpdate.check(inst);
                    if (c == null || c.newest == null) return;
                    SwingUtilities.invokeLater(() -> {
                        JButton up = LookUi.secondary(new JButton(tr("mrpack.card.update", c.newest.number)));
                        up.setToolTipText(tr("mpage.updateTip"));
                        up.addActionListener(e -> MrpackUpdateFlow.start(SwingUtilities.getWindowAncestor(ModrinthPage.this),
                                launcher, inst, c.newest, i -> {
                                    up.setVisible(false);
                                    if (installed != null) installed.accept(i.getName());
                                }));
                        actions.add(up, "h 30!", 1);
                        actions.revalidate();
                        revalidateAll();
                    });
                } catch (Exception e) {
                    log.log(Level.FINE, "Modpack update check failed: " + hit.slug, e);
                }
            });
        }

        // ------------------------------------------------------------ моди

        /** «Встановити» мода: версії мода і підхожі збірки у фоні, потім меню. */
        private void modMenu(final JButton button) {
            Emoji.toggleable(button);
            if (Emoji.skipToggle(button)) return; // меню відкрите: повторний клік закриває його і нічого не питає в мережі
            button.setEnabled(false);
            com.gummer.launcher.look.Loading.keepWidth(button, tr("manage.browse.loading"));
            final java.util.List<com.skcraft.launcher.Instance> targets = modTargets();
            ModrinthBrowse.POOL.submit(() -> {
                try {
                    // 29.12.2026: у меню і збірки, для яких мод є лише на другому сайті (встановлення візьме звідти)
                    final List<List<ModrinthBrowse.PackVersion>> both = com.gummer.launcher.manage.ModSources.versions(launcher, ModrinthBrowse.Kind.MOD, hit);
                    final List<ModrinthBrowse.PackVersion> vs = both.get(1);
                    final java.util.List<Object[]> fit = new java.util.ArrayList<Object[]>();
                    for (com.skcraft.launcher.Instance i : targets) {
                        String game = ModrinthBrowse.gameVersionOf(i);
                        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, i);
                        if (!ModrinthBrowse.fits(vs, game, loaders)) continue;
                        boolean has = i.peekDir() != null && ModrinthBrowse.looksInstalled(com.gummer.launcher.manage.InstanceMods.peekModsDir(i), hit.id, hit.slug);
                        fit.add(new Object[]{i, game, loaders, has, ModrinthBrowse.fits(both.get(0), game, loaders)});
                    }
                    SwingUtilities.invokeLater(() -> {
                        button.setEnabled(true);
                        com.gummer.launcher.look.Loading.keepWidth(button, tr("mpage.mod.install"));
                        showModMenu(button, both.get(0), vs, fit);
                    });
                } catch (Exception e) {
                    log.log(Level.INFO, (curse ? "CurseForge" : "Modrinth") + " mod versions failed: " + hit.slug, e);
                    SwingUtilities.invokeLater(() -> {
                        button.setEnabled(true);
                        com.gummer.launcher.look.Loading.keepWidth(button, tr("mpage.mod.install"));
                        status.setText(tr(curse ? "manage.browse.failedCurse" : "manage.browse.failed"));
                    });
                }
            });
        }

        /** {@code vs}: версії цього сайту (з них вибирає гравець), {@code all}: разом з другим. */
        private void showModMenu(JButton button, final List<ModrinthBrowse.PackVersion> vs, final List<ModrinthBrowse.PackVersion> all,
                                 java.util.List<Object[]> fit) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem head = new JMenuItem(tr("mpage.mod.into"));
            head.setEnabled(false);
            menu.add(head);
            for (Object[] f : fit) {
                final com.skcraft.launcher.Instance i = (com.skcraft.launcher.Instance) f[0];
                final String game = (String) f[1];
                final String[] loaders = (String[]) f[2];
                boolean has = (Boolean) f[3];
                String where = loaderTitle(loaders[0]) + " " + game;
                String label = i.getTitle() + (i.getTitle().contains(game) ? "" : "  (" + where + ")");
                JMenuItem item = new JMenuItem(has ? label + " · " + tr("mpage.mod.already") : label);
                item.setEnabled(!has);
                item.addActionListener(e -> installInto(i, game, loaders));
                menu.add(item);
            }
            if (fit.isEmpty()) {
                JMenuItem none = new JMenuItem(tr("mpage.mod.noBuilds"));
                none.setEnabled(false);
                menu.add(none);
            }
            // 26.11.2026 (власник: «дозволь обирати версії модів перед установкою»): збірка вище ставить найновішу версію,
            // що підходить, а тут спершу вибір версії під вибрану збірку
            JMenu pickInto = new JMenu(tr("mpage.mod.pickVersion"));
            for (Object[] f : fit) {
                final com.skcraft.launcher.Instance i = (com.skcraft.launcher.Instance) f[0];
                final String game = (String) f[1];
                final String[] loaders = (String[]) f[2];
                if ((Boolean) f[3] || !(Boolean) f[4]) continue;
                String where = loaderTitle(loaders[0]) + " " + game;
                JMenuItem item = new JMenuItem(i.getTitle() + (i.getTitle().contains(game) ? "" : "  (" + where + ")"));
                item.addActionListener(e -> pickVersionInto(button, i, game, loaders, vs));
                pickInto.add(item);
            }
            if (pickInto.getItemCount() > 0) {
                menu.addSeparator();
                menu.add(pickInto);
            }
            menu.addSeparator();
            JMenuItem create = new JMenuItem(tr("mpage.mod.newBuild"));
            create.addActionListener(e -> {
                try {
                    newBuildWith(all);
                } catch (RuntimeException ex) {
                    log.log(Level.WARNING, "New build with mod failed", ex);
                    toast(Notification.Type.WARNING, tr(curse ? "manage.browse.failedCurse" : "manage.browse.failed"));
                }
            });
            menu.add(create);
            DockUi.showInside(menu, button, 0, button.getHeight() + 2);
        }

        /** 26.11.2026: версії мода під вибрану збірку (CurseForge: файли у фоні), вікно вибору, далі як звичайно. */
        private void pickVersionInto(final JButton button, final com.skcraft.launcher.Instance target, final String game,
                                     final String[] loaders, final List<ModrinthBrowse.PackVersion> vs) {
            final String where = loaderTitle(loaders[0]) + " " + game;
            if (!curse) {
                ModrinthBrowse.PackVersion v = ModVersionPicker.pick(button, hit.title, where, ModVersionPicker.forBuild(vs, game, loaders));
                if (v != null) installInto(target, game, loaders, v.id);
                return;
            }
            button.setEnabled(false);
            com.gummer.launcher.look.Loading.keepWidth(button, tr("manage.browse.loading"));
            ModrinthBrowse.POOL.submit(() -> {
                List<ModrinthBrowse.PackVersion> files;
                try {
                    files = com.gummer.launcher.curseforge.CurseBrowse.fileChoices(launcher, ModrinthBrowse.Kind.MOD, hit, game, loaders);
                } catch (Exception e) {
                    log.log(Level.INFO, "CurseForge mod files failed: " + hit.slug, e);
                    files = null;
                }
                final List<ModrinthBrowse.PackVersion> got = files;
                SwingUtilities.invokeLater(() -> {
                    button.setEnabled(true);
                    com.gummer.launcher.look.Loading.keepWidth(button, tr("mpage.mod.install"));
                    if (got == null) {
                        status.setText(tr("manage.browse.failedCurse"));
                        return;
                    }
                    if (got.isEmpty()) {
                        toast(Notification.Type.WARNING, tr("mpage.mod.noVersion", LookUi.plainText(hit.title), game));
                        return;
                    }
                    ModrinthBrowse.PackVersion v = ModVersionPicker.pick(button, hit.title, where, got);
                    if (v != null) installInto(target, game, loaders, v.id);
                });
            });
        }

        private void installInto(final com.skcraft.launcher.Instance target, final String game, final String[] loaders) {
            installInto(target, game, loaders, null);
        }

        private void installInto(final com.skcraft.launcher.Instance target, final String game, final String[] loaders, final String versionId) {
            final String modTitle = LookUi.plainText(hit.title);
            toast(Notification.Type.INFO, tr("mpage.mod.installing", modTitle, target.getTitle()));
            ModrinthBrowse.POOL.submit(() -> {
                final List<String> added = new java.util.ArrayList<String>();
                final List<String> missing = new java.util.ArrayList<String>();
                final List<String> conflicts = new java.util.ArrayList<String>();
                try {
                    installMod(game, loaders, com.gummer.launcher.manage.InstanceMods.modsDir(target), added, missing, conflicts, versionId);
                    com.gummer.launcher.stats.LaunchStats.added(launcher, "mod"); // 25.12.2026: досі рахувались лише моди з вікна збірки
                    SwingUtilities.invokeLater(() -> {
                        added.remove(hit.title);
                        toast(Notification.Type.SUCCESS, added.isEmpty() ? tr("mpage.mod.installed", modTitle, target.getTitle())
                                : tr("mpage.mod.installedWith", modTitle, target.getTitle(), String.join(", ", added)));
                        if (!missing.isEmpty()) toast(Notification.Type.WARNING, tr(curse ? "cpage.mod.depsMissing" : "mpage.mod.depsMissing",
                                modTitle, String.join(", ", missing), game));
                        if (!conflicts.isEmpty()) toast(Notification.Type.WARNING, tr("mpage.mod.conflicts", modTitle, String.join(", ", conflicts)));
                    });
                } catch (Exception e) {
                    log.log(Level.WARNING, "Mod install failed: " + hit.slug + " -> " + target.getName(), e);
                    SwingUtilities.invokeLater(() -> {
                        if (ModrinthBrowse.NO_VERSION.equals(e.getMessage())) {
                            toast(Notification.Type.WARNING, tr("mpage.mod.noVersion", modTitle, game));
                        } else if (e instanceof com.gummer.launcher.manage.ModUpdates.LoaderTooOld) {
                            // 26.11.2026 (тікети 133, 135): «потрібен новіший завантажувач», як у вікні збірки, а не
                            // загальне «Не вдалося встановити»
                            toast(Notification.Type.WARNING, e.getLocalizedMessage());
                        } else if (com.gummer.launcher.curseforge.CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage())) {
                            toast(Notification.Type.WARNING, tr("cpage.notDownloaded", modTitle));
                        } else {
                            // 26.11.2026 (тікет 133): невідома причина - вікно помилки з кнопкою «Написати в підтримку»
                            // (лог іде разом зі зверненням), а не лише тост без кнопки
                            com.skcraft.launcher.swing.SwingHelper.showErrorDialog(SwingUtilities.getWindowAncestor(ModrinthPage.this),
                                    tr("manage.browse.installFailed", modTitle), tr("errorTitle"), e);
                        }
                    });
                }
            });
        }

        /** Мод (з залежностями) у теку модів: з сайту цієї сторінки, а не вийшло, то з другого. */
        private void installMod(String game, String[] loaders, java.io.File mods, List<String> added, List<String> missing,
                                List<String> conflicts, String versionId) throws Exception {
            com.gummer.launcher.manage.ModSources.installHit(ModrinthBrowse.Kind.MOD, hit, game, loaders, mods, added, missing, conflicts, versionId);
        }

        /**
         * «Нова збірка з цим модом»: вибір завантажувача і версії гри (лише ті, для яких мод є і які лаунчер ставить),
         * чиста копія розділу (як «Копія» без галочок) з цим модом і його залежностями; далі вікно ставить гру.
         */
        private void newBuildWith(List<ModrinthBrowse.PackVersion> vs) {
            final java.util.List<Object[]> options = new java.util.ArrayList<Object[]>();
            java.util.Set<String> seen = new java.util.HashSet<String>();
            String[] order = {"fabric", "neoforge", "forge", "quilt"};
            java.util.List<String> games = new java.util.ArrayList<String>();
            // 18.11.2026 (власник: «Нова збірка з цим модом не спрацьовує»): Worlds.compareGame дає 0 для снапшотів
            // («25w14a»), це не дійсне порівняння, і на довгому списку версій (Sodium, Fabric API) сортування Java кидало
            // «Comparison method violates its general contract» у потоці інтерфейсу: клік тихо нічого не робив. Тепер
            // лише релізи (цифри з крапками), від новішого, без снапшотів (для них у лаунчері немає розділу)
            for (ModrinthBrowse.PackVersion v : vs) for (String g : v.games) if (g != null && g.matches("[0-9]+([.][0-9]+)*") && !games.contains(g)) games.add(g);
            games.sort((a, b) -> {
                String[] x = b.split("[.]"), y = a.split("[.]");
                for (int i = 0; i < Math.max(x.length, y.length); i++) {
                    int p = i < x.length ? Integer.parseInt(x[i]) : 0, q = i < y.length ? Integer.parseInt(y[i]) : 0;
                    if (p != q) return Integer.compare(p, q);
                }
                return 0;
            });
            for (String g : games) {
                for (String l : order) {
                    boolean has = false;
                    for (ModrinthBrowse.PackVersion v : vs) if (v.games.contains(g) && v.loaders.contains(l)) has = true;
                    if (!has || !seen.add(l + g)) continue;
                    com.skcraft.launcher.Instance src = builtIn(l, g);
                    if (src != null) options.add(new Object[]{src, l, g});
                }
            }
            Window owner = SwingUtilities.getWindowAncestor(ModrinthPage.this);
            if (options.isEmpty()) {
                toast(Notification.Type.WARNING, tr("mpage.mod.noNewBuild", LookUi.plainText(hit.title)));
                return;
            }
            JComboBox<String> box = new JComboBox<String>();
            for (Object[] o : options) box.addItem(loaderTitle((String) o[1]) + " " + o[2]);
            box.setMaximumRowCount(16);
            JTextField name = new JTextField(LookUi.plainText(hit.title));
            JPanel form = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
            form.add(LookUi.body(tr("mpage.mod.newBuildHint", LookUi.plainText(hit.title)), true), "w 380!");
            form.add(new JLabel(tr("mpage.mod.newBuildVersion")), "gaptop 6");
            form.add(box);
            form.add(new JLabel(tr("mpage.mod.newBuildName")), "gaptop 6");
            form.add(name);
            Object[] buttons = {tr("mpage.mod.newBuildGo"), tr("button.cancel")};
            LookUi.freeze(form);
            if (JOptionPane.showOptionDialog(owner, form, tr("mpage.mod.newBuild"), JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]) != 0) return;
            final Object[] chosen = options.get(Math.max(0, box.getSelectedIndex()));
            final String title = com.gummer.launcher.manage.InstanceCopies.cleanTitle(name.getText());
            final String loader = (String) chosen[1], game = (String) chosen[2];
            final String[] loaders = "quilt".equals(loader) ? new String[]{"quilt", "fabric"} : new String[]{loader};
            final com.gummer.launcher.manage.InstanceCopies.Copier copier = new com.gummer.launcher.manage.InstanceCopies.Copier(
                    launcher, (com.skcraft.launcher.Instance) chosen[0], title, java.util.EnumSet.noneOf(com.gummer.launcher.manage.InstanceCopies.Part.class));
            final com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(() -> {
                String made = copier.call();
                java.io.File mods = new java.io.File(new java.io.File(new java.io.File(launcher.getInstancesDir(), made), "minecraft"), "mods");
                installMod(game, loaders, mods, null, null, null, null);
                return made;
            });
            com.skcraft.concurrency.ObservableFuture<String> future = new com.skcraft.concurrency.ObservableFuture<String>(task, copier);
            com.skcraft.launcher.dialog.ProgressDialog.showProgress(owner, future, tr("mpage.mod.newBuild"), tr("manage.copy.preparing"));
            SwingHelper.addErrorDialogCallback(owner, future);
            future.addListener(() -> {
                try {
                    String made = task.get();
                    toast(Notification.Type.SUCCESS, tr("mpage.mod.newBuildDone", title != null ? title : LookUi.plainText(hit.title)));
                    if (installed != null) installed.accept(made); // вікно вибирає збірку і ставить гру
                } catch (Exception ignored) {
                    // помилку показав addErrorDialogCallback
                }
            }, com.skcraft.launcher.util.SwingExecutor.INSTANCE);
        }

        /** Розділ лаунчера (fabric-1.21.1, forge-1.20.1...) для завантажувача і гри, або null. */
        private com.skcraft.launcher.Instance builtIn(String loader, String game) {
            String n;
            switch (loader) {
                case "fabric":
                    n = com.gummer.launcher.fabric.FabricVersions.nameOf(game);
                    break;
                case "quilt":
                    n = com.gummer.launcher.quilt.QuiltVersions.nameOf(game);
                    break;
                case "forge":
                    n = com.gummer.launcher.forge.ForgeVersions.nameOf(com.gummer.launcher.forge.ForgeVersions.Kind.FORGE, game);
                    break;
                case "neoforge":
                    n = com.gummer.launcher.forge.ForgeVersions.nameOf(com.gummer.launcher.forge.ForgeVersions.Kind.NEOFORGE, game);
                    break;
                default:
                    return null;
            }
            synchronized (launcher.getInstances()) {
                for (com.skcraft.launcher.Instance i : launcher.getInstances().getInstances()) {
                    if (n.equalsIgnoreCase(i.getName())) return i;
                }
            }
            return null;
        }

        private void install(final ModrinthBrowse.PackVersion v, final JButton button) {
            if (busy) return;
            final String where = loaderTitle(v.loader()) + " " + v.game();
            Window owner = SwingUtilities.getWindowAncestor(ModrinthPage.this);
            if (!SwingHelper.confirmDialog(owner, tr("mpage.confirm", LookUi.plainText(hit.title), LookUi.plainText(v.number), where),
                    tr("manage.browse.modpackConfirmTitle"))) return;
            busy = true;
            button.setEnabled(false);
            com.gummer.launcher.look.Loading.keepWidth(button, tr("manage.browse.installing"));
            final com.gummer.launcher.modrinth.MrpackPacks importer = new com.gummer.launcher.modrinth.MrpackPacks();
            final com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(
                    () -> curse ? com.gummer.launcher.curseforge.CurseBrowse.install(launcher, hit, v, importer)
                            : ModrinthBrowse.installModpackVersion(launcher, hit, v, importer));
            com.skcraft.concurrency.ObservableFuture<String> future = new com.skcraft.concurrency.ObservableFuture<String>(task, importer);
            com.skcraft.launcher.dialog.ProgressDialog.showProgress(owner, future,
                    tr("manage.browse.modpackProgressTitle"), tr("manage.browse.modpackProgress", LookUi.plainText(hit.title)));
            future.addListener(() -> {
                busy = false;
                try {
                    String name = task.get();
                    com.gummer.launcher.look.Loading.keepWidth(button, tr("manage.browse.installed"));
                    hit.installed = true;
                    com.gummer.launcher.stats.LaunchStats.added(launcher, "modpack");
                    // 17.11.2026: далі вікно одразу ставить гру і завантажувач (installed), «Встановлено» скаже воно
                    if (installed != null) installed.accept(name);
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    button.setEnabled(true);
                    com.gummer.launcher.look.Loading.keepWidth(button, tr("manage.browse.install"));
                    // 23.12.2026: гравець натиснув «Скасувати», це не «Не вдалось встановити»
                    if (t instanceof java.util.concurrent.CancellationException || t instanceof InterruptedException) return;
                    toast(Notification.Type.WARNING, tr("manage.browse.installFailed", LookUi.plainText(hit.title)));
                    log.log(Level.WARNING, "Modpack install failed: " + hit.slug + " " + v.number, t);
                }
            }, com.skcraft.launcher.util.SwingExecutor.INSTANCE);
        }

        private void revalidateAll() {
            results.revalidate();
            results.repaint();
        }
    }

    /** Збірки, у які лаунчер уміє ставити моди: встановлені, з відомою грою і завантажувачем. */
    private java.util.List<com.skcraft.launcher.Instance> modTargets() {
        java.util.List<com.skcraft.launcher.Instance> out = new java.util.ArrayList<com.skcraft.launcher.Instance>();
        synchronized (launcher.getInstances()) {
            for (com.skcraft.launcher.Instance i : launcher.getInstances().getInstances()) {
                if (com.skcraft.launcher.swing.InstanceTableModel.isBrowser(i) || !i.isLocal() || !i.isInstalled()) continue;
                if (ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, i) == null || ModrinthBrowse.gameVersionOf(i) == null) continue;
                out.add(i);
            }
        }
        return out;
    }

    private JPanel results() {
        return results;
    }

    /** 25.12.2026 (ідея №42): список обраного перед завантаженням; збірку обирають у ньому. */
    private void openCart() {
        java.util.List<ModCartUi.Target> targets = new java.util.ArrayList<ModCartUi.Target>();
        for (com.skcraft.launcher.Instance i : modTargets()) {
            ModCartUi.Target t = new ModCartUi.Target(i);
            if (t.ok()) targets.add(t);
        }
        if (targets.isEmpty()) {
            toast(Notification.Type.WARNING, tr("cart.noBuilds"));
            return;
        }
        new ModCartUi.Window(SwingUtilities.getWindowAncestor(this), launcher, cart, targets, w -> { }).setVisible(true);
    }

    private void toast(Notification.Type type, String text) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof Frame) com.gummer.launcher.look.Toast.show((Frame) w, type, text, null);
    }
}
