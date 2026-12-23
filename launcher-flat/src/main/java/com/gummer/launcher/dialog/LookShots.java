/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.FrameImages;
import com.gummer.launcher.look.PackPrewarm;
import com.gummer.launcher.look.UiPlace;
import com.gummer.launcher.manage.InstanceArt;
import com.gummer.launcher.prefs.UiLayout;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 22.12.2026 (гаммер: «нехай це буде не випадаючий список а мініатюри з превю інтерфейсу - шоб вибрати було легше а не
 * згадувати в якій збірці якийсь інтерфейс»): знімки інтерфейсів збірок для {@link LookPick}. Це справжнє вікно лаунчера,
 * зменшене до 320 px, а не намальована схема. Поруч лежить і великий знімок: він стає скріншотом публікації.
 * <p>22.12.2026 (гаммер: «Нехай кожен інтерфейс тримає скрін самого себе ... В мене головна закрутилась»): вибір більше
 * не перебирає збірки у вікні. Знімок робиться сам, щойно збірку зі своїм інтерфейсом відкрито чи змінено
 * ({@link #watch}), і лежить у {@code cache/look-shots}, для вікна і повного екрана окремо. У назві файла відбиток
 * інтерфейсу: змінився вигляд, фон чи логотип, і знімок робиться новий, а старий прибирається. Немає знімка збірки, яку
 * гравець публікує, то його робить {@link #take}: вікно на цей час закрите власною картинкою, і перемикання не видно.
 */
final class LookShots {
    private static final Logger log = Logger.getLogger(LookShots.class.getName());
    private static final int W = 320;
    private static final String FULL = "-full.jpg";
    /** Ім'я файла без розширення: знімок. */
    private static final Map<String, BufferedImage> READY = new ConcurrentHashMap<String, BufferedImage>();
    /** Уже є чи вже пробували цього запуску. */
    private static final Set<String> DONE = new HashSet<String>();

    private LookShots() {
    }

    private static File dir() {
        Launcher l = BuildShare.launcher;
        return l == null ? null : new File(l.getBaseDir(), "cache/look-shots");
    }

    /** «збірка у цьому вигляді лаунчера»-«відбиток її інтерфейсу»; з потоку вікна. */
    static String key(UiPlace p, Instance in) {
        boolean win = p.windowed();
        StringBuilder s = new StringBuilder().append(win).append(UiLayout.shareJson(
                UiLayout.loadMode(p.lookId(), in.getName(), win, p.screenShare()), in.getName(), true));
        for (File f : new File[]{InstanceArt.backgroundFile(in), InstanceArt.logoFile(in)}) s.append('|').append(f.length()).append('|').append(f.lastModified());
        return hash(p.lookId() + "|" + in.getName()) + (win ? "-w" : "-f") + hash(s.toString());
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(String.format("%02x", d[i]));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** Початок назви: збірка у цьому вигляді ({@code mode}: ще й вікно чи повний екран). */
    private static String owner(String key, boolean mode) {
        return key.substring(0, key.indexOf('-') + (mode ? 2 : 1));
    }

    /** Чи є знімок саме теперішнього інтерфейсу. */
    static boolean fresh(String key) {
        File d = dir();
        return d != null && new File(d, key + FULL).isFile();
    }

    /** Великий знімок саме теперішнього інтерфейсу або null. Не з потоку вікна. */
    static BufferedImage full(String key) {
        File d = dir();
        return d == null ? null : picture(new File(d, key + FULL));
    }

    /** Знімок; немає теперішнього, то попередній; немає жодного, то фон збірки. Не з потоку вікна. */
    static BufferedImage read(String key, Instance in) {
        BufferedImage im = READY.get(key);
        File d = dir();
        if (im == null && d != null) {
            im = picture(new File(d, key + ".jpg"));
            if (im != null) READY.put(key, im);
            else {
                String[] old = d.list((x, n) -> n.startsWith(owner(key, false)) && n.endsWith(".jpg") && !n.endsWith(FULL));
                if (old != null && old.length > 0) im = picture(new File(d, old[0]));
            }
        }
        if (im != null) return im;
        Image bg = backdrop(in);
        return bg instanceof BufferedImage ? small((BufferedImage) bg) : null;
    }

    private static BufferedImage picture(File f) {
        try {
            return f.isFile() ? ImageIO.read(f) : null;
        } catch (IOException | RuntimeException e) {
            return null; // битий файл: знімок зробиться заново
        }
    }

    /** Той самий фон, що у збірки в головному вікні. */
    static Image backdrop(Instance in) {
        Image bg = InstanceArt.background(in);
        if (bg == null) {
            String k = com.gummer.launcher.FlatBackgroundPanel3.lookKey(in);
            k = k == null ? "" : k.toLowerCase(java.util.Locale.ROOT);
            if (k.matches("[a-z0-9_.-]+")) bg = FrameImages.get("ui/frame/bg_" + k + ".jpg");
        }
        return bg != null ? bg : FrameImages.get("ui/frame/bg.jpg");
    }

    private static BufferedImage small(BufferedImage im) {
        return im.getWidth() <= W ? im : DevicePixels.resize(im, W, Math.max(1, im.getHeight() * W / im.getWidth()), false);
    }

    /** Знімок вікна з цим інтерфейсом: одразу в пам'ять, у фоні на диск. */
    static BufferedImage put(final String key, final BufferedImage window) {
        BufferedImage s = small(window);
        final BufferedImage im = new BufferedImage(s.getWidth(), s.getHeight(), BufferedImage.TYPE_INT_RGB); // jpg без прозорості
        im.createGraphics().drawImage(s, 0, 0, null);
        READY.put(key, im);
        DONE.add(key);
        final File d = dir();
        if (d == null) return im;
        CommunityDock.background(() -> {
            if (!d.isDirectory() && !d.mkdirs()) return null;
            write(new File(d, key + ".jpg"), HubPublish.jpeg(im));
            write(new File(d, key + FULL), HubPublish.jpeg(HubPublish.fit(window)));
            File[] old = d.listFiles((x, n) -> n.startsWith(owner(key, true)) && !n.startsWith(key));
            if (old != null) for (File f : old) f.delete(); // наш кеш: попередній вигляд цієї ж збірки
            return null;
        }, r -> {
        }, ex -> log.log(Level.FINE, "Look picture not saved", ex));
        return im;
    }

    private static void write(File to, byte[] jpg) throws IOException {
        File tmp = new File(to.getPath() + ".tmp");
        Files.write(tmp.toPath(), jpg);
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ знімок збірки, яка не відкрита

    /** Вікно зараз показує іншу збірку заради знімка (воно закрите своєю картинкою). */
    private static volatile boolean busy;

    static boolean busy() {
        return busy;
    }

    /**
     * Зняти інтерфейс {@code in} для публікації. Відкритий знімається одразу. Інший вікно показує раз, під власною
     * картинкою, і повертається назад. {@code got} отримує знімок на все вікно або null. Потік Swing, не під час {@link #busy}.
     */
    static void take(final Window owner, final Instance in, final Consumer<BufferedImage> got) {
        final UiPlace p = UiPlace.current();
        if (p == null || p.isEditing()) {
            got.accept(null);
            return;
        }
        final String back = p.buildName();
        if (in.getName().equals(back)) {
            got.accept(shot(owner, p, in));
            return;
        }
        final Runnable open = cover(owner);
        busy = true;
        if (!p.showBuild(in.getName())) {
            busy = false;
            open.run();
            got.accept(null);
            return;
        }
        later(1100, () -> { // фон і кнопки змінюються плавно: знімати після переходу
            BufferedImage im = in.getName().equals(p.buildName()) ? shot(owner, p, in) : null;
            if (back != null) p.showBuild(back);
            later(900, () -> {
                busy = false;
                open.run();
                got.accept(im);
            });
        });
    }

    private static BufferedImage shot(Window owner, UiPlace p, Instance in) {
        BufferedImage im = CommunityDock.windowShot(owner);
        if (im != null && LookPack.any(p, in)) put(key(p, in), im);
        return im;
    }

    private static void later(int ms, Runnable r) {
        Timer t = new Timer(ms, e -> r.run());
        t.setRepeats(false);
        t.start();
    }

    /**
     * Закрити вміст головного вікна його ж теперішньою картинкою: перемикання збірки під нею не видно. Панель спільноти і
     * меню лишаються зверху. Повертає, як прибрати. Потік Swing.
     */
    static Runnable cover(Window owner) {
        final JFrame f = CommunityDock.frameOf(owner);
        if (f == null || !f.isShowing()) return () -> {
        };
        Container c = f.getContentPane();
        final JLayeredPane lp = f.getLayeredPane();
        double k = Math.max(1, f.getGraphicsConfiguration().getDefaultTransform().getScaleX());
        final BufferedImage im = new BufferedImage(Math.max(1, (int) Math.ceil(c.getWidth() * k)), Math.max(1, (int) Math.ceil(c.getHeight() * k)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        // масштаб екрана дробовий (125%): та сама частка точки, з якою вікно малюється на екрані, інакше кнопки здригнулись би
        Graphics2D real = (Graphics2D) c.getGraphics();
        if (real != null) {
            java.awt.geom.AffineTransform at = real.getTransform();
            g.translate(at.getTranslateX() - Math.round(at.getTranslateX()), at.getTranslateY() - Math.round(at.getTranslateY()));
            real.dispose();
        }
        g.scale(k, k);
        CommunityDock.paintWindow(c, g);
        g.dispose();
        final JComponent over = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                DevicePixels.draw((Graphics2D) g0, im, 0, 0, getWidth(), getHeight()); // точка в точку: жодна літера не ворухнеться
            }
        };
        over.setOpaque(true);
        over.setBounds(SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), lp));
        lp.add(over, Integer.valueOf(JLayeredPane.FRAME_CONTENT_LAYER + 1));
        over.repaint();
        final Map<JViewport, Point> lists = new IdentityHashMap<JViewport, Point>();
        views(c, lists);
        return () -> {
            for (Map.Entry<JViewport, Point> v : lists.entrySet()) v.getKey().setViewPosition(v.getValue()); // список збірок стоїть, де стояв
            lp.remove(over);
            lp.repaint();
        };
    }

    private static void views(Container c, Map<JViewport, Point> out) {
        for (Component x : c.getComponents()) {
            if (x instanceof JViewport) out.put((JViewport) x, ((JViewport) x).getViewPosition());
            if (x instanceof Container) views((Container) x, out);
        }
    }

    // ------------------------------------------------------------------ знімок відкритої збірки

    /** Знімати відкриту збірку зі своїм інтерфейсом за мить після відкриття чи зміни: до «Опублікувати» все вже готове. */
    static void watch(final JFrame frame) {
        final String[] last = {null};
        Timer t = new Timer(1200, null);
        t.addActionListener(e -> {
            if (!frame.isDisplayable()) {
                t.stop();
                return;
            }
            UiPlace p = UiPlace.current();
            Instance in = p == null || !frame.isShowing() || !p.settled() || busy || PackPrewarm.idleMs() < 700 ? null : p.ownBuild();
            if (in == null) {
                last[0] = null;
                return;
            }
            try {
                String key = key(p, in);
                boolean same = key.equals(last[0]); // відкрита вже не менше двох перевірок: перехід фону скінчився
                last[0] = key;
                if (!same || !DONE.add(key) || fresh(key) || !LookPack.any(p, in)) return;
                BufferedImage img = CommunityDock.windowShot(frame);
                if (img != null) put(key, img);
            } catch (RuntimeException ex) {
                log.log(Level.FINE, "Look picture failed", ex); // буде попередній знімок або фон збірки
            }
        });
        t.start();
    }
}
