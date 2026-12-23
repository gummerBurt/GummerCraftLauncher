/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.ui3;

import javax.swing.*;
import java.awt.*;

/**
 * Редизайн 3: другорядна кнопка з іконкою і підписом (або лише іконкою, тоді підпис у підказці).
 * Справжня JButton: клавіатура (Tab, пробіл), фокус, підказки і слухачі як у звичайної кнопки.
 * Стани: звичайна, наведення, натиснута, фокус (зелена рамка), вимкнена (напівпрозора), позначка (червона крапка).
 */
public class Btn extends JButton implements com.gummer.launcher.swing.UiFace {

    public enum Style {
        /** Прозора на фоні сцени чи панелі, підсвічується при наведенні: навігація вгорі. */
        GHOST,
        /** Заповнена поверхня: кнопки в рейці. */
        TONAL,
        /** Зелений контур: помітна, але не головна дія. */
        OUTLINE,
        /** Суцільний зелений (як «Грати»): лише якщо дія справді головна. */
        ACCENT,
        /**
         * 24.11.2026 (власник: «кнопка "Налаштування збірки" загалом найважливіша, її потрібно якось виділити»): темна
         * поверхня з зеленим відтінком і зеленою рамкою, значок світло-зелений. Помітна одразу, але не сперечається з
         * суцільно зеленою «Грати».
         */
        HIGHLIGHT
    }

    private final Style style;
    private Glyph glyph;
    private int badge;
    /** Постійне місце під значок справа (кнопка «Підтримка»): значок не налазить на текст і ширина не стрибає. */
    private int badgeSpace;
    private int height = 36;
    private boolean onScene;
    /** 14.12.2026: лише значок (текст у підказці), коли панель запуску вузька. */
    private boolean compact;
    /** 14.12.2026: підпис дрібно під значком (як слоти Liquid Glass), проміжний крок перед compact. */
    private boolean stacked;
    /** 14.12.2026: свій колір значка («Помічник», «Моди»), null: звичайний. */
    private Color glyphColor;

    /** 16.12.2026 ~19:00: вигляд з редактора інтерфейсу (своя іконка, без підпису, без рамки). */
    private java.awt.image.BufferedImage faceIcon;
    private boolean faceText = true, faceFrame = true, faceBack = true;
    private Face face = Face.PLAIN;
    /** Де намальовано підпис востаннє (для ручки підпису в редакторі). */
    private Rectangle labelAt;

    @Override
    public void setFace(Face f) {
        if (f == null) f = Face.PLAIN;
        if (f.same(face)) return;
        boolean sized = f.text != faceText || (f.icon == null) != (faceIcon == null); // своя іконка поруч з підписом ширша за гліф
        face = f;
        faceIcon = f.icon;
        faceText = f.text;
        faceFrame = f.frame;
        faceBack = f.back;
        if (sized) revalidate(); // без підпису кнопка вужча
        repaint();
    }

    @Override
    public Rectangle faceLabel() {
        return labelAt == null ? null : new Rectangle(labelAt);
    }

    public Btn(String text, Glyph glyph, Style style) {
        super(text);
        this.glyph = glyph;
        this.style = style;
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setFont(Ui.font(Font.BOLD, 13f));
        setForeground(Ui.TEXT);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    /** Кнопка над картинкою сцени: під текстом легка тінь, щоб читався на світлому фоні. */
    public Btn onScene() {
        onScene = true;
        return this;
    }

    /**
     * 22.11.2026: підпис з кількох слів у два рядки (розрив на першому пробілі), щоб довга назва («Налаштування
     * збірки») не забирала ширину в сусідів. Кнопка має бути заввишки під два рядки (44).
     */
    public Btn twoLines() {
        twoLines = true;
        revalidate();
        return this;
    }

    private boolean twoLines;

    private String[] lines() {
        String t = getText();
        int sp = twoLines && t != null ? t.indexOf(' ') : -1;
        return sp > 0 ? new String[]{t.substring(0, sp), t.substring(sp + 1)} : new String[]{t};
    }

    private int textWidth(Font f) {
        int tw = 0;
        for (String l : lines()) tw = Math.max(tw, com.gummer.launcher.look.TextFit.widest(f, l));
        return tw;
    }

    public Btn height(int h) {
        height = h;
        return this;
    }

    public void setBadge(boolean badge) {
        setBadge(badge ? 1 : 0);
    }

    /** 16.11.2026: зарезервувати місце під значок непрочитаних (для кнопки «Підтримка»). */
    public Btn reserveBadge() {
        badgeSpace = 12;
        revalidate();
        return this;
    }

    /** 16.11.2026: число непрочитаних відповідей підтримки (0: значка немає). Ширина кнопки від нього не залежить. */
    public void setBadge(int count) {
        if (badge != count) {
            badge = count;
            repaint();
        }
    }

    public void setGlyph(Glyph glyph) {
        this.glyph = glyph;
        repaint();
    }

    /** 14.12.2026: стиснути до значка або повернути текст; підказка кнопки не міняється. */
    public void setCompact(boolean on) {
        if (compact == on || glyph == null) return;
        compact = on;
        setToolTipText(on ? getText() : null);
        revalidate();
        repaint();
    }

    public boolean isCompact() {
        return compact;
    }

    public void setStacked(boolean on) {
        if (stacked == on || glyph == null) return;
        stacked = on;
        revalidate();
        repaint();
    }

    private Font smallFont() {
        return getFont().deriveFont(11f);
    }

    public Btn glyphColor(Color c) {
        glyphColor = c;
        return this;
    }

    private Color glyphPaint(Color fg) {
        return glyphColor != null ? glyphColor : style == Style.HIGHLIGHT ? Ui.ACCENT_TEXT : fg;
    }

    private boolean iconOnly() {
        return compact || !faceText || getText() == null || getText().isEmpty();
    }

    @Override
    public Dimension getPreferredSize() {
        if (isPreferredSizeSet()) return super.getPreferredSize();
        if (iconOnly()) return new Dimension(height, height);
        if (stacked) return new Dimension(com.gummer.launcher.look.TextFit.widest(smallFont(), getText()) + Ui.S2 * 2, height);
        FontMetrics fm = getFontMetrics(getFont());
        int iconW = faceIcon != null ? Math.max(18, height - 8) + Ui.S2 : glyph != null ? 18 + Ui.S2 : 0; // 16.12.2026: своя іконка не обрізає підпис
        int w = Ui.S3 + iconW + textWidth(fm.getFont()) + Ui.S3 + badgeSpace; // 22.11.2026: з запасом на масштаб Windows
        return new Dimension(w, height);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = Ui.smooth(g);
        try {
            ButtonModel m = getModel();
            boolean enabled = isEnabled();
            boolean hover = enabled && m.isRollover();
            boolean pressed = enabled && m.isArmed() && m.isPressed();
            if (!enabled) g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.4f));
            double z = com.gummer.launcher.swing.UiFace.zoom(this);
            int w = (int) Math.round(getWidth() / z), h = (int) Math.round(getHeight() / z), arc = Ui.RADIUS;
            if (z != 1.0) g2.scale(z, z);
            if (SLOT.equals(getClientProperty(KIND))) { // 22.12.2026: інтерфейс з Liquid Glass, картинка над підписом
                labelAt = com.gummer.launcher.dialog.HotbarSlot.paintSlot(g2, w, h, getFont(), face, String.join(" ", lines()),
                        glyph == null ? null : (q, x, y, s) -> glyph.paint(q, x, y, s, glyphPaint(Ui.TEXT)), hover, pressed);
                labelAt = com.gummer.launcher.swing.UiFace.scaled(labelAt, z);
                com.gummer.launcher.dialog.SupportUnread.paint(g2, badge, w - 7, 7, Ui.BG);
                if (isFocusOwner()) Ui.focusRing(g2, w, h, arc);
                return;
            }

            Color fill = null;
            Color stroke = null;
            Color fg = Ui.TEXT;
            switch (style) {
                case GHOST:
                    fill = pressed ? Ui.alpha(Color.WHITE, 46) : hover ? Ui.alpha(Color.WHITE, 28) : null;
                    break;
                case TONAL:
                    fill = pressed ? Ui.SURFACE_3.darker() : hover ? Ui.SURFACE_3 : Ui.SURFACE_2;
                    break;
                case OUTLINE:
                    fill = pressed ? Ui.alpha(Ui.ACCENT_HOVER, 70) : hover ? Ui.alpha(Ui.ACCENT_HOVER, 40) : null;
                    stroke = Ui.ACCENT_HOVER;
                    break;
                case ACCENT:
                    fill = pressed ? Ui.ACCENT_PRESSED : hover ? Ui.ACCENT_HOVER : Ui.ACCENT;
                    break;
                case HIGHLIGHT:
                    fill = mix(Ui.SURFACE_2, Ui.ACCENT, pressed ? 0.42f : hover ? 0.32f : 0.2f);
                    stroke = Ui.ACCENT_HOVER;
                    break;
                default:
                    break;
            }
            // над картинкою сцени: темна підкладка, щоб текст читався на світлому фоні
            if (onScene && fill == null) fill = Ui.alpha(Color.BLACK, 110);
            // 16.12.2026 ~19:30 (редактор інтерфейсу): фон (заливка) і рамка окремо. Кнопка без своєї рамки, якій
            // прибрали фон, а рамку лишили, отримує тонку світлу рамку: інакше від неї не лишилось би нічого
            if (!faceBack) {
                if (faceFrame && stroke == null) stroke = Ui.alpha(Color.WHITE, hover ? 150 : 90);
                fill = null;
            }
            if (!faceFrame) stroke = null;
            int ldx = face.dx(w), ldy = face.dy(h);
            fill = face.back(fill); // 20.12.2026: прозорість фону кнопки з редактора
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, w, h, arc, arc);
            }
            if (stroke != null) {
                com.gummer.launcher.look.Edge.pill(g2, 0, 0, w, h, arc, null, stroke, 1.5);
            }
            if (faceFrame) paintExtra(g2, w, h);

            int dy = pressed ? 1 : 0;
            FontMetrics fm = g2.getFontMetrics(getFont());
            if (faceIcon != null && iconOnly()) {
                // своя іконка гравця на всю кнопку (без рамки і фону до самого краю)
                int pad = faceFrame || faceBack ? 4 : 0;
                com.gummer.launcher.swing.UiFace.paintIcon(g2, faceIcon, pad, pad, w - 2 * pad, h - 2 * pad, hover, pressed);
            } else if (faceIcon != null && !stacked) {
                // своя іконка ліворуч, підпис праворуч від неї
                int s = h - 8;
                String[] ls = lines();
                int lw = 0;
                for (String l : ls) lw = Math.max(lw, fm.stringWidth(l));
                int x = Math.max(Ui.S2, (w - badgeSpace - s - Ui.S2 - lw) / 2);
                com.gummer.launcher.swing.UiFace.paintIcon(g2, faceIcon, x, 4, s, s, hover, pressed);
                x += s + Ui.S2;
                g2.setFont(getFont());
                int lineH = fm.getHeight() - 2;
                int ty = (h - lineH * ls.length) / 2 + fm.getAscent() - 1 + dy;
                g2.setColor(fg);
                for (int i = 0; i < ls.length; i++) label(g2, fm, Ui.fit(ls[i], fm, w - x - Ui.S2 - badgeSpace), x + ldx, ty + i * lineH + ldy);
            } else if (iconOnly()) {
                if (glyph != null) glyph.paint(g2, (w - 18) / 2, (h - 18) / 2 + dy, 18, glyphPaint(fg));
            } else if (stacked) {
                FontMetrics sm = g2.getFontMetrics(smallFont());
                int top = (h - 17 - 1 - sm.getHeight()) / 2 + 1 + dy;
                if (faceIcon != null) {
                    // 16.12.2026 ~19:30: своя іконка над підписом, на все місце над ним
                    int pad = faceFrame || faceBack ? 3 : 0;
                    com.gummer.launcher.swing.UiFace.paintIcon(g2, faceIcon, pad, pad, w - 2 * pad, top + 17 - pad, hover, pressed);
                } else {
                    glyph.paint(g2, (w - 17) / 2, top, 17, glyphPaint(fg));
                }
                g2.setFont(smallFont());
                g2.setColor(fg);
                label(g2, sm, getText(), (w - sm.stringWidth(getText())) / 2 + ldx, top + 17 + 1 + sm.getAscent() + ldy);
            } else {
                int x = Ui.S3;
                String[] ls = lines();
                int lw = 0;
                for (String l : ls) lw = Math.max(lw, fm.stringWidth(l));
                int contentW = (glyph != null ? 18 + Ui.S2 : 0) + lw;
                if (getHorizontalAlignment() == CENTER || w > getPreferredSize().width + Ui.S2) x = (w - badgeSpace - contentW) / 2;
                if (glyph != null) {
                    glyph.paint(g2, x, (h - 18) / 2 + dy, 18, glyphPaint(fg));
                    x += 18 + Ui.S2;
                }
                g2.setFont(getFont());
                int lineH = fm.getHeight() - 2;
                int ty = (h - lineH * ls.length) / 2 + fm.getAscent() - 1 + dy;
                g2.setColor(fg);
                for (int i = 0; i < ls.length; i++) {
                    label(g2, fm, Ui.fit(ls[i], fm, w - x - Ui.S2 - badgeSpace), x + ldx, ty + i * lineH + ldy);
                }
            }
            labelAt = com.gummer.launcher.swing.UiFace.scaled(labels.paint(g2, face, w), z); // 16.12.2026 ~19:35: свій розмір підпису
            // нові відповіді підтримки: червоний значок з числом у правому верхньому куті
            com.gummer.launcher.dialog.SupportUnread.paint(g2, badge, w - 2, 2, Ui.BG);
            if (isFocusOwner()) Ui.focusRing(g2, w, h, arc);
            com.gummer.launcher.dialog.CoachMark.paintRing(g2, this, arc);
        } finally {
            g2.dispose();
        }
    }

    /** Рядок підпису в (x, baseline); запам'ятовує, де підпис, для ручки редактора інтерфейсу. */
    private void label(Graphics2D g2, FontMetrics fm, String text, int x, int baseline) {
        labels.add(g2, text, x, baseline, true); // малюються разом у кінці (свій розмір підпису)
    }

    private final com.gummer.launcher.swing.UiFace.Labels labels = new com.gummer.launcher.swing.UiFace.Labels();

    /** Колір між a і b (t = 0 a, t = 1 b). */
    private static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** Для підкласів: малювання між фоном і вмістом. */
    protected void paintExtra(Graphics2D g2, int w, int h) {
    }
}
