package com.gummer.launcher.swing;

import org.junit.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertTrue;

/** 22.12.2026: збільшений підпис кнопки в меншому вікні не обрізається («Налаштування» ставало «алаштуванн»). */
public class UiFaceLabelTest {
    /** Крайні зафарбовані стовпці підпису на кнопці завширшки w при масштабі екрана scale: {лівий, правий}. */
    private static int[] ink(String text, int w, double ts, double scale) {
        BufferedImage im = new BufferedImage((int) (w * scale), (int) (60 * scale), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.scale(scale, scale);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        g.setPaint(Color.WHITE);
        UiFace.Labels l = new UiFace.Labels();
        l.add(g, text, (w - g.getFontMetrics().stringWidth(text)) / 2, 36, true);
        l.paint(g, new UiFace.Face(null, true, true, true, 0, 0, ts), w);
        g.dispose();
        int a = im.getWidth(), b = -1;
        for (int x = 0; x < im.getWidth(); x++) for (int y = 0; y < im.getHeight(); y++) if ((im.getRGB(x, y) >>> 24) > 40) {
            a = Math.min(a, x);
            b = Math.max(b, x);
        }
        return new int[]{a, im.getWidth() - 1 - b};
    }

    @Test
    public void biggerLabelStaysInsideTheButton() {
        for (String s : new String[]{"Налаштування", "Керування збіркою", "Підтримка"}) for (int w : new int[]{118, 130, 150, 220})
            for (double scale : new double[]{1, 1.25, 1.5, 2}) {
                int[] m = ink(s, w, 1.6, scale);
                assertTrue(s + " " + w + " " + scale + ": поля " + m[0] + " і " + m[1], m[0] > 0 && m[1] > 0);
            }
    }

    @Test
    public void labelStillGrowsWhenThereIsRoom() {
        int[] small = ink("Моди", 300, 1, 1), big = ink("Моди", 300, 1.6, 1);
        assertTrue(small[0] + " " + big[0], big[0] < small[0] - 5);
    }
}
