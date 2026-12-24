package com.gummer.launcher.look;

import org.junit.Test;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: дрібні зміни в різних кутах вікна не повинні ставати однією великою. */
public class AheadTest {

    @Test
    public void nearestTwoAreMergedNotEverything() {
        List<Rectangle> l = new ArrayList<Rectangle>();
        for (int i = 0; i < 12; i++) l.add(new Rectangle(i % 4 * 600, i / 4 * 500, 10, 10));
        l.add(new Rectangle(5, 12, 10, 10)); // поруч з першим
        Ahead.few(l);
        assertEquals(12, l.size());
        assertTrue(l.contains(new Rectangle(0, 0, 15, 22)));
        long area = 0;
        for (Rectangle r : l) area += (long) r.width * r.height;
        assertTrue("small pieces stay small: " + area, area < 2000);
    }
}
