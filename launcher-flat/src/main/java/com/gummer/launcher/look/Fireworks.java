/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * 16.12.2026 (тестер: «із кількості користувачів можна зробити пасхальну кнопку ... 3 рази вилітали феєрверки»):
 * пасхалка. Клік по «Користувачів: N» запускає три ракети з плашки: куля, жовто-синє кільце і морда кріпера. Іскри
 * квадратні, як у Minecraft. Нічим себе не видає (ні курсору-руки, ні підказки), кліків не перехоплює, триває ~4 с.
 */
public final class Fireworks extends JComponent {

    private static final String[] CREEPER = {"XX..XX", "XX..XX", "..XX..", ".XXXX.", ".XXXX.", ".X..X."};
    private static final Color[][] COLORS = {
            {new Color(0xFF5A4F), new Color(0xFFB13D), new Color(0xFFF2C2)},
            {new Color(0x2F8BFF), new Color(0xFFD500)},
            {new Color(0x5FE04A), new Color(0x3CA82D)}};
    private static final double FLY = 0.75, GAP = 0.65, LIFE = 1.7;

    private static final class Spark {
        double x, y, vx, vy, age;
        Color color;
    }

    private static Fireworks running;

    private final Random rnd = new Random();
    private final List<Spark> sparks = new ArrayList<Spark>();
    private final Point from;
    private final double[][] goal;
    private final boolean[] burst = new boolean[3];
    private final Timer timer;
    private double time;
    private long last = System.nanoTime();
    private Rectangle dirty = new Rectangle();

    /** 23.12.2026: скільки залпів ще після цього (привітання з 10 000 гравців). */
    private int more;

    /** Привітання: чотири залпи по три ракети знизу вікна, обабіч і над вікном посередині. */
    public static void party(JFrame frame) {
        volley(frame.getRootPane(), 3);
    }

    private static void volley(JRootPane root, int more) {
        if (running != null && running.isShowing()) return;
        JLayeredPane lp = root.getLayeredPane();
        int w = lp.getWidth(), h = lp.getHeight();
        Fireworks f = new Fireworks(new Point(w / 2, h), w, h);
        double shift = more % 2 == 0 ? 0 : 0.07;
        double[][] at = {{0.16 + shift, 0.34 - shift}, {0.84 - shift, 0.28 + shift}, {0.5, 0.16}};
        for (int i = 0; i < 3; i++) f.goal[i] = new double[]{w * at[i][0], h * at[i][1]};
        f.more = more;
        start(f, lp);
    }

    private Fireworks(Point from, int w, int h) {
        this.from = from;
        this.goal = new double[][]{{w * 0.42, h * 0.36}, {w * 0.78, h * 0.30}, {w * 0.60, h * 0.40}};
        timer = new Timer(LookTheme.LITE ? 33 : 16, e -> tick());
    }

    /** Зробити компонент пасхалкою. */
    public static void egg(final JComponent c) {
        c.setRequestFocusEnabled(false); // геймпад (PadNav) не зупиняється на ній
        c.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && c.contains(e.getPoint())) launch(c);
            }
        });
    }

    static void launch(JComponent c) {
        JRootPane root = SwingUtilities.getRootPane(c);
        if (root == null || running != null && running.isShowing()) return; // поки летять, нових не треба
        JLayeredPane lp = root.getLayeredPane();
        start(new Fireworks(SwingUtilities.convertPoint(c, c.getWidth() / 2, 0, lp), lp.getWidth(), lp.getHeight()), lp);
    }

    private static void start(Fireworks f, JLayeredPane lp) {
        f.setBounds(0, 0, lp.getWidth(), lp.getHeight());
        // 19.12.2026 (тест 160: «Поки летів салют підказок не було видно»): салют був у DRAG_LAYER, над підказками і
        // сповіщеннями (POPUP_LAYER). Тепер одразу під ними: над вікном і панеллю чату, але підказка лишається зверху
        lp.add(f, Integer.valueOf(JLayeredPane.POPUP_LAYER - 1));
        running = f;
        f.timer.start();
    }

    @Override
    public boolean contains(int x, int y) {
        return false;
    }

    private void tick() {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - last) / 1e9);
        last = now;
        time += dt;
        for (int i = 0; i < 3; i++) {
            if (burst[i] || time < i * GAP + FLY) continue;
            burst[i] = true;
            explode(i);
        }
        for (Iterator<Spark> it = sparks.iterator(); it.hasNext(); ) {
            Spark s = it.next();
            s.age += dt;
            if (s.age > LIFE) {
                it.remove();
                continue;
            }
            double drag = Math.pow(0.12, dt); // швидко розлітаються і зависають, далі повільно падають
            s.vx *= drag;
            s.vy = s.vy * drag + 38 * dt;
            s.x += s.vx * dt;
            s.y += s.vy * dt;
        }
        if (!isShowing() || burst[2] && sparks.isEmpty()) {
            timer.stop();
            running = null;
            Container p = getParent();
            if (p != null) {
                p.remove(this);
                p.repaint(dirty.x, dirty.y, dirty.width, dirty.height);
                JRootPane root = SwingUtilities.getRootPane(p);
                if (more > 0 && root != null && p.isShowing()) volley(root, more - 1);
            }
            return;
        }
        // перемальовується лише місце, де є іскри, а не все вікно
        Rectangle area = area();
        Rectangle r = dirty.isEmpty() ? area : area.union(dirty);
        dirty = area;
        repaint(r);
    }

    private double[] rocket(int i, double t) {
        double k = (t - i * GAP) / FLY;
        if (k < 0 || k > 1) return null;
        double e = 1 - (1 - k) * (1 - k);
        return new double[]{from.x + (goal[i][0] - from.x) * k, from.y + (goal[i][1] - from.y) * e};
    }

    private Rectangle area() {
        Rectangle r = null;
        for (int i = 0; i < 3; i++) {
            for (int k = 0; k < 6; k++) {
                double[] p = rocket(i, time - k * 0.022);
                if (p != null) r = add(r, p[0], p[1]);
            }
        }
        for (Spark s : sparks) r = add(r, s.x, s.y);
        if (r == null) return new Rectangle();
        r.grow(10, 10);
        return r;
    }

    private static Rectangle add(Rectangle r, double x, double y) {
        if (r == null) return new Rectangle((int) x, (int) y, 1, 1);
        r.add((int) x, (int) y);
        return r;
    }

    private void explode(int kind) {
        double cx = goal[kind][0], cy = goal[kind][1];
        if (kind == 2) {
            for (int y = 0; y < CREEPER.length; y++) {
                for (int x = 0; x < CREEPER[y].length(); x++) {
                    if (CREEPER[y].charAt(x) != 'X') continue;
                    // по 9 іскор на клітинку, без розкиду: морду має бути видно
                    for (int k = 0; k < 9; k++) {
                        spark(cx, cy, (x + (k % 3) / 3.0 - 2.83) * 62, (y + (k / 3) / 3.0 - 2.83) * 62, kind);
                    }
                }
            }
            return;
        }
        int n = LookTheme.LITE ? 70 : 120;
        for (int k = 0; k < n; k++) {
            double a = 2 * Math.PI * k / n;
            double v = kind == 0 ? 240 * Math.sqrt(rnd.nextDouble()) : k % 3 == 0 ? 110 : 220 + rnd.nextInt(12);
            spark(cx, cy, Math.cos(a) * v, Math.sin(a) * v, kind);
        }
    }

    private void spark(double x, double y, double vx, double vy, int kind) {
        Spark s = new Spark();
        s.x = x;
        s.y = y;
        s.vx = vx;
        s.vy = vy;
        s.color = COLORS[kind][rnd.nextInt(COLORS[kind].length)];
        sparks.add(s);
    }

    @Override
    protected void paintComponent(Graphics g) {
        for (int i = 0; i < 3; i++) {
            for (int k = 0; k < 6; k++) { // ракета з хвостом
                double[] p = rocket(i, time - k * 0.022);
                if (p == null) continue;
                Color c = k == 0 ? Color.WHITE : COLORS[i][0];
                g.setColor(LookTheme.alpha(c, 255 - k * 40));
                int s = k == 0 ? 6 : 4;
                g.fillRect((int) p[0] - s / 2, (int) p[1] - s / 2, s, s);
            }
        }
        for (Spark s : sparks) {
            double left = 1 - s.age / LIFE;
            g.setColor(LookTheme.alpha(s.age < 0.08 ? Color.WHITE : s.color, (int) (255 * Math.min(1, left * 1.8))));
            int z = left > 0.35 ? 5 : 3;
            g.fillRect((int) s.x - z / 2, (int) s.y - z / 2, z, z);
        }
    }
}
