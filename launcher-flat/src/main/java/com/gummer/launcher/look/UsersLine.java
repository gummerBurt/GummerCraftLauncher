/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.dialog.FunIcon;
import com.gummer.launcher.server.LauncherUsers;
import com.skcraft.launcher.Launcher;
import com.gummer.launcher.i18n.Lang;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 06.12.2026: картка «Користувачів: N» (гаммер, ідея Боді #4) у Класиці і Бібліотеці (у Liquid Glass плашка
 * {@code dialog.UsersChip} під прапорцями).
 * Гаммер: «треба якось гарно оформити, а не просто черговий рядок під кодом на гіті». Тому картка: темна напівпрозора
 * плашка з тонкою рамкою, ліворуч кольорова іконка «друзі» ({@link FunIcon.Kind#FRIENDS}) у зеленому колі, праворуч
 * підпис дослівно з lang і число зеленим. 14.12.2026 (гаммер: «зроби не таким високим»): в один рядок, а якщо не
 * влазить (великий шрифт, інша мова), підпис переноситься по словах і число стає окремим рядком, як раніше.
 * Числа немає ({@link LauncherUsers#get()} = -1): картка схована і місця не займає.
 */
public final class UsersLine extends JComponent {

    private static final int PAD = 10, PAD_Y = 6, ICON = 24, GAP = 10, ARC = 12;
    private static final Color GREEN = new Color(0x7FD36A);

    private final Runnable onChange = new Runnable() {
        @Override
        public void run() {
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    refresh();
                }
            });
        }
    };
    private final int baseWidth;
    private final Launcher launcher;
    private final Color textColor;
    private double zoom = 1;
    private Font small;
    private Font big;
    private String caption = "";
    private String number = "";

    /**
     * @param launcher  лаунчер (тека даних і адреса файлу з числом)
     * @param width     бажана ширина при масштабі 1 (реальна береться з розкладки)
     * @param textColor колір підпису
     */
    public UsersLine(Launcher launcher, int width, Color textColor) {
        this.baseWidth = width;
        this.launcher = launcher;
        this.textColor = textColor;
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        setFonts();
        Fireworks.egg(this); // 16.12.2026: пасхалка
        LauncherUsers.start(launcher.getBaseDir(), launcher.getProperties().getProperty("launcherUsersUrl", ""));
        refresh();
    }

    /** Масштаб вигляду Liquid Glass (Ctrl+колесо). */
    public void setZoom(double z) {
        zoom = z;
        setFonts();
        revalidate();
        repaint();
    }

    private int px(int v) {
        return (int) Math.round(v * zoom);
    }

    private void setFonts() {
        Font f = UIManager.getFont("Label.font");
        if (f == null) f = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        small = Fonts.derive(f, Font.PLAIN, (float) (12.5 * zoom));
        big = Fonts.derive(f, Font.BOLD, (float) (17 * zoom));
    }

    private NumberFormat numberFormat() {
        try {
            String id = Lang.getFromName(launcher.getConfig().getLang()).getId();     // uk_ua, en_us
            String[] p = id.split("_");
            return NumberFormat.getIntegerInstance(new java.util.Locale(p[0], p.length > 1 ? p[1].toUpperCase(java.util.Locale.ROOT) : ""));
        } catch (Exception e) {
            return NumberFormat.getIntegerInstance();
        }
    }

    private void refresh() {
        int n = LauncherUsers.get();
        caption = "";
        number = "";
        if (n > 0) {
            // число в форматі мови лаунчера (3 881 / 3,881), а не системи: англійська на українській Windows давала «3 881»
            String num = numberFormat().format(n);
            String text = tr("launcher.usersSince", num);
            int at = text.lastIndexOf(num);
            if (at >= 0) {
                // підпис дослівно, а число окремим великим рядком (те, що після числа, лишається в підписі)
                caption = (text.substring(0, at) + text.substring(at + num.length())).trim();
                number = num;
            } else {
                caption = text;
            }
        }
        boolean show = n > 0;
        if (show != isVisible()) setVisible(show);
        setToolTipText(null); // 06.12.2026: текст короткий і видно весь, підказка не потрібна
        revalidate();
        repaint();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        LauncherUsers.addListener(onChange);
        refresh();
    }

    @Override
    public void removeNotify() {
        LauncherUsers.removeListener(onChange);
        super.removeNotify();
    }

    private List<String> lines(int w) {
        List<String> out = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String word : caption.split(" ")) {
            if (word.isEmpty()) continue;
            String next = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && TextFit.widest(small, next) > w) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(next);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        // останнє слово не лишається саме на рядку («року:»): з ним переходить і попереднє, якщо влазить
        int n = out.size();
        if (n >= 2 && out.get(n - 1).indexOf(' ') < 0 && out.get(n - 2).indexOf(' ') > 0) {
            String prev = out.get(n - 2);
            int cut = prev.lastIndexOf(' ');
            String moved = prev.substring(cut + 1) + " " + out.get(n - 1);
            if (TextFit.widest(small, moved) <= w) {
                out.set(n - 2, prev.substring(0, cut));
                out.set(n - 1, moved);
            }
        }
        return out;
    }

    private int outerWidth() {
        return (getWidth() > 0 ? getWidth() : px(baseWidth)) - getInsets().left - getInsets().right;
    }

    private int textWidth() {
        return Math.max(40, outerWidth() - px(PAD) * 2 - px(ICON) - px(GAP));
    }

    /** Підпис і число поміщаються поруч. */
    private boolean oneRow() {
        return !number.isEmpty() && TextFit.widest(small, caption) + px(6) + TextFit.widest(big, number) <= textWidth();
    }

    private int contentHeight() {
        if (oneRow()) return Math.max(px(ICON), getFontMetrics(big).getHeight()) + px(PAD_Y) * 2 + getInsets().top + getInsets().bottom;
        int textH = lines(textWidth()).size() * getFontMetrics(small).getHeight()
                + (number.isEmpty() ? 0 : getFontMetrics(big).getAscent() + px(2));
        return Math.max(px(ICON), textH) + px(PAD_Y) * 2 + getInsets().top + getInsets().bottom;
    }

    @Override
    public Dimension getPreferredSize() {
        if (!isVisible()) return new Dimension(0, 0);
        return new Dimension(px(baseWidth) + getInsets().left + getInsets().right, contentHeight());
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, getPreferredSize().height);
    }

    @Override
    public Dimension getMaximumSize() {
        // 16.12.2026 (гаммер: «коли збільшуєш/зменшуєш в класиці бокове меню, контент ... не центрується»): картка
        // на всю ширину місця, а вміст по центру картки
        return new Dimension(Short.MAX_VALUE, getPreferredSize().height);
    }

    /** Ширина іконки з текстом (для центрування в картці). */
    private int contentWidth(FontMetrics sm, FontMetrics bm) {
        int text;
        if (oneRow()) {
            text = sm.stringWidth(caption) + px(6) + bm.stringWidth(number);
        } else {
            text = number.isEmpty() ? 0 : bm.stringWidth(number);
            for (String l : lines(textWidth())) text = Math.max(text, sm.stringWidth(l));
        }
        return px(ICON) + px(GAP) + text;
    }

    // Як LookUi.body: на першій розкладці ширина інша, ніж та, під яку рахувалась висота; одна повторна розкладка
    private int laidW = -1;
    private int fixes;

    @Override
    public void setBounds(int x, int y, int w, int h) {
        super.setBounds(x, y, w, h);
        if (w > 0 && w != laidW && fixes < 6) {
            laidW = w;
            if (getPreferredSize().height != h) {
                fixes++;
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        revalidate();
                    }
                });
            }
        }
    }

    @Override
    protected void paintComponent(Graphics g0) {
        if (caption.isEmpty() && number.isEmpty()) return;
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            // рамка компонента (відступ) лишається порожньою: картка всередині
            g.translate(getInsets().left, getInsets().top);
            int w = getWidth() - getInsets().left - getInsets().right, h = getHeight() - getInsets().top - getInsets().bottom;
            // плашка: темне скло з ледь зеленим відтінком згори, тонка світла рамка
            Edge.pill(g, 0, 0, w, h, px(ARC), new GradientPaint(0, 0, new Color(24, 40, 28, 205), 0, h, new Color(10, 14, 18, 215)),
                    new Color(255, 255, 255, 38));
            // іконка в колі; іконка з текстом по центру картки
            int ix = Math.max(px(PAD), (w - contentWidth(g.getFontMetrics(small), g.getFontMetrics(big))) / 2), iy = (h - px(ICON)) / 2;
            Edge.pill(g, ix, iy, px(ICON), px(ICON), px(ICON), new Color(0x7F, 0xD3, 0x6A, 46), new Color(0x7F, 0xD3, 0x6A, 110));
            int inner = px(ICON) - px(8);
            new FunIcon(FunIcon.Kind.FRIENDS, inner).paintIcon(this, g, ix + px(4), iy + px(4));
            // текст
            TextAA.apply(g);
            FontMetrics sm = g.getFontMetrics(small), bm = g.getFontMetrics(big);
            if (oneRow()) {
                int x = ix + px(ICON) + px(GAP), base = (h - bm.getHeight()) / 2 + bm.getAscent();
                g.setFont(small);
                g.setColor(textColor);
                g.drawString(caption, x, base);
                g.setFont(big);
                g.setColor(GREEN);
                g.drawString(number, x + sm.stringWidth(caption) + px(6), base);
                return;
            }
            List<String> ls = lines(textWidth());
            int textH = ls.size() * sm.getHeight() + (number.isEmpty() ? 0 : bm.getAscent() + px(2));
            int tx = ix + px(ICON) + px(GAP);
            int y = (h - textH) / 2 + sm.getAscent();
            g.setFont(small);
            g.setColor(textColor);
            for (String l : ls) {
                g.drawString(l, tx, y);
                y += sm.getHeight();
            }
            if (!number.isEmpty()) {
                g.setFont(big);
                int by = y - sm.getAscent() + px(2) + bm.getAscent();
                g.setColor(new Color(0, 0, 0, 120));
                g.drawString(number, tx + 1, by + 1);
                g.setColor(GREEN);
                g.drawString(number, tx, by);
            }
        } finally {
            g.dispose();
        }
    }
}
