/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.List;

/**
 * 20.12.2026 (1.46.1): текст рядка списку збірок ({@code InstanceTableModel#getValueAt}: назва з онлайном, під нею
 * стан і «Зіграно»), намальований напряму, а не HTML-міткою Swing.
 *
 * <p>Мітка з HTML переносить те, що не влазить (лічильник онлайну падав на новий рядок), а зміна кольору тексту при
 * виборі збірки змушувала її збирати HTML заново: перший кадр без переносу, другий з ним (рядок мерехтів), і літери
 * лягали на 1-2 px інакше («Зіграно» їхало вліво). Тут переносу немає, а місце літер від кольору не залежить. Розмітку
 * пише лише модель: {@code <span style="font-size:N;color:#rrggbb">}, {@code <br />}, {@code &nbsp;}.
 */
public final class RowText {

    private static final class Run {
        final String text;
        final int size;
        /** null: колір рядка (у вибраного білий). */
        final Color color;

        Run(String text, int size, Color color) {
            this.text = text;
            this.size = size;
            this.color = color;
        }
    }

    private final List<List<Run>> lines = new ArrayList<List<Run>>();
    private final String plain;

    private RowText(String plain) {
        this.plain = plain;
    }

    /** Текст без розмітки (для екранних читачів). */
    public String plain() {
        return plain;
    }

    public static RowText parse(String html, int baseSize) {
        List<List<Run>> lines = new ArrayList<List<Run>>();
        List<Run> line = new ArrayList<Run>();
        lines.add(line);
        java.util.ArrayDeque<Object[]> stack = new java.util.ArrayDeque<Object[]>();
        Object[] now = {baseSize, null}; // розмір, колір
        StringBuilder plain = new StringBuilder();
        int i = 0, n = html.length();
        while (i < n) {
            if (html.charAt(i) == '<') {
                int end = html.indexOf('>', i);
                if (end < 0) break;
                String tag = html.substring(i + 1, end);
                i = end + 1;
                if (tag.startsWith("br")) {
                    lines.add(line = new ArrayList<Run>());
                    plain.append(' ');
                } else if (tag.startsWith("span")) {
                    stack.push(now);
                    now = new Object[]{now[0], now[1]};
                    String size = style(tag, "font-size:"), color = style(tag, "color:");
                    if (size != null) now[0] = Integer.parseInt(size);
                    if (color != null) now[1] = Color.decode(color);
                } else if (tag.equals("/span") && !stack.isEmpty()) {
                    now = stack.pop();
                }
                continue;
            }
            int next = html.indexOf('<', i);
            if (next < 0) next = n;
            String text = unescape(html.substring(i, next));
            i = next;
            line.add(new Run(text, (Integer) now[0], (Color) now[1]));
            plain.append(text);
        }
        RowText r = new RowText(plain.toString().replace((char) 0xA0, ' ').trim());
        r.lines.addAll(lines);
        return r;
    }

    private static String style(String tag, String key) {
        int a = tag.indexOf(key);
        if (a < 0) return null;
        int b = a += key.length();
        while (b < tag.length() && tag.charAt(b) != ';' && tag.charAt(b) != '"') b++;
        return tag.substring(a, b).trim();
    }

    /** SwingHelper.htmlEscape екранує «&» останнім, тому тут він розкривається першим. */
    private static String unescape(String s) {
        return s.indexOf('&') < 0 ? s : s.replace("&nbsp;", String.valueOf((char) 0xA0)).replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
    }

    /** Ширина найдовшого рядка в px вікна, за масштабом екрана. */
    public int width(Font base) {
        FontRenderContext frc = screenFrc();
        double max = 0;
        for (List<Run> line : lines) {
            double w = 0;
            for (Run r : line) w += fontOf(base, r.size).getStringBounds(r.text, frc).getWidth();
            max = Math.max(max, w);
        }
        return (int) Math.ceil(max);
    }

    private static FontRenderContext screenFrc() {
        AffineTransform tx = null;
        try {
            tx = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration().getDefaultTransform();
        } catch (java.awt.HeadlessException e) {
            // без екрана (тести): масштаб 100%
        }
        return new FontRenderContext(tx, RenderingHints.VALUE_TEXT_ANTIALIAS_ON, RenderingHints.VALUE_FRACTIONALMETRICS_DEFAULT);
    }

    /** Той самий шрифт, що брав HTML: родина і розмір через StyleContext (з підстановкою символів, яких у шрифті немає). */
    private static Font fontOf(Font base, int size) {
        return javax.swing.text.StyleContext.getDefaultStyleContext().getFont(base.getFamily(), base.getStyle(), size);
    }

    /** Рядки один під одним, разом по центру висоти {@code h}; {@code color} для тексту без свого кольору. */
    public void paint(Graphics2D g, Font base, Color color, int x, int y, int h) {
        int total = 0;
        for (List<Run> line : lines) total += heightOf(g, base, line, false);
        int top = y + (h - total) / 2;
        FontRenderContext frc = g.getFontRenderContext();
        for (List<Run> line : lines) {
            float px = x, baseline = top + heightOf(g, base, line, true);
            for (Run r : line) {
                Font f = fontOf(base, r.size);
                g.setFont(f);
                g.setColor(r.color != null ? r.color : color);
                g.drawString(r.text, px, baseline);
                px += (float) f.getStringBounds(r.text, frc).getWidth();
            }
            top += heightOf(g, base, line, false);
        }
    }

    private static int heightOf(Graphics2D g, Font base, List<Run> line, boolean ascent) {
        int h = 0;
        for (Run r : line) {
            FontMetrics fm = g.getFontMetrics(fontOf(base, r.size));
            h = Math.max(h, ascent ? fm.getAscent() : fm.getHeight());
        }
        return h;
    }
}
