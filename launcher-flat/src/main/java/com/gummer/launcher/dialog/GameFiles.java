/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.ShotThumbs;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «чому мені не пропонує викласти в тему скріншот заскрінений в грі лаунчера?»): найсвіжіші скріншоти
 * і логи з усіх збірок лаунчера, щоб прикріпити їх без пошуку по теках.
 */
final class GameFiles {
    private GameFiles() {
    }

    static final class Log {
        final File file;
        final String build;

        Log(File file, String build) {
            this.file = file;
            this.build = build;
        }
    }

    private static List<Instance> builds() {
        List<Instance> out = new ArrayList<Instance>();
        Launcher l = BuildShare.launcher;
        if (l != null) for (int i = 0; i < l.getInstances().size(); i++) out.add(l.getInstances().get(i));
        return onDisk(out);
    }

    /** 29.12.2026: лише збірки, які є на диску. У каталозі понад тисяча версій, і в решти немає ні скріншотів, ні логів. */
    static List<Instance> onDisk(List<Instance> all) {
        List<Instance> out = new ArrayList<Instance>();
        for (Instance in : all) if (in.peekDir() != null && in.peekContentDir().isDirectory()) out.add(in);
        return out;
    }

    /** До {@code max} найновіших скріншотів з гри, нові першими. Читає диск. */
    static List<File> shots(int max) {
        List<File> all = new ArrayList<File>();
        for (Instance in : builds()) {
            File[] fs = new File(in.peekContentDir(), "screenshots").listFiles(f -> f.isFile() && f.length() > 0 && f.length() < 40L << 20
                    && f.getName().toLowerCase(Locale.ROOT).matches(".*[.](png|jpe?g)"));
            if (fs != null) for (File f : fs) all.add(f);
        }
        return newest(all, max);
    }

    /** Останній лог гри кожної збірки, яку запускали, до {@code max}, нові першими. Читає диск. */
    static List<Log> logs(int max) {
        java.util.Map<File, String> names = new java.util.HashMap<File, String>();
        for (Instance in : builds()) {
            File f = new File(in.peekContentDir(), "logs/latest.log");
            if (f.isFile() && f.length() > 0) names.put(f, in.getTitle());
        }
        List<Log> out = new ArrayList<Log>();
        for (File f : newest(new ArrayList<File>(names.keySet()), max)) out.add(new Log(f, names.get(f)));
        return out;
    }

    private static List<File> newest(List<File> all, int max) {
        final java.util.Map<File, Long> at = new java.util.HashMap<File, Long>(); // час раз на файл: посеред сортування він міг би змінитись
        for (File f : all) at.put(f, f.lastModified());
        all.sort((a, b) -> Long.compare(at.get(b), at.get(a)));
        return new ArrayList<File>(all.subList(0, Math.min(max, all.size())));
    }

    /** Рядок мініатюр останніх скріншотів; клік обирає. Поки скрінів немає, невидимий. */
    static final class Strip extends JPanel {
        private static final int N = 5, W = 82, H = 48;
        private final Consumer<File> pick;
        private final Runnable shown;
        private final java.util.Set<File> chosen = new java.util.HashSet<File>();

        /** {@code shown}: диск прочитано, мініатюри (якщо вони є) вже в рядку. */
        Strip(Consumer<File> pick, Runnable shown) {
            super(Mig.of("insets 0, gap 7 5, hidemode 3", "", ""));
            this.pick = pick;
            this.shown = shown;
            setOpaque(false);
            setVisible(false);
            CommunityDock.background(() -> shots(N), this::fill, ex -> fill(new ArrayList<File>()));
        }

        void choose(java.util.Collection<File> fs) {
            chosen.clear();
            chosen.addAll(fs);
            repaint();
        }

        private void fill(final List<File> files) {
            if (files.isEmpty()) {
                if (shown != null) shown.run();
                return;
            }
            add(DockUi.plain(tr("community.forum.recentShots"), 12f, false, LookTheme.palette().text2), "span, wrap");
            final List<Cell> cells = new ArrayList<Cell>();
            for (File f : files) {
                Cell c = new Cell(f);
                cells.add(c);
                add(c, "w " + W + "!, h " + H + "!");
            }
            setVisible(true);
            revalidate();
            if (shown != null) shown.run();
            Launcher l = BuildShare.launcher;
            final File cache = l == null ? null : ShotThumbs.dir(l.getBaseDir());
            if (cache == null) return;
            CommunityDock.background(() -> {
                for (final Cell c : cells) {
                    try {
                        final BufferedImage img = ShotThumbs.get(cache, c.file, 320);
                        SwingUtilities.invokeLater(() -> {
                            c.img = img;
                            c.repaint();
                        });
                    } catch (IOException | RuntimeException e) {
                        // битий файл: клітинка лишається порожньою
                    }
                }
                return null;
            }, r -> {
            }, ex -> {
            });
        }

        private final class Cell extends JComponent {
            private final File file;
            private BufferedImage img;
            private boolean hover;

            Cell(final File file) {
                this.file = file;
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setToolTipText(file.getName());
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseEntered(MouseEvent e) {
                        hover = true;
                        repaint();
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        hover = false;
                        repaint();
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint())) return;
                        pick.accept(file);
                    }
                });
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                LookTheme.Palette p = LookTheme.palette();
                int w = getWidth(), h = getHeight();
                boolean on = chosen.contains(file);
                com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 10, p.surface2, on ? p.accentText : hover ? p.text2 : p.line);
                if (img != null) {
                    int in = on ? 3 : 1;
                    g.clip(new RoundRectangle2D.Double(in, in, w - 2 * in, h - 2 * in, 9, 9));
                    double k = Math.max(w / (double) img.getWidth(), h / (double) img.getHeight());
                    int dw = (int) Math.ceil(img.getWidth() * k), dh = (int) Math.ceil(img.getHeight() * k);
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
                }
                g.dispose();
            }
        }
    }
}
