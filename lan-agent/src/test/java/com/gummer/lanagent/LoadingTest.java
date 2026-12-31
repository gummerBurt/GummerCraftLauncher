package com.gummer.lanagent;

import org.junit.Test;

import java.net.Proxy;
import java.util.function.Consumer;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** 31.12.2026: друг на Fabric 1.16.5 заходив у світ раніше, ніж гра завантажила блоки, і вилітав. */
public class LoadingTest {

    static class Overlay {
    }

    static class Splash extends Overlay {
        Consumer<Object> failed;
        float progress;
        long began = -1, ended = -1;
    }

    static class Game {
        final Proxy proxy = Proxy.NO_PROXY;
        volatile Overlay overlay;
        String title = "";
    }

    static class Screen {
        Game client;
    }

    static class Connect extends Screen {
        Thread join() {
            return new Thread() {
                @Override
                public void run() {
                    Connect.this.client.title = "joined";
                }
            };
        }
    }

    private static final Loading.Stop NEVER = new Loading.Stop() {
        public boolean now() {
            return false;
        }
    };

    @Test(timeout = 20000)
    public void waitsForTheSplash() throws Exception {
        final Game g = new Game();
        Connect c = new Connect();
        c.client = g;
        Thread join = c.join();
        assertSame(g, Loading.game(join));

        long t = System.currentTimeMillis();
        Loading.await(join, NEVER);
        assertTrue("заставки немає, вхід не затримується", System.currentTimeMillis() - t < 400);

        g.overlay = new Splash();
        assertTrue(Loading.splash(g));
        new Thread() {
            @Override
            public void run() {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    return;
                }
                g.overlay = null;
            }
        }.start();
        t = System.currentTimeMillis();
        Loading.await(join, NEVER);
        assertTrue(System.currentTimeMillis() - t >= 500);
        assertFalse(Loading.splash(g));
    }

    @Test(timeout = 5000)
    public void playerCancelled() throws Exception {
        Connect c = new Connect();
        c.client = new Game();
        c.client.overlay = new Splash();
        Loading.await(c.join(), new Loading.Stop() {
            public boolean now() {
                return true;
            }
        });
    }
}
