/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher;

import com.skcraft.launcher.Launcher;

import com.skcraft.launcher.util.SharedLocale;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Random;

/**
 * Тло головного вікна: фон, скляна бічна панель (дизайн 1.35, замість borders.png), логотип і сплеш. Для вибраної збірки можуть бути власні фон і логотип:
 * {@code ui/frame/bg_<назва збірки>.jpg} і {@code ui/frame/logo_<назва збірки>.png} (назва з маніфесту, малими літерами, наприклад bg_staldayz.jpg).
 * Усі ванільні версії (група vanilla) беруть bg_vanilla.jpg і logo_vanilla.png (FlatLauncherFrame, з 1.32).
 * Немає файлу - малюється стандартний (bg.jpg / logo.png). Налаштування збірки - {@code ui/frame/frame_<назва збірки>.properties}:
 * зсуви background.x/y і logo.x/y у пікселях, background.from (фон іншого оформлення), wiki.url - куди веде кнопка "Вікі та FAQ" (дивись frame_staldayz.properties).
 * Зміна збірки - плавний перехід (старі фон і логотип розчиняються в нові за {@link #FADE_MS}).
 */
public class FlatBackgroundPanel extends JPanel {

    /** Зона логотипа (як у стандартного logo.png 724x180): логотип збірки вписується в неї без розтягування, по центру. */
    private static final int LOGO_X = 346, LOGO_Y = 5, LOGO_W = 724, LOGO_H = 180;
    /** Стандартний фон малюється з X = 100 (так підібрано під bg.jpg); фон збірки - по центру тієї ж видимої зони (центр = центр логотипа), по висоті - по центру панелі. */
    private static final int DEFAULT_BG_X = 100;
    private static final int VIEW_CENTER_X = LOGO_X + LOGO_W / 2;
    /** 17.11.2026: оформлення сторінки Modrinth (bg_modrinth.jpg, без лого збірки і написів); те саме ім'я в Класиці і Бібліотеці. */
    public static final String BROWSER_LOOK = "modrinth";
    /** 24.11.2026 (власник: «для сторінки CurseForge зміни бекграунд на якийсь з CurseForge»): bg_curseforge.jpg, теж без лого. */
    public static final String CURSE_LOOK = "curseforge";
    /**
     * 25.11.2026 (власник: «придумай на робочий стіл якийсь фон, там зараз модрінт»): bg_desktop.jpg, теж без лого. Темна
     * база, синє світіння праворуч угорі і жовте ліворуч унизу (кольори ГаммерКрафта), ледь видна крапкова сітка. Без
     * малюнка: контур плиток на фоні плутався зі справжніми плитками сторінки. Згенеровано PIL (2400x1260), скрипт у передачі.
     */
    public static final String DESKTOP_LOOK = "desktop";

    /** Сторінка Modrinth чи CurseForge: свій фон, без лого збірки і написів. */
    public static boolean isBrowserLook(String key) {
        return BROWSER_LOOK.equalsIgnoreCase(key) || CURSE_LOOK.equalsIgnoreCase(key) || DESKTOP_LOOK.equalsIgnoreCase(key);
    }
    /** Порожнє лого: сцена без логотипа (сторінка Modrinth). */
    static final Image NO_LOGO = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

    /**
     * 17.11.2026 (власник: «в повноекранному логотип з'їжджає вліво замість центру»): центр правої частини вікна.
     * У найменшому вікні це {@link #VIEW_CENTER_X} (708), ширше вікно зсуває центр на половину приросту (бічна панель
     * ліворуч не росте).
     */
    private int viewCenterX() {
        // центр правої частини: (ширина + бічна панель + 16) / 2, у найменшому вікні 708
        return Math.max(VIEW_CENTER_X, (getWidth() + sidebarW + 2 * VIEW_CENTER_X - 1180 - SIDEBAR_BASE_W) / 2);
    }
    /** Тривалість переходу між збірками. */
    private static final int FADE_MS = 240; // 28.11.2026 (власник: «спробуй зараз» коротший перехід): 450 -> 240
    /** Дизайн 1.35: ширина бічної панелі (скляна смуга над фоном замість суцільної borders.png). */
    private static final int SIDEBAR_BASE_W = 220;
    /**
     * 17.11.2026 (власник на знімку розгорнутого скла: збільшена бічна панель вилазила за матову підкладку 220 px, і
     * текст губився на яскравому фоні): ширина підкладки дорівнює ширині бічної панелі ({@link #setSidebarWidth}).
     */
    private int sidebarW = SIDEBAR_BASE_W;

    /**
     * 20.11.2026 (власник: «кнопки які хуй зна куди залізли»): у найменшому вікні довгий напис («Кріпер не пройде!»)
     * лягав на прапорці UA / EN і плашки акаунта. Тепер його правий край не заходить на цю панель.
     */
    private JComponent splashAvoid;

    public void setSplashAvoid(JComponent c) {
        splashAvoid = c;
        splashDrops.clear();
        repaint();
    }

    /** Лівий край панелі, на яку напис не заходить, якщо вона по висоті там, де напис; інакше ширина вікна. */
    private int splashRightLimit(double top, double bottom) {
        JComponent c = splashAvoid;
        if (c == null || !c.isShowing() || c.getWidth() <= 0) return getWidth();
        Rectangle b = com.gummer.launcher.look.Within.rect(c.getParent(), c.getBounds(), this);
        // сама панель прозора і на всю висоту зони лого: беремо межі її видимих дочірніх плашок
        Rectangle used = null;
        for (Component ch : c.getComponents()) {
            if (!ch.isVisible() || ch.getWidth() <= 0) continue;
            Rectangle cb = com.gummer.launcher.look.Within.rect(c, ch.getBounds(), this);
            used = used == null ? cb : used.union(cb);
        }
        if (used != null) b = used;
        if (bottom < b.y - 6 || top > b.y + b.height + 6) return getWidth();
        return Math.min(getWidth(), b.x);
    }

    public void setSidebarWidth(int width) {
        if (width == sidebarW) return;
        sidebarW = width;
        repaint();
    }
    /** Висота затемнення внизу (під кнопками). */
    private static final int BOTTOM_SHADE_H = 230;
    /** Нахил сплешу, як у Minecraft. */
    private static final double SPLASH_ANGLE = 20.0;
    /** Період «дихання» сплешу. */
    private static final long SPLASH_PERIOD_MS = 1600L;

    /** Що малюється для однієї збірки. Положення і розміри читаються з layout щокадру: редактор розкладки міняє його наживо. */
    private static final class Scene {
        final String key;
        final Image background;
        final boolean packBackground;
        final Image logo;
        final Properties layout;
        /** Розмита і затемнена смуга фону під бічною панеллю і для якого положення фону її пораховано. */
        BufferedImage glass;
        String glassFor;
        /** Фон, уже масштабований у фізичні пікселі (для скла); сам кеш спільний, look.DevicePixels. */
        BufferedImage bgDev;
        /** Скло смуги «Спільноти» (edgeGlass). */
        BufferedImage edge;
        String edgeFor;
        /** Для чого скло смуги вже рахується у фоні (glassAhead). */
        String edgeAsked;
        boolean logoAsked;

        Scene(String key, Image background, boolean packBackground, Image logo, Properties layout) {
            this.key = key;
            this.background = background;
            this.packBackground = packBackground;
            this.logo = logo;
            this.layout = layout;
        }

        /**
         * 22.12.2026: фон свій (InstanceArt), а не типу збірки: зсув у frame_forge, frame_neoforge і frame_vanilla підібрано
         * під їхні картинки, а свій фон він зсував теж, і той самий інтерфейс виглядав по-різному (на NeoForge на 174 px).
         */
        boolean customBackground;

        int bgDx() { return customBackground ? 0 : intOf(layout, "background.x"); }
        int bgDy() { return customBackground ? 0 : intOf(layout, "background.y"); }
        double bgScale() { return customBackground ? 1.0 : doubleOf(layout, "background.scale", 1.0); }
        int logoDx() { return intOf(layout, "logo.x"); }
        int logoDy() { return intOf(layout, "logo.y"); }
        double logoScale() { return doubleOf(layout, "logo.scale", 1.0); }

        /** 16.12.2026: логотип і фон з редактора інтерфейсу гравця (UiLayout.Look.scene): частки вікна і множники. */
        double[] user = com.gummer.launcher.prefs.UiLayout.plainScene();
        /** 16.12.2026: свій фон «Робочого столу» на все вікно: як лягає (FlatBackgroundPanel.fitRect), null: звичайний. */
        String fit;
        /** 16.12.2026: логотип свій (InstanceArt.logo, з редактора інтерфейсу), а не типу збірки. */
        boolean customLogo;

        double logoAngle() { return user.length > com.gummer.launcher.prefs.UiLayout.LOGO_ANGLE ? user[com.gummer.launcher.prefs.UiLayout.LOGO_ANGLE] : 0; }
        boolean logoHidden() { return user.length > com.gummer.launcher.prefs.UiLayout.LOGO_HIDDEN && user[com.gummer.launcher.prefs.UiLayout.LOGO_HIDDEN] >= 0.5; }

        String bgGeometry() {
            return bgDx() + "," + bgDy() + "," + bgScale() + "," + user[3] + "," + user[4] + "," + user[5];
        }

        boolean looksSame(Scene o) {
            return o != null && background == o.background && logo == o.logo && bgGeometry().equals(o.bgGeometry())
                    && logoDx() == o.logoDx() && logoDy() == o.logoDy() && logoScale() == o.logoScale()
                    && java.util.Arrays.equals(user, o.user) && java.util.Objects.equals(fit, o.fit);
        }
    }

    /**
     * 16.12.2026: де лежить картинка iw x ih у прямокутнику a: fill (заповнити, обрізається по центру), fit (вписати
     * цілою), stretch (розтягнути без пропорцій), center (як є, по центру). Спільне для столу і обох виглядів.
     */
    public static Rectangle fitRect(String fit, int iw, int ih, Rectangle a) {
        if (iw <= 0 || ih <= 0 || "stretch".equals(fit)) return new Rectangle(a);
        double k = "fit".equals(fit) ? Math.min(a.width / (double) iw, a.height / (double) ih)
                : "center".equals(fit) ? 1.0 : Math.max(a.width / (double) iw, a.height / (double) ih);
        int w = (int) Math.ceil(iw * k), h = (int) Math.ceil(ih * k);
        return new Rectangle(a.x + (a.width - w) / 2, a.y + (a.height - h) / 2, w, h);
    }

    /** Як лягає фон «Робочого столу» на все вікно (наступна сцена showDesktop). */
    private String nextFit;

    /**
     * 16.12.2026: «Робочий стіл». bg не null: свій фон столу на все вікно (під склом бокового меню і кнопками внизу),
     * fit як він лягає; null: звичайний фон столу.
     */
    public void showDesktop(Image bg, String fit, boolean animate) {
        nextFit = bg != null ? fit : null;
        try {
            showPack(DESKTOP_LOOK, animate, bg);
        } finally {
            nextFit = null;
        }
    }

    private final Image defaultBackground;
    private final Image defaultLogo;

    private Scene current;
    private Scene previous;
    private float fade = 1.0F;
    private long fadeStart;
    private final Timer fadeTimer;

    // 19.12.2026 (гаммер: «плавність як на айфоні»): кадри переходу з окремого потоку (look.Pacer), а не з таймера
    // Swing, який на Windows тикає раз на ~15,6 мс з пропусками (~55 fps на переході)
    private boolean fadeStep() {
        if (fadeNew) {
            if (!kicked) {
                // якісний фон під розмір вікна, якщо його ще немає, рахується у фоні 20-40 мс: перехід починається з ним,
                // інакше посеред руху чіткий фон заміняв би тимчасовий і картинки знімались би двічі
                kicked = true;
                Graphics2D k = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
                if (getGraphicsConfiguration() != null) k.setTransform(getGraphicsConfiguration().getDefaultTransform());
                paintBackground(k, current, 1.0F);
                k.dispose();
            }
            // 23.12.2026: і розмите скло (меню та смуга праворуч). Знімок «як буде» робиться з previous = null, тож захист у
            // paintGlass його не бачив, і скло нового фону рахувалось у потоці інтерфейсу: ривок 60-130 мс на кожній збірці
            if ((com.gummer.launcher.look.DevicePixels.waiting(this) || !glassAhead(current)) && System.currentTimeMillis() - fadeStart < 400) {
                com.gummer.launcher.look.Pacer.same();
                return true;
            }
            kicked = false;
            // 19.12.2026: вікно «як було» і «як буде» знімається перед першим кадром (тут уже вибрано збірку і оновлено
            // кнопки), і лише тоді починається відлік часу
            fadeNew = false;
            final Scene was = previous;
            final float[] now = {0.0F}; // знімок може повторитись посеред переходу: частку повернути, яка була
            stills.begin(() -> {
                now[0] = fade;
                previous = was;
                fade = 0.0F;
            }, () -> {
                previous = null;
                fade = 1.0F;
            }, () -> {
                previous = was;
                fade = now[0];
            }, true);
            if (splashBounds != null) stills.live(splashBounds);
            fadeStart = System.currentTimeMillis();
        }
        fade = Math.min(1.0F, (System.currentTimeMillis() - fadeStart) / (float) FADE_MS);
        if (fade >= 1.0F) {
            previous = null;
            stills.end();
            return false;
        }
        stills.alpha(fade * fade * (3 - 2 * fade));
        if (stills.on() && edge != null && edge.isShowing()) {
            // смуга праворуч у тому самому кадрі: окреме repaint() зачіпало край панелі чатів і скидало її картинку
            com.gummer.launcher.look.Stills.frame(() -> edge.paintImmediately(0, 0, edge.getWidth(), edge.getHeight()));
        }
        return true;
    }

    /** Перехід щойно почато, картинок ще немає. */
    private boolean fadeNew, kicked;

    /** 19.12.2026: сторінка вікна зараз зміниться: тримати на екрані знімок, зроблений до змін (look.Stills.freeze). */
    public void freezePage() {
        stills.freeze();
    }

    /** Сторінка змінилась. Якщо фон лишився той самий (перехід не почато), перетекти саму сторінку. */
    public void startPage() {
        if (!stills.frozen() || fadeNew) return;
        fadeNew = true;
        kicked = false;
        fade = 0.0F;
        fadeStart = System.currentTimeMillis();
        com.gummer.launcher.look.Pacer.start("glass-bg", this, this::fadeStep);
    }

    /** 19.12.2026: у кадрах переходу і під рухом панелі чатів фон з усім на ньому малюється з готових картинок (look.Stills). */
    private final com.gummer.launcher.look.Stills stills = new com.gummer.launcher.look.Stills(this, g -> super.paint(g));

    @Override
    public void paint(Graphics g) {
        if (stills == null || !stills.paint(g)) super.paint(g);
    }

    private Properties currentLayout = new Properties();

    /** Сплеш біля логотипа (як жовтий напис у меню Minecraft): написи групи і поточний. */
    private String[] splashes = new String[0];
    private int splashIndex = -1;
    /** 18.12.2026: з якого тексту мови взято {@link #splashes} (той самий: напис не міняється). */
    private String splashSource;
    private final Random random = new Random();
    private final Timer splashTimer;
    private final long splashStart = System.currentTimeMillis();
    /** Де сплеш намальовано востаннє (для перемальовки і кліку). */
    private Rectangle splashBounds;
    /** 23.12.2026: видимість напису 0..1. Край висунутої панелі спільноти різав його навпіл, тепер він під нею згасає. */
    private float splashShow = 1.0F;

    /** Крок напису; true, якщо його треба перемалювати. */
    private boolean splashStep() {
        boolean lite = com.gummer.launcher.look.LookTheme.LITE;
        float to = splashBounds.x + splashBounds.width > com.gummer.launcher.dialog.CommunityDock.coverLeft(this) ? 0.0F : 1.0F;
        if (splashShow == to) return to > 0 && !lite; // стоїть на місці: лише пульсація
        splashShow = lite ? to : to > splashShow ? Math.min(to, splashShow + 0.2F) : Math.max(to, splashShow - 0.34F);
        return true;
    }
    private final Rectangle logoBounds = new Rectangle(LOGO_X, LOGO_Y, LOGO_W, LOGO_H);
    private Image logoImage;
    /** 16.12.2026: малює свої картинки гравця (look.UiPlace.paintDecor), null: немає редактора інтерфейсу. */
    private java.util.function.BiConsumer<Graphics2D, Component> decorPainter;

    public void setDecorPainter(java.util.function.BiConsumer<Graphics2D, Component> p) {
        decorPainter = p;
        repaint();
    }
    /** Непрозора частина кожного логотипа (частка 0..1 від картинки): у PNG бувають порожні поля. */
    private final Map<Image, double[]> logoOpaque = new HashMap<>();

    /** Вже перевірені файли: шлях -> зображення (null - файлу нема). */
    private final Map<String, Properties> layouts = new HashMap<>();

    public FlatBackgroundPanel() {
        // 18.11.2026: зі спільного кешу трьох виглядів (раніше свій примірник у кожному вікні, тож кеш масштабованих
        // фонів після перемикання вигляду не знаходив готового)
        defaultBackground = cached("ui/frame/bg.jpg");
        defaultLogo = cached(com.gummer.launcher.look.FrameImages.logoPath()); // 22.11.2026: англійською своє лого
        current = new Scene("default", defaultBackground, false, defaultLogo, new Properties());

        fadeTimer = new Timer(16, e -> {
            if (!fadeStep()) ((Timer) e.getSource()).stop();
            repaint();
        });

        // пульсація сплешу: перемальовується лише його ділянка, 30 кадрів на секунду (до 16.11.2026 було 60, а розмах
        // лише 5%, різниці на око немає); у згорнутому вікні стоїть
        splashTimer = new Timer(33, e -> {
            // paintImmediately, а не repaint: інакше менеджер перемальовки зливає ділянку напису з ділянкою сяйва кнопки
            // в один великий прямокутник, і разом з ними щоразу перемальовувався список збірок
            if (splashBounds != null && isShowing() && !com.gummer.launcher.look.Scrolling.elsewhere(this) && !com.gummer.launcher.look.DevicePixels.iconified(this) && splashStep()) paintImmediately(splashBounds);
        });
        // клік по сплешу: наступний напис
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (splashBounds != null && splashShow > 0 && splashBounds.contains(e.getPoint()) && splashes.length > 1 && customSplash() == null) {
                    splashIndex = (splashIndex + 1) % splashes.length;
                    repaint(splashBounds);
                }
            }
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        splashTimer.start(); // спрощений режим: сплеш без пульсації (splashStep)
        if (!prewarmHooked) {
            prewarmHooked = true;
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    schedulePrewarm();
                }
            });
        }
        schedulePrewarm();
    }

    private boolean prewarmHooked;
    private Timer prewarmTimer;
    /** Збірки з власним фоном (look.FrameImages), Modrinth і без оформлення (GummerCraft, свої збірки). */
    private static final String[] PREWARM_KEYS = {"staldayz", "vanilla", "fabric", "quilt", "forge", "neoforge", "modrinth", "curseforge", "desktop", "default"};

    /**
     * 18.11.2026 (власник: «лаунчер включився на модрінті, я клацнув на сталдейз - затуп пів секунди перш ніж
     * бекграунд підвантажило»). Сторож EdtWatch показав: перший показ кожного фону масштабував його під вікно
     * (DevicePixels.resize) і розмивав скло (scaleBlur) прямо в потоці інтерфейсу, у малому вікні ~80 мс, у
     * розгорнутому на великому екрані в рази більше. Тепер через 1 с після показу чи зміни розміру вікна це робиться
     * наперед у фоновому потоці для всіх збірок з оформленням; клік бере готове з кешу.
     */
    private void schedulePrewarm() {
        if (prewarmTimer == null) {
            prewarmTimer = new Timer(1000, e -> prewarmScenes());
            prewarmTimer.setRepeats(false);
        }
        prewarmTimer.restart();
    }

    private void prewarmScenes() {
        if (!isShowing() || getWidth() <= 0 || getHeight() <= 0) return;
        GraphicsConfiguration gc = getGraphicsConfiguration();
        AffineTransform dt = gc != null ? gc.getDefaultTransform() : new AffineTransform();
        final double ds = dt.getScaleX() == dt.getScaleY() && dt.getShearX() == 0 && dt.getShearY() == 0 ? dt.getScaleX() : 1.0;
        final int w = getWidth(), h = getHeight(), side = sidebarW;
        // розкладки (HashMap) беремо тут, картинки читаються і рахуються у фоновому потоці
        final java.util.List<Object[]> layouts = new java.util.ArrayList<Object[]>();
        for (String key : PREWARM_KEYS) layouts.add(new Object[]{key, layout(key)});
        Thread t = new Thread(() -> {
            for (Object[] kl : layouts) {
                String key = (String) kl[0];
                Properties layout = (Properties) kl[1];
                try {
                    // 28.11.2026: і логотип збірки під розмір екрана (перший показ кожного масштабувався в потоці
                    // інтерфейсу, проба перемикання: ~40 мс за прохід)
                    Image lg = "default".equals(key) ? null : cached("ui/frame/logo_" + key + ".png");
                    if (lg == null) lg = defaultLogo;
                    if (!isBrowserLook(key) && lg != null && lg.getWidth(null) > 0 && lg.getHeight(null) > 0) {
                        Scene ls = new Scene(key, defaultBackground, false, lg, layout);
                        double sc = Math.min((double) LOGO_W / lg.getWidth(null), (double) LOGO_H / lg.getHeight(null)) * ls.logoScale();
                        com.gummer.launcher.look.DevicePixels.cached(lg, com.gummer.launcher.look.DevicePixels.px(Math.round(lg.getWidth(null) * sc), ds),
                                com.gummer.launcher.look.DevicePixels.px(Math.round(lg.getHeight(null) * sc), ds), true);
                    }
                    Image bg = "default".equals(key) ? null : cached("ui/frame/bg_" + key + ".jpg");
                    String from = layout.getProperty("background.from");
                    if (bg == null && from != null && from.matches("[a-z0-9_.-]+")) bg = cached("ui/frame/bg_" + from + ".jpg");
                    Scene sc = new Scene(key, bg != null ? bg : defaultBackground, bg != null, null, layout);
                    if (sc.background == null || sc.background.getWidth(null) <= 0) continue;
                    Rectangle r = backgroundRect(sc, sc.background);
                    final java.util.List<Object> gkey = java.util.Arrays.<Object>asList(sc.background, sc.bgGeometry() + "," + w + "x" + h + "," + side + themeStamp());
                    BufferedImage dev = com.gummer.launcher.look.DevicePixels.cached(sc.background,
                            com.gummer.launcher.look.DevicePixels.px(r.width, ds), com.gummer.launcher.look.DevicePixels.px(r.height, ds), false);
                    final BufferedImage glass = makeGlass(sc.background, dev, r, side, h);
                    SwingUtilities.invokeLater(() -> {
                        if (!glassCache.containsKey(gkey)) glassCache.put(gkey, glass);
                    });
                } catch (RuntimeException | OutOfMemoryError ignored) {
                    // не вийшло: порахується при першому показі, як раніше
                }
            }
        }, "Background prewarm");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    @Override
    public void removeNotify() {
        splashTimer.stop();
        super.removeNotify();
    }

    /** Написи групи з мови (look.splash.&lt;група&gt;, через |), випадковий перший. */
    private void pickSplashes(String look) {
        String group = PackLook.groupOf(look);
        String text = SharedLocale.tr("look.splash." + group);
        if (text == null || text.startsWith("${")) text = SharedLocale.tr("look.splash.main");
        if (text == null || text.startsWith("${")) {
            splashes = new String[0];
            splashIndex = -1;
            return;
        }
        // 18.12.2026 (тест 1.46, гаммер: «коли є порожня папка, і я на неї клацаю, в збірці, котра зараз обрана, міняється
        // пульсуючий текст»): фон перемальовується і без зміни збірки (клік по порожній папці, зміна папок), а напис щоразу
        // обирався наново. Той самий набір написів: напис лишається, новий лише з новим набором (інший тип збірки)
        if (text.equals(splashSource) && splashes.length > 0) return;
        splashSource = text;
        java.util.List<String> list = new java.util.ArrayList<>();
        for (String part : text.split("\\|")) {
            if (!part.trim().isEmpty()) list.add(part.trim());
        }
        splashes = list.toArray(new String[0]);
        splashIndex = splashes.length == 0 ? -1 : random.nextInt(splashes.length);
    }

    private static Image read(String path) {
        try {
            return ImageIO.read(Objects.requireNonNull(Launcher.class.getResourceAsStream(path)));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Показати фон і логотип вибраної збірки (або стандартні, якщо своїх нема чи збірку не вибрано) з плавним переходом. */
    public void showPack(String packName) {
        showPack(packName, true);
    }

    /** @param animate false - одразу, без переходу (старт лаунчера) */
    public void showPack(String packName, boolean animate) {
        showPack(packName, animate, null);
    }

    /** 17.11.2026: customBackground - свій фон копії збірки (InstanceArt), замість фону типу збірки; null - звичайний. */
    public void showPack(String packName, boolean animate, Image customBackground) {
        showPack(packName, animate, customBackground, null);
    }

    /** 16.12.2026: user - логотип і фон з редактора інтерфейсу для цієї збірки (UiLayout.Look.scene), null - звичайні. */
    public void showPack(String packName, boolean animate, Image customBackground, double[] user) {
        showPack(packName, animate, customBackground, user, null);
    }

    /** 16.12.2026: customLogo - свій логотип збірки (InstanceArt.logo) замість логотипа її типу; null - звичайний. */
    public void showPack(String packName, boolean animate, Image customBackground, double[] user, Image customLogo) {
        Image background = null;
        Image logo = null;
        String key = packName != null ? packName.toLowerCase(Locale.ROOT) : "default";
        if (!key.matches("[a-z0-9_.-]+")) key = "default";
        Properties layout = layout(key);
        if (packName != null) {
            if (key.matches("[a-z0-9_.-]+")) {
                background = cached("ui/frame/bg_" + key + ".jpg");
                logo = cached("ui/frame/logo_" + key + ".png");
                // 1.33: background.from=<інший пак> - фон іншого оформлення (NeoForge поки бере фон Vanilla)
                String from = layout.getProperty("background.from");
                if (background == null && from != null && from.matches("[a-z0-9_.-]+")) {
                    background = cached("ui/frame/bg_" + from + ".jpg");
                }
            }
        }
        if (customBackground != null) background = customBackground;
        currentLayout = layout;
        boolean browser = isBrowserLook(key);
        String[] said = splashes;
        pickSplashes(packName);
        if (browser) {
            splashes = new String[0];
            splashIndex = -1;
        }
        Scene next = new Scene(key, background != null ? background : defaultBackground, background != null,
                browser ? NO_LOGO : customLogo != null ? customLogo : logo != null ? logo : defaultLogo, layout);
        next.customLogo = !browser && customLogo != null;
        next.customBackground = customBackground != null && !DESKTOP_LOOK.equals(key);
        if (user != null && user.length >= 6 && !browser) next.user = com.gummer.launcher.prefs.UiLayout.fullScene(user);
        next.fit = DESKTOP_LOOK.equals(key) ? nextFit : null;
        if (next.looksSame(current)) {
            // 24.12.2026 (перевірка зайвих перемальовувань): кожна літера в пошуку збірок знову показує ту саму збірку, і
            // тут щоразу малювалось усе вікно. Той самий вигляд: новий міг стати лише напис
            if (!java.util.Arrays.equals(said, splashes)) repaint();
            return;
        }

        if (!animate || com.gummer.launcher.look.LookTheme.LITE) {
            fadeTimer.stop();
            com.gummer.launcher.look.Pacer.stop(this);
            stills.end();
            previous = null;
            current = next;
            fade = 1.0F;
            repaint();
            SwingUtilities.invokeLater(() -> com.gummer.launcher.look.Backdrop.ownerChanged(this)); // скло «Керування»
            return;
        }
        stills.next();
        previous = current;
        current = next;
        // 17.12.2026 (гаммер: під склом «перемальовується з затримкою»): скло «Керування» знімається одразу з кінцевим
        // фоном (на мить без переходу) і перетікає разом з головним вікном, а не після переходу
        fade = 1.0F;
        Scene was = previous;
        previous = null;
        com.gummer.launcher.look.Backdrop.ownerChanged(this);
        previous = was;
        fade = 0.0F;
        fadeStart = System.currentTimeMillis();
        fadeNew = true;
        kicked = false;
        com.gummer.launcher.look.Pacer.start("glass-bg", this, this::fadeStep);
        repaint();
    }

    /**
     * 23.12.2026: фон збірки, яку ось-ось виберуть (look.PackAhead), під розмір вікна наперед, у фоні: клік бере готовий.
     */
    public void ahead(Image background, double[] user) {
        if (background == null || background.getWidth(null) <= 0 || !isShowing() || getWidth() <= 0 || getGraphicsConfiguration() == null) return;
        Scene s = new Scene("default", background, true, null, new Properties());
        s.customBackground = true;
        if (user != null && user.length >= 6) s.user = com.gummer.launcher.prefs.UiLayout.fullScene(user);
        Rectangle r = backgroundRect(s, background);
        double ds = getGraphicsConfiguration().getDefaultTransform().getScaleX();
        com.gummer.launcher.look.DevicePixels.prewarm(background, com.gummer.launcher.look.DevicePixels.px(r.width, ds),
                com.gummer.launcher.look.DevicePixels.px(r.height, ds), false);
    }

    /** Налаштування вибраної збірки з frame_&lt;назва&gt;.properties (наприклад "wiki.url"), або null. Для адрес приймаються лише http(s). */
    public String packSetting(String name) {
        String value = currentLayout.getProperty(name);
        if (value == null || value.trim().isEmpty()) return null;
        value = value.trim();
        if (name.endsWith(".url") && !(value.startsWith("https://") || value.startsWith("http://"))) return null;
        return value;
    }

    /** 16.11.2026: спільний кеш трьох виглядів, розпакований наперед у фоні (look.FrameImages). */
    private Image cached(String path) {
        com.gummer.launcher.look.FrameImages.warmUp();
        return com.gummer.launcher.look.FrameImages.get(path);
    }

    private Properties layout(String key) {
        return layouts.computeIfAbsent(key, k -> {
            Properties props = new Properties();
            try (InputStream in = com.gummer.launcher.look.FrameImages.layoutStream(k)) {
                if (in != null) props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            } catch (IOException e) {
                props.clear();
            }
            // правки з редактора розкладки (код ↑↑↓↓←→←→BA) поверх вшитих
            java.io.File own = editFile(k);
            if (own != null && own.isFile()) {
                try (InputStream in = new java.io.FileInputStream(own)) {
                    Properties edits = new Properties();
                    edits.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                    props.putAll(edits);
                } catch (IOException e) {
                    // зіпсований файл правок: лишаємо вшите
                }
            }
            return props;
        });
    }

    // ------------------------------------------------------------------ редактор розкладки (дизайн 1.35)

    /** Ключі, які міняє редактор (лише їх пишемо у файл правок). */
    static final String[] EDIT_KEYS = {"background.x", "background.y", "background.scale", "logo.x", "logo.y", "logo.scale",
            "splash.dx", "splash.dy", "splash.size", "splash.angle", "splash.manual"};

    private java.io.File editDir;

    /** Тека правок редактора (&lt;--dir&gt;/launcher/frame-edit). */
    public void setEditDir(java.io.File dir) {
        this.editDir = dir;
        layouts.clear();
    }

    private java.io.File editFile(String key) {
        return editDir == null ? null : new java.io.File(editDir, "frame_" + key + ".properties");
    }

    public String editKey() {
        return current.key;
    }

    /** Видима частина логотипа (без прозорих полів PNG): за неї хапає і її обводить редактор. */
    public Rectangle editLogoBounds() {
        return visibleLogoBounds();
    }

    public Rectangle editSplashBounds() {
        return splashBounds != null ? new Rectangle(splashBounds) : null;
    }

    public Rectangle editBackgroundBounds() {
        return current.background != null ? backgroundRect(current, current.background) : null;
    }

    private void putNumber(String name, double v) {
        current.layout.setProperty(name, Math.abs(v - Math.rint(v)) < 1e-9 ? String.valueOf((long) Math.rint(v))
                : String.format(Locale.ROOT, "%.3f", v));
    }

    /** Зсунути об'єкт ("logo", "splash", "background") на dx, dy пікселів. */
    public void editMove(String what, int dx, int dy) {
        Properties l = current.layout;
        if ("logo".equals(what)) {
            putNumber("logo.x", intOf(l, "logo.x") + dx);
            putNumber("logo.y", intOf(l, "logo.y") + dy);
        } else if ("splash".equals(what)) {
            putNumber("splash.dx", intOf(l, "splash.dx") + dx);
            putNumber("splash.dy", intOf(l, "splash.dy") + dy);
            l.setProperty("splash.manual", "true");
        } else if ("background".equals(what) && current.background != null) {
            Rectangle before = backgroundRect(current, current.background);
            putNumber("background.x", intOf(l, "background.x") + dx);
            putNumber("background.y", intOf(l, "background.y") + dy);
            normalizeBackground(before, dx, dy);
        }
        splashDrops.clear();
        repaint();
    }

    /** Фон упирається в край (має закривати все вікно): не накопичувати зсув, який нічого не міняє. */
    private void normalizeBackground(Rectangle before, int dx, int dy) {
        Rectangle after = backgroundRect(current, current.background);
        Properties l = current.layout;
        if (after.x - before.x != dx) putNumber("background.x", intOf(l, "background.x") - (dx - (after.x - before.x)));
        if (after.y - before.y != dy) putNumber("background.y", intOf(l, "background.y") - (dy - (after.y - before.y)));
    }

    /** Змінити розмір об'єкта у factor разів (коліщатко). */
    public void editScale(String what, double factor) {
        Properties l = current.layout;
        String name = "logo".equals(what) ? "logo.scale" : "splash".equals(what) ? "splash.size" : "background.scale";
        double v = doubleOf(l, name, 1.0) * factor;
        v = Math.max("background".equals(what) ? 1.0 : 0.2, Math.min(4.0, v));
        putNumber(name, v);
        if ("splash".equals(what)) l.setProperty("splash.manual", "true");
        if ("background".equals(what) && current.background != null) {
            Rectangle r = backgroundRect(current, current.background);
            normalizeBackground(r, 0, 0);
        }
        splashDrops.clear();
        repaint();
    }

    /** Повернути сплеш на deg градусів. */
    public void editRotate(double deg) {
        Properties l = current.layout;
        putNumber("splash.angle", Math.max(-60, Math.min(60, doubleOf(l, "splash.angle", SPLASH_ANGLE) + deg)));
        l.setProperty("splash.manual", "true");
        splashDrops.clear();
        repaint();
    }

    /** Зберегти правки вибраної збірки у файл (лише ключі редактора). */
    public void editSave() throws IOException {
        java.io.File f = editFile(current.key);
        if (f == null) return;
        Properties out = new Properties();
        for (String k : EDIT_KEYS) {
            String v = current.layout.getProperty(k);
            if (v != null) out.setProperty(k, v);
        }
        f.getParentFile().mkdirs();
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f), StandardCharsets.UTF_8)) {
            out.store(w, "GummerCraft launcher: layout edits for " + current.key);
        }
    }

    /** Скинути правки вибраної збірки: стерти файл і перечитати вшите. */
    public void editReset() {
        java.io.File f = editFile(current.key);
        if (f != null && f.isFile() && !f.delete()) f.deleteOnExit();
        String key = current.key;
        layouts.remove(key);
        Properties fresh = layout(key);
        current.layout.clear();
        current.layout.putAll(fresh);
        layouts.put(key, current.layout);
        splashDrops.clear();
        repaint();
    }

    // ------------------------------------------------------------------ 16.12.2026: редактор інтерфейсу гравця (look.UiPlace)

    /** Логотип і фон збірки, яку видно, для редактора інтерфейсу гравця. */
    public com.gummer.launcher.look.UiPlace.Scenery scenery() {
        return new com.gummer.launcher.look.UiPlace.Scenery() {
            @Override
            public Rectangle logoBounds(Component in) {
                if (current.logo == null || current.logo == NO_LOGO || logoBounds.isEmpty() || current.logoHidden()) return null;
                Rectangle v = com.gummer.launcher.look.UiPlace.turned(visibleLogoBounds(), current.logoAngle(), logoBounds.getCenterX(), logoBounds.getCenterY());
                return com.gummer.launcher.look.Within.rect(FlatBackgroundPanel.this, v, in);
            }

            @Override
            public void moveLogo(int dx, int dy) {
                double[] u = current.user;
                u[0] = clampD(u[0] + dx / (double) Math.max(1, getWidth()), -1, 1);
                u[1] = clampD(u[1] + dy / (double) Math.max(1, getHeight()), -1, 1);
                splashDrops.clear();
                repaint();
            }

            @Override
            public void scaleLogo(double factor) {
                double[] u = current.user;
                u[2] = clampD(u[2] * factor, com.gummer.launcher.prefs.UiLayout.LOGO_MIN, com.gummer.launcher.prefs.UiLayout.LOGO_MAX);
                splashDrops.clear();
                repaint();
            }

            @Override
            public void moveBackground(int dx, int dy) {
                if (current.background == null) return;
                double[] u = current.user;
                Rectangle before = backgroundRect(current, current.background);
                int pw = Math.max(1, getWidth()), ph = Math.max(1, getHeight());
                u[3] = clampD(u[3] + dx / (double) pw, -1, 1);
                u[4] = clampD(u[4] + dy / (double) ph, -1, 1);
                // фон упирається в край: не копити зсув, який нічого не міняє
                Rectangle after = backgroundRect(current, current.background);
                if (after.x - before.x != dx) u[3] -= (dx - (after.x - before.x)) / (double) pw;
                if (after.y - before.y != dy) u[4] -= (dy - (after.y - before.y)) / (double) ph;
                repaint();
            }

            @Override
            public void scaleBackground(double factor) {
                double[] u = current.user;
                u[5] = clampD(u[5] * factor, 1.0, com.gummer.launcher.prefs.UiLayout.BG_MAX);
                if (current.background != null) moveBackground(0, 0);
                repaint();
            }

            @Override
            public double[] values() {
                return current.user.clone();
            }

            @Override
            public void setValues(double[] v) {
                current.user = v != null && v.length >= 6 ? com.gummer.launcher.prefs.UiLayout.fullScene(v) : com.gummer.launcher.prefs.UiLayout.plainScene();
                splashDrops.clear();
                repaint();
            }

            @Override
            public boolean hasSplash() {
                return true;
            }

            @Override
            public Rectangle splashBounds(Component in) {
                Rectangle b = FlatBackgroundPanel.this.splashBounds;
                return b == null || b.isEmpty() ? null : com.gummer.launcher.look.Within.rect(FlatBackgroundPanel.this, b, in);
            }
        };
    }

    private static double clampD(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Значення вибраної збірки текстом (для «Копіювати»). */
    public String editExport() {
        StringBuilder sb = new StringBuilder("# frame_" + current.key + ".properties\n");
        for (String k : EDIT_KEYS) {
            String v = current.layout.getProperty(k);
            if (v != null) sb.append(k).append('=').append(v).append('\n');
        }
        return sb.toString();
    }

    public String editSummary() {
        Properties l = current.layout;
        return String.format(Locale.ROOT, "%s   лого %d,%d x%.2f   фон %d,%d x%.2f   напис %d,%d x%.2f %.0f°",
                current.key, intOf(l, "logo.x"), intOf(l, "logo.y"), doubleOf(l, "logo.scale", 1.0),
                intOf(l, "background.x"), intOf(l, "background.y"), doubleOf(l, "background.scale", 1.0),
                intOf(l, "splash.dx"), intOf(l, "splash.dy"), doubleOf(l, "splash.size", 1.0),
                doubleOf(l, "splash.angle", SPLASH_ANGLE));
    }

    private static int intOf(Properties props, String name) {
        try {
            return Integer.parseInt(props.getProperty(name, "0").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            // перехід: м'яка крива (smoothstep), фон новий поверх старого, логотипи перетікають
            float e = previous != null ? fade * fade * (3 - 2 * fade) : 1.0F;
            // 16.12.2026 ~20:00: свій колір і непрозорість меню з редактора інтерфейсу; 0 %: ні скла, ні кольору
            Color sideTint = com.gummer.launcher.look.UiPlace.chromeNow(true, new Color(0, 0, 0, 0));
            // знімок «як було» (частка 0) це сама попередня збірка
            Scene whole = previous == null ? current : fade <= 0 ? previous : null;
            if (whole == null || !paintGround(g2, whole, sideTint)) {
                if (previous != null) paintBackground(g2, previous, 1.0F);
                paintBackground(g2, current, e);

                g2.setComposite(AlphaComposite.SrcOver);
                paintShades(g2, getWidth(), getHeight(), sidebarW, barColor());

                // скляна бічна панель: розмитий фон під нею, теж з переходом
                if (sideTint == null || sideTint.getAlpha() > 0) {
                    if (previous != null) paintGlass(g2, previous, 1.0F);
                    paintGlass(g2, current, e);
                }
                g2.setComposite(AlphaComposite.SrcOver);
                paintSidebarEdge(g2, sideTint, sidebarW, getHeight());
            }

            // логотипи: старий згасає швидше, новий проявляється з ледь помітним наближенням (без «провалу» посередині)
            if (previous != null) paintLogo(g2, previous, (float) Math.pow(1.0F - e, 1.6), 1.0);
            paintLogo(g2, current, previous != null ? (float) Math.pow(e, 0.7) : 1.0F, previous != null ? 0.96 + 0.04 * e : 1.0);

            paintSplash(g2, e);
            // 16.12.2026: свої картинки гравця з редактора інтерфейсу, над фоном і логотипом, під усіма кнопками
            if (decorPainter != null) {
                g2.setComposite(AlphaComposite.SrcOver);
                decorPainter.accept(g2, this);
            }
            edgeRepaint();
        } finally {
            g2.dispose();
        }
    }

    /**
     * Дочірні компоненти (кнопки-картинки з піксельним шрифтом, іконки збірок, голова скіна) при масштабі Windows 125%, 150%
     * малюються без розмиття: найближчий піксель замість білінійного розтягування (16.11.2026, «шрифт наче з малим
     * розширенням»). Хінт успадковується всіма нащадками; фон, скло і логотип самі ставлять білінійне у paintComponent.
     */
    @Override
    protected void paintChildren(Graphics g) {
        if (g instanceof Graphics2D) {
            ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        }
        super.paintChildren(g);
    }

    /** Де і якого розміру малюється фон сцени (той самий розрахунок для фону, скла і редактора). */
    private Rectangle backgroundRect(Scene scene, Image image) {
        int iw = image.getWidth(null), ih = image.getHeight(null);
        int pw = Math.max(1, getWidth()), ph = Math.max(1, getHeight());
        if (scene.fit != null) return fitRect(scene.fit, iw, ih, new Rectangle(0, 0, pw, ph)); // свій фон столу
        // фон завжди закриває все вікно: масштаб не менший, ніж для цього треба
        double cover = Math.max((double) pw / iw, (double) ph / ih);
        double sc = Math.max(cover, scene.bgScale()) * scene.user[5];
        int w = (int) Math.ceil(iw * sc), h = (int) Math.ceil(ih * sc);
        int ux = (int) Math.round(scene.user[3] * pw), uy = (int) Math.round(scene.user[4] * ph); // 16.12.2026: зсув гравця
        int x, y;
        if (scene.packBackground) {
            // по центру правої частини, але без порожніх смуг з боків
            x = Math.min(0, Math.max(pw - w, viewCenterX() - w / 2 + scene.bgDx() + ux));
            y = (ph - h) / 2 + scene.bgDy() + uy;
        } else {
            x = DEFAULT_BG_X - SIDEBAR_BASE_W / 2 + scene.bgDx() + ux;
            y = scene.bgDy() + uy;
        }
        x = Math.max(pw - w, Math.min(0, x));
        y = Math.max(ph - h, Math.min(0, y));
        return new Rectangle(x, y, w, h);
    }

    private void paintBackground(Graphics2D g2, Scene scene, float alpha) {
        Image image = scene.background;
        if (image == null || alpha <= 0.0F) return;
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
        Rectangle r = backgroundRect(scene, image);
        if (scene.fit != null && !r.contains(new Rectangle(0, 0, getWidth(), getHeight()))) {
            g2.setColor(new Color(12, 13, 16)); // «Вписати», «По центру»: поля темні
            g2.fillRect(0, 0, getWidth(), getHeight());
        }
        // 16.11.2026: масштабується один раз під розмір вікна, кадр (напис, сяйво кнопки, перехід) лише копіює пікселі
        double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
        scene.bgDev = com.gummer.launcher.look.DevicePixels.cachedQuick(image, com.gummer.launcher.look.DevicePixels.px(r.width, ds), com.gummer.launcher.look.DevicePixels.px(r.height, ds), false, com.gummer.launcher.look.DevicePixels.target(this, ds));
        com.gummer.launcher.look.DevicePixels.draw(g2, scene.bgDev, r.x, r.y, r.width, r.height);
    }

    /** Фон, затемнення і скло меню без переходу: одна готова картинка (look.Ground). */
    private final com.gummer.launcher.look.Ground ground = new com.gummer.launcher.look.Ground();

    /** false: картинки ще немає (перші кадри нового розміру), шари малюються наживо. */
    private boolean paintGround(Graphics2D g2, Scene s, Color sideTint) {
        if (s.background == null || s.bgDev == null) return false;
        return ground.draw(g2, this, new Rectangle(0, 0, getWidth(), getHeight()), groundKey(s, sideTint), groundLayers(s, sideTint, com.gummer.launcher.look.DevicePixels.scale(g2)));
    }

    private java.util.List<Object> groundKey(Scene s, Color sideTint) {
        return java.util.Arrays.<Object>asList(s.background, backgroundRect(s, s.background), sidebarW, sideTint, barColor(), themeStamp());
    }

    private java.util.function.Supplier<java.util.function.Consumer<Graphics2D>> groundLayers(final Scene s, final Color sideTint, final double ds) {
        return () -> {
            final Color bar = barColor();
            final int w = getWidth(), h = getHeight(), side = sidebarW;
            final Rectangle r = backgroundRect(s, s.background);
            int dw = com.gummer.launcher.look.DevicePixels.px(r.width, ds), dh = com.gummer.launcher.look.DevicePixels.px(r.height, ds);
            final BufferedImage dev = com.gummer.launcher.look.DevicePixels.cachedQuick(s.background, dw, dh, false, com.gummer.launcher.look.DevicePixels.target(this, ds));
            if (dev.getWidth() != dw || dev.getHeight() != dh) return null; // якісна ще рахується
            final boolean withGlass = sideTint == null || sideTint.getAlpha() > 0;
            final BufferedImage glass = withGlass ? s.glass : null;
            if (withGlass && (glass == null || !glassStamp(s).equals(s.glassFor))) return null;
            final boolean gaps = s.fit != null && !r.contains(new Rectangle(0, 0, w, h));
            return g -> {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                if (gaps) {
                    g.setColor(new Color(12, 13, 16));
                    g.fillRect(0, 0, w, h);
                }
                com.gummer.launcher.look.DevicePixels.draw(g, dev, r.x, r.y, r.width, r.height);
                paintShades(g, w, h, side, bar);
                if (glass != null) g.drawImage(glass, 0, 0, null);
                paintSidebarEdge(g, sideTint, side, h);
            };
        };
    }

    /** 16.12.2026 ~20:00: свій колір і непрозорість смуги внизу з редактора інтерфейсу. */
    private static Color barColor() {
        Color bar = com.gummer.launcher.look.UiPlace.chromeNow(false, new Color(0, 0, 0, 200));
        return bar == null ? new Color(0, 0, 0, 200) : bar;
    }

    /** Легке затемнення згори (під логотип) і сильніше знизу (під кнопки), щоб усе читалось на будь-якому фоні. */
    private static void paintShades(Graphics2D g2, int w, int h, int sidebarW, Color bar) {
        g2.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 70), 0, 150, new Color(0, 0, 0, 0)));
        g2.fillRect(sidebarW, 0, w - sidebarW, 150);
        g2.setPaint(new GradientPaint(0, h - BOTTOM_SHADE_H, new Color(bar.getRed(), bar.getGreen(), bar.getBlue(), 0), 0, h, bar));
        g2.fillRect(sidebarW, h - BOTTOM_SHADE_H, w - sidebarW, BOTTOM_SHADE_H);
    }

    /** 18.11.2026: спільний для всіх вікон скла (вікно створюється наново після гри і перемикання вигляду). */
    private static final Map<java.util.List<Object>, BufferedImage> glassCache = new java.util.LinkedHashMap<java.util.List<Object>, BufferedImage>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<java.util.List<Object>, BufferedImage> eldest) {
            // 18.11.2026: 8 збірок з оформленням наперед (prewarmScenes) плюс свої фони; 28.11.2026: 24, бо тепер у
            // кожної збірки свій фон (AutoBackground), а смуга скла лише ~1 МБ
            return size() > 24;
        }
    };

    /** 20.11.2026: для look.MemoryTrim (старт гри), лише з потоку інтерфейсу. */
    public static void clearGlassCache() {
        glassCache.clear();
    }

    /** Світле і темне скло (22.12.2026): різні картинки. */
    private static String themeStamp() {
        return com.gummer.launcher.look.LookTheme.dark() ? ",dark" : "";
    }

    /** Для якого положення фону, розміру вікна і теми пораховано скло меню. */
    private String glassStamp(Scene s) {
        return s.bgGeometry() + "," + getWidth() + "x" + getHeight() + "," + sidebarW + themeStamp();
    }

    private void paintGlass(Graphics2D g2, Scene scene, float alpha) {
        if (alpha <= 0.0F || getHeight() <= 0) return;
        BufferedImage glass = scene.glass;
        String stamp = glassStamp(scene);
        if (glass == null || !stamp.equals(scene.glassFor)) {
            // 16.11.2026: сцена створюється заново при кожному перемиканні, а розмите скло те саме: тримаємо кілька
            java.util.List<Object> key = java.util.Arrays.<Object>asList(scene.background, stamp);
            glass = glassCache.get(key);
            // і для попередньої сцени: при швидкому перемиканні вона сама могла не встигнути отримати скло
            if (glass == null && previous != null && fade < 1.0F) {
                // 28.11.2026: новий фон під час переходу (у кожної збірки свій скріншот чи панорама): скло рахується у
                // фоні (10-30 мс), а перші кадри переходу (новий фон ще майже прозорий) обходяться без нього
                glassLater(key, scene.background, scene.bgDev, scene.background != null ? backgroundRect(scene, scene.background) : null, sidebarW, getHeight());
                return;
            }
            if (glass == null && scene.glass != null && scene.glassFor.endsWith(",dark") == stamp.endsWith(",dark")) {
                // 23.12.2026: лише новий розмір вікна: поки скло рахується у фоні, розтягнуте попереднє (у потоці вікна
                // це 15-30 мс на кожен кадр, поки край тягнуть). Одна робота за раз, решта розмірів уже не потрібні
                if (GLASS_PENDING.isEmpty()) glassLater(key, scene.background, scene.bgDev, scene.background != null ? backgroundRect(scene, scene.background) : null, sidebarW, getHeight());
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
                g2.drawImage(scene.glass, 0, 0, sidebarW, getHeight(), null);
                return;
            }
            if (glass == null) {
                glass = makeGlass(scene);
                glassCache.put(key, glass);
            }
            scene.glass = glass;
            scene.glassFor = stamp;
        }
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
        g2.drawImage(glass, 0, 0, null);
    }

    /**
     * 23.12.2026: скло меню і смуги праворуч для сцени готове; інакше рахується у фоні, і перехід ще мить тримає старий
     * вигляд. Лише з потоку інтерфейсу, коли якісний фон уже є.
     */
    private boolean glassAhead(final Scene s) {
        if (s == null || s.background == null || getWidth() <= 0 || getHeight() <= 0) return true;
        final Rectangle r = backgroundRect(s, s.background);
        GraphicsConfiguration gc = getGraphicsConfiguration();
        AffineTransform dt = gc != null ? gc.getDefaultTransform() : new AffineTransform();
        double ds = dt.getScaleX() == dt.getScaleY() && dt.getShearX() == 0 && dt.getShearY() == 0 ? dt.getScaleX() : 1.0;
        s.bgDev = com.gummer.launcher.look.DevicePixels.cachedQuick(s.background, com.gummer.launcher.look.DevicePixels.px(r.width, ds),
                com.gummer.launcher.look.DevicePixels.px(r.height, ds), false, this);
        if (com.gummer.launcher.look.DevicePixels.waiting(this)) return false;
        boolean ready = true;
        String stamp = glassStamp(s);
        java.util.List<Object> key = java.util.Arrays.<Object>asList(s.background, stamp);
        if (!(s.glass != null && stamp.equals(s.glassFor))) {
            BufferedImage known = glassCache.get(key);
            if (known != null) {
                s.glass = known;
                s.glassFor = stamp;
            } else {
                glassLater(key, s.background, s.bgDev, r, sidebarW, getHeight());
                ready = false;
            }
        }
        final String edgeFor = edgeStampOf(s);
        if (edge != null && edge.isShowing() && !(s.edge != null && edgeFor.equals(s.edgeFor))) {
            ready = false;
            if (!edgeFor.equals(s.edgeAsked)) {
                s.edgeAsked = edgeFor;
                final BufferedImage dev = s.bgDev;
                final int h = getHeight(), w = getWidth();
                GLASS.execute(() -> {
                    final BufferedImage made;
                    try {
                        made = makeGlass(s.background, dev, r, EDGE_SPAN, h, w);
                    } catch (RuntimeException | OutOfMemoryError e) {
                        return; // порахується при першому показі, як раніше
                    }
                    SwingUtilities.invokeLater(() -> {
                        s.edge = made;
                        s.edgeFor = edgeFor;
                    });
                });
            }
        }
        if (s.logo instanceof BufferedImage && !logoOpaque.containsKey(s.logo)) {
            ready = false;
            if (!s.logoAsked) {
                s.logoAsked = true;
                final Image logo = s.logo;
                GLASS.execute(() -> {
                    final double[] part = opaquePart(logo);
                    SwingUtilities.invokeLater(() -> logoOpaque.putIfAbsent(logo, part));
                });
            }
        }
        if (!ready) return false;
        // 23.12.2026: і все тло однією картинкою, інакше обидва знімки переходу малювали градієнти і скло наживо
        Color sideTint = com.gummer.launcher.look.UiPlace.chromeNow(true, new Color(0, 0, 0, 0));
        return ground.ready(ds, new Rectangle(0, 0, getWidth(), getHeight()), groundKey(s, sideTint), groundLayers(s, sideTint, ds));
    }

    private String edgeStampOf(Scene s) {
        return s.bgGeometry() + "," + getWidth() + "x" + getHeight() + themeStamp();
    }

    /** Скло меню під новий розмір ще рахується. */
    public static boolean glassBusy() {
        return !GLASS_PENDING.isEmpty();
    }

    private static final java.util.Set<java.util.List<Object>> GLASS_PENDING = new java.util.HashSet<java.util.List<Object>>();
    private static final java.util.concurrent.ExecutorService GLASS = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft glass");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    /** Скло для ключа у фоновому потоці; коли готове, у кеш і перемалювати. Лише з потоку інтерфейсу. */
    private void glassLater(final java.util.List<Object> key, final Image background, final BufferedImage bgDev, final Rectangle r, final int side, final int h) {
        if (!GLASS_PENDING.add(key)) return;
        GLASS.execute(() -> {
            BufferedImage made = null;
            try {
                made = makeGlass(background, bgDev, r, side, h);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // порахується в наступному кадрі вже не під час переходу
            }
            final BufferedImage glass = made;
            SwingUtilities.invokeLater(() -> {
                GLASS_PENDING.remove(key);
                if (glass != null && !glassCache.containsKey(key)) glassCache.put(key, glass);
                repaint();
            });
        });
    }

    /** Смуга фону 0..sidebarW, розмита (зменшення і збільшення з інтерполяцією, тричі) і затемнена. */
    private BufferedImage makeGlass(Scene scene) {
        return makeGlass(scene.background, scene.bgDev, scene.background != null ? backgroundRect(scene, scene.background) : null, sidebarW, getHeight());
    }

    // ---- 18.12.2026 (гаммер: «чорну полоску зроби напівпрозору, як і ліквід глас в списку збірок»): вузька смуга
    // «Спільноти» стоїть поруч з фоном, під нею картинки немає. Її скло: віддзеркалений край самого фону, розмитий і
    // затемнений так само, як під списком збірок, тож фон наче продовжується під смугою.
    private JComponent edge;
    private String edgeShown;
    private static final int EDGE_SPAN = 150;

    /** Смуга праворуч від фону, яка малює {@link #paintEdge}: її перемальовують разом з фоном. */
    public void setEdge(JComponent c) {
        edge = c;
    }

    /**
     * 21.12.2026: відбиток того, що зараз намалює {@link #paintEdge} (сцена, її геометрія, розмір, перетікання фону і
     * свій колір меню). Смуга спільноти тримає себе готовою картинкою і перераховує її, лише коли відбиток інший:
     * кадри перетікання фону малюють смугу через paintImmediately, без repaint, тож лише repaint тут не вистачає.
     */
    public String edgeStamp() {
        if (current == null) return "";
        Color tint = com.gummer.launcher.look.UiPlace.chromeNow(true, new Color(0, 0, 0, 0));
        return System.identityHashCode(current) + "|" + current.bgGeometry() + "|" + getWidth() + "x" + getHeight()
                + "|" + (previous != null ? System.identityHashCode(previous) + ":" + fade : "-")
                + "|" + (tint == null ? 0 : tint.getRGB()) + themeStamp()
                + "|" + (current.edge != null ? System.identityHashCode(current.edge) : 0)
                + "|" + (previous != null && previous.edge != null ? System.identityHashCode(previous.edge) : 0);
    }

    /** Намалювати скло смуги шириною w; false: ще немає з чого (смуга малює суцільне тло). */
    public boolean paintEdge(Graphics2D g0, int w) {
        if (getWidth() < EDGE_SPAN || getHeight() <= 0 || w > EDGE_SPAN) return false;
        float e = previous != null ? fade * fade * (3 - 2 * fade) : 1.0F;
        BufferedImage was = previous != null ? edgeGlass(previous) : null, now = edgeGlass(current);
        if (was == null && now == null) return false;
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.clipRect(0, 0, w, getHeight());
            if (was != null) g.drawImage(was, 0, 0, null);
            if (now != null) {
                if (was != null) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, e)));
                g.drawImage(now, 0, 0, null);
            }
            g.setComposite(AlphaComposite.SrcOver);
            Color tint = com.gummer.launcher.look.UiPlace.chromeNow(true, new Color(0, 0, 0, 0)); // свій колір меню з редактора
            if (tint != null && tint.getAlpha() > 0) {
                g.setColor(tint);
                g.fillRect(0, 0, w, getHeight());
            }
            g.setColor(new Color(255, 255, 255, 34));
            g.fillRect(0, 0, 1, getHeight());
        } finally {
            g.dispose();
        }
        return true;
    }

    private BufferedImage edgeGlass(Scene scene) {
        String stamp = edgeStampOf(scene);
        if (scene.edge == null || !stamp.equals(scene.edgeFor)) {
            if (scene.background != null && scene.bgDev == null) return null; // фон ще не намальовано: за кадр буде
            Rectangle r = scene.background != null ? backgroundRect(scene, scene.background) : null;
            scene.edge = makeGlass(scene.background, scene.bgDev, r, EDGE_SPAN, getHeight(), getWidth());
            scene.edgeFor = stamp;
        }
        return scene.edge;
    }

    /** Фон намальовано: якщо він змінився чи перетікає, смугу теж. */
    private void edgeRepaint() {
        if (edge == null || stills.on() || stills.drawing()) return; // у кадрах з картинок смугу малює fadeStep
        String now = System.identityHashCode(current) + "|" + current.bgGeometry() + "|" + getWidth() + "x" + getHeight() + "|" + (previous != null ? fade : 1F);
        if (now.equals(edgeShown)) return;
        edgeShown = now;
        edge.repaint();
    }

    /** Те саме без звернень до панелі: можна в фоновому потоці (prewarmScenes). */
    private static BufferedImage makeGlass(Image background, BufferedImage bgDev, Rectangle r, int sidebarW, int h) {
        return makeGlass(background, bgDev, r, sidebarW, h, 0);
    }

    /** mirrorAt > 0: замість лівого краю фону правий (до x = mirrorAt), віддзеркалений. */
    private static BufferedImage makeGlass(Image background, BufferedImage bgDev, Rectangle r, int sidebarW, int h, int mirrorAt) {
        BufferedImage strip = new BufferedImage(sidebarW, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = strip.createGraphics();
        sg.setColor(new Color(22, 22, 22));
        sg.fillRect(0, 0, sidebarW, h);
        if (background != null && r != null) {
            if (mirrorAt > 0) {
                sg.translate(mirrorAt, 0);
                sg.scale(-1, 1);
            }
            sg.drawImage(bgDev != null ? bgDev : background, r.x, r.y, r.width, r.height, null);
        }
        sg.dispose();
        BufferedImage blurred = strip;
        if (mirrorAt > 0) {
            blurred = softBlur(strip); // у вузькій смузі дрібний візерунок фону лишав рябь
        } else {
            for (int pass = 0; pass < 3; pass++) {
                blurred = scaleBlur(blurred, pass == 0 ? 12 : 6);
            }
        }
        Graphics2D bg = blurred.createGraphics();
        bg.setColor(new Color(14, 14, 16, com.gummer.launcher.look.LookTheme.dark() ? 218 : 175));
        bg.fillRect(0, 0, sidebarW, h);
        // ледь помітний відблиск згори скла
        bg.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 18), 0, 260, new Color(255, 255, 255, 0)));
        bg.fillRect(0, 0, sidebarW, 260);
        bg.dispose();
        return blurred;
    }

    /** Розмиття без ряби: удвічі менше кілька разів (кожен піксель враховано), потім так само назад. */
    private static BufferedImage softBlur(BufferedImage src) {
        int[] ws = new int[6], hs = new int[6];
        ws[0] = src.getWidth();
        hs[0] = src.getHeight();
        BufferedImage im = src;
        for (int i = 1; i < ws.length; i++) {
            ws[i] = Math.max(1, ws[i - 1] / 2);
            hs[i] = Math.max(1, hs[i - 1] / 2);
            im = resized(im, ws[i], hs[i]);
        }
        for (int i = ws.length - 2; i >= 0; i--) im = resized(im, ws[i], hs[i]);
        return im;
    }

    private static BufferedImage resized(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static BufferedImage scaleBlur(BufferedImage src, int factor) {
        int w = src.getWidth(), h = src.getHeight();
        int sw = Math.max(1, w / factor), sh = Math.max(1, h / factor);
        BufferedImage small = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, sw, sh, null);
        g.dispose();
        BufferedImage big = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        g = big.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(small, 0, 0, w, h, null);
        g.dispose();
        return big;
    }

    /** Край скла: світла лінія і м'яка тінь праворуч. */
    private static void paintSidebarEdge(Graphics2D g2, Color sideTint, int sidebarW, int h) {
        if (sideTint != null && sideTint.getAlpha() > 0) {
            g2.setColor(sideTint);
            g2.fillRect(0, 0, sidebarW, h);
        }
        g2.setPaint(new GradientPaint(sidebarW, 0, new Color(0, 0, 0, 110), sidebarW + 14, 0, new Color(0, 0, 0, 0)));
        g2.fillRect(sidebarW, 0, 14, h);
        g2.setColor(new Color(255, 255, 255, 34));
        g2.fillRect(sidebarW - 1, 0, 1, h);
    }

    /** Де логотип видно насправді (без прозорих полів картинки), у координатах панелі. */
    private Rectangle visibleLogoBounds() {
        Rectangle lb = logoBounds;
        if (!(logoImage instanceof BufferedImage)) return lb;
        double[] f = logoOpaque.computeIfAbsent(logoImage, FlatBackgroundPanel::opaquePart);
        return new Rectangle((int) (lb.x + f[0] * lb.width), (int) (lb.y + f[1] * lb.height),
                (int) ((f[2] - f[0]) * lb.width), (int) ((f[3] - f[1]) * lb.height));
    }

    /** Непрозора частина картинки, частки 0..1. Обхід пікселів великого логотипа це до 20 мс. */
    private static double[] opaquePart(Image im) {
        BufferedImage bi = (BufferedImage) im;
        int w = bi.getWidth(), h = bi.getHeight(), x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                if ((bi.getRGB(x, y) >>> 24) > 40) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
            }
        }
        if (x1 < 0) return new double[]{0, 0, 1, 1};
        return new double[]{x0 / (double) w, y0 / (double) h, (x1 + 1) / (double) w, (y1 + 1) / (double) h};
    }

    /** Готовий напис (текст з тінню) у 2x, щоб пульс масштабував картинку цілком, а не кожну літеру окремо (без мерехтіння). */
    private BufferedImage splashImage;
    private String splashImageText;

    private static Font splashFont;

    private static Font splashFont() {
        if (splashFont == null) {
            try (java.io.InputStream in = Launcher.class.getResourceAsStream("ui/font/minecraftfontukr.ttf")) {
                splashFont = Font.createFont(Font.TRUETYPE_FONT, Objects.requireNonNull(in)).deriveFont(Font.PLAIN, (float) SPLASH_FONT_PX);
            } catch (Exception e) {
                splashFont = new Font(Font.SANS_SERIF, Font.BOLD, SPLASH_FONT_PX); // без файлу як було
            }
        }
        return splashFont;
    }

    private static final int SPLASH_FONT_PX = 40;

    private BufferedImage splashImage(String text) {
        if (splashImage != null && text.equals(splashImageText)) return splashImage;
        // 17.11.2026 (власник: «для жовтого тексту використай цей шрифт minecraftfontukr.ttf»): піксельний шрифт
        // Minecraft з українськими літерами, 40 px (5 px на піксель шрифту), тінь на один піксель шрифту
        Font font = splashFont();
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pg = probe.createGraphics();
        FontMetrics fm = pg.getFontMetrics(font);
        int w = fm.stringWidth(text) + 8, h = fm.getHeight() + 8;
        pg.dispose();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setFont(font);
        int y = fm.getAscent() + 2;
        int shadow = font.getFamily().startsWith("Minecraft") ? 5 : 4;
        g.setColor(new Color(63, 63, 21));
        g.drawString(text, 2 + shadow, y + shadow);
        g.setColor(new Color(255, 255, 85));
        g.drawString(text, 2, y);
        g.dispose();
        splashImage = img;
        splashImageText = text;
        return img;
    }

    /** 16.12.2026 ~19:00: свій пульсуючий текст збірки з редактора інтерфейсу (UiPlace.splashText), або null. */
    private java.util.function.Supplier<String> splashText;

    public void setSplashText(java.util.function.Supplier<String> source) {
        splashText = source;
    }

    private String customSplash() {
        String t = splashText != null ? splashText.get() : null;
        return t == null || t.trim().isEmpty() ? null : t;
    }

    /** Жовтий напис під кутом біля логотипа, плавно «дихає» (як у меню Minecraft). */
    private void paintSplash(Graphics2D g2, float alpha) {
        // 16.12.2026: свій логотип чи прибраний логотип - без напису типу збірки (інакше він дрібний чи в кутку);
        // ~19:00: свій текст гравця видно і біля свого логотипа, а прибраний гравцем напис не малюється зовсім
        Scene sc = current;
        String custom = customSplash();
        boolean hidden = sc != null && sc.user.length > com.gummer.launcher.prefs.UiLayout.SPLASH_HIDDEN
                && sc.user[com.gummer.launcher.prefs.UiLayout.SPLASH_HIDDEN] >= 0.5;
        if ((custom == null && (splashIndex < 0 || splashIndex >= splashes.length)) || alpha <= 0.01F || hidden
                || sc != null && ((sc.customLogo && custom == null) || sc.logoHidden()) || logoBounds == null || logoBounds.isEmpty()) {
            splashBounds = null;
            return;
        }
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha) * splashShow));
        BufferedImage img = splashImage(custom != null ? custom : splashes[splashIndex]);
        // плавна синусоїда без зламу (abs(sin) давав ривок унизу), період 1.6 с, розмах 5%
        double t = (System.currentTimeMillis() - splashStart) % SPLASH_PERIOD_MS / (double) SPLASH_PERIOD_MS;
        double pulse = 1.0 + 0.05 * (0.5 - 0.5 * Math.cos(t * Math.PI * 2));
        // картинка у 2x; довгий напис зменшується, щоб не вилазив за вікно
        // як у Minecraft: розмір від висоти логотипа (шрифт ~25% його видимої висоти, 20..36 px), довгий напис менший
        Rectangle lb = visibleLogoBounds();
        double fontPx = Math.max(20, Math.min(36, lb.height * 0.25)) * doubleOf(currentLayout, "splash.size", 1.0);
        double base = fontPx / SPLASH_FONT_PX; // картинка намальована шрифтом 40 (2x)
        if (!currentLayout.containsKey("splash.size")) base = Math.min(base, lb.width * 0.55 / Math.max(1, img.getWidth()));
        // 16.12.2026 ~22:15 (гаммер: «збільшувати/зменшувати/повертати пульсуючий текст»): розмір і поворот гравця
        double userScale = 1, userAngle = 0;
        if (sc != null && sc.user.length > com.gummer.launcher.prefs.UiLayout.SPLASH_ANGLE) {
            userScale = sc.user[com.gummer.launcher.prefs.UiLayout.SPLASH_SCALE];
            userAngle = sc.user[com.gummer.launcher.prefs.UiLayout.SPLASH_ANGLE];
            if (!(userScale > 0)) userScale = 1;
        }
        boolean userSet = Math.abs(userScale - 1) > 1e-3 || Math.abs(userAngle) >= 0.05;
        base *= userScale;
        double scale = base * pulse;

        // якір збірки (frame_<збірка>.properties: splash.x, splash.y частки видимого логотипа, splash.angle):
        // це ПОЧАТОК напису (лівий нижній край), біля правого нижнього кута логотипа, як у Minecraft; напис іде
        // вгору-праворуч, тож різна довжина тексту не зсуває його початок
        double angle = doubleOf(currentLayout, "splash.angle", SPLASH_ANGLE);
        double rad = Math.toRadians(angle);
        double half = img.getWidth() * base / 2.0;
        double startX = lb.x + lb.width * doubleOf(currentLayout, "splash.x", 0.86) + intOf(currentLayout, "splash.dx");
        double startY = lb.y + lb.height * doubleOf(currentLayout, "splash.y", 0.92) + intOf(currentLayout, "splash.dy");
        double cx = startX + half * Math.cos(rad);
        double cy = startY - half * Math.sin(rad);
        boolean manual = "true".equals(currentLayout.getProperty("splash.manual"));
        double overflow = cx + half * Math.cos(rad) + 10 - getWidth(); // не за край вікна
        if (overflow > 0 && !manual) {
            cx -= overflow;
        }
        boolean shifted = false;
        { // і не на плашки акаунта та прапорців (верх напису - правий край, він найвище); навіть виставлений руками (splash.manual), бо на іншій ширині вікна він налазив
            double rise = 2 * half * Math.sin(rad) + img.getHeight() * base;
            double over = cx + half * Math.cos(rad) * 1.05 + 14 - splashRightLimit(cy - rise, cy + img.getHeight() * base);
            if (over > 0) {
                cx -= over;
                shifted = true;
            }
        }
        // кожен напис різної довжини: якщо налазить на літери логотипа, опускаємо, доки не перестане (до 90 px)
        // виставлене руками не чіпаємо, хіба що його щойно зсунуло з плашок акаунта: тоді він міг лягти на лого
        if ((!manual && !userSet) || shifted) cy += splashDrop(img, base, cx, cy, angle);
        // поворот гравця довкола середини напису: місце напису від нього не стрибає
        angle -= userAngle;
        AffineTransform at = AffineTransform.getTranslateInstance(cx, cy);
        at.rotate(Math.toRadians(-angle));
        at.scale(scale, scale);
        at.translate(-img.getWidth() / 2.0, -img.getHeight() / 2.0);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(img, at, null);

        // межі з запасом під найбільший розмір
        AffineTransform big = AffineTransform.getTranslateInstance(cx, cy);
        big.rotate(Math.toRadians(-angle));
        big.scale(base * 1.06, base * 1.06);
        big.translate(-img.getWidth() / 2.0, -img.getHeight() / 2.0);
        Rectangle r = big.createTransformedShape(new Rectangle(0, 0, img.getWidth(), img.getHeight())).getBounds();
        r.grow(3, 3);
        splashBounds = r;
        if (stills.taking()) stills.live(r);
    }

    private final Map<String, Integer> splashDrops = new HashMap<>();

    /** На скільки пікселів опустити напис, щоб його літери не лягали на непрозорі пікселі логотипа (кешується). */
    private int splashDrop(BufferedImage img, double base, double cx, double cy, double angle) {
        if (!(logoImage instanceof BufferedImage) || logoBounds.width <= 0 || logoBounds.height <= 0) return 0;
        String key = System.identityHashCode(logoImage) + "|" + splashImageText + "|" + (int) cx + "|" + (int) cy + "|" + angle + "|" + logoBounds;
        Integer cached = splashDrops.get(key);
        if (cached != null) return cached;
        BufferedImage logo = (BufferedImage) logoImage;
        int drop = 0;
        for (; drop <= 90; drop += 2) {
            if (!splashHitsLogo(img, base * 1.06, cx, cy + drop, angle, logo)) break;
        }
        drop = Math.min(drop, 90);
        splashDrops.put(key, drop);
        return drop;
    }

    private boolean splashHitsLogo(BufferedImage img, double scale, double cx, double cy, double angle, BufferedImage logo) {
        AffineTransform t = AffineTransform.getTranslateInstance(cx, cy);
        t.rotate(Math.toRadians(-angle));
        t.scale(scale, scale);
        t.translate(-img.getWidth() / 2.0, -img.getHeight() / 2.0);
        java.awt.geom.Point2D.Double src = new java.awt.geom.Point2D.Double(), dst = new java.awt.geom.Point2D.Double();
        int hits = 0;
        for (int y = 0; y < img.getHeight(); y += 3) {
            for (int x = 0; x < img.getWidth(); x += 3) {
                if ((img.getRGB(x, y) >>> 24) < 100) continue; // лише самі літери напису
                src.setLocation(x, y);
                t.transform(src, dst);
                int lx = (int) ((dst.x - logoBounds.x) * logo.getWidth() / logoBounds.width);
                int ly = (int) ((dst.y - logoBounds.y) * logo.getHeight() / logoBounds.height);
                if (lx < 0 || ly < 0 || lx >= logo.getWidth() || ly >= logo.getHeight()) continue;
                if ((logo.getRGB(lx, ly) >>> 24) > 60 && ++hits > 2) return true;
            }
        }
        return false;
    }

    private static double doubleOf(Properties props, String name, double def) {
        try {
            String v = props.getProperty(name);
            return v == null ? def : Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void paintLogo(Graphics2D g2, Scene scene, float alpha, double zoom) {
        Image image = scene.logo;
        if (image == null || alpha <= 0.0F) return;
        if (scene.logoHidden()) { // 16.12.2026: гравець прибрав логотип у редакторі інтерфейсу
            if (scene == current) logoBounds.setBounds(0, 0, 0, 0);
            return;
        }
        g2 = (Graphics2D) g2.create();
        try {
            paintLogoTurned(g2, scene, image, alpha, zoom);
        } finally {
            g2.dispose();
        }
    }

    /** Логотипи перетікають за своєю кривою і з наближенням: їхнє місце в кадрах переходу малюється наживо. */
    private void liveLogo(int x, int y, int w, int h, double angle) {
        if (!stills.taking()) return;
        Rectangle r = AffineTransform.getRotateInstance(Math.toRadians(angle), x + w / 2.0, y + h / 2.0)
                .createTransformedShape(new Rectangle(x, y, w, h)).getBounds();
        r.grow(3, 3);
        stills.live(r);
    }

    /** Ліва межа колонки «Акаунт», «Скіни», мова (координати панелі); Integer.MAX_VALUE: колонки немає. */
    private java.util.function.IntSupplier logoLimit = () -> Integer.MAX_VALUE;

    public void setLogoLimit(java.util.function.IntSupplier limit) {
        logoLimit = limit;
    }

    private void paintLogoTurned(Graphics2D g2, Scene scene, Image image, float alpha, double zoom) {
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
        if (!scene.customLogo && com.gummer.launcher.look.HorizonHero.wants(scene.layout)) {
            // 14.12.2026: напис Horizon малює лаунчер, ліворуч угорі правої частини, завжди правіше за бічну панель
            double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
            int left = sidebarW + 44 + (int) Math.round(scene.user[0] * getWidth()), top = 64 + (int) Math.round(scene.user[1] * getHeight()); // 23.12.2026: нижче палітри в куті, вона закривала першу літеру
            BufferedImage hero = com.gummer.launcher.look.HorizonHero.render(getWidth() - 190 - left, getHeight() - 150 - top, ds);
            if (hero == null) return;
            int w = (int) Math.round(hero.getWidth() / ds), h = (int) Math.round(hero.getHeight() / ds);
            if (scene == current) {
                logoBounds.setBounds(left, top, w, h);
                logoImage = image;
            }
            if (scene.logoAngle() != 0) g2.rotate(Math.toRadians(scene.logoAngle()), left + w / 2.0, top + h / 2.0);
            liveLogo(left, top, w, h, scene.logoAngle());
            com.gummer.launcher.look.DevicePixels.draw(g2, hero, left, top, w, h);
            return;
        }
        // вписати в зону LOGO_* зі збереженням пропорцій, по центру; logo.scale з налаштувань або редактора
        double scale = Math.min((double) LOGO_W / image.getWidth(null), (double) LOGO_H / image.getHeight(null)) * scene.logoScale() * scene.user[2];
        int w = (int) Math.round(image.getWidth(null) * scale);
        int h = (int) Math.round(image.getHeight(null) * scale);
        int x = viewCenterX() - LOGO_W / 2 + (LOGO_W - w) / 2 + scene.logoDx() + (int) Math.round(scene.user[0] * getWidth());
        int y = LOGO_Y + (LOGO_H - h) / 2 + scene.logoDy() + (int) Math.round(scene.user[1] * getHeight());
        if (image instanceof BufferedImage && scene.user[0] == 0 && scene.user[2] == 1) { // гравець не ставив його сам
            // 23.12.2026: у найменшому вікні широкий логотип (GummerCraft) заходив під прапорці мови: відсунути, а місця мало, то зменшити
            double[] f = logoOpaque.computeIfAbsent(image, FlatBackgroundPanel::opaquePart);
            int from = sidebarW + 16, to = logoLimit.getAsInt() - 12;
            if (to > from && x + f[2] * w > to) {
                double k = Math.min(1.0, (to - from) / ((f[2] - f[0]) * w));
                int cy = y + h / 2;
                w = (int) Math.round(w * k);
                h = (int) Math.round(h * k);
                x = (int) Math.floor(to - f[2] * w);
                y = Math.max(LOGO_Y, cy - h / 2);
            }
        }
        if (scene == current) {
            logoBounds.setBounds(x, y, w, h);
            logoImage = image;
        }
        // 16.11.2026: логотип теж масштабується один раз (раніше з 724-776 px на кожному кадрі напису поруч)
        double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
        BufferedImage logo = com.gummer.launcher.look.DevicePixels.cached(image, com.gummer.launcher.look.DevicePixels.px(w, ds), com.gummer.launcher.look.DevicePixels.px(h, ds), true);
        if (scene.logoAngle() != 0) g2.rotate(Math.toRadians(scene.logoAngle()), x + w / 2.0, y + h / 2.0);
        liveLogo(x, y, w, h, scene.logoAngle());
        if (zoom != 1.0) {
            int zw = (int) Math.round(w * zoom), zh = (int) Math.round(h * zoom);
            g2.drawImage(logo, x + (w - zw) / 2, y + (h - zh) / 2, zw, zh, null);
        } else {
            com.gummer.launcher.look.DevicePixels.draw(g2, logo, x, y, w, h);
        }
    }

}
