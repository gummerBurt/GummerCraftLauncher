/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Набір наліпок ГаммерКрафту»): 16 наліпок з ресурсів лаунчера у чаті, особистих і паті. Набір
 * закритий: у повідомленні лише номер ({@code [gcst:5]}), своїх картинок так не надіслати.
 */
final class Stickers {
    /** Розмір у розмові та в наборі, логічні px. */
    static final int SIZE = 132, SMALL = 74;
    private static final BufferedImage[] IMG = new BufferedImage[Community.STICKERS + 1];

    private Stickers() {
    }

    static boolean has(int n) {
        return n >= 1 && n <= Community.STICKERS;
    }

    static boolean has(String n) {
        return n.matches("[1-9]|1[0-9]") && has(Integer.parseInt(n));
    }

    private static synchronized BufferedImage image(int n) {
        if (!has(n)) return null;
        if (IMG[n] == null) {
            try (InputStream in = Community.class.getResourceAsStream("/com/gummer/launcher/stickers/" + n + ".png")) {
                IMG[n] = in == null ? null : javax.imageio.ImageIO.read(in);
            } catch (java.io.IOException e) {
                IMG[n] = null;
            }
        }
        return IMG[n];
    }

    static Icon icon(final int n, final int size) {
        final BufferedImage im = image(n);
        return new Icon() {
            private BufferedImage made;

            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                if (im == null) return;
                Graphics2D g = (Graphics2D) g0.create();
                int px = Math.max(1, (int) Math.round(size * Math.max(1, g.getTransform().getScaleX())));
                if (made == null || made.getWidth() != px) {
                    made = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D m = made.createGraphics();
                    m.drawImage(im.getScaledInstance(px, px, Image.SCALE_SMOOTH), 0, 0, null);
                    m.dispose();
                }
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(made, x, y, size, size, null);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /** Наліпка в розмові. */
    static JComponent view(int n) {
        JLabel l = new JLabel(icon(n, SIZE));
        l.setHorizontalAlignment(SwingConstants.LEFT);
        return l;
    }

    static String tag(int n) {
        return "[gcst:" + n + "]";
    }

    /** Кнопка біля поля вводу: набір, клік одразу надсилає ({@code send} отримує позначку). */
    static JButton button(final Consumer<String> send) {
        final JButton b = CommunityDock.flat(new JButton(new FunIcon(FunIcon.Kind.STICKER, 20)));
        b.setToolTipText(tr("community.sticker.pick"));
        b.setMargin(new Insets(0, 2, 0, 2));
        b.setFocusable(false); // як смайлик поряд: поле не втрачає фокус
        Emoji.toggleable(b);
        b.addActionListener(e -> {
            if (Emoji.skipToggle(b) || !CommunityDock.needLogin()) return;
            final JPopupMenu menu = DockUi.menu();
            Emoji.watch(b, menu);
            JPanel grid = new JPanel(new GridLayout(0, 4, 2, 2));
            grid.setOpaque(false);
            grid.setBorder(new EmptyBorder(6, 8, 6, 8));
            for (int i = 1; i <= Community.STICKERS; i++) {
                final int n = i;
                JButton one = new JButton(icon(n, SMALL)) {
                    @Override
                    protected void paintComponent(Graphics g0) {
                        if (getModel().isRollover()) {
                            Graphics2D g = DockUi.smooth(g0);
                            g.setColor(LookTheme.palette().surface3);
                            g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                            g.dispose();
                        }
                        getIcon().paintIcon(this, g0, (getWidth() - SMALL) / 2, (getHeight() - SMALL) / 2);
                    }
                };
                one.setContentAreaFilled(false);
                one.setBorderPainted(false);
                one.setFocusPainted(false);
                one.setOpaque(false);
                one.setFocusable(false);
                one.setPreferredSize(new Dimension(SMALL + 6, SMALL + 6));
                one.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                one.getAccessibleContext().setAccessibleName(tr("community.sticker.one", n));
                one.addActionListener(ev -> {
                    menu.setVisible(false);
                    send.accept(tag(n));
                });
                grid.add(one);
            }
            menu.add(grid);
            Dimension d = menu.getPreferredSize();
            DockUi.showInside(menu, b, b.getWidth() - d.width, -d.height - 4);
        });
        return b;
    }
}
