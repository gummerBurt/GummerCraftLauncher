/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.FriendHeads;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.Backdrop;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.ui.UiHooks;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026: спільнота в головному вікні (гаммер: «придумай куди все це розмістити. Воно не має заважати, але гравці не
 * мають все це шукати надто довго. Чат і "соц мережа" має бути видна одразу»).
 *
 * <p>Де: смуга 46 px справа від усього вікна, однаково в Liquid Glass, Класиці і Бібліотеці (ставиться в
 * {@code BorderLayout.EAST} головного вікна), з числом онлайн і позначкою нових повідомлень; клік розгортає. Розгорнута
 * (типово) панель 330 px з вкладками «Чат» і «Онлайн» лягає поверх правого краю вікна, від верху до «Запуску»;
 * вміст не сувається, лише плашки акаунта і скінів відходять ліворуч від панелі. Вибір пам'ятається.</p>
 */
@Log
public final class CommunityDock extends JPanel {

    static final String PREF_OPEN = "community.open";
    static final int STRIP_W = 46, PANEL_W = 330;

    private final JFrame frame;
    private final Strip strip = new Strip();
    private final Panel panel = new Panel();
    private boolean open;
    private boolean overlay;
    private Dimension baseMin;
    /** Панель саме виїжджає чи заїжджає. */
    private boolean moving, refreshAfter;
    /** Фон вікна саме перетікає, і панель разом з ним: картинки зі старим і новим склом (look.Stills.Guest). */
    private boolean mingling;
    /*
     * 19.12.2026 (гаммер: «роби всі»). Заміряно в Liquid Glass з відкритою панеллю: перехід фону при зміні збірки мав 6-12
     * кадрів замість ~40, бо кожен кадр наново малював увесь чат і язичок, а посеред переходу ще й знімалось скло. Тепер
     * панель і язичок знімаються двічі (старе і нове скло) і перетікають разом з фоном.
     */
    private final com.gummer.launcher.look.Stills.Guest guest = new com.gummer.launcher.look.Stills.Guest() {
        @Override
        public void take(boolean after) {
            if (!open || !overlay || moving) {
                mingling = false;
                return;
            }
            if (!after) {
                panel.takeShot();
                strip.mingle(false);
            } else {
                if (LookTheme.palette().glass()) {
                    panel.glassTimer.stop();
                    panel.makeGlass();
                    panel.take(panel.shotNew);
                    RepaintManager.currentManager(panel).markCompletelyClean(panel); // нове скло вже в картинці
                }
                strip.mingle(true);
            }
            mingling = true;
        }

        @Override
        public void end() {
            strip.mingleEnd();
            if (!mingling) return;
            mingling = false;
            if (!moving) panel.dropShot();
            panel.repaint();
        }
    };
    /** Розігрів малює кадр руху в невидиму картинку. */
    private boolean rehearsing;
    /** Оновлення вже стоїть у черзі Swing: кілька змін поспіль (чат, друзі, голови скінів) дають одне. */
    private final java.util.concurrent.atomic.AtomicBoolean changeQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable onChange = () -> {
        if (!changeQueued.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> {
            changeQueued.set(false);
            if (moving) refreshAfter = true; // під час руху панелі нічого не перебудовувати
            else refresh();
        });
    };
    /** Фон вікна змінився: скло під панеллю зняти заново (закритій, коли знадобиться). */
    private final Runnable onGlass = () -> {
        panel().glassOld = true;
        panel().glassLater();
    };

    private Panel panel() {
        return panel;
    }

    private CommunityDock(JFrame frame) {
        super(new BorderLayout());
        this.frame = frame;
        setOpaque(false);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                SwingUtilities.invokeLater(() -> {
                    placeOverlay();
                    if (open && !strip.letGo) strip.placeLift(); // відкрита на старті: язичок висунутий, як після кліку
                });
                if (!warmed) {
                    warmed = true;
                    // 18.12.2026 (гаммер: «нехай ці мілісекунди затупу будуть ще на відкритті»): розігрів одразу після
                    // показу вікна і без пауз між кроками, а не через 0.6 с і по 60 мс (тоді він ішов ~3 с і міг
                    // збігтися з першим клацом)
                    warmStart = System.nanoTime();
                    Timer t = new Timer(150, x -> warm(0));
                    t.setRepeats(false);
                    t.start();
                    probeEarly();
                }
            }
        });
        stripMouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                setOpen(!open, true); // відкрита панель не накриває язичок: клік по ньому її згортає
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                strip.hover(true);
                // миша над смугою, отже клік близько: скло під нинішній фон зняти зараз, а не посеред руху
                if (!open && !moving && panel.glassOld && panel.getParent() != null) panel.makeGlass();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                // 19.12.2026 (тест 149, вдруге: «Я знову перемкнув мову в бібліотеці»): миша зі смуги на висунуту частину
                // не ховає язичок, інакше він їде додому, і клік дістається перемикачу мови під ним
                Lift l = strip.lift;
                if (l != null && l.isVisible() && e.getComponent() != l) {
                    Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), l);
                    if (l.contains(p.x, p.y)) return;
                }
                strip.hover(false);
            }
        };
        strip.addMouseListener(stripMouse);
    }

    /** Миша смуги; та сама і на висунутій частині язичка ({@link Lift}). */
    private MouseAdapter stripMouse;

    /*
     * 18.12.2026 (гаммер: «перше відкривання чату дуже глючне, аж прям дуже сильно»). Заміряно: перше відкриття стояло
     * ~100 мс (розкладка, знімок для скла, перше малювання усіх рядків), а годинник анімації вже йшов, тож панель
     * перестрибувала дві третини шляху одним кадром, і посеред руху скло знімалось ще раз. Тепер закриту панель
     * готуємо за секунду після показу вікна, короткими кроками; під час руху годинник
     * рахує лише намальовані кадри, а нові повідомлення і скло чекають на кінець руху.
     */
    private boolean warmed;
    private long warmStart;

    /*
     * 19.12.2026 (гаммер: «ганяй лаунчер і перевіряй плавність»): службова проба лише з -Dgc.probeDock=N. Через 4 с
     * після розігріву N разів відкриває і закриває панель з паузою 1.5 с і пише в лог час кожного руху (мс від епохи),
     * щоб зовнішній знімач екрана рахував кадри, які справді з'явились на екрані, а не лише намальовані.
     */
    private void probeEarly() {
        // 19.12.2026 (гаммер: «особливо якщо відкрити одразу після запуску»): -Dgc.probeEarly=мс, клац через стільки
        // після показу вікна, не чекаючи розігріву, і ще чотири рази по колу для порівняння
        final int ms = Integer.getInteger("gc.probeEarly", -1);
        if (ms < 0) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(ms);
                for (int i = 0; i < 10; i++) {
                    SwingUtilities.invokeLater(() -> setOpen(!open, false));
                    Thread.sleep(900);
                }
                if (Boolean.getBoolean("gc.probeShot")) {
                    SwingUtilities.invokeLater(() -> setOpen(true, false));
                    Thread.sleep(900);
                    SwingUtilities.invokeLater(panel::compareShot);
                }
            } catch (InterruptedException ignored) {
            }
        }, "community-dock-probe");
        t.setDaemon(true);
        t.start();
    }

    private void probe() {
        final String reveal = System.getProperty("gc.probeReveal");
        if (reveal != null) {
            // 19.12.2026: «Відкрити встановлену» на збірці в згорнутому розділі (гравець: перекидало на StalDayZ)
            Timer t = new Timer(2500, e -> {
                try {
                    java.lang.reflect.Method after = null, sel = null;
                    for (Class<?> c = frame.getClass(); c != null; c = c.getSuperclass()) {
                        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                            if (after == null && m.getName().equals("afterCatalogInstall")) after = m;
                            if (sel == null && m.getName().equals("getSelectedInstance") && m.getParameterCount() == 0) sel = m;
                        }
                    }
                    after.setAccessible(true);
                    sel.setAccessible(true);
                    log.info("Reveal probe: before " + ((com.skcraft.launcher.Instance) sel.invoke(frame)).getName());
                    after.invoke(frame, reveal);
                    log.info("Reveal probe: after " + ((com.skcraft.launcher.Instance) sel.invoke(frame)).getName());
                } catch (Exception x) {
                    log.info("Reveal probe failed: " + x);
                }
            });
            t.setRepeats(false);
            t.start();
            return;
        }
        if (Boolean.getBoolean("gc.probeMenu")) {
            // меню повідомлення біля правого краю вікна (тест гаммера 19.12: меню обрізало справа)
            setOpen(true, false);
            Timer t = new Timer(1500, e -> {
                MsgRow last = null;
                for (Component c : panel.chat.list.getComponents()) if (c instanceof MsgRow) last = (MsgRow) c;
                if (last == null) return;
                Component at = SwingUtilities.getDeepestComponentAt(last, last.getWidth() - 12, last.getHeight() / 2);
                if (at == null) at = last;
                Point p = SwingUtilities.convertPoint(last, last.getWidth() - 12, last.getHeight() / 2, at);
                log.info("Menu probe at " + System.currentTimeMillis() + " on " + at.getClass().getSimpleName());
                at.dispatchEvent(new MouseEvent(at, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, p.x, p.y, 1, true, MouseEvent.BUTTON3));
                Timer close = new Timer(4000, x -> MenuSelectionManager.defaultManager().clearSelectedPath());
                close.setRepeats(false);
                close.start();
            });
            t.setRepeats(false);
            t.start();
            return;
        }
        final int u = Integer.getInteger("gc.probeUi", 0);
        if (u > 0) {
            probeUi(u);
            return;
        }
        final int m = Integer.getInteger("gc.probeMouse", 0);
        if (m > 0) {
            probeMouse(m);
            return;
        }
        final int n = Integer.getInteger("gc.probeDock", 0);
        if (n <= 0) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
                for (int i = 0; i < n; i++) {
                    for (final boolean want : new boolean[]{true, false}) {
                        log.info("Community dock probe " + (want ? "open" : "close") + " at " + System.currentTimeMillis());
                        SwingUtilities.invokeLater(() -> setOpen(want, false));
                        Thread.sleep(1500);
                    }
                }
            } catch (InterruptedException ignored) {
            }
        }, "community-dock-probe");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Те саме, але як людина: події миші в чергу Swing (справжній курсор не рухається): підвести мишу до смуги,
     * клацнути, під час руху тремтіння курсора над смугою, потім клац по тлу вікна (має згорнути панель).
     */
    private void probeMouse(final int n) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
                for (int i = 0; i < n; i++) {
                    Point s = SwingUtilities.convertPoint(strip, strip.getWidth() / 2, strip.getHeight() / 3, frame);
                    for (int k = 10; k >= 0; k--) {
                        post(MouseEvent.MOUSE_MOVED, s.x - k * 12, s.y, 0);
                        Thread.sleep(16);
                    }
                    Thread.sleep(300);
                    log.info("Community dock probe open at " + System.currentTimeMillis());
                    post(MouseEvent.MOUSE_PRESSED, s.x, s.y, MouseEvent.BUTTON1_DOWN_MASK);
                    post(MouseEvent.MOUSE_RELEASED, s.x, s.y, 0);
                    post(MouseEvent.MOUSE_CLICKED, s.x, s.y, 0);
                    for (int k = 0; k < 60; k++) {
                        post(MouseEvent.MOUSE_MOVED, s.x + (k % 3) - 1, s.y + (k % 2), 0);
                        Thread.sleep(8);
                    }
                    Thread.sleep(900);
                    Point bg = new Point(frame.getWidth() * 45 / 100, frame.getHeight() * 35 / 100);
                    for (int k = 10; k >= 0; k--) {
                        post(MouseEvent.MOUSE_MOVED, bg.x + k * 20, bg.y, 0);
                        Thread.sleep(16);
                    }
                    log.info("Community dock probe close at " + System.currentTimeMillis());
                    post(MouseEvent.MOUSE_PRESSED, bg.x, bg.y, MouseEvent.BUTTON1_DOWN_MASK);
                    post(MouseEvent.MOUSE_RELEASED, bg.x, bg.y, 0);
                    for (int k = 0; k < 60; k++) {
                        post(MouseEvent.MOUSE_MOVED, bg.x + (k % 3) - 1, bg.y, 0);
                        Thread.sleep(8);
                    }
                    Thread.sleep(900);
                    log.info("Community dock probe state open=" + open);
                }
            } catch (InterruptedException ignored) {
            }
        }, "community-dock-probe");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Звичайні дії гравця: перемкнути збірку N разів (зміна тла), прокрутити список коліщатком, відкрити і закрити
     * чат кліком. Разом з -Dgc.edtWatch=true лог показує кожен затуп і де він.
     */
    private void probeUi(final int n) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
                final JTable[] table = {null};
                SwingUtilities.invokeAndWait(() -> table[0] = findTable(frame.getContentPane()));
                if (Boolean.getBoolean("gc.probeGlass") && com.gummer.launcher.ui.UiHooks.openAccount != null) {
                    // скло вікна акаунта при зміні збірки (тест гаммера 19.12): відкрити вікно, далі перемикати збірки
                    SwingUtilities.invokeLater(com.gummer.launcher.ui.UiHooks.openAccount);
                    Thread.sleep(2500);
                }
                if (table[0] != null) {
                    final int rows = table[0].getRowCount();
                    for (int i = 0; i < n && rows > 1; i++) {
                        final int r = (i * 3 + 1) % rows;
                        log.info("UI probe select row " + r + " at " + System.currentTimeMillis());
                        SwingUtilities.invokeLater(() -> {
                            table[0].setRowSelectionInterval(r, r);
                            table[0].scrollRectToVisible(table[0].getCellRect(r, 0, true));
                        });
                        Thread.sleep(Boolean.getBoolean("gc.probeGlass") ? 6000 : 1500);
                    }
                    Point c = SwingUtilities.convertPoint(table[0], table[0].getVisibleRect().x + 40, table[0].getVisibleRect().y + 40, frame);
                    log.info("UI probe wheel at " + System.currentTimeMillis());
                    for (int k = 0; k < 40; k++) {
                        int rot = k < 20 ? 1 : -1;
                        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseWheelEvent(frame, MouseEvent.MOUSE_WHEEL,
                                System.currentTimeMillis(), 0, c.x, c.y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rot));
                        Thread.sleep(40);
                    }
                } else {
                    final JComponent[] shelf = {null};
                    SwingUtilities.invokeAndWait(() -> shelf[0] = findShelf(frame.getContentPane()));
                    if (shelf[0] == null) {
                        log.info("UI probe: no build list");
                    } else {
                        // Бібліотека: полиця плиток. Провести мишею вздовж (наведення), потім клацати по плитках
                        Rectangle v = shelf[0].getVisibleRect();
                        int y = v.y + v.height / 2;
                        log.info("UI probe shelf hover at " + System.currentTimeMillis());
                        for (int x = v.x + 10; x < v.x + v.width - 10; x += 14) {
                            Point p = SwingUtilities.convertPoint(shelf[0], x, y, frame);
                            post(MouseEvent.MOUSE_MOVED, p.x, p.y, 0);
                            Thread.sleep(16);
                        }
                        int step = com.gummer.launcher.ui3.PackShelf.TILE_MIN_W + 30;
                        for (int i = 0; i < n; i++) {
                            int x = v.x + 60 + ((i * 2 + 1) * step) % Math.max(step, v.width - 120);
                            Point p = SwingUtilities.convertPoint(shelf[0], x, y, frame);
                            post(MouseEvent.MOUSE_MOVED, p.x, p.y, 0);
                            Thread.sleep(200);
                            log.info("UI probe select tile at " + System.currentTimeMillis());
                            post(MouseEvent.MOUSE_PRESSED, p.x, p.y, MouseEvent.BUTTON1_DOWN_MASK);
                            post(MouseEvent.MOUSE_RELEASED, p.x, p.y, 0);
                            Thread.sleep(1500);
                        }
                    }
                }
                Thread.sleep(1000);
            } catch (Exception e) {
                log.log(Level.INFO, "UI probe failed", e);
            }
            probeMouse(2);
        }, "community-ui-probe");
        t.setDaemon(true);
        t.start();
    }

    private static JComponent findShelf(Component c) {
        if (c instanceof com.gummer.launcher.ui3.PackShelf && c.isShowing()) return (JComponent) c;
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) {
            JComponent t = findShelf(k);
            if (t != null) return t;
        }
        return null;
    }

    private static JTable findTable(Component c) {
        if (c instanceof JTable && c.isShowing() && ((JTable) c).getRowCount() > 0) return (JTable) c;
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) {
            JTable t = findTable(k);
            if (t != null) return t;
        }
        return null;
    }

    private void post(int id, int x, int y, int mods) {
        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(frame, id, System.currentTimeMillis(), mods, x, y,
                id == MouseEvent.MOUSE_CLICKED || id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED ? 1 : 0,
                false, id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
    }

    /*
     * 19.12.2026, тест гаммера (3): «виїзд "чат і онлайн" знову став у 3 фпс». Панель за замовчуванням відкрита на
     * старті, і тоді розігрів не робився зовсім (умова «відкрита: усе готове»): перше закриття і відкриття після кожного
     * запуску йшли на холодну (JIT, відеопам'ять, кеші рядків). Тепер розігрів однаковий для відкритої і закритої.
     */
    private boolean movedOnce;
    /** 19.12.2026: з 41, бо панель у русі вже не малюється наново (Panel.takeShot), розігрівати лишилось вікно під нею. */
    private static final int WARM_LAST = 11;

    /**
     * 19.12.2026 (гаммер: «особливо якщо відкрити бокову панель чатів одразу після запуску лаунчера»): розкладка панелі,
     * скло і перше малювання її вмісту ще під заставкою, а не за клацом (там це ~90 мс чекання і перші повільні кадри).
     * Кличе FancyLauncher.prepaint, потік Swing, вікно ще не показане.
     */
    public static void prepare(Window w) {
        CommunityDock d = current == null ? null : current.get();
        if (d == null || d.frame != w) return;
        try {
            long t0 = System.nanoTime();
            if (!d.open) d.attach();
            d.fit();
            d.preparing = true;
            if (d.panel.glassOld) d.panel.makeGlass();
            long t1 = System.nanoTime();
            d.panel.takeShot();
            for (int i = 1; i <= 4; i++) d.rehearseMotion(i / 4.0);
            d.dropMotion();
            d.panel.dropShot();
            log.info("Community dock prepared under the splash in " + (System.nanoTime() - t0) / 1000000L + " ms (layout and glass "
                    + (t1 - t0) / 1000000L + ")");
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Community dock not prepared", e); // лише прискорення
        } finally {
            d.preparing = false;
        }
    }

    /** Йде prepare: скло можна знімати, хоч вікно ще не на екрані. */
    private boolean preparing;

    private void warm(final int stage) {
        if (movedOnce || moving || !isShowing()) return; // уже рухалась: усе готове
        try {
            if (stage == 0) {
                if (!open) attach();
                fit();
            } else if (stage == 1) {
                if (panel.glassOld) panel.makeGlass();
            } else {
                if (stage == 2) panel.takeShot();
                rehearseMotion(((stage - 1) % 8 + 1) / 8.0);
                if (stage >= WARM_LAST) {
                    dropMotion();
                    panel.dropShot();
                    log.info("Community dock warmed up in " + (System.nanoTime() - warmStart) / 1000000L + " ms after the window was shown");
                    probe();
                    return;
                }
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Community dock warm-up failed", e);
            return;
        }
        // між кроками коротка пауза, щоб вікно встигало малюватись і відповідати на мишу
        Timer t = new Timer(stage < 2 ? 30 : 4, x -> warm(stage + 1));
        t.setRepeats(false);
        t.start();
    }

    /*
     * 18.12.2026 вечір (гаммер: «продовжуй» з першим відкриттям). Заміри: на першому русі кадр малюється на ~2 мс довше,
     * ніж на наступних, і не лише панель, а вся смуга вікна під нею: копії плашок акаунта і скінів ({@link Mirror}), фон,
     * кнопки. Розігрів самої панелі цього не покривав. Тепер розігрів проганяє той самий шлях, що і кадр руху: панель на
     * позиції {@code a}, копії плашок, малювання смуги вікна, але в невидиму прискорену картинку, і за один крок EDT
     * повертає все як було. Екран між цим нічого не бачить: Swing малює на екран лише з черги, а не посеред кроку.
     * Заміри (два перезапуски кожен): 8 повторів нічого не дали (19-22 кадри першого руху проти 24-27 далі), 40 повторів
     * дали 23 проти 26, середній кадр 5.9 мс проти 5.4 (до розігріву рухом 6.6-7.1 проти 5.2-5.6).
     */
    private java.awt.image.VolatileImage motion;

    private void rehearseMotion(double a) {
        if (moving || open != overlay || panel.getParent() == null) return;
        final boolean was = overlay;
        JLayeredPane lp = frame.getLayeredPane();
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        if (gc == null || lp.getWidth() <= 0 || lp.getHeight() <= 0) return;
        double keep = anim;
        overlay = true;
        panel.setVisible(true);
        try {
            anim = a;
            placeOverlay();
            int x = Math.max(0, overlayLeft() - MIRROR_SPAN);
            Rectangle r = new Rectangle(x, 0, lp.getWidth() - x, lp.getHeight());
            // 19.12.2026: розмір логічний, бо така картинка вже має масштаб екрана (125%); раніше масштаб множився двічі, і
            // розігрів готував літери й картинки не того розміру, який потім потрібен на екрані
            int w = r.width, h = r.height;
            java.awt.image.VolatileImage v = motion;
            if (v == null || v.getWidth() < w || v.getHeight() < h || v.validate(gc) == java.awt.image.VolatileImage.IMAGE_INCOMPATIBLE) {
                if (v != null) v.flush();
                v = motion = gc.createCompatibleVolatileImage(w, h, Transparency.OPAQUE);
            }
            Graphics2D g = v.createGraphics();
            try {
                g.translate(-r.x, -r.y);
                g.setClip(r);
                rehearsing = true;
                lp.paint(g);
            } finally {
                rehearsing = false;
                g.dispose();
            }
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Community dock motion rehearsal failed", e);
        } finally {
            anim = keep;
            overlay = was;
            panel.setVisible(was);
            placeOverlay(); // копії плашок прибрати (чи повернути), плашки на своє місце
        }
    }

    private void dropMotion() {
        if (motion != null) {
            motion.flush();
            motion = null;
        }
    }

    /** Панель у вікні, але невидима: має розкладку і шрифти ще до першого відкриття. */
    private void attach() {
        if (panel.getParent() != null) return;
        panel.setVisible(false);
        frame.getLayeredPane().add(panel, Integer.valueOf(JLayeredPane.PALETTE_LAYER));
    }

    /** Розмір за висотою вікна і повна розкладка, чат унизу. */
    private void fit() {
        Container c = frame.getContentPane();
        if (panel.getWidth() != PANEL_W || panel.getHeight() != c.getHeight()) panel.setSize(PANEL_W, c.getHeight());
        panel.validate();
        panel.chat.settle();
    }

    /**
     * Поставити в головне вікно (до показу, після {@code pack()}). У колонці справа лише смуга 46 px, вікно на неї
     * ширше. 18.12.2026 (гаммер: «вікно чату має прямо таки "накривати" кнопку запуск та інші кнопки, а аккаунт та скіни
     * мають їхати за кнопкою чату. І відкриття/закриття чату має бути з плавною анімацією»): розгорнута панель
     * виїжджає справа поверх вікна на всю висоту (і поверх «Запуску»), вміст вікна лишається на місці, а плашки акаунта
     * і скінів ({@link #shiftAside}) їдуть перед її лівим краєм.
     */
    public static void install(JFrame frame, com.skcraft.launcher.Launcher launcher) {
        BuildShare.launcher = launcher;
        com.gummer.launcher.look.EdtWatch.startIfAsked();
        try {
            Container cp = frame.getContentPane();
            if (!(cp.getLayout() instanceof BorderLayout)) return;
            CommunityDock d = new CommunityDock(frame);
            current = new java.lang.ref.WeakReference<CommunityDock>(d);
            d.baseMin = frame.getMinimumSize();
            cp.add(d, BorderLayout.EAST);
            int w = frame.getWidth();
            int grow = Math.min(STRIP_W, Math.max(0, d.screen().width - w));
            d.add(d.strip, BorderLayout.CENTER);
            d.ground = LookTheme.palette().glass() ? ground(cp) : null;
            if (d.ground != null) d.ground.setEdge(d.strip);
            d.setPreferredSize(new Dimension(STRIP_W, 10));
            frame.setMinimumSize(new Dimension(Math.max(d.baseMin.width, Math.min(w + grow, d.baseMin.width + STRIP_W)), d.baseMin.height));
            if (grow > 0) {
                frame.setSize(w + grow, frame.getHeight());
                frame.setLocationRelativeTo(null);
            }
            if (LauncherPrefs.getBoolean(PREF_OPEN, true)) {
                d.open = true;
                d.anim = 1; // на старті вже відкрита, без анімації
                d.showOverlay();
                d.strip.hold(); // язичок над панеллю, як після кліку: закриття однакове
                Community.markSeen();
            }
            Community.setChatOpen(d.open);
        } catch (RuntimeException e) {
            // спільнота лише доповнення: без неї вікно те саме
            log.log(Level.WARNING, "Community dock failed", e);
        }
    }

    /** Фон головного вікна Liquid Glass: з нього скло смуги (null: інший вигляд). */
    private com.gummer.launcher.FlatBackgroundPanel ground;

    private static com.gummer.launcher.FlatBackgroundPanel ground(Component c) {
        if (c instanceof com.gummer.launcher.FlatBackgroundPanel) return (com.gummer.launcher.FlatBackgroundPanel) c;
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                com.gummer.launcher.FlatBackgroundPanel g = ground(k);
                if (g != null) return g;
            }
        }
        return null;
    }

    /** Панель у поточному головному вікні (вікно створюється наново після гри). */
    private static java.lang.ref.WeakReference<CommunityDock> current;

    /** 18.12.2026: розгорнути панель на вкладці «Чат» і прокрутити вниз (клік по сповіщенню про згадку). Потік Swing. */
    static void openChat() {
        CommunityDock d = current == null ? null : current.get();
        if (d == null) return;
        d.setOpen(true, true);
        d.panel.tabs.select(0);
        JScrollBar bar = d.panel.chat.scroll.getVerticalScrollBar();
        SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
    }

    /** Плашки, які відсуваються вліво від розгорнутої панелі (акаунт і скіни), разом, на однакову відстань. */
    public static void shiftAside(JComponent... cs) {
        for (JComponent c : cs) if (c != null) c.putClientProperty(SHIFT, Boolean.TRUE);
    }

    /** Як shiftAside, але копія біля панелі з непрозорим тлом (прозорі плашки Бібліотеки, 19.12.2026). */
    public static void shiftAsideOnPlate(JComponent... cs) {
        shiftAside(cs);
        for (JComponent c : cs) if (c != null) c.putClientProperty(PLATE, Boolean.TRUE);
    }

    private static final String SHIFT = "gc.dockShift", MIRROR = "gc.dockMirror", PLATE = "gc.dockPlate";
    private static final int ANIM_MS = 300; // 19.12.2026: з 260, разом з м'якшою кривою (Pacer.ease)
    /** 0 згорнуто, 1 розгорнуто; між ними панель виїжджає. */
    private double anim;
    private double animFrom;
    private boolean animTo;
    /** Скільки мс руху вже показано і коли був попередній крок. */
    private double animDone;
    private long animLast;

    private Rectangle screen() {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        if (gc == null) gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle b = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Community.addListener(onChange);
        Friends.addListener(onChange);
        FriendHeads.addListener(onChange);
        Backdrop.addOwnerListener(onGlass);
        Backdrop.watch(frame);
        com.gummer.launcher.look.Stills.setGuest(guest);
        Toolkit.getDefaultToolkit().addAWTEventListener(outside, AWTEvent.MOUSE_EVENT_MASK);
        refresh();
    }

    /*
     * 18.12.2026 (гаммер: «клац будь де крім чату скінів та аккаунтів гк має закрити чат»). Натискання миші в цьому вікні
     * поза панеллю, смугою, плашками акаунта і скінів (і їхніми копіями) та поза випадними меню згортає панель. Інші
     * вікна (картка гравця, акаунт, діалоги) не рахуються.
     */
    private final AWTEventListener outside = this::onOutside;

    private void onOutside(AWTEvent ev) {
        if (ev.getID() == MouseEvent.MOUSE_RELEASED && closeOnRelease) {
            closeOnRelease = false;
            closeAfterPage();
            return;
        }
        if (ev.getID() != MouseEvent.MOUSE_PRESSED || !open || !overlay) return;
        Component c = ((MouseEvent) ev).getComponent();
        if (c == null || (c != frame && SwingUtilities.getWindowAncestor(c) != frame)) return;
        if (SwingUtilities.isDescendingFrom(c, panel) || SwingUtilities.isDescendingFrom(c, this)) return;
        /*
         * 19.12.2026, тест гаммера: (120) «якщо трішки не попасти по кнопці чат або онлайн, панель закривається»: Swing
         * віддає натискання найглибшому компоненту зі слухачами миші, і там, де в панелі слухачів немає (проміжки між
         * вкладками, поля), подія йшла кнопці під панеллю. Тому рахується місце на екрані, а не компонент.
         * (117) «хрестик перед закриттям чомусь закриває панель»: заголовок вікна FlatLaf (хрестик, згорнути) не в
         * contentPane, натискання там панель більше не згортає, і лаунчер пам'ятає її розгорнутою.
         */
        Point at = ((MouseEvent) ev).getLocationOnScreen();
        if (inside(panel, at) || inside(this, at)) return;
        /*
         * 19.12.2026, тест гаммера (3): «в класиці і бібліотеці чат не закривається клацанням поза чатом». Там під тлом
         * немає компонента зі слухачами миші, і Swing віддає натискання самому вікну (JFrame), а воно не в contentPane.
         * Тому рахується місце: усе, що на екрані в межах вмісту вікна (не заголовок FlatLaf), поза панеллю.
         */
        if (!inside(frame.getContentPane(), at)) return;
        if (c instanceof Mirror || SwingUtilities.getAncestorOfClass(JPopupMenu.class, c) != null) return;
        List<JComponent> chips = new ArrayList<JComponent>();
        collect(frame.getContentPane(), chips);
        for (JComponent k : chips) if (SwingUtilities.isDescendingFrom(c, k)) return;
        closeOnRelease = true;
    }

    /** Натискання поза панеллю було: згорнути, коли кнопку миші відпустять (тоді ж список міняє сторінку). */
    private boolean closeOnRelease;

    /*
     * 20.12.2026 (гаммер: «якщо відкрити боковий чат, і перейти на робочий стіл, боковий чат закривається в 3 фпс по
     * відчуттях»). Лог з його ПК: таке згортання 18-20 кадрів за ~490 мс замість 48 за 300. Той самий клік міняв
     * сторінку (чи фон збірки), а список міняє її, коли кнопку миші відпускають: перехід знімав вікно в картинки
     * (25-60 мс, і на перших кадрах ще раз) вже посеред руху панелі. Тепер панель згортається на відпусканні і рушає,
     * коли картинки переходу встоялись (look.Stills.afterTaken); без переходу одразу. Найдовше чекання 350 мс.
     */
    private void closeAfterPage() {
        SwingUtilities.invokeLater(() -> {
            if (!open) return;
            com.gummer.launcher.look.Stills s = com.gummer.launcher.look.Stills.of(frame.getContentPane());
            if (s == null) {
                setOpen(false, true);
                return;
            }
            final boolean[] went = {false};
            final Runnable go = () -> {
                if (went[0]) return;
                went[0] = true;
                if (open) setOpen(false, true);
            };
            Timer late = new Timer(350, e -> go.run());
            late.setRepeats(false);
            late.start();
            s.afterTaken(() -> {
                late.stop();
                SwingUtilities.invokeLater(go); // не в кадрі переходу, а окремою подією одразу після нього
            });
        });
    }

    private static boolean inside(Component k, Point screen) {
        if (k == null || !k.isShowing()) return false;
        Point o = k.getLocationOnScreen();
        return new Rectangle(o.x, o.y, k.getWidth(), k.getHeight()).contains(screen);
    }

    @Override
    public void removeNotify() {
        Community.removeListener(onChange);
        Friends.removeListener(onChange);
        FriendHeads.removeListener(onChange);
        Backdrop.removeOwnerListener(onGlass);
        Toolkit.getDefaultToolkit().removeAWTEventListener(outside);
        panel.stop();
        dropOverlay();
        if (panel.getParent() != null) panel.getParent().remove(panel);
        super.removeNotify();
    }

    /** Розгорнути чи згорнути (remember: запам'ятати вибір). Вікно не змінює розміру. */
    void setOpen(boolean want, boolean remember) {
        if (remember) LauncherPrefs.set(PREF_OPEN, want);
        if (want == open) return;
        open = want;
        final long clicked = System.nanoTime();
        movedOnce = true;
        if (want) {
            strip.hold(); // язичок лишається висунутим зверху, панель їде з-під нього
            showOverlay();
            Community.markSeen();
        } else {
            panel.chat.leave();
        }
        refresh();
        if (want) fit();
        animate(want);
        animPrep = (System.nanoTime() - clicked) / 1e6;
        Community.setChatOpen(want);
        if (want) panel.reopened();
    }

    private final ComponentAdapter overlayFit = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            placeOverlay();
        }

        @Override
        public void componentMoved(ComponentEvent e) {
            placeOverlay();
        }
    };

    private void showOverlay() {
        if (overlay) return;
        overlay = true;
        attach();
        panel.setVisible(true);
        frame.getLayeredPane().addComponentListener(overlayFit);
        if (panel.glassOld) panel.makeGlass();
        placeOverlay();
        SwingUtilities.invokeLater(this::placeOverlay); // після першої розкладки вікна
    }

    /*
     * 18.12.2026 (гаммер: «зроби плавнішим свайп вікна чату, воно зараз наче в 3 фпс йде»). Заміри в тестовому лаунчері:
     * кадр малюється за 4-20 мс, але Swing Timer на Windows тикає кроком ~15 мс і з пропусками до 46 мс, тож за 240 мс
     * було лише ~11 кроків, а кубічна крива проходила більшу частину шляху за перші 3-4 з них. Тепер окремий потік
     * будить крок кожні ~6 мс (короткий sleep на Windows точний), крок малюється відразу (paintImmediately), а не
     * колись потім, і кадрів за ту саму анімацію ~40.
     */
    private volatile int animGen;

    /** Плавно виїхати чи заїхати (кубічне сповільнення наприкінці). */
    private void animate(boolean to) {
        animTo = to;
        animFrom = anim;
        animDone = 0;
        animLast = System.nanoTime();
        animStart = animLast;
        animFrames = 0;
        animMax = 0;
        animFirst = -1;
        animSum = 0;
        animPlace = animPanel = Mirror.spent = 0;
        mingling = false;
        panel.takeShot();
        holdGround();
        moving = true;
        final int gen = ++animGen;
        final long stepNs = com.gummer.launcher.look.Pacer.frameNs(frame);
        Thread t = new Thread(() -> {
            final boolean[] done = {false};
            long next = System.nanoTime();
            while (!done[0] && gen == animGen) {
                try {
                    SwingUtilities.invokeAndWait(() -> {
                        if (gen == animGen) done[0] = step();
                        else done[0] = true;
                    });
                    // 19.12.2026: крок під кадр монітора з точним очікуванням (Pacer.waitUntil), а не sleep(6), що спав ~9,5 мс
                    next += stepNs;
                    if (next > System.nanoTime()) com.gummer.launcher.look.Pacer.waitUntil(next);
                    else next = System.nanoTime();
                } catch (InterruptedException e) {
                    return;
                } catch (java.lang.reflect.InvocationTargetException e) {
                    log.log(Level.WARNING, "Community dock animation failed", e.getCause());
                    return;
                }
            }
        }, "community-dock-anim");
        t.setDaemon(true);
        t.start();
    }

    /** Вікно під панеллю на час руху: теж картинкою (у Бібліотеці воно малювалось 3-7 мс на кадр). */
    private com.gummer.launcher.look.Stills beneath;
    /** Плашка сховалась чи повернулась: цю ділянку картинки вікна перемалювати (раз за рух, а не в кожному кадрі). */
    private Rectangle groundChanged;

    private void groundChanged(Component plate) {
        if (beneath == null) return;
        Rectangle r = SwingUtilities.convertRectangle(plate.getParent(), plate.getBounds(), beneath.component());
        r.grow(2, 2);
        groundChanged = groundChanged == null ? r : groundChanged.union(r);
    }

    private void holdGround() {
        com.gummer.launcher.look.Stills s = com.gummer.launcher.look.Stills.of(frame.getContentPane());
        if (s == null || s.on()) return; // фон саме перетікає: його картинки і так у ділі
        if (s.hold()) beneath = s;
    }

    /** Один кадр; true, коли анімація дійшла до кінця. */
    private boolean step() {
        // кадр, що забарився, не перестрибує шлях: рух просто триває трохи довше
        long tick = System.nanoTime();
        try {
            return stepTimed(tick);
        } finally {
            double ms = (System.nanoTime() - tick) / 1e6;
            animFrames++;
            animMax = Math.max(animMax, ms);
            animSum += ms;
            if (animFirst < 0) animFirst = ms;
        }
    }

    /*
     * 18.12.2026 (гаммер: «після увімкнення лаунчера перший клац по "чати і онлайн" все одно має трішки менше фпс»):
     * рядок у лозі на кожен рух панелі, щоб перше відкриття можна було порівняти з наступними цифрами, а не на око.
     */
    private long animStart;
    private int animFrames, animCount;
    private double animMax, animFirst, animSum;
    /** Куди йде кадр, нс: розстановка, сама панель (решта малювання це вікно під нею). */
    private long animPlace, animPanel;
    /** Скільки мс від клацу до початку руху. */
    private double animPrep;

    private void logAnim() {
        animCount++;
        log.info(String.format(java.util.Locale.ROOT, "Community dock %s #%d: %d frames in %d ms, paint avg %.1f ms, first %.1f ms, longest %.1f ms (prep %.0f, place %.1f, panel %.1f, chips %.1f)",
                animTo ? "open" : "close", animCount, animFrames, (System.nanoTime() - animStart) / 1000000L, animFrames > 0 ? animSum / animFrames : 0, animFirst, animMax,
                animPrep, animPlace / 1e6 / Math.max(1, animFrames), animPanel / 1e6 / Math.max(1, animFrames), Mirror.spent / 1e6 / Math.max(1, animFrames)));
    }

    private boolean stepTimed(long tick) {
        animDone += Math.min(24, (tick - animLast) / 1e6);
        animLast = tick;
        double t = Math.min(1, animDone / ANIM_MS);
        double e = com.gummer.launcher.look.Pacer.ease(t); // 19.12.2026: м'якша крива замість кубічної
        int was = motionLeft();
        anim = animFrom + ((animTo ? 1 : 0) - animFrom) * e;
        // 19.12.2026: останні ~80 мс панель зсувається менше ніж на піксель (хвіст кривої), і язичок чекав на місці:
        // видима пауза. Тепер він рушає додому, коли панелі лишилось кілька пікселів, рухи зливаються в один
        if (!animTo && e >= 0.975 && !strip.letGo) strip.release(); // 19.12.2026: за положенням, а не за часом (інша крива)
        long placing = System.nanoTime();
        placeOverlay();
        animPlace += System.nanoTime() - placing;
        if (beneath != null && beneath.holding()) { // 19.12.2026: під панеллю міг початись перехід сторінки, він сам
            if (groundChanged != null) beneath.refresh(groundChanged);
            beneath.alpha(0f);
        }
        groundChanged = null;
        int now = motionLeft();
        // перемалювати одразу смугу від лівіших плашок (копії акаунта і скінів) до правого краю
        JLayeredPane lp = frame.getLayeredPane();
        int x = Math.max(0, Math.min(was, now) - 2);
        Rectangle drawn = new Rectangle(x, 0, lp.getWidth() - x, lp.getHeight());
        com.gummer.launcher.look.Stills.frame(() -> lp.paintImmediately(drawn));
        cleanDrawn(lp, drawn);
        if (t >= 1) {
            if (!animTo) dropOverlay();
            else settled();
            logAnim();
            return true;
        }
        return false;
    }

    /*
     * 18.12.2026 (гаммер: перший клац по «Чат і онлайн» з меншим FPS). Заміряно: setBounds панелі і repaint копій плашок
     * на кожному кроці замовляли Swing ще одне малювання тієї самої смуги, яку крок щойно намалював сам
     * (paintImmediately), і між кроками EDT малював її вдруге (RepaintManager.paintDirtyRegions): 19-21 кадр на
     * першому русі проти 25-28 далі. Замовлення, що повністю лежать у вже намальованому, знімаються; ширші (інша частина
     * вікна) лишаються, Swing їх намалює як завжди.
     */
    private void cleanDrawn(JLayeredPane lp, Rectangle drawn) {
        RepaintManager rm = RepaintManager.currentManager(lp);
        cleanIfInside(rm, lp, drawn, lp);
        cleanIfInside(rm, panel, drawn, lp);
        for (Component c : lp.getComponentsInLayer(JLayeredPane.PALETTE_LAYER)) {
            if (c instanceof Mirror) cleanIfInside(rm, (JComponent) c, drawn, lp);
        }
    }

    private static void cleanIfInside(RepaintManager rm, JComponent c, Rectangle drawn, JLayeredPane lp) {
        Rectangle d = rm.getDirtyRegion(c);
        if (d == null || d.isEmpty()) return;
        // 19.12.2026: панель заходить за правий край вікна, а там малювати нема чого: без перетину замовлення не знімалось,
        // і Swing малював ту саму смугу ще раз між кадрами
        if (drawn.contains(SwingUtilities.convertRectangle(c, d, lp).intersection(new Rectangle(0, 0, lp.getWidth(), lp.getHeight())))) rm.markCompletelyClean(c);
    }

    /** Рух скінчився: усе, що чекало. */
    private void settled() {
        moving = false;
        panel.dropShot();
        if (beneath != null) {
            com.gummer.launcher.look.Stills s = beneath;
            beneath = null;
            if (s.holding()) s.end();
            s.component().repaint();
        }
        if (refreshAfter) {
            refreshAfter = false;
            refresh();
        }
        if (overlay && panel.glassOld) panel.glassLater();
    }

    /** Ширина, на яку зліва від краю панелі можуть стояти копії плашок акаунта і скінів. */
    private static final int MIRROR_SPAN = 420;

    /**
     * 19.12.2026 (гаммер: «зроби ще плавніший виїзд а заїзд "чатів"»): ліва межа того, що рухається (панель і копії
     * плашок). Раніше кожен кадр перемальовував ще й 420 px ліворуч від панелі на всю висоту вікна, навіть коли копій там
     * немає: у Бібліотеці кадр малювався 5-7,6 мс і впирався в це.
     */
    private int motionLeft() {
        int x = overlayLeft();
        for (Component c : frame.getLayeredPane().getComponentsInLayer(JLayeredPane.PALETTE_LAYER)) {
            if (c instanceof Mirror && c.isVisible()) x = Math.min(x, c.getX());
        }
        return x;
    }

    private int overlayLeft() {
        JLayeredPane lp = frame.getLayeredPane();
        Container content = frame.getContentPane();
        Rectangle cp = SwingUtilities.convertRectangle(content.getParent(), content.getBounds(), lp);
        return cp.x + cp.width - STRIP_W - (int) Math.round(PANEL_W * anim);
    }

    private void placeOverlay() {
        List<JComponent> shift = new ArrayList<JComponent>();
        collect(frame.getContentPane(), shift);
        JLayeredPane lp = frame.getLayeredPane();
        Container content = frame.getContentPane();
        Rectangle cp = SwingUtilities.convertRectangle(content.getParent(), content.getBounds(), lp);
        /*
         * 19.12.2026, тест гаммера (3): «коли чат і спільнота заїжджають назад, видно, що вони не частина язичка, вони
         * їдуть над язичком». Тепер як шухляда: правий край панелі біля лівого краю язичка, язичок (висунута копія Lift)
         * зверху, панель виїжджає з-під нього і туди ж заїжджає. Скло під панеллю знімалось саме з цього місця
         * (без смуги), тож тепер воно ще й точно збігається з тлом.
         */
        int px = cp.x + cp.width - STRIP_W - (int) Math.round(PANEL_W * anim);
        if (overlay) {
            Rectangle want = new Rectangle(px, cp.y, PANEL_W, cp.height);
            if (want.height != panel.glassH) {
                panel.glassOld = true;
                panel.glassLater();
            }
            if (!want.equals(panel.getBounds())) {
                panel.setBounds(want);
                panel.validate();
            }
        }
        // акаунт і скіни, які панель накрила б: замість них копії ліворуч від панелі (разом, на однакову відстань).
        // Самі плашки лишаються в своїй розкладці невидимими (місце за ними зберігається), бо в Liquid Glass вони
        // у вузькому блоці справа і зсунуті просто обрізались би.
        int dx = 0;
        if (overlay) {
            for (JComponent c : shift) {
                if (!shown(c.getParent())) continue;
                Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), lp);
                if (r.x + r.width > px && r.y < panel.getY() + panel.getHeight()) dx = Math.max(dx, r.x + r.width + 8 - px);
            }
        }
        for (JComponent c : shift) {
            Mirror m = (Mirror) c.getClientProperty(MIRROR);
            if (dx > 0 && shown(c.getParent())) {
                if (m == null) {
                    m = new Mirror(c);
                    c.putClientProperty(MIRROR, m);
                    lp.add(m, Integer.valueOf(JLayeredPane.PALETTE_LAYER));
                }
                Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), lp);
                // 19.12.2026: копія з тлом (Бібліотека) закриває і щілину до наступної копії чи до панелі, інакше
                // крізь неї видно шматок кнопки під копіями
                int extra = 0;
                if (c.getClientProperty(PLATE) != null) {
                    int next = px + dx;
                    for (JComponent o : shift) {
                        if (o == c || !shown(o.getParent())) continue;
                        Rectangle q = SwingUtilities.convertRectangle(o.getParent(), o.getBounds(), lp);
                        if (q.x >= r.x + r.width && Math.abs(q.y - r.y) < r.height) next = Math.min(next, q.x);
                    }
                    extra = Math.max(0, Math.min(40, next - r.x - r.width));
                }
                m.extra = extra;
                m.setBounds(r.x - dx, r.y, r.width + extra, r.height);
                if (c.isVisible()) {
                    c.setVisible(false);
                    groundChanged(c);
                }
                m.repaint();
            } else if (m != null) {
                Rectangle mb = m.getBounds();
                lp.remove(m);
                c.putClientProperty(MIRROR, null);
                c.setVisible(true);
                groundChanged(c);
                lp.repaint(mb); // лише місце копії (плашка під нею перемалюється сама)
            }
        }
    }

    /**
     * Копія плашки акаунта чи скінів поруч з розгорнутою панеллю: малює саму плашку і передає їй мишу, тож клік,
     * наведення і підказка ті самі.
     */
    private static final class Mirror extends JComponent {
        static long spent;
        private final JComponent src;
        private final Timer tick;
        /** Ширина тла праворуч від самої плашки (щілина до сусідньої копії), px. */
        int extra;

        Mirror(final JComponent src) {
            this.src = src;
            setCursor(src.getCursor());
            MouseAdapter fwd = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) { pass(e); }
                @Override
                public void mouseReleased(MouseEvent e) { pass(e); }
                @Override
                public void mouseClicked(MouseEvent e) { pass(e); }
                @Override
                public void mouseEntered(MouseEvent e) { pass(e); }
                @Override
                public void mouseExited(MouseEvent e) { pass(e); }
                @Override
                public void mouseMoved(MouseEvent e) { pass(e); }
            };
            addMouseListener(fwd);
            addMouseMotionListener(fwd);
            ToolTipManager.sharedInstance().registerComponent(this);
            // текст плашки міняється (вхід, нік, скін): перемальовувати раз на пів секунди, поки копія на екрані
            tick = new Timer(500, e -> repaint());
        }

        private void pass(MouseEvent e) {
            src.dispatchEvent(new MouseEvent(src, e.getID(), e.getWhen(), e.getModifiersEx(), e.getX(), e.getY(),
                    e.getClickCount(), e.isPopupTrigger(), e.getButton()));
            repaint();
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            return src.getToolTipText();
        }

        /*
         * 19.12.2026, тест гаммера (117, Бібліотека): «змінити скін прозора кнопка, коли я відкриваю панель, я бачу кнопки
         * під нею (налаштування, підтримка)». Копія стоїть ліворуч від краю панелі поверх інших кнопок верхнього рядка;
         * плашка з PLATE (Бібліотека) підкладає під неї непрозоре тло того, що лежить під оригіналом.
         */
        private void plate(Graphics g) {
            if (src.getClientProperty(PLATE) == null) return;
            Color bg = null;
            for (Component k = src.getParent(); k != null && bg == null; k = k.getParent())
                if (k.isOpaque() && k.getBackground() != null) bg = k.getBackground();
            if (bg == null) bg = UIManager.getColor("Panel.background");
            if (bg == null) return;
            Graphics2D p = (Graphics2D) g.create();
            try {
                p.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                p.setColor(new Color(bg.getRGB()));
                p.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            } finally {
                p.dispose();
            }
        }

        @Override
        public void addNotify() {
            super.addNotify();
            tick.start();
        }

        @Override
        public void removeNotify() {
            tick.stop();
            super.removeNotify();
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (src.getWidth() != getWidth() - extra || src.getHeight() != getHeight()) src.setSize(getWidth() - extra, getHeight());
            long t = System.nanoTime();
            Graphics g2 = g.create();
            try {
                plate(g2);
                src.print(g2); // не paint: той з подвійним буфером малював плашку ще й у кутку вікна
            } finally {
                g2.dispose();
                spent += System.nanoTime() - t;
            }
        }
    }

    /**
     * Видимий разом з усіма батьками до кореня вікна. Не {@code isShowing()}: розкладка вікна йде ще до показу, і
     * тоді панель лишалась би на всю висоту, а плашки під нею.
     */
    private boolean shown(Component c) {
        for (Component k = c; k != null && k != frame.getRootPane(); k = k.getParent()) if (!k.isVisible()) return false;
        return c != null;
    }

    private void collect(Component c, List<JComponent> shift) {
        if (c == this) return;
        if (c instanceof JComponent) {
            JComponent j = (JComponent) c;
            boolean s = j.getClientProperty(SHIFT) != null;
            if (s) shift.add(j);
            if (s && j.getClientProperty("gc.dockHooked") == null) {
                j.putClientProperty("gc.dockHooked", Boolean.TRUE);
                j.addComponentListener(overlayFit);
            }
        }
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) collect(k, shift);
    }

    private void dropOverlay() {
        animGen++; // зупинити анімацію, якщо йде
        anim = 0;
        if (!overlay) return;
        overlay = false;
        JLayeredPane lp = frame.getLayeredPane();
        lp.removeComponentListener(overlayFit);
        Rectangle was = panel.getBounds();
        panel.setVisible(false); // лишається в вікні готовою до наступного разу
        settled();
        strip.release();
        // 19.12.2026 (плавність): лише місце панелі, а не все вікно 2560x1440 (~60 мс, видимий пропуск у кінці руху)
        lp.repaint(was);
        placeOverlay(); // плашки на своє місце
    }

    private void refresh() {
        strip.repaint();
        strip.placeLift(); // висунута копія теж з новим числом
        panel.refresh();
    }

    // ------------------------------------------------------------------ смуга (згорнуто)

    /*
     * 19.12.2026 (гаммер: «наводиш курсор на "чат і онлайн", і він трішки виїздить (ПЛАВНО), відводиш - заїздить назад»):
     * язичок під мишею плавно виїздить ліворуч на SLIDE пікселів і трохи світлішає, за 160 мс туди і назад.
     * 19.12.2026 ~02:27 (гаммер: «їде тільки текст, сама полоска нікуди не їде»): їде вся смуга. Своє місце в колонці
     * вона не міняє (вміст вікна не стрибає), а над вікном у шарі PALETTE_LAYER з'являється її копія {@link Lift},
     * зсунута ліворуч, з тінню зліва; кліків вона не ловить, їх отримує смуга під нею.
     */
    private final class Strip extends JComponent {
        private static final int SLIDE = 8;
        private static final long SLIDE_NS = 160_000_000L;
        private float shown; // 0 сховано, 1 виїхав
        private float from;
        private boolean want;
        /** Панель заїжджає, язичок уже їде додому (див. stepTimed). */
        boolean letGo = true;
        private long since;
        private Lift lift;

        @Override
        public void repaint(long tm, int x, int y, int w, int h) {
            super.repaint(tm, x, y, w, h);
            if (lift != null) {
                lift.cache = null;
                lift.repaint();
            }
        }

        Strip() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(tr("community.stripTip"));
        }

        void hover(boolean on) {
            if (overlay && !letGo) return; // поки панель на екрані, язичок висунутий; release() вирішить
            if (on == want) return;
            want = on;
            from = shown;
            since = System.nanoTime();
            slide();
        }

        /** Панель виїжджає: язичок висунутий до кінця, без руху (якщо миша вже навела, він і так висунутий). */
        void hold() {
            letGo = false;
            want = true;
            shown = 1f;
            com.gummer.launcher.look.Pacer.stop(this);
            placeLift();
        }

        /** Панель заїхала: язичок плавно додому, якщо миша не над ним. */
        void release() {
            if (letGo) return;
            letGo = true;
            want = isShowing() && getMousePosition() != null;
            from = shown;
            since = System.nanoTime();
            slide();
        }

        /** Одразу на місце, без руху. */
        void settle() {
            want = false;
            shown = 0f;
            com.gummer.launcher.look.Pacer.stop(this);
            placeLift();
        }

        /** 19.12.2026 (гаммер: «роби всі»): кадри з кроком монітора (Pacer), а не таймером Swing раз на ~15,6 мс. */
        private void slide() {
            final JLayeredPane lp = frame.getLayeredPane();
            final Rectangle[] at = {null};
            com.gummer.launcher.look.Pacer.startOn("tongue", this, () -> {
                boolean more = slideStep();
                at[0] = lift == null || moving ? new Rectangle() : lift.getBounds(); // поки їде панель, малює вона
                if (lift != null) RepaintManager.currentManager(lift).markCompletelyClean(lift); // намалюється зараз же
                return more;
            }, lp, () -> at[0]);
        }

        private boolean slideStep() {
            float to = want ? 1f : 0f;
            float dur = SLIDE_NS * Math.abs(to - from); // з півдороги назад: пів часу
            float t = dur <= 0f ? 1f : Math.min(1f, (System.nanoTime() - since) / dur);
            float k = 1f - (1f - t) * (1f - t) * (1f - t); // 19.12.2026: назад теж швидкий старт, а не 90 мс на місці
            shown = from + (to - from) * k;
            if (t >= 1f) shown = to;
            placeLift();
            return t < 1f;
        }

        /** Перехід фону: картинка язичка зі старим і новим склом. */
        private java.awt.image.BufferedImage liftOld, liftNew;

        void mingle(boolean after) {
            if (lift == null || !lift.isVisible()) return;
            java.awt.image.BufferedImage img = lift.body(getWidth() + SLIDE, getGraphicsConfiguration().getDefaultTransform().getScaleX());
            if (after) liftNew = img;
            else {
                liftOld = img;
                liftNew = null;
            }
        }

        void mingleEnd() {
            liftOld = liftNew = null;
        }

        /** Плавний вихід і м'яка зупинка. */
        float eased() {
            return overlay && !letGo ? 1f : shown;
        }

        /** Копію смуги поставити над її місцем (або сховати, коли смуга вдома). */
        private void placeLift() {
            JLayeredPane lp = frame.getLayeredPane();
            boolean on = (shown > 0f || overlay) && isShowing();
            if (!on) {
                if (lift != null && lift.isVisible()) {
                    lift.setVisible(false);
                    lp.repaint(lift.getBounds());
                }
                return;
            }
            if (lift == null) {
                lift = new Lift();
                lp.add(lift, Integer.valueOf(JLayeredPane.PALETTE_LAYER + 1)); // над панеллю: вона їде з-під язичка
            }
            Point at = SwingUtilities.convertPoint(this, 0, 0, lp);
            Rectangle r = new Rectangle(at.x - SLIDE - Lift.SHADOW, at.y, getWidth() + SLIDE + Lift.SHADOW, getHeight());
            if (!r.equals(lift.getBounds())) lift.setBounds(r);
            if (!lift.isVisible()) lift.setVisible(true);
            lift.repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            paintBody(g, 0f, getWidth());
            g.dispose();
        }

        /**
         * Смуга у g: тло шириною bodyW, вміст по центру getWidth(); e: наскільки виїхала (світліше тло). 19.12.2026 (гаммер:
         * «Частина, що виїжджає, має інший відтінок»): висунута копія ширша на свій зсув і тягнеться до правого краю, бо
         * інакше справа з-під неї визирав оригінал без підсвітки.
         */
        void paintBody(Graphics2D g, float e, int bodyW) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            LookTheme.Palette p = LookTheme.palette();
            if (ground == null || !ground.paintEdge(g, bodyW)) {
                g.setColor(p.surface);
                g.fillRect(0, 0, bodyW, getHeight());
                g.setColor(p.line);
                g.drawLine(0, 0, 0, getHeight());
            }
            if (e > 0f) {
                g.setColor(new Color(255, 255, 255, Math.round(14 * e)));
                g.fillRect(0, 0, bodyW, getHeight());
                g.setColor(new Color(255, 255, 255, Math.round(50 * e)));
                g.fillRect(0, 0, 1, getHeight());
            }
            int cx = getWidth() / 2;
            // онлайн: зелена крапка і число
            Community.Counts c = Community.counts();
            g.setColor(AccountUi.ONLINE);
            g.fillOval(cx - 4, 16, 8, 8);
            g.setFont(getFont().deriveFont(Font.BOLD, 13f));
            String n = c == null ? "…" : String.valueOf(c.launcher);
            FontMetrics fm = g.getFontMetrics();
            g.setColor(p.text);
            g.drawString(n, cx - fm.stringWidth(n) / 2, 42);
            // хмаринка чату
            int y = 62;
            com.gummer.launcher.look.Edge.pill(g, cx - 11, y - 1, 22, 17, 10, null, p.text2, 2.0);
            g.setColor(p.text2);
            g.fillPolygon(new int[]{cx - 5, cx - 1, cx - 7}, new int[]{y + 14, y + 14, y + 20}, 3);
            int unread = Community.unread();
            if (unread > 0) {
                String u = unread > 99 ? "99+" : String.valueOf(unread);
                g.setFont(getFont().deriveFont(Font.BOLD, 10f));
                FontMetrics um = g.getFontMetrics();
                int w = Math.max(16, um.stringWidth(u) + 8);
                g.setColor(p.danger);
                g.fillRoundRect(cx + 2, y - 8, w, 16, 16, 16);
                g.setColor(Color.WHITE);
                g.drawString(u, cx + 2 + (w - um.stringWidth(u)) / 2, y + 4);
            }
            // підпис уздовж смуги
            String label = tr("community.stripLabel");
            g.setFont(getFont().deriveFont(Font.BOLD, 13f));
            FontMetrics lm = g.getFontMetrics();
            AffineTransform at = g.getTransform();
            g.rotate(Math.PI / 2);
            g.setColor(p.text);
            g.drawString(label, 100, -(cx - lm.getAscent() / 2 + 1));
            g.setTransform(at);
        }
    }

    /**
     * Копія смуги, що виїхала ліворуч, над вікном. Над самою смугою миша проходить крізь неї до смуги. 19.12.2026, тест
     * гаммера (149, Бібліотека): «я зміг змінити мову клацнувши на "чат і онлайн" в місці, де під ним була зміна мови»:
     * висунута частина теж пропускала кліки, і їх отримувало те, що під нею. Тепер вона ловить мишу як сама смуга.
     */
    private final class Lift extends JComponent {
        static final int SHADOW = 10;
        /*
         * 19.12.2026 (гаммер: «плавність як в айфоні»): поки панель на екрані, язичок над нею не міняється, а малювався
         * наново на кожному кадрі руху (повернутий підпис, шрифти, скло краю): +3-5 мс на кадр. Тепер раз у фізичних
         * пікселях, кадр його лише копіює. Скидається, коли перемальовується сама смуга (числа, тло, тема).
         */
        java.awt.image.BufferedImage cache;
        private String cacheKey;

        Lift() {
            setOpaque(false);
            setCursor(strip.getCursor());
            setToolTipText(strip.getToolTipText());
            addMouseListener(stripMouse);
        }

        /**
         * Уся зона висунутої частини, поки язичок хоч трохи виїхав (без тіні і без місця над самою смугою). 19.12.2026
         * (тест 149, вдруге): межа йшла за рухом, і поки язичок виїжджав 160 мс, клік по намальованому краю міг
         * дістатись перемикачу мови під ним.
         */
        @Override
        public boolean contains(int x, int y) {
            if (strip.eased() <= 0f) return false;
            return y >= 0 && y < getHeight() && x >= SHADOW && x < SHADOW + Strip.SLIDE;
        }

        /** Висунутий язичок шириною w у фізичних пікселях. */
        private BufferedImage body(int w, double sc) {
            BufferedImage img = new BufferedImage(com.gummer.launcher.look.DevicePixels.px(w, sc),
                    com.gummer.launcher.look.DevicePixels.px(getHeight(), sc), BufferedImage.TYPE_INT_ARGB);
            Graphics2D ig = img.createGraphics();
            try {
                ig.scale(sc, sc);
                ig.setFont(strip.getFont());
                strip.paintBody(ig, 1f, w);
            } finally {
                ig.dispose();
            }
            return img;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            float e = strip.eased();
            if (e <= 0f) return;
            Graphics2D g = (Graphics2D) g0.create();
            try {
                int x = SHADOW + Strip.SLIDE - Math.round(Strip.SLIDE * e);
                // м'яка тінь зліва від смуги, що виїхала (на панелі ні: там вона продовження язичка)
                for (int i = 0; i < SHADOW && !(overlay && !strip.letGo); i++) {
                    g.setColor(new Color(0, 0, 0, Math.round(e * 6f * (i + 1) / SHADOW)));
                    g.fillRect(x - SHADOW + i, 0, 1, getHeight());
                }
                int w = getWidth() - x; // до правого краю: оригінал під копією не визирає
                if (overlay && !strip.letGo && com.gummer.launcher.look.DevicePixels.plain(g.getTransform())) {
                    double sc = com.gummer.launcher.look.DevicePixels.scale(g);
                    if (strip.liftOld != null && strip.liftNew != null) { // фон перетікає: язичок разом з ним
                        com.gummer.launcher.look.DevicePixels.draw(g, strip.liftOld, x, 0, w, getHeight());
                        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, com.gummer.launcher.look.Stills.guestAlpha()))));
                        com.gummer.launcher.look.DevicePixels.draw(g, strip.liftNew, x, 0, w, getHeight());
                        return;
                    }
                    String key = w + "x" + getHeight() + "@" + sc;
                    if (cache == null || !key.equals(cacheKey)) {
                        cache = body(w, sc);
                        cacheKey = key;
                    }
                    com.gummer.launcher.look.DevicePixels.draw(g, cache, x, 0, w, getHeight());
                    return;
                }
                g.translate(x, 0);
                g.clipRect(0, 0, w, getHeight());
                strip.paintBody(g, e, w);
            } finally {
                g.dispose();
            }
        }
    }

    // ------------------------------------------------------------------ панель (розгорнуто)

    private final class Panel extends JPanel {
        private final JLabel countsLabel = new JLabel();
        private final CardLayout cards = new CardLayout();
        private final JPanel body = new JPanel(cards);
        private final ChatView chat = new ChatView();
        private final OnlineView online = new OnlineView();
        /** 18.12.2026 (гаммер: «стиль "аккаунт на гк"»): ті самі «таблетки» розділів, що у вікні акаунта. */
        private final AccountUi.Pills tabs = new AccountUi.Pills(i -> show(i == 0 ? "chat" : "online"));
        private final DockUi.Round meBtn, mailBtn, friendsBtn;
        private String meKey;

        Panel() {
            super(new BorderLayout());
            // 19.12.2026 (тест 149, втретє: «Проклацаю кілька разів і міняю мову через шторку чату»): Swing віддає клік
            // найглибшому компоненту, який слухає мишу, а панель і її написи не слухали, тож клік по порожньому місцю чи
            // тексту панелі проходив крізь неї до перемикача мови (і будь-чого іншого) під нею. Порожній слухач робить
            // панель непрозорою для миші; кнопки і поля всередині ловлять своє, як і раніше
            MouseAdapter swallow = new MouseAdapter() {
            };
            addMouseListener(swallow);
            addMouseMotionListener(swallow);
            LookTheme.Palette p = LookTheme.palette();
            setOpaque(true);
            setBackground(p.surface);
            setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, p.glass() ? DockUi.alpha(Color.WHITE, 30) : p.line));
            JLabel title = LookUi.title(tr("community.title"), 17f);
            countsLabel.setForeground(p.text2);
            countsLabel.setFont(countsLabel.getFont().deriveFont(12f));
            countsLabel.setIcon(dot(AccountUi.ONLINE, 8));
            countsLabel.setIconTextGap(6);
            // 18.12.2026 (гаммер: «клац по своїй іконці ніку в чаті має відкривати "аккаунт на гаммеркрафті", вкладку "мій
            // аккаунт"»); листи і друзі з лічильником: непрочитані повідомлення і заявки в друзі
            meBtn = new DockUi.Round(null, 32, null, tr("friends.tabAccount"), null, () -> ServerAccountDialog.openTab(0));
            mailBtn = new DockUi.Round(new FunIcon(FunIcon.Kind.MAIL, 18), 32, null, tr("community.openMessages"), CommunityDock::newMail,
                    () -> ServerAccountDialog.openTab(4));
            friendsBtn = new DockUi.Round(new FunIcon(FunIcon.Kind.FRIENDS, 20), 32, null, tr("community.openFriends"), CommunityDock::newRequests,
                    () -> ServerAccountDialog.openTab(newRequests() > 0 ? 2 : 1));
            DockUi.Round fold = new DockUi.Round(new Chevron(), 32, null, tr("community.fold"), null, () -> setOpen(false, true));
            JPanel btns = new JPanel(new MigLayout("insets 0, gap 4 0, hidemode 3", "", ""));
            btns.setOpaque(false);
            btns.add(meBtn, "gapright 4"); // без входу в акаунт її немає, решта стоїть на своїх місцях праворуч
            btns.add(mailBtn);
            btns.add(friendsBtn);
            btns.add(fold);
            JPanel head = new JPanel(new BorderLayout(6, 0));
            head.setOpaque(false);
            // 19.12.2026 (тест 1.46, гаммер: «Опусти трішки чат, бо налізає на скін»): голова скіна вища за кнопки, і рядок
            // «N в лаунчері, з них M у грі» стояв впритул під нею: він і все нижче на 8 px далі
            head.setBorder(new EmptyBorder(14, 14, 8, 10));
            countsLabel.setBorder(new EmptyBorder(8, 0, 0, 0));
            head.add(title, BorderLayout.CENTER);
            head.add(btns, BorderLayout.EAST);
            // лічильник окремим рядком на всю ширину: поруч з чотирма кнопками він обрізався
            head.add(countsLabel, BorderLayout.SOUTH);
            tabs.add(FunIcon.Kind.CHAT, tr("community.tabChat"));
            tabs.add(FunIcon.Kind.GLOBE, tr("community.tabOnline"), true);
            tabs.setBorder(null);
            JPanel tabRow = new JPanel(new BorderLayout());
            tabRow.setOpaque(false);
            tabRow.setBorder(new EmptyBorder(0, 12, 8, 12));
            tabRow.add(tabs, BorderLayout.CENTER);
            JPanel north = new JPanel(new BorderLayout());
            north.setOpaque(false);
            north.add(head, BorderLayout.NORTH);
            north.add(tabRow, BorderLayout.SOUTH);
            add(north, BorderLayout.NORTH);
            body.setOpaque(false);
            body.add(chat, "chat");
            body.add(online, "online");
            add(body, BorderLayout.CENTER);
            tabs.select(0);
        }

        // ---- скло: розмитий шматок самого вікна під панеллю, як під діалогами. Картинка одна на відкриття; під час
        // анімації вона стоїть на місці, а панель по ній їде, тож кадр лише копіює пікселі.
        private BufferedImage glass;
        private int glassH;
        /** Фон під склом змінився, відколи його знято. */
        private boolean glassOld = true;
        /** Панель знову відкрили: список онлайн, якщо він на екрані, освіжити одразу. */
        void reopened() {
            if (online.timer != null) online.load();
        }

        private final Timer glassTimer = new Timer(60, e -> makeGlass());

        {
            glassTimer.setRepeats(false);
        }

        void glassLater() {
            if (overlay && !moving) glassTimer.restart(); // посеред руху ні: settled() покличе сам
        }

        void makeGlass() {
            Container c = frame.getContentPane();
            if (!LookTheme.palette().glass() || LookTheme.LITE || !(c instanceof JComponent) || c.getWidth() <= PANEL_W || !frame.isShowing() && !preparing) {
                if (overlay && !frame.isShowing()) return; // ще до показу вікна: placeOverlay покличе після розкладки
                glass = null;
                glassOld = false;
                glassH = getHeight();
                return;
            }
            try {
                double ds = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
                glass = Backdrop.glass((JComponent) c, new Rectangle(Math.max(0, c.getWidth() - STRIP_W - PANEL_W), 0, PANEL_W, c.getHeight()), ds); // без темної смуги згорнутої спільноти
                glassH = c.getHeight();
                glassOld = false;
            } catch (RuntimeException e) {
                glass = null; // без скла: суцільне тло
            }
            repaint();
        }

        /*
         * 19.12.2026 (гаммер: «перше відкриття бокової панелі чатів після запуску не таке плавне, особливо якщо відкрити
         * одразу після запуску»). Заміряно клацом через 100 мс після показу вікна: 17 кадрів проти ~31 далі, і вся різниця
         * в малюванні самої панелі (9,9 мс проти 4,8): кожен кадр заново малював увесь чат, а код малювання ще не
         * розігнаний JIT. Розігрів не допомагав тому, хто клацнув раніше за нього. Тепер панель малюється один раз перед
         * рухом у прискорену картинку, а кадр лише зсуває її.
         * 18.12 так уже пробували, і текст у кінці стрибав шириною. Щоб пікселі були ті самі, що і наживо (проба
         * -Dgc.probeShot=true), картинка мусить бути: VolatileImage у логічних px (масштаб 125% вона має сама), з тим
         * самим дробовим зсувом і НЕПРОЗОРА: на прозорій Java вимикає ClearType, літери інші. Тому скло їде разом з панеллю.
         */
        private final com.gummer.launcher.look.Still shot = new com.gummer.launcher.look.Still(), shotNew = new com.gummer.launcher.look.Still();

        /** Зняти вміст для руху. Без картинки (відеопам'ять) кадри малюють панель наживо. */
        void takeShot() {
            take(shot);
            shotNew.drop();
        }

        private void take(com.gummer.launcher.look.Still to) {
            double keep = anim;
            anim = 1; // скло так, як воно лежить під відкритою панеллю
            try {
                to.take(this, home(), g -> super.paint(g));
            } finally {
                anim = keep;
            }
        }

        /** Де панель стоїть відкрита, відносно кореневої панелі вікна (логічні px). */
        private Point home() {
            Container c = frame.getContentPane();
            return SwingUtilities.convertPoint(c, c.getWidth() - STRIP_W - PANEL_W, 0, SwingUtilities.getRootPane(frame.getLayeredPane()));
        }

        /** Проба -Dgc.probeShot=true: панель наживо і з картинки, скільки пікселів різні. */
        void compareShot() {
            takeShot();
            log.info("Shot probe: " + com.gummer.launcher.look.Still.compare(this, home(), g -> super.paint(g), g -> shot.draw(g, this, 1f), java.util.Collections.<Rectangle>emptyList()));
            dropShot();
        }

        void dropShot() {
            shot.drop();
            shotNew.drop();
        }

        private boolean paintShot(Graphics g) {
            if (moving || rehearsing) return shot.draw(g, this, 1f);
            if (!mingling) return false;
            if (com.gummer.launcher.look.Stills.inFrame()) {
                float k = com.gummer.launcher.look.Stills.guestAlpha();
                return shot.drawWith(shotNew, g, this, k);
            }
            mingling = false; // панель змінилась посеред переходу фону: решта наживо
            dropShot();
            return false;
        }

        @Override
        public void paint(Graphics g) {
            long t = System.nanoTime();
            if (!paintShot(g)) super.paint(g);
            animPanel += System.nanoTime() - t;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (glass == null) {
                super.paintComponent(g0);
                return;
            }
            Graphics2D g = (Graphics2D) g0.create();
            DevicePixels.draw(g, glass, (int) Math.round(PANEL_W * anim) - PANEL_W, 0, PANEL_W, getHeight());
            g.dispose();
        }

        void show(String which) {
            cards.show(body, which);
            if ("online".equals(which)) online.start();
            else online.stop();
        }

        void stop() {
            glassTimer.stop();
            online.stop();
        }

        void refresh() {
            Community.Counts c = Community.counts();
            countsLabel.setText(c == null ? tr("community.countsWait") : tr("community.counts", c.launcher, c.game));
            tabs.setBadge(1, c == null ? 0 : c.launcher, null, AccountUi.ONLINE);
            ServerAccount.Login l = ServerAccount.saved();
            meBtn.setVisible(l != null);
            mailBtn.repaint();
            friendsBtn.repaint();
            if (l != null) {
                PlayerCard.isMod(); // відповідь сервера потрібна ще до першого меню чи картки
                Friends.State st = Friends.state();
                String av = st == null ? "" : st.avatar, key = l.nick + "|" + l.uuid + "|" + av;
                if (!key.equals(meKey)) {
                    meKey = key;
                    meBtn.setIcon(new AccountUi.Avatar(l.nick, 30, null, false, l.uuid, av));
                }
            }
            chat.refresh();
            if (open && isShowing()) Community.markSeen();
        }
    }

    /** Непрочитані особисті повідомлення (лічильник на конверті). */
    static int newMail() {
        Friends.State st = Friends.state();
        return st == null || ServerAccount.saved() == null ? 0 : st.unreadMessages();
    }

    /** Заявки в друзі, на які ще не відповів (лічильник на друзях). */
    static int newRequests() {
        Friends.State st = Friends.state();
        return st == null || ServerAccount.saved() == null ? 0 : st.incoming.size();
    }

    /** Стрілка «згорнути» вправо. */
    private static final class Chevron implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(LookTheme.palette().text2);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < 2; i++) g.drawPolyline(new int[]{x + 1 + i * 6, x + 5 + i * 6, x + 1 + i * 6}, new int[]{y + 2, y + 6, y + 10}, 3);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 13;
        }

        @Override
        public int getIconHeight() {
            return 12;
        }
    }

    // ------------------------------------------------------------------ чат

    private final class ChatView extends JPanel {
        private final ChatRows list = new ChatRows();
        private final JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        private final JTextField input = new JTextField();
        private final DockUi.Round send = new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 20), 38, LookTheme.palette().accent, tr("community.send"), null, this::doSend);
        private final JButton login = new JButton(tr("community.loginToWrite"));
        // 18.12.2026: емодзі і «Поділитись збіркою» біля поля вводу
        private final JButton emoji = Emoji.picker(input);
        private final JButton share = BuildShare.button(tag -> sendText(tag, false));
        private final JLabel status = new JLabel(" ");
        private final JPanel bottom = new JPanel(new BorderLayout(6, 4));
        private long shownLast = -1, shownFirst = 0;
        /** Готові рядки за id: незмінене повідомлення не будується наново (19.12.2026, плавність). */
        private java.util.Map<Long, MsgRow> rowCache = new java.util.HashMap<Long, MsgRow>();
        private int shownCount = -1, shownVersion = -1;
        private boolean sending;
        private Boolean wasLogged;
        // 18.12.2026: відповідь з цитатою (смужка над полем вводу), закріплене згори, історія при прокрутці вгору
        private Community.Message replyTo;
        private final JPanel replyBar = new DockUi.Box(new BorderLayout(6, 0), DockUi.alpha(Color.WHITE, 18), 14, LookTheme.palette().accentText);
        private final JPanel replyText = new JPanel(new BorderLayout());
        private final JPanel pinBar = new DockUi.Box(new BorderLayout(8, 0), DockUi.alpha(LookTheme.palette().accentText, 34), 14, LookTheme.palette().accentText);
        private final JLabel pinLabel = new JLabel();
        private final JButton unpin = flat(new JButton("✕"));
        private JPanel replyWrap;
        private boolean olderBusy;

        ChatView() {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            scroll.getVerticalScrollBar().addAdjustmentListener(e -> {
                if (!e.getValueIsAdjusting() && e.getValue() <= 30 && shownLast > 0) loadOlder();
            });
            add(scroll, BorderLayout.CENTER);
            // закріплене: іконка-шпилька, текст до 3 рядків, у модератора хрестик «Відкріпити»
            pinBar.setBorder(new EmptyBorder(8, 12, 8, 6));
            JLabel pinIcon = FunIcon.label(FunIcon.Kind.PIN, 20);
            pinIcon.setVerticalAlignment(SwingConstants.TOP);
            pinBar.add(pinIcon, BorderLayout.WEST);
            pinLabel.setForeground(p.text);
            pinLabel.setFont(pinLabel.getFont().deriveFont(12.5f));
            pinLabel.setVerticalAlignment(SwingConstants.TOP);
            pinBar.add(pinLabel, BorderLayout.CENTER);
            unpin.setToolTipText(tr("community.pin.remove"));
            unpin.setForeground(p.text3);
            unpin.addActionListener(e -> background(() -> {
                Community.modUnpin();
                return null;
            }, r -> {
            }, CommunityDock::toastError));
            pinBar.add(unpin, BorderLayout.EAST);
            pinBar.setVisible(false);
            JPanel north = new JPanel(new BorderLayout());
            north.setOpaque(false);
            north.setBorder(new EmptyBorder(0, 12, 6, 12));
            north.add(pinBar, BorderLayout.CENTER);
            add(north, BorderLayout.NORTH);
            replyBar.setBorder(new EmptyBorder(5, 12, 5, 2));
            replyText.setOpaque(false);
            replyBar.add(replyText, BorderLayout.CENTER);
            JButton cancelReply = flat(new JButton("✕"));
            cancelReply.setToolTipText(tr("community.reply.cancel"));
            cancelReply.addActionListener(e -> setReply(null));
            replyBar.add(cancelReply, BorderLayout.EAST);
            ((AbstractDocument) input.getDocument()).setDocumentFilter(new Limit(300));
            input.addActionListener(e -> doSend());
            AccountUi.field(input, tr("community.placeholder"));
            // смайлик і «Поділитись збіркою» в самому полі праворуч, тож на текст лишається вся ширина
            JPanel tools = new JPanel(new MigLayout("insets 0 0 0 8, gap 2 0, filly", "", "[center]"));
            tools.setOpaque(false);
            tools.add(emoji);
            tools.add(share);
            input.putClientProperty("JTextField.trailingComponent", tools);
            input.putClientProperty("FlatLaf.style", "arc: 999; margin: 6,12,6,4");
            LookUi.primary(login);
            KidUi.iconButton(login, FunIcon.Kind.UNLOCK);
            login.addActionListener(e -> {
                Runnable r = UiHooks.openAccount;
                if (r != null) r.run();
            });
            status.setForeground(p.text3);
            status.setFont(status.getFont().deriveFont(11.5f));
            JButton rules = flat(new JButton(tr("community.rules")));
            rules.setFont(rules.getFont().deriveFont(11.5f));
            rules.setForeground(p.text2);
            rules.addActionListener(e -> showRules(this));
            JPanel south = new JPanel(new BorderLayout());
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(6, 12, 8, 12));
            JPanel line = new JPanel(new BorderLayout());
            line.setOpaque(false);
            line.add(status, BorderLayout.CENTER);
            line.add(rules, BorderLayout.EAST);
            JPanel replyWrap = new JPanel(new BorderLayout());
            replyWrap.setOpaque(false);
            replyWrap.setBorder(new EmptyBorder(0, 0, 6, 0));
            replyWrap.add(replyBar, BorderLayout.CENTER);
            replyWrap.setVisible(false);
            this.replyWrap = replyWrap;
            south.add(replyWrap, BorderLayout.NORTH);
            south.add(bottom, BorderLayout.CENTER);
            south.add(line, BorderLayout.SOUTH);
            input.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE && replyTo != null) {
                        setReply(null);
                        e.consume();
                    }
                }
            });
            bottom.setOpaque(false);
            add(south, BorderLayout.SOUTH);
            relayoutBottom();
        }

        private void relayoutBottom() {
            boolean logged = ServerAccount.saved() != null;
            if (wasLogged != null && wasLogged == logged) return;
            wasLogged = logged;
            bottom.removeAll();
            if (logged) {
                bottom.add(input, BorderLayout.CENTER);
                bottom.add(send, BorderLayout.EAST);
            } else {
                bottom.add(login, BorderLayout.CENTER);
            }
            bottom.setPreferredSize(new Dimension(10, 38));
            bottom.revalidate();
            bottom.repaint();
        }

        /** Чи стояв чат унизу, коли панель закрили (перше відкриття: так). */
        private boolean low = true;

        void leave() {
            JScrollBar b = scroll.getVerticalScrollBar();
            low = b.getValue() + b.getVisibleAmount() >= b.getMaximum() - 40;
        }

        /** Після розкладки закритої панелі: чат одразу внизу, а не стрибком уже на екрані. */
        void settle() {
            if (!low) return;
            JScrollBar b = scroll.getVerticalScrollBar();
            b.setValue(b.getMaximum());
        }

        void refresh() {
            relayoutBottom();
            refreshPin();
            List<Community.Message> ms = Community.messages();
            long last = ms.isEmpty() ? 0 : ms.get(ms.size() - 1).id;
            long firstId = ms.isEmpty() ? 0 : ms.get(0).id;
            int ver = Community.version();
            if (last == shownLast && ms.size() == shownCount && ver == shownVersion) {
                list.repaint(); // голови скінів могли підвантажитись
                if (!sending) status.setText(Community.chatError() != null ? tr("community.offline") : " ");
                return;
            }
            JScrollBar bar = scroll.getVerticalScrollBar();
            boolean atBottom = shownLast < 0 || bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 40;
            // історія додалась згори: тримати на місці те, що було видно (зсунути на висоту доданого)
            Component anchor = null;
            int anchorY = 0;
            if (!atBottom && list.getComponentCount() > 0) {
                for (Component c : list.getComponents()) {
                    if (c instanceof MsgRow && c.getY() + c.getHeight() > bar.getValue()) {
                        anchor = c;
                        anchorY = c.getY() - bar.getValue();
                        break;
                    }
                }
            }
            final long anchorId = anchor instanceof MsgRow ? ((MsgRow) anchor).id : 0;
            final int keepY = anchorY;
            /*
             * 19.12.2026, тест гаммера (144): «коли ставлю реакцію, нижні повідомлення з'їжджають вниз». Тримався верхній
             * видимий рядок, тож усе, що виросло (рядок реакцій), штовхало нижні вниз. Тепер на місці лишається низ
             * чату (як у месенджерах), а верхній рядок тримається лише тоді, коли згори додалась історія.
             */
            final boolean historyAdded = shownFirst != 0 && firstId != 0 && firstId < shownFirst;
            final int fromBottom = Math.max(0, bar.getMaximum() - bar.getValue() - bar.getVisibleAmount());
            shownFirst = firstId;
            shownLast = last;
            shownCount = ms.size();
            shownVersion = ver;
            List<Component> rows = new ArrayList<Component>(ms.size() + 1);
            if (ms.isEmpty()) {
                if (!Community.chatLoaded() && Community.chatError() == null) rows.add(new DockUi.Dots(tr("community.loading")));
                else rows.add(DockUi.empty(FunIcon.Kind.CHAT, tr(Community.chatError() != null ? "community.offline" : "community.empty")));
            } else if (Community.hasOlder()) {
                rows.add(note(tr("community.olderHint")));
            }
            Community.Message prev = null;
            java.util.Map<Long, MsgRow> next = new java.util.HashMap<Long, MsgRow>();
            for (Community.Message m : ms) {
                // кілька повідомлень підряд від того самого за 5 хвилин: нік і голова лише над першим
                boolean more = prev != null && prev.nick.equals(m.nick) && prev.discord == m.discord && m.at - prev.at < 300;
                String sg = rowSig(m, more);
                MsgRow row = rowCache.get(m.id);
                if (row == null || !sg.equals(row.sig)) {
                    row = new MsgRow(m, more);
                    row.sig = sg;
                }
                next.put(m.id, row);
                rows.add(row);
                prev = m;
            }
            rowCache = next;
            list.show(rows);
            list.revalidate();
            list.repaint();
            // розкладка одразу, і прокрутка стає на місце до першого малювання (без кадру зі зсунутим чатом)
            if (scroll.isDisplayable()) scroll.validate();
            if (atBottom) {
                bar.setValue(bar.getMaximum());
                SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
            } else if (!historyAdded) {
                bar.setValue(Math.max(0, bar.getMaximum() - bar.getVisibleAmount() - fromBottom));
            } else if (anchorId > 0 && firstId > 0) {
                SwingUtilities.invokeLater(() -> {
                    list.validate();
                    for (Component c : list.getComponents()) {
                        if (c instanceof MsgRow && ((MsgRow) c).id == anchorId) {
                            bar.setValue(Math.max(0, c.getY() - keepY));
                            break;
                        }
                    }
                });
            }
        }

        private void refreshPin() {
            Community.Pin pin = Community.pin();
            boolean show = pin != null && !pin.text.isEmpty();
            if (show) {
                pinLabel.setText("<html><div style='width:" + (PANEL_W - 150) + "px'><b>" + esc(tr("community.pin.title")) + "</b><br>"
                        + esc(pin.text) + "</div></html>");
                pinLabel.setToolTipText(tr("community.pin.by", pin.by, time(pin.at)));
                unpin.setVisible(PlayerCard.isMod());
            }
            if (pinBar.isVisible() != show) {
                pinBar.setVisible(show);
                revalidate();
            }
        }

        private void loadOlder() {
            if (olderBusy || !Community.hasOlder()) return;
            olderBusy = true;
            background(Community::loadOlder, n -> olderBusy = false, ex -> olderBusy = false);
        }

        /** 18.12.2026: відповісти на повідомлення (смужка «Відповідь для ...» над полем, Esc чи ✕ скасовує). */
        void setReply(Community.Message m) {
            replyTo = m;
            if (m != null) {
                LookTheme.Palette p = LookTheme.palette();
                replyText.removeAll();
                replyText.add(DockUi.twoLines(tr("community.reply.to", m.nick), BuildShare.plain(m.text).replace((char) 10, ' '), p.accentText, p.text2));
                input.requestFocusInWindow();
            }
            replyWrap.setVisible(m != null);
            revalidate();
            repaint();
        }

        /** Вставити «@нік » у поле вводу (згадка). */
        void mention(String nick) {
            String t = input.getText();
            String add = "@" + nick + " ";
            input.setText(t.isEmpty() || t.endsWith(" ") ? t + add : t + " " + add);
            input.requestFocusInWindow();
        }

        private void doSend() {
            sendText(input.getText().trim(), true);
        }

        /** fromInput: текст з поля (очистити після); інакше позначка збірки, поле не чіпати. */
        private void sendText(final String text, final boolean fromInput) {
            if (text.isEmpty() || sending) return;
            sending = true;
            send.setEnabled(false);
            status.setText(tr("community.sending"));
            final long reply = replyTo != null ? replyTo.id : 0;
            background(() -> {
                Community.send(text, reply);
                return null;
            }, r -> {
                sending = false;
                send.setEnabled(true);
                if (reply > 0) setReply(null);
                if (fromInput) input.setText("");
                status.setText(" ");
                input.requestFocusInWindow();
            }, ex -> {
                sending = false;
                send.setEnabled(true);
                if (!fromInput && ex instanceof ServerAccount.AccountException && "chat_slow".equals(((ServerAccount.AccountException) ex).code)
                        && ((ServerAccount.AccountException) ex).body != null) {
                    // збірку вже вивантажено: повідомлення з нею піде саме, щойно мине повільний режим
                    int wait = Math.max(1, ((ServerAccount.AccountException) ex).body.path("wait").asInt(3));
                    Timer again = new Timer(wait * 1000 + 300, e -> sendText(text, false));
                    again.setRepeats(false);
                    again.start();
                    status.setText(tr("community.err.slow", wait));
                    return;
                }
                status.setText("<html>" + esc(errorText(ex)) + "</html>");
                status.setForeground(LookTheme.palette().danger);
                Timer t = new Timer(8000, e -> {
                    status.setForeground(LookTheme.palette().text3);
                    status.setText(" ");
                });
                t.setRepeats(false);
                t.start();
            });
        }
    }

    /** Найширша бульбашка: панель без полів, голови і смуги прокрутки. */
    private static final int BUBBLE = PANEL_W - 82;

    /**
     * Повідомлення бульбашкою, як у «Повідомленнях» акаунта: чуже ліворуч, своє праворуч зелене; над першим з кількох
     * підряд нік, значки і час. Клік по ніку чи голові: картка (своя: «Мій акаунт»); правий клік: меню.
     */
    /** Усе, від чого залежить вигляд рядка: змінилось щось, рядок будується наново. */
    private static String rowSig(Community.Message m, boolean more) {
        StringBuilder b = new StringBuilder();
        b.append(m.text).append('|').append(m.avatar).append('|').append(m.badges).append('|').append(more).append('|')
                .append(m.replyId).append(m.replyGone).append(m.replyText).append('|').append(m.mine()).append('|');
        ServerAccount.Login l = ServerAccount.saved();
        b.append(l != null ? l.nick : "").append('|');
        java.util.Map<String, Community.Reaction> rx = m.reactions;
        if (rx != null) for (java.util.Map.Entry<String, Community.Reaction> e : new java.util.TreeMap<String, Community.Reaction>(rx).entrySet()) {
            Community.Reaction r = e.getValue();
            b.append(e.getKey()).append(':').append(r.count).append('/').append(r.fromDiscord).append(r.who).append(r.mine()).append(';');
        }
        return b.toString();
    }

    private final class MsgRow extends JPanel {
        final long id;
        String sig;
        private final boolean mention;
        /** Реакції (або null) і те, на чий нижній край вони ліпляться: бульбашка чи картка збірки. Див. {@link ChatRows}. */
        final JComponent sticker;
        final Component face;
        final boolean right;
        private boolean flash;

        /** Підсвітити на мить (перехід з цитати). */
        void flash() {
            flash = true;
            repaint();
            Timer t = new Timer(1200, e -> {
                flash = false;
                repaint();
            });
            t.setRepeats(false);
            t.start();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (!mention && !flash) return;
            // 18.12.2026: мене згадали чи відповіли мені: тло і смужка кольору акценту. Підсвітка цитати тут же, а не
            // setBackground з напівпрозорим кольором: непрозорий рядок з таким тлом показував сміття з буфера
            // (гаммер: «коли тисну на пвд, яке я реплайнув, стаються дикі глітчі»)
            LookTheme.Palette p = LookTheme.palette();
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(flash ? new Color(255, 214, 0, 70) : DockUi.alpha(p.accentText, 30));
            g.fillRoundRect(5, 0, getWidth() - 10, getHeight(), 14, 14);
            if (mention) {
                g.setColor(p.accentText);
                g.fillRoundRect(5, 4, 3, getHeight() - 8, 3, 3);
            }
            g.dispose();
        }

        MsgRow(final Community.Message m, boolean more) {
            id = m.id;
            mention = m.mentionsMe();
            setOpaque(false);
            final boolean mine = m.mine();
            // 19.12.2026 (гаммер: «реакції налазять на нік, час і аватарку»): проміжок сталий і більший за те, що звисає з
            // бульбашки (ChatRows.OVER): наклейка нікого не накриває і, коли її ставлять, ніщо не зсувається
            setLayout(new MigLayout("insets " + (more ? 12 : 17) + " 12 2 12, gap 8 0, fillx", mine ? "[0:0:,grow,fill][30!]" : "[30!][0:0:,grow,fill]", "[top]"));
            LookTheme.Palette p = LookTheme.palette();
            String side = mine ? "alignx right" : "alignx left";
            JPanel col = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 4, fillx", "[0:0:,grow]", ""));
            col.setOpaque(false);
            JLabel head = new JLabel();
            final JLabel name = DockUi.plain(m.nick, 12.5f, true, m.discord ? DISCORD_TEXT : ProfileBadges.nickColor(m.badges, mine ? p.accentText : p.text));
            if (!more) {
                head.setIcon(m.discord ? new DiscordIcon(30) : new AccountUi.Avatar(m.nick, 30, null, false, m.uuid, m.avatar));
                if (!m.discord) {
                    head.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    name.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                }
                // довгий нік (з Discord буває на весь рядок) обрізається сам, а позначка і час лишаються видні
                JPanel top = new JPanel(new MigLayout("insets 0, gap 0 0", "", "[center]"));
                top.setOpaque(false);
                top.add(name, "wmin 0");
                name.setToolTipText(m.discord ? esc(m.nick) : null);
                ProfileBadges.addIcons(top, m.badges, 14);
                if (m.discord) {
                    JLabel tag = DockUi.plain(tr("community.fromDiscord"), 10.5f, true, DISCORD_TEXT);
                    tag.setToolTipText(tr("community.fromDiscordTip"));
                    top.add(Box.createHorizontalStrut(6));
                    top.add(tag);
                }
                top.add(Box.createHorizontalStrut(7));
                top.add(DockUi.plain(time(m.at), 11f, false, p.text3));
                col.add(top, side + ", wmin 0");
            }
            // 18.12.2026: кольорові емодзі; збірки [gcpack:...] окремими картками під бульбашкою
            String words = Community.SHARE.matcher(m.text).replaceAll("").trim();
            if (!words.isEmpty() || m.replyId > 0) {
                JPanel bubble = new DockUi.Box(new MigLayout("insets 6 11 6 11, wrap 1, gap 0 5", "[grow,fill]", ""), mine ? p.accent : p.surface2, 16, null);
                if (m.replyId > 0) bubble.add(quote(m, mine));
                if (!words.isEmpty()) {
                    bubble.add(DockUi.text(words, UIManager.getFont("Label.font").deriveFont(13.5f), mine ? Color.WHITE : p.text, BUBBLE - 22), "growx 0");
                }
                bubble.setToolTipText(more ? time(m.at) : null);
                col.add(bubble, side);
            }
            java.util.regex.Matcher packs = Community.SHARE.matcher(m.text);
            for (int i = 0; i < 3 && packs.find(); i++) col.add(BuildShare.card(packs.group(1)), side + ", w " + BUBBLE + "!");
            right = mine;
            face = col.getComponentCount() > 0 ? col.getComponent(col.getComponentCount() - 1) : col;
            sticker = reactions(m);
            if (mine) {
                add(col);
                add(head);
            } else {
                add(head);
                add(col);
            }
            hook(this, new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (e.isPopupTrigger()) menu(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        menu(e);
                    } else if (!m.discord && SwingUtilities.isLeftMouseButton(e) && (e.getSource() == name || e.getSource() == head)) {
                        PlayerCard.open(frame, m.nick);
                    }
                }

                // 19.12.2026 (гаммер: «зроби реплай на подвійний клік»): подвійний клік по повідомленню (не по ніку і голові,
                // там картка гравця) відповідає на нього, як «Відповісти» в меню; без акаунта писати не можна, тож нічого
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && e.getSource() != name && e.getSource() != head
                            && ServerAccount.saved() != null) {
                        panel.chat.setReply(m);
                    }
                }

                private void menu(MouseEvent e) {
                    DockUi.showInside(messageMenu(m), e.getComponent(), e.getX(), e.getY());
                }
            });
        }

        /** Слухач миші на весь рядок, крім кнопок (реакції, «Встановити»). */
        private void hook(Component c, MouseAdapter ma) {
            if (c instanceof AbstractButton) return;
            c.addMouseListener(ma);
            if (c instanceof Container) for (Component k : ((Container) c).getComponents()) hook(k, ma);
        }
    }

    /** Колір a з домішкою частки {@code t} кольору b (тло смужок закріпленого і відповіді). */
    static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** 18.12.2026: емодзі реакції за ключем сервера. */
    static String rxEmoji(String key) {
        return "up".equals(key) ? "thumbsup" : "heart".equals(key) ? "heart" : "joy";
    }

    /** Цитата в бульбашці відповіді: нік і початок тексту; клік прокручує до оригіналу, якщо він у чаті. */
    private JComponent quote(final Community.Message m, boolean mine) {
        LookTheme.Palette p = LookTheme.palette();
        Color main = mine ? Color.WHITE : p.accentText;
        JPanel q = new DockUi.Box(new BorderLayout(), mine ? new Color(0, 0, 0, 45) : DockUi.alpha(Color.WHITE, 16), 10, main);
        q.setBorder(new EmptyBorder(3, 10, 4, 8));
        String text = m.replyGone ? tr("community.reply.gone") : BuildShare.plain(m.replyText).replace((char) 10, ' ');
        JComponent t = m.replyGone ? DockUi.plain(text, 11.5f, false, mine ? DockUi.alpha(Color.WHITE, 200) : p.text3)
                : DockUi.twoLines(m.replyNick, text, main, mine ? DockUi.alpha(Color.WHITE, 210) : p.text2);
        q.add(t);
        Dimension d = q.getPreferredSize();
        q.setPreferredSize(new Dimension(Math.min(d.width + 2, BUBBLE - 22), d.height));
        q.setMinimumSize(new Dimension(0, d.height));
        if (!m.replyGone) {
            q.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter jump = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) jumpTo(m.replyId);
                }
            };
            // підказка робить мітки приймачами миші, тож клік слухають і вони
            for (Component c : new Component[]{q, t}) c.addMouseListener(jump);
            for (Component c : t.getComponents()) c.addMouseListener(jump);
            q.setToolTipText(tr("community.reply.jump"));
        }
        return q;
    }

    private void jumpTo(long id) {
        Rows list = panel.chat.list;
        for (Component c : list.getComponents()) {
            if (c instanceof MsgRow && ((MsgRow) c).id == id) {
                list.scrollRectToVisible(c.getBounds());
                ((MsgRow) c).flash();
                return;
            }
        }
        Toasts.show(FunIcon.Kind.CHAT, tr("community.reply.notLoadedTitle"), tr("community.reply.notLoaded"), null);
    }

    /**
     * Реакції наклейкою на краю повідомлення: кнопки «👍 2»; моя підсвічена; клік ставить чи знімає (потрібен вхід). Тло
     * непрозоре: наклейка лежить поверх бульбашки.
     */
    private JComponent reactions(final Community.Message m) {
        java.util.Map<String, Community.Reaction> rx = m.reactions;
        if (rx == null || rx.isEmpty()) return null;
        LookTheme.Palette p = LookTheme.palette();
        JPanel row = new JPanel(new MigLayout("insets 0, gap 4 0", "", ""));
        row.setOpaque(false);
        for (final java.util.Map.Entry<String, Community.Reaction> e : rx.entrySet()) {
            final Community.Reaction r = e.getValue();
            final boolean mine = r.mine();
            JButton b = new JButton(String.valueOf(r.count), Emoji.icon(rxEmoji(e.getKey()), 14)) {
                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    Color base = new Color(p.surface3.getRGB());
                    // 19.12.2026 (гаммер: «обрізає рамки реакцій»): рамки лише через Edge, див. EdgeRuleTest
                    com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), getHeight(),
                            mine ? mix(base, p.accentText, 0.28f) : base, mine ? p.accentText : mix(base, Color.WHITE, 0.22f));
                    g.dispose();
                    super.paintComponent(g0);
                }
            };
            b.setContentAreaFilled(false);
            b.setBorderPainted(false);
            b.setFocusPainted(false);
            b.setOpaque(false);
            b.setMargin(new Insets(1, 6, 1, 7));
            b.setBorder(new EmptyBorder(2, 6, 2, 8));
            b.setIconTextGap(4);
            b.setFont(b.getFont().deriveFont(Font.BOLD, 11f));
            b.setForeground(mine ? p.accentText : p.text2);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            StringBuilder who = new StringBuilder();
            for (String w : r.who) who.append(who.length() > 0 ? ", " : "").append(w);
            int rest = r.count - r.fromDiscord - r.who.size();
            if (rest > 0) who.append(' ').append(tr("community.rx.more", rest));
            if (r.fromDiscord > 0) who.append(who.length() > 0 ? "; " : "").append(tr("community.rx.discord", r.fromDiscord));
            b.setToolTipText(who.toString());
            b.addActionListener(ev -> react(m, e.getKey(), !mine));
            row.add(b);
        }
        return row;
    }

    /**
     * 19.12.2026 (гаммер: «кнопка "очистити чат" де модератор обере видалити останні 10 20 50 чи 100»): вікно з
     * кнопками 10, 20, 50, 100 і «Скасувати»; вибір і є підтвердження. Повідомлення зникають в усіх і в Discord.
     */
    private static void clearChat(Component owner) {
        final int[] counts = {10, 20, 50, 100};
        Object[] options = {"10", "20", "50", "100", tr("button.cancel")};
        int k = JOptionPane.showOptionDialog(owner, tr("community.mod.clearAsk"), tr("community.mod.clear"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[4]);
        if (k < 0 || k >= counts.length) return;
        final int n = counts[k];
        background(() -> Community.modClear(n),
                r -> Toasts.show(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.cleared", r), null),
                CommunityDock::toastError);
    }

    private void react(final Community.Message m, final String key, final boolean on) {
        if (ServerAccount.saved() == null) {
            Toasts.show(FunIcon.Kind.SHIELD, tr("community.needLoginTitle"), tr("community.needLogin"), UiHooks.openAccount);
            return;
        }
        background(() -> {
            Community.react(m.id, key, on);
            return null;
        }, r -> {
        }, CommunityDock::toastError);
    }

    private JPopupMenu messageMenu(final Community.Message m) {
        final JPopupMenu menu = DockUi.menu();
        // 18.12.2026: реакції одним рядком згори, далі «Відповісти» і «Згадати»
        if (ServerAccount.saved() != null) {
            menu.add(DockUi.reactionRow(m, menu, k -> {
                Community.Reaction have = m.reactions.get(k);
                react(m, k, have == null || !have.mine());
            }));
            DockUi.separator(menu);
            DockUi.item(menu, FunIcon.Kind.REPLY, tr("community.menu.reply"), () -> panel.chat.setReply(m));
            if (!m.mine()) DockUi.item(menu, FunIcon.Kind.CHAT, tr("community.menu.mention", DockUi.shortNick(m.nick)), () -> panel.chat.mention(m.nick));
        }
        if (!m.discord) {
            DockUi.item(menu, m.mine() ? FunIcon.Kind.HOUSE : FunIcon.Kind.FRIENDS, tr(m.mine() ? "friends.tabAccount" : "community.menu.card"),
                    () -> PlayerCard.open(frame, m.nick));
        }
        DockUi.item(menu, FunIcon.Kind.COPY, tr("community.menu.copy"), () -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(BuildShare.plain(m.text)), null));
        if (m.mine()) {
            // 18.12.2026 (гаммер: «гравець має могти видалити своє повідомлення», лише в загальному чаті)
            DockUi.item(menu, FunIcon.Kind.TRASH, tr("community.menu.delete"), () -> quietly(() -> Community.deleteMine(m.id)));
        } else {
            DockUi.separator(menu);
            DockUi.item(menu, FunIcon.Kind.EYE, tr("community.menu.ignore", DockUi.shortNick(m.nick)), () -> {
                Community.setIgnored(m.ignoreKey(), true);
                Toasts.show(FunIcon.Kind.EYE, tr("community.ignored.title", m.nick), tr("community.ignored.text"), null);
            });
            DockUi.item(menu, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> reportMessage(frame, m));
        }
        if (PlayerCard.isMod()) {
            DockUi.separator(menu);
            JMenu mod = DockUi.submenu(menu, FunIcon.Kind.SHIELD, tr("community.mod.section"));
            // 19.12.2026 (гаммер: «модератор має могти повністю видалити пвд, так само як гравець може видалити своє»):
            // «Видалити повідомлення» замість «Сховати»: зникає в усіх, і в Discord теж, і коли воно прийшло з Discord
            DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.mod.delete"), () -> quietly(() -> Community.modDelete(m.id)));
            // 19.12.2026 (гаммер: «кнопка "очистити чат" де модератор обере видалити останні 10 20 50 чи 100»)
            // один пункт і вікно з вибором (вкладене підменю в підменю відкривалось ненадійно)
            DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.mod.clearMenu"), () -> clearChat(frame));
            // 18.12.2026: закріпити текст цього повідомлення згори чату в усіх (замінює попереднє закріплене)
            DockUi.item(mod, FunIcon.Kind.PIN, tr("community.pin.this"), () -> quietly(() -> Community.modPin(BuildShare.plain(m.text))));
            for (final int min : m.discord ? new int[0] : new int[]{60, 1440}) {
                DockUi.item(mod, FunIcon.Kind.MIC, tr(min == 60 ? "community.mod.mute1h" : "community.mod.mute1d", DockUi.shortNick(m.nick)), () -> background(() -> {
                    Community.modMute(m.nick, min);
                    return null;
                }, r -> Toasts.show(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.muted", m.nick), null), CommunityDock::toastError));
            }
        }
        hiddenItems(menu); // 19.12.2026: перелік прихованих у самому низу
        return menu;
    }

    /*
     * 19.12.2026, тест гаммера (121): «От я приховав повідомлення з дискорду. А що далі? Як його назад повернути?».
     * Картки в людей з Discord немає, тож «Показувати знову» лише на картці не вистачало: у меню кожного повідомлення
     * внизу перелік прихованих, клік повертає.
     */
    private static void hiddenItems(JPopupMenu menu) {
        java.util.Set<String> keys = Community.ignored();
        if (keys.isEmpty()) return;
        DockUi.separator(menu);
        JLabel head = new JLabel(tr("community.ignored.list", keys.size()));
        head.setFont(head.getFont().deriveFont(Font.BOLD, 11.5f));
        head.setForeground(LookTheme.palette().text3);
        head.setBorder(new EmptyBorder(4, 14, 2, 14));
        menu.add(head);
        int n = 0;
        for (final String k : keys) {
            if (++n > 8) break;
            boolean ds = k.startsWith(Community.DISCORD_KEY);
            String name = ds ? tr("community.ignored.discord", k.substring(Community.DISCORD_KEY.length())) : k;
            DockUi.item(menu, FunIcon.Kind.EYE, tr("community.ignored.show", name), () -> Community.setIgnored(k, false));
        }
    }

    private interface Action {
        void run() throws Exception;
    }

    /** Дія на сервері без повідомлення про успіх (результат видно в самому чаті). */
    private static void quietly(Action a) {
        background(() -> {
            a.run();
            return null;
        }, r -> {
        }, CommunityDock::toastError);
    }

    // ------------------------------------------------------------------ онлайн

    private final class OnlineView extends JPanel {
        private final Rows list = new Rows();
        private final JCheckBox hide = new JCheckBox(tr("community.hideMe"));
        private Timer timer;
        private boolean busy;
        private List<Community.Player> last;
        /** Що зараз у списку (null: перебудувати). */
        private String shown;
        /**
         * 19.12.2026 (гаммер: «як воно буде коли буде 1000+ гравців онлайн»): рядків у списку не більше стількох, решта
         * додається, коли доскролили майже до кінця. Інакше тисяча рядків будувалась би в потоці вікна раз на 20 с.
         */
        private static final int PAGE = 80;
        private int limit = PAGE;
        /** Скільки гравців усього (більше за показані: доскролити). */
        private int total;
        private java.util.Map<String, Component> rowCache = new java.util.HashMap<String, Component>();
        /** 18.12.2026 (гаммер: «шукати гравців по ніку (навіть офлайн) і додати в друзі»). */
        private final JTextField search = new JTextField();
        private final Timer searchDelay = new Timer(450, e -> runSearch());
        private int searchSeq;

        OnlineView() {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.getVerticalScrollBar().setUnitIncrement(16);
            sp.getVerticalScrollBar().addAdjustmentListener(e -> {
                JScrollBar b = sp.getVerticalScrollBar();
                if (shown == null || limit >= total || b.getValue() == 0 || b.getValue() + b.getVisibleAmount() < b.getMaximum() - 600) return;
                limit += PAGE;
                shown = null;
                SwingUtilities.invokeLater(this::fill);
            });
            add(sp, BorderLayout.CENTER);
            AccountUi.field(search, tr("community.search"));
            search.putClientProperty("FlatLaf.style", "arc: 999; margin: 6,8,6,8");
            search.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
            search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
            ((AbstractDocument) search.getDocument()).setDocumentFilter(new Limit(16));
            searchDelay.setRepeats(false);
            search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { searchDelay.restart(); }
                // 19.12.2026, тест гаммера (125): «хрестик тисну - зникає не одразу». Коротше 3 літер пошуку немає,
                // список онлайн повертається тієї ж миті, без паузи 450 мс
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    if (query().length() < 3) {
                        searchDelay.stop();
                        runSearch();
                    } else searchDelay.restart();
                }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);
            top.setBorder(new EmptyBorder(0, 12, 6, 12));
            top.add(search, BorderLayout.CENTER);
            add(top, BorderLayout.NORTH);
            hide.setOpaque(false);
            hide.setForeground(p.text2);
            hide.setFont(hide.getFont().deriveFont(12f));
            hide.setToolTipText(tr("community.hideMeTip"));
            hide.setBorder(new EmptyBorder(4, 12, 8, 10));
            hide.addActionListener(e -> {
                final boolean h = hide.isSelected();
                background(() -> {
                    Community.setHideOnline(h);
                    return null;
                }, r -> load(), ex -> {
                    hide.setSelected(!h);
                    toastError(ex);
                });
            });
            add(hide, BorderLayout.SOUTH);
            list.add(new DockUi.Dots(tr("community.loading")));
        }

        void start() {
            hide.setVisible(ServerAccount.saved() != null);
            if (ServerAccount.saved() != null) {
                background(Community::me, me -> hide.setSelected(me.hideOnline), ex -> {
                });
            }
            load();
            if (timer == null) {
                timer = new Timer(20000, e -> {
                    if (isShowing()) load();
                });
                timer.start();
            }
        }

        void stop() {
            if (timer != null) timer.stop();
            timer = null;
        }

        private String query() {
            return search.getText().trim();
        }

        private void runSearch() {
            final String q = query();
            final int seq = ++searchSeq;
            if (q.length() < 3) {
                if (shown != null) return; // список онлайн уже на місці
                if (last != null) fill();
                else load();
                return;
            }
            list.removeAll();
            shown = null; // у списку тепер пошук
            if (ServerAccount.saved() == null) {
                list.add(note(tr("community.searchLogin")));
                list.revalidate();
                list.repaint();
                return;
            }
            list.add(new DockUi.Dots(tr("community.searching")));
            list.revalidate();
            list.repaint();
            background(() -> Community.search(q), found -> {
                if (seq != searchSeq) return;
                list.removeAll();
                if (found.isEmpty()) list.add(DockUi.empty(FunIcon.Kind.CONFUSED, tr("community.searchNone", q)));
                for (Community.Found f : found) list.add(new FoundRow(f));
                list.revalidate();
                list.repaint();
            }, ex -> {
                if (seq != searchSeq) return;
                list.removeAll();
                list.add(note(errorText(ex)));
                list.revalidate();
                list.repaint();
            });
        }

        void load() {
            if (busy) return;
            busy = true;
            background(Community::online, ps -> {
                busy = false;
                last = ps;
                fill();
            }, ex -> {
                busy = false;
                if (last == null) {
                    list.removeAll();
                    list.add(note(tr("community.offline")));
                    list.revalidate();
                }
            });
        }

        private void fill() {
            if (query().length() >= 3 || last == null) return; // показано пошук
            Friends.State st = Friends.state();
            List<Community.Player> friends = new ArrayList<Community.Player>(), rest = new ArrayList<Community.Player>();
            for (Community.Player pl : last) {
                if (Community.isIgnored(pl.nick)) continue;
                (relation(st, pl.nick) == Rel.FRIEND ? friends : rest).add(pl);
            }
            // 20.12.2026 (гаммер: «Гаммер, потім модератори, потім донатери, потім всі інші»): у кожному розділі
            // (друзі, гравці); сортування стабільне, тож усередині рівня порядок сервера як був
            java.util.Comparator<Community.Player> rank = java.util.Comparator.comparingInt(pl -> rank(pl.badges));
            friends.sort(rank);
            rest.sort(rank);
            Community.Counts c = Community.counts();
            int anon = c == null ? 0 : Math.max(0, c.launcher - last.size());
            // раз на 20 с приходить майже той самий список: однаковий не перебудовувати (блимання, підсвітка під мишею)
            StringBuilder key = new StringBuilder().append(anon).append('|').append(friends.size()).append('|').append(rest.size());
            total = friends.size() + rest.size();
            List<Component> rows = new ArrayList<Component>();
            java.util.Map<String, Component> next = new java.util.HashMap<String, Component>();
            int left = limit;
            for (List<Community.Player> part : java.util.Arrays.asList(friends, rest)) {
                if (part.isEmpty() || left <= 0) continue;
                if (part == friends) rows.add(DockUi.section(tr("community.openFriends"), friends.size()));
                else if (!friends.isEmpty()) rows.add(DockUi.section(tr("community.players"), rest.size()));
                for (Community.Player pl : part) {
                    if (left-- <= 0) break;
                    String sig = pl.nick + '|' + pl.uuid + '|' + pl.avatar + '|' + pl.badges + '|' + statusText(pl, true);
                    key.append('|').append(sig);
                    Component row = rowCache.get(sig);
                    if (row == null) row = new PlayerRow(pl);
                    next.put(sig, row);
                    rows.add(row);
                }
            }
            if (key.toString().equals(shown)) return;
            shown = key.toString();
            rowCache = next;
            if (limit >= total) {
                JLabel a = note(tr("community.anon", anon));
                a.setToolTipText(tr("community.anonTip"));
                rows.add(a);
            }
            list.show(rows);
            list.revalidate();
            list.repaint();
        }
    }

    /** Місце в списку онлайн за значками: творець, модератор, донатер, решта. */
    static int rank(List<String> badges) {
        if (badges == null) return 3;
        if (badges.contains("creator")) return 0;
        if (badges.contains("mod")) return 1;
        if (badges.contains("donor")) return 2;
        return 3;
    }

    /** Рядок пошуку: голова, нік, онлайн чи ні, «Додати до друзів» (чи стан заявки). Клік по рядку: картка. */
    private final class FoundRow extends JPanel {
        FoundRow(final Community.Found f) {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            DockUi.Row row = new DockUi.Row(new MigLayout("insets 6 14 6 14, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"), () -> PlayerCard.open(frame, f.nick));
            row.add(new JLabel(new AccountUi.Avatar(f.nick, 32, f.online, false, f.uuid, "")), "spany 2");
            JPanel nameRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            nameRow.setOpaque(false);
            nameRow.add(DockUi.plain(f.nick, 13.5f, true, ProfileBadges.nickColor(f.badges, p.text)));
            ProfileBadges.addIcons(nameRow, f.badges, 14); // 19.12.2026: значки і в пошуку
            row.add(nameRow, "wmin 0");
            final Rel rel = relation(Friends.state(), f.nick);
            if (rel == Rel.NONE || rel == Rel.INCOMING) {
                final JButton b = LookUi.primary(new JButton(PlayerCard.friendLabel(rel)));
                b.setFont(b.getFont().deriveFont(11.5f));
                b.setMargin(new Insets(3, 8, 3, 8));
                b.addActionListener(e -> {
                    if (!needLogin()) return;
                    b.setEnabled(false);
                    background(() -> rel == Rel.INCOMING ? Friends.act("answer", "nick", f.nick, "accept", "1") : Friends.act("add", "nick", f.nick),
                            r -> {
                                b.setText(PlayerCard.friendLabel(rel == Rel.INCOMING ? Rel.FRIEND : Rel.SENT));
                                Friends.refreshNow();
                            }, ex -> {
                                b.setEnabled(true);
                                toastError(ex);
                            });
                });
                row.add(b, "spany 2, wrap");
            } else {
                row.add(DockUi.plain(rel == Rel.SELF ? "" : PlayerCard.friendLabel(rel), 11.5f, false, p.text3), "spany 2, wrap");
            }
            row.add(AccountUi.status(tr(f.online ? "community.inLauncher" : "friends.offline"), f.online), "wmin 0");
            add(row);
        }
    }

    private final class PlayerRow extends JPanel {
        PlayerRow(final Community.Player pl) {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            DockUi.Row row = new DockUi.Row(new MigLayout("insets 6 14 6 14, gap 10 0, fillx", "[][0:0:,grow,fill]", "[]0[]"), () -> PlayerCard.open(frame, pl.nick));
            row.add(new JLabel(new AccountUi.Avatar(pl.nick, 32, null, false, pl.uuid, pl.avatar)), "spany 2");
            JPanel nameRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            nameRow.setOpaque(false);
            nameRow.add(DockUi.plain(pl.nick, 13.5f, true, ProfileBadges.nickColor(pl.badges, p.text)));
            ProfileBadges.addIcons(nameRow, pl.badges, 14);
            row.add(nameRow, "wrap, wmin 0");
            String what = statusText(pl, true);
            row.add(AccountUi.status(what, !what.equals(tr("community.inLauncher"))), "wmin 0");
            add(row);
        }
    }

    // ------------------------------------------------------------------ спільне

    /** Список рядків, що тягнеться по ширині (текст переноситься), а не вшир. */
    /**
     * 19.12.2026, тест гаммера (144, 149): «реакції не мають нічого сунути ... Реакція має просто ліпитись як наклейка».
     * Рядки чату стовпчиком, а реакції ({@link MsgRow#sticker}) окремими дітьми поверх них, на нижньому куті бульбашки: у
     * висоту рядка вони не входять, тож поставлена чи знята реакція не зсуває жодного повідомлення. Чужому повідомленню
     * наклейка на правий кут, своєму на лівий (там кінець останнього рядка тексту рідше).
     */
    private static final class ChatRows extends Rows {
        /** Наскільки наклейка заходить на бульбашку; решта звисає вниз. */
        private static final int OVER = 6, SIDE = 8;
        /** Місце під наклейку останнього повідомлення; є завжди, щоб і вона нічого не зсувала. */
        private static final int FOOT = 12;

        ChatRows() {
            setLayout(new LayoutManager() {
                @Override
                public void addLayoutComponent(String name, Component c) {
                }

                @Override
                public void removeLayoutComponent(Component c) {
                }

                @Override
                public Dimension preferredLayoutSize(Container p) {
                    int w = 0, h = FOOT;
                    for (Component c : p.getComponents()) {
                        if (stickers.contains(c) || !c.isVisible()) continue;
                        Dimension d = c.getPreferredSize();
                        w = Math.max(w, d.width);
                        h += d.height;
                    }
                    return new Dimension(w, h);
                }

                @Override
                public Dimension minimumLayoutSize(Container p) {
                    return new Dimension(0, 0);
                }

                @Override
                public void layoutContainer(Container p) {
                    int y = 0, w = p.getWidth();
                    for (Component c : p.getComponents()) {
                        if (stickers.contains(c) || !c.isVisible()) continue;
                        int h = c.getPreferredSize().height;
                        c.setBounds(0, y, Math.min(w, c.getMaximumSize().width), h);
                        y += h;
                    }
                    for (Component c : p.getComponents()) if (c instanceof MsgRow && ((MsgRow) c).sticker != null) stick((MsgRow) c, w);
                }
            });
        }

        private java.util.Set<Component> stickers = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Component, Boolean>());

        private static void stick(MsgRow row, int w) {
            row.validate(); // місце бульбашки в рядку відоме лише після його розкладки
            Rectangle at = SwingUtilities.convertRectangle(row.face.getParent(), row.face.getBounds(), row.getParent());
            Dimension d = row.sticker.getPreferredSize();
            // коротка бульбашка вужча за наклейку: вона звисає вбік, від краю вікна, а не за нього
            int x = row.right ? Math.min(at.x - SIDE, at.x + at.width - 12 - d.width) : Math.max(at.x + at.width + SIDE - d.width, at.x + 12);
            row.sticker.setBounds(Math.max(4, Math.min(x, w - d.width - 4)), at.y + at.height - OVER, d.width, d.height);
        }

        @Override
        void show(List<? extends Component> rows) {
            java.util.Set<Component> now = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Component, Boolean>());
            List<Component> all = new ArrayList<Component>();
            for (Component c : rows) if (c instanceof MsgRow && ((MsgRow) c).sticker != null) all.add(((MsgRow) c).sticker);
            now.addAll(all);
            all.addAll(rows); // перші діти малюються останніми, тобто поверх
            stickers = now;
            super.show(all);
        }

        /** Наклейки лежать поверх рядків: перемальовуючи рядок, малювати і їх. */
        @Override
        public boolean isOptimizedDrawingEnabled() {
            return stickers.isEmpty();
        }
    }

    static class Rows extends JPanel implements Scrollable {
        Rows() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setOpaque(false);
        }

        @Override
        public Component add(Component c) {
            if (c instanceof JComponent) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
            return super.add(c);
        }

        /**
         * 19.12.2026: показати саме ці рядки, чіпаючи лише те, що змінилось: рядок, який лишився, тримає пораховану
         * розкладку. Раніше кожне нове повідомлення знімало і ставило назад увесь чат (до 300 рядків).
         */
        void show(List<? extends Component> rows) {
            java.util.Set<Component> keep = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Component, Boolean>());
            keep.addAll(rows);
            for (int i = getComponentCount() - 1; i >= 0; i--) if (!keep.contains(getComponent(i))) remove(i);
            for (int i = 0; i < rows.size(); i++) {
                Component c = rows.get(i);
                if (i < getComponentCount() && getComponent(i) == c) continue;
                if (c instanceof JComponent) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
                add(c, i);
            }
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return r.height - 32;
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

    enum Rel { NONE, FRIEND, SENT, INCOMING, SELF }

    static Rel relation(Friends.State st, String nick) {
        ServerAccount.Login l = ServerAccount.saved();
        if (l != null && l.nick.equalsIgnoreCase(nick)) return Rel.SELF;
        if (st == null) return Rel.NONE;
        for (Friends.Friend f : st.friends) if (f.nick.equalsIgnoreCase(nick)) return Rel.FRIEND;
        for (Friends.Request r : st.incoming) if (r.nick.equalsIgnoreCase(nick)) return Rel.INCOMING;
        for (Friends.Request r : st.outgoing) if (r.nick.equalsIgnoreCase(nick)) return Rel.SENT;
        return Rel.NONE;
    }

    /** «Грає на Main 1.21», «Хоче грати разом», «У лаунчері». */
    static String statusText(Community.Player pl, boolean online) {
        if (!online) return tr("friends.offline");
        // назву своєї збірки сервер віддає всім без неї (гравець погоджувався показувати її лише друзям); другу з «Друзів»
        Friends.Playing play = pl.playing;
        Friends.State st = Friends.state();
        if (st != null) for (Friends.Friend f : st.friends) if (f.nick.equalsIgnoreCase(pl.nick) && f.playing != null) play = f.playing;
        if (play != null && play.own() && play.title.isEmpty()) return tr("community.playingOwn");
        if (play != null) return FriendJoinFlow.playingText(play);
        if (pl.wantUntil * 1000 > System.currentTimeMillis()) return tr("friends.want.badge");
        return tr("community.inLauncher");
    }

    static String time(long at) {
        long ms = at * 1000;
        boolean today = new SimpleDateFormat("yyyyMMdd").format(new Date(ms)).equals(new SimpleDateFormat("yyyyMMdd").format(new Date()));
        return new SimpleDateFormat(today ? "HH:mm" : "dd.MM HH:mm").format(new Date(ms));
    }

    static JLabel note(String text) {
        JLabel l = new JLabel("<html>" + esc(text) + "</html>");
        l.setForeground(LookTheme.palette().text3);
        l.setFont(l.getFont().deriveFont(12f));
        l.setBorder(new EmptyBorder(10, 12, 10, 12));
        return l;
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String errorText(Throwable ex) {
        if (ex instanceof ServerAccount.AccountException) {
            ServerAccount.AccountException ae = (ServerAccount.AccountException) ex;
            if ("chat_slow".equals(ae.code) && ae.body != null) return tr("community.err.slow", Math.max(1, ae.body.path("wait").asInt(3)));
            if ("chat_muted".equals(ae.code) && ae.body != null) {
                return tr("community.err.muted", new SimpleDateFormat("dd.MM HH:mm").format(new Date(ae.body.path("until").asLong(0) * 1000)));
            }
            if ("msg_too_long".equals(ae.code)) return tr("community.err.long");
            String k = "community.err." + ae.code;
            String s = tr(k);
            if (s != null && !s.startsWith("${") && !s.equals(k)) return s;
        }
        return FriendsPanel.errorText(ex);
    }

    static void toastError(Throwable ex) {
        Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.failTitle"), errorText(ex), null);
    }

    static void showRules(Component parent) {
        Window owner = SwingUtilities.getWindowAncestor(parent);
        JDialog d = DockUi.dialog(owner, tr("community.rulesTitle"), true);
        JPanel c = DockUi.column(420);
        c.add(DockUi.head(FunIcon.Kind.SHIELD, tr("community.rulesTitle"), null, 420));
        JPanel card = LookUi.card("insets 12 14 12 14, gap 0 7", "[388!]", "");
        // рядки правил окремими полями, а не розміткою: html у Swing міряє ширину інакше, ніж малює, і краї обрізались
        for (String line : tr("community.rulesText").split("<br>")) {
            String one = LookUi.stripHtml(line);
            if (one.isEmpty()) continue;
            boolean point = one.startsWith("- ");
            JTextArea t = DockUi.fixed(KidUi.text(point ? one.substring(2) : one, 13f, false), point ? 358 : 388);
            if (point) {
                JPanel r = new JPanel(new MigLayout("insets 0, gap 10 0", "[16!][358!]", "[top]"));
                r.setOpaque(false);
                r.add(FunIcon.label(FunIcon.Kind.CHECK, 16), "gaptop 2");
                r.add(t);
                card.add(r, "wrap");
            } else {
                card.add(t, "wrap");
            }
        }
        c.add(card);
        JButton ok = LookUi.primary(new JButton(tr("serverAccount.close")));
        ok.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(ok));
        d.getRootPane().setDefaultButton(ok);
        DockUi.show(d, c, owner);
    }

    /** Скарга на повідомлення: причина (вибір і, за бажання, кілька слів). */
    static void reportMessage(Component parent, final Community.Message m) {
        if (!needLogin()) return;
        final String reason = askReason(parent, tr("community.report.titleMsg", m.nick), "«" + m.text + "»");
        if (reason == null) return;
        background(() -> {
            Community.reportMessage(m.id, reason);
            return null;
        }, r -> Toasts.show(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent"), null), CommunityDock::toastError);
    }

    /** Причина скарги або null (скасовано). */
    static String askReason(Component parent, String title, String quote) {
        Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        final JDialog d = DockUi.dialog(owner, title, true);
        final int w = 360;
        LookTheme.Palette p = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.FLAG, title, quote == null ? null : quote.length() > 200 ? quote.substring(0, 200) + "…" : quote, w));
        String[] keys = {"insult", "spam", "links", "danger", "other"};
        FunIcon.Kind[] icons = {FunIcon.Kind.CONFUSED, FunIcon.Kind.BOX, FunIcon.Kind.GLOBE, FunIcon.Kind.SHIELD, FunIcon.Kind.CHAT};
        ButtonGroup g = new ButtonGroup();
        final JToggleButton[] rb = new JToggleButton[keys.length];
        JPanel list = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 5, fillx", "[grow,fill]", ""));
        list.setOpaque(false);
        for (int i = 0; i < keys.length; i++) {
            AccountUi.Pill b = new AccountUi.Pill(tr("community.report.reason." + keys[i]));
            b.setIcon(new FunIcon(icons[i], 22));
            b.setIconTextGap(10);
            b.setHorizontalAlignment(SwingConstants.LEADING);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            b.putClientProperty("FlatLaf.style", "arc: 16; margin: 6,12,6,12; selectedBackground: " + LookUi.hex(p.accent)
                    + "; selectedForeground: #FFFFFF; background: " + LookUi.hex(p.surface2) + "; hoverBackground: " + LookUi.hex(p.surface3)
                    + "; borderWidth: 0; focusWidth: 0");
            rb[i] = b;
            g.add(b);
            list.add(b, "h 38!");
        }
        rb[0].setSelected(true);
        c.add(list);
        JTextField more = AccountUi.field(new JTextField(), tr("community.report.more"));
        ((AbstractDocument) more.getDocument()).setDocumentFilter(new Limit(150));
        c.add(more, "h 38!");
        c.add(DockUi.fixed(KidUi.text(tr("community.report.hint"), 12.5f, true), w));
        final boolean[] sent = {false};
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        JButton ok = LookUi.primary(new JButton(tr("community.menu.report")));
        ok.addActionListener(e -> {
            sent[0] = true;
            d.dispose();
        });
        c.add(DockUi.buttons(cancel, ok));
        d.getRootPane().setDefaultButton(ok);
        DockUi.show(d, c, owner);
        if (!sent[0]) return null;
        String why = "";
        for (int i = 0; i < keys.length; i++) if (rb[i].isSelected()) why = tr("community.report.reason." + keys[i]);
        String extra = more.getText().trim();
        return extra.isEmpty() ? why : why + ": " + extra;
    }

    /** Без акаунта: пропозиція ввійти. true: можна далі. */
    static boolean needLogin() {
        if (ServerAccount.saved() != null) return true;
        Toasts.show(FunIcon.Kind.UNLOCK, tr("community.needLoginTitle"), tr("community.needLogin"), () -> {
            Runnable r = UiHooks.openAccount;
            if (r != null) r.run();
        });
        return false;
    }

    static <T> void background(Callable<T> work, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Throwable e) {
                SwingUtilities.invokeLater(() -> err.accept(e));
            }
        }, "community-action");
        t.setDaemon(true);
        t.start();
    }

    static JButton flat(JButton b) {
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setForeground(LookTheme.palette().text);
        return b;
    }

    static Icon dot(final Color c, final int d) {
        return new Icon() {
            @Override
            public void paintIcon(Component cmp, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(c);
                g.fillOval(x, y, d, d);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return d;
            }

            @Override
            public int getIconHeight() {
                return d;
            }
        };
    }

    /** Колір Discord (blurple) для повідомлень з каналу #чат-лаунчера. */
    static final Color DISCORD = new Color(88, 101, 242);
    /** Той самий колір для написів, світліший: на темному склі звичайний майже не читався. */
    private static final Color DISCORD_TEXT = new Color(0x9DA8FF);

    /** Значок замість голови скіна в повідомленнях з Discord: кружок кольору Discord з білим «джойстиком». */
    static final class DiscordIcon implements Icon {
        private final int size;

        DiscordIcon(int size) {
            this.size = size;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                double s = getIconWidth();
                g.translate(x, y);
                g.setColor(DISCORD);
                g.fill(new java.awt.geom.Ellipse2D.Double(0, 0, s, s));
                g.setColor(Color.WHITE);
                g.fill(new java.awt.geom.RoundRectangle2D.Double(s * 0.2, s * 0.3, s * 0.6, s * 0.42, s * 0.3, s * 0.3));
                g.setColor(DISCORD);
                g.fill(new java.awt.geom.Ellipse2D.Double(s * 0.33, s * 0.43, s * 0.12, s * 0.14));
                g.fill(new java.awt.geom.Ellipse2D.Double(s * 0.55, s * 0.43, s * 0.12, s * 0.14));
            } finally {
                g.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return com.formdev.flatlaf.util.UIScale.scale(size);
        }

        @Override
        public int getIconHeight() {
            return getIconWidth();
        }
    }

    /** Обмеження довжини поля (як на сервері). */
    static final class Limit extends DocumentFilter {
        private final int max;

        Limit(int max) {
            this.max = max;
        }

        @Override
        public void insertString(FilterBypass fb, int off, String s, AttributeSet a) throws BadLocationException {
            replace(fb, off, 0, s, a);
        }

        @Override
        public void replace(FilterBypass fb, int off, int len, String s, AttributeSet a) throws BadLocationException {
            if (s == null) s = "";
            int room = max - (fb.getDocument().getLength() - len);
            if (room <= 0) return;
            super.replace(fb, off, len, s.length() > room ? s.substring(0, room) : s, a);
        }
    }
}
