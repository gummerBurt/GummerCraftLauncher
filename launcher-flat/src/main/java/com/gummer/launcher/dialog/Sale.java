/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.look.LookTheme;
import com.skcraft.launcher.util.SharedLocale;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (гаммер: «по 25% знижки на всю косметику в лаунчері (прям поперекреслюй старі ціни і напиши нові, і прям напиши
 * що різдвяні знижки ...), щоб в очі било»): вигляд знижки в «Крамничці», «Прикрасах», на «Головній» і на смузі розділів.
 * Чи є знижка, яка вона і до коли, каже лише сервер ({@link Cosmetics.Mine#onSale}); немає її, то ніде нічого не видно.
 */
final class Sale {

    static final Color RED = new Color(0xD92D2A), RED_HOVER = new Color(0xEE4540), GOLD = new Color(0xFFD23F);

    private Sale() {
    }

    static boolean on() {
        Cosmetics.Mine m = Cosmetics.mineNow();
        return m != null && m.onSale();
    }

    /** «-25%». */
    static String percent(Cosmetics.Mine m) {
        return tr("xmas.sale.off", m.off);
    }

    /** «27 грудня, 21:00» за часом гравця. */
    static String until(Cosmetics.Mine m) {
        return new SimpleDateFormat(tr("xmas.sale.date"), SharedLocale.getLocale()).format(new Date(m.offUntil * 1000));
    }

    /** Червона наліпка з відсотком; {@code x}, {@code y} лівий верхній кут. Повертає ширину. */
    static int tag(Graphics2D g, int x, int y, String s, float size) {
        Font f = Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, size);
        FontMetrics fm = g.getFontMetrics(f);
        int w = fm.stringWidth(s) + 9, h = Math.round(size * 1.5f);
        g.setColor(RED);
        g.fillRoundRect(x, y, w, h, 9, 9);
        g.setColor(Color.WHITE);
        g.setFont(f);
        g.drawString(s, x + 4.5f, y + (h + fm.getAscent() - fm.getDescent()) / 2f);
        return w;
    }

    /** Стара ціна закреслена, нова поруч, разом по центру {@code cx}; {@code y}: базова лінія. Не ширше за {@code room}: шрифт меншає. */
    static void prices(Graphics2D g, int full, String now, int cx, int y, int room, Font f, Color was, Color fg) {
        String old = String.valueOf(full);
        Font small = Fonts.derive(f, Font.PLAIN, f.getSize2D() - .5f);
        FontMetrics fs = g.getFontMetrics(small), fm = g.getFontMetrics(f);
        while (fs.stringWidth(old) + 5 + fm.stringWidth(now) > room && f.getSize2D() > 9f) {
            f = f.deriveFont(f.getSize2D() - .5f);
            small = small.deriveFont(small.getSize2D() - .5f);
            fs = g.getFontMetrics(small);
            fm = g.getFontMetrics(f);
        }
        int ow = fs.stringWidth(old), x = cx - (ow + 5 + fm.stringWidth(now)) / 2;
        old(g, old, x, y, small, was);
        g.setFont(f);
        g.setColor(fg);
        g.drawString(now, x + ow + 5, y);
    }

    /** Вузька плитка (плащі у «Скінах»): стара ціна рядком вище за нову. */
    static void stacked(Graphics2D g, int full, String now, int cx, int y, int step, Font f, Color was, Color fg) {
        String old = String.valueOf(full);
        Font small = Fonts.derive(f, Font.PLAIN, f.getSize2D() - .5f);
        old(g, old, cx - g.getFontMetrics(small).stringWidth(old) / 2, y - step, small, was);
        g.setFont(f);
        g.setColor(fg);
        g.drawString(now, cx - g.getFontMetrics(f).stringWidth(now) / 2, y);
    }

    private static void old(Graphics2D g, String old, int x, int y, Font small, Color was) {
        FontMetrics fs = g.getFontMetrics(small);
        int ow = fs.stringWidth(old);
        g.setFont(small);
        g.setColor(was);
        g.drawString(old, x, y);
        Stroke s = g.getStroke();
        g.setStroke(new BasicStroke(1.4f));
        g.draw(new java.awt.geom.Line2D.Double(x - 1.5, y - fs.getAscent() * .33, x + ow + 1.5, y - fs.getAscent() * .4));
        g.setStroke(s);
    }

    /** Закреслений напис. */
    static JLabel struck(String s, float size) {
        JLabel l = DockUi.plain(s, size, false, LookTheme.palette().text3);
        l.setFont(l.getFont().deriveFont(Collections.singletonMap(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON)));
        return l;
    }

    /** Ціна написом: без знижки як завжди, зі знижкою стара закреслена, нова червона і наліпка. */
    static JComponent price(Cosmetics.Mine m, int full, int price, String now, float size) {
        if (full <= price) return DockUi.plain(now, size, true, LookTheme.palette().accentText);
        JPanel p = new JPanel(new MigLayout("insets 0, gap 6 0", "[][][]", "[center]"));
        p.setOpaque(false);
        p.add(struck(String.valueOf(full), size));
        p.add(DockUi.plain(now, size + 1.5f, true, RED_HOVER));
        if (m.off > 0) {
            final String s = percent(m);
            final float ts = Math.max(11f, size - 2);
            JComponent t = new JComponent() {
                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = DockUi.smooth(g0);
                    tag(g, 0, (getHeight() - Math.round(ts * 1.5f)) / 2, s, ts);
                    g.dispose();
                }
            };
            t.setPreferredSize(new Dimension(t.getFontMetrics(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, ts)).stringWidth(s) + 11, Math.round(ts * 1.5f) + 1));
            p.add(t);
        }
        return p;
    }

    /** Святковий банер «Різдвяні знижки». {@code go}: куди веде клік, null: нікуди. */
    static final class Banner extends JComponent implements DockFlow.Tall {
        static final int H = 92;
        private final Cosmetics.Mine m;
        private final Runnable go;
        private boolean hover;

        Banner(Cosmetics.Mine m, Runnable go) {
            this.m = m;
            this.go = go;
            setPreferredSize(new Dimension(300, H));
            if (go == null) return;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) go.run();
                }
            });
        }

        @Override
        public int heightFor(int width) {
            return H;
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                };
                accessibleContext.setAccessibleName(tr("xmas.sale.title") + ". " + tr("xmas.sale.text", m.off, until(m)));
            }
            return accessibleContext;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            boolean still = LookTheme.LITE || XmasGift.plain(); // оздобу знято в налаштуваннях: банер стоїть і не блимає
            double t = still ? 0 : Alive.now() / 1000.0;
            Shape was = g.getClip();
            g.clip(new RoundRectangle2D.Double(0, 0, w, h, 20, 20));
            g.setPaint(new LinearGradientPaint(0, 0, w, h, new float[]{0f, .55f, 1f}, hover
                    ? new Color[]{new Color(0xEE3F3A), new Color(0xC92723), new Color(0x9A1719)} : new Color[]{new Color(0xDE3430), new Color(0xB81F1D), new Color(0x861214)}));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(255, 255, 255, 13)); // смужки, як на льодянику
            for (int x = -h; x < w; x += 44) {
                Path2D.Double p = new Path2D.Double();
                p.moveTo(x, h);
                p.lineTo(x + h, 0);
                p.lineTo(x + h + 20, 0);
                p.lineTo(x + 20, h);
                p.closePath();
                g.fill(p);
            }
            XmasArt.snow(g, w, h, still ? 0 : Math.min(34, w / 22), t, 19, .75);
            boolean pics = w >= 380, wide = w >= 620;
            int from = 18;
            if (pics) {
                XmasArt.glow(g, 48, 50, 62, new Color(0xFFE9B0), 90);
                XmasArt.tree(g, 14, h - 8 - XmasArt.TREE_H * 2.25, 2.25, t);
                from = 84;
            }
            int to = w - 16;
            if (wide) {
                XmasArt.snowman(g, w - 52, h - 7, 2.7, t);
                XmasArt.box(g, w - 116, h - 8, 2.5, 0, 0, 1);
                to = w - 152;
            }
            // сніг унизу
            for (int i = 0; i * 3 < w; i++) {
                int top = 3 * (int) Math.max(1, Math.round(2.4 + 1.1 * Math.sin(i / 13.0) + .7 * Math.sin(i / 4.7 + 2)));
                g.setColor(new Color(0xF4FAFF));
                g.fillRect(i * 3, h - top, 3, top);
            }
            // лампочки вгорі
            int n = Math.max(4, w / 19), blink = still ? 0 : (int) (t / .48);
            g.setColor(new Color(0x14512A));
            g.setStroke(new BasicStroke(2f));
            g.draw(new java.awt.geom.Line2D.Double(0, 1, w, 1));
            for (int i = 0; i < n; i++) XmasArt.bulb(g, (i + .5) * w / n, 1, 0, i, still || (i + blink) % 3 != 0);

            Font base = UIManager.getFont("Label.font");
            String off = percent(m);
            Font big = Fonts.derive(base, Font.BOLD, w < 380 ? 28f : 36f);
            FontMetrics fb = g.getFontMetrics(big);
            int ow = fb.stringWidth(off) + 20, oh = w < 380 ? 38 : 46, oy = 12 + (h - 18 - oh) / 2;
            g.setColor(new Color(0, 0, 0, 60));
            g.fillRoundRect(from, oy + 3, ow, oh, 14, 14);
            g.setColor(GOLD);
            g.fillRoundRect(from, oy, ow, oh, 14, 14);
            g.setColor(new Color(0x8E1416));
            g.setFont(big);
            g.drawString(off, from + 10, oy + (oh + fb.getAscent() - fb.getDescent()) / 2);
            int x = from + ow + 14, room = to - x;
            Font head = Fonts.derive(base, Font.BOLD, w < 380 ? 15f : 19f), body = Fonts.derive(base, Font.PLAIN, w < 380 ? 11.5f : 13f);
            FontMetrics fh = g.getFontMetrics(head), ft = g.getFontMetrics(body);
            while (fh.stringWidth(tr("xmas.sale.title")) > room && head.getSize2D() > 11) fh = g.getFontMetrics(head = head.deriveFont(head.getSize2D() - .5f));
            List<String> lines = wrap(tr("xmas.sale.text", m.off, until(m)), ft, room, 2);
            int all = fh.getHeight() + 1 + lines.size() * ft.getHeight(), y = 11 + (h - 18 - all) / 2 + fh.getAscent();
            g.setFont(head);
            g.setColor(new Color(0, 0, 0, 90));
            g.drawString(tr("xmas.sale.title"), x, y + 1);
            g.setColor(Color.WHITE);
            g.drawString(tr("xmas.sale.title"), x, y);
            g.setFont(body);
            g.setColor(new Color(0xFFE9E4));
            y += fh.getDescent() + 1 + ft.getAscent();
            for (String s : lines) {
                g.drawString(s, x, y);
                y += ft.getHeight();
            }
            g.setClip(was);
            if (!still) Alive.ask(this, 0, 0, w, h);
            g.dispose();
        }

        /** Рядки не ширші за {@code room}; останній обрізається. */
        static List<String> wrap(String s, FontMetrics fm, int room, int max) {
            List<String> out = new ArrayList<String>();
            StringBuilder b = new StringBuilder();
            for (String word : s.split(" ")) {
                if (b.length() > 0 && out.size() < max - 1 && fm.stringWidth(b + " " + word) > room) {
                    out.add(b.toString());
                    b.setLength(0);
                }
                if (b.length() > 0) b.append(' ');
                b.append(word);
            }
            out.add(HubView.cut(b.toString(), fm, room));
            return out;
        }
    }
}
