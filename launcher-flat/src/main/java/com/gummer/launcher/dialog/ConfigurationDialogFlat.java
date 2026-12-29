/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.formdev.flatlaf.util.SystemInfo;
import com.gummer.launcher.i18n.I18n;
import com.gummer.launcher.i18n.Lang;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.shared.BootstrapConfig;
import com.gummer.launcher.swing.SwingExtras;
import com.gummer.launcher.util.FlatClientProperties;
import com.gummer.launcher.util.SelfRestart;
import com.skcraft.launcher.Configuration;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ConsoleFrame;
import com.skcraft.launcher.launch.runtime.AddJavaRuntime;
import com.skcraft.launcher.launch.runtime.JavaRuntime;
import com.skcraft.launcher.launch.runtime.JavaRuntimeFinder;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.swing.ActionListeners;
import com.skcraft.launcher.swing.FormPanel;
import com.skcraft.launcher.swing.ObjectSwingMapper;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import lombok.NonNull;

import javax.swing.*;
import javax.swing.filechooser.FileFilter;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.*;

import static com.gummer.launcher.popup.ShowNotification.showNotification;
import static com.gummer.launcher.util.FlatClientProperties.TABBED_PANE_TAB_WIDTH_MODE_EQUAL;

/**
 * A dialog to modify configuration options.
 */
public class ConfigurationDialogFlat extends com.gummer.launcher.look.SizedDialog {

    private final Launcher launcher;

    private final Configuration config;
    private final ObjectSwingMapper mapper;

    private final JPanel tabContainer = new JPanel(new BorderLayout());
    private final JTabbedPane tabbedPane = new JTabbedPane();
    private final FormPanel generalSettingsPanel = new FormPanel();
    private final FormPanel javaSettingsPanel = new FormPanel();
    private final JComboBox<JavaRuntime> jvmRuntime = new JComboBox<>();
    private final JTextField jvmArgsText = new JTextField();
    private final JSlider memorySlider = new JSlider();
    private final JSpinner minMemorySpinner = new JSpinner();
    private final JSpinner maxMemorySpinner = new JSpinner();
    private final JSpinner permGenSpinner = new JSpinner();
    private final JCheckBox enforceRuntimeCheck = new JCheckBox(SharedLocale.tr("options.enforceRuntime"));
    private final JCheckBox javaAutoUpdateCheck = new JCheckBox(SharedLocale.tr("settings.javaUpd.auto"));
    private final FormPanel gameSettingsPanel = new FormPanel();
    private final JCheckBox consoleUseColorsCheck = new JCheckBox(SharedLocale.tr("options.consoleUseColors"));
    private final JCheckBox showLauncherConsoleCheck = new JCheckBox(SharedLocale.tr("options.showLauncherConsole"));
    private final JCheckBox showConsoleCheck = new JCheckBox(SharedLocale.tr("options.showConsole"));
    private final JCheckBox enableDebugCheck = new JCheckBox(SharedLocale.tr("options.enableDebug"));
    private final JCheckBox discordPresenceCheck = new JCheckBox(SharedLocale.tr("settings.discord.check"));
    /** 30.11.2026: вкладка «Сповіщення»: ключ {@link NotifyPrefs} -> галочка; зберігаються кнопкою «Зберегти». */
    private final java.util.Map<String, JCheckBox> notifyChecks = new java.util.LinkedHashMap<String, JCheckBox>();
    private final JCheckBox notifySoundCheck = new JCheckBox(SharedLocale.tr("settings.notify.sound"));
    private final JSpinner widthSpinner = new JSpinner();
    private final JSpinner heightSpinner = new JSpinner();
    private final FormPanel proxySettingsPanel = new FormPanel();
    private final JCheckBox useProxyCheck = new JCheckBox(SharedLocale.tr("options.useProxyCheck"));
    private final JTextField proxyHostText = new JTextField();
    private final JSpinner proxyPortText = new JSpinner();
    private final JTextField proxyUsernameText = new JTextField();
    private final JPasswordField proxyPasswordText = new JPasswordField();
    private final FormPanel advancedPanel = new FormPanel();
    private final JTextField gameKeyText = new JTextField();
    //private final JTextArea  gameKeyText = new JTextArea(5, 10);
    private final JTextField installDirText = new JTextField(com.gummer.launcher.util.BootCfg.get().getWorkingDirectory().toString());
    private final JPanel buttonsPanel = new JPanel(new BorderLayout());

    private final JLabel  bitsWarn = new JLabel(SharedLocale.tr("options.64BitJavaWarning"));
    private final JButton okButton = new JButton(SharedLocale.tr("button.savesm"));
    private final JButton cancelButton = new JButton(SharedLocale.tr("button.cancelsm"));
    private final JButton logButton = new JButton(SharedLocale.tr("options.launcherConsole"));

    private final String generalTabTitle = SharedLocale.tr("options.generalTab");
    private final String jvmTabTitle = SharedLocale.tr("options.javaTab");
    private final String advancedTabTitle = SharedLocale.tr("options.advancedTab");
    private final String minecraftTabTitle = SharedLocale.tr("options.minecraftTab");
    private final String proxyTabTabTitle = SharedLocale.tr("options.proxyTab");

    private final JLabel homedirTitleLabel = new JLabel(SharedLocale.tr("options.dataAndHomedir"));
    private final JLabel consoleTitle = new JLabel(SharedLocale.tr("options.consoleAndLogTitle"));
    private final JLabel langTitle = new JLabel(SharedLocale.tr("options.launcherLang"));

    private final JLabel installDirDescInfo = new JLabel(SharedLocale.tr("options.installDirDesc"));
    private final JLabel installDirDesc2Info =  new JLabel(SharedLocale.tr("options.installDirDesc2"));

    private final JLabel langChangeRestartInfo = new JLabel(SharedLocale.tr("options.needrestartforsure"));

    private final JLabel jvmTitleLabel = new JLabel(SharedLocale.tr("options.javaParamsSectionTitle"));
    private final JLabel memlimitTitleLabel = new JLabel(SharedLocale.tr("options.javaMemSectionTitle"));

    private final JLabel devTitleLabel = new JLabel(SharedLocale.tr("options.devBetaTitle"));
    private final JLabel devBetaDesc = new JLabel(SharedLocale.tr("options.devBetaDesc"));

    private final JLabel buildInfoTitle = new JLabel(SharedLocale.tr("options.buildInfoTitle"));
    private final JLabel buidInfoVersion = new JLabel(SharedLocale.tr("options.buidinfo.version"));
    private final JLabel buidInfoPipeline = new JLabel(SharedLocale.tr("options.buidinfo.pipeline"));
    private final JLabel buidInfoBranch = new JLabel(SharedLocale.tr("options.buidinfo.branch"));
    private final JLabel buidInfoCommit = new JLabel(SharedLocale.tr("options.buidinfo.commit"));
    private final JLabel buidInfoJvm = new JLabel(SharedLocale.tr("options.buidinfo.jvm"));

    //private final ImageIcon settingsIcon = new ImageIcon(Objects.requireNonNull(SwingExtras.readIconImage(Launcher.class, "ui/icon/light/settings.png")));
    //private final ImageIcon javaIcon = new ImageIcon(Objects.requireNonNull(SwingExtras.readIconImage(Launcher.class, "ui/icon/light/t/java.png")));
    //private final ImageIcon invaderIcon = new ImageIcon(Objects.requireNonNull(SwingExtras.readIconImage(Launcher.class, "ui/icon/light/t/invader.png")));
    private final static Icon folderIcon = com.gummer.launcher.look.MenuIcon.FOLDER; // 20.11.2026: вектор, чітко на 125-150%
    private final static Map<Lang, ImageIcon> flagIcons = new HashMap<>();

    /**
     * Create a new configuration dialog.
     *
     * @param owner the window owner
     * @param launcher the launcher
     */
    public ConfigurationDialogFlat(Window owner, @NonNull Launcher launcher, JFrame window) {
        super(owner, ModalityType.DOCUMENT_MODAL);

        this.launcher = launcher;

        this.config = launcher.getConfig();
        mapper = new ObjectSwingMapper(config);

        JavaRuntime[] javaRuntimes = JavaRuntimeFinder.getAvailableRuntimesCached().toArray(new JavaRuntime[0]);
        DefaultComboBoxModel<JavaRuntime> model = new DefaultComboBoxModel<>(javaRuntimes);

        // Put the runtime from the config in the model if it isn't
        boolean configRuntimeFound = Arrays.stream(javaRuntimes).anyMatch(r -> r.equals(config.getJavaRuntime()));
        if (!configRuntimeFound && config.getJavaRuntime() != null) {
            model.insertElementAt(config.getJavaRuntime(), 0);
        }

        jvmRuntime.setModel(model);
        jvmRuntime.addItem(AddJavaRuntime.ADD_RUNTIME_SENTINEL);

        jvmRuntime.setSelectedItem(config.getJavaRuntime());

        setTitle(SharedLocale.tr("options.title"));
        initComponents(); // Must be called after jvmRuntime model setup
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        // 16.11.2026: під розмір екрана (на малому екрані і з масштабом Windows старе 400x560 обрізалось), розтягується
        Dimension size = LookTheme.fitToScreen(this, 800, 700, 560, 420); // 22.12.2026: як «Моди» і «Керування збіркою» (було 760 x 560)
        setSize(size);
        setMinimumSize(new Dimension(Math.min(560, size.width), Math.min(420, size.height)));
        setResizable(true);
        LookUi.decorate(this, owner);
        LookUi.center(this, owner);

        mapper.map(jvmArgsText, "jvmArgs");
        //mapper.map(minMemorySpinner, "minMemory"); // use slider instead
        //mapper.map(maxMemorySpinner, "maxMemory");
        mapper.map(memorySlider, "minMemory");
        mapper.map(memorySlider, "maxMemory");
        mapper.map(permGenSpinner, "permGen");
        mapper.map(enforceRuntimeCheck, "enforceRuntime");
        mapper.map(javaAutoUpdateCheck, "javaAutoUpdate");
        mapper.map(consoleUseColorsCheck, "consoleUseColors");
        mapper.map(showLauncherConsoleCheck, "showLauncherConsole");
        mapper.map(showConsoleCheck, "showConsole");
        mapper.map(enableDebugCheck, "enableDebug");
        mapper.map(discordPresenceCheck, "discordPresence");
        mapper.map(widthSpinner, "windowWidth");
        mapper.map(heightSpinner, "windowHeight");
        mapper.map(useProxyCheck, "proxyEnabled");
        mapper.map(proxyHostText, "proxyHost");
        mapper.map(proxyPortText, "proxyPort");
        mapper.map(proxyUsernameText, "proxyUsername");
        mapper.map(proxyPasswordText, "proxyPassword");
        mapper.map(gameKeyText, "gameKey");

        mapper.copyFromObject();
        initialMaxMemory = config.getMaxMemory();
    }

    /** Розділи за порядком меню. */
    static final int GENERAL = 0, JAVA = 1, NOTIFY = 2, PRIVACY = 3, ADVANCED = 4;
    /** 29.12.2026: з якого розділу відкрити наступного разу (пошук, посилання в чаті). */
    static int openAt = GENERAL;

    private Runnable allSheets;

    /** 25.12.2026: прогрів після старту розкладає і сторінки, яких гравець ще не бачив (перше відкриття кожної без затупу). */
    public void prewarmSheets() {
        allSheets.run();
        pack();
    }

    /** 22.11.2026: пам'ять до відкриття вікна; змінена гравцем стає точною для всіх збірок (Configuration.memoryChosen). */
    private int initialMaxMemory;

    /** 24.12.2026: «Зняти різдвяні прикраси»; без ялинки в куточку невідкритий подарунок чекає тут. */
    private JComponent xmasRow() {
        JPanel all = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
        all.setOpaque(false);
        final JCheckBox plain = new JCheckBox();
        plain.setSelected(XmasGift.plain());
        final JButton gift = KidUi.iconButton(LookUi.secondary(new JButton(SharedLocale.tr("xmas.open"))), FunIcon.Kind.HEART);
        gift.setVisible(XmasGift.plain() && XmasGift.waits());
        gift.addActionListener(e -> {
            java.awt.Window w = CommunityDock.mainWindow();
            dispose();
            if (w instanceof javax.swing.JFrame) SwingUtilities.invokeLater(() -> XmasGift.open((javax.swing.JFrame) w));
        });
        plain.addActionListener(e -> {
            XmasGift.plain(plain.isSelected());
            gift.setVisible(plain.isSelected() && XmasGift.waits());
            all.revalidate();
        });
        all.add(KidUi.toggleRow(FunIcon.Kind.STAR, SharedLocale.tr("settings.xmas.off"), SharedLocale.tr("settings.xmas.offSub"), null, plain));
        all.add(gift, "h 34!, growx 0");
        return all;
    }

    /**
     * 16.11.2026: нова розкладка. Раніше вкладки (на малому екрані і з масштабом Windows переносились у два ряди)
     * у вікні 400x560 без прокрутки, текст обрізався. Тепер навігація ліворуч, розділи картками з прокруткою,
     * вікно під розмір екрана і розтягується, стиль свій для кожного вигляду (look.LookTheme). Поля, зв'язки з
     * налаштуваннями (mapper) і дії ті самі.
     */
    private void initComponents() {
        LookTheme.Palette pal = LookTheme.palette();

        Properties launcherProps = launcher.getProperties();

        // ---------------------------------------------------------- Загальні
        JPanel general = page();
        JPanel lookCard = section(SharedLocale.tr("settings.look.title"), SharedLocale.tr("settings.look.desc"));
        lookCard.add(createLookTiles(), "gaptop 8, wmin 0");
        if (pal.glass()) { // 22.12.2026: те саме, що сонце і місяць біля «Вигляд» у головному вікні
            final JCheckBox darkBox = new JCheckBox();
            darkBox.setSelected(LookTheme.dark());
            darkBox.addActionListener(e -> LookTheme.dark(darkBox.isSelected()));
            lookCard.add(KidUi.toggleRow(FunIcon.Kind.PALETTE, SharedLocale.tr("settings.look.dark"), SharedLocale.tr("settings.look.darkSub"), null, darkBox), "gaptop 8, wmin 0, growx");
        }
        if (XmasGift.offered()) lookCard.add(xmasRow(), "gaptop 8, wmin 0, growx");
        general.add(lookCard);
        general.add(createUiEditCard()); // 16.12.2026: редактор інтерфейсу гравця

        JPanel langCard = section(SharedLocale.tr("settings.lang.title"), SharedLocale.tr("settings.lang.desc"));
        langCard.add(createLangTiles(), "gaptop 8, wmin 0");
        // 25.12.2026 (гаммер: «В описах модів і всюди є кнопка "показати оригінал", а в чата нема ... в налаштуваннях нехай буде»)
        chatTrCheck.setSelected(com.gummer.launcher.prefs.LauncherPrefs.getBoolean(com.gummer.launcher.manage.DescTranslate.CHAT_ON, true));
        chatTrCheck.setOpaque(false);
        langCard.add(chatTrCheck, "gaptop 10, wmin 0");
        langCard.add(LookUi.body(SharedLocale.tr("settings.chatTr.note"), true), "gapleft 26, wmin 0");
        general.add(langCard);

        JPanel dirCard = section(SharedLocale.tr("settings.dir.title"), SharedLocale.tr("settings.dir.desc"));
        installDirText.putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_ICON, folderIcon);
        installDirText.setEditable(false);
        installDirText.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        installDirText.setToolTipText(SharedLocale.tr("settings.dir.change"));
        dirCard.add(installDirText, "gaptop 6, h 34!, wmin 0");
        dirCard.add(LookUi.body(SharedLocale.tr("options.installDirDesc2"), true), "gaptop 4, wmin 0");
        general.add(dirCard);
        // 02.12.2026: ярлик на робочий стіл (лише Windows і лаунчер з exe)
        if (com.gummer.launcher.util.DesktopShortcut.available()) general.add(createShortcutCard());

        // ---------------------------------------------------------- Java і пам'ять
        JPanel java = page();
        JPanel memCard = section(SharedLocale.tr("settings.memory.title"), SharedLocale.tr("settings.memory.desc"));
        minMemorySpinner.setVisible(false);
        maxMemorySpinner.setVisible(false);
        SwingExtras.configureMemorySlider(memorySlider, minMemorySpinner, maxMemorySpinner);
        memorySlider.setOpaque(false);
        memCard.add(memorySlider, "gaptop 6, wmin 0");
        memCard.add(minMemorySpinner, "hidemode 3");
        memCard.add(maxMemorySpinner, "hidemode 3");
        // 17.11.2026: попередження, коли більше половини пам'яті ПК
        final JTextArea memWarn = LookUi.body(" ", true);
        memWarn.setForeground(LookTheme.palette().warn);
        memCard.add(memWarn, "gaptop 2, wmin 0, hidemode 3");
        // 22.11.2026: вибране число (крок тепер 0,5 ГБ, підписи лише парні)
        final JTextArea memValue = LookUi.body(" ", true);
        memCard.add(memValue, "gaptop 2, wmin 0");
        Runnable memCheck = () -> {
            int mb = memorySlider.getValue();
            memValue.setText(SharedLocale.tr("settings.memory.value", com.gummer.launcher.manage.MemoryAdvice.gb(mb)));
            boolean much = com.gummer.launcher.manage.MemoryAdvice.tooMuch(mb);
            memWarn.setText(much ? SharedLocale.tr("memory.tooMuchSetting", com.gummer.launcher.manage.MemoryAdvice.gb(mb),
                    com.gummer.launcher.manage.MemoryAdvice.gb(com.gummer.launcher.manage.MemoryAdvice.totalMb())) : " ");
            memWarn.setVisible(much);
        };
        memorySlider.addChangeListener(e -> memCheck.run());
        SwingUtilities.invokeLater(memCheck);
        memCard.add(LookUi.body(SharedLocale.tr("options.64BitJavaWarning"), true), "gaptop 2, wmin 0");
        java.add(memCard);

        JPanel jvmCard = section(SharedLocale.tr("settings.java.title"), SharedLocale.tr("settings.java.desc"));
        JPanel jvmGrid = new JPanel(Mig.of("insets 0, gap 12 8, fillx", "[][grow,fill]", ""));
        jvmGrid.setOpaque(false);
        jvmGrid.add(label(SharedLocale.tr("settings.java.runtime")));
        jvmGrid.add(jvmRuntime, "wmin 0, wrap");
        jvmArgsText.putClientProperty("JTextField.placeholderText", SharedLocale.tr("options.automaticPlaceholder"));
        jvmGrid.add(label(SharedLocale.tr("settings.java.args")));
        jvmGrid.add(jvmArgsText, "wmin 0, h 32!, wrap");
        jvmCard.add(jvmGrid, "gaptop 6, wmin 0");
        enforceRuntimeCheck.setOpaque(false);
        jvmCard.add(enforceRuntimeCheck, "gaptop 4");
        java.add(jvmCard);
        java.add(createJavaUpdatesCard());

        // ---------------------------------------------------------- Сповіщення
        JPanel notify = createNotifyPage();

        // ---------------------------------------------------------- Додатково
        JPanel adv = page();
        JPanel consoleCard = section(SharedLocale.tr("settings.console.title"), null);
        logButton.setText(SharedLocale.tr("settings.console.open"));
        logButton.setToolTipText(SharedLocale.tr("tooltip.launcherConsole"));
        logButton.putClientProperty("FlatLaf.styleClass", null);
        LookUi.secondary(logButton);
        for (JCheckBox c : new JCheckBox[]{showLauncherConsoleCheck, showConsoleCheck, enableDebugCheck}) {
            c.setOpaque(false);
            consoleCard.add(c, "gaptop 2, wmin 0");
        }
        consoleCard.add(logButton, "growx 0, gaptop 8");
        adv.add(consoleCard);

        // 21.11.2026: статус у Discord
        JPanel discordCard = section(SharedLocale.tr("settings.discord.title"), SharedLocale.tr("settings.discord.desc"));
        discordPresenceCheck.setOpaque(false);
        discordCard.add(discordPresenceCheck, "gaptop 6, wmin 0");
        adv.add(discordCard);

        JPanel betaCard = section(SharedLocale.tr("settings.beta.title"), SharedLocale.tr("options.devBetaDesc"));
        gameKeyText.setEditable(true);
        gameKeyText.putClientProperty("JTextField.placeholderText", SharedLocale.tr("options.devBetaPlaceholder"));
        betaCard.add(gameKeyText, "gaptop 6, h 32!, wmin 0");
        adv.add(betaCard);
        // 26.12.2026 (гаммер: «поки не хочу аби цей розділ хтось бачив»): без доступу картку відкривають п'ять кліків
        // по номеру версії нижче
        final JPanel hostCard = createHostCard();
        hostCard.setVisible(com.gummer.launcher.manage.ServerMaker.open());
        adv.add(hostCard, "hidemode 3");

        JPanel aboutCard = section(SharedLocale.tr("settings.about.title"), null);
        JPanel about = new JPanel(Mig.of("insets 0, gap 16 4, fillx", "[][grow,fill]", ""));
        about.setOpaque(false);
        aboutRow(about, SharedLocale.tr("options.buidinfo.version"), launcherProps.getProperty("version", "N/A"));
        about.getComponent(1).addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() < 5 || hostCard.isVisible()) return;
                hostCard.setVisible(true);
                adv.revalidate();
            }
        });
        aboutRow(about, SharedLocale.tr("options.buidinfo.commit"), launcherProps.getProperty("commit", "N/A"));
        aboutRow(about, SharedLocale.tr("options.buidinfo.branch"), launcherProps.getProperty("branch", "N/A"));
        aboutRow(about, SharedLocale.tr("options.buidinfo.pipeline"), launcherProps.getProperty("pipelineId", "N/A"));
        int runtimeCount = jvmRuntime.getItemCount();
        for (int i = 0; i < runtimeCount - 1; i++) {
            aboutRow(about, i == 0 ? SharedLocale.tr("options.buidinfo.jvm") : "", String.valueOf(jvmRuntime.getItemAt(i)));
        }
        aboutCard.add(about, "gaptop 4, wmin 0");
        adv.add(aboutCard);
        adv.add(createDangerCard());

        // ---------------------------------------------------------- каркас
        final CardLayout pages = new CardLayout();
        final JPanel pageHost = new JPanel(pages);
        pageHost.setOpaque(false);
        // 25.12.2026 (замір: вікно відкривалось 134-250 мс одним шматком): CardLayout рахував розкладку всіх п'яти сторінок,
        // хоч видно одну. Тепер сторінка стає у вікно, коли її відкрили вперше
        final JPanel[] sheets = {general, java, notify, createPrivacyPage(), adv};
        final JScrollPane[] made = new JScrollPane[sheets.length];
        final java.util.function.IntFunction<JScrollPane> sheet = i -> {
            if (made[i] == null) pageHost.add(made[i] = scroll(sheets[i]), String.valueOf(i));
            return made[i];
        };
        allSheets = () -> {
            for (int i = 0; i < sheets.length; i++) sheet.apply(i);
        };
        LookUi.Nav nav = new LookUi.Nav(new String[]{SharedLocale.tr("settings.nav.general"),
                SharedLocale.tr("settings.nav.java"), SharedLocale.tr("settings.nav.notify"), SharedLocale.tr("settings.nav.privacy"),
                SharedLocale.tr("settings.nav.advanced")},
                i -> {
                    JScrollPane shown = sheet.apply(i);
                    pages.show(pageHost, String.valueOf(i));
                    // 19.11.2026: прихована сторінка рахувала висоту текстів з нульовою шириною (порожнє місце під
                    // списком Java); після показу розкласти її ще раз. 25.12.2026: до малювання, без кадру з чужими висотами
                    InstanceManageDialog.settleNow(shown);
                });

        JPanel body = new JPanel(Mig.of("insets 14 14 0 14, gap 14 0, fill", "[170!][grow,fill]", "[grow,fill]"));
        body.setOpaque(false);
        JPanel navCol = new JPanel(Mig.of("insets 0, wrap 1, fillx", "[grow,fill]", "[]push[]"));
        navCol.setOpaque(false);
        navCol.add(nav, "growx");
        JLabel version = new JLabel(launcher.getVersion());
        version.setFont(version.getFont().deriveFont(11.5f));
        version.setForeground(pal.text3);
        navCol.add(version, "gapleft 14, gapbottom 4");
        body.add(navCol, "grow");
        body.add(pageHost, "grow, wmin 0");

        okButton.setText(SharedLocale.tr("settings.save"));
        cancelButton.setText(SharedLocale.tr("settings.cancel"));
        okButton.putClientProperty("FlatLaf.styleClass", null);
        cancelButton.putClientProperty("FlatLaf.styleClass", null);
        LookUi.primary(okButton);
        LookUi.secondary(cancelButton);
        buttonsPanel.setLayout(Mig.of("insets 12 16 14 16, gap 8", "push[][]", "[34!]"));
        buttonsPanel.setOpaque(false);
        buttonsPanel.add(cancelButton, "w 120!");
        buttonsPanel.add(okButton, "w 140!");
        getRootPane().setDefaultButton(okButton);

        JPanel content = new JPanel(new BorderLayout());
        content.setBackground(pal.bg);
        content.add(body, BorderLayout.CENTER);
        content.add(buttonsPanel, BorderLayout.SOUTH);
        setContentPane(content);
        nav.select(openAt);
        openAt = GENERAL;

        logButton.addActionListener(e -> ConsoleFrame.showMessagesColor(config.isConsoleUseColors()));

        okButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                save();
                showNotification(
                    LauncherFrameFlat.rootFrame,
                    LauncherFrameFlat.class,
                    Notification.Type.SUCCESS,
                    SharedLocale.tr("notification.popup.settings.saved")
                );
            }
        });

        cancelButton.addActionListener(ActionListeners.dispose(this));

        installDirText.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                // 05.12.2026 (тікети #251, #254): перенесення разом зі збірками, світами, акаунтом і налаштуваннями
                // (раніше лише нова тека в bootstrap.yml: гравець опинявся без акаунта, а старі гігабайти лишались)
                Window parent = getOwner() != null ? getOwner() : ConfigurationDialogFlat.this;
                save(); // зберігає налаштування (вони переїдуть разом з текою) і закриває це вікно
                com.gummer.launcher.util.DataDirMoveUi.pickAndMove(parent, launcher);
            }
        });

        jvmRuntime.addActionListener(e -> {
            // A little fun hack...
            if (jvmRuntime.getSelectedItem() == AddJavaRuntime.ADD_RUNTIME_SENTINEL) {
                jvmRuntime.setSelectedItem(null);
                jvmRuntime.setPopupVisible(false);

                File javaExe = new com.gummer.launcher.swing.NativeFileDialog(this).title("Choose a Java executable")
                        .filter("Java (java, javaw)", new JavaRuntimeFileFilter(), "java.exe", "javaw.exe", "java", "javaw")
                        .openFile();
                if (javaExe != null) {
                    JavaRuntime runtime = JavaRuntimeFinder.getRuntimeFromPath(javaExe.getAbsolutePath());

                    MutableComboBoxModel<JavaRuntime> model = (MutableComboBoxModel<JavaRuntime>) jvmRuntime.getModel();
                    model.insertElementAt(runtime, 0);
                    jvmRuntime.setSelectedItem(runtime);
                }
            }
        });
    }

    /**
     * 30.11.2026 (власник: «додай в налаштуваннях лаунчера вкладку "сповіщення" з можливістю їх вимикати. усі крім
     * сповіщення про те що підтримка відповіла»): картки праворуч унизу по видах ({@link NotifyPrefs}) і звук.
     * «Підтримка відповіла» показана ввімкненою і сірою: її не вимкнути.
     */
    /** 21.12.2026: спільнота поверх гри: чи ввімкнено і якою комбінацією клавіш. */
    private JPanel createOverlayCard() {
        JPanel c = section(SharedLocale.tr("settings.overlay.title"), SharedLocale.tr("settings.overlay.desc"));
        overlayCheck.setSelected(com.gummer.launcher.prefs.LauncherPrefs.getBoolean(GameOverlay.ON, true));
        overlayCheck.setOpaque(false);
        c.add(overlayCheck, "gaptop 6, wmin 0");
        overlayKey = GameOverlay.key();
        final JButton pick = LookUi.secondary(new JButton(overlayKey.label()));
        final JButton reset = LookUi.secondary(new JButton(SharedLocale.tr("settings.overlay.reset")));
        final JLabel note = new JLabel(" ");
        note.setForeground(LookTheme.palette().text3);
        pick.setFocusTraversalKeysEnabled(false); // Tab теж частина комбінації
        final boolean[] wait = {false};
        final Runnable done = () -> {
            wait[0] = false;
            pick.setText(overlayKey.label());
            reset.setEnabled(!overlayKey.equals(com.gummer.launcher.util.OverlayKey.DEFAULT));
        };
        pick.addActionListener(e -> {
            wait[0] = true;
            pick.setText(SharedLocale.tr("settings.overlay.press"));
            note.setText(" ");
            pick.requestFocusInWindow();
        });
        pick.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(java.awt.event.KeyEvent e) {
                if (!wait[0]) return;
                e.consume();
                int k = e.getKeyCode();
                if (k == java.awt.event.KeyEvent.VK_SHIFT || k == java.awt.event.KeyEvent.VK_CONTROL || k == java.awt.event.KeyEvent.VK_ALT
                        || k == java.awt.event.KeyEvent.VK_ALT_GRAPH || k == java.awt.event.KeyEvent.VK_WINDOWS) return; // чекаємо саму клавішу
                if (k == java.awt.event.KeyEvent.VK_ESCAPE) {
                    done.run();
                    return;
                }
                com.gummer.launcher.util.OverlayKey got = com.gummer.launcher.util.OverlayKey.of(e.getModifiersEx(), k);
                if (got == null) {
                    note.setText(SharedLocale.tr("settings.overlay.bad"));
                    return;
                }
                overlayKey = got;
                note.setText(" ");
                done.run();
            }

            @Override
            public void keyTyped(java.awt.event.KeyEvent e) {
                if (wait[0]) e.consume();
            }
        });
        // Esc скасовує вибір комбінації, а не закриває налаштування
        pick.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "gc.overlayKeep");
        pick.getActionMap().put("gc.overlayKeep", new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return wait[0];
            }

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                done.run();
            }
        });
        pick.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                if (wait[0]) done.run();
            }
        });
        reset.addActionListener(e -> {
            overlayKey = com.gummer.launcher.util.OverlayKey.DEFAULT;
            note.setText(" ");
            done.run();
        });
        overlayCheck.addActionListener(e -> pick.setEnabled(overlayCheck.isSelected()));
        pick.setEnabled(overlayCheck.isSelected());
        done.run();
        JPanel row = new JPanel(Mig.of("insets 0, gap 8 0", "[][][]", ""));
        row.setOpaque(false);
        row.add(label(SharedLocale.tr("settings.overlay.key")));
        row.add(pick, "h 30!, wmin 150");
        row.add(reset, "h 30!");
        c.add(row, "gaptop 6, wmin 0");
        c.add(note, "wmin 0");
        return c;
    }

    private final JCheckBox chatTrCheck = new JCheckBox(SharedLocale.tr("settings.chatTr"));
    private final JCheckBox overlayCheck = new JCheckBox(SharedLocale.tr("settings.overlay.on"));
    private com.gummer.launcher.util.OverlayKey overlayKey;

    private JPanel createNotifyPage() {
        JPanel p = page();
        if (GameOverlay.supported()) p.add(createOverlayCard());
        JPanel cards = section(SharedLocale.tr("settings.notify.title"), SharedLocale.tr("settings.notify.desc"));
        JCheckBox support = new JCheckBox(SharedLocale.tr("settings.notify.support"), true);
        support.setEnabled(false);
        support.setOpaque(false);
        cards.add(support, "gaptop 8, wmin 0");
        cards.add(LookUi.body(SharedLocale.tr("settings.notify.supportNote"), true), "gapleft 26, wmin 0");
        for (String key : NotifyPrefs.ALL) {
            JCheckBox c = new JCheckBox(SharedLocale.tr("settings." + key), NotifyPrefs.on(key));
            // 22.12.2026: найдовший напис у вікно не влазив, а прапорець без html рядка не переносить
            if (NotifyPrefs.WINDOWS.equals(key)) c.setText("<html><div style='width:390px'>" + c.getText() + "</div></html>");
            c.setOpaque(false);
            notifyChecks.put(key, c);
            cards.add(c, "gaptop 6, wmin 0");
            if (NotifyPrefs.JOIN_ASK.equals(key)) cards.add(LookUi.body(SharedLocale.tr("settings.notify.joinAskNote"), true), "gapleft 26, wmin 0");
        }
        p.add(cards);
        JPanel sound = section(SharedLocale.tr("settings.notify.soundTitle"), null);
        notifySoundCheck.setSelected(com.gummer.launcher.prefs.LauncherPrefs.getBoolean(Toasts.SOUND, true));
        notifySoundCheck.setOpaque(false);
        sound.add(notifySoundCheck, "gaptop 6, wmin 0");
        p.add(sound);
        return p;
    }

    /**
     * 1.36.3 (19.11.2026, власник): плитка «Оновлення Java». Перемикач автооновлення (зберігається кнопкою «Зберегти»)
     * і список Java: лаунчера та кожна встановлена Java гри, версія, чи є нова, «Оновити» / «Відкатити» (діють одразу).
     * Логіка: {@link com.gummer.launcher.util.JavaUpdates}.
     */
    private JPanel createJavaUpdatesCard() {
        JPanel card = section(SharedLocale.tr("settings.javaUpd.title"), SharedLocale.tr("settings.javaUpd.desc"));
        javaAutoUpdateCheck.setOpaque(false);
        card.add(javaAutoUpdateCheck, "gaptop 6");
        final JTextArea offNote = LookUi.body(SharedLocale.tr("settings.javaUpd.autoOff"), true);
        offNote.setForeground(LookTheme.palette().warn);
        card.add(offNote, "gaptop 2, wmin 0, hidemode 3");
        javaAutoUpdateCheck.addItemListener(e -> offNote.setVisible(!javaAutoUpdateCheck.isSelected()));
        SwingUtilities.invokeLater(() -> offNote.setVisible(!javaAutoUpdateCheck.isSelected()));
        final JPanel rows = new JPanel(Mig.of("insets 0, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        rows.setOpaque(false);
        card.add(rows, "gaptop 10, wmin 0");
        reloadJavaRows(rows);
        return card;
    }

    private void reloadJavaRows(final JPanel rows) {
        rows.removeAll();
        // 14.12.2026: крапки, що біжать, замість статичного «Перевіряю версії…»
        com.gummer.launcher.look.Loading.Dots wait = new com.gummer.launcher.look.Loading.Dots();
        wait.setForeground(com.gummer.launcher.look.LookTheme.palette().text2);
        wait.busy(SharedLocale.tr("settings.javaUpd.loading").replaceAll("[.\u2026]+$", ""));
        rows.add(wait, "wmin 0");
        rows.revalidate();
        rows.repaint();
        launcher.getExecutor().submit(() -> {
            final java.util.List<com.gummer.launcher.util.JavaUpdates.Entry> list = com.gummer.launcher.util.JavaUpdates.list(launcher);
            SwingUtilities.invokeLater(() -> {
                rows.removeAll();
                for (com.gummer.launcher.util.JavaUpdates.Entry e : list) rows.add(javaRow(rows, e), "wmin 0");
                rows.revalidate();
                rows.repaint();
                // 19.11.2026 (власник: «Знову багато місця в кінці списку джав»): тексти з переносом рахували висоту
                // до того, як отримали ширину; розкласти сторінку ще раз, як у вікні «Збірка»
                InstanceManageDialog.relayoutLater(rows);
            });
            return null;
        });
    }

    private JPanel javaRow(final JPanel rows, final com.gummer.launcher.util.JavaUpdates.Entry e) {
        JPanel r = new JPanel(Mig.of("insets 0, gap 8 2, fillx", "[grow,fill][][]", "[][]"));
        r.setOpaque(false);
        String title = e.isLauncher() ? SharedLocale.tr("settings.javaUpd.launcher")
                : SharedLocale.tr("settings.javaUpd.game", e.component);
        JLabel name = new JLabel(title + "   " + e.installed);
        name.setFont(Fonts.derive(name.getFont(), Font.BOLD));

        String status;
        boolean warn = false;
        if (e.isLauncher() && e.external) {
            status = SharedLocale.tr("settings.javaUpd.external");
        } else if (e.latest == null) {
            status = SharedLocale.tr("settings.javaUpd.unknown");
        } else if (e.updateAvailable) {
            status = SharedLocale.tr("settings.javaUpd.newer", e.latest);
            warn = true;
        } else {
            status = SharedLocale.tr("settings.javaUpd.upToDate");
        }
        if (e.pinned) status = SharedLocale.tr("settings.javaUpd.pinned") + (e.updateAvailable ? ". " + status : "");
        if (!e.isLauncher()) {
            status += "\n" + (e.usedBy.isEmpty() ? SharedLocale.tr("settings.javaUpd.unused")
                    : SharedLocale.tr("settings.javaUpd.usedBy", String.join(", ", e.usedBy)));
        }
        final JTextArea info = LookUi.body(status, true);
        if (warn) info.setForeground(LookTheme.palette().warn);

        final JButton upd = new JButton(SharedLocale.tr("settings.javaUpd.update"));
        final JButton rb = new JButton(SharedLocale.tr("settings.javaUpd.rollback"));
        LookUi.secondary(upd);
        LookUi.secondary(rb);
        upd.setEnabled(e.canUpdate && (e.updateAvailable || e.pinned));
        if (e.isLauncher()) {
            rb.setEnabled(false);
            rb.setToolTipText(SharedLocale.tr("settings.javaUpd.launcherNoRollback"));
        } else {
            rb.setEnabled(e.canRollback);
            rb.setToolTipText(e.canRollback ? SharedLocale.tr("settings.javaUpd.rollbackTip", e.prevVersion)
                    : SharedLocale.tr("settings.javaUpd.noRollback"));
        }

        upd.addActionListener(a -> {
            upd.setEnabled(false);
            rb.setEnabled(false);
            info.setText(SharedLocale.tr("settings.javaUpd.updating", 0));
            launcher.getExecutor().submit(() -> {
                try {
                    if (e.isLauncher()) {
                        // вікно «Оновлюю лаунчер», далі лаунчер закривається сам; false: оновлювати нічого
                        if (!com.gummer.launcher.util.LauncherJreUpdate.startNow(launcher, ConfigurationDialogFlat.this)) {
                            SwingUtilities.invokeLater(() -> reloadJavaRows(rows));
                        }
                    } else {
                        com.gummer.launcher.util.JavaUpdates.update(launcher, e.component, e.os, pct ->
                                SwingUtilities.invokeLater(() -> info.setText(SharedLocale.tr("settings.javaUpd.updating", pct))));
                        SwingUtilities.invokeLater(() -> reloadJavaRows(rows));
                    }
                } catch (Exception ex) {
                    javaActionFailed(rows, ex);
                }
                return null;
            });
        });
        rb.addActionListener(a -> {
            upd.setEnabled(false);
            rb.setEnabled(false);
            launcher.getExecutor().submit(() -> {
                try {
                    com.gummer.launcher.util.JavaUpdates.rollback(launcher, e.component, e.os);
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(ConfigurationDialogFlat.this,
                                SharedLocale.tr("settings.javaUpd.rolledBack", e.prevVersion),
                                SharedLocale.tr("settings.javaUpd.title"), JOptionPane.INFORMATION_MESSAGE);
                        reloadJavaRows(rows);
                    });
                } catch (Exception ex) {
                    javaActionFailed(rows, ex);
                }
                return null;
            });
        });

        r.add(name, "wmin 0");
        r.add(upd, "spany 2, aligny center, h 30!");
        r.add(rb, "spany 2, aligny center, h 30!, wrap");
        r.add(info, "wmin 0");
        return r;
    }

    private void javaActionFailed(final JPanel rows, final Exception ex) {
        java.util.logging.Logger.getLogger(ConfigurationDialogFlat.class.getName())
                .log(java.util.logging.Level.WARNING, "Java update action failed", ex);
        final String msg = ex instanceof com.gummer.launcher.util.JavaUpdates.InUseException
                ? SharedLocale.tr("settings.javaUpd.inUse")
                : SharedLocale.tr("settings.javaUpd.failed", String.valueOf(ex.getMessage()));
        SwingUtilities.invokeLater(() -> {
            JOptionPane.showMessageDialog(ConfigurationDialogFlat.this, msg, SharedLocale.tr("settings.javaUpd.title"),
                    JOptionPane.WARNING_MESSAGE);
            reloadJavaRows(rows);
        });
    }

    /**
     * 21.12.2026 (гаммер: «Все що не показувати треба вивести в налаштування - "Приватність". Не показувати друзів, ітд -
     * все де є такі перемикачі»): усі перемикачі «що бачать інші» в одному місці. Діють одразу (на сервері), кнопка
     * «Зберегти» для них не потрібна; ті самі перемикачі лишаються і там, де були (профіль, чат, стрічка).
     */
    private JPanel createPrivacyPage() {
        JPanel p = page();
        JPanel play = section(SharedLocale.tr("settings.privacy.playTitle"), SharedLocale.tr("settings.privacy.playDesc"));
        final JCheckBox playing = new JCheckBox(SharedLocale.tr("friends.showPlaying"), com.gummer.launcher.account.Friends.showPlaying());
        playing.setOpaque(false);
        playing.addActionListener(e -> com.gummer.launcher.prefs.LauncherPrefs.set(com.gummer.launcher.account.Friends.SHOW_PLAYING, playing.isSelected()));
        play.add(playing, "gaptop 6, wmin 0");
        p.add(play);
        JPanel acc = section(SharedLocale.tr("settings.privacy.accountTitle"), SharedLocale.tr("settings.privacy.accountDesc"));
        p.add(acc);
        if (com.gummer.launcher.account.ServerAccount.saved() == null) {
            acc.add(LookUi.body(SharedLocale.tr("settings.privacy.needLogin"), true), "gaptop 6, wmin 0");
            return p;
        }
        final JCheckBox online = new JCheckBox(SharedLocale.tr("settings.privacy.hideOnline"));
        final JCheckBox feed = new JCheckBox(SharedLocale.tr("community.feed.show"));
        final JCheckBox friends = new JCheckBox(SharedLocale.tr("settings.privacy.friends"));
        final JCheckBox recent = new JCheckBox(SharedLocale.tr("settings.privacy.recent"));
        final String[] walls = {com.gummer.launcher.account.Profile.WALL_ALL, com.gummer.launcher.account.Profile.WALL_FRIENDS, com.gummer.launcher.account.Profile.WALL_OFF};
        final JComboBox<String> wall = new JComboBox<String>();
        for (String w : walls) wall.addItem(SharedLocale.tr("settings.privacy.wall." + w));
        final JLabel state = new JLabel(SharedLocale.tr("settings.privacy.loading"));
        state.setForeground(LookTheme.palette().text3);
        for (JCheckBox c : new JCheckBox[]{online, feed, friends, recent}) {
            c.setOpaque(false);
            c.setEnabled(false);
            acc.add(c, "gaptop 6, wmin 0");
        }
        JPanel wallRow = new JPanel(Mig.of("insets 0, gap 8 0", "[][]", ""));
        wallRow.setOpaque(false);
        wallRow.add(label(SharedLocale.tr("settings.privacy.wall")));
        wall.setEnabled(false);
        wallRow.add(wall, "h 30!");
        acc.add(wallRow, "gaptop 8, wmin 0");
        // 21.12.2026: кому видно соцмережі в профілі
        final String[] socs = {com.gummer.launcher.account.Profile.SOC_AUTO, com.gummer.launcher.account.Profile.SOC_ALL, com.gummer.launcher.account.Profile.SOC_FRIENDS, com.gummer.launcher.account.Profile.SOC_OFF};
        final JComboBox<String> soc = new JComboBox<String>();
        for (String w : socs) soc.addItem(SharedLocale.tr("settings.privacy.soc." + w));
        // 23.12.2026: довгий варіант («YouTube та Twitch бачать усі, ...») поруч з підписом вилазив за картку, тож список під підписом
        JPanel socRow = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6", "[]", ""));
        socRow.setOpaque(false);
        socRow.add(label(SharedLocale.tr("settings.privacy.soc")));
        soc.setEnabled(false);
        socRow.add(soc, "h 30!, wmin 0");
        acc.add(socRow, "gaptop 8, wmin 0");
        acc.add(state, "gaptop 6, wmin 0");
        CommunityDock.background(() -> new Object[]{com.gummer.launcher.account.Community.me().hideOnline, com.gummer.launcher.account.Feed.load(0).on,
                com.gummer.launcher.account.Profile.mine(true)}, r -> {
            com.gummer.launcher.account.Profile.Mine m = (com.gummer.launcher.account.Profile.Mine) r[2];
            online.setSelected((Boolean) r[0]);
            feed.setSelected((Boolean) r[1]);
            friends.setSelected(m.friends);
            recent.setSelected(m.recent);
            wall.setSelectedIndex(Math.max(0, java.util.Arrays.asList(walls).indexOf(m.wall)));
            soc.setSelectedIndex(Math.max(0, java.util.Arrays.asList(socs).indexOf(m.socShow)));
            for (JComponent c : new JComponent[]{online, feed, friends, recent, wall, soc}) c.setEnabled(true);
            state.setText(SharedLocale.tr("settings.privacy.now"));
            privacyApply(online, () -> com.gummer.launcher.account.Community.setHideOnline(online.isSelected()));
            privacyApply(feed, () -> com.gummer.launcher.account.Feed.setOn(feed.isSelected()));
            privacyApply(friends, () -> com.gummer.launcher.account.Profile.privacy(friends.isSelected(), null, null));
            privacyApply(recent, () -> com.gummer.launcher.account.Profile.privacy(null, null, recent.isSelected()));
            final int[] was = {wall.getSelectedIndex()};
            wall.addActionListener(e -> {
                final int i = wall.getSelectedIndex();
                if (i == was[0] || i < 0) return;
                CommunityDock.background(() -> {
                    com.gummer.launcher.account.Profile.privacy(null, walls[i], null);
                    return null;
                }, x -> was[0] = i, ex -> {
                    wall.setSelectedIndex(was[0]);
                    CommunityDock.toastError(ex);
                });
            });
            final int[] socWas = {soc.getSelectedIndex()};
            soc.addActionListener(e -> {
                final int i = soc.getSelectedIndex();
                if (i == socWas[0] || i < 0) return;
                CommunityDock.background(() -> {
                    com.gummer.launcher.account.Profile.socShow(socs[i]);
                    return null;
                }, x -> socWas[0] = i, ex -> {
                    soc.setSelectedIndex(socWas[0]);
                    CommunityDock.toastError(ex);
                });
            });
        }, ex -> state.setText(CommunityDock.errorText(ex)));
        return p;
    }

    private interface PrivacyCall {
        void run() throws Exception;
    }

    /** Перемикач приватності діє одразу; сервер не прийняв: повертається як був. */
    private static void privacyApply(final JCheckBox c, final PrivacyCall call) {
        c.addActionListener(e -> {
            c.setEnabled(false);
            CommunityDock.background(() -> {
                call.run();
                return null;
            }, r -> c.setEnabled(true), ex -> {
                c.setSelected(!c.isSelected());
                c.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
    }

    /** Сторінка розділу: картки одна під одною. */
    private static JPanel page() {
        JPanel p = new JPanel(Mig.of("insets 0 0 14 4, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        return p;
    }

    private static JScrollPane scroll(JPanel page) {
        // ширина сторінки йде за вікном, прокрутка лише вертикальна
        JPanel track = new ScrollTrack(new BorderLayout());
        track.setOpaque(false);
        track.add(page, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(track, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        return sp;
    }

    /** Панель, що в прокрутці тягнеться по ширині (без горизонтальної прокрутки). */
    private static final class ScrollTrack extends JPanel implements Scrollable {
        ScrollTrack(LayoutManager l) {
            super(l);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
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

    // ---------------------------------------------------------- Видалення (1.36.3)

    /**
     * Дві червоні кнопки (19.11.2026, власник: «кнопку (червону, щоб випадково не натиснули) ... щоб гравець не мусів
     * все руками чистити»). Від випадкового натискання: червоний контур замість заливки, вікно підтвердження з
     * розміром, кнопка «Видалити» вмикається лише після галочки «Розумію, що це не можна скасувати». Що саме
     * видаляється: {@link com.gummer.launcher.util.Uninstall}.
     */
    private JPanel createDangerCard() {
        JPanel c = section(SharedLocale.tr("settings.danger.title"), SharedLocale.tr("settings.danger.desc"));
        JButton builds = LookUi.danger(new JButton(SharedLocale.tr("settings.danger.builds")));
        JButton all = LookUi.danger(new JButton(SharedLocale.tr("settings.danger.all")));
        JPanel row = new JPanel(Mig.of("insets 0, gap 8 8", "", ""));
        row.setOpaque(false);
        row.add(builds);
        row.add(all);
        c.add(row, "gaptop 8, growx 0");
        builds.addActionListener(e -> askDelete(false));
        all.addActionListener(e -> askDelete(true));
        return c;
    }

    private void askDelete(boolean everything) {
        if (com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0) {
            JOptionPane.showMessageDialog(this, SharedLocale.tr("settings.danger.gameRunning"),
                    SharedLocale.tr("settings.danger.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        // 28.11.2026: вікно одразу, розмір і план рахуються в ньому; видалення з лічильником і помилкою в лог (DeleteDialog)
        final File base = launcher.getBaseDir();
        DeleteDialog.show(this, launcher, everything, () -> {
            if (!everything) return com.gummer.launcher.util.Uninstall.builds(base, false);
            com.gummer.launcher.util.Uninstall.Plan plan = com.gummer.launcher.util.Uninstall.everything(base, bootstrapDirFor(base), ownAppDir(base));
            com.gummer.launcher.util.Uninstall.addLinuxShortcuts(plan);
            com.gummer.launcher.util.Uninstall.addWindowsShortcut(plan);
            return plan;
        }, everything ? null : new File(base, com.gummer.launcher.manage.Worlds.BACKUPS));
    }

    /** Тека bootstrap.yml у Документах: лише якщо вона вказує саме на цю теку даних (портативний лаунчер чужу не чіпає). */
    private static File bootstrapDirFor(File base) {
        try {
            File boot = new File(com.gummer.launcher.shared.SharedData.getFileChooseDefaultDir(), "GummerCraft");
            File wd = com.gummer.launcher.util.BootCfg.get().getWorkingDirectory();
            if (wd != null && wd.getCanonicalFile().equals(base.getCanonicalFile())) return boot;
        } catch (Exception ignored) {
            // нема bootstrap.yml: нема що прибирати
        }
        return null;
    }

    /** 02.12.2026: «Ярлик на робочому столі»: кнопка ставить (чи перезаписує) GummerCraft.lnk. */
    /**
     * 16.12.2026 (гаммер: «редактор інтерфейсу ... два режими - вкл та викл»): кнопка вмикає редактор у головному
     * вікні (look.UiPlace). Налаштування зберігаються і вікно закривається, як при зміні вигляду.
     */
    private JPanel createUiEditCard() {
        JPanel c = section(SharedLocale.tr("settings.uiedit.title"), SharedLocale.tr("settings.uiedit.desc"));
        com.gummer.launcher.look.UiPlace place = com.gummer.launcher.look.UiPlace.current();
        if (place == null || !place.canEdit()) {
            // 17.12.2026: на столі редактора немає, лише в збірці
            c.add(LookUi.body(SharedLocale.tr(place == null ? "settings.uiedit.pickBuild"
                    : place.buildLocked() ? "uiedit.locked" : place.onAddPage() ? "uiedit.addPage" : "settings.uiedit.pickBuild"), true), "gaptop 6, wmin 0");
            return c;
        }
        JButton go = new JButton(SharedLocale.tr("settings.uiedit.open"));
        LookUi.secondary(go);
        go.addActionListener(e -> {
            save(); // зберігає всі налаштування і закриває діалог
            SwingUtilities.invokeLater(() -> {
                com.gummer.launcher.look.UiPlace p = com.gummer.launcher.look.UiPlace.current();
                if (p != null) p.startEdit();
            });
        });
        c.add(go, "growx 0, gaptop 8");
        return c;
    }

    /** 25.12.2026 (гаммер: «Вставляй в лаунчер сторінку гк хоста, але поки лише з доступом за ключем»): ключ перевіряє сервіс, у лаунчері його немає. */
    private JPanel createHostCard() {
        final JPanel c = section(SharedLocale.tr("host.keyTitle"), SharedLocale.tr("host.keyText"));
        final JTextField key = new JTextField();
        key.putClientProperty("JTextField.placeholderText", SharedLocale.tr("host.keyHint"));
        key.getAccessibleContext().setAccessibleName(SharedLocale.tr("host.keyHint"));
        final JTextArea status = LookUi.body(" ", true);
        final boolean[] open = {com.gummer.launcher.manage.ServerMaker.open()};
        status.setText(SharedLocale.tr("host.keyDone"));
        status.setVisible(open[0]);
        key.setVisible(!open[0]);
        final JButton go = LookUi.secondary(new JButton(SharedLocale.tr(open[0] ? "host.open" : "host.keyGo")));
        final Runnable run = () -> {
            if (open[0]) {
                HostWindow.open(this, null, null);
                return;
            }
            final String k = key.getText().trim();
            if (k.isEmpty() || !go.isEnabled() || !CommunityDock.needLogin()) return;
            go.setEnabled(false);
            CommunityDock.background(() -> {
                com.gummer.launcher.manage.HostApi.key(k);
                return true;
            }, ok -> {
                open[0] = com.gummer.launcher.manage.ServerMaker.open();
                go.setEnabled(true);
                key.setVisible(!open[0]);
                if (open[0]) go.setText(SharedLocale.tr("host.open"));
                status.setText(SharedLocale.tr(open[0] ? "host.keyDone" : "host.failed"));
                status.setVisible(true);
                c.revalidate();
            }, e -> {
                go.setEnabled(true);
                status.setText(HostWindow.failText(e));
                status.setVisible(true);
                c.revalidate();
            });
        };
        go.addActionListener(e -> run.run());
        key.addActionListener(e -> run.run());
        c.add(key, "gaptop 6, h 32!, wmin 0, hidemode 3");
        c.add(status, "gaptop 4, wmin 0, hidemode 3");
        c.add(go, "growx 0, gaptop 8");
        return c;
    }

    private JPanel createShortcutCard() {
        JPanel c = section(SharedLocale.tr("settings.shortcut.title"), SharedLocale.tr("settings.shortcut.desc"));
        File lnk = com.gummer.launcher.util.DesktopShortcut.file();
        final JButton go = new JButton(SharedLocale.tr(lnk != null && lnk.isFile() ? "settings.shortcut.remake" : "settings.shortcut.make"));
        LookUi.secondary(go);
        final JTextArea status = LookUi.body(" ", true);
        status.setVisible(false);
        go.addActionListener(e -> {
            boolean ok = com.gummer.launcher.util.DesktopShortcut.tryCreate(SharedLocale.tr("shortcut.description"));
            status.setText(SharedLocale.tr(ok ? "settings.shortcut.done" : "settings.shortcut.failed"));
            status.setForeground(ok ? LookTheme.palette().text2 : LookTheme.palette().warn);
            status.setVisible(true);
            if (ok) {
                go.setText(SharedLocale.tr("settings.shortcut.remake"));
                launcher.getConfig().setShortcutOffer(99);
            }
            c.revalidate();
        });
        c.add(go, "growx 0, gaptop 8");
        c.add(status, "gaptop 4, wmin 0, hidemode 3");
        return c;
    }

    /** Розпакований лаунчер з Java, лише якщо цей лаунчер запущено саме з нього. */
    private static File ownAppDir(File base) {
        File app = com.gummer.launcher.util.Uninstall.appDir(base);
        if (app == null) return null;
        try {
            String home = new File(System.getProperty("java.home")).getCanonicalPath() + File.separator;
            return home.startsWith(app.getCanonicalPath() + File.separator) ? app : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Картка розділу з заголовком і (необов'язково) поясненням. */
    private static JPanel section(String title, String desc) {
        JPanel c = LookUi.card("insets 16 18 16 18, wrap 1, gap 0 4, fillx", "[grow,fill]", "");
        c.add(LookUi.title(title, 15f));
        if (desc != null) c.add(LookUi.body(desc, false), "wmin 0");
        return c;
    }

    private static JLabel label(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(LookTheme.palette().text2);
        return l;
    }

    private static void aboutRow(JPanel p, String key, String value) {
        JLabel k = new JLabel(key);
        k.setForeground(LookTheme.palette().text3);
        k.setFont(k.getFont().deriveFont(12f));
        JLabel v = new JLabel(value);
        v.setForeground(LookTheme.palette().text2);
        v.setFont(v.getFont().deriveFont(12f));
        p.add(k);
        p.add(v, "wmin 0, wrap");
    }

    /**
     * Вибір вигляду лаунчера (16.11.2026): Liquid Glass, Класика, Бібліотека. Зміна зберігає налаштування
     * (як вибір мови) і одразу перевідкриває головне вікно в новому вигляді, без перезапуску лаунчера.
     * 28.11.2026 (власник: редизайн у стилі «Гри з другом»): замість випадного списку три плитки з мініатюрою кожного
     * вигляду ({@link LookThumb}); дія та сама.
     */
    private JComponent createLookTiles() {
        final String[] ids = {com.gummer.launcher.FancyLauncher.LOOK_GLASS, com.gummer.launcher.FancyLauncher.LOOK_CLASSIC,
                com.gummer.launcher.FancyLauncher.LOOK_LIBRARY};
        final String[] names = {SharedLocale.tr("options.look.glass"), SharedLocale.tr("options.look.classic"),
                SharedLocale.tr("options.look.library")};
        final String[] subs = {SharedLocale.tr("settings.look.kid.glass"), SharedLocale.tr("settings.look.kid.classic"),
                SharedLocale.tr("settings.look.kid.library")};
        JPanel grid = new JPanel(Mig.of("insets 0, gap 10 10, fillx", "[grow,fill,sg l][grow,fill,sg l][grow,fill,sg l]", "[fill]"));
        grid.setOpaque(false);
        final java.util.List<KidUi.Tile> tiles = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            KidUi.Tile t = new KidUi.Tile(new LookThumb(ids[i]), names[i], subs[i], 150);
            t.setToolTipText(SharedLocale.tr("options.look.tooltip"));
            tiles.add(t);
            grid.add(t, "wmin 0");
        }
        int current = java.util.Arrays.asList(ids).indexOf(config.getLauncherLook());
        KidUi.Tile.radio(tiles, current >= 0 ? current : 0);
        for (int i = 0; i < ids.length; i++) {
            final String chosen = ids[i];
            final KidUi.Tile t = tiles.get(i);
            t.onChange(() -> {
                if (!t.isSelected() || chosen.equals(config.getLauncherLook())) return;
                config.setLauncherLook(chosen);
                save(); // зберігає всі налаштування і закриває діалог
                com.gummer.launcher.FancyLauncher.reopenLauncherWindow(launcher, LauncherFrameFlat.rootFrame);
            });
        }
        return grid;
    }

    /**
     * 28.11.2026: мова плитками з прапором (раніше випадний список). Зміна, як і раніше: мова зберігається, і лаунчер
     * пропонує перезапуск.
     */
    private JComponent createLangTiles() {
        final Lang[] langs = Lang.values();
        JPanel grid = new JPanel(Mig.of("insets 0, gap 10 10, fillx", "[grow,fill,sg g][grow,fill,sg g][grow,fill,sg g]", "[fill]"));
        grid.setOpaque(false);
        final java.util.List<KidUi.Tile> tiles = new ArrayList<>();
        for (Lang l : langs) {
            String by = l.getTranslataor();
            KidUi.Tile t = new KidUi.Tile(new JLabel(new FlagIcon(l, 64, 44)), l.getName(), by == null || by.trim().isEmpty() ? null : by, 150);
            tiles.add(t);
            grid.add(t, "wmin 0");
        }
        Lang now = Lang.getFromName(launcher.getConfig().getLang());
        KidUi.Tile.radio(tiles, Math.max(0, java.util.Arrays.asList(langs).indexOf(now)));
        for (int i = 0; i < langs.length; i++) {
            final Lang l = langs[i];
            final KidUi.Tile t = tiles.get(i);
            t.onChange(() -> {
                if (!t.isSelected() || l == Lang.getFromName(launcher.getConfig().getLang())) return;
                I18n.changeLang(l, launcher);
                save();
                SelfRestart.restartRequiredDialog(
                    ConfigurationDialogFlat.class,
                    SharedLocale.tr("options.needrestartforsuretitle"),
                    SharedLocale.tr("options.needrestartforsure")
                );
            });
        }
        return grid;
    }

    /**
     * 28.11.2026: прапор мови, намальований кодом (файли прапорів 22x16 px, збільшені на плитку були б розмиті).
     * Невідома мова: звичайний файл прапора.
     */
    static final class FlagIcon implements Icon {
        private final Lang lang;
        private final int w, h;

        FlagIcon(Lang lang, int w, int h) {
            this.lang = lang;
            this.w = w;
            this.h = h;
        }

        @Override
        public int getIconWidth() {
            return w;
        }

        @Override
        public int getIconHeight() {
            return h;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(x, y);
            java.awt.geom.RoundRectangle2D frame = new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 10, 10);
            Shape old = g.getClip();
            g.clip(frame);
            if (lang == Lang.UKRAINIAN) {
                g.setColor(new Color(0x0057B7));
                g.fillRect(0, 0, w, h / 2);
                g.setColor(new Color(0xFFD700));
                g.fillRect(0, h / 2, w, h - h / 2);
            } else if (lang == Lang.ENGLISH) {
                // як у файлі en_us: смуги і синій кут з зірками
                for (int i = 0; i < 13; i++) {
                    g.setColor(i % 2 == 0 ? new Color(0xB22234) : Color.WHITE);
                    int y0 = (int) Math.round(h * i / 13.0), y1 = (int) Math.round(h * (i + 1) / 13.0);
                    g.fillRect(0, y0, w, y1 - y0);
                }
                int cw = (int) Math.round(w * .42), ch = (int) Math.round(h * 7 / 13.0);
                g.setColor(new Color(0x3C3B6E));
                g.fillRect(0, 0, cw, ch);
                g.setColor(Color.WHITE);
                for (int r = 0; r < 4; r++) {
                    for (int k = 0; k < 5; k++) {
                        double sx = cw * (k + .5 + (r % 2) * .5) / 5.5, sy = ch * (r + .6) / 4.4;
                        if (sx < cw - 2) g.fill(new java.awt.geom.Ellipse2D.Double(sx - 1.5, sy - 1.5, 3, 3));
                    }
                }
            } else {
                ImageIcon icon = flagIcons.get(lang);
                if (icon != null) g.drawImage(icon.getImage(), 0, 0, w, h, null);
            }
            g.setClip(old);
            com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 10, null, new Color(0, 0, 0, 60));
            g.dispose();
        }
    }

    /**
     * 28.11.2026: мініатюра вигляду лаунчера на плитці: схема головного вікна кожного вигляду, намальована кодом
     * (не знімок: знімок справжнього вікна залежав би від фону вибраної збірки і мови), звірено зі знімками справжніх
     * вікон 28.11. Скло: напівпрозора панель зліва з кольоровими кнопками і великий «ЗАПУСК»; Класика: суцільна панель
     * зліва і смуга знизу з «Грати»; Бібліотека: кнопки зверху, «Грати» ліворуч і стрічка карток збірок знизу.
     */
    static final class LookThumb extends JComponent {
        private final String look;

        LookThumb(String look) {
            this.look = look;
            setPreferredSize(new Dimension(120, 74));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            LookTheme.Palette p = LookTheme.of(look);
            int w = getWidth(), h = getHeight();
            java.awt.geom.RoundRectangle2D frame = new java.awt.geom.RoundRectangle2D.Double(0, 0, w - 1, h - 1, 12, 12);
            Shape old = g.getClip();
            g.clip(frame);
            Color acc = p.accent;
            // спільне: фон збірки (небо, море, берег) на все вікно, як у справжніх вікнах
            g.setPaint(new GradientPaint(0, 0, new Color(0x8FB8DE), 0, h * .55f, new Color(0xC9DCEB)));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(0x4F7FA6));
            g.fillRect(0, (int) (h * .55), w, h);
            g.setColor(new Color(0x8A6A45));
            g.fillPolygon(new int[]{(int) (w * .55), (int) (w * .75), w, w}, new int[]{h, (int) (h * .58), (int) (h * .58), h}, 4);
            g.setColor(Color.WHITE);
            Color green = new Color(0x3C8A2A);
            if (p.glass()) {
                // напівпрозора панель зліва зі списком і кольоровими кнопками, лого вгорі, великий «ЗАПУСК» праворуч унизу
                g.setColor(new Color(40, 44, 50, 200));
                g.fillRect(0, 0, 30, h);
                g.setColor(new Color(255, 255, 255, 70));
                for (int i = 0; i < 5; i++) g.fillRoundRect(3, 5 + i * 8, 24, 5, 3, 3);
                g.setColor(new Color(0x2AA1E8));
                g.fillRoundRect(3, h - 24, 24, 5, 2, 2);
                g.setColor(new Color(0x5865F2));
                g.fillRoundRect(3, h - 17, 24, 5, 2, 2);
                g.setColor(new Color(0xF5D90A));
                g.fillRoundRect(3, h - 10, 24, 5, 2, 2);
                g.setColor(Color.WHITE);
                g.fillRoundRect(w / 2 - 6, 5, 28, 6, 2, 2);
                g.setColor(new Color(0x5DB436));
                g.fillRoundRect(w - 30, h - 16, 26, 12, 3, 3);
            } else if (p.library()) {
                // кнопки зверху, «Грати» ліворуч унизу, стрічка карток збірок під ним
                g.setColor(new Color(20, 22, 26, 210));
                for (int i = 0; i < 4; i++) g.fillRoundRect(4 + i * 11, 4, 9, 6, 2, 2);
                for (int i = 0; i < 3; i++) g.fillRoundRect(w - 46 + i * 14, 4, 12, 6, 2, 2);
                g.setColor(Color.WHITE);
                g.fillRoundRect(5, h - 36, 24, 5, 2, 2);
                g.setColor(green);
                g.fillRoundRect(5, h - 28, 22, 8, 3, 3);
                g.setColor(new Color(15, 16, 19, 200));
                g.fillRect(0, h - 15, w, 15);
                Color[] art = {new Color(0x6CC24A), new Color(0x9C6B43), new Color(0x5AA9E6), new Color(0xE3B24F), new Color(0x8A94A6), new Color(0x2E7D4F), new Color(0x9B5DE5)};
                int cw = (w - 8) / 7;
                for (int k = 0; k < 7; k++) {
                    g.setColor(art[k]);
                    g.fillRoundRect(4 + k * cw, h - 12, cw - 2, 9, 2, 2);
                }
                com.gummer.launcher.look.Edge.pill(g, 4 + 4 * cw, h - 12, cw - 1, 10, 2, null, Color.WHITE);
            } else {
                // суцільна темна панель зліва зі списком, смуга знизу з «Грати» праворуч, кнопки вгорі праворуч
                g.setColor(p.surface);
                g.fillRect(0, 0, 32, h);
                g.fillRect(32, h - 14, w - 32, 14);
                g.setColor(p.line);
                g.drawLine(32, 0, 32, h);
                g.setColor(p.surface3);
                for (int i = 0; i < 6; i++) g.fillRoundRect(4, 5 + i * 9, 24, 5, 2, 2);
                g.setColor(green);
                g.fillRoundRect(w - 26, h - 12, 22, 10, 3, 3);
                g.setColor(new Color(20, 22, 26, 220));
                for (int i = 0; i < 4; i++) g.fillRoundRect(w - 52 + i * 12, 4, 10, 6, 2, 2);
                g.setColor(Color.WHITE);
                g.fillRoundRect(w / 2 - 2, 9, 26, 6, 2, 2);
            }
            g.setClip(old);
            g.setColor(new Color(0, 0, 0, 70));
            g.draw(frame);
            g.dispose();
        }
    }

    public void save() {
        mapper.copyFromSwing();
        if (config.getMaxMemory() != initialMaxMemory) config.setMemoryChosen(true);
        config.setJavaRuntime((JavaRuntime) jvmRuntime.getSelectedItem());
        com.gummer.launcher.discord.DiscordPresence.setEnabled(config.isDiscordPresence());
        for (java.util.Map.Entry<String, JCheckBox> e : notifyChecks.entrySet()) com.gummer.launcher.prefs.LauncherPrefs.set(e.getKey(), e.getValue().isSelected());
        com.gummer.launcher.prefs.LauncherPrefs.set(Toasts.SOUND, notifySoundCheck.isSelected());
        if (chatTrCheck.isSelected() != com.gummer.launcher.prefs.LauncherPrefs.getBoolean(com.gummer.launcher.manage.DescTranslate.CHAT_ON, true)) {
            com.gummer.launcher.prefs.LauncherPrefs.set(com.gummer.launcher.manage.DescTranslate.CHAT_ON, chatTrCheck.isSelected());
            com.gummer.launcher.account.Community.redraw(); // чат, закріплене і цитати одразу
        }
        if (overlayKey != null) {
            com.gummer.launcher.prefs.LauncherPrefs.set(GameOverlay.ON, overlayCheck.isSelected());
            com.gummer.launcher.prefs.LauncherPrefs.set(GameOverlay.KEY, overlayKey.toString());
        }

        Persistence.commitAndForget(config);
        dispose();
    }

    static class JavaRuntimeFileFilter extends FileFilter {
        @Override
        public boolean accept(File f) {
            return f.isDirectory() || f.getName().startsWith("java") && f.canExecute();
        }

        @Override
        public String getDescription() {
            return "Java runtime executables";
        }
    }

    static {
        // Assuming Lang has a method or field that returns a code or name in lowercase
        for (Lang lang : Lang.values()) {
            // Replace getCode() with the appropriate method or use lang.name().toLowerCase()
            String langCode = lang.getId(); // or: lang.name().toLowerCase()
            String iconPath = "ui/icon/color/" + langCode + ".png";
            // Load the image icon from resources (make sure the resource exists)
            ImageIcon icon = new ImageIcon(
                Objects.requireNonNull(
                    SwingExtras.readIconImage(Launcher.class, iconPath),
                    "Icon resource not found: " + iconPath
                )
            );
            flagIcons.put(lang, icon);
        }
    }


}
