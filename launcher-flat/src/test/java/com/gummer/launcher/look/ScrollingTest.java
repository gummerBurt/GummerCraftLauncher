package com.gummer.launcher.look;

import org.junit.Test;

import javax.swing.*;

import static org.junit.Assert.*;

public class ScrollingTest {
    @Test
    public void onlyOtherWindowsStandStill() throws Exception {
        final JRootPane page = new JRootPane(), main = new JRootPane();
        final JPanel list = new JPanel(), banner = new JPanel(), title = new JPanel(), snow = new JPanel();
        list.add(banner);
        page.getContentPane().add(list);
        page.getContentPane().add(title);
        main.getContentPane().add(snow);
        SwingUtilities.invokeAndWait(() -> {
            assertFalse("ніхто не гортає", Scrolling.elsewhere(snow));
            Scrolling.drawn(list);
            assertTrue(Scrolling.elsewhere(snow));
            assertFalse("те саме вікно", Scrolling.elsewhere(title));
            assertTrue("малює сама прокрутка", Scrolling.paints(banner));
            assertFalse(Scrolling.paints(title));
            assertFalse(Scrolling.paints(snow));
        });
        Thread.sleep(200);
        SwingUtilities.invokeAndWait(() -> {
            assertFalse("прокрутка скінчилась", Scrolling.elsewhere(snow));
            assertFalse(Scrolling.paints(banner));
            Scrolling.moved(title);
            assertTrue("рухається сторінка іншого вікна", Scrolling.elsewhere(snow));
            assertFalse(Scrolling.elsewhere(banner));
            assertFalse("рух це не прокрутка", Scrolling.paints(title));
        });
    }
}
