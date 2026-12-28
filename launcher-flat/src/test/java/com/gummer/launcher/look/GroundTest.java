/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/**
 * 28.12.2026: готове тло має збігатись з живим піксель у піксель за будь-якої частки пікселя вікна і місця фону, інакше
 * фон збірки зсувається в мить, коли живе малювання змінює готова картинка.
 */
public class GroundTest {

    private static GraphicsConfiguration screen(final double scale) {
        return new GraphicsConfiguration() {
            @Override
            public GraphicsDevice getDevice() {
                return null;
            }

            @Override
            public ColorModel getColorModel() {
                return ColorModel.getRGBdefault();
            }

            @Override
            public ColorModel getColorModel(int transparency) {
                return ColorModel.getRGBdefault();
            }

            @Override
            public AffineTransform getDefaultTransform() {
                return AffineTransform.getScaleInstance(scale, scale);
            }

            @Override
            public AffineTransform getNormalizingTransform() {
                return new AffineTransform();
            }

            @Override
            public Rectangle getBounds() {
                return new Rectangle(0, 0, 1000, 1000);
            }
        };
    }

    private static final int W = 120, H = 80;

    private static BufferedImage paint(double scale, double tx, double ty, Consumer<Graphics2D> how) {
        BufferedImage img = new BufferedImage((int) (W * scale) + 6, (int) (H * scale) + 6, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setTransform(new AffineTransform(scale, 0, 0, scale, tx, ty));
        g.clipRect(0, 0, W, H);
        how.accept(g);
        g.dispose();
        return img;
    }

    @Test
    public void readyPictureLiesWhereLiveOneDoes() throws Exception {
        for (final double scale : new double[]{1, 1.25, 1.5, 1.75}) {
            final GraphicsConfiguration gc = screen(scale);
            final JComponent c = new JComponent() {
                @Override
                public GraphicsConfiguration getGraphicsConfiguration() {
                    return gc;
                }
            };
            int pw = DevicePixels.px(200, scale), ph = DevicePixels.px(160, scale);
            final BufferedImage bg = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < ph; y++) for (int x = 0; x < pw; x++) bg.setRGB(x, y, (x * 7919 + y * 104729) & 0xffffff);
            for (double tx : new double[]{0, -0.25, 0.5, 2.25}) for (double ty : new double[]{0, -0.25, 0.5}) for (int at = 0; at > -4; at--) {
                final Point p = new Point(-30 + at, -20 - at);
                final Consumer<Graphics2D> layers = g -> DevicePixels.draw(g, bg, p.x, p.y, 200, 160);
                final List<Object> what = Arrays.<Object>asList(bg, p);
                final Ground ground = new Ground();
                final boolean[] done = {false};
                BufferedImage ready = null;
                for (int i = 0; i < 200 && !done[0]; i++) {
                    final BufferedImage[] out = {null};
                    final double x = tx, y = ty;
                    SwingUtilities.invokeAndWait(() -> out[0] = paint(scale, x, y, g ->
                            done[0] = ground.draw(g, c, new Rectangle(0, 0, W, H), what, () -> layers)));
                    ready = out[0];
                    if (!done[0]) Thread.sleep(2);
                }
                String where = scale + " " + tx + "," + ty + " " + p;
                assertTrue(where, done[0]);
                BufferedImage live = paint(scale, tx, ty, layers);
                assertArrayEquals(where, live.getRGB(0, 0, live.getWidth(), live.getHeight(), null, 0, live.getWidth()),
                        ready.getRGB(0, 0, ready.getWidth(), ready.getHeight(), null, 0, ready.getWidth()));
            }
        }
    }
}
