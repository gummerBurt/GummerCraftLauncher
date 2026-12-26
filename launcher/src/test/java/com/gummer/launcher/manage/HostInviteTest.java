/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.util.OpenLink;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 26.12.2026: запрошення на сервер ГК хоста: яке посилання наше і як воно доходить до відкритого лаунчера. */
public class HostInviteTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    @Test
    public void codeIsFoundInAnyMessage() {
        for (String s : new String[]{"https://host.gummercraft.fun/j/2w6kua9mt9", "host.gummercraft.fun/j/2w6kua9mt9",
                "Заходь на мій сервер Minecraft!\nhttps://host.gummercraft.fun/j/2w6kua9mt9", "(https://host.gummercraft.fun/j/2w6kua9mt9).",
                "gummercraft://join/2w6kua9mt9", "gummercraft://join/2w6kua9mt9/", "HTTPS://HOST.GUMMERCRAFT.FUN/J/2W6KUA9MT9"}) assertEquals(s, "2w6kua9mt9", HostInvite.code(s));
    }

    @Test
    public void foreignLinksAreNotOurs() {
        for (String s : new String[]{null, "", "2w6kua9mt9", "https://evil.example/j/2w6kua9mt9", "https://evilhost.gummercraft.fun/j/2w6kua9mt9",
                "https://a.host.gummercraft.fun/j/2w6kua9mt9", "https://host.gummercraft.fun.evil.example/j/2w6kua9mt9", "https://host.gummercraft.fun/j/2w6kua9mt9x",
                "https://host.gummercraft.fun/j/../../x", "https://host.gummercraft.fun/panel", "gummercraft://other/2w6kua9mt9"}) assertNull(s, HostInvite.code(s));
    }

    /** Після посилання в рядку запуску може бути що завгодно: теку лаунчера воно не змінить. */
    @Test
    public void linkCannotAddArguments() {
        String[] a = {"--dir", "C:/gc", "--join", "gummercraft://join/2w6kua9mt9", "--dir", "//evil/share"};
        assertArrayEquals(new String[]{"--dir", "C:/gc"}, OpenLink.without(a));
        assertEquals("gummercraft://join/2w6kua9mt9", OpenLink.of(a));
        assertNull(OpenLink.of(new String[]{"--dir", "C:/gc"}));
        assertNull(OpenLink.of(new String[]{"--join"}));
    }

    @Test
    public void runningLauncherTakesTheLink() throws Exception {
        final BlockingQueue<String> got = new ArrayBlockingQueue<String>(4);
        File base = dir.getRoot();
        assertFalse("nobody is running", OpenLink.handOver(base, "a"));
        assertEquals("a", OpenLink.take());
        OpenLink.listen(base, got::add);
        assertTrue(OpenLink.handOver(base, "gummercraft://join/2w6kua9mt9"));
        assertEquals("gummercraft://join/2w6kua9mt9", got.poll(3, TimeUnit.SECONDS));
        // чужа програма без ключа нічого не передасть, а наступне посилання дійде
        File f = new File(base, "open-link");
        String real = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        Files.write(f.toPath(), (real.split(" ")[0] + " wrong").getBytes(StandardCharsets.UTF_8));
        assertFalse(OpenLink.handOver(base, "b"));
        assertNull(got.poll(300, TimeUnit.MILLISECONDS));
        Files.write(f.toPath(), real.getBytes(StandardCharsets.UTF_8));
        assertTrue(OpenLink.handOver(base, "c"));
        assertEquals("c", got.poll(3, TimeUnit.SECONDS));
    }
}
