package com.gummer.launcher.dialog;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** 25.12.2026: робота у фоні закінчилась після закриття вікна, і pack() створював його наново, невидимим назавжди. */
public class ClosedStaysClosedTest {

    @Test
    public void refitDoesNotBringBackAClosedWindow() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final boolean[] live = new boolean[2];
        SwingUtilities.invokeAndWait(() -> {
            JDialog d = new JDialog((Window) null);
            d.add(new JLabel("проба"));
            KidUi.refit(d); // перед першим показом розмір потрібен
            live[0] = d.isDisplayable();
            d.dispose();
            KidUi.refit(d);
            live[1] = d.isDisplayable();
            d.dispose();
        });
        assertTrue(live[0]);
        assertFalse(live[1]);
    }
}
