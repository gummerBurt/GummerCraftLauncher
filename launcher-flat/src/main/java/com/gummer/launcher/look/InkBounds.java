/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.swing.MovingImage;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.WeakHashMap;

/** 22.12.2026: межі видимих пікселів картинки (прозорі поля довкола не рахуються), пораховані один раз. */
final class InkBounds {

    /** Слабша за це тінь чи згладжений край на око вже порожні. */
    private static final int SEEN = 24;
    private static final Map<BufferedImage, Rectangle> KNOWN = new WeakHashMap<BufferedImage, Rectangle>();

    private InkBounds() {
    }

    static Rectangle of(BufferedImage img) {
        Rectangle all = new Rectangle(img.getWidth(), img.getHeight());
        // рухома: інші кадри можуть бути ширші за перший
        if (img instanceof MovingImage || !img.getColorModel().hasAlpha()) return all;
        synchronized (KNOWN) {
            Rectangle r = KNOWN.get(img);
            if (r == null) KNOWN.put(img, r = find(img, all));
            return new Rectangle(r);
        }
    }

    private static Rectangle find(BufferedImage img, Rectangle all) {
        int w = all.width, h = all.height, x0 = w, y0 = h, x1 = -1, y1 = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            img.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) {
                if (row[x] >>> 24 < SEEN) continue;
                x0 = Math.min(x0, x);
                x1 = Math.max(x1, x);
                y0 = Math.min(y0, y);
                y1 = y;
            }
        }
        return x1 < 0 ? all : new Rectangle(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }
}
