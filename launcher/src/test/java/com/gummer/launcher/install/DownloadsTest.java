/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.install;

import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** 29.12.2026: черга встановлень ({@link Downloads}). */
public class DownloadsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Launcher launcher;
    private final List<Work> works = new ArrayList<Work>();

    private static final ProgressObservable BAR = new ProgressObservable() {
        @Override
        public double getProgress() {
            return 0.5;
        }

        @Override
        public String getStatus() {
            return "x";
        }
    };

    /** Робота, яка качає порцію за порцією, поки їй дозволяє тест. */
    private final class Work implements Callable<String> {
        final String name;
        final Semaphore portions = new Semaphore(0);
        final AtomicInteger got = new AtomicInteger();
        final CountDownLatch in = new CountDownLatch(1);
        volatile boolean end;
        volatile File temp;
        ListenableFuture<String> future;
        RuntimeException fail;

        Work(String name) {
            this.name = name;
            works.add(this);
        }

        Work start(Instance i, boolean toPlay) {
            future = Downloads.start(launcher, name, i, toPlay, false, this, BAR);
            return this;
        }

        @Override
        public String call() throws Exception {
            temp = Downloads.tempDir(launcher);
            in.countDown();
            while (!end) {
                portions.acquire();
                if (end) break;
                got.incrementAndGet();
                Downloads.read(10);
            }
            if (fail != null) throw fail;
            return name;
        }

        void finish() {
            end = true;
            portions.release(1000);
        }

        Downloads.Job job() {
            List<Downloads.Job> all = Downloads.queue();
            all.addAll(Downloads.done());
            for (Downloads.Job j : all) if (j.title.equals(name)) return j;
            return null;
        }
    }

    @Before
    public void open() throws Exception {
        launcher = new Launcher(tmp.newFolder("launcher"));
        Downloads.setInGame(false);
        Downloads.clearDone();
    }

    @After
    public void close() throws Exception {
        for (Work w : works) {
            w.finish();
            if (w.future != null) w.future.cancel(true);
        }
        waitFor(() -> !Downloads.any());
        Downloads.clearDone();
    }

    private interface Check {
        boolean ok();
    }

    private static void waitFor(Check c) throws InterruptedException {
        long until = System.currentTimeMillis() + 5000;
        while (!c.ok()) {
            if (System.currentTimeMillis() > until) fail("не дочекались");
            Thread.sleep(5);
        }
    }

    private static Instance build(String name) {
        Instance i = new Instance();
        i.setName(name);
        i.setTitle(name);
        return i;
    }

    private static List<String> queue() {
        List<String> l = new ArrayList<String>();
        for (Downloads.Job j : Downloads.queue()) l.add(j.title);
        return l;
    }

    @Test
    public void oneAtATimeInOrder() throws Exception {
        Work a = new Work("a").start(build("a"), false), b = new Work("b").start(build("b"), false), c = new Work("c").start(build("c"), false);
        assertTrue(a.in.await(5, TimeUnit.SECONDS));
        assertEquals(Arrays.asList("a", "b", "c"), queue());
        assertEquals(Downloads.State.RUNNING, a.job().state());
        assertEquals(Downloads.State.WAITING, b.job().state());
        assertFalse("друга робота не починається, поки йде перша", b.in.await(100, TimeUnit.MILLISECONDS));
        a.finish();
        assertEquals("a", a.future.get(5, TimeUnit.SECONDS));
        assertTrue(b.in.await(5, TimeUnit.SECONDS));
        assertFalse(c.in.await(100, TimeUnit.MILLISECONDS));
        waitFor(() -> Downloads.done().size() == 1);
        assertEquals(Downloads.State.DONE, Downloads.done().get(0).state());
    }

    @Test
    public void playGoesFirstAndTheOldOneContinuesFromTheMiddle() throws Exception {
        Work a = new Work("a").start(build("a"), false);
        assertTrue(a.in.await(5, TimeUnit.SECONDS));
        a.portions.release(3);
        waitFor(() -> a.got.get() == 3 && a.job().bytes() == 30);
        Work p = new Work("p").start(build("p"), true);
        assertTrue("збірку, яку запускають, ставимо одразу", p.in.await(5, TimeUnit.SECONDS));
        assertEquals(Arrays.asList("p", "a"), queue());
        assertEquals(Downloads.State.WAITING, a.job().state());
        assertNotEquals("дві початі роботи не пишуть в один тимчасовий файл", a.temp, p.temp);
        a.portions.release(5);
        Thread.sleep(100);
        assertEquals("ще одна порція і стоїть", 4, a.got.get());
        p.finish();
        waitFor(() -> a.got.get() == 8);
        a.finish();
        assertEquals("a", a.future.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void pauseLetsTheNextOneIn() throws Exception {
        Work a = new Work("a").start(build("a"), false), b = new Work("b").start(build("b"), false);
        assertTrue(a.in.await(5, TimeUnit.SECONDS));
        Downloads.pause(a.job(), true);
        assertEquals(Downloads.State.PAUSED, a.job().state());
        assertTrue(b.in.await(5, TimeUnit.SECONDS));
        Downloads.pause(a.job(), false);
        assertEquals("знята пауза не виганяє того, хто качає", Downloads.State.RUNNING, b.job().state());
        assertEquals(Downloads.State.WAITING, a.job().state());
        Downloads.first(a.job());
        assertEquals(Downloads.State.RUNNING, a.job().state());
        assertEquals(Downloads.State.WAITING, b.job().state());
    }

    @Test
    public void cancelRunningPausedAndWaiting() throws Exception {
        Work a = new Work("a").start(build("a"), false), b = new Work("b").start(build("b"), false), c = new Work("c").start(build("c"), false);
        assertTrue(a.in.await(5, TimeUnit.SECONDS));
        Downloads.cancel(b.job());
        waitFor(() -> queue().equals(Arrays.asList("a", "c")));
        assertEquals("скасоване до початку не виконується", 1, b.in.getCount());
        Downloads.pause(a.job(), true);
        assertTrue(c.in.await(5, TimeUnit.SECONDS));
        Downloads.cancel(a.job());
        waitFor(() -> queue().equals(Collections.singletonList("c")));
        try {
            a.future.get(5, TimeUnit.SECONDS);
            fail();
        } catch (CancellationException expected) {
        }
        assertTrue("скасоване не потрапляє в «Завершено»", Downloads.done().isEmpty());
        assertFalse(Downloads.busy(build("a")));
        assertTrue(Downloads.busy(build("c")));
    }

    @Test
    public void failedStaysInTheListWithTheReason() throws Exception {
        Work a = new Work("a");
        a.fail = new IllegalStateException("no net");
        a.start(build("a"), false);
        a.finish();
        waitFor(() -> Downloads.done().size() == 1);
        assertEquals(Downloads.State.FAILED, Downloads.done().get(0).state());
        assertEquals("no net", Downloads.done().get(0).error().getMessage());
        Work again = new Work("a2").start(build("a"), false);
        assertTrue("нова спроба прибирає стару невдачу", Downloads.done().isEmpty());
        assertTrue(again.in.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void waitsForTheGameUnlessToldOtherwise() throws Exception {
        Process game = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-version").start();
        RunningGame.started(game, build("game"));
        try {
            Work a = new Work("a").start(build("a"), false);
            assertFalse(a.in.await(100, TimeUnit.MILLISECONDS));
            assertTrue(Downloads.waitsForGame());
            Work p = new Work("p").start(build("p"), true);
            assertTrue("друга збірка для запуску гри не чекає", p.in.await(5, TimeUnit.SECONDS));
            p.finish();
            p.future.get(5, TimeUnit.SECONDS);
            assertFalse(a.in.await(100, TimeUnit.MILLISECONDS));
            Downloads.setInGame(true);
            assertTrue(a.in.await(5, TimeUnit.SECONDS));
            Downloads.setInGame(false);
            waitFor(() -> a.job().state() == Downloads.State.WAITING);
        } finally {
            RunningGame.ended(game);
        }
        waitFor(() -> works.get(0).job().state() == Downloads.State.RUNNING);
    }

    @Test
    public void poolThreadsStopWithTheirJob() throws Exception {
        final AtomicInteger got = new AtomicInteger();
        final Semaphore go = new Semaphore(0);
        final CountDownLatch ready = new CountDownLatch(1), release = new CountDownLatch(1);
        ListenableFuture<String> f = Downloads.start(launcher, "pool", build("pool"), false, false, () -> {
            ExecutorService pool = Executors.newFixedThreadPool(3, Downloads.threads("t"));
            for (int i = 0; i < 3; i++) pool.submit(() -> {
                while (true) {
                    go.acquire();
                    got.incrementAndGet();
                    Downloads.read(1);
                }
            });
            ready.countDown();
            release.await();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            return "ok";
        }, BAR);
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        go.release(30);
        waitFor(() -> got.get() == 30);
        Downloads.Job j = Downloads.queue().get(0);
        waitFor(() -> j.bytes() == 30);
        Downloads.pause(j, true);
        go.release(30);
        Thread.sleep(100);
        assertEquals("кожен потік бере щонайбільше одну порцію і стає", 33, got.get());
        Downloads.pause(j, false);
        waitFor(() -> got.get() == 60);
        release.countDown();
        assertEquals("ok", f.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void newBuildIsHiddenWhileItIsMade() throws Exception {
        final CountDownLatch made = new CountDownLatch(1), release = new CountDownLatch(1);
        ListenableFuture<String> f = Downloads.start(launcher, "import", null, false, true, () -> {
            Downloads.making("mrpack-new");
            made.countDown();
            release.await();
            return "ok";
        }, BAR);
        assertTrue(made.await(5, TimeUnit.SECONDS));
        assertTrue(Downloads.isMaking("mrpack-new"));
        assertFalse(Downloads.isMaking("other"));
        Work waiting = new Work("w").start(build("w"), false);
        Downloads.nextStep("mrpack-new");
        Work game = new Work("game").start(build("mrpack-new"), false);
        assertEquals("сама гра іде поперед черги", "game", queue().get(0));
        release.countDown();
        assertEquals("ok", f.get(5, TimeUnit.SECONDS));
        waitFor(() -> !Downloads.isMaking("mrpack-new"));
        assertTrue(game.in.await(5, TimeUnit.SECONDS));
        assertEquals(1, waiting.in.getCount());
        assertTrue("перший крок у «Завершено» не показується", Downloads.done().isEmpty());
    }

    @Test
    public void sameObjectWhileInstalling() throws Exception {
        Instance live = build("a");
        Work a = new Work("a").start(live, false);
        assertSame(live, Downloads.live(build("a")));
        Instance other = build("b");
        assertSame(other, Downloads.live(other));
        final AtomicInteger idle = new AtomicInteger();
        Downloads.whenIdle(idle::incrementAndGet);
        assertEquals(0, idle.get());
        a.finish();
        waitFor(() -> idle.get() == 1);
        Downloads.whenIdle(idle::incrementAndGet);
        assertEquals(2, idle.get());
    }
}
