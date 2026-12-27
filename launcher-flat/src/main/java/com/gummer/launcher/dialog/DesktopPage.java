/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.ListModeSwitch;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.WheelScroll;
import com.gummer.launcher.manage.BuildFolders;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.CrispIcon;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Collator;
import java.text.DateFormat;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.11.2026 (власник: «додати "Робочий стіл" усіх модпаків: сіткою і списком (на вибір), без прив'язки до категорій та
 * сортуванням за іменем, завантажувачем та датою додавання»). Сторінка на місці головної області, коли зліва вибрано
 * рядок «Робочий стіл» у «Встановлених». Усі збірки гравця одним полем, без розділів:
 * <ul>
 * <li>сітка плиток (іконка 48 px, назва, завантажувач і версія) або список рядків (ще й дата додавання);</li>
 * <li>сортування за іменем (за абеткою, без різниці великих літер), за завантажувачем (ГаммерКрафт, Ваніль, Fabric,
 * Quilt, Forge, NeoForge, інше; усередині за іменем) і за датою додавання (новіші вгорі);</li>
 * <li>клік відкриває збірку (вибирає її в списку зліва, як звичайний клік там), кругла кнопка ▶ на плитці під мишею
 * одразу запускає гру;</li>
 * <li>вибір вигляду і сортування зберігаються в {@code launcher-ui.json} ({@code desktopList}, {@code desktopSort}).</li>
 * </ul>
 * 25.11.2026 (власник: «додай можливість "пінити" модпаки (ставити зірочки), і модпаки з зірочкою завжди ... вище всіх»):
 * зірочка в лівому верхньому куті плитки (у списку перед кнопкою ▶), клік ставить чи знімає. Збірки з зірочкою стоять
 * першими за будь-якого сортування (між собою за тим самим сортуванням). Зберігаються назви збірок ({@code desktopPinned}).
 * Дата додавання це дата створення теки збірки на диску (для старих збірок, перенесених іншою програмою, може бути
 * дата перенесення). Однакова в трьох виглядах, кольори з {@link LookTheme}.
 * 26.11.2026 (власник: «в іконки модпаків додай іконку шестерні котра відкриватиме налаштування збірки ... шестерню має
 * бути видно коли гравець наведеться»): шестерня під мишею, у сітці під кнопкою ▶ (праворуч від іконки), у списку між ▶ і
 * зірочкою; клік відкриває «Керування збіркою» (те саме вікно, що «Керування збіркою...» в меню збірки).
 * 16.12.2026 (гаммер: «переміщати збірки куди йому заманеться ... свої папки створювати»), лише Liquid Glass і Класика
 * ({@link #setFolders}): плитки перетягуються, збірка на збірку дає папку, сортування «Мій порядок» (вмикається саме після
 * перетягування). Зірочки зверху завжди, і на столі, і в папці. Папки спільні з боковим меню ({@link BuildFolders}).
 * 16.12.2026 (гаммер: «все "го", крім 7»), теж лише Liquid Glass і Класика: колір і значок папки на плитці, сховані
 * збірки в плитці «Сховані» в кінці, нотатка під назвою, розмір плиток, свій фон столу, плитка «Нещодавні» (останні
 * запущені за {@code lastAccessed}) одразу після зірочок. Розмір, фон і «Нещодавні» в кнопці «Оформлення столу».
 */
public final class DesktopPage extends JPanel {

    public static final String PREF_LIST = "desktopList";
    public static final String PREF_SORT = "desktopSort";
    /** Назви збірок із зірочкою, по рядку. */
    public static final String PREF_PINS = "desktopPinned";
    /** 16.12.2026: розмір плиток сітки: small, normal, large. */
    public static final String PREF_TILES = "desktopTiles";
    /** 16.12.2026: плитка «Нещодавні» (за замовчуванням є). */
    public static final String PREF_RECENT = "desktopRecent";
    /** 16.12.2026: свій фон столу ({@link #backgroundFile}). */
    public static final String PREF_BG = "desktopBackground";
    /** 16.12.2026: як фон лягає: fill (заповнити), fit (вписати), stretch (розтягнути), center (по центру). */
    public static final String PREF_BG_FIT = "desktopBgFit";
    /**
     * 16.12.2026 (гаммер: «налаштування непрозорості фону елементів на робочому столі в ліквід гласі ... на світлих
     * фонах дуже губиться»): наскільки темне скло під плитками в Liquid Glass, відсотки; 0: світле скло, як було.
     */
    public static final String PREF_TILE_DIM = "desktopTileDim";
    private static final String[] DIMS = {"0", "25", "50", "75"};
    /** 16.12.2026 (гаммер: «щоб фон робочого столу був і під лівою панеллю під ліквід гласом, і знизу»): на все вікно. */
    public static final String PREF_BG_WINDOW = "desktopBgWindow";
    private static final String[] FITS = {"fill", "fit", "stretch", "center"};
    /** Вікно перемальовує свій фон (режим «На все вікно» чи нова картинка). */
    private Runnable backgroundChanged;
    /** Особливі «папки» столу, не з BuildFolders: останні запущені і сховані збірки. */
    private static final String RECENT = "#recent", HIDDEN = "#hidden";
    private static final int RECENT_MAX = 8;
    private static final String[] TILES = {"large", "normal", "small"};
    private static final String[] SORTS = {"name", "loader", "date"};
    private static final String MINE = "mine";
    private final List<String> sorts = new ArrayList<String>(Arrays.asList(SORTS));
    /** Порядок завантажувачів для сортування (розділи «Встановлених»). */
    private static final List<String> LOADER_ORDER = Arrays.asList("gummercraft", "vanilla", "fabric", "quilt", "forge", "neoforge", "other");

    private final InstanceTableModel model;
    private final Consumer<Instance> open;
    private final Consumer<Instance> play;
    private final Consumer<Instance> settings;
    /** 26.11.2026: помічник «Гра з другом» (іконка двох людей на плитці, як шестерня), null: немає. */
    private Consumer<Instance> friend;
    private final Menu menu;

    /** Меню збірки по правому кліку, те саме, що в списку зліва (вікно, у якому сторінка). */
    public interface Menu {
        void show(Instance instance, Component invoker, int x, int y);
    }
    private final JLabel count = new JLabel();
    private final JComboBox<String> sortBox = new JComboBox<String>();
    private final Board board = new Board();
    private final JScrollPane scroll;
    private boolean listMode = LauncherPrefs.getBoolean(PREF_LIST, false);
    private String sort = LauncherPrefs.getString(PREF_SORT, "name");
    private String tiles = LauncherPrefs.getString(PREF_TILES, "normal");
    /** Фон столу, уже вписаний у розмір сторінки (перераховується, коли міняється розмір чи картинка). */
    private java.awt.image.BufferedImage bgCache, bgFrom;
    private String bgFit;

    /** Папки ввімкнено: що робити після зміни (перебудувати бокове меню і стіл). */
    private Runnable foldersChanged;
    private JPanel head;
    private JTextField find;
    private ListModeSwitch view;
    private JLabel titleLabel;
    private JButton fresh;
    /** 27.12.2026: плашка акаунта ГК скраю праворуч ({@link #setCorner}) або null. */
    private JComponent corner;
    /** id відкритої папки або null. */
    private String opened;

    private static final class Item {
        /** null: папка ({@link #folder}) або «Назад» ({@link #back}) */
        Instance instance;
        BuildFolders.Folder folder;
        boolean back;
        /** 16.12.2026: плитки «Нещодавні» і «Сховані» */
        boolean recent, hiddenBox;
        String note = "";
        /** коли збірку запускали востаннє (мс), 0: не запускали */
        long last;
        int folderPos;
        final List<Icon> minis = new ArrayList<Icon>();

        /** Ключ у своєму порядку столу. */
        String orderKey() {
            return folder != null ? "f:" + folder.id : instance != null ? "b:" + instance.getName() : null;
        }
        String title = "", sub = "", date = "";
        String sortTitle;
        int loaderRank;
        long added;
        boolean pinned;
        /** помічник «Гра з другом» працює в цій збірці */
        boolean friendOk;
        Icon icon;
    }

    private final List<Item> items = new ArrayList<Item>();

    /**
     * @param open вибрати збірку в списку зліва (сторінка зміниться на звичайну головну область)
     * @param play вибрати і одразу запустити
     * @param menu меню збірки по правому кліку (25.11.2026, власник: «клацати пкм по іконках в робочому столі та в списку з тим
     *             самим результатом, як пкм по елементу в боковому меню»); вибір у списку зліва не міняється, сторінка лишається
     * @param settings вікно «Керування збіркою» (шестерня на плитці); сторінка лишається
     */
    public DesktopPage(InstanceTableModel model, Consumer<Instance> open, Consumer<Instance> play, Consumer<Instance> settings, Menu menu) {
        super(new BorderLayout());
        this.model = model;
        this.open = open;
        this.play = play;
        this.settings = settings;
        this.menu = menu;
        setOpaque(false);
        LookTheme.Palette p = LookTheme.palette();

        head = new JPanel(Mig.of("insets 18 24 10 24, gap 0, fillx, hidemode 2", "[shrinkprio 1]12[]push[]10[]10[]", "[36!]"));
        head.setOpaque(false);
        head.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                fitHead();
            }
        });
        titleLabel = LookUi.title(tr("desktop.title"), 20f);
        head.add(titleLabel, "wmin 0");
        count.setForeground(p.text3);
        head.add(count, "aligny center");
        for (String s : SORTS) sortBox.addItem(tr("desktop.sort." + s));
        int si = Arrays.asList(SORTS).indexOf(sort);
        sortBox.setSelectedIndex(si < 0 ? 0 : si);
        sortBox.setToolTipText(tr("desktop.sort"));
        sortBox.addActionListener(e -> {
            int i = sortBox.getSelectedIndex();
            if (i < 0 || sorts.get(i).equals(sort)) return;
            sort = sorts.get(i);
            LauncherPrefs.set(PREF_SORT, sort);
            sortItems();
            board.relayout();
        });
        // 19.12.2026 (гаммер: «пошук по збірках на робочому столі»)
        find = com.gummer.launcher.look.BuildSearch.field(q -> {
            if (q.equals(query)) return;
            query = q;
            refresh();
        });
        head.add(find, FIND);
        head.add(sortBox, "h 32!, wmin 190");
        // ліва половина перемикача «Сітка», права «Список» (ListModeSwitch: true = ліва)
        view = new ListModeSwitch(tr("desktop.list"), tr("desktop.grid"), !listMode, grid -> {
            listMode = !grid;
            LauncherPrefs.set(PREF_LIST, listMode);
            board.relayout();
        });
        // 25.11.2026 (власник: «кнопка "список" занадто велика відносно тексту»): ширина за текстом, як «Встановлені / Додати +»;
        // примусові 170 px перемикач ділив пропорційно довжині підписів, і зайве йшло в «Список»
        head.add(view, "h 32!, wmin pref");
        add(head, BorderLayout.NORTH);

        scroll = new JScrollPane(board, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder(0, 14, 10, 8));
        scroll.setViewportBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().putClientProperty("FlatLaf.style",
                "width: 6; thumbArc: 999; trackArc: 999; track: #00000000; thumb: #FFFFFF33");
        scroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                board.relayout(); // інша ширина: інша кількість плиток у ряду і висота поля
            }
        });
        WheelScroll.install(scroll, false); // як на сторінці CurseForge: 72 px за поділку, без анімації
        add(scroll, BorderLayout.CENTER);
    }

    /**
     * 26.11.2026 (власник: «в саму кнопку, так само як ми додали шестерню, можна додати іконку "дві людини", типу
     * мультиплеєр»): помічник «Гра з другом» з плитки. Іконка видно під мишею, лише на збірках, де він працює.
     */
    public void setFriend(Consumer<Instance> friend) {
        this.friend = friend;
        board.repaint();
    }

    /** 16.12.2026: що зробити вікну, коли змінився фон столу (воно малює його сам у режимі «На все вікно»). */
    public void setBackgroundChanged(Runnable r) {
        backgroundChanged = r;
    }

    /** Свій фон столу для всього вікна (режим «На все вікно») або null: вікно малює свій звичайний фон. */
    public static java.awt.image.BufferedImage windowBackground() {
        if (!LauncherPrefs.getBoolean(PREF_BG, false) || !LauncherPrefs.getBoolean(PREF_BG_WINDOW, false)) return null;
        return com.gummer.launcher.manage.InstanceArt.image(backgroundFile());
    }

    /** Як лягає свій фон: fill, fit, stretch, center. */
    public static String backgroundFit() {
        String f = LauncherPrefs.getString(PREF_BG_FIT, "fill");
        return Arrays.asList(FITS).contains(f) ? f : "fill";
    }

    private static String tileDimPref() {
        String d = LauncherPrefs.getString(PREF_TILE_DIM, "0");
        return Arrays.asList(DIMS).contains(d) ? d : "0";
    }

    /** Колір плитки в Liquid Glass: світле скло (0 %) або темне з непрозорістю гравця. */
    private static Color glassFill(boolean hov) {
        int pct = Integer.parseInt(tileDimPref());
        if (pct <= 0) return new Color(255, 255, 255, hov ? 30 : 14);
        return new Color(12, 14, 18, Math.min(255, pct * 255 / 100 + (hov ? 28 : 0)));
    }

    private void backgroundChanged() {
        bgCache = null;
        repaint();
        if (backgroundChanged != null) backgroundChanged.run();
    }

    private int cornerW, cornerH;

    /**
     * 27.12.2026 (гаммер: «на робочому столі варто додати аккаунт ГК, бажано як і на сторінках збірка - з самого права»):
     * плашка акаунта останньою в рядку заголовка, у вигляді, який ховає свою колонку акаунта на цій сторінці.
     */
    void setCorner(JComponent chip, int w, int h) {
        corner = chip;
        cornerW = w;
        cornerH = h;
        head.add(chip, "w " + w + "!, h " + h + "!");
        fitHead();
    }

    /** У вузькому вікні назва столу залишається цілою: спершу зникає кількість збірок, потім підпис «Нова папка». */
    private void fitHead() {
        int w = head.getWidth();
        if (w <= 0) return;
        int need = 48 + Math.min(titleLabel.getPreferredSize().width, 260) + 12 + 180 + 10 + 120 + 10 + view.getPreferredSize().width;
        if (fresh != null) {
            if (freshWidth == 0) freshWidth = fresh.getPreferredSize().width; // з підписом
            need += freshWidth + 8 + 36 + 8;
        }
        if (corner != null) need += cornerW + 8;
        boolean n = need + 12 + count.getPreferredSize().width <= w, t = need <= w;
        if (n != count.isVisible()) count.setVisible(n);
        if (fresh != null && t == fresh.getText().isEmpty()) {
            fresh.setText(t ? tr("folders.new") : "");
            fresh.setToolTipText(t ? null : tr("folders.new"));
        }
    }

    private int freshWidth;

    /** Поле пошуку: «Пошук у збірках» з лупою влазить цілком і на найменшому вікні. */
    private static final String FIND = "h 32!, w 180:220:220";

    /** Увімкнути папки, перетягування і «Мій порядок». */
    public void setFolders(Runnable changed) {
        foldersChanged = changed;
        sorts.add(MINE);
        sortBox.addItem(tr("desktop.sort.mine"));
        if (MINE.equals(sort)) sortBox.setSelectedIndex(sorts.size() - 1);
        fresh = KidUi.iconButton(LookUi.secondary(new JButton(tr("folders.new"))), FunIcon.Kind.FOLDER);
        fresh.putClientProperty("FlatLaf.styleClass", null);
        fresh.addActionListener(e -> {
            opened = null;
            FolderMenu.create(this, Collections.<String>emptyList(), foldersChanged);
        });
        JButton style = LookUi.secondary(new JButton(new FunIcon(FunIcon.Kind.PALETTE, 18)));
        style.putClientProperty("FlatLaf.styleClass", null);
        style.setToolTipText(tr("desktop.style"));
        // 20.12.2026 (гаммер: «якшо ще раз по палітрі клацнути, вона не закриває меню, а закриває і відкриває його
        // заново»): той самий механізм, що в смайликів і «Поділитись збіркою» (Emoji.toggleable)
        Emoji.toggleable(style);
        style.addActionListener(e -> {
            if (!Emoji.skipToggle(style)) styleMenu(style);
        });
        head.setLayout(Mig.of("insets 18 24 10 24, gap 0, fillx, hidemode 2", "[shrinkprio 1]12[]push[]8[]8[]8[]8[]8[]", "[36!]"));
        head.removeAll();
        // 19.12.2026 ~23:55 (тест 1.46: «в робочому столі обрізаний текст "Пошук у збірках"»): за іменами, а не за
        // номером серед компонентів: поле пошуку зсунуло номери, отримало ширину сортування, а «Сітка / Список» зникло
        head.add(titleLabel, "wmin 0");
        head.add(count, "aligny center");
        head.add(fresh, "h 32!");
        head.add(find, FIND);
        head.add(sortBox, "h 32!, wmin 120");
        head.add(view, "h 32!, wmin pref");
        head.add(style, "w 36!, h 32!");
        if (corner != null) head.add(corner, "w " + cornerW + "!, h " + cornerH + "!");
        CoachMark.foldersTip(fresh); // 18.12.2026: «можеш створити папки для збірок»
    }

    /** 16.12.2026: меню «Оформлення столу»: розмір плиток, свій фон, плитка «Нещодавні». */
    private void styleMenu(AbstractButton at) {
        JPopupMenu m = new JPopupMenu();
        Emoji.watch(at, m);
        fillStyle(m);
        DockUi.place(m, at, 0, at.getHeight() + 4);
    }

    /**
     * 20.12.2026 (гаммер: «ПКМ по робочому столу - нова папка + все з палітри робочого столу»): права кнопка миші по
     * порожньому місцю столу. «Нова папка» лише на самому столі (у папці нову не створити), далі пункти палітри.
     */
    private void emptyMenu(Component invoker, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        if (foldersChanged != null && opened == null) {
            JMenuItem fresh = new JMenuItem(tr("folders.newMenu"));
            fresh.addActionListener(e -> FolderMenu.create(invoker, Collections.<String>emptyList(), foldersChanged));
            m.add(fresh);
            m.addSeparator();
        }
        fillStyle(m);
        m.show(invoker, x, y);
    }

    /** Пункти «Оформлення столу»: розмір плиток, фон, як він лягає, темніші плитки, «Нещодавні». */
    private void fillStyle(JPopupMenu m) {
        ButtonGroup g = new ButtonGroup();
        for (final String s : TILES) {
            JRadioButtonMenuItem x = new JRadioButtonMenuItem(tr("desktop.tiles." + s), s.equals(tiles));
            x.addActionListener(e -> {
                tiles = s;
                LauncherPrefs.set(PREF_TILES, s);
                board.relayout();
            });
            g.add(x);
            m.add(x);
        }
        m.addSeparator();
        JMenuItem bg = new JMenuItem(tr("desktop.bg"));
        bg.addActionListener(e -> pickBackground());
        m.add(bg);
        JMenuItem noBg = new JMenuItem(tr("desktop.bgReset"));
        noBg.setEnabled(LauncherPrefs.getBoolean(PREF_BG, false));
        noBg.addActionListener(e -> {
            LauncherPrefs.set(PREF_BG, false);
            try {
                com.gummer.launcher.manage.InstanceArt.clear(backgroundFile());
            } catch (Exception ignored) {
                // файл лишився: без прапорця його однаково не видно
            }
            backgroundChanged();
        });
        m.add(noBg);
        // 16.12.2026: як лягає фон і чи йде він під бокове меню та кнопки внизу
        boolean has = LauncherPrefs.getBoolean(PREF_BG, false);
        ButtonGroup fits = new ButtonGroup();
        String fit = backgroundFit();
        for (final String f : FITS) {
            JRadioButtonMenuItem x = new JRadioButtonMenuItem(tr("desktop.bgFit." + f), f.equals(fit));
            x.setEnabled(has);
            x.addActionListener(e -> {
                LauncherPrefs.set(PREF_BG_FIT, f);
                backgroundChanged();
            });
            fits.add(x);
            m.add(x);
        }
        JCheckBoxMenuItem whole = new JCheckBoxMenuItem(tr("desktop.bgWindow"), LauncherPrefs.getBoolean(PREF_BG_WINDOW, false));
        whole.setEnabled(has);
        whole.addActionListener(e -> {
            LauncherPrefs.set(PREF_BG_WINDOW, whole.isSelected());
            backgroundChanged();
        });
        m.add(whole);
        if (LookTheme.palette().glass()) {
            m.addSeparator();
            ButtonGroup dims = new ButtonGroup();
            String dim = tileDimPref();
            for (final String d : DIMS) {
                JRadioButtonMenuItem x = new JRadioButtonMenuItem(tr("desktop.tileDim", d), d.equals(dim));
                x.addActionListener(e -> {
                    LauncherPrefs.set(PREF_TILE_DIM, d);
                    board.repaint();
                });
                dims.add(x);
                m.add(x);
            }
        }
        m.addSeparator();
        JCheckBoxMenuItem recent = new JCheckBoxMenuItem(tr("desktop.showRecent"), LauncherPrefs.getBoolean(PREF_RECENT, true));
        recent.addActionListener(e -> {
            LauncherPrefs.set(PREF_RECENT, recent.isSelected());
            refresh();
        });
        m.add(recent);
    }

    /** Файл свого фону столу (у теці лаунчера). */
    static File backgroundFile() {
        return new File(LauncherPrefs.baseDir(), "desktop-background.jpg");
    }

    private void pickBackground() {
        final File source = new com.gummer.launcher.swing.NativeFileDialog(this)
                .title(tr("desktop.bg"))
                .filter("PNG, JPG, GIF, BMP", "png", "jpg", "jpeg", "gif", "bmp")
                .openFile();
        if (source == null) return;
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                com.gummer.launcher.manage.InstanceArt.writeBackground(source, backgroundFile());
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    LauncherPrefs.set(PREF_BG, true);
                    backgroundChanged();
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    com.skcraft.launcher.swing.SwingHelper.showErrorDialog(DesktopPage.this, tr("manage.art.failed", c.getMessage()), tr("desktop.bg"));
                }
            }
        }.execute();
    }

    /**
     * Свій фон столу: картинка на сторінку (як лягає: {@link #backgroundFit}), притемнена, щоб плитки читались. У режимі
     * «На все вікно» картинку малює саме вікно, під боковим меню і кнопками, а сторінка лише ледь притемнює плитки.
     */
    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (foldersChanged == null || !LauncherPrefs.getBoolean(PREF_BG, false)) return;
        int w = getWidth(), h = getHeight();
        if (w < 1 || h < 1) return;
        if (LauncherPrefs.getBoolean(PREF_BG_WINDOW, false)) {
            Graphics2D d = (Graphics2D) g.create();
            d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = Math.min(18, LookTheme.palette().radius * 2);
            d.setColor(new Color(0, 0, 0, 60));
            d.fillRoundRect(0, 0, w, h, arc, arc);
            d.dispose();
            return;
        }
        java.awt.image.BufferedImage img = com.gummer.launcher.manage.InstanceArt.image(backgroundFile());
        if (img == null) return;
        String fit = backgroundFit();
        if (bgCache == null || bgFrom != img || bgCache.getWidth() != w || bgCache.getHeight() != h || !fit.equals(bgFit)) {
            java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D b = out.createGraphics();
            b.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = Math.min(18, LookTheme.palette().radius * 2);
            b.setClip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, arc, arc));
            Rectangle r = com.gummer.launcher.FlatBackgroundPanel.fitRect(fit, img.getWidth(), img.getHeight(), new Rectangle(0, 0, w, h));
            if (!r.contains(new Rectangle(0, 0, w, h))) { // «Вписати», «По центру»: поля темні, а не чужий фон
                b.setColor(new Color(12, 13, 16, 235));
                b.fillRect(0, 0, w, h);
            }
            b.drawImage(img, r.x, r.y, r.width, r.height, null);
            b.setColor(new Color(0, 0, 0, 105));
            b.fillRect(0, 0, w, h);
            b.dispose();
            bgCache = out;
            bgFrom = img;
            bgFit = fit;
        }
        g.drawImage(bgCache, 0, 0, null);
    }

    private void useMine() {
        if (MINE.equals(sort)) return;
        sort = MINE;
        LauncherPrefs.set(PREF_SORT, sort);
        sortBox.setSelectedIndex(sorts.indexOf(MINE));
    }

    private void open(String folder) {
        opened = folder;
        refresh();
        scroll.getVerticalScrollBar().setValue(0);
        board.keySel = items.isEmpty() ? -1 : 0;
        board.repaint();
    }

    /**
     * 16.12.2026 (гаммер: «керування стрілками всюди де можливо - на робочому столі стрілки зараз перемикають
     * встановлені та додати»): видно стіл, і стрілки йдуть у плитки, а не у вкладки бокового меню.
     */
    @Override
    public void addNotify() {
        super.addNotify();
        if (!focusHook) {
            focusHook = true;
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                    SwingUtilities.invokeLater(() -> {
                        if (isShowing()) board.requestFocusInWindow();
                    });
                }
            });
        }
    }

    private boolean focusHook;

    /** Плитка збірки (назва, підпис, іконка, зірочка, нотатка); спільне для столу і пошуку. */
    private Item itemOf(Instance i, DateFormat df, Set<String> pins) {
        Item it = new Item();
        it.instance = i;
        it.title = i.isVanilla() ? model.pickerTitleOf(i) : i.getTitle() != null ? i.getTitle() : i.getName();
        String section = InstanceTableModel.installedSectionOf(i);
        it.loaderRank = Math.max(0, LOADER_ORDER.indexOf(section));
        String loader = tr("launcher.installed.section." + section);
        String v = model.versionLabelOf(i);
        boolean num = !v.isEmpty() && Character.isDigit(v.charAt(0));
        it.sub = i.isVanilla() && !num ? loader : num ? loader + " " + v : loader;
        // 29.11.2026: скільки награно на збірці
        String played = com.gummer.launcher.util.PlayTime.duration(i.getPlaySeconds());
        if (!played.isEmpty()) it.sub += " · " + played;
        it.sortTitle = it.title;
        it.added = addedAt(i);
        it.date = it.added > 0 ? df.format(new Date(it.added)) : "";
        it.icon = bigIcon(model.iconOf(i));
        it.pinned = pins.contains(i.getName());
        it.friendOk = com.gummer.launcher.manage.FriendPlay.playable(i);
        if (foldersChanged != null) it.note = BuildFolders.note(i);
        it.last = i.getLastAccessed() == null ? 0 : i.getLastAccessed().getTime();
        return it;
    }

    /** 19.12.2026 (гаммер: «пошук по збірках на робочому столі»): запит у полі над столом, порожній = звичайний стіл. */
    private String query = "";

    /**
     * Результати пошуку: усі збірки, що підходять (і з папок, і сховані), однією сіткою без папок і без «Нещодавніх».
     * Відкрита папка закривається, щоб після очищення поля було видно весь стіл.
     */
    private void refreshSearch() {
        opened = null;
        titleLabel.setText(tr("desktop.searchTitle"));
        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
        Set<String> pins = pins();
        for (Instance i : model.localBuilds()) {
            if (!com.gummer.launcher.look.BuildSearch.matches(model, i, query)) continue;
            items.add(itemOf(i, df, pins));
        }
        sortItems();
        count.setText(tr("desktop.count", items.size()));
        fitHead();
        board.relayout();
        repaint();
    }

    /** Перечитати збірки (вікно показує сторінку чи список змінився). */
    public void refresh() {
        items.clear();
        if (!query.isEmpty()) {
            refreshSearch();
            return;
        }
        boolean special = foldersChanged != null && (RECENT.equals(opened) || HIDDEN.equals(opened));
        BuildFolders.Folder in = foldersChanged == null || opened == null || special ? null : BuildFolders.byId(opened);
        if (in == null && !special) opened = null;
        titleLabel.setText(in != null ? in.name : RECENT.equals(opened) ? tr("desktop.recent")
                : HIDDEN.equals(opened) ? tr("desktop.hidden") : tr("desktop.title"));
        java.util.Map<String, Item> folders = new java.util.HashMap<String, Item>();
        Item recentBox = null, hiddenBox = null;
        if (opened != null) {
            Item back = new Item();
            back.back = true;
            back.title = tr("folders.back");
            back.sub = tr("desktop.title");
            back.icon = new FunIcon(FunIcon.Kind.BACK, Board.ICON);
            items.add(back);
        } else if (foldersChanged != null) {
            for (BuildFolders.Folder f : BuildFolders.list()) {
                Item it = new Item();
                it.folder = f;
                it.folderPos = folders.size();
                it.title = f.name;
                it.icon = new FunIcon(FunIcon.Kind.FOLDER, Board.ICON);
                folders.put(f.id, it);
                items.add(it);
            }
            if (LauncherPrefs.getBoolean(PREF_RECENT, true)) {
                recentBox = new Item();
                recentBox.recent = true;
                recentBox.title = tr("desktop.recent");
                recentBox.sub = tr("desktop.recentSub");
                recentBox.icon = new FunIcon(FunIcon.Kind.FOLDER, Board.ICON);
            }
            hiddenBox = new Item();
            hiddenBox.hiddenBox = true;
            hiddenBox.title = tr("desktop.hidden");
            hiddenBox.icon = new FunIcon(FunIcon.Kind.FOLDER, Board.ICON);
        }
        int shown = 0;
        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
        Set<String> pins = pins();
        List<Item> recents = new ArrayList<Item>();
        for (Instance i : model.localBuilds()) {
            boolean hid = foldersChanged != null && BuildFolders.hidden(i);
            if (hid && hiddenBox != null) {
                hiddenBox.minis.add(bigIcon(model.iconOf(i)));
                hiddenBox.loaderRank++;
            }
            if (hid != HIDDEN.equals(opened)) continue; // сховані лише в «Сховані», там лише вони
            Item it = itemOf(i, df, pins);
            if (!hid && it.last > 0) recents.add(it);
            if (RECENT.equals(opened)) continue; // додаються нижче, за часом
            BuildFolders.Folder f = foldersChanged == null || hid ? null : BuildFolders.folderOf(i);
            if (in != null ? f == null || !f.id.equals(in.id) : f != null) {
                Item box = f == null ? null : folders.get(f.id);
                if (box != null) {
                    box.minis.add(bigIcon(model.iconOf(i)));
                    box.loaderRank++; // скільки збірок у папці
                }
                if (in == null) shown++;
                continue;
            }
            shown++;
            items.add(it);
        }
        Collections.sort(recents, (x, y) -> Long.compare(y.last, x.last));
        if (recents.size() > RECENT_MAX) recents = new ArrayList<Item>(recents.subList(0, RECENT_MAX));
        if (RECENT.equals(opened)) {
            items.addAll(recents);
            shown = recents.size();
        } else if (recentBox != null && !recents.isEmpty()) {
            for (Item r : recents) recentBox.minis.add(r.icon);
            items.add(recentBox);
        }
        if (hiddenBox != null && hiddenBox.loaderRank > 0) {
            hiddenBox.sub = tr("desktop.count", hiddenBox.loaderRank);
            items.add(hiddenBox);
        }
        if (special && items.size() <= 1) { // «Нещодавні» чи «Сховані» спорожніли: назад на стіл
            opened = null;
            refresh();
            return;
        }
        for (Item it : folders.values()) it.sub = tr("desktop.count", it.loaderRank);
        sortItems();
        count.setText(tr("desktop.count", shown));
        fitHead();
        board.relayout();
        repaint(); // фон столу
    }

    private void sortItems() {
        if (RECENT.equals(opened)) { // «Нещодавні»: лише за часом запуску
            Collections.sort(items, (a, b) -> a.back != b.back ? (a.back ? -1 : 1) : Long.compare(b.last, a.last));
            return;
        }
        final Collator collator = Collator.getInstance(new Locale("uk", "UA"));
        collator.setStrength(Collator.SECONDARY);
        Comparator<Item> byName = (a, b) -> collator.compare(a.sortTitle, b.sortTitle);
        Comparator<Item> c;
        if ("loader".equals(sort)) {
            c = Comparator.<Item>comparingInt(a -> a.loaderRank).thenComparing(byName);
        } else if ("date".equals(sort)) {
            c = Comparator.<Item>comparingLong(a -> -a.added).thenComparing(byName);
        } else {
            c = byName;
        }
        Comparator<Item> builds = Comparator.<Item, Boolean>comparing(a -> !a.pinned).thenComparing(c); // із зірочкою першими
        Comparator<Item> plain = (a, b) -> a.folder != null && b.folder != null ? Integer.compare(a.folderPos, b.folderPos)
                : a.folder != null ? -1 : b.folder != null ? 1 : builds.compare(a, b);
        if (MINE.equals(sort) && foldersChanged != null) {
            BuildFolders.Folder in = opened == null ? null : BuildFolders.byId(opened);
            final List<String> order = in == null ? BuildFolders.order() : in.builds;
            final java.util.Map<Item, Integer> place = new java.util.IdentityHashMap<Item, Integer>();
            for (Item it : items) {
                int n = it.back ? -1 : order.indexOf(in == null ? it.orderKey() : BuildFolders.keyOf(it.instance));
                place.put(it, n < 0 && !it.back ? Integer.MAX_VALUE : n);
            }
            final Comparator<Item> rest = plain;
            plain = (a, b) -> {
                int n = Integer.compare(place.get(a), place.get(b));
                return n != 0 ? n : rest.compare(a, b);
            };
        }
        final Comparator<Item> all = plain;
        // 17.12.2026 (тест 1.46 (8), гаммер: «нехай "нещодавні" завжди буде першим, так зручніше»): «Нещодавні» перші,
        // далі зірочки, далі решта
        Collections.sort(items, (a, b) -> a.back != b.back ? (a.back ? -1 : 1) : a.recent != b.recent ? (a.recent ? -1 : 1)
                : a.pinned != b.pinned ? (a.pinned ? -1 : 1) // зірочки зверху, одразу після «Нещодавніх»
                : a.hiddenBox != b.hiddenBox ? (a.hiddenBox ? 1 : -1) // «Сховані» в самому кінці
                : a == b ? 0 : all.compare(a, b));
    }

    private static Set<String> pins() {
        Set<String> out = new LinkedHashSet<String>();
        for (String s : LauncherPrefs.getString(PREF_PINS, "").split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    /** Поставити чи зняти зірочку: зберегти, пересортувати. */
    private void togglePin(Item it) {
        Set<String> pins = pins();
        it.pinned = !it.pinned;
        if (it.pinned) pins.add(it.instance.getName());
        else pins.remove(it.instance.getName());
        LauncherPrefs.set(PREF_PINS, String.join("\n", pins));
        sortItems();
        board.relayout();
        if (foldersChanged != null) foldersChanged.run(); // зірочка піднімає збірку і в боковому меню
    }

    /** Дата створення теки збірки (мс), 0 якщо невідома. */
    private static long addedAt(Instance i) {
        File dir = i.getDir();
        if (dir == null || !dir.isDirectory()) return 0;
        try {
            BasicFileAttributes a = Files.readAttributes(dir.toPath(), BasicFileAttributes.class);
            long t = a.creationTime().toMillis();
            return t > 0 ? t : dir.lastModified();
        } catch (Exception e) {
            return dir.lastModified();
        }
    }

    /** Іконка 48 px: картинки перераховуються чітко (CrispIcon), намальовані іконки рядків масштабуються при малюванні. */
    private static Icon bigIcon(Icon small) {
        if (small instanceof CrispIcon) return ((CrispIcon) small).resized(Board.ICON, Board.ICON);
        if (small instanceof ImageIcon && ((ImageIcon) small).getImage() != null) {
            return new CrispIcon(((ImageIcon) small).getImage(), Board.ICON, Board.ICON);
        }
        return small;
    }

    /** Поле з плитками або рядками: усе малюється тут, без компонента на кожну збірку. */
    private final class Board extends JComponent implements Scrollable {
        /** ICON: розмір, з яким іконки готуються (найбільші плитки); малюються в розмірі плитки ({@link #ic}). */
        static final int ROW_H = 58, GAP = 10, ICON = 64, PLAY = 30, STAR = 22, GEAR = 22;
        /** 16.12.2026 (гаммер: «в папці трішки обрізаються картки ... зверху»): відступ над першим рядом, щоб рамку
         *  плитки зі згладжуванням на масштабі 125% не зрізав край поля прокрутки. */
        static final int PAD = 6;

        /** 16.12.2026: розмір плитки за вибором гравця (великі, звичайні, компактні). */
        int tw() {
            return "small".equals(tiles) ? 124 : "large".equals(tiles) ? 196 : 156;
        }

        int th() {
            return "small".equals(tiles) ? 118 : "large".equals(tiles) ? 178 : 140;
        }

        int ic() {
            return "small".equals(tiles) ? 36 : "large".equals(tiles) ? 64 : 48;
        }

        int top() {
            return "small".equals(tiles) ? 12 : "large".equals(tiles) ? 24 : 18;
        }

        /** Базові лінії назви, підпису і нотатки в плитці. */
        int titleY() {
            return top() + ic() + 26;
        }
        private int hover = -1;
        private boolean hoverPlay, hoverStar, hoverGear, hoverFriend;
        private int cols = 1;
        /** Перетягування: номер плитки, де зараз миша, і куди впаде: у плитку {@link #into} чи перед {@link #insert}. */
        private int held = -1, into = -1, insert = -1;
        private Point heldFrom, dragAt;
        private boolean dragging;

        private void drop() {
            held = into = insert = -1;
            heldFrom = dragAt = null;
            dragging = false;
        }

        private boolean onControl(int i, Point p) {
            return items.get(i).instance != null && (onStar(i, p) || onPlay(i, p) || settings != null && onGear(i, p) || friendOn(i) && onFriend(i, p));
        }

        private void aim(Point p) {
            into = insert = -1;
            int i = indexAt(p);
            if (i < 0) { // проміжок чи порожнє місце: найближча плитка
                double best = Double.MAX_VALUE;
                for (int k = 0; k < items.size(); k++) {
                    Rectangle r = bounds(k);
                    double dx = Math.max(0, Math.max(r.x - p.x, p.x - r.x - r.width)), dy = Math.max(0, Math.max(r.y - p.y, p.y - r.y - r.height));
                    double dist = dx * dx + dy * dy;
                    if (dist < best) {
                        best = dist;
                        i = k;
                    }
                }
            }
            if (i < 0 || i == held) return;
            Item it = items.get(i);
            if (it.back) {
                into = i;
                return;
            }
            if (it.recent || it.hiddenBox) return; // у ці плитки нічого не кладеться
            Rectangle r = bounds(i);
            double at = listMode ? (p.y - r.y) / (double) r.height : (p.x - r.x) / (double) r.width;
            if (items.get(held).instance != null && opened == null && at > 0.25 && at < 0.75) {
                into = i;
                return;
            }
            int n = at < 0.5 ? i : i + 1;
            int first = opened == null ? 0 : 1; // після «Назад»
            while (first < items.size() && items.get(first).recent) first++; // «Нещодавні» перші (17.12.2026)
            int rest = first;
            while (rest < items.size() && items.get(rest).pinned) rest++;
            // збірка з зірочкою лише серед зірочок, решта нижче
            n = items.get(held).pinned ? Math.max(first, Math.min(n, rest)) : Math.max(n, rest);
            if (!items.isEmpty() && items.get(items.size() - 1).hiddenBox) n = Math.min(n, items.size() - 1); // «Сховані» останні
            if (n != held && n != held + 1) insert = n;
        }

        private void finish() {
            final Item it = items.get(held);
            final Item to = into < 0 ? null : items.get(into);
            final int place = insert, from = held;
            drop();
            // 17.12.2026 (тест 1.46 (7), гаммер: після створення папки «мене перекидає на збірку, котру я перетягнув»):
            // натискання робило перетягнуту плитку вибраною для клавіатури, і Enter, що ще повторювався після вікна назви,
            // відкривав її. Після перетягування клавіатурного вибору немає, а Enter одразу після вікна не діє
            keySel = -1;
            repaint();
            if (to != null) {
                final String key = BuildFolders.keyOf(it.instance);
                if (to.back || to.folder != null) {
                    BuildFolders.put(key, to.back ? null : to.folder.id, null);
                    foldersChanged.run();
                    return;
                }
                SwingUtilities.invokeLater(() -> { // вікно з назвою не з обробника миші
                    String id = FolderMenu.create(DesktopPage.this, Arrays.asList(BuildFolders.keyOf(to.instance), key), null);
                    enterQuietUntil = System.currentTimeMillis() + 700;
                    if (id == null) return;
                    if (MINE.equals(sort)) { // папка на місці збірки, на яку кинули
                        List<String> order = new ArrayList<String>();
                        for (Item x : items) if (x != it && (x == to || x.orderKey() != null)) order.add(x == to ? "f:" + id : x.orderKey());
                        BuildFolders.setOrder(order);
                    }
                    foldersChanged.run();
                });
                return;
            }
            if (place < 0) return;
            List<Item> l = new ArrayList<Item>(items);
            l.remove(from);
            l.add(place > from ? place - 1 : place, it);
            List<String> keys = new ArrayList<String>();
            for (Item x : l) if (!x.back && !x.recent && !x.hiddenBox) keys.add(opened == null ? x.orderKey() : BuildFolders.keyOf(x.instance));
            if (opened == null) BuildFolders.setOrder(keys);
            else BuildFolders.setBuilds(opened, keys);
            useMine();
            foldersChanged.run();
        }

        /** 16.12.2026: плитка, вибрана стрілками (-1: ще жодної). */
        int keySel = -1;
        /** 17.12.2026: до цього часу Enter нічого не відкриває (щойно закрито вікно назви папки, клавіша ще повторюється). */
        long enterQuietUntil;

        /** Як клік по плитці: збірка відкривається, папка, «Нещодавні», «Сховані» і «Назад» теж. */
        private void activate(int i) {
            if (i < 0 || i >= items.size()) return;
            Item it = items.get(i);
            if (it.instance == null) {
                open(it.back ? null : it.recent ? RECENT : it.hiddenBox ? HIDDEN : it.folder.id);
                return;
            }
            open.accept(it.instance);
        }

        /** Стрілки, Home, End: вибрати іншу плитку (у сітці вгору і вниз на ряд). */
        private void moveKey(int dx, int dy, boolean edge) {
            int n = items.size();
            if (n == 0) return;
            int c = columns();
            int i = keySel < 0 || keySel >= n ? 0 : keySel;
            if (keySel >= 0 && keySel < n) {
                if (edge) i = dx < 0 ? 0 : n - 1;
                else if (listMode) i += dx + dy;
                else i += dx + dy * c;
            }
            i = Math.max(0, Math.min(n - 1, i));
            keySel = i;
            scrollRectToVisible(bounds(i));
            repaint();
        }

        private void keys() {
            InputMap im = getInputMap(JComponent.WHEN_FOCUSED);
            ActionMap am = getActionMap();
            Object[][] k = {
                    {"LEFT", -1, 0, false}, {"RIGHT", 1, 0, false}, {"UP", 0, -1, false}, {"DOWN", 0, 1, false},
                    {"KP_LEFT", -1, 0, false}, {"KP_RIGHT", 1, 0, false}, {"KP_UP", 0, -1, false}, {"KP_DOWN", 0, 1, false},
                    {"HOME", -1, 0, true}, {"END", 1, 0, true}};
            for (Object[] x : k) {
                final int dx = (Integer) x[1], dy = (Integer) x[2];
                final boolean edge = (Boolean) x[3];
                String name = "gummer.desk." + x[0];
                im.put(KeyStroke.getKeyStroke((String) x[0]), name);
                am.put(name, new AbstractAction() {
                    @Override
                    public void actionPerformed(java.awt.event.ActionEvent e) {
                        moveKey(dx, dy, edge);
                    }
                });
            }
            im.put(KeyStroke.getKeyStroke("ENTER"), "gummer.desk.open");
            am.put("gummer.desk.open", new AbstractAction() {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    if (System.currentTimeMillis() < enterQuietUntil) return;
                    if (keySel >= 0) activate(keySel);
                    else moveKey(0, 0, false);
                }
            });
            // з папки на стіл, як плитка «Назад»
            im.put(KeyStroke.getKeyStroke("BACK_SPACE"), "gummer.desk.back");
            am.put("gummer.desk.back", new AbstractAction() {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    if (opened != null) open(null);
                }
            });
            // 19.12.2026: від фокуса залежить лише рамка плитки, вибраної стрілками: перемалювати лише її (раніше весь стіл,
            // і на переході на «Робочий стіл» через це ще раз знімались картинки переходу)
            addFocusListener(new java.awt.event.FocusListener() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    repaintKeySel();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    repaintKeySel();
                }
            });
        }

        Board() {
            setOpaque(false);
            setFocusable(true);
            keys();
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    track(e.getPoint());
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = -1;
                    hoverPlay = false;
                    hoverStar = false;
                    hoverGear = false;
                    hoverFriend = false;
                    setToolTipText(null);
                    repaint();
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    drop();
                    requestFocusInWindow();
                    int at = indexAt(e.getPoint());
                    if (at >= 0) keySel = at;
                    popup(e);
                    if (foldersChanged == null || !SwingUtilities.isLeftMouseButton(e)) return;
                    int i = indexAt(e.getPoint());
                    if (i < 0 || items.get(i).back || items.get(i).recent || items.get(i).hiddenBox || onControl(i, e.getPoint())) return;
                    if (RECENT.equals(opened) || HIDDEN.equals(opened)) return; // там порядок свій, перетягувати нікуди
                    if (!query.isEmpty()) return; // 19.12.2026: у результатах пошуку не перетягуємо, порядок столу не міняється
                    held = i;
                    heldFrom = e.getPoint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (held < 0 || held >= items.size()) return;
                    if (!dragging && heldFrom.distance(e.getPoint()) < 8) return;
                    if (!dragging) {
                        dragging = true;
                        hover = -1;
                        setToolTipText(null);
                    }
                    dragAt = e.getPoint();
                    aim(dragAt);
                    scrollRectToVisible(new Rectangle(dragAt.x, dragAt.y - 24, 1, 48));
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (dragging && held < items.size()) {
                        finish();
                        return;
                    }
                    drop();
                    popup(e); // Windows показує меню на відпусканні, macOS і Linux на натисканні
                }

                private void popup(MouseEvent e) {
                    if (!e.isPopupTrigger() || menu == null) return;
                    // 16.12.2026 (знімок гаммера): підказка плитки лишалась висіти над меню
                    ToolTipManager.sharedInstance().setEnabled(false);
                    ToolTipManager.sharedInstance().setEnabled(true);
                    setToolTipText(null);
                    int i = indexAt(e.getPoint());
                    if (i < 0) {
                        emptyMenu(Board.this, e.getX(), e.getY());
                        return;
                    }
                    if (items.get(i).folder != null) FolderMenu.show(Board.this, e.getX(), e.getY(), items.get(i).folder, foldersChanged);
                    if (items.get(i).instance == null) return;
                    hover = i;
                    repaint();
                    menu.show(items.get(i).instance, Board.this, e.getX(), e.getY());
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    int i = indexAt(e.getPoint());
                    if (i < 0) return;
                    Instance inst = items.get(i).instance;
                    if (inst == null) {
                        activate(i);
                        return;
                    }
                    if (onStar(i, e.getPoint())) togglePin(items.get(i));
                    else if (onPlay(i, e.getPoint())) play.accept(inst);
                    else if (settings != null && onGear(i, e.getPoint())) settings.accept(inst);
                    else if (friendOn(i) && onFriend(i, e.getPoint())) friend.accept(inst);
                    else open.accept(inst);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            ToolTipManager.sharedInstance().registerComponent(this);
        }

        void relayout() {
            hover = -1;
            revalidate();
            repaint();
        }

        private int width() {
            Container parent = getParent();
            return parent instanceof JViewport ? parent.getWidth() : getWidth();
        }

        private int columns() {
            return listMode ? 1 : Math.max(1, (width() + GAP) / (tw() + GAP));
        }

        /** Плитки розтягуються, щоб ряд займав усю ширину (без порожньої смуги праворуч). */
        private int tileW() {
            int c = columns();
            return Math.max(tw(), (width() - GAP * (c - 1)) / c);
        }

        private void repaintKeySel() {
            if (keySel < 0 || keySel >= items.size()) return;
            Rectangle r = bounds(keySel);
            repaint(r.x - 4, r.y - 4, r.width + 8, r.height + 8);
        }

        Rectangle bounds(int i) {
            if (listMode) return new Rectangle(0, PAD + i * (ROW_H + GAP / 2), width(), ROW_H);
            int c = columns(), w = tileW();
            return new Rectangle((i % c) * (w + GAP), PAD + (i / c) * (th() + GAP), w, th());
        }

        private Rectangle playBounds(int i) {
            Rectangle r = bounds(i);
            if (listMode) return new Rectangle(r.x + r.width - PLAY - 14, r.y + (r.height - PLAY) / 2, PLAY, PLAY);
            return new Rectangle(r.x + r.width - PLAY - 8, r.y + 8, PLAY, PLAY);
        }

        /** Шестерня: у сітці під кнопкою ▶, у списку між ▶ і зірочкою. */
        private Rectangle gearBounds(int i) {
            Rectangle r = bounds(i);
            if (listMode) return new Rectangle(r.x + r.width - PLAY - 14 - GEAR - 12, r.y + (r.height - GEAR) / 2, GEAR, GEAR);
            Rectangle pb = playBounds(i);
            return new Rectangle(pb.x + (PLAY - GEAR) / 2, pb.y + PLAY + 8, GEAR, GEAR);
        }

        boolean onGear(int i, Point p) {
            Rectangle b = gearBounds(i);
            b.grow(3, 3);
            return b.contains(p);
        }

        /** «Гра з другом»: у сітці під шестернею, у списку між шестернею і зірочкою. */
        private Rectangle friendBounds(int i) {
            Rectangle r = bounds(i);
            if (listMode) return new Rectangle(r.x + r.width - PLAY - 14 - GEAR - 12 - GEAR - 12, r.y + (r.height - GEAR) / 2, GEAR, GEAR);
            Rectangle gb = gearBounds(i);
            return new Rectangle(gb.x, gb.y + GEAR + 8, GEAR, GEAR);
        }

        boolean friendOn(int i) {
            return friend != null && i >= 0 && i < items.size() && items.get(i).friendOk;
        }

        boolean onFriend(int i, Point p) {
            Rectangle b = friendBounds(i);
            b.grow(3, 3);
            return b.contains(p);
        }

        /** Зірочка: у сітці лівий верхній кут, у списку перед іконкою «Гра з другом». */
        private Rectangle starBounds(int i) {
            Rectangle r = bounds(i);
            if (listMode) return new Rectangle(r.x + r.width - PLAY - 14 - GEAR - 12 - GEAR - 12 - STAR - 12, r.y + (r.height - STAR) / 2, STAR, STAR);
            return new Rectangle(r.x + 10, r.y + 10, STAR, STAR);
        }

        boolean onStar(int i, Point p) {
            Rectangle b = starBounds(i);
            b.grow(3, 3); // трохи більша зона кліку, ніж сама зірочка
            return b.contains(p);
        }

        int indexAt(Point p) {
            for (int i = 0; i < items.size(); i++) {
                if (bounds(i).contains(p)) return i;
            }
            return -1;
        }

        boolean onPlay(int i, Point p) {
            return playBounds(i).contains(p);
        }

        private void track(Point p) {
            int i = indexAt(p);
            // 20.12.2026 (гаммер: «замість пальця стрілка у вільних місцях»): палець лише над плиткою чи папкою
            Cursor want = Cursor.getPredefinedCursor(i >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR);
            if (getCursor() != want) setCursor(want);
            boolean real = i >= 0 && items.get(i).instance != null;
            boolean pl = real && onPlay(i, p);
            boolean st = real && onStar(i, p);
            boolean gr = real && !pl && !st && settings != null && onGear(i, p);
            boolean fr = i >= 0 && !pl && !st && !gr && friendOn(i) && onFriend(i, p);
            if (i != hover || pl != hoverPlay || st != hoverStar || gr != hoverGear || fr != hoverFriend
                    || i >= 0 && getToolTipText() == null) { // після меню підказка повертається, щойно миша рушить
                hover = i;
                hoverPlay = pl;
                hoverStar = st;
                hoverGear = gr;
                hoverFriend = fr;
                setToolTipText(i < 0 ? null : pl ? tr("desktop.play") : gr ? tr("desktop.settings") : fr ? tr("desktop.friend")
                        : st ? tr(items.get(i).pinned ? "desktop.unpin" : "desktop.pin")
                        : items.get(i).title + " · " + items.get(i).sub
                        + (items.get(i).note.isEmpty() ? "" : " · " + items.get(i).note)
                        + (items.get(i).date.isEmpty() ? "" : " · " + tr("desktop.added", items.get(i).date)));
                repaint();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            int n = items.size();
            if (n == 0) return new Dimension(10, 10);
            if (listMode) return new Dimension(10, PAD + n * (ROW_H + GAP / 2));
            int c = columns();
            int rows = (n + c - 1) / c;
            return new Dimension(10, PAD + rows * (th() + GAP));
        }

        @Override
        protected void paintComponent(Graphics g) {
            LookTheme.Palette p = LookTheme.palette();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            com.gummer.launcher.look.TextAA.apply(g2);
            Rectangle clip = g2.getClipBounds();
            Font base = UIManager.getFont("Label.font");
            Font titleFont = Fonts.derive(base, Font.BOLD, 13.5f);
            Font subFont = Fonts.derive(base, Font.PLAIN, 12f);
            Font noteFont = Fonts.derive(base, Font.ITALIC, 11.5f);
            int arc = Math.min(18, p.radius * 2);
            for (int i = 0; i < items.size(); i++) {
                Rectangle r = bounds(i);
                if (clip != null && !clip.intersects(r)) continue;
                Item it = items.get(i);
                boolean hov = i == hover && !dragging;
                Color fill = p.glass() ? glassFill(hov) : hov ? p.surface2 : p.surface;
                com.gummer.launcher.look.Edge.pill(g2, r.x, r.y, r.width, r.height, arc, fill, p.glass() ? new Color(255, 255, 255, hov ? 60 : 30) : p.line);
                if (i == keySel && isFocusOwner()) { // 16.12.2026: плитка, вибрана стрілками
                    com.gummer.launcher.look.Edge.pill(g2, r.x, r.y, r.width, r.height, arc, null, p.accent, 2.0);
                }
                if (listMode) {
                    paintAny(g2, it, r.x + 12, r.y + (r.height - 36) / 2, 36);
                    // 26.11.2026: мод для гри з другом уже стоїть
                    if (it.instance != null && com.gummer.launcher.manage.FriendReady.of(it.instance)) com.gummer.launcher.manage.FriendReady.paintBadge(g2, r.x + 12, r.y + (r.height - 36) / 2, 36, 36);
                    int tx = r.x + 60;
                    int dateW = 0;
                    if (!it.date.isEmpty()) {
                        g2.setFont(subFont);
                        dateW = g2.getFontMetrics().stringWidth(it.date);
                        g2.setColor(p.text3);
                        g2.drawString(it.date, r.x + r.width - PLAY - 30 - GEAR - 12 - GEAR - 12 - STAR - 14 - dateW, r.y + r.height / 2 + 4);
                    }
                    int maxW = r.width - (tx - r.x) - PLAY - 50 - GEAR - 12 - GEAR - 12 - STAR - 14 - dateW;
                    g2.setFont(titleFont);
                    g2.setColor(p.text);
                    g2.drawString(fit(g2, it.title, maxW), tx, r.y + 24);
                    g2.setFont(subFont);
                    g2.setColor(p.text3);
                    String sub = fit(g2, it.sub, maxW);
                    g2.drawString(sub, tx, r.y + 42);
                    if (!it.note.isEmpty()) { // 16.12.2026: нотатка після підпису, кольором акценту
                        int sw = g2.getFontMetrics().stringWidth(sub + "  ·  ");
                        g2.setFont(noteFont);
                        g2.setColor(p.accent);
                        g2.drawString(fit(g2, it.note, maxW - sw), tx + sw, r.y + 42);
                    }
                } else {
                    int ic = ic(), iy = r.y + top();
                    paintAny(g2, it, r.x + (r.width - ic) / 2, iy, ic);
                    if (it.instance != null && com.gummer.launcher.manage.FriendReady.of(it.instance)) com.gummer.launcher.manage.FriendReady.paintBadge(g2, r.x + (r.width - ic) / 2, iy, ic, ic);
                    int maxW = r.width - 20;
                    // під мишею іконка «Гра з другом» стоїть праворуч на рівні назви: назва вужча, щоб не налазила
                    if (hov && friendOn(i)) maxW = Math.min(maxW, 2 * (friendBounds(i).x - 6 - (r.x + r.width / 2)));
                    g2.setFont(titleFont);
                    g2.setColor(p.text);
                    String t = fit(g2, it.title, maxW);
                    g2.drawString(t, r.x + (r.width - g2.getFontMetrics().stringWidth(t)) / 2, r.y + titleY());
                    g2.setFont(subFont);
                    g2.setColor(p.text3);
                    String s = fit(g2, it.sub, maxW);
                    g2.drawString(s, r.x + (r.width - g2.getFontMetrics().stringWidth(s)) / 2, r.y + titleY() + 20);
                    if (!it.note.isEmpty()) { // 16.12.2026: нотатка третім рядком, кольором акценту
                        g2.setFont(noteFont);
                        g2.setColor(p.accent);
                        String n = fit(g2, it.note, maxW);
                        g2.drawString(n, r.x + (r.width - g2.getFontMetrics().stringWidth(n)) / 2, r.y + titleY() + 37);
                    }
                }
                if (dragging && i == held) { // те, що тягнуть, блідне на своєму місці
                    g2.setColor(new Color(0, 0, 0, 120));
                    g2.fillRoundRect(r.x, r.y, r.width, r.height, arc, arc);
                }
                if (dragging && i == into) {
                    com.gummer.launcher.look.Edge.pill(g2, r.x, r.y, r.width, r.height, arc, null, p.accent, 2.5);
                }
                if (it.instance == null) continue;
                if (hov || listMode) paintPlay(g2, p, playBounds(i), hov && hoverPlay, hov);
                if (it.pinned || hov) paintStar(g2, p, starBounds(i), it.pinned, hov && hoverStar);
                if (hov && settings != null) paintGear(g2, p, gearBounds(i), hoverGear);
                if (hov && friendOn(i)) paintFriend(g2, p, friendBounds(i), hoverFriend);
            }
            if (dragging && dragAt != null && held < items.size()) {
                if (insert >= 0) {
                    boolean end = insert >= items.size() || !listMode && insert > 0 && insert % columns() == 0 && indexAt(dragAt) == insert - 1;
                    Rectangle r = bounds(end ? insert - 1 : insert);
                    g2.setColor(p.accent);
                    if (listMode) g2.fillRoundRect(r.x, Math.max(0, end ? r.y + r.height + 1 : r.y - 4), r.width, 3, 3, 3);
                    else g2.fillRoundRect(Math.max(0, Math.min(end ? r.x + r.width + GAP / 2 - 2 : r.x - GAP / 2 - 2, getWidth() - 4)), r.y, 4, r.height, 4, 4);
                }
                Item it = items.get(held);
                FolderMenu.ghost(g2, this, dragAt, it.icon, it.title);
            }
            g2.dispose();
        }

        private void paintPlay(Graphics2D g2, LookTheme.Palette p, Rectangle b, boolean hot, boolean rowHover) {
            Color c = hot ? p.accentHover : rowHover ? p.accent : new Color(p.accent.getRed(), p.accent.getGreen(), p.accent.getBlue(), 120);
            g2.setColor(c);
            g2.fill(new Ellipse2D.Double(b.x, b.y, b.width, b.height));
            g2.setColor(p.onAccent);
            int cx = b.x + b.width / 2 + 1, cy = b.y + b.height / 2;
            Polygon tri = new Polygon(new int[]{cx - 5, cx - 5, cx + 6}, new int[]{cy - 7, cy + 7, cy}, 3);
            g2.fill(tri);
        }

        /** Шестерня (лише під мишею): контур кольору тексту, під самою мишею кольору акценту. */
        private void paintGear(Graphics2D g2, LookTheme.Palette p, Rectangle b, boolean hot) {
            double cx = b.getCenterX(), cy = b.getCenterY();
            double ro = b.width / 2.0, rb = ro * 0.74, rh = ro * 0.32; // зуби, тіло, отвір
            int teeth = 8;
            java.awt.geom.Path2D.Double gear = new java.awt.geom.Path2D.Double();
            for (int k = 0; k < teeth; k++) {
                double a0 = k * 2 * Math.PI / teeth;
                double step = 2 * Math.PI / teeth;
                // зуб: два кути на зовнішньому колі, западина на колі тіла
                double[] ang = {a0 - step * 0.30, a0 - step * 0.18, a0 + step * 0.18, a0 + step * 0.30};
                double[] rad = {rb, ro, ro, rb};
                for (int j = 0; j < 4; j++) {
                    double x = cx + rad[j] * Math.cos(ang[j]), y = cy + rad[j] * Math.sin(ang[j]);
                    if (k == 0 && j == 0) gear.moveTo(x, y);
                    else gear.lineTo(x, y);
                }
            }
            gear.closePath();
            java.awt.geom.Area shape = new java.awt.geom.Area(gear);
            shape.subtract(new java.awt.geom.Area(new Ellipse2D.Double(cx - rh, cy - rh, rh * 2, rh * 2)));
            Color base = hot ? p.accent : new Color(p.text.getRed(), p.text.getGreen(), p.text.getBlue(), 215);
            if (hot) {
                g2.setColor(new Color(p.accent.getRed(), p.accent.getGreen(), p.accent.getBlue(), 45));
                g2.fill(new Ellipse2D.Double(b.x - 4, b.y - 4, b.width + 8, b.height + 8));
            }
            g2.setColor(base);
            g2.fill(shape);
        }

        /** Дві людини (лише під мишею): кольору тексту, під самою мишею кольору акценту з ореолом, як шестерня. */
        private void paintFriend(Graphics2D g2, LookTheme.Palette p, Rectangle b, boolean hot) {
            if (hot) {
                g2.setColor(new Color(p.accent.getRed(), p.accent.getGreen(), p.accent.getBlue(), 45));
                g2.fill(new Ellipse2D.Double(b.x - 4, b.y - 4, b.width + 8, b.height + 8));
            }
            Color c = hot ? p.accent : new Color(p.text.getRed(), p.text.getGreen(), p.text.getBlue(), 215);
            FriendPromo.paintPeople(g2, b.x, b.y + 1, b.width, c);
        }

        /** Зірочка: із зірочкою жовта заповнена, без неї контур (видно під мишею). */
        private void paintStar(Graphics2D g2, LookTheme.Palette p, Rectangle b, boolean on, boolean hot) {
            double cx = b.getCenterX(), cy = b.getCenterY() + 0.5, ro = b.width / 2.0, ri = ro * 0.45;
            java.awt.geom.Path2D.Double star = new java.awt.geom.Path2D.Double();
            for (int k = 0; k < 10; k++) {
                double a = -Math.PI / 2 + k * Math.PI / 5, rr = k % 2 == 0 ? ro : ri;
                if (k == 0) star.moveTo(cx + rr * Math.cos(a), cy + rr * Math.sin(a));
                else star.lineTo(cx + rr * Math.cos(a), cy + rr * Math.sin(a));
            }
            star.closePath();
            Color gold = new Color(0xF5, 0xC5, 0x42);
            if (on) {
                g2.setColor(hot ? gold.brighter() : gold);
                g2.fill(star);
            } else {
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(hot ? gold : new Color(p.text3.getRed(), p.text3.getGreen(), p.text3.getBlue(), 200));
                g2.draw(star);
            }
        }

        /**
         * Іконка збірки; папка з збірками: до чотирьох іконок у рамці, як на телефоні. 16.12.2026: рамка кольору папки,
         * значок папки замість іконок, «Нещодавні» в рамці кольору акценту, «Сховані» бліді.
         */
        private void paintAny(Graphics2D g2, Item it, int x, int y, int size) {
            boolean box = it.folder != null || it.recent || it.hiddenBox;
            Color c = it.folder != null ? FolderMenu.colorOf(it.folder) : it.recent ? LookTheme.palette().accent : null;
            Icon own = it.folder != null ? FolderMenu.iconOf(it.folder, size) : null;
            if (!box || own == null && it.minis.isEmpty() && c == null) {
                paintIcon(g2, it.icon, x, y, size);
                return;
            }
            com.gummer.launcher.look.Edge.pill(g2, x - 3, y - 3, size + 6, size + 6, 14,
                    c != null ? new Color(c.getRed(), c.getGreen(), c.getBlue(), 70) : new Color(255, 255, 255, 34),
                    c != null ? new Color(c.getRed(), c.getGreen(), c.getBlue(), 210) : new Color(255, 255, 255, 70));
            if (own != null || it.minis.isEmpty()) {
                int s = size * 3 / 4;
                paintIcon(g2, own != null ? own : it.icon, x + (size - s) / 2, y + (size - s) / 2, s);
                return;
            }
            Composite was = g2.getComposite();
            if (it.hiddenBox) g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
            int s = (size - 4) / 2;
            for (int k = 0; k < Math.min(4, it.minis.size()); k++) paintIcon(g2, it.minis.get(k), x + (k % 2) * (s + 4), y + (k / 2) * (s + 4), s);
            g2.setComposite(was);
        }

        /**
         * 16.12.2026 (гаммер: «мало фпс», особливо з меню над папкою з кількома збірками): картинка іншого розміру
         * готується один раз і береться з кешу, а не масштабується бікубічно на кожен кадр (міні-іконки в папці,
         * плитки іншого розміру).
         */
        private final java.util.Map<Icon, Icon[]> sized = new java.util.WeakHashMap<Icon, Icon[]>();

        private void paintIcon(Graphics2D g2, Icon icon, int x, int y, int size) {
            if (icon == null) return;
            if (icon instanceof CrispIcon && icon.getIconWidth() != size && size > 0 && size <= 128) {
                Icon[] l = sized.computeIfAbsent(icon, k -> new Icon[129]);
                if (l[size] == null) l[size] = ((CrispIcon) icon).resized(size, size);
                icon = l[size];
            }
            if (icon.getIconWidth() == size) {
                icon.paintIcon(this, g2, x, y);
                return;
            }
            Graphics2D gi = (Graphics2D) g2.create();
            gi.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double s = size / (double) Math.max(1, icon.getIconWidth());
            gi.translate(x, y);
            gi.scale(s, s);
            icon.paintIcon(this, gi, 0, 0);
            gi.dispose();
        }

        private String fit(Graphics2D g2, String s, int maxW) {
            if (s == null) return "";
            FontMetrics fm = g2.getFontMetrics();
            if (fm.stringWidth(s) <= maxW) return s;
            String dots = "…";
            int end = s.length();
            while (end > 0 && fm.stringWidth(s.substring(0, end) + dots) > maxW) end--;
            return s.substring(0, end).trim() + dots;
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(24, visibleRect.height - 40);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            // 20.12.2026 (гаммер: «ПКМ по робочому столу спрацьовує лише в прямокутнику зі збірками, нижче не працює»):
            // плиток менше, ніж на висоту вікна: стіл тягнеться до низу видимої частини, щоб порожнє місце під плитками
            // теж було столом (права кнопка, клік поза плитками)
            Container p = getParent();
            return p instanceof JViewport && getPreferredSize().height < p.getHeight();
        }
    }
}
