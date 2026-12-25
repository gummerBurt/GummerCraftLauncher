/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.GameScreen;
import com.gummer.launcher.util.OverlayKey;
import com.gummer.launcher.util.RunningGame;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.WinDef;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «Оверлей як в стімі ... "Міні-лаунчер" котрий відкривається коли ти в грі, і там буде все зі
 * спільноти ... Тиснеш комбінацію клавіш - і як в стімі гра притіняється - показується оверлей»).
 *
 * <p>Два вікна поверх гри: темне на все вікно гри ({@link Dim}) і над ним вікно зі спільнотою, тією самою
 * {@link CommunityDock}, що і в лаунчері. У процес гри нічого не вставляється ({@link GameScreen}). Гаряча клавіша
 * зайнята лише тоді, коли на передньому плані гра, запущена лаунчером, або сам оверлей; в інших програмах вона вільна.</p>
 *
 * <p>Справжній повний екран: щойно фокус переходить до оверлею, Minecraft згортається (так само, як при Alt + Tab).
 * Тому перед цим знімається кадр гри, і притіняється він, а після закриття гра розгортається назад. У вікні та у вікні
 * без рамки гру видно наживо.</p>
 *
 * <p>Гра, яка втратила фокус у світі, відкриває паузу. Якщо курсор до оверлею був захований (гравець був у світі, а не в
 * меню), після повернення пауза закривається клавішею Esc, і гравець одразу грає далі.</p>
 */
@Log
public final class GameOverlay {

    /** Чи відкривається комбінацією; типово так. */
    public static final String ON = "overlay.on", KEY = "overlay.key";
    static final int MAX_W = 1180, MAX_H = 900;
    private static final float DIM = 0.66f;

    private static boolean installed;
    private static Thread watch;

    // потік Swing
    private static JFrame frame;
    private static Dim dim;
    private static CommunityDock dock;
    private static JLabel titleLabel, hintLabel;
    /** Вигляд і мова, з якими зібрано вікно: інші, то зібрати заново. */
    private static String builtFor;

    private static volatile boolean showing;
    /** Оверлей уже отримав фокус від Windows: далі гра на передньому плані означає, що гравець повернувся в неї. */
    private static volatile boolean hadFocus;
    private static volatile WinDef.HWND gameWindow;
    private static volatile boolean inWorld;
    /** Гра, над якою відкрито оверлей. */
    private static volatile RunningGame current;
    /** Гру закрито кнопкою «Встановити і перезапустити»: після виходу поставити мод і запустити знову. */
    private static volatile RunningGame relaunch;
    /** Що зробити, коли гра закриється і лаунчер повернеться ({@link #leave}); null: встановити мод і запустити знову. */
    private static volatile Runnable afterwards;

    private GameOverlay() {
    }

    public static boolean supported() {
        return GameScreen.supported();
    }

    static boolean enabled() {
        return supported() && LauncherPrefs.getBoolean(ON, true);
    }

    static OverlayKey key() {
        return OverlayKey.parse(LauncherPrefs.getString(KEY, ""));
    }

    static String keyLabel() {
        return key().label();
    }

    /** Один раз, коли з'являється головне вікно. */
    static synchronized void install() {
        if (installed || !supported()) return;
        installed = true;
        RunningGame.addListener(GameOverlay::gamesChanged);
        gamesChanged();
    }

    private static synchronized void gamesChanged() {
        final RunningGame again = relaunch;
        if (again != null && RunningGame.byPid(again.pid) == null) {
            relaunch = null;
            SwingUtilities.invokeLater(() -> afterExit(again));
        }
        if (!RunningGame.any()) {
            SwingUtilities.invokeLater(() -> {
                if (RunningGame.any()) return;
                close(false);
                drop();
                GamePin.drop();
            });
            return;
        }
        if (watch != null && watch.isAlive()) return;
        watch = new Thread(GameOverlay::watch, "GummerCraft game overlay");
        watch.setDaemon(true);
        watch.start();
    }

    // ------------------------------------------------------------------ потік: гаряча клавіша і хто на передньому плані

    private static void watch() {
        OverlayKey held = null, refused = null;
        long self = ownPid(), firstSeen = 0;
        boolean hinted = false, built = false;
        int foreign = 0, tick = 0;
        try {
            while (RunningGame.any()) {
                Thread.sleep(25);
                boolean hit = held != null && GameScreen.pressed();
                if (!hit && tick++ % 4 != 0) continue; // передній план раз на ~100 мс
                WinDef.HWND f = GameScreen.foreground();
                long pid = GameScreen.pidOf(f);
                RunningGame g = RunningGame.byPid(pid);
                if (hit) {
                    toggle(g == null ? null : f);
                    continue;
                }
                boolean on = enabled();
                OverlayKey want = on && (g != null || showing && pid == self) ? key() : null;
                if (held != null && !held.equals(want)) {
                    GameScreen.release();
                    held = null;
                }
                if (want != null && held == null) {
                    if (GameScreen.hold(want)) {
                        held = want;
                        refused = null;
                    } else if (!want.equals(refused)) {
                        refused = want;
                        log.info("Overlay shortcut " + want + " is taken by another program");
                    }
                }
                if (showing) {
                    // Alt + Tab, посилання в браузері: оверлей не висить над чужими вікнами
                    if (pid == self) {
                        hadFocus = true;
                        foreign = 0;
                    } else if (hadFocus && f != null && ++foreign >= 2) {
                        foreign = 0;
                        SwingUtilities.invokeLater(() -> close(false));
                    }
                } else {
                    foreign = 0;
                }
                GamePin.watch(showing ? null : g, f);
                if (g != null && GameScreen.bounds(f) != null) {
                    long now = System.currentTimeMillis();
                    if (firstSeen == 0) firstSeen = now;
                    if (!hinted && on && held != null && now - firstSeen > 3000) {
                        hinted = true;
                        hint();
                    }
                    // зібрати вікно наперед, поки гра вантажиться: перше відкриття тоді таке ж швидке, як наступні
                    if (!built && on && now - firstSeen > 6000) {
                        built = true;
                        SwingUtilities.invokeLater(GameOverlay::build);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.WARNING, "Game overlay is off until the next game", e);
        } finally {
            if (held != null) GameScreen.release();
        }
    }

    private static long ownPid() {
        return com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentProcessId() & 0xffffffffL;
    }

    /**
     * 23.12.2026 (гаммер: «коли запускається майнкрафт, хочу щоб як в стімі виплила підказка»): на кожному запуску гри, з
     * комбінацією, яка діє зараз. Раніше лише перші п'ять разів і доки оверлей не відкрили хоч раз.
     */
    private static void hint() {
        SwingUtilities.invokeLater(() -> Toasts.hint(FunIcon.Kind.CHAT, tr("overlay.hintTitle"), tr("overlay.hint", keyLabel()), () -> open(null, false)));
    }

    /** Монітор, на якому зараз грають (сповіщення показуються там, а не на основному), або null. */
    static GraphicsConfiguration playing() {
        if (!supported() || !RunningGame.any()) return null;
        try {
            WinDef.HWND f = GameScreen.foreground();
            if (RunningGame.byPid(GameScreen.pidOf(f)) == null) return null;
            Screen s = Screen.of(GameScreen.monitor(f));
            return s == null ? null : s.gc;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Натиснули комбінацію. {@code game}: вікно гри, над яким її натиснули, null: над самим оверлеєм. */
    private static void toggle(final WinDef.HWND game) {
        final boolean world = game != null && !GameScreen.cursorShown(); // питати зараз, поки фокус ще в грі
        SwingUtilities.invokeLater(() -> {
            if (showing) close(true);
            else open(game, world);
        });
    }

    // ------------------------------------------------------------------ для решти вікон спільноти

    static CommunityDock dock() {
        return dock;
    }

    static boolean showing() {
        return showing;
    }

    /** Гра, над якою зараз оверлей, або null. */
    static RunningGame game() {
        return showing ? current : null;
    }

    /** Вікно оверлею (для «чи ця панель в оверлеї»), може бути null. */
    static Window window() {
        return frame;
    }

    // ------------------------------------------------------------------ «Грати разом»: мод для гри разом і перезапуск

    /**
     * 21.12.2026 (гаммер: «якщо нема - то грати разом в оверлеї перекине гравця на установку потрібного моду і перезапустить
     * збірку»). Спершу гра закривається так само, як хрестиком (світ зберігається), і лише потім ставиться мод: помічник
     * може прибрати зайві jar, а запущена гра тримає їх. Після виходу лаунчер повертається, ставить мод з вікном
     * прогресу і запускає ту саму збірку. Потік Swing.
     */
    static void restartWithFriendMod(RunningGame g) {
        if (g == null || g.instance == null) return;
        log.info("Restarting " + g.instance.getName() + " to install the play-together mod");
        leave(g, null);
    }

    /**
     * 22.12.2026: закрити гру так само, як хрестиком (світ зберігається), і зробити {@code then}, коли вікно лаунчера
     * повернеться: зайти в інше лоббі чи створити своє прямо з оверлею. Потік Swing.
     */
    static void leave(RunningGame g, Runnable then) {
        if (g == null || RunningGame.byPid(g.pid) == null) {
            if (then != null) then.run(); // гра вже закрилась
            return;
        }
        afterwards = then;
        WinDef.HWND w = gameWindow != null && GameScreen.pidOf(gameWindow) == g.pid ? gameWindow : GameScreen.windowOf(g.pid);
        relaunch = g;
        close(false);
        GameScreen.closeWindow(w);
    }

    /** Гра закрилась: дочекатись головного вікна лаунчера (воно з'являється після гри), поставити мод і запустити. */
    private static void afterExit(final RunningGame g) {
        final Runnable then = afterwards;
        afterwards = null;
        final long t0 = System.currentTimeMillis();
        final Timer t = new Timer(400, null);
        t.addActionListener(e -> {
            Window main = CommunityDock.mainWindow();
            boolean ready = main != null && main.isShowing() && UiHooks.launchInstance != null && BuildShare.launcher != null;
            if (!ready && System.currentTimeMillis() - t0 < 30000) return;
            t.stop();
            if (!ready) {
                log.warning("Play-together restart: the launcher window did not come back, nothing installed");
                return;
            }
            if (then != null) {
                then.run();
                return;
            }
            if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(main)) return;
            // гру вже закрито: запустити її знову і тоді, коли мод не встановився (лише без нього, з поясненням);
            // нічого не запускається, лише якщо гравець сам скасував встановлення
            FriendInvite.run(main, BuildShare.launcher, new InstallFriendMod(g.instance), tr("overlay.party.install"), tr("friends.stepMod"), ok -> {
                if (!ok) Toasts.done(FunIcon.Kind.PARTY, tr("community.sec.party.title"), tr("overlay.party.failed"));
                java.util.function.Consumer<com.skcraft.launcher.Instance> launch = UiHooks.launchInstance;
                if (launch != null) launch.accept(g.instance);
            });
        });
        t.start();
    }

    /** Мод для гри разом через інтернет, як «Гра з другом»; false, якщо не встановився. */
    private static final class InstallFriendMod implements java.util.concurrent.Callable<Boolean>, com.skcraft.concurrency.ProgressObservable {
        private final com.skcraft.launcher.Instance in;

        InstallFriendMod(com.skcraft.launcher.Instance in) {
            this.in = in;
        }

        @Override
        public Boolean call() throws InterruptedException {
            try {
                com.gummer.launcher.manage.FriendPlay.Result r = com.gummer.launcher.manage.FriendPlay.setup(in, com.gummer.launcher.manage.FriendPlay.Mode.INTERNET, true, false);
                return r != null && r.mod != null && com.gummer.launcher.manage.FriendPlay.hasFriendMod(in);
            } catch (RuntimeException e) {
                log.log(java.util.logging.Level.WARNING, "Play-together mod for " + in.getName() + " failed", e);
                return false;
            }
        }

        @Override
        public double getProgress() {
            return -1;
        }

        @Override
        public String getStatus() {
            return tr("friends.stepMod");
        }
    }

    /** Йде гра: панель оверлею (схований відкривається), інакше null. Клік по сповіщенню веде сюди, а не в сховане вікно. */
    static CommunityDock forClick() {
        if (!showing && !(RunningGame.any() && enabled())) return null;
        if (!showing) open(null, false);
        return showing ? dock : null;
    }

    /** Кому належить нове вікно спільноти: поки йде гра і головне вікно сховане, оверлею. */
    static Window owner(Window w) {
        if (w != null && w.isShowing()) return w;
        return forClick() != null ? frame : w;
    }

    // ------------------------------------------------------------------ вікно

    private static void build() {
        String now = LookTheme.palette().look + "|" + com.skcraft.launcher.util.SharedLocale.getLocale();
        if (frame != null && now.equals(builtFor)) return;
        drop();
        long t0 = System.nanoTime();
        LookTheme.Palette p = LookTheme.palette();
        dim = new Dim();
        JFrame f = new JFrame("GummerCraft");
        f.setUndecorated(true);
        f.getRootPane().setWindowDecorationStyle(JRootPane.NONE);
        f.setType(Window.Type.UTILITY); // без кнопки на панелі задач
        f.setAlwaysOnTop(true);
        f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        f.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close(true); // Alt + F4 закриває оверлей, а не лаунчер
            }
        });
        for (Frame other : Frame.getFrames()) {
            if (other != f && !other.getIconImages().isEmpty()) {
                f.setIconImages(other.getIconImages());
                break;
            }
        }
        f.getRootPane().setBorder(BorderFactory.createLineBorder(p.line));
        JPanel cp = new JPanel(new BorderLayout());
        cp.setBackground(p.surface);
        f.setContentPane(cp);
        f.setJMenuBar(header(f, p));
        f.getRootPane().registerKeyboardAction(e -> {
            if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) MenuSelectionManager.defaultManager().clearSelectedPath();
            else close(true);
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        QuickFind.bind(f);
        dock = CommunityDock.forGame(f);
        frame = f;
        builtFor = now;
        f.setSize(MAX_W, MAX_H);
        f.addNotify();
        f.validate();
        log.info("Game overlay built in " + (System.nanoTime() - t0) / 1000000L + " ms");
    }

    /**
     * Рядок угорі: збірка, як повернутись, хрестик. Це «меню» вікна, а не частина вмісту: панель спільноти лягає рівно на
     * вміст і рядка не накриває.
     */
    private static JMenuBar header(final JFrame f, LookTheme.Palette p) {
        JMenuBar bar = new JMenuBar();
        bar.setLayout(new MigLayout("insets 0 14 0 8, gap 8 0, fillx", "[][0:0,grow,fill][][]", "[38!]"));
        bar.setOpaque(true);
        bar.setBackground(p.bg);
        bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, p.line));
        titleLabel = new JLabel();
        titleLabel.setForeground(p.text);
        titleLabel.setFont(Fonts.derive(titleLabel.getFont(), Font.BOLD, 13f));
        hintLabel = new JLabel();
        hintLabel.setForeground(p.text3);
        hintLabel.setFont(hintLabel.getFont().deriveFont(12f));
        JButton back = LookUi.secondary(new JButton(tr("overlay.return"), new FunIcon(FunIcon.Kind.PLAY, 16)));
        back.setFocusable(false);
        back.addActionListener(e -> close(true));
        bar.add(new JLabel(new FunIcon(FunIcon.Kind.GRASS, 20)));
        bar.add(titleLabel, "wmin 0");
        bar.add(hintLabel);
        bar.add(back, "h 28!");
        // вікно можна відтягнути за рядок, щоб побачити гру під ним
        MouseAdapter drag = new MouseAdapter() {
            private Point from, at;

            @Override
            public void mousePressed(MouseEvent e) {
                from = e.getLocationOnScreen();
                at = f.getLocation();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (from == null) return;
                Point now = e.getLocationOnScreen();
                f.setLocation(at.x + now.x - from.x, at.y + now.y - from.y);
            }
        };
        bar.addMouseListener(drag);
        bar.addMouseMotionListener(drag);
        return bar;
    }

    private static void drop() {
        if (frame == null) return;
        showing = false;
        dock.gameHide();
        frame.dispose();
        dim.dispose();
        frame = null;
        dim = null;
        dock = null;
        builtFor = null;
    }

    /** Потік Swing. {@code window} null: знайти вікно гри (клік по сповіщенню). */
    private static void open(WinDef.HWND window, boolean world) {
        if (showing || !RunningGame.any()) return;
        long t0 = System.nanoTime();
        try {
            RunningGame game = RunningGame.byPid(GameScreen.pidOf(window));
            if (game == null) {
                java.util.List<RunningGame> all = RunningGame.list();
                game = all.get(all.size() - 1);
                window = GameScreen.windowOf(game.pid);
            }
            Rectangle px = GameScreen.bounds(window);
            boolean full = px != null && GameScreen.coversMonitor(window);
            build();
            Rectangle screen = GameScreen.monitor(window);
            // 23.12.2026 (гаммер: «Коли майнкрафт віконний, оверлей теж віконний, і він просто до неможливості зжимається. Нехай
            // оверлей буде завжди повноекранним»): тло на весь монітор, хоч би якою була гра
            if (screen == null) screen = px;
            Screen s = Screen.of(screen);
            // повний екран: кадр гри зняти, поки вона ще видима
            dim.still(full ? shot(s.logical(screen)) : null);
            gameWindow = window;
            current = game;
            inWorld = world;
            hadFocus = false;
            showing = true;
            titleLabel.setText(game.title.isEmpty() ? "GummerCraft" : game.title);
            hintLabel.setText(tr("overlay.keys", keyLabel()));
            Rectangle box = box(screen, s.scale);
            dim.setBounds(s.logical(screen));
            dim.appear(full);
            GameScreen.place(handle(dim), screen);
            frame.setBounds(s.logical(box));
            dock.gameShown();
            frame.setVisible(true);
            GameScreen.place(handle(frame), box);
            frame.toFront();
            GameScreen.bring(handle(frame));
            log.info("Game overlay opened in " + (System.nanoTime() - t0) / 1000000L + " ms, game window " + (px == null ? "not found" : px.width + "x" + px.height)
                    + (full ? " (whole screen)" : "") + (world ? ", in a world" : ""));
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.WARNING, "Game overlay did not open", e);
            showing = true; // сховати те, що встигло показатись
            close(true);
        }
    }

    /** Де стоїть вікно спільноти, фізичні px: посередині монітора, не більше за {@link #MAX_W} x {@link #MAX_H}. */
    static Rectangle box(Rectangle screen, double scale) {
        int w = (int) Math.min(MAX_W * scale, screen.width - 2 * (screen.width / 24));
        int h = (int) Math.min(MAX_H * scale, screen.height - 2 * (screen.height / 24));
        return new Rectangle(screen.x + (screen.width - w) / 2, screen.y + (screen.height - h) / 2, w, h);
    }

    static void close() {
        close(true);
    }

    /** Потік Swing. {@code back}: повернути фокус грі (false: гравець уже в іншій програмі або гра закрилась). */
    private static void close(boolean back) {
        if (!showing) return;
        showing = false;
        final WinDef.HWND game = gameWindow;
        gameWindow = null;
        final boolean world = inWorld;
        try {
            dock.gameHide();
            for (Window w : frame.getOwnedWindows()) {
                if (w.isShowing() && w instanceof Dialog && ((Dialog) w).isModal()) w.dispose(); // запитання без відповіді: як «Скасувати»
            }
            // фокус грі, поки ми ще на передньому плані: інакше Windows віддасть його комусь іншому
            if (back && GameScreen.exists(game)) GameScreen.bring(game);
            frame.setVisible(false);
            dim.away();
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.WARNING, "Game overlay did not close cleanly", e);
        }
        if (back && world && GameScreen.exists(game)) resume(game);
    }

    /** Гравець був у світі: закрити паузу, яку гра відкрила через втрату фокуса. Паузи немає (курсор захований): нічого. */
    private static void resume(final WinDef.HWND game) {
        final long pid = GameScreen.pidOf(game);
        Thread t = new Thread(() -> {
            try {
                int seen = 0;
                for (int i = 0; i < 20 && !showing; i++) {
                    Thread.sleep(100);
                    if (GameScreen.pidOf(GameScreen.foreground()) != pid || GameScreen.iconic(game)) {
                        seen = 0;
                        continue;
                    }
                    if (!GameScreen.cursorShown()) {
                        if (++seen >= 3) return; // уже у світі
                        continue;
                    }
                    if (i < 2) continue; // курсор ще від нашого вікна
                    GameScreen.escape(game);
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException | LinkageError e) {
                log.log(Level.FINE, "Pause menu was left open", e);
            }
        }, "GummerCraft overlay resume");
        t.setDaemon(true);
        t.start();
    }

    private static WinDef.HWND handle(Window w) {
        return new WinDef.HWND(Native.getComponentPointer(w));
    }

    private static BufferedImage shot(Rectangle logical) {
        try {
            return new Robot().createScreenCapture(logical);
        } catch (AWTException | RuntimeException e) {
            log.log(Level.INFO, "No picture of the game for the overlay", e);
            return null;
        }
    }

    // ------------------------------------------------------------------ масштаб екрана

    /** Монітор: фізичні пікселі Windows у логічні Java і масштаб. */
    static final class Screen {
        final Rectangle bounds;
        final double scale;
        final GraphicsConfiguration gc;
        private final int px, py;

        private Screen(GraphicsConfiguration gc, Rectangle bounds, double scale, int px, int py) {
            this.gc = gc;
            this.bounds = bounds;
            this.scale = scale;
            this.px = px;
            this.py = py;
        }

        static Screen of(Rectangle phys) {
            Point c = new Point(phys.x + phys.width / 2, phys.y + phys.height / 2);
            Screen main = null;
            for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                GraphicsConfiguration gc = d.getDefaultConfiguration();
                AffineTransform t = gc.getDefaultTransform();
                DisplayMode m = d.getDisplayMode();
                Rectangle b = gc.getBounds();
                // кут монітора Java дає у фізичних px, а розмір у логічних
                Screen s = new Screen(gc, b, t.getScaleX(), b.x, b.y);
                if (main == null) main = s;
                if (new Rectangle(b.x, b.y, m.getWidth(), m.getHeight()).contains(c)) return s;
            }
            return main;
        }

        Rectangle logical(Rectangle r) {
            return new Rectangle(bounds.x + (int) Math.floor((r.x - px) / scale), bounds.y + (int) Math.floor((r.y - py) / scale),
                    (int) Math.ceil(r.width / scale), (int) Math.ceil(r.height / scale));
        }
    }

    // ------------------------------------------------------------------ темне вікно над грою

    /** Над грою у вікні: чорне напівпрозоре. Над повним екраном: притінений кадр гри, непрозорий. */
    private static final class Dim extends JWindow {
        private BufferedImage still;
        private Timer fade;
        private float now;

        Dim() {
            setAlwaysOnTop(true);
            setFocusableWindowState(false);
            setBackground(Color.BLACK);
            JComponent c = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    g.setColor(Color.BLACK);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    if (still == null) return;
                    g.drawImage(still, 0, 0, getWidth(), getHeight(), null);
                    g.setColor(new Color(0, 0, 0, Math.round(255 * DIM)));
                    g.fillRect(0, 0, getWidth(), getHeight());
                }
            };
            setContentPane(c);
            c.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    GameOverlay.close(); // клац повз вікно: назад у гру
                }
            });
        }

        void still(BufferedImage img) {
            still = img;
        }

        void appear(boolean whole) {
            if (fade != null) fade.stop();
            if (still != null) {
                alpha(1f);
                setVisible(true);
                // вікно без рамки не згортається: тоді показувати живу гру, а не застиглий кадр
                fade = new Timer(700, e -> {
                    if (showing && whole && !GameScreen.iconic(gameWindow)) {
                        still = null;
                        repaint();
                        alpha(DIM);
                    }
                });
                fade.setRepeats(false);
                fade.start();
                return;
            }
            now = 0f;
            alpha(0f);
            setVisible(true);
            fade = new Timer(15, null);
            fade.addActionListener(e -> {
                now = Math.min(DIM, now + DIM / 8);
                alpha(now);
                if (now >= DIM) fade.stop();
            });
            fade.start();
        }

        void away() {
            if (fade != null) fade.stop();
            setVisible(false);
            still = null;
        }

        private void alpha(float a) {
            try {
                setOpacity(a);
            } catch (RuntimeException e) {
                // відеокарта без прозорих вікон: гра просто схована за темним тлом
            }
        }
    }
}
