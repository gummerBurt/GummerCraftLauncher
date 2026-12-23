/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.UiPlace;
import com.gummer.launcher.swing.MovingImage;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 22.12.2026 (гаммер: «коли гравець її відкриє - тоді вже показати як вона анімована на сторінці інтерфейсу»): коротка
 * анімація вікна з рухомим інтерфейсом. Під час публікації її знімає лаунчер автора ({@link #record}), на сторінці
 * інтерфейсу грає {@link #of}. Час анімацій під час знімання зупиняється на потрібній миті, тож швидкість ПК автора на
 * плавність не впливає, а кінець кола сходиться з початком.
 */
final class LookClip {

    private static final int[] WIDTHS = {640, 520, 400};
    private static final int LONGEST = 5000, STEP = 80, FRAMES = 40, CLEAR = 255;
    private static final int KEEP = 30;

    private LookClip() {
    }

    // ------------------------------------------------------------------ знімання

    /** GIF або null, якщо нічого не рухається. Не з потоку вікна; вікно показує {@code in}, потім попередню збірку. */
    static byte[] record(final Window owner, final Instance in) throws IOException, InterruptedException, InvocationTargetException {
        final String[] back = {null};
        final boolean[] ready = {false};
        final Runnable[] open = {null};
        for (int i = 0; i < 100 && LookShots.busy(); i++) Thread.sleep(50); // вікно ще повертається після знімка
        SwingUtilities.invokeAndWait(() -> {
            UiPlace p = UiPlace.current();
            if (p == null || p.isEditing()) return;
            back[0] = p.buildName();
            if (!in.getName().equals(back[0])) open[0] = LookShots.cover(owner); // перемикання збірки не видно
            ready[0] = p.showBuild(in.getName());
        });
        if (!ready[0]) {
            if (open[0] != null) SwingUtilities.invokeLater(open[0]);
            return null;
        }
        try {
            Thread.sleep(1200); // фон і кнопки змінюються плавно
            int loop = -1;
            for (int i = 0; i < 50 && loop < 0; i++) {
                shot(owner, -1);
                loop = MovingImage.loop();
                if (loop < 0) Thread.sleep(120);
            }
            if (loop <= 0) return null;
            loop = Math.min(loop, LONGEST);
            int n = Math.max(2, Math.min(FRAMES, Math.round(loop / (float) STEP))), step = Math.max(20, Math.round(loop / (float) n / 10) * 10);
            List<BufferedImage> all = new ArrayList<BufferedImage>();
            for (int i = 0; i < n; i++) {
                BufferedImage im = shot(owner, (long) i * loop / n);
                if (im == null) return null;
                all.add(DevicePixels.resize(im, Math.min(WIDTHS[0], im.getWidth()), Math.max(1, im.getHeight() * Math.min(WIDTHS[0], im.getWidth()) / im.getWidth()), false));
            }
            for (int w : WIDTHS) {
                List<BufferedImage> fit = all;
                if (w < all.get(0).getWidth()) {
                    fit = new ArrayList<BufferedImage>();
                    for (BufferedImage im : all) fit.add(DevicePixels.resize(im, w, Math.max(1, im.getHeight() * w / im.getWidth()), false));
                }
                byte[] gif = encode(fit, step);
                if (gif == null || gif.length <= Hub.CLIP_MAX) return gif;
            }
            return null;
        } finally {
            SwingUtilities.invokeLater(() -> {
                UiPlace p = UiPlace.current();
                if (p != null && back[0] != null && !back[0].equals(p.buildName())) p.showBuild(back[0]);
                if (open[0] == null) return;
                javax.swing.Timer t = new javax.swing.Timer(900, e -> open[0].run());
                t.setRepeats(false);
                t.start();
            });
        }
    }

    private static BufferedImage shot(final Window owner, final long at) throws InterruptedException, InvocationTargetException {
        final BufferedImage[] out = {null};
        SwingUtilities.invokeAndWait(() -> {
            MovingImage.pin(at);
            try {
                out[0] = CommunityDock.windowShot(owner);
            } finally {
                MovingImage.pin(-1);
            }
        });
        return out[0];
    }

    // ------------------------------------------------------------------ GIF

    /** Кадри одного розміру; у файл іде перший цілком, далі лише те, що змінилось. null: усі кадри однакові. */
    static byte[] encode(List<BufferedImage> frames, int stepMs) throws IOException {
        int w = frames.get(0).getWidth(), h = frames.get(0).getHeight();
        int[][] rgb = new int[frames.size()][];
        for (int i = 0; i < rgb.length; i++) rgb[i] = frames.get(i).getRGB(0, 0, w, h, null, 0, w);
        IndexColorModel cm = palette(rgb);
        byte[] near = new byte[1 << 15];
        boolean[] known = new boolean[1 << 15];
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ImageWriter gw = ImageIO.getImageWritersByFormatName("gif").next();
        boolean moved = false;
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bo)) {
            gw.setOutput(out);
            gw.prepareWriteSequence(null);
            byte[] was = null;
            for (int f = 0; f < rgb.length; f++) {
                byte[] px = new byte[w * h];
                for (int y = 0, i = 0; y < h; y++) for (int x = 0; x < w; x++, i++) px[i] = index(rgb[f][i], x, y, cm, near, known);
                int x0 = w, y0 = h, x1 = -1, y1 = -1;
                if (was == null) {
                    x0 = y0 = 0;
                    x1 = w - 1;
                    y1 = h - 1;
                } else for (int y = 0, i = 0; y < h; y++) for (int x = 0; x < w; x++, i++) {
                    if (px[i] == was[i]) continue;
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                }
                if (x1 < 0) x0 = y0 = x1 = y1 = 0; // кадр такий самий: один прозорий піксель тримає час
                else if (was != null) moved = true;
                BufferedImage im = new BufferedImage(x1 - x0 + 1, y1 - y0 + 1, BufferedImage.TYPE_BYTE_INDEXED, cm);
                byte[] line = new byte[im.getWidth()];
                for (int y = y0; y <= y1; y++) {
                    for (int x = x0; x <= x1; x++) {
                        int i = y * w + x;
                        line[x - x0] = was != null && px[i] == was[i] ? (byte) CLEAR : px[i];
                    }
                    im.getRaster().setDataElements(0, y - y0, line.length, 1, line);
                }
                gw.writeToSequence(new IIOImage(im, null, about(gw, im, x0, y0, stepMs, f == 0)), null);
                was = px;
            }
            gw.endWriteSequence();
        } finally {
            gw.dispose();
        }
        return moved ? bo.toByteArray() : null;
    }

    private static IIOMetadata about(ImageWriter gw, BufferedImage im, int x, int y, int stepMs, boolean first) throws IOException {
        IIOMetadata m = gw.getDefaultImageMetadata(new ImageTypeSpecifier(im), null);
        String name = m.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) m.getAsTree(name);
        IIOMetadataNode c = node(root, "GraphicControlExtension"), d = node(root, "ImageDescriptor");
        c.setAttribute("disposalMethod", "doNotDispose");
        c.setAttribute("userInputFlag", "FALSE");
        c.setAttribute("transparentColorFlag", "TRUE");
        c.setAttribute("transparentColorIndex", String.valueOf(CLEAR));
        c.setAttribute("delayTime", String.valueOf(stepMs / 10));
        d.setAttribute("imageLeftPosition", String.valueOf(x));
        d.setAttribute("imageTopPosition", String.valueOf(y));
        if (first) {
            IIOMetadataNode a = new IIOMetadataNode("ApplicationExtension");
            a.setAttribute("applicationID", "NETSCAPE");
            a.setAttribute("authenticationCode", "2.0");
            a.setUserObject(new byte[]{1, 0, 0}); // без кінця
            node(root, "ApplicationExtensions").appendChild(a);
        }
        m.setFromTree(name, root);
        return m;
    }

    private static IIOMetadataNode node(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) if (name.equals(root.item(i).getNodeName())) return (IIOMetadataNode) root.item(i);
        IIOMetadataNode n = new IIOMetadataNode(name);
        root.appendChild(n);
        return n;
    }

    private static final int[] GRAIN = {-7, 1, -5, 3, 5, -3, 7, -1, -4, 4, -6, 2, 8, 0, 6, -2};

    /** Найближчий колір палітри; зерно завжди на тих самих місцях, тож нерухоме між кадрами не міняється. */
    private static byte index(int c, int x, int y, IndexColorModel cm, byte[] near, boolean[] known) {
        int g = GRAIN[(y & 3) << 2 | x & 3] / 2;
        int r = clamp((c >> 16 & 255) + g), gr = clamp((c >> 8 & 255) + g), b = clamp((c & 255) + g);
        int k = r >> 3 << 10 | gr >> 3 << 5 | b >> 3;
        if (!known[k]) {
            int best = 0, dist = Integer.MAX_VALUE;
            r = r & 0xF8 | 4;
            gr = gr & 0xF8 | 4;
            b = b & 0xF8 | 4;
            for (int i = 0; i < CLEAR; i++) {
                int dr = cm.getRed(i) - r, dg = cm.getGreen(i) - gr, db = cm.getBlue(i) - b, d = 3 * dr * dr + 6 * dg * dg + db * db;
                if (d < dist) {
                    dist = d;
                    best = i;
                }
            }
            near[k] = (byte) best;
            known[k] = true;
        }
        return near[k];
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    /** 255 кольорів на всі кадри (медіанний поділ) і прозорий останній. */
    private static IndexColorModel palette(int[][] frames) {
        final int[] count = new int[1 << 15];
        for (int f = 0; f < frames.length; f += Math.max(1, frames.length / 8)) {
            for (int c : frames[f]) count[(c >> 19 & 31) << 10 | (c >> 11 & 31) << 5 | c >> 3 & 31]++;
        }
        List<Integer> used = new ArrayList<Integer>();
        for (int i = 0; i < count.length; i++) if (count[i] > 0) used.add(i);
        List<List<Integer>> boxes = new ArrayList<List<Integer>>();
        boxes.add(used);
        while (boxes.size() < CLEAR) {
            // ділиться та група, де найбільша помилка: розкид кольорів, зважений кількістю пікселів
            int at = -1, shift = 0;
            double most = 0;
            for (int i = 0; i < boxes.size(); i++) {
                List<Integer> b = boxes.get(i);
                if (b.size() < 2) continue;
                long n = 0;
                for (int k : b) n += count[k];
                for (int s = 10; s >= 0; s -= 5) {
                    int lo = 31, hi = 0;
                    for (int k : b) {
                        lo = Math.min(lo, k >> s & 31);
                        hi = Math.max(hi, k >> s & 31);
                    }
                    double e = (hi - lo) * Math.sqrt(n);
                    if (hi > lo && e > most) {
                        most = e;
                        at = i;
                        shift = s;
                    }
                }
            }
            if (at < 0) break;
            final int s = shift;
            List<Integer> b = new ArrayList<Integer>(boxes.remove(at));
            b.sort((x, y) -> Integer.compare(x >> s & 31, y >> s & 31));
            long n = 0, half = 0;
            for (int k : b) n += count[k];
            int cut = 0;
            while (cut < b.size() - 1 && half + count[b.get(cut)] <= n / 2) half += count[b.get(cut++)];
            cut = Math.max(1, cut);
            boxes.add(new ArrayList<Integer>(b.subList(0, cut)));
            boxes.add(new ArrayList<Integer>(b.subList(cut, b.size())));
        }
        byte[] r = new byte[256], g = new byte[256], b = new byte[256];
        for (int i = 0; i < boxes.size(); i++) {
            long n = 0, sr = 0, sg = 0, sb = 0;
            for (int k : boxes.get(i)) {
                n += count[k];
                sr += (long) count[k] * (k >> 10 & 31);
                sg += (long) count[k] * (k >> 5 & 31);
                sb += (long) count[k] * (k & 31);
            }
            if (n == 0) continue;
            r[i] = (byte) (sr * 8 / n + 4);
            g[i] = (byte) (sg * 8 / n + 4);
            b[i] = (byte) (sb * 8 / n + 4);
        }
        return new IndexColorModel(8, 256, r, g, b, CLEAR);
    }

    // ------------------------------------------------------------------ на сторінці

    private static final Map<String, MovingImage> OPEN = new LinkedHashMap<String, MovingImage>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, MovingImage> e) {
            return size() > 3;
        }
    };
    private static final Set<String> WAIT = new HashSet<String>();
    private static final Map<String, Long> FAILED = new HashMap<String, Long>();

    /** Анімація інтерфейсу або null, поки її немає; {@code who} перемалюється. Потік вікна. */
    static MovingImage of(final Hub.Item i, final Component who) {
        final String key = i.id + "-" + i.clip;
        MovingImage have = OPEN.get(key);
        if (have != null) return have;
        Long bad = FAILED.get(key);
        final Launcher l = BuildShare.launcher;
        if (l == null || !i.id.matches("[0-9a-f]{24}") || bad != null && System.currentTimeMillis() - bad < 30_000 || !WAIT.add(key)) return null;
        CommunityDock.background(() -> {
            File dir = new File(l.getBaseDir(), "cache/look-clips"), f = new File(dir, key + ".gif");
            MovingImage m = f.isFile() ? MovingImage.open(f) : null;
            if (m != null) return m;
            byte[] data = Hub.clip(i.id);
            if (!MovingImage.animated(data)) throw new IOException("GIF");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException(dir.getPath());
            Files.write(f.toPath(), data);
            File[] old = dir.listFiles((d, n) -> n.endsWith(".gif"));
            if (old != null && old.length > KEEP) { // наш кеш: найдавніші завантажаться знову
                Arrays.sort(old, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (int k = KEEP; k < old.length; k++) old[k].delete();
            }
            return MovingImage.open(f);
        }, m -> {
            WAIT.remove(key);
            if (m != null) OPEN.put(key, m);
            else FAILED.put(key, System.currentTimeMillis());
            who.repaint();
        }, ex -> {
            WAIT.remove(key);
            FAILED.put(key, System.currentTimeMillis());
        });
        return null;
    }
}
