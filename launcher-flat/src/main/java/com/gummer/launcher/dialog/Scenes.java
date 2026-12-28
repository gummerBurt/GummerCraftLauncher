/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 22.12.2026 (гаммер: «я хочу щоб було як в стімі - бекграунд ширший за "корисну площу" вікна і по боках може бути щось
 * цікаве намальовано/анімовано ... Хто отримав/купив широкий фон - він стає широким»): широкі фони сторінки гравця. Кожен це
 * піксельна сцена на все вікно; вміст стоїть колонкою посередині, а малюнок і рух видно з обох боків від неї.
 *
 * <p>Сцена малюється у маленьку картинку ({@link #U} точок на піксель) і збільшується без згладжування: нерухоме один раз
 * на розмір вікна, рухоме (світлячки, лава, риби, дракон) поверх нього на кожному кадрі й лише обабіч колонки.</p>
 */
final class Scenes {

    /** Стільки точок екрана в одному пікселі сцени. */
    static final int U = 3;
    static final List<String> ALL = Arrays.asList("wd_forest", "wd_nether", "wd_deep", "wd_end", "wd_xmas", "wd_castle");

    private Scenes() {
    }

    static List<String> ids() {
        return ALL;
    }

    static boolean has(String id) {
        return ALL.contains(id);
    }

    /** Нерухома частина за назвою і розміром: кілька останніх. */
    private static final Map<String, Px> STILL = new LinkedHashMap<String, Px>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Px> e) {
            return size() > 6;
        }
    };

    /** Сцена, збільшена під точки екрана: до наступного кроку анімації це просте копіювання. */
    private static final class Shown {
        final Px p;
        final BufferedImage big;
        long t = Long.MIN_VALUE;

        Shown(int pw, int ph, double scale) {
            p = new Px(pw, ph);
            big = new BufferedImage((int) Math.ceil(pw * U * scale), (int) Math.ceil(ph * U * scale), BufferedImage.TYPE_INT_RGB);
        }
    }

    private static final Map<String, Shown> SHOWN = new LinkedHashMap<String, Shown>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Shown> e) {
            return size() > 5;
        }
    };

    static void paint(Graphics2D g0, String id, int w, int h, int colX, int colW, long t) {
        paint(g0, id, w, h, colX, colW, t, "", null);
    }

    /**
     * Сцена на {@code w} x {@code h}. Колонка вмісту від {@code colX} завширшки {@code colW} (0: немає, видно всю сцену);
     * {@code t}: час анімації. {@code over} малює щось нерухоме поверх сцени (тло колонки), {@code overKey} його відрізняє.
     *
     * <p>23.12.2026 (гаммер: «на публічній сторінці де багато анімацій скрол втрачає ФПС»): сцена складалась і
     * збільшувалась заново на кожен кадр прокрутки (3,7 мс), хоча рухається вона раз на 90 мс, і то лише обабіч колонки.</p>
     */
    static void paint(Graphics2D g0, String id, int w, int h, int colX, int colW, long t, String overKey, java.util.function.Consumer<Graphics2D> over) {
        if (!has(id) || w <= 0 || h <= 0) return;
        int pw = (w + U - 1) / U, ph = (h + U - 1) / U;
        int a = colW > 0 ? Math.max(0, colX / U) : pw / 2, b = colW > 0 ? Math.min(pw, (colX + colW + U - 1) / U) : pw / 2;
        int side = colW > 0 ? Math.max(8, a) : Math.max(8, pw / 2);
        String key = id + pw + "x" + ph + ":" + side;
        Px still = STILL.get(key);
        if (still == null) {
            still = new Px(pw, ph);
            still(still, id, side);
            STILL.put(key, still);
        }
        double scale = com.gummer.launcher.look.DevicePixels.scale(g0);
        String at = key + "|" + a + "|" + b + "|" + scale + "|" + overKey;
        Shown s = SHOWN.get(at);
        if (s == null) SHOWN.put(at, s = new Shown(pw, ph, scale));
        if (s.t != t) {
            Px p = s.p;
            System.arraycopy(still.p, 0, p.p, 0, p.p.length);
            p.a = a;
            p.b = b;
            move(p, id, side, t / 1000.0);
            Graphics2D g = s.big.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.scale(scale, scale);
            if (s.t != Long.MIN_VALUE && a < b) { // під колонкою нічого не рухається
                java.awt.geom.Area sides = new java.awt.geom.Area(new Rectangle(0, 0, a * U + 1, ph * U));
                sides.add(new java.awt.geom.Area(new Rectangle(b * U - 1, 0, (pw - b) * U + 2, ph * U)));
                g.setClip(sides);
            }
            g.drawImage(p.img, 0, 0, pw * U, ph * U, null);
            if (over != null) over.accept(g);
            g.dispose();
            s.t = t;
        }
        com.gummer.launcher.look.DevicePixels.draw(g0, s.big, 0, 0, pw * U, ph * U);
    }

    private static void still(Px p, String id, int s) {
        Random r = new Random(id.hashCode());
        if (id.equals("wd_forest")) forest(p, s, r);
        else if (id.equals("wd_nether")) nether(p, s, r);
        else if (id.equals("wd_deep")) deep(p, s, r);
        else if (id.equals("wd_xmas")) xmas(p, s, r);
        else if (id.equals("wd_castle")) castle(p, s, r);
        else end(p, s, r);
    }

    private static void move(Px p, String id, int s, double t) {
        if (id.equals("wd_forest")) forestMove(p, s, t);
        else if (id.equals("wd_nether")) netherMove(p, s, t);
        else if (id.equals("wd_deep")) deepMove(p, s, t);
        else if (id.equals("wd_xmas")) xmasMove(p, s, t);
        else if (id.equals("wd_castle")) castleMove(p, s, t);
        else endMove(p, s, t);
    }

    // ------------------------------------------------------------------ піксельне полотно

    private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    private static final class Px {
        final int w, h;
        final BufferedImage img;
        final int[] p;
        /** Між ними колонка вмісту: рухоме там не малюється. */
        int a = 1, b = 0;

        Px(int w, int h) {
            this.w = w;
            this.h = h;
            img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            p = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        }

        private boolean out(int x, int y) {
            return x < 0 || y < 0 || x >= w || y >= h || x >= a && x < b;
        }

        void dot(int x, int y, int rgb) {
            if (!out(x, y)) p[y * w + x] = rgb;
        }

        void mix(int x, int y, int rgb, double k) {
            if (out(x, y) || k <= 0) return;
            p[y * w + x] = lerp(p[y * w + x], rgb, Math.min(1, k));
        }

        void rect(int x, int y, int rw, int rh, int rgb) {
            for (int j = 0; j < rh; j++) for (int i = 0; i < rw; i++) dot(x + i, y + j, rgb);
        }

        void glow(double cx, double cy, double r, int rgb, double k) {
            for (int y = (int) (cy - r); y <= cy + r; y++) {
                for (int x = (int) (cx - r); x <= cx + r; x++) {
                    double d = Math.hypot(x - cx, y - cy) / r;
                    if (d < 1) mix(x, y, rgb, k * (1 - d) * (1 - d));
                }
            }
        }

        void disc(double cx, double cy, double r, int rgb) {
            for (int y = (int) (cy - r); y <= cy + r; y++) for (int x = (int) (cx - r); x <= cx + r; x++) if (Math.hypot(x - cx, y - cy) <= r) dot(x, y, rgb);
        }

        /** Небо: плавний перехід дрібною піксельною сіткою, як у старих іграх. */
        void sky(int... c) {
            for (int y = 0; y < h; y++) {
                double at = (double) y / Math.max(1, h - 1) * (c.length - 1);
                int i = Math.min(c.length - 2, (int) at);
                double f = (at - i) * 7;
                for (int x = 0; x < w; x++) {
                    double q = Math.min(7, Math.floor(f + BAYER[(y & 3) * 4 + (x & 3)] / 16.0)) / 7;
                    p[y * w + x] = lerp(c[i], c[i + 1], q);
                }
            }
        }

        void sprite(String[] rows, int x, int y, boolean flip, int... ink) {
            for (int j = 0; j < rows.length; j++) {
                int n = rows[j].length();
                for (int i = 0; i < n; i++) {
                    char ch = rows[j].charAt(flip ? n - 1 - i : i);
                    if (ch == '.') continue;
                    dot(x + i, y + j, ch >= '0' && ch <= '9' ? ink[ch - '0'] : INK.get(ch));
                }
            }
        }
    }

    private static int lerp(int a, int b, double k) {
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * k + .5);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * k + .5);
        int l = (int) ((a & 255) + ((b & 255) - (a & 255)) * k + .5);
        return r << 16 | g << 8 | l;
    }

    /** Сталий «шум» 0..1 для точки. */
    private static double noise(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xFFFF) / 65535.0;
    }

    /** Плавна лінія рельєфу 0..1. */
    private static double hills(double x, double step, int seed) {
        int i = (int) Math.floor(x / step);
        double f = x / step - i;
        f = f * f * (3 - 2 * f);
        return noise(i, 0, seed) * (1 - f) + noise(i + 1, 0, seed) * f;
    }

    private static int pick(double n, int... c) {
        return c[Math.min(c.length - 1, (int) (n * c.length))];
    }

    private static final Map<Character, Integer> INK = new HashMap<Character, Integer>();

    static {
        String k = "WwKkYyOoRrBbGgPpMmCcSs";
        int[] c = {0xF4F4F6, 0xC3C6D2, 0x0D0B14, 0x2A2733, 0xFFE27A, 0xD9A520, 0xF08A34, 0xB4581C, 0xE2453B, 0x8E1F22, 0x9A6B42, 0x5F3E24, 0x4FA04A, 0x2B6A33,
                0xB06BFF, 0x5B2A94, 0xFF6BE1, 0xA02A8C, 0x7FE3F2, 0x2E9CB8, 0xE4E6AE, 0xBCBF86};
        for (int i = 0; i < c.length; i++) INK.put(k.charAt(i), c[i]);
    }

    // ------------------------------------------------------------------ нічний ліс

    private static final String[] OWL = {".b.....b.", ".bbbbbbb.", "bYYbbbYYb", "bYKbbbKYb", "bbbbObbbb", "bBwBwBwBb", "bwBwBwBwb", ".bBwBwBb.", "..bbbbb..", "...o.o..."};
    private static final String[] MUSHROOM = {"..RRR..", ".RWRRR.", "RRRRWRR", "..www..", "..www.."};

    private static void forest(Px p, int s, Random r) {
        int w = p.w, h = p.h;
        p.sky(0x060A1C, 0x0C1834, 0x14304A, 0x1C4C50);
        for (int i = 0; i < w * h / 230; i++) p.mix(r.nextInt(w), (int) (r.nextDouble() * r.nextDouble() * h * .75), 0xDCE8FF, .25 + r.nextDouble() * .7);
        double mx = w - s * .5, my = Math.max(20, h * .13), mr = Math.min(12, Math.max(5, s * .2));
        p.glow(mx, my, mr * 3, 0xBFD6FF, .5);
        p.disc(mx, my, mr, 0xF1F0DA);
        p.disc(mx - mr * .35, my - mr * .2, mr * .24, 0xD6D4B8);
        p.disc(mx + mr * .35, my + mr * .35, mr * .3, 0xD9D7BD);
        p.disc(mx + mr * .1, my - mr * .55, mr * .16, 0xD9D7BD);
        // далекий ліс двома рядами силуетів
        for (int row = 0; row < 2; row++) {
            int c = row == 0 ? 0x173F49 : 0x112F38, step = row == 0 ? 9 : 13;
            double base = h * (row == 0 ? .72 : .8);
            for (int x = -step; x < w + step; x += step) {
                double th = h * (.12 + .14 * noise(x, row, 5));
                for (int y = 0; y < th + h * .3; y++) {
                    int half = y > th ? step : (int) (y / th * step * .62 + (y % 5) * .5);
                    for (int i = -half; i <= half; i++) p.dot(x + i, (int) (base - th + y), c);
                }
            }
        }
        for (int x = 0; x < w; x++) {
            int top = h - 13 - (int) (hills(x, 26, 3) * 9);
            for (int y = top; y < h; y++) p.dot(x, y, y < top + 2 ? pick(noise(x, y, 1), 0x3B7A3C, 0x2F6933) : pick(noise(x, y, 2), 0x1D4424, 0x173A1F, 0x204A28));
            if (noise(x, 9, 4) > .6) p.dot(x, top - 1, 0x3B7A3C);
            if (noise(x, 9, 8) > .93) {
                p.dot(x, top - 2, pick(noise(x, 1, 8), 0xF2A6C8, 0xF7E27A, 0xB9C8FF));
                p.dot(x, top - 1, 0x2F6933);
            }
        }
        pine(p, (int) (s * .16), h - 12, (int) (h * .66), Math.max(9, s * .33));
        pine(p, (int) (s * .8), h - 9, (int) (h * .4), Math.max(7, s * .24));
        pine(p, (int) (w - s * .12), h - 12, (int) (h * .5), Math.max(8, s * .3));
        pine(p, (int) (w - s * .66), h - 9, (int) (h * .6), Math.max(8, s * .27));
        p.sprite(MUSHROOM, (int) (s * .46), h - 19, false);
        p.sprite(MUSHROOM, (int) (w - s * .38), h - 19, true);
        // гілка, на якій сидить сова
        int by = branch(h), bx = owl(s);
        for (int x = (int) (s * .16); x < bx + 13; x++) {
            p.dot(x, by + (x - bx) / 14, 0x4A3322);
            p.dot(x, by + 1 + (x - bx) / 14, 0x36241A);
        }
        for (int i = 0; i < 5; i++) p.disc(bx + 11 + i % 2 * 3, by - 1 + i % 3, 1.5, i % 2 == 0 ? 0x2C6B3A : 0x235630);
        p.sprite(OWL, bx, by - 9, false);
    }

    private static int branch(int h) {
        return (int) (h * .52);
    }

    private static int owl(int s) {
        return (int) Math.max(2, s * .5);
    }

    private static void pine(Px p, int x, int base, int height, double half) {
        p.rect(x - 1, base - height / 5, 3, height / 5 + 3, 0x3A271B);
        int layers = Math.max(4, height / 22);
        double lh = height * .9 / layers;
        for (int y = 0; y < height * .9; y++) {
            double part = (double) y / height, in = y % lh / lh;
            double hw = half * (part * .72 + in * .3) + .6;
            for (int i = (int) -hw; i <= hw; i++) {
                double n = noise(x + i, y, 11);
                // місяць праворуч угорі: правий край кожного ярусу світліший
                int c = i > hw - 2 && in > .2 ? 0x4C9A63 : in > .82 && n > .3 ? 0x123A28 : pick(n, 0x1F5A3A, 0x1A4F34, 0x246641);
                if (in > .9 && ((x + i) & 1) == 0) continue; // нерівний низ гілок
                p.dot(x + i, base - height + y, c);
            }
        }
        p.dot(x, base - height - 1, 0x246641);
    }

    private static void forestMove(Px p, int s, double t) {
        int w = p.w, h = p.h;
        for (int i = 0; i < 16; i++) { // зірки блимають
            double k = .5 + .5 * Math.sin(t * (1 + noise(i, 1, 20)) + i);
            int x = (int) (noise(i, 2, 20) * w), y = (int) (noise(i, 3, 20) * h * .35);
            p.mix(x, y, 0xFFFFFF, k);
            if (k > .85) for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) p.mix(x + d[0], y + d[1], 0xDCE8FF, (k - .85) * 3);
        }
        double fall = t % 9;
        if (fall < .9) for (int i = 0; i < 12; i++) { // падає зірка
            double q = fall / .9 * s * 1.1 - i;
            p.mix((int) (w - s + q), (int) (h * .22 + q * .5), 0xFFFFFF, (1 - i / 12.0) * (1 - fall / .9 * .6));
        }
        for (int i = 0; i < 26; i++) { // світлячки
            boolean left = i % 2 == 0;
            double x = noise(i, 5, 21) * s + Math.sin(t * .5 + i * 1.7) * 5 + Math.sin(t * 1.3 + i) * 2, y = h * (.5 + .44 * noise(i, 6, 21)) + Math.cos(t * .7 + i * 2.3) * 5;
            if (!left) x = w - x;
            double k = Math.max(0, Math.sin(t * (1.1 + noise(i, 7, 21)) + i * 2.1));
            p.glow(x, y, 4, 0xD8F26A, k * .75);
            p.mix((int) x, (int) y, 0xFBFFC4, k);
        }
        if (t % 5 < .22 || t % 13 > 12.8) { // сова кліпає
            int x = owl(s), y = branch(h) - 9;
            p.rect(x + 1, y + 2, 2, 2, 0x5F3E24);
            p.rect(x + 6, y + 2, 2, 2, 0x5F3E24);
        }
    }

    // ------------------------------------------------------------------ Незер

    private static final String[] GHAST = {"..WWWWWWWWWW..", ".WWWWWWWWWWWw.", "WWWWWWWWWWWWww", "WWWWWWWWWWWWww", "WWKKWWWWKKWWww", "WWWKWWWWKWWWww", "WWWWWWWWWWWWww",
            "WWWWWKKWWWWwww", "WWWWWWWWWWWwww", ".wwwwwwwwwwww."};

    private static int sea(int h) {
        return h - Math.max(12, h / 9);
    }

    private static void nether(Px p, int s, Random r) {
        int w = p.w, h = p.h, sea = sea(h);
        p.sky(0x160406, 0x340A0A, 0x64180F, 0xA03714);
        // далека фортеця: міст на арках
        int fy = (int) (h * .56);
        p.rect(0, fy, w, 6, 0x2B0A0C);
        for (int x = 0; x < w; x += 4) p.rect(x, fy - 2, 2, 2, 0x2B0A0C);
        for (int x = 6; x < w; x += 24) {
            p.rect(x, fy, 7, h - fy, 0x2B0A0C);
            for (int i = 0; i < 5; i++) p.rect(x - 5 + i, fy + 6, 17 - 2 * i, i + 1 > 3 ? 5 : 3, 0x2B0A0C);
        }
        for (int x = 0; x < w; x++) for (int y = fy + 8; y < sea; y++) p.mix(x, y, 0xC24A16, .35 * (y - fy) / (double) (sea - fy));
        // стеля
        for (int x = 0; x < w; x++) {
            int d = (int) (8 + hills(x, 15, 31) * h * .13 + noise(x / 3, 1, 32) * 5);
            for (int y = 0; y < d; y++) p.dot(x, y, y > d - 2 ? 0x3A0F10 : pick(noise(x / 2, y / 2, 33), 0x6A2222, 0x5A1919, 0x742A28, 0x4C1414));
        }
        for (int i = 0; i < w / 36 + 2; i++) { // світлокамінь
            int x = (int) (i % 2 == 0 ? noise(i, 1, 34) * s : w - noise(i, 1, 34) * s), y = (int) (6 + hills(x, 15, 31) * h * .13);
            p.glow(x, y + 3, 15, 0xFFC061, .55);
            for (int k = 0; k < 13; k++) {
                int gx = x + (int) (noise(k, i, 35) * 9) - 4, gy = y + (int) (noise(k, i, 36) * 7) - 1;
                p.rect(gx, gy, 2, 2, pick(noise(k, i, 37), 0xFFE6A0, 0xF2B44E, 0xD98C2E));
            }
        }
        p.rect(0, sea, w, h - sea, 0xD8500F);
        cliff(p, 0, (int) (s * .55), sea - (int) (h * .1), sea, h, false);
        cliff(p, w - (int) (s * .85), w, sea - (int) (h * .13), sea, h, true);
        // портал
        int k = cell(s), px = portalX(w, s, k), py = portalY(h, k);
        for (int y = 0; y < 5; y++) for (int x = 0; x < 4; x++) {
            if (x > 0 && x < 3 && y > 0 && y < 4) continue;
            for (int j = 0; j < k; j++) for (int i = 0; i < k; i++) {
                p.dot(px + x * k + i, py + y * k + j, i == 0 || j == 0 ? 0x3A2B55 : pick(noise(px + x * k + i, j + y * k, 38), 0x17101F, 0x211730, 0x120C19));
            }
        }
    }

    private static int cell(int s) {
        return Math.max(3, Math.min(8, s / 8));
    }

    private static int portalX(int w, int s, int k) {
        return (int) (w - s * .44 - 2 * k);
    }

    private static int portalY(int h, int k) {
        return sea(h) - (int) (h * .13) - 5 * k + 2;
    }

    private static void cliff(Px p, int x0, int x1, int top, int sea, int h, boolean right) {
        for (int x = x0; x < x1; x++) {
            double in = (double) (x - x0) / Math.max(1, x1 - x0), edge = right ? in : 1 - in; // 0 біля краю колонки
            int y0 = (int) (edge < .22 ? sea + 3 - (sea + 3 - top) * Math.sqrt(edge / .22) : top + hills(x, 9, 41) * 3);
            for (int y = y0; y < h; y++) {
                p.dot(x, y, y < y0 + 1 ? 0x8A3A34 : pick(noise(x / 2, y / 2, 42), 0x5E1E1E, 0x521717, 0x6A2624, 0x471313));
            }
        }
    }

    private static int lava(double v) {
        return v > .82 ? 0xFFE27A : v > .6 ? 0xFFA62E : v > .34 ? 0xF0701A : 0xCB420C;
    }

    private static void netherMove(Px p, int s, double t) {
        int w = p.w, h = p.h, sea = sea(h);
        // лавоспад ліворуч: зі стелі в море
        int fx = (int) (s * .68), fw = Math.max(4, s / 9);
        p.glow(fx + fw / 2.0, h * .5, s * .5, 0xFF7A1E, .18);
        int ceil = (int) (6 + hills(fx, 15, 31) * h * .13);
        for (int y = ceil; y < sea + 2; y++) for (int x = 0; x < fw; x++) {
            double v = .5 + .5 * Math.sin((y - t * 26) * .32 + x * 1.3 + Math.sin(x * 2.1) * 2) * .7 + (noise(x, (int) Math.floor((y - t * 26) / 3), 43) - .5) * .5;
            p.dot(fx + x, y, x == 0 || x == fw - 1 ? 0xCB420C : lava(v));
        }
        for (int x = 0; x < w; x++) for (int y = sea; y < h; y++) { // море лави
            if (skip(p, x, y)) continue;
            double v = .5 + .28 * Math.sin(x * .16 + t * .8 + y * .5) + .22 * Math.sin(x * .07 - t * .5 + y * .9);
            p.dot(x, y, y == sea ? 0xFFC04A : lava(v));
        }
        int k = cell(s), px = portalX(w, s, k), py = portalY(h, k);
        p.glow(px + 2 * k, py + 2.5 * k, 4.4 * k, 0xA24BFF, .35 + .08 * Math.sin(t * 2));
        for (int y = 0; y < 3 * k; y++) for (int x = 0; x < 2 * k; x++) {
            double cx = x - k, cy = (y - 1.5 * k) * .7, a = Math.atan2(cy, cx), d = Math.hypot(cx, cy);
            double v = .5 + .5 * Math.sin(a * 2 + d * .9 - t * 2.2) * .8 + (noise(x, y + (int) (t * 6), 44) - .5) * .4;
            p.dot(px + k + x, py + k + y, v > .8 ? 0xE2A6FF : v > .5 ? 0xA040F0 : v > .25 ? 0x6A1FB8 : 0x3F0E7A);
        }
        for (int i = 0; i < 14; i++) { // іскри порталу
            double q = (t * .35 + noise(i, 1, 45)) % 1, a = noise(i, 2, 45) * 6.28;
            p.mix((int) (px + 2 * k + Math.cos(a) * (1 - q) * 4 * k), (int) (py + 2.5 * k + Math.sin(a) * (1 - q) * 4 * k), 0xD08BFF, q);
        }
        for (int i = 0; i < 40; i++) { // жарини
            double q = (t * (.05 + .07 * noise(i, 1, 46)) + noise(i, 2, 46)) % 1, x = noise(i, 3, 46) * s + Math.sin(t + i) * 3;
            p.mix((int) (i % 2 == 0 ? x : w - x), (int) (sea - q * h * .8), i % 3 == 0 ? 0xFFD36B : 0xFF8A2E, (1 - q) * (.6 + .4 * Math.sin(t * 5 + i)));
        }
        int gx = (int) (s * .12 + Math.sin(t * .35) * s * .06), gy = (int) (h * .3 + Math.sin(t * .8) * 4);
        for (int i = 0; i < 6; i++) { // щупальця гойдаються
            int len = 4 + (i * 5 % 4);
            for (int j = 0; j < len; j++) p.dot(gx + 1 + i * 2 + (int) Math.round(Math.sin(t * 2 + i + j * .5) * j * .16), gy + 10 + j, i % 2 == 0 ? 0xC3C6D2 : 0xE4E5EC);
        }
        p.sprite(GHAST, gx, gy, false);
    }

    /** Поверх чого лава не ллється: скелі, що стоять у ній. */
    private static boolean skip(Px p, int x, int y) {
        if (x < 0 || x >= p.w || y >= p.h) return true;
        int c = p.p[y * p.w + x];
        return ((c >> 16) & 255) < 0x90;
    }

    // ------------------------------------------------------------------ глибини

    private static final String[] FISH = {"0..000...", "00011000.", "001100K00", "00011000.", "0..000..."};
    private static final String[] SMALL = {"0.00.", "0000K", "0.00."};
    private static final String[] TURTLE = {".....GGGG.....", "...GGgGGgGG...", "..GGGgGGgGGG.g", ".gGgGGggGGgGgG", "GGggggggggggGG", ".gg.gg...gg...", "gg...g....g..."};
    private static final String[] CORAL = {"0..0..0", "0.00.00", "0000.0.", ".00000.", "..000..", "..000.."};

    private static void deep(Px p, int s, Random r) {
        int w = p.w, h = p.h;
        p.sky(0x3FA9D6, 0x1C7DB4, 0x0E568C, 0x083866, 0x052446);
        for (int i = 0; i < w / 22 + 2; i++) { // промені
            double x0 = i * 26 + noise(i, 1, 51) * 14, wide = 4 + noise(i, 2, 51) * 9;
            for (int y = 0; y < h * .75; y++) for (int x = 0; x < wide; x++) p.mix((int) (x0 + x - y * .33), y, 0xBDF0FF, .2 * (1 - y / (h * .75)));
        }
        for (int x = 0; x < w; x++) { // далекі скелі
            int top = (int) (h * (.86 - .22 * Math.pow(hills(x, 34, 52), 2)));
            for (int y = top; y < h; y++) p.dot(x, y, lerp(0x0B4270, 0x07305A, noise(x / 2, y / 2, 53)));
        }
        // руїни з призмарину і морський ліхтар
        int rw = Math.max(8, Math.min(16, s / 4)), rx = w - (int) (s * .3) - rw / 2, ry = (int) (h * .5);
        for (int y = ry; y < h; y++) for (int x = 0; x < rw; x++) {
            boolean seam = y % 8 == 0 || (x + (y / 8 % 2) * 4) % 8 == 0;
            p.dot(rx + x, y, seam ? 0x2B6E6A : pick(noise(x, y, 54), 0x4FA39A, 0x5FB5A8, 0x44938C));
        }
        p.rect(rx - 2, ry - 3, rw + 4, 3, 0x6CC4B6);
        p.rect(rx - 2, ry, rw + 4, 1, 0x2B6E6A);
        int lk = Math.max(6, rw - 4);
        p.glow(rx + rw / 2.0, ry - 3 - lk / 2.0, lk * 2.6, 0xD6FFF4, .5);
        for (int y = 0; y < lk; y++) for (int x = 0; x < lk; x++) p.dot(rx + (rw - lk) / 2 + x, ry - 3 - lk + y, x == 0 || y == 0 || x == lk - 1 || y == lk - 1 ? 0x9FD9CC : pick(noise(x, y, 55), 0xF4FFFB, 0xD9F7EE));
        for (int x = 0; x < w; x++) { // пісок
            int top = h - 8 - (int) (hills(x, 30, 56) * 7);
            for (int y = top; y < h; y++) p.dot(x, y, y == top ? 0xD8CC98 : pick(noise(x, y, 57), 0xB9AD7C, 0xAA9F70, 0xC4B987));
        }
        int[][] c = {{0xF07AB0, 12}, {0xFF9A4A, 40}, {0xFFD24A, 66}, {0xB06BFF, 88}};
        for (int[] k : c) {
            p.sprite(CORAL, (int) (s * k[1] / 100.0), h - 18, false, k[0]);
            p.sprite(CORAL, (int) (w - s * ((k[1] + 14) % 90) / 100.0) - 7, h - 17, true, k[0]);
        }
    }

    private static void deepMove(Px p, int s, double t) {
        int w = p.w, h = p.h;
        int[][] kinds = {{0xFF9A3C, 0xFFFFFF}, {0xFFD84A, 0x2A2733}, {0x7FE3F2, 0x3A6FE0}, {0xF07AB0, 0xFFE0F0}, {0xE2453B, 0xFFFFFF}};
        for (int i = 0; i < 9; i++) { // риби перепливають усе вікно, за колонкою їх не видно
            boolean right = i % 2 == 0;
            double v = 7 + noise(i, 1, 61) * 9, q = (noise(i, 2, 61) * (w + 30) + t * v) % (w + 30) - 15;
            int x = (int) (right ? q : w - q), y = (int) (h * (.14 + .6 * noise(i, 3, 61)) + Math.sin(t * 1.2 + i) * 3);
            if (i < 5) p.sprite(FISH, x, y, !right, kinds[i]);
            else for (int k = 0; k < 4; k++) p.sprite(SMALL, x + k * 7 - (k % 2) * 3, y + (k * 5) % 9, !right, 0xBFE8FF); // зграйка
        }
        double q = (t * 4 + w * .2) % (w + 60) - 20;
        p.sprite(TURTLE, (int) q, (int) (h * .3 + Math.sin(t * .6) * 4), false);
        for (int i = 0; i < 12; i++) { // ламінарія
            double x0 = s * (.04 + .94 * noise(i, 1, 62));
            boolean left = i % 2 == 0;
            int tall = (int) (h * (.2 + .34 * noise(i, 2, 62)));
            for (int y = 0; y < tall; y++) {
                double x = x0 + Math.sin(y * .09 + t * .9 + i) * (1 + y * .035);
                int px = (int) (left ? x : w - x), py = h - 9 - y;
                p.dot(px, py, 0x2F7A3C);
                p.dot(px + 1, py, 0x23602F);
                if (y % 5 == 1) p.dot(px + (y % 10 == 1 ? 2 : -1), py, 0x4FA04A);
                if (y % 5 == 2) p.dot(px + (y % 10 == 2 ? 3 : -2), py, 0x5DB457);
            }
        }
        for (int i = 0; i < 26; i++) { // бульбашки
            double u = (t * (.06 + .08 * noise(i, 1, 63)) + noise(i, 2, 63)) % 1, x = noise(i, 3, 63) * s + Math.sin(t * 2 + i) * 1.5;
            int px = (int) (i % 2 == 0 ? x : w - x), py = (int) (h - 10 - u * h);
            if (i % 3 == 0) {
                p.mix(px + 1, py, 0xE6FBFF, .8);
                p.mix(px, py + 1, 0xE6FBFF, .8);
                p.mix(px + 2, py + 1, 0xE6FBFF, .5);
                p.mix(px + 1, py + 2, 0xE6FBFF, .5);
            } else p.mix(px, py, 0xE6FBFF, .7);
        }
    }

    // ------------------------------------------------------------------ Енд

    private static final String[][] DRAGON = {
            {".......K...............K......", ".......KK.............KK......", ".......KkK...........KkK......", "........KkkK.......KkkK.......", ".........KkkkKK..KKkkK........",
                    "..KK......KKkkKKKKkkK.........", ".KMKKKKKKKKKKKKKKKKKKKK.......", ".KKKK..KKKKKKKKKKKKKKKKKKKK...", "..K......KK..KKK..KK....KKKKKK"},
            {"..............................", "..............................", "..............................", "..............................", "..............................",
                    "..KK......KKKKKKKKKKKK........", ".KMKKKKKKKKkkkkKKkkkkKKKKK....", ".KKKK..KKKkkkkKKKKkkkkKKKKKKK.", "..K....KkkkK..KKK..KkkkK..KKKK", "......KkK..............KkK....", ".....KK..................KK..."}};

    private static int crystal(int h) {
        return (int) (h * .38);
    }

    private static void end(Px p, int s, Random r) {
        int w = p.w, h = p.h;
        p.sky(0x05030A, 0x0B0616, 0x170C2A, 0x261640);
        for (int i = 0; i < w * h / 60; i++) p.mix(r.nextInt(w), r.nextInt(h), pick(r.nextDouble(), 0x7A4FB8, 0x3F7F78, 0x9A86C8, 0x54347E), .15 + r.nextDouble() * .5);
        for (int k = 0; k < 2; k++) for (int i = 0; i < 5; i++) p.glow((k == 0 ? s * .5 : w - s * .5) + (noise(i, k, 71) - .5) * s, h * (.2 + .13 * i), s * .5, pick(noise(i, k, 72), 0x5B2A94, 0x2E1A66, 0x7A2A8C), .2);
        // острови
        island(p, (int) (w - s * .56), (int) (h * .62), Math.max(9, s * .36), 73);
        island(p, (int) (s * .8), (int) (h * .72), Math.max(5, s * .16), 74);
        for (int x = 0; x < w; x++) {
            int top = h - 12 - (int) (hills(x, 24, 75) * 9);
            for (int y = top; y < h; y++) p.dot(x, y, stone(x, y, y == top));
        }
        // обсидіанова вежа
        int tw = Math.max(7, Math.min(17, s / 4)), tx = (int) (s * .36) - tw / 2, ty = crystal(h);
        for (int y = ty; y < h - 8; y++) for (int x = 0; x < tw; x++) {
            p.dot(tx + x, y, x == 0 ? 0x4A3A68 : x == tw - 1 ? 0x0D0912 : (y % 6 == 0 || (x + y / 6 * 3) % 6 == 0) ? 0x120C1C : pick(noise(x, y, 76), 0x241A36, 0x1D142B, 0x2C2042));
        }
        p.rect(tx + tw / 2 - 2, ty - 2, 5, 2, 0x6E6A74);
        chorus(p, (int) (w - s * .62), (int) (h * .62), Math.min(34, h / 5), 77);
        chorus(p, (int) (w - s * .4), (int) (h * .62), Math.min(22, h / 7), 78);
        chorus(p, (int) (w - s * .15), h - 14, Math.min(40, h / 4), 79);
        chorus(p, (int) (s * .82), (int) (h * .72), Math.min(16, h / 9), 80);
        p.sprite(new String[]{"KKKK", "KKKK", "MKKM", "KKKK", ".KK.", ".KK.", ".KK.", "K..K", "K..K", "K..K", "K..K", "K..K", "K..K"}, (int) (s * .66), h - 28, false); // ендермен
    }

    private static int stone(int x, int y, boolean top) {
        return top ? 0xF1F3C6 : pick(noise(x / 2, y / 2, 81), 0xDDDFA6, 0xCED196, 0xE6E8B4, 0xC2C588);
    }

    private static void island(Px p, int cx, int y0, double half, int seed) {
        for (int x = (int) -half; x <= half; x++) {
            double k = 1 - Math.abs(x) / half;
            int top = y0 - (int) (hills(cx + x, 7, seed) * 2), deep = (int) (half * .75 * Math.sqrt(k) * (.7 + .5 * noise(cx + x, 1, seed)) + 1);
            for (int y = top; y < top + deep; y++) p.dot(cx + x, y, lerp(stone(cx + x, y, y == top), 0x6E6A5C, Math.max(0, (y - top) / (double) deep - .45)));
        }
    }

    private static void chorus(Px p, int x, int base, int height, int seed) {
        stem(p, x, base, height, 0, seed, 0);
    }

    private static void stem(Px p, int x, int y, int left, int lean, int seed, int deep) {
        int len = Math.min(left, 5 + (int) (noise(seed, deep, 90) * 5));
        for (int i = 0; i < len; i++) p.rect(x, y - i, 2, 1, i % 3 == 0 ? 0x8A5F95 : 0x6E4778);
        y -= len;
        left -= len;
        if (left <= 3 || deep > 4) {
            p.rect(x - 1, y - 2, 4, 3, 0xE9DDF2);
            p.rect(x, y - 1, 2, 1, 0xB98FD0);
            return;
        }
        for (int d = -1; d <= 1; d += 2) {
            if (noise(seed, deep * 3 + d, 91) < .22) continue;
            int n = 3 + (int) (noise(seed, deep * 5 + d, 92) * 3);
            p.rect(d < 0 ? x - n : x, y, n + 2, 2, 0x6E4778);
            stem(p, x + d * n, y, (int) (left * (d < 0 ? .8 : .95)), d, seed * 7 + d, deep + 1);
        }
    }

    private static void endMove(Px p, int s, double t) {
        int w = p.w, h = p.h;
        double q = (t * 9) % (w + 90);
        int f = (int) (t * 3) % 2, dx = (int) (w + 30 - q), dy = (int) (h * .17 + Math.sin(t * .7) * 5);
        p.sprite(DRAGON[f], dx, dy, false);
        // кристал на вежі
        double cx = s * .36, cy = crystal(h) - 9 + Math.sin(t * 2) * 1.6;
        p.glow(cx, cy, 15 + Math.sin(t * 3) * 2, 0xFF7BE6, .6);
        for (int y = -5; y <= 5; y++) for (int x = -5; x <= 5; x++) {
            double a = t * 1.4, rx = Math.abs(x * Math.cos(a) - y * Math.sin(a)), ry = Math.abs(x * Math.sin(a) + y * Math.cos(a)), m = Math.max(rx, ry);
            if (m <= 1.8) p.dot((int) cx + x, (int) (cy + y), 0xFF5FD8);
            else if (m <= 3) p.mix((int) cx + x, (int) (cy + y), 0xB36BFF, .55);
            else if (m <= 4) p.dot((int) cx + x, (int) (cy + y), 0xE9E2F6);
        }
        for (int i = 0; i < 44; i++) { // частинки порталу
            double u = (t * (.04 + .06 * noise(i, 1, 82)) + noise(i, 2, 82)) % 1, x = noise(i, 3, 82) * s + Math.sin(t * .8 + i) * 4;
            p.mix((int) (i % 2 == 0 ? x : w - x), (int) (h * (1 - u)), i % 3 == 0 ? 0xE27BFF : 0x9A4DE0, Math.sin(u * Math.PI) * (.6 + .4 * Math.sin(t * 4 + i)));
        }
        double b = .6 + .4 * Math.sin(t * 2.6); // очі ендермена
        p.mix((int) (s * .66), h - 26, 0xFF8BF0, b);
        p.mix((int) (s * .66) + 3, h - 26, 0xFF8BF0, b);
    }

    // ------------------------------------------------------------------ різдвяна ніч (24.12.2026)

    private static final String[] DEER = {"0.0......", ".00......", "100......", ".0000000.", "..000000.", "..2.2.2.2"};
    private static final String[] SLEIGH = {".....RR..", "....RRWR.", "Y...rRR.B", "YRRRRRRBB", ".RYRYRYRR", ".rrrrrrr.", "y.y...y..", "yyyyyyyyy"};
    /** Кольори вогників на ялинці, по черзі. */
    private static final int[] BULBS = {0xFF5A4E, 0xFFD35A, 0x62D66B, 0x6CB8FF, 0xFF8BE0};

    private static int drift(int x, int h) {
        return h - 15 - (int) (hills(x, 30, 101) * 10);
    }

    private static int treeX(int s) {
        return (int) (s * .5);
    }

    private static int treeH(int s, int h) {
        return (int) Math.min(h * .46, s * 1.5);
    }

    private static double treeHalf(int s, int h) {
        return Math.min(Math.max(8, s * .36), treeH(s, h) * .36);
    }

    private static int houseW(int s) {
        return Math.max(16, Math.min(44, (int) (s * .62)));
    }

    private static int houseX(int w, int s) {
        return (int) (w - s * .52) - houseW(s) / 2;
    }

    private static int houseY(int w, int h, int s) {
        return drift(houseX(w, s) + houseW(s) / 2, h) - 3 - houseW(s) / 2;
    }

    private static void xmas(Px p, int s, Random r) {
        int w = p.w, h = p.h;
        p.sky(0x050A22, 0x0B1740, 0x1B2F66, 0x3D5590);
        for (int i = 0; i < w * h / 210; i++) p.mix(r.nextInt(w), (int) (r.nextDouble() * r.nextDouble() * h * .7), 0xE6EEFF, .25 + r.nextDouble() * .7);
        double mx = s * .42, my = Math.max(20, h * .12), mr = Math.min(12, Math.max(5, s * .2));
        p.glow(mx, my, mr * 3.4, 0xC9DAFF, .55);
        p.disc(mx, my, mr, 0xFBF6E0);
        p.disc(mx - mr * .35, my - mr * .2, mr * .24, 0xE2DCC0);
        p.disc(mx + mr * .35, my + mr * .35, mr * .28, 0xE6E0C6);
        for (int row = 0; row < 2; row++) { // далекі гори зі снігом
            for (int x = 0; x < w; x++) {
                double k = hills(x, row == 0 ? 34 : 22, 103 + row) + hills(x, 7, 105 + row) * .18;
                int top = (int) (h * (row == 0 ? .66 : .76) - k * h * .16);
                for (int y = top; y < h; y++) {
                    boolean cap = y - top < 4 + noise(x / 2, 1, 107 + row) * 7;
                    p.dot(x, y, cap ? row == 0 ? 0x8FA6D6 : 0xA9BEE6 : row == 0 ? 0x2B4079 : 0x243566);
                }
            }
        }
        for (int x = -4; x < w + 6; x += 7) { // темний ліс на обрії
            int th = (int) (h * (.05 + .06 * noise(x, 2, 109))), base = drift(x, h) + 4;
            for (int y = 0; y < th; y++) {
                int half = (int) (y / (double) th * 4 + (y % 4) * .4);
                for (int i = -half; i <= half; i++) p.dot(x + i, base - th + y, y % 4 == 0 || y < 2 ? 0x7F97C4 : 0x18284F);
            }
        }
        snowPine(p, (int) (s * .08), drift((int) (s * .08), h) + 4, (int) (h * .3), Math.max(6, s * .22));
        snowPine(p, (int) (w - s * .06), drift((int) (w - s * .06), h) + 4, (int) (h * .4), Math.max(7, s * .26));
        snowPine(p, (int) (w - s * .95), drift((int) (w - s * .95), h) + 4, (int) (h * .24), Math.max(5, s * .17));
        house(p, houseX(w, s), houseY(w, h, s), houseW(s));
        for (int x = 0; x < w; x++) {
            int top = drift(x, h);
            for (int y = top; y < h; y++) p.dot(x, y, y == top ? 0xFFFFFF : lerp(pick(noise(x / 2, y / 2, 111), 0xE3ECFB, 0xD6E2F6, 0xECF3FE), 0x9FB4DC, (y - top) / 40.0));
        }
        int tx = treeX(s), base = drift(tx, h) + 3, th = treeH(s, h);
        snowPine(p, tx, base, th, treeHalf(s, h));
        int[] gift = {0xE2453B, 0x3F7FD6, 0x4FA04A};
        for (int i = 0; i < 3; i++) { // подарунки під ялинкою
            int gw = 6 + i % 2 * 2, gx = tx + (i == 0 ? -11 : i == 1 ? 4 : 12), gy = base - gw + 3 + i % 2;
            p.rect(gx, gy, gw, gw, gift[i]);
            p.rect(gx, gy, gw, 1, lerp(gift[i], 0xFFFFFF, .35));
            p.rect(gx + gw / 2 - 1, gy, 2, gw, 0xFFE27A);
            p.rect(gx + gw / 2 - 2, gy - 1, 4, 1, 0xFFE27A);
        }
    }

    private static void snowPine(Px p, int x, int base, int height, double half) {
        half = Math.min(half, height * .36);
        p.rect(x - 1, base - height / 6, 3, height / 6 + 2, 0x3A271B);
        int layers = Math.max(4, height / 18);
        double lh = height * .92 / layers;
        for (int y = 0; y < height * .92; y++) {
            double in = y % lh / lh, hw = half * ((double) y / height * .74 + in * .28) + .6;
            for (int i = (int) -hw; i <= hw; i++) {
                double n = noise(x + i, y, 113), edge = Math.abs(i) / (hw + .01);
                if (in > .9 && ((x + i) & 1) == 0) continue;
                boolean snow = in < .2 && edge > .15 && n > .2 || edge > .8 && in > .45 && in < .85 && n > .35;
                p.dot(x + i, base - height + y, snow ? pick(n, 0xD5E3F8, 0xF3F8FF) : in > .8 ? 0x113A2E : pick(n, 0x1D5B42, 0x184D39, 0x23694B));
            }
        }
    }

    private static void house(Px p, int x, int y, int hw) {
        int hh = hw / 2 + 8, roof = hw / 2;
        p.rect(x + hw - hw / 4 - 2, y - roof + 1, Math.max(4, hw / 8), roof, 0x7A3B30); // димар
        p.rect(x + hw - hw / 4 - 3, y - roof, Math.max(4, hw / 8) + 2, 2, 0xF3F8FF);
        for (int j = 0; j < hh; j++) for (int i = 0; i < hw; i++) p.dot(x + i, y + j, j % 4 == 3 ? 0x4A2D1C : pick(noise((x + i) / 3, y + j / 4, 115), 0x7E5232, 0x8A5B38, 0x74492C));
        for (int j = 0; j < roof; j++) { // дах під снігом
            int over = (int) ((double) j / roof * (hw / 2 + 4));
            for (int i = -over; i <= over; i++) p.dot(x + hw / 2 + i, y - roof + j + 1, over - Math.abs(i) < 4 || j > roof - 4 ? pick(noise(x + i, j, 116), 0xF3F8FF, 0xDCE8FA) : 0x8E2F2A);
        }
        for (int i = -3; i < hw + 4; i += 3) p.rect(x + i, y + 1, 1, 1 + (int) (noise(i, x, 117) * 4), 0xCFE4FF); // бурульки
        int q = Math.max(4, hw / 6), wy = y + hh / 3;
        for (int k = 0; k < 2; k++) {
            int wx = k == 0 ? x + hw / 6 - 1 : x + hw - hw / 6 - q + 1;
            p.rect(wx - 1, wy - 1, q + 2, q + 2, 0x3A2316);
            p.rect(wx, wy, q, q, 0xFFD479);
            p.rect(wx + q / 2, wy, 1, q, 0x9A6B42);
            p.rect(wx, wy + q / 2, q, 1, 0x9A6B42);
        }
        int dw = Math.max(4, hw / 6), dx = x + hw / 2 - dw / 2, dy = y + hh / 3;
        p.rect(dx, dy, dw, hh - hh / 3, 0x5A2018);
        p.disc(dx + dw / 2.0 - .5, dy + 3, 1.9, 0x3E8F4B); // вінок
        p.dot(dx + dw / 2, dy + 5, 0xE2453B);
    }

    private static void xmasMove(Px p, int s, double t) {
        int w = p.w, h = p.h;
        for (int i = 0; i < 14; i++) p.mix((int) (noise(i, 2, 121) * w), (int) (noise(i, 3, 121) * h * .35), 0xFFFFFF, .5 + .5 * Math.sin(t * (.8 + noise(i, 1, 121)) + i));
        // сани з оленями летять справа наліво
        double q = (t * 11) % (w + 150);
        int sx = (int) (w + 20 - q);
        double sy = h * .24 + Math.sin(t * .6) * 5;
        for (int k = 0; k < 3; k++) p.sprite(DEER, sx + k * 13, (int) (sy + Math.sin(t * 3 + k) * 1.4), false, 0xC98E58, 0xFF5A4E, 0x8E5F38);
        for (int i = 9; i < 42; i++) p.mix(sx + i, (int) sy + 4, 0xD9A520, .6);
        p.sprite(SLEIGH, sx + 41, (int) sy - 1, false);
        for (int i = 0; i < 16; i++) p.mix(sx + 51 + i * 2, (int) (sy + 5 + Math.sin(t * 3 + i) * 2), 0xFFE9A8, (1 - i / 16.0) * (.5 + .4 * Math.sin(t * 2.4 + i * 2)));
        // вогники плавно міняють яскравість, без різкого блимання
        int tx = treeX(s), th = treeH(s, h), top = drift(tx, h) + 3 - th;
        double half = treeHalf(s, h);
        int n = Math.max(14, th / 3);
        for (int i = 0; i < n; i++) {
            double y = th * (.12 + .76 * i / n), hw = half * (y / th * .74 + .06), x = Math.sin(i * 2.4) * hw, k = .55 + .45 * Math.sin(t * 1.6 + i * 1.9);
            int c = BULBS[i % BULBS.length];
            p.glow(tx + x + .5, top + y + .5, 5, c, .35 + .5 * k);
            p.rect((int) (tx + x), (int) (top + y), 2, 2, lerp(c, 0xFFFFFF, .35 * k));
        }
        double star = .8 + .2 * Math.sin(t * 1.5);
        p.glow(tx, top - 2, 11, 0xFFD96A, .6 * star);
        p.rect(tx - 3, top - 2, 7, 1, 0xFFE27A);
        p.rect(tx, top - 5, 1, 7, 0xFFE27A);
        p.rect(tx - 1, top - 3, 3, 3, 0xFFF4C2);
        // хатинка: тепле світло у вікнах і дим
        int hw = houseW(s), hx = houseX(w, s), hy = houseY(w, h, s);
        double warm = .32 + .06 * Math.sin(t * 1.9) + .04 * Math.sin(t * 4.3);
        p.glow(hx + hw * .24, hy + hw * .28, hw * .42, 0xFFC25A, warm);
        p.glow(hx + hw * .78, hy + hw * .28, hw * .42, 0xFFC25A, warm);
        for (int i = 0; i < 9; i++) {
            double u = (t * .11 + i / 9.0) % 1;
            p.glow(hx + hw - hw / 4.0 + Math.sin(t * .5 + u * 5) * 4 * u + u * 9, hy - hw / 2.0 - 2 - u * h * .15, 2 + u * 5, 0xC9D3EA, .5 * (1 - u));
        }
        for (int i = 0; i < Math.max(60, s * h / 170); i++) { // сніг обабіч: ближчі сніжинки більші і швидші
            boolean near = i % 4 == 0;
            double v = near ? .11 : .06, u = (t * (v + .03 * noise(i, 1, 123)) + noise(i, 2, 123)) % 1;
            int x = (int) (noise(i, 3, 123) * (s + 8) + Math.sin(t * .7 + i) * (near ? 5 : 3)) - 4, y = (int) (u * (h + 6)) - 3;
            if (i % 2 == 1) x = w - x;
            p.mix(x, y, 0xFFFFFF, near ? .95 : .6);
            if (near) {
                p.mix(x + 1, y, 0xFFFFFF, .8);
                p.mix(x, y + 1, 0xE8F0FF, .8);
                p.mix(x + 1, y + 1, 0xE8F0FF, .6);
            }
        }
    }

    // ------------------------------------------------------------------ чарівний замок (28.12.2026)

    /*
     * Гаммер: «анімований фон "Чарівний замок": ніч, річкою до замку пливе багато лодочок, а на фоні замок на горі».
     * Замок власний: башти, їх місця і пропорції придумано тут, з жодного зображення не перемальовано.
     */
    private static final String[] BOAT = {"...1..........", "...K...2...2..", "...K..222.222.", "..222.244..44.", "..244.333.555.", "Bb555b222b222b", ".BbbbbbbbbbbB.", "..BKBKBKBKBB..", "...BBBBBBBB..."};
    private static final String[] BOATLET = {"..1......", "..K.2.2..", "..K2424..", "Bb23252b.", ".BbbbbB..", "..BBBB..."};
    private static final String[][] FLYER = {{"WW.......WW", ".WWW...WWW.", "..WWWWWWW..", "...wWWWw...", "....wOw....", "...sssss...", "...sSrSs..."},
            {"...........", "...........", "..WWWWWWW..", ".WWwWWWwWW.", "WW..wOw..WW", "...sssss...", "...sSrSs..."}};

    private static int river(int h) {
        return (int) (h * .77);
    }

    private static int castleW(int s, int h) {
        return (int) Math.max(24, Math.min(s * .92, h * .95));
    }

    private static int castleX(int w, int s, int h) {
        return (int) (w - Math.max(s * .5, castleW(s, h) * .53) - castleW(s, h) / 2.0);
    }

    /** Земля під замком. */
    private static int hill(int h) {
        return river(h) - (int) (h * .22);
    }

    private static int castleH(int s, int h) {
        return (int) Math.min(h * .47, castleW(s, h) * 1.25);
    }

    /** Башти: лівий край, ширина, висота стін, висота даху (частки замку); далі ближчі. */
    private static final double[][] TOWERS = {{.33, .1, .52, .2}, {.86, .1, .46, .2}, {.7, .08, .6, .19}, {.02, .09, .34, .17}, {.52, .15, .7, .3}, {.45, .07, .36, .15}, {.93, .08, .24, .14}};

    private static void castle(Px p, int s, Random r) {
        int w = p.w, h = p.h, wl = river(h);
        p.sky(0x050818, 0x0B1336, 0x1A2860, 0x33498A, 0x4A5F9C);
        for (int i = 0; i < w * h / 170; i++) p.mix(r.nextInt(w), (int) (r.nextDouble() * r.nextDouble() * h * .62), pick(r.nextDouble(), 0xE6EEFF, 0xFFF3CF, 0xC9D6FF), .25 + r.nextDouble() * .7);
        double mx = s * .42, my = Math.max(18, h * .16), mr = Math.min(15, Math.max(6, s * .22));
        p.glow(mx, my, mr * 3.6, 0xC9DAFF, .6);
        p.disc(mx, my, mr, 0xFBF6DE);
        p.disc(mx - mr * .35, my - mr * .2, mr * .24, 0xE0DABD);
        p.disc(mx + mr * .3, my + mr * .4, mr * .28, 0xE4DEC4);
        p.disc(mx + mr * .1, my - mr * .55, mr * .15, 0xE4DEC4);
        for (int i = 0; i < 5; i++) { // тонкі хмари біля місяця
            double cx = noise(i, 1, 141) * w, cy = h * (.1 + .3 * noise(i, 2, 141)), len = 10 + noise(i, 3, 141) * 26;
            for (int x = (int) -len; x <= len; x++) for (int y = -1; y <= 1; y++) p.mix((int) cx + x, (int) cy + y + (int) (Math.sin(x * .2 + i) * 1.2), 0x8FA3D8, .22 * (1 - Math.abs(x) / len) * (y == 0 ? 1 : .5));
        }
        for (int row = 0; row < 3; row++) { // гори, ближчі темніші
            for (int x = 0; x < w; x++) {
                double k = hills(x, 40 - row * 9, 143 + row) + hills(x, 9, 146 + row) * .2;
                int top = (int) (wl - h * (.1 - row * .025) - k * h * (.24 - row * .06));
                for (int y = top; y < wl; y++) p.dot(x, y, y == top ? lerp(row == 0 ? 0x3E5088 : row == 1 ? 0x2B3A6C : 0x1B2850, 0xA9BEE6, .3) : row == 0 ? 0x3E5088 : row == 1 ? 0x2B3A6C : 0x1B2850);
            }
        }
        for (int x = 0; x < w; x++) for (int y = wl - 5; y < wl; y++) p.mix(x, y, 0x9FB4DC, .09 * (y - wl + 6)); // туман над водою
        for (int y = wl; y < h; y++) for (int x = 0; x < w; x++) p.dot(x, y, lerp(lerp(0x2C4078, 0x0A1130, Math.pow((y - wl) / (double) (h - wl), .6)), 0x3A528E, y == wl ? .8 : noise(x / 3, y, 149) > .86 ? .35 : 0));
        viaduct(p, s, wl);
        cliffs(p, s, wl);
        walls(p, s);
        for (int y = wl + 1; y < h; y++) { // доріжка від місяця
            double wide = 2 + (y - wl) * .28;
            for (int x = (int) -wide; x <= wide; x++) if (noise(x, y, 150) > .45) p.mix((int) mx + x, y, 0xE9EEFF, .42 * (1 - Math.abs(x) / (wide + 1)));
        }
        for (int x = 0; x < w; x++) { // берег ліворуч унизу
            double in = x / (s * .5);
            if (in >= 1) break;
            int top = (int) (h - (1 - in * in) * h * .07 - hills(x, 8, 151) * 3);
            for (int y = top; y < h; y++) p.dot(x, y, y == top ? 0x3A4E86 : pick(noise(x / 2, y / 2, 152), 0x101834, 0x0D142C, 0x141D3C));
        }
        nightPine(p, (int) (s * .07), h - 2, (int) (h * .34), s * .15);
        nightPine(p, (int) (s * .24), h - 1, (int) (h * .2), s * .1);
    }

    private static void nightPine(Px p, int x, int base, int height, double half) {
        half = Math.min(Math.max(4, half), height * .34);
        for (int y = 0; y < height; y++) {
            double in = y % 9 / 9.0, hw = half * ((double) y / height * .75 + in * .28) + .4;
            for (int i = (int) -hw; i <= hw; i++) p.dot(x + i, base - height + y, i > hw - 1.5 && in > .2 ? 0x32487E : 0x0B1229);
        }
    }

    /** Міст на високих арках від замкової гори до сусідньої. */
    private static void viaduct(Px p, int s, int wl) {
        int w = p.w, h = p.h, cw = castleW(s, h), x1 = castleX(w, s, h), y = hill(h) + 5, span = Math.max(7, cw / 8), x0 = x1 - span * 5, r = (span - 2) / 2;
        for (int x = Math.max(0, x0 - cw / 3); x < x0 + 4; x++) { // дальній берег моста
            int top = y + 1 + (int) (Math.pow(Math.max(0, (x0 - x) / (cw / 3.0)), 1.6) * (wl - y)) + (int) (hills(x, 5, 159) * 2);
            for (int j = top; j <= wl; j++) p.dot(x, j, j == top ? 0x33594F : pick(noise(x / 2, j / 3, 160), 0x1D2850, 0x25325F, 0x18224A));
        }
        for (int x = x0; x < x1 + 2; x++) {
            int in = Math.floorMod(x - x0, span);
            for (int j = y; j <= wl; j++) {
                double up = in >= 2 ? r - Math.sqrt(Math.max(0, r * r - Math.pow(in - 2 - (span - 3) / 2.0, 2))) : 0;
                if (in >= 2 && j > y + 3 + up) break;
                p.dot(x, j, j == y ? 0x94A6D6 : in == 0 ? 0x7383B8 : in == 1 ? 0x3E4A7C : 0x4C598E);
            }
        }
    }

    /** Скеля під замком: круто з боку води, унизу грот, куди заходять човни. */
    private static void cliffs(Px p, int s, int wl) {
        int w = p.w, h = p.h, cw = castleW(s, h), x0 = castleX(w, s, h), gy = hill(h);
        for (int x = Math.max(0, x0 - cw / 5); x < w; x++) {
            double in = (x - (x0 - cw / 5.0)) / (cw * .2);
            int top = in < 1 ? (int) (wl - (wl - gy) * Math.pow(Math.max(0, in), .45)) : gy;
            top += (int) (hills(x, 5, 153) * 3);
            for (int y = top; y < wl + 1; y++) {
                double n = noise(x / 2, y / 3, 154);
                int c = pick(n, 0x1D2850, 0x25325F, 0x18224A, 0x2C3B6C);
                double ridge = hills(x + y * .35 + Math.sin(y * .5) * 1.5, 7, 155);
                c = ridge > .66 ? lerp(c, 0x6F86BE, .3) : ridge < .25 ? lerp(c, 0x0A1026, .4) : c; // грані і тріщини
                p.dot(x, y, y <= top + 1 ? 0x33594F : c);
            }
        }
        int gx = grotto(w, s, h), gh = Math.max(4, (wl - gy) / 2);
        for (int y = 0; y < gh; y++) {
            int hw = (int) (gh * .75 * Math.sqrt(1 - Math.pow(1 - y / (double) gh, 2)));
            for (int i = -hw; i <= hw; i++) p.dot(gx + i, wl - gh + 1 + y, Math.abs(i) >= hw - 1 || y == 0 ? 0x0F1733 : lerp(0x3A2413, 0xE8A24A, y / (double) gh * .75 * (1 - Math.abs(i) / (hw + 1.0))));
        }
    }

    private static int grotto(int w, int s, int h) {
        return castleX(w, s, h) + (int) (castleW(s, h) * .3);
    }

    private static final int WALL = 0x5E6CA0, SHADE = 0x3E4A7C, LIT = 0x94A6D6, ROOF = 0x26335F, ROOF_LIT = 0x5570AC;

    private static void walls(Px p, int s) {
        int w = p.w, h = p.h, cw = castleW(s, h), ch = castleH(s, h), x0 = castleX(w, s, h), gy = hill(h) + 2;
        for (int i = 0; i < 4; i++) tower(p, x0, cw, ch, gy, i);
        // стіна з зубцями між баштами
        int wy = gy - (int) (ch * .2);
        stones(p, x0 + (int) (cw * .3), wy, (int) (cw * .66), gy - wy);
        for (int x = 0; x < cw * .66; x += 4) p.rect(x0 + (int) (cw * .3) + x, wy - 2, 2, 2, LIT);
        // велика зала: довгий дах, високі вікна, шпилі на кутах
        int hx = x0 + (int) (cw * .1), hw = (int) (cw * .27), hy = gy - (int) (ch * .24), roof = Math.max(3, (int) (ch * .13));
        stones(p, hx, hy, hw, gy - hy);
        for (int j = 0; j < roof; j++) {
            int cut = j / 3;
            p.rect(hx - 1 + cut, hy - 1 - j, hw + 2 - 2 * cut, 1, j == roof - 1 ? ROOF_LIT : (j & 3) == 3 ? 0x1D284E : ROOF);
        }
        for (int k = 0; k < 2; k++) spire(p, k == 0 ? hx : hx + hw - 1, hy, Math.max(4, roof));
        for (int i = 4; i < TOWERS.length; i++) tower(p, x0, cw, ch, gy, i);
        for (int[] q : windows(w, h, s)) for (int y = 0; y < q[3]; y++) for (int x = 0; x < q[2]; x++) p.dot(q[0] + x, q[1] + y, y == 0 && q[3] > 3 ? 0xFFE9A8 : 0xFFC75E);
    }

    private static void stones(Px p, int x0, int y0, int sw, int sh) {
        for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
            int c = x == 0 ? LIT : x >= sw - Math.max(1, sw / 4) ? SHADE : WALL;
            if (noise((x0 + x) / 2, y0 + y, 157) > .8) c = lerp(c, 0x2C3768, .35);
            p.dot(x0 + x, y0 + y, c);
        }
    }

    private static void spire(Px p, int x, int base, int height) {
        p.rect(x, base - height / 2, 1, height / 2 + 2, LIT);
        p.rect(x, base - height, 1, height / 2, ROOF_LIT);
    }

    private static void tower(Px p, int x0, int cw, int ch, int gy, int i) {
        double[] t = TOWERS[i];
        int tw = Math.max(3, (int) Math.round(cw * t[1])) | 1, tx = x0 + (int) (cw * t[0]), th = (int) (ch * t[2]), roof = Math.max(4, (int) (ch * t[3])), top = gy - th;
        stones(p, tx, top, tw, th);
        p.rect(tx - 1, top, tw + 2, Math.max(1, tw / 6), SHADE); // виступ під дахом
        p.rect(tx - 1, top, 1, Math.max(1, tw / 6), LIT);
        for (int j = 0; j < roof; j++) {
            double hw = (tw / 2.0 + 1.6) * Math.pow(1 - j / (double) roof, 1.15);
            for (int x = (int) Math.ceil(-hw); x <= hw; x++) p.dot(tx + tw / 2 + x, top - 1 - j, x < -hw + 1.2 ? ROOF_LIT : x > hw * .4 ? 0x1B2549 : ROOF);
        }
        p.rect(tx + tw / 2, top - roof - 2, 1, 3, LIT);
    }

    /** Вікна, що світяться: x, y, ширина, висота. */
    private static List<int[]> windows(int w, int h, int s) {
        int cw = castleW(s, h), ch = castleH(s, h), x0 = castleX(w, s, h), gy = hill(h) + 2;
        List<int[]> l = new java.util.ArrayList<int[]>();
        int hx = x0 + (int) (cw * .1), hw = (int) (cw * .27), hh = (int) (ch * .24), n = Math.max(2, hw / 5);
        for (int i = 0; i < n; i++) l.add(new int[]{hx + 2 + (int) ((hw - 4) * (i + .5) / n), gy - hh + Math.max(2, hh / 5), hw > 22 ? 2 : 1, Math.max(3, hh / 2)});
        for (int i = 0; i < TOWERS.length; i++) {
            double[] t = TOWERS[i];
            int tw = Math.max(3, (int) Math.round(cw * t[1])) | 1, th = (int) (ch * t[2]), tx = x0 + (int) (cw * t[0]), step = Math.max(6, ch / 11), big = tw > 8 ? 2 : 1;
            for (int y = Math.max(3, tw / 3 + 1), k = 0; y < th - ch * .24; y += step, k++) {
                if (k > 0 && noise(i, k, 158) < .3) continue;
                l.add(new int[]{tx + tw / 2 - (k % 2 == 0 ? 0 : tw / 5), gy - th + y, big, big + 1});
            }
        }
        for (int i = 0; i < 4; i++) l.add(new int[]{x0 + (int) (cw * (.62 + .08 * i)), gy - (int) (ch * .1), 1, 2});
        return l;
    }

    private static void castleMove(Px p, int s, double t) {
        int w = p.w, h = p.h, wl = river(h);
        for (int i = 0; i < 18; i++) p.mix((int) (noise(i, 2, 161) * w), (int) (noise(i, 3, 161) * h * .32), 0xFFFFFF, .5 + .5 * Math.sin(t * (.8 + noise(i, 1, 161)) + i));
        double fall = t % 11;
        if (fall < .9) for (int i = 0; i < 12; i++) { // падає зірка
            double q = fall / .9 * s * .8 - i;
            p.mix((int) (s * .1 + q), (int) (h * .06 + q * .4), 0xFFFFFF, (1 - i / 12.0) * (1 - fall / .9 * .6));
        }
        // вікна мерехтять, наче всередині свічки, і тремтять у воді
        int i = 0;
        for (int[] q : windows(w, h, s)) {
            double k = .5 + .22 * Math.sin(t * (1.1 + noise(i, 1, 162)) + i * 1.9) + .1 * Math.sin(t * 5 + i);
            p.glow(q[0] + q[2] / 2.0, q[1] + q[3] / 2.0, 3 + q[3], 0xFFB648, .5 * k);
            if (i % 2 == 0) for (int y = 0; y < (h - wl) * .55; y += 2) {
                p.mix(q[0] + (int) Math.round(Math.sin(t * 1.6 + y * .8 + i) * (1 + y * .05)), wl + 2 + y, 0xFFC75E, .42 * k * (1 - y / ((h - wl) * .55)));
            }
            i++;
        }
        for (i = 0; i < Math.max(24, w * (h - wl) / 260); i++) { // відблиски на воді
            int x = (int) ((noise(i, 1, 163) * (w + 20) + t * (1.5 + noise(i, 2, 163) * 2)) % (w + 20)) - 10, y = wl + 2 + (int) (noise(i, 3, 163) * (h - wl - 2));
            double k = .16 + .16 * Math.sin(t * 1.4 + i * 2.2);
            for (int j = 0; j < 3 + i % 4; j++) p.mix(x + j, y, 0xB9CBF5, k);
        }
        int gx = grotto(w, s, h);
        p.glow(gx, wl - 1, Math.max(8, s * .16), 0xFFB04A, .42 + .06 * Math.sin(t * 2.3));
        // човни: з усієї ширини річки сходяться до грота, далі менші; спершу малюємо дальші
        int n = Math.max(9, Math.min(22, w / 10)), east = n / 5; // останні пливуть з правого краю
        for (int k = 0; k < n; k++) {
            // на сторінці гравця праворуч від вмісту теж має бути людно, а шлях звідти короткий: пливуть частіше
            boolean left = k >= n - east;
            double at = left ? t * .028 + k / (double) east : t * .013 + k / (double) (n - east);
            boat(p, gx, wl, h, noise(k + (int) Math.floor(at) * 7, 1, 164), at % 1, left, t, k);
        }
        // сова з листом летить до замку
        double fly = t % 26 / 17;
        if (fly < 1) {
            int x = (int) (fly * (w + 24)) - 12, y = (int) (h * (.36 - .16 * fly) + Math.sin(t * .9) * 4);
            p.sprite(FLYER[Math.sin(t * 7) > 0 ? 0 : 1], x, y, false);
        }
    }

    private static void boat(Px p, int gx, int wl, int h, double lane, double q, boolean left, double t, int k) {
        double from = left ? p.w + 14 : -14, x = from + (gx - from) * q, deep = (h - wl) * (.25 + .62 * lane) * (1 - Math.pow(q, 3)), y = wl + 1 + deep;
        boolean near = h > 90 && deep > (h - wl) * .22;
        String[] art = near ? BOAT : BOATLET;
        int bx = (int) x - art[0].length() / 2, by = (int) (y + Math.sin(t * 1.5 + k * 1.7) * .8) - art.length + 1;
        double in = Math.min(1, (1 - q) * 16), lamp = .75 + .2 * Math.sin(t * 3 + k * 2.1);
        if (in < .35) return; // уже в гроті
        for (int j = 1; j < 9; j++) p.mix(left ? bx + art[0].length() - 1 + j : bx - j, by + art.length - 1, 0xC9D8FA, .3 * (1 - j / 9.0)); // слід на воді
        p.sprite(art, bx, by, !left, 0, 0xFFE9A8, 0x141A3A, 0x8E2A34, 0xE8B894, 0x2F5FA8);
        int lamp0 = near ? 3 : 2, lx = left ? bx + lamp0 : bx + art[0].length() - 1 - lamp0;
        p.glow(lx + .5, by + .5, near ? 7 : 5, 0xFFC25A, .7 * lamp);
        p.mix(lx, by, 0xFFF6D8, lamp);
        for (int j = 0; j < (near ? 6 : 3); j++) p.mix(lx + (int) Math.round(Math.sin(t * 2 + j + k)), by + art.length + 1 + j, 0xFFC25A, .5 * lamp * (1 - j / 6.0));
    }
}
