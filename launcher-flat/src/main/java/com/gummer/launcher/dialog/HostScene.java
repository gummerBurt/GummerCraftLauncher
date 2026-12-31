/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.DevicePixels;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * 25.12.2026: світ сервера на «Головній» вікна «Мій сервер», той самий малюнок, що на сайті хоста ({@code art.js}): день, коли
 * сервер працює, ніч, коли вимкнений, світанок під час запуску, вечір під час зупинки, гроза після збою. Біля будинку стоять
 * ті, хто зараз на сервері. Малюнок нерухомий.
 */
final class HostScene extends JComponent {

    /** Кольори за порядком: три неба, пагорб, трава, земля, грудка, стіна, дошка, дах, дах 2, двері, вікно, листя, тінь, стовбур, камінь. */
    enum Mood {
        DAY(0x7CC4F5, 0xA3D8FA, 0xCDECFB, 0x8FCF98, 0x5FB84E, 0x9A6B43, 0x855A37, 0xC99A62, 0xA87C4A, 0xA8483C, 0xBD564A, 0x7A5230, 0xFFE58A, 0x3F9C46, 0x348A3B, 0x7A5230, 0x8F979C),
        NIGHT(0x131A3A, 0x1C2650, 0x2A3768, 0x24405A, 0x2F6148, 0x4B3A35, 0x3E302C, 0x6D5A55, 0x5A4A48, 0x5B3440, 0x673C49, 0x453636, 0x2B3354, 0x255542, 0x1F4838, 0x46373A, 0x525A6B),
        DAWN(0x6F7FC4, 0xE69A9C, 0xFFD09A, 0x7FA58C, 0x519A55, 0x825B43, 0x714E39, 0xB48260, 0x96694C, 0xA8483C, 0xBD564A, 0x7A5230, 0xFFE58A, 0x3A8449, 0x31743F, 0x7A5230, 0x8F979C),
        DUSK(0x4C4F94, 0xB8678C, 0xF0A070, 0x5F7F7C, 0x44804F, 0x6E4F40, 0x5E4336, 0x96705A, 0x7C5B4A, 0xA8483C, 0xBD564A, 0x7A5230, 0xFFE58A, 0x33704A, 0x2B6140, 0x7A5230, 0x8F979C),
        STORM(0x4B5563, 0x65707E, 0x85909B, 0x5F7A6C, 0x467A4C, 0x6B5140, 0x5B4435, 0x8F7356, 0x775E46, 0xA8483C, 0xBD564A, 0x7A5230, 0x39424E, 0x356B42, 0x2D5D38, 0x7A5230, 0x8F979C);

        final Color[] c;

        Mood(int... rgb) {
            c = new Color[rgb.length];
            for (int i = 0; i < rgb.length; i++) c[i] = new Color(rgb[i]);
        }

        /** Земля під картиною: на ній стоять стан і кнопки. */
        Color ground() {
            return c[GROUND];
        }
    }

    private static final int HILL = 3, GRASS = 4, GROUND = 5, CLOD = 6, WALL = 7, PLANK = 8, ROOF = 9, ROOF2 = 10, DOOR = 11, WINDOW = 12, LEAF = 13, SHADE = 14, TRUNK = 15, STONE = 16;
    /** Малюнок завширшки 120 клітинок, видно середину. */
    private static final int W = 120, H = 34, FLOOR = 28;
    /** Скільки гравців стоїть біля будинку. */
    private static final int MOST = 6;
    private final Mood mood;
    private final List<String> who;
    /** Вузька смужка: видно стільки рядків малюнка, решта ширини це ще дерева і пагорби. 0: звичайна картина. */
    private final int rows;

    HostScene(Mood mood, List<String> who) {
        this(mood, who, 0);
    }

    HostScene(Mood mood, List<String> who, int rows) {
        this.mood = mood;
        this.who = who;
        this.rows = rows;
    }

    /** {@code name}: настрій з опису сервісу ({@code home.states}). */
    static Mood mood(String name, boolean crash) {
        if (crash) return Mood.STORM;
        for (Mood m : Mood.values()) if (m.name().equalsIgnoreCase(name)) return m;
        return Mood.DAY;
    }

    /** Готова картина у фізичних пікселях, одна на лаунчер: кілька сотень фігур на кожен кадр прокрутки не малюються. Потік Swing. */
    private static BufferedImage drawn;
    private static String drawnIs = "";

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        AffineTransform at = g.getTransform();
        double s = at.getScaleX();
        if (!DevicePixels.plain(at) || Math.abs(at.getScaleY() - s) > 1e-6) {
            picture(g, getWidth(), getHeight());
            g.dispose();
            return;
        }
        // ті самі пікселі, що їх Swing дає компоненту; знизу запас, бо при прокрутці висота гуляє на піксель
        int x = snap(at.getTranslateX()), y = snap(at.getTranslateY()), pw = snap(at.getTranslateX() + getWidth() * s) - x, ph = (int) Math.ceil(getHeight() * s) + 1;
        String is = mood + "|" + who.subList(0, Math.min(MOST, who.size())) + "|" + pw + "x" + ph + "|" + s + "|" + rows;
        if (pw <= 0) {
            g.dispose();
            return;
        }
        if (drawn == null || !is.equals(drawnIs)) {
            BufferedImage i = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D b = i.createGraphics();
            b.scale(s, s);
            picture(b, pw / s, getHeight()); // до краю останнього пікселя: інакше справа лишалась напівпрозора смужка
            b.dispose();
            drawn = i;
            drawnIs = is;
        }
        g.setTransform(new AffineTransform());
        g.drawImage(drawn, x, y, null);
        g.dispose();
    }

    static int snap(double v) {
        return (int) Math.ceil(v - .5 - 1e-6);
    }

    private void picture(Graphics2D g0, double w, double h) {
        Graphics2D g = DockUi.smooth(g0);
        java.awt.geom.Area shape = new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h + 12, 12, 12));
        g.setPaint(mood.c[0]);
        g.fill(shape); // згладжені верхні кути, решта малюнка всередині
        g.clip(shape);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        double k = rows > 0 ? h / rows : Math.max((w + 1) / (double) W, h / (double) H);
        int all = rows > 0 ? Math.max(W, (int) Math.ceil((w + 1) / k / 8) * 8) : W, o = (all - W) / 2; // o: де починається звичайна картина
        Pen p = new Pen(g, k, (int) ((w - all * k) / 2), (int) (h - H * k));
        Color[] c = mood.c;
        boolean night = mood == Mood.NIGHT, storm = mood == Mood.STORM;
        HostSkin.Dice r = new HostSkin.Dice("world");
        p.box(0, 8, all, 8, c[1]);
        p.box(0, 16, all, 12, c[2]);
        for (int i = 0; i < 34; i++) {
            int x = r.roll(all), y = r.roll(18) - 3;
            if (night) p.box(x, y, .5, .5, new Color(255, 255, 255, 230));
        }
        if (night) {
            p.box(o + 82, 3, 6, 6, new Color(0xE8EEFC));
            p.box(o + 83, 6, 2, 2, new Color(0xC9D3EC));
            p.box(o + 86, 4, 1, 1, new Color(0xC9D3EC));
        } else if (!storm) {
            double y = mood == Mood.DAWN ? 13 : mood == Mood.DUSK ? 16 : rows > 0 ? 11 : 3;
            p.box(o + 82, y, 7, 7, new Color(0xFFD34D));
            p.box(o + 83, y + 1, 5, 5, new Color(0xFFF0A8));
        }
        Color cloud = storm ? new Color(0xAA, 0xB3, 0xBD, 235) : new Color(255, 255, 255, night ? 31 : mood == Mood.DAY ? 235 : 140);
        for (int[] at : new int[][]{{34, 4}, {66, 8}, {100, 3}, {8, 7}}) cloud(p, o + at[0], at[1] + (rows > 0 ? 7 : 0), cloud);
        for (int x = o - 24, i = 0; x > -14; x -= 31, i++) {
            cloud(p, x, 11 + i % 2 * 3, cloud);
            cloud(p, all - 14 - x, 13 - i % 2 * 2, cloud);
        }
        for (int i = 0; i < all / 4; i++) {
            long top = Math.round(18 + 3 * Math.sin(i / 3.1) + 2 * Math.sin(i / 1.3));
            p.box(i * 4, top, 4, H - top, c[HILL]);
        }
        tree(p, o + 30, FLOOR - 12);
        tree(p, o + 80, FLOOR - 11);
        tree(p, o + 10, FLOOR - 12);
        tree(p, o + 104, FLOOR - 12);
        for (int x = o - 11, i = 0; x > -8; x -= i % 3 == 0 ? 14 : 23, i++) {
            tree(p, x, FLOOR - 11 - i % 2);
            tree(p, all - 8 - x + i % 2 * 5, FLOOR - 12 + i % 2);
        }
        house(p, o + 42, FLOOR - 12);
        p.box(0, FLOOR + 1.5, all, 8, c[GROUND]);
        p.box(0, FLOOR, all, 1.5, c[GRASS]);
        for (int i = 0; i < all / 3; i++) {
            int x = r.roll(all);
            p.box(x, FLOOR + 1.5, 1 + r.roll(2), .8, c[GRASS]);
        }
        for (int i = 0; i < 36 * all / W; i++) {
            int x = r.roll(all);
            p.box(x, FLOOR + 2.5 + r.roll(4), 1, .8, c[CLOD]);
        }
        if (night) {
            sleep(p, o + 61, 15, .6, 110);
            sleep(p, o + 64, 11, .85, 180);
            sleep(p, o + 68, 6, 1.1, 255);
        }
        if (storm) for (int i = 0; i < all / 3; i++) {
            int x = r.roll(all);
            p.box(x, r.roll(28) - 2, .3, 1.6, new Color(0xCF, 0xD9, 0xE4, 178));
        }
        for (int i = 0; i < Math.min(MOST, who.size()); i++) person(g, p, who.get(i), o + 63 + i * 5.5);
        g.dispose();
    }

    private static void cloud(Pen p, int x, int y, Color c) {
        p.box(x, y + 1, 14, 2, c);
        p.box(x + 3, y, 7, 1, c);
        p.box(x + 2, y + 3, 9, 1, c);
    }

    private static void sleep(Pen p, double x, double y, double s, int alpha) {
        Color c = new Color(0xDF, 0xE6, 0xFF, alpha);
        p.box(x, y, 4 * s, s, c);
        p.box(x + 2 * s, y + s, s, s, c);
        p.box(x + s, y + 2 * s, s, s, c);
        p.box(x, y + 3 * s, 4 * s, s, c);
    }

    private void tree(Pen p, int x, int y) {
        Color leaf = mood.c[LEAF], shade = mood.c[SHADE];
        p.box(x + 3, y + 7, 2, 5, mood.c[TRUNK]);
        p.box(x, y + 2, 8, 5, leaf);
        p.box(x + 1, y, 6, 2, leaf);
        p.box(x + 5, y + 3, 3, 4, shade);
        p.box(x + 1, y + 4, 1, 1, shade);
        p.box(x + 3, y + 1, 1, 1, shade);
    }

    private void house(Pen p, int x, int y) {
        Color[] c = mood.c;
        p.box(x + 12, y - 4, 2, 5, c[STONE]);
        if (mood == Mood.DAY) {
            Color smoke = new Color(255, 255, 255, 217);
            p.box(x + 12, y - 6, 1, 1, smoke);
            p.box(x + 13, y - 8, 2, 1, smoke);
            p.box(x + 12, y - 10, 2, 1, smoke);
        }
        p.box(x + 1, y + 4, 16, 8, c[WALL]);
        p.box(x + 1, y + 6, 16, .4, c[PLANK]);
        p.box(x + 1, y + 9, 16, .4, c[PLANK]);
        for (int i = 0; i < 4; i++) p.box(x - 1 + i * 2, y + 3 - i, 20 - i * 4, 1, c[i % 2 == 0 ? ROOF : ROOF2]);
        p.box(x + 7, y + 7, 4, 5, c[DOOR]);
        p.box(x + 9.5, y + 9.5, .6, .6, new Color(0xF2C94C));
        for (int a : new int[]{x + 3, x + 13}) {
            p.box(a - .5, y + 5.5, 3, 3, c[PLANK]);
            p.box(a, y + 6, 2, 2, c[WINDOW]);
        }
    }

    /** Гравець, намальований за ніком: той самий, що на сайті. */
    private static void person(Graphics2D g, Pen p, String nick, double x) {
        double y = FLOOR - 9;
        HostSkin.Face f = new HostSkin.Face(nick, (int) Math.round(4 * p.k));
        p.box(x + .5, y + 4, 3, 3, f.wear);
        p.box(x - .5, y + 4, 1, 2.5, f.wear);
        p.box(x + 3.5, y + 4, 1, 2.5, f.wear);
        p.box(x - .5, y + 6.5, 1, .5, f.skin);
        p.box(x + 3.5, y + 6.5, 1, .5, f.skin);
        p.box(x + .5, y + 7, 1.5, 2, new Color(0x39466B));
        p.box(x + 2, y + 7, 1.5, 2, new Color(0x303B5C));
        f.paintIcon(null, g, p.x(x), p.y(y));
    }

    private static final class Pen {
        final Graphics2D g;
        final double k;
        final int dx, dy;

        Pen(Graphics2D g, double k, int dx, int dy) {
            this.g = g;
            this.k = k;
            this.dx = dx;
            this.dy = dy;
        }

        int x(double v) {
            return dx + (int) Math.round(v * k);
        }

        int y(double v) {
            return dy + (int) Math.round(v * k);
        }

        void box(double x, double y, double w, double h, Color c) {
            g.setColor(c);
            g.fillRect(x(x), y(y), Math.max(1, x(x + w) - x(x)), Math.max(1, y(y + h) - y(y)));
        }
    }
}
