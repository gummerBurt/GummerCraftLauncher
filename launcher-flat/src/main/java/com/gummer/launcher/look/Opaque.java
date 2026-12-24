/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;

/**
 * 23.12.2026: межі непрозорих пікселів картинки (логотипи лежать по центру великого прозорого полотна), спільні для «Класики» і
 * «Бібліотеки». Обхід великого логотипа по одному пікселю займав 10-15 мс посеред першого кадру з ним; тепер він
 * рахується наперед у фоні ({@link #ready}), а не встиг, то одним проходом готового масиву.
 */
public final class Opaque {

    private static final Map<Image, Rectangle> KNOWN = Collections.synchronizedMap(new WeakHashMap<Image, Rectangle>());
    private static final Set<Image> ASKED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<Image, Boolean>()));

    private Opaque() {
    }

    public static Rectangle of(Image image) {
        Rectangle r = KNOWN.get(image);
        if (r == null) {
            r = find(image);
            KNOWN.put(image, r);
        }
        return new Rectangle(r);
    }

    /** Межі вже відомі; ні: рахуються у фоні. */
    public static boolean ready(final Image image) {
        if (image == null || KNOWN.containsKey(image)) return true;
        if (ASKED.add(image)) {
            Thread t = new Thread(() -> of(image), "GummerCraft logo bounds");
            t.setDaemon(true);
            t.start();
        }
        return false;
    }

    private static Rectangle find(Image image) {
        int w = image.getWidth(null), h = image.getHeight(null);
        if (!(image instanceof BufferedImage) || w <= 0 || h <= 0 || !((BufferedImage) image).getColorModel().hasAlpha()) return new Rectangle(0, 0, w, h);
        BufferedImage b = (BufferedImage) image;
        if (b.getType() != BufferedImage.TYPE_INT_ARGB) {
            BufferedImage c = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = c.createGraphics();
            g.setComposite(AlphaComposite.Src);
            g.drawImage(b, 0, 0, null);
            g.dispose();
            b = c;
        }
        int[] row = new int[w];
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            b.getRaster().getDataElements(0, y, w, 1, row);
            for (int x = 0; x < w; x++) {
                if (row[x] >>> 24 > 24) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    maxY = y;
                }
            }
        }
        return maxX < 0 ? new Rectangle(0, 0, w, h) : new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }
}
