/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * 24.12.2026: різдвяні малюнки пікселями, без картинок: ялинка з гірляндами, пакунок з бантом, сніговичок, сніг, нічна
 * галявина ({@link XmasGift}), лампочки, іграшки і снігові шапки ({@link XmasDecor}). Час {@code t} у секундах.
 */
final class XmasArt {

    /** Ялинка: клітинок завширшки і заввишки (разом із зіркою і стовбуром). */
    static final int TREE_W = 25, TREE_H = 32;
    /** Пакунок: ширина і висота без банта, висота банта. */
    static final int BOX_W = 18, BOX_H = 14, BOW_H = 5;
    private static final int LID_H = 4;

    private static final Color[] BULBS = {new Color(0xFF4B45), new Color(0xFFD23F), new Color(0x4AA8FF), new Color(0x7DFF7A), new Color(0xFF7BD0)};
    private static final int[] GREEN = {0x0F4A26, 0x17632F, 0x1F7A3B, 0x2B9148};

    /** Колір клітинки ялинки без вогників (0: порожньо). */
    private static final int[][] TREE = new int[TREE_H][TREE_W];
    /** Вогники: x, y, колір. */
    private static final int[][] LIGHTS;

    static {
        int mid = TREE_W / 2;
        java.util.List<int[]> lights = new java.util.ArrayList<int[]>();
        // чотири яруси: верхній ряд кожного вужчий за нижній попереднього, краї зубчасті, на кінчиках гілок сніг
        int[][] tiers = {{3, 8, 1, 5}, {7, 14, 2, 8}, {12, 21, 4, 10}, {18, 28, 5, 12}};
        for (int[] q : tiers) {
            for (int y = q[0]; y <= q[1]; y++) {
                int half = q[2] + (int) Math.round((q[3] - q[2]) * (y - q[0]) / (double) (q[1] - q[0]));
                for (int x = mid - half; x <= mid + half; x++) {
                    boolean low = y == q[1];
                    if (low && Math.abs(x - mid) % 3 == 1) continue;
                    double shade = noise(x, y) * 1.6 + (mid - x) / (double) TREE_W * 1.6 + 1.1 - (y == q[1] - 1 ? .5 : 0);
                    TREE[y][x] = GREEN[Math.max(0, Math.min(3, (int) shade))];
                    if (low || y == q[1] - 1 && Math.abs(x - mid) >= half - 1) TREE[y][x] = noise(x, y + 9) > .35 ? 0xF4FAFF : 0xCFE3F5;
                }
            }
        }
        for (int y = 29; y < TREE_H; y++) for (int x = mid - 1; x <= mid + 1; x++) TREE[y][x] = x == mid - 1 ? 0x7A4A22 : 0x5E3717;
        // гірлянди провисають навскіс через кожен ярус
        for (int k = 0; k < 4; k++) {
            int[] q = tiers[k];
            int y0 = q[0] + (k == 0 ? 2 : 3), n = 0;
            for (int x = mid - q[3]; x <= mid + q[3]; x += 2) {
                double f = (x - mid) / (double) q[3];
                int y = (int) Math.round(y0 + 1.6 * (1 - f * f) + f * (k % 2 == 0 ? 1.4 : -1.4)) + (k == 3 ? 1 : 0);
                if (y < 0 || y >= TREE_H || TREE[y][x] == 0 || TREE[y][x] > 0xC00000) continue;
                lights.add(new int[]{x, y, (n++ + k) % BULBS.length});
            }
        }
        LIGHTS = lights.toArray(new int[0][]);
    }

    private XmasArt() {
    }

    private static double noise(int x, int y) {
        int n = x * 374761393 + y * 668265263;
        n = (n ^ n >>> 13) * 1274126177;
        return ((n ^ n >>> 16) & 0xFFFF) / 65535.0;
    }

    /** Клітинка: краї сусідніх округлюються однаково, без щілин. */
    private static void cell(Graphics2D g, double x, double y, double u, double cx, double cy, double w, double h) {
        int x0 = (int) Math.round(x + cx * u), y0 = (int) Math.round(y + cy * u);
        g.fillRect(x0, y0, (int) Math.round(x + (cx + w) * u) - x0, (int) Math.round(y + (cy + h) * u) - y0);
    }

    private static Graphics2D hard(Graphics2D g) {
        Graphics2D p = (Graphics2D) g.create();
        p.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        return p;
    }

    private static Color alpha(Color c, double a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.max(0, Math.min(255, a)));
    }

    static void glow(Graphics2D g, double x, double y, double r, Color c, double a) {
        if (a <= 1 || r <= 0) return;
        Paint old = g.getPaint();
        g.setPaint(new RadialGradientPaint((float) x, (float) y, (float) r, new float[]{0f, 1f}, new Color[]{alpha(c, a), alpha(c, 0)}));
        g.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
        g.setPaint(old);
    }

    /** Ялинка з лівим верхнім кутом у {@code x}, {@code y}, клітинка {@code u}. */
    static void tree(Graphics2D g, double x, double y, double u, double t) {
        Graphics2D p = hard(g);
        for (int r = 0; r < TREE_H; r++) {
            for (int c = 0; c < TREE_W; c++) {
                if (TREE[r][c] == 0) continue;
                p.setColor(new Color(TREE[r][c]));
                cell(p, x, y, u, c, r, 1, 1);
            }
        }
        for (int[] l : LIGHTS) {
            // три хвилі навпереміну, кожна світить свою третину
            double on = .5 + .5 * Math.sin(t * 2.6 + l[2] * 2.1 + l[1] * .5);
            Color c = BULBS[l[2]];
            glow(g, x + (l[0] + .5) * u, y + (l[1] + .5) * u, u * 2.4, c, 150 * on);
            double d = .42 + .58 * on;
            p.setColor(new Color((int) (c.getRed() * d), (int) (c.getGreen() * d), (int) (c.getBlue() * d)));
            cell(p, x, y, u, l[0], l[1], 1, 1);
        }
        // зірка
        double beat = .5 + .5 * Math.sin(t * 2), sx = TREE_W / 2.0;
        glow(g, x + sx * u, y + 2 * u, u * (5 + beat), new Color(0xFFE27A), 120 + 70 * beat);
        int s = TREE_W / 2;
        p.setColor(new Color(0xFFD23F));
        cell(p, x, y, u, s, 0, 1, 4);
        cell(p, x, y, u, s - 2, 1, 5, 1);
        cell(p, x, y, u, s - 1, 2, 3, 1);
        p.setColor(new Color(0xFFF6B8));
        cell(p, x, y, u, s, 1, 1, 1);
        p.dispose();
    }

    /**
     * Пакунок: {@code x} середина, {@code y} низ, клітинка {@code u}. {@code lift}: на скільки клітинок піднято кришку,
     * {@code turn}: її нахил (рад), {@code lid} її видимість 0..1.
     */
    static void box(Graphics2D g, double x, double y, double u, double lift, double turn, double lid) {
        Graphics2D p = hard(g);
        double left = x - BOX_W * u / 2, top = y - BOX_H * u, w = BOX_W;
        // коробка вужча за кришку на клітинку з кожного боку
        fill(p, 0xC92F2B, left, top, u, 1, LID_H, w - 2, BOX_H - LID_H);
        fill(p, 0xE2483F, left, top, u, 1, LID_H, 3, BOX_H - LID_H);
        fill(p, 0x9E231F, left, top, u, w - 3, LID_H, 2, BOX_H - LID_H);
        fill(p, 0x8B1D1A, left, top, u, 1, LID_H, w - 2, 1);
        fill(p, 0x9E231F, left, top, u, 1, BOX_H - 1, w - 2, 1);
        for (int i = 0; i < 6; i++) { // горошок
            fill(p, 0xF6B4AD, left, top, u, i % 2 == 0 ? 3 + (i / 2) % 2 : 12 + i / 2 % 2, LID_H + 2 + i / 2 * 3, 1, 1);
        }
        fill(p, 0xFFD23F, left, top, u, w / 2 - 1.5, LID_H, 3, BOX_H - LID_H);
        fill(p, 0xD99A1C, left, top, u, w / 2 + .5, LID_H, 1, BOX_H - LID_H);
        if (lift > .2) fill(p, 0x3A0B0A, left, top, u, 2, LID_H, w - 4, 1); // видно темне нутро
        p.dispose();
        if (lid <= 0) return;
        Graphics2D k = hard(g);
        if (lid < 1) k.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) lid));
        if (turn != 0) k.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        AffineTransform a = new AffineTransform();
        a.rotate(turn, x, top - lift * u + LID_H * u / 2);
        k.transform(a);
        double ly = top - lift * u;
        fill(k, 0xE2483F, left, ly, u, 0, 0, w, LID_H);
        fill(k, 0xF26A5F, left, ly, u, 0, 0, w, 1);
        fill(k, 0xB02824, left, ly, u, 0, LID_H - 1, w, 1);
        fill(k, 0xFFD23F, left, ly, u, w / 2 - 1.5, 0, 3, LID_H);
        fill(k, 0xD99A1C, left, ly, u, w / 2 + .5, 0, 1, LID_H);
        // бант: дві петлі і вузол
        String[] bow = {"..YYY.....YYY..", ".YyyYY...YYyyY.", ".Yy.yYY.YYy.yY.", ".YYyyYYYYYyyYY.", "...YYYyyyYYY..."};
        for (int r = 0; r < bow.length; r++) {
            for (int c = 0; c < bow[r].length(); c++) {
                char q = bow[r].charAt(c);
                if (q != '.') fill(k, q == 'Y' ? 0xFFD23F : 0xD99A1C, left, ly, u, w / 2 - bow[r].length() / 2.0 + c, r - BOW_H, 1, 1);
            }
        }
        k.dispose();
    }

    private static void fill(Graphics2D g, int rgb, double x, double y, double u, double cx, double cy, double w, double h) {
        g.setColor(new Color(rgb));
        cell(g, x, y, u, cx, cy, w, h);
    }

    /** Замет снігу: горбок шириною {@code w} з низом у {@code y}. */
    static void drift(Graphics2D g, double x, double y, double w, double h, double u) {
        Graphics2D p = hard(g);
        int cols = (int) Math.ceil(w / u);
        for (int c = 0; c < cols; c++) {
            double f = (c + .5) / cols * 2 - 1, top = Math.round((h * Math.pow(1 - f * f, .6)) / u - noise(c, 3) * .8);
            if (top <= 0) continue;
            p.setColor(new Color(0xF4FAFF));
            cell(p, x, y - top * u, u, c, 0, 1, top);
            p.setColor(new Color(0xCFE3F5));
            cell(p, x, y - top * u, u, c, Math.max(1, top - 1), 1, Math.min(1, top - 1));
        }
        p.dispose();
    }

    /** Сніг, що падає в прямокутнику {@code w} на {@code h}: угорі й унизу тане. */
    static void snow(Graphics2D g, int w, int h, int n, double t, int seed, double strong) {
        Graphics2D p = hard(g);
        Random r = new Random(seed);
        for (int i = 0; i < n; i++) {
            double x0 = r.nextDouble(), y0 = r.nextDouble(), v = .06 + .07 * r.nextDouble(), z = r.nextDouble();
            double q = (y0 + t * v) % 1, x = x0 * w + Math.sin(t * .9 + i * 1.7) * 7;
            int s = 2 + (int) (z * 2.4);
            p.setColor(new Color(255, 255, 255, (int) (strong * (130 + 110 * z) * Math.min(1, Math.min(q, 1 - q) * 7))));
            p.fillRect((int) x, (int) (q * h), s, s);
        }
        p.dispose();
    }

    /** Нічна галявина: небо із зорями, місяць, темний ліс, сніг. Не рухається, тож малюється раз. */
    static BufferedImage night(int w, int h, double k) {
        BufferedImage im = new BufferedImage((int) Math.ceil(w * k), (int) Math.ceil(h * k), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = DockUi.smooth(im.createGraphics());
        g.scale(k, k);
        g.setPaint(new LinearGradientPaint(0, 0, 0, h, new float[]{0f, .55f, 1f}, new Color[]{new Color(0x0C1638), new Color(0x233B77), new Color(0x4A6FB0)}));
        g.fillRect(0, 0, w, h);
        Graphics2D p = hard(g);
        Random r = new Random(25);
        for (int i = 0; i < 70; i++) {
            int s = r.nextInt(5) == 0 ? 3 : 2;
            p.setColor(new Color(255, 255, r.nextInt(3) == 0 ? 200 : 255, 70 + r.nextInt(150)));
            p.fillRect(r.nextInt(w), (int) (r.nextDouble() * h * .55), s, s);
        }
        double mx = w * .655, my = h * .16;
        glow(g, mx, my, 70, new Color(0xDCE8FF), 90);
        p.setColor(new Color(0xF2F6FF));
        for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) if (x * x + y * y <= 18) cell(p, mx, my, 5, x, y, 1, 1);
        p.setColor(new Color(0xCAD6EE));
        cell(p, mx, my, 5, -2, -1, 2, 2);
        cell(p, mx, my, 5, 1, 1, 1, 1);
        cell(p, mx, my, 5, 0, -3, 1, 1);
        // два ряди далекого лісу
        for (int row = 0; row < 2; row++) {
            p.setColor(new Color(row == 0 ? 0x1D3563 : 0x142850));
            double base = h * (row == 0 ? .74 : .8);
            for (double x = -20; x < w + 20; ) {
                double tw = 26 + r.nextInt(26), th = 42 + r.nextInt(46) - row * 6;
                Path2D.Double tri = new Path2D.Double();
                int steps = 7;
                tri.moveTo(x, base);
                for (int i = 0; i < steps; i++) {
                    tri.lineTo(x + tw / 2 * i / steps, base - th * (i + 1) / steps);
                    tri.lineTo(x + tw / 2 * (i + 1) / steps, base - th * (i + 1) / steps);
                }
                for (int i = steps; i > 0; i--) {
                    tri.lineTo(x + tw - tw / 2 * i / steps, base - th * i / steps);
                    tri.lineTo(x + tw - tw / 2 * (i - 1) / steps, base - th * i / steps);
                }
                tri.lineTo(x + tw, base);
                tri.closePath();
                p.fill(tri);
                x += tw * .72;
            }
            p.fillRect(0, (int) base, w, h);
        }
        // сніг: хвилястий край сходинками
        int u = 5;
        for (int x = 0; x < w; x += u) {
            double y = h * .82 + 7 * Math.sin(x / 71.0) + 4 * Math.sin(x / 29.0 + 1);
            int top = (int) (Math.round(y / u) * u);
            p.setColor(new Color(0xF4FAFF));
            p.fillRect(x, top, u, h - top);
            p.setColor(new Color(0xDCEAF8));
            p.fillRect(x, top + 3 * u, u, h);
            p.setColor(new Color(0xC6DAEE));
            p.fillRect(x, top + 7 * u, u, h);
        }
        p.dispose();
        g.dispose();
        return im;
    }

    /** Промені світла від точки, повільно обертаються. */
    static void rays(Graphics2D g, double x, double y, double r, double t, double a) {
        if (a <= 1) return;
        Paint old = g.getPaint();
        Color c = new Color(0xFFE9A8);
        g.setPaint(new RadialGradientPaint((float) x, (float) y, (float) r, new float[]{0f, 1f}, new Color[]{alpha(c, a), alpha(c, 0)}));
        for (int i = 0; i < 12; i++) {
            double b = t * .35 + i * Math.PI / 6, d = i % 2 == 0 ? .13 : .08;
            Path2D.Double q = new Path2D.Double();
            q.moveTo(x, y);
            q.lineTo(x + r * Math.cos(b - d), y + r * Math.sin(b - d));
            q.lineTo(x + r * Math.cos(b + d), y + r * Math.sin(b + d));
            q.closePath();
            g.fill(q);
        }
        g.setPaint(old);
    }

    // ------------------------------------------------------------------ сніговичок, шапка, прикраси гірлянди

    /** Кольори малюнків рядками. */
    private static int ink(char c) {
        switch (c) {
            case 'W': return 0xF8FCFF;
            case 'S': return 0xD9E8F6;
            case 'D': return 0xB7CFE5;
            case 'K': return 0x20242E;
            case 'k': return 0x3A4150;
            case 'O': return 0xF58A23;
            case 'o': return 0xC9661A;
            case 'R': return 0xE0382F;
            case 'r': return 0xA92320;
            case 'P': return 0xF7B7B2;
            case 'G': return 0x2FA24E;
            case 'g': return 0x1D7237;
            case 'Y': return 0xFFD23F;
            case 'y': return 0xD99A1C;
            case 'B': return 0xB9783F;
            case 'b': return 0x8A5426;
            case 'L': return 0x4AA8FF;
            case 'l': return 0x2B74C4;
            default: return -1;
        }
    }

    private static void art(Graphics2D p, String[] rows, double x, double y, double u) {
        for (int r = 0; r < rows.length; r++) {
            for (int c = 0; c < rows[r].length(); c++) {
                int rgb = ink(rows[r].charAt(c));
                if (rgb >= 0) fill(p, rgb, x, y, u, c, r, 1, 1);
            }
        }
    }

    /** Сніговичок: клітинок завширшки і заввишки, без рук. */
    static final int MAN_W = 20, MAN_H = 24;
    private static final String[] MAN = {
            "......KKKKKKKK......",
            "......KkKKKKKK......",
            "......KkKKKKKK......",
            "......GGGGGGGg......",
            "....KKKKKKKKKKKK....",
            ".....WWWWWWWWWS.....",
            "....WWWWWWWWWWSS....",
            "....WWWWWWWWWWSS....",
            "....WWWWWWWWWWSS....",
            "....WWWWWWWWWWSS....",
            "....WPWWWWWWPWSS....",
            "....WWKWWWWKWSSS....",
            ".....WWKKKKWSSS.....",
            "....RRRRRRRRRRRr....",
            "...RRRrRRRrRRRrrr...",
            "...WWWWWWWWRRrSSS...",
            "..WWWWWWWWWRRrSSSS..",
            "..WWWWWKWWWRRrSSSS..",
            ".WWWWWWWWWWRRrSSSSD.",
            ".WWWWWWWWWWrRrSSSSD.",
            ".WWWWWWKWWWWWSSSSSD.",
            ".WWWWWWWWWWWWSSSSDD.",
            "..WWWWWWWWWWSSSSDD..",
            "...SSSSSSSSSSDDDD..."};

    /** Сніговичок: {@code x} середина, {@code y} низ. Кліпає очима і час від часу махає рукою. */
    static void snowman(Graphics2D g, double x, double y, double u, double t) {
        double left = x - MAN_W * u / 2, top = y - MAN_H * u;
        // махає 1,8 с з кожних 6; решту часу рука трохи хитається
        double q = t % 6, wave = q < 1.8 ? Math.sin(q / 1.8 * Math.PI * 6) * .38 * Math.sin(q / 1.8 * Math.PI) : Math.sin(t * 1.1) * .03;
        Graphics2D a = DockUi.smooth(g);
        a.setStroke(new BasicStroke((float) (u * .95), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        a.setColor(new Color(0x6B4423));
        arm(a, left + 2.6 * u, top + 16.4 * u, -Math.PI + .5 + Math.sin(t * 1.1 + 1) * .03, u);
        arm(a, left + 17.4 * u, top + 16.4 * u, -.82 + wave, u);
        a.dispose();
        Graphics2D p = hard(g);
        art(p, MAN, left, top, u);
        // очі
        if (t % 4.3 < .16) {
            fill(p, 0x20242E, left, top, u, 6, 9, 2, 1);
            fill(p, 0x20242E, left, top, u, 11, 9, 2, 1);
        } else {
            fill(p, 0x20242E, left, top, u, 6, 7.5, 1.6, 2);
            fill(p, 0x20242E, left, top, u, 11, 7.5, 1.6, 2);
            fill(p, 0xFFFFFF, left, top, u, 6, 7.5, .6, .7);
            fill(p, 0xFFFFFF, left, top, u, 11, 7.5, .6, .7);
        }
        // морквина дивиться трохи вбік
        fill(p, 0xF58A23, left, top, u, 8.4, 9.2, 2.6, 1.3);
        fill(p, 0xF58A23, left, top, u, 11, 9.5, 1.6, .9);
        fill(p, 0xC9661A, left, top, u, 8.4, 10.2, 3.2, .5);
        // гілочка остролиста на капелюсі
        fill(p, 0x2FA24E, left, top, u, 11, 2, 2, 1);
        fill(p, 0xE0382F, left, top, u, 12, 3, 1, 1);
        p.dispose();
    }

    private static void arm(Graphics2D g, double x, double y, double turn, double u) {
        Graphics2D a = (Graphics2D) g.create();
        a.translate(x, y);
        a.rotate(turn);
        a.draw(new java.awt.geom.Line2D.Double(0, 0, 6 * u, 0));
        a.draw(new java.awt.geom.Line2D.Double(4.3 * u, 0, 5.8 * u, -1.6 * u));
        a.draw(new java.awt.geom.Line2D.Double(4.3 * u, 0, 5.8 * u, 1.5 * u));
        a.dispose();
    }

    private static final String[] HAT = {
            ".....RRRR.....",
            "...RRRRRRRR...",
            "..RRRRRRRRRR..",
            "..RRRRRRRrrRR.",
            ".RRRRRRRRr.rWW",
            ".RRRRRRRRr.WWW",
            ".RRRRRRRRr.WWS",
            "WWWWWWWWWWS...",
            "WWWWWWWWWSS...",
            ".SSSSSSSSS...."};

    /** Де на екрані опиняться зафарбовані клітинки шапки, намальованої з перетворенням {@code at}. */
    static java.awt.geom.Rectangle2D hatBounds(java.awt.geom.AffineTransform at, double x, double y, double u) {
        java.awt.geom.Rectangle2D.Double all = null;
        for (int r = 0; r < HAT.length; r++) {
            for (int i = 0; i < HAT[r].length(); i++) {
                if (HAT[r].charAt(i) == '.') continue;
                java.awt.geom.Rectangle2D c = at.createTransformedShape(new java.awt.geom.Rectangle2D.Double(x + i * u, y + r * u, u, u)).getBounds2D();
                if (all == null) all = new java.awt.geom.Rectangle2D.Double(c.getX(), c.getY(), c.getWidth(), c.getHeight());
                else all.add(c);
            }
        }
        return all;
    }

    /** Шапка Санти: 14 на 10 клітинок, {@code x} і {@code y} лівий верхній кут. */
    static void hat(Graphics2D g, double x, double y, double u) {
        Graphics2D p = hard(g);
        // нахилена: сходинки згладжуються, а сусідні клітинки не лишають щілин
        p.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        art(p, HAT, x, y, u);
        p.dispose();
    }

    /** Що висить на гірлянді там, де під нею вільно; перший рядок малюнка під ниткою. */
    private static final String[][] TOYS = {
            {"...yy...", "..RRRR..", ".RWRRRR.", "RWRRRRRr", "RRRRRRRr", "RRRRRRRr", ".RRRRRr.", "..rrrr.."},
            {"..RRR..", ".WR.RR.", "RW...WR", "RR...WW", ".....RR", ".....WR", ".....WW", ".....RR", ".....RW"},
            {"....Y....", "...YYY...", "YYYYYYYYY", ".YYYYYYy.", "..YYYYy..", ".YYYyYYy.", ".YYy.yYy.", "YYy...yYy"},
            {"..WWWWW", "..WWWWS", "..RRRRr", "..RRRRr", "..RRRRr", ".RRRRRr", "RRRRRRr", "RRRRRr.", ".rrrr.."},
            {"...yy...", "..LLLL..", ".LWLLLL.", "LWLLLLLl", "LLLLLLLl", "LLLLLLLl", ".LLLLLl.", "..llll.."},
            {"...yy...", "...YY...", "..YYYY..", "..YWYYy.", ".YWYYYy.", ".YYYYYy.", "YYYYYYYy", "...yy..."},
            {"...BBB...", "..BKBKB..", "..BBBBB..", "...BRB...", "BBBBBBBBB", "BWBBYBBWB", "...BBB...", "..BBYBB..", ".BBB.BBB.", ".BWB.BWB."}};
    private static final String[] BOW = {"RRR...RRR", "RrRR.RRrR", "RRRRrRRRR", ".RR.r.RR.", "...R.R...", "..RR.RR.."};

    static final int TOY_KINDS = TOYS.length;

    /** Іграшка на нитці: {@code x} середина, {@code y} де нитка починається; {@code kind} -1: бантик без нитки. */
    static void toy(Graphics2D g, int kind, double x, double y, double u) {
        String[] a = kind < 0 ? BOW : TOYS[kind % TOYS.length];
        Graphics2D p = hard(g);
        double thread = kind < 0 ? 0 : 3 * u;
        if (thread > 0) {
            p.setColor(new Color(0xD99A1C));
            p.fillRect((int) Math.round(x - .5), (int) Math.round(y), 1, (int) Math.ceil(thread));
        }
        art(p, a, x - a[0].length() * u / 2, y + thread, u);
        p.dispose();
    }

    /** Лампочка гірлянди: {@code turn} 0 висить униз, {@code on} чи світить. */
    static void bulb(Graphics2D g, double x, double y, double turn, int color, boolean on) {
        Color c = BULBS[Math.floorMod(color, BULBS.length)];
        if (on) glow(g, x - Math.sin(turn) * 6, y + Math.cos(turn) * 6, 11, c, 165);
        Graphics2D b = (Graphics2D) g.create();
        b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        b.translate(x, y);
        b.rotate(turn);
        b.setColor(new Color(0x14512A));
        b.fill(new java.awt.geom.Rectangle2D.Double(-1.6, -.5, 3.2, 3));
        double d = on ? 1 : .5;
        b.setColor(new Color((int) (c.getRed() * d), (int) (c.getGreen() * d), (int) (c.getBlue() * d)));
        b.fill(new java.awt.geom.RoundRectangle2D.Double(-2.6, 2, 5.2, 7.4, 5, 5.6));
        b.setColor(new Color(255, 255, 255, on ? 190 : 60));
        b.fill(new Ellipse2D.Double(-1.5, 3.2, 1.7, 2.6));
        b.dispose();
    }

    /** Снігова шапка на кнопці: ширина {@code w}, верх кнопки на {@code y}; краплями звисає вниз. */
    static void cap(Graphics2D g, double x, double y, double w, double u) {
        Graphics2D p = hard(g);
        int cols = (int) Math.floor(w / u);
        for (int c = 0; c < cols; c++) {
            int edge = Math.min(c, cols - 1 - c);
            if (edge < 1) continue;
            double up = Math.min(edge * .9, 2.2 + .7 * Math.sin(c / 5.0) + .5 * Math.sin(c / 2.1 + 1));
            int top = (int) Math.max(1, Math.round(up));
            int low = edge < 2 ? 0 : 1 + (int) Math.max(0, Math.round(1.1 * Math.sin(c / 2.9) + 1.5 * noise(c / 2, 5) - .5));
            fill(p, 0xF8FCFF, x, y, u, c, -top, 1, top + low);
            if (low > 0) fill(p, 0xCFE3F5, x, y, u, c, low - .5, 1, .5);
        }
        p.dispose();
    }
}
