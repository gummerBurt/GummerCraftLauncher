package com.gummer.launcher.look;

import java.awt.*;

/**
 * 23.12.2026: ширина літер такою, якою вона буде на екрані. При масштабі Windows 125% вони ширші, ніж каже звичайний
 * FontMetrics. Повідомлення з посиланням чи емодзі складається з кількох шматків, кожен стає за шириною попереднього,
 * тож довгий текст налазив на посилання після нього (пробіл між ними зникав).
 */
public final class ScreenMetrics extends FontMetrics {
    private final FontMetrics base;
    private final java.awt.font.FontRenderContext frc;

    public static FontMetrics of(Font f, FontMetrics base, GraphicsConfiguration gc) {
        // повідомлення будується ще до показу, коли свого екрана в нього немає
        if (gc == null) gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        java.awt.geom.AffineTransform tx = gc.getDefaultTransform();
        return tx == null || tx.getScaleX() == 1 ? base : new ScreenMetrics(f, base, tx);
    }

    private ScreenMetrics(Font f, FontMetrics base, java.awt.geom.AffineTransform tx) {
        super(f);
        this.base = base;
        java.awt.font.FontRenderContext was = base.getFontRenderContext();
        frc = new java.awt.font.FontRenderContext(java.awt.geom.AffineTransform.getScaleInstance(tx.getScaleX(), tx.getScaleY()),
                was.getAntiAliasingHint(), was.getFractionalMetricsHint());
    }

    @Override
    public java.awt.font.FontRenderContext getFontRenderContext() {
        return frc;
    }

    @Override
    public java.awt.geom.Rectangle2D getStringBounds(char[] c, int from, int to, Graphics g) {
        return font.getStringBounds(c, from, to, frc);
    }

    @Override
    public int charsWidth(char[] c, int off, int len) {
        return len <= 0 ? 0 : (int) Math.ceil(font.getStringBounds(c, off, off + len, frc).getWidth() - 0.01);
    }

    @Override
    public int stringWidth(String s) {
        return charsWidth(s.toCharArray(), 0, s.length());
    }

    @Override
    public int charWidth(char c) {
        return charsWidth(new char[]{c}, 0, 1);
    }

    @Override
    public int charWidth(int c) {
        char[] s = Character.toChars(c);
        return charsWidth(s, 0, s.length);
    }

    @Override
    public int getAscent() {
        return base.getAscent();
    }

    @Override
    public int getDescent() {
        return base.getDescent();
    }

    @Override
    public int getLeading() {
        return base.getLeading();
    }

    @Override
    public int getHeight() {
        return base.getHeight();
    }

    @Override
    public int getMaxAscent() {
        return base.getMaxAscent();
    }

    @Override
    public int getMaxDescent() {
        return base.getMaxDescent();
    }
}
