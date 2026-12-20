/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.ui2;

import com.skcraft.launcher.Launcher;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * Редизайн 2: іконки інтерфейсу. Свої малюються векторно в сітці 18x18 прямими «блочними» лініями (кінці і кути
 * без заокруглень, як піксельні іконки старих кнопок), тож чіткі на будь-якому масштабі екрана. Telegram і Discord
 * це знаки сервісів: з 20.11.2026 векторні ({@code look.BrandShapes}), раніше вирізки з кнопок у {@code ui/icon/v2/*.png}.
 */
public enum Glyph {
    SETTINGS, WIKI, SUPPORT, UPDATE, PLAY, COFFEE, REFRESH, CHEVRON, BOX, WRENCH, PUZZLE, TELEGRAM, DISCORD, PATREON;


    /** Намалювати іконку розміром size x size у точці x, y кольором color. */
    public void paint(Graphics2D g, int x, int y, int size, Color color) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.setColor(color);
            // 20.11.2026: у фізичних пікселях екрана (look.GlyphPen), знаки сервісів векторні (look.BrandShapes)
            com.gummer.launcher.look.GlyphPen pen = new com.gummer.launcher.look.GlyphPen(g2, x, y, size, 18);
            if (this == TELEGRAM || this == DISCORD) {
                double ps = 18 * pen.unit();
                g2.fill(this == TELEGRAM ? com.gummer.launcher.look.BrandShapes.telegram(pen.originX(), pen.originY(), ps)
                        : com.gummer.launcher.look.BrandShapes.discord(pen.originX(), pen.originY(), ps));
                return;
            }
            if (this == PATREON) {
                // 18.12.2026: знак Patreon: вертикальна смуга і коло
                double u = pen.unit(), ox = pen.originX(), oy = pen.originY();
                g2.fill(new java.awt.geom.Rectangle2D.Double(ox + 2 * u, oy + 2 * u, 3 * u, 14 * u));
                g2.fill(new java.awt.geom.Ellipse2D.Double(ox + 6.5 * u, oy + 2 * u, 9.5 * u, 9.5 * u));
                return;
            }
            switch (this) {
                case SETTINGS:
                    // три повзунки
                    pen.line(2, 4, 16, 4);
                    pen.line(2, 9, 16, 9);
                    pen.line(2, 14, 16, 14);
                    pen.fillRect(5, 1, 3, 6);
                    pen.fillRect(11, 6, 3, 6);
                    pen.fillRect(6, 11, 3, 6);
                    break;
                case WIKI:
                    // аркуш з рядками
                    pen.rect(3, 1, 12, 16);
                    pen.line(6, 6, 12, 6);
                    pen.line(6, 9, 12, 9);
                    pen.line(6, 12, 9, 12);
                    break;
                case SUPPORT: {
                    // хмарка розмови з трьома крапками
                    Path2D p = new Path2D.Float();
                    p.moveTo(2, 2);
                    p.lineTo(16, 2);
                    p.lineTo(16, 12);
                    p.lineTo(8, 12);
                    p.lineTo(4, 16);
                    p.lineTo(4, 12);
                    p.lineTo(2, 12);
                    p.closePath();
                    pen.draw(p);
                    pen.fillRect(5, 6, 2, 2);
                    pen.fillRect(8, 6, 2, 2);
                    pen.fillRect(11, 6, 2, 2);
                    break;
                }
                case UPDATE:
                    // стрілка вниз у лоток
                    pen.line(9, 2, 9, 11);
                    pen.line(5, 7, 9, 11);
                    pen.line(13, 7, 9, 11);
                    pen.line(2, 12, 2, 16);
                    pen.line(2, 16, 16, 16);
                    pen.line(16, 16, 16, 12);
                    break;
                case PLAY: {
                    Path2D p = new Path2D.Float();
                    p.moveTo(4, 2);
                    p.lineTo(16, 9);
                    p.lineTo(4, 16);
                    p.closePath();
                    pen.fill(p);
                    break;
                }
                case COFFEE:
                    // чашка з парою
                    pen.rect(2, 7, 10, 9);
                    pen.line(12, 9, 15, 9);
                    pen.line(15, 9, 15, 13);
                    pen.line(15, 13, 12, 13);
                    pen.line(5, 1, 5, 4);
                    pen.line(9, 1, 9, 4);
                    break;
                case BOX:
                    // скринька: «Збірка» (17.11.2026, вікно «Керування збіркою»)
                    pen.rect(2, 4, 14, 12);
                    pen.line(2, 8, 16, 8);
                    pen.fillRect(8, 6, 3, 5);
                    break;
                case WRENCH: {
                    // ключ «Помічник» (14.12.2026), як слот у Liquid Glass
                    java.awt.geom.Area a = new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(6.5, 0.5, 11, 11));
                    Path2D h = new Path2D.Double();
                    h.moveTo(8.6, 6.6);
                    h.lineTo(11.4, 9.4);
                    h.lineTo(4.4, 16.4);
                    h.lineTo(1.6, 13.6);
                    h.closePath();
                    a.add(new java.awt.geom.Area(h));
                    a.add(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(1, 13, 4, 4)));
                    Path2D m = new Path2D.Double();
                    m.moveTo(10.6, 5.2);
                    m.lineTo(16, -0.2);
                    m.lineTo(18.2, 2);
                    m.lineTo(12.8, 7.4);
                    m.closePath();
                    a.subtract(new java.awt.geom.Area(m));
                    a.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(10.1, 4.7, 3.2, 3.2)));
                    pen.fill(a);
                    break;
                }
                case PUZZLE: {
                    // пазл «Моди» (14.12.2026), як слот у Liquid Glass
                    java.awt.geom.Area a = new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(1.5, 4.5, 12, 12, 1, 1));
                    a.add(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(5.2, 1, 4.6, 4.6)));
                    a.add(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(12.4, 8.2, 4.6, 4.6)));
                    a.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(-0.9, 8.5, 4, 4)));
                    a.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(5.5, 14.9, 4, 4)));
                    pen.fill(a);
                    break;
                }
                case REFRESH: {
                    pen.arc(3, 3, 12, 12, 30, 270);
                    Path2D p = new Path2D.Float();
                    p.moveTo(11, 1);
                    p.lineTo(16, 4);
                    p.lineTo(11, 7);
                    p.closePath();
                    pen.fill(p);
                    break;
                }
                case CHEVRON:
                    pen.line(7, 4, 12, 9);
                    pen.line(12, 9, 7, 14);
                    break;
                default:
                    break;
            }
        } finally {
            g2.dispose();
        }
    }
}
