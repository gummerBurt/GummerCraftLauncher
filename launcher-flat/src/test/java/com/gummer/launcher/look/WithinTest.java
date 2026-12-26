package com.gummer.launcher.look;

import com.gummer.launcher.prefs.UiLayout;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** 25.12.2026: місце компонента в сусідньому без запиту до Windows; відповідь та сама, що в SwingUtilities. */
public class WithinTest {

    @Test
    public void sameAnswerAsSwing() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame f = new JFrame();
            JDialog other = new JDialog(f);
            try {
                f.setBounds(300, 200, 500, 400);
                f.setLayout(null);
                JPanel a = new JPanel(null), b = new JPanel(null), deep = new JPanel(null), out = new JPanel(null);
                a.setBounds(10, 20, 200, 200);
                b.setBounds(230, 45, 100, 90);
                deep.setBounds(-7, 13, 50, 50);
                a.add(deep);
                f.add(a);
                f.add(b);
                other.add(out);
                f.addNotify();
                other.addNotify();
                f.validate();
                Component[] all = {f, f.getRootPane(), f.getLayeredPane(), a, b, deep, out, new JLabel()};
                Rectangle r = new Rectangle(3, -4, 15, 16);
                for (Component from : all) for (Component to : all) {
                    if ((from instanceof JLabel) != (to instanceof JLabel) || from == out != (to == out)) continue; // без спільного вікна відповідає сам Swing
                    assertEquals(SwingUtilities.convertRectangle(from, r, to), Within.rect(from, r, to));
                    assertEquals(SwingUtilities.convertPoint(from, 5, 6, to), Within.point(from, 5, 6, to));
                }
            } finally {
                other.dispose();
                f.dispose();
            }
        });
    }

    /** Ім'я картинки перевіряється на кожне малювання зміненої кнопки, тож без регулярних виразів; правило те саме. */
    @Test
    public void imageNamesAsBefore() {
        StringBuilder l = new StringBuilder();
        for (int i = 0; i < 80; i++) l.append('a');
        for (String s : new String[]{"a.png", "A-Z_09.gif", "..", ".a", "a..b", "", "a b", "а.png", "a/b", "a" + (char) 92 + "b", "a\n", l.toString(), l + "a"}) {
            assertEquals(s, s.matches("[A-Za-z0-9_.-]{1,80}") && !s.startsWith("."), UiLayout.imageName(s));
        }
        assertFalse(UiLayout.imageName(null));
        assertTrue(UiLayout.imageName("a.png"));
    }
}
