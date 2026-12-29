package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.AccountCache;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.account.ServerAccount.AccountException;
import com.gummer.launcher.account.ServerAccount.Login;
import com.gummer.launcher.account.ServerAccount.Target;
import com.gummer.launcher.support.SupportService;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.AccountList;
import com.skcraft.launcher.auth.OfflineSession;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.UserType;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.swing.SwingHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.formdev.flatlaf.util.UIScale;
import lombok.extern.java.Log;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 1.33: вікно «Акаунт сервера» (кнопка «Мої акаунти» внизу головного вікна). Повністю необов'язкове:
 * грати можна з будь-яким локальним акаунтом, як і раніше.
 *
 * <p>Не увійшов: вкладки «Вхід» і «Реєстрація» (нік і пароль як на сервері, правила AuthMe), «Забув пароль?»
 * відкриває форму підтримки з готовим текстом (пароль скидають адміни вручну). Увійшов: нік, підказка, як
 * зайти на сервер, і два скіни окремо: StalDayZ і GummerCraft (PNG 64x64, класичні або тонкі руки).</p>
 *
 * <p>Мережа: {@link ServerAccount}. Пароль не зберігається, лише токен.</p>
 */
@Log
public class ServerAccountDialog extends com.gummer.launcher.look.SizedDialog {

    private static final String HELP_BOT = "https://t.me/gummerCraft_help_bot";
    /** Як allowedNicknameCharacters і довжина ніка в AuthMe StalDayZ. */
    private static final Pattern NICK = Pattern.compile("[a-zA-Z0-9_а-яА-Я]{3,16}");
    private static final Pattern PASSWORD = Pattern.compile("[!-~]{5,30}");

    private static ServerAccountDialog open;
    /**
     * 29.12.2026 (гаммер: «Коли "додати аккаунт" ... треба щоб відкривалось нове, схоже»): вікно «Додати акаунт» поверх
     * кабінету {@code home}, лише форма. null: це саме вікно акаунта.
     */
    private final ServerAccountDialog home;

    private final Launcher launcher;
    private final ServerAccount api;
    private final SupportService support;
    private final Supplier<Instance> selectedInstance;
    private final Runnable onChange;
    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);
    /**
     * Увійшов: дві сторінки, «cabinet» (особистий кабінет) і «skins» (два скіни). Бажаний розмір лише за сторінкою, яку
     * видно: інакше кабінет ріс би через вищі скіни.
     */
    private final CardLayout inner = new CardLayout() {
        @Override
        public Dimension preferredLayoutSize(Container p) {
            for (Component c : p.getComponents()) if (c.isVisible()) return c.getPreferredSize();
            return super.preferredLayoutSize(p);
        }
    };
    private final JPanel accountCard = new JPanel(inner);
    /** Панелі скінів поточного входу: перед закриттям питаємо про вибраний, але не завантажений скін. */
    private final List<SkinPanel> skinPanels = new ArrayList<SkinPanel>();
    /** 24.12.2026: ряд плащів під скінами або null, доки сторінки скінів немає. */
    private CapeShelf capes;
    private JPanel capesCard;

    static {
        com.gummer.launcher.account.Cosmetics.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (open != null) open.fillCapes();
        }));
    }

    /** Прикраси змінились (купив, вдягнув у «Прикрасах», відповів сервер). */
    private void fillCapes() {
        if (capes == null || !capes.fill(com.gummer.launcher.account.Cosmetics.mineNow())) return;
        capesCard.setVisible(capes.isVisible());
        SwingUtilities.invokeLater(this::growSkins);
    }
    private boolean openSkins;
    /** 29.11.2026: сторінка скінів показана; розмір вікна кабінету до переходу на неї (повертається «Назад»). */
    private boolean onSkins;
    private Dimension cabinetSize;
    /** Розмір вікна з конструктора (під екран): {@link #fitContent} збільшує від нього, а не від уже збільшеного. */
    private Dimension baseSize;
    private JPanel skinsPage;
    /** 18.12.2026 (тікет #477): місце під пораду «скін на іншому ніку» ({@link #refreshNickTip}). */
    private JPanel nickTip;
    /** Вхід, для якого сторінку скінів буде побудовано при першому показі. */
    private Login skinsLogin;
    /** Закрито: відповіді, що прийшли пізніше, не чіпають вікно. Не isDisplayable(): швидка відповідь могла прийти
     *  ще до першого показу вікна і губилась (голова в кабінеті на пробі 13.11). */
    private volatile boolean closed;
    /** 22.12.2026: кнопки до розділів панелі «Спільнота» або null, поки входу немає. */
    private JButton toFriends, toMail;
    private final Runnable tabsListener = () -> SwingUtilities.invokeLater(this::updateLinks);
    /**
     * 29.11.2026 (власник: «бачу як контент підвантажується на очах та скаче»): кабінет, голова, фігурка і скіни
     * беруться з {@link AccountCache} одразу при побудові; свіже приходить у фоні і міняє лише вміст.
     */
    private final Runnable cacheListener = () -> SwingUtilities.invokeLater(this::fromCache);
    /** Час у збірках прийшов з сервера: картка перебудовується, лише коли числа справді інші. */
    private final Runnable hoursListener = () -> SwingUtilities.invokeLater(this::freshHours);
    private String shownHours = "";
    private JLabel headLabel;
    private String headNick;
    private JLabel figureLabel;
    private JPanel cabinetBody;
    /** 18.12.2026: «Мій профіль» зверху кабінету, одна на вхід (кабінет перебудовується, вона лишається). */
    private ProfileBadges.Mine myProfile;
    /** Що зараз показано (щоб однакові дані не перебудовували вікно). */
    private JsonNode shownProfile;
    private java.awt.image.BufferedImage shownOwn;
    private boolean cabinetFailed;

    // вхід
    private final JTextField loginNick = new JTextField(18);
    private final JPasswordField loginPass = new JPasswordField(18);
    private final JButton loginButton = new JButton(tr("serverAccount.login"));
    private final JLabel loginStatus = com.gummer.launcher.look.Loading.autoDots(new Wrapped()); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
    /** 05.12.2026: вхід через ліцензію Minecraft ({@link com.gummer.launcher.account.MicrosoftGc}). */
    private final JButton msButton = new JButton(tr("serverAccount.ms.button"));
    /** 27.12.2026: «Запам'ятати на цьому ПК», одна галочка на вхід і реєстрацію. */
    private final JCheckBox keep = new JCheckBox(tr("serverAccount.keep"), true);
    /** Акаунти цього ПК під плитками «Увійти» і «Створити акаунт». */
    private JPanel known;
    /** «Назад до кабінету»: «Додати інший акаунт» відкрили, не вийшовши з теперішнього. */
    private JButton backIn;
    /** Перемкнути форму без входу на «Увійти». */
    private Runnable toLogin;
    // реєстрація
    private final JTextField regNick = new JTextField(18);
    private final JPasswordField regPass = new JPasswordField(18);
    /** 06.12.2026: перемкнути форму без входу на «Створити акаунт» (з «Такого акаунта немає»). */
    private Runnable toRegister;
    private final JPasswordField regPass2 = new JPasswordField(18);
    private final JButton regButton = new JButton(tr("serverAccount.register"));
    private final JLabel regStatus = new JLabel(" ");

    /**
     * @param onChange викликається після входу, виходу, нового скіна і закриття вікна (плашка акаунта в головному вікні)
     */
    public static void showFor(Window owner, Launcher launcher, SupportService support, Supplier<Instance> selectedInstance, Runnable onChange) {
        showFor(owner, launcher, support, selectedInstance, onChange, false);
    }

    /**
     * 29.11.2026 (власник: «перша підгрузка занадто довга - на секунду немає ніякої інформації. нехай підгрузка розділу
     * "аккаунт на гаммеркрафті" відбувається під час запуску лаунчера»): вікно будується наперед, невидимим, через кілька
     * секунд після появи головного вікна (дані вже в {@link AccountCache} з диска і сервера). Перше відкриття лише
     * показує готове вікно. Закриття вікно ховає, а не руйнує ({@link #closeAsked}), тож наступні теж миттєві. Нове
     * головне вікно (після гри, зміна вигляду) руйнує старе разом з цим, і тоді воно будується знову.
     */
    public static void prebuild(Window owner, Launcher launcher, SupportService support, Supplier<Instance> selectedInstance, Runnable onChange) {
        if (open != null && open.isDisplayable() && open.getOwner() == owner) return;
        if (owner == null || !owner.isDisplayable()) return;
        long t0 = System.nanoTime();
        if (open != null) open.dispose();
        open = new ServerAccountDialog(owner, launcher, support, selectedInstance, onChange);
        open.addNotify(); // вікно ОС і розкладка без показу: перший показ нічого не будує
        open.validate();
        log.info("Account window prebuilt in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
    }

    /**
     * @param forSkin відкрито кнопкою «Змінити скін»: без входу над формою підказка, навіщо входити
     */
    public static void showFor(Window owner, Launcher launcher, SupportService support, Supplier<Instance> selectedInstance,
                               Runnable onChange, boolean forSkin) {
        owner = GameOverlay.owner(owner); // 21.12.2026: йде гра, головне вікно сховане: акаунт і листи в оверлеї
        if (open == null || !open.isDisplayable() || open.getOwner() != owner) {
            if (open != null) open.dispose();
            open = new ServerAccountDialog(owner, launcher, support, selectedInstance, onChange);
        } else {
            // 29.11.2026: вікно вже збудоване наперед (prebuild) чи сховане після закриття: лише свіже у фоні
            AccountCache.refresh();
            com.gummer.launcher.account.Friends.refreshNow();
        }
        boolean hidden = !open.isVisible();
        open.sync();
        if (forSkin && ServerAccount.saved() == null) {
            open.loginStatus.setForeground(UIManager.getColor("Label.foreground"));
            open.loginStatus.setText("<html>" + SwingHelper.htmlEscape(tr("serverAccount.skinLoginHint")) + "</html>");
        }
        // 1.33 (власник 13.11): «Змінити скін» одразу на скіни, «Аккаунт на ГаммерКрафті» на особистий кабінет
        open.showPage(forSkin ? "skins" : "cabinet");
        open.openSkins = forSkin;
        if (hidden) {
            open.fitSkins(); // розмір до показу, а не на очах
            LookUi.center(open, owner); // по центру головного вікна (воно могло переїхати)
        }
        open.setVisible(true);
        open.toFront();
    }

    /**
     * 21.12.2026 (тікет #550: Erik_Mensy ввійшов через Microsoft у «Запуск» і думав, що це вже Акаунт ГК; гаммер: «так,
     * звісно. Нам треба бустити аккаунт ГК»). Після нового входу через Microsoft у виборі акаунта перед запуском, якщо
     * Акаунта ГК в лаунчері ще немає: пропозиція ввійти в нього цією ж ліцензією. Згода відкриває вікно акаунта і одразу
     * перевіряє ліцензію тією сесією, що вже є (другого браузера немає); далі як кнопка «Увійти через Microsoft»: вхід,
     * прив'язка старим паролем або новий акаунт. «Не зараз» запам'ятовується для цієї ліцензії, щоб не питати щоразу.
     */
    public static void offerMicrosoft(Window owner, Launcher launcher, SupportService support, Supplier<Instance> selectedInstance,
                                      Runnable onChange, com.skcraft.launcher.auth.Session s) {
        if (s == null || owner == null || !owner.isShowing() || ServerAccount.saved() != null) return;
        String id = s.getUuid() == null || s.getUuid().isEmpty() ? s.getName() : s.getUuid();
        String key = "serverAccount.msOffer.no." + id;
        if (com.gummer.launcher.prefs.LauncherPrefs.getBoolean(key, false)) return;
        Object[] opts = {tr("serverAccount.msOffer.yes"), tr("serverAccount.msOffer.no")};
        JTextArea text = wrapText(tr("serverAccount.msOffer.text", s.getName()), false);
        text.setColumns(36);
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1", "[420!,fill]", ""));
        p.setOpaque(false);
        p.add(text);
        LookUi.freeze(p); // 23.12.2026: без цього NPE «xTotal is null», і вікно не відкривалось зовсім
        int r = JOptionPane.showOptionDialog(owner, p,
                tr("serverAccount.msOffer.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
        if (r != 0) {
            com.gummer.launcher.prefs.LauncherPrefs.set(key, true);
            return;
        }
        if (ServerAccount.saved() != null) return; // поки думав, ввійшов іншим шляхом
        showFor(owner, launcher, support, selectedInstance, onChange);
        if (open != null) open.microsoftWith(s);
    }

    /** Вхід через Microsoft сесією, яка вже є (без вибору акаунта і без браузера). */
    private void microsoftWith(com.skcraft.launcher.auth.Session s) {
        busy(msButton, loginStatus, tr("serverAccount.ms.checking"));
        loginButton.setEnabled(false);
        background(() -> com.gummer.launcher.account.MicrosoftGc.verify(api, s), this::msSignedIn, this::msFailed);
    }

    private ServerAccountDialog(Window owner, Launcher launcher, SupportService support, Supplier<Instance> selectedInstance, Runnable onChange) {
        this(owner, launcher, support, selectedInstance, onChange, null);
    }

    private ServerAccountDialog(Window owner, Launcher launcher, SupportService support, Supplier<Instance> selectedInstance, Runnable onChange,
                                ServerAccountDialog home) {
        super(owner, tr(home == null ? "serverAccount.title" : "serverAccount.add.title"), home == null ? ModalityType.MODELESS : ModalityType.DOCUMENT_MODAL);
        this.home = home;
        this.launcher = launcher;
        this.onChange = onChange;
        this.api = new ServerAccount(launcher.getProperties());
        this.support = support;
        this.selectedInstance = selectedInstance;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                closeAsked();
            }
        });
        if (home == null) {
            com.gummer.launcher.account.Friends.addListener(tabsListener);
            AccountCache.addListener(cacheListener);
            com.gummer.launcher.account.PlayStats.addListener(hoursListener);
        } else {
            getRootPane().registerKeyboardAction(e -> closeAsked(), KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        root.add(buildSignedOut(), "out");
        accountCard.setOpaque(false);
        root.add(accountCard, "in");
        setContentPane(Emoji.host(root)); // 21.12.2026: кольорові емодзі в друзях, повідомленнях, акаунті
        // UIScale: на Java 8 FlatLaf сам збільшує шрифти під масштаб Windows, а розмір у пікселях лишався б малим
        // 16.11.2026: не більше за екран, стиль вигляду лаунчера
        Dimension size = com.gummer.launcher.look.LookTheme.fitToScreen(this, UIScale.scale(860), UIScale.scale(600), 460, 420);
        setSize(size);
        baseSize = size;
        setMinimumSize(new Dimension(Math.min(UIScale.scale(560), size.width), Math.min(UIScale.scale(380), size.height)));
        com.gummer.launcher.look.LookUi.decorate(this, owner);
        LookUi.center(this, owner);

        Login saved = home == null ? ServerAccount.saved() : null;
        if (saved != null) {
            showAccount(saved, false);
        } else {
            showOut();
        }
    }

    /** «Додати акаунт»: нове вікно з ніком {@code nick} (порожній: ще невідомо) і поясненням {@code why} під формою. */
    private void openAdd(String nick, String why) {
        ServerAccountDialog d = new ServerAccountDialog(this, launcher, support, selectedInstance, null, this);
        d.askLogin(nick, why);
        d.setVisible(true);
    }

    /** Вікно, поверх якого показувати підсумок входу: «Додати акаунт» після входу вже закрите. */
    private ServerAccountDialog face() {
        return home == null ? this : home;
    }

    // ------------------------------------------------------------------ не увійшов

    /**
     * 29.11.2026, редизайн «для дітей»: заголовок з великою іконкою, дві плитки «Увійти» / «Створити акаунт» замість
     * вкладок, під ними форма в картці (підписи над полями, велика зелена кнопка), підказка з іконкою. Поля, кнопки і
     * перевірки ті самі.
     */
    private JComponent buildSignedOut() {
        // 29.12.2026: вміст завжди завширшки з вікно; звичайна панель у прокрутці лишалась би такою, як була у ширшому
        JPanel p = new ProfileWindow.Body();
        p.setOpaque(false);
        p.setLayout(Mig.of("insets 20 22 18 22, wrap 1, gap 0 10, fillx", "[0:0:,grow,fill]", ""));
        final String k = home == null ? "serverAccount.kid." : "serverAccount.add.";
        p.add(KidUi.header(FunIcon.Kind.UNLOCK, getTitle(), null));
        p.add(KidUi.text(tr(home == null ? "serverAccount.intro" : "serverAccount.add.intro"), 13.5f, true), "wmin 0");

        final CardLayout forms = new CardLayout();
        final JPanel formCards = new JPanel(forms);
        formCards.setOpaque(false);
        formCards.add(buildLogin(), "login");
        formCards.add(buildRegister(), "register");

        final KidUi.Tile login = new KidUi.Tile(FunIcon.Kind.PLAY, tr(k + "loginTile"), tr(k + "loginSub"), 196);
        final KidUi.Tile register = new KidUi.Tile(FunIcon.Kind.STAR, tr(k + "registerTile"), tr(k + "registerSub"), 196);
        java.util.List<KidUi.Tile> tiles = java.util.Arrays.asList(login, register);
        KidUi.Tile.radio(tiles, 0);
        login.onChange(() -> {
            forms.show(formCards, "login");
            loginNick.requestFocusInWindow();
        });
        register.onChange(() -> {
            forms.show(formCards, "register");
            regNick.requestFocusInWindow();
        });
        toRegister = () -> {
            login.setSelected(false);
            register.setSelected(true);
        };
        toLogin = () -> {
            register.setSelected(false);
            login.setSelected(true);
        };
        // плитки стовпчиком ліворуч, форма праворуч: так і реєстрація з трьома полями влазить без прокрутки
        JPanel choice = new JPanel(Mig.of("insets 0, wrap 1, gap 0 10, fillx", "[grow,fill]", ""));
        choice.setOpaque(false);
        choice.add(login, "sg tile");
        choice.add(register, "sg tile");
        known = new JPanel(Mig.of("insets 4 0 0 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));
        known.setOpaque(false);
        choice.add(known, "wmin 0, hidemode 3");
        backIn = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.cabinetBack"))), FunIcon.Kind.BACK);
        backIn.addActionListener(e -> closeAsked());
        choice.add(backIn, "h 34!, hidemode 3");
        keep.setOpaque(false);
        keep.setToolTipText(tr("serverAccount.keepTip"));
        p.add(choice, "split 2, w 196:pref, aligny top, gaptop 4, growx 0"); // 29.12.2026: не 196!, довша кнопка заїжджала під форму
        p.add(formCards, "gaptop 4, gapleft 12, growx, wmin 0, aligny top");

        JScrollPane scroll = new JScrollPane(p, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    /** Картка форми: підпис над полем, поле, ще підпис і поле, велика кнопка. */
    private static JPanel formCard() {
        return LookUi.card("insets 16 18 16 18, wrap 1, fillx, gap 0 6", "[0:0:,grow,fill]", "");
    }

    private JPanel buildLogin() {
        JPanel box = new JPanel(Mig.of("insets 0, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", ""));
        box.setOpaque(false);
        JPanel p = formCard();
        p.add(AccountUi.label(tr("serverAccount.nick")));
        p.add(AccountUi.field(loginNick, null), "h 38!");
        p.add(AccountUi.label(tr("serverAccount.password")), "gaptop 6");
        p.add(AccountUi.field(loginPass, null), "h 38!");
        p.add(keep, "growx 0, gaptop 4");
        p.add(KidUi.iconButton(LookUi.primary(loginButton), FunIcon.Kind.PLAY), "h 42!, gaptop 12");
        loginStatus.setFont(Fonts.derive(loginStatus.getFont(), Font.BOLD, 12.5f));
        // 05.12.2026 (власник: «менші відстані між кнопками»): порожній рядок стану не займає місця
        p.add(loginStatus, "wmin 0, gaptop 2, hidemode 3");
        loginStatus.setVisible(!loginStatus.getText().trim().isEmpty());
        loginStatus.addPropertyChangeListener("text", e -> {
            Object t = e.getNewValue();
            loginStatus.setVisible(t != null && !t.toString().trim().isEmpty());
            if (loginStatus.isVisible() && isDisplayable()) SwingUtilities.invokeLater(this::growForm);
        });
        JButton forgot = AccountUi.link(tr("serverAccount.forgot"));
        forgot.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        forgot.addActionListener(e -> forgotPassword(loginNick.getText().trim()));
        p.add(forgot, "growx 0, alignx center, gaptop 4");
        // 05.12.2026 (власник: «Окрема можливість внизу ..або... Авторизуватись через майкрософт аккаунт з ліцензією»)
        JLabel or = new JLabel(tr("serverAccount.ms.or"), SwingConstants.CENTER);
        or.setForeground(UIManager.getColor("Label.disabledForeground"));
        p.add(or, "gaptop 0");
        p.add(KidUi.iconButton(LookUi.secondary(msButton), FunIcon.Kind.UNLOCK), "h 38!, gaptop 2");
        msButton.setToolTipText(tr("serverAccount.ms.tip"));
        msButton.addActionListener(e -> doMicrosoft());
        box.add(p);
        box.add(AccountUi.tip(FunIcon.Kind.SHIELD, tr("serverAccount.loginHint")), "wmin 0");

        loginNick.setText(com.gummer.launcher.prefs.LauncherPrefs.getString("serverAccountNick", ""));
        loginButton.addActionListener(e -> doLogin());
        loginPass.addActionListener(e -> doLogin());
        return box;
    }

    private JPanel buildRegister() {
        JPanel box = new JPanel(Mig.of("insets 0, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", ""));
        box.setOpaque(false);
        JPanel p = formCard();
        p.add(AccountUi.label(tr("serverAccount.nick")));
        p.add(AccountUi.field(regNick, null), "h 38!");
        p.add(AccountUi.label(tr("serverAccount.password")), "gaptop 6");
        p.add(AccountUi.field(regPass, null), "h 38!");
        p.add(AccountUi.label(tr("serverAccount.password2")), "gaptop 6");
        p.add(AccountUi.field(regPass2, null), "h 38!");
        JCheckBox keep2 = new JCheckBox(keep.getText());
        keep2.setModel(keep.getModel());
        keep2.setOpaque(false);
        keep2.setToolTipText(tr("serverAccount.keepTip"));
        p.add(keep2, "growx 0, gaptop 4");
        p.add(KidUi.iconButton(LookUi.primary(regButton), FunIcon.Kind.STAR), "h 42!, gaptop 12");
        regStatus.setFont(Fonts.derive(regStatus.getFont(), Font.BOLD, 12.5f));
        p.add(regStatus, "wmin 0, gaptop 2");
        box.add(p);
        box.add(AccountUi.tip(FunIcon.Kind.CHECK, tr("serverAccount.registerRules")), "wmin 0");

        regButton.addActionListener(e -> doRegister());
        regPass2.addActionListener(e -> doRegister());
        return box;
    }

    private void doLogin() {
        String nick = loginNick.getText().trim();
        String pass = new String(loginPass.getPassword());
        if (nick.isEmpty() || pass.isEmpty()) {
            fail(loginStatus, tr("serverAccount.fillBoth"));
            return;
        }
        ServerAccount.keepNext(keep.isSelected());
        busy(loginButton, loginStatus, tr("serverAccount.loggingIn"));
        background(() -> api.login(nick, pass), l -> {
            addLocalAccount(l.nick);
            com.gummer.launcher.account.MicrosoftGc.linkQuietly(launcher, api, l.nick, pass);
            loginPass.setText("");
            loginButton.setEnabled(true);
            loginStatus.setText(" ");
            showAccount(l, openSkins);
        }, ex -> {
            loginButton.setEnabled(true);
            if (ex instanceof AccountException && ((AccountException) ex).noAccount) {
                // 06.12.2026 (тікети #202, #206-208): нік ще не зареєстровано, а не «неправильний пароль»
                fail(loginStatus, tr("serverAccount.noAccount.status", nick));
                if (askCreateAccount(this, nick)) loginPass.setText("");
                return;
            }
            fail(loginStatus, errorText(ex));
        });
    }

    // ------------------------------------------------------------------ 05.12.2026: вхід через Microsoft

    /**
     * Акаунт Microsoft з ліцензією Minecraft: збережений (з «Вибору акаунта») чи новий вхід у браузері. Токен Microsoft
     * на наш сервер не йде: лаунчер сам підтверджує ліцензію в Mojang, сервер лише питає Mojang (MicrosoftGc).
     */
    private void doMicrosoft() {
        List<SavedSession> saved = com.gummer.launcher.account.MicrosoftGc.saved(launcher);
        SavedSession pick = null;
        if (!saved.isEmpty()) {
            Object[] opts = new Object[saved.size() + 1];
            for (int i = 0; i < saved.size(); i++) opts[i] = saved.get(i).getUsername();
            opts[saved.size()] = tr("serverAccount.ms.other");
            Object c = JOptionPane.showInputDialog(this, tr("serverAccount.ms.which"), tr("serverAccount.ms.title"),
                    JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
            if (c == null) return;
            int idx = java.util.Arrays.asList(opts).indexOf(c);
            pick = idx >= 0 && idx < saved.size() ? saved.get(idx) : null;
        }
        final SavedSession chosen = pick;
        ServerAccount.keepNext(keep.isSelected());
        busy(msButton, loginStatus, tr(chosen == null ? "serverAccount.ms.browser" : "serverAccount.ms.checking"));
        loginButton.setEnabled(false);
        background(() -> com.gummer.launcher.account.MicrosoftGc.verify(api, com.gummer.launcher.account.MicrosoftGc.session(launcher, chosen)),
                this::msSignedIn, this::msFailed);
    }

    private void msSignedIn(Login l) {
        addLocalAccount(l.nick);
        msButton.setEnabled(true);
        loginButton.setEnabled(true);
        loginStatus.setText(" ");
        showAccount(l, openSkins);
    }

    private void msFailed(Throwable ex) {
        msButton.setEnabled(true);
        loginButton.setEnabled(true);
        if (ex instanceof AccountException) {
            AccountException a = (AccountException) ex;
            if ("ms_link_needed".equals(a.code) && a.proof != null) {
                loginStatus.setText(" ");
                msLinkAsk(a.nick, a.proof);
                return;
            }
            if ("ms_no_account".equals(a.code) && a.proof != null) {
                loginStatus.setText(" ");
                msCreateAsk(a.nick, a.proof);
                return;
            }
            if ("ms_nick_linked_other".equals(a.code)) {
                fail(loginStatus, tr("serverAccount.error.ms_nick_linked_other", a.nick == null ? "?" : a.nick));
                return;
            }
        }
        if (ex instanceof com.skcraft.launcher.auth.AuthenticationException || ex instanceof InterruptedException) {
            String m = ex.getLocalizedMessage();
            fail(loginStatus, tr("serverAccount.ms.failed", m == null || m.isEmpty() ? ex.getClass().getSimpleName() : m));
            return;
        }
        if (!(ex instanceof AccountException) && ex instanceof IOException) {
            log.log(Level.INFO, "Microsoft sign-in failed", ex);
            fail(loginStatus, tr("serverAccount.ms.failed", ex.getLocalizedMessage()));
            return;
        }
        fail(loginStatus, errorText(ex));
    }

    /**
     * На сервері вже є акаунт з ніком ліцензії: прив'язати можна лише його старим паролем (інакше чужа ліцензія з таким
     * самим ніком відкрила б чужий акаунт). Текст власника 05.12.
     */
    private void msLinkAsk(String nick, String proof) {
        JPasswordField pass = new JPasswordField(18);
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8", "[420!,fill]", ""));
        p.setOpaque(false);
        JTextArea text = wrapText(tr("serverAccount.ms.linkText", nick), false);
        text.setColumns(36);
        p.add(text);
        p.add(AccountUi.label(tr("serverAccount.ms.oldPassword", nick)), "gaptop 4");
        p.add(pass, "h 34!");
        LookUi.freeze(p); // 23.12.2026: без цього NPE «xTotal is null»: вікна не було, і прив'язати ліцензію не виходило
        SwingUtilities.invokeLater(pass::requestFocusInWindow);
        Object[] opts = {tr("serverAccount.ms.link"), tr("serverAccount.ms.forgot"), tr("serverAccount.ms.cancel")};
        int r = JOptionPane.showOptionDialog(this, p, tr("serverAccount.ms.linkTitle"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
        if (r == 1) {
            forgotPassword(nick);
            return;
        }
        String pw = new String(pass.getPassword());
        if (r != 0) return;
        if (pw.isEmpty()) {
            fail(loginStatus, tr("serverAccount.fillBoth"));
            return;
        }
        busy(msButton, loginStatus, tr("serverAccount.ms.linking"));
        loginButton.setEnabled(false);
        background(() -> api.msLink(proof, pw), this::msSignedIn, ex -> {
            msButton.setEnabled(true);
            loginButton.setEnabled(true);
            if (ex instanceof AccountException && "bad_credentials".equals(((AccountException) ex).code)) {
                fail(loginStatus, tr("serverAccount.ms.badPassword"));
                msLinkAsk(nick, proof); // ще раз; ліміти від підбору на сервері ті самі, що для входу
                return;
            }
            fail(loginStatus, errorText(ex));
        });
    }

    /** Ніка ліцензії на сервері ще немає: новий акаунт ГК лише після згоди гравця. */
    private void msCreateAsk(String nick, String proof) {
        int r = JOptionPane.showConfirmDialog(this, tr("serverAccount.ms.createText", nick), tr("serverAccount.ms.createTitle"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        busy(msButton, loginStatus, tr("serverAccount.registering"));
        loginButton.setEnabled(false);
        background(() -> api.msCreate(proof), l -> {
            msSignedIn(l);
            JOptionPane.showMessageDialog(face(), tr("serverAccount.ms.created", l.nick), tr("serverAccount.title"), JOptionPane.INFORMATION_MESSAGE);
        }, ex -> {
            msButton.setEnabled(true);
            loginButton.setEnabled(true);
            fail(loginStatus, errorText(ex));
        });
    }

    /** У ніку є і латинські, і кириличні літери (схожі на вигляд «С» і «C» дають два різні акаунти). */
    static boolean mixedScripts(String nick) {
        boolean latin = false, cyr = false;
        for (int i = 0; i < nick.length(); i++) {
            char c = nick.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) latin = true;
            else if (Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CYRILLIC) cyr = true;
        }
        return latin && cyr;
    }

    private void doRegister() {
        String nick = regNick.getText().trim();
        String pass = new String(regPass.getPassword());
        String pass2 = new String(regPass2.getPassword());
        if (!NICK.matcher(nick).matches()) {
            fail(regStatus, tr("serverAccount.error.nick_invalid"));
            return;
        }
        if (!com.gummer.launcher.account.GameNick.gameSafe(nick) && !mixedScripts(nick)) {
            // 27.12.2026 (тікет #714): «олег» зареєструвався тут, а на Main його не пускає антибот, і нові версії гри теж.
            // Хто вже грає з кирилицею, входить, як і раніше: це лише для нових акаунтів
            String hint = com.gummer.launcher.account.GameNick.suggest(nick);
            fail(regStatus, hint == null ? tr("serverAccount.error.nick_latin") : tr("serverAccount.error.nick_latinHint", hint));
            return;
        }
        if (mixedScripts(nick)) {
            // 1.41.6 (28.11.2026): «СaliSoron» з кириличною «С» зареєструвався, гравець потім заходив латиницею
            // «CaliSoron», це вже інший акаунт, і він «забув пароль» (тікет #147)
            fail(regStatus, tr("serverAccount.error.nick_mixed"));
            return;
        }
        if (!PASSWORD.matcher(pass).matches()) {
            fail(regStatus, tr("serverAccount.error.password_invalid"));
            return;
        }
        if (!pass.equals(pass2)) {
            fail(regStatus, tr("serverAccount.passwordsDiffer"));
            return;
        }
        if (pass.equalsIgnoreCase(nick)) {
            fail(regStatus, tr("serverAccount.error.password_is_nick"));
            return;
        }
        ServerAccount.keepNext(keep.isSelected());
        busy(regButton, regStatus, tr("serverAccount.registering"));
        background(() -> api.register(nick, pass), l -> {
            addLocalAccount(l.nick);
            com.gummer.launcher.account.MicrosoftGc.linkQuietly(launcher, api, l.nick, pass);
            regPass.setText("");
            regPass2.setText("");
            regButton.setEnabled(true);
            regStatus.setText(" ");
            showAccount(l, openSkins);
            JOptionPane.showMessageDialog(face(), tr("serverAccount.registered", l.nick),
                    tr("serverAccount.title"), JOptionPane.INFORMATION_MESSAGE);
        }, ex -> {
            regButton.setEnabled(true);
            fail(regStatus, errorText(ex));
        });
    }

    // ------------------------------------------------------------------ увійшов

    private void showAccount(Login login, boolean skinsFirst) {
        if (home != null) { // додали акаунт: кабінет уже його
            dispose();
            home.loginStatus.setText(" ");
            home.showAccount(login, false);
            return;
        }
        built = login.nick;
        accountCard.removeAll();
        skinPanels.clear();
        capes = null;
        // 29.11.2026, редизайн «для дітей»: зверху голова скіна і нік, одна кнопка «Закрити» внизу.
        // 22.12.2026 (гаммер: «"Аккаунт ГК" та все що ти щойно додав якось "не уживаються" між собою»): вкладки «Друзі»,
        // «Заявки в друзі», «Запрошення в гру» і «Повідомлення» повторювали розділи «Спільноти». Друзі тепер лише там,
        // а тут кнопки до них; вікно лише про сам акаунт.
        // 28.12.2026: рядків три (заголовок, вміст, «Закрити»): росте лише вміст, інакше у високому вікні під картками діра
        JPanel shell = new JPanel(Mig.of("insets 16 20 14 20, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", "[][grow,fill][]"));
        shell.setOpaque(false);
        JLabel head = new JLabel(new AccountUi.Avatar(login.nick, 52, null, false));
        headLabel = head;
        headNick = login.nick;
        shownOwn = null;
        shownProfile = null;
        cabinetFailed = false;
        JPanel top = new JPanel(Mig.of("insets 0, gap 14 0, fillx", "[][grow,fill]", "[]0[]"));
        top.setOpaque(false);
        top.add(head, "spany 2, aligny center");
        top.add(LookUi.title(login.nick, 21f), "wrap");
        top.add(KidUi.text(tr("serverAccount.kid.subtitle"), 13f, true), "wmin 0");
        shell.add(top);

        // гаммер 22.12.2026: «Скіни мають бути окремою кнопкою! Це ДУЖЕ важливо!»
        JButton skins = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.skinChipShort"))), FunIcon.Kind.PALETTE);
        skins.addActionListener(e -> showPage("skins"));
        toFriends = link(FunIcon.Kind.FRIENDS, tr("friends.tab"), CommunityDock::newRequests, () -> CommunityDock.openSection(CommunityDock.Section.PEOPLE));
        toMail = link(FunIcon.Kind.MAIL, tr("friends.tabMessages"), CommunityDock::newMail, () -> CommunityDock.openMail(null));
        JButton invite = KidUi.iconButton(LookUi.secondary(new JButton(tr("community.people.invite"))), FunIcon.Kind.LINK);
        invite.addActionListener(e -> PeopleView.codeDialog(this)); // тут і свій код, і поле для коду друга
        // 22.12.2026 (гаммер: «Кнопка "Прикраси" мала б бути ... в аккаунт гк справа від запросити друга»)
        final JButton looks = KidUi.iconButton(LookUi.secondary(new JButton(tr("cos.title"))), FunIcon.Kind.STAR);
        looks.addActionListener(e -> Wardrobe.open(this));
        looks.setVisible(false);
        final JButton shop = KidUi.iconButton(LookUi.secondary(new JButton(tr("shop.title"))), FunIcon.Kind.SHOP); // 23.12.2026
        shop.addActionListener(e -> Shop.open(this));
        shop.setVisible(false);
        final JPanel acts = new Tiles(new FunIcon.Kind[]{FunIcon.Kind.PALETTE, FunIcon.Kind.FRIENDS, FunIcon.Kind.MAIL,
                FunIcon.Kind.LINK, FunIcon.Kind.STAR, FunIcon.Kind.SHOP}, skins, toFriends, toMail, invite, looks, shop);
        JPanel inside = new JPanel(Mig.of("insets 0, wrap 1, fill, gap 0 10", "[0:0:,grow,fill]", "[][grow,fill]"));
        inside.setOpaque(false);
        inside.add(acts, "growx, wmin 0");
        Wardrobe.whenOpen(() -> {
            looks.setVisible(true);
            shop.setVisible(true);
            acts.revalidate();
            // 23.12.2026 (гаммер: «обрубало низ»): кнопки з'являлись, коли розмір вікна вже пораховано
            if (headLabel != head) return;
            if (onSkins) cabinetSize = null; // розмір без цих кнопок замалий: порахується при поверненні
            else fitContent();
        });
        inside.add(buildCabinet(login, new JLabel()), "grow, pushy, gaptop 2");
        // 27.12.2026 (гаммер: «Під час зміни аккаунту потрібні "три крапочки", бо вікно аккаунта прям тупить дуже сильно»):
        // даних цього акаунта ще немає (зміна, перший вхід): крапки на все вікно під ніком, далі все з'являється разом.
        // Раніше чекала лише права частина, а трава замість скіна і сірі аватарки мінялись на очах
        DotsGate gate = new DotsGate(inside);
        if (!cached()) gate.hold(() -> (shownProfile != null || cabinetFailed) && myProfile.loaded() && (cached() || AccountCache.error() != null));
        shell.add(gate, "grow, pushy");
        JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
        close.addActionListener(e -> closeAsked());
        shell.add(close, "growx 0, alignx right, h 34!");
        updateLinks();

        accountCard.add(shell, "cabinet");
        // сторінка скінів теж при першому показі (showPage)
        skinsPage = null;
        skinsLogin = login;
        // усе, що вже є в кеші, одразу; свіже з сервера тихо у фоні (fromCache на кожну зміну)
        fromCache();
        AccountCache.refresh();
        com.gummer.launcher.account.Friends.refreshNow();
        accountCard.revalidate();
        accountCard.repaint();
        showPage(skinsFirst ? "skins" : "cabinet");
        if (skinsFirst) cabinetSize = null; // то був розмір форми входу
        cards.show(root, "in");
        if (baseSize != null) setMinimumSize(new Dimension(Math.min(UIScale.scale(560), baseSize.width), Math.min(UIScale.scale(380), baseSize.height)));
        fitContent();
        changed();
    }

    /** Сторінка скінів: заголовок з іконкою, дві картки серверів, «Назад до кабінету». */
    private JPanel buildSkins(Login login) {
        JPanel p = new JPanel(Mig.of("insets 16 20 14 20, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", ""));
        p.setOpaque(false);
        JPanel h = new JPanel(Mig.of("insets 0, gap 14 2, fillx", "[][0:0:,grow,fill][]", "[]0[]"));
        h.setOpaque(false);
        h.add(FunIcon.label(FunIcon.Kind.PALETTE, 52), "spany 2, aligny top");
        h.add(LookUi.title(tr("serverAccount.kid.skinsTitle"), 21f), "wrap");
        h.add(KidUi.text(tr("serverAccount.signedInHint", login.nick), 13f, true), "wmin 0");
        final JButton toCapes = KidUi.iconButton(LookUi.secondary(new JButton(tr("shop.tab.cape"))), FunIcon.Kind.STAR);
        toCapes.setVisible(false);
        h.add(toCapes, "cell 2 0 1 2, aligny center, h 34!, hidemode 3");
        p.add(h);

        nickTip = new JPanel(Mig.of("insets 0, fillx", "[0:0:,grow,fill]", ""));
        nickTip.setOpaque(false);
        p.add(nickTip, "wmin 0, hidemode 3");
        refreshNickTip(login);

        // картки однакової ширини, висота кожної за своїм вмістом (без скіна картка коротка)
        JPanel skins = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[0:0:,grow,fill,sg c][0:0:,grow,fill,sg c]", "[top]"));
        skins.setOpaque(false);
        for (Target t : new Target[]{Target.GUMMERCRAFT, Target.STALDAYZ}) { // 25.12.2026: скін для гри першим, його шукають частіше
            SkinPanel sp = new SkinPanel(t, login);
            skinPanels.add(sp);
            JPanel c = LookUi.card("insets 0, fill", "[grow,fill]", "[grow,fill]");
            c.add(sp);
            skins.add(c, "aligny top");
        }
        // 24.12.2026 (гаммер: «дороби відображення плащів в скінах - більшість їх саме там шукає»)
        capes = new CapeShelf(this, id -> {
            for (SkinPanel sp : skinPanels) sp.cape(id);
            SwingUtilities.invokeLater(this::growSkins);
        });
        JPanel cc = LookUi.card("insets 0, fill", "[grow,fill]", "[grow,fill]");
        cc.add(capes);
        cc.setVisible(false);
        capesCard = cc;
        skins.add(cc, "newline, span 2, growx, gaptop 12, hidemode 3");
        // 29.11.2026 (власник: «вікно варто зменшити до активної частини»): картки по висоті вмісту, вікно під них
        final JScrollPane sp = (JScrollPane) tall(skins);
        p.add(sp, "growx, pushy, aligny top, gaptop 2");
        toCapes.addActionListener(e -> cc.scrollRectToVisible(new Rectangle(cc.getSize())));
        // низький екран: плащі нижче за край, і без кнопки їх ніхто не знайде
        java.awt.event.ComponentAdapter low = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                toCapes.setVisible(cc.isVisible() && sp.getViewport().getHeight() < skins.getHeight() - 24);
            }
        };
        sp.getViewport().addComponentListener(low);
        skins.addComponentListener(low);
        p.add(AccountUi.tip(FunIcon.Kind.GLOBE, tr("serverAccount.skinHint")), "wmin 0");

        JButton back = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.cabinetBack"))), FunIcon.Kind.BACK);
        back.addActionListener(e -> {
            if (skinsSettled()) showPage("cabinet");
        });
        JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
        close.addActionListener(e -> closeAsked());
        p.add(back, "split 2, growx 0, h 34!, gaptop 2");
        p.add(close, "growx 0, gapleft push, h 34!, gaptop 2");
        return p;
    }

    /**
     * 18.12.2026 (тікет #477 «Не змінюється скін»): скін завантажено на акаунт Nagito2033, а гра йшла під іншим локальним
     * ніком. Скін прив'язаний до ніка, і вікно про це не казало. Порада лише тоді, коли остання гра була з іншим ніком.
     */
    private void refreshNickTip(Login login) {
        if (nickTip == null) return;
        nickTip.removeAll();
        String last = com.gummer.launcher.lan.GameSkins.lastNick(launcher.getBaseDir());
        String other = null;
        if (last != null && login != null && !last.equalsIgnoreCase(login.nick)) {
            AccountList list = launcher.getAccounts();
            for (int i = 0; i < list.getSize(); i++) {
                String n = list.getElementAt(i).getUsername();
                if (last.equalsIgnoreCase(n)) other = n;
            }
        }
        if (other != null) nickTip.add(AccountUi.tip(FunIcon.Kind.CONFUSED, tr("serverAccount.skinOtherNick", login.nick, other)), "wmin 0");
        nickTip.setVisible(other != null);
    }

    // ------------------------------------------------------------------ особистий кабінет (1.33)

    /**
     * Особистий кабінет (власник 13.11): дані гравця з серверів (дія profile): коли створено акаунт, перший і
     * останній вхід, скільки награно і на яких серверах, VIP і політ з датою кінця, PvP, регіони (якщо сервер їх знає).
     *
     * <p>29.11.2026, редизайн «для дітей»: ліворуч картка з фігуркою свого скіна і кнопками («Змінити скін», «Забув
     * пароль?», «Вийти»), праворуч плитки фактів і картки розділів.</p>
     *
     * @param figure фігурка скіна: показ ставить {@link #showAccount}, коли скін завантажиться
     */
    private JPanel buildCabinet(Login login, JLabel figure) {
        // 30.11.2026 (власник: «розтягни трохи ці вікна, між ними взагалі зазору нема»): з вибором аватарки картка
        // ліворуч потребує ~230 px, а колонка була 190: картка вилазила за неї і налазила на плитки праворуч, плитка
        // «GummerCraft» обрізалась. Колонка під вміст, зазор 8 як між плитками по вертикалі.
        // 30.11.2026 (тікет #186, Vemchik на Linux: «всі плитки поз'їжджали»): колонка була рівно 236 («236!»), а
        // картка не стискається вужче за свій найширший рядок. Зі шрифтом Linux «Вийти на всіх пристроях» ширше, картка
        // вилазила за колонку на ~20 px і налазила на плитки праворуч. «236:min»: не менше 236, але й не менше вмісту.
        JPanel p = new JPanel(Mig.of("insets 2 0 0 0, gap 8 0, fill", "[236:min,fill][0:0:,grow,fill]", "[top]"));
        p.setOpaque(false);

        JPanel me = LookUi.card("insets 14 12 14 12, wrap 1, gap 0 8, fillx", "[grow,fill]", "");
        figure.setHorizontalAlignment(SwingConstants.CENTER);
        figure.setIcon(FunIcon.label(FunIcon.Kind.GRASS, 96).getIcon());
        figureLabel = figure;
        me.add(figure, "h 170!, gapbottom 4");
        JButton skin = KidUi.iconButton(LookUi.primary(new JButton(tr("serverAccount.cabinetChangeSkin"))), FunIcon.Kind.PALETTE);
        skin.addActionListener(e -> showPage("skins"));
        me.add(skin, "h 38!");
        // 21.12.2026 (гаммер: «з "твій аккаунт на гаммеркрафті" гравець має дістатись на "аккаунт котрий бачать всі"»)
        JButton page = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.publicPage"))), FunIcon.Kind.FRIENDS);
        page.setToolTipText(tr("serverAccount.publicPageTip"));
        page.addActionListener(e -> ProfileWindow.open(this, login.nick));
        me.add(page, "h 34!");
        // 30.11.2026: чию голову скіна друзі бачать аватаркою («Друзі», «Повідомлення»)
        me.add(new AvatarPicker(), "gaptop 6, gapbottom 4, wmin 0");
        // 30.11.2026: новий пароль гри одразу тут, без звернення (раніше «Забув пароль?» відкривало підтримку)
        JButton forgot = LookUi.secondary(new JButton(tr("serverAccount.newPassword")));
        forgot.addActionListener(e -> NewPasswordDialog.open(this, launcher, () -> forgotTicket(login.nick)));
        me.add(forgot, "h 32!");
        JButton other = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.switch"))), FunIcon.Kind.FRIENDS); // 27.12.2026
        other.addActionListener(e -> AccountSwitch.open(this, this::switchTo, () -> askLogin("", null)));
        me.add(other, "h 32!");
        JButton logout = LookUi.danger(new JButton(tr("serverAccount.logout")));
        logout.addActionListener(e -> logout(login.nick));
        me.add(logout, "h 32!");
        // 30.11.2026 (власник прийняв після розбору безпеки входу без пароля): усі інші копії входу (інший ПК, старий
        // скопійований лаунчер) стають недійсними, цей лаунчер лишається в акаунті з новим токеном
        JButton everywhere = AccountUi.link(tr("serverAccount.logoutAll"));
        everywhere.addActionListener(e -> logoutEverywhere());
        me.add(everywhere, "growx 0, alignx center");
        p.add(tall(me), "growy");

        JPanel body = new JPanel(Mig.of("insets 0 0 4 0, wrap 1, fillx, gap 0 8", "[0:0:,grow,fill]", ""));
        body.setOpaque(false);
        cabinetBody = body;
        JScrollPane scroll = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setPreferredSize(new Dimension(UIScale.scale(300), UIScale.scale(200)));
        p.add(scroll, "grow, push");

        myProfile = new ProfileBadges.Mine(login.nick);
        myProfile.load();
        if (AccountCache.profile() == null) body.add(myProfile);
        return p;
    }

    /** Кабінет і скіни обох серверів цього акаунта вже в пам'яті. */
    private static boolean cached() {
        if (AccountCache.profile() == null) return false;
        for (Target t : Target.values()) if (AccountCache.skin(t) == null) return false;
        return true;
    }

    /**
     * 29.11.2026: показати те, що є в {@link AccountCache}: голова і фігурка свого скіна, кабінет, картки скінів.
     * Однакове не чіпається (без перебудови і стрибків), нове міняє лише вміст.
     */
    private void fromCache() {
        if (closed || headLabel == null) return;
        String err = AccountCache.error();
        if ("token_invalid".equals(err) && ServerAccount.saved() == null) {
            headLabel = null;
            signedOut();
            return;
        }
        java.awt.image.BufferedImage img = AccountCache.ownSkin();
        if (img != null && img != shownOwn) {
            shownOwn = img;
            headLabel.setIcon(new AccountUi.Avatar(headNick, 52, SkinRender.face(img, 8))); // 24.12.2026: з рамкою і шапкою, як усюди
            figureLabel.setIcon(new ImageIcon(SkinRender.front(img, SkinRender.looksSlim(img), Math.max(4, UIScale.scale(5)))));
            figureLabel.setText(null);
        }
        JsonNode n = AccountCache.profile();
        if (n != null && !n.equals(shownProfile)) {
            shownProfile = n;
            cabinetFailed = false;
            fillCabinet(cabinetBody, n);
        } else if (n == null && err != null && shownProfile == null && !cabinetFailed) {
            // немає ні кешу, ні мережі: пояснення замість вічного «Завантажую»
            cabinetFailed = true;
            cabinetBody.removeAll();
            cabinetBody.add(AccountUi.empty(FunIcon.Kind.CONFUSED, tr("serverAccount.cabinetError", new AccountException(err, 0, null).text())));
            cabinetBody.revalidate();
            cabinetBody.repaint();
        }
        for (SkinPanel sp : skinPanels) sp.fromCache();
    }

    void fillCabinet(JPanel body, JsonNode n) {
        body.removeAll();
        if (myProfile != null) body.add(myProfile);
        boolean stats = n.path("stats").asBoolean(false);
        JPanel facts = new JPanel(Mig.of("insets 0, gap 8 8, fillx, wrap 2", "[0:0:,grow,fill,sg f][0:0:,grow,fill,sg f]", ""));
        facts.setOpaque(false);
        // 14.11.2026: «Акаунт створено» прибрано. Сервер з 14.11 сам кладе в first_join найранішу з дат Plan і реєстрації
        // AuthMe, тож окремий рядок реєстрації лише плутав (у gummer реєстрація 2025, а перший вхід 2020). Без Plan
        // (stats=false) «Вперше в грі» береться з реєстрації AuthMe.
        long firstJoin = stats ? n.path("first_join").asLong() : 0;
        if (firstJoin <= 0) firstJoin = n.path("registered").asLong();
        facts.add(AccountUi.factTile(FunIcon.Kind.GRASS, date(firstJoin), tr("serverAccount.cabinetFirstJoin")));
        facts.add(AccountUi.factTile(FunIcon.Kind.PLAY, date(n.path("last_login").asLong()), tr("serverAccount.cabinetLastLogin")));
        if (stats) facts.add(AccountUi.factTile(FunIcon.Kind.STAR, hours(n.path("total_ms").asLong()), tr("serverAccount.cabinetTotal")), "span 2");
        body.add(facts);
        shownHours = hoursKey();
        JPanel builds = buildHours();
        if (builds != null) body.add(builds, "gaptop 2");

        if (!stats) {
            body.add(AccountUi.tip(FunIcon.Kind.CONFUSED, tr("serverAccount.cabinetNoStats")), "gaptop 4, wmin 0");
        } else {
            JPanel sc = sectionCard(FunIcon.Kind.MAP, tr("serverAccount.cabinetServers"));
            JsonNode servers = n.path("servers");
            if (servers.size() == 0) {
                sc.add(muted(tr("serverAccount.cabinetNoServers")), "span");
            } else {
                long max = 1;
                for (JsonNode s : servers) max = Math.max(max, s.path("ms").asLong());
                JPanel t = new JPanel(Mig.of("insets 0, wrap 2, gap 10 2, fillx", "[][0:0:,grow,fill]", ""));
                t.setOpaque(false);
                for (JsonNode s : servers) {
                    long ms = s.path("ms").asLong();
                    if (ms < 60000L) continue; // зайшов і вийшов: не цікаво
                    JLabel name = LookUi.title(serverName(s.path("name").asText()), 13.5f);
                    t.add(name, "spany 2, aligny top, w 90:90:");
                    t.add(new Bar(ms / (double) max), "h 12!");
                    t.add(muted(hours(ms) + "   " + tr("serverAccount.cabinetServerLast", date(s.path("last").asLong()))), "wmin 0, gapbottom 6");
                }
                sc.add(t, "span, growx");
            }
            body.add(sc, "gaptop 2");

            JPanel pc = sectionCard(FunIcon.Kind.SHIELD, tr("serverAccount.cabinetPerks"));
            List<String> perks = new ArrayList<String>();
            for (JsonNode g : n.path("groups")) {
                String line = perk(g.path("name").asText(), g.path("expires").asLong());
                if (line != null) perks.add(line + "   (" + g.path("net").asText() + ")");
            }
            if (perks.isEmpty()) {
                pc.add(muted(tr("serverAccount.cabinetNoPerks")), "span");
            } else {
                for (String line : perks) pc.add(chip(line), "span, growx 0");
            }
            body.add(pc);

            long kills = n.path("kills").asLong(), deaths = n.path("deaths").asLong();
            if (kills > 0 || deaths > 0) {
                JPanel kc = sectionCard(FunIcon.Kind.BALANCE, tr("serverAccount.cabinetPvp"));
                kc.add(LookUi.title(tr("serverAccount.cabinetPvpLine", kills, deaths), 13.5f), "span");
                body.add(kc);
            }
        }

        JsonNode regions = n.path("regions");
        if (regions.isArray() && regions.size() > 0) {
            JPanel rc = sectionCard(FunIcon.Kind.HOUSE, tr("serverAccount.cabinetRegions"));
            for (JsonNode r : regions) {
                rc.add(chip(r.path("name").asText() + "   (" + serverName(r.path("server").asText()) + ")"), "span, growx 0");
            }
            body.add(rc);
        }
        // 22.12.2026: «Хмара»: налаштування і список збірок
        JPanel cloud = sectionCard(FunIcon.Kind.GLOBE, tr("cloud.title"));
        cloud.add(muted(CloudDialog.line() == null ? " " : CloudDialog.line()), "span, split 2, growx, wmin 0"); // без pushx: він відсував заголовок до середини
        JButton cloudOpen = LookUi.secondary(new JButton(tr("cloud.show")));
        cloudOpen.addActionListener(e -> CloudDialog.open(this));
        cloud.add(cloudOpen, "h 32!");
        body.add(cloud);
        body.revalidate();
        body.repaint();
    }

    private String hoursKey() {
        StringBuilder k = new StringBuilder();
        for (com.gummer.launcher.account.PlayStats.Build x : com.gummer.launcher.account.PlayStats.builds(launcher)) {
            if (x.sec >= 60) k.append(x.title).append(x.sec / 60).append('|');
        }
        return k.toString();
    }

    private void freshHours() {
        if (closed || headLabel == null || shownProfile == null || cabinetBody == null || hoursKey().equals(shownHours)) return;
        fillCabinet(cabinetBody, shownProfile);
    }

    /** 22.12.2026 (гаммер: «Години збірок є, можна їх ще звести в якусь статистику в "Аккаунті ГК"»); null: ще не грав. */
    private JPanel buildHours() {
        // 29.12.2026: час цього акаунта з сервера, разом з видаленими збірками та іншими ПК, а не всього лаунчера
        List<com.gummer.launcher.account.PlayStats.Build> in = new ArrayList<com.gummer.launcher.account.PlayStats.Build>();
        long all = 0;
        for (com.gummer.launcher.account.PlayStats.Build x : com.gummer.launcher.account.PlayStats.builds(launcher)) {
            if (x.sec < 60) continue;
            in.add(x);
            all += x.sec;
        }
        if (in.isEmpty()) return null;
        JPanel c = sectionCard(FunIcon.Kind.CLOCK, tr("serverAccount.cabinetBuilds"));
        c.add(muted(tr("serverAccount.cabinetBuildsTotal", com.gummer.launcher.util.PlayTime.duration(all), in.size())), "span, wmin 0");
        JPanel t = new JPanel(Mig.of("insets 0, wrap 2, gap 10 2, fillx", "[34!][0:0:,grow,fill]", ""));
        t.setOpaque(false);
        long max = in.get(0).sec;
        for (com.gummer.launcher.account.PlayStats.Build x : in.subList(0, Math.min(6, in.size()))) {
            final JLabel pic = new JLabel(new FunIcon(FunIcon.Kind.BOX, 32));
            Icon f = x.instance == null ? LaunchBar.kindIcon(x.kind, "") : LaunchBar.iconOf(x.instance);
            if (f != null) pic.setIcon(LaunchBar.sized(f, 32));
            else if (com.gummer.launcher.manage.PackSource.known(x.src)) {
                CommunityDock.background(() -> com.gummer.launcher.manage.PackSource.icon(launcher, x.src), img -> {
                    if (img != null) pic.setIcon(new com.skcraft.launcher.swing.CrispIcon(img, 32, 32));
                }, ex -> {
                    // без мережі лишається коробка
                });
            }
            t.add(pic, "spany 2, aligny center");
            JPanel row = new JPanel(new BorderLayout(10, 0));
            row.setOpaque(false);
            JLabel name = LookUi.title(x.instance == null ? x.title : LaunchBar.titleOf(x.instance), 13f);
            name.putClientProperty("html.disable", Boolean.TRUE);
            row.add(name, BorderLayout.CENTER);
            row.add(muted(com.gummer.launcher.util.PlayTime.duration(x.sec)), BorderLayout.EAST);
            t.add(row, "wmin 0");
            t.add(new Bar(x.sec / (double) max), "h 12!, gapbottom 6");
        }
        c.add(t, "span, growx");
        return c;
    }

    /** Картка розділу кабінету: іконка і назва зверху, вміст нижче. */
    private static JPanel sectionCard(FunIcon.Kind icon, String title) {
        JPanel c = LookUi.card("insets 12 14 12 14, gap 10 6, fillx", "[][0:0:,grow,fill]", "");
        c.add(FunIcon.label(icon, 26));
        c.add(LookUi.title(title, 14.5f), "wrap");
        return c;
    }

    /** «Таблетка» з текстом (VIP, регіон). */
    private static JLabel chip(String text) {
        JLabel l = new JLabel(text) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(LookTheme.palette().surface2);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                g.dispose();
                super.paintComponent(g0);
            }
        };
        l.setBorder(BorderFactory.createEmptyBorder(UIScale.scale(4), UIScale.scale(12), UIScale.scale(4), UIScale.scale(12)));
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, 12.5f));
        l.setForeground(LookTheme.palette().text);
        return l;
    }

    private static final Pattern VIP = Pattern.compile("(?i)vip(\\d)\\w*");

    /** Лише привілеї, цікаві гравцю: VIP, політ і все тимчасове; постійні службові групи (клани, пакети приватів) ні. */
    private static String perk(String name, long expires) {
        String title;
        Matcher m = VIP.matcher(name);
        if (m.matches()) {
            title = "VIP" + m.group(1);
        } else if ("fly".equals(name)) {
            title = tr("serverAccount.cabinetFly");
        } else if (expires > 0) {
            title = name;
        } else {
            return null;
        }
        if (expires <= 0) return title + ": " + tr("serverAccount.cabinetForever");
        long days = Math.max(0, (expires * 1000L - System.currentTimeMillis()) / 86400000L);
        return title + ": " + tr("serverAccount.cabinetUntil", date(expires * 1000L), days);
    }

    private static String serverName(String raw) {
        if (raw == null || raw.isEmpty()) return "?";
        // назви серверів у Plan (13.11: Dayz, Main, Main--2, Anarchy, Creative2, Lobby, RolePlay). З 14.11.2026 сервер
        // (launcherApi.php) сам віддає Main-RP для РП: і для RolePlay, і для старого запису Main-2 (той самий сервер до РП)
        String low = raw.toLowerCase(java.util.Locale.ROOT);
        if (low.equals("dayz") || low.startsWith("staldayz")) return "StalDayZ";
        if (low.equals("roleplay") || low.equals("rp")) return "Main-RP";
        raw = raw.replaceAll("-+", "-");
        return Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    private static void fact(JPanel p, String key, String value) {
        p.add(muted(tr(key)));
        JLabel v = new JLabel(value);
        v.setFont(Fonts.derive(v.getFont(), Font.BOLD));
        p.add(v);
    }

    private static JLabel section(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, l.getFont().getSize2D() + 1f));
        return l;
    }

    private static JLabel muted(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        return l;
    }

    private static String date(long ms) {
        if (ms <= 0) return "-";
        return new SimpleDateFormat("dd.MM.yyyy").format(new Date(ms));
    }

    private static String hours(long ms) {
        if (ms < 3600000L) return tr("serverAccount.cabinetLessHour");
        double h = ms / 3600000.0;
        return tr("serverAccount.cabinetHours", h >= 10 ? String.valueOf(Math.round(h)) : String.format("%.1f", h).replace('.', ','));
    }

    /** Смужка частки часу на сервері. */
    private static final class Bar extends JComponent {
        private final double part;

        Bar(double part) {
            this.part = Math.max(0.03, Math.min(1, part));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int y = (getHeight() - 8) / 2;
            g2.setColor(new Color(128, 128, 128, 60));
            g2.fillRoundRect(0, y, getWidth(), 8, 8, 8);
            g2.setColor(new Color(0x4C, 0xAF, 0x50));
            g2.fillRoundRect(0, y, (int) Math.round(getWidth() * part), 8, 8, 8);
            g2.dispose();
        }
    }

    /** Один сервер скінів: поточний скін, вибір PNG, руки, завантаження. */
    private final class SkinPanel extends JPanel {
        private final Target target;
        private final Login login;
        /** 24.12.2026: спереду і ззаду, щоб було видно і плащ; обидві можна крутити. */
        private final SkinFigure front = new SkinFigure(110, 200, 1), back = new SkinFigure(110, 200, 1);
        /** Стан під фігуркою; довгий текст (немає зв'язку) переноситься, а не обрізається. */
        private final JLabel state = new JLabel(" ", SwingConstants.CENTER) {
            @Override
            public void setText(String text) {
                super.setText(text == null || text.startsWith("<html>") ? text
                        : "<html><div style='text-align:center'>" + SwingHelper.htmlEscape(text) + "</div></html>");
                SwingUtilities.invokeLater(ServerAccountDialog.this::growSkins);
            }
        };
        private final JRadioButton classic = new JRadioButton(tr("serverAccount.armsClassic"), true);
        private final JRadioButton slim = new JRadioButton(tr("serverAccount.armsSlim"));
        private final JButton choose = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.choosePng"))), FunIcon.Kind.FOLDER);
        private final JButton upload = KidUi.iconButton(LookUi.primary(new JButton(tr("serverAccount.uploadShort"))), FunIcon.Kind.SEND);
        /** 20.12.2026 (гаммер: «в "скіни" додай кнопку котра дозволить скачати вже завантажений скін собі на пк»). */
        private final JButton save = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.skinSaveShort"))), FunIcon.Kind.DOWNLOAD);
        /** 24.12.2026: каталог, малювалка і «Повернути попередній скін». */
        private final JButton catalog = KidUi.iconButton(LookUi.secondary(new JButton(tr("skinCatalog.title"))), FunIcon.Kind.SHOP);
        private final JButton paint = KidUi.iconButton(LookUi.secondary(new JButton(tr("skinPaint.open"))), FunIcon.Kind.PALETTE);
        private final JButton undo = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.skinUndoShort"))), FunIcon.Kind.BACK);
        /** На сервері є попередній скін. */
        private boolean hasPrev;
        private final JButton history = KidUi.iconButton(LookUi.secondary(new JButton(tr("skinHistory.title"))), FunIcon.Kind.CLOCK);
        private final JButton mine = KidUi.iconButton(LookUi.secondary(new JButton(tr("mySkins.title"))), FunIcon.Kind.SKIN); // 27.12.2026
        private BufferedImage current;
        /** Стандартний скін сервера, коли свого немає (лише для показу). */
        private BufferedImage fallback;
        private BufferedImage chosen;
        private byte[] chosenBytes;
        /** Обрано файл з ПК, а не скін з каталогу чи малювалки. */
        private boolean fromFile;
        /**
         * 28.12.2026 (чат лаунчера: «тонкі руки на скін не ставляться хоча я вибираю їх»): які руки в скіна, що зараз на
         * сервері; null: ще не знаємо. Перемикач на вже завантаженому скіні міняв лише фігурку у вікні, а «Вдягнути»
         * лишалась сірою. Ще й показував він завжди класичні руки, хоч які вони насправді.
         */
        private Boolean worn;
        private boolean armsPicked;

        SkinPanel(Target target, Login login) {
            super(Mig.of("insets 12 14 14 14, wrap 1, fillx, gap 0 6", "[0:0:,grow,fill]", ""));
            setOpaque(false);
            this.target = target;
            this.login = login;
            JLabel name = LookUi.title(target.title, 15.5f);
            name.setIcon(new FunIcon(target == Target.STALDAYZ ? FunIcon.Kind.SHIELD : FunIcon.Kind.GRASS, 24));
            name.setIconTextGap(UIScale.scale(8));
            add(name, "growx 0, alignx center");
            // 07.12.2026 (власник): під назвою, для чого цей скін (скін GummerCraft тепер і скін лаунчера, див. GameSkins)
            JLabel desc = new JLabel("<html><div style='text-align:center'>" + SwingHelper.htmlEscape(tr(target == Target.STALDAYZ
                    ? "serverAccount.skinDesc.staldayz" : "serverAccount.skinDesc.gummercraft")) + "</div></html>", SwingConstants.CENTER);
            desc.setFont(desc.getFont().deriveFont(12.5f));
            desc.setForeground(LookTheme.palette().text3);
            add(desc, "wmin 0, growx, gapbottom 2");
            JPanel preview = new JPanel(Mig.of("insets 0, gap 6 0, al center", "[60:110:110][60:110:110]", "[200!]"));
            preview.setOpaque(false);
            back.view.yaw = Math.PI + front.view.yaw;
            for (SkinFigure f : new SkinFigure[]{front, back}) {
                f.setToolTipText(tr("skinCatalog.turn"));
                f.getAccessibleContext().setAccessibleName(target.title);
                preview.add(f, "grow");
            }
            // 29.11.2026 (власник, компроміс): скіна немає: стандартний Стів з сервера і підпис «Скін ще не завантажено»,
            // місце під фігурку завжди є, тож картки серверів однієї висоти
            add(preview, "h 200!");
            // 09.12.2026 (гаммер: смужка завантаження там, де підгрузка на очах): поки скін вантажиться чи відправляється
            add(com.gummer.launcher.look.Loading.stripWhile(state, tr("serverAccount.skinLoading"), tr("serverAccount.uploading")), "h 6!, gapx 30 30");
            state.setFont(state.getFont().deriveFont(12.5f));
            state.setForeground(LookTheme.palette().text3);
            add(state, "wmin 0");
            ButtonGroup g = new ButtonGroup();
            g.add(classic);
            g.add(slim);
            com.gummer.launcher.look.GroupKeys.install(g);
            classic.setOpaque(false);
            slim.setOpaque(false);
            add(classic, "split 2, growx 0, alignx center");
            add(slim, "growx 0, gapleft 12");
            add(catalog, "split 2, h 34!, gaptop 4, sg two");
            add(paint, "h 34!, gapleft 6, sg two");
            add(mine, "split 2, h 34!, sg two");
            add(history, "h 34!, gapleft 6, sg two");
            // 29.12.2026 (гаммер: «Коли зявляється повернути попередній він збільшує в висоту ціле йобане вікно»): завжди на
            // місці, без скіна чи попереднього сірі
            add(save, "split 2, h 34!, sg two");
            add(undo, "h 34!, gapleft 6, sg two");
            save.setToolTipText(tr("serverAccount.skinSave"));
            undo.setToolTipText(tr("serverAccount.skinUndo"));
            add(choose, "split 2, h 38!, sg two");
            add(upload, "h 38!, gapleft 6, sg two");
            upload.setToolTipText(tr("serverAccount.upload"));
            undo.setEnabled(false);
            undo.addActionListener(e -> undo());
            catalog.addActionListener(e -> openCatalog());
            history.addActionListener(e -> openHistory());
            mine.addActionListener(e -> openMine());
            paint.addActionListener(e -> openPaint(chosen != null ? SkinModel.pixels(chosen) : current == null ? null : SkinModel.pixels(current), slim.isSelected(), chosen != null));
            save.setEnabled(false);
            save.addActionListener(e -> saveToPc());
            upload.setEnabled(false);
            classic.addActionListener(e -> armsPicked());
            slim.addActionListener(e -> armsPicked());
            choose.addActionListener(e -> choosePng());
            upload.addActionListener(e -> doUpload());
            loadCurrent();
        }

        private void loadCurrent() {
            state.setText(tr("serverAccount.skinLoading"));
            fromCache();
            loadArms();
        }

        /** Які руки в скіна на сервері: це знає лише підпис скіна, у самій картинці цього немає. */
        private void loadArms() {
            background(() -> {
                for (com.gummer.launcher.account.SkinCatalog.Past p : api.skinHistory(target, login)) if (p.now) return p.slim;
                return null;
            }, now -> {
                worn = now;
                if (now == null || chosen != null) return;
                if (armsPicked) {
                    armsReady();
                    return;
                }
                arms(now);
                redraw();
            }, ex -> { // без мережі перемикач показує, що видно з картинки
            });
        }

        private void arms(boolean thin) {
            (thin ? slim : classic).setSelected(true);
        }

        private void armsPicked() {
            armsPicked = true;
            redraw();
            armsReady();
        }

        /** Скін уже на сервері, а руки обрано інші: їх теж можна надіслати. */
        private boolean armsChanged() {
            return chosen == null && current != null && armsPicked && (worn == null || worn != slim.isSelected());
        }

        private void armsReady() {
            if (chosen != null || current == null || !choose.isEnabled()) return; // обрано новий скін, або саме йде завантаження
            boolean on = armsChanged();
            upload.setEnabled(on);
            state.setText(on ? tr("serverAccount.armsPicked") : wornText());
        }

        private String wornText() {
            return current == null ? tr("serverAccount.skinNone") : tr(target == Target.STALDAYZ ? "serverAccount.skinCurrent.staldayz" : "serverAccount.skinCurrent.gummercraft");
        }

        /**
         * 29.11.2026: скін з {@link AccountCache} (status і download тепер робить він, у фоні). Без свого скіна сервер
         * віддає стандартного Стіва: він і показується з «Скін ще не завантажено» (14.11.2026, власник 29.11).
         */
        void fromCache() {
            AccountCache.Skin s = AccountCache.skin(target);
            if (s == null) {
                String err = AccountCache.error();
                if (err != null && current == null && fallback == null && chosen == null) {
                    state.setText(new AccountException(err, 0, null).text());
                }
                return;
            }
            BufferedImage cur = s.has ? s.image : null, fb = s.has ? null : s.image;
            hasPrev = s.prev;
            undo.setEnabled(s.prev && choose.isEnabled());
            if (cur == current && fb == fallback) return;
            current = cur;
            fallback = fb;
            if (chosen == null) {
                if (current != null && worn == null && !armsPicked) arms(SkinRender.looksSlim(current));
                state.setText(armsChanged() ? tr("serverAccount.armsPicked") : wornText());
                redraw();
            }
        }

        private void choosePng() {
            File f = new com.gummer.launcher.swing.NativeFileDialog(ServerAccountDialog.this).filter(tr("serverAccount.pngFilter"), "png").openFile();
            if (f == null) return;
            try {
                byte[] data = Files.readAllBytes(f.toPath());
                BufferedImage img = data.length > 65536 ? null : ImageIO.read(new ByteArrayInputStream(data));
                if (img == null || img.getWidth() != 64 || (img.getHeight() != 64 && img.getHeight() != 32)) {
                    state.setText(tr("serverAccount.error.skin_invalid"));
                    return;
                }
                chosen = img;
                chosenBytes = data;
                fromFile = true;
                slim.setSelected(SkinRender.looksSlim(img));
                classic.setSelected(!slim.isSelected());
                String name = f.getName();
                if (name.length() > 22) name = name.substring(0, 19) + "...";
                state.setText(tr("serverAccount.skinChosen", name));
                upload.setEnabled(true);
                redraw();
            } catch (IOException e) {
                state.setText(tr("serverAccount.error.skin_invalid"));
            }
        }

        private String where() {
            return target == Target.STALDAYZ ? "staldayz" : "gummercraft";
        }

        private void openCatalog() {
            SkinCatalogWindow.open(ServerAccountDialog.this, target.title, new SkinCatalogWindow.Use() {
                @Override
                public void wear(com.gummer.launcher.account.SkinCatalog.Item item, byte[] png, boolean thin) {
                    choose(png, thin);
                    send(() -> {
                        api.wearSkin(target, login, item.id);
                        return png;
                    }, null, false);
                }

                @Override
                public void edit(int[] px, boolean thin) {
                    openPaint(px, thin, true);
                }
            });
        }

        private void openMine() {
            SkinCatalogWindow.gallery(ServerAccountDialog.this, target.title, launcher.getBaseDir(), new SkinCatalogWindow.Use() {
                @Override
                public void wear(com.gummer.launcher.account.SkinCatalog.Item item, byte[] png, boolean thin) {
                    choose(png, thin);
                    doUpload();
                }

                @Override
                public void edit(int[] px, boolean thin) {
                    openPaint(px, thin, true);
                }
            });
        }

        private void openHistory() {
            SkinCatalogWindow.history(ServerAccountDialog.this, target.title, () -> api.skinHistory(target, login), tex -> {
                List<com.gummer.launcher.account.SkinCatalog.Past> left = api.forgetSkin(target, login, tex);
                // забутий скін міг бути «попереднім»: кнопка повернення про нього вже не знає
                AccountCache.refresh();
                return left;
            }, new SkinCatalogWindow.Use() {
                @Override
                public void wear(com.gummer.launcher.account.SkinCatalog.Item item, byte[] png, boolean thin) {
                    choose(png, thin);
                    send(() -> {
                        api.wearPast(target, login, item.tex);
                        return png;
                    }, null, false);
                }

                @Override
                public void edit(int[] px, boolean thin) {
                    openPaint(px, thin, true);
                }
            });
        }

        private void openPaint(int[] px, boolean thin, boolean fresh) {
            SkinPaint.open(ServerAccountDialog.this, launcher.getBaseDir(), where(), target.title, px, thin, fresh, (png, s) -> {
                choose(png, s);
                doUpload(() -> SkinPaint.forget(launcher.getBaseDir(), where()));
            });
        }

        /** Скін з каталогу чи малювалки стає обраним, як файл з ПК. */
        private void choose(byte[] png, boolean thin) {
            int[] px = SkinCatalogWindow.pixels(png);
            if (px == null) return;
            chosen = SkinModel.image(px);
            chosenBytes = png;
            fromFile = false;
            (thin ? slim : classic).setSelected(true);
            redraw();
        }

        private void undo() {
            send(() -> {
                byte[] png = api.undoSkin(target, login);
                return png == null ? new byte[0] : png;
            }, () -> {
                if (current != null) arms(SkinRender.looksSlim(current)); // доки сервер не скаже точно
            }, chosenBytes != null);
        }

        boolean hasPending() {
            return (chosenBytes != null || armsChanged()) && upload.isEnabled();
        }

        void discard() {
            chosen = null;
            chosenBytes = null;
            upload.setEnabled(false);
            armsPicked = false;
            if (current != null) arms(worn != null ? worn : SkinRender.looksSlim(current));
            state.setText(wornText());
            redraw();
        }

        private void doUpload() {
            doUpload(null);
        }

        private void doUpload(Runnable after) {
            if (chosenBytes == null && !armsChanged()) return;
            final byte[] picked = chosenBytes;
            final int[] same = picked == null ? SkinModel.pixels(current) : null; // той самий скін, інші лише руки
            final boolean isSlim = slim.isSelected(), keep = picked != null && fromFile;
            send(() -> {
                byte[] data = picked != null ? picked : SkinPaint.png(same);
                api.uploadSkin(target, login, data, isSlim);
                // 27.12.2026 (гаммер: «завантажений гравцем скін має автоматично з'явитись у вкладці "Мої скіни"»)
                int[] px = keep ? SkinCatalogWindow.pixels(data) : null;
                if (px != null) {
                    try {
                        MySkins.add(launcher.getBaseDir(), px, isSlim);
                    } catch (IOException e) {
                        java.util.logging.Logger.getLogger(ServerAccountDialog.class.getName()).log(java.util.logging.Level.WARNING, "Uploaded skin not kept in my skins", e); // скін на сервері, це головне
                    }
                }
                return data;
            }, after, true);
        }

        private void buttons(boolean on) {
            for (JButton b : new JButton[]{choose, catalog, paint, history, mine}) b.setEnabled(on);
            undo.setEnabled(on && hasPrev);
        }

        /** Змінити скін на сервері: файл, скін з каталогу чи попередній. {@code retry}: після відмови обраний файл можна надіслати ще раз. */
        private void send(Callable<byte[]> work, Runnable after, boolean retry) {
            upload.setEnabled(false);
            buttons(false);
            state.setText(tr("serverAccount.uploading"));
            background(work, data -> {
                buttons(true);
                int[] px = SkinCatalogWindow.pixels(data);
                if (px != null) {
                    current = SkinModel.image(px); // руки лишаються ті, що надіслано: з картинки їх не видно
                    AccountCache.skinUploaded(target, data);
                } else {
                    AccountCache.refresh(); // скін змінено, а картинка не дійшла: кеш прочитає її з нашого сервера
                }
                if (after != null) after.run();
                chosen = null;
                chosenBytes = null;
                armsPicked = false;
                worn = slim.isSelected();
                state.setText(tr("serverAccount.uploaded"));
                redraw();
                changed();
                loadArms();
            }, ex -> {
                buttons(true);
                if (ex instanceof AccountException && ((AccountException) ex).isTokenInvalid()) {
                    signedOut();
                    return;
                }
                if (retry) upload.setEnabled(true);
                else discard();
                state.setText(errorText(ex));
            });
        }

        /**
         * Зберегти свій уже завантажений скін (той, що на сервері) у PNG на ПК: байти як їх віддав сервер, а щойно
         * завантажений з цього вікна ще не в кеші, тоді картинка, записана заново (64x64, без втрат).
         */
        private void saveToPc() {
            if (current == null) return;
            String file = (target == Target.STALDAYZ ? "staldayz" : "gummercraft") + "-skin.png";
            File f = new com.gummer.launcher.swing.NativeFileDialog(ServerAccountDialog.this).filter(tr("serverAccount.pngFilter"), "png")
                    .fileName(file).saveFile();
            if (f == null) return;
            AccountCache.Skin s = AccountCache.skin(target);
            byte[] png = s != null && s.has && s.image == current ? s.png() : null;
            try {
                if (png != null) Files.write(f.toPath(), png);
                else if (!ImageIO.write(current, "png", f)) throw new IOException("no PNG writer");
                state.setText(tr("serverAccount.skinSaved", f.getName()));
            } catch (IOException ex) {
                state.setText(tr("serverAccount.skinSaveFailed", String.valueOf(ex.getMessage())));
            }
        }

        private void redraw() {
            save.setEnabled(current != null);
            BufferedImage img = chosen != null ? chosen : current != null ? current : fallback;
            int[] px = SkinModel.pixels(img);
            front.skin(px, slim.isSelected());
            back.skin(px, slim.isSelected());
        }

        /** Плащ на фігурках. На StalDayZ скіни показує SkinsRestorer, плащів там немає. */
        void cape(String id) {
            if (target == Target.STALDAYZ) return;
            int[] c = Trinkets.capeSkin(id);
            for (SkinFigure f : new SkinFigure[]{front, back}) {
                f.look.cape = c;
                f.changed();
            }
        }
    }

    /**
     * 29.11.2026: перехід між кабінетом і скінами. Скіни: вікно по висоті своїх карток (без порожнього низу), кабінет:
     * розмір, який був до переходу.
     */
    private void showPage(String page) {
        boolean skins = "skins".equals(page);
        if (skins && skinsPage == null && skinsLogin != null) {
            skinsPage = buildSkins(skinsLogin);
            accountCard.add(skinsPage, "skins");
            for (SkinPanel sp : skinPanels) sp.fromCache();
            fillCapes();
        }
        if (!skins && capes != null) capes.forget();
        // 28.12.2026 (гаммер: «Якщо перше відкрити скіни, а потім аккаунт, аккаунт залишається розміром зі скіни, але
        // обрізаним»): «Скіни» відкривають і в ще схованому вікні, розмір кабінету тоді не запам'ятовувався
        if (skins && !onSkins) cabinetSize = getSize();
        inner.show(accountCard, page);
        boolean was = onSkins;
        onSkins = skins;
        if (skins) {
            refreshNickTip(skinsLogin);
            SwingUtilities.invokeLater(this::fitSkins);
        } else if (was) {
            if (cabinetSize != null) setSize(cabinetSize);
            else if (built != null) fitContent();
            keepOnScreen();
            validate(); // перший кадр уже за новою розкладкою
        }
    }

    /** Висота вікна під сторінку скінів (двічі: текст з переносом знає свою висоту лише після першої розкладки). */
    private void fitSkins() {
        if (!onSkins || skinsPage == null || !isDisplayable()) return;
        for (int i = 0; i < 2; i++) {
            KidUi.invalidateAll(skinsPage);
            validate();
            int extra = getHeight() - accountCard.getHeight();
            int h = skinsPage.getPreferredSize().height + extra;
            h = Math.min(h, LookUi.workHeight(this) - 8);
            if (h != getHeight()) setSize(getWidth(), h);
        }
        keepOnScreen();
    }

    /** Вікно виросло і низ вийшов за екран: знову по центру. */
    private void keepOnScreen() {
        if (getGraphicsConfiguration() == null) return;
        Rectangle s = getGraphicsConfiguration().getBounds();
        if (getY() + getHeight() > s.y + LookUi.workHeight(this)) LookUi.center(this, getOwner());
    }

    /** 23.12.2026: стан під скіном у два рядки (помилка, довга назва файлу) виштовхував кнопки за нижній край. Лише росте, щоб не смикалось. */
    private void growSkins() {
        if (!onSkins || skinsPage == null || !isDisplayable()) return;
        validate();
        if (skinsPage.getPreferredSize().height > accountCard.getHeight()) fitSkins();
    }

    /** Збільшити вікно, якщо вміст не влазить (великий масштаб, довгі тексти), але не більше за екран. */
    private void fitContent() {
        // 30.11.2026 (власник: «нашо таке велике вікно»): текст з переносом знає свою висоту лише після розкладки на
        // справжній ширині, а до показу вікна розкладки не було (validate без вікна ОС нічого не робить). Тоді текст
        // шириною 0 здавався дуже високим, і вікно виростало до ~1090 px замість ~720. Тепер спершу вікно ОС
        // (як у prebuild) і дві розкладки, потім розмір від початкового, а не від уже збільшеного.
        if (!isDisplayable()) addNotify();
        for (int i = 0; i < 2; i++) {
            KidUi.invalidateAll(getContentPane());
            validate();
        }
        Dimension pref = getPreferredSize();
        Dimension base = baseSize != null ? baseSize : getSize();
        Rectangle screen = getGraphicsConfiguration() != null ? getGraphicsConfiguration().getBounds() : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        int w = Math.min(Math.max(base.width, pref.width), screen.width - 40);
        int h = Math.min(Math.max(base.height, pref.height), LookUi.workHeight(this) - 8);
        if (w != getWidth() || h != getHeight()) {
            setSize(w, h);
            LookUi.center(this, getOwner());
        }
    }

    /** Форма без входу: список акаунтів цього ПК і «Назад», якщо з теперішнього не вийшли. */
    private void showOut() {
        String now = ServerAccount.savedNick();
        if (now.isEmpty()) {
            built = null;
            headLabel = null; // свіжі дані з пам'яті вже не для цього вікна
            accountCard.removeAll(); // і висота вікна вже за формою, а не за кабінетом
            skinsPage = null;
            skinsLogin = null;
            capes = null;
        }
        backIn.setVisible(home != null);
        known.removeAll();
        int n = 0;
        for (com.gummer.launcher.account.KnownAccounts.Entry e : com.gummer.launcher.account.KnownAccounts.list()) {
            if (home != null) break; // список щойно був у «Змінити акаунт»
            if (n == 0) known.add(AccountUi.label(tr("serverAccount.known")), "gaptop 4");
            if (++n > KNOWN_SHOWN) {
                JButton all = AccountUi.link(tr("serverAccount.known.all"));
                all.addActionListener(x -> AccountSwitch.open(this, this::switchTo, () -> askLogin("", null)));
                known.add(all, "growx 0, alignx center");
                break;
            }
            JButton b = AccountSwitch.button(e, e.ready() ? null : tr("serverAccount.switch.password"), false, 26);
            b.addActionListener(x -> switchTo(e.nick));
            known.add(b, "wmin 0, h 42!");
        }
        known.setVisible(n > 0);
        known.revalidate();
        cards.show(root, "out");
        fitOut();
    }

    /**
     * 29.12.2026 (гаммер: «розмір вікна зробити не більший ніж треба, під контент»): під формою входу вікно рівно по ній, а
     * не 860x600, як для кабінету. Висота за вищою з двох форм, щоб не стрибала між «Увійти» і «Створити».
     */
    private void fitOut() {
        if (!isDisplayable()) addNotify();
        setMinimumSize(null);
        Rectangle screen = getGraphicsConfiguration() != null ? getGraphicsConfiguration().getBounds() : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        int w = Math.min(UIScale.scale(OUT_WIDTH), screen.width - 40);
        for (int i = 0; i < 3; i++) { // текст з переносом знає свою висоту лише після розкладки на справжній ширині
            KidUi.invalidateAll(getContentPane());
            validate();
            int h = Math.min(getPreferredSize().height, LookUi.workHeight(this) - 8);
            if (w != getWidth() || h != getHeight()) setSize(w, h);
        }
        validate();
        LookUi.center(this, getOwner());
    }

    private static final int OUT_WIDTH = 660;

    private static final int KNOWN_SHOWN = 4;

    /** «Вийти»: залишити акаунт у списку цього ПК чи прибрати. Вхід без «Запам'ятати» зникає без питання. */
    private void logout(String nick) {
        boolean listed = false;
        for (com.gummer.launcher.account.KnownAccounts.Entry e : com.gummer.launcher.account.KnownAccounts.list()) listed |= e.nick.equalsIgnoreCase(nick);
        if (listed) {
            Object[] opts = {tr("serverAccount.logoutKeep"), tr("serverAccount.switch.remove"), tr("button.cancel")};
            int r = JOptionPane.showOptionDialog(this, KidUi.dialogText(tr("serverAccount.logoutAsk", nick), 420), tr("serverAccount.logout"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
            if (r != 0 && r != 1) return;
            if (r == 1) com.gummer.launcher.account.KnownAccounts.remove(nick);
        }
        boolean forgotten = !listed;
        ServerAccount.leave();
        for (com.gummer.launcher.account.KnownAccounts.Entry e : com.gummer.launcher.account.KnownAccounts.list()) forgotten &= !e.nick.equalsIgnoreCase(nick);
        loginNick.setText(forgotten ? "" : nick);
        loginStatus.setText(" "); // «Введи пароль від ...» від попередньої спроби змінити акаунт
        showOut();
        changed();
    }

    /** Для кого збудовано кабінет; null: у вікні форма входу. */
    private String built;

    /**
     * 27.12.2026: вхід міг змінитись і не в цьому вікні (сервер відхилив старий: пароль змінено на іншому ПК, «Вийти на всіх
     * пристроях»). Кнопка «Увійти в акаунт» показувала тоді кабінет попереднього акаунта замість форми.
     */
    private void sync() {
        Login l = ServerAccount.saved();
        if (l == null) {
            if (built != null) showOut();
        } else if (!l.nick.equals(built)) {
            showAccount(l, false);
        } else {
            cards.show(root, "in");
        }
    }

    /** Акаунт зі списку: без пароля, або форма входу з його ніком, якщо вхід уже не діє. */
    private void switchTo(String nick) {
        if (ServerAccount.saved() != null && !skinsSettled()) return;
        Login l = ServerAccount.use(nick);
        if (l == null) {
            askLogin(nick, tr("serverAccount.switch.typePassword", nick));
            return;
        }
        addLocalAccount(l.nick);
        loginStatus.setText(" ");
        showAccount(l, false);
    }

    private void askLogin(String nick, String why) {
        if (home == null && ServerAccount.saved() != null) { // з теперішнього акаунта не виходили: нове вікно поверх кабінету
            if (skinsSettled()) openAdd(nick, why);
            return;
        }
        toLogin.run();
        loginNick.setText(nick);
        loginPass.setText("");
        loginStatus.setForeground(UIManager.getColor("Label.foreground"));
        loginStatus.setText(why == null ? " " : "<html>" + SwingHelper.htmlEscape(why) + "</html>");
        showOut();
        SwingUtilities.invokeLater(() -> (nick.isEmpty() ? loginNick : loginPass).requestFocusInWindow());
    }

    /** 27.12.2026: вікно одразу на вході або на реєстрації (пропозиція після першого запуску, {@link AccountOffer}). */
    static void openForm(boolean register) {
        openMine();
        ServerAccountDialog d = open;
        if (d == null || ServerAccount.saved() != null) return;
        if (register) d.showRegister("");
        else d.askLogin("", null);
    }

    private void signedOut() {
        ServerAccount.forget();
        AccountCache.clear();
        if (headNick != null) loginNick.setText(headNick);
        showOut();
        changed();
        fail(loginStatus, tr("serverAccount.error.token_invalid"));
    }

    // ------------------------------------------------------------------ локальний акаунт, забутий пароль

    private boolean hasLocalAccount(String nick) {
        AccountList list = launcher.getAccounts();
        for (int i = 0; i < list.getSize(); i++) {
            SavedSession s = list.getElementAt(i);
            if (s.getType() == UserType.LEGACY && nick.equals(s.getUsername())) return true;
        }
        return false;
    }

    /** 1.33 (власник): після входу чи реєстрації локальний акаунт з тим самим ніком додається сам, без окремої кнопки. */
    private void addLocalAccount(String nick) {
        if (nick == null || nick.isEmpty() || hasLocalAccount(nick)) return;
        if (com.skcraft.launcher.auth.MergedAccounts.licence(launcher.getAccounts(), nick) != null) return; // 29.12.2026: грати ліцензією з тим самим ніком
        launcher.getAccounts().add(new OfflineSession(nick).toSavedSession());
        Persistence.commitAndForget(launcher.getAccounts());
    }

    /**
     * 06.12.2026 (гаммер, тікети «забув пароль»: 23 звернення, поле «що знаю про акаунт» порожнє в усіх, більшість ніків
     * не існувала або щойно створена в лаунчері). Спершу без звернення: лаунчер увійшов у цей нік -> новий пароль одразу
     * ({@link NewPasswordDialog}); ніка на сервері немає -> «Створити акаунт». Лише тоді звернення, і форма сама спитає
     * сервер, чи збігається адреса (helper Chatwoot покаже це адміну).
     */
    private void forgotPassword(String nick) {
        if (nick == null || nick.trim().isEmpty()) {
            fail(loginStatus, tr("serverAccount.forgotNeedNick"));
            loginNick.requestFocusInWindow();
            return;
        }
        final String n = nick.trim();
        Login saved = ServerAccount.saved();
        if (saved != null && saved.nick != null && saved.nick.equalsIgnoreCase(n)) {
            NewPasswordDialog.open(this, launcher, () -> forgotTicket(n));
            return;
        }
        busy(loginButton, loginStatus, tr("serverAccount.forgotChecking"));
        background(() -> api.forgot(n), c -> {
            loginButton.setEnabled(true);
            loginStatus.setText(" ");
            if (!c.account) askCreateAccount(this, n);
            else forgotTicket(n);
        }, ex -> {
            loginButton.setEnabled(true);
            loginStatus.setText(" ");
            forgotTicket(n); // сервер не відповів чи старий: як раніше
        });
    }

    /**
     * «Такого акаунта немає»: пояснення і кнопка «Створити акаунт», яка відкриває реєстрацію з цим ніком (вікно
     * акаунта збудоване наперед, {@link #prebuild}). true, якщо гравець вибрав створення.
     */
    static boolean askCreateAccount(Component parent, String nick) {
        Object[] opts = {tr("serverAccount.noAccount.create"), tr("serverAccount.noAccount.cancel")};
        int r = JOptionPane.showOptionDialog(parent, KidUi.dialogText(tr("serverAccount.noAccount.text", nick), 420),
                tr("serverAccount.noAccount.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, opts, opts[0]);
        if (r != 0) return false;
        ServerAccountDialog d = parent instanceof ServerAccountDialog ? (ServerAccountDialog) parent : open; // «Додати акаунт» лишається собою
        if (d == null || !d.isDisplayable()) {
            JOptionPane.showMessageDialog(parent, KidUi.dialogText(tr("serverAccount.noAccount.openAccount"), 420),
                    tr("serverAccount.noAccount.title"), JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        d.showRegister(nick);
        return true;
    }

    private void showRegister(String nick) {
        if (home == null) showPage("cabinet");
        if ((home != null || ServerAccount.saved() == null) && toRegister != null) {
            toRegister.run();
            regNick.setText(nick);
            regPass.setText("");
            regPass2.setText("");
            SwingUtilities.invokeLater((nick.isEmpty() ? regNick : regPass)::requestFocusInWindow);
        }
        if (!isVisible()) setVisible(true);
        toFront();
    }

    /** Пароль скидають адміни вручну: форма підтримки з готовим текстом або бот, якщо форми немає. */
    private void forgotTicket(String nick) {
        String text = tr("support.passwordText", nick.isEmpty() ? "?" : nick, tr("serverAccount.forgotServer"));
        if (support != null) {
            SupportDialog.showPrefilled(this, support, selectedInstance, "StalDayZ", text);
        } else {
            SwingHelper.openURL(HELP_BOT, this);
        }
    }

    /** «Вийти на всіх пристроях»: питання, запит у фоні, підсумок. */
    private void logoutEverywhere() {
        final Login login = ServerAccount.saved();
        if (login == null) return;
        int r = JOptionPane.showConfirmDialog(this, KidUi.dialogText(tr("serverAccount.logoutAllAsk"), 400),
                tr("serverAccount.logoutAll"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        new SwingWorker<Login, Void>() {
            @Override
            protected Login doInBackground() throws Exception {
                return api.logoutAll(login);
            }

            @Override
            protected void done() {
                try {
                    get();
                    JOptionPane.showMessageDialog(ServerAccountDialog.this, KidUi.dialogText(tr("serverAccount.logoutAllDone"), 400),
                            tr("serverAccount.logoutAll"), JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable c = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(ServerAccountDialog.this, errorText(c), tr("serverAccount.logoutAll"), JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ дрібниці

    static String errorText(Throwable ex) {
        if (ex instanceof AccountException) {
            AccountException a = (AccountException) ex;
            if ("rate_limited".equals(a.code) && a.retryAfter > 0) {
                return tr("serverAccount.error.rate_limited_for", Math.max(1, (a.retryAfter + 59) / 60));
            }
            return a.text();
        }
        log.log(Level.WARNING, "Server account request failed", ex);
        return tr("serverAccount.error.unknown", ex.getClass().getSimpleName());
    }

    private static void busy(JButton b, JLabel status, String text) {
        b.setEnabled(false);
        status.setForeground(UIManager.getColor("Label.foreground"));
        status.setText(text);
    }

    private static void fail(JLabel status, String text) {
        status.setForeground(new Color(0xE0, 0x6C, 0x5B));
        status.setText("<html>" + SwingHelper.htmlEscape(text) + "</html>");
    }

    private <T> void background(Callable<T> work, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> {
                    if (!closed) ok.accept(r);
                });
            } catch (Throwable e) {
                SwingUtilities.invokeLater(() -> {
                    if (!closed) err.accept(e);
                });
            }
        }, "server-account");
        t.setDaemon(true);
        t.start();
    }

    private static JLabel title(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, l.getFont().getSize2D() + 3f));
        return l;
    }

    private static JButton linkButton(String text) {
        JButton b = new JButton(text);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setForeground(UIManager.getColor("Component.linkColor") != null ? UIManager.getColor("Component.linkColor") : new Color(0x58, 0x9D, 0xF6));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /**
     * 27.12.2026: рядок стану входу. HTML у звичайному JLabel знає свою висоту лише після першого малювання, тож довге
     * пояснення («Щоб змінити скін ..., увійди тим») залишалось з одним рядком, а решта зникала.
     */
    private static final class Wrapped extends JLabel {
        Wrapped() {
            super(" ");
        }

        @Override
        public Dimension getPreferredSize() {
            Object v = getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            int w = getWidth() > 0 ? getWidth() : getParent() == null ? 0 : getParent().getWidth();
            if (v instanceof javax.swing.text.View && w > 0) {
                Insets in = getInsets();
                w -= in.left + in.right;
                javax.swing.text.View view = (javax.swing.text.View) v;
                if (view.getPreferredSpan(javax.swing.text.View.X_AXIS) > w) view.setSize(w, 0);
            }
            return super.getPreferredSize();
        }
    }

    /** Довгий рядок стану додав формі висоти: вікно росте, щоб нижній текст не ховався. Саме не зменшується. */
    private void growForm() {
        if (!isShowing() || onSkins && skinsPage != null || built != null) return;
        for (int i = 0; i < 2; i++) { // текст з переносом знає висоту з другого разу
            KidUi.invalidateAll(getContentPane());
            validate();
        }
        int h = Math.min(getPreferredSize().height, LookUi.workHeight(this) - 8);
        if (h > getHeight()) setSize(getWidth(), h);
    }

    private static JTextArea wrapText(String text, boolean small) {
        JTextArea a = new JTextArea(text);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setBorder(null);
        a.setFont(UIManager.getFont(small ? "small.font" : "Label.font"));
        a.setForeground(UIManager.getColor("Label.foreground"));
        return a;
    }

    private void changed() {
        if (onChange == null) return;
        try {
            onChange.run();
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Account chip refresh failed", e);
        }
    }

    /** Закрити вікно, якщо немає вибраного, але не завантаженого скіна (або гравець відмовився від нього). */
    /** Сховати вікно, бо на його місце стає публічна сторінка; false: гравець вирішив залишитись (незбережений скін). */
    boolean leave() {
        closeAsked();
        return !isVisible();
    }

    /** 22.12.2026 (гаммер: «не закривай аккаунт гк - гравцю його треба відкривати заново»): стати ліворуч від панелі. */
    private void aside() {
        Rectangle r = CommunityDock.spot();
        if (r == null || !isShowing() || getX() + getWidth() <= r.x - 8) return;
        int left = getOwner() == null ? 0 : Math.max(getOwner().getX(), getGraphicsConfiguration().getBounds().x) + 8;
        setLocation(Math.max(left, r.x - 8 - getWidth()), getY());
    }

    private void closeAsked() {
        if (home != null) {
            dispose();
            return;
        }
        // 29.11.2026: сховати, а не зруйнувати: наступне відкриття покаже готове вікно одразу (prebuild)
        if (skinsSettled()) {
            setVisible(false);
            if (capes != null) capes.forget();
            changed();
        }
    }

    /**
     * 14.11.2026 (shumer): скін вибрали, бачили його в прев'ю і закрили вікно, не натиснувши «Завантажити на сервер»;
     * напис «ще не завантажено» обрізала довга назва файлу. Тепер перед виходом зі сторінки скінів питаємо.
     * true: можна йти далі.
     */
    private boolean skinsSettled() {
        for (SkinPanel sp : skinPanels) {
            if (!sp.hasPending()) continue;
            showPage("skins");
            Object[] options = {tr("serverAccount.pendingUpload"), tr("serverAccount.pendingDiscard"), tr("serverAccount.pendingStay")};
            int r = JOptionPane.showOptionDialog(this, tr("serverAccount.pendingText", sp.target.title), getTitle(),
                    JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            if (r == JOptionPane.YES_OPTION) {
                sp.doUpload();
                return false;
            }
            if (r != JOptionPane.NO_OPTION) return false;
            sp.discard();
        }
        return true;
    }

    /** Кнопка до розділу панелі з лічильником нового; вікно залишається відкритим поруч. */
    /** 23.12.2026: на низькому екрані гортається, а де місце є, виглядає як без прокрутки. Вужче за вміст не стає. */
    private static JComponent tall(final JComponent c) {
        JPanel in = new ProfileWindow.Body();
        in.setLayout(Mig.of("insets 0, fillx", "[grow,fill]", "[top]"));
        in.add(c);
        JScrollPane sp = new JScrollPane(in, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            private int bar() {
                return getVerticalScrollBar().isVisible() ? getVerticalScrollBar().getPreferredSize().width : 0;
            }

            @Override
            public Dimension getPreferredSize() {
                Dimension d = c.getPreferredSize();
                return new Dimension(d.width + bar(), d.height);
            }

            @Override
            public Dimension getMinimumSize() {
                return new Dimension(c.getMinimumSize().width + bar(), Math.min(140, c.getPreferredSize().height));
            }
        };
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        return sp;
    }

    /**
     * 23.12.2026 (гаммер про шість кнопок у два стовпчики: «жахливі»): плитки в один рядок, іконка над написом. Не влазять
     * усі, то по три в рядку.
     */
    private static final class Tiles extends JPanel {
        private static final int GAP = 8;

        Tiles(FunIcon.Kind[] icons, JButton... bs) {
            super(null);
            setOpaque(false);
            for (int i = 0; i < bs.length; i++) {
                JButton b = bs[i];
                b.setIcon(new FunIcon(icons[i], 24));
                b.setVerticalTextPosition(SwingConstants.BOTTOM);
                b.setHorizontalTextPosition(SwingConstants.CENTER);
                b.setIconTextGap(4);
                b.setMargin(new Insets(6, 4, 6, 4));
                add(b);
            }
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    if (run(getWidth(), false) != getHeight()) SwingUtilities.invokeLater(Tiles.this::revalidate);
                }
            });
        }

        private int run(int width, boolean place) {
            List<Component> on = new ArrayList<Component>();
            int w = 0, h = 60;
            for (Component c : getComponents()) {
                if (!c.isVisible()) continue;
                on.add(c);
                Dimension d = c.getPreferredSize();
                w = Math.max(w, d.width);
                h = Math.max(h, d.height);
            }
            if (on.isEmpty()) return 0;
            int cols = width >= (w + GAP) * on.size() - GAP ? on.size() : Math.min(on.size(), width >= (w + GAP) * 3 - GAP ? 3 : 2);
            for (int i = 0; place && i < on.size(); i++) {
                int col = i % cols, x = (width + GAP) * col / cols, next = (width + GAP) * (col + 1) / cols;
                on.get(i).setBounds(x, i / cols * (h + GAP), next - x - GAP, h);
            }
            int rows = (on.size() + cols - 1) / cols;
            return rows * (h + GAP) - GAP;
        }

        @Override
        public void doLayout() {
            run(getWidth(), true);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(400, run(getWidth() > 0 ? getWidth() : 800, false));
        }
    }

    private JButton link(FunIcon.Kind icon, String text, final java.util.function.IntSupplier news, final Runnable go) {
        JButton b = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                int n = news.getAsInt();
                if (n <= 0) return;
                Graphics2D q = DockUi.smooth(g);
                // 22.12.2026 (гаммер: «Цифра з кількістю нових пвд мала б бути в кутику зверху ... вона закрила "ня"»)
                DockUi.badge(q, n, getWidth() - 2, 1, getFont());
                q.dispose();
            }
        };
        KidUi.iconButton(LookUi.secondary(b), icon);
        b.addActionListener(e -> {
            go.run();
            aside();
        });
        return b;
    }

    /** Скільки друзів у лаунчері та лічильники нового на кнопках до розділів. */
    private void updateLinks() {
        if (toFriends == null) return;
        com.gummer.launcher.account.Friends.State s = com.gummer.launcher.account.Friends.state();
        int online = 0;
        if (s != null) for (com.gummer.launcher.account.Friends.Friend f : s.friends) if (f.online) online++;
        toFriends.setText(online > 0 ? tr("friends.tabN", online) : tr("friends.tab"));
        toFriends.repaint();
        toMail.repaint();
    }

    /** Вікно свого акаунта (аватарка в «Спільноті», «Мій акаунт» на своїй сторінці). */
    static void openMine() {
        Runnable r = com.gummer.launcher.ui.UiHooks.openAccount;
        if (r != null) r.run();
    }

    @Override
    public void dispose() {
        com.gummer.launcher.account.Friends.removeListener(tabsListener);
        AccountCache.removeListener(cacheListener);
        com.gummer.launcher.account.PlayStats.removeListener(hoursListener);
        closed = true;
        super.dispose();
        if (open == this) open = null;
        changed();
    }
}
