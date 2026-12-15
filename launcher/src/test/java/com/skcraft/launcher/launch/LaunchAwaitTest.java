package com.skcraft.launcher.launch;

import org.junit.Assume;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026: вибір акаунта чекає перевірку збірки лише обмежений час, і цикл вікна не лишається назавжди. */
public class LaunchAwaitTest {

    private static long onEdt(CountDownLatch done, long ms, boolean[] result) throws Exception {
        long t = System.nanoTime();
        SwingUtilities.invokeAndWait(() -> result[0] = LaunchSupervisor.await(null, done, ms));
        return (System.nanoTime() - t) / 1000000;
    }

    @Test(timeout = 30000)
    public void slowCheckDoesNotHoldTheAccountWindow() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        boolean[] r = new boolean[1];
        long took = onEdt(new CountDownLatch(1), 300, r);
        assertFalse(r[0]);
        assertTrue("took " + took, took >= 250 && took < 5000);
    }

    @Test(timeout = 30000)
    public void instantCheckNeverHangs() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        boolean[] r = new boolean[1];
        for (int i = 0; i < 100; i++) {
            final CountDownLatch done = new CountDownLatch(1);
            new Thread(done::countDown).start();
            onEdt(done, 5000, r);
            assertTrue(r[0]);
        }
    }
}
