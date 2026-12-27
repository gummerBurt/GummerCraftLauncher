/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import org.junit.Assume;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** 27.12.2026: клац поряд з полем вводу вмикає поле, а кнопка, текст і список поряд лишаються собою. */
public class NearFieldTest {

    private JFrame frame;
    private JPanel pane;

    private Component hit(int x, int y) {
        return SearchFocus.near(new MouseEvent(frame.getContentPane(), MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false, MouseEvent.BUTTON1));
    }

    private <T extends Component> T put(T c, int x, int y, int w, int h) {
        c.setBounds(x, y, w, h);
        pane.add(c);
        return c;
    }

    @Test
    public void nearby() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            frame = new JFrame();
            frame.setUndecorated(true);
            pane = new JPanel(null);
            frame.setContentPane(pane);
            JTextArea area = new JTextArea();
            JPanel box = put(new JPanel(null), 100, 100, 200, 40);
            area.setBounds(14, 12, 100, 16);
            box.add(area);
            JButton tool = new JButton();
            tool.setBounds(160, 5, 30, 30);
            box.add(tool);
            SearchFocus.box(box, area);
            put(new JButton(), 100, 145, 200, 20);
            JTextArea said = put(new JTextArea("x"), 100, 60, 60, 36);
            said.setEditable(false);
            JLabel link = put(new JLabel("x"), 200, 80, 60, 16);
            link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            JTextField off = put(new JTextField(), 400, 100, 80, 24);
            off.setEnabled(false);
            JTextField covered = put(new JTextField(), 400, 200, 80, 24);
            JPanel over = put(new JPanel(), 380, 180, 150, 80);
            pane.setComponentZOrder(over, 0);
            // два поля одне під одним з проміжком 8 і поле з кнопкою праворуч
            JTextField upper = put(new JTextField(), 20, 200, 80, 24), lower = put(new JTextField(), 20, 232, 80, 24);
            put(new JButton(), 112, 200, 30, 24);
            frame.setSize(600, 300);
            frame.setLocation(-2000, -2000);
            frame.setFocusableWindowState(false);
            frame.setVisible(true);
            try {
                assertSame("рамка поля", area, hit(104, 104));
                assertSame("ліворуч", area, hit(90, 120));
                assertSame("згори", area, hit(180, 90));
                assertSame("кут", area, hit(304, 96));
                assertNull("далеко", hit(75, 120));
                assertNull("кнопка в полі", hit(270, 120));
                assertNull("кнопка поряд", hit(150, 150));
                assertNull("текст повідомлення", hit(120, 92));
                assertNull("посилання", hit(210, 90));
                assertNull("вимкнене поле", hit(395, 110));
                assertNull("закрите поле", hit(395, 210));
                assertSame("ближче верхнє", upper, hit(50, 225));
                assertSame("ближче нижнє", lower, hit(50, 230));
                assertSame("між полем і кнопкою, ближче поле", upper, hit(103, 212));
                assertNull("між полем і кнопкою, ближче кнопка", hit(109, 212));
                } finally {
                frame.dispose();
            }
        });
    }
}
