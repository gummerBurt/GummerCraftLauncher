/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Launcher;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 25.12.2026: вкладка «Підтримка» в оверлеї і вікно лаунчера тримають кожен свій екземпляр з одним support.json. */
public class SupportSeenTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private File file;
    private SupportService window, overlay;

    @Before
    public void two() throws Exception {
        file = new File(tmp.getRoot(), "support.json");
        put(700, 6);
        Launcher l = new Launcher(tmp.getRoot());
        Constructor<SupportService> c = SupportService.class.getDeclaredConstructor(Launcher.class, SupportClient.class);
        c.setAccessible(true);
        window = c.newInstance(l, new SupportClient("http://127.0.0.1:1", "x"));
        overlay = c.newInstance(l, new SupportClient("http://127.0.0.1:1", "x"));
    }

    private void put(int conversation, long seen) throws Exception {
        SupportState s = file.isFile() ? now() : new SupportState();
        s.sourceId = "s1";
        s.unifiedChat = true;
        s.conversationId = conversation;
        s.lastSeenMessageId = seen;
        Files.write(file.toPath(), Json.newMapper().writeValueAsString(s).getBytes(StandardCharsets.UTF_8));
    }

    private SupportState now() throws Exception {
        return Json.newMapper().readValue(file, SupportState.class);
    }

    @Test
    public void readInOverlayIsReadInTheWindow() {
        overlay.markSeen(40);
        SupportState held = window.getState();
        window.rereadSeen();
        assertEquals(40, window.getState().lastSeenMessageId);
        assertSame("стан не підмінено: з ним саме може надсилатись звернення", held, window.getState());
    }

    @Test
    public void olderInstanceDoesNotMakeRepliesUnreadAgain() throws Exception {
        overlay.markSeen(40);
        window.markSeen(10);
        assertEquals(40, now().lastSeenMessageId);
    }

    @Test
    public void overlayKeepsNewConversationFromTheWindow() throws Exception {
        put(701, 6);
        overlay.reload();
        overlay.markSeen(40);
        assertEquals(701, now().conversationId);
        assertEquals(40, now().lastSeenMessageId);
        assertFalse(new File(tmp.getRoot(), "support-accounts.json").exists());
    }
}
