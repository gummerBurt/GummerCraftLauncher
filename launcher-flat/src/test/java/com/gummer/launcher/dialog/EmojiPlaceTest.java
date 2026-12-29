package com.gummer.launcher.dialog;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.util.Collections;

import static org.junit.Assert.*;

/** 29.12.2026 (Vemchik, Linux): шрифт системи дає прапору замало місця, і картинка ставала на останню літеру міста. */
public class EmojiPlaceTest {
    private static final String FLAG = new String(Character.toChars(0x1F1FA)) + new String(Character.toChars(0x1F1E6));

    /** Шрифт, у якому прапор вужчий за свою картинку: від'ємний проміжок між символами. */
    private static Font narrow() {
        return new Font("Dialog", Font.BOLD, 20).deriveFont(Collections.singletonMap(TextAttribute.TRACKING, -0.45f));
    }

    private static double width(Font f, Graphics2D g, String s) {
        return f.getStringBounds(s, g.getFontRenderContext()).getWidth();
    }

    @Test
    public void pictureNeverCoversTheLetterBefore() {
        BufferedImage im = new BufferedImage(300, 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D raw = im.createGraphics();
        Font f = narrow();
        assertTrue("шрифт для тесту має давати прапору замало", width(f, raw, FLAG) < 20 * 1.15);
        Graphics g = Emoji.graphics(raw);
        g.setFont(f);
        g.setColor(Color.RED);
        g.drawString("HHHH" + FLAG, 10, 40);
        int first = -1;
        for (int x = 0; x < 300 && first < 0; x++) {
            for (int y = 0; y < 60; y++) if ((im.getRGB(x, y) & 0xFF) > 120) first = x; // синє буває лише в прапорі
        }
        assertTrue("прапор намальовано", first > 0);
        assertTrue("прапор з " + first, first >= Math.floor(10 + width(f, raw, "HHHH")));
    }

    @Test
    public void labelLeavesRoomForThePicture() {
        JLabel with = DockUi.plain("HHHH" + FLAG, 20f, true, Color.WHITE), without = DockUi.plain("HHHH", 20f, true, Color.WHITE);
        with.setFont(narrow());
        without.setFont(narrow());
        assertTrue(with.getPreferredSize().width - without.getPreferredSize().width >= 22);
    }
}
