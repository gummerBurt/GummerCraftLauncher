/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.ui2;

import javax.swing.*;
import java.awt.*;

/**
 * Редизайн 2: головна кнопка вікна. Єдина суцільно зелена річ на екрані. Підпис каже, що саме станеться
 * («Грати», «Встановити», «Оновити»), а дрібний рядок під ним, з чим (версія). Нижній темний край на 4 px робить її
 * «блоком», що натискається: при натисканні кнопка осідає на 2 px. Вимкнена (нічого не вибрано): сіра.
 */
public class PlayButton extends JButton implements com.gummer.launcher.swing.UiFace {

    private String caption;

    /** 16.12.2026 ~19:00: вигляд з редактора інтерфейсу (своя іконка, без підпису, без рамки). */
    private Face face = Face.PLAIN;
    /** Де намальовано підпис востаннє (для ручки підпису в редакторі). */
    private java.awt.Rectangle labelAt;

    @Override
    public void setFace(Face f) {
        if (f == null) f = Face.PLAIN;
        if (f.same(face)) return;
        face = f;
        repaint();
    }

    @Override
    public java.awt.Rectangle faceLabel() {
        return labelAt == null ? null : new java.awt.Rectangle(labelAt);
    }

    public PlayButton() {
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Ui.font(Font.BOLD, 22f));
    }

    public void setLabel(String label, String caption) {
        setText(label);
        this.caption = caption;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(232, 68);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = Ui.smooth(g);
        try {
            ButtonModel m = getModel();
            boolean enabled = isEnabled();
            boolean hover = enabled && m.isRollover();
            boolean pressed = enabled && m.isArmed() && m.isPressed();
            int w = getWidth(), h = getHeight(), arc = Ui.RADIUS;
            int edge = pressed ? 2 : 4;
            int top = pressed ? 2 : 0;

            Color face = !enabled ? Ui.SURFACE_3 : pressed ? Ui.ACCENT_PRESSED : hover ? Ui.ACCENT_HOVER : Ui.ACCENT;
            Color bottom = !enabled ? Ui.SURFACE_2 : Ui.ACCENT_EDGE;
            java.awt.image.BufferedImage faceIcon = this.face.icon;
            boolean faceFrame = this.face.frame, faceBack = this.face.back;
            labelAt = null;
            // 16.12.2026 ~19:30: фон (зелена грань) і рамка окремо; без фону з рамкою лишається обведення кольору грані
            if (faceBack) {
                // 20.12.2026: прозорість фону кнопки з редактора (грань і заливка разом, без просвіту між ними)
                java.awt.Composite was = g2.getComposite();
                if (this.face.backAlpha < 1f) g2.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, this.face.backAlpha));
                g2.setColor(bottom);
                g2.fillRoundRect(0, top, w, h - top, arc, arc);
                g2.setColor(face);
                g2.fillRoundRect(0, top, w, h - top - edge, arc, arc);
                g2.setComposite(was);
            } else if (faceFrame) {
                com.gummer.launcher.look.Edge.pill(g2, 0, top, w, h - top, arc, null, hover ? face : bottom, 2.0);
            }
            if (!this.face.text) {
                // 16.12.2026 ~19:00: без підпису: своя іконка на всю кнопку або значок «грати» по центру
                int pad = faceFrame || faceBack ? 6 : 0;
                if (faceIcon != null) {
                    com.gummer.launcher.swing.UiFace.paintIcon(g2, faceIcon, pad, top + pad, w - 2 * pad, h - top - edge - 2 * pad + (faceFrame ? 0 : edge), hover, pressed);
                } else {
                    int s = Math.max(12, Math.min(h - top - edge - 16, 40));
                    Glyph.PLAY.paint(g2, (w - s) / 2, top + (h - top - edge - s) / 2, s, enabled ? Color.WHITE : Ui.TEXT_3);
                }
                if (isFocusOwner()) Ui.focusRing(g2, w, h, arc);
                return;
            }
            // тонка світла лінія згори: грань блоку
            if (enabled && faceFrame && faceBack) {
                g2.setColor(Ui.alpha(Color.WHITE, hover ? 60 : 40));
                g2.fillRect(arc / 2, top + 1, w - arc, 1);
            }

            Color fg = enabled ? Color.WHITE : Ui.TEXT_3;
            String label = getText() == null ? "" : getText().toUpperCase(java.util.Locale.ROOT);
            Font big = getFont();
            Font small = Ui.font(Font.PLAIN, 12f);
            FontMetrics fb = g2.getFontMetrics(big);
            FontMetrics fs = g2.getFontMetrics(small);
            boolean twoLines = caption != null && !caption.isEmpty();
            int iconSize = 18;
            int labelW = fb.stringWidth(label);
            int contentW = iconSize + Ui.S3 + labelW;
            int faceH = h - top - edge;
            int blockH = fb.getAscent() + (twoLines ? fs.getHeight() : 0);
            int x = (w - contentW) / 2;
            int baseline = top + (faceH - blockH) / 2 + fb.getAscent() - 1;
            int ldx = this.face.dx(w), ldy = this.face.dy(h);
            if (faceIcon != null) {
                // своя іконка замість трикутника, трохи більша за нього
                int s = Math.max(iconSize, Math.min(faceH - 8, fb.getAscent() + 8));
                com.gummer.launcher.swing.UiFace.paintIcon(g2, faceIcon, x - (s - iconSize), baseline - fb.getAscent() + (fb.getAscent() - s) / 2 + 2, s, s, hover, pressed);
            } else {
                Glyph.PLAY.paint(g2, x, baseline - fb.getAscent() + (fb.getAscent() - iconSize) / 2 + 2, iconSize, fg);
            }
            g2.setFont(big);
            g2.setColor(fg);
            // 16.12.2026 ~19:30: підпис (назва і рядок під нею) можна зсунути по кнопці, значок лишається
            com.gummer.launcher.swing.UiFace.Labels ll = new com.gummer.launcher.swing.UiFace.Labels();
            ll.add(g2, label, x + iconSize + Ui.S3 + ldx, baseline + ldy, true);
            if (twoLines) {
                g2.setFont(small);
                g2.setColor(enabled ? Ui.alpha(Color.WHITE, 215) : Ui.TEXT_3);
                String c = Ui.fit(caption, fs, w - Ui.S4 * 2);
                int cx = (w - fs.stringWidth(c)) / 2 + ldx, cy = baseline + fs.getHeight() + ldy;
                ll.add(g2, c, cx, cy, true);
            }
            labelAt = ll.paint(g2, this.face, w); // 16.12.2026 ~19:35: свій розмір підпису
            if (isFocusOwner()) Ui.focusRing(g2, w, h, arc);
        } finally {
            g2.dispose();
        }
    }
}
