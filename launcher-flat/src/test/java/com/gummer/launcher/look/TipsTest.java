/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import org.junit.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TipsTest {

    private static final FontMetrics FM = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics().getFontMetrics(new Font("Dialog", Font.PLAIN, 12));

    @Test
    public void shortAndHtmlTextStaysAsIs() {
        assertEquals("Крамничка", Tips.wrap("Крамничка", FM, 360));
        String h = "<html>" + new String(new char[80]).replace("\0", "слово ") + "</html>";
        assertEquals(h, Tips.wrap(h, FM, 360));
    }

    @Test
    public void longTextWrapsWithoutLosingWords() {
        String s = new String(new char[30]).replace("\0", "кілька слів <b> & ").trim();
        String w = Tips.wrap(s, FM, 360);
        assertTrue(w.startsWith("<html>"));
        String[] lines = w.replace("<html>", "").replace("</html>", "").split("<br>");
        assertTrue(lines.length > 1);
        StringBuilder back = new StringBuilder();
        for (String l : lines) {
            String t = l.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
            assertTrue(t, FM.stringWidth(t) <= 360);
            back.append(back.length() == 0 ? "" : " ").append(t);
        }
        assertEquals(s, back.toString());
    }

    @Test
    public void staysOnScreen() {
        Rectangle in = new Rectangle(0, 0, 1000, 700);
        Dimension d = new Dimension(200, 30);
        Point mid = Tips.place(new Point(300, 300), d, in);
        assertEquals(300, mid.x);
        assertTrue(mid.y > 300);
        assertEquals(800, Tips.place(new Point(950, 300), d, in).x);
        Point low = Tips.place(new Point(300, 690), d, in);
        assertTrue("над курсором, а не за краєм", low.y + d.height <= 690);
        assertTrue(Tips.place(new Point(-1500, 10), d, new Rectangle(-1920, 0, 1920, 1080)).x < 0);
    }
}
