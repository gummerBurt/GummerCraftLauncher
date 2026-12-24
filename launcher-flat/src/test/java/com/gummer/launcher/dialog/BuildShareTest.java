package com.gummer.launcher.dialog;

import net.miginfocom.swing.MigLayout;
import org.junit.Assume;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.*;

/** 24.12.2026 (скріншот LAYBRON): картка збірки у вузькій розмові вилазила за край разом з бульбашкою. */
public class BuildShareTest {

    private static JButton button(Container c) {
        for (Component x : c.getComponents()) {
            if (x instanceof JButton) return (JButton) x;
            if (x instanceof Container) {
                JButton b = button((Container) x);
                if (b != null) return b;
            }
        }
        return null;
    }

    private static void validateAll(Container c) {
        c.doLayout();
        for (Component x : c.getComponents()) if (x instanceof Container) validateAll((Container) x);
    }

    @Test
    public void cardFitsAnyBubble() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            for (int w : new int[]{180, 250, 330, 400}) {
                JPanel bubble = new JPanel(new MigLayout("insets 7 11 5 11, wrap 1, gap 0 2", "[grow,fill]", ""));
                JComponent body = BuildShare.sized(BuildShare.body("[gcpack:0123456789abcdef]", new Font("SansSerif", Font.PLAIN, 13), Color.WHITE), w);
                bubble.add(body);
                JButton b = button(body);
                assertNotNull("картки немає", b);
                for (Component l : b.getParent().getComponents())
                    if (l instanceof JPanel) for (Component t : ((JPanel) l).getComponents()) ((JLabel) t).setText("Дуже довга назва збірки, яка не вміщається в картку");
                bubble.setSize(bubble.getPreferredSize());
                for (int i = 0; i < 3; i++) validateAll(bubble);
                assertEquals("бульбашка для " + w, w + 22, bubble.getPreferredSize().width);
                Rectangle r = SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), bubble);
                assertTrue("кнопка при " + w + ": " + r + " у " + bubble.getSize(), r.x >= 0 && r.x + r.width <= bubble.getWidth() && r.height > 10
                        && r.y + r.height <= bubble.getHeight());
            }
        });
    }
}
