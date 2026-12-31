/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.swing.UiFace;
import com.gummer.launcher.util.RunningGame;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * 24.12.2026 (гаммер: «Порозвішуй по лаунчеру гірлянди та іншу різдвяну атрибутику»): гірлянда з іграшками вздовж верху
 * вікна, дві гірлянди вниз обабіч сторінки, снігова шапка на кнопці запуску і сніг, що падає («Я б ще зробив щоб сніг
 * падав, але фпс наїбнеться від того мабуть»). Коли все це є і де воно стоїть, каже {@link XmasGift}.
 *
 * <p>Кліків ніщо з цього не бере. Гірлянди лежать готовими картинками і перемальовуються двічі на секунду, коли
 * перемикаються лампочки. Кожна сніжинка перемальовує лише свої кілька пікселів, а не все вікно. Поки йде гра або
 * вікно згорнуте, усе стоїть, а під салютом іде далі (гаммер: «Поки був салют сніг перестав падати((((»); у полегшеному вигляді снігопаду і блимання немає зовсім.</p>
 */
final class XmasDecor {

    private static final int BLINK = 480, FALL = 50;

    private final JFrame frame;
    private final AbstractButton play;
    private final Lights top = new Lights(true, false), left = new Lights(false, false), right = new Lights(false, true);
    private final Cap cap = new Cap();
    private final Snow snow = new Snow();
    private final Timer blink = new Timer(BLINK, e -> blink()), fall = new Timer(FALL, e -> snow.tick());
    /** Який зараз кадр блимання. */
    private int phase;
    private boolean shown;

    XmasDecor(JFrame frame, AbstractButton play) {
        this.frame = frame;
        this.play = play;
        play.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                cap();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                cap();
            }

            @Override
            public void componentHidden(ComponentEvent e) {
                cap();
            }

            @Override
            public void componentShown(ComponentEvent e) {
                cap();
            }
        });
    }

    /** Рухатись зараз нема для кого. */
    private boolean asleep() {
        return !frame.isShowing() || (frame.getExtendedState() & Frame.ICONIFIED) != 0 || !RunningGame.list().isEmpty()
                || com.gummer.launcher.look.Scrolling.elsewhere(frame);
    }

    private void blink() {
        if (asleep()) return;
        phase = (phase + 1) % PHASES;
        com.gummer.launcher.look.OnePaint all = new com.gummer.launcher.look.OnePaint();
        for (Lights l : new Lights[]{top, left, right}) if (l.isShowing()) all.add(l, new Rectangle(l.getWidth(), l.getHeight()));
        all.paint();
    }

    void drop() {
        blink.stop();
        fall.stop();
        shown = false;
        Container p = top.getParent();
        if (p == null) return;
        for (Component c : new Component[]{top, left, right, cap, snow}) p.remove(c);
        p.repaint();
    }

    void hide() {
        blink.stop();
        fall.stop();
        shown = false;
        for (Component c : new Component[]{top, left, right, cap, snow}) c.setVisible(false);
    }

    /** Розставити. {@code stage}: сторінка збірки у вікні або null, якщо зараз відкрито іншу сторінку. */
    void place(Rectangle stage) {
        JLayeredPane lp = frame.getLayeredPane();
        if (top.getParent() != lp) {
            lp.add(snow, Integer.valueOf(JLayeredPane.DEFAULT_LAYER + 1));
            for (Component c : new Component[]{cap, left, right, top}) lp.add(c, Integer.valueOf(JLayeredPane.DEFAULT_LAYER + 2));
        }
        shown = true;
        int lw = lp.getWidth(), y = SwingUtilities.convertPoint(frame.getContentPane(), 0, 0, lp).y;
        if (lw <= 0) return;
        List<int[]> busy = new ArrayList<int[]>();
        XmasGift.taken(frame.getContentPane(), lp, new Rectangle(0, y + 2, lw, 34), busy);
        top.free(busy);
        put(top, 0, y, lw, Lights.DEEP);

        CommunityDock dock = CommunityDock.main();
        JComponent strip = dock == null ? null : dock.strip();
        if (stage == null || strip == null || !XmasGift.there(strip)) {
            right.setVisible(false);
        } else {
            int x = SwingUtilities.convertPoint(strip, 0, 0, lp).x;
            put(right, x - Lights.WIDE + 4, y + 4, Lights.WIDE, (int) (stage.height * .5));
        }
        if (stage == null || stage.x < 60) left.setVisible(false); // «Бібліотека»: бокового меню немає
        else put(left, stage.x - 4, y + 4, Lights.WIDE, (int) (stage.height * .62));
        if (stage == null || LookTheme.LITE) {
            snow.setVisible(false);
            fall.stop();
        } else {
            put(snow, stage.x, y, stage.width, floor(lp, stage) - y);
            snow.fill();
            if (!fall.isRunning()) fall.start();
        }
        cap();
        if (!LookTheme.LITE && !blink.isRunning()) blink.start();
    }

    /** Низ снігопаду: над полицею збірок, якщо вона внизу на всю сторінку (список під снігом гортався б повільніше). */
    private int floor(JLayeredPane lp, Rectangle stage) {
        int low = stage.y + stage.height;
        for (JScrollPane s : panes(frame.getContentPane(), new ArrayList<JScrollPane>())) {
            Rectangle r = SwingUtilities.convertRectangle(s.getParent(), s.getBounds(), lp);
            if (r.width > stage.width / 2 && r.intersects(stage) && r.y > stage.height / 3) low = Math.min(low, r.y);
        }
        return low;
    }

    private static List<JScrollPane> panes(Container c, List<JScrollPane> out) {
        for (Component x : c.getComponents()) {
            if (!x.isVisible()) continue;
            if (x instanceof JScrollPane) out.add((JScrollPane) x);
            else if (x instanceof Container) panes((Container) x, out);
        }
        return out;
    }

    private static void put(JComponent c, int x, int y, int w, int h) {
        if (c.getX() != x || c.getY() != y || c.getWidth() != w || c.getHeight() != h) c.setBounds(x, y, w, h);
        c.setVisible(true);
    }

    /** Шапка на кнопці запуску. Кнопці без свого тла (власний інтерфейс збірки) лежати їй ні на чому. */
    private void cap() {
        if (!shown || !XmasGift.there(play) || play.getWidth() <= 60 || Boolean.TRUE.equals(play.getClientProperty(UiFace.BARE))) {
            cap.setVisible(false);
            return;
        }
        Point p = SwingUtilities.convertPoint(play, 0, 0, frame.getLayeredPane());
        put(cap, p.x, p.y - Cap.OVER, play.getWidth(), Cap.OVER + 16);
    }

    /** Оздоба на екрані: кліків не бере, малюється з готової картинки. */
    private abstract static class Piece extends JComponent {
        private BufferedImage[] made = {};
        private String key = "";

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        abstract void draw(Graphics2D g, int phase);

        /** Від чого, крім розміру, залежить малюнок. */
        String look() {
            return "";
        }

        final void paint(Graphics g0, int phase, int of) {
            Graphics2D g = (Graphics2D) g0;
            double k = DevicePixels.scale(g);
            int w = DevicePixels.px(getWidth(), k), h = DevicePixels.px(getHeight(), k);
            if (k < 1) { // зменшений знімок вікна під скло
                Graphics2D q = DockUi.smooth(g);
                draw(q, phase);
                q.dispose();
                return;
            }
            String now = w + "x" + h + "@" + k + look();
            if (!now.equals(key)) {
                made = new BufferedImage[of];
                key = now;
            }
            if (made[phase] == null) {
                BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D q = DockUi.smooth(im.createGraphics());
                q.scale(k, k);
                draw(q, phase);
                q.dispose();
                made[phase] = im;
            }
            DevicePixels.draw(g, made[phase], 0, 0, getWidth(), getHeight());
        }
    }

    private static final int PHASES = 3;

    /** Гірлянда: вгорі провисає між гачками, збоку звисає вниз. */
    private final class Lights extends Piece {
        static final int DEEP = 48, WIDE = 22;
        private static final int NAIL = 158, STEP = 17;
        private final boolean across, mirror;
        /** Зайняте кнопками вгорі: {початок, кінець}. */
        private List<int[]> busy = new ArrayList<int[]>();
        private String sign = "";

        Lights(boolean across, boolean mirror) {
            this.across = across;
            this.mirror = mirror;
        }

        void free(List<int[]> taken) {
            StringBuilder b = new StringBuilder(":");
            for (int[] t : taken) b.append(t[0]).append('-').append(t[1]).append(',');
            if (b.toString().equals(sign)) return;
            busy = taken;
            sign = b.toString();
            repaint();
        }

        private boolean clear(double from, double to) {
            for (int[] b : busy) if (b[0] < to && b[1] > from) return false;
            return true;
        }

        @Override
        String look() {
            return sign;
        }

        @Override
        protected void paintComponent(Graphics g) {
            paint(g, LookTheme.LITE ? 0 : phase, PHASES);
        }

        /** У кожному кадрі гасне інша третина лампочок. */
        private boolean on(int i, int phase) {
            return LookTheme.LITE || (i + phase) % PHASES != 0;
        }

        @Override
        void draw(Graphics2D g, int phase) {
            if (across) across(g, phase);
            else down(g, phase);
        }

        private void wire(Graphics2D g, Path2D p, double dy) {
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Graphics2D q = (Graphics2D) g.create();
            q.translate(0, 1.2);
            q.setColor(new Color(0, 0, 0, 70)); // тінь: дріт видно і на світлому фоні
            q.draw(p);
            q.dispose();
            g.setColor(new Color(0x1B6B38));
            g.draw(p);
        }

        private void across(Graphics2D g, int phase) {
            int w = getWidth(), n = Math.max(2, Math.round(w / (float) NAIL));
            double seg = w / (double) n;
            double[] sag = new double[n];
            Path2D.Double p = new Path2D.Double();
            p.moveTo(0, 1);
            for (int i = 0; i < n; i++) {
                sag[i] = clear(i * seg + seg * .2, (i + 1) * seg - seg * .2) ? 17 : 8; // над кнопками майже рівно
                p.quadTo((i + .5) * seg, 1 + 2 * sag[i], (i + 1) * seg, 1);
            }
            wire(g, p, 0);
            int k = 0;
            for (int i = 0; i < n; i++) {
                int m = Math.max(3, (int) Math.round(seg / STEP));
                for (int j = 1; j < m; j++) {
                    double f = j / (double) m;
                    XmasArt.bulb(g, (i + f) * seg, 1 + 4 * sag[i] * f * (1 - f), (f - .5) * -.35, k, on(k, phase));
                    k++;
                }
            }
            for (int i = 1; i < n; i++) {
                double x = i * seg;
                boolean free = clear(x - 14, x + 14);
                XmasArt.toy(g, free ? i - 1 : -1, x, free ? 1 : 0, free ? 2 : 1.6);
            }
        }

        private void down(Graphics2D g, int phase) {
            int h = getHeight() - 24;
            double mid = mirror ? WIDE - 6 : 6;
            Path2D.Double p = new Path2D.Double();
            p.moveTo(mid, 0);
            for (int y = 4; y <= h; y += 4) p.lineTo(mid + 2.5 * Math.sin(y / 23.0), y);
            wire(g, p, 0);
            int k = mirror ? 1 : 0;
            for (int y = 14; y < h - 6; y += STEP + 2, k++) {
                XmasArt.bulb(g, mid + 2.5 * Math.sin(y / 23.0), y, mirror ? 1.05 : -1.05, k, on(k, phase));
            }
            XmasArt.toy(g, mirror ? 5 : 2, mid + 2.5 * Math.sin(h / 23.0) + (mirror ? -2 : 3), h - 4, 1.9);
        }
    }

    private static final class Cap extends Piece {
        static final int OVER = 10;

        @Override
        protected void paintComponent(Graphics g) {
            paint(g, 0, 1);
        }

        @Override
        void draw(Graphics2D g, int phase) {
            XmasArt.cap(g, 2, OVER + 1, getWidth() - 4, 3);
        }
    }

    /** Снігопад над сторінкою збірки. */
    private final class Snow extends JComponent {
        private final Random rnd = new Random();
        private final List<double[]> flakes = new ArrayList<double[]>();
        /** Яка половина сніжинок летить на цьому такті прокрутки. */
        private int half;

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        /** Сніжинка: x, y, швидкість (px/с), розмір, розгойдування, її час (с). */
        private double[] flake(boolean anywhere) {
            double z = rnd.nextDouble();
            return new double[]{rnd.nextDouble() * getWidth(), anywhere ? rnd.nextDouble() * getHeight() : -5, 20 + 26 * z, 2 + Math.round(2 * z), rnd.nextDouble() * 7, 0};
        }

        private Rectangle at(double[] f) {
            int s = (int) f[3];
            return new Rectangle((int) Math.round(f[0] + 9 * Math.sin(f[5] * .8 + f[4])), (int) Math.round(f[1]), s, s);
        }

        /** Сніжинки вже в повітрі: перший кадр зі снігом, а не за мить після показу вікна. */
        void fill() {
            if (getHeight() < 50) return;
            int want = Math.max(16, Math.min(42, getWidth() * getHeight() / 24000));
            while (flakes.size() > want) flakes.remove(flakes.size() - 1);
            while (flakes.size() < want) flakes.add(flake(true));
        }

        void tick() {
            if (asleep() || !isShowing() || getHeight() < 50) return;
            fill();
            List<Rectangle> dirty = new ArrayList<Rectangle>(flakes.size());
            // 29.12.2026 (гаммер: «дроп фпс при скролі ... через одну анімацію»): такт снігу 3-7 мс, тобто кадр прокрутки в
            // будь-якому вікні. Доки щось їде, за такт летить половина сніжинок, кожна вдвічі далі: швидкість та сама
            boolean calm = Glide.any();
            half ^= 1;
            double dt = (calm ? 2 : 1) * FALL / 1000.0;
            for (int i = 0; i < flakes.size(); i++) {
                if (calm && i % 2 != half) continue;
                double[] f = flakes.get(i);
                Rectangle was = at(f);
                dirty.add(was);
                f[5] += dt;
                f[1] += f[2] * dt;
                if (f[1] > getHeight() || f[0] > getWidth()) {
                    double[] next = flake(false);
                    System.arraycopy(next, 0, f, 0, f.length);
                } else {
                    was.add(at(f));
                }
            }
            // не repaint: Swing звів би всі сніжинки в один прямокутник на все вікно; і не по одній: з Direct3D кожна
            // чекала б показу всього вікна (12 мс на такт)
            com.gummer.launcher.look.OnePaint all = new com.gummer.launcher.look.OnePaint();
            for (Rectangle r : dirty) all.add(this, r);
            all.paint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Rectangle clip = g.getClipBounds();
            for (double[] f : flakes) {
                Rectangle r = at(f);
                if (clip != null && !clip.intersects(r)) continue;
                // угорі з'являється, внизу тане
                double a = Math.min(1, Math.min(f[1] + 5, getHeight() - f[1]) / 40);
                g.setColor(new Color(255, 255, 255, (int) Math.max(0, Math.min(255, (110 + 32 * f[3]) * a))));
                g.fillRect(r.x, r.y, r.width, r.height);
            }
        }
    }

    /** Для проби: що зараз показано. */
    @Override
    public String toString() {
        return Arrays.asList(top.isShowing(), left.isShowing(), right.isShowing(), cap.isShowing(), snow.isShowing()) + " " + snow.getBounds() + " " + snow.flakes.size();
    }
}
