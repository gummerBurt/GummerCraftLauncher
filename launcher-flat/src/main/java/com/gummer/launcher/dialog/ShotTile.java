/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.swing.NativeFileDialog;
import com.skcraft.launcher.Instance;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Місце під картинку: порожнє додає, зайняте прибирає чи замінює. До 22.12.2026 жило у формі публікації ({@link HubPublish}),
 * тепер те саме і на сторінці лоббі ({@link LobbyForm}).
 */
final class ShotTile extends JComponent {

    interface Host {
        /** Вікно, поверх якого відкривається Провідник. */
        Window window();

        /** Вікно лаунчера для «Знімка вікна». */
        Window launcher();

        /** Збірка, чиї скріншоти пропонувати, або null. */
        Instance build();

        /** Усі місця: кілька файлів одразу лягають у це і наступні вільні. */
        ShotTile[] tiles();

        /** Картинка, яка вже на сервері. */
        BufferedImage saved(int n, Component who);

        /** Помилка (null: прибрати). */
        void note(String text);
    }

    private final Host host;
    private final int n;
    private final String empty;
    BufferedImage image;
    /** Картинка вже на сервері (зміна наявного). */
    boolean was;
    /** Картинку підставлено автоматично (з теки збірки чи знімок інтерфейсу): інша збірка її замінить. */
    boolean auto;
    private boolean hover;

    ShotTile(Host host, int n, String empty) {
        this.host = host;
        this.n = n;
        this.empty = empty;
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText(tr("community.pub.shotTip"));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = isEnabled();
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (isEnabled() && contains(e.getPoint())) menu();
            }
        });
    }

    /** 22.12.2026: лише показує (знімок інтерфейсу робить лаунчер), на клік не відповідає. */
    ShotTile fixed() {
        setEnabled(false);
        setCursor(Cursor.getDefaultCursor());
        setToolTipText(null);
        return this;
    }

    void set(BufferedImage img) {
        if (img == null) return;
        image = HubPublish.fit(img);
        was = false;
        auto = false;
        repaint();
    }

    void auto(BufferedImage img) {
        set(img);
        auto = true;
    }

    void clear() {
        image = null;
        auto = false;
        repaint();
    }

    private void menu() {
        JPopupMenu m = DockUi.menu();
        DockUi.item(m, FunIcon.Kind.FOLDER, tr("community.pub.fromFile"), () -> files(null));
        final Instance in = host.build();
        final File dir = in == null ? null : new File(in.getContentDir(), "screenshots");
        if (dir != null && dir.isDirectory()) DockUi.item(m, FunIcon.Kind.BOX, tr("community.pub.fromBuild"), () -> files(dir));
        DockUi.item(m, FunIcon.Kind.COMPUTER, tr("community.pub.fromWindow"), () -> set(CommunityDock.windowShot(host.launcher())));
        if (image != null || was) {
            DockUi.separator(m);
            DockUi.item(m, FunIcon.Kind.TRASH, tr("community.pub.shotRemove"), () -> {
                image = null;
                was = false;
                auto = false;
                repaint();
            });
        }
        DockUi.showInside(m, this, 0, getHeight() + 2); // під плиткою, а не під мишею: другий клік закриває
    }

    /** Кілька файлів одразу лягають у це і наступні вільні місця. */
    private void files(File dir) {
        NativeFileDialog f = new NativeFileDialog(host.window()).title(tr("community.pub.pickTitle")).filter(tr("community.pub.pictures"), "png", "jpg", "jpeg");
        if (dir != null) f.folder(dir);
        final File[] got = f.openFiles();
        if (got == null || got.length == 0) return;
        final int max = host.tiles().length;
        CommunityDock.background(() -> {
            List<BufferedImage> out = new ArrayList<BufferedImage>();
            for (int i = 0; i < got.length && i < max; i++) {
                if (got[i].length() > 40L << 20) continue;
                BufferedImage img = LookPack.picture(Files.readAllBytes(got[i].toPath()));
                if (img != null && img.getWidth() >= 160 && img.getHeight() >= 90) out.add(HubPublish.fit(img));
            }
            return out;
        }, out -> {
            if (out.isEmpty()) {
                host.note(tr("community.err.pub_shot_bad"));
                return;
            }
            host.note(null);
            set(out.remove(0));
            for (ShotTile s : host.tiles()) if (s.image == null && !s.was && !out.isEmpty()) s.set(out.remove(0));
        }, ex -> host.note(CommunityDock.errorText(ex)));
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        LookTheme.Palette p = LookTheme.palette();
        int w = getWidth(), h = getHeight();
        BufferedImage img = image;
        if (img == null && was) img = host.saved(n, this);
        com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 14, hover ? p.surface3 : p.surface2, p.line);
        if (img != null) {
            if (isEnabled()) { // 30.12.2026: готова картинка, а не масштаб і закруглення на кожен кадр прокрутки
                com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.cover(img, w - 2, h - 2, 13, com.gummer.launcher.look.DevicePixels.scale(g)), 1, 1, w - 2, h - 2);
                g.dispose();
                return;
            }
            g.clip(new java.awt.geom.RoundRectangle2D.Double(1, 1, w - 2, h - 2, 13, 13));
            // лише показ: увесь знімок, без обрізаних боків
            double kw = w / (double) img.getWidth(), kh = h / (double) img.getHeight(), k = Math.min(kw, kh);
            int dw = (int) Math.ceil(img.getWidth() * k), dh = (int) Math.ceil(img.getHeight() * k);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
        } else {
            g.setColor(p.text2);
            boolean plus = "+".equals(empty);
            FunIcon.centerText(g, Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, plus ? 22f : 12.5f), empty, w / 2.0, h / 2.0);
        }
        g.dispose();
    }
}
