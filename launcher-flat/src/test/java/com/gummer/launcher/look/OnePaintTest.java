package com.gummer.launcher.look;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: рухома оздоба малюється одним показом вікна; без вікна на екрані нічого не робить і не падає. */
public class OnePaintTest {

    @Test
    public void hiddenThingsAreSkipped() throws Exception {
        final int[] painted = {0};
        SwingUtilities.invokeAndWait(() -> {
            JComponent c = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    painted[0]++;
                }
            };
            c.setSize(100, 100);
            JRootPane root = new OnePaint.Root();
            root.setContentPane(new JPanel(null));
            root.getContentPane().add(c);
            new OnePaint().add(c, new Rectangle(0, 0, 5, 5)).add(c, new Rectangle(50, 50, 5, 5)).paint();
            new OnePaint().add(new JLabel(), new Rectangle(5, 5)).paint();
            new OnePaint().paint();
        });
        assertEquals(0, painted[0]);
    }

    @Test
    public void fractionIsFromTheScreenOnly() {
        BufferedImage im = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setTransform(new AffineTransform(1.25, 0, 0, 1.25, -1910.25, 38.5));
        assertArrayEquals(new double[]{.75, .5}, Still.fractionOf(g), 1e-9);
        double[] was = {.25, .25};
        // вікна немає на екрані: лишається те, що було відомо
        assertArrayEquals(was, OnePaint.fraction(new JRootPane(), g, was), 0);
        assertNull(new OnePaint.Root().fraction());
        g.dispose();
    }

    /** Тікет #625: сніг лишав сліди при 125% і 175%, бо ділянки починались посеред пікселя екрана. */
    @Test
    public void stepIsWhereLogicalAndScreenPixelsMeet() {
        assertEquals(1, OnePaint.step(1));
        assertEquals(1, OnePaint.step(2));
        assertEquals(4, OnePaint.step(1.25));
        assertEquals(2, OnePaint.step(1.5));
        assertEquals(4, OnePaint.step(1.75));
        assertEquals(10, OnePaint.step(1.1));
    }

    @Test
    public void evenRectangleKeepsTheSpotWithMarginAndStartsOnWholePixel() {
        for (double s : new double[]{1.1, 1.25, 1.5, 1.75, 2.25}) {
            for (int x = -3; x < 45; x++) {
                Rectangle r = new Rectangle(x, x + 7, 3, 4), e = OnePaint.even(r, s, s);
                assertTrue(s + " " + r + " " + e, e.contains(new Rectangle(r.x - 1, r.y - 1, r.width + 2, r.height + 2)));
                for (int edge : new int[]{e.x, e.y, e.x + e.width, e.y + e.height}) assertEquals(s + " " + e, Math.rint(edge * s), edge * s, 1e-6);
            }
        }
    }
}
