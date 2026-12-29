/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 17.11.2026: заокруглені плашки (картки розділів, рядки модів) без згладженої фігури на кожному кадрі. Згладжена
 * фігура в Java2D малюється маскою шматками 32x32: кожен шматок рахується на процесорі і окремо вантажиться у
 * відеокарту. Велика картка розділу це сотні шматків на кожен кадр прокрутки (у вікні «Збірка» було близько 800 на
 * кадр). Тепер один раз малюється маленький зразок плашки (кути і по пікселю країв) у фізичних пікселях, а кадр
 * складається з дев'яти копіювань: кути як є, краї і середина розтягнуті. Пам'ять: кілька КБ на вид плашки,
 * незалежно від її розміру (картка списку модів буває на тисячі пікселів у висоту).
 */
public final class RoundBg {

    private static final int MAX = 64;
    private static final Map<List<Object>, BufferedImage> PATCHES = new LinkedHashMap<List<Object>, BufferedImage>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<List<Object>, BufferedImage> e) {
            return size() > MAX;
        }
    };

    private RoundBg() {
    }

    /**
     * Заливка fill і (якщо line не null) рамка в 1 логічний піксель: те саме, що fillRoundRect(0, 0, w - inset,
     * h - inset, arc, arc) і drawRoundRect(0, 0, w - 1, h - 1, arc, arc) зі згладжуванням.
     */
    public static void paint(Graphics2D g, int w, int h, int arc, Color fill, Color line, int inset) {
        paint(g, w, h, arc, fill, line, inset, 1);
    }

    /** 29.12.2026: {@link Edge#pill} у цілих логічних точках, з рамкою {@code lineW}, готовими кутами. */
    public static void pill(Graphics2D g, int x, int y, int w, int h, int arc, Color fill, Color line, double lineW) {
        g.translate(x, y);
        try {
            paint(g, w, h, arc, fill, line, 0, lineW);
        } finally {
            g.translate(-x, -y);
        }
    }

    private static void paint(Graphics2D g, int w, int h, int arc, Color fill, Color line, int inset, double lineW) {
        if (w <= 0 || h <= 0) return;
        AffineTransform at = g.getTransform();
        double ds = at.getScaleX();
        if (!DevicePixels.plain(at) || Math.abs(at.getScaleY() - ds) > 1e-6) {
            direct(g, w, h, arc, fill, line, inset, lineW);
            return;
        }
        int c = (int) Math.ceil(arc / 2.0 * ds) + 2;
        int s = 2 * c + 1;
        int ox = Edge.snap(at.getTranslateX()), oy = Edge.snap(at.getTranslateY());
        int pw = Edge.snap(at.getTranslateX() + w * ds) - ox, ph = Edge.snap(at.getTranslateY() + h * ds) - oy;
        if (pw < s + 2 || ph < s + 2) { // дрібна плашка: дешевше намалювати як є
            direct(g, w, h, arc, fill, line, inset, lineW);
            return;
        }
        BufferedImage p = patch(c, ds, arc, fill, line, inset, lineW);
        int[] dx = {ox, ox + c, ox + pw - c, ox + pw}, dy = {oy, oy + c, oy + ph - c, oy + ph};
        int[] sx = {0, c, c + 1, s};
        Graphics2D d = (Graphics2D) g.create();
        try {
            d.setTransform(new AffineTransform()); // фізичні пікселі; область малювання (clip) лишається та сама
            d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (int i = 0; i < 3; i += 2) {
                for (int j = 0; j < 3; j += 2) {
                    d.drawImage(p, dx[i], dy[j], dx[i + 1], dy[j + 1], sx[i], sx[j], sx[i + 1], sx[j + 1], null);
                }
            }
            d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); // пікселі цілі, країв не видно, а напівпрозоре Java так заливає вдвічі-вчетверо швидше (заміряно)
            // 23.12.2026: краї і середина це суцільні смуги, тож звичайна заливка. Раніше вони розтягувались з одного
            // пікселя, а без відеокарти Java рахує таке по пікселю: третина всього часу прокрутки сторінки гравця
            for (int k = 0; k < s; ) {
                int rgb = p.getRGB(c, k), to = k + 1;
                while (to < s && p.getRGB(c, to) == rgb) to++;
                fill(d, rgb, dx[1], at(k, c, dy), dx[2], at(to, c, dy)); // згори донизу посередині
                k = to;
            }
            for (int k = 0; k < s; ) {
                int rgb = p.getRGB(k, c), to = k + 1;
                while (to < s && k != c && to != c && p.getRGB(to, c) == rgb) to++;
                if (k < c) fill(d, rgb, dx[0] + k, dy[1], dx[0] + to, dy[2]);
                else if (k > c) fill(d, rgb, dx[2] + k - c - 1, dy[1], dx[2] + to - c - 1, dy[2]);
                k = to;
            }
        } finally {
            d.dispose();
        }
    }

    /** Рядок зразка {@code k} на екрані: єдиний рядок середини ({@code c}) розтягнутий на всю висоту. */
    private static int at(int k, int c, int[] dy) {
        return k <= c ? dy[0] + k : dy[2] + k - c - 1;
    }

    private static void fill(Graphics2D d, int argb, int x0, int y0, int x1, int y1) {
        if (argb >>> 24 == 0 || x1 <= x0 || y1 <= y0) return;
        d.setColor(new Color(argb, true));
        d.fillRect(x0, y0, x1 - x0, y1 - y0);
    }

    private static BufferedImage patch(int c, double ds, int arc, Color fill, Color line, int inset, double lineW) {
        List<Object> key = Arrays.<Object>asList(c, ds, arc, fill, line, inset, lineW);
        synchronized (PATCHES) {
            BufferedImage img = PATCHES.get(key);
            if (img != null) return img;
            int s = 2 * c + 1;
            img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D b = img.createGraphics();
            try {
                b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                b.scale(ds, ds);
                float l = (float) (s / ds);
                // 19.12.2026: рамка в ті самі фізичні пікселі, що і Edge (раніше на 125% її зрізало знизу і справа)
                int in = line != null ? 0 : inset;
                Edge.pill(b, 0, 0, l - in, l - in, arc, fill, line, lineW);
            } finally {
                b.dispose();
            }
            PATCHES.put(key, img);
            return img;
        }
    }

    private static void direct(Graphics2D g, int w, int h, int arc, Color fill, Color line, int inset, double lineW) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int in = line != null ? 0 : inset;
            Edge.pill(g2, 0, 0, w - in, h - in, arc, fill, line, lineW);
        } finally {
            g2.dispose();
        }
    }
}
