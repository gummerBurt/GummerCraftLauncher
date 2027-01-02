/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.formdev.flatlaf.util.SystemInfo;
import com.gummer.launcher.i18n.Lang;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.ui2.Btn;
import com.gummer.launcher.ui2.Glyph;
import com.gummer.launcher.ui2.PackList;
import com.gummer.launcher.ui2.PlayButton;
import com.gummer.launcher.ui2.Ui;
import com.gummer.launcher.swing.SwingExtras;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.InstanceList;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.launch.LaunchListener;
import com.skcraft.launcher.launch.LaunchOptions;
import com.skcraft.launcher.launch.LaunchOptions.UpdatePolicy;
import com.skcraft.launcher.swing.*;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.Getter;
import lombok.NonNull;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Objects;

import static com.gummer.launcher.popup.ShowNotification.showNotification;
import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * The main launcher frame Theme override
 */
@Log
public class LauncherFrameFlat2 extends JFrame {

    // 23.12.2026: найменший розмір для Windows з масштабом (MinTrack)
    @Override
    public Dimension getMinimumSize() {
        return com.gummer.launcher.look.MinTrack.of(this, super.getMinimumSize());
    }

    @Override
    public void setMinimumSize(Dimension d) {
        super.setMinimumSize(d);
        com.gummer.launcher.look.MinTrack.tell(this, () -> super.setMinimumSize(d));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        com.gummer.launcher.look.MinTrack.shown(this);
    }

    /** 17.11.2026: розгорнуте вікно до показу розкладається з тими ж рамками, що й після (див. Zoom.settledInsets). */
    @Override
    public Insets getInsets() {
        return com.gummer.launcher.look.Zoom.settledInsets(this, super.getInsets());
    }

    /** 17.11.2026: плавний перехід при розгортанні та відновленні вікна (look.MorphRootPane). */
    @Override
    protected JRootPane createRootPane() {
        return new com.gummer.launcher.look.MorphRootPane(null);
    }

    public final Launcher launcher;
    private final Lang lang;
    private final String langCode;
    public static LauncherFrameFlat2 rootFrame;

    @Getter
    private final InstanceTable instancesTable = new InstanceTable();
    private final InstanceTableModel instancesModel;
    @Getter
    private final JScrollPane instanceScroll = new JScrollPane(instancesTable);

    private WebpagePanel webView;
    private final JCheckBox updateCheck = new JCheckBox(SharedLocale.tr("launcher.downloadUpdates"));

    // init sidebar buttons
    private final JButton telegramButton;
    private final JButton discordButton;
    /** 1.32.2: жовта кнопка кави (Buy Me a Coffee; з 1.32.5 напис «Підтримати»), null, якщо coffeeUrl порожній. */
    private final JButton coffeeButton;
    /** 18.12.2026: Patreon значком біля кави (як Telegram і Discord), null без patreonUrl. */
    private final JButton patreonButton;
    private final JButton selfUpdateButton;

    // init bottom buttons
    private final JButton optionsButton;
    /** 17.11.2026: «Збірка» біля «Грати»: вікно «Керування збіркою». */
    private final Btn manageButton = new Btn(tr("ui2.manage"), Glyph.BOX, Btn.Style.HIGHLIGHT).height(44).twoLines(); // 24.11.2026: HIGHLIGHT, найважливіша кнопка виділена; 22.11.2026: «Налаштування збірки» в один рядок стискала назву збірки
    /** 14.12.2026 (гаммер: «додай в класику кнопки моди та помічник прямо тут»): раніше були лише в меню правою кнопкою. */
    private final Btn helperButton = new Btn(tr("helper.title"), Glyph.WRENCH, Btn.Style.TONAL).height(44).reserveBadge().glyphColor(LauncherFrameFlat.HELPER_COLOR);
    private final Btn modsButton = new Btn(tr("hmods.button"), Glyph.PUZZLE, Btn.Style.TONAL).height(44).glyphColor(LauncherFrameFlat.HORIZON_COLOR);
    private final JButton wikiButton;
    /** 1.32: звернення в підтримку (null, якщо в launcher.properties немає supportInboxId). */
    private final com.gummer.launcher.support.SupportService supportService;
    private JButton supportButton;
    private final JButton launchButton;
    /** 1.32: вибір версії для групи паків (наприклад Main), видимий лише коли у вибраної групи кілька версій. */
    private final JComboBox<Instance> versionBox = new JComboBox<Instance>();
    /** 18.11.2026: готовий рядок на кожну версію, щоб HTML не розбирався заново (див. HtmlCellCache). */
    private final HtmlCellCache versionCells = new HtmlCellCache();
    /** 13.12.2026: першоквітневі і старі версії Vanilla під заголовками, що розгортаються (VersionGroups). */
    private final VersionGroups versionGroups = new VersionGroups();
    /** Редизайн 2: підпис і вибір версії в панелі запуску (панель суцільна, тож без своєї підкладки). */
    private final JPanel versionPanel = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6", "[224!]", "[][]"));
    private boolean updatingVersionBox = false;

    // 1.32: вкладки GummerCraft (наші паки, реклама серверів) і Vanilla (чисті версії Mojang)
    /** Підпис над вибором версії: свій для групи GummerCraft, Vanilla і решти (з 1.32). */
    private final JLabel versionLabel = new JLabel(tr("launcher.versionLabel"));
    /** Картки новин і реклами над кнопками (news.json з CDN). */
    private final JPanel newsRow = new JPanel(Mig.of("insets 0 12 8 12, gap 12", "", "[]"));
    private java.util.List<com.gummer.launcher.news.NewsFeed.Item> news = java.util.Collections.emptyList();
    /** Онлайн серверів (адреса -> стан), оновлюється раз на хвилину. */
    private final java.util.Map<String, com.gummer.launcher.server.ServerPing.Status> online = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> offlineServers = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    private final ShortLabel onlineLabel = new ShortLabel();

    /**
     * 22.11.2026: рядок онлайну під назвою збірки. Після «Build settings» (ширша за «Build») у віконному режимі
     * англійською він обрізався до «2 of 200 players on...». Якщо повний текст не влазить у ширину, яку дала
     * розкладка, показується короткий ({@code launcher.onlineStatusShort}); бажана ширина завжди за повним, тож
     * розкладка не стрибає між двома варіантами.
     */
    static final class ShortLabel extends JLabel {
        private String full = " ", alt;

        ShortLabel() {
            super(" ");
        }

        void setTexts(String full, String alt) {
            this.full = full;
            this.alt = alt;
            pick();
        }

        @Override
        public void setText(String text) {
            this.full = text;
            this.alt = null;
            super.setText(text);
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            pick();
        }

        private void pick() {
            String t = full;
            if (alt != null && getWidth() > 0 && getFont() != null) {
                java.awt.Insets in = getInsets();
                if (com.gummer.launcher.look.TextFit.widest(getFont(), full) > getWidth() - in.left - in.right) t = alt;
            }
            if (!t.equals(super.getText())) super.setText(t);
        }

        @Override
        public Dimension getPreferredSize() {
            String shown = super.getText();
            if (shown == null || shown.equals(full)) return super.getPreferredSize();
            Dimension d = super.getPreferredSize();
            int dw = com.gummer.launcher.look.TextFit.widest(getFont(), full) - com.gummer.launcher.look.TextFit.widest(getFont(), shown);
            return new Dimension(d.width + Math.max(0, dw), d.height);
        }
    }
    private final JCheckBox quickJoinBox = new JCheckBox(tr("launcher.quickJoin"));
    //private final JButton refreshButton;  // disable for now refreshBurron
    /** 1.33: плашка необов'язкового акаунта сервера вгорі справа; null, якщо serverAccount=false у launcher.properties. */
    private AccountChip2 accountChip;

    // load popup icons
    private final static Icon downloadIcon = com.gummer.launcher.look.MenuIcon.DOWNLOAD; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon gamepadIcon = com.gummer.launcher.look.MenuIcon.PLAY; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon refreshIcon = com.gummer.launcher.look.MenuIcon.REFRESH; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon folderIcon = com.gummer.launcher.look.MenuIcon.FOLDER; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon javaIcon = com.gummer.launcher.look.MenuIcon.SETTINGS; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon widgetIcon = com.gummer.launcher.look.MenuIcon.WIDGET; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon reinstallIcon = com.gummer.launcher.look.MenuIcon.REINSTALL; // 20.11.2026: вектор, чітко на 125-150%
    private final static Icon trashIcon = com.gummer.launcher.look.MenuIcon.TRASH; // 20.11.2026: вектор, чітко на 125-150%

    /**
     * Create a new frame.
     *
     * @param launcher the launcher
     */
    public LauncherFrameFlat2(@NonNull Launcher launcher) throws IOException {
        super(tr("launcher.title", launcher.getVersion()));

        this.launcher = launcher;
        instancesModel = new InstanceTableModel(launcher.getInstances(), () -> launcher.getConfig().getLastInstance());
        // 20.11.2026 (власник: відкривати «Встановлені», якщо там щось є): на старті завжди «Встановлені»; жодної
        // встановленої збірки, тоді selectRememberedInstance перемкне на «Додати інсталяцію»
        launcher.getConfig().setInstalledOnly(true);
        instancesModel.setInstalledOnly(true);
        instancesModel.setFolders(true); // 16.12.2026: папки гравця (Liquid Glass і Класика, без Бібліотеки)
        instancesModel.setDesktopRow(true); // 25.11.2026: рядок «Робочий стіл» угорі «Встановлених»
        // 21.11.2026: розділи «Встановлених» згортаються кліком по підпису, стан у налаштуваннях лаунчера
        instancesModel.setCollapsibleSections(launcher.getConfig().getCollapsedSections(),
                () -> com.skcraft.launcher.persistence.Persistence.commitAndForget(launcher.getConfig()));
        rootFrame = this;
        LauncherFrameFlat.rootFrame = this; // діалоги (налаштування, збірка) шукають вікно тут, хоч який вигляд вибрано

        // Initialize lang from this.launcher config
        this.lang = Lang.getFromName(launcher.getConfig().getLang());
        this.langCode = lang.getId(); // get langCode

        //
        // load multilang UI resources
        //

        // Редизайн 2 (тест, 16.11.2026): кнопки з векторними іконками і живим текстом замість картинок з вшитим
        // написом (текст перекладається, масштабується і читається екранним диктором).
        telegramButton = new Btn("", Glyph.TELEGRAM, Btn.Style.TONAL);
        telegramButton.setToolTipText(SharedLocale.tr("tooltip.telegram"));
        telegramButton.getAccessibleContext().setAccessibleName("Telegram");
        discordButton = new Btn("", Glyph.DISCORD, Btn.Style.TONAL);
        discordButton.setToolTipText(SharedLocale.tr("tooltip.discord"));
        discordButton.getAccessibleContext().setAccessibleName("Discord");
        String coffeeUrl = launcher.getProperties().getProperty("coffeeUrl", "").trim();
        coffeeButton = coffeeUrl.isEmpty() ? null : new Btn(tr("ui2.coffee"), Glyph.COFFEE, Btn.Style.TONAL);
        if (coffeeButton != null) coffeeButton.setToolTipText(SharedLocale.tr("tooltip.coffee"));
        String patreonUrl = launcher.getProperties().getProperty("patreonUrl", "").trim();
        patreonButton = patreonUrl.isEmpty() ? null : new Btn("", Glyph.PATREON, Btn.Style.TONAL);
        if (patreonButton != null) patreonButton.setToolTipText(SharedLocale.tr("tooltip.patreon"));
        // зелений контур, а не заливка: суцільно зелена на екрані лише «Грати»
        selfUpdateButton = new Btn(tr("ui2.nav.update"), Glyph.UPDATE, Btn.Style.OUTLINE).onScene();
        selfUpdateButton.setToolTipText(SharedLocale.tr("tooltip.update"));

        optionsButton = new Btn(tr("ui2.nav.settings"), Glyph.SETTINGS, Btn.Style.GHOST).onScene();
        optionsButton.setToolTipText(SharedLocale.tr("tooltip.settings"));
        wikiButton = new Btn(tr("ui2.nav.wiki"), Glyph.WIKI, Btn.Style.GHOST).onScene();
        wikiButton.setToolTipText(SharedLocale.tr("tooltip.faq"));
        supportService = com.gummer.launcher.support.SupportService.create(launcher);
        if (supportService != null) {
            supportButton = new Btn(tr("ui2.nav.support"), Glyph.SUPPORT, Btn.Style.GHOST).onScene().reserveBadge();
            supportButton.setToolTipText(SharedLocale.tr("tooltip.support"));
        }
        launchButton = new PlayButton();
        launchButton.putClientProperty(com.gummer.launcher.look.PadNav.PRIMARY, Boolean.TRUE); // 18.12.2026: Enter у боковому меню веде сюди
        launchButton.setToolTipText(SharedLocale.tr("tooltip.launch"));
        ((PlayButton) launchButton).setLabel(tr("ui2.play"), null);
        launchButton.setEnabled(false);

        com.gummer.launcher.prefs.LauncherPrefs.init(launcher.getBaseDir());
        registerUiHooks();

        // configure main windowFrame
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        setMinimumSize(com.gummer.launcher.look.LookUi.leastMain(this)); // 23.12.2026: на екрані 1280x720 нижче
        // 17.11.2026 (власник: «хочу щоб лаунчер можна було відкрити на весь екран - дуже бракує»): вікно розгортається
        // і тягнеться; менше за 1194 x 725 не стискається
        setResizable(true);
        // редизайн 2: заголовок вікна того ж кольору, що рейка, щоб вікно було одним цілим
        getRootPane().putClientProperty("JRootPane.titleBarBackground", Ui.SURFACE);
        getRootPane().putClientProperty("JRootPane.titleBarForeground", Ui.TEXT_2);
        initComponents();
        pack();
        setLocationRelativeTo(null);
        com.gummer.launcher.look.LookUi.intoWork(this);

        SwingHelper.setFrameIcon(this, Launcher.class, "icon.png");

        // 16.11.2026: перемикання вигляду в налаштуваннях: список збірок уже завантажений, тож без мережі і діалогу
        // «Перевірка нових модпаків», і запам'ятована збірка вибрана ще до показу вікна (раніше ~2 с була перша в списку)
        // і на звичайному старті (16.11.2026, «щоб не тупило»): спершу список з кешів на диску, вікно одразу повне,
        // без діалогу; справжній список з мережі оновлюється потім тихо у фоні (refreshInstancesQuietly)
        boolean reopened = com.gummer.launcher.FancyLauncher.takeQuickReopen() && launcher.getInstances().size() > 0;
        if (reopened || loadInstancesFromCache()) {
            instancesReady();
            if (!reopened) SwingUtilities.invokeLater(this::refreshInstancesQuietly);
        } else {
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    loadInstances();
                }
            });
        }
    }

    /** Редизайн 2: вміст рейки (список або «порожньо»). */
    private final CardLayout listCards = new CardLayout();
    private final JPanel listHolder = new JPanel(listCards);
    private boolean instancesLoadedOnce;

    /**
     * Редизайн 2 (тест, 16.11.2026). Три зони замість «список, купа кнопок, картинка»:
     * <ul>
     *   <li>рейка ліворуч ({@code Ui.RAIL_W}): що запускати (сервери, потім Minecraft) і хто грає (акаунт, скін),
     *       внизу дрібно спільнота (Telegram, Discord, підтримати);</li>
     *   <li>сцена справа: фон і логотип збірки, вгорі навігація (вікі, підтримка, налаштування, оновлення лаунчера),
     *       унизу картки новин;</li>
     *   <li>панель запуску внизу ({@code Ui.DOCK_H}): назва і стан вибраної збірки, онлайн і «Одразу на сервер»,
     *       вибір версії і одна зелена кнопка «Грати».</li>
     * </ul>
     * Погляд іде зліва направо і згори вниз: вибрав збірку, побачив її сцену, натиснув «Грати» в кінці шляху.
     */
    private void initComponents() {
        JPanel container = createContainerPanel();
        container.setLayout(new BorderLayout());

        // ---------------------------------------------------------------- рейка
        // рядки: перемикач, пошук, список збірок (лише він росте), низ. 19.12.2026 ~23:30: поле пошуку стало другим
        // рядком, а сітка лишалась на три, і розтягувалось саме воно (порожнеча навколо поля, список удвічі коротший)
        JPanel rail = new JPanel(Mig.of("insets 0, gap 0, wrap 1", "[grow,fill]", "[][][grow,fill][]")) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Ui.SURFACE);
                g.fillRect(0, 0, getWidth(), getHeight());
                chromeTint(g, true, getWidth(), getHeight()); // 16.12.2026 ~20:00: свій колір меню
                g.setColor(Ui.LINE);
                g.fillRect(getWidth() - 1, 0, 1, getHeight());
            }
        };
        rail.setOpaque(true);
        Dimension railSize = new Dimension(Ui.RAIL_W, 0);
        rail.setPreferredSize(railSize);
        rail.setMinimumSize(railSize);
        railRef = rail;

        instanceScroll.setBorder(BorderFactory.createEmptyBorder(Ui.S2, 0, 0, 1));
        instanceScroll.setViewportBorder(null);
        instanceScroll.getViewport().setBackground(Ui.SURFACE);
        instanceScroll.setBackground(Ui.SURFACE);
        instanceScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        instanceScroll.getVerticalScrollBar().setUnitIncrement(16);
        // 25.11.2026 (власник: «скрол пробігає 2-3 модпаки за раз», потім «хочу такий самий швидкий скрол, як у вкладці CurseForge»): 72 px за поділку, одразу
        com.gummer.launcher.look.WheelScroll.install(instanceScroll, false);
        instanceScroll.getVerticalScrollBar().putClientProperty("FlatLaf.style",
                "width: 8; thumbArc: 999; trackArc: 999; track: #16171B; thumb: #3A3D44");
        listHolder.setOpaque(false);
        listHolder.add(instanceScroll, "list");
        listHolder.add(createEmptyState(), "empty");
        rail.add(createListSwitch(), "gap 12 13 12 2, h 32!"); // 17.11.2026: «Усі / Встановлені»
        rail.add(com.gummer.launcher.look.BuildSearch.field(this::searchBuilds), "gap 12 13 6 2, h 30!, growx"); // 19.12.2026: пошук збірок
        rail.add(listHolder, "grow, hmin 0");

        JPanel railBottom = new JPanel(Mig.of("insets 12 16 12 16, gap 0, wrap 1", "[grow,fill]", ""));
        railBottom.setOpaque(false);
        // 17.11.2026 (власник: «модпаки та версії мають дуже мало місця ... "змінити скін" та "аккаунт" перенести
        // вправо зверху, але видозмінити та зробити трохи меншим»): акаунт і «Скіни» у верхньому ряду кнопок перед
        // «Вікі», висотою 36 як вони; список збірок у рейці отримав ~100 px
        SkinChip2 skinChip = null;
        if (!"false".equalsIgnoreCase(launcher.getProperties().getProperty("serverAccount", "true").trim())) {
            accountChip = new AccountChip2(launcher, () -> ServerAccountDialog.showFor(this, launcher, supportService,
                    this::getSelectedInstance, () -> accountChip.refresh()));
            skinChip = new SkinChip2(() -> ServerAccountDialog.showFor(this, launcher, supportService,
                    this::getSelectedInstance, () -> accountChip.refresh(), true));
        }
        JPanel community = new JPanel(Mig.of("insets 0, gap 8", patreonButton != null ? "[36!][36!][grow,fill][36!]" : "[36!][36!][grow,fill]", "[36!]"));
        community.setOpaque(false);
        community.add(telegramButton);
        community.add(discordButton);
        if (coffeeButton != null) community.add(coffeeButton);
        if (patreonButton != null) community.add(patreonButton);
        if (coffeeButton instanceof Btn && patreonButton != null) {
            // 18.12.2026: меню вужче (редактор інтерфейсу, малий екран), ніж «Підтримати» + Patreon: кава лише чашкою,
            // інакше Patreon обрізався правим краєм
            final Btn cup = (Btn) coffeeButton;
            rail.addComponentListener(new java.awt.event.ComponentAdapter() { // ширина самої рейки: railBottom росте до вмісту
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    cup.setCompact(false);
                    int room = rail.getWidth() - 32 - 3 * 36 - 3 * 8;
                    cup.setCompact(cup.getPreferredSize().width > room);
                }
            });
        }
        // 06.12.2026 (гаммер, ідея Боді #4): картка «Користувачів лаунчера від травня 2026 року: N» над соцмережами;
        // без числа її немає (hidemode 3 прибирає і відступ)
        railBottom.add(new com.gummer.launcher.look.UsersLine(launcher, Ui.RAIL_W - 32, Ui.TEXT), "gapbottom 12, hidemode 3");
        railBottom.add(community);
        // 16.11.2026: лайк вигляду (один з IP) і «Фідбек по дизайну»
        DesignVote vote = DesignVote.create(this, launcher, supportService, com.gummer.launcher.FancyLauncher.LOOK_CLASSIC);
        if (vote != null) railBottom.add(vote, "h " + DesignVote.HEIGHT + "!, gaptop 12");
        // 13.12.2026 (гаммер: «кнопочка котрою гравці його зможуть відкрити завжди»): «Що нового в X»
        UsersParty.watch(this, launcher); // 23.12.2026: салют на 10 000 гравців
        XmasGift.watch(this, launchButton, launchButton, () -> uiPlace != null && uiPlace.isEditing()); // 24.12.2026: ялинка з подарунком і гірлянди на Різдво
        railBottom.add(WhatsNew.link(this, launcher, Ui.TEXT_2, Ui.TEXT), "gaptop 12");
        JComponent sourceLink = createSourceLink();
        if (sourceLink != null) {
            railBottom.add(sourceLink, "gaptop 8"); // 20.11.2026: було 8, лайк і фідбек ближче до «Вигляд», далі від посилання
        }
        rail.add(railBottom);
        // 18.12.2026 (107): зони клавіатури (Tab між ними): 1 перемикач, 2 список збірок (самі), 3 сторінка, 4 кнопки збірки, 5-8 решта
        com.gummer.launcher.look.PadNav.zone(railBottom, 7);

        // ---------------------------------------------------------------- сцена: навігація вгорі
        JPanel stage = new JPanel(new BorderLayout());
        stage.setOpaque(false);
        JPanel topBar = new JPanel(Mig.of("insets 16 32 0 16, gap 8", "push[][][][][][]", "[36!]"));
        getRootPane().putClientProperty(com.gummer.launcher.look.Toast.BELOW, topBar); // сповіщення під кнопками, не на них
        topBar.setOpaque(false);
        topBar.add(selfUpdateButton, "hidemode 3, gapright 8");
        if (accountChip != null) {
            topBar.add(accountChip, "h 36!, wmax 150");
            topBar.add(skinChip, "h 36!, w pref+24!, gapright 8"); // MigLayout не додає бічні insets у pref цієї плашки
            CommunityDock.keepOpen(accountChip, skinChip); // клік по них не згортає спільноту
        }
        topBar.add(wikiButton);
        if (supportButton != null) {
            topBar.add(supportButton);
            supportButton.addActionListener(e -> {
                ((Btn) supportButton).setBadge(false);
                com.gummer.launcher.dialog.SupportDialog.showFor(this, supportService, this::getSelectedInstance);
            });
            checkSupportReplies();
        }
        topBar.add(optionsButton);
        // 18.11.2026 (власник: «винеси перемикання мов на головну сторінку лаунчера. Просто прапорцями»); 16.12.2026
        // (тестер): скраю, за «Налаштування», одним блоком зі списком мов
        com.gummer.launcher.look.LangFlags lang = new com.gummer.launcher.look.LangFlags(launcher);
        lang.setDropdown(true);
        topBar.add(lang, "h 36!");
        langRef = lang;
        skinChipRef = skinChip;
        // логотип збірки не заходить під кнопки навігації (з «Оновити лаунчер» їх ширше)
        java.awt.event.ComponentAdapter logoLimit = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentMoved(java.awt.event.ComponentEvent e) {
                updateLogoLimit(container, topBar);
            }

            @Override
            public void componentShown(java.awt.event.ComponentEvent e) {
                updateLogoLimit(container, topBar);
            }

            @Override
            public void componentHidden(java.awt.event.ComponentEvent e) {
                updateLogoLimit(container, topBar);
            }
        };
        for (Component c : topBar.getComponents()) c.addComponentListener(logoLimit);
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(topBar, BorderLayout.NORTH);
        com.gummer.launcher.look.PadNav.zone(topBar, 6);
        northRef = north;
        topBarRef = topBar;
        // 26.11.2026 (власник: наклейка «Грати з другом», як наклейка StalDayZ на сайті): праворуч під кнопками
        friendSticker = new FriendPromo.Sticker(() -> openFriend(getSelectedInstance()));
        friendSticker.setVisible(false);
        JPanel stickerRow = new JPanel(Mig.of("insets 6 0 0 28, gap 0", "push[]", "[]"));
        stickerRow.setOpaque(false);
        stickerRow.add(friendSticker, "w 112!, h 140!, hidemode 3");
        north.add(stickerRow, BorderLayout.EAST);
        com.gummer.launcher.look.PadNav.zone(stickerRow, 9);
        stickerRowRef = stickerRow;
        JPanel oldExeBanner = createOldExeBanner();
        if (oldExeBanner != null) {
            // під логотипом (він до 112 px заввишки від верху сцени)
            oldExeBanner.setBorder(BorderFactory.createEmptyBorder(88, 20, 0, 20));
            north.add(oldExeBanner, BorderLayout.CENTER);
        }
        stage.add(north, BorderLayout.NORTH);

        // новини внизу сцени, над панеллю запуску
        JPanel newsArea = new JPanel(new BorderLayout());
        newsArea.setOpaque(false);
        newsRow.setOpaque(false);
        newsRow.setLayout(Mig.of("insets 0 32 16 24, gap 12", "", "[]"));
        newsArea.add(newsRow, BorderLayout.SOUTH);
        stage.add(wrapMain(newsArea), BorderLayout.CENTER); // 17.11.2026: або сторінка Modrinth
        com.gummer.launcher.look.PadNav.zone(mainHolder, 3);

        // ---------------------------------------------------------------- панель запуску
        JPanel dock = new JPanel(Mig.of("insets 0 32 0 20, gap 0", "[grow,fill]24[]0[]0[]0[]0[]",
                "[" + Ui.DOCK_H + "!, center]")) {
            @Override
            protected void paintComponent(Graphics g) {
                if (uiPlace != null && uiPlace.wholeScene()) return; // 22.12.2026: своя смуга в самому інтерфейсі
                g.setColor(Ui.SURFACE);
                g.fillRect(0, 0, getWidth(), getHeight());
                chromeTint(g, false, getWidth(), getHeight()); // 16.12.2026 ~20:00: свій колір смуги
                g.setColor(Ui.LINE);
                g.fillRect(0, 0, getWidth(), 1);
            }
        };
        dock.setOpaque(true);
        dockIdentity = createDockIdentity();
        dock.add(dockIdentity, "wmin 0");
        com.gummer.launcher.look.PadNav.zone(dock, 4);
        setupVersionBox();
        manageButton.setToolTipText(tr("manage.tooltip"));
        manageButton.addActionListener(e -> openManage(getSelectedInstance(), InstanceManageDialog.GENERAL));
        CoachMark.manageRing(launcher, manageButton);
        // 17.11.2026: «Збірка» одразу ліворуч від «Грати», як у Liquid Glass; на рівні поля версії (воно внизу блоку)
        dock.add(versionPanel, "hidemode 3, gapright 10");
        // 14.12.2026: «Помічник» і «Моди» перед «Налаштуваннями збірки», як у Liquid Glass
        helperButton.setToolTipText(tr("helper.tooltip"));
        helperButton.getAccessibleContext().setAccessibleName(tr("helper.title"));
        helperButton.addActionListener(e -> openHelper(getSelectedInstance()));
        modsButton.getAccessibleContext().setAccessibleName(tr("hmods.button"));
        modsButton.addActionListener(e -> openModsWindow(getSelectedInstance()));
        helperButton.setVisible(false);
        modsButton.setVisible(false);
        dock.add(helperButton, extraConstraints(false));
        dock.add(modsButton, extraConstraints(false));
        dock.add(manageButton, manageConstraints(false));
        dockRef = dock;
        dock.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                fitDock();
            }
        });
        dock.add(launchButton, "w 232!, h 68!");
        stage.add(dock, BorderLayout.SOUTH);

        container.add(rail, BorderLayout.WEST);
        container.add(stage, BorderLayout.CENTER);
        stageRef = stage;
        containerRef = container;
        // 16.12.2026: редактор інтерфейсу гравця (look.UiPlace): кнопки вгорі і наліпку можна пересунути, рейку розширити
        uiPlace = new com.gummer.launcher.look.UiPlace(com.gummer.launcher.FancyLauncher.LOOK_CLASSIC, new ClassicUiHost());
        // 16.12.2026 (гаммер: «кожна окрема кнопка має могти окремо пересуватись»): кожна кнопка своїм блоком
        uiPlace.add("account", tr("uiedit.block.account"), accountChip);
        uiPlace.add("skins", tr("uiedit.block.skins"), skinChipRef);
        uiPlace.add("wiki", tr("uiedit.block.wiki"), wikiButton);
        uiPlace.add("support", tr("uiedit.block.support"), supportButton);
        uiPlace.add("options", tr("uiedit.block.options"), optionsButton);
        uiPlace.add("lang", tr("uiedit.block.lang"), langRef);
        uiPlace.add("sticker", tr("uiedit.block.sticker"), stickerRow);
        uiPlace.add("helper", tr("uiedit.block.helper"), helperButton);
        uiPlace.add("mods", tr("uiedit.block.mods"), modsButton);
        uiPlace.add("manage", tr("uiedit.block.manage"), manageButton);
        uiPlace.add("launch", tr("uiedit.block.launch"), launchButton);
        add(uiPlace.wrap(container), BorderLayout.CENTER);
        uiPlace.start();
        applyRail();
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                applyRail(); // ширша рейка не з'їдає сцену у вузькому вікні
            }
        });

        // 'check' and hide updateCheck checkbox
        updateCheck.setVisible(false);
        updateCheck.setSelected(true);

        // display selfUpdateButton if update available
        selfUpdateButton.setVisible(launcher.getUpdateManager().getPendingUpdate());
        launcher.getUpdateManager().addPropertyChangeListener(new PropertyChangeListener() {
            @Override
            public void propertyChange(PropertyChangeEvent evt) {
                if (evt.getPropertyName().equals("pendingUpdate")) {
                    selfUpdateButton.setVisible((Boolean) evt.getNewValue());
                    showNotification(
                        LauncherFrameFlat2.rootFrame,
                        LauncherFrameFlat2.class,
                        Notification.Type.WARNING,
                        SharedLocale.tr("notification.popup.update")
                    );
                }
            }
        });

        // sidebar buttons events
        // адреси читаються в момент натискання: у збірки можуть бути власні (FlatLauncherFrame2.discordUrl/telegramUrl/wikiUrl)
        discordButton.addActionListener(e -> SwingHelper.openURL(discordUrl(), this));
        telegramButton.addActionListener(e -> SwingHelper.openURL(telegramUrl(), this));
        if (coffeeButton != null) {
            coffeeButton.addActionListener(e -> SwingHelper.openURL(launcher.getProperties().getProperty("coffeeUrl").trim(), this));
        }
        if (patreonButton != null) {
            patreonButton.addActionListener(e -> SwingHelper.openURL(launcher.getProperties().getProperty("patreonUrl").trim(), this));
        }
        wikiButton.addActionListener(e -> SwingHelper.openURL(wikiUrl(), this));

        // instancesTable events
        instancesTable.setModel(instancesModel);
        FolderDrag.install(instancesTable, instancesModel, this::foldersChanged);
        PackList.install(instancesTable, this::packRow);
        // 21.11.2026: клік по підпису розділу «Встановлених» згортає його (InstanceTable.captionHeight)
        instancesTable.captionHeight = r -> {
            PackList.Row row = packRow(r);
            return row != null && row.header != null ? PackList.HEADER_H : 0;
        };
        instancesTable.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "ui2.launch");
        instancesTable.getActionMap().put("ui2.launch", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (launchButton.isEnabled()) launch();
            }
        });
        instancesModel.addTableModelListener(e -> SwingUtilities.invokeLater(this::refreshListLayout));
        instancesModel.addTableModelListener(new TableModelListener() {
            @Override
            public void tableChanged(TableModelEvent e) {
                // 1.32: після EDT-черги. Слухачі моделі викликаються у зворотному порядку, тож цей іде раніше за
                // слухача самої JTable, і той на fireTableDataChanged знімав щойно зроблений вибір: не було видно
                // вибору версії, онлайну і «Одразу на сервер». Оновлення рядків (онлайн) вибір не чіпає.
                if (e.getType() == TableModelEvent.UPDATE && e.getFirstRow() != TableModelEvent.HEADER_ROW
                        && e.getLastRow() != Integer.MAX_VALUE) {
                    return;
                }
                rebuilding = true; // слухач самої JTable зараз зніме вибір
                final boolean bySearch = searching; // 19.12.2026: оновлення від самого пошуку, вибір він уже поставив
                SwingUtilities.invokeLater(() -> {
                    if (bySearch) {
                        rebuilding = false;
                        return;
                    }
                    if (selectionKept) selectionKept = false;
                    else if (searchOn) keepUnderSearch(searchKeep != null ? searchKeep : pageOf);
                    else if (instancesTable.getRowCount() > 0) selectRememberedInstance();
                    rebuilding = false;
                    if (instancesTable.getSelectedRow() < 0) selectionChanged(); // вибору немає і після відновлення
                });
            }
        });
        instancesTable.addMouseListener(new DoubleClickToButtonAdapter(launchButton));

//        refreshButton.addActionListener(new ActionListener() {
//            @Override
//            public void actionPerformed(ActionEvent e) {
//                loadInstances();
//                launcher.getUpdateManager().checkForUpdate(LauncherFrameFlat2.this);
//                webView.browse(launcher.getNewsURL(), false);
//            }
//        });

        selfUpdateButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                launcher.getUpdateManager().performUpdate(LauncherFrameFlat2.this);
            }
        });

        optionsButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showOptions();
            }
        });

        launchButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                launch();
            }
        });

        instancesTable.addMouseListener(new PopupMouseAdapter() {
            @Override
            protected void showPopup(MouseEvent e) {
                int index = instancesTable.rowAtPoint(e.getPoint());
                Instance selected = null;
                if (index >= 0) {
                    // 17.12.2026 (тест 1.46 (8), гаммер: «ПКМ по збірці - і вона одразу обирається. Залиш обирання збірки
                    // тільки прямим ЛКМ»): меню для збірки під мишею, вибір у списку не міняється (меню працює з `selected`)
                    selected = instancesModel.getInstanceAt(index);
                }
                popupInstanceMenu(e.getComponent(), e.getX(), e.getY(), selected);
            }
        });

//        // fix osx padding issues
//        if(SystemInfo.isMacOS) {
//            container.setBorder(new EmptyBorder(new Insets(20, 0, 0, 0)));
//        }
    }

    /**
     * true, поки лаунчер сам відновлює вибір (selectRememberedInstance). Такий вибір не запам'ятовується як вибір
     * гравця (FlatLauncherFrame2.updatePackBackground): інакше, коли список ще неповний (ванільні версії Mojang ще не
     * підвантажились, немає інтернету), вимушений перший рядок перезаписував lastInstance, і гравець Vanilla
     * наступного разу опинявся на StalDayZ (знайдено 13.11.2026).
     */
    protected boolean restoringSelection;

    /**
     * 16.12.2026 (гаммер: «коли переміщаю розділи, на мілісекунду з'являється аккаунт скіни мови»): повне оновлення
     * списку (перетягування, згортання розділу, папки) на мить знімає вибір у JTable, і вікно встигало показати
     * сторінку без вибраної збірки. Поки вибір не відновлено ({@code rebuilding}), порожній вибір сторінку не міняє;
     * {@code selectionKept}: foldersChanged уже відновив вибір сам.
     */
    private boolean rebuilding, selectionKept;

    /** Вибрати в списку останню вибрану збірку (Configuration.lastInstance), якщо вона є в списку, інакше першу. */
    private void selectRememberedInstance() {
        // 20.11.2026: на старті «Встановлені»; якщо встановленого немає зовсім (новий гравець), «Додати інсталяцію».
        // Вирішується один раз, коли список уже прочитано (порожній список ще нічого не значить)
        if (startupTab && launcher.getInstances().size() > 0) {
            startupTab = false;
            boolean any = false;
            synchronized (launcher.getInstances()) {
                for (Instance i : launcher.getInstances().getInstances()) {
                    if (i.isLocal() && i.isInstalled()) {
                        any = true;
                        break;
                    }
                }
            }
            if (!any && listSwitchRef != null && listSwitchRef.isInstalledOnly()) {
                SwingUtilities.invokeLater(() -> listSwitchRef.setInstalledOnly(false));
            }
        }
        // 17.11.2026: копія чи збірка Modrinth (щойно створена) у розділі: рядок розділу має показати саме її, а не
        // версію, вибрану в розділі раніше
        // 17.11.2026: свій останній вибір у кожного режиму списку («Усі» / «Встановлені»)
        String remembered = com.gummer.launcher.manage.ListMemory.recall(launcher.getConfig(), instancesModel.isInstalledOnly());
        if (instancesModel.chooseByName(remembered)) instancesModel.refreshChoice();
        int row = instancesModel.rowOf(remembered);
        if (row < 0) row = instancesModel.rowOf(launcher.getConfig().getLastInstance());
        if (row < 0) row = instancesModel.firstSelectableRow(); // 21.11.2026: не заглушка згорнутого розділу
        restoringSelection = true;
        try {
            if (row >= 0) instancesTable.setRowSelectionInterval(row, row);
            else { // 22.11.2026: згорнуто все, вибирати нічого, «Запуск» і «Збірка» неактивні
                instancesTable.clearSelection();
                launchButton.setEnabled(false);
                manageButton.setEnabled(false);
            }
        } finally {
            restoringSelection = false;
        }
        refreshVersionBox();
    }

    /**
     * 1.32: непримітне посилання на відкритий код лаунчера під кнопками соцмереж (sourceCodeUrl у launcher.properties;
     * порожнє - посилання немає). Дрібний сірий текст, світлішає під мишкою.
     */
    private JComponent createSourceLink() {
        final String url = launcher.getProperties().getProperty("sourceCodeUrl");
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        final Color normal = Ui.TEXT_3;
        final Color hover = Ui.TEXT;
        final JLabel link = new JLabel(tr("launcher.sourceCode"));
        link.setFont(Fonts.derive(link.getFont(), Font.PLAIN, 11f));
        link.setForeground(normal);
        link.setToolTipText(url.trim());
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.setAlignmentX(Component.LEFT_ALIGNMENT);
        link.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 0));
        link.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                SwingHelper.openURL(url.trim(), LauncherFrameFlat2.this);
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                link.setForeground(hover);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                link.setForeground(normal);
            }
        });
        return link;
    }

    /**
     * 1.32: банер «новий лаунчер без Java» для тих, хто запустив лаунчер старим exe (Windows, Java не вбудована,
     * Toolbox.javaKind() = system). Посилання з launcher.properties (newLauncherUrl); порожнє - банера немає.
     * Закривається хрестиком до наступного запуску.
     */
    private JPanel createOldExeBanner() {
        final String url = launcher.getProperties().getProperty("newLauncherUrl");
        if (url == null || url.trim().isEmpty() || !SystemInfo.isWindows
                || "bundled".equals(com.gummer.launcher.util.JavaKind.get())) {
            return null;
        }
        final JPanel banner = new JPanel(Mig.of("insets 8 14 8 8, gap 10", "[grow][][]", "[]")) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(0, 0, 0, 170));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        banner.setOpaque(false);
        JLabel text = new JLabel("<html>" + SwingHelper.htmlEscape(tr("launcher.oldExeBanner")) + "</html>");
        text.setForeground(new Color(235, 235, 235));
        text.setFont(Fonts.derive(text.getFont(), Font.BOLD, 13f));
        JButton get = new JButton(tr("launcher.oldExeBannerButton"));
        get.addActionListener(e -> SwingHelper.openURL(url, LauncherFrameFlat2.this));
        JButton close = new JButton("×");
        close.setToolTipText(tr("launcher.oldExeBannerClose"));
        close.addActionListener(e -> {
            banner.setVisible(false);
            banner.getParent().revalidate();
        });
        banner.add(text, "growx, wmin 0");
        banner.add(get);
        banner.add(close);
        JPanel wrap = new JPanel(Mig.of("insets 0 12 0 12", "[grow,fill]", "[]"));
        wrap.setOpaque(false);
        wrap.add(banner);
        return wrap;
    }

    /**
     * 1.32: чи відповіли адміни на звернення. З 16.11.2026 не раз при старті, а поки вікно видно (раз на хвилину,
     * {@link SupportUnread}), з числом непрочитаних на кнопці.
     */
    private void checkSupportReplies() {
        SupportUnread.watch(this, supportService, this::getSelectedInstance, n -> {
            supportButton.setToolTipText(SharedLocale.tr(n > 0 ? "support.newReplyTooltip" : "tooltip.support"));
            ((Btn) supportButton).setBadge(n);
        }, () -> SupportUnread.notice(LauncherFrameFlat2.rootFrame));
    }

    /** Пак у вибраному рядку (для групи: вибрана версія), або null. */
    protected Instance getSelectedInstance() {
        int row = instancesTable.getSelectedRow();
        return row >= 0 && row < instancesModel.getRowCount() ? instancesModel.getInstanceAt(row) : searchKeep;
    }

    private JPanel dockRef, dockIdentity;

    /**
     * 20.11.2026 (власник: «все по вертикалі централізовано»): без поля версії (збірки GummerCraft, StalDayZ) «Збірка»
     * стоїть по центру зеленої грані «Грати» (кнопка 68 з нижнім ребром 4, грань 64), а з полем версії, як раніше, на
     * рівні поля (воно внизу свого блоку). Раніше вона завжди стояла по низу і без поля версії виглядала опущеною.
     */
    private static String manageConstraints(boolean withVersion) {
        int playTop = (Ui.DOCK_H - 68) / 2;
        int gapBottom = withVersion ? playTop + 1 : Ui.DOCK_H - (playTop + 32 - 22) - 44;
        return "h 44!, aligny bottom, gapbottom " + gapBottom + ", gapright 14";
    }

    /** Кнопки перед «Налаштуваннями збірки»: та сама висота, проміжок менший; схована місця не займає. */
    private static String extraConstraints(boolean withVersion) {
        return manageConstraints(withVersion).replace("gapright 14", "gapright 8") + ", hidemode 3";
    }

    /** Найменше місце назви збірки (зі значком 48 + 16), заради якого кнопки стають вужчими. */
    private static final int DOCK_NAME_W = 280, DOCK_NAME_MIN = 190;

    /**
     * 14.12.2026: «Помічник» і «Моди» видно за тими самими правилами, що в Liquid Glass (refreshHelperSlot): «Помічник»
     * лише у «Встановлених», «Моди» в усіх збірках, де вони бувають; число проблем червоним значком.
     */
    private void refreshDockButtons() {
        Instance sel = getSelectedInstance();
        boolean usable = sel != null && !InstanceTableModel.isBrowser(sel) && manageButton.isVisible() && manageButton.isEnabled();
        boolean on = usable && instancesModel.isInstalledOnly() && com.gummer.launcher.manage.BuildDoctor.supported(sel);
        boolean mods = usable && InstanceManageDialog.hasModsWindow(sel);
        helperButton.setBadge(on ? com.gummer.launcher.manage.BuildDoctor.Badges.of(sel) : 0);
        if (mods) modsButton.setToolTipText(tr(sel.isHorizon() ? "hmods.tooltip" : "mmods.tooltip"));
        helperButton.setVisible(on);
        modsButton.setVisible(mods);
        fitDock();
    }

    /**
     * 14.12.2026: щоб назва збірки читалась, у вузькому вікні підпис «Помічника» і «Модів» іде дрібно під значок, а
     * коли ще видно поле версії, лишається сам значок (підпис у підказці).
     */
    private void fitDock() {
        if (dockRef == null || dockRef.getWidth() <= 0) return;
        for (int step = 0; step < 3; step++) {
            for (Btn b : new Btn[]{helperButton, modsButton}) {
                b.setStacked(step == 1);
                b.setCompact(step == 2);
            }
            // поле версії віддає кнопці її ширину (44 + 8), інакше «GummerCraft» і «Одразу на сервер» обрізались
            boolean narrow = step == 2 && versionPanel.isVisible() && modsButton.isVisible();
            ((MigLayout) versionPanel.getLayout()).setColumnConstraints(narrow ? "[172!]" : "[224!]");
            versionPanel.revalidate();
            if (dockNameWidth() >= (step == 0 ? DOCK_NAME_W : DOCK_NAME_MIN)) break;
        }
        dockRef.revalidate();
        dockRef.repaint();
    }

    /** Скільки лишається назві збірки в панелі запуску. */
    private int dockNameWidth() {
        // 16.12.2026: кнопки, пересунуті редактором інтерфейсу, у панелі місця не займають
        int used = 32 + 20 + 24 + 14 + (uiHome(launchButton) ? 232 : 0) + (uiHome(manageButton) ? manageButton.getPreferredSize().width : 0);
        if (versionPanel.isVisible()) used += versionPanel.getPreferredSize().width + 10;
        if (helperButton.isVisible() && uiHome(helperButton)) used += helperButton.getPreferredSize().width + 8;
        if (modsButton.isVisible() && uiHome(modsButton)) used += modsButton.getPreferredSize().width + 8;
        return dockRef.getWidth() - used;
    }

    private void alignManage(boolean withVersion) {
        if (dockRef == null) return;
        MigLayout ml = (MigLayout) dockRef.getLayout();
        uiCons(ml, manageButton, manageConstraints(withVersion));
        uiCons(ml, helperButton, extraConstraints(withVersion));
        uiCons(ml, modsButton, extraConstraints(withVersion));
        dockRef.revalidate();
    }

    private void setupVersionBox() {
        versionPanel.setOpaque(false);
        versionPanel.setVisible(false);
        versionLabel.setForeground(Ui.TEXT_2);
        versionLabel.setFont(Ui.font(Font.PLAIN, 12f));
        versionPanel.add(versionLabel, "wmax 248");
        versionPanel.add(versionBox, "growx, wmin 0, h 44!"); // wmin 0: ширина за колонкою, а не за найдовшою версією
        versionBox.setFocusable(true);
        versionBox.setFont(Ui.font(Font.BOLD, 15f));
        versionBox.putClientProperty("FlatLaf.style", "arc: 8; background: #1F2126; buttonBackground: #1F2126; "
                + "buttonEditableBackground: #1F2126; borderColor: #34373E; focusedBorderColor: #8FD16F; "
                + "buttonArrowColor: #B0B5BD; buttonHoverArrowColor: #F2F3F5; focusWidth: 0");
        versionBox.setMaximumRowCount(12);
        versionBox.setToolTipText(tr("launcher.versionTooltip"));
        versionBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                if (value instanceof VersionGroups.Header) {
                    return VersionGroups.render(versionCells, list, (VersionGroups.Header) value, index, isSelected, cellHasFocus);
                }
                Object text = value;
                if (value instanceof Instance) {
                    Instance i = (Instance) value;
                    String version = instancesModel.versionLabelOf(i);
                    // «музей» Vanilla (16.11.2026) без «Minecraft»: «Pre-classic rd-20090515» і так довге, а з префіксом
                    // поле версії розпирало під кнопку запуску
                    String mc = com.gummer.launcher.vanilla.VanillaVersions.museumIndex(i) >= 0 ? "" : "Minecraft ";
                    // 13.12.2026 (гаммер: «позначаємо іншим кольором та людською назвою»): першоквітневі версії рожеві, без «Minecraft»
                    final boolean april = com.gummer.launcher.vanilla.VanillaVersions.isAprilFools(i);
                    if (april) mc = "";
                    // 17.11.2026: копія чи збірка Modrinth: своя назва, у відкритому списку сіра версія гри перед станом
                    boolean derived = instancesModel.isNamedHere(i);
                    String derivedVer = instancesModel.derivedVersionOf(i);
                    if (derived) {
                        version = instancesModel.pickerTitleOf(i);
                        mc = "";
                    }
                    // 1.32: стан видно не лише текстом. Встановлено - зелена крапка і білий текст, є оновлення - жовта,
                    // не встановлено - порожнє коло і приглушений текст; найновіша - синя позначка
                    boolean installed = i.isLocal() && i.isInstalled();
                    String dotColor = !installed ? "#6b7079" : i.isUpdatePending() ? "#e0b050" : "#7ccf6a";
                    String dot = "<span style=\"color:" + dotColor + "\">" + (installed ? "●" : "○") + "</span>&nbsp;";
                    // 20.11.2026: у «Додати інсталяцію» ваніль і завантажувачі не кажуть, яка версія вже є
                    boolean fresh = instancesModel.isFreshInstall(i);
                    if (fresh) dot = "";
                    if (index < 0) {
                        // закритий список: позначка і версія
                        text = "<html>" + dot + mc + (april ? "<span style=\"color:#f39bd0\">" + SwingHelper.htmlEscape(version) + "</span>" : SwingHelper.htmlEscape(version)) + "</html>";
                    } else {
                        String status = !installed ? tr("launcher.versionNotInstalled")
                                : i.isUpdatePending() ? tr("launcher.versionUpdate") : tr("launcher.versionInstalled");
                        String updates = installed && !i.isUpdatePending() ? instancesModel.updatesShown(i) : null;
                        if (updates != null) status = status + " · " + updates; // 17.11.2026: бейдж оновлень
                        String statusColor = !installed ? "#8a8f98" : dotColor;
                        String newest = instancesModel.isNewest(i) ? "&nbsp;&nbsp;<span style=\"color:#5aa9ff;font-size:11\">"
                                + SwingHelper.htmlEscape(tr("launcher.versionNewest")) + "</span>" : "";
                        if (derived && derivedVer != null) status = derivedVer + " · " + status;
                        if (fresh) status = "";
                        text = "<html>" + dot + "<b" + (installed || fresh ? "" : " style=\"color:#b4b8bf\"") + ">" + mc
                                + (april ? "<span style=\"color:#f39bd0\">" + SwingHelper.htmlEscape(version) + "</span>" : SwingHelper.htmlEscape(version)) + "</b>&nbsp;&nbsp;<span style=\"color:" + statusColor + ";font-size:11\">"
                                + SwingHelper.htmlEscape(status) + "</span>" + newest + "</html>";
                    }
                }
                Component c = versionCells.of(value, index).getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
                if (index >= 0) {
                    // у відкритому списку шрифт менший, ніж у самому полі (18), щоб влазив стан версії
                    c.setFont(Fonts.derive(c.getFont(), Font.BOLD, 14f));
                    // 17.11.2026: встановлені вгорі списку, від решти їх відділяє тонка риска
                    Object above = index > 0 ? list.getModel().getElementAt(index - 1) : null;
                    boolean split = value instanceof Instance && above instanceof Instance
                            && !instancesModel.isFreshInstall((Instance) value)
                            && !(((Instance) value).isLocal() && ((Instance) value).isInstalled())
                            && ((Instance) above).isLocal() && ((Instance) above).isInstalled();
                    ((JComponent) c).setBorder(split
                            ? BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(255, 255, 255, 40)),
                            BorderFactory.createEmptyBorder(5, 10, 6, 10))
                            : BorderFactory.createEmptyBorder(6, 10, 6, 10));
                }
                return c;
            }
        });
        installVersionPopupUi();
        versionGroups.install(versionBox, () -> instancesModel.getGroupMembers(getSelectedInstance()), this::getSelectedInstance);
        versionBox.addActionListener(e -> {
            if (updatingVersionBox || VersionGroups.busy(versionBox)) return;
            if (VersionGroups.isHeader(versionBox.getSelectedItem())) {
                // заголовок групи (стрілками на закритому полі): не версія, повернути вибрану
                updatingVersionBox = true;
                try {
                    versionBox.setSelectedItem(getSelectedInstance());
                } finally {
                    updatingVersionBox = false;
                }
                return;
            }
            Instance chosen = (Instance) versionBox.getSelectedItem();
            Instance shown = getSelectedInstance();
            if (chosen == null || chosen == shown) return;
            showPack(chosen);
        });
        // 19.11.2026: рядок «Імпорт збірки» не вибирається (InstanceTable), а відкриває вікно імпорту
        instancesTable.onImportRow = this::importOther;
        instancesTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !((rebuilding || searching) && instancesTable.getSelectedRow() < 0)) selectionChanged();
        });
    }

    /** Вибір у списку змінився: картка справа, кнопки, версії. */
    private void selectionChanged() {
        if (!searching && instancesTable.getSelectedRow() >= 0) searchKeep = null; // гравець сам обрав збірку під час пошуку
        refreshVersionBox();
        com.gummer.launcher.manage.LoaderChoice.warm(launcher, getSelectedInstance()); // 13.12.2026: картка «Модлоадер» без очікування
        refreshStatusRow();
        refreshModrinthPage();
        refreshFriendPromo();
        // 01.12.2026: «Проблем: N» вибраної збірки заново (гравець міг змінити моди сам)
        com.gummer.launcher.manage.BuildDoctor.Badges.recheck(launcher, getSelectedInstance(), this::badgesChanged);
    }

    /**
     * 1.32.5: ширина відкритого списку версій під найширший рядок, і так одразу при відкритті. FlatLaf міряє ширину
     * списку за закритим полем (лише «Minecraft X»), тож рядки зі станом і «найновіша» обрізались («найнові»).
     * У 1.32.1 список розширювався вже після показу через {@code setPopupSize}, але той фіксував розмір вікна списку
     * назавжди: наступний список (інша група, інша кількість версій) відкривався з розміром попереднього, порожнім
     * місцем знизу і знову обрізаним текстом, бо сам вміст FlatLaf щоразу стискав до ширини поля, і ще й
     * перевідкривався на очах. Тепер ширину задаємо там, де FlatLaf рахує розмір списку перед показом.
     */
    private void installVersionPopupUi() {
        if (!(versionBox.getUI() instanceof com.formdev.flatlaf.ui.FlatComboBoxUI)) return; // інша тема: як є
        versionBox.setUI(new com.formdev.flatlaf.ui.FlatComboBoxUI() {
            @Override
            protected javax.swing.plaf.basic.ComboPopup createPopup() {
                return new FlatComboPopup(comboBox) {
                    {
                        // 16.11.2026: поки список закритий, рядки не міряються. Інакше кожна зміна групи (і вибір
                        // версії) рендерила всі HTML-рядки (Vanilla з музеєм: 164) ще до відкриття. Розміри задає show().
                        list.setFixedCellWidth(1);
                        list.setFixedCellHeight(1);
                    }

                    @Override
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    public void show() {
                        int w = 1, h = 1;
                        ListCellRenderer r = list.getCellRenderer();
                        for (int k = 0; k < list.getModel().getSize(); k++) {
                            Dimension d = r.getListCellRendererComponent(list, list.getModel().getElementAt(k), k, false, false).getPreferredSize();
                            w = Math.max(w, d.width);
                            h = Math.max(h, d.height);
                        }
                        list.setFixedCellWidth(w);
                        list.setFixedCellHeight(h);
                        super.show();
                    }

                    @Override
                    protected Rectangle computePopupBounds(int px, int py, int pw, int ph) {
                        // ширина рядків (рендерер з індексом >= 0: версія, стан, «найновіша») + рамки списку;
                        // смугу прокрутки FlatLaf додає сам
                        int need = list.getPreferredSize().width;
                        for (javax.swing.border.Border b : new javax.swing.border.Border[]{scroller.getViewportBorder(), scroller.getBorder()}) {
                            if (b != null) {
                                Insets in = b.getBorderInsets(scroller);
                                need += in.left + in.right;
                            }
                        }
                        // Java 9+ на екрані з масштабуванням (125%, 150%): поки список не показано, Swing міряє текст
                        // без масштабу, і на екрані рядки виходять ширшими (Java 17, 125%: 278 замість 270), тож запас
                        GraphicsConfiguration gc = comboBox.getGraphicsConfiguration();
                        double scale = gc != null ? gc.getDefaultTransform().getScaleX() : 1;
                        if (Math.abs(scale - 1) > 0.01) need = (int) Math.ceil(need * 1.06) + 2;
                        if (comboBox.getItemCount() > comboBox.getMaximumRowCount()) {
                            need += scroller.getVerticalScrollBar().getPreferredSize().width;
                        }
                        // 16.11.2026: ширший за поле список росте ліворуч, а не праворуч: праворуч кнопка запуску
                        // (Liquid Glass, Класика) чи край вікна (Бібліотека), і список її перекривав
                        int w = Math.max(pw, need);
                        return super.computePopupBounds(px - (w - pw), py, w, ph);
                    }
                };
            }
        });
    }

    /** Показати вибір версії, якщо вибраний рядок це група з кількох версій. */
    private void refreshVersionBox() {
        Instance shown = getSelectedInstance();
        java.util.List<Instance> members = instancesModel.getGroupMembers(shown);
        updatingVersionBox = true;
        try {
            // 16.11.2026: список версій міняється лише коли змінилась група, і одним махом (setModel). Раніше
            // removeAllItems + addItem по одній: після кожної Swing перемірював усі рядки (HTML), з музеєм Vanilla
            // (164 версії) це ~500 рендерів на кожну зміну версії.
            java.util.List<Instance> items = members.size() >= 2 ? versionGroups.view(members, shown) : java.util.Collections.<Instance>emptyList();
            boolean same = versionBox.getItemCount() == items.size();
            for (int k = 0; same && k < items.size(); k++) {
                same = versionBox.getItemAt(k) == items.get(k);
            }
            if (!same) {
                // закрите поле міряє лише поточну версію, а не всі (16.11.2026, швидкість переходу на Vanilla)
                versionBox.setPrototypeDisplayValue(items.isEmpty() ? null : shown);
                versionBox.setModel(new DefaultComboBoxModel<Instance>(items.toArray(new Instance[0])));
                HtmlCellCache.prewarm(versionBox);
            }
            if (members.size() >= 2) {
                versionBox.setSelectedItem(shown);
            }
            versionPanel.setVisible(members.size() >= 2);
            alignManage(members.size() >= 2);
            if (members.size() >= 2) {
                // 17.11.2026: за розділом, а не за самою збіркою: у розділі може бути вибрана збірка Modrinth
                String sec = shown.getGroup();
                String key = "vanilla".equals(sec) ? "launcher.versionLabelVanilla"
                        : "fabric".equals(sec) ? "launcher.versionLabelFabric"
                        : "quilt".equals(sec) ? "launcher.versionLabelQuilt"
                        : "forge".equals(sec) ? "launcher.versionLabelForge"
                        : "neoforge".equals(sec) ? "launcher.versionLabelNeoForge"
                        : "main".equals(sec) ? "launcher.versionLabelGummerCraft" : "launcher.versionLabel";
                versionLabel.setText(tr(key));
                versionLabel.setToolTipText(tr(key + "Tooltip"));
                versionPanel.setToolTipText(tr(key + "Tooltip"));
            }
        } finally {
            updatingVersionBox = false;
        }
        if (versionPanel.getParent() != null) {
            versionPanel.getParent().revalidate();
            versionPanel.getParent().repaint();
        }
    }

    /**
     * 1.33: вибір версії завантажувача (Fabric Loader, Forge, NeoForge) для версії Minecraft; діє з наступного запуску
     * (пак оновиться). Список від новішої, перша позначена «найновіша», рекомендована Forge «рекомендована».
     */
    private void chooseLoader(Instance instance) {
        final boolean fabric = instance.isFabric();
        final boolean quilt = instance.isQuilt();
        final com.gummer.launcher.forge.ForgeVersions.Kind kind = com.gummer.launcher.forge.ForgeVersions.kindOf(instance);
        final String title = fabric ? "Fabric Loader" : quilt ? "Quilt Loader" : kind.title;
        final String mc = fabric ? com.gummer.launcher.fabric.FabricVersions.versionIdOf(instance)
                : quilt ? com.gummer.launcher.quilt.QuiltVersions.versionIdOf(instance) : com.gummer.launcher.forge.ForgeVersions.versionIdOf(instance);
        new SwingWorker<java.util.List<String>, Void>() {
            private String recommended;

            @Override
            protected java.util.List<String> doInBackground() {
                if (fabric) return com.gummer.launcher.fabric.FabricVersions.loaders(launcher);
                if (quilt) return com.gummer.launcher.quilt.QuiltVersions.loaders(launcher);
                java.util.List<String> all = com.gummer.launcher.forge.ForgeVersions.versions(launcher, kind).get(mc);
                if (all == null) return java.util.Collections.emptyList();
                recommended = com.gummer.launcher.forge.ForgeVersions.recommended(launcher, kind, mc, all);
                return all;
            }

            @Override
            protected void done() {
                java.util.List<String> all;
                try {
                    all = get();
                } catch (Exception e) {
                    all = java.util.Collections.emptyList();
                }
                if (all.isEmpty()) {
                    SwingHelper.showErrorDialog(LauncherFrameFlat2.this, tr("loader.unavailable", title), title);
                    return;
                }
                String current = fabric ? com.gummer.launcher.fabric.FabricVersions.pinnedLoader(instance)
                        : quilt ? com.gummer.launcher.quilt.QuiltVersions.pinnedLoader(instance) : com.gummer.launcher.forge.ForgeVersions.pinnedLoader(instance);
                java.util.List<String> items = new java.util.ArrayList<>();
                for (int i = 0; i < all.size(); i++) {
                    String v = all.get(i);
                    items.add(v.equals(recommended) && i > 0 ? tr("loader.recommended", v)
                            : i == 0 ? tr("loader.latest", v) : v);
                }
                JComboBox<String> box = new JComboBox<>(items.toArray(new String[0]));
                box.setMaximumRowCount(15);
                int idx = current != null ? all.indexOf(current) : (recommended != null ? all.indexOf(recommended) : 0);
                box.setSelectedIndex(Math.max(0, idx));
                JPanel panel = new JPanel(Mig.of("insets 0, wrap 1", "[grow,fill]"));
                panel.add(new JLabel(tr("loader.text", mc, current != null ? current : tr("loader.notInstalled"))));
                panel.add(box);
                com.gummer.launcher.look.LookUi.freeze(panel); // 18.11.2026: розкладка наперед (див. LookUi.freeze)
                int r = JOptionPane.showConfirmDialog(LauncherFrameFlat2.this, panel, title,
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
                if (r != JOptionPane.OK_OPTION) return;
                String chosen = all.get(box.getSelectedIndex());
                if (chosen.equals(current)) return;
                try {
                    if (fabric) com.gummer.launcher.fabric.FabricVersions.pinLoader(instance, chosen);
                    else if (quilt) com.gummer.launcher.quilt.QuiltVersions.pinLoader(instance, chosen);
                    else com.gummer.launcher.forge.ForgeVersions.pinLoader(instance, chosen);
                    if (instance.isLocal()) {
                        instance.setUpdatePending(true);
                        com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
                    }
                    instancesModel.update();
                } catch (Exception e) {
                    SwingHelper.showErrorDialog(LauncherFrameFlat2.this, e.toString(), title);
                }
            }
        }.execute();
    }

    /** Вибрати пак у списку (для групи: цю версію в групі). */
    private void selectPack(Instance target) {
        showPack(target);
    }

    /**
     * Показати пак (для групи: цю версію в рядку групи) і вибрати його рядок. До 16.11.2026 тут були clearSelection і
     * повне update(), а новий вибір ставився лише в наступному кроці EDT (tableChanged -> invokeLater): між ними
     * вікно встигало намалюватись без вибраної збірки, і при кожній зміні версії миготіли список зліва, вибір версії
     * та фон. Тепер рядки лише оновлюються (вибір не знімається), а вибір переставляється за один крок: слухачі
     * отримують одну подію вже з новою версією.
     */
    private void showPack(Instance target) {
        instancesModel.chooseInGroup(target);
        launcher.getConfig().setLastInstance(target.getName());
        com.skcraft.launcher.persistence.Persistence.commitAndForget(launcher.getConfig());
        instancesModel.refreshChoice();
        int row = instancesModel.rowOf(target.getName());
        if (row < 0) { // пака немає в списку (фільтр): як раніше
            instancesTable.clearSelection();
            instancesModel.update(); // tableChanged -> selectRememberedInstance
            return;
        }
        ListSelectionModel sm = instancesTable.getSelectionModel();
        sm.setValueIsAdjusting(true);
        try {
            instancesTable.clearSelection();
            instancesTable.setRowSelectionInterval(row, row);
        } finally {
            sm.setValueIsAdjusting(false); // одна подія для слухачів: фон, вибір версії, рядок стану
        }
        instancesTable.scrollRectToVisible(instancesTable.getCellRect(row, 0, true));
    }

    /** Текст для Vanilla і Fabric («версія»), якщо є, інакше звичайний («модпак»). */
    private static String trFor(Instance instance, String key, Object... args) {
        // 17.11.2026: для копій свій текст («копію»), якщо він є, інакше як для версії
        String k = instance != null && instance.isMoved() && SharedLocale.trOr(key + ".moved", null) != null ? key + ".moved"
                : instance != null && instance.isCopy() && SharedLocale.trOr(key + ".copy", null) != null ? key + ".copy"
                : instance != null && instance.isBuiltIn() ? key + ".vanilla" : key;
        return args.length == 0 ? tr(k) : tr(k, args);
    }

    // ------------------------------------------------------------------ 1.32: онлайн і «одразу на сервер»

    private void updateLogoLimit(JPanel container, JPanel topBar) {
        if (!(container instanceof com.gummer.launcher.FlatBackgroundPanel2)) return;
        int left = Integer.MAX_VALUE;
        for (Component c : topBar.getComponents()) {
            if (c.isVisible()) left = Math.min(left, SwingUtilities.convertPoint(topBar, c.getX(), 0, container).x);
        }
        ((com.gummer.launcher.FlatBackgroundPanel2) container).setLogoLimit(left == Integer.MAX_VALUE ? left : left - Ui.S5);
    }

    // ---------------------------------------------------------------- 16.12.2026: редактор інтерфейсу гравця

    private com.gummer.launcher.look.UiPlace uiPlace;
    private JPanel railRef, northRef, topBarRef, stickerRowRef, stageRef, containerRef;
    private JComponent langRef, skinChipRef;

    /** Кнопка на своєму звичайному місці (не пересунута редактором інтерфейсу). */
    private boolean uiHome(Component c) {
        return uiPlace == null || uiPlace.atHome(c);
    }

    private void uiCons(MigLayout lay, JComponent c, String cons) {
        if (uiPlace != null) uiPlace.constraints(lay, c, cons);
        else lay.setComponentConstraints(c, cons);
    }
    private int railW = Ui.RAIL_W;

    /** Редактор інтерфейсу цього вікна (FlatLauncherFrame2 дає йому логотип і фон). */
    protected com.gummer.launcher.look.UiPlace uiPlace() {
        return uiPlace;
    }

    /** Логотип і фон збірки з редактора інтерфейсу (null для каталогів і столу). */
    protected double[] uiScene(Instance instance) {
        if (uiPlace == null || instance == null || InstanceTableModel.isBrowser(instance) || InstanceTableModel.isAddRow(instance)) return null;
        return uiPlace.scene(instance.getName());
    }

    /**
     * Ширина рейки з множником гравця. Ширша за звичайну лише настільки, наскільки дозволяє вікно: сцені лишається
     * щонайменше 930 px, як у найменшому вікні (інакше панель запуску не влазить).
     */
    private void applyRail() {
        if (railRef == null) return;
        double f = uiPlace != null ? uiPlace.side() : 1.0;
        int w = (int) Math.round(Ui.RAIL_W * f);
        if (w > Ui.RAIL_W && getWidth() > 0) w = Math.max(Ui.RAIL_W, Math.min(w, getWidth() - 930));
        w = Math.max(w, railNeed()); // 16.12.2026: не вужче, ніж влазить вміст (вкладки, «Підтримати», лайк)
        if (w == railW && railRef.getPreferredSize().width == w) return;
        railW = w;
        Dimension d = new Dimension(w, 0);
        railRef.setPreferredSize(d);
        railRef.setMinimumSize(d);
        if (containerRef instanceof com.gummer.launcher.FlatBackgroundPanel2) ((com.gummer.launcher.FlatBackgroundPanel2) containerRef).setRailWidth(w);
        railRef.revalidate();
        getContentPane().revalidate();
        getContentPane().repaint();
    }

    /**
     * 16.12.2026 (гаммер: «якщо зменшити надто сильно бокове меню, стається отаке», скрін: вкладки, назви збірок і
     * «Підтримати» обрізані сценою): найвужча рейка, в яку вміст ще влазить (вкладки, соцмережі з «Підтримати», лайк).
     * Не ширша за звичайну.
     */
    private int railNeed() {
        if (railRef == null || railRef.getLayout() == null) return 0;
        int need = railRef.getLayout().minimumLayoutSize(railRef).width;
        return Math.max((int) Math.round(Ui.RAIL_W * com.gummer.launcher.prefs.UiLayout.SIDE_MIN), Math.min(Ui.RAIL_W, need));
    }

    /**
     * 16.12.2026 ~20:00: свій колір рейки (side) чи панелі запуску з редактора інтерфейсу. Під ними немає фону сцени,
     * тож непрозорість тут означає, наскільки свій колір перекриває звичайний темний.
     */
    private static void chromeTint(Graphics g, boolean side, int w, int h) {
        Color c = com.gummer.launcher.look.UiPlace.chromeNow(side, new Color(Ui.SURFACE.getRed(), Ui.SURFACE.getGreen(), Ui.SURFACE.getBlue(), 255));
        if (c == null) return;
        g.setColor(Ui.BG);
        g.fillRect(0, 0, w, h);
        g.setColor(c);
        g.fillRect(0, 0, w, h);
    }

    /** 22.12.2026: інтерфейс з іншого вигляду лаунчера займає всю сцену (без панелі запуску), список збірок у кольорі меню. */
    private void applyScene() {
        if (uiPlace == null || dockRef == null) return;
        boolean whole = uiPlace.wholeScene();
        if (dockIdentity.isVisible() == whole) {
            dockIdentity.setVisible(!whole);
            dockRef.setOpaque(!whole);
            dockRef.repaint();
        }
        if (containerRef instanceof com.gummer.launcher.FlatBackgroundPanel2) {
            ((com.gummer.launcher.FlatBackgroundPanel2) containerRef).setDockHeight(whole ? 0 : Ui.DOCK_H);
        }
        boolean plain = uiPlace.chrome(true, Ui.SURFACE) == null;
        if (instancesTable.isOpaque() != plain) {
            instancesTable.setOpaque(plain);
            instanceScroll.setOpaque(plain);
            instanceScroll.getViewport().setOpaque(plain);
            instanceScroll.getVerticalScrollBar().setOpaque(plain);
            instanceScroll.repaint();
        }
    }

    private final class ClassicUiHost implements com.gummer.launcher.look.UiPlace.Host {
        @Override
        public Rectangle area(Component in) {
            if (stageRef == null || stageRef.getParent() == null) return null;
            Rectangle r = com.gummer.launcher.look.Within.rect(stageRef.getParent(), stageRef.getBounds(), in);
            // 16.12.2026: разом зі смугою запуску внизу: кнопки, винесені з неї разом (редактор не дає сусідам зсуватись),
            // інакше після збереження підстрибували над смугою, бо сцена закінчувалась над нею
            return r;
        }

        @Override
        public double zoom() {
            return 1.0;
        }

        @Override
        public Rectangle side(Component in) {
            if (railRef == null || railRef.getParent() == null || !railRef.isShowing()) return null;
            return com.gummer.launcher.look.Within.rect(railRef.getParent(), railRef.getBounds(), in);
        }

        @Override
        public int sideBase() {
            return Ui.RAIL_W;
        }

        @Override
        public double sideMin() {
            return railNeed() / (double) Ui.RAIL_W;
        }

        @Override
        public void setSide(double factor) {
            railW = -1;
            applyRail();
        }

        @Override
        public String build() {
            Instance i = getSelectedInstance();
            if (i == null || InstanceTableModel.isBrowser(i) || InstanceTableModel.isAddRow(i) || InstanceTableModel.isDesktopRow(i)) return null;
            if (addPage()) return null; // 18.12.2026: «Додати +» це сторінки для встановлення, не збірки гравця
            return i.getName();
        }

        /** 18.12.2026 (гаммер: «гравці мають кастомізувати лише збірки, а не сторінки для завантаження збірок»). */
        @Override
        public boolean addPage() {
            return !launcher.getConfig().isInstalledOnly();
        }

        @Override
        public boolean selectBuild(String name) {
            // 16.12.2026 ~23:20: «Повернутись до збірки» з редактора інтерфейсу, коли гравець пішов, не зберігши
            Instance found = null;
            synchronized (launcher.getInstances()) {
                for (Instance i : launcher.getInstances().getInstances()) {
                    if (i.getName().equals(name)) {
                        found = i;
                        break;
                    }
                }
            }
            if (found == null) return false;
            // 18.12.2026: з «Додати +» збірку відкриваємо у «Встановлених» (у «Додати +» редактора немає)
            if (addPage() && listSwitchRef != null) listSwitchRef.setInstalledOnly(true);
            selectPack(found);
            return name.equals(build());
        }

        @Override
        public Dimension size(JComponent b) {
            // як у верхньому рядку і панелі запуску (там висота 36 і своя ширина)
            if (b == null) return null;
            Dimension p = b.getPreferredSize();
            if (b == launchButton) return new Dimension(232, 68);
            if (b == skinChipRef) return new Dimension(p.width + 24, 36);
            if (b == accountChip) return new Dimension(Math.min(p.width, 150), 36);
            if (b == langRef) return new Dimension(p.width, 36);
            return null;
        }

        /** 16.12.2026: збірка, якій редактор може поставити свій фон, логотип та іконку, або null (artLock каже чому). */
        @Override
        public Instance artInstance() {
            Instance i = getSelectedInstance();
            if (build() == null || !com.gummer.launcher.manage.InstanceArt.supported(i) || !launcher.getConfig().isInstalledOnly()) return null;
            return i;
        }

        @Override
        public boolean locked() {
            Instance i = getSelectedInstance(); // 17.12.2026: збірки GC і StalDayZ (не свої, не копії)
            return build() != null && i != null && !i.isBuiltIn() && !i.isCopy();
        }

        @Override
        public String artLock() {
            Instance i = getSelectedInstance();
            if (build() == null) return null;
            if (!com.gummer.launcher.manage.InstanceArt.supported(i)) return tr("uiedit.art.locked");
            return launcher.getConfig().isInstalledOnly() ? null : tr("uiedit.art.installedOnly");
        }

        @Override
        public void artChanged() {
            refreshInstancesQuietly();
            packArtChanged();
        }

        @Override
        public void moved() {
            if (containerRef != null && topBarRef != null) updateLogoLimit(containerRef, topBarRef);
            if (dockRef != null) fitDock(); // назві збірки місце звільненої кнопки
            applyScene();
        }
    }

    /** Редизайн 2: іконка, назва і стан вибраної збірки в панелі запуску. */
    private final JLabel dockIcon = new JLabel();
    private final JLabel dockTitle = new JLabel(" ");

    private JPanel createDockIdentity() {
        JPanel box = new JPanel(Mig.of("insets 0, gap 0", "[]16[grow,fill]", "[]"));
        box.setOpaque(false);
        dockIcon.setPreferredSize(new Dimension(48, 48));
        dockIcon.setHorizontalAlignment(SwingConstants.CENTER);
        box.add(dockIcon, "w 48!, h 48!, aligny center");
        JPanel lines = new JPanel(Mig.of("insets 0, gap 0, wrap 1", "[grow,fill]", "[]2[]2[]"));
        lines.setOpaque(false);
        dockTitle.setFont(Ui.font(Font.BOLD, 18f));
        dockTitle.setForeground(Ui.TEXT);
        lines.add(dockTitle, "wmin 0");
        onlineLabel.setFont(Ui.font(Font.PLAIN, 13f));
        onlineLabel.setForeground(Ui.TEXT_2);
        lines.add(onlineLabel, "wmin 0, hidemode 3");
        quickJoinBox.setOpaque(false);
        quickJoinBox.setFocusable(true);
        quickJoinBox.setForeground(Ui.TEXT_2);
        quickJoinBox.setFont(Ui.font(Font.PLAIN, 13f));
        quickJoinBox.setToolTipText(tr("launcher.quickJoinTooltip"));
        quickJoinBox.setSelected(com.gummer.launcher.prefs.LauncherPrefs.getBoolean(com.gummer.launcher.prefs.LauncherPrefs.QUICK_JOIN, true));
        quickJoinBox.addActionListener(e -> com.gummer.launcher.prefs.LauncherPrefs.set(
                com.gummer.launcher.prefs.LauncherPrefs.QUICK_JOIN, quickJoinBox.isSelected()));
        lines.add(quickJoinBox, "hidemode 3, gapleft 0");
        box.add(lines, "wmin 0, aligny center");
        return box;
    }

    /**
     * Панель запуску для вибраної збірки: назва, стан (онлайн сервера або встановлено чи ні), «Одразу на сервер»
     * лише в збірок з сервером, і підпис головної кнопки за тим, що вона зробить.
     */
    /** «Forge 1.16.5»: розділ і версія гри копії чи збірки Modrinth. */
    private String derivedSubtitle(Instance sel) {
        String sec = com.gummer.launcher.manage.InstanceCopies.sectionTitle(sel.getGroup());
        String v = instancesModel.derivedVersionOf(sel);
        if (sec == null) return v;
        return v != null ? sec + " " + v : sec;
    }

    private void refreshStatusRow() {
        Instance sel = getSelectedInstance();
        PlayButton play = (PlayButton) launchButton;
        launchButton.setEnabled(sel != null);
        if (sel == null) {
            dockTitle.setText(" ");
            dockIcon.setIcon(null);
            onlineLabel.setText(" "); // висота рядка лишається, нічого не стрибає
            onlineLabel.setVisible(true);
            quickJoinBox.setVisible(false);
            play.setLabel(tr("ui2.play"), null);
            return;
        }
        int row = instancesTable.getSelectedRow();
        Object icon = row >= 0 ? instancesModel.getValueAt(row, 0) : null;
        dockIcon.setIcon(icon instanceof Icon ? scaledIcon((Icon) icon, 48) : null);
        // 17.11.2026 (власник: «з'їхав напис»): для копії і збірки Modrinth назва самої збірки, а під нею розділ і версія
        // («Forge 1.16.5 · встановлено»), бо «The Pixelmon Modpack · встановлено» не влазило в рядок
        boolean derived = instancesModel.isNamedHere(sel);
        dockTitle.setText(derived ? instancesModel.pickerTitleOf(sel) : instancesModel.titleOf(sel));
        if (InstanceTableModel.isBrowser(sel)) {
            // 17.11.2026: рядок Modrinth не збірка: підказка замість «не встановлено», кнопки сховані (refreshModrinthPage)
            quickJoinBox.setVisible(false);
            // 25.11.2026: під «Робочим столом» своя підказка
            onlineLabel.setText(tr(InstanceTableModel.isDesktopRow(sel) ? "desktop.dock" : "launcher.modrinthDock"));
            onlineLabel.setForeground(Ui.TEXT_2);
            onlineLabel.setVisible(true);
            dockTitle.getParent().revalidate();
            dockTitle.getParent().repaint();
            return;
        }
        String address = !sel.isBuiltIn() ? sel.getServerAddress() : null;
        boolean server = address != null;
        launchButton.setToolTipText(trFor(sel, "tooltip.launch"));
        quickJoinBox.setVisible(server);

        boolean firstLaunch = com.gummer.launcher.manage.InstanceCopies.awaitsFirstLaunch(sel); // 17.12.2026: копія чекає першого запуску
        boolean installed = sel.isLocal() && (sel.isInstalled() || firstLaunch);
        String version = derived ? derivedSubtitle(sel)
                : instancesModel.getGroupMembers(sel).size() >= 2 || sel.isBuiltIn()
                ? instancesModel.pickerTitleOf(sel) : null;
        if (server) {
            com.gummer.launcher.server.ServerPing.Status st = online.get(address);
            if (st != null) {
                onlineLabel.setTexts("● " + tr("launcher.onlineStatus", st.online, st.max), "● " + tr("launcher.onlineStatusShort", st.online, st.max));
                onlineLabel.setForeground(Ui.ONLINE);
                onlineLabel.setVisible(true);
            } else if (offlineServers.contains(address)) {
                onlineLabel.setText("● " + tr("launcher.onlineUnavailable"));
                onlineLabel.setForeground(Ui.TEXT_3);
                onlineLabel.setVisible(true);
            } else {
                // 16.11.2026: місце під рядок онлайну зайняте одразу, без стрибка назви, коли прийде пінг
                onlineLabel.setText("● " + tr("launcher.onlineChecking"));
                onlineLabel.setForeground(Ui.TEXT_3);
                onlineLabel.setVisible(true);
            }
        } else {
            String state = !installed ? tr("launcher.versionNotInstalled")
                    : sel.isUpdatePending() && !firstLaunch ? tr("launcher.versionUpdate") : tr("launcher.versionInstalled");
            if (instancesModel.isFreshInstall(sel)) { // 20.11.2026: у «Додати інсталяцію» без стану «встановлено»
                onlineLabel.setText(version != null ? version : "");
            } else {
                onlineLabel.setText(version != null ? version + "  ·  " + state : state);
            }
            onlineLabel.setForeground(installed && sel.isUpdatePending() && !firstLaunch ? Ui.WARN : Ui.TEXT_2);
            onlineLabel.setVisible(true);
        }

        // підпис кнопки: що саме станеться
        // 17.12.2026: копія чи переведена збірка, що чекає першого запуску, для гравця вже готова (InstanceCopies.awaitsFirstLaunch)
        boolean first = com.gummer.launcher.manage.InstanceCopies.awaitsFirstLaunch(sel);
        String label = !sel.isLocal() || (!sel.isInstalled() && !first) ? tr("ui2.install")
                : sel.isUpdatePending() && !first ? tr("ui2.update") : tr("ui2.play");
        String caption = version != null ? version
                : !sel.isLocal() || (!sel.isInstalled() && !first) ? tr("ui2.install.caption")
                : sel.isUpdatePending() && !first ? tr("ui2.update.caption") : null;
        if (instancesModel.isFreshInstall(sel)) {
            // 20.11.2026: у «Додати інсталяцію» ваніль і завантажувачі завжди «Встановити»; під кнопкою, скільки таких уже є
            label = tr("ui2.install");
            String have = CatalogInstall.haveCaption(launcher, sel);
            caption = version != null ? (have != null ? version + " · " + have : version) : have;
        }
        play.setLabel(label, caption);
        dockTitle.getParent().revalidate();
        dockTitle.getParent().repaint();
    }

    private final java.util.Map<Icon, Icon> bigIcons = new java.util.WeakHashMap<>();

    /** Іконка збірки 32 px, збільшена для панелі запуску (з оригіналу, у фізичних пікселях, без розмиття). */
    private Icon scaledIcon(Icon icon, int size) {
        return bigIcons.computeIfAbsent(icon, i -> {
            return com.skcraft.launcher.swing.CrispIcon.sized(i, size, size);
        });
    }

    /** Вміст рядка списку збірок (PackList): назва, стан, онлайн, підпис розділу над першим сервером і першою версією. */
    private PackList.Row packRow(int r) {
        if (r < 0 || r >= instancesModel.getRowCount()) return null;
        Instance i = instancesModel.getInstanceAt(r);
        PackList.Row row = new PackList.Row();
        Object icon = instancesModel.getValueAt(r, 0);
        row.icon = icon instanceof Icon ? (Icon) icon : null;
        row.title = instancesModel.titleOf(i);
        // 17.11.2026: оновлення це зелена стрілка на іконці (InstanceTableModel), текст у підказці
        row.tooltip = instancesModel.updatesShown(i);
        if (instancesModel.isInstalledOnly() && com.gummer.launcher.manage.FriendReady.of(i)) { // 26.11.2026: синій значок
            row.tooltip = (row.tooltip != null ? row.tooltip + " · " : "") + tr("friend.ready");
        }
        boolean server = !i.isBuiltIn();
        boolean prevServer = r > 0 && !instancesModel.getInstanceAt(r - 1).isBuiltIn();
        if (r == 0 || server != prevServer) row.header = tr(server ? "ui2.section.servers" : "ui2.section.minecraft");
        if (instancesModel.isInstalledOnly()) { // 17.11.2026: у «Встановлених» розділи як в «Усі»
            row.header = instancesModel.installedCaption(i, r > 0 ? instancesModel.getInstanceAt(r - 1) : null);
        }
        if (InstanceTableModel.isBrowser(i) && !InstanceTableModel.isAddRow(i) && !InstanceTableModel.isDesktopRow(i) && !InstanceTableModel.isFolderRow(i)) row.header = tr("launcher.section.modrinth"); // 17.11.2026; 25.11.2026 без «Робочого столу»
        if (InstanceTableModel.isImportRow(i) || InstanceTableModel.isCurseRow(i)) row.header = null; // 19.11.2026: під Modrinth, у тому ж розділі
        if (row.header != null && instancesModel.isToggleCaptionAt(r)) { // 21.11.2026: згортання розділів
            row.collapsible = true;
            row.collapsed = row.stub = instancesModel.isCollapsedStubAt(r);
        }
        final com.gummer.launcher.manage.BuildFolders.Folder folder = row.header == null ? null : instancesModel.folderAt(r);
        if (folder != null) row.glyph = g -> FolderMenu.glyph(g, 0, 0, 12, folder); // 16.12.2026, колір і значок папки
        boolean grouped = instancesModel.getGroupMembers(i).size() >= 2;
        if (InstanceTableModel.isBrowser(i)) {
            row.sub = InstanceTableModel.isDesktopRow(i) ? tr("launcher.desktopRowSub", instancesModel.localBuilds().size()) // 25.11.2026
                    : tr(InstanceTableModel.isAddRow(i) ? "launcher.addBuildSub" : InstanceTableModel.isImportRow(i)
                    ? "launcher.importRowSub" : InstanceTableModel.browserSub(i)); // 17.11.2026, 19.11.2026 імпорт
            row.subColor = Ui.TEXT_3;
            return row;
        }
        if (instancesModel.isInstalledOnly() && InstanceTableModel.isNamed(i) && !i.isOrphaned() && i.isLocal()) {
            // «Встановлені»: копія чи модпак окремим рядком, під назвою розділ і версія; 23.12.2026 і до першого запуску (там двічі стояла назва)
            row.sub = derivedSubtitle(i);
            if (!i.isInstalled()) row.subColor = Ui.TEXT_3;
            return row;
        }
        if (i.isOrphaned()) {
            row.sub = tr("ui2.state.orphaned");
            row.subColor = Ui.TEXT_3;
        } else if (!i.isLocal()) {
            row.sub = grouped || i.isBuiltIn() ? instancesModel.pickerTitleOf(i) : tr("launcher.versionNotInstalled");
            row.subColor = Ui.TEXT_3;
        } else if (grouped || i.isBuiltIn()) {
            // 17.11.2026 ~23:15 (власник: «жовте «є оновлення» ... так, обов'язково, зводить спантелику»): рядок розділу
            // (Vanilla, завантажувачі) показує версію, як у склі. Жовте «є оновлення» стояло тут через недовстановлену
            // теку чи прапорець оновлення списку версій, хоча оновлювати нічого. Оновлення збірок показує зелена стрілка
            row.sub = instancesModel.pickerTitleOf(i);
            if (!i.isInstalled()) row.subColor = Ui.TEXT_3;
        } else if (!i.isInstalled()) {
            // сервер, встановлення якого не закінчене: не «є оновлення», а як є
            row.sub = tr("launcher.versionNotInstalled");
            row.subColor = Ui.TEXT_3;
        } else if (i.isUpdatePending()) {
            // справжнє оновлення модпака сервера (StalDayZ, GummerCraft)
            row.sub = tr("launcher.versionUpdate");
            row.subColor = Ui.WARN;
        } else {
            row.sub = grouped || i.isBuiltIn() ? instancesModel.pickerTitleOf(i) : tr("launcher.versionInstalled");
        }
        if (!instancesModel.isInstalledOnly()) row.sub = null; // 20.11.2026: у «Додати інсталяцію» без другого рядка
        String address = server ? i.getServerAddress() : null;
        com.gummer.launcher.server.ServerPing.Status st = address != null ? online.get(address) : null;
        if (st != null) row.online = String.valueOf(st.online);
        return row;
    }

    /** Висоти рядків (підписи розділів) і «порожньо», коли список уже завантажився, а збірок немає. */
    private void refreshListLayout() {
        PackList.updateHeights(instancesTable, this::packRow);
        listCards.show(listHolder, instancesLoadedOnce && !searchOn && instancesModel.getRowCount() == 0 ? "empty" : "list");
    }

    /** Порожній список: що сталося і що зробити, з кнопкою повтору. */
    private JPanel createEmptyState() {
        JPanel p = new JPanel(Mig.of("insets 32 24 0 24, wrap 1, gap 0", "[grow,fill]", "[]8[]16[]"));
        p.setOpaque(false);
        JLabel title = new JLabel(tr("ui2.empty.title"));
        title.setFont(Ui.font(Font.BOLD, 14f));
        title.setForeground(Ui.TEXT);
        JLabel text = new JLabel("<html>" + SwingHelper.htmlEscape(tr("ui2.empty.text")) + "</html>");
        text.setFont(Ui.font(Font.PLAIN, 13f));
        text.setForeground(Ui.TEXT_2);
        Btn retry = new Btn(tr("ui2.empty.retry"), Glyph.REFRESH, Btn.Style.TONAL);
        retry.addActionListener(e -> loadInstances());
        p.add(title, "wmin 0");
        p.add(text, "wmin 0, w 200:216:216");
        p.add(retry, "growx 0");
        return p;
    }

    /**
     * Онлайн серверів паків і карток, у фоні (14.11.2026): раз на 30 с, поки вікно лаунчера активне, раз на 90 с,
     * поки воно відкрите, але не в фокусі; згорнуте чи сховане (гра запущена) не пінгує зовсім. Щойно вікно знову
     * активне, онлайн оновлюється одразу (якщо минуло понад 10 с). Справжній рілтайм (сервер сам шле зміни) не
     * потрібен: пінг серверного списку легкий, і 30 с для гравця виглядає як живе число.
     */
    private void startOnlinePolling() {
        if (onlineTimer == null) {
            onlineTimer = new javax.swing.Timer(10_000, e -> maybePollOnline(false));
            onlineTimer.start();
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowActivated(java.awt.event.WindowEvent e) {
                    maybePollOnline(true);
                }

                @Override
                public void windowDeiconified(java.awt.event.WindowEvent e) {
                    maybePollOnline(true);
                }
            });
        }
        pollOnline();
    }

    private static final long ONLINE_ACTIVE_MS = 30_000L;
    private static final long ONLINE_BACKGROUND_MS = 90_000L;
    private static final long ONLINE_REFOCUS_MS = 10_000L;

    private javax.swing.Timer onlineTimer;
    private long onlinePolledAt;
    private boolean onlinePolling;

    private void maybePollOnline(boolean refocus) {
        if (onlinePolling || !isShowing() || (getExtendedState() & ICONIFIED) != 0) return;
        long every = refocus ? ONLINE_REFOCUS_MS : isActive() ? ONLINE_ACTIVE_MS : ONLINE_BACKGROUND_MS;
        if (System.currentTimeMillis() - onlinePolledAt >= every) pollOnline();
    }

    private void pollOnline() {
        final java.util.Set<String> addresses = new java.util.LinkedHashSet<>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (!i.isBuiltIn() && i.getServerAddress() != null) addresses.add(i.getServerAddress());
            }
        }
        for (com.gummer.launcher.news.NewsFeed.Item n : news) {
            if (n.online != null) addresses.add(n.online);
        }
        if (addresses.isEmpty() || onlinePolling) return;
        onlinePolling = true;
        onlinePolledAt = System.currentTimeMillis();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                for (String a : addresses) {
                    com.gummer.launcher.server.ServerPing.Status s = com.gummer.launcher.server.ServerPing.query(a);
                    if (s != null) {
                        online.put(a, s);
                        offlineServers.remove(a);
                    } else {
                        online.remove(a);
                        offlineServers.add(a);
                    }
                }
                return null;
            }

            @Override
            protected void done() {
                onlinePolling = false;
                synchronized (launcher.getInstances()) {
                    for (Instance i : launcher.getInstances().getInstances()) {
                        com.gummer.launcher.server.ServerPing.Status s = i.getServerAddress() != null ? online.get(i.getServerAddress()) : null;
                        instancesModel.setOnlineLine(i.getName(), s != null ? String.valueOf(s.online) : null);
                    }
                }
                if (instancesModel.getRowCount() > 0) {
                    instancesModel.fireTableRowsUpdated(0, instancesModel.getRowCount() - 1);
                }
                instancesTable.repaint();
                refreshStatusRow();
                // набір карток міг змінитись (пак з hideIfInstalled встановили): тоді перебудувати, інакше лише цифри
                if (!visibleNews().equals(shownNews)) rebuildNews(); else refreshNewsOnline();
            }
        }.execute();
    }

    /** Мітки онлайну на картках новин: оновлюються на місці, без перебудови карток (інакше блимала б картинка). */
    private final java.util.List<Object[]> newsOnlineLabels = new java.util.ArrayList<>();

    private void refreshNewsOnline() {
        for (Object[] o : newsOnlineLabels) {
            JLabel l = (JLabel) o[0];
            com.gummer.launcher.server.ServerPing.Status st = online.get((String) o[1]);
            String text = st != null ? "● " + tr("launcher.onlineLine", st.online) : "";
            if (!text.equals(l.getText())) {
                l.setText(text);
                l.revalidate();
                l.repaint();
            }
        }
    }

    // ------------------------------------------------------------------ 1.32: картки новин і реклами

    private void loadNews() {
        new SwingWorker<java.util.List<com.gummer.launcher.news.NewsFeed.Item>, Void>() {
            @Override
            protected java.util.List<com.gummer.launcher.news.NewsFeed.Item> doInBackground() {
                return com.gummer.launcher.news.NewsFeed.load(launcher);
            }

            @Override
            protected void done() {
                try {
                    news = get();
                } catch (Exception e) {
                    news = java.util.Collections.emptyList();
                }
                rebuildNews();
                pollOnline(); // онлайн для карток з полем online
            }
        }.execute();
    }

    /** Картки для поточної вкладки: не більше трьох, без реклами паку, який уже встановлено (hideIfInstalled). */
    private java.util.List<com.gummer.launcher.news.NewsFeed.Item> shownNews = java.util.Collections.emptyList();

    private java.util.List<com.gummer.launcher.news.NewsFeed.Item> visibleNews() {
        java.util.List<com.gummer.launcher.news.NewsFeed.Item> out = new java.util.ArrayList<>();
        for (com.gummer.launcher.news.NewsFeed.Item n : news) {
            if (out.size() >= 3) break;
            if (n.hideIfInstalled != null && isInstalled(n.hideIfInstalled)) continue;
            out.add(n);
        }
        return out;
    }

    private void rebuildNews() {
        newsRow.removeAll();
        newsOnlineLabels.clear();
        shownNews = visibleNews();
        for (com.gummer.launcher.news.NewsFeed.Item n : shownNews) {
            newsRow.add(createNewsCard(n), "w 280!, h 120!");
        }
        newsRow.revalidate();
        newsRow.repaint();
    }

    private boolean isInstalled(String packName) {
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (i.getName().equalsIgnoreCase(packName) && i.isLocal() && i.isInstalled()) return true;
            }
        }
        return false;
    }

    private JComponent createNewsCard(final com.gummer.launcher.news.NewsFeed.Item n) {
        final JPanel card = new JPanel(Mig.of("insets 0, gap 0", "[110!][grow,fill]", "[grow,fill]")) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                com.gummer.launcher.look.Edge.pill(g2, 0, 0, getWidth(), getHeight(), Ui.RADIUS * 2, Ui.alpha(Ui.SURFACE, 240), Ui.LINE); // 20.11.2026: по фізичних пікселях
                g2.dispose();
                super.paintComponent(g);
            }
        };
        card.setOpaque(false);

        final CoverImage picture = new CoverImage();
        card.add(picture, "grow");
        if (n.image != null) {
            new SwingWorker<java.awt.image.BufferedImage, Void>() {
                @Override
                protected java.awt.image.BufferedImage doInBackground() {
                    return com.gummer.launcher.news.NewsFeed.image(n.image);
                }

                @Override
                protected void done() {
                    try {
                        java.awt.image.BufferedImage i = get();
                        if (i != null) picture.setImage(i);
                    } catch (Exception ignored) {
                    }
                }
            }.execute();
        }

        JPanel body = new JPanel(Mig.of("insets 10 12 10 12, wrap 1, gap 0 4, fillx", "[0:0:,grow,fill]", "[][0:0:,grow,top][]"));
        body.setOpaque(false);
        JLabel title = new JLabel(n.title);
        title.setToolTipText(n.title);
        title.setFont(Fonts.derive(title.getFont(), Font.BOLD, 14f));
        title.setForeground(Color.WHITE);
        body.add(title);
        JTextArea text = new JTextArea(n.text);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setEditable(false);
        text.setFocusable(false);
        text.setOpaque(false);
        text.setBorder(null);
        text.setForeground(new Color(215, 215, 215));
        text.setFont(text.getFont().deriveFont(12f));
        body.add(text, "growy, hmin 0"); // довгий текст обрізається, кнопка лишається видимою
        JPanel bottomRow = new JPanel(Mig.of("insets 0, gap 8", "[]push[]", "[]"));
        bottomRow.setOpaque(false);
        com.gummer.launcher.server.ServerPing.Status st = n.online != null ? online.get(n.online) : null;
        JLabel onlineText = new JLabel(st != null ? "● " + tr("launcher.onlineLine", st.online) : "");
        onlineText.setForeground(Ui.ONLINE);
        onlineText.setFont(Fonts.derive(onlineText.getFont(), Font.BOLD, 12f));
        bottomRow.add(onlineText);
        if (n.online != null) newsOnlineLabels.add(new Object[]{onlineText, n.online});
        if (n.button != null && n.action != null) {
            JButton go = new JButton(n.button);
            go.setFocusable(false);
            go.putClientProperty("FlatLaf.style", "background: #292C33; foreground: #F2F3F5; hoverBackground: #34373E; font: bold; arc: 8; borderWidth: 0; focusWidth: 0");
            go.addActionListener(e -> runNewsAction(n.action));
            bottomRow.add(go);
        }
        body.add(bottomRow);
        card.add(body, "grow");
        if (n.action != null) {
            card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            card.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    runNewsAction(n.action);
                }
            });
        }
        return card;
    }

    /** Дія картки: pack:&lt;назва&gt; (вибрати пак), tab:vanilla (група Vanilla), url:&lt;адреса&gt;. */
    private void runNewsAction(String action) {
        if (action == null) return;
        if (action.startsWith("url:")) {
            SwingHelper.openURL(action.substring(4), this);
        } else if (action.startsWith("tab:")) {
            // вкладок немає з 1.32 (три розділи в одному списку): tab:vanilla веде до групи Vanilla
            if ("vanilla".equals(action.substring(4))) {
                synchronized (launcher.getInstances()) {
                    for (Instance i : launcher.getInstances().getInstances()) {
                        if (i.isVanilla()) {
                            selectPack(i);
                            break;
                        }
                    }
                }
            }
        } else if (action.startsWith("pack:")) {
            String name = action.substring(5);
            Instance target = null;
            synchronized (launcher.getInstances()) {
                for (Instance i : launcher.getInstances().getInstances()) {
                    if (i.getName().equalsIgnoreCase(name)) target = i;
                }
            }
            if (target != null) {
                selectPack(target);
            }
        }
    }

    // ------------------------------------------------------------------ 1.32: дії для вікон помилок і вильотів

    /** 29.12.2026: хрестик посеред завантаження спершу питає. */
    @Override
    protected void processWindowEvent(java.awt.event.WindowEvent e) {
        if (e.getID() == java.awt.event.WindowEvent.WINDOW_CLOSING && !Fetch.mayClose(this)) return;
        super.processWindowEvent(e);
    }

    private void registerUiHooks() {
        LaunchBar.target(this, instancesTable, instancesModel, launchButton, this::getSelectedInstance); // 22.12.2026: смужка «ЗАПУСК» у панелі спільноти
        com.gummer.launcher.ui.UiHooks.support = supportService == null ? null
                : (owner, topic, text, crashed) -> com.gummer.launcher.dialog.SupportDialog.showPrefilled(
                        owner != null ? owner : LauncherFrameFlat2.this, supportService, this::getSelectedInstance, topic, text, crashed);
        com.gummer.launcher.ui.UiHooks.instanceSettings = (owner, instance) -> InstanceSettingsDialogFlat.open(LauncherFrameFlat2.this, instance);
        com.gummer.launcher.ui.UiHooks.reinstall = (owner, instance) -> confirmHardUpdate(instance);
        com.gummer.launcher.ui.UiHooks.openMods = (owner, instance) -> openManage(instance, InstanceManageDialog.MODS);
        com.gummer.launcher.ui.UiHooks.openManage = (owner, instance) -> openManage(instance, InstanceManageDialog.GENERAL);
        com.gummer.launcher.ui.UiHooks.openHelper = (owner, instance) -> openHelper(instance); // 01.12.2026: «Помічник»
        // 01.12.2026: «Запуск» збірки з тим, що помічник лагодить сам: спершу «Помічник» (лише значки, без перечитування
        // списку збірок посеред запуску)
        com.gummer.launcher.ui.UiHooks.launchHelper = (owner, instance) -> BuildHelperDialog.ask(owner != null ? owner : this,
                launcher, instance, () -> com.gummer.launcher.manage.BuildDoctor.Badges.refresh(launcher, this::badgesChanged));
        // 26.11.2026: галочка «Гра з другом» у вікні вибору акаунта перед запуском (без переходу на іншу збірку)
        com.gummer.launcher.ui.UiHooks.showInstance = this::refreshInstancesQuietly; // 28.11.2026
        com.gummer.launcher.ui.UiHooks.selectInstance = this::openFromHome; // 22.12.2026: клік по збірці на «Головній»
        com.gummer.launcher.ui.UiHooks.openCatalog = this::openCatalog; // 25.12.2026: «Додати у гру» на «Головній»
        com.gummer.launcher.ui.UiHooks.importBuilds = this::importOther;
        com.gummer.launcher.ui.UiHooks.findMods = (owner, instance) -> openManage(instance, InstanceManageDialog.FIND_MODS);
        com.gummer.launcher.ui.UiHooks.installNew = (name, then) -> { // 25.12.2026: майстер «Нова збірка»
            Instance added = showNewBuild(name);
            if (added != null) InstanceManageDialog.installOnly(this, launcher, added, () -> {
                afterCatalogInstall(name);
                then.run();
            });
        };
        com.gummer.launcher.ui.UiHooks.openSkins = () -> {
            if (accountChip != null) ServerAccountDialog.showFor(this, launcher, supportService, this::getSelectedInstance, () -> accountChip.refresh(), true);
        };
        com.gummer.launcher.ui.UiHooks.launchInstance = this::launchFor; // 29.11.2026: «Приєднатись до друга»
        com.gummer.launcher.ui.UiHooks.openProject = this::openProject; // 27.12.2026: збірка зі сторінки гравця, мод з повідомлення
        HostGuest.install(this, launcher); // 26.12.2026: запрошення на сервер ГК хоста
        // 29.11.2026: клік по сповіщенню про друзів відкриває «Акаунт ГК» (лише коли вікно лаунчера видно, не посеред гри)
        // 29.11.2026: вікно «Акаунт ГК» будується наперед, через 2,5 с після появи головного (перше відкриття без
        // секунди порожнечі)
        final long shownAt = System.currentTimeMillis();
        javax.swing.Timer prebuildAccount = new javax.swing.Timer(500, e -> {
            // 18.12.2026: лише в паузі миші (як налаштування), інакше завмирання потрапляло на перше відкриття спільноти
            if (com.gummer.launcher.look.PackPrewarm.idleMs() < 1500 && System.currentTimeMillis() - shownAt < 60_000) return;
            ((javax.swing.Timer) e.getSource()).stop();
            if (isDisplayable() && accountChip != null) {
                ServerAccountDialog.prebuild(this, launcher, supportService, this::getSelectedInstance, () -> accountChip.refresh());
            }
        });
        com.gummer.launcher.FancyLauncher.accountWarm = () -> { // 29.12.2026: ще під заставкою, таймер запасний
            if (isDisplayable() && accountChip != null) {
                ServerAccountDialog.prebuild(this, launcher, supportService, this::getSelectedInstance, () -> accountChip.refresh());
            }
        };
        prebuildAccount.setInitialDelay(2500);
        prebuildAccount.start();
        com.gummer.launcher.ui.UiHooks.openAccount = () -> {
            // 21.12.2026 (гаммер: «всередині оверлею неможливо відкрити ні пп, ні список друзів ні свою аватарку»): під час гри головне
            // вікно сховане, тоді акаунт, листи і друзі відкриваються поверх гри, у вікні оверлею (GameOverlay.owner)
            if ((isShowing() || GameOverlay.showing()) && accountChip != null) ServerAccountDialog.showFor(this, launcher, supportService, this::getSelectedInstance, () -> accountChip.refresh());
        };
        // 21.12.2026 (#550): після входу через Microsoft у «Запуск» пропозиція ввійти цією ліцензією в Акаунт ГК
        com.gummer.launcher.ui.UiHooks.afterMicrosoft = s -> {
            if (isShowing() && accountChip != null) ServerAccountDialog.offerMicrosoft(this, launcher, supportService, this::getSelectedInstance, () -> accountChip.refresh(), s);
        };
        com.gummer.launcher.ui.UiHooks.buildQuiz = (owner, instance) -> NewBuildQuiz.ask(owner, launcher, instance); // 28.11.2026
        com.gummer.launcher.ui.UiHooks.newPassword = (owner, nick) -> NewPasswordDialog.openFromGame(owner != null ? owner : this, launcher, nick); // 30.11.2026
        com.gummer.launcher.ui.UiHooks.friendPlay = (owner, instance) -> FriendPlayDialog.open(owner, launcher, instance,
                () -> openManage(instance, InstanceManageDialog.IMPEX), null);
        com.gummer.launcher.ui.UiHooks.openWorlds = (owner, instance) -> openManage(instance, InstanceManageDialog.WORLDS);
        com.gummer.launcher.ui.UiHooks.openPerf = (owner, instance) -> openManage(instance, InstanceManageDialog.PERF);
        com.gummer.launcher.ui.UiHooks.managePage = this::openManage; // 29.12.2026: пошук і посилання в чаті
        com.gummer.launcher.ui.UiHooks.importPack = this::importMrpack; // 29.12.2026: збірку перетягнули у вікно
        com.gummer.launcher.ui.UiHooks.openSettings = page -> {
            ConfigurationDialogFlat.openAt = page;
            showOptions();
        };
        // 14.12.2026 (тікет #413): вікно вильоту зняло «Одразу на сервер»
        com.gummer.launcher.ui.UiHooks.quickJoinChanged = () -> quickJoinBox.setSelected(
                com.gummer.launcher.prefs.LauncherPrefs.getBoolean(com.gummer.launcher.prefs.LauncherPrefs.QUICK_JOIN, true));
        com.gummer.launcher.ui.UiHooks.rollback = (owner, instance) -> {
            ManageFollow.close();
            MrpackUpdateFlow.rollback(LauncherFrameFlat2.this, launcher, instance, null);
        };
        com.gummer.launcher.crash.CrashDialog.driversHelpUrl = launcher.getProperties().getProperty("driversHelpUrl");
    }

    /** Картинка картки новин: обрізка «cover» по центру, закруглений лівий край. */
    private static final class CoverImage extends JComponent {
        private java.awt.image.BufferedImage img;

        void setImage(java.awt.image.BufferedImage i) {
            img = i;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.clip(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth() + 16, getHeight(), 16, 16));
            if (img == null) {
                g2.setColor(new Color(40, 90, 35, 200));
                g2.fillRect(0, 0, getWidth(), getHeight());
            } else {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                double sc = Math.max(getWidth() / (double) img.getWidth(), getHeight() / (double) img.getHeight());
                int w = (int) Math.ceil(img.getWidth() * sc), h = (int) Math.ceil(img.getHeight() * sc);
                g2.drawImage(img, (getWidth() - w) / 2, (getHeight() - h) / 2, w, h, null);
            }
            g2.dispose();
        }
    }

    /** Куди веде кнопка Discord (за замовчуванням - з налаштувань лаунчера; FlatLauncherFrame2 підставляє адресу вибраної збірки). */
    protected String discordUrl() {
        return launcher.getConfig().getDiscordUrl();
    }

    /** Куди веде кнопка "Новини та чат" (Telegram); як discordUrl. */
    protected String telegramUrl() {
        return launcher.getConfig().getTelegramUrl();
    }

    private final java.util.Map<String, java.awt.image.BufferedImage> buttonImages = new java.util.HashMap<>();

    /**
     * Картинки кнопок Telegram/Discord для вибраної збірки: {@code ui/button/telegram_<мова>_<назва збірки>.png} (і discord_...), якщо є, інакше стандартні
     * (на кнопці намальовано назву каналу, тож для збірки зі своїм каналом потрібна своя картинка).
     */
    protected void showPackButtons(String packKey) {
        // редизайн 2: на кнопках Telegram і Discord лише знак сервісу, без назви каналу, тож своєї картинки для збірки
        // не треба; адреса збірки (telegram.url, discord.url) і далі береться при натисканні
    }

    /** Куди веде кнопка "Вікі та FAQ" (за замовчуванням - з налаштувань лаунчера; FlatLauncherFrame2 підставляє вікі вибраної збірки). */
    protected String wikiUrl() {
        // 22.11.2026 (власник: «кнопка FAQ в лаунчері має вести на https://gummercraft.fun/launcher, а не на faq гк»):
        // сторінка лаунчера мовою інтерфейсу (link.launcherPage); вікі збірки (StalDayZ) як і раніше підставляє FlatLauncherFrame
        return com.skcraft.launcher.util.SharedLocale.tr("link.launcherPage");
    }

    protected JPanel createContainerPanel() {
        return new JPanel();
    }

    /**
     * Return the news panel.
     *
     * @return the news panel
     */
    protected WebpagePanel createNewsPanel() {
        return WebpagePanel.forURL(launcher.getNewsURL(), false);
    }

    /**
     * Popup the menu for the instances.
     *
     * @param component the component
     * @param x mouse X
     * @param y mouse Y
     * @param selected the selected instance, possibly null
     */
    /** 26.11.2026: «Гра з другом» зробила копію ванільної збірки на Fabric: вибрати її. */
    // ------------------------------------------------------------------ 26.11.2026: реклама «Гри з другом»

    /** Наклейка «Грати з другом!» (FriendPromo), видно лише на збірках, де помічник працює. */
    private FriendPromo.Sticker friendSticker;

    /** Помічник «Гра з другом» для збірки (наклейка, іконка на плитці «Робочого столу»). */
    private void openFriend(Instance i) {
        if (i == null || Fetch.refuse(i)) return;
        ManageFollow.close();
        FriendPlayDialog.open(this, launcher, i, () -> openManage(i, InstanceManageDialog.IMPEX), this::friendSwitch);
    }

    private void refreshFriendPromo() {
        Instance sel = getSelectedInstance();
        if (friendSticker != null) friendSticker.showFor(sel); // 21.12.2026: і попередження, якщо мода під версію немає
    }

    private void friendSwitch(String name) {
        launcher.getConfig().setLastInstance(name);
        com.skcraft.launcher.persistence.Persistence.commitAndForget(launcher.getConfig());
        loadInstances();
    }

    /** 17.11.2026: вікно «Керування збіркою» для збірки (кнопка «Збірка» біля «Грати» і меню збірки). */
    /**
     * 14.12.2026: кнопка і пункт меню «Моди». У «Vanilla (Rust)» каталог Horizon, в інших збірках окреме вікно «Моди».
     * На рядку «Додати +» (шаблон, ще не встановлено) спершу вибір встановленої збірки цього типу або нова (CatalogInstall.openMods).
     */
    private void openModsWindow(Instance sel) {
        if (sel == null || InstanceTableModel.isBrowser(sel) || !InstanceManageDialog.hasModsWindow(sel) || Fetch.refuse(sel)) return;
        boolean catalog = !instancesModel.isInstalledOnly() && (instancesModel.isFreshInstall(sel) || !(sel.isLocal() && sel.isInstalled()))
                || !(sel.isLocal() && sel.isInstalled());
        CatalogInstall.openMods(this, launcher, sel, catalog, target -> {
            openModsPage(target, InstanceManageDialog.MODS_WINDOW);
        }, () -> CatalogInstall.install(this, launcher, sel, this::showNewBuild, this::afterCatalogInstall, false)); // 18.12.2026: «нову» вже обрано
    }

    /** 19.12.2026: вікно «Моди» збірки на вкладці page; клік по іншій збірці відкриває його для неї (ManageFollow). */
    private void openModsPage(Instance target, int page) {
        if (target.isHorizon()) ManageFollow.openHorizon(this, instancesTable, instancesTable, launcher, target, page, this::openModsPage);
        else openManage(target, page);
    }

    private void openManage(Instance instance, int page) {
        if (InstanceTableModel.isBrowser(instance)) return;
        if (instance == null) return;
        if (Fetch.refuse(instance)) return;
        CoachMark.manageSeen(launcher, manageButton);
        InstanceManageDialog.Host host = new InstanceManageDialog.Host() {
            @Override
            public void instanceChanged() {
                refreshInstancesQuietly();
                com.gummer.launcher.manage.BuildDoctor.Badges.recheck(launcher, instance, LauncherFrameFlat2.this::badgesChanged);
            }

            @Override
            public void copyCreated(String name) {
                // 23.12.2026: список відновлював вибір із пам'яті вкладки, і замість нової копії лишалась вибраною стара збірка
                afterCatalogInstall(name);
                refreshInstancesQuietly();
            }

            @Override
            public void deleteInstance(Instance i) {
                confirmDelete(i);
            }

            @Override
            public void playWorld(Instance i, String world) {
                LauncherFrameFlat2.this.playWorld(i, world);
            }

            @Override
            public void buildUpdated(Instance i) {
                InstanceManageDialog.installOnly(LauncherFrameFlat2.this, launcher, i, LauncherFrameFlat2.this::refreshInstancesQuietly);
            }

            @Override
            public boolean openModPage(com.gummer.launcher.manage.ModrinthBrowse.Hit hit, boolean curse) {
                return LauncherFrameFlat2.this.openModPage(hit, curse);
            }

            @Override
            public boolean openMaps(Instance i) {
                return LauncherFrameFlat2.this.openMaps(i);
            }

            @Override
            public Icon iconOf(Instance i) {
                return instancesModel.iconOf(i);
            }

            @Override
            public void artChanged() {
                refreshInstancesQuietly();
                packArtChanged();
            }
        };
        // 16.12.2026 (гаммер: клік по іншій збірці відкриває той самий розділ «Керування» для неї): немодальне, з заслонкою
        // 19.12.2026 ~23:55 (гаммер: «таке саме ... зроби з вікном "Моди"»): і вікно «Моди» теж
        ManageFollow.open(this, instancesTable, instancesTable, launcher, instance, page, host,
                InstanceManageDialog.isModsWindow(page) ? this::openModsPage : this::openManage);
    }

    /** 17.11.2026: своя іконка чи фон копії змінились (InstanceArt); FlatLauncherFrame* перемальовує фон. */
    protected void packArtChanged() {
    }

    private void popupInstanceMenu(Component component, int x, int y, final Instance selected) {
        if (InstanceTableModel.isBrowser(selected)) return;
        JPopupMenu popup = new JPopupMenu();
        JMenuItem menuItem;


        if (selected != null) {
            menuItem = new JMenuItem(!selected.isLocal() ? trFor(selected, "instance.install") : trFor(selected, "instance.launch"), !selected.isLocal() ? downloadIcon : gamepadIcon);
            menuItem.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    launchFor(selected); // 25.11.2026: з робочого столу меню відкривається для невибраної збірки
                }
            });
            popup.add(menuItem);

            // 17.11.2026: вікно «Керування збіркою» (назва, копія, моди, ресурспаки, світи, скріншоти)
            if (InstanceManageDialog.needsInstall(selected)) {
                // 17.11.2026: встановити чи оновити без запуску гри
                menuItem = new JMenuItem(tr(selected.isInstalled() ? "manage.install.menuUpdate" : "manage.install.menu"), widgetIcon);
                menuItem.addActionListener(e -> InstanceManageDialog.installOnly(this, launcher, selected, this::refreshInstancesQuietly));
                popup.add(menuItem);
            }
            menuItem = new JMenuItem(tr("manage.menu"), widgetIcon);
            menuItem.addActionListener(e -> openManage(selected, InstanceManageDialog.GENERAL));
            popup.add(menuItem);
            // 01.12.2026 (власник: «і пкм по збірці»): «Помічник» збірки
            if (com.gummer.launcher.manage.BuildDoctor.supported(selected)) {
                int problems = com.gummer.launcher.manage.BuildDoctor.Badges.of(selected);
                menuItem = new JMenuItem(problems > 0 ? tr("helper.menuProblems", problems) : tr("helper.menu"), widgetIcon);
                menuItem.addActionListener(e -> openHelper(selected));
                popup.add(menuItem);
            }
            // 14.12.2026 (гаммер: кнопка «Моди» для «Vanilla (Rust)»): у Класиці і Бібліотеці слота немає, тут пункт меню
            // 14.12.2026 (гаммер: «аналогічну кнопку та вікно і в модпаках інших лоадерів»): і окреме вікно «Моди» інших збірок
            if (InstanceManageDialog.hasModsWindow(selected) && !com.skcraft.launcher.swing.InstanceTableModel.isBrowser(selected)) {
                menuItem = new JMenuItem(tr("hmods.button"), widgetIcon);
                menuItem.addActionListener(e -> openModsWindow(selected));
                popup.add(menuItem);
            }
            // 17.11.2026 (власник: «пкм -> дублювати (зробити копію прямо там, швидко). Але не для сталдейзу»)
            if (InstanceManageDialog.canQuickCopy(selected)) {
                menuItem = new JMenuItem(tr("manage.copy.quick"), widgetIcon);
                menuItem.addActionListener(e -> InstanceManageDialog.quickCopy(this, launcher, selected, this::showNewBuild));
                popup.add(menuItem);
            }
            // 17.11.2026 (власник: «"Продовжити останній світ" - ок, го»): одразу в останній зіграний світ (1.20+)
            final java.io.File lastWorld = com.gummer.launcher.manage.Worlds.canQuickPlay(selected)
                    ? com.gummer.launcher.manage.Worlds.last(selected) : null;
            if (lastWorld != null) {
                menuItem = new JMenuItem(tr("launcher.continueWorld", lastWorld.getName()), widgetIcon);
                menuItem.addActionListener(e -> playWorld(selected, lastWorld.getName()));
                popup.add(menuItem);
            }
            // 17.11.2026: у StalDayZ розділу «Моди» немає (набір модів лише наш)
            // 16.12.2026 (гаммер: пункти «губляться між купою можливостей»): «Моди...» лише там, де немає окремого вікна «Моди»
            if (!selected.isVanilla() && !com.gummer.launcher.manage.InstanceMods.packModsLocked(selected)
                    && !(InstanceManageDialog.hasModsWindow(selected) && !com.skcraft.launcher.swing.InstanceTableModel.isBrowser(selected))) {
                menuItem = new JMenuItem(tr("manage.menuMods"), widgetIcon);
                menuItem.addActionListener(e -> openManage(selected, InstanceManageDialog.MODS));
                popup.add(menuItem);
            }
            // 26.11.2026 (власник: «автоматизована гра з другом»): помічник ставить і сам налаштовує мод для гри
            // поруч (LAN) чи через інтернет; у збірках GummerCraft і StalDayZ його немає
            if (com.gummer.launcher.manage.FriendPlay.availability(selected) != com.gummer.launcher.manage.FriendPlay.Availability.LOCKED) {
                menuItem = new JMenuItem(tr("friend.menu"), widgetIcon);
                menuItem.addActionListener(e -> FriendPlayDialog.open(this, launcher, selected,
                        () -> openManage(selected, InstanceManageDialog.IMPEX), this::friendSwitch));
                popup.add(menuItem);
                HubPublish.lobbyMenu(this, popup, selected, widgetIcon); // 22.12.2026: «Створити лоббі»
                ServerMakeDialog.menu(this, launcher, popup, selected, widgetIcon); // 24.12.2026: «Зробити сервер зі збірки»
            }

            if (selected.isLoaderPack()) {
                // 1.33: версія завантажувача (закріплена в fabric-loader.txt, forge-loader.txt, neoforge-loader.txt)
                // і тека модів гравця
                menuItem = new JMenuItem(tr("loader.menu", selected.isFabric() ? "Fabric Loader"
                        : selected.isQuilt() ? "Quilt Loader" : com.gummer.launcher.forge.ForgeVersions.kindOf(selected).title), javaIcon);
                menuItem.addActionListener(e -> chooseLoader(selected));
                popup.add(menuItem);
            }
            if (selected.isLocal()) {
                JMenu care = BuildMenu.care();
                if (!selected.isUpdatePending()) {
                    // hide 'soft-force-update' option
                    // menuItem = new JMenuItem(SharedLocale.tr("instance.forceUpdate"), forceUpdateIcon);
                    // menuItem.addActionListener(new ActionListener() {
                    //     @Override
                    //     public void actionPerformed(ActionEvent e) {
                    //         selected.setUpdatePending(true);
                    //         launch();
                    //         instancesModel.update();
                    //     }
                    // });
                    menuItem = new JMenuItem(SharedLocale.tr("instance.forceUpdate"), refreshIcon);
                    menuItem.addActionListener(new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            // 19.12.2026 (тест 156): модпак питає сайт про нову версію і пропонує оновитись, як у «Бібліотеці»
                            if (selected.isMrpack()) MrpackUpdateFlow.checkNow(LauncherFrameFlat2.this, launcher, selected, LauncherFrameFlat2.this::badgesChanged, LauncherFrameFlat2.this::refreshInstancesQuietly);
                            // 20.12.2026 (гаммер: «перевірити оновлення - воно перевіряє і зникає, навіть не пише нічого»): звичайна
                            // збірка питає сайти про свої моди і завжди відповідає (MrpackUpdateFlow.checkMods)
                            else MrpackUpdateFlow.checkMods(LauncherFrameFlat2.this, launcher, selected, LauncherFrameFlat2.this::badgesChanged,
                                    i -> openModsPage(i, InstanceManageDialog.MODS_WINDOW));
                        }
                    });
                    care.add(menuItem);
                }

                menuItem = new JMenuItem(SharedLocale.tr("instance.openSettings"), javaIcon);
                menuItem.addActionListener(e -> {
                    InstanceSettingsDialogFlat.open(this, selected);
                });
                popup.add(menuItem);

                // 16.12.2026 (гаммер: «нотатка, сховати збірку і "у папку" просто губляться ... їм окремий розділ»)
                if (instancesModel.isInstalledOnly()) FolderMenu.addDeskGroup(popup, this, selected, folderIcon, widgetIcon, this::foldersChanged);

                popup.addSeparator();

                popup.add(BuildMenu.folders(this, selected));
                if (!selected.isMrpack() && !selected.isCopy()) { // Modrinth і копії: перевстановлення стерло б моди гравця
                    menuItem = new JMenuItem(trFor(selected, "instance.hardForceUpdate"), reinstallIcon);
                    menuItem.addActionListener(new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            confirmHardUpdate(selected);
                        }
                    });
                    care.add(menuItem);
                }

                menuItem = new JMenuItem(trFor(selected, "instance.deleteFiles"), trashIcon);
                menuItem.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        confirmDelete(selected);
                    }
                });
                care.add(menuItem);
                popup.add(care);
            }

        }

        // 1.33: імпорт збірки з Modrinth (.mrpack)
        if (com.gummer.launcher.modrinth.MrpackPacks.ENABLED) {
            // 20.11.2026: роздільник лише під пунктами збірки; клік по порожньому місцю давав порожню смужку зверху
            int own = popup.getComponentCount();
            // 17.12.2026 (тест 1.46, гаммер: «ПКМ по збірці - і біля імпорту додати кнопку "експортувати" з
            // налаштуваннями експорту»): вкладка «Імпорт/Експорт» вікна збірки, там кому і що класти у файл
            if (selected != null && selected.isLocal() && !InstanceTableModel.isBrowser(selected)
                    && com.gummer.launcher.modrinth.MrpackExport.canExport(selected)) {
                menuItem = new JMenuItem(tr("mrpack.exportMenu"), downloadIcon);
                menuItem.addActionListener(e -> openManage(selected, InstanceManageDialog.IMPEX));
                popup.add(menuItem);
            }
            HubPublish.menu(this, popup, selected, downloadIcon); // 22.12.2026: «Поділитися зі спільнотою»
            BuildMenu.separate(popup, own);
            // 29.12.2026: це не про обрану збірку, тож лише в меню порожнього місця (і в пошуку Ctrl+K)
            if (selected == null) {
                // 27.12.2026: посилання «Гра з другом» для всіх (те саме вікно приймає і запрошення на сервер ГК хоста)
                menuItem = new JMenuItem(tr("playLink.menu"), downloadIcon);
                menuItem.addActionListener(e -> HostGuest.paste(this, launcher));
                popup.add(menuItem);
                menuItem = new JMenuItem(tr("mrpack.importMenu"), downloadIcon);
                menuItem.addActionListener(e -> importMrpack());
                popup.add(menuItem);
                // 19.11.2026: збірки з Prism, CurseForge, ATLauncher, Modrinth App, офіційного лаунчера, TLauncher
                menuItem = new JMenuItem(tr("import.menu"), downloadIcon);
                menuItem.addActionListener(e -> importOther());
                popup.add(menuItem);
            }
        }

        ManageFollow.guard(popup);
        popup.show(component, x, y);
    }

    /** 1.33: вибрати .mrpack, імпортувати (моди качаються одразу), оновити список і вибрати нову збірку. */
    /** 19.11.2026: імпорт збірок з інших лаунчерів (ImportOtherDialog), потім показати останню імпортовану. */
    private void importOther() {
        ImportOtherDialog.show(this, launcher, name -> {
            if (name == null) {
                loadInstances();
                return;
            }
            // 19.11.2026: як модпак Modrinth: збірка вибирається, одразу ставляться гра і завантажувач, і список
            // перемикається на «Встановлені», де вона тепер є
            Instance added = showNewBuild(name);
            if (added != null) InstanceManageDialog.installOnly(this, launcher, added, () -> {
                refreshInstancesQuietly();
                if (Fetch.quiet()) return;
                // 17.12.2026 (тест 1.46, гаммер: після імпорту «на мілісекунду показує бекграунд збірки, з якої я заходив
                // в додати»): «Встановлені» відкриваються одразу на новій збірці, а не на запам'ятаній попередній
                launcher.getConfig().setLastInstanceInstalled(name);
                if (listSwitchRef != null) listSwitchRef.setInstalledOnly(true);
                SwingUtilities.invokeLater(() -> reselect(name));
            });
        });
    }

    private void importMrpack() {
        final File file = new com.gummer.launcher.swing.NativeFileDialog(this).title(tr("mrpack.chooseTitle"))
                .filter("Modrinth, CurseForge (.mrpack, .zip)", "mrpack", "zip").openFile();
        if (file != null) FriendInvite.trusted(this, launcher, file, f -> importMrpack(f));
    }

    /** Моди збірки на місці: далі гра і завантажувач, потім показати її. */
    private void installImported(String name) {
        Instance added = showNewBuild(name);
        if (added != null) InstanceManageDialog.installOnly(this, launcher, added, () -> afterCatalogInstall(name));
    }

    private void importMrpack(final File file) {
        final com.gummer.launcher.modrinth.MrpackPacks importer = new com.gummer.launcher.modrinth.MrpackPacks();
        final Fetch.Mark mark = Fetch.mark();
        final ObservableFuture<String> future = Fetch.start(this, launcher, file.getName(), null, true, () -> importer.importFile(launcher, file),
                importer, tr("mrpack.progressTitle"), tr("mrpack.progressText", file.getName()));
        future.addListener(() -> Fetch.then(mark, () -> {
            try {
                String name = future.get();
                if (name != null) installImported(name); // 29.12.2026: гра теж одразу, як у модпака з каталогу
                refreshInstancesQuietly();
            } catch (Exception e) {
                Fetch.errors(this, future, file.getName());
            }
        }), SwingExecutor.INSTANCE);
    }

    private void confirmDelete(Instance instance) {
        if (Fetch.refuse(instance)) return;
        if (!SwingHelper.confirmDialog(this,
                trFor(instance, "instance.confirmDelete", instance.getTitle()) + com.gummer.launcher.manage.DeletedWorlds.line(instance), SharedLocale.tr("confirmTitle"))) {
            return;
        }

        ManageFollow.close();
        ObservableFuture<Instance> future = launcher.getInstanceTasks().delete(this, instance);

        // update the list of instances after updating
        future.addListener(new Runnable() {
            @Override
            public void run() {
                loadInstances();
                try {
                    future.get();
                } catch (Exception e) {
                    return; // 28.12.2026: не видалено, вікно з причиною вже показано
                }
                showNotification(
                    LauncherFrameFlat2.rootFrame,
                    LauncherFrameFlat2.class,
                    Notification.Type.SUCCESS,
                    SharedLocale.tr("notification.popup.modpack.deleted")
                );
            }
        }, SwingExecutor.INSTANCE);
    }

    private void confirmHardUpdate(Instance instance) {
        if (Fetch.refuse(instance)) return;
        if (!SwingHelper.confirmDialog(this, trFor(instance, "instance.confirmHardUpdate"), SharedLocale.tr("confirmTitle"))) {
            return;
        }

        ManageFollow.close();
        ObservableFuture<Instance> future = launcher.getInstanceTasks().hardUpdate(this, instance);

        // Update the list of instances after updating
        future.addListener(new Runnable() {
            @Override
            public void run() {
                launch();
                instancesModel.update();
            }
        }, SwingExecutor.INSTANCE);
    }

    private void loadInstances() {
        ObservableFuture<InstanceList> future = launcher.getInstanceTasks().reloadInstances(this);

        future.addListener(new Runnable() {
            @Override
            public void run() {
                instancesReady();
            }
        }, SwingExecutor.INSTANCE);

        ProgressDialog.showProgress(this, future, SharedLocale.tr("launcher.checkingTitle"), SharedLocale.tr("launcher.checkingStatus"));
        SwingHelper.addErrorDialogCallback(this, future);
    }

    /** Список збірок готовий (після завантаження або одразу при перемиканні вигляду): показати і вибрати. */
    private void instancesReady() {
        instancesLoadedOnce = true;
        instancesModel.update();
        if (instancesTable.getRowCount() > 0) {
            selectRememberedInstance();
        }
        refreshListLayout();
        requestFocus();
        startOnlinePolling();
        loadNews();
        com.gummer.launcher.manage.UpdateBadges.refresh(launcher, this::badgesChanged);
        com.gummer.launcher.manage.BuildDoctor.Badges.refresh(launcher, this::badgesChanged); // 01.12.2026: «Проблем: N»
        FirstRun.ready(launcher); // 25.12.2026
        // 26.11.2026: значок «готово до гри з другом» (FriendReady рахує у фоні)
        com.gummer.launcher.manage.FriendReady.setChanged(() -> {
            badgesChanged();
            if (desktopPage != null) desktopPage.repaint();
        });
    }

    /** Швидкий перший показ: список збірок лише з кешів на диску (мілісекунди, без мережі). false - кешу немає. */
    private boolean loadInstancesFromCache() {
        try {
            launcher.getInstances().createEnumerator(true).call();
            return launcher.getInstances().size() > 0;
        } catch (Exception e) {
            log.log(java.util.logging.Level.INFO, "No cached instance list yet, loading from the network", e);
            return false;
        }
    }

    /** Справжній список з мережі у фоні, без діалогу; вибрана збірка лишається вибраною (одна подія EDT, без мигання). */
    private void refreshInstancesQuietly() {
        refreshInstancesQuietly(null);
    }

    /** @param select після перечитування вибрати цю збірку (28.11.2026: нова збірка з опитувальника ванілі), або null */
    private void refreshInstancesQuietly(String select) {
        com.skcraft.launcher.InstanceList.Enumerator loader = launcher.getInstances().createEnumerator();
        ObservableFuture<InstanceList> future = new ObservableFuture<InstanceList>(launcher.getExecutor().submit(loader), loader);
        future.addListener(() -> {
            ManageFollow.reread(launcher);
            Instance current = getSelectedInstance();
            String keep = select != null ? select : current != null ? current.getName() : null;
        instancesLoadedOnce = true;
        // ті самі рядки: без повного оновлення таблиці (воно скидає вибір, і список «блимав»), лише нові дані версій
        if (instancesModel.updateKeepingRows() && select == null) {
            refreshVersionBox();
            refreshStatusRow();
        } else if (instancesTable.getRowCount() > 0) {
            reselect(keep);
        }
        refreshListLayout();
        }, SwingExecutor.INSTANCE);
    }


    // ---------------------------------------------------------------- 17.11.2026: «Усі / Встановлені» і сторінка Modrinth
    /** Головна область: «main» (як завжди) або «modrinth» (сторінка модпаків, коли зліва вибрано рядок Modrinth). */
    private final CardLayout mainCards = new CardLayout();
    private final JPanel mainHolder = new JPanel(mainCards);
    private ModrinthPage modrinthPage;
    /** 1.40.0: сторінка модпаків CurseForge (рядок «CurseForge» під Modrinth). */
    private ModrinthPage curseforgePage;

    private com.gummer.launcher.look.ListModeSwitch listSwitchRef;
    /** 20.11.2026: ще не вирішено, чи лишити «Встановлені» на старті (див. selectRememberedInstance). */
    private boolean startupTab = true;

    /** Перемикач над списком збірок: «Усі» або «Встановлені» (запам'ятовується в config.json). */
    private JComponent createListSwitch() {
        return listSwitchRef = new com.gummer.launcher.look.ListModeSwitch(tr("launcher.listAll"), tr("launcher.listInstalled"),
                launcher.getConfig().isInstalledOnly(), this::setInstalledOnly);
    }

    private JPanel wrapMain(JComponent main) {
        mainHolder.setOpaque(false);
        mainHolder.add(main, "main");
        mainHolder.add(new com.gummer.launcher.look.EmptyInstalled(() -> {
            if (listSwitchRef != null) listSwitchRef.setInstalledOnly(false);
        }, this::importOther), "empty");
        modrinthPage = new ModrinthPage(launcher, name -> {
            // 17.11.2026 (власник: «чому після скачки я його маю окремо знайти в списку і встановити?»): модпак скачано,
            // збірка вибирається і одразу ставляться гра і завантажувач, без ще одного натискання «Встановити»
            Instance added = showNewBuild(name);
            // 20.11.2026: після встановлення «Встановлені» на цій збірці, гра не запускається
            if (added != null) InstanceManageDialog.installOnly(this, launcher, added, () -> afterCatalogInstall(name));
        }, this::playBuild);
        mainHolder.add(modrinthPage, "modrinth");
        // 25.11.2026: сторінка «Робочий стіл» (рядок угорі «Встановлених»): усі збірки сіткою чи списком
        desktopPage = new DesktopPage(instancesModel, this::openFromDesktop, this::playFromDesktop,
                i -> openManage(i, InstanceManageDialog.GENERAL), // 26.11.2026: шестерня на плитці
                (i, c, x, y) -> popupInstanceMenu(c, x, y, i)); // 25.11.2026: правий клік як у списку зліва
        desktopPage.setFolders(this::foldersChanged);
        desktopPage.setFriend(this::openFriend); // 26.11.2026: іконка «дві людини» на плитці, як шестерня
        desktopPage.setBackgroundChanged(this::desktopBackgroundChanged); // 16.12.2026: фон столу на все вікно
        mainHolder.add(desktopPage, "desktop");
        curseforgePage = new ModrinthPage(launcher, true, name -> {
            // 17.11.2026 (власник: «чому після скачки я його маю окремо знайти в списку і встановити?»): модпак скачано,
            // збірка вибирається і одразу ставляться гра і завантажувач, без ще одного натискання «Встановити»
            Instance added = showNewBuild(name);
            // 20.11.2026: після встановлення «Встановлені» на цій збірці, гра не запускається
            if (added != null) InstanceManageDialog.installOnly(this, launcher, added, () -> afterCatalogInstall(name));
        }, this::playBuild);
        mainHolder.add(curseforgePage, "curseforge");
        // 20.12.2026: на одному сайті не знайшлось, а на другому є: кнопка над списком відкриває його там
        modrinthPage.setOpenOther((hit, kind) -> {
            curseforgePage.searchLike(modrinthPage);
            openModPage(hit, true);
        });
        curseforgePage.setOpenOther((hit, kind) -> {
            modrinthPage.searchLike(curseforgePage);
            openModPage(hit, false);
        });
        return mainHolder;
    }

    /**
     * 17.11.2026: нова збірка (модпак Modrinth, «Дублювати»): список перечитується лише з диска (мілісекунди, без мережі
     * і без вікна перевірки модпаків) і вибирається вона. null, якщо її не знайдено (тоді звичайне перечитування).
     */
    private Instance showNewBuild(String name) {
        if (Fetch.quiet()) { // 29.12.2026: встановилось у фоні, а гравець уже в іншому місці: список новий, вибір той самий
            Instance here = getSelectedInstance();
            if (loadInstancesFromCache()) {
                instancesModel.update();
                if (here != null) reselect(here.getName());
            }
            return Fetch.named(name);
        }
        launcher.getConfig().setLastInstance(name);
        // 17.12.2026 (тест 1.46, гаммер: «дублювання відбулось, але дубль ніде в лаунчері не з'явився»): після
        // перебудови списку вибір відновлюється з пам'яті вкладки (ListMemory), а там була стара збірка; і копія
        // стоїть у своєму розділі нижче, тож список гортається до неї
        launcher.getConfig().setLastInstanceInstalled(name);
        com.skcraft.launcher.persistence.Persistence.commitAndForget(launcher.getConfig());
        if (loadInstancesFromCache()) {
            instancesModel.update();
            reselect(name);
            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
                int r = instancesModel.rowOf(name);
                if (r >= 0) instancesTable.scrollRectToVisible(instancesTable.getCellRect(r, 0, true));
            }));
            for (Instance i : launcher.getInstances().getInstances()) {
                if (i.getName().equals(name)) return i;
            }
        }
        loadInstances();
        return null;
    }

    /** Розгорнути згорнутий розділ «Встановлених», де стоїть збірка name. true, якщо список перебудовано. */
    private boolean revealBuild(String name) {
        if (name == null) return false;
        Instance target = null;
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (name.equalsIgnoreCase(i.getName())) {
                    target = i;
                    break;
                }
            }
        }
        return target != null && instancesModel.revealSectionOf(target);
    }

    /** 20.11.2026: після встановлення з «Додати інсталяцію»: «Встановлені», вибрана саме нова збірка, кнопка «Запуск». */
    private void afterCatalogInstall(String name) {
        if (Fetch.quiet()) {
            refreshInstancesQuietly();
            return;
        }
        DownloadsPage.close();
        launcher.getConfig().setLastInstanceInstalled(name);
        // 19.12.2026 (гравець: «Коли натискаю на відкрити встановлену, мене перекидує до сталдейзу»): збірка стояла в
        // згорнутому розділі «Встановлених», її рядок не вибирався, і список падав на запам'ятовану збірку. Тепер розділ
        // розгортається до вибору (і вдруге після перечитування: нова копія з'являється лише тоді)
        revealBuild(name);
        showNewBuild(name); // перечитати список з диска (нова копія) і запам'ятати її
        revealBuild(name);
        if (listSwitchRef != null && !listSwitchRef.isInstalledOnly()) {
            listSwitchRef.setInstalledOnly(true);
        } else {
            reselect(name);
        }
    }

    /**
     * 05.12.2026: «Відкрити в «Додати +»» з пошуку збірки (мода немає під її версію): список «Усі», рядок Modrinth чи
     * CurseForge, на його сторінці вкладка «Моди» з цим модом (ModrinthPage.focusMod).
     */
    private boolean openModPage(com.gummer.launcher.manage.ModrinthBrowse.Hit hit, boolean curse) {
        ModrinthPage page = curse ? curseforgePage : modrinthPage;
        if (page == null || hit == null) return false;
        Instance row = curse ? InstanceTableModel.CURSEFORGE : InstanceTableModel.MODRINTH;
        page.focusMod(hit);
        if (showCatalogRow(row)) return true;
        page.focusMod(null);
        return false;
    }

    /** 27.12.2026: модпак зі сторінки гравця чи мод з повідомлення: «Додати +», вкладка цього виду на його сайті. */
    private boolean openProject(com.gummer.launcher.manage.ModrinthBrowse.Hit hit, com.gummer.launcher.manage.ModrinthBrowse.Kind kind, boolean curse) {
        ModrinthPage page = curse ? curseforgePage : modrinthPage;
        if (page == null || hit == null) return false;
        page.focus(hit, kind);
        if (showCatalogRow(curse ? InstanceTableModel.CURSEFORGE : InstanceTableModel.MODRINTH)) return true;
        page.focus(null, kind);
        return false;
    }

    /** 23.12.2026: «Знайти мапи» зі «Світів» збірки: сторінка CurseForge, вкладка «Мапи». */
    private boolean openMaps(Instance build) {
        if (curseforgePage == null) return false;
        curseforgePage.focusMaps(build);
        return showCatalogRow(InstanceTableModel.CURSEFORGE);
    }

    /** 25.12.2026: «Додати +» одразу на вкладці {@code kind}, з чистим пошуком. */
    private void openCatalog(com.gummer.launcher.manage.ModrinthBrowse.Kind kind) {
        boolean curse = kind == com.gummer.launcher.manage.ModrinthBrowse.Kind.WORLD;
        ModrinthPage page = curse ? curseforgePage : modrinthPage;
        if (page == null) return;
        page.focusKind(kind);
        showCatalogRow(curse ? InstanceTableModel.CURSEFORGE : InstanceTableModel.MODRINTH);
    }

    private boolean showCatalogRow(Instance row) {
        DownloadsPage.close();
        launcher.getConfig().setLastInstanceAll(row.getName());
        if (listSwitchRef != null && listSwitchRef.isInstalledOnly()) {
            listSwitchRef.setInstalledOnly(false); // слухач перемикача: setInstalledOnly(false), він вибирає запам'ятований рядок
        } else {
            reselect(row.getName());
        }
        if (getSelectedInstance() != row) return false;
        toFront();
        return true;
    }

    private void setInstalledOnly(boolean on) {
        launcher.getConfig().setInstalledOnly(on);
        com.skcraft.launcher.persistence.Persistence.commitAndForget(launcher.getConfig());
        // 17.11.2026 (власник: «пам'ять має працювати як "що було відкрите останнє у встановлених" та "що було останнє
        // вибране в усіх"»): кожен режим повертає свій вибір. «+ Додати збірку» відкриває «Усі» на сторінці Modrinth
        // (раніше Modrinth мигав і вибір стрибав на останню збірку)
        if (!on && InstanceTableModel.isAddRow(getSelectedInstance())) launcher.getConfig().setLastInstanceAll(InstanceTableModel.MODRINTH.getName());
        String keep = com.gummer.launcher.manage.ListMemory.recall(launcher.getConfig(), on);
        instancesModel.setInstalledOnly(on);
        instancesModel.update();
        if (instancesTable.getRowCount() > 0) reselect(keep);
        refreshListLayout();
        refreshModrinthPage();
    }

    /** Показати сторінку Modrinth, якщо зліва вибрано її рядок, інакше звичайну головну область. */
    private void refreshModrinthPage() {
        showMainPage();
        refreshDockButtons(); // 14.12.2026: після видимості «Налаштувань збірки», від неї залежать «Помічник» і «Моди»
    }

    private void showMainPage() {
        if (InstanceTableModel.isAddRow(getSelectedInstance())) {
            // 19.11.2026: жодної встановленої збірки (у списку лише «+ Додати збірку»): «Встановлені» лишаються
            // відкритими з поясненням (look.EmptyInstalled), раніше список одразу перескакував назад на «Усі»
            if (instancesModel.isInstalledOnly() && instancesModel.getRowCount() <= 1) {
                mainCards.show(mainHolder, "empty");
                shownCard = "empty";
                launchButton.setVisible(false);
                manageButton.setVisible(false);
                if (uiPlace != null) uiPlace.setActive(false);
                return;
            }
            // 17.11.2026: «+ Додати збірку» у «Встановлених»: показати «Усі» (усі версії і модпаки)
            if (listSwitchRef != null) SwingUtilities.invokeLater(() -> listSwitchRef.setInstalledOnly(false));
            return;
        }
        if (modrinthPage == null) return;
        boolean browse = InstanceTableModel.isBrowser(getSelectedInstance());
        boolean curseRow = InstanceTableModel.isCurseRow(getSelectedInstance());
        ModrinthPage page = curseRow && curseforgePage != null ? curseforgePage : modrinthPage;
        boolean desk = InstanceTableModel.isDesktopRow(getSelectedInstance());
        final String card = cardOf(getSelectedInstance());
        pageOf = getSelectedInstance();
        pageLeaving(); // зі списку вибору воно вже зроблено; тут для решти шляхів (перемикач «Встановлені» і «Додати +»)
        shownCard = card;
        mainCards.show(mainHolder, card);
        if (desk && desktopPage != null) desktopPage.refresh();
        if (uiPlace != null) uiPlace.setActive(!desk && !browse); // 16.12.2026: свої місця блоків лише на сцені збірки
        if (browse) {
            launchButton.setEnabled(false);
            manageButton.setEnabled(false);
        } else {
            manageButton.setEnabled(true);
        }
        // 17.11.2026 (власник: «що таке "Modrinth - не встановлено"... ми ж не встановлюємо модрінт»)
        launchButton.setVisible(!browse);
        // 19.12.2026 (гаммер: у «Додати +» немає сенсу в «Налаштуваннях збірки» та «Модах», доки збірки ще немає)
        Instance cur = getSelectedInstance();
        boolean notYet = !browse && cur != null && !instancesModel.isInstalledOnly() && !InstanceTableModel.isAddRow(cur)
                && (instancesModel.isFreshInstall(cur) || !(cur.isLocal() && (cur.isInstalled()
                || com.gummer.launcher.manage.InstanceCopies.awaitsFirstLaunch(cur))));
        manageButton.setVisible(!browse && !notYet && !(uiPlace != null && uiPlace.removedByPlayer("manage")));
        if (browse && !desk) page.shown();
        pageSwapped();
    }

    private DesktopPage desktopPage;

    /** 19.12.2026: яку сторінку головної області показано (main, desktop, modrinth, curseforge, empty). */
    private String shownCard = "main";

    private static String cardOf(Instance i) {
        return InstanceTableModel.isDesktopRow(i) ? "desktop"
                : InstanceTableModel.isBrowser(i) ? (InstanceTableModel.isCurseRow(i) ? "curseforge" : "modrinth") : "main";
    }

    /**
     * 19.12.2026 (тест 1.46, гаммер: «з робочого стола до збірки - і я бачу як робочий стіл на фоні переміщається на
     * середину екрану і потім зникає»): зараз зміниться сторінка (збірка, «Робочий стіл», Modrinth, CurseForge). Вікно
     * знімається ДО зміни фону, відступів і кнопок, далі знімок перетікає в нову сторінку разом з фоном.
     */
    protected final void pageLeaving() {
        Instance to = getSelectedInstance();
        if (to == null || modrinthPage == null || InstanceTableModel.isAddRow(to) || cardOf(to).equals(shownCard)) return;
        freezePage();
    }

    /** Тримати на екрані знімок вікна, доки готується нова сторінка. */
    protected void freezePage() {
    }

    /** Нова сторінка вже на місці: перетекти в неї, якщо фон не зробив цього сам. */
    protected void pageSwapped() {
    }

    /** 16.12.2026: фон «Робочого столу» змінився; вікно з фоном (FlatLauncherFrame) перемальовує його. */
    protected void desktopBackgroundChanged() {
    }

    /** 16.12.2026: папки чи порядок змінились (стіл, бокове меню, правий клік): список і стіл перебудувати, вибір той самий. */
    private void foldersChanged() {
        Instance was = getSelectedInstance();
        final String keep = was == null ? null : was.getName();
        instancesModel.update();
        if (keep != null && instancesModel.rowOf(keep) >= 0) { // вибір назад у тій самій події, без проміжної сторінки
            reselect(keep);
            selectionKept = true;
        }
        SwingUtilities.invokeLater(() -> {
            if (keep != null && (getSelectedInstance() == null || !keep.equals(getSelectedInstance().getName()))
                    && instancesModel.rowOf(keep) >= 0) reselect(keep);
            if (desktopPage != null) desktopPage.refresh();
        });
    }

    /** 22.12.2026: клік по збірці на «Головній»: показати її у «Встановлених». null: «Додати +», обрати нову збірку. */
    private void openFromHome(Instance instance) {
        DownloadsPage.close();
        boolean installed = instance != null;
        if (installed) {
            launcher.getConfig().setLastInstanceInstalled(instance.getName());
            instancesModel.revealSectionOf(instance); // розділ міг бути згорнутий
        } else {
            launcher.getConfig().setLastInstanceAll(InstanceTableModel.MODRINTH.getName());
        }
        if (listSwitchRef != null && listSwitchRef.isInstalledOnly() != installed) listSwitchRef.setInstalledOnly(installed);
        else if (installed) selectPack(instance);
        else reselect(InstanceTableModel.MODRINTH.getName());
    }

    /**
     * 01.01.2027 (гаммер: «коли гра закінчиться - завантаження має закритись автоматично, а я маю опинитись на сторінці щойно
     * зіграної збірки»). Вікно, яке гравець сам відкрив під час гри, лишається там, де він у ньому є.
     */
    private void backFrom(Instance played) {
        if (isShowing() && !com.gummer.launcher.look.GameReturn.keepDuringGame()) return;
        Instance now = played == null ? null : Fetch.named(played.getName()); // список міг перечитатись, поки йшла гра
        if (now == null || !now.isInstalled()) {
            DownloadsPage.close();
            return;
        }
        openFromHome(now);
    }

    /** 25.11.2026: клік по збірці на «Робочому столі»: вибрати її в списку, як клік там (вибір запам'ятовується). */
    private void openFromDesktop(Instance instance) {
        if (instance == null) return;
        int row = instancesModel.rowOf(instance.getName());
        if (row < 0 && instancesModel.revealSectionOf(instance)) row = instancesModel.rowOf(instance.getName()); // розділ був згорнутий
        if (row < 0) return;
        instancesTable.setRowSelectionInterval(row, row);
        instancesTable.scrollRectToVisible(instancesTable.getCellRect(row, 0, true));
    }

    /**
     * 25.11.2026: «Грати / Встановити» з меню збірки. Меню з робочого столу відкривається для збірки, яку в списку зліва не
     * вибрано (вибір не міняється, щоб сторінка лишалась), тож спершу вибрати її; у списку зліва вона вже вибрана.
     */
    private void launchFor(Instance instance) {
        if (instance != null && getSelectedInstance() != instance) {
            playFromDesktop(instance);
            return;
        }
        launch();
    }

    /**
     * 25.11.2026: кнопка ▶ на «Робочому столі»: одразу запуск цієї збірки, вибір акаунта поверх робочого столу
     * (власник: «зелена ▶ має одразу показувати вибір акаунта ... без переходу на сторінку збірки»). Вибір у списку
     * зліва не міняється, тож після гри знову робочий стіл. Не встановлена збірка: як раніше, через її сторінку.
     */
    private void playFromDesktop(Instance instance) {
        if (instance == null) return;
        if (instance.isLocal() && instance.isInstalled() && !instancesModel.isFreshInstall(instance)) {
            launch(instance);
            return;
        }
        // 26.12.2026 (тест ГК хоста): збірка з запрошення ще ні разу не запускалась, а в нового гравця відкрита вкладка
        // «Додати +», де її немає: гра мовчки не запускалась. Те саме, коли збірку сховав пошук
        if (instance.isLocal() && !instancesModel.isInstalledOnly()) openFromHome(instance);
        else openFromDesktop(instance);
        if (getSelectedInstance() == instance) launch();
        else if (instance.isLocal() && instancesModel.isInstalledOnly()) launch(instance);
    }

    /** Знову вибрати збірку на ім'я (або запам'ятовану), не записуючи це як вибір гравця. */
    /**
     * 19.12.2026: пошук збірок у списку. Збірка під час пошуку не обирається (тест 1.46, гаммер: «коли триває пошук, не
     * треба обирати збірку автоматично - нехай пошук відпрацює а гравець сам вирішить»): якщо вибрана збірка не
     * підходить, рядок знімається, а її сторінка і «Запуск» лишаються на ній (searchKeep), доки гравець не клацне іншу.
     * Після очищення поля вибір повертається на неї.
     */
    private void searchBuilds(String query) {
        Instance was = getSelectedInstance() != null ? getSelectedInstance() : pageOf;
        searchOn = !query.isEmpty();
        searching = true;
        try {
            instancesModel.setFilter(com.gummer.launcher.look.BuildSearch.filter(instancesModel, query));
            instancesModel.update();
        } finally {
            searching = false;
        }
        keepUnderSearch(was);
        instancesTable.repaint();
        com.gummer.launcher.look.BuildSearch.nothing(instanceScroll, searchOn && instancesModel.getRowCount() == 0);
    }

    /** Пошук триває (вибір у списку знімається без зміни сторінки) і збірка, чия сторінка лишилась відкритою. */
    private boolean searching;
    private Instance searchKeep;

    /** У полі пошуку щось набрано: список показує лише знайдене. */
    private boolean searchOn;
    /** Збірка, чию сторінку зараз показано. */
    private Instance pageOf;

    /** Список під час пошуку перебудовано: вибрати рядок відкритої сторінки, якщо він є, інакше нічого не вибирати. */
    private void keepUnderSearch(Instance was) {
        int row = was != null ? instancesModel.rowOf(was.getName()) : -1;
        if (row < 0 && !searchOn && was != null) { // 23.12.2026: обрали знайдене у згорнутому розділі: після пошуку розгорнути його
            searching = true;
            try {
                if (instancesModel.revealSectionOf(was)) row = instancesModel.rowOf(was.getName());
            } finally {
                searching = false;
            }
        }
        searching = true;
        try {
            if (row >= 0) {
                searchKeep = null;
                if (instancesTable.getSelectedRow() != row) instancesTable.setRowSelectionInterval(row, row);
                // пошук очищено: показати в довгому списку вибрану збірку
                if (!searchOn) SwingUtilities.invokeLater(() -> instancesTable.scrollRectToVisible(instancesTable.getCellRect(instancesTable.getSelectedRow(), 0, true)));
            } else {
                searchKeep = was;
                instancesTable.clearSelection();
            }
        } finally {
            searching = false;
        }
    }

    private void reselect(String name) {
        if (instancesModel.chooseByName(name)) instancesModel.refreshChoice(); // копія чи збірка Modrinth у розділі: рядок показує саме її
        int row = name != null ? instancesModel.rowOf(name) : -1;
        if (row < 0) {
            selectRememberedInstance();
            return;
        }
        restoringSelection = true;
        try {
            instancesTable.setRowSelectionInterval(row, row);
        } finally {
            restoringSelection = false;
        }
        refreshVersionBox();
    }

    private void showOptions() {
        ManageFollow.close(); // новий вигляд лаунчера перебудовує головне вікно
        ConfigurationDialogFlat configDialog = new ConfigurationDialogFlat(this, launcher, LauncherFrameFlat2.rootFrame);
        configDialog.setVisible(true);
    }

    /** 17.11.2026: «Грати» на сторінці Modrinth (встановлений модпак): вибрати збірку і запустити. */
    private void playBuild(String name) {
        Instance i = showNewBuild(name);
        if (i != null && !InstanceTableModel.isBrowser(getSelectedInstance())) launch();
    }

    /**
     * 17.11.2026 (власник: «"Продовжити останній світ" - ок, го»): одразу в цей світ (--quickPlaySingleplayer, 1.20+;
     * разовий запит, див. Worlds і Runner.addQuickJoin).
     */
    private void playWorld(Instance instance, String world) {
        com.gummer.launcher.manage.Worlds.requestQuickPlay(instance, world);
        playBuild(instance.getName());
    }

    /** 17.11.2026: бейджі оновлень (UpdateBadges) змінились: перемалювати список, не скидаючи вибір. */
    /** 01.12.2026: вікно «Помічник» збірки; після змін список і «Проблем: N» оновлюються. */
    private void openHelper(Instance instance) {
        if (instance == null || InstanceTableModel.isBrowser(instance) || Fetch.refuse(instance)) return;
        ManageFollow.close();
        BuildHelperDialog.open(this, launcher, instance, () -> {
            refreshInstancesQuietly();
            com.gummer.launcher.manage.BuildDoctor.Badges.refresh(launcher, this::badgesChanged);
        });
    }

    private void badgesChanged() {
        if (instancesModel.getRowCount() > 0) instancesModel.refreshChoice();
        refreshListLayout();
        refreshDockButtons();
        repaint();
    }

    private void launch() {
        launch(getSelectedInstance());
    }

    /** Запуск збірки; 25.11.2026: не обов'язково вибраної в списку (▶ на «Робочому столі»). */
    private void launch(Instance instance) {
        boolean permitUpdate = updateCheck.isSelected();
        if (InstanceTableModel.isBrowser(instance)) return; // рядок Modrinth: сторінка модпаків, не збірка
        if (instance == null) return;
        ManageFollow.close(); // 29.12.2026: головне вікно працює і поруч з «Керуванням»
        // 20.11.2026 (власник: «Додати інсталяцію» це «меню суто для встановлення нових збірок»): ваніль і завантажувачі
        // щоразу ставлять нову інсталяцію, не встановлений сервер ставиться; гра після цього не запускається
        if (!instancesModel.isInstalledOnly()
                && (instancesModel.isFreshInstall(instance) || !(instance.isLocal() && instance.isInstalled()))) {
            CatalogInstall.install(this, launcher, instance, this::showNewBuild, this::afterCatalogInstall);
            return;
        }
        InstanceManageDialog.warnMemory(this, launcher, instance); // 17.11.2026: більше половини пам'яті ПК

        LaunchOptions options = new LaunchOptions.Builder()
                .setInstance(instance)
                .setListener(new LaunchListenerImpl(this, instance))
                .setUpdatePolicy(permitUpdate ? UpdatePolicy.UPDATE_IF_SESSION_ONLINE : UpdatePolicy.NO_UPDATE)
                .setWindow(this)
                .build();
        launcher.getLaunchSupervisor().launch(options);
    }

    private static class LaunchListenerImpl implements LaunchListener {
        private final WeakReference<LauncherFrameFlat2> frameRef;
        private final Launcher launcher;
        private final Instance instance; //status callback

        private LaunchListenerImpl(LauncherFrameFlat2 frame, Instance instance) {
            this.frameRef = new WeakReference<LauncherFrameFlat2>(frame);
            this.launcher = frame.launcher;
            this.instance = instance; //status callback
        }

        @Override
        public void instancesUpdated() {
            LauncherFrameFlat2 frame = frameRef.get();
            if (frame != null) {
                frame.instancesModel.update();
            }
        }

        @Override
        public void gameStarted() {
            LauncherFrameFlat2 frame = frameRef.get();
            if (frame != null && !com.gummer.launcher.look.GameReturn.keepDuringGame()) { // 21.11.2026: gamescope
                frame.dispose();
            }
            FirstReady.played();
            com.gummer.launcher.look.MemoryTrim.forGame(); // 20.11.2026: не тримати кеш картинок, поки граєш
        }

        @Override
        public void gameClosed() {
            LauncherFrameFlat2 frame = frameRef.get();
            if (frame != null) {
                frame.backFrom(instance); // 01.01.2027: до появи вікна, щоб сторінка не перемикалась на очах
                com.gummer.launcher.look.GameReturn.reshow(frame); // 25.11.2026: без анімації появи розгорнутого вікна
                // 01.12.2026: після гри «Проблем: N» перераховується (виліт додає проблему, чисте закриття прибирає)
                com.gummer.launcher.manage.BuildDoctor.Badges.refresh(launcher, frame::badgesChanged);
                com.gummer.launcher.look.GameReturn.shown(frame); // 21.11.2026: сірий екран після гри в ігровому режимі Steam Deck
                AfterGame.closed(launcher, frame::getSelectedInstance); // 01.01.2027: після найпершої гри
                return;
            }
            launcher.getConfig().setLastInstanceInstalled(instance.getName());
            com.gummer.launcher.look.GameReturn.shown(launcher.showLauncherWindow());
        }
    }

}
