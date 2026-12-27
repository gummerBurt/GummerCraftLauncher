/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StableScrollTest {

    private static final class View extends JPanel implements Scrollable {
        int high = 100;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(50, high);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 10;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return 100;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static final class Port extends JViewport {
        final Set<Integer> widths = new LinkedHashSet<Integer>();

        @Override
        public void setBounds(int x, int y, int w, int h) {
            widths.add(w);
            super.setBounds(x, y, w, h);
        }
    }

    private static void lay(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) if (k instanceof Container) lay((Container) k);
    }

    @Test
    public void widthNeverJumpsWhileTheContentFits() {
        View v = new View();
        Port port = new Port();
        JScrollPane sp = new JScrollPane();
        sp.setViewport(port);
        port.setView(v);
        sp.setBorder(BorderFactory.createEmptyBorder(3, 4, 5, 6));
        StableScroll.install(sp);
        sp.setSize(400, 300);
        for (int i = 0; i < 5; i++) lay(sp);
        int bar = sp.getVerticalScrollBar().getPreferredSize().width, w = 400 - 10 - bar;
        assertEquals("ширина виду скаче між розкладками", java.util.Collections.singleton(w), port.widths);
        assertEquals(new Rectangle(4, 3, w, 292), port.getBounds());
        assertFalse(sp.getVerticalScrollBar().isVisible());

        v.high = 900; // смуга з'явилась: ширина вмісту та сама
        lay(sp);
        lay(sp);
        assertTrue(sp.getVerticalScrollBar().isVisible());
        assertEquals(w, port.getWidth());

        v.high = 80;
        lay(sp);
        assertFalse(sp.getVerticalScrollBar().isVisible());
        assertEquals(w, port.getWidth());
    }
}
