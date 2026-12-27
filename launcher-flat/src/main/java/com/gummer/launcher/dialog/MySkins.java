/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.manage.GamePrevious;

import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 27.12.2026 (гаммер: «нехай вже гравці мають якусь галерею своїх намальованих скінів»): «Мої скіни», звичайні PNG у
 * {@code <лаунчер>/my-skins}. Лише на цьому ПК; у «Спільноту» скін іде, коли гравець сам його опублікує. Однаковий малюнок
 * двічі не зберігається, а стає першим у списку. Файли, які гравець поклав у теку руками, теж видно.
 */
final class MySkins {

    static final class Skin {
        final File file;
        final byte[] png;
        final int[] px;
        final boolean slim;
        final long at;

        Skin(File file, byte[] png, int[] px, boolean slim, long at) {
            this.file = file;
            this.png = png;
            this.px = px;
            this.slim = slim;
            this.at = at;
        }
    }

    private static final String SLIM = "-slim.png", CLASSIC = "-classic.png";
    /** Більше у вікні не показуємо: найстаріші лишаються в теці. */
    private static final int MAX = 1000;

    private MySkins() {
    }

    static File dir(File base) {
        return new File(base, "my-skins");
    }

    /** Від найновішого. Не в потоці Swing: читає всі файли. */
    static synchronized List<Skin> list(File base) {
        File[] fs = dir(base).listFiles(f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".png") && f.length() <= 65536);
        List<Skin> l = new ArrayList<Skin>();
        if (fs == null) return l;
        final java.util.Map<File, Long> at = new java.util.HashMap<File, Long>(); // час читається раз: порівняння мусить бути сталим
        for (File f : fs) at.put(f, f.lastModified());
        Arrays.sort(fs, (a, b) -> Long.compare(at.get(b), at.get(a)));
        for (File f : fs) {
            if (l.size() == MAX) break;
            try {
                byte[] png = Files.readAllBytes(f.toPath());
                int[] px = SkinCatalogWindow.pixels(png);
                if (px == null) continue;
                String n = f.getName().toLowerCase(Locale.ROOT);
                boolean slim = n.endsWith(SLIM) || !n.endsWith(CLASSIC) && SkinRender.looksSlim(SkinModel.image(px));
                l.add(new Skin(f, png, px, slim, at.get(f)));
            } catch (IOException e) {
                // файл зайнятий чи зник: решта скінів видно
            }
        }
        return Collections.unmodifiableList(l);
    }

    /** Зберегти; true: новий, false: такий уже був і став першим. */
    static synchronized boolean add(File base, int[] px, boolean slim) throws IOException {
        byte[] png = SkinPaint.png(px);
        int[] now = SkinCatalogWindow.pixels(png);
        for (Skin s : list(base)) {
            if (s.slim != slim || !Arrays.equals(s.px, now)) continue;
            s.file.setLastModified(System.currentTimeMillis());
            return false;
        }
        File d = dir(base);
        Files.createDirectories(d.toPath());
        String name = "skin-" + new SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(new Date()), end = slim ? SLIM : CLASSIC;
        File f = new File(d, name + end);
        for (int i = 2; f.exists(); i++) f = new File(d, name + "-" + i + end);
        File tmp = new File(f.getPath() + ".tmp");
        Files.write(tmp.toPath(), png);
        Files.move(tmp.toPath(), f.toPath());
        return true;
    }

    /** PNG з ПК у галерею; старий 64x32 доповнюється до 64x64. null: це не скін. */
    static Boolean addFile(File base, File f) throws IOException {
        if (f.length() > 1 << 20) return null;
        int[] px;
        try {
            px = SkinModel.pixels(ImageIO.read(f));
        } catch (RuntimeException e) {
            px = null;
        }
        return px == null ? null : add(base, px, SkinRender.looksSlim(SkinModel.image(px)));
    }

    /** У кошик. */
    static synchronized boolean remove(Skin s) {
        return !s.file.exists() || GamePrevious.toTrash(s.file) && !s.file.exists();
    }
}
