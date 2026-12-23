/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.look.DevicePixels;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** 22.12.2026: картинки сторінки лоббі: фон на всю ширину, скріни рядком під описом, затемнений фон картки в списку. */
final class LobbyPics {

    private LobbyPics() {
    }

    /** Номери скрінів без фону. */
    private static List<Integer> shots(Lobby.World w) {
        List<Integer> out = new ArrayList<Integer>();
        for (int n : w.shots) if (n > 0) out.add(n);
        return out;
    }

    static boolean any(Lobby.World w) {
        return !shots(w).isEmpty();
    }

    /** Вирізане під пропорції місця: фон заповнює все, без полів збоку. Одна вирізка на картинку, щоб {@link HubView.Round} впізнав її. */
    private static final java.util.Map<BufferedImage, BufferedImage> CUT = new java.util.WeakHashMap<BufferedImage, BufferedImage>();

    private static BufferedImage fill(BufferedImage im, int w, int h) {
        double k = Math.min(im.getWidth() / (double) w, im.getHeight() / (double) h);
        int cw = Math.max(1, Math.min(im.getWidth(), (int) Math.round(w * k))), ch = Math.max(1, Math.min(im.getHeight(), (int) Math.round(h * k)));
        BufferedImage had = CUT.get(im);
        if (had != null && had.getWidth() == cw && had.getHeight() == ch) return had;
        BufferedImage out = im.getSubimage((im.getWidth() - cw) / 2, (im.getHeight() - ch) / 2, cw, ch);
        CUT.put(im, out);
        return out;
    }

    /** Картка списку: фон лоббі, притемнений, щоб назва читалась. false: фону немає або ще вантажиться. */
    static boolean paintCard(Graphics2D g, Lobby.World w, Component c, int arc) {
        if (!w.has(0)) return false;
        BufferedImage im = HubView.Pics.get(w, 0, true, c);
        if (im == null) return false;
        int cw = c.getWidth(), ch = c.getHeight();
        DevicePixels.draw(g, HubView.Round.of(fill(im, cw, ch), cw, ch, arc, DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, cw, ch);
        g.setPaint(new GradientPaint(0, 0, new Color(12, 14, 20, 205), cw, 0, new Color(12, 14, 20, 175)));
        g.fillRoundRect(0, 0, cw, ch, arc, arc);
        return true;
    }

    private abstract static class Pic extends JComponent implements DockFlow.Tall {
        final Lobby.World w;

        Pic(Lobby.World w) {
            this.w = w;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    int n = SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint()) ? at(e.getX()) : -1;
                    if (n >= 0) view(n);
                }
            });
        }

        /** Номер картинки під мишею або -1. */
        abstract int at(int x);

        /** Усі картинки на весь екран, починаючи з {@code n}. */
        private void view(final int n) {
            final Launcher l = BuildShare.launcher;
            if (l == null) return;
            CommunityDock.background(() -> {
                File dir = new File(l.getTemporaryDir(), "hub-shots");
                dir.mkdirs();
                File[] fs = new File[w.shots.length];
                for (int i = 0; i < fs.length; i++) {
                    fs[i] = new File(dir, "lobby-" + w.id + "-" + w.shots[i] + ".jpg");
                    Files.write(fs[i].toPath(), Lobby.image(w.id, w.shots[i], false));
                }
                return fs;
            }, fs -> {
                int at = 0;
                for (int i = 0; i < w.shots.length; i++) if (w.shots[i] == n) at = i;
                ScreenshotViewer.show(SwingUtilities.getWindowAncestor(this), fs, at, i -> HubView.Pics.get(w, w.shots[i], true, this));
            }, CommunityDock::toastError);
        }
    }

    /** Фон сторінки. */
    static final class Cover extends Pic {
        Cover(Lobby.World w) {
            super(w);
        }

        @Override
        int at(int x) {
            return 0;
        }

        @Override
        public int heightFor(int width) {
            return Math.min(width * 7 / 16, 260);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            BufferedImage full = HubView.Pics.get(w, 0, false, this), im = full != null ? full : HubView.Pics.get(w, 0, true, this);
            DevicePixels.draw(g, HubView.Round.of(im == null ? null : fill(im, getWidth(), getHeight()), getWidth(), getHeight(), 18, DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, getWidth(), getHeight());
            g.dispose();
        }
    }

    /** Скріни рядком. */
    static final class Shots extends Pic {
        private static final int GAP = 6, MAX_W = 220;
        private final List<Integer> ns;

        Shots(Lobby.World w) {
            super(w);
            ns = shots(w);
        }

        private int cell(int width) {
            return Math.min(MAX_W, (width - GAP * (Lobby.PICS - 2)) / (Lobby.PICS - 1));
        }

        @Override
        int at(int x) {
            int k = x / (cell(getWidth()) + GAP);
            return k < ns.size() ? ns.get(k) : -1;
        }

        @Override
        public int heightFor(int width) {
            return cell(width) * 9 / 16;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int cw = cell(getWidth()), h = cw * 9 / 16;
            for (int k = 0; k < ns.size(); k++) {
                DevicePixels.draw(g, HubView.Round.of(HubView.Pics.get(w, ns.get(k), true, this), cw, h, 12, DevicePixels.scale(g), FunIcon.Kind.CAMERA), k * (cw + GAP), 0, cw, h);
            }
            g.dispose();
        }
    }
}
