package com.gummer.launcher.look;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.*;

/** 24.12.2026 (тікет #632, відео з Mac): на Mac і Linux найменший розмір вікна множився на масштаб екрана. */
public class MinTrackTest {
    private final boolean was = MinTrack.windows;

    @After
    public void back() {
        MinTrack.windows = was;
    }

    /** Число, яке отримує система під час {@code setMinimumSize} на екрані з масштабом 2. */
    private static Dimension told(boolean windows) throws Exception {
        MinTrack.windows = windows;
        final Dimension[] seen = new Dimension[1];
        SwingUtilities.invokeAndWait(() -> {
            JFrame f = new JFrame() {
                @Override
                public GraphicsConfiguration getGraphicsConfiguration() {
                    GraphicsConfiguration real = super.getGraphicsConfiguration();
                    return real == null ? null : new Twice(real);
                }
            };
            f.setMinimumSize(new Dimension(1280, 725));
            f.addNotify();
            MinTrack.tell(f, () -> seen[0] = MinTrack.of(f, f.getMinimumSize()));
            if (seen[0] == null) seen[0] = MinTrack.of(f, f.getMinimumSize());
            f.dispose();
        });
        return seen[0];
    }

    @Test
    public void onlyWindowsGetsPixels() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        assertEquals(new Dimension(1280, 725), told(false));
        assertEquals(new Dimension(2560, 1450), told(true));
    }

    /** Екран з масштабом 2. */
    private static final class Twice extends GraphicsConfiguration {
        private final GraphicsConfiguration real;

        Twice(GraphicsConfiguration real) {
            this.real = real;
        }

        @Override
        public GraphicsDevice getDevice() {
            return real.getDevice();
        }

        @Override
        public java.awt.image.ColorModel getColorModel() {
            return real.getColorModel();
        }

        @Override
        public java.awt.image.ColorModel getColorModel(int transparency) {
            return real.getColorModel(transparency);
        }

        @Override
        public java.awt.geom.AffineTransform getDefaultTransform() {
            return java.awt.geom.AffineTransform.getScaleInstance(2, 2);
        }

        @Override
        public java.awt.geom.AffineTransform getNormalizingTransform() {
            return real.getNormalizingTransform();
        }

        @Override
        public Rectangle getBounds() {
            return real.getBounds();
        }
    }
}
