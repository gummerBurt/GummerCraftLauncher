/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.popup.Notification;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import static com.gummer.launcher.popup.ShowNotification.showNotification;
import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 17.11.2026: вікно «Керування збіркою» (кнопка «Збірка» біля «Грати» у всіх трьох виглядах і пункт меню збірки).
 * Одне спільне вікно в стилі поточного вигляду ({@link LookTheme}), щоб не множити код у трьох копіях головного вікна.
 * Розділи: Загальне (назва, копія, теки, Java і пам'ять), Продуктивність (FPS: пресети і відеокарта, 24.11.2026), Імпорт/Експорт (19.11.2026: файл збірки .mrpack чи .zip,
 * імпорт з інших лаунчерів), Моди (вкл/викл, необов'язкові моди модпаку), Ресурспаки, Шейдери, Світи, Скріншоти. Файли можна перетягнути у вікно: вони копіюються в теку відкритого розділу.
 */
public class InstanceManageDialog extends com.gummer.launcher.look.SizedDialog {

    public static final int GENERAL = 0, MODS = 1, RESOURCEPACKS = 2, SHADERS = 3, WORLDS = 4, SCREENSHOTS = 5;
    /** 19.11.2026 (власник: «Збірка - під загальне зроби вкладку "Імпорт/Експорт" і туди перенеси все з
     *  імпортом/експортом»): номер новий, а в меню вона одразу під «Загальне» ({@link #NAV_ORDER}). */
    public static final int IMPEX = 6;
    /** 24.11.2026 (власник: «виведи "Продуктивність (FPS)" окремо, між "Загальне" та "Імпорт/Експорт"»): пресети FPS і
     *  вибір відеокарти, раніше в «Загальне». */
    public static final int PERF = 7;
    /** 16.12.2026 (гаммер: «Загальне стало надто довгим. Давай придумаємо куди розкидати загальне по категоріях»): версія
     *  Minecraft, модлоадера і модпака, повернення попередніх. У «Загальному» лишились Помічник, назва, пам'ять і теки. */
    public static final int VERSIONS = 8;
    /** 22.12.2026 (гаммер: «додай в "керування збіркою" між шейдерами і світами розділ "Схематика"»): {@link SchemPage}. */
    public static final int SCHEMS = 9;
    private static final int LAST = SCHEMS;
    /** Порядок розділів у меню зліва. */
    private static final int[] NAV_ORDER = {GENERAL, VERSIONS, PERF, IMPEX, MODS, RESOURCEPACKS, SHADERS, SCHEMS, WORLDS, SCREENSHOTS};
    /**
     * 14.12.2026 (гаммер: «вивести функціонал з "налаштування збірки" в окрему кнопку та вікно (але з налаштування
     * збірки не забирати - лише здублювати в тому ж стилі, що зараз ти зробив для раста)»): {@link #open} з цією
     * «сторінкою» відкриває окреме вікно «Моди»: ті самі сторінки «Моди», «Шейдери», «Ресурспаки» (встановлене, пошук
     * Modrinth і CurseForge), але з шапкою і вкладками-таблетками, як у вікні модів «Vanilla (Rust)».
     */
    public static final int MODS_WINDOW = 100;
    /** 25.12.2026: «Моди» одразу на вкладці «Знайти моди» (майстер нової збірки, «Додати ще моди»). */
    public static final int FIND_MODS = 90;

    /** Окреме вікно «Моди»: {@link #MODS_WINDOW} сама (вкладка «Моди») чи з номером вкладки (MODS_WINDOW + SHADERS). */
    static boolean isModsWindow(int page) {
        return page >= MODS_WINDOW;
    }

    private static int tabOf(int page) {
        return page == MODS_WINDOW || page == FIND_MODS ? MODS : isModsWindow(page) ? page - MODS_WINDOW : page;
    }

    /**
     * Чи є в збірки окреме вікно «Моди»: «Vanilla (Rust)» (каталог Horizon) і збірки з модами Java (не Vanilla і не
     * StalDayZ, де набір модів лише наш).
     */
    public static boolean hasModsWindow(Instance i) {
        if (i == null) return false;
        if (i.isHorizon()) return true;
        return !i.isVanillaLike() && !InstanceMods.packModsLocked(i);
    }

    /** Розділи окремого вікна «Моди», порядок як у вікні Horizon. */
    private static final int[] MODS_ORDER = {MODS, SHADERS, RESOURCEPACKS, SCHEMS};

    /** Що вікно просить у головного вікна (воно в трьох варіантах). */
    public interface Host {
        /** Назва чи моди змінились: перечитати список збірок, лишивши вибір. */
        void instanceChanged();

        /** Зроблено копію з такою назвою теки: вибрати її. */
        void copyCreated(String name);

        /** Видалити збірку (з підтвердженням головного вікна). */
        void deleteInstance(Instance instance);

        /** 17.11.2026: змінилась своя іконка чи фон копії: перечитати список і перемалювати фон. */
        default void artChanged() {
            instanceChanged();
        }

        /** 16.12.2026: стандартна іконка збірки, як у списку (плитка «Іконка»). */
        default Icon iconOf(Instance instance) {
            return null;
        }

        /** 17.11.2026: запустити збірку одразу в цей світ (сторінка «Світи»). */
        default void playWorld(Instance instance, String world) {
        }

        /** 17.11.2026: модпак оновлено чи повернуто: доставити гру і завантажувач, перечитати список. */
        default void buildUpdated(Instance instance) {
            instanceChanged();
        }

        /**
         * 05.12.2026: відкрити «Додати +» на сторінці Modrinth чи CurseForge з цим модом (вкладка «Моди», картка мода і
         * його меню «Встановити»). false, якщо головне вікно цього не вміє.
         */
        default boolean openModPage(com.gummer.launcher.manage.ModrinthBrowse.Hit hit, boolean curse) {
            return false;
        }

        /** 23.12.2026: «Додати +», CurseForge, вкладка «Мапи»; ця збірка перша в меню «Встановити». */
        default boolean openMaps(Instance instance) {
            return false;
        }
    }

    private final Launcher launcher;
    private final Instance instance;
    private final Host host;
    private final LookTheme.Palette pal = LookTheme.palette();
    private final CardLayout pages = new CardLayout();
    /**
     * 24.11.2026 (власник: «інтерфейс лаунчера має "літати"»): розмір вікна задано явно ({@link LookTheme#fitToScreen}),
     * тож бажаний розмір області розділів ні на що не впливає. А {@link CardLayout} рахував його як найбільший з УСІХ
     * збудованих розділів, тобто кожна зміна в будь-якому розділі (навіть схованому) заново міряла весь список модів.
     * На збірці зі 196 модами позначки «клієнт/сервер», що доходять у фоні, вішали вікно на 0,3-0,7 с, навіть коли
     * гравець уже перейшов на «Ресурспаки». Тепер область розділів просто займає все місце, яке їй дають.
     */
    private final JPanel pageHost = new JPanel(pages) {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, 100);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, 0);
        }
    };
    private final JLabel headTitle = new JLabel();
    private int current;
    private boolean changed;

    private final JPanel modsList = column();
    private final JPanel optionalList = column();
    private JPanel optionalCard;
    private final JPanel packsList = column();
    private final JPanel shadersList = column();
    private final JPanel schemsList = column();
    private SchemPage.ModCard schemMod;
    private final JPanel worldsList = column();
    private final JPanel shotsGrid = new JPanel(Mig.of("insets 0, wrap 3, gap 10 10", "[grow,fill][grow,fill][grow,fill]", ""));
    private SwingWorker<?, ?> shotsLoader;

    /** Окреме вікно «Моди» ({@link #MODS_WINDOW}) замість повного «Налаштування збірки». */
    private final boolean modsOnly;
    private final List<JToggleButton> pills = new ArrayList<JToggleButton>();

    public InstanceManageDialog(Window owner, Launcher launcher, Instance instance, Host host) {
        this(owner, launcher, instance, host, false);
    }

    private InstanceManageDialog(Window owner, Launcher launcher, Instance instance, Host host, boolean modsOnly) {
        super(owner);
        this.launcher = launcher;
        this.instance = instance;
        this.host = host;
        this.modsOnly = modsOnly;
        // 14.12.2026 (гаммер: «назва вікна: Моди, шейдери та ресурспаки для "назва збірки"»)
        setTitle(modsOnly ? tr("mmods.title", instance.getTitle()) : tr("manage.title"));
        setModalityType(DEFAULT_MODALITY_TYPE);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        build();
        // 14.12.2026 (гаммер про вікно «Моди»: «зроби ось такої величини, щоб набори модів і кнопка "видалити моди
        // мультиплеєра" були видні одразу та зникла кнопка скролу»): окреме вікно вище, 820 x 780 (на малому екрані менше;
        // 720 було мало для сторінки «Продуктивність (ФПС)» у Quilt, гаммер: «видно полоску скролу»; потім 820 x 780 вийшло
        // завеликим, гаммер: «зроби трохи меншим, тепер воно завелике і без контенту», за його знімком 800 x 700)
        // 22.12.2026 (гаммер: «Вікно керування збіркою та налаштування лаунчера зроби по замовчуванню більшим, десь як вікно
        // "моди"»): «Керування» тієї ж величини (було 798 x 580)
        Dimension size = LookTheme.fitToScreen(this, 800, 700, 600, 420);
        setSize(size);
        setMinimumSize(new Dimension(Math.min(600, size.width), Math.min(420, size.height)));
        setResizable(true);
        LookUi.decorate(this, owner);
        LookUi.center(this, owner);
    }

    /** Відкрити на розділі page; після закриття, якщо щось змінилось, головне вікно перечитує список. */
    public static void open(Window owner, Launcher launcher, Instance instance, int page, Host host) {
        if (instance == null) return;
        InstanceManageDialog d = new InstanceManageDialog(owner, launcher, instance, host, isModsWindow(page));
        d.select(tabOf(page));
        if (page == FIND_MODS && d.subTabs[MODS] != null) d.subTabs[MODS].select(d.subTabs[MODS].findIndex);
        d.setVisible(true);
        if (d.changed && host != null) host.instanceChanged();
    }

    /**
     * 16.12.2026: немодальне «Керування» для {@link ManageFollow} (клік по іншій збірці відкриває його для неї). at: де
     * стояло попереднє вікно, null: по центру. Після закриття, якщо щось змінилось, головне вікно перечитує список.
     */
    static InstanceManageDialog openModeless(Window owner, Launcher launcher, Instance instance, int page, final Host host, Rectangle at) {
        final InstanceManageDialog d = new InstanceManageDialog(owner, launcher, instance, host, isModsWindow(page));
        d.setModalityType(ModalityType.MODELESS);
        d.select(tabOf(page));
        if (page == FIND_MODS && d.subTabs[MODS] != null) d.subTabs[MODS].select(d.subTabs[MODS].findIndex);
        if (at != null) d.setBounds(at);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (d.changed && host != null) host.instanceChanged();
            }
        });
        d.setVisible(true);
        return d;
    }

    /** 29.12.2026: вікно вже відкрите: перейти на розділ. */
    void go(int page) {
        select(tabOf(page));
    }

    /** Збірка цього вікна. */
    Instance instance() {
        return instance;
    }

    /** Розділ, відкритий зараз (у вікні «Моди» це MODS_WINDOW + вкладка). */
    int currentPage() {
        return modsOnly ? MODS_WINDOW + current : current;
    }

    /**
     * 06.12.2026 (гаммер: «ФПС дропатись не має, а все підвантажуватись має або наперед»): перше за сеанс відкриття
     * «Моди» тримало потік інтерфейсу ~0,3-0,4 с (Java вперше вантажить і компілює класи вікна: побудова 180 мс,
     * розкладка 86 мс, малювання 40 мс), наступні ~0,1 с. Через кілька секунд після старту, у тиші (1,5 с без миші і
     * клавіш), вікно однієї збірки з модами будується невидимим, розкладається і малюється в картинку, потім
     * викидається. Кроки окремими подіями, кожен лише в тиші, тож гравцеві, що саме клацає, це не заважає.
     */
    public static void prewarm(final Window owner, final Launcher launcher) {
        final long started = System.currentTimeMillis();
        final InstanceManageDialog[] d = new InstanceManageDialog[1];
        final int[] step = {0};
        final Timer t = new Timer(500, null);
        t.setInitialDelay(5000);
        t.addActionListener(e -> {
            if (com.gummer.launcher.look.PackPrewarm.idleMs() < 1500 && System.currentTimeMillis() - started < 120_000) return;
            if (owner == null || !owner.isShowing() || System.currentTimeMillis() - started > 180_000) {
                t.stop();
                if (d[0] != null) d[0].dispose();
                return;
            }
            long t0 = System.nanoTime();
            try {
                switch (step[0]++) {
                    case 0: {
                        Instance pick = null;
                        com.skcraft.launcher.InstanceList list = launcher.getInstances();
                        for (int i = 0; i < list.size() && pick == null; i++) {
                            Instance x = list.get(i);
                            if (x.isInstalled() && x.isLocal() && !x.isVanillaLike() && !InstanceMods.packModsLocked(x)
                                    && x.getContentDir() != null && InstanceMods.modsDir(x).isDirectory()) pick = x;
                        }
                        if (pick == null) {
                            t.stop();
                            return;
                        }
                        d[0] = new InstanceManageDialog(owner, launcher, pick, null);
                        break;
                    }
                    case 1:
                        d[0].ensurePage(MODS);
                        break;
                    case 2:
                        d[0].pages.show(d[0].pageHost, String.valueOf(MODS));
                        d[0].getContentPane().validate();
                        break;
                    case 3: {
                        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(Math.max(1, d[0].getWidth()),
                                Math.max(1, d[0].getHeight()), java.awt.image.BufferedImage.TYPE_INT_ARGB);
                        Graphics g = img.getGraphics();
                        try {
                            d[0].getContentPane().paint(g);
                        } finally {
                            g.dispose();
                        }
                        break;
                    }
                    default:
                        t.stop();
                        d[0].dispose();
                        d[0] = null;
                        return;
                }
                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Manage window prewarm step "
                        + (step[0] - 1) + " in " + (System.nanoTime() - t0) / 1000000 + " ms");
            } catch (Throwable ex) {
                t.stop();
                if (d[0] != null) d[0].dispose();
                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.FINE, "Manage window prewarm failed", ex);
            }
        });
        t.start();
    }

    // ------------------------------------------------------------------ каркас

    private LookUi.Nav nav;

    private void build() {
        pageHost.setOpaque(false);
        // 17.11.2026: сторінка будується, лише коли її вперше відкривають (ensurePage); раніше вікно при кожному
        // відкритті будувало всі шість, хоча показує одну
        for (int i = GENERAL; i <= LAST; i++) {
            JPanel holder = new JPanel(new BorderLayout());
            holder.setOpaque(false);
            pageHolders[i] = holder;
            pageHost.add(holder, String.valueOf(i));
        }

        // 17.11.2026: StalDayZ закритий: набір модів лише наш, сторонні ресурспаки заборонені, одиночної гри немає,
        // тож розділів «Моди», «Ресурспаки», «Світи» в ньому немає (сторінки зібрано, але в меню їх не видно)
        String[] all = {tr("manage.nav.general"), tr("manage.nav.mods"), tr("manage.nav.packs"),
                tr("manage.nav.shaders"), tr("manage.nav.worlds"), tr("manage.nav.screenshots"), tr("manage.nav.impex"), tr("manage.nav.perf"), tr("manage.nav.versions"), tr("manage.nav.schems")};
        navPages.clear();
        for (int i : modsOnly ? MODS_ORDER : NAV_ORDER) {
            if (closedPack() && (i == MODS || i == RESOURCEPACKS || i == WORLDS)) continue;
            if (i == SCHEMS && !com.gummer.launcher.schem.SchemInstall.works(instance)) continue; // мода для схематик під цю гру немає
            if (i == VERSIONS && versionCards().isEmpty()) continue; // збірки серверів, ще не встановлена версія
            // 17.11.2026: Vanilla шейдерів не вміє взагалі, а ресурспаки в грі лише з 1.6 (rd-132211, альфа, бета їх не мають)
            if (instance.isVanillaLike() && (i == SHADERS || i == RESOURCEPACKS && !vanillaHasResourcePacks())) continue;
            navPages.add(i);
        }
        String[] labels = new String[navPages.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = all[navPages.get(i)];
        nav = new LookUi.Nav(labels, i -> show(navPages.get(i)));

        if (modsOnly) {
            buildModsOnly(labels);
            return;
        }
        JPanel head = new JPanel(Mig.of("insets 16 18 4 18, wrap 1, gap 0 2, fillx", "[grow,fill]", ""));
        head.setOpaque(false);
        headTitle.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 19f));
        headTitle.setForeground(pal.text);
        headTitle.setText(instance.getTitle());
        head.add(headTitle, "wmin 0");
        String kindText = kindLine();
        if (!kindText.equalsIgnoreCase(instance.getTitle())) { // «Fabric 1.20.1» під «Fabric 1.20.1» не повторюємо
            JLabel kind = new JLabel(kindText);
            kind.setForeground(pal.text3);
            kind.setFont(kind.getFont().deriveFont(12.5f));
            head.add(kind, "wmin 0");
        }

        JPanel body = new JPanel(Mig.of("insets 10 14 0 14, gap 14 0, fill", "[188!][grow,fill]", "[grow,fill]"));
        body.setOpaque(false);
        JPanel navCol = new JPanel(Mig.of("insets 2 0 2 2, wrap 1, fillx", "[grow,fill]", "[]push"));
        navCol.setOpaque(false);
        navCol.add(nav, "growx, wmin 0, wmax 186"); // 24.11.2026: 168 -> 186, «Продуктивність (ФПС)» жирним
        body.add(navCol, "grow");
        body.add(pageHost, "grow, wmin 0");

        JButton close = LookUi.primary(new JButton(tr("manage.close")));
        close.putClientProperty("FlatLaf.styleClass", null);
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(Mig.of("insets 10 16 14 16, gap 8", "[]push[]", "[34!]"));
        buttons.setOpaque(false);
        JLabel drop = footerHint;
        drop.setText(tr(closedPack() ? "manage.dropHintShaders" : "manage.dropHint"));
        footerIdleText = drop.getText();
        drop.setForeground(pal.text3);
        drop.setFont(drop.getFont().deriveFont(12f));
        // 17.11.2026 (власник: «бракує якогось прогрес-бару ... я не розумію, коли можна закривати вікно»): під час
        // «Оновити все» тут смужка і «2 з 5», після кінця «Готово ... вікно можна закрити»
        JPanel foot = new JPanel(Mig.of("insets 0, gap 0, wrap 1, fillx", "[grow,fill]", "[][]"));
        foot.setOpaque(false);
        foot.add(drop, "wmin 0");
        footerBar.setVisible(false);
        footerBar.putClientProperty("JProgressBar.largeHeight", false);
        footerBar.setPreferredSize(new Dimension(10, 4));
        foot.add(footerBar, "wmin 0, h 4!, gaptop 4, hidemode 3");
        buttons.add(foot, "wmin 0, growx, aligny center");
        buttons.add(close, "w 140!");
        getRootPane().setDefaultButton(close);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                close.requestFocusInWindow();
                show(current);
                prefetchMods(); // 24.11.2026: «Моди» потім показуються одразу
                buildAhead();
            }
        });

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(pal.bg);
        root.add(head, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        root.setTransferHandler(new DropFiles());
        setContentPane(root);
    }

    /**
     * Каркас окремого вікна «Моди» (14.12.2026): шапка з іконкою, вкладки-таблетки над сторінкою, без меню зліва. Сторінки,
     * перетягування файлів, підвал з прогресом і «Закрити» ті самі, що в «Налаштуванні збірки».
     */
    private void buildModsOnly(String[] labels) {
        JPanel root = new JPanel(Mig.of("insets 20 22 0 22, wrap 1, gap 0 10, fill", "[grow,fill]", "[][][grow,fill][]"));
        root.setBackground(pal.bg);
        root.add(KidUi.header(FunIcon.Kind.BOX, tr("mmods.title", instance.getTitle()), tr("mmods.sub")), "wmin 0");

        JPanel bar = new JPanel(Mig.of("insets 0, gap 6", "", "[32!]"));
        bar.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < labels.length; i++) {
            final int page = navPages.get(i);
            JToggleButton t = new JToggleButton(labels[i], i == 0);
            t.putClientProperty("JButton.buttonType", "roundRect");
            t.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            t.setFocusable(false);
            t.addActionListener(e -> show(page));
            g.add(t);
            pills.add(t);
            bar.add(t, "h 32!");
        }
        root.add(bar);
        root.add(pageHost, "grow, wmin 0, hmin 200");

        JButton close = LookUi.primary(new JButton(tr("manage.close")));
        close.putClientProperty("FlatLaf.styleClass", null);
        close.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(Mig.of("insets 6 0 16 0, gap 8", "[]push[]", "[34!]"));
        buttons.setOpaque(false);
        JLabel drop = footerHint;
        drop.setText(tr("manage.dropHint"));
        footerIdleText = drop.getText();
        drop.setForeground(pal.text3);
        drop.setFont(drop.getFont().deriveFont(12f));
        JPanel foot = new JPanel(Mig.of("insets 0, gap 0, wrap 1, fillx", "[grow,fill]", "[][]"));
        foot.setOpaque(false);
        foot.add(drop, "wmin 0");
        footerBar.setVisible(false);
        footerBar.putClientProperty("JProgressBar.largeHeight", false);
        footerBar.setPreferredSize(new Dimension(10, 4));
        foot.add(footerBar, "wmin 0, h 4!, gaptop 4, hidemode 3");
        buttons.add(foot, "wmin 0, growx, aligny center");
        buttons.add(close, "w 140!");
        root.add(buttons, "growx");
        getRootPane().setDefaultButton(close);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                close.requestFocusInWindow();
                show(current);
                prefetchMods();
                // перша сторінка будувалась до того, як вікно отримало ширину (тут немає меню зліва, тож сторінка
                // ширша): тексти з переносом і назви модів розкласти ще раз уже з остаточною шириною (проба 14.12)
                for (JPanel h : pageHolders) if (h != null && h.getComponentCount() > 0) relayoutLater(h.getComponent(0));
            }
        });
        root.setTransferHandler(new DropFiles());
        setContentPane(root);
    }

    private void select(int page) {
        if (modsOnly) {
            int i = Math.max(0, navPages.indexOf(page));
            if (pills.isEmpty()) return;
            pills.get(i).setSelected(true);
            show(navPages.get(i));
            return;
        }
        int i = navPages.indexOf(Math.max(GENERAL, Math.min(LAST, page)));
        nav.select(Math.max(0, i)); // схованого в цій збірці розділу немає: «Загальне»
    }

    /** Розділи в меню зліва (номери сторінок). */
    private final List<Integer> navPages = new ArrayList<Integer>();

    /**
     * Чи є у цій Vanilla ресурспаки: релізи з 1.6, знімки з 13w24a, нові номери (26.x). Старі pre-classic, classic,
     * indev, infdev, альфа і бета мали в кращому разі текстурпаки старого формату.
     */
    private boolean vanillaHasResourcePacks() {
        String v = com.gummer.launcher.manage.InstanceCopies.minecraftVersionOf(instance);
        if (v == null) return true; // невідомо: не ховаємо
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^1[.]([0-9]+)").matcher(v);
        if (m.find()) return Integer.parseInt(m.group(1)) >= 6;
        m = java.util.regex.Pattern.compile("^([0-9]{2})w([0-9]{2})").matcher(v);
        if (m.find()) {
            int y = Integer.parseInt(m.group(1)), w = Integer.parseInt(m.group(2));
            return y > 13 || y == 13 && w >= 24;
        }
        return v.matches("^[0-9]{2}[.][0-9]+.*"); // 26.1, 26.3 ...
    }

    /** StalDayZ: лише наш набір модів, без сторонніх ресурспаків і без одиночної гри. */
    private boolean closedPack() {
        return InstanceMods.packModsLocked(instance);
    }

    private final JPanel[] pageHolders = new JPanel[LAST + 1];

    /** Побудувати сторінку, якщо її ще не будували. true, якщо побудовано щойно. */
    private boolean ensurePage(int page) {
        JPanel holder = pageHolders[page];
        if (holder.getComponentCount() > 0) return false;
        File content = instance.getContentDir();
        JPanel p;
        switch (page) {
            case MODS:
                p = modsPage();
                break;
            case RESOURCEPACKS:
                p = filesPage(RESOURCEPACKS, new File(content, "resourcepacks"), packsList,
                        tr("manage.packs.title"), tr("manage.packs.hint"), "zip");
                break;
            case SHADERS:
                p = filesPage(SHADERS, new File(content, "shaderpacks"), shadersList, tr("manage.shaders.title"),
                        instance.isVanillaLike() ? tr("manage.shaders.hintVanilla") : tr("manage.shaders.hint"), "zip");
                break;
            case SCHEMS:
                p = schemsPage();
                break;
            case WORLDS:
                p = worldsPage();
                break;
            case SCREENSHOTS:
                p = screenshotsPage();
                break;
            case IMPEX:
                p = impexPage();
                break;
            case PERF:
                p = perfPage();
                break;
            case VERSIONS:
                p = page();
                for (java.util.function.Supplier<JPanel> c : versionCards()) p.add(c.get());
                break;
            default:
                p = generalPage();
        }
        holder.add(scroll(p), BorderLayout.CENTER);
        holder.revalidate();
        relayoutLater(p); // тексти з переносом розкласти ще раз, уже з остаточною шириною
        return true;
    }

    /** Розділи, побудовані наперед і ще не показані: при показі картки розкладаються ще раз, як щойно побудовані. */
    private final java.util.Set<Integer> ahead = new java.util.HashSet<Integer>();

    /**
     * 23.12.2026 (гаммер: «плавність айфона з коробки»): решта розділів будується по одному в паузах, поки вікно відкрите, і клік по
     * розділу лише показує готове (раніше перший клік по кожному тримав 20-60 мс). «Версії» питають мережу, тож як раніше,
     * коли відкриють.
     */
    private void buildAhead() {
        final Timer t = new Timer(180, null);
        t.addActionListener(e -> {
            if (!isDisplayable()) {
                t.stop();
                return;
            }
            if (!isShowing() || com.gummer.launcher.look.PackPrewarm.idleMs() < 250) return;
            for (int p : navPages) {
                if (p == VERSIONS || pageHolders[p].getComponentCount() > 0) continue;
                ensurePage(p);
                ahead.add(p);
                pageHost.validate();
                return;
            }
            t.stop();
        });
        t.start();
    }

    private void show(int page) {
        current = page;
        boolean fresh = ensurePage(page) | ahead.remove(page);
        pages.show(pageHost, String.valueOf(page));
        // сторінка завжди з початку (інакше фокус у полі назви прокручував «Загальне» донизу)
        Component sp = pageHolders[page].getComponent(0);
        if (sp instanceof JScrollPane) SwingUtilities.invokeLater(() -> ((JScrollPane) sp).getVerticalScrollBar().setValue(0));
        // 19.11.2026 (власник: «якщо швидко перемикатись в "збірка" між кнопками ресурспаки шейдери моди - залагує на
        // пів секунди», Pixelmon): списки перебудовуються, лише якщо файли в теці змінились (назви, розмір, дата). Раніше
        // кожне повернення на «Моди» наново будувало сотні рядків і знову питало Modrinth про сторони та оновлення
        if (page == MODS) fillModsIfChanged();
        if (page == RESOURCEPACKS) fillFilesIfChanged(packsList, new File(instance.getContentDir(), "resourcepacks"), "zip");
        if (page == SHADERS) fillFilesIfChanged(shadersList, new File(instance.getContentDir(), "shaderpacks"), "zip");
        if (page == SCHEMS) fillSchems();
        // пошук Modrinth вантажиться, лише коли відкрита підвкладка «Знайти»
        if (subTabs[page] != null) subTabs[page].shown();
        if (page == WORLDS) fillWorlds();
        if (page == SCREENSHOTS) fillScreenshots();
        if (fresh) settleNow(pageHolders[page].getComponent(0)); // 14.12.2026: без кадру з картками неправильної висоти
    }

    private String kindLine() {
        if (instance.isCopy()) return tr("manage.kind.copy", InstanceCopies.kindTitleOf(instance));
        if (instance.isBuiltIn()) return InstanceCopies.kindTitleOf(instance);
        return tr("manage.kind.modpack");
    }

    @Override
    public void dispose() {
        if (shotsLoader != null) shotsLoader.cancel(true);
        super.dispose();
    }

    // ------------------------------------------------------------------ Версії

    /** Картки розділу «Версії», які підходять цій збірці; порожньо: розділу в меню немає. */
    private List<java.util.function.Supplier<JPanel>> versionCards() {
        List<java.util.function.Supplier<JPanel>> l = new ArrayList<java.util.function.Supplier<JPanel>>();
        // після переходу на іншу версію Minecraft першою: звідси повертаються, коли щось не так
        if (instance.isLocal() && host != null && com.gummer.launcher.manage.GamePrevious.of(instance) != null) {
            com.gummer.launcher.manage.GamePrevious.sizeLater(instance); // 17.12.2026: «Видалити копію» одразу з розміром
            l.add(this::previousCard);
        }
        if (com.gummer.launcher.manage.GameMigrate.supported(instance)) l.add(this::migrateCard);
        // 13.12.2026: версія модлоадера, для своїх збірок і модпаків Modrinth, CurseForge
        if (com.gummer.launcher.manage.LoaderChoice.supported(instance)) l.add(this::loaderCard);
        // 17.11.2026: модпак Modrinth: версія, оновлення на вибір гравця, повернення попередньої
        if (com.gummer.launcher.modrinth.MrpackUpdate.canUpdate(instance)) l.add(this::modpackCard);
        // 18.11.2026: копія: повернути до стану на момент копіювання
        if (com.gummer.launcher.manage.CopyReset.canReset(instance)) l.add(this::copyResetCard);
        return l;
    }

    /** 15.12.2026 (гаммер: «гравець мав збірку на 26.3 і хоче змігрувати на 26.4»): ця збірка на іншій версії гри. */
    private JPanel migrateCard() {
        JPanel migrateCard = card();
        migrateCard.add(LookUi.title(tr("migrate.title"), 15f));
        migrateCard.add(LookUi.body(tr("migrate.card", InstanceCopies.minecraftVersionOf(instance)), true), "wmin 0");
        JButton migrate = KidUi.iconButton(LookUi.secondary(new JButton(tr("migrate.open"))), FunIcon.Kind.ROCKET);
        migrate.putClientProperty("FlatLaf.styleClass", null);
        migrate.addActionListener(e -> GameMigrateDialog.show(this, launcher, instance, name -> {
            changed = false; // список перечитає copyCreated
            dispose();
            if (host != null) host.copyCreated(name);
        }));
        JPanel row = new JPanel(Mig.of("insets 0, fillx", "[]push", "[34!]"));
        row.setOpaque(false);
        row.add(migrate, "h 34!");
        migrateCard.add(row, "gaptop 6");
        return migrateCard;
    }

    // ------------------------------------------------------------------ Загальне

    private JPanel generalPage() {
        JPanel p = page();

        // встановлення без запуску гри
        if (needsInstall(instance)) {
            final JPanel installCard = card();
            boolean update = instance.isInstalled();
            installCard.add(LookUi.title(tr(update ? "manage.install.titleUpdate" : "manage.install.title"), 15f));
            installCard.add(LookUi.body(tr(update ? "manage.install.hintUpdate" : "manage.install.hint"), true), "wmin 0");
            JButton install = LookUi.primary(new JButton(tr(update ? "manage.install.buttonUpdate" : "manage.install.button")));
            install.putClientProperty("FlatLaf.styleClass", null);
            JPanel row = new JPanel(Mig.of("insets 0, fillx", "[]push", "[34!]"));
            row.setOpaque(false);
            row.add(install, "h 34!");
            installCard.add(row, "gaptop 6");
            // 29.12.2026: у фоні, а це вікно закривається: збірка до кінця встановлення зайнята
            install.addActionListener(e -> installOnly(getOwner() != null ? getOwner() : this, launcher, instance, () -> {
                if (host != null) host.instanceChanged();
            }));
            p.add(installCard, "hidemode 3");
        }

        // 01.12.2026: «Помічник» збірки (власник: назва «Помічник», дія всередині «Лагодити збірку»), лише свої збірки
        if (com.gummer.launcher.manage.BuildDoctor.supported(instance)) p.add(helperCard());

        // назва
        JPanel nameCard = card();
        // 17.11.2026: свою назву, іконку і фон можна дати всьому встановленому, крім збірок GummerCraft і StalDayZ
        boolean canRename = com.gummer.launcher.manage.InstanceArt.supported(instance);
        nameCard.add(LookUi.title(tr(canRename ? "manage.name.titleArt" : "manage.name.title"), 15f));
        if (canRename) {
            final JTextField name = new JTextField(instance.getCustomTitle() != null ? instance.getCustomTitle() : instance.getTitle());
            final String original = instance.getCustomTitle() == null ? instance.getTitle() : null;
            JButton save = LookUi.secondary(new JButton(tr("manage.name.save")));
            JButton reset = LookUi.secondary(new JButton(tr("manage.name.reset")));
            JPanel row = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow,fill][][]", "[32!]"));
            row.setOpaque(false);
            row.add(name, "wmin 0, h 32!");
            row.add(save, "h 32!");
            row.add(reset, "h 32!");
            nameCard.add(LookUi.body(tr("manage.name.hint", InstanceCopies.MAX_TITLE), true), "wmin 0");
            nameCard.add(row, "wmin 0, gaptop 6");
            save.addActionListener(e -> rename(InstanceCopies.cleanTitle(name.getText()), original));
            name.addActionListener(e -> rename(InstanceCopies.cleanTitle(name.getText()), original));
            reset.addActionListener(e -> {
                rename(null, original);
                name.setText(instance.getTitle());
            });
            addArt(nameCard); // 17.11.2026: своя іконка і фон (InstanceArt)
        } else if (instance.isBuiltIn()) {
            nameCard.add(LookUi.body(tr("manage.name.notInstalled"), true), "wmin 0");
        }
        // 01.12.2026 (власник: «в сталдейзі прибрати назва та копія збірки взагалі. нашо вони там? лише купа зайвого
        // тексту»): у збірках серверів (GummerCraft, StalDayZ) картка «Назва» була лише поясненням, що змінити не можна
        if (canRename || instance.isBuiltIn()) p.add(nameCard);

        // 22.11.2026 (власник: «джава для збірки має бути винесено одразу в налаштування збірки під "загальне" ... а не
        // лізти ... в самому низу маленька кнопочка»): пам'ять і Java одразу, першою карткою
        p.add(memJavaCard());

        // теки
        JPanel foldersCard = card();
        foldersCard.add(LookUi.title(tr("manage.folders.title"), 15f));
        JPanel grid = new JPanel(Mig.of("insets 0, wrap 2, gap 8 8, fillx", "[grow,fill,sg t][grow,fill,sg t]", "[32!]"));
        grid.setOpaque(false);
        File content = instance.getContentDir();
        // 16.12.2026 (гаммер: «роби всі чотири» про дитячий дизайн): з іконками
        grid.add(KidUi.iconButton(folderButton(tr("manage.folders.instance"), content), FunIcon.Kind.FOLDER), "wmin 0");
        grid.add(KidUi.iconButton(folderButton(tr("manage.folders.screenshots"), new File(content, "screenshots")), FunIcon.Kind.COMPUTER), "wmin 0");
        if (closedPack()) grid.add(KidUi.iconButton(folderButton(tr("manage.folders.shaders"), new File(content, "shaderpacks")), FunIcon.Kind.SUN), "wmin 0");
        else if (!instance.isVanillaLike() || vanillaHasResourcePacks()) grid.add(KidUi.iconButton(folderButton(tr("manage.folders.packs"), new File(content, "resourcepacks")), FunIcon.Kind.PALETTE), "wmin 0");
        grid.add(KidUi.iconButton(folderButton(tr("manage.folders.crashes"), new File(content, "crash-reports")), FunIcon.Kind.CONFUSED), "wmin 0");
        grid.add(KidUi.iconButton(folderButton(tr("manage.folders.logs"), new File(content, "logs")), FunIcon.Kind.CHAT), "wmin 0");
        foldersCard.add(grid, "wmin 0, gaptop 6");
        p.add(foldersCard);

        // видалити копію
        if (instance.isCopy() && host != null) {
            JPanel del = card();
            String own = instance.isMoved() ? ".moved" : ""; // переведена збірка: оригіналу поруч немає
            del.add(LookUi.title(tr("manage.delete.title" + own), 15f));
            del.add(LookUi.body(tr("manage.delete.hint" + own), true), "wmin 0");
            JButton b = new JButton(tr("manage.delete.button" + own));
            b.putClientProperty("FlatLaf.style", "foreground: " + LookUi.hex(pal.danger) + "; arc: " + pal.buttonArc);
            JPanel row = new JPanel(Mig.of("insets 0, fillx", "[]push", "[32!]"));
            row.setOpaque(false);
            row.add(b, "h 32!");
            del.add(row, "gaptop 6");
            b.addActionListener(e -> {
                dispose();
                host.deleteInstance(instance);
            });
            p.add(del);
        }
        return p;
    }

    /** Текст поради щодо пам'яті для збірки: скільки модів, скільки радимо, скільки на ПК. */
    /**
     * 22.11.2026: картка «Пам'ять і Java» нагорі «Загального». Пам'ять: галочка «своя для цієї збірки» з повзунком (крок
     * 0,5 ГБ) і рядок, скільки гра отримає і чому (MemoryAdvice.effective, та сама логіка, що при запуску). Java: список
     * одразу тут («Автоматично» або встановлена Java), аргументи JVM за кнопкою (старе вікно InstanceSettingsDialogFlat).
     * Усе зберігається одразу, як і відеокарта.
     */
    private JPanel memJavaCard() {
        final JPanel c = card();
        c.add(kidHead(FunIcon.Kind.BALANCE, tr("manage.memjava.title"), tr("manage.memjava.sub")), "wmin 0");
        final com.skcraft.launcher.InstanceSettings s = instance.getSettings();
        final com.skcraft.launcher.Configuration config = launcher.getConfig();

        // 16.12.2026 (гаммер: дитячий дизайн): дві плитки замість галочки, Java та аргументи сховано «Для досвідчених»
        final KidUi.Tile auto = KidUi.Tile.low(FunIcon.Kind.STAR, tr("manage.memjava.auto"), tr("manage.memjava.autoSub"), 240);
        final KidUi.Tile own = KidUi.Tile.low(FunIcon.Kind.WRENCH, tr("manage.memjava.own"), tr("manage.memjava.ownSub"), 240);
        final List<KidUi.Tile> choice = Arrays.asList(auto, own);
        KidUi.Tile.radio(choice, s.getMemorySettings() != null ? 1 : 0);
        auto.setStatus(tr("manage.advised"), true);
        JPanel tiles = new JPanel(Mig.of("insets 0, gap 10 10, fillx", "[grow,fill,sg m][grow,fill,sg m]", "[fill]"));
        tiles.setOpaque(false);
        tiles.add(auto, "wmin 0");
        tiles.add(own, "wmin 0");
        c.add(tiles, "gaptop 8, wmin 0");
        final JSlider slider = new JSlider();
        final JSpinner minSp = new JSpinner(), maxSp = new JSpinner();
        int start = com.gummer.launcher.manage.MemoryAdvice.effective(config, instance)[0];
        minSp.setValue(start);
        maxSp.setValue(start);
        com.gummer.launcher.swing.SwingExtras.configureMemorySlider(slider, minSp, maxSp);
        slider.setValue(start);
        slider.setOpaque(false);
        c.add(slider, "hidemode 3, wmin 0");
        final JTextArea now = LookUi.body(" ", true);
        c.add(now, "wmin 0");
        final Runnable refresh = () -> {
            int[] e = com.gummer.launcher.manage.MemoryAdvice.effective(config, instance);
            String gb = com.gummer.launcher.manage.MemoryAdvice.gb(e[0]);
            String text;
            if (e[1] == com.gummer.launcher.manage.MemoryAdvice.FROM_BUILD) text = tr("manage.memjava.fromBuild", gb);
            else if (e[1] == com.gummer.launcher.manage.MemoryAdvice.FROM_LIST) text = tr("manage.memjava.fromList", gb,
                    com.gummer.launcher.manage.MemoryAdvice.gb(config.getMaxMemory()));
            else if (e[1] == com.gummer.launcher.manage.MemoryAdvice.FROM_MODS) text = tr("manage.memjava.fromMods", gb,
                    com.gummer.launcher.manage.MemoryAdvice.modCount(instance), com.gummer.launcher.manage.MemoryAdvice.gb(config.getMaxMemory()));
            else if (e[1] == com.gummer.launcher.manage.MemoryAdvice.FROM_FLOOR) text = tr("manage.memjava.floor", gb,
                    com.gummer.launcher.manage.MemoryAdvice.gb(e[2]), com.gummer.launcher.manage.MemoryAdvice.modCount(instance));
            else text = tr("manage.memjava.fromSettings", gb);
            boolean much = com.gummer.launcher.manage.MemoryAdvice.tooMuch(e[0]);
            if (much) text += "\n" + tr("memory.tooMuchSetting", gb,
                    com.gummer.launcher.manage.MemoryAdvice.gb(com.gummer.launcher.manage.MemoryAdvice.totalMb()));
            now.setText(text);
            now.setForeground(much || e[1] == com.gummer.launcher.manage.MemoryAdvice.FROM_FLOOR ? pal.warn : pal.text2);
            slider.setVisible(own.isSelected());
            c.revalidate();
            c.repaint();
        };
        own.onChange(() -> {
            if (s.getMemorySettings() != null) return; // ще раз та сама плитка
            com.skcraft.launcher.launch.MemorySettings m = new com.skcraft.launcher.launch.MemorySettings();
            m.setMinMemory(Math.min(config.getMinMemory(), slider.getValue()));
            m.setMaxMemory(slider.getValue());
            s.setMemorySettings(m);
            Persistence.commitAndForget(instance);
            changed = true;
            refresh.run();
        });
        auto.onChange(() -> {
            if (s.getMemorySettings() == null) return;
            s.setMemorySettings(null);
            Persistence.commitAndForget(instance);
            changed = true;
            refresh.run();
        });
        slider.addChangeListener(e -> {
            if (!own.isSelected()) return;
            com.skcraft.launcher.launch.MemorySettings m = s.getMemorySettings();
            if (m == null) return;
            m.setMaxMemory(slider.getValue());
            if (m.getMinMemory() > slider.getValue()) m.setMinMemory(slider.getValue());
            refresh.run();
            if (!slider.getValueIsAdjusting()) {
                Persistence.commitAndForget(instance);
                changed = true;
            }
        });

        // Java
        java.util.List<Object> items = new java.util.ArrayList<Object>();
        items.add(tr("manage.memjava.javaAuto"));
        items.addAll(com.skcraft.launcher.launch.runtime.JavaRuntimeFinder.getAvailableRuntimes());
        if (s.getRuntime() != null && !items.contains(s.getRuntime())) items.add(s.getRuntime());
        final JComboBox<Object> javaBox = new JComboBox<Object>(items.toArray());
        javaBox.setSelectedItem(s.getRuntime() != null ? s.getRuntime() : items.get(0));
        JPanel row = new JPanel(Mig.of("insets 0, gap 8, fillx", "[][grow,fill][]", "[32!]"));
        row.setOpaque(false);
        JLabel jl = new JLabel(tr("manage.memjava.java"));
        jl.setForeground(pal.text2);
        row.add(jl);
        row.add(javaBox, "wmin 0, h 32!");
        JButton more = LookUi.secondary(new JButton(tr("manage.memjava.args")));
        row.add(more, "h 32!");
        addMore(c, tr("manage.advanced"), row, s.getRuntime() != null); // своя Java вибрана: видно одразу
        javaBox.addActionListener(e -> {
            Object sel = javaBox.getSelectedItem();
            com.skcraft.launcher.launch.runtime.JavaRuntime rt = sel instanceof com.skcraft.launcher.launch.runtime.JavaRuntime
                    ? (com.skcraft.launcher.launch.runtime.JavaRuntime) sel : null;
            if (rt == null ? s.getRuntime() == null : rt.equals(s.getRuntime())) return;
            s.setRuntime(rt);
            Persistence.commitAndForget(instance);
            changed = true;
            toast(tr("manage.memjava.saved"));
        });
        more.addActionListener(e -> {
            if (InstanceSettingsDialogFlat.open(this, instance)) {
                // старе вікно могло змінити і пам'ять, і Java: показати як є
                KidUi.Tile.radio(choice, s.getMemorySettings() != null ? 1 : 0);
                if (s.getMemorySettings() != null) slider.setValue(s.getMemorySettings().getMaxMemory());
                javaBox.setSelectedItem(s.getRuntime() != null ? s.getRuntime() : items.get(0));
                changed = true;
                refresh.run();
            }
        });
        refresh.run();
        return c;
    }

    /** Заголовок картки з великою іконкою, як у «Продуктивність (ФПС)». */
    private static JPanel kidHead(FunIcon.Kind icon, String title, String sub) {
        JPanel head = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[][grow,fill]", "[]0[]"));
        head.setOpaque(false);
        head.add(FunIcon.label(icon, 40), "spany 2, aligny top");
        head.add(LookUi.title(title, 16f), "wrap");
        head.add(LookUi.body(sub, true), "wmin 0");
        return head;
    }

    /** Рядок «Для досвідчених» чи «Як це працює»: клік показує і ховає те, що під ним. */
    private void addMore(final JPanel c, String text, final JComponent inside, boolean open) {
        final JButton b = new JButton(text);
        final boolean[] on = {open};
        b.setIcon(new Icon() {
            @Override
            public void paintIcon(Component x, Graphics g0, int px, int py) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.setColor(x.getForeground());
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.translate(px, py);
                if (on[0]) g.drawPolyline(new int[]{1, 5, 9}, new int[]{3, 7, 3}, 3);
                else g.drawPolyline(new int[]{3, 7, 3}, new int[]{1, 5, 9}, 3);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return 10;
            }

            @Override
            public int getIconHeight() {
                return 10;
            }
        });
        b.setIconTextGap(7);
        b.setForeground(pal.text2);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setHorizontalAlignment(SwingConstants.LEADING);
        b.putClientProperty("JButton.buttonType", "borderless");
        b.setMargin(new Insets(2, 4, 2, 8));
        inside.setVisible(open);
        c.add(b, "growx 0, alignx left, gaptop 4");
        c.add(inside, "wmin 0, gaptop 2, hidemode 3");
        b.addActionListener(e -> {
            on[0] = !on[0];
            inside.setVisible(on[0]);
            c.revalidate();
            c.repaint();
            settleNow(c); // поява смуги прокрутки звужує сторінку, тексти з переносом розкласти ще раз
        });
    }

    static String memoryAdvice(Instance instance) {
        int mods = com.gummer.launcher.manage.MemoryAdvice.modCount(instance);
        int advice = com.gummer.launcher.manage.MemoryAdvice.recommended(instance);
        long total = com.gummer.launcher.manage.MemoryAdvice.totalMb();
        String a = com.gummer.launcher.manage.MemoryAdvice.gb(advice);
        return total > 0 ? tr("manage.memory.advice", mods, a, com.gummer.launcher.manage.MemoryAdvice.gb(total))
                : tr("manage.memory.adviceNoTotal", mods, a);
    }

    private static final java.util.Set<String> MEMORY_WARNED = new java.util.HashSet<String>();

    /**
     * 17.11.2026 (пункт плану «попередження, коли виділено забагато пам'яті»): перед запуском, якщо збірці виділено
     * більше половини пам'яті ПК, нагадати (раз на збірку за запуск лаунчера). Запуску не заважає.
     */
    public static void warnMemory(Window owner, Launcher launcher, Instance instance) {
        if (instance == null || instance.isHorizon()) return; // «Vanilla (Rust)» не на Java (тікет #505)
        com.skcraft.launcher.InstanceSettings st = instance.getSettings();
        int max = st != null && st.getMemorySettings() != null ? st.getMemorySettings().getMaxMemory() : launcher.getConfig().getMaxMemory();
        if (!com.gummer.launcher.manage.MemoryAdvice.tooMuch(max) || !MEMORY_WARNED.add(instance.getName())) return;
        showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.WARNING,
                tr("memory.tooMuch", com.gummer.launcher.manage.MemoryAdvice.gb(max),
                        com.gummer.launcher.manage.MemoryAdvice.gb(com.gummer.launcher.manage.MemoryAdvice.totalMb())));
    }

    /**
     * 18.11.2026 (власник: «пресети ФПС ... щоб можна було додати на вже існуючі збірки»): налаштування гри
     * (options.txt) і моди для ФПС з Modrinth (manage.FpsPresets). Світів не стосується.
     */
    // ------------------------------------------------------------------ Продуктивність (FPS)

    /** 24.11.2026: окремий розділ між «Загальне» та «Імпорт/Експорт»: пресети FPS і відеокарта. */
    private JPanel perfPage() {
        JPanel p = page();
        // 18.11.2026: пресети ФПС для цієї (вже наявної) збірки
        p.add(fpsCard());
        // 19.11.2026 (власник: «Гра на вбудованій відеокарті ... в ідеалі перемикач в "збірка"»): лише на ПК з двома
        // відеокартами; список відеокарт у фоні (перший раз ~1 с), картка з'являється, коли він готовий
        p.add(gpuCard(), "hidemode 3");
        // 14.12.2026 (тестер Vem: кнопка «налаштування графіки» у вікні вильоту Vulkan): «Графічний API» гри 26.x
        JPanel api = graphicsApiCard();
        if (api != null) p.add(api);
        return p;
    }

    /**
     * 14.12.2026: «Графічний API» гри 26.x ({@code preferredGraphicsBackend} в {@code options.txt} збірки): як вирішить гра,
     * Vulkan чи OpenGL. Те саме, що «Налаштування», «Графіка» в самій грі; сюди веде кнопка з вікна вильоту Vulkan.
     * Гра переписує {@code options.txt}, коли закривається, тож вибір діє з наступного запуску закритої гри.
     */
    private JPanel graphicsApiCard() {
        if (instance.isHorizon()) return null;
        String game;
        try {
            game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        } catch (RuntimeException e) {
            game = null;
        }
        if (!com.gummer.launcher.crash.CrashAnalyzer.hasGraphicsApi(game)) return null;
        final File options = new File(instance.getContentDir(), "options.txt");
        final JPanel c = card();
        c.add(LookUi.title(tr("manage.gfxApi.title"), 15f));
        c.add(LookUi.body(tr("manage.gfxApi.pick"), true), "wmin 0");
        final String current = com.gummer.launcher.crash.CrashAnalyzer.graphicsApi(options);
        final ButtonGroup group = new ButtonGroup();
        String[] values = {com.gummer.launcher.crash.CrashAnalyzer.GRAPHICS_DEFAULT,
                com.gummer.launcher.crash.CrashAnalyzer.GRAPHICS_VULKAN, com.gummer.launcher.crash.CrashAnalyzer.GRAPHICS_OPENGL};
        String[] labels = {tr("manage.gfxApi.default"), tr("manage.gfxApi.vulkan"), tr("manage.gfxApi.opengl")};
        boolean known = java.util.Arrays.asList(values).contains(current);
        for (int k = 0; k < values.length; k++) {
            final String value = values[k];
            final JRadioButton rb = radio(labels[k], value.equals(current) || !known && k == 0);
            group.add(rb);
            c.add(rb, (k == 0 ? "gaptop 6, " : "") + "wmin 0");
            rb.addActionListener(e -> {
                if (value.equals(com.gummer.launcher.crash.CrashAnalyzer.graphicsApi(options))) return;
                try {
                    com.gummer.launcher.crash.CrashAnalyzer.setGraphicsApi(options, value);
                    java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName())
                            .info("preferredGraphicsBackend set to " + value + " in " + options);
                    toast(tr("manage.gfxApi.saved"));
                } catch (java.io.IOException ex) {
                    SwingHelper.showErrorDialog(this, tr("manage.gfxApi.failed"), tr("errorTitle"), ex);
                }
            });
        }
        com.gummer.launcher.look.GroupKeys.install(group);
        c.add(LookUi.body(tr("manage.gfxApi.how"), true), "wmin 0, gaptop 4");
        return c;
    }

    private JPanel fpsCard() {
        final JPanel c = card();
        // 28.11.2026 (власник: редизайн у стилі «Гри з другом»): замість списку, «Застосувати» і абзацу три плитки;
        // клік по плитці одразу застосовує пресет, порада для цього ПК підписана на своїй плитці
        JPanel head = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[][grow,fill]", "[]0[]"));
        head.setOpaque(false);
        head.add(FunIcon.label(FunIcon.Kind.ROCKET, 40), "spany 2, aligny top");
        head.add(LookUi.title(tr("fps.title"), 16f), "wrap");
        head.add(LookUi.body(tr("fps.kid.sub"), true), "wmin 0");
        c.add(head, "wmin 0");
        final com.gummer.launcher.manage.FpsPresets.Preset[] presets = com.gummer.launcher.manage.FpsPresets.Preset.values();
        final FunIcon.Kind[] icons = {FunIcon.Kind.BOLT, FunIcon.Kind.BALANCE, FunIcon.Kind.STAR};
        final java.util.List<KidUi.Tile> tiles = new ArrayList<KidUi.Tile>();
        JPanel grid = new JPanel(Mig.of("insets 0, gap 10 10, fillx", "[grow,fill,sg f][grow,fill,sg f][grow,fill,sg f]", "[fill]"));
        grid.setOpaque(false);
        for (int i = 0; i < presets.length; i++) {
            String id = presets[i].name().toLowerCase(java.util.Locale.ROOT);
            KidUi.Tile t = KidUi.Tile.low(icons[Math.min(i, icons.length - 1)], tr("fps.preset." + id), tr("fps.kid." + id), 160);
            tiles.add(t);
            grid.add(t, "wmin 0");
        }
        // 28.11.2026: вибраний раніше пресет підсвічений, як вибраний вигляд і мова в налаштуваннях лаунчера
        // (radio не викликає слухачів, тож пресет не застосовується вдруге)
        com.gummer.launcher.manage.FpsPresets.Preset was = com.gummer.launcher.manage.FpsPresets.chosen(instance);
        KidUi.Tile.radio(tiles, was != null ? was.ordinal() : -1);
        c.add(grid, "gaptop 8, wmin 0");
        final JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push", "[30!]"));
        row.setOpaque(false);
        // 24.11.2026: wmin 0, інакше ряд тримав свою останню ширину як мінімальну, і коли з'являлась смуга прокрутки
        // (картка «Відеокарта» додається вже після першої розкладки), уся сторінка вилазила за правий край
        c.add(row, "gaptop 6, wmin 0, hidemode 3");
        // 18.11.2026: «Повернути налаштування гри» (те, що міняли пресети, як було до першого пресета)
        final JButton restore = KidUi.iconButton(LookUi.secondary(new JButton(tr("fps.restore"))), FunIcon.Kind.BACK);
        restore.putClientProperty("FlatLaf.styleClass", null);
        restore.setToolTipText(tr("fps.restoreConfirm"));
        row.add(restore, "h 30!");
        final Runnable restoreVisible = () -> {
            boolean can = com.gummer.launcher.manage.FpsPresets.canRestoreOptions(instance);
            restore.setVisible(can);
            row.setVisible(can);
            c.revalidate();
        };
        restoreVisible.run();
        final int[] advised = {-1};
        final Runnable statuses = () -> {
            for (int i = 0; i < tiles.size(); i++) {
                KidUi.Tile t = tiles.get(i);
                if (t.isSelected()) t.setStatus(tr("fps.kid.applied"), true);
                else if (i == advised[0]) t.setStatus(tr("fps.kid.advised"), false);
                else t.setStatus(null, false);
            }
        };
        statuses.run(); // 28.11.2026: «Застосовано» на вибраному раніше пресеті одразу, не чекаючи поради
        for (int i = 0; i < tiles.size(); i++) {
            final int idx = i;
            final KidUi.Tile t = tiles.get(i);
            t.onChange(() -> {
                if (!t.isSelected()) return;
                com.gummer.launcher.manage.FpsPresets.Preset pr = presets[idx];
                try {
                    int n = com.gummer.launcher.manage.FpsPresets.applyOptions(instance, pr);
                    toast(tr("fps.kid.appliedToast", tr("fps.preset." + pr.name().toLowerCase(java.util.Locale.ROOT)), n));
                } catch (IOException ex) {
                    t.setSelected(false);
                    SwingHelper.showErrorDialog(this, tr("fps.failed", String.valueOf(ex.getMessage())), tr("fps.title"));
                }
                statuses.run();
                restoreVisible.run();
            });
        }
        restore.addActionListener(e -> {
            if (!SwingHelper.confirmDialog(this, tr("fps.restoreConfirm"), tr("fps.title"))) return;
            try {
                int n = com.gummer.launcher.manage.FpsPresets.restoreOptions(instance);
                for (KidUi.Tile t : tiles) {
                    if (t.isSelected()) {
                        // зняти вибір без повторного застосування (слухач реагує лише на вибір)
                        t.setSelected(false);
                    }
                }
                statuses.run();
                restoreVisible.run();
                toast(tr("fps.restored", n));
            } catch (IOException ex) {
                SwingHelper.showErrorDialog(this, tr("fps.failed", String.valueOf(ex.getMessage())), tr("fps.title"));
            }
        });
        // 18.11.2026: порада пресета за пам'яттю і відеокартою ПК (реєстр читається у фоні); 28.11.2026: напис на плитці,
        // а чому саме вона, у підказці плитки
        final java.util.function.Consumer<com.gummer.launcher.manage.FpsPresets.Advice> showAdvice = a -> {
            String title = tr("fps.preset." + a.preset.name().toLowerCase(java.util.Locale.ROOT));
            java.util.List<String> why = new ArrayList<String>();
            if (a.ramGb > 0) why.add(tr("fps.advice.ram", a.ramGb));
            if (a.gpu != null) why.add(a.gpu);
            advised[0] = a.preset.ordinal();
            if (advised[0] < tiles.size()) tiles.get(advised[0]).setToolTipText(why.isEmpty() ? tr("fps.adviceShort", title) : tr("fps.advice", title, String.join(", ", why)));
            statuses.run();
            c.revalidate();
            c.repaint();
        };
        // 24.11.2026 (власник: «"красиво" проглюкує на мілісекунду, очевидно лаунчер зчитує конфігурацію компа перш ніж
        // показати "красиво"»): порада рахується у фоні ще на старті лаунчера, тож тут вона майже завжди вже є і
        // ставиться до першого показу. Лише якщо ще ні (розділ відкрили в першу секунду), як раніше, у фоні
        com.gummer.launcher.manage.FpsPresets.Advice ready = com.gummer.launcher.manage.FpsPresets.peek();
        if (ready != null) {
            showAdvice.accept(ready);
        } else {
            new SwingWorker<com.gummer.launcher.manage.FpsPresets.Advice, Void>() {
                @Override
                protected com.gummer.launcher.manage.FpsPresets.Advice doInBackground() {
                    return com.gummer.launcher.manage.FpsPresets.advise();
                }

                @Override
                protected void done() {
                    try {
                        showAdvice.accept(get());
                    } catch (Exception ignored) {
                        // без поради
                    }
                }
            }.execute();
        }
        if (com.gummer.launcher.manage.FpsPresets.canAddMods(instance)) {
            final JPanel mods = new JPanel(Mig.of("insets 0, gap 8", "[][]push", "[32!]"));
            mods.setOpaque(false);
            c.add(LookUi.body(tr("fps.modsText"), true), "wmin 0, gaptop 8");
            c.add(mods, "gaptop 4");
            final JButton add = com.gummer.launcher.look.Loading.autoDots(LookUi.secondary(new JButton(tr("fps.addMods")))); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
            add.addActionListener(e -> {
                if (!SwingHelper.confirmDialog(this, tr("fps.addConfirm", instance.getTitle(),
                        com.gummer.launcher.manage.FpsPresets.plannedTitles(instance)), tr("fps.title"))) return;
                add.setEnabled(false);
                add.setText(tr("crash.action.working"));
                new SwingWorker<com.gummer.launcher.manage.FpsPresets.Result, String>() {
                    @Override
                    protected com.gummer.launcher.manage.FpsPresets.Result doInBackground() throws Exception {
                        return com.gummer.launcher.manage.FpsPresets.installMods(instance, this::publish);
                    }

                    @Override
                    protected void process(java.util.List<String> chunks) {
                        add.setText(tr("fps.installing", chunks.get(chunks.size() - 1)));
                    }

                    @Override
                    protected void done() {
                        add.setText(tr("fps.addMods"));
                        add.setEnabled(true);
                        com.gummer.launcher.manage.FpsPresets.Result r;
                        try {
                            r = get();
                        } catch (Exception ex) {
                            Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                            SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("fps.failed", String.valueOf(t.getMessage())), tr("fps.title"));
                            return;
                        }
                        changed = true;
                        String msg = r.installed.isEmpty() ? tr("fps.addedNone") : tr("fps.added", r.shown());
                        if (!r.skipped.isEmpty()) msg += "\n\n" + tr("fps.skipped") + "\n" + String.join("\n", r.skipped);
                        SwingHelper.showMessageDialog(InstanceManageDialog.this, msg, tr("fps.title"), null, JOptionPane.INFORMATION_MESSAGE);
                    }
                }.execute();
            });
            mods.add(add, "h 32!");
            if (!com.gummer.launcher.manage.FpsPresets.addedMods(instance).isEmpty()) {
                JButton remove = LookUi.secondary(new JButton(tr("fps.removeMods")));
                remove.addActionListener(e -> {
                    if (!SwingHelper.confirmDialog(this, tr("fps.removeConfirm", String.join(", ",
                            com.gummer.launcher.manage.FpsPresets.addedMods(instance))), tr("fps.title"))) return;
                    try {
                        int n = com.gummer.launcher.manage.FpsPresets.removeMods(instance);
                        changed = true;
                        SwingHelper.showMessageDialog(this, tr("fps.removed", n), tr("fps.title"), null, JOptionPane.INFORMATION_MESSAGE);
                        remove.setVisible(false);
                    } catch (IOException ex) {
                        SwingHelper.showErrorDialog(this, tr("fps.failed", String.valueOf(ex.getMessage())), tr("fps.title"));
                    }
                });
                mods.add(remove, "h 32!");
            }
        }
        return c;
    }

    /**
     * 18.11.2026 (власник: «повернення до початкового стану для копій збірок»): картка копії на «Загальне»: повернути
     * до стану на момент копіювання (manage.CopyReset) і скасувати останнє повернення.
     */
    private JPanel helperCard() {
        final JPanel c = card();
        int problems = com.gummer.launcher.manage.BuildDoctor.Badges.of(instance);
        c.add(LookUi.title(problems > 0 ? tr("helper.cardTitleProblems", problems) : tr("helper.cardTitle"), 15f));
        c.add(LookUi.body(tr("helper.cardText"), true), "wmin 0");
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push", "[34!]"));
        row.setOpaque(false);
        JButton go = KidUi.iconButton(problems > 0 ? LookUi.primary(new JButton(tr("helper.cardButton"))) : LookUi.secondary(new JButton(tr("helper.cardButton"))),
                FunIcon.Kind.WRENCH);
        go.putClientProperty("FlatLaf.styleClass", null);
        go.addActionListener(e -> BuildHelperDialog.open(this, launcher, instance, () -> {
            changed = true;
            if (current == MODS) fillMods();
            if (host != null) host.instanceChanged();
        }));
        row.add(go, "h 34!");
        c.add(row, "gaptop 6");
        return c;
    }

    /**
     * 13.12.2026: картка «Модлоадер»: будь-яка версія під версію гри збірки (LoaderChoice). Перед зміною помічник
     * перевіряє моди: кому нова версія не підійде, і пропонує поставити їм старіші версії з Modrinth. У модпаках
     * (Modrinth, CurseForge, імпорт) попередження гаммера і «Повернути версію автора».
     */
    private JPanel loaderCard() {
        final JPanel c = card();
        final com.gummer.launcher.manage.LoaderVersion lv = com.gummer.launcher.manage.LoaderVersion.of(instance);
        final boolean pack = com.gummer.launcher.manage.LoaderChoice.fromAuthor(instance);
        final String author = com.gummer.launcher.manage.LoaderChoice.author(instance);
        c.add(LookUi.title(tr("manage.loader.title", lv.shortTitle()), 15f));
        final JTextArea now = LookUi.body(tr("manage.loader.now", lv.title(), lv.version, lv.game != null ? lv.game : "?"), true);
        c.add(now, "wmin 0");
        if (pack) {
            if (author != null) c.add(LookUi.body(tr("manage.loader.author", lv.title(), author), true), "wmin 0");
            JTextArea warn = LookUi.body(tr("manage.loader.packWarning"), false);
            warn.setForeground(new Color(0xE0B050));
            c.add(warn, "wmin 0, gaptop 4");
        }
        final JComboBox<String> box = new JComboBox<String>(new String[]{tr("manage.loader.loading")});
        box.setEnabled(false);
        box.setMaximumRowCount(15);
        final JButton change = LookUi.primary(new JButton(tr("manage.loader.change")));
        change.putClientProperty("FlatLaf.styleClass", null);
        change.setEnabled(false);
        final JButton back = LookUi.secondary(new JButton(tr("manage.loader.restoreAuthor")));
        back.setToolTipText(author != null ? tr("manage.loader.restoreAuthorTip", lv.title(), author) : null);
        back.setVisible(pack && com.gummer.launcher.manage.LoaderChoice.changedFromAuthor(instance));
        JPanel row = new JPanel(Mig.of("insets 0, gap 8, hidemode 3, fillx", "[grow,fill][][]", "[32!]"));
        row.setOpaque(false);
        row.add(box, "wmin 0, h 32!");
        row.add(change, "h 32!");
        row.add(back, "h 32!");
        c.add(row, "wmin 0, gaptop 6");
        final java.util.List<String> all = new java.util.ArrayList<String>();
        // 13.12.2026 (гаммер: «версія лоадера підгруждається на очах, десь пів секунди. Бісить»): список з пам'яті
        // (LoaderChoice.cached, підтягується у фоні, щойно збірку вибрано в головному вікні) заповнюється одразу, без фону
        final java.util.function.Consumer<com.gummer.launcher.manage.LoaderChoice.Loaded> fill = loaded -> {
            java.util.List<String> list = loaded != null ? loaded.all : java.util.Collections.<String>emptyList();
            String recommended = loaded != null ? loaded.recommended : null;
            box.removeAllItems();
            if (list.isEmpty()) {
                box.addItem(tr("loader.unavailable", lv.title()));
                return;
            }
            all.addAll(list);
            int sel = -1;
            for (int i = 0; i < list.size(); i++) {
                String raw = list.get(i);
                String plain = com.gummer.launcher.manage.LoaderChoice.plain(lv, raw);
                java.util.List<String> marks = new java.util.ArrayList<String>();
                if (plain.equals(lv.version)) {
                    marks.add(tr("manage.loader.markNow"));
                    sel = i;
                }
                if (author != null && plain.equals(author)) marks.add(tr("manage.loader.markAuthor"));
                if (raw.equals(recommended)) marks.add(tr("manage.loader.markRecommended"));
                if (com.gummer.launcher.manage.LoaderChoice.isBeta(raw)) marks.add(tr("manage.loader.markBeta"));
                box.addItem(marks.isEmpty() ? plain : plain + "  (" + String.join(", ", marks) + ")");
            }
            box.setSelectedIndex(Math.max(0, sel));
            box.setEnabled(true);
            change.setEnabled(true);
        };
        com.gummer.launcher.manage.LoaderChoice.Loaded ready = com.gummer.launcher.manage.LoaderChoice.cached(lv);
        if (ready != null) {
            fill.accept(ready);
        } else {
            new SwingWorker<com.gummer.launcher.manage.LoaderChoice.Loaded, Void>() {
                @Override
                protected com.gummer.launcher.manage.LoaderChoice.Loaded doInBackground() {
                    return com.gummer.launcher.manage.LoaderChoice.load(launcher, lv);
                }

                @Override
                protected void done() {
                    com.gummer.launcher.manage.LoaderChoice.Loaded l;
                    try {
                        l = get();
                    } catch (Exception e) {
                        l = null;
                    }
                    fill.accept(l);
                }
            }.execute();
        }
        change.addActionListener(e -> {
            int i = box.getSelectedIndex();
            if (i < 0 || i >= all.size()) return;
            changeLoader(lv, all.get(i), change, () -> {
                com.gummer.launcher.manage.LoaderVersion fresh = com.gummer.launcher.manage.LoaderVersion.of(instance);
                if (fresh != null) now.setText(tr("manage.loader.now", fresh.title(), fresh.version, fresh.game != null ? fresh.game : "?"));
                back.setVisible(pack && com.gummer.launcher.manage.LoaderChoice.changedFromAuthor(instance));
                c.revalidate();
            });
        });
        back.addActionListener(e -> {
            if (author == null) return;
            String raw = author;
            for (String v : all) if (com.gummer.launcher.manage.LoaderChoice.plain(lv, v).equals(author)) raw = v;
            changeLoader(lv, raw, back, () -> {
                com.gummer.launcher.manage.LoaderVersion fresh = com.gummer.launcher.manage.LoaderVersion.of(instance);
                if (fresh != null) now.setText(tr("manage.loader.now", fresh.title(), fresh.version, fresh.game != null ? fresh.game : "?"));
                back.setVisible(false);
                for (int k = 0; k < all.size(); k++) {
                    if (com.gummer.launcher.manage.LoaderChoice.plain(lv, all.get(k)).equals(author)) box.setSelectedIndex(k);
                }
                c.revalidate();
            });
        });
        return c;
    }

    /**
     * Змінити версію модлоадера на {@code raw}: спершу перевірка модів (у фоні), потім вибір гравця. Модам, яким нова
     * версія не підходить, на вибір: «Змінити і підібрати версії модів», «Змінити все одно» чи «Скасувати». Підбір
     * спершу лише шукає старіші версії з Modrinth і показує «Мод 6.0.8 → 0.5.1»; міняється все (модлоадер, моди,
     * вимкнення тих, для кого версії немає) лише після «так» гравця.
     */
    private void changeLoader(final com.gummer.launcher.manage.LoaderVersion lv, final String raw, final JButton button, final Runnable after) {
        final String plain = com.gummer.launcher.manage.LoaderChoice.plain(lv, raw);
        final com.gummer.launcher.manage.LoaderVersion cur = com.gummer.launcher.manage.LoaderVersion.of(instance);
        if (cur != null && plain.equals(cur.version)) return;
        final String was = cur != null ? cur.version : lv.version;
        button.setEnabled(false);
        new SwingWorker<java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash>, Void>() {
            // 13.12.2026: моди, які лаунчер раніше вимкнув чи замінив старішими, а з цією версією вони знову підходять
            java.util.List<com.gummer.launcher.manage.LoaderMemory.Back> backs = java.util.Collections.emptyList();

            @Override
            protected java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> doInBackground() {
                backs = com.gummer.launcher.manage.LoaderMemory.pending(instance, lv.withVersion(plain));
                return com.gummer.launcher.manage.LoaderChoice.check(instance, lv, plain);
            }

            @Override
            protected void done() {
                button.setEnabled(true);
                java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> clashes;
                try {
                    clashes = get();
                } catch (Exception e) {
                    clashes = java.util.Collections.emptyList();
                }
                String title = tr("manage.loader.title", lv.shortTitle());
                String back = backText(backs);
                if (clashes.isEmpty()) {
                    if (!SwingHelper.confirmDialog(InstanceManageDialog.this, tr("manage.loader.confirmOk", lv.title(), was, plain) + back, title)) return;
                    setLoader(lv, raw, plain, after, null, null, backs);
                    return;
                }
                StringBuilder list = new StringBuilder();
                for (com.gummer.launcher.manage.LoaderChoice.Clash k : clashes) {
                    list.append("\n• ").append(tr("manage.loader.clashLine", k.title, lv.title(), k.need));
                }
                Object[] options = {tr("manage.loader.fixMods"), tr("manage.loader.changeAnyway"), tr("button.cancel")};
                int r = JOptionPane.showOptionDialog(InstanceManageDialog.this,
                        tr("manage.loader.confirmClash", lv.title(), was, plain, clashes.size()) + "\n" + list + back,
                        title, JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
                if (r == 1) setLoader(lv, raw, plain, after, null, null, backs);
                else if (r == 0) findVersions(lv, raw, plain, clashes, button, after, backs);
            }
        }.execute();
    }

    /** 13.12.2026: «Ці моди повернуться: ...» для вікна плану, або порожньо. */
    private static String backText(java.util.List<com.gummer.launcher.manage.LoaderMemory.Back> backs) {
        if (backs == null || backs.isEmpty()) return "";
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (com.gummer.launcher.manage.LoaderMemory.Back b : backs) names.add(b.title);
        return "\n\n" + tr("manage.loader.planBack", String.join(", ", names));
    }

    /** Знайти модам старіші версії під нову версію модлоадера (у фоні), показати «стара → нова» і лише тоді міняти. */
    private void findVersions(final com.gummer.launcher.manage.LoaderVersion lv, final String raw, final String plain,
                              final java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> clashes, final JButton button,
                              final Runnable after, final java.util.List<com.gummer.launcher.manage.LoaderMemory.Back> backs) {
        button.setEnabled(false);
        final String title = tr("manage.loader.title", lv.shortTitle());
        new SwingWorker<java.util.List<com.gummer.launcher.manage.LoaderChoice.Candidate>, String>() {
            final java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> left = new java.util.ArrayList<com.gummer.launcher.manage.LoaderChoice.Clash>();

            @Override
            protected java.util.List<com.gummer.launcher.manage.LoaderChoice.Candidate> doInBackground() throws Exception {
                java.util.List<com.gummer.launcher.manage.LoaderChoice.Candidate> found = new java.util.ArrayList<com.gummer.launcher.manage.LoaderChoice.Candidate>();
                for (com.gummer.launcher.manage.LoaderChoice.Clash k : clashes) {
                    publish(k.title);
                    com.gummer.launcher.manage.LoaderChoice.Candidate c = null;
                    try {
                        c = com.gummer.launcher.manage.LoaderChoice.prepare(instance, lv, k, plain);
                    } catch (java.io.IOException ex) {
                        java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Loader fit failed for " + k.title + ": " + ex);
                    }
                    if (c != null) found.add(c);
                    else left.add(k);
                }
                return found;
            }

            @Override
            protected void process(java.util.List<String> chunks) {
                button.setText(tr("manage.loader.fitting", chunks.get(chunks.size() - 1)));
            }

            @Override
            protected void done() {
                button.setText(tr("manage.loader.change"));
                button.setEnabled(true);
                java.util.List<com.gummer.launcher.manage.LoaderChoice.Candidate> found;
                try {
                    found = get();
                } catch (Exception e) {
                    SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("manage.loader.failed", String.valueOf(e.getMessage())), title);
                    return;
                }
                StringBuilder msg = new StringBuilder(tr("manage.loader.planHead", lv.title(), plain));
                if (!found.isEmpty()) {
                    msg.append("\n\n").append(tr("manage.loader.planFound"));
                    for (com.gummer.launcher.manage.LoaderChoice.Candidate c : found) {
                        msg.append("\n• ").append(tr("manage.loader.planLine", c.clash.title, c.fromVersion, c.toVersion));
                    }
                    msg.append("\n\n").append(tr("manage.loader.planWorlds"));
                }
                java.util.List<String> none = new java.util.ArrayList<String>(), site = new java.util.ArrayList<String>();
                for (com.gummer.launcher.manage.LoaderChoice.Clash k : left) {
                    if (k.siteOnly != null) site.add(tr("manage.loader.planSiteLine", k.title, k.siteOnly.displayName));
                    else none.add(k.title);
                }
                if (!site.isEmpty()) {
                    msg.append("\n\n").append(tr("manage.loader.planSite"));
                    for (String s : site) msg.append("\n• ").append(s);
                }
                if (!none.isEmpty()) {
                    msg.append("\n\n").append(tr("manage.loader.planDisable", String.join(", ", none), lv.title(), plain));
                }
                msg.append(backText(backs));
                Object[] options = {tr("manage.loader.planGo"), tr("button.cancel")};
                int r = JOptionPane.showOptionDialog(InstanceManageDialog.this, msg.toString(), title, JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE, null, options, options[1]);
                if (r != 0) {
                    for (com.gummer.launcher.manage.LoaderChoice.Candidate c : found) c.discard();
                    return;
                }
                setLoader(lv, raw, plain, after, found, left, backs);
            }
        }.execute();
    }

    /**
     * Записати версію модлоадера, повернути моди, яким вона знову підходить (13.12.2026, {@link
     * com.gummer.launcher.manage.LoaderMemory}), поставити знайдені версії модів і вимкнути ті, для кого версії немає;
     * підсумок. Модам, для яких старіша версія є лише на сайті CurseForge, потім вікно «Скачай з CurseForge».
     */
    private void setLoader(final com.gummer.launcher.manage.LoaderVersion lv, String raw, final String plain, Runnable after,
                           java.util.List<com.gummer.launcher.manage.LoaderChoice.Candidate> found,
                           java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> left,
                           java.util.List<com.gummer.launcher.manage.LoaderMemory.Back> backs) {
        final String title = tr("manage.loader.title", lv.shortTitle());
        try {
            com.gummer.launcher.manage.LoaderChoice.set(instance, raw);
        } catch (java.io.IOException ex) {
            if (found != null) for (com.gummer.launcher.manage.LoaderChoice.Candidate c : found) c.discard();
            SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("manage.loader.failed", String.valueOf(ex.getMessage())), title);
            return;
        }
        final com.gummer.launcher.manage.LoaderVersion target = lv.withVersion(plain);
        java.util.List<String> back = com.gummer.launcher.manage.LoaderMemory.restore(instance, backs);
        java.util.List<String> fitted = new java.util.ArrayList<String>(), failed = new java.util.ArrayList<String>();
        if (found != null) {
            for (com.gummer.launcher.manage.LoaderChoice.Candidate c : found) {
                try {
                    java.io.File dest = com.gummer.launcher.manage.LoaderChoice.apply(c);
                    com.gummer.launcher.manage.LoaderMemory.older(instance, c.clash, dest, c.fromVersion, target);
                    fitted.add(tr("manage.loader.planLine", c.clash.title, c.fromVersion, c.toVersion));
                } catch (java.io.IOException ex) {
                    failed.add(c.clash.title);
                }
            }
        }
        java.util.List<String> off = new java.util.ArrayList<String>();
        final java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> site = new java.util.ArrayList<com.gummer.launcher.manage.LoaderChoice.Clash>();
        if (left != null) {
            for (com.gummer.launcher.manage.LoaderChoice.Clash k : left) {
                try {
                    com.gummer.launcher.manage.InstanceMods.setEnabled(instance, k.mod, false);
                    com.gummer.launcher.manage.LoaderMemory.off(instance, k, target);
                    off.add(k.title);
                    if (k.siteOnly != null) site.add(k);
                } catch (java.io.IOException ex) {
                    failed.add(k.title);
                }
            }
        }
        changed = true;
        modsShown = null;
        if (current == MODS) fillMods();
        if (host != null) host.instanceChanged();
        after.run();
        StringBuilder msg = new StringBuilder(tr("manage.loader.done", lv.title(), plain));
        if (!back.isEmpty()) msg.append("\n\n").append(tr("manage.loader.backDone", String.join(", ", back)));
        if (!fitted.isEmpty()) msg.append("\n\n").append(tr("manage.loader.fitted", String.join("; ", fitted)));
        if (!off.isEmpty()) msg.append("\n\n").append(tr("manage.loader.disabled", String.join(", ", off)));
        if (!failed.isEmpty()) msg.append("\n\n").append(tr("manage.loader.applyFailed", String.join(", ", failed)));
        if (!site.isEmpty()) msg.append("\n\n").append(tr("manage.loader.siteNext"));
        SwingHelper.showMessageDialog(InstanceManageDialog.this, msg.toString(), title, null,
                failed.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        if (!site.isEmpty()) fromSite(site, target);
    }

    /**
     * 13.12.2026 (гаммер: «Нехай знаходить, просто кнопка "встановити" буде вести на сайт»): старіші версії модів, які
     * автор дозволяє качати лише з сайту CurseForge: вікно «Скачай з CurseForge», потім перевірка модлоадера по jar.
     * Підходить: стає замість вимкненого мода; ні: мод лишається вимкненим, і гравець бачить чому.
     */
    private void fromSite(final java.util.List<com.gummer.launcher.manage.LoaderChoice.Clash> site,
                          final com.gummer.launcher.manage.LoaderVersion target) {
        final String title = tr("manage.loader.title", target.shortTitle());
        new SwingWorker<Void, Void>() {
            final java.util.List<String> ok = new java.util.ArrayList<String>(), notFit = new java.util.ArrayList<String>(),
                    skipped = new java.util.ArrayList<String>();

            @Override
            protected Void doInBackground() throws Exception {
                java.util.List<com.gummer.launcher.curseforge.CurseBrowse.Pick> picks = new java.util.ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
                for (com.gummer.launcher.manage.LoaderChoice.Clash k : site) picks.add(k.siteOnly);
                java.io.File dir = com.gummer.launcher.manage.InstanceMods.modsDir(instance);
                java.util.Map<com.gummer.launcher.curseforge.CurseBrowse.Pick, java.io.File> got =
                        com.gummer.launcher.curseforge.CurseBrowse.fetchFromSite(picks, dir, instance.getTitle());
                for (com.gummer.launcher.manage.LoaderChoice.Clash k : site) {
                    java.io.File part = got.get(k.siteOnly);
                    if (part == null) {
                        skipped.add(k.title);
                        continue;
                    }
                    try {
                        if (com.gummer.launcher.manage.LoaderChoice.applySite(instance, k, part, target) != null) {
                            ok.add(tr("manage.loader.planSiteLine", k.title, k.siteOnly.displayName));
                        } else {
                            notFit.add(k.siteOnly.displayName);
                        }
                    } catch (java.io.IOException ex) {
                        skipped.add(k.title);
                    }
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (Exception e) {
                    java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Loader site files: " + e);
                }
                changed = true;
                modsShown = null;
                if (current == MODS) fillMods();
                if (host != null) host.instanceChanged();
                StringBuilder msg = new StringBuilder();
                if (!ok.isEmpty()) msg.append(tr("manage.loader.siteDone", String.join("; ", ok)));
                if (!notFit.isEmpty()) msg.append(msg.length() > 0 ? "\n\n" : "").append(tr("manage.loader.siteNotFit", String.join(", ", notFit), target.title()));
                if (!skipped.isEmpty()) msg.append(msg.length() > 0 ? "\n\n" : "").append(tr("manage.loader.siteSkipped", String.join(", ", skipped)));
                if (msg.length() > 0) {
                    SwingHelper.showMessageDialog(InstanceManageDialog.this, msg.toString(), title, null,
                            notFit.isEmpty() && skipped.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    /** Збережена попередня версія гри: повернутись або прибрати ({@link com.gummer.launcher.manage.GamePrevious}). */
    private JPanel previousCard() {
        final com.gummer.launcher.manage.GamePrevious.Info info = com.gummer.launcher.manage.GamePrevious.of(instance);
        final String date = new SimpleDateFormat("d MMMM yyyy", SharedLocale.getLocale()).format(new java.util.Date(info.at));
        final JPanel c = card();
        c.add(LookUi.title(tr("previous.title"), 15f));
        c.add(LookUi.body(tr("previous.text", info.game, date), true), "wmin 0");
        c.add(LookUi.body(tr(info.spare ? "previous.temp" : "previous.keep", com.gummer.launcher.manage.GamePrevious.KEEP_DAYS), true), "wmin 0");
        final JButton back = KidUi.iconButton(LookUi.primary(new JButton(tr("previous.back", info.game))), FunIcon.Kind.BACK);
        final JButton del = LookUi.secondary(new JButton(tr("previous.delete")));
        back.putClientProperty("FlatLaf.styleClass", null);
        del.putClientProperty("FlatLaf.styleClass", null);
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[][]push", "[34!]"));
        row.setOpaque(false);
        row.add(back, "h 34!");
        row.add(del, "h 34!");
        c.add(row, "gaptop 6");
        Long known = com.gummer.launcher.manage.GamePrevious.cachedSize(instance);
        if (known != null) del.setText(tr("previous.deleteSize", size(known)));
        else new SwingWorker<Long, Void>() {
            @Override
            protected Long doInBackground() {
                return com.gummer.launcher.manage.GamePrevious.size(instance);
            }

            @Override
            protected void done() {
                try {
                    del.setText(tr("previous.deleteSize", size(get())));
                } catch (Exception ignored) {
                    // без розміру
                }
            }
        }.execute();
        back.addActionListener(e -> {
            String now = InstanceCopies.minecraftVersionOf(instance);
            if (!SwingHelper.confirmDialog(this, tr("previous.backConfirm", info.game, date, now), tr("previous.title"))) return;
            previousTask(() -> com.gummer.launcher.manage.GamePrevious.back(launcher, instance), name -> {
                changed = false; // список перечитає copyCreated
                dispose();
                host.copyCreated(name);
                notifySuccess(tr("previous.done", info.game));
            });
        });
        del.addActionListener(e -> {
            if (!SwingHelper.confirmDialog(this, tr(info.spare ? "previous.deleteConfirm" : "previous.deleteConfirmKeep", info.game), tr("previous.title"))) return;
            previousTask(() -> {
                com.gummer.launcher.manage.GamePrevious.discard(instance);
                return null;
            }, x -> {
                Container in = c.getParent();
                if (in == null) return;
                in.remove(c);
                in.revalidate();
                in.repaint();
            });
        });
        return c;
    }

    private void previousTask(java.util.concurrent.Callable<String> job, final java.util.function.Consumer<String> done) {
        final com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(job);
        ObservableFuture<String> future = new ObservableFuture<String>(task, new com.skcraft.concurrency.DefaultProgress(-1, tr("previous.working")));
        ProgressDialog.showProgress(this, future, tr("previous.title"), tr("previous.working"));
        SwingHelper.addErrorDialogCallback(this, future);
        future.addListener(() -> {
            try {
                done.accept(task.get());
            } catch (Exception ignored) {
                // помилку показав addErrorDialogCallback, збірка лишилась як була
            }
        }, SwingExecutor.INSTANCE);
    }

    private JPanel copyResetCard() {
        final JPanel c = card();
        c.add(LookUi.title(tr("copyReset.title"), 15f));
        c.add(LookUi.body(tr("copyReset.text"), true), "wmin 0");
        final JPanel row = com.gummer.launcher.look.WrapRow.panel(); // 18.12.2026 (тест 1.46 (10)): кнопки переносяться, а не розпирають сторінку
        row.setOpaque(false);
        c.add(row, "gaptop 6, wmin 0");
        final JButton go = LookUi.secondary(new JButton(tr("copyReset.go")));
        go.addActionListener(e -> {
            go.setEnabled(false);
            new SwingWorker<com.gummer.launcher.manage.CopyReset.Plan, Void>() {
                @Override
                protected com.gummer.launcher.manage.CopyReset.Plan doInBackground() throws Exception {
                    return com.gummer.launcher.manage.CopyReset.plan(instance);
                }

                @Override
                protected void done() {
                    go.setEnabled(true);
                    final com.gummer.launcher.manage.CopyReset.Plan plan;
                    try {
                        plan = get();
                    } catch (Exception ex) {
                        SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("copyReset.failed", String.valueOf(ex.getMessage())), tr("copyReset.title"));
                        return;
                    }
                    if (plan.isEmpty()) {
                        SwingHelper.showMessageDialog(InstanceManageDialog.this, tr("copyReset.nothing"), tr("copyReset.title"), null, JOptionPane.INFORMATION_MESSAGE);
                        return;
                    }
                    if (!SwingHelper.confirmDialog(InstanceManageDialog.this, tr("copyReset.confirm", instance.getTitle(), plan.restore.size(),
                            plan.enable.size() + plan.disable.size(), plan.remove.size()), tr("copyReset.title"))) return;
                    final com.google.common.util.concurrent.ListenableFuture<List<String>> task =
                            launcher.getExecutor().submit(() -> com.gummer.launcher.manage.CopyReset.apply(instance, plan));
                    ProgressDialog.showProgress(InstanceManageDialog.this, new ObservableFuture<List<String>>(task, new com.skcraft.concurrency.ProgressObservable() {
                                @Override
                                public double getProgress() {
                                    return -1;
                                }

                                @Override
                                public String getStatus() {
                                    return tr("copyReset.working", instance.getTitle());
                                }
                            }),
                            tr("copyReset.title"), tr("copyReset.working", instance.getTitle()));
                    task.addListener(() -> {
                        try {
                            List<String> lost = task.get();
                            changed = true;
                            String msg = tr("copyReset.done", instance.getTitle());
                            if (!lost.isEmpty()) msg += "\n\n" + tr("copyReset.lost", String.join(", ", lost.subList(0, Math.min(10, lost.size()))));
                            List<String> skipped = plan.notDownloaded; // 17.12.2026: моди «лише з сайту», які гравець не скачав
                            if (!skipped.isEmpty()) msg += "\n\n" + tr("copyReset.notDownloaded", String.join(", ", skipped.subList(0, Math.min(10, skipped.size()))));
                            SwingHelper.showMessageDialog(InstanceManageDialog.this, msg, tr("copyReset.title"), null,
                                    lost.isEmpty() && skipped.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                            dispose();
                        } catch (Exception ex) {
                            if (MrpackUpdateFlow.cancelled(ex)) return;
                            Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                            SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("copyReset.failed", String.valueOf(t.getMessage())), tr("copyReset.title"));
                        }
                    }, SwingExecutor.INSTANCE);
                }
            }.execute();
        });
        com.gummer.launcher.look.WrapRow.add(row, go);
        if (com.gummer.launcher.manage.CopyReset.hasBackup(instance)) {
            JButton undo = LookUi.secondary(new JButton(tr("copyReset.undo")));
            undo.addActionListener(e -> {
                if (!SwingHelper.confirmDialog(this, tr("copyReset.undoConfirm", instance.getTitle()), tr("copyReset.title"))) return;
                try {
                    com.gummer.launcher.manage.CopyReset.restore(instance);
                    changed = true;
                    dispose();
                } catch (IOException ex) {
                    SwingHelper.showErrorDialog(this, tr("copyReset.failed", String.valueOf(ex.getMessage())), tr("copyReset.title"));
                }
            });
            com.gummer.launcher.look.WrapRow.add(row, undo);
        }
        return c;
    }

    /**
     * 17.11.2026: картка модпака Modrinth на «Загальне»: версія, «Оновити до ...» (перевірка у фоні), «Повернути».
     * 16.12.2026 (гаммер: «А курсфордж?»): і модпака CurseForge, тож назва сайту в текстах картки за джерелом збірки.
     */
    private JPanel modpackCard() {
        final JPanel c = card();
        com.fasterxml.jackson.databind.JsonNode info = com.gummer.launcher.modrinth.MrpackPacks.info(instance);
        // 21.12.2026: і збірки зі «Спільноти» (HubPack)
        // 26.12.2026: і збірки серверів ГК хоста (HostPack)
        final boolean server = com.gummer.launcher.modrinth.HostPack.is(info);
        final String own = server ? "mrpack.host." : "mrpack.hub.";
        final boolean hub = server || com.gummer.launcher.modrinth.HubPack.is(info);
        final String site = info != null && "curseforge".equals(info.path("source").asText(null)) ? "CurseForge" : "Modrinth";
        c.add(LookUi.title(hub ? tr(own + "title") : tr("mrpack.card.title", site), 15f));
        String number = info == null ? "?" : info.path("versionNumber").asText(info.path("versionId").asText("?"));
        final JTextArea state = LookUi.body(tr("mrpack.card.version", number) + " " + tr("mrpack.card.checking"), true);
        c.add(state, "wmin 0");
        // 09.12.2026: смужка, поки шукаємо нову версію збірки (місце лишається, нічого не стрибає)
        c.add(com.gummer.launcher.look.Loading.stripWhile(state, tr("mrpack.card.checking")), "h 6!, gaptop 4");
        final JPanel row = com.gummer.launcher.look.WrapRow.panel(); // 18.12.2026 (тест 1.46 (10)): кнопки переносяться, а не розпирають сторінку
        row.setOpaque(false);
        c.add(row, "gaptop 6, wmin 0, hidemode 3");
        final String backup = com.gummer.launcher.modrinth.MrpackUpdate.backupVersion(instance);
        if (backup != null) {
            JButton back = LookUi.secondary(new JButton(tr("mrpack.card.rollback", backup)));
            back.addActionListener(e -> MrpackUpdateFlow.rollback(this, launcher, instance, i -> {
                dispose();
                if (host != null) host.buildUpdated(i);
            }));
            com.gummer.launcher.look.WrapRow.add(row, back);
        }
        final String shown = number;
        new SwingWorker<com.gummer.launcher.modrinth.MrpackUpdate.Check, Void>() {
            @Override
            protected com.gummer.launcher.modrinth.MrpackUpdate.Check doInBackground() throws Exception {
                return com.gummer.launcher.modrinth.MrpackUpdate.check(instance);
            }

            @Override
            protected void done() {
                com.gummer.launcher.modrinth.MrpackUpdate.Check ch;
                try {
                    ch = get();
                } catch (Exception e) {
                    state.setText(tr("mrpack.card.version", shown) + " " + (hub ? tr(own + "checkFailed") : tr("mrpack.card.checkFailed", site)));
                    return;
                }
                if (ch == null) return;
                String text = tr("mrpack.card.version", shown) + " ";
                if (ch.gone) {
                    text += tr(own + "gone");
                } else if (ch.newest != null) {
                    text += tr("mrpack.card.newer", ch.newest.number);
                    final com.gummer.launcher.manage.ModrinthBrowse.PackVersion target = ch.newest;
                    JButton go = LookUi.primary(new JButton(tr("mrpack.card.update", target.number)));
                    go.putClientProperty("FlatLaf.styleClass", null);
                    go.addActionListener(e -> MrpackUpdateFlow.start(InstanceManageDialog.this, launcher, instance, target, i -> {
                        dispose();
                        if (host != null) host.buildUpdated(i);
                    }));
                    com.gummer.launcher.look.WrapRow.add(row, go, 0);
                } else if (!hub || ch.otherGame == null) { // у «Спільноті» новіша може бути лише для іншої гри
                    text += tr("mrpack.card.latest");
                }
                if (ch.otherGame != null) text += " " + tr(hub ? own + "otherGame" : "mrpack.card.otherGame", ch.otherGame.number, ch.otherGame.game(), site);
                if (ch.current != null) {
                    // 18.11.2026: повернути збірку до стану після встановлення модпака (з резервною копією)
                    final com.gummer.launcher.manage.ModrinthBrowse.PackVersion cur = ch.current;
                    // 18.12.2026 (тест 1.46 (9), 104: «нашо там дві кнопки «Повернути до початкового стану»?»): у копії модпака
                    // поруч картка «Початковий стан копії», тож обидві кнопки кажуть, до чого саме повертають
                    JButton reset = LookUi.secondary(new JButton(tr(instance.isCopy() ? "mrpack.card.resetCopy" : "mrpack.card.reset")));
                    reset.setToolTipText(tr("mrpack.card.resetTip"));
                    reset.addActionListener(e -> MrpackUpdateFlow.reset(InstanceManageDialog.this, launcher, instance, cur, i -> {
                        dispose();
                        if (host != null) host.buildUpdated(i);
                    }));
                    com.gummer.launcher.look.WrapRow.add(row, reset);
                }
                state.setText(text);
                c.revalidate();
                c.repaint();
            }
        }.execute();
        return c;
    }

    private void rename(String title, String original) {
        instance.setCustomTitle(title);
        if (title != null) {
            instance.setTitle(title);
        } else if (InstanceCopies.builtInTitleOf(instance) != null) {
            instance.setTitle(InstanceCopies.builtInTitleOf(instance)); // копія, версія, завантажувач, модпак Modrinth
        } else if (original != null) {
            instance.setTitle(original);
        } // інакше назву зі списку модпаків поверне перечитування списку
        Persistence.commitAndForget(instance);
        headTitle.setText(instance.getTitle());
        changed = true;
        toast(tr("manage.name.saved"));
    }

    /** Чи є що ставити: збірку не встановлено або чекає оновлення. */
    public static boolean needsInstall(Instance instance) {
        // 17.12.2026 (тест 1.46): копія і збірка після зміни версії готові, гра докачується при першому запуску,
        // тож «Встановити без запуску» для них не показуємо
        return instance != null && !InstanceCopies.awaitsFirstLaunch(instance) && (!instance.isInstalled() || instance.isUpdatePending());
    }

    /** 23.12.2026: про цю збірку щойно сказано («повернуто до версії 2», «оновлено до ...»): друге «Оновлено» зайве. */
    static volatile String toldAlready;

    /**
     * 17.11.2026: встановити чи оновити збірку без запуску гри (вирішено: «дозволь просто встановити збірку/версію,
     * не заходячи одразу на сервер»). Той самий Updater, що перед запуском, але без входу в акаунт і без гри.
     * done викликається на потоці інтерфейсу після успіху.
     */
    public static void installOnly(final Window owner, final Launcher launcher, final Instance instance, final Runnable done) {
        if (instance == null || Fetch.refuse(instance)) return;
        final boolean wasInstalled = instance.isInstalled();
        // 28.11.2026: перше встановлення без гри теж з опитувальником «Що додамо в гру?» (раніше лише перед «Грати»)
        com.gummer.launcher.ui.UiHooks.AfterInstall after = null;
        if (!wasInstalled && !launcher.getInstances().isOffline()) {
            after = NewBuildQuiz.ask(owner, launcher, instance);
            if (after == com.gummer.launcher.ui.UiHooks.CANCEL) return;
            if (after instanceof com.gummer.launcher.ui.UiHooks.Redirect) {
                // ваніль з модами: замість ванілі ставиться та сама версія з завантажувачем
                installOnly(owner, launcher, ((com.gummer.launcher.ui.UiHooks.Redirect) after).target(), done);
                return;
            }
            if (after instanceof NewBuildQuiz.Chosen) ((NewBuildQuiz.Chosen) after).play = false; // майстер питає про гру на останній сторінці
        }
        final com.gummer.launcher.ui.UiHooks.AfterInstall afterInstall = after;
        final boolean said = instance.getName().equals(toldAlready);
        toldAlready = null;
        com.skcraft.launcher.update.Updater updater = new com.skcraft.launcher.update.Updater(launcher, instance);
        updater.setOnline(true);
        ManageFollow.closeFor(instance); // вікно тримало б старі дані збірки
        final Fetch.Mark mark = Fetch.mark();
        final ObservableFuture<Instance> future = Fetch.start(owner, launcher, instance.getTitle(), instance, false, updater, updater,
                SharedLocale.tr("launcher.updatingTitle"), SharedLocale.tr("launcher.updatingStatus", instance.getTitle()));
        com.gummer.launcher.install.Downloads.Job job = com.gummer.launcher.install.Downloads.of(instance);
        if (job != null) job.onRetry(() -> installOnly(Fetch.alive(owner), launcher, instance, done));
        future.addListener(() -> Fetch.then(mark, () -> {
            try {
                future.get();
            } catch (Exception e) {
                Fetch.errors(owner, future, instance.getTitle());
                return;
            }
            Runnable finish = () -> {
                if (Fetch.quiet()) Fetch.ready(instance);
                else if (!said) showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.SUCCESS,
                        SharedLocale.tr(wasInstalled ? "manage.install.updated" : "manage.install.done", instance.getTitle()));
                if (done != null) done.run();
            };
            if (afterInstall != null) afterInstall.run(Fetch.alive(owner), instance, finish);
            else finish.run();
        }), SwingExecutor.INSTANCE);
    }

    /** 17.11.2026: «Дублювати» в меню збірки: встановлена збірка, яку можна копіювати (не StalDayZ). */
    public static boolean canQuickCopy(Instance instance) {
        // 17.12.2026 (тест 1.46, гаммер: ваніль «чомусь не можна дублювати»): копія, що чекає першого запуску, теж готова
        return instance != null && InstanceCopies.ready(instance) && InstanceCopies.canCopy(instance)
                && !com.gummer.launcher.manage.InstanceMods.packModsLocked(instance);
    }

    /**
     * 17.11.2026 (власник: «у встановлених гравець міг натиснути пкм -> дублювати (зробити копію прямо там, швидко).
     * Але не для сталдейзу»): копія в один клац з тим, що «Копія» у вікні «Збірка» бере за замовчуванням (моди,
     * налаштування, ресурспаки; світи ні, вони бувають на гігабайти). created отримує назву нової збірки.
     */
    public static void quickCopy(final Window owner, final Launcher launcher, final Instance instance,
                                 final java.util.function.Consumer<String> created) {
        if (!canQuickCopy(instance) || Fetch.refuse(instance)) return;
        String base = com.skcraft.launcher.swing.InstanceTableModel.isNamed(instance) ? instance.getTitle()
                : InstanceCopies.kindTitleOf(instance);
        final String title = SharedLocale.tr("manage.copy.defaultTitle", base);
        final InstanceCopies.Copier copier = new InstanceCopies.Copier(launcher, instance, title,
                EnumSet.of(InstanceCopies.Part.MODS, InstanceCopies.Part.SETTINGS, InstanceCopies.Part.PACKS));
        final com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(copier);
        ObservableFuture<String> future = new ObservableFuture<String>(task, copier);
        ProgressDialog.showProgress(owner, future, SharedLocale.tr("manage.copy.progressTitle"), SharedLocale.tr("manage.copy.preparing"));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                com.gummer.launcher.manage.BuildFolders.besides(com.gummer.launcher.manage.BuildFolders.keyOf(instance), name);
                String shown = InstanceCopies.cleanTitle(title);
                showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.SUCCESS,
                        SharedLocale.tr("manage.copy.quickDone", shown != null ? shown : title));
                if (created != null) created.accept(name);
            } catch (Exception ignored) {
                // помилку показав addErrorDialogCallback, недороблену копію Copier прибрав
            }
        }, SwingExecutor.INSTANCE);
    }

    private void makeCopy(String title, EnumSet<InstanceCopies.Part> parts) {
        final InstanceCopies.Copier copier = new InstanceCopies.Copier(launcher, instance, title, parts);
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(copier);
        ObservableFuture<String> future = new ObservableFuture<String>(task, copier);
        ProgressDialog.showProgress(this, future, tr("manage.copy.progressTitle"), tr("manage.copy.preparing"));
        SwingHelper.addErrorDialogCallback(this, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                com.gummer.launcher.manage.BuildFolders.besides(com.gummer.launcher.manage.BuildFolders.keyOf(instance), name);
                changed = false; // список перечитає copyCreated
                dispose();
                toast(tr("manage.copy.created", InstanceCopies.cleanTitle(title) != null ? InstanceCopies.cleanTitle(title)
                        : tr("manage.copy.defaultTitle", InstanceCopies.kindTitleOf(instance))));
                if (host != null) host.copyCreated(name);
            } catch (Exception ignored) {
                // помилку показав addErrorDialogCallback, недороблену копію Copier прибрав
            }
        }, SwingExecutor.INSTANCE);
    }

    // ------------------------------------------------------------------ Моди

    private JPanel modsPage() {
        JPanel p = sub();
        // 18.12.2026 (тест 1.46 (2), 42, гаммер: «Налаштування збірки ваніла раст - моди "це ваніла ... модів нема"»):
        // у Vanilla (Rust) моди є (каталог Horizon), тут кнопка в те саме вікно, що й кнопка «Моди» біля «Запуску»
        if (instance.isHorizon()) {
            JPanel c = card();
            c.add(LookUi.title(tr("manage.mods.title"), 15f));
            c.add(LookUi.body(tr("manage.mods.horizon"), true), "wmin 0");
            JButton open = LookUi.primary(new JButton(tr("manage.mods.horizonOpen")));
            open.addActionListener(e -> HorizonModsDialog.open(this, launcher, instance));
            c.add(open, "gaptop 8");
            p.add(c);
            return tabbed(MODS, p, null, null, null);
        }
        if (instance.isVanillaLike()) {
            JPanel c = card();
            c.add(LookUi.title(tr("manage.mods.title"), 15f));
            // 29.12.2026 (гаммер: «2 топ»): замість глухого кута збірка з модлоадером і тими самими світами
            final Instance base = FriendPlayDialog.loaderFor(launcher, com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance));
            if (base == null) {
                c.add(LookUi.body(tr("manage.mods.vanilla"), true), "wmin 0");
            } else {
                String loader = InstanceCopies.kindTitleOf(base);
                c.add(LookUi.body(tr("manage.mods.vanillaMove", loader), true), "wmin 0");
                JButton go = LookUi.primary(new JButton(tr("friend.vanillaMake", loader)));
                go.addActionListener(e -> withMods(base));
                c.add(go, "gaptop 8, h 38!, growx 0");
            }
            p.add(c);
            return tabbed(MODS, p, null, null, null);
        }
        optionalCard = card();
        optionalCard.add(LookUi.title(tr("manage.mods.optionalTitle"), 15f));
        optionalCard.add(LookUi.body(tr("manage.mods.optionalHint"), true), "wmin 0");
        optionalCard.add(optionalList, "wmin 0, gaptop 6");
        optionalCard.setVisible(false);
        p.add(optionalCard, "hidemode 3");

        JPanel c = card();
        JPanel head = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow][][][][]", "[]"));
        head.setOpaque(false);
        head.add(LookUi.title(tr("manage.mods.title"), 15f));
        // 13.12.2026 (тікет #357): «Повернути оновлення від ДД.ММ», поки набір з «Оновити все» можна повернути
        LookUi.secondary(batchBack);
        batchBack.addActionListener(e -> rollbackBatch());
        refreshBatchBack();
        head.add(batchBack, "hidemode 3");
        // 17.11.2026: «Оновити все (N)», з'являється, коли Modrinth знайшов новіші версії своїх модів гравця
        LookUi.primary(updateAll);
        // 02.12.2026 (власник: «"Оновити все" ... з'являється на очах»): фонова перевірка (бейдж оновлень, UpdateBadges,
        // з файлу збірки) уже знає, скільки своїх модів мають оновлення: кнопка стоїть з першого кадру з тим самим текстом,
        // одразу кольорова (сіра на мить теж миготіла); натиснута, поки рядки ще не готові, нічого не робить. Рідко число
        // уточниться чи кнопка зникне після перевірки.
        com.gummer.launcher.manage.UpdateBadges.Info knownUpd = com.gummer.launcher.manage.UpdateBadges.of(instance);
        boolean presetUpd = knownUpd != null && knownUpd.mods > 0;
        updateAll.setText(tr("manage.mods.updateAll", presetUpd ? knownUpd.mods : 0));
        updateAll.setVisible(presetUpd);
        updateAll.addActionListener(e -> {
            if (!pendingUpdates.isEmpty()) updateMods(new ArrayList<ModRow>(pendingUpdates.keySet()));
        });
        head.add(updateAll, "hidemode 3");
        head.add(addButton(MODS, InstanceMods.modsDir(instance), "jar", "zip"));
        head.add(folderButton(tr("manage.openFolder"), InstanceMods.modsDir(instance)));
        c.add(head, "wmin 0");
        String hint = instance.isBuiltIn() ? "manage.mods.hint"
                : InstanceMods.packModsLocked(instance) ? "manage.mods.hintModpack" : "manage.mods.hintPack";
        c.add(LookUi.body(tr(hint), true), "wmin 0");
        c.add(LookUi.body(tr("manage.side.legend"), true), "wmin 0, gaptop 4"); // 17.11.2026: що значать позначки

        // пошук і лічильник «Увімкнено N з M»
        modsSearch.putClientProperty("JTextField.placeholderText", tr("manage.mods.search"));
        modsSearch.putClientProperty("JTextField.showClearButton", true);
        modsSearch.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                filterMods();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                filterMods();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                filterMods();
            }
        });
        JPanel tools = new JPanel(Mig.of("insets 0, gap 10, fillx", "[grow,fill][][][]", "[32!]"));
        tools.setOpaque(false);
        tools.add(modsSearch, "wmin 0, h 32!");
        // 26.11.2026 (власник: «автоматизована гра з другом ... максимально юзер френдлі для новачка/дитини»): помічник
        // ставить і сам налаштовує мод для гри поруч чи через інтернет (FriendPlayDialog); у збірках GummerCraft немає
        if (com.gummer.launcher.manage.FriendPlay.availability(instance) == com.gummer.launcher.manage.FriendPlay.Availability.OK) {
            JButton friend = LookUi.secondary(new JButton(tr("friend.button")));
            friend.setToolTipText(tr("friend.buttonTip"));
            friend.setFocusable(false);
            friend.addActionListener(e -> {
                FriendPlayDialog.open(this, launcher, instance, () -> select(IMPEX), null);
                changed = true;
                modsShown = null;
                fillMods();
            });
            tools.add(friend, "h 32!");
        }
        // 25.11.2026 (власник: «"останні додані", щоб можна було глянути останні додані моди (сортування за назвою/за
        // датою)»): нові спершу за датою появи файлу в теці (InstanceMods.Mod#added); вибір запам'ятовується
        modsSort.addItem(tr("manage.mods.sortName"));
        modsSort.addItem(tr("manage.mods.sortDate"));
        // 25.11.2026 (власник: «третю - "є оновлення", щоб гравець сам побачив, які моди треба оновити, а не скролив все
        // підряд»): лише моди з позначкою «оновлення». Не запам'ятовується: наступного разу список відкривається повністю
        modsSort.addItem(tr("manage.mods.sortUpdates"));
        modsSort.setSelectedIndex(modsByDate() ? 1 : 0);
        modsSort.setFocusable(false);
        modsSort.addActionListener(e -> {
            if (modsUpdatesOnly()) {
                filterMods();
                return;
            }
            boolean date = modsSort.getSelectedIndex() == 1;
            if (date == modsByDate()) {
                filterMods(); // повернення з «Є оновлення»: порядок той самий, лише показати всі
                return;
            }
            com.gummer.launcher.prefs.LauncherPrefs.set(PREF_MODS_SORT, date ? "date" : "name");
            modsShown = null;
            fillMods();
        });
        tools.add(modsSort, "h 32!");
        modsCount.setForeground(pal.text3);
        modsCount.setFont(modsCount.getFont().deriveFont(12f));
        // 06.12.2026 (гаммер: «"Увімкнено: Н з Н" з'являється за мілісекунду і суне "пошук мода" "гра з другом" та
        // "сортування" вліво, туди, де вони мали бути з самого початку»): лічильник мав нульову ширину, поки рядки модів
        // не прочитані (до 1,2 с на 207 модах), а потім розсував ряд на 113 px. Тепер у нього постійна ширина під
        // найдовший з його текстів, а число ставиться одразу зі списку файлів (fillMods)
        modsCount.setHorizontalAlignment(SwingConstants.RIGHT);
        tools.add(modsCount, "w " + modsCountWidth() + "!");
        c.add(tools, "wmin 0, gaptop 8, hidemode 3");
        c.add(modsList, "wmin 0, gaptop 6");
        p.add(c);
        // 17.11.2026: моди з Modrinth на підвкладці «Знайти моди»: Fabric, Quilt, Forge, NeoForge, їхні копії і модпаки
        // GummerCraft; не Vanilla і не StalDayZ (його сервер звіряє моди)
        if (com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance) != null) {
            modsBrowse = new Browse(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, InstanceMods.modsDir(instance), this::fillMods);
            if (modsBrowse.cart != null) {
                // смуга під прокруткою, а не в ній: її видно з будь-якого місця списку; лише на вкладці пошуку
                final JPanel south = new JPanel(new BorderLayout());
                south.setOpaque(false);
                south.add(new ModCartUi.Bar(modsBrowse.cart, modsBrowse::openCart));
                south.setVisible(false);
                final Browse b = modsBrowse;
                b.addHierarchyListener(e -> {
                    if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) south.setVisible(b.isShowing());
                });
                pageHolders[MODS].add(south, BorderLayout.SOUTH);
            }
        }
        // 17.11.2026: модпаки під цю ж гру і завантажувач (ставляться окремою збіркою); лише розділи Fabric, Quilt,
        // Forge, NeoForge і їхні копії
        Browse packs = modsBrowse != null && com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK, instance) != null
                ? new Browse(com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK, null, () -> { }) : null;
        // 26.11.2026 (власник: «Набори модів» у «Керуванні збіркою», «робимо вже»): готові набори між «Мої моди» і
        // «Знайти моди»; лише там, де моди веде гравець (не GummerCraft і не StalDayZ)
        ModSetsPage sets = modsBrowse != null && com.gummer.launcher.manage.ModSets.available(instance)
                ? new ModSetsPage(this, instance, () -> {
                    FriendPlayDialog.open(this, launcher, instance, () -> select(IMPEX), null);
                    changed = true;
                    modsShown = null;
                    fillMods();
                }, fpsCard(), () -> {
                    changed = true;
                    modsShown = null;
                    fillMods();
                }) : null;
        return tabbed(MODS, p, modsBrowse, "manage.tab.mineMods", "manage.tab.findMods", packs, "manage.tab.modpacks", sets, "manage.tab.sets");
    }

    private final JTextField modsSearch = com.gummer.launcher.look.SearchFocus.of(new JTextField());
    private final JComboBox<String> modsSort = new JComboBox<String>();
    /** 25.11.2026: порядок «Моїх модів» ({@code launcher-ui.json}): name або date (нові спершу). */
    private static final String PREF_MODS_SORT = "modsSort";

    private static boolean modsByDate() {
        return "date".equals(com.gummer.launcher.prefs.LauncherPrefs.getString(PREF_MODS_SORT, "name"));
    }

    /** 25.11.2026: вибрано «Є оновлення» (показати лише моди, для яких знайдено новішу версію). */
    private boolean modsUpdatesOnly() {
        return modsSort.getSelectedIndex() == 2;
    }
    private final JLabel modsCount = new JLabel();

    /** Ширина лічильника модів: найдовший з його текстів (число до 9999), щоб зміна тексту не рухала ряд. */
    private int modsCountWidth() {
        java.awt.FontMetrics fm = modsCount.getFontMetrics(modsCount.getFont());
        int w = 0;
        for (String t : new String[]{tr("manage.mods.count", 9999, 9999), tr("manage.mods.updatesShown", 9999),
                tr("manage.mods.checking"), tr("manage.mods.notFound"), tr("manage.mods.noUpdates")}) {
            w = Math.max(w, fm.stringWidth(t));
        }
        return Math.min(w + 4, 220);
    }
    private final List<ModRow> modRows = new ArrayList<ModRow>();
    /** Підпис вмісту списку модів: файли (назва, розмір, дата) і вибір необов'язкових модів. */
    private String modsSignature(List<InstanceMods.Mod> mods, List<InstanceMods.Optional> optionals) {
        StringBuilder b = new StringBuilder();
        for (InstanceMods.Mod m : mods) {
            b.append(m.file.getName()).append('|').append(m.file.length()).append('|').append(m.file.lastModified())
                    .append('|').append(m.source).append('\n');
        }
        for (InstanceMods.Optional o : optionals) b.append(o.name).append('=').append(o.selected).append('\n');
        return b.toString();
    }

    private String modsShown;

    /** Повернення на «Моди»: перебудувати список, лише якщо щось змінилось (див. {@link #show}). */
    private void fillModsIfChanged() {
        if (instance.isVanillaLike()) return;
        if (modsShown != null && modsShown.equals(modsSignature(InstanceMods.list(instance), InstanceMods.optionals(instance)))) return;
        fillMods();
    }

    private void fillMods() {
        if (instance.isVanillaLike()) return;
        optionalList.removeAll();
        List<InstanceMods.Optional> optionals = InstanceMods.optionals(instance);
        for (final InstanceMods.Optional o : optionals) {
            final JCheckBox box = check(o.name, o.selected);
            JPanel row = rowPanel();
            row.add(box, "wmin 0");
            if (!o.description.isEmpty()) {
                JLabel d = small(o.description);
                row.add(d, "wmin 0, gapleft 26, newline");
            }
            box.addActionListener(e -> {
                try {
                    InstanceMods.setOptional(instance, o.name, box.isSelected());
                    changed = true;
                    toast(tr("manage.mods.optionalSaved"));
                } catch (IOException ex) {
                    box.setSelected(!box.isSelected());
                    SwingHelper.showErrorDialog(this, tr("manage.mods.saveFailed"), tr("errorTitle"), ex);
                }
            });
            optionalList.add(row, "wmin 0");
        }
        if (optionalCard != null) optionalCard.setVisible(!optionals.isEmpty());
        optionalList.revalidate();

        // моди: файли одразу, назви, описи й іконки з jar у фоні (200 модів читаються секунду-дві)
        final int gen = ++modsGen; // старі незакінчені читання і порції рядків більше нічого не показують
        final List<InstanceMods.Mod> mods = InstanceMods.list(instance);
        modsShown = modsSignature(mods, optionals);
        modsList.removeAll();
        modRows.clear();
        pendingUpdates.clear();
        // 02.12.2026: не ховати на час перечитування (кнопка зникала і з'являлась на очах); поки рядки не готові,
        // pendingUpdates порожній, і натискання нічого не робить
        if (mods.isEmpty()) updateAll.setVisible(false);
        modsSearch.getParent().setVisible(mods.size() > 6);
        // 06.12.2026: «Увімкнено N з M» одразу зі списку файлів, не чекаючи назв і описів з jar
        int on = 0;
        for (InstanceMods.Mod m : mods) if (m.enabled) on++;
        if (!mods.isEmpty() && !modsUpdatesOnly()) modsCount.setText(tr("manage.mods.count", on, mods.size()));
        if (mods.isEmpty()) {
            modsList.add(small(tr(instance.isBuiltIn() || instance.isInstalled() ? "manage.mods.empty" : "manage.mods.notInstalled")), "wmin 0");
            modsCount.setText("");
            modsList.revalidate();
            modsList.repaint();
            return;
        }
        // 24.11.2026 (власник: «всі списки мають оновлюватись без підгрузок»): назви, описи й іконки вже прочитані
        // (попереднє відкриття або фонове читання, що стартує з відкриттям вікна, див. prefetchMods): список одразу,
        // без «Завантаження...»
        List<Object[]> ready = new ArrayList<Object[]>(mods.size());
        for (InstanceMods.Mod m : mods) {
            com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.peek(m.file);
            Image icon = info == null ? null : MOD_ICONS.get(modIconKey(m.file));
            if (info == null || icon == null) {
                ready = null;
                break;
            }
            ready.add(new Object[]{m, info, icon == NO_ICON ? null : icon});
        }
        // 14.12.2026: збережена попередня версія мода ще не прочитана: хай читає фон, а не рядок у потоці інтерфейсу
        if (ready != null && !com.gummer.launcher.manage.ModRollback.warmed(mods.get(0).file.getParentFile())) ready = null;
        java.util.concurrent.CompletableFuture<List<Object[]>> read = modsPrefetch;
        boolean prefetchFits = read != null && modsShown.equals(modsPrefetchSig);
        // 01.12.2026: фонове читання ще шукає позначки (warmModLookups): краще мить почекати, ніж рядки, що скачуть
        if (ready != null && !(prefetchFits && !read.isDone())) {
            showModRows(ready, gen);
            return;
        }
        // 06.12.2026 (гаммер: «хоча б якийсь "індикатор завантаження"»): замість рядка «Завантаження...» сірі заглушки
        // рядків модів з відблиском, стільки, скільки помітно у вікні: рядки приходять на їхнє місце
        com.gummer.launcher.look.Loading.fill(modsList, Math.min(mods.size(), 8), MOD_ROW_H, ICON, "wmin 0");
        modsList.revalidate();
        modsList.repaint();
        if (!prefetchFits) {
            read = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                List<Object[]> rows = readModRows(mods);
                warmModLookups(rows);
                return rows;
            });
        }
        read.whenComplete((rows, err) -> SwingUtilities.invokeLater(() -> {
            if (gen != modsGen) return;
            if (err != null) {
                modsShown = null; // наступне повернення на вкладку спробує ще раз
                modsList.removeAll();
                Throwable cause = err instanceof java.util.concurrent.CompletionException && err.getCause() != null ? err.getCause() : err;
                modsList.add(small(String.valueOf(cause.getMessage())), "wmin 0");
                modsList.revalidate();
                modsList.repaint();
                return;
            }
            showModRows(rows, gen);
        }));
    }

    /** Номер останнього заповнення списку модів: відповіді старих читань і порцій рядків відкидаються. */
    private int modsGen;
    /** Фонове читання модів, що стартує з відкриттям вікна (prefetchMods), і підпис теки, для якої воно. */
    private volatile java.util.concurrent.CompletableFuture<List<Object[]>> modsPrefetch;
    private volatile String modsPrefetchSig;
    /**
     * Скільки рядків модів додається за одну подію потоку інтерфейсу (решта наступними, щоб вікно не завмирало): перша
     * порція трохи більша за видиму частину списку, далі більшими.
     */
    private static final int MOD_ROWS_FIRST = 16, MOD_ROWS_CHUNK = 32;
    /** Приблизна висота рядка мода (іконка, назва, опис, рядок файлу): для заглушок, поки рядки читаються. */
    private static final int MOD_ROW_H = 64;

    /** Назви, описи й іконки з jar (паралельно, порядок списку зберігається). Не з потоку інтерфейсу. */
    private static List<Object[]> readModRows(List<InstanceMods.Mod> mods) {
        // 17.11.2026: jar читаються паралельно (опис і іконка з кожного), порядок списку зберігається
        long t0 = System.nanoTime();
        List<Object[]> out = mods.parallelStream().map(m -> {
            com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
            return new Object[]{m, info, modIcon(m.file, info)};
        }).collect(java.util.stream.Collectors.toList());
        if (!mods.isEmpty()) com.gummer.launcher.manage.ModRollback.warm(mods.get(0).file.getParentFile()); // 14.12.2026: «Повернути ...»
        java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Mods list: " + out.size()
                + " jar read in " + (System.nanoTime() - t0) / 1000000 + " ms");
        return out;
    }

    /**
     * 24.11.2026: з відкриттям вікна моди збірки читаються у фоні, поки гравець ще на «Загальне», тож «Моди» потім
     * показуються одразу. Кеш ModInfo і іконок спільний, повторне читання того самого файлу нічого не коштує.
     */
    private void prefetchMods() {
        if (instance.isVanillaLike() || closedPack() || modsPrefetch != null) return;
        // 06.12.2026: плани «Наборів модів» (і картки «Хочеш шейдери?») теж з відкриттям вікна, а не з першим показом
        // «Моди» чи «Шейдери»: тоді плитки і картка будуються вже з написами, без очікування в потоці інтерфейсу
        if (com.gummer.launcher.manage.ModSets.available(instance)) {
            com.gummer.launcher.manage.ModSets.prefetch(instance);
            prefetchOptiFine();
        }
        java.util.concurrent.CompletableFuture<List<Object[]>> f = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            List<InstanceMods.Mod> mods = InstanceMods.list(instance);
            modsPrefetchSig = modsSignature(mods, InstanceMods.optionals(instance));
            List<Object[]> rows = readModRows(mods);
            warmModLookups(rows);
            return rows;
        });
        modsPrefetch = f;
    }

    /**
     * 14.12.2026 (замір: плитка OptiFine з'являлась через ~0,6 с після відкриття «Шейдери» і штовхала сторінку на 178 px):
     * список OptiFine (одна сторінка, пам'ятається годину) теж з відкриттям вікна, лише якщо плитку буде показано.
     */
    private void prefetchOptiFine() {
        final String mc = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        if (mc == null) return;
        MOD_LOOKUPS.submit(() -> {
            String loader = optiFineLoader(); // і модпаки на Forge (RLCraft), не лише чисті збірки Forge
            if (loader == null) return null;
            com.gummer.launcher.manage.ModSets.Group g = com.gummer.launcher.manage.ModSets.planAsync(instance,
                    com.gummer.launcher.manage.ModSets.SHADERS).get().group("shaderMod");
            if (g == null || g.state == com.gummer.launcher.manage.ModSets.State.HAVE) return null;
            if (com.gummer.launcher.manage.OptiFineGet.present(instance)) return null;
            return com.gummer.launcher.manage.OptiFineGet.find(mc, loader);
        });
    }

    /** Завантажувач збірки для OptiFine («forge», «neoforge») або null. */
    private String optiFineLoader() {
        com.gummer.launcher.manage.LoaderVersion lv = com.gummer.launcher.manage.LoaderVersion.of(instance);
        String loader = lv != null ? lv.loader : instance.isForgeLike()
                ? (com.gummer.launcher.forge.ForgeVersions.kindOf(instance) == com.gummer.launcher.forge.ForgeVersions.Kind.FORGE ? "forge" : "neoforge") : null;
        return "forge".equals(loader) || "neoforge".equals(loader) ? loader : null;
    }

    /** 01.12.2026: найдовше, скільки список модів чекає на позначки з мережі, перш ніж показатись без них. */
    private static final long MOD_LOOKUP_WAIT_MS = 1500;
    private static final java.util.concurrent.ExecutorService MOD_LOOKUPS = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "GummerCraft mod tags");
        t.setDaemon(true);
        return t;
    });

    /**
     * 01.12.2026 (власник: «налаштування збірки - моди - і всі позначки на модах (клієнт сервер і ще якісь елементи)
     * підгружаються на очах і скачуть»): сторони модів, сторінки «Сайт мода» і оновлення шукаються одразу з відкриттям
     * вікна, три запити паралельно, а не після показу рядків. Знайдене лягає в кеші ({@code ModSides}, {@code ModPages},
     * {@code ModUpdates}), і рядок мода бере його при створенні, тож з'являється вже з усіма позначками. Чекаємо не
     * довше {@value #MOD_LOOKUP_WAIT_MS} мс: без мережі список показується без позначок, а пізні відповіді, як і
     * раніше, додаються після. Не з потоку інтерфейсу.
     */
    private void warmModLookups(List<Object[]> rows) {
        long t0 = System.nanoTime();
        final List<File> all = new ArrayList<File>(), noUrl = new ArrayList<File>(), own = new ArrayList<File>();
        final String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
        java.util.Set<String> packMods = packModPaths();
        for (Object[] r : rows) {
            InstanceMods.Mod m = (InstanceMods.Mod) r[0];
            all.add(m.file);
            if (((com.gummer.launcher.manage.ModInfo) r[1]).url == null) noUrl.add(m.file);
            if (updatable(m, packMods)) own.add(m.file);
        }
        List<java.util.concurrent.Future<?>> jobs = new ArrayList<java.util.concurrent.Future<?>>();
        jobs.add(MOD_LOOKUPS.submit(() -> com.gummer.launcher.manage.ModSides.lookup(all)));
        if (!noUrl.isEmpty()) jobs.add(MOD_LOOKUPS.submit(() -> {
            com.gummer.launcher.manage.ModPages.resolve(noUrl);
            return null;
        }));
        if (!own.isEmpty() && game != null && loaders != null) {
            jobs.add(MOD_LOOKUPS.submit(() -> com.gummer.launcher.manage.ModUpdates.check(own, game, loaders)));
        }
        long deadline = System.nanoTime() + MOD_LOOKUP_WAIT_MS * 1000000L;
        for (java.util.concurrent.Future<?> j : jobs) {
            try {
                j.get(Math.max(0, deadline - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                break; // решта докінчиться у фоні, позначки додадуться після показу
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
                // без цієї позначки
            }
        }
        java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Mods list: tags looked up in "
                + (System.nanoTime() - t0) / 1000000 + " ms");
    }

    /** Шляхи модів, які оновлює сам модпак Modrinth (mods/ім'я малими літерами). */
    private java.util.Set<String> packModPaths() {
        // 17.11.2026: моди модпака Modrinth оновлює сам модпак («Оновити до ...» на «Загальне»)
        return instance.isMrpack() ? com.gummer.launcher.modrinth.MrpackUpdate.packPaths(instance) : java.util.Collections.<String>emptySet();
    }

    /** Чи перевіряти оновлення мода: лише свої моди гравця, не з модпака. */
    private static boolean updatable(InstanceMods.Mod m, java.util.Set<String> packMods) {
        return lockable(m, packMods) && !com.gummer.launcher.manage.ModLock.locked(m.file);
    }

    /** 24.12.2026: мод, який лаунчер уміє оновлювати, тобто йому можна сказати «Не оновлювати цей мод». */
    private static boolean lockable(InstanceMods.Mod m, java.util.Set<String> packMods) {
        return m.source == InstanceMods.Source.OWN && !packMods.contains(("mods/" + m.name).toLowerCase(Locale.ROOT));
    }

    /**
     * Рядки модів у список. 24.11.2026: перші {@value #MOD_ROWS_FIRST} одразу, решта порціями наступними подіями: на
     * збірці зі 196 модами створення і розкладка всіх рядків разом тримали вікно ~0,1-0,15 с.
     */
    private void showModRows(final List<Object[]> byName, final int gen) {
        final List<Object[]> rows = new ArrayList<Object[]>(byName);
        if (modsByDate()) { // нові спершу; однакова дата: за назвою, як прийшло
            rows.sort((a, b) -> Long.compare(((InstanceMods.Mod) b[0]).added, ((InstanceMods.Mod) a[0]).added));
        }
        modsList.removeAll();
        final String q = modsSearch.getText().trim().toLowerCase(Locale.ROOT);
        // 01.12.2026: оновлення, які вже знайдено (warmModLookups чи фонова перевірка бейджа), позначаються одразу в рядку
        final String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
        final java.util.Set<String> packMods = game != null && loaders != null ? packModPaths() : java.util.Collections.<String>emptySet();
        final int[] at = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (gen != modsGen) return;
            final boolean firstChunk = at[0] == 0;
            int to = Math.min(rows.size(), at[0] + (at[0] == 0 ? MOD_ROWS_FIRST : MOD_ROWS_CHUNK));
            for (int k = at[0]; k < to; k++) {
                Object[] r = rows.get(k);
                ModRow row = new ModRow((InstanceMods.Mod) r[0], (com.gummer.launcher.manage.ModInfo) r[1], (Image) r[2]);
                if (game != null && loaders != null && lockable(row.mod, packMods)) row.offerLock();
                if (game != null && loaders != null && updatable(row.mod, packMods)) {
                    com.gummer.launcher.manage.ModUpdates.Update u = com.gummer.launcher.manage.ModUpdates.peek(row.mod.file, game, loaders);
                    if (u != null) {
                        pendingUpdates.put(row, u);
                        row.setUpdate(u);
                    }
                }
                if (!q.isEmpty() && !row.matches(q)) row.setVisible(false); // пошук уже введено: без миготіння
                modRows.add(row);
                modsList.add(row, "wmin 0, hidemode 3"); // схований пошуком рядок не займає місця
            }
            at[0] = to;
            if (firstChunk) settleNow(modsList); // 14.12.2026: видимі рядки одразу з остаточною висотою
            if (to < rows.size()) {
                modsList.revalidate();
                modsList.repaint();
                SwingUtilities.invokeLater(step[0]);
                return;
            }
            if (!pendingUpdates.isEmpty()) showUpdateAll();
            filterMods();
            loadSides();
            loadUpdates(); // 17.11.2026: паралельно з позначками сторін, а не після них (кнопка «Оновити все» на ~1 с раніше)
            loadPages();
            modsList.revalidate();
            modsList.repaint();
        };
        step[0].run();
    }

    private SwingWorker<?, ?> sidesLoader;
    private final JButton updateAll = com.gummer.launcher.look.Loading.autoDots(new JButton()); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
    /** 13.12.2026: «Повернути оновлення від ДД.ММ» (набір з «Оновити все», {@link com.gummer.launcher.manage.ModRollback#batch}). */
    private final JButton batchBack = new JButton();

    /** 13.12.2026: показати чи сховати {@link #batchBack}. */
    private void refreshBatchBack() {
        com.gummer.launcher.manage.ModRollback.Batch b = com.gummer.launcher.manage.ModRollback.batch(instance);
        batchBack.setVisible(b != null);
        if (b != null) {
            batchBack.setText(tr("manage.mods.batchBack", new java.text.SimpleDateFormat("dd.MM").format(new java.util.Date(b.time)), b.entries.size()));
            batchBack.setToolTipText(tr("manage.mods.batchBackTip"));
        }
    }

    /**
     * 13.12.2026 (тікети #357, #403): повернути набір оновлень з «Оновити все» або попередню версію одного мода. Спершу
     * план з перевіркою залежностей ({@link com.gummer.launcher.manage.ModRollback#plan}): що повернеться разом і що не
     * повернеться (з причиною), гравець підтверджує.
     */
    private void rollbackPlan(java.util.List<com.gummer.launcher.manage.ModRollback.Entry> roots, boolean wholeBatch) {
        com.gummer.launcher.manage.ModRollback.Plan plan = com.gummer.launcher.manage.ModRollback.plan(instance, roots);
        if (plan.isEmpty()) {
            JOptionPane.showMessageDialog(this, tr("manage.mods.backBlocked", com.gummer.launcher.crash.CrashDialog.skippedText(plan)),
                    tr("manage.mods.backTitle"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        StringBuilder list = new StringBuilder();
        for (com.gummer.launcher.manage.ModRollback.Entry e : plan.entries) {
            String now = com.gummer.launcher.manage.ModInfo.of(e.current).version;
            list.append("• ").append(e.title().replaceFirst(" [^ ]+$", "")).append(' ').append(now != null ? now : "?")
                    .append(" → ").append(e.shownVersion()).append('\n');
        }
        String text = tr("manage.mods.backConfirm", list.toString().trim())
                + (plan.entries.size() > roots.size() ? "\n\n" + tr("manage.mods.backWith") : "")
                + (plan.blocked.isEmpty() ? "" : "\n\n" + tr("manage.mods.backSkipped", com.gummer.launcher.crash.CrashDialog.skippedText(plan)))
                + (wholeBatch ? "" : "\n\n" + tr("mods.lock.auto"));
        if (JOptionPane.showConfirmDialog(this, text, tr("manage.mods.backTitle"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            java.util.List<String> done = com.gummer.launcher.manage.ModRollback.rollback(plan, !wholeBatch);
            if (wholeBatch) com.gummer.launcher.manage.ModRollback.batchDone(instance);
            com.gummer.launcher.manage.UpdateBadges.recheck(instance, null);
            changed = true;
            fillMods();
            refreshBatchBack();
            toast(tr("manage.mods.backDone", done.size()));
        } catch (IOException ex) {
            SwingHelper.showErrorDialog(this, tr("manage.mods.backFailed", String.valueOf(ex.getMessage())), tr("errorTitle"), ex);
        }
    }

    private void rollbackBatch() {
        com.gummer.launcher.manage.ModRollback.Batch b = com.gummer.launcher.manage.ModRollback.batch(instance);
        if (b == null) {
            refreshBatchBack();
            return;
        }
        rollbackPlan(b.entries, true);
    }
    /** Підпис унизу вікна (про перетягування файлів) і смужка прогресу оновлення модів. */
    private final JLabel footerHint = new JLabel();
    private final JProgressBar footerBar = new JProgressBar();
    private String footerIdleText = "";
    private Timer footerReset;

    /** Показати хід роботи внизу вікна; done &lt; 0 - без смужки. */
    private void footerProgress(String text, int done, int total) {
        if (footerReset != null) footerReset.stop();
        footerHint.setText(text);
        footerHint.setForeground(pal.text);
        footerHint.setToolTipText(text);
        footerBar.setVisible(done >= 0);
        if (done >= 0) {
            footerBar.setMaximum(Math.max(1, total));
            footerBar.setValue(done);
        }
        footerHint.getParent().revalidate();
    }

    /** Підсумок на кілька секунд, потім знову звичайний підпис. */
    private void footerDone(String text) {
        footerProgress(text, -1, 0);
        footerHint.setForeground(pal.success);
        footerReset = new Timer(8000, e -> {
            footerHint.setText(footerIdleText);
            footerHint.setToolTipText(null);
            footerHint.setForeground(pal.text3);
        });
        footerReset.setRepeats(false);
        footerReset.start();
    }
    /** Рядки, для яких на Modrinth є новіша версія (лише моди, поставлені гравцем). */
    private final java.util.Map<ModRow, com.gummer.launcher.manage.ModUpdates.Update> pendingUpdates =
            new java.util.LinkedHashMap<ModRow, com.gummer.launcher.manage.ModUpdates.Update>();
    private SwingWorker<?, ?> updatesLoader;
    /** 25.11.2026: оновлення модів ще шукаються (для «Є оновлення»: «Шукаю оновлення...», а не «Оновлень немає»). */
    private boolean updatesChecking;

    /**
     * 17.11.2026: новіші версії своїх модів гравця (Modrinth за sha1, два запити на весь список), у фоні після позначок.
     * Моди модпака не перевіряються: їх оновлює модпак.
     */
    private SwingWorker<?, ?> pagesLoader;

    /**
     * 29.11.2026 (власник: «в списку модів гравця варто додавати лінки на ці моди модрінту або курсфорджу, якщо це
     * можливо»): модам без адреси в jar «Сайт мода» веде на сторінку того самого файлу на Modrinth чи CurseForge
     * ({@link com.gummer.launcher.manage.ModPages}), з'являється, щойно знайдеться.
     */
    private void loadPages() {
        if (pagesLoader != null) pagesLoader.cancel(true);
        final List<ModRow> rows = new ArrayList<ModRow>();
        final List<File> files = new ArrayList<File>();
        for (ModRow r : modRows) {
            if (r.info.url != null || r.page != null) continue;
            rows.add(r);
            files.add(r.mod.file);
        }
        if (files.isEmpty()) return;
        final int gen = modsGen;
        SwingWorker<java.util.Map<File, String>, Void> w = new SwingWorker<java.util.Map<File, String>, Void>() {
            @Override
            protected java.util.Map<File, String> doInBackground() throws Exception {
                return com.gummer.launcher.manage.ModPages.resolve(files);
            }

            @Override
            protected void done() {
                if (isCancelled() || gen != modsGen) return;
                try {
                    java.util.Map<File, String> got = get();
                    for (ModRow r : rows) {
                        String url = got.get(r.mod.file);
                        if (url != null) r.showPage(url);
                    }
                } catch (Exception ignored) {
                    // без мережі просто без посилань
                }
            }
        };
        pagesLoader = w;
        w.execute();
    }

    private void loadUpdates() {
        if (updatesLoader != null) updatesLoader.cancel(true);
        updatesChecking = false;
        final String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
        if (game == null || loaders == null) {
            pendingUpdates.clear();
            updateAll.setVisible(false);
            return;
        }
        final List<ModRow> rows = new ArrayList<ModRow>();
        final List<File> files = new ArrayList<File>();
        final java.util.Set<String> packMods = packModPaths();
        for (ModRow r : modRows) {
            if (!updatable(r.mod, packMods)) continue;
            rows.add(r);
            files.add(r.mod.file);
        }
        if (files.isEmpty()) {
            pendingUpdates.clear();
            updateAll.setVisible(false);
            return;
        }
        // 17.11.2026: фонова перевірка (бейдж у списку) уже знає, що оновлення є: кнопка одразу, поки уточнюється список.
        // 01.12.2026: якщо оновлення вже позначено з кешу (showModRows), кнопка «Оновити все» вже стоїть
        com.gummer.launcher.manage.UpdateBadges.Info known = com.gummer.launcher.manage.UpdateBadges.of(instance);
        // 02.12.2026: якщо кнопка вже стоїть («Оновити все (N)» з першого кадру), текст не міняти на «Перевіряю»
        if (pendingUpdates.isEmpty() && known != null && known.mods > 0 && !updateAll.isVisible()) {
            updateAll.setText(tr("manage.mods.checking"));
            updateAll.setEnabled(false);
            updateAll.setVisible(true);
            updateAll.getParent().revalidate();
        }
        SwingWorker<java.util.Map<File, com.gummer.launcher.manage.ModUpdates.Update>, Void> w =
                new SwingWorker<java.util.Map<File, com.gummer.launcher.manage.ModUpdates.Update>, Void>() {
            @Override
            protected java.util.Map<File, com.gummer.launcher.manage.ModUpdates.Update> doInBackground() {
                return com.gummer.launcher.manage.ModUpdates.check(files, game, loaders);
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                updatesChecking = false;
                try {
                    java.util.Map<File, com.gummer.launcher.manage.ModUpdates.Update> m = get();
                    boolean changed = false;
                    for (ModRow r : rows) {
                        if (!modRows.contains(r)) continue;
                        com.gummer.launcher.manage.ModUpdates.Update u = com.gummer.launcher.manage.ModLock.locked(r.mod.file) ? null : m.get(r.mod.file); // замкнули, поки перевірялось
                        if (u == null) {
                            // 01.12.2026: позначене з кешу оновлення вже поставлено чи відкликано: позначку прибрати
                            if (pendingUpdates.remove(r) != null) changed |= r.clearUpdate();
                            continue;
                        }
                        pendingUpdates.put(r, u);
                        changed |= r.setUpdate(u);
                    }
                    showUpdateAll();
                    if (modsUpdatesOnly()) filterMods(); // «Є оновлення»: показати знайдене
                    // 24.11.2026: без оновлень 196 рядків не перекладаються вдруге (~0,1 с завмирання)
                    if (changed) {
                        modsList.revalidate();
                        modsList.repaint();
                    }
                } catch (Exception ignored) {
                    // без оновлень (позначене з кешу лишається)
                    showUpdateAll();
                    if (modsUpdatesOnly()) filterMods();
                }
            }
        };
        updatesLoader = w;
        updatesChecking = true;
        w.execute();
    }

    private void showUpdateAll() {
        updateAll.setText(tr("manage.mods.updateAll", pendingUpdates.size()));
        updateAll.setEnabled(true);
        updateAll.setVisible(!pendingUpdates.isEmpty());
        updateAll.getParent().revalidate();
    }

    /**
     * 18.11.2026 (власник: «список змін і для модів» «хороша ідея»): перед оновленням показати, що написали автори
     * модів про нові версії (ModUpdates.changelog, у фоні, по 6 модів паралельно), і оновити лише після «Оновити».
     */
    private void updateMods(final List<ModRow> rows) {
        if (rows.isEmpty()) return;
        final String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
        final List<ModRow> have = new ArrayList<ModRow>();
        for (ModRow r : rows) if (pendingUpdates.get(r) != null) have.add(r);
        if (have.isEmpty()) return;
        updateAll.setEnabled(false);
        updateAll.setText(tr("manage.mods.changelogLoading"));
        footerProgress(tr("manage.mods.changelogLoading"), 0, 1);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                List<java.util.concurrent.Future<String>> parts = new ArrayList<java.util.concurrent.Future<String>>();
                for (ModRow r : have) {
                    final com.gummer.launcher.manage.ModUpdates.Update u = pendingUpdates.get(r);
                    final String name = r.info.name;
                    parts.add(com.gummer.launcher.manage.ModrinthBrowse.POOL.submit(() -> {
                        String log = com.gummer.launcher.manage.ModUpdates.changelog(u, game, loaders);
                        if (log.length() > 3000) log = log.substring(0, 3000) + "\n...";
                        return "▶ " + name + "   " + u.currentNumber + " → " + u.versionNumber + "\n\n" + log;
                    }));
                }
                StringBuilder sb = new StringBuilder();
                for (java.util.concurrent.Future<String> f : parts) {
                    String t;
                    try {
                        t = f.get(30, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (Exception e) {
                        t = null;
                    }
                    if (t != null) sb.append(sb.length() > 0 ? "\n\n\n" : "").append(t);
                }
                return sb.toString();
            }

            @Override
            protected void done() {
                String text;
                try {
                    text = get();
                } catch (Exception e) {
                    text = "";
                }
                footerProgress(footerIdleText, -1, 0); // назад до звичайної підказки внизу
                footerHint.setForeground(pal.text3);
                if (!confirmModUpdates(have.size(), text)) {
                    showUpdateAll();
                    return;
                }
                doUpdateMods(have);
            }
        }.execute();
    }

    /** Вікно «Оновити модів: N?» зі списком змін; true - оновлювати. */
    private boolean confirmModUpdates(int count, String changelog) {
        LookTheme.Palette p = LookTheme.palette();
        JPanel panel = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        panel.setOpaque(false);
        panel.add(LookUi.title(tr("manage.mods.changelogConfirm", count), 15f), "wmin 0");
        panel.add(LookUi.title(tr("manage.mods.changelogTitle"), 13f), "wmin 0, gaptop 4");
        JTextArea log = new JTextArea(changelog.isEmpty() ? tr("mrpack.update.noChangelog") : changelog);
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setOpaque(false);
        log.setForeground(p.text2);
        log.setFont(log.getFont().deriveFont(12f));
        log.setCaretPosition(0);
        JScrollPane ls = new JScrollPane(log, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        ls.setBorder(BorderFactory.createEmptyBorder());
        ls.setOpaque(false);
        ls.getViewport().setOpaque(false);
        ls.getVerticalScrollBar().setUnitIncrement(20);
        panel.add(ls, "wmin 0, w 480!, hmax 320");
        Object[] options = {tr("manage.mods.changelogGo"), tr("button.cancel")};
        LookUi.freeze(panel);
        return JOptionPane.showOptionDialog(this, panel, tr("manage.mods.changelogWindow"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]) == 0;
    }

    /** Оновити вибрані моди (по одному, у фоні), потім перечитати список і сказати, що не так із залежностями. */
    private void doUpdateMods(final List<ModRow> rows) {
        if (rows.isEmpty()) return;
        final String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
        final List<com.gummer.launcher.manage.ModUpdates.Update> todo = new ArrayList<com.gummer.launcher.manage.ModUpdates.Update>();
        for (ModRow r : rows) {
            com.gummer.launcher.manage.ModUpdates.Update u = pendingUpdates.get(r);
            if (u != null) todo.add(u);
            r.updating();
        }
        updateAll.setEnabled(false);
        updateAll.setText(tr("manage.mods.updating"));
        footerProgress(tr("manage.mods.progress", 0, todo.size(), todo.isEmpty() ? "" : todo.get(0).file.getName()), 0, todo.size());
        final List<String> missing = java.util.Collections.synchronizedList(new ArrayList<String>());
        final List<String> conflicts = java.util.Collections.synchronizedList(new ArrayList<String>());
        final List<String> loaderOld = java.util.Collections.synchronizedList(new ArrayList<String>());
        new SwingWorker<int[], Object[]>() {
            @Override
            protected void process(List<Object[]> chunks) {
                Object[] last = chunks.get(chunks.size() - 1);
                footerProgress(tr("manage.mods.progress", last[0], todo.size(), last[1]), (Integer) last[0], todo.size());
            }

            @Override
            protected int[] doInBackground() throws Exception {
                int ok = 0, failed = 0, n = 0;
                final long batchStart = System.currentTimeMillis();
                // 15.12.2026 (тікет #442): до 1.13 спершу моди, потім їхні бібліотеки
                for (com.gummer.launcher.manage.ModUpdates.Update u : com.gummer.launcher.manage.LegacyDeps.order(todo, game, loaders)) {
                    publish(new Object[][]{{n++, u.file.getName()}});
                    try {
                        com.gummer.launcher.manage.ModUpdates.apply(u, game, loaders, missing, conflicts);
                        ok++;
                    } catch (IOException e) {
                        failed++;
                        // 25.11.2026 (тікет #122): жодна новіша версія не йде під завантажувач збірки: сказати гравцю чому
                        if (e instanceof com.gummer.launcher.manage.ModUpdates.LoaderTooOld
                                || e instanceof com.gummer.launcher.manage.LegacyDeps.HeldBack) loaderOld.add(e.getLocalizedMessage());
                        java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.WARNING,
                                "Mod update failed: " + u.file.getName(), e);
                    }
                }
                // 13.12.2026 (тікет #357): кілька оновлень разом: запам'ятати набір, щоб після вильоту повернути все одним кліком
                if (ok >= 2) com.gummer.launcher.manage.ModRollback.markBatch(InstanceMods.modsDir(instance), batchStart);
                return new int[]{ok, failed};
            }

            @Override
            protected void done() {
                int[] r = {0, todo.size()};
                try {
                    r = get();
                } catch (Exception ignored) {
                    // нижче покаже, що не вдалося
                }
                changed = true;
                fillMods();
                refreshBatchBack();
                com.gummer.launcher.manage.UpdateBadges.recheck(instance, null); // 17.11.2026: бейдж оновлень у списку
                String result = r[1] == 0 ? tr("manage.mods.updated", r[0]) : tr("manage.mods.updatedPartly", r[0], r[1]);
                toast(result);
                footerDone(tr("manage.mods.progressDone", result));
                java.util.List<String> warn = new ArrayList<String>();
                if (!missing.isEmpty()) warn.add(tr("manage.mods.updateDepsMissing", String.join(", ", missing), game));
                if (!conflicts.isEmpty()) warn.add(tr("manage.mods.updateDepsConflict", String.join(", ", conflicts)));
                if (!loaderOld.isEmpty()) warn.add(String.join("\n", loaderOld));
                if (!warn.isEmpty()) {
                    JOptionPane.showMessageDialog(InstanceManageDialog.this, String.join("\n\n", warn),
                            tr("manage.browse.depsTitle"), JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    /** 17.11.2026: де працює кожен мод (Modrinth за хешем файлу, решта з опису мода), у фоні після показу списку. */
    private void loadSides() {
        if (sidesLoader != null) sidesLoader.cancel(true);
        final List<ModRow> rows = new ArrayList<ModRow>(modRows);
        final List<File> files = new ArrayList<File>();
        for (ModRow r : rows) files.add(r.mod.file);
        SwingWorker<java.util.Map<File, com.gummer.launcher.manage.ModSides.Side>, Void> w =
                new SwingWorker<java.util.Map<File, com.gummer.launcher.manage.ModSides.Side>, Void>() {
            @Override
            protected java.util.Map<File, com.gummer.launcher.manage.ModSides.Side> doInBackground() {
                return com.gummer.launcher.manage.ModSides.lookup(files);
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                try {
                    java.util.Map<File, com.gummer.launcher.manage.ModSides.Side> m = get();
                    boolean changed = false;
                    for (ModRow r : rows) changed |= r.setSide(m.get(r.mod.file));
                    // 24.11.2026: позначки зазвичай уже є з диска (ModRow), тоді список не перекладається вдруге
                    if (changed) {
                        modsList.revalidate();
                        modsList.repaint();
                    }
                } catch (Exception ignored) {
                    // без позначок
                }
            }
        };
        sidesLoader = w;
        w.execute();
    }

    /** Позначка сторони мода з поясненням у підказці. */
    private JLabel sideTag(com.gummer.launcher.manage.ModSides.Side s) {
        String k = s.name().toLowerCase(Locale.ROOT).replace("_", "");
        Color c = s == com.gummer.launcher.manage.ModSides.Side.CLIENT || s == com.gummer.launcher.manage.ModSides.Side.CLIENT_PLUS
                ? new Color(0x5B, 0x9B, 0xE0)
                : s == com.gummer.launcher.manage.ModSides.Side.SERVER || s == com.gummer.launcher.manage.ModSides.Side.SERVER_PLUS
                ? new Color(0xE0, 0x95, 0x4E)
                : s == com.gummer.launcher.manage.ModSides.Side.BOTH ? new Color(0xB0, 0x86, 0xE8) : pal.text3;
        JLabel l = tag(tr("manage.side." + k), c);
        l.setToolTipText(tr("manage.side." + k + ".tip"));
        return l;
    }

    /** Іконки модів, вже зменшені до 2x від розміру в списку (чітко і на 200%), за шляхом без .disabled. */
    private static final java.util.Map<String, Image> MOD_ICONS = new java.util.concurrent.ConcurrentHashMap<String, Image>();
    private static final Image NO_ICON = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
    private static final int ICON = 40;

    private static String modIconKey(File jar) {
        String path = jar.getAbsolutePath();
        if (path.endsWith(InstanceMods.DISABLED)) path = path.substring(0, path.length() - InstanceMods.DISABLED.length());
        return path + "|" + jar.length() + "|" + jar.lastModified();
    }

    private static Image modIcon(File jar, com.gummer.launcher.manage.ModInfo info) {
        String key = modIconKey(jar);
        Image cached = MOD_ICONS.get(key);
        if (cached != null) return cached == NO_ICON ? null : cached;
        BufferedImage img = info.readIcon(jar);
        Image out = null;
        if (img != null && img.getWidth() > 0 && img.getHeight() > 0) {
            int s = ICON * 2;
            if (img.getWidth() <= s && img.getHeight() <= s) {
                // піксельна іконка 16 чи 32: збільшуємо без розмиття, як у самій грі
                BufferedImage b = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = b.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                int k = Math.max(1, s / Math.max(img.getWidth(), img.getHeight()));
                int w = img.getWidth() * k, h = img.getHeight() * k;
                g.drawImage(img, (s - w) / 2, (s - h) / 2, w, h, null);
                g.dispose();
                out = b;
            } else {
                out = com.gummer.launcher.look.DevicePixels.resize(img, s, s, true);
            }
        }
        if (MOD_ICONS.size() > 2000) MOD_ICONS.clear(); // 16.12.2026: межа (по ~25 КБ: до 50 МБ), раніше росла без меж
        MOD_ICONS.put(key, out != null ? out : NO_ICON);
        return out;
    }

    /** id, які дають увімкнені моди, крім переданих. */
    private java.util.Set<String> enabledProvides(java.util.Collection<ModRow> except) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        for (ModRow r : modRows) if (r.mod.enabled && !except.contains(r)) out.addAll(r.info.provides);
        return out;
    }

    /** Увімкнені моди, які перестануть запускатися без row (і без них самих, ланцюжком). */
    private java.util.List<ModRow> dependentsOf(ModRow row) {
        java.util.LinkedHashSet<ModRow> off = new java.util.LinkedHashSet<ModRow>();
        off.add(row);
        String loader = com.gummer.launcher.manage.PreLaunchCheck.loader(instance);
        String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        com.gummer.launcher.manage.FabricOverrides over = com.gummer.launcher.manage.FabricOverrides.of(instance, loader);
        boolean grew = true;
        while (grew) {
            grew = false;
            java.util.Set<String> left = enabledProvides(off);
            for (ModRow r : modRows) {
                if (!r.mod.enabled || off.contains(r) || r.mod.locked) continue;
                for (String d : com.gummer.launcher.manage.PreLaunchCheck.depends(r.info, loader, game, over)) {
                    if (!left.contains(d) && providedByAny(off, d)) {
                        off.add(r);
                        grew = true;
                        break;
                    }
                }
            }
        }
        off.remove(row);
        return new ArrayList<ModRow>(off);
    }

    private static boolean providedByAny(java.util.Collection<ModRow> rows, String id) {
        for (ModRow r : rows) if (r.info.provides.contains(id)) return true;
        return false;
    }

    /** Вимкнені моди, без яких row не запуститься (і їхні вимкнені залежності, ланцюжком). */
    private java.util.List<ModRow> missingFor(ModRow row) {
        java.util.LinkedHashSet<ModRow> on = new java.util.LinkedHashSet<ModRow>();
        java.util.ArrayDeque<ModRow> todo = new java.util.ArrayDeque<ModRow>();
        todo.add(row);
        java.util.Set<String> have = enabledProvides(java.util.Collections.<ModRow>emptySet());
        String loader = com.gummer.launcher.manage.PreLaunchCheck.loader(instance);
        String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        com.gummer.launcher.manage.FabricOverrides over = com.gummer.launcher.manage.FabricOverrides.of(instance, loader);
        while (!todo.isEmpty()) {
            ModRow r = todo.poll();
            for (String d : com.gummer.launcher.manage.PreLaunchCheck.depends(r.info, loader, game, over)) {
                if (have.contains(d)) continue;
                ModRow c = providerOf(d, row, on);
                if (c != null) {
                    on.add(c);
                    have.addAll(c.info.provides);
                    todo.add(c);
                }
            }
        }
        return new ArrayList<ModRow>(on);
    }

    /**
     * Вимкнений мод, що дає id: спершу той, чий це власний id (Fabric API для fabric-api), лише потім той, хто
     * несе його всередині (Distant Horizons вкладає цілий Fabric API). null: такого серед вимкнених немає.
     */
    private ModRow providerOf(String id, ModRow skip, java.util.Collection<ModRow> taken) {
        ModRow bundled = null;
        for (ModRow c : modRows) {
            if (c.mod.enabled || c == skip || taken.contains(c) || !c.info.provides.contains(id)) continue;
            if (id.equals(c.info.id)) return c;
            if (bundled == null) bundled = c;
        }
        return bundled;
    }

    /** Попередження під увімкненими модами, яким бракує обов'язкового мода (вимкненого чи взагалі відсутнього). */
    private void updateDependencyWarnings() {
        java.util.Set<String> have = enabledProvides(java.util.Collections.<ModRow>emptySet());
        String loader = com.gummer.launcher.manage.PreLaunchCheck.loader(instance);
        String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        com.gummer.launcher.manage.FabricOverrides over = com.gummer.launcher.manage.FabricOverrides.of(instance, loader);
        boolean connector = false;
        for (ModRow r : modRows) if (r.mod.enabled && com.gummer.launcher.manage.PreLaunchCheck.isConnector(r.mod.file, r.info)) connector = true;
        for (ModRow r : modRows) {
            // без повторів: LambDynamicLights просить п'ять модулів, і всі вони з одного Fabric API
            java.util.Set<String> labels = new java.util.LinkedHashSet<String>();
            if (r.mod.enabled && com.gummer.launcher.manage.PreLaunchCheck.checkDepends(loader, r.info, connector)) {
                for (String d : com.gummer.launcher.manage.PreLaunchCheck.depends(r.info, loader, game, over)) {
                    if (have.contains(d)) continue;
                    ModRow c = providerOf(d, r, java.util.Collections.<ModRow>emptySet());
                    labels.add(c != null ? c.info.name + " (" + tr("manage.mods.depOff") + ")" : d);
                }
            }
            StringBuilder missing = new StringBuilder();
            for (String l : labels) missing.append(missing.length() > 0 ? ", " : "").append(l);
            r.warn.setText(missing.length() > 0 ? tr("manage.mods.depMissing", missing.toString()) : "");
            r.warn.setVisible(missing.length() > 0);
        }
    }

    private void filterMods() {
        updateDependencyWarnings();
        String q = modsSearch.getText().trim().toLowerCase(Locale.ROOT);
        boolean updatesOnly = modsUpdatesOnly();
        int on = 0, shown = 0;
        for (ModRow r : modRows) {
            if (r.mod.enabled) on++;
            boolean v = (q.isEmpty() || r.matches(q)) && (!updatesOnly || pendingUpdates.get(r) != null);
            r.setVisible(v);
            if (v) shown++;
        }
        modsCount.setText(tr("manage.mods.count", on, modRows.size()));
        if (updatesOnly) {
            modsCount.setText(shown > 0 ? tr("manage.mods.updatesShown", shown)
                    : updatesChecking ? tr("manage.mods.checking") : !q.isEmpty() ? tr("manage.mods.notFound") : tr("manage.mods.noUpdates"));
        } else if (!q.isEmpty() && shown == 0) {
            modsCount.setText(tr("manage.mods.notFound"));
        }
        modsList.revalidate();
        modsList.repaint();
    }

    /** Рядок мода: іконка, назва і версія, опис, сайт, галочка вкл/викл. */
    private final class ModRow extends JPanel {
        InstanceMods.Mod mod;
        final com.gummer.launcher.manage.ModInfo info;
        final JCheckBox box = check("", false);
        final JLabel name = new JLabel(), version = new JLabel();
        /** «Не запуститься без: Fabric API (вимкнено)»: увімкненому моду бракує обов'язкового. */
        final JLabel warn = new JLabel();
        private JPanel sideLine;
        private JLabel side;
        /** Рядок «файл · розмір · Сайт мода · Видалити» і знайдена сторінка мода ({@link #loadPages}). */
        private JPanel meta;
        String page;

        /** «Сайт мода» на сторінку Modrinth чи CurseForge (у jar адреси немає), перед «Видалити». */
        void showPage(String url) {
            if (page != null || info.url != null || meta == null) return;
            page = url;
            meta.add(siteLink(url), 1);
            meta.revalidate();
            meta.repaint();
        }

        private JLabel siteLink(final String url) {
            JLabel site = new JLabel(tr("manage.mods.site"));
            site.setFont(site.getFont().deriveFont(12f));
            site.setForeground(pal.accent);
            site.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            site.setToolTipText(url);
            site.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    SwingHelper.openURL(url, InstanceManageDialog.this);
                }
            });
            return site;
        }

        private JLabel update;

        /** 24.12.2026: «Не оновлювати цей мод» / «Знову оновлювати» і позначка із замочком біля назви ({@link com.gummer.launcher.manage.ModLock}). */
        private JLabel lockLink, lockTag;

        void offerLock() {
            lockLink = new JLabel();
            lockLink.setFont(lockLink.getFont().deriveFont(12f));
            lockLink.setForeground(pal.accent);
            lockLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            lockLink.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    toggleLock();
                }
            });
            meta.add(lockLink, meta.getComponentCount() - 2); // перед «Надіслати» і «Видалити»
            paintLock(com.gummer.launcher.manage.ModLock.locked(mod.file));
        }

        private void paintLock(boolean on) {
            lockLink.setText(tr(on ? "mods.lock.undo" : "mods.lock.set"));
            lockLink.setToolTipText(tr(on ? "mods.lock.undoTip" : "mods.lock.setTip"));
            if (on && lockTag == null) {
                lockTag = tag(tr("mods.lock.tag"), pal.text2);
                lockTag.setIcon(new FunIcon(FunIcon.Kind.LOCK, 12));
                lockTag.setIconTextGap(4);
                lockTag.setToolTipText(tr("mods.lock.tagTip"));
                sideLine.add(lockTag);
            } else if (!on && lockTag != null) {
                sideLine.remove(lockTag);
                lockTag = null;
            }
            revalidate();
            repaint();
        }

        private void toggleLock() {
            final boolean on = !com.gummer.launcher.manage.ModLock.locked(mod.file);
            try {
                com.gummer.launcher.manage.ModLock.set(mod.file, on);
            } catch (IOException ex) {
                SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("mods.lock.failed", String.valueOf(ex.getMessage())), tr("errorTitle"), ex);
                return;
            }
            changed = true;
            paintLock(on);
            if (on) {
                if (pendingUpdates.remove(this) != null) {
                    clearUpdate();
                    showUpdateAll();
                }
                if (modsUpdatesOnly()) filterMods();
            } else {
                loadUpdates(); // нова версія мода з'явиться одразу, якщо вона є
            }
            com.gummer.launcher.manage.UpdateBadges.recheck(instance, null);
            toast(tr(on ? "mods.lock.done" : "mods.lock.undone", info.name));
        }

        /** 01.12.2026: свіжа перевірка не підтвердила оновлення, позначене з кешу. true, якщо рядок змінився. */
        boolean clearUpdate() {
            if (update == null) return false;
            sideLine.remove(update);
            update = null;
            sideLine.revalidate();
            sideLine.repaint();
            return true;
        }

        /** 17.11.2026: позначка «оновлення»: клік ставить нову версію саме цього мода. true, якщо позначку додано. */
        boolean setUpdate(com.gummer.launcher.manage.ModUpdates.Update u) {
            if (update != null) {
                update.setToolTipText(tr("manage.mods.updateTip", u.versionNumber)); // свіжа перевірка могла знайти новішу
                return false;
            }
            update = tag(tr("manage.mods.updateTag"), pal.accent);
            update.setToolTipText(tr("manage.mods.updateTip", u.versionNumber));
            update.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            update.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (update.isEnabled()) updateMods(java.util.Collections.singletonList(ModRow.this));
                }
            });
            sideLine.add(update);
            sideLine.revalidate();
            return true;
        }

        void updating() {
            if (update == null) return;
            update.setText(tr("manage.mods.updatingTag"));
            update.setEnabled(false);
        }

        /** 17.11.2026: позначка «клієнт», «сервер», «клієнт + сервер» чи «клієнт або сервер». */
        /** true, якщо позначку додано (рядок змінився). */
        boolean setSide(com.gummer.launcher.manage.ModSides.Side s) {
            if (s == null || side != null) return false;
            side = sideTag(s);
            sideLine.add(side);
            sideLine.revalidate();
            return true;
        }

        ModRow(InstanceMods.Mod mod, com.gummer.launcher.manage.ModInfo info, Image icon) {
            super(Mig.of("insets 8 10 8 8, gap 12 2, fillx", "[" + ICON + "!][grow,fill][]", "[]"));
            this.mod = mod;
            this.info = info;
            setOpaque(false);

            add(new ModIcon(icon, info.name), "spany 3, aligny top, w " + ICON + "!, h " + ICON + "!");

            JPanel line = new JPanel(Mig.of("insets 0, gap 8", "[]", "[]"));
            line.setOpaque(false);
            name.setText(info.name);
            name.setFont(Fonts.derive(name.getFont(), Font.BOLD, 13.5f));
            line.add(name, "wmin 0");
            if (info.version != null) {
                version.setText(info.version);
                version.setFont(version.getFont().deriveFont(12f));
                line.add(version, "wmin 0");
            }
            if (mod.source == InstanceMods.Source.PACK) line.add(tag(tr("manage.mods.fromPack")));
            sideLine = line;
            setSide(com.gummer.launcher.manage.ModSides.cached(mod.file));
            add(line, "wmin 0");

            box.setSelected(mod.enabled);
            box.setToolTipText(mod.locked ? tr("manage.mods.packLocked") : tr(mod.enabled ? "manage.mods.turnOff" : "manage.mods.turnOn"));
            box.setEnabled(!mod.locked);
            add(box, "spany 3, aligny center, wrap");

            com.gummer.launcher.look.DescPane desc = null; // 14.12.2026: опис українською
            if (info.description != null) {
                // JTextArea переносить рядки за шириною картки (HTML у JLabel розтягнув би рядок на весь опис)
                JTextArea d = LookUi.body(cut(info.description, 220), true);
                d.setFont(d.getFont().deriveFont(12f));
                d.setForeground(pal.text2);
                desc = com.gummer.launcher.look.DescPane.of(d, info.description, info.name, 220);
                add(desc, "skip 1, wmin 0, wrap");
            }
            if (com.gummer.launcher.manage.ModrinthBrowse.isXray(info.name, info.description, mod.name)) {
                add(xrayWarning(), "skip 1, wmin 0, wrap"); // 24.11.2026: червона позначка X-ray і в «Моїх модах»
            }

            meta = new JPanel(Mig.of("insets 0, gap 10", "[]", "[]"));
            meta.setOpaque(false);
            // 25.11.2026: дата появи мода в теці (для «Спершу нові»)
            String added = mod.added > 0 ? tr("manage.mods.added", java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date(mod.added))) + " · " : "";
            JLabel file = small(InstanceManageDialog.size(mod.size) + " · " + added + mod.name); // довга назва файла обриває лише себе, а не дату
            file.setToolTipText(mod.name);
            meta.add(file, "wmin 0");
            warn.setFont(Fonts.derive(warn.getFont(), Font.BOLD, 12f));
            warn.setForeground(new Color(0xE5, 0x6B, 0x5D));
            warn.setVisible(false);
            if (info.url != null) meta.add(siteLink(info.url));
            else if ((page = com.gummer.launcher.manage.ModPages.peek(mod.file)) != null) meta.add(siteLink(page)); // 01.12.2026: знайдене раніше одразу
            // 13.12.2026 (тікет #357, Г5): лаунчер оновлював цей мод і зберіг попередню версію: повернути її звідси, а не
            // лише з вікна вильоту. З перевіркою залежностей (rollbackPlan)
            final com.gummer.launcher.manage.ModRollback.Entry prevVer = mod.locked ? null
                    : com.gummer.launcher.manage.ModRollback.recentFor(mod.file, com.gummer.launcher.manage.ModRollback.KEEP_OFFER_MS);
            if (prevVer != null) {
                JLabel back = new JLabel(tr("manage.mods.back", prevVer.shownVersion()));
                back.setFont(back.getFont().deriveFont(12f));
                back.setForeground(pal.accent);
                back.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                back.setToolTipText(tr("manage.mods.backTip", new java.text.SimpleDateFormat("dd.MM").format(new java.util.Date(prevVer.time))));
                back.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        rollbackPlan(java.util.Collections.singletonList(prevVer), false);
                    }
                });
                meta.add(back);
            }
            // 25.11.2026 (власник: «щоб моди в списку модів можна було не лише вимикати, а й видаляти»): лише свої моди
            // гравця; мод модпаку повернеться з першим оновленням чи перевіркою збірки, його вимикають
            if (mod.source == InstanceMods.Source.OWN && !mod.locked) {
                JLabel del = new JLabel(tr("manage.mods.delete"));
                del.setFont(del.getFont().deriveFont(12f));
                del.setForeground(new Color(0xE5, 0x6B, 0x5D));
                del.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                del.setToolTipText(tr("manage.mods.deleteTip"));
                del.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        deleteMod();
                    }
                });
                meta.add(del);
            }
            // значком, а не словом: в рядку вже три посилання, і розмір файла обрізався б; перед «Видалити»
            JLabel send = sendLink(() -> SendThing.file(InstanceManageDialog.this, this.mod.file, info.name, com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD));
            send.getAccessibleContext().setAccessibleName(send.getText());
            send.setText(null);
            send.setIcon(new FunIcon(FunIcon.Kind.SEND, 16));
            meta.add(send, mod.source == InstanceMods.Source.OWN && !mod.locked ? meta.getComponentCount() - 1 : -1);
            add(meta, "skip 1, wmin 0, wrap");
            add(warn, "skip 1, wmin 0, hidemode 3");

            box.addActionListener(e -> toggle());
            paintState();
        }

        /**
         * 25.11.2026: видалити свій мод. Файл іде в кошик Windows (Java 9+), а де кошика немає, у
         * {@code .gummer/deleted-mods} збірки: випадкове видалення можна повернути.
         */
        private void deleteMod() {
            java.util.List<ModRow> deps = dependentsOf(this);
            StringBuilder names = new StringBuilder();
            for (ModRow r : deps) names.append(names.length() > 0 ? ", " : "").append(r.info.name);
            String text = tr("manage.mods.deleteConfirm", info.name) + (deps.isEmpty() ? "" : "\n\n" + tr("manage.mods.deleteDeps", names.toString()));
            if (JOptionPane.showConfirmDialog(InstanceManageDialog.this, text, tr("manage.mods.deleteTitle"),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            try {
                boolean trash = false;
                com.gummer.launcher.manage.ModLock.forget(mod.file);
                try {
                    if (Desktop.isDesktopSupported()) {
                        Object ok = Desktop.class.getMethod("moveToTrash", java.io.File.class).invoke(Desktop.getDesktop(), mod.file);
                        trash = Boolean.TRUE.equals(ok);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Java 8 або система без кошика: нижче
                }
                if (!trash) {
                    java.io.File dir = new java.io.File(new java.io.File(instance.getContentDir(), ".gummer"), "deleted-mods");
                    dir.mkdirs();
                    java.nio.file.Files.move(mod.file.toPath(), new java.io.File(dir, System.currentTimeMillis() + "-" + mod.file.getName()).toPath());
                }
                changed = true;
                // 11.12.2026: Помічник не вважатиме цей мод зниклим і не докачуватиме його (BuildDoctor.badPackFiles)
                com.gummer.launcher.manage.BuildDoctor.rememberRemoved(instance, "mods/" + mod.name);
                toast(tr(trash ? "manage.mods.deletedTrash" : "manage.mods.deletedFolder", info.name));
                modsShown = null;
                fillMods();
            } catch (IOException ex) {
                SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("manage.mods.deleteFailed", mod.name), tr("errorTitle"), ex);
            }
        }

        private void toggle() {
            boolean want = box.isSelected();
            box.setSelected(mod.enabled); // стан галочки зміниться лише після вибору у питанні і перейменування
            java.util.List<ModRow> group = new ArrayList<ModRow>();
            group.add(this);
            java.util.List<ModRow> also = want ? missingFor(this) : dependentsOf(this);
            if (!also.isEmpty()) {
                StringBuilder names = new StringBuilder();
                for (ModRow r : also) names.append(names.length() > 0 ? ", " : "").append(r.info.name);
                String[] options = {tr(want ? "manage.mods.depEnableAll" : "manage.mods.depDisableAll"),
                        tr(want ? "manage.mods.depEnableOnly" : "manage.mods.depDisableOnly", info.name), tr("button.cancel")};
                int choice = JOptionPane.showOptionDialog(InstanceManageDialog.this,
                        tr(want ? "manage.mods.depEnableText" : "manage.mods.depDisableText", info.name, names.toString()),
                        tr("manage.mods.depTitle"), JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
                if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) return;
                if (choice == 0) group.addAll(also);
            }
            for (ModRow r : group) {
                if (r.mod.enabled == want || r.mod.locked) continue;
                try {
                    InstanceMods.setEnabled(instance, r.mod, want);
                    changed = true;
                } catch (IOException ex) {
                    SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("manage.mods.renameFailed", r.mod.name), tr("errorTitle"), ex);
                }
            }
            // новий стан з диска (файли перейменовано): лише ці рядки, без перебудови списку
            java.util.Map<String, InstanceMods.Mod> now = new java.util.HashMap<String, InstanceMods.Mod>();
            for (InstanceMods.Mod m : InstanceMods.list(instance)) now.put(m.name, m);
            for (ModRow r : group) {
                InstanceMods.Mod m = now.get(r.mod.name);
                if (m != null) r.mod = m;
                r.box.setSelected(r.mod.enabled);
                r.box.setToolTipText(tr(r.mod.enabled ? "manage.mods.turnOff" : "manage.mods.turnOn"));
                r.paintState();
            }
            filterMods();
        }

        /** Вимкнений мод блідіший, щоб список читався з першого погляду. */
        private void paintState() {
            name.setForeground(mod.enabled ? pal.text : pal.text3);
            version.setForeground(pal.text3);
            repaint();
        }

        boolean matches(String q) {
            return has(info.name, q) || has(info.id, q) || has(mod.name, q) || has(info.description, q);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            int arc = pal.library() ? 14 : pal.glass() ? 12 : 6;
            // 17.11.2026: готова картинка (RoundBg): рядків багато, і при прокрутці кожен малювався маскою по шматках
            com.gummer.launcher.look.RoundBg.paint(g2, getWidth(), getHeight(), arc,
                    mod.enabled ? LookTheme.alpha(pal.surface2, pal.glass() ? 150 : 255) : LookTheme.alpha(pal.surface, pal.glass() ? 90 : 160),
                    LookTheme.alpha(pal.line, 120), 0);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private JLabel tag(String text) {
        return tag(text, pal.accent);
    }

    private JLabel tag(String text, final Color color) {
        JLabel l = new JLabel(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(LookTheme.alpha(color, 46));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, 10.5f));
        l.setForeground(color);
        l.setBorder(BorderFactory.createEmptyBorder(1, 7, 1, 7));
        return l;
    }

    /** Іконка мода або перша літера назви на плашці, якщо в jar іконки немає. */
    private final class ModIcon extends JComponent {
        private Image img;
        private final String letter;

        ModIcon(Image img, String name) {
            this.img = img;
            this.letter = name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
        }

        /** Іконка довантажилась: лише перемалювати (розмір фіксований, перерахунок розкладки сторінки не потрібен). */
        void setImage(Image img) {
            this.img = img;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (img != null) {
                // 17.11.2026: не BICUBIC на кожному кадрі (Direct3D його не вміє, і кожна іконка при прокрутці
                // йшла програмним шляхом зі зчитуванням кадру з відеокарти: просідав FPS). Як у головному вікні:
                // зменшена копія у фізичних пікселях один раз, далі просте копіювання.
                double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
                int pw = com.gummer.launcher.look.DevicePixels.px(w, ds), ph = com.gummer.launcher.look.DevicePixels.px(h, ds);
                com.gummer.launcher.look.DevicePixels.draw(g2, com.gummer.launcher.look.DevicePixels.cached(img, pw, ph, true), 0, 0, w, h);
            } else {
                g2.setColor(pal.surface3);
                g2.fillRoundRect(0, 0, w, h, 10, 10);
                com.gummer.launcher.look.TextAA.apply(g2);
                g2.setFont(Fonts.derive(getFont(), Font.BOLD, 18f));
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(pal.text2);
                g2.drawString(letter, (w - fm.stringWidth(letter)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    private static boolean has(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).trim() + "…";
    }


    // ------------------------------------------------------------------ Ресурспаки і шейдери

    private JPanel filesPage(int page, File dir, JPanel list, String title, String hint, String ext) {
        JPanel p = sub();
        JPanel c = card();
        JPanel head = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow][][]", "[]"));
        head.setOpaque(false);
        head.add(LookUi.title(title, 15f));
        // 17.11.2026: у StalDayZ сторонні ресурспаки заборонені: ні «Додати», ні перетягування, ні пошуку
        boolean locked = page == RESOURCEPACKS && packsLocked();
        if (!locked) head.add(addButton(page, dir, ext));
        head.add(folderButton(tr("manage.openFolder"), dir));
        c.add(head, "wmin 0");
        final JTextArea hintText = LookUi.body(locked ? tr("manage.packs.hintLocked") : hint, true);
        c.add(hintText, "wmin 0");
        boolean hintKnown = false;
        if (page == SHADERS && !instance.isVanillaLike() && com.gummer.launcher.manage.ModSets.available(instance)) {
            // 06.12.2026 (проба: підказка мінялась на очах через ~50 мс): план «Шейдерів» уже порахований з відкриттям
            // вікна (prefetchMods), і там видно, чи мод для шейдерів уже стоїть
            java.util.concurrent.Future<com.gummer.launcher.manage.ModSets.Plan> f =
                    com.gummer.launcher.manage.ModSets.planAsync(instance, com.gummer.launcher.manage.ModSets.SHADERS);
            if (f.isDone()) {
                try {
                    com.gummer.launcher.manage.ModSets.Group g = f.get().group("shaderMod");
                    if (g != null) {
                        hintKnown = true;
                        if (g.state == com.gummer.launcher.manage.ModSets.State.HAVE) hintText.setText(tr("manage.shaders.hintHave"));
                    }
                } catch (Exception ignored) {
                    // далі як раніше, у фоні
                }
            }
        }
        if (page == SHADERS && !instance.isVanillaLike() && !hintKnown) {
            // 26.11.2026 (власник): мод для шейдерів уже стоїть - так і пишемо, а не «Шейдерам потрібен мод»
            new SwingWorker<Boolean, Void>() {
                @Override
                protected Boolean doInBackground() {
                    return com.gummer.launcher.manage.ModSets.shaderModIn(instance) != null;
                }

                @Override
                protected void done() {
                    try {
                        if (Boolean.TRUE.equals(get())) hintText.setText(tr("manage.shaders.hintHave"));
                    } catch (Exception ignored) {
                        // лишається звичайна підказка
                    }
                }
            }.execute();
        }
        c.add(list, "wmin 0, gaptop 6");
        // 17.11.2026: текст порожнього списку з переносом: створений разом зі сторінкою (доданий пізніше JTextArea
        // брав висоту за нульовою шириною і лишав у картці порожнє місце), fillFiles лише показує і ховає
        JTextArea emptyText = LookUi.body("", true);
        emptyText.setFont(emptyText.getFont().deriveFont(12f));
        emptyText.setVisible(false);
        emptyTexts.put(list, emptyText);
        c.add(emptyText, "wmin 0, hidemode 3");
        // 26.11.2026 (тікет #124, власник: «кнопка «Встановити мод для шейдерів»»): без шейдерного мода шейдери не
        // ввімкнуться; помічник сам пропонує, що є саме для цієї збірки
        if (page == SHADERS) p.add(shaderHelperCard(), "wmin 0, hidemode 3");
        p.add(c);
        if (locked) {
            packsBrowse = null;
            return tabbed(page, p, null, null, null);
        }
        // 17.11.2026: пошук і встановлення з Modrinth на окремій підвкладці «Знайти»
        Browse b = new Browse(page == SHADERS ? com.gummer.launcher.manage.ModrinthBrowse.Kind.SHADER
                : com.gummer.launcher.manage.ModrinthBrowse.Kind.RESOURCEPACK, dir, () -> fillFiles(list, dir, ext));
        if (b.loaders == null && page == SHADERS) b = null; // Vanilla: шейдерів немає, лише «Мої»
        if (page == SHADERS) shadersBrowse = b;
        else packsBrowse = b;
        return page == SHADERS ? tabbed(page, p, b, "manage.tab.mineShaders", "manage.tab.findShaders")
                : tabbed(page, p, b, "manage.tab.minePacks", "manage.tab.findPacks");
    }

    /**
     * 26.11.2026: картка «Шейдерам потрібен мод» над «Мої шейдери». Ховається, якщо в збірці вже є Iris, Oculus чи
     * OptiFine. Інакше у фоні шукає шейдерний мод саме для цієї гри і завантажувача (Iris і Sodium, Oculus і Embeddium чи
     * Rubidium; Modrinth, інакше CurseForge, {@link com.gummer.launcher.manage.ModSets}) і дає кнопку «Встановити мод
     * для шейдерів». Немає такого (Forge 1.20.2+, Forge 26.3): чесне пояснення і, де є збірка Fabric цієї версії, кнопка
     * перенести туди світи. Ванільна збірка: одразу ця кнопка.
     */
    private JPanel shaderHelperCard() {
        final JPanel c = card();
        c.setVisible(false);
        // 28.11.2026 (власник: редизайн у стилі «Гри з другом»): заголовок «Хочеш шейдери?» з сонцем і дві плитки-кнопки
        // замість заголовка і звичайних кнопок; що і коли пропонується, як і раніше
        JPanel head = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[][grow,fill]", "[]0[]"));
        head.setOpaque(false);
        head.add(FunIcon.label(FunIcon.Kind.SUN, 44), "spany 2, aligny top");
        head.add(LookUi.title(tr("shaders.kid.title"), 16f), "wrap");
        final JTextArea text = LookUi.body("", true);
        head.add(text, "wmin 0");
        c.add(head, "wmin 0");
        final JPanel row = new JPanel(Mig.of("insets 0, gap 10 10, hidemode 3, fillx", "[grow,fill,sg h][grow,fill,sg h]", "[fill]"));
        row.setOpaque(false);
        final KidUi.Tile install = new KidUi.Tile(FunIcon.Kind.BOX, tr("shaders.kid.install"), tr("shaders.kid.installSub"), 220);
        final String mc = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final Instance fabric = FriendPlayDialog.fabricFor(launcher, mc);
        final KidUi.Tile toFabric = new KidUi.Tile(FunIcon.Kind.SEND, tr("shaders.helper.toFabric", mc == null ? "" : mc), tr("shaders.kid.toFabricSub"), 220);
        toFabric.setToolTipText(tr("shaders.helper.toFabricTip"));
        install.setVisible(false);
        toFabric.setVisible(false);
        row.add(install, "wmin 0, hidemode 3");
        row.add(toFabric, "wmin 0, hidemode 3");
        c.add(row, "gaptop 8, wmin 0");
        toFabric.onClick(() -> moveToFabric(fabric, toFabric));
        if (instance.isVanillaLike()) {
            text.setText(tr("shaders.helper.vanilla", mc == null ? "" : mc));
            toFabric.setVisible(fabric != null);
            c.setVisible(true);
            return c;
        }
        if (!com.gummer.launcher.manage.ModSets.available(instance)) return c; // GummerCraft, StalDayZ: свій модпак
        final com.gummer.launcher.manage.ModSets.Plan[] plan = new com.gummer.launcher.manage.ModSets.Plan[1];
        // 06.12.2026 (проба «кнопки бігають»: картка з'являлась через ~50 мс після відкриття «Шейдери» і штовхала список
        // ресурсів униз на 168 px): план той самий, що в «Наборах модів» (ModSets.planAsync, рахується з відкриттям
        // вікна, див. prefetchMods). Готовий: картка будується одразу; ні: як раніше, у фоні
        final java.util.concurrent.Future<com.gummer.launcher.manage.ModSets.Plan> f =
                com.gummer.launcher.manage.ModSets.planAsync(instance, com.gummer.launcher.manage.ModSets.SHADERS);
        final java.util.function.Consumer<com.gummer.launcher.manage.ModSets.Plan> apply = pl -> {
            if (pl == null) return;
            plan[0] = pl;
            com.gummer.launcher.manage.ModSets.Group g = pl.group("shaderMod");
            if (g == null || g.state == com.gummer.launcher.manage.ModSets.State.HAVE) return;
            String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
            if (g.state == com.gummer.launcher.manage.ModSets.State.READY) {
                text.setText(tr("shaders.helper.text", g.titles()));
                install.setVisible(true);
            } else {
                text.setText(ModSetsPage.shaderNone(ModSetsPage.loaderTitle(loaders), mc));
                toFabric.setVisible(fabric != null && fabric != instance && !instance.isFabric());
            }
            c.setVisible(true);
            c.revalidate();
            offerOptiFine(c, row, mc);
        };
        com.gummer.launcher.manage.ModSets.Plan ready = null;
        if (f.isDone()) {
            try {
                ready = f.get();
            } catch (Exception ignored) {
                // збій: у фоні ще раз нижче не пробуємо, картки просто немає
                return c;
            }
        }
        if (ready != null) {
            apply.accept(ready);
        } else {
            new SwingWorker<com.gummer.launcher.manage.ModSets.Plan, Void>() {
                @Override
                protected com.gummer.launcher.manage.ModSets.Plan doInBackground() throws Exception {
                    return f.get();
                }

                @Override
                protected void done() {
                    try {
                        apply.accept(get());
                    } catch (Exception ignored) {
                        // без картки
                    }
                }
            }.execute();
        }
        install.onClick(() -> {
            final com.gummer.launcher.manage.ModSets.Plan pl = plan[0];
            if (pl == null) return;
            if (!SwingHelper.confirmDialog(this, tr("shaders.helper.confirm", pl.group("shaderMod").titles()), tr("shaders.helper.title"))) return;
            install.setEnabled(false);
            install.setStatus(tr("crash.action.working"), false);
            new SwingWorker<com.gummer.launcher.manage.ModSets.Result, String>() {
                @Override
                protected com.gummer.launcher.manage.ModSets.Result doInBackground() throws Exception {
                    return com.gummer.launcher.manage.ModSets.install(instance, pl, java.util.Collections.singleton("shaderMod"), false, this::publish);
                }

                @Override
                protected void process(java.util.List<String> chunks) {
                    install.setStatus(tr("fps.installing", chunks.get(chunks.size() - 1)), false);
                }

                @Override
                protected void done() {
                    install.setStatus(null, false);
                    install.setEnabled(true);
                    com.gummer.launcher.manage.ModSets.Result r;
                    try {
                        r = get();
                    } catch (Exception ex) {
                        Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                        SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("fps.failed", String.valueOf(t.getMessage())), tr("shaders.helper.title"));
                        return;
                    }
                    changed = true;
                    modsShown = null;
                    String msg = r.installed.isEmpty() ? tr("fps.addedNone") : tr("shaders.helper.done", r.shown());
                    if (!r.skipped.isEmpty()) msg += "\n\n" + tr("fps.skipped") + "\n" + String.join("\n", r.skipped);
                    SwingHelper.showMessageDialog(InstanceManageDialog.this, msg, tr("shaders.helper.title"), null, JOptionPane.INFORMATION_MESSAGE);
                    if (!r.installed.isEmpty()) c.setVisible(false);
                }
            }.execute();
        });
        return c;
    }

    /**
     * 13.12.2026 (гаммер: «коли гравець хоче шейдери на фордж - додай посилання на оптифайн для цієї версії збірки фордж
     * і принцип як у модів з курсфордж котрі тре качати окремо "гравець скачав - лаунчер підтягнув"»): у збірці Forge чи
     * NeoForge без OptiFine ще одна плитка «OptiFine для Minecraft X». Клік відкриває офіційну сторінку файлу на
     * optifine.net, а лаунчер раз на 2 с (до 15 хв, поки вікно відкрите) шукає скачаний файл у «Завантаженнях» і кладе
     * його в моди (OptiFineGet). Якщо OptiFine потрібен новіший Forge, ніж у збірці, Forge піднімається до потрібного.
     */
    private void offerOptiFine(final JPanel c, final JPanel row, final String mc) {
        final com.gummer.launcher.manage.LoaderVersion lv = com.gummer.launcher.manage.LoaderVersion.of(instance);
        final String loader = optiFineLoader();
        if (mc == null || loader == null) return;
        if (com.gummer.launcher.manage.OptiFineGet.present(instance)) return;
        // 14.12.2026: список уже в пам'яті (prefetchOptiFine): плитка одразу; ні: на її місці заглушка тієї ж висоти
        java.util.Optional<com.gummer.launcher.manage.OptiFineGet.Build> known = com.gummer.launcher.manage.OptiFineGet.peek(mc, loader);
        if (known != null) {
            if (known.isPresent()) optiFineTile(c, row, mc, lv, known.get());
            return;
        }
        final JComponent wait = new com.gummer.launcher.look.Loading.Skeleton(new KidUi.Tile(FunIcon.Kind.PALETTE,
                tr("shaders.optifine.tile", mc), tr("shaders.optifine.tileSub", "OptiFine HD U G5", "Forge #2847"), 220).getPreferredSize().height, 48);
        row.add(wait, "wmin 0");
        // optifine.net часом відповідає довго: заглушка не висить без кінця (плитка, якщо прийде пізніше, стане, як раніше)
        final javax.swing.Timer limit = new javax.swing.Timer(8000, e -> {
            row.remove(wait);
            c.revalidate();
            c.repaint();
        });
        limit.setRepeats(false);
        limit.start();
        new SwingWorker<com.gummer.launcher.manage.OptiFineGet.Build, Void>() {
            @Override
            protected com.gummer.launcher.manage.OptiFineGet.Build doInBackground() throws Exception {
                return com.gummer.launcher.manage.OptiFineGet.find(mc, loader);
            }

            @Override
            protected void done() {
                limit.stop();
                row.remove(wait);
                c.revalidate();
                c.repaint();
                final com.gummer.launcher.manage.OptiFineGet.Build b;
                try {
                    b = get();
                } catch (Exception e) {
                    java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("OptiFine list unavailable: " + e);
                    return;
                }
                if (b != null) optiFineTile(c, row, mc, lv, b);
            }
        }.execute();
    }

    private void optiFineTile(JPanel c, JPanel row, String mc, final com.gummer.launcher.manage.LoaderVersion lv,
                              final com.gummer.launcher.manage.OptiFineGet.Build b) {
        final KidUi.Tile tile = new KidUi.Tile(FunIcon.Kind.PALETTE, tr("shaders.optifine.tile", mc),
                tr(b.preview ? "shaders.optifine.tileSubPreview" : "shaders.optifine.tileSub", b.title, b.forge), 220);
        tile.setToolTipText(tr("shaders.optifine.tip"));
        row.add(tile, "wmin 0, hidemode 3");
        tile.onClick(() -> getOptiFine(b, tile, lv));
        c.setVisible(true);
        c.revalidate();
        c.repaint();
    }

    private javax.swing.Timer optiFineWatch;

    private void getOptiFine(final com.gummer.launcher.manage.OptiFineGet.Build b, final KidUi.Tile tile,
                             final com.gummer.launcher.manage.LoaderVersion lv) {
        SwingHelper.openURL(b.page(), this);
        tile.setStatus(tr("shaders.optifine.waiting", b.file), false);
        if (optiFineWatch != null) optiFineWatch.stop();
        final long until = System.currentTimeMillis() + 15 * 60 * 1000L;
        final java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.List<File> dirs = new java.util.concurrent.CopyOnWriteArrayList<File>();
        optiFineWatch = new javax.swing.Timer(2000, null);
        optiFineWatch.addActionListener(ev -> {
            if (!isDisplayable() || System.currentTimeMillis() > until) {
                optiFineWatch.stop();
                if (isDisplayable()) tile.setStatus(tr("shaders.optifine.timeout"), false);
                return;
            }
            if (!busy.compareAndSet(false, true)) return;
            com.gummer.launcher.manage.ModrinthBrowse.POOL.execute(() -> {
                try {
                    // 18.12.2026: теки перечитуються (нова тека «Зберегти як» з'являється в налаштуваннях браузера пізніше)
                    if (dirs.isEmpty() || System.currentTimeMillis() % 10000 < 2000) {
                        dirs.clear();
                        dirs.addAll(com.gummer.launcher.curseforge.CurseForge.downloadDirs());
                    }
                    final File got = com.gummer.launcher.manage.OptiFineGet.pickup(instance, b, dirs);
                    if (got == null) return;
                    String raised = null;
                    String need = b.forgeNeed();
                    if (lv != null && "forge".equals(lv.loader) && need != null && !lv.satisfies(need)) {
                        try {
                            com.gummer.launcher.manage.LoaderVersion.raise(instance, need);
                            raised = need;
                        } catch (IOException ex) {
                            java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("OptiFine: Forge raise failed: " + ex);
                        }
                    }
                    final String up = raised;
                    SwingUtilities.invokeLater(() -> {
                        optiFineWatch.stop();
                        tile.setStatus(tr("shaders.optifine.found"), true);
                        changed = true;
                        modsShown = null;
                        if (host != null) host.instanceChanged();
                        String msg = tr("shaders.optifine.done", b.title);
                        if (up != null) msg += "\n\n" + tr("shaders.optifine.forgeRaised", lv.version, up);
                        SwingHelper.showMessageDialog(InstanceManageDialog.this, msg, tr("shaders.helper.title"), null, JOptionPane.INFORMATION_MESSAGE);
                    });
                } finally {
                    busy.set(false);
                }
            });
        });
        optiFineWatch.start();
    }

    /**
     * 29.12.2026: з ванільної нова збірка на {@code base} зі світами, налаштуваннями і ресурспаками, далі гра і сторінка
     * «Знайти моди» в ній. Ванільна не змінюється.
     */
    private void withMods(Instance base) {
        final Window owner = getOwner();
        final Host h = host;
        final Launcher l = launcher;
        final Instance vanilla = instance;
        final String title = tr("manage.mods.vanillaTitle", vanilla.getTitle());
        final InstanceCopies.Copier copier = new InstanceCopies.Copier(l, base, title, EnumSet.noneOf(InstanceCopies.Part.class));
        dispose();
        final Fetch.Mark mark = Fetch.mark();
        final ObservableFuture<Instance> future = Fetch.start(owner, l, title, null, true, () -> FriendPlayDialog.withLoader(l, vanilla, base, copier),
                copier, tr("friend.vanillaMaking"), title);
        future.addListener(() -> Fetch.then(mark, () -> {
            final Instance made;
            try {
                made = future.get();
            } catch (Exception e) {
                Fetch.errors(owner, future, title);
                return;
            }
            Fetch.show(l, made.getName());
            Instance listed = Fetch.named(made.getName());
            final Instance fresh = listed != null ? listed : made;
            installOnly(owner, l, fresh, () -> {
                if (Fetch.quiet()) return;
                if (h != null) h.copyCreated(fresh.getName());
                open(Fetch.alive(owner), l, fresh, FIND_MODS, h);
            });
        }), SwingExecutor.INSTANCE);
    }

    /** 26.11.2026: світи і налаштування гри в збірку Fabric тієї ж версії (як у «Грі з другом»), далі її «Шейдери». */
    private void moveToFabric(final Instance fabric, final JComponent button) {
        if (fabric == null) return;
        button.setEnabled(false);
        new SwingWorker<Integer, Void>() {
            @Override
            protected Integer doInBackground() throws Exception {
                return FriendPlayDialog.copyWorlds(instance, fabric);
            }

            @Override
            protected void done() {
                int n;
                try {
                    n = get();
                } catch (Exception ex) {
                    java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.WARNING, "Copy to Fabric failed", ex);
                    button.setEnabled(true);
                    return;
                }
                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Shaders: " + instance.getName() + " -> " + fabric.getName() + ", worlds " + n);
                Window owner = getOwner();
                host.copyCreated(fabric.getName());
                dispose();
                open(owner, launcher, fabric, SHADERS, host);
            }
        }.execute();
    }

    private Browse packsBrowse, shadersBrowse, modsBrowse;
    private final java.util.Map<JPanel, JTextArea> emptyTexts = new java.util.HashMap<JPanel, JTextArea>();

    /** 17.11.2026: StalDayZ: сторонні ресурспаки через лаунчер не ставляться (так вирішено власником). */
    private boolean packsLocked() {
        return InstanceMods.packModsLocked(instance);
    }

    /** Сторінка без відступів: її кладе в себе {@link #tabbed}. */
    private static JPanel sub() {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        return p;
    }

    // 17.11.2026: підвкладки «Мої ... / Знайти ...» на сторінках модів, ресурспаків і шейдерів, щоб своє і пошук
    // Modrinth не були змішані на одній сторінці
    private final SubTabs[] subTabs = new SubTabs[LAST + 1];

    /** Сторінка з підвкладками: зверху перемикач, під ним або своє (mine), або пошук (find). find null: лише своє. */
    private JPanel tabbed(int page, JPanel mine, JComponent find, String mineKey, String findKey) {
        return tabbed(page, mine, find, mineKey, findKey, null, null);
    }

    /** 17.11.2026: з третьою вкладкою («Модпаки» на сторінці модів), якщо {@code extra} не null. */
    private JPanel tabbed(int page, JPanel mine, JComponent find, String mineKey, String findKey, Browse extra, String extraKey) {
        return tabbed(page, mine, find, mineKey, findKey, extra, extraKey, null, null);
    }

    /** 26.11.2026: ще «Набори модів» ({@code sets}) другою вкладкою, між своїм і пошуком, якщо не null. */
    private JPanel tabbed(int page, JPanel mine, JComponent find, String mineKey, String findKey, Browse extra, String extraKey,
                          JComponent sets, String setsKey) {
        JPanel p = page();
        if (find == null) {
            p.add(mine, "wmin 0");
            return p;
        }
        List<String> labels = new ArrayList<String>();
        List<JComponent> panes = new ArrayList<JComponent>();
        labels.add(tr(mineKey));
        panes.add(mine);
        if (sets != null) {
            labels.add(tr(setsKey));
            panes.add(sets);
        }
        labels.add(tr(findKey));
        panes.add(find);
        if (extra != null) {
            labels.add(tr(extraKey));
            panes.add(extra);
        }
        SubTabs t = new SubTabs(labels.toArray(new String[0]), panes.toArray(new JComponent[0]));
        subTabs[page] = t;
        JPanel row = new JPanel(Mig.of("insets 0, fillx", "[grow,fill]", "[36!]"));
        row.setOpaque(false);
        row.add(t, "wmin 0, wmax " + (160 * panes.size() + 140) + ", h 36!");
        p.add(row, "wmin 0");
        for (JComponent c : panes) {
            p.add(c, "wmin 0, hidemode 3");
            c.setVisible(c == mine);
        }
        return p;
    }

    /** Перемикач підвкладок «таблетками» в стилі вигляду (дві чи три: 17.11.2026 «Модпаки»). */
    private final class SubTabs extends JComponent {
        final String[] labels;
        final JComponent[] panes;
        /** Пошук, що вантажиться заздалегідь (друга вкладка); третя вантажиться лише при відкритті. */
        final SchemPage.Lazy find;
        /** Місце пошуку серед вкладок. */
        final int findIndex;
        int selected, hover = -1;

        int at(int x) {
            int n = labels.length;
            return Math.max(0, Math.min(n - 1, (x - 4) * n / Math.max(1, getWidth() - 8)));
        }

        SubTabs(String[] labels, JComponent[] panes) {
            this.labels = labels;
            this.panes = panes;
            // 26.11.2026: пошук не обов'язково другий («Набори модів» між «Мої» і «Знайти»)
            SchemPage.Lazy f = null;
            int fi = 1;
            for (int k = 0; k < panes.length && f == null; k++) {
                if (panes[k] instanceof SchemPage.Lazy) {
                    f = (SchemPage.Lazy) panes[k];
                    fi = k;
                }
            }
            this.find = f;
            this.findIndex = fi;
            setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.PLAIN, 13.5f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mousePressed(java.awt.event.MouseEvent e) {
                    select(at(e.getX()));
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    hover = -1;
                    repaint();
                }
            });
            addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
                @Override
                public void mouseMoved(java.awt.event.MouseEvent e) {
                    int h = at(e.getX());
                    if (h != hover) {
                        hover = h;
                        repaint();
                    }
                }
            });
        }

        void select(int i) {
            selected = i;
            for (int k = 0; k < panes.length; k++) panes[k].setVisible(k == i);
            if (i != findIndex && panes[i] instanceof Browse) ((Browse) panes[i]).loadIfNeeded();
            if (panes[i] instanceof ModSetsPage) ((ModSetsPage) panes[i]).loadIfNeeded();
            Container sp = SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
            if (sp != null) {
                sp.revalidate();
                SwingUtilities.invokeLater(() -> ((JScrollPane) sp).getVerticalScrollBar().setValue(0));
            }
            repaint();
            shown();
        }

        /**
         * Сторінку відкрито: популярне вантажиться одразу, навіть якщо вибрано «Мої» (17.11.2026: щоб на «Знайти» вже
         * було готове). На «Моди» трохи пізніше, щоб не заважати читанню списку модів.
         */
        void shown() {
            if (selected == findIndex || find.ready()) {
                find.loadIfNeeded();
                return;
            }
            javax.swing.Timer t = new javax.swing.Timer(find.delay(),
                    e -> {
                        if (isDisplayable()) find.loadIfNeeded();
                    });
            t.setRepeats(false);
            t.start();
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(Fonts.derive(getFont(), Font.BOLD));
            int w = 0;
            for (String l : labels) w = Math.max(w, com.gummer.launcher.look.TextFit.widest(fm.getFont(), l) + 40);
            return new Dimension(w * labels.length + 8, 36);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, 36);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            com.gummer.launcher.look.TextAA.apply(g2);
            int w = getWidth(), h = getHeight();
            int arc = pal.library() ? h : pal.glass() ? 14 : 8;
            // доріжка
            // 20.11.2026: по фізичних пікселях (look.Edge)
            com.gummer.launcher.look.Edge.pill(g2, 0, 0, w, h, arc, pal.glass() ? new Color(255, 255, 255, 12) : pal.surface,
                    pal.library() ? null : pal.glass() ? new Color(255, 255, 255, 30) : pal.line);
            int n = labels.length, cell = (w - 8) / n;
            for (int i = 0; i < n; i++) {
                int x = 4 + i * cell, y = 4, sw = i == n - 1 ? w - 8 - cell * (n - 1) : cell, sh = h - 8;
                boolean on = selected == i;
                int a = Math.max(2, arc - 6);
                if (on) {
                    if (pal.glass()) {
                        com.gummer.launcher.look.Edge.pill(g2, x, y, sw, sh, a, new Color(255, 255, 255, 38), new Color(255, 255, 255, 52));
                    } else {
                        g2.setColor(pal.library() ? pal.surface3 : pal.surface2);
                        g2.fillRoundRect(x, y, sw, sh, a, a);
                        if (!pal.library()) {
                            g2.setColor(pal.accentHover);
                            g2.fillRoundRect(x + 10, y + sh - 3, sw - 20, 3, 3, 3);
                        }
                    }
                } else if (hover == i) {
                    g2.setColor(pal.glass() ? new Color(255, 255, 255, 14) : pal.surface2);
                    g2.fillRoundRect(x, y, sw, sh, a, a);
                }
                Font f = on ? Fonts.derive(getFont(), Font.BOLD) : getFont();
                g2.setFont(f);
                FontMetrics fm = g2.getFontMetrics();
                String s = labels[i];
                while (fm.stringWidth(s) > sw - 16 && s.length() > 4) s = s.substring(0, s.length() - 2) + "…";
                g2.setColor(on || hover == i ? pal.text : pal.text2);
                g2.drawString(s, x + (sw - fm.stringWidth(s)) / 2, y + (sh - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    /**
     * 17.11.2026: картка «Знайти на Modrinth» на сторінках ресурспаків і шейдерів. Популярне під версію гри цієї збірки
     * вантажиться при першому відкритті сторінки, пошук за Enter чи кнопкою, «Показати ще» по 20. «Встановити» качає
     * найновішу версію під цю гру (ModrinthBrowse.install) у теку сторінки і оновлює список вище.
     *
     * <p>24.11.2026 (власник: «в "знайти моди" нехай буде підвкладка "Знайти на Modrinth" та "Знайти на CurseForge". Те
     * саме з шейдерами і ресурспаками, і те саме з модпаками»): замість заголовка перемикач джерела. CurseForge шукає і
     * ставить через curseforge.CurseBrowse (той самий фільтр гри і завантажувача, залежності модів, журнал
     * поставленого); фільтра «Клієнт / Сервер» там немає, бо CurseForge цього не знає.</p>
     */
    private final class Browse extends JPanel implements SchemPage.Lazy {
        final com.gummer.launcher.manage.ModrinthBrowse.Kind kind;
        /** Шукати на CurseForge, а не на Modrinth. */
        boolean curse;
        final File dir;
        final Runnable refresh;
        final String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        final String[] loaders;
        final JTextField query = com.gummer.launcher.look.SearchFocus.of(new JTextField());
        final JPanel results = column();
        /** 06.12.2026: «Завантажую» з крапками, що біжать; висота і ширина однакові з крапками і без. */
        final com.gummer.launcher.look.Loading.Dots status = new com.gummer.launcher.look.Loading.Dots();
        final JButton more = LookUi.secondary(new JButton(tr("manage.browse.more")));
        /** 17.11.2026: лише для модів: популярне, для клієнта, для сервера. 25.12.2026 (ідея №42): усі фільтри, для всіх видів. */
        final ModFilters filter = new ModFilters(launcher, true, () -> search(false));
        /** 25.12.2026 (ідея №42): «Обрані моди» цієї збірки; живуть і після закриття вікна. */
        final com.gummer.launcher.manage.ModCart cart;
        /** Кнопки показаних рядків: після «Встановити обране» вони стають «Встановлено» без нового пошуку. */
        final java.util.Map<String, Runnable> marks = new java.util.HashMap<String, Runnable>();
        final Runnable cartChanged;
        int autoPages;
        boolean loaded;
        int offset, total, generation;
        /** 24.11.2026: рядки результатів, що чекають, поки пошук з'явиться на екрані (див. search). */
        Runnable parked;

        Browse(com.gummer.launcher.manage.ModrinthBrowse.Kind kind, File dir, Runnable refresh) {
            super(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[grow,fill]", ""));
            setOpaque(false);
            this.kind = kind;
            this.dir = dir;
            this.refresh = refresh;
            this.loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(kind, instance);
            this.cart = kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD && game != null && loaders != null && loaders.length > 0
                    ? com.gummer.launcher.manage.ModCart.of(instance.getName()) : null;
            this.cartChanged = results::repaint;
            if (cart != null) cart.listen(cartChanged);
            filter.kind(kind, false);
            JPanel c = card();
            boolean noShaders = kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.SHADER && loaders == null;
            final JTextArea hintText = LookUi.body(hintFor(false, noShaders), true);
            // позначки «клієнт / сервер» є лише в Modrinth, з CurseForge легенда ховається
            final JTextArea legend = kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD ? LookUi.body(tr("manage.side.legend"), true) : null;
            if (noShaders) {
                c.add(LookUi.title(tr("manage.browse.title"), 15f));
            } else {
                // ListModeSwitch: перший підпис праворуч, другий ліворуч; ліворуч Modrinth
                com.gummer.launcher.look.ListModeSwitch source = new com.gummer.launcher.look.ListModeSwitch(
                        tr("manage.browse.titleCurse"), tr("manage.browse.title"), true, modrinth -> {
                    if (curse == !modrinth) return;
                    curse = !modrinth;
                    hintText.setText(hintFor(curse, false));
                    filter.kind(kind, curse);
                    if (legend != null) legend.setVisible(!curse);
                    loaded = true;
                    search(false);
                });
                c.add(source, "w 0:360:100%, h 32!"); // у найменшому вікні тверді 360 розпирали картку за край
            }
            c.add(hintText, "wmin 0");
            if (legend != null) c.add(legend, "wmin 0, gaptop 4, hidemode 3");
            if (!noShaders) {
                JButton go = LookUi.secondary(new JButton(tr("manage.browse.search")));
                JPanel row = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow,fill][][]", "[32!]"));
                row.setOpaque(false);
                query.putClientProperty("JTextField.placeholderText", tr(kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK
                        ? "manage.browse.placeholderModpacks" : kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.SHADER
                        ? "manage.browse.placeholderShaders" : kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD
                        ? "manage.browse.placeholderMods" : "manage.browse.placeholderPacks"));
                row.add(query, "wmin 0, h 32!");
                row.add(filter, "h 32!");
                row.add(go, "h 32!");
                c.add(row, "wmin 0, gaptop 6");
                status.setForeground(pal.text3);
                status.setFont(status.getFont().deriveFont(12f));
                c.add(status, "wmin 0, gaptop 2");
                c.add(results, "wmin 0, gaptop 4");
                JPanel moreRow = new JPanel(Mig.of("insets 0, fillx", "push[]push", "[32!]"));
                moreRow.setOpaque(false);
                moreRow.add(more, "h 32!");
                more.setVisible(false);
                c.add(moreRow, "wmin 0, gaptop 4, hidemode 3");
                go.addActionListener(e -> search(false));
                query.addActionListener(e -> search(false));
                more.addActionListener(e -> search(true));
            }
            add(c, "wmin 0");
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && parked != null) {
                    Runnable r = parked;
                    parked = null;
                    SwingUtilities.invokeLater(r);
                }
            });
        }

        /** 25.12.2026 (ідея №42): список обраного перед завантаженням у цю збірку. */
        void openCart() {
            new ModCartUi.Window(InstanceManageDialog.this, launcher, cart,
                    new ArrayList<ModCartUi.Target>(java.util.Collections.singletonList(new ModCartUi.Target(instance))), w -> {
                if (w.done.isEmpty()) return;
                changed = true;
                for (String id : w.done) {
                    Runnable mark = marks.get(id);
                    if (mark != null) mark.run();
                }
                refresh.run();
            }).setVisible(true);
        }

        /** Підказка над пошуком: що показано (для модпаків ще звідки). */
        String hintFor(boolean cf, boolean noShaders) {
            return noShaders ? tr("manage.browse.noShaders")
                    : kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK
                    ? tr(cf ? "manage.browse.hintModpacksCurse" : "manage.browse.hintModpacks", game, loaderTitle(loaders))
                    : kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD
                    ? (game == null ? tr("manage.browse.hintNoVersion")
                    : !instance.isBuiltIn() && !instance.isCopy() ? tr("manage.browse.hintModsPack", game)
                    : tr("manage.browse.hintMods", game, loaderTitle(loaders)))
                    : game != null ? tr("manage.browse.hint", game) : tr("manage.browse.hintNoVersion");
        }

        /**
         * Завантажувач для пошуку CurseForge (там один): моди за останнім зі списку збірки (у Quilt це Fabric, модів під
         * Quilt на CurseForge мало), модпаки за своїм; ресурспаки і шейдери без нього.
         */
        String curseLoader() {
            if (loaders == null || loaders.length == 0) return null;
            if (kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD) return loaders[loaders.length - 1];
            return kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK ? loaders[0] : null;
        }

        /** «Завантажую» без трьох крапок у кінці: їх малює {@link com.gummer.launcher.look.Loading.Dots}. */
        String busyText() {
            return tr("manage.browse.loading").replaceAll("[.…]+$", "");
        }

        boolean todoEmpty(List<?> l) {
            return l == null || l.isEmpty();
        }

        @Override
        public void loadIfNeeded() {
            if (loaded) return;
            loaded = true;
            search(false);
        }

        @Override
        public boolean ready() {
            return loaded;
        }

        @Override
        public int delay() {
            return kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD ? 700 : 150;
        }

        void search(final boolean append) {
            final int gen = append ? generation : ++generation;
            final int from = append ? offset : 0;
            final String q = query.getText();
            final com.gummer.launcher.manage.ModrinthBrowse.Filter f = filter.side();
            final String cats = filter.categories(), narrow = filter.key();
            final Integer curseCat = filter.curseCategory();
            final boolean open = filter.open(), hide = filter.hidden();
            final boolean cf = curse;
            status.busy(busyText());
            more.setEnabled(false);
            // 06.12.2026 (гаммер: «підгрузка до пів секунди, і гравець її БАЧИТЬ»; потім «новий пошук -- анімація
            // завантаження -- новий результат»): старі результати прибираються одразу, на їхньому місці сірі заглушки
            // карток тієї ж висоти, над ними «Завантажую» з крапками
            if (!append) {
                marks.clear();
                autoPages = 0;
                results.removeAll();
                com.gummer.launcher.look.Loading.fill(results, 5, HIT_ROW_H, ICON, "wmin 0");
                results.revalidate();
                results.repaint();
            }
            // 17.11.2026: свій пул Modrinth замість спільного SwingWorker; «Встановлено» рахується тут же у фоні
            // (для модів це читання всіх jar збірки, у потоці інтерфейсу воно підвішувало вікно)
            com.gummer.launcher.manage.ModrinthBrowse.POOL.execute(() -> {
                com.gummer.launcher.manage.ModrinthBrowse.Page found = null;
                Exception error = null;
                try {
                    // 05.12.2026: розумний пошук (помилки, «IBEEditor», спершу збіг назви, під ним опис), див. SmartSearch
                    found = com.gummer.launcher.manage.SmartSearch.search((cf ? "cf|" : "mr|") + narrow + "|manage|" + game + "|"
                                    + (loaders == null ? "" : String.join(",", loaders)), kind, q, from, true,
                            (qq, off) -> cf ? com.gummer.launcher.curseforge.CurseBrowse.search(launcher, kind, qq, game, curseLoader(), curseCat,
                                    com.gummer.launcher.curseforge.CurseBrowse.Sort.BEST, off)
                                    : com.gummer.launcher.manage.ModrinthBrowse.search(kind, qq, game, loaders, off, f,
                                    com.gummer.launcher.manage.ModrinthBrowse.Sort.BEST, cats, open));
                    for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : found.hits) h.installed = looksInstalled(h);
                    // 19.12.2026 (тест 1.46, 62, гаммер: «навіть попри присутність "трьох крапочок" я бачу підгрузку
                    // картинок ресурспаків на власних очах»): іконки вантажаться під крапками, список одразу з ними
                    com.gummer.launcher.manage.ModrinthBrowse.preloadIcons(found.hits, 1500);
                } catch (Exception ex) {
                    error = ex;
                }
                final com.gummer.launcher.manage.ModrinthBrowse.Page result = found;
                final Exception failed = error;
                // 20.12.2026 (гаммер: «нехай і підказка на курсфорджі є теж з'являється після трьох крапок»): список чекає
                // на підказку під тими самими крапками, але не довше OTHER_WAIT_MS; запізніла з'явиться потім
                Extra hint = null;
                if (!append && gen == generation) {
                    java.util.concurrent.CompletableFuture<Extra> other = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> extra(gen, q, cf, result), com.gummer.launcher.manage.ModrinthBrowse.POOL);
                    try {
                        hint = other.get(ModrinthPage.OTHER_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                    } catch (java.util.concurrent.TimeoutException ex) {
                        other.thenAccept(late -> SwingUtilities.invokeLater(() -> {
                            if (gen != generation || late == null) return;
                            place(late);
                            results.revalidate();
                            results.repaint();
                            relayoutLater(results);
                        }));
                    } catch (Exception ex) {
                        java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.INFO,
                                "Search hint failed: " + q, ex);
                    }
                }
                final Extra extra = hint;
                SwingUtilities.invokeLater(() -> {
                    if (gen != generation) return; // уже новий пошук
                    more.setEnabled(true);
                    if (!append) results.removeAll(); // старі результати чи заглушки (див. вище)
                    List<com.gummer.launcher.manage.ModrinthBrowse.Hit> hits = java.util.Collections.emptyList();
                    try {
                        if (failed != null) throw failed;
                        com.gummer.launcher.manage.ModrinthBrowse.Page page = result;
                        total = page.total;
                        offset = from + page.hits.size();
                        hits = page.hits;
                        // CurseForge більше 10000 не рахує (curseforge.CurseBrowse.MAX_RESULTS)
                        status.idle(total == 0 ? tr("manage.browse.nothing")
                                : cf && total >= com.gummer.launcher.curseforge.CurseBrowse.MAX_RESULTS ? tr("cpage.foundMany")
                                : tr("manage.browse.found", total));
                        more.setVisible(offset < total && !page.hits.isEmpty());
                    } catch (Exception ex) {
                        status.idle(tr(cf ? "manage.browse.failedCurse" : "manage.browse.failed"));
                        more.setVisible(false);
                    }
                    if (extra != null) place(extra);
                    if (todoEmpty(hits)) {
                        results.revalidate();
                        results.repaint();
                    }
                    // 24.11.2026 (власник: «інтерфейс лаунчера має "літати"»): 20 рядків з описами разом тримали вікно
                    // ~75 мс; тепер порціями по 5 наступними подіями, вікно між ними відповідає. І лише коли пошук на
                    // екрані: результати, що приходять до прихованої «Знайти» (вона вантажиться наперед), раніше
                    // розкладались при першому ж кліку на іншу сторінку («Шейдери» на збірці зі 196 модами: 75 мс)
                    final List<com.gummer.launcher.manage.ModrinthBrowse.Hit> todo = new ArrayList<com.gummer.launcher.manage.ModrinthBrowse.Hit>();
                    for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : hits) if (!hide || !h.installed) todo.add(h);
                    final boolean next = hide && todo.size() < 6 && more.isVisible() && autoPages < 5;
                    final int[] at = {0};
                    final int[] keep = {Integer.MIN_VALUE};
                    final JScrollPane[] sp = new JScrollPane[1];
                    final Runnable[] step = new Runnable[1];
                    step[0] = () -> {
                        if (gen != generation) return; // уже новий пошук
                        if (!isShowing()) {
                            parked = step[0]; // продовжить hierarchyChanged, щойно «Знайти» відкриють
                            return;
                        }
                        if (keep[0] == Integer.MIN_VALUE) {
                            // нові рядки не мають прокручувати сторінку (опис у JTextArea тягне прокрутку до себе)
                            sp[0] = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, Browse.this);
                            keep[0] = sp[0] != null ? sp[0].getVerticalScrollBar().getValue() : -1;
                        }
                        int to = Math.min(todo.size(), at[0] + HIT_ROWS_CHUNK);
                        for (int k = at[0]; k < to; k++) results.add(new HitRow(todo.get(k)), "wmin 0");
                        final boolean firstChunk = at[0] == 0;
                        at[0] = to;
                        results.revalidate();
                        results.repaint();
                        if (firstChunk) settleNow(results); // 14.12.2026: картки замість заглушок одразу з остаточною висотою
                        if (to < todo.size()) {
                            SwingUtilities.invokeLater(step[0]);
                            return;
                        }
                        // 17.11.2026: описи нових рядків спершу міряються без ширини (вищими), і під списком лишалась
                        // порожнеча перед «Показати ще»; розкласти ще раз з остаточною шириною
                        relayoutLater(results);
                        if (sp[0] != null) SwingUtilities.invokeLater(() -> sp[0].getVerticalScrollBar().setValue(keep[0]));
                        // 25.12.2026: «Не показувати встановлені» сховало майже всю сторінку: наступна без кліку, до 5 поспіль
                        if (next) {
                            autoPages++;
                            search(true);
                        }
                    };
                    step[0].run();
                });
            });
        }

        /**
         * 20.12.2026 (гаммер: «на модрінті нема, на курсфордж мені похуй, мода нема»): на вибраному сайті мода з такою
         * назвою під цю збірку немає (чи сайт не відповів): той самий пошук на другому сайті, і знайдене стає нагорі
         * списку зі звичайним «Встановити». Лише коли немає і там, {@link #elsewhere} шукає інші версії гри.
         * Не з потоку інтерфейсу; {@code main} null: вибраний сайт не відповів.
         */
        Extra extra(final int gen, final String q, final boolean cf, final com.gummer.launcher.manage.ModrinthBrowse.Page main) {
            final java.util.List<String> qs = java.util.Collections.singletonList(q == null ? "" : q);
            int best = 0;
            if (main != null) {
                for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : main.hits) {
                    best = Math.max(best, com.gummer.launcher.manage.SmartSearch.tier(h, qs));
                }
            }
            final boolean none = main == null || main.total == 0;
            if (best == 3) return null; // точна назва вже в списку: підказка зайва, і чекати нема чого
            if (game == null || q == null || q.trim().length() < 3
                    || kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD && (loaders == null || loaders.length == 0)) {
                return main != null ? elsewhere(gen, q, cf, main) : null;
            }
            final List<com.gummer.launcher.manage.ModrinthBrowse.Hit> out = new ArrayList<com.gummer.launcher.manage.ModrinthBrowse.Hit>();
            try {
                com.gummer.launcher.manage.ModrinthBrowse.Page other = com.gummer.launcher.manage.SmartSearch.search(
                        (cf ? "mr" : "cf") + "|other|" + game + "|" + (loaders == null ? "" : String.join(",", loaders)), kind, q, 0, true,
                        (qq, off) -> cf ? com.gummer.launcher.manage.ModrinthBrowse.search(kind, qq, game, loaders, off)
                                : com.gummer.launcher.curseforge.CurseBrowse.search(launcher, kind, qq, game, curseLoader(), null,
                                com.gummer.launcher.curseforge.CurseBrowse.Sort.BEST, off));
                for (int min = 3; min >= (none ? 1 : 3) && out.isEmpty(); min--) {
                    for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : other.hits) {
                        if (out.size() < 3 && com.gummer.launcher.manage.SmartSearch.tier(h, qs) >= min) out.add(h);
                    }
                }
                for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : out) h.installed = looksInstalled(h);
                com.gummer.launcher.manage.ModrinthBrowse.preloadIcons(out, 1500);
            } catch (Exception ex) {
                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.INFO,
                        "Search on the other site failed: " + q, ex);
            }
            if (out.isEmpty()) return main != null ? elsewhere(gen, q, cf, main) : null;
            Extra e = new Extra();
            e.title = tr("manage.browse.otherTitle", cf ? "Modrinth" : "CurseForge");
            for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : out) e.rows.add(new Object[]{h, null});
            if (main != null && none) e.status = tr("manage.browse.otherOnly", cf ? "CurseForge" : "Modrinth", cf ? "Modrinth" : "CurseForge");
            return e;
        }

        /** Підказка над списком: заголовок, рядки {Hit, перелік версій або null} і новий рядок стану (може бути null). */
        private final class Extra {
            String title, status;
            boolean cf;
            final List<Object[]> rows = new ArrayList<Object[]>();
        }

        /** Поставити підказку нагорі списку (потік інтерфейсу). */
        void place(Extra e) {
            int at = 0;
            JLabel head = new JLabel(e.title);
            head.setForeground(pal.text2);
            head.setFont(Fonts.derive(head.getFont(), Font.BOLD, 12.5f));
            results.add(head, "wmin 0, gaptop 2", at++);
            for (Object[] o : e.rows) results.add(new HitRow((com.gummer.launcher.manage.ModrinthBrowse.Hit) o[0], (String) o[1], e.cf), "wmin 0", at++);
            if (e.status != null) status.setText(e.status);
        }

        /**
         * 05.12.2026 (гаммер: «IBE Editor я тільки на 1.19 знайшов і переклацав всьо в кожній версії. бісить»): пошук
         * збірки фільтрує за версією гри і завантажувачем, і мод, якого під них немає, не показувався зовсім. Тепер другим
         * запитом без фільтра шукаються моди з тією ж назвою; ті, що є лише під інші версії, стають нагорі списку сірими,
         * без «Встановити», з переліком версій і кнопкою «Відкрити в «Додати +»». Лише моди і лише пошук за назвою.
         * 20.12.2026: на обох сайтах. Кроки: 0 точна назва тут, 1 точна назва на другому сайті, 2 схожі тут, 3 схожі там.
         */
        Extra elsewhere(final int gen, final String q, final boolean asked, final com.gummer.launcher.manage.ModrinthBrowse.Page main) {
            // під збірку щось знайшлось: схожі назви з другого сайту вже зайві
            for (int pass = 0; pass <= (main.total == 0 ? 3 : 2) && gen == generation; pass++) {
                Extra e = elsewhere(gen, q, asked, main, pass);
                if (e != null) return e;
            }
            return null;
        }

        private Extra elsewhere(final int gen, final String q, final boolean asked, final com.gummer.launcher.manage.ModrinthBrowse.Page main, final int pass) {
            final boolean cf = asked != (pass % 2 == 1);
            final boolean exact = pass < 2;
            if (kind != com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD || game == null || q == null || q.trim().length() < 3) return null;
            final java.util.Set<String> seen = new java.util.HashSet<String>();
            for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : main.hits) seen.add(h.id);
            final boolean none = main.total == 0;
            final String[] need = cf ? (curseLoader() != null ? new String[]{curseLoader()} : null) : loaders;
            if (need == null) return null;
            final List<Object[]> out = new ArrayList<Object[]>();
            try {
                // 05.12.2026: той самий розумний пошук, щоб «IBEEditor» чи «jorneymap» знаходили мод і тут
                com.gummer.launcher.manage.ModrinthBrowse.Page any = com.gummer.launcher.manage.SmartSearch.search(
                        (cf ? "cf" : "mr") + "|elsewhere", kind, q, 0, true, (qq, off) -> cf
                                ? com.gummer.launcher.curseforge.CurseBrowse.search(launcher, kind, qq, null, null, null,
                                com.gummer.launcher.curseforge.CurseBrowse.Sort.BEST, off)
                                : com.gummer.launcher.manage.ModrinthBrowse.search(kind, qq, null, null, off));
                List<com.gummer.launcher.manage.ModrinthBrowse.Hit> cand = new ArrayList<com.gummer.launcher.manage.ModrinthBrowse.Hit>();
                java.util.List<String> qs = java.util.Collections.singletonList(q);
                for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : any.hits) {
                    // під збірку щось знайшлось: лише мод з точно цією назвою (на «Sodium» інакше лізли «Create
                    // Fabric Sodium Fix» і подібні); нічого не знайшлось: і схожі назви, з помилкою теж
                    if (seen.contains(h.id)) continue;
                    int t = com.gummer.launcher.manage.SmartSearch.tier(h, qs);
                    if (exact || !none ? t == 3 : t >= 1) cand.add(h);
                }
                // найкращий збіг пошуку без фільтра і є той мод, що шукали («tacz» → «[TaCZ] Timeless and Classics
                // Zero»): якщо під збірку його немає, теж показати; для «jei», «Sodium» він уже серед знайдених
                if (!exact && !none && !any.hits.isEmpty()) {
                    com.gummer.launcher.manage.ModrinthBrowse.Hit top = any.hits.get(0);
                    if (!seen.contains(top.id) && !cand.contains(top)) cand.add(0, top);
                }
                // під збірку нічого, а назва не збіглась дослівно («IBE» замість «IBE Editor»): два найкращі збіги пошуку
                if (!exact && cand.isEmpty() && none) {
                    for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : any.hits) {
                        if (cand.size() >= 2) break;
                        if (!seen.contains(h.id)) cand.add(h);
                    }
                }
                for (com.gummer.launcher.manage.ModrinthBrowse.Hit h : cand) {
                    if (out.size() >= 3 || gen != generation) break;
                    List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion> vs = cf
                            ? com.gummer.launcher.curseforge.CurseBrowse.modVersions(launcher, h)
                            : com.gummer.launcher.manage.ModrinthBrowse.modVersions(h.id);
                    // версія під збірку є (мод просто далі в списку) чи немає жодної, яку лаунчер уміє поставити
                    if (vs.isEmpty() || com.gummer.launcher.manage.ModrinthBrowse.fits(vs, game, need)) continue;
                    out.add(new Object[]{h, com.gummer.launcher.manage.ModrinthBrowse.availability(vs, 8)});
                }
            } catch (Exception ex) {
                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.INFO,
                        "Search without version filter failed: " + q, ex);
            }
            if (out.isEmpty()) return null;
            Extra x = new Extra();
            x.title = tr("manage.browse.elsewhereTitle", loaderTitle(need), game);
            x.cf = cf;
            x.rows.addAll(out);
            if (none) x.status = tr("manage.browse.elsewhereOnly");
            return x;
        }

        /** Чи вже лежить файл, схожий на цей проєкт (назва файлу починається з його slug). */
        /**
         * 17.11.2026: модпак стає новою збіркою: прогрес у вікні (моди качаються одразу, по 6), потім головне вікно
         * перечитує список і вибирає нову збірку. Ця збірка і її моди не змінюються.
         */
        void installModpack(final com.gummer.launcher.manage.ModrinthBrowse.Hit h, final JButton install) {
            if (!SwingHelper.confirmDialog(InstanceManageDialog.this, tr("manage.browse.modpackConfirm", h.title, game,
                    loaderTitle(loaders)), tr("manage.browse.modpackConfirmTitle"))) return;
            install.setEnabled(false);
            com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.installing"));
            final com.gummer.launcher.modrinth.MrpackPacks importer = new com.gummer.launcher.modrinth.MrpackPacks();
            final Fetch.Mark mark = Fetch.mark();
            final com.skcraft.concurrency.ObservableFuture<String> future = Fetch.start(InstanceManageDialog.this, launcher, h.title, null, true,
                    () -> com.gummer.launcher.manage.ModSources.installPack(launcher, h, game, loaders, importer), importer,
                    tr("manage.browse.modpackProgressTitle"), tr("manage.browse.modpackProgress", h.title));
            future.addListener(() -> Fetch.then(mark, () -> {
                try {
                    String name = future.get();
                    com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.installed"));
                    com.gummer.launcher.stats.LaunchStats.added(launcher, "modpack");
                    host.copyCreated(name);
                    toast(tr("manage.browse.modpackDone", h.title));
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    install.setEnabled(true);
                    com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.install"));
                    if (t instanceof java.util.concurrent.CancellationException || t instanceof InterruptedException) return; // 23.12.2026: «Скасувати»
                    boolean noVersion = com.gummer.launcher.manage.ModrinthBrowse.NO_VERSION.equals(t.getMessage());
                    toast(noVersion ? tr("manage.browse.noVersion", h.title, game != null ? game : "?")
                            : tr("manage.browse.installFailed", h.title));
                    if (!noVersion) java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName())
                            .log(java.util.logging.Level.WARNING, "Modpack install failed: " + h.slug, t);
                }
            }), com.skcraft.launcher.util.SwingExecutor.INSTANCE);
        }

        boolean looksInstalled(com.gummer.launcher.manage.ModrinthBrowse.Hit h) {
            if (kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK) return com.gummer.launcher.modrinth.MrpackPacks.hasProject(launcher, h.id);
            return com.gummer.launcher.manage.ModrinthBrowse.looksInstalled(dir, h.id, h.slug);
        }

        /** Рядок результату: іконка, назва, автор і завантаження, опис, «Сторінка», «Встановити». */
        /** Скільки рядків пошуку додається за одну подію потоку інтерфейсу. */
        private static final int HIT_ROWS_CHUNK = 5;
        /** Приблизна висота картки результату (іконка 40, назва, опис у два рядки): для заглушок. */
        private static final int HIT_ROW_H = 80;

        final class HitRow extends JPanel {
            HitRow(final com.gummer.launcher.manage.ModrinthBrowse.Hit h) {
                this(h, null, false);
            }

            /**
             * @param elsewhere не null: мода немає під цю збірку, це перелік версій, під які він є (див. {@link #elsewhere});
             *                  рядок без «Встановити» і «Версія...», з підказкою і «Відкрити в «Додати +»»
             */
            HitRow(final com.gummer.launcher.manage.ModrinthBrowse.Hit h, final String elsewhere, final boolean cf) {
                super(Mig.of("insets 8 10 8 8, gap 12 2, fillx", "[" + ICON + "!][grow,fill][]", "[]"));
                setOpaque(false);
                // 17.11.2026: іконка з пам'яті одразу, інакше у своєму пулі Modrinth (6 паралельно); довантажена лише
                // перемальовується: раніше кожна з 20 іконок перераховувала розкладку всієї сторінки
                Image known = com.gummer.launcher.manage.ModrinthBrowse.cachedIcon(h.iconUrl);
                final ModIcon iconView = new ModIcon(known, h.title);
                add(iconView, "spany 3, aligny top, w " + ICON + "!, h " + ICON + "!");
                if (h.iconUrl != null && known == null) {
                    com.gummer.launcher.manage.ModrinthBrowse.POOL.execute(() -> {
                        final Image img = com.gummer.launcher.manage.ModrinthBrowse.icon(h.iconUrl);
                        if (img == null) return;
                        SwingUtilities.invokeLater(() -> iconView.setImage(img));
                    });
                }
                JLabel name = new JLabel(h.title);
                name.setFont(Fonts.derive(name.getFont(), Font.BOLD, 13.5f));
                name.setForeground(pal.text);
                if (kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD && h.side != null) {
                    // 17.11.2026: де працює мод (клієнт, сервер, обидва)
                    JPanel line = new JPanel(Mig.of("insets 0, gap 8", "[]", "[]"));
                    line.setOpaque(false);
                    line.add(name, "wmin 0");
                    line.add(sideTag(h.side));
                    add(line, "wmin 0");
                } else {
                    add(name, "wmin 0");
                }
                final JButton install = LookUi.secondary(new JButton(tr("manage.browse.install")));
                // 26.11.2026 (власник: «дозволь обирати версії модів перед установкою»): поруч «Версія...», список версій
                // під цю збірку; «Встановити» як раніше ставить найновішу, що підходить
                final JButton versions = LookUi.secondary(new JButton(tr("manage.version.button")));
                versions.setToolTipText(tr("manage.version.tip"));
                versions.setVisible(kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD && !h.installed);
                if (h.installed) {
                    com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.installed"));
                    install.setEnabled(false);
                }
                // 26.11.2026: обидві в одній клітинці (split): схована «Версія...» в окремій колонці лишала проміжок між
                // колонками, і «Встановлено» стояло на 6 px лівіше за «Встановити» в сусідніх рядках
                JPanel actions = new JPanel(Mig.of("insets 0, gap 6, hidemode 3", "[right]", "[]"));
                actions.setOpaque(false);
                if (elsewhere != null) {
                    // 05.12.2026: під цю збірку версії немає: замість «Встановити» перехід у «Додати +» з цим модом
                    final JButton open = LookUi.secondary(new JButton(tr("manage.browse.elsewhereOpen")));
                    open.setToolTipText(tr(cf ? "manage.browse.elsewhereOpenTipCurse" : "manage.browse.elsewhereOpenTip"));
                    open.addActionListener(e -> {
                        final String url = com.gummer.launcher.manage.ModrinthBrowse.projectUrl(kind, h);
                        dispose();
                        SwingUtilities.invokeLater(() -> {
                            if (host == null || !host.openModPage(h, cf)) SwingHelper.openURL(url, getOwner());
                        });
                    });
                    actions.add(open, "h 32!");
                    name.setForeground(pal.text2);
                } else {
                    final boolean plus = cart != null && !h.installed;
                    final JButton add = plus ? new ModCartUi.Plus(cart, h) : null;
                    if (plus) actions.add(add, "w 32!, h 32!, split 3");
                    actions.add(versions, plus ? "h 32!" : "h 32!, split 2");
                    actions.add(install, "h 32!");
                    marks.put(h.id, () -> {
                        h.installed = true;
                        com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.installed"));
                        install.setEnabled(false);
                        versions.setVisible(false);
                        if (add != null) add.setVisible(false);
                    });
                }
                add(actions, "spany 3, aligny center, wrap");
                if (elsewhere != null) {
                    // 05.12.2026 (гаммер: «Там забагато тексту. Хоча нехай перерахунок версій буде, але якщо навести на
                    // підказку мишкою»): коротко, а версії у спливній підказці
                    JTextArea why = LookUi.body(tr("manage.browse.elsewhereHint"), true);
                    why.setFont(Fonts.derive(why.getFont(), Font.BOLD, 12f));
                    why.setForeground(pal.warn);
                    if (!elsewhere.isEmpty()) {
                        why.setToolTipText(tr("manage.browse.elsewhereHintTip", elsewhere));
                        name.setToolTipText(why.getToolTipText());
                    }
                    add(why, "skip 1, wmin 0, wrap");
                }
                com.gummer.launcher.look.DescPane desc = null; // 14.12.2026: опис українською
                if (h.description != null && !h.description.isEmpty()) {
                    JTextArea d = LookUi.body(cut(h.description, 200), true);
                    if (d.getCaret() instanceof javax.swing.text.DefaultCaret) {
                        ((javax.swing.text.DefaultCaret) d.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
                    }
                    d.setFont(d.getFont().deriveFont(12f));
                    d.setForeground(pal.text2);
                    desc = com.gummer.launcher.look.DescPane.of(d, h.description, h.title, 200);
                    add(desc, "skip 1, wmin 0, wrap");
                }
                if ((kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD || kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.RESOURCEPACK)
                        && com.gummer.launcher.manage.ModrinthBrowse.isXray(h)) {
                    add(xrayWarning(), "skip 1, wmin 0, wrap"); // 24.11.2026: червона позначка X-ray
                }
                JPanel meta = new JPanel(Mig.of("insets 0, gap 10", "[]", "[]"));
                meta.setOpaque(false);
                meta.add(small(tr("manage.browse.meta", h.author, downloads(h.downloads))), "wmin 0");
                JLabel site = new JLabel(tr("manage.browse.page"));
                site.setFont(site.getFont().deriveFont(12f));
                site.setForeground(pal.accent);
                site.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                final String url = com.gummer.launcher.manage.ModrinthBrowse.projectUrl(kind, h);
                site.setToolTipText(url);
                site.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        SwingHelper.openURL(url, InstanceManageDialog.this);
                    }
                });
                meta.add(site);
                add(meta, "skip 1, wmin 0");

                install.addActionListener(e -> {
                    if (kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MODPACK) {
                        installModpack(h, install);
                        return;
                    }
                    installHit(h, install, versions, null);
                });
                versions.addActionListener(e -> pickVersion(h, install, versions));
            }

            /** 26.11.2026: версії мода під цю збірку у фоні, потім вікно вибору; вибрана ставиться як звичайно. */
            void pickVersion(final com.gummer.launcher.manage.ModrinthBrowse.Hit h, final JButton install, final JButton versions) {
                versions.setEnabled(false);
                com.gummer.launcher.look.Loading.keepWidth(versions, tr("manage.browse.loading"));
                final boolean cf = com.gummer.launcher.curseforge.CurseBrowse.isCurseId(h.id);
                // 29.12.2026: на сайті картки версій під збірку немає чи він не відповів: версії того самого мода з другого
                final com.gummer.launcher.manage.ModrinthBrowse.Hit[] from = {h};
                new SwingWorker<List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion>, Void>() {
                    private List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion> list(com.gummer.launcher.manage.ModrinthBrowse.Hit x) throws Exception {
                        return com.gummer.launcher.curseforge.CurseBrowse.isCurseId(x.id)
                                ? com.gummer.launcher.curseforge.CurseBrowse.fileChoices(launcher, kind, x, game, loaders)
                                : ModVersionPicker.forBuild(com.gummer.launcher.manage.ModrinthBrowse.modVersions(x.id), game, loaders);
                    }

                    @Override
                    protected List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion> doInBackground() throws Exception {
                        java.io.IOException failed = null;
                        try {
                            List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion> own = list(h);
                            if (!own.isEmpty()) return own;
                        } catch (java.io.IOException ex) {
                            failed = ex;
                        }
                        com.gummer.launcher.manage.ModrinthBrowse.Hit o = com.gummer.launcher.manage.ModSources.other(kind, h);
                        List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion> there = o == null
                                ? java.util.Collections.<com.gummer.launcher.manage.ModrinthBrowse.PackVersion>emptyList() : list(o);
                        if (!there.isEmpty()) from[0] = o;
                        else if (failed != null) throw failed;
                        return there;
                    }

                    @Override
                    protected void done() {
                        versions.setEnabled(true);
                        com.gummer.launcher.look.Loading.keepWidth(versions, tr("manage.version.button"));
                        List<com.gummer.launcher.manage.ModrinthBrowse.PackVersion> vs;
                        try {
                            vs = get();
                        } catch (Exception ex) {
                            java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.INFO,
                                    "Mod versions failed: " + h.slug, ex);
                            toast(tr(cf ? "manage.browse.failedCurse" : "manage.browse.failed"));
                            return;
                        }
                        if (vs.isEmpty()) {
                            toast(tr("manage.browse.noVersion", h.title, game != null ? game : "?"));
                            return;
                        }
                        com.gummer.launcher.manage.ModrinthBrowse.PackVersion v = ModVersionPicker.pick(InstanceManageDialog.this, h.title,
                                loaderTitle(loaders) + " " + (game != null ? game : "?"), vs);
                        if (v == null) return;
                        if (from[0] != h) marks.put(from[0].id, marks.get(h.id)); // «Встановлено» на тій самій картці
                        installHit(from[0], install, versions, v.id);
                    }
                }.execute();
            }

            /** Поставити мод (ресурспак, шейдер): {@code versionId} вибрана версія, null найновіша, що підходить. */
            void installHit(final com.gummer.launcher.manage.ModrinthBrowse.Hit h, final JButton install, final JButton versions,
                            final String versionId) {
                    install.setEnabled(false);
                    versions.setEnabled(false);
                    com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.installing"));
                    final List<String> got = java.util.Collections.synchronizedList(new ArrayList<String>());
                    final List<String> missing = java.util.Collections.synchronizedList(new ArrayList<String>());
                    final List<String> conflicts = java.util.Collections.synchronizedList(new ArrayList<String>());
                    new SwingWorker<String, Void>() {
                        @Override
                        protected String doInBackground() throws Exception {
                            // 29.12.2026: не вийшло з сайту картки: той самий проєкт з другого
                            return com.gummer.launcher.manage.ModSources.installHit(kind, h, game, loaders, dir, got, missing, conflicts, versionId);
                        }

                        @Override
                        protected void done() {
                            try {
                                String file = get();
                                com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.installed"));
                                versions.setVisible(false);
                                Runnable mark = marks.get(h.id);
                                if (mark != null) mark.run();
                                if (cart != null) cart.remove(java.util.Collections.singleton(h.id));
                                if (kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD) changed = true;
                                refresh.run();
                                java.util.List<String> deps = new ArrayList<String>(got);
                                deps.remove(h.title);
                                toast(deps.isEmpty() ? tr("manage.browse.done", h.title)
                                        : tr("manage.browse.doneWithDeps", h.title, String.join(", ", deps)));
                                com.gummer.launcher.stats.LaunchStats.added(launcher, kind.projectType);
                                // 17.11.2026: чого бракує чи що заважає, гравець має побачити одразу, а не на вильоті гри
                                java.util.List<String> warn = new ArrayList<String>();
                                if (!missing.isEmpty()) warn.add(tr(com.gummer.launcher.curseforge.CurseBrowse.isCurseId(h.id)
                                        ? "manage.browse.depsMissingCurse" : "manage.browse.depsMissing", h.title, String.join(", ", missing), game != null ? game : "?"));
                                if (!conflicts.isEmpty()) warn.add(tr("manage.browse.depsConflict", h.title, String.join(", ", conflicts)));
                                if (!warn.isEmpty()) {
                                    JOptionPane.showMessageDialog(InstanceManageDialog.this, String.join("\n\n", warn),
                                            tr("manage.browse.depsTitle"), JOptionPane.WARNING_MESSAGE);
                                }
                                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Modrinth " + kind.projectType + " installed: " + file);
                            } catch (Exception ex) {
                                Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                                install.setEnabled(true);
                                versions.setEnabled(true);
                                com.gummer.launcher.look.Loading.keepWidth(install, tr("manage.browse.install"));
                                boolean noVersion = com.gummer.launcher.manage.ModrinthBrowse.NO_VERSION.equals(t.getMessage());
                                toast(noVersion ? tr("manage.browse.noVersion", h.title, game != null ? game : "?")
                                        // 25.11.2026 (тікет #122): жодна версія не йде під завантажувач збірки
                                        : t instanceof com.gummer.launcher.manage.ModUpdates.LoaderTooOld ? t.getLocalizedMessage()
                                        : com.gummer.launcher.curseforge.CurseBrowse.NOT_DOWNLOADED.equals(t.getMessage())
                                        ? tr("cpage.notDownloaded", h.title) : tr("manage.browse.installFailed", h.title));
                                if (!noVersion) java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).log(java.util.logging.Level.WARNING, "Install failed: " + h.id + " " + h.slug, t);
                            }
                        }
                    }.execute();
            }
        }
    }

    private static String loaderTitle(String[] loaders) {
        if (loaders == null || loaders.length == 0) return "?";
        String l = loaders[0];
        return l.equals("neoforge") ? "NeoForge" : Character.toUpperCase(l.charAt(0)) + l.substring(1);
    }

    static String downloads(long n) {
        if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1f M", n / 1_000_000.0);
        if (n >= 1_000) return String.format(Locale.ROOT, "%.0f K", n / 1_000.0);
        return String.valueOf(n);
    }

    /** Що зараз показано в списку файлів (ресурспаки, шейдери): підпис теки. */
    private final java.util.Map<JPanel, String> filesShown = new java.util.HashMap<JPanel, String>();

    private static String filesSignature(File[] files) {
        if (files == null) return "";
        StringBuilder b = new StringBuilder();
        for (File f : files) b.append(f.getName()).append('|').append(f.length()).append('|').append(f.lastModified()).append('\n');
        return b.toString();
    }

    /** Повернення на вкладку: перебудувати, лише якщо файли змінились. */
    private void fillFilesIfChanged(JPanel list, File dir, String ext) {
        File[] files = dir.listFiles(f -> f.isDirectory() || f.getName().toLowerCase(Locale.ROOT).endsWith("." + ext));
        String sig = filesSignature(files);
        if (sig.equals(filesShown.get(list))) return;
        fillFiles(list, dir, ext);
    }

    private void fillFiles(JPanel list, File dir, String ext) {
        list.removeAll();
        File[] files = dir.listFiles(f -> f.isDirectory() || f.getName().toLowerCase(Locale.ROOT).endsWith("." + ext));
        filesShown.put(list, filesSignature(files));
        JTextArea emptyText = emptyTexts.get(list);
        if (emptyText != null) emptyText.setVisible(false);
        if (files == null || files.length == 0) {
            // 17.11.2026: де є підвкладка «Знайти», порожній список підказує про неї
            boolean canFind = list == packsList ? packsBrowse != null : list == shadersList && shadersBrowse != null;
            String empty = list == packsList && packsLocked() ? "manage.files.emptyLocked"
                    : canFind ? "manage.files.emptyFind" : "manage.files.empty";
            JTextArea e = emptyTexts.get(list);
            if (e != null) {
                e.setText(tr(empty));
                e.setVisible(true);
            } else {
                list.add(small(tr(empty)), "wmin 0");
            }
        } else {
            Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : files) {
                JPanel row = rowPanel();
                JLabel name = new JLabel(f.getName());
                name.setForeground(pal.text);
                row.add(name, "wmin 0, growx");
                row.add(small(f.isDirectory() ? tr("manage.files.folder") : size(f.length())), "gapleft 8");
                if (f.isFile()) row.add(sendLink(() -> SendThing.file(this, f, SendThing.noExt(f.getName()), list == packsList ? com.gummer.launcher.manage.ModrinthBrowse.Kind.RESOURCEPACK
                        : com.gummer.launcher.manage.ModrinthBrowse.Kind.SHADER)), "gapleft 10");
                if (list == packsList && com.gummer.launcher.manage.ModrinthBrowse.isXray(f.getName())) {
                    row.add(xrayWarning(), "newline, span, wmin 0"); // 24.11.2026: ресурспак X-ray
                }
                list.add(row, "wmin 0");
            }
        }
        list.revalidate();
        list.repaint();
        relayoutLater(list);
    }

    /**
     * 17.11.2026: текст з переносом (JTextArea) знає свою висоту лише після того, як отримав ширину, а MigLayout
     * запам'ятовує розміри з першого проходу: картка лишалась вищою, ніж треба. Після розкладу скинути збережене
     * в усій сторінці і розкласти ще раз.
     */
    static void relayoutLater(final Component c) {
        SwingUtilities.invokeLater(() -> {
            Container sp = SwingUtilities.getAncestorOfClass(JScrollPane.class, c);
            Component root = sp != null ? ((JScrollPane) sp).getViewport().getView() : c;
            invalidateTree(root);
            root.revalidate();
            root.repaint();
        });
    }

    /**
     * 14.12.2026 (гаммер: «щоб гравець не бачив як на очах шось виникає»; замір: картки після появи їхали на 15-160 px):
     * те саме, що {@link #relayoutLater}, але обидва проходи одразу, до малювання, тож кадру з неправильними висотами
     * немає. Поки сторінка ще не на екрані, ширини немає: тоді, як і раніше, наступною подією.
     */
    static void settleNow(Component c) {
        JScrollPane sp = c instanceof JScrollPane ? (JScrollPane) c : (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, c);
        Window w = sp == null ? null : SwingUtilities.getWindowAncestor(sp);
        if (w == null || !sp.isShowing() || sp.getViewport().getView() == null) {
            relayoutLater(c);
            return;
        }
        w.validate();
        invalidateTree(sp.getViewport().getView());
        sp.validate();
        sp.repaint();
    }

    private static void invalidateTree(Component c) {
        c.invalidate();
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) invalidateTree(k);
    }

    // ------------------------------------------------------------------ Схематики

    /** 22.12.2026: «Мої схематики» (мод, файли) і «Знайти схематики» (MineMev та «Спільнота», {@link SchemPage}). */
    private JPanel schemsPage() {
        SchemPage.Changed done = mod -> {
            if (mod) {
                changed = true;
                modsShown = null;
                schemMod.refresh();
            }
            fillSchems();
        };
        schemMod = new SchemPage.ModCard(instance, done);
        schemMod.refresh();
        JPanel mine = sub();
        mine.add(schemMod, "wmin 0");
        File dir = com.gummer.launcher.schem.SchemInstall.dir(instance, null);
        JPanel c = card();
        JPanel head = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow][][]", "[]"));
        head.setOpaque(false);
        head.add(LookUi.title(tr("manage.schem.title"), 15f));
        head.add(addButton(SCHEMS, dir, com.gummer.launcher.schem.Schem.FORMATS.toArray(new String[0])));
        head.add(folderButton(tr("manage.openFolder"), dir));
        c.add(head, "wmin 0");
        c.add(LookUi.body(tr("manage.schem.hint"), true), "wmin 0");
        c.add(schemsList, "wmin 0, gaptop 6");
        JTextArea empty = LookUi.body(tr("manage.files.emptyFind"), true);
        empty.setFont(empty.getFont().deriveFont(12f));
        empty.setVisible(false);
        emptyTexts.put(schemsList, empty);
        c.add(empty, "wmin 0, hidemode 3");
        mine.add(c);
        return tabbed(SCHEMS, mine, new SchemPage.Search(launcher, instance, done), "manage.tab.mineSchems", "manage.tab.findSchems");
    }

    /** 27.12.2026 (гаммер: «аби гравці могли надіслати окремо моди, шейдери, ресурспаки, схематики»): «Надіслати» в рядку. */
    private JLabel sendLink(final Runnable run) {
        JLabel l = new JLabel(tr("send.link"));
        l.setFont(l.getFont().deriveFont(12f));
        l.setForeground(pal.accent);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(tr("send.linkTip"));
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) run.run();
            }
        });
        return l;
    }

    private void fillSchems() {
        List<File> files = com.gummer.launcher.schem.SchemFiles.mine(instance);
        String sig = filesSignature(files.toArray(new File[0]));
        if (sig.equals(filesShown.get(schemsList))) return;
        filesShown.put(schemsList, sig);
        schemsList.removeAll();
        for (File f : files) {
            JPanel row = rowPanel();
            JLabel name = new JLabel(f.getName());
            name.putClientProperty("html.disable", Boolean.TRUE);
            name.setForeground(pal.text);
            row.add(name, "wmin 0, growx");
            row.add(small(size(f.length())), "gapleft 8");
            row.add(sendLink(() -> SendThing.schem(this, f, instance)), "gapleft 10");
            schemsList.add(row, "wmin 0");
        }
        emptyTexts.get(schemsList).setVisible(files.isEmpty());
        schemsList.revalidate();
        schemsList.repaint();
        relayoutLater(schemsList);
    }

    // ------------------------------------------------------------------ Світи

    private JPanel worldsPage() {
        JPanel p = page();
        JPanel c = card();
        File saves = new File(instance.getContentDir(), "saves");
        JPanel head = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow][]", "[]"));
        head.setOpaque(false);
        head.add(LookUi.title(tr("manage.worlds.title"), 15f));
        // 17.11.2026 (власник: «Світи: бекап світу, копіювання світу в іншу збірку ... - ок, го»)
        final JButton backups = LookUi.secondary(new JButton(tr("manage.worlds.backups")));
        // 16.12.2026 (гаммер: «забекапив світ, а де він - хз»): вікно всіх бекапів (цієї збірки зверху) замість меню
        backups.addActionListener(e -> WorldImportDialog.showBackups(this, launcher, instance, null, this::fillWorlds));
        // 24.12.2026: на 125% ряд був на 3 px ширший за картку, і «Відкрити теку» різало справа
        head.setLayout(Mig.of("insets 0, gap 6, fillx", "[grow][][][][]", "[]"));
        if (host != null && !InstanceMods.packModsLocked(instance)) {
            final JButton find = LookUi.primary(new JButton(tr("manage.worlds.findMaps")));
            find.putClientProperty("FlatLaf.styleClass", null);
            find.setToolTipText(tr("manage.worlds.findMapsTip"));
            find.addActionListener(e -> {
                dispose();
                SwingUtilities.invokeLater(() -> host.openMaps(instance));
            });
            head.add(find);
        }
        // 15.12.2026 (гаммер: «перенести світ»): світ з іншого лаунчера, теки чи zip у цю збірку
        final JButton bring = LookUi.secondary(new JButton(tr("worldImport.button")));
        bring.setToolTipText(tr("worldImport.buttonTip"));
        bring.addActionListener(e -> WorldImportDialog.show(this, launcher, instance, null, this::fillWorlds));
        head.add(bring);
        head.add(backups);
        head.add(folderButton(tr("manage.openFolder"), saves));
        c.add(head, "wmin 0");
        c.add(LookUi.body(tr("manage.worlds.hint2"), true), "wmin 0");
        c.add(worldsList, "wmin 0, gaptop 6");
        p.add(c);
        return p;
    }

    private void fillWorlds() {
        worldsList.removeAll();
        File[] worlds = new File(instance.getContentDir(), "saves").listFiles(f -> f.isDirectory() && new File(f, "level.dat").isFile());
        if (worlds == null || worlds.length == 0) {
            worldsList.add(small(tr("manage.worlds.empty")), "wmin 0");
        } else {
            Arrays.sort(worlds, (a, b) -> Long.compare(new File(b, "level.dat").lastModified(), new File(a, "level.dat").lastModified()));
            SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yyyy HH:mm");
            for (final File w : worlds) {
                JPanel row = rowPanel();
                // 17.11.2026: назва і дата двома рядками, щоб біля кнопок назва не обрізалась («Test World (бе...»)
                JPanel info = column();
                JLabel name = new JLabel(w.getName());
                name.setForeground(pal.text);
                name.setToolTipText(w.getName());
                info.add(name, "wmin 0");
                info.add(small(tr("manage.worlds.played", fmt.format(new Date(new File(w, "level.dat").lastModified())))), "wmin 0");
                row.add(info, "wmin 0, growx");
                if (host != null && InstanceCopies.ready(instance) && com.gummer.launcher.manage.Worlds.canQuickPlay(instance)) {
                    JButton play = LookUi.primary(new JButton(tr("manage.worlds.play")));
                    play.putClientProperty("FlatLaf.styleClass", null);
                    play.setToolTipText(tr("manage.worlds.playTip"));
                    play.addActionListener(e -> {
                        dispose();
                        host.playWorld(instance, w.getName());
                    });
                    row.add(play, "gapleft 8, h 28!");
                }
                // 28.11.2026 (власник: редизайн у стилі «Гри з другом»): клік по світу відкриває «Що зробити?» з плитками
                // (грати, бекап, копіювати в іншу збірку, відкрити теку) замість чотирьох кнопок у рядку; «Грати» лишається
                // і тут, бо це найчастіше
                JButton more = KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.worlds.kid.more"))), FunIcon.Kind.HAND);
                more.addActionListener(e -> worldActions(w));
                row.add(more, "gapleft 6, h 28!");
                row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                row.setToolTipText(tr("manage.worlds.kid.tip"));
                row.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override
                    public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) worldActions(w);
                    }
                });
                worldsList.add(row, "wmin 0");
            }
        }
        worldsList.revalidate();
        worldsList.repaint();
    }

    /**
     * 28.11.2026: вікно «Що зробити зі світом?»: плитки «Грати» (якщо збірка вміє заходити одразу у світ), «Бекап»,
     * «Копіювати в іншу збірку» (далі збірки картками) і «Відкрити теку». Дії ті самі, що були кнопками в рядку.
     */
    private void worldActions(final File w) {
        final JDialog d = new JDialog(this, w.getName(), Dialog.ModalityType.DOCUMENT_MODAL);
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.GRASS, w.getName(), tr("manage.worlds.kid.what")));
        JPanel grid = new JPanel(Mig.of("insets 0, gap 10 10, wrap 2, fillx", "[grow,fill,sg w][grow,fill,sg w]", "[fill]"));
        grid.setOpaque(false);
        if (host != null && InstanceCopies.ready(instance) && com.gummer.launcher.manage.Worlds.canQuickPlay(instance)) {
            grid.add(new KidUi.Tile(FunIcon.Kind.PLAY, tr("manage.worlds.play"), tr("manage.worlds.kid.playSub"), 230).onClick(() -> {
                d.dispose();
                dispose();
                host.playWorld(instance, w.getName());
            }), "wmin 0");
        }
        final KidUi.Tile backup = new KidUi.Tile(FunIcon.Kind.SHIELD, tr("manage.worlds.backup"), tr("manage.worlds.kid.backupSub"), 230);
        backup.onClick(() -> {
            backup.setEnabled(false);
            backup.setStatus(tr("manage.worlds.backingUp"), false);
            new SwingWorker<File, Void>() {
                @Override
                protected File doInBackground() throws Exception {
                    return com.gummer.launcher.manage.Worlds.backup(launcher, instance, w);
                }

                @Override
                protected void done() {
                    backup.setEnabled(true);
                    try {
                        File zip = get();
                        backup.setStatus(tr("manage.worlds.kid.backupDone"), true);
                        toast(tr("manage.worlds.backedUp", w.getName(), Math.max(1, zip.length() / (1024 * 1024))));
                    } catch (Exception e) {
                        backup.setStatus(null, false);
                        Throwable t = e.getCause() != null ? e.getCause() : e;
                        SwingHelper.showErrorDialog(d, tr("manage.worlds.failed", String.valueOf(t.getMessage())), tr("manage.worlds.title"));
                    }
                }
            }.execute();
        });
        grid.add(backup, "wmin 0");
        grid.add(new KidUi.Tile(FunIcon.Kind.COPY, tr("manage.worlds.kid.copy"), tr("manage.worlds.kid.copySub"), 230)
                .onClick(() -> worldTargets(d, w)), "wmin 0");
        grid.add(new KidUi.Tile(FunIcon.Kind.SEND, tr("send.world.tile"), tr("send.world.tileSub"), 230)
                .onClick(() -> SendThing.world(d, w)), "wmin 0");
        grid.add(new KidUi.Tile(FunIcon.Kind.FOLDER, tr("manage.worlds.open"), tr("manage.worlds.kid.openSub"), 230)
                .onClick(() -> SwingHelper.browseDir(w, d)), "wmin 0");
        // 16.12.2026 (гаммер: «бракує кнопки "видалити світ" (от чел випадково залив бекап і хоче його видалити). але через
        // кошик звісно, і з попередженням»)
        grid.add(new KidUi.Tile(FunIcon.Kind.TRASH, tr("manage.worlds.delete"), tr("manage.worlds.kid.deleteSub"), 230)
                .onClick(() -> deleteWorld(d, w)), "wmin 0");
        root.add(grid, "gaptop 4, wmin 0");
        JButton close = LookUi.secondary(new JButton(tr("friend.close")));
        close.putClientProperty("FlatLaf.styleClass", null);
        close.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel(Mig.of("insets 0", "push[]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(close, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");
        d.setContentPane(root);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        LookUi.decorate(d, this);
        KidUi.refit(d);
        d.setVisible(true);
    }

    /** Світ у кошик, після питання; відкритий у грі не чіпається. */
    private void deleteWorld(JDialog d, File w) {
        if (com.gummer.launcher.manage.WorldImport.isOpen(w)) {
            JOptionPane.showMessageDialog(d, KidUi.dialogText(tr("worldImport.open", w.getName()), 420), tr("manage.worlds.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!SwingHelper.confirmDialog(d, tr("manage.worlds.deleteAsk", w.getName()), tr("manage.worlds.delete"))) return;
        if (!com.gummer.launcher.manage.GamePrevious.toTrash(w) || w.exists()) {
            SwingHelper.showErrorDialog(d, tr("manage.worlds.deleteFailed", w.getName()), tr("manage.worlds.delete"));
            return;
        }
        java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("World to the recycle bin: " + w);
        d.dispose();
        toast(tr("manage.worlds.deleted", w.getName()));
        changed = true;
        fillWorlds();
    }

    /** «Куди копіюємо?»: інші встановлені збірки картками; у старішу гру лише після попередження (як у меню «Копіювати в...»). */
    private void worldTargets(final JDialog d, final File world) {
        final String from = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        List<Instance> targets = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (i == instance || com.skcraft.launcher.swing.InstanceTableModel.isBrowser(i)) continue;
                if (!InstanceCopies.ready(i) || i.getDir().equals(instance.getDir())) continue;
                targets.add(i);
            }
        }
        final Container before = d.getContentPane();
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.COPY, tr("manage.worlds.kid.whereTitle"), tr("manage.worlds.kid.whereSub", world.getName())));
        final KidUi.Tile[] mode = WorldImportDialog.modes();
        if (!targets.isEmpty()) root.add(KidUi.choice(mode[0], mode[1]), "wmin 0");
        JPanel grid = new JPanel(Mig.of("insets 2 2 2 14, gap 10 10, wrap 3, fillx", "[grow,fill,sg t][grow,fill,sg t][grow,fill,sg t]", "[fill]"));
        grid.setOpaque(false);
        if (targets.isEmpty()) root.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("manage.worlds.noTargets")), "wmin 0");
        for (final Instance t : targets) {
            final String to = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(t);
            String title = t.getTitle();
            if (title.length() > 28) title = title.substring(0, 27) + "...";
            KidUi.Tile tile = new KidUi.Tile(FunIcon.Kind.GRASS, title,
                    to != null ? "Minecraft " + to : null, 150);
            tile.setToolTipText(t.getTitle());
            tile.onClick(() -> {
                boolean older = com.gummer.launcher.manage.Worlds.compareGame(to, from) < 0;
                if (older
                        && !new DangerDialog(d, tr(com.gummer.launcher.manage.Worlds.sameLine(to, from) ? "risk.textMild" : "risk.text", world.getName(), from, to)).ask()) {
                    return;
                }
                d.dispose();
                // у старішій грі світ може зламатись: оригінал лишається, навіть коли вибрано «Перенести»
                if (mode[1].isSelected() && !older) moveWorld(world, t);
                else copyWorld(world, t, false, mode[1].isSelected());
            });
            grid.add(tile, "wmin 0");
        }
        if (!targets.isEmpty()) {
            JScrollPane scroll = new JScrollPane(grid);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            root.add(scroll, "hmax 340, wmin 0");
        }
        JButton back = KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.worlds.kid.back"))), FunIcon.Kind.BACK);
        back.putClientProperty("FlatLaf.styleClass", null);
        back.addActionListener(e -> {
            d.setContentPane(before);
            KidUi.refit(d);
        });
        JPanel buttons = new JPanel(Mig.of("insets 0", "[]push", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(back, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");
        d.setContentPane(root);
        KidUi.refit(d);
    }

    /**
     * 16.12.2026 (гаммер: «скопіювати світ, чи повністю перенести»): спершу чи є в тій збірці моди цього світу. Чогось
     * немає: лише копія, бо в перенесеному світі воно зникло б назавжди.
     */
    private void moveWorld(final File world, final Instance target) {
        if (com.gummer.launcher.manage.WorldImport.isOpen(world)) {
            SwingHelper.showMessageDialog(this, tr("worldImport.open", world.getName()), tr("manage.worlds.title"), null, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, Void>() {
            /** null: переносити можна; інакше про що попередити. */
            @Override
            protected String doInBackground() {
                List<com.gummer.launcher.manage.WorldImport.Found> l = com.gummer.launcher.manage.WorldImport.fromFolder(world);
                if (l.size() != 1 || l.get(0).problem != null || !com.gummer.launcher.manage.WorldImport.movable(l.get(0))) return "";
                com.gummer.launcher.manage.WorldImport.Found f = l.get(0);
                com.gummer.launcher.manage.WorldImport.Missing m = com.gummer.launcher.manage.WorldImport.missing(f, InstanceMods.modsDir(target));
                if (!m.mods.isEmpty()) {
                    String names = String.join(", ", m.mods.subList(0, Math.min(8, m.mods.size())));
                    return tr("worldImport.missing", m.mods.size() > 8 ? tr("worldImport.more", names, m.mods.size() - 8) : names);
                }
                String loader = f.loader();
                return m.sure || !f.modded() || String.valueOf(loader).equals(InstanceCopies.sectionOf(target)) ? null
                        : tr("worldImport.otherLoader", loader == null ? "Minecraft" : InstanceCopies.sectionTitle(loader));
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                if (!isDisplayable()) return;
                String warn;
                try {
                    warn = get();
                } catch (Exception e) {
                    warn = "";
                }
                if (warn != null && !warn.isEmpty() && !SwingHelper.confirmDialog(InstanceManageDialog.this,
                        warn + " " + tr("world.keep"), tr("manage.worlds.title"))) return;
                copyWorld(world, target, warn == null, true);
            }
        }.execute();
    }

    /** @param wanted гравець хотів перенести: сказати, якщо оригінал лишився */
    private void copyWorld(final File world, final Instance target, final boolean move, final boolean wanted) {
        new SwingWorker<File, Void>() {
            @Override
            protected File doInBackground() throws Exception {
                return move ? com.gummer.launcher.manage.Worlds.moveTo(world, target) : com.gummer.launcher.manage.Worlds.copyTo(world, target);
            }

            @Override
            protected void done() {
                try {
                    File w = get();
                    boolean gone = !world.exists();
                    toast(wanted && !gone ? tr("world.kept", world.getName())
                            : tr(gone ? "world.moved" : "manage.worlds.copied", w.getName(), target.getTitle()));
                    if (gone) fillWorlds();
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    SwingHelper.showErrorDialog(InstanceManageDialog.this, tr("manage.worlds.failed", String.valueOf(t.getMessage())), tr("manage.worlds.title"));
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ Скріншоти

    private JPanel screenshotsPage() {
        JPanel p = page();
        JPanel c = card();
        File dir = new File(instance.getContentDir(), "screenshots");
        JPanel head = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow][]", "[]"));
        head.setOpaque(false);
        head.add(LookUi.title(tr("manage.shots.title"), 15f));
        head.add(folderButton(tr("manage.openFolder"), dir));
        c.add(head, "wmin 0");
        shotsGrid.setOpaque(false);
        c.add(shotsGrid, "wmin 0, gaptop 6");
        p.add(c);
        return p;
    }

    private static final int SHOTS_MAX = 45;

    private void fillScreenshots() {
        if (shotsLoader != null) return; // уже вантажимо або завантажено
        shotsGrid.removeAll();
        final File[] files = new File(instance.getContentDir(), "screenshots").listFiles(f -> {
            String n = f.getName().toLowerCase(Locale.ROOT);
            return f.isFile() && (n.endsWith(".png") || n.endsWith(".jpg"));
        });
        if (files == null || files.length == 0) {
            shotsGrid.add(small(tr("manage.shots.empty")), "span 3, wmin 0");
            shotsGrid.revalidate();
            shotsGrid.repaint();
            return;
        }
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        final int n = Math.min(files.length, SHOTS_MAX);
        final List<JLabel> cells = new ArrayList<JLabel>();
        final BufferedImage[] thumbs = new BufferedImage[files.length];
        for (int i = 0; i < n; i++) {
            final File f = files[i];
            final int at = i;
            JLabel cell = com.gummer.launcher.look.Loading.waiting(new JLabel()); // 14.12.2026: крапки, що біжать, поки немає мініатюри
            cell.setForeground(pal.text3);
            cell.setOpaque(true);
            cell.setBackground(pal.surface2);
            cell.setPreferredSize(new Dimension(160, 90));
            cell.setToolTipText(f.getName());
            cell.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            cell.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    // 16.12.2026 (гаммер): у лаунчері, зі стрілками; гортаються всі файли, а не лише ті, що в сітці
                    if (e.getButton() == MouseEvent.BUTTON1) ScreenshotViewer.showOwn(InstanceManageDialog.this, files, at, j -> thumbs[j]);
                }
            });
            cells.add(cell);
            shotsGrid.add(cell, "h 90!, wmin 0");
        }
        if (files.length > n) {
            shotsGrid.add(small(tr("manage.shots.more", files.length - n)), "span 3, wmin 0");
        }
        shotsGrid.revalidate();
        // мініатюри у фоні: великі PNG декодуються довго
        shotsLoader = new SwingWorker<Void, Object[]>() {
            @Override
            protected Void doInBackground() {
                // 16.12.2026: готові мініатюри з cache/shot-thumbs, декодується лише новий скріншот
                File cache = com.gummer.launcher.look.ShotThumbs.dir(launcher.getBaseDir());
                long t0 = System.currentTimeMillis();
                for (int i = 0; i < n && !isCancelled(); i++) {
                    try {
                        BufferedImage thumb = com.gummer.launcher.look.ShotThumbs.get(cache, files[i], 320);
                        publish(new Object[]{i, thumb});
                    } catch (IOException | RuntimeException ignored) {
                        publish(new Object[]{i, null}); // зіпсований файл: «…» без руху
                    }
                }
                java.util.logging.Logger.getLogger(InstanceManageDialog.class.getName()).info("Screenshots: " + n + " thumbs in " + (System.currentTimeMillis() - t0) + " ms");
                return null;
            }

            @Override
            protected void process(List<Object[]> chunks) {
                for (Object[] c : chunks) {
                    JLabel cell = cells.get((Integer) c[0]);
                    if (c[1] == null) {
                        cell.setIcon(null);
                        cell.setText("…");
                        continue;
                    }
                    cell.setText(null);
                    thumbs[(Integer) c[0]] = (BufferedImage) c[1];
                    cell.setIcon(new ThumbIcon((BufferedImage) c[1]));
                }
            }
        };
        shotsLoader.execute();
    }

    /** Мініатюра, вписана в клітинку 160x90 (обрізка по центру, як «cover»). */
    private static final class ThumbIcon implements Icon {
        private final BufferedImage img;

        ThumbIcon(BufferedImage img) {
            this.img = img;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            int cw = c.getWidth(), ch = c.getHeight();
            double k = Math.max((double) cw / img.getWidth(), (double) ch / img.getHeight());
            int w = (int) Math.round(img.getWidth() * k), h = (int) Math.round(img.getHeight() * k);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.clipRect(0, 0, cw, ch);
            g2.drawImage(img, (cw - w) / 2, (ch - h) / 2, w, h, null);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 1;
        }

        @Override
        public int getIconHeight() {
            return 1;
        }
    }

    // ------------------------------------------------------------------ оформлення копії

    private ArtTile artIcon, artBackground;

    /**
     * Своя іконка і свій фон, у картці «Назва та оформлення». 16.12.2026 (гаммер: дитячий дизайн): дві плитки з картинкою,
     * яка стоїть зараз (стандартна теж), клік вибирає свою. Раніше тут було два слова «немає» і чотири кнопки.
     */
    private void addArt(JPanel c) {
        // 16.12.2026 ~19:00 (гаммер: «прибрати "натисни на картинку та обери свою", натомість додати кнопку, яка
        // вмикатиме режим "Редактор інтерфейсу"»): вікно закривається, редактор відкривається в головному вікні. У
        // Бібліотеці редактора немає, там лишається підказка про картинки
        if (com.gummer.launcher.look.UiPlace.current() != null) {
            JButton editor = new JButton(tr("manage.art.uiEditor"), new FunIcon(FunIcon.Kind.PALETTE, 16));
            LookUi.secondary(editor);
            editor.setToolTipText(tr("manage.art.uiEditorTip"));
            editor.addActionListener(e -> {
                dispose();
                SwingUtilities.invokeLater(() -> {
                    com.gummer.launcher.look.UiPlace p = com.gummer.launcher.look.UiPlace.current();
                    if (p != null) p.startEdit(instance.getName()); // 17.12.2026: зі столу спершу сама збірка
                });
            });
            c.add(editor, "growx 0, gaptop 12");
        } else {
            c.add(LookUi.body(tr("manage.art.hint"), true), "wmin 0, gaptop 12");
        }
        artIcon = new ArtTile(true);
        artBackground = new ArtTile(false);
        JPanel row = new JPanel(Mig.of("insets 0, gap 10 6, wrap 2, fillx", "[grow,fill,sg a][grow,fill,sg a]", "[fill][]"));
        row.setOpaque(false);
        row.add(artIcon.tile, "wmin 0");
        row.add(artBackground.tile, "wmin 0");
        row.add(artIcon.reset, "growx 0, alignx center, h 30!, hidemode 2");
        row.add(artBackground.reset, "growx 0, alignx center, h 30!, hidemode 2");
        c.add(row, "wmin 0, gaptop 6");
        artIcon.update();
        artBackground.update();
    }

    /** Плитка «Іконка» чи «Фон» і кнопка «Відновити стандартну» під нею (видно, лише коли стоїть своя). */
    private final class ArtTile {
        private static final int W = KidUi.LOW ? 126 : 168, H = KidUi.LOW ? 72 : 96, I = KidUi.LOW ? 56 : 72;
        final boolean icon;
        final KidUi.Tile tile;
        final JButton reset = LookUi.secondary(new JButton(tr("manage.art.reset")));
        private BufferedImage img;
        private Icon standard;

        ArtTile(boolean icon) {
            this.icon = icon;
            JComponent view = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    paintArt((Graphics2D) g);
                }
            };
            view.setPreferredSize(new Dimension(W, H));
            view.setMinimumSize(new Dimension(W, H));
            tile = KidUi.Tile.low(view, tr(icon ? "manage.art.icon" : "manage.art.background"),
                    tr(icon ? "manage.art.iconSub" : "manage.art.backgroundSub"), 220);
            tile.onClick(this::pick);
            reset.addActionListener(e -> {
                try {
                    com.gummer.launcher.manage.InstanceArt.clear(icon ? com.gummer.launcher.manage.InstanceArt.iconFile(instance)
                            : com.gummer.launcher.manage.InstanceArt.backgroundFile(instance));
                    changed();
                } catch (IOException ex) {
                    toast(tr("manage.art.failed", ex.getMessage()));
                }
            });
        }

        private void pick() {
            // 26.11.2026: системне вікно Windows з ескізами картинок (було JFileChooser без прев'ю)
            final File source = new com.gummer.launcher.swing.NativeFileDialog(InstanceManageDialog.this)
                    .title(tr(icon ? "manage.art.pickIcon" : "manage.art.pickBackground"))
                    .filter("PNG, JPG, GIF, BMP", "png", "jpg", "jpeg", "gif", "bmp")
                    .openFile();
            if (source == null) return;
            // зменшення великої картинки може тривати секунду: не в потоці інтерфейсу
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    if (icon) com.gummer.launcher.manage.InstanceArt.setIcon(instance, source);
                    else com.gummer.launcher.manage.InstanceArt.setBackground(instance, source);
                    return null;
                }

                @Override
                protected void done() {
                    try {
                        get();
                        changed();
                    } catch (Exception ex) {
                        Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                        toast(tr("manage.art.failed", t.getMessage() != null ? t.getMessage() : t.toString()));
                    }
                }
            }.execute();
        }

        private void changed() {
            update();
            if (host != null) host.artChanged();
        }

        void update() {
            img = icon ? com.gummer.launcher.manage.InstanceArt.icon(instance) : com.gummer.launcher.manage.InstanceArt.background(instance);
            boolean own = img != null;
            if (!own && icon) standard = host != null ? host.iconOf(instance) : null;
            // стандартний фон збірки: останній скріншот чи панорама її версії, той самий, що в головному вікні
            if (!own && !icon) img = com.gummer.launcher.manage.AutoBackground.of(instance, launcher.getAssets().getDir(), this::standardReady);
            tile.setStatus(tr(own ? "manage.art.own" : "manage.art.standard"), own);
            reset.setVisible(own);
            tile.repaint();
        }

        /** Панорама чи скріншот дочитались у фоні. */
        private void standardReady() {
            if (com.gummer.launcher.manage.InstanceArt.background(instance) != null) return;
            img = com.gummer.launcher.manage.AutoBackground.of(instance, launcher.getAssets().getDir(), null);
            tile.repaint();
        }

        private void paintArt(Graphics2D g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (icon) {
                Icon i = img != null ? new com.skcraft.launcher.swing.CrispIcon(img, I, I) : standard;
                if (i == null) i = new FunIcon(FunIcon.Kind.BOX, I);
                double k = (double) I / Math.max(1, Math.max(i.getIconWidth(), i.getIconHeight()));
                g.translate((W - i.getIconWidth() * k) / 2, (H - i.getIconHeight() * k) / 2);
                g.scale(k, k);
                i.paintIcon(tile, g, 0, 0);
            } else if (img != null) {
                double k = Math.max((double) W / img.getWidth(), (double) H / img.getHeight());
                int w = (int) Math.ceil(img.getWidth() * k), h = (int) Math.ceil(img.getHeight() * k);
                double s = com.gummer.launcher.look.DevicePixels.scale(g);
                BufferedImage small = com.gummer.launcher.look.DevicePixels.cached(img, com.gummer.launcher.look.DevicePixels.px(w, s),
                        com.gummer.launcher.look.DevicePixels.px(h, s), false);
                g.setPaint(new TexturePaint(small, new java.awt.geom.Rectangle2D.Double((W - w) / 2.0, (H - h) / 2.0, w, h)));
                g.fillRoundRect(0, 0, W, H, 14, 14); // текстурою, а не clip: рівні заокруглені кути
            } else {
                g.setColor(pal.surface2);
                g.fillRoundRect(0, 0, W, H, 14, 14);
                new FunIcon(FunIcon.Kind.PALETTE, 48).paintIcon(tile, g, (W - 48) / 2, (H - 48) / 2);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ додати файли

    private JButton addButton(final int page, final File dir, final String... ext) {
        JButton b = LookUi.secondary(new JButton(tr("manage.add")));
        b.addActionListener(e -> {
            File[] picked = new com.gummer.launcher.swing.NativeFileDialog(this).title(tr("manage.addTitle"))
                    .filter(String.join(", ", ext), ext).openFiles();
            if (picked != null) importFiles(Arrays.asList(picked), dir, page);
        });
        return b;
    }

    /** Скопіювати файли в теку розділу (наявні з тією ж назвою не перезаписуються). */
    private void importFiles(List<File> files, File dir, int page) {
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        int added = 0, skipped = 0, foreign = 0;
        for (File f : files) {
            if (page == SCHEMS && f.isFile() && !com.gummer.launcher.schem.Schem.isFile(f.getName())) {
                foreign++;
                continue;
            }
            if (!f.isFile()) {
                skipped++;
                continue;
            }
            File to = new File(dir, f.getName());
            if (to.exists() || new File(dir, f.getName() + InstanceMods.DISABLED).exists()) {
                skipped++;
                continue;
            }
            try {
                Files.copy(f.toPath(), to.toPath());
                added++;
            } catch (IOException e) {
                skipped++;
            }
        }
        if (added > 0) changed = true;
        if (foreign > 0 && added + skipped == 0) {
            SwingHelper.showErrorDialog(this, tr("manage.schem.wrong"), tr("manage.schem.title"));
            return;
        }
        skipped += foreign;
        toast(skipped == 0 ? tr("manage.added", added) : tr("manage.addedSkipped", added, skipped));
        show(page);
    }

    /**
     * Перетягнуті файли. 29.12.2026: з будь-якої сторінки, кожен файл у свою теку за вмістом ({@link DropFile}); раніше
     * ресурспак, кинутий на «Моди», лягав у моди. Чого лаунчер не впізнав, іде в теку відкритого розділу, як і було.
     */
    private final class DropFiles extends TransferHandler {
        @Override
        public boolean canImport(TransferSupport s) {
            return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }

        @Override
        public boolean importData(TransferSupport s) {
            List<File> files = canImport(s) ? DropFile.files(s.getTransferable()) : java.util.Collections.<File>emptyList();
            if (files.isEmpty()) return false;
            DropFile.into(InstanceManageDialog.this, launcher, instance, files, this::add, InstanceManageDialog.this::fillWorlds);
            return true;
        }

        private boolean takes(int page) {
            return page == MODS && !instance.isVanillaLike() && !closedPack() || page == RESOURCEPACKS && !packsLocked() || page == SHADERS || page == SCHEMS;
        }

        private void add(com.gummer.launcher.manage.FileKind kind, List<File> files) {
            boolean known = kind != com.gummer.launcher.manage.FileKind.UNKNOWN;
            int page = kind == com.gummer.launcher.manage.FileKind.SCHEM ? SCHEMS : known ? DropFile.page(kind) : current;
            if (!takes(page)) {
                if (known) toast(tr(page == MODS && instance.isVanillaLike() ? "drop.fit.vanilla" : "drop.fit.locked", instance.getTitle()));
                else DropFile.lost(files);
                return;
            }
            File dir = page == SCHEMS ? com.gummer.launcher.schem.SchemInstall.dir(instance, null) : page == MODS ? InstanceMods.modsDir(instance)
                    : new File(instance.getContentDir(), page == RESOURCEPACKS ? "resourcepacks" : "shaderpacks");
            importFiles(files, dir, page);
        }
    }

    // ------------------------------------------------------------------ дрібниці

    // ------------------------------------------------------------------ Імпорт/Експорт

    /** 19.11.2026: усе про файли збірок і чужі лаунчери в одному розділі (раніше «Поділитися» було в «Загальне»). */
    private JPanel impexPage() {
        JPanel p = page();
        p.add(shareCard());
        JPanel copy = copyCard(); // 16.12.2026: з «Загального»
        if (copy != null) p.add(copy);
        p.add(otherLaunchersCard());
        return p;
    }

    /** «Копія збірки», або null (StalDayZ). */
    private JPanel copyCard() {
        JPanel copyCard = card();
        copyCard.add(LookUi.title(tr("manage.copy.title"), 15f));
        if (InstanceCopies.canCopy(instance)) {
            copyCard.add(LookUi.body(tr("manage.copy.hint"), true), "wmin 0");
            String[] base = instance.isBuiltIn() ? null : InstanceCopies.packBaseOf(instance);
            if (base != null) {
                // копія модпаку GummerCraft стає звичайною збіркою Fabric
                copyCard.add(LookUi.body(tr("manage.copy.hintPack", "Fabric " + base[0].substring(com.gummer.launcher.fabric.FabricVersions.PREFIX.length())), true), "wmin 0");
            }
            final JTextField copyName = new JTextField(tr("manage.copy.defaultTitle", InstanceCopies.kindTitleOf(instance)));
            copyCard.add(copyName, "wmin 0, h 32!, gaptop 6");
            // 28.11.2026 (власник: редизайн у стилі «Гри з другом»): «Що копіюємо?» плитками-галочками замість галочок
            copyCard.add(LookUi.title(tr("manage.copy.kid.what"), 14f), "gaptop 8");
            final KidUi.Tile mods = KidUi.Tile.low(FunIcon.Kind.BOX, tr("manage.copy.kid.mods"), tr("manage.copy.kid.modsSub"), 200).selectable(true);
            final KidUi.Tile settings = KidUi.Tile.low(FunIcon.Kind.WRENCH, tr("manage.copy.kid.settings"), tr("manage.copy.kid.settingsSub"), 200).selectable(true);
            final KidUi.Tile packs = KidUi.Tile.low(FunIcon.Kind.PALETTE, tr("manage.copy.kid.packs"), tr("manage.copy.kid.packsSub"), 200).selectable(true);
            final KidUi.Tile worlds = KidUi.Tile.low(FunIcon.Kind.GRASS, tr("manage.copy.kid.worlds"), tr("manage.copy.kid.worldsSub"), 200).selectable(false);
            JPanel checks = new JPanel(Mig.of("insets 0, wrap 2, gap 10 10, fillx", "[grow,fill,sg c][grow,fill,sg c]", "[fill]"));
            checks.setOpaque(false);
            checks.add(mods, "wmin 0");
            checks.add(settings, "wmin 0");
            checks.add(packs, "wmin 0");
            checks.add(worlds, "wmin 0");
            copyCard.add(checks, "wmin 0, gaptop 4");
            JButton make = KidUi.iconButton(LookUi.primary(new JButton(tr("manage.copy.make"))), FunIcon.Kind.COPY);
            make.putClientProperty("FlatLaf.styleClass", null);
            JPanel row = new JPanel(Mig.of("insets 0, fillx", "[]push", "[34!]"));
            row.setOpaque(false);
            row.add(make, "h 34!");
            copyCard.add(row, "gaptop 6");
            make.addActionListener(e -> {
                EnumSet<InstanceCopies.Part> parts = EnumSet.noneOf(InstanceCopies.Part.class);
                if (mods.isSelected()) parts.add(InstanceCopies.Part.MODS);
                if (settings.isSelected()) parts.add(InstanceCopies.Part.SETTINGS);
                if (worlds.isSelected()) parts.add(InstanceCopies.Part.WORLDS);
                if (packs.isSelected()) parts.add(InstanceCopies.Part.PACKS);
                makeCopy(copyName.getText(), parts);
            });
        } else {
            String why = !instance.isBuiltIn() && !instance.isInstalled() ? "manage.copy.notInstalled" : "manage.copy.notSupported";
            copyCard.add(LookUi.body(tr(why), true), "wmin 0");
        }
        // 01.12.2026 (власник, див. «Назва» вище): у StalDayZ картка «Копія збірки» була лише поясненням, чому не можна
        // (manage.copy.notForModpacks), тож її немає зовсім
        if (!InstanceCopies.canCopy(instance) && com.gummer.launcher.manage.InstanceMods.packModsLocked(instance)) return null;
        return copyCard;
    }

    /** Імпорт збірок з Prism, CurseForge, ATLauncher, Modrinth App, офіційного лаунчера і TLauncher (ImportOtherDialog). */
    private JPanel otherLaunchersCard() {
        JPanel c = card();
        c.add(LookUi.title(tr("import.title"), 15f));
        c.add(LookUi.body(tr("import.hint"), true), "wmin 0");
        JButton open = LookUi.secondary(new JButton(tr("import.open")));
        open.putClientProperty("FlatLaf.styleClass", null);
        open.addActionListener(e -> ImportOtherDialog.show(this, launcher, name -> {
            if (host == null) return;
            if (name != null) {
                host.copyCreated(name); // головне вікно вибере нову збірку
                toast(tr("manage.share.imported"));
            } else {
                host.instanceChanged();
            }
        }));
        JPanel row = new JPanel(Mig.of("insets 0, fillx", "[]push", "[34!]"));
        row.setOpaque(false);
        row.add(open, "h 34!");
        c.add(row, "gaptop 6");
        return c;
    }

    /** 17.11.2026: «Поділитися збіркою»: зберегти .mrpack (моди посиланнями на Modrinth) і відкрити чужий. */
    private JPanel shareCard() {
        JPanel c = card();
        // 28.11.2026 (власник: редизайн у стилі «Гри з другом»): замість двох абзаців і двох кнопок питання «Кому даєш?»
        // з двома плитками: другу (.mrpack, моди посиланнями) і на інший свій ПК (.zip, усі моди всередині). Файли ті самі
        JPanel head = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[][grow,fill]", "[]0[]"));
        head.setOpaque(false);
        head.add(FunIcon.label(FunIcon.Kind.SEND, 40), "spany 2, aligny top");
        head.add(LookUi.title(tr("manage.share.title"), 16f), "wrap");
        boolean can = com.gummer.launcher.modrinth.MrpackExport.canExport(instance);
        // 20.11.2026: «не встановлено» лише коли справді не встановлено; встановлена, але без відомої версії завантажувача: noLoader
        head.add(LookUi.body(can ? tr("manage.share.kid.sub")
                : tr(!(instance.isBuiltIn() || instance.isCopy()) ? "manage.share.notForModpacks"
                : !instance.isInstalled() ? "manage.share.notInstalled" : "manage.share.noLoader"), true), "wmin 0");
        c.add(head, "wmin 0");
        final JCheckBox packs = new JCheckBox((String) null);
        JPanel row = new JPanel(Mig.of("insets 0, gap 8, fillx", "[][][]push", "[34!]"));
        row.setOpaque(false);
        if (can) {
            c.add(LookUi.title(tr("manage.share.kid.who"), 14f), "gaptop 8");
            JPanel grid = new JPanel(Mig.of("insets 0, gap 10 10, fillx", "[grow,fill,sg s][grow,fill,sg s]", "[fill]"));
            grid.setOpaque(false);
            KidUi.Tile friend = KidUi.Tile.low(FunIcon.Kind.FRIENDS, tr("manage.share.kid.friend"),
                    tr(instance.isVanillaLike() ? "manage.share.kid.friendVanilla" : "manage.share.kid.friendSub"), 220)
                    .onClick(() -> exportPack(packs.isSelected(), false));
            friend.setToolTipText(tr("manage.share.export"));
            grid.add(friend, "wmin 0");
            // 17.11.2026 (власник: «нехай гравці зможуть експортувати її і в зіпці»): усі моди всередині файлу.
            // 20.11.2026: у Vanilla модів немає, .zip був би тим самим файлом
            if (!instance.isVanillaLike()) {
                KidUi.Tile own = KidUi.Tile.low(FunIcon.Kind.COMPUTER, tr("manage.share.kid.ownPc"), tr("manage.share.kid.ownPcSub"), 220)
                        .onClick(() -> exportPack(packs.isSelected(), true));
                own.setToolTipText(tr("manage.share.zipTip"));
                grid.add(own, "wmin 0");
            }
            // 22.12.2026 (гаммер: «Імпорт/Експорт - "Опублікувати в спільноті"»): сторінка збірки в «Спільноті»
            KidUi.Tile all = KidUi.Tile.low(FunIcon.Kind.ROCKET, tr("community.pub.toCommunity"), tr("manage.share.kid.communitySub"), 460)
                    .onClick(() -> HubPublish.share(this, instance));
            grid.add(all, "newline, spanx 2, wmin 0");
            c.add(grid, "wmin 0, gaptop 2");
            c.add(KidUi.toggleRow(FunIcon.Kind.PALETTE, tr("manage.share.kid.packs"), tr("manage.share.kid.packsSub"), null, packs), "wmin 0, gaptop 4");
        }
        JButton imp = KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.share.import"))), FunIcon.Kind.FOLDER);
        imp.addActionListener(e -> importPack());
        row.add(imp, "h 34!");
        c.add(row, "gaptop 6");
        return c;
    }

    private void exportPack(boolean packs, boolean zip) {
        String ext = zip ? "zip" : "mrpack";
        String def = com.gummer.launcher.modrinth.MrpackExport.fileNameOf(instance);
        if (zip && def.endsWith(".mrpack")) def = def.substring(0, def.length() - ".mrpack".length()) + ".zip";
        File f = new com.gummer.launcher.swing.NativeFileDialog(this).title(tr(zip ? "manage.share.exportZip" : "manage.share.export"))
                .filter(zip ? "ZIP (.zip)" : "Modrinth (.mrpack)", ext).fileName(def).saveFile();
        if (f == null) return;
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith("." + ext)) f = new File(f.getPath() + "." + ext);
        final com.gummer.launcher.modrinth.MrpackExport exporter = new com.gummer.launcher.modrinth.MrpackExport(instance, f, packs, zip);
        exporter.launcher = launcher; // 25.11.2026: моди CurseForge посиланнями (запит до проксі)
        final com.google.common.util.concurrent.ListenableFuture<File> task = launcher.getExecutor().submit(exporter);
        com.skcraft.concurrency.ObservableFuture<File> future = new com.skcraft.concurrency.ObservableFuture<File>(task, exporter);
        com.skcraft.launcher.dialog.ProgressDialog.showProgress(this, future, tr("manage.share.exportTitle"), tr("manage.share.exporting"));
        SwingHelper.addErrorDialogCallback(this, future);
        future.addListener(() -> {
            try {
                File done = task.get();
                toast(zip ? tr("manage.share.exported", done.getName())
                        : tr("manage.share.exportedLinks", done.getName(), exporter.modrinthLinks, exporter.curseLinks));
                if (!exporter.skipped.isEmpty()) {
                    JOptionPane.showMessageDialog(this, tr("manage.share.skipped", String.join(", ", exporter.skipped)),
                            tr("manage.share.title"), JOptionPane.INFORMATION_MESSAGE);
                }
                SwingHelper.browseDir(done.getParentFile(), this);
            } catch (Exception ignored) {
                // помилку показав addErrorDialogCallback
            }
        }, com.skcraft.launcher.util.SwingExecutor.INSTANCE);
    }

    /** Імпорт .mrpack: нова збірка, головне вікно її вибере (той самий код, що «Модпаки»). */
    private void importPack() {
        final File file = new com.gummer.launcher.swing.NativeFileDialog(this).title(tr("mrpack.chooseTitle"))
                .filter("Modrinth, CurseForge (.mrpack, .zip)", "mrpack", "zip").openFile();
        if (file != null) FriendInvite.trusted(this, launcher, file, f -> importPack(f));
    }

    private void importPack(final File file) {
        final com.gummer.launcher.modrinth.MrpackPacks importer = new com.gummer.launcher.modrinth.MrpackPacks();
        final Fetch.Mark mark = Fetch.mark();
        final com.skcraft.concurrency.ObservableFuture<String> future = Fetch.start(this, launcher, file.getName(), null, true,
                () -> importer.importFile(launcher, file), importer, tr("mrpack.progressTitle"), tr("mrpack.progressText", file.getName()));
        future.addListener(() -> Fetch.then(mark, () -> {
            try {
                String name = future.get();
                if (host != null) host.copyCreated(name);
                toast(tr("manage.share.imported"));
            } catch (Exception e) {
                Fetch.errors(this, future, file.getName());
            }
        }), com.skcraft.launcher.util.SwingExecutor.INSTANCE);
    }

    static void notifySuccess(String text) {
        showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.SUCCESS, text);
    }

    private void toast(String text) {
        showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.SUCCESS, text);
    }

    private JButton folderButton(String text, final File dir) {
        JButton b = LookUi.secondary(new JButton(text));
        b.addActionListener(e -> {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            SwingHelper.browseDir(dir, this);
        });
        return b;
    }

    /** Картка «Відеокарта»: як самому дати грі потужну відеокарту (Gpu), видно лише на ПК з двома відеокартами. */
    private JPanel gpuCard() {
        final JPanel c = card();
        c.setVisible(false);
        // 24.11.2026: список відеокарт лаунчер читає у фоні на старті; якщо він уже є, картка будується одразу (без
        // появи за мить після відкриття розділу і без зсуву сторінки), інакше, як раніше, у фоні
        if (com.gummer.launcher.util.Gpu.adaptersReady()) {
            String d = com.gummer.launcher.util.Gpu.discreteOfHybrid();
            fillGpuCard(c, d == null ? null : new String[]{d, String.valueOf(com.gummer.launcher.util.Gpu.integratedOfHybrid())}, false);
            return c;
        }
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() {
                String d = com.gummer.launcher.util.Gpu.discreteOfHybrid();
                return d == null ? null : new String[]{d, String.valueOf(com.gummer.launcher.util.Gpu.integratedOfHybrid())};
            }

            @Override
            protected void done() {
                String[] gpus;
                try {
                    gpus = get();
                } catch (Exception e) {
                    gpus = null;
                }
                fillGpuCard(c, gpus, true);
            }
        }.execute();
        return c;
    }

    /** Вміст картки «Відеокарта»; late: картка з'являється вже після першої розкладки сторінки. */
    private void fillGpuCard(final JPanel c, String[] gpus, boolean late) {
                if (gpus == null || !com.gummer.launcher.util.Gpu.choiceSupported()) return;
                boolean win = com.skcraft.launcher.util.Environment.getInstance().getPlatform()
                        == com.skcraft.launcher.util.Platform.WINDOWS;
                c.add(kidHead(FunIcon.Kind.COMPUTER, tr("manage.gpu.title"), tr("manage.gpu.pick")), "wmin 0");
                // 19.11.2026 (власник: «показувати гравцю які в нього є відеокарти щоб він між ними міг перемикатись?
                // І в дужках "... (інтегрована) / ... (дискретна)"», і раніше: «прозоро і чесно»): три варіанти,
                // що саме робить вибір, написано під ними
                final int current = com.gummer.launcher.util.Gpu.choice(instance);
                // 16.12.2026 (гаммер: дитячий дизайн): плитки, пояснення і ручний спосіб сховано під «Як це працює»
                String integratedName = "null".equals(gpus[1]) ? tr("manage.gpu.integratedUnknown") : tr("manage.gpu.integratedSub", gpus[1]);
                final int[] values = {com.gummer.launcher.util.Gpu.DISCRETE_GPU, com.gummer.launcher.util.Gpu.INTEGRATED_GPU,
                        com.gummer.launcher.util.Gpu.AUTO};
                final List<KidUi.Tile> tiles = Arrays.asList(
                        KidUi.Tile.low(FunIcon.Kind.ROCKET, tr("manage.gpu.discrete"), tr("manage.gpu.discreteSub", gpus[0]), 160),
                        KidUi.Tile.low(FunIcon.Kind.HOUSE, tr("manage.gpu.integrated"), integratedName, 160),
                        KidUi.Tile.low(FunIcon.Kind.WRENCH, tr("manage.gpu.auto"), tr("manage.gpu.autoSub"), 160));
                JPanel grid = new JPanel(Mig.of("insets 0, gap 10 10, fillx", "[grow,fill,sg g][grow,fill,sg g][grow,fill,sg g]", "[fill]"));
                grid.setOpaque(false);
                int picked = -1;
                for (int k = 0; k < values.length; k++) {
                    final int value = values[k];
                    if (value == current) picked = k;
                    grid.add(tiles.get(k), "wmin 0");
                    tiles.get(k).onChange(() -> {
                        if (com.gummer.launcher.util.Gpu.choice(instance) == value) return;
                        com.gummer.launcher.util.Gpu.setChoice(instance, value);
                        Persistence.commitAndForget(instance);
                        toast(tr("manage.gpu.saved"));
                        // «Вибір системи»: записане лаунчером прибрати одразу, не чекаючи запуску
                        if (value == com.gummer.launcher.util.Gpu.AUTO) launcher.getExecutor().submit(
                                () -> com.gummer.launcher.util.Gpu.forget(launcher.getBaseDir(), instance));
                    });
                }
                KidUi.Tile.radio(tiles, picked);
                tiles.get(0).setStatus(tr("manage.advised"), true);
                c.add(grid, "gaptop 8, wmin 0");
                final JPanel how = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[grow,fill]", ""));
                how.setOpaque(false);
                how.add(LookUi.body(tr(win ? "manage.gpu.howWin" : "manage.gpu.howLinux"), true), "wmin 0");
                addMore(c, tr("manage.gpu.how"), how, false);
                if (!win) {
                    c.setVisible(true);
                    c.revalidate();
                    return;
                }
                how.add(LookUi.body(tr("manage.gpu.manual"), true), "wmin 0, gaptop 6");
                JButton open = LookUi.secondary(new JButton(tr("manage.gpu.open")));
                open.putClientProperty("FlatLaf.styleClass", null);
                JButton copy = LookUi.secondary(new JButton(tr("manage.gpu.copy")));
                copy.putClientProperty("FlatLaf.styleClass", null);
                final JTextArea note = LookUi.body(" ", true);
                note.setVisible(false);
                open.addActionListener(e -> {
                    if (!com.gummer.launcher.util.Gpu.openGraphicsSettings()) {
                        note.setText(tr("manage.gpu.openFailed"));
                        note.setVisible(true);
                        c.revalidate();
                    }
                });
                copy.addActionListener(e -> {
                    File exe = com.gummer.launcher.util.Gpu.lastJava(instance);
                    if (exe == null) {
                        note.setText(tr("manage.gpu.notYet"));
                    } else {
                        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                                new java.awt.datatransfer.StringSelection(exe.getAbsolutePath()), null);
                        note.setText(tr("manage.gpu.copied", exe.getAbsolutePath()));
                    }
                    note.setVisible(true);
                    c.revalidate();
                });
                JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[][]push", "[32!]"));
                row.setOpaque(false);
                row.add(open, "h 32!");
                row.add(copy, "h 32!");
                how.add(row, "gaptop 6, wmin 0"); // 24.11.2026: як ряд картки FPS
                how.add(note, "wmin 0, hidemode 3");
                c.setVisible(true);
                c.revalidate();
                // 24.11.2026: картка з'являється вже після першої розкладки; поява смуги прокрутки звужує сторінку, а
                // тексти з переносом сусідньої картки FPS лишались старої ширини і вилазили за край
                if (late) settleNow(c);
    }

    /** 19.11.2026: перемикач з таким самим видом кружечка, як квадратик {@link #check} (ті самі ключі FlatLaf). */
    private JRadioButton radio(String text, boolean selected) {
        JRadioButton b = new JRadioButton(text, selected);
        b.setOpaque(false);
        b.setForeground(pal.text);
        b.setFocusPainted(false);
        b.putClientProperty("FlatLaf.style", "icon.borderWidth: 1; icon.borderColor: " + LookUi.hex(pal.text3)
                + "; icon.background: " + LookUi.hex(pal.surface2)
                + "; icon.selectedBorderColor: " + LookUi.hex(pal.accent)
                + "; icon.selectedBackground: " + LookUi.hex(pal.accent)
                + "; icon.centerDiameter: 7; icon.checkmarkColor: #FFFFFF"
                + "; disabledText: " + LookUi.hex(pal.text3));
        return b;
    }

    private JCheckBox check(String text, boolean selected) {
        JCheckBox b = new JCheckBox(text, selected);
        b.setOpaque(false);
        b.setForeground(pal.text);
        b.setFocusPainted(false);
        // порожній квадратик має бути видно на темному (у склі він зливався з фоном, і вимкнений мод був «без галочки»)
        // 17.11.2026: тема дає рамці товщину 0, і колір рамки нічого не важив: у склі квадратик був ледь темнішою
        // плямою, а на світлішому фоні копії зникав зовсім
        b.putClientProperty("FlatLaf.style", "icon.borderWidth: 1; icon.borderColor: " + LookUi.hex(pal.text3)
                + "; icon.background: " + LookUi.hex(pal.surface2)
                + "; icon.selectedBorderColor: " + LookUi.hex(pal.accent)
                + "; icon.selectedBackground: " + LookUi.hex(pal.accent)
                + "; icon.checkmarkColor: #FFFFFF"
                + "; icon.disabledBorderColor: " + LookUi.hex(pal.line)
                + "; icon.disabledBackground: " + LookUi.hex(pal.surface)
                + "; icon.disabledCheckmarkColor: " + LookUi.hex(pal.text3)
                + "; disabledText: " + LookUi.hex(pal.text3));
        return b;
    }

    /** 24.11.2026: червоне попередження під модом чи ресурспаком X-ray (текст browse.xray), з переносом у вузькому вікні. */
    static JTextArea xrayWarning() {
        JTextArea l = LookUi.body(tr("browse.xray"), false);
        l.setForeground(LookTheme.palette().danger);
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, 12f));
        return l;
    }

    private JLabel small(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(pal.text3);
        l.setFont(l.getFont().deriveFont(12f));
        return l;
    }

    private static JPanel rowPanel() {
        JPanel r = new JPanel(Mig.of("insets 2 0 2 0, gap 0, fillx", "[grow,fill][]", "[]"));
        r.setOpaque(false);
        return r;
    }

    private static JPanel column() {
        JPanel c = new JPanel(Mig.of("insets 0, wrap 1, gap 0 2, fillx", "[grow,fill]", ""));
        c.setOpaque(false);
        return c;
    }

    private static JPanel card() {
        // 16.12.2026 (гаммер: «зроби картки нижчими трохи ... може попрошу повернути»): повернути все разом: KidUi.LOW = false
        return LookUi.card(KidUi.LOW ? "insets 11 18 12 18, wrap 1, gap 0 3, fillx" : "insets 16 18 16 18, wrap 1, gap 0 4, fillx", "[grow,fill]", "");
    }

    private static JPanel page() {
        JPanel p = new JPanel(Mig.of(KidUi.LOW ? "insets 0 0 10 4, wrap 1, gap 0 8, fillx" : "insets 0 0 14 4, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        return p;
    }

    private static String size(long bytes) {
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%d KB", Math.max(1, bytes / 1024));
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static JScrollPane scroll(JPanel page) {
        JPanel track = new Track();
        track.add(page, BorderLayout.NORTH);
        // 06.12.2026: місце під смугу прокрутки постійне, інакше догружений вміст звужував сторінку (StableScroll)
        JScrollPane sp = com.gummer.launcher.look.StableScroll.install(new JScrollPane(track,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER));
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        return sp;
    }

    /** Сторінка тягнеться по ширині за вікном, прокрутка лише вертикальна. */
    private static final class Track extends JPanel implements Scrollable {
        Track() {
            super(new BorderLayout());
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            // 24.11.2026: не міряти всю сторінку (див. pageHost): розмір видимої частини задає вікно
            return new Dimension(100, 100);
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 18;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return r.height - 36;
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
}
